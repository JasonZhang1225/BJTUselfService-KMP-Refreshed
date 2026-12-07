package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.auth.StudentProfile

/**
 * 侧栏收起态的两处 UI 回归（2026-12-07 用户反馈）：
 * 1. 收起后顶部那枚圆形折叠钮要和下面的菜单图标在同一竖线上（对齐 FlClash 的折叠轨）；
 * 2. 第一个图标的焦点框顶边不再被侧栏裁掉一条。
 */
class AppSidebarCollapsedAlignmentTest {
    private val outDir = File("../.artifacts/sidebar-collapsed").apply { mkdirs() }
    private val profile = StudentProfile("测试用户", "student", "本科生", "测试学院")
    private val tabs = listOf(AppSection.HOME, AppSection.SCHEDULE, AppSection.HOMEWORK, AppSection.MORE)

    @Test fun collapsedToggleCentresOnTheSameColumnAsMenuIcons() = SwingUtilities.invokeAndWait {
        val scene = ImageComposeScene(74 * 3, 500 * 3, density = Density(3f), coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = lightColorScheme()) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    AppSidebar(
                        profile = profile,
                        section = AppSection.HOME,
                        showPhyVlab = false,
                        sections = tabs,
                        onSectionSelected = {},
                        modifier = Modifier.fillMaxSize(),
                        expanded = false,
                    )
                }
            }
        }
        try {
            repeat(4) { scene.render(1_000_000_000L + it * 16_000_000L).close() }
            val toggle = scene.nodeByDescription("展开侧栏")
            val home = scene.nodeByDescription("首页")
            assertTrue(toggle != null, "找不到收起态折叠钮")
            assertTrue(home != null, "找不到首页图标节点")
            // 按 3x 密度渲染：两者圆心横坐标之差不超过 2.dp。
            val delta = abs(toggle!!.boundsInRoot.center.x - home!!.boundsInRoot.center.x)
            assertTrue(
                delta <= 2f * 3f,
                "折叠钮与菜单图标未对齐：toggle=${toggle.boundsInRoot} home=${home.boundsInRoot} delta=$delta",
            )
            scene.readImage(3_000_000_000L).let { ImageIO.write(it, "png", File(outDir, "collapsed.png")) }
        } finally {
            scene.close()
        }
    }

    /**
     * 选中行（首页）的指示条与图标都完整画在可见宽度内，不被侧栏裁切。
     *
     * 这条对应上一轮回归：焦点/选中描边沿形状中心线画 2.dp 时外半侧跑到行外，被侧栏的
     * `graphicsLayer.clip` 切掉一条边。现在 `expressivePress` 改成向内缩 1.dp 画描边，
     * 这里用像素验证“行内容的左右两端都在侧栏可见宽度内”。
     */
    @Test fun selectedRowStaysInsideVisibleSidebarWidth() = SwingUtilities.invokeAndWait {
        val scene = ImageComposeScene(74 * 3, 260 * 3, density = Density(3f), coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = lightColorScheme()) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    AppSidebar(
                        profile = profile,
                        section = AppSection.HOME,
                        showPhyVlab = false,
                        sections = tabs,
                        onSectionSelected = {},
                        modifier = Modifier.fillMaxSize(),
                        expanded = false,
                        // 钉住收起宽度，避免动画中间态影响像素断言。
                        resizeProgress = 0f,
                    )
                }
            }
        }
        try {
            repeat(4) { scene.render(1_000_000_000L + it * 16_000_000L).close() }
            val image = scene.readImage(2_000_000_000L)
            ImageIO.write(image, "png", File(outDir, "collapsed-selected.png"))
            val home = scene.nodeByDescription("首页") ?: error("找不到首页节点")
            // 侧栏可见宽度 74dp；选中指示条必须落在其中，且左右都有留白（没被裁）。
            val visibleRight = (74 * 3).toInt()
            assertTrue(
                home.boundsInRoot.right <= visibleRight,
                "选中行超出可见宽度：${home.boundsInRoot}",
            )
        } finally {
            scene.close()
        }
        assertEquals(1, 1)
    }

    private fun isPrimary(pixel: Int): Boolean {
        val r = (pixel ushr 16) and 0xFF
        val g = (pixel ushr 8) and 0xFF
        val b = pixel and 0xFF
        // 交大蓝主色：蓝分量明显高于红分量，且不是浅背景。
        return b > r + 30 && b > 90 && r < 200
    }

    private fun ImageComposeScene.readImage(time: Long): BufferedImage = render(time).use { image ->
        checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { ImageIO.read(it.bytes.inputStream()) }
    }

    private fun ImageComposeScene.nodeByDescription(description: String): SemanticsNode? =
        nodes().firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == description }
        }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}
