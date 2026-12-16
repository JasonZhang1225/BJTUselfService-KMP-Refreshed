import test from "node:test";
import assert from "node:assert/strict";

import worker from "../src/index.ts";
import { DEFAULT_PER_BUCKET, readConfig, minQuotesPerBucket } from "../src/config.ts";
import { generateQuoteBuckets } from "../src/llm.ts";
import { getDefaultPromptConfig } from "../src/prompt.ts";
import { buildFlowerQuotes } from "../src/quotes.ts";
import { KEY_PROMPT } from "../src/store.ts";
import {
  authHeaders,
  isWeatherRequest,
  jsonRequest,
  llmResponse,
  makeBuckets,
  makeCtx,
  makeEnv,
  readJson,
  request,
  weatherDownResponse,
  type TestEnv,
} from "./helpers.ts";

const shortBucket: Record<string, string> = {
  URGENT_DDL: "急",
  LATE_NIGHT: "夜",
  FRIDAY_FINISHED: "五",
  FINISHED_HEAVY_DAY: "满",
  FINISHED_TODAY: "课",
  FREE_WEEKDAY: "闲",
  FREE_WEEKEND: "末",
  IN_CLASS: "中",
  UPCOMING_SOON: "近",
  UPCOMING_LATER: "远",
};

function requestInitFor(env: TestEnv): RequestInit {
  return { headers: authHeaders(env) };
}

function downWeatherFetch(): typeof fetch {
  return async (input) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    return llmResponse(makeBuckets(5));
  };
}

test("quotesPerBucket defaults to 20 and uses the dynamic validation floor", () => {
  assert.equal(DEFAULT_PER_BUCKET, 20);
  const defaults = readConfig(
    makeEnv({
      QUOTES_PER_BUCKET: undefined,
      LLM_MAX_TOKENS: undefined,
      LLM_TIMEOUT_MS: undefined,
    }),
  );
  assert.equal(defaults.perBucket, 20);
  assert.equal(defaults.maxTokens >= 8_192, true);
  assert.equal(defaults.timeoutMs, 600_000);
  assert.equal(readConfig(makeEnv({ QUOTES_PER_BUCKET: undefined })).perBucket, 20);
  assert.equal(minQuotesPerBucket(8), 5);
  assert.equal(minQuotesPerBucket(12), 8);
  assert.equal(minQuotesPerBucket(20), 12);
  assert.equal(minQuotesPerBucket(30), 12);
});

test("quotesPerBucket persists in config:prompt with 8–30 bounds and drives default generation", async () => {
  const env = makeEnv({ QUOTES_PER_BUCKET: undefined });
  const initial = await worker.fetch(
    request("/admin/api/prompt", requestInitFor(env)),
    env,
    makeCtx(),
  );
  assert.equal(initial.status, 200);
  const initialBody = await readJson<{ prompt: { quotesPerBucket: number } }>(initial);
  assert.equal(initialBody.prompt.quotesPerBucket, 20);

  const invalidLow = await worker.fetch(
    jsonRequest("/admin/api/prompt", "PUT", { quotesPerBucket: 7 }, authHeaders(env)),
    env,
    makeCtx(),
  );
  assert.equal(invalidLow.status, 400);
  const invalidHigh = await worker.fetch(
    jsonRequest("/admin/api/prompt", "PUT", { quotesPerBucket: 31 }, authHeaders(env)),
    env,
    makeCtx(),
  );
  assert.equal(invalidHigh.status, 400);

  const saved = await worker.fetch(
    jsonRequest("/admin/api/prompt", "PUT", { quotesPerBucket: 24 }, authHeaders(env)),
    env,
    makeCtx(),
  );
  assert.equal(saved.status, 200);
  const savedBody = await readJson<{ prompt: { quotesPerBucket: number } }>(saved);
  assert.equal(savedBody.prompt.quotesPerBucket, 24);
  const stored = JSON.parse(env.FLOWER_KV.raw(KEY_PROMPT) ?? "{}");
  assert.equal(stored.quotesPerBucket, 24);

  let promptBody = "";
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (input, init) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    const body = JSON.parse(String(init?.body));
    promptBody = body.messages.map((message: { content: string }) => message.content).join("\n");
    return llmResponse(makeBuckets(24, "默认"));
  };
  try {
    const generated = await worker.fetch(
      jsonRequest(
        "/admin/api/generate",
        "POST",
        { publish: true, date: "2026-12-14" },
        authHeaders(env),
      ),
      env,
      makeCtx(),
    );
    assert.equal(generated.status, 200);
    const body = await readJson<{ published: { buckets: Record<string, string[]> } }>(generated);
    assert.equal(body.published.buckets.URGENT_DDL.length, 24);
    assert.match(promptBody, /24 句/);
    assert.match(promptBody, /校验底线至少 12 句/);
  } finally {
    globalThis.fetch = originalFetch;
  }

  const reset = await worker.fetch(
    request("/admin/api/prompt", { method: "DELETE", headers: authHeaders(env) }),
    env,
    makeCtx(),
  );
  const resetBody = await readJson<{ prompt: { quotesPerBucket: number } }>(reset);
  assert.equal(resetBody.prompt.quotesPerBucket, 20);
});

test("generation accepts 12 of 20 quotes per bucket and repairs/fails below the dynamic floor", async () => {
  const config = readConfig(makeEnv({
    QUOTES_PER_BUCKET: undefined,
    LLM_MAX_TOKENS: undefined,
    LLM_TIMEOUT_MS: undefined,
  }));
  const prompt = getDefaultPromptConfig({
    provider: config.llmProvider,
    baseUrl: config.llmBaseUrl,
    model: config.llmModel,
  });
  const ok = await generateQuoteBuckets(
    config,
    prompt,
    "2026-12-14",
    20,
    async (input) => {
      if (isWeatherRequest(input)) return weatherDownResponse();
      return llmResponse(makeBuckets(12, "简"));
    },
    Date.now() + 60_000,
  );
  assert.equal(ok.attempts, 1);
  assert.equal(ok.buckets.URGENT_DDL?.length, 12);

  let calls = 0;
  await assert.rejects(
    generateQuoteBuckets(
      config,
      prompt,
      "2026-12-14",
      20,
      async (input) => {
        if (isWeatherRequest(input)) return weatherDownResponse();
        calls += 1;
        return llmResponse(makeBuckets(11, "简"));
      },
      Date.now() + 60_000,
    ),
    /两次/,
  );
  assert.equal(calls, 2);
});

test("weekends inherit class buckets from previous publish and weekdays regenerate them", async () => {
  const env = makeEnv({ QUOTES_PER_BUCKET: "5" });
  const previous = buildFlowerQuotes(makeBuckets(5, "旧"), "2026-12-18", 1_766_000_000_000);
  await env.FLOWER_KV.put("quotes:latest", JSON.stringify(previous));
  const originalFetch = globalThis.fetch;
  let sentPrompt = "";
  const activeNames = [
    "URGENT_DDL",
    "LATE_NIGHT",
    "FREE_WEEKEND",
    "FINISHED_TODAY",
    "FINISHED_HEAVY_DAY",
  ];
  globalThis.fetch = async (input, init) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    const body = JSON.parse(String(init?.body));
    sentPrompt = body.messages.map((message: { content: string }) => message.content).join("\n");
    const buckets: Record<string, string[]> = {};
    for (const name of activeNames) {
      buckets[name] = Array.from({ length: 5 }, (_, index) => `周末${shortBucket[name]}${index}`);
    }
    return llmResponse(buckets);
  };
  try {
    const response = await worker.fetch(
      jsonRequest(
        "/admin/api/regenerate",
        "POST",
        { date: "2026-12-19", publish: true, perBucket: 5 },
        authHeaders(env),
      ),
      env,
      makeCtx(),
    );
    assert.equal(response.status, 200);
    const body = await readJson<{
      published: { buckets: Record<string, string[]>; source: string };
      activeBuckets: string[];
    }>(response);
    assert.deepEqual(body.activeBuckets, activeNames);
    assert.equal(body.published.source, "mixed_override");
    assert.match(body.published.buckets.IN_CLASS[0], /旧/);
    assert.match(body.published.buckets.UPCOMING_SOON[0], /旧/);
    assert.match(body.published.buckets.UPCOMING_LATER[0], /旧/);
    assert.match(body.published.buckets.URGENT_DDL[0], /周末/);
    assert.match(sentPrompt, /URGENT_DDL：/);
    assert.equal(/IN_CLASS：/.test(sentPrompt), false);
  } finally {
    globalThis.fetch = originalFetch;
  }

  // Weekday Friday: both class buckets are active and requested from the model.
  const weekdayEnv = makeEnv({ QUOTES_PER_BUCKET: "5" });
  await weekdayEnv.FLOWER_KV.put("quotes:latest", JSON.stringify(previous));
  let weekdayPrompt = "";
  globalThis.fetch = async (input, init) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    const body = JSON.parse(String(init?.body));
    weekdayPrompt = body.messages.map((message: { content: string }) => message.content).join("\n");
    return llmResponse(makeBuckets(5, "工作日"));
  };
  try {
    const response = await worker.fetch(
      jsonRequest(
        "/admin/api/regenerate",
        "POST",
        { date: "2026-12-18", publish: true, perBucket: 5 },
        authHeaders(weekdayEnv),
      ),
      weekdayEnv,
      makeCtx(),
    );
    assert.equal(response.status, 200);
    const body = await readJson<{
      published: { buckets: Record<string, string[]> };
      activeBuckets: string[];
    }>(response);
    assert.equal(body.activeBuckets.includes("IN_CLASS"), true);
    assert.equal(body.activeBuckets.includes("UPCOMING_SOON"), true);
    assert.equal(body.activeBuckets.includes("UPCOMING_LATER"), true);
    assert.match(weekdayPrompt, /IN_CLASS：/);
    assert.match(weekdayPrompt, /UPCOMING_SOON：/);
    assert.match(weekdayPrompt, /UPCOMING_LATER：/);
    assert.match(weekdayPrompt, /快出门/);
    assert.match(body.published.buckets.IN_CLASS[0], /工作日/);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("weekend first run without a previous version generates class buckets", async () => {
  const env = makeEnv({ QUOTES_PER_BUCKET: "5" });
  const legacyBuckets: Record<string, string[]> = {};
  for (const name of [
    "URGENT_DDL",
    "LATE_NIGHT",
    "FRIDAY_FINISHED",
    "FINISHED_HEAVY_DAY",
    "FINISHED_TODAY",
    "FREE_WEEKDAY",
    "FREE_WEEKEND",
  ]) {
    legacyBuckets[name] = Array.from({ length: 5 }, (_, index) => `旧${name}${index}`);
  }
  await env.FLOWER_KV.put(
    "quotes:latest",
    JSON.stringify({
      version: 2,
      date: "2026-12-18",
      updatedAt: 1_766_000_000_000,
      revision: "2026-12-18-1766000000000",
      source: "ai_generated",
      contextLabel: "昨日",
      activeBuckets: [
        "URGENT_DDL",
        "LATE_NIGHT",
        "FINISHED_HEAVY_DAY",
        "FINISHED_TODAY",
        "FREE_WEEKDAY",
      ],
      corpusUsed: [],
      buckets: legacyBuckets,
    }),
  );
  const originalFetch = globalThis.fetch;
  let sentPrompt = "";
  globalThis.fetch = async (input, init) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    const body = JSON.parse(String(init?.body));
    sentPrompt = body.messages.map((message: { content: string }) => message.content).join("\n");
    const fresh: Record<string, string[]> = {};
    for (const name of [
      "URGENT_DDL",
      "LATE_NIGHT",
      "FREE_WEEKEND",
      "FINISHED_TODAY",
      "FINISHED_HEAVY_DAY",
      "IN_CLASS",
      "UPCOMING_SOON",
      "UPCOMING_LATER",
    ]) {
      fresh[name] = Array.from({ length: 5 }, (_, index) => `新${shortBucket[name]}${index}`);
    }
    return llmResponse(fresh);
  };
  try {
    const response = await worker.fetch(
      jsonRequest(
        "/admin/api/regenerate",
        "POST",
        { date: "2026-12-19", publish: false, perBucket: 5 },
        authHeaders(env),
      ),
      env,
      makeCtx(),
    );
    const responseText = await response.text();
    assert.equal(response.status, 200, responseText);
    const body = JSON.parse(responseText) as {
      draft: { buckets: Record<string, string[]> };
      activeBuckets: string[];
    };
    assert.equal(body.activeBuckets.includes("IN_CLASS"), true);
    assert.equal(body.activeBuckets.includes("UPCOMING_SOON"), true);
    assert.equal(body.activeBuckets.includes("UPCOMING_LATER"), true);
    assert.match(body.draft.buckets.IN_CLASS[0], /^新中/);
    assert.match(body.draft.buckets.UPCOMING_SOON[0], /^新近/);
    assert.match(body.draft.buckets.UPCOMING_LATER[0], /^新远/);
    assert.match(sentPrompt, /IN_CLASS：/);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("old 7-bucket stored v2 row still serves 10 buckets on v2 and strictly 7 on v1", async () => {
  const env = makeEnv();
  const legacyBuckets: Record<string, string[]> = {};
  for (const name of [
    "URGENT_DDL",
    "LATE_NIGHT",
    "FRIDAY_FINISHED",
    "FINISHED_HEAVY_DAY",
    "FINISHED_TODAY",
    "FREE_WEEKDAY",
    "FREE_WEEKEND",
  ]) {
    legacyBuckets[name] = ["旧库台词"];
  }
  await env.FLOWER_KV.put(
    "quotes:latest",
    JSON.stringify({
      version: 2,
      date: "2026-12-13",
      updatedAt: 1_766_000_000_000,
      revision: "2026-12-13-1766000000000",
      source: "ai_generated",
      contextLabel: "昨日",
      activeBuckets: ["URGENT_DDL"],
      corpusUsed: [],
      buckets: legacyBuckets,
    }),
  );
  const v2Res = await worker.fetch(request("/v1/flower-quotes.json"), env, makeCtx());
  assert.equal(v2Res.status, 200);
  const v2 = await readJson<{ buckets: Record<string, string[]> }>(v2Res);
  assert.equal(Object.keys(v2.buckets).length, 10);
  assert.equal(v2.buckets.IN_CLASS.length > 0, true);
  assert.equal(v2.buckets.UPCOMING_SOON.length > 0, true);
  assert.equal(v2.buckets.UPCOMING_LATER.length > 0, true);
  const v1Res = await worker.fetch(request("/api/v1/quotes/latest"), env, makeCtx());
  const v1 = await readJson<{ buckets: Record<string, string[]> }>(v1Res);
  assert.equal(Object.keys(v1.buckets).length, 7);
  assert.equal("IN_CLASS" in v1.buckets, false);
});

test("old 9-bucket stored v2 row with UPCOMING_CLASS serves 10 buckets without 503", async () => {
  const env = makeEnv();
  const oldBuckets: Record<string, string[]> = {};
  for (const name of [
    "URGENT_DDL",
    "LATE_NIGHT",
    "FRIDAY_FINISHED",
    "FINISHED_HEAVY_DAY",
    "FINISHED_TODAY",
    "FREE_WEEKDAY",
    "FREE_WEEKEND",
    "IN_CLASS",
    "UPCOMING_CLASS",
  ]) {
    oldBuckets[name] = ["旧九桶台词"];
  }
  await env.FLOWER_KV.put(
    "quotes:latest",
    JSON.stringify({
      version: 2,
      date: "2026-12-14",
      updatedAt: 1_766_000_000_000,
      revision: "2026-12-14-1766000000000",
      source: "ai_generated",
      contextLabel: "旧九桶数据",
      activeBuckets: [
        "URGENT_DDL",
        "LATE_NIGHT",
        "FREE_WEEKDAY",
        "IN_CLASS",
        "UPCOMING_CLASS",
      ],
      corpusUsed: [],
      buckets: oldBuckets,
    }),
  );

  const v2Res = await worker.fetch(request("/v1/flower-quotes.json"), env, makeCtx());
  assert.equal(v2Res.status, 200);
  const v2 = await readJson<{
    activeBuckets: string[];
    buckets: Record<string, string[]>;
  }>(v2Res);
  assert.equal(Object.keys(v2.buckets).length, 10);
  assert.equal("UPCOMING_CLASS" in v2.buckets, false);
  assert.equal(v2.buckets.UPCOMING_SOON.length > 0, true);
  assert.equal(v2.buckets.UPCOMING_LATER.length > 0, true);
  assert.equal(v2.activeBuckets.includes("UPCOMING_CLASS"), false);
  assert.equal(v2.activeBuckets.includes("UPCOMING_SOON"), true);
  assert.equal(v2.activeBuckets.includes("UPCOMING_LATER"), true);

  const v1Res = await worker.fetch(request("/api/v1/quotes/latest"), env, makeCtx());
  assert.equal(v1Res.status, 200);
  const v1 = await readJson<{ buckets: Record<string, string[]> }>(v1Res);
  assert.equal(Object.keys(v1.buckets).length, 7);
  assert.equal("UPCOMING_CLASS" in v1.buckets, false);
  assert.equal("UPCOMING_SOON" in v1.buckets, false);
});

test("generation prompt splits upcoming buckets and forbids rush words for UPCOMING_LATER", async () => {
  const env = makeEnv({ QUOTES_PER_BUCKET: "5" });
  const previous = buildFlowerQuotes(makeBuckets(5, "旧"), "2026-12-17", 1_766_000_000_000);
  await env.FLOWER_KV.put("quotes:latest", JSON.stringify(previous));
  const originalFetch = globalThis.fetch;
  let promptText = "";
  globalThis.fetch = async (input, init) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    const body = JSON.parse(String(init?.body));
    promptText = body.messages.map((message: { content: string }) => message.content).join("\n");
    return llmResponse(makeBuckets(5, "新"));
  };
  try {
    const response = await worker.fetch(
      jsonRequest(
        "/admin/api/regenerate",
        "POST",
        { date: "2026-12-18", publish: false, perBucket: 5 },
        authHeaders(env),
      ),
      env,
      makeCtx(),
    );
    assert.equal(response.status, 200);
  } finally {
    globalThis.fetch = originalFetch;
  }
  assert.match(promptText, /UPCOMING_SOON：/);
  assert.match(promptText, /UPCOMING_LATER：/);
  assert.match(promptText, /距开课不超过 60 分钟/);
  assert.match(promptText, /距开课超过 60 分钟/);
  for (const forbidden of ["快出门", "马上上课", "要迟到了", "冲去教室"]) {
    assert.equal(promptText.includes(forbidden), true, `prompt should forbid ${forbidden}`);
  }
  assert.equal(promptText.includes("UPCOMING_CLASS"), false);
});
