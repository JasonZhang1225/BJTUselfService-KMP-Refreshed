package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpResponse
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

class LibrarySeatRuleDegradationTest {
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

    private fun overviewAt(year: Int, month: Int, day: Int, hour: Int, minute: Int): Instant =
        Instant.fromEpochMilliseconds(bj(year, month, day, hour, minute))

    private class FakeTransport(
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

    private fun fail(code: Int, url: String): SchoolHttpResponse = SchoolHttpResponse(
        statusCode = code,
        headers = emptyMap(),
        body = ByteArray(0),
        finalUrl = url,
    )

    private fun isIndex(url: String): Boolean = "data/apps/seat/index" in url

    private fun isDetail(url: String): Boolean = "data/apps/seat/violation?" in url

    private fun isList(url: String, type: Int): Boolean =
        "data/apps/seat/reservelist" in url && "type=$type&" in url

    private fun indexOk(): String =
        """{"success":true,"data":{"seatConfig":{"deptId":24676,"isPosition":8,"maxCancelPerDay":3,"maxCancelPerWeek":10,"violationType":1,"violateTimes":3,"violationLimitDay":14,"violationLimitDuration":7,"openAutoRemoveBlackList":0},"curReserves":[]}}"""

    private fun page(records: String, exitNextPage: Boolean = false): String =
        """{"data":{"reserveList":[$records],"showQrCode":0,"exitNextPage":$exitNextPage},"success":true}"""

    private fun cancelJson(id: Long, occurred: Long): String {
        val insert = occurred - 300_000
        return """{"deptId":24676,"endTime":${occurred + 3_600_000},"expireTime":${occurred + 1_200_000},""" +
            """"firstLevelName":"第一自习室（5层）","id":$id,"inserttime":$insert,"learnDuration":0,""" +
            """"pushFormUserId":0,"rDeptId":24676,"roomId":12,"seatNum":"042","secondLevelName":"",""" +
            """"sortTime":$occurred,"startTime":$occurred,"status":7,"thirdLevelName":"",""" +
            """"today":"2026-12-17","type":-1,"uid":10001,"updatetime":$occurred}"""
    }

    private fun violationJson(id: Long, occurred: Long, type: Int): String {
        val insert = occurred - 2_400_000
        return """{"deptId":24676,"endTime":${occurred + 3_600_000},"expireTime":${occurred + 1_200_000},""" +
            """"firstLevelName":"第二自习室（5层）","id":$id,"inserttime":$insert,"learnDuration":0,""" +
            """"pushFormUserId":0,"rDeptId":24676,"roomId":13,"seatNum":"159","secondLevelName":"",""" +
            """"sortTime":$occurred,"startTime":${occurred - 3_600_000},"status":0,""" +
            """"thirdLevelName":"","today":"2026-12-16","type":$type,"uid":10001,"updatetime":$insert}"""
    }

    @Test
    fun remoteDegradesViolationDetailFailureToReserveListFallback() = runBlocking {
        val sortMs = bj(2026, 12, 16, 9, 0, 0)
        val transport = FakeTransport { req ->
            when {
                isIndex(req.url) -> ok(indexOk(), req.url)
                isList(req.url, 7) -> ok(page(""), req.url)
                isList(req.url, 8) -> ok(page(violationJson(900002, sortMs, 5)), req.url)
                isDetail(req.url) -> fail(500, req.url)
                else -> error("Unexpected URL: ${req.url}")
            }
        }
        val overview = SchoolLibrarySeatRemoteDataSource(transport)
            .fetchRuleOverview(overviewAt(2026, 12, 17, 12, 0))

        assertFalse(overview.violationsLoadFailed)
        assertFalse(overview.hasLoadFailure)
        assertTrue(overview.violationDetailsDegraded)
        assertTrue(overview.isPartial)
        val record = overview.violationRecords.single()
        assertEquals(LibrarySeatViolationType.NO_RETURN_AFTER_SUPERVISED, record.violationType)
        assertEquals("被监督后，未在规定时间内落座", record.statusLabel)
        assertEquals(sortMs, record.occurredAtEpochMillis)
        assertFalse(record.detailLoaded)
        assertEquals(1, transport.requests.count { isDetail(it.url) })
    }

    @Test
    fun remoteDegradesCancellationListFailureWhileKeepingViolations() = runBlocking {
        val t = bj(2026, 12, 16, 9, 0, 0)
        val transport = FakeTransport { req ->
            when {
                isIndex(req.url) -> ok(indexOk(), req.url)
                isList(req.url, 7) -> fail(503, req.url)
                isList(req.url, 8) -> ok(page(violationJson(900002, t, 1)), req.url)
                isDetail(req.url) -> ok(
                    """{"data":{"viLog":{"inserttime":$t,"type":1}},"success":true}""",
                    req.url,
                )
                else -> error("Unexpected URL: ${req.url}")
            }
        }
        val overview = SchoolLibrarySeatRemoteDataSource(transport)
            .fetchRuleOverview(overviewAt(2026, 12, 17, 12, 0))

        assertTrue(overview.cancellationsLoadFailed)
        assertFalse(overview.cancellationsComplete)
        assertFalse(overview.violationsLoadFailed)
        assertTrue(overview.violationsComplete)
        assertFalse(overview.violationDetailsDegraded)
        assertTrue(overview.hasLoadFailure)
        assertEquals(3, overview.cancellation.remainingToday)
        val record = overview.violationRecords.single()
        assertEquals(LibrarySeatViolationType.NO_SIGN_BACK, record.violationType)
        assertTrue(record.detailLoaded)
    }

    @Test
    fun remoteReturnsDegradedOverviewWhenBothListsFail() = runBlocking {
        val transport = FakeTransport { req ->
            when {
                isIndex(req.url) -> ok(indexOk(), req.url)
                "reservelist" in req.url -> fail(500, req.url)
                else -> error("Unexpected URL: ${req.url}")
            }
        }
        val overview = SchoolLibrarySeatRemoteDataSource(transport)
            .fetchRuleOverview(overviewAt(2026, 12, 17, 12, 0))

        assertTrue(overview.cancellationsLoadFailed)
        assertTrue(overview.violationsLoadFailed)
        assertFalse(overview.cancellationsComplete)
        assertFalse(overview.violationsComplete)
        assertTrue(overview.records.isEmpty())
        assertTrue(overview.hasLoadFailure)
    }

    @Test
    fun remoteDegradesConfigFailureToOfficialDefaultsWhileLoadingRecords() = runBlocking {
        val t = bj(2026, 12, 17, 8, 0, 0)
        val transport = FakeTransport { req ->
            when {
                isIndex(req.url) -> fail(500, req.url)
                isList(req.url, 7) -> ok(page(cancelJson(900010, t)), req.url)
                isList(req.url, 8) -> ok(page(""), req.url)
                else -> error("Unexpected URL: ${req.url}")
            }
        }
        val overview = SchoolLibrarySeatRemoteDataSource(transport)
            .fetchRuleOverview(overviewAt(2026, 12, 17, 12, 0))

        assertTrue(overview.configDegraded)
        assertTrue(overview.hasLoadFailure)
        assertEquals(LibrarySeatConfig(), overview.config)
        assertEquals(3, overview.config.maxCancelPerDay)
        assertEquals(10, overview.config.maxCancelPerWeek)
        assertEquals(14, overview.config.violationLimitDay)
        assertEquals(1, overview.cancellation.cancelledToday)
        assertEquals(1, overview.records.size)
    }

    @Test
    fun remoteHandlesEmptyListsAndNoRecords() = runBlocking {
        val transport = FakeTransport { req ->
            when {
                isIndex(req.url) -> ok(indexOk(), req.url)
                isList(req.url, 7) -> ok(page(""), req.url)
                isList(req.url, 8) -> ok(page(""), req.url)
                else -> error("Unexpected URL: ${req.url}")
            }
        }
        val overview = SchoolLibrarySeatRemoteDataSource(transport)
            .fetchRuleOverview(overviewAt(2026, 12, 17, 12, 0))

        assertFalse(overview.hasLoadFailure)
        assertFalse(overview.isPartial)
        assertTrue(overview.records.isEmpty())
        assertEquals(0, overview.cancellation.cancelledToday)
        assertEquals(0, overview.cancellation.cancelledThisWeek)
        assertEquals(3, overview.cancellation.remainingToday)
        assertEquals(10, overview.cancellation.remainingThisWeek)
        assertFalse(overview.cancellation.dailyLimitReached)
        assertEquals(LibrarySeatViolationRuleMode.ROLLING_DAYS, overview.violation.mode)
        assertEquals(0, overview.violation.countInWindow)
        assertEquals(3, overview.violation.limit)
        assertEquals(3, overview.violation.remaining)
        assertEquals(14, overview.violation.windowDays)
        assertFalse(overview.violation.limitReached)
        assertFalse(overview.violation.restricted)
    }
}
