package team.bjtuss.bjtuselfservice.shared.data.course

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CourseScheduleHtmlParserTest {
    @Test
    fun keepsAllWeekSegmentsBeforeTeacherAndWeekday() {
        assertEquals("第1-8周,第10-16周", courseWeekText("第1-8周, 第10-16周 周三 王老师"))
        assertEquals("第1-3,5周", courseWeekText("第1-3,5周 王老师"))
        assertEquals("第1-8单周，10-16双周", courseWeekText("第 1 - 8 单 周 ， 10 - 16 双 周"))
        assertNull(courseWeekText("第1-2147483647周"))
        assertNull(courseWeekText("1 , ".repeat(70) + "无周次"))
    }

    @Test
    fun parsesCurrentAndSelectionSchedulesWithTeacherFallback() {
        val teachers = assertIs<TeacherTableParseResult.Success>(
            parseTeacherTable(teacherTable("程序设计 02", "李老师")),
        ).teachersByCourse
        val current = assertIs<CourseScheduleTableParseResult.Success>(
            parseCourseScheduleTable(
                scheduleTable(
                    slot = 0,
                    day = 0,
                    children = currentCourseChild(),
                ),
                isSelectionSchedule = false,
                teachersByCourse = teachers,
            ),
        ).courses.single()
        val selection = assertIs<CourseScheduleTableParseResult.Success>(
            parseCourseScheduleTable(
                scheduleTable(
                    slot = 1,
                    day = 1,
                    children = selectionCourseChild(),
                ),
                isSelectionSchedule = true,
                teachersByCourse = teachers,
            ),
        ).courses.single()

        assertEquals(1, current.courseLocationIndex)
        assertEquals("张老师", current.courseTeacher)
        assertEquals("第1-3,5周", current.courseTime)
        assertEquals("思源101", current.coursePlace)
        assertTrue(!current.isCurrentSemester)

        assertEquals(10, selection.courseLocationIndex)
        assertEquals("李老师", selection.courseTeacher)
        assertEquals("第2-4周", selection.courseTime)
        assertTrue(selection.isCurrentSemester)
    }

    @Test
    fun keepsMultipleCoursesInOneCellAndSkipsMalformedChildren() {
        val html = scheduleTable(
            slot = 0,
            day = 0,
            children = currentCourseChild() + "<div>无法解析的占位</div>" + currentCourseChild(
                id = "C101 (03)",
                name = "线性代数",
            ),
        )

        val courses = assertIs<CourseScheduleTableParseResult.Success>(
            parseCourseScheduleTable(html, false, emptyMap()),
        ).courses

        assertEquals(2, courses.size)
        assertEquals(listOf(1, 1), courses.map { it.courseLocationIndex })
    }

    @Test
    fun rejectsMissingOrShortGridWithoutRetainingHtml() {
        assertEquals(
            CourseScheduleParseFailure.TABLE_MISSING,
            assertIs<CourseScheduleTableParseResult.Failure>(
                parseCourseScheduleTable("<main>none</main>", false, emptyMap()),
            ).reason,
        )
        val short = "<table><tr><th>header</th></tr><tr><td>one</td></tr></table>"
        val failure = assertIs<CourseScheduleTableParseResult.Failure>(
            parseCourseScheduleTable(short, false, emptyMap()),
        )
        assertEquals(CourseScheduleParseFailure.MALFORMED_GRID, failure.reason)
        assertTrue("one" !in failure.toString())
    }

    @Test
    fun parsesOnlySafeCurrentWeekRange() {
        assertEquals(14, parseCurrentWeekFromUrl("https://aa.bjtu.edu.cn/path/?zc=14&x=1"))
        assertEquals(27, parseCurrentWeekFromUrl("https://aa.bjtu.edu.cn/path/?zc=27"))
        assertEquals(30, parseCurrentWeekFromUrl("https://aa.bjtu.edu.cn/path/?zc=30"))
        assertEquals(0, parseCurrentWeekFromUrl("https://aa.bjtu.edu.cn/path/?zc=31"))
        assertEquals(0, parseCurrentWeekFromUrl("https://aa.bjtu.edu.cn/path/"))
    }

    @Test
    fun parsesTimeListWeekCodeAsStringOrNumber() {
        assertEquals(25, parseCurrentWeekFromTimeList("""{"weekCode":"25"}"""))
        assertEquals(14, parseCurrentWeekFromTimeList("""{"weekCode":14}"""))
        assertEquals(8, parseCurrentWeekFromTimeList("""{"week_code":"8"}"""))
        assertEquals(27, parseCurrentWeekFromTimeList("""{"weekCode":"27"}"""))
        assertEquals(30, parseCurrentWeekFromTimeList("""{"weekCode":30}"""))
        assertEquals(0, parseCurrentWeekFromTimeList("""{"weekCode":"31"}"""))
        assertEquals(0, parseCurrentWeekFromTimeList("""{"weekCode":"0"}"""))
        assertEquals(0, parseCurrentWeekFromTimeList("<html>login</html>"))
        assertEquals(0, parseCurrentWeekFromTimeList("""{"STATUS":"0"}"""))
    }

    @Test
    fun detectsClosedSelectionSchedulePageWithoutMatchingArbitraryHtml() {
        val closedHtml = closedSelectionScheduleHtml()
        assertTrue(isSelectionScheduleClosedPage(closedHtml))
        val closedWithLayoutTable = closedSelectionScheduleHtml(layoutTable = true)
        assertTrue(isSelectionScheduleClosedPage(closedWithLayoutTable))
        assertEquals(
            CourseScheduleParseFailure.MALFORMED_GRID,
            assertIs<CourseScheduleTableParseResult.Failure>(
                parseCourseScheduleTable(closedWithLayoutTable, true, emptyMap()),
            ).reason,
        )
        assertFalse(isSelectionScheduleClosedPage("<main>none</main>"))
        assertFalse(isSelectionScheduleClosedPage("<html><body>500 Internal Error</body></html>"))
        // 含表格的正常选课课表页不视为已关闭
        assertFalse(isSelectionScheduleClosedPage(scheduleTable(0, 0, selectionCourseChild())))
    }

    @Test
    fun extractsNextSemesterXnxqFromStuscheduleDropdownSafely() {
        val autumnHtml = stuscheduleWithDropdown(
            activeSemester = "2026-2027-1 学期",
            links = listOf(
                "?xnxq=2026-2027-2-2" to "2026-2027-2 学期",
                "?xnxq=2026-2027-1-2" to "2026-2027-1 学期",
                "?xnxq=2025-2026-2-2" to "2025-2026-2 学期",
            ),
        )
        assertEquals("2026-2027-2-2", parseNextSemesterScheduleXnxq(autumnHtml))

        val springHtml = stuscheduleWithDropdown(
            activeSemester = "2026-2027-2 学期",
            links = listOf(
                "?xnxq=2027-2028-1-2" to "2027-2028-1 学期",
                "?xnxq=2026-2027-2-2" to "2026-2027-2 学期",
            ),
        )
        assertEquals("2027-2028-1-2", parseNextSemesterScheduleXnxq(springHtml))

        val noNextHtml = stuscheduleWithDropdown(
            activeSemester = "2026-2027-2 学期",
            links = listOf(
                "?xnxq=2026-2027-2-2" to "2026-2027-2 学期",
                "?xnxq=2026-2027-1-2" to "2026-2027-1 学期",
            ),
        )
        assertNull(parseNextSemesterScheduleXnxq(noNextHtml))

        val unsafeHrefHtml = stuscheduleWithDropdown(
            activeSemester = "2026-2027-1 学期",
            links = listOf(
                "?xnxq=2026-2027-2-2/../../evil" to "2026-2027-2 学期",
            ),
        )
        assertNull(parseNextSemesterScheduleXnxq(unsafeHrefHtml))
    }

    @Test
    fun parsesStuscheduleNextSemesterAsSelectionCoursesUsingCurrentCellLayout() {
        val nextCell = """
            <div>
              <!-- 处理主修和辅修记录，生成课表 -->
              M302001B [01]<br>
              <span style="color:#000"> 算法设计与分析 [本] </span><br>
              <div style="max-width:120px;"> 第01-16周 <i>王老师</i> </div>
              <span class="text-muted">海淀西校区, 逸夫教学楼, YF401</span>
            </div>
        """.trimIndent()
        val courses = assertIs<CourseScheduleTableParseResult.Success>(
            parseCourseScheduleTable(
                html = scheduleTable(slot = 2, day = 3, children = nextCell),
                isSelectionSchedule = true,
                teachersByCourse = emptyMap(),
                useSelectionCellLayout = false,
            ),
        ).courses

        val course = courses.single()
        assertEquals("M302001B [01]", course.courseId)
        assertEquals("算法设计与分析 [本]", course.courseName)
        assertEquals("王老师", course.courseTeacher)
        assertEquals("第01-16周", course.courseTime)
        assertEquals("海淀西校区,逸夫教学楼,YF401", course.coursePlace)
        assertEquals(2 * 8 + 3 + 1, course.courseLocationIndex)
        assertTrue(course.isCurrentSemester)
    }

    @Test
    fun findsScheduleGridTableEvenWhenDetailTableAppearsFirst() {
        val detailFirstHtml = """
            <table>
              <tr><th>序号</th><th>课堂</th><th>学分</th></tr>
              <tr><td>1</td><td>M302001B 算法设计 01</td><td>4.0</td></tr>
            </table>
            ${scheduleTable(slot = 1, day = 2, children = selectionCourseChild())}
        """.trimIndent()

        val courses = assertIs<CourseScheduleTableParseResult.Success>(
            parseCourseScheduleTable(detailFirstHtml, isSelectionSchedule = true, teachersByCourse = emptyMap()),
        ).courses

        assertEquals(1, courses.size)
        assertEquals("程序设计", courses.single().courseName)
    }

    @Test
    fun skipsWideSelectionDetailTableWithSevenRowsBeforeScheduleGrid() {
        val detailRows = (1..7).joinToString("") { index ->
            "<tr>" + (1..13).joinToString("") { column -> "<td>明细$index-$column</td>" } + "</tr>"
        }
        val detailFirstHtml = """
            <table>
              <tr><th>序号</th><th>课程号</th><th>课序号</th><th>课程名</th><th>开课学院</th><th>任课教师</th><th>课程性质</th><th>选课状态</th><th>开课状态</th><th>容量</th><th>学时</th><th>学分</th><th>上课时间地点</th></tr>
              $detailRows
            </table>
            ${scheduleTable(slot = 1, day = 2, children = selectionCourseChild())}
        """.trimIndent()

        val courses = assertIs<CourseScheduleTableParseResult.Success>(
            parseCourseScheduleTable(detailFirstHtml, isSelectionSchedule = true, teachersByCourse = emptyMap()),
        ).courses

        assertEquals(1, courses.size)
        assertEquals("程序设计", courses.single().courseName)
        assertEquals(1 * 8 + 2 + 1, courses.single().courseLocationIndex)
    }
}

internal fun closedSelectionScheduleHtml(
    semester: String = "2026-2027-2",
    layoutTable: Boolean = false,
) = """
    <html><body>
      ${if (layoutTable) "<table class=\"layout-table\"><tr><td>页头导航</td></tr></table>" else ""}
      <div class="widget-box custom no-padding-bottom">
        <div class="widget-header only">
          <span class="widget-title">
            <span class="inline dropdown-hover"> $semester 学期 选课课表 </span>
          </span>
        </div>
        <div class="widget-body">
          <div class="widget-main">
            <i class="fa fa-hand-o-right"></i> 选课课表已关闭：<span class="red">请耐心等待~</span>
          </div>
        </div>
      </div>
    </body></html>
""".trimIndent()

internal fun stuscheduleWithDropdown(
    activeSemester: String,
    links: List<Pair<String, String>>,
    tableHtml: String = scheduleTable(0, 0, currentCourseChild()),
) = """
    <html><body>
      <div class="widget-header">
        <span class="widget-title">
          <span>课表信息</span>
          <div class="inline dropdown-hover">
            <button class="btn btn-white btn-xs"> $activeSemester </button>
            <ul class="dropdown-menu">
              ${links.joinToString("") { (href, label) -> "<li><a href=\"$href\">$label</a></li>" }}
            </ul>
          </div>
        </span>
      </div>
      $tableHtml
    </body></html>
""".trimIndent()

internal fun teacherTable(name: String = "程序设计 02", teacher: String = "李老师") = """
    <table>
      <tr><th>标题</th></tr><tr><th>课程</th><th>教师</th></tr>
      <tr><td>$name</td><td>$teacher</td></tr>
    </table>
""".trimIndent()

internal fun scheduleTable(slot: Int, day: Int, children: String): String {
    val rows = (0 until 7).joinToString("") { row ->
        val cells = (0 until 7).joinToString("") { column ->
            "<td>${if (row == slot && column == day) children else ""}</td>"
        }
        "<tr><td>第${row + 1}节</td>$cells</tr>"
    }
    return "<table><tr><th>时间</th>${(1..7).joinToString("") { "<th>$it</th>" }}</tr>$rows</table>"
}

internal fun currentCourseChild(
    id: String = "C100 (01)",
    name: String = "离散数学",
) = """
    <div>$id<br><span>$name</span>
      <div style="max-width: 180px">第1-3,5周 <i>张老师</i></div>
      <span class="text-muted">思源 101</span>
    </div>
""".trimIndent()

internal fun selectionCourseChild() = """
    <div><span>C200 (02)<br>程序设计</span>
      <div style="max-width: 180px">第2-4周</div>
      <span class="text-muted">逸夫 201</span>
    </div>
""".trimIndent()
