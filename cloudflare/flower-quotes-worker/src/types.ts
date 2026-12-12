/**
 * Shared types for the flower-quotes worker.
 *
 * Keep this file free of Cloudflare-specific imports so the core can be
 * exercised with Node's built-in test runner.
 */

export const BUCKET_NAMES = [
  "URGENT_DDL",
  "LATE_NIGHT",
  "FRIDAY_FINISHED",
  "FINISHED_HEAVY_DAY",
  "FINISHED_TODAY",
  "FREE_WEEKDAY",
  "FREE_WEEKEND",
] as const;

export type BucketName = (typeof BUCKET_NAMES)[number];

export type QuoteBuckets = Record<BucketName, string[]>;

/**
 * Public JSON contract. `version` is the *contract* version and must stay 1;
 * content freshness is expressed by `date` + `updatedAt`.
 */
export interface FlowerQuotes {
  version: 1;
  date: string;
  updatedAt: number;
  buckets: QuoteBuckets;
}

export interface PromptConfig {
  systemPrompt: string;
  userPrompt: string;
  updatedAt: number;
}

export interface PromptReadResult {
  config: PromptConfig;
  isDefault: boolean;
  warning?: string;
}

export interface LlmUsage {
  promptTokens?: number;
  completionTokens?: number;
  totalTokens?: number;
}

export type GenerationTrigger = "cron" | "admin";

export interface LastRun {
  attemptedAt: string;
  finishedAt: string;
  trigger: GenerationTrigger;
  ok: boolean;
  model: string;
  durationMs: number;
  counts?: Record<BucketName, number>;
  totalQuotes?: number;
  usage?: LlmUsage;
  error?: string;
}

export interface RuntimeConfig {
  apiKey?: string;
  adminToken?: string;
  llmBaseUrl: string;
  llmModel: string;
  perBucket: number;
  temperature: number;
  jsonMode: boolean;
  maxTokens: number;
  timeoutMs: number;
}

/**
 * Minimal KV surface used by the worker. `wrangler.toml` binds the real
 * `KVNamespace`; tests use an in-memory implementation.
 */
export interface KVLike {
  get(
    key: string,
    options?: { type?: "text" | "json"; cacheTtl?: number },
  ): Promise<unknown>;
  put(
    key: string,
    value: string,
    options?: { expirationTtl?: number },
  ): Promise<void>;
  delete(key: string): Promise<void>;
}

export interface Env {
  FLOWER_KV: KVLike;
  API_KEY?: string;
  ADMIN_TOKEN?: string;
  LLM_BASE_URL?: string;
  LLM_MODEL?: string;
  QUOTES_PER_BUCKET?: string;
  LLM_TEMPERATURE?: string;
  LLM_JSON_MODE?: string;
  LLM_MAX_TOKENS?: string;
  LLM_TIMEOUT_MS?: string;
}

export interface ExecutionContextLike {
  waitUntil(promise: Promise<unknown>): void;
  passThroughOnException(): void;
}

export interface ScheduledControllerLike {
  cron: string;
  scheduledTime: number;
}

export interface ChatMessage {
  role: "system" | "user" | "assistant";
  content: string;
}

export interface GenerationOptions {
  trigger: GenerationTrigger;
  publish: boolean;
  date?: string;
  perBucket?: number;
  expectedUpdatedAt?: number;
  fetcher?: typeof fetch;
}

export interface GenerationOutcome {
  draft: FlowerQuotes;
  published?: FlowerQuotes;
  run: LastRun;
  prompt: PromptConfig;
  isDefaultPrompt: boolean;
  usage?: LlmUsage;
}

export type Fetcher = typeof fetch;
