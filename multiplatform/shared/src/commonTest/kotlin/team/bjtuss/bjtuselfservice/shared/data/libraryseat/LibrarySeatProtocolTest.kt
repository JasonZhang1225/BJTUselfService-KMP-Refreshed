package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryEndpoints
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpResponse
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport

class LibrarySeatProtocolTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun parseRoomListExtractsRoomsWeekdaySlotsAndOpenTimestamp() {
        val raw = json.parseToJsonElement(
            """
            {
              "success": true,
              "data": {
                "totalRow": 2,
                "totalPage": 1,
                "seatRoomList": [
                  {
                    "id": 12,
                    "firstLevelName": "第一自习室（5层）",
                    "secondLevelName": "",
                    "thirdLevelName": "",
                    "capacity": 207,
                    "curUsedCount": 180,
                    "startSeatNum": 1,
                    "reserveBeforeDay": 1,
                    "beforeOpenTimeStamp": 1797336000000,
                    "intervalMap": {
                      "3": [
                        {"startTime": "18:00", "endTime": "23:55"},
                        {"startTime": "08:00", "endTime": "14:00"},
                        {"startTime": "14:00", "endTime": "18:00"}
                      ]
                    }
                  },
                  {
                    "id": 17,
                    "firstLevelName": "中厅研讨室（5层）",
                    "capacity": 24,
                    "curUsedCount": 0,
                    "reserveBeforeDay": 1,
                    "isOpen": 1,
                    "intervalMap": {}
                  }
                ]
              }
            }
            """.trimIndent(),
        ) as JsonObject

        val rooms = parseRoomList(raw, isoDayOfWeek = 3)
        assertNotNull(rooms)
        assertEquals(2, rooms.size)
        assertEquals("第一自习室（5层）", rooms[0].name)
        assertEquals(1797336000000L, rooms[0].beforeOpenEpochMillis)
        assertFalse(rooms[0].isClosedToday)
        assertEquals(
            listOf("08:00-14:00", "14:00-18:00", "18:00-23:55"),
            rooms[0].slots.map { it.key },
        )
        assertTrue(rooms[1].isClosedToday)
    }

    @Test
    fun resolveSlotAvailabilityHandlesNoonAfternoonUnopenedAndPaused() {
        val slots = DEFAULT_BJTU_SEAT_SLOTS
        val today = LocalDate(2026, 12, 16)
        val tomorrow = LocalDate(2026, 12, 17)
        val todayOpenAt = LocalDateTime(2026, 12, 15, 20, 0).toInstant(SchoolTimeZone).toEpochMilliseconds()
        val tomorrowOpenAt = LocalDateTime(2026, 12, 16, 20, 0).toInstant(SchoolTimeZone).toEpochMilliseconds()

        val roomToday = RawSeatRoom(12, "第一自习室", 207, 100, 1, 1, todayOpenAt, false, emptyList(), slots)
        val roomTomorrow = RawSeatRoom(12, "第一自习室", 207, 0, 1, 1, tomorrowOpenAt, false, emptyList(), slots)

        // 中午 12:00：上午 08:00-14:00 仍在运行（允许预约已开始时段），三段均为 OPEN
        val noon = LocalDateTime(2026, 12, 16, 12, 0)
        val noonMs = noon.toInstant(SchoolTimeZone).toEpochMilliseconds()
        assertEquals(LibrarySeatSlotAvailability.OPEN, resolveSlotAvailability(today, slots[0], roomToday, noon, noonMs))
        assertEquals(LibrarySeatSlotAvailability.OPEN, resolveSlotAvailability(today, slots[1], roomToday, noon, noonMs))
        assertEquals(LibrarySeatSlotAvailability.OPEN, resolveSlotAvailability(today, slots[2], roomToday, noon, noonMs))

        // 下午 14:30：上午已过 14:00 -> ENDED；下午和晚间仍为 OPEN
        val afternoon = LocalDateTime(2026, 12, 16, 14, 30)
        val afternoonMs = afternoon.toInstant(SchoolTimeZone).toEpochMilliseconds()
        assertEquals(LibrarySeatSlotAvailability.ENDED, resolveSlotAvailability(today, slots[0], roomToday, afternoon, afternoonMs))
        assertEquals(LibrarySeatSlotAvailability.OPEN, resolveSlotAvailability(today, slots[1], roomToday, afternoon, afternoonMs))
        assertEquals(LibrarySeatSlotAvailability.OPEN, resolveSlotAvailability(today, slots[2], roomToday, afternoon, afternoonMs))

        // 19:00 查明天（20:00 才放座）：NOT_OPEN_YET；20:05 查明天：OPEN
        val evening19 = LocalDateTime(2026, 12, 16, 19, 0)
        val evening19Ms = evening19.toInstant(SchoolTimeZone).toEpochMilliseconds()
        assertEquals(LibrarySeatSlotAvailability.NOT_OPEN_YET, resolveSlotAvailability(tomorrow, slots[0], roomTomorrow, evening19, evening19Ms))

        val evening2005 = LocalDateTime(2026, 12, 16, 20, 5)
        val evening2005Ms = evening2005.toInstant(SchoolTimeZone).toEpochMilliseconds()
        assertEquals(LibrarySeatSlotAvailability.OPEN, resolveSlotAvailability(tomorrow, slots[0], roomTomorrow, evening2005, evening2005Ms))

        // 暂停区间命中的时段标记 CLOSED
        val pauseStart = LocalDateTime(2026, 12, 16, 14, 0).toInstant(SchoolTimeZone).toEpochMilliseconds()
        val pauseEnd = LocalDateTime(2026, 12, 16, 18, 0).toInstant(SchoolTimeZone).toEpochMilliseconds()
        val pausedRoom = roomToday.copy(pauseWindows = listOf(SeatPauseWindow(pauseStart, pauseEnd)))
        assertEquals(LibrarySeatSlotAvailability.CLOSED, resolveSlotAvailability(today, slots[1], pausedRoom, noon, noonMs))
        assertEquals(LibrarySeatSlotAvailability.OPEN, resolveSlotAvailability(today, slots[2], pausedRoom, noon, noonMs))
    }

    @Test
    fun remoteDataSourceSkipsUsedSeatRequestsForEndedAndUnopenedSlots() = runBlocking {
        val requestedUrls = mutableListOf<String>()
        val openAtYesterday20 = LocalDateTime(2026, 12, 15, 20, 0).toInstant(SchoolTimeZone).toEpochMilliseconds()
        val openAtToday20 = LocalDateTime(2026, 12, 16, 20, 0).toInstant(SchoolTimeZone).toEpochMilliseconds()
        val transport = object : SchoolHttpTransport {
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse = executeWithoutRedirects(request)
            override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse {
                requestedUrls.add(request.url)
                return when {
                    "room/list" in request.url && "day=2026-12-16" in request.url -> jsonOk(
                        """{"success":true,"data":{"seatRoomList":[{"id":12,"firstLevelName":"第一自习室","capacity":100,"curUsedCount":90,"beforeOpenTimeStamp":$openAtYesterday20,"intervalMap":{"3":[{"startTime":"08:00","endTime":"14:00"},{"startTime":"14:00","endTime":"18:00"},{"startTime":"18:00","endTime":"23:55"}]}}]}}""",
                        request.url,
                    )
                    "room/list" in request.url && "day=2026-12-17" in request.url -> jsonOk(
                        """{"success":true,"data":{"seatRoomList":[{"id":12,"firstLevelName":"第一自习室","capacity":100,"curUsedCount":0,"beforeOpenTimeStamp":$openAtToday20,"intervalMap":{"4":[{"startTime":"08:00","endTime":"14:00"},{"startTime":"14:00","endTime":"18:00"},{"startTime":"18:00","endTime":"23:55"}]}}]}}""",
                        request.url,
                    )
                    "getusedseatnums" in request.url -> jsonOk(
                        """{"success":true,"data":{"seatReserves":[{"seatNum":"001","status":0},{"seatNum":"002","status":1}]}}""",
                        request.url,
                    )
                    else -> error("Unexpected URL: ${request.url}")
                }
            }
            override fun clearSession() = Unit
        }

        // 北京时间 18:30：今天的 08:00-14:00 和 14:00-18:00 都已结束，只能查 18:00-23:55
        val clock1830 = object : Clock {
            override fun now(): Instant = LocalDateTime(2026, 12, 16, 18, 30).toInstant(SchoolTimeZone)
        }
        val remote = SchoolLibrarySeatRemoteDataSource(transport, clock = clock1830)

        val todaySnap = remote.fetchDaySnapshot(LocalDate(2026, 12, 16))
        assertEquals(LibrarySeatDayStatus.OPEN, todaySnap.dayStatus)
        val usedCallsToday = requestedUrls.filter { "getusedseatnums" in it }
        assertEquals(1, usedCallsToday.size, "only evening slot should call getusedseatnums")
        assertTrue(usedCallsToday.single().contains("startTime=18%3A00"))
        assertEquals(LibrarySeatSlotAvailability.ENDED, todaySnap.slotSummaries[0].availability)
        assertEquals(LibrarySeatSlotAvailability.ENDED, todaySnap.slotSummaries[1].availability)
        assertEquals(LibrarySeatSlotAvailability.OPEN, todaySnap.slotSummaries[2].availability)

        // 18:30 查明天：尚未到 20:00 放座时间 -> 0 次 getusedseatnums 调用，状态为 NOT_OPEN_YET
        requestedUrls.clear()
        val tomorrowSnap = remote.fetchDaySnapshot(LocalDate(2026, 12, 17))
        assertEquals(LibrarySeatDayStatus.NOT_OPEN_YET, tomorrowSnap.dayStatus)
        assertEquals(openAtToday20, tomorrowSnap.openAtEpochMillis)
        assertTrue(requestedUrls.none { "getusedseatnums" in it })
    }

    @Test
    fun parseSlotStatsClassifiesStatusesAndDeduplicatesByPriority() {
        val slot = LibrarySeatTimeSlot("18:00", "23:55")
        val raw = json.parseToJsonElement(
            """
            {
              "success": true,
              "data": {
                "seatReserves": [
                  {"seatNum": "001", "status": 0},
                  {"seatNum": "002", "status": 0},
                  {"seatNum": "002", "status": 1},
                  {"seatNum": "003", "status": 1},
                  {"seatNum": "004", "status": 3},
                  {"seatNum": "005", "status": 5},
                  {"seatNum": "006", "status": 9}
                ]
              }
            }
            """.trimIndent(),
        ) as JsonObject

        val stats = parseSlotStats(raw, slot, capacity = 10)
        assertNotNull(stats)
        assertEquals(4, stats.availableCount)
        assertEquals(1, stats.waitCheckInCount)
        assertEquals(setOf("001"), stats.waitCheckInSeatNums)
        assertEquals(2, stats.checkedInCount)
        assertEquals(1, stats.awayCount)
        assertEquals(1, stats.supervisedCount)
        assertEquals(1, stats.otherOccupiedCount)
        assertEquals(5, stats.signedInTotal)
        assertEquals(5, stats.notCheckedInTotal)
        assertEquals(6, stats.reservedCount)
    }

    @Test
    fun parseRoomGridExcludesDisabledSeatsAndSortsNumerically() {
        val raw = json.parseToJsonElement(
            """
            {
              "success": true,
              "data": {
                "seatDatas": [
                  {"seatNum": "010", "isReserve": 1},
                  {"seatNum": "002", "isReserve": 1},
                  {"seatNum": "003", "isReserve": 0},
                  {"seatNum": "001", "isReserve": 1},
                  {"seatNum": "002", "isReserve": 1}
                ]
              }
            }
            """.trimIndent(),
        ) as JsonObject

        val seats = parseRoomGridSeatNums(raw)
        assertEquals(listOf("001", "002", "010"), seats)
        val grid = LibrarySeatRoomGrid(12L, seats!!)
        assertEquals(listOf("001", "010"), grid.freeSeatNums(setOf("002")))
    }

    @Test
    fun seatFinishUrlRejectsUntrustedHostsAndSchemes() {
        assertEquals(
            "https://wfw.bjtu.edu.cn/reserve/front/third/apps/seat/index?fidEnc=abc",
            seatFinishUrl("https://wfw.bjtu.edu.cn/reserve/front/third/apps/seat/index?fidEnc=abc"),
        )
        assertEquals(
            LibrarySeatEndpoints.SEAT_INDEX_URL,
            seatFinishUrl("http://wfw.bjtu.edu.cn/reserve/front/third/apps/seat/index"),
        )
        assertEquals(
            LibrarySeatEndpoints.SEAT_INDEX_URL,
            seatFinishUrl("https://wfw.bjtu.edu.cn.evil.example/reserve/front/third/apps/seat/index"),
        )
        assertEquals(
            LibrarySeatEndpoints.SEAT_INDEX_URL,
            seatFinishUrl("https://wfw.bjtu.edu.cn:8443/reserve/front/third/apps/seat/index"),
        )
        assertFalse(isSeatHomeUrl("https://opac.bjtu.edu.cn/OAuth2/bjtu/cas/init"))
        assertTrue(isSeatHomeUrl("https://wfw.bjtu.edu.cn/reserve/front/third/apps/seat/index?fidEnc=x"))
    }

    @Test
    fun repositoryRetriesOnceOnSessionExpired() = runBlocking {
        var calls = 0
        var logins = 0
        val remote = object : LibrarySeatRemoteDataSource {
            override suspend fun fetchDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot {
                calls += 1
                if (calls == 1) {
                    throw LibrarySeatException(LibrarySeatFailure(LibrarySeatFailureKind.SESSION_EXPIRED))
                }
                return LibrarySeatDaySnapshot(date, DEFAULT_BJTU_SEAT_SLOTS, emptyList(), 1, 100L)
            }

            override suspend fun fetchRoomGrid(roomId: Long): LibrarySeatRoomGrid =
                LibrarySeatRoomGrid(roomId, listOf("001"))
        }
        val repo = DefaultLibrarySeatRepository(remote) {
            logins += 1
            null
        }
        val snapshot = repo.loadDaySnapshot(LocalDate(2026, 12, 16))
        assertEquals(2, calls)
        assertEquals(1, logins)
        assertEquals(LocalDate(2026, 12, 16), snapshot.date)
    }

    @Test
    fun loginProtocolCompletesSsoReuseHandshake() = runBlocking {
        val requests = mutableListOf<String>()
        val transport = object : SchoolHttpTransport {
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse =
                executeWithoutRedirects(request)

            override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse {
                requests.add(request.url)
                return when {
                    request.url == LibrarySeatEndpoints.SEAT_INDEX_URL -> SchoolHttpResponse(
                        statusCode = 302,
                        headers = mapOf("Location" to listOf("${LibraryEndpoints.CAS_INIT}?isLogout=0&refer=https%3A%2F%2Fwfw.bjtu.edu.cn%2Freserve%2Ffront%2Fthird%2Fapps%2Fseat%2Findex")),
                        body = ByteArray(0),
                        finalUrl = request.url,
                    )
                    request.url.startsWith(LibraryEndpoints.CAS_INIT) -> SchoolHttpResponse(
                        statusCode = 200,
                        headers = emptyMap(),
                        body = """<script>window.location = "https:\/\/sso.bjtu.edu.cn\/sso\/login?service=https%3A%2F%2Fopac.bjtu.edu.cn%2FOAuth2%2Fbjtu%2Fcas%2Findex";</script>""".encodeToByteArray(),
                        finalUrl = request.url,
                    )
                    request.url.startsWith(LibraryEndpoints.SSO_LOGIN) -> SchoolHttpResponse(
                        statusCode = 302,
                        headers = mapOf("Location" to listOf("${LibraryEndpoints.CAS_CALLBACK}?ticket=ST-1")),
                        body = ByteArray(0),
                        finalUrl = request.url,
                    )
                    request.url.startsWith(LibraryEndpoints.CAS_CALLBACK) -> SchoolHttpResponse(
                        statusCode = 200,
                        headers = emptyMap(),
                        body = """
                            var firstReferer = "https:\/\/wfw.bjtu.edu.cn\/reserve\/front\/third\/apps\/seat\/index?fidEnc=c46c3509f846a4b9";
                            data: { data: "abcdef1234567890", time: 1797400000000, enc: "0123456789abcdef0123", displayName: "Test", userRole: 3 },
                        """.trimIndent().encodeToByteArray(),
                        finalUrl = request.url,
                    )
                    request.url.startsWith(LibraryEndpoints.CAS_LOGIN) -> SchoolHttpResponse(
                        statusCode = 200,
                        headers = emptyMap(),
                        body = """{"status":true}""".encodeToByteArray(),
                        finalUrl = request.url,
                    )
                    request.url.startsWith(LibrarySeatEndpoints.SEAT_INDEX_URL) && "data=" in request.url -> SchoolHttpResponse(
                        statusCode = 200,
                        headers = emptyMap(),
                        body = "<html><title>座位预约</title></html>".encodeToByteArray(),
                        finalUrl = request.url,
                    )
                    else -> error("Unexpected URL: ${request.url}")
                }
            }

            override fun clearSession() = Unit
        }

        val protocol = LibrarySeatLoginProtocol(transport) { Credentials("22220001", "secret") }
        val failure = protocol.ensureSession()
        assertNull(failure)
        assertTrue(requests.any { it.startsWith(LibraryEndpoints.CAS_LOGIN) })
        assertTrue(requests.last().startsWith(LibrarySeatEndpoints.SEAT_INDEX_URL))
    }

    @Test
    fun remoteDataSourceDetectsAuthRedirectAsSessionExpired() = runBlocking {
        val transport = object : SchoolHttpTransport {
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse =
                executeWithoutRedirects(request)

            override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse =
                SchoolHttpResponse(
                    statusCode = 302,
                    headers = mapOf("Location" to listOf("https://opac.bjtu.edu.cn/OAuth2/bjtu/cas/init?isLogout=0")),
                    body = ByteArray(0),
                    finalUrl = request.url,
                )

            override fun clearSession() = Unit
        }
        val remote = SchoolLibrarySeatRemoteDataSource(transport)
        val err = assertFailsWith<LibrarySeatException> {
            remote.fetchDaySnapshot(LocalDate(2026, 12, 16))
        }
        assertEquals(LibrarySeatFailureKind.SESSION_EXPIRED, err.failure.kind)
    }

    @Test
    fun fetchRoomGridRethrowsSessionExpiredFromRoomInfo() = runBlocking {
        val transport = object : SchoolHttpTransport {
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse =
                executeWithoutRedirects(request)

            override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse = when {
                "seatgrid/roomid" in request.url -> jsonOk(
                    """{"success":true,"data":{"seatDatas":[{"seatNum":"001","x":1,"y":1,"isReserve":1}]}}""",
                    request.url,
                )
                "room/info" in request.url -> SchoolHttpResponse(401, request.url)
                else -> error("Unexpected URL: ${request.url}")
            }

            override fun clearSession() = Unit
        }
        val remote = SchoolLibrarySeatRemoteDataSource(transport)
        val err = assertFailsWith<LibrarySeatException> { remote.fetchRoomGrid(12L) }
        assertEquals(LibrarySeatFailureKind.SESSION_EXPIRED, err.failure.kind)
    }

    @Test
    fun fetchRoomGridStillToleratesNonSessionRoomInfoFailure() = runBlocking {
        val transport = object : SchoolHttpTransport {
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse =
                executeWithoutRedirects(request)

            override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse = when {
                "seatgrid/roomid" in request.url -> jsonOk(
                    """{"success":true,"data":{"seatDatas":[{"seatNum":"001","x":1,"y":1,"isReserve":1}]}}""",
                    request.url,
                )
                "room/info" in request.url -> SchoolHttpResponse(500, request.url)
                else -> error("Unexpected URL: ${request.url}")
            }

            override fun clearSession() = Unit
        }
        val remote = SchoolLibrarySeatRemoteDataSource(transport)
        val grid = remote.fetchRoomGrid(12L)
        assertEquals(listOf("001"), grid.seatNums)
    }

    @Test
    fun businessTimeoutMessageIsNotSessionExpired() = runBlocking {
        assertFalse(isSessionExpiredBusinessMessage("操作超时，请重试"))
        assertTrue(isSessionExpiredBusinessMessage("请重新登录"))
        val transport = object : SchoolHttpTransport {
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse =
                executeWithoutRedirects(request)

            override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse = jsonOk(
                """{"success":false,"msg":"操作超时，请重试"}""",
                request.url,
            )

            override fun clearSession() = Unit
        }
        val remote = SchoolLibrarySeatRemoteDataSource(transport)
        val result = remote.cancelReservation(1L)
        assertFalse(result.success)
        assertEquals("操作超时，请重试", result.message)
        val err = assertFailsWith<LibrarySeatException> { remote.fetchIndexSummary() }
        assertEquals(LibrarySeatFailureKind.SERVER, err.failure.kind)
    }

    @Test
    fun verifyComputeSubmitEncMatchesOfficialSubmitVerifyMd5() {
        val enc = LibrarySeatVerify.computeSubmitEnc(
            deptIdEnc = "c46c3509f846a4b9",
            roomId = 12L,
            day = "2026-12-16",
            startTime = "18:00",
            endTime = "23:55",
            seatNum = "001",
            captcha = "",
            token = "0481bf1a636841d1974297d9660cb0d8",
        )
        assertEquals("d3e3a1a9abbd21c67ce7ed0c537a477f", enc)
        assertEquals(
            "0481bf1a636841d1974297d9660cb0d8",
            LibrarySeatVerify.extractSelectToken("var id = '12', token = '0481bf1a636841d1974297d9660cb0d8', fidEnc = 'x'"),
        )
    }

    @Test
    fun parseIndexSummaryAndRoomGridWithMapLayout() {
        val indexRaw = json.parseToJsonElement(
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
                  "reserveBeforeTime": "20:00"
                },
                "curReserves": [
                  {
                    "id": 9001,
                    "roomId": 12,
                    "firstLevelName": "第一自习室（5层）",
                    "seatNum": "042",
                    "today": "2026-12-17",
                    "startTime": 1797465600000,
                    "endTime": 1797522900000,
                    "expireTime": 1797466800000,
                    "duration": "15.9",
                    "status": 0,
                    "isPosition": 8,
                    "uid": 10001,
                    "deptId": 24676
                  }
                ]
              }
            }
            """.trimIndent(),
        ) as JsonObject
        val summary = parseIndexSummary(indexRaw)
        assertNotNull(summary)
        assertEquals(1, summary.currentReservations.size)
        val r = summary.currentReservations.single()
        assertEquals(9001L, r.id)
        assertEquals("042", r.seatNum)
        assertEquals(LibrarySeatReservationStatus.WAIT_CHECK_IN, r.status)
        assertTrue(r.canCancel)
        assertTrue(r.canSignIn)
        assertEquals(3, summary.seatConfig?.maxCancelPerDay)

        val gridRaw = json.parseToJsonElement(
            """
            {
              "success": true,
              "data": {
                "seatDatas": [
                  {"seatNum": "001", "x": 11, "y": 26, "isReserve": 1},
                  {"seatNum": "002", "x": 11, "y": 27, "isReserve": 1}
                ],
                "otherDatas": {
                  "x": 35,
                  "y": 29,
                  "config": "[{\"x\":7,\"y\":29,\"type\":6,\"label\":\"\"},{\"x\":9,\"y\":7,\"type\":7,\"label\":\"\"}]"
                }
              }
            }
            """.trimIndent(),
        ) as JsonObject
        val attrs = mapOf("002" to RawSeatAttribute("002", reservable = false, labelIds = listOf(1)))
        val grid = parseRoomGrid(12L, gridRaw, attrs)
        assertNotNull(grid)
        assertTrue(grid.hasMapLayout)
        assertEquals(35, grid.gridWidth)
        assertEquals(29, grid.gridHeight)
        assertEquals(listOf("001"), grid.seatNums)
        assertEquals(2, grid.elements.size)
        assertEquals(LibrarySeatMapElementType.DOOR, grid.elements[0].type)
        assertEquals(LibrarySeatMapElementType.COLUMN, grid.elements[1].type)
    }

    @Test
    fun seatAuthHtmlIgnoresLoginUrlConfigOnAuthenticatedSelectPage() {
        val selectHtml = """
            <!DOCTYPE html>
            <html><head><title>座位预约</title></head>
            <body><script>
              var csUrl = 'https://wfw.bjtu.edu.cn/cs'
              var passportLoginUrl = 'https://opac.bjtu.edu.cn/OAuth2/bjtu/cas/init?isLogout=0&refer='
              var token = '0481bf1a636841d1974297d9660cb0d8'
            </script></body></html>
        """.trimIndent()
        assertFalse(looksLikeSeatAuthHtml(selectHtml))

        val loginHtml = """<html><body><form id="loginForm" action="https://sso.bjtu.edu.cn/sso/login"></form></body></html>"""
        assertTrue(looksLikeSeatAuthHtml(loginHtml))

        val redirectHtml = """<html><body><script>location.href='https://opac.bjtu.edu.cn/OAuth2/bjtu/cas/init?isLogout=0'</script></body></html>"""
        assertTrue(looksLikeSeatAuthHtml(redirectHtml))
    }

    @Test
    fun remoteSubmitIgnoresLoginUrlConfigOnSelectPage() = runBlocking {
        val requests = mutableListOf<SchoolHttpRequest>()
        val transport = object : SchoolHttpTransport {
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse = executeWithoutRedirects(request)
            override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse {
                requests.add(request)
                return when {
                    "/front/third/apps/seat/select" in request.url -> SchoolHttpResponse(
                        statusCode = 200,
                        headers = emptyMap(),
                        body = """
                            <!DOCTYPE html><html><body><script>
                              var passportLoginUrl = 'https://opac.bjtu.edu.cn/OAuth2/bjtu/cas/init?isLogout=0&refer='
                              var token = '0481bf1a636841d1974297d9660cb0d8'
                            </script></body></html>
                        """.trimIndent().encodeToByteArray(),
                        finalUrl = request.url,
                    )
                    "data/apps/seat/submit" in request.url -> jsonOk("""{"success":true,"msg":"预约成功"}""", request.url)
                    else -> error("Unexpected URL: ${request.url}")
                }
            }
            override fun clearSession() = Unit
        }
        val remote = SchoolLibrarySeatRemoteDataSource(transport)
        val result = remote.submitReservation(12L, LocalDate(2026, 12, 18), "08:00", "14:00", "073")
        assertTrue(result.success)
        assertTrue(requests.any { "data/apps/seat/submit" in it.url && "enc=" in it.url })
    }

    @Test
    fun remoteSubmitTreatsLoginPageAsSessionExpired() = runBlocking {
        val transport = object : SchoolHttpTransport {
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse = executeWithoutRedirects(request)
            override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse =
                SchoolHttpResponse(
                    statusCode = 200,
                    headers = emptyMap(),
                    body = """<html><body><form id="loginForm" action="https://sso.bjtu.edu.cn/sso/login"></form></body></html>"""
                        .encodeToByteArray(),
                    finalUrl = request.url,
                )
            override fun clearSession() = Unit
        }
        val remote = SchoolLibrarySeatRemoteDataSource(transport)
        val err = assertFailsWith<LibrarySeatException> {
            remote.submitReservation(12L, LocalDate(2026, 12, 18), "08:00", "14:00", "073")
        }
        assertEquals(LibrarySeatFailureKind.SESSION_EXPIRED, err.failure.kind)
    }

    @Test
    fun remoteSubmitFetchesTokenSignsEncAndSignInChecksInRoom() = runBlocking {
        val requests = mutableListOf<SchoolHttpRequest>()
        val transport = object : SchoolHttpTransport {
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse = executeWithoutRedirects(request)
            override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse {
                requests.add(request)
                return when {
                    "/front/third/apps/seat/select" in request.url -> SchoolHttpResponse(
                        statusCode = 200,
                        headers = emptyMap(),
                        body = "<script>var token = '0481bf1a636841d1974297d9660cb0d8';</script>".encodeToByteArray(),
                        finalUrl = request.url,
                    )
                    "data/apps/seat/submit" in request.url -> jsonOk("""{"success":true,"msg":"预约成功"}""", request.url)
                    "data/apps/seat/check/exist" in request.url -> jsonOk("""{"success":true,"data":{"existCount":0}}""", request.url)
                    "data/apps/seat/in/room" in request.url -> jsonOk("""{"success":false,"msg":"请先刷卡进入图书馆"}""", request.url)
                    else -> error("Unexpected URL: ${request.url}")
                }
            }
            override fun clearSession() = Unit
        }
        val remote = SchoolLibrarySeatRemoteDataSource(transport)
        val submit = remote.submitReservation(12L, LocalDate(2026, 12, 16), "18:00", "23:55", "001")
        assertTrue(submit.success)
        val submitReq = requests.first { "data/apps/seat/submit" in it.url }
        assertFalse(submitReq.retryable, "预约提交是 GET 写操作，必须显式关闭自动重试")
        assertTrue("enc=d3e3a1a9abbd21c67ce7ed0c537a477f" in submitReq.url)

        val reservation = LibrarySeatReservation(
            id = 9001L,
            roomId = 12L,
            roomName = "第一自习室（5层）",
            seatNum = "001",
            today = "2026-12-16",
            startTimeEpochMillis = 1L,
            endTimeEpochMillis = 2L,
            expireTimeEpochMillis = 3L,
            status = LibrarySeatReservationStatus.WAIT_CHECK_IN,
            isPosition = 8,
            uid = 10001L,
            deptId = 24676L,
        )
        val signRes = remote.signInReservation(reservation)
        assertFalse(signRes.success)
        assertEquals("请先刷卡进入图书馆", signRes.message)
        assertTrue(requests.none { "data/apps/seat/sign?" in it.url })
        assertFalse(requests.first { "data/apps/seat/in/room" in it.url }.retryable)
    }

    @Test
    fun librarySeatWriteRequestsAreMarkedNonRetryableWhileReadsStayRetryable() = runBlocking {
        val requests = mutableListOf<SchoolHttpRequest>()
        val transport = object : SchoolHttpTransport {
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse =
                executeWithoutRedirects(request)

            override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse {
                requests.add(request)
                return if ("data/apps/seat/index" in request.url) {
                    jsonOk("""{"success":true,"data":{}}""", request.url)
                } else {
                    jsonOk("""{"success":true,"msg":"ok"}""", request.url)
                }
            }

            override fun clearSession() = Unit
        }
        val remote = SchoolLibrarySeatRemoteDataSource(transport)
        assertTrue(remote.cancelReservation(1L).success)
        assertTrue(remote.leaveReservation(2L).success)
        assertTrue(remote.signBackReservation(3L).success)
        val writes = requests.filter { request ->
            listOf("seat/cancel", "seat/leave", "seat/signback").any { it in request.url }
        }
        assertEquals(3, writes.size)
        assertTrue(writes.all { !it.retryable }, "取消/暂离/退座写请求必须显式不可重试")

        val reservation = LibrarySeatReservation(
            id = 9001L,
            roomId = 12L,
            roomName = "第一自习室（5层）",
            seatNum = "001",
            today = "2026-12-16",
            startTimeEpochMillis = 1L,
            endTimeEpochMillis = 2L,
            expireTimeEpochMillis = 3L,
            status = LibrarySeatReservationStatus.WAIT_CHECK_IN,
        )
        assertTrue(remote.signInReservation(reservation).success)
        val signRequest = requests.last()
        assertTrue("data/apps/seat/sign?" in signRequest.url)
        assertFalse(signRequest.retryable, "签到写请求必须显式不可重试")

        remote.fetchIndexSummary()
        assertTrue(requests.last().retryable, "普通只读查询保持默认可重试")
    }

    private fun jsonOk(body: String, url: String) = SchoolHttpResponse(
        statusCode = 200,
        headers = emptyMap(),
        body = body.encodeToByteArray(),
        finalUrl = url,
    )
}
