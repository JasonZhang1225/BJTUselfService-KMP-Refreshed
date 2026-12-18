/**
 * Shared types for the flower-quotes worker.
 *
 * Keep this file free of Cloudflare-specific imports so the core can be
 * exercised with Node's built-in test runner.
 */

/** Original seven buckets served by the legacy v1 projection. */
export const LEGACY_BUCKET_NAMES = [
  "URGENT_DDL",
  "LATE_NIGHT",
  "FRIDAY_FINISHED",
  "FINISHED_HEAVY_DAY",
  "FINISHED_TODAY",
  "FREE_WEEKDAY",
  "FREE_WEEKEND",
] as const;

/** Buckets added in the v2 weekday/class-card upgrades. */
export const CLASS_BUCKET_NAMES = [
  "IN_CLASS",
  "UPCOMING_SOON",
  "UPCOMING_LATER",
] as const;

export const BUCKET_NAMES = [
  ...LEGACY_BUCKET_NAMES,
  ...CLASS_BUCKET_NAMES,
] as const;

export type BucketName = (typeof BUCKET_NAMES)[number];

/**
 * Personal library-seat reminder buckets added in v3. They are only produced
 * in local / authenticated contexts and never included in public projections.
 */
export const LIBRARY_BUCKET_NAMES = [
  "LIBRARY_MORNING",
  "LIBRARY_CHECKIN",
] as const;

export type LibraryBucketName = (typeof LIBRARY_BUCKET_NAMES)[number];

export type QuoteBucketName = BucketName | LibraryBucketName;

export type LegacyBucketName = (typeof LEGACY_BUCKET_NAMES)[number];

export type QuoteBuckets = Record<BucketName, string[]>;

export type LibraryQuoteBuckets = Partial<Record<LibraryBucketName, string[]>>;

export type LegacyQuoteBuckets = Record<LegacyBucketName, string[]>;

export const QUOTE_SOURCES = [
  "ai_generated",
  "mixed_override",
  "manual_override",
  "worker_fallback",
] as const;

export type QuoteSource = (typeof QUOTE_SOURCES)[number];

/**
 * Public JSON contract v3. `version` is the contract version; content
 * freshness is expressed by `date`, `updatedAt` and `revision`.
 * `revision` is `${date}-${updatedAt}` and is also the strong ETag seed.
 *
 * v2 rows remain readable and upgrade in memory to v3. Optional
 * `libraryBuckets` carry personalized library-seat reminders for local /
 * authenticated contexts only and are stripped from public JSON.
 */
export interface FlowerQuotes {
  version: 3;
  date: string;
  updatedAt: number;
  revision: string;
  source: QuoteSource;
  contextLabel: string;
  activeBuckets: BucketName[];
  /**
   * Names of corpus entries used for this generation. Kept in KV and the
   * authenticated admin API, but stripped from the public v2 response so the
   * reference corpus never leaks to clients or packet captures.
   */
  corpusUsed: string[];
  /** Model that actually produced this payload; omitted for manual overrides. */
  model?: string;
  /**
   * Personal library-seat reminders; only generated locally or in an
   * authenticated context, never projected to public/shared responses.
   */
  libraryBuckets?: LibraryQuoteBuckets;
  buckets: QuoteBuckets;
}

/**
 * Legacy v1 projection served on `/api/v1/quotes/latest` for older clients.
 */
export interface FlowerQuotesV1 {
  version: 1;
  date: string;
  updatedAt: number;
  buckets: LegacyQuoteBuckets;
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

export const LLM_PROVIDER_IDS = ["deepseek", "gemini", "custom"] as const;

export type LlmProviderId = (typeof LLM_PROVIDER_IDS)[number];

export const REASONING_EFFORTS = [
  "",
  "none",
  "minimal",
  "low",
  "medium",
  "high",
  "xhigh",
  "max",
] as const;

export type ReasoningEffort = (typeof REASONING_EFFORTS)[number];

export interface ProviderPreset {
  id: Exclude<LlmProviderId, "custom">;
  label: string;
  baseUrl: string;
  origin: string;
  defaultModel: string;
  defaultThinkingEnabled: boolean;
  defaultReasoningEffort: ReasoningEffort;
  defaultIncludeThoughts: boolean;
  supportedEfforts: readonly ReasoningEffort[];
  supportsIncludeThoughts: boolean;
}

export type ProviderKeySource = "kv" | "secret" | "default_secret" | "none";

export interface ProviderKeyStatus {
  provider: LlmProviderId;
  configured: boolean;
  source: ProviderKeySource;
  hasKvKey: boolean;
  hasEnvSecret: boolean;
  keyPrefix?: string;
}

export interface PromptConfig {
  systemPrompt: string;
  userPrompt: string;
  /** Provider preset id (`deepseek`, `gemini`, or `custom`). */
  provider: LlmProviderId;
  /** OpenAI-compatible base URL. Empty means "use the provider / Worker default". */
  baseUrl: string;
  /** Model id. Empty means "use the provider / Worker default". */
  model: string;
  /** Whether model thinking / chain-of-thought is enabled. */
  thinkingEnabled: boolean;
  /** Reasoning effort intensity (`none`/`minimal`/`low`/`medium`/`high`/`xhigh`/`max`/""). */
  reasoningEffort: ReasoningEffort;
  /** Gemini only: pass `extra_body.google.thinking_config.include_thoughts` instead of `reasoning_effort`. */
  includeThoughts: boolean;
  /** Optional `max_tokens` override (`0` means use Worker env default). */
  maxTokens: number;
  /** Optional per-request `timeoutMs` override (`0` means use Worker env default). */
  timeoutMs: number;
  /** Default number of quotes generated per bucket (persisted, 8–30). */
  quotesPerBucket: number;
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
  reasoningTokens?: number;
  totalTokens?: number;
}

export type GenerationTrigger = "cron" | "admin";

export type GenerationScope = "today" | "all";

export interface LastRun {
  attemptedAt: string;
  finishedAt: string;
  trigger: GenerationTrigger;
  ok: boolean;
  provider?: LlmProviderId;
  model: string;
  thinkingEnabled?: boolean;
  reasoningEffort?: ReasoningEffort;
  durationMs: number;
  counts?: Partial<Record<BucketName, number>>;
  totalQuotes?: number;
  usage?: LlmUsage;
  error?: string;
}

export interface RuntimeConfig {
  apiKey?: string;
  deepseekApiKey?: string;
  geminiApiKey?: string;
  geminiProxyKey?: string;
  adminToken?: string;
  llmProvider: LlmProviderId;
  llmBaseUrl: string;
  defaultEnvBaseUrl: string;
  allowedLlmOrigins: string[];
  llmModel: string;
  thinkingEnabled: boolean;
  reasoningEffort: ReasoningEffort;
  includeThoughts: boolean;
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
  DEEPSEEK_API_KEY?: string;
  GEMINI_API_KEY?: string;
  GEMINI_PROXY_KEY?: string;
  ADMIN_TOKEN?: string;
  LLM_PROVIDER?: string;
  LLM_BASE_URL?: string;
  ALLOWED_LLM_ORIGINS?: string;
  LLM_MODEL?: string;
  LLM_THINKING_ENABLED?: string;
  LLM_REASONING_EFFORT?: string;
  LLM_INCLUDE_THOUGHTS?: string;
  QUOTES_PER_BUCKET?: string;
  LLM_TEMPERATURE?: string;
  LLM_JSON_MODE?: string;
  LLM_MAX_TOKENS?: string;
  LLM_TIMEOUT_MS?: string;
  /** QWeather dedicated API host (e.g. `xxx.qweatherapi.com`). */
  QWEATHER_API_HOST?: string;
  /** QWeather location id (defaults to 101010200, Haidian Beijing). */
  QWEATHER_LOCATION?: string;
  /** Ed25519 PKCS#8 PEM for QWeather JWT authentication. */
  QWEATHER_PRIVATE_KEY?: string;
  QWEATHER_KEY_ID?: string;
  QWEATHER_PROJECT_ID?: string;
  /** Legacy/simple QWeather API key sent via `X-QW-Api-Key`. */
  QWEATHER_API_KEY?: string;
  /** Open-Meteo coordinates (default Beijing Jiaotong University Haidian campus). */
  WEATHER_LAT?: string;
  WEATHER_LON?: string;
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
  /** Preserved on multi-turn assistant messages for DeepSeek/reasoning models. */
  reasoning_content?: string;
  /** Preserved on multi-turn assistant messages for Gemini thought_signature. */
  extra_content?: Record<string, unknown>;
}

export interface GenerationOptions {
  trigger: GenerationTrigger;
  publish: boolean;
  /** `today` follows weekday bucket rules; `all` regenerates all 10 buckets. */
  scope?: GenerationScope;
  date?: string;
  perBucket?: number;
  expectedUpdatedAt?: number;
  fetcher?: typeof fetch;
  /** Dedicated fetcher for weather sources (defaults to global fetch). */
  weatherFetcher?: typeof fetch;
  /** Delay between automated timeout retries (defaults to 1500ms). */
  retryDelayMs?: number;
  onStatus?: (event: { phase: string; attempt: number; message: string }) => void;
  onReasoningDelta?: (delta: string, attempt: number) => void;
  onContentDelta?: (delta: string, attempt: number) => void;
}

export interface GenerationOutcome {
  draft: FlowerQuotesDraft;
  published?: FlowerQuotes;
  run: LastRun;
  prompt: PromptConfig;
  isDefaultPrompt: boolean;
  usage?: LlmUsage;
  reasoningContent?: string;
  corpusUsed: string[];
  activeBuckets: BucketName[];
  /** Live weather summary injected into the prompt (never published verbatim). */
  weatherSummary?: string;
}

export type Fetcher = typeof fetch;
