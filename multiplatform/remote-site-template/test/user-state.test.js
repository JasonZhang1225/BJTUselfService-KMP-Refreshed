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

  // 设备读取与写入走同一份资源和 LWW。
  const deviceState = await site.call('GET', DEVICE_USER_STATE, {
    token: device.deviceToken, headers: { 'x-bjtu-protocol': '1', 'x-bjtu-account-binding': device.accountBindingId, 'x-bjtu-scopes-revision': '1' },
  });
  assert.equal(deviceState.status, 200);
  assert.equal(deviceState.body.assignmentOverrides[0].state, 'cleared');
});

test('用户态：回放续播 LWW、清除与 500 条上限，无作业范围仍可同步进度', async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site, { scopes: ['schedule'] });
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
