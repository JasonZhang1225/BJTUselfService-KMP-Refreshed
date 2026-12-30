package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.AcademicWeekSlot
import team.bjtuss.bjtuselfservice.shared.domain.exam.ExamSchedule
import team.bjtuss.bjtuselfservice.shared.domain.home.buildHomeAgenda
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas

/**
 * 首页教学周历图例、同日标记和未完成数量在不同宽度与主题下的渲染回归：
 * - 周一：1 项未完成
 * - 周二（今）：1 项已完成（仅绿勾）
 * - 周三：考试与作业开始同日，保留两种标记
 * - 周四（选中态）：3 项未完成 + 1 项已完成（胶囊只计未完成 3，且与绿勾同行居中）
 * - 周五：12 项未完成 + 1 项已完成（两位数 + 绿勾在 375.dp 下不折行、不溢出）
 * - 周六：2 项未完成 + 1 项已完成
 * - 周日：105 项未完成（显示 99+）
 */
class HomeAgendaPendingBadgeRenderTest {
    private val zone = TimeZone.of("Asia/Shanghai")
    private val today = LocalDate(2026, 12, 15) // 周二
    private val selected = LocalDate(2026, 12, 17) // 周四
    private val now = LocalDateTime(2026, 12, 15, 9, 51)
    private val outDir = File("../../.artifacts/week-agenda-badge").apply { mkdirs() }

    private fun hw(id: Int, date: String, submitted: Boolean = false): Homework = Homework(
        id = id,
        upId = id,
        idSnId = null,
        score = "",
        userId = 0,
        courseId = 1,
        courseName = "离散数学I",
        title = "作业 $id",
        content = "",
        createDate = "",
        endTime = "$date 23:59",
        openDate = "",
        status = if (submitted) 1 else 0,
        submitCount = if (submitted) 1 else 0,
        allCount = 1,
        subStatus = if (submitted) "已提交" else "未提交",
        scoreId = 0,
        homeworkType = 2,
    )

    private fun sampleHomework(): List<Homework> = buildList {
        var nextId = 1
        // 周一 (12-14): 1 未完成
        add(hw(nextId++, "2026-12-14", submitted = false))
        // 周二 (12-15, 今日): 1 已完成
        add(hw(nextId++, "2026-12-15", submitted = true))
        // 周四 (12-17, 选中态): 3 未完成 + 1 已完成
        repeat(3) { add(hw(nextId++, "2026-12-17", submitted = false)) }
        add(hw(nextId++, "2026-12-17", submitted = true).copy(openDate = "2026-12-16 08:00"))
        // 周五 (12-18): 12 未完成 + 1 已完成
        repeat(12) { add(hw(nextId++, "2026-12-18", submitted = false)) }
        add(hw(nextId++, "2026-12-18", submitted = true))
        // 周六 (12-19): 2 未完成 + 1 已完成
        repeat(2) { add(hw(nextId++, "2026-12-19", submitted = false)) }
        add(hw(nextId++, "2026-12-19", submitted = true))
        // 周日 (12-20): 105 未完成 (显示 99+)
        repeat(105) { add(hw(nextId++, "2026-12-20", submitted = false)) }
    }

    @Test fun rendersWeekMarksAndPendingCountsAcrossThemesAndWidths() = SwingUtilities.invokeAndWait {
        val homework = sampleHomework()
        val exams = listOf(ExamSchedule(10, "期末", "线性代数", "2026/12/16 09:00-11:00 教室101", "", ""))
        val weekStart = LocalDate(2026, 12, 14)
        val agenda = buildHomeAgenda(
            homework = homework,
            exams = exams,
            today = today,
            now = now,
            timeZone = zone,
            weekStartDate = weekStart,
        )
        val slot = AcademicWeekSlot(teachingWeek = 14, startDate = weekStart)
        data class Sample(val width: Int, val dark: Boolean, val scale: Float = 1f, val oled: Boolean = false)
        val samples = listOf(
            Sample(375, false), Sample(375, true), Sample(336, false),
            Sample(336, true, scale = 1.5f, oled = true), Sample(720, false),
            Sample(375, false, scale = 1.5f), Sample(336, false, scale = 2f),
            // 七列分到 74 / 75 px，Windows 上 2.27 倍字号的两位数恰好跨过换行边界。
            Sample(336, false, scale = 2.27f),
        )
        samples.forEach { (width, dark, scale, oled) ->
            val label = if (oled) "oled" else if (dark) "dark" else "light"
            val density = 2f
            // 保留原有 CI 场景的尺寸，额外的大字号样例为多行周标题和图例留足空间。
            val height = if (scale > 2f) 320 else 260
            val scene = ImageComposeScene(
                width = (width * density).toInt(),
                height = (height * scale * density).toInt(),
                density = Density(density, scale),
                coroutineContext = Dispatchers.Unconfined,
            ) {
                PlatformAppTheme(dark, false, pureBlack = oled) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.pageCanvas)
                            .padding(16.dp),
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.contentCard,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ) {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                                HomeAgendaCalendarContent(
                                    weekSlot = slot,
                                    weekAgenda = agenda,
                                    today = today,
                                    homework = homework,
                                    exams = exams,
                                    phyVlabEvents = emptyList(),
                                    isLoading = false,
                                    isWeekPending = false,
                                    showWeekButtons = false,
                                    previousWeek = null,
                                    nextWeek = null,
                                    onSelectWeek = {},
                                    selectedDate = selected,
                                    onSelectDate = {},
                                    showLegend = true,
                                )
                            }
                        }
                    }
                }
            }
            try {
                repeat(4) { scene.render(System.nanoTime()).close() }
                val nodes = collectNodes(scene)
                val dayCells = nodes.filter { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription)
                        .orEmpty().any { it.contains("日星期") && it.contains("待完成") }
                }
                assertEquals(7, dayCells.size, "$label ${width}dp 必须单排显示 7 天")
                // 确认选中态（周四 12-17）记录了 3 项待完成与 1 项已完成，且 7 个单元格横向对齐在同一排。
                val topRowY = dayCells.first().boundsInRoot.top
                assertTrue(
                    dayCells.all { kotlin.math.abs(it.boundsInRoot.top - topRowY) <= 1f },
                    "$label ${width}dp 下 7 列日期格不能折行",
                )
                assertTrue(
                    dayCells.all { it.boundsInRoot.height == dayCells.first().boundsInRoot.height },
                    "$label ${width}dp ${scale}x 下日期格应等高：${dayCells.map { it.boundsInRoot.size }}",
                )
                // 即使七个日期都换行或都被裁切，格子仍可能等高，须另查日期文字。
                for (day in agenda.days) {
                    val number = day.date.day.toString()
                    val date = nodes.single { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text == number
                    }
                    val results = mutableListOf<TextLayoutResult>()
                    requireNotNull(date.config[SemanticsActions.GetTextLayoutResult].action)(results)
                    val layout = results.single()
                    val lineWidth = layout.getLineRight(0) - layout.getLineLeft(0)
                    assertTrue(
                        layout.lineCount == 1 && layout.getLineEnd(0) == number.length && lineWidth <= layout.size.width,
                        "$label ${width}dp ${scale}x 下 $number 日应完整显示在单行，实际 ${layout.size}，${layout.lineCount} 行，文字宽 $lineWidth",
                    )
                }
                val descriptions = dayCells.flatMap {
                    it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                }
                assertTrue(
                    descriptions.any { "12月16日" in it && "考试 1 项" in it && "作业开始 1 项" in it },
                    "$label 周三应分别读出考试与作业开始：$descriptions",
                )
                assertTrue(
                    descriptions.any { it.contains("12月17日") && it.contains("已选") && it.contains("待完成 3 项") && it.contains("已完成 1 项") },
                    "$label 周四选中格语义应含待完成 3 项：$descriptions",
                )
                assertTrue(
                    descriptions.any { it.contains("12月18日") && it.contains("待完成 12 项") && it.contains("已完成 1 项") },
                    "$label 周五格语义应含待完成 12 项：$descriptions",
                )
                scene.render(System.nanoTime()).use { img ->
                    val bytes = checkNotNull(img.encodeToData(EncodedImageFormat.PNG)).bytes
                    val bitmap = ImageIO.read(bytes.inputStream())
                    val suffix = if (scale > 1f) "-${scale}x" else ""
                    ImageIO.write(bitmap, "png", File(outDir, "week-agenda-$width-$label$suffix.png"))

                    // 周一只有红色数量徽标。按实际着色行数检查，避免外层布局把放大的徽标裁回 14.dp。
                    val monday = dayCells.minBy { it.boundsInRoot.left }.boundsInRoot
                    val redRows = (monday.top.toInt() until monday.bottom.toInt()).count { y ->
                        (monday.left.toInt() until monday.right.toInt()).any { x ->
                            val rgb = bitmap.getRGB(x, y)
                            val red = (rgb shr 16) and 255
                            red > 2 * ((rgb shr 8) and 255) && red > 2 * (rgb and 255)
                        }
                    }
                    assertEquals(14f * density * scale, redRows.toFloat(), 1f, "$label ${scale}x 徽标高度")
                }
            } finally {
                scene.close()
            }
        }
    }

    private fun collectNodes(scene: ImageComposeScene): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}
