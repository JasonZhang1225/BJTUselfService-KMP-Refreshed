package team.bjtuss.bjtuselfservice.shared.agent.remote

import team.bjtuss.bjtuselfservice.shared.runtime.inAccount
import team.bjtuss.bjtuselfservice.shared.runtime.accountCommit
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.random.Random
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import team.bjtuss.bjtuselfservice.shared.runtime.AccountMutationLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.*
import team.bjtuss.bjtuselfservice.shared.AuthenticatedSession
import team.bjtuss.bjtuselfservice.shared.agent.AGENT_ATTACHMENT_ONLINE_LIMIT_BYTES
import team.bjtuss.bjtuselfservice.shared.agent.AGENT_PHYVLAB_CAPTCHA_REQUIRED
import team.bjtuss.bjtuselfservice.shared.agent.AGENT_TIME_ZONE
import team.bjtuss.bjtuselfservice.shared.agent.AgentAssignmentData
import team.bjtuss.bjtuselfservice.shared.agent.AgentAssignmentDetail
import team.bjtuss.bjtuselfservice.shared.agent.AgentDatasetPart
import team.bjtuss.bjtuselfservice.shared.agent.AgentDetailException
import team.bjtuss.bjtuselfservice.shared.agent.AgentSourceState
import team.bjtuss.bjtuselfservice.shared.agent.AgentWeek
import team.bjtuss.bjtuselfservice.shared.agent.agentMailMessageJson
import team.bjtuss.bjtuselfservice.shared.agent.agentPendingAssignmentIds
import team.bjtuss.bjtuselfservice.shared.agent.agentScheduleWindow
import team.bjtuss.bjtuselfservice.shared.agent.buildAgentDataset
import team.bjtuss.bjtuselfservice.shared.agent.loadAgentSnapshot
import team.bjtuss.bjtuselfservice.shared.agent.runAgentQuery
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.data.home.HomeChangeFeedRepository
import team.bjtuss.bjtuselfservice.shared.files.FileContent
import team.bjtuss.bjtuselfservice.shared.sync.RefreshOrigin
import team.bjtuss.bjtuselfservice.shared.sync.RefreshReport
import team.bjtuss.bjtuselfservice.shared.sync.RefreshRequest
import team.bjtuss.bjtuselfservice.shared.sync.cachedSourceSyncTime

/** 宿主平台能力：设备显示名与托盘（开机启动见 AppStartupHost）。 */
interface RemoteHostPlatform {
    val deviceName: String
    val traySupported: Boolean get() = false
    /** macOS 关闭窗口后仍可从 Dock 恢复；无需 Windows 托盘。 */
    val usesDockForBackground: Boolean get() = false
    /** [RemoteDeviceKind]：电脑常驻领取任务；手机只在刷新后上传。 */
    val deviceKind: String get() = RemoteDeviceKind.DESKTOP
}

/**
 * 刷新交给 App 当前会话的公共刷新服务（与界面共享同一轮进度和会话，不另建执行者）；
 * 快照从同一份本机缓存生成。会话未就绪（静默登录中、未登录）时不执行。
 */
class AppSessionRemoteExecutor(
    private val sessionProvider: () -> AuthenticatedSession?,
    private val cache: CacheStore,
    private val now: () -> kotlin.time.Instant = { Clock.System.now() },
) : RemoteRefreshExecutor {
    private fun readySession(): AuthenticatedSession? =
        sessionProvider()?.takeIf { !it.entryLoggingIn && it.refreshCoordinator?.isClosed == false }

    override fun currentAccountWork() = readySession()?.accountWork

    override fun currentAccountScope(): String? = readySession()?.profile?.studentId

    override fun manualAssignmentFeed(): HomeChangeFeedRepository? = readySession()?.homeChangeFeed

    override fun assignmentCompletionStore() = readySession()?.assignmentCompletionStore

    override fun playbackPositionStore() = readySession()?.playbackModel?.positions

    /** 本机忽略的学校作业 key，供数据集/快照与 App 列表使用同一口径。 */
    private fun ignoredOverrideKeys(): Set<String> = readySession()?.assignmentCompletionStore?.state?.value?.completedKeys
        .orEmpty().mapNotNull { it.remoteKey }.toSet()

    override suspend fun refreshAll(remote: Boolean): RefreshReport? {
        val coordinator = readySession()?.refreshCoordinator ?: return null
        return coordinator.refresh(RefreshRequest(origin = if (remote) RefreshOrigin.REMOTE else RefreshOrigin.SCHEDULED))
    }

    override suspend fun query(task: RemoteTask, scopes: Set<RemoteScope>): RemoteQueryOutcome {
        fun failure(code: String, message: String? = null) = RemoteQueryOutcome(
            RemoteTaskStatus.FAILED, JsonObject(emptyMap()),
            RemoteError(code, message ?: "无法完成查询，请检查授权、账号或在 App 中处理"),
        )
        val session = readySession() ?: return failure("not_signed_in")
        val account = session.profile.studentId
        try {
            if (task.operation == RemoteOperation.CITEL_PROBLEM) {
                if (RemoteScope.ASSIGNMENTS !in scopes) return failure("scope_denied")
                if (task.arguments.keys.any { it !in setOf("taskId", "includeFullText") }) return failure("bad_request")
                val id = (task.arguments["taskId"] as? JsonPrimitive)?.content?.toIntOrNull()?.takeIf { it > 0 } ?: return failure("bad_request")
                val fetch = task.arguments["includeFullText"]?.let { (it as? JsonPrimitive)?.booleanOrNull ?: return failure("bad_request") } ?: false
                val problem = session.citelModel?.remoteProblem(id, fetch) ?: return failure("problem_not_cached")
                if (currentAccountScope() != account) return failure("account_mismatch")
                return RemoteQueryOutcome(RemoteTaskStatus.SUCCEEDED, buildJsonObject {
                    put("taskId", id); put("fetchedAt", problem.fetchedAt)
                    put("problem", remoteJson.encodeToJsonElement(problem.problem))
                })
            }
            if (task.operation == RemoteOperation.ASSIGNMENT_DETAIL) {
                if (RemoteScope.ASSIGNMENTS !in scopes) return failure("scope_denied")
                val id = parseRemoteAssignmentId(task.arguments)
                val service = session.assignmentDetails ?: return failure("not_supported")
                val detail = try {
                    service.refresh(id)
                } catch (error: AgentDetailException) {
                    return failure(error.code, error.message.takeIf { error.code == AGENT_PHYVLAB_CAPTCHA_REQUIRED })
                }
                if (currentAccountScope() != account) return failure("account_mismatch")
                return RemoteQueryOutcome(RemoteTaskStatus.SUCCEEDED,
                    remoteJson.encodeToJsonElement(AgentAssignmentDetail.serializer(), detail) as JsonObject,
                    uploads = detail.attachments.map { remoteAttachmentRef(id, it) }
                        .filter { (it.sizeBytes ?: 0L) <= AGENT_ATTACHMENT_ONLINE_LIMIT_BYTES })
            }
            if (task.operation == RemoteOperation.MAIL_MESSAGE) {
                val messageId = parseRemoteMailMessage(task.arguments, scopes)
                val message = session.mailboxModel.fetchMessageForAgent(messageId)
                if (currentAccountScope() != account) return failure("account_mismatch")
                return RemoteQueryOutcome(RemoteTaskStatus.SUCCEEDED, agentMailMessageJson(message))
            }
            val live = parseRemoteLiveQuery(task.arguments, scopes)
            val refreshSources = remoteRefreshSources(live.query.command, scopes)
            val report = if (live.latest) session.refreshCoordinator?.refresh(RefreshRequest(sources = refreshSources, origin = RefreshOrigin.REMOTE)) else null
            if (currentAccountScope() != account) return failure("account_mismatch")
            return withContext(Dispatchers.Default) {
                val instant = now()
                val snapshot = loadAgentSnapshot(cache, account, instant.toLocalDateTime(AGENT_TIME_ZONE).date)
                val states = report?.results?.associate { it.source.wire to RemoteSourceState(it.status.wire, it.fetchedAtEpochSeconds, it.reason) }.orEmpty()
                val sources = remoteSourceStates(scopes, states) { cachedSourceSyncTime(cache, account, it) }
                    .filterKeys { key -> refreshSources.any { it.wire == key } }
                    .mapValues { (_, state) -> AgentSourceState(state.fetchedAt, if (report == null) null else state.status, if (report == null) null else state.reason) }
                val weeks = snapshot.academicWeeks.map { AgentWeek(it.week, it.startDate.toString()) }
                val (from, to) = agentScheduleWindow(live.query, weeks, instant.epochSeconds)
                val dataset = buildAgentDataset(snapshot, remoteDatasetParts(scopes), from, to, instant,
                    gradesAllowed = true, ignoredOverrideKeys = ignoredOverrideKeys())
                val result = runAgentQuery(dataset, sources, live.query, instant.epochSeconds, if (live.latest) "live_latest" else "live_local")
                RemoteQueryOutcome(if (report?.allSucceeded == false) RemoteTaskStatus.PARTIAL else RemoteTaskStatus.SUCCEEDED, result)
            }
        } catch (cancel: CancellationException) { throw cancel
        } catch (error: IllegalArgumentException) { return failure(if (error.message == "scope_denied") "scope_denied" else "bad_request")
        } catch (_: Exception) { return failure("query_failed") }
    }

    private fun assignmentData(account: String): AgentAssignmentData? {
        val instant = now()
        val today = instant.toLocalDateTime(AGENT_TIME_ZONE).date
        return buildAgentDataset(loadAgentSnapshot(cache, account, today), setOf(AgentDatasetPart.ASSIGNMENTS), today, today, instant,
            ignoredOverrideKeys = ignoredOverrideKeys()).assignments
    }

    override suspend fun prepareAssignmentDetails(scopes: Set<RemoteScope>) {
        if (RemoteScope.ASSIGNMENTS !in scopes) return
        val session = readySession() ?: return
        val service = session.assignmentDetails ?: return
        val data = withContext(Dispatchers.Default) { assignmentData(session.profile.studentId) } ?: return
        service.retain(data.items.map { it.id }.toSet())
        service.refreshPending(agentPendingAssignmentIds(data, now().epochSeconds))
    }

    override suspend fun attachmentPlan(scopes: Set<RemoteScope>): RemoteAttachmentPlan? {
        val session = readySession() ?: return null
        // 关闭作业范围后不再保留云端附件。
        if (RemoteScope.ASSIGNMENTS !in scopes) return RemoteAttachmentPlan(emptyList(), emptySet())
        val service = session.assignmentDetails ?: return null
        val data = withContext(Dispatchers.Default) { assignmentData(session.profile.studentId) } ?: return null
        return buildRemoteAttachmentPlan(service.cached(), data.items.map { it.id }.toSet(),
            agentPendingAssignmentIds(data, now().epochSeconds).toSet())
    }

    override suspend fun readAttachment(ref: RemoteAttachmentRef): FileContent? {
        val service = readySession()?.assignmentDetails ?: return null
        val file = service.attachment(ref.assignmentId, ref.attachmentId)
        val size = file.bytes.size.toLong()
        if (ref.sizeBytes == null) service.rememberAttachmentSize(ref.assignmentId, ref.attachmentId, size)
        return file.takeIf { size <= AGENT_ATTACHMENT_ONLINE_LIMIT_BYTES }
    }

    override suspend fun snapshotContent(scopes: Set<RemoteScope>, lastStates: Map<String, RemoteSourceState>): RemoteSnapshotContent? {
        val account = currentAccountScope() ?: return null
        return withContext(Dispatchers.Default) {
            runCatching {
                val instant = now()
                val snapshot = loadAgentSnapshot(cache, account, instant.toLocalDateTime(AGENT_TIME_ZONE).date)
                buildRemoteSnapshotContent(snapshot, scopes, lastStates, { cachedSourceSyncTime(cache, account, it) }, instant,
                    ignoredOverrideKeys = ignoredOverrideKeys())
            }.getOrNull()
        }
    }
}

/**
 * 电脑端远程功能的入口：配对、解除绑定、开关、范围、周期与开机启动；持有唯一的 [RemoteAgentRunner]。
 * 功能关闭时不轮询、不上传、不保活；关闭主窗口是否继续由宿主根据 [keepRunningInBackground] 决定。
 */
class RemoteAgentController(
    private val store: RemoteAgentStore,
    private val secrets: RemoteSecretStore,
    private val executor: RemoteRefreshExecutor,
    private val scope: CoroutineScope,
    val host: RemoteHostPlatform? = null,
    private val clock: () -> Long = { Clock.System.now().epochSeconds },
    private val clientFactory: (String) -> RemoteSiteClient = { url ->
        KtorRemoteSiteClient(url, deviceToken = { secrets.loadDeviceToken() }, platformAccess = { secrets.loadPlatformAccess() })
    },
    private val random: Random = Random.Default,
    secondMillis: Long = 1_000,
) {
    internal var cleanupCoordinator = team.bjtuss.bjtuselfservice.shared.cleanup.AccountCleanupCoordinator()
    val cleanupReport get() = cleanupCoordinator.lastReport

    private val configState = MutableStateFlow(store.loadConfig())
    val config: StateFlow<RemoteAgentConfig> = configState.asStateFlow()

    internal val passwordSync = PasswordSync(
        config = { configState.value },
        currentAccount = { executor.currentAccountScope() },
        load = { secrets.loadVaultState() },
        save = { secrets.saveVaultState(it) },
        api = { method, binding, body ->
            (client() as? KtorRemoteSiteClient)?.vaultCall(method, binding, body)
                ?: RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR)
        },
        clock = clock,
    )

    private var cachedClient: Pair<String, RemoteSiteClient>? = null

    private fun client(): RemoteSiteClient? {
        val url = configState.value.siteUrl ?: return null
        cachedClient?.takeIf { it.first == url }?.let { return it.second }
        return runCatching { clientFactory(url) }.getOrNull()?.also { cachedClient = url to it }
    }

    val runner = RemoteAgentRunner(configState, ::client, executor, store, clock, random, secondMillis)
    val status get() = runner.status

    /** 开启了远程同步与后台同步：关闭主窗口时应留在后台继续运行（明确退出才停止）。 */
    val keepRunningInBackground: Boolean get() = configState.value.let { it.runnable && it.backgroundSync } && !mobile

    /** 手机/平板：不常驻、不轮询任务，只在 App 每次刷新完成后上传一次快照。 */
    val mobile: Boolean get() = host?.deviceKind == RemoteDeviceKind.MOBILE

    /** 电脑端启动定时上传与任务轮询；手机端什么也不做（改由 [uploadAfterRefresh] 驱动）。 */
    fun start() {
        if (!mobile) runner.start(scope)
    }

    /**
     * 电脑端关闭后台同步时，跟随当前会话的刷新：每次 App 内刷新完成（来源 APP）就上传一次，与手机端一致。
     * 后台同步开着时定时器已负责上报，这里不重复上传。
     */
    private val lightLock = AccountMutationLock()
    private val lightExecution = Mutex()
    private val lightJobs = mutableSetOf<Job>()
    private var pendingLightJob: Job? = null
    private var lightPaused = false
    private var closed = false
    private var lastLightRequestAt: Long? = null
    private var lastPlaybackRequestAt: Long? = null

    /**
     * 轻量同步请求：默认防抖 2.5 秒，只同步手动作业 + 学校作业忽略 + 回放续播，不碰学校快照。
     * [minIntervalMillis] 用于进入页面/回前台时的拉取冷却，避免频繁切换页面打满 Site。
     */
    fun requestLightSync(delayMillis: Long = 2_500, minIntervalMillis: Long = 0) {
        val job = lightLock.withLock {
            val now = clock() * 1000
            if (lastLightRequestAt?.let { minIntervalMillis > 0 && now - it < minIntervalMillis } == true) return@withLock null
            if (lightPaused || closed) return@withLock null
            lastLightRequestAt = now
            queueLightSync(delayMillis, keepPending = minIntervalMillis > 0)
        }
        job?.start()
    }

    /** 回放位置：播放中每分钟节流，暂停或退出抢占延迟并立即排队。 */
    fun requestPlaybackSync(force: Boolean = false) {
        val job = lightLock.withLock {
            if (lightPaused || closed || RemoteScope.PLAYBACK !in configState.value.scopeSet) return@withLock null
            val now = clock() * 1000
            if (!force && lastPlaybackRequestAt?.let { now - it < 60_000 } == true) return@withLock null
            lastPlaybackRequestAt = now
            queueLightSync(if (force) 0 else 2_500)
        }
        job?.start()
    }

    private var immediatePending = false

    private fun queueLightSync(delayMillis: Long, keepPending: Boolean = false): Job? {
        if (pendingLightJob != null && (keepPending || immediatePending && delayMillis > 0)) return null
        pendingLightJob?.cancel()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            delay(delayMillis)
            val self = currentCoroutineContext()[Job]
            lightExecution.withLock {
                val admitted = lightLock.withLock {
                    if (pendingLightJob !== self || lightPaused || closed) false
                    else {
                        pendingLightJob = null
                        immediatePending = false
                        true
                    }
                }
                if (admitted) runner.runLightSync()
            }
        }
        pendingLightJob = job
        immediatePending = delayMillis == 0L
        lightJobs.add(job)
        job.invokeOnCompletion {
            lightLock.withLock {
                if (pendingLightJob === job) pendingLightJob = null
                lightJobs.remove(job)
            }
        }
        return job
    }

    private fun cancelLightSync(permanently: Boolean): List<Job> {
        val jobs = lightLock.withLock {
            lightPaused = true
            if (permanently) closed = true
            pendingLightJob = null
            lastLightRequestAt = null
            lastPlaybackRequestAt = null
            lightJobs.toList()
        }
        jobs.forEach { it.cancel() }
        return jobs
    }

    /** 本机忽略/手动作业的变更会触发轻量同步；回放位置事件走独立节流。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun followLocalState(sessions: Flow<AuthenticatedSession?>) {
        scope.launch {
            sessions.flatMapLatest { session ->
                session?.refreshCoordinator?.completed?.map { report ->
                    if (report.origin == RefreshOrigin.APP &&
                        (!mobile || session.settingsModel.state.value.preferences.isAgentPluginEnabled)
                    ) session.passwordAccounts else null
                } ?: emptyFlow()
            }.collect { accounts ->
                if (accounts != null) try {
                    passwordSync.afterRefresh(accounts)
                } catch (cancel: CancellationException) {
                    if (!currentCoroutineContext().isActive) throw cancel
                }
            }
        }
        scope.launch {
            sessions.flatMapLatest { session ->
                if (session == null) emptyFlow()
                else merge(
                    session.assignmentCompletionStore?.state?.drop(1)?.map { "assignments" } ?: emptyFlow(),
                    session.manualAssignmentModel?.state?.drop(1)?.map { "assignments" } ?: emptyFlow(),
                    session.playbackModel?.positions?.changes?.map { "playback" } ?: emptyFlow(),
                )
            }.collect { reason ->
                if (reason == "playback") requestPlaybackSync(false) else requestLightSync()
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun followAppRefreshes(sessions: Flow<AuthenticatedSession?>) {
        if (mobile) return
        scope.launch {
            sessions.flatMapLatest { session ->
                session?.refreshCoordinator?.completed?.map { session.accountWork to it } ?: emptyFlow()
            }.collect { (owner, report) ->
                if (report.origin == RefreshOrigin.APP && !configState.value.backgroundSync) {
                    runCatching { uploadOwnedReport(owner, report) }
                }
            }
        }
    }

    /** App 完成一次刷新后调用：用这次刷新的逐源结果生成并上传快照（未开启或未配对时直接跳过）。 */
    internal suspend fun uploadOwnedReport(owner: team.bjtuss.bjtuselfservice.shared.runtime.AccountWork?, report: RefreshReport) {
        try {
            owner.inAccount { uploadAfterRefresh(report) }
        } catch (cancelled: CancellationException) {
            if (owner == null || owner.isActive || !currentCoroutineContext().isActive) throw cancelled
        }
    }

    suspend fun uploadAfterRefresh(report: RefreshReport): RemoteUploadOutcome =
        runner.runUploadCycle(refreshFirst = false, remote = false, report = report)

    fun close() {
        cancelLightSync(permanently = true)
        runner.stop()
    }

    private fun update(transform: (RemoteAgentConfig) -> RemoteAgentConfig): RemoteAgentConfig = runner.changeConfiguration {
        val next = transform(configState.value).normalized()
        store.saveConfig(next)
        configState.value = next
        next
    }

    /** 完整配对信息包含地址、一次性码与 Site 授权；敏感材料只存系统安全存储。 */
    suspend fun pair(pairingInfo: String, scopes: Set<RemoteScope>, consent: Boolean): String? = executor.currentAccountWork().inAccount { pairInAccount(pairingInfo = pairingInfo, scopes = scopes, consent = consent) }

    private suspend fun pairInAccount(pairingInfo: String, scopes: Set<RemoteScope>, consent: Boolean): String? {
        val info = runCatching { parseRemotePairingInfo(pairingInfo.trim(), clock()) }.getOrNull()
            ?: return "配对信息无效或已过期，请登录 Site 重新生成并复制完整长码（bjtuss-pair-v1:…），无需填写地址。"
        val url = info.siteUrl
        val code = info.pairingCode
        if (!consent) return "请先确认同意：所选数据会上传到你自己的 Site，可被 Site 与 ChatGPT 读取。"
        if (scopes.isEmpty()) return "至少选择一类允许上云的数据。"
        val account = executor.currentAccountScope() ?: return "请先在 App 里登录学校账号，再配对。"
        val bindingId = "bind_${randomToken(random, 20)}"
        return try {
            val wireScopes = RemoteScope.entries.filter { it in scopes }.map { it.wire }
            val api = clientFactory(url)
            val response = api.pair(RemotePairRequest(
                pairingCode = code,
                deviceName = host?.deviceName?.take(64)?.ifBlank { null } ?: "Windows 电脑",
                accountBindingId = bindingId,
                schoolAccountHash = remoteSchoolAccountHash(url, account),
                scopes = wireScopes,
                deviceKind = host?.deviceKind ?: RemoteDeviceKind.DESKTOP,
            ), access = info.platformAccess)
            currentCoroutineContext().ensureActive()
            when (response) {
                is RemoteCall.Ok -> {
                    passwordSync.clearSecrets {
                        if (secrets.loadVaultState() != null) secrets.saveVaultState(null)
                        secrets.savePlatformAccess(info.platformAccess)
                        secrets.savePlatformAccessSiteUrl(url)
                        secrets.saveDeviceToken(response.value.deviceToken)
                        accountCommit {
                            store.resetBinding()
                            cachedClient = null
                            update {
                                it.copy(enabled = true, siteUrl = url, deviceId = response.value.deviceId, accountBindingId = bindingId,
                                    accountScope = account, scopes = wireScopes, consentAtEpochSeconds = clock(), scopesRevision = response.value.scopesRevision)
                            }
                            runner.clearStopped()
                            lightLock.withLock { lightPaused = false }
                        }
                    }
                    null
                }
                is RemoteCall.Failure -> when (response.code) {
                    "school_account_mismatch" -> "此 Site 已绑定另一学校账号，请切换到原账号或使用另一个 Site。"
                    "pairing_invalid" -> "配对信息无效、已过期或已使用，请在 Site 重新生成。"
                    "pairing_locked" -> "配对失败次数过多，请 10 分钟后在 Site 重新生成完整配对信息。"
                    "platform_auth_required" -> "本站连接授权无效，请登录 Site 重新生成并复制完整配对信息。"
                    else -> if (response.kind == RemoteFailureKind.UNAUTHORIZED)
                        "Site 未通过配对身份验证，请重新生成完整配对信息后重试。"
                    else RemoteAgentRunner.describe(response)
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            "无法保存到系统安全存储，配对未完成。"
        }
    }

    /** 解除绑定：只清本机令牌与绑定；云端数据请在 Site 上撤销设备/清除（电脑离线时云端无法即时得知）。 */
    suspend fun unpair(): Boolean = executor.currentAccountWork().inAccount { unpairInAccount() }

    private suspend fun unpairInAccount(): Boolean {
        val report = cleanupCoordinator.execute(
            team.bjtuss.bjtuselfservice.shared.cleanup.CleanupRequest(team.bjtuss.bjtuselfservice.shared.cleanup.CleanupOperation.REMOTE_UNPAIR, configState.value.accountScope ?: "remote-agent"),
            mapOf(
                team.bjtuss.bjtuselfservice.shared.cleanup.CleanupStep.STOP_WORK to { stopCleanupWork(); true },
                team.bjtuss.bjtuselfservice.shared.cleanup.CleanupStep.REMOTE_TOKENS to { clearCleanupSecrets(); true },
                team.bjtuss.bjtuselfservice.shared.cleanup.CleanupStep.REMOTE_RECORDS to { clearCleanupRecords(); true },
            ),
            team.bjtuss.bjtuselfservice.shared.cleanup.CleanupContext(
                team.bjtuss.bjtuselfservice.shared.cleanup.CleanupInventory(ownsRemote = true, remoteBindingId = configState.value.accountBindingId)),
        )
        return report.succeeded
    }

    fun ownsCleanup(accountScope: String, all: Boolean): Boolean = all || configState.value.accountScope.let { it == null || it == accountScope }
    suspend fun stopCleanupWork() {
        val pending = cancelLightSync(permanently = false)
        runner.stopAndJoin()
        pending.forEach { it.join() }
    }
    suspend fun clearCleanupSecrets() = passwordSync.clearSecrets { secrets.clear() }

    internal fun clearCleanupRecords(cache: CacheStore? = null, all: Boolean = false) {
        val target = cache?.let(::RemoteAgentStore) ?: store
        val next = if (all) RemoteAgentConfig() else configState.value.withoutAccountData()
        runner.changeConfiguration {
            target.resetBinding()
            target.saveConfig(next)
            configState.value = next
        }
        cachedClient = null
        runner.resetAfterCleanup()
        lightLock.withLock { lightPaused = false }
        // Remain idle while unpaired, but keep the application's scheduler available for a later pairing.
        start()
    }

    fun setEnabled(enabled: Boolean) {
        update { it.copy(enabled = enabled && it.consentAtEpochSeconds != null) }
        if (enabled) runner.clearStopped()
    }

    fun setBackgroundSync(enabled: Boolean) {
        update { it.copy(backgroundSync = enabled) }
    }

    fun setMinimizeToTray(enabled: Boolean) {
        update { it.copy(minimizeToTray = enabled) }
    }

    /** 改上云范围：本地立即生效，并尽快告诉 Site（离线时等下一次快照替换）。 */
    suspend fun setScopes(scopes: Set<RemoteScope>): String? = executor.currentAccountWork().inAccount { setScopesInAccount(scopes = scopes) }

    private suspend fun setScopesInAccount(scopes: Set<RemoteScope>): String? {
        if (scopes.isEmpty()) return "至少保留一类数据；不想上传请关闭远程同步。"
        val next = accountCommit {
            update { it.copy(scopes = RemoteScope.entries.filter { s -> s in scopes }.map { s -> s.wire }, scopesRevision = it.scopesRevision + 1) }
                .also { store.savePending(null) }
        }
        val api = client() ?: return null
        return when (val result = api.putScopes(next.scopes, next.scopesRevision)) {
            is RemoteCall.Ok -> null
            is RemoteCall.Failure -> "本机已更新范围，但暂时无法通知 Site：${RemoteAgentRunner.describe(result)}"
        }
    }

    /** 返回实际生效的间隔（越界值被夹到允许范围）。 */
    fun setIntervals(uploadSeconds: Int, pollSeconds: Int): RemoteAgentConfig =
        update { it.copy(uploadIntervalSeconds = uploadSeconds, pollIntervalSeconds = pollSeconds) }

    /** 立即刷新并上报一次（用户手动触发）。 */
    suspend fun uploadNow(): String = when (val outcome = runner.runUploadCycle(refreshFirst = true, remote = false)) {
        is RemoteUploadOutcome.Uploaded -> "已上传最新快照。"
        is RemoteUploadOutcome.Failed -> RemoteAgentRunner.describe(outcome.failure)
        is RemoteUploadOutcome.Skipped -> when (outcome.reason) {
            "not_signed_in" -> "App 尚未登录，暂不能上传。"
            "account_mismatch" -> "当前登录账号与绑定时不同，请重新配对。"
            "disabled" -> "远程同步未开启。"
            else -> "暂时无法生成快照。"
        }
    }
}
