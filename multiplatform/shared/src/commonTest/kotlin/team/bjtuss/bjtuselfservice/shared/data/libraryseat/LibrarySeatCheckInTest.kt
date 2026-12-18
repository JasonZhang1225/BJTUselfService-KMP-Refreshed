package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 签到窗口纯函数：系统字段优先，缺失时按提前预约/现约规则兜底。全部为虚构时间。 */
class LibrarySeatCheckInTest {
    private val bj = TimeZone.of("Asia/Shanghai")

    private fun ms(text: String): Long = LocalDateTime.parse(text).toInstant(bj).toEpochMilliseconds()

    private fun booking(
        start: String,
        created: String? = null,
        end: String = start,
        signMinutes: Int? = null,
        expire: String? = null,
        checkInStart: String? = null,
        checkInEnd: String? = null,
        immediateSeating: Boolean = false,
        status: LibrarySeatReservationStatus = LibrarySeatReservationStatus.WAIT_CHECK_IN,
    ) = LibrarySeatBooking(
        id = 1L,
        roomName = "第一自习室（5层）",
        seatNum = "042",
        startEpochMillis = ms(start),
        endEpochMillis = ms(end),
        createdAtEpochMillis = created?.let(::ms),
        expireTimeEpochMillis = expire?.let(::ms),
        signDurationMinutes = signMinutes,
        checkInStartEpochMillis = checkInStart?.let(::ms),
        checkInEndEpochMillis = checkInEnd?.let(::ms),
        status = status,
        immediateSeating = immediateSeating,
    )

    @Test
    fun advanceReservationUsesStartPlusMinusTwentyMinutes() {
        val window = librarySeatCheckInWindow(booking(start = "2026-12-18T14:00", created = "2026-12-18T08:05"))
        assertNotNullWindow(window)
        assertEquals(LibrarySeatBookingTiming.ADVANCE, window!!.timing)
        assertEquals(LibrarySeatCheckInSource.ADVANCE_RULE, window.source)
        assertEquals(ms("2026-12-18T13:40"), window.startEpochMillis)
        assertEquals(ms("2026-12-18T14:20"), window.endEpochMillis)
        assertEquals(ms("2026-12-18T14:20"), window.deadlineEpochMillis)
        assertTrue(window.isOpenAt(ms("2026-12-18T14:00")))
        assertFalse(window.isOpenAt(ms("2026-12-18T14:21")))
    }

    @Test
    fun immediateReservationDeadlineIsCreationPlusTwentyMinutes() {
        val created = "2026-12-18T08:05"
        val window = librarySeatCheckInWindow(booking(start = "2026-12-18T08:00", created = created, end = "2026-12-18T10:00"))
        assertNotNullWindow(window)
        assertEquals(LibrarySeatBookingTiming.IMMEDIATE, window!!.timing)
        assertEquals(LibrarySeatCheckInSource.IMMEDIATE_RULE, window.source)
        assertEquals(ms(created), window.startEpochMillis)
        assertEquals(ms("2026-12-18T08:25"), window.endEpochMillis)

        val sameMoment = librarySeatCheckInWindow(booking(start = created, created = created))
        assertEquals(LibrarySeatBookingTiming.IMMEDIATE, librarySeatBookingTiming(booking(start = created, created = created)))
        assertEquals(ms("2026-12-18T08:25"), sameMoment!!.endEpochMillis)

        val seatedNow = librarySeatCheckInWindow(
            booking(start = "2026-12-18T09:00", created = created, immediateSeating = true),
        )
        assertEquals(LibrarySeatBookingTiming.IMMEDIATE, seatedNow!!.timing)
        assertEquals(ms("2026-12-18T08:25"), seatedNow.endEpochMillis)
    }

    @Test
    fun systemFieldsTakePriorityOverFallbackRules() {
        val explicit = librarySeatCheckInWindow(
            booking(
                start = "2026-12-18T14:00",
                created = "2026-12-18T08:05",
                checkInStart = "2026-12-18T13:50",
                checkInEnd = "2026-12-18T14:10",
            ),
        )!!
        assertEquals(LibrarySeatCheckInSource.SYSTEM_WINDOW, explicit.source)
        assertEquals(ms("2026-12-18T13:50"), explicit.startEpochMillis)
        assertEquals(ms("2026-12-18T14:10"), explicit.endEpochMillis)

        val expireAdvance = librarySeatCheckInWindow(
            booking(start = "2026-12-18T14:00", created = "2026-12-18T08:05", expire = "2026-12-18T14:15"),
        )!!
        assertEquals(LibrarySeatCheckInSource.SYSTEM_EXPIRE, expireAdvance.source)
        assertEquals(ms("2026-12-18T13:40"), expireAdvance.startEpochMillis)
        assertEquals(ms("2026-12-18T14:15"), expireAdvance.endEpochMillis)

        val expireImmediate = librarySeatCheckInWindow(
            booking(start = "2026-12-18T08:00", created = "2026-12-18T08:05", expire = "2026-12-18T08:30"),
        )!!
        assertEquals(LibrarySeatBookingTiming.IMMEDIATE, expireImmediate.timing)
        assertEquals(LibrarySeatCheckInSource.SYSTEM_EXPIRE, expireImmediate.source)
        assertEquals(ms("2026-12-18T08:05"), expireImmediate.startEpochMillis)
        assertEquals(ms("2026-12-18T08:30"), expireImmediate.endEpochMillis)

        val customSign = librarySeatCheckInWindow(
            booking(start = "2026-12-18T14:00", created = "2026-12-18T08:05", signMinutes = 15),
        )!!
        assertEquals(ms("2026-12-18T13:45"), customSign.startEpochMillis)
        assertEquals(ms("2026-12-18T14:15"), customSign.endEpochMillis)
    }

    @Test
    fun crossMidnightWindowKeepsPreviousDayStartAndNextDayEnd() {
        val window = librarySeatCheckInWindow(
            booking(start = "2026-12-19T00:10", created = "2026-12-18T20:00", end = "2026-12-19T02:10"),
        )!!
        assertEquals(LibrarySeatBookingTiming.ADVANCE, window.timing)
        assertEquals(LibrarySeatCheckInSource.ADVANCE_RULE, window.source)
        assertEquals(ms("2026-12-18T23:50"), window.startEpochMillis)
        assertEquals(ms("2026-12-19T00:30"), window.endEpochMillis)
        assertTrue(window.isOpenAt(ms("2026-12-18T23:59")))
        assertTrue(window.isOpenAt(ms("2026-12-19T00:00")))
        assertTrue(window.isPast(ms("2026-12-19T00:31")))

        val immediateMidnight = librarySeatCheckInWindow(
            booking(start = "2026-12-18T23:55", created = "2026-12-18T23:55", immediateSeating = true),
        )!!
        assertEquals(ms("2026-12-19T00:15"), immediateMidnight.endEpochMillis)

        assertNull(librarySeatCheckInWindow(booking(start = "2026-12-18T14:00").copy(startEpochMillis = 0L)))
    }

    private fun assertNotNullWindow(window: LibrarySeatCheckInWindow?) {
        assertTrue(window != null, "签到窗口不应为空")
    }
}
