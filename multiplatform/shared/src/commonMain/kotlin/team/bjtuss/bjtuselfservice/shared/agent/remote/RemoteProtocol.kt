package team.bjtuss.bjtuselfservice.shared.agent.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment

/**
 * 私人 Site 远程协议（v1）的 DTO，与 `multiplatform/remote-site-template/src/protocol.js` 一一对应。
 * 两端共用 `remote-site-template/fixtures/` 的虚构样例做契约测试；改字段必须同时改两边。
 *
 * 快照与任务只携带获准上云的业务数据，绝不包含学校密码、Cookie、令牌或数据库密钥。
 */
const val REMOTE_PROTOCOL_VERSION = 1
/** 2：data 改为 Agent 数据集（与本机 CLI 同一结构）。 */
const val REMOTE_SNAPSHOT_SCHEMA_VERSION = 2
const val REMOTE_MANUAL_ASSIGNMENT_SCHEMA_VERSION = 2
/** 轻量用户态（学校作业忽略/完成、回放续播）的 schema；与快照、手动作业各自独立。 */
const val REMOTE_USER_STATE_SCHEMA_VERSION = 1

/** 允许上云的数据范围；成绩与邮箱默认不上传。 */
enum class RemoteScope(val wire: String, val label: String) {
    SCHEDULE("schedule", "课表与日程"),
    EXAMS("exams", "考试"),
    ASSIGNMENTS("assignments", "作业与实验"),
    GRADES("grades", "成绩"),
    MAIL("mail", "邮箱"),
    /** 图书馆座位预约与签到窗口；仅本机事实，默认不上传。 */
    LIBRARY("library", "图书馆座位预约"),
    PLAYBACK("playback", "回放续播进度"),
    ;

    companion object {
        val DEFAULT: Set<RemoteScope> = setOf(SCHEDULE, EXAMS, ASSIGNMENTS)
        fun fromWire(wire: String): RemoteScope? = entries.firstOrNull { it.wire == wire }
    }
}

/** 即时任务操作白名单。 */
object RemoteOperation {
    const val QUERY = "query"
    const val REFRESH_ALL = "refresh_all"
    const val CITEL_PROBLEM = "citel_problem"
    /** 读取单封邮件正文（需要邮箱范围；学校会标记为已读）。 */
    const val MAIL_MESSAGE = "mail_message"
    /** 按需读取一项作业的详情，并把小于 5 MB 的附件传到 Site。 */
    const val ASSIGNMENT_DETAIL = "assignment_detail"
}

object RemoteTaskStatus {
    const val SUCCEEDED = "succeeded"
    const val PARTIAL = "partial"
    const val FAILED = "failed"
}

/** 设备端的可判定错误码（Site 返回或本地判定）。 */
object RemoteErrorCode {
    const val UNAUTHORIZED = "unauthorized"
    const val PROTOCOL_MISMATCH = "protocol_mismatch"
    const val STALE_SNAPSHOT = "stale_snapshot"
    const val STALE_LEASE = "stale_lease"
    const val BINDING_MISMATCH = "binding_mismatch"
    const val UNSUPPORTED_OPERATION = "unsupported_operation"
    const val SCOPE_DENIED = "scope_denied"
    const val MANUAL_SCHEMA_MISMATCH = "manual_schema_mismatch"
    const val MANUAL_STORAGE_UNAVAILABLE = "manual_storage_unavailable"
    const val REVISION_CONFLICT = "revision_conflict"
    const val MANUAL_NOT_FOUND = "manual_not_found"
    const val USER_STATE_SCHEMA_MISMATCH = "user_state_schema_mismatch"
    const val USER_STATE_STORAGE_UNAVAILABLE = "user_state_storage_unavailable"
}

@Serializable
data class RemotePairRequest(
    val protocolVersion: Int = REMOTE_PROTOCOL_VERSION,
    val pairingCode: String,
    val deviceName: String,
    val accountBindingId: String,
    val scopes: List<String>,
    /** desktop：常驻并领取即时任务；mobile：只在刷新后上传快照。 */
    val deviceKind: String = RemoteDeviceKind.DESKTOP,
    val schoolAccountHash: String,
)

object RemoteDeviceKind {
    const val DESKTOP = "desktop"
    const val MOBILE = "mobile"
}

@Serializable
data class RemoteHealth(
    val protocolVersion: Int = 0,
    val templateVersion: String? = null,
    val releaseVersion: String? = null,
)

@Serializable
data class RemotePairResponse(
    val protocolVersion: Int,
    val deviceId: String,
    val deviceToken: String,
    val accountBindingId: String,
    val scopes: List<String>,
    val templateVersion: String? = null,
    val scopesRevision: Long = 1,
) {
    override fun toString(): String = "RemotePairResponse(deviceId=$deviceId, deviceToken=<redacted>, scopes=$scopes)"
}

@Serializable
data class RemoteSourceState(
    /** success / failed / skipped / needs_user_action（同 RefreshStatus.wire）。 */
    val status: String,
    /** 该来源数据的真实同步时间；失败保留旧时间，null 表示没有记录。 */
    val fetchedAt: Long? = null,
    val reason: String? = null,
)

@Serializable
data class RemoteSnapshot(
    val schemaVersion: Int = REMOTE_SNAPSHOT_SCHEMA_VERSION,
    val deviceId: String,
    val accountBindingId: String,
    val snapshotId: String,
    /** 同一绑定代次内单调递增；旧快照不能覆盖新数据。 */
    val sequence: Long,
    val generatedAt: Long,
    val uploadedAt: Long,
    val scopes: List<String>,
    val sources: Map<String, RemoteSourceState>,
    /** 键只能是 [scopes] 中的范围。 */
    val data: JsonObject,
    /** 权限变更的单调版本；旧上传不能覆盖较新的范围。 */
    val scopesRevision: Long = 1,
)

@Serializable
data class RemoteManualAssignmentList(
    val protocolVersion: Int,
    val schemaVersion: Int,
    val items: List<ManualAssignment>,
) {
    init { require(items.size <= 2_000 && items.map { it.id }.toSet().size == items.size) }
}

/** Non-secret request admission headers, distinct from the resource's row revision. */
data class RemoteManualBinding(val accountBindingId: String, val scopesRevision: Long)

/** Owner and scoped devices use the same resource envelope. */
@Serializable
data class RemoteManualAssignmentPut(
    val protocolVersion: Int = REMOTE_PROTOCOL_VERSION,
    val schemaVersion: Int = REMOTE_MANUAL_ASSIGNMENT_SCHEMA_VERSION,
    val baseRevision: String?,
    val item: ManualAssignment,
)

@Serializable
data class RemoteManualAssignmentDelete(
    val protocolVersion: Int = REMOTE_PROTOCOL_VERSION,
    val schemaVersion: Int = REMOTE_MANUAL_ASSIGNMENT_SCHEMA_VERSION,
    val id: String,
    val baseRevision: String,
    val revision: String,
)

object RemoteAssignmentOverrideState {
    const val IGNORED = "ignored"
    const val COMPLETED = "completed"
    const val CLEARED = "cleared"
}

/** 学校作业的逐 key 用户覆盖；updatedAt 为毫秒时间戳，按 key 最新者胜出。 */
@Serializable
data class RemoteAssignmentOverride(
    val assignmentKey: String,
    val state: String,
    val updatedAt: Long,
)

/** 一次课节在本机的续播位置；positionMs=0 表示看完，作为清除墓碑参与 LWW。 */
@Serializable
data class RemotePlaybackProgress(
    val lessonKey: String,
    val positionMs: Int,
    val durationMs: Int? = null,
    val updatedAt: Long,
)

@Serializable
data class RemoteUserState(
    val protocolVersion: Int = REMOTE_PROTOCOL_VERSION,
    val schemaVersion: Int = REMOTE_USER_STATE_SCHEMA_VERSION,
    val assignmentOverrides: List<RemoteAssignmentOverride> = emptyList(),
    val playbackProgress: List<RemotePlaybackProgress> = emptyList(),
)

@Serializable
data class RemoteSnapshotAck(
    val snapshotId: String,
    val sequence: Long,
    val stored: Boolean,
    val duplicate: Boolean,
)

@Serializable
data class RemoteScopesUpdate(val scopes: List<String>, val scopesRevision: Long? = null)

@Serializable
data class RemoteTask(
    val requestId: String,
    val deviceId: String,
    val accountBindingId: String,
    val operation: String,
    val arguments: JsonObject = JsonObject(emptyMap()),
    val createdAt: Long,
    val expiresAt: Long,
    val status: String,
    val attempt: Int,
    val leaseId: String? = null,
    val leaseUntil: Long? = null,
)

@Serializable
data class RemotePollResponse(
    val protocolVersion: Int,
    val serverTime: Long,
    val scopesRevision: Int = 0,
    val task: RemoteTask? = null,
)

@Serializable
data class RemoteLeaseRenewal(val leaseId: String, val leaseSeconds: Int)

@Serializable
data class RemoteError(val code: String, val message: String? = null)

@Serializable
data class RemoteTaskResult(
    val leaseId: String,
    /** succeeded / partial / failed */
    val status: String,
    val result: JsonObject = JsonObject(emptyMap()),
    val error: RemoteError? = null,
)

@Serializable
data class RemoteTaskResultAck(val requestId: String, val accepted: Boolean, val duplicate: Boolean)

@Serializable
data class RemoteErrorBody(val error: RemoteError)

/** 协议 JSON：忽略新版 Site 的额外字段，不省略默认值，避免两端对“缺省”的理解不一致。 */
val remoteJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = true
}

/** 设备上传的附件元数据。[key] 由作业 id 与附件 id 决定，同一附件重复同步时跳过。 */
@Serializable
data class RemoteAttachmentMeta(
    val key: String,
    val assignmentId: String,
    val attachmentId: String,
    val name: String,
    val contentType: String,
    val sizeBytes: Long,
    val chunkCount: Int,
)

@Serializable
data class RemoteAttachmentEntry(val key: String, val sizeBytes: Long, val complete: Boolean)

@Serializable
data class RemoteAttachmentList(val items: List<RemoteAttachmentEntry> = emptyList())
