import {
  GEMINI_RELAY_ORIGIN,
  isAllowedLlmOrigin,
  minQuotesPerBucket,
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

export interface LlmStreamCallbacks {
  stream?: boolean;
  hardTimeoutMs?: number;
  onReasoningDelta?: (delta: string) => void;
  onContentDelta?: (delta: string) => void;
}

export interface GenerateBucketsOptions {
  stream?: boolean;
  retryOnTimeout?: boolean;
  maxTimeoutRetries?: number;
  retryDelayMs?: number;
  onStatus?: (event: { phase: string; attempt: number; message: string }) => void;
  onReasoningDelta?: (delta: string, attempt: number) => void;
  onContentDelta?: (delta: string, attempt: number) => void;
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

export function isGeminiNativeBaseUrl(
  provider: LlmProviderId,
  baseUrl: string,
): boolean {
  if (provider !== "gemini") return false;
  try {
    const url = new URL(baseUrl);
    const path = url.pathname.replace(/\/+$/, "");
    return !/\/openai(?:\/v1)?$/i.test(path) && !/\/chat\/completions$/i.test(path);
  } catch {
    return false;
  }
}

export function geminiNativeUrl(
  baseUrl: string,
  model: string,
  stream: boolean,
): string {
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
  if (!/\/v1(?:beta|alpha)?$/i.test(path)) {
    path = `${path}/v1beta`;
  }
  url.pathname = `${path}/models/${encodeURIComponent(model)}:${
    stream ? "streamGenerateContent" : "generateContent"
  }`;
  if (stream) {
    url.searchParams.set("alt", "sse");
  }
  return url.toString();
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
  options?: { stream?: boolean },
): Record<string, unknown> {
  const provider = effectiveProviderFor(config, endpoint);
  const thinkingOn =
    config.thinkingEnabled && config.reasoningEffort !== "none";
  const stream = options?.stream === true;

  const payload: Record<string, unknown> = {
    model: config.llmModel,
    messages: formatMessagesForProvider(messages, provider),
    stream,
  };
  if (stream) {
    payload.stream_options = { include_usage: true };
  }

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

export function buildGeminiNativePayload(
  config: RuntimeConfig,
  messages: ChatMessage[],
): Record<string, unknown> {
  const systemParts: Array<{ text: string }> = [];
  const contents: Array<Record<string, unknown>> = [];

  for (const msg of messages) {
    if (msg.role === "system") {
      if (msg.content.trim().length > 0) {
        systemParts.push({ text: msg.content });
      }
      continue;
    }
    const parts: Array<Record<string, unknown>> = [];
    if (msg.content.length > 0) {
      const part: Record<string, unknown> = { text: msg.content };
      const googleMeta = asRecord(msg.extra_content?.google);
      if (
        msg.role === "assistant" &&
        typeof googleMeta?.thought_signature === "string" &&
        googleMeta.thought_signature.length > 0
      ) {
        part.thoughtSignature = googleMeta.thought_signature;
      }
      parts.push(part);
    }
    contents.push({
      role: msg.role === "assistant" ? "model" : "user",
      parts,
    });
  }

  const thinkingOn =
    config.thinkingEnabled && config.reasoningEffort !== "none";
  const generationConfig: Record<string, unknown> = {
    temperature: config.temperature,
    maxOutputTokens: config.maxTokens,
  };
  if (config.jsonMode) {
    generationConfig.responseMimeType = "application/json";
  }

  const thinkingConfig: Record<string, unknown> = {};
  if (thinkingOn) {
    thinkingConfig.includeThoughts = config.includeThoughts;
    if (/gemini-2\.5/i.test(config.llmModel)) {
      const budget = mapGemini25ThinkingBudget(config.reasoningEffort);
      if (budget !== undefined) {
        thinkingConfig.thinkingBudget = budget;
      }
    } else {
      const level = mapGeminiReasoningEffort(config.reasoningEffort);
      if (level !== undefined) {
        thinkingConfig.thinkingLevel = level.toUpperCase();
      }
    }
  } else if (/gemini-2\.5/i.test(config.llmModel)) {
    thinkingConfig.thinkingBudget = 0;
  } else {
    thinkingConfig.thinkingLevel = "MINIMAL";
  }
  generationConfig.thinkingConfig = thinkingConfig;

  const payload: Record<string, unknown> = {
    contents,
    generationConfig,
  };
  if (systemParts.length > 0) {
    payload.systemInstruction = { parts: systemParts };
  }
  return payload;
}

function parseGeminiNativeUsage(value: unknown): LlmUsage | undefined {
  const usage = asRecord(value);
  if (!usage) return undefined;
  const result: LlmUsage = {};
  if (typeof usage.promptTokenCount === "number") {
    result.promptTokens = usage.promptTokenCount;
  }
  if (typeof usage.candidatesTokenCount === "number") {
    result.completionTokens = usage.candidatesTokenCount;
  }
  if (typeof usage.thoughtsTokenCount === "number") {
    result.reasoningTokens = usage.thoughtsTokenCount;
  }
  if (typeof usage.totalTokenCount === "number") {
    result.totalTokens = usage.totalTokenCount;
  }
  return Object.keys(result).length > 0 ? result : undefined;
}

function normalizeGeminiFinishReason(raw: unknown): string | undefined {
  if (typeof raw !== "string" || raw.length === 0) return undefined;
  if (raw === "MAX_TOKENS") return "length";
  if (raw === "STOP") return "stop";
  return raw.toLowerCase();
}

function extractGeminiNativeChunk(
  root: Record<string, unknown>,
  onReasoning: (delta: string) => void,
  onContent: (delta: string) => void,
): {
  extraContent?: Record<string, unknown>;
  usage?: LlmUsage;
  finishReason?: string;
} {
  const usage = parseGeminiNativeUsage(root.usageMetadata);
  const candidates = root.candidates;
  if (!Array.isArray(candidates) || candidates.length === 0) {
    return { usage };
  }
  const first = asRecord(candidates[0]);
  if (!first) return { usage };
  const finishReason = normalizeGeminiFinishReason(first.finishReason);
  const contentObj = asRecord(first.content);
  const parts = contentObj?.parts;
  let extraContent: Record<string, unknown> | undefined;
  if (Array.isArray(parts)) {
    for (const rawPart of parts) {
      const part = asRecord(rawPart);
      if (!part) continue;
      if (typeof part.thoughtSignature === "string" && part.thoughtSignature.length > 0) {
        extraContent = deepMergeRecords(extraContent, {
          google: { thought_signature: part.thoughtSignature },
        });
      }
      const text = typeof part.text === "string" ? part.text : "";
      if (!text) continue;
      if (part.thought === true) {
        onReasoning(text);
      } else {
        onContent(text);
      }
    }
  }
  return { extraContent, usage, finishReason };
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

  for (const field of ["reasoning_content", "reasoning", "thought", "thinking"]) {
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

function deepMergeRecords(
  target: Record<string, unknown> | undefined,
  source: Record<string, unknown> | null,
): Record<string, unknown> | undefined {
  if (!source) return target;
  const out: Record<string, unknown> = target ? { ...target } : {};
  for (const [key, value] of Object.entries(source)) {
    const existingRecord = asRecord(out[key]);
    const incomingRecord = asRecord(value);
    if (existingRecord && incomingRecord) {
      out[key] = deepMergeRecords(existingRecord, incomingRecord);
    } else if (value !== undefined) {
      out[key] = value;
    }
  }
  return out;
}

class ThoughtTagStreamSplitter {
  private buffer = "";
  private activeTag: "thought" | "think" | null = null;

  push(
    chunk: string,
    onReasoning: (delta: string) => void,
    onContent: (delta: string) => void,
  ): void {
    if (!chunk) return;
    this.buffer += chunk;

    while (this.buffer.length > 0) {
      if (this.activeTag === null) {
        const lower = this.buffer.toLowerCase();
        const thoughtIdx = lower.indexOf("<thought>");
        const thinkIdx = lower.indexOf("<think>");
        let idx = -1;
        let tag: "thought" | "think" = "thought";
        if (thoughtIdx >= 0 && (thinkIdx < 0 || thoughtIdx < thinkIdx)) {
          idx = thoughtIdx;
          tag = "thought";
        } else if (thinkIdx >= 0) {
          idx = thinkIdx;
          tag = "think";
        }
        if (idx >= 0) {
          if (idx > 0) {
            onContent(this.buffer.slice(0, idx));
          }
          this.buffer = this.buffer.slice(idx + tag.length + 2);
          this.activeTag = tag;
          continue;
        }
        const lastLt = this.buffer.lastIndexOf("<");
        if (lastLt >= 0) {
          const tail = lower.slice(lastLt);
          if ("<thought>".startsWith(tail) || "<think>".startsWith(tail)) {
            if (lastLt > 0) {
              onContent(this.buffer.slice(0, lastLt));
            }
            this.buffer = this.buffer.slice(lastLt);
            break;
          }
        }
        onContent(this.buffer);
        this.buffer = "";
        break;
      }

      const closing = `</${this.activeTag}>`;
      const lower = this.buffer.toLowerCase();
      const closeIdx = lower.indexOf(closing);
      if (closeIdx >= 0) {
        if (closeIdx > 0) {
          onReasoning(this.buffer.slice(0, closeIdx));
        }
        this.buffer = this.buffer.slice(closeIdx + closing.length);
        this.activeTag = null;
        continue;
      }
      const lastLt = this.buffer.lastIndexOf("<");
      if (lastLt >= 0 && closing.startsWith(lower.slice(lastLt))) {
        if (lastLt > 0) {
          onReasoning(this.buffer.slice(0, lastLt));
        }
        this.buffer = this.buffer.slice(lastLt);
        break;
      }
      onReasoning(this.buffer);
      this.buffer = "";
      break;
    }
  }

  flush(
    onReasoning: (delta: string) => void,
    onContent: (delta: string) => void,
  ): void {
    if (this.buffer.length === 0) return;
    if (this.activeTag !== null) {
      onReasoning(this.buffer);
    } else {
      onContent(this.buffer);
    }
    this.buffer = "";
  }
}

const MAX_RESPONSE_CHARS = 4_000_000;

async function readSseChatCompletion(
  response: Response,
  secrets: Array<string | undefined>,
  callbacks: {
    onReasoningDelta?: (delta: string) => void;
    onContentDelta?: (delta: string) => void;
    onTokenSeen: () => void;
    onChunkActivity: (stats: { bytes: number; events: number }) => void;
  },
): Promise<{
  content: string;
  reasoningContent?: string;
  extraContent?: Record<string, unknown>;
  usage?: LlmUsage;
  finishReason?: string;
}> {
  if (!response.body) {
    throw new LlmError(502, "模型流式响应缺少响应体", undefined, "llm_invalid_response");
  }
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  const splitter = new ThoughtTagStreamSplitter();
  const reasoningParts: string[] = [];
  const contentParts: string[] = [];
  let extraContent: Record<string, unknown> | undefined;
  let usage: LlmUsage | undefined;
  let finishReason: string | undefined;
  let rawBytesRead = 0;
  let eventsSeen = 0;
  let lineBuffer = "";
  let dataLines: string[] = [];

  const emitReasoning = (delta: string) => {
    if (!delta) return;
    callbacks.onTokenSeen();
    reasoningParts.push(delta);
    callbacks.onReasoningDelta?.(redactSecrets(delta, secrets));
  };
  const emitContent = (delta: string) => {
    if (!delta) return;
    callbacks.onTokenSeen();
    contentParts.push(delta);
    callbacks.onContentDelta?.(redactSecrets(delta, secrets));
  };

  const processEvent = (rawData: string) => {
    const trimmed = rawData.trim();
    if (!trimmed) return;
    if (trimmed === "[DONE]") return;
    eventsSeen += 1;
    let parsed: unknown;
    try {
      parsed = JSON.parse(trimmed);
    } catch {
      return;
    }
    const root = asRecord(parsed);
    if (!root) return;
    const errObj = asRecord(root.error);
    if (errObj) {
      const errMsg =
        typeof errObj.message === "string" ? errObj.message : JSON.stringify(errObj);
      throw new LlmError(
        502,
        "模型流式响应返回错误",
        { detail: redactSecrets(errMsg.slice(0, 4000), secrets) },
        "llm_provider_error",
      );
    }
    if (Array.isArray(root.candidates) || root.usageMetadata !== undefined) {
      const nativeChunk = extractGeminiNativeChunk(root, emitReasoning, emitContent);
      if (nativeChunk.usage) usage = nativeChunk.usage;
      if (nativeChunk.finishReason) finishReason = nativeChunk.finishReason;
      if (nativeChunk.extraContent) {
        extraContent = deepMergeRecords(extraContent, nativeChunk.extraContent);
      }
      return;
    }
    const chunkUsage = parseUsage(root.usage);
    if (chunkUsage) {
      usage = chunkUsage;
    }
    const choices = root.choices;
    if (!Array.isArray(choices) || choices.length === 0) return;
    const first = asRecord(choices[0]);
    if (!first) return;
    if (typeof first.finish_reason === "string" && first.finish_reason.length > 0) {
      finishReason = first.finish_reason;
    }
    const delta = asRecord(first.delta) ?? asRecord(first.message);
    if (!delta) return;

    extraContent = deepMergeRecords(extraContent, asRecord(delta.extra_content));

    for (const field of ["reasoning_content", "reasoning", "thought", "thinking"]) {
      const val = delta[field];
      if (typeof val === "string" && val.length > 0) {
        emitReasoning(val);
      }
    }

    const rawDeltaContent = delta.content;
    if (typeof rawDeltaContent === "string") {
      splitter.push(rawDeltaContent, emitReasoning, emitContent);
    } else if (Array.isArray(rawDeltaContent)) {
      for (const part of rawDeltaContent) {
        if (typeof part === "string") {
          splitter.push(part, emitReasoning, emitContent);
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
          emitReasoning(text);
        } else {
          splitter.push(text, emitReasoning, emitContent);
        }
      }
    }
  };

  const processLine = (line: string) => {
    if (line === "") {
      if (dataLines.length > 0) {
        processEvent(dataLines.join("\n"));
        dataLines = [];
      }
      return;
    }
    if (line.startsWith(":")) return;
    if (line.startsWith("data:")) {
      dataLines.push(line.slice(5).replace(/^ /, ""));
    }
  };

  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      if (value && value.byteLength > 0) {
        rawBytesRead += value.byteLength;
        if (rawBytesRead > MAX_RESPONSE_CHARS * 2) {
          throw new LlmError(502, "模型响应过大", undefined, "llm_invalid_response");
        }
        lineBuffer += decoder.decode(value, { stream: true });
        const lines = lineBuffer.split(/\r?\n/);
        lineBuffer = lines.pop() ?? "";
        for (const line of lines) {
          processLine(line);
        }
        callbacks.onChunkActivity({ bytes: rawBytesRead, events: eventsSeen });
      }
    }
    lineBuffer += decoder.decode();
    if (lineBuffer.length > 0) {
      processLine(lineBuffer);
    }
    if (dataLines.length > 0) {
      processEvent(dataLines.join("\n"));
    }
    splitter.flush(emitReasoning, emitContent);
  } finally {
    try {
      await reader.cancel();
    } catch {
      // Ignore cancel errors on already-closed streams.
    }
  }

  const content = contentParts.join("").trim();
  const reasoning = reasoningParts.join("").trim();
  return {
    content,
    reasoningContent: reasoning.length > 0 ? reasoning : undefined,
    extraContent,
    usage,
    finishReason,
  };
}

export async function callChatCompletion(
  config: RuntimeConfig,
  messages: ChatMessage[],
  fetcher: typeof fetch = fetch,
  timeoutMs: number = config.timeoutMs,
  extraRedactionSecrets: Array<string | undefined> = [],
  options?: LlmStreamCallbacks,
): Promise<LlmCallResult> {
  if (!config.apiKey) {
    throw new ConfigError(
      `尚未配置 ${config.llmProvider} 的 API Key，无法生成台词`,
    );
  }

  const requestedTimeout = Number.isFinite(timeoutMs)
    ? timeoutMs
    : config.timeoutMs;
  const firstTokenTimeoutMs = Math.min(config.timeoutMs, requestedTimeout);
  const hardTimeoutMs = Math.max(
    firstTokenTimeoutMs,
    Number.isFinite(options?.hardTimeoutMs)
      ? (options?.hardTimeoutMs as number)
      : firstTokenTimeoutMs,
  );
  if (firstTokenTimeoutMs < 1000 || hardTimeoutMs < 1000) {
    throw new LlmError(
      504,
      "本次生成剩余时间不足，请稍后重试",
      undefined,
      "llm_timeout",
    );
  }

  const useStream = options?.stream === true;
  const geminiNative = isGeminiNativeBaseUrl(config.llmProvider, config.llmBaseUrl);
  const endpoint = geminiNative
    ? geminiNativeUrl(config.llmBaseUrl, config.llmModel, useStream)
    : chatCompletionsUrl(config.llmBaseUrl);
  if (!isAllowedLlmOrigin(endpoint, config.allowedLlmOrigins)) {
    throw new ConfigError(
      "LLM_BASE_URL 不在允许的服务商白名单内，已拒绝发送 API_KEY",
    );
  }
  const payload = geminiNative
    ? buildGeminiNativePayload(config, messages)
    : buildChatCompletionPayload(config, messages, endpoint, {
        stream: useStream,
      });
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
    "Content-Type": "application/json",
    Accept: useStream ? "text/event-stream, application/json" : "application/json",
  };
  if (geminiNative) {
    headers["x-goog-api-key"] = config.apiKey;
  } else {
    headers.Authorization = `Bearer ${config.apiKey}`;
  }
  if (isGeminiRelay && config.geminiProxyKey) {
    headers["X-Proxy-Key"] = config.geminiProxyKey;
  }

  const controller = new AbortController();
  let abortReason: "first_token" | "idle" | "hard" = "first_token";
  let sawFirstToken = false;

  let idleTimer: ReturnType<typeof setTimeout> | undefined = setTimeout(() => {
    abortReason = "first_token";
    controller.abort();
  }, firstTokenTimeoutMs);

  const hardTimer: ReturnType<typeof setTimeout> = setTimeout(() => {
    abortReason = "hard";
    controller.abort();
  }, hardTimeoutMs);

  const armChunkIdleTimer = () => {
    if (idleTimer !== undefined) clearTimeout(idleTimer);
    const chunkIdleMs = Math.max(firstTokenTimeoutMs, 60_000);
    idleTimer = setTimeout(() => {
      abortReason = "idle";
      controller.abort();
    }, chunkIdleMs);
  };

  let responseStatus: number | undefined;
  let responseContentType = "";
  let sseBytesSeen = 0;
  let sseEventsSeen = 0;
  let response: Response;
  let content = "";
  let reasoningContent: string | undefined;
  let extraContent: Record<string, unknown> | undefined;
  let usage: LlmUsage | undefined;
  let finishReason: string | undefined;

  try {
    response = await fetcher(endpoint, {
      method: "POST",
      headers,
      body: JSON.stringify(payload),
      redirect: "manual",
      signal: controller.signal,
    });
    responseStatus = response.status;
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

    const contentType = response.headers.get("content-type")?.toLowerCase() ?? "";
    responseContentType = contentType;
    if (!response.ok) {
      const errText = await response.text();
      throw new LlmError(
        502,
        "模型服务返回错误",
        {
          providerStatus: response.status,
          detail: redactSecrets(errText.slice(0, 4000), secrets),
        },
        "llm_provider_error",
      );
    }

    if (useStream && contentType.includes("text/event-stream")) {
      const sseResult = await readSseChatCompletion(response, secrets, {
        onReasoningDelta: options?.onReasoningDelta,
        onContentDelta: options?.onContentDelta,
        onTokenSeen: () => {
          if (!sawFirstToken) {
            sawFirstToken = true;
            armChunkIdleTimer();
          }
        },
        onChunkActivity: (stats) => {
          sseBytesSeen = stats.bytes;
          sseEventsSeen = stats.events;
          if (sawFirstToken) {
            armChunkIdleTimer();
          }
        },
      });
      content = sseResult.content;
      reasoningContent = sseResult.reasoningContent;
      extraContent = sseResult.extraContent;
      usage = sseResult.usage;
      finishReason = sseResult.finishReason;
    } else {
      const rawText = await response.text();
      if (rawText.length > MAX_RESPONSE_CHARS) {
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
      if (geminiNative && root && (Array.isArray(root.candidates) || root.usageMetadata !== undefined)) {
        const nativeThoughts: string[] = [];
        const nativeTexts: string[] = [];
        const nativeParsed = extractGeminiNativeChunk(
          root,
          (t) => nativeThoughts.push(t),
          (c) => nativeTexts.push(c),
        );
        content = nativeTexts.join("").trim();
        const rJoined = nativeThoughts.join("").trim();
        reasoningContent = rJoined.length > 0 ? rJoined : undefined;
        extraContent = nativeParsed.extraContent;
        usage = nativeParsed.usage;
        finishReason = nativeParsed.finishReason;
      } else {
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
        const extracted = extractMessageContentAndReasoning(message);
        content = extracted.content;
        reasoningContent = extracted.reasoningContent;
        extraContent = extracted.extraContent;
        usage = parseUsage(root?.usage);
        finishReason =
          typeof first?.finish_reason === "string" ? first.finish_reason : undefined;
      }
      if (reasoningContent) {
        options?.onReasoningDelta?.(redactSecrets(reasoningContent, secrets));
      }
      if (content) {
        options?.onContentDelta?.(redactSecrets(content, secrets));
      }
    }
  } catch (error) {
    if (error instanceof LlmError) throw error;
    const name = (error as { name?: string } | null)?.name;
    if (name === "AbortError") {
      const message =
        abortReason === "first_token"
          ? `模型首 token 超时（超过 ${Math.round(firstTokenTimeoutMs / 1000)} 秒未输出内容）`
          : abortReason === "idle"
            ? "模型流式传输中断超时，请检查中继网络或重试"
            : "模型思考与生成总耗时超过上限（10 分钟）";
      throw new LlmError(
        504,
        message,
        {
          reason: abortReason,
          httpStatus: responseStatus ?? null,
          contentType: responseContentType || null,
          sseBytesSeen,
          sseEventsSeen,
        },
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
    if (idleTimer !== undefined) clearTimeout(idleTimer);
    clearTimeout(hardTimer);
  }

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
    usage,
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

function delayMs(ms: number): Promise<void> {
  if (ms <= 0) return Promise.resolve();
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function callWithTimeoutRetry(
  config: RuntimeConfig,
  messages: ChatMessage[],
  fetcher: typeof fetch,
  deadlineAt: number,
  extraRedactionSecrets: Array<string | undefined>,
  options: {
    stream: boolean;
    retryOnTimeout: boolean;
    maxTimeoutRetries: number;
    retryDelayMs: number;
    attemptNumber: number;
    phaseLabel: string;
    onStatus?: (event: { phase: string; attempt: number; message: string }) => void;
    onReasoningDelta?: (delta: string, attempt: number) => void;
    onContentDelta?: (delta: string, attempt: number) => void;
  },
): Promise<{ result: LlmCallResult; callsMade: number }> {
  let retriesLeft = options.retryOnTimeout ? options.maxTimeoutRetries : 0;
  let callsMade = 0;

  while (true) {
    const remaining = deadlineAt - Date.now();
    if (remaining < 1000) {
      throw new LlmError(
        504,
        "本次生成剩余时间不足，请稍后重试",
        undefined,
        "llm_timeout",
      );
    }
    const currentAttempt = options.attemptNumber + callsMade;
    callsMade += 1;
    try {
      const result = await callChatCompletion(
        config,
        messages,
        fetcher,
        Math.min(config.timeoutMs, remaining),
        extraRedactionSecrets,
        {
          stream: options.stream,
          hardTimeoutMs: remaining,
          onReasoningDelta: options.onReasoningDelta
            ? (delta) => options.onReasoningDelta?.(delta, currentAttempt)
            : undefined,
          onContentDelta: options.onContentDelta
            ? (delta) => options.onContentDelta?.(delta, currentAttempt)
            : undefined,
        },
      );
      return { result, callsMade };
    } catch (error) {
      const isTimeout =
        error instanceof LlmError && error.code === "llm_timeout";
      if (!isTimeout || retriesLeft <= 0) {
        throw error;
      }
      const afterErrorRemaining = deadlineAt - Date.now();
      if (afterErrorRemaining < 5000) {
        throw error;
      }
      retriesLeft -= 1;
      const waitMs = Math.min(options.retryDelayMs, Math.max(0, afterErrorRemaining - 3000));
      options.onStatus?.({
        phase: "retrying",
        attempt: currentAttempt + 1,
        message: `${options.phaseLabel}超时，自动第 ${currentAttempt + 1} 次重试中…`,
      });
      await delayMs(waitMs);
    }
  }
}

/**
 * Calls the model and validates the result. A validation failure triggers one
 * repair call with the concrete issues; timeout failures are retried when
 * `retryOnTimeout` is enabled (e.g. automated cron generation).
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
  options?: GenerateBucketsOptions,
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

  const stream = options?.stream ?? true;
  const retryOnTimeout = options?.retryOnTimeout === true;
  const maxTimeoutRetries = options?.maxTimeoutRetries ?? 2;
  const retryDelayMs = options?.retryDelayMs ?? 1500;

  options?.onStatus?.({
    phase: "generating",
    attempt: 1,
    message: "已发起模型请求，等待首 token…",
  });

  const messages = buildPromptMessages(prompt, date, perBucket, promptContext);
  const firstCall = await callWithTimeoutRetry(
    config,
    messages,
    fetcher,
    deadlineAt,
    extraRedactionSecrets,
    {
      stream,
      retryOnTimeout,
      maxTimeoutRetries,
      retryDelayMs,
      attemptNumber: 1,
      phaseLabel: "首次生成",
      onStatus: options?.onStatus,
      onReasoningDelta: options?.onReasoningDelta,
      onContentDelta: options?.onContentDelta,
    },
  );
  const first = firstCall.result;
  let totalCalls = firstCall.callsMade;

  try {
    const buckets = validatePartialQuoteBuckets(
      extractJsonObject(first.content),
      promptContext.activeBuckets,
      {
        minPerBucket: minQuotesPerBucket(perBucket),
        maxPerBucket: 30,
      },
    );
    return {
      buckets,
      usage: first.usage,
      reasoningContent: first.reasoningContent,
      model: config.llmModel,
      attempts: totalCalls,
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
    options?.onStatus?.({
      phase: "repairing",
      attempt: totalCalls + 1,
      message: "首次输出未通过校验，正在自动修复重试…",
    });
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
    const secondCall = await callWithTimeoutRetry(
      config,
      repairMessages,
      fetcher,
      deadlineAt,
      extraRedactionSecrets,
      {
        stream,
        retryOnTimeout,
        maxTimeoutRetries,
        retryDelayMs,
        attemptNumber: totalCalls + 1,
        phaseLabel: "自动修复",
        onStatus: options?.onStatus,
        onReasoningDelta: options?.onReasoningDelta,
        onContentDelta: options?.onContentDelta,
      },
    );
    const second = secondCall.result;
    totalCalls += secondCall.callsMade;
    try {
      const buckets = validatePartialQuoteBuckets(
        extractJsonObject(second.content),
        promptContext.activeBuckets,
        {
          minPerBucket: minQuotesPerBucket(perBucket),
          maxPerBucket: 30,
        },
      );
      return {
        buckets,
        usage: mergeUsage(first.usage, second.usage),
        reasoningContent: second.reasoningContent ?? first.reasoningContent,
        model: config.llmModel,
        attempts: totalCalls,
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
