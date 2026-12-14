import {
  GEMINI_RELAY_ORIGIN,
  MIN_PER_BUCKET,
  isAllowedLlmOrigin,
} from "./config.ts";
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
  LlmProviderId,
  LlmUsage,
  PromptConfig,
  QuoteBuckets,
  ReasoningEffort,
  RuntimeConfig,
} from "./types.ts";

export interface LlmCallResult {
  content: string;
  reasoningContent?: string;
  extraContent?: Record<string, unknown>;
  usage?: LlmUsage;
  finishReason?: string;
}

export interface GeneratedBuckets {
  buckets: Partial<QuoteBuckets>;
  usage?: LlmUsage;
  reasoningContent?: string;
  model: string;
  attempts: number;
}

export interface GenerationPromptContext {
  activeBuckets: readonly BucketName[];
  context: string;
  corpus: string;
  corpusUsed: string[];
}

const DEEPSEEK_NON_THINKING_MAX_TOKENS = 8_192;
const MAX_STORED_REASONING_CHARS = 12_000;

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

function effectiveProviderFor(
  config: RuntimeConfig,
  endpoint: string,
): LlmProviderId {
  const url = new URL(endpoint);
  const hostname = url.hostname.toLowerCase();
  if (hostname === "api.deepseek.com") return "deepseek";
  if (
    hostname === "generativelanguage.googleapis.com" ||
    url.origin.toLowerCase() === GEMINI_RELAY_ORIGIN
  ) {
    return "gemini";
  }
  return config.llmProvider;
}

function mapDeepSeekEffort(effort: ReasoningEffort): "low" | "high" | "max" | undefined {
  if (effort === "" || effort === "none") return undefined;
  if (effort === "minimal" || effort === "low") return "low";
  if (effort === "medium" || effort === "high" || effort === "xhigh") return "high";
  return "max";
}

function mapGeminiReasoningEffort(
  effort: ReasoningEffort,
): "minimal" | "low" | "medium" | "high" | "xhigh" | undefined {
  if (effort === "" || effort === "none") return undefined;
  if (effort === "max") return "high";
  return effort;
}

function mapGemini25ThinkingBudget(effort: ReasoningEffort): number | undefined {
  switch (effort) {
    case "minimal":
    case "low":
      return 1024;
    case "medium":
      return 8192;
    case "high":
    case "xhigh":
    case "max":
      return 24576;
    default:
      return undefined;
  }
}

function formatMessagesForProvider(
  messages: ChatMessage[],
  provider: LlmProviderId,
): Array<Record<string, unknown>> {
  return messages.map((msg) => {
    const out: Record<string, unknown> = {
      role: msg.role,
      content: msg.content,
    };
    if (msg.role === "assistant") {
      if (provider === "deepseek" || provider === "custom") {
        if (typeof msg.reasoning_content === "string" && msg.reasoning_content.length > 0) {
          out.reasoning_content = msg.reasoning_content;
        }
      }
      if (provider === "gemini") {
        if (msg.extra_content && Object.keys(msg.extra_content).length > 0) {
          out.extra_content = msg.extra_content;
        }
      }
    }
    return out;
  });
}

/**
 * Builds the OpenAI-compatible request payload tailored for DeepSeek, Gemini,
 * or generic custom providers, ensuring mutually exclusive parameters are never
 * mixed (e.g. Gemini `reasoning_effort` vs `extra_body.google.thinking_config`).
 */
export function buildChatCompletionPayload(
  config: RuntimeConfig,
  messages: ChatMessage[],
  endpoint: string,
): Record<string, unknown> {
  const provider = effectiveProviderFor(config, endpoint);
  const thinkingOn =
    config.thinkingEnabled && config.reasoningEffort !== "none";

  const payload: Record<string, unknown> = {
    model: config.llmModel,
    messages: formatMessagesForProvider(messages, provider),
    stream: false,
  };

  if (provider === "deepseek") {
    if (thinkingOn) {
      payload.thinking = { type: "enabled" };
      const dsEffort = mapDeepSeekEffort(config.reasoningEffort);
      if (dsEffort) {
        payload.reasoning_effort = dsEffort;
      }
      payload.max_tokens = config.maxTokens;
    } else {
      payload.thinking = { type: "disabled" };
      payload.temperature = config.temperature;
      payload.max_tokens = Math.min(
        config.maxTokens,
        DEEPSEEK_NON_THINKING_MAX_TOKENS,
      );
    }
  } else if (provider === "gemini") {
    payload.temperature = config.temperature;
    payload.max_tokens = config.maxTokens;
    if (config.includeThoughts && thinkingOn) {
      const thinkingConfig: Record<string, unknown> = {
        include_thoughts: true,
      };
      if (/gemini-2\.5/i.test(config.llmModel)) {
        const budget = mapGemini25ThinkingBudget(config.reasoningEffort);
        if (budget !== undefined) {
          thinkingConfig.thinking_budget = budget;
        }
      } else {
        const level = mapGeminiReasoningEffort(config.reasoningEffort);
        if (level !== undefined) {
          thinkingConfig.thinking_level = level;
        }
      }
      payload.extra_body = {
        google: {
          thinking_config: thinkingConfig,
        },
      };
    } else if (!thinkingOn) {
      payload.reasoning_effort = "none";
    } else {
      const geminiEffort = mapGeminiReasoningEffort(config.reasoningEffort);
      if (geminiEffort) {
        payload.reasoning_effort = geminiEffort;
      }
    }
  } else {
    payload.temperature = config.temperature;
    payload.max_tokens = config.maxTokens;
    if (thinkingOn && config.reasoningEffort) {
      payload.reasoning_effort = config.reasoningEffort;
    }
  }

  if (config.jsonMode) {
    payload.response_format = { type: "json_object" };
  }
  return payload;
}

function parseUsage(value: unknown): LlmUsage | undefined {
  const usage = asRecord(value);
  if (!usage) return undefined;
  const promptTokens = usage.prompt_tokens;
  const completionTokens = usage.completion_tokens;
  const totalTokens = usage.total_tokens;
  const completionDetails = asRecord(usage.completion_tokens_details);
  const reasoningTokens = completionDetails?.reasoning_tokens;
  const result: LlmUsage = {};
  if (typeof promptTokens === "number") result.promptTokens = promptTokens;
  if (typeof completionTokens === "number") {
    result.completionTokens = completionTokens;
  }
  if (typeof reasoningTokens === "number") {
    result.reasoningTokens = reasoningTokens;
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
    reasoningTokens: merge(first.reasoningTokens, second.reasoningTokens),
    totalTokens: merge(first.totalTokens, second.totalTokens),
  };
}

function stripInlineThoughtTags(raw: string): {
  content: string;
  thoughts: string[];
} {
  const thoughts: string[] = [];
  const cleaned = raw.replace(
    /<(thought|think)>([\s\S]*?)<\/\1>/gi,
    (_match, _tag: string, inner: string) => {
      const trimmed = inner.trim();
      if (trimmed.length > 0) thoughts.push(trimmed);
      return "";
    },
  );
  return { content: cleaned.trim(), thoughts };
}

function extractMessageContentAndReasoning(message: Record<string, unknown> | null): {
  content: string;
  reasoningContent?: string;
  extraContent?: Record<string, unknown>;
} {
  if (!message) return { content: "" };
  const thoughts: string[] = [];

  for (const field of ["reasoning_content", "reasoning"]) {
    const value = message[field];
    if (typeof value === "string" && value.trim().length > 0) {
      thoughts.push(value.trim());
    }
  }

  let content = "";
  const rawContent = message.content;
  if (typeof rawContent === "string") {
    content = rawContent;
  } else if (Array.isArray(rawContent)) {
    const textParts: string[] = [];
    for (const part of rawContent) {
      if (typeof part === "string") {
        textParts.push(part);
        continue;
      }
      const record = asRecord(part);
      if (!record) continue;
      const text = typeof record.text === "string" ? record.text : "";
      if (!text) continue;
      const isThought =
        record.thought === true ||
        record.type === "thought" ||
        record.type === "reasoning";
      if (isThought) {
        if (text.trim().length > 0) thoughts.push(text.trim());
      } else {
        textParts.push(text);
      }
    }
    content = textParts.join("");
  }

  const stripped = stripInlineThoughtTags(content);
  if (stripped.thoughts.length > 0) {
    thoughts.push(...stripped.thoughts);
  }
  content = stripped.content;

  const extraContent = asRecord(message.extra_content) ?? undefined;
  const reasoningContent =
    thoughts.length > 0 ? thoughts.join("\n\n") : undefined;

  return { content, reasoningContent, extraContent };
}

export async function callChatCompletion(
  config: RuntimeConfig,
  messages: ChatMessage[],
  fetcher: typeof fetch = fetch,
  timeoutMs: number = config.timeoutMs,
  extraRedactionSecrets: Array<string | undefined> = [],
): Promise<LlmCallResult> {
  if (!config.apiKey) {
    throw new ConfigError(
      `尚未配置 ${config.llmProvider} 的 API Key，无法生成台词`,
    );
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
    throw new ConfigError(
      "LLM_BASE_URL 不在允许的服务商白名单内，已拒绝发送 API_KEY",
    );
  }
  const payload = buildChatCompletionPayload(config, messages, endpoint);
  const endpointUrl = new URL(endpoint);
  const isGeminiRelay =
    endpointUrl.origin.toLowerCase() === GEMINI_RELAY_ORIGIN;
  if (
    isGeminiRelay &&
    !config.geminiProxyKey &&
    !endpointUrl.pathname.startsWith("/k/")
  ) {
    throw new ConfigError(
      "尚未配置 GEMINI_PROXY_KEY，无法访问春川 Gemini 出站中继",
    );
  }
  const secrets = [
    config.apiKey,
    config.deepseekApiKey,
    config.geminiApiKey,
    config.geminiProxyKey,
    config.adminToken,
    ...extraRedactionSecrets,
  ];
  const headers: Record<string, string> = {
    Authorization: `Bearer ${config.apiKey}`,
    "Content-Type": "application/json",
    Accept: "application/json",
  };
  if (isGeminiRelay && config.geminiProxyKey) {
    headers["X-Proxy-Key"] = config.geminiProxyKey;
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
      headers,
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
        "模型请求超时，请提高超时时间、调低思考强度或减少每桶句数",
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
          secrets,
        ),
      },
      "llm_network_error",
    );
  } finally {
    clearTimeout(timer);
  }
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
  if (rawText.length > 4_000_000) {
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
    throw new LlmError(
      502,
      "模型响应缺少 choices",
      undefined,
      "llm_invalid_response",
    );
  }
  const first = asRecord(choices[0]);
  const message = asRecord(first?.message);
  const { content, reasoningContent, extraContent } =
    extractMessageContentAndReasoning(message);
  const finishReason =
    typeof first?.finish_reason === "string" ? first.finish_reason : undefined;
  if (finishReason === "length") {
    throw new LlmError(
      502,
      "模型输出被截断（思考 + 正文超出 max_tokens），请提高输出上限或调低思考强度",
      { finishReason },
      "llm_truncated",
    );
  }
  if (content.trim().length === 0) {
    throw new LlmError(
      502,
      "模型没有返回文本内容",
      undefined,
      "llm_empty_response",
    );
  }

  return {
    content,
    reasoningContent: reasoningContent
      ? redactSecrets(reasoningContent, secrets).slice(
          0,
          MAX_STORED_REASONING_CHARS,
        )
      : undefined,
    extraContent,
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
  extraRedactionSecrets: Array<string | undefined> = [],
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
    extraRedactionSecrets,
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
      reasoningContent: first.reasoningContent,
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
      {
        reasoningContent: first.reasoningContent,
        extraContent: first.extraContent,
      },
    );
    const second = await callChatCompletion(
      config,
      repairMessages,
      fetcher,
      Math.min(config.timeoutMs, remaining),
      extraRedactionSecrets,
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
        reasoningContent: second.reasoningContent ?? first.reasoningContent,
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
