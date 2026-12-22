package team.bjtuss.bjtuselfservice.shared.agent.remote

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toInstant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import team.bjtuss.bjtuselfservice.shared.agent.AgentDatasetPart
import team.bjtuss.bjtuselfservice.shared.agent.agentDatasetFromJson
import team.bjtuss.bjtuselfservice.shared.agent.buildAgentDataset
import team.bjtuss.bjtuselfservice.shared.agent.loadAgentSnapshot
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatBooking
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservationStatus
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.saveLibrarySeatBookings
import team.bjtuss.bjtuselfservice.shared.sync.RefreshSource
import team.bjtuss.bjtuselfservice.shared.sync.RefreshStatus

/** 与 Site 模板共用 fixtures：两端对同一份虚构样例的理解必须一致。 */
class RemoteProtocolContractTest {
    private val fixtures = File("../remote-site-template/fixtures")

    private fun fixture(name: String) = File(fixtures, name).readText()

    @Test
    fun snapshotFixtureRoundTripsWithoutLosingFields() {
        val text = fixture("snapshot-v2.json")
        val snapshot = remoteJson.decodeFromString(RemoteSnapshot.serializer(), text)
        assertEquals(REMOTE_SNAPSHOT_SCHEMA_VERSION, snapshot.schemaVersion)
        assertEquals(42, snapshot.sequence)
        assertEquals(1792530000, snapshot.sources.getValue("homework").fetchedAt)
        assertNull(snapshot.sources.getValue("citel").fetchedAt)
        assertTrue(snapshot.data.keys.all { it in snapshot.scopes }, "data 只含已授权范围")
        val encoded = remoteJson.encodeToJsonElement(RemoteSnapshot.serializer(), snapshot).jsonObject
        assertEquals(Json.parseToJsonElement(text).jsonObject.keys, encoded.keys)
    }

    @Test
    fun wireNamesMatchTheTemplate() {
        val protocol = fixture("../src/protocol.js")
        RefreshSource.entries.forEach { assertTrue("\"${it.wire}\"" in protocol, "Site 模板缺少来源 ${it.wire}") }
        RefreshStatus.entries.forEach { assertTrue("\"${it.wire}\"" in protocol, "Site 模板缺少状态 ${it.wire}") }
        RemoteScope.entries.forEach { assertTrue("\"${it.wire}\"" in protocol, "Site 模板缺少范围 ${it.wire}") }
        listOf(RemoteOperation.QUERY, RemoteOperation.REFRESH_ALL, RemoteOperation.CITEL_PROBLEM, RemoteOperation.MAIL_MESSAGE)
            .forEach { assertTrue("\"$it\"" in protocol) }
        assertTrue("PROTOCOL_VERSION = $REMOTE_PROTOCOL_VERSION;" in protocol)
        assertTrue("SNAPSHOT_SCHEMA_VERSION = $REMOTE_SNAPSHOT_SCHEMA_VERSION;" in protocol)
        assertTrue("MANUAL_ASSIGNMENT_SCHEMA_VERSION = $REMOTE_MANUAL_ASSIGNMENT_SCHEMA_VERSION;" in protocol)
        assertTrue("USER_STATE_SCHEMA_VERSION = $REMOTE_USER_STATE_SCHEMA_VERSION;" in protocol)
        assertEquals(setOf("schedule", "exams", "assignments"), RemoteScope.DEFAULT.map { it.wire }.toSet())
    }

    @Test
    fun userStateRoundTripsWithTheSiteFieldNames() {
        val state = RemoteUserState(
            assignmentOverrides = listOf(RemoteAssignmentOverride("course_platform:10:20", "ignored", 1_792_540_800_000)),
            playbackProgress = listOf(RemotePlaybackProgress("playback:12:34", 120_000, 300_000, 1_792_540_800_001)),
        )
        val encoded = remoteJson.encodeToJsonElement(RemoteUserState.serializer(), state).jsonObject
        assertEquals(setOf("protocolVersion", "schemaVersion", "assignmentOverrides", "playbackProgress"), encoded.keys)
        val override = encoded.getValue("assignmentOverrides").jsonArray.single().jsonObject
        assertEquals(setOf("assignmentKey", "state", "updatedAt"), override.keys)
        val progress = encoded.getValue("playbackProgress").jsonArray.single().jsonObject
        assertEquals(setOf("lessonKey", "positionMs", "durationMs", "updatedAt"), progress.keys)
        assertEquals(state, remoteJson.decodeFromJsonElement(RemoteUserState.serializer(), encoded))
    }

    @Test
    fun manualAssignmentsFixtureRoundTripsAndVersionMismatchRequestsServerUpdate() {
        val data = remoteJson.parseToJsonElement(fixture("manual-assignments-v2.json")).jsonObject
        val put = remoteJson.decodeFromJsonElement(RemoteManualAssignmentPut.serializer(), data.getValue("put"))
        val delete = remoteJson.decodeFromJsonElement(RemoteManualAssignmentDelete.serializer(), data.getValue("delete"))
        val payload = data.getValue("list").jsonObject
        val list = assertIs<RemoteCall.Ok<RemoteManualAssignmentList>>(decodeRemoteManualAssignments(payload)).value
        assertNull(put.baseRevision)
        assertEquals(put.item.id, delete.id)
        assertEquals(put.item.revision, delete.baseRevision)
        assertEquals(put.item.copy(deleted = true, revision = delete.revision, updatedAt = 1792540920L), list.items.single())
        assertEquals(data.getValue("put"), remoteJson.encodeToJsonElement(RemoteManualAssignmentPut.serializer(), put))
        assertEquals(data.getValue("delete"), remoteJson.encodeToJsonElement(RemoteManualAssignmentDelete.serializer(), delete))
        assertEquals(payload, remoteJson.encodeToJsonElement(RemoteManualAssignmentList.serializer(), list))
        val mismatch = assertIs<RemoteCall.Failure>(decodeRemoteManualAssignments(JsonObject(payload + ("schemaVersion" to JsonPrimitive(1)))))
        assertEquals(RemoteFailureKind.PROTOCOL_MISMATCH, mismatch.kind)
        assertEquals("请更新服务端", mismatch.message)
        val duplicate = JsonObject(payload + ("items" to kotlinx.serialization.json.JsonArray(payload.getValue("items").jsonArray.let { it + it })))
        assertEquals("bad_response", assertIs<RemoteCall.Failure>(decodeRemoteManualAssignments(duplicate)).code)
        val incomplete = JsonObject(payload + ("items" to kotlinx.serialization.json.JsonArray(
            payload.getValue("items").jsonArray.map { JsonObject(it.jsonObject - "completed") },
        )))
        assertEquals("bad_response", assertIs<RemoteCall.Failure>(decodeRemoteManualAssignments(incomplete)).code)
    }

    @Test
    fun manualProjectionMatchesSharedAgentFixtureWithoutChangingSchemaTwoSnapshot() {
        val input = remoteJson.parseToJsonElement(fixture("manual-assignments-v2.json")).jsonObject.getValue("put")
        val item = remoteJson.decodeFromJsonElement(RemoteManualAssignmentPut.serializer(), input).item
        val fixture = agentDatasetFromJson(remoteJson.parseToJsonElement(fixture("agent-query/dataset.json")).jsonObject.getValue("data").jsonObject)
        val expected = fixture.assignments!!.items.single { it.source == "manual" }
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver)
        val cache = CacheStore(driver)
        try {
            val date = LocalDate(2026, 10, 22)
            val now = Instant.fromEpochSeconds(item.createdAt)
            val before = loadAgentSnapshot(cache, "fixture-account", date)
            cache.saveManualAssignment("fixture-account", item, null)
            val snapshot = loadAgentSnapshot(cache, "fixture-account", date)
            val local = buildAgentDataset(snapshot, setOf(AgentDatasetPart.ASSIGNMENTS), date, date, now)
            assertEquals(expected, local.assignments!!.items.single())
            fun remoteSnapshotContent(input: team.bjtuss.bjtuselfservice.shared.agent.AgentSnapshot) =
                buildRemoteSnapshotContent(input, setOf(RemoteScope.ASSIGNMENTS), emptyMap(), { null }, now)
            assertEquals(remoteSnapshotContent(before), remoteSnapshotContent(snapshot))
            assertFalse("manual" in remoteSnapshotContent(snapshot).data.toString())
        } finally { cache.close() }
    }

    @Test
    fun pairRequestAndTaskResultFixturesDecode() {
        val pair = remoteJson.decodeFromString(RemotePairRequest.serializer(), fixture("pair-request-v1.json"))
        assertEquals(REMOTE_PROTOCOL_VERSION, pair.protocolVersion)
        assertEquals(remoteSchoolAccountHash("https://site.example", "20990001"), pair.schoolAccountHash)
        assertEquals(RemoteScope.DEFAULT.map { it.wire }, pair.scopes)
        val result = remoteJson.decodeFromString(RemoteTaskResult.serializer(), fixture("task-result-v1.json"))
        assertEquals(RemoteTaskStatus.PARTIAL, result.status)
        assertNull(result.error)
        assertTrue("refresh" in result.result)
    }

    @Test
    fun pollResponseToleratesNewFieldsAndEmptyTask() {
        val poll = remoteJson.decodeFromString(RemotePollResponse.serializer(),
            """{"protocolVersion":1,"serverTime":5,"scopesRevision":2,"task":null,"futureField":true}""")
        assertNull(poll.task)
        val task = remoteJson.decodeFromString(RemotePollResponse.serializer(),
            """{"protocolVersion":1,"serverTime":5,"task":{"requestId":"req_x","deviceId":"dev_x","accountBindingId":"bind_x",
               "operation":"refresh_all","arguments":{},"createdAt":1,"expiresAt":2,"status":"running","attempt":1,
               "leaseId":"lease_x","leaseUntil":3,"result":null,"resultCleared":false}}""").task!!
        assertEquals("lease_x", task.leaseId)
        assertEquals(JsonObject(emptyMap()), task.arguments)
    }

    @Test
    fun pairResponseNeverPrintsTheToken() {
        val response = RemotePairResponse(1, "dev_x", "bjtud_secretsecretsecret", "bind_x", listOf("schedule"))
        assertFalse("bjtud_secret" in response.toString())
    }

    @Test
    fun remoteSnapshotLibraryScopeIsOptionalAndDefaultsOff() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver)
        val cache = CacheStore(driver)
        try {
            val zone = kotlinx.datetime.TimeZone.of("Asia/Shanghai")
            fun ms(text: String) = kotlinx.datetime.LocalDateTime.parse(text).toInstant(zone).toEpochMilliseconds()
            saveLibrarySeatBookings(cache, "fixture-account", listOf(
                LibrarySeatBooking(
                    id = 9001, roomName = "第一自习室（5层）", seatNum = "042",
                    startEpochMillis = ms("2026-12-18T14:00"), endEpochMillis = ms("2026-12-18T16:00"),
                    createdAtEpochMillis = ms("2026-12-18T08:05"),
                    status = LibrarySeatReservationStatus.WAIT_CHECK_IN,
                ),
            ))
            val snapshot = loadAgentSnapshot(cache, "fixture-account", LocalDate(2026, 12, 18))
            val now = Instant.parse("2026-12-18T05:00:00Z")
            val defaults = buildRemoteSnapshotContent(snapshot, RemoteScope.DEFAULT, emptyMap(), { null }, now)
            assertFalse("library" in defaults.data)
            assertFalse("library" in RemoteScope.DEFAULT.map { it.wire })
            val withLibrary = buildRemoteSnapshotContent(snapshot, setOf(RemoteScope.LIBRARY), emptyMap(), { null }, now)
            val libraryText = withLibrary.data.getValue("library").toString()
            assertTrue("第一自习室（5层）" in libraryText)
            assertTrue("2026-12-18（周五）14:20" in libraryText)
            assertTrue("advance_rule" in libraryText)
        } finally {
            cache.close()
        }
    }

    @Test
    fun remoteSnapshotSelectionScheduleIsOptionalAndStripsStudentName() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver)
        val cache = CacheStore(driver)
        try {
            val now = Instant.parse("2026-12-22T01:05:14Z")
            val today = LocalDate(2026, 12, 22)
            // 没有选课课表时，schedule 不出现 selectionSchedule，保持与旧快照兼容
            val withoutSelection = buildRemoteSnapshotContent(
                loadAgentSnapshot(cache, "fixture-account", today),
                setOf(RemoteScope.SCHEDULE),
                emptyMap(),
                { null },
                now,
            )
            assertFalse("selectionSchedule" in withoutSelection.data.getValue("schedule").jsonObject)

            // 写入选课课表富快照（含置入与未抽中），即使没有校历也能作为可选字段上传，且自动过滤未抽中、剔除学生姓名
            val parsed = team.bjtuss.bjtuselfservice.shared.domain.calendar.ParsedSelectionSchedule(
                student = "真实姓名不应上传",
                semester = "2026-2027-2",
                campus = "海淀校区",
                courses = listOf(
                    team.bjtuss.bjtuselfservice.shared.domain.calendar.SelectionCourseEntry(
                        seq = 1, code = "B101", section = "01", name = "数据结构", status = "置入", credits = 4.0,
                    ),
                    team.bjtuss.bjtuselfservice.shared.domain.calendar.SelectionCourseEntry(
                        seq = 2, code = "G202", section = "02", name = "网球", status = "未抽中", credits = 1.0,
                    ),
                ),
            )
            cache.putMetadata(
                "fixture-account",
                team.bjtuss.bjtuselfservice.shared.data.course.SELECTION_SCHEDULE_CACHE_KEY,
                team.bjtuss.bjtuselfservice.shared.domain.calendar.selectionScheduleCompactJson.encodeToString(
                    team.bjtuss.bjtuselfservice.shared.domain.calendar.ParsedSelectionSchedule.serializer(),
                    parsed,
                ),
            )
            val withSelection = buildRemoteSnapshotContent(
                loadAgentSnapshot(cache, "fixture-account", today),
                setOf(RemoteScope.SCHEDULE),
                emptyMap(),
                { null },
                now,
            )
            val scheduleObj = withSelection.data.getValue("schedule").jsonObject
            assertTrue("selectionSchedule" in scheduleObj)
            val selObj = scheduleObj.getValue("selectionSchedule").jsonObject
            assertEquals("", selObj.getValue("meta").jsonObject.getValue("student").toString().trim('"'))
            assertEquals(1, selObj.getValue("courses").jsonArray.size)
            assertFalse("真实姓名不应上传" in withSelection.data.toString())
            assertFalse("网球" in withSelection.data.toString())
        } finally {
            cache.close()
        }
    }
}
