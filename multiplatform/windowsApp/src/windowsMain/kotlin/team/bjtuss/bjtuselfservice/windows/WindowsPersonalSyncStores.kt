package team.bjtuss.bjtuselfservice.windows

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Base64
import java.util.prefs.Preferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedPersonalPendingStore
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedRecordKey
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedRecordWriteRequest
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.PendingEncryptedRecord
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.PersonalSyncKey
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.PersonalSyncKeyCodec
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.PersonalSyncKeyStore
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.PersonalSyncKeyStoreException
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.decodePendingEncryptedRecord
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.encodePendingEncryptedRecord

/**
 * Windows 个人同步密钥保险库（原型，未接入 App）：复用现有 DPAPI 绑定（[Dpapi]）与
 * java.util.prefs 凭据存储模式，把密钥编码用 DPAPI 加密后存入独立偏好节点。
 * 偏好里只有 base64 密文，不出现 keyId 或原始密钥；与登录凭据、缓存密钥、远程令牌节点隔离。
 * 默认节点：HKCU\Software\JavaSoft\Prefs\team\bjtuss\bjtuselfservice\kmp\personal-sync\key
 */
internal class WindowsDpapiPersonalSyncKeyStore(
    nodePath: String = DEFAULT_NODE_PATH,
) : PersonalSyncKeyStore {
    private val relativeNode: String = nodePath.removePrefix("$PREFERENCES_ROOT/")

    init {
        require(nodePath.startsWith("$PREFERENCES_ROOT/")) { "Invalid personal sync key store node path" }
        require(relativeNode.split('/').all { it.isNotEmpty() && it != "." && it != ".." }) {
            "Invalid personal sync key store node path"
        }
    }

    private fun existingNode(): Preferences? {
        val root = Preferences.userRoot().node(PREFERENCES_ROOT)
        return if (root.nodeExists(relativeNode)) root.node(relativeNode) else null
    }

    private fun node(): Preferences = Preferences.userRoot().node(PREFERENCES_ROOT).node(relativeNode)

    override suspend fun load(): PersonalSyncKey? = withContext(Dispatchers.IO) {
        val encoded = existingNode()?.get(KEY_PAYLOAD, null) ?: return@withContext null
        try {
            val decrypted = Dpapi.cryptUnprotect(Base64.getDecoder().decode(encoded), ENTROPY)
            try {
                PersonalSyncKeyCodec.decode(decrypted)
            } finally {
                decrypted.fill(0)
            }
        } catch (error: Exception) {
            throw PersonalSyncKeyStoreException("无法读取 Windows DPAPI 个人同步密钥", error)
        }
    }

    override suspend fun save(key: PersonalSyncKey) = withContext(Dispatchers.IO) {
        val payload = PersonalSyncKeyCodec.encode(key)
        try {
            val encrypted = Dpapi.cryptProtect(payload, ENTROPY)
            val node = node()
            node.put(KEY_PAYLOAD, Base64.getEncoder().encodeToString(encrypted))
            node.flush()
        } catch (error: Exception) {
            throw PersonalSyncKeyStoreException("无法保存 Windows DPAPI 个人同步密钥", error)
        } finally {
            payload.fill(0)
        }
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        val root = Preferences.userRoot().node(PREFERENCES_ROOT)
        if (root.nodeExists(relativeNode)) root.node(relativeNode).removeNode()
        root.flush()
    }

    companion object {
        private const val PREFERENCES_ROOT = "/team/bjtuss/bjtuselfservice/kmp"
        internal const val DEFAULT_NODE_PATH = "$PREFERENCES_ROOT/personal-sync/key"
        private const val KEY_PAYLOAD = "personal_sync_key_payload"
        private val ENTROPY: ByteArray = "team.bjtuss.bjtuselfservice.kmp.personalsync.key.v1".encodeToByteArray()
    }
}

/**
 * Windows 待提交加密写入存储（原型，未接入 App）：每条记录写入独立 DPAPI 密文文件
 * （当前 Windows 用户范围），文件名是不透明 SHA-256 摘要；不落盘明文作业、密钥或原始绑定 ID。
 * 默认目录在 %LOCALAPPDATA%\BJTUselfServiceKMP\personal-sync\pending，测试可传临时目录隔离。
 * 待提交内容只有密文信封与最少同步元数据（expectedVersion、writeId、记录路由键）。
 */
internal class WindowsDpapiPersonalSyncPendingStore(
    private val baseDirectory: File = defaultBaseDirectory(),
) : EncryptedPersonalPendingStore {
    override suspend fun load(recordKey: EncryptedRecordKey): EncryptedRecordWriteRequest? =
        withContext(Dispatchers.IO) {
            val file = fileFor(recordKey)
            if (!file.isFile) return@withContext null
            try {
                val decrypted = Dpapi.cryptUnprotect(Files.readAllBytes(file.toPath()), ENTROPY)
                val record = try {
                    decodePendingEncryptedRecord(decrypted)
                } finally {
                    decrypted.fill(0)
                }
                require(record.recordKey == recordKey) { "待提交记录与请求键不一致" }
                record.request
            } catch (error: Exception) {
                throw PersonalSyncKeyStoreException("无法读取 Windows DPAPI 待提交记录", error)
            }
        }

    override suspend fun save(
        recordKey: EncryptedRecordKey,
        request: EncryptedRecordWriteRequest,
    ) = withContext(Dispatchers.IO) {
        val payload = encodePendingEncryptedRecord(PendingEncryptedRecord(recordKey, request))
        var temporary: java.nio.file.Path? = null
        try {
            val encrypted = Dpapi.cryptProtect(payload, ENTROPY)
            if (!baseDirectory.isDirectory && !baseDirectory.mkdirs()) {
                throw IllegalStateException("无法创建待提交记录目录")
            }
            val target = fileFor(recordKey).toPath()
            val tmp = Files.createTempFile(baseDirectory.toPath(), ".pending-", ".tmp")
            temporary = tmp
            Files.write(tmp, encrypted)
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
            }
            temporary = null
        } catch (error: Exception) {
            throw PersonalSyncKeyStoreException("无法保存 Windows DPAPI 待提交记录", error)
        } finally {
            payload.fill(0)
            temporary?.let { path -> runCatching { Files.deleteIfExists(path) } }
        }
    }

    override suspend fun clear(recordKey: EncryptedRecordKey) = withContext(Dispatchers.IO) {
        Files.deleteIfExists(fileFor(recordKey).toPath())
        Unit
    }

    override suspend fun list(): List<PendingEncryptedRecord> = withContext(Dispatchers.IO) {
        val directory = baseDirectory.toPath()
        if (!Files.isDirectory(directory)) return@withContext emptyList()
        try {
            val records = Files.list(directory).use { stream ->
                stream.filter { path ->
                    Files.isRegularFile(path) &&
                        path.fileName.toString().let { name -> name.startsWith(FILE_PREFIX) && name.endsWith(FILE_SUFFIX) }
                }.map { path ->
                    val decrypted = Dpapi.cryptUnprotect(Files.readAllBytes(path), ENTROPY)
                    try {
                        decodePendingEncryptedRecord(decrypted)
                    } finally {
                        decrypted.fill(0)
                    }
                }.toList()
            }
            records.sortedWith(compareBy({ it.recordKey.accountBindingId }, { it.recordKey.resource }))
        } catch (error: Exception) {
            throw PersonalSyncKeyStoreException("无法读取 Windows DPAPI 待提交记录", error)
        }
    }

    internal fun fileFor(recordKey: EncryptedRecordKey): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${recordKey.accountBindingId}\n${recordKey.resource}".encodeToByteArray())
        val name = FILE_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(digest) + FILE_SUFFIX
        return File(baseDirectory, name)
    }

    companion object {
        internal const val FILE_PREFIX = "pending-"
        internal const val FILE_SUFFIX = ".dpapi"
        private val ENTROPY: ByteArray = "team.bjtuss.bjtuselfservice.kmp.personalsync.pending.v1".encodeToByteArray()

        private fun defaultBaseDirectory(): File = File(
            System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"),
            "BJTUselfServiceKMP/personal-sync/pending",
        )
    }
}
