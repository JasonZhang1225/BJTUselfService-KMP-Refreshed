package team.bjtuss.bjtuselfservice.shared.feature.course

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDate
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.calendar.UnavailableSystemCalendarGateway
import team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleRepository
import team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleSnapshot
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.OccupancyWeekDate
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.exam.ExamSchedule
import team.bjtuss.bjtuselfservice.shared.domain.grade.CourseType
import team.bjtuss.bjtuselfservice.shared.feature.physicslab.PhysicsLab
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.files.UnavailableFileGateway

/** 脱敏合成数据渲染合并后的考试与实验课表，供人工核对浅/深色手机与宽屏排版。 */
class MergedScheduleEventRenderTest {
    private val weeks = listOf(
        OccupancyWeekDate(11, "11/23", "11/29", LocalDate(2026, 11, 23)),
        OccupancyWeekDate(18, "1/11", "1/17", LocalDate(2027, 1, 11)),
    )

    private fun course(id: Int, code: String, name: String, teacher: String, slot: Int, day: Int, place: String) = Course(
        id = id,
        courseId = code,
        courseName = name,
        courseTeacher = teacher,
        courseLocationIndex = slot * 8 + day + 1,
        courseTime = "第11周",
        coursePlace = place,
        isCurrentSemester = false,
    )

    @Test fun renderMergedExamsLabsAndOverlaps() {
        val exams = listOf(
            ExamSchedule(examType = "期末", courseName = "大学物理（A）II", examTimeAndPlace = "2027-01-11 09:00-11:00 逸夫教学楼 YF108", examStatus = "", detail = ""),
            ExamSchedule(examType = "期末", courseName = "计算机系统导论", examTimeAndPlace = "2027-01-11 14:00-16:30 逸夫教学楼 YF205", examStatus = "", detail = ""),
            ExamSchedule(examType = "期末", courseName = "数据结构", examTimeAndPlace = "2027-01-14 14:00-16:30 思源西楼 SX403", examStatus = "", detail = ""),
            ExamSchedule(examType = "期末", courseName = "离散数学I", examTimeAndPlace = "2027-01-15 14:00-16:30 思源西楼 SX204", examStatus = "", detail = ""),
        )
        val labs = listOf(
            PhysicsLab(LocalDate(2026, 11, 26), 4, "声源定位的GPS模拟", "7312A", "示例教师丙", 2), // 13:00-16:20
            PhysicsLab(LocalDate(2026, 11, 24), 6, "光电效应演示", "7305", "示例教师丁", 1), // 10:10-12:40
            PhysicsLab(LocalDate(2026, 11, 25), 3, "光纤传输特性", "7308", "示例教师戊", 1), // 19:10-21:40 (slots 5..6)
        )
        val ordinary = listOf(
            course(1, "C0101001", "大学物理（A）II", "教师甲", 0, 0, "海淀主校区,思源西楼,SX305"),
            course(2, "C0101002", "男子排球", "教师乙", 0, 1, "海淀主校区,综合体育馆,-"),
            course(3, "C0101003", "离散数学I", "教师己", 1, 0, "海淀主校区,逸夫教学楼,YF403"),
            course(4, "C0101004", "大学物理（A）II", "教师甲", 1, 2, "海淀主校区,逸夫教学楼,YF305"),
            course(5, "C0101005", "马克思主义基本原理", "教师庚", 3, 2, "海淀主校区,思源楼,SY407"),
            course(6, "C0101006", "数据结构", "教师辛", 4, 0, "海淀主校区,思源西楼,SX105"),
            course(7, "C0101007", "面向对象程序设计（C++）", "教师壬", 4, 1, "海淀主校区,逸夫教学楼,YF207"),
        )
        val overlapOrdinary = ordinary + course(8, "C0101008", "计算机系统导论", "教师癸", 3, 3, "海淀主校区,逸夫教学楼,YF108")
        val courseTypes = mapOf(
            "C0101001" to CourseType.REQUIRED,
            "C0101002" to CourseType.PHYSICAL_EDUCATION,
            "C0101003" to CourseType.REQUIRED,
            "C0101004" to CourseType.REQUIRED,
            "C0101005" to CourseType.REQUIRED,
            "C0101006" to CourseType.REQUIRED,
            "C0101007" to CourseType.LIMITED,
            "C0101008" to CourseType.ELECTIVE,
        )
        val events = scheduleEventCourses(exams, labs, weeks)
        val fullWeek = ordinary + listOf(
            course(9, "C0101009", "计算机网络原理", "教师甲", 3, 4, "YF313"),
            course(10, "C0101010", "软件综合实训", "教师乙", 0, 6, "YF508"),
            course(11, "C0101011", "计算机组成原理", "教师戊", 5, 3, "YF615"),
            course(12, "C0101011", "计算机组成原理", "教师戊", 6, 3, "YF615"),
            course(13, "C0101012", "数据结构综合实训", "教师丁", 0, 4, "YF209"),
            course(14, "C0101012", "数据结构综合实训", "教师丁", 1, 4, "YF209"),
        )
        val scenarios = listOf(
            Scenario("overview-phone-light", 0, fullWeek, dark = false, wide = false, fullWeek = true),
            Scenario("week-phone-dark", 11, fullWeek, dark = true, wide = false, fullWeek = true),
            Scenario("exams-phone-light", 18, emptyList(), dark = false, wide = false),
            Scenario("exams-phone-dark", 18, emptyList(), dark = true, wide = false),
            Scenario("labs-phone-light", 11, ordinary, dark = false, wide = false),
            Scenario("labs-phone-dark", 11, ordinary, dark = true, wide = false),
            Scenario("exams-wide-light", 18, emptyList(), dark = false, wide = true),
            Scenario("labs-wide-dark", 11, ordinary, dark = true, wide = true, selectedCourseId = events.first { it.scheduleEventKind == "physicslab" }.id),
            Scenario("overlap-phone-light", 11, overlapOrdinary, dark = false, wide = false),
            Scenario("overlap-wide-dark", 11, overlapOrdinary, dark = true, wide = true),
        )
        SwingUtilities.invokeAndWait {
            for (s in scenarios) {
                val scene = ImageComposeScene(
                    width = if (s.wide) 1280 else 786,
                    height = if (s.wide) 800 else 1704,
                    density = Density(if (s.wide) 1f else 2f),
                    coroutineContext = Dispatchers.Unconfined,
                ) {
                    PlatformAppTheme(useDarkTheme = s.dark, dynamicColorEnabled = false) {
                        CompositionLocalProvider(LocalStaggeredClassTimes provides true) {
                            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                                val model = remember {
                                    CourseScheduleScreenModel(object : CourseScheduleRepository {
                                        override fun load() = CourseScheduleSnapshot(s.courses, s.week)
                                        override suspend fun refresh() = CourseScheduleRefreshResult.Success(load())
                                    })
                                }
                                CourseScheduleWorkspace(
                                    state = CourseScheduleUiState(
                                        courses = s.courses,
                                        supplementalCourses = if (s.week == 0) emptyList() else events,
                                        academicWeeks = weeks,
                                        physicsLabs = labs,
                                        selectedWeek = s.week,
                                        currentWeek = 11,
                                        weekResolved = true,
                                        isLoading = false,
                                        selectedCourseId = s.selectedCourseId,
                                    ),
                                    courseTypesByCode = courseTypes,
                                    expanded = s.wide,
                                    model = model,
                                    fileGateway = UnavailableFileGateway,
                                    systemCalendarGateway = UnavailableSystemCalendarGateway,
                                    showCalendarExportSheet = false,
                                    onDismissCalendarExport = {},
                                    onRefresh = {},
                                    modifier = Modifier.fillMaxSize(),
                                    colorByCourse = s.fullWeek,
                                    showSaturday = s.fullWeek,
                                    showSunday = s.fullWeek,
                                )
                            }
                        }
                    }
                }
                try {
                    repeat(8) { scene.render(1_000_000_000L + it * 16_000_000L).close() }
                    val image = scene.render(1_200_000_000L)
                    try {
                        val data = image.encodeToData(EncodedImageFormat.PNG)!!
                        val file = File("build/reports/merged-schedule-events/${s.name}.png")
                        file.parentFile.mkdirs()
                        file.writeBytes(data.bytes)
                        data.close()
                        assertTrue(file.length() > 1000)
                        if (s.fullWeek) assertCompactGrid(scene, file)
                    } finally {
                        image.close()
                    }
                } finally {
                    scene.close()
                }
            }
        }
    }

    private fun assertCompactGrid(scene: ImageComposeScene, file: File) {
        fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
        val visible = scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }
            .filter { it.boundsInRoot.width > 0f && it.boundsInRoot.height > 0f }
        fun bounds(text: String) = visible.single { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text?.replace("\n", "") == text
        }.boundsInRoot
        val pixels = ImageIO.read(file)
        val canvas = pixels.getRGB(0, 0)
        // 周五第一、二节只显示一次教室，整张卡贯穿两节，第二节起点不留缝。
        val fridayX = bounds("YF209").center.x.toInt()
        val firstSlotY = bounds("YF508").center.y.toInt()
        val secondSlotY = bounds("YF403").center.y.toInt()
        assertTrue((firstSlotY..secondSlotY).none { pixels.getRGB(fridayX, it) == canvas }, file.name)
        // 周日第一节色块应延伸至距右边 4 dp 以内。
        assertNotEquals(canvas, pixels.getRGB(pixels.width - 8, firstSlotY), file.name)
        assertEquals(canvas, pixels.getRGB(pixels.width - 50, pixels.height - 60), file.name)

        // 跨两节的长卡也只留 2 dp 字段间距，空白应留在教师下方。
        val title = bounds("计算机组成原理")
        val room = bounds("YF615")
        val teacher = bounds("教师戊")
        assertEquals(title.left, room.left)
        assertEquals(room.left, teacher.left)
        assertEquals(4f, room.top - title.bottom) // 2 px/dp
        assertEquals(4f, teacher.top - room.bottom)
    }

    private data class Scenario(
        val name: String,
        val week: Int,
        val courses: List<Course>,
        val dark: Boolean,
        val wide: Boolean,
        val selectedCourseId: Int? = null,
        val fullWeek: Boolean = false,
    )
}
