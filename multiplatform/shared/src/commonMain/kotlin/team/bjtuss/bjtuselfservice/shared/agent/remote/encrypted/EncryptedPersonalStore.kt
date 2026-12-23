package team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted

import kotlinx.coroutines.CancellationException
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteCall
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteErrorCode
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteFailureKind

/**
 * 加密记录远端读写的隔离边界。阅读/写入只经过 [EncryptedEnvelope] 密文与 CAS/幂等元数据，
 * 不接触解密密钥、不解密载荷。
 *
 * 本轮只提供桌面测试用的本地隔离服务适配器（[KtorEncryptedPersonalRemoteStore]），
 * 不实现任何生产 Site / Worker / R2 / WebDAV 适配器，不向站点或生产环境发起请求。
 */
interface EncryptedPersonalRemoteStore {
    /** 读取当前记录；不存在返回 `Ok(null)`。 */
    suspend fun read(recordKey: EncryptedRecordKey): RemoteCall<EncryptedStoredRecord?>

    /**
     * 乐观并发写入（CAS）：当前版本必须等于 [EncryptedRecordWriteRequest.expectedVersion]（0 表示新建），
     * 成功时服务端版本递增 1 并返回保存后的记录；版本不一致返回
     * [RemoteFailureKind.CONFLICT] / [RemoteErrorCode.REVISION_CONFLICT]，不覆盖已有密文。
     * [EncryptedRecordWriteRequest.writeId] 是幂等标识：同一逻辑写入重试时服务端返回原回执而不是重复写入。
     */
    suspend fun compareAndSwap(
        recordKey: EncryptedRecordKey,
        request: EncryptedRecordWriteRequest,
    ): RemoteCall<EncryptedStoredRecord>
}

data class EncryptedPersonalSyncSnapshot(
    val version: Long,
    val payload: EncryptedPersonalSyncPayload,
)

/**
 * 个人同步客户端：先把载荷封成密文信封，再通过 [EncryptedPersonalRemoteStore] 做 CAS 读写。
 * 服务端返回的版本、信封元数据与密文都必须在客户端再次校验后才能还原。
 */
class EncryptedPersonalSyncClient(
    private val cipher: PersonalSyncCipher,
    private val remote: EncryptedPersonalRemoteStore,
    val recordKey: EncryptedRecordKey,
    private val pendingStore: EncryptedPersonalPendingStore? = null,
) {
    /**
     * 加密上传。传入 [pendingStore] 时在发送 CAS 前先持久化本次写入请求（同一 writeId 与密文信封）；
     * 收到成功回执后清除待提交记录，网络/服务端不确定失败时保留，之后必须通过 [resumePending] 原样重发。
     */
    suspend fun upload(
        payload: EncryptedPersonalSyncPayload,
        expectedVersion: Long,
        writeId: String = newPersonalSyncWriteId(),
    ): RemoteCall<EncryptedPersonalSyncSnapshot> {
        if (expectedVersion < 0) return invalidRequest("加密记录基准版本无效")
        if (!personalSyncWriteIdPattern.matches(writeId)) return invalidRequest("加密记录写入标识无效")
        if (pendingStore != null) {
            val pending = try {
                pendingStore.load(recordKey)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                return pendingStoreUnavailable()
            }
            if (pending != null) {
                return RemoteCall.Failure(
                    RemoteFailureKind.CLIENT_ERROR,
                    PersonalSyncErrorCode.PENDING_WRITE_EXISTS,
                    "存在待确认的加密写入，请先恢复或放弃后再重试",
                )
            }
        }
        // 写前预检：先读取且用本机密钥解密当前记录，确认版本与密钥确实匹配后才发送 CAS。
        // 错钥（包括冒用同一 keyId 但原始密钥不同的伪造密钥）在这里被拒绝，不会写入服务端。
        when (val guard = verifyExistingRecord(expectedVersion)) {
            is RemoteCall.Failure -> return guard
            is RemoteCall.Ok -> Unit
        }
        val envelope = when (val sealed = cipher.seal(payload, recordKey, expectedVersion)) {
            is RemoteCall.Failure -> return sealed
            is RemoteCall.Ok -> sealed.value
        }
        val request = EncryptedRecordWriteRequest(expectedVersion, envelope, writeId)
        if (pendingStore != null) {
            try {
                pendingStore.save(recordKey, request)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                return pendingStoreUnavailable()
            }
        }
        val written = remote.compareAndSwap(recordKey, request)
        if (written is RemoteCall.Failure) {
            if (pendingStore != null && isDefinitiveRejection(written)) clearPendingQuietly()
            return written
        }
        val record = (written as RemoteCall.Ok).value
        if (record.version != expectedVersion + 1 || record.envelope != envelope) {
            return RemoteCall.Failure(RemoteFailureKind.SERVER_ERROR, "bad_response", "加密记录写入回执不一致")
        }
        if (pendingStore != null) clearPendingQuietly()
        return RemoteCall.Ok(EncryptedPersonalSyncSnapshot(record.version, payload))
    }

    /**
     * 恢复上次遗留的待提交写入。无待提交记录返回 `Ok(null)`。
     * - 先验证本机密钥能解开待提交信封；无钥/错钥/伪造密钥直接拒绝，不发送任何 PUT，也不清除待提交记录。
     * - 服务端记录已等于该请求的结果（已提交但回执丢失）：不再发送 PUT，解密确认后清除待提交记录并返回成功。
     * - 服务端记录仍是基准版本（或新建时不存在）：原样重发持久化的同一请求（同一 writeId 与密文信封）。
     * - 服务端记录版本已变化：返回显式冲突，不覆盖，并清除已失效的待提交记录。
     */
    suspend fun resumePending(): RemoteCall<EncryptedPersonalSyncSnapshot?> {
        val store = pendingStore ?: return RemoteCall.Ok(null)
        val pending = try {
            store.load(recordKey)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            return pendingStoreUnavailable()
        } ?: return RemoteCall.Ok(null)
        if (!personalSyncWriteIdPattern.matches(pending.writeId) ||
            pending.expectedVersion < 0 ||
            pending.envelope.baseVersion != pending.expectedVersion
        ) {
            return invalidRequest("待提交的加密记录格式无效")
        }
        // 错钥/无钥：先确认本地密钥能解开待提交信封；失败时不发送任何请求，待提交记录保留。
        when (val openedPending = cipher.openEnvelope(recordKey, pending.envelope)) {
            is RemoteCall.Failure -> return openedPending
            is RemoteCall.Ok -> Unit
        }
        val expectedVersion = pending.expectedVersion
        val record = when (val read = remote.read(recordKey)) {
            is RemoteCall.Failure -> return read
            is RemoteCall.Ok -> read.value
        }
        if (record != null && record.version == expectedVersion + 1 && record.envelope == pending.envelope) {
            // 服务端已写入但回执丢失：不重发 PUT，解密服务端记录确认内容后清除待提交记录。
            val confirmed = when (val opened = cipher.open(recordKey, record)) {
                is RemoteCall.Failure -> return opened
                is RemoteCall.Ok -> opened.value
            }
            clearPendingQuietly()
            return RemoteCall.Ok(EncryptedPersonalSyncSnapshot(record.version, confirmed))
        }
        if (record == null) {
            if (expectedVersion != 0L) {
                clearPendingQuietly()
                return conflictFailure()
            }
        } else {
            if (record.version != expectedVersion) {
                clearPendingQuietly()
                return conflictFailure()
            }
            // 现有记录仍是基准版本：确认现有密文能用本机密钥解开（错钥不覆盖）。
            when (val existing = cipher.open(recordKey, record)) {
                is RemoteCall.Failure -> return existing
                is RemoteCall.Ok -> Unit
            }
        }
        val written = remote.compareAndSwap(recordKey, pending)
        if (written is RemoteCall.Failure) {
            if (isDefinitiveRejection(written)) clearPendingQuietly()
            return written
        }
        val saved = (written as RemoteCall.Ok).value
        if (saved.version != expectedVersion + 1 || saved.envelope != pending.envelope) {
            return RemoteCall.Failure(RemoteFailureKind.SERVER_ERROR, "bad_response", "加密记录写入回执不一致")
        }
        val confirmed = when (val opened = cipher.open(recordKey, saved)) {
            is RemoteCall.Failure -> return opened
            is RemoteCall.Ok -> opened.value
        }
        clearPendingQuietly()
        return RemoteCall.Ok(EncryptedPersonalSyncSnapshot(saved.version, confirmed))
    }

    /** 查看当前待提交写入（仅测试/诊断用；只含密文信封与幂等元数据，不含密钥或明文）。 */
    suspend fun pendingRequest(): RemoteCall<EncryptedRecordWriteRequest?> =
        if (pendingStore == null) {
            RemoteCall.Ok<EncryptedRecordWriteRequest?>(null)
        } else {
            try {
                RemoteCall.Ok(pendingStore.load(recordKey))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                pendingStoreUnavailable()
            }
        }

    /** 放弃当前待提交写入（不发送任何网络请求）。 */
    suspend fun discardPending(): RemoteCall<Unit> =
        if (pendingStore == null) {
            RemoteCall.Ok(Unit)
        } else {
            try {
                pendingStore.clear(recordKey)
                RemoteCall.Ok(Unit)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                pendingStoreUnavailable()
            }
        }

    private suspend fun clearPendingQuietly() {
        val store = pendingStore ?: return
        try {
            store.clear(recordKey)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // 服务端写入已成功或待提交记录已失效；清理失败时保留记录，下次恢复会按幂等/冲突语义和解。
        }
    }

    private fun isDefinitiveRejection(failure: RemoteCall.Failure): Boolean = when (failure.kind) {
        RemoteFailureKind.CONFLICT, RemoteFailureKind.CLIENT_ERROR, RemoteFailureKind.PROTOCOL_MISMATCH -> true
        else -> false
    }

    private suspend fun verifyExistingRecord(expectedVersion: Long): RemoteCall<Unit> =
        when (val read = remote.read(recordKey)) {
            is RemoteCall.Failure -> read
            is RemoteCall.Ok -> {
                val record = read.value
                when {
                    record == null && expectedVersion == 0L -> RemoteCall.Ok(Unit)
                    record == null -> conflictFailure()
                    record.version != expectedVersion -> conflictFailure()
                    else -> when (val opened = cipher.open(recordKey, record)) {
                        is RemoteCall.Failure -> opened
                        is RemoteCall.Ok -> RemoteCall.Ok(Unit)
                    }
                }
            }
        }

    private fun pendingStoreUnavailable() = RemoteCall.Failure(
        RemoteFailureKind.CLIENT_ERROR,
        PersonalSyncErrorCode.PENDING_STORE_UNAVAILABLE,
        "无法访问本机待提交加密记录",
    )

    private fun conflictFailure() = RemoteCall.Failure(
        RemoteFailureKind.CONFLICT,
        RemoteErrorCode.REVISION_CONFLICT,
        "加密记录版本已变化，请重新读取后由用户处理冲突",
    )

    /**
     * 读取并解密。记录不存在返回 `Ok(null)`；[minimumVersion] 是本机已见最高版本时，
     * 低版本的旧密文重放会被拒绝（防回滚），由调用方在本地状态里保存并传入。
     */
    suspend fun download(minimumVersion: Long? = null): RemoteCall<EncryptedPersonalSyncSnapshot?> {
        if (minimumVersion != null && minimumVersion < 0) return invalidRequest("本机已知记录版本无效")
        return when (val read = remote.read(recordKey)) {
            is RemoteCall.Failure -> read
            is RemoteCall.Ok -> {
                val record = read.value ?: return RemoteCall.Ok<EncryptedPersonalSyncSnapshot?>(null)
                if (minimumVersion != null && record.version < minimumVersion) {
                    return RemoteCall.Failure(
                        RemoteFailureKind.CLIENT_ERROR,
                        PersonalSyncErrorCode.ROLLBACK_DETECTED,
                        "服务端返回的加密记录版本早于本机已知版本",
                    )
                }
                when (val opened = cipher.open(recordKey, record)) {
                    is RemoteCall.Failure -> opened
                    is RemoteCall.Ok -> RemoteCall.Ok(EncryptedPersonalSyncSnapshot(record.version, opened.value))
                }
            }
        }
    }

    private fun invalidRequest(message: String) =
        RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, PersonalSyncErrorCode.INVALID_REQUEST, message)
}
