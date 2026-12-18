import { buildCalendarContext } from "./context.ts";
import { MAX_CORPUS_ENTRIES } from "./corpus.ts";
import { ValidationError } from "./errors.ts";
import {
  BUCKET_NAMES,
  CLASS_BUCKET_NAMES,
  LEGACY_BUCKET_NAMES,
  LIBRARY_BUCKET_NAMES,
  QUOTE_SOURCES,
  type BucketName,
  type FlowerQuotes,
  type FlowerQuotesV1,
  type LegacyQuoteBuckets,
  type LibraryBucketName,
  type LibraryQuoteBuckets,
  type QuoteBucketName,
  type QuoteBuckets,
  type QuoteSource,
} from "./types.ts";

export const SCHEMA_VERSION = 3;
export const PREVIOUS_SCHEMA_VERSION = 2;
export const LEGACY_SCHEMA_VERSION = 1;
export const MAX_DISPLAY_QUOTE_LENGTH = 18;
export const LEGACY_MAX_DISPLAY_QUOTE_LENGTH = 24;
export const MAX_RAW_QUOTE_LENGTH = 40;
const PLACEHOLDER_SAMPLE_VALUE = "99";
const MAX_CONTEXT_LABEL_LENGTH = 200;
const MAX_CORPUS_USED = MAX_CORPUS_ENTRIES;
const MAX_MODEL_NAME_LENGTH = 120;
export const MIN_QUOTES_PER_BUCKET = 1;
export const MAX_QUOTES_PER_BUCKET = 30;
export const MAX_VALIDATION_ERRORS = 30;

const COMPAT_FALLBACK_QUOTES: Record<BucketName, readonly string[]> = {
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

const ALLOWED_PLACEHOLDERS: Record<QuoteBucketName, ReadonlySet<string>> = {
  URGENT_DDL: new Set(["ddlCount"]),
  LATE_NIGHT: new Set(),
  FRIDAY_FINISHED: new Set(["count"]),
  FINISHED_HEAVY_DAY: new Set(["count"]),
  FINISHED_TODAY: new Set(["count"]),
  FREE_WEEKDAY: new Set(),
  FREE_WEEKEND: new Set(),
  IN_CLASS: new Set(),
  UPCOMING_SOON: new Set(),
  UPCOMING_LATER: new Set(),
  LIBRARY_MORNING: new Set(),
  LIBRARY_CHECKIN: new Set(["checkInAt"]),
};

/** Placeholders count toward the 18-char display cap as their rendered sample. */
const PLACEHOLDER_SAMPLES: Record<string, string> = {
  ddlCount: "99",
  count: "99",
  checkInAt: "23:59",
};

const OUTER_QUOTE_PAIRS: ReadonlyArray<readonly [string, string]> = [
  ['"', '"'],
  ["“", "”"],
  ["'", "'"],
  ["‘", "’"],
  ["「", "」"],
];

export function stripOuterQuotes(raw: string): string {
  let text = raw.trim();
  let changed = true;
  while (changed && text.length >= 2) {
    changed = false;
    for (const [open, close] of OUTER_QUOTE_PAIRS) {
      if (text.startsWith(open) && text.endsWith(close)) {
        text = text.slice(open.length, text.length - close.length).trim();
        changed = true;
        break;
      }
    }
  }
  return text;
}

export function displayLengthOfQuote(text: string): number {
  const rendered = text.replace(
    /\{(ddlCount|count|checkInAt)\}/g,
    (_match, name: string) => PLACEHOLDER_SAMPLES[name] ?? PLACEHOLDER_SAMPLE_VALUE,
  );
  return Array.from(rendered).length;
}

/**
 * Checks whether a single quote satisfies the strict v2 contract for `bucket`
 * (≤18 display chars, allowed placeholders only, no control/zero-width/URL).
 * Returns the normalized quote string or null if invalid.
 */
export function normalizeQuoteForBucket(
  bucket: QuoteBucketName,
  raw: unknown,
  maxDisplayLength: number = MAX_DISPLAY_QUOTE_LENGTH,
  requireHan: boolean = true,
): string | null {
  if (typeof raw !== "string") return null;
  if (/[\u0000-\u001F\u007F-\u009F\u2028\u2029]/.test(raw)) return null;
  if (/[\u200B-\u200D\uFEFF]/.test(raw)) return null;
  const text = stripOuterQuotes(raw);
  if (text.length === 0 || text.length > MAX_RAW_QUOTE_LENGTH) return null;
  if (/(?:https?:\/\/|www\.)/i.test(text)) return null;
  const allowed = ALLOWED_PLACEHOLDERS[bucket];
  let hasInvalidPlaceholder = false;
  const stripped = text.replace(/\{([^{}]*)\}/g, (_match, name: string) => {
    if (!allowed.has(name)) {
      hasInvalidPlaceholder = true;
    }
    return "";
  });
  if (hasInvalidPlaceholder) return null;
  if (/[{}]/.test(stripped)) return null;
  if (displayLengthOfQuote(text) > maxDisplayLength) return null;
  if (requireHan && !/[\p{Script=Han}]/u.test(stripped)) return null;
  return text;
}

export function isStrictValidQuoteForBucket(
  bucket: QuoteBucketName,
  raw: string,
): boolean {
  return normalizeQuoteForBucket(bucket, raw, MAX_DISPLAY_QUOTE_LENGTH, true) !== null;
}

export function projectToV1(payload: FlowerQuotes): FlowerQuotesV1 {
  const buckets = {} as LegacyQuoteBuckets;
  for (const bucket of LEGACY_BUCKET_NAMES) {
    buckets[bucket] = payload.buckets[bucket] ?? [];
  }
  return {
    version: LEGACY_SCHEMA_VERSION,
    date: payload.date,
    updatedAt: payload.updatedAt,
    buckets,
  };
}

/**
 * Public v2 representation (route `/v1/flower-quotes.json`): identical to the
 * stored payload except that the reference corpus list and personal library
 * buckets are intentionally omitted. `version` stays at the published v2
 * contract value (2) so older 2.0.4 clients keep accepting the response while
 * the stored/admin schema may be v3 (personal library buckets never go public).
 */
export interface PublicFlowerQuotesV2
  extends Omit<FlowerQuotes, "version" | "corpusUsed" | "libraryBuckets"> {
  version: 2;
}

export function projectToPublicV2(payload: FlowerQuotes): PublicFlowerQuotesV2 {
  return {
    version: PREVIOUS_SCHEMA_VERSION,
    date: payload.date,
    updatedAt: payload.updatedAt,
    revision: payload.revision,
    source: payload.source,
    contextLabel: payload.contextLabel,
    activeBuckets: payload.activeBuckets,
    ...(payload.model ? { model: payload.model } : {}),
    buckets: payload.buckets,
  };
}

export interface BucketValidationOptions {
  minPerBucket?: number;
  maxPerBucket?: number;
  requireHan?: boolean;
}

export interface ValidationIssue {
  path: string;
  message: string;
}

export interface QuoteMetadata {
  revision?: string;
  source?: QuoteSource;
  contextLabel?: string;
  activeBuckets?: BucketName[];
  corpusUsed?: string[];
  model?: string;
  /** Personal library-seat reminders; authenticated/local use only. */
  libraryBuckets?: LibraryQuoteBuckets;
}

function asRecord(value: unknown): Record<string, unknown> | null {
  if (typeof value !== "object" || value === null || Array.isArray(value)) {
    return null;
  }
  return value as Record<string, unknown>;
}

/**
 * Accepts either `{ buckets: { ... } }` (public payload / model wrapper) or a
 * bare `{ URGENT_DDL: [...], ... }` object.
 */
export function extractBucketsCandidate(value: unknown): unknown {
  const record = asRecord(value);
  if (record && Object.prototype.hasOwnProperty.call(record, "buckets")) {
    return record.buckets;
  }
  return value;
}

function validateBuckets(
  value: unknown,
  buckets: readonly QuoteBucketName[],
  options: BucketValidationOptions,
): Partial<Record<QuoteBucketName, string[]>> {
  const minPerBucket = options.minPerBucket ?? MIN_QUOTES_PER_BUCKET;
  const maxPerBucket = options.maxPerBucket ?? MAX_QUOTES_PER_BUCKET;
  const requireHan = options.requireHan ?? true;
  const issues: ValidationIssue[] = [];

  const addIssue = (path: string, message: string) => {
    if (issues.length < MAX_VALIDATION_ERRORS) {
      issues.push({ path, message });
    }
  };

  const candidate = extractBucketsCandidate(value);
  const root = asRecord(candidate);
  if (!root) {
    throw new ValidationError("台词桶必须是 JSON 对象", { issues });
  }

  const result: Partial<Record<QuoteBucketName, string[]>> = {};

  for (const bucket of buckets) {
    const rawBucket = root[bucket];
    if (!Array.isArray(rawBucket)) {
      addIssue(`buckets.${bucket}`, "必须是字符串数组");
      continue;
    }
    if (rawBucket.length < minPerBucket) {
      addIssue(
        `buckets.${bucket}`,
        `至少需要 ${minPerBucket} 句，当前 ${rawBucket.length} 句`,
      );
    }
    if (rawBucket.length > maxPerBucket) {
      addIssue(
        `buckets.${bucket}`,
        `最多允许 ${maxPerBucket} 句，当前 ${rawBucket.length} 句`,
      );
    }

    const seen = new Set<string>();
    const normalized: string[] = [];
    rawBucket.forEach((item, index) => {
      const path = `buckets.${bucket}[${index}]`;
      if (typeof item !== "string") {
        addIssue(path, "必须是字符串");
        return;
      }

      if (/[\u0000-\u001F\u007F-\u009F\u2028\u2029]/.test(item)) {
        addIssue(path, "不能包含换行、制表符、行分隔符或控制字符");
        return;
      }
      if (/[\u200B-\u200D\uFEFF]/.test(item)) {
        addIssue(path, "不能包含零宽字符");
        return;
      }

      const text = stripOuterQuotes(item);
      if (text.length === 0) {
        addIssue(path, "不能为空");
        return;
      }
      if (text.length > MAX_RAW_QUOTE_LENGTH) {
        addIssue(
          path,
          `单句原始长度不能超过 ${MAX_RAW_QUOTE_LENGTH} 个字符（当前 ${text.length}）`,
        );
        return;
      }
      if (/(?:https?:\/\/|www\.)/i.test(text)) {
        addIssue(path, "不能包含网址");
        return;
      }

      const allowed = ALLOWED_PLACEHOLDERS[bucket];
      let hasInvalidPlaceholder = false;
      const stripped = text.replace(/\{([^{}]*)\}/g, (match, name: string) => {
        if (!allowed.has(name)) {
          hasInvalidPlaceholder = true;
          addIssue(
            path,
            `不允许占位符 ${match}；${bucket} 仅允许 ${formatAllowedPlaceholders(bucket)}`,
          );
        }
        return "";
      });
      if (hasInvalidPlaceholder) {
        return;
      }
      if (/[{}]/.test(stripped)) {
        addIssue(path, "占位符花括号不完整");
        return;
      }
      const displayLen = displayLengthOfQuote(text);
      if (displayLen > MAX_DISPLAY_QUOTE_LENGTH) {
        addIssue(
          path,
          `单句显示长度不能超过 ${MAX_DISPLAY_QUOTE_LENGTH} 字（当前 ${displayLen}）`,
        );
        return;
      }
      if (requireHan && !/[\p{Script=Han}]/u.test(stripped)) {
        addIssue(path, "至少需要一个汉字");
        return;
      }
      if (seen.has(text)) {
        addIssue(path, "同一桶内不能重复");
        return;
      }
      seen.add(text);
      normalized.push(text);
    });

    result[bucket] = normalized;
  }

  if (issues.length > 0) {
    throw new ValidationError("台词池不符合客户端契约", { issues });
  }
  return result;
}

export function validateQuoteBuckets(
  value: unknown,
  options: BucketValidationOptions = {},
): QuoteBuckets {
  return validateBuckets(value, BUCKET_NAMES, options) as QuoteBuckets;
}

export function validatePartialQuoteBuckets(
  value: unknown,
  requiredBuckets: readonly BucketName[],
  options: BucketValidationOptions = {},
): Partial<QuoteBuckets> {
  if (requiredBuckets.length === 0) {
    throw new ValidationError("至少需要一个要生成的台词桶");
  }
  return validateBuckets(value, requiredBuckets, options) as Partial<QuoteBuckets>;
}

/**
 * Validates optional personal library buckets (v3). Missing/null returns
 * undefined; unknown keys and invalid lines are rejected under the same strict
 * 18-char display / 40-char raw / no-URL rules.
 */
export function validateLibraryQuoteBuckets(
  value: unknown,
): LibraryQuoteBuckets | undefined {
  if (value === undefined || value === null) return undefined;
  const root = asRecord(value);
  if (!root) throw new ValidationError("libraryBuckets 必须是 JSON 对象");
  const issues: ValidationIssue[] = [];
  const present = LIBRARY_BUCKET_NAMES.filter((bucket) => bucket in root);
  for (const key of Object.keys(root)) {
    if (!(LIBRARY_BUCKET_NAMES as readonly string[]).includes(key)) {
      issues.push({ path: `libraryBuckets.${key}`, message: "未知分桶" });
    }
  }
  if (present.length === 0) {
    if (issues.length > 0) throw new ValidationError("libraryBuckets 不符合客户端契约", { issues });
    return undefined;
  }
  const picked = Object.fromEntries(present.map((bucket) => [bucket, root[bucket]]));
  let validated: Partial<Record<QuoteBucketName, string[]>>;
  try {
    validated = validateBuckets(picked, present, {
      minPerBucket: MIN_QUOTES_PER_BUCKET,
      maxPerBucket: MAX_QUOTES_PER_BUCKET,
      requireHan: true,
    });
  } catch (error) {
    if (error instanceof ValidationError) {
      const details = error.details as { issues?: ValidationIssue[] } | undefined;
      issues.push(...(details?.issues ?? []));
      throw new ValidationError("libraryBuckets 不符合客户端契约", { issues });
    }
    throw error;
  }
  if (issues.length > 0) throw new ValidationError("libraryBuckets 不符合客户端契约", { issues });
  const result: LibraryQuoteBuckets = {};
  for (const bucket of present) {
    const lines = validated[bucket];
    if (lines && lines.length > 0) result[bucket as LibraryBucketName] = lines;
  }
  return Object.keys(result).length > 0 ? result : undefined;
}

function formatAllowedPlaceholders(bucket: QuoteBucketName): string {
  const allowed = Array.from(ALLOWED_PLACEHOLDERS[bucket]);
  return allowed.length === 0 ? "无占位符" : allowed.map((name) => `{${name}}`).join("、");
}

export function countsFor(buckets: Partial<QuoteBuckets>): Partial<Record<BucketName, number>> {
  const counts: Partial<Record<BucketName, number>> = {};
  for (const bucket of BUCKET_NAMES) {
    const value = buckets[bucket];
    if (value !== undefined) counts[bucket] = value.length;
  }
  return counts;
}

export function totalQuotes(buckets: Partial<QuoteBuckets>): number {
  return BUCKET_NAMES.reduce(
    (sum, bucket) => sum + (buckets[bucket]?.length ?? 0),
    0,
  );
}

export function isValidDateString(value: string): boolean {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!match) return false;
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  if (month < 1 || month > 12 || day < 1 || day > 31) return false;
  const date = new Date(Date.UTC(year, month - 1, day));
  return (
    date.getUTCFullYear() === year &&
    date.getUTCMonth() === month - 1 &&
    date.getUTCDate() === day
  );
}

export function assertDateString(value: string): string {
  if (!isValidDateString(value)) {
    throw new ValidationError("date 必须是合法的 YYYY-MM-DD");
  }
  return value;
}

/** China Standard Time is UTC+8 all year, so no timezone database is needed. */
export function beijingDate(nowMs: number = Date.now()): string {
  return new Date(nowMs + 8 * 60 * 60 * 1000).toISOString().slice(0, 10);
}

function weekdayIndexFor(date: string): number {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date);
  if (!match) throw new ValidationError("date 必须是合法的 YYYY-MM-DD");
  return new Date(
    Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3])),
  ).getUTCDay();
}

/**
 * Weekday bucket strategy:
 * - Mon–Thu: urgent, late-night, heavy-day, finished-today, free-weekday,
 *   in-class, upcoming-soon, upcoming-later.
 * - Fri: urgent, late-night, free-weekday, friday-finished, free-weekend,
 *   in-class, upcoming-soon, upcoming-later.
 * - Sat/Sun: urgent, late-night, free-weekend, finished-today, heavy-day;
 *   class buckets are inherited from the previous publish.
 */
export function activeBucketsForDate(date: string): BucketName[] {
  const weekday = weekdayIndexFor(date);
  if (weekday >= 1 && weekday <= 4) {
    return [
      "URGENT_DDL",
      "LATE_NIGHT",
      "FINISHED_HEAVY_DAY",
      "FINISHED_TODAY",
      "FREE_WEEKDAY",
      ...CLASS_BUCKET_NAMES,
    ];
  }
  if (weekday === 5) {
    return [
      "URGENT_DDL",
      "LATE_NIGHT",
      "FREE_WEEKDAY",
      "FRIDAY_FINISHED",
      "FREE_WEEKEND",
      ...CLASS_BUCKET_NAMES,
    ];
  }
  return [
    "URGENT_DDL",
    "LATE_NIGHT",
    "FREE_WEEKEND",
    "FINISHED_TODAY",
    "FINISHED_HEAVY_DAY",
  ];
}

export function inheritedBucketsForDate(date: string): BucketName[] {
  const active = activeBucketsForDate(date);
  return BUCKET_NAMES.filter((bucket) => !active.includes(bucket));
}

export function revisionFor(date: string, updatedAt: number): string {
  return `${date}-${updatedAt}`;
}

export function buildFlowerQuotes(
  buckets: QuoteBuckets,
  date: string,
  updatedAt: number,
  metadata: QuoteMetadata = {},
): FlowerQuotes {
  assertDateString(date);
  if (!Number.isSafeInteger(updatedAt) || updatedAt <= 0) {
    throw new ValidationError("updatedAt 必须是正整数毫秒时间戳");
  }
  const contextLabel =
    metadata.contextLabel ?? buildCalendarContext(date).contextLabel;
  const model = normalizeModelName(metadata.model);
  const libraryBuckets = validateLibraryQuoteBuckets(metadata.libraryBuckets);
  return {
    version: SCHEMA_VERSION,
    date,
    updatedAt,
    revision: metadata.revision ?? revisionFor(date, updatedAt),
    source: metadata.source ?? "ai_generated",
    contextLabel,
    activeBuckets: metadata.activeBuckets ?? [...BUCKET_NAMES],
    corpusUsed: metadata.corpusUsed ?? [],
    ...(model ? { model } : {}),
    ...(libraryBuckets ? { libraryBuckets } : {}),
    buckets,
  };
}

function normalizeModelName(value: unknown): string | undefined {
  if (typeof value !== "string") return undefined;
  const trimmed = value.trim();
  if (trimmed.length === 0 || trimmed.length > MAX_MODEL_NAME_LENGTH) {
    return undefined;
  }
  return trimmed;
}

function normalizeActiveBuckets(value: unknown, issues: ValidationIssue[]): BucketName[] {
  if (!Array.isArray(value)) {
    issues.push({ path: "activeBuckets", message: "必须是数组" });
    return [...BUCKET_NAMES];
  }
  const result: BucketName[] = [];
  for (const item of value) {
    if (typeof item !== "string" || !BUCKET_NAMES.includes(item as BucketName)) {
      issues.push({ path: "activeBuckets", message: `未知分桶 ${String(item)}` });
      continue;
    }
    if (!result.includes(item as BucketName)) result.push(item as BucketName);
  }
  if (result.length === 0) {
    issues.push({ path: "activeBuckets", message: "至少需要一个分桶" });
    return [...BUCKET_NAMES];
  }
  return result;
}

/**
 * Compatibility flavor of `normalizeActiveBuckets` for rows written by the
 * previous 9-bucket v2 release. `UPCOMING_CLASS` was split into
 * `UPCOMING_SOON`/`UPCOMING_LATER`; map it to both instead of rejecting the
 * whole stored payload with a 503. Any other unknown name remains an error.
 */
function normalizeStoredActiveBuckets(
  value: unknown,
  issues: ValidationIssue[],
): BucketName[] {
  if (!Array.isArray(value)) {
    issues.push({ path: "activeBuckets", message: "必须是数组" });
    return [...BUCKET_NAMES];
  }
  const result: BucketName[] = [];
  let sawLegacyUpcoming = false;
  for (const item of value) {
    if (item === "UPCOMING_CLASS") {
      sawLegacyUpcoming = true;
      continue;
    }
    if (typeof item !== "string" || !BUCKET_NAMES.includes(item as BucketName)) {
      issues.push({ path: "activeBuckets", message: `未知分桶 ${String(item)}` });
      continue;
    }
    if (!result.includes(item as BucketName)) result.push(item as BucketName);
  }
  if (sawLegacyUpcoming) {
    for (const bucket of ["UPCOMING_SOON", "UPCOMING_LATER"] as const) {
      if (!result.includes(bucket)) result.push(bucket);
    }
  }
  if (result.length === 0) {
    issues.push({ path: "activeBuckets", message: "至少需要一个分桶" });
    return [...BUCKET_NAMES];
  }
  return result;
}

function normalizeCorpusUsed(value: unknown, issues: ValidationIssue[]): string[] {
  if (!Array.isArray(value)) {
    issues.push({ path: "corpusUsed", message: "必须是数组" });
    return [];
  }
  const result: string[] = [];
  for (const item of value) {
    if (typeof item !== "string" || item.trim().length === 0) {
      issues.push({ path: "corpusUsed", message: "必须是非空字符串" });
      continue;
    }
    if (result.length < MAX_CORPUS_USED) result.push(item.trim().slice(0, 80));
  }
  return result;
}

/**
 * Validates a stored or published payload. v1/v2 payloads are upgraded in
 * memory to the v3 contract so an existing KV row keeps serving clients until
 * the next publish. Personal `libraryBuckets` are only accepted on v3.
 */
export function validateFlowerQuotes(
  value: unknown,
  options: BucketValidationOptions = {},
): FlowerQuotes {
  const root = asRecord(value);
  if (!root) {
    throw new ValidationError("quotes:latest 必须是 JSON 对象");
  }
  const issues: ValidationIssue[] = [];
  const supportsMetadata =
    root.version === SCHEMA_VERSION || root.version === PREVIOUS_SCHEMA_VERSION;
  if (
    root.version !== SCHEMA_VERSION &&
    root.version !== PREVIOUS_SCHEMA_VERSION &&
    root.version !== LEGACY_SCHEMA_VERSION
  ) {
    issues.push({
      path: "version",
      message: `必须为 ${SCHEMA_VERSION}（兼容 ${PREVIOUS_SCHEMA_VERSION}/${LEGACY_SCHEMA_VERSION}）`,
    });
  }
  if (typeof root.date !== "string" || !isValidDateString(root.date)) {
    issues.push({ path: "date", message: "必须是合法的 YYYY-MM-DD" });
  }
  if (
    typeof root.updatedAt !== "number" ||
    !Number.isSafeInteger(root.updatedAt) ||
    root.updatedAt <= 0
  ) {
    issues.push({
      path: "updatedAt",
      message: "必须是正整数毫秒时间戳",
    });
  }

  let buckets: QuoteBuckets | null = null;
  try {
    buckets = validateQuoteBuckets(root.buckets, options);
  } catch (error) {
    if (error instanceof ValidationError) {
      const details = error.details as { issues?: ValidationIssue[] } | undefined;
      issues.push(...(details?.issues ?? []));
    } else {
      throw error;
    }
  }

  let libraryBuckets: LibraryQuoteBuckets | undefined;
  if (root.version === SCHEMA_VERSION) {
    if (root.libraryBuckets !== undefined) {
      try {
        libraryBuckets = validateLibraryQuoteBuckets(root.libraryBuckets);
      } catch (error) {
        if (error instanceof ValidationError) {
          const details = error.details as { issues?: ValidationIssue[] } | undefined;
          issues.push(...(details?.issues ?? []));
        } else {
          throw error;
        }
      }
    }
  } else if (root.libraryBuckets !== undefined) {
    issues.push({ path: "libraryBuckets", message: "仅 v3 支持个人图书馆分桶" });
  }

  if (supportsMetadata) {
    if (typeof root.revision !== "string" || root.revision.trim().length === 0) {
      issues.push({ path: "revision", message: "必须是非空字符串" });
    }
    if (
      typeof root.source !== "string" ||
      !QUOTE_SOURCES.includes(root.source as QuoteSource)
    ) {
      issues.push({ path: "source", message: "不是合法的来源枚举" });
    }
    if (
      typeof root.contextLabel !== "string" ||
      root.contextLabel.length > MAX_CONTEXT_LABEL_LENGTH
    ) {
      issues.push({
        path: "contextLabel",
        message: `必须是字符串且不超过 ${MAX_CONTEXT_LABEL_LENGTH} 字符`,
      });
    }
    normalizeActiveBuckets(root.activeBuckets, issues);
    normalizeCorpusUsed(root.corpusUsed, issues);
  }

  if (issues.length > 0) {
    throw new ValidationError("已下发数据不符合客户端契约", { issues });
  }

  const date = root.date as string;
  const updatedAt = root.updatedAt as number;
  const model = supportsMetadata ? normalizeModelName(root.model) : undefined;
  return {
    version: SCHEMA_VERSION,
    date,
    updatedAt,
    revision: supportsMetadata
      ? (root.revision as string)
      : revisionFor(date, updatedAt),
    source: supportsMetadata
      ? (root.source as QuoteSource)
      : "worker_fallback",
    contextLabel: supportsMetadata
      ? (root.contextLabel as string)
      : buildCalendarContext(date).contextLabel,
    activeBuckets: supportsMetadata
      ? normalizeActiveBuckets(root.activeBuckets, [])
      : [...BUCKET_NAMES],
    corpusUsed: supportsMetadata ? normalizeCorpusUsed(root.corpusUsed, []) : [],
    ...(model ? { model } : {}),
    ...(libraryBuckets ? { libraryBuckets } : {}),
    buckets: buckets as QuoteBuckets,
  };
}

/**
 * Compatibility reader for already-persisted KV rows (e.g. legacy v1 payloads
 * whose quotes were validated under the old 24-char limit).
 *
 * - Structural corruption (non-object, invalid date/updatedAt, missing bucket
 *   arrays, or broken v2 metadata) still throws `ValidationError` so callers
 *   treat genuinely corrupt KV as unavailable.
 * - Individual lines are cleaned per item with the legacy 24-char display cap
 *   instead of failing the whole payload with 503. If every line in a bucket
 *   is unusable, the bucket falls back to a safe built-in default quote.
 */
export function validateStoredFlowerQuotes(value: unknown): FlowerQuotes {
  const root = asRecord(value);
  if (!root) {
    throw new ValidationError("quotes:latest 必须是 JSON 对象");
  }
  const issues: ValidationIssue[] = [];
  const supportsMetadata =
    root.version === SCHEMA_VERSION || root.version === PREVIOUS_SCHEMA_VERSION;
  if (
    root.version !== SCHEMA_VERSION &&
    root.version !== PREVIOUS_SCHEMA_VERSION &&
    root.version !== LEGACY_SCHEMA_VERSION
  ) {
    issues.push({
      path: "version",
      message: `必须为 ${SCHEMA_VERSION}（兼容 ${PREVIOUS_SCHEMA_VERSION}/${LEGACY_SCHEMA_VERSION}）`,
    });
  }
  if (typeof root.date !== "string" || !isValidDateString(root.date)) {
    issues.push({ path: "date", message: "必须是合法的 YYYY-MM-DD" });
  }
  if (
    typeof root.updatedAt !== "number" ||
    !Number.isSafeInteger(root.updatedAt) ||
    root.updatedAt <= 0
  ) {
    issues.push({
      path: "updatedAt",
      message: "必须是正整数毫秒时间戳",
    });
  }

  const bucketsRoot = asRecord(extractBucketsCandidate(root.buckets));
  if (!bucketsRoot) {
    issues.push({ path: "buckets", message: "必须是 JSON 对象" });
  } else {
    for (const bucket of LEGACY_BUCKET_NAMES) {
      if (!Array.isArray(bucketsRoot[bucket])) {
        issues.push({ path: `buckets.${bucket}`, message: "必须是字符串数组" });
      }
    }
    // Older stored v2 rows only contain the original seven buckets or the
    // old nine-bucket `UPCOMING_CLASS` key; the new class buckets are filled
    // with safe fallbacks below instead of failing with 503.
  }

  if (supportsMetadata) {
    if (typeof root.revision !== "string" || root.revision.trim().length === 0) {
      issues.push({ path: "revision", message: "必须是非空字符串" });
    }
    if (
      typeof root.source !== "string" ||
      !QUOTE_SOURCES.includes(root.source as QuoteSource)
    ) {
      issues.push({ path: "source", message: "不是合法的来源枚举" });
    }
    if (
      typeof root.contextLabel !== "string" ||
      root.contextLabel.length > MAX_CONTEXT_LABEL_LENGTH
    ) {
      issues.push({
        path: "contextLabel",
        message: `必须是字符串且不超过 ${MAX_CONTEXT_LABEL_LENGTH} 字符`,
      });
    }
    normalizeStoredActiveBuckets(root.activeBuckets, issues);
    normalizeCorpusUsed(root.corpusUsed, issues);
  }

  if (issues.length > 0 || !bucketsRoot) {
    throw new ValidationError("已下发数据不符合客户端契约", { issues });
  }

  const sanitizedBuckets = {} as QuoteBuckets;
  let usedFallback = false;
  const classBuckets = new Set<string>(CLASS_BUCKET_NAMES);
  const maxDisplayLength =
    root.version === SCHEMA_VERSION
      ? MAX_DISPLAY_QUOTE_LENGTH
      : LEGACY_MAX_DISPLAY_QUOTE_LENGTH;
  for (const bucket of BUCKET_NAMES) {
    const rawBucket = bucketsRoot[bucket];
    if (!Array.isArray(rawBucket)) {
      // Missing class buckets from an older stored payload fall back quietly.
      sanitizedBuckets[bucket] = [...COMPAT_FALLBACK_QUOTES[bucket]];
      continue;
    }
    const seen = new Set<string>();
    const kept: string[] = [];
    for (const item of rawBucket) {
      if (kept.length >= MAX_QUOTES_PER_BUCKET) break;
      const normalized = normalizeQuoteForBucket(
        bucket,
        item,
        maxDisplayLength,
        true,
      );
      if (normalized && !seen.has(normalized)) {
        seen.add(normalized);
        kept.push(normalized);
      }
    }
    if (kept.length === 0) {
      if (!classBuckets.has(bucket)) usedFallback = true;
      sanitizedBuckets[bucket] = [...COMPAT_FALLBACK_QUOTES[bucket]];
    } else {
      sanitizedBuckets[bucket] = kept;
    }
  }

  let storedLibraryBuckets: LibraryQuoteBuckets | undefined;
  if (root.version === SCHEMA_VERSION && root.libraryBuckets !== undefined && root.libraryBuckets !== null) {
    const libraryRoot = asRecord(root.libraryBuckets);
    if (libraryRoot) {
      const result: LibraryQuoteBuckets = {};
      for (const bucket of LIBRARY_BUCKET_NAMES) {
        const rawBucket = libraryRoot[bucket];
        if (!Array.isArray(rawBucket)) continue;
        const seen = new Set<string>();
        const kept: string[] = [];
        for (const item of rawBucket) {
          if (kept.length >= MAX_QUOTES_PER_BUCKET) break;
          const normalized = normalizeQuoteForBucket(
            bucket,
            item,
            MAX_DISPLAY_QUOTE_LENGTH,
            true,
          );
          if (normalized && !seen.has(normalized)) {
            seen.add(normalized);
            kept.push(normalized);
          }
        }
        if (kept.length > 0) result[bucket] = kept;
      }
      if (Object.keys(result).length > 0) storedLibraryBuckets = result;
    }
  }

  const date = root.date as string;
  const updatedAt = root.updatedAt as number;
  const model = supportsMetadata ? normalizeModelName(root.model) : undefined;
  return {
    version: SCHEMA_VERSION,
    date,
    updatedAt,
    revision: supportsMetadata
      ? (root.revision as string)
      : revisionFor(date, updatedAt),
    source: supportsMetadata
      ? usedFallback
        ? "worker_fallback"
        : (root.source as QuoteSource)
      : "worker_fallback",
    contextLabel: supportsMetadata
      ? (root.contextLabel as string)
      : buildCalendarContext(date).contextLabel,
    activeBuckets: supportsMetadata
      ? normalizeStoredActiveBuckets(root.activeBuckets, [])
      : [...BUCKET_NAMES],
    corpusUsed: supportsMetadata
      ? normalizeCorpusUsed(root.corpusUsed, [])
      : [],
    ...(model ? { model } : {}),
    ...(storedLibraryBuckets ? { libraryBuckets: storedLibraryBuckets } : {}),
    buckets: sanitizedBuckets,
  };
}
