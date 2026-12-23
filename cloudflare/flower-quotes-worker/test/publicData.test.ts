import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

import worker from "../src/index.ts";
import { renderAdminPage } from "../src/adminPage.ts";
import {
  PUBLIC_DATA_KV_KEY,
  PUBLIC_DATA_PATH,
  PUBLIC_DATA_THEME_DECORATIONS,
} from "../src/publicData.ts";
import { buildFlowerQuotes } from "../src/quotes.ts";
import { etagFor } from "../src/security.ts";
import {
  KEY_CORPUS,
  KEY_LATEST,
  KEY_PROMPT,
} from "../src/store.ts";
import type { Env, FlowerQuotes, FlowerQuotesV1 } from "../src/types.ts";
import {
  authHeaders,
  jsonRequest,
  makeBuckets,
  makeCtx,
  makeEnv,
  readJson,
  request,
} from "./helpers.ts";

async function fetchWorker(req: Request, env: Env): Promise<Response> {
  return worker.fetch(req, env, makeCtx());
}

function fixturePublicDataInput() {
  const raw = readFileSync(
    new URL("../../public-data-worker/config/public-data.v1.json", import.meta.url),
    "utf-8",
  );
  const parsed = JSON.parse(raw) as Record<string, unknown>;
  return {
    origin: parsed.origin,
    announcements: parsed.announcements,
    holidays: parsed.holidays,
    activities: parsed.activities,
  };
}

function validInput(overrides: Record<string, unknown> = {}) {
  return {
    origin: "community",
    announcements: [
      {
        id: "ann-1",
        title: "示例公告",
        body: "第一行\n第二行",
        publishedAt: "2026-12-16T09:00:00+08:00",
        expiresAt: "2027-01-10",
        url: "https://example.invalid/notices/1",
      },
    ],
    holidays: [
      {
        date: "2027-01-01",
        name: "元旦",
        kind: "holiday",
        note: "示例说明",
      },
    ],
    activities: [
      {
        id: "christmas-2026",
        announcement: "圣诞快乐！愿这个冬天有热饮、好梦和如期而至的好消息。",
        startsAt: "2026-12-18T00:00:00+08:00",
        endsAt: "2026-12-28T00:00:00+08:00",
        priority: 20,
        themeId: "christmas",
        decorationId: "snowflake",
      },
      {
        id: "changjinhu-2026",
        announcement: "铭记长津湖，致敬最可爱的人。愿山河无恙，吾辈自强。",
        startsAt: "2026-12-18T00:00:00+08:00",
        endsAt: "2026-12-28T00:00:00+08:00",
        priority: 10,
        themeId: "changjinhu",
        decorationId: "snow_mountain",
      },
    ],
    ...overrides,
  };
}

async function publishValid(env: Env, overrides: Record<string, unknown> = {}) {
  const response = await fetchWorker(
    jsonRequest(
      "/admin/api/public-data",
      "PUT",
      validInput(overrides),
      authHeaders(env),
    ),
    env,
  );
  assert.equal(response.status, 200);
  return readJson<{ ok: boolean; payload: Record<string, unknown> }>(response);
}

test("v3 public data returns 503 when unpublished without touching network or model", async () => {
  const env = makeEnv();
  const originalFetch = globalThis.fetch;
  let calls = 0;
  globalThis.fetch = async () => {
    calls += 1;
    throw new Error("public data endpoint must not call fetch");
  };
  try {
    const response = await fetchWorker(request(PUBLIC_DATA_PATH), env);
    assert.equal(response.status, 503);
    assert.equal(response.headers.get("access-control-allow-origin"), "*");
    assert.equal(response.headers.get("cache-control"), "no-store");
    const body = await readJson<Record<string, unknown>>(response);
    assert.deepEqual(Object.keys(body).sort(), ["error", "message", "ok"]);
    assert.equal(body.error, "public_data_unavailable");
    assert.equal(body.ok, false);
    assert.equal(calls, 0);

    const head = await fetchWorker(
      request(PUBLIC_DATA_PATH, { method: "HEAD" }),
      env,
    );
    assert.equal(head.status, 503);
    assert.equal(head.headers.get("access-control-allow-origin"), "*");
    assert.equal(await head.text(), "");
    assert.equal(calls, 0);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("admin public-data API enforces ADMIN_TOKEN bearer auth", async () => {
  const env = makeEnv();
  const unauthorized = await fetchWorker(
    request("/admin/api/public-data"),
    env,
  );
  assert.equal(unauthorized.status, 401);
  assert.equal(
    unauthorized.headers.get("www-authenticate"),
    'Bearer realm="admin"',
  );
  const wrong = await fetchWorker(
    request("/admin/api/public-data", {
      headers: { Authorization: "Bearer wrong-token" },
    }),
    env,
  );
  assert.equal(wrong.status, 401);
  const queryToken = await fetchWorker(
    request("/admin/api/public-data?token=" + env.ADMIN_TOKEN),
    env,
  );
  assert.equal(queryToken.status, 401);

  const putWithoutAuth = await fetchWorker(
    jsonRequest("/admin/api/public-data", "PUT", validInput()),
    env,
  );
  assert.equal(putWithoutAuth.status, 401);
  const deleteWithoutAuth = await fetchWorker(
    request("/admin/api/public-data", { method: "DELETE" }),
    env,
  );
  assert.equal(deleteWithoutAuth.status, 401);
  assert.equal(env.FLOWER_KV.raw(PUBLIC_DATA_KV_KEY), undefined);

  const authorized = await fetchWorker(
    request("/admin/api/public-data", { headers: authHeaders(env) }),
    env,
  );
  assert.equal(authorized.status, 200);
  const body = await readJson<{ ok: boolean; payload: null; path: string }>(authorized);
  assert.equal(body.ok, true);
  assert.equal(body.payload, null);
  assert.equal(body.path, PUBLIC_DATA_PATH);
});

test("admin publish stores config:public-data and preserves every existing KV key", async () => {
  const env = makeEnv();
  const quotesPayload = buildFlowerQuotes(makeBuckets(1), "2026-12-18", 1_766_000_000_000, {
    corpusUsed: ["语料A"],
    model: "gemini-4-neon",
  });
  await env.FLOWER_KV.put(KEY_LATEST, JSON.stringify(quotesPayload));
  await env.FLOWER_KV.put(KEY_PROMPT, JSON.stringify({ systemPrompt: "s", userPrompt: "u" }));
  await env.FLOWER_KV.put(KEY_CORPUS, JSON.stringify([{ id: "c1" }]));
  const before = new Map(env.FLOWER_KV.store);

  const response = await fetchWorker(
    jsonRequest(
      "/admin/api/public-data",
      "PUT",
      fixturePublicDataInput(),
      authHeaders(env),
    ),
    env,
  );
  assert.equal(response.status, 200);
  const body = await readJson<{ ok: boolean; payload: Record<string, unknown>; path: string }>(response);
  assert.equal(body.ok, true);
  assert.equal(body.path, PUBLIC_DATA_PATH);
  const payload = body.payload as unknown as {
    version: number;
    updatedAt: number;
    revision: string;
    origin: string;
    announcements: Array<Record<string, unknown>>;
    holidays: Array<Record<string, unknown>>;
    activities: Array<Record<string, unknown>>;
  };
  assert.equal(payload.version, 1);
  assert.equal(typeof payload.updatedAt, "number");
  assert.ok(payload.updatedAt > 0);
  assert.equal(payload.revision, `public-data-${payload.updatedAt}`);
  assert.equal(payload.origin, "community");
  assert.equal(payload.announcements.length, 2);
  assert.equal(payload.holidays.length, 4);
  assert.deepEqual(payload.activities.map((item) => item.id), [
    "christmas-2026-test",
    "changjinhu-2026-test",
  ]);
  assert.deepEqual(Object.keys(payload.activities[0]), [
    "id",
    "announcement",
    "startsAt",
    "endsAt",
    "priority",
    "themeId",
    "decorationId",
  ]);
  assert.equal(env.FLOWER_KV.raw(PUBLIC_DATA_KV_KEY), JSON.stringify(payload));

  for (const [key, value] of before) {
    assert.equal(env.FLOWER_KV.raw(key), value, `已有 KV key 不应被改动：${key}`);
  }
  assert.equal(env.FLOWER_KV.store.size, before.size + 1);

  const adminGet = await fetchWorker(
    request("/admin/api/public-data", { headers: authHeaders(env) }),
    env,
  );
  assert.equal(adminGet.status, 200);
  const adminGetBody = await readJson<{ payload: typeof payload }>(adminGet);
  assert.deepEqual(adminGetBody.payload, payload);

  const state = await fetchWorker(
    request("/admin/api/state", { headers: authHeaders(env) }),
    env,
  );
  assert.equal(state.status, 200);
  const stateBody = await readJson<{
    publicData: {
      published: boolean;
      path: string;
      updatedAt: number;
      revision: string;
      origin: string;
      announcements: number;
      holidays: number;
      activities: number;
      activityList: Array<Record<string, unknown>>;
    } | null;
    publicDataError: string | null;
    publicDataPath: string;
  }>(state);
  assert.equal(stateBody.publicDataError, null);
  assert.equal(stateBody.publicDataPath, PUBLIC_DATA_PATH);
  assert.ok(stateBody.publicData);
  assert.equal(stateBody.publicData!.published, true);
  assert.equal(stateBody.publicData!.path, PUBLIC_DATA_PATH);
  assert.equal(stateBody.publicData!.updatedAt, payload.updatedAt);
  assert.equal(stateBody.publicData!.revision, payload.revision);
  assert.equal(stateBody.publicData!.announcements, 2);
  assert.equal(stateBody.publicData!.holidays, 4);
  assert.equal(stateBody.publicData!.activities, 2);
  assert.deepEqual(
    stateBody.publicData!.activityList.map((item) => [item.id, item.themeId, item.decorationId, item.priority]),
    [
      ["christmas-2026-test", "christmas", "snowflake", 20],
      ["changjinhu-2026-test", "changjinhu", "snow_mountain", 10],
    ],
  );
});

test("v3 response exposes exact contract, strong ETag, 304, HEAD, OPTIONS and method rules", async () => {
  const env = makeEnv();
  const published = await publishValid(env);
  const response = await fetchWorker(request(PUBLIC_DATA_PATH), env);
  assert.equal(response.status, 200);
  assert.equal(response.headers.get("access-control-allow-origin"), "*");
  assert.equal(
    response.headers.get("access-control-allow-methods"),
    "GET, HEAD, OPTIONS",
  );
  assert.equal(
    response.headers.get("cache-control"),
    "public, max-age=60, must-revalidate",
  );
  assert.equal(response.headers.get("content-language"), "zh-CN");
  assert.equal(response.headers.get("x-content-type-options"), "nosniff");
  assert.equal(response.headers.get("x-frame-options"), "DENY");
  assert.equal(response.headers.get("referrer-policy"), "no-referrer");
  const etag = response.headers.get("etag");
  assert.ok(etag && /^"[0-9a-f]{32}"$/.test(etag));
  assert.ok(response.headers.get("last-modified"));
  const text = await response.text();
  assert.equal(text, JSON.stringify(published.payload));
  assert.equal(etag, await etagFor(text));
  const body = JSON.parse(text);
  assert.deepEqual(Object.keys(body), [
    "version",
    "updatedAt",
    "revision",
    "origin",
    "announcements",
    "holidays",
    "activities",
  ]);
  assert.equal(body.version, 1);
  assert.equal(body.origin, "community");
  assert.equal(body.announcements[0].body, "第一行\n第二行");

  const notModified = await fetchWorker(
    request(PUBLIC_DATA_PATH, { headers: { "If-None-Match": etag! } }),
    env,
  );
  assert.equal(notModified.status, 304);
  assert.equal(notModified.headers.get("etag"), etag);
  assert.equal(notModified.headers.get("access-control-allow-origin"), "*");
  assert.equal(notModified.headers.get("cache-control"), "public, max-age=60, must-revalidate");
  assert.equal(await notModified.text(), "");

  const weakMatched = await fetchWorker(
    request(PUBLIC_DATA_PATH, { headers: { "If-None-Match": `W/${etag}, "other"` } }),
    env,
  );
  assert.equal(weakMatched.status, 304);
  const wildcard = await fetchWorker(
    request(PUBLIC_DATA_PATH, { headers: { "If-None-Match": "*" } }),
    env,
  );
  assert.equal(wildcard.status, 304);
  const stale = await fetchWorker(
    request(PUBLIC_DATA_PATH, { headers: { "If-None-Match": '"stale-etag"' } }),
    env,
  );
  assert.equal(stale.status, 200);
  assert.equal(await stale.text(), text);

  const head = await fetchWorker(request(PUBLIC_DATA_PATH, { method: "HEAD" }), env);
  assert.equal(head.status, 200);
  assert.equal(head.headers.get("etag"), etag);
  assert.equal(await head.text(), "");

  const options = await fetchWorker(request(PUBLIC_DATA_PATH, { method: "OPTIONS" }), env);
  assert.equal(options.status, 204);
  assert.equal(options.headers.get("access-control-allow-origin"), "*");
  assert.equal(options.headers.get("cache-control"), "no-store");
  assert.equal(await options.text(), "");

  for (const method of ["POST", "PUT", "DELETE", "PATCH"]) {
    const rejected = await fetchWorker(request(PUBLIC_DATA_PATH, { method }), env);
    assert.equal(rejected.status, 405);
    assert.equal(rejected.headers.get("allow"), "GET, HEAD, OPTIONS");
    assert.equal(rejected.headers.get("access-control-allow-origin"), "*");
    const rejectedBody = await readJson<{ error: string }>(rejected);
    assert.equal(rejectedBody.error, "method_not_allowed");
  }

  const slash = await fetchWorker(request(PUBLIC_DATA_PATH + "/"), env);
  assert.equal(slash.status, 200);
  const other = await fetchWorker(request(PUBLIC_DATA_PATH + ".other"), env);
  assert.equal(other.status, 404);
});

test("publishing again bumps updatedAt, rotates ETag and honors expectedUpdatedAt", async () => {
  const env = makeEnv();
  const first = await publishValid(env);
  const firstPayload = first.payload as unknown as { updatedAt: number; revision: string };
  const firstResponse = await fetchWorker(request(PUBLIC_DATA_PATH), env);
  const firstEtag = firstResponse.headers.get("etag");
  assert.ok(firstEtag);

  const second = await publishValid(env, {
    announcements: [{ id: "ann-2", title: "第二次发布" }],
    holidays: [],
    activities: [],
  });
  const secondPayload = second.payload as unknown as { updatedAt: number; revision: string };
  assert.ok(secondPayload.updatedAt > firstPayload.updatedAt);
  assert.notEqual(secondPayload.revision, firstPayload.revision);
  const secondResponse = await fetchWorker(
    request(PUBLIC_DATA_PATH, { headers: { "If-None-Match": firstEtag! } }),
    env,
  );
  assert.equal(secondResponse.status, 200);
  const secondEtag = secondResponse.headers.get("etag");
  assert.ok(secondEtag && secondEtag !== firstEtag);

  const conflict = await fetchWorker(
    jsonRequest(
      "/admin/api/public-data",
      "PUT",
      validInput({ expectedUpdatedAt: firstPayload.updatedAt }),
      authHeaders(env),
    ),
    env,
  );
  assert.equal(conflict.status, 409);
  const conflictBody = await readJson<{ error: string }>(conflict);
  assert.equal(conflictBody.error, "publish_conflict");
  const unchanged = await fetchWorker(request(PUBLIC_DATA_PATH), env);
  assert.equal(unchanged.headers.get("etag"), secondEtag);

  const createConflict = await fetchWorker(
    jsonRequest(
      "/admin/api/public-data",
      "PUT",
      validInput({ expectedUpdatedAt: 0 }),
      authHeaders(env),
    ),
    env,
  );
  assert.equal(createConflict.status, 409);

  const locked = await fetchWorker(
    jsonRequest(
      "/admin/api/public-data",
      "PUT",
      validInput({ expectedUpdatedAt: secondPayload.updatedAt }),
      authHeaders(env),
    ),
    env,
  );
  assert.equal(locked.status, 200);
  const lockedBody = await readJson<{ payload: { updatedAt: number } }>(locked);
  assert.ok(lockedBody.payload.updatedAt > secondPayload.updatedAt);

  for (const expectedUpdatedAt of ["0", -1, 1.5, null]) {
    const invalid = await fetchWorker(
      jsonRequest(
        "/admin/api/public-data",
        "PUT",
        validInput({ expectedUpdatedAt }),
        authHeaders(env),
      ),
      env,
    );
    if (expectedUpdatedAt === null) {
      // null is not a number: rejected by validation.
      assert.equal(invalid.status, 400);
    } else {
      assert.equal(invalid.status, 400);
    }
  }

  const fresh = makeEnv();
  const created = await fetchWorker(
    jsonRequest(
      "/admin/api/public-data",
      "PUT",
      validInput({ expectedUpdatedAt: 0 }),
      authHeaders(fresh),
    ),
    fresh,
  );
  assert.equal(created.status, 200);
});

test("v1 and v2 flower quote projections remain byte-identical with independent ETags after v3 publish", async () => {
  const env = makeEnv();
  const quotesPayload: FlowerQuotes = buildFlowerQuotes(
    makeBuckets(1),
    "2026-12-18",
    1_766_000_000_000,
    { corpusUsed: ["语料A"], model: "gemini-4-neon" },
  );
  await env.FLOWER_KV.put(KEY_LATEST, JSON.stringify(quotesPayload));

  const snapshot = async () => {
    const v2 = await fetchWorker(request("/v1/flower-quotes.json"), env);
    assert.equal(v2.status, 200);
    const v2Body = await v2.text();
    const v1 = await fetchWorker(request("/api/v1/quotes/latest"), env);
    assert.equal(v1.status, 200);
    const v1Body = await v1.text();
    return {
      v2Body,
      v2Etag: v2.headers.get("etag"),
      v2Cache: v2.headers.get("cache-control"),
      v1Body,
      v1Etag: v1.headers.get("etag"),
      v1Cache: v1.headers.get("cache-control"),
    };
  };

  const before = await snapshot();
  const v2Json = JSON.parse(before.v2Body) as FlowerQuotes;
  assert.equal(v2Json.version, 2);
  assert.equal("publicData" in v2Json, false);
  const v1Json = JSON.parse(before.v1Body) as FlowerQuotesV1;
  assert.equal(v1Json.version, 1);
  assert.deepEqual(Object.keys(v1Json), ["version", "date", "updatedAt", "buckets"]);
  assert.deepEqual(Object.keys(v1Json.buckets), [
    "URGENT_DDL",
    "LATE_NIGHT",
    "FRIDAY_FINISHED",
    "FINISHED_HEAVY_DAY",
    "FINISHED_TODAY",
    "FREE_WEEKDAY",
    "FREE_WEEKEND",
  ]);
  assert.equal(before.v2Cache, "public, max-age=60, must-revalidate");
  assert.equal(before.v1Cache, "public, max-age=60, must-revalidate");
  assert.notEqual(before.v2Etag, before.v1Etag);

  const published = await publishValid(env);
  const after = await snapshot();
  assert.equal(after.v2Body, before.v2Body);
  assert.equal(after.v1Body, before.v1Body);
  assert.equal(after.v2Etag, before.v2Etag);
  assert.equal(after.v1Etag, before.v1Etag);

  const v3 = await fetchWorker(request(PUBLIC_DATA_PATH), env);
  assert.equal(v3.status, 200);
  const v3Etag = v3.headers.get("etag");
  assert.notEqual(v3Etag, before.v1Etag);
  assert.notEqual(v3Etag, before.v2Etag);
  assert.equal(
    (await v3.text()),
    JSON.stringify(published.payload),
  );

  // Corrupt v3 KV must not affect the legacy v1/v2 endpoints.
  await env.FLOWER_KV.put(PUBLIC_DATA_KV_KEY, "{broken");
  const v1Still = await fetchWorker(request("/api/v1/quotes/latest"), env);
  const v2Still = await fetchWorker(request("/v1/flower-quotes.json"), env);
  assert.equal(v1Still.status, 200);
  assert.equal(await v1Still.text(), before.v1Body);
  assert.equal(v2Still.status, 200);
  assert.equal(await v2Still.text(), before.v2Body);
  const brokenV3 = await fetchWorker(request(PUBLIC_DATA_PATH), env);
  assert.equal(brokenV3.status, 503);
  const brokenText = await brokenV3.text();
  const brokenBody = JSON.parse(brokenText);
  assert.deepEqual(Object.keys(brokenBody).sort(), ["error", "message", "ok"]);
  assert.equal(brokenText.includes("broken"), false);
});

test("admin rejects malformed JSON and every invalid field while keeping the last valid payload", async () => {
  const env = makeEnv();
  const first = await publishValid(env);
  const rawBefore = env.FLOWER_KV.raw(PUBLIC_DATA_KV_KEY);
  const getBefore = await fetchWorker(request(PUBLIC_DATA_PATH), env);
  const etagBefore = getBefore.headers.get("etag");

  const malformed = await fetchWorker(
    request("/admin/api/public-data", {
      method: "PUT",
      headers: {
        "Content-Type": "application/json",
        ...authHeaders(env),
      },
      body: "{not-json",
    }),
    env,
  );
  assert.equal(malformed.status, 400);

  const badCases: Array<{ name: string; body: Record<string, unknown>; issuePath: string }> = [
    { name: "empty config", body: {}, issuePath: "" },
    { name: "unknown top-level key", body: validInput({ css: "body{}" }), issuePath: "css" },
    { name: "invalid origin", body: validInput({ origin: "school" }), issuePath: "origin" },
    { name: "announcements not array", body: validInput({ announcements: {} }), issuePath: "announcements" },
    {
      name: "announcement unknown field",
      body: validInput({ announcements: [{ ...validInput().announcements[0], html: "<b>x</b>" }] }),
      issuePath: "announcements[0].html",
    },
    {
      name: "announcement missing id",
      body: validInput({ announcements: [{ title: "无 id" }] }),
      issuePath: "announcements[0].id",
    },
    {
      name: "announcement duplicate id",
      body: validInput({
        announcements: [
          { id: "dup", title: "一" },
          { id: "dup", title: "二" },
        ],
      }),
      issuePath: "announcements[1].id",
    },
    {
      name: "announcement title too long",
      body: validInput({ announcements: [{ id: "a", title: "长".repeat(81) }] }),
      issuePath: "announcements[0].title",
    },
    {
      name: "announcement body too long",
      body: validInput({ announcements: [{ id: "a", title: "t", body: "字".repeat(601) }] }),
      issuePath: "announcements[0].body",
    },
    {
      name: "announcement control char",
      body: validInput({ announcements: [{ id: "a", title: "t", body: "bad\u0007" }] }),
      issuePath: "announcements[0].body",
    },
    {
      name: "announcement non-https url",
      body: validInput({ announcements: [{ id: "a", title: "t", url: "http://example.com" }] }),
      issuePath: "announcements[0].url",
    },
    {
      name: "announcement url with spaces",
      body: validInput({ announcements: [{ id: "a", title: "t", url: "https://example.com/a b" }] }),
      issuePath: "announcements[0].url",
    },
    {
      name: "announcement publishedAt too long",
      body: validInput({ announcements: [{ id: "a", title: "t", publishedAt: "x".repeat(41) }] }),
      issuePath: "announcements[0].publishedAt",
    },
    {
      name: "announcement pinned not boolean",
      body: validInput({ announcements: [{ ...validInput().announcements[0], pinned: "true" }] }),
      issuePath: "announcements[0].pinned",
    },
    {
      name: "announcement level not string",
      body: validInput({ announcements: [{ ...validInput().announcements[0], level: 3 }] }),
      issuePath: "announcements[0].level",
    },
    {
      name: "announcement level too long",
      body: validInput({ announcements: [{ ...validInput().announcements[0], level: "级".repeat(25) }] }),
      issuePath: "announcements[0].level",
    },
    {
      name: "announcement priority not integer",
      body: validInput({ announcements: [{ ...validInput().announcements[0], priority: 1.5 }] }),
      issuePath: "announcements[0].priority",
    },
    {
      name: "announcement priority out of int32",
      body: validInput({ announcements: [{ ...validInput().announcements[0], priority: 2_147_483_648 }] }),
      issuePath: "announcements[0].priority",
    },
    {
      name: "too many announcements",
      body: validInput({
        announcements: Array.from({ length: 31 }, (_, index) => ({ id: `a${index}`, title: "t" })),
      }),
      issuePath: "announcements",
    },
    {
      name: "holiday invalid calendar date",
      body: validInput({ holidays: [{ date: "2027-02-30", name: "无效" }] }),
      issuePath: "holidays[0].date",
    },
    {
      name: "holiday invalid format",
      body: validInput({ holidays: [{ date: "2027/01/01", name: "无效" }] }),
      issuePath: "holidays[0].date",
    },
    {
      name: "holiday unknown kind",
      body: validInput({ holidays: [{ date: "2027-01-01", name: "元旦", kind: "party" }] }),
      issuePath: "holidays[0].kind",
    },
    {
      name: "holiday unknown field",
      body: validInput({ holidays: [{ date: "2027-01-01", name: "元旦", color: "red" }] }),
      issuePath: "holidays[0].color",
    },
    {
      name: "holiday note too long",
      body: validInput({ holidays: [{ date: "2027-01-01", name: "元旦", note: "长".repeat(161) }] }),
      issuePath: "holidays[0].note",
    },
    {
      name: "too many holidays",
      body: validInput({
        holidays: Array.from({ length: 121 }, (_, index) => ({
          date: "2027-01-01",
          name: `假期${index}`,
        })),
      }),
      issuePath: "holidays",
    },
    {
      name: "activity missing timezone",
      body: validInput({ activities: [{ ...validInput().activities[0], startsAt: "2026-12-18T00:00:00" }] }),
      issuePath: "activities[0].startsAt",
    },
    {
      name: "activity endsAt missing timezone",
      body: validInput({ activities: [{ ...validInput().activities[0], endsAt: "2026-12-28T00:00:00" }] }),
      issuePath: "activities[0].endsAt",
    },
    {
      name: "activity endsAt before startsAt",
      body: validInput({ activities: [{ ...validInput().activities[0], endsAt: "2026-12-18T00:00:00+08:00" }] }),
      issuePath: "activities[0].endsAt",
    },
    {
      name: "activity unknown theme",
      body: validInput({ activities: [{ ...validInput().activities[0], themeId: "halloween", decorationId: "snowflake" }] }),
      issuePath: "activities[0].themeId",
    },
    {
      name: "activity mismatched decoration",
      body: validInput({ activities: [{ ...validInput().activities[0], decorationId: "snow_mountain" }] }),
      issuePath: "activities[0].decorationId",
    },
    {
      name: "activity unknown decoration",
      body: validInput({ activities: [{ ...validInput().activities[0], decorationId: "fireworks" }] }),
      issuePath: "activities[0].decorationId",
    },
    {
      name: "activity unknown extra field",
      body: validInput({ activities: [{ ...validInput().activities[0], css: "body{}" }] }),
      issuePath: "activities[0].css",
    },
    {
      name: "activity float priority",
      body: validInput({ activities: [{ ...validInput().activities[0], priority: 1.5 }] }),
      issuePath: "activities[0].priority",
    },
    {
      name: "activity out of int32 priority",
      body: validInput({ activities: [{ ...validInput().activities[0], priority: 2_147_483_648 }] }),
      issuePath: "activities[0].priority",
    },
    {
      name: "activity duplicate id",
      body: validInput({
        activities: [validInput().activities[0], { ...validInput().activities[1], id: "christmas-2026" }],
      }),
      issuePath: "activities[1].id",
    },
    {
      name: "activity announcement too long",
      body: validInput({
        activities: [{ ...validInput().activities[0], announcement: "字".repeat(241) }],
      }),
      issuePath: "activities[0].announcement",
    },
    {
      name: "activity time too long",
      body: validInput({
        activities: [{ ...validInput().activities[0], startsAt: "2026-12-18T00:00:00.123456789+08:00extra" }],
      }),
      issuePath: "activities[0].startsAt",
    },
    {
      name: "too many activities",
      body: validInput({
        activities: Array.from({ length: 13 }, (_, index) => ({
          ...validInput().activities[0],
          id: `activity-${index}`,
        })),
      }),
      issuePath: "activities",
    },
  ];

  for (const item of badCases) {
    const response = await fetchWorker(
      jsonRequest("/admin/api/public-data", "PUT", item.body, authHeaders(env)),
      env,
    );
    assert.equal(response.status, 400, item.name);
    const body = await readJson<{
      ok: boolean;
      error: string;
      details?: { issues?: Array<{ path: string; message: string }> };
    }>(response);
    assert.equal(body.ok, false, item.name);
    assert.equal(body.error, "validation_error", item.name);
    const issues = body.details?.issues ?? [];
    assert.ok(
      issues.some((issue) => issue.path === item.issuePath),
      `${item.name} 应包含 issue ${item.issuePath}；实际：${JSON.stringify(issues)}`,
    );
    assert.equal(env.FLOWER_KV.raw(PUBLIC_DATA_KV_KEY), rawBefore, `${item.name} 不应改写 KV`);
  }

  const still = await fetchWorker(request(PUBLIC_DATA_PATH), env);
  assert.equal(still.status, 200);
  assert.equal(still.headers.get("etag"), etagBefore);
  assert.equal(await still.text(), JSON.stringify(first.payload));
});

test("activity theme/decoration allowlist accepts both themes and normalizes optional fields", async () => {
  const env = makeEnv();
  const response = await fetchWorker(
    jsonRequest(
      "/admin/api/public-data",
      "PUT",
      {
        origin: "official",
        announcements: [{ id: "a1", title: "公告", body: "行一\r\n行二" }],
        holidays: [
          { date: "2027-01-01", name: "元旦" },
          { date: "2027-01-02", name: "调休", kind: "MAKEUP", note: "  上班  " },
          { date: "2027-01-03", name: "校历", kind: "school_event" },
        ],
        activities: [
          { ...validInput().activities[0], themeId: "Christmas", decorationId: "Snowflake" },
          { ...validInput().activities[0], id: "xmas-pine", decorationId: "pine_branch", priority: 1 },
          { ...validInput().activities[1], themeId: "changjinhu", decorationId: "ice_pattern", priority: -5 },
          { ...validInput().activities[1], id: "changjinhu-mountain", decorationId: "snow_mountain", priority: 0 },
        ],
      },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(response.status, 200);
  const body = await readJson<{
    payload: {
      origin: string;
      announcements: Array<Record<string, unknown>>;
      holidays: Array<Record<string, unknown>>;
      activities: Array<Record<string, unknown>>;
    };
  }>(response);
  assert.equal(body.payload.origin, "official");
  assert.deepEqual(body.payload.announcements[0], {
    id: "a1",
    title: "公告",
    body: "行一\n行二",
    publishedAt: "",
    expiresAt: null,
    url: null,
    pinned: false,
    level: "",
    priority: 0,
  });
  assert.deepEqual(body.payload.holidays, [
    { date: "2027-01-01", name: "元旦", kind: "holiday", note: "" },
    { date: "2027-01-02", name: "调休", kind: "makeup", note: "上班" },
    { date: "2027-01-03", name: "校历", kind: "school_event", note: "" },
  ]);
  assert.deepEqual(
    body.payload.activities.map((item) => [item.id, item.themeId, item.decorationId, item.priority]),
    [
      ["christmas-2026", "christmas", "snowflake", 20],
      ["xmas-pine", "christmas", "pine_branch", 1],
      ["changjinhu-2026", "changjinhu", "ice_pattern", -5],
      ["changjinhu-mountain", "changjinhu", "snow_mountain", 0],
    ],
  );
  assert.equal(PUBLIC_DATA_THEME_DECORATIONS.christmas.includes("snowflake"), true);
  assert.equal(PUBLIC_DATA_THEME_DECORATIONS.changjinhu.includes("snow_mountain"), true);
});

test("announcement pinned/level/priority are accepted, normalized and defaulted", async () => {
  const env = makeEnv();
  const response = await fetchWorker(
    jsonRequest(
      "/admin/api/public-data",
      "PUT",
      validInput({
        announcements: [
          { ...validInput().announcements[0], pinned: true, level: " URGENT ", priority: 50 },
          { id: "ann-2", title: "默认值公告" },
        ],
      }),
      authHeaders(env),
    ),
    env,
  );
  assert.equal(response.status, 200);
  const body = await readJson<{
    payload: { announcements: Array<Record<string, unknown>> };
  }>(response);
  assert.deepEqual(
    body.payload.announcements.map((item) => [item.pinned, item.level, item.priority]),
    [
      [true, "urgent", 50],
      [false, "", 0],
    ],
  );
  // 经 KV 读回的 stored payload 也过同一个 validator，不能把新字段当未知字段拒绝。
  const get = await fetchWorker(request(PUBLIC_DATA_PATH), env);
  assert.equal(get.status, 200);
  const served = await readJson<{ announcements: Array<Record<string, unknown>> }>(get);
  assert.deepEqual(
    served.announcements.map((item) => [item.pinned, item.level, item.priority]),
    [
      [true, "urgent", 50],
      [false, "", 0],
    ],
  );
});

test("stored config:public-data corruption returns generic 503, is visible to admin, and can be republished", async () => {
  const env = makeEnv();
  const secretMarker = "internal-secret-marker-123";
  await env.FLOWER_KV.put(
    PUBLIC_DATA_KV_KEY,
    JSON.stringify({
      version: 1,
      updatedAt: 123,
      revision: "bad",
      origin: "community",
      announcements: [{ id: "x", title: "t", html: secretMarker }],
      holidays: [],
      activities: [],
    }),
  );
  const publicResponse = await fetchWorker(request(PUBLIC_DATA_PATH), env);
  assert.equal(publicResponse.status, 503);
  const publicText = await publicResponse.text();
  assert.equal(publicText.includes(secretMarker), false);
  assert.equal(publicText.includes("html"), false);
  const publicBody = JSON.parse(publicText);
  assert.deepEqual(Object.keys(publicBody).sort(), ["error", "message", "ok"]);
  assert.equal(publicBody.error, "public_data_unavailable");

  const stateResponse = await fetchWorker(
    request("/admin/api/state", { headers: authHeaders(env) }),
    env,
  );
  assert.equal(stateResponse.status, 200);
  const stateBody = await readJson<{ publicData: null; publicDataError: string }>(stateResponse);
  assert.equal(stateBody.publicData, null);
  assert.ok(stateBody.publicDataError.includes("config:public-data"));

  const corruptedAgain = await fetchWorker(
    jsonRequest(
      "/admin/api/public-data",
      "PUT",
      validInput({ expectedUpdatedAt: 123 }),
      authHeaders(env),
    ),
    env,
  );
  assert.equal(corruptedAgain.status, 409);

  const overwrite = await fetchWorker(
    jsonRequest(
      "/admin/api/public-data",
      "PUT",
      validInput({ expectedUpdatedAt: 0 }),
      authHeaders(env),
    ),
    env,
  );
  assert.equal(overwrite.status, 200);
  const recovered = await fetchWorker(request(PUBLIC_DATA_PATH), env);
  assert.equal(recovered.status, 200);
  assert.equal((await recovered.json()).version, 1);

  // Non-JSON stored text is also handled generically.
  await env.FLOWER_KV.put(PUBLIC_DATA_KV_KEY, "not-json " + secretMarker);
  const notJson = await fetchWorker(request(PUBLIC_DATA_PATH), env);
  assert.equal(notJson.status, 503);
  assert.equal((await notJson.text()).includes(secretMarker), false);
});

test("DELETE clears only config:public-data and makes v3 unavailable again", async () => {
  const env = makeEnv();
  const quotesPayload = buildFlowerQuotes(makeBuckets(1), "2026-12-18", 1_766_000_000_000);
  await env.FLOWER_KV.put(KEY_LATEST, JSON.stringify(quotesPayload));
  await publishValid(env);
  assert.ok(env.FLOWER_KV.raw(PUBLIC_DATA_KV_KEY));

  const deleted = await fetchWorker(
    request("/admin/api/public-data", { method: "DELETE", headers: authHeaders(env) }),
    env,
  );
  assert.equal(deleted.status, 200);
  const deletedBody = await readJson<{ ok: boolean; payload: null }>(deleted);
  assert.equal(deletedBody.ok, true);
  assert.equal(deletedBody.payload, null);
  assert.equal(env.FLOWER_KV.raw(PUBLIC_DATA_KV_KEY), undefined);
  assert.equal(env.FLOWER_KV.raw(KEY_LATEST), JSON.stringify(quotesPayload));

  const v3 = await fetchWorker(request(PUBLIC_DATA_PATH), env);
  assert.equal(v3.status, 503);
  const v2 = await fetchWorker(request("/v1/flower-quotes.json"), env);
  assert.equal(v2.status, 200);

  const deletedAgain = await fetchWorker(
    request("/admin/api/public-data", { method: "DELETE", headers: authHeaders(env) }),
    env,
  );
  assert.equal(deletedAgain.status, 200);

  const wrongMethod = await fetchWorker(
    request("/admin/api/public-data", { method: "POST", headers: authHeaders(env) }),
    env,
  );
  assert.equal(wrongMethod.status, 405);
  assert.equal(wrongMethod.headers.get("allow"), "GET, PUT, DELETE");
});

test("root advertises v3 endpoint and admin page uses the unified public backend name", async () => {
  const env = makeEnv();
  const root = await fetchWorker(request("/"), env);
  assert.equal(root.status, 200);
  const rootBody = await readJson<{ endpoints: Record<string, string> }>(root);
  assert.equal(rootBody.endpoints.publicData, PUBLIC_DATA_PATH);
  assert.equal(rootBody.endpoints.latest, "/v1/flower-quotes.json");
  assert.equal(rootBody.endpoints.latestLegacy, "/api/v1/quotes/latest");
  assert.equal(rootBody.endpoints.health, "/api/v1/health");

  const page = await fetchWorker(request("/admin"), env);
  assert.equal(page.status, 200);
  const html = await page.text();
  assert.ok(html.includes("<title>交大自由行公有后端</title>"));
  assert.ok(html.includes("<h1>交大自由行公有后端</h1>"));
  assert.ok(html.includes('id="publicDataPanel"'));
  assert.ok(html.includes('id="savePublicData"'));
  assert.ok(html.includes('id="publicDataAnnouncements"'));
  assert.ok(html.includes('id="publicDataHolidays"'));
  assert.ok(html.includes('id="publicDataActivities"'));
  assert.ok(html.includes("/admin/api/public-data"));
  assert.ok(html.includes("/v3/public-data.json"));
  assert.equal(html.includes(env.ADMIN_TOKEN!), false);

  const direct = renderAdminPage("test-nonce");
  assert.ok(direct.includes("<title>交大自由行公有后端</title>"));
  assert.ok(direct.includes('nonce="test-nonce"'));
  assert.ok(direct.includes("仅允许 id、announcement、startsAt、endsAt、priority、themeId、decorationId"));
});

test("public data endpoint works for HEAD and GET after exact limit payloads are accepted", async () => {
  const env = makeEnv();
  const announcements = Array.from({ length: 30 }, (_, index) => ({
    id: `ann-${index}`,
    title: `公告${index}`,
  }));
  const holidays = Array.from({ length: 120 }, (_, index) => ({
    date: "2027-01-01",
    name: `假期${index}`,
  }));
  const activities = Array.from({ length: 12 }, (_, index) => ({
    ...validInput().activities[index % 2],
    id: `activity-${index}`,
  }));
  const response = await fetchWorker(
    jsonRequest(
      "/admin/api/public-data",
      "PUT",
      { origin: "community", announcements, holidays, activities },
      authHeaders(env),
    ),
    env,
  );
  assert.equal(response.status, 200);
  const publicGet = await fetchWorker(request(PUBLIC_DATA_PATH), env);
  assert.equal(publicGet.status, 200);
  const body = await readJson<{ announcements: unknown[]; holidays: unknown[]; activities: unknown[] }>(publicGet);
  assert.equal(body.announcements.length, 30);
  assert.equal(body.holidays.length, 120);
  assert.equal(body.activities.length, 12);
});
