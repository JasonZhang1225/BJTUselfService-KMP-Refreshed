import { ValidationError } from "./errors.ts";
import {
  BUCKET_NAMES,
  type BucketName,
  type FlowerQuotes,
  type QuoteBuckets,
} from "./types.ts";

export const SCHEMA_VERSION = 1;
export const MAX_QUOTE_CODE_POINTS = 40;
export const MIN_QUOTES_PER_BUCKET = 1;
export const MAX_QUOTES_PER_BUCKET = 30;
export const MAX_VALIDATION_ERRORS = 30;

const ALLOWED_PLACEHOLDERS: Record<BucketName, ReadonlySet<string>> = {
  URGENT_DDL: new Set(["ddlCount"]),
  LATE_NIGHT: new Set(),
  FRIDAY_FINISHED: new Set(),
  FINISHED_HEAVY_DAY: new Set(["count"]),
  FINISHED_TODAY: new Set(),
  FREE_WEEKDAY: new Set(),
  FREE_WEEKEND: new Set(),
};

export interface BucketValidationOptions {
  minPerBucket?: number;
  maxPerBucket?: number;
  requireHan?: boolean;
}

export interface ValidationIssue {
  path: string;
  message: string;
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

export function validateQuoteBuckets(
  value: unknown,
  options: BucketValidationOptions = {},
): QuoteBuckets {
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

  const result = {} as QuoteBuckets;

  for (const bucket of BUCKET_NAMES) {
    const rawBucket = root[bucket];
    if (!Array.isArray(rawBucket)) {
      addIssue(`buckets.${bucket}`, "必须是字符串数组");
      result[bucket] = [];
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

      const text = item.trim();
      if (text.length === 0) {
        addIssue(path, "不能为空");
        return;
      }
      if (/[\u0000-\u001F\u007F]/.test(text)) {
        addIssue(path, "不能包含换行、制表符或控制字符");
        return;
      }
      if (/[\u200B-\u200D\uFEFF]/.test(text)) {
        addIssue(path, "不能包含零宽字符");
        return;
      }
      if (Array.from(text).length > MAX_QUOTE_CODE_POINTS) {
        addIssue(
          path,
          `单句不能超过 ${MAX_QUOTE_CODE_POINTS} 个字符（当前 ${Array.from(text).length}）`,
        );
        return;
      }
      if (/(?:https?:\/\/|www\.)/i.test(text)) {
        addIssue(path, "不能包含网址");
        return;
      }

      const allowed = ALLOWED_PLACEHOLDERS[bucket];
      const stripped = text.replace(/\{([^{}]*)\}/g, (match, name: string) => {
        if (!allowed.has(name)) {
          addIssue(
            path,
            `不允许占位符 ${match}；${bucket} 仅允许 ${formatAllowedPlaceholders(bucket)}`,
          );
        }
        return "";
      });
      if (/[{}]/.test(stripped)) {
        addIssue(path, "占位符花括号不完整");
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

function formatAllowedPlaceholders(bucket: BucketName): string {
  const allowed = Array.from(ALLOWED_PLACEHOLDERS[bucket]);
  return allowed.length === 0 ? "无占位符" : allowed.map((name) => `{${name}}`).join("、");
}

export function countsFor(buckets: QuoteBuckets): Record<BucketName, number> {
  const counts = {} as Record<BucketName, number>;
  for (const bucket of BUCKET_NAMES) {
    counts[bucket] = buckets[bucket].length;
  }
  return counts;
}

export function totalQuotes(buckets: QuoteBuckets): number {
  return BUCKET_NAMES.reduce((sum, bucket) => sum + buckets[bucket].length, 0);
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

export function buildFlowerQuotes(
  buckets: QuoteBuckets,
  date: string,
  updatedAt: number,
): FlowerQuotes {
  assertDateString(date);
  if (!Number.isSafeInteger(updatedAt) || updatedAt <= 0) {
    throw new ValidationError("updatedAt 必须是正整数毫秒时间戳");
  }
  return {
    version: SCHEMA_VERSION,
    date,
    updatedAt,
    buckets,
  };
}

/**
 * Validates a stored or published payload. `version` is the public contract
 * version, not a content revision, so anything other than 1 is invalid.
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
  if (root.version !== SCHEMA_VERSION) {
    issues.push({
      path: "version",
      message: `必须固定为 ${SCHEMA_VERSION}`,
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

  if (issues.length > 0) {
    throw new ValidationError("已下发数据不符合客户端契约", { issues });
  }
  return {
    version: SCHEMA_VERSION,
    date: root.date as string,
    updatedAt: root.updatedAt as number,
    buckets: buckets as QuoteBuckets,
  };
}
