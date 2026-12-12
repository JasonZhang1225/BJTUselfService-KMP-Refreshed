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

export const QUOTE_SOURCES = [
  "ai_generated",
  "mixed_override",
  "manual_override",
  "worker_fallback",
] as const;

export type QuoteSource = (typeof QUOTE_SOURCES)[number];

/**
 * Public JSON contract v2. `version` is the contract version; content
 * freshness is expressed by `date`, `updatedAt` and `revision`.
 * `revision` is `${date}-${updatedAt}` and is also the strong ETag seed.
 */
export interface FlowerQuotes {
  version: 2;
  date: string;
  updatedAt: number;
  revision: string;
  source: QuoteSource;
  contextLabel: string;
  activeBuckets: BucketName[];
  corpusUsed: string[];
  buckets: QuoteBuckets;
}

/**
 * Legacy v1 projection served on `/api/v1/quotes/latest` for older clients.
 */
export interface FlowerQuotesV1 {
  version: 1;
  date: string;
  updatedAt: number;
  buckets: QuoteBuckets;
}

/**
 * Stored draft payload with an explicit optimistic-lock revision so publishing
 * a preview never silently publishes a newer draft from another tab/run.
 */
export interface FlowerQuotesDraft extends FlowerQuotes {
  draftRevision: string;
}

/**
 * A whole-document reference corpus stored under KV `config:corpus`.
 * `content` may be raw lyrics or prose, including LRC timestamps; it is
 * cleaned and sampled per generation, never tokenized.
 */
export interface CorpusEntry {
  id: string;
  name: string;
  enabled: boolean;
  pinned: boolean;
  note: string;
  content: string;
}

export interface CorpusReadResult {
  entries: CorpusEntry[];
  isDefault: boolean;
  warning?: string;
}

export interface CorpusSample {
  text: string;
  usedNames: string[];
}

export interface PromptConfig {
  systemPrompt: string;
  userPrompt: string;
  /** OpenAI-compatible base URL. Empty means "use the Worker env value". */
  baseUrl: string;
  /** Model id. Empty means "use the Worker env value". */
  model: string;
  /** Optional campus calendar / phase label, e.g. `第13教学周 · 临近期末`. */
  campusPhase: string;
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

export type GenerationScope = "today" | "all";

export interface LastRun {
  attemptedAt: string;
  finishedAt: string;
  trigger: GenerationTrigger;
  ok: boolean;
  model: string;
  durationMs: number;
  counts?: Partial<Record<BucketName, number>>;
  totalQuotes?: number;
  usage?: LlmUsage;
  error?: string;
}

export interface RuntimeConfig {
  apiKey?: string;
  adminToken?: string;
  llmBaseUrl: string;
  allowedLlmOrigins: string[];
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
  ALLOWED_LLM_ORIGINS?: string;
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
  /** `today` follows weekday bucket rules; `all` regenerates 7 buckets. */
  scope?: GenerationScope;
  date?: string;
  perBucket?: number;
  expectedUpdatedAt?: number;
  fetcher?: typeof fetch;
}

export interface GenerationOutcome {
  draft: FlowerQuotesDraft;
  published?: FlowerQuotes;
  run: LastRun;
  prompt: PromptConfig;
  isDefaultPrompt: boolean;
  usage?: LlmUsage;
  corpusUsed: string[];
  activeBuckets: BucketName[];
}

export type Fetcher = typeof fetch;
