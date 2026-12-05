package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme

/**
 * 浮动操作胶囊的进出场生命周期：
 * 退场动画播放期间必须继续占着净空，等内容真正离开组合后才清零；
 * 入场位移最多 8.dp（DESIGN §10）；减少动态效果时不带位移。
 */
class FloatingActionPillLifecycleTest {
    @Test fun exitKeepsMeasuredClearanceUntilThePillLeavesTheComposition() = SwingUtilities.invokeAndWait {
        val heights = mutableListOf<Float>()
        val visible = mutableStateOf(true)
        val scene = ImageComposeScene(390, 320, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                Box(Modifier.fillMaxSize()) {
                    FloatingActionPill(
                        visible = visible.value,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
                        onMeasuredHeight = { heights += it.value },
                    ) {
                        Box(Modifier.fillMaxWidth(0.8f).height(60.dp).background(MaterialTheme.colorScheme.primary))
                    }
                }
            }
        }
        try {
            var time = 1_000_000_000L
            fun advance(frames: Int) {
                repeat(frames) {
                    scene.render(time).close()
                    time += 16_000_000L
                }
            }
            advance(30)
            assertEquals(60f, heights.last(), 0.5f, "入场后回报实测高度")
            visible.value = false
            advance(3)
            assertEquals(60f, heights.last(), 0.5f, "退场动画期间保持净空，列表底部不跳")
            advance(90)
            assertEquals(0f, heights.last(), 0.5f, "内容真正离场后再清零")
        } finally {
            scene.close()
        }
    }

    @Test fun tallPillNeverEntersFromMoreThanEightDpBelow() = SwingUtilities.invokeAndWait {
        val tops = mutableListOf<Float>()
        val scene = ImageComposeScene(390, 420, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                Box(Modifier.fillMaxSize()) {
                    FloatingActionPill(
                        visible = true,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    ) {
                        Box(
                            Modifier.fillMaxWidth(0.8f).height(150.dp)
                                .onGloballyPositioned { tops += it.boundsInRoot().top }
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            }
        }
        try {
            var time = 1_000_000_000L
            repeat(40) {
                scene.render(time).close()
                time += 16_000_000L
            }
            val settled = tops.last()
            // 150.dp 高的胶囊按 it/6 会是 25.dp，必须被压到 8.dp 以内。
            val firstVisible = tops.first { it > 0f }
            assertTrue(settled - firstVisible <= 8.5f, "入场位移不得超过 8.dp：${settled - firstVisible}")
            assertEquals(8.dp.value, FloatingActionPillMaxEnterOffset.value)
        } finally {
            scene.close()
        }
    }

    @Test fun reduceMotionDropsTheEnterSlideEntirely() = SwingUtilities.invokeAndWait {
        val tops = mutableListOf<Float>()
        val scene = ImageComposeScene(390, 420, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Box(Modifier.fillMaxSize()) {
                        FloatingActionPill(
                            visible = true,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        ) {
                            Box(
                                Modifier.fillMaxWidth(0.8f).height(150.dp)
                                    .onGloballyPositioned { tops += it.boundsInRoot().top }
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }
                }
            }
        }
        try {
            var time = 1_000_000_000L
            repeat(30) {
                scene.render(time).close()
                time += 16_000_000L
            }
            val settled = tops.last()
            val firstVisible = tops.first { it > 0f }
            assertEquals(settled, firstVisible, 0.5f, "减少动态效果时无位移直接显隐")
        } finally {
            scene.close()
        }
    }

    @Test fun libraryStylePillAndFrostedBarDoNotOverlap() = SwingUtilities.invokeAndWait {
        var barInset by mutableStateOf(0.dp)
        var pillBottom = 0f
        val sections = listOf(
            AppSection.HOME, AppSection.SCHEDULE, AppSection.ASSIGNMENTS, AppSection.GRADES, AppSection.MORE,
        )
        val scene = ImageComposeScene(390, 844, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                Box(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxSize().padding(bottom = barInset + 10.dp),
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        FloatingActionPill(visible = true, modifier = Modifier.fillMaxWidth()) {
                            Box(
                                Modifier.fillMaxWidth().onGloballyPositioned { pillBottom = it.boundsInRoot().bottom }
                                    .padding(horizontal = 24.dp, vertical = 14.dp),
                            ) { Text("续借(2)") }
                        }
                    }
                    CompactBottomNavigation(
                        section = AppSection.MORE,
                        sections = sections,
                        onSectionSelected = {},
                        modifier = Modifier.align(Alignment.BottomCenter),
                        onMeasuredHeight = { barInset = it },
                    )
                }
            }
        }
        try {
            var time = 1_000_000_000L
            repeat(40) {
                scene.render(time).close()
                time += 16_000_000L
            }
            assertEquals(
                CompactBottomBarContentHeight + CompactBottomBarBottomGap,
                barInset,
                "实测净空 = 胶囊内容 + 悬浮间距 + 系统安全区（测试环境无 inset）",
            )
            val barItem = scene.nodes().first { node ->
                node.config.getOrNull(SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.Tab
            }.boundsInRoot
            assertEquals(844f - CompactBottomBarBottomGap.value, barItem.bottom, 0.5f, "底栏贴着悬浮间距停在底部")
            assertTrue(barItem.height >= 48f, "每个入口固定 ≥48.dp 触区：${barItem.height}")
            assertTrue(pillBottom <= barItem.top - 0.5f, "浮动胶囊必须完整停在底栏上方：$pillBottom vs ${barItem.top}")
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}
