import test from 'node:test';
import assert from 'node:assert/strict';
import { createSite, pairDevice, snapshotFor } from './helpers.js';

const USER_STATE = '/api/v1/owner/user-state';
const DEVICE_USER_STATE = '/api/v1/device/user-state';
const nowMs = (site, offset = 0) => site.clock.now * 1000 + offset;

async function mcp(site, name, args = {}) {
  const response = await site.call('POST', '/mcp', {
    owner: true, body: { jsonrpc: '2.0', id: 1, method: 'tools/call', params: { name, arguments: args } },
  });
  return { isError: response.body.result.isError, value: JSON.parse(response.body.result.content[0].text) };
}

test('用户态：作业忽略按 key LWW、清除墓碑与本人/设备/owner 一致', async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site);
  const snapshot = snapshotFor(device);
  snapshot.data.assignments.items.find((item) => item.id === 'citel:9265').overrideKey = 'citel:77:9265:w';
  await site.call('PUT', '/api/v1/device/snapshot', { token: device.deviceToken, body: snapshot });

  const empty = await site.call('GET', USER_STATE, { owner: true });
  assert.equal(empty.status, 200);
  assert.deepEqual(empty.body.assignmentOverrides, []);
  assert.deepEqual(empty.body.playbackProgress, []);

  const base = nowMs(site);
  const ignored = await site.call('PUT', USER_STATE, {
    owner: true,
    body: { protocolVersion: 1, schemaVersion: 1,
      assignmentOverrides: [{ assignmentKey: 'citel:77:9265:w', state: 'ignored', updatedAt: base }] },
  });
  assert.equal(ignored.status, 200);
  assert.deepEqual(ignored.body.assignmentOverrides,
    [{ assignmentKey: 'citel:77:9265:w', state: 'ignored', updatedAt: base }]);

  const all = await mcp(site, 'get_homework', { status: 'all' });
  const citel = all.value.items.find((item) => item.id === 'citel:9265');
  assert.equal(citel.status, 'ignored');
  assert.equal(citel.statusLabel, '已忽略');
  assert.equal(all.value.summary.ignored, 1);

  const pending = await mcp(site, 'get_homework', { status: 'unsubmitted' });
  assert.equal(pending.value.items.some((item) => item.id === 'citel:9265'), false,
    '被忽略的学校作业不再算未交');
  const onlyIgnored = await mcp(site, 'get_homework', { status: 'ignored' });
  assert.deepEqual(onlyIgnored.value.items.map((item) => item.id), ['citel:9265']);
  const submitted = await mcp(site, 'get_homework', { status: 'submitted' });
  assert.equal(submitted.value.items.some((item) => item.id === 'citel:9265'), false,
    '忽略不等于学校提交，不进入已交历史');
  const one = await mcp(site, 'get_assignment', { id: 'citel:9265' });
  assert.equal(one.value.item.status, 'ignored');

  const status = await mcp(site, 'get_status', {});
  assert.equal(status.value.ignored, 1);
  assert.equal(status.value.overview.summary.ignoredOverrides, 1);
  assert.equal(status.value.overview.summary.assignments.ignored, 1);
  const calendar = await mcp(site, 'get_calendar', { kinds: ['assignment_due'] });
  assert.ok(!calendar.value.days.flatMap((day) => day.items).some((item) => item.title === citel.title));
  const calendarAfterWithoutOverride = calendar.value.summary.deadlines;

  const dashboard = await site.call('GET', '/api/v1/owner/dashboard', { owner: true });
  const assignments = dashboard.body.sections.find((section) => section.id === 'assignments');
  assert.equal(assignments.summary.ignored, 1);
  assert.equal(dashboard.body.ddl.items.some((item) => item.id === 'citel:9265'), false,
    '被忽略的作业不进入未来 7 天 DDL');

  // 旧时间戳不能覆盖新状态；清除墓碑同样参与 LWW。
  const clearedAt = base + 10_000;
  await site.call('PUT', USER_STATE, {
    owner: true,
    body: { protocolVersion: 1, schemaVersion: 1,
      assignmentOverrides: [{ assignmentKey: 'citel:77:9265:w', state: 'cleared', updatedAt: clearedAt }] },
  });
  const stale = await site.call('PUT', USER_STATE, {
    owner: true,
    body: { protocolVersion: 1, schemaVersion: 1,
      assignmentOverrides: [{ assignmentKey: 'citel:77:9265:w', state: 'ignored', updatedAt: base }] },
  });
  assert.deepEqual(stale.body.assignmentOverrides,
    [{ assignmentKey: 'citel:77:9265:w', state: 'cleared', updatedAt: clearedAt }]);
  const afterClear = await mcp(site, 'get_homework', { status: 'all' });
  assert.equal(afterClear.value.summary.ignored, 0);
  const afterCalendar = await mcp(site, 'get_calendar', { kinds: ['assignment_due'] });
  assert.equal(afterCalendar.value.summary.deadlines, calendarAfterWithoutOverride + 1);

  // 设备读取与写入走同一份资源和 LWW。
  const deviceState = await site.call('GET', DEVICE_USER_STATE, {
    token: device.deviceToken, headers: { 'x-bjtu-protocol': '1', 'x-bjtu-account-binding': device.accountBindingId, 'x-bjtu-scopes-revision': '1' },
  });
  assert.equal(deviceState.status, 200);
  assert.equal(deviceState.body.assignmentOverrides[0].state, 'cleared');
});

test('用户态：回放续播 LWW、清除与 500 条上限，无作业范围仍可同步进度', async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site, { scopes: ['playback'] });
  const binding = {
    'x-bjtu-protocol': '1', 'x-bjtu-account-binding': device.accountBindingId, 'x-bjtu-scopes-revision': '1',
  };
  const base = nowMs(site);
  const putPlayback = (progress) => site.call('PUT', DEVICE_USER_STATE, {
    token: device.deviceToken, headers: binding,
    body: { protocolVersion: 1, schemaVersion: 1, playbackProgress: progress },
  });

  const first = await putPlayback([{ lessonKey: 'playback:12:34', positionMs: 120_000, updatedAt: base }]);
  assert.equal(first.status, 200);
  assert.equal(first.body.playbackProgress[0].positionMs, 120_000);
  const older = await putPlayback([{ lessonKey: 'playback:12:34', positionMs: 1, updatedAt: base - 1 }]);
  assert.equal(older.body.playbackProgress[0].positionMs, 120_000, '旧进度不能覆盖新进度');
  const newer = await putPlayback([{ lessonKey: 'playback:12:34', positionMs: 0, durationMs: 300_000, updatedAt: base + 1 }]);
  assert.equal(newer.body.playbackProgress[0].positionMs, 0);
  assert.equal(newer.body.playbackProgress[0].durationMs, 300_000);

  const denied = await site.call('PUT', DEVICE_USER_STATE, {
    token: device.deviceToken, headers: binding,
    body: { protocolVersion: 1, schemaVersion: 1,
      assignmentOverrides: [{ assignmentKey: 'citel:77:9265:w', state: 'ignored', updatedAt: base }] },
  });
  assert.equal(denied.status, 403);
  assert.equal(denied.body.error.code, 'scope_denied');

  const many = Array.from({ length: 300 }, (_, i) => ({
    lessonKey: `playback:1:${1000 + i}`, positionMs: i * 1000, updatedAt: base + i,
  }));
  assert.equal((await putPlayback(many)).status, 200);
  const more = Array.from({ length: 300 }, (_, i) => ({
    lessonKey: `playback:2:${2000 + i}`, positionMs: i * 1000, updatedAt: base + 1000 + i,
  }));
  const capped = await putPlayback(more);
  assert.equal(capped.status, 200);
  assert.equal(capped.body.playbackProgress.length, 500, '回放进度按更新时间只保留最近 500 条');
  assert.ok(capped.body.playbackProgress.some((entry) => entry.lessonKey === 'playback:2:2299'));
  assert.equal(capped.body.playbackProgress.some((entry) => entry.lessonKey === 'playback:1:1000'), false);
});

test('用户态：旧时间戳、非法 key、未知字段和版本不符都被拒绝', async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const base = nowMs(site);
  const bad = async (body) => site.call('PUT', USER_STATE, { owner: true, body });
  for (const [body, code] of [
    [{ protocolVersion: 1, schemaVersion: 2, assignmentOverrides: [] }, 'user_state_schema_mismatch'],
    [{ protocolVersion: 1, schemaVersion: 1, assignmentOverrides: [{ assignmentKey: 'manual:abc', state: 'ignored', updatedAt: base }] }, 'bad_request'],
    [{ protocolVersion: 1, schemaVersion: 1, assignmentOverrides: [{ assignmentKey: 'citel:0', state: 'ignored', updatedAt: base }] }, 'bad_request'],
    [{ protocolVersion: 1, schemaVersion: 1, playbackProgress: [{ lessonKey: 'bad key', positionMs: 1, updatedAt: base }] }, 'bad_request'],
    [{ protocolVersion: 1, schemaVersion: 1, playbackProgress: [{ lessonKey: 'playback:1:2', positionMs: -1, updatedAt: base }] }, 'bad_request'],
    [{ protocolVersion: 1, schemaVersion: 1, extra: true }, 'bad_request'],
  ]) {
    const result = await bad(body);
    assert.equal(result.status, code === 'user_state_schema_mismatch' ? 426 : 400);
    assert.equal(result.body.error.code, code);
  }
  const duplicate = await bad({ protocolVersion: 1, schemaVersion: 1, playbackProgress: [
    { lessonKey: 'playback:1:2', positionMs: 1, updatedAt: base },
    { lessonKey: 'playback:1:2', positionMs: 2, updatedAt: base + 1 },
  ] });
  assert.equal(duplicate.body.error.code, 'bad_request');
});

test('用户态：cleared 墓碑能压掉新 App 快照自带的 ignored 标记', async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site);
  const snapshot = snapshotFor(device);
  const item = snapshot.data.assignments.items.find((entry) => entry.id === 'citel:9265');
  item.overrideKey = 'citel:77:9265:w';
  item.ignored = true;
  await site.call('PUT', '/api/v1/device/snapshot', { token: device.deviceToken, body: snapshot });

  const before = await mcp(site, 'get_homework', { status: 'all' });
  assert.equal(before.value.summary.ignored, 1, '快照里的本机忽略直接生效');

  const base = nowMs(site);
  await site.call('PUT', USER_STATE, {
    owner: true,
    body: { protocolVersion: 1, schemaVersion: 1,
      assignmentOverrides: [{ assignmentKey: 'citel:77:9265:w', state: 'cleared', updatedAt: base }] },
  });
  const after = await mcp(site, 'get_homework', { status: 'all' });
  const citel = after.value.items.find((entry) => entry.id === 'citel:9265');
  assert.equal(citel.status, 'pending', '清除墓碑必须压掉旧快照的 ignored');
  assert.equal(after.value.summary.ignored, 0);
});

test("user state keeps active overrides and newer clears, and an evicted clear never revives an old snapshot flag", async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site);
  const snapshot = snapshotFor(device);
  snapshot.data.assignments.items.find(item => item.id === "citel:9265").ignored = true;
  assert.equal((await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: snapshot })).status, 200);
  const put = assignmentOverrides => site.call("PUT", USER_STATE, { owner: true, body: {
    protocolVersion: 1, schemaVersion: 1, assignmentOverrides,
  } });
  const active = { assignmentKey: "course_platform:123", state: "ignored", updatedAt: 1 };
  const clear = { assignmentKey: "citel:9265", state: "cleared", updatedAt: 2 };
  assert.equal((await put([active, clear])).status, 200);
  const bulk = Array.from({ length: 1999 }, (_, i) => ({
    assignmentKey: "citel:" + (10000 + i), state: "cleared", updatedAt: i + 3,
  }));
  const result = await put(bulk);
  assert.equal(result.status, 200);
  assert.equal(result.body.assignmentOverrides.length, 2000);
  assert.ok(result.body.assignmentOverrides.some(row => row.assignmentKey === active.assignmentKey));
  assert.ok(!result.body.assignmentOverrides.some(row => row.assignmentKey === clear.assignmentKey));
  const one = await mcp(site, "get_assignment", { id: "citel:9265" });
  assert.equal(one.value.item.status, "pending");
  const dashboard = await site.call("GET", "/api/v1/owner/dashboard", { owner: true });
  assert.equal(dashboard.body.sections.find(section => section.id === "assignments").summary.ignored, 0);
});

test("the same-millisecond assignment priorities agree regardless of delivery order and match legacy short keys", async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site);
  const snapshot = snapshotFor(device);
  const item = snapshot.data.assignments.items.find(entry => entry.id === "citel:9265");
  const put = (key, state) => site.call("PUT", USER_STATE, { owner: true, body: {
    protocolVersion: 1, schemaVersion: 1, assignmentOverrides: [{ assignmentKey: key, state, updatedAt: 45 }],
  } });
  assert.equal((await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: snapshot })).status, 200);
  await put("citel:77:9265:w", "completed");
  assert.equal((await mcp(site, "get_assignment", { id: item.id })).value.item.statusLabel, "已标记完成");
  await put("citel:77:9265:w", "ignored");
  await put("citel:77:9265:w", "completed");
  assert.equal((await mcp(site, "get_assignment", { id: item.id })).value.item.statusLabel, "已忽略");
  await put("citel:77:9265:w", "cleared");
  assert.equal((await put("citel:77:9265:w", "ignored")).body.assignmentOverrides[0].state, "cleared");
  assert.equal((await mcp(site, "get_assignment", { id: item.id })).value.item.status, "pending");

  item.overrideKey = "citel:88:9265:w";
  snapshot.snapshotId = "snapshot_new_format"; snapshot.sequence += 1;
  await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: snapshot });
  await put("citel:9265", "ignored");
  assert.equal((await mcp(site, "get_assignment", { id: item.id })).value.item.status, "ignored");
});

test("exam-only devices do not read or write playback progress", async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site, { scopes: ["exams"] });
  const body = { protocolVersion: 1, schemaVersion: 1,
    playbackProgress: [{ lessonKey: "lesson:123", positionMs: 213, updatedAt: 42 }] };
  assert.equal((await site.call("PUT", USER_STATE, { owner: true, body })).status, 200);
  const options = { token: device.deviceToken, headers: { "x-bjtu-protocol": "1" } };
  assert.deepEqual((await site.call("GET", DEVICE_USER_STATE, options)).body.playbackProgress, []);
  const refused = await site.call("PUT", DEVICE_USER_STATE, { ...options, body });
  assert.equal(refused.status, 403);
  assert.equal(refused.body.error.code, "scope_denied");
});

for (const change of ["device revocation", "scope revision"]) {
  test(`user-state transaction respects ${change} after admission`, async (t) => {
    const site = createSite(); t.after(() => site.env.DB.raw.close());
    const device = await pairDevice(site, { scopes: ["assignments", "playback"] });
    const db = site.env.DB;
    const batch = db.batch.bind(db);
    db.batch = statements => {
      db.batch = batch;
      const update = change === "device revocation" ? "revoked_at = 100" : "scopes_revision = 2";
      db.raw.prepare(`UPDATE devices SET ${update} WHERE device_id = ?`).run(device.deviceId);
      return batch(statements);
    };
    const result = await site.call("PUT", DEVICE_USER_STATE, {
      token: device.deviceToken, headers: { "x-bjtu-protocol": "1" },
      body: { protocolVersion: 1, schemaVersion: 1,
        assignmentOverrides: [{ assignmentKey: "citel:123", state: "ignored", updatedAt: 2 }],
        playbackProgress: [{ lessonKey: "lesson:123", positionMs: 213, updatedAt: 2 }] },
    });
    assert.equal(result.status, change === "device revocation" ? 401 : 409);
    const owner = await site.call("GET", USER_STATE, { owner: true });
    assert.deepEqual(owner.body.assignmentOverrides, []);
    assert.deepEqual(owner.body.playbackProgress, []);
  });
}

test("a full active override table preserves existing data and accepts new keys once a clear frees capacity", async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const put = assignmentOverrides => site.call("PUT", USER_STATE, { owner: true, body: {
    protocolVersion: 1, schemaVersion: 1, assignmentOverrides,
  } });
  const active = Array.from({ length: 2000 }, (_, i) => ({
    assignmentKey: "citel:" + (10000 + i), state: "ignored", updatedAt: i + 1,
  }));
  assert.equal((await put(active)).body.assignmentOverrides.length, 2000);
  const extra = { assignmentKey: "citel:50", state: "ignored", updatedAt: 3000 };
  const full = (await put([extra])).body.assignmentOverrides;
  assert.equal(full.length, 2000);
  assert.ok(full.some(row => row.assignmentKey === active[0].assignmentKey));
  assert.ok(!full.some(row => row.assignmentKey === extra.assignmentKey));
  const free = (await put([{ ...active[0], state: "cleared", updatedAt: 3001 }, extra])).body.assignmentOverrides;
  assert.equal(free.length, 2000);
  assert.ok(free.some(row => row.assignmentKey === extra.assignmentKey));
});
