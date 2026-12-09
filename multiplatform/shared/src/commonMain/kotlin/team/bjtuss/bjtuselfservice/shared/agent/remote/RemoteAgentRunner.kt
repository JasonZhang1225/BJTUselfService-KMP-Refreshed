package team.bjtuss.bjtuselfservice.shared.agent.remote

import team.bjtuss.bjtuselfservice.shared.runtime.AccountMutationLock
import team.bjtuss.bjtuselfservice.shared.runtime.inAccount
import team.bjtuss.bjtuselfservice.shared.runtime.accountCommit
import kotlin.math.min
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import team.bjtuss.bjtuselfservice.shared.agent.AGENT_PHYVLAB_CAPTCHA_REQUIRED
import team.bjtuss.bjtuselfservice.shared.agent.AgentDetailException
import team.bjtuss.bjtuselfservice.shared.data.home.HomeChangeFeedRepository
import team.bjtuss.bjtuselfservice.shared.files.FileContent
import team.bjtuss.bjtuselfservice.shared.sync.RefreshReport
import team.bjtuss.bjtuselfservice.shared.sync.RefreshStatus

/** 运行阶段：界面据此说明“为什么没在同步”。 */
enum class RemotePhase {
    DISABLED,
    NOT_PAIRED,
    /** App 未登录或会话未就绪：不上传、不领取任务（轮询仍保持在线）。 */
    WAITING_FOR_LOGIN,
    RUNNING,
    /** 当前登录的学校账号与绑定时不同：暂停，需重新配对。 */
    ACCOUNT_MISMATCH,
    /** Site 返回 401（设备被撤销或令牌失效）：停止，需重新配对。 */
    NEEDS_PAIRING,
    PROTOCOL_MISMATCH,
}

data class RemoteAgentStatus(
    val phase: RemotePhase = RemotePhase.DISABLED,
    val lastUploadAt: Long? = null,
    val lastRefreshAt: Long? = null,
    val lastSeenAt: Long? = null,
    val lastError: String? = null,
    val nextUploadAt: Long? = null,
    val activeTasks: Int = 0,
    val lastSequence: Long = 0,
)

/** 平台侧能力：全量刷新（交给 App 当前会话的公共刷新服务）与读取本机缓存生成快照。 */
interface RemoteRefreshExecutor {
    fun currentAccountWork(): team.bjtuss.bjtuselfservice.shared.runtime.AccountWork? = null

    /** 当前登录账号；未登录返回 null。 */
    fun currentAccountScope(): String?

    /** The active session's feed; the same instance that the home screen observes. */
    fun manualAssignmentFeed(): HomeChangeFeedRepository? = null

    /** 执行一次全量刷新；未登录或会话未就绪返回 null。来源记为 scheduled/remote。 */
    suspend fun refreshAll(remote: Boolean): RefreshReport?

    /** 用当前缓存生成快照内容；读取失败返回 null。 */
    suspend fun snapshotContent(scopes: Set<RemoteScope>, lastStates: Map<String, RemoteSourceState>): RemoteSnapshotContent?

    suspend fun query(task: RemoteTask, scopes: Set<RemoteScope>): RemoteQueryOutcome? = null

    /** 同步后、生成快照前补未交作业的详情；失败不影响上传。 */
    suspend fun prepareAssignmentDetails(scopes: Set<RemoteScope>) {}

    /** 这轮的附件计划；未登录或不支持时返回 null，不增不删。 */
    suspend fun attachmentPlan(scopes: Set<RemoteScope>): RemoteAttachmentPlan? = null

    /** 当前会话的学校作业忽略状态；轻量同步用，缺省表示该宿主不支持。 */
    fun assignmentCompletionStore(): team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionStore? = null

    /** 当前会话的课程回放续播位置；轻量同步用，缺省表示该宿主不支持。 */
    fun playbackPositionStore(): team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackPositionStore? = null

    /** 读取要上传的附件；超过 5 MB 返回 null。 */
    suspend fun readAttachment(ref: RemoteAttachmentRef): FileContent? = null
}

sealed interface RemoteUploadOutcome {
    data class Uploaded(val sequence: Long, val duplicate: Boolean) : RemoteUploadOutcome
    data class Failed(val failure: RemoteCall.Failure) : RemoteUploadOutcome
    data class Skipped(val reason: String) : RemoteUploadOutcome
}

/** 轻量同步不上传学校快照，因此单独区分“已完成”和失败。 */
sealed interface RemoteLightSyncOutcome {
    data object Synced : RemoteLightSyncOutcome
    data class Failed(val failure: RemoteCall.Failure) : RemoteLightSyncOutcome
    data class Skipped(val reason: String) : RemoteLightSyncOutcome
}

/**
 * Windows 常驻组件的调度核心（计划 PR 4）。
 *
 * - 两个独立计时器：每 [RemoteAgentConfig.uploadIntervalSeconds] 先全量刷新再上报快照；
 *   每 [RemoteAgentConfig.pollIntervalSeconds] 只向 Site 领取任务，空轮询不访问学校、不读快照。
 * - 上传失败只重传同一份快照（不重复登录学校）；序号取 max(上次+1, 当前毫秒)，本地状态丢失也不会倒退。
 * - 失败指数退避加抖动，429 遵守 Retry-After；401 停止并提示重新配对；改间隔时重新计算，不另起循环；
 *   休眠恢复后只补一次，不追补离线期间的所有周期。
 * - 任务至少一次交付：本地记录已完成结果，同一请求被重新投递时直接重传结果。
 */
/** 与 Site 的 `LIMITS.attachmentChunkBytes` 一致：D1 单行放不下 5 MB。 */
const val REMOTE_ATTACHMENT_CHUNK_BYTES = 1024 * 1024
private const val MAX_ATTACHMENT_UPLOADS_PER_CYCLE = 10

class RemoteAgentRunner(
    private val configFlow: StateFlow<RemoteAgentConfig>,
    private val client: () -> RemoteSiteClient?,
    private val executor: RemoteRefreshExecutor,
    private val store: RemoteAgentStore,
    private val clock: () -> Long,
    private val random: Random = Random.Default,
    /** 一“秒”对应的毫秒数；测试用较小值压缩时间。 */
    private val secondMillis: Long = 1_000,
) {
    private val statusState = MutableStateFlow(initialStatus())
    val status: StateFlow<RemoteAgentStatus> = statusState.asStateFlow()

    private val uploadMutex = Mutex()
    private val lightMutex = Mutex()
    private val bindingLock = AccountMutationLock()
    private var bindingGeneration = 0L
    private val resultMutex = Mutex()

    /**
     * Runs a configuration change, then bumps the binding generation.
     *
     * The block must NOT run under [bindingLock]: its cache writes take the account lock, while
     * [admitBinding] takes the account lock *before* [bindingLock]. Holding both in the opposite order
     * deadlocks — a settings toggle on the UI thread could freeze against an in-flight upload cycle.
     * Admission stays atomic because every block persists through the cache (account lock) before it
     * publishes [configFlow], so no admission can interleave with a configuration change.
     */
    internal fun <T> changeConfiguration(block: () -> T): T {
        val previous = configFlow.value
        try {
            return block()
        } finally {
            bindingLock.withLock { if (!configFlow.value.hasSameBinding(previous)) bindingGeneration++ }
        }
    }

    private fun RemoteAgentConfig.hasSameBinding(other: RemoteAgentConfig): Boolean =
        runnable == other.runnable && siteUrl == other.siteUrl && deviceId == other.deviceId &&
            accountBindingId == other.accountBindingId && accountScope == other.accountScope &&
            scopesRevision == other.scopesRevision && scopes == other.scopes

    private suspend fun admitBinding(expected: RemoteAgentConfig, generation: Long, block: () -> Unit = {}): Boolean = accountCommit {
        bindingLock.withLock {
            if (generation != bindingGeneration || !expected.hasSameBinding(configFlow.value) ||
                executor.currentAccountScope() != expected.accountScope) return@withLock false
            block()
            true
        }
    }
    /** 同一请求的新旧租约共用尚在执行的结果，不能各自访问学校。 */
    private val inFlightTasks = mutableMapOf<String, CompletableDeferred<RemoteStoredResult>>()
    /** 上传、轮询和错误记录并发改同一份持久状态：只能在锁内“读—改—写”各自的字段，不能整份覆盖。 */
    private val stateMutex = Mutex()

    private suspend fun updateState(transform: (RemoteAgentPersistedState) -> RemoteAgentPersistedState): RemoteAgentPersistedState =
        stateMutex.withLock {
            val current = store.loadState()
            val next = transform(current)
            if (next != current) accountCommit { store.saveState(next) }
            next
        }
    private var jobs: List<Job> = emptyList()
    private val lifecycleLock = team.bjtuss.bjtuselfservice.shared.runtime.AccountMutationLock()
    private val stoppingJobs = mutableSetOf<Job>()
    @kotlin.concurrent.Volatile private var stopped: RemotePhase? = null

    private fun initialStatus(): RemoteAgentStatus {
        val state = store.loadState()
        return RemoteAgentStatus(
            phase = phaseFor(configFlow.value),
            lastUploadAt = state.lastUploadAt,
            lastRefreshAt = state.lastRefreshAt,
            lastSeenAt = state.lastSeenAt,
            lastError = state.lastError,
            lastSequence = state.lastSequence,
        )
    }

    private fun phaseFor(config: RemoteAgentConfig): RemotePhase = when {
        !config.paired -> RemotePhase.NOT_PAIRED
        !config.runnable -> RemotePhase.DISABLED
        stopped != null -> stopped!!
        executor.currentAccountScope() == null -> RemotePhase.WAITING_FOR_LOGIN
        executor.currentAccountScope() != config.accountScope -> RemotePhase.ACCOUNT_MISMATCH
        else -> RemotePhase.RUNNING
    }

    private fun refreshPhase() = statusState.update { it.copy(phase = phaseFor(configFlow.value)) }

    private suspend fun bindingStillCurrent(expected: RemoteAgentConfig): Boolean {
        accountCommit { Unit }
        val current = configFlow.value
        return current.runnable && current.siteUrl == expected.siteUrl && current.deviceId == expected.deviceId &&
            current.accountBindingId == expected.accountBindingId && current.accountScope == expected.accountScope &&
            current.scopesRevision == expected.scopesRevision && current.scopeSet == expected.scopeSet &&
            executor.currentAccountScope() == expected.accountScope
    }

    /** 启动两个循环；重复调用不会多开。 */
    fun start(scope: CoroutineScope) = lifecycleLock.withLock {
        if (jobs.any { it.isActive }) return@withLock
        jobs = listOf(scope.launch { uploadLoop() }, scope.launch { pollLoop() })
    }

    fun stop() = lifecycleLock.withLock {
        stoppingJobs += jobs
        jobs.forEach { it.cancel() }
        jobs = emptyList()
    }

    suspend fun stopAndJoin() {
        stop()
        val pending = lifecycleLock.withLock { stoppingJobs.toList() }
        pending.forEach { it.join() }
        lifecycleLock.withLock { stoppingJobs.removeAll(pending.toSet()) }
    }

    /** 重新配对或用户手动恢复后清除“需重新配对/版本不一致”的停止状态。 */
    fun clearStopped() {
        stopped = null
        refreshPhase()
    }

    internal fun resetAfterCleanup() {
        stopped = null
        statusState.value = initialStatus()
    }

    private suspend fun waitForRunnable(): RemoteAgentConfig {
        while (true) {
            refreshPhase()
            val config = configFlow.value
            if (config.runnable && config.backgroundSync && stopped == null) return config
            // 设置变化即重新判断；登录状态变化没有事件，最多 5 秒复查一次。
            withTimeoutOrNull(5 * secondMillis) { configFlow.first { it != config } }
        }
    }

    /** 等到 [atSeconds] 或设置变化；返回 true 表示时间到了。 */
    private suspend fun waitUntil(atSeconds: Long, config: RemoteAgentConfig): Boolean {
        val waitMillis = (atSeconds - clock()) * secondMillis
        if (waitMillis <= 0) return true
        return withTimeoutOrNull(waitMillis) { configFlow.first { it != config } } == null
    }

    private suspend fun uploadLoop() {
        var failures = 0
        var nextAttempt: Long? = null
        while (currentCoroutineIsActive()) {
            val config = waitForRunnable()
            val state = store.loadState()
            // 启动时：到期就立即刷新上报；否则按上次尝试时间排下一轮（不追补错过的周期）。
            val due = nextAttempt ?: ((state.lastUploadAttemptAt ?: 0) + config.uploadIntervalSeconds)
            statusState.update { it.copy(nextUploadAt = due) }
            if (!waitUntil(due, config)) continue
            if (phaseFor(configFlow.value) != RemotePhase.RUNNING) {
                // 等登录：不计失败，稍后再试。
                nextAttempt = clock() + 30
                continue
            }
            when (val outcome = runUploadCycle(refreshFirst = true, remote = false)) {
                is RemoteUploadOutcome.Uploaded -> { failures = 0; nextAttempt = null }
                is RemoteUploadOutcome.Skipped -> { nextAttempt = clock() + 30 }
                is RemoteUploadOutcome.Failed -> {
                    if (outcome.failure.isManualUpgrade()) {
                        // Legacy Sites still accept schema 2 snapshots; don't repeatedly refresh school data just to probe them.
                        failures = 0
                        nextAttempt = clock() + config.uploadIntervalSeconds
                    } else {
                        failures += 1
                        nextAttempt = clock() + retryDelaySeconds(outcome.failure, failures, base = 30, max = config.uploadIntervalSeconds.toLong())
                    }
                }
            }
        }
    }

    private suspend fun pollLoop() {
        var failures = 0
        while (currentCoroutineIsActive()) {
            val config = waitForRunnable()
            val delaySeconds = when (val outcome = pollOnce()) {
                null -> { failures = 0; config.pollIntervalSeconds.toLong() }
                else -> {
                    failures += 1
                    retryDelaySeconds(outcome, failures, base = config.pollIntervalSeconds.toLong(), max = 300)
                }
            }
            waitUntil(clock() + delaySeconds, config)
        }
    }

    /** 失败重试间隔：429 用服务器给的值；其余指数退避（加 ±20% 抖动），上限 [max]。 */
    internal fun retryDelaySeconds(failure: RemoteCall.Failure, failures: Int, base: Long, max: Long): Long {
        failure.retryAfterSeconds?.takeIf { failure.kind == RemoteFailureKind.RATE_LIMITED && it > 0 }?.let { return min(it, 3_600) }
        val exponent = (failures - 1).coerceIn(0, 16)
        val raw = min(max, base.coerceAtLeast(1) shl exponent)
        val jitter = 0.8 + random.nextDouble() * 0.4
        return (raw * jitter).toLong().coerceIn(1, max.coerceAtLeast(1))
    }

    private suspend fun handleTerminal(failure: RemoteCall.Failure) {
        when (failure.kind) {
            RemoteFailureKind.UNAUTHORIZED -> stopped = RemotePhase.NEEDS_PAIRING
            RemoteFailureKind.PROTOCOL_MISMATCH -> stopped = RemotePhase.PROTOCOL_MISMATCH
            else -> Unit
        }
        recordError(describe(failure))
    }

    private suspend fun recordError(message: String?) {
        updateState { it.copy(lastError = message) }
        statusState.update { it.copy(lastError = message, phase = phaseFor(configFlow.value)) }
    }

    /**
     * 一轮上报。[refreshFirst] 为 true 时先全量刷新再生成快照；有未送达且仍在本周期内的快照时只重传它。
     * [report] 由即时任务传入（已刷新过），避免重复刷新。
     */
    suspend fun runUploadCycle(refreshFirst: Boolean, remote: Boolean, report: RefreshReport? = null): RemoteUploadOutcome {
        val work = executor.currentAccountWork()
        val (config, generation) = bindingLock.withLock { configFlow.value to bindingGeneration }
        return try {
            work.inAccount { runUploadCycleInAccount(config, generation, refreshFirst, remote, report) }
        } catch (cancelled: CancellationException) {
            if (work != null && !work.isActive && kotlin.coroutines.coroutineContext.isActive) RemoteUploadOutcome.Skipped("account_changed")
            else throw cancelled
        }
    }

    /**
     * 只同步手动作业与轻量用户态（学校作业忽略、回放续播），不刷新学校、不生成/上传快照。
     * 用于用户改完一条数据后 2–3 秒内的即时同步，以及进入作业/回放页时的拉取。
     */
    suspend fun runLightSync(): RemoteLightSyncOutcome {
        val work = executor.currentAccountWork()
        val (config, generation) = bindingLock.withLock { configFlow.value to bindingGeneration }
        return try {
            work.inAccount { runLightSyncInAccount(config, generation) }
        } catch (cancelled: CancellationException) {
            if (work != null && !work.isActive && kotlin.coroutines.coroutineContext.isActive) RemoteLightSyncOutcome.Skipped("account_changed")
            else throw cancelled
        }
    }

    private suspend fun runLightSyncInAccount(config: RemoteAgentConfig, generation: Long): RemoteLightSyncOutcome =
        lightMutex.withLock {
            if (!config.runnable) return@withLock RemoteLightSyncOutcome.Skipped("disabled")
            val account = executor.currentAccountScope() ?: return@withLock RemoteLightSyncOutcome.Skipped("not_signed_in")
            if (account != config.accountScope) {
                refreshPhase()
                return@withLock RemoteLightSyncOutcome.Skipped("account_mismatch")
            }
            if (!admitBinding(config, generation)) return@withLock RemoteLightSyncOutcome.Skipped("configuration_changed")
            val api = client() ?: return@withLock RemoteLightSyncOutcome.Skipped("not_paired")
            val site = requireNotNull(config.siteUrl)
            var matchesAccount = false
            if (!admitBinding(config, generation) {
                matchesAccount = store.siteAccountMatches(site, account)
                if (matchesAccount) store.pinSiteAccount(site, account)
            }) return@withLock RemoteLightSyncOutcome.Skipped("configuration_changed")

            val feed = executor.manualAssignmentFeed()?.takeIf { RemoteScope.ASSIGNMENTS in config.scopeSet }
            val manual = if (feed == null) RemoteCall.Ok(Unit) else if (!matchesAccount) {
                RemoteCall.Failure(RemoteFailureKind.FORBIDDEN, RemoteErrorCode.BINDING_MISMATCH, "此 Site 已绑定其他学校账号")
            } else syncRemoteManualAssignments(api, config, store.cache, feed) { block -> admitBinding(config, generation, block) }
            if (manual == null || !admitBinding(config, generation)) return@withLock RemoteLightSyncOutcome.Skipped("configuration_changed")
            var failure: RemoteCall.Failure? = null
            if (manual is RemoteCall.Failure) {
                if (manual.kind == RemoteFailureKind.UNAUTHORIZED || manual.kind == RemoteFailureKind.PROTOCOL_MISMATCH) {
                    handleTerminal(manual)
                    return@withLock RemoteLightSyncOutcome.Failed(manual)
                }
                // 手动作业冲突不能阻塞独立的忽略/回放同步；记录后继续，最后再报告失败。
                if (!manual.isManualUpgrade()) failure = manual
            }

            val user = if (!matchesAccount) null else syncRemoteUserState(
                api, config, executor.assignmentCompletionStore(), executor.playbackPositionStore(),
            ) { block -> admitBinding(config, generation, block) }
            if (user == null || !admitBinding(config, generation)) return@withLock RemoteLightSyncOutcome.Skipped("configuration_changed")
            if (user is RemoteCall.Failure) {
                if (user.kind == RemoteFailureKind.UNAUTHORIZED || user.kind == RemoteFailureKind.PROTOCOL_MISMATCH) {
                    handleTerminal(user)
                    return@withLock RemoteLightSyncOutcome.Failed(user)
                }
                // 旧模板/缺少 0007 时静默降级；下一次全量同步仍会提示手动作业或模板版本。
                if (user.code !in setOf("user_state_unsupported", RemoteErrorCode.USER_STATE_SCHEMA_MISMATCH,
                        RemoteErrorCode.USER_STATE_STORAGE_UNAVAILABLE, "user_state_local_storage")) {
                    failure = failure ?: user
                }
            }
            if (failure != null) {
                recordError(describe(failure))
                return@withLock RemoteLightSyncOutcome.Failed(failure)
            }
            recordError(null)
            RemoteLightSyncOutcome.Synced
        }

    private suspend fun runUploadCycleInAccount(
        config: RemoteAgentConfig, generation: Long, refreshFirst: Boolean, remote: Boolean, report: RefreshReport?,
    ): RemoteUploadOutcome = uploadMutex.withLock {
            if (!config.runnable) return@withLock RemoteUploadOutcome.Skipped("disabled")
            val account = executor.currentAccountScope() ?: return@withLock RemoteUploadOutcome.Skipped("not_signed_in")
            if (account != config.accountScope) {
                refreshPhase()
                return@withLock RemoteUploadOutcome.Skipped("account_mismatch")
            }
            if (!admitBinding(config, generation)) return@withLock RemoteUploadOutcome.Skipped("configuration_changed")
            val api = client() ?: return@withLock RemoteUploadOutcome.Skipped("not_paired")
            val now = clock()
            var lastStates = updateState { it.copy(lastUploadAttemptAt = now) }.lastSourceStates
            val pending = store.loadPending()?.takeIf {
                it.deviceId == config.deviceId && it.accountBindingId == config.accountBindingId &&
                    now - it.generatedAt < config.uploadIntervalSeconds && it.scopes.toSet() == config.scopes.toSet() && it.scopesRevision == config.scopesRevision
            }
            val snapshot = if (pending != null && report == null) pending else {
                val refreshed = report ?: if (refreshFirst) executor.refreshAll(remote) else null
                if (!bindingStillCurrent(config)) return@withLock RemoteUploadOutcome.Skipped("configuration_changed")
                if (refreshed != null) {
                    lastStates = updateState {
                        it.copy(
                            lastRefreshAt = refreshed.finishedAtEpochSeconds,
                            lastSourceStates = refreshed.results.associate { r -> r.source.wire to RemoteSourceState(r.status.wire, r.fetchedAtEpochSeconds, r.reason) },
                        )
                    }.lastSourceStates
                    statusState.update { it.copy(lastRefreshAt = refreshed.finishedAtEpochSeconds) }
                }
                try {
                    executor.prepareAssignmentDetails(config.scopeSet)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    // 详情是补充内容：读不到时照常上传快照。
                }
                val content = executor.snapshotContent(config.scopeSet, lastStates)
                    ?: return@withLock RemoteUploadOutcome.Skipped("cache_unavailable")
                if (!bindingStillCurrent(config)) return@withLock RemoteUploadOutcome.Skipped("configuration_changed")
                val sequence = updateState { it.copy(lastSequence = maxOf(it.lastSequence + 1, now * 1_000)) }.lastSequence
                RemoteSnapshot(
                    deviceId = config.deviceId!!,
                    accountBindingId = config.accountBindingId!!,
                    snapshotId = "snap_${randomToken(random, 12)}",
                    sequence = sequence,
                    generatedAt = now,
                    uploadedAt = now,
                    scopes = config.scopes,
                    sources = content.sources,
                    data = content.data,
                    scopesRevision = config.scopesRevision,
                ).also {
                    // 先落盘再上传：上传失败或进程退出后重传同一快照。
                    accountCommit { store.savePending(it) }
                }
            }
            if (!bindingStillCurrent(config)) return@withLock RemoteUploadOutcome.Skipped("configuration_changed")
            // 明确范围更新成功后才送快照；失败重试不重新登录学校。
            when (val scopes = api.putScopes(config.scopes, config.scopesRevision)) {
                is RemoteCall.Failure -> {
                    handleTerminal(scopes)
                    return@withLock RemoteUploadOutcome.Failed(scopes)
                }
                is RemoteCall.Ok -> Unit
            }
            if (!admitBinding(config, generation)) return@withLock RemoteUploadOutcome.Skipped("configuration_changed")
            val outgoing = snapshot.copy(uploadedAt = clock())
            val result = uploadSnapshot(api, outgoing)
            if (!admitBinding(config, generation)) return@withLock RemoteUploadOutcome.Skipped("configuration_changed")
            when (result) {
                is RemoteCall.Ok -> {
                    if (!admitBinding(config, generation) {
                        store.savePending(null)
                        store.saveBaseline(outgoing)
                    }) return@withLock RemoteUploadOutcome.Skipped("configuration_changed")
                    val uploadedAt = clock()
                    updateState { it.copy(lastUploadAt = uploadedAt) }
                    statusState.update { it.copy(lastUploadAt = uploadedAt, lastSequence = snapshot.sequence) }
                }
                is RemoteCall.Failure -> {
                    // 旧快照永远传不上去：丢弃，下一轮生成新的。
                    if (result.kind == RemoteFailureKind.CONFLICT) {
                        accountCommit { store.savePending(null) }
                        accountCommit { store.saveBaseline(null) }
                    }
                    handleTerminal(result)
                    if (result.kind == RemoteFailureKind.UNAUTHORIZED || result.kind == RemoteFailureKind.PROTOCOL_MISMATCH) {
                        return@withLock RemoteUploadOutcome.Failed(result)
                    }
                }
            }
            val feed = executor.manualAssignmentFeed()?.takeIf { RemoteScope.ASSIGNMENTS in config.scopeSet }
            val site = requireNotNull(config.siteUrl)
            var matchesAccount = false
            if (feed != null && !admitBinding(config, generation) {
                matchesAccount = store.siteAccountMatches(site, account)
                if (matchesAccount) store.pinSiteAccount(site, account)
            }) return@withLock RemoteUploadOutcome.Skipped("configuration_changed")
            val manual = if (feed == null) RemoteCall.Ok(Unit) else if (!matchesAccount) {
                RemoteCall.Failure(RemoteFailureKind.FORBIDDEN, RemoteErrorCode.BINDING_MISMATCH, "此 Site 已绑定其他学校账号")
            } else syncRemoteManualAssignments(api, config, store.cache, feed) { block -> admitBinding(config, generation, block) }
            if (manual == null || !admitBinding(config, generation)) return@withLock RemoteUploadOutcome.Skipped("configuration_changed")
            if (manual is RemoteCall.Failure) {
                // Missing manual endpoints/migration must not stop the original snapshot/instant-query protocol.
                if (manual.isManualUpgrade()) recordError(describe(manual)) else handleTerminal(manual)
            }
            if (result is RemoteCall.Failure) return@withLock RemoteUploadOutcome.Failed(result)
            check(result is RemoteCall.Ok)
            if (manual !is RemoteCall.Failure) recordError(null)
            if (manual !is RemoteCall.Failure || manual.kind != RemoteFailureKind.UNAUTHORIZED) syncAttachments(api, config.scopeSet)
            if (manual is RemoteCall.Failure) RemoteUploadOutcome.Failed(manual) else RemoteUploadOutcome.Uploaded(snapshot.sequence, result.value.duplicate)
        }

    /**
     * 有本设备基线就只传差异；基线对不上（Site 被重置、别的版本传过全量）或模板还没有差异接口时退回全量。
     * 基线只属于这台设备，不需要知道其他设备传了什么。
     */
    private suspend fun uploadSnapshot(api: RemoteSiteClient, snapshot: RemoteSnapshot): RemoteCall<RemoteSnapshotAck> {
        val patch = store.loadBaseline()?.let { diffRemoteSnapshot(it, snapshot) } ?: return api.putSnapshot(snapshot)
        val result = api.patchSnapshot(patch)
        val fallBack = result is RemoteCall.Failure &&
            (result.code in setOf("base_mismatch", "not_found", "unsupported") || result.kind == RemoteFailureKind.CLIENT_ERROR)
        return if (fallBack) api.putSnapshot(snapshot) else result
    }

    /** 附件走增量：Site 已有的跳过，作业消失的删除。失败不影响快照，下一轮再补。 */
    private suspend fun syncAttachments(api: RemoteSiteClient, scopes: Set<RemoteScope>) {
        try {
            val plan = executor.attachmentPlan(scopes) ?: return
            val listed = (api.listAttachments() as? RemoteCall.Ok)?.value?.items ?: return
            listed.filter { it.key !in plan.keep }.forEach { api.deleteAttachment(it.key) }
            val complete = listed.filter { it.complete }.map { it.key }.toSet()
            plan.upload.filter { it.key !in complete }.take(MAX_ATTACHMENT_UPLOADS_PER_CYCLE).forEach { uploadAttachment(api, it) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            return
        }
    }

    private suspend fun uploadAttachment(api: RemoteSiteClient, ref: RemoteAttachmentRef, reportCaptcha: Boolean = false): Boolean {
        val file = try {
            executor.readAttachment(ref) ?: return false
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: AgentDetailException) {
            if (reportCaptcha && error.code == AGENT_PHYVLAB_CAPTCHA_REQUIRED) throw error
            return false
        } catch (_: Exception) {
            return false
        }
        val chunks = file.bytes.toList().chunked(REMOTE_ATTACHMENT_CHUNK_BYTES).map { it.toByteArray() }
        val meta = RemoteAttachmentMeta(ref.key, ref.assignmentId, ref.attachmentId, file.fileName, file.contentType, file.bytes.size.toLong(), chunks.size)
        if (api.putAttachment(meta) !is RemoteCall.Ok) return false
        return chunks.withIndex().all { (index, bytes) -> api.putAttachmentChunk(ref.key, index, bytes) is RemoteCall.Ok }
    }

    /** 一次轮询；成功返回 null，失败返回原因。领到的任务在独立协程里执行，不阻塞下一次轮询。 */
    internal suspend fun pollOnce(taskScope: CoroutineScope? = null): RemoteCall.Failure? {
        val api = client() ?: return RemoteCall.Failure(RemoteFailureKind.UNAUTHORIZED, "not_paired")
        return when (val result = api.poll(configFlow.value.pollIntervalSeconds)) {
            is RemoteCall.Ok -> {
                val now = clock()
                // 在线时间本地也只粗粒度记录（约每分钟）。
                updateState { state -> if (state.lastSeenAt == null || now - state.lastSeenAt >= 60) state.copy(lastSeenAt = now) else state }
                statusState.update { it.copy(lastSeenAt = now) }
                result.value.task?.let { task ->
                    val scope = taskScope ?: CoroutineScope(kotlin.coroutines.coroutineContext)
                    scope.launch { handleTask(api, task) }
                }
                null
            }
            is RemoteCall.Failure -> {
                handleTerminal(result)
                result
            }
        }
    }

    /** 执行一条已领取的任务并提交结果；执行期间每分钟续租一次。 */
    internal suspend fun handleTask(api: RemoteSiteClient, task: RemoteTask) {
        val work = executor.currentAccountWork()
        try {
            work.inAccount { handleTaskInAccount(api = api, task = task) }
        } catch (cancelled: CancellationException) {
            if (work == null || work.isActive || !kotlin.coroutines.coroutineContext.isActive) throw cancelled
        }
    }

    private suspend fun handleTaskInAccount(api: RemoteSiteClient, task: RemoteTask) {
        val leaseId = task.leaseId ?: return
        statusState.update { it.copy(activeTasks = it.activeTasks + 1) }
        try {
            val config = configFlow.value
            val bindingMatches = config.deviceId == task.deviceId && config.accountBindingId == task.accountBindingId
            if (!config.runnable || !bindingMatches || executor.currentAccountScope() != config.accountScope) {
                submitWithRetry(api, task.requestId, RemoteTaskResult(leaseId, RemoteTaskStatus.FAILED,
                    error = RemoteError(if (!bindingMatches) RemoteErrorCode.BINDING_MISMATCH else RemoteErrorCode.SCOPE_DENIED, "绑定或查询范围已撤销")))
                return
            }
            val previous = resultMutex.withLock { store.loadResults().firstOrNull { it.requestId == task.requestId } }
            if (previous != null && !remoteTaskAllowed(task.operation, task.arguments, config.scopeSet)) {
                submitWithRetry(api, task.requestId, RemoteTaskResult(leaseId, RemoteTaskStatus.FAILED,
                    error = RemoteError(RemoteErrorCode.SCOPE_DENIED, "历史结果的查询范围已撤销")))
                return
            }
            val outcome = previous ?: taskOutcome(api, task, leaseId)
            val scopeAllowed = remoteTaskAllowed(task.operation, task.arguments, configFlow.value.scopeSet)
            if (!bindingStillCurrent(config) || (!scopeAllowed && outcome.status != RemoteTaskStatus.FAILED)) {
                submitWithRetry(api, task.requestId, RemoteTaskResult(leaseId, RemoteTaskStatus.FAILED,
                    error = RemoteError(RemoteErrorCode.SCOPE_DENIED, "查询期间绑定或数据范围已变化")))
            } else {
                submitWithRetry(api, task.requestId, RemoteTaskResult(leaseId, outcome.status, outcome.result, outcome.error))
            }
        } finally {
            statusState.update { it.copy(activeTasks = (it.activeTasks - 1).coerceAtLeast(0)) }
        }
    }

    private suspend fun taskOutcome(api: RemoteSiteClient, task: RemoteTask, leaseId: String): RemoteStoredResult {
        val key = "${task.accountBindingId}:${task.requestId}"
        val (pending, owner) = resultMutex.withLock {
            store.loadResults().firstOrNull { it.requestId == task.requestId }?.let { return it }
            inFlightTasks[key]?.let { it to false } ?: (CompletableDeferred<RemoteStoredResult>().also { inFlightTasks[key] = it } to true)
        }
        if (!owner) return withLeaseRenewal(api, task.requestId, leaseId) { pending.await() }
        try {
            val outcome = try {
                withTimeoutOrNull(600 * secondMillis) { executeTask(api, task, leaseId) }?.let(::boundedTaskResult)
                    ?: RemoteStoredResult(task.requestId, clock(), RemoteTaskStatus.FAILED, JsonObject(emptyMap()), RemoteError("timeout", "任务执行超时"))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                RemoteStoredResult(task.requestId, clock(), RemoteTaskStatus.FAILED, JsonObject(emptyMap()), RemoteError("execution_failed", "任务执行失败，请稍后重试或在 App 中处理"))
            }
            resultMutex.withLock {
                val cutoff = clock() - 24 * 3600
                accountCommit { store.saveResults((store.loadResults().filter { it.requestId != outcome.requestId && it.storedAt > cutoff } + outcome).takeLast(50)) }
            }
            pending.complete(outcome)
            return outcome
        } catch (failure: Throwable) {
            pending.completeExceptionally(failure)
            throw failure
        } finally {
            withContext(NonCancellable) {
                resultMutex.withLock { if (inFlightTasks[key] === pending) inFlightTasks.remove(key) }
            }
        }
    }

    private fun boundedTaskResult(outcome: RemoteStoredResult): RemoteStoredResult {
        // 按实际 UTF-8 JSON 字节计数，给协议允许的最长租约 ID 留足空间。
        val envelope = RemoteTaskResult("x".repeat(64), outcome.status, outcome.result, outcome.error)
        val bytes = remoteJson.encodeToString(RemoteTaskResult.serializer(), envelope).encodeToByteArray().size
        return if (bytes <= 256 * 1024) outcome else outcome.copy(
            status = RemoteTaskStatus.FAILED,
            result = JsonObject(emptyMap()),
            error = RemoteError("result_too_large", "查询结果超过远程大小限制，请缩小查询范围，或在电脑端导出题面与用例"),
        )
    }

    private suspend fun executeTask(api: RemoteSiteClient, task: RemoteTask, leaseId: String): RemoteStoredResult {
        val config = configFlow.value
        fun failed(code: String, message: String) =
            RemoteStoredResult(task.requestId, clock(), RemoteTaskStatus.FAILED, JsonObject(emptyMap()), RemoteError(code, message))
        if (task.accountBindingId != config.accountBindingId || task.deviceId != config.deviceId) {
            return failed(RemoteErrorCode.BINDING_MISMATCH, "任务不属于当前绑定")
        }
        if (executor.currentAccountScope() != config.accountScope) {
            return failed("account_mismatch", "电脑上登录的学校账号与绑定时不同")
        }
        return when (task.operation) {
            RemoteOperation.REFRESH_ALL -> withLeaseRenewal(api, task.requestId, leaseId) {
                val report = executor.refreshAll(remote = true)
                    ?: return@withLeaseRenewal failed("not_signed_in", "电脑上的 App 尚未登录")
                val upload = runUploadCycle(refreshFirst = false, remote = true, report = report)
                val uploaded = upload as? RemoteUploadOutcome.Uploaded
                val status = when {
                    report.allSucceeded && uploaded != null -> RemoteTaskStatus.SUCCEEDED
                    else -> RemoteTaskStatus.PARTIAL
                }
                RemoteStoredResult(task.requestId, clock(), status, buildJsonObject {
                    put("refresh", report.toRemoteJson())
                    uploaded?.let { put("snapshotSequence", it.sequence) }
                    if (uploaded == null) put("snapshotUploaded", false)
                })
            }
            RemoteOperation.QUERY, RemoteOperation.CITEL_PROBLEM, RemoteOperation.MAIL_MESSAGE, RemoteOperation.ASSIGNMENT_DETAIL -> withLeaseRenewal(api, task.requestId, leaseId) {
                val result = executor.query(task, config.scopeSet)
                    ?: return@withLeaseRenewal failed(RemoteErrorCode.UNSUPPORTED_OPERATION, "当前执行者不支持精确查询")
                val current = configFlow.value
                if (!current.runnable || current.accountBindingId != task.accountBindingId ||
                    executor.currentAccountScope() != current.accountScope || !current.scopeSet.containsAll(config.scopeSet)) {
                    return@withLeaseRenewal failed(RemoteErrorCode.SCOPE_DENIED, "查询期间绑定或数据范围已变化，请重新查询")
                }
                val online = mutableListOf<JsonPrimitive>()
                var attachmentError: RemoteError? = null
                try {
                    for (attachment in result.uploads) {
                        if (uploadAttachment(api, attachment, reportCaptcha = true)) {
                            online += JsonPrimitive(attachment.attachmentId)
                        }
                    }
                } catch (error: AgentDetailException) {
                    attachmentError = RemoteError(error.code, error.message)
                }
                val body = if (result.uploads.isEmpty()) result.result else JsonObject(result.result + ("onlineAttachmentIds" to JsonArray(online)))
                val status = if (attachmentError == null) result.status else RemoteTaskStatus.PARTIAL
                RemoteStoredResult(task.requestId, clock(), status, body, result.error ?: attachmentError)
            }
            else -> failed(RemoteErrorCode.UNSUPPORTED_OPERATION, "电脑端暂不支持该操作：${task.operation.take(32)}")
        }
    }

    private suspend fun <T> withLeaseRenewal(api: RemoteSiteClient, requestId: String, leaseId: String, block: suspend () -> T): T {
        val parent = CoroutineScope(kotlin.coroutines.coroutineContext)
        val renewal = parent.launch {
            while (isActive) {
                delay(60 * secondMillis)
                api.renewLease(requestId, leaseId, 180)
            }
        }
        return try {
            block()
        } finally {
            renewal.cancel()
        }
    }

    /** 传结果失败只重传结果（最多 3 次），不重做学校刷新；旧租约被拒就放弃（任务已被重新领取或过期）。 */
    private suspend fun submitWithRetry(api: RemoteSiteClient, requestId: String, result: RemoteTaskResult) {
        repeat(3) { attempt ->
            when (val response = api.submitResult(requestId, result)) {
                is RemoteCall.Ok -> return
                is RemoteCall.Failure -> {
                    if (response.kind == RemoteFailureKind.CONFLICT || response.kind == RemoteFailureKind.UNAUTHORIZED ||
                        response.kind == RemoteFailureKind.CLIENT_ERROR) {
                        if (response.kind == RemoteFailureKind.UNAUTHORIZED) handleTerminal(response)
                        return
                    }
                    if (attempt < 2) delay(retryDelaySeconds(response, attempt + 1, base = 2, max = 30) * secondMillis)
                }
            }
        }
    }

    private suspend fun currentCoroutineIsActive(): Boolean = kotlin.coroutines.coroutineContext.isActive

    companion object {
        private fun RemoteCall.Failure.isManualUpgrade(): Boolean = code in setOf(
            MANUAL_ASSIGNMENT_UNSUPPORTED, RemoteErrorCode.MANUAL_STORAGE_UNAVAILABLE, RemoteErrorCode.MANUAL_SCHEMA_MISMATCH,
        )

        fun describe(failure: RemoteCall.Failure): String = when {
            failure.isManualUpgrade() -> "手动作业同步需要更新服务端：请更新服务端并执行手动作业数据库迁移。"
            failure.code == "manual_quota_reached" || failure.code == "manual_local_storage" -> failure.message ?: "无法同步手动作业。"
            failure.code == RemoteErrorCode.REVISION_CONFLICT || failure.code == RemoteErrorCode.MANUAL_NOT_FOUND ->
                "手动作业在 Site 上已变更，请重试同步。"
            else -> describeGeneral(failure)
        }

        private fun describeGeneral(failure: RemoteCall.Failure): String = when (failure.kind) {
            RemoteFailureKind.UNAUTHORIZED -> "Site 拒绝了本机（设备已撤销或令牌失效），请重新配对。"
            RemoteFailureKind.FORBIDDEN -> "Site 拒绝访问（${failure.code ?: "forbidden"}）。若是私人 Site 的平台访问限制，请检查平台访问凭据。"
            RemoteFailureKind.PROTOCOL_MISMATCH -> "电脑端与 Site 模板的协议版本不一致，请更新到同一版本。"
            RemoteFailureKind.CONFLICT -> "Site 拒绝了过期的数据（${failure.code ?: "conflict"}），下一轮会重新生成。"
            RemoteFailureKind.RATE_LIMITED -> "Site 要求降低频率，稍后重试。"
            RemoteFailureKind.CLIENT_ERROR -> "Site 拒绝了请求（${failure.code ?: "bad_request"}）。"
            RemoteFailureKind.SERVER_ERROR -> "Site 暂时不可用，稍后重试。"
            RemoteFailureKind.NETWORK -> "无法连接 Site，稍后重试。"
        }
    }
}

private fun RefreshReport.toRemoteJson(): JsonObject = buildJsonObject {
    put("origin", origin.wire)
    put("startedAt", startedAtEpochSeconds)
    put("finishedAt", finishedAtEpochSeconds)
    put("sources", buildJsonArray {
        results.forEach { result ->
            add(buildJsonObject {
                put("source", result.source.wire)
                put("status", result.status.wire)
                result.reason?.let { put("reason", it) }
                put("fetchedAt", result.fetchedAtEpochSeconds)
            })
        }
    })
    put("needsUserAction", results.any { it.status == RefreshStatus.NEEDS_USER_ACTION })
}

private const val TOKEN_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"

internal fun randomToken(random: Random, length: Int): String = buildString(length) {
    repeat(length) { append(TOKEN_ALPHABET[random.nextInt(TOKEN_ALPHABET.length)]) }
}
