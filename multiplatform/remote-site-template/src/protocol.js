import { validateAgentQuery as validateQuery } from "./query.js";

// 远程协议常量与输入校验。与 KMP 端 agent/remote/RemoteProtocol.kt 一一对应；
// 两边共享 fixtures/ 下的脱敏样例，改字段时同时改两边并更新样例。

export const PROTOCOL_VERSION = 1;
/** 2：data 为 Agent 数据集（与电脑端 CLI 同一结构，见 src/agent-query.js）。 */
export const SNAPSHOT_SCHEMA_VERSION = 2;
export const MANUAL_ASSIGNMENT_SCHEMA_VERSION = 2;
/** 轻量用户态资源（作业忽略/完成覆盖、回放续播）的 schema；与快照、手动作业各自独立。 */
export const USER_STATE_SCHEMA_VERSION = 1;
/** npm/plugin package release, kept aligned with the App's current development line. */
export const RELEASE_VERSION = "2.0.5-Beta";
/** Monotonic Site-template fingerprint; distinguishes this template from earlier 2.0.4 builds. */
export const TEMPLATE_VERSION = "2.0.4";

/** 设备类型：desktop 常驻并领取即时任务；mobile 只在 App 刷新后上传快照。 */
export const DEVICE_KINDS = Object.freeze(["desktop", "mobile"]);
export const MAX_ACTIVE_DEVICES = 5;

/** 允许上云的数据范围。grades、mail（收件箱摘要）默认不上传，由用户在电脑端单独开启。 */
export const SCOPES = Object.freeze(["schedule", "exams", "assignments", "grades", "mail", "library", "playback"]);
export const DEFAULT_SCOPES = Object.freeze(["schedule", "exams", "assignments"]);

/** 与 RefreshSource.wire 一致的来源名。 */
export const SOURCES = Object.freeze([
  "home", "mailUnread", "homework", "exams", "courses", "grades",
  "physicsLab", "physicsDemo", "citel", "phyvlab",
]);
export const SOURCE_STATUSES = Object.freeze(["success", "failed", "skipped", "needs_user_action"]);

/** 即时任务操作白名单；不接受任意命令、路径、脚本、URL 或 SQL。 */
export const OPERATIONS = Object.freeze(["query", "refresh_all", "citel_problem", "mail_message", "assignment_detail"]);
export const TASK_STATUSES = Object.freeze(["queued", "running", "succeeded", "partial", "failed", "expired", "revoked"]);
export const RESULT_STATUSES = Object.freeze(["succeeded", "partial", "failed"]);
export const FRESHNESS = Object.freeze(["local", "latest"]);

export const LIMITS = Object.freeze({
  snapshotBytes: 1024 * 1024,
  /** 附件：单个不超过 5 MiB，按 1 MiB 分块存（D1 单行放不下整个文件）；每台设备总量有上限。 */
  attachmentBytes: 5 * 1024 * 1024,
  attachmentChunkBytes: 1024 * 1024,
  attachmentQuotaBytes: 64 * 1024 * 1024,
  resultBytes: 256 * 1024,
  requestBytes: 16 * 1024,
  manualAssignmentRows: 2000, // Full-list protocol: includes tombstones, never silently truncates.
  userStateBytes: 256 * 1024,
  userAssignmentOverrideRows: 2000,
  playbackProgressRows: 500,
  pairingTtlSeconds: 10 * 60,
  pairingMaxAttempts: 5,
  taskQueueTtlSeconds: 5 * 60,
  leaseSeconds: 120,
  maxLeaseSeconds: 600,
  maxAttempts: 3,
  resultRetentionSeconds: 24 * 3600,
  taskRetentionSeconds: 7 * 24 * 3600,
  heartbeatPersistSeconds: 60,
  minPollIntervalSeconds: 1,
  cleanupBatch: 100,
});

export class ProtocolError extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

export const bad = (code, message) => new ProtocolError(400, code, message);

const ID_PATTERN = /^[A-Za-z0-9_-]{8,64}$/;
const NAME_PATTERN = /^[^\u0000-\u001f]{1,64}$/;

export function requireObject(value, field) {
  if (value === null || typeof value !== "object" || Array.isArray(value)) throw bad("bad_request", `${field} 必须是对象`);
  return value;
}

export function requireId(value, field) {
  if (typeof value !== "string" || !ID_PATTERN.test(value)) throw bad("bad_request", `${field} 格式无效`);
  return value;
}

export function requireInt(value, field, min = 0, max = Number.MAX_SAFE_INTEGER) {
  if (!Number.isSafeInteger(value) || value < min || value > max) throw bad("bad_request", `${field} 超出范围`);
  return value;
}

export function requireProtocol(version) {
  if (version !== PROTOCOL_VERSION) {
    throw new ProtocolError(426, "protocol_mismatch", `协议版本不一致（期望 ${PROTOCOL_VERSION}），请更新电脑端或 Site 模板`);
  }
}

export const MANUAL_MAX_EPOCH = 253402214399;
/** 轻量用户态使用毫秒时间戳做逐键 LWW（最新 updatedAt 胜出）。 */
export const USER_STATE_MAX_EPOCH_MS = MANUAL_MAX_EPOCH * 1000;
export const USER_ASSIGNMENT_STATES = Object.freeze(["ignored", "completed", "cleared"]);
// 兼容旧客户端的 source:id，也接受 App 的 source:courseId:id(:p|w)，手动作业不进入该资源。
const USER_ASSIGNMENT_KEY_PATTERN =
  /^(?:(?:course_platform|phyvlab):(?:[0-9]{1,10}:)?[1-9][0-9]{0,8}|citel:(?:[0-9]{1,10}:)?[1-9][0-9]{0,8}(?::[pw])?)$/;
const USER_LESSON_KEY_PATTERN = /^[A-Za-z0-9:_-]{3,128}$/;

function requireOnlyKeys(body, keys) {
  if (Object.keys(body).some(key => !keys.includes(key))) throw bad("bad_request", "请求含未知字段");
}

function validateManualEnvelope(body, keys) {
  requireObject(body, "body");
  requireProtocol(body.protocolVersion);
  if (body.schemaVersion !== MANUAL_ASSIGNMENT_SCHEMA_VERSION) {
    throw new ProtocolError(426, "manual_schema_mismatch", "手动作业资源版本不一致，请更新服务端");
  }
  requireOnlyKeys(body, ["protocolVersion", "schemaVersion", ...keys]);
}

function manualText(value, field, limit, allowBlank = false) {
  if (typeof value !== "string" || value.length > limit || value.includes("\u0000") || (!allowBlank && !value.trim())) {
    throw bad("bad_request", `${field} 格式无效`);
  }
  return value;
}

export function validateManualAssignmentPut(body) {
  validateManualEnvelope(body, ["baseRevision", "item"]);
  const item = requireObject(body.item, "item");
  requireOnlyKeys(item, ["id", "courseId", "courseName", "title", "project", "dueEpoch", "createdAt", "updatedAt", "revision", "deleted", "completed"]);
  if (typeof item.completed !== "boolean") throw bad("bad_request", "completed 必须为布尔值");
  const baseRevision = body.baseRevision === null ? null : requireId(body.baseRevision, "baseRevision");
  const revision = requireId(item.revision, "revision");
  if (item.deleted !== false || revision === baseRevision) throw bad("bad_request", "PUT 需要活条目与新的 revision；删除请用 DELETE");
  const createdAt = requireInt(item.createdAt, "createdAt", 1, MANUAL_MAX_EPOCH);
  const courseId = item.courseId === -1 ? -1 : requireInt(item.courseId, "courseId", 1, 2147483647);
  return { baseRevision, item: {
    id: requireId(item.id, "id"), courseId,
    courseName: manualText(item.courseName, "courseName", 240, true), title: manualText(item.title, "title", 240),
    project: manualText(item.project, "project", 500, true), dueEpoch: requireInt(item.dueEpoch, "dueEpoch", 1, MANUAL_MAX_EPOCH),
    createdAt, updatedAt: requireInt(item.updatedAt, "updatedAt", createdAt, MANUAL_MAX_EPOCH), revision, deleted: false, completed: item.completed,
  } };
}

export function validateManualAssignmentDelete(body) {
  validateManualEnvelope(body, ["id", "baseRevision", "revision"]);
  const id = requireId(body.id, "id");
  const baseRevision = requireId(body.baseRevision, "baseRevision");
  const revision = requireId(body.revision, "revision");
  if (revision === baseRevision) throw bad("bad_request", "删除需要新的 revision");
  return { id, baseRevision, revision };
}

function validateUserStateEnvelope(body) {
  requireObject(body, "body");
  requireProtocol(body.protocolVersion);
  if (body.schemaVersion !== USER_STATE_SCHEMA_VERSION) {
    throw new ProtocolError(426, "user_state_schema_mismatch", "用户态同步格式不一致，请更新服务端");
  }
  requireOnlyKeys(body, ["protocolVersion", "schemaVersion", "assignmentOverrides", "playbackProgress"]);
}

function userStateList(value, field, max) {
  if (value === undefined || value === null) return [];
  if (!Array.isArray(value)) throw bad("bad_request", `${field} 必须是数组`);
  if (value.length > max) throw bad("bad_request", `${field} 条目过多`);
  return value.map((entry, index) => {
    requireObject(entry, `${field}[${index}]`);
    return entry;
  });
}

export function validateUserStatePut(body) {
  validateUserStateEnvelope(body);
  const overrides = userStateList(body.assignmentOverrides, "assignmentOverrides", LIMITS.userAssignmentOverrideRows).map((entry, index) => {
    requireOnlyKeys(entry, ["assignmentKey", "state", "updatedAt"]);
    if (typeof entry.assignmentKey !== "string" || !USER_ASSIGNMENT_KEY_PATTERN.test(entry.assignmentKey)) {
      throw bad("bad_request", `assignmentOverrides[${index}].assignmentKey 无效`);
    }
    if (!USER_ASSIGNMENT_STATES.includes(entry.state)) throw bad("bad_request", `assignmentOverrides[${index}].state 无效`);
    return {
      assignmentKey: entry.assignmentKey,
      state: entry.state,
      updatedAt: requireInt(entry.updatedAt, `assignmentOverrides[${index}].updatedAt`, 1, USER_STATE_MAX_EPOCH_MS),
    };
  });
  const progress = userStateList(body.playbackProgress, "playbackProgress", LIMITS.playbackProgressRows).map((entry, index) => {
    requireOnlyKeys(entry, ["lessonKey", "positionMs", "durationMs", "updatedAt"]);
    if (typeof entry.lessonKey !== "string" || !USER_LESSON_KEY_PATTERN.test(entry.lessonKey)) {
      throw bad("bad_request", `playbackProgress[${index}].lessonKey 无效`);
    }
    const durationMs = entry.durationMs === undefined || entry.durationMs === null
      ? null : requireInt(entry.durationMs, `playbackProgress[${index}].durationMs`, 0, 2147483647);
    return {
      lessonKey: entry.lessonKey,
      positionMs: requireInt(entry.positionMs, `playbackProgress[${index}].positionMs`, 0, 2147483647),
      durationMs,
      updatedAt: requireInt(entry.updatedAt, `playbackProgress[${index}].updatedAt`, 1, USER_STATE_MAX_EPOCH_MS),
    };
  });
  const unique = (items, key, field) => {
    const keys = new Set();
    for (const item of items) {
      if (keys.has(item[key])) throw bad("bad_request", `${field} 含重复键`);
      keys.add(item[key]);
    }
  };
  unique(overrides, "assignmentKey", "assignmentOverrides");
  unique(progress, "lessonKey", "playbackProgress");
  return { assignmentOverrides: overrides, playbackProgress: progress };
}

export function validateScopes(scopes) {
  if (!Array.isArray(scopes) || scopes.length > SCOPES.length) throw bad("bad_request", "scopes 无效");
  const unique = [...new Set(scopes)];
  if (unique.length !== scopes.length || unique.some((s) => !SCOPES.includes(s))) throw bad("bad_request", "scopes 含未知范围");
  return unique;
}

export function validatePairRequest(body) {
  requireObject(body, "body");
  requireProtocol(body.protocolVersion);
  if (typeof body.pairingCode !== "string" || !/^[A-Z2-9]{8}$/.test(body.pairingCode)) throw bad("bad_request", "配对码格式无效");
  if (typeof body.deviceName !== "string" || !NAME_PATTERN.test(body.deviceName)) throw bad("bad_request", "deviceName 无效");
  if (typeof body.schoolAccountHash !== "string" || !/^[a-f0-9]{64}$/.test(body.schoolAccountHash)) {
    throw bad("account_hash_required", "请使用新版交大自由行，登录学校账号后重新配对");
  }
  return {
    schoolAccountHash: body.schoolAccountHash,
    pairingCode: body.pairingCode,
    deviceName: body.deviceName,
    accountBindingId: requireId(body.accountBindingId, "accountBindingId"),
    scopes: validateScopes(body.scopes ?? DEFAULT_SCOPES),
    deviceKind: validateDeviceKind(body.deviceKind),
  };
}

export function validateDeviceKind(kind) {
  if (kind === undefined || kind === null) return "desktop";
  if (!DEVICE_KINDS.includes(kind)) throw bad("bad_request", "deviceKind 无效");
  return kind;
}

/**
 * 快照：data 只能包含 scopes 列出的范围（关闭某范围后下一次上传即移除云端字段）。
 * 逐源 fetchedAt 与 generatedAt/uploadedAt 分开，失败来源保留旧同步时间。
 */
export function validateSnapshot(body, device) {
  requireObject(body, "body");
  if (body.schemaVersion !== SNAPSHOT_SCHEMA_VERSION) throw new ProtocolError(426, "schema_mismatch", "快照格式版本不一致");
  if (body.deviceId !== device.device_id) throw new ProtocolError(403, "device_mismatch", "快照不属于当前设备");
  if (body.accountBindingId !== device.account_binding_id) throw new ProtocolError(409, "binding_mismatch", "学校账号绑定已变化，请重新配对");
  const scopes = validateScopes(body.scopes);
  const data = requireObject(body.data, "data");
  for (const key of Object.keys(data)) {
    if (!scopes.includes(key)) throw bad("scope_violation", `data.${key} 不在已授权范围内`);
  }
  const schedule = data.schedule;
  if (schedule != null) {
    requireObject(schedule, "data.schedule");
    if (schedule.sessions != null && (!Array.isArray(schedule.sessions) ||
        schedule.sessions.some(s => !s || typeof s !== "object" || Array.isArray(s) || !["class", "lab"].includes(s.kind)))) {
      throw bad("bad_request", "data.schedule.sessions 必须是课程或实验对象数组");
    }
    if (schedule.selectionSchedule !== undefined && schedule.selectionSchedule !== null) {
      const sel = requireObject(schedule.selectionSchedule, "data.schedule.selectionSchedule");
      if (sel.courses !== undefined && (!Array.isArray(sel.courses) || sel.courses.some((c) => !c || typeof c !== "object" || Array.isArray(c)))) {
        throw bad("bad_request", "data.schedule.selectionSchedule.courses 必须是对象数组");
      }
    }
  }
  for (const section of ["exams", "grades", "mail"]) {
    if (data[section] == null) continue;
    const { items } = requireObject(data[section], `data.${section}`);
    if (items != null && (!Array.isArray(items) || items.some(item => !item || typeof item !== "object" || Array.isArray(item)))) {
      throw bad("bad_request", `data.${section}.items 必须是对象数组`);
    }
  }
  const assignments = data.assignments;
  if (assignments != null) {
    requireObject(assignments, "data.assignments");
    if (!Array.isArray(assignments.items) || assignments.items.some((item) => !item || typeof item !== "object" || Array.isArray(item))) {
      throw bad("bad_request", "data.assignments.items 必须是对象数组");
    }
    if (assignments.sources !== undefined && assignments.sources !== null && !Array.isArray(assignments.sources)) {
      throw bad("bad_request", "data.assignments.sources 必须是数组");
    }
    const seen = new Set();
    for (const info of assignments.sources ?? []) {
      requireObject(info, "data.assignments.sources[]");
      if (info.source === "manual") throw bad("manual_resource_required", "手动作业不属于快照，请使用独立资源");
      if (!["course_platform", "phyvlab", "citel"].includes(info.source) ||
          typeof info.enabled !== "boolean" || typeof info.label !== "string" || seen.has(info.source)) {
        throw bad("bad_request", "data.assignments.sources 包含无效或重复的来源");
      }
      seen.add(info.source);
    }
  }
  const library = data.library;
  if (library != null) {
    requireObject(library, "data.library");
    if (!Array.isArray(library.items) || library.items.some((item) => !item || typeof item !== "object" || Array.isArray(item))) {
      throw bad("bad_request", "data.library.items 必须是对象数组");
    }
  }
  const manualEntry = (item) => item?.source === "manual" || (typeof item?.id === "string" && item.id.startsWith("manual:"));
  if ([data.assignments?.items, data.assignments?.sources].some(rows => Array.isArray(rows) && rows.some(manualEntry))) {
    throw bad("manual_resource_required", "手动作业不属于快照，请使用独立资源");
  }
  // 快照只能携带当前授权；不能充当权限变更请求，更不能恢复已撤销范围。
  if (body.scopesRevision != null) requireInt(body.scopesRevision, "scopesRevision", 1);
  const allowed = JSON.parse(device.scopes_json);
  if ((body.scopesRevision != null && body.scopesRevision !== device.scopes_revision) || scopes.some(s => !allowed.includes(s))) {
    throw new ProtocolError(409, "scopes_changed", "数据范围已变化，请按最新范围重新生成快照");
  }
  const sources = requireObject(body.sources, "sources");
  for (const [name, source] of Object.entries(sources)) {
    if (!SOURCES.includes(name)) throw bad("bad_request", `未知来源 ${name}`);
    requireObject(source, `sources.${name}`);
    if (!SOURCE_STATUSES.includes(source.status)) throw bad("bad_request", `sources.${name}.status 无效`);
    if (source.fetchedAt !== null && source.fetchedAt !== undefined) requireInt(source.fetchedAt, `sources.${name}.fetchedAt`);
  }
  return {
    snapshotId: requireId(body.snapshotId, "snapshotId"),
    sequence: requireInt(body.sequence, "sequence", 1),
    generatedAt: requireInt(body.generatedAt, "generatedAt"),
    uploadedAt: requireInt(body.uploadedAt, "uploadedAt"),
    scopes,
  };
}

/** 即时任务参数：版本化 DTO + 枚举白名单。 */
export function validateTaskRequest(body) {
  requireObject(body, "body");
  if (!OPERATIONS.includes(body.operation)) throw bad("unsupported_operation", "不支持的操作");
  const idempotencyKey = requireId(body.idempotencyKey, "idempotencyKey");
  const args = requireObject(body.arguments ?? {}, "arguments");
  if (body.operation === "refresh_all" && Object.keys(args).length) throw bad("bad_request", "refresh_all 不接受参数");
  if (body.operation === "query") {
    // 即时查询的参数就是对应查询工具的参数，再加 command 与 freshness；由 agent-query.js 同一套白名单校验。
    if (!FRESHNESS.includes(args.freshness ?? "local")) throw bad("bad_request", "freshness 无效");
    if (typeof args.command !== "string") throw bad("bad_request", "command 无效");
    const { command, freshness, ...params } = args;
    validateQuery(command, params);
  }
  if (body.operation === "mail_message") {
    if (Object.keys(args).some((key) => key !== "messageId")) throw bad("bad_request", "mail_message 只接受 messageId");
    if (typeof args.messageId !== "string" || !/^[A-Za-z0-9:._-]{1,128}$/.test(args.messageId)) throw bad("bad_request", "messageId 无效");
  }
  if (body.operation === "assignment_detail") {
    if (Object.keys(args).some((key) => key !== "assignmentId")) throw bad("bad_request", "assignment_detail 只接受 assignmentId");
    requireAssignmentId(args.assignmentId);
  }
  if (body.operation === "citel_problem") {
    if (typeof args.taskId !== "string" || !/^[1-9][0-9]{0,8}$/.test(args.taskId)) throw bad("bad_request", "CITEL taskId 必须为正整数模块 ID");
    if (Object.keys(args).some((key) => !["taskId", "includeFullText"].includes(key))) throw bad("bad_request", "citel_problem 参数无效");
    if (args.includeFullText !== undefined && typeof args.includeFullText !== "boolean") throw bad("bad_request", "includeFullText 无效");
  }
  return { operation: body.operation, idempotencyKey, arguments: args };
}

const ASSIGNMENT_ID_PATTERN = /^(course_platform|phyvlab|citel):[1-9][0-9]{0,8}$/;
const ATTACHMENT_KEY_PATTERN = /^[A-Za-z0-9_-]{8,96}$/;

export function requireAssignmentId(value) {
  if (typeof value !== "string" || !ASSIGNMENT_ID_PATTERN.test(value)) throw bad("bad_request", "assignmentId 无效");
  return value;
}

export function requireAttachmentKey(value) {
  if (typeof value !== "string" || !ATTACHMENT_KEY_PATTERN.test(value)) throw bad("bad_request", "附件 key 无效");
  return value;
}

export function requireAttachmentId(value) {
  if (typeof value !== "string" || !/^[A-Za-z0-9_-]{1,64}$/.test(value)) throw bad("bad_request", "attachmentId 无效");
  return value;
}

export function validateAttachmentMeta(body, key) {
  requireObject(body, "body");
  if (body.key !== key) throw bad("bad_request", "附件 key 与路径不一致");
  requireAssignmentId(body.assignmentId);
  requireAttachmentId(body.attachmentId);
  if (typeof body.name !== "string" || body.name.length === 0 || body.name.length > 255) throw bad("bad_request", "附件名无效");
  if (typeof body.contentType !== "string" || !/^[\w.+-]+\/[\w.+-]+$/.test(body.contentType)) throw bad("bad_request", "contentType 无效");
  const sizeBytes = requireInt(body.sizeBytes, "sizeBytes", 1, LIMITS.attachmentBytes);
  const chunkCount = requireInt(body.chunkCount, "chunkCount", 1, Math.ceil(LIMITS.attachmentBytes / LIMITS.attachmentChunkBytes));
  if (chunkCount !== Math.ceil(sizeBytes / LIMITS.attachmentChunkBytes)) throw bad("bad_request", "chunkCount 与大小不符");
  return { assignmentId: body.assignmentId, attachmentId: body.attachmentId, name: body.name, contentType: body.contentType, sizeBytes, chunkCount };
}

export function validateTaskResult(body) {
  requireObject(body, "body");
  const leaseId = requireId(body.leaseId, "leaseId");
  if (!RESULT_STATUSES.includes(body.status)) throw bad("bad_request", "status 无效");
  const result = requireObject(body.result ?? {}, "result");
  let error = null;
  if (body.error !== undefined && body.error !== null) {
    const e = requireObject(body.error, "error");
    if (typeof e.code !== "string" || e.code.length > 64) throw bad("bad_request", "error.code 无效");
    error = { code: e.code, message: typeof e.message === "string" ? e.message.slice(0, 500) : null };
  }
  return { leaseId, status: body.status, result, error };
}
