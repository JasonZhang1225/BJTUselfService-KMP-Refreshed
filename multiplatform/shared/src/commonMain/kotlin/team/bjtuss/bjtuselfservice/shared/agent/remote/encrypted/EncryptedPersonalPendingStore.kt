package team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted

import kotlinx.serialization.Serializable
import team.bjtuss.bjtuselfservice.shared.agent.remote.remoteJson

/**
 * 一条待确认的加密写入：记录路由键 + 完整写入请求（expectedVersion、密文信封、writeId）。
 * 发送 CAS 前持久化；进程重启或断网后恢复时原样重发，保证同一 writeId 与同一密文信封。
 * 其中只有信封密文与最少同步元数据，不含解密后的手动作业明文或同步密钥。
 */
@Serializable
data class PendingEncryptedRecord(
    val recordKey: EncryptedRecordKey,
    val request: EncryptedRecordWriteRequest,
)

fun encodePendingEncryptedRecord(record: PendingEncryptedRecord): ByteArray =
    remoteJson.encodeToString(PendingEncryptedRecord.serializer(), record).encodeToByteArray()

fun decodePendingEncryptedRecord(bytes: ByteArray): PendingEncryptedRecord {
    val record = remoteJson.decodeFromString(PendingEncryptedRecord.serializer(), bytes.decodeToString())
    val envelope = record.request.envelope
    require(personalSyncWriteIdPattern.matches(record.request.writeId)) { "Invalid pending write ID" }
    require(record.request.expectedVersion >= 0) { "Invalid pending expected version" }
    require(envelope.baseVersion == record.request.expectedVersion) { "Pending envelope base version mismatch" }
    require(envelope.formatVersion == PERSONAL_SYNC_ENVELOPE_FORMAT_VERSION) { "Unsupported pending envelope format" }
    require(envelope.cipherSuite == PERSONAL_SYNC_CIPHER_SUITE) { "Unsupported pending cipher suite" }
    return record
}

/**
 * 手动作业待提交记录的持久化边界（每个记录路由键最多一条未确认写入）。
 * 正式实现需绑定当前用户的安全存储；Windows 原型使用 DPAPI 加密文件（WindowsDpapiPersonalSyncPendingStore）。
 */
interface EncryptedPersonalPendingStore {
    suspend fun load(recordKey: EncryptedRecordKey): EncryptedRecordWriteRequest?
    suspend fun save(recordKey: EncryptedRecordKey, request: EncryptedRecordWriteRequest)
    suspend fun clear(recordKey: EncryptedRecordKey)
    suspend fun list(): List<PendingEncryptedRecord>
}

/** 仅用于测试/原型的进程内替身；不具备跨进程持久化。 */
class InMemoryEncryptedPersonalPendingStore : EncryptedPersonalPendingStore {
    private val entries = LinkedHashMap<EncryptedRecordKey, EncryptedRecordWriteRequest>()

    override suspend fun load(recordKey: EncryptedRecordKey): EncryptedRecordWriteRequest? = entries[recordKey]

    override suspend fun save(recordKey: EncryptedRecordKey, request: EncryptedRecordWriteRequest) {
        entries[recordKey] = request
    }

    override suspend fun clear(recordKey: EncryptedRecordKey) {
        entries.remove(recordKey)
    }

    override suspend fun list(): List<PendingEncryptedRecord> =
        entries.entries.map { (key, request) -> PendingEncryptedRecord(key, request) }
}
