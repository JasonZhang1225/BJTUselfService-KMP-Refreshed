package team.bjtuss.bjtuselfservice.shared.network

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.auth.SchoolLoginProtocol
import team.bjtuss.bjtuselfservice.shared.auth.StudentProfile
import team.bjtuss.bjtuselfservice.shared.auth.UnavailableCaptchaRecognizer
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.data.courseware.HlsRecordingDownloader
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackCompositeQuality
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackRecoveryAccess
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackTaskManager
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackTaskStore
import team.bjtuss.bjtuselfservice.shared.files.StreamingDestinationResult
import team.bjtuss.bjtuselfservice.shared.files.UnavailableFileGateway
import team.bjtuss.bjtuselfservice.shared.media.VideoCompositor
import team.bjtuss.bjtuselfservice.shared.security.AccountPreferences
import team.bjtuss.bjtuselfservice.shared.security.AccountSecurityCoordinator
import team.bjtuss.bjtuselfservice.shared.security.AccountSecurityStore
import team.bjtuss.bjtuselfservice.shared.sync.AppDataGraph

class CampusWebVpnAccountCloseTest {
    @Test
    fun closingAccountGraphClearsWebVpnSessionExactlyOnce() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver).value
        val cache = CacheStore(driver)
        val transport = object : SchoolHttpTransport {
            var clearWebVpnCalls = 0
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse =
                SchoolHttpResponse(200, request.url)
            override fun clearSession() = Unit
            override fun clearWebVpnSession() { clearWebVpnCalls++ }
        }
        val unusedCompositor = object : VideoCompositor {
            override val isAvailable = false
            override suspend fun composeSideBySide(
                leftPath: String,
                rightPath: String,
                outputPath: String,
                quality: PlaybackCompositeQuality,
                onProgress: (Float) -> Unit,
                onStatus: (String?) -> Unit,
            ) = error("unused")
        }
        val manager = PlaybackTaskManager(
            scope = scope,
            downloader = HlsRecordingDownloader(transport, 0L),
            compositor = { unusedCompositor },
            backgroundHost = { null },
        )
        val recovery = object : PlaybackRecoveryAccess {
            override fun retainedManager(accountScope: String): PlaybackTaskManager = manager
            override fun storeFor(accountScope: String): PlaybackTaskStore = error("unused")
            override suspend fun restoreDestination(token: String, displayName: String): StreamingDestinationResult =
                error("unused")
        }
        val prefs = object : AccountPreferences {
            override suspend fun shouldRememberCredentials() = false
            override suspend fun setShouldRememberCredentials(enabled: Boolean) = Unit
            override suspend fun clearRememberCredentialsSetting() = Unit
        }
        val graph = AppDataGraph(
            profile = StudentProfile("测试", "fixture-a", "学生", "测试"),
            transport = transport,
            loginProtocol = SchoolLoginProtocol(transport),
            cacheStore = cache,
            platformFamily = PlatformFamily.Android,
            appPreferences = AppPreferences(),
            onPreferencesChanged = { true },
            securityCoordinator = AccountSecurityCoordinator(AccountSecurityStore(null, prefs)),
            captchaRecognizer = UnavailableCaptchaRecognizer,
            credentialsProvider = { null },
            fileGateway = UnavailableFileGateway,
            onPurgeLogout = {},
            refreshDispatcher = Dispatchers.Default,
            playbackRecovery = recovery,
        )
        try {
            graph.close()
            assertEquals(1, transport.clearWebVpnCalls)
            // 后续 stopAndJoin() 再次触发 close() 不得误清新账号的 WebVPN 会话。
            graph.stopAndJoin()
            assertEquals(1, transport.clearWebVpnCalls)
        } finally {
            scope.cancel()
            scope.coroutineContext[Job]?.join()
            cache.close()
        }
    }
}
