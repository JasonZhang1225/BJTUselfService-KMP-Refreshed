package team.bjtuss.bjtuselfservice.shared.domain.calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import team.bjtuss.bjtuselfservice.shared.data.course.parseSelectionScheduleDocument
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.grade.CourseType

class SelectionScheduleJsonExportTest {
    private val exportedAt = Instant.parse("2026-12-22T01:05:14Z") // 2026-12-22T09:05:14+08:00

    @Test
    fun parsesDetailHtmlFiltersStatusesAndExportsCompleteJsonWithoutAcademicCalendar() {
        val html = """
            <html>
            <body>
              <h3>2026-2027学年第二学期 选课课表（海淀校区）</h3>
              <p>学分统计：必修 4.0 限选 3.0 任选 2.0</p>
              <table class="table table-bordered">
                <tr>
                  <th>序号</th>
                  <th>课程号</th>
                  <th>课序号</th>
                  <th>课程名</th>
                  <th>开课学院</th>
                  <th>任课教师</th>
                  <th>课程性质</th>
                  <th>选课状态</th>
                  <th>开课状态</th>
                  <th>容量</th>
                  <th>学时</th>
                  <th>学分</th>
                  <th>上课时间地点</th>
                </tr>
                <tr>
                  <td>1</td>
                  <td>B101001B</td>
                  <td>01</td>
                  <td>数据结构与算法</td>
                  <td>计算机科学与技术学院</td>
                  <td>张老师</td>
                  <td>必修</td>
                  <td>置入</td>
                  <td>正常</td>
                  <td>60/60</td>
                  <td>64</td>
                  <td>4.0</td>
                  <td>第1-16周 星期一 第1节 逸夫教学楼,YF301<br>第1-16周 星期三 第2节 逸夫教学楼,YF301</td>
                </tr>
                <tr>
                  <td>2</td>
                  <td>B202002B</td>
                  <td>02</td>
                  <td>人工智能导论</td>
                  <td>计算机科学与技术学院</td>
                  <td>李老师</td>
                  <td>限选</td>
                  <td>待抽签</td>
                  <td>正常</td>
                  <td>120/100</td>
                  <td>48</td>
                  <td>3.0</td>
                  <td>第9-16周 星期二 第4节 思源西楼,SX201</td>
                </tr>
                <tr>
                  <td>3</td>
                  <td>G303003B</td>
                  <td>01</td>
                  <td>音乐鉴赏</td>
                  <td>人文学院</td>
                  <td>王老师</td>
                  <td>任选</td>
                  <td>已选中</td>
                  <td>正常</td>
                  <td>80/80</td>
                  <td>32</td>
                  <td>2.0</td>
                  <td>第1-8周 星期四 第6节 思源楼,SY105</td>
                </tr>
                <tr>
                  <td>4</td>
                  <td>G303004B</td>
                  <td>03</td>
                  <td>网球</td>
                  <td>体育部</td>
                  <td>赵老师</td>
                  <td>任选</td>
                  <td>未抽中</td>
                  <td>正常</td>
                  <td>40/40</td>
                  <td>32</td>
                  <td>1.0</td>
                  <td>第1-16周 星期五 第5节 东区网球场</td>
                </tr>
                <tr>
                  <td>5</td>
                  <td>G303005B</td>
                  <td>01</td>
                  <td>摄影基础</td>
                  <td>建筑与艺术学院</td>
                  <td>孙老师</td>
                  <td>任选</td>
                  <td>没抽中</td>
                  <td>正常</td>
                  <td>50/50</td>
                  <td>16</td>
                  <td>1.0</td>
                  <td>第1-8周 星期六 第6节 机械楼101</td>
                </tr>
                <tr>
                  <td>6</td>
                  <td>G303006B</td>
                  <td>02</td>
                  <td>大学语文</td>
                  <td>语传学院</td>
                  <td>周老师</td>
                  <td>任选</td>
                  <td>已退选</td>
                  <td>正常</td>
                  <td>60/60</td>
                  <td>32</td>
                  <td>2.0</td>
                  <td>第1-16周 星期日 第3节 思源202</td>
                </tr>
              </table>
            </body>
            </html>
        """.trimIndent()

        val parsed = assertNotNull(parseSelectionScheduleDocument(html))
        assertEquals(6, parsed.courses.size)

        // 完全不传入、也不依赖任何校历即可导出 JSON
        val result = exportSelectionScheduleJson(
            parsed = parsed,
            student = "测试同学",
            exportedAt = exportedAt,
            staggeredSecondSlot = true,
        )

        assertEquals(3, result.includedCount)
        assertEquals(3, result.excludedCount)
        assertEquals(listOf("置入", "待抽签", "已选中"), result.payload.courses.map { it.status })
        assertTrue(result.payload.courses.none { it.name in setOf("网球", "摄影基础", "大学语文") })

        // 验证 JSON 字段完整性与相对时间格式（绝不出现强行推算的 YYYY-MM-DD 上课日期）
        val root = Json.parseToJsonElement(result.json).jsonObject
        val meta = root.getValue("meta").jsonObject
        assertEquals("测试同学", meta.getValue("student").jsonPrimitive.content)
        assertEquals("2026-2027学年第二学期", meta.getValue("semester").jsonPrimitive.content)
        assertEquals(SELECTION_SCHEDULE_SOURCE_URL, meta.getValue("source").jsonPrimitive.content)
        assertEquals("2026-12-22T09:05:14+08:00", meta.getValue("exportedAt").jsonPrimitive.content)
        assertEquals("海淀校区", meta.getValue("campus").jsonPrimitive.content)

        val credits = meta.getValue("semesterCredits").jsonObject
        assertEquals(4.0, credits.getValue("required").jsonPrimitive.content.toDouble())
        assertEquals(3.0, credits.getValue("restrictedElective").jsonPrimitive.content.toDouble())
        assertEquals(2.0, credits.getValue("freeElective").jsonPrimitive.content.toDouble())

        val periodTimes = root.getValue("periodTimes").jsonObject
        assertEquals("08:00-09:50", periodTimes.getValue("1").jsonPrimitive.content)
        assertEquals("10:10-12:00", periodTimes.getValue("2").jsonPrimitive.content)
        assertEquals("21:00-21:50", periodTimes.getValue("7").jsonPrimitive.content)

        val courses = root.getValue("courses").jsonArray
        assertEquals(3, courses.size)
        val first = courses[0].jsonObject
        assertEquals(1, first.getValue("seq").jsonPrimitive.content.toInt())
        assertEquals("B101001B", first.getValue("code").jsonPrimitive.content)
        assertEquals("01", first.getValue("section").jsonPrimitive.content)
        assertEquals("数据结构与算法", first.getValue("name").jsonPrimitive.content)
        assertEquals("计算机科学与技术学院", first.getValue("college").jsonPrimitive.content)
        assertEquals("张老师", first.getValue("teacher").jsonPrimitive.content)
        assertEquals("必修", first.getValue("category").jsonPrimitive.content)
        assertEquals("置入", first.getValue("status").jsonPrimitive.content)
        assertEquals("正常", first.getValue("courseStatus").jsonPrimitive.content)
        assertEquals("60/60", first.getValue("seats").jsonPrimitive.content)
        assertEquals("64", first.getValue("hours").jsonPrimitive.content)
        assertEquals(4.0, first.getValue("credits").jsonPrimitive.content.toDouble())

        val venues = first.getValue("venues").jsonArray
        assertEquals(2, venues.size)
        val v0 = venues[0].jsonObject
        assertEquals("第01-16周", v0.getValue("weeks").jsonPrimitive.content)
        assertEquals("星期一", v0.getValue("weekday").jsonPrimitive.content)
        assertEquals("1", v0.getValue("period").jsonPrimitive.content)
        assertEquals("08:00-09:50", v0.getValue("time").jsonPrimitive.content)
        assertEquals("YF301-逸夫教学楼", v0.getValue("place").jsonPrimitive.content)
        assertFalse("date" in v0)

        // 第二节逸夫教学楼开启错峰时，实际 venue.time 为 10:30-12:20
        val v1 = venues[1].jsonObject
        assertEquals("2", v1.getValue("period").jsonPrimitive.content)
        assertEquals("10:30-12:20", v1.getValue("time").jsonPrimitive.content)

        val secondVenue = courses[1].jsonObject.getValue("venues").jsonArray[0].jsonObject
        assertEquals("第09-16周", secondVenue.getValue("weeks").jsonPrimitive.content)
        assertEquals("星期二", secondVenue.getValue("weekday").jsonPrimitive.content)
        assertEquals("4", secondVenue.getValue("period").jsonPrimitive.content)
        assertEquals("14:10-16:00", secondVenue.getValue("time").jsonPrimitive.content)

        // 反序列化回强类型模型保持一致
        val decoded = selectionSchedulePrettyJson.decodeFromString(
            SelectionScheduleJsonPayload.serializer(),
            result.json,
        )
        assertEquals(result.payload, decoded)
    }

    @Test
    fun statusFilterHandlesCopyVariantsAndBlankFallback() {
        listOf("置入", "系统置入", "已选中", "选中", "待抽签", "抽签中", " [待抽签] ", "", "   ", null).forEach { status ->
            assertEquals(
                SelectionCourseStatusDecision.INCLUDE,
                classifySelectionCourseStatus(status),
                "Expected INCLUDE for status='$status'",
            )
        }
        listOf("未抽中", "没抽中", "未中签", "抽签未中", "未选中", "已退选", "退选", "已取消", "落选", "停开").forEach { status ->
            assertEquals(
                SelectionCourseStatusDecision.EXCLUDE,
                classifySelectionCourseStatus(status),
                "Expected EXCLUDE for status='$status'",
            )
        }
    }

    @Test
    fun parsesGridWithInlineStatusBadgesAndComputesCreditsWhenSummaryMissing() {
        val gridHtml = """
            <table>
              <tr><th>时间</th><th>星期一</th><th>星期二</th><th>星期三</th><th>星期四</th><th>星期五</th><th>星期六</th><th>星期日</th></tr>
              <tr>
                <td>第一节</td>
                <td>
                  <div><span>C100 (01)<br>编译原理</span>
                    <span class="label label-info">待抽签</span>
                    <div style="max-width: 180px">第1-16周 <i>陈老师</i></div>
                    <span class="text-muted">思源西楼,SX302</span>
                  </div>
                  <div><span>C200 (02)<br>羽毛球</span>
                    <span class="label label-danger">未抽中</span>
                    <div style="max-width: 180px">第1-16周 <i>刘老师</i></div>
                    <span class="text-muted">体育馆</span>
                  </div>
                </td>
                <td></td><td></td><td></td><td></td><td></td><td></td>
              </tr>
              <tr><td>第二节</td><td></td><td></td><td></td><td></td><td></td><td></td><td></td></tr>
              <tr><td>第三节</td><td></td><td></td><td></td><td></td><td></td><td></td><td></td></tr>
              <tr><td>第四节</td><td></td><td></td><td></td><td></td><td></td><td></td><td></td></tr>
              <tr><td>第五节</td><td></td><td></td><td></td><td></td><td></td><td></td><td></td></tr>
              <tr><td>第六节</td><td></td><td></td><td></td><td></td><td></td><td></td><td></td></tr>
              <tr><td>第七节</td><td></td><td></td><td></td><td></td><td></td><td></td><td></td></tr>
            </table>
        """.trimIndent()

        val parsed = assertNotNull(parseSelectionScheduleDocument(gridHtml))
        val result = exportSelectionScheduleJson(
            parsed = parsed,
            exportedAt = exportedAt,
            courseTypesByCode = mapOf("C100" to CourseType.REQUIRED),
        )

        assertEquals(1, result.includedCount)
        assertEquals(1, result.excludedCount)
        val course = result.payload.courses.single()
        assertEquals("C100", course.code)
        assertEquals("01", course.section)
        assertEquals("编译原理", course.name)
        assertEquals("待抽签", course.status)
        assertEquals("必修", course.category)
        assertEquals("陈老师", course.teacher)
        assertEquals("第01-16周", course.venues.single().weeks)
        assertEquals("星期一", course.venues.single().weekday)
        assertEquals("1", course.venues.single().period)
    }

    @Test
    fun fallsBackToLegacyCachedSelectionCoursesWithoutAcademicCalendar() {
        val cached = listOf(
            // 本学期课表（isCurrentSemester = false）不应混入选课课表 JSON
            Course(
                id = 1,
                courseId = "OLD001 (01)",
                courseName = "旧学期课",
                courseTeacher = "旧老师",
                courseLocationIndex = 1,
                courseTime = "第1-16周",
                coursePlace = "思源101",
                isCurrentSemester = false,
            ),
            // 选课课表同一门课的两个上课时间段，应合并进同一个 courses[].venues[]
            Course(
                id = 2,
                courseId = "B301001B (01)",
                courseName = "操作系统[本]",
                courseTeacher = "林老师",
                courseLocationIndex = 1, // 周一第1节
                courseTime = "第1-16周",
                coursePlace = "海淀校区,逸夫教学楼,YF201",
                isCurrentSemester = true,
            ),
            Course(
                id = 3,
                courseId = "B301001B (01)",
                courseName = "操作系统[本]",
                courseTeacher = "林老师",
                courseLocationIndex = 11, // 周三第2节 (slot=1, day=2 -> 1*8+2+1=11)
                courseTime = "第9-16周",
                coursePlace = "海淀校区,逸夫教学楼,YF201",
                isCurrentSemester = true,
            ),
        )

        val result = exportSelectionScheduleJsonFromCourses(
            courses = cached,
            student = "测试学生",
            exportedAt = exportedAt,
            semester = "2026-2027-2",
            courseTypesByCode = mapOf("B301001B" to CourseType.LIMITED),
            staggeredSecondSlot = true,
        )

        assertEquals(1, result.includedCount)
        assertEquals(0, result.excludedCount)
        assertEquals("海淀校区", result.payload.meta.campus)
        val entry = result.payload.courses.single()
        assertEquals("B301001B", entry.code)
        assertEquals("01", entry.section)
        assertEquals("操作系统", entry.name)
        assertEquals("限选", entry.category)
        assertEquals(2, entry.venues.size)
        assertEquals("星期一", entry.venues[0].weekday)
        assertEquals("08:00-09:50", entry.venues[0].time)
        assertEquals("星期三", entry.venues[1].weekday)
        assertEquals("10:30-12:20", entry.venues[1].time)
        assertEquals("第09-16周", entry.venues[1].weeks)
    }

    @Test
    fun parsesRealBjtuDualTableDomWithCombinedClassroomAndHoursCreditsColumns() {
        val html = """
            <html><body>
              <h3>2026-2027-2 学期 选课课表 必修: 22.0学分 限选: 0学分 任选: 0学分</h3>
              <table class="table table-bordered">
                <tr><th></th><th>星期一</th><th>星期二</th><th>星期三</th><th>星期四</th><th>星期五</th><th>星期六</th><th>星期日</th></tr>
                <tr><td>第1节</td><td></td><td></td><td></td><td></td><td></td><td></td><td></td></tr>
                <tr>
                  <td>第2节</td>
                  <td><div><span>M302001B [04]<br>数字系统基础<br></span><div style="max-width:120px;">第01-16周 <i>刘老师</i></div><span class="text-muted">海淀西校区, 思源楼, SY412</span><span>[ 置入 ]</span></div></td>
                  <td></td><td></td><td></td><td></td><td></td><td></td>
                </tr>
                <tr><td>第3节</td><td></td><td></td><td></td><td></td><td></td><td></td><td></td></tr>
                <tr><td>第4节</td><td></td><td></td><td></td><td></td><td></td><td></td><td></td></tr>
                <tr><td>第5节</td><td></td><td></td><td></td><td></td><td></td><td></td><td></td></tr>
                <tr><td>第6节</td><td></td><td></td><td></td><td></td><td></td><td></td><td></td></tr>
                <tr><td>第7节</td><td></td><td></td><td></td><td></td><td></td><td></td><td></td></tr>
              </table>
              <table class="table table-bordered table-hover">
                <tr>
                  <th>序号</th><th>课堂</th><th>课堂状态</th><th>课余量</th><th>学时/学分</th><th>课程属性</th><th>选课状态</th><th>上课教师</th><th>时间地点</th>
                </tr>
                <tr>
                  <td>1</td>
                  <td>M302001B 数字系统基础 04 <span class="text-muted">计算机学院</span></td>
                  <td>选课</td>
                  <td>38</td>
                  <td>64.0 / 4.0</td>
                  <td>必修</td>
                  <td>置入</td>
                  <td><div class="ellipsis" title="刘老师">刘老师</div></td>
                  <td><div class="ellipsis" title="第01-16周 星期一 第2节 海淀西校区, 思源楼, SY412&#10;第02, 04, 06, 08, 10, 12, 14, 16周 星期三 第4节 海淀西校区, 思源楼, SY412">第01-16周 星期一 第2节 海淀西校区, 思源楼, SY412</div></td>
                </tr>
                <tr>
                  <td>2</td>
                  <td>M402078B 数据安全导论 01 <span class="text-muted">计算机学院</span></td>
                  <td>选课</td>
                  <td>45</td>
                  <td>32.0 / 2.0</td>
                  <td>限选</td>
                  <td>待抽签</td>
                  <td><div class="ellipsis" title="任老师">任老师</div></td>
                  <td><div class="ellipsis" title="第01-16周 星期五 第2节 海淀西校区, 逸夫教学楼, YF510">第01-16周 星期五 第2节 海淀西校区, 逸夫教学楼, YF510</div></td>
                </tr>
                <tr>
                  <td>3</td>
                  <td>G999001B 落选测试课 02 <span class="text-muted">通识学院</span></td>
                  <td>选课</td>
                  <td>0</td>
                  <td>16.0 / 1.0</td>
                  <td>任选</td>
                  <td>未抽中</td>
                  <td><div class="ellipsis" title="张老师">张老师</div></td>
                  <td><div class="ellipsis" title="第01-08周 星期五 第6节 海淀西校区, 思源楼, SY101">第01-08周 星期五 第6节 海淀西校区, 思源楼, SY101</div></td>
                </tr>
              </table>
            </body></html>
        """.trimIndent()

        val parsed = parseSelectionScheduleDocument(html)
        assertNotNull(parsed)
        assertEquals(3, parsed.courses.size)

        val exported = exportSelectionScheduleJson(
            parsed = parsed,
            student = "测试同学",
            exportedAt = exportedAt,
            staggeredSecondSlot = false,
        )
        assertEquals(2, exported.includedCount)
        assertEquals(1, exported.excludedCount)
        assertEquals("2026-2027-2", exported.payload.meta.semester)
        assertEquals("海淀西校区", exported.payload.meta.campus)
        assertEquals(22.0, exported.payload.meta.semesterCredits.required)

        val first = exported.payload.courses[0]
        assertEquals(1, first.seq)
        assertEquals("M302001B", first.code)
        assertEquals("04", first.section)
        assertEquals("数字系统基础", first.name)
        assertEquals("计算机学院", first.college)
        assertEquals("刘老师", first.teacher)
        assertEquals("必修", first.category)
        assertEquals("置入", first.status)
        assertEquals("选课", first.courseStatus)
        assertEquals("38", first.seats)
        assertEquals("64", first.hours)
        assertEquals(4.0, first.credits)
        assertEquals(2, first.venues.size)
        assertEquals("第01-16周", first.venues[0].weeks)
        assertEquals("星期一", first.venues[0].weekday)
        assertEquals("2", first.venues[0].period)
        assertEquals("10:10-12:00", first.venues[0].time)
        assertEquals("第02,04,06,08,10,12,14,16周", first.venues[1].weeks)
        assertEquals("星期三", first.venues[1].weekday)
        assertEquals("4", first.venues[1].period)

        val second = exported.payload.courses[1]
        assertEquals("M402078B", second.code)
        assertEquals("待抽签", second.status)
        assertEquals("限选", second.category)
        assertEquals("选课", second.courseStatus)
        assertEquals("45", second.seats)
        assertEquals("32", second.hours)
        assertEquals(2.0, second.credits)
    }
}
