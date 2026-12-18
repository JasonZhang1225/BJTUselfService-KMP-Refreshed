import { ValidationError } from "./errors.ts";
import type { LibraryBucketName } from "./types.ts";

/**
 * Beijing-time calendar context for prompt injection.
 *
 * Pure TypeScript with no Node dependencies. The lunar table covers
 * 1900-01-31 through 2100-12-31; solar terms use an authoritative 2020–2040
 * Beijing-time date table (verified against Hong Kong / Purple Mountain
 * Observatory ephemeris) and fall back to the standard approximation outside
 * that range.
 */

export const BEIJING_OFFSET_MS = 8 * 60 * 60 * 1000;

const WEEKDAYS = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"] as const;

const LUNAR_MONTHS = [
  "正月",
  "二月",
  "三月",
  "四月",
  "五月",
  "六月",
  "七月",
  "八月",
  "九月",
  "十月",
  "冬月",
  "腊月",
] as const;

const LUNAR_DAYS = [
  "初一",
  "初二",
  "初三",
  "初四",
  "初五",
  "初六",
  "初七",
  "初八",
  "初九",
  "初十",
  "十一",
  "十二",
  "十三",
  "十四",
  "十五",
  "十六",
  "十七",
  "十八",
  "十九",
  "二十",
  "廿一",
  "廿二",
  "廿三",
  "廿四",
  "廿五",
  "廿六",
  "廿七",
  "廿八",
  "廿九",
  "三十",
] as const;

const SOLAR_TERMS = [
  "小寒",
  "大寒",
  "立春",
  "雨水",
  "惊蛰",
  "春分",
  "清明",
  "谷雨",
  "立夏",
  "小满",
  "芒种",
  "夏至",
  "小暑",
  "大暑",
  "立秋",
  "处暑",
  "白露",
  "秋分",
  "寒露",
  "霜降",
  "立冬",
  "小雪",
  "大雪",
  "冬至",
] as const;

const SOLAR_TERM_MINUTES = [
  0, 21208, 42467, 63836, 85337, 107014, 128867, 150921, 173149, 195551,
  218072, 240693, 263343, 285989, 308563, 331033, 353350, 375494, 397447,
  419210, 440795, 462224, 483532, 504758,
] as const;

/**
 * Exact Beijing-time (UTC+8) day-of-month for the 24 solar terms (2020–2040),
 * ordered 小寒..冬至 (2 terms per Gregorian month).
 */
const EXACT_SOLAR_TERM_DAYS: Readonly<Record<number, readonly number[]>> = {
  2020: [6, 20, 4, 19, 5, 20, 4, 19, 5, 20, 5, 21, 6, 22, 7, 22, 7, 22, 8, 23, 7, 22, 7, 21],
  2021: [5, 20, 3, 18, 5, 20, 4, 20, 5, 21, 5, 21, 7, 22, 7, 23, 7, 23, 8, 23, 7, 22, 7, 21],
  2022: [5, 20, 4, 19, 5, 20, 5, 20, 5, 21, 6, 21, 7, 23, 7, 23, 7, 23, 8, 23, 7, 22, 7, 22],
  2023: [5, 20, 4, 19, 6, 21, 5, 20, 6, 21, 6, 21, 7, 23, 8, 23, 8, 23, 8, 24, 8, 22, 7, 22],
  2024: [6, 20, 4, 19, 5, 20, 4, 19, 5, 20, 5, 21, 6, 22, 7, 22, 7, 22, 8, 23, 7, 22, 6, 21],
  2025: [5, 20, 3, 18, 5, 20, 4, 20, 5, 21, 5, 21, 7, 22, 7, 23, 7, 23, 8, 23, 7, 22, 7, 21],
  2026: [5, 20, 4, 18, 5, 20, 5, 20, 5, 21, 5, 21, 7, 23, 7, 23, 7, 23, 8, 23, 7, 22, 7, 22],
  2027: [5, 20, 4, 19, 6, 21, 5, 20, 6, 21, 6, 21, 7, 23, 8, 23, 8, 23, 8, 23, 7, 22, 7, 22],
  2028: [6, 20, 4, 19, 5, 20, 4, 19, 5, 20, 5, 21, 6, 22, 7, 22, 7, 22, 8, 23, 7, 22, 6, 21],
  2029: [5, 20, 3, 18, 5, 20, 4, 20, 5, 21, 5, 21, 7, 22, 7, 23, 7, 23, 8, 23, 7, 22, 7, 21],
  2030: [5, 20, 4, 18, 5, 20, 5, 20, 5, 21, 5, 21, 7, 23, 7, 23, 7, 23, 8, 23, 7, 22, 7, 22],
  2031: [5, 20, 4, 19, 6, 21, 5, 20, 6, 21, 6, 21, 7, 23, 8, 23, 8, 23, 8, 23, 7, 22, 7, 22],
  2032: [6, 20, 4, 19, 5, 20, 4, 19, 5, 20, 5, 21, 6, 22, 7, 22, 7, 22, 8, 23, 7, 22, 6, 21],
  2033: [5, 20, 3, 18, 5, 20, 4, 20, 5, 21, 5, 21, 7, 22, 7, 23, 7, 23, 8, 23, 7, 22, 7, 21],
  2034: [5, 20, 4, 18, 5, 20, 5, 20, 5, 21, 5, 21, 7, 23, 7, 23, 7, 23, 8, 23, 7, 22, 7, 22],
  2035: [5, 20, 4, 19, 6, 21, 5, 20, 5, 21, 6, 21, 7, 23, 7, 23, 8, 23, 8, 23, 7, 22, 7, 22],
  2036: [6, 20, 4, 19, 5, 20, 4, 19, 5, 20, 5, 21, 6, 22, 7, 22, 7, 22, 8, 23, 7, 22, 6, 21],
  2037: [5, 20, 3, 18, 5, 20, 4, 20, 5, 21, 5, 21, 7, 22, 7, 23, 7, 23, 8, 23, 7, 22, 7, 21],
  2038: [5, 20, 4, 18, 5, 20, 5, 20, 5, 21, 5, 21, 7, 23, 7, 23, 7, 23, 8, 23, 7, 22, 7, 22],
  2039: [5, 20, 4, 19, 6, 21, 5, 20, 5, 21, 6, 21, 7, 23, 7, 23, 8, 23, 8, 23, 7, 22, 7, 22],
  2040: [6, 20, 4, 19, 5, 20, 4, 19, 5, 20, 5, 21, 6, 22, 7, 22, 7, 22, 8, 23, 7, 22, 6, 21],
};

// Standard 1900–2100 lunar table. Bit layout: leap month in low nibble,
// 13 month-size bits above it, leap-month size at 0x10000.
const LUNAR_INFO = [
  0x04bd8, 0x04ae0, 0x0a570, 0x054d5, 0x0d260, 0x0d950, 0x16554, 0x056a0,
  0x09ad0, 0x055d2, 0x04ae0, 0x0a5b6, 0x0a4d0, 0x0d250, 0x1d255, 0x0b540,
  0x0d6a0, 0x0ada2, 0x095b0, 0x14977, 0x04970, 0x0a4b0, 0x0b4b5, 0x06a50,
  0x06d40, 0x1ab54, 0x02b60, 0x09570, 0x052f2, 0x04970, 0x06566, 0x0d4a0,
  0x0ea50, 0x06e95, 0x05ad0, 0x02b60, 0x186e3, 0x092e0, 0x1c8d7, 0x0c950,
  0x0d4a0, 0x1d8a6, 0x0b550, 0x056a0, 0x1a5b4, 0x025d0, 0x092d0, 0x0d2b2,
  0x0a950, 0x0b557, 0x06ca0, 0x0b550, 0x15355, 0x04da0, 0x0a5b0, 0x14573,
  0x052b0, 0x0a9a8, 0x0e950, 0x06aa0, 0x0aea6, 0x0ab50, 0x04b60, 0x0aae4,
  0x0a570, 0x05260, 0x0f263, 0x0d950, 0x05b57, 0x056a0, 0x096d0, 0x04dd5,
  0x04ad0, 0x0a4d0, 0x0d4d4, 0x0d250, 0x0d558, 0x0b540, 0x0b6a0, 0x195a6,
  0x095b0, 0x049b0, 0x0a974, 0x0a4b0, 0x0b27a, 0x06a50, 0x06d40, 0x0af46,
  0x0ab60, 0x09570, 0x04af5, 0x04970, 0x064b0, 0x074a3, 0x0ea50, 0x06b58,
  0x055c0, 0x0ab60, 0x096d5, 0x092e0, 0x0c960, 0x0d954, 0x0d4a0, 0x0da50,
  0x07552, 0x056a0, 0x0abb7, 0x025d0, 0x092d0, 0x0cab5, 0x0a950, 0x0b4a0,
  0x0baa4, 0x0ad50, 0x055d9, 0x04ba0, 0x0a5b0, 0x15176, 0x052b0, 0x0a930,
  0x07954, 0x06aa0, 0x0ad50, 0x05b52, 0x04b60, 0x0a6e6, 0x0a4e0, 0x0d260,
  0x0ea65, 0x0d530, 0x05aa0, 0x076a3, 0x096d0, 0x04afb, 0x04ad0, 0x0a4d0,
  0x1d0b6, 0x0d250, 0x0d520, 0x0dd45, 0x0b5a0, 0x056d0, 0x055b2, 0x049b0,
  0x0a577, 0x0a4b0, 0x0aa50, 0x1b255, 0x06d20, 0x0ada0, 0x14b63, 0x09370,
  0x049f8, 0x04970, 0x064b0, 0x168a6, 0x0ea50, 0x06b20, 0x1a6c4, 0x0aae0,
  0x0a2e0, 0x0d2e3, 0x0c960, 0x0d557, 0x0d4a0, 0x0da50, 0x05d55, 0x056a0,
  0x0a6d0, 0x055d4, 0x052d0, 0x0a9b8, 0x0a950, 0x0b4a0, 0x0b6a6, 0x0ad50,
  0x055a0, 0x0aba4, 0x0a5b0, 0x052b0, 0x0b273, 0x06930, 0x07337, 0x06aa0,
  0x0ad50, 0x14b55, 0x04b60, 0x0a570, 0x054e4, 0x0d160, 0x0e968, 0x0d520,
  0x0daa0, 0x16aa6, 0x056d0, 0x04ae0, 0x0a9d4, 0x0a2d0, 0x0d150, 0x0f252,
  0x0d520,
] as const;

export interface LunarDate {
  year: number;
  month: number;
  day: number;
  isLeap: boolean;
  label: string;
}

export interface SolarTermInfo {
  name: string;
  date: string;
  /** Positive means the term is in the future, 0 means today. */
  dayOffset: number;
}

export interface CalendarContext {
  date: string;
  weekday: string;
  weekdayIndex: number;
  season: string;
  lunar: LunarDate;
  solarTerm: SolarTermInfo | null;
  festival: string | null;
  campusPhase: string;
  contextLabel: string;
  promptText: string;
}

function parseDate(date: string): { year: number; month: number; day: number } {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date);
  if (!match) throw new ValidationError(`date 必须是合法的 YYYY-MM-DD：${date}`);
  return {
    year: Number(match[1]),
    month: Number(match[2]),
    day: Number(match[3]),
  };
}

function utcDayNumber(year: number, month: number, day: number): number {
  return Math.floor(Date.UTC(year, month - 1, day) / 86_400_000);
}

function lunarYearDays(year: number): number {
  const info = LUNAR_INFO[year - 1900];
  let sum = 348;
  for (let bit = 0x8000; bit > 0x8; bit >>= 1) {
    sum += info & bit ? 1 : 0;
  }
  return sum + lunarLeapDays(year);
}

function lunarLeapMonth(year: number): number {
  return LUNAR_INFO[year - 1900] & 0xf;
}

function lunarLeapDays(year: number): number {
  if (lunarLeapMonth(year) === 0) return 0;
  return LUNAR_INFO[year - 1900] & 0x10000 ? 30 : 29;
}

function lunarMonthDays(year: number, month: number): number {
  return LUNAR_INFO[year - 1900] & (0x10000 >> month) ? 30 : 29;
}

export function solarToLunar(year: number, month: number, day: number): LunarDate {
  if (year < 1900 || year > 2100) {
    throw new ValidationError("农历日期仅支持 1900-01-31 至 2100-12-31");
  }
  let offset = utcDayNumber(year, month, day) - utcDayNumber(1900, 1, 31);
  if (offset < 0) {
    throw new ValidationError("农历日期仅支持 1900-01-31 至 2100-12-31");
  }
  let lunarYear = 1900;
  while (lunarYear < 2100 && offset >= lunarYearDays(lunarYear)) {
    offset -= lunarYearDays(lunarYear);
    lunarYear += 1;
  }

  const leap = lunarLeapMonth(lunarYear);
  let isLeap = false;
  let lunarMonth = 1;
  while (lunarMonth <= 12) {
    const days = isLeap
      ? lunarLeapDays(lunarYear)
      : lunarMonthDays(lunarYear, lunarMonth);
    if (offset < days) break;
    offset -= days;
    if (leap === lunarMonth && !isLeap) {
      isLeap = true;
    } else {
      isLeap = false;
      lunarMonth += 1;
    }
  }

  const lunarDay = offset + 1;
  const monthLabel = `${isLeap ? "闰" : ""}${LUNAR_MONTHS[lunarMonth - 1] ?? `${lunarMonth}月`}`;
  return {
    year: lunarYear,
    month: lunarMonth,
    day: lunarDay,
    isLeap,
    label: `${monthLabel}${LUNAR_DAYS[lunarDay - 1] ?? `${lunarDay}日`}`,
  };
}

/** Solar-term day of month (Beijing time): exact for 2020–2040, approximate outside. */
export function solarTermDay(year: number, termIndex: number): number {
  const exact = EXACT_SOLAR_TERM_DAYS[year];
  if (exact && exact[termIndex] !== undefined) {
    return exact[termIndex];
  }
  const minutes =
    31_556_925_974.7 * (year - 1900) + SOLAR_TERM_MINUTES[termIndex] * 60_000;
  const date = new Date(Date.UTC(1900, 0, 6, 2, 5) + minutes);
  return date.getUTCDate();
}

function solarTermDate(year: number, termIndex: number): {
  year: number;
  month: number;
  day: number;
  name: string;
} {
  const month = Math.floor(termIndex / 2) + 1;
  return {
    year,
    month,
    day: solarTermDay(year, termIndex),
    name: SOLAR_TERMS[termIndex],
  };
}

function nearestSolarTerm(
  year: number,
  month: number,
  day: number,
): SolarTermInfo | null {
  const target = utcDayNumber(year, month, day);
  const candidates: Array<{ name: string; date: string; dayNumber: number }> = [];
  for (const candidateYear of [year - 1, year, year + 1]) {
    for (let index = 0; index < SOLAR_TERMS.length; index += 1) {
      const term = solarTermDate(candidateYear, index);
      const date = `${term.year.toString().padStart(4, "0")}-${term.month
        .toString()
        .padStart(2, "0")}-${term.day.toString().padStart(2, "0")}`;
      candidates.push({
        name: term.name,
        date,
        dayNumber: utcDayNumber(term.year, term.month, term.day),
      });
    }
  }
  let best: { name: string; date: string; offset: number } | null = null;
  for (const candidate of candidates) {
    const offset = candidate.dayNumber - target;
    if (Math.abs(offset) > 3) continue;
    if (best === null || Math.abs(offset) < Math.abs(best.offset)) {
      best = { name: candidate.name, date: candidate.date, offset };
    }
  }
  return best
    ? { name: best.name, date: best.date, dayOffset: best.offset }
    : null;
}

function seasonOf(month: number): string {
  if (month >= 3 && month <= 5) return "春季";
  if (month >= 6 && month <= 8) return "夏季";
  if (month >= 9 && month <= 11) return "秋季";
  return "冬季";
}

function festivalFor(
  month: number,
  day: number,
  lunar: LunarDate,
  solarTerm: SolarTermInfo | null,
): string | null {
  const gregorian: Record<string, string> = {
    "1-1": "元旦",
    "5-1": "劳动节",
    "5-4": "青年节",
    "6-1": "儿童节",
    "9-10": "教师节",
    "10-1": "国庆节",
  };
  const gregorianHit = gregorian[`${month}-${day}`];
  if (gregorianHit) return gregorianHit;

  if (solarTerm?.dayOffset === 0) {
    if (solarTerm.name === "清明") return "清明节";
    if (solarTerm.name === "冬至") return "冬至";
  }

  if (lunar.isLeap) return null;
  const lunarKey = `${lunar.month}-${lunar.day}`;
  const lunarHits: Record<string, string> = {
    "1-1": "春节",
    "1-15": "元宵节",
    "5-5": "端午节",
    "7-7": "七夕",
    "8-15": "中秋节",
    "9-9": "重阳节",
    "12-8": "腊八节",
  };
  if (lunarHits[lunarKey]) return lunarHits[lunarKey];

  // 除夕: last day of the 12th lunar month.
  if (lunar.month === 12) {
    const days = lunarMonthDays(lunar.year, 12);
    if (lunar.day === days) return "除夕";
  }
  return null;
}

export function buildCalendarContext(
  date: string,
  campusPhase = "",
): CalendarContext {
  const { year, month, day } = parseDate(date);
  const weekdayIndex = new Date(Date.UTC(year, month - 1, day)).getUTCDay();
  const weekday = WEEKDAYS[weekdayIndex];
  const season = seasonOf(month);
  const lunar = solarToLunar(year, month, day);
  const solarTerm = nearestSolarTerm(year, month, day);
  const festival = festivalFor(month, day, lunar, solarTerm);
  const phase = campusPhase.trim();

  const termLabel =
    solarTerm === null
      ? season
      : solarTerm.dayOffset === 0
        ? solarTerm.name
        : solarTerm.dayOffset > 0
          ? `距${solarTerm.name}还有${solarTerm.dayOffset}天`
          : `${solarTerm.name}已过${Math.abs(solarTerm.dayOffset)}天`;

  const contextLabel = [
    ...new Set(
      [`农历${lunar.label}`, termLabel, festival, weekday, phase || null].filter(
        (part): part is string => Boolean(part),
      ),
    ),
  ].join(" · ");

  const promptText = [
    `公历：${date}（${weekday}）`,
    `季节：${season}`,
    `农历：${lunar.label}${lunar.isLeap ? "（闰月）" : ""}`,
    solarTerm === null
      ? `节气：最近没有 3 天内的节气`
      : solarTerm.dayOffset === 0
        ? `节气：今天是${solarTerm.name}`
        : solarTerm.dayOffset > 0
          ? `节气：距${solarTerm.name}还有 ${solarTerm.dayOffset} 天`
          : `节气：${solarTerm.name}已过 ${Math.abs(solarTerm.dayOffset)} 天`,
    `节日：${festival ?? "无"}`,
    `校历/时点：${phase || "未设置"}`,
  ].join("\n");

  return {
    date,
    weekday,
    weekdayIndex,
    season,
    lunar,
    solarTerm,
    festival,
    campusPhase: phase,
    contextLabel,
    promptText,
  };
}

// region 图书馆座位预约语境（V3，个人化提醒仅本地/受鉴权上下文）

/** 临近签到窗的前置提醒窗口：提前 30 分钟开始提示，至签到截止为止。 */
export const LIBRARY_CHECKIN_NEAR_SECONDS = 30 * 60;
const LIBRARY_SIGN_MINUTES = 20;
const LIBRARY_WEEKDAYS = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"] as const;

export interface LibrarySeatReservationInput {
  id?: number;
  room: string;
  seat: string;
  /** 预约使用日 YYYY-MM-DD（北京时间）；缺失时由 startEpoch 推导。 */
  date?: string;
  /** HH:mm（北京时间）；缺失时由 startEpoch 推导。 */
  startTime?: string;
  endTime?: string;
  /** Epoch 秒。 */
  startEpoch?: number;
  /** 预约创建时刻（Epoch 秒）；用于判断提前预约/现约。 */
  createdAtEpoch?: number;
  /** 系统返回的签到截止（Epoch 秒，对应 expireTime）。 */
  expireEpoch?: number;
  /** 系统显式返回的签到窗口（Epoch 秒）。 */
  checkInStartEpoch?: number;
  checkInEndEpoch?: number;
  checkInStartText?: string;
  checkInEndText?: string;
  /** wait_check_in / in_use / away / supervised / other */
  status?: string;
  immediateSeating?: boolean;
  timing?: "advance" | "immediate";
}

export interface LibrarySeatContextInput {
  /** 当前时刻（Epoch 秒）。 */
  nowEpoch: number;
  /** 今晚已无课（由本地课表或受鉴权上下文确认）；公开词库生成不得传入个人预约。 */
  tonightNoClass?: boolean;
  reservations: readonly LibrarySeatReservationInput[];
}

export interface LibraryCheckInWindowInfo {
  startEpoch: number;
  endEpoch: number;
  timing: "advance" | "immediate";
  source: "system_window" | "system_expire" | "advance_rule" | "immediate_rule";
}

export interface LibrarySeatPromptContext {
  /** 可直接拼入提示词的个人语境原文；仅在本地/受鉴权上下文使用。 */
  promptText: string;
  /** 命中的 V3 个人图书馆桶。 */
  activeBuckets: LibraryBucketName[];
  hints: string[];
  /** 恒为 true：调用方必须确保不投影到公开/共享词库。 */
  personal: true;
}

function libraryBeijingEpoch(date: string, time: string): number {
  const dateMatch = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date);
  const timeMatch = /^(\d{2}):(\d{2})$/.exec(time);
  if (!dateMatch || !timeMatch) return Number.NaN;
  const [, y, mo, d] = dateMatch;
  const [, h, mi] = timeMatch;
  return Date.UTC(Number(y), Number(mo) - 1, Number(d), Number(h), Number(mi)) / 1000 - 8 * 3600;
}

export function libraryBeijingDate(epochSeconds: number): string {
  return new Date((epochSeconds + 8 * 3600) * 1000).toISOString().slice(0, 10);
}

export function libraryBeijingClock(epochSeconds: number): string {
  return new Date((epochSeconds + 8 * 3600) * 1000).toISOString().slice(11, 16);
}

export function formatLibraryBeijingDateTime(epochSeconds: number): string {
  const date = libraryBeijingDate(epochSeconds);
  const weekday = LIBRARY_WEEKDAYS[new Date(`${date}T00:00:00Z`).getUTCDay()];
  return `${date}（${weekday}）${libraryBeijingClock(epochSeconds)}`;
}

function addBeijingDays(date: string, days: number): string {
  return new Date(Date.parse(`${date}T00:00:00Z`) + days * 86_400_000).toISOString().slice(0, 10);
}

/**
 * 与服务端/KMP 同构的签到窗口计算：系统显式窗口 > 系统 expire > 规则兜底。
 * 提前预约兜底为开始时间 ± signDuration（默认 20 分钟）；现约兜底为创建时刻 + 20 分钟。
 */
export function resolveLibraryCheckInWindow(
  reservation: LibrarySeatReservationInput,
  startEpochInput?: number,
): LibraryCheckInWindowInfo | null {
  const startEpoch = startEpochInput ?? reservation.startEpoch
    ?? (reservation.date && reservation.startTime
      ? libraryBeijingEpoch(reservation.date, reservation.startTime)
      : Number.NaN);
  if (!Number.isFinite(startEpoch) || startEpoch <= 0) return null;
  const created = reservation.createdAtEpoch && reservation.createdAtEpoch > 0
    ? reservation.createdAtEpoch : null;
  const timing: "advance" | "immediate" = reservation.timing
    ?? (reservation.immediateSeating || (created !== null && startEpoch <= created)
      ? "immediate" : "advance");
  const signMillis = LIBRARY_SIGN_MINUTES * 60;
  const systemStart = reservation.checkInStartEpoch && reservation.checkInStartEpoch > 0
    ? reservation.checkInStartEpoch : null;
  const systemEnd = reservation.checkInEndEpoch && reservation.checkInEndEpoch > 0
    ? reservation.checkInEndEpoch : null;
  if (systemStart !== null && systemEnd !== null && systemEnd >= systemStart) {
    return { startEpoch: systemStart, endEpoch: systemEnd, timing, source: "system_window" };
  }
  const systemDeadline = reservation.expireEpoch && reservation.expireEpoch > 0
    ? reservation.expireEpoch : systemEnd;
  if (systemDeadline !== null) {
    const start = systemStart !== null
      ? systemStart
      : timing === "advance"
        ? startEpoch - signMillis
        : created ?? Math.min(startEpoch, systemDeadline);
    if (systemDeadline >= start) {
      return { startEpoch: start, endEpoch: systemDeadline, timing, source: "system_expire" };
    }
  }
  if (timing === "advance") {
    return { startEpoch: startEpoch - signMillis, endEpoch: startEpoch + signMillis, timing, source: "advance_rule" };
  }
  const base = created ?? startEpoch;
  return { startEpoch: base, endEpoch: base + signMillis, timing, source: "immediate_rule" };
}

/**
 * 生成个人图书馆预约语境（仅本地/受鉴权上下文）。公开/共享词库生成流程
 * 不得调用本函数或把真实预约信息写入共享语料/公开 payload。
 */
export function buildLibrarySeatContext(input: LibrarySeatContextInput): LibrarySeatPromptContext {
  const nowEpoch = input.nowEpoch;
  const today = libraryBeijingDate(nowEpoch);
  const tomorrow = addBeijingDays(today, 1);
  const hints: string[] = [];
  const activeBuckets: LibraryBucketName[] = [];
  for (const reservation of input.reservations ?? []) {
    const startEpoch = reservation.startEpoch
      ?? (reservation.date && reservation.startTime
        ? libraryBeijingEpoch(reservation.date, reservation.startTime)
        : Number.NaN);
    if (!Number.isFinite(startEpoch) || startEpoch <= 0) continue;
    const date = reservation.date?.trim() || libraryBeijingDate(startEpoch);
    const startTime = reservation.startTime?.trim() || libraryBeijingClock(startEpoch);
    const room = reservation.room?.trim() || "图书馆";
    const seat = reservation.seat?.trim() || "";
    const label = seat ? `${room} ${seat}` : room;
    const waitCheckIn = !reservation.status || reservation.status === "wait_check_in";
    const window = resolveLibraryCheckInWindow(reservation, startEpoch);
    if (
      waitCheckIn &&
      window !== null &&
      nowEpoch >= window.startEpoch - LIBRARY_CHECKIN_NEAR_SECONDS &&
      nowEpoch <= window.endEpoch
    ) {
      if (!activeBuckets.includes("LIBRARY_CHECKIN")) activeBuckets.push("LIBRARY_CHECKIN");
      const deadlineText = reservation.checkInEndText?.trim() || formatLibraryBeijingDateTime(window.endEpoch);
      const deadlineClock = libraryBeijingClock(window.endEpoch);
      const hint = `临近图书馆座位签到窗：${label}，签到截止 ${deadlineText}（${deadlineClock}），请及时签到。`;
      if (!hints.includes(hint)) hints.push(hint);
    }
    if (input.tonightNoClass === true && date === tomorrow && startTime < "12:00") {
      if (!activeBuckets.includes("LIBRARY_MORNING")) activeBuckets.push("LIBRARY_MORNING");
      const hint = `今晚已无课，明早 ${date} ${startTime} 有图书馆预约（${label}），记得早起去馆。`;
      if (!hints.includes(hint)) hints.push(hint);
    }
  }
  const promptText = hints.length === 0
    ? ""
    : [
        "图书馆座位预约语境（仅本机/受鉴权上下文，不得写入公开或共享词库）：",
        ...hints.map((hint) => `- ${hint}`),
      ].join("\n");
  return { promptText, activeBuckets, hints, personal: true };
}

// endregion

