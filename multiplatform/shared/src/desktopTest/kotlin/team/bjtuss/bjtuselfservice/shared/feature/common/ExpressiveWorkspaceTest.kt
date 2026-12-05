package team.bjtuss.bjtuselfservice.shared.feature.common

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDate
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeAgendaDay
import team.bjtuss.bjtuselfservice.shared.feature.home.AgendaDayCell
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppErrorBanner
import team.bjtuss.bjtuselfservice.shared.feature.shell.WideRouteFadeMillis
import team.bjtuss.bjtuselfservice.shared.feature.shell.WideRouteReducedFadeMillis
import team.bjtuss.bjtuselfservice.shared.feature.shell.wideRouteTransition
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressScale
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.expressivePressScale
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas

class ExpressiveWorkspaceTest {
    @Test
    fun pressScaleIsBoundedForEachControlAndAccessibilitySetting() {
        assertEquals(ExpressivePressScale(0.92f, 1.02f), expressivePressScale(ExpressivePressSize.CHROME, false, false))
        assertEquals(ExpressivePressScale(0.955f, 1.015f), expressivePressScale(ExpressivePressSize.CONTROL, false, false))
        assertEquals(0.985f, expressivePressScale(ExpressivePressSize.ROW, false, false).pressed)
        for (size in ExpressivePressSize.entries) {
            assertEquals(0.99f, expressivePressScale(size, false, true).pressed)
            assertEquals(ExpressivePressScale(1f, 1f), expressivePressScale(size, true, false))
        }
    }

    @Test
    fun wideRouteUsesOnlyOpacityWithStandardAndReducedTiming() {
        for (reduced in listOf(false, true)) {
            // Wave E：宽屏淡变对照 FlClash 的 220ms / 300ms 取 280ms；减少动效仍为 120ms 线性。
            val timing = if (reduced) tween<Float>(WideRouteReducedFadeMillis, easing = LinearEasing)
                else tween<Float>(WideRouteFadeMillis, easing = FastOutSlowInEasing)
            val transform = wideRouteTransition(reduced)
            assertEquals(fadeIn(timing), transform.targetContentEnter)
            assertEquals(fadeOut(timing), transform.initialContentExit)
            assertNull(transform.sizeTransform)
        }
    }

    @Test
    fun paneRetainsItsCanvasAtEmptyLoadingFailedAndReadyAndDrawsStaticPaperMark() = SwingUtilities.invokeAndWait {
        val state = mutableIntStateOf(0)
        for (dark in listOf(false, true)) {
            var paper = 0
            var canvas = 0
            var mark = 0
            val scene = ImageComposeScene(480, 420, Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(dark, false) {
                    CompositionLocalProvider(LocalReduceMotion provides true) {
                        paper = MaterialTheme.colorScheme.contentCard.toArgb()
                        canvas = MaterialTheme.colorScheme.pageCanvas.toArgb()
                        mark = MaterialTheme.colorScheme.secondaryContainer.toArgb()
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas).padding(16.dp)) {
                            ExpressiveDetailPane(Modifier.fillMaxSize()) {
                                when (state.intValue) {
                                    0 -> ExpressiveEmptyStateCard("选择一项作业", "查看要求与附件", DetailPaneIcon.ASSIGNMENT)
                                    1 -> WorkspaceLoadingState("正在读取作业…")
                                    2 -> ExpressiveDetailScroll { AppErrorBanner(message = "示例错误") }
                                    else -> ExpressiveDetailScroll { Text("示例详情") }
                                }
                            }
                        }
                    }
                }
            }
            try {
                for (index in 0..3) {
                    state.intValue = index
                    val time = (index + 10) * 1_000_000_000L
                    scene.render(time).close()
                    val pixels = scene.image(time + 16_000_000)
                    assertEquals(paper, pixels.getRGB(438, 280))
                    assertEquals(canvas, pixels.getRGB(17, 17), "圆角外沿露出画布")
                    if (index == 0) {
                        val visibleMark = (165..315).sumOf { x -> (130..230).count { y -> pixels.getRGB(x, y) == mark } }
                        assertTrue(visibleMark > 1000, "纸片应是可见几何背板")
                        val later = scene.image(time + 700_000_000L)
                        assertEquals(visibleMark, (165..315).sumOf { x -> (130..230).count { y -> later.getRGB(x, y) == mark } })
                    }
                }
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun dayCellStateLayerStaysInsideRoundedVisualOnExteriorHit() = SwingUtilities.invokeAndWait {
        val day = HomeAgendaDay(LocalDate(2026, 12, 1), emptyList(), emptyList(), emptyList())
        var clicks = 0
        val scene = ImageComposeScene(100, 110, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.contentCard).padding(10.dp)) {
                        AgendaDayCell(day, false, false, { clicks++ }, Modifier.size(72.dp))
                    }
                }
            }
        }
        try {
            val before = scene.image(1_000_000_000L)
            scene.sendPointerEvent(PointerEventType.Press, Offset(11f, 11f))
            val during = scene.image(1_100_000_000L)
            assertEquals(before.getRGB(11, 11), during.getRGB(11, 11), "命中角落也不会画直角水波纹")
            assertNotEquals(before.getRGB(23, 33), during.getRGB(23, 33), "圆角内应立即反馈按压")
            scene.sendPointerEvent(PointerEventType.Release, Offset(11f, 11f))
            assertEquals(1, clicks, "圆角装饰不能缩小触摸区")
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.image(time: Long): BufferedImage = render(time).use { image ->
        checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { ImageIO.read(it.bytes.inputStream()) }
    }
}
