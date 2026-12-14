package team.bjtuss.bjtuselfservice.shared.feature.home

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.security.CredentialVault
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class FlowerQuoteRepositorySyncTest {
    private fun payload(
        revision: String,
        updatedAt: Long,
        line: String,
        source: String = "ai_generated",
    ): String = """
        {
          "version": 2,
          "date": "2026-12-12",
          "updatedAt": $updatedAt,
          "revision": "$revision",
          "source": "$source",
          "contextLabel": "农历冬月初四 · 冬季 · 周六",
          "activeBuckets": ["FREE_WEEKEND"],
          "model": "gemini-4-neon",
          "buckets": {"FREE_WEEKEND": ["$line"]}
        }
    """.trimIndent()

    private class Fixture(
        val store: CacheStore,
        val repository: FlowerQuoteRepository,
        val driver: JdbcSqliteDriver,
    ) {
        fun close() {
            driver.close()
        }
    }

    private class MemoryVault : CredentialVault {
        var stored: Credentials? = null
        override suspend fun save(credentials: Credentials) {
            stored = credentials
        }
        override suspend fun load(): Credentials? = stored
        override suspend fun clear() {
            stored = null
        }
    }

    private fun fixture(
        engine: MockEngine,
        now: () -> Long,
        urls: List<String> = listOf("https://primary.example/v1/flower-quotes.json"),
        timeoutMillis: Long = FLOWER_QUOTES_REMOTE_TIMEOUT_MS,
        vault: CredentialVault = MemoryVault(),
    ): Fixture {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also {
            CacheDatabaseSql.Schema.create(it)
        }
        val store = CacheStore(driver)
        val repository = FlowerQuoteRepository(
            cache = store,
            apiKeyVault = vault,
            client = HttpClient(engine) {
                expectSuccess = false
                followRedirects = false
            },
            remoteUrls = urls,
            remoteTimeoutMillis = timeoutMillis,
            nowMillis = now,
            today = { LocalDate(2026, 12, 12) },
        )
        return Fixture(store, repository, driver)
    }

    @Test
    fun conditionalRequestRefreshesOnlyFetchedAtOn304() = runBlocking {
        var now = 1_000L
        var requests = 0
        var sentIfNoneMatch: String? = null
        val engine = MockEngine { request ->
            requests += 1
            sentIfNoneMatch = request.headers[HttpHeaders.IfNoneMatch]
            if (requests == 1) {
                respond(
                    payload("2026-12-12-111", 111, "第一版"),
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ETag, "\"r1\""),
                )
            } else {
                respond("", HttpStatusCode.NotModified, headersOf(HttpHeaders.ETag, "\"r1\""))
            }
        }
        val test = fixture(engine, { now })
        try {
            val first = test.repository.pullLatestRemote()
            assertIs<FlowerRemotePullResult.Updated>(first, first.toString())
            assertEquals("第一版", test.repository.state.value.remote[HomeIdleBucket.FREE_WEEKEND]?.single())
            assertEquals("gemini-4-neon", test.repository.state.value.remoteModel)
            val afterUpdate = test.repository.state.value.revision
            val firstFetchedAt = test.repository.state.value.remoteFetchedAt

            now += 60_000L
            val second = test.repository.pullLatestRemote()
            assertIs<FlowerRemotePullResult.UpToDate>(second, second.toString())
            assertEquals("\"r1\"", sentIfNoneMatch)
            assertEquals("2026-12-12-111", test.repository.state.value.remoteRevision)
            assertEquals(afterUpdate, test.repository.state.value.revision)
            assertEquals(now, test.repository.state.value.remoteFetchedAt)
            assertTrue(test.repository.state.value.remoteFetchedAt > firstFetchedAt)
        } finally {
            test.close()
        }
    }

    @Test
    fun sameDayRevisionChangeHotUpdatesThePool() = runBlocking {
        var now = 1_000L
        var requests = 0
        val engine = MockEngine {
            requests += 1
            if (requests == 1) {
                respond(
                    payload("2026-12-12-111", 111, "旧台词"),
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ETag, "\"r1\""),
                )
            } else {
                respond(
                    payload("2026-12-12-222", 222, "新台词", "mixed_override"),
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ETag, "\"r2\""),
                )
            }
        }
        val test = fixture(engine, { now })
        try {
            val initial = test.repository.pullLatestRemote()
            assertIs<FlowerRemotePullResult.Updated>(initial, initial.toString())
            val firstRevision = test.repository.state.value.revision
            now += 30_000L
            val refreshed = test.repository.pullLatestRemote()
            assertIs<FlowerRemotePullResult.Updated>(refreshed, refreshed.toString())
            assertEquals("新台词", test.repository.state.value.remote[HomeIdleBucket.FREE_WEEKEND]?.single())
            assertEquals("2026-12-12-222", test.repository.state.value.remoteRevision)
            assertEquals("mixed_override", test.repository.state.value.remoteSource)
            assertTrue(test.repository.state.value.revision > firstRevision)
        } finally {
            test.close()
        }
    }

    @Test
    fun silentRefreshHonorsFifteenMinuteCooldownWhileManualPullBypassesIt() = runBlocking {
        var now = 1_000L
        var requests = 0
        val engine = MockEngine {
            requests += 1
            respond(
                payload("2026-12-12-111", 111, "台词"),
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ETag, "\"r1\""),
            )
        }
        val test = fixture(engine, { now })
        val preferences = AppPreferences(flowerQuotesEnabled = true, flowerAiEnabled = false)
        try {
            test.repository.refreshIfDue(preferences, this)?.join()
            assertEquals(1, requests)

            test.repository.refreshIfDue(preferences, this)?.join()
            assertEquals(1, requests)

            now += FLOWER_QUOTES_CHECK_INTERVAL_MS - 1
            test.repository.refreshIfDue(preferences, this)?.join()
            assertEquals(1, requests)

            now += 1
            test.repository.refreshIfDue(preferences, this)?.join()
            assertEquals(2, requests)

            val manual = test.repository.pullLatestRemote()
            assertIs<FlowerRemotePullResult.UpToDate>(manual, manual.toString())
            assertEquals(3, requests)
        } finally {
            test.close()
        }
    }

    @Test
    fun multiUrlFallbackSkipsFailuresAndTimeouts() = runBlocking {
        var primaryRequests = 0
        var backupRequests = 0
        val engine = MockEngine { request ->
            when (request.url.host) {
                "primary.example" -> {
                    primaryRequests += 1
                    // Deterministically hang until withTimeout cancels it (no wall-clock race on backup).
                    awaitCancellation()
                }
                else -> {
                    backupRequests += 1
                    respond(
                        payload("2026-12-12-333", 333, "备用台词", "manual_override"),
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ETag, "\"backup\""),
                    )
                }
            }
        }
        val test = fixture(
            engine,
            { 1_000L },
            urls = listOf(
                "https://primary.example/v1/flower-quotes.json",
                "https://backup.example/v1/flower-quotes.json",
            ),
            timeoutMillis = 300L,
        )
        try {
            val result = test.repository.pullLatestRemote()
            assertIs<FlowerRemotePullResult.Updated>(result, result.toString())
            assertEquals(1, primaryRequests)
            assertEquals(1, backupRequests)
            assertEquals("备用台词", test.repository.state.value.remote[HomeIdleBucket.FREE_WEEKEND]?.single())
            assertEquals("manual_override", test.repository.state.value.remoteSource)
        } finally {
            test.close()
        }
    }

    @Test
    fun clearingRemoteCacheFallsBackToBuiltinWithoutTouchingCustomAi() = runBlocking {
        val aiBody = """{"choices":[{"message":{"content":"{\"version\":2,\"date\":\"2026-12-12\",\"updatedAt\":500,\"buckets\":{\"FREE_WEEKEND\":[\"自定义周末\"]}}"}}]}"""
        val engine = MockEngine { request ->
            if (request.url.host == "api.deepseek.com") {
                respond(aiBody, HttpStatusCode.OK)
            } else {
                respond(
                    payload("2026-12-12-444", 444, "远端台词"),
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ETag, "\"r4\""),
                )
            }
        }
        val test = fixture(engine, { 1_000L })
        val prefs = AppPreferences(
            flowerQuotesEnabled = true,
            flowerAiEnabled = true,
            flowerAiProvider = "DEEPSEEK",
            flowerAiBaseUrl = "https://api.deepseek.com/v1",
            flowerAiModel = "deepseek-chat",
        )
        try {
            assertTrue(test.repository.saveApiKey("sk-custom", "https://api.deepseek.com/v1"))
            assertIs<FlowerGenerationResult.Success>(test.repository.generate(prefs, manual = true))
            assertIs<FlowerRemotePullResult.Updated>(test.repository.pullLatestRemote())

            test.repository.clearRemoteCache()
            assertEquals(emptyMap(), test.repository.state.value.remote)
            assertEquals("", test.repository.state.value.remoteRevision)
            assertEquals(0L, test.repository.state.value.remoteFetchedAt)
            // Custom AI cache remains intact.
            assertEquals(listOf("自定义周末"), test.repository.state.value.custom[HomeIdleBucket.FREE_WEEKEND])
        } finally {
            test.close()
        }
    }

    @Test
    fun switchingProviderOriginRefusesToReuseOldApiKey() = runBlocking {
        var networkCalls = 0
        val engine = MockEngine {
            networkCalls += 1
            respond("""{"data":[{"id":"m1"}]}""", HttpStatusCode.OK)
        }
        val test = fixture(engine, { 1_000L })
        try {
            assertTrue(test.repository.saveApiKey("sk-deepseek-secret", "https://api.deepseek.com/v1"))
            val otherProviderPrefs = AppPreferences(
                flowerQuotesEnabled = true,
                flowerAiEnabled = true,
                flowerAiProvider = "CUSTOM",
                flowerAiBaseUrl = "https://evil.example/v1",
                flowerAiModel = "gpt-4o",
            )
            val gen = test.repository.generate(otherProviderPrefs, manual = true)
            assertIs<FlowerGenerationResult.Failure>(gen)
            val models = test.repository.fetchModels(otherProviderPrefs)
            assertIs<FlowerModelsResult.Failure>(models)
            assertEquals(0, networkCalls)
        } finally {
            test.close()
        }
    }

    @Test
    fun crossDayUsesFetchedAtBeijingDateAndHonorsCooldownAfter304AndFailureBackoff() = runBlocking {
        // 2026-12-12 23:55:00 Asia/Shanghai == 2026-12-12 15:55:00 UTC
        var now = 1_797_090_900_000L
        var requests = 0
        val engine = MockEngine {
            requests += 1
            if (requests == 1) {
                respond(
                    payload("2026-12-12-111", 111, "昨日台词"),
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ETag, "\"r1\""),
                )
            } else {
                respond("", HttpStatusCode.NotModified, headersOf(HttpHeaders.ETag, "\"r1\""))
            }
        }
        val test = fixture(engine, { now })
        val prefs = AppPreferences(flowerQuotesEnabled = true, flowerAiEnabled = false)
        try {
            test.repository.refreshIfDue(prefs, this)?.join()
            assertEquals(1, requests)

            // Cross Beijing midnight to 2026-12-13 00:01:00 (Worker still returns 304 with yesterday's remoteDate).
            now += 6 * 60 * 1000L
            test.repository.refreshIfDue(prefs, this)?.join()
            assertEquals(2, requests)

            // 1 minute later on 2026-12-13: must NOT spam requests despite remoteDate still being 2026-12-12!
            now += 60 * 1000L
            test.repository.refreshIfDue(prefs, this)?.join()
            assertEquals(2, requests)
        } finally {
            test.close()
        }

        // Failure backoff: when all URLs fail, silent refresh backs off for 5 minutes.
        var failNow = 10_000L
        var failCalls = 0
        val failEngine = MockEngine {
            failCalls += 1
            respond("", HttpStatusCode.ServiceUnavailable)
        }
        val failTest = fixture(failEngine, { failNow })
        try {
            failTest.repository.refreshIfDue(prefs, this)?.join()
            assertEquals(1, failCalls)
            failNow += 60_000L
            failTest.repository.refreshIfDue(prefs, this)?.join()
            assertEquals(1, failCalls)
            failNow += FLOWER_QUOTES_FAILURE_BACKOFF_MS
            failTest.repository.refreshIfDue(prefs, this)?.join()
            assertEquals(2, failCalls)
        } finally {
            failTest.close()
        }
    }

    @Test
    fun notModifiedWithEmptyLocalCacheRetriesUnconditionallyWithoutIfNoneMatch() = runBlocking {
        var calls = 0
        val seenHeaders = mutableListOf<String?>()
        val engine = MockEngine { request ->
            calls += 1
            seenHeaders += request.headers[HttpHeaders.IfNoneMatch]
            if (calls == 1) {
                respond("", HttpStatusCode.NotModified, headersOf(HttpHeaders.ETag, "\"stale\""))
            } else {
                respond(
                    payload("2026-12-12-777", 777, "补拉成功"),
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ETag, "\"fresh\""),
                )
            }
        }
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { CacheDatabaseSql.Schema.create(it) }
        val store = CacheStore(driver)
        // Seed a dangling ETag with no remote payload.
        store.putSetting("flower.quotes.remote.etag", "\"stale\"")
        val repo = FlowerQuoteRepository(
            cache = store,
            apiKeyVault = MemoryVault(),
            client = HttpClient(engine) { expectSuccess = false; followRedirects = false },
            remoteUrls = listOf("https://primary.example/v1/flower-quotes.json"),
            nowMillis = { 1_000L },
            today = { LocalDate(2026, 12, 12) },
        )
        try {
            val result = repo.pullLatestRemote()
            assertIs<FlowerRemotePullResult.Updated>(result, result.toString())
            assertEquals(2, calls)
            assertEquals(listOf("\"stale\"", null), seenHeaders)
            assertEquals("补拉成功", repo.state.value.remote[HomeIdleBucket.FREE_WEEKEND]?.single())
        } finally {
            driver.close()
        }
    }

    @Test
    fun staleBackupMirrorWithOlderUpdatedAtDoesNotDowngradeCache() = runBlocking {
        var round = 0
        val engine = MockEngine {
            round += 1
            if (round == 1) {
                respond(
                    payload("2026-12-12-900", 900, "较新版本"),
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ETag, "\"r900\""),
                )
            } else {
                respond(
                    payload("2026-12-12-500", 500, "陈旧镜像"),
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ETag, "\"r500\""),
                )
            }
        }
        val test = fixture(engine, { 1_000L })
        try {
            assertIs<FlowerRemotePullResult.Updated>(test.repository.pullLatestRemote())
            val downgrade = test.repository.pullLatestRemote()
            assertIs<FlowerRemotePullResult.Failure>(downgrade)
            assertEquals("较新版本", test.repository.state.value.remote[HomeIdleBucket.FREE_WEEKEND]?.single())
            assertEquals(900L, test.repository.state.value.remoteUpdatedAt)
        } finally {
            test.close()
        }
    }

    @Test
    fun concurrentRemotePullAndByokGeneratePreserveBothFieldsAtomically() = runBlocking {
        val aiBody = """{"choices":[{"message":{"content":"{\"version\":2,\"date\":\"2026-12-12\",\"updatedAt\":600,\"buckets\":{\"FREE_WEEKEND\":[\"并发自定义\"]}}"}}]}"""
        val engine = MockEngine { request ->
            delay(20)
            if (request.url.host == "api.deepseek.com") {
                respond(aiBody, HttpStatusCode.OK)
            } else {
                respond(
                    payload("2026-12-12-601", 601, "并发官方"),
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ETag, "\"r601\""),
                )
            }
        }
        val test = fixture(engine, { 1_000L })
        val prefs = AppPreferences(
            flowerQuotesEnabled = true,
            flowerAiEnabled = true,
            flowerAiProvider = "DEEPSEEK",
            flowerAiBaseUrl = "https://api.deepseek.com/v1",
            flowerAiModel = "deepseek-chat",
        )
        try {
            assertTrue(test.repository.saveApiKey("sk-concurrent", "https://api.deepseek.com/v1"))
            val remoteDeferred = async { test.repository.pullLatestRemote() }
            val customDeferred = async { test.repository.generate(prefs, manual = true) }
            assertIs<FlowerRemotePullResult.Updated>(remoteDeferred.await())
            assertIs<FlowerGenerationResult.Success>(customDeferred.await())
            val state = test.repository.state.value
            assertEquals(listOf("并发官方"), state.remote[HomeIdleBucket.FREE_WEEKEND])
            assertEquals(listOf("并发自定义"), state.custom[HomeIdleBucket.FREE_WEEKEND])
            assertFalse(state.generating)
        } finally {
            test.close()
        }
    }

    @Test
    fun emptyRemoteUrlsReturnsUserFriendlyMessageWithoutVariableName() = runBlocking {
        val test = fixture(MockEngine { respond("", HttpStatusCode.OK) }, { 1_000L }, urls = emptyList())
        try {
            assertFalse(test.repository.hasRemoteUrls)
            val result = test.repository.pullLatestRemote()
            assertIs<FlowerRemotePullResult.Failure>(result)
            assertFalse("FLOWER_QUOTES_REMOTE_URLS" in result.message)
            assertTrue("App 内置" in result.message)
        } finally {
            test.close()
        }
    }

    @Test
    fun legacyKeyWithoutOriginIsRejectedForEveryProvider() = runBlocking {
        var networkCalls = 0
        val engine = MockEngine {
            networkCalls += 1
            respond("", HttpStatusCode.OK)
        }
        val legacyVault = MemoryVault().apply {
            stored = Credentials(username = "flower-ai", password = "sk-legacy-no-origin")
        }
        val test = fixture(engine, { 1_000L }, vault = legacyVault)
        // Even if a stale cache preference existed, vault origin is authoritative.
        test.store.putSetting("flower.quotes.ai.keyOrigin", "https://api.deepseek.com")
        val deepseekPrefs = AppPreferences(
            flowerQuotesEnabled = true,
            flowerAiEnabled = true,
            flowerAiProvider = "DEEPSEEK",
            flowerAiBaseUrl = "https://api.deepseek.com/v1",
            flowerAiModel = "deepseek-chat",
        )
        val openAiPrefs = deepseekPrefs.copy(
            flowerAiProvider = "OPENAI",
            flowerAiBaseUrl = "https://api.openai.com/v1",
            flowerAiModel = "gpt-4o-mini",
        )
        try {
            test.repository.initialize()
            assertTrue(test.repository.state.value.hasApiKey)
            assertEquals("", test.repository.state.value.savedApiKeyOrigin)
            assertFalse(test.repository.state.value.hasApiKeyFor("https://api.deepseek.com/v1"))
            assertFalse(test.repository.state.value.hasApiKeyFor("https://api.openai.com/v1"))

            assertIs<FlowerGenerationResult.Failure>(test.repository.generate(deepseekPrefs, manual = true))
            assertIs<FlowerGenerationResult.Failure>(test.repository.generate(openAiPrefs, manual = true))
            assertIs<FlowerModelsResult.Failure>(test.repository.fetchModels(deepseekPrefs))
            assertIs<FlowerModelsResult.Failure>(test.repository.fetchModels(openAiPrefs))
            assertEquals(0, networkCalls)
        } finally {
            test.close()
        }
    }

    @Test
    fun originIsPersistedInsideVaultAndSurvivesFreshCache() = runBlocking {
        val vault = MemoryVault()
        val test1 = fixture(MockEngine { respond("", HttpStatusCode.OK) }, { 1_000L }, vault = vault)
        try {
            assertTrue(test1.repository.saveApiKey("sk-bound", "https://api.deepseek.com/v1"))
            assertEquals("flower-ai|https://api.deepseek.com", vault.stored?.username)
        } finally {
            test1.close()
        }

        // Fresh empty CacheStore with the same vault must recover the bound origin.
        val test2 = fixture(MockEngine { respond("", HttpStatusCode.OK) }, { 2_000L }, vault = vault)
        try {
            test2.repository.initialize()
            assertTrue(test2.repository.state.value.hasApiKeyFor("https://api.deepseek.com/v1"))
            assertFalse(test2.repository.state.value.hasApiKeyFor("https://api.openai.com/v1"))
        } finally {
            test2.close()
        }
    }

    @Test
    fun concurrentInitializeAndKeyUpdateNeverOverwritesNewKeyState() = runBlocking {
        val slowVault = object : CredentialVault {
            var stored: Credentials? = Credentials("flower-ai|https://api.deepseek.com", "sk-old")
            override suspend fun save(credentials: Credentials) {
                stored = credentials
            }
            override suspend fun load(): Credentials? {
                delay(40)
                return stored
            }
            override suspend fun clear() {
                stored = null
            }
        }
        val test = fixture(MockEngine { respond("", HttpStatusCode.OK) }, { 1_000L }, vault = slowVault)
        try {
            val initJob = async { test.repository.initialize() }
            delay(5)
            val saveJob = async {
                test.repository.saveApiKey("sk-new", "https://api.openai.com/v1")
            }
            initJob.await()
            assertTrue(saveJob.await())
            assertTrue(test.repository.state.value.hasApiKeyFor("https://api.openai.com/v1"))
            assertFalse(test.repository.state.value.hasApiKeyFor("https://api.deepseek.com/v1"))
        } finally {
            test.close()
        }
    }

    @Test
    fun oldV2RemoteMissingNewClassBucketsFallsBackOnlyMissingBucketToBuiltin() = runBlocking {
        val body = """
            {
              "version": 2,
              "date": "2026-12-14",
              "updatedAt": 970,
              "revision": "2026-12-14-970",
              "source": "ai_generated",
              "buckets": {
                "FREE_WEEKEND": ["远端周末"],
                "IN_CLASS": ["远端上课中"],
                "UPCOMING_CLASS": ["旧版待上课"]
              }
            }
        """.trimIndent()
        val engine = MockEngine {
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ETag, "\"r970\""))
        }
        val test = fixture(engine, { 1_000L })
        try {
            val pulled = test.repository.pullLatestRemote()
            assertIs<FlowerRemotePullResult.Updated>(pulled, pulled.toString())
            val pools = test.repository.poolsFor(
                AppPreferences(flowerQuotesEnabled = true, flowerAiEnabled = false),
            )
            assertEquals(listOf("远端周末"), pools[HomeIdleBucket.FREE_WEEKEND])
            assertEquals(listOf("远端上课中"), pools[HomeIdleBucket.IN_CLASS])
            assertEquals(
                HomeIdleQuotePools.upcomingSoon,
                pools[HomeIdleBucket.UPCOMING_SOON],
                "缺少的 UPCOMING_SOON 只回退这一桶的 App 内置",
            )
            assertEquals(
                HomeIdleQuotePools.upcomingLater,
                pools[HomeIdleBucket.UPCOMING_LATER],
                "缺少的 UPCOMING_LATER 只回退这一桶的 App 内置，旧 UPCOMING_CLASS 不整体拒收",
            )
        } finally {
            test.close()
        }
    }

    @Test
    fun concurrentRefreshIfDueStartsSingleRemoteFetch() = runBlocking {
        var now = 1_000L
        var calls = 0
        val engine = MockEngine {
            calls += 1
            delay(40)
            respond(
                payload("2026-12-12-${888 + calls}", 888L + calls, "并发第${calls}轮"),
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ETag, "\"r${888 + calls}\""),
            )
        }
        val test = fixture(engine, { now })
        val prefs = AppPreferences(flowerQuotesEnabled = true)
        try {
            val j1 = test.repository.refreshIfDue(prefs, this)
            val j2 = test.repository.refreshIfDue(prefs, this)
            assertEquals(j1, j2)
            j1?.join()
            assertEquals(1, calls)

            // 任务完成并清理占位后，跨过 15 分钟冷却再次触发应正常发起新一轮请求。
            now += FLOWER_QUOTES_CHECK_INTERVAL_MS + 1_000L
            val j3 = test.repository.refreshIfDue(prefs, this)
            assertTrue(j3 != null && j3 != j1)
            j3.join()
            assertEquals(2, calls)
            assertEquals(listOf("并发第2轮"), test.repository.state.value.remote[HomeIdleBucket.FREE_WEEKEND])
        } finally {
            test.close()
        }
    }
}
