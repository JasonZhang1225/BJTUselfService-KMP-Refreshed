package team.bjtuss.bjtuselfservice.windows

import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64 as JavaBase64
import java.util.concurrent.TimeUnit
import java.util.prefs.Preferences
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteCall
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteFailureKind
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteManualAssignmentPut
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedEnvelope
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedManualAssignmentSnapshot
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedManualAssignmentOutcome
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedManualAssignmentSync
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedPersonalSyncClient
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedPersonalSyncSnapshot
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedRecordKey
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedRecordWriteRequest
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.EncryptedStoredRecord
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.PERSONAL_SYNC_DEFAULT_RESOURCE
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.PersonalSyncCipher
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.PersonalSyncErrorCode
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.PersonalSyncKey
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.PersonalSyncKeyStoreException
import team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted.PersonalSyncPayloadPolicy
import team.bjtuss.bjtuselfservice.shared.agent.remote.remoteJson
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment

private const val WIN_ACCOUNT_BINDING = "bind_fixture0001"
private const val WIN_OTHER_BINDING = "bind_fixture9999"
private const val WIN_THIRD_BINDING = "bind_fixture0003"
private const val WIN_FOURTH_BINDING = "bind_fixture0004"
private val WINDOWS_WRITE_ID_PATTERN = Regex("^[A-Za-z0-9_-]{16,64}$")
private val URL_SAFE_BASE64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

private fun winFixtureManual(
    id: String = "manual_fixture01",
    title: String = "虚构手动作业：线性代数阅读笔记",
    revision: String = "rev_fixture_01",
    project: String = "虚构正文：这是只应由持有密钥的设备解密的个人说明",
    courseName: String = "虚构课程·线性代数实验班",
    completed: Boolean = false,
    deleted: Boolean = false,
): ManualAssignment = ManualAssignment(
    id = id,
    courseId = 4242,
    courseName = courseName,
    title = title,
    project = project,
    dueEpoch = 1_792_944_000,
    createdAt = 1_792_540_800,
    updatedAt = 1_792_540_800,
    revision = revision,
    deleted = deleted,
    completed = completed,
)

private fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray())
        .joinToString("") { byte -> byte.toUByte().toString(16).padStart(2, '0') }

private fun hex(bytes: ByteArray): String =
    bytes.joinToString("") { byte -> byte.toUByte().toString(16).padStart(2, '0') }

private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean {
    if (needle.isEmpty()) return true
    for (start in 0..haystack.size - needle.size) {
        var matches = true
        for (index in needle.indices) {
            if (haystack[start + index] != needle[index]) {
                matches = false
                break
            }
        }
        if (matches) return true
    }
    return false
}

private fun tamperBase64(encoded: String): String {
    val index = encoded.indexOfFirst { it != 'A' }
    return if (index >= 0) {
        encoded.substring(0, index) + "A" + encoded.substring(index + 1)
    } else {
        "B" + encoded.substring(1)
    }
}

private fun JsonObject.intValue(key: String): Int = getValue(key).jsonPrimitive.int

private val sensitiveFieldNames = listOf(
    "\"title\"",
    "\"project\"",
    "\"courseName\"",
    "\"revision\"",
    "\"manualAssignments\"",
    "\"items\"",
)

private fun assertNoSensitiveText(haystack: String, values: List<String>, context: String) {
    values.forEach { marker ->
        assertFalse(haystack.contains(marker), "$context 泄漏明文: $marker")
    }
    sensitiveFieldNames.forEach { field ->
        assertFalse(haystack.contains(field), "$context 出现业务明文字段 $field")
    }
}

private class WindowsFixture {
    private val parentPath = "/team/bjtuss/bjtuselfservice/kmp"
    private val rootPath = "$parentPath/test-personal-sync-${System.nanoTime()}"
    val keyNodePath: String = "$rootPath/key"
    val pendingDirectory: File = Files.createTempDirectory("bjtu-personal-sync-pending-").toFile()

    fun keyStore(nodePath: String = keyNodePath) = WindowsDpapiPersonalSyncKeyStore(nodePath)

    fun pendingStore(directory: File = pendingDirectory) = WindowsDpapiPersonalSyncPendingStore(directory)

    fun prefsNode(path: String): Preferences = Preferences.userRoot().node(path)

    fun cleanup() {
        val root = Preferences.userRoot().node(parentPath)
        val relative = rootPath.removePrefix("$parentPath/")
        runCatching {
            if (root.nodeExists(relative)) root.node(relative).removeNode()
            root.flush()
        }
        runCatching { pendingDirectory.deleteRecursively() }
    }
}

private fun parseProbeOutput(output: String): JsonObject =
    Json.parseToJsonElement(output.lineSequence().last { it.trim().startsWith("{") }.trim()).jsonObject

private fun spawnProbe(
    mode: String,
    service: LocalPersonalSyncTestService,
    fixture: WindowsFixture,
    binding: String,
    expectedTitle: String,
    expectedProject: String,
): Pair<Int, String> {
    val cp = linkedSetOf<String>()
    fun addLoader(start: ClassLoader?) {
        var loader = start
        while (loader != null) {
            if (loader is URLClassLoader) {
                loader.getURLs().filter { it.protocol == "file" }.forEach { cp += File(it.toURI()).absolutePath }
            }
            loader = loader.parent
        }
    }
    addLoader(WindowsPersonalSyncPrototypeTest::class.java.classLoader)
    addLoader(Thread.currentThread().contextClassLoader)
    cp += System.getProperty("java.class.path").split(File.pathSeparator)
    val javaExecutable = File(System.getProperty("java.home"), "bin/java.exe")
    val process = ProcessBuilder(
        javaExecutable.absolutePath,
        "-cp",
        cp.joinToString(File.pathSeparator),
        "team.bjtuss.bjtuselfservice.windows.PersonalSyncRestartProbeKt",
        mode,
        service.endpoint.baseUrl,
        fixture.keyNodePath,
        fixture.pendingDirectory.absolutePath,
        binding,
        sha256Hex(expectedTitle),
        sha256Hex(expectedProject),
    ).redirectErrorStream(true).start()
    val output = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    check(process.waitFor(60, TimeUnit.SECONDS)) { "重启探针超时: $output" }
    return process.exitValue() to output
}

class WindowsPersonalSyncPrototypeTest {

    @Test
    fun dpapiKeyStoreRoundTripRejectsTamperAndClearsIsolatedNode() = runBlocking {
        val fixture = WindowsFixture()
        try {
            val store = fixture.keyStore()
            assertNull(store.load(), "空节点应返回无密钥")

            val key = PersonalSyncKey.generate()
            val raw = key.copyRawKey()
            store.save(key)

            val node = fixture.prefsNode(fixture.keyNodePath)
            val stored = assertNotNull(node.get("personal_sync_key_payload", null))
            assertFalse(stored.contains(key.keyId), "偏好密文不应包含 keyId")
            assertFalse(stored.contains(JavaBase64.getEncoder().encodeToString(raw)), "偏好密文不应包含原始密钥")
            assertFalse(stored.contains(URL_SAFE_BASE64.encode(raw)), "偏好密文不应包含原始密钥")
            assertFalse(stored.contains(hex(raw)), "偏好密文不应包含原始密钥")

            val reloaded = assertNotNull(fixture.keyStore().load())
            assertEquals(key.keyId, reloaded.keyId)
            assertContentEquals(raw, reloaded.copyRawKey())
            reloaded.copyRawKey().fill(0)
            raw.fill(0)

            node.put("personal_sync_key_payload", tamperBase64(stored))
            node.flush()
            assertFailsWith<PersonalSyncKeyStoreException> { fixture.keyStore().load() }

            fixture.keyStore().clear()
            assertNull(fixture.keyStore().load())
        } finally {
            fixture.cleanup()
        }
    }

    @Test
    fun dpapiPendingStoreRoundTripsAcrossInstancesAndPersistsOnlyCiphertext() = runBlocking {
        val fixture = WindowsFixture()
        try {
            val key = PersonalSyncKey.generate()
            val recordKey = EncryptedRecordKey(WIN_ACCOUNT_BINDING)
            val item = winFixtureManual(
                title = "虚构待提交记录标题",
                project = "虚构待提交记录正文，不应明文落盘",
            )
            val envelope = assertIs<RemoteCall.Ok<EncryptedEnvelope>>(
                PersonalSyncCipher(key).seal(
                    PersonalSyncPayloadPolicy.build(listOf(item)),
                    recordKey,
                    baseVersion = 1,
                ),
            ).value
            val request = EncryptedRecordWriteRequest(
                expectedVersion = 1,
                envelope = envelope,
                writeId = "write_fixture_pending_store_01",
            )
            val storeA = fixture.pendingStore()
            assertNull(storeA.load(recordKey))
            assertTrue(storeA.list().isEmpty())

            storeA.save(recordKey, request)
            val storeB = fixture.pendingStore()
            assertEquals(request, storeB.load(recordKey))
            assertEquals(listOf(recordKey), storeB.list().map { it.recordKey })

            val files = assertNotNull(fixture.pendingDirectory.listFiles())
            assertEquals(1, files.size)
            assertFalse(files.single().name.contains(WIN_ACCOUNT_BINDING), "文件名不应出现绑定 ID")
            val rawBytes = files.single().readBytes()
            listOf(
                WIN_ACCOUNT_BINDING,
                item.title,
                item.project,
                item.courseName,
                request.writeId,
                envelope.ciphertext,
            ).forEach { marker ->
                assertFalse(
                    containsBytes(rawBytes, marker.encodeToByteArray()),
                    "待提交文件不应明文保存: $marker",
                )
            }

            val tampered = rawBytes.copyOf()
            tampered[0] = (tampered[0].toInt() xor 0xFF).toByte()
            files.single().writeBytes(tampered)
            assertFailsWith<PersonalSyncKeyStoreException> { fixture.pendingStore().load(recordKey) }

            fixture.pendingStore().clear(recordKey)
            assertNull(fixture.pendingStore().load(recordKey))
            assertTrue(fixture.pendingStore().list().isEmpty())
        } finally {
            fixture.cleanup()
        }
    }

    @Test
    fun restartedProcessReadsDpapiKeyAndDecryptsRecord() = runBlocking {
        val fixture = WindowsFixture()
        try {
            LocalPersonalSyncTestService.start().use { service ->
                val key = PersonalSyncKey.generate()
                fixture.keyStore().save(key)
                val recordKey = EncryptedRecordKey(WIN_ACCOUNT_BINDING)
                val item = winFixtureManual(
                    title = "虚构重启解密标题",
                    project = "虚构重启解密正文：只传给新进程字段摘要",
                )
                val client = EncryptedPersonalSyncClient(
                    PersonalSyncCipher(fixture.keyStore()),
                    service.store(),
                    recordKey,
                    fixture.pendingStore(),
                )
                val uploaded = assertIs<RemoteCall.Ok<EncryptedPersonalSyncSnapshot>>(
                    client.upload(PersonalSyncPayloadPolicy.build(listOf(item)), expectedVersion = 0),
                )
                assertEquals(1L, uploaded.value.version)
                assertNull(fixture.pendingStore().load(recordKey), "成功后应清除待提交记录")

                val (exitCode, output) = spawnProbe(
                    mode = "read",
                    service = service,
                    fixture = fixture,
                    binding = WIN_ACCOUNT_BINDING,
                    expectedTitle = item.title,
                    expectedProject = item.project,
                )
                val result = parseProbeOutput(output)
                assertEquals(0, exitCode, "重启探针失败: $output")
                assertTrue(result.getValue("ok").jsonPrimitive.boolean)
                assertTrue(result.getValue("decrypted").jsonPrimitive.boolean)
                assertEquals(1L, result.getValue("version").jsonPrimitive.long)
                assertEquals(1, result.getValue("itemCount").jsonPrimitive.int)
                assertTrue(result.getValue("titleMatches").jsonPrimitive.boolean)
                assertTrue(result.getValue("projectMatches").jsonPrimitive.boolean)

                val raw = key.copyRawKey()
                listOf(key.keyId, JavaBase64.getEncoder().encodeToString(raw), URL_SAFE_BASE64.encode(raw), hex(raw))
                    .forEach { marker ->
                        assertFalse(output.contains(marker), "探针输出不应包含密钥材料")
                        assertFalse(output.contains(item.title), "探针输出不应包含明文标题")
                    }
                raw.fill(0)

                val summary = service.summary()
                assertEquals(1, summary.intValue("acceptedWrites"))
                assertEquals(0, summary.intValue("plaintextTrapHits"))
            }
        } finally {
            fixture.cleanup()
        }
    }

    @Test
    fun restartedProcessResumesLostAckWithoutDuplicateCreateOrOverwrite() = verifyLostAck(staleRead = false)

    @Test
    fun restartedProcessReplaysIdenticalPutAfterLostAckAndStaleRead() = verifyLostAck(staleRead = true)

    private fun verifyLostAck(staleRead: Boolean) = runBlocking {
        val fixture = WindowsFixture()
        try {
            LocalPersonalSyncTestService.start().use { service ->
                val key = PersonalSyncKey.generate()
                fixture.keyStore().save(key)
                val recordKey = EncryptedRecordKey(WIN_ACCOUNT_BINDING)
                val baseItem = winFixtureManual(
                    id = "manual_lostack01",
                    revision = "rev_lostack_01",
                    title = "虚构断网前原始标题",
                    project = "虚构断网前原始正文",
                )
                val initialSync = EncryptedManualAssignmentSync(
                    EncryptedPersonalSyncClient(
                        PersonalSyncCipher(fixture.keyStore()),
                        service.store(),
                        recordKey,
                        fixture.pendingStore(),
                    ),
                )
                val created = assertIs<EncryptedManualAssignmentOutcome.Applied>(
                    initialSync.applyPut(0, RemoteManualAssignmentPut(baseRevision = null, item = baseItem)),
                )
                assertEquals(1L, created.recordVersion)
                assertNull(fixture.pendingStore().load(recordKey))

                val edited = baseItem.copy(
                    title = "虚构断网回执丢失后的编辑标题",
                    project = "虚构断网回执丢失后的编辑正文",
                    completed = true,
                    revision = "rev_lostack_02",
                    updatedAt = baseItem.updatedAt + 60,
                )
                if (staleRead) {
                    service.fault("""{"dropNextWriteAfterCommit":true,"staleReadAfterCommit":true}""")
                } else service.fault("""{"dropNextWriteAfterCommit":true}""")
                val lossySync = EncryptedManualAssignmentSync(
                    EncryptedPersonalSyncClient(
                        PersonalSyncCipher(fixture.keyStore()),
                        service.store(maxAttempts = 1, retryDelayMillis = 0),
                        recordKey,
                        fixture.pendingStore(),
                    ),
                )
                val lost = assertIs<EncryptedManualAssignmentOutcome.Failed>(
                    lossySync.applyPut(
                        expectedRecordVersion = 1,
                        request = RemoteManualAssignmentPut(baseRevision = baseItem.revision, item = edited),
                    ),
                )
                assertEquals(RemoteFailureKind.NETWORK, lost.failure.kind)
                val pending = assertNotNull(fixture.pendingStore().load(recordKey), "回执丢失后应保留待提交记录")
                assertEquals(1L, pending.expectedVersion)
                assertEquals(1L, pending.envelope.baseVersion)
                assertTrue(WINDOWS_WRITE_ID_PATTERN.matches(pending.writeId))

                val afterLoss = service.summary()
                assertEquals(2, afterLoss.intValue("acceptedWrites"), "服务端实际已写入第二版")
                assertEquals(1, afterLoss.intValue("recordCount"))

                val (exitCode, output) = spawnProbe(
                    mode = "resume-pending",
                    service = service,
                    fixture = fixture,
                    binding = WIN_ACCOUNT_BINDING,
                    expectedTitle = edited.title,
                    expectedProject = edited.project,
                )
                val result = parseProbeOutput(output)
                assertEquals(0, exitCode, "重启恢复探针失败: $output")
                assertTrue(result.getValue("ok").jsonPrimitive.boolean)
                assertTrue(result.getValue("resumed").jsonPrimitive.boolean)
                assertEquals(2L, result.getValue("recordVersion").jsonPrimitive.long)
                assertEquals(1, result.getValue("itemCount").jsonPrimitive.int)
                assertTrue(result.getValue("titleMatches").jsonPrimitive.boolean)
                assertTrue(result.getValue("projectMatches").jsonPrimitive.boolean)
                assertTrue(result.getValue("pendingCleared").jsonPrimitive.boolean)

                val afterResume = service.summary()
                assertEquals(2, afterResume.intValue("acceptedWrites"), "恢复不得重复创建或新增版本")
                assertEquals(if (staleRead) 3 else 2, afterResume.intValue("writeRequests"))
                if (staleRead) {
                    val puts = Json.parseToJsonElement(service.observedJson()).jsonObject
                        .getValue("observed").jsonArray.map { it.jsonObject }
                        .filter { it.getValue("method").jsonPrimitive.content == "PUT" }
                    assertEquals(3, puts.size)
                    assertEquals(0, puts[1].intValue("status"))
                    assertEquals(200, puts[2].intValue("status"))
                    val original = puts[1].getValue("requestBody").jsonPrimitive.content
                    assertTrue(original == puts[2].getValue("requestBody").jsonPrimitive.content)
                    val sent = remoteJson.decodeFromString(EncryptedRecordWriteRequest.serializer(), original)
                    assertTrue(sent == pending, "跨进程重试必须原样发送 DPAPI 保存的 writeId 和密文")
                }
                assertEquals(1, afterResume.intValue("recordCount"))
                assertEquals(0, afterResume.intValue("plaintextTrapHits"))
                assertNull(fixture.pendingStore().load(recordKey))
                assertTrue(assertNotNull(fixture.pendingDirectory.listFiles()).isEmpty())

                val storedVersion = remoteJson.decodeFromString(
                    EncryptedStoredRecord.serializer(),
                    service.rawGet(WIN_ACCOUNT_BINDING, PERSONAL_SYNC_DEFAULT_RESOURCE).second,
                ).version
                assertEquals(2L, storedVersion)
                val persisted = service.persistedJson()
                val observed = service.observedJson()
                assertNoSensitiveText(
                    "$persisted\n$observed",
                    listOf(baseItem.id, edited.title, edited.project, edited.courseName, edited.revision),
                    "Windows 重启恢复",
                )
                val raw = key.copyRawKey()
                assertFalse(persisted.contains(hex(raw)))
                raw.fill(0)
                val storedKeyPrefs = assertNotNull(
                    fixture.prefsNode(fixture.keyNodePath).get("personal_sync_key_payload", null),
                )
                assertFalse(storedKeyPrefs.contains(key.keyId))
                assertFalse(output.contains(key.keyId))

                val pullSync = EncryptedManualAssignmentSync(
                    EncryptedPersonalSyncClient(
                        PersonalSyncCipher(fixture.keyStore()),
                        service.store(),
                        recordKey,
                        fixture.pendingStore(),
                    ),
                )
                val pulled = assertNotNull(
                    assertIs<RemoteCall.Ok<EncryptedManualAssignmentSnapshot?>>(pullSync.pull()).value,
                )
                assertEquals(2L, pulled.recordVersion)
                assertEquals(listOf(edited), pulled.items)
            }
        } finally {
            fixture.cleanup()
        }
    }
    @Test
    fun wrongKeyOrMissingKeyNeverOverwritesExistingRecordOrCreatesPendingWrite() = runBlocking {
        val fixture = WindowsFixture()
        try {
            LocalPersonalSyncTestService.start().use { service ->
                val keyA = PersonalSyncKey.generate()
                val keyB = PersonalSyncKey.generate()
                val recordKeyA = EncryptedRecordKey(WIN_ACCOUNT_BINDING)
                val recordKeyCreate = EncryptedRecordKey(WIN_OTHER_BINDING)
                val recordKeyUploadProbe = EncryptedRecordKey(WIN_THIRD_BINDING)
                val keyStore = fixture.keyStore()
                val pendingStore = fixture.pendingStore()
                keyStore.save(keyA)

                val baseItem = winFixtureManual(
                    id = "manual_wrongkey01",
                    revision = "rev_wrongkey_01",
                    title = "虚构错钥原始标题",
                    project = "虚构错钥原始正文",
                )
                suspend fun createInitial(recordKey: EncryptedRecordKey) {
                    val client = EncryptedPersonalSyncClient(
                        PersonalSyncCipher(keyStore),
                        service.store(),
                        recordKey,
                        pendingStore,
                    )
                    val uploaded = assertIs<RemoteCall.Ok<EncryptedPersonalSyncSnapshot>>(
                        client.upload(PersonalSyncPayloadPolicy.build(listOf(baseItem)), expectedVersion = 0),
                    )
                    assertEquals(1L, uploaded.value.version)
                    assertNull(pendingStore.load(recordKey))
                }
                createInitial(recordKeyA)
                createInitial(recordKeyUploadProbe)

                // 模拟上次运行遗留的待提交编辑（已有记录，keyA 信封）与待提交新建（空记录，keyA 信封）。
                val edited = baseItem.copy(
                    title = "虚构错钥编辑标题",
                    project = "虚构错钥编辑正文",
                    completed = true,
                    revision = "rev_wrongkey_02",
                    updatedAt = baseItem.updatedAt + 60,
                )
                val updateEnvelope = assertIs<RemoteCall.Ok<EncryptedEnvelope>>(
                    PersonalSyncCipher(keyA).seal(
                        PersonalSyncPayloadPolicy.build(listOf(edited)),
                        recordKeyA,
                        baseVersion = 1,
                    ),
                ).value
                val updatePending = EncryptedRecordWriteRequest(
                    expectedVersion = 1,
                    envelope = updateEnvelope,
                    writeId = "write_fixture_wrongkey_update_01",
                )
                pendingStore.save(recordKeyA, updatePending)

                val createItem = winFixtureManual(
                    id = "manual_wrongkey02",
                    revision = "rev_wrongkey_10",
                    title = "虚构错钥新建待提交标题",
                    project = "虚构错钥新建待提交正文",
                )
                val createEnvelope = assertIs<RemoteCall.Ok<EncryptedEnvelope>>(
                    PersonalSyncCipher(keyA).seal(
                        PersonalSyncPayloadPolicy.build(listOf(createItem)),
                        recordKeyCreate,
                        baseVersion = 0,
                    ),
                ).value
                val createPending = EncryptedRecordWriteRequest(
                    expectedVersion = 0,
                    envelope = createEnvelope,
                    writeId = "write_fixture_wrongkey_create_01",
                )
                pendingStore.save(recordKeyCreate, createPending)

                val beforePersisted = service.persistedJson()
                val beforeSummary = service.summary()
                val beforeWrites = beforeSummary.intValue("writeRequests")
                val beforeAccepted = beforeSummary.intValue("acceptedWrites")

                suspend fun assertRefusedWithoutWrite(key: PersonalSyncKey?, expectedCode: String) {
                    if (key == null) keyStore.clear() else keyStore.save(key)
                    val resumeUpdateClient = EncryptedPersonalSyncClient(
                        PersonalSyncCipher(keyStore),
                        service.store(maxAttempts = 1, retryDelayMillis = 0),
                        recordKeyA,
                        pendingStore,
                    )
                    val resumedUpdate = assertIs<RemoteCall.Failure>(
                        EncryptedManualAssignmentSync(resumeUpdateClient).resumePending(),
                    )
                    assertEquals(expectedCode, resumedUpdate.code)

                    val resumeCreateClient = EncryptedPersonalSyncClient(
                        PersonalSyncCipher(keyStore),
                        service.store(maxAttempts = 1, retryDelayMillis = 0),
                        recordKeyCreate,
                        pendingStore,
                    )
                    val resumedCreate = assertIs<RemoteCall.Failure>(
                        EncryptedManualAssignmentSync(resumeCreateClient).resumePending(),
                    )
                    assertEquals(expectedCode, resumedCreate.code)

                    // 不带待提交记录的直接上传预检同样拒绝，不发送 PUT。
                    val uploadProbeClient = EncryptedPersonalSyncClient(
                        PersonalSyncCipher(keyStore),
                        service.store(maxAttempts = 1, retryDelayMillis = 0),
                        recordKeyUploadProbe,
                        null,
                    )
                    val uploadAttempt = assertIs<RemoteCall.Failure>(
                        uploadProbeClient.upload(PersonalSyncPayloadPolicy.build(listOf(edited)), expectedVersion = 1),
                    )
                    assertEquals(expectedCode, uploadAttempt.code)

                    // 门面直接提交（无待提交路径）也拒绝。
                    val facadeAttempt = assertIs<EncryptedManualAssignmentOutcome.Failed>(
                        EncryptedManualAssignmentSync(uploadProbeClient).applyPut(
                            expectedRecordVersion = 1,
                            request = RemoteManualAssignmentPut(
                                baseRevision = baseItem.revision,
                                item = edited.copy(revision = "rev_wrongkey_attempt"),
                            ),
                        ),
                    )
                    assertEquals(expectedCode, facadeAttempt.failure.code)

                    assertEquals(beforePersisted, service.persistedJson(), "错钥/无钥不得改动服务端密文")
                    val summary = service.summary()
                    assertEquals(beforeWrites, summary.intValue("writeRequests"), "错钥/无钥不得发送 PUT")
                    assertEquals(beforeAccepted, summary.intValue("acceptedWrites"))
                    assertEquals(updatePending, pendingStore.load(recordKeyA), "错钥/无钥不得丢弃待提交记录")
                    assertEquals(createPending, pendingStore.load(recordKeyCreate), "错钥/无钥不得丢弃待提交记录")
                    assertEquals(404, service.rawGet(WIN_OTHER_BINDING, PERSONAL_SYNC_DEFAULT_RESOURCE).first)
                }

                // 1) 另一把正常密钥：keyId 不同。
                assertRefusedWithoutWrite(keyB, PersonalSyncErrorCode.KEY_MISMATCH)
                // 2) 伪造密钥：冒用 keyA 的 keyId，但原始密钥不同。
                val forgedKey = PersonalSyncKey.fromRawKey(keyA.keyId, keyB.copyRawKey())
                assertRefusedWithoutWrite(forgedKey, PersonalSyncErrorCode.AUTHENTICATION_FAILED)
                // 3) 无密钥：清空 DPAPI 密钥槽。
                assertRefusedWithoutWrite(null, PersonalSyncErrorCode.MISSING_KEY)

                // 恢复正确密钥后，两条待提交请求才能原样重放（同一 writeId 与信封）。
                keyStore.save(keyA)
                val resumedUpdate = assertNotNull(
                    assertIs<RemoteCall.Ok<EncryptedManualAssignmentSnapshot?>>(
                        EncryptedManualAssignmentSync(
                            EncryptedPersonalSyncClient(
                                PersonalSyncCipher(keyStore),
                                service.store(maxAttempts = 1, retryDelayMillis = 0),
                                recordKeyA,
                                pendingStore,
                            ),
                        ).resumePending(),
                    ).value,
                )
                assertEquals(2L, resumedUpdate.recordVersion)
                assertEquals(listOf(edited), resumedUpdate.items)
                assertNull(pendingStore.load(recordKeyA))

                val resumedCreate = assertNotNull(
                    assertIs<RemoteCall.Ok<EncryptedManualAssignmentSnapshot?>>(
                        EncryptedManualAssignmentSync(
                            EncryptedPersonalSyncClient(
                                PersonalSyncCipher(keyStore),
                                service.store(maxAttempts = 1, retryDelayMillis = 0),
                                recordKeyCreate,
                                pendingStore,
                            ),
                        ).resumePending(),
                    ).value,
                )
                assertEquals(1L, resumedCreate.recordVersion)
                assertEquals(listOf(createItem), resumedCreate.items)
                assertNull(pendingStore.load(recordKeyCreate))

                val afterSummary = service.summary()
                assertEquals(beforeAccepted + 2, afterSummary.intValue("acceptedWrites"))
                assertEquals(beforeWrites + 2, afterSummary.intValue("writeRequests"))
                assertEquals(0, afterSummary.intValue("plaintextTrapHits"))

                // 服务端实际收到的 PUT 请求体与原待提交请求（同一 writeId + 信封）完全一致。
                val observedEntries = Json.parseToJsonElement(service.observedJson()).jsonObject
                    .getValue("observed").jsonArray.map { it.jsonObject }
                fun successfulPutBodies(binding: String): List<String> = observedEntries.filter { entry ->
                    entry.getValue("method").jsonPrimitive.content == "PUT" &&
                        entry.getValue("status").jsonPrimitive.int == 200 &&
                        entry.getValue("path").jsonPrimitive.content ==
                        "/v1/encrypted-records/$binding/$PERSONAL_SYNC_DEFAULT_RESOURCE"
                }.map { it.getValue("requestBody").jsonPrimitive.content }
                val updateBodies = successfulPutBodies(WIN_ACCOUNT_BINDING)
                assertEquals(2, updateBodies.size)
                assertEquals(
                    updatePending,
                    remoteJson.decodeFromString(EncryptedRecordWriteRequest.serializer(), updateBodies.last()),
                )
                val createBodies = successfulPutBodies(WIN_OTHER_BINDING)
                assertEquals(1, createBodies.size)
                assertEquals(
                    createPending,
                    remoteJson.decodeFromString(EncryptedRecordWriteRequest.serializer(), createBodies.single()),
                )

                val persistedAndObserved = "${service.persistedJson()}\n${service.observedJson()}"
                assertNoSensitiveText(
                    persistedAndObserved,
                    listOf(baseItem.id, edited.title, createItem.title, edited.project, createItem.project, edited.courseName, baseItem.revision),
                    "Windows 错钥/无钥",
                )
                val rawA = keyA.copyRawKey()
                assertFalse(persistedAndObserved.contains(hex(rawA)))
                assertFalse(persistedAndObserved.contains(URL_SAFE_BASE64.encode(rawA)))
                rawA.fill(0)
            }
        } finally {
            fixture.cleanup()
        }
    }

    @Test
    fun pendingRetryReusesSameWriteIdAndEnvelopeAndFailureNeverFallsBackToPlaintext() = runBlocking {
        val fixture = WindowsFixture()
        try {
            LocalPersonalSyncTestService.start().use { service ->
                val key = PersonalSyncKey.generate()
                fixture.keyStore().save(key)

                suspend fun resumeWithFreshInstances(recordKey: EncryptedRecordKey): RemoteCall<EncryptedManualAssignmentSnapshot?> {
                    val freshClient = EncryptedPersonalSyncClient(
                        PersonalSyncCipher(fixture.keyStore()),
                        service.store(maxAttempts = 1, retryDelayMillis = 0),
                        recordKey,
                        fixture.pendingStore(),
                    )
                    return EncryptedManualAssignmentSync(freshClient).resumePending()
                }
                fun observedEntries(): List<JsonObject> = Json.parseToJsonElement(service.observedJson()).jsonObject
                    .getValue("observed").jsonArray.map { it.jsonObject }
                fun putBodies(binding: String): List<JsonObject> = observedEntries().filter { entry ->
                    entry.getValue("method").jsonPrimitive.content == "PUT" &&
                        entry.getValue("path").jsonPrimitive.content ==
                        "/v1/encrypted-records/$binding/$PERSONAL_SYNC_DEFAULT_RESOURCE"
                }

                // 1) 提交前断网：服务端未写入，重试沿用同一 writeId 与密文信封。
                val bindingOne = EncryptedRecordKey(WIN_ACCOUNT_BINDING)
                val itemOne = winFixtureManual(
                    id = "manual_pending01",
                    revision = "rev_pending_01",
                    title = "虚构提交前断网待提交标题",
                    project = "虚构提交前断网待提交正文",
                )
                service.fault("""{"dropNextWriteBeforeCommit":true}""")
                val syncOne = EncryptedManualAssignmentSync(
                    EncryptedPersonalSyncClient(
                        PersonalSyncCipher(fixture.keyStore()),
                        service.store(maxAttempts = 1, retryDelayMillis = 0),
                        bindingOne,
                        fixture.pendingStore(),
                    ),
                )
                val firstFailed = assertIs<EncryptedManualAssignmentOutcome.Failed>(
                    syncOne.applyPut(0, RemoteManualAssignmentPut(baseRevision = null, item = itemOne)),
                )
                assertEquals(RemoteFailureKind.NETWORK, firstFailed.failure.kind)
                val pendingOne = assertNotNull(fixture.pendingStore().load(bindingOne))
                assertEquals(0L, pendingOne.expectedVersion)
                assertEquals(0L, pendingOne.envelope.baseVersion)
                assertTrue(WINDOWS_WRITE_ID_PATTERN.matches(pendingOne.writeId))
                assertEquals(0, service.summary().intValue("acceptedWrites"))
                assertEquals(0, service.summary().intValue("recordCount"))
                assertEquals(1, service.summary().intValue("writeRequests"))

                val resumedOne = assertNotNull(
                    assertIs<RemoteCall.Ok<EncryptedManualAssignmentSnapshot?>>(resumeWithFreshInstances(bindingOne)).value,
                )
                assertEquals(1L, resumedOne.recordVersion)
                assertEquals(listOf(itemOne), resumedOne.items)
                assertNull(fixture.pendingStore().load(bindingOne))
                assertEquals(1, service.summary().intValue("acceptedWrites"))
                assertEquals(2, service.summary().intValue("writeRequests"))
                val retriedOneBodies = putBodies(WIN_ACCOUNT_BINDING)
                assertEquals(2, retriedOneBodies.size)
                val firstBody = retriedOneBodies.first().getValue("requestBody").jsonPrimitive.content
                val secondBody = retriedOneBodies.last().getValue("requestBody").jsonPrimitive.content
                assertEquals(firstBody, secondBody, "重试必须复用同一 writeId 与密文信封")
                assertEquals(
                    pendingOne,
                    remoteJson.decodeFromString(EncryptedRecordWriteRequest.serializer(), secondBody),
                )

                // 2) 提交后回执丢失：恢复时不重发 PUT、不重复创建，记录仍为版本 1 的单条作业。
                val bindingTwo = EncryptedRecordKey(WIN_OTHER_BINDING)
                val itemTwo = winFixtureManual(
                    id = "manual_pending02",
                    revision = "rev_pending_02",
                    title = "虚构回执丢失待提交标题",
                    project = "虚构回执丢失待提交正文",
                )
                service.fault("""{"dropNextWriteAfterCommit":true}""")
                val syncTwo = EncryptedManualAssignmentSync(
                    EncryptedPersonalSyncClient(
                        PersonalSyncCipher(fixture.keyStore()),
                        service.store(maxAttempts = 1, retryDelayMillis = 0),
                        bindingTwo,
                        fixture.pendingStore(),
                    ),
                )
                val lostAck = assertIs<EncryptedManualAssignmentOutcome.Failed>(
                    syncTwo.applyPut(0, RemoteManualAssignmentPut(baseRevision = null, item = itemTwo)),
                )
                assertEquals(RemoteFailureKind.NETWORK, lostAck.failure.kind)
                assertNotNull(fixture.pendingStore().load(bindingTwo))
                assertEquals(2, service.summary().intValue("acceptedWrites"))
                assertEquals(2, service.summary().intValue("recordCount"))
                assertEquals(3, service.summary().intValue("writeRequests"))

                val resumedTwo = assertNotNull(
                    assertIs<RemoteCall.Ok<EncryptedManualAssignmentSnapshot?>>(resumeWithFreshInstances(bindingTwo)).value,
                )
                assertEquals(1L, resumedTwo.recordVersion)
                assertEquals(listOf(itemTwo), resumedTwo.items)
                assertNull(fixture.pendingStore().load(bindingTwo))
                val afterTwo = service.summary()
                assertEquals(2, afterTwo.intValue("acceptedWrites"), "回执丢失恢复不得重复创建")
                assertEquals(2, afterTwo.intValue("recordCount"))
                assertEquals(3, afterTwo.intValue("writeRequests"), "回执丢失恢复不应再发 PUT")
                assertEquals(
                    1L,
                    remoteJson.decodeFromString(
                        EncryptedStoredRecord.serializer(),
                        service.rawGet(WIN_OTHER_BINDING, PERSONAL_SYNC_DEFAULT_RESOURCE).second,
                    ).version,
                )

                // 3) 服务端 503 失败：保留待提交记录、不退回明文；再次 upload 被拒绝为新写入；恢复后仍用同一请求。
                val bindingThree = EncryptedRecordKey(WIN_THIRD_BINDING)
                val itemThree = winFixtureManual(
                    id = "manual_pending03",
                    revision = "rev_pending_03",
                    title = "虚构服务端失败待提交标题",
                    project = "虚构服务端失败待提交正文",
                )
                val pendingThree = EncryptedRecordWriteRequest(
                    expectedVersion = 0,
                    envelope = assertIs<RemoteCall.Ok<EncryptedEnvelope>>(
                        PersonalSyncCipher(key).seal(
                            PersonalSyncPayloadPolicy.build(listOf(itemThree)),
                            bindingThree,
                            baseVersion = 0,
                        ),
                    ).value,
                    writeId = "write_fixture_pending_503_01",
                )
                fixture.pendingStore().save(bindingThree, pendingThree)
                service.fault("""{"failNextWrite":{"status":503,"code":"service_unavailable","message":"模拟服务暂时不可用"}}""")
                val clientThree = EncryptedPersonalSyncClient(
                    PersonalSyncCipher(fixture.keyStore()),
                    service.store(maxAttempts = 1, retryDelayMillis = 0),
                    bindingThree,
                    fixture.pendingStore(),
                )
                val failedThree = assertIs<RemoteCall.Failure>(EncryptedManualAssignmentSync(clientThree).resumePending())
                assertEquals(RemoteFailureKind.SERVER_ERROR, failedThree.kind)
                assertEquals(pendingThree, fixture.pendingStore().load(bindingThree))
                assertEquals(4, service.summary().intValue("writeRequests"))

                val duplicateAttempt = assertIs<RemoteCall.Failure>(
                    clientThree.upload(PersonalSyncPayloadPolicy.build(listOf(itemThree.copy(revision = "rev_pending_03_alt"))), expectedVersion = 0),
                )
                assertEquals(PersonalSyncErrorCode.PENDING_WRITE_EXISTS, duplicateAttempt.code)
                assertEquals(4, service.summary().intValue("writeRequests"), "存在待提交记录时不得生成新写入")
                assertEquals(pendingThree, fixture.pendingStore().load(bindingThree))

                val resumedThree = assertNotNull(
                    assertIs<RemoteCall.Ok<EncryptedManualAssignmentSnapshot?>>(resumeWithFreshInstances(bindingThree)).value,
                )
                assertEquals(1L, resumedThree.recordVersion)
                assertEquals(listOf(itemThree), resumedThree.items)
                assertNull(fixture.pendingStore().load(bindingThree))
                assertEquals(3, service.summary().intValue("acceptedWrites"))
                val bodiesThree = putBodies(WIN_THIRD_BINDING)
                assertEquals(2, bodiesThree.size)
                assertEquals(
                    pendingThree,
                    remoteJson.decodeFromString(
                        EncryptedRecordWriteRequest.serializer(),
                        bodiesThree.last().getValue("requestBody").jsonPrimitive.content,
                    ),
                )

                // 4) 普通上传遇到 503：失败不降级明文，保留待提交，恢复后只创建一次。
                val bindingFour = EncryptedRecordKey(WIN_FOURTH_BINDING)
                val itemFour = winFixtureManual(
                    id = "manual_pending04",
                    revision = "rev_pending_04",
                    title = "虚构上传失败待提交标题",
                    project = "虚构上传失败待提交正文",
                )
                service.fault("""{"failNextWrite":{"status":503,"code":"service_unavailable","message":"模拟服务暂时不可用"}}""")
                val syncFour = EncryptedManualAssignmentSync(
                    EncryptedPersonalSyncClient(
                        PersonalSyncCipher(fixture.keyStore()),
                        service.store(maxAttempts = 1, retryDelayMillis = 0),
                        bindingFour,
                        fixture.pendingStore(),
                    ),
                )
                val uploadFailed = assertIs<EncryptedManualAssignmentOutcome.Failed>(
                    syncFour.applyPut(0, RemoteManualAssignmentPut(baseRevision = null, item = itemFour)),
                )
                assertEquals(RemoteFailureKind.SERVER_ERROR, uploadFailed.failure.kind)
                val pendingFour = assertNotNull(fixture.pendingStore().load(bindingFour))
                assertEquals(0L, pendingFour.expectedVersion, "新建请求基准版本应为 0")
                assertEquals(0L, pendingFour.envelope.baseVersion)
                val resumedFour = assertNotNull(
                    assertIs<RemoteCall.Ok<EncryptedManualAssignmentSnapshot?>>(resumeWithFreshInstances(bindingFour)).value,
                )
                assertEquals(1L, resumedFour.recordVersion)
                assertEquals(listOf(itemFour), resumedFour.items)
                assertNull(fixture.pendingStore().load(bindingFour))
                val finalBodiesFour = putBodies(WIN_FOURTH_BINDING)
                assertEquals(2, finalBodiesFour.size)
                assertEquals(
                    pendingFour,
                    remoteJson.decodeFromString(
                        EncryptedRecordWriteRequest.serializer(),
                        finalBodiesFour.last().getValue("requestBody").jsonPrimitive.content,
                    ),
                )

                // 全程不退回明文上传接口，传输与持久化不出现业务明文/原始密钥。
                val finalSummary = service.summary()
                assertEquals(0, finalSummary.intValue("plaintextTrapHits"), "失败/重试场景不得命中明文陷阱")
                assertEquals(4, finalSummary.intValue("acceptedWrites"))
                assertEquals(4, finalSummary.intValue("recordCount"))
                val observedEntriesFinal = observedEntries()
                assertTrue(observedEntriesFinal.isNotEmpty())
                observedEntriesFinal.forEach { entry ->
                    val path = entry.getValue("path").jsonPrimitive.content
                    assertTrue(path.startsWith("/v1/encrypted-records/"), "出现非加密记录路径: $path")
                    assertFalse(path.startsWith("/api/v1/"), "不得请求 Sites 明文接口")
                }
                val observedText = service.observedJson()
                val persistedText = service.persistedJson()
                val markers = listOf(
                    itemOne.id, itemOne.title, itemOne.project, itemOne.courseName, itemOne.revision,
                    itemTwo.id, itemTwo.title, itemTwo.project,
                    itemThree.id, itemThree.title, itemThree.project,
                    itemFour.id, itemFour.title, itemFour.project,
                )
                assertNoSensitiveText("$observedText\n$persistedText", markers, "Windows 待提交重试")
                val raw = key.copyRawKey()
                val rawBase64 = URL_SAFE_BASE64.encode(raw)
                val rawHex = hex(raw)
                assertFalse(observedText.contains(rawBase64))
                assertFalse(observedText.contains(rawHex))
                assertFalse(persistedText.contains(rawBase64))
                assertFalse(persistedText.contains(rawHex))
                raw.fill(0)
                assertTrue(fixture.pendingStore().list().isEmpty())
                assertTrue(assertNotNull(fixture.pendingDirectory.listFiles()).isEmpty())
            }
        } finally {
            fixture.cleanup()
        }
    }
}
