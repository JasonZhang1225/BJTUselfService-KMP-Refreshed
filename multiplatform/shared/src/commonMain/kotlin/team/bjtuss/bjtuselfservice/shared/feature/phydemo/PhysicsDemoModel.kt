package team.bjtuss.bjtuselfservice.shared.feature.phydemo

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
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.security.CredentialVault
import team.bjtuss.bjtuselfservice.shared.domain.change.DataChangeRecorder
import team.bjtuss.bjtuselfservice.shared.domain.change.recordSafely
import team.bjtuss.bjtuselfservice.shared.feature.physicslab.ExperimentRefresh
import team.bjtuss.bjtuselfservice.shared.sync.RefreshSource
import team.bjtuss.bjtuselfservice.shared.sync.cachedSourceSyncTime
import team.bjtuss.bjtuselfservice.shared.sync.recordSyncTime

data class PhysicsDemoState(val username: String = "", val configured: Boolean = false, val enabled: Boolean = false,
    val bookings: List<PhysicsDemoBooking> = emptyList(), val refreshing: Boolean = false, val fromCache: Boolean = false,
    val failed: Boolean = false, val message: String? = null, val synced: Boolean = false, val lastSync: String? = null,
    val syncedAtEpochSeconds: Long? = null)

class PhysicsDemoModel(private val scope: String, private val cache: CacheStore,
    private val vault: CredentialVault?, private val remote: PhysicsDemoRemote,
    private val changeRecorder: DataChangeRecorder<PhysicsDemoBooking>? = null,
    private val accountWork: AccountWork? = null,
    refreshScope: CoroutineScope? = null,
) {
    private val mutableState = accountWork.accountState(PhysicsDemoState(username = scope))
    val state = mutableState.asStateFlow()
    private val mutex = Mutex()
    private val initializationMutex = Mutex()
    private val refreshRequest = ExperimentRefresh(refreshScope, mutex, isUpToDate = { state.value.synced }) {
        if (state.value.enabled && state.value.configured) fetchBookings()
    }
    private var initialized = false
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    internal suspend fun restorePassword(expected: Credentials?, next: Credentials) {
        initialize()
        mutex.withLock {
            val storage = checkNotNull(vault)
            check(storage.load() == expected)
            storage.save(next)
            cache.putMetadata(scope, "phydemo.configured", "true")
            cache.putMetadata(scope, "phydemo.username", "")
            if (state.value.username != next.username) {
                cache.putMetadata(scope, "phydemo.results", "[]")
                cache.putMetadata(scope, "phydemo.lastSync", "")
                cache.putMetadata(scope, "refresh_synced_at_v1.${RefreshSource.PHYSICS_DEMO.wire}", "")
                mutableState.value = PhysicsDemoState(next.username, configured = true, enabled = state.value.enabled)
            } else mutableState.value = state.value.copy(configured = true, failed = false, message = null)
        }
    }

    suspend fun initialize() = accountWork.inAccount { initializeInAccount() }

    private suspend fun initializeInAccount() = initializationMutex.withLock {
        if (initialized) return@withLock
        val configured = cache.metadata(scope, "phydemo.configured") != "false"
        val creds = try { if (configured) vault?.load() else null }
            catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        if (creds?.isValid == true && cache.metadata(scope, "phydemo.configured") == null) {
            cache.putMetadata(scope, "phydemo.configured", "true")
            cache.putMetadata(scope, "phydemo.username", creds.username)
        }
        val cachedResults = cache.metadata(scope,"phydemo.results")
        val bookings = runCatching { json.decodeFromString<List<PhysicsDemoBooking>>(cachedResults.orEmpty()) }.getOrDefault(emptyList())
        mutableState.value = PhysicsDemoState(username = creds?.username ?: cache.metadata(scope,"phydemo.username") ?: scope,
            configured = creds?.isValid == true, enabled = creds?.isValid == true && cache.metadata(scope,"phydemo.enabled") == "true",
            bookings = bookings, fromCache = creds?.isValid == true && cachedResults != null,
            lastSync = cache.metadata(scope,"phydemo.lastSync"),
            syncedAtEpochSeconds = cachedSourceSyncTime(cache, scope, RefreshSource.PHYSICS_DEMO))
        initialized = true
    }

    suspend fun configure(username: String, password: String): Boolean = accountWork.inAccount { configureInAccount(username = username, password = password) }

    private suspend fun configureInAccount(username: String, password: String): Boolean {
        initialize()
        return mutex.withLock {
            mutableState.value = state.value.copy(refreshing = true, failed = false, message = null)
            try {
                val storage = vault ?: throw PhysicsDemoFailure("当前平台安全存储不可用。")
                val creds = if (password.isNotBlank()) Credentials(username.trim(),password)
                    else storage.load()?.takeIf { it.username == username.trim() }
                if (creds?.isValid != true) throw PhysicsDemoFailure("请填写演示实验系统的独立账号和密码。")
                // Validate first; a mistyped account never replaces existing credentials/results.
                val fetchResult = withTimeout(40_000) { remote.fetchWithRoute(creds) }
                val bookings = fetchResult.bookings
                val before = if (creds.username != state.value.username || !state.value.configured) bookings else state.value.bookings
                storage.save(creds)
                cache.putMetadata(scope,"phydemo.username",creds.username)
                cache.putMetadata(scope,"phydemo.configured","true")
                cache.putMetadata(scope,"phydemo.enabled","true")
                cache.putMetadata(scope,"phydemo.results",json.encodeToString(bookings))
                val updated = Clock.System.now().toLocalDateTime(TimeZone.of("Asia/Shanghai")).toString()
                cache.putMetadata(scope,"phydemo.lastSync",updated)
                recordSyncTime(cache, scope, RefreshSource.PHYSICS_DEMO, Clock.System.now().epochSeconds)
                val syncMessage = if (fetchResult.viaWebVpn) {
                    "已通过 WebVPN 查询 ${bookings.size} 个预约。"
                } else {
                    "已查询 ${bookings.size} 个预约。"
                }
                mutableState.value = PhysicsDemoState(creds.username,true,true,bookings,message = syncMessage, synced = true, lastSync = updated,
                    syncedAtEpochSeconds = cachedSourceSyncTime(cache, scope, RefreshSource.PHYSICS_DEMO))
                changeRecorder.recordSafely(before, bookings)
                true
            } catch (e: TimeoutCancellationException) {
                mutableState.value = state.value.copy(failed = true, message = "连接超时，请检查网络后重试。")
                false
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                mutableState.value = state.value.copy(failed = true, message = (e as? PhysicsDemoFailure)?.message ?: "演示实验查询或安全保存失败。")
                false
            } finally { mutableState.value = state.value.copy(refreshing = false) }
        }
    }

    /** [onlyIfUnsynced] 用于进入 App/页面时的自动同步：本次会话已成功查询过则不重复访问网络。 */
    suspend fun refresh(onlyIfUnsynced: Boolean = false) = accountWork.inAccount { refreshInAccount(onlyIfUnsynced = onlyIfUnsynced) }

    private suspend fun refreshInAccount(onlyIfUnsynced: Boolean = false) {
        initializeInAccount()
        val joined = refreshRequest.run(onlyIfUnsynced)
        // First-entry callers still get one chance to fill missing data after a failed round.
        if (joined && onlyIfUnsynced && !state.value.synced) refreshRequest.run(onlyIfUnsynced = true)
    }

    private suspend fun fetchBookings() {
        mutableState.value = state.value.copy(refreshing = true,failed = false,message = null)
        try {
            val creds = vault?.load() ?: throw PhysicsDemoFailure("请配置演示实验账号。")
            val fetchResult = withTimeout(40_000) { remote.fetchWithRoute(creds) }
            val bookings = fetchResult.bookings
            val before = state.value.bookings
            cache.putMetadata(scope,"phydemo.results",json.encodeToString(bookings))
            val updated = Clock.System.now().toLocalDateTime(TimeZone.of("Asia/Shanghai")).toString()
            cache.putMetadata(scope,"phydemo.lastSync",updated)
            recordSyncTime(cache, scope, RefreshSource.PHYSICS_DEMO, Clock.System.now().epochSeconds)
            val syncMessage = if (fetchResult.viaWebVpn) {
                "已通过 WebVPN 查询 ${bookings.size} 个预约。"
            } else {
                "已查询 ${bookings.size} 个预约。"
            }
            mutableState.value = state.value.copy(bookings = bookings,fromCache = false,synced = true,lastSync = updated,
                syncedAtEpochSeconds = cachedSourceSyncTime(cache, scope, RefreshSource.PHYSICS_DEMO),message = syncMessage)
            changeRecorder.recordSafely(before, bookings)
        } catch (e: TimeoutCancellationException) {
            mutableState.value = state.value.copy(fromCache = true, failed = true,message = "连接超时，显示上次查询结果。")
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            mutableState.value = state.value.copy(fromCache = true,failed = true,message = (e as? PhysicsDemoFailure)?.message ?: "无法连接演示实验，显示上次查询结果。")
        } finally { mutableState.value = state.value.copy(refreshing = false) }
    }

    suspend fun setEnabled(enabled: Boolean) = accountWork.inAccount { setEnabledInAccount(enabled = enabled) }

    private suspend fun setEnabledInAccount(enabled: Boolean) {
        initialize()
        mutex.withLock {
            if (enabled && !state.value.configured) return@withLock
            cache.putMetadata(scope,"phydemo.enabled",enabled.toString())
            mutableState.value = state.value.copy(enabled = enabled)
        }
        if (enabled) refresh()
    }

    suspend fun clearConfiguration() = accountWork.inAccount { clearConfigurationInAccount() }

    private suspend fun clearConfigurationInAccount() {
        initialize()
        mutex.withLock {
            try {
                vault?.clear()
                cache.putMetadata(scope,"phydemo.configured","false")
                cache.putMetadata(scope,"phydemo.enabled","false")
                cache.putMetadata(scope,"phydemo.results","[]")
                cache.putMetadata(scope,"phydemo.lastSync","")
                mutableState.value = PhysicsDemoState(username = state.value.username,message = "已清除密码和演示实验缓存。")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { mutableState.value = state.value.copy(failed = true,message = "清除失败，请重试。") }
        }
    }
}
