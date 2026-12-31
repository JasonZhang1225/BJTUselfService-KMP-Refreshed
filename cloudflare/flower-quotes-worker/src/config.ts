import {
  LLM_PROVIDER_IDS,
  REASONING_EFFORTS,
  type Env,
  type LlmProviderId,
  type ProviderPreset,
  type ReasoningEffort,
  type RuntimeConfig,
} from "./types.ts";

/** Wrangler cron is UTC. 00:05 Asia/Shanghai == 16:05 UTC (previous day). */
export const DEFAULT_CRON = "5 16 * * *";
export const TIME_ZONE = "Asia/Shanghai";
export const SERVICE_NAME = "flower-quotes-worker";

export const MIN_PER_BUCKET = 5;
export const MAX_PER_BUCKET = 30;
export const DEFAULT_PER_BUCKET = 20;

/** Persisted `quotesPerBucket` in `config:prompt` accepts 8–30. */
export const MIN_QUOTES_PER_BUCKET_CONFIG = 8;
export const MAX_QUOTES_PER_BUCKET_CONFIG = 30;

/**
 * Dynamic validation floor: a 20-quote batch should not fail wholesale just
 * because a few lines were filtered by the 18-char rule.
 */
export function minQuotesPerBucket(perBucket: number): number {
  return Math.max(5, Math.min(12, Math.ceil(perBucket * 0.6)));
}

export const MIN_LLM_MAX_TOKENS = 256;
export const MAX_LLM_MAX_TOKENS = 65_536;
/** Enough for 10 buckets × 20 quotes plus high/xhigh reasoning (~16k+ tokens). */
export const DEFAULT_LLM_MAX_TOKENS = 65_536;

export const MIN_LLM_TIMEOUT_MS = 3_000;
export const MAX_LLM_TIMEOUT_MS = 600_000;
/** Allow up to 10 minutes for buffered relays (ChunChun relay flushes on completion). */
export const DEFAULT_LLM_TIMEOUT_MS = 600_000;
export const GENERATION_TOTAL_BUDGET_MS = 10 * 60 * 1000;

export const MAX_PROMPT_SYSTEM_CHARS = 12_000;
export const MAX_PROMPT_USER_CHARS = 20_000;
export const MAX_ADMIN_JSON_BYTES = 256 * 1024;
export const MAX_CORPUS_JSON_BYTES = 2 * 1024 * 1024;
export const MAX_PROMPT_JSON_BYTES = 64 * 1024;

export const GEMINI_OFFICIAL_ORIGIN = "https://generativelanguage.googleapis.com";
export const GEMINI_RELAY_ORIGIN = "https://gemini.540832606.xyz";
export const GEMINI_RELAY_BASE_URL = `${GEMINI_RELAY_ORIGIN}/v1beta`;

export const PROVIDER_PRESETS: Readonly<Record<"deepseek" | "gemini", ProviderPreset>> = {
  deepseek: {
    id: "deepseek",
    label: "DeepSeek",
    baseUrl: "https://api.deepseek.com/v1",
    origin: "https://api.deepseek.com",
    defaultModel: "deepseek-flash",
    defaultThinkingEnabled: true,
    defaultReasoningEffort: "max",
    defaultIncludeThoughts: false,
    supportedEfforts: ["none", "low", "high", "max"],
    supportsIncludeThoughts: false,
  },
  gemini: {
    id: "gemini",
    label: "Gemini",
    baseUrl: GEMINI_RELAY_BASE_URL,
    origin: GEMINI_RELAY_ORIGIN,
    defaultModel: "gemini-4-neon",
    defaultThinkingEnabled: true,
    defaultReasoningEffort: "high",
    defaultIncludeThoughts: true,
    supportedEfforts: ["none", "minimal", "low", "medium", "high", "xhigh"],
    supportsIncludeThoughts: true,
  },
};

export const PRESET_PROVIDER_ORIGINS: readonly string[] = [
  PROVIDER_PRESETS.deepseek.origin,
  GEMINI_RELAY_ORIGIN,
  GEMINI_OFFICIAL_ORIGIN,
];

function trimmed(value: string | undefined): string | undefined {
  if (typeof value !== "string") return undefined;
  const result = value.trim();
  return result.length > 0 ? result : undefined;
}

function intInRange(
  raw: string | undefined,
  fallback: number,
  min: number,
  max: number,
): number {
  if (raw === undefined || raw.trim() === "") return fallback;
  const parsed = Number(raw);
  if (!Number.isFinite(parsed)) return fallback;
  return Math.min(max, Math.max(min, Math.trunc(parsed)));
}

function floatInRange(
  raw: string | undefined,
  fallback: number,
  min: number,
  max: number,
): number {
  if (raw === undefined || raw.trim() === "") return fallback;
  const parsed = Number(raw);
  if (!Number.isFinite(parsed)) return fallback;
  return Math.min(max, Math.max(min, parsed));
}

function boolValue(raw: string | undefined, fallback: boolean): boolean {
  if (raw === undefined || raw.trim() === "") return fallback;
  const normalized = raw.trim().toLowerCase();
  if (["1", "true", "yes", "on"].includes(normalized)) return true;
  if (["0", "false", "no", "off"].includes(normalized)) return false;
  return fallback;
}

export function originOfHttpsUrl(raw: string): string | null {
  try {
    const url = new URL(raw.trim());
    if (url.protocol !== "https:" || url.username || url.password) return null;
    return url.origin.toLowerCase();
  } catch {
    return null;
  }
}

export function inferProviderFromBaseUrl(baseUrl: string): LlmProviderId {
  const origin = originOfHttpsUrl(baseUrl);
  if (origin === PROVIDER_PRESETS.deepseek.origin) return "deepseek";
  if (origin === GEMINI_OFFICIAL_ORIGIN || origin === GEMINI_RELAY_ORIGIN) {
    return "gemini";
  }
  return "custom";
}

/** Allowlisting a relay for HTTP traffic never authorizes a provider's Worker Secret there. */
export function officialProviderOrigin(provider: LlmProviderId): string | undefined {
  if (provider === "deepseek") return PROVIDER_PRESETS.deepseek.origin;
  if (provider === "gemini") return GEMINI_OFFICIAL_ORIGIN;
  return undefined;
}

/** An explicitly configured custom gateway may use a provider's wire format,
 * but never a provider-specific environment key. Known origins cannot be relabelled. */
export function providerForEndpoint(config: RuntimeConfig, baseUrl: string): LlmProviderId {
  const known = inferProviderFromBaseUrl(baseUrl);
  const origin = originOfHttpsUrl(baseUrl);
  if (known === "custom" && origin && origin === originOfHttpsUrl(config.defaultEnvBaseUrl)) {
    return config.llmProvider;
  }
  return known;
}

export function parseProviderId(
  raw: string | undefined,
  fallbackBaseUrl: string,
): LlmProviderId {
  const value = trimmed(raw)?.toLowerCase();
  if (value && (LLM_PROVIDER_IDS as readonly string[]).includes(value)) {
    return value as LlmProviderId;
  }
  return inferProviderFromBaseUrl(fallbackBaseUrl);
}

export function defaultThinkingEnabledFor(provider: LlmProviderId): boolean {
  if (provider === "deepseek") return PROVIDER_PRESETS.deepseek.defaultThinkingEnabled;
  if (provider === "gemini") return PROVIDER_PRESETS.gemini.defaultThinkingEnabled;
  return false;
}

export function defaultReasoningEffortFor(provider: LlmProviderId): ReasoningEffort {
  if (provider === "deepseek") return PROVIDER_PRESETS.deepseek.defaultReasoningEffort;
  if (provider === "gemini") return PROVIDER_PRESETS.gemini.defaultReasoningEffort;
  return "";
}

function parseReasoningEffort(
  raw: string | undefined,
  fallback: ReasoningEffort,
): ReasoningEffort {
  if (raw === undefined) return fallback;
  const value = raw.trim().toLowerCase();
  if ((REASONING_EFFORTS as readonly string[]).includes(value)) {
    return value as ReasoningEffort;
  }
  return fallback;
}

export function parseAllowedLlmOrigins(
  raw: string | undefined,
  defaultBaseUrl: string,
): string[] {
  const result = new Set<string>();
  const trimmedRaw = trimmed(raw);
  if (trimmedRaw) {
    for (const part of trimmedRaw.split(",")) {
      const origin = originOfHttpsUrl(part);
      if (origin) result.add(origin);
    }
  } else {
    const defaultOrigin = originOfHttpsUrl(defaultBaseUrl);
    if (defaultOrigin) result.add(defaultOrigin);
    for (const presetOrigin of PRESET_PROVIDER_ORIGINS) {
      result.add(presetOrigin);
    }
  }
  return Array.from(result);
}

export function isAllowedLlmOrigin(
  baseUrl: string,
  allowedOrigins: readonly string[],
): boolean {
  const origin = originOfHttpsUrl(baseUrl);
  if (!origin) return false;
  return allowedOrigins.includes(origin);
}

/**
 * Reads non-secret configuration plus secret presence. Secret values are kept
 * only in memory and are never serialized into a response.
 */
export function readConfig(env: Env): RuntimeConfig {
  const llmBaseUrl =
    trimmed(env.LLM_BASE_URL) ?? PROVIDER_PRESETS.deepseek.baseUrl;
  const llmProvider = parseProviderId(env.LLM_PROVIDER, llmBaseUrl);
  const defaultThinking = defaultThinkingEnabledFor(llmProvider);
  const defaultEffort = defaultReasoningEffortFor(llmProvider);
  const defaultModel =
    llmProvider === "gemini"
      ? PROVIDER_PRESETS.gemini.defaultModel
      : PROVIDER_PRESETS.deepseek.defaultModel;

  return {
    apiKey: trimmed(env.API_KEY),
    deepseekApiKey: trimmed(env.DEEPSEEK_API_KEY),
    geminiApiKey: trimmed(env.GEMINI_API_KEY),
    geminiProxyKey: trimmed(env.GEMINI_PROXY_KEY),
    adminToken: trimmed(env.ADMIN_TOKEN),
    llmProvider,
    llmBaseUrl,
    defaultEnvBaseUrl: llmBaseUrl,
    allowedLlmOrigins: parseAllowedLlmOrigins(
      env.ALLOWED_LLM_ORIGINS,
      llmBaseUrl,
    ),
    llmModel: trimmed(env.LLM_MODEL) ?? defaultModel,
    thinkingEnabled: boolValue(env.LLM_THINKING_ENABLED, defaultThinking),
    reasoningEffort: parseReasoningEffort(
      env.LLM_REASONING_EFFORT,
      defaultEffort,
    ),
    includeThoughts: boolValue(env.LLM_INCLUDE_THOUGHTS, false),
    perBucket: intInRange(
      env.QUOTES_PER_BUCKET,
      DEFAULT_PER_BUCKET,
      MIN_PER_BUCKET,
      MAX_PER_BUCKET,
    ),
    temperature: floatInRange(env.LLM_TEMPERATURE, 0.8, 0, 2),
    jsonMode: boolValue(env.LLM_JSON_MODE, true),
    maxTokens: intInRange(
      env.LLM_MAX_TOKENS,
      DEFAULT_LLM_MAX_TOKENS,
      MIN_LLM_MAX_TOKENS,
      MAX_LLM_MAX_TOKENS,
    ),
    timeoutMs: intInRange(
      env.LLM_TIMEOUT_MS,
      DEFAULT_LLM_TIMEOUT_MS,
      MIN_LLM_TIMEOUT_MS,
      MAX_LLM_TIMEOUT_MS,
    ),
  };
}
