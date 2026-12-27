package team.bjtuss.bjtuselfservice.shared.domain.course

import kotlin.test.Test
import kotlin.test.assertEquals

class CourseDisplayTest {
    @Test fun removesOnlyAnExactTrailingUndergraduateMarker() {
        listOf("[本]", "（本）", "(本)", "【本】").forEach {
            assertEquals("大学物理（A）II", displayScheduleCourseName("大学物理（A）II $it"))
        }
        listOf("本科导论", "课程[本]（实验）", "课程[本科]", "课程[本]附录", "课程[本] ", "课程[选]", "课程[ 本 ]").forEach {
            assertEquals(it, displayScheduleCourseName(it))
        }
    }
    @Test fun teacherMovesIntoTheTitleWithoutChangingStoredData() {
        val course = Course(courseId = "C1", courseName = "大学物理（A）II [本]", courseTeacher = " 测试教师 ",
            courseLocationIndex = 1, courseTime = "第4周", coursePlace = "教室", isCurrentSemester = false)
        assertEquals("大学物理（A）II - 测试教师", course.displayTitleWithTeacher())
        assertEquals("大学物理（A）II [本]", course.courseName)
        assertEquals("大学物理（A）II", course.copy(courseTeacher = "").displayTitleWithTeacher())
    }

    @Test fun shortCoursePlaceStripsCampusPrefixAndPlaceholders() {
        assertEquals("SX305", displayShortCoursePlace("SX305-思源西楼-海淀西校区"))
        assertEquals("YF403", displayShortCoursePlace("YF403-..."))
        assertEquals("SX305-2", displayShortCoursePlace("SX305-2"))
        assertEquals("SY101", displayShortCoursePlace("海淀主校区,思源楼,SY101"))
        assertEquals("SX305", displayShortCoursePlace("海淀西校区,思源西楼,SX305"))
        assertEquals("9201", displayShortCoursePlace("海淀主校区,第九教学楼,9201"))
        assertEquals("综合体育馆", displayShortCoursePlace("海淀主校区,综合体育馆,-"))
        assertEquals("逸夫教学楼201", displayShortCoursePlace("海淀主校区,逸夫教学楼,201"))
        assertEquals("实验楼302", displayShortCoursePlace("实验楼302"))
        assertEquals("", displayShortCoursePlace(" - "))
    }
}
