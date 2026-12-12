import {
  HttpError,
  StoredDataError,
  ValidationError,
} from "./errors.ts";
import { getDefaultPromptConfig, validatePromptText } from "./prompt.ts";
import {
  buildFlowerQuotes,
  validateFlowerQuotes,
  validateQuoteBuckets,
} from "./quotes.ts";
import type {
  Env,
  FlowerQuotes,
  LastRun,
  PromptConfig,
  PromptReadResult,
  QuoteBuckets,
} from "./types.ts";

export const KEY_LATEST = "quotes:latest";
export const KEY_DRAFT = "quotes:draft";
export const KEY_PREVIOUS = "quotes:previous";
export const KEY_PROMPT = "config:prompt";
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
    return { payload: validateFlowerQuotes(parsed), raw };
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

export async function readDraftOrNull(env: Env): Promise<FlowerQuotes | null> {
  const raw = await readRaw(env, KEY_DRAFT);
  if (raw === null) return null;
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new StoredDataError("quotes:draft 不是合法 JSON");
  }
  try {
    return validateFlowerQuotes(parsed);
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
    return validateFlowerQuotes(parsed);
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
): Promise<void> {
  await env.FLOWER_KV.put(KEY_DRAFT, JSON.stringify(payload));
}

interface PublishOptions {
  buckets: QuoteBuckets;
  date: string;
  expectedUpdatedAt?: number;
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
      payload: validateFlowerQuotes(parsed),
      corrupt: false,
    };
  } catch {
    return { raw, payload: null, corrupt: true };
  }
}

/**
 * Publishes a complete payload. `version` remains the contract version (1);
 * `updatedAt` is monotonic so clients can detect every publish even if two
 * writes land in the same millisecond.
 */
export async function publishQuotes(
  env: Env,
  options: PublishOptions,
): Promise<FlowerQuotes> {
  const current = await readLatestForPublish(env);

  if (options.expectedUpdatedAt !== undefined) {
    if (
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
  const payload = buildFlowerQuotes(buckets, options.date, updatedAt);

  if (current?.payload && !current.corrupt) {
    await env.FLOWER_KV.put(KEY_PREVIOUS, current.raw);
  }
  await env.FLOWER_KV.put(KEY_LATEST, JSON.stringify(payload));
  return payload;
}

export async function publishDraft(
  env: Env,
  options: { date?: string; expectedUpdatedAt?: number } = {},
): Promise<FlowerQuotes> {
  const draft = await readDraftOrNull(env);
  if (!draft) {
    throw new HttpError(404, "draft_not_found", "还没有可发布的预览稿");
  }
  return publishQuotes(env, {
    buckets: draft.buckets,
    date: options.date ?? draft.date,
    expectedUpdatedAt: options.expectedUpdatedAt,
  });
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
    buckets: previous.buckets,
    date: options.date ?? previous.date,
    expectedUpdatedAt: options.expectedUpdatedAt,
  });
}

export async function readPromptConfig(env: Env): Promise<PromptReadResult> {
  const raw = await readRaw(env, KEY_PROMPT);
  if (raw === null) {
    return { config: getDefaultPromptConfig(), isDefault: true };
  }
  try {
    const parsed = JSON.parse(raw);
    if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
      throw new Error("not an object");
    }
    const record = parsed as Record<string, unknown>;
    const config: PromptConfig = {
      systemPrompt: validatePromptText("systemPrompt", record.systemPrompt),
      userPrompt: validatePromptText("userPrompt", record.userPrompt),
      updatedAt:
        typeof record.updatedAt === "number" &&
        Number.isSafeInteger(record.updatedAt) &&
        record.updatedAt > 0
          ? record.updatedAt
          : 0,
    };
    return { config, isDefault: false };
  } catch {
    return {
      config: getDefaultPromptConfig(),
      isDefault: true,
      warning: "config:prompt 无法解析，已回退到内置提示词",
    };
  }
}

export async function writePromptConfig(
  env: Env,
  systemPrompt: string,
  userPrompt: string,
): Promise<PromptConfig> {
  const config: PromptConfig = {
    systemPrompt,
    userPrompt,
    updatedAt: Date.now(),
  };
  await env.FLOWER_KV.put(KEY_PROMPT, JSON.stringify(config));
  return config;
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
