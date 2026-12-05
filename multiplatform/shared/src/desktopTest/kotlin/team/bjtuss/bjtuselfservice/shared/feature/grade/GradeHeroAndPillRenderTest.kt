package team.bjtuss.bjtuselfservice.shared.feature.grade

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.domain.grade.GradeInfoResult
import team.bjtuss.bjtuselfservice.shared.feature.shell.FloatingActionPillBottomGap
import team.bjtuss.bjtuselfservice.shared.feature.shell.floatingActionPillClearance

/**
 * 成绩页 M3E 重设计回归：Hero 均分锚点 + 自选计算浮动胶囊 + 底部净空让位。
 *
 * 无窗口渲染，不触碰真实账号与网络。
 */
class GradeHeroAndPillRenderTest {
    @Test fun pillClearanceReservesTheMeasuredHeightPlusTheBottomGap() {
        assertEquals(0.dp, floatingActionPillClearance(0.dp))
        assertEquals(56.dp + FloatingActionPillBottomGap, floatingActionPillClearance(56.dp))
    }

    @Test fun heroAnchorShowsTheWeightedAverageInsteadOfTheFormattedMessage() = SwingUtilities.invokeAndWait {
        listOf(false, true).forEach { dark ->
            val scene = ImageComposeScene(width = 780, height = 900, density = Density(2f), coroutineContext = Dispatchers.Unconfined) {
                MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        GradeHeroAnchorPreview(
                            gradeInfo = GradeInfoResult.Calculated(averageScore = 91.64, formattedMessage = "你的加权平均分是 91.6"),
                            subtitle = "共 12 门课程",
                        )
                    }
                }
            }
            try {
                repeat(4) { scene.render(1_000_000_000L + it * 16_000_000L).close() }
                val labels = scene.nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
                // 一位小数格式化（half-up），不解析 formattedMessage。
                assertTrue("91.6" in labels, "dark=$dark：Hero 锚点应显示 91.6（实际 $labels）")
                assertTrue("加权平均分" in labels, "dark=$dark：Hero 锚点应有标签")
                assertTrue("共 12 门课程" in labels, "dark=$dark：副行应显示统计门数")
                val rendered = scene.render(2_000_000_000L)
                try {
                    val data = rendered.encodeToData(EncodedImageFormat.PNG)!!
                    val file = File("build/reports/grade/hero-${if (dark) "dark" else "light"}.png")
                    file.parentFile.mkdirs()
                    file.writeBytes(data.bytes)
                    data.close()
                    assertTrue(file.length() > 1000)
                } finally {
                    rendered.close()
                }
            } finally {
                scene.close()
            }
        }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}
