package team.bjtuss.bjtuselfservice.shared.agent.remote

import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlin.test.assertIs
import team.bjtuss.bjtuselfservice.shared.runtime.AccountWork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.time.Instant
import team.bjtuss.bjtuselfservice.shared.agent.loadAgentSnapshot
import team.bjtuss.bjtuselfservice.shared.auth.StudentProfile
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.cache.JvmAesCacheValueProtector
import team.bjtuss.bjtuselfservice.shared.cache.openDesktopCacheStore
import team.bjtuss.bjtuselfservice.shared.feature.citel.CitelCachedProblem
import team.bjtuss.bjtuselfservice.shared.feature.citel.CitelProblem
import team.bjtuss.bjtuselfservice.shared.feature.citel.CitelProblemCase
import team.bjtuss.bjtuselfservice.shared.feature.citel.CitelTask
import team.bjtuss.bjtuselfservice.shared.feature.citel.saveCitelProblem
import team.bjtuss.bjtuselfservice.shared.sync.RefreshSource

private class MemorySecrets : RemoteSecretStore {
    var token: String? = null
    var access: String? = null
    override suspend fun loadDeviceToken() = token
    override suspend fun saveDeviceToken(token: String) { this.token = token }
    override suspend fun loadPlatformAccess() = access
    override suspend fun savePlatformAccess(value: String?) { access = value }
    override suspend fun clear() { token = null; access = null }
}

class RemoteAgentControllerTest {
    private val directory: File = Files.createTempDirectory("remote-controller").toFile()
    private val cache = openDesktopCacheStore(directory, JvmAesCacheValueProtector(ByteArray(32) { (it * 3).toByte() })).store
    private val secrets = MemorySecrets()
    private val client = FakeSiteClient()
    private val executor = FakeExecutor()
    private var requestedSite: String? = null
    private val controller = RemoteAgentController(RemoteAgentStore(cache), secrets, executor,
        CoroutineScope(SupervisorJob() + Dispatchers.Default), clock = { 1_800_000_000L }, clientFactory = { url -> requestedSite = url; client })

    @AfterTest
    fun cleanUp() {
        controller.close()
        cache.close()
        directory.deleteRecursively()
    }

    @Test
    fun pairingSendsSiteSpecificAccountDigestAndReportsMismatch() = runBlocking {
        val info = pairingFixture("https://site.example", "ABCD2345", "fixture-access")
        assertNull(controller.pair(info, setOf(RemoteScope.EXAMS), consent = true))
        val first = requireNotNull(client.lastPair)
        assertEquals(listOf("exams"), first.scopes)
        assertEquals(remoteSchoolAccountHash("https://site.example", executor.account!!), first.schoolAccountHash)
        assertEquals(64, first.schoolAccountHash.length)
        assertFalse(first.schoolAccountHash == remoteSchoolAccountHash("https://other.example", executor.account!!))
        val previous = controller.config.value
        executor.account = "20990002"
        client.pairResponse = RemoteCall.Failure(RemoteFailureKind.CONFLICT, "school_account_mismatch")
        val rejectedInfo = pairingFixture("https://site.example", "ABCD2345", "rejected-access")
        assertTrue(controller.pair(rejectedInfo, setOf(RemoteScope.PLAYBACK), consent = true)!!.contains("另一学校账号"))
        assertEquals("fixture-access", secrets.access)
        assertFalse(first.schoolAccountHash == client.lastPair!!.schoolAccountHash)
        assertEquals(previous, controller.config.value)
    }

    @Test
    fun lightRequestsDebounceFromLastEditAndPlaybackFlushPreemptsDelay() {
        val dispatcher = RunnerTestDispatcher()
        val owner = SupervisorJob()
        val fake = FakeExecutor()
        val store = RemoteAgentStore(cache)
        store.saveConfig(RemoteAgentConfig(scopes = listOf("playback")))
        val remote = RemoteAgentController(store, secrets, fake, CoroutineScope(owner + dispatcher),
            clock = { 1_800_000_000L + dispatcher.currentTimeMillis / 1000 }, clientFactory = { client })
        try {
            remote.requestLightSync()
            dispatcher.runCurrent()
            dispatcher.advanceTimeBy(2_000)
            remote.requestLightSync()
            dispatcher.runCurrent()
            dispatcher.advanceTimeBy(2_499)
            assertEquals(0, fake.accountWorkReads.get())
            dispatcher.advanceTimeBy(1)
            assertEquals(1, fake.accountWorkReads.get())

            remote.requestLightSync()
            dispatcher.runCurrent()
            remote.requestPlaybackSync(force = true)
            dispatcher.runCurrent()
            assertEquals(2, fake.accountWorkReads.get())
            dispatcher.advanceTimeBy(2_500)
            assertEquals(2, fake.accountWorkReads.get())

            remote.requestLightSync()
            remote.close()
            remote.requestPlaybackSync(force = true)
            dispatcher.advanceTimeBy(2_500)
            assertEquals(2, fake.accountWorkReads.get())
        } finally {
            remote.close()
            owner.cancel()
            dispatcher.runCurrent()
        }
    }

    @Test
    fun cleanupCancelsAndJoinsLightSync() = runBlocking<Unit> {
        assertNull(controller.pair(pairingFixture("https://site.example", "ABCD2345", "fixture-access"), RemoteScope.DEFAULT, true))
        executor.completionStore = team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionStore(cache, executor.account!!)
        client.userStateEntered = CompletableDeferred()
        client.userStateGate = CompletableDeferred()
        controller.requestLightSync(delayMillis = 0)
        kotlinx.coroutines.withTimeout(5_000) { client.userStateEntered!!.await() }
        kotlinx.coroutines.withTimeout(5_000) { controller.stopCleanupWork() }
        controller.requestLightSync(delayMillis = 0)
        assertEquals(1, client.userStateGets.get())
        assertTrue(client.userStatePuts.isEmpty())
        executor.completionStore?.close()
    }

    @Test
    fun stoppedAccountCannotSaveALatePairingTokenAndNewLoginCanPair() = runBlocking<Unit> {
        val old = AccountWork()
        val fresh = AccountWork()
        executor.work = old
        client.pairEntered = CompletableDeferred()
        client.pairGate = CompletableDeferred()
        val pending = async(Dispatchers.Default) { runCatching {
            controller.pair(pairingFixture("https://site.example", "ABCD2345", "fixture-access"), RemoteScope.DEFAULT, consent = true)
        }.exceptionOrNull() }
        try {
            client.pairEntered!!.await()
            old.stop()
            val stopped = async { old.join() }
            cache.clearAll()
            cache.putSetting("fixture-new-login", "preserved")
            assertFalse(stopped.isCompleted)
            client.pairGate!!.complete(Unit)
            stopped.await()
            assertIs<CancellationException>(pending.await())
            assertNull(secrets.token)
            assertFalse(controller.config.value.runnable)
            assertEquals("preserved", cache.setting("fixture-new-login"))
            executor.work = fresh
            client.pairGate = null
            assertNull(controller.pair(pairingFixture("https://site.example", "ABCD2345", "fixture-access"), RemoteScope.DEFAULT, consent = true))
            assertTrue(controller.config.value.runnable)
        } finally { client.pairGate?.complete(Unit); old.stop(); fresh.stop(); old.join(); fresh.join(); pending.join() }
    }

    @Test
    fun reportFromRetiredSessionCannotUploadThroughSameAccountNewSession() = runBlocking<Unit> {
        val old = AccountWork()
        val fresh = AccountWork()
        executor.work = fresh
        try {
            assertNull(controller.pair(pairingFixture("https://site.example", "ABCD2345", "fixture-access"), RemoteScope.DEFAULT, consent = true))
            val report = executor.refreshAll(remote = false)!!.copy(origin = team.bjtuss.bjtuselfservice.shared.sync.RefreshOrigin.APP)
            old.stop()
            controller.uploadOwnedReport(old, report)
            assertTrue(client.snapshots.isEmpty())
            controller.uploadOwnedReport(fresh, report)
            assertEquals(1, client.snapshots.size)
        } finally { old.stop(); fresh.stop(); old.join(); fresh.join() }
    }

    @Test
    fun pairingRequiresHttpsCodeConsentAndLogin() = runBlocking {
        assertNotNull(controller.pair("ABCD2345", RemoteScope.DEFAULT, consent = true))
        assertNotNull(controller.pair(pairingFixture("http://site.example", "ABCD2345", "fixture-access"), RemoteScope.DEFAULT, consent = true))
        assertNotNull(controller.pair(pairingFixture("https://site.example", "abc", "fixture-access"), RemoteScope.DEFAULT, consent = true))
        assertNotNull(controller.pair(pairingFixture("https://site.example", "ABCD2345", "fixture-access"), RemoteScope.DEFAULT, consent = false))
        executor.account = null
        assertTrue(controller.pair(pairingFixture("https://site.example", "ABCD2345", "fixture-access"), RemoteScope.DEFAULT, consent = true)!!.contains("登录"))
        assertNull(client.lastPair, "校验失败时不联系 Site")
        assertNull(secrets.token)
    }

    @Test
    fun successfulPairingStoresTokenOnlyInSecretsAndEnables() = runBlocking {
        assertNull(controller.pair(pairingFixture("https://site.example/", "ABCD2345", "platform-secret"), RemoteScope.DEFAULT, consent = true))
        val request = client.lastPair!!
        assertEquals("ABCD2345", request.pairingCode)
        assertTrue(request.accountBindingId.startsWith("bind_"))
        assertFalse("20990001" in request.accountBindingId, "绑定标识不含学号")
        assertEquals("bjtud_testtokentesttokentesttoken", secrets.token)
        assertEquals("platform-secret", secrets.access)
        val config = controller.config.value
        assertTrue(config.runnable)
        assertEquals("https://site.example", config.siteUrl)
        assertEquals("20990001", config.accountScope)
        val persisted = RemoteAgentStore(cache).loadConfig().toString()
        assertFalse("bjtud_" in persisted, "令牌不写进普通设置")
        assertTrue(controller.keepRunningInBackground)
    }

    @Test
    fun ownerCopiedPairingInformationConfiguresPlatformAccessInTheActualPairFlow() = runBlocking {
        val info = REMOTE_PAIRING_INFO_PREFIX + """{"siteUrl":"https://site.example/","pairingCode":"ABCD2345","platformAccess":"fixture-platform-access","expiresAt":1800000600}"""
        assertNull(controller.pair(info, RemoteScope.DEFAULT, consent = true))
        assertEquals("https://site.example", requestedSite, "无需另填地址，直接使用长码中的 Site")
        assertEquals("ABCD2345", client.lastPair!!.pairingCode)
        assertEquals("fixture-platform-access", secrets.access)
        assertFalse(RemoteAgentStore(cache).loadConfig().toString().contains("fixture-platform-access"))
    }

    @Test
    fun turningOffBackgroundSyncStopsTimersButKeepsRefreshUploads() = runBlocking {
        assertNull(controller.pair(pairingFixture("https://site.example", "ABCD2345", "fixture-access"), RemoteScope.DEFAULT, consent = true))
        controller.setBackgroundSync(false)
        assertFalse(RemoteAgentStore(cache).loadConfig().backgroundSync, "设置持久化")
        assertFalse(controller.keepRunningInBackground, "不定时同步时关闭窗口不必常驻")
        controller.start()
        kotlinx.coroutines.delay(300)
        assertEquals(0, client.polls.get(), "不检查手机请求")
        assertTrue(client.snapshots.isEmpty(), "没有定时上传")
        val report = team.bjtuss.bjtuselfservice.shared.sync.RefreshReport("20990001",
            team.bjtuss.bjtuselfservice.shared.sync.RefreshOrigin.APP, 10, 20, emptyList())
        kotlin.test.assertIs<RemoteUploadOutcome.Uploaded>(controller.uploadAfterRefresh(report))
        assertEquals(1, client.snapshots.size)
        assertTrue(controller.uploadNow().startsWith("已上传"), "手动同步照常可用")
    }

    @Test
    fun scopesIntervalsAndUnpair() = runBlocking {
        controller.pair(pairingFixture("https://site.example", "ABCD2345", "fixture-access"), RemoteScope.DEFAULT, consent = true)
        assertNull(controller.setScopes(setOf(RemoteScope.SCHEDULE, RemoteScope.GRADES)))
        assertEquals(listOf("schedule", "grades"), client.scopeUpdates.last())
        assertNotNull(controller.setScopes(emptySet()))
        val effective = controller.setIntervals(10, 0)
        assertEquals(60, effective.uploadIntervalSeconds)
        assertEquals(1, effective.pollIntervalSeconds)
        assertTrue(controller.unpair())
        assertNull(secrets.token)
        assertFalse(controller.config.value.paired)
        assertEquals(60, controller.config.value.uploadIntervalSeconds, "解除绑定保留间隔偏好")
        assertFalse(controller.keepRunningInBackground)
    }

    @Test
    fun snapshotIncludesCachedCitelStatementsWithoutASeparateAssignmentDetail() {
        val account = "20990001"
        val citelUsername = "citel-fixture"
        val tasks = listOf(41, 42).map { id ->
            CitelTask(id, 1, "示例课程", "编程题 $id", "https://citel.bjtu.edu.cn/mlsv3/mod/programming/view.php?id=$id", true)
        }
        cache.savePreferences(AppPreferences(citelEnabled = true))
        cache.putMetadata(account, "citel.username", citelUsername)
        cache.putMetadata(account, "citel.tasks", Json.encodeToString(tasks))
        val instant = Instant.fromEpochSeconds(1_792_540_800)
        val publicCase = CitelProblemCase(1, "公开样例", input = "fixture input", expected = "fixture output")
        val privateCase = CitelProblemCase(2, "fixture private", public = false)
        val problem = CitelProblem("示例", "", "<p>题面已在本机缓存</p>", listOf(publicCase),
            cases = listOf(publicCase, privateCase), withResults = true)
        cache.saveCitelProblem(account, CitelCachedProblem(citelUsername, 41, instant.epochSeconds, problem))
        cache.saveCitelProblem(account, CitelCachedProblem("other-citel-user", 42, instant.epochSeconds, problem))

        val snapshot = loadAgentSnapshot(cache, account, LocalDate(2026, 10, 21))
        val remote = buildRemoteSnapshotContent(snapshot, setOf(RemoteScope.ASSIGNMENTS), emptyMap(), { null }, instant)
        val items = remote.data.getValue("assignments").jsonObject.getValue("items").jsonArray.associateBy {
            it.jsonObject.getValue("id").jsonPrimitive.content
        }
        val statement = items.getValue("citel:41").jsonObject.getValue("content").jsonPrimitive.content
        assertTrue("题面已在本机缓存" in statement)
        assertTrue("fixture input" in statement)
        assertFalse("fixture private" in statement)
        assertNull(items.getValue("citel:42").jsonObject["content"], "不上传其他 CITEL 账号的缓存")
    }

    @Test
    fun unpairResetsInMemoryUploadHistoryAsWellAsStoredAccountResults() = runBlocking {
        assertNull(controller.pair(pairingFixture("https://site.example", "ABCD2345", "fixture-access"), RemoteScope.DEFAULT, consent = true))
        assertTrue(controller.uploadNow().startsWith("已上传"))
        assertNotNull(controller.runner.status.value.lastUploadAt)
        assertTrue(controller.unpair())
        assertNull(controller.runner.status.value.lastUploadAt)
        assertNull(controller.runner.status.value.lastRefreshAt)
        assertEquals(0L, controller.runner.status.value.lastSequence)
        assertTrue(RemoteAgentStore(cache).loadResults().isEmpty())
        assertEquals(team.bjtuss.bjtuselfservice.shared.cleanup.CleanupOperation.REMOTE_UNPAIR, controller.cleanupReport.value!!.request.operation)
    }

    @Test
    fun lightSyncPushesIgnoreWithoutUploadingASchoolSnapshot() = runBlocking {
        val work = AccountWork()
        executor.work = work
        val completion = team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionStore(cache, "20990001")
        executor.completionStore = completion
        try {
            assertNull(controller.pair(pairingFixture("https://site.example", "ABCD2345", "fixture-access"), RemoteScope.DEFAULT, consent = true))
            assertTrue(completion.setCompleted(
                team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionKey(
                    team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentSource.COURSE_PLATFORM, 10, 20,
                ), true,
            ))
            controller.requestLightSync(delayMillis = 0)
            kotlinx.coroutines.withTimeout(5_000) {
                while (client.userStatePuts.isEmpty()) kotlinx.coroutines.delay(10)
            }
            assertTrue(client.snapshots.isEmpty(), "轻量同步不生成学校快照")
            val sent = client.userStatePuts.last().assignmentOverrides.single()
            assertEquals("course_platform:10:20", sent.assignmentKey)
            assertEquals("ignored", sent.state)
        } finally {
            completion.close()
            executor.completionStore = null
            work.stop()
            work.join()
        }
    }

    @Test
    fun rapidLightSyncRequestsAreDebouncedAndCoalesced() = runBlocking {
        val work = AccountWork()
        executor.work = work
        val completion = team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionStore(cache, "20990001")
        executor.completionStore = completion
        try {
            assertNull(controller.pair(pairingFixture("https://site.example", "ABCD2345", "fixture-access"), RemoteScope.DEFAULT, consent = true))
            repeat(5) { controller.requestLightSync(delayMillis = 250) }
            kotlinx.coroutines.delay(100)
            assertEquals(0, client.userStateGets.get(), "防抖窗口内不发请求")
            kotlinx.coroutines.withTimeout(5_000) {
                while (client.userStateGets.get() == 0) kotlinx.coroutines.delay(10)
            }
            kotlinx.coroutines.delay(300)
            assertTrue(client.userStateGets.get() <= 2, "连续请求最多补一次，不逐个发送")
        } finally {
            completion.close()
            executor.completionStore = null
            work.stop()
            work.join()
        }
    }

    @Test
    fun snapshotContentFollowsScopesAndCarriesRealSyncTimes() {
        cache.saveCachedProfile(StudentProfile("测试同学", "20990001", "本科生", "测试学院"))
        val snapshot = loadAgentSnapshot(cache, "20990001", LocalDate(2026, 10, 21))
        val content = buildRemoteSnapshotContent(snapshot, setOf(RemoteScope.SCHEDULE, RemoteScope.MAIL),
            mapOf("courses" to RemoteSourceState("failed", 1, "network")),
            { source -> if (source == RefreshSource.COURSES) 1_700_000_000 else null },
            Instant.fromEpochSeconds(1_792_540_800))
        assertEquals(setOf("schedule", "mail"), content.data.keys, "只出现已授权范围")
        assertEquals(JsonArray(emptyList()), content.data.getValue("mail").jsonObject.getValue("items"), "没同步过邮箱时为空列表")
        assertEquals(RemoteSourceState("failed", 1_700_000_000, "network"), content.sources["courses"])
        assertEquals("not_refreshed", content.sources["mailUnread"]?.reason)
        assertNull(content.sources["grades"])
        assertFalse("20990001" in content.data.toString(), "快照不含学号")
    }
}
