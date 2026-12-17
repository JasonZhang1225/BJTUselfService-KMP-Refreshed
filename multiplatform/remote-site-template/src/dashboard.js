// 数据总览（私人 Site 的 /dashboard 页面用）。
// 把 service.latestSnapshot() 的结果整理成"分区 + 来源 + 更新时间"的展示模型：
//   - 内容（课程、考试、作业、成绩、邮件）全部由 src/agent-query.js 计算，日期、状态与文案与 App / CLI 同一套口径；
//   - 这里只负责分区、授权状态（未开启上云 / 已授权未同步 / 无快照）、来源设备与逐源同步时间；
//   - 不新增任何数据通道：页面只读拥有者接口，不内联敏感数据，也不展示凭据。
import { AgentQueryError, DUE_NOTE, SOURCES_NOTE, SOURCE_LABELS, STALE_AFTER_HOURS, TIME_ZONE,
  ageText, agentQueryError, clockText, parseAgentQuery, runAgentQuery,
  withAssignmentOverrides, withManualAssignments } from "./agent-query.js";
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

/** 给查询结果补上原始 epoch 与手动作业 ID，供页面排序、筛选与编辑使用（不改变 Agent 查询契约）。 */
function enrichAssignments(result, dataset) {
  if (!result?.items) return result;
  const rawById = new Map((dataset.assignments?.items ?? []).map((item) => [item.id, item]));
  for (const item of result.items) {
    const raw = rawById.get(item.id);
    if (!raw) continue;
    if (raw.due?.epoch != null) item.dueEpoch = raw.due.epoch;
    if (raw.open?.epoch != null) item.openEpoch = raw.open.epoch;
    if (item.source === "manual") {
      item.manualId = item.id.slice("manual:".length);
      item.completed = raw.submitted === true;
    }
  }
  return result;
}

/** 各分区的查询。schedule 额外给出"App 缓存的当前教学周"，用于快照早于今天时仍能看到课表。 */
const BUILDERS = {
  schedule({ dataset, sources, now }) {
    const kinds = ["class", "lab"];
    const primary = run(dataset, sources, "calendar", { range: "this_week", kinds }, now);
    const blocks = [];
    let notes = primary.notes ?? [];
    if (!primary.error) blocks.push({ label: "本周", from: primary.query.from, to: primary.query.to, days: primary.days });
    // 下周预览：复用同一条 calendar 查询与时区口径，不新增后端数据协议。
    const nextWeek = run(dataset, sources, "calendar", { range: "next_week", kinds }, now);
    if (!nextWeek.error) {
      if (!primary.error) blocks.push({ label: "下周", from: nextWeek.query.from, to: nextWeek.query.to, days: nextWeek.days });
      notes = [...new Set([...notes, ...(nextWeek.notes ?? [])])];
    }
    const week = dataset.schedule?.currentWeek ?? null;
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
  // 全部作业（含没有预约的物理实验）与快照里已有的题面、链接、附件；页面默认只筛未交。
  assignments: (ctx) => ({
    result: enrichAssignments(run(ctx.dataset, ctx.sources, "homework", { status: "all", includeUnbooked: true, detail: true }, ctx.now), ctx.dataset),
  }),
  grades: (ctx) => ({ result: run(ctx.dataset, ctx.sources, "grades", {}, ctx.now) }),
  mail: (ctx) => ({ result: run(ctx.dataset, ctx.sources, "mail", { limit: 100 }, ctx.now) }),
  // 首屏 DDL：未来 7 天、未交且未截止，已包含手动作业。
  ddl: (ctx) => ({ result: enrichAssignments(run(ctx.dataset, ctx.sources, "homework", { range: "next_7_days", status: "pending" }, ctx.now), ctx.dataset) }),
};

/** 逐源同步状态：只取该范围自己的来源，时间与相对时间文案复用 agent-query.js。 */
function provenance(payload, scope, sources, now, manualItems = []) {
  const snapshot = payload.snapshot;
  const sourceOrigins = snapshot.sourceOrigins ?? [];
  const deviceForSource = (source) => sourceOrigins.find((entry) => entry.scope === scope && entry.source === source)?.deviceName ?? null;
  const rows = (SCOPE_SOURCES[scope] ?? []).map((wire) => {
    const state = sources[wire] ?? null;
    const fetchedAt = state?.fetchedAt ?? null;
    return {
      source: wire,
      label: LABELS[wire] ?? wire,
      deviceName: deviceForSource(wire),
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
  if (scope === "assignments" && manualItems.length) {
    rows.push({
      source: "manual", label: "手动作业", deviceName: "本站", reported: true, status: "success", reason: null,
      fetchedAt: null, syncedAt: null, age: null, stale: false, failed: false, unknown: false,
    });
  }
  const newest = rows.filter((row) => row.fetchedAt != null).sort((a, b) => b.fetchedAt - a.fetchedAt)[0] ?? null;
  const deviceNames = [...new Set(rows.map((row) => row.deviceName).filter(Boolean))];
  const deviceName = deviceNames.length ? deviceNames.join("、") : (snapshot.origins?.[scope] ?? null);
  const parts = (snapshot.parts ?? []).filter((p) => deviceNames.includes(p.deviceName));
  const part = parts.sort((a, b) => b.receivedAt - a.receivedAt)[0] ?? null;
  return {
    deviceName,
    sources: rows,
    staleAfterHours: STALE_AFTER_HOURS,
    // 学校数据实际同步时间优先；没有就退回快照时间（页面会写明这是快照时间）。
    updatedAt: newest ? { epoch: newest.fetchedAt, text: newest.syncedAt, age: newest.age, source: newest.label, stale: newest.stale } : null,
    snapshot: part ? { deviceName: part.deviceName, snapshotId: part.snapshotId, sequence: part.sequence,
      generatedAt: part.generatedAt, uploadedAt: part.uploadedAt, receivedAt: part.receivedAt } : null,
    parts: parts.map((p) => ({ deviceName: p.deviceName, generatedAt: p.generatedAt, receivedAt: p.receivedAt })),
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
    if (def.id !== "assignments") return section;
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
  if (def.id === "assignments") {
    section.manualItems = (ctx.manualItems ?? []).filter((item) => !item.deleted);
    section.manualSummary = {
      total: section.manualItems.length,
      completed: section.manualItems.filter((item) => item.completed).length,
    };
    section.manualSummary.pending = section.manualSummary.total - section.manualSummary.completed;
  }
  if (result.error) {
    section.state = "error";
    section.message = result.error.message;
  }
  if (section.state === "ready") section.provenance = provenance(payload, def.scope, ctx.sources, ctx.now, ctx.manualItems);
  return section;
}

/**
 * @param payload service.latestSnapshot() 的返回值
 * @param now Unix 秒
 * @param manual service.manualItemsIfReady() 的返回值（不含墓碑）
 */
export function buildDashboard(payload, now, manual = [], overrides = []) {
  const snapshot = payload?.snapshot ?? null;
  const manualItems = (Array.isArray(manual) ? manual : []).filter((item) => item && !item.deleted);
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
    authorizedScopes: payload?.device?.scopes ?? (manualItems.length ? ["assignments"] : []),
    snapshot: null,
    manualAssignments: manualItems,
    assignmentOverrides: overrides,
    ddl: { items: [], total: 0, error: null },
    sections: [],
  };
  const placeholder = (state, message) => DASHBOARD_SECTIONS.map((def) => ({
    id: def.id, scope: def.scope, title: def.title, description: def.description, state, message, authorizedDevices: [],
  }));
  // 没有快照但 owner 已建手动作业时，仍让作业分区可用；其余分区照常给出配对引导。
  const effectiveSnapshot = snapshot ?? (manualItems.length ? {
    schemaVersion: SNAPSHOT_SCHEMA_VERSION, scopes: ["assignments"], data: {}, sources: {}, origins: {}, sourceOrigins: [], parts: [],
  } : null);
  if (!effectiveSnapshot) {
    model.sections = placeholder("no_snapshot", NO_SNAPSHOT_MESSAGE);
    return model;
  }
  if (snapshot) {
    model.snapshot = {
      snapshotId: snapshot.snapshotId, sequence: snapshot.sequence,
      generatedAt: snapshot.generatedAt, uploadedAt: snapshot.uploadedAt, receivedAt: snapshot.receivedAt,
      scopes: snapshot.scopes ?? [],
      parts: (snapshot.parts ?? []).map((p) => ({ deviceId: p.deviceId, deviceName: p.deviceName,
        snapshotId: p.snapshotId, sequence: p.sequence, generatedAt: p.generatedAt, uploadedAt: p.uploadedAt, receivedAt: p.receivedAt })),
    };
  }
  if (effectiveSnapshot.schemaVersion !== SNAPSHOT_SCHEMA_VERSION) {
    model.sections = placeholder("schema_mismatch", SCHEMA_MESSAGE);
    return model;
  }
  const withManual = manualItems.length
    ? withManualAssignments(effectiveSnapshot.data ?? {}, manualItems) : (effectiveSnapshot.data ?? {});
  const dataset = withAssignmentOverrides(withManual, overrides, payload?.allowSnapshotOverrides);
  const sources = Object.fromEntries(Object.entries(effectiveSnapshot.sources ?? {})
    .map(([name, s]) => [name, { fetchedAt: s.fetchedAt ?? null, status: s.status ?? null, reason: s.reason ?? null }]));
  const status = run(dataset, sources, "status", {}, now);
  model.today = status.today;
  model.currentWeek = status.currentWeek ?? null;
  const ctx = { dataset, sources, now, status, manualItems };
  const ddl = BUILDERS.ddl(ctx).result;
  model.ddl = {
    items: ddl.items ?? [],
    total: ddl.summary?.shown ?? 0,
    error: ddl.error ?? null,
    notes: (ddl.notes ?? []).filter((note) => !AGENT_ONLY_NOTES.has(note)),
  };
  const effectivePayload = snapshot ? payload : {
    ...payload,
    device: { ...(payload?.device ?? {}), scopes: ["assignments"] },
    snapshot: effectiveSnapshot,
  };
  model.sections = DASHBOARD_SECTIONS.map((def) => {
    if (!snapshot && def.id !== "assignments") {
      return { id: def.id, scope: def.scope, title: def.title, description: def.description,
        state: "no_snapshot", message: NO_SNAPSHOT_MESSAGE, authorizedDevices: [] };
    }
    return buildSection(def, effectivePayload, ctx);
  });
  return model;
}
