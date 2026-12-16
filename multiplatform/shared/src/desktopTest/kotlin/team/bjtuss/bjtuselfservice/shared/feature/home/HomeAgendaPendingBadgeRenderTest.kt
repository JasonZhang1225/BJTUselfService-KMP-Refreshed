package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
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
import team.bjtuss.bjtuselfservice.shared.domain.home.buildHomeAgenda
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas

/**
 * 首页教学周历「未完成截止数量红色微胶囊」在 375.dp 窄屏及浅/深色主题下的渲染回归：
 * - 周一：1 项未完成
 * - 周二（今）：1 项已完成（仅绿勾）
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
        add(hw(nextId++, "2026-12-17", submitted = true))
        // 周五 (12-18): 12 未完成 + 1 已完成
        repeat(12) { add(hw(nextId++, "2026-12-18", submitted = false)) }
        add(hw(nextId++, "2026-12-18", submitted = true))
        // 周六 (12-19): 2 未完成 + 1 已完成
        repeat(2) { add(hw(nextId++, "2026-12-19", submitted = false)) }
        add(hw(nextId++, "2026-12-19", submitted = true))
        // 周日 (12-20): 105 未完成 (显示 99+)
        repeat(105) { add(hw(nextId++, "2026-12-20", submitted = false)) }
    }

    @Test fun rendersPendingCountBadgesOn375DpLightAndDark() = SwingUtilities.invokeAndWait {
        val homework = sampleHomework()
        val weekStart = LocalDate(2026, 12, 14)
        val agenda = buildHomeAgenda(
            homework = homework,
            exams = emptyList(),
            today = today,
            now = now,
            timeZone = zone,
            weekStartDate = weekStart,
        )
        val slot = AcademicWeekSlot(teachingWeek = 14, startDate = weekStart)
        listOf(false to "light", true to "dark").forEach { (dark, label) ->
            val density = 2f
            val scene = ImageComposeScene(
                width = (375 * density).toInt(),
                height = (260 * density).toInt(),
                density = Density(density),
                coroutineContext = Dispatchers.Unconfined,
            ) {
                PlatformAppTheme(dark, false) {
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
                                    exams = emptyList(),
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
                assertEquals(7, dayCells.size, "$label 375dp 必须单排显示 7 天")
                // 确认选中态（周四 12-17）记录了 3 项待完成与 1 项已完成，且 7 个单元格横向对齐在同一排。
                val topRowY = dayCells.first().boundsInRoot.top
                assertTrue(
                    dayCells.all { kotlin.math.abs(it.boundsInRoot.top - topRowY) <= 1f },
                    "$label 375dp 下 7 列日期格不能折行",
                )
                val descriptions = dayCells.flatMap {
                    it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                }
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
                    ImageIO.write(ImageIO.read(bytes.inputStream()), "png", File(outDir, "week-agenda-375-$label.png"))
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
