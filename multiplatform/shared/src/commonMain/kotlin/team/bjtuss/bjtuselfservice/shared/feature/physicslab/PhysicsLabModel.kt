package team.bjtuss.bjtuselfservice.shared.feature.physicslab

import team.bjtuss.bjtuselfservice.shared.runtime.AccountWork
import team.bjtuss.bjtuselfservice.shared.runtime.inAccount
import team.bjtuss.bjtuselfservice.shared.runtime.accountState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.security.CredentialVault
import team.bjtuss.bjtuselfservice.shared.domain.change.DataChangeRecorder
import team.bjtuss.bjtuselfservice.shared.domain.change.recordSafely
import team.bjtuss.bjtuselfservice.shared.sync.RefreshSource
import team.bjtuss.bjtuselfservice.shared.sync.cachedSourceSyncTime
import team.bjtuss.bjtuselfservice.shared.sync.recordSyncTime
import kotlin.time.Clock

data class PhysicsLabState(
    val enabled: Boolean = false,
    val username: String = "",
    val labs: List<PhysicsLab> = emptyList(),
    val refreshing: Boolean = false,
    val fromCache: Boolean = false,
    val message: String? = null,
    val failed: Boolean = false,
    val synced: Boolean = false,
    val configured: Boolean = false,
    val syncedAtEpochSeconds: Long? = null,
)

class PhysicsLabModel(
    private val scope: String,
    private val cache: CacheStore,
    private val vault: CredentialVault?,
    private val remote: PhysicsLabRemote,
    private val changeRecorder: DataChangeRecorder<PhysicsLab>? = null,
    private val accountWork: AccountWork? = null,
    refreshScope: CoroutineScope? = null,
) {
    private val mutableState = accountWork.accountState(PhysicsLabState(username = scope))
    val state = mutableState.asStateFlow()
    private val mutex = Mutex()
    private val initializationMutex = Mutex()
    private val refreshRequest = ExperimentRefresh(refreshScope, mutex) {
        if (state.value.enabled) fetchLabs()
    }
    private var initialized = false
    private var syncedBeforeActivation = false
    private var resetChangeBaseline = false
    private var twoWeekOverrides: Map<String, Boolean> = emptyMap()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    internal suspend fun restorePassword(expected: Credentials?, next: Credentials) {
        initialize()
        mutex.withLock {
            val storage = checkNotNull(vault)
            check(storage.load() == expected)
            storeAccount(next, state.value.enabled, savePassword = true, imported = true)
        }
    }

    suspend fun initialize() = accountWork.inAccount { initializeInAccount() }

    private suspend fun initializeInAccount() = initializationMutex.withLock {
        if (initialized) return@withLock
        val enabled = cache.metadata(scope, "physicslab.enabled") == "true"
        resetChangeBaseline = cache.metadata(scope, "physicslab.changeBaselinePending") == "true"
        val credentials = try {
            if (cache.metadata(scope, "physicslab.configured") != "false") vault?.load() else null
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        if (credentials?.isValid == true && cache.metadata(scope, "physicslab.configured") == null) {
            cache.putMetadata(scope, "physicslab.configured", "true")
            cache.putMetadata(scope, "physicslab.username", credentials.username)
        }
        twoWeekOverrides = runCatching {
            json.decodeFromString<Map<String, Boolean>>(cache.metadata(scope, "physicslab.twoWeekOverrides").orEmpty())
        }.getOrDefault(emptyMap())
        val labs = applyWeekOverrides(runCatching { json.decodeFromString<List<PhysicsLab>>(cache.metadata(scope, "physicslab.results").orEmpty()) }.getOrDefault(emptyList()))
        val username = credentials?.username ?: cache.metadata(scope, "physicslab.username")?.takeIf { it.isNotBlank() } ?: scope
        mutableState.value = PhysicsLabState(enabled && credentials?.isValid == true, username, labs, fromCache = labs.isNotEmpty(),
            configured = credentials?.isValid == true,
            syncedAtEpochSeconds = cachedSourceSyncTime(cache, scope, RefreshSource.PHYSICS_LAB))
        initialized = true
    }
    /** Separate lab credentials must be configured before activation. */
    suspend fun setEnabled(enabled: Boolean) = accountWork.inAccount { setEnabledInAccount(enabled = enabled) }

    private suspend fun setEnabledInAccount(enabled: Boolean) {
        initialize()
        mutex.withLock {
            if (enabled && !mutableState.value.configured) return@withLock
            if (mutableState.value.enabled == enabled) return@withLock
            cache.putMetadata(scope, "physicslab.enabled", enabled.toString())
            mutableState.value = mutableState.value.copy(enabled = enabled, failed = false, message = null)
        }
    }
    suspend fun configure(username: String, password: String, enabled: Boolean) = accountWork.inAccount { configureInAccount(username = username, password = password, enabled = enabled) }

    private suspend fun configureInAccount(username: String, password: String, enabled: Boolean) {
        initialize()
        mutex.withLock {
            try {
                val existing = vault?.load()
                val next = if (password.isNotBlank()) Credentials(username.trim(), password)
                    else existing?.takeIf { it.username == username.trim() }
                if (next == null || !next.isValid) throw PhysicsLabFailure("请填写实验系统账号和密码。")
                storeAccount(next, enabled, savePassword = password.isNotBlank())
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                mutableState.value = mutableState.value.copy(failed = true, message = (e as? PhysicsLabFailure)?.userMessage ?: "安全保存失败，请重试。")
                return
            }
        }
        if (enabled) refresh()
    }
    suspend fun refresh() = accountWork.inAccount { refreshInAccount() }

    private suspend fun refreshInAccount() {
        initializeInAccount()
        refreshRequest.run()
    }

    suspend fun saveAccountAndSync(username: String, password: String): Boolean = accountWork.inAccount { saveAccountAndSyncInAccount(username = username, password = password) }

    private suspend fun saveAccountAndSyncInAccount(username: String, password: String): Boolean {
        initialize()
        configure(username, password, state.value.enabled)
        if (state.value.failed || !state.value.configured) return false
        if (!state.value.enabled) mutex.withLock { fetchLabs() }
        return !state.value.failed && state.value.configured
    }

    suspend fun clearConfiguration(): Boolean = accountWork.inAccount { clearConfigurationInAccount() }

    private suspend fun clearConfigurationInAccount(): Boolean {
        initialize()
        return mutex.withLock {
            try { vault?.clear() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                mutableState.value = mutableState.value.copy(failed = true, message = "密码清除失败，请重试。")
                return@withLock false
            }
            cache.putMetadata(scope, "physicslab.username", mutableState.value.username)
            cache.putMetadata(scope, "physicslab.enabled", "false")
            cache.putMetadata(scope, "physicslab.configured", "false")
            mutableState.value = mutableState.value.copy(
                enabled = false,
                configured = false,
                failed = false,
                message = "已清除密码并关闭物理实验，账号已保留。",
            )
            true
        }
    }

    private suspend fun storeAccount(next: Credentials, enabled: Boolean, savePassword: Boolean, imported: Boolean = false) {
        syncedBeforeActivation = false
        if (savePassword) {
            val storage = vault ?: throw PhysicsLabFailure("当前平台安全存储不可用。")
            storage.save(next)
        }
        val changedAccount = next.username != mutableState.value.username && next.username.isNotBlank()
        if (changedAccount) {
            resetChangeBaseline = true
            cache.putMetadata(scope, "physicslab.changeBaselinePending", "true")
            cache.putMetadata(scope, "physicslab.results", "[]")
            cache.putMetadata(scope, "physicslab.twoWeekOverrides", "{}")
            cache.putMetadata(scope, "refresh_synced_at_v1.${RefreshSource.PHYSICS_LAB.wire}", "")
            twoWeekOverrides = emptyMap()
        }
        cache.putMetadata(scope, "physicslab.enabled", enabled.toString())
        cache.putMetadata(scope, "physicslab.username", if (imported) "" else next.username)
        cache.putMetadata(scope, "physicslab.configured", "true")
        mutableState.value = mutableState.value.copy(enabled = enabled, username = next.username,
            labs = if (changedAccount) emptyList() else mutableState.value.labs, failed = false,
            message = if (enabled) null else "已保存，物理实验同步已关闭。", configured = next.isValid)
    }

    /** 引导只接收新账号。先验证再保存，失败后重启仍能重新填写。 */
    internal suspend fun configureFromGuide(candidate: Credentials): Boolean = accountWork.inAccount {
        initialize()
        mutex.withLock {
            if (!candidate.isValid || state.value.configured) return@withLock false
            fetchLabs(candidate)
            syncedBeforeActivation = !state.value.failed && state.value.configured
            syncedBeforeActivation
        }
    }

    /** 引导成功后的首次启用复用刚取回的实验，手动刷新不受影响。 */
    internal suspend fun refreshForAppEntry() = accountWork.inAccount {
        val alreadySynced = mutex.withLock { syncedBeforeActivation.also { syncedBeforeActivation = false } }
        if (!alreadySynced) refresh()
    }

    private suspend fun fetchLabs(candidate: Credentials? = null) {
        mutableState.value = mutableState.value.copy(refreshing = true, message = null, failed = false)
        try {
            val credentials = candidate ?: vault?.load() ?: throw PhysicsLabFailure("请在应用设置中配置物理实验账号和密码。")
            val fetchedResult = withTimeout(30_000) { remote.fetchWithRoute(credentials) }
            val fetched = fetchedResult.labs
            if (candidate != null) storeAccount(candidate, enabled = false, savePassword = true)
            val labs = applyWeekOverrides(fetched)
            val before = mutableState.value.labs
            cache.putMetadata(scope, "physicslab.results", json.encodeToString(labs))
            recordSyncTime(cache, scope, RefreshSource.PHYSICS_LAB, Clock.System.now().epochSeconds)
            if (resetChangeBaseline) cache.putMetadata(scope, "physicslab.changeBaselinePending", "false")
            val syncMessage = if (fetchedResult.viaWebVpn) {
                "已通过 WebVPN 同步 ${labs.size} 个实验。"
            } else {
                "已同步 ${labs.size} 个实验。"
            }
            mutableState.value = mutableState.value.copy(labs = labs, username = credentials.username, fromCache = false, failed = false, synced = true,
                syncedAtEpochSeconds = cachedSourceSyncTime(cache, scope, RefreshSource.PHYSICS_LAB), message = syncMessage)
            changeRecorder.recordSafely(if (resetChangeBaseline) labs else before, labs)
            resetChangeBaseline = false
        } catch (e: TimeoutCancellationException) {
            mutableState.value = mutableState.value.copy(fromCache = true, failed = true, message = "连接超时，请检查网络；继续使用缓存。")
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            mutableState.value = mutableState.value.copy(fromCache = true, failed = true, message = (e as? PhysicsLabFailure)?.userMessage ?: "无法连接实验系统，请检查网络；继续使用缓存。")
        } finally { mutableState.value = mutableState.value.copy(refreshing = false) }
    }
    private fun applyWeekOverrides(labs: List<PhysicsLab>): List<PhysicsLab> = labs.map { lab ->
        val twoWeeks = twoWeekOverrides[lab.durationSettingKey] ?: (physicsLabWeekCount(lab.name) == 2)
        lab.copy(weekCount = if (twoWeeks) 2 else 1)
    }

    /** 本地时长设置：更新 Flow 后首页、课表与日历立即使用新的日期集合。 */
    suspend fun setTwoWeeks(lab: PhysicsLab, twoWeeks: Boolean) = accountWork.inAccount { setTwoWeeksInAccount(lab = lab, twoWeeks = twoWeeks) }

    private suspend fun setTwoWeeksInAccount(lab: PhysicsLab, twoWeeks: Boolean) {
        initialize()
        mutex.withLock {
            if (mutableState.value.labs.none { it.durationSettingKey == lab.durationSettingKey }) return@withLock
            val overrides = twoWeekOverrides + (lab.durationSettingKey to twoWeeks)
            cache.putMetadata(scope, "physicslab.twoWeekOverrides", json.encodeToString(overrides))
            twoWeekOverrides = overrides
            val labs = applyWeekOverrides(mutableState.value.labs)
            val before = mutableState.value.labs
            cache.putMetadata(scope, "physicslab.results", json.encodeToString(labs))
            mutableState.value = mutableState.value.copy(labs = labs)
            changeRecorder.recordSafely(before, labs)
        }
    }

    suspend fun savedPassword(): String = accountWork.inAccount { savedPasswordInAccount() }

    private suspend fun savedPasswordInAccount(): String = try {
        if (cache.metadata(scope, "physicslab.configured") == "true") vault?.load()?.password.orEmpty() else ""
    } catch (e: CancellationException) { throw e } catch (_: Exception) { "" }
}
