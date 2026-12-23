/**
 * Public data (v3) for the shared backend.
 *
 * Serves announcements, holidays and limited-time activity themes on the
 * production worker domain. The stored/served JSON keeps the existing v1
 * public-data contract consumed by the app (`version: 1`), while this module
 * owns its own KV key `config:public-data` and never reads or mutates the
 * flower-quotes keys or the legacy v1/v2 projections.
 *
 * Validation mirrors the client contract in
 * `docs/public-data/data-contract-v1.md` (allowlisted theme/decoration ids,
 * explicit timezone offsets, priority, strict text bounds and limits).
 */
import { HttpError, StoredDataError, ValidationError } from "./errors.ts";
import { etagFor, etagMatches } from "./security.ts";
import type { Env } from "./types.ts";

export const PUBLIC_DATA_PATH = "/v3/public-data.json";
export const PUBLIC_DATA_KV_KEY = "config:public-data";
export const PUBLIC_DATA_SCHEMA_VERSION = 1;
export const PUBLIC_DATA_CACHE_CONTROL = "public, max-age=60, must-revalidate";
export const PUBLIC_DATA_MAX_ANNOUNCEMENTS = 30;
export const PUBLIC_DATA_MAX_HOLIDAYS = 120;
export const PUBLIC_DATA_MAX_ACTIVITIES = 12;
export const PUBLIC_DATA_MAX_JSON_BYTES = 256 * 1024;
export const PUBLIC_DATA_MAX_VALIDATION_ISSUES = 40;

/** App-recognized activity themes and their allowed decoration ids. */
export const PUBLIC_DATA_THEME_DECORATIONS: Readonly<
  Record<string, readonly string[]>
> = {
  christmas: ["snowflake", "pine_branch"],
  changjinhu: ["snow_mountain", "ice_pattern"],
};

export const PUBLIC_DATA_HOLIDAY_KINDS = [
  "holiday",
  "makeup",
  "school_event",
] as const;

export const PUBLIC_DATA_ORIGINS = ["official", "community"] as const;

export type PublicDataOrigin = (typeof PUBLIC_DATA_ORIGINS)[number];
export type PublicDataHolidayKind = (typeof PUBLIC_DATA_HOLIDAY_KINDS)[number];

export interface PublicDataAnnouncement {
  id: string;
  title: string;
  body: string;
  publishedAt: string;
  expiresAt: string | null;
  url: string | null;
  pinned: boolean;
  level: string;
  priority: number;
}

export interface PublicDataHoliday {
  date: string;
  name: string;
  kind: PublicDataHolidayKind;
  note: string;
}

export interface PublicDataActivity {
  id: string;
  announcement: string;
  startsAt: string;
  endsAt: string;
  priority: number;
  themeId: string;
  decorationId: string;
}

export interface PublicDataPayload {
  version: 1;
  updatedAt: number;
  revision: string;
  origin: PublicDataOrigin;
  announcements: PublicDataAnnouncement[];
  holidays: PublicDataHoliday[];
  activities: PublicDataActivity[];
}

export interface PublicDataInput {
  origin: PublicDataOrigin;
  announcements: PublicDataAnnouncement[];
  holidays: PublicDataHoliday[];
  activities: PublicDataActivity[];
}

export interface ValidationIssue {
  path: string;
  message: string;
}

const PUBLIC_DATA_CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, HEAD, OPTIONS",
  "Access-Control-Allow-Headers": "If-None-Match, Content-Type",
  "Access-Control-Expose-Headers": "ETag, Last-Modified, Cache-Control",
  "Access-Control-Max-Age": "86400",
};

const PUBLIC_DATA_SECURITY_HEADERS: Record<string, string> = {
  "X-Content-Type-Options": "nosniff",
  "Referrer-Policy": "no-referrer",
  "X-Frame-Options": "DENY",
  "Permissions-Policy": "camera=(), microphone=(), geolocation=()",
};

const MAX_ID_CHARS = 64;
const MAX_TITLE_CHARS = 80;
const MAX_BODY_CHARS = 600;
const MAX_PUBLISHED_AT_CHARS = 40;
const MAX_ANNOUNCEMENT_LEVEL_CHARS = 24;
const MAX_URL_CHARS = 300;
const MAX_HOLIDAY_DATE_CHARS = 10;
const MAX_HOLIDAY_NAME_CHARS = 60;
const MAX_HOLIDAY_KIND_CHARS = 20;
const MAX_HOLIDAY_NOTE_CHARS = 160;
const MAX_ACTIVITY_ANNOUNCEMENT_CHARS = 240;
const MAX_ACTIVITY_TIME_CHARS = 40;
const MAX_REVISION_CHARS = 80;

const MAX_INT32 = 2_147_483_647;
const MIN_INT32 = -2_147_483_648;

const FORBIDDEN_SINGLE_LINE =
  /[\u0000-\u001F\u007F-\u009F\u2028\u2029]/;
const FORBIDDEN_ZERO_WIDTH = /[\u200B-\u200D\uFEFF]/;
const FORBIDDEN_MULTILINE =
  /[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F-\u009F\u2028\u2029]/;
const ISO_DATE_REGEX = /^(\d{4})-(\d{2})-(\d{2})$/;
const EXPLICIT_TIME_REGEX =
  /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.\d{1,9})?(?:Z|([+-])(\d{2}):(\d{2}))$/;
const WHITESPACE_RUN = /[ \t\n\r]+/;

interface Collector {
  issues: ValidationIssue[];
  add(path: string, message: string): void;
}

function createCollector(): Collector {
  const issues: ValidationIssue[] = [];
  return {
    issues,
    add(path: string, message: string): void {
      if (issues.length < PUBLIC_DATA_MAX_VALIDATION_ISSUES) {
        issues.push({ path, message });
      }
    },
  };
}

function asRecord(value: unknown): Record<string, unknown> | null {
  if (typeof value !== "object" || value === null || Array.isArray(value)) {
    return null;
  }
  return value as Record<string, unknown>;
}

function joinPath(prefix: string, key: string): string {
  return prefix.length === 0 ? key : `${prefix}.${key}`;
}

function checkAllowedKeys(
  record: Record<string, unknown>,
  allowed: readonly string[],
  path: string,
  collector: Collector,
): void {
  const allowedSet = new Set(allowed);
  for (const key of Object.keys(record)) {
    if (!allowedSet.has(key)) {
      collector.add(
        joinPath(path, key),
        `不支持的字段；只允许 ${allowed.join("、")}`,
      );
    }
  }
}

/** Counts Unicode code points so CJK characters count as one, like the client. */
function charLength(value: string): number {
  return Array.from(value).length;
}

function isValidIsoDate(value: string): boolean {
  const match = ISO_DATE_REGEX.exec(value);
  if (!match) return false;
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  if (year < 1 || month < 1 || month > 12 || day < 1 || day > 31) return false;
  const date = new Date(Date.UTC(year, month - 1, day));
  return (
    date.getUTCFullYear() === year &&
    date.getUTCMonth() === month - 1 &&
    date.getUTCDate() === day
  );
}

/**
 * Validates an ISO-8601 datetime that MUST carry an explicit zone (`Z` or
 * `+HH:MM` / `-HH:MM`). Naive local datetimes are rejected.
 */
function parseExplicitTime(value: string): number | null {
  const match = EXPLICIT_TIME_REGEX.exec(value);
  if (!match) return null;
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  const hour = Number(match[4]);
  const minute = Number(match[5]);
  const second = Number(match[6]);
  if (month < 1 || month > 12 || day < 1 || day > 31) return null;
  if (hour > 23 || minute > 59 || second > 59) return null;
  const calendar = new Date(Date.UTC(year, month - 1, day));
  if (
    calendar.getUTCFullYear() !== year ||
    calendar.getUTCMonth() !== month - 1 ||
    calendar.getUTCDate() !== day
  ) {
    return null;
  }
  if (match[7]) {
    const offsetHour = Number(match[8]);
    const offsetMinute = Number(match[9]);
    if (offsetHour > 23 || offsetMinute > 59) return null;
  }
  // JS Date.parse only needs millisecond precision; trim extra fraction digits.
  const normalized = value.replace(/(\.\d{3})\d+/, "$1");
  const parsed = Date.parse(normalized);
  return Number.isFinite(parsed) ? parsed : null;
}

function readSingleLine(
  value: unknown,
  path: string,
  options: { required: boolean; max: number },
  collector: Collector,
): string {
  if (value === undefined || value === null) {
    if (options.required) collector.add(path, "必填");
    return "";
  }
  if (typeof value !== "string") {
    collector.add(path, "必须是字符串");
    return "";
  }
  if (
    FORBIDDEN_SINGLE_LINE.test(value) ||
    FORBIDDEN_ZERO_WIDTH.test(value)
  ) {
    collector.add(path, "不能包含控制字符或零宽字符");
    return "";
  }
  const cleaned = value.replace(WHITESPACE_RUN, " ").trim();
  if (cleaned.length === 0) {
    if (options.required) collector.add(path, "不能为空");
    return "";
  }
  if (charLength(cleaned) > options.max) {
    collector.add(path, `不能超过 ${options.max} 个字符`);
  }
  return cleaned;
}

function readOptionalText(
  value: unknown,
  path: string,
  max: number,
  collector: Collector,
): string | null {
  if (value === undefined || value === null) return null;
  if (typeof value !== "string") {
    collector.add(path, "必须是字符串或 null");
    return null;
  }
  if (
    FORBIDDEN_SINGLE_LINE.test(value) ||
    FORBIDDEN_ZERO_WIDTH.test(value)
  ) {
    collector.add(path, "不能包含控制字符或零宽字符");
    return null;
  }
  const cleaned = value.replace(WHITESPACE_RUN, " ").trim();
  if (cleaned.length === 0) return null;
  if (charLength(cleaned) > max) {
    collector.add(path, `不能超过 ${max} 个字符`);
  }
  return cleaned;
}

function readMultiline(
  value: unknown,
  path: string,
  options: { required: boolean; max: number },
  collector: Collector,
): string {
  if (value === undefined || value === null) {
    if (options.required) collector.add(path, "必填");
    return "";
  }
  if (typeof value !== "string") {
    collector.add(path, "必须是字符串");
    return "";
  }
  if (
    FORBIDDEN_MULTILINE.test(value) ||
    FORBIDDEN_ZERO_WIDTH.test(value)
  ) {
    collector.add(path, "不能包含控制字符或零宽字符");
    return "";
  }
  const normalized = value.replace(/\r\n/g, "\n").replace(/\r/g, "\n").trim();
  if (normalized.length === 0) {
    if (options.required) collector.add(path, "不能为空");
    return "";
  }
  if (charLength(normalized) > options.max) {
    collector.add(path, `不能超过 ${options.max} 个字符`);
  }
  return normalized;
}

function readOptionalHttpsUrl(
  value: unknown,
  path: string,
  collector: Collector,
): string | null {
  if (value === undefined || value === null) return null;
  if (typeof value !== "string") {
    collector.add(path, "必须是字符串或 null");
    return null;
  }
  if (
    FORBIDDEN_SINGLE_LINE.test(value) ||
    FORBIDDEN_ZERO_WIDTH.test(value)
  ) {
    collector.add(path, "不能包含控制字符或零宽字符");
    return null;
  }
  const trimmed = value.trim();
  if (trimmed.length === 0) return null;
  if (charLength(trimmed) > MAX_URL_CHARS) {
    collector.add(path, `不能超过 ${MAX_URL_CHARS} 个字符`);
  }
  if (/\s/.test(trimmed) || /["']/.test(trimmed)) {
    collector.add(path, "URL 不能包含空白或引号");
    return null;
  }
  if (!trimmed.toLowerCase().startsWith("https://")) {
    collector.add(path, "只允许 https:// 开头的链接");
    return null;
  }
  return trimmed;
}

function readArray(
  value: unknown,
  path: string,
  max: number,
  collector: Collector,
): unknown[] {
  if (value === undefined || value === null) return [];
  if (!Array.isArray(value)) {
    collector.add(path, "必须是数组");
    return [];
  }
  if (value.length > max) {
    collector.add(path, `最多允许 ${max} 条（当前 ${value.length} 条）`);
  }
  return value;
}

function validateAnnouncements(
  value: unknown,
  collector: Collector,
): PublicDataAnnouncement[] {
  const entries = readArray(
    value,
    "announcements",
    PUBLIC_DATA_MAX_ANNOUNCEMENTS,
    collector,
  );
  const seen = new Set<string>();
  const result: PublicDataAnnouncement[] = [];
  entries.forEach((item, index) => {
    const base = `announcements[${index}]`;
    const record = asRecord(item);
    if (!record) {
      collector.add(base, "必须是 JSON 对象");
      return;
    }
    checkAllowedKeys(
      record,
      ["id", "title", "body", "publishedAt", "expiresAt", "url", "pinned", "level", "priority"],
      base,
      collector,
    );
    const id = readSingleLine(
      record.id,
      `${base}.id`,
      { required: true, max: MAX_ID_CHARS },
      collector,
    );
    if (id.length > 0) {
      if (seen.has(id)) collector.add(`${base}.id`, "公告 id 不能重复");
      seen.add(id);
    }
    const title = readSingleLine(
      record.title,
      `${base}.title`,
      { required: true, max: MAX_TITLE_CHARS },
      collector,
    );
    const body = readMultiline(
      record.body,
      `${base}.body`,
      { required: false, max: MAX_BODY_CHARS },
      collector,
    );
    const publishedAt =
      readOptionalText(
        record.publishedAt,
        `${base}.publishedAt`,
        MAX_PUBLISHED_AT_CHARS,
        collector,
      ) ?? "";
    const expiresAt = readOptionalText(
      record.expiresAt,
      `${base}.expiresAt`,
      MAX_PUBLISHED_AT_CHARS,
      collector,
    );
    const url = readOptionalHttpsUrl(record.url, `${base}.url`, collector);
    let pinned = false;
    if (record.pinned !== undefined && record.pinned !== null) {
      if (typeof record.pinned !== "boolean") {
        collector.add(`${base}.pinned`, "必须是布尔值");
      } else {
        pinned = record.pinned;
      }
    }
    const level = readSingleLine(
      record.level,
      `${base}.level`,
      { required: false, max: MAX_ANNOUNCEMENT_LEVEL_CHARS },
      collector,
    ).toLowerCase();
    let priority = 0;
    if (record.priority !== undefined && record.priority !== null) {
      if (
        typeof record.priority !== "number" ||
        !Number.isSafeInteger(record.priority) ||
        record.priority < MIN_INT32 ||
        record.priority > MAX_INT32
      ) {
        collector.add(`${base}.priority`, "必须是 32 位整数");
      } else {
        priority = record.priority;
      }
    }
    result.push({
      id,
      title,
      body,
      publishedAt,
      expiresAt,
      url,
      pinned,
      level,
      priority,
    });
  });
  return result;
}

function validateHolidays(
  value: unknown,
  collector: Collector,
): PublicDataHoliday[] {
  const entries = readArray(
    value,
    "holidays",
    PUBLIC_DATA_MAX_HOLIDAYS,
    collector,
  );
  const result: PublicDataHoliday[] = [];
  entries.forEach((item, index) => {
    const base = `holidays[${index}]`;
    const record = asRecord(item);
    if (!record) {
      collector.add(base, "必须是 JSON 对象");
      return;
    }
    checkAllowedKeys(
      record,
      ["date", "name", "kind", "note"],
      base,
      collector,
    );
    const date = readSingleLine(
      record.date,
      `${base}.date`,
      { required: true, max: MAX_HOLIDAY_DATE_CHARS },
      collector,
    );
    if (date.length > 0 && !isValidIsoDate(date)) {
      collector.add(`${base}.date`, "date 必须是合法的 YYYY-MM-DD");
    }
    const name = readSingleLine(
      record.name,
      `${base}.name`,
      { required: true, max: MAX_HOLIDAY_NAME_CHARS },
      collector,
    );
    let kind: PublicDataHolidayKind = "holiday";
    if (record.kind !== undefined && record.kind !== null && record.kind !== "") {
      if (typeof record.kind !== "string") {
        collector.add(`${base}.kind`, "必须是字符串");
      } else {
        const normalized = record.kind.trim().toLowerCase();
        if (
          (PUBLIC_DATA_HOLIDAY_KINDS as readonly string[]).includes(normalized)
        ) {
          kind = normalized as PublicDataHolidayKind;
        } else {
          collector.add(
            `${base}.kind`,
            `未知类型；只允许 ${PUBLIC_DATA_HOLIDAY_KINDS.join("、")}`,
          );
        }
      }
    }
    const note =
      readSingleLine(
        record.note,
        `${base}.note`,
        { required: false, max: MAX_HOLIDAY_NOTE_CHARS },
        collector,
      ) ?? "";
    result.push({ date, name, kind, note });
  });
  return result;
}

function validateActivities(
  value: unknown,
  collector: Collector,
): PublicDataActivity[] {
  const entries = readArray(
    value,
    "activities",
    PUBLIC_DATA_MAX_ACTIVITIES,
    collector,
  );
  const seen = new Set<string>();
  const result: PublicDataActivity[] = [];
  entries.forEach((item, index) => {
    const base = `activities[${index}]`;
    const record = asRecord(item);
    if (!record) {
      collector.add(base, "必须是 JSON 对象");
      return;
    }
    checkAllowedKeys(
      record,
      [
        "id",
        "announcement",
        "startsAt",
        "endsAt",
        "priority",
        "themeId",
        "decorationId",
      ],
      base,
      collector,
    );
    const id = readSingleLine(
      record.id,
      `${base}.id`,
      { required: true, max: MAX_ID_CHARS },
      collector,
    );
    if (id.length > 0) {
      if (seen.has(id)) collector.add(`${base}.id`, "活动 id 不能重复");
      seen.add(id);
    }
    const announcement = readMultiline(
      record.announcement,
      `${base}.announcement`,
      { required: true, max: MAX_ACTIVITY_ANNOUNCEMENT_CHARS },
      collector,
    );
    const startsAt = readSingleLine(
      record.startsAt,
      `${base}.startsAt`,
      { required: true, max: MAX_ACTIVITY_TIME_CHARS },
      collector,
    );
    const startsMs =
      startsAt.length > 0 ? parseExplicitTime(startsAt) : null;
    if (startsAt.length > 0 && startsMs === null) {
      collector.add(
        `${base}.startsAt`,
        "必须是带明确时区（Z 或 +08:00）的 ISO-8601 时间",
      );
    }
    const endsAt = readSingleLine(
      record.endsAt,
      `${base}.endsAt`,
      { required: true, max: MAX_ACTIVITY_TIME_CHARS },
      collector,
    );
    const endsMs = endsAt.length > 0 ? parseExplicitTime(endsAt) : null;
    if (endsAt.length > 0 && endsMs === null) {
      collector.add(
        `${base}.endsAt`,
        "必须是带明确时区（Z 或 +08:00）的 ISO-8601 时间",
      );
    }
    if (startsMs !== null && endsMs !== null && endsMs <= startsMs) {
      collector.add(`${base}.endsAt`, "endsAt 必须晚于 startsAt");
    }
    let priority = 0;
    if (record.priority === undefined || record.priority === null) {
      collector.add(`${base}.priority`, "必填");
    } else if (
      typeof record.priority !== "number" ||
      !Number.isSafeInteger(record.priority) ||
      record.priority < MIN_INT32 ||
      record.priority > MAX_INT32
    ) {
      collector.add(`${base}.priority`, "必须是 32 位整数");
    } else {
      priority = record.priority;
    }
    const themeIdRaw = readSingleLine(
      record.themeId,
      `${base}.themeId`,
      { required: true, max: 40 },
      collector,
    );
    const themeId = themeIdRaw.toLowerCase();
    const allowedDecorations = Object.prototype.hasOwnProperty.call(
      PUBLIC_DATA_THEME_DECORATIONS,
      themeId,
    )
      ? PUBLIC_DATA_THEME_DECORATIONS[themeId]
      : null;
    if (themeId.length > 0 && !allowedDecorations) {
      collector.add(
        `${base}.themeId`,
        `未知主题 ID；只允许 ${Object.keys(PUBLIC_DATA_THEME_DECORATIONS).join("、")}`,
      );
    }
    const decorationRaw = readSingleLine(
      record.decorationId,
      `${base}.decorationId`,
      { required: true, max: 40 },
      collector,
    );
    const decorationId = decorationRaw.toLowerCase();
    const allDecorations = Object.values(PUBLIC_DATA_THEME_DECORATIONS).flat();
    if (decorationId.length > 0) {
      if (!allDecorations.includes(decorationId)) {
        collector.add(
          `${base}.decorationId`,
          `未知装饰 ID；只允许 ${allDecorations.join("、")}`,
        );
      } else if (
        allowedDecorations &&
        !allowedDecorations.includes(decorationId)
      ) {
        collector.add(
          `${base}.decorationId`,
          `装饰与主题不匹配；${themeId} 只允许 ${allowedDecorations.join("、")}`,
        );
      }
    }
    result.push({
      id,
      announcement,
      startsAt,
      endsAt,
      priority,
      themeId: allowedDecorations ? themeId : themeIdRaw,
      decorationId,
    });
  });
  return result;
}

function validateOrigin(
  value: unknown,
  collector: Collector,
): PublicDataOrigin {
  if (value === undefined || value === null) return "community";
  if (typeof value !== "string") {
    collector.add("origin", "必须是 official 或 community");
    return "community";
  }
  const normalized = value.trim().toLowerCase();
  if ((PUBLIC_DATA_ORIGINS as readonly string[]).includes(normalized)) {
    return normalized as PublicDataOrigin;
  }
  collector.add("origin", "必须是 official 或 community");
  return "community";
}

/**
 * Validates an admin publish request body. Unknown fields are rejected so
 * arbitrary CSS/HTML/scripts/URLs can never be accidentally published.
 */
export function validatePublicDataInput(
  input: Record<string, unknown>,
): PublicDataInput {
  const collector = createCollector();
  checkAllowedKeys(
    input,
    ["origin", "announcements", "holidays", "activities", "expectedUpdatedAt"],
    "",
    collector,
  );
  const origin = validateOrigin(input.origin, collector);
  const announcements = validateAnnouncements(input.announcements, collector);
  const holidays = validateHolidays(input.holidays, collector);
  const activities = validateActivities(input.activities, collector);
  if (
    collector.issues.length === 0 &&
    announcements.length === 0 &&
    holidays.length === 0 &&
    activities.length === 0
  ) {
    collector.add("", "至少需要一条公告、节假日或活动");
  }
  if (collector.issues.length > 0) {
    throw new ValidationError("公开数据配置不符合契约", {
      issues: collector.issues,
    });
  }
  return { origin, announcements, holidays, activities };
}

/** Strict validation of the stored/public `config:public-data` payload. */
export function validateStoredPublicData(parsed: unknown): PublicDataPayload {
  const collector = createCollector();
  const record = asRecord(parsed);
  if (!record) {
    collector.add("", "必须是 JSON 对象");
  } else {
    checkAllowedKeys(
      record,
      [
        "version",
        "updatedAt",
        "revision",
        "origin",
        "announcements",
        "holidays",
        "activities",
      ],
      "",
      collector,
    );
  }
  const root = record ?? {};
  if (root.version !== PUBLIC_DATA_SCHEMA_VERSION) {
    collector.add("version", `必须是 ${PUBLIC_DATA_SCHEMA_VERSION}`);
  }
  const updatedAt = root.updatedAt;
  if (
    typeof updatedAt !== "number" ||
    !Number.isSafeInteger(updatedAt) ||
    updatedAt <= 0
  ) {
    collector.add("updatedAt", "必须是大于 0 的整数");
  }
  const revision = readSingleLine(
    root.revision,
    "revision",
    { required: true, max: MAX_REVISION_CHARS },
    collector,
  );
  const origin = validateOrigin(root.origin, collector);
  const announcements = validateAnnouncements(root.announcements, collector);
  const holidays = validateHolidays(root.holidays, collector);
  const activities = validateActivities(root.activities, collector);
  if (
    collector.issues.length === 0 &&
    announcements.length === 0 &&
    holidays.length === 0 &&
    activities.length === 0
  ) {
    collector.add("", "至少需要一条公告、节假日或活动");
  }
  if (collector.issues.length > 0) {
    throw new ValidationError("公开数据不符合契约", {
      issues: collector.issues,
    });
  }
  return {
    version: PUBLIC_DATA_SCHEMA_VERSION,
    updatedAt: updatedAt as number,
    revision,
    origin,
    announcements,
    holidays,
    activities,
  };
}

export async function readPublicDataOrNull(
  env: Env,
): Promise<PublicDataPayload | null> {
  const raw = await env.FLOWER_KV.get(PUBLIC_DATA_KV_KEY);
  if (raw === null || raw === undefined) return null;
  if (typeof raw !== "string") {
    throw new StoredDataError("config:public-data 不是合法 JSON 文本");
  }
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new StoredDataError("config:public-data 不是合法 JSON");
  }
  try {
    return validateStoredPublicData(parsed);
  } catch (error) {
    if (error instanceof ValidationError) {
      throw new StoredDataError(
        "config:public-data 不符合公开数据契约，请通过后台重新发布",
        error.details,
      );
    }
    throw error;
  }
}

export async function publishPublicData(
  env: Env,
  input: Record<string, unknown>,
): Promise<PublicDataPayload> {
  const expectedRaw = input.expectedUpdatedAt;
  let expectedUpdatedAt: number | undefined;
  if (expectedRaw !== undefined) {
    if (
      typeof expectedRaw !== "number" ||
      !Number.isSafeInteger(expectedRaw) ||
      expectedRaw < 0
    ) {
      throw new ValidationError("expectedUpdatedAt 必须是大于等于 0 的整数");
    }
    expectedUpdatedAt = expectedRaw;
  }

  const validated = validatePublicDataInput(input);
  const raw = await env.FLOWER_KV.get(PUBLIC_DATA_KV_KEY);
  let current: PublicDataPayload | null = null;
  let currentCorrupt = false;
  if (typeof raw === "string") {
    try {
      current = validateStoredPublicData(JSON.parse(raw));
    } catch {
      currentCorrupt = true;
    }
  } else if (raw !== null && raw !== undefined) {
    currentCorrupt = true;
  }

  if (expectedUpdatedAt !== undefined) {
    if (expectedUpdatedAt === 0) {
      if (raw !== null && raw !== undefined && !currentCorrupt) {
        throw new HttpError(
          409,
          "publish_conflict",
          "公开数据已被其他操作更新，请刷新后重试",
        );
      }
    } else if (!current || current.updatedAt !== expectedUpdatedAt) {
      throw new HttpError(
        409,
        "publish_conflict",
        "公开数据已被其他操作更新，请刷新后重试",
      );
    }
  }

  const updatedAt = Math.max(Date.now(), (current?.updatedAt ?? 0) + 1);
  const payload: PublicDataPayload = {
    version: PUBLIC_DATA_SCHEMA_VERSION,
    updatedAt,
    revision: `public-data-${updatedAt}`,
    origin: validated.origin,
    announcements: validated.announcements,
    holidays: validated.holidays,
    activities: validated.activities,
  };
  await env.FLOWER_KV.put(PUBLIC_DATA_KV_KEY, JSON.stringify(payload));
  return payload;
}

export async function deletePublicData(env: Env): Promise<void> {
  await env.FLOWER_KV.delete(PUBLIC_DATA_KV_KEY);
}

export function summarizePublicData(payload: PublicDataPayload) {
  return {
    published: true,
    path: PUBLIC_DATA_PATH,
    updatedAt: payload.updatedAt,
    revision: payload.revision,
    origin: payload.origin,
    announcements: payload.announcements.length,
    holidays: payload.holidays.length,
    activities: payload.activities.length,
    activityList: payload.activities.map((activity) => ({
      id: activity.id,
      themeId: activity.themeId,
      decorationId: activity.decorationId,
      priority: activity.priority,
      startsAt: activity.startsAt,
      endsAt: activity.endsAt,
    })),
  };
}

function publicDataError(
  status: number,
  code: string,
  message: string,
  options: {
    extraHeaders?: Record<string, string>;
    omitBody?: boolean;
  } = {},
): Response {
  const headers = new Headers(PUBLIC_DATA_SECURITY_HEADERS);
  headers.set("Content-Type", "application/json; charset=utf-8");
  headers.set("Cache-Control", "no-store");
  for (const [key, value] of Object.entries(PUBLIC_DATA_CORS_HEADERS)) {
    headers.set(key, value);
  }
  for (const [key, value] of Object.entries(options.extraHeaders ?? {})) {
    headers.set(key, value);
  }
  return new Response(
    options.omitBody ? null : JSON.stringify({ ok: false, error: code, message }),
    {
      status,
      headers,
    },
  );
}

/**
 * Public read-only v3 endpoint on the production worker domain.
 * Independent strong ETag (body hash), If-None-Match -> 304, GET/HEAD/OPTIONS.
 */
export async function handlePublicDataRequest(
  request: Request,
  env: Env,
): Promise<Response> {
  const method = request.method.toUpperCase();
  if (method === "OPTIONS") {
    const headers = new Headers(PUBLIC_DATA_SECURITY_HEADERS);
    for (const [key, value] of Object.entries(PUBLIC_DATA_CORS_HEADERS)) {
      headers.set(key, value);
    }
    headers.set("Cache-Control", "no-store");
    return new Response(null, { status: 204, headers });
  }
  if (method !== "GET" && method !== "HEAD") {
    return publicDataError(
      405,
      "method_not_allowed",
      "只支持 GET, HEAD, OPTIONS",
      { extraHeaders: { Allow: "GET, HEAD, OPTIONS" } },
    );
  }

  let payload: PublicDataPayload | null;
  try {
    payload = await readPublicDataOrNull(env);
  } catch (error) {
    if (error instanceof StoredDataError) {
      // Public clients get a generic error; never expose stored-data details.
      return publicDataError(
        503,
        "public_data_unavailable",
        "公开数据暂不可用，请稍后再试",
        { omitBody: method === "HEAD" },
      );
    }
    throw error;
  }
  if (!payload) {
    return publicDataError(
      503,
      "public_data_unavailable",
      "公开数据尚未发布，请稍后再试",
      { omitBody: method === "HEAD" },
    );
  }

  const body = JSON.stringify(payload);
  const etag = await etagFor(body);
  const headers = new Headers(PUBLIC_DATA_SECURITY_HEADERS);
  for (const [key, value] of Object.entries(PUBLIC_DATA_CORS_HEADERS)) {
    headers.set(key, value);
  }
  headers.set("Content-Type", "application/json; charset=utf-8");
  headers.set("Content-Language", "zh-CN");
  headers.set("Cache-Control", PUBLIC_DATA_CACHE_CONTROL);
  headers.set("ETag", etag);
  headers.set("Last-Modified", new Date(payload.updatedAt).toUTCString());

  if (etagMatches(request.headers.get("if-none-match"), etag)) {
    return new Response(null, { status: 304, headers });
  }
  if (method === "HEAD") {
    return new Response(null, { status: 200, headers });
  }
  return new Response(body, { status: 200, headers });
}
