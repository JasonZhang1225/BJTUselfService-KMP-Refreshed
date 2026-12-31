package team.bjtuss.bjtuselfservice.windows

import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.WinCrypt.CRYPTPROTECT_UI_FORBIDDEN
import java.util.Base64
import java.security.SecureRandom
import java.util.prefs.Preferences
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.security.AccountPreferences
import team.bjtuss.bjtuselfservice.shared.security.AccountSecurityStore
import team.bjtuss.bjtuselfservice.shared.security.CredentialVault
import team.bjtuss.bjtuselfservice.shared.security.CredentialVaultException
import team.bjtuss.bjtuselfservice.shared.security.CredentialVaultOperation
import team.bjtuss.bjtuselfservice.shared.security.decodeCredentialPayload
import team.bjtuss.bjtuselfservice.shared.security.encodeCredentialPayload

/**
 * Windows 凭据保险库：DPAPI（CryptProtectData/CryptUnprotectData）按当前
 * Windows 用户加解密，密文（base64）与“是否记住”标记存 java.util.prefs。
 * 与 Android Keystore / Apple Keychain 同属「系统安全存储」语义；密钥由
 * Windows 用户配置文件派生，不落明文。
 */
fun createWindowsAccountSecurityStore(): AccountSecurityStore = AccountSecurityStore(
    credentialVault = WindowsDpapiCredentialVault(),
    preferences = WindowsAccountPreferences(),
    cleanupJournalVault = WindowsDpapiCredentialVault(service = "team.bjtuss.bjtuselfservice.kmp.cleanup", account = "journal"),
    physicsLabVault = { WindowsDpapiCredentialVault(service = "team.bjtuss.bjtuselfservice.kmp.physicslab", account = it) },
    physicsDemoVault = { WindowsDpapiCredentialVault(service = "team.bjtuss.bjtuselfservice.kmp.phydemo", account = it) },
    citelVault = { WindowsDpapiCredentialVault(service = "team.bjtuss.bjtuselfservice.kmp.citel", account = it) },
    phyVlabVault = { WindowsDpapiCredentialVault(service = "team.bjtuss.bjtuselfservice.kmp.phyvlab", account = it) },
    flowerAiVault = WindowsDpapiCredentialVault(service = "team.bjtuss.bjtuselfservice.kmp.flowerai", account = "primary"),
    clearAllServiceVaults = {
        val root = Preferences.userRoot().node("/team/bjtuss/bjtuselfservice/kmp/credentials")
        var ok = true
        for (suffix in listOf("physicslab", "phydemo", "phyvlab", "citel", "flowerai")) {
            val service = "team.bjtuss.bjtuselfservice.kmp.$suffix"
            if (runCatching { if (root.nodeExists(service)) root.node(service).removeNode() }.isFailure) ok = false
        }
        root.flush()
        check(ok) { "Unable to clear application service credentials" }
    },
)

class WindowsDpapiCredentialVault(
    private val service: String = "team.bjtuss.bjtuselfservice.kmp.credentials",
    private val account: String = "primary",
) : CredentialVault {
    private val preferences get() = Preferences.userRoot().node(
        "/team/bjtuss/bjtuselfservice/kmp/credentials",
    ).node("$service/$account")

    override suspend fun save(credentials: Credentials) {
        try {
            val encrypted = encodeCredentialPayload(credentials).useSecretBytes {
                Dpapi.cryptProtect(it, ENTROPY_BYTES)
            }
            preferences.put(PAYLOAD_KEY, Base64.getEncoder().encodeToString(encrypted))
            preferences.flush()
        } catch (error: Exception) {
            throw CredentialVaultException(CredentialVaultOperation.SAVE, cause = error)
        }
    }

    override suspend fun load(): Credentials? {
        val payload = preferences.get(PAYLOAD_KEY, null) ?: return null
        return try {
            val decrypted = Dpapi.cryptUnprotect(
                Base64.getDecoder().decode(payload),
                ENTROPY_BYTES,
            )
            decrypted.useSecretBytes(::decodeCredentialPayload)
                ?: throw IllegalStateException("Invalid credential payload")
        } catch (error: Exception) {
            throw CredentialVaultException(CredentialVaultOperation.LOAD, cause = error)
        }
    }

    override suspend fun clear() {
        val root = Preferences.userRoot().node("/team/bjtuss/bjtuselfservice/kmp/credentials")
        val path = "$service/$account"
        if (root.nodeExists(path)) root.node(path).removeNode()
        root.flush()
    }

    private companion object {
        const val PAYLOAD_KEY = "credential_payload"
        val ENTROPY_BYTES: ByteArray =
            "team.bjtuss.bjtuselfservice.kmp.credentials.v1".encodeToByteArray()
    }
}

private class WindowsAccountPreferences : AccountPreferences {
    private val preferences = Preferences.userRoot().node(
        "/team/bjtuss/bjtuselfservice/kmp/account",
    )

    override suspend fun shouldRememberCredentials(): Boolean =
        preferences.getBoolean(REMEMBER_CREDENTIALS_KEY, false)

    override suspend fun setShouldRememberCredentials(enabled: Boolean) {
        preferences.putBoolean(REMEMBER_CREDENTIALS_KEY, enabled)
        preferences.flush()
    }

    override suspend fun clearRememberCredentialsSetting() {
        preferences.remove(REMEMBER_CREDENTIALS_KEY)
        preferences.flush()
    }

    private companion object {
        const val REMEMBER_CREDENTIALS_KEY = "remember_credentials"
    }
}

internal data class WindowsCacheKey(
    val bytes: ByteArray,
    val created: Boolean,
)

/** Cache key is DPAPI-bound to the current Windows user; only ciphertext enters prefs. */
internal fun loadOrCreateWindowsCacheKey(
    preferences: Preferences = Preferences.userRoot().node(
        "/team/bjtuss/bjtuselfservice/kmp/cache",
    ),
): WindowsCacheKey {
    loadExistingWindowsCacheKey(preferences)?.let { return WindowsCacheKey(it, created = false) }
    val key = ByteArray(32).also(SecureRandom()::nextBytes)
    return try {
        val encrypted = Dpapi.cryptProtect(key, CACHE_KEY_ENTROPY)
        preferences.put(CACHE_KEY_PAYLOAD, Base64.getEncoder().encodeToString(encrypted))
        preferences.flush()
        WindowsCacheKey(key, created = true)
    } catch (error: Throwable) {
        key.fill(0)
        throw error
    }
}

/** 只读取已有缓存密钥，不新建（AI Agent 命令行用）；没有则返回 null。 */
internal fun loadExistingWindowsCacheKey(
    preferences: Preferences = Preferences.userRoot().node(
        "/team/bjtuss/bjtuselfservice/kmp/cache",
    ),
): ByteArray? {
    val encoded = preferences.get(CACHE_KEY_PAYLOAD, null) ?: return null
    val key = Dpapi.cryptUnprotect(Base64.getDecoder().decode(encoded), CACHE_KEY_ENTROPY)
    require(key.size == 32) {
        key.fill(0)
        "Invalid cache encryption key"
    }
    return key
}

private const val CACHE_KEY_PAYLOAD = "cache_key_payload"
private val CACHE_KEY_ENTROPY = "team.bjtuss.bjtuselfservice.kmp.cache-key.v1".encodeToByteArray()

/** 仅用于临时明文。仍需移交给调用者的缓存密钥由接收方在使用后清零。 */
internal inline fun <T> ByteArray.useSecretBytes(block: (ByteArray) -> T): T = try {
    block(this)
} finally {
    fill(0)
}

/**
 * 使用项目已有的 JNA 5.17 绑定。Crypt32Util 在 finally 中擦除原生输入、熵和输出缓冲区，
 * 并对 DPAPI 分配的输出执行 LocalFree。沿用旧版用户作用域、熵、标志和空描述。
 */
internal object Dpapi {
    fun cryptProtect(data: ByteArray, entropy: ByteArray): ByteArray =
        Crypt32Util.cryptProtectData(data, entropy, CRYPTPROTECT_UI_FORBIDDEN, null, null)

    fun cryptUnprotect(encrypted: ByteArray, entropy: ByteArray): ByteArray =
        Crypt32Util.cryptUnprotectData(encrypted, entropy, CRYPTPROTECT_UI_FORBIDDEN, null)
}
