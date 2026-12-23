package team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted

import team.bjtuss.bjtuselfservice.shared.agent.remote.REMOTE_MANUAL_ASSIGNMENT_SCHEMA_VERSION
import team.bjtuss.bjtuselfservice.shared.agent.remote.REMOTE_PROTOCOL_VERSION
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteCall
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteErrorCode
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteFailureKind
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteManualAssignmentDelete
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteManualAssignmentPut
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment

/** 冲突原因；两类冲突都不写服务端，只把冲突结果交给用户决定。 */
enum class EncryptedManualConflictReason {
    /** 服务端记录版本已变（另一台设备已写入）。 */
    RECORD_VERSION_CHANGED,
    /** 同一手动作业的修订基线已变（同一数据被另一端修改）。 */
    ITEM_REVISION_CHANGED,
}

sealed interface EncryptedManualAssignmentOutcome {
    /** 已加密上传并使服务端版本递增；[items] 为写入后的手动作业全集。 */
    data class Applied(val recordVersion: Long, val items: List<ManualAssignment>) : EncryptedManualAssignmentOutcome

    /** 检测到并发修改，未写入；[items] 为设备本地解密出的当前远端内容，供用户处理。 */
    data class Conflict(
        val reason: EncryptedManualConflictReason,
        val expectedRecordVersion: Long,
        val actualRecordVersion: Long,
        val items: List<ManualAssignment>,
    ) : EncryptedManualAssignmentOutcome

    data class Failed(val failure: RemoteCall.Failure) : EncryptedManualAssignmentOutcome
}

data class EncryptedManualAssignmentSnapshot(
    val recordVersion: Long,
    val items: List<ManualAssignment>,
)

/**
 * 加密手动作业同步门面：沿用现有 [ManualAssignment] / [RemoteManualAssignmentPut] /
 * [RemoteManualAssignmentDelete] 数据结构，内部走 [EncryptedPersonalSyncClient] 的加密信封与 CAS。
 *
 * 与现有明文字段的自动 rebase 不同，这里对并发修改明确返回 [EncryptedManualAssignmentOutcome.Conflict]，
 * 不自动覆盖、不自动复制合并，由用户重新拉取后决定。
 */
class EncryptedManualAssignmentSync(private val client: EncryptedPersonalSyncClient) {

    suspend fun pull(minimumVersion: Long? = null): RemoteCall<EncryptedManualAssignmentSnapshot?> =
        when (val result = client.download(minimumVersion)) {
            is RemoteCall.Failure -> result
            is RemoteCall.Ok -> result.value?.let {
                RemoteCall.Ok(EncryptedManualAssignmentSnapshot(it.version, it.payload.manualAssignments.items))
            } ?: RemoteCall.Ok<EncryptedManualAssignmentSnapshot?>(null)
        }

    /**
     * 恢复上次断网或进程重启遗留的待提交加密写入（复用同一 writeId 与密文信封）。
     * 无待提交记录返回 `Ok(null)`；版本冲突或错钥/无钥时返回失败，不覆盖服务端已有密文。
     */
    suspend fun resumePending(): RemoteCall<EncryptedManualAssignmentSnapshot?> =
        when (val result = client.resumePending()) {
            is RemoteCall.Failure -> result
            is RemoteCall.Ok -> result.value?.let {
                RemoteCall.Ok(EncryptedManualAssignmentSnapshot(it.version, it.payload.manualAssignments.items))
            } ?: RemoteCall.Ok<EncryptedManualAssignmentSnapshot?>(null)
        }

    /** 放弃本地待提交写入；不向服务端发送任何请求。 */
    suspend fun discardPending(): RemoteCall<Unit> = client.discardPending()

    /** 直接以给定全集做 CAS 加密上传；版本落后时由传输层返回 CONFLICT，不覆盖。 */
    suspend fun push(
        items: List<ManualAssignment>,
        expectedRecordVersion: Long,
    ): RemoteCall<EncryptedManualAssignmentSnapshot> {
        val payload = PersonalSyncPayloadPolicy.build(manualAssignments = items)
        return when (val uploaded = client.upload(payload, expectedRecordVersion)) {
            is RemoteCall.Failure -> uploaded
            is RemoteCall.Ok -> RemoteCall.Ok(
                EncryptedManualAssignmentSnapshot(
                    recordVersion = uploaded.value.version,
                    items = uploaded.value.payload.manualAssignments.items,
                ),
            )
        }
    }

    suspend fun applyPut(
        expectedRecordVersion: Long,
        request: RemoteManualAssignmentPut,
    ): EncryptedManualAssignmentOutcome {
        validateEnvelope(request.protocolVersion, request.schemaVersion)?.let { return EncryptedManualAssignmentOutcome.Failed(it) }
        if (request.item.deleted) return failed(PersonalSyncErrorCode.INVALID_REQUEST, "新增/修改手动作业不能携带删除标记")
        if (request.baseRevision != null && request.baseRevision == request.item.revision) {
            return failed(PersonalSyncErrorCode.INVALID_REQUEST, "手动作业的新修订必须不同于基准修订")
        }
        val latest = when (val pulled = pull()) {
            is RemoteCall.Failure -> return EncryptedManualAssignmentOutcome.Failed(pulled)
            is RemoteCall.Ok -> pulled.value
        }
        val items = latest?.items.orEmpty()
        if (latest == null) {
            if (expectedRecordVersion != 0L) {
                return conflict(EncryptedManualConflictReason.RECORD_VERSION_CHANGED, expectedRecordVersion, 0L, emptyList())
            }
        } else if (latest.recordVersion != expectedRecordVersion) {
            return conflict(EncryptedManualConflictReason.RECORD_VERSION_CHANGED, expectedRecordVersion, latest.recordVersion, latest.items)
        }
        val current = items.firstOrNull { it.id == request.item.id }
        val actualVersion = latest?.recordVersion ?: 0L
        if (current == null) {
            if (request.baseRevision != null) {
                return conflict(EncryptedManualConflictReason.ITEM_REVISION_CHANGED, expectedRecordVersion, actualVersion, items)
            }
        } else {
            if (current.deleted || current.revision != request.baseRevision) {
                return conflict(EncryptedManualConflictReason.ITEM_REVISION_CHANGED, expectedRecordVersion, actualVersion, items)
            }
        }
        val updated = if (current == null) items + request.item else items.map { if (it.id == request.item.id) request.item else it }
        return commit(updated, expectedRecordVersion)
    }

    suspend fun applyDelete(
        expectedRecordVersion: Long,
        request: RemoteManualAssignmentDelete,
    ): EncryptedManualAssignmentOutcome {
        validateEnvelope(request.protocolVersion, request.schemaVersion)?.let { return EncryptedManualAssignmentOutcome.Failed(it) }
        if (request.baseRevision == request.revision) {
            return failed(PersonalSyncErrorCode.INVALID_REQUEST, "手动作业删除需要新的修订")
        }
        val latest = when (val pulled = pull()) {
            is RemoteCall.Failure -> return EncryptedManualAssignmentOutcome.Failed(pulled)
            is RemoteCall.Ok -> pulled.value
        } ?: return EncryptedManualAssignmentOutcome.Failed(
            RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, RemoteErrorCode.MANUAL_NOT_FOUND, "手动作业不存在"),
        )
        if (latest.recordVersion != expectedRecordVersion) {
            return conflict(EncryptedManualConflictReason.RECORD_VERSION_CHANGED, expectedRecordVersion, latest.recordVersion, latest.items)
        }
        val current = latest.items.firstOrNull { it.id == request.id }
            ?: return EncryptedManualAssignmentOutcome.Failed(
                RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, RemoteErrorCode.MANUAL_NOT_FOUND, "手动作业不存在"),
            )
        if (current.deleted || current.revision != request.baseRevision) {
            return conflict(EncryptedManualConflictReason.ITEM_REVISION_CHANGED, expectedRecordVersion, latest.recordVersion, latest.items)
        }
        val tombstone = current.copy(deleted = true, revision = request.revision)
        val updated = latest.items.map { if (it.id == request.id) tombstone else it }
        return commit(updated, expectedRecordVersion)
    }

    private suspend fun commit(
        updated: List<ManualAssignment>,
        expectedRecordVersion: Long,
    ): EncryptedManualAssignmentOutcome = when (val written = push(updated, expectedRecordVersion)) {
        is RemoteCall.Ok -> EncryptedManualAssignmentOutcome.Applied(written.value.recordVersion, written.value.items)
        is RemoteCall.Failure -> {
            if (written.kind == RemoteFailureKind.CONFLICT && written.code == RemoteErrorCode.REVISION_CONFLICT) {
                // 读与 CAS 之间另一台设备写入；重新拉取最新密文内容作为冲突信息，交给用户处理。
                when (val latest = pull()) {
                    is RemoteCall.Ok -> latest.value?.let {
                        conflict(EncryptedManualConflictReason.RECORD_VERSION_CHANGED, expectedRecordVersion, it.recordVersion, it.items)
                    } ?: conflict(EncryptedManualConflictReason.RECORD_VERSION_CHANGED, expectedRecordVersion, 0L, emptyList())
                    is RemoteCall.Failure -> EncryptedManualAssignmentOutcome.Failed(latest)
                }
            } else {
                EncryptedManualAssignmentOutcome.Failed(written)
            }
        }
    }

    private fun validateEnvelope(protocolVersion: Int, schemaVersion: Int): RemoteCall.Failure? =
        if (protocolVersion != REMOTE_PROTOCOL_VERSION || schemaVersion != REMOTE_MANUAL_ASSIGNMENT_SCHEMA_VERSION) {
            RemoteCall.Failure(RemoteFailureKind.PROTOCOL_MISMATCH, RemoteErrorCode.MANUAL_SCHEMA_MISMATCH, "手动作业协议版本不一致")
        } else {
            null
        }

    private fun conflict(
        reason: EncryptedManualConflictReason,
        expectedRecordVersion: Long,
        actualRecordVersion: Long,
        items: List<ManualAssignment>,
    ) = EncryptedManualAssignmentOutcome.Conflict(reason, expectedRecordVersion, actualRecordVersion, items)

    private fun failed(code: String, message: String) = EncryptedManualAssignmentOutcome.Failed(
        RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, code, message),
    )
}
