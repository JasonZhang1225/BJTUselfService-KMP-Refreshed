import test from "node:test";
import assert from "node:assert/strict";

import worker from "../src/index.ts";
import { renderAdminPage } from "../src/adminPage.ts";
import { GEMINI_OFFICIAL_ORIGIN, GEMINI_RELAY_ORIGIN, readConfig } from "../src/config.ts";
import { encryptSecretPayload } from "../src/security.ts";
import { buildFlowerQuotes, validateQuoteBuckets } from "../src/quotes.ts";
import {
  KEY_DRAFT,
  KEY_LAST_RUN,
  KEY_LATEST,
  KEY_PREVIOUS,
  KEY_PROMPT,
  KEY_PROVIDER_KEYS,
  resolveProviderApiKey,
  writeStoredProviderKey,
  deleteStoredProviderKey,
} from "../src/store.ts";
import type { Env, FlowerQuotes, FlowerQuotesDraft, FlowerQuotesV1 } from "../src/types.ts";
import {
  authHeaders,
  isWeatherRequest,
  jsonRequest,
  llmRawResponse,
  llmResponse,
  makeBuckets,
  makeCtx,
  makeEnv,
  readJson,
  request,
  weatherDownResponse,
} from "./helpers.ts";

async function fetchWorker(
  req: Request,
  env: Env,
  ctx = makeCtx(),
): Promise<Response> {
  return worker.fetch(req, env, ctx);
}

test("public quotes return 503 when empty and never call the model", async () => {
  const env = makeEnv();
  const originalFetch = globalThis.fetch;
  let calls = 0;
  globalThis.fetch = async () => {
    calls += 1;
    throw new Error("public endpoint must not call fetch");
  };
  try {
    const response = await fetchWorker(
      request("/api/v1/quotes/latest"),
      env,
    );
    assert.equal(response.status, 503);
    assert.equal(response.headers.get("access-control-allow-origin"), "*");
    const body = await readJson<{ error: string }>(response);
    assert.equal(body.error, "quotes_unavailable");
    assert.equal(calls, 0);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("public quotes hide stored-data details on corrupt KV", async () => {
  const env = makeEnv();
  await env.FLOWER_KV.put(
    KEY_LATEST,
    JSON.stringify({ version: 2, date: "2026-12-11", updatedAt: 1, buckets: {} }),
  );
  const response = await fetchWorker(
    request("/api/v1/quotes/latest"),
    env,
  );
  assert.equal(response.status, 503);
  const text = await response.text();
  const body = JSON.parse(text);
  assert.deepEqual(Object.keys(body).sort(), ["error", "message", "ok"]);
  assert.equal(body.error, "quotes_unavailable");
  assert.equal(text.includes("version"), false);
  assert.equal(text.includes("sk-test-SECRET-123456"), false);
});

test("public quotes return the exact contract with ETag and CORS", async () => {
  const env = makeEnv();
  const payload = buildFlowerQuotes(
    makeBuckets(1),
    "2026-12-11",
    1_766_000_000_000,
    { corpusUsed: ["朋友的酒"], model: "gemini-4-neon" },
  );
  await env.FLOWER_KV.put(KEY_LATEST, JSON.stringify(payload));

  const originalFetch = globalThis.fetch;
  let calls = 0;
  globalThis.fetch = async () => {
    calls += 1;
    throw new Error("public endpoint must not call fetch");
  };
  try {
    const response = await fetchWorker(
      request("/v1/flower-quotes.json"),
      env,
    );
    assert.equal(response.status, 200);
    assert.equal(response.headers.get("access-control-allow-origin"), "*");
    assert.equal(
      response.headers.get("cache-control"),
      "public, max-age=60, must-revalidate",
    );
    assert.ok(response.headers.get("etag"));
    assert.equal(response.headers.get("x-content-type-options"), "nosniff");

    const body = await readJson<FlowerQuotes>(response);
    // Public v2 exposes the generating model but never the reference corpus.
    assert.deepEqual(Object.keys(body), [
      "version",
      "date",
      "updatedAt",
      "revision",
      "source",
      "contextLabel",
      "activeBuckets",
      "model",
      "buckets",
    ]);
    assert.equal("corpusUsed" in body, false);
    assert.equal(body.version, 2);
    assert.equal(body.date, "2026-12-11");
    assert.equal(body.updatedAt, 1_766_000_000_000);
    assert.equal(body.revision, "2026-12-11-1766000000000");
    assert.equal(body.source, "ai_generated");
    assert.equal(body.contextLabel.length > 0, true);
    assert.equal(body.activeBuckets.length, 10);
    assert.equal(body.model, "gemini-4-neon");
    assert.deepEqual(Object.keys(body.buckets), [
      "URGENT_DDL",
      "LATE_NIGHT",
      "FRIDAY_FINISHED",
      "FINISHED_HEAVY_DAY",
      "FINISHED_TODAY",
      "FREE_WEEKDAY",
      "FREE_WEEKEND",
      "IN_CLASS",
      "UPCOMING_SOON",
      "UPCOMING_LATER",
    ]);
    const serialized = JSON.stringify(body);
    assert.equal(serialized.includes("corpusUsed"), false);
    assert.equal(serialized.includes("朋友的酒"), false);
    assert.equal(serialized.includes("sk-test-SECRET-123456"), false);
    assert.equal(serialized.includes("admin-test-SECRET-7890"), false);
    assert.equal(calls, 0);

    // The authenticated admin API keeps the full record, including corpusUsed.
    const adminQuotes = await fetchWorker(
      request("/admin/api/quotes", { headers: authHeaders(env) }),
      env,
    );
    assert.equal(adminQuotes.status, 200);
    const adminBody = await readJson<{ latest: FlowerQuotes }>(adminQuotes);
    assert.deepEqual(adminBody.latest.corpusUsed, ["朋友的酒"]);
    assert.equal(adminBody.latest.model, "gemini-4-neon");
    const adminState = await fetchWorker(
      request("/admin/api/state", { headers: authHeaders(env) }),
      env,
    );
    const adminStateBody = await readJson<{
      latest: { corpusUsed: string[]; model: string | null };
    }>(adminState);
    assert.deepEqual(adminStateBody.latest.corpusUsed, ["朋友的酒"]);
    assert.equal(adminStateBody.latest.model, "gemini-4-neon");

    const etag = response.headers.get("etag") as string;
    const cached = await fetchWorker(
      request("/v1/flower-quotes.json", {
        headers: { "If-None-Match": etag },
      }),
      env,
    );
    assert.equal(cached.status, 304);
    assert.equal(await cached.text(), "");

    // Legacy /api/v1/quotes/latest serves v1 projection with an independent ETag.
    const legacy = await fetchWorker(request("/api/v1/quotes/latest"), env);
    assert.equal(legacy.status, 200);
    const legacyEtag = legacy.headers.get("etag") as string;
    assert.ok(legacyEtag);
    assert.notEqual(legacyEtag, etag);
    const legacyBody = await readJson<FlowerQuotesV1>(legacy);
    assert.deepEqual(Object.keys(legacyBody), [
      "version",
      "date",
      "updatedAt",
      "buckets",
    ]);
    assert.equal(legacyBody.version, 1);
    assert.equal(legacyBody.date, "2026-12-11");
    assert.equal(legacyBody.updatedAt, 1_766_000_000_000);

    // Cross-version If-None-Match must NOT return 304.
    const crossV1 = await fetchWorker(
      request("/api/v1/quotes/latest", { headers: { "If-None-Match": etag } }),
      env,
    );
    assert.equal(crossV1.status, 200);
    const legacyCached = await fetchWorker(
      request("/api/v1/quotes/latest", {
        headers: { "If-None-Match": legacyEtag },
      }),
      env,
    );
    assert.equal(legacyCached.status, 304);

    const head = await fetchWorker(
      request("/v1/flower-quotes.json", { method: "HEAD" }),
      env,
    );
    assert.equal(head.status, 200);
    assert.equal(await head.text(), "");

    const options = await fetchWorker(
      request("/v1/flower-quotes.json", { method: "OPTIONS" }),
      env,
    );
    assert.equal(options.status, 204);
    assert.equal(options.headers.get("access-control-allow-origin"), "*");
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("admin API requires the bearer token and never echoes secrets", async () => {
  const env = makeEnv();
  const unauthenticated = await fetchWorker(
    request("/admin/api/state"),
    env,
  );
  assert.equal(unauthenticated.status, 401);
  assert.equal(
    unauthenticated.headers.get("www-authenticate"),
    'Bearer realm="admin"',
  );

  const wrong = await fetchWorker(
    request("/admin/api/state", {
      headers: { Authorization: "Bearer wrong-token" },
    }),
    env,
  );
  assert.equal(wrong.status, 401);

  const response = await fetchWorker(
    request("/admin/api/state", { headers: authHeaders(env) }),
    env,
  );
  assert.equal(response.status, 200);
  const text = await response.text();
  assert.equal(text.includes("sk-test-SECRET-123456"), false);
  assert.equal(text.includes("admin-test-SECRET-7890"), false);
  const body = JSON.parse(text);
  assert.equal(body.ok, true);
  assert.equal(body.config.secrets.apiKeyConfigured, true);
  assert.equal(body.config.secrets.adminTokenConfigured, true);
  assert.equal(body.config.model, "test-model");
  assert.equal(body.timezone, "Asia/Shanghai");
});

test("prompt can be replaced, read back and reset", async () => {
  const env = makeEnv();
  const custom = {
    systemPrompt: "自定义系统提示词 {{perBucket}}",
    userPrompt: "自定义用户提示词 {{date}}",
  };
  const saved = await fetchWorker(
    jsonRequest("/admin/api/prompt", "PUT", custom, authHeaders(env)),
    env,
  );
  assert.equal(saved.status, 200);
  const savedBody = await readJson<{ prompt: { updatedAt: number } }>(saved);
  assert.ok(savedBody.prompt.updatedAt > 0);

  const read = await fetchWorker(
    request("/admin/api/prompt", { headers: authHeaders(env) }),
    env,
  );
  assert.equal(read.status, 200);
  const readBody = await readJson<{ prompt: { systemPrompt: string }; isDefault: boolean }>(read);
  assert.equal(readBody.isDefault, false);
  assert.equal(readBody.prompt.systemPrompt, custom.systemPrompt);

  const state = await fetchWorker(
    request("/admin/api/state", { headers: authHeaders(env) }),
    env,
  );
  const stateBody = await readJson<{ prompt: { isDefault: boolean } }>(state);
  assert.equal(stateBody.prompt.isDefault, false);

  const reset = await fetchWorker(
    request("/admin/api/prompt", {
      method: "DELETE",
      headers: authHeaders(env),
    }),
    env,
  );
  assert.equal(reset.status, 200);
  const resetBody = await readJson<{ isDefault: boolean; prompt: { userPrompt: string } }>(reset);
  assert.equal(resetBody.isDefault, true);
  assert.match(resetBody.prompt.userPrompt, /\{\{perBucket\}\}/);
  assert.equal(env.FLOWER_KV.raw(KEY_PROMPT), undefined);
});

test("manual publish writes v2 and stores a rollback copy", async () => {
  const env = makeEnv();
  const first = await fetchWorker(
    jsonRequest(
      "/admin/api/quotes",
      "PUT",
      { date: "2026-12-11", buckets: makeBuckets(1, "第一版") },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(first.status, 200);
  const firstBody = await readJson<{ latest: FlowerQuotes }>(first);
  assert.equal(firstBody.latest.version, 3);
  assert.equal(firstBody.latest.source, "manual_override");
  assert.equal("model" in firstBody.latest, false);
  assert.ok(firstBody.latest.updatedAt > 0);
  assert.equal(env.FLOWER_KV.raw(KEY_PREVIOUS), undefined);

  const second = await fetchWorker(
    jsonRequest(
      "/admin/api/quotes",
      "PUT",
      {
        date: "2026-12-12",
        buckets: makeBuckets(1, "第二版"),
        expectedUpdatedAt: firstBody.latest.updatedAt,
      },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(second.status, 200);
  const secondBody = await readJson<{ latest: FlowerQuotes }>(second);
  assert.equal(secondBody.latest.version, 3);
  assert.ok(secondBody.latest.updatedAt > firstBody.latest.updatedAt);
  assert.equal(secondBody.latest.date, "2026-12-12");
  assert.ok(env.FLOWER_KV.raw(KEY_PREVIOUS));

  const publicQuotes = await fetchWorker(
    request("/api/v1/quotes/latest"),
    env,
  );
  const publicBody = await readJson<FlowerQuotes>(publicQuotes);
  assert.match(publicBody.buckets.FREE_WEEKDAY[0], /第二版/);
});

test("stale expectedUpdatedAt returns 409 without changing latest", async () => {
  const env = makeEnv();
  const first = await fetchWorker(
    jsonRequest(
      "/admin/api/quotes",
      "PUT",
      { date: "2026-12-11", buckets: makeBuckets(1, "原始版") },
      authHeaders(env),
    ),
    env,
  );
  const firstBody = await readJson<{ latest: FlowerQuotes }>(first);

  const conflict = await fetchWorker(
    jsonRequest(
      "/admin/api/quotes",
      "PUT",
      {
        date: "2026-12-11",
        buckets: makeBuckets(1, "冲突版"),
        expectedUpdatedAt: firstBody.latest.updatedAt - 1,
      },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(conflict.status, 409);
  const latest = await fetchWorker(
    request("/api/v1/quotes/latest"),
    env,
  );
  const latestBody = await readJson<FlowerQuotes>(latest);
  assert.match(latestBody.buckets.FREE_WEEKDAY[0], /原始版/);
});

test("admin generation publishes and stores a draft without leaking the key", async () => {
  const env = makeEnv();
  const originalFetch = globalThis.fetch;
  let seenInit: RequestInit | undefined;
  globalThis.fetch = async (input, init) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    seenInit = init;
    return llmResponse(makeBuckets(5));
  };
  try {
    const response = await fetchWorker(
      jsonRequest(
        "/admin/api/generate",
        "POST",
        { publish: true, date: "2026-12-11", perBucket: 5 },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(response.status, 200);
    const text = await response.text();
    assert.equal(text.includes("sk-test-SECRET-123456"), false);
    assert.equal(text.includes("admin-test-SECRET-7890"), false);
    const body = JSON.parse(text);
    assert.equal(body.ok, true);
    assert.equal(body.published.version, 3);
    assert.equal(body.published.source, "ai_generated");
    assert.equal(body.published.model, "test-model");
    // First-ever generation has no previous buckets to inherit, so all 10 are generated.
    assert.equal(body.published.activeBuckets.length, 10);
    assert.equal(body.run.ok, true);
    assert.equal(body.run.totalQuotes, 50);
    assert.equal(body.usage.totalTokens, 300);
    assert.ok(env.FLOWER_KV.raw(KEY_LATEST));
    assert.ok(env.FLOWER_KV.raw(KEY_DRAFT));
    assert.ok(env.FLOWER_KV.raw(KEY_LAST_RUN));
    const draft = JSON.parse(env.FLOWER_KV.raw(KEY_DRAFT) ?? "{}");
    assert.equal(draft.model, "test-model");
    const stored = Array.from(env.FLOWER_KV.store.values()).join("\n");
    assert.equal(stored.includes("sk-test-SECRET-123456"), false);
    assert.equal(stored.includes("admin-test-SECRET-7890"), false);

    const headers = new Headers(seenInit?.headers);
    assert.equal(headers.get("authorization"), "Bearer sk-test-SECRET-123456");
    assert.equal(seenInit?.redirect, "manual");
    const requestBody = JSON.parse(String(seenInit?.body));
    assert.equal(requestBody.model, "test-model");
    assert.equal(requestBody.messages.length, 2);
    assert.match(requestBody.messages[1].content, /2026-12-11/);
    assert.match(requestBody.messages[1].content, /5 句/);

    const publicBody = await readJson<FlowerQuotes>(
      await fetchWorker(request("/v1/flower-quotes.json"), env),
    );
    assert.equal(publicBody.version, 2);
    assert.equal(publicBody.buckets.URGENT_DDL.length, 5);
    assert.equal(publicBody.model, "test-model");
    assert.equal("corpusUsed" in publicBody, false);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("generation preview can be published separately", async () => {
  const env = makeEnv();
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (input) => isWeatherRequest(input) ? weatherDownResponse() : llmResponse(makeBuckets(5));
  try {
    const generated = await fetchWorker(
      jsonRequest(
        "/admin/api/generate",
        "POST",
        { publish: false, date: "2026-12-11", perBucket: 5 },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(generated.status, 200);
    const generatedBody = await readJson<{ published: null }>(generated);
    assert.equal(generatedBody.published, null);
    assert.equal(env.FLOWER_KV.raw(KEY_LATEST), undefined);
    assert.ok(env.FLOWER_KV.raw(KEY_DRAFT));

    const draft = await fetchWorker(
      request("/admin/api/draft", { headers: authHeaders(env) }),
      env,
    );
    assert.equal(draft.status, 200);
    const draftBody = await readJson<{ draft: FlowerQuotesDraft }>(draft);
    assert.ok(draftBody.draft.draftRevision);

    const published = await fetchWorker(
      jsonRequest(
        "/admin/api/publish",
        "POST",
        { draft: true, expectedDraftRevision: draftBody.draft.draftRevision },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(published.status, 200);
    const publishedBody = await readJson<{ latest: FlowerQuotes }>(published);
    assert.equal(publishedBody.latest.version, 3);
    assert.equal(publishedBody.latest.date, "2026-12-11");
    assert.equal(publishedBody.latest.model, "test-model");
    assert.ok(env.FLOWER_KV.raw(KEY_LATEST));
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("invalid model output leaves the published quotes unchanged", async () => {
  const env = makeEnv();
  const original = buildFlowerQuotes(
    makeBuckets(1, "旧版本"),
    "2026-12-10",
    1_766_000_000_000,
  );
  await env.FLOWER_KV.put(KEY_LATEST, JSON.stringify(original));

  const originalFetch = globalThis.fetch;
  let calls = 0;
  globalThis.fetch = async (input) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    calls += 1;
    return llmRawResponse('{"buckets":{"URGENT_DDL":[]}}');
  };
  try {
    const response = await fetchWorker(
      jsonRequest(
        "/admin/api/generate",
        "POST",
        { publish: true, date: "2026-12-11", perBucket: 5 },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(response.status, 502);
    assert.equal(calls, 2);

    const latest = await readJson<FlowerQuotes>(
      await fetchWorker(request("/api/v1/quotes/latest"), env),
    );
    assert.equal(latest.date, "2026-12-10");
    assert.match(latest.buckets.FREE_WEEKDAY[0], /旧版本/);

    const lastRun = JSON.parse(env.FLOWER_KV.raw(KEY_LAST_RUN) ?? "{}");
    assert.equal(lastRun.ok, false);
    assert.equal(lastRun.trigger, "admin");
    assert.match(lastRun.error, /llm_invalid_output/);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("cron publishes the Beijing date from the scheduled timestamp", async () => {
  const env = makeEnv();
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (input) => isWeatherRequest(input) ? weatherDownResponse() : llmResponse(makeBuckets(5));
  const ctx = makeCtx();
  try {
    await worker.scheduled(
      {
        cron: "5 16 * * *",
        scheduledTime: Date.UTC(2026, 11, 11, 16, 5),
      },
      env,
      ctx,
    );
    await Promise.all(ctx.promises);
    const latest = await readJson<FlowerQuotes>(
      await fetchWorker(request("/api/v1/quotes/latest"), env),
    );
    assert.equal(latest.date, "2026-12-12");
    const lastRun = JSON.parse(env.FLOWER_KV.raw(KEY_LAST_RUN) ?? "{}");
    assert.equal(lastRun.ok, true);
    assert.equal(lastRun.trigger, "cron");
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("rollback restores the previous payload with a fresh updatedAt", async () => {
  const env = makeEnv();
  const publish = async (label: string, date: string) => {
    const response = await fetchWorker(
      jsonRequest(
        "/admin/api/quotes",
        "PUT",
        { date, buckets: makeBuckets(1, label) },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(response.status, 200);
    return (await readJson<{ latest: FlowerQuotes }>(response)).latest;
  };
  const first = await publish("回滚目标", "2026-12-11");
  const second = await publish("当前版本", "2026-12-12");

  const response = await fetchWorker(
    jsonRequest(
      "/admin/api/rollback",
      "POST",
      { expectedUpdatedAt: second.updatedAt },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(response.status, 200);
  const body = await readJson<{ latest: FlowerQuotes }>(response);
  assert.equal(body.latest.version, 3);
  assert.equal(body.latest.date, "2026-12-11");
  assert.ok(body.latest.updatedAt > second.updatedAt);
  assert.match(body.latest.buckets.FREE_WEEKDAY[0], /回滚目标/);
  assert.ok(first.updatedAt < body.latest.updatedAt);
});

test("weekday regeneration inherits buckets that were not regenerated", async () => {
  const env = makeEnv();
  const seeded = await fetchWorker(
    jsonRequest(
      "/admin/api/quotes",
      "PUT",
      { date: "2026-12-17", buckets: makeBuckets(5, "旧版") },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(seeded.status, 200);

  const originalFetch = globalThis.fetch;
  let sentPrompt = "";
  globalThis.fetch = async (input, init) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    const body = JSON.parse(String(init?.body));
    sentPrompt = body.messages.map((message: { content: string }) => message.content).join("\n");
    const buckets: Record<string, string[]> = {};
    for (const name of [
      "URGENT_DDL",
      "LATE_NIGHT",
      "FREE_WEEKDAY",
      "FRIDAY_FINISHED",
      "FREE_WEEKEND",
      "IN_CLASS",
      "UPCOMING_SOON",
      "UPCOMING_LATER",
    ]) {
      buckets[name] = Array.from(
        { length: 5 },
        (_, index) => `新版${name}${index}`,
      );
    }
    return llmRawResponse(JSON.stringify({ buckets }));
  };
  try {
    const response = await fetchWorker(
      jsonRequest(
        "/admin/api/regenerate",
        "POST",
        { date: "2026-12-18", publish: true, perBucket: 5 },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(response.status, 200);
    const body = await readJson<{
      published: FlowerQuotes;
      activeBuckets: string[];
      corpusUsed: string[];
    }>(response);
    assert.equal(body.published.source, "mixed_override");
    assert.equal(body.published.model, "test-model");
    assert.deepEqual(body.activeBuckets, [
      "URGENT_DDL",
      "LATE_NIGHT",
      "FREE_WEEKDAY",
      "FRIDAY_FINISHED",
      "FREE_WEEKEND",
      "IN_CLASS",
      "UPCOMING_SOON",
      "UPCOMING_LATER",
    ]);
    assert.match(body.published.buckets.URGENT_DDL[0], /新版/);
    assert.match(body.published.buckets.FINISHED_HEAVY_DAY[0], /旧版/);
    assert.match(body.published.buckets.FINISHED_TODAY[0], /旧版/);
    assert.equal(body.published.buckets.FINISHED_HEAVY_DAY.length, 5);
    assert.ok(body.corpusUsed.length >= 2);
    assert.match(sentPrompt, /朋友的酒/);
    assert.match(sentPrompt, /只输出下面这些分桶/);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("weekday regeneration can force all ten buckets", async () => {
  const env = makeEnv();
  const seeded = await fetchWorker(
    jsonRequest(
      "/admin/api/quotes",
      "PUT",
      { date: "2026-12-17", buckets: makeBuckets(5, "旧版") },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(seeded.status, 200);

  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (input) =>
    isWeatherRequest(input) ? weatherDownResponse() : llmResponse(makeBuckets(5, "全量新版"));
  try {
    const response = await fetchWorker(
      jsonRequest(
        "/admin/api/regenerate",
        "POST",
        { date: "2026-12-18", publish: true, perBucket: 5, scope: "all" },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(response.status, 200);
    const body = await readJson<{ published: FlowerQuotes; activeBuckets: string[] }>(
      response,
    );
    assert.equal(body.published.source, "ai_generated");
    assert.equal(body.activeBuckets.length, 10);
    assert.match(body.published.buckets.FINISHED_TODAY[0], /全量新版/);
    assert.match(body.published.buckets.FRIDAY_FINISHED[0], /全量新版/);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("corpus can be replaced and is used by the generation prompt", async () => {
  const env = makeEnv();
  const entries = [
    {
      id: "friends_wine",
      name: "朋友的酒",
      enabled: true,
      pinned: true,
      note: "豪迈",
      content: "[00:12.34]朋友的酒，越喝越有\n\n[00:18.00]下课以后去食堂加个鸡腿",
    },
    {
      id: "night",
      name: "深夜电台",
      enabled: true,
      pinned: false,
      note: "夜色",
      content: "[ti:夜色]\n[00:01.00]耳机里放到下一首\n[00:05.00]窗外只剩零星几盏灯",
    },
  ];
  const saved = await fetchWorker(
    jsonRequest("/admin/api/corpus", "PUT", { entries }, authHeaders(env)),
    env,
  );
  assert.equal(saved.status, 200);
  const savedBody = await readJson<{ entries: Array<{ content: string }> }>(saved);
  assert.equal(savedBody.entries.length, 2);

  const read = await fetchWorker(
    request("/admin/api/corpus", { headers: authHeaders(env) }),
    env,
  );
  assert.equal(read.status, 200);
  const readBody = await readJson<{ isDefault: boolean }>(read);
  assert.equal(readBody.isDefault, false);

  const originalFetch = globalThis.fetch;
  let sentPrompt = "";
  globalThis.fetch = async (input, init) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    const body = JSON.parse(String(init?.body));
    sentPrompt = body.messages.map((message: { content: string }) => message.content).join("\n");
    return llmResponse(makeBuckets(5));
  };
  try {
    const generated = await fetchWorker(
      jsonRequest(
        "/admin/api/regenerate",
        "POST",
        { date: "2026-12-18", publish: false, perBucket: 5 },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(generated.status, 200);
    const body = await readJson<{ corpusUsed: string[] }>(generated);
    assert.deepEqual(body.corpusUsed.sort(), ["朋友的酒", "深夜电台"].sort());
    assert.match(sentPrompt, /朋友的酒，越喝越有/);
    assert.match(sentPrompt, /耳机里放到下一首/);
    assert.equal(sentPrompt.includes("[00:"), false);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("context preview reports lunar date, solar term and active buckets", async () => {
  const env = makeEnv();
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (input) => weatherDownResponse();
  const response = await (async () => {
    try {
      return await fetchWorker(
        request("/admin/api/context?date=2026-12-07", {
          headers: authHeaders(env),
        }),
        env,
      );
    } finally {
      globalThis.fetch = originalFetch;
    }
  })();
  assert.equal(response.status, 200);
  const body = await readJson<{
    contextLabel: string;
    solarTerm: { name: string };
    activeBuckets: string[];
  }>(response);
  assert.match(body.contextLabel, /农历十月廿九/);
  assert.equal(body.solarTerm.name, "大雪");
  assert.deepEqual(body.activeBuckets, [
    "URGENT_DDL",
    "LATE_NIGHT",
    "FINISHED_HEAVY_DAY",
    "FINISHED_TODAY",
    "FREE_WEEKDAY",
    "IN_CLASS",
    "UPCOMING_SOON",
    "UPCOMING_LATER",
  ]);
});

test("legacy v1 KV rows are served as v2 and ETag tracks revisions", async () => {
  const env = makeEnv();
  await env.FLOWER_KV.put(
    KEY_LATEST,
    JSON.stringify({
      version: 1,
      date: "2026-12-11",
      updatedAt: 1_766_000_000_000,
      buckets: makeBuckets(5),
    }),
  );
  const first = await fetchWorker(request("/v1/flower-quotes.json"), env);
  assert.equal(first.status, 200);
  const firstBody = await readJson<FlowerQuotes>(first);
  assert.equal(firstBody.version, 2);
  assert.equal(firstBody.source, "worker_fallback");
  assert.equal(firstBody.revision, "2026-12-11-1766000000000");
  const firstEtag = first.headers.get("etag");

  const publish = await fetchWorker(
    jsonRequest(
      "/admin/api/quotes",
      "PUT",
      { date: "2026-12-12", buckets: makeBuckets(5, "新版") },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(publish.status, 200);
  const second = await fetchWorker(request("/v1/flower-quotes.json"), env);
  const secondEtag = second.headers.get("etag");
  assert.ok(firstEtag);
  assert.ok(secondEtag);
  assert.notEqual(firstEtag, secondEtag);

  const cached = await fetchWorker(
    request("/v1/flower-quotes.json", {
      headers: { "If-None-Match": secondEtag as string },
    }),
    env,
  );
  assert.equal(cached.status, 304);
});

test("admin page script parses and avoids inline styles or handlers", () => {
  const html = renderAdminPage("testnonce");
  const match = /<script nonce="testnonce">([\s\S]*?)<\/script>/.exec(html);
  assert.ok(match);
  assert.doesNotThrow(() => new Function(match[1]));
  assert.equal((html.match(/style=/g) ?? []).length, 0);
  assert.equal((html.match(/\son[a-z]+=/gi) ?? []).length, 0);
  assert.equal((html.match(/nonce="testnonce"/g) ?? []).length, 2);
});

test("admin console uses a nonce CSP and contains no secrets", async () => {
  const env = makeEnv();
  const response = await fetchWorker(request("/admin"), env);
  assert.equal(response.status, 200);
  assert.match(response.headers.get("content-type") ?? "", /text\/html/);
  assert.equal(response.headers.get("cache-control"), "no-store");
  assert.equal(response.headers.get("x-frame-options"), "DENY");
  const csp = response.headers.get("content-security-policy") ?? "";
  assert.match(csp, /script-src 'nonce-[a-f0-9]+'/);
  assert.match(csp, /connect-src 'self'/);
  const body = await response.text();
  assert.equal(body.includes("sk-test-SECRET-123456"), false);
  assert.equal(body.includes("admin-test-SECRET-7890"), false);
  assert.match(body, /<script nonce="[a-f0-9]+">/);
  assert.match(body, /交大自由行公有后端/);
  assert.match(body, /小花台词池/);
});

test("concurrent draft publish returns 409 when expectedDraftRevision is stale", async () => {
  const env = makeEnv();
  const originalFetch = globalThis.fetch;
  let round = 0;
  globalThis.fetch = async (input) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    round += 1;
    return llmResponse(makeBuckets(5, round === 1 ? "甲" : "乙"));
  };
  try {
    const first = await fetchWorker(
      jsonRequest(
        "/admin/api/generate",
        "POST",
        { publish: false, date: "2026-12-12", perBucket: 5, scope: "all" },
        authHeaders(env),
      ),
      env,
    );
    const firstBody = await readJson<{ draft: FlowerQuotesDraft }>(first);
    assert.ok(firstBody.draft.draftRevision);

    const second = await fetchWorker(
      jsonRequest(
        "/admin/api/generate",
        "POST",
        { publish: false, date: "2026-12-12", perBucket: 5, scope: "all" },
        authHeaders(env),
      ),
      env,
    );
    const secondBody = await readJson<{ draft: FlowerQuotesDraft }>(second);
    assert.notEqual(firstBody.draft.draftRevision, secondBody.draft.draftRevision);

    // Publishing with the stale first draftRevision must return 409 Conflict.
    const conflict = await fetchWorker(
      jsonRequest(
        "/admin/api/publish",
        "POST",
        { draft: true, expectedDraftRevision: firstBody.draft.draftRevision },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(conflict.status, 409);
    assert.equal(env.FLOWER_KV.raw(KEY_LATEST), undefined);

    // Publishing with the latest draftRevision succeeds.
    const ok = await fetchWorker(
      jsonRequest(
        "/admin/api/publish",
        "POST",
        { draft: true, expectedDraftRevision: secondBody.draft.draftRevision },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(ok.status, 200);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("allowlist blocks unauthorized baseUrl and LLM redirects never follow Bearer", async () => {
  const env = makeEnv();
  const rejected = await fetchWorker(
    jsonRequest(
      "/admin/api/prompt",
      "PUT",
      { baseUrl: "https://evil.example/v1" },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(rejected.status, 400);

  // Explicitly allowlisted origin succeeds.
  const envAllowed = makeEnv({
    ALLOWED_LLM_ORIGINS: "https://llm.example,https://alt.example",
  });
  const accepted = await fetchWorker(
    jsonRequest(
      "/admin/api/prompt",
      "PUT",
      { baseUrl: "https://alt.example/v1" },
      authHeaders(envAllowed),
    ),
    envAllowed,
  );
  assert.equal(accepted.status, 200);

  // 302 redirect from LLM endpoint must be blocked (redirect: "manual").
  const originalFetch = globalThis.fetch;
  let seenRedirect: RequestRedirect | undefined;
  globalThis.fetch = async (input, init) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    seenRedirect = init?.redirect;
    return new Response(null, {
      status: 302,
      headers: { Location: "https://evil.example/steal" },
    });
  };
  try {
    const response = await fetchWorker(
      jsonRequest(
        "/admin/api/generate",
        "POST",
        { publish: false, date: "2026-12-12", perBucket: 5 },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(seenRedirect, "manual");
    assert.equal(response.status, 502);
    const body = await readJson<{ error: string }>(response);
    assert.equal(body.error, "llm_redirect_blocked");
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("context API returns 400 for dates before 1900-01-31", async () => {
  const env = makeEnv();
  const response = await fetchWorker(
    request("/admin/api/context?date=1900-01-01", {
      headers: authHeaders(env),
    }),
    env,
  );
  assert.equal(response.status, 400);
});

test("cron runScheduled records failure in meta:last-run when KV quotes:latest is corrupt", async () => {
  const env = makeEnv();
  env.FLOWER_KV.seed(KEY_LATEST, "{not valid json");
  const ctx = makeCtx();
  await worker.scheduled(
    {
      cron: "5 16 * * *",
      scheduledTime: Date.UTC(2026, 11, 11, 16, 5),
    },
    env,
    ctx,
  );
  await Promise.all(ctx.promises);
  const lastRunRaw = env.FLOWER_KV.raw(KEY_LAST_RUN);
  assert.ok(lastRunRaw);
  const lastRun = JSON.parse(lastRunRaw);
  assert.equal(lastRun.ok, false);
  assert.equal(lastRun.trigger, "cron");
  assert.match(lastRun.error, /JSON|quotes:latest/);
});

test("legacy v1 KV with 19-char quotes serves 200 on v1/v2 endpoints and cron heals to strict v2", async () => {
  const env = makeEnv();
  // 19-char legacy lines (> 18 display chars, <= 24 old limit) in every bucket.
  const nineteenCharBuckets = {
    URGENT_DDL: ["还有{ddlCount}项紧急任务今晚要交请抓紧写完呀"],
    LATE_NIGHT: ["夜深了早点放下手机好好睡一觉明天继续加油吧"],
    FRIDAY_FINISHED: ["周五上完{count}节课终于可以痛快开启周末生活"],
    FINISHED_HEAVY_DAY: ["今天满打满算上了{count}节课真的太辛苦自己啦"],
    FINISHED_TODAY: ["今天这{count}节课全部下课啦快去食堂吃顿好的"],
    FREE_WEEKDAY: ["今天没有安排课程正好可以按自己的节奏慢慢学"],
    FREE_WEEKEND: ["周末没有课把一整天时间都留给喜欢的校园日常"],
  };
  await env.FLOWER_KV.put(
    KEY_LATEST,
    JSON.stringify({
      version: 1,
      date: "2026-12-11",
      updatedAt: 1_766_000_000_000,
      buckets: nineteenCharBuckets,
    }),
  );

  // Both legacy v1 and v2 public endpoints must return 200 (not 503).
  const v1Res = await fetchWorker(request("/api/v1/quotes/latest"), env);
  assert.equal(v1Res.status, 200);
  const v1Body = await readJson<{ version: number; buckets: Record<string, string[]> }>(v1Res);
  assert.equal(v1Body.version, 1);
  assert.equal(v1Body.buckets.FREE_WEEKEND.length, 1);

  const v2Res = await fetchWorker(request("/v1/flower-quotes.json"), env);
  assert.equal(v2Res.status, 200);
  const v2Body = await readJson<FlowerQuotes>(v2Res);
  assert.equal(v2Body.version, 2);
  assert.equal(v2Body.buckets.FREE_WEEKEND.length, 1);

  // Scheduled cron run must succeed and overwrite KV with strict <=18-char v2.
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (input) =>
    isWeatherRequest(input) ? weatherDownResponse() : llmResponse(makeBuckets(5, "合规"));
  const ctx = makeCtx();
  try {
    await worker.scheduled(
      {
        cron: "5 16 * * *",
        scheduledTime: Date.UTC(2026, 11, 11, 16, 5),
      },
      env,
      ctx,
    );
    await Promise.all(ctx.promises);
    const lastRun = JSON.parse(env.FLOWER_KV.raw(KEY_LAST_RUN) ?? "{}");
    assert.equal(lastRun.ok, true);
    const healed = await readJson<FlowerQuotes>(
      await fetchWorker(request("/v1/flower-quotes.json"), env),
    );
    assert.equal(healed.version, 2);
    assert.equal(healed.date, "2026-12-12");
    for (const lines of Object.values(healed.buckets)) {
      assert.ok(lines.length >= 5);
      for (const line of lines) {
        assert.match(line, /合规/);
      }
    }
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("admin page decouples displayedDraftRevision from refreshState and uses clean fallback label", () => {
  const html = renderAdminPage("testnonce");
  assert.equal(html.includes("服务端兜底"), false);
  assert.equal(html.includes("官方默认词库"), true);
  assert.equal(html.includes("displayedDraftRevision"), true);
  assert.equal(html.includes("reloadDraftPreview"), true);
  assert.equal(html.includes("草稿或线上已变更，请先加载最新草稿预览后再发布"), true);
  // renderState must not assign displayedDraftRevision.
  const renderStateBlock = /function renderState\(state\) \{([\s\S]*?)\n  \}/.exec(html);
  assert.ok(renderStateBlock);
  assert.equal(/displayedDraftRevision\s*=/.test(renderStateBlock[1]), false);
});

test("rollback after cron heals legacy 19-char v1 KV succeeds with strict 7-bucket v2", async () => {
  const env = makeEnv();
  const legacyBuckets = {
    URGENT_DDL: ["还有{ddlCount}项紧急任务今晚要交请抓紧写完呀", "还有{ddlCount}项待办先挑最快的"],
    LATE_NIGHT: ["夜深了早点放下手机好好睡一觉明天继续加油吧"],
    FRIDAY_FINISHED: ["周五上完{count}节课终于可以痛快开启周末生活"],
    FINISHED_HEAVY_DAY: ["今天满打满算上了{count}节课真的太辛苦自己啦"],
    FINISHED_TODAY: ["今天这{count}节课全部下课啦快去食堂吃顿好的"],
    FREE_WEEKDAY: ["今天没有安排课程正好可以按自己的节奏慢慢学"],
    FREE_WEEKEND: ["周末没有课把一整天时间都留给喜欢的校园日常"],
  };
  await env.FLOWER_KV.put(
    KEY_LATEST,
    JSON.stringify({
      version: 1,
      date: "2026-12-11",
      updatedAt: 1_766_000_000_000,
      buckets: legacyBuckets,
    }),
  );

  // Cron heals KV and moves the legacy v1 payload into quotes:previous.
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (input) =>
    isWeatherRequest(input) ? weatherDownResponse() : llmResponse(makeBuckets(5, "自愈"));
  const ctx = makeCtx();
  try {
    await worker.scheduled(
      {
        cron: "5 16 * * *",
        scheduledTime: Date.UTC(2026, 11, 11, 16, 5),
      },
      env,
      ctx,
    );
    await Promise.all(ctx.promises);
  } finally {
    globalThis.fetch = originalFetch;
  }

  const healed = await readJson<FlowerQuotes>(
    await fetchWorker(request("/v1/flower-quotes.json"), env),
  );
  assert.equal(healed.version, 2);

  // Rollback must succeed, increment updatedAt, and pass strict 18-char validation for all 7 buckets.
  const rollbackRes = await fetchWorker(
    jsonRequest(
      "/admin/api/rollback",
      "POST",
      { expectedUpdatedAt: healed.updatedAt },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(rollbackRes.status, 200);
  const rolled = (await readJson<{ latest: FlowerQuotes }>(rollbackRes)).latest;
  assert.equal(rolled.version, 3);
  assert.ok(rolled.updatedAt > healed.updatedAt);
  // Strict validation of all 10 buckets must pass without error.
  assert.doesNotThrow(() => validateQuoteBuckets(rolled.buckets));
  // Valid <=18-char legacy line is preserved while 19-char line is stripped; empty buckets receive safe defaults.
  assert.deepEqual(rolled.buckets.URGENT_DDL, ["还有{ddlCount}项待办先挑最快的"]);
  assert.equal(Object.keys(rolled.buckets).length, 10);
  assert.ok(rolled.buckets.IN_CLASS.length > 0);
  assert.ok(rolled.buckets.UPCOMING_SOON.length > 0);
  assert.ok(rolled.buckets.UPCOMING_LATER.length > 0);
});

test("provider secrets require an allowed official HTTPS origin; partial edits cannot mix providers", async () => {
  const deepseek = "https://api.deepseek.com";
  const env = makeEnv({
    LLM_BASE_URL: deepseek + "/v1", DEEPSEEK_API_KEY: "test-deepseek",
    GEMINI_API_KEY: "test-gemini", GEMINI_PROXY_KEY: "test-proxy",
  });
  const config = readConfig(env);
  const resolve = (provider: "deepseek" | "gemini", url: string) =>
    resolveProviderApiKey(env, config, provider, url);
  assert.equal((await resolve("deepseek", deepseek + ":443/v1")).apiKey, "test-deepseek");
  assert.equal((await resolve("gemini", GEMINI_OFFICIAL_ORIGIN)).apiKey, "test-gemini");
  for (const url of [deepseek, GEMINI_RELAY_ORIGIN, "https://example.org", "invalid"]) {
    assert.equal((await resolve("gemini", url)).source, "none");
  }
  for (const url of [GEMINI_OFFICIAL_ORIGIN, GEMINI_RELAY_ORIGIN, deepseek + ":444", "http://api.deepseek.com"]) {
    assert.equal((await resolve("deepseek", url)).source, "none");
  }
  const restricted = { ...config, allowedLlmOrigins: [deepseek] };
  assert.equal((await resolveProviderApiKey(env, restricted, "gemini", GEMINI_OFFICIAL_ORIGIN)).source, "none");
  for (const body of [{ provider: "gemini" }, { provider: "deepseek", baseUrl: GEMINI_RELAY_ORIGIN }]) {
    const response = await fetchWorker(jsonRequest("/admin/api/prompt", "PUT", body, authHeaders(env)), env);
    assert.equal(response.status, 400);
  }
  assert.equal(env.FLOWER_KV.raw(KEY_PROMPT), undefined);
});

test("KV keys stay pinned across edits and deletion; a legacy key cannot migrate to a relay", async () => {
  const env = makeEnv({
    LLM_BASE_URL: "https://llm.example/v1",
    ALLOWED_LLM_ORIGINS: ["https://llm.example", "https://other.example", GEMINI_OFFICIAL_ORIGIN, GEMINI_RELAY_ORIGIN].join(","),
  });
  const config = readConfig(env);
  const resolve = (provider: "custom" | "gemini", url: string) =>
    resolveProviderApiKey(env, config, provider, url);
  const old = await encryptSecretPayload(JSON.stringify({ gemini: "legacy", custom: "unbound" }), env.ADMIN_TOKEN!);
  await env.FLOWER_KV.put(KEY_PROVIDER_KEYS, JSON.stringify(old));
  assert.equal((await resolve("gemini", GEMINI_OFFICIAL_ORIGIN)).apiKey, "legacy");
  assert.equal((await resolve("gemini", GEMINI_RELAY_ORIGIN)).source, "none");
  assert.equal((await resolve("custom", "https://other.example")).source, "none");
  assert.equal((await resolve("custom", "https://llm.example")).source, "default_secret");
  assert.equal((await resolve("custom", "garbage")).source, "none");
  await writeStoredProviderKey(env, "gemini", "relay-only", GEMINI_RELAY_ORIGIN);
  await writeStoredProviderKey(env, "custom", "custom-only", "https://other.example/v1");
  assert.equal((await resolve("custom", "https://other.example/v2")).apiKey, "custom-only");
  assert.equal((await resolve("custom", "https://llm.example")).source, "default_secret");
  await deleteStoredProviderKey(env, "custom", "https://other.example/v1");
  assert.equal((await resolve("gemini", GEMINI_RELAY_ORIGIN)).apiKey, "relay-only");
  assert.equal((await resolve("gemini", GEMINI_OFFICIAL_ORIGIN)).source, "none");
  await assert.rejects(writeStoredProviderKey(env, "gemini", "invalid", "https://other.example"));
});

test("legacy custom key requests cannot overwrite or delete a different gateway's binding", async () => {
  const a = "https://default.example";
  const b = "https://active.example";
  const env = makeEnv({ LLM_BASE_URL: a, ALLOWED_LLM_ORIGINS: [a, b, GEMINI_OFFICIAL_ORIGIN].join(",") });
  const call = (method: string, body: object) =>
    fetchWorker(jsonRequest("/admin/api/provider-key", method, { provider: "custom", ...body }, authHeaders(env)), env);
  const prompt = await fetchWorker(jsonRequest("/admin/api/prompt", "PUT",
    { provider: "custom", baseUrl: b + "/v1" }, authHeaders(env)), env);
  assert.equal(prompt.status, 200);
  await writeStoredProviderKey(env, "gemini", "official-key");
  assert.equal((await call("PUT", { baseUrl: b, apiKey: "active-key" })).status, 200);
  const before = env.FLOWER_KV.raw(KEY_PROVIDER_KEYS);
  for (const baseUrl of [undefined, "  "]) {
    for (const method of ["PUT", "DELETE"]) {
      const response = await call(method, { baseUrl, ...(method === "PUT" ? { apiKey: "legacy" } : {}) });
      assert.equal(response.status, 400);
      assert.match(await response.text(), /刷新管理页/);
      assert.equal(env.FLOWER_KV.raw(KEY_PROVIDER_KEYS), before);
    }
  }
  assert.equal((await call("DELETE", { baseUrl: a })).status, 400);
  assert.equal(env.FLOWER_KV.raw(KEY_PROVIDER_KEYS), before);
  const config = readConfig(env);
  assert.equal((await resolveProviderApiKey(env, config, "custom", a)).source, "default_secret");
  assert.equal((await resolveProviderApiKey(env, config, "custom", b)).apiKey, "active-key");
  assert.equal((await call("DELETE", { baseUrl: b + "/v2" })).status, 200);
  assert.equal((await resolveProviderApiKey(env, config, "custom", b)).source, "none");
  assert.equal((await resolveProviderApiKey(env, config, "gemini", GEMINI_OFFICIAL_ORIGIN)).apiKey, "official-key");
});

test("saving one provider does not erase a locked or damaged key store", async () => {
  const env = makeEnv();
  await writeStoredProviderKey(env, "deepseek", "existing-key");
  const before = env.FLOWER_KV.raw(KEY_PROVIDER_KEYS);
  await assert.rejects(writeStoredProviderKey(
    { ...env, ADMIN_TOKEN: "rotated-token" }, "gemini", "replacement-key",
  ));
  assert.equal(env.FLOWER_KV.raw(KEY_PROVIDER_KEYS), before);
  await env.FLOWER_KV.put(KEY_PROVIDER_KEYS, "invalid-json");
  await assert.rejects(writeStoredProviderKey(env, "gemini", "replacement-key"));
  assert.equal(env.FLOWER_KV.raw(KEY_PROVIDER_KEYS), "invalid-json");
});

test("deleting one provider does not erase an unreadable key store", async () => {
  const env = makeEnv();
  await writeStoredProviderKey(env, "deepseek", "other-key");
  await writeStoredProviderKey(env, "custom", "custom-key", "https://llm.example");
  const before = env.FLOWER_KV.raw(KEY_PROVIDER_KEYS);
  for (const adminToken of [undefined, "rotated-token"]) {
    await assert.rejects(deleteStoredProviderKey(
      { ...env, ADMIN_TOKEN: adminToken }, "custom", "https://llm.example",
    ));
    assert.equal(env.FLOWER_KV.raw(KEY_PROVIDER_KEYS), before);
  }
});

test("configured external gateway keeps its default API_KEY and wire format without inheriting official secrets", async () => {
  const env = makeEnv({
    LLM_PROVIDER: "gemini", LLM_BASE_URL: "https://gateway.example/v1beta",
    API_KEY: "gateway-only", GEMINI_API_KEY: "google-only", GEMINI_PROXY_KEY: "proxy-only",
  });
  const config = readConfig(env);
  assert.equal((await resolveProviderApiKey(env, config, "gemini", "https://gateway.example/v1")).apiKey, "gateway-only");
  assert.equal((await resolveProviderApiKey(env, config, "gemini", GEMINI_OFFICIAL_ORIGIN)).apiKey, "google-only");
  assert.equal((await resolveProviderApiKey(env, config, "gemini", GEMINI_RELAY_ORIGIN)).source, "none");
  const response = await fetchWorker(jsonRequest("/admin/api/prompt", "PUT",
    { baseUrl: "https://gateway.example/v1beta/openai" }, authHeaders(env)), env);
  assert.equal(response.status, 200);
  assert.equal((await readJson<{ prompt: { provider: string } }>(response)).prompt.provider, "gemini");
});

test("relay needs its own explicit key binding; redirect never forwards either key", async (t) => {
  const env = makeEnv({ GEMINI_API_KEY: "official-only", GEMINI_PROXY_KEY: "relay-proxy" });
  const baseUrl = GEMINI_RELAY_ORIGIN + "/v1beta/openai";
  const put = (path: string, body: object) => fetchWorker(jsonRequest("/admin/api/" + path, "PUT", body, authHeaders(env)), env);
  const generate = () => fetchWorker(jsonRequest("/admin/api/generate", "POST",
    { publish: false, date: "2026-12-12", perBucket: 5 }, authHeaders(env)), env);
  const calls: Array<{ url: string; headers: Headers; redirect?: RequestRedirect }> = [];
  t.mock.method(globalThis, "fetch", async (input: RequestInfo | URL, init?: RequestInit) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    calls.push({ url: String(input), headers: new Headers(init?.headers), redirect: init?.redirect });
    return new Response(null, { status: 307, headers: { Location: GEMINI_OFFICIAL_ORIGIN } });
  });
  assert.equal((await put("prompt", { provider: "gemini", baseUrl })).status, 200);
  assert.equal((await put("provider-key", { provider: "gemini", apiKey: "legacy-client" })).status, 200);
  assert.equal((await generate()).status, 503);
  assert.equal(calls.length, 0);
  const state = await fetchWorker(request("/admin/api/state", { headers: authHeaders(env) }), env);
  const { config } = await readJson<{ config: { providerKeysWarning: string; secrets: { apiKeyConfigured: boolean } } }>(state);
  assert.equal(config.secrets.apiKeyConfigured, false);
  assert.match(config.providerKeysWarning, /重新保存/);
  assert.equal((await put("provider-key", { provider: "gemini", baseUrl, apiKey: "relay-only" })).status, 200);
  assert.equal((await generate()).status, 502);
  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, baseUrl + "/chat/completions");
  assert.equal(calls[0].headers.get("authorization"), "Bearer relay-only");
  assert.equal(calls[0].headers.get("x-proxy-key"), "relay-proxy");
  assert.equal(calls[0].redirect, "manual");
  assert.equal((await put("prompt", { baseUrl: GEMINI_OFFICIAL_ORIGIN + "/v1beta/openai" })).status, 200);
  assert.equal((await generate()).status, 502);
  assert.equal(calls.length, 2);
  assert.equal(calls[1].headers.get("authorization"), "Bearer official-only");
  assert.equal(calls[1].headers.get("x-proxy-key"), null);
});

test("provider presets, encrypted per-provider API keys, and cross-provider key isolation", async () => {
  const env = makeEnv({
    LLM_BASE_URL: "https://api.deepseek.com/v1",
    LLM_MODEL: "deepseek-flash",
    API_KEY: "sk-deepseek-env-SECRET-1111",
  });

  // Switch provider to Gemini without setting a Gemini key.
  const saveGemini = await fetchWorker(
    jsonRequest(
      "/admin/api/prompt",
      "PUT",
      {
        provider: "gemini",
        baseUrl: "https://generativelanguage.googleapis.com/v1beta/openai",
        model: "gemini-3-flash",
        thinkingEnabled: true,
        reasoningEffort: "high",
        includeThoughts: true,
        maxTokens: 24576,
        timeoutMs: 120000,
      },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(saveGemini.status, 200);

  // Must NOT send DeepSeek's API_KEY to Gemini!
  let calledFetch = false;
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => {
    calledFetch = true;
    return llmResponse(makeBuckets(5));
  };
  try {
    const missingKey = await fetchWorker(
      jsonRequest(
        "/admin/api/generate",
        "POST",
        { publish: false, date: "2026-12-12", perBucket: 5 },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(missingKey.status, 503);
    assert.equal(calledFetch, false);
  } finally {
    globalThis.fetch = originalFetch;
  }

  // Save Gemini API key via admin API: must be AES-GCM encrypted in KV, never plaintext.
  const geminiSecret = "AIza-gemini-test-SECRET-9999";
  const putKey = await fetchWorker(
    jsonRequest(
      "/admin/api/provider-key",
      "PUT",
      { provider: "gemini", apiKey: geminiSecret },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(putKey.status, 200);
  const putKeyText = await putKey.text();
  assert.equal(putKeyText.includes(geminiSecret), false);
  const rawKv = env.FLOWER_KV.raw(KEY_PROVIDER_KEYS) ?? "";
  assert.ok(rawKv.length > 0);
  assert.equal(rawKv.includes(geminiSecret), false);

  // Now generate with Gemini: verify Authorization uses the encrypted Gemini key & payload uses thinking_config.
  let seenAuth = "";
  let seenUrl = "";
  let seenBody: Record<string, unknown> | null = null;
  globalThis.fetch = async (input, init) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    seenUrl = String(input);
    seenAuth = new Headers(init?.headers).get("authorization") ?? "";
    seenBody = JSON.parse(String(init?.body));
    return new Response(
      JSON.stringify({
        choices: [
          {
            message: {
              content: `<thought>用周深歌词意象写短句</thought>\n${JSON.stringify({ buckets: makeBuckets(5) })}`,
            },
            finish_reason: "stop",
          },
        ],
      }),
      { status: 200, headers: { "Content-Type": "application/json" } },
    );
  };
  try {
    const gen = await fetchWorker(
      jsonRequest(
        "/admin/api/generate",
        "POST",
        { publish: false, date: "2026-12-12", perBucket: 5 },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(gen.status, 200);
    const genBody = await readJson<{
      ok: boolean;
      reasoningContent: string;
      run: { provider: string; thinkingEnabled: boolean; reasoningEffort: string };
    }>(gen);
    assert.equal(genBody.ok, true);
    assert.equal(genBody.reasoningContent, "用周深歌词意象写短句");
    assert.equal(genBody.run.provider, "gemini");
    assert.equal(genBody.run.thinkingEnabled, true);
    assert.equal(genBody.run.reasoningEffort, "high");
    assert.equal(
      seenUrl,
      "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
    );
    assert.equal(seenAuth, `Bearer ${geminiSecret}`);
    assert.equal((seenBody as Record<string, unknown> | null)?.max_tokens, 24576);
    assert.equal((seenBody as Record<string, unknown> | null)?.google, undefined);
    assert.deepEqual((seenBody as Record<string, unknown> | null)?.extra_body, {
      google: {
        thinking_config: {
          include_thoughts: true,
          thinking_level: "high",
        },
      },
    });
  } finally {
    globalThis.fetch = originalFetch;
  }

  // Delete KV key for Gemini and verify status returns to none.
  const delKey = await fetchWorker(
    jsonRequest(
      "/admin/api/provider-key",
      "DELETE",
      { provider: "gemini" },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(delKey.status, 200);
  const delBody = await readJson<{
    providerKeys: Record<string, { configured: boolean; source: string }>;
  }>(delKey);
  assert.equal(delBody.providerKeys.gemini.configured, false);
  assert.equal(delBody.providerKeys.deepseek.configured, true);
});

test("admin state includes cached weather summary in context.promptText without network calls", async () => {
  const env = makeEnv();
  const { beijingDate } = await import("../src/quotes.ts");
  const { KEY_WEATHER_HISTORY } = await import("../src/weather.ts");
  const today = beijingDate();
  await env.FLOWER_KV.put(
    KEY_WEATHER_HISTORY,
    JSON.stringify({
      [today]: {
        date: today,
        source: "qweather",
        tempMin: -9,
        tempMax: 0,
        textDay: "晴",
        textNight: "晴",
        precipMm: 0,
        windScale: "1-3",
        fetchedAt: new Date().toISOString(),
      },
    }),
  );

  const res = await fetchWorker(
    request("/admin/api/state", { headers: authHeaders(env) }),
    env,
  );
  assert.equal(res.status, 200);
  const body = await readJson<{
    context: { date: string; promptText: string };
  }>(res);
  assert.equal(body.context.date, today);
  assert.match(body.context.promptText, /天气参考/);
  assert.match(body.context.promptText, /今日：晴/);
});

test("Gemini defaults to gemini-4-neon, exposes 4-char keyPrefix, and admin page disables autofill", async () => {
  const env = makeEnv({
    DEEPSEEK_API_KEY: "sk-deepseek-env-SECRET-1111",
    LLM_TIMEOUT_MS: undefined,
  });
  const geminiSecret = "AIzaSyTestKey1234567890";
  const putRes = await fetchWorker(
    jsonRequest(
      "/admin/api/provider-key",
      "PUT",
      { provider: "gemini", apiKey: geminiSecret },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(putRes.status, 200);
  const putBody = await readJson<{
    providerKeys: Record<string, { configured: boolean; keyPrefix?: string }>;
  }>(putRes);
  assert.equal(putBody.providerKeys.gemini.keyPrefix, "AIza••••");
  assert.equal(putBody.providerKeys.deepseek.keyPrefix, "sk-d••••");

  const promptRes = await fetchWorker(
    request("/admin/api/prompt", { headers: authHeaders(env) }),
    env,
  );
  assert.equal(promptRes.status, 200);
  const promptBody = await readJson<{
    presets: Array<{ id: string; defaultModel: string; defaultIncludeThoughts: boolean }>;
    envDefaults: { timeoutMs: number };
    providerKeys: Record<string, { keyPrefix?: string }>;
  }>(promptRes);
  const geminiPreset = promptBody.presets.find((item) => item.id === "gemini");
  assert.equal(geminiPreset?.defaultModel, "gemini-4-neon");
  assert.equal(geminiPreset?.defaultIncludeThoughts, true);
  assert.equal(promptBody.envDefaults.timeoutMs, 600_000);
  assert.equal(promptBody.providerKeys.gemini.keyPrefix, "AIza••••");

  const htmlRes = await fetchWorker(request("/admin"), env);
  assert.equal(htmlRes.status, 200);
  const html = await htmlRes.text();
  assert.match(html, /id="providerApiKey"[^>]*type="text"/);
  assert.match(html, /id="providerApiKey"[^>]*data-1p-ignore="true"/);
  assert.match(html, /id="model"[^>]*data-1p-ignore="true"/);
  assert.match(html, /id="providerApiKey"[^>]*readonly/);
  assert.match(html, /gemini-4-neon/);
});

test("admin regenerate-stream emits SSE status, reasoning, content and done events", async () => {
  const env = makeEnv({ QUOTES_PER_BUCKET: "5" });
  const originalFetch = globalThis.fetch;
  const encoder = new TextEncoder();
  const payloadStr = JSON.stringify({ buckets: makeBuckets(5) });
  globalThis.fetch = async (input) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    const stream = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(
          encoder.encode(
            'data: {"choices":[{"delta":{"reasoning_content":"流式思考中"}}]}\n\n',
          ),
        );
        controller.enqueue(
          encoder.encode(
            `data: {"choices":[{"delta":{"content":${JSON.stringify(payloadStr)}},"finish_reason":"stop"}]}\n\n`,
          ),
        );
        controller.enqueue(encoder.encode("data: [DONE]\n\n"));
        controller.close();
      },
    });
    return new Response(stream, {
      status: 200,
      headers: { "Content-Type": "text/event-stream" },
    });
  };

  try {
    const res = await fetchWorker(
      jsonRequest(
        "/admin/api/regenerate-stream",
        "POST",
        { date: "2026-12-14", publish: false, perBucket: 5 },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(res.status, 200);
    assert.match(res.headers.get("content-type") ?? "", /text\/event-stream/);
    const bodyText = await res.text();
    assert.match(bodyText, /event: status/);
    assert.match(bodyText, /event: reasoning/);
    assert.match(bodyText, /流式思考中/);
    assert.match(bodyText, /event: content/);
    assert.match(bodyText, /event: done/);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("cron automated generation retries after llm_timeout and succeeds", async () => {
  const env = makeEnv({ QUOTES_PER_BUCKET: "5" });
  const originalFetch = globalThis.fetch;
  let llmCalls = 0;
  globalThis.fetch = async (input) => {
    if (isWeatherRequest(input)) return weatherDownResponse();
    llmCalls += 1;
    if (llmCalls === 1) {
      throw new DOMException("Aborted", "AbortError");
    }
    return llmResponse(makeBuckets(5));
  };

  try {
    const { runGeneration } = await import("../src/generation.ts");
    const outcome = await runGeneration(env, {
      trigger: "cron",
      publish: true,
      date: "2026-12-14",
      perBucket: 5,
      retryDelayMs: 0,
    });
    assert.equal(llmCalls, 2);
    assert.equal(outcome.run.ok, true);
    assert.ok(outcome.published);
  } finally {
    globalThis.fetch = originalFetch;
  }
});
