import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

import {
  PUBLIC_DATA_CACHE_CONTROL,
  PUBLIC_DATA_PATH,
  handlePublicDataRequest,
} from "../src/publicData.ts";

const configText = readFileSync(
  new URL("../config/public-data.v1.json", import.meta.url),
  "utf8",
);

function request(path: string, init: RequestInit = {}): Request {
  return new Request(`https://public-data.test${path}`, init);
}

test("GET returns the exact Git JSON with short cache, ETag, CORS and security headers", async () => {
  const originalFetch = globalThis.fetch;
  let networkCalls = 0;
  globalThis.fetch = async () => {
    networkCalls += 1;
    throw new Error("public data endpoint must not call fetch");
  };
  try {
    const response = await handlePublicDataRequest(
      request(PUBLIC_DATA_PATH),
      configText,
    );
    assert.equal(response.status, 200);
    assert.equal(await response.text(), configText);
    assert.equal(
      response.headers.get("content-type"),
      "application/json; charset=utf-8",
    );
    assert.equal(response.headers.get("cache-control"), PUBLIC_DATA_CACHE_CONTROL);
    assert.match(
      response.headers.get("cache-control") ?? "",
      /public, max-age=60, must-revalidate/,
    );
    const etag = response.headers.get("etag") ?? "";
    assert.match(etag, /^"[0-9a-f]{32}"$/);
    assert.equal(response.headers.get("access-control-allow-origin"), "*");
    assert.equal(response.headers.get("x-content-type-options"), "nosniff");
    assert.equal(response.headers.get("x-frame-options"), "DENY");
    assert.equal(networkCalls, 0);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("conditional GET returns 304 for strong, weak or list ETags and 200 on mismatch", async () => {
  const first = await handlePublicDataRequest(
    request(PUBLIC_DATA_PATH),
    configText,
  );
  const etag = first.headers.get("etag")!;
  assert.match(etag, /^"[0-9a-f]{32}"$/);

  for (const header of [etag, `W/${etag}`, `"other", ${etag}`, "*"]) {
    const cached = await handlePublicDataRequest(
      request(PUBLIC_DATA_PATH, { headers: { "If-None-Match": header } }),
      configText,
    );
    assert.equal(cached.status, 304, header);
    assert.equal(await cached.text(), "");
    assert.equal(cached.headers.get("etag"), etag);
    assert.equal(cached.headers.get("cache-control"), PUBLIC_DATA_CACHE_CONTROL);
    assert.equal(cached.headers.get("access-control-allow-origin"), "*");
  }

  const changed = await handlePublicDataRequest(
    request(PUBLIC_DATA_PATH, {
      headers: { "If-None-Match": '"not-the-etag"' },
    }),
    configText,
  );
  assert.equal(changed.status, 200);
  assert.equal(await changed.text(), configText);
});

test("ETag is content-derived so editing JSON changes the validator", async () => {
  const left = await handlePublicDataRequest(
    request(PUBLIC_DATA_PATH),
    configText,
  );
  const right = await handlePublicDataRequest(
    request(PUBLIC_DATA_PATH),
    configText.replace("christmas-2026-test", "christmas-2026-test-v2"),
  );
  assert.notEqual(left.headers.get("etag"), right.headers.get("etag"));
});

test("HEAD, OPTIONS, wrong methods and unknown paths are handled", async () => {
  const head = await handlePublicDataRequest(
    request(PUBLIC_DATA_PATH, { method: "HEAD" }),
    configText,
  );
  assert.equal(head.status, 200);
  assert.equal(await head.text(), "");
  assert.equal(
    head.headers.get("content-length"),
    String(new TextEncoder().encode(configText).byteLength),
  );
  assert.match(head.headers.get("etag") ?? "", /^"[0-9a-f]{32}"$/);

  const options = await handlePublicDataRequest(
    request(PUBLIC_DATA_PATH, { method: "OPTIONS" }),
    configText,
  );
  assert.equal(options.status, 204);
  assert.equal(options.headers.get("access-control-allow-origin"), "*");
  assert.equal(
    options.headers.get("access-control-allow-methods"),
    "GET, HEAD, OPTIONS",
  );

  for (const method of ["POST", "PUT", "PATCH", "DELETE"]) {
    const response = await handlePublicDataRequest(
      request(PUBLIC_DATA_PATH, { method }),
      configText,
    );
    assert.equal(response.status, 405, method);
    assert.equal(response.headers.get("allow"), "GET, HEAD, OPTIONS");
  }

  const missing = await handlePublicDataRequest(
    request("/public-data/v1.json.other"),
    configText,
  );
  assert.equal(missing.status, 404);
  assert.equal(missing.headers.get("cache-control"), "no-store");
  assert.equal(JSON.parse(await missing.text()).error, "not_found");

  const trailingSlash = await handlePublicDataRequest(
    request(`${PUBLIC_DATA_PATH}/`),
    configText,
  );
  assert.equal(trailingSlash.status, 200);
});

test("Git config follows the v1 public data contract and activity field whitelist", () => {
  const payload = JSON.parse(configText) as Record<string, unknown>;
  assert.equal(payload.version, 1);
  assert.equal(typeof payload.updatedAt, "number");
  assert.ok((payload.updatedAt as number) > 0);
  assert.equal(typeof payload.revision, "string");
  assert.equal(payload.origin, "community");
  assert.ok(Array.isArray(payload.announcements));
  assert.ok(Array.isArray(payload.holidays));
  assert.ok(Array.isArray(payload.activities));

  const allowedTopLevel = new Set([
    "version",
    "updatedAt",
    "revision",
    "origin",
    "announcements",
    "holidays",
    "activities",
  ]);
  for (const key of Object.keys(payload)) {
    assert.ok(allowedTopLevel.has(key), `unknown top-level key: ${key}`);
  }

  const activities = payload.activities as Array<Record<string, unknown>>;
  assert.ok(activities.length > 0);
  assert.ok(activities.length <= 12);
  const allowedActivityKeys = new Set([
    "id",
    "announcement",
    "startsAt",
    "endsAt",
    "priority",
    "themeId",
    "decorationId",
  ]);
  const allowedThemes = new Map([
    ["christmas", new Set(["snowflake", "pine_branch"])],
    ["changjinhu", new Set(["snow_mountain", "ice_pattern"])],
  ]);
  const explicitTimezone =
    /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,9})?(?:Z|[+-]\d{2}:\d{2})$/;

  for (const activity of activities) {
    assert.deepEqual(
      Object.keys(activity).sort(),
      [...allowedActivityKeys].sort(),
      "activity must only expose whitelisted fields",
    );
    assert.equal(typeof activity.id, "string");
    assert.ok((activity.id as string).length > 0 && (activity.id as string).length <= 64);
    assert.equal(typeof activity.announcement, "string");
    assert.ok((activity.announcement as string).trim().length > 0);
    assert.equal(typeof activity.priority, "number");
    assert.ok(Number.isInteger(activity.priority));
    assert.match(String(activity.startsAt), explicitTimezone);
    assert.match(String(activity.endsAt), explicitTimezone);
    const starts = Date.parse(String(activity.startsAt));
    const ends = Date.parse(String(activity.endsAt));
    assert.ok(Number.isFinite(starts) && Number.isFinite(ends));
    assert.ok(ends > starts, "activity must end after it starts");
    const decorations = allowedThemes.get(String(activity.themeId));
    assert.ok(decorations, `unknown themeId: ${activity.themeId}`);
    assert.ok(
      decorations.has(String(activity.decorationId)),
      `unknown decorationId: ${activity.decorationId}`,
    );
  }

  // No arbitrary CSS, HTML, scripts, remote images or account-shaped fields in activities.
  const activityText = JSON.stringify(activities).toLowerCase();
  for (const forbidden of [
    "css",
    "<script",
    "javascript:",
    "<img",
    "background-image",
    "password",
    "cookie",
    "token",
    "studentid",
    "account",
  ]) {
    assert.equal(
      activityText.includes(forbidden),
      false,
      `activities must not contain ${forbidden}`,
    );
  }

  // The test config intentionally overlaps two themes so priority selection is
  // exercised and editors can switch by changing priority/dates.
  const themes = new Set(activities.map((activity) => activity.themeId));
  assert.deepEqual([...themes].sort(), ["changjinhu", "christmas"]);
});
