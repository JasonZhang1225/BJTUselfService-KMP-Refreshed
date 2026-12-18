import test from "node:test";
import assert from "node:assert/strict";
import { validateSnapshot } from "../src/protocol.js";
import { querySnapshot } from "../src/query.js";
import { createSite, fixture, pairDevice, snapshotFor } from "./helpers.js";

const dataset = fixture("agent-query/dataset.json");
const oldSnapshot = fixture("snapshot-v2.json");
const NOW = 1792593000;
const LIBRARY_SCOPES = ["schedule", "exams", "assignments", "grades", "mail", "library"];

/** 快照不能携带手动作业（走独立资源），与总览测试保持同一口径。 */
function snapshotData() {
  const data = structuredClone(dataset.data);
  for (const key of ["items", "sources"]) {
    data.assignments[key] = data.assignments[key].filter((row) => row.source !== "manual");
  }
  return data;
}

function libraryPayload() {
  const snapshot = {
    ...oldSnapshot,
    scopes: LIBRARY_SCOPES,
    sources: dataset.sources,
    data: snapshotData(),
  };
  return {
    snapshot,
    device: { deviceName: "示例电脑（macOS）", scopes: LIBRARY_SCOPES },
  };
}

test("旧版 V2 快照没有 library 字段仍可查询，未授权 library 返回 scope_denied", () => {
  const payload = {
    snapshot: oldSnapshot,
    device: { deviceName: "示例电脑", scopes: oldSnapshot.scopes },
  };
  const status = querySnapshot(payload, "status", {}, NOW);
  assert.equal(status.origin, "cloud_snapshot");
  assert.deepEqual(status.summary.library, { available: false, total: 0, waitCheckIn: 0 });
  assert.throws(() => querySnapshot(payload, "library", {}, NOW), (error) => {
    assert.equal(error.code, "scope_denied");
    return true;
  });
  const calendar = querySnapshot(payload, "calendar", { date: "2026-10-21" }, NOW);
  assert.equal(calendar.error, undefined);
  assert.equal(calendar.days[0].date, "2026-10-21");
});

test("快照校验接受旧 V2 载荷，并拒绝范围外夹带 library", () => {
  const device = {
    device_id: oldSnapshot.deviceId,
    account_binding_id: oldSnapshot.accountBindingId,
    scopes_json: JSON.stringify(oldSnapshot.scopes),
    scopes_revision: 1,
  };
  assert.deepEqual(validateSnapshot(oldSnapshot, device).scopes, oldSnapshot.scopes);
  const leaking = {
    ...oldSnapshot,
    data: { ...oldSnapshot.data, library: dataset.data.library },
  };
  assert.throws(() => validateSnapshot(leaking, device), (error) => {
    assert.equal(error.code, "scope_violation");
    return true;
  });
});

test("授权 library 范围后：查询、日历与状态都能读到预约和签到窗口", () => {
  const payload = libraryPayload();
  const library = querySnapshot(payload, "library", {}, NOW);
  assert.equal(library.error, undefined);
  assert.equal(library.summary.total, 3);
  assert.equal(library.summary.shown, 3);
  assert.equal(library.summary.withCheckInWindow, 3);
  const advance = library.items.find((item) => item.id === 9001);
  assert.equal(advance.checkInStart, "2026-10-22（周四）13:40");
  assert.equal(advance.checkInEnd, "2026-10-22（周四）14:20");
  assert.equal(advance.checkInWindow, "13:40–14:20");
  assert.equal(advance.checkInSource, "advance_rule");
  const immediate = library.items.find((item) => item.id === 9002);
  assert.equal(immediate.timingLabel, "现约");
  assert.equal(immediate.checkInStart, "2026-10-22（周四）08:05");
  assert.equal(immediate.checkInEnd, "2026-10-22（周四）08:25");
  assert.equal(immediate.checkInSource, "immediate_rule");
  const cross = library.items.find((item) => item.id === 9003);
  assert.equal(cross.date, "2026-10-22");
  assert.equal(cross.checkInStart, "2026-10-21（周三）23:50");
  assert.equal(cross.checkInEnd, "2026-10-22（周四）00:30");
  assert.equal(cross.checkInState, "upcoming");

  const calendar = querySnapshot(payload, "calendar", { date: "2026-10-22", kinds: ["library"] }, NOW);
  assert.equal(calendar.error, undefined);
  assert.equal(calendar.days[0].items.length, 3);
  assert.equal(calendar.days[0].items[0].kind, "library");
  assert.ok(calendar.days[0].items.some((item) => item.checkInEnd === "2026-10-22（周四）14:20"));

  const status = querySnapshot(payload, "status", {}, NOW);
  assert.deepEqual(status.summary.library, { available: true, total: 3, waitCheckIn: 3 });
});

test("MCP get_library 只读工具读取预约与签到窗口，旧快照仍保持 scope_denied", async () => {
  const site = createSite();
  const device = await pairDevice(site, { scopes: LIBRARY_SCOPES });
  const body = snapshotFor(device, { scopes: LIBRARY_SCOPES, sources: dataset.sources, data: snapshotData() });
  assert.equal((await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body })).status, 200);
  const rpc = async (name, args = {}) => {
    const response = await site.call("POST", "/mcp", {
      owner: true, body: { jsonrpc: "2.0", id: 1, method: "tools/call", params: { name, arguments: args } },
    });
    return JSON.parse(response.body.result.content[0].text);
  };
  const list = await site.call("POST", "/mcp", { body: { jsonrpc: "2.0", id: 1, method: "tools/list" } });
  const tool = list.body.result.tools.find((item) => item.name === "get_library");
  assert.ok(tool);
  assert.equal(tool.annotations.readOnlyHint, true);
  const library = await rpc("get_library");
  assert.equal(library.summary.shown, 3);
  assert.equal(library.items.find((item) => item.id === 9001).checkInEnd, "2026-10-22（周四）14:20");
  const status = await rpc("get_status");
  assert.equal(status.overview.summary.library.available, true);
  assert.equal(status.overview.summary.library.total, 3);
  const calendar = await rpc("get_calendar", { date: "2026-10-22", kinds: ["library"] });
  assert.equal(calendar.days[0].items.filter((item) => item.kind === "library").length, 3);
});
