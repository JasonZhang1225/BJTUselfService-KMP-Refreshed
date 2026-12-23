package team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.AES
import dev.whyoleg.cryptography.random.CryptographyRandom
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import team.bjtuss.bjtuselfservice.shared.agent.remote.REMOTE_MANUAL_ASSIGNMENT_SCHEMA_VERSION
import team.bjtuss.bjtuselfservice.shared.agent.remote.REMOTE_PROTOCOL_VERSION
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteCall
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteErrorCode
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteFailureKind
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteManualAssignmentList
import team.bjtuss.bjtuselfservice.shared.agent.remote.remoteJson
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment

/**
 * 个人同步端到端加密原型（本地、未接线）的协议常量与数据结构。
 *
 * 传输层/服务端只会看到 [EncryptedStoredRecord] / [EncryptedEnvelope]：
 * 密文与必要非敏感元数据（格式版本、算法名、不透明 keyId、基准版本、服务端 CAS 版本）。
 * 手动作业与用户态等业务结构只在客户端 [PersonalSyncCipher] 内加解密，不以明文出现在信封里。
 */

const val PERSONAL_SYNC_ENVELOPE_FORMAT_VERSION = 1
const val PERSONAL_SYNC_CIPHER_SUITE = "AES-256-GCM"
const val PERSONAL_SYNC_PAYLOAD_SCHEMA_VERSION = 1
const val PERSONAL_SYNC_DEFAULT_RESOURCE = "personal-sync-v1"
private const val PERSONAL_SYNC_AAD_DOMAIN = "bjtuss-personal-sync-envelope-v1"
private val personalSyncBase64: Base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
internal val personalSyncWriteIdPattern = Regex("^[A-Za-z0-9_-]{16,64}$")

private val personalSyncKeyIdPattern = Regex("^[A-Za-z0-9_-]{8,64}$")
private val personalSyncBindingIdPattern = Regex("^[A-Za-z0-9_-]{8,48}$")
private val personalSyncResourcePattern = Regex("^[A-Za-z0-9._-]{1,64}$")

object PersonalSyncErrorCode {
    const val MISSING_KEY = "personal_sync_missing_key"
    const val KEY_MISMATCH = "personal_sync_key_mismatch"
    const val KEY_STORE_UNAVAILABLE = "personal_sync_key_store_unavailable"
    const val PENDING_STORE_UNAVAILABLE = "personal_sync_pending_store_unavailable"
    const val PENDING_WRITE_EXISTS = "personal_sync_pending_write_exists"
    const val AUTHENTICATION_FAILED = "personal_sync_authentication_failed"
    const val ENCRYPTION_FAILED = "personal_sync_encryption_failed"
    const val INVALID_FORMAT = "personal_sync_invalid_format"
    const val INVALID_PAYLOAD = "personal_sync_invalid_payload"
    const val INVALID_REQUEST = "personal_sync_invalid_request"
    const val RECORD_VERSION_MISMATCH = "personal_sync_record_version_mismatch"
    const val ROLLBACK_DETECTED = "personal_sync_rollback_detected"
    const val RECORD_CONFLICT = RemoteErrorCode.REVISION_CONFLICT
}

/**
 * 客户端持有的 256 位个人同步密钥。只在设备侧的安全存储（DPAPI / Keychain / Keystore）与本进程内出现，
 * 不进入信封、请求、日志或服务端。`keyId` 是不透明随机标识，只用于选择密钥与绑定 AAD。
 */
class PersonalSyncKey private constructor(
    val keyId: String,
    private val rawKey: ByteArray,
) {
    init {
        require(personalSyncKeyIdPattern.matches(keyId)) { "Invalid personal sync key ID" }
        require(rawKey.size == KEY_SIZE_BYTES) { "Personal sync key must be 256 bits" }
    }

    fun copyRawKey(): ByteArray = rawKey.copyOf()

    override fun toString(): String = "PersonalSyncKey(keyId=$keyId, rawKey=<redacted>)"

    companion object {
        const val KEY_SIZE_BYTES = 32

        suspend fun generate(): PersonalSyncKey {
            val raw = CryptographyProvider.Default.get(AES.GCM)
                .keyGenerator(AES.Key.Size.B256)
                .generateKey()
                .encodeToByteArray(AES.Key.Format.RAW)
            val keyId = personalSyncBase64.encode(CryptographyRandom.nextBytes(16))
            return PersonalSyncKey(keyId, raw)
        }

        /** 第二台设备通过设备间带外通道拿到密钥后导入；原始密钥字节不会经过 Site。 */
        fun fromRawKey(keyId: String, rawKey: ByteArray): PersonalSyncKey =
            PersonalSyncKey(keyId, rawKey.copyOf())
    }
}

/** 密钥在设备侧的存放边界；Windows 原型实现复用现有 DPAPI 存储，其他平台/测试仍可用内存替身。 */
interface PersonalSyncKeyStore {
    suspend fun load(): PersonalSyncKey?
    suspend fun save(key: PersonalSyncKey)
    suspend fun clear()
}

/** 密钥保险库读写失败（DPAPI 解密失败、内容损坏或存储不可用）；不得静默当作“没有密钥”。 */
class PersonalSyncKeyStoreException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * 个人同步密钥的本地编码：`PSK1` + keyId 长度 + keyId + 32 字节原始密钥。
 * 只交给平台安全存储（例如 Windows DPAPI）加密后落盘；编码本身不含算法保护。
 */
object PersonalSyncKeyCodec {
    private val MAGIC = "PSK1".encodeToByteArray()
    private const val MAX_KEY_ID_BYTES = 64

    fun encode(key: PersonalSyncKey): ByteArray {
        val keyIdBytes = key.keyId.encodeToByteArray()
        require(keyIdBytes.size in 1..MAX_KEY_ID_BYTES) { "Invalid personal sync key payload" }
        val raw = key.copyRawKey()
        return try {
            ByteArray(MAGIC.size + 1 + keyIdBytes.size + raw.size).also { out ->
                MAGIC.copyInto(out, 0)
                out[MAGIC.size] = keyIdBytes.size.toByte()
                keyIdBytes.copyInto(out, MAGIC.size + 1)
                raw.copyInto(out, MAGIC.size + 1 + keyIdBytes.size)
            }
        } finally {
            raw.fill(0)
        }
    }

    fun decode(bytes: ByteArray): PersonalSyncKey {
        require(bytes.size > MAGIC.size + 1) { "Invalid personal sync key payload" }
        require(bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) { "Invalid personal sync key payload" }
        val keyIdLength = bytes[MAGIC.size].toInt() and 0xFF
        require(keyIdLength in 1..MAX_KEY_ID_BYTES) { "Invalid personal sync key payload" }
        val rawStart = MAGIC.size + 1 + keyIdLength
        require(bytes.size == rawStart + PersonalSyncKey.KEY_SIZE_BYTES) { "Invalid personal sync key payload" }
        val keyId = bytes.copyOfRange(MAGIC.size + 1, rawStart).decodeToString()
        val raw = bytes.copyOfRange(rawStart, bytes.size)
        return try {
            PersonalSyncKey.fromRawKey(keyId, raw)
        } finally {
            raw.fill(0)
        }
    }
}

class InMemoryPersonalSyncKeyStore(initial: PersonalSyncKey? = null) : PersonalSyncKeyStore {
    private var stored: PersonalSyncKey? = initial
    override suspend fun load(): PersonalSyncKey? = stored
    override suspend fun save(key: PersonalSyncKey) {
        stored = key
    }
    override suspend fun clear() {
        stored = null
    }
}

/**
 * 加密记录的路由键：`accountBindingId` 与现有 `bind_*` 一样是不透明绑定标识（不是学号），
 * `resource` 固定为非敏感资源名；两者也进入 AAD，防止记录被跨绑定/跨资源搬运。
 */
@Serializable
data class EncryptedRecordKey(
    val accountBindingId: String,
    val resource: String = PERSONAL_SYNC_DEFAULT_RESOURCE,
) {
    init {
        require(personalSyncBindingIdPattern.matches(accountBindingId)) { "Invalid account binding ID" }
        require(personalSyncResourcePattern.matches(resource)) { "Invalid encrypted record resource" }
    }
}

/** 服务端与传输层可见的全部内容：密文 + 必要非敏感元数据。 */
@Serializable
data class EncryptedEnvelope(
    val formatVersion: Int = PERSONAL_SYNC_ENVELOPE_FORMAT_VERSION,
    val cipherSuite: String = PERSONAL_SYNC_CIPHER_SUITE,
    val keyId: String,
    /** 写入时本机读到的服务端记录版本（新建为 0）；进入 AAD，防止版本元数据被改。 */
    val baseVersion: Long,
    /** Base64URL（无填充）编码的 `[IV || ciphertext || GCM tag]`，由 cryptography-kotlin 生成。 */
    val ciphertext: String,
) {
    override fun toString(): String =
        "EncryptedEnvelope(formatVersion=$formatVersion, cipherSuite=$cipherSuite, keyId=$keyId, baseVersion=$baseVersion, ciphertext=<${ciphertext.length} chars>)"
}

@Serializable
data class EncryptedStoredRecord(
    val version: Long,
    val envelope: EncryptedEnvelope,
)

@Serializable
data class EncryptedRecordWriteRequest(
    val expectedVersion: Long,
    val envelope: EncryptedEnvelope,
    /** 客户端为一次逻辑写入生成的幂等标识；断网重试必须复用同一个值，服务端据此避免重复写入。 */
    val writeId: String,
)

internal fun newPersonalSyncWriteId(): String = personalSyncBase64.encode(CryptographyRandom.nextBytes(16))

/**
 * 解密后的个人同步载荷：本轮只允许手动作业，全部在密文内。
 * 只允许这一组白名单字段；成绩、邮件、课表、用户态、学校密码、验证码、Cookie、会话令牌、借阅记录没有入口。
 */
@Serializable
data class EncryptedPersonalSyncPayload(
    val protocolVersion: Int = REMOTE_PROTOCOL_VERSION,
    val schemaVersion: Int = PERSONAL_SYNC_PAYLOAD_SCHEMA_VERSION,
    val manualAssignments: RemoteManualAssignmentList = RemoteManualAssignmentList(
        protocolVersion = REMOTE_PROTOCOL_VERSION,
        schemaVersion = REMOTE_MANUAL_ASSIGNMENT_SCHEMA_VERSION,
        items = emptyList(),
    ),
)

/** 严格按白名单构造加密载荷；不做通用 JSON 透传，避免把被排除的敏感数据夹带进上传。 */
object PersonalSyncPayloadPolicy {
    fun build(
        manualAssignments: List<ManualAssignment> = emptyList(),
    ): EncryptedPersonalSyncPayload = EncryptedPersonalSyncPayload(
        manualAssignments = RemoteManualAssignmentList(
            protocolVersion = REMOTE_PROTOCOL_VERSION,
            schemaVersion = REMOTE_MANUAL_ASSIGNMENT_SCHEMA_VERSION,
            items = manualAssignments.toList(),
        ),
    )
}

/**
 * AES-256-GCM 信封封装与解封。密码学原语全部委托给 cryptography-kotlin（JVM/Android 用 JCA，
 * Apple 用 CryptoKit/CommonCrypto），不手写分组密码、认证标签或随机数。
 *
 * 每次加密由库生成新的随机 96 位 IV 并拼在密文前（`IV || ciphertext || tag`，128 位标签）；
 * AAD 绑定格式版本、算法名、keyId、绑定 ID、资源名与基准版本，任何头部/元数据改动都会认证失败。
 */
class PersonalSyncCipher(private val keyStore: PersonalSyncKeyStore) {

    constructor(key: PersonalSyncKey) : this(InMemoryPersonalSyncKeyStore(key))

    suspend fun seal(
        payload: EncryptedPersonalSyncPayload,
        recordKey: EncryptedRecordKey,
        baseVersion: Long,
    ): RemoteCall<EncryptedEnvelope> {
        if (baseVersion < 0) {
            return failure(RemoteFailureKind.CLIENT_ERROR, PersonalSyncErrorCode.INVALID_REQUEST, "加密记录基准版本无效")
        }
        validatePayload(payload)?.let { return it }
        val key = when (val loaded = loadKey()) {
            is KeyLoad.Failed -> return loaded.failure
            is KeyLoad.Loaded -> loaded.key
        }
        return try {
            val aesKey = CryptographyProvider.Default.get(AES.GCM).keyDecoder()
                .decodeFromByteArray(AES.Key.Format.RAW, key.copyRawKey())
            val header = EncryptedEnvelope(
                keyId = key.keyId,
                baseVersion = baseVersion,
                ciphertext = "",
            )
            val plaintext = remoteJson.encodeToString(EncryptedPersonalSyncPayload.serializer(), payload).encodeToByteArray()
            val sealed = aesKey.cipher().encrypt(
                plaintext = plaintext,
                associatedData = associatedData(recordKey, header.formatVersion, header.cipherSuite, header.keyId, header.baseVersion),
            )
            RemoteCall.Ok(header.copy(ciphertext = personalSyncBase64.encode(sealed)))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failure(RemoteFailureKind.CLIENT_ERROR, PersonalSyncErrorCode.ENCRYPTION_FAILED, "无法加密个人同步数据")
        }
    }

    suspend fun open(
        recordKey: EncryptedRecordKey,
        record: EncryptedStoredRecord,
    ): RemoteCall<EncryptedPersonalSyncPayload> {
        val envelope = record.envelope
        if (record.version < 1 || envelope.baseVersion < 0 || record.version != envelope.baseVersion + 1) {
            return failure(RemoteFailureKind.CLIENT_ERROR, PersonalSyncErrorCode.RECORD_VERSION_MISMATCH, "加密记录版本元数据不一致")
        }
        return openEnvelope(recordKey, envelope)
    }

    /**
     * 只验证并解密信封本身，不依赖服务端记录版本。待提交记录恢复前用它确认本机密钥能解开已持久化的信封，
     * 从而保证错钥、伪造密钥或无钥时不会把待提交请求发给服务端。
     */
    suspend fun openEnvelope(
        recordKey: EncryptedRecordKey,
        envelope: EncryptedEnvelope,
    ): RemoteCall<EncryptedPersonalSyncPayload> {
        if (envelope.baseVersion < 0 ||
            envelope.formatVersion != PERSONAL_SYNC_ENVELOPE_FORMAT_VERSION ||
            envelope.cipherSuite != PERSONAL_SYNC_CIPHER_SUITE ||
            !personalSyncKeyIdPattern.matches(envelope.keyId)
        ) {
            return failure(RemoteFailureKind.CLIENT_ERROR, PersonalSyncErrorCode.INVALID_FORMAT, "不支持的加密记录格式")
        }
        val key = when (val loaded = loadKey()) {
            is KeyLoad.Failed -> return loaded.failure
            is KeyLoad.Loaded -> loaded.key
        }
        if (envelope.keyId != key.keyId) {
            return failure(RemoteFailureKind.CLIENT_ERROR, PersonalSyncErrorCode.KEY_MISMATCH, "本机密钥与加密记录不匹配")
        }
        val sealed = runCatching { personalSyncBase64.decode(envelope.ciphertext) }.getOrNull()
            ?: return failure(RemoteFailureKind.CLIENT_ERROR, PersonalSyncErrorCode.AUTHENTICATION_FAILED, "密钥不匹配或密文/元数据已被篡改")
        // 最短为 12 字节 IV + 16 字节 GCM 标签。
        if (sealed.size < 28) {
            return failure(RemoteFailureKind.CLIENT_ERROR, PersonalSyncErrorCode.AUTHENTICATION_FAILED, "密钥不匹配或密文/元数据已被篡改")
        }
        return try {
            val aesKey = CryptographyProvider.Default.get(AES.GCM).keyDecoder()
                .decodeFromByteArray(AES.Key.Format.RAW, key.copyRawKey())
            val plaintext = aesKey.cipher().decrypt(
                ciphertext = sealed,
                associatedData = associatedData(recordKey, envelope.formatVersion, envelope.cipherSuite, envelope.keyId, envelope.baseVersion),
            )
            val payload = runCatching {
                remoteJson.decodeFromString(EncryptedPersonalSyncPayload.serializer(), plaintext.decodeToString())
            }.getOrNull()
                ?: return failure(RemoteFailureKind.CLIENT_ERROR, PersonalSyncErrorCode.INVALID_PAYLOAD, "加密记录内容无法解析")
            validatePayload(payload)?.let { return it }
            RemoteCall.Ok(payload)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failure(RemoteFailureKind.CLIENT_ERROR, PersonalSyncErrorCode.AUTHENTICATION_FAILED, "密钥不匹配或密文/元数据已被篡改")
        }
    }

    private sealed interface KeyLoad {
        class Loaded(val key: PersonalSyncKey) : KeyLoad
        class Failed(val failure: RemoteCall.Failure) : KeyLoad
    }

    private suspend fun loadKey(): KeyLoad = try {
        keyStore.load()?.let { KeyLoad.Loaded(it) }
            ?: KeyLoad.Failed(failure(RemoteFailureKind.CLIENT_ERROR, PersonalSyncErrorCode.MISSING_KEY, "本机尚未保存个人同步密钥"))
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        KeyLoad.Failed(failure(RemoteFailureKind.CLIENT_ERROR, PersonalSyncErrorCode.KEY_STORE_UNAVAILABLE, "无法读取本机个人同步密钥"))
    }

    private fun validatePayload(payload: EncryptedPersonalSyncPayload): RemoteCall.Failure? {
        if (payload.protocolVersion != REMOTE_PROTOCOL_VERSION || payload.schemaVersion != PERSONAL_SYNC_PAYLOAD_SCHEMA_VERSION) {
            return failure(RemoteFailureKind.PROTOCOL_MISMATCH, PersonalSyncErrorCode.INVALID_PAYLOAD, "加密记录载荷版本不一致")
        }
        val manual = payload.manualAssignments
        if (manual.protocolVersion != REMOTE_PROTOCOL_VERSION ||
            manual.schemaVersion != REMOTE_MANUAL_ASSIGNMENT_SCHEMA_VERSION
        ) {
            return failure(RemoteFailureKind.PROTOCOL_MISMATCH, PersonalSyncErrorCode.INVALID_PAYLOAD, "手动作业载荷版本不一致")
        }
        return null
    }

    private fun associatedData(
        recordKey: EncryptedRecordKey,
        formatVersion: Int,
        cipherSuite: String,
        keyId: String,
        baseVersion: Long,
    ): ByteArray = buildString {
        append(PERSONAL_SYNC_AAD_DOMAIN).append('\n')
        append("format=").append(formatVersion).append('\n')
        append("suite=").append(cipherSuite).append('\n')
        append("keyId=").append(keyId).append('\n')
        append("binding=").append(recordKey.accountBindingId).append('\n')
        append("resource=").append(recordKey.resource).append('\n')
        append("baseVersion=").append(baseVersion)
    }.encodeToByteArray()

    private fun failure(kind: RemoteFailureKind, code: String, message: String) =
        RemoteCall.Failure(kind, code, message)
}
