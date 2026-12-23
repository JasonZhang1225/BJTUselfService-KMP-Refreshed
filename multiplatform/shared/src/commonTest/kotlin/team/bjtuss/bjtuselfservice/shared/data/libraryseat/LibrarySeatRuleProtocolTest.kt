package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpMethod
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpResponse
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class LibrarySeatRuleProtocolTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun bj(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int = 0,
    ): Long = LocalDateTime(year, month, day, hour, minute, second)
        .toInstant(SchoolTimeZone)
        .toEpochMilliseconds()

    private fun cancelAt(id: Long, occurredAt: Long): LibrarySeatRuleRecord = LibrarySeatRuleRecord(
        id = id,
        kind = LibrarySeatRuleRecordKind.CANCELLED,
        roomId = 12,
        roomName = "第一自习室（5层）",
        seatNum = "001",
        reservationDate = null,
        startTimeEpochMillis = 0,
        endTimeEpochMillis = 0,
        createdAtEpochMillis = 0,
        updatedAtEpochMillis = occurredAt,
        occurredAtEpochMillis = occurredAt,
    )

    private fun violationAt(
        id: Long,
        occurredAt: Long,
        type: LibrarySeatViolationType = LibrarySeatViolationType.NO_CHECK_IN,
    ): LibrarySeatRuleRecord = LibrarySeatRuleRecord(
        id = id,
        kind = LibrarySeatRuleRecordKind.VIOLATION,
        roomId = 13,
        roomName = "第二自习室（5层）",
        seatNum = "159",
        reservationDate = null,
        startTimeEpochMillis = 0,
        endTimeEpochMillis = 0,
        createdAtEpochMillis = 0,
        updatedAtEpochMillis = 0,
        occurredAtEpochMillis = occurredAt,
        violationType = type,
    )

    private class RecordingTransport(
        private val handler: suspend (SchoolHttpRequest) -> SchoolHttpResponse,
    ) : SchoolHttpTransport {
        val requests = mutableListOf<SchoolHttpRequest>()

        override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse =
            executeWithoutRedirects(request)

        override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse {
            requests += request
            return handler(request)
        }

        override fun clearSession() = Unit
    }

    private fun ok(body: String, url: String): SchoolHttpResponse = SchoolHttpResponse(
        statusCode = 200,
        headers = emptyMap(),
        body = body.encodeToByteArray(),
        finalUrl = url,
    )

    private fun httpError(code: Int, url: String): SchoolHttpResponse = SchoolHttpResponse(
        statusCode = code,
        headers = emptyMap(),
        body = ByteArray(0),
        finalUrl = url,
    )

    private fun isIndex(url: String): Boolean = "data/apps/seat/index" in url

    private fun isViolationDetail(url: String): Boolean = "data/apps/seat/violation?" in url

    private fun isReserveList(url: String, type: Int): Boolean =
        "data/apps/seat/reservelist" in url && "type=$type&" in url

    private fun indexOkJson(
        seatConfigJson: String =
            """{"deptId":24676,"isPosition":8,"maxCancelPerDay":3,"maxCancelPerWeek":10,"violationType":1,"violateTimes":3,"violationLimitDay":14,"violationLimitDuration":7,"openAutoRemoveBlackList":0}""",
    ): String = """{"success":true,"data":{"seatConfig":$seatConfigJson,"curReserves":[]}}"""

    private fun reservePageJson(
        recordsJson: String,
        exitNextPage: Boolean,
    ): String =
        """{"data":{"reserveList":[$recordsJson],"showQrCode":0,"exitNextPage":$exitNextPage},"success":true}"""

    private fun cancelJson(
        id: Long,
        occurred: Long,
        status: Int = 7,
        type: Int = -1,
        roomName: String = "第四自习室（2层）",
        seatNum: String = "187",
        today: String = "2026-11-27",
    ): String {
        val insert = occurred - 300_000
        val expire = occurred + 1_200_000
        val end = occurred + 3_600_000
        return """{"deptId":24676,"endTime":$end,"expireTime":$expire,"firstLevelName":"$roomName","id":$id,""" +
            """"inserttime":$insert,"learnDuration":0,"pushFormUserId":0,"rDeptId":24676,"roomId":15,""" +
            """"seatNum":"$seatNum","secondLevelName":"","sortTime":$occurred,"startTime":$occurred,""" +
            """"status":$status,"thirdLevelName":"","today":"$today","type":$type,"uid":10001,""" +
            """"updatetime":$occurred}"""
    }

    private fun violationJson(
        id: Long,
        occurred: Long,
        type: Int,
        status: Int = 0,
        roomName: String = "第二自习室（5层）",
        seatNum: String = "159",
        today: String = "2026-12-16",
    ): String {
        val insert = occurred - 2_400_000
        val expire = occurred + 1_200_000
        val end = occurred + 3_600_000
        val start = occurred - 3_600_000
        return """{"deptId":24676,"endTime":$end,"expireTime":$expire,"firstLevelName":"$roomName","id":$id,""" +
            """"inserttime":$insert,"learnDuration":0,"pushFormUserId":0,"rDeptId":24676,"roomId":13,""" +
            """"seatNum":"$seatNum","secondLevelName":"","sortTime":$occurred,"startTime":$start,""" +
            """"status":$status,"thirdLevelName":"","today":"$today","type":$type,"uid":10001,""" +
            """"updatetime":$insert}"""
    }

    // ---------------------------------------------------------------------
    // 解析
    // ---------------------------------------------------------------------

    @Test
    fun parseReserveListPageParsesRealCancelAndViolationSamples() {
        val cancelRoot = json.parseToJsonElement(
            """
            {
              "data": {
                "reserveList": [
                  {
                    "deptId": 24676,
                    "endTime": 1795794900000,
                    "expireTime": 1795774800000,
                    "firstLevelName": "第四自习室（2层）",
                    "id": 900001,
                    "inserttime": 1795768231000,
                    "learnDuration": 0,
                    "pushFormUserId": 0,
                    "rDeptId": 24676,
                    "roomId": 15,
                    "seatNum": "187",
                    "secondLevelName": "",
                    "sortTime": 1795768613000,
                    "startTime": 1795773600000,
                    "status": 7,
                    "thirdLevelName": "",
                    "today": "2026-11-27",
                    "type": -1,
                    "uid": 10001,
                    "updatetime": 1795768613000,
                    "unknownFutureField": {"nested": true}
                  },
                  {"id": 900099, "seatNum": "  "},
                  {"seatNum": "188"}
                ],
                "showQrCode": 0,
                "exitNextPage": true
              },
              "success": true
            }
            """.trimIndent(),
        ) as JsonObject

        val page = assertNotNull(parseReserveListPage(cancelRoot))
        assertTrue(page.exitNextPage)
        assertEquals(0, page.showQrCode)
        assertEquals(1, page.records.size)
        val raw = page.records.single()
        assertEquals(900001L, raw.id)
        assertEquals("第四自习室（2层）", raw.roomName)
        assertEquals(15L, raw.roomId)
        assertEquals("187", raw.seatNum)
        assertEquals(7, raw.status)
        assertEquals(-1, raw.type)

        val record = raw.toRuleRecord(LibrarySeatRuleRecordKind.CANCELLED)
        assertEquals(LibrarySeatRuleRecordKind.CANCELLED, record.kind)
        assertEquals("第四自习室（2层）", record.roomName)
        assertEquals("187", record.seatNum)
        assertEquals(LocalDate(2026, 11, 27), record.reservationDate)
        // 实测已取消记录的 updatetime == sortTime 即取消时间（inserttime 为预约创建时间）。
        assertEquals(bj(2026, 11, 27, 16, 36, 53), record.occurredAtEpochMillis)
        assertEquals(1795768231000L, record.createdAtEpochMillis)
        assertEquals(7, record.originalStatus)
        assertEquals("已取消", record.statusLabel)
        assertTrue(record.isCancellation)
        assertFalse(record.detailLoaded)

        val violationRoot = json.parseToJsonElement(
            """
            {
              "data": {
                "reserveList": [
                  {
                    "deptId": 24676,
                    "endTime": 1782468000000,
                    "expireTime": 1782451818000,
                    "firstLevelName": "第二自习室（5层）",
                    "id": 900002,
                    "inserttime": 1782450618000,
                    "learnDuration": 0,
                    "pushFormUserId": 0,
                    "rDeptId": 24676,
                    "roomId": 13,
                    "seatNum": "159",
                    "secondLevelName": "",
                    "sortTime": 1782451819000,
                    "startTime": 1782432000000,
                    "status": 0,
                    "thirdLevelName": "",
                    "today": "2026-06-26",
                    "type": 0,
                    "uid": 10001,
                    "updatetime": 1782450618000,
                    "description": "未知字段"
                  }
                ],
                "showQrCode": 1,
                "exitNextPage": false
              },
              "success": true
            }
            """.trimIndent(),
        ) as JsonObject

        val violationPage = assertNotNull(parseReserveListPage(violationRoot))
        assertFalse(violationPage.exitNextPage)
        val violationRaw = violationPage.records.single()
        assertEquals(0, violationRaw.type)
        // 违约记录无详情时退回 sortTime 作为事件时间，原因码取列表 type。
        val fallbackRecord = violationRaw.toRuleRecord(LibrarySeatRuleRecordKind.VIOLATION)
        assertEquals(LibrarySeatRuleRecordKind.VIOLATION, fallbackRecord.kind)
        assertEquals(bj(2026, 6, 26, 13, 30, 19), fallbackRecord.occurredAtEpochMillis)
        assertEquals(bj(2026, 6, 26, 13, 10, 18), fallbackRecord.createdAtEpochMillis)
        assertEquals(LibrarySeatViolationType.NO_CHECK_IN, fallbackRecord.violationType)
        assertEquals("未在规定时间内签到", fallbackRecord.statusLabel)
        assertTrue(fallbackRecord.isViolation)
        assertFalse(fallbackRecord.detailLoaded)
    }

    @Test
    fun parseReserveListPageToleratesMissingFieldsStringNumbersAndUnknownTypes() {
        val root = json.parseToJsonElement(
            """
            {
              "success": true,
              "data": {
                "reserveList": [
                  {"id": 900040},
                  {"id": 900041, "seatNum": "012", "firstLevelName": "", "roomId": 7, "status": 2, "type": -1},
                  {
                    "id": "900042",
                    "seatNum": "013",
                    "firstLevelName": "第一自习室",
                    "secondLevelName": "A区",
                    "thirdLevelName": "窗边",
                    "roomId": 12,
                    "today": "not-a-date",
                    "startTime": "100",
                    "endTime": 200,
                    "expireTime": 250,
                    "inserttime": 300,
                    "updatetime": 400,
                    "sortTime": 500,
                    "status": "7",
                    "type": -1
                  }
                ]
              }
            }
            """.trimIndent(),
        ) as JsonObject

        val page = assertNotNull(parseReserveListPage(root))
        assertFalse(page.exitNextPage)
        assertNull(page.showQrCode)
        assertEquals(2, page.records.size)

        val first = page.records[0]
        assertEquals(900041L, first.id)
        assertEquals("自习室 #7", first.roomName)
        assertEquals(0L, first.insertTime)
        assertEquals(0L, first.startTime)
        assertEquals("", first.today)

        val second = page.records[1]
        assertEquals(900042L, second.id)
        assertEquals("第一自习室-A区-窗边", second.roomName)
        assertEquals(100L, second.startTime)
        assertEquals(500L, second.sortTime)
        val secondRecord = second.toRuleRecord(LibrarySeatRuleRecordKind.CANCELLED)
        assertNull(secondRecord.reservationDate)
        assertEquals(400L, secondRecord.occurredAtEpochMillis)
    }

    @Test
    fun parseViolationDetailParsesTypesReLogAndRejectsNonViolation() {
        val root = json.parseToJsonElement(
            """
            {
              "data": {
                "viLog": {
                  "deptId": 24676,
                  "id": 9239,
                  "inserttime": 1782451819000,
                  "reserveId": 900002,
                  "status": 0,
                  "today": "2026-06-26",
                  "type": 0,
                  "uid": 10001,
                  "updatetime": 1782451819000
                }
              },
              "success": true
            }
            """.trimIndent(),
        ) as JsonObject
        val detail = assertNotNull(parseViolationDetail(root))
        assertEquals(0, detail.violationType)
        assertEquals(1782451819000L, detail.occurredAtEpochMillis)
        assertNull(detail.supervisionStartEpochMillis)

        val notViolation = json.parseToJsonElement(
            """{"msg":"未找到违约记录！","success":false}""",
        ) as JsonObject
        assertNull(parseViolationDetail(notViolation))

        val type3 = json.parseToJsonElement(
            """{"data":{"viLog":{"inserttime":1782451819000,"type":3},"reLog":{"inserttime":1782451000000}},"success":true}""",
        ) as JsonObject
        val type3Detail = assertNotNull(parseViolationDetail(type3))
        assertEquals(3, type3Detail.violationType)
        assertEquals(1782451000000L, type3Detail.supervisionStartEpochMillis)

        val raw = RawReserveRecord(
            id = 900002,
            roomId = 13,
            roomName = "第二自习室（5层）",
            seatNum = "159",
            today = "2026-06-26",
            startTime = 0,
            endTime = 0,
            expireTime = 0,
            insertTime = 1782450618000,
            updateTime = 1782450618000,
            sortTime = 1782451819000,
            status = 0,
            type = 0,
        )
        val record = raw.toRuleRecord(LibrarySeatRuleRecordKind.VIOLATION, type3Detail)
        assertEquals(LibrarySeatViolationType.NO_RETURN_FROM_AWAY, record.violationType)
        assertEquals(1782451819000L, record.occurredAtEpochMillis)
        assertEquals(1782451000000L, record.supervisionStartEpochMillis)
        assertTrue(record.detailLoaded)

        val unknownRecord = raw.copy(id = 900003, type = 99, sortTime = 1782451900000)
            .toRuleRecord(
                LibrarySeatRuleRecordKind.VIOLATION,
                RawViolationDetail(99, 1782451999000, null),
            )
        assertEquals(LibrarySeatViolationType.UNKNOWN, unknownRecord.violationType)
        assertEquals("违约", unknownRecord.statusLabel)

        val fallbackRecord = raw.copy(id = 900004, type = 99, sortTime = 1782451900000)
            .toRuleRecord(LibrarySeatRuleRecordKind.VIOLATION, null)
        assertEquals(LibrarySeatViolationType.UNKNOWN, fallbackRecord.violationType)
        assertEquals(1782451900000L, fallbackRecord.occurredAtEpochMillis)
        assertFalse(fallbackRecord.detailLoaded)
    }

    @Test
    fun parseIndexSummaryParsesViolationAndCancelRulesWithDefaults() {
        val root = json.parseToJsonElement(
            """
            {
              "success": true,
              "data": {
                "seatConfig": {
                  "deptId": 24676,
                  "isPosition": 8,
                  "signDuration": 20,
                  "leaveDuration": 30,
                  "mealLeaveDuration": 120,
                  "maxCancelPerDay": 3,
                  "maxCancelPerWeek": 10,
                  "securityVerify": 0,
                  "renewal": 1,
                  "reserveBeforeDay": 1,
                  "reserveBeforeTime": "20:00",
                  "violationType": 1,
                  "violateTimes": 3,
                  "violationLimitDay": 14,
                  "violationLimitDuration": 7,
                  "openAutoRemoveBlackList": 0
                },
                "curReserves": []
              }
            }
            """.trimIndent(),
        ) as JsonObject
        val summary = assertNotNull(parseIndexSummary(root))
        val config = assertNotNull(summary.seatConfig)
        assertEquals(3, config.maxCancelPerDay)
        assertEquals(10, config.maxCancelPerWeek)
        assertEquals(1, config.violationType)
        assertEquals(3, config.violateTimes)
        assertEquals(14, config.violationLimitDay)
        assertEquals(7, config.violationLimitDuration)
        assertFalse(config.openAutoRemoveBlackList)

        val custom = json.parseToJsonElement(
            """
            {"success":true,"data":{"seatConfig":{
              "deptId":24676,"maxCancelPerDay":2,"maxCancelPerWeek":7,
              "violationType":0,"violateTimes":0,"violationLimitDay":30,
              "violationLimitDuration":10,"openAutoRemoveBlackList":1
            },"curReserves":[]}}
            """.trimIndent(),
        ) as JsonObject
        val customConfig = assertNotNull(parseIndexSummary(custom)?.seatConfig)
        assertEquals(2, customConfig.maxCancelPerDay)
        assertEquals(7, customConfig.maxCancelPerWeek)
        assertEquals(0, customConfig.violationType)
        assertEquals(0, customConfig.violateTimes)
        assertEquals(30, customConfig.violationLimitDay)
        assertEquals(10, customConfig.violationLimitDuration)
        assertTrue(customConfig.openAutoRemoveBlackList)

        val missing = json.parseToJsonElement(
            """{"success":true,"data":{"seatConfig":{"deptId":24676},"curReserves":[]}}""",
        ) as JsonObject
        val defaults = assertNotNull(parseIndexSummary(missing)?.seatConfig)
        assertEquals(3, defaults.maxCancelPerDay)
        assertEquals(10, defaults.maxCancelPerWeek)
        assertEquals(1, defaults.violationType)
        assertEquals(3, defaults.violateTimes)
        assertEquals(14, defaults.violationLimitDay)
        assertEquals(7, defaults.violationLimitDuration)
        assertFalse(defaults.openAutoRemoveBlackList)
    }

    // ---------------------------------------------------------------------
    // 规则统计：取消与违约
    // ---------------------------------------------------------------------

    @Test
    fun cancellationCountsUseBeijingNaturalDayAndIsoWeekAcrossMonthBoundary() {
        // 2027-01-01 00:30 周五（北京时间）；本周从 2026-12-28 周一开始。
        val now = bj(2027, 1, 1, 0, 30, 0)
        val records = listOf(
            cancelAt(1, bj(2026, 12, 27, 23, 59, 59)), // 上周日：上一周、上个月
            cancelAt(2, bj(2026, 12, 28, 0, 0, 0)), // 本周一 00:00，上个月
            cancelAt(3, bj(2026, 12, 31, 23, 59, 59)), // 周四，上个月
            cancelAt(4, bj(2027, 1, 1, 0, 0, 0)), // 今天 00:00
            cancelAt(5, bj(2027, 1, 1, 0, 29, 59)), // 今天
        )
        val cancellation = computeLibrarySeatRuleOverview(LibrarySeatConfig(), records, now).cancellation
        assertEquals(2, cancellation.cancelledToday)
        assertEquals(4, cancellation.cancelledThisWeek)
        assertEquals(3, cancellation.maxCancelPerDay)
        assertEquals(10, cancellation.maxCancelPerWeek)
        assertEquals(1, cancellation.remainingToday)
        assertEquals(6, cancellation.remainingThisWeek)
        assertFalse(cancellation.dailyLimitReached)
        assertFalse(cancellation.weeklyLimitReached)
        assertEquals(bj(2027, 1, 1, 0, 0, 0), cancellation.dayStartEpochMillis)
        assertEquals(bj(2027, 1, 2, 0, 0, 0), cancellation.dayEndEpochMillis)
        assertEquals(bj(2026, 12, 28, 0, 0, 0), cancellation.weekStartEpochMillis)
        assertEquals(bj(2027, 1, 4, 0, 0, 0), cancellation.weekEndEpochMillis)
    }

    @Test
    fun cancellationLimitsReachAndZeroConfigMeansUnlimited() {
        val now = bj(2026, 12, 17, 12, 0, 0)
        val today = (1L..3L).map { cancelAt(it, bj(2026, 12, 17, 8 + it.toInt(), 0, 0)) }
        val earlierThisWeek = (4L..10L).map { cancelAt(it, bj(2026, 12, 15, 9, 0, it.toInt())) }
        val records = today + earlierThisWeek
        val reached = computeLibrarySeatRuleOverview(LibrarySeatConfig(), records, now).cancellation
        assertEquals(3, reached.cancelledToday)
        assertEquals(10, reached.cancelledThisWeek)
        assertEquals(0, reached.remainingToday)
        assertEquals(0, reached.remainingThisWeek)
        assertTrue(reached.dailyLimitReached)
        assertTrue(reached.weeklyLimitReached)

        val unlimited = computeLibrarySeatRuleOverview(
            LibrarySeatConfig(maxCancelPerDay = 0, maxCancelPerWeek = 0),
            records,
            now,
        ).cancellation
        assertEquals(3, unlimited.cancelledToday)
        assertEquals(10, unlimited.cancelledThisWeek)
        assertFalse(unlimited.dailyLimitActive)
        assertFalse(unlimited.weeklyLimitActive)
        assertNull(unlimited.remainingToday)
        assertNull(unlimited.remainingThisWeek)
        assertFalse(unlimited.dailyLimitReached)
        assertFalse(unlimited.weeklyLimitReached)
    }

    @Test
    fun violationRollingWindowUsesBeijingCalendarDaysAndSevenDayRestriction() {
        val config = LibrarySeatConfig()
        val now = bj(2026, 12, 17, 12, 0, 0)
        val records = listOf(
            violationAt(1, bj(2026, 12, 2, 23, 59, 59)), // 窗口开始前
            violationAt(2, bj(2026, 12, 3, 0, 0, 0)), // 今日 - 14 天 00:00，包含
            violationAt(3, bj(2026, 12, 10, 10, 0, 0)),
            violationAt(4, bj(2026, 12, 16, 9, 0, 0)),
        )
        val atNow = computeLibrarySeatRuleOverview(config, records, now).violation
        assertEquals(LibrarySeatViolationRuleMode.ROLLING_DAYS, atNow.mode)
        assertEquals(3, atNow.countInWindow)
        assertEquals(3, atNow.limit)
        assertEquals(0, atNow.remaining)
        assertEquals(14, atNow.windowDays)
        assertEquals(bj(2026, 12, 3, 0, 0, 0), atNow.windowStartEpochMillis)
        assertEquals(bj(2026, 12, 18, 0, 0, 0), atNow.windowEndEpochMillis)
        assertTrue(atNow.limitReached)
        assertTrue(atNow.restricted)
        assertEquals(bj(2026, 12, 16, 9, 0, 0), atNow.restrictionStartEpochMillis)
        assertEquals(bj(2026, 12, 23, 9, 0, 0), atNow.restrictionEndEpochMillis)
        assertEquals(7, atNow.restrictionDurationDays)
        assertTrue(atNow.hasLimit)

        // 跨过零点：12-03 的违约滑出统计窗口，但 7 天处罚仍在生效。
        val nextDay = computeLibrarySeatRuleOverview(config, records, bj(2026, 12, 18, 0, 0, 0)).violation
        assertEquals(2, nextDay.countInWindow)
        assertEquals(1, nextDay.remaining)
        assertFalse(nextDay.limitReached)
        assertTrue(nextDay.restricted)
        assertEquals(bj(2026, 12, 16, 9, 0, 0), nextDay.restrictionStartEpochMillis)
        assertEquals(bj(2026, 12, 23, 9, 0, 0), nextDay.restrictionEndEpochMillis)

        // 处罚期结束（恰好 7×24h）即解除。
        val atBanEnd = computeLibrarySeatRuleOverview(config, records, bj(2026, 12, 23, 9, 0, 0)).violation
        assertEquals(2, atBanEnd.countInWindow)
        assertFalse(atBanEnd.limitReached)
        assertFalse(atBanEnd.restricted)
        assertNull(atBanEnd.restrictionStartEpochMillis)
        assertNull(atBanEnd.restrictionEndEpochMillis)
    }

    @Test
    fun violationRollingWindowCrossesMonthAndYearBoundary() {
        val config = LibrarySeatConfig()
        val now = bj(2027, 1, 1, 12, 0, 0)
        val records = listOf(
            violationAt(1, bj(2026, 12, 17, 23, 59, 59)),
            violationAt(2, bj(2026, 12, 18, 0, 0, 0)),
        )
        val violation = computeLibrarySeatRuleOverview(config, records, now).violation
        assertEquals(bj(2026, 12, 18, 0, 0, 0), violation.windowStartEpochMillis)
        assertEquals(bj(2027, 1, 2, 0, 0, 0), violation.windowEndEpochMillis)
        assertEquals(1, violation.countInWindow)
        assertEquals(2, violation.remaining)
        assertFalse(violation.limitReached)
        assertFalse(violation.restricted)
    }

    @Test
    fun violationWeeklyModeSuspendsRestOfWeekAndResetsMondayMidnight() {
        val config = LibrarySeatConfig(violationType = 0, violateTimes = 2)
        val records = listOf(
            violationAt(1, bj(2026, 12, 13, 23, 59, 59)), // 上一周
            violationAt(2, bj(2026, 12, 14, 0, 0, 0)), // 本周一 00:00
            violationAt(3, bj(2026, 12, 20, 10, 0, 0)), // 周日第二次违约
        )
        val sunday = computeLibrarySeatRuleOverview(config, records, bj(2026, 12, 20, 20, 0, 0)).violation
        assertEquals(LibrarySeatViolationRuleMode.WEEKLY, sunday.mode)
        assertEquals(2, sunday.countInWindow)
        assertEquals(2, sunday.limit)
        assertEquals(0, sunday.remaining)
        assertEquals(bj(2026, 12, 14, 0, 0, 0), sunday.windowStartEpochMillis)
        assertEquals(bj(2026, 12, 21, 0, 0, 0), sunday.windowEndEpochMillis)
        assertNull(sunday.windowDays)
        assertTrue(sunday.limitReached)
        assertTrue(sunday.restricted)
        assertEquals(bj(2026, 12, 20, 10, 0, 0), sunday.restrictionStartEpochMillis)
        assertEquals(bj(2026, 12, 21, 0, 0, 0), sunday.restrictionEndEpochMillis)

        val monday = computeLibrarySeatRuleOverview(config, records, bj(2026, 12, 21, 0, 0, 0)).violation
        assertEquals(0, monday.countInWindow)
        assertEquals(2, monday.remaining)
        assertEquals(bj(2026, 12, 21, 0, 0, 0), monday.windowStartEpochMillis)
        assertEquals(bj(2026, 12, 28, 0, 0, 0), monday.windowEndEpochMillis)
        assertFalse(monday.limitReached)
        assertFalse(monday.restricted)
        assertNull(monday.restrictionStartEpochMillis)
        assertNull(monday.restrictionEndEpochMillis)
    }

    @Test
    fun violationUnlimitedRulesIgnoreRecords() {
        val now = bj(2026, 12, 17, 12, 0, 0)
        val records = listOf(
            violationAt(1, bj(2026, 12, 16, 9, 0, 0)),
            violationAt(2, bj(2026, 12, 17, 9, 0, 0)),
        )
        val zeroThreshold = computeLibrarySeatRuleOverview(
            LibrarySeatConfig(violateTimes = 0),
            records,
            now,
        ).violation
        assertEquals(LibrarySeatViolationRuleMode.UNLIMITED, zeroThreshold.mode)
        assertEquals(0, zeroThreshold.countInWindow)
        assertNull(zeroThreshold.limit)
        assertNull(zeroThreshold.remaining)
        assertNull(zeroThreshold.windowStartEpochMillis)
        assertFalse(zeroThreshold.limitReached)
        assertFalse(zeroThreshold.restricted)

        val unknownMode = computeLibrarySeatRuleOverview(
            LibrarySeatConfig(violationType = 9),
            records,
            now,
        ).violation
        assertEquals(LibrarySeatViolationRuleMode.UNLIMITED, unknownMode.mode)
        assertFalse(unknownMode.restricted)
    }

    @Test
    fun overviewSortsRecordsByOccurredAtDescendingThenIdDescending() {
        val t = bj(2026, 12, 17, 9, 0, 0)
        val records = listOf(
            cancelAt(1, t - 1000),
            violationAt(2, t),
            cancelAt(3, t),
        )
        val overview = computeLibrarySeatRuleOverview(LibrarySeatConfig(), records, bj(2026, 12, 17, 12, 0, 0))
        assertEquals(listOf(3L, 2L, 1L), overview.records.map { it.id })
        assertEquals(2, overview.cancellationRecords.size)
        assertEquals(1, overview.violationRecords.size)
    }

}
