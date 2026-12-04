import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createSite, fixture, pairDevice, snapshotFor } from "./helpers.js";
import { RemoteService } from "../src/core.js";
import { validateManualAssignmentDelete, validateManualAssignmentPut } from "../src/protocol.js";

const reference = fixture("manual-assignments-v2.json");
const ownerPath = "/api/v1/owner/manual-assignments";
const devicePath = "/api/v1/device/manual-assignments";
const headers = { "x-bjtu-protocol": "1" };
const owner = { owner: true };
const code = response => response.body.error?.code;

function siteFor(t) {
  const site = createSite();
  t.after(() => site.env.DB.raw.close());
  return site;
}

async function query(site, name, args = {}) {
  const response = await site.call("POST", "/mcp", { ...owner, body: {
    jsonrpc: "2.0", id: 1, method: "tools/call", params: { name, arguments: args },
  } });
  assert.equal(response.status, 200);
  return JSON.parse(response.body.result.content[0].text);
}

test("shared contract: owner writes idempotently and paired device reads the tombstone", async t => {
  const site = siteFor(t);
  const device = await pairDevice(site);
  assert.deepEqual(validateManualAssignmentPut(reference.put), { baseRevision: null, item: reference.put.item });
  const { id, baseRevision, revision } = reference.delete;
  assert.deepEqual(validateManualAssignmentDelete(reference.delete), { id, baseRevision, revision });
  assert.deepEqual((await site.call("GET", devicePath, { token: device.deviceToken, headers })).body.items, []);
  for (let attempt = 0; attempt < 2; attempt++) {
    assert.deepEqual(await site.call("PUT", ownerPath, { ...owner, body: reference.put }), { status: 200, body: reference.put.item });
  }
  site.clock.now = reference.list.items[0].updatedAt;
  for (let attempt = 0; attempt < 2; attempt++) {
    assert.deepEqual(await site.call("DELETE", ownerPath, { ...owner, body: reference.delete }), { status: 200, body: reference.list.items[0] });
  }
  assert.deepEqual(await site.call("GET", ownerPath, owner), { status: 200, body: reference.list });
  assert.deepEqual(await site.call("GET", devicePath, { token: device.deviceToken, headers }), { status: 200, body: reference.list });
  assert.equal(code(await site.call("PUT", ownerPath, { ...owner, body: reference.put })), "revision_conflict");
  assert.equal((await query(site, "get_homework", { sources: ["manual"] })).summary.shown, 0);
});

test("manual endpoint keeps owner writes private, devices need the assignments scope, and revoked devices stay out", async t => {
  const site = siteFor(t);
  const device = await pairDevice(site);
  const unscoped = await pairDevice(site, { deviceName: "虚构的另一台设备", scopes: ["schedule"] });
  const token = device.deviceToken;
  assert.equal((await site.call("GET", ownerPath)).status, 401);
  assert.equal((await site.call("PUT", ownerPath, { token, body: reference.put })).status, 401);
  assert.equal((await site.call("GET", devicePath, owner)).status, 401);
  for (const method of ["GET", "PUT", "DELETE"]) {
    assert.equal(code(await site.call(method, devicePath, { token: unscoped.deviceToken, headers, body: method === "GET" ? undefined : reference.device.put })), "scope_denied");
  }
  assert.equal(code(await site.call("GET", devicePath, { token, headers: { "x-bjtu-protocol": "2" } })), "protocol_mismatch");
  assert.equal(code(await site.call("DELETE", ownerPath, { ...owner, body: reference.delete, headers: { origin: "https://other.example" } })), "origin_denied");
  await site.call("POST", `/api/v1/owner/devices/${device.deviceId}/revoke`, owner);
  for (const method of ["GET", "PUT", "DELETE"]) {
    assert.equal((await site.call(method, devicePath, { token, headers, body: method === "GET" ? undefined : reference.device.put })).status, 401);
  }
});

test("paired devices write through revision CAS with the assignments scope; owners accept the same body", async t => {
  const site = siteFor(t);
  const device = await pairDevice(site);
  const token = device.deviceToken;
  const admission = { ...headers, "x-bjtu-account-binding": device.accountBindingId, "x-bjtu-scopes-revision": String(device.scopesRevision) };
  const put = reference.device.put;
  const remove = reference.device.delete;
  assert.equal(device.accountBindingId, reference.device.binding.accountBindingId);
  assert.deepEqual((await site.call("PUT", devicePath, { token, headers: admission, body: reference.put })).body, reference.put.item);
  assert.deepEqual(await site.call("PUT", devicePath, { token, headers: admission, body: put }), { status: 200, body: put.item });
  assert.deepEqual(await site.call("PUT", devicePath, { token, headers: admission, body: put }), { status: 200, body: put.item }, "相同修订与内容可重试");
  assert.equal(code(await site.call("PUT", devicePath, { token, headers, body: { ...put, item: { ...put.item, title: "冲突", revision: "manual_other_rev_03" } } })), "revision_conflict");
  const edited = { ...put.item, title: "其他：整理笔记（改）", updatedAt: put.item.updatedAt + 60, revision: "manual_other_rev_04" };
  assert.deepEqual(await site.call("PUT", ownerPath, { ...owner, body: { ...put, baseRevision: put.item.revision, item: edited } }), { status: 200, body: edited });
  assert.equal(code(await site.call("DELETE", devicePath, { token, headers: admission, body: remove })), "revision_conflict");
  const deletion = { ...remove, baseRevision: edited.revision, revision: "manual_other_rev_05" };
  site.clock.now = edited.updatedAt + 120;
  const tombstone = { ...edited, deleted: true, revision: deletion.revision, updatedAt: edited.updatedAt + 120 };
  assert.deepEqual(await site.call("DELETE", devicePath, { token, headers: admission, body: deletion }), { status: 200, body: tombstone });
  assert.deepEqual(await site.call("DELETE", devicePath, { token, headers: admission, body: deletion }), { status: 200, body: tombstone });
  assert.equal(code(await site.call("DELETE", devicePath, { token, headers: admission, body: { ...deletion, id: "manual_missing01" } })), "manual_not_found");
  assert.equal(code(await site.call("PUT", devicePath, { token, headers: admission, body: { ...put, baseRevision: tombstone.revision } })), "revision_conflict");
  const listed = await site.call("GET", devicePath, { token, headers: admission });
  assert.deepEqual(listed.body.items.map(({ id, title, courseId, courseName, deleted }) => ({ id, title, courseId, courseName, deleted })), [
    { id: "manual_demo_01", title: "阅读笔记", courseId: 42, courseName: "虚构课程", deleted: false },
    { id: "manual_other_01", title: "其他：整理笔记（改）", courseId: -1, courseName: "", deleted: true },
  ]);
  assert.deepEqual((await site.call("GET", ownerPath, owner)).body, listed.body);
  const homework = await query(site, "get_homework", { sources: ["manual"] });
  assert.equal(homework.summary.shown, 1);
});

test("device manual writes are pinned to the binding and scope generation that queued them", async t => {
  const site = siteFor(t);
  const device = await pairDevice(site);
  const token = device.deviceToken;
  const { put } = reference.device;
  assert.equal(code(await site.call("PUT", devicePath, { token, headers: { ...headers, "x-bjtu-account-binding": "bind_replaced01" }, body: put })), "binding_mismatch");
  assert.equal(code(await site.call("PUT", devicePath, { token, headers: { ...headers, "x-bjtu-scopes-revision": "9" }, body: put })), "scope_denied");
  assert.equal(code(await site.call("GET", devicePath, { token, headers: { ...headers, "x-bjtu-account-binding": "bind_replaced01" } })), "binding_mismatch");
  assert.equal((await site.call("PUT", "/api/v1/device/scopes", { token, body: { scopes: ["schedule", "exams"], scopesRevision: device.scopesRevision + 1 } })).status, 200);
  // Without the pin the write is judged against the current authorization, which no longer includes assignments.
  assert.equal(code(await site.call("PUT", devicePath, { token, headers, body: put })), "scope_denied");
  assert.equal(code(await site.call("GET", devicePath, { token, headers: { ...headers, "x-bjtu-scopes-revision": String(device.scopesRevision + 1) } })), "scope_denied");
});

test("strict request fields and stale/concurrent revisions produce explicit errors; no overwrite", async t => {
  const site = siteFor(t);
  const { put } = reference;
  for (const body of [{ ...put, schemaVersion: 1 }, { ...put, item: { ...put.item, completed: "true" } },
    { ...put, item: { ...put.item, completed: undefined } }, { ...put, item: { ...put.item, dueEpoch: null } },
    { ...put, item: { ...put.item, attachments: [] } }, { ...put, baseRevision: undefined }]) {
    assert.match(code(await site.call("PUT", ownerPath, { ...owner, body })), /^(manual_schema_mismatch|bad_request)$/);
  }
  const service = new RemoteService(site.env.DB, { now: () => site.clock.now });
  await service.putManualAssignment(put);
  const edits = [1, 2].map(n => ({ ...put, baseRevision: put.item.revision, item: { ...put.item,
    title: `编辑 ${n}`, revision: `manual_edit_${n}` } }));
  const outcomes = await Promise.allSettled(edits.map(body => service.putManualAssignment(body)));
  const succeeded = outcomes.filter(result => result.status === "fulfilled");
  const failed = outcomes.filter(result => result.status === "rejected");
  assert.equal(succeeded.length, 1);
  assert.equal(failed[0].reason.code, "revision_conflict");
  assert.equal(code(await site.call("DELETE", ownerPath, { ...owner, body: reference.delete })), "revision_conflict");
  assert.deepEqual((await site.call("GET", ownerPath, owner)).body.items, [succeeded[0].value]);
});

test("0005 and 0006 preserve old rows; missing migration keeps existing snapshot APIs working", async t => {
  const site = siteFor(t);
  // Test the partially upgraded deployment path with the real 0005 SQL applied over existing rows.
  site.env.DB.raw.exec("DROP TABLE manual_assignments; DELETE FROM template_meta WHERE key = 'manual_assignment_schema'; UPDATE template_meta SET value = '0004' WHERE key = 'schema_migration'");
  const device = await pairDevice(site);
  assert.equal((await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: snapshotFor(device) })).status, 200);
  assert.equal((await query(site, "get_homework")).error, undefined);
  assert.equal(code(await site.call("GET", devicePath, { token: device.deviceToken, headers })), "manual_storage_unavailable");
  assert.equal((await query(site, "get_homework", { sources: ["manual"] })).error.code, "manual_storage_unavailable");
  site.env.DB.raw.exec(readFileSync(new URL("../migrations/0005_manual_assignments.sql", import.meta.url), "utf8"));
  site.env.DB.raw.exec(`INSERT INTO manual_assignments VALUES
    ('manual_old_01', 42, '虚构课程', '旧作业', '多行正文', 1792944000, 1792540800, 1792540801, 'manual_rev_01', 0),
    ('manual_old_02', -1, '', '旧墓碑', '', 1792944000, 1792540800, 1792540802, 'manual_rev_02', 1)`);
  assert.equal(code(await site.call("GET", devicePath, { token: device.deviceToken, headers })), "manual_schema_mismatch");
  assert.equal((await query(site, "get_homework")).error, undefined);
  assert.equal((await query(site, "get_homework", { sources: ["manual"] })).error.code, "manual_schema_mismatch");
  site.env.DB.raw.exec(readFileSync(new URL("../migrations/0006_manual_assignment_completion.sql", import.meta.url), "utf8"));
  const old = await site.call("GET", "/api/v1/owner/snapshot", owner);
  assert.equal(old.body.snapshot.schemaVersion, 2);
  assert.equal(old.body.snapshot.sequence, 42);
  const rows = (await site.call("GET", devicePath, { token: device.deviceToken, headers })).body.items;
  assert.deepEqual(rows.map(({ revision, deleted, completed }) => [revision, deleted, completed]), [
    ["manual_rev_01", false, false], ["manual_rev_02", true, false],
  ]);
  assert.equal(rows[0].project, "多行正文");
  const forbidden = snapshotFor(device, { sequence: 43, data: { assignments: { items: [{ source: "manual" }] } } });
  assert.equal(code(await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: forbidden })), "manual_resource_required");
});

test("schema 2 snapshot stays unchanged while existing homework results include owner entries", async t => {
  const site = siteFor(t);
  const device = await pairDevice(site);
  assert.equal((await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: snapshotFor(device) })).status, 200);
  const snapshot = await site.call("GET", "/api/v1/owner/snapshot", owner);
  const previous = await query(site, "get_homework");
  await site.call("PUT", ownerPath, { ...owner, body: reference.put });
  assert.deepEqual(await site.call("GET", "/api/v1/owner/snapshot", owner), snapshot);
  const next = await query(site, "get_homework");
  assert.equal(next.summary.shown, previous.summary.shown + 1);
  assert.deepEqual(next.items.filter(i => i.source !== "manual"), previous.items);
  assert.equal(next.items.find(i => i.source === "manual").id, `manual:${reference.put.item.id}`);
});

test("owner homework and calendar see the independent resource without a device snapshot", async t => {
  const site = siteFor(t);
  await site.call("PUT", ownerPath, { ...owner, body: reference.put });
  site.clock.now = fixture("agent-query/dataset.json").now;
  const homework = await query(site, "get_homework", { sources: ["manual"] });
  assert.equal(homework.schemaVersion, 3);
  assert.equal((await query(site, "get_homework", { sources: ["citel"] })).error.code, "scope_denied");
  assert.deepEqual(homework.items[0], fixture("agent-query/expected.json").find(e => e.name === "只看手动作业与项目").result.items[0]);
  const agenda = await query(site, "get_calendar", { date: "2026-10-25", kinds: ["assignment_due"] });
  assert.equal(agenda.summary.deadlines, 1);
  assert.equal(agenda.days[0].items[0].due, "2026-10-25（周日）24:00");
  assert.equal((await site.call("GET", "/api/v1/owner/snapshot", owner)).body.snapshot, null);
  assert.equal((await site.call("DELETE", "/api/v1/owner/data", owner)).status, 200);
  assert.deepEqual((await site.call("GET", ownerPath, owner)).body.items, []);
});

test("completion requires a new revision and is reflected in homework and calendar queries", async t => {
  const site = siteFor(t);
  const { put } = reference;
  await site.call("PUT", ownerPath, { ...owner, body: put });
  site.clock.now = fixture("agent-query/dataset.json").now;
  const completed = { ...put.item, revision: "manual_done_rev", completed: true };
  const done = { ...put, baseRevision: put.item.revision, item: completed };
  assert.deepEqual((await site.call("PUT", ownerPath, { ...owner, body: done })).body, completed);
  assert.deepEqual((await site.call("PUT", ownerPath, { ...owner, body: done })).body, completed);
  assert.equal(code(await site.call("PUT", ownerPath, {
    ...owner, body: { ...done, item: { ...completed, completed: false } },
  })), "revision_conflict");
  assert.equal((await query(site, "get_homework", { sources: ["manual"], status: "pending" })).summary.shown, 0);
  const result = await query(site, "get_homework", { sources: ["manual"], status: "submitted" });
  assert.equal(result.items[0].statusLabel, "已完成");
  const agenda = await query(site, "get_calendar", { date: "2026-10-25", kinds: ["assignment_due"] });
  assert.equal(agenda.days[0].items[0].due, "2026-10-25（周日）24:00");
  const reopened = { ...completed, revision: "manual_open_rev", completed: false };
  assert.deepEqual((await site.call("PUT", ownerPath, {
    ...owner, body: { ...put, baseRevision: completed.revision, item: reopened },
  })).body, reopened);
  const pending = await query(site, "get_homework", { sources: ["manual"], status: "pending" });
  assert.equal(pending.items[0].statusLabel, "未完成");
});
