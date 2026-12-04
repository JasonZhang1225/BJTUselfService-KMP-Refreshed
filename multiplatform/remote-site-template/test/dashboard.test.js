import test from "node:test";
import assert from "node:assert/strict";
import { createSite, fixture, pairDevice, snapshotFor } from "./helpers.js";
import { handle } from "../src/index.js";
import { buildDashboard } from "../src/dashboard.js";
import { dashboardPage } from "../src/dashboard-page.js";
import { renderDashboard } from "../src/dashboard-view.js";
import { page } from "../src/page.js";
import { TEMPLATE_VERSION } from "../src/protocol.js";

const ALL_SCOPES = ["schedule", "exams", "assignments", "grades", "mail"];

/** 用 agent-query 的契约数据集做一份含成绩与邮箱的快照（全部为虚构数据）。 */
function fullSnapshot(device) {
  const dataset = fixture("agent-query/dataset.json");
  for (const key of ["items", "sources"]) dataset.data.assignments[key] = dataset.data.assignments[key].filter(row => row.source !== "manual");
  return { ...snapshotFor(device), scopes: ALL_SCOPES, sources: dataset.sources, data: dataset.data };
}

test("数据总览按快照范围分区，并标注来源设备、数据源与学校同步时间", async t => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site, { deviceName: "示例电脑（Windows）" });
  assert.equal((await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: snapshotFor(device) })).status, 200);
  const { status, body } = await site.call("GET", "/api/v1/owner/dashboard", { owner: true });
  assert.equal(status, 200);
  assert.equal(body.today, "2026-10-21");
  assert.equal(body.currentWeek, 8);
  assert.deepEqual(body.snapshot.scopes, ["schedule", "exams", "assignments"]);
  assert.deepEqual(body.sections.map((s) => s.id), ["schedule", "exams", "assignments", "grades", "mail"]);
  const byId = Object.fromEntries(body.sections.map((s) => [s.id, s]));

  // 课表与日程：本周课程与实验
  assert.equal(byId.schedule.state, "ready");
  assert.deepEqual(byId.schedule.blocks.map((b) => b.label), ["本周"]);
  const today = byId.schedule.blocks[0].days.find((d) => d.date === "2026-10-21");
  assert.equal(today.week, 8);
  assert.deepEqual(today.items.map((i) => i.title), ["高等数学 A(I)", "程序设计基础"]);
  assert.equal(byId.schedule.coverage.from, "2026-10-14");
  assert.equal(byId.schedule.summary.classes, 3);
  assert.equal(byId.schedule.summary.labs, 0, "实验在下周，本周没有");

  // 考试与作业：全部列出，作业含未预约的物理实验与题面
  assert.equal(byId.exams.items.length, 3);
  assert.equal(byId.exams.summary.upcoming, 2);
  assert.equal(byId.assignments.items.length, 4);
  assert.equal(byId.assignments.items.find((i) => i.id === "citel:9265").due, "2026-10-25（周日）24:00");
  assert.equal(byId.assignments.items.find((i) => i.id === "phyvlab:501").url, "https://phyvlab.example/mod/quiz/view.php?id=501");

  // 给人看的说明保留，写给 AI 的回答口径不重复展示
  assert.ok(byId.exams.notes.some((note) => note.includes("raw 是学校原文")));
  assert.equal(byId.assignments.notes.some((note) => note.includes("回答时")), false);
  assert.equal(byId.assignments.notes.some((note) => note.includes("summary.bySource")), false);

  // 来源与更新时间：学校同步时间优先，另列快照生成与接收时间
  const prov = byId.assignments.provenance;
  assert.equal(prov.deviceName, "示例电脑（Windows）");
  assert.equal(prov.updatedAt.epoch, 1792530000);
  assert.equal(prov.updatedAt.source, "课程平台作业");
  assert.equal(prov.updatedAt.age, "3 小时前");
  assert.equal(prov.updatedAt.stale, false);
  assert.equal(prov.snapshot.generatedAt, 1792540800);
  assert.equal(prov.snapshot.receivedAt, 1792540800);
  const homework = prov.sources.find((s) => s.source === "homework");
  assert.deepEqual([homework.status, homework.reason, homework.failed, homework.unknown], ["failed", "network", true, false]);
  const citel = prov.sources.find((s) => s.source === "citel");
  assert.deepEqual([citel.status, citel.syncedAt, citel.unknown], ["skipped", null, true]);
  assert.equal(prov.sources.find((s) => s.source === "physicsLab").reported, false);

  // 未授权范围：显示未开启上云，且不带任何数据与来源细节
  assert.equal(byId.grades.state, "disabled");
  assert.equal(byId.grades.message, "未开启上云");
  assert.equal(byId.mail.state, "disabled");
  assert.equal(byId.grades.items, undefined);
  assert.equal(byId.grades.provenance, undefined);
  const text = JSON.stringify(body);
  assert.equal(text.includes("示例教师丙"), false, "未授权成绩不能出现在响应里");
  assert.equal(text.includes("关于期中考试安排的通知"), false, "未授权邮箱不能出现在响应里");
});

test("已授权但快照里还没有的范围显示未同步，并列出已授权设备", async t => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site, { deviceName: "示例手机（iOS）", deviceKind: "mobile", scopes: ALL_SCOPES });
  await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: snapshotFor(device) });
  const { body } = await site.call("GET", "/api/v1/owner/dashboard", { owner: true });
  const byId = Object.fromEntries(body.sections.map((s) => [s.id, s]));
  assert.equal(byId.grades.state, "not_synced");
  assert.match(byId.grades.message, /还没有同步过/);
  assert.deepEqual(byId.grades.authorizedDevices, ["示例手机（iOS）"]);
  assert.equal(byId.mail.state, "not_synced");
  assert.equal(byId.schedule.state, "ready");
});

test("没有任何快照时各分区给出配对与刷新引导", async t => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const { status, body } = await site.call("GET", "/api/v1/owner/dashboard", { owner: true });
  assert.equal(status, 200);
  assert.equal(body.snapshot, null);
  assert.deepEqual(body.devices, []);
  assert.equal(body.sections.length, 5);
  assert.ok(body.sections.every((s) => s.state === "no_snapshot" && /配对/.test(s.message)));
});

test("来源失败保留失败原因与旧同步时间；超过 4 小时标记为陈旧", async t => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site);
  await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: snapshotFor(device) });
  site.clock.now += 2 * 3600;
  const { body } = await site.call("GET", "/api/v1/owner/dashboard", { owner: true });
  const prov = body.sections.find((s) => s.id === "assignments").provenance;
  assert.equal(prov.updatedAt.age, "5 小时前");
  assert.equal(prov.updatedAt.stale, true);
  assert.equal(prov.staleAfterHours, 4);
  assert.equal(prov.sources.find((s) => s.source === "homework").reason, "network");
  assert.equal(prov.sources.find((s) => s.source === "homework").age, "5 小时前");
  assert.equal(prov.sources.find((s) => s.source === "homework").stale, true);
});

test("快照早于今天时，课表回退到 App 缓存的当前教学周", async t => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site);
  await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: snapshotFor(device) });
  site.clock.now += 80 * 86400;
  const { body } = await site.call("GET", "/api/v1/owner/dashboard", { owner: true });
  const schedule = body.sections.find((s) => s.id === "schedule");
  assert.deepEqual(schedule.blocks.map((b) => b.label), ["本周", "App 缓存的第 8 周"]);
  assert.ok(schedule.blocks[0].days.every((d) => d.items.length === 0));
  const cached = schedule.blocks[1];
  assert.equal(cached.cachedWeek, true);
  assert.deepEqual([cached.from, cached.to], ["2026-10-19", "2026-10-25"]);
  assert.ok(cached.days.some((d) => d.items.length > 0));
  assert.ok(schedule.notes.some((note) => note.includes("课表数据只覆盖 2026-10-14 至 2026-12-16")));
});

test("成绩与邮箱授权上云后显示对应数据", async t => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site, { deviceName: "示例电脑（macOS）", scopes: ALL_SCOPES });
  assert.equal((await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: fullSnapshot(device) })).status, 200);
  const { body } = await site.call("GET", "/api/v1/owner/dashboard", { owner: true });
  const byId = Object.fromEntries(body.sections.map((s) => [s.id, s]));
  assert.equal(byId.grades.state, "ready");
  assert.deepEqual(byId.grades.items.map((g) => g.course), ["程序设计基础", "高等数学 A(I)"]);
  assert.equal(byId.grades.provenance.sources[0].source, "grades");
  assert.equal(byId.mail.state, "ready");
  assert.equal(byId.mail.summary.unread, 2);
  assert.equal(byId.mail.items.length, 3);
  assert.equal(byId.mail.provenance.sources[0].source, "mailUnread");
  assert.equal(byId.assignments.summary.total, 8, "含未预约的物理实验作业");
});

test("撤销范围后，数据总览立即不再显示该范围", async t => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site, { scopes: ALL_SCOPES });
  await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: fullSnapshot(device) });
  await site.call("PUT", "/api/v1/device/scopes", { token: device.deviceToken, body: { scopes: ["schedule"], scopesRevision: 2 } });
  const { body } = await site.call("GET", "/api/v1/owner/dashboard", { owner: true });
  const byId = Object.fromEntries(body.sections.map((s) => [s.id, s]));
  assert.deepEqual(body.snapshot.scopes, ["schedule"]);
  assert.equal(byId.assignments.state, "disabled");
  assert.equal(byId.grades.state, "disabled");
  assert.equal(byId.mail.state, "disabled");
  assert.equal(JSON.stringify(body).includes("实验 3 链表"), false);
});

test("数据总览接口需要拥有者身份；暂停远程查询时不可读", async t => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  assert.equal((await site.call("GET", "/api/v1/owner/dashboard")).status, 401);
  const device = await pairDevice(site);
  await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: snapshotFor(device) });
  assert.equal((await site.call("PUT", "/api/v1/owner/queries", { owner: true, body: { paused: true } })).status, 200);
  const paused = await site.call("GET", "/api/v1/owner/dashboard", { owner: true });
  assert.equal(paused.status, 423);
  assert.equal(paused.body.error.code, "queries_paused");
});

test("/dashboard 页面可访问、只读接口取数且不内联任何数据", async t => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const response = await handle(new Request("https://site.example/dashboard"), site.env);
  assert.equal(response.status, 200);
  assert.equal(response.headers.get("content-type"), "text/html; charset=utf-8");
  assert.match(response.headers.get("content-security-policy"), /default-src 'self'/);
  const html = await response.text();
  assert.ok(html.includes("/api/v1/owner/dashboard"));
  assert.ok(html.includes("renderDashboard"));
  assert.ok(html.includes(`版本 ${TEMPLATE_VERSION}`));
  assert.equal(html.includes("高等数学"), false, "页面不内联数据");
  assert.equal(html.includes(site.env.OWNER_TOKEN), false);
  assert.ok(dashboardPage.includes('href="/"'), "可返回设备与连接页");
  assert.ok(page.includes('href="/dashboard"'), "主页面有数据总览入口");
  assert.equal((await handle(new Request("https://site.example/dashboard", { method: "POST" }), site.env)).status, 404);
});

// 浏览器端渲染用最小 DOM 替身验证：页面脚本只依赖 createElement / textContent / append / replaceChildren / setAttribute。
function stubDocument() {
  const node = (tag) => ({
    tag, className: "", attrs: {}, text: "", children: [],
    setAttribute(key, value) { this.attrs[key] = String(value); },
    append(...nodes) { this.children.push(...nodes); },
    replaceChildren(...nodes) { this.children = [...nodes]; },
    get textContent() { return this.text + this.children.map((child) => child.textContent).join(""); },
    set textContent(value) { this.text = String(value); this.children = []; },
  });
  return { createElement: (tag) => node(tag) };
}

function walk(node, out = []) {
  out.push(node);
  for (const child of node.children ?? []) walk(child, out);
  return out;
}

test("渲染：来源、更新时间与未开启上云都出现，学校内容只作为文本", async t => {
  const site = createSite(); t.after(() => site.env.DB.raw.close());
  const device = await pairDevice(site, { deviceName: "示例电脑（Windows）" });
  const snapshot = snapshotFor(device);
  const hostile = "<img src=x onerror=alert(1)>";
  snapshot.data.assignments.items[0].title = hostile;
  snapshot.data.assignments.items[0].url = "https://citel.example/mod/1";
  snapshot.data.assignments.items[1].url = "javascript:alert(1)";
  await site.call("PUT", "/api/v1/device/snapshot", { token: device.deviceToken, body: snapshot });
  const { body } = await site.call("GET", "/api/v1/owner/dashboard", { owner: true });

  const previous = globalThis.document;
  globalThis.document = stubDocument();
  t.after(() => { globalThis.document = previous; });
  const root = globalThis.document.createElement("div");
  renderDashboard(root, body);
  const text = root.textContent;
  const nodes = walk(root);

  assert.ok(text.includes("快照"), "顶部有快照信息");
  assert.ok(text.includes("课表与日程") && text.includes("考试") && text.includes("作业与实验") && text.includes("成绩") && text.includes("邮箱"));
  assert.ok(text.includes("来源设备") && text.includes("示例电脑（Windows）"));
  assert.ok(text.includes("更新时间") && text.includes("学校同步") && text.includes("3 小时前"));
  assert.ok(text.includes("课程平台作业") && text.includes("失败（network）"));
  assert.ok(text.includes("未开启上云"), "未授权范围显示说明而不是空白");
  assert.ok(text.includes("08:00-09:50"), "课表时间来自 agent-query.js");
  assert.ok(text.includes("2026-10-25（周日）24:00"), "截止时间照抄原文");
  assert.ok(text.includes(hostile), "学校内容按文本渲染");
  assert.equal(nodes.some((n) => n.tag === "img" || n.tag === "script"), false, "不把学校内容解析成标签");
  const links = nodes.filter((n) => n.tag === "a");
  assert.deepEqual(links.map((n) => n.attrs.href), ["https://citel.example/mod/1", "https://phyvlab.example/mod/quiz/view.php?id=501", "https://citel.example/mod/9265"], "只对 http(s) 链接建超链接");
  assert.equal(links[0].attrs.rel, "noopener noreferrer");

  const empty = globalThis.document.createElement("div");
  renderDashboard(empty, null);
  assert.ok(empty.textContent.includes("暂时无法读取数据"));
  assert.equal(walk(empty).length, 2, "只有一条错误说明");
});

test("buildDashboard 对未知快照结构给出提示而不是抛错", () => {
  const model = buildDashboard({ device: null, devices: [], snapshot: { schemaVersion: 3, scopes: [], data: {}, sources: {}, origins: {}, parts: [] } }, 1792540800);
  assert.ok(model.sections.every((s) => s.state === "schema_mismatch"));
  assert.match(model.sections[0].message, /版本/);
});
