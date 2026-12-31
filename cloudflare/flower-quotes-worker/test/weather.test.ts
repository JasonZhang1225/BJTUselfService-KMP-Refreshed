import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

import worker from "../src/index.ts";
import {
  KEY_WEATHER_HISTORY,
  beaufortScaleFromKmh,
  buildWeatherSummary,
  createQWeatherJwt,
  describeWmoCode,
  fetchWeatherContext,
  normalizeWeatherCondition,
} from "../src/weather.ts";
import { buildFlowerQuotes } from "../src/quotes.ts";
import {
  authHeaders,
  isWeatherRequest,
  jsonRequest,
  llmResponse,
  makeBuckets,
  makeEnv,
  readJson,
  request,
  weatherDownResponse,
  type TestEnv,
} from "./helpers.ts";

// 2026-12-14 12:00 Asia/Shanghai
const NOW_MS = Date.UTC(2026, 11, 14, 4, 0, 0);

function toBase64(bytes: Uint8Array): string {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary);
}

function fromBase64Url(value: string): Uint8Array {
  const normalized = value.replace(/-/g, "+").replace(/_/g, "/");
  const padded = normalized + "=".repeat((4 - (normalized.length % 4)) % 4);
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

function pemFromPkcs8(der: ArrayBuffer): string {
  const base64 = toBase64(new Uint8Array(der));
  const lines = base64.match(/.{1,64}/g) ?? [];
  return `-----BEGIN PRIVATE KEY-----\n${lines.join("\n")}\n-----END PRIVATE KEY-----`;
}

async function makeEd25519Pem(): Promise<{ pem: string; publicKey: CryptoKey }> {
  const pair = (await crypto.subtle.generateKey(
    { name: "Ed25519" },
    true,
    ["sign", "verify"],
  )) as CryptoKeyPair;
  const pkcs8 = await crypto.subtle.exportKey("pkcs8", pair.privateKey);
  return { pem: pemFromPkcs8(pkcs8), publicKey: pair.publicKey };
}

function qweatherJson(days: Array<Record<string, string>>) {
  return {
    code: "200",
    updateTime: "2026-12-14T10:00+08:00",
    daily: days.map((day) => ({
      fxDate: day.fxDate,
      textDay: day.textDay ?? "多云",
      textNight: day.textNight ?? "晴",
      tempMin: day.tempMin ?? "-2",
      tempMax: day.tempMax ?? "5",
      precip: day.precip ?? "0.0",
      windScaleDay: day.windScaleDay ?? "1-3",
    })),
  };
}

const QWEATHER_DAYS = [
  { fxDate: "2026-12-14", textDay: "晴", textNight: "晴", tempMin: "-3", tempMax: "4", precip: "0.0", windScaleDay: "1-3" },
  { fxDate: "2026-12-15", textDay: "小雪", textNight: "小雪", tempMin: "-9", tempMax: "-2", precip: "3.2", windScaleDay: "3-4" },
  { fxDate: "2026-12-16", textDay: "多云", textNight: "晴", tempMin: "-8", tempMax: "0", precip: "0.0", windScaleDay: "1-2" },
  { fxDate: "2026-12-17", textDay: "晴", textNight: "晴", tempMin: "-6", tempMax: "2", precip: "0.0", windScaleDay: "1-2" },
  { fxDate: "2026-12-18", textDay: "晴", textNight: "晴", tempMin: "-5", tempMax: "3", precip: "0.0", windScaleDay: "1-2" },
  { fxDate: "2026-12-19", textDay: "多云", textNight: "多云", tempMin: "-4", tempMax: "4", precip: "0.0", windScaleDay: "1-2" },
  { fxDate: "2026-12-20", textDay: "晴", textNight: "晴", tempMin: "-3", tempMax: "5", precip: "0.0", windScaleDay: "1-2" },
];

function openMeteoJson(overrides: Partial<Record<string, unknown>> = {}) {
  return {
    latitude: 39.9517,
    longitude: 116.3426,
    timezone: "Asia/Shanghai",
    daily: {
      time: [
        "2026-12-11",
        "2026-12-12",
        "2026-12-13",
        "2026-12-14",
        "2026-12-15",
        "2026-12-16",
        "2026-12-17",
      ],
      weather_code: [0, 1, 2, 3, 71, 3, 0],
      temperature_2m_max: [0, 2, 5, 3, -3, -1, 2],
      temperature_2m_min: [-8, -7, -4, -4, -10, -9, -6],
      precipitation_sum: [0, 0, 0.2, 0.0, 4.5, 0, 0],
      wind_speed_10m_max: [8, 10, 14, 9, 24, 10, 6],
      ...overrides,
    },
  };
}

function jsonResponse(value: unknown, status = 200): Response {
  return new Response(JSON.stringify(value), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function weatherEnv(overrides: Partial<TestEnv> = {}): TestEnv {
  return makeEnv({
    QWEATHER_API_HOST: "abc123.qweatherapi.com",
    QWEATHER_API_KEY: "qw-test-api-key",
    QWEATHER_LOCATION: "101010200",
    ...overrides,
  });
}

test("weather source never hardcodes the retired QWeather host", () => {
  const source = readFileSync(new URL("../src/weather.ts", import.meta.url), "utf8");
  assert.equal(source.includes("devapi.qweather.com"), false);
  assert.equal(normalizeWeatherCondition("小雨", 0.8), "多云");
  assert.equal(normalizeWeatherCondition("小雪", 1.2), "小雪");
  assert.equal(describeWmoCode(0), "晴");
  assert.match(beaufortScaleFromKmh(24.5), /级/);
});

test("QWeather JWT mode signs an Ed25519 token and takes priority over API key", async () => {
  const { pem, publicKey } = await makeEd25519Pem();
  const env = makeEnv({
    QWEATHER_API_HOST: "abc123.qweatherapi.com",
    QWEATHER_LOCATION: "101010200",
    QWEATHER_PRIVATE_KEY: pem,
    QWEATHER_KEY_ID: "KEYID123",
    QWEATHER_PROJECT_ID: "PROJ456",
    QWEATHER_API_KEY: "should-not-be-used",
  });
  let seenUrl = "";
  const seenHeaders: Record<string, string> = {};
  const fetcher: typeof fetch = async (input, init) => {
    const url = String(input);
    if (url.includes("/v7/weather/7d")) {
      seenUrl = url;
      const headers = new Headers(init?.headers);
      headers.forEach((value, key) => {
        seenHeaders[key] = value;
      });
      return jsonResponse(qweatherJson(QWEATHER_DAYS));
    }
    if (url.includes("open-meteo.com")) {
      return jsonResponse(openMeteoJson());
    }
    return weatherDownResponse();
  };
  const context = await fetchWeatherContext(env, {
    fetcher,
    nowMs: NOW_MS,
    timeoutMs: 1_000,
  });
  assert.equal(context.qweatherOk, true);
  assert.equal(context.qweatherAuth, "jwt");
  assert.equal(seenUrl.includes("https://abc123.qweatherapi.com/v7/weather/7d"), true);
  assert.equal(seenUrl.includes("location=101010200"), true);
  assert.equal(seenUrl.includes("lang=zh"), true);
  const authorization = seenHeaders["authorization"];
  assert.ok(authorization?.startsWith("Bearer "));
  assert.equal(seenHeaders["x-qw-api-key"], undefined);
  const jwt = authorization!.slice("Bearer ".length);
  const [headerPart, payloadPart, signaturePart] = jwt.split(".");
  assert.ok(headerPart && payloadPart && signaturePart);
  const header = JSON.parse(new TextDecoder().decode(fromBase64Url(headerPart)));
  const payload = JSON.parse(new TextDecoder().decode(fromBase64Url(payloadPart)));
  assert.equal(header.alg, "EdDSA");
  assert.equal(header.kid, "KEYID123");
  assert.equal(payload.sub, "PROJ456");
  assert.equal(payload.exp - payload.iat, 930);
  const verified = await crypto.subtle.verify(
    { name: "Ed25519" },
    publicKey,
    fromBase64Url(signaturePart),
    new TextEncoder().encode(`${headerPart}.${payloadPart}`),
  );
  assert.equal(verified, true);
});

test("createQWeatherJwt works when called directly", async () => {
  const { pem } = await makeEd25519Pem();
  const jwt = await createQWeatherJwt(pem, "kid", "proj", 1_766_000_000_000);
  assert.equal(jwt.split(".").length, 3);
});

test("QWeather API key mode sends X-QW-Api-Key and is skipped when unconfigured", async () => {
  const env = weatherEnv();
  const seen: Array<{ url: string; headers: Record<string, string> }> = [];
  const fetcher: typeof fetch = async (input, init) => {
    const url = String(input);
    const headers = new Headers(init?.headers);
    const map: Record<string, string> = {};
    headers.forEach((value, key) => {
      map[key] = value;
    });
    seen.push({ url, headers: map });
    if (url.includes("/v7/weather/7d")) return jsonResponse(qweatherJson(QWEATHER_DAYS));
    return jsonResponse(openMeteoJson());
  };
  const keyed = await fetchWeatherContext(env, { fetcher, nowMs: NOW_MS, timeoutMs: 1_000 });
  assert.equal(keyed.qweatherOk, true);
  assert.equal(keyed.qweatherAuth, "api-key");
  const qweatherCall = seen.find((call) => call.url.includes("/v7/weather/7d"))!;
  assert.equal(qweatherCall.headers["x-qw-api-key"], "qw-test-api-key");
  assert.equal(qweatherCall.headers["authorization"], undefined);

  const openMeteoCalls: string[] = [];
  const noAuthEnv = makeEnv();
  const onlyOpenMeteo = await fetchWeatherContext(noAuthEnv, {
    fetcher: async (input) => {
      const url = String(input);
      openMeteoCalls.push(url);
      if (url.includes("open-meteo.com")) return jsonResponse(openMeteoJson());
      throw new Error("QWeather must be skipped without auth");
    },
    nowMs: NOW_MS,
    timeoutMs: 1_000,
  });
  assert.equal(openMeteoCalls.length, 1);
  assert.equal(openMeteoCalls[0].startsWith("https://api.open-meteo.com/v1/forecast?"), true);
  assert.match(openMeteoCalls[0], /latitude=39\.9517/);
  assert.match(openMeteoCalls[0], /longitude=116\.3426/);
  assert.match(openMeteoCalls[0], /models=ecmwf_ifs/);
  assert.match(openMeteoCalls[0], /past_days=3/);
  assert.match(openMeteoCalls[0], /forecast_days=4/);
  assert.match(openMeteoCalls[0], /timezone=Asia%2FShanghai/);
  assert.equal(onlyOpenMeteo.qweatherOk, false);
  assert.equal(onlyOpenMeteo.openMeteoOk, true);
  assert.equal(onlyOpenMeteo.summary.length > 0, true);
});

test("dual-source summary combines history fallback, temperature ranges, diurnal spread, alerts and trend", async () => {
  const env = weatherEnv();
  const fetcher: typeof fetch = async (input) => {
    const url = String(input);
    if (url.includes("/v7/weather/7d")) return jsonResponse(qweatherJson(QWEATHER_DAYS));
    if (url.includes("/weatheralert/v1/current")) {
      return jsonResponse({
        metadata: { zeroResult: false },
        alerts: [
          {
            headline: "海淀区气象台发布大风蓝色预警",
            eventType: { name: "大风", code: "11B06" },
            color: { code: "blue" },
            description: "预计明天白天有偏北风4级左右，阵风7级。",
          },
        ],
      });
    }
    if (url.includes("open-meteo.com")) return jsonResponse(openMeteoJson());
    return weatherDownResponse();
  };
  const context = await fetchWeatherContext(env, { fetcher, nowMs: NOW_MS, timeoutMs: 1_000 });
  assert.equal(context.qweatherOk, true);
  assert.equal(context.openMeteoOk, true);
  assert.equal(context.warningOk, true);
  assert.equal(context.alerts.length, 1);
  assert.equal(context.historyLatestDate, "2026-12-14");
  assert.equal(context.archiveDate, "2026-12-14");
  assert.match(context.summary, /气象预警：\[蓝色\] 海淀区气象台发布大风蓝色预警/);
  assert.match(context.summary, /近两日回顾/);
  assert.match(context.summary, /前天晴间多云 -7~2℃/);
  assert.match(context.summary, /今日：晴/);
  assert.match(context.summary, /-3~4℃/);
  assert.match(context.summary, /昼夜温差 7℃/);
  assert.match(context.summary, /明天小雪 -9~-2℃/);
  assert.match(context.summary, /明显降温/);
  assert.match(context.summary, /添衣或带伞/);
  assert.match(context.promptText, /不要像天气预报那样生硬报数/);
  assert.match(context.promptText, /也不要每句都强行提天气/);
  assert.match(context.promptText, /温度区间、昼夜温差、升降温、明显雨雪和气象预警/);

  const rawHistory = JSON.parse(env.FLOWER_KV.raw(KEY_WEATHER_HISTORY) ?? "{}");
  assert.equal(typeof rawHistory, "object");
  const today = rawHistory["2026-12-14"];
  assert.equal(today.source, "qweather");
  assert.equal(today.tempMin, -3);
  assert.equal(today.tempMax, 4);
  assert.equal(today.textDay, "晴");
  assert.equal(today.fetchedAt, new Date(NOW_MS).toISOString());
  assert.ok(today.windScale);
  assert.ok(Number.isFinite(today.precipMm));
});

test("QWeather v7 warning/now fallback works and warning failure never blocks forecast", async () => {
  const env = weatherEnv();
  const v7Context = await fetchWeatherContext(env, {
    fetcher: async (input) => {
      const url = String(input);
      if (url.includes("/v7/weather/7d")) return jsonResponse(qweatherJson(QWEATHER_DAYS));
      if (url.includes("/weatheralert/v1/current")) return jsonResponse({}, 404);
      if (url.includes("/v7/warning/now")) {
        return jsonResponse({
          code: "200",
          warning: [
            {
              title: "北京市发布寒潮蓝色预警",
              typeName: "寒潮",
              level: "蓝色",
              text: "48小时最低气温将下降8℃以上。",
            },
          ],
        });
      }
      return jsonResponse(openMeteoJson());
    },
    nowMs: NOW_MS,
    timeoutMs: 1_000,
  });
  assert.equal(v7Context.warningOk, true);
  assert.equal(v7Context.alerts[0]?.title, "北京市发布寒潮蓝色预警");
  assert.match(v7Context.summary, /\[蓝色\] 北京市发布寒潮蓝色预警/);

  const noPermContext = await fetchWeatherContext(env, {
    fetcher: async (input) => {
      const url = String(input);
      if (url.includes("/v7/weather/7d")) return jsonResponse(qweatherJson(QWEATHER_DAYS));
      if (url.includes("/weatheralert/v1/current") || url.includes("/v7/warning/now")) {
        return jsonResponse({ error: "forbidden" }, 403);
      }
      return jsonResponse(openMeteoJson());
    },
    nowMs: NOW_MS,
    timeoutMs: 1_000,
  });
  assert.equal(noPermContext.qweatherOk, true);
  assert.equal(noPermContext.warningOk, false);
  assert.match(noPermContext.warningError ?? "", /403/);
  assert.match(noPermContext.summary, /今日：晴/);
});

test("single-source failures soft-degrade and both failing never throws", async () => {
  const env = weatherEnv();
  const qweatherDown: typeof fetch = async (input) => {
    const url = String(input);
    if (url.includes("/v7/weather/7d")) return jsonResponse({ code: "500" }, 500);
    if (url.includes("open-meteo.com")) return jsonResponse(openMeteoJson());
    return weatherDownResponse();
  };
  const openOnly = await fetchWeatherContext(env, { fetcher: qweatherDown, nowMs: NOW_MS, timeoutMs: 1_000 });
  assert.equal(openOnly.ok, true);
  assert.equal(openOnly.qweatherOk, false);
  assert.equal(openOnly.openMeteoOk, true);
  assert.ok(openOnly.summary.length > 0);
  const history = JSON.parse(env.FLOWER_KV.raw(KEY_WEATHER_HISTORY) ?? "{}");
  assert.equal(history["2026-12-14"].source, "open-meteo");

  const slowQWeather: typeof fetch = (input, init) => {
    const url = String(input);
    if (url.includes("/v7/weather/7d")) {
      return new Promise<Response>((_resolve, reject) => {
        init?.signal?.addEventListener("abort", () => {
          reject(new DOMException("Aborted", "AbortError"));
        });
      });
    }
    if (url.includes("open-meteo.com")) return Promise.resolve(jsonResponse(openMeteoJson()));
    return Promise.resolve(weatherDownResponse());
  };
  const started = Date.now();
  const timeoutContext = await fetchWeatherContext(env, {
    fetcher: slowQWeather,
    nowMs: NOW_MS,
    timeoutMs: 25,
  });
  assert.ok(Date.now() - started < 1_000, "each source must time out independently");
  assert.equal(timeoutContext.qweatherOk, false);
  assert.equal(timeoutContext.openMeteoOk, true);
  assert.match(timeoutContext.qweatherError ?? "", /timeout/i);

  const bothDownEnv = makeEnv();
  const bothDown = await fetchWeatherContext(bothDownEnv, {
    fetcher: async (input) => {
      if (isWeatherRequest(input)) return weatherDownResponse();
      return weatherDownResponse();
    },
    nowMs: NOW_MS,
    timeoutMs: 200,
  });
  assert.equal(bothDown.ok, false);
  assert.equal(bothDown.summary, "");
  assert.equal(bothDown.promptText, "");
  assert.equal(bothDownEnv.FLOWER_KV.raw(KEY_WEATHER_HISTORY), undefined);
});

test("precipitation below 1mm is never classified as rain or snow", async () => {
  const env = weatherEnv();
  const lightDays = [
    { fxDate: "2026-12-14", textDay: "小雨", textNight: "小雪", tempMin: "1", tempMax: "6", precip: "0.2", windScaleDay: "1-2" },
    { fxDate: "2026-12-15", textDay: "小雪", textNight: "小雪", tempMin: "1", tempMax: "5", precip: "0.8", windScaleDay: "1-2" },
    { fxDate: "2026-12-16", textDay: "中雨", textNight: "中雨", tempMin: "0", tempMax: "4", precip: "6.0", windScaleDay: "1-2" },
  ];
  const open = openMeteoJson({
    weather_code: [61, 71, 63, 61, 73, 63, 61],
    precipitation_sum: [0.1, 0.2, 0.4, 0.3, 0.5, 8.0, 0.0],
  });
  const context = await fetchWeatherContext(env, {
    fetcher: async (input) => {
      const url = String(input);
      if (url.includes("/v7/weather/7d")) return jsonResponse(qweatherJson(lightDays));
      return jsonResponse(open);
    },
    nowMs: NOW_MS,
    timeoutMs: 1_000,
  });
  const history = JSON.parse(env.FLOWER_KV.raw(KEY_WEATHER_HISTORY) ?? "{}");
  assert.equal(history["2026-12-14"].textDay, "多云");
  assert.equal(history["2026-12-14"].textNight, "多云");
  const beforeTrend = context.summary.split("未来几日")[0];
  assert.equal(/[雨雪]/.test(beforeTrend), false, `summary should not call <1mm rain/snow: ${context.summary}`);
  assert.equal(context.summary.includes("小雨"), false);
  assert.equal(context.summary.includes("小雪"), false);
  // 2026-12-16 has 6mm precipitation so rain is legitimate there.
  assert.match(context.summary, /中雨/);
});

test("history keeps latest 14 days and past two days prefer local archive over Open-Meteo", async () => {
  const env = weatherEnv();
  const history: Record<string, unknown> = {};
  for (let offset = 16; offset >= 1; offset -= 1) {
    const date = new Date(Date.UTC(2026, 11, 14 - offset)).toISOString().slice(0, 10);
    history[date] = {
      date,
      source: "qweather",
      tempMin: -2,
      tempMax: 4,
      textDay: "晴",
      textNight: "晴",
      precipMm: 0,
      windScale: "1-3",
      fetchedAt: "2026-12-01T00:00:00.000Z",
    };
  }
  env.FLOWER_KV.seed(KEY_WEATHER_HISTORY, JSON.stringify(history));
  const open = openMeteoJson({
    weather_code: [65, 65, 65, 3, 71, 3, 0],
    precipitation_sum: [30, 30, 30, 0, 4, 0, 0],
  });
  const context = await fetchWeatherContext(env, {
    fetcher: async (input) => {
      const url = String(input);
      if (url.includes("/v7/weather/7d")) return jsonResponse(qweatherJson(QWEATHER_DAYS));
      return jsonResponse(open);
    },
    nowMs: NOW_MS,
    timeoutMs: 1_000,
  });
  // Archived 12-12/12-13 were sunny; Open-Meteo claims heavy rain -> archive wins.
  assert.match(context.summary, /近两日回顾：前天晴/);
  assert.match(context.summary, /昨天晴/);
  assert.equal(/大雨|中雨/.test(context.summary.split("今日")[0]), false);
  const stored = JSON.parse(env.FLOWER_KV.raw(KEY_WEATHER_HISTORY) ?? "{}");
  const dates = Object.keys(stored).sort();
  assert.equal(dates.length, 14);
  assert.equal(dates[0], "2026-12-01");
  assert.equal(dates[dates.length - 1], "2026-12-14");
  assert.equal(stored["2026-12-14"].source, "qweather");
});

test("buildWeatherSummary works standalone with history and no live sources", () => {
  const summary = buildWeatherSummary(
    "2026-12-14",
    [],
    [],
    [
      {
        date: "2026-12-12",
        source: "qweather",
        tempMin: -2,
        tempMax: 6,
        textDay: "晴",
        textNight: "晴",
        precipMm: 0,
        windScale: "1-3",
        fetchedAt: "2026-12-12T00:00:00.000Z",
      },
      {
        date: "2026-12-13",
        source: "qweather",
        tempMin: -1,
        tempMax: 5,
        textDay: "多云",
        textNight: "多云",
        precipMm: 0,
        windScale: "1-3",
        fetchedAt: "2026-12-13T00:00:00.000Z",
      },
    ],
  );
  assert.match(summary, /前天晴 -2~6℃（偏冷）/);
  assert.match(summary, /昨天多云 -1~5℃/);
});

test("admin context exposes dual-source status and history date; public v2 stays weather-free", async (t) => {
  t.mock.timers.enable({ apis: ["Date"], now: NOW_MS });
  const env = weatherEnv();
  const originalFetch = globalThis.fetch;
  const summaryMarker = "近两日回顾：";
  globalThis.fetch = async (input, init) => {
    const url = String(input);
    if (url.includes("/v7/weather/7d")) return jsonResponse(qweatherJson(QWEATHER_DAYS));
    if (url.includes("open-meteo.com")) return jsonResponse(openMeteoJson());
    if (isWeatherRequest(input)) return weatherDownResponse();
    return llmResponse(makeBuckets(5));
  };
  try {
    const contextResponse = await worker.fetch(
      request("/admin/api/context", { headers: authHeaders(env) }),
      env,
      { waitUntil() {}, passThroughOnException() {} },
    );
    assert.equal(contextResponse.status, 200);
    const contextBody = await readJson<{
      promptText: string;
      weather: {
        qweatherOk: boolean;
        openMeteoOk: boolean;
        historyLatestDate: string | null;
        summary: string;
      };
    }>(contextResponse);
    assert.equal(contextBody.weather.qweatherOk, true);
    assert.equal(contextBody.weather.openMeteoOk, true);
    assert.equal(contextBody.weather.historyLatestDate, "2026-12-14");
    assert.match(contextBody.weather.summary, new RegExp(summaryMarker));
    assert.match(contextBody.promptText, /天气参考/);
    assert.match(contextBody.promptText, /不要像天气预报那样生硬报数/);

    let sentPrompt = "";
    const generate = await worker.fetch(
      jsonRequest(
        "/admin/api/generate",
        "POST",
        { publish: true, date: "2026-12-14", perBucket: 5, scope: "all" },
        authHeaders(env),
      ),
      env,
      { waitUntil() {}, passThroughOnException() {} },
    );
    // The LLM mock above doesn't capture the body, so verify via a dedicated call below.
    assert.equal(generate.status, 200);
    // Capture the actual LLM prompt with a dedicated fetch mock.
    globalThis.fetch = async (input, init) => {
      const url = String(input);
      if (url.includes("/v7/weather/7d")) return jsonResponse(qweatherJson(QWEATHER_DAYS));
      if (url.includes("open-meteo.com")) return jsonResponse(openMeteoJson());
      if (url.startsWith("https://llm.example")) {
        const body = JSON.parse(String(init?.body));
        sentPrompt = body.messages.map((message: { content: string }) => message.content).join("\n");
        return llmResponse(makeBuckets(5));
      }
      return weatherDownResponse();
    };
    const generate2 = await worker.fetch(
      jsonRequest(
        "/admin/api/generate",
        "POST",
        { publish: true, date: "2026-12-14", perBucket: 5, scope: "all" },
        authHeaders(env),
      ),
      env,
      { waitUntil() {}, passThroughOnException() {} },
    );
    assert.equal(generate2.status, 200);
    assert.match(sentPrompt, /天气参考/);
    assert.match(sentPrompt, /近两日回顾/);
    assert.match(sentPrompt, /不要像天气预报那样生硬报数/);

    const publicRes = await worker.fetch(request("/v1/flower-quotes.json"), env, {
      waitUntil() {},
      passThroughOnException() {},
    });
    assert.equal(publicRes.status, 200);
    const publicBody = await readJson<Record<string, unknown>>(publicRes);
    const serialized = JSON.stringify(publicBody);
    for (const forbidden of [
      "weather",
      "tempMin",
      "tempMax",
      "precip",
      "windScale",
      "近两日回顾",
      "天气参考",
      "具体温度",
    ]) {
      assert.equal(serialized.includes(forbidden), false, `public payload leaked ${forbidden}`);
    }
    assert.equal("weather" in publicBody, false);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("v2 outputs all ten buckets while v1 keeps strictly seven", async () => {
  const env = makeEnv();
  const payload = buildFlowerQuotes(makeBuckets(2), "2026-12-14", 1_766_000_000_000);
  await env.FLOWER_KV.put("quotes:latest", JSON.stringify(payload));
  const v2Res = await worker.fetch(request("/v1/flower-quotes.json"), env, {
    waitUntil() {},
    passThroughOnException() {},
  });
  const v2 = await readJson<{ buckets: Record<string, string[]> }>(v2Res);
  assert.equal(Object.keys(v2.buckets).length, 10);
  assert.ok(v2.buckets.IN_CLASS.length > 0);
  assert.ok(v2.buckets.UPCOMING_SOON.length > 0);
  assert.ok(v2.buckets.UPCOMING_LATER.length > 0);

  const v1Res = await worker.fetch(request("/api/v1/quotes/latest"), env, {
    waitUntil() {},
    passThroughOnException() {},
  });
  const v1 = await readJson<{ version: number; buckets: Record<string, string[]> }>(v1Res);
  assert.equal(v1.version, 1);
  assert.deepEqual(Object.keys(v1.buckets), [
    "URGENT_DDL",
    "LATE_NIGHT",
    "FRIDAY_FINISHED",
    "FINISHED_HEAVY_DAY",
    "FINISHED_TODAY",
    "FREE_WEEKDAY",
    "FREE_WEEKEND",
  ]);
});
