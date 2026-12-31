import { defaultCorpusReadResult, validateCorpusEntries } from "./corpus.ts";
import {
  PROVIDER_PRESETS,
  DEFAULT_PER_BUCKET,
  defaultReasoningEffortFor,
  defaultThinkingEnabledFor,
  inferProviderFromBaseUrl,
  isAllowedLlmOrigin,
  officialProviderOrigin,
  originOfHttpsUrl,
  providerForEndpoint,
  readConfig,
} from "./config.ts";
import {
  ConfigError,
  HttpError,
  StoredDataError,
  ValidationError,
} from "./errors.ts";
import {
  getDefaultPromptConfig,
  validateCampusPhase,
  validateIncludeThoughts,
  validateOptionalMaxTokens,
  validateOptionalTimeoutMs,
  validatePromptText,
  validateProviderBaseUrl,
  validateProviderId,
  validateProviderModel,
  validateQuotesPerBucket,
  validateReasoningEffort,
  validateThinkingEnabled,
} from "./prompt.ts";
import {
  buildFlowerQuotes,
  extractBucketsCandidate,
  MAX_DISPLAY_QUOTE_LENGTH,
  MAX_QUOTES_PER_BUCKET,
  normalizeQuoteForBucket,
  validateQuoteBuckets,
  validateStoredFlowerQuotes,
} from "./quotes.ts";
import {
  decryptSecretPayload,
  encryptSecretPayload,
  randomHex,
  type EncryptedEnvelope,
} from "./security.ts";
import { BUCKET_NAMES, CLASS_BUCKET_NAMES, LLM_PROVIDER_IDS } from "./types.ts";
import type {
  BucketName,
  CorpusEntry,
  CorpusReadResult,
  Env,
  FlowerQuotes,
  FlowerQuotesDraft,
  LastRun,
  LlmProviderId,
  PromptConfig,
  PromptReadResult,
  ProviderKeySource,
  ProviderKeyStatus,
  QuoteBuckets,
  QuoteSource,
  ReasoningEffort,
  RuntimeConfig,
} from "./types.ts";

export const KEY_LATEST = "quotes:latest";
export const KEY_DRAFT = "quotes:draft";
export const KEY_PREVIOUS = "quotes:previous";
export const KEY_PROMPT = "config:prompt";
export const KEY_CORPUS = "config:corpus";
export const KEY_LAST_RUN = "meta:last-run";
export const KEY_PROVIDER_KEYS = "secret:provider-keys";

async function readRaw(env: Env, key: string): Promise<string | null> {
  const value = await env.FLOWER_KV.get(key);
  return typeof value === "string" ? value : null;
}

export interface LatestRecord {
  payload: FlowerQuotes;
  raw: string;
  /** Whether the stored row itself contained all class buckets (not fallbacks). */
  hasClassBuckets: boolean;
}

function rawHasClassBuckets(parsed: unknown): boolean {
  if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
    return false;
  }
  const root = parsed as Record<string, unknown>;
  const buckets = extractBucketsCandidate(root.buckets);
  if (typeof buckets !== "object" || buckets === null || Array.isArray(buckets)) {
    return false;
  }
  const record = buckets as Record<string, unknown>;
  return CLASS_BUCKET_NAMES.every(
    (bucket) => Array.isArray(record[bucket]) && record[bucket].length > 0,
  );
}

export async function readLatestOrNull(env: Env): Promise<LatestRecord | null> {
  const raw = await readRaw(env, KEY_LATEST);
  if (raw === null) return null;

  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new StoredDataError("quotes:latest 不是合法 JSON");
  }
  try {
    return {
      payload: validateStoredFlowerQuotes(parsed),
      raw,
      hasClassBuckets: rawHasClassBuckets(parsed),
    };
  } catch (error) {
    if (error instanceof ValidationError) {
      throw new StoredDataError(
        "quotes:latest 不符合客户端契约，请通过后台重新发布",
        error.details,
      );
    }
    throw error;
  }
}

export async function readLatest(env: Env): Promise<LatestRecord> {
  const latest = await readLatestOrNull(env);
  if (!latest) {
    throw new StoredDataError("台词池尚未生成");
  }
  return latest;
}

export async function readDraftOrNull(
  env: Env,
): Promise<FlowerQuotesDraft | null> {
  const raw = await readRaw(env, KEY_DRAFT);
  if (raw === null) return null;
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new StoredDataError("quotes:draft 不是合法 JSON");
  }
  try {
    const validated = validateStoredFlowerQuotes(parsed);
    const rawDraftRev =
      typeof parsed === "object" &&
      parsed !== null &&
      !Array.isArray(parsed) &&
      typeof (parsed as Record<string, unknown>).draftRevision === "string"
        ? ((parsed as Record<string, unknown>).draftRevision as string).trim()
        : "";
    return {
      ...validated,
      draftRevision: rawDraftRev || `draft-${validated.revision}`,
    };
  } catch (error) {
    if (error instanceof ValidationError) {
      throw new StoredDataError("quotes:draft 不符合客户端契约", error.details);
    }
    throw error;
  }
}

export async function readPreviousOrNull(
  env: Env,
): Promise<FlowerQuotes | null> {
  const raw = await readRaw(env, KEY_PREVIOUS);
  if (raw === null) return null;
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new StoredDataError("quotes:previous 不是合法 JSON");
  }
  try {
    return validateStoredFlowerQuotes(parsed);
  } catch (error) {
    if (error instanceof ValidationError) {
      throw new StoredDataError(
        "quotes:previous 不符合客户端契约，无法回滚",
        error.details,
      );
    }
    throw error;
  }
}

export async function saveDraft(
  env: Env,
  payload: FlowerQuotes,
): Promise<FlowerQuotesDraft> {
  const draft: FlowerQuotesDraft = {
    ...payload,
    draftRevision: `draft-${payload.updatedAt}-${randomHex(6)}`,
  };
  await env.FLOWER_KV.put(KEY_DRAFT, JSON.stringify(draft));
  return draft;
}

interface PublishOptions {
  buckets: QuoteBuckets;
  date: string;
  expectedUpdatedAt?: number;
  source?: QuoteSource;
  contextLabel?: string;
  activeBuckets?: FlowerQuotes["activeBuckets"];
  corpusUsed?: string[];
  model?: string;
}

interface PublishRecord {
  raw: string;
  payload: FlowerQuotes | null;
  corrupt: boolean;
}

async function readLatestForPublish(env: Env): Promise<PublishRecord | null> {
  const raw = await readRaw(env, KEY_LATEST);
  if (raw === null) return null;
  try {
    const parsed = JSON.parse(raw);
    return {
      raw,
      payload: validateStoredFlowerQuotes(parsed),
      corrupt: false,
    };
  } catch {
    return { raw, payload: null, corrupt: true };
  }
}

/**
 * Publishes a complete v2 payload. `version` remains the contract version (2);
 * `updatedAt` is monotonic so clients can detect every publish even if two
 * writes land in the same millisecond.
 */
export async function publishQuotes(
  env: Env,
  options: PublishOptions,
): Promise<FlowerQuotes> {
  const current = await readLatestForPublish(env);

  if (options.expectedUpdatedAt !== undefined) {
    if (options.expectedUpdatedAt === 0) {
      if (current && !current.corrupt) {
        throw new HttpError(
          409,
          "publish_conflict",
          "最新内容已被其他操作更新，请刷新后重试",
        );
      }
    } else if (
      !current ||
      current.corrupt ||
      current.payload?.updatedAt !== options.expectedUpdatedAt
    ) {
      throw new HttpError(
        409,
        "publish_conflict",
        "最新内容已被其他操作更新，请刷新后重试",
      );
    }
  }

  const buckets = validateQuoteBuckets(options.buckets, {
    minPerBucket: 1,
    maxPerBucket: 30,
  });
  const updatedAt = Math.max(
    Date.now(),
    (current?.payload?.updatedAt ?? 0) + 1,
  );
  const payload = buildFlowerQuotes(buckets, options.date, updatedAt, {
    source: options.source,
    contextLabel: options.contextLabel,
    activeBuckets: options.activeBuckets,
    corpusUsed: options.corpusUsed,
    model: options.model,
  });

  if (current?.payload && !current.corrupt) {
    await env.FLOWER_KV.put(KEY_PREVIOUS, current.raw);
  }
  await env.FLOWER_KV.put(KEY_LATEST, JSON.stringify(payload));
  return payload;
}

export async function publishDraft(
  env: Env,
  options: {
    date?: string;
    expectedUpdatedAt?: number;
    expectedDraftRevision?: string;
  } = {},
): Promise<FlowerQuotes> {
  const draft = await readDraftOrNull(env);
  if (!draft) {
    throw new HttpError(404, "draft_not_found", "还没有可发布的预览稿");
  }
  if (
    options.expectedDraftRevision !== undefined &&
    draft.draftRevision !== options.expectedDraftRevision
  ) {
    throw new HttpError(
      409,
      "draft_conflict",
      "预览稿已被其他操作更新，请刷新并确认最新预览稿后再发布",
    );
  }
  return publishQuotes(env, {
    buckets: draft.buckets,
    date: options.date ?? draft.date,
    expectedUpdatedAt: options.expectedUpdatedAt,
    source: draft.source,
    contextLabel: draft.contextLabel,
    activeBuckets: draft.activeBuckets,
    corpusUsed: draft.corpusUsed,
    model: draft.model,
  });
}

const ROLLBACK_FALLBACK_QUOTES: Record<BucketName, readonly string[]> = {
  URGENT_DDL: ["还有{ddlCount}个截止任务，先挑最短的拿下"],
  LATE_NIGHT: ["夜深了，今天就到这里，早点休息"],
  FRIDAY_FINISHED: ["周五啦，上完{count}节课，周末愉快"],
  FINISHED_HEAVY_DAY: ["今天满打满算{count}节课，辛苦自己了"],
  FINISHED_TODAY: ["今天{count}节课全部下课，放松一下吧"],
  FREE_WEEKDAY: ["今天没课，按自己的节奏慢慢安排"],
  FREE_WEEKEND: ["周末无课，把时间留给喜欢的日常"],
  IN_CLASS: ["撑住，这节课很快就过去"],
  UPCOMING_SOON: ["收拾好东西，准备去上课"],
  UPCOMING_LATER: ["今天稍后还有课，先缓一缓"],
};

function sanitizeBucketsForRollback(buckets: QuoteBuckets): QuoteBuckets {
  const sanitized = {} as QuoteBuckets;
  for (const bucket of BUCKET_NAMES) {
    const seen = new Set<string>();
    const kept: string[] = [];
    for (const line of buckets[bucket] ?? []) {
      if (kept.length >= MAX_QUOTES_PER_BUCKET) break;
      const normalized = normalizeQuoteForBucket(
        bucket,
        line,
        MAX_DISPLAY_QUOTE_LENGTH,
        true,
      );
      if (normalized && !seen.has(normalized)) {
        seen.add(normalized);
        kept.push(normalized);
      }
    }
    sanitized[bucket] =
      kept.length > 0 ? kept : [...ROLLBACK_FALLBACK_QUOTES[bucket]];
  }
  return sanitized;
}

export async function rollbackQuotes(
  env: Env,
  options: { date?: string; expectedUpdatedAt?: number } = {},
): Promise<FlowerQuotes> {
  const previous = await readPreviousOrNull(env);
  if (!previous) {
    throw new HttpError(404, "previous_not_found", "没有可回滚的上一版内容");
  }
  return publishQuotes(env, {
    buckets: sanitizeBucketsForRollback(previous.buckets),
    date: options.date ?? previous.date,
    expectedUpdatedAt: options.expectedUpdatedAt,
    source: "manual_override",
    activeBuckets: previous.activeBuckets,
    corpusUsed: previous.corpusUsed,
    model: previous.model,
  });
}

export async function readPromptConfig(env: Env): Promise<PromptReadResult> {
  const config = readConfig(env);
  const defaults = getDefaultPromptConfig({
    provider: config.llmProvider,
    baseUrl: config.llmBaseUrl,
    model: config.llmModel,
    thinkingEnabled: config.thinkingEnabled,
    reasoningEffort: config.reasoningEffort,
    includeThoughts: config.includeThoughts,
    maxTokens: 0,
    timeoutMs: 0,
    quotesPerBucket: config.perBucket,
  });
  const raw = await readRaw(env, KEY_PROMPT);
  if (raw === null) {
    return { config: defaults, isDefault: true };
  }
  try {
    const parsed = JSON.parse(raw);
    if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
      throw new Error("not an object");
    }
    const record = parsed as Record<string, unknown>;
    const baseUrl =
      record.baseUrl === undefined
        ? ""
        : validateProviderBaseUrl(record.baseUrl);
    const effectiveBaseUrl = baseUrl || config.llmBaseUrl;
    const provider =
      record.provider === undefined
        ? providerForEndpoint(config, effectiveBaseUrl)
        : validateProviderId(record.provider);
    const thinkingEnabled =
      record.thinkingEnabled === undefined
        ? defaultThinkingEnabledFor(provider)
        : validateThinkingEnabled(record.thinkingEnabled);
    const reasoningEffort =
      record.reasoningEffort === undefined
        ? defaultReasoningEffortFor(provider)
        : validateReasoningEffort(record.reasoningEffort, provider);
    const includeThoughts =
      record.includeThoughts === undefined
        ? false
        : validateIncludeThoughts(record.includeThoughts);
    const maxTokens =
      record.maxTokens === undefined
        ? 0
        : validateOptionalMaxTokens(record.maxTokens);
    const timeoutMs =
      record.timeoutMs === undefined
        ? 0
        : validateOptionalTimeoutMs(record.timeoutMs);
    const quotesPerBucket =
      record.quotesPerBucket === undefined
        ? config.perBucket
        : validateQuotesPerBucket(record.quotesPerBucket);

    const promptConfig: PromptConfig = {
      systemPrompt: validatePromptText("systemPrompt", record.systemPrompt),
      userPrompt: validatePromptText("userPrompt", record.userPrompt),
      provider,
      baseUrl,
      model:
        record.model === undefined ? "" : validateProviderModel(record.model),
      thinkingEnabled,
      reasoningEffort,
      includeThoughts,
      maxTokens,
      timeoutMs,
      quotesPerBucket,
      campusPhase:
        record.campusPhase === undefined
          ? ""
          : validateCampusPhase(record.campusPhase),
      updatedAt:
        typeof record.updatedAt === "number" &&
        Number.isSafeInteger(record.updatedAt) &&
        record.updatedAt > 0
          ? record.updatedAt
          : 0,
    };
    return { config: promptConfig, isDefault: false };
  } catch {
    return {
      config: defaults,
      isDefault: true,
      warning: "config:prompt 无法解析，已回退到内置提示词",
    };
  }
}

export async function writePromptConfig(
  env: Env,
  input: {
    systemPrompt: string;
    userPrompt: string;
    provider?: LlmProviderId;
    baseUrl?: string;
    model?: string;
    thinkingEnabled?: boolean;
    reasoningEffort?: ReasoningEffort;
    includeThoughts?: boolean;
    maxTokens?: number;
    timeoutMs?: number;
    quotesPerBucket?: number;
    campusPhase?: string;
  },
): Promise<PromptConfig> {
  const baseUrl = input.baseUrl ?? "";
  const provider =
    input.provider ??
    (baseUrl ? inferProviderFromBaseUrl(baseUrl) : "deepseek");
  const config: PromptConfig = {
    systemPrompt: input.systemPrompt,
    userPrompt: input.userPrompt,
    provider,
    baseUrl,
    model: input.model ?? "",
    thinkingEnabled:
      input.thinkingEnabled ?? defaultThinkingEnabledFor(provider),
    reasoningEffort:
      input.reasoningEffort ?? defaultReasoningEffortFor(provider),
    includeThoughts: input.includeThoughts ?? false,
    maxTokens: input.maxTokens ?? 0,
    timeoutMs: input.timeoutMs ?? 0,
    quotesPerBucket: input.quotesPerBucket ?? DEFAULT_PER_BUCKET,
    campusPhase: input.campusPhase ?? "",
    updatedAt: Date.now(),
  };
  await env.FLOWER_KV.put(KEY_PROMPT, JSON.stringify(config));
  return config;
}

export interface StoredProviderKeysResult {
  keys: Partial<Record<LlmProviderId, string>>;
  origins?: Partial<Record<LlmProviderId, string>>;
  warning?: string;
}

export async function readStoredProviderKeys(
  env: Env,
): Promise<StoredProviderKeysResult> {
  const raw = await readRaw(env, KEY_PROVIDER_KEYS);
  if (raw === null) return { keys: {} };
  const masterSecret = readConfig(env).adminToken;
  if (!masterSecret) {
    return {
      keys: {},
      warning: "ADMIN_TOKEN 未配置，无法解密后台保存的供应商 API Key",
    };
  }
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return { keys: {}, warning: "后台保存的供应商 API Key 数据损坏，已暂停修改。请从备份恢复密钥配置。" };
  }
  const envelope = parsed as EncryptedEnvelope;
  const decrypted = await decryptSecretPayload(envelope, masterSecret);
  if (decrypted === null) {
    return {
      keys: {},
      warning:
        "后台保存的供应商 API Key 无法解密，已暂停修改。请检查 ADMIN_TOKEN 或改用 Worker Secret。",
    };
  }
  try {
    const obj = JSON.parse(decrypted) as Record<string, unknown>;
    const keys: Partial<Record<LlmProviderId, string>> = {};
    const origins: Partial<Record<LlmProviderId, string>> = {};
    for (const provider of LLM_PROVIDER_IDS) {
      const value = obj[provider];
      if (typeof value === "string" && value.trim().length > 0) {
        keys[provider] = value.trim();
        // Old envelopes only named the provider. Never infer a relay or custom
        // origin from mutable settings; those keys must be saved once again.
        const origin = obj.origins === undefined
          ? officialProviderOrigin(provider)
          : (obj.origins as Record<string, unknown>)?.[provider];
        if (typeof origin === "string") origins[provider] = origin;
      }
    }
    return { keys, origins };
  } catch {
    return { keys: {}, warning: "后台保存的供应商 API Key 格式异常，已暂停修改。请从备份恢复密钥配置。" };
  }
}

// 旧管理页只传服务商。自定义服务没有固定地址，不能猜测应修改哪个网关的密钥。
function providerKeyTarget(provider: LlmProviderId, baseUrl?: string): string {
  if (provider === "custom") {
    if (!baseUrl?.trim()) {
      throw new ValidationError("请刷新管理页，确认自定义服务地址后再操作 API Key。");
    }
    return baseUrl;
  }
  return (baseUrl ?? officialProviderOrigin(provider)) || PROVIDER_PRESETS[provider].baseUrl;
}

export async function writeStoredProviderKey(
  env: Env,
  provider: LlmProviderId,
  apiKey: string,
  baseUrl?: string,
): Promise<string> {
  const trimmed = apiKey.trim();
  if (trimmed.length === 0 || trimmed.length > 512) {
    throw new ValidationError("API Key 不能为空且不超过 512 字符");
  }
  if (/[\r\n\u0000-\u001F\u007F]/.test(trimmed)) {
    throw new ValidationError("API Key 不能包含换行或控制字符");
  }
  const config = readConfig(env);
  const masterSecret = config.adminToken;
  if (!masterSecret) {
    throw new ConfigError("尚未配置 ADMIN_TOKEN，无法安全加密保存 API Key");
  }
  // Older admin clients supplied only a provider. Never bind a new key to
  // a relay chosen by an earlier, unrelated edit of the prompt.
  const effective = providerKeyTarget(provider, baseUrl);
  const origin = originOfHttpsUrl(effective);
  if (!origin || !isAllowedLlmOrigin(effective, config.allowedLlmOrigins) ||
      providerForEndpoint(config, effective) !== provider) {
    throw new ValidationError("请先为此服务商选择已授权的 baseUrl，再保存 API Key");
  }
  const current = await readStoredProviderKeys(env);
  // 密钥共用一个存储项。解密失败时不能把其他服务商当成空配置覆盖。
  if (current.warning) throw new ConfigError(current.warning);
  const next: Partial<Record<LlmProviderId, string>> = {
    ...current.keys,
    [provider]: trimmed,
  };
  const envelope = await encryptSecretPayload(
    JSON.stringify({ ...next, origins: { ...current.origins, [provider]: origin } }),
    masterSecret,
  );
  await env.FLOWER_KV.put(KEY_PROVIDER_KEYS, JSON.stringify(envelope));
  return effective;
}

export async function deleteStoredProviderKey(
  env: Env,
  provider: LlmProviderId,
  baseUrl?: string,
): Promise<void> {
  const origin = originOfHttpsUrl(providerKeyTarget(provider, baseUrl));
  const masterSecret = readConfig(env).adminToken;
  if (!masterSecret) {
    throw new ConfigError("尚未配置 ADMIN_TOKEN，无法单独清除服务商密钥");
  }
  const current = await readStoredProviderKeys(env);
  if (current.warning) throw new ConfigError(current.warning);
  if (!current.keys[provider]) return;
  const boundOrigin = current.origins?.[provider];
  if (!origin || (boundOrigin && boundOrigin !== origin)) {
    throw new ValidationError("此密钥与当前地址不匹配，请选择保存密钥时的服务地址后再清除。");
  }
  const next: Partial<Record<LlmProviderId, string>> = { ...current.keys };
  delete next[provider];
  const origins = { ...current.origins };
  delete origins[provider];
  if (Object.keys(next).length === 0) {
    await env.FLOWER_KV.delete(KEY_PROVIDER_KEYS);
    return;
  }
  const envelope = await encryptSecretPayload(
    JSON.stringify({ ...next, origins }),
    masterSecret,
  );
  await env.FLOWER_KV.put(KEY_PROVIDER_KEYS, JSON.stringify(envelope));
}

function providerCredentials(
  config: RuntimeConfig,
  stored: StoredProviderKeysResult,
  provider: LlmProviderId,
  effectiveBaseUrl: string,
): { apiKey?: string; source: ProviderKeySource; hasEnvSecret: boolean } {
  const origin = originOfHttpsUrl(effectiveBaseUrl);
  if (!origin || !isAllowedLlmOrigin(effectiveBaseUrl, config.allowedLlmOrigins) ||
      providerForEndpoint(config, effectiveBaseUrl) !== provider) {
    return { source: "none", hasEnvSecret: false };
  }
  const kv = stored.origins?.[provider] === origin ? stored.keys[provider] : undefined;
  const secret = origin === officialProviderOrigin(provider)
    ? (provider === "deepseek" ? config.deepseekApiKey : config.geminiApiKey)
    : undefined;
  const fallback = provider === config.llmProvider && origin === originOfHttpsUrl(config.defaultEnvBaseUrl)
    ? config.apiKey : undefined;
  return {
    apiKey: kv ?? secret ?? fallback,
    source: kv ? "kv" : secret ? "secret" : fallback ? "default_secret" : "none",
    hasEnvSecret: Boolean(secret || fallback),
  };
}

export interface ResolvedProviderKey {
  apiKey?: string;
  source: ProviderKeySource;
  allSecrets: Array<string | undefined>;
}

/**
 * Resolves the API key for the active provider without leaking one provider's
 * key to another provider's endpoint.
 */
export async function resolveProviderApiKey(
  env: Env,
  config: RuntimeConfig,
  provider: LlmProviderId,
  effectiveBaseUrl: string,
): Promise<ResolvedProviderKey> {
  const stored = await readStoredProviderKeys(env);
  const allSecrets: Array<string | undefined> = [
    config.apiKey,
    config.deepseekApiKey,
    config.geminiApiKey,
    config.geminiProxyKey,
    config.adminToken,
    ...Object.values(stored.keys),
  ];

  const { apiKey, source } = providerCredentials(config, stored, provider, effectiveBaseUrl);
  return { apiKey, source, allSecrets };
}

function maskKeyPrefix(secret: string | undefined): string | undefined {
  if (!secret) return undefined;
  const trimmed = secret.trim();
  if (trimmed.length === 0) return undefined;
  if (trimmed.length <= 4) return "••••";
  if (trimmed.length < 8) return `${trimmed.slice(0, 2)}••••`;
  return `${trimmed.slice(0, 4)}••••`;
}

export async function listProviderKeyStatuses(
  env: Env,
  config: RuntimeConfig,
  active?: Pick<PromptConfig, "provider" | "baseUrl">,
): Promise<{
  statuses: Record<LlmProviderId, ProviderKeyStatus>;
  warning?: string;
}> {
  const stored = await readStoredProviderKeys(env);
  const statuses = {} as Record<LlmProviderId, ProviderKeyStatus>;
  for (const provider of LLM_PROVIDER_IDS) {
    const defaultUrl = provider === "custom" ? config.defaultEnvBaseUrl : PROVIDER_PRESETS[provider].baseUrl;
    const baseUrl = active?.provider === provider
      ? active.baseUrl || defaultUrl
      : stored.origins?.[provider] || officialProviderOrigin(provider) || defaultUrl;
    const { apiKey, source, hasEnvSecret } = providerCredentials(config, stored, provider, baseUrl);
    const keyPrefix = maskKeyPrefix(apiKey);
    statuses[provider] = {
      provider,
      configured: source !== "none",
      source,
      hasKvKey: Boolean(stored.keys[provider]),
      hasEnvSecret,
      ...(keyPrefix ? { keyPrefix } : {}),
    };
  }
  const status = active && statuses[active.provider];
  const needsBinding = status?.hasKvKey && status.source !== "kv";
  const relayWithoutKey = active?.provider === "gemini" && !status?.configured && config.geminiApiKey;
  const warning = needsBinding
    ? "已有密钥未绑定当前地址。请核对服务商和地址，确认后重新保存此地址专用的 API Key。"
    : relayWithoutKey
      ? "GEMINI_API_KEY 仅适用于 Gemini 官方地址。中继需要单独保存与地址绑定的 API Key。"
      : undefined;
  return { statuses, warning: stored.warning ?? warning };
}

export async function readCorpus(env: Env): Promise<CorpusReadResult> {
  const raw = await readRaw(env, KEY_CORPUS);
  if (raw === null) return defaultCorpusReadResult();
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return defaultCorpusReadResult("config:corpus 不是合法 JSON，已回退到内置语料");
  }
  try {
    return { entries: validateCorpusEntries(parsed), isDefault: false };
  } catch (error) {
    const reason =
      error instanceof ValidationError ? error.message : String(error);
    return defaultCorpusReadResult(
      `config:corpus 不符合格式（${reason}），已回退到内置语料`,
    );
  }
}

export async function writeCorpus(
  env: Env,
  entries: CorpusEntry[],
): Promise<CorpusEntry[]> {
  const validated = validateCorpusEntries(entries);
  await env.FLOWER_KV.put(KEY_CORPUS, JSON.stringify(validated));
  return validated;
}

export async function deletePromptConfig(env: Env): Promise<void> {
  await env.FLOWER_KV.delete(KEY_PROMPT);
}

export async function readLastRun(env: Env): Promise<LastRun | null> {
  const raw = await readRaw(env, KEY_LAST_RUN);
  if (raw === null) return null;
  try {
    const parsed = JSON.parse(raw);
    if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
      return null;
    }
    const record = parsed as Record<string, unknown>;
    if (
      typeof record.attemptedAt !== "string" ||
      typeof record.finishedAt !== "string" ||
      (record.trigger !== "cron" && record.trigger !== "admin") ||
      typeof record.ok !== "boolean" ||
      typeof record.model !== "string" ||
      typeof record.durationMs !== "number"
    ) {
      return null;
    }
    return parsed as LastRun;
  } catch {
    return null;
  }
}

export async function saveLastRun(env: Env, run: LastRun): Promise<void> {
  await env.FLOWER_KV.put(KEY_LAST_RUN, JSON.stringify(run));
}
