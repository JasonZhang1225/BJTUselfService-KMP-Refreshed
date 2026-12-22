import test from "node:test";
import assert from "node:assert/strict";
import { createSite, pairDevice, snapshotFor } from "./helpers.js";

const due = (date, time, epoch) => ({ date, time, text: `${date} ${time}`, epoch });
const assignment = (id, source, title) => ({
  id, source, sourceLabel: source === "citel" ? "CITEL" : "课程平台", course: "测试课程",
  title, submitted: false, due: due("2026-12-31", "23:59", 1798761540),
});

function mergedSnapshot(device, overrides) {
  return snapshotFor(device, overrides);
}

test("多设备快照按来源合并：手机只刷新作业不会顶掉电脑的 CITEL，也不会顶掉课表来源", async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const desktop = await pairDevice(site, { deviceName: "桌面电脑", scopes: ["schedule", "assignments"] });
  const phone = await pairDevice(site, { deviceName: "手机", deviceKind: "mobile", accountBindingId: "bind_phone_source_01", scopes: ["schedule", "assignments"] });

  await site.call("PUT", "/api/v1/device/snapshot", {
    token: desktop.deviceToken,
    body: mergedSnapshot(desktop, {
      snapshotId: "snap_desktop_source_01", sequence: 10, scopes: ["schedule", "assignments"],
      sources: {
        courses: { status: "success", fetchedAt: 1000 },
        physicsLab: { status: "success", fetchedAt: 2000 },
        homework: { status: "success", fetchedAt: 1000 },
        citel: { status: "success", fetchedAt: 3000 },
      },
      data: {
        schedule: {
          from: "2026-10-14", to: "2026-12-16", currentWeek: 8, academicCalendar: "cached",
          weeks: [{ week: 8, start: "2026-10-19" }],
          sessions: [{ kind: "class", title: "桌面课程", date: "2026-10-21", start: "08:00", end: "09:50", source: "courses" }],
        },
        assignments: {
          sources: [
            { source: "course_platform", label: "课程平台", enabled: true },
            { source: "phyvlab", label: "物理在线", enabled: true },
            { source: "citel", label: "CITEL", enabled: true },
          ],
          items: [assignment("course_platform:d1", "course_platform", "桌面作业"), assignment("citel:c1", "citel", "桌面 CITEL")],
        },
      },
    }),
  });

  await site.call("PUT", "/api/v1/device/snapshot", {
    token: phone.deviceToken,
    body: mergedSnapshot(phone, {
      snapshotId: "snap_phone_source_01", sequence: 11, generatedAt: 1792540900, scopes: ["schedule", "assignments"],
      sources: {
        courses: { status: "success", fetchedAt: 500 },
        physicsLab: { status: "success", fetchedAt: 5000 },
        homework: { status: "success", fetchedAt: 4000 },
        // 手机已关闭 CITEL；即使旧缓存时间更晚，也不能用它顶掉电脑的 CITEL。
        citel: { status: "skipped", fetchedAt: 5000 },
      },
      data: {
        schedule: {
          from: "2026-10-14", to: "2026-12-16", currentWeek: 8, academicCalendar: "cached", weeks: [],
          sessions: [{ kind: "lab", title: "手机实验", date: "2026-10-27", start: "13:30", end: "16:30", source: "physicsLab" }],
        },
        assignments: {
          sources: [
            { source: "course_platform", label: "课程平台", enabled: true },
            { source: "phyvlab", label: "物理在线", enabled: true },
            { source: "citel", label: "CITEL", enabled: false },
          ],
          items: [assignment("course_platform:p1", "course_platform", "手机作业")],
        },
      },
    }),
  });

  const { body } = await site.call("GET", "/api/v1/owner/snapshot", { owner: true });
  const snapshot = body.snapshot;
  const assignmentTitles = snapshot.data.assignments.items.map((item) => item.title);
  assert.deepEqual(assignmentTitles.sort(), ["桌面 CITEL", "手机作业"].sort(), "作业逐来源取最新：手机作业 + 电脑 CITEL");
  assert.equal(assignmentTitles.includes("桌面作业"), false, "手机刷新后的课程平台作业取代电脑旧作业");
  assert.deepEqual(snapshot.data.schedule.sessions.map((session) => session.title).sort(), ["桌面课程", "手机实验"].sort(),
    "课表也按 courses / physicsLab 分别取最新");

  assert.equal(snapshot.origins.assignments, "手机", "整范围展示仍取最新来源所在设备");
  assert.equal(snapshot.origins.schedule, "手机");
  const origin = (scope, source) => snapshot.sourceOrigins.find((entry) => entry.scope === scope && entry.source === source)?.deviceName;
  assert.equal(origin("assignments", "homework"), "手机");
  assert.equal(origin("assignments", "citel"), "桌面电脑", "关闭的来源不参与合并");
  assert.equal(origin("schedule", "courses"), "桌面电脑");
  assert.equal(origin("schedule", "physicsLab"), "手机");
  assert.equal(snapshot.sources.citel.fetchedAt, 3000, "逐来源状态仍取仍授权来源的最新一份");
  assert.equal(snapshot.parts.length, 2);

  const rpc = (name, args) => site.call("POST", "/mcp", { owner: true, body: { jsonrpc: "2.0", id: 1, method: "tools/call", params: { name, arguments: args } } })
    .then((response) => JSON.parse(response.body.result.content[0].text));
  const homework = await rpc("get_homework", { status: "all" });
  assert.deepEqual(homework.items.map((item) => item.title).sort(), ["桌面 CITEL", "手机作业"].sort());
  const calendar = await rpc("get_calendar", { from: "2026-10-21", to: "2026-10-27", kinds: ["class", "lab"] });
  const titles = calendar.days.flatMap((day) => day.items.map((item) => item.title));
  assert.ok(titles.includes("桌面课程") && titles.includes("手机实验"));
});

test("missing source metadata cannot replace explicitly enabled data and malformed metadata is rejected", async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const desktop = await pairDevice(site, { deviceName: "Known source" });
  const phone = await pairDevice(site, { deviceName: "Legacy source" });
  const fresh = snapshotFor(desktop);
  assert.equal((await site.call("PUT", "/api/v1/device/snapshot", { token: desktop.deviceToken, body: fresh })).status, 200);
  const olderFormat = snapshotFor(phone, { generatedAt: fresh.generatedAt + 100, sequence: fresh.sequence + 1 });
  olderFormat.sources.citel.fetchedAt = fresh.sources.citel.fetchedAt + 100;
  delete olderFormat.data.assignments.sources;
  olderFormat.data.assignments.items = [];
  assert.equal((await site.call("PUT", "/api/v1/device/snapshot", { token: phone.deviceToken, body: olderFormat })).status, 200);
  const latest = await site.call("GET", "/api/v1/owner/snapshot", { owner: true });
  assert.ok(latest.body.snapshot.data.assignments.items.some(item => item.source === "citel"));
  assert.equal(latest.body.snapshot.sourceOrigins.find(origin => origin.scope === "assignments" && origin.source === "citel").deviceName, "Known source");

  const malformed = snapshotFor(phone, { sequence: olderFormat.sequence + 1, snapshotId: "snap_invalid_sources" });
  for (const sources of [{ citel: true }, [null], [{ source: "citel", label: "CITEL", enabled: "true" }]]) {
    malformed.data.assignments.sources = sources;
    const result = await site.call("PUT", "/api/v1/device/snapshot", { token: phone.deviceToken, body: malformed });
    assert.equal(result.status, 400);
  }
  assert.equal((await site.call("GET", "/api/v1/owner/dashboard", { owner: true })).status, 200);
});

test("可选 selectionSchedule 字段可在快照上传与多设备合并中透传，且不影响旧快照解析", async (t) => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site, { deviceName: "选课测试电脑" });
  const snap = snapshotFor(device, { snapshotId: "snap_sel_1", sequence: 1 });
  snap.data.schedule.selectionSchedule = {
    meta: { student: "", semester: "2026-2027-2", semesterCredits: { required: 4, restrictedElective: 0, freeElective: 0 }, source: "https://aa.bjtu.edu.cn/course_selection/courseselecttask/schedule/", exportedAt: "2026-12-22T09:05:14+08:00", campus: "海淀校区" },
    periodTimes: { "1": "08:00-09:50" },
    courses: [{ seq: 1, code: "B101", section: "01", name: "数据结构", status: "待抽签", venues: [] }],
  };
  assert.equal((await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: snap })).status, 200);
  const latest = await site.call("GET", "/api/v1/owner/snapshot", { owner: true });
  assert.equal(latest.status, 200);
  assert.equal(latest.body.snapshot.data.schedule.selectionSchedule.courses[0].status, "待抽签");

  const badSnap = snapshotFor(device, { snapshotId: "snap_sel_bad", sequence: 2 });
  badSnap.data.schedule.selectionSchedule = { courses: "not-an-array" };
  assert.equal((await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: badSnap })).status, 400);
});
