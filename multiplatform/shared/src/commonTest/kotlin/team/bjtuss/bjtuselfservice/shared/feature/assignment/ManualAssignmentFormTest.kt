package team.bjtuss.bjtuselfservice.shared.feature.assignment

import kotlin.test.*
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.TimeZone
import kotlin.time.Instant
import team.bjtuss.bjtuselfservice.shared.domain.homework.formatManualAssignmentDeadline
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.homework.MANUAL_OTHER_COURSE_ID
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone

internal fun manualCourse(code: String, name: String, selection: Boolean = false, kind: String? = null) = Course(
    courseId = code, courseName = name, courseTeacher = "老师", courseLocationIndex = 0,
    courseTime = "1-16周", coursePlace = "教室", isCurrentSemester = selection, scheduleEventKind = kind,
)

internal fun manualItem(
    title: String = "阅读笔记", course: Pair<Int, String> = 101 to "大学语文", due: Long = 1_800_000_000,
    id: String = "fixture_manual_0001", revision: String = "fixture_rev_00001", project: String = "",
) = ManualAssignment(id, course.first, course.second, title, project, due, 1_700_000_000, 1_700_000_000, revision, false)

class ManualCourseOptionsTest {
    private val courses = listOf(
        manualCourse("CS101 02", "数据结构[本]"),
        manualCourse(" CS101 01 ", "数据结构[本]"),
        manualCourse("MA201", "高等数学"),
        // 选课课表的历史标记为 true；它不是本学期课程。
        manualCourse("CS999", "下学期课程", selection = true),
        // 补充事件（考试等）不是课程。
        manualCourse("EX01", "考试事件", kind = "exam"),
        manualCourse("", "无编号"),
    )

    @Test fun offersOnlyCurrentSemesterCoursesOnceAndSortedByName() {
        val options = manualCourseOptions(courses)
        assertEquals(listOf("数据结构", "数据结构", "高等数学"), options.map { it.name }, "去掉「[本]」后缀")
        assertEquals(3, options.size, "不同课头是不同课程；同编号的重复行已去重")
        assertEquals(3, options.map { it.id }.distinct().size)
        assertTrue(options.all { it.id > 0 })
    }

    @Test fun optionsWithNoCoursesStillAllowOther() {
        assertTrue(manualCourseOptions(emptyList()).isEmpty())
        val form = ManualAssignmentForm().selectCourse(null)
        assertEquals(MANUAL_OTHER_COURSE_ID, form.courseId)
        assertTrue(form.otherCourse)
    }
}

class ManualAssignmentFormTest {
    private val due = LocalDateTime(2026, 12, 20, 23, 59).toInstant(SchoolTimeZone).epochSeconds
    private val valid = ManualAssignmentForm(title = "  阅读笔记  ", date = "2026-12-20", time = "23:59", project = "第三章")

    @Test fun buildsInSchoolTimeZoneAndTrimsTitleAndContent() {
        val item = valid.build(null, now = 1_700_000_000)!!
        assertEquals(due, item.dueEpoch)
        assertEquals("阅读笔记", item.title)
        assertEquals("第三章", item.project)
        assertEquals(MANUAL_OTHER_COURSE_ID, item.courseId)
        assertEquals("", item.courseName)
        assertEquals(1_700_000_000L, item.createdAt)
        assertEquals(1_700_000_000L, item.updatedAt)
        assertEquals(36, item.id.length)
        assertEquals(36, item.revision.length)
    }

    @Test fun blankTitleIsTheOnlyRequiredText() {
        assertNotNull(valid.build(null, 1))
        assertNull(valid.copy(title = "   ").build(null, 1))
        assertEquals("请输入作业标题", valid.copy(title = "").titleError)
        assertNotNull(valid.copy(project = "").build(null, 1), "内容可为空")
        assertNotNull(valid.copy(project = "a".repeat(500)).build(null, 1))
        assertNull(valid.copy(project = "a".repeat(501)).build(null, 1))
        assertNotNull(valid.copy(title = "题".repeat(240)).build(null, 1))
        assertNull(valid.copy(title = "题".repeat(241)).build(null, 1))
    }

    @Test fun deadlineIsRequiredAndValidated() {
        assertNull(valid.copy(date = "").build(null, 1))
        assertNull(valid.copy(time = "").build(null, 1))
        assertNull(valid.copy(date = "2026-13-01").build(null, 1))
        assertNull(valid.copy(date = "2026-02-30").build(null, 1))
        assertNull(valid.copy(time = "24:01").build(null, 1))
        assertNull(valid.copy(time = "9:30").build(null, 1))
        assertNotNull(valid.copy(time = "00:00").build(null, 1))
        assertNotNull(ManualAssignmentForm().withDeadline(due).copy(title = "x").build(null, 1).also {
            assertEquals("2026-12-20", ManualAssignmentForm.from(it!!).date)
            assertEquals("23:59", ManualAssignmentForm.from(it).time)
        })
    }

    @Test fun choosingACourseFillsItsNameAndOtherKeepsTypedName() {
        val option = manualCourseOptions(listOf(manualCourse("CS101", "数据结构"))).single()
        val picked = valid.selectCourse(option)
        assertEquals(option.id, picked.courseId)
        assertEquals("数据结构", picked.courseName)
        assertEquals("数据结构", picked.build(null, 1)!!.courseName)
        assertFalse(picked.courseError != null)

        val other = picked.selectCourse(null)
        assertTrue(other.otherCourse, "切到「其他」后清空课程名")
        assertEquals("", other.courseName)
        assertEquals("", other.build(null, 1)!!.courseName)
        assertNull(other.copy(courseName = "自习").courseError)
        assertEquals(MANUAL_OTHER_COURSE_ID, other.copy(courseName = "自习").build(null, 1)!!.courseId)
        // 「其他」的课程名只是选填文本：非空时允许，为空也允许；显式切到具体课程后才必填。
        assertNotNull(other.copy(courseName = "自习").build(null, 1))
    }

    @Test fun editingKeepsIdentityCreatedAtAndUneditedDeadline() {
        val existing = manualItem(due = due + 7)
        val form = ManualAssignmentForm.from(existing).copy(title = "新标题")
        val edited = form.build(existing, now = existing.updatedAt + 60)!!
        assertEquals(existing.id, edited.id)
        assertEquals(existing.createdAt, edited.createdAt)
        assertEquals(existing.updatedAt + 60, edited.updatedAt)
        assertEquals("新标题", edited.title)
        assertEquals(due + 7, edited.dueEpoch, "未改分钟时保留原始秒")
        assertNotEquals(existing.revision, edited.revision)
        assertEquals(101, edited.courseId)
        assertEquals("大学语文", edited.courseName)
    }

    @Test fun endOfDayStoresNextMidnightAcrossYearAndDeviceTimeZone() {
        val form = valid.copy(date = "2026-12-31", time = "24:00")
        val item = form.build(null, 1)!!
        val absolute = Instant.parse("2026-12-31T16:00:00Z")
        assertEquals(absolute.epochSeconds, item.dueEpoch)
        val pickedNextDayAtMidnight = form.copy(date = "2027-01-01", time = "00:00").build(null, 1)!!
        assertEquals(item.dueEpoch, pickedNextDayAtMidnight.dueEpoch)
        assertEquals("2026年12月31日 24:00 · 周四", formatManualAssignmentDeadline(pickedNextDayAtMidnight.dueEpoch))
        assertEquals(LocalDateTime(2027, 1, 1, 0, 0), absolute.toLocalDateTime(SchoolTimeZone))
        assertEquals(LocalDateTime(2026, 12, 31, 8, 0), absolute.toLocalDateTime(TimeZone.of("America/Los_Angeles")))
        assertEquals("2026年12月31日 24:00 · 周四", formatManualAssignmentDeadline(item.dueEpoch))
        assertEquals("2026-12-31", ManualAssignmentForm.from(item).date)
        assertEquals("24:00", ManualAssignmentForm.from(item).time)
        assertEquals(item.dueEpoch, ManualAssignmentForm.from(item).copy(title = "跨年").build(item, 2)!!.dueEpoch)
        assertTrue(item.dueEpoch > form.copy(time = "23:59").dueEpoch!!)
    }

    @Test fun changingDeadlineMinuteDropsOldSeconds() {
        val existing = manualItem(due = due + 7)
        val form = ManualAssignmentForm.from(existing).copy(time = "22:00")
        assertEquals(form.dueEpoch, form.build(existing, existing.updatedAt)!!.dueEpoch)
    }

    @Test fun modelAcceptsOtherCourseWithEmptyNameButStillRequiresRealCoursesToBeNamed() {
        assertFailsWith<IllegalArgumentException> { manualItem(course = 0 to "无编号课程") }
        assertFailsWith<IllegalArgumentException> { manualItem(course = 101 to "") }
        assertEquals(MANUAL_OTHER_COURSE_ID, manualItem(course = -1 to "").courseId)
        assertNotNull(manualItem(course = -1 to "自习"))
    }
}
