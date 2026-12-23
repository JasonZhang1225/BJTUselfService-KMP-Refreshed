package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.DEFAULT_BJTU_SEAT_SLOTS
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatActionResult
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDayStatus
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatException
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailure
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailureKind
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatIndexSummary
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRepository
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservation
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservationStatus
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomGrid
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotAvailability
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotStats
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone

class LibrarySeatModelTest {
    @Test
    fun midnightResetsTomorrowAndDropsYesterday() = runBlocking {
        var time = fixedClock(2026, 12, 16, 23, 59)
        val model = LibrarySeatModel(FakeLibrarySeatRepository(), clock = object : Clock {
            override fun now() = time.now()
        })
        model.initialize()
        model.selectDay(LibrarySeatDayOption.TOMORROW)
        assertEquals(LibrarySeatDayOption.TOMORROW, model.state.value.dayOption)
        time = fixedClock(2026, 12, 17, 0, 1)
        model.initialize()
        val state = model.state.value
        assertEquals(LibrarySeatDayOption.TODAY, state.dayOption)
        assertEquals(LocalDate(2026, 12, 17), state.activeSnapshot?.date)
        assertFalse(state.tomorrowOpenNow)
        model.selectDay(LibrarySeatDayOption.TOMORROW)
        assertEquals(LibrarySeatDayOption.TODAY, model.state.value.dayOption)
        assertEquals(setOf(LibrarySeatDayOption.TODAY), state.snapshotsByDay.keys)
    }


    @Test
    fun initializeLoadsTodayAndFocusesActiveSlotAtMorning() = runBlocking {
        val repo = FakeLibrarySeatRepository()
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 8, 30))

        model.initialize()
        val state = model.state.value

        assertFalse(state.loading)
        assertNotNull(state.activeSnapshot)
        assertEquals("08:00-14:00", state.selectedSlot?.key)
        assertEquals(1, repo.dayLoads.size)
        val summary = state.selectedSlotSummary
        assertNotNull(summary)
        assertEquals(12, summary.availableCount)
        assertEquals(18, summary.waitCheckInCount)
    }

    @Test
    fun endedMorningSlotIsNotSelectableInAfternoon() = runBlocking {
        val repo = FakeLibrarySeatRepository(morningEnded = true)
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 15, 0))

        model.initialize()
        assertEquals("14:00-18:00", model.state.value.selectedSlot?.key)
        assertEquals(listOf("14:00-18:00", "18:00-23:55"), model.state.value.openSlots.map { it.key })

        // Clicking an ended slot must not switch selection to it.
        model.selectSlot("08:00-14:00")
        assertEquals("14:00-18:00", model.state.value.selectedSlot?.key)
    }

    @Test
    fun switchingToTomorrowLoadsLazilyAndRefetchesAfterCrossingOpenTime() = runBlocking {
        val clock = MutableClock(LocalDateTime(2026, 12, 16, 19, 0).toInstant(SchoolTimeZone))
        val tomorrowOpenAt = LocalDateTime(2026, 12, 16, 20, 0).toInstant(SchoolTimeZone).toEpochMilliseconds()
        val repo = FakeLibrarySeatRepository(tomorrowNotOpenUntil = tomorrowOpenAt)
        val model = LibrarySeatModel(repo, clock = clock)

        model.initialize()
        assertTrue(model.state.value.showDayPicker)
        assertFalse(model.state.value.tomorrowOpenNow, "before 20:00 tomorrow should be locked")
        // Before 20:00, attempting to switch to tomorrow is ignored and does not hit network.
        model.selectDay(LibrarySeatDayOption.TOMORROW)
        assertEquals(LibrarySeatDayOption.TODAY, model.state.value.dayOption)
        assertEquals(1, repo.dayLoads.size)

        // Advance clock past 20:00 -> switching to tomorrow succeeds and fetches tomorrow!
        clock.current = LocalDateTime(2026, 12, 16, 20, 5).toInstant(SchoolTimeZone)
        repo.tomorrowNotOpenUntil = null
        model.selectDay(LibrarySeatDayOption.TOMORROW)
        assertTrue(model.state.value.tomorrowOpenNow, "after 20:00 tomorrow should be open")
        assertEquals(LibrarySeatDayOption.TOMORROW, model.state.value.dayOption)
        assertEquals(2, repo.dayLoads.size)
        assertEquals(LibrarySeatDayStatus.OPEN, model.state.value.activeSnapshot?.dayStatus)
        assertEquals("08:00-14:00", model.state.value.selectedSlot?.key)

        // Switching back to today reuses cached snapshot.
        model.selectDay(LibrarySeatDayOption.TODAY)
        assertEquals(2, repo.dayLoads.size)
    }

    @Test
    fun manualSlotChoicePersistsAcrossRefreshAndAllRoomsRemainVisible() = runBlocking {
        val repo = FakeLibrarySeatRepository()
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 8, 15))

        model.initialize()
        model.selectSlot("18:00-23:55")
        model.refresh()

        assertEquals("18:00-23:55", model.state.value.selectedSlot?.key)
        // 默认展示全部自习室（包括当前时段没有空座的房间），不再有「仅看有空座」筛选。
        assertEquals(listOf(12L, 13L), model.state.value.activeSnapshot?.rooms?.map { it.id })
    }

    @Test
    fun refreshFailureKeepsExistingSnapshot() = runBlocking {
        val repo = FakeLibrarySeatRepository()
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        model.initialize()
        val before = model.state.value.activeSnapshot

        repo.dayFailure = LibrarySeatFailure(LibrarySeatFailureKind.NETWORK)
        model.refresh()

        val after = model.state.value
        assertEquals(before, after.activeSnapshot)
        assertEquals(LibrarySeatFailureKind.NETWORK, after.failure?.kind)
        assertFalse(after.refreshing)
    }

    @Test
    fun openRoomDetailFetchesGridOnceAndCaches() = runBlocking {
        val repo = FakeLibrarySeatRepository()
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        model.initialize()

        model.openRoomDetail(12L)
        assertEquals(12L, model.state.value.selectedRoom?.id)
        assertEquals(listOf("001", "002", "003"), model.state.value.selectedRoomGrid?.seatNums)
        assertEquals(1, repo.gridLoads.size)

        model.closeRoomDetail()
        assertNull(model.state.value.selectedRoom)

        model.openRoomDetail(12L)
        assertEquals(1, repo.gridLoads.size)
        assertTrue(model.state.value.roomGrids.containsKey(12L))
    }

    @Test
    fun bookingMultiSlotRangeIntersectsFreeSeatsAndSubmits() = runBlocking {
        val repo = FakeLibrarySeatRepository()
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        model.initialize()

        model.openRoomDetail(12L)
        assertEquals(setOf("08:00-14:00"), model.state.value.bookingSlotKeys)
        model.pickSeat("002")
        assertEquals("002", model.state.value.pickedSeatNum)

        // Extend continuously to 08:00-18:00 -> seat 002 is occupied in afternoon, so picked seat clears.
        model.toggleBookingSlot("14:00-18:00")
        assertEquals(setOf("08:00-14:00", "14:00-18:00"), model.state.value.bookingSlotKeys)
        assertEquals("08:00–18:00", model.state.value.selectedBookingRange?.label)
        assertNull(model.state.value.pickedSeatNum)

        // Pick a seat free across both slots and submit.
        model.pickSeat("001")
        model.bookPickedSeat()

        assertEquals(1, repo.submissions.size)
        assertEquals("12:2026-12-16:08:00-18:00:001", repo.submissions.single())
        assertNull(model.state.value.selectedRoom)
        val dialog = model.state.value.resultDialog
        assertNotNull(dialog)
        assertTrue(dialog.success)
        assertEquals("预约成功", dialog.title)
        assertTrue("第一自习室（5层） 001号" in dialog.message)
    }

    @Test
    fun bookingFailureShowsResultDialogKeepsSheetOpenAndAllowsRetry() = runBlocking {
        val repo = FakeLibrarySeatRepository()
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        model.initialize()
        model.openRoomDetail(12L)
        model.pickSeat("001")

        repo.submitResult = LibrarySeatActionResult(false, "该座位已被占用，请选择其他座位。")
        model.bookPickedSeat()

        val failure = model.state.value.resultDialog
        assertNotNull(failure)
        assertFalse(failure.success)
        assertEquals("预约失败", failure.title)
        assertEquals("该座位已被占用，请选择其他座位。", failure.message)
        assertFalse(model.state.value.actionInProgress)
        // 失败后保留选座弹层和已选座位，方便直接换座或重试。
        assertEquals(12L, model.state.value.selectedRoom?.id)
        assertEquals("001", model.state.value.pickedSeatNum)

        repo.submitResult = LibrarySeatActionResult(true, "预约成功")
        model.bookPickedSeat()
        assertNull(model.state.value.selectedRoom)
        assertEquals("预约成功", model.state.value.resultDialog?.title)
    }

    @Test
    fun reservationActionSuccessAndFailureBothUseResultDialog() = runBlocking {
        val repo = FakeLibrarySeatRepository()
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        model.initialize()
        val reservation = sampleReservation()

        // 学校业务失败（例如「不可再次签到」）进入居中弹窗模型，且状态复位可再次操作。
        repo.signInResult = LibrarySeatActionResult(false, "您存在未签退座位，不可再次签到。")
        model.signInReservation(reservation)
        val failed = model.state.value.resultDialog
        assertNotNull(failed)
        assertFalse(failed.success)
        assertEquals("签到失败", failed.title)
        assertEquals("您存在未签退座位，不可再次签到。", failed.message)
        assertFalse(model.state.value.actionInProgress)
        assertNotNull(model.state.value.activeSnapshot)

        model.dismissResultDialog()
        assertNull(model.state.value.resultDialog)

        // 成功结果同样用弹窗模型，并在成功后刷新数据。
        val loadsBefore = repo.dayLoads.size
        repo.signInResult = LibrarySeatActionResult(true, "签到成功。")
        model.signInReservation(reservation)
        val succeeded = model.state.value.resultDialog
        assertNotNull(succeeded)
        assertTrue(succeeded.success)
        assertEquals("签到成功", succeeded.title)
        assertEquals("签到成功。", succeeded.message)
        assertFalse(model.state.value.actionInProgress)
        assertTrue(repo.dayLoads.size > loadsBefore)

        // 取消预约失败也有独立标题与原因。
        repo.cancelResult = LibrarySeatActionResult(false, "今日取消次数已达上限。")
        model.cancelReservation(reservation.id)
        val cancelFailed = model.state.value.resultDialog
        assertNotNull(cancelFailed)
        assertFalse(cancelFailed.success)
        assertEquals("取消预约失败", cancelFailed.title)
        assertEquals("今日取消次数已达上限。", cancelFailed.message)
        assertFalse(model.state.value.actionInProgress)
    }

    @Test
    fun reservationActionExceptionRestoresLoadingStateAndShowsFailureDialog() = runBlocking {
        val repo = FakeLibrarySeatRepository()
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        model.initialize()

        repo.leaveError = LibrarySeatException(LibrarySeatFailure(LibrarySeatFailureKind.NETWORK))
        model.leaveReservation(1001L)

        val dialog = model.state.value.resultDialog
        assertNotNull(dialog)
        assertFalse(dialog.success)
        assertEquals("暂离失败", dialog.title)
        assertTrue(dialog.message.isNotBlank())
        assertFalse(model.state.value.actionInProgress)
    }

    @Test
    fun refreshDropsExpiredBookingSlotKeysAndResetsToNewDefault() = runBlocking {
        val clock = MutableClock(LocalDateTime(2026, 12, 16, 9, 0).toInstant(SchoolTimeZone))
        val repo = FakeLibrarySeatRepository()
        val model = LibrarySeatModel(repo, clock = clock)
        model.initialize()
        model.openRoomDetail(12L)
        assertEquals(setOf("08:00-14:00"), model.state.value.bookingSlotKeys)

        clock.current = LocalDateTime(2026, 12, 16, 14, 30).toInstant(SchoolTimeZone)
        repo.morningEnded = true
        model.refresh()

        assertEquals("14:00-18:00", model.state.value.selectedSlotKey)
        assertEquals(setOf("14:00-18:00"), model.state.value.bookingSlotKeys)
        assertEquals("14:00–18:00", model.state.value.selectedBookingRange?.label)
    }

    @Test
    fun selectedBookingRangeFailsClosedWhenBookingSlotKeysNoLongerMatch() = runBlocking {
        val repo = FakeLibrarySeatRepository(morningEnded = true)
        val snapshot = repo.loadDaySnapshot(LocalDate(2026, 12, 16))
        val state = LibrarySeatUiState(
            dayOption = LibrarySeatDayOption.TODAY,
            snapshotsByDay = mapOf(LibrarySeatDayOption.TODAY to snapshot),
            selectedSlotKey = "14:00-18:00",
            selectedRoomId = 12L,
            bookingSlotKeys = setOf("08:00-14:00"),
        )
        assertNull(state.selectedBookingRange)
        assertTrue(state.copy(bookingSlotKeys = emptySet()).selectedBookingRange != null)
    }

    @Test
    fun refreshClearsPickedSeatNumOnceItBecomesOccupied() = runBlocking {
        val repo = FakeLibrarySeatRepository()
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        model.initialize()
        model.openRoomDetail(12L)
        model.pickSeat("002")
        model.refresh()
        assertEquals("002", model.state.value.pickedSeatNum)

        repo.morningOccupiedSeatNums = setOf("002", "003")
        model.refresh()
        assertNull(model.state.value.pickedSeatNum)
    }

    @Test
    fun loadIndexSummarySessionExpiredIsSurfacedInsteadOfBeingSilentlySwallowed() = runBlocking {
        val repo = FakeLibrarySeatRepository(
            indexSummaryFailure = LibrarySeatException(LibrarySeatFailure(LibrarySeatFailureKind.SESSION_EXPIRED)),
        )
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        model.initialize()
        assertEquals(LibrarySeatFailureKind.SESSION_EXPIRED, model.state.value.failure?.kind)
        assertNull(model.state.value.activeSnapshot)
    }

    @Test
    fun loadIndexSummaryOtherFailureIsSurfacedWithoutDroppingSnapshot() = runBlocking {
        val repo = FakeLibrarySeatRepository(
            indexSummaryFailure = LibrarySeatException(LibrarySeatFailure(LibrarySeatFailureKind.NETWORK)),
        )
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        model.initialize()
        val state = model.state.value
        assertNotNull(state.activeSnapshot)
        assertEquals(LibrarySeatFailureKind.NETWORK, state.failure?.kind)
    }

    private fun sampleReservation(): LibrarySeatReservation = LibrarySeatReservation(
        id = 1001L,
        roomId = 12L,
        roomName = "第一自习室（5层）",
        seatNum = "001",
        today = "2026-12-16",
        startTimeEpochMillis = 1_797_465_600_000L,
        endTimeEpochMillis = 1_797_495_000_000L,
        expireTimeEpochMillis = 1_797_466_800_000L,
        status = LibrarySeatReservationStatus.WAIT_CHECK_IN,
    )

    private fun fixedClock(year: Int, month: Int, day: Int, hour: Int, minute: Int): Clock =
        MutableClock(LocalDateTime(year, month, day, hour, minute).toInstant(SchoolTimeZone))

    private class MutableClock(var current: Instant) : Clock {
        override fun now(): Instant = current
    }

    private class FakeLibrarySeatRepository(
        var morningEnded: Boolean = false,
        var tomorrowNotOpenUntil: Long? = null,
        var morningOccupiedSeatNums: Set<String> = setOf("003"),
        var afternoonOccupiedSeatNums: Set<String> = setOf("002"),
        var indexSummary: LibrarySeatIndexSummary = LibrarySeatIndexSummary(),
        var indexSummaryFailure: Exception? = null,
    ) : LibrarySeatRepository {
        val dayLoads = mutableListOf<LocalDate>()
        val gridLoads = mutableListOf<Long>()
        val submissions = mutableListOf<String>()
        val actionCalls = mutableListOf<String>()
        var dayFailure: LibrarySeatFailure? = null
        var submitResult = LibrarySeatActionResult(true, "预约成功")
        var cancelResult = LibrarySeatActionResult(true, "已取消预约。")
        var leaveResult = LibrarySeatActionResult(true, "已操作暂离，请在规定时间内返回落座。")
        var signBackResult = LibrarySeatActionResult(true, "已成功退座。")
        var signInResult = LibrarySeatActionResult(true, "签到成功。")
        var leaveError: Exception? = null

        override suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot {
            dayLoads.add(date)
            dayFailure?.let { throw LibrarySeatException(it) }
            val slots = DEFAULT_BJTU_SEAT_SLOTS
            if (date == LocalDate(2026, 12, 17) && tomorrowNotOpenUntil != null) {
                val room = LibrarySeatRoomOverview(
                    id = 12L,
                    name = "第一自习室（5层）",
                    capacity = 100,
                    curUsedCount = 0,
                    beforeOpenEpochMillis = tomorrowNotOpenUntil,
                    slotStats = slots.map { LibrarySeatSlotStats(it, 100, availability = LibrarySeatSlotAvailability.NOT_OPEN_YET) },
                )
                return LibrarySeatDaySnapshot(date, slots, listOf(room), maxAdvanceDays = 1, fetchedAtEpochSeconds = 1_797_400_000L, openAtEpochMillis = tomorrowNotOpenUntil)
            }
            val morningAvail = if (morningEnded && date == LocalDate(2026, 12, 16)) {
                LibrarySeatSlotAvailability.ENDED
            } else {
                LibrarySeatSlotAvailability.OPEN
            }
            val room12 = LibrarySeatRoomOverview(
                id = 12L,
                name = "第一自习室（5层）",
                capacity = 100,
                curUsedCount = 88,
                slotStats = listOf(
                    LibrarySeatSlotStats(slots[0], 100, availability = morningAvail, availableCount = if (morningAvail == LibrarySeatSlotAvailability.OPEN) 12 else 0, waitCheckInCount = if (morningAvail == LibrarySeatSlotAvailability.OPEN) 10 else 0, checkedInCount = if (morningAvail == LibrarySeatSlotAvailability.OPEN) 78 else 0, occupiedSeatNums = morningOccupiedSeatNums),
                    LibrarySeatSlotStats(slots[1], 100, availableCount = 5, waitCheckInCount = 6, checkedInCount = 89, occupiedSeatNums = afternoonOccupiedSeatNums),
                    LibrarySeatSlotStats(slots[2], 100, availableCount = 3, waitCheckInCount = 4, checkedInCount = 93),
                ),
            )
            val room13 = LibrarySeatRoomOverview(
                id = 13L,
                name = "第二自习室（5层）",
                capacity = 100,
                curUsedCount = 100,
                slotStats = listOf(
                    LibrarySeatSlotStats(slots[0], 100, availability = morningAvail, availableCount = 0, waitCheckInCount = if (morningAvail == LibrarySeatSlotAvailability.OPEN) 8 else 0, checkedInCount = if (morningAvail == LibrarySeatSlotAvailability.OPEN) 92 else 0),
                    LibrarySeatSlotStats(slots[1], 100, availableCount = 2, waitCheckInCount = 3, checkedInCount = 95),
                    LibrarySeatSlotStats(slots[2], 100, availableCount = 0, waitCheckInCount = 5, checkedInCount = 95),
                ),
            )
            return LibrarySeatDaySnapshot(
                date = date,
                slots = slots,
                rooms = listOf(room12, room13),
                maxAdvanceDays = 1,
                fetchedAtEpochSeconds = 1_797_400_000L,
            )
        }

        override suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid {
            gridLoads.add(roomId)
            return LibrarySeatRoomGrid(roomId, listOf("001", "002", "003"))
        }

        override suspend fun loadIndexSummary(): LibrarySeatIndexSummary {
            indexSummaryFailure?.let { throw it }
            return indexSummary
        }

        override suspend fun submitReservation(
            roomId: Long,
            date: LocalDate,
            startTime: String,
            endTime: String,
            seatNum: String,
        ): LibrarySeatActionResult {
            submissions.add("$roomId:$date:$startTime-$endTime:$seatNum")
            return submitResult
        }

        override suspend fun cancelReservation(reserveId: Long): LibrarySeatActionResult {
            actionCalls.add("cancel:$reserveId")
            return cancelResult
        }

        override suspend fun leaveReservation(reserveId: Long): LibrarySeatActionResult {
            actionCalls.add("leave:$reserveId")
            leaveError?.let { throw it }
            return leaveResult
        }

        override suspend fun signBackReservation(reserveId: Long): LibrarySeatActionResult {
            actionCalls.add("signBack:$reserveId")
            return signBackResult
        }

        override suspend fun signInReservation(reservation: LibrarySeatReservation): LibrarySeatActionResult {
            actionCalls.add("signIn:${reservation.id}")
            return signInResult
        }
    }
}
