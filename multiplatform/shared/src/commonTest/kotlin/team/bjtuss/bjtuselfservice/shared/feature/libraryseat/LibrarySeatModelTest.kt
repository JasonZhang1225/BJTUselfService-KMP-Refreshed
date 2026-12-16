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
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDayStatus
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatException
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailure
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailureKind
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRepository
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomGrid
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotAvailability
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotStats
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone

class LibrarySeatModelTest {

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
    fun manualSlotChoicePersistsAcrossRefreshAndFilterWorks() = runBlocking {
        val repo = FakeLibrarySeatRepository()
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 8, 15))

        model.initialize()
        model.selectSlot("18:00-23:55")
        model.refresh()

        assertEquals("18:00-23:55", model.state.value.selectedSlot?.key)
        assertEquals(2, model.state.value.visibleRooms.size)

        model.toggleOnlyAvailableRooms()
        assertEquals(listOf(12L), model.state.value.visibleRooms.map { it.id })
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
        assertTrue(model.state.value.actionNotice?.success == true)
    }

    private fun fixedClock(year: Int, month: Int, day: Int, hour: Int, minute: Int): Clock =
        MutableClock(LocalDateTime(year, month, day, hour, minute).toInstant(SchoolTimeZone))

    private class MutableClock(var current: Instant) : Clock {
        override fun now(): Instant = current
    }

    private class FakeLibrarySeatRepository(
        var morningEnded: Boolean = false,
        var tomorrowNotOpenUntil: Long? = null,
    ) : LibrarySeatRepository {
        val dayLoads = mutableListOf<LocalDate>()
        val gridLoads = mutableListOf<Long>()
        val submissions = mutableListOf<String>()
        var dayFailure: LibrarySeatFailure? = null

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
                    LibrarySeatSlotStats(slots[0], 100, availability = morningAvail, availableCount = if (morningAvail == LibrarySeatSlotAvailability.OPEN) 12 else 0, waitCheckInCount = if (morningAvail == LibrarySeatSlotAvailability.OPEN) 10 else 0, checkedInCount = if (morningAvail == LibrarySeatSlotAvailability.OPEN) 78 else 0, occupiedSeatNums = setOf("003")),
                    LibrarySeatSlotStats(slots[1], 100, availableCount = 5, waitCheckInCount = 6, checkedInCount = 89, occupiedSeatNums = setOf("002")),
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

        override suspend fun submitReservation(
            roomId: Long,
            date: LocalDate,
            startTime: String,
            endTime: String,
            seatNum: String,
        ): team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatActionResult {
            submissions.add("$roomId:$date:$startTime-$endTime:$seatNum")
            return team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatActionResult(true, "预约成功")
        }
    }
}
