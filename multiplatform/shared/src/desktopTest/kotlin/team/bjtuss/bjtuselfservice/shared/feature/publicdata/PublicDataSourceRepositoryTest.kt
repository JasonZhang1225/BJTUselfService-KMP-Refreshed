package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql

class PublicDataSourceRepositoryTest {
    private class StoreFixture(val store: CacheStore, val driver: JdbcSqliteDriver) {
        fun close() {
            store.close()
            runCatching { driver.close() }
        }
    }

    private fun memoryStore(): StoreFixture {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { CacheDatabaseSql.Schema.create(it) }
        return StoreFixture(CacheStore(driver), driver)
    }

    private fun repoFile(path: String): File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "AGENTS.md").isFile }
        .resolve(path)

    private fun fixtureJson(): String = PUBLIC_DATA_FIXTURE_V1_JSON

    @Test
    fun repositoryFixtureMatchesCanonicalRepoFile() {
        val fixtureText = repoFile("docs/public-data/public-data.v1.fixture.json").readText()
        // Windows checkout may convert the tracked LF file to CRLF; canonical comparison stays LF-based.
        assertEquals(
            fixtureText.replace("\r\n", "\n").trim(),
            PUBLIC_DATA_FIXTURE_V1_JSON.trim(),
        )
        val payload = assertIs<PublicDataParseResult.Valid>(parsePublicDataSourceJson(fixtureText)).payload
        assertEquals(2, payload.announcements.size)
        assertEquals(4, payload.holidays.size)
        assertEquals(PublicDataOrigin.COMMUNITY, payload.originType)
        assertTrue(payload.announcements.none { it.url != null && !it.url.startsWith("https://") })
    }

    @Test
    fun fixtureRefreshWorksWithoutLoginAndPersistsLastValidContent() = runBlocking {
        val fixture = memoryStore()
        try {
            var now = 1_000L
            val repository = PublicDataSourceRepository(
                cache = fixture.store,
                fetcher = FixturePublicDataSourceFetcher(),
                nowEpochSeconds = { now },
            )
            assertEquals(PublicDataState(), repository.state.value)

            val result = repository.refresh()
            val updated = assertIs<PublicDataRefreshResult.Updated>(result, result.toString())
            assertEquals("2026-12-18-fixture-1", updated.revision)
            val state = repository.state.value
            assertTrue(state.isRefreshing.not())
            assertNull(state.failureReason)
            assertEquals(now, state.lastSuccessAtEpochSeconds)
            assertEquals(2, state.announcements.size)
            assertEquals(4, state.holidays.size)
            assertEquals(PublicDataOrigin.COMMUNITY, state.origin)
            assertTrue(state.payload!!.announcements.first().title.contains("示例"))

            // 另一个会话（仍无 MIS 账号）只靠设备缓存即可看到上次有效内容与成功时间。
            now = 2_000L
            val reloaded = PublicDataSourceRepository(
                cache = fixture.store,
                fetcher = FixturePublicDataSourceFetcher(failureReason = "不应被调用"),
                nowEpochSeconds = { now },
            )
            val cached = reloaded.state.value
            assertEquals(now - 1_000L, cached.lastSuccessAtEpochSeconds)
            assertEquals(repository.state.value.payload, cached.payload)
            assertNull(cached.failureReason)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun etagNotModifiedKeepsContentAndAdvancesSuccessTime() = runBlocking {
        val fixture = memoryStore()
        try {
            var now = 1_000L
            var sentIfNoneMatch: String? = null
            var calls = 0
            val fetcher = object : PublicDataSourceFetcher {
                override suspend fun fetch(etag: String?): PublicDataSourceFetchResult {
                    calls += 1
                    sentIfNoneMatch = etag
                    return if (etag == PUBLIC_DATA_FIXTURE_V1_ETAG) {
                        PublicDataSourceFetchResult.NotModified(etag)
                    } else {
                        PublicDataSourceFetchResult.Updated(fixtureJson(), PUBLIC_DATA_FIXTURE_V1_ETAG)
                    }
                }
            }
            val repository = PublicDataSourceRepository(cache = fixture.store, fetcher = fetcher, nowEpochSeconds = { now })
            assertIs<PublicDataRefreshResult.Updated>(repository.refresh())
            val payload = repository.state.value.payload
            now = 2_000L
            val second = repository.refresh()
            assertEquals(PublicDataRefreshResult.UpToDate, second)
            assertEquals(2, calls)
            assertEquals(PUBLIC_DATA_FIXTURE_V1_ETAG, sentIfNoneMatch)
            assertEquals(payload, repository.state.value.payload)
            assertEquals(now, repository.state.value.lastSuccessAtEpochSeconds)
            assertNull(repository.state.value.failureReason)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun failureKeepsLastValidContentAndExposesFailureReason() = runBlocking {
        val fixture = memoryStore()
        try {
            var now = 1_000L
            var mode = "ok"
            val fetcher = object : PublicDataSourceFetcher {
                override suspend fun fetch(etag: String?): PublicDataSourceFetchResult = when (mode) {
                    "ok" -> PublicDataSourceFetchResult.Updated(fixtureJson(), PUBLIC_DATA_FIXTURE_V1_ETAG)
                    "http" -> PublicDataSourceFetchResult.Failure("HTTP 503")
                    "bad-version" -> PublicDataSourceFetchResult.Updated(
                        """{"version":2,"updatedAt":9,"holidays":[{"date":"2027-01-01","name":"元旦"}]}""",
                        null,
                    )
                    "missing-fields" -> PublicDataSourceFetchResult.Updated(
                        """{"version":1,"updatedAt":9,"announcements":[{"id":"x"}]}""",
                        null,
                    )
                    "older" -> PublicDataSourceFetchResult.Updated(
                        """{"version":1,"updatedAt":500,"holidays":[{"date":"2027-01-01","name":"旧内容"}]}""",
                        null,
                    )
                    else -> error("unexpected mode $mode")
                }
            }
            val repository = PublicDataSourceRepository(cache = fixture.store, fetcher = fetcher, nowEpochSeconds = { now })
            assertIs<PublicDataRefreshResult.Updated>(repository.refresh())
            val validPayload = repository.state.value.payload
            assertNotNull(validPayload)

            mode = "http"
            now = 2_000L
            val httpFailure = assertIs<PublicDataRefreshResult.Failure>(repository.refresh())
            assertEquals("HTTP 503", httpFailure.reason)
            repository.state.value.let { state ->
                assertEquals(validPayload, state.payload, "失败时必须保留上次有效内容")
                assertEquals(1_000L, state.lastSuccessAtEpochSeconds, "失败时不得篡改最近成功时间")
                assertEquals("HTTP 503", state.failureReason)
                assertTrue(state.isRefreshing.not())
            }

            // 失败状态也随缓存保留；重启后仍能看到上次有效内容、成功时间与失败原因。
            val reloaded = PublicDataSourceRepository(
                cache = fixture.store,
                fetcher = FixturePublicDataSourceFetcher(),
                nowEpochSeconds = { now },
            )
            assertEquals(validPayload, reloaded.state.value.payload)
            assertEquals(1_000L, reloaded.state.value.lastSuccessAtEpochSeconds)
            assertEquals("HTTP 503", reloaded.state.value.failureReason)

            for (nextMode in listOf("bad-version", "missing-fields", "older")) {
                mode = nextMode
                now += 1_000L
                val failure = assertIs<PublicDataRefreshResult.Failure>(repository.refresh(), nextMode)
                assertEquals(validPayload, repository.state.value.payload, "$nextMode 不得覆盖上次有效内容")
                assertEquals(1_000L, repository.state.value.lastSuccessAtEpochSeconds)
                assertNotNull(repository.state.value.failureReason)
                if (nextMode == "bad-version") {
                    assertTrue("不支持的数据版本：2" in failure.reason, failure.reason)
                }
                if (nextMode == "missing-fields") {
                    assertTrue("没有可用" in failure.reason, failure.reason)
                }
                if (nextMode == "older") {
                    assertTrue("早于本机缓存" in failure.reason, failure.reason)
                }
            }

            mode = "ok"
            now = 9_000L
            assertEquals(PublicDataRefreshResult.UpToDate, repository.refresh())
            assertEquals(validPayload, repository.state.value.payload)
            assertNull(repository.state.value.failureReason)
            assertEquals(9_000L, repository.state.value.lastSuccessAtEpochSeconds)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun cachedInvalidJsonIsIgnoredAndNotShownAsContent() {
        val fixture = memoryStore()
        try {
            fixture.store.putSetting("public_data.v1.payload", """{"version":99,"updatedAt":1}""")
            fixture.store.putSetting("public_data.v1.last_success_at", "1234")
            fixture.store.putSetting("public_data.v1.last_failure_reason", "HTTP 500")
            val repository = PublicDataSourceRepository(
                cache = fixture.store,
                fetcher = FixturePublicDataSourceFetcher(),
                nowEpochSeconds = { 5_000L },
            )
            val state = repository.state.value
            assertNull(state.payload)
            assertNull(state.lastSuccessAtEpochSeconds)
            assertEquals("HTTP 500", state.failureReason)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun httpFetcherReadsTheSameJsonFromGitStaticHostingOrWorker() = runBlocking {
        val urls = listOf(
            "https://raw.githubusercontent.com/example/public-data/main/public-data.v1.json",
            "https://public-data.example.workers.dev/v1/public-data.json",
        )
        for (url in urls) {
            val fixture = memoryStore()
            var requests = 0
            var seenMethod: HttpMethod? = null
            var seenAuth: String? = "unset"
            var seenAccept: String? = null
            var seenIfNoneMatch: String? = null
            val engine = MockEngine { request ->
                requests += 1
                seenMethod = request.method
                seenAuth = request.headers[HttpHeaders.Authorization]
                seenAccept = request.headers[HttpHeaders.Accept]
                seenIfNoneMatch = request.headers[HttpHeaders.IfNoneMatch]
                if (seenIfNoneMatch == "\"fixture-v1\"") {
                    respond("", HttpStatusCode.NotModified, headersOf(HttpHeaders.ETag, "\"fixture-v1\""))
                } else {
                    respond(
                        content = fixtureJson(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(
                            HttpHeaders.ContentType to listOf("application/json; charset=utf-8"),
                            HttpHeaders.ETag to listOf("\"fixture-v1\""),
                        ),
                    )
                }
            }
            val client = HttpClient(engine) {
                expectSuccess = false
                followRedirects = false
            }
            try {
                var now = 1_000L
                val repository = PublicDataSourceRepository(
                    cache = fixture.store,
                    fetcher = HttpPublicDataSourceFetcher(client, listOf(url)),
                    nowEpochSeconds = { now },
                )
                val first = assertIs<PublicDataRefreshResult.Updated>(repository.refresh(), "$url first")
                assertEquals("2026-12-18-fixture-1", first.revision)
                assertEquals(HttpMethod.Get, seenMethod)
                assertNull(seenAuth, "公开数据源不得携带 Authorization")
                assertEquals("application/json", seenAccept)
                assertEquals(2, repository.state.value.announcements.size)
                assertEquals(PublicDataOrigin.COMMUNITY, repository.state.value.origin)

                now = 2_000L
                val second = repository.refresh()
                assertEquals(PublicDataRefreshResult.UpToDate, second)
                assertEquals("\"fixture-v1\"", seenIfNoneMatch)
                assertEquals(now, repository.state.value.lastSuccessAtEpochSeconds)
                assertEquals(1_000L + 1_000L, repository.state.value.lastSuccessAtEpochSeconds)
                assertEquals(2, requests)
            } finally {
                client.close()
                fixture.close()
            }
        }
    }

    @Test
    fun httpFetcherFailurePathsKeepPreviousContentAndRejectInsecureUrls() = runBlocking {
        val fixture = memoryStore()
        var status = HttpStatusCode.OK
        var body = fixtureJson()
        var engineCalls = 0
        val engine = MockEngine {
            engineCalls += 1
            respond(content = body, status = status, headers = headersOf(HttpHeaders.ETag, "\"e1\""))
        }
        val client = HttpClient(engine) {
            expectSuccess = false
            followRedirects = false
        }
        try {
            var now = 1_000L
            val urls = listOf("https://public-data.example.workers.dev/v1/public-data.json")
            val repository = PublicDataSourceRepository(
                cache = fixture.store,
                fetcher = HttpPublicDataSourceFetcher(client, urls),
                nowEpochSeconds = { now },
            )
            assertIs<PublicDataRefreshResult.Updated>(repository.refresh())
            val validPayload = repository.state.value.payload

            status = HttpStatusCode.ServiceUnavailable
            body = "unavailable"
            now = 2_000L
            val httpFailure = assertIs<PublicDataRefreshResult.Failure>(repository.refresh())
            assertTrue("HTTP 503" in httpFailure.reason, httpFailure.reason)
            assertEquals(validPayload, repository.state.value.payload)
            assertEquals(1_000L, repository.state.value.lastSuccessAtEpochSeconds)

            status = HttpStatusCode.OK
            body = """{"version":1,"updatedAt":1,"announcements":[{"title":"缺 id"}]}"""
            now = 3_000L
            val invalidPayloadFailure = assertIs<PublicDataRefreshResult.Failure>(repository.refresh())
            assertTrue("没有可用" in invalidPayloadFailure.reason, invalidPayloadFailure.reason)
            assertEquals(validPayload, repository.state.value.payload)

            body = "x".repeat(PUBLIC_DATA_MAX_BODY_CHARS + 1)
            now = 4_000L
            val tooLarge = assertIs<PublicDataRefreshResult.Failure>(repository.refresh())
            assertTrue("返回内容过大" in tooLarge.reason, tooLarge.reason)
            assertEquals(validPayload, repository.state.value.payload)

            val callsBeforeInsecure = engineCalls
            val insecureRepository = PublicDataSourceRepository(
                cache = fixture.store,
                fetcher = HttpPublicDataSourceFetcher(client, listOf("http://plain.example/data.json", "javascript:alert(1)")),
                nowEpochSeconds = { now },
            )
            val insecureFailure = assertIs<PublicDataRefreshResult.Failure>(insecureRepository.refresh())
            assertTrue("地址必须使用 https" in insecureFailure.reason, insecureFailure.reason)
            assertEquals(callsBeforeInsecure, engineCalls, "不安全地址不得发起请求")
            assertEquals(validPayload, insecureRepository.state.value.payload)

            val emptyUrls = PublicDataSourceRepository(
                cache = fixture.store,
                fetcher = HttpPublicDataSourceFetcher(client, emptyList()),
                nowEpochSeconds = { now },
            )
            val noUrlFailure = assertIs<PublicDataRefreshResult.Failure>(emptyUrls.refresh())
            assertTrue("尚未配置地址" in noUrlFailure.reason, noUrlFailure.reason)
            assertEquals(validPayload, emptyUrls.state.value.payload)
        } finally {
            client.close()
            fixture.close()
        }
    }

    @Test
    fun httpFetcherMapsNetworkExceptionsToReadableReason() = runBlocking {
        val engine = MockEngine { error("simulated network failure") }
        val client = HttpClient(engine) {
            expectSuccess = false
            followRedirects = false
        }
        try {
            val result = HttpPublicDataSourceFetcher(client, listOf("https://public-data.example/v1/public-data.json")).fetch(null)
            val failure = assertIs<PublicDataSourceFetchResult.Failure>(result)
            assertTrue("网络错误" in failure.reason, failure.reason)
            assertTrue("已依次尝试 1 个地址" in failure.reason, failure.reason)
        } finally {
            client.close()
        }
    }

    @Test
    fun refreshIfDueRespectsIntervalBackoffAndRecoversAfterFailure() = runBlocking {
        val fixture = memoryStore()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            var now = 1_000L
            var fail = false
            var calls = 0
            val fetcher = object : PublicDataSourceFetcher {
                override suspend fun fetch(etag: String?): PublicDataSourceFetchResult {
                    calls += 1
                    if (fail) return PublicDataSourceFetchResult.Failure("连接超时")
                    return if (etag == PUBLIC_DATA_FIXTURE_V1_ETAG) {
                        PublicDataSourceFetchResult.NotModified(etag)
                    } else {
                        PublicDataSourceFetchResult.Updated(fixtureJson(), PUBLIC_DATA_FIXTURE_V1_ETAG)
                    }
                }
            }
            val repository = PublicDataSourceRepository(cache = fixture.store, fetcher = fetcher, nowEpochSeconds = { now })

            val first = repository.refreshIfDue(scope)
            assertNotNull(first, "无缓存时应当刷新")
            first.join()
            assertEquals(1, calls)
            assertNotNull(repository.state.value.payload)
            assertEquals(1_000L, repository.state.value.lastSuccessAtEpochSeconds)

            assertNull(repository.refreshIfDue(scope), "15 分钟内不重复刷新")
            now += PUBLIC_DATA_REFRESH_INTERVAL_SECONDS + 1
            val second = repository.refreshIfDue(scope)
            assertNotNull(second)
            second.join()
            assertEquals(2, calls)
            assertEquals(now, repository.state.value.lastSuccessAtEpochSeconds)

            fail = true
            now += PUBLIC_DATA_REFRESH_INTERVAL_SECONDS + 1
            val failed = repository.refreshIfDue(scope)
            assertNotNull(failed)
            failed.join()
            assertEquals(3, calls)
            assertEquals("连接超时", repository.state.value.failureReason)
            assertNotNull(repository.state.value.payload)

            now += 60L
            assertNull(repository.refreshIfDue(scope), "失败后 5 分钟退避内不重试")
            now += PUBLIC_DATA_FAILURE_BACKOFF_SECONDS
            fail = false
            val recovered = repository.refreshIfDue(scope)
            assertNotNull(recovered)
            recovered.join()
            assertEquals(4, calls)
            assertNull(repository.state.value.failureReason)
            assertEquals(now, repository.state.value.lastSuccessAtEpochSeconds)
        } finally {
            scope.cancel()
            fixture.close()
        }
    }

    @Test
    fun httpFetcherFallsBackToSecondaryUrlOnHtmlParkingPageOrServerError() = runBlocking {
        val requested = mutableListOf<String>()
        val engine = MockEngine { request ->
            val url = request.url.toString()
            requested += url
            when {
                url.startsWith("https://expired-custom.example/") -> respond(
                    content = "<!DOCTYPE html><html><body>Domain expired</body></html>",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "text/html"),
                )
                url.startsWith("https://backup-2.example/") -> respond(
                    content = "bad gateway",
                    status = HttpStatusCode.BadGateway,
                )
                else -> respond(
                    content = fixtureJson(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf("application/json; charset=utf-8"),
                        HttpHeaders.ETag to listOf("\"fallback-etag\""),
                    ),
                )
            }
        }
        val client = HttpClient(engine) {
            expectSuccess = false
            followRedirects = false
        }
        try {
            val fetcher = HttpPublicDataSourceFetcher(
                client = client,
                urls = listOf(
                    "https://expired-custom.example/v3/public-data.json",
                    "https://backup-2.example/v3/public-data.json",
                    "https://flower-quotes-worker.zjgworkpsn.workers.dev/v3/public-data.json",
                ),
            )
            val result = assertIs<PublicDataSourceFetchResult.Updated>(fetcher.fetch(etag = null))
            assertEquals("\"fallback-etag\"", result.etag)
            assertEquals(
                listOf(
                    "https://expired-custom.example/v3/public-data.json",
                    "https://backup-2.example/v3/public-data.json",
                    "https://flower-quotes-worker.zjgworkpsn.workers.dev/v3/public-data.json",
                ),
                requested,
            )
        } finally {
            client.close()
        }
    }

    @Test
    fun readAnnouncementIdsPersistAcrossRestartFailureAndNewAnnouncementArrival() = runBlocking {
        val fixture = memoryStore()
        try {
            var now = 1_000L
            var mode = "v1"
            val v1Json = """
                {
                  "version": 1,
                  "updatedAt": 1797990000000,
                  "announcements": [
                    {
                      "id": "ann-1",
                      "title": "版本更新公告",
                      "body": "欢迎使用新版本",
                      "publishedAt": "2026-12-23T10:32:00+08:00"
                    },
                    {
                      "id": "ann-2",
                      "title": "另一条公告",
                      "body": "次条内容",
                      "publishedAt": "2026-12-22T09:00:00+08:00"
                    }
                  ]
                }
            """.trimIndent()
            val v2Json = """
                {
                  "version": 1,
                  "updatedAt": 1797995000000,
                  "announcements": [
                    {
                      "id": "ann-1",
                      "title": "版本更新公告",
                      "body": "欢迎使用新版本",
                      "publishedAt": "2026-12-23T10:32:00+08:00"
                    },
                    {
                      "id": "ann-3",
                      "title": "新到达公告",
                      "body": "全新内容",
                      "publishedAt": "2026-12-23T11:30:00+08:00"
                    }
                  ]
                }
            """.trimIndent()
            val fetcher = object : PublicDataSourceFetcher {
                override suspend fun fetch(etag: String?): PublicDataSourceFetchResult = when (mode) {
                    "v1" -> PublicDataSourceFetchResult.Updated(v1Json, "\"e-v1\"")
                    "fail" -> PublicDataSourceFetchResult.Failure("网络超时")
                    "v2" -> PublicDataSourceFetchResult.Updated(v2Json, "\"e-v2\"")
                    else -> error("unexpected mode $mode")
                }
            }

            val repo = PublicDataSourceRepository(cache = fixture.store, fetcher = fetcher, nowEpochSeconds = { now })
            assertIs<PublicDataRefreshResult.Updated>(repo.refresh())
            val checkNow = kotlin.time.Instant.parse("2026-12-23T12:00:00+08:00")
            assertEquals(
                listOf("ann-1", "ann-2"),
                unreadActivePublicDataAnnouncements(repo.state.value.announcements, repo.state.value.readAnnouncementIds, checkNow).map { it.id },
            )

            // 点击关闭/已读单条后，持久化且不再出现在未读列表
            repo.markAnnouncementRead("ann-1")
            assertEquals(setOf("ann-1"), repo.state.value.readAnnouncementIds)
            assertEquals(
                listOf("ann-2"),
                unreadActivePublicDataAnnouncements(repo.state.value.announcements, repo.state.value.readAnnouncementIds, checkNow).map { it.id },
            )

            // 离线冷启动（新建仓库实例，不刷新）：保留缓存公告与已读集合
            val coldStarted = PublicDataSourceRepository(cache = fixture.store, fetcher = fetcher, nowEpochSeconds = { now })
            assertEquals(setOf("ann-1"), coldStarted.state.value.readAnnouncementIds)
            assertEquals(listOf("ann-1", "ann-2"), coldStarted.state.value.announcements.map { it.id })

            // 刷新失败时保留缓存公告与已读状态，不覆盖不清空
            mode = "fail"
            now = 2_000L
            assertIs<PublicDataRefreshResult.Failure>(coldStarted.refresh())
            assertEquals(setOf("ann-1"), coldStarted.state.value.readAnnouncementIds)
            assertEquals(listOf("ann-1", "ann-2"), coldStarted.state.value.announcements.map { it.id })

            // 批量已读剩余公告后，未读清空
            coldStarted.markAnnouncementsRead(listOf("ann-2"))
            assertTrue(
                unreadActivePublicDataAnnouncements(
                    coldStarted.state.value.announcements,
                    coldStarted.state.value.readAnnouncementIds,
                    checkNow,
                ).isEmpty(),
            )

            // 远端推送新 ID 公告后，新公告自动重新出现；payload 里已不存在的旧 id 从已读集合清掉
            mode = "v2"
            now = 3_000L
            assertIs<PublicDataRefreshResult.Updated>(coldStarted.refresh())
            assertEquals(setOf("ann-1"), coldStarted.state.value.readAnnouncementIds)
            assertEquals(
                listOf("ann-3"),
                unreadActivePublicDataAnnouncements(
                    coldStarted.state.value.announcements,
                    coldStarted.state.value.readAnnouncementIds,
                    checkNow,
                ).map { it.id },
            )
        } finally {
            fixture.close()
        }
    }

    @Test
    fun readAnnouncementIdsPrunedByCurrentPayloadOnLoadWithoutCapEvictingValidIds() = runBlocking {
        val fixture = memoryStore()
        try {
            val json = """
                {
                  "version": 1,
                  "updatedAt": 1797990000000,
                  "announcements": [
                    {"id": "ann-1", "title": "仍有效公告", "publishedAt": "2026-12-23T10:32:00+08:00"}
                  ]
                }
            """.trimIndent()
            val fetcher = object : PublicDataSourceFetcher {
                override suspend fun fetch(etag: String?): PublicDataSourceFetchResult =
                    PublicDataSourceFetchResult.Updated(json, "\"e-1\"")
            }
            val repo = PublicDataSourceRepository(cache = fixture.store, fetcher = fetcher, nowEpochSeconds = { 1_000L })
            assertIs<PublicDataRefreshResult.Updated>(repo.refresh())

            // 旧缓存里已读集合超过 120 条：有效的老公告 id 排在最前面，旧 takeLast(120) 会把它切掉。
            val stored = listOf("ann-1") + (1..120).map { "retired-$it" }
            fixture.store.putSetting("public_data.v1.read_announcement_ids", stored.joinToString("\n"))
            val reloaded = PublicDataSourceRepository(
                cache = fixture.store,
                fetcher = fetcher,
                nowEpochSeconds = { 2_000L },
            )
            // 按当前 payload 的公告 id 求交：只留下 ann-1，退役 id 全部清掉，120 条截断不再复活已读。
            assertEquals(setOf("ann-1"), reloaded.state.value.readAnnouncementIds)
            assertEquals(
                "ann-1",
                fixture.store.setting("public_data.v1.read_announcement_ids"),
            )
        } finally {
            fixture.close()
        }
    }

    @Test
    fun concurrentMarkAnnouncementsReadKeepsPersistedSetEqualToState() = runBlocking {
        val fixture = memoryStore()
        try {
            val announcements = (1..30).joinToString(",") {
                "{\"id\":\"ann-$it\",\"title\":\"公告$it\"}"
            }
            val body = """
                {"version":1,"updatedAt":1797990000000,"announcements":[$announcements]}
            """.trimIndent()
            val fetcher = object : PublicDataSourceFetcher {
                override suspend fun fetch(etag: String?): PublicDataSourceFetchResult =
                    PublicDataSourceFetchResult.Updated(body, "\"e-1\"")
            }
            val repo = PublicDataSourceRepository(cache = fixture.store, fetcher = fetcher, nowEpochSeconds = { 1_000L })
            assertIs<PublicDataRefreshResult.Updated>(repo.refresh())

            coroutineScope {
                (1..90).map { index ->
                    async(Dispatchers.Default) {
                        repo.markAnnouncementRead("ann-${index % 30 + 1}")
                    }
                }.forEach { it.await() }
            }

            val reloaded = PublicDataSourceRepository(
                cache = fixture.store,
                fetcher = fetcher,
                nowEpochSeconds = { 2_000L },
            )
            assertEquals(30, repo.state.value.readAnnouncementIds.size)
            assertEquals(repo.state.value.readAnnouncementIds, reloaded.state.value.readAnnouncementIds)
        } finally {
            fixture.close()
        }
    }
}
