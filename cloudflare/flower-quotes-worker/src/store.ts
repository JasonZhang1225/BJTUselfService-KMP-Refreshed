import { defaultCorpusReadResult, validateCorpusEntries } from "./corpus.ts";
import { readConfig } from "./config.ts";
import {
  HttpError,
  StoredDataError,
  ValidationError,
} from "./errors.ts";
import {
  getDefaultPromptConfig,
  validateCampusPhase,
  validatePromptText,
  validateProviderBaseUrl,
  validateProviderModel,
} from "./prompt.ts";
import {
  buildFlowerQuotes,
  MAX_DISPLAY_QUOTE_LENGTH,
  MAX_QUOTES_PER_BUCKET,
  normalizeQuoteForBucket,
  validateQuoteBuckets,
  validateStoredFlowerQuotes,
} from "./quotes.ts";
import { randomHex } from "./security.ts";
import { BUCKET_NAMES } from "./types.ts";
import type {
  BucketName,
  CorpusEntry,
  CorpusReadResult,
  Env,
  FlowerQuotes,
  FlowerQuotesDraft,
  LastRun,
  PromptConfig,
  PromptReadResult,
  QuoteBuckets,
  QuoteSource,
} from "./types.ts";

export const KEY_LATEST = "quotes:latest";
export const KEY_DRAFT = "quotes:draft";
export const KEY_PREVIOUS = "quotes:previous";
export const KEY_PROMPT = "config:prompt";
export const KEY_CORPUS = "config:corpus";
export const KEY_LAST_RUN = "meta:last-run";

async function readRaw(env: Env, key: string): Promise<string | null> {
  const value = await env.FLOWER_KV.get(key);
  return typeof value === "string" ? value : null;
}

export interface LatestRecord {
  payload: FlowerQuotes;
  raw: string;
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
    return { payload: validateStoredFlowerQuotes(parsed), raw };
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
  });
}

export async function readPromptConfig(env: Env): Promise<PromptReadResult> {
  const config = readConfig(env);
  const defaults = getDefaultPromptConfig({
    baseUrl: config.llmBaseUrl,
    model: config.llmModel,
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
    const promptConfig: PromptConfig = {
      systemPrompt: validatePromptText("systemPrompt", record.systemPrompt),
      userPrompt: validatePromptText("userPrompt", record.userPrompt),
      baseUrl:
        record.baseUrl === undefined
          ? ""
          : validateProviderBaseUrl(record.baseUrl),
      model:
        record.model === undefined ? "" : validateProviderModel(record.model),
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
    baseUrl?: string;
    model?: string;
    campusPhase?: string;
  },
): Promise<PromptConfig> {
  const config: PromptConfig = {
    systemPrompt: input.systemPrompt,
    userPrompt: input.userPrompt,
    baseUrl: input.baseUrl ?? "",
    model: input.model ?? "",
    campusPhase: input.campusPhase ?? "",
    updatedAt: Date.now(),
  };
  await env.FLOWER_KV.put(KEY_PROMPT, JSON.stringify(config));
  return config;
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
