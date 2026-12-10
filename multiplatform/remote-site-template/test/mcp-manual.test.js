import test from "node:test";
import assert from "node:assert/strict";
import { createSite, pairDevice, snapshotFor } from "./helpers.js";
import { TEMPLATE_VERSION } from "../src/protocol.js";

const call = async (site, name, args = {}) => {
  const response = await site.call("POST", "/mcp", {
    owner: true, body: { jsonrpc: "2.0", id: 1, method: "tools/call", params: { name, arguments: args } },
  });
  return { isError: response.body.result.isError, value: JSON.parse(response.body.result.content[0].text) };
};

const beijing = (value) => {
  const match = /^(\d{4})-(\d{2})-(\d{2}) (\d{2}):(\d{2})$/.exec(value);
  assert.ok(match, `测试时间格式无效: ${value}`);
  const [, y, mo, d, h, mi] = match.map(Number);
  return Math.floor(Date.UTC(y, mo - 1, d, h, mi) / 1000) - 8 * 3600;
};

test("MCP 手动作业：新建、读取、编辑、完成、删除走 revision CAS", async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site);
  const snapshot = snapshotFor(device);
  const unbooked = snapshot.data.assignments.items.find((entry) => entry.source === "phyvlab");
  unbooked.enrollment = "not_booked";
  await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: snapshot });

  const created = await call(site, "create_manual_assignment", {
    title: "复习数据结构", due: "2026-12-31 23:59", courseName: "数据结构", project: "第三章",
  });
  assert.equal(created.isError, false);
  const item = created.value.item;
  assert.match(item.id, /^[A-Za-z0-9_-]{8,64}$/);
  assert.match(item.revision, /^[A-Za-z0-9_-]{8,64}$/);
  assert.equal(item.completed, false);
  assert.equal(item.courseId, -1);
  assert.equal(item.courseName, "数据结构");
  assert.equal(item.dueEpoch, beijing("2026-12-31 23:59"));

  const homework = await call(site, "get_homework", { sources: ["manual"], status: "all" });
  assert.equal(homework.value.items.length, 1);
  assert.equal(homework.value.items[0].id, `manual:${item.id}`);
  assert.equal(homework.value.summary.bySource.find((source) => source.source === "manual").total, 1);

  const one = await call(site, "get_assignment", { id: `manual:${item.id}` });
  assert.equal(one.value.item.title, "复习数据结构");
  assert.equal(one.value.item.revision, item.revision);
  assert.equal((await call(site, "get_assignment", { id: unbooked.id })).value.item.id, unbooked.id);
  for (const [name, args] of [
    ["update_manual_assignment", { id: item.id, baseRevision: item.revision }],
    ["update_manual_assignment", { id: item.id, title: "Title", baseRevision: "!" }],
    ["set_manual_assignment_completed", { id: item.id, completed: true, baseRevision: null }],
    ["delete_manual_assignment", { id: item.id, confirm: true, baseRevision: "!" }],
  ]) assert.equal((await call(site, name, args)).value.error.code, "bad_request");
  const school = await call(site, "get_assignment", { id: "citel:9265" });
  assert.equal(school.value.item.title, "实验 3 链表");

  const updated = await call(site, "update_manual_assignment", {
    id: item.id, title: "改期后的数据结构", due: "2027-01-02 12:00", baseRevision: item.revision,
  });
  assert.equal(updated.isError, false);
  assert.equal(updated.value.item.title, "改期后的数据结构");
  assert.equal(updated.value.item.dueEpoch, beijing("2027-01-02 12:00"));
  assert.equal(updated.value.item.createdAt, item.createdAt);
  assert.notEqual(updated.value.item.revision, item.revision);

  const conflict = await call(site, "update_manual_assignment", {
    id: item.id, title: "旧基线", baseRevision: item.revision,
  });
  assert.equal(conflict.isError, true);
  assert.equal(conflict.value.error.code, "revision_conflict");
  assert.equal(conflict.value.error.current.title, "改期后的数据结构");

  for (const [name, args] of [
    ["set_manual_assignment_completed", { completed: true }],
    ["delete_manual_assignment", { confirm: true }],
  ]) {
    const stale = await call(site, name, { id: item.id, baseRevision: item.revision, ...args });
    assert.equal(stale.value.error.code, "revision_conflict");
    assert.equal(stale.value.error.current.revision, updated.value.item.revision);
  }
  const completed = await call(site, "set_manual_assignment_completed", { id: item.id, completed: true, baseRevision: updated.value.item.revision });
  assert.equal(completed.isError, false);
  assert.equal(completed.value.item.completed, true);
  const submitted = await call(site, "get_homework", { sources: ["manual"], status: "submitted" });
  assert.equal(submitted.value.items.length, 1);
  assert.equal(submitted.value.items[0].statusLabel, "已完成");

  const status = await call(site, "get_status");
  assert.deepEqual(status.value.manual, { total: 1, completed: 1, pending: 0 });
  assert.equal(status.value.version.templateVersion, TEMPLATE_VERSION);
  assert.equal(status.value.version.templateVersion, "2.0.4");
  assert.equal(status.value.version.templateVersion, status.value.site.templateVersion);

  const refused = await call(site, "delete_manual_assignment", { id: item.id, confirm: false });
  assert.equal(refused.value.error.code, "confirmation_required");
  const deleted = await call(site, "delete_manual_assignment", { id: item.id, confirm: true, baseRevision: completed.value.item.revision });
  assert.equal(deleted.isError, false);
  assert.equal(deleted.value.deleted, true);
  const gone = await call(site, "get_homework", { sources: ["manual"], status: "all" });
  assert.equal(gone.value.items.length, 0);
  const again = await call(site, "delete_manual_assignment", { id: item.id, confirm: true });
  assert.equal(again.value.alreadyDeleted, true);
});

test("MCP get_homework：limit 与标题/课程关键词只裁剪 Site 返回", async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  await pairDevice(site);
  const due = "2026-12-31 23:59";
  for (const title of ["Alpha 作业", "Beta 作业", "Gamma 作业"]) {
    const created = await call(site, "create_manual_assignment", { title, due, courseName: "测试课程" });
    assert.equal(created.isError, false);
  }

  const filtered = await call(site, "get_homework", { sources: ["manual"], keyword: "alpha" });
  assert.equal(filtered.value.items.length, 1);
  assert.equal(filtered.value.items[0].title, "Alpha 作业");
  assert.equal(filtered.value.summary.matched, 1);
  assert.ok(filtered.value.notes.some((note) => note.includes("关键词")));

  const limited = await call(site, "get_homework", { sources: ["manual"], limit: 1 });
  assert.equal(limited.value.items.length, 1);
  assert.equal(limited.value.summary.truncated, true);
  assert.equal(limited.value.summary.limit, 1);
  assert.ok(limited.value.notes.some((note) => note.includes("本次返回前 1 项")));

  const tooSmall = await call(site, "get_homework", { limit: 0 });
  assert.equal(tooSmall.value.error.code, "bad_request");
});

test("get_status on an empty Site returns version and empty section counts", async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const status = await call(site, "get_status");
  assert.equal(status.isError, false);
  assert.equal(status.value.version.templateVersion, TEMPLATE_VERSION);
  assert.equal(status.value.overview.remote.device, null);
  assert.equal(status.value.overview.summary.assignments.available, false);
  assert.equal(status.value.ignored, 0);
  assert.equal(status.value.overview.summary.assignments.ignored, 0);
});
