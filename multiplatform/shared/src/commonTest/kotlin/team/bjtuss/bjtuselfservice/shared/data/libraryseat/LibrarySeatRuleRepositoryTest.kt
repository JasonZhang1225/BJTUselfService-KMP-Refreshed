package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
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

class LibrarySeatRuleRepositoryTest {
    private fun bj(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime(year, month, day, hour, minute)
            .toInstant(SchoolTimeZone)
            .toEpochMilliseconds()

    private fun nowAt(year: Int, month: Int, day: Int, hour: Int, minute: Int): Instant =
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

    private fun isIndex(url: String): Boolean = "data/apps/seat/index" in url

    private fun isDetail(url: String): Boolean = "data/apps/seat/violation?" in url

    private fun indexOk(): String =
        """{"success":true,"data":{"seatConfig":{"deptId":24676,"isPosition":8,"maxCancelPerDay":3,"maxCancelPerWeek":10,"violationType":1,"violateTimes":3,"violationLimitDay":14,"violationLimitDuration":7,"openAutoRemoveBlackList":0},"curReserves":[]}}"""

    @Test
    fun remoteMarksMalformedListAsLoadFailureButKeepsOtherList() = runBlocking {
        val t = bj(2026, 12, 16, 9, 0)
        val violationRecord =
            """{"deptId":24676,"endTime":${t + 3_600_000},"expireTime":${t + 1_200_000},""" +
                """"firstLevelName":"第二自习室（5层）","id":900002,"inserttime":${t - 2_400_000},""" +
                """"roomId":13,"seatNum":"159","secondLevelName":"","sortTime":$t,""" +
                """"startTime":${t - 3_600_000},"status":0,"thirdLevelName":"","today":"2026-12-16",""" +
                """"type":0,"uid":10001,"updatetime":${t - 2_400_000}}"""
        val violationListResponse =
            """{"data":{"reserveList":[$violationRecord],"showQrCode":0,"exitNextPage":false},"success":true}"""
        val transport = FakeTransport { req ->
            when {
                isIndex(req.url) -> ok(indexOk(), req.url)
                "reservelist" in req.url && "type=7&" in req.url ->
                    ok("""{"success":true,"data":{}}""", req.url)
                "reservelist" in req.url && "type=8&" in req.url ->
                    ok(violationListResponse, req.url)
                isDetail(req.url) ->
                    ok("""{"msg":"未找到违约记录！","success":false}""", req.url)
                else -> error("Unexpected URL: ${req.url}")
            }
        }
        val overview = SchoolLibrarySeatRemoteDataSource(transport)
            .fetchRuleOverview(nowAt(2026, 12, 17, 12, 0))
        assertTrue(overview.cancellationsLoadFailed)
        assertFalse(overview.cancellationsComplete)
        assertFalse(overview.violationsLoadFailed)
        assertTrue(overview.violationsComplete)
        assertTrue(overview.violationDetailsDegraded)
        assertTrue(overview.hasLoadFailure)
        assertTrue(overview.isPartial)
        val record = overview.violationRecords.single()
        assertEquals(t, record.occurredAtEpochMillis)
        assertFalse(record.detailLoaded)
    }

    @Test
    fun repositoryRetriesOnceOnSessionExpiredForRuleOverview() = runBlocking {
        var indexCalls = 0
        var type7Calls = 0
        val emptyPage = """{"data":{"reserveList":[],"showQrCode":0,"exitNextPage":false},"success":true}"""
        val transport = FakeTransport { req ->
            when {
                isIndex(req.url) -> {
                    indexCalls += 1
                    ok(indexOk(), req.url)
                }
                "reservelist" in req.url && "type=7&" in req.url -> {
                    type7Calls += 1
                    if (type7Calls == 1) {
                        SchoolHttpResponse(
                            statusCode = 302,
                            headers = mapOf(
                                "Location" to listOf("https://opac.bjtu.edu.cn/OAuth2/bjtu/cas/init?isLogout=0"),
                            ),
                            body = ByteArray(0),
                            finalUrl = req.url,
                        )
                    } else {
                        ok(emptyPage, req.url)
                    }
                }
                "reservelist" in req.url && "type=8&" in req.url -> ok(emptyPage, req.url)
                else -> error("Unexpected URL: ${req.url}")
            }
        }
        var logins = 0
        val repository = DefaultLibrarySeatRepository(
            remote = SchoolLibrarySeatRemoteDataSource(transport),
            authenticator = LibrarySeatAuthenticator {
                logins += 1
                null
            },
        )
        val overview = repository.loadRuleOverview(nowAt(2026, 12, 17, 12, 0))
        assertEquals(1, logins)
        assertEquals(2, type7Calls)
        assertEquals(2, indexCalls)
        assertFalse(overview.hasLoadFailure)
        assertTrue(overview.records.isEmpty())
    }

    @Test
    fun defaultRuleOverviewMethodsKeepExistingFakesCompiling() = runBlocking {
        val now = nowAt(2026, 12, 17, 12, 0)
        val repository = object : LibrarySeatRepository {
            override suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot =
                LibrarySeatDaySnapshot(
                    date = date,
                    slots = emptyList(),
                    rooms = emptyList(),
                    maxAdvanceDays = 1,
                    fetchedAtEpochSeconds = 0L,
                )

            override suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid =
                LibrarySeatRoomGrid(roomId = roomId, seatNums = emptyList())
        }
        val overview = (repository as LibrarySeatRepository).loadRuleOverview(now)
        assertTrue(overview.records.isEmpty())
        assertEquals(0, overview.cancellation.cancelledToday)
        assertEquals(3, overview.cancellation.remainingToday)
        assertEquals(LibrarySeatViolationRuleMode.ROLLING_DAYS, overview.violation.mode)
        assertFalse(overview.hasLoadFailure)

        val remote = object : LibrarySeatRemoteDataSource {
            override suspend fun fetchDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot =
                LibrarySeatDaySnapshot(
                    date = date,
                    slots = emptyList(),
                    rooms = emptyList(),
                    maxAdvanceDays = 1,
                    fetchedAtEpochSeconds = 0L,
                )

            override suspend fun fetchRoomGrid(roomId: Long): LibrarySeatRoomGrid =
                LibrarySeatRoomGrid(roomId = roomId, seatNums = emptyList())
        }
        val remoteOverview = remote.fetchRuleOverview(now)
        assertTrue(remoteOverview.records.isEmpty())
        assertFalse(remoteOverview.hasLoadFailure)
    }
}

