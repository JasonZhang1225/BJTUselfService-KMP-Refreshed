// 远程服务核心：只依赖 D1 形状的数据库接口（prepare().bind().first()/all()/run()），
// 便于在 Sites/D1 上运行，也能在本地用 node:sqlite 适配器做真实 SQL 测试。

import {
  LIMITS, OPERATIONS, requireAssignmentId, requireAttachmentId, requireAttachmentKey, validateAttachmentMeta, MAX_ACTIVE_DEVICES, PROTOCOL_VERSION, ProtocolError, SCOPES, TEMPLATE_VERSION,
  bad, requireId, requireInt, requireObject, requireProtocol,
  validatePairRequest, validateScopes, validateSnapshot, validateTaskRequest, validateTaskResult,
  MANUAL_ASSIGNMENT_SCHEMA_VERSION, validateManualAssignmentPut, validateManualAssignmentDelete,
  USER_STATE_SCHEMA_VERSION, validateUserStatePut,
} from "./protocol.js";
import { COMMAND_SCOPES, SCOPE_SOURCES, liveCalendarKinds, liveQueryAllowed, permittedSources, scopedTaskData } from "./query.js";

const CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const PAIR_FAILURE_WINDOW_SECONDS = 10 * 60;
const PAIR_FAILURE_LIMIT = 10;
const POLL_PERSIST_SECONDS = 15;
const POLL_GRACE_SECONDS = 30;
// 旧客户端不报周期，按其配置允许的最长间隔判断。
const MAX_POLL_INTERVAL_SECONDS = 300;
const TERMINAL = ["succeeded", "partial", "failed"];
// 认证后也可能撤权或暂停。入队、领取、续租与交回均在写入语句中复核。
const taskAccess = `EXISTS (SELECT 1 FROM devices WHERE device_id = ? AND scopes_revision = ?
    AND device_kind = 'desktop' AND revoked_at IS NULL)
  AND NOT EXISTS (SELECT 1 FROM template_meta WHERE key = 'queries_paused' AND value = 'true')`;

function base64url(bytes) {
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export async function sha256Hex(text) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function randomBytes(length) {
  const bytes = new Uint8Array(length);
  crypto.getRandomValues(bytes);
  return bytes;
}

export const randomId = (bytes = 16) => base64url(randomBytes(bytes));

function randomCode() {
  // 32 个字符恰好整除 256，没有取模偏差。
  return [...randomBytes(8)].map((b) => CODE_ALPHABET[b % CODE_ALPHABET.length]).join("");
}

/** 常量时间比较两个十六进制摘要。 */
export function digestEquals(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i += 1) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

function parseJson(text, fallback) {
  try {
    return JSON.parse(text);
  } catch {
    return fallback;
  }
}

/** 一组快照中最近收到的那份的序号与时间。 */
function latestMeta(snaps) {
  const row = [...snaps].sort((x, y) => y.row.received_at - x.row.received_at)[0].row;
  return { snapshotId: row.snapshot_id, sequence: row.sequence, generatedAt: row.generated_at, uploadedAt: row.uploaded_at, receivedAt: row.received_at };
}

function pollingView(device, now) {
  const lastPollAt = device.last_poll_at ?? null;
  const intervalSeconds = device.poll_interval_seconds ?? null;
  if (device.device_kind === "mobile") return { state: "unsupported", lastPollAt, intervalSeconds };
  const elapsed = lastPollAt == null ? null : now - lastPollAt;
  const freshFor = (intervalSeconds ?? MAX_POLL_INTERVAL_SECONDS) + POLL_GRACE_SECONDS;
  const state = elapsed == null ? "never" : elapsed >= 0 && elapsed <= freshFor ? "active" : "stale";
  return { state, lastPollAt, intervalSeconds };
}

function taskView(row) {
  if (!row) return null;
  return {
    requestId: row.request_id,
    deviceId: row.device_id,
    accountBindingId: row.account_binding_id,
    operation: row.operation,
    arguments: parseJson(row.arguments_json, {}),
    createdAt: row.created_at,
    expiresAt: row.expires_at,
    status: row.status,
    attempt: row.attempt,
    completedAt: row.completed_at ?? null,
    result: row.result_json ? parseJson(row.result_json, null) : null,
    resultCleared: row.result_cleared_at != null,
  };
}

function manualItem(row) {
  return { id: row.id, courseId: row.course_id, courseName: row.course_name, title: row.title, project: row.project,
    dueEpoch: row.due_epoch, createdAt: row.created_at, updatedAt: row.updated_at, revision: row.revision, deleted: row.deleted === 1,
    completed: row.completed === 1 };
}

const manualRevisionConflict = () => new ProtocolError(409, "revision_conflict", "手动作业修订已变化，请重新读取后处理冲突");
const manualDeviceFilter = `d.device_id = ? AND d.account_binding_id = ? AND d.scopes_revision = ? AND d.revoked_at IS NULL
  AND EXISTS (SELECT 1 FROM json_each(d.scopes_json) WHERE value = 'assignments')`;
const manualDeviceWriteGuard = `AND EXISTS (SELECT 1 FROM devices d WHERE ${manualDeviceFilter})`;
const manualDeviceArgs = device => [device.device_id, device.account_binding_id, device.scopes_revision];

function requireManualScope(device) {
  if (device && !parseJson(device.scopes_json, []).includes("assignments")) {
    throw new ProtocolError(403, "scope_denied", "设备未获得作业范围授权");
  }
}

/** 远程快照来源名 → Agent 数据集里的作业来源名。 */
const ASSIGNMENT_WIRE = Object.freeze({ homework: "course_platform", phyvlab: "phyvlab", citel: "citel" });

/**
 * 按具体来源合并作业范围。physicsLab 只提供约课信息，作业条目已经带有 enrollment，
 * 因此不把 physicsLab 当作作业条目来源。来源状态仍由调用方统一合并。
 */
function mergeAssignmentScope(picks) {
  const items = [];
  const seen = new Set();
  const infoBySource = new Map();
  for (const { source, snap } of picks) {
    const wire = ASSIGNMENT_WIRE[source];
    if (!wire) continue;
    const section = snap.body.data?.assignments;
    if (!section) continue;
    const info = (section.sources ?? []).find((entry) => entry.source === wire);
    if (info && !infoBySource.has(wire)) infoBySource.set(wire, info);
    for (const item of section.items ?? []) {
      if (item?.source !== wire || seen.has(item.id)) continue;
      seen.add(item.id);
      items.push(item);
    }
  }
  for (const wire of Object.values(ASSIGNMENT_WIRE)) {
    if (!infoBySource.has(wire)) infoBySource.set(wire, { source: wire, label: wire, enabled: false });
  }
  const order = ["course_platform", "phyvlab", "citel"];
  return { sources: order.map((wire) => infoBySource.get(wire)), items };
}

/** 按具体来源合并课表范围；课程、物理实验、演示实验各自取最新设备。 */
function mergeScheduleScope(picks) {
  const sessions = [];
  const seen = new Set();
  const froms = [];
  const tos = [];
  let base = null;
  for (const { source, snap } of picks) {
    const section = snap.body.data?.schedule;
    if (!section) continue;
    if (!base || source === "courses") base = section;
    if (section.from) froms.push(section.from);
    if (section.to) tos.push(section.to);
    for (const session of section.sessions ?? []) {
      if (session?.source !== source) continue;
      const key = [session.source, session.kind, session.date, session.start, session.end, session.title].join("\u0000");
      if (seen.has(key)) continue;
      seen.add(key);
      sessions.push(session);
    }
  }
  if (!base) return null;
  sessions.sort((a, b) => String(a.date ?? "").localeCompare(String(b.date ?? "")) ||
    String(a.start ?? "").localeCompare(String(b.start ?? "")) ||
    String(a.end ?? "").localeCompare(String(b.end ?? "")) ||
    String(a.title ?? "").localeCompare(String(b.title ?? "")));
  froms.sort();
  tos.sort();
  return {
    from: froms[0] ?? base.from,
    to: tos[tos.length - 1] ?? base.to,
    currentWeek: base.currentWeek ?? null,
    academicCalendar: base.academicCalendar ?? "inferred",
    weeks: base.weeks ?? [],
    sessions,
    ...(base.selectionSchedule ? { selectionSchedule: base.selectionSchedule } : {}),
  };
}

export class RemoteService {
  /**
   * @param db D1Database 形状的对象
   * @param options.now 返回 Unix 秒，测试可注入
   */
  constructor(db, { now = () => Math.floor(Date.now() / 1000) } = {}) {
    this.db = db;
    this.now = now;
  }

  q(sql, ...args) {
    return this.db.prepare(sql).bind(...args);
  }

  // ---------- 拥有者：配对 ----------

  async createPairingCode() {
    const now = this.now();
    const code = randomCode();
    await this.q("INSERT INTO pairing_codes (code_hash, created_at, expires_at) VALUES (?, ?, ?)",
      await sha256Hex(code), now, now + LIMITS.pairingTtlSeconds).run();
    return { pairingCode: code, expiresAt: now + LIMITS.pairingTtlSeconds };
  }

  async reservePairAttempt(input, address, now) {
    // 在一次 SQL 写入中占用额度，避免并发错码互相覆盖。没有受信地址时按设备绑定隔离。
    const source = address ? `ip:${address}` : `device:${input.accountBindingId}`;
    const key = `pair_failures:${await sha256Hex(source)}`;
    const expired = now - PAIR_FAILURE_WINDOW_SECONDS;
    const row = await this.q(`INSERT INTO template_meta (key, value) VALUES (?, json_object('start', ?, 'count', 1))
      ON CONFLICT(key) DO UPDATE SET value = CASE WHEN json_extract(value, '$.start') <= ?
        THEN excluded.value ELSE json_set(value, '$.count', json_extract(value, '$.count') + 1) END
      WHERE json_extract(value, '$.start') <= ? OR json_extract(value, '$.count') < ? RETURNING value`,
      key, now, expired, expired, PAIR_FAILURE_LIMIT).first();
    if (!row) throw new ProtocolError(429, "pairing_locked", "配对失败次数过多，请 10 分钟后在 Site 重新生成配对码");
    return { key, start: JSON.parse(row.value).start };
  }

  /**
   * 设备用一次性配对码换取设备令牌（只返回这一次，Site 只存摘要）。
   * 一个 Site 可同时绑定电脑和手机（最多 MAX_ACTIVE_DEVICES 台）。同名同类型的旧绑定视为同一台设备重新配对，
   * 连同其未完成任务一起撤销；超出上限时撤销最早的绑定。
   */
  async pairDevice(body, address = null) {
    const input = validatePairRequest(body);
    const now = this.now();
    const attempt = await this.reservePairAttempt(input, address, now);
    const codeHash = await sha256Hex(input.pairingCode);
    // 先占用：只有一个并发请求能把同一配对码标记为已用。
    const claimed = await this.q(
      "UPDATE pairing_codes SET used_at = ?, attempts = attempts + 1 WHERE code_hash = ? AND used_at IS NULL AND expires_at > ? AND attempts < ? RETURNING code_hash",
      now, codeHash, now, LIMITS.pairingMaxAttempts).first();
    if (!claimed) {
      throw new ProtocolError(403, "pairing_invalid", "配对码无效、已过期或已使用");
    }
    const deviceId = `dev_${randomId(12)}`;
    const deviceToken = `bjtud_${randomId(32)}`;
    const sameDevice = "SELECT device_id FROM devices WHERE revoked_at IS NULL AND device_name = ? AND device_kind = ?";
    const accountMatches = "EXISTS (SELECT 1 FROM template_meta WHERE key = 'school_account_hash' AND value = ?)";
    const results = await this.db.batch([
      this.q(`UPDATE template_meta SET value = json_set(value, '$.count', json_extract(value, '$.count') - 1)
        WHERE key = ? AND json_extract(value, '$.start') = ?`, attempt.key, attempt.start),
      this.q("INSERT INTO template_meta (key, value) VALUES ('school_account_hash', ?) ON CONFLICT(key) DO NOTHING", input.schoolAccountHash),
      this.q(`UPDATE tasks SET status = 'revoked', completed_at = ?, result_json = NULL WHERE device_id IN (${sameDevice}) AND ${accountMatches}`,
        now, input.deviceName, input.deviceKind, input.schoolAccountHash),
      this.q(`DELETE FROM snapshots WHERE device_id IN (${sameDevice}) AND ${accountMatches}`,
        input.deviceName, input.deviceKind, input.schoolAccountHash),
      this.q(`DELETE FROM attachments WHERE device_id IN (${sameDevice}) AND ${accountMatches}`,
        input.deviceName, input.deviceKind, input.schoolAccountHash),
      this.q(`UPDATE devices SET revoked_at = ? WHERE device_id IN (${sameDevice}) AND ${accountMatches}`,
        now, input.deviceName, input.deviceKind, input.schoolAccountHash),
      this.q(`INSERT INTO devices (device_id, token_hash, device_name, account_binding_id, protocol_version, created_at, last_seen_at, scopes_json, scopes_revision, device_kind)
              SELECT ?, ?, ?, ?, ?, ?, ?, ?, 1, ? WHERE ${accountMatches}`,
        deviceId, await sha256Hex(deviceToken), input.deviceName, input.accountBindingId, PROTOCOL_VERSION, now, now, JSON.stringify(input.scopes), input.deviceKind, input.schoolAccountHash),
    ]);
    if (!results.at(-1).meta.changes) {
      throw new ProtocolError(409, "school_account_mismatch", "此 Site 已绑定另一学校账号，请切换到原账号或使用另一个 Site");
    }
    const overflow = (await this.activeDevices()).slice(MAX_ACTIVE_DEVICES);
    for (const old of overflow) await this.revokeDevice(old.device_id);
    return { protocolVersion: PROTOCOL_VERSION, deviceId, deviceToken, accountBindingId: input.accountBindingId, scopes: input.scopes, scopesRevision: 1, templateVersion: TEMPLATE_VERSION, deviceKind: input.deviceKind };
  }

  // ---------- 设备 ----------

  /** 校验 `Authorization: Bearer <设备令牌>`；撤销或未知令牌一律 401（设备进入需重新配对状态）。 */
  async authenticateDevice(authorization, protocolHeader) {
    const match = /^Bearer (bjtud_[A-Za-z0-9_-]{20,80})$/.exec(authorization ?? "");
    if (!match) throw new ProtocolError(401, "unauthorized", "缺少设备令牌");
    if (protocolHeader !== undefined && protocolHeader !== null) requireProtocol(Number(protocolHeader));
    const device = await this.q("SELECT * FROM devices WHERE token_hash = ? AND revoked_at IS NULL", await sha256Hex(match[1])).first();
    if (!device) throw new ProtocolError(401, "unauthorized", "设备令牌无效或已撤销，请重新配对");
    return device;
  }

  async heartbeat(device) {
    const now = this.now();
    if (device.last_seen_at == null || now - device.last_seen_at >= LIMITS.heartbeatPersistSeconds) {
      await this.q("UPDATE devices SET last_seen_at = ? WHERE device_id = ?", now, device.device_id).run();
      device.last_seen_at = now;
    }
  }

  /** 上传最新完整快照：同一 snapshotId 重传幂等；序号不大于已存的视为旧快照拒收。 */
  async putSnapshot(device, body, rawLength) {
    if (rawLength > LIMITS.snapshotBytes) throw new ProtocolError(413, "too_large", "快照超过大小上限");
    const input = validateSnapshot(body, device);
    const now = this.now();
    const existing = await this.q("SELECT snapshot_id, sequence FROM snapshots WHERE device_id = ?", device.device_id).first();
    if (existing && existing.snapshot_id === input.snapshotId) {
      if (existing.sequence !== input.sequence) throw new ProtocolError(409, "snapshot_conflict", "同一快照 ID 的序号不一致");
      return { snapshotId: input.snapshotId, sequence: input.sequence, stored: false, duplicate: true };
    }
    if (existing && input.sequence <= existing.sequence) {
      throw new ProtocolError(409, "stale_snapshot", `序号 ${input.sequence} 不大于已存的 ${existing.sequence}`);
    }
    const result = await this.q(`INSERT INTO snapshots (device_id, snapshot_id, sequence, schema_version, generated_at, uploaded_at, received_at, body_json)
        SELECT ?, ?, ?, ?, ?, ?, ?, ?
        WHERE EXISTS (SELECT 1 FROM devices WHERE device_id = ? AND scopes_revision = ? AND revoked_at IS NULL)
        ON CONFLICT(device_id) DO UPDATE SET snapshot_id = excluded.snapshot_id, sequence = excluded.sequence,
          schema_version = excluded.schema_version, generated_at = excluded.generated_at, uploaded_at = excluded.uploaded_at,
          received_at = excluded.received_at, body_json = excluded.body_json
        WHERE excluded.sequence > snapshots.sequence`,
      device.device_id, input.snapshotId, input.sequence, body.schemaVersion, input.generatedAt, input.uploadedAt, now, JSON.stringify(body),
      device.device_id, device.scopes_revision).run();
    if ((result.meta?.changes ?? 0) === 0) throw new ProtocolError(409, "stale_snapshot", "已有更新的快照");
    await this.heartbeat(device);
    return { snapshotId: input.snapshotId, sequence: input.sequence, stored: true, duplicate: false };
  }

  /**
   * 增量上传：只针对这台设备自己的快照行。基线不是当前快照时回 base_mismatch，设备改传全量；
   * 合并后按全量同样校验，不存在“差异绕过范围或大小限制”。同 snapshotId 重传幂等。
   */
  async patchSnapshot(device, patch, rawLength) {
    if (rawLength > LIMITS.snapshotBytes) throw new ProtocolError(413, "too_large", "差异超过大小上限");
    requireObject(patch, "body");
    const row = await this.q("SELECT snapshot_id, sequence, body_json FROM snapshots WHERE device_id = ?", device.device_id).first();
    if (row && row.snapshot_id === patch.snapshotId) {
      if (row.sequence !== patch.sequence) throw new ProtocolError(409, "snapshot_conflict", "同一快照 ID 的序号不一致");
      return { snapshotId: patch.snapshotId, sequence: patch.sequence, stored: false, duplicate: true };
    }
    if (!row || row.snapshot_id !== patch.baseSnapshotId || row.sequence !== patch.baseSequence) {
      throw new ProtocolError(409, "base_mismatch", "差异的基线不是当前快照，请上传全量");
    }
    const merged = applySnapshotPatch(parseJson(row.body_json, null), patch);
    if (!merged) throw new ProtocolError(409, "base_mismatch", "差异无法应用到当前快照，请上传全量");
    const text = JSON.stringify(merged);
    return this.putSnapshot(device, merged, new TextEncoder().encode(text).length);
  }

  // ---------- 手动作业：独立于快照，owner 与获授权的设备共用修订 CAS ----------

  async manualStorageReady(required = true) {
    const row = await this.q("SELECT value FROM template_meta WHERE key = 'manual_assignment_schema'").first();
    if (row?.value === String(MANUAL_ASSIGNMENT_SCHEMA_VERSION)) return true;
    if (!required) return false;
    if (row) throw new ProtocolError(426, "manual_schema_mismatch", "手动作业资源版本不一致，请更新服务端");
    throw new ProtocolError(503, "manual_storage_unavailable", "请更新服务端并执行手动作业数据库迁移");
  }

  async manualItems(includeDeleted) {
    const sql = `SELECT * FROM manual_assignments ${includeDeleted ? "" : "WHERE deleted = 0"} ORDER BY id`;
    return ((await this.q(sql).all()).results ?? []).map(manualItem);
  }

  async manualDeviceRows(device, id = null) {
    // A LEFT JOIN distinguishes an empty resource from a revoked/outdated authorization.
    const join = id === null ? '1 = 1' : 'm.id = ?';
    const { results } = await this.q(`SELECT m.* FROM devices d LEFT JOIN manual_assignments m ON ${join}
      WHERE ${manualDeviceFilter} ORDER BY m.id`, ...(id === null ? [] : [id]), ...manualDeviceArgs(device)).all();
    if (!results?.length) {
      const live = await this.q("SELECT device_id FROM devices WHERE device_id = ? AND revoked_at IS NULL", device.device_id).first();
      if (!live) throw new ProtocolError(401, "unauthorized", "设备令牌无效或已撤销，请重新配对");
      throw new ProtocolError(403, "scope_denied", "设备授权已变更，请重试");
    }
    return results.filter(row => row.id != null);
  }

  async listManualAssignments(device = null) {
    requireManualScope(device);
    await this.manualStorageReady();
    const items = device ? (await this.manualDeviceRows(device)).map(manualItem) : await this.manualItems(true);
    return { protocolVersion: PROTOCOL_VERSION, schemaVersion: MANUAL_ASSIGNMENT_SCHEMA_VERSION, items };
  }

  async findManualAssignment(id, device) {
    return device ? (await this.manualDeviceRows(device, id))[0] : this.q("SELECT * FROM manual_assignments WHERE id = ?", id).first();
  }

  async putManualAssignment(body, device = null) {
    requireManualScope(device);
    const { baseRevision, item } = validateManualAssignmentPut(body);
    await this.manualStorageReady();
    const current = await this.findManualAssignment(item.id, device);
    if (current?.revision === item.revision) {
      if (Object.entries(manualItem(current)).every(([key, value]) => item[key] === value)) return manualItem(current);
      throw manualRevisionConflict();
    }
    if ((current?.revision ?? null) !== baseRevision || current?.deleted) throw manualRevisionConflict();
    if (current && current.created_at !== item.createdAt) throw bad("bad_request", "createdAt 不能更改");

    const fields = [item.courseId, item.courseName, item.title, item.project, item.dueEpoch, item.updatedAt, item.revision, Number(item.completed)];
    const guard = device ? manualDeviceWriteGuard : "";
    const args = device ? manualDeviceArgs(device) : [];
    const row = current ? await this.q(`UPDATE manual_assignments SET course_id = ?, course_name = ?, title = ?, project = ?,
      due_epoch = ?, updated_at = ?, revision = ?, completed = ? WHERE id = ? AND revision = ? AND deleted = 0 ${guard} RETURNING *`,
      ...fields, item.id, baseRevision, ...args).first() : await this.q(`INSERT OR IGNORE INTO manual_assignments
      (course_id, course_name, title, project, due_epoch, updated_at, revision, completed, id, created_at, deleted)
      SELECT ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0 WHERE (SELECT count(*) FROM manual_assignments) < ? ${guard} RETURNING *`,
      ...fields, item.id, item.createdAt, LIMITS.manualAssignmentRows, ...args).first();
    if (row) return manualItem(row);
    // Concurrent retry of the same write may have won between the read and CAS. Recheck authorization as well.
    const latest = await this.findManualAssignment(item.id, device);
    if (latest && Object.entries(manualItem(latest)).every(([key, value]) => item[key] === value)) return manualItem(latest);
    if (!current && !latest) throw new ProtocolError(409, "manual_quota_reached", "手动作业达到存储上限（含已删除记录）");
    throw manualRevisionConflict();
  }

  async deleteManualAssignment(body, device = null) {
    requireManualScope(device);
    const { id, baseRevision, revision } = validateManualAssignmentDelete(body);
    await this.manualStorageReady();
    const guard = device ? manualDeviceWriteGuard : "";
    const args = device ? manualDeviceArgs(device) : [];
    const row = await this.q(`UPDATE manual_assignments SET deleted = 1, revision = ?, updated_at = MAX(updated_at, ?)
      WHERE id = ? AND revision = ? AND deleted = 0 ${guard} RETURNING *`, revision, this.now(), id, baseRevision, ...args).first();
    if (row) return manualItem(row);
    const latest = await this.findManualAssignment(id, device);
    if (latest?.revision === revision && latest.deleted === 1) return manualItem(latest);
    if (!latest) throw new ProtocolError(404, "manual_not_found", "手动作业不存在");
    throw manualRevisionConflict();
  }

  /** 手动作业可用时返回未删除条目；缺少迁移时返回空数组，不影响快照/Dashboard 的其余部分。 */
  async manualItemsIfReady() {
    if (!await this.manualStorageReady(false)) return [];
    return this.manualItems(false);
  }

  // ---------- 轻量用户态：作业忽略/完成覆盖与回放续播，按 key 的 LWW ----------

  async userSyncReady(required = true) {
    const row = await this.q("SELECT value FROM template_meta WHERE key = 'user_sync_schema'").first();
    if (row?.value === String(USER_STATE_SCHEMA_VERSION)) return true;
    if (!required) return false;
    if (row) throw new ProtocolError(426, "user_state_schema_mismatch", "用户态同步格式不一致，请更新服务端");
    throw new ProtocolError(503, "user_state_storage_unavailable", "请更新服务端并执行 0007 数据库迁移");
  }

  async assignmentOverrideRows(includeCleared = true) {
    const sql = `SELECT assignment_key, state, updated_at FROM user_assignment_overrides
      ${includeCleared ? "" : "WHERE state <> 'cleared'"} ORDER BY assignment_key`;
    return (await this.q(sql).all()).results ?? [];
  }

  async playbackProgressRows() {
    const { results } = await this.q("SELECT lesson_key, position_ms, duration_ms, updated_at FROM playback_progress ORDER BY lesson_key").all();
    return results ?? [];
  }

  async currentUserStateScopes(device) {
    if (!device) return SCOPES;
    const row = await this.q("SELECT scopes_json, scopes_revision FROM devices WHERE device_id = ? AND account_binding_id = ? AND revoked_at IS NULL",
      device.device_id, device.account_binding_id).first();
    if (!row) throw new ProtocolError(401, "unauthorized", "设备令牌无效或已撤销，请重新配对");
    if (row.scopes_revision !== device.scopes_revision) throw new ProtocolError(409, "scopes_changed", "数据范围已变化，请重新同步");
    return parseJson(row.scopes_json, []);
  }

  async userState(device = null) {
    await this.userSyncReady();
    const scopes = await this.currentUserStateScopes(device);
    const assignmentOverrides = scopes.includes("assignments")
      ? (await this.assignmentOverrideRows()).map((row) => ({
        assignmentKey: row.assignment_key, state: row.state, updatedAt: row.updated_at,
      })) : [];
    const playbackProgress = scopes.includes("playback")
      ? (await this.playbackProgressRows()).map((row) => ({
        lessonKey: row.lesson_key, positionMs: row.position_ms,
        durationMs: row.duration_ms ?? null, updatedAt: row.updated_at,
      })) : [];
    if (device) await this.currentUserStateScopes(device);
    return { protocolVersion: PROTOCOL_VERSION, schemaVersion: USER_STATE_SCHEMA_VERSION, assignmentOverrides, playbackProgress };
  }

  /** 全部覆盖（含 cleared 墓碑）；查询用它压掉旧快照里已清除的 ignored 标记。 */
  async assignmentOverrides() {
    if (!await this.userSyncReady(false)) return [];
    return (await this.assignmentOverrideRows(true)).map((row) => ({
      assignmentKey: row.assignment_key, state: row.state, updatedAt: row.updated_at,
    }));
  }

  async allowSnapshotOverrides() {
    // Once history has been pruned, a cached ignored flag cannot distinguish a retired clear from an active override.
    return !await this.q("SELECT 1 FROM template_meta WHERE key = 'assignment_tombstones_pruned'").first();
  }

  async mergeUserState(body, device = null) {
    const input = validateUserStatePut(body);
    await this.userSyncReady();
    const scopes = await this.currentUserStateScopes(device);
    const required = [];
    if (input.assignmentOverrides.length) required.push("assignments");
    if (input.playbackProgress.length) required.push("playback");
    if (required.some((scope) => !scopes.includes(scope))) {
      throw new ProtocolError(403, "scope_denied", "设备未获得作业或回放范围授权");
    }
    // D1 batch 是事务。每条写入都以同一组实时授权为条件，避免请求校验后设备被撤销或退权。
    const guard = device ? `EXISTS (SELECT 1 FROM devices d WHERE d.device_id = ? AND d.account_binding_id = ?
      AND d.scopes_revision = ? AND d.revoked_at IS NULL
      AND NOT EXISTS (SELECT 1 FROM json_each(?) wanted WHERE wanted.value NOT IN (SELECT value FROM json_each(d.scopes_json))))` : "1";
    const guardArgs = device ? [...manualDeviceArgs(device), JSON.stringify(required)] : [];
    const statements = [];
    if (input.assignmentOverrides.length) {
      // App 使用同一优先级：cleared > ignored > completed。
      const rank = (column) => `CASE ${column} WHEN 'cleared' THEN 2 WHEN 'ignored' THEN 1 ELSE 0 END`;
      // Clears free capacity before admitting new active keys. Existing active keys can always be updated.
      const cleared = input.assignmentOverrides.filter((entry) => entry.state === "cleared");
      const active = input.assignmentOverrides.filter((entry) => entry.state !== "cleared")
        .sort((a, b) => b.updatedAt - a.updatedAt || (a.assignmentKey < b.assignmentKey ? 1 : -1));
      for (const [entries, isClear] of [[cleared, true], [active, false]]) {
        for (let offset = 0; offset < entries.length; offset += 200) {
          const capacity = isClear ? "1" : `already_active OR SUM(1 - already_active) OVER (
            ORDER BY updated_at DESC, assignment_key DESC ROWS UNBOUNDED PRECEDING) <=
            MAX(0, ? - (SELECT COUNT(*) FROM user_assignment_overrides WHERE state <> 'cleared'))`;
          statements.push(this.q(`WITH incoming AS (
              SELECT json_extract(value, '$.assignmentKey') AS assignment_key,
                json_extract(value, '$.state') AS state, json_extract(value, '$.updatedAt') AS updated_at,
                EXISTS (SELECT 1 FROM user_assignment_overrides old
                  WHERE old.assignment_key = json_extract(value, '$.assignmentKey') AND old.state <> 'cleared') AS already_active
              FROM json_each(?)
            ), ranked AS (
              SELECT *, (${capacity}) AS fits FROM incoming
            )
            INSERT INTO user_assignment_overrides (assignment_key, state, updated_at)
            SELECT assignment_key, state, updated_at FROM ranked WHERE fits AND ${guard}
            ON CONFLICT(assignment_key) DO UPDATE SET state = excluded.state, updated_at = excluded.updated_at
            WHERE excluded.updated_at > user_assignment_overrides.updated_at
               OR (excluded.updated_at = user_assignment_overrides.updated_at
                   AND ${rank("excluded.state")} > ${rank("user_assignment_overrides.state")})`,
            JSON.stringify(entries.slice(offset, offset + 200)),
            ...(isClear ? [] : [LIMITS.userAssignmentOverrideRows]), ...guardArgs));
        }
      }
      statements.push(this.q(`INSERT INTO template_meta (key, value)
        SELECT 'assignment_tombstones_pruned', '1' WHERE ${guard}
          AND (SELECT COUNT(*) FROM user_assignment_overrides) > ?
          AND EXISTS (SELECT 1 FROM user_assignment_overrides WHERE state = 'cleared')
        ON CONFLICT(key) DO NOTHING`, ...guardArgs, LIMITS.userAssignmentOverrideRows));
      statements.push(this.q(`DELETE FROM user_assignment_overrides WHERE state = 'cleared' AND ${guard}
        AND assignment_key IN (SELECT assignment_key FROM user_assignment_overrides WHERE state = 'cleared'
          ORDER BY updated_at ASC, assignment_key ASC LIMIT MAX(0, (SELECT COUNT(*) FROM user_assignment_overrides) - ?))`,
        ...guardArgs, LIMITS.userAssignmentOverrideRows));
    }
    if (input.playbackProgress.length) {
      statements.push(this.q(`INSERT INTO playback_progress (lesson_key, position_ms, duration_ms, updated_at)
          SELECT json_extract(value, '$.lessonKey'), json_extract(value, '$.positionMs'),
            json_extract(value, '$.durationMs'), json_extract(value, '$.updatedAt')
          FROM json_each(?) WHERE ${guard}
          ON CONFLICT(lesson_key) DO UPDATE SET position_ms = excluded.position_ms,
            duration_ms = excluded.duration_ms, updated_at = excluded.updated_at
          WHERE excluded.updated_at > playback_progress.updated_at
             OR (excluded.updated_at = playback_progress.updated_at
                 AND (excluded.position_ms > playback_progress.position_ms OR
                   (excluded.position_ms = playback_progress.position_ms AND
                     COALESCE(excluded.duration_ms, -1) > COALESCE(playback_progress.duration_ms, -1))))`,
        JSON.stringify(input.playbackProgress), ...guardArgs));
      statements.push(this.q(`DELETE FROM playback_progress WHERE ${guard} AND lesson_key NOT IN (
          SELECT lesson_key FROM playback_progress ORDER BY updated_at DESC, lesson_key DESC LIMIT ?)`,
        ...guardArgs, LIMITS.playbackProgressRows));
    }
    if (statements.length) await this.db.batch(statements);
    return this.userState(device);
  }

  /** Only Agent reads overlay the manual resource; the owner snapshot remains byte-shape compatible. */
  async latestQuerySnapshot(command, requireManual = false) {
    const result = await this.latestSnapshot();
    if (!["homework", "calendar", "status"].includes(command)) return result;
    const extras = {};
    if (await this.manualStorageReady(requireManual)) extras.manualAssignments = await this.manualItems(false);
    if (await this.userSyncReady(false)) extras.assignmentOverrides = await this.assignmentOverrides();
    extras.allowSnapshotOverrides = await this.allowSnapshotOverrides();
    return Object.keys(extras).length ? { ...result, ...extras } : result;
  }

  // ---------- 附件：每台设备各管各的，不看其他设备 ----------

  async listAttachments(device) {
    const rows = (await this.q(`SELECT a.attachment_key AS key, a.size_bytes AS sizeBytes, a.chunk_count AS chunkCount,
        (SELECT COUNT(*) FROM attachment_chunks c WHERE c.device_id = a.device_id AND c.attachment_key = a.attachment_key) AS stored
      FROM attachments a WHERE a.device_id = ?`, device.device_id).all()).results ?? [];
    return { items: rows.map((r) => ({ key: r.key, sizeBytes: r.sizeBytes, complete: r.stored === r.chunkCount })) };
  }

  /** 登记附件元数据；重传同一 key 会先清掉旧分块，所以中断的上传可以从头再来。 */
  async putAttachment(device, key, body) {
    requireAttachmentKey(key);
    if (!parseJson(device.scopes_json, []).includes("assignments")) throw new ProtocolError(403, "scope_denied", "未授权作业上云");
    const meta = validateAttachmentMeta(body, key);
    const now = this.now();
    const stored = await this.q(`INSERT INTO attachments (device_id, attachment_key, assignment_id, attachment_id, name, content_type, size_bytes, chunk_count, created_at)
        SELECT ?, ?, ?, ?, ?, ?, ?, ?, ?
        WHERE EXISTS (SELECT 1 FROM devices WHERE device_id = ? AND scopes_revision = ? AND revoked_at IS NULL AND instr(scopes_json, 'assignments') > 0)
          AND COALESCE((SELECT SUM(size_bytes) FROM attachments WHERE device_id = ? AND attachment_key <> ?), 0) + ? <= ?
        ON CONFLICT(device_id, attachment_key) DO UPDATE SET assignment_id = excluded.assignment_id, attachment_id = excluded.attachment_id,
          name = excluded.name, content_type = excluded.content_type, size_bytes = excluded.size_bytes, chunk_count = excluded.chunk_count, created_at = excluded.created_at`,
      device.device_id, key, meta.assignmentId, meta.attachmentId, meta.name, meta.contentType, meta.sizeBytes, meta.chunkCount, now,
      device.device_id, device.scopes_revision, device.device_id, key, meta.sizeBytes, LIMITS.attachmentQuotaBytes).run();
    if ((stored.meta?.changes ?? 0) === 0) {
      const current = await this.q("SELECT scopes_revision, scopes_json, revoked_at FROM devices WHERE device_id = ?", device.device_id).first();
      if (!current || current.revoked_at != null || current.scopes_revision !== device.scopes_revision ||
          !parseJson(current.scopes_json, []).includes("assignments")) {
        throw new ProtocolError(409, "authorization_changed", "设备授权已变化");
      }
      const used = await this.q("SELECT COALESCE(SUM(size_bytes), 0) AS total FROM attachments WHERE device_id = ? AND attachment_key <> ?", device.device_id, key).first();
      if (used.total + meta.sizeBytes > LIMITS.attachmentQuotaBytes) throw new ProtocolError(413, "quota_exceeded", "附件总量超过上限");
      throw new ProtocolError(409, "attachment_conflict", "附件登记未能完成，请重试");
    }
    await this.q("DELETE FROM attachment_chunks WHERE device_id = ? AND attachment_key = ?", device.device_id, key).run();
    return { key };
  }

  async putAttachmentChunk(device, key, index, bytes) {
    requireAttachmentKey(key);
    const meta = await this.q("SELECT size_bytes, chunk_count FROM attachments WHERE device_id = ? AND attachment_key = ?", device.device_id, key).first();
    if (!meta) throw new ProtocolError(404, "not_found", "请先登记附件");
    requireInt(index, "index", 0, meta.chunk_count - 1);
    const expectedLength = Math.min(LIMITS.attachmentChunkBytes, meta.size_bytes - index * LIMITS.attachmentChunkBytes);
    if (expectedLength <= 0 || bytes.length !== expectedLength) throw new ProtocolError(413, "too_large", "分块大小与登记的附件不符");
    const stored = await this.q(`INSERT INTO attachment_chunks (device_id, attachment_key, chunk_index, data)
      SELECT ?, ?, ?, ? WHERE EXISTS (SELECT 1 FROM devices WHERE device_id = ? AND scopes_revision = ? AND revoked_at IS NULL AND instr(scopes_json, 'assignments') > 0)
      ON CONFLICT(device_id, attachment_key, chunk_index) DO UPDATE SET data = excluded.data`,
      device.device_id, key, index, bytes, device.device_id, device.scopes_revision).run();
    if ((stored.meta?.changes ?? 0) === 0) throw new ProtocolError(409, "authorization_changed", "设备授权已变化");
    return { key, index };
  }

  async deleteAttachment(device, key) {
    requireAttachmentKey(key);
    await this.q("DELETE FROM attachments WHERE device_id = ? AND attachment_key = ?", device.device_id, key).run();
    return { key };
  }

  /** 拥有者读取：在有权的设备里取完整的那份。 */
  async getAttachment(assignmentId, attachmentId) {
    await this.ensureQueriesAllowed();
    requireAssignmentId(assignmentId);
    requireAttachmentId(attachmentId);
    const allowed = (await this.activeDevices()).filter((d) => parseJson(d.scopes_json, []).includes("assignments"));
    for (const device of allowed) {
      const meta = await this.q("SELECT * FROM attachments WHERE device_id = ? AND assignment_id = ? AND attachment_id = ?", device.device_id, assignmentId, attachmentId).first();
      if (!meta) continue;
      const chunks = (await this.q("SELECT data FROM attachment_chunks WHERE device_id = ? AND attachment_key = ? ORDER BY chunk_index", device.device_id, meta.attachment_key).all()).results ?? [];
      if (chunks.length !== meta.chunk_count) continue;
      const bytes = new Uint8Array(meta.size_bytes);
      let offset = 0;
      for (const chunk of chunks) {
        const part = Uint8Array.from(chunk.data);
        if (offset + part.length > bytes.length) throw new ProtocolError(409, "attachment_corrupt", "附件数据与大小不符");
        bytes.set(part, offset);
        offset += part.length;
      }
      if (offset !== bytes.length) continue;
      return { name: meta.name, contentType: meta.content_type, sizeBytes: meta.size_bytes, bytes };
    }
    throw new ProtocolError(404, "attachment_not_available", "Site 上没有这个附件。超过 5 MB 的只能在电脑上用 homework show --out 下载；其余可用 request_assignment_detail 让电脑上传。");
  }

  /** 设备更新数据范围（关闭上云范围时立即生效，不必等下一次快照）。 */
  async updateScopes(device, body) {
    requireObject(body, "body");
    const scopes = validateScopes(body.scopes);
    if (body.scopesRevision == null && scopes.some(s => !parseJson(device.scopes_json, []).includes(s))) {
      throw new ProtocolError(409, "scopes_changed", "扩大数据范围需要带版本的明确授权，请更新电脑端");
    }
    const revision = body.scopesRevision == null ? device.scopes_revision + 1 : requireInt(body.scopesRevision, "scopesRevision", 1);
    const scopesJson = JSON.stringify(scopes);
    // 同版本重复请求幂等；新版本以条件写阻止晚到的旧请求覆盖。
    if (revision === device.scopes_revision && scopesJson === device.scopes_json) return { scopes, scopesRevision: revision };
    // 缩小授权时，保留仍有授权的单范围任务，作废跨范围查询和刷新。
    // 与权限、附件一起提交，避免旧请求删掉新授权后的附件。
    const changing = `SELECT device_id FROM devices WHERE device_id = ? AND scopes_revision < ? AND revoked_at IS NULL`;
    const keepOperations = OPERATIONS.filter(op => op !== "refresh_all" && op !== "query" && taskAllowed(op, {}, scopes));
    const keepCommands = Object.keys(COMMAND_SCOPES).filter(command =>
      COMMAND_SCOPES[command].length === 1 && liveQueryAllowed({ command }, scopes));
    const changes = [
      this.q(`UPDATE tasks SET status = 'revoked', completed_at = ?
        WHERE status IN ('queued', 'running')
          AND operation NOT IN (SELECT value FROM json_each(?))
          AND (operation <> 'query' OR COALESCE(json_extract(arguments_json, '$.command'), '') NOT IN (SELECT value FROM json_each(?)))
          AND device_id IN (${changing}
          AND EXISTS (SELECT 1 FROM json_each(scopes_json) WHERE value NOT IN (SELECT value FROM json_each(?))))`,
        this.now(), JSON.stringify(keepOperations), JSON.stringify(keepCommands), device.device_id, revision, scopesJson),
    ];
    if (!scopes.includes("assignments")) {
      changes.push(this.q(`DELETE FROM attachments WHERE device_id IN (${changing})`, device.device_id, revision));
    }
    changes.push(this.q(`UPDATE devices SET scopes_json = ?, scopes_revision = ?
      WHERE device_id = ? AND scopes_revision < ? AND revoked_at IS NULL`,
      scopesJson, revision, device.device_id, revision));
    const updated = await this.db.batch(changes);
    if (!updated.at(-1).meta.changes) {
      const current = await this.q("SELECT scopes_json, scopes_revision FROM devices WHERE device_id = ? AND revoked_at IS NULL", device.device_id).first();
      if (current?.scopes_revision === revision && current.scopes_json === scopesJson) return { scopes, scopesRevision: revision };
      throw new ProtocolError(409, "scopes_changed", "数据范围请求已过期，请使用最新范围版本");
    }
    return { scopes, scopesRevision: revision };
  }

  /** 轮询：原子领取最早一条可执行任务并设置租约；没有任务时只搭载心跳。 */
  async poll(device, body = {}) {
    requireObject(body, "body");
    const interval = body.pollIntervalSeconds == null ? null : requireInt(body.pollIntervalSeconds,
      "pollIntervalSeconds", 1, MAX_POLL_INTERVAL_SECONDS);
    const now = this.now();
    await this.heartbeat(device);
    if (device.device_kind === "desktop" &&
        (device.last_poll_at == null || now - device.last_poll_at >= POLL_PERSIST_SECONDS || interval !== device.poll_interval_seconds)) {
      await this.q(`UPDATE devices SET last_poll_at = ?, poll_interval_seconds = ?
        WHERE device_id = ? AND revoked_at IS NULL AND (last_poll_at IS NULL OR last_poll_at <= ?)`,
        now, interval, device.device_id, now).run();
    }
    const leaseId = `lease_${randomId(12)}`;
    const row = await this.q(`UPDATE tasks SET status = 'running', lease_id = ?, lease_until = ?, attempt = attempt + 1
        WHERE request_id = (
          SELECT request_id FROM tasks
          WHERE device_id = ? AND expires_at > ? AND attempt < ?
            AND (status = 'queued' OR (status = 'running' AND lease_until < ?))
          ORDER BY created_at LIMIT 1)
          AND (status = 'queued' OR (status = 'running' AND lease_until < ?))
          AND ${taskAccess}
        RETURNING *`,
      leaseId, now + LIMITS.leaseSeconds, device.device_id, now, LIMITS.maxAttempts, now, now,
      device.device_id, device.scopes_revision).first();
    const scopes = parseJson(device.scopes_json, []);
    let task = taskView(row);
    if (task && !taskAllowed(task.operation, task.arguments, scopes)) {
      // 升级之前排队、当前已无权领取的请求也不能发给设备。
      await this.q("UPDATE tasks SET status = 'revoked', completed_at = ? WHERE request_id = ? AND lease_id = ?",
        now, row.request_id, leaseId).run();
      task = null;
    }
    if (task?.operation === "query" && task.arguments.command === "calendar") {
      task.arguments.kinds = liveCalendarKinds(task.arguments, scopes);
    }
    return {
      protocolVersion: PROTOCOL_VERSION,
      serverTime: now,
      scopesRevision: device.scopes_revision,
      task: task ? { ...task, leaseId: row.lease_id, leaseUntil: row.lease_until } : null,
    };
  }

  async renewLease(device, requestId, body) {
    requireId(requestId, "requestId");
    requireObject(body, "body");
    const leaseId = requireId(body.leaseId, "leaseId");
    const seconds = requireInt(body.leaseSeconds ?? LIMITS.leaseSeconds, "leaseSeconds", 10, LIMITS.maxLeaseSeconds);
    const now = this.now();
    await this.authorizedTask(device, requestId);
    const row = await this.q(`UPDATE tasks SET lease_until = MIN(?, created_at + ? + ?)
        WHERE request_id = ? AND device_id = ? AND status = 'running' AND lease_id = ? AND lease_until >= ?
          AND ${taskAccess}
        RETURNING lease_until`,
      now + seconds, LIMITS.taskQueueTtlSeconds, LIMITS.maxLeaseSeconds, requestId, device.device_id, leaseId, now,
      device.device_id, device.scopes_revision).first();
    if (!row) throw new ProtocolError(409, "stale_lease", "租约已失效或已被重新领取");
    return { requestId, leaseUntil: row.lease_until };
  }

  async authorizedTask(device, requestId) {
    const row = await this.q("SELECT operation, arguments_json FROM tasks WHERE request_id = ? AND device_id = ?",
      requestId, device.device_id).first();
    if (!row) throw new ProtocolError(404, "not_found", "任务不存在");
    const scopes = parseJson(device.scopes_json, []);
    const args = parseJson(row.arguments_json, {});
    if (!taskAllowed(row.operation, args, scopes)) throw new ProtocolError(409, "stale_lease", "授权已撤销");
    return { operation: row.operation, args, scopes };
  }

  /**
   * 提交结果：至少一次交付，靠租约 ID 去重。同一租约重复提交幂等；
   * 租约被别人重新领取后，旧执行者的结果被拒，不能覆盖新租约。
   */
  async submitResult(device, requestId, body, rawLength) {
    requireId(requestId, "requestId");
    if (rawLength > LIMITS.resultBytes) throw new ProtocolError(413, "too_large", "结果超过大小上限");
    const input = validateTaskResult(body);
    const now = this.now();
    const { operation, args, scopes } = await this.authorizedTask(device, requestId);
    const data = scopedTaskData(operation, args, input.result, scopes);
    const resultJson = JSON.stringify({ status: input.status, data, error: input.error });
    const updated = await this.q(`UPDATE tasks SET status = ?, result_json = ?, completed_at = ?
        WHERE request_id = ? AND device_id = ? AND status = 'running' AND lease_id = ? AND lease_until >= ?
          AND ${taskAccess}
        RETURNING request_id`,
      input.status, resultJson, now, requestId, device.device_id, input.leaseId, now, device.device_id, device.scopes_revision).first();
    if (updated) return { requestId, accepted: true, duplicate: false };
    const current = await this.q("SELECT status, lease_id FROM tasks WHERE request_id = ? AND device_id = ?", requestId, device.device_id).first();
    if (current && TERMINAL.includes(current.status) && current.lease_id === input.leaseId) {
      return { requestId, accepted: true, duplicate: true };
    }
    if (!current) throw new ProtocolError(404, "not_found", "任务不存在");
    throw new ProtocolError(409, "stale_lease", "租约已失效、任务已过期或已被撤销");
  }

  // ---------- 拥有者：查询与管理 ----------

  /** 全部有效绑定，最新配对在前。 */
  async activeDevices() {
    return (await this.q("SELECT * FROM devices WHERE revoked_at IS NULL ORDER BY created_at DESC").all()).results ?? [];
  }

  /** 执行即时任务的电脑：最近在线的 desktop 绑定。手机不轮询，不能领取任务。 */
  async taskDevice() {
    return this.q("SELECT * FROM devices WHERE revoked_at IS NULL AND device_kind = 'desktop' ORDER BY COALESCE(last_seen_at, 0) DESC, created_at DESC LIMIT 1").first();
  }

  async queriesPaused() {
    const row = await this.q("SELECT value FROM template_meta WHERE key = 'queries_paused'").first();
    return row?.value === "true";
  }

  async setQueriesPaused(paused) {
    const changes = [this.q("INSERT INTO template_meta (key, value) VALUES ('queries_paused', ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
      paused ? "true" : "false")];
    if (paused) changes.push(this.q("UPDATE tasks SET status = 'revoked', completed_at = ? WHERE status IN ('queued', 'running')", this.now()));
    await this.db.batch(changes);
    return { paused };
  }

  async ensureQueriesAllowed() {
    if (await this.queriesPaused()) throw new ProtocolError(423, "queries_paused", "拥有者已暂停远程查询");
  }

  /** 创建即时任务；相同幂等键返回已有任务，不重复入队。 */
  async createTask(body, { requirePolling = false } = {}) {
    await this.ensureQueriesAllowed();
    const input = validateTaskRequest(body);
    const now = this.now();
    const desktops = requirePolling ? (await this.activeDevices()).filter(d => d.device_kind === "desktop") : [];
    const pollingDesktops = desktops.filter(d => pollingView(d, now).state === "active")
      .sort((a, b) => b.last_poll_at - a.last_poll_at);
    const currentPoller = pollingDesktops.find(d => taskAllowed(input.operation, input.arguments, parseJson(d.scopes_json, [])))
      ?? pollingDesktops[0];
    const argsJson = JSON.stringify(input.arguments);
    // 普通拥有者 API 保留按设备排队。MCP 的幂等键在有效电脑间可复用，避免更换轮询目标时重复执行。
    const keyFilter = requirePolling
      ? "idempotency_key = ? AND device_id IN (SELECT device_id FROM devices WHERE revoked_at IS NULL AND device_kind = 'desktop')"
      : "idempotency_key = ? AND device_id = ?";
    const findExisting = (...keys) => this.q(`SELECT * FROM tasks WHERE ${keyFilter} ORDER BY created_at, rowid LIMIT 1`, ...keys).first();
    const reused = async (row) => {
      if (!row) throw new ProtocolError(409, "task_conflict", "任务状态已变化，请重新查看设备状态");
      if (row.operation !== input.operation || row.arguments_json !== argsJson) {
        throw new ProtocolError(409, "idempotency_conflict", "相同幂等键对应不同的请求");
      }
      const view = await this.getTask(row.request_id);
      return { ...view, created: false };
    };
    if (requirePolling) {
      const existing = await findExisting(input.idempotencyKey);
      if (existing) return reused(existing);
    }
    const device = currentPoller ?? await this.taskDevice();
    if (!device) throw new ProtocolError(409, "no_device", "还没有绑定可以执行即时查询的电脑（手机只在刷新时上传快照）");
    const scopes = parseJson(device.scopes_json, []);
    if (!taskAllowed(input.operation, input.arguments, scopes)) {
      throw new ProtocolError(403, "scope_denied", "查询超出设备授权范围，请在电脑端“允许上云的数据”里开启");
    }
    if (requirePolling && !currentPoller) {
      throw new ProtocolError(409, "device_not_polling", "Site 未收到电脑的近期任务轮询，未创建即时任务。已同步的快照仍可直接读取。");
    }
    const keys = requirePolling ? [input.idempotencyKey] : [input.idempotencyKey, device.device_id];
    const requestId = `req_${randomId(12)}`;
    const inserted = await this.q(`INSERT INTO tasks (request_id, idempotency_key, device_id, account_binding_id, operation, arguments_json, created_at, expires_at, status)
        SELECT ?, ?, ?, ?, ?, ?, ?, ?, 'queued' WHERE NOT EXISTS (SELECT 1 FROM tasks WHERE ${keyFilter})
          AND ${taskAccess}
        ON CONFLICT(device_id, idempotency_key) DO NOTHING RETURNING *`,
      requestId, input.idempotencyKey, device.device_id, device.account_binding_id, input.operation,
      argsJson, now, now + LIMITS.taskQueueTtlSeconds, ...keys, device.device_id, device.scopes_revision).first();
    if (!inserted) return reused(await findExisting(...keys));
    return { ...(requirePolling ? this.taskPollingView(inserted, device) : taskView(inserted)), created: true };
  }

  taskPollingView(row, device) {
    const now = this.now();
    const polling = pollingView(device, now);
    const leaseActive = row.status === "running" && row.lease_until >= now;
    const canBeClaimed = (row.status === "queued" || row.status === "running") &&
      row.expires_at > now && row.attempt < LIMITS.maxAttempts && polling.state === "active";
    const view = taskView(row);
    if (view.result?.data) {
      view.result.data = scopedTaskData(view.operation, view.arguments, view.result.data, parseJson(device.scopes_json, []));
    }
    return { ...view, polling, waitForResult: leaseActive || canBeClaimed };
  }

  async getTask(requestId) {
    await this.ensureQueriesAllowed();
    requireId(requestId, "requestId");
    const row = await this.q("SELECT * FROM tasks WHERE request_id = ?", requestId).first();
    if (!row) throw new ProtocolError(404, "not_found", "任务不存在或已清理");
    const device = (await this.activeDevices()).find((d) => d.device_id === row.device_id);
    if (!device) return { ...taskView({ ...row, result_json: null }), status: "revoked", waitForResult: false };
    const scopes = parseJson(device.scopes_json, []);
    const args = parseJson(row.arguments_json, {});
    if (!taskAllowed(row.operation, args, scopes)) throw new ProtocolError(403, "scope_denied", "任务数据范围已撤销");
    return this.taskPollingView(row, device);
  }

  /**
   * 合并后的最新快照：同一上云范围里，按具体数据来源分别取同步时间最新的那台设备，
   * 再合并成该范围的数据。这样手机只刷新了作业时，不会把电脑较新的 CITEL / 物理在线数据顶掉。
   * 每台设备仍只保留自己的整包快照；授权一旦撤销，对应来源立即不可读。
   */
  async latestSnapshot() {
    await this.ensureQueriesAllowed();
    const devices = await this.activeDevices();
    if (!devices.length) return { device: null, devices: [], snapshot: null };
    const rows = (await this.q(`SELECT * FROM snapshots WHERE device_id IN (${devices.map(() => "?").join(",")})`,
      ...devices.map((d) => d.device_id)).all()).results ?? [];
    const snaps = rows.map((row) => {
      const device = devices.find((d) => d.device_id === row.device_id);
      return { row, device, body: parseJson(row.body_json, null), allowed: parseJson(device.scopes_json, []) };
    }).filter((s) => s.body);
    for (const snap of snaps) {
      const section = snap.body.data?.assignments;
      if (!section || typeof section !== "object" || !Array.isArray(section.items)) {
        if (snap.body.data) delete snap.body.data.assignments;
        continue;
      }
      section.sources = Array.isArray(section.sources)
        ? section.sources.filter((info) => info && typeof info.enabled === "boolean")
        : [];
      section.items = section.items.filter((item) => item && typeof item === "object" && !Array.isArray(item));
    }
    const union = SCOPES.filter((scope) => devices.some((d) => parseJson(d.scopes_json, []).includes(scope)));
    const primary = (await this.taskDevice()) ?? [...devices].sort((x, y) => (y.last_seen_at ?? 0) - (x.last_seen_at ?? 0))[0];
    const view = { ...this.deviceView(primary), scopes: union };

    /** 某范围某来源的候选快照：设备当前仍授权该范围，且快照里确实带了这个范围。 */
    const candidates = (scope) => snaps.filter((s) =>
      s.allowed.includes(scope) && (s.body.scopes ?? []).includes(scope) && s.body.data?.[scope] !== undefined);
    const sourceAt = (snap, source) => snap.body.sources?.[source]?.fetchedAt ?? 0;
    const pick = (scope, source) => {
      let list = candidates(scope);
      if (!list.length) return null;
      // 作业来源在 App 里被关闭时不应仅凭旧的同步时间赢得合并，否则会把另一台设备的条目顶掉。
      if (scope === "assignments" && ASSIGNMENT_WIRE[source]) {
        const wire = ASSIGNMENT_WIRE[source];
        const rank = (snap) => {
          const section = snap.body.data.assignments;
          const info = section?.sources.find((entry) => entry.source === wire);
          if (info) return info.enabled ? 3 : 0;
          return section?.items?.some((item) => item.source === wire) ? 2 : 1;
        };
        const best = Math.max(...list.map(rank));
        list = list.filter((snap) => rank(snap) === best);
      }
      list.sort((x, y) => (sourceAt(y, source) - sourceAt(x, source)) ||
        (y.row.generated_at - x.row.generated_at) || (y.row.received_at - x.row.received_at));
      return list[0];
    };

    const data = {};
    const origins = {};
    const sourceOrigins = [];
    const used = new Set();
    const scopePicks = new Map();

    for (const scope of SCOPES) {
      // 图书馆座位预约不是刷新来源，按快照生成时间取最新一份，不经来源状态合并。
      if (scope === "library") {
        const candidates = snaps.filter((s) => s.allowed.includes(scope) && (s.body.scopes ?? []).includes(scope) && s.body.data?.library !== undefined);
        if (!candidates.length) continue;
        candidates.sort((x, y) => (y.row.generated_at - x.row.generated_at) || (y.row.received_at - x.row.received_at));
        const snap = candidates[0];
        data.library = snap.body.data.library;
        used.add(snap);
        sourceOrigins.push({ scope, source: scope, deviceName: snap.device.device_name });
        origins[scope] = snap.device.device_name;
        scopePicks.set(scope, [{ source: scope, snap }]);
        continue;
      }
      const picks = SCOPE_SOURCES[scope].map((source) => ({ source, snap: pick(scope, source) })).filter((p) => p.snap);
      if (!picks.length) continue;
      // 所有来源都来自同一份快照时直接保留原对象，避免丢失该范围里未来新增的字段。
      const uniqueSnaps = new Set(picks.map((p) => p.snap));
      let section = null;
      if (uniqueSnaps.size === 1) section = picks[0].snap.body.data[scope];
      else if (scope === "assignments") section = mergeAssignmentScope(picks);
      else if (scope === "schedule") section = mergeScheduleScope(picks);
      else section = picks[0].snap.body.data[scope];
      if (section === null || section === undefined) continue;

      data[scope] = section;
      scopePicks.set(scope, picks);
      for (const { source, snap } of picks) {
        used.add(snap);
        sourceOrigins.push({ scope, source, deviceName: snap.device.device_name });
      }
      // 顶层 origins 保持字符串：取该范围里最新来源所在设备，便于旧页面/插件直接展示。
      const latest = [...picks].sort((x, y) => (sourceAt(y.snap, y.source) - sourceAt(x.snap, x.source)) ||
        (y.snap.row.generated_at - x.snap.row.generated_at))[0];
      origins[scope] = latest.snap.device.device_name;
    }

    // 逐来源状态取实际合并进数据的那些来源；被关闭的来源不能凭旧时间冒充最新状态。
    const sources = {};
    for (const picks of scopePicks.values()) {
      for (const { source, snap } of picks) {
        const state = snap.body.sources?.[source];
        if (state && (sources[source] === undefined || (state.fetchedAt ?? 0) > (sources[source].fetchedAt ?? 0))) sources[source] = state;
      }
    }

    if (!Object.keys(data).length) return { device: view, devices: devices.map((d) => this.deviceView(d)), snapshot: null };
    const usedList = [...used];
    return {
      device: view,
      devices: devices.map((d) => this.deviceView(d)),
      // 顶层的序号与时间取最近收到的那份；每台设备的快照另列在 parts。
      snapshot: { ...latestMeta(usedList), schemaVersion: 2, scopes: SCOPES.filter((scope) => data[scope] !== undefined),
        data, sources, origins, sourceOrigins,
        parts: usedList.map((u) => ({ deviceId: u.device.device_id, deviceName: u.device.device_name, ...latestMeta([u]) })) },
    };
  }

  deviceView(device) {
    return {
      deviceId: device.device_id,
      deviceName: device.device_name,
      deviceKind: device.device_kind ?? "desktop",
      createdAt: device.created_at,
      revokedAt: device.revoked_at ?? null,
      lastSeenAt: device.last_seen_at ?? null,
      polling: pollingView(device, this.now()),
      scopes: parseJson(device.scopes_json, []),
      scopesRevision: device.scopes_revision,
    };
  }

  async status() {
    const devices = (await this.q("SELECT * FROM devices ORDER BY created_at DESC LIMIT 20").all()).results ?? [];
    const taskDevice = await this.taskDevice();
    const active = await this.activeDevices();
    const snapshots = active.length ? ((await this.q(`SELECT device_id, snapshot_id, sequence, generated_at, uploaded_at, received_at, body_json FROM snapshots WHERE device_id IN (${active.map(() => "?").join(",")})`,
      ...active.map((d) => d.device_id)).all()).results ?? []) : [];
    const counts = (await this.q("SELECT status, COUNT(*) AS n FROM tasks GROUP BY status").all()).results ?? [];
    const latestRefresh = taskDevice ? await this.q("SELECT request_id, idempotency_key, status, created_at, completed_at, expires_at FROM tasks WHERE device_id = ? AND operation = 'refresh_all' ORDER BY created_at DESC, rowid DESC LIMIT 1", taskDevice.device_id).first() : null;
    // 逐源同步时间：每个来源取各设备里最新的一份（只看该设备仍授权的来源）。
    const sources = {};
    for (const row of snapshots) {
      const device = active.find((d) => d.device_id === row.device_id);
      const allowed = permittedSources(parseJson(device.scopes_json, []));
      for (const [name, state] of Object.entries(parseJson(row.body_json, {})?.sources ?? {})) {
        if (allowed.includes(name) && (sources[name] === undefined || (state.fetchedAt ?? 0) > (sources[name].fetchedAt ?? 0))) sources[name] = state;
      }
    }
    const newest = [...snapshots].sort((x, y) => y.received_at - x.received_at)[0];
    return {
      templateVersion: TEMPLATE_VERSION,
      protocolVersion: PROTOCOL_VERSION,
      serverTime: this.now(),
      queriesPaused: await this.queriesPaused(),
      devices: devices.map((d) => this.deviceView(d)),
      taskDeviceId: taskDevice?.device_id ?? null,
      taskPollingAvailable: active.some(d => pollingView(d, this.now()).state === "active"),
      snapshot: newest ? {
        snapshotId: newest.snapshot_id,
        sequence: newest.sequence,
        generatedAt: newest.generated_at,
        uploadedAt: newest.uploaded_at,
        receivedAt: newest.received_at,
        sources,
      } : null,
      snapshots: snapshots.map((row) => ({
        deviceId: row.device_id,
        deviceName: active.find((d) => d.device_id === row.device_id)?.device_name ?? null,
        generatedAt: row.generated_at,
        receivedAt: row.received_at,
      })),
      tasks: Object.fromEntries(counts.map((c) => [c.status, c.n])),
      latestRefreshTask: latestRefresh ? {
        requestId: latestRefresh.request_id, idempotencyKey: latestRefresh.idempotency_key,
        status: latestRefresh.status, createdAt: latestRefresh.created_at,
        completedAt: latestRefresh.completed_at ?? null, expiresAt: latestRefresh.expires_at,
      } : null,
    };
  }

  async revokeDevice(deviceId) {
    requireId(deviceId, "deviceId");
    const now = this.now();
    await this.db.batch([
      this.q("UPDATE tasks SET status = 'revoked', completed_at = ?, result_json = NULL WHERE device_id = ?", now, deviceId),
      this.q("UPDATE devices SET revoked_at = COALESCE(revoked_at, ?) WHERE device_id = ?", now, deviceId),
      this.q("DELETE FROM snapshots WHERE device_id = ?", deviceId),
      this.q("DELETE FROM attachments WHERE device_id = ?", deviceId),
    ]);
    return { deviceId, revoked: true };
  }

  /** 清除云端数据（含手动作业及墓碑）；设备绑定保留（撤销另行操作）。 */
  async clearData() {
    const deletions = [this.q("DELETE FROM snapshots"), this.q("DELETE FROM tasks"), this.q("DELETE FROM attachments")];
    if (await this.q("SELECT value FROM template_meta WHERE key = 'manual_assignment_schema'").first()) {
      deletions.push(this.q("DELETE FROM manual_assignments"));
    }
    if (await this.q("SELECT value FROM template_meta WHERE key = 'user_sync_schema'").first()) {
      deletions.push(this.q("DELETE FROM user_assignment_overrides"));
      deletions.push(this.q("DELETE FROM playback_progress"));
      deletions.push(this.q("DELETE FROM template_meta WHERE key = 'assignment_tombstones_pruned'"));
    }
    if (Number((await this.q("SELECT value FROM template_meta WHERE key='schema_migration'").first())?.value) >= 8) {
      deletions.push(this.q("DELETE FROM vault_transfer"), this.q("DELETE FROM private_vault"));
    }
    await this.db.batch(deletions);
    return { cleared: true };
  }

  /** 有界批次清理；由定时任务和拥有者请求顺带触发，不依赖页面持续打开。 */
  async cleanup() {
    const now = this.now();
    const n = LIMITS.cleanupBatch;
    if (Number((await this.q("SELECT value FROM template_meta WHERE key='schema_migration'").first())?.value) >= 8) {
      await this.q("DELETE FROM vault_transfer WHERE expires_at<=?", now).run();
    }
    const results = await this.db.batch([
      this.q(`UPDATE tasks SET status = 'expired', completed_at = ? WHERE rowid IN (
          SELECT rowid FROM tasks WHERE (status = 'queued' AND expires_at <= ?)
            OR (status = 'running' AND lease_until < ? AND (attempt >= ? OR expires_at <= ?)) LIMIT ?)`,
        now, now, now, LIMITS.maxAttempts, now, n),
      this.q(`UPDATE tasks SET result_json = NULL, result_cleared_at = ? WHERE rowid IN (
          SELECT rowid FROM tasks WHERE result_json IS NOT NULL AND completed_at < ? LIMIT ?)`,
        now, now - LIMITS.resultRetentionSeconds, n),
      this.q("DELETE FROM tasks WHERE rowid IN (SELECT rowid FROM tasks WHERE created_at < ? LIMIT ?)", now - LIMITS.taskRetentionSeconds, n),
      this.q("DELETE FROM pairing_codes WHERE rowid IN (SELECT rowid FROM pairing_codes WHERE expires_at < ? LIMIT ?)", now - 3600, n),
      this.q(`DELETE FROM template_meta WHERE key IN (SELECT key FROM template_meta
        WHERE key GLOB 'pair_failures:*' AND json_extract(value, '$.start') <= ? LIMIT ?)`,
        now - PAIR_FAILURE_WINDOW_SECONDS, n),
    ]);
    return {
      expired: results[0].meta?.changes ?? 0,
      resultsCleared: results[1].meta?.changes ?? 0,
      tasksDeleted: results[2].meta?.changes ?? 0,
      pairingCodesDeleted: results[3].meta?.changes ?? 0,
    };
  }
}

export { bad };

function identifiedItems(section) {
  return Array.isArray(section?.items) && section.items.every((item) => typeof item?.id === "string") ? section.items : null;
}

/** 把差异合并回完整快照；与 KMP diffRemoteSnapshot 对应。数据对不上返回 null，由设备改传全量。 */
export function applySnapshotPatch(base, patch) {
  if (!base || typeof base.data !== "object") return null;
  const data = { ...base.data };
  for (const key of patch.remove ?? []) delete data[key];
  for (const [key, value] of Object.entries(patch.set ?? {})) data[key] = value;
  for (const [key, change] of Object.entries(patch.items ?? {})) {
    const previous = identifiedItems(data[key]);
    if (!previous || !Array.isArray(change.order) || !Array.isArray(change.upsert)) return null;
    const byId = new Map(previous.map((item) => [item.id, item]));
    for (const item of change.upsert) {
      if (typeof item?.id !== "string") return null;
      byId.set(item.id, item);
    }
    if (change.order.some((id) => !byId.has(id))) return null;
    data[key] = { ...data[key], items: change.order.map((id) => byId.get(id)) };
  }
  const { baseSnapshotId, baseSequence, set, remove, items, ...envelope } = patch;
  return { ...envelope, data };
}

/** 即时任务在当前授权下是否允许（与 KMP remoteTaskAllowed 一致）。 */
function taskAllowed(operation, args, scopes) {
  if (operation === "query") return liveQueryAllowed(args, scopes);
  if (operation === "citel_problem" || operation === "assignment_detail") return scopes.includes("assignments");
  if (operation === "mail_message") return scopes.includes("mail");
  return operation === "refresh_all";
}
