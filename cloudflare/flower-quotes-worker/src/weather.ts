import { beijingDate } from "./quotes.ts";
import type { Env } from "./types.ts";

/**
 * Dual-source campus weather context.
 *
 * - Primary: QWeather (JWT via Ed25519 first, API Key fallback).
 * - Trend/fill: Open-Meteo (ECMWF IFS).
 *
 * Every source has its own 5s timeout and soft-fails independently so weather
 * can never block or fail quote generation. Raw temperatures stay inside KV
 * (`weather:history`) and the LLM prompt only; the public quote JSON never
 * exposes them.
 */

export const KEY_WEATHER_HISTORY = "weather:history";
export const WEATHER_HISTORY_DAYS = 14;
export const WEATHER_FETCH_TIMEOUT_MS = 5_000;
export const DEFAULT_QWEATHER_LOCATION = "101010200";
export const DEFAULT_WEATHER_LAT = 39.9517;
export const DEFAULT_WEATHER_LON = 116.3426;
export const OPEN_METEO_FORECAST_URL = "https://api.open-meteo.com/v1/forecast";
export const WEATHER_PROMPT_GUIDANCE =
  "天气参考仅用于氛围与关心：仅借用冷暖体感、温差变化和明显雨雪趋势做自然关心或氛围点缀，严禁把具体温度数字写死进台词，也不要每句都强行提天气。";

export type WeatherSource = "qweather" | "open-meteo";

export interface WeatherDay {
  date: string;
  source: WeatherSource;
  tempMin: number;
  tempMax: number;
  textDay: string;
  textNight: string;
  precipMm: number;
  windScale: string;
}

export interface WeatherHistoryRecord extends WeatherDay {
  fetchedAt: string;
}

export interface WeatherSourceReport {
  ok: boolean;
  skipped: boolean;
  auth: "jwt" | "api-key" | "none";
  error?: string;
}

export interface WeatherContext {
  date: string;
  ok: boolean;
  summary: string;
  promptText: string;
  qweatherOk: boolean;
  openMeteoOk: boolean;
  qweatherAuth: "jwt" | "api-key" | "none";
  qweatherError?: string;
  openMeteoError?: string;
  sources: {
    qweather: WeatherSourceReport;
    openMeteo: WeatherSourceReport;
  };
  archiveDate: string | null;
  historyLatestDate: string | null;
  historyDates: string[];
  fetchedAt: string;
}

export interface WeatherContextOptions {
  fetcher?: typeof fetch;
  nowMs?: number;
  timeoutMs?: number;
}

function trimmed(value: string | undefined): string | undefined {
  if (typeof value !== "string") return undefined;
  const result = value.trim();
  return result.length > 0 ? result : undefined;
}

function numberOr(value: string | number | undefined, fallback: number): number {
  if (typeof value === "number") {
    return Number.isFinite(value) ? value : fallback;
  }
  if (typeof value !== "string" || value.trim() === "") return fallback;
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : fallback;
}

function round1(value: number): number {
  return Math.round(value * 10) / 10;
}

function shiftDate(date: string, days: number): string {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date);
  if (!match) return date;
  const base = Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3]));
  const shifted = new Date(base + days * 86_400_000);
  return shifted.toISOString().slice(0, 10);
}

function isIsoDate(value: unknown): value is string {
  return typeof value === "string" && /^\d{4}-\d{2}-\d{2}$/.test(value);
}

function normalizePem(raw: string): string {
  return raw.replace(/\\n/g, "\n").trim();
}

function base64UrlEncodeBytes(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i += 1) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function base64UrlEncodeText(text: string): string {
  return base64UrlEncodeBytes(new TextEncoder().encode(text));
}

function pemToBytes(pem: string): Uint8Array<ArrayBuffer> {
  const cleaned = normalizePem(pem)
    .replace(/-----BEGIN [^-]+-----/g, "")
    .replace(/-----END [^-]+-----/g, "")
    .replace(/\s+/g, "");
  const binary = atob(cleaned);
  const buffer = new ArrayBuffer(binary.length);
  const bytes = new Uint8Array(buffer);
  for (let i = 0; i < binary.length; i += 1) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

/** Signs a short-lived QWeather Ed25519 JWT using Workers-native WebCrypto. */
export async function createQWeatherJwt(
  privateKeyPem: string,
  keyId: string,
  projectId: string,
  nowMs: number = Date.now(),
): Promise<string> {
  const header = base64UrlEncodeText(
    JSON.stringify({ alg: "EdDSA", typ: "JWT", kid: keyId }),
  );
  const nowSeconds = Math.floor(nowMs / 1000);
  const payload = base64UrlEncodeText(
    JSON.stringify({
      sub: projectId,
      iat: nowSeconds - 30,
      exp: nowSeconds + 900,
    }),
  );
  const signingInput = `${header}.${payload}`;
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToBytes(privateKeyPem),
    { name: "Ed25519" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign(
    { name: "Ed25519" },
    key,
    new TextEncoder().encode(signingInput),
  );
  return `${signingInput}.${base64UrlEncodeBytes(new Uint8Array(signature))}`;
}

const WMO_DESCRIPTIONS: Readonly<Record<number, string>> = {
  0: "晴",
  1: "晴间多云",
  2: "多云",
  3: "阴",
  45: "雾",
  48: "雾",
  51: "毛毛雨",
  53: "毛毛雨",
  55: "毛毛雨",
  56: "冻雨",
  57: "冻雨",
  61: "小雨",
  63: "中雨",
  65: "大雨",
  66: "冻雨",
  67: "冻雨",
  71: "小雪",
  73: "中雪",
  75: "大雪",
  77: "雪粒",
  80: "阵雨",
  81: "阵雨",
  82: "强阵雨",
  85: "阵雪",
  86: "阵雪",
  95: "雷阵雨",
  96: "雷阵雨",
  99: "雷阵雨",
};

export function describeWmoCode(code: number): string {
  return WMO_DESCRIPTIONS[code] ?? "多云";
}

export function beaufortScaleFromKmh(kmh: number): string {
  const thresholds = [1, 6, 12, 20, 29, 39, 50, 62, 75, 89, 103, 118];
  let level = 0;
  for (const threshold of thresholds) {
    if (kmh >= threshold) level += 1;
    else break;
  }
  return `${level}级`;
}

/**
 * Precipitation under 1 mm must never be described as rain/snow, even if the
 * upstream condition text or WMO code suggested drizzle/flurries.
 */
export function normalizeWeatherCondition(
  text: string,
  precipMm: number,
): string {
  const cleaned = text.trim();
  if (precipMm < 1 && /[雨雪雹]/.test(cleaned)) return "多云";
  return cleaned.length > 0 ? cleaned : "多云";
}

async function fetchTextWithTimeout(
  fetcher: typeof fetch,
  url: string,
  init: RequestInit,
  timeoutMs: number,
): Promise<{ status: number; ok: boolean; text: string }> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const response = await fetcher(url, {
      ...init,
      redirect: "manual",
      signal: controller.signal,
    });
    const text = await response.text();
    return { status: response.status, ok: response.ok, text };
  } finally {
    clearTimeout(timer);
  }
}

function errorMessage(error: unknown): string {
  const name = (error as { name?: string } | null)?.name;
  if (name === "AbortError" || name === "TimeoutError") return "timeout";
  return error instanceof Error ? error.message.slice(0, 160) : String(error).slice(0, 160);
}

interface SourceResult<T> {
  days: T[];
  auth: "jwt" | "api-key" | "none";
  skipped: boolean;
  error?: string;
}

async function fetchQWeather(
  env: Env,
  fetcher: typeof fetch,
  nowMs: number,
  timeoutMs: number,
): Promise<SourceResult<WeatherDay>> {
  const rawHost = trimmed(env.QWEATHER_API_HOST);
  if (!rawHost) {
    return { days: [], auth: "none", skipped: true, error: "QWEATHER_API_HOST 未配置" };
  }
  const host = rawHost.replace(/^https?:\/\//i, "").replace(/\/+$/, "");
  const location = trimmed(env.QWEATHER_LOCATION) ?? DEFAULT_QWEATHER_LOCATION;
  const headers: Record<string, string> = { Accept: "application/json" };
  let auth: "jwt" | "api-key" | "none" = "none";

  const privateKey = trimmed(env.QWEATHER_PRIVATE_KEY);
  const keyId = trimmed(env.QWEATHER_KEY_ID);
  const projectId = trimmed(env.QWEATHER_PROJECT_ID);
  const apiKey = trimmed(env.QWEATHER_API_KEY);
  let jwtError: string | undefined;
  if (privateKey && keyId && projectId) {
    try {
      const jwt = await createQWeatherJwt(privateKey, keyId, projectId, nowMs);
      headers.Authorization = `Bearer ${jwt}`;
      auth = "jwt";
    } catch (error) {
      jwtError = `JWT 签发失败：${errorMessage(error)}`;
    }
  }
  if (auth === "none" && apiKey) {
    headers["X-QW-Api-Key"] = apiKey;
    auth = "api-key";
  }
  if (auth === "none") {
    return {
      days: [],
      auth: "none",
      skipped: true,
      error: jwtError ?? "和风鉴权未配置",
    };
  }

  const url = `https://${host}/v7/weather/7d?location=${encodeURIComponent(location)}&lang=zh`;
  try {
    const { ok, status, text } = await fetchTextWithTimeout(
      fetcher,
      url,
      { method: "GET", headers },
      timeoutMs,
    );
    if (!ok) {
      return { days: [], auth, skipped: false, error: `HTTP ${status}` };
    }
    const parsed = JSON.parse(text) as Record<string, unknown>;
    if (typeof parsed.code === "string" && parsed.code !== "200") {
      return { days: [], auth, skipped: false, error: `和风返回 code ${parsed.code}` };
    }
    const daily = Array.isArray(parsed.daily) ? parsed.daily : [];
    const days: WeatherDay[] = [];
    for (const item of daily) {
      if (typeof item !== "object" || item === null) continue;
      const record = item as Record<string, unknown>;
      if (!isIsoDate(record.fxDate)) continue;
      const tempMin = Number(record.tempMin);
      const tempMax = Number(record.tempMax);
      if (!Number.isFinite(tempMin) || !Number.isFinite(tempMax)) continue;
      const precipMm = round1(numberOr(record.precip as string | number | undefined, 0));
      const textDay = normalizeWeatherCondition(
        typeof record.textDay === "string" ? record.textDay : "",
        precipMm,
      );
      const textNight = normalizeWeatherCondition(
        typeof record.textNight === "string" ? record.textNight : "",
        precipMm,
      );
      days.push({
        date: record.fxDate,
        source: "qweather",
        tempMin,
        tempMax,
        textDay,
        textNight,
        precipMm,
        windScale:
          typeof record.windScaleDay === "string" ? record.windScaleDay.trim() : "",
      });
    }
    if (days.length === 0) {
      return { days: [], auth, skipped: false, error: "和风未返回可用日期" };
    }
    return { days, auth, skipped: false };
  } catch (error) {
    return { days: [], auth, skipped: false, error: errorMessage(error) };
  }
}

async function fetchOpenMeteo(
  env: Env,
  fetcher: typeof fetch,
  timeoutMs: number,
): Promise<SourceResult<WeatherDay>> {
  const lat = numberOr(trimmed(env.WEATHER_LAT), DEFAULT_WEATHER_LAT);
  const lon = numberOr(trimmed(env.WEATHER_LON), DEFAULT_WEATHER_LON);
  const url =
    `${OPEN_METEO_FORECAST_URL}?latitude=${lat}&longitude=${lon}` +
    "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,wind_speed_10m_max" +
    "&models=ecmwf_ifs&past_days=3&forecast_days=4&timezone=Asia%2FShanghai";
  try {
    const { ok, status, text } = await fetchTextWithTimeout(
      fetcher,
      url,
      { method: "GET", headers: { Accept: "application/json" } },
      timeoutMs,
    );
    if (!ok) {
      return { days: [], auth: "none", skipped: false, error: `HTTP ${status}` };
    }
    const parsed = JSON.parse(text) as Record<string, unknown>;
    const daily = parsed.daily;
    if (typeof daily !== "object" || daily === null) {
      return { days: [], auth: "none", skipped: false, error: "Open-Meteo 缺少 daily" };
    }
    const d = daily as Record<string, unknown>;
    const times = Array.isArray(d.time) ? d.time : [];
    const codes = Array.isArray(d.weather_code) ? d.weather_code : [];
    const maxes = Array.isArray(d.temperature_2m_max) ? d.temperature_2m_max : [];
    const mins = Array.isArray(d.temperature_2m_min) ? d.temperature_2m_min : [];
    const precips = Array.isArray(d.precipitation_sum) ? d.precipitation_sum : [];
    const winds = Array.isArray(d.wind_speed_10m_max) ? d.wind_speed_10m_max : [];
    const days: WeatherDay[] = [];
    for (let index = 0; index < times.length; index += 1) {
      const date = times[index];
      if (!isIsoDate(date)) continue;
      const tempMax = Number(maxes[index]);
      const tempMin = Number(mins[index]);
      if (!Number.isFinite(tempMax) || !Number.isFinite(tempMin)) continue;
      const precipMm = round1(numberOr(precips[index] as number | undefined, 0));
      const code = Number(codes[index]);
      const description = normalizeWeatherCondition(
        describeWmoCode(Number.isFinite(code) ? code : -1),
        precipMm,
      );
      const windKmh = numberOr(winds[index] as number | undefined, 0);
      days.push({
        date,
        source: "open-meteo",
        tempMin,
        tempMax,
        textDay: description,
        textNight: description,
        precipMm,
        windScale: beaufortScaleFromKmh(windKmh),
      });
    }
    if (days.length === 0) {
      return { days: [], auth: "none", skipped: false, error: "Open-Meteo 未返回可用日期" };
    }
    return { days, auth: "none", skipped: false };
  } catch (error) {
    return { days: [], auth: "none", skipped: false, error: errorMessage(error) };
  }
}

function asHistoryRecord(value: unknown): WeatherHistoryRecord | null {
  if (typeof value !== "object" || value === null || Array.isArray(value)) return null;
  const record = value as Record<string, unknown>;
  if (!isIsoDate(record.date)) return null;
  const source: WeatherSource = record.source === "open-meteo" ? "open-meteo" : "qweather";
  const tempMin = Number(record.tempMin);
  const tempMax = Number(record.tempMax);
  if (!Number.isFinite(tempMin) || !Number.isFinite(tempMax)) return null;
  const precipMm = numberOr(record.precipMm as number | undefined, 0);
  return {
    date: record.date,
    source: record.source === "open-meteo" ? "open-meteo" : "qweather",
    tempMin,
    tempMax,
    textDay: normalizeWeatherCondition(
      typeof record.textDay === "string" ? record.textDay : "",
      precipMm,
    ),
    textNight: normalizeWeatherCondition(
      typeof record.textNight === "string" ? record.textNight : "",
      precipMm,
    ),
    precipMm,
    windScale: typeof record.windScale === "string" ? record.windScale : "",
    fetchedAt:
      typeof record.fetchedAt === "string" ? record.fetchedAt : new Date(0).toISOString(),
  };
}

/** Reads `weather:history` (object map keyed by date, tolerates legacy arrays). */
export async function readWeatherHistory(
  env: Env,
): Promise<WeatherHistoryRecord[]> {
  let raw: unknown;
  try {
    raw = await env.FLOWER_KV.get(KEY_WEATHER_HISTORY);
  } catch {
    return [];
  }
  if (typeof raw !== "string" || raw.trim() === "") return [];
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return [];
  }
  const candidates: unknown[] = Array.isArray(parsed)
    ? parsed
    : typeof parsed === "object" && parsed !== null
      ? Object.values(parsed as Record<string, unknown>)
      : [];
  const byDate = new Map<string, WeatherHistoryRecord>();
  for (const candidate of candidates) {
    const record = asHistoryRecord(candidate);
    if (!record) continue;
    byDate.set(record.date, record);
  }
  return Array.from(byDate.values())
    .sort((a, b) => a.date.localeCompare(b.date))
    .slice(-WEATHER_HISTORY_DAYS);
}

export async function writeWeatherHistoryRecord(
  env: Env,
  existing: readonly WeatherHistoryRecord[],
  record: WeatherHistoryRecord,
): Promise<WeatherHistoryRecord[]> {
  const byDate = new Map<string, WeatherHistoryRecord>();
  for (const item of existing) byDate.set(item.date, item);
  byDate.set(record.date, record);
  const kept = Array.from(byDate.values())
    .sort((a, b) => a.date.localeCompare(b.date))
    .slice(-WEATHER_HISTORY_DAYS);
  const serialized: Record<string, WeatherHistoryRecord> = {};
  for (const item of kept) serialized[item.date] = item;
  try {
    await env.FLOWER_KV.put(KEY_WEATHER_HISTORY, JSON.stringify(serialized));
  } catch {
    // History archival is best-effort and never breaks generation.
  }
  return kept;
}

function maxWindLevel(windScale: string): number {
  const matches = windScale.match(/\d+/g);
  if (!matches || matches.length === 0) return 0;
  return Math.max(...matches.map((item) => Number(item)).filter(Number.isFinite));
}

function averageTemp(day: WeatherDay): number {
  return (day.tempMin + day.tempMax) / 2;
}

function tempFeel(day: WeatherDay): string {
  const avg = averageTemp(day);
  if (avg <= 0) return "寒冷";
  if (avg < 8) return "偏冷";
  if (avg < 15) return "微凉";
  if (avg < 24) return "舒适";
  if (avg < 30) return "偏热";
  return "炎热";
}

function tempTrend(day: WeatherDay, previous: WeatherDay): string {
  const diff = averageTemp(day) - averageTemp(previous);
  if (diff <= -5) return "明显降温";
  if (diff <= -2) return "降温";
  if (diff >= 5) return "明显升温";
  if (diff >= 2) return "回暖";
  return "";
}

function conditionOf(day: WeatherDay): string {
  const textDay = normalizeWeatherCondition(day.textDay, day.precipMm);
  return textDay || normalizeWeatherCondition(day.textNight, day.precipMm);
}

function hasSignificantPrecip(day: WeatherDay): boolean {
  return day.precipMm >= 1 && /[雨雪雹]/.test(conditionOf(day));
}

function findWeatherDay(
  qweatherDays: readonly WeatherDay[],
  openMeteoDays: readonly WeatherDay[],
  date: string,
): WeatherDay | undefined {
  return (
    qweatherDays.find((day) => day.date === date) ??
    openMeteoDays.find((day) => day.date === date)
  );
}

/**
 * Builds a concise natural-language weather summary:
 * - previous two days from local archive first, Open-Meteo past_days fallback;
 * - today's feel from primary source (QWeather preferred);
 * - tomorrow / next three days trend.
 */
export function buildWeatherSummary(
  date: string,
  qweatherDays: readonly WeatherDay[],
  openMeteoDays: readonly WeatherDay[],
  history: readonly WeatherHistoryRecord[],
): string {
  const historyByDate = new Map<string, WeatherDay>();
  for (const record of history) historyByDate.set(record.date, record);

  const lookupPast = (target: string): WeatherDay | undefined =>
    historyByDate.get(target) ??
    openMeteoDays.find((day) => day.date === target);
  const lookupToday = (target: string): WeatherDay | undefined =>
    findWeatherDay(qweatherDays, openMeteoDays, target) ??
    historyByDate.get(target);
  const lookupFuture = (target: string): WeatherDay | undefined =>
    findWeatherDay(qweatherDays, openMeteoDays, target);

  const sections: string[] = [];

  const dayBeforeYesterday = lookupPast(shiftDate(date, -2));
  const yesterday = lookupPast(shiftDate(date, -1));
  const reviewParts: string[] = [];
  if (dayBeforeYesterday) {
    reviewParts.push(`前天${conditionOf(dayBeforeYesterday)}${tempFeel(dayBeforeYesterday)}`);
  }
  if (yesterday) {
    const trend = dayBeforeYesterday
      ? tempTrend(yesterday, dayBeforeYesterday)
      : "";
    reviewParts.push(
      `昨天${conditionOf(yesterday)}${trend || tempFeel(yesterday)}`,
    );
  }
  if (reviewParts.length > 0) {
    sections.push(`近两日回顾：${reviewParts.join("、")}`);
  }

  const today = lookupToday(date);
  if (today) {
    const wind = maxWindLevel(today.windScale);
    const windPhrase = wind >= 5 ? "风力较大" : wind >= 3 ? "有微风" : "";
    const pieces = [`今日：${conditionOf(today)}`, `气温${tempFeel(today)}`];
    if (windPhrase) pieces.push(windPhrase);
    sections.push(pieces.join("，"));
  }

  const tomorrow = lookupFuture(shiftDate(date, 1));
  const dayAfter = lookupFuture(shiftDate(date, 2));
  const thirdDay = lookupFuture(shiftDate(date, 3));
  const trendParts: string[] = [];
  let advice = "";
  let previousForTrend: WeatherDay | undefined = today;
  const upcoming: Array<[string, WeatherDay | undefined]> = [
    ["明天", tomorrow],
    ["后天", dayAfter],
    ["大后天", thirdDay],
  ];
  for (const [label, day] of upcoming) {
    if (!day) continue;
    const prev = previousForTrend;
    previousForTrend = day;
    if (!prev) continue;
    const changes: string[] = [];
    const trend = tempTrend(day, prev);
    if (trend) changes.push(trend);
    const condition = conditionOf(day);
    const prevCondition = conditionOf(prev);
    if (condition !== prevCondition) {
      if (hasSignificantPrecip(day)) changes.push(`可能转${condition}`);
      else changes.push(`转${condition}`);
    } else if (hasSignificantPrecip(day) && /[雨雪雹]/.test(condition)) {
      changes.push(condition);
    }
    if (changes.length === 0) continue;
    // Emphasize tomorrow; later days only when there is a real change.
    trendParts.push(`${label}${changes.join("、")}`);
    if (trend === "明显降温" || trend === "降温") advice = "适合提醒添衣";
    if (hasSignificantPrecip(day)) {
      advice = "适合提醒添衣或带伞";
    } else if (trend === "明显升温" || trend === "回暖") {
      advice = advice || "注意适时增减衣物";
    }
  }
  if (trendParts.length > 0) {
    sections.push(
      `趋势提醒：${trendParts.join("；")}${advice ? `，${advice}` : ""}`,
    );
  } else if (tomorrow) {
    sections.push("趋势提醒：未来几天天气变化不大");
  }

  if (sections.length === 0) return "";
  return `${sections.join("；")}。`;
}

/**
 * Fetches both weather sources independently, archives today's snapshot and
 * builds prompt context. Never throws: any source failure is soft-isolated.
 */
export async function fetchWeatherContext(
  env: Env,
  options: WeatherContextOptions = {},
): Promise<WeatherContext> {
  const fetcher = options.fetcher ?? fetch;
  const nowMs = options.nowMs ?? Date.now();
  const timeoutMs = Math.max(10, options.timeoutMs ?? WEATHER_FETCH_TIMEOUT_MS);
  const date = beijingDate(nowMs);
  const fetchedAt = new Date(nowMs).toISOString();

  const [qweatherResult, openMeteoResult] = await Promise.all([
    fetchQWeather(env, fetcher, nowMs, timeoutMs),
    fetchOpenMeteo(env, fetcher, timeoutMs),
  ]);

  const qweatherOk = qweatherResult.days.length > 0;
  const openMeteoOk = openMeteoResult.days.length > 0;
  const sources: WeatherContext["sources"] = {
    qweather: {
      ok: qweatherOk,
      skipped: qweatherResult.skipped,
      auth: qweatherResult.auth,
      ...(qweatherResult.error ? { error: qweatherResult.error } : {}),
    },
    openMeteo: {
      ok: openMeteoOk,
      skipped: openMeteoResult.skipped,
      auth: "none",
      ...(openMeteoResult.error ? { error: openMeteoResult.error } : {}),
    },
  };

  let history = await readWeatherHistory(env);
  const todayQWeather = qweatherResult.days.find((day) => day.date === date);
  const todayOpenMeteo = openMeteoResult.days.find((day) => day.date === date);
  const todayPrimary = todayQWeather ?? todayOpenMeteo;
  let archiveDate: string | null = null;
  if (todayPrimary) {
    history = await writeWeatherHistoryRecord(env, history, {
      ...todayPrimary,
      fetchedAt,
    });
    archiveDate = date;
  }

  const summary = buildWeatherSummary(
    date,
    qweatherResult.days,
    openMeteoResult.days,
    history,
  );
  const promptText = summary
    ? `天气参考（仅供语境氛围参考，不对外公开）：\n${summary}\n${WEATHER_PROMPT_GUIDANCE}`
    : "";
  const historyDates = history.map((record) => record.date);
  return {
    date,
    ok: qweatherOk || openMeteoOk || history.length > 0,
    summary,
    promptText,
    qweatherOk,
    openMeteoOk,
    qweatherAuth: qweatherResult.auth,
    ...(qweatherResult.error && !qweatherOk
      ? { qweatherError: qweatherResult.error }
      : {}),
    ...(openMeteoResult.error && !openMeteoOk
      ? { openMeteoError: openMeteoResult.error }
      : {}),
    sources,
    archiveDate,
    historyLatestDate: historyDates.length > 0
      ? historyDates[historyDates.length - 1]
      : null,
    historyDates,
    fetchedAt,
  };
}

/** Context used when weather fetching is skipped (e.g. missing LLM key). */
export function emptyWeatherContext(nowMs: number = Date.now()): WeatherContext {
  const fetchedAt = new Date(nowMs).toISOString();
  return {
    date: beijingDate(nowMs),
    ok: false,
    summary: "",
    promptText: "",
    qweatherOk: false,
    openMeteoOk: false,
    qweatherAuth: "none",
    sources: {
      qweather: { ok: false, skipped: true, auth: "none" },
      openMeteo: { ok: false, skipped: true, auth: "none" },
    },
    archiveDate: null,
    historyLatestDate: null,
    historyDates: [],
    fetchedAt,
  };
}

/** Compact admin/preview shape; reused by `/admin/api/context`. */
export function weatherAdminView(context: WeatherContext): Record<string, unknown> {
  return {
    ok: context.ok,
    date: context.date,
    summary: context.summary,
    promptText: context.promptText,
    qweatherOk: context.qweatherOk,
    openMeteoOk: context.openMeteoOk,
    qweatherAuth: context.qweatherAuth,
    qweatherError: context.qweatherError ?? null,
    openMeteoError: context.openMeteoError ?? null,
    sources: context.sources,
    archiveDate: context.archiveDate,
    historyLatestDate: context.historyLatestDate,
    historyDates: context.historyDates,
    fetchedAt: context.fetchedAt,
  };
}
