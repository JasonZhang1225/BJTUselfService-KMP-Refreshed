import test from "node:test";
import assert from "node:assert/strict";

import worker from "../src/index.ts";
import { renderAdminPage } from "../src/adminPage.ts";
import { buildFlowerQuotes } from "../src/quotes.ts";
import {
  KEY_DRAFT,
  KEY_LAST_RUN,
  KEY_LATEST,
  KEY_PREVIOUS,
  KEY_PROMPT,
} from "../src/store.ts";
import type { Env, FlowerQuotes } from "../src/types.ts";
import {
  authHeaders,
  jsonRequest,
  llmRawResponse,
  llmResponse,
  makeBuckets,
  makeCtx,
  makeEnv,
  readJson,
  request,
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
      request("/api/v1/quotes/latest"),
      env,
    );
    assert.equal(response.status, 200);
    assert.equal(response.headers.get("access-control-allow-origin"), "*");
    assert.match(response.headers.get("cache-control") ?? "", /max-age=60/);
    assert.ok(response.headers.get("etag"));
    assert.equal(response.headers.get("x-content-type-options"), "nosniff");

    const body = await readJson<FlowerQuotes>(response);
    assert.deepEqual(Object.keys(body), ["version", "date", "updatedAt", "buckets"]);
    assert.equal(body.version, 1);
    assert.equal(body.date, "2026-12-11");
    assert.equal(body.updatedAt, 1_766_000_000_000);
    assert.deepEqual(Object.keys(body.buckets), [
      "URGENT_DDL",
      "LATE_NIGHT",
      "FRIDAY_FINISHED",
      "FINISHED_HEAVY_DAY",
      "FINISHED_TODAY",
      "FREE_WEEKDAY",
      "FREE_WEEKEND",
    ]);
    const serialized = JSON.stringify(body);
    assert.equal(serialized.includes("sk-test-SECRET-123456"), false);
    assert.equal(serialized.includes("admin-test-SECRET-7890"), false);
    assert.equal(calls, 0);

    const etag = response.headers.get("etag") as string;
    const cached = await fetchWorker(
      request("/api/v1/quotes/latest", {
        headers: { "If-None-Match": etag },
      }),
      env,
    );
    assert.equal(cached.status, 304);
    assert.equal(await cached.text(), "");

    const head = await fetchWorker(
      request("/api/v1/quotes/latest", { method: "HEAD" }),
      env,
    );
    assert.equal(head.status, 200);
    assert.equal(await head.text(), "");

    const options = await fetchWorker(
      request("/api/v1/quotes/latest", { method: "OPTIONS" }),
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

test("manual publish keeps version 1 and stores a rollback copy", async () => {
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
  assert.equal(firstBody.latest.version, 1);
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
  assert.equal(secondBody.latest.version, 1);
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
  globalThis.fetch = async (_input, init) => {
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
    assert.equal(body.published.version, 1);
    assert.equal(body.run.ok, true);
    assert.equal(body.run.totalQuotes, 35);
    assert.equal(body.usage.totalTokens, 300);
    assert.ok(env.FLOWER_KV.raw(KEY_LATEST));
    assert.ok(env.FLOWER_KV.raw(KEY_DRAFT));
    assert.ok(env.FLOWER_KV.raw(KEY_LAST_RUN));
    const stored = Array.from(env.FLOWER_KV.store.values()).join("\n");
    assert.equal(stored.includes("sk-test-SECRET-123456"), false);
    assert.equal(stored.includes("admin-test-SECRET-7890"), false);

    const headers = new Headers(seenInit?.headers);
    assert.equal(headers.get("authorization"), "Bearer sk-test-SECRET-123456");
    const requestBody = JSON.parse(String(seenInit?.body));
    assert.equal(requestBody.model, "test-model");
    assert.equal(requestBody.messages.length, 2);
    assert.match(requestBody.messages[1].content, /2026-12-11/);
    assert.match(requestBody.messages[1].content, /5 句/);

    const publicBody = await readJson<FlowerQuotes>(
      await fetchWorker(request("/api/v1/quotes/latest"), env),
    );
    assert.equal(publicBody.version, 1);
    assert.equal(publicBody.buckets.URGENT_DDL.length, 5);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("generation preview can be published separately", async () => {
  const env = makeEnv();
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => llmResponse(makeBuckets(5));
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

    const published = await fetchWorker(
      jsonRequest(
        "/admin/api/publish",
        "POST",
        { draft: true },
        authHeaders(env),
      ),
      env,
    );
    assert.equal(published.status, 200);
    const publishedBody = await readJson<{ latest: FlowerQuotes }>(published);
    assert.equal(publishedBody.latest.version, 1);
    assert.equal(publishedBody.latest.date, "2026-12-11");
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
  globalThis.fetch = async () => {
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
  globalThis.fetch = async () => llmResponse(makeBuckets(5));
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
  assert.equal(body.latest.version, 1);
  assert.equal(body.latest.date, "2026-12-11");
  assert.ok(body.latest.updatedAt > second.updatedAt);
  assert.match(body.latest.buckets.FREE_WEEKDAY[0], /回滚目标/);
  assert.ok(first.updatedAt < body.latest.updatedAt);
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
  assert.match(body, /小花台词池/);
});
