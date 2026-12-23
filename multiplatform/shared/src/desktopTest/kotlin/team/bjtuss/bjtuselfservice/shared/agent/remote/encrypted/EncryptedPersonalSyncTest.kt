package team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted

import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteCall
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteErrorCode
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteFailureKind
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteManualAssignmentDelete
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteManualAssignmentPut
import team.bjtuss.bjtuselfservice.shared.agent.remote.remoteJson
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment

private val testBase64: Base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

private const val ACCOUNT_BINDING = "bind_fixture0001"
private const val OTHER_BINDING = "bind_fixture9999"
private const val THIRD_BINDING = "bind_fixture0003"
private const val FOURTH_BINDING = "bind_fixture0004"

private fun fixtureManual(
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

private fun fixtureKeyClient(
    key: PersonalSyncKey,
    store: EncryptedPersonalRemoteStore,
    recordKey: EncryptedRecordKey = EncryptedRecordKey(ACCOUNT_BINDING),
) = EncryptedPersonalSyncClient(PersonalSyncCipher(key), store, recordKey)

private fun fixtureSync(
    key: PersonalSyncKey,
    store: EncryptedPersonalRemoteStore,
    recordKey: EncryptedRecordKey = EncryptedRecordKey(ACCOUNT_BINDING),
) = EncryptedManualAssignmentSync(fixtureKeyClient(key, store, recordKey))

private fun requireOkDownload(call: RemoteCall<EncryptedPersonalSyncSnapshot?>): EncryptedPersonalSyncSnapshot? =
    assertIs<RemoteCall.Ok<EncryptedPersonalSyncSnapshot?>>(call).value

private fun requireOkSnapshot(call: RemoteCall<EncryptedPersonalSyncSnapshot>): EncryptedPersonalSyncSnapshot =
    assertIs<RemoteCall.Ok<EncryptedPersonalSyncSnapshot>>(call).value

private fun requireOkAssignments(call: RemoteCall<EncryptedManualAssignmentSnapshot?>): EncryptedManualAssignmentSnapshot? =
    assertIs<RemoteCall.Ok<EncryptedManualAssignmentSnapshot?>>(call).value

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

private fun JsonObject.intValue(key: String): Int = getValue(key).jsonPrimitive.int

private fun base64UrlNoPadding(bytes: ByteArray): String = testBase64.encode(bytes)

private class MutatingReadStore(
    private val delegate: EncryptedPersonalRemoteStore,
    private val mutate: (EncryptedRecordKey, EncryptedStoredRecord) -> EncryptedStoredRecord,
) : EncryptedPersonalRemoteStore {
    override suspend fun read(recordKey: EncryptedRecordKey): RemoteCall<EncryptedStoredRecord?> =
        when (val result = delegate.read(recordKey)) {
            is RemoteCall.Failure -> result
            is RemoteCall.Ok -> RemoteCall.Ok(result.value?.let { mutate(recordKey, it) })
        }

    override suspend fun compareAndSwap(
        recordKey: EncryptedRecordKey,
        request: EncryptedRecordWriteRequest,
    ): RemoteCall<EncryptedStoredRecord> = delegate.compareAndSwap(recordKey, request)
}

private class RemappedReadStore(
    private val delegate: EncryptedPersonalRemoteStore,
    private val sourceKey: EncryptedRecordKey,
) : EncryptedPersonalRemoteStore {
    override suspend fun read(recordKey: EncryptedRecordKey): RemoteCall<EncryptedStoredRecord?> =
        delegate.read(sourceKey)

    override suspend fun compareAndSwap(
        recordKey: EncryptedRecordKey,
        request: EncryptedRecordWriteRequest,
    ): RemoteCall<EncryptedStoredRecord> = RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "unsupported")
}

private val sensitiveFieldNames = listOf(
    "\"title\"",
    "\"project\"",
    "\"courseName\"",
    "\"revision\"",
    "\"deleted\"",
    "\"completed\"",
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

class EncryptedPersonalSyncTest {

    @Test
    fun twoInstancesUploadDownloadEditAndDeleteThroughIsolatedService() = runBlocking {
        LocalPersonalSyncTestService.start().use { service ->
            val key = PersonalSyncKey.generate()
            // 第二台实例通过带外方式（模拟扫码/系统设备间传输）拿到同一密钥与不透明 keyId。
            val importedKey = PersonalSyncKey.fromRawKey(key.keyId, key.copyRawKey())
            val deviceA = fixtureSync(key, service.store())
            val deviceB = fixtureSync(importedKey, service.store())
            val item = fixtureManual()

            val applied = assertIs<EncryptedManualAssignmentOutcome.Applied>(
                deviceA.applyPut(0, RemoteManualAssignmentPut(baseRevision = null, item = item)),
            )
            assertEquals(1L, applied.recordVersion)
            assertEquals(listOf(item), applied.items)

            // 第二台实例从本地测试服务下载并解密还原。
            val restored = assertNotNull(requireOkAssignments(deviceB.pull()))
            assertEquals(1L, restored.recordVersion)
            assertEquals(listOf(item), restored.items)
            assertEquals(item.title, restored.items.single().title)
            assertEquals(item.project, restored.items.single().project)

            // 第二台实例编辑完成状态/标题并上传。
            val edited = item.copy(
                title = "虚构手动作业：第二台实例编辑后的标题",
                completed = true,
                revision = "rev_fixture_02",
                updatedAt = item.updatedAt + 60,
            )
            val editedOutcome = assertIs<EncryptedManualAssignmentOutcome.Applied>(
                deviceB.applyPut(1, RemoteManualAssignmentPut(baseRevision = item.revision, item = edited)),
            )
            assertEquals(2L, editedOutcome.recordVersion)
            assertEquals(listOf(edited), editedOutcome.items)

            // 第一台实例重新拉取得到对方修改；随后删除并同步墓碑。
            val pulledA = assertNotNull(requireOkAssignments(deviceA.pull()))
            assertEquals(2L, pulledA.recordVersion)
            assertEquals(listOf(edited), pulledA.items)

            val tombstoneRevision = "rev_fixture_03"
            val deleted = assertIs<EncryptedManualAssignmentOutcome.Applied>(
                deviceA.applyDelete(
                    expectedRecordVersion = 2,
                    request = RemoteManualAssignmentDelete(
                        id = edited.id,
                        baseRevision = edited.revision,
                        revision = tombstoneRevision,
                    ),
                ),
            )
            assertEquals(3L, deleted.recordVersion)
            val tombstone = deleted.items.single()
            assertTrue(tombstone.deleted)
            assertEquals(tombstoneRevision, tombstone.revision)
            assertEquals(edited.id, tombstone.id)

            val pulledB = assertNotNull(requireOkAssignments(deviceB.pull()))
            assertEquals(3L, pulledB.recordVersion)
            assertEquals(listOf(tombstone), pulledB.items)

            val summary = service.summary()
            assertEquals(1, summary.intValue("recordCount"))
            assertEquals(3, summary.intValue("acceptedWrites"))
            val persisted = Json.parseToJsonElement(service.persistedJson()).jsonObject
            val record = persisted.getValue("records").jsonObject
                .getValue("$ACCOUNT_BINDING/$PERSONAL_SYNC_DEFAULT_RESOURCE").jsonObject
            assertEquals(3L, record.getValue("version").jsonPrimitive.long)
        }
    }

    @Test
    fun serviceStoresOnlyCiphertextAndMinimalSyncMetadata() = runBlocking {
        LocalPersonalSyncTestService.start().use { service ->
            val key = PersonalSyncKey.generate()
            val recordKey = EncryptedRecordKey(ACCOUNT_BINDING)
            val store = service.store()
            val client = fixtureKeyClient(key, store, recordKey)
            val item = fixtureManual()
            val payload = PersonalSyncPayloadPolicy.build(manualAssignments = listOf(item))

            val uploaded = requireOkSnapshot(client.upload(payload, expectedVersion = 0))
            assertEquals(1L, uploaded.version)
            val downloaded = assertNotNull(requireOkDownload(client.download(minimumVersion = 1)))
            assertEquals(payload, downloaded.payload)

            // 持久化文件：只有路由键、CAS 版本、信封元数据、密文与幂等 writeId，没有任何业务明文。
            val persistedText = service.persistedJson()
            val root = Json.parseToJsonElement(persistedText).jsonObject
            assertEquals(setOf("format", "records"), root.keys)
            val recordJson = root.getValue("records").jsonObject
            assertEquals(setOf("$ACCOUNT_BINDING/$PERSONAL_SYNC_DEFAULT_RESOURCE"), recordJson.keys)
            val storedJson = recordJson.getValue("$ACCOUNT_BINDING/$PERSONAL_SYNC_DEFAULT_RESOURCE").jsonObject
            assertEquals(setOf("version", "envelope", "lastWriteId"), storedJson.keys)
            assertEquals(1L, storedJson.getValue("version").jsonPrimitive.long)
            val envelopeJson = storedJson.getValue("envelope").jsonObject
            assertEquals(
                setOf("formatVersion", "cipherSuite", "keyId", "baseVersion", "ciphertext"),
                envelopeJson.keys,
            )
            assertEquals(PERSONAL_SYNC_ENVELOPE_FORMAT_VERSION, envelopeJson.getValue("formatVersion").jsonPrimitive.int)
            assertEquals(PERSONAL_SYNC_CIPHER_SUITE, envelopeJson.getValue("cipherSuite").jsonPrimitive.content)
            assertEquals(key.keyId, envelopeJson.getValue("keyId").jsonPrimitive.content)
            assertEquals(0L, envelopeJson.getValue("baseVersion").jsonPrimitive.long)
            val ciphertext = envelopeJson.getValue("ciphertext").jsonPrimitive.content
            assertTrue(ciphertext.isNotBlank())
            val sealedBytes = testBase64.decode(ciphertext)
            assertTrue(sealedBytes.size >= 28, "IV(12) + 密文 + GCM 标签(16)")

            // 传输观察：所有请求/响应体只含信封白名单与不透明元数据。
            val observedText = service.observedJson()
            val entries = Json.parseToJsonElement(observedText).jsonObject.getValue("observed").jsonArray
            assertTrue(entries.isNotEmpty())
            entries.forEach { element ->
                val entry = element.jsonObject
                val path = entry.getValue("path").jsonPrimitive.content
                if (entry.getValue("method").jsonPrimitive.content != "GET" || !path.startsWith("/v1/encrypted-records/")) {
                    assertTrue(path.startsWith("/v1/encrypted-records/"), "出现非加密记录路径: $path")
                }
            }
            val putEntries = entries.filter {
                it.jsonObject.getValue("method").jsonPrimitive.content == "PUT"
            }
            assertEquals(1, putEntries.size)
            val put = putEntries.single().jsonObject
            val putBody = put.getValue("requestBody").jsonPrimitive.content
            assertEquals(
                setOf("expectedVersion", "envelope", "writeId"),
                Json.parseToJsonElement(putBody).jsonObject.keys,
            )
            assertEquals(
                setOf("formatVersion", "cipherSuite", "keyId", "baseVersion", "ciphertext"),
                Json.parseToJsonElement(putBody).jsonObject.getValue("envelope").jsonObject.keys,
            )
            val responseBody = put.getValue("responseBody").jsonPrimitive.content
            assertEquals(setOf("version", "envelope"), Json.parseToJsonElement(responseBody).jsonObject.keys)

            val sensitivePlaintext = listOf(
                item.id,
                item.title,
                item.project,
                item.courseName,
                item.revision,
                "线性代数实验班",
            )
            val observedAndPersisted = "$observedText\n$persistedText"
            assertNoSensitiveText(observedAndPersisted, sensitivePlaintext, "传输载荷/服务端存储")
            sensitivePlaintext.forEach { marker ->
                assertFalse(containsBytes(sealedBytes, marker.encodeToByteArray()), "密文字节不应含明文: $marker")
            }
            // 原始密钥本身既不在信封也不在传输层或持久化文件（keyId 是不透明随机标识，允许作为选择密钥的元数据）。
            val rawKey = key.copyRawKey()
            val rawKeyBase64 = base64UrlNoPadding(rawKey)
            val rawKeyHex = rawKey.joinToString("") { byte -> byte.toUByte().toString(16).padStart(2, '0') }
            assertFalse(observedAndPersisted.contains(rawKeyBase64))
            assertFalse(observedAndPersisted.contains(rawKeyHex))

            // 服务端严格校验：多出任何明文字段/未知字段都拒绝，且不改动已存密文。
            val before = service.persistedJson()
            val storedRecord = remoteJson.decodeFromString(
                EncryptedStoredRecord.serializer(),
                service.rawGet(ACCOUNT_BINDING, PERSONAL_SYNC_DEFAULT_RESOURCE).second,
            )
            val envelopeObject = remoteJson.encodeToJsonElement(EncryptedEnvelope.serializer(), storedRecord.envelope).jsonObject
            val badEnvelope = JsonObject(envelopeObject + ("title" to JsonPrimitive(item.title)))
            val badBody = buildJsonObject {
                put("expectedVersion", JsonPrimitive(1))
                put("writeId", JsonPrimitive("write_fixture_bad_plain_01"))
                put("envelope", badEnvelope)
            }.toString()
            val (badStatus, badResponse) = service.rawPut(ACCOUNT_BINDING, PERSONAL_SYNC_DEFAULT_RESOURCE, badBody)
            assertEquals(400, badStatus)
            assertTrue(badResponse.contains("bad_request"))
            assertEquals(before, service.persistedJson())
            val rootBadBody = buildJsonObject {
                put("expectedVersion", JsonPrimitive(1))
                put("writeId", JsonPrimitive("write_fixture_bad_plain_02"))
                put("envelope", envelopeObject)
                put("item", JsonPrimitive(item.title))
            }.toString()
            val (rootBadStatus, _) = service.rawPut(ACCOUNT_BINDING, PERSONAL_SYNC_DEFAULT_RESOURCE, rootBadBody)
            assertEquals(400, rootBadStatus)
            assertEquals(before, service.persistedJson())
        }
    }

    @Test
    fun wrongKeyIsRejectedForReadAndNeverWrites() = runBlocking {
        LocalPersonalSyncTestService.start().use { service ->
            val key = PersonalSyncKey.generate()
            val recordKey = EncryptedRecordKey(ACCOUNT_BINDING)
            val item = fixtureManual()
            val wrongDeviceStore = service.store()
            val ownerStore = service.store()
            fixtureSync(key, ownerStore).let { owner ->
                assertIs<EncryptedManualAssignmentOutcome.Applied>(
                    owner.applyPut(0, RemoteManualAssignmentPut(baseRevision = null, item = item)),
                )
            }
            val before = service.persistedJson()

            // 另一把正常密钥：keyId 不同，直接拒绝且不尝试解密。
            val otherKey = PersonalSyncKey.generate()
            val mismatch = assertIs<RemoteCall.Failure>(
                fixtureKeyClient(otherKey, wrongDeviceStore, recordKey).download(),
            )
            assertEquals(PersonalSyncErrorCode.KEY_MISMATCH, mismatch.code)
            assertEquals(RemoteFailureKind.CLIENT_ERROR, mismatch.kind)

            // 冒用同一 keyId 但原始密钥不同的伪造密钥：GCM 认证标签失败。
            val forgedKey = PersonalSyncKey.fromRawKey(key.keyId, otherKey.copyRawKey())
            val forged = assertIs<RemoteCall.Failure>(
                fixtureKeyClient(forgedKey, wrongDeviceStore, recordKey).download(),
            )
            assertEquals(PersonalSyncErrorCode.AUTHENTICATION_FAILED, forged.code)

            // 错误密钥尝试把已有记录改成另一把密钥加密的新内容：写前预检拒绝，绝不覆盖。
            val edited = item.copy(title = "虚构错钥编辑", revision = "rev_fixture_other", updatedAt = item.updatedAt + 30)
            val otherOutcome = assertIs<EncryptedManualAssignmentOutcome.Failed>(
                fixtureSync(otherKey, wrongDeviceStore, recordKey).applyPut(
                    expectedRecordVersion = 1,
                    request = RemoteManualAssignmentPut(baseRevision = item.revision, item = edited),
                ),
            )
            assertEquals(PersonalSyncErrorCode.KEY_MISMATCH, otherOutcome.failure.code)
            val forgedOutcome = assertIs<EncryptedManualAssignmentOutcome.Failed>(
                fixtureSync(forgedKey, wrongDeviceStore, recordKey).applyPut(
                    expectedRecordVersion = 1,
                    request = RemoteManualAssignmentPut(baseRevision = item.revision, item = edited),
                ),
            )
            assertEquals(PersonalSyncErrorCode.AUTHENTICATION_FAILED, forgedOutcome.failure.code)
            val forgedDelete = assertIs<EncryptedManualAssignmentOutcome.Failed>(
                fixtureSync(forgedKey, wrongDeviceStore, recordKey).applyDelete(
                    expectedRecordVersion = 1,
                    request = RemoteManualAssignmentDelete(
                        id = item.id,
                        baseRevision = item.revision,
                        revision = "rev_fixture_forged_delete",
                    ),
                ),
            )
            assertEquals(PersonalSyncErrorCode.AUTHENTICATION_FAILED, forgedDelete.failure.code)
            // 直接上传接口同样在看懂旧密文前拒绝，不发送 PUT。
            val forgedUpload = assertIs<RemoteCall.Failure>(
                fixtureKeyClient(forgedKey, wrongDeviceStore, recordKey)
                    .upload(PersonalSyncPayloadPolicy.build(listOf(edited)), expectedVersion = 1),
            )
            assertEquals(PersonalSyncErrorCode.AUTHENTICATION_FAILED, forgedUpload.code)

            // 缺少密钥：读和写都拒绝。
            val missingClient = EncryptedPersonalSyncClient(
                PersonalSyncCipher(InMemoryPersonalSyncKeyStore()),
                wrongDeviceStore,
                recordKey,
            )
            val missingRead = assertIs<RemoteCall.Failure>(missingClient.download())
            assertEquals(PersonalSyncErrorCode.MISSING_KEY, missingRead.code)
            val missingWrite = assertIs<RemoteCall.Failure>(
                missingClient.upload(PersonalSyncPayloadPolicy.build(listOf(item)), expectedVersion = 1),
            )
            assertEquals(PersonalSyncErrorCode.MISSING_KEY, missingWrite.code)

            // 错钥且用旧版本创建：版本预检返回冲突，也不会写入。
            val staleCreate = assertIs<RemoteCall.Failure>(
                fixtureKeyClient(otherKey, wrongDeviceStore, recordKey)
                    .upload(PersonalSyncPayloadPolicy.build(listOf(item)), expectedVersion = 0),
            )
            assertEquals(RemoteFailureKind.CONFLICT, staleCreate.kind)
            assertEquals(RemoteErrorCode.REVISION_CONFLICT, staleCreate.code)

            assertEquals(before, service.persistedJson())
            assertEquals(1, service.summary().intValue("acceptedWrites"))
            assertEquals(1, service.summary().intValue("writeRequests"), "错钥尝试不应发送任何 PUT")

            // 服务端纵深防御：即使绕过客户端预检，也不允许已有记录的 keyId 被改写。伪造同 keyId 的密钥只能由客户端预解密识别。
            val otherEnvelope = assertIs<RemoteCall.Ok<EncryptedEnvelope>>(
                PersonalSyncCipher(otherKey).seal(
                    PersonalSyncPayloadPolicy.build(listOf(edited)),
                    recordKey,
                    baseVersion = 1,
                ),
            ).value
            val rawBody = remoteJson.encodeToString(
                EncryptedRecordWriteRequest.serializer(),
                EncryptedRecordWriteRequest(
                    expectedVersion = 1,
                    envelope = otherEnvelope,
                    writeId = "write_fixture_server_guard_01",
                ),
            )
            val (rawStatus, rawResponse) = service.rawPut(ACCOUNT_BINDING, PERSONAL_SYNC_DEFAULT_RESOURCE, rawBody)
            assertEquals(409, rawStatus)
            assertTrue(rawResponse.contains(PersonalSyncErrorCode.KEY_MISMATCH))
            assertEquals(before, service.persistedJson())
            assertEquals(1, service.summary().intValue("acceptedWrites"))

            // 服务端密文未被上述失败尝试破坏，原密钥仍可正常解密。
            val ok = assertNotNull(requireOkDownload(fixtureKeyClient(key, ownerStore, recordKey).download()))
            assertEquals(listOf(item), ok.payload.manualAssignments.items)
        }
    }

    @Test
    fun tamperedCiphertextHeaderOrMetadataIsRejected() = runBlocking {
        LocalPersonalSyncTestService.start().use { service ->
            val key = PersonalSyncKey.generate()
            val store = service.store()
            val recordKey = EncryptedRecordKey(ACCOUNT_BINDING)
            val item = fixtureManual()
            requireOkSnapshot(
                fixtureKeyClient(key, store, recordKey).upload(PersonalSyncPayloadPolicy.build(listOf(item)), 0),
            )

            fun mutateCiphertextBytes(record: EncryptedStoredRecord, transform: (ByteArray) -> ByteArray): EncryptedStoredRecord {
                val bytes = testBase64.decode(record.envelope.ciphertext)
                val changed = transform(bytes.copyOf())
                return record.copy(envelope = record.envelope.copy(ciphertext = testBase64.encode(changed)))
            }

            suspend fun assertRejected(
                expectedCode: String,
                mutate: (EncryptedStoredRecord) -> EncryptedStoredRecord,
            ) {
                val tamperedStore = MutatingReadStore(store) { _, record -> mutate(record) }
                val failure = assertIs<RemoteCall.Failure>(fixtureKeyClient(key, tamperedStore, recordKey).download())
                assertEquals(expectedCode, failure.code)
                assertEquals(RemoteFailureKind.CLIENT_ERROR, failure.kind)
            }

            // 密文体 / IV / GCM 标签任一字节被改。
            assertRejected(PersonalSyncErrorCode.AUTHENTICATION_FAILED) { record ->
                mutateCiphertextBytes(record) { bytes -> bytes[20] = (bytes[20].toInt() xor 0x01).toByte(); bytes }
            }
            assertRejected(PersonalSyncErrorCode.AUTHENTICATION_FAILED) { record ->
                mutateCiphertextBytes(record) { bytes -> bytes[0] = (bytes[0].toInt() xor 0x01).toByte(); bytes }
            }
            assertRejected(PersonalSyncErrorCode.AUTHENTICATION_FAILED) { record ->
                mutateCiphertextBytes(record) { bytes -> bytes[bytes.lastIndex] = (bytes[bytes.lastIndex].toInt() xor 0x80).toByte(); bytes }
            }

            // 信封头部与元数据篡改。
            assertRejected(PersonalSyncErrorCode.INVALID_FORMAT) { record ->
                record.copy(envelope = record.envelope.copy(formatVersion = 2))
            }
            assertRejected(PersonalSyncErrorCode.INVALID_FORMAT) { record ->
                record.copy(envelope = record.envelope.copy(cipherSuite = "AES-128-GCM"))
            }
            assertRejected(PersonalSyncErrorCode.KEY_MISMATCH) { record ->
                record.copy(envelope = record.envelope.copy(keyId = "AAAAAAAAAAAAAAAAAAAAAA"))
            }
            assertRejected(PersonalSyncErrorCode.RECORD_VERSION_MISMATCH) { record ->
                record.copy(version = record.version + 1)
            }
            // 同时改信封 baseVersion 与服务端 version 保持“自洽”，仍会被 AAD 认证拒绝。
            assertRejected(PersonalSyncErrorCode.AUTHENTICATION_FAILED) { record ->
                record.copy(
                    version = record.version + 1,
                    envelope = record.envelope.copy(baseVersion = record.envelope.baseVersion + 1),
                )
            }

            // 把同一密文信封搬到另一个绑定下：AAD 绑定绑定 ID 与资源名，拒绝解密。
            val movedStore = RemappedReadStore(store, recordKey)
            val movedClient = EncryptedPersonalSyncClient(
                PersonalSyncCipher(key),
                movedStore,
                EncryptedRecordKey(OTHER_BINDING),
            )
            val movedFailure = assertIs<RemoteCall.Failure>(movedClient.download())
            assertEquals(PersonalSyncErrorCode.AUTHENTICATION_FAILED, movedFailure.code)

            // 原记录未被读取侧篡改影响。
            val ok = assertNotNull(requireOkDownload(fixtureKeyClient(key, store, recordKey).download()))
            assertEquals(listOf(item), ok.payload.manualAssignments.items)
        }
    }

    @Test
    fun concurrentWritesConflictExplicitlyAndNeverSilentlyOverwrite() = runBlocking {
        LocalPersonalSyncTestService.start().use { service ->
            val key = PersonalSyncKey.generate()
            val recordKey = EncryptedRecordKey(ACCOUNT_BINDING)
            val baseItem = fixtureManual()

            // CAS 竞态：两个客户端同时以 expectedVersion=1 写入不同修改，只能有一个成功。
            val storeA = service.store()
            val storeB = service.store()
            val clientA = fixtureKeyClient(key, storeA, recordKey)
            val clientB = fixtureKeyClient(key, storeB, recordKey)
            requireOkSnapshot(clientA.upload(PersonalSyncPayloadPolicy.build(listOf(baseItem)), expectedVersion = 0))
            val editA = baseItem.copy(title = "虚构设备 A 的修改", revision = "rev_fixture_A", updatedAt = baseItem.updatedAt + 10)
            val editB = baseItem.copy(title = "虚构设备 B 的修改", revision = "rev_fixture_B", updatedAt = baseItem.updatedAt + 20)
            val results = coroutineScope {
                listOf(
                    async(Dispatchers.Default) {
                        clientA.upload(PersonalSyncPayloadPolicy.build(listOf(editA)), expectedVersion = 1)
                    },
                    async(Dispatchers.Default) {
                        clientB.upload(PersonalSyncPayloadPolicy.build(listOf(editB)), expectedVersion = 1)
                    },
                ).awaitAll()
            }
            val successes = results.mapNotNull { result ->
                when (result) {
                    is RemoteCall.Ok -> result.value
                    is RemoteCall.Failure -> null
                }
            }
            val failures = results.filterIsInstance<RemoteCall.Failure>()
            assertEquals(1, successes.size, "只有一个写入能成功")
            assertEquals(1, failures.size, "另一个必须显式返回冲突")
            assertEquals(RemoteFailureKind.CONFLICT, failures.single().kind)
            assertEquals(RemoteErrorCode.REVISION_CONFLICT, failures.single().code)
            assertEquals(2L, successes.single().version)
            val afterRace = assertNotNull(requireOkDownload(clientA.download()))
            assertEquals(2L, afterRace.version)
            assertEquals(successes.single().payload, afterRace.payload)
            val storedTitle = afterRace.payload.manualAssignments.items.single().title
            assertTrue(storedTitle == editA.title || storedTitle == editB.title)
            assertEquals(1, afterRace.payload.manualAssignments.items.size, "冲突方不会生成静默覆盖的副本或合并")

            // 门面层冲突：A 先修改成功；B 基于旧版本/旧修订提交时得到明确 Conflict，服务端保持 A 的内容。
            val facadeStoreA = service.store()
            val facadeStoreB = service.store()
            val facadeRecordKey = EncryptedRecordKey(OTHER_BINDING)
            val deviceA = fixtureSync(key, facadeStoreA, facadeRecordKey)
            val deviceB = fixtureSync(key, facadeStoreB, facadeRecordKey)
            val created = assertIs<EncryptedManualAssignmentOutcome.Applied>(
                deviceA.applyPut(0, RemoteManualAssignmentPut(baseRevision = null, item = baseItem)),
            )
            assertEquals(1L, created.recordVersion)
            val appliedA = assertIs<EncryptedManualAssignmentOutcome.Applied>(
                deviceA.applyPut(1, RemoteManualAssignmentPut(baseRevision = baseItem.revision, item = editA)),
            )
            assertEquals(2L, appliedA.recordVersion)
            assertEquals(listOf(editA), appliedA.items)

            val recordConflict = assertIs<EncryptedManualAssignmentOutcome.Conflict>(
                deviceB.applyPut(1, RemoteManualAssignmentPut(baseRevision = baseItem.revision, item = editB)),
            )
            assertEquals(EncryptedManualConflictReason.RECORD_VERSION_CHANGED, recordConflict.reason)
            assertEquals(1L, recordConflict.expectedRecordVersion)
            assertEquals(2L, recordConflict.actualRecordVersion)
            assertEquals(listOf(editA), recordConflict.items)

            // 服务端仍是 A 的版本；B 用户拉取后也能看到 A 的修改。
            val pulledB = assertNotNull(requireOkAssignments(deviceB.pull()))
            assertEquals(2L, pulledB.recordVersion)
            assertEquals(listOf(editA), pulledB.items)

            // B 即便用最新记录版本 2，但基于过期条目修订 rev_fixture_01 提交，也明确返回条目级冲突。
            val itemConflict = assertIs<EncryptedManualAssignmentOutcome.Conflict>(
                deviceB.applyPut(
                    expectedRecordVersion = 2,
                    request = RemoteManualAssignmentPut(
                        baseRevision = baseItem.revision,
                        item = editB.copy(revision = "rev_fixture_C"),
                    ),
                ),
            )
            assertEquals(EncryptedManualConflictReason.ITEM_REVISION_CHANGED, itemConflict.reason)
            assertEquals(2L, itemConflict.expectedRecordVersion)
            assertEquals(2L, itemConflict.actualRecordVersion)
            assertEquals(listOf(editA), itemConflict.items)
            val stillA = assertNotNull(requireOkAssignments(deviceA.pull()))
            assertEquals(listOf(editA), stillA.items)
            assertEquals(2L, stillA.recordVersion)
            // 总数：竞态 1 次创建 + 1 个成功修改，门面 1 次创建 + A 1 次修改；所有冲突尝试都没有写入。
            assertEquals(4, service.summary().intValue("acceptedWrites"))
        }
    }

    @Test
    fun staleCiphertextReplayIsRejectedWhenLocalMinimumVersionIsKnown() = runBlocking {
        LocalPersonalSyncTestService.start().use { service ->
            val key = PersonalSyncKey.generate()
            val store = service.store()
            val recordKey = EncryptedRecordKey(ACCOUNT_BINDING)
            val client = fixtureKeyClient(key, store, recordKey)
            val first = fixtureManual(revision = "rev_fixture_01")
            val second = first.copy(title = "虚构第二版", revision = "rev_fixture_02", updatedAt = first.updatedAt + 30)
            requireOkSnapshot(client.upload(PersonalSyncPayloadPolicy.build(listOf(first)), 0))
            val oldRecord = assertNotNull(
                assertIs<RemoteCall.Ok<EncryptedStoredRecord?>>(store.read(recordKey)).value,
            )
            requireOkSnapshot(client.upload(PersonalSyncPayloadPolicy.build(listOf(second)), 1))

            // 模拟服务端回滚到旧版本 1 的有效密文：本机知道已见版本 >= 2 时拒绝。
            val rollbackStore = MutatingReadStore(store) { _, _ -> oldRecord }
            val rollbackClient = fixtureKeyClient(key, rollbackStore, recordKey)
            val rollback = assertIs<RemoteCall.Failure>(rollbackClient.download(minimumVersion = 2))
            assertEquals(PersonalSyncErrorCode.ROLLBACK_DETECTED, rollback.code)
            // 没有本地最低版本提示时，旧密文本身仍能通过认证（这是服务端回滚的已知边界）。
            val oldButValid = assertNotNull(requireOkDownload(rollbackClient.download(minimumVersion = null)))
            assertEquals(1L, oldButValid.version)
            assertEquals(listOf(first), oldButValid.payload.manualAssignments.items)
        }
    }

    @Test
    fun networkRetryDoesNotDuplicateCreate() = runBlocking {
        LocalPersonalSyncTestService.start().use { service ->
            val key = PersonalSyncKey.generate()

            // 1) 服务端已提交但回执丢失（连接被断开）：HTTP 适配器复用同一 writeId 重试，只创建一次。
            val bindingOne = EncryptedRecordKey(ACCOUNT_BINDING)
            val itemOne = fixtureManual(id = "manual_retry01", revision = "rev_retry_01", title = "虚构断网重试作业一")
            val deviceOne = fixtureSync(key, service.store(), bindingOne)
            service.fault("""{"dropNextWriteAfterCommit":true}""")
            val appliedOne = assertIs<EncryptedManualAssignmentOutcome.Applied>(
                deviceOne.applyPut(0, RemoteManualAssignmentPut(baseRevision = null, item = itemOne)),
            )
            assertEquals(1L, appliedOne.recordVersion)
            assertEquals(listOf(itemOne), appliedOne.items)
            assertTrue(service.summary().intValue("acceptedWrites") == 1)
            val pulledOne = assertNotNull(requireOkAssignments(deviceOne.pull()))
            assertEquals(1L, pulledOne.recordVersion)
            assertEquals(listOf(itemOne), pulledOne.items, "重试后不能出现重复手动作业")

            // 2) 提交前断网：第一次请求未落盘，重试同一 writeId 恰好创建一次。
            val bindingTwo = EncryptedRecordKey(OTHER_BINDING)
            val itemTwo = fixtureManual(id = "manual_retry02", revision = "rev_retry_10", title = "虚构断网重试作业二")
            val deviceTwo = fixtureSync(key, service.store(), bindingTwo)
            service.fault("""{"dropNextWriteBeforeCommit":true}""")
            val appliedTwo = assertIs<EncryptedManualAssignmentOutcome.Applied>(
                deviceTwo.applyPut(0, RemoteManualAssignmentPut(baseRevision = null, item = itemTwo)),
            )
            assertEquals(1L, appliedTwo.recordVersion)
            assertEquals(listOf(itemTwo), appliedTwo.items)
            assertEquals(2, service.summary().intValue("acceptedWrites"))

            // 3) 直接在传输边界重放完全相同的写入请求（同一 writeId + 同一信封）：返回原回执，不新增版本。
            val bindingThree = EncryptedRecordKey(THIRD_BINDING)
            val itemThree = fixtureManual(id = "manual_retry03", revision = "rev_retry_20", title = "虚构断网重试作业三")
            val payloadThree = PersonalSyncPayloadPolicy.build(listOf(itemThree))
            val cipher = PersonalSyncCipher(key)
            val envelopeThree = assertIs<RemoteCall.Ok<EncryptedEnvelope>>(
                cipher.seal(payloadThree, bindingThree, baseVersion = 0),
            ).value
            val requestThree = EncryptedRecordWriteRequest(
                expectedVersion = 0,
                envelope = envelopeThree,
                writeId = "write_fixture_store_retry_01",
            )
            val oneShotStore = service.store(maxAttempts = 1)
            service.fault("""{"dropNextWriteAfterCommit":true}""")
            val lost = assertIs<RemoteCall.Failure>(oneShotStore.compareAndSwap(bindingThree, requestThree))
            assertEquals(RemoteFailureKind.NETWORK, lost.kind)
            // 服务端此刻已有版本 1；同一请求重放应返回原记录（version=1, 同一信封）。
            val replayed = assertIs<RemoteCall.Ok<EncryptedStoredRecord>>(
                oneShotStore.compareAndSwap(bindingThree, requestThree),
            )
            assertEquals(1L, replayed.value.version)
            assertEquals(envelopeThree, replayed.value.envelope)
            assertEquals(3, service.summary().intValue("acceptedWrites"))
            assertEquals(1L, service.rawGet(THIRD_BINDING, PERSONAL_SYNC_DEFAULT_RESOURCE).let { (_, body) ->
                remoteJson.decodeFromString(EncryptedStoredRecord.serializer(), body).version
            })

            // 4) 若客户端连重试机会也用尽：本地得到 NETWORK 失败，但服务端其实已提交。调用方再次按“新建”提交时
            //    得到明确冲突，不会重复创建第二份作业；记录仍是版本 1 的单条作业。
            val bindingFour = EncryptedRecordKey(FOURTH_BINDING)
            val itemFour = fixtureManual(id = "manual_retry04", revision = "rev_retry_30", title = "虚构断网重试作业四")
            val deviceFour = fixtureSync(key, service.store(maxAttempts = 1), bindingFour)
            service.fault("""{"dropNextWriteAfterCommit":true}""")
            val exhausted = assertIs<EncryptedManualAssignmentOutcome.Failed>(
                deviceFour.applyPut(0, RemoteManualAssignmentPut(baseRevision = null, item = itemFour)),
            )
            assertEquals(RemoteFailureKind.NETWORK, exhausted.failure.kind)
            assertEquals(4, service.summary().intValue("acceptedWrites"))
            val naiveRetry = assertIs<EncryptedManualAssignmentOutcome.Conflict>(
                deviceFour.applyPut(0, RemoteManualAssignmentPut(baseRevision = null, item = itemFour)),
            )
            assertEquals(EncryptedManualConflictReason.RECORD_VERSION_CHANGED, naiveRetry.reason)
            assertEquals(0L, naiveRetry.expectedRecordVersion)
            assertEquals(1L, naiveRetry.actualRecordVersion)
            assertEquals(listOf(itemFour), naiveRetry.items)
            assertEquals(4, service.summary().intValue("acceptedWrites"), "冲突重试不得写入")
            val finalPersisted = Json.parseToJsonElement(service.persistedJson()).jsonObject
                .getValue("records").jsonObject
            assertEquals(4, finalPersisted.keys.size)
            finalPersisted.values.forEach { record ->
                assertEquals(1L, record.jsonObject.getValue("version").jsonPrimitive.long)
            }
        }
    }

    @Test
    fun encryptedFailureNeverFallsBackToPlaintextUpload() = runBlocking {
        LocalPersonalSyncTestService.start().use { service ->
            val key = PersonalSyncKey.generate()
            val store = service.store()
            val device = fixtureSync(key, store)
            val item = fixtureManual()
            val markers = listOf(
                item.id,
                item.title,
                item.project,
                item.courseName,
                item.revision,
                "manualAssignments",
                "\"items\"",
            )
            val scenarios = listOf(
                """{"failNextWrite":{"status":503,"code":"service_unavailable","message":"模拟服务暂时不可用"}}""" to RemoteFailureKind.SERVER_ERROR,
                """{"failNextWrite":{"status":426,"code":"protocol_mismatch","message":"模拟协议不兼容"}}""" to RemoteFailureKind.PROTOCOL_MISMATCH,
                """{"failNextWrite":{"status":405,"code":"method_not_allowed","message":"模拟旧服务"}}""" to RemoteFailureKind.CLIENT_ERROR,
            )
            scenarios.forEach { (faultJson, expectedKind) ->
                service.fault(faultJson)
                val outcome = assertIs<EncryptedManualAssignmentOutcome.Failed>(
                    device.applyPut(0, RemoteManualAssignmentPut(baseRevision = null, item = item)),
                )
                assertEquals(expectedKind, outcome.failure.kind)
            }

            // 失败时不得向本地测试服务里的 Sites 明文手动作业陷阱发任何请求，也不得把明文放进任何请求体。
            val summary = service.summary()
            assertEquals(0, summary.intValue("plaintextTrapHits"), "失败时不得回退到明文接口")
            assertEquals(0, summary.intValue("acceptedWrites"))
            assertEquals(0, summary.intValue("recordCount"))
            val observedText = service.observedJson()
            val entries = Json.parseToJsonElement(observedText).jsonObject.getValue("observed").jsonArray
            assertTrue(entries.isNotEmpty())
            entries.forEach { element ->
                val path = element.jsonObject.getValue("path").jsonPrimitive.content
                assertTrue(path.startsWith("/v1/encrypted-records/"), "失败场景出现非加密记录路径: $path")
                assertFalse(path.startsWith("/api/v1/"), "失败场景不得请求 Sites 明文接口")
            }
            assertNoSensitiveText(observedText, markers, "失败场景传输内容")
            assertNoSensitiveText(service.persistedJson(), markers, "失败场景持久化内容")
        }
    }

    @Test
    fun excludedSensitiveDataNeverEntersUpload() = runBlocking {
        // 虚构的本地敏感数据只留在设备端；白名单构造器没有这些字段/参数的入口。
        val sensitiveValues = listOf(
            "虚构学校密码-NeverUpload-01",
            "虚构短信验证码-654321",
            "SESSION=虚构会话Cookie-NotForUpload",
            "bjtud_虚构设备令牌_NeverUpload",
            "虚构借阅记录·某书·到期日",
            "虚构凭据-真实凭据占位",
            "虚构个人提示词-以后单列",
        )
        val allowedItem = fixtureManual()
        val payload = PersonalSyncPayloadPolicy.build(manualAssignments = listOf(allowedItem))
        val plainJson = remoteJson.encodeToString(EncryptedPersonalSyncPayload.serializer(), payload)
        val topLevelKeys = Json.parseToJsonElement(plainJson).jsonObject.keys
        assertEquals(setOf("protocolVersion", "schemaVersion", "manualAssignments"), topLevelKeys)
        sensitiveValues.forEach { secret ->
            assertFalse(plainJson.contains(secret), "白名单载荷不应包含被排除数据: $secret")
        }
        listOf("password", "smsCode", "libraryBorrow", "sessionCookie", "userState", "grades", "mail", "schedule")
            .forEach { forbidden -> assertFalse(plainJson.contains(forbidden), "本轮载荷不应包含 $forbidden") }

        LocalPersonalSyncTestService.start().use { service ->
            val client = fixtureKeyClient(PersonalSyncKey.generate(), service.store())
            requireOkSnapshot(client.upload(payload, 0))
            val observedText = service.observedJson()
            val persistedText = service.persistedJson()
            (sensitiveValues + listOf(allowedItem.id, allowedItem.title, allowedItem.project, allowedItem.courseName, allowedItem.revision))
                .forEach { marker ->
                    assertFalse(observedText.contains(marker), "传输载荷泄漏被排除数据或明文字段: $marker")
                    assertFalse(persistedText.contains(marker), "服务端存储泄漏被排除数据或明文字段: $marker")
                }
        }
    }

    @Test
    fun localEndpointOnlyAcceptsLoopbackHttp() {
        val endpoint = EncryptedPersonalSyncEndpoint.parse("http://127.0.0.1:4173/")
        assertEquals("http://127.0.0.1:4173", endpoint.baseUrl)
        assertEquals(
            "http://127.0.0.1:4173/v1/encrypted-records/bind_fixture0001/personal-sync-v1",
            endpoint.recordUrl(EncryptedRecordKey(ACCOUNT_BINDING)),
        )
        listOf(
            "https://example.com",
            "https://site.example/api",
            "http://192.168.1.20:8080",
            "http://127.0.0.1:8080/path",
            "http://user@127.0.0.1:8080",
            "http://127.0.0.1:0",
            "http://127.0.0.1:70000",
        ).forEach { raw ->
            assertFailsWith<IllegalArgumentException>("应拒绝非隔离本地测试服务地址: $raw") {
                EncryptedPersonalSyncEndpoint.parse(raw)
            }
        }
    }

    @Test
    fun pendingUploadReusesSameWriteIdAndEnvelopeAcrossClientInstances() = runBlocking {
        LocalPersonalSyncTestService.start().use { service ->
            val key = PersonalSyncKey.generate()
            val keyStore = InMemoryPersonalSyncKeyStore(key)
            val pendingStore = InMemoryEncryptedPersonalPendingStore()
            val recordKeyOne = EncryptedRecordKey(ACCOUNT_BINDING)
            val itemOne = fixtureManual(
                id = "manual_pending01",
                revision = "rev_pending_01",
                title = "虚构待提交：提交前断网",
            )

            // 1) 提交前断网：请求已持久化，服务端未写入。
            service.fault("""{"dropNextWriteBeforeCommit":true}""")
            val firstClient = EncryptedPersonalSyncClient(
                PersonalSyncCipher(keyStore),
                service.store(maxAttempts = 1, retryDelayMillis = 0),
                recordKeyOne,
                pendingStore,
            )
            val firstFailed = assertIs<EncryptedManualAssignmentOutcome.Failed>(
                EncryptedManualAssignmentSync(firstClient).applyPut(
                    0,
                    RemoteManualAssignmentPut(baseRevision = null, item = itemOne),
                ),
            )
            assertEquals(RemoteFailureKind.NETWORK, firstFailed.failure.kind)
            val pendingOne = assertNotNull(pendingStore.load(recordKeyOne))
            assertEquals(0L, pendingOne.expectedVersion)
            assertEquals(0L, pendingOne.envelope.baseVersion)

            // 存在待提交记录时，新上传必须被拒绝，不能生成新的 writeId/信封。
            val duplicate = assertIs<RemoteCall.Failure>(
                firstClient.upload(PersonalSyncPayloadPolicy.build(listOf(itemOne)), expectedVersion = 0),
            )
            assertEquals(PersonalSyncErrorCode.PENDING_WRITE_EXISTS, duplicate.code)
            assertEquals(1, service.summary().intValue("writeRequests"))

            // 模拟重启后的新客户端：原样重发持久化请求（同一 writeId + 同一密文信封）。
            val retryClient = EncryptedPersonalSyncClient(
                PersonalSyncCipher(keyStore),
                service.store(maxAttempts = 1, retryDelayMillis = 0),
                recordKeyOne,
                pendingStore,
            )
            val resumed = assertNotNull(
                assertIs<RemoteCall.Ok<EncryptedManualAssignmentSnapshot?>>(
                    EncryptedManualAssignmentSync(retryClient).resumePending(),
                ).value,
            )
            assertEquals(1L, resumed.recordVersion)
            assertEquals(listOf(itemOne), resumed.items)
            assertNull(pendingStore.load(recordKeyOne))
            val putEntries = Json.parseToJsonElement(service.observedJson()).jsonObject
                .getValue("observed").jsonArray.map { it.jsonObject }
                .filter { it.getValue("method").jsonPrimitive.content == "PUT" }
            assertEquals(2, putEntries.size)
            assertEquals(
                putEntries.first().getValue("requestBody").jsonPrimitive.content,
                putEntries.last().getValue("requestBody").jsonPrimitive.content,
                "重试必须复用同一 writeId 与密文信封",
            )
            assertEquals(
                pendingOne,
                remoteJson.decodeFromString(
                    EncryptedRecordWriteRequest.serializer(),
                    putEntries.last().getValue("requestBody").jsonPrimitive.content,
                ),
            )

            // 2) 提交后回执丢失：恢复识别服务端已有同一信封的结果，不再发送 PUT、不重复创建。
            val recordKeyTwo = EncryptedRecordKey(OTHER_BINDING)
            val itemTwo = fixtureManual(
                id = "manual_pending02",
                revision = "rev_pending_02",
                title = "虚构待提交：回执丢失",
            )
            service.fault("""{"dropNextWriteAfterCommit":true}""")
            val lossyClient = EncryptedPersonalSyncClient(
                PersonalSyncCipher(keyStore),
                service.store(maxAttempts = 1, retryDelayMillis = 0),
                recordKeyTwo,
                pendingStore,
            )
            val lost = assertIs<EncryptedManualAssignmentOutcome.Failed>(
                EncryptedManualAssignmentSync(lossyClient).applyPut(
                    0,
                    RemoteManualAssignmentPut(baseRevision = null, item = itemTwo),
                ),
            )
            assertEquals(RemoteFailureKind.NETWORK, lost.failure.kind)
            assertNotNull(pendingStore.load(recordKeyTwo))
            assertEquals(2, service.summary().intValue("acceptedWrites"))
            val writesBeforeResume = service.summary().intValue("writeRequests")
            val reconciled = assertNotNull(
                assertIs<RemoteCall.Ok<EncryptedManualAssignmentSnapshot?>>(
                    EncryptedManualAssignmentSync(
                        EncryptedPersonalSyncClient(
                            PersonalSyncCipher(keyStore),
                            service.store(maxAttempts = 1, retryDelayMillis = 0),
                            recordKeyTwo,
                            pendingStore,
                        ),
                    ).resumePending(),
                ).value,
            )
            assertEquals(1L, reconciled.recordVersion)
            assertEquals(listOf(itemTwo), reconciled.items)
            assertNull(pendingStore.load(recordKeyTwo))
            assertEquals(2, service.summary().intValue("acceptedWrites"))
            assertEquals(
                writesBeforeResume,
                service.summary().intValue("writeRequests"),
                "回执丢失恢复不应再发 PUT",
            )

            // 3) 放弃待提交（不发送网络请求）。
            val recordKeyThree = EncryptedRecordKey(THIRD_BINDING)
            val discardEnvelope = assertIs<RemoteCall.Ok<EncryptedEnvelope>>(
                PersonalSyncCipher(key).seal(
                    PersonalSyncPayloadPolicy.build(listOf(itemOne)),
                    recordKeyThree,
                    baseVersion = 0,
                ),
            ).value
            pendingStore.save(
                recordKeyThree,
                EncryptedRecordWriteRequest(0, discardEnvelope, "write_fixture_discard_pending_01"),
            )
            val writesBeforeDiscard = service.summary().intValue("writeRequests")
            val discardClient = EncryptedPersonalSyncClient(
                PersonalSyncCipher(keyStore),
                service.store(maxAttempts = 1, retryDelayMillis = 0),
                recordKeyThree,
                pendingStore,
            )
            assertIs<RemoteCall.Ok<Unit>>(discardClient.discardPending())
            assertNull(pendingStore.load(recordKeyThree))
            assertEquals(writesBeforeDiscard, service.summary().intValue("writeRequests"))
            assertEquals(0, service.summary().intValue("plaintextTrapHits"))
        }
    }

    @Test
    fun personalSyncKeyCodecRoundTripsAndRejectsInvalidPayloads() = runBlocking {
        val key = PersonalSyncKey.generate()
        val raw = key.copyRawKey()
        val encoded = PersonalSyncKeyCodec.encode(key)
        val decoded = PersonalSyncKeyCodec.decode(encoded)
        assertEquals(key.keyId, decoded.keyId)
        assertTrue(raw.contentEquals(decoded.copyRawKey()))
        raw.fill(0)

        // 篡改魔数、截断、任意短字节都必须失败，而不是返回另一把密钥。
        val badMagic = encoded.copyOf().also { it[0] = 'X'.code.toByte() }
        listOf(badMagic, byteArrayOf(1, 2, 3), encoded.copyOf(encoded.size - 1))
            .forEach { bytes ->
                assertFailsWith<IllegalArgumentException>("无效密钥编码应被拒绝") {
                    PersonalSyncKeyCodec.decode(bytes)
                }
            }
        encoded.fill(0)
    }
}
