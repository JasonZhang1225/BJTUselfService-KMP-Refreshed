package team.bjtuss.bjtuselfservice.shared.agent.remote

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.AES
import dev.whyoleg.cryptography.random.CryptographyRandom
import io.ktor.http.HttpMethod
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.runtime.AccountWork
import team.bjtuss.bjtuselfservice.shared.runtime.inAccount

internal enum class PasswordSite { ONLINE, LAB, DEMO, CITEL }

internal interface PasswordAccounts {
    val owner: String
    val work: AccountWork? get() = null
    suspend fun read(): Map<PasswordSite, Credentials>
    suspend fun restore(site: PasswordSite, expected: Credentials?, next: Credentials)
}

internal class VaultProblem(val hint: String) : Exception(hint)
private fun stop(hint: String): Nothing = throw VaultProblem(hint)
private const val CONFLICT = "另一台设备已更新密码。请先核对，再选择用哪一端的密码。"
private val encoding = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
private const val QR_PREFIX = "bjtu-vault-1:"
private const val INVALID = "无法解密，请检查恢复码、学校账号和私人 Site。"

@Serializable
private class SavedVault(
    val binding: String,
    val key: String,
    val version: Long,
    val digest: String,
    val localOnly: Set<PasswordSite> = emptySet(),
) {
    override fun toString() = "SavedVault(<redacted>)"
}

private class VaultRecord(val version: Long, val ciphertext: String)
internal class TransferCode(val text: String, val until: Long) {
    override fun toString() = "TransferCode(<redacted>)"
}

internal fun newRecoveryCode(): String = CryptographyRandom.nextBytes(32).let {
    try { encoding.encode(it).chunked(6).joinToString(" ") } finally { it.fill(0) }
}

private fun decodeSecret(value: String): ByteArray {
    val text = value.filterNot(Char::isWhitespace)
    if (text.length != 43) stop(INVALID)
    val raw = runCatching { encoding.decode(text) }.getOrNull() ?: stop(INVALID)
    if (raw.size != 32 || encoding.encode(raw) != text) stop(INVALID)
    return raw
}

private suspend fun seal(key: ByteArray, aad: String, plain: ByteArray): String = try {
    val aes = CryptographyProvider.Default.get(AES.GCM).keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, key)
    encoding.encode(aes.cipher().encrypt(plaintext = plain, associatedData = aad.encodeToByteArray()))
} finally { plain.fill(0) }

private suspend fun open(key: ByteArray, aad: String, body: String): ByteArray = try {
    require(body.length in 40..60000)
    val aes = CryptographyProvider.Default.get(AES.GCM).keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, key)
    aes.cipher().decrypt(ciphertext = encoding.decode(body), associatedData = aad.encodeToByteArray())
} catch (cancel: CancellationException) { throw cancel }
catch (_: Exception) { stop(INVALID) }

// 唯一上传白名单。不序列化会话、账号模型或整个凭据保险库。
private fun encodeAccounts(items: Map<PasswordSite, Credentials>): ByteArray = buildJsonObject {
    for (site in PasswordSite.entries) items[site]?.let {
        require(it.isValid && it.username.length <= 256 && it.password.length <= 2048)
        putJsonObject(site.name) { put("u", it.username); put("p", it.password) }
    }
}.toString().encodeToByteArray()

private fun decodeAccounts(raw: ByteArray): Map<PasswordSite, Credentials> = try {
    val items = Json.parseToJsonElement(raw.decodeToString()).jsonObject.entries.associate { (name, item) ->
        val data = item.jsonObject
        require(data.keys == setOf("u", "p"))
        fun field(k: String) = data.getValue(k).jsonPrimitive.also { require(it.isString) }.content
        PasswordSite.valueOf(name) to Credentials(field("u"), field("p"))
    }
    require(items.isNotEmpty())
    encodeAccounts(items).fill(0)
    items
} finally { raw.fill(0) }

private fun fingerprint(items: Map<PasswordSite, Credentials>) = encodeAccounts(items).let {
    try { remoteSha256(it).toHexString() } finally { it.fill(0) }
}

internal enum class VaultAction { CREATE, RESTORE, SCAN, SYNC, PUSH, PULL, OFFER, DISABLE }

internal class PasswordSync(
    private val config: () -> RemoteAgentConfig,
    private val currentAccount: () -> String?,
    private val load: suspend () -> String?,
    private val save: suspend (String?) -> Unit,
    private val api: suspend (HttpMethod, RemoteManualBinding, JsonObject) -> RemoteCall<JsonObject>,
    private val clock: () -> Long,
) {
    private val lock = Mutex()
    val enabled = MutableStateFlow(false)
    val notice = MutableStateFlow("")
    private var offered: String? = null
    private var conflictVersion: Long? = null

    suspend fun dismissGrant(grant: TransferCode) = lock.withLock {
        val c = config()
        val secret = decodeSecret(grant.text.removePrefix(QR_PREFIX))
        val ticket = try { remoteSha256(secret).toHexString() } finally { secret.fill(0) }
        if (ticket != offered || !c.paired || c.accountScope != currentAccount()) return@withLock
        offered = null
        api(HttpMethod.Post, RemoteManualBinding(requireNotNull(c.accountBindingId), c.scopesRevision),
            buildJsonObject { put("action", "cancel"); put("ticket", ticket) })
    }

    suspend fun clearSecrets(clear: suspend () -> Unit) = lock.withLock {
        clear()
        reset()
    }

    private fun reset() {
        enabled.value = false
        notice.value = ""
        offered = null
        conflictVersion = null
    }

    private fun binding(c: RemoteAgentConfig) = remoteSchoolAccountHash(requireNotNull(c.siteUrl), requireNotNull(c.accountScope))
    private suspend fun state(c: RemoteAgentConfig): SavedVault? = load()?.let {
        Json.decodeFromString(SavedVault.serializer(), it).takeIf { saved -> saved.binding == binding(c) }
    }

    suspend fun refreshState(accounts: PasswordAccounts) = lock.withLock {
        val c = config()
        enabled.value = c.paired && c.accountScope == accounts.owner && state(c) != null
    }

    suspend fun afterRefresh(accounts: PasswordAccounts) {
        if (!config().runnable || config().accountScope != accounts.owner) return
        try {
            refreshState(accounts)
            if (enabled.value) run(accounts, VaultAction.SYNC, automatic = true)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { notice.value = (e as? VaultProblem)?.hint ?: "密码同步未完成，请在设置中重试。" }
    }

    suspend fun run(accounts: PasswordAccounts, action: VaultAction, input: String = "", automatic: Boolean = false): TransferCode? =
        accounts.work.inAccount {
            withContext(Dispatchers.Default) {
                lock.withLock {
                    val c = config()
                    if (action == VaultAction.DISABLE && c.accountScope == accounts.owner) {
                        save(null)
                        reset()
                        notice.value = "已移除本机同步密钥。已保存的子账号和 Site 密文仍保留。"
                        return@withLock null
                    }
                    fun guard() {
                        accounts.work?.checkActive()
                        if (!c.runnable || c.accountScope != accounts.owner || currentAccount() != accounts.owner ||
                            c != config()) stop("请检查当前学校账号并开启私人 Site 同步。")
                    }
                    guard()
                    val scope = binding(c)
                    val pin = RemoteManualBinding(requireNotNull(c.accountBindingId), c.scopesRevision)
                    suspend fun request(method: HttpMethod, body: JsonObject = buildJsonObject {}): JsonObject {
                        guard()
                        val result = api(method, pin, body)
                        guard()
                        return when (result) {
                            is RemoteCall.Ok -> result.value
                            is RemoteCall.Failure -> stop(when (result.kind) {
                                RemoteFailureKind.CONFLICT -> "另一台设备刚刚更新了密码，请重新同步。"
                                RemoteFailureKind.UNAUTHORIZED, RemoteFailureKind.FORBIDDEN -> "设备授权失效，请重新配对。"
                                RemoteFailureKind.NETWORK -> "无法连接私人 Site，请稍后重试。"
                                else -> if (result.code == "transfer_expired") "二维码已过期或已使用，请重新生成。"
                                    else "请检查私人 Site 是否已升级并执行 0008 迁移。"
                            })
                        }
                    }
                    suspend fun transfer(op: String, ticket: String, value: String? = null) =
                        request(HttpMethod.Post, buildJsonObject {
                            put("action", op); put("ticket", ticket)
                            if (value != null) put("ciphertext", value)
                        })
                    val saved = state(c)
                    if (saved != null && action in listOf(VaultAction.CREATE, VaultAction.SCAN, VaultAction.RESTORE))
                        stop("本机已开启密码同步，请先检查同步状态。")
                    if (automatic && saved == null) return@withLock null
                    fun record(obj: JsonObject) = VaultRecord(obj.getValue("version").jsonPrimitive.long,
                        obj.getValue("ciphertext").jsonPrimitive.content)
                    val remote = record(request(HttpMethod.Get))
                    require(remote.version in 0..9007199254740990L && (remote.version == 0L) == remote.ciphertext.isEmpty())
                    if (action == VaultAction.CREATE && remote.version != 0L) stop("已有密文，请扫码或输入原恢复码。")
                    if (action != VaultAction.CREATE && remote.version == 0L) stop("没有找到原密文，请检查私人 Site。")
                    if (saved != null && remote.version < saved.version) stop("云端版本回退，已停止同步。")
                    val key = when (action) {
                        VaultAction.CREATE, VaultAction.RESTORE -> decodeSecret(input)
                        VaultAction.SCAN -> {
                            if (!input.startsWith(QR_PREFIX)) stop("请扫描交大自由行的密码授权码。")
                            val wrapping = decodeSecret(input.removePrefix(QR_PREFIX))
                            try {
                                val ticket = remoteSha256(wrapping).toHexString()
                                val reply = transfer("claim", ticket)
                                open(wrapping, "bjtu-transfer-v1|$scope|$ticket", reply.getValue("ciphertext").jsonPrimitive.content)
                                    .also { require(it.size == 32) }
                            } finally { wrapping.fill(0) }
                        }
                        else -> decodeSecret(saved?.key ?: stop("请先扫码或输入恢复码。"))
                    }
                    try {
                        fun aad(version: Long) = "bjtu-passwords-v1|$scope|$version"
                        val cloud = if (remote.version == 0L) emptyMap() else
                            decodeAccounts(open(key, aad(remote.version), remote.ciphertext))
                        if (action == VaultAction.OFFER) {
                            val wrapping = CryptographyRandom.nextBytes(32)
                            try {
                                val ticket = remoteSha256(wrapping).toHexString()
                                val until = clock() + 120
                                transfer("offer", ticket, seal(wrapping, "bjtu-transfer-v1|$scope|$ticket", key.copyOf()))
                                offered = ticket
                                return@withLock TransferCode(QR_PREFIX + encoding.encode(wrapping), until)
                            } finally { wrapping.fill(0) }
                        }
                        val local = accounts.read()
                        guard()
                        var version = remote.version
                        val localChanged = saved == null || fingerprint(local) != saved.digest
                        val differs = cloud.any { (site, value) -> local[site]?.let { it != value } == true }
                        if (action == VaultAction.SYNC && saved != null &&
                            (version != saved.version && localChanged && differs ||
                                cloud.keys.any { it !in local } && localChanged)) {
                            conflictVersion = version
                            stop(CONFLICT)
                        }
                        if (action == VaultAction.PUSH && (conflictVersion ?: saved?.version) != version) {
                            conflictVersion = version
                            stop("云端已有更新。确认仍要替换时，请再次选择本机副本。")
                        }
                        val pull = action == VaultAction.RESTORE || action == VaultAction.SCAN || action == VaultAction.PULL ||
                            action == VaultAction.SYNC && version != saved?.version
                        if (pull) {
                            for ((site, next) in cloud) if (local[site] != next) {
                                guard()
                                accounts.restore(site, local[site], next)
                            }
                        }
                        val merged = if (pull) local + cloud else cloud + local
                        if (merged.isEmpty()) stop("请先在本机保存至少一个子账号。")
                        if (action == VaultAction.PUSH && local.isEmpty()) stop("没有可上传的本机密码。")
                        // A cloud replacement may intentionally omit a site. Do not silently
                        // upload the old password from another device on the next refresh.
                        val localOnly = when {
                            pull -> local.keys - cloud.keys
                            action == VaultAction.SYNC -> saved?.localOnly.orEmpty().intersect(local.keys) - cloud.keys
                            else -> emptySet()
                        }
                        val target = if (action == VaultAction.PUSH) local else merged - localOnly
                        if (target != cloud && !pull) {
                            val ciphertext = seal(key, aad(version + 1), encodeAccounts(target))
                            val ack = record(request(HttpMethod.Put, buildJsonObject {
                                put("version", version); put("ciphertext", ciphertext)
                            }))
                            require(ack.version == version + 1 && ack.ciphertext == ciphertext)
                            version = ack.version
                        }
                        guard()
                        val next = Json.encodeToString(SavedVault.serializer(), SavedVault(scope, encoding.encode(key), version,
                            fingerprint(if (pull) merged else local), localOnly))
                        if (load() != next) save(next)
                        check(load() == next)
                        enabled.value = true
                        conflictVersion = null
                        notice.value = if (pull) "已恢复 ${cloud.size} 个子账号。各来源开关保持不变。"
                            else "已同步 ${target.size} 个子账号 · 第 $version 版"
                        if (localOnly.isNotEmpty()) notice.value += " 另有 ${localOnly.size} 项仅保留在本机。"
                        null
                    } finally { key.fill(0) }
                }
            }
        }
}
