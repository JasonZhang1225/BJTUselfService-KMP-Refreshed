package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpMethod
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpResponse
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

class LibrarySeatRuleRemoteTest {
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

    private fun nowAt(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int = 0,
    ): Instant = Instant.fromEpochMilliseconds(bj(year, month, day, hour, minute, second))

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

    private fun isDetail(url: String): Boolean = "data/apps/seat/violation?" in url

    private fun isList(url: String, type: Int): Boolean =
        "data/apps/seat/reservelist" in url && "type=$type&" in url

    private val officialSeatConfig =
        """{"deptId":24676,"isPosition":8,"maxCancelPerDay":3,"maxCancelPerWeek":10,"violationType":1,"violateTimes":3,"violationLimitDay":14,"violationLimitDuration":7,"openAutoRemoveBlackList":0}"""

    private fun indexOk(): String =
        """{"success":true,"data":{"seatConfig":$officialSeatConfig,"curReserves":[]}}"""

    private fun page(records: String, exitNextPage: Boolean = false): String =
        """{"data":{"reserveList":[$records],"showQrCode":0,"exitNextPage":$exitNextPage},"success":true}"""

    private fun cancelJson(
        id: Long,
        occurred: Long,
        status: Int = 7,
        type: Int = -1,
    ): String {
        val insert = occurred - 300_000
        return """{"deptId":24676,"endTime":${occurred + 3_600_000},"expireTime":${occurred + 1_200_000},""" +
            """"firstLevelName":"第四自习室（2层）","id":$id,"inserttime":$insert,"learnDuration":0,""" +
            """"pushFormUserId":0,"rDeptId":24676,"roomId":15,"seatNum":"187","secondLevelName":"",""" +
            """"sortTime":$occurred,"startTime":$occurred,"status":$status,"thirdLevelName":"",""" +
            """"today":"2026-11-27","type":$type,"uid":10001,"updatetime":$occurred}"""
    }

    private fun violationJson(
        id: Long,
        occurred: Long,
        type: Int,
        status: Int = 0,
    ): String {
        val insert = occurred - 2_400_000
        return """{"deptId":24676,"endTime":${occurred + 3_600_000},"expireTime":${occurred + 1_200_000},""" +
            """"firstLevelName":"第二自习室（5层）","id":$id,"inserttime":$insert,"learnDuration":0,""" +
            """"pushFormUserId":0,"rDeptId":24676,"roomId":13,"seatNum":"159","secondLevelName":"",""" +
            """"sortTime":$occurred,"startTime":${occurred - 3_600_000},"status":$status,""" +
            """"thirdLevelName":"","today":"2026-12-16","type":$type,"uid":10001,"updatetime":$insert}"""
    }

    @Test
    fun remoteFetchesRuleOverviewReadOnlyAndCombinesRecords() = runBlocking {
        val cancelAtMs = bj(2026, 12, 17, 8, 0, 0)
        val violationSortMs = bj(2026, 12, 16, 9, 0, 0)
        val violationDetailMs = bj(2026, 12, 16, 9, 0, 1)
        val transport = RecordingTransport { req ->
            when {
                isIndex(req.url) -> ok(indexOk(), req.url)
                isList(req.url, 7) -> ok(page(cancelJson(900010, cancelAtMs)), req.url)
                isList(req.url, 8) -> ok(page(violationJson(900002, violationSortMs, 0)), req.url)
                isDetail(req.url) -> ok(
                    """{"data":{"viLog":{"deptId":24676,"id":9239,"inserttime":$violationDetailMs,""" +
                        """"reserveId":900002,"status":0,"today":"2026-12-16","type":0,""" +
                        """"uid":10001,"updatetime":$violationDetailMs}},"success":true}""",
                    req.url,
                )
                else -> error("Unexpected URL: ${req.url}")
            }
        }
        val overview = SchoolLibrarySeatRemoteDataSource(transport)
            .fetchRuleOverview(nowAt(2026, 12, 17, 12, 0, 0))

        assertFalse(overview.hasLoadFailure)
        assertFalse(overview.isPartial)
        assertEquals(1, overview.cancellation.cancelledToday)
        assertEquals(1, overview.cancellation.cancelledThisWeek)
        assertEquals(2, overview.cancellation.remainingToday)
        assertEquals(9, overview.cancellation.remainingThisWeek)
        assertFalse(overview.cancellation.dailyLimitReached)
        assertEquals(LibrarySeatViolationRuleMode.ROLLING_DAYS, overview.violation.mode)
        assertEquals(1, overview.violation.countInWindow)
        assertEquals(3, overview.violation.limit)
        assertEquals(2, overview.violation.remaining)
        assertFalse(overview.violation.limitReached)
        assertFalse(overview.violation.restricted)

        assertEquals(2, overview.records.size)
        assertEquals(1, overview.cancellationRecords.size)
        assertEquals(1, overview.violationRecords.size)
        val first = overview.records[0]
        assertEquals(LibrarySeatRuleRecordKind.CANCELLED, first.kind)
        assertEquals(cancelAtMs, first.occurredAtEpochMillis)
        val second = overview.records[1]
        assertEquals(LibrarySeatRuleRecordKind.VIOLATION, second.kind)
        assertEquals(violationDetailMs, second.occurredAtEpochMillis)
        assertEquals(LibrarySeatViolationType.NO_CHECK_IN, second.violationType)
        assertEquals(violationDetailMs, second.violationDeadlineEpochMillis)
        assertEquals("未在规定时间内签到", second.statusLabel)
        assertTrue(second.detailLoaded)

        assertTrue(transport.requests.all { it.method == SchoolHttpMethod.GET })
        val listRequests = transport.requests.filter { "reservelist" in it.url }
        assertEquals(2, listRequests.size)
        assertTrue(
            listRequests.any {
                "type=7&" in it.url && "indexId=0" in it.url && "pageSize=50" in it.url &&
                    "showQrCode=0" in it.url && "fidEnc=c46c3509f846a4b9" in it.url
            },
        )
        assertTrue(listRequests.any { "type=8&" in it.url })
        assertEquals(
            1,
            transport.requests.count { isDetail(it.url) && "reserveId=900002" in it.url },
        )
    }

    @Test
    fun remotePaginatesReserveListWithIndexCursorUntilExitNextPageFalse() = runBlocking {
        val t0 = bj(2026, 12, 17, 10, 0, 0)
        val type7IndexIds = mutableListOf<String>()
        val transport = RecordingTransport { req ->
            when {
                isIndex(req.url) -> ok(indexOk(), req.url)
                isList(req.url, 7) -> {
                    val indexId = req.url.substringAfter("indexId=").substringBefore("&")
                    type7IndexIds += indexId
                    when (indexId) {
                        "0" -> ok(
                            page(
                                cancelJson(900021, t0) + "," + cancelJson(900020, t0 - 3_600_000),
                                exitNextPage = true,
                            ),
                            req.url,
                        )
                        "900020" -> ok(
                            page(cancelJson(900019, t0 - 7_200_000), exitNextPage = false),
                            req.url,
                        )
                        else -> error("Unexpected indexId: $indexId")
                    }
                }
                isList(req.url, 8) -> ok(page(""), req.url)
                else -> error("Unexpected URL: ${req.url}")
            }
        }
        val overview = SchoolLibrarySeatRemoteDataSource(transport)
            .fetchRuleOverview(nowAt(2026, 12, 17, 12, 0, 0))
        assertEquals(listOf("0", "900020"), type7IndexIds)
        assertEquals(3, overview.cancellationRecords.size)
        assertTrue(overview.cancellationsComplete)
        assertFalse(overview.cancellationsLoadFailed)
        assertEquals(listOf(900021L, 900020L, 900019L), overview.cancellationRecords.map { it.id })
    }

    @Test
    fun remoteStopsPagingWhenCursorDoesNotAdvance() = runBlocking {
        val t = bj(2026, 12, 17, 10, 0, 0)
        val transport = RecordingTransport { req ->
            when {
                isIndex(req.url) -> ok(indexOk(), req.url)
                isList(req.url, 7) -> ok(page(cancelJson(900031, t), exitNextPage = true), req.url)
                isList(req.url, 8) -> ok(page(""), req.url)
                else -> error("Unexpected URL: ${req.url}")
            }
        }
        val overview = SchoolLibrarySeatRemoteDataSource(transport)
            .fetchRuleOverview(nowAt(2026, 12, 17, 12, 0, 0))
        assertFalse(overview.cancellationsComplete)
        assertFalse(overview.cancellationsLoadFailed)
        assertEquals(1, overview.cancellationRecords.size)
        assertEquals(2, transport.requests.count { "reservelist" in it.url && "type=7&" in it.url })
    }
}
