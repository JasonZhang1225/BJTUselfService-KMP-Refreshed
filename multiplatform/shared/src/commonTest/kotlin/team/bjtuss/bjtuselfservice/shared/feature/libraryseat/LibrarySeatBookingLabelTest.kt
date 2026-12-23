package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.DEFAULT_BJTU_SEAT_SLOTS
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatTimeSlot

class LibrarySeatBookingLabelTest {

    @Test
    fun seatPickLabelCompactsRoomNameAndSeatNumber() {
        assertEquals("4-203", formatSeatPickLabel("第四自习室（2层）", "203"))
        assertEquals("1-96", formatSeatPickLabel("第一自习室（5层）", "096"))
        assertEquals("1-1", formatSeatPickLabel("第一自习室（5层）", "001"))
        assertEquals("2-10", formatSeatPickLabel("第二自习室(5层)", "010"))
        assertEquals("中厅 15", formatSeatPickLabel("中厅研讨室（5层）", "015"))
        assertEquals("10-7", formatSeatPickLabel("第十自习室（2层）", "007"))
        assertEquals("203", formatSeatPickLabel("", "203"))
    }

    @Test
    fun bookingRangeSummaryUsesTodayTomorrowAndPeriodRange() {
        val morning = DEFAULT_BJTU_SEAT_SLOTS[0]
        val afternoon = DEFAULT_BJTU_SEAT_SLOTS[1]
        val evening = DEFAULT_BJTU_SEAT_SLOTS[2]
        fun range(vararg slots: LibrarySeatTimeSlot) = LibrarySeatBookingRange(
            slots = slots.toList(),
            startTime = slots.first().startTime,
            endTime = slots.last().endTime,
            occupiedSeatNums = emptySet(),
            seatStatusByNum = emptyMap(),
        )
        assertEquals("今天上午", formatBookingRangeSummary(LibrarySeatDayOption.TODAY, range(morning)))
        assertEquals("今天下午", formatBookingRangeSummary(LibrarySeatDayOption.TODAY, range(afternoon)))
        assertEquals("今天晚上", formatBookingRangeSummary(LibrarySeatDayOption.TODAY, range(evening)))
        assertEquals("今天上午到下午", formatBookingRangeSummary(LibrarySeatDayOption.TODAY, range(morning, afternoon)))
        assertEquals("今天上午到晚上", formatBookingRangeSummary(LibrarySeatDayOption.TODAY, range(morning, afternoon, evening)))
        assertEquals("明天上午", formatBookingRangeSummary(LibrarySeatDayOption.TOMORROW, range(morning)))
        assertEquals("明天下午到晚上", formatBookingRangeSummary(LibrarySeatDayOption.TOMORROW, range(afternoon, evening)))
    }

    @Test
    fun pickedSeatMustStillBeInFreeSeatsToBook() {
        assertTrue(isPickedSeatBookable("001", listOf("001", "002")))
        assertFalse(isPickedSeatBookable("003", listOf("001", "002")))
        assertFalse(isPickedSeatBookable(null, listOf("001", "002")))
    }
}
