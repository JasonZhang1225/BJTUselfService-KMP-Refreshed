import type { Env, RuntimeConfig } from "./types.ts";

/** Wrangler cron is UTC. 00:05 Asia/Shanghai == 16:05 UTC (previous day). */
export const DEFAULT_CRON = "5 16 * * *";
export const TIME_ZONE = "Asia/Shanghai";
export const SERVICE_NAME = "flower-quotes-worker";

export const MIN_PER_BUCKET = 5;
export const MAX_PER_BUCKET = 20;
export const DEFAULT_PER_BUCKET = 8;

export const MAX_PROMPT_SYSTEM_CHARS = 12_000;
export const MAX_PROMPT_USER_CHARS = 20_000;
export const MAX_ADMIN_JSON_BYTES = 256 * 1024;
export const MAX_CORPUS_JSON_BYTES = 2 * 1024 * 1024;
export const MAX_PROMPT_JSON_BYTES = 64 * 1024;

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
    if (url.protocol !== "https:") return null;
    return url.origin.toLowerCase();
  } catch {
    return null;
  }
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
    trimmed(env.LLM_BASE_URL) ?? "https://api.deepseek.com/v1";
  return {
    apiKey: trimmed(env.API_KEY),
    adminToken: trimmed(env.ADMIN_TOKEN),
    llmBaseUrl,
    allowedLlmOrigins: parseAllowedLlmOrigins(
      env.ALLOWED_LLM_ORIGINS,
      llmBaseUrl,
    ),
    llmModel: trimmed(env.LLM_MODEL) ?? "deepseek-flash",
    perBucket: intInRange(
      env.QUOTES_PER_BUCKET,
      DEFAULT_PER_BUCKET,
      MIN_PER_BUCKET,
      MAX_PER_BUCKET,
    ),
    temperature: floatInRange(env.LLM_TEMPERATURE, 0.8, 0, 2),
    jsonMode: boolValue(env.LLM_JSON_MODE, true),
    maxTokens: intInRange(env.LLM_MAX_TOKENS, 3000, 256, 8192),
    timeoutMs: intInRange(env.LLM_TIMEOUT_MS, 25_000, 3000, 28_000),
  };
}
