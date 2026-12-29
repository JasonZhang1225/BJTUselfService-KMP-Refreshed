package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.home.AgendaWeekMarks
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeNowSession
import team.bjtuss.bjtuselfservice.shared.domain.home.agendaWeekMarks
import team.bjtuss.bjtuselfservice.shared.domain.home.countdownLabel
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabEventKind
import team.bjtuss.bjtuselfservice.shared.feature.theme.SemanticRole

/**
 * Wave B 首页：首屏倒计时文案、无课时 48 小时锚点降级、周历计数，
 * 以及事件类型色与独立完成状态是否正确。
 */
class HomeWaveBTest {
    private val fixture = HomeReminderFixture()

    private fun session(startMinutes: Int, endMinutes: Int, ongoing: Boolean) = HomeNowSession(
        course = Course(
            courseId = "C1", courseName = "示例课程", courseTeacher = "",
            courseLocationIndex = 0, courseTime = "第1-16周", coursePlace = "", isCurrentSemester = false,
        ),
        timeRange = "08:00–09:50",
        startMinutes = startMinutes,
        endMinutes = endMinutes,
        ongoing = ongoing,
        isLab = false,
    )

    @Test fun countdownReadsAsTimeToStartOrTimeLeft() {
        assertEquals("距开始 18 分钟", session(10 * 60 + 18, 11 * 60 + 50, ongoing = false).countdownLabel(10 * 60))
        assertEquals("还剩 25 分钟", session(8 * 60, 9 * 60 + 25, ongoing = true).countdownLabel(9 * 60))
        assertEquals("还剩 2 小时", session(480, 600, ongoing = true).countdownLabel(480))
        assertEquals("距开始 1 小时 20 分", session(560, 700, ongoing = false).countdownLabel(480))
        // 时钟已过点时不能出现负数。
        assertEquals("还剩 0 分钟", session(480, 600, ongoing = true).countdownLabel(700))
    }

    @Test fun anchorFallsBackToDeadlinesWhenThereIsNoClass() {
        assertEquals(HomeAnchor.SESSION, homeAnchor(hasSession = true, deadlineCount = 0))
        assertEquals(HomeAnchor.SESSION, homeAnchor(hasSession = true, deadlineCount = 3))
        assertEquals(HomeAnchor.DEADLINES, homeAnchor(hasSession = false, deadlineCount = 2))
        assertEquals(HomeAnchor.EMPTY, homeAnchor(hasSession = false, deadlineCount = 0))
    }

    @Test fun agendaKeepsTypeColorsSeparateFromCompletion() {
        listOf(
            AgendaEventKind.HOMEWORK_START,
            AgendaEventKind.CITEL_START,
            AgendaEventKind.PHYSICS_START,
        ).forEach { kind ->
            assertEquals(AgendaEventStatus.ORDINARY, kind.status(completed = true), kind.name)
            assertEquals(AgendaEventStatus.ORDINARY, kind.status(completed = false), kind.name)
            assertEquals(SemanticRole.STARTING, kind.semanticRole, kind.name)
        }
        val discount = AgendaEventKind.CITEL_DISCOUNT
        assertEquals(SemanticRole.STARTING, discount.semanticRole)
        assertEquals(AgendaEventStatus.COMPLETED, discount.status(completed = true))
        assertEquals(AgendaEventStatus.PENDING, discount.status(completed = false))
        listOf(
            AgendaEventKind.HOMEWORK_DEADLINE,
            AgendaEventKind.MANUAL_DEADLINE,
            AgendaEventKind.CITEL_DEADLINE,
            AgendaEventKind.PHYSICS_DEADLINE,
        ).forEach { kind ->
            assertEquals(AgendaEventStatus.COMPLETED, kind.status(completed = true), kind.name)
            assertEquals(AgendaEventStatus.PENDING, kind.status(completed = false), kind.name)
            assertEquals(SemanticRole.DEADLINE, kind.semanticRole, kind.name)
        }
    }

    @Test fun citelAndPhysicsEventsKeepTheirOwnKind() {
        val physical = fixture.physicalDeadline
        assertEquals(AgendaEventKind.PHYSICS_DEADLINE, physical.agendaEventKind())
        assertEquals(AgendaEventKind.PHYSICS_START, physical.copy(kind = PhyVlabEventKind.START).agendaEventKind())
        assertEquals(AgendaEventKind.CITEL_DEADLINE, physical.copy(id = "citel-1").agendaEventKind())
        assertEquals(
            AgendaEventKind.CITEL_START,
            physical.copy(id = "citel-1", kind = PhyVlabEventKind.START).agendaEventKind(),
        )
        assertEquals(
            AgendaEventKind.CITEL_DISCOUNT,
            physical.copy(id = "citel-1", kind = PhyVlabEventKind.DISCOUNT).agendaEventKind(),
        )
    }

    @Test fun weekMarksSeparatePendingFromCompletedByExplicitState() {
        val day = fixture.agenda().days.first { it.eventCount > 0 }
        val marks = agendaWeekMarks(day)
        assertTrue(marks.pendingHomework + marks.submittedHomework > 0, "fixture 必须带截止项")
        val allDone = agendaWeekMarks(
            day,
            homeworkCompleted = { true },
            eventCompleted = { true },
            manualCompleted = { true },
        )
        assertEquals(0, allDone.pendingHomework)
        assertEquals(marks.pendingHomework + marks.submittedHomework, allDone.submittedHomework)
    }

    @Test fun dayDescriptionAnnouncesTodaySelectionAndCounts() {
        val marks = AgendaWeekMarks(
            courses = 2, labs = 1, exams = 1, startingHomework = 1, pendingHomework = 3, submittedHomework = 2,
        )
        val text = agendaDayDescription(LocalDate(2026, 10, 30), isToday = true, selected = true, marks = marks)
        listOf("今天", "已选", "待完成 3 项", "已完成 2 项", "课程 2 节", "实验 1 项", "考试 1 项", "作业开始 1 项")
            .forEach { assertTrue(it in text, it) }
        val plain = agendaDayDescription(LocalDate(2026, 10, 30), isToday = false, selected = false, marks = marks)
        assertFalse("今天" in plain)
        assertFalse("已选" in plain)
        assertTrue("待完成 3 项" in plain)
    }
}
