package team.bjtuss.bjtuselfservice.shared.runtime

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.files.Path
import team.bjtuss.bjtuselfservice.shared.AuthenticatedSession
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.agent.remote.AppSessionRemoteExecutor
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteAgentConfig
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteAgentController
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteAgentStore
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteCall
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteFailureKind
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteManualAssignmentList
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteManualBinding
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemotePairRequest
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemotePairResponse
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemotePollResponse
import team.bjtuss.bjtuselfservice.shared.agent.remote.REMOTE_MANUAL_ASSIGNMENT_SCHEMA_VERSION
import team.bjtuss.bjtuselfservice.shared.agent.remote.REMOTE_PROTOCOL_VERSION
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteScope
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteSecretStore
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteSiteClient
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteSnapshot
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteSnapshotAck
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteTaskResult
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteTaskResultAck
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteUserState
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.auth.EntryMode
import team.bjtuss.bjtuselfservice.shared.auth.SchoolLoginProtocol
import team.bjtuss.bjtuselfservice.shared.auth.StudentProfile
import team.bjtuss.bjtuselfservice.shared.auth.UnavailableCaptchaRecognizer
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.calendar.UnavailableSystemCalendarGateway
import team.bjtuss.bjtuselfservice.shared.cleanup.CleanupPlatform
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackRecoveryAccess
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackTaskManager
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackTaskStore
import team.bjtuss.bjtuselfservice.shared.feature.courseware.StoredPlaybackTask
import team.bjtuss.bjtuselfservice.shared.data.courseware.HlsRecordingDownloader
import team.bjtuss.bjtuselfservice.shared.files.FileGatewayFailure
import team.bjtuss.bjtuselfservice.shared.files.StreamingDestinationResult
import team.bjtuss.bjtuselfservice.shared.files.UnavailableDirectoryGateway
import team.bjtuss.bjtuselfservice.shared.files.UnavailableFileGateway
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PUBLIC_DATA_FIXTURE_V1_ETAG
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PUBLIC_DATA_FIXTURE_V1_JSON
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataSourceFetchResult
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataSourceFetcher
import team.bjtuss.bjtuselfservice.shared.media.PlaybackPlatformHooks
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpResponse
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.security.AccountPreferences
import team.bjtuss.bjtuselfservice.shared.security.AccountSecurityCoordinator
import team.bjtuss.bjtuselfservice.shared.security.AccountSecurityStore
import team.bjtuss.bjtuselfservice.shared.security.CredentialVault
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

private const val ACCOUNT = "fixture-a"
private const val FLOWER_QUOTE_URL = "https://flower.example/v1/flower-quotes.json"
private const val FLOWER_QUOTE_INTERVAL_MILLIS = 15 * 60 * 1000L
private const val INITIAL_FLOWER_NOW_MILLIS = 1_797_393_600_000L

private const val FLOWER_QUOTE_PAYLOAD =
    """{"version":2,"date":"2026-12-16","updatedAt":1000,"revision":"fixture-revision","source":"ai_generated","activeBuckets":["FREE_WEEKEND"],"buckets":{"FREE_WEEKEND":["测试台词"]}}"""

private val INDEPENDENT_PREFERENCES = AppPreferences(
    physicsLabEnabled = true,
    citelEnabled = true,
    flowerQuotesEnabled = true,
    flowerAiEnabled = false,
)

private val QUIET_PREFERENCES = AppPreferences(
    physicsLabEnabled = false,
    citelEnabled = false,
    autoSyncPhyVlab = false,
    showPhyVlabInBottomNav = false,
    flowerQuotesEnabled = true,
    flowerAiEnabled = false,
)

class OfflineIndependentSyncTest {
    @Test
    fun offlineAndLoginRequiredRefreshIndependentSourcesWithoutTouchingMis() {
        for (mode in listOf(EntryMode.OFFLINE, EntryMode.LOGIN_REQUIRED)) {
            withFixture(preferences = INDEPENDENT_PREFERENCES, independentCredentials = true) {
                bindReady(mode)
                val session = presentation
                withTimeout(5_000) {
                    while (!session.citelModel!!.state.value.failed ||
                        !session.physicsLabModel!!.state.value.failed ||
                        !session.physicsDemoModel!!.state.value.failed ||
                        session.phyVlabModel.state.value.failure == null
                    ) {
                        delay(10)
                    }
                }
                assertTrue(
                    requestedUrls.any { it.startsWith("https://citel.bjtu.edu.cn/mlsv3/") },
                    "$mode 应触发 CITEL 刷新: $requestedUrls",
                )
                assertTrue(
                    requestedUrls.any { it.startsWith("http://wlsy.bjtu.edu.cn/") || it.startsWith("http://59.64.5.228/") },
                    "$mode 应触发物理实验刷新: $requestedUrls",
                )
                assertTrue(
                    requestedUrls.any { it.startsWith("https://physpace.bjtu.edu.cn:8089/phydemo/") },
                    "$mode 应触发演示实验刷新: $requestedUrls",
                )
                assertTrue(
                    requestedUrls.any { it.startsWith("https://phyvlab.bjtu.edu.cn/") },
                    "$mode 应触发物理在线刷新: $requestedUrls",
                )
                val unexpected = requestedUrls.filter { !isIndependentSchoolUrl(it) && !isPublicUpdateUrl(it) }
                assertTrue(
                    unexpected.isEmpty(),
                    "$mode 不应触发 MIS/主账号来源刷新: $unexpected",
                )
            }
        }
    }

    @Test
    fun offlineAndLoginRequiredRefreshFlowerQuotesOnStartupForegroundAndIdle() {
        for (mode in listOf(EntryMode.OFFLINE, EntryMode.LOGIN_REQUIRED)) {
            var now = INITIAL_FLOWER_NOW_MILLIS
            withFixture(preferences = QUIET_PREFERENCES, flowerNow = { now }) {
                val quotes = bindReady(mode).graph.flowerQuoteRepository
                val session = presentation
                // 先等本轮写入缓存并结束，否则下一次触发会复用尚未退出的任务。
                suspend fun awaitRefresh() = withTimeout(5_000) {
                    quotes.state.first { it.remoteFetchedAt == now }
                    quotes.awaitCurrentRefresh()
                }
                awaitRefresh()
                assertEquals(1, flowerRequests.get(), "$mode 启动后应刷新小花词库")

                now += FLOWER_QUOTE_INTERVAL_MILLIS + 1
                forceForegroundRefreshDue(session)
                session.notifyAppBecameActive()
                awaitRefresh()
                assertEquals(2, flowerRequests.get(), "$mode 回到前台应补拉小花词库")

                now += FLOWER_QUOTE_INTERVAL_MILLIS + 1
                forceIdleClickRefreshDue(session)
                session.notifyFunctionClicked()
                awaitRefresh()
                assertEquals(3, flowerRequests.get(), "$mode 空闲点击应补拉小花词库")
            }
        }
    }

    @Test
    fun offlineAndLoginRequiredRefreshPublicDataSourceWithoutMis() {
        for (mode in listOf(EntryMode.OFFLINE, EntryMode.LOGIN_REQUIRED)) {
            val calls = AtomicInteger()
            val fetcher = object : PublicDataSourceFetcher {
                override suspend fun fetch(etag: String?): PublicDataSourceFetchResult {
                    calls.incrementAndGet()
                    return PublicDataSourceFetchResult.Updated(PUBLIC_DATA_FIXTURE_V1_JSON, PUBLIC_DATA_FIXTURE_V1_ETAG)
                }
            }
            withFixture(preferences = QUIET_PREFERENCES, publicDataSourceFetcher = fetcher) {
                val session = bindReady(mode)
                val repository = session.presentation.publicDataSource!!
                withTimeout(5_000) {
                    repository.state.first { it.payload != null && !it.isRefreshing }
                }
                assertEquals(1, calls.get(), "$mode 启动后应刷新公开数据源")
                val state = repository.state.value
                assertNull(state.failureReason)
                assertTrue(state.lastSuccessAtEpochSeconds != null)
                assertTrue(state.announcements.any { it.title.contains("示例") }, "应能看到脱敏公告内容")
                assertTrue(state.holidays.isNotEmpty(), "应能看到节假日内容")
                assertTrue(state.payload?.originType?.label?.contains("非官方") == true)
                val unexpected = requestedUrls.filter { !isPublicUpdateUrl(it) }
                assertTrue(
                    unexpected.isEmpty(),
                    "$mode 公开数据源刷新不应触发 MIS 刷新: $unexpected",
                )
            }
        }
    }

    @Test
    fun offlineAndLoginRequiredTriggerSitesLightSyncOnStartupWithoutMisRefresh() {
        for (mode in listOf(EntryMode.OFFLINE, EntryMode.LOGIN_REQUIRED)) {
            val site = CountingSiteClient()
            withFixture(
                preferences = QUIET_PREFERENCES,
                lightSyncClient = site,
                lightSyncClock = { 1_800_000_000L },
            ) {
                bindReady(mode)
                withTimeout(5_000) {
                    while (site.manualGets.get() == 0 || site.userStateGets.get() == 0) delay(10)
                }
                assertEquals(0, site.snapshots.get(), "$mode 轻量同步不应生成/上传学校快照")
                val unexpected = requestedUrls.filter { !isPublicUpdateUrl(it) }
                assertTrue(
                    unexpected.isEmpty(),
                    "$mode 轻量同步与启动任务不应触发 MIS 刷新: $unexpected",
                )
            }
        }
    }

    @Test
    fun offlineAndLoginRequiredTriggerSitesLightSyncOnForegroundAndReconnect() {
        for (mode in listOf(EntryMode.OFFLINE, EntryMode.LOGIN_REQUIRED)) {
            val site = CountingSiteClient()
            var clock = 1_800_000_000L
            withFixture(
                preferences = QUIET_PREFERENCES,
                lightSyncClient = site,
                lightSyncClock = { clock },
            ) {
                bindReady(mode)
                val session = presentation
                withTimeout(5_000) {
                    while (site.manualGets.get() < 1 || site.userStateGets.get() < 1) delay(10)
                }

                clock += 31
                forceForegroundRefreshDue(session)
                session.notifyAppBecameActive()
                withTimeout(5_000) {
                    while (site.manualGets.get() < 2 || site.userStateGets.get() < 2) delay(10)
                }

                clock += 31
                session.entryMode = EntryMode.ONLINE
                withTimeout(5_000) {
                    while (site.manualGets.get() < 3 || site.userStateGets.get() < 3) delay(10)
                }
                assertEquals(0, site.snapshots.get(), "$mode 轻量同步不应生成/上传学校快照")
            }
        }
    }

    private fun isPublicUpdateUrl(url: String): Boolean =
        url.startsWith("https://api.github.com/repos/${AppUpdateChecker.REPO}/releases") ||
            url.startsWith("https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases")

    private fun isIndependentSchoolUrl(url: String): Boolean =
        url.startsWith("https://citel.bjtu.edu.cn/mlsv3/") ||
            url.startsWith("http://wlsy.bjtu.edu.cn/") ||
            url.startsWith("http://59.64.5.228/") ||
            url.startsWith("https://physpace.bjtu.edu.cn:8089/phydemo/") ||
            url.startsWith("https://phyvlab.bjtu.edu.cn/")

    private fun forceForegroundRefreshDue(session: AuthenticatedSession) {
        val policyField = AuthenticatedSession::class.java.getDeclaredField("foregroundRefreshPolicy")
        policyField.isAccessible = true
        val policy = policyField.get(session)!!
        val backgroundAt = policy.javaClass.getDeclaredField("backgroundAt")
        backgroundAt.isAccessible = true
        backgroundAt.set(policy, System.currentTimeMillis() - 16 * 60 * 1000L)
    }

    private fun forceIdleClickRefreshDue(session: AuthenticatedSession) {
        val policyField = AuthenticatedSession::class.java.getDeclaredField("idleClickRefreshPolicy")
        policyField.isAccessible = true
        val policy = policyField.get(session)!!
        val lastClickAt = policy.javaClass.getDeclaredField("lastClickAt")
        lastClickAt.isAccessible = true
        lastClickAt.setLong(policy, System.currentTimeMillis() - 16 * 60 * 1000L)
    }

    private fun withFixture(
        preferences: AppPreferences = INDEPENDENT_PREFERENCES,
        independentCredentials: Boolean = false,
        flowerNow: () -> Long = { INITIAL_FLOWER_NOW_MILLIS },
        lightSyncClient: CountingSiteClient? = null,
        lightSyncClock: () -> Long = { 1_800_000_000L },
        publicDataSourceFetcher: PublicDataSourceFetcher? = null,
        block: suspend Fixture.() -> Unit,
    ) {
        val fixture = Fixture(preferences, independentCredentials, flowerNow, lightSyncClient, lightSyncClock, publicDataSourceFetcher)
        try {
            runBlocking { fixture.block() }
        } finally {
            runBlocking { fixture.close() }
        }
    }

    private class MemoryCredentialVault(private val credentials: Credentials?) : CredentialVault {
        override suspend fun save(credentials: Credentials) = Unit
        override suspend fun load(): Credentials? = credentials
        override suspend fun clear() = Unit
    }

    private class CountingSiteClient : RemoteSiteClient {
        val manualGets = AtomicInteger()
        val userStateGets = AtomicInteger()
        val snapshots = AtomicInteger()

        override suspend fun pair(request: RemotePairRequest): RemoteCall<RemotePairResponse> =
            RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "unused")

        override suspend fun putSnapshot(snapshot: RemoteSnapshot): RemoteCall<RemoteSnapshotAck> {
            snapshots.incrementAndGet()
            return RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "unexpected_snapshot")
        }

        override suspend fun getManualAssignments(binding: RemoteManualBinding?): RemoteCall<RemoteManualAssignmentList> {
            manualGets.incrementAndGet()
            return RemoteCall.Ok(RemoteManualAssignmentList(REMOTE_PROTOCOL_VERSION, REMOTE_MANUAL_ASSIGNMENT_SCHEMA_VERSION, emptyList()))
        }

        override suspend fun getUserState(binding: RemoteManualBinding?): RemoteCall<RemoteUserState> {
            userStateGets.incrementAndGet()
            return RemoteCall.Ok(RemoteUserState())
        }

        override suspend fun putScopes(scopes: List<String>): RemoteCall<Unit> = RemoteCall.Ok(Unit)
        override suspend fun poll(pollIntervalSeconds: Int?): RemoteCall<RemotePollResponse> =
            RemoteCall.Ok(RemotePollResponse(1, 0, 0, null))
        override suspend fun renewLease(requestId: String, leaseId: String, leaseSeconds: Int): RemoteCall<Unit> =
            RemoteCall.Ok(Unit)
        override suspend fun submitResult(requestId: String, result: RemoteTaskResult): RemoteCall<RemoteTaskResultAck> =
            RemoteCall.Ok(RemoteTaskResultAck(requestId, accepted = true, duplicate = false))
    }

    private class Fixture(
        val preferences: AppPreferences,
        independentCredentials: Boolean,
        val flowerNow: () -> Long,
        private val lightSyncClient: CountingSiteClient?,
        private val lightSyncClock: () -> Long,
        private val publicDataSourceFetcher: PublicDataSourceFetcher?,
    ) {
        val requestedUrls = CopyOnWriteArrayList<String>()
        private val workRoot = Files.createTempDirectory("offline-independent-sync-")
        private val taskScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        private val playbackRecovery = object : PlaybackRecoveryAccess {
            private val managers = mutableMapOf<String, PlaybackTaskManager>()
            override fun storeFor(accountScope: String): PlaybackTaskStore = object : PlaybackTaskStore {
                override val workRoot = Path(this@Fixture.workRoot.resolve(accountScope).toString())
                override suspend fun load(): List<StoredPlaybackTask> = emptyList()
                override suspend fun save(tasks: List<StoredPlaybackTask>) = Unit
            }
            override fun retainedManager(accountScope: String): PlaybackTaskManager = managers.getOrPut(accountScope) {
                PlaybackTaskManager(
                    taskScope,
                    HlsRecordingDownloader(transport),
                    { PlaybackPlatformHooks.effectiveCompositor },
                    { null },
                    storeFor(accountScope),
                )
            }
            override suspend fun restoreDestination(token: String, displayName: String): StreamingDestinationResult =
                StreamingDestinationResult.Failed(FileGatewayFailure.UNAVAILABLE)
        }
        private val cleanupPlatform = object : CleanupPlatform {
            override suspend fun clearPresentation(allLocalData: Boolean): Boolean = true
            override suspend fun clearManagedTemporaryFiles(): Boolean = true
            override suspend fun clearDeviceSettings(removeAgent: Boolean): Boolean = true
        }
        private val transport = object : SchoolHttpTransport {
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse = respondTo(request)
            override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse = respondTo(request)
            override suspend fun executePublic(request: SchoolHttpRequest): SchoolHttpResponse = respondTo(request)
            override fun clearSession() = Unit
            private fun respondTo(request: SchoolHttpRequest): SchoolHttpResponse {
                requestedUrls += request.url
                return SchoolHttpResponse(statusCode = 503, finalUrl = request.url)
            }
        }
        val runtime = AppRuntime(Dispatchers.Unconfined, cleanupPlatform) { transport }
        private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { CacheDatabaseSql.Schema.create(it) }
        val cache = CacheStore(driver)
        val protocol = SchoolLoginProtocol(transport)
        val securityStore = AccountSecurityStore(
            credentialVault = MemoryCredentialVault(null),
            preferences = object : AccountPreferences {
                override suspend fun shouldRememberCredentials(): Boolean = false
                override suspend fun setShouldRememberCredentials(enabled: Boolean) = Unit
                override suspend fun clearRememberCredentialsSetting() = Unit
            },
            physicsLabVault = { MemoryCredentialVault(if (independentCredentials) Credentials("fixture-lab", "fixture-lab-password") else null) },
            physicsDemoVault = { MemoryCredentialVault(if (independentCredentials) Credentials("fixture-demo", "fixture-demo-password") else null) },
            phyVlabVault = { key ->
                MemoryCredentialVault(
                    if (independentCredentials && !key.endsWith(".moodle-session")) {
                        Credentials("fixture-vlab", "fixture-vlab-password")
                    } else null,
                )
            },
            citelVault = { MemoryCredentialVault(if (independentCredentials) Credentials("fixture-citel", "fixture-citel-password") else null) },
            remoteVault = { MemoryCredentialVault(null) },
            flowerAiVault = MemoryCredentialVault(null),
        )
        private val security = AccountSecurityCoordinator(securityStore)
        val flowerRequests = AtomicInteger()
        private val flowerEngine = MockEngine {
            flowerRequests.incrementAndGet()
            respond(
                content = FLOWER_QUOTE_PAYLOAD,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ETag, "\"fixture-etag\""),
            )
        }
        private val flowerClient = HttpClient(flowerEngine) {
            expectSuccess = false
            followRedirects = false
        }
        var account: AccountSession? = null
        private var remoteScope: CoroutineScope? = null
        private var controller: RemoteAgentController? = null
        val presentation: AuthenticatedSession get() = account!!.presentation

        init {
            if (independentCredentials) cache.putMetadata(ACCOUNT, "phydemo.enabled", "true")
            lightSyncClient?.let(::installLightSyncController)
        }

        private fun installLightSyncController(client: CountingSiteClient) {
            RemoteAgentStore(cache).saveConfig(
                RemoteAgentConfig(
                    enabled = true,
                    siteUrl = "https://site.example",
                    deviceId = "fixture-device",
                    accountBindingId = "fixture-binding",
                    accountScope = ACCOUNT,
                    scopes = RemoteScope.DEFAULT.map { it.wire },
                    consentAtEpochSeconds = 1L,
                ),
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            remoteScope = scope
            val created = RemoteAgentController(
                store = RemoteAgentStore(cache),
                secrets = object : RemoteSecretStore {
                    override suspend fun loadDeviceToken(): String? = "fixture-token"
                    override suspend fun saveDeviceToken(token: String) = Unit
                    override suspend fun loadPlatformAccess(): String? = null
                    override suspend fun savePlatformAccess(value: String?) = Unit
                    override suspend fun clear() = Unit
                },
                executor = AppSessionRemoteExecutor({ runtime.session.value }, cache),
                scope = scope,
                clock = lightSyncClock,
                clientFactory = { client },
                secondMillis = 1,
            )
            controller = created
            runtime.bindRemoteAgent(created)
        }

        suspend fun bind(): AccountSession {
            val created = runtime.obtainAccountSession(
                profile = StudentProfile("测试名称", ACCOUNT, "本科生", "测试院系"),
                entryLoggingIn = true,
                transport = transport,
                loginProtocol = protocol,
                cacheStore = cache,
                platform = PlatformInfo(PlatformFamily.MacOS, "Fixture", isWindows = true),
                preferences = preferences,
                onPreferencesChanged = { true },
                securityCoordinator = security,
                captchaRecognizer = UnavailableCaptchaRecognizer,
                credentials = Credentials(ACCOUNT, "fixture-password"),
                fileGateway = UnavailableFileGateway,
                directoryGateway = UnavailableDirectoryGateway,
                systemCalendarGateway = UnavailableSystemCalendarGateway,
                onLogout = {},
                onPurgeLogout = {},
                refreshDispatcher = Dispatchers.Unconfined,
                playbackRecovery = playbackRecovery,
                flowerQuoteHttpClient = flowerClient,
                flowerQuoteRemoteUrls = listOf(FLOWER_QUOTE_URL),
                flowerQuoteNowMillis = flowerNow,
                publicDataSourceFetcher = publicDataSourceFetcher,
            )
            account = created
            return created
        }

        suspend fun bindReady(mode: EntryMode): AccountSession {
            val created = bind()
            withTimeout(5_000) { created.syncTasks.homeCacheReady.first { it } }
            created.presentation.entryMode = mode
            created.presentation.entryLoggingIn = false
            return created
        }

        suspend fun close() {
            controller?.close()
            remoteScope?.cancel()
            account?.let { created ->
                runtime.endAccount(created)
                created.graph.stopAndJoin()
            }
            runtime.closeAndJoin()
            taskScope.cancel()
            flowerClient.close()
            cache.close()
            Files.deleteIfExists(workRoot)
        }
    }
}
