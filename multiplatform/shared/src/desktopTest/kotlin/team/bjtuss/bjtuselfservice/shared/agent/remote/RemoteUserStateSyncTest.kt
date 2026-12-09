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
        scopes = listOf(RemoteScope.ASSIGNMENTS.wire), consentAtEpochSeconds = 1,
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

    @Test fun olderSiteReturnsUnsupportedWithoutBreakingExistingSync() = runBlocking {
        val completion = AssignmentCompletionStore(MemoryPersistence())
        val client = FakeClient().apply { getFailure = RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "not_found", "接口不存在") }
        val result = syncRemoteUserState(client, config, completion, null) { block -> block(); true }
        val failure = assertIs<RemoteCall.Failure>(result)
        assertEquals("user_state_unsupported", failure.code)
        assertTrue(client.puts.isEmpty())
    }
}
