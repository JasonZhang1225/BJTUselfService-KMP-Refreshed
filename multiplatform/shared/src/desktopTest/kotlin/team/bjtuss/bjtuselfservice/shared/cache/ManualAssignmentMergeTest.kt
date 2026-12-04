package team.bjtuss.bjtuselfservice.shared.cache

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteManualAssignmentPut
import team.bjtuss.bjtuselfservice.shared.agent.remote.remoteJson
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.domain.change.DataChangeKind
import team.bjtuss.bjtuselfservice.shared.domain.home.toHomeChangeRecord
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import kotlinx.serialization.json.jsonObject

class ManualAssignmentMergeTest {
    private val account = "fixture-account"
    private val item = remoteJson.decodeFromJsonElement(RemoteManualAssignmentPut.serializer(),
        remoteJson.parseToJsonElement(File("../remote-site-template/fixtures/manual-assignments-v1.json").readText())
            .jsonObject.getValue("put")).item

    @Test
    fun localCasAndFastForwardKeepIdAndApplyTombstone() = withStore { store ->
        assertEquals(DataChangeKind.ADDED, store.mergeRemoteManualAssignments(account, listOf(item)).single().toHomeChangeRecord().kind)
        val next = edit(item, "remote_rev_02", "云端项目")
        assertEquals(DataChangeKind.MODIFIED, store.mergeRemoteManualAssignments(account, listOf(next)).single().toHomeChangeRecord().kind)
        assertEquals(listOf(next), store.manualAssignments(account))
        assertNull(store.saveManualAssignment(account, edit(item, "local_rev_002", "过期编辑"), item.revision))
        assertNull(store.deleteManualAssignment(account, item.id, item.revision, item.updatedAt + 2))
        val deleted = edit(next, "remote_rev_03", next.project).copy(deleted = true)
        val removal = store.mergeRemoteManualAssignments(account, listOf(deleted)).single().toHomeChangeRecord()
        assertEquals(DataChangeKind.DELETED, removal.kind)
        assertTrue(store.manualAssignments(account).isEmpty())
        assertEquals(deleted, store.manualAssignmentStates(account).single().item)
        assertTrue(store.mergeRemoteManualAssignments(account, listOf(deleted)).isEmpty())
    }

    @Test
    fun concurrentEditsPreserveBothAndRepeatedPullDoesNotClone() = withStore { store ->
        store.mergeRemoteManualAssignments(account, listOf(item))
        val local = edit(item, "local_rev_002", "本地项目")
        assertNotNull(store.saveManualAssignment(account, local, item.revision))
        assertTrue(store.mergeRemoteManualAssignments(account, listOf(item)).isEmpty(), "基线不应覆盖本地待同步的编辑")
        val remote = edit(item, "remote_rev_02", "云端项目")
        val events = store.mergeRemoteManualAssignments(account, listOf(remote))
        assertEquals(2, events.size)
        assertTrue(events.all { it.conflictWithId == item.id })
        val versions = store.manualAssignments(account).associateBy { it.title }
        val localCopy = versions.getValue("阅读笔记 -1")
        assertEquals("本地项目", localCopy.project)
        assertTrue(localCopy.id != item.id)
        assertEquals("云端项目", versions.getValue("阅读笔记 -2").project)
        val canonical = store.manualAssignmentStates(account).single { it.item.id == item.id }
        assertEquals(remote, canonical.item)
        assertEquals(remote.revision, canonical.baseRevision)
        assertTrue(store.mergeRemoteManualAssignments(account, listOf(remote)).isEmpty())
        assertEquals(versions, store.manualAssignments(account).associateBy { it.title })
        assertTrue(store.manualAssignments("other-account").isEmpty())

        val advanced = edit(remote, "remote_rev_03", "继续编辑")
        assertEquals(1, store.mergeRemoteManualAssignments(account, listOf(advanced)).size)
        assertEquals("继续编辑", store.manualAssignments(account).single { it.title == "阅读笔记 -2" }.project)
        assertEquals(localCopy, store.manualAssignments(account).single { it.title == "阅读笔记 -1" })
    }

    @Test
    fun collisionWithExistingSuffixesKeepsAllTitles() = withStore { store ->
        store.saveManualAssignment(account, item.copy(id = "other_manual_01", title = "阅读笔记 -1"), null)
        store.saveManualAssignment(account, item, null)
        // No shared baseline: two independent creations with the same ID are preserved.
        store.mergeRemoteManualAssignments(account, listOf(edit(item, "remote_rev_02", "另一份")))
        assertEquals(setOf("阅读笔记 -1", "阅读笔记 -2", "阅读笔记 -3"), store.manualAssignments(account).map { it.title }.toSet())
    }

    @Test
    fun deleteVsEditRetainsTombstoneAndOnlyOneLiveCopyInBothDirections() = withStore { store ->
        val remoteDelete = edit(item, "remote_delete", item.project).copy(deleted = true)
        val other = item.copy(id = "another_manual_id")
        store.mergeRemoteManualAssignments(account, listOf(item, other))
        store.saveManualAssignment(account, edit(item, "local_rev_002", "本地修改"), item.revision)
        assertNotNull(store.deleteManualAssignment(account, other.id, other.revision, other.updatedAt + 1))
        val incoming = listOf(remoteDelete, edit(other, "remote_rev_02", "云端修改"))
        val events = store.mergeRemoteManualAssignments(account, incoming)
        assertEquals(2, events.count { it.conflictWithId != null })
        assertEquals(setOf("本地修改", "云端修改"), store.manualAssignments(account).map { it.project }.toSet())
        assertEquals(setOf("阅读笔记 -1", "阅读笔记 -2"), store.manualAssignments(account).map { it.title }.toSet())
        assertTrue(store.manualAssignmentStates(account).filter { it.item.id in setOf(item.id, other.id) }.all { it.item.deleted })
        assertTrue(store.mergeRemoteManualAssignments(account, incoming).isEmpty())
        assertNull(store.saveManualAssignment(account, item.copy(revision = "resurrect_01"), remoteDelete.revision))
    }

    @Test
    fun malformedResourceDoesNotPartiallyChangeAccount() = withStore { store ->
        assertFailsWith<IllegalArgumentException> {
            store.mergeRemoteManualAssignments(account, listOf(item, edit(item, "remote_rev_02", "另一份")))
        }
        assertTrue(store.manualAssignmentStates(account).isEmpty())
    }

    private fun edit(value: ManualAssignment, revision: String, project: String) =
        value.copy(revision = revision, project = project, updatedAt = value.updatedAt + 1)

    private fun withStore(block: (CacheStore) -> Unit) {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver)
        val store = CacheStore(driver, JvmAesCacheValueProtector(ByteArray(32) { 7 }))
        try { block(store) } finally { store.close() }
    }
}
