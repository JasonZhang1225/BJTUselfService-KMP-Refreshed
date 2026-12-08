package team.bjtuss.bjtuselfservice.shared.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDateTime
import team.bjtuss.bjtuselfservice.shared.domain.course.Course

class HomeNowSessionTest {
    private fun course(name: String, index: Int, place: String = "海淀西校区,思源西楼,SX501") = Course(
        courseId = name,
        courseName = name,
        courseTeacher = "崔晓龙",
        courseLocationIndex = index,
        courseTime = "第1-8周",
        coursePlace = place,
        isCurrentSemester = false,
    )

    private fun lab(name: String, time: String) = Course(
        courseId = name,
        courseName = name,
        courseTeacher = "实验教师",
        courseLocationIndex = 0,
        courseTime = "第1-8周",
        coursePlace = "实验楼",
        isCurrentSemester = false,
        scheduleEventKind = "physicslab",
        scheduleEventTime = time,
    )

    // 2026-10-08 周四；第一节 index = 0*8+4 = 4，第二节 = 12。
    @Test
    fun ongoingMorningClassIsPicked() {
        val sessions = pickHomeNowSessions(
            listOf(course("工业产品创新设计", 4), course("下午课", 28)),
            emptyList(),
            LocalDateTime(2026, 10, 8, 9, 10),
        )
        assertEquals(1, sessions.size)
        assertEquals("工业产品创新设计", sessions.single().course.courseName)
        assertTrue(sessions.single().ongoing)
        assertEquals("08:00–09:50", sessions.single().timeRange)
    }

    @Test
    fun gapBetweenPeriodsPicksTheNextClass() {
        val sessions = pickHomeNowSessions(
            listOf(course("工业产品创新设计", 4), course("下午课", 28)),
            emptyList(),
            LocalDateTime(2026, 10, 8, 9, 55),
        )
        assertEquals("下午课", sessions.single().course.courseName)
        assertEquals(false, sessions.single().ongoing)
        assertEquals("14:10–16:00", sessions.single().timeRange)
    }

    @Test
    fun afterLastClassReturnsNothing() {
        assertTrue(
            pickHomeNowSessions(
                listOf(course("工业产品创新设计", 4)),
                emptyList(),
                LocalDateTime(2026, 10, 8, 22, 0),
            ).isEmpty(),
        )
    }

    @Test
    fun ongoingLabIsPickedAsInProgress() {
        val sessions = pickHomeNowSessions(
            emptyList(),
            listOf(lab("专题测试实验", "13:00-16:20")),
            LocalDateTime(2026, 10, 8, 14, 0),
        )
        assertEquals("专题测试实验", sessions.single().course.courseName)
        assertTrue(sessions.single().ongoing)
        assertTrue(sessions.single().isLab)
    }

    @Test
    fun overlappingCourseAndLabBothShowWhenOngoing() {
        val sessions = pickHomeNowSessions(
            listOf(course("工业产品创新设计", 4)),
            listOf(lab("专题测试实验", "08:30-10:00")),
            LocalDateTime(2026, 10, 8, 9, 10),
        )
        assertEquals(listOf("工业产品创新设计", "专题测试实验"), sessions.map { it.course.courseName })
        assertTrue(sessions.all { it.ongoing })
    }

    @Test
    fun parseHmRangeAcceptsEnDash() {
        assertEquals(8 * 60 to 9 * 60 + 50, parseHmRange("08:00–09:50"))
        assertNull(parseHmRange("08:00"))
    }

    @Test
    fun staggeredSecondSlotUsesTheLaterTimeWhenEnabled() {
        // 第二节 index = 1*8+4 = 12；默认地点在思源西楼。10:20 时错峰课还没开始。
        val sessions = pickHomeNowSessions(
            listOf(course("错峰课", 12)),
            emptyList(),
            LocalDateTime(2026, 10, 8, 10, 20),
            staggeredClassTimes = true,
        )
        assertEquals("10:30–12:20", sessions.single().timeRange)
        assertEquals(false, sessions.single().ongoing)
        val plain = pickHomeNowSessions(listOf(course("错峰课", 12)), emptyList(), LocalDateTime(2026, 10, 8, 10, 20))
        assertEquals("10:10–12:00", plain.single().timeRange)
        assertTrue(plain.single().ongoing)
    }

    /**
     * 2026-12-08：进行中与「20 分钟内即将开始」不再互斥——无缝连堂（16:20 下课、16:20 上课）
     * 在 16:00 时应该同时出现两张卡，进行中在前、待开始在后。
     */
    private fun backToBackSessions(nowMinute: Int): List<HomeNowSession> = pickHomeNowSessions(
        emptyList(),
        listOf(lab("超声专题", "13:00-16:20"), lab("面向对象程序设计", "16:20-18:10")),
        LocalDateTime(2026, 12, 8, nowMinute / 60, nowMinute % 60),
    )

    @Test
    fun ongoingPlusClassStartingInTwentyMinutesShowsBothCards() {
        val sessions = backToBackSessions(16 * 60)
        assertEquals(
            listOf("超声专题", "面向对象程序设计"),
            sessions.map { it.course.courseName },
            "进行中在前、20 分钟内待开始在后",
        )
        assertEquals(listOf(true, false), sessions.map { it.ongoing })
        // 边界时刻不会重复：16:20 上课的那节此刻仍未开始，只出现一次。
        assertEquals(2, sessions.map { it.course.courseId }.distinct().size)
    }

    @Test
    fun ongoingPlusClassStartingInTwentyOneMinutesShowsOngoingOnly() {
        val sessions = backToBackSessions(15 * 60 + 59)
        assertEquals(listOf("超声专题"), sessions.map { it.course.courseName })
        assertTrue(sessions.single().ongoing)
    }

    @Test
    fun boundaryAtStartTimeDoesNotDuplicateTheEvent() {
        // 16:20 整：上一节结束、下一节开始。只应出现「进行中」的下一节，不得重复成两张。
        val sessions = backToBackSessions(16 * 60 + 20)
        assertEquals(listOf("面向对象程序设计"), sessions.map { it.course.courseName })
        assertTrue(sessions.single().ongoing)
    }

    @Test
    fun noOngoingStillShowsFarAwayUpcomingCard() {
        // 没有进行中时保持原行为：两小时后的课照常成卡（此时花瓣画静态时钟，不是消耗环）。
        val sessions = pickHomeNowSessions(
            emptyList(),
            listOf(lab("晚间实验", "18:00-20:00")),
            LocalDateTime(2026, 12, 8, 16, 0),
        )
        assertEquals("晚间实验", sessions.single().course.courseName)
        assertEquals(false, sessions.single().ongoing)
    }

    @Test
    fun leadWindowIsExclusiveOfZeroMinutes() {
        // now == start 的一侧必须只属于 ongoing；start - now == 0 不应再进 imminent。
        val sessions = pickHomeNowSessions(
            emptyList(),
            listOf(lab("前一节", "13:00-16:20"), lab("下一节", "16:20-18:10")),
            LocalDateTime(2026, 12, 8, 16, 20),
        )
        assertEquals(1, sessions.size, "边界时刻不得同时出现在两类里：$sessions")
        assertEquals("下一节", sessions.single().course.courseName)
    }
}
