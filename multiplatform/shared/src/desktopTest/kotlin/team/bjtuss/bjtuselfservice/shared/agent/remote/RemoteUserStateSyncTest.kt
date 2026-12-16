package team.bjtuss.bjtuselfservice.shared.agent.remote

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionKey
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionPersistence
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionStore
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionSyncEntry
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentSource
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackPositionStore

class RemoteUserStateSyncTest {
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
    private val cache: CacheStore = run {
        CacheDatabaseSql.Schema.create(driver).value
        CacheStore(driver)
    }

    @AfterTest fun cleanUp() {
        cache.close()
    }

    private class MemoryPersistence : AssignmentCompletionPersistence {
        var saved = emptySet<AssignmentCompletionKey>()
        var savedSync = emptyList<AssignmentCompletionSyncEntry>()
        override fun load() = saved
        override fun save(keys: Set<AssignmentCompletionKey>) { saved = keys }
        override fun loadSync() = savedSync
        override fun saveSync(entries: List<AssignmentCompletionSyncEntry>) { savedSync = entries }
    }

    private class FakeClient(var remote: RemoteUserState = RemoteUserState()) : RemoteSiteClient {
        var getFailure: RemoteCall.Failure? = null
        val puts = mutableListOf<RemoteUserState>()
        override suspend fun pair(request: RemotePairRequest): RemoteCall<RemotePairResponse> = error("unused")
        override suspend fun putSnapshot(snapshot: RemoteSnapshot): RemoteCall<RemoteSnapshotAck> = error("unused")
        override suspend fun putScopes(scopes: List<String>): RemoteCall<Unit> = RemoteCall.Ok(Unit)
        override suspend fun poll(pollIntervalSeconds: Int?) = error("unused")
        override suspend fun renewLease(requestId: String, leaseId: String, leaseSeconds: Int) = RemoteCall.Ok(Unit)
        override suspend fun submitResult(requestId: String, result: RemoteTaskResult) = error("unused")
        override suspend fun getUserState(binding: RemoteManualBinding?): RemoteCall<RemoteUserState> =
            getFailure ?: RemoteCall.Ok(remote)
        override suspend fun putUserState(binding: RemoteManualBinding, state: RemoteUserState): RemoteCall<RemoteUserState> {
            puts += state
            remote = state
            return RemoteCall.Ok(state)
        }
    }

    private val config = RemoteAgentConfig(
        enabled = true, siteUrl = "https://site.example", deviceId = "dev_fixture0001",
        accountBindingId = "bind_fixture0001", accountScope = "20990001",
        scopes = listOf(RemoteScope.ASSIGNMENTS.wire, RemoteScope.PLAYBACK.wire), consentAtEpochSeconds = 1,
    )

    @Test fun localIgnoreAndPlaybackProgressArePushedWithoutASchoolSnapshot() = runBlocking {
        val persistence = MemoryPersistence()
        var now = 1_000L
        val completion = AssignmentCompletionStore(persistence, nowMillis = { now })
        val positions = PlaybackPositionStore(cache, "fixture-account", nowMillis = { now })
        val key = AssignmentCompletionKey(AssignmentSource.COURSE_PLATFORM, 10, 20)
        assertTrue(completion.setCompleted(key, true))
        positions.save("playback:12:34", 120_000)

        val client = FakeClient()
        val result = syncRemoteUserState(client, config, completion, positions) { block -> block(); true }
        assertIs<RemoteCall.Ok<Unit>>(result)
        val sent = client.puts.single()
        assertEquals("course_platform:10:20", sent.assignmentOverrides.single().assignmentKey)
        assertEquals("ignored", sent.assignmentOverrides.single().state)
        assertEquals(120_000, sent.playbackProgress.single().positionMs)
        assertTrue(completion.state.value.completedKeys.contains(key))
    }

    @Test fun remoteClearWithNewerTimestampRemovesLocalIgnore() = runBlocking {
        val persistence = MemoryPersistence()
        var now = 1_000L
        val completion = AssignmentCompletionStore(persistence, nowMillis = { now })
        val key = AssignmentCompletionKey(AssignmentSource.COURSE_PLATFORM, 10, 20)
        assertTrue(completion.setCompleted(key, true))

        val client = FakeClient(RemoteUserState(assignmentOverrides = listOf(
            RemoteAssignmentOverride("course_platform:10:20", "cleared", 2_000),
        )))
        now = 3_000
        assertEquals(RemoteCall.Ok(Unit), syncRemoteUserState(client, config, completion, null) { block -> block(); true })
        assertTrue(completion.state.value.completedKeys.isEmpty())
        assertEquals("cleared", completion.syncEntriesSnapshot().single().state)
    }

    @Test fun legacyBaselineAndSameMillisecondPriorityConverge() = runBlocking {
        val persistence = MemoryPersistence()
        val key = AssignmentCompletionKey(AssignmentSource.CITEL, 10, 20)
        persistence.saved = setOf(key)
        val completion = AssignmentCompletionStore(persistence, nowMillis = { 3_000 })
        assertEquals(1L, completion.syncEntriesSnapshot().single().updatedAt)
        assertTrue(completion.mergeRemote(listOf(AssignmentCompletionSyncEntry(key, "cleared", 1L))))
        assertTrue(completion.state.value.completedKeys.isEmpty())
        assertTrue(completion.setCompleted(key, true))
        assertTrue(completion.mergeRemote(listOf(AssignmentCompletionSyncEntry(key, "cleared", 3_000L))))
        assertTrue(!completion.mergeRemote(listOf(AssignmentCompletionSyncEntry(key, "ignored", 3_000L))))
        assertTrue(completion.state.value.completedKeys.isEmpty())
        completion.close()
    }

    @Test fun dirtyKeysAreFilteredAndOnlyNewest2000OverridesAreUploaded() = runBlocking {
        val persistence = MemoryPersistence()
        persistence.savedSync = (1..2001).map {
            AssignmentCompletionSyncEntry(AssignmentCompletionKey(AssignmentSource.CITEL, 10, it), "ignored", it.toLong())
        } + AssignmentCompletionSyncEntry(AssignmentCompletionKey(AssignmentSource.CITEL, -1, 2002), "ignored", 9_000L)
        val completion = AssignmentCompletionStore(persistence)
        val positions = PlaybackPositionStore(cache, "fixture-account")
        positions.save("invalid key", 4)
        positions.save("playback:1:2", 5)
        val client = FakeClient()
        assertEquals(RemoteCall.Ok(Unit), syncRemoteUserState(client, config, completion, positions) { block -> block(); true })
        val sent = client.puts.single()
        assertEquals(2_000, sent.assignmentOverrides.size)
        assertEquals((2001 downTo 2).map(Int::toLong), sent.assignmentOverrides.map { it.updatedAt })
        assertEquals("playback:1:2", sent.playbackProgress.single().lessonKey)
        completion.close()
    }

    @Test fun maximumSizeOfBothResourcesIsSplitAcrossRequests() = runBlocking {
        val persistence = MemoryPersistence()
        val now = 1_800_000_000_000L
        persistence.savedSync = List(2000) {
            AssignmentCompletionSyncEntry(AssignmentCompletionKey(AssignmentSource.COURSE_PLATFORM, 1_000_000_000, 800_000_000 + it), "completed", now + it)
        }
        val completion = AssignmentCompletionStore(persistence)
        val positions = PlaybackPositionStore(cache, "fixture-account")
        positions.mergeRemote(List(500) {
            team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackProgressEntry(
                "p".repeat(124) + it.toString().padStart(4, '0'), 100_000, 200_000, now + it,
            )
        })
        val client = FakeClient()
        assertEquals(RemoteCall.Ok(Unit), syncRemoteUserState(client, config, completion, positions) { block -> block(); true })
        assertEquals(2, client.puts.size)
        assertEquals(2_000, client.puts.sumOf { it.assignmentOverrides.size })
        assertEquals(500, client.puts.sumOf { it.playbackProgress.size })
        assertTrue(client.puts.all { remoteJson.encodeToString(RemoteUserState.serializer(), it).length <= 256 * 1024 })
        completion.close()
    }

    @Test fun examOnlyDoesNotSyncAndAssignmentOnlyNeverUploadsOrAppliesPlayback() = runBlocking {
        val completion = AssignmentCompletionStore(MemoryPersistence())
        completion.setCompleted(AssignmentCompletionKey(AssignmentSource.CITEL, 1, 2), true)
        val positions = PlaybackPositionStore(cache, "fixture-account")
        positions.save("playback:1:2", 5)
        val client = FakeClient(RemoteUserState(playbackProgress = listOf(RemotePlaybackProgress("playback:1:3", 6, updatedAt = 100))))
        assertEquals(RemoteCall.Ok(Unit), syncRemoteUserState(client, config.copy(scopes = listOf("exams")), completion, positions) { block -> block(); true })
        assertTrue(client.puts.isEmpty())
        assertEquals(RemoteCall.Ok(Unit), syncRemoteUserState(client, config.copy(scopes = listOf("assignments")), completion, positions) { block -> block(); true })
        assertTrue(client.puts.single().playbackProgress.isEmpty())
        assertEquals(0, positions.load("playback:1:3"))
        completion.close()
    }

    @Test fun userStateTransportHandlesMissingEndpointsAndRequiresExplicitSchema() = runBlocking<Unit> {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        val response = java.util.concurrent.atomic.AtomicReference(404 to "Not found")
        server.createContext("/api/v1/device/user-state") { exchange ->
            val (status, text) = response.get()
            val bytes = text.encodeToByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        // Route the loopback transport through Ktor's test-facing URL hook, preserving the HTTPS configuration contract.
        val http = io.ktor.client.HttpClient {
            expectSuccess = false
            install(io.ktor.client.plugins.api.createClientPlugin("LoopbackHostForUserStateTest") {
                onRequest { request, _ ->
                    request.url.protocol = io.ktor.http.URLProtocol.HTTP
                    request.url.host = "127.0.0.1"
                    request.url.port = server.address.port
                }
            })
        }
        try {
            val api = KtorRemoteSiteClient("https://site.example", { "bjtud_fixture" }, client = http)
            for (status in listOf(404, 405)) {
                response.set(status to "Missing route")
                assertEquals("user_state_unsupported", assertIs<RemoteCall.Failure>(api.getUserState()).code)
            }
            for ((status, text) in listOf(
                426 to """{"error":{"code":"user_state_schema_mismatch","message":"upgrade"}}""",
                200 to """{"protocolVersion":1,"assignmentOverrides":[]}""",
                200 to """{"protocolVersion":1,"schemaVersion":2}""",
                200 to """{"protocolVersion":1,"schemaVersion":"1"}""",
            )) {
                response.set(status to text)
                val failure = assertIs<RemoteCall.Failure>(api.getUserState())
                assertEquals(RemoteErrorCode.USER_STATE_SCHEMA_MISMATCH, failure.code)
                assertEquals(RemoteFailureKind.CLIENT_ERROR, failure.kind)
            }
            response.set(200 to """{"protocolVersion":1,"schemaVersion":1}""")
            assertIs<RemoteCall.Ok<RemoteUserState>>(api.getUserState())
        } finally {
            http.close()
            server.stop(0)
        }
    }

    @Test fun olderSiteReturnsUnsupportedWithoutBreakingExistingSync() = runBlocking {
        val completion = AssignmentCompletionStore(MemoryPersistence())
        val client = FakeClient().apply { getFailure = RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "not_found", "接口不存在") }
        val result = syncRemoteUserState(client, config, completion, null) { block -> block(); true }
        val failure = assertIs<RemoteCall.Failure>(result)
        assertEquals("user_state_unsupported", failure.code)
        assertTrue(client.puts.isEmpty())
    }
}
