package team.bjtuss.bjtuselfservice.shared.feature.course

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.OccupancyWeekDate
import team.bjtuss.bjtuselfservice.shared.domain.course.Course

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
        assertEquals("概览" to null, courseWeekGroupLabels(state(0)))
        assertEquals("非教学周" to "10/26–11/1", courseWeekGroupLabels(state(0, LocalDate(2026, 10, 26))))
        assertEquals(
            "非教学周" to "校历未安排教学周",
            courseWeekGroupLabels(state(0, outsideTeachingWeeks = true)),
        )
    }

    @Test fun pagesAlwaysStartWithOverviewSoTheFirstPageHasNoPrevious() {
        val pages = courseScheduleWeekPages(state(14))
        assertTrue(pages.first().isOverview, "概览固定在最前，第一页没有上一周")
        assertTrue(pages.size > 1)
        assertEquals(1, pages.indexOfFirst { it.teachingWeek == 14 })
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
}
