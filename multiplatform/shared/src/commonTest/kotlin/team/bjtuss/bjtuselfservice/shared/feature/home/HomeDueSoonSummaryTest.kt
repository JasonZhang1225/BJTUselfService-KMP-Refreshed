package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework
import team.bjtuss.bjtuselfservice.shared.domain.homework.MANUAL_OTHER_COURSE_ID
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabEvent
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AggregatedAssignment
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentSource
import team.bjtuss.bjtuselfservice.shared.feature.citel.CitelTask

class HomeDueSoonSummaryTest {
    @Test
    fun everySourceSharesOneDeadlineFormatAndKeepsMidnightAs2400() {
        val homework = homework(
            courseName = "面向对象程序设计（C++）",
            title = "08-3 综合实验",
            endTime = "2026-12-13 00:00",
        )
        val manual = manual(courseName = "离散数学I", title = "本周作业", dueEpoch = epoch(2026, 12, 14, 0, 0))
        val physics = PhyVlabEvent(
            id = "activity-10-20-due",
            title = "大学物理 · Chap-17",
            dateText = "",
            dayTimestamp = epoch(2026, 12, 12, 20, 0),
        )
        val citelTask = CitelTask(
            id = 3,
            courseId = 10,
            courseName = "数据结构",
            title = "Lab 3",
            url = "https://citel.bjtu.edu.cn/mlsv3/lab/3",
            programming = false,
            dueTime = epoch(2026, 12, 13, 0, 0),
        )
        val citel = PhyVlabEvent(
            id = "citel-due-3",
            title = "CITEL · Lab 3 · 截止",
            dateText = "",
            dayTimestamp = requireNotNull(citelTask.dueTime),
        )
        val citelAssignment = AggregatedAssignment(
            source = AssignmentSource.CITEL,
            key = "citel:10:3",
            courseId = 10,
            courseName = "数据结构",
            dueTime = citelTask.dueTime,
            submitted = false,
            citel = citelTask,
        )

        val items = dueSoonSummaryItems(
            homework = listOf(homework),
            events = listOf(physics, citel),
            currentYear = 2026,
            manual = listOf(manual),
            assignments = listOf(citelAssignment),
        )

        assertEquals(
            listOf("Chap-17", "Lab 3", "08-3 综合实验", "本周作业"),
            items.map { it.title },
        )
        val byTitle = items.associateBy { it.title }
        assertEquals("12月12日 20:00 · 周六", byTitle.getValue("Chap-17").dueText)
        assertEquals("12月12日 24:00 · 周六", byTitle.getValue("08-3 综合实验").dueText)
        assertEquals("12月12日 24:00 · 周六", byTitle.getValue("Lab 3").dueText)
        assertEquals("12月13日 24:00 · 周日", byTitle.getValue("本周作业").dueText)

        assertEquals("大学物理", byTitle.getValue("Chap-17").courseName)
        assertEquals(AssignmentSource.PHYVLAB, byTitle.getValue("Chap-17").source)
        assertEquals("面向对象程序设计（C++）", byTitle.getValue("08-3 综合实验").courseName)
        assertEquals(AssignmentSource.COURSE_PLATFORM, byTitle.getValue("08-3 综合实验").source)
        assertEquals("数据结构", byTitle.getValue("Lab 3").courseName)
        assertEquals(AssignmentSource.CITEL, byTitle.getValue("Lab 3").source)
        assertEquals("离散数学I", byTitle.getValue("本周作业").courseName)
        assertEquals(AssignmentSource.MANUAL, byTitle.getValue("本周作业").source)
    }

    @Test
    fun crossYearDeadlineAddsYearAndMissingManualCourseFallsBackToOther() {
        val homework = homework(
            courseName = "编译原理",
            title = "Project 2",
            endTime = "2027-01-02 10:00",
        )
        val manual = manual(courseName = "  ", title = "自建作业", dueEpoch = epoch(2027, 1, 3, 9, 30))

        val items = dueSoonSummaryItems(
            homework = listOf(homework),
            events = emptyList(),
            currentYear = 2026,
            manual = listOf(manual),
        )

        assertEquals("2027年01月02日 10:00 · 周六", items[0].dueText)
        assertEquals("其他", items[1].courseName)
        assertEquals("2027年01月03日 09:30 · 周日", items[1].dueText)
    }

    @Test
    fun sameDeadlineSortsAcrossPlatformsByCourseNameThenTitleLexicographically() {
        val midnight = epoch(2026, 12, 28, 0, 0)
        val homeworks = listOf("10-2 异常", "10-1 异常", "09-3 模板", "09-2 模板", "09-1 模板").mapIndexed { i, t ->
            homework(courseName = "面向对象程序设计（C++）", title = t, endTime = "2026-12-28 00:00").copy(id = i + 1, upId = i + 1)
        }
        val manualEarlierCourse = manual(courseName = "大学物理", title = "书面作业", dueEpoch = midnight)
        val physicsEarlierCourse = PhyVlabEvent(
            id = "activity-1-2-due",
            title = "大学物理 · Chap31",
            dateText = "",
            dayTimestamp = midnight,
        )
        val earlierDeadline = PhyVlabEvent(
            id = "citel-due-9",
            title = "CITEL · 第10章-排序 · 截止",
            dateText = "",
            dayTimestamp = epoch(2026, 12, 27, 23, 59),
        )
        val items = dueSoonSummaryItems(
            homework = homeworks,
            events = listOf(physicsEarlierCourse, earlierDeadline),
            currentYear = 2026,
            manual = listOf(manualEarlierCourse),
        )
        assertEquals(
            listOf("第10章-排序", "Chap31", "书面作业", "09-1 模板", "09-2 模板", "09-3 模板", "10-1 异常", "10-2 异常"),
            items.map { it.title },
        )
    }

    private fun epoch(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime(year, month, day, hour, minute).toInstant(SchoolTimeZone).epochSeconds

    private fun homework(courseName: String, title: String, endTime: String): Homework = Homework(
        upId = 1,
        idSnId = null,
        score = "",
        userId = 1,
        courseId = 1,
        courseName = courseName,
        title = title,
        content = "",
        createDate = "2026-12-01 00:00",
        endTime = endTime,
        openDate = "2026-12-01 00:00",
        status = 0,
        submitCount = 0,
        allCount = 0,
        subStatus = "未提交",
        scoreId = 0,
        homeworkType = 0,
    )

    private fun manual(courseName: String, title: String, dueEpoch: Long): ManualAssignment = ManualAssignment(
        id = "manual_fixture_0001",
        courseId = if (courseName.isBlank()) MANUAL_OTHER_COURSE_ID else 1,
        courseName = courseName,
        title = title,
        project = "",
        dueEpoch = dueEpoch,
        createdAt = dueEpoch - 3600,
        updatedAt = dueEpoch - 3600,
        revision = "fixture_rev_00001",
        deleted = false,
        completed = false,
    )
}
