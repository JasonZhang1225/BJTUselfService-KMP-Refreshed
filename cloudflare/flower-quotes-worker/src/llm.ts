import { MIN_PER_BUCKET, isAllowedLlmOrigin } from "./config.ts";
import { ConfigError, LlmError, ValidationError } from "./errors.ts";
import {
  buildPromptMessages,
  buildRepairMessages,
} from "./prompt.ts";
import {
  validatePartialQuoteBuckets,
  type ValidationIssue,
} from "./quotes.ts";
import { redactSecrets } from "./security.ts";
import { BUCKET_NAMES } from "./types.ts";
import type {
  BucketName,
  ChatMessage,
  LlmUsage,
  PromptConfig,
  QuoteBuckets,
  RuntimeConfig,
} from "./types.ts";

export interface LlmCallResult {
  content: string;
  usage?: LlmUsage;
  finishReason?: string;
}

export interface GeneratedBuckets {
  buckets: Partial<QuoteBuckets>;
  usage?: LlmUsage;
  model: string;
  attempts: number;
}

export interface GenerationPromptContext {
  activeBuckets: readonly BucketName[];
  context: string;
  corpus: string;
  corpusUsed: string[];
}

function asRecord(value: unknown): Record<string, unknown> | null {
  if (typeof value !== "object" || value === null || Array.isArray(value)) {
    return null;
  }
  return value as Record<string, unknown>;
}

export function chatCompletionsUrl(baseUrl: string): string {
  let url: URL;
  try {
    url = new URL(baseUrl);
  } catch {
    throw new ConfigError("LLM_BASE_URL 不是合法 URL");
  }
  if (url.protocol !== "https:") {
    throw new ConfigError("LLM_BASE_URL 必须使用 https，避免 API Key 明文传输");
  }
  let path = url.pathname.replace(/\/+$/, "");
  if (!path.endsWith("/chat/completions")) {
    path = `${path}/chat/completions`;
  }
  url.pathname = path;
  return url.toString();
}

function parseUsage(value: unknown): LlmUsage | undefined {
  const usage = asRecord(value);
  if (!usage) return undefined;
  const promptTokens = usage.prompt_tokens;
  const completionTokens = usage.completion_tokens;
  const totalTokens = usage.total_tokens;
  const result: LlmUsage = {};
  if (typeof promptTokens === "number") result.promptTokens = promptTokens;
  if (typeof completionTokens === "number") {
    result.completionTokens = completionTokens;
  }
  if (typeof totalTokens === "number") result.totalTokens = totalTokens;
  return Object.keys(result).length > 0 ? result : undefined;
}

function mergeUsage(
  first: LlmUsage | undefined,
  second: LlmUsage | undefined,
): LlmUsage | undefined {
  if (!first) return second;
  if (!second) return first;
  const merge = (a?: number, b?: number) =>
    a === undefined && b === undefined ? undefined : (a ?? 0) + (b ?? 0);
  return {
    promptTokens: merge(first.promptTokens, second.promptTokens),
    completionTokens: merge(first.completionTokens, second.completionTokens),
    totalTokens: merge(first.totalTokens, second.totalTokens),
  };
}

function contentFromMessage(content: unknown): string {
  if (typeof content === "string") return content;
  if (Array.isArray(content)) {
    return content
      .map((part) => {
        if (typeof part === "string") return part;
        const record = asRecord(part);
        return typeof record?.text === "string" ? record.text : "";
      })
      .join("");
  }
  return "";
}

export async function callChatCompletion(
  config: RuntimeConfig,
  messages: ChatMessage[],
  fetcher: typeof fetch = fetch,
  timeoutMs: number = config.timeoutMs,
): Promise<LlmCallResult> {
  if (!config.apiKey) {
    throw new ConfigError("尚未配置 API_KEY，无法生成台词");
  }

  const requestedTimeout = Number.isFinite(timeoutMs)
    ? timeoutMs
    : config.timeoutMs;
  const effectiveTimeout = Math.min(config.timeoutMs, requestedTimeout);
  if (effectiveTimeout < 1000) {
    throw new LlmError(
      504,
      "本次生成剩余时间不足，请稍后重试",
      undefined,
      "llm_timeout",
    );
  }

  const endpoint = chatCompletionsUrl(config.llmBaseUrl);
  if (!isAllowedLlmOrigin(endpoint, config.allowedLlmOrigins)) {
    throw new ConfigError("LLM_BASE_URL 不在允许的服务商白名单内，已拒绝发送 API_KEY");
  }
  const payload: Record<string, unknown> = {
    model: config.llmModel,
    messages,
    temperature: config.temperature,
    max_tokens: config.maxTokens,
    stream: false,
  };
  if (new URL(endpoint).hostname === "api.deepseek.com" && config.llmModel === "deepseek-flash") {
    payload.thinking = { type: "disabled" };
  }
  if (config.jsonMode) {
    payload.response_format = { type: "json_object" };
  }

  const controller = new AbortController();
  const timer: ReturnType<typeof setTimeout> = setTimeout(
    () => controller.abort(),
    effectiveTimeout,
  );

  let response: Response;
  let rawText: string;
  try {
    response = await fetcher(endpoint, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${config.apiKey}`,
        "Content-Type": "application/json",
        Accept: "application/json",
      },
      body: JSON.stringify(payload),
      redirect: "manual",
      signal: controller.signal,
    });
    if (
      response.type === "opaqueredirect" ||
      (response.status >= 300 && response.status < 400)
    ) {
      throw new LlmError(
        502,
        "模型服务返回重定向，已拒绝自动跟随以保护 API Key",
        { providerStatus: response.status },
        "llm_redirect_blocked",
      );
    }
    rawText = await response.text();
  } catch (error) {
    if (error instanceof LlmError) throw error;
    const name = (error as { name?: string } | null)?.name;
    if (name === "AbortError") {
      throw new LlmError(
        504,
        "模型请求超时，请稍后重试或减少每桶句数",
        undefined,
        "llm_timeout",
      );
    }
    throw new LlmError(
      502,
      "无法连接模型服务",
      {
        detail: redactSecrets(
          error instanceof Error ? error.message : String(error),
          [config.apiKey, config.adminToken],
        ),
      },
      "llm_network_error",
    );
  } finally {
    clearTimeout(timer);
  }
  const secrets = [config.apiKey, config.adminToken];
  if (!response.ok) {
    throw new LlmError(
      502,
      "模型服务返回错误",
      {
        providerStatus: response.status,
        detail: redactSecrets(rawText.slice(0, 4000), secrets),
      },
      "llm_provider_error",
    );
  }
  if (rawText.length > 2_000_000) {
    throw new LlmError(502, "模型响应过大", undefined, "llm_invalid_response");
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(rawText);
  } catch {
    throw new LlmError(
      502,
      "模型服务返回的不是 JSON",
      undefined,
      "llm_invalid_response",
    );
  }

  const root = asRecord(parsed);
  const choices = root?.choices;
  if (!Array.isArray(choices) || choices.length === 0) {
    throw new LlmError(502, "模型响应缺少 choices", undefined, "llm_invalid_response");
  }
  const first = asRecord(choices[0]);
  const message = asRecord(first?.message);
  const content = contentFromMessage(message?.content);
  if (content.trim().length === 0) {
    throw new LlmError(502, "模型没有返回文本内容", undefined, "llm_empty_response");
  }

  const finishReason =
    typeof first?.finish_reason === "string" ? first.finish_reason : undefined;
  if (finishReason === "length") {
    throw new LlmError(
      502,
      "模型输出被截断，请减少每桶句数或提高 LLM_MAX_TOKENS",
      { finishReason },
      "llm_truncated",
    );
  }

  return {
    content,
    usage: parseUsage(root?.usage),
    finishReason,
  };
}

/**
 * Extracts the first JSON object from a model response. Tolerates Markdown
 * fences, leading prose and trailing commas, but does not repair arbitrary
 * syntax. Validation remains the caller's job.
 */
export function extractJsonObject(raw: string): unknown {
  let text = raw.replace(/^\uFEFF/, "").trim();
  if (text.startsWith("```")) {
    text = text.replace(/^```(?:json)?\s*/i, "");
    text = text.replace(/\s*```\s*$/, "");
  }
  const first = text.indexOf("{");
  const last = text.lastIndexOf("}");
  if (first < 0 || last <= first) {
    throw new ValidationError("模型输出中没有 JSON 对象", {
      issues: [{ path: "output", message: "未找到 { ... } JSON 对象" }],
    });
  }
  const candidate = text.slice(first, last + 1);
  let parsed: unknown;
  try {
    parsed = JSON.parse(candidate);
  } catch {
    try {
      parsed = JSON.parse(candidate.replace(/,\s*([}\]])/g, "$1"));
    } catch {
      throw new ValidationError("模型输出的 JSON 无法解析", {
        issues: [{ path: "output", message: "JSON 语法错误" }],
      });
    }
  }

  const record = asRecord(parsed);
  if (record && Object.prototype.hasOwnProperty.call(record, "quotes")) {
    return record.quotes;
  }
  return parsed;
}

function issuesFromError(error: ValidationError): ValidationIssue[] {
  const details = error.details as { issues?: ValidationIssue[] } | undefined;
  if (details?.issues && details.issues.length > 0) return details.issues;
  return [{ path: "output", message: error.message }];
}

/**
 * Calls the model and validates the result. A validation failure triggers one
 * repair call with the concrete issues; provider/network failures are not
 * retried here. This path is only reachable from cron or authenticated admin
 * requests.
 */
export async function generateQuoteBuckets(
  config: RuntimeConfig,
  prompt: PromptConfig,
  date: string,
  perBucket: number,
  fetcher: typeof fetch = fetch,
  deadlineAt: number = Date.now() + 10 * 60 * 1000,
  promptContext: GenerationPromptContext = {
    activeBuckets: BUCKET_NAMES,
    context: "",
    corpus: "",
    corpusUsed: [],
  },
): Promise<GeneratedBuckets> {
  const firstBudget = deadlineAt - Date.now();
  if (firstBudget < 1000) {
    throw new LlmError(
      504,
      "本次生成剩余时间不足，请稍后重试",
      undefined,
      "llm_timeout",
    );
  }

  const messages = buildPromptMessages(prompt, date, perBucket, promptContext);
  const first = await callChatCompletion(
    config,
    messages,
    fetcher,
    Math.min(config.timeoutMs, firstBudget),
  );

  try {
    const buckets = validatePartialQuoteBuckets(
      extractJsonObject(first.content),
      promptContext.activeBuckets,
      {
        minPerBucket: Math.min(perBucket, MIN_PER_BUCKET),
        maxPerBucket: 30,
      },
    );
    return {
      buckets,
      usage: first.usage,
      model: config.llmModel,
      attempts: 1,
    };
  } catch (error) {
    if (!(error instanceof ValidationError)) throw error;
    const issues = issuesFromError(error);
    const remaining = deadlineAt - Date.now();
    if (remaining < 8000) {
      throw new LlmError(
        502,
        "模型输出未通过校验，且剩余时间不足以安全重试",
        { issues },
        "llm_invalid_output",
      );
    }
    const repairMessages = buildRepairMessages(
      messages,
      first.content,
      issues,
      perBucket,
    );
    const second = await callChatCompletion(
      config,
      repairMessages,
      fetcher,
      Math.min(config.timeoutMs, remaining),
    );
    try {
      const buckets = validatePartialQuoteBuckets(
        extractJsonObject(second.content),
        promptContext.activeBuckets,
        {
          minPerBucket: Math.min(perBucket, MIN_PER_BUCKET),
          maxPerBucket: 30,
        },
      );
      return {
        buckets,
        usage: mergeUsage(first.usage, second.usage),
        model: config.llmModel,
        attempts: 2,
      };
    } catch (repairError) {
      if (repairError instanceof ValidationError) {
        throw new LlmError(
          502,
          "模型输出连续两次未通过台词池校验",
          { issues: issuesFromError(repairError) },
          "llm_invalid_output",
        );
      }
      throw repairError;
    }
  }
}
