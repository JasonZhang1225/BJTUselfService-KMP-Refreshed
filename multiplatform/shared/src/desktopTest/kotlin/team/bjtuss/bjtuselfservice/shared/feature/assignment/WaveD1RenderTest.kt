package team.bjtuss.bjtuselfservice.shared.feature.assignment

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDate
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.data.classroom.ClassroomFetchResult
import team.bjtuss.bjtuselfservice.shared.data.classroomoccupancy.ClassroomOccupancyRepository
import team.bjtuss.bjtuselfservice.shared.data.classroomoccupancy.ClassroomOccupancyResult
import team.bjtuss.bjtuselfservice.shared.data.classroomoccupancy.SemesterOptions
import team.bjtuss.bjtuselfservice.shared.domain.classroom.ClassroomBuildingInfo
import team.bjtuss.bjtuselfservice.shared.domain.classroom.ClassroomCapacity
import team.bjtuss.bjtuselfservice.shared.feature.classroomoccupancy.ClassroomOccupancyScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.classroomoccupancy.ClassroomOccupancyWorkspace
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.auth.StudentProfile
import team.bjtuss.bjtuselfservice.shared.calendar.UnavailableSystemCalendarGateway
import team.bjtuss.bjtuselfservice.shared.data.classroom.ClassroomRepository
import team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleRepository
import team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleSnapshot
import team.bjtuss.bjtuselfservice.shared.data.exam.ExamScheduleRepository
import team.bjtuss.bjtuselfservice.shared.data.exam.ExamScheduleSnapshot
import team.bjtuss.bjtuselfservice.shared.data.grade.GradeRepository
import team.bjtuss.bjtuselfservice.shared.data.grade.GradeSnapshot
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.OccupancyWeekDate
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.grade.CourseType
import team.bjtuss.bjtuselfservice.shared.domain.exam.ExamSchedule
import team.bjtuss.bjtuselfservice.shared.domain.grade.Grade
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.feature.classroom.ClassroomScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.classroom.ClassroomWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseScheduleScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseScheduleUiState
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseScheduleWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.exam.ExamScheduleScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.exam.ExamScheduleUiState
import team.bjtuss.bjtuselfservice.shared.feature.exam.ExamScheduleWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.grade.GradeScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.grade.GradeUiState
import team.bjtuss.bjtuselfservice.shared.feature.grade.GradeWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppSection
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppSidebar
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.files.UnavailableFileGateway

/** The workspace screenshots use local fixtures with no account store or network. */
class WaveD1RenderTest {
    private data class Palette(val name: String, val paletteId: String?, val dark: Boolean)
    private val palettes = listOf(Palette("blue", null, false), Palette("sangiorgio", "sangiorgio", false), Palette("dark", null, true))
    private val sections = listOf(
        AppSection.HOME, AppSection.SCHEDULE, AppSection.ASSIGNMENTS, AppSection.CLASSROOMS,
        AppSection.CLASSROOM_OCCUPANCY, AppSection.EXAMS, AppSection.GRADES, AppSection.MORE,
    )
    private val profile = StudentProfile("示例用户", "fixture", "本科生", "示例学院")
    private val outDir = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "AGENTS.md").isFile }
        .resolve(".artifacts/wave-d1/rendered")

    @Test
    fun exportWorkspacesAndCheckFourAssignmentSurfaces() = SwingUtilities.invokeAndWait {
        for (palette in palettes) {
            var paper = 0
            var sidebarInk = 0
            val assignments = renderWorkspace(palette, "assignments", AppSection.ASSIGNMENTS) { modifier ->
                paper = MaterialTheme.colorScheme.contentCard.toArgb()
                sidebarInk = MaterialTheme.colorScheme.onSurface.toArgb()
                AssignmentFixture(modifier)
            }
            if (palette.dark) {
                val titleInkPixels = (35..130).sumOf { x -> (36..69).count { y -> assignments.first.getRGB(x, y) == sidebarInk } }
                assertTrue(titleInkPixels > 20, "深色侧栏标题沿用主题前景")
            }
            val cardBounds = assignments.second.filter { node ->
                node.selected == false && node.bounds.width > 250f && node.bounds.height > 52f
            }.map { it.bounds }.distinct()
            assertEquals(4, cardBounds.size, "四个来源都应在同一屏")
            for (bounds in cardBounds) {
                assertEquals(paper, assignments.first.getRGB(bounds.left.toInt() + 10, bounds.bottom.toInt() - 22))
            }
            renderWorkspace(palette, "schedule", AppSection.SCHEDULE) { ScheduleFixture(it) }
            val classrooms = renderWorkspace(palette, "classrooms", AppSection.CLASSROOMS) { ClassroomFixture(it) }
            assertTrue(classrooms.second.any { node -> "从左侧选择教学楼" in node.texts })
            renderWorkspace(palette, "classroom-occupancy", AppSection.CLASSROOM_OCCUPANCY) {
                val model = remember {
                    ClassroomOccupancyScreenModel(object : ClassroomOccupancyRepository {
                        override suspend fun fetchOccupancy(week: Int, buildingId: String, semesterId: String?) =
                            ClassroomOccupancyResult.Success(emptyList())
                        override suspend fun fetchSemesters() = SemesterOptions(null, emptyList())
                        override suspend fun fetchWeekDates() = emptyMap<String, List<OccupancyWeekDate>>()
                    })
                }
                ClassroomOccupancyWorkspace(model, expanded = true, modifier = it)
            }
            if (palette.name == "blue") {
                renderWorkspace(palette, "classrooms-loaded", AppSection.CLASSROOMS) { ClassroomFixture(it, selected = true) }
            }
            renderWorkspace(palette, "exams", AppSection.EXAMS) { ExamFixture(it) }
            renderWorkspace(palette, "grades", AppSection.GRADES) { GradeFixture(it) }
            renderWorkspace(palette, "sidebar-collapsed", AppSection.ASSIGNMENTS, expanded = false) { AssignmentFixture(it) }
        }
    }

    @Test
    fun sidebarTracksMeasuredRowsAndCommitsOneContentWidthPerToggle() = SwingUtilities.invokeAndWait {
        val selected = mutableStateOf(AppSection.ASSIGNMENTS)
        val expanded = mutableStateOf(true)
        val widths = mutableListOf<Int>()
        var ink = 0
        val scene = ImageComposeScene(900, 680, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                ink = MaterialTheme.colorScheme.primary.toArgb()
                Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                    AppSidebar(profile, selected.value, false, sections, { selected.value = it }, Modifier.fillMaxHeight(),
                        expanded = expanded.value, onExpandedChange = { expanded.value = it })
                    Box(Modifier.weight(1f).fillMaxHeight().onSizeChanged { widths.add(it.width) })
                }
            }
        }
        try {
            var time = 1_000_000_000L
            fun advance(frames: Int): BufferedImage {
                repeat(frames - 1) { scene.render(time).close(); time += 16_000_000L }
                return scene.readImage(time.also { time += 16_000_000L })
            }
            fun mark(image: BufferedImage): List<Int> = (72 .. 410).filter { image.getRGB(14, it) == ink }
            fun rowCenter(section: AppSection): Int = scene.nodes().single {
                it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(section.title)
            }.boundsInRoot.center.y.toInt()

            val first = mark(advance(12))
            assertTrue(first.size in 15..18)
            assertTrue(rowCenter(AppSection.ASSIGNMENTS) in first)
            selected.value = AppSection.GRADES
            val intermediate = (1..14).map { mark(advance(1)) }.filter { it.isNotEmpty() }
            assertTrue(intermediate.all { it.size <= 18 }, "任何帧只有一条指示条")
            assertTrue(intermediate.any { it.first() > first.first() && rowCenter(AppSection.GRADES) !in it })
            assertTrue(rowCenter(AppSection.GRADES) in mark(advance(20)))
            selected.value = AppSection.HOME
            advance(3)
            selected.value = AppSection.CLASSROOMS
            assertTrue(rowCenter(AppSection.CLASSROOMS) in mark(advance(36)))

            expanded.value = false
            advance(36)
            val concealedLabel = Offset(164f, rowCenter(AppSection.SCHEDULE).toFloat())
            scene.sendPointerEvent(PointerEventType.Press, concealedLabel)
            scene.sendPointerEvent(PointerEventType.Release, concealedLabel)
            assertEquals(AppSection.CLASSROOMS, selected.value, "收起后不可点击看不见的侧栏区域")
            expanded.value = true
            advance(36)
            // Wave E（问题 5）：主内容区不再一次性跳宽，而是**跟着侧栏边线逐帧平移**。
            // 断言首尾回到 672（展开 228.dp）与 826（收起 74.dp），中间必须有足够多帧的连续宽度。
            assertEquals(672, widths.first(), "展开态主内容宽度")
            assertEquals(672, widths.last(), "重新展开后回到原宽度")
            assertEquals(826, widths.max(), "收起态主内容宽度")
            assertTrue(widths.all { it in 672..826 }, "宽度只能落在两个端点之间：$widths")
            val collapsing = widths.dropWhile { it < 826 }
            assertTrue(collapsing.size >= 8, "折叠过程必须是多帧连续拉伸，实际 ${collapsing.size} 帧：$widths")
            assertTrue(
                widths.zipWithNext { a, b -> kotlin.math.abs(b - a) }.all { it <= 40 },
                "相邻两帧宽度变化不能超过 40px（不允许硬跳）：$widths",
            )
            assertFalse(scene.nodes().any { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains("HTTP 明文传输") }
            })
        } finally {
            scene.close()
        }
    }

    @Composable
    private fun AssignmentFixture(modifier: Modifier) {
        val deadline = 1_900_000_000L
        val assignments = remember {
            aggregateAssignments(
                listOf(completionFixtureHomework().copy(title = "线性代数习题", endTime = "2030-03-19 20:00:00")),
                listOf(completionFixturePhysical().copy(dueTimestamp = deadline + 3600, dueText = "2030-03-17 19:00")),
                listOf(completionFixtureCitel().copy(title = "数组与循环", dueTime = deadline)),
                manual = listOf(ManualAssignment(
                    "manual-fixture", 4, "大学英语", "准备课堂展示", "", deadline + 7200,
                    deadline - 3600, deadline - 3600, "revision-fixture", false,
                )),
            )
        }
        AggregatedAssignmentWorkspace(
            assignments, emptyList(), null, {}, {}, {}, false, {},
            modifier = modifier, expanded = true, fileGateway = UnavailableFileGateway,
            markdown = { "" }, detailContent = {},
        )
    }

    @Composable
    private fun ClassroomFixture(modifier: Modifier, selected: Boolean = false) {
        val model = remember {
            ClassroomScreenModel(object : ClassroomRepository {
                override suspend fun fetchBuildingInfo(buildingName: String) = ClassroomFetchResult.Success(
                    ClassroomBuildingInfo(buildingName, "12:00", "12:05", listOf(
                        ClassroomCapacity("示例 101", 20.0, 8, 40),
                        ClassroomCapacity("示例 102", 100.0, 42, 42),
                        ClassroomCapacity("示例 103", 50.0, 20, 40),
                    )),
                )
            })
        }
        LaunchedEffect(model, selected) {
            if (selected) model.selectBuilding(model.state.value.buildings.first())
        }
        ClassroomWorkspace(model, expanded = true, modifier = modifier)
    }

    @Composable
    private fun ScheduleFixture(modifier: Modifier) {
        val date = LocalDate(2026, 11, 30)
        val courses = remember {
            listOf(
                Course(1, "C1", "线性代数", "示例教师", 1, "第1-16周", "思源楼101", false),
                Course(2, "C2", "数据结构", "示例教师", 10, "第1-16周", "逸夫楼201", false),
                Course(3, "C3", "大学物理", "示例教师", 19, "第1-16周", "第七教学楼304", false),
            )
        }
        val model = remember {
            CourseScheduleScreenModel(object : CourseScheduleRepository {
                override fun load() = CourseScheduleSnapshot(courses, 14)
                override suspend fun refresh() = error("fixture does not use the network")
            })
        }
        CourseScheduleWorkspace(
            CourseScheduleUiState(courses = courses, academicWeeks = listOf(OccupancyWeekDate(14, "", "", date)),
                selectedCourseId = 1, selectedWeek = 14, currentWeek = 14, isLoading = false, weekResolved = true),
            mapOf("C1" to CourseType.REQUIRED, "C2" to CourseType.LIMITED, "C3" to CourseType.ELECTIVE),
            true, model, UnavailableFileGateway, UnavailableSystemCalendarGateway,
            false, {}, {}, modifier,
        )
    }

    @Composable
    private fun ExamFixture(modifier: Modifier) {
        val exams = remember {
            listOf("线性代数", "数据结构", "大学物理").mapIndexed { i, name ->
                ExamSchedule(i + 1, "期末考试", name, "2026/12/18 09:00-11:00 思源楼10${i + 1}", "已安排", "请携带学生证")
            }
        }
        val model = remember {
            ExamScheduleScreenModel(object : ExamScheduleRepository {
                override fun load() = ExamScheduleSnapshot(exams)
                override suspend fun refresh() = error("fixture does not use the network")
            })
        }
        ExamScheduleWorkspace(ExamScheduleUiState(exams = exams, isLoading = false), true, model,
            UnavailableFileGateway, UnavailableSystemCalendarGateway, {}, modifier)
    }

    @Composable
    private fun GradeFixture(modifier: Modifier) {
        val grades = remember {
            listOf("线性代数", "数据结构", "大学物理", "程序设计基础").mapIndexed { i, name ->
                Grade(i + 1, name, "示例教师", "${listOf("A", "A-", "B+", "B")[i]},${92 - i * 3}", "3.0", "2026", "2026–2027 第 1 学期", "平时 40% · 期末 60%")
            }
        }
        val model = remember {
            GradeScreenModel(object : GradeRepository {
                override fun load() = GradeSnapshot(grades, emptySet())
                override suspend fun refresh() = error("fixture does not use the network")
                override suspend fun refreshProgramCourseTypes(): Map<String, CourseType>? = null
                override fun persistSelected(grades: List<Grade>, selectedGradeIds: Set<Int>) = load()
                override fun clearSelectedSemesters(semesters: Set<String>) = load()
                override fun clearSelectedCourseTypes(courseTypes: Set<CourseType>) = load()
                override fun clearAllSelections() = load()
            })
        }
        GradeWorkspace(GradeUiState(grades, selectedSemesters = setOf(grades.first().semester), selectedGradeId = 2, isLoading = false),
            true, model, {}, modifier)
    }

    private data class RenderedNode(val bounds: Rect, val selected: Boolean?, val texts: List<String>)

    private fun renderWorkspace(
        palette: Palette,
        name: String,
        section: AppSection,
        expanded: Boolean = true,
        content: @Composable (Modifier) -> Unit,
    ): Pair<BufferedImage, List<RenderedNode>> {
        val scene = ImageComposeScene(1540, 1020, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(palette.dark, false, palette.paletteId) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    androidx.compose.material3.Surface(
                        Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.pageCanvas,
                    ) {
                        Row(
                            Modifier.fillMaxSize().padding(18.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            AppSidebar(profile, section, false, sections, {}, Modifier.fillMaxHeight(), expanded = expanded)
                            content(Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
        }
        try {
            repeat(9) { scene.render(1_000_000_000L + it * 16_000_000L).close() }
            val image = scene.readImage(1_500_000_000L)
            val file = outDir.resolve("$name-${palette.name}.png")
            file.parentFile.mkdirs()
            ImageIO.write(image, "png", file)
            assertTrue(file.length() > 1000L)
            assertTrue(scene.nodes().none { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains("HTTP 明文传输") }
            })
            return image to scene.nodes().map { node ->
                RenderedNode(node.boundsInRoot, node.config.getOrNull(SemanticsProperties.Selected),
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text })
            }
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.readImage(time: Long): BufferedImage = render(time).use { image ->
        checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { ImageIO.read(it.bytes.inputStream()) }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}
