package team.bjtuss.bjtuselfservice.shared.agent.remote

import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.JvmAesCacheValueProtector
import team.bjtuss.bjtuselfservice.shared.cache.openDesktopCacheStore
import team.bjtuss.bjtuselfservice.shared.data.home.CacheStoreHomeChangeFeedRepository
import team.bjtuss.bjtuselfservice.shared.domain.change.DataChangeKind
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeChangeDomain
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.sync.RefreshOrigin
import team.bjtuss.bjtuselfservice.shared.sync.RefreshReport
import team.bjtuss.bjtuselfservice.shared.sync.RefreshSource
import team.bjtuss.bjtuselfservice.shared.sync.RefreshSourceResult
import team.bjtuss.bjtuselfservice.shared.sync.RefreshStatus
import java.io.File

/** In-memory Site with the same revision CAS as `remote-site-template/src/core.js`. */
private class MemorySite : RemoteSiteClient {
    val items = linkedMapOf<String, ManualAssignment>()
    val puts = CopyOnWriteArrayList<RemoteManualAssignmentPut>()
    val deletes = CopyOnWriteArrayList<RemoteManualAssignmentDelete>()
    val bindings = CopyOnWriteArrayList<RemoteManualBinding>()
    val requests = CopyOnWriteArrayList<String>()
    var pullFailure: RemoteCall.Failure? = null
    var writeFailure: RemoteCall.Failure? = null
    /** When set, the next pull waits here: the caller changes the binding in the meantime. */
    var pullGate: CompletableDeferred<Unit>? = null
    var pullEntered: CompletableDeferred<Unit>? = null

    private fun list() = RemoteCall.Ok(RemoteManualAssignmentList(REMOTE_PROTOCOL_VERSION, REMOTE_MANUAL_ASSIGNMENT_SCHEMA_VERSION, items.values.toList()))

    override suspend fun getManualAssignments(binding: RemoteManualBinding?): RemoteCall<RemoteManualAssignmentList> {
        requests += "GET"
        bindings += requireNotNull(binding)
        pullEntered?.complete(Unit)
        pullGate?.await()
        return pullFailure ?: list()
    }

    override suspend fun putManualAssignment(binding: RemoteManualBinding, request: RemoteManualAssignmentPut): RemoteCall<ManualAssignment> {
        requests += "PUT"
        bindings += binding
        puts += request
        writeFailure?.let { return it }
        val current = items[request.item.id]
        if (current?.revision == request.item.revision) return RemoteCall.Ok(current)
        if ((current?.revision) != request.baseRevision || current?.deleted == true) return conflict()
        items[request.item.id] = request.item
        return RemoteCall.Ok(request.item)
    }

    override suspend fun deleteManualAssignment(binding: RemoteManualBinding, request: RemoteManualAssignmentDelete): RemoteCall<ManualAssignment> {
        requests += "DELETE"
        bindings += binding
        deletes += request
        writeFailure?.let { return it }
        val current = items[request.id]
        if (current?.revision == request.revision && current.deleted) return RemoteCall.Ok(current)
        if (current?.revision != request.baseRevision) return conflict()
        return RemoteCall.Ok(current.copy(deleted = true, revision = request.revision, updatedAt = current.updatedAt + 1).also { items[request.id] = it })
    }

    private fun conflict() = RemoteCall.Failure(RemoteFailureKind.CONFLICT, RemoteErrorCode.REVISION_CONFLICT, "手动作业修订已变化")

    override suspend fun pair(request: RemotePairRequest): RemoteCall<RemotePairResponse> = error("unused")
    override suspend fun putSnapshot(snapshot: RemoteSnapshot): RemoteCall<RemoteSnapshotAck> {
        requests += "SNAPSHOT"
        return RemoteCall.Ok(RemoteSnapshotAck(snapshot.snapshotId, snapshot.sequence, true, false))
    }
    override suspend fun putScopes(scopes: List<String>): RemoteCall<Unit> = RemoteCall.Ok(Unit)
    override suspend fun poll(pollIntervalSeconds: Int?): RemoteCall<RemotePollResponse> = RemoteCall.Ok(RemotePollResponse(1, 0))
    override suspend fun renewLease(requestId: String, leaseId: String, leaseSeconds: Int): RemoteCall<Unit> = RemoteCall.Ok(Unit)
    override suspend fun submitResult(requestId: String, result: RemoteTaskResult): RemoteCall<RemoteTaskResultAck> = error("unused")
}

private class Executor(var account: String?) : RemoteRefreshExecutor {
    var feed: CacheStoreHomeChangeFeedRepository? = null
    override fun currentAccountScope(): String? = account
    override fun manualAssignmentFeed() = feed
    override suspend fun refreshAll(remote: Boolean): RefreshReport? = RefreshReport(
        requireNotNull(account), RefreshOrigin.SCHEDULED, 10, 20,
        listOf(RefreshSourceResult(RefreshSource.COURSES, RefreshStatus.SUCCESS, fetchedAtEpochSeconds = 20)),
    )
    override suspend fun snapshotContent(scopes: Set<RemoteScope>, lastStates: Map<String, RemoteSourceState>): RemoteSnapshotContent =
        RemoteSnapshotContent(lastStates, JsonObject(scopes.associate { it.wire to JsonObject(emptyMap()) }))
}

class RemoteManualAssignmentSyncTest {
    private val directory: File = Files.createTempDirectory("manual-sync").toFile()
    private val cache: CacheStore = openDesktopCacheStore(directory, JvmAesCacheValueProtector(ByteArray(32) { 9 })).store
    private val account = "20990001"
    private val feed = CacheStoreHomeChangeFeedRepository(account, cache)
    private val site = MemorySite()
    private val executor = Executor(account).also { it.feed = feed }
    private val config = MutableStateFlow(
        RemoteAgentConfig(enabled = true, siteUrl = "https://site.example", deviceId = "dev_testDevice01",
            accountBindingId = "bind_testBinding01", accountScope = account, consentAtEpochSeconds = 1),
    )
    private val runner = RemoteAgentRunner(config, { site }, executor, RemoteAgentStore(cache), { 1_800_000_000L }, Random(7), secondMillis = 10)

    @AfterTest
    fun cleanUp() {
        cache.close()
        directory.deleteRecursively()
    }

    private fun manual(id: String, title: String, revision: String, deleted: Boolean = false) = ManualAssignment(
        id = id, courseId = 42, courseName = "虚构课程", title = title, project = "小组项目", dueEpoch = 1_792_944_000,
        createdAt = 1_792_540_800, updatedAt = 1_792_540_800, revision = revision, deleted = deleted,
    )

    private fun records() = feed.records.value.filter { it.domain == HomeChangeDomain.MANUAL_ASSIGNMENT }

    @Test
    fun localAddEditAndDeleteArePulledMergedThenUploadedAndRemoteChangesReachTheHomeFeed() = runBlocking<Unit> {
        site.items["manual_remote01"] = manual("manual_remote01", "另一台设备添加", "rev_remote_01")
        cache.saveManualAssignment(account, manual("manual_local01", "本地新增", "rev_local_01"), null)
        val outcome = runner.runUploadCycle(refreshFirst = false, remote = false)
        assertIs<RemoteUploadOutcome.Uploaded>(outcome)
        assertEquals(listOf("GET", "PUT"), site.requests.filter { it != "SNAPSHOT" })
        assertEquals(null, site.puts.single().baseRevision)
        assertEquals("本地新增", site.puts.single().item.title)
        assertEquals(site.items.keys, setOf("manual_local01", "manual_remote01"))
        // Both sides now share the Site's revision as the baseline.
        assertEquals(cache.manualAssignmentStates(account).associate { it.item.id to it.baseRevision },
            cache.manualAssignmentStates(account).associate { it.item.id to it.item.revision })
        assertEquals(setOf("本地新增", "另一台设备添加"), cache.manualAssignments(account).map { it.title }.toSet())
        val pulled = records().single()
        assertEquals(DataChangeKind.ADDED, pulled.kind)
        assertEquals("另一台设备添加", pulled.title)

        // Edit offline, then a normal cycle uploads only the edit.
        cache.saveManualAssignment(account, cache.manualAssignments(account).single { it.id == "manual_local01" }.copy(title = "本地修改", revision = "rev_local_02"), "rev_local_01")
        site.requests.clear()
        assertIs<RemoteUploadOutcome.Uploaded>(runner.runUploadCycle(refreshFirst = false, remote = false))
        assertEquals("rev_local_01", site.puts.last().baseRevision)
        assertEquals("本地修改", site.items.getValue("manual_local01").title)
        assertEquals(1, records().size)

        cache.deleteManualAssignment(account, "manual_local01", "rev_local_02", 1_800_000_100)
        site.requests.clear()
        assertIs<RemoteUploadOutcome.Uploaded>(runner.runUploadCycle(refreshFirst = false, remote = false))
        assertEquals("manual_local01", site.deletes.single().id)
        assertTrue(site.items.getValue("manual_local01").deleted)
        assertTrue(cache.manualAssignments(account).none { it.id == "manual_local01" })
        // Local edits and deletes are reported by the editor itself; sync only reports what arrived from other devices.
        assertEquals(1, records().size)
    }

    @Test
    fun divergedEditKeepsBothCopiesUploadsTheCopyAndRecordsAConflict() = runBlocking<Unit> {
        site.items["manual_shared1"] = manual("manual_shared1", "阅读笔记", "rev_base_01")
        assertIs<RemoteUploadOutcome.Uploaded>(runner.runUploadCycle(refreshFirst = false, remote = false))
        cache.saveManualAssignment(account, cache.manualAssignments(account).single().copy(project = "本地继续", revision = "rev_local_01"), "rev_base_01")
        // The other device edits the same baseline.
        site.items["manual_shared1"] = manual("manual_shared1", "阅读笔记", "rev_remote_02").copy(project = "云端继续")

        assertIs<RemoteUploadOutcome.Uploaded>(runner.runUploadCycle(refreshFirst = false, remote = false))
        val local = cache.manualAssignments(account)
        assertEquals(setOf("阅读笔记 -1", "阅读笔记 -2"), local.map { it.title }.toSet())
        assertEquals("云端继续", local.single { it.title == "阅读笔记 -2" }.project)
        assertEquals("本地继续", local.single { it.title == "阅读笔记 -1" }.project)
        // Only the copy is written; the cloud keeps the original id, revision and body.
        val copy = site.puts.single { it.baseRevision == null }
        assertEquals("阅读笔记 -1", copy.item.title)
        assertEquals("rev_remote_02", site.items.getValue("manual_shared1").revision)
        assertEquals("云端继续", site.items.getValue("manual_shared1").project)
        val conflicts = records().filter { it.fields.any { field -> field.label == "同步冲突" } }.map { it.title }.toSet()
        assertEquals(setOf("阅读笔记 -1", "阅读笔记 -2"), conflicts)
        // The same remote revision does not produce another copy.
        site.requests.clear()
        assertIs<RemoteUploadOutcome.Uploaded>(runner.runUploadCycle(refreshFirst = false, remote = false))
        assertEquals(1, site.puts.size)
        assertEquals(conflicts.size, records().count { it.fields.any { field -> field.label == "同步冲突" } })
    }

    @Test
    fun bindingSwitchedDuringPullRejectsTheLateResponse() = runBlocking<Unit> {
        site.items["manual_remote01"] = manual("manual_remote01", "迟到响应", "rev_remote_01")
        cache.saveManualAssignment(account, manual("manual_local01", "本地新增", "rev_local_01"), null)
        site.pullGate = CompletableDeferred()
        site.pullEntered = CompletableDeferred()
        val cycle = async(Dispatchers.Default) { runner.runUploadCycle(refreshFirst = false, remote = false) }
        site.pullEntered!!.await()
        runner.changeConfiguration { config.value = config.value.copy(accountBindingId = "bind_replaced01") }
        site.pullGate!!.complete(Unit)
        assertEquals(RemoteUploadOutcome.Skipped("configuration_changed"), cycle.await())
        assertTrue(site.puts.isEmpty(), "切换绑定后不上传本地改动")
        assertEquals(listOf("manual_local01"), cache.manualAssignments(account).map { it.id })
        assertNull(cache.manualAssignmentStates(account).single().baseRevision)
        assertTrue(records().isEmpty())
    }

    @Test
    fun disabledOrUnpairedSyncMakesNoRequestAndMissingSiteStorageAsksForAServerUpdate() = runBlocking<Unit> {
        config.value = config.value.copy(enabled = false)
        assertEquals(RemoteUploadOutcome.Skipped("disabled"), runner.runUploadCycle(refreshFirst = false, remote = false))
        config.value = config.value.copy(enabled = true, accountBindingId = null)
        assertEquals(RemoteUploadOutcome.Skipped("disabled"), runner.runUploadCycle(refreshFirst = false, remote = false))
        assertTrue(site.requests.isEmpty())

        config.value = config.value.copy(accountBindingId = "bind_testBinding01")
        site.pullFailure = RemoteCall.Failure(RemoteFailureKind.PROTOCOL_MISMATCH, MANUAL_ASSIGNMENT_UNSUPPORTED, "请更新服务端")
        val outcome = assertIs<RemoteUploadOutcome.Failed>(runner.runUploadCycle(refreshFirst = false, remote = false))
        assertTrue(RemoteAgentRunner.describe(outcome.failure).contains("请更新服务端"))
        assertEquals(1, site.requests.count { it == "SNAPSHOT" }, "旧 Site 仍收到 schema 2 快照")
        assertTrue(site.puts.isEmpty())
        assertEquals(RemotePhase.RUNNING, runner.status.value.phase)
        assertTrue(runner.status.value.lastError!!.contains("请更新服务端"))
    }

    @Test
    fun sitePinnedToAnotherAccountIsRefusedWithoutWriting() = runBlocking<Unit> {
        RemoteAgentStore(cache).pinSiteAccount("https://site.example", "other-account")
        cache.saveManualAssignment(account, manual("manual_local01", "本地新增", "rev_local_01"), null)
        val outcome = assertIs<RemoteUploadOutcome.Failed>(runner.runUploadCycle(refreshFirst = false, remote = false))
        assertEquals(RemoteErrorCode.BINDING_MISMATCH, outcome.failure.code)
        assertTrue(site.requests.none { it == "PUT" || it == "DELETE" })
        assertNull(cache.manualAssignmentStates(account).single().baseRevision)
    }

    @Test
    fun writeConflictRebasesOnceAndLostReplyIsRecoveredFromTheStagedUpload() = runBlocking<Unit> {
        site.items["manual_shared1"] = manual("manual_shared1", "阅读笔记", "rev_base_01")
        assertIs<RemoteUploadOutcome.Uploaded>(runner.runUploadCycle(refreshFirst = false, remote = false))
        cache.saveManualAssignment(account, cache.manualAssignments(account).single().copy(title = "本地改", revision = "rev_local_01"), "rev_base_01")
        site.writeFailure = RemoteCall.Failure(RemoteFailureKind.NETWORK, "network", "无法连接 Site")
        val lost = assertIs<RemoteUploadOutcome.Failed>(runner.runUploadCycle(refreshFirst = false, remote = false))
        assertEquals(RemoteFailureKind.NETWORK, lost.failure.kind, "网络失败保留原错误类别")
        assertEquals("rev_base_01", cache.manualAssignmentStates(account).single().baseRevision, "未确认的写入仍是待同步")
        // The reply was lost but the Site stored it: the next pull must not fork our own write.
        site.items["manual_shared1"] = manual("manual_shared1", "本地改", "rev_local_01")
        site.writeFailure = null
        assertIs<RemoteUploadOutcome.Uploaded>(runner.runUploadCycle(refreshFirst = false, remote = false))
        assertEquals(listOf("本地改"), cache.manualAssignments(account).map { it.title })
        assertEquals("rev_local_01", cache.manualAssignmentStates(account).single().baseRevision)
        assertEquals(1, site.puts.size)
    }

    @Test
    fun delayedAcknowledgementCannotClearNewerStagedUpload() {
        val first = manual("manual_staged1", "First", "revision_first")
        val second = first.copy(title = "Second", revision = "revision_second")
        cache.saveManualAssignment(account, first, null)
        val oldUpload = team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignmentUpload(first, null)
        assertTrue(cache.stageManualAssignmentUpload(account, oldUpload))
        cache.saveManualAssignment(account, second, first.revision)
        val newUpload = oldUpload.copy(item = second)
        assertTrue(cache.stageManualAssignmentUpload(account, newUpload))
        cache.ackManualAssignmentUpload(account, oldUpload, first)
        assertEquals(newUpload, remoteJson.decodeFromString<team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignmentUpload>(
            requireNotNull(cache.metadata(account, "manual_sync_upload_v1"))))
        cache.ackManualAssignmentUpload(account, newUpload, second)
        assertNull(cache.metadata(account, "manual_sync_upload_v1"))
        assertEquals(second.revision, cache.manualAssignmentStates(account).single().baseRevision)
    }

    @Test
    fun completionRoundTripsAndConcurrentEditPreservesTheCompletedCopy() = runBlocking<Unit> {
        val original = manual("manual_shared1", "阅读笔记", "rev_base_01")
        site.items[original.id] = original
        assertIs<RemoteUploadOutcome.Uploaded>(runner.runUploadCycle(refreshFirst = false, remote = false))
        val completed = original.copy(completed = true, revision = "rev_done_01")
        cache.saveManualAssignment(account, completed, original.revision)
        assertIs<RemoteUploadOutcome.Uploaded>(runner.runUploadCycle(refreshFirst = false, remote = false))
        assertEquals(completed, site.items.getValue(original.id))
        assertEquals(completed.revision, cache.manualAssignmentStates(account).single().baseRevision)

        val reopened = completed.copy(completed = false, revision = "rev_open_01")
        site.items[original.id] = reopened
        assertIs<RemoteUploadOutcome.Uploaded>(runner.runUploadCycle(refreshFirst = false, remote = false))
        assertEquals(reopened, cache.manualAssignments(account).single())
        assertEquals("未完成", records().last().visibleFields().single().after)

        cache.saveManualAssignment(account, reopened.copy(completed = true, revision = "rev_done_02"), reopened.revision)
        val otherEdit = reopened.copy(project = "另一个设备的正文", revision = "rev_edit_01")
        site.items[original.id] = otherEdit
        assertIs<RemoteUploadOutcome.Uploaded>(runner.runUploadCycle(refreshFirst = false, remote = false))
        assertEquals(otherEdit, site.items.getValue(original.id))
        assertEquals(1, site.items.values.count { it.completed && it.id != original.id })
        assertEquals(1, cache.manualAssignments(account).count { it.completed && it.id != original.id })
        assertIs<RemoteUploadOutcome.Uploaded>(runner.runUploadCycle(refreshFirst = false, remote = false))
        assertEquals(2, site.items.size)
    }

    @Test
    fun deviceWriteRequestsShareTheFixtureContract() {
        val fixture = Json.parseToJsonElement(File("../remote-site-template/fixtures/manual-assignments-v2.json").readText()).jsonObject
        fun text(obj: JsonObject, key: String) = obj.getValue(key).jsonPrimitive.content
        val reference = fixture.getValue("put").jsonObject
        val put = remoteJson.encodeToJsonElement(RemoteManualAssignmentPut.serializer(), RemoteManualAssignmentPut(
            baseRevision = null, item = remoteJson.decodeFromJsonElement(ManualAssignment.serializer(), reference.getValue("item")))).jsonObject
        assertEquals(reference, put)
        val delete = fixture.getValue("delete").jsonObject
        assertEquals(delete, remoteJson.encodeToJsonElement(RemoteManualAssignmentDelete.serializer(), RemoteManualAssignmentDelete(
            id = text(delete, "id"), baseRevision = text(delete, "baseRevision"), revision = text(delete, "revision"))).jsonObject)
        val device = fixture.getValue("device").jsonObject
        // 「其他」作业（courseId = -1、空课程名）必须两端无损往返：Site 已接受，Kotlin 模型也必须能解码并原样回写。
        val devicePut = device.getValue("put").jsonObject
        val deviceItem = remoteJson.decodeFromJsonElement(ManualAssignment.serializer(), devicePut.getValue("item"))
        assertTrue(deviceItem.completed)
        assertEquals(-1, deviceItem.courseId)
        assertEquals("", deviceItem.courseName)
        assertEquals(devicePut, remoteJson.encodeToJsonElement(RemoteManualAssignmentPut.serializer(), RemoteManualAssignmentPut(
            baseRevision = null, item = deviceItem)).jsonObject)
        val deviceDelete = device.getValue("delete").jsonObject
        assertEquals(deviceDelete, remoteJson.encodeToJsonElement(RemoteManualAssignmentDelete.serializer(), RemoteManualAssignmentDelete(
            id = text(deviceDelete, "id"), baseRevision = text(deviceDelete, "baseRevision"), revision = text(deviceDelete, "revision"))).jsonObject)
        val binding = device.getValue("binding").jsonObject
        assertEquals("bind_exampleAccount01", text(binding, "accountBindingId"))
        assertEquals("1", text(binding, "scopesRevision"))
        // Both are non-secret admission headers; the Site rejects a request from a replaced binding or scope generation.
        val template = File("../remote-site-template/src/index.js").readText()
        listOf("x-bjtu-account-binding", "x-bjtu-scopes-revision").forEach { assertTrue("\"$it\"" in template, "Site 模板未校验 $it") }
    }
}
