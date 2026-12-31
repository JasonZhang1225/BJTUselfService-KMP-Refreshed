package team.bjtuss.bjtuselfservice.shared.feature.course

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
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
import team.bjtuss.bjtuselfservice.shared.domain.time.displaySchoolClockText
import team.bjtuss.bjtuselfservice.shared.files.UnavailableFileGateway

/** 合成课表渲染错峰色块与详情，图片写到 build/reports/staggered-class-time/ 供人工查看。 */
class StaggeredClassTimeRenderTest {
    private fun course(id: Int, name: String, index: Int, place: String) = Course(
        id = id, courseId = "C$id", courseName = name, courseTeacher = "测试教师", courseLocationIndex = index,
        courseTime = "第1-16周", coursePlace = place, isCurrentSemester = false,
    )

    @Test fun renderOccurrenceDatesInNewYorkAcrossDst() {
        val originalZone = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/New_York"))
        try {
            val courses = listOf(
                course(1, "测试早课", 1, "思源楼101"),
                course(2, "周一下午", 25, "思源楼102"),
                course(3, "周日下午", 31, "思源楼103"),
            )
            SwingUtilities.invokeAndWait {
                for ((name, date, dark, scale) in listOf(
                    Scenario("before-dst", LocalDate(2026, 10, 26), false, 1f),
                    Scenario("cross-dst-dark-large", LocalDate(2026, 10, 26), true, 1.6f),
                    Scenario("cross-dst-wide", LocalDate(2026, 10, 26), false, 1f),
                    Scenario("after-dst", LocalDate(2026, 11, 2), false, 1f),
                    Scenario("after-dst-dark-large", LocalDate(2026, 11, 2), true, 1.6f),
                    Scenario("after-dst-detail", LocalDate(2026, 11, 2), false, 1f),
                )) {
                    val wide = name.endsWith("wide")
                    val scene = ImageComposeScene(width = if (wide) 1600 else 780, height = if (wide) 1000 else 1688, density = Density(if (wide) 1f else 2f, scale),
                        coroutineContext = Dispatchers.Unconfined) {
                        PlatformAppTheme(useDarkTheme = dark, dynamicColorEnabled = false) {
                            Surface(Modifier.fillMaxSize()) {
                                if (name.endsWith("detail")) {
                                    CourseDetailContent(courses.first(), false, Modifier.fillMaxSize().padding(24.dp), schoolDate = date)
                                } else {
                                    val model = remember {
                                        CourseScheduleScreenModel(object : CourseScheduleRepository {
                                            override fun load() = CourseScheduleSnapshot(courses, 7)
                                            override suspend fun refresh() = CourseScheduleRefreshResult.Success(load())
                                        })
                                    }
                                    CourseScheduleWorkspace(
                                        CourseScheduleUiState(courses = courses,
                                            academicWeeks = listOf(OccupancyWeekDate(7, "", "", date)),
                                            selectedWeek = 7, isLoading = false, currentWeek = 7, weekResolved = true),
                                        emptyMap(), wide, model, UnavailableFileGateway, UnavailableSystemCalendarGateway,
                                        showCalendarExportSheet = false, onDismissCalendarExport = {}, onRefresh = {},
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }
                    try {
                        repeat(8) { scene.render(1_000_000_000L + it * 16_000_000L).close() }
                        if (date == LocalDate(2026, 10, 26)) {
                            fun texts(node: androidx.compose.ui.semantics.SemanticsNode): List<String> =
                                node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)
                                    .orEmpty().map { it.text } + node.children.flatMap(::texts)
                            val labels = scene.semanticsOwners.flatMap { texts(it.unmergedRootSemanticsNode) }
                            assertTrue("02:10" in labels, "周一格应显示 02:10：$labels")
                            assertTrue("01:10" in labels, "周日格应显示 01:10：$labels")
                        }
                        val image = scene.render(1_200_000_000L)
                        try {
                            val data = image.encodeToData(EncodedImageFormat.PNG)!!
                            val file = File("build/reports/pr88-timezone/$name.png")
                            file.parentFile.mkdirs()
                            file.writeBytes(data.bytes)
                            data.close()
                            assertTrue(file.length() > 1000)
                        } finally { image.close() }
                    } finally { scene.close() }
                }
            }
        } finally { java.util.TimeZone.setDefault(originalZone) }
    }

    private data class Scenario(val name: String, val date: LocalDate, val dark: Boolean, val scale: Float)

    @Test fun renderStaggeredWeekGridAndDetail() {
        val courses = listOf(
            course(1, "高等数学", 1, "海淀主校区,思源楼,SY101"),
            course(2, "数据结构", 9, "海淀主校区,思源楼,SY203"),
            course(3, "大学英语", 10, "海淀主校区,逸夫教学楼,YF302"),
            course(4, "线性代数", 11, "海淀西校区,思源西楼,SX501"),
            course(5, "程序设计", 18, "海淀主校区,第九教学楼,9201"),
            course(6, "体育", 19, "海淀主校区,综合体育馆,-"),
            course(7, "电路分析", 12, "海淀主校区,逸夫教学楼,YF105"),
            course(8, "概率统计", 20, "海淀主校区,逸夫教学楼,YF105"),
            // 周一第二节与普通课并存（单双周等），检验混排。
            course(9, "形势与政策", 9, "海淀主校区,逸夫教学楼,YF201"),
            // 连堂卡片以第一节为代表，仍须标明第二节的错峰开始时间。
            course(10, "连堂课", 5, "YF209"),
            course(10, "连堂课", 5, "YF209").copy(id = 11, courseLocationIndex = 13),
        )
        val weeks = listOf(OccupancyWeekDate(5, "", "", LocalDate(2026, 10, 12)))
        SwingUtilities.invokeAndWait {
            for ((page, dark) in listOf("week" to false, "week-dark" to true, "detail" to false, "week-off" to false)) {
                val scene = ImageComposeScene(width = 780, height = 1688, density = Density(2f),
                    coroutineContext = Dispatchers.Unconfined) {
                    PlatformAppTheme(useDarkTheme = dark, dynamicColorEnabled = false) {
                        CompositionLocalProvider(LocalStaggeredClassTimes provides (page != "week-off")) {
                            Surface(Modifier.fillMaxSize()) {
                                if (page == "detail") {
                                    CourseDetailContent(courses[2], true, Modifier.fillMaxSize().padding(24.dp))
                                } else {
                                    val model = remember {
                                        CourseScheduleScreenModel(object : CourseScheduleRepository {
                                            override fun load() = CourseScheduleSnapshot(courses, 5)
                                            override suspend fun refresh() = CourseScheduleRefreshResult.Success(load())
                                        })
                                    }
                                    CourseScheduleWorkspace(
                                        CourseScheduleUiState(courses = courses, academicWeeks = weeks, selectedWeek = 5,
                                            isLoading = false, currentWeek = 5, weekResolved = true),
                                        emptyMap(), false, model, UnavailableFileGateway, UnavailableSystemCalendarGateway,
                                        showCalendarExportSheet = false, onDismissCalendarExport = {}, onRefresh = {},
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }
                }
                try {
                    repeat(8) { scene.render(1_000_000_000L + it * 16_000_000L).close() }
                    fun markers(node: SemanticsNode): List<String> =
                        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                            .filter { it.startsWith("第二节错峰，") && node.boundsInRoot.width > 0f } +
                            node.children.flatMap(::markers)
                    val actual = scene.semanticsOwners.flatMap { markers(it.unmergedRootSemanticsNode) }
                    val expected = if (page == "week" || page == "week-dark") {
                        // 周一半格、周二至四单节、周五连堂。其他节次和关闭错峰时不显示。
                        (12..16).map { day ->
                            val start = displaySchoolClockText("10:30", LocalDate(2026, 10, day), markerSeparator = "\n")
                            "第二节错峰，$start 开始"
                        }
                    } else emptyList()
                    assertEquals(expected.sorted(), actual.sorted(), page)
                    val image = scene.render(1_200_000_000L)
                    try {
                        val data = image.encodeToData(EncodedImageFormat.PNG)!!
                        val file = File("build/reports/staggered-class-time/$page.png")
                        file.parentFile.mkdirs(); file.writeBytes(data.bytes); data.close()
                        assertTrue(file.length() > 1000)
                    } finally { image.close() }
                } finally { scene.close() }
            }
        }
    }
}
