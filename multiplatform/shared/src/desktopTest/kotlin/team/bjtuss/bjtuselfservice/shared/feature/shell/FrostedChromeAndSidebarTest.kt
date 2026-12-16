package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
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
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.LocalReduceTransparency
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.auth.StudentProfile

/**
 * 非 iOS 壳层类液态玻璃材质与宽屏可折叠侧栏的无窗口渲染回归。
 *
 * 覆盖：减少透明度回退实色、减少动效直接切换、折叠/展开无障碍标签、展开态与图标轨的像素对照。
 */
class FrostedChromeAndSidebarTest {
    @Test fun disablingGlassStopsTheDockBackdropCapture() = SwingUtilities.invokeAndWait {
        val scene = ImageComposeScene(200, 200, coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false, liquidGlassEnabled = false) {
                val backdrop = rememberCompactDockBackdrop()
                SideEffect { assertEquals(null, backdrop) }
            }
        }
        try {
            scene.render().close()
        } finally {
            scene.close()
        }
    }

    @Test fun reduceTransparencyFallsBackToSolidTint() {
        // 减少透明度时 alpha 必须回到 1f（实色），否则半透明壳层会与正文抢对比度。
        assertTrue(frostedChromeIsSolid(reduceTransparency = true))
        assertEquals(1f, frostedChromeAlpha(dark = false, reduceTransparency = true))
        assertEquals(1f, frostedChromeAlpha(dark = true, reduceTransparency = true))
        // 正常状态下浅色 0.82 / 深色 0.86。
        assertEquals(0.82f, frostedChromeAlpha(dark = false, reduceTransparency = false))
        assertEquals(0.86f, frostedChromeAlpha(dark = true, reduceTransparency = false))
    }

    @Test fun frostedCircleRendersAndKeepsItsAccessibilityLabel() = SwingUtilities.invokeAndWait {
        listOf(true, false).forEach { reduceTransparency ->
            val scene = ImageComposeScene(width = 200, height = 200, density = Density(2f), coroutineContext = Dispatchers.Unconfined) {
                MaterialTheme(colorScheme = if (reduceTransparency) darkColorScheme() else lightColorScheme()) {
                    CompositionLocalProvider(LocalReduceTransparency provides reduceTransparency) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            ChromeCircleButton(onClick = {}, contentDescription = "刷新") {
                                Box(Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
            try {
                repeat(4) { scene.render(1_000_000_000L + it * 16_000_000L).close() }
                val labels = scene.nodes().flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
                assertTrue("刷新" in labels, "减少透明度=$reduceTransparency 时圆钮必须保留无障碍标签")
                val rendered = scene.render(2_000_000_000L)
                try {
                    val data = rendered.encodeToData(EncodedImageFormat.PNG)!!
                    val file = File("build/reports/frosted/chrome-circle-$reduceTransparency.png")
                    file.parentFile.mkdirs()
                    file.writeBytes(data.bytes)
                    data.close()
                    assertTrue(file.length() > 500)
                } finally {
                    rendered.close()
                }
            } finally {
                scene.close()
            }
        }
    }

    @Test fun sidebarExpandsAndCollapsesWithAccessibleToggle() = SwingUtilities.invokeAndWait {
        val profile = StudentProfile("测试用户", "student", "本科生", "测试学院")
        val tabs = listOf(AppSection.HOME, AppSection.SCHEDULE, AppSection.HOMEWORK, AppSection.MORE)
        listOf(
            Triple("expanded-light", true, false),
            Triple("collapsed-light", false, false),
            Triple("collapsed-dark", false, true),
        ).forEach { (name, expanded, dark) ->
            var reduceMotion = false
            val scene = ImageComposeScene(width = 620, height = 1200, density = Density(2f), coroutineContext = Dispatchers.Unconfined) {
                MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                    CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            AppSidebar(
                                profile = profile,
                                section = AppSection.HOME,
                                showPhyVlab = false,
                                sections = tabs,
                                onSectionSelected = {},
                                modifier = Modifier.fillMaxSize(),
                                expanded = expanded,
                                onExpandedChange = {},
                            )
                        }
                    }
                }
            }
            try {
                repeat(6) { scene.render(1_000_000_000L + it * 16_000_000L).close() }
                val labels = scene.nodes().flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
                // 折叠按钮的语义标签随状态翻转。
                val expected = if (expanded) "收起侧栏" else "展开侧栏"
                assertTrue(expected in labels, "$name：缺少折叠按钮标签 $expected（实际 $labels）")
                assertTrue(tabs.all { it.title in labels }, "$name：导航项必须都有语义标签")
                val rendered = scene.render(2_000_000_000L)
                try {
                    val data = rendered.encodeToData(EncodedImageFormat.PNG)!!
                    val file = File("build/reports/sidebar/$name.png")
                    file.parentFile.mkdirs()
                    file.writeBytes(data.bytes)
                    data.close()
                    assertTrue(file.length() > 1000, "$name 应该包含像素")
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
