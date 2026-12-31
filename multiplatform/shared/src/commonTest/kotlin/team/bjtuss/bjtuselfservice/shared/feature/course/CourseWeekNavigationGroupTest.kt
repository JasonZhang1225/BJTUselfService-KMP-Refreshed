package team.bjtuss.bjtuselfservice.shared.feature.course

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.OccupancyWeekDate
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.presentation.course.buildCourseColorSlotMap
import team.bjtuss.bjtuselfservice.shared.presentation.course.tones

/**
 * Wave B 课表：连接式周次导航的中央文案与边界，以及「进行中」判定。
 * 箭头是否禁用由 [CourseScheduleScreenModel.canMoveWeekBy] 按同一份页面列表决定；
 * 程序切周不覆盖手动选周由 CourseScheduleScreenModelTest 覆盖。
 */
class CourseWeekNavigationGroupTest {
    private val calendar = listOf(
        OccupancyWeekDate(week = 14, startMonthDay = "12/1", endMonthDay = "12/7", startDate = LocalDate(2026, 12, 1)),
    )

    private fun state(
        selectedWeek: Int,
        nonTeachingStart: LocalDate? = null,
        outsideTeachingWeeks: Boolean = false,
    ) = CourseScheduleUiState(
        selectedWeek = selectedWeek,
        academicWeeks = calendar,
        selectedNonTeachingWeekStart = nonTeachingStart,
        dateOutsideTeachingWeeks = outsideTeachingWeeks,
    )

    @Test fun labelsCoverTeachingOverviewAndNonTeachingWeeks() {
        assertEquals("第 14 周" to "12/1–12/7", courseWeekGroupLabels(state(14)))
        assertEquals("概览（左右切换周数）" to null, courseWeekGroupLabels(state(0)))
        assertEquals("非教学周" to "10/26–11/1", courseWeekGroupLabels(state(0, LocalDate(2026, 10, 26))))
        assertEquals(
            "非教学周" to "校历未安排教学周",
            courseWeekGroupLabels(state(0, outsideTeachingWeeks = true)),
        )
    }

    @Test fun weekPickerAlwaysOffersWeeksOneThroughTwentyOne() {
        val emptyPages = courseWeekPickerPages(CourseScheduleUiState())
        assertEquals((1..21).toList(), emptyPages.map { it.teachingWeek })

        val longCalendar = (1..27).map { week ->
            val start = LocalDate(2026, 3, 2).let { base ->
                kotlinx.datetime.LocalDate.fromEpochDays(base.toEpochDays() + (week - 1) * 7)
            }
            OccupancyWeekDate(week = week, startMonthDay = "", endMonthDay = "", startDate = start)
        }
        val cappedPages = courseWeekPickerPages(CourseScheduleUiState(academicWeeks = longCalendar))
        assertEquals((1..21).toList(), cappedPages.map { it.teachingWeek })
        assertTrue(cappedPages.all { it.startDate != null })

        val gappedCalendar = listOf(
            OccupancyWeekDate(week = 1, startMonthDay = "", endMonthDay = "", startDate = LocalDate(2026, 9, 7)),
            OccupancyWeekDate(week = 2, startMonthDay = "", endMonthDay = "", startDate = LocalDate(2026, 9, 21)),
        )
        val gappedPages = courseWeekPickerPages(CourseScheduleUiState(academicWeeks = gappedCalendar))
        assertEquals((1..21).toList(), gappedPages.mapNotNull { it.teachingWeek })
        assertTrue(gappedPages.any { it.isNonTeachingWeek && it.startDate == LocalDate(2026, 9, 14) })
    }

    @Test fun pagesAlwaysStartWithOverviewSoTheFirstPageHasNoPrevious() {
        val pages = courseScheduleWeekPages(state(14))
        assertTrue(pages.first().isOverview, "概览固定在最前，第一页没有上一周")
        assertTrue(pages.size > 1)
        assertEquals(1, pages.indexOfFirst { it.teachingWeek == 14 })
    }

    @Test fun weekNavigationStopsAtWeekTwentyOneInsteadOfThirty() {
        val fallbackPages = courseScheduleWeekPages(CourseScheduleUiState())
        assertEquals(21, fallbackPages.last().teachingWeek)

        val longCalendar = (1..27).map { week ->
            val start = LocalDate.fromEpochDays(LocalDate(2026, 3, 2).toEpochDays() + (week - 1) * 7)
            OccupancyWeekDate(week = week, startMonthDay = "", endMonthDay = "", startDate = start)
        }
        val cappedPages = courseScheduleWeekPages(CourseScheduleUiState(academicWeeks = longCalendar))
        assertEquals(21, cappedPages.last().teachingWeek)

        val model = CourseScheduleScreenModel(object : team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleRepository {
            override fun load() = team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleSnapshot(emptyList(), 20)
            override suspend fun refresh() = team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleRefreshResult.Success(load())
        })
        model.selectWeek(20)
        assertTrue(model.canMoveWeekBy(1))
        model.moveWeekBy(1)
        assertEquals(21, model.state.value.selectedWeek)
        assertFalse(model.canMoveWeekBy(1))
        model.moveWeekBy(1)
        assertEquals(21, model.state.value.selectedWeek)
    }

    @Test fun ongoingFollowsTheSchoolClockAndEventTimes() {
        val course = Course(
            id = 1, courseId = "C1", courseName = "示例课程", courseTeacher = "",
            courseLocationIndex = 0, courseTime = "第1-16周", coursePlace = "", isCurrentSemester = false,
        )
        val date = LocalDate(2026, 12, 1)
        assertTrue(courseOngoingNow(course, date, staggered = false, now = LocalDateTime(date, LocalTime(8, 30))))
        assertFalse(courseOngoingNow(course, date, false, LocalDateTime(date, LocalTime(7, 59))))
        val selection = course.copy(isCurrentSemester = true)
        assertFalse(courseOngoingNow(selection, date, false, LocalDateTime(date, LocalTime(8, 30))))
        // 结束时刻不算进行中。
        assertFalse(courseOngoingNow(course, date, false, LocalDateTime(date, LocalTime(9, 50))))
        assertFalse(courseOngoingNow(course, LocalDate(2026, 12, 2), false, LocalDateTime(date, LocalTime(8, 30))))
        val lab = course.copy(scheduleEventKind = "physicslab", scheduleEventTime = "13:20-15:50")
        val futureLab = lab.copy(scheduleEventDate = "2027-03-01")
        assertFalse(courseOngoingNow(futureLab, date, false, LocalDateTime(date, LocalTime(14, 0))))
        assertTrue(courseOngoingNow(lab, date, false, LocalDateTime(date, LocalTime(14, 0))))
        assertFalse(courseOngoingNow(lab, date, false, LocalDateTime(date, LocalTime(8, 30))))
    }

    @Test fun weekendsCanBeHiddenIndependentlyWithoutRenumberingSunday() {
        assertEquals((0..6).toList(), scheduleGridDays(true, true))
        assertEquals((0..5).toList(), scheduleGridDays(true, false))
        assertEquals(listOf(0, 1, 2, 3, 4, 6), scheduleGridDays(false, true))
        assertEquals((0..4).toList(), scheduleGridDays(false, false))
    }

    @Test fun consecutiveSlotsRequireTheSameUncontestedClass() {
        val first = Course(1, "CS", "程序设计", "教师", 41, "第1-16周", "SY101", false)
        val second = first.copy(id = 2, courseLocationIndex = 49)
        fun span(vararg entries: Course) = courseSlotSpan(mapOf(41 to listOf(first), 49 to entries.toList()), 41)
        assertEquals(2, span(second))
        assertEquals(1, span(second.copy(coursePlace = "SY102")))
        assertEquals(1, span(second.copy(courseTime = "第2周")))
        assertEquals(1, span(second, second.copy(id = 3)))
    }

    @Test fun mergedMorningPairKeepsActualTimesForOngoingStatus() {
        val date = LocalDate(2026, 12, 4)
        val first = Course(1, "CS", "程序设计", "教师", 5, "第1-16周", "SX305", false)
        val second = first.copy(id = 2, courseLocationIndex = 13)
        val span = selectedOrdinaryCourseSpan(first, listOf(first, second))
        assertEquals(2, span)
        fun ongoing(hour: Int, minute: Int, staggered: Boolean) =
            courseOngoingNow(first, date, staggered, LocalDateTime(date, LocalTime(hour, minute)), span)
        assertTrue(ongoing(8, 30, true))
        assertFalse(ongoing(10, 15, true))
        assertTrue(ongoing(10, 15, false))
        assertTrue(ongoing(10, 30, true))
        assertTrue(ongoing(12, 10, true))
        assertFalse(ongoing(12, 10, false))
        assertFalse(ongoing(12, 20, true))
    }

    @Test fun mergedOrdinaryCourseOngoingChecksEachSlotWithoutMarkingBreak() {
        val date = LocalDate(2026, 12, 1)
        val sixthSlot = Course(
            id = 10, courseId = "C10", courseName = "晚间连堂课", courseTeacher = "教师",
            courseLocationIndex = 5 * 8 + 2, courseTime = "第1-16周", coursePlace = "SY101", isCurrentSemester = false,
        )
        assertTrue(courseOngoingNow(sixthSlot, date, staggered = false, now = LocalDateTime(date, LocalTime(19, 30)), slotSpan = 2))
        assertFalse(courseOngoingNow(sixthSlot, date, staggered = false, now = LocalDateTime(date, LocalTime(20, 55)), slotSpan = 2))
        assertTrue(courseOngoingNow(sixthSlot, date, staggered = false, now = LocalDateTime(date, LocalTime(21, 10)), slotSpan = 2))
        assertFalse(courseOngoingNow(sixthSlot, date, staggered = false, now = LocalDateTime(date, LocalTime(21, 50)), slotSpan = 2))
    }

    @Test fun selectedOrdinarySpanIgnoresOverlappingEvents() {
        val slot4 = Course(1, "CS", "程序设计", "教师", 3 * 8 + 4, "第11周", "SY101", false)
        val slot5 = slot4.copy(id = 2, courseLocationIndex = 4 * 8 + 4)
        val lab = slot4.copy(id = -9, courseId = "physicslab-9", scheduleEventKind = "physicslab", scheduleEventTime = "13:00-16:20")
        assertEquals(2, selectedOrdinaryCourseSpan(slot4, listOf(slot4, slot5, lab)))
        assertEquals(1, selectedOrdinaryCourseSpan(lab, listOf(slot4, slot5, lab)))
    }

    @Test fun badgeContentColorMaintainsWcagContrastAcrossAllTones() {
        fun contrast(fg: Color, bg: Color): Float {
            val l1 = fg.luminance()
            val l2 = bg.luminance()
            val hi = maxOf(l1, l2)
            val lo = minOf(l1, l2)
            return (hi + 0.05f) / (lo + 0.05f)
        }
        val accents = team.bjtuss.bjtuselfservice.shared.presentation.course.CourseDistinctTones
            .flatMap { listOf(it.accent, it.darkAccent) } +
            team.bjtuss.bjtuselfservice.shared.presentation.course.CourseColorCategory.entries
                .flatMap { listOf(it.tones.accent, it.tones.darkAccent) }
        for (hex in accents) {
            val bg = Color(0xFF000000 or hex)
            val fg = badgeContentColor(bg)
            assertTrue(contrast(fg, bg) >= 4.5f, "contrast below 4.5 for 0x${hex.toString(16)}")
        }
    }

    @Test fun distinctColorSlotsKeepSameCourseConsistentAndSeparateDifferentCourses() {
        val courses = listOf(
            Course(1, "M101", "高等数学", "", 1, "第1-16周", "SY101", false),
            Course(2, "M102", "高等数学[本]", "", 19, "第1-16周", "SY101", false),
            Course(3, "CS201", "数据结构", "", 9, "第1-16周", "SY203", false),
            Course(4, "EE301", "电路分析", "", 11, "第1-16周", "YF105", false),
            Course(5, "LAB1", "物理实验", "", 25, "第5周", "7312B", false, scheduleEventKind = "physicslab"),
        )
        val slots = buildCourseColorSlotMap(courses)
        assertEquals(3, slots.size)
        assertEquals(slots.values.toSet().size, 3)
        assertEquals(setOf("高等数学", "数据结构", "电路分析"), slots.keys)
    }
}
