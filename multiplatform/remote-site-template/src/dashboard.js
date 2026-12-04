// 数据总览（私人 Site 的 /dashboard 页面用）。
// 把 service.latestSnapshot() 的结果整理成"分区 + 来源 + 更新时间"的展示模型：
//   - 内容（课程、考试、作业、成绩、邮件）全部由 src/agent-query.js 计算，日期、状态与文案与 App / CLI 同一套口径；
//   - 这里只负责分区、授权状态（未开启上云 / 已授权未同步 / 无快照）、来源设备与逐源同步时间；
//   - 不新增任何数据通道：页面只读拥有者接口，不内联敏感数据，也不展示凭据。
import { AgentQueryError, DUE_NOTE, SOURCES_NOTE, SOURCE_LABELS, STALE_AFTER_HOURS, TIME_ZONE,
  ageText, agentQueryError, clockText, parseAgentQuery, runAgentQuery } from "./agent-query.js";
import { SCOPE_SOURCES } from "./query.js";
import { SNAPSHOT_SCHEMA_VERSION, TEMPLATE_VERSION } from "./protocol.js";

const LABELS = Object.fromEntries(SOURCE_LABELS);
/** 与 agent-query.js freshnessJson 的 failed 判定一致。 */
const FAILED_STATUSES = ["failed", "needs_user_action"];
/** 这两条是写给 AI 的回答口径，页面给人看，不需要重复展示。 */
const AGENT_ONLY_NOTES = new Set([DUE_NOTE, SOURCES_NOTE]);
const ORIGIN = "cloud_snapshot";

const NO_SNAPSHOT_MESSAGE = "还没有设备上传过快照。请在 App 的「Agent 和 ChatGPT 插件」里配对本站并刷新一次。";
const SCHEMA_MESSAGE = "电脑端版本与 Site 模板不一致，请更新电脑上的交大自由行。";
const DISABLED_MESSAGE = "未开启上云";
const NOT_SYNCED_MESSAGE = "已开启上云，但还没有同步过这部分数据；请在 App 里刷新一次。";

/** 分区定义：顺序即页面顺序。command/args 交给 agent-query.js，不在这里另写查询口径。 */
export const DASHBOARD_SECTIONS = Object.freeze([
  { id: "schedule", scope: "schedule", title: "课表与日程", description: "课程、物理实验与演示实验" },
  { id: "exams", scope: "exams", title: "考试", description: "学校公布的考试安排" },
  { id: "assignments", scope: "assignments", title: "作业与实验", description: "课程平台、物理在线、CITEL" },
  { id: "grades", scope: "grades", title: "成绩", description: "需要单独开启上云" },
  { id: "mail", scope: "mail", title: "邮箱", description: "收件箱最近邮件摘要，需要单独开启上云" },
]);

function run(dataset, sources, command, args, now) {
  try {
    return runAgentQuery(dataset, sources, parseAgentQuery(command, args), now, ORIGIN);
  } catch (error) {
    if (!(error instanceof AgentQueryError)) throw error;
    return agentQueryError(dataset, command, now, ORIGIN, error.code, error.message);
  }
}

const hasItems = (result) => (result?.days ?? []).some((day) => (day.items ?? []).length > 0);

/** 各分区的查询。schedule 额外给出"App 缓存的当前教学周"，用于快照早于今天时仍能看到课表。 */
const BUILDERS = {
  schedule({ dataset, sources, now }) {
    const kinds = ["class", "lab"];
    const primary = run(dataset, sources, "calendar", { range: "this_week", kinds }, now);
    const blocks = [];
    if (!primary.error) blocks.push({ label: "本周", from: primary.query.from, to: primary.query.to, days: primary.days });
    const week = dataset.schedule?.currentWeek ?? null;
    let notes = primary.notes ?? [];
    if (week != null && !hasItems(primary)) {
      const cached = run(dataset, sources, "calendar", { week, kinds }, now);
      if (!cached.error && hasItems(cached)) {
        blocks.push({ label: `App 缓存的第 ${week} 周`, cachedWeek: true, from: cached.query.from, to: cached.query.to, days: cached.days });
        notes = [...new Set([...notes, ...(cached.notes ?? [])])];
      }
    }
    return { result: primary, blocks, notes };
  },
  exams: (ctx) => ({ result: run(ctx.dataset, ctx.sources, "exams", { status: "all" }, ctx.now) }),
  // 全部作业（含没有预约的物理实验）与快照里已有的题面、链接、附件。
  assignments: (ctx) => ({ result: run(ctx.dataset, ctx.sources, "homework", { status: "all", includeUnbooked: true, detail: true }, ctx.now) }),
  grades: (ctx) => ({ result: run(ctx.dataset, ctx.sources, "grades", {}, ctx.now) }),
  mail: (ctx) => ({ result: run(ctx.dataset, ctx.sources, "mail", { limit: 100 }, ctx.now) }),
};

/** 逐源同步状态：只取该范围自己的来源，时间与相对时间文案复用 agent-query.js。 */
function provenance(payload, scope, sources, now) {
  const snapshot = payload.snapshot;
  const rows = (SCOPE_SOURCES[scope] ?? []).map((wire) => {
    const state = sources[wire] ?? null;
    const fetchedAt = state?.fetchedAt ?? null;
    return {
      source: wire,
      label: LABELS[wire] ?? wire,
      reported: state !== null,
      status: state?.status ?? null,
      reason: state?.reason ?? null,
      fetchedAt,
      syncedAt: fetchedAt == null ? null : clockText(fetchedAt),
      age: fetchedAt == null ? null : ageText(now - fetchedAt),
      stale: fetchedAt != null && now - fetchedAt > STALE_AFTER_HOURS * 3600,
      failed: FAILED_STATUSES.includes(state?.status),
      unknown: fetchedAt == null,
    };
  });
  const newest = rows.filter((row) => row.fetchedAt != null).sort((a, b) => b.fetchedAt - a.fetchedAt)[0] ?? null;
  const deviceName = snapshot.origins?.[scope] ?? null;
  const part = (snapshot.parts ?? []).find((p) => p.deviceName === deviceName) ?? null;
  return {
    deviceName,
    sources: rows,
    staleAfterHours: STALE_AFTER_HOURS,
    // 学校数据实际同步时间优先；没有就退回快照时间（页面会写明这是快照时间）。
    updatedAt: newest ? { epoch: newest.fetchedAt, text: newest.syncedAt, age: newest.age, source: newest.label, stale: newest.stale } : null,
    snapshot: part ? { deviceName: part.deviceName, snapshotId: part.snapshotId, sequence: part.sequence,
      generatedAt: part.generatedAt, uploadedAt: part.uploadedAt, receivedAt: part.receivedAt } : null,
  };
}

function buildSection(def, payload, ctx) {
  const snapshot = payload.snapshot;
  const section = {
    id: def.id, scope: def.scope, title: def.title, description: def.description,
    state: "ready", message: null, authorizedDevices: [],
  };
  const allowed = payload.device?.scopes ?? [];
  if (!snapshot.scopes.includes(def.scope)) {
    // 严格按快照实际携带的范围渲染：未授权的范围不取数据，也不显示任何来源细节。
    section.state = allowed.includes(def.scope) ? "not_synced" : "disabled";
    section.message = section.state === "disabled" ? DISABLED_MESSAGE : NOT_SYNCED_MESSAGE;
    section.authorizedDevices = (payload.devices ?? []).filter((d) => (d.scopes ?? []).includes(def.scope)).map((d) => d.deviceName);
    return section;
  }
  const { result, blocks, notes } = BUILDERS[def.id](ctx);
  section.today = result.today;
  section.currentWeek = result.currentWeek ?? null;
  section.query = result.query;
  section.summary = result.summary;
  section.notes = (notes ?? result.notes ?? []).filter((note) => !AGENT_ONLY_NOTES.has(note));
  if (def.id === "schedule") section.coverage = ctx.status.summary.schedule;
  if (result.items) section.items = result.items;
  if (blocks) section.blocks = blocks;
  if (result.error) {
    section.state = "error";
    section.message = result.error.message;
  }
  section.provenance = provenance(payload, def.scope, ctx.sources, ctx.now);
  return section;
}

/**
 * @param payload service.latestSnapshot() 的返回值
 * @param now Unix 秒
 */
export function buildDashboard(payload, now) {
  const snapshot = payload?.snapshot ?? null;
  const devices = (payload?.devices ?? []).map((d) => ({
    deviceId: d.deviceId, deviceName: d.deviceName, deviceKind: d.deviceKind,
    lastSeenAt: d.lastSeenAt ?? null, scopes: d.scopes ?? [],
  }));
  const model = {
    schemaVersion: SNAPSHOT_SCHEMA_VERSION,
    templateVersion: TEMPLATE_VERSION,
    now,
    today: null,
    timeZone: TIME_ZONE,
    currentWeek: null,
    devices,
    authorizedScopes: payload?.device?.scopes ?? [],
    snapshot: null,
    sections: [],
  };
  const placeholder = (state, message) => DASHBOARD_SECTIONS.map((def) => ({
    id: def.id, scope: def.scope, title: def.title, description: def.description, state, message, authorizedDevices: [],
  }));
  if (!snapshot) {
    model.sections = placeholder("no_snapshot", NO_SNAPSHOT_MESSAGE);
    return model;
  }
  model.snapshot = {
    snapshotId: snapshot.snapshotId, sequence: snapshot.sequence,
    generatedAt: snapshot.generatedAt, uploadedAt: snapshot.uploadedAt, receivedAt: snapshot.receivedAt,
    scopes: snapshot.scopes ?? [],
    parts: (snapshot.parts ?? []).map((p) => ({ deviceId: p.deviceId, deviceName: p.deviceName,
      snapshotId: p.snapshotId, sequence: p.sequence, generatedAt: p.generatedAt, uploadedAt: p.uploadedAt, receivedAt: p.receivedAt })),
  };
  if (snapshot.schemaVersion !== SNAPSHOT_SCHEMA_VERSION) {
    model.sections = placeholder("schema_mismatch", SCHEMA_MESSAGE);
    return model;
  }
  const dataset = snapshot.data ?? {};
  const sources = Object.fromEntries(Object.entries(snapshot.sources ?? {})
    .map(([name, s]) => [name, { fetchedAt: s.fetchedAt ?? null, status: s.status ?? null, reason: s.reason ?? null }]));
  const status = run(dataset, sources, "status", {}, now);
  model.today = status.today;
  model.currentWeek = status.currentWeek ?? null;
  const ctx = { dataset, sources, now, status };
  model.sections = DASHBOARD_SECTIONS.map((def) => buildSection(def, payload, ctx));
  return model;
}
