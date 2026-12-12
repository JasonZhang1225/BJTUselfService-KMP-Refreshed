package team.bjtuss.bjtuselfservice.shared.security

import team.bjtuss.bjtuselfservice.shared.auth.Credentials

data class AccountSecurityStore(
    val credentialVault: CredentialVault?,
    val preferences: AccountPreferences,
    val physicsLabVault: ((String) -> CredentialVault)? = null,
    val citelVault: ((String) -> CredentialVault)? = null,
    val physicsDemoVault: ((String) -> CredentialVault)? = null,
    /** 物理在线（Moodle）独立账号：学校统一认证不再覆盖该站点。 */
    val phyVlabVault: ((String) -> CredentialVault)? = null,
    /** 手机端 ChatGPT 插件的设备令牌等（每项一个条目）；桌面端各有自己的安全存储，不用这一项。 */
    val remoteVault: ((String) -> CredentialVault)? = null,
    /** 小花自定义 AI 的 API Key（每设备一份，绝不随同步上传）。 */
    val flowerAiVault: CredentialVault? = null,
    val clearAllServiceVaults: (suspend () -> Unit)? = null,
    val cleanupJournalVault: CredentialVault? = null,
)

interface AccountPreferences {
    suspend fun shouldRememberCredentials(): Boolean
    suspend fun setShouldRememberCredentials(enabled: Boolean)
    suspend fun clearRememberCredentialsSetting()
}

sealed interface CredentialRestoreResult {
    data object Empty : CredentialRestoreResult
    data object Unavailable : CredentialRestoreResult
    data class Restored(val credentials: Credentials) : CredentialRestoreResult
    data object Failed : CredentialRestoreResult
}

class AccountSecurityCoordinator(
    private val store: AccountSecurityStore,
) {
    val cleanupJournal: team.bjtuss.bjtuselfservice.shared.cleanup.CleanupJournal by lazy {
        team.bjtuss.bjtuselfservice.shared.cleanup.VaultCleanupJournal(store.cleanupJournalVault)
    }
    suspend fun clearAllServiceCredentials(knownAccounts: Set<String>): Boolean {
        val native = store.clearAllServiceVaults
        if (native != null) return runCatching { native() }.isSuccess
        var ok = true
        for (account in knownAccounts) {
            for (factory in listOf(store.physicsLabVault, store.physicsDemoVault, store.citelVault)) {
                if (runCatching { factory?.invoke(account)?.clear() }.isFailure) ok = false
            }
            if (!clearPhyVlabCredentials(account)) ok = false
        }
        if (runCatching { store.flowerAiVault?.clear() }.isFailure) ok = false
        return ok
    }

    fun physicsLabVault(accountScope: String): CredentialVault? = store.physicsLabVault?.invoke(accountScope)
    fun physicsDemoVault(accountScope: String): CredentialVault? = store.physicsDemoVault?.invoke(accountScope)
    fun citelVault(accountScope: String): CredentialVault? = store.citelVault?.invoke(accountScope)
    fun phyVlabVault(accountScope: String): CredentialVault? = store.phyVlabVault?.invoke(accountScope)
    internal fun phyVlabSessionVault(accountScope: String): CredentialVault? =
        phyVlabVault("$accountScope.moodle-session")

    internal suspend fun clearPhyVlabCredentials(accountScope: String): Boolean {
        val sessionCleared = runCatching { phyVlabSessionVault(accountScope)?.clear() }.isSuccess
        val accountCleared = runCatching { phyVlabVault(accountScope)?.clear() }.isSuccess
        return sessionCleared && accountCleared
    }

    val remoteVault: ((String) -> CredentialVault)? get() = store.remoteVault
    val flowerAiVault: CredentialVault? get() = store.flowerAiVault

    val canStoreCredentials: Boolean get() = store.credentialVault != null

    /**
     * Keep the preference in sync with the checkbox immediately.  The credential
     * itself is still written only after a successful login, but opting out must
     * remove an old Keychain item right away rather than waiting for logout.
     */
    suspend fun setRememberCredentials(enabled: Boolean): Boolean {
        return if (enabled) {
            runCatching {
                store.preferences.setShouldRememberCredentials(true)
            }.isSuccess
        } else {
            clear()
        }
    }

    suspend fun restore(): CredentialRestoreResult {
        val vault = store.credentialVault ?: return CredentialRestoreResult.Unavailable
        val rememberCredentials = store.preferences.shouldRememberCredentials()
        if (!rememberCredentials) {
            // 未记住/安装标记缺失只表示不自动登录；不能据此删除仍在安全存储中的密码。
            return CredentialRestoreResult.Empty
        }

        return try {
            val credentials = vault.load()
            if (credentials == null) {
                CredentialRestoreResult.Empty
            } else {
                CredentialRestoreResult.Restored(credentials)
            }
        } catch (_: Exception) {
            CredentialRestoreResult.Failed
        }
    }

    suspend fun persistAfterLogin(
        credentials: Credentials,
        rememberCredentials: Boolean,
    ): Boolean {
        val vault = store.credentialVault
        if (!rememberCredentials || vault == null) {
            return clear()
        }

        return try {
            vault.save(credentials)
            store.preferences.setShouldRememberCredentials(true)
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun clear(): Boolean {
        val vaultResult = runCatching { store.credentialVault?.clear() }
        val preferenceResult = runCatching {
            store.preferences.setShouldRememberCredentials(false)
        }
        return vaultResult.isSuccess && preferenceResult.isSuccess
    }

    /** Full local-data wipe: remove the preference marker itself, not merely set it false. */
    suspend fun purge(): Boolean {
        val vaultResult = runCatching { store.credentialVault?.clear() }
        val preferenceResult = runCatching {
            store.preferences.clearRememberCredentialsSetting()
        }
        return vaultResult.isSuccess && preferenceResult.isSuccess
    }
}
