package team.bjtuss.bjtuselfservice.shared.feature.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize

/**
 * 桌面端焦点框的行为回归（`:focus-visible`）：
 *
 * 1. 鼠标点击控件后控件仍持有焦点，但**不得**出现蓝色焦点环（`FocusVisibleGate` 把指针按下
 *    记为「非键盘输入」）；
 * 2. 判定为键盘输入时（`LocalFocusRingVisible = true`），同样持焦点的控件必须画出焦点环，
 *    否则键盘用户失去位置提示；
 * 3. 焦点环几何正常（内缩 1.dp 描边），不会糊成一大片。
 *
 * 键盘/指针状态机本身由 [FocusVisibleTrackerTest] 覆盖。
 */
class FocusRingPointerInteractionTest {
    private val outDir = File("../.artifacts/focus-ring").apply { mkdirs() }

    @Composable
    private fun PressTarget(requester: FocusRequester) {
        val source = remember { MutableInteractionSource() }
        val shape = remember { RoundedCornerShape(16.dp) }
        Box(
            Modifier
                .size(180.dp, 56.dp)
                .focusRequester(requester)
                .focusable(interactionSource = source)
                .clickable(interactionSource = source, indication = null) {}
                .expressivePress(source, shape, ExpressivePressSize.ROW),
        ) {
            Box(Modifier.fillMaxSize())
        }
    }

    private fun ImageComposeScene.readImage(time: Long): BufferedImage = render(time).use { image ->
        checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { ImageIO.read(it.bytes.inputStream()) }
    }

    /** 统计画布上接近主题 primary 的像素数量（焦点描边就是这个颜色）。 */
    private fun countPrimaryPixels(image: BufferedImage, primary: Int): Int {
        var count = 0
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val pixel = image.getRGB(x, y)
                if (abs(((pixel ushr 16) and 0xFF) - ((primary ushr 16) and 0xFF)) <= 6 &&
                    abs(((pixel ushr 8) and 0xFF) - ((primary ushr 8) and 0xFF)) <= 6 &&
                    abs((pixel and 0xFF) - (primary and 0xFF)) <= 6
                ) {
                    count++
                }
            }
        }
        return count
    }

    @Test fun mouseClickDoesNotPaintFocusRing() = SwingUtilities.invokeAndWait {
        var primary = 0
        val scene = ImageComposeScene(320, 200, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                val scheme = MaterialTheme.colorScheme
                SideEffect { primary = scheme.primary.toArgb() }
                Box(Modifier.fillMaxSize()) {
                    // 真实根组件里的用法：闸门包住整棵界面。
                    FocusVisibleGate {
                        PressTarget(remember { FocusRequester() })
                    }
                }
            }
        }
        try {
            repeat(3) { scene.render(System.nanoTime()).close() }
            val before = countPrimaryPixels(scene.readImage(System.nanoTime()), primary)
            scene.sendPointerEvent(PointerEventType.Press, Offset(40f, 28f))
            scene.sendPointerEvent(PointerEventType.Release, Offset(40f, 28f))
            repeat(6) { scene.render(System.nanoTime()).close() }
            val afterClick = countPrimaryPixels(scene.readImage(System.nanoTime()), primary)
            ImageIO.write(scene.readImage(System.nanoTime()), "png", File(outDir, "after-mouse-click.png"))
            assertTrue(
                afterClick <= before,
                "鼠标点击后不应出现蓝色焦点框：点击前 $before，点击后 $afterClick",
            )
        } finally {
            scene.close()
        }
    }

    @Test fun focusedControlDrawsRingOnlyWhenKeyboardInputIsActive() = SwingUtilities.invokeAndWait {
        fun render(keyboard: Boolean): Int {
            var primary = 0
            lateinit var requester: FocusRequester
            val scene = ImageComposeScene(320, 200, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(false, false) {
                    val scheme = MaterialTheme.colorScheme
                    SideEffect { primary = scheme.primary.toArgb() }
                    requester = remember { FocusRequester() }
                    CompositionLocalProvider(LocalFocusRingVisible provides keyboard) {
                        Box(Modifier.fillMaxSize()) { PressTarget(requester) }
                    }
                }
            }
            try {
                repeat(3) { scene.render(System.nanoTime()).close() }
                // 首帧之后再请求焦点：组合期的 LaunchedEffect 可能早于节点挂载。
                requester.requestFocus()
                repeat(6) { scene.render(System.nanoTime()).close() }
                val image = scene.readImage(System.nanoTime())
                ImageIO.write(
                    image,
                    "png",
                    File(outDir, if (keyboard) "focused-keyboard.png" else "focused-pointer.png"),
                )
                return countPrimaryPixels(image, primary)
            } finally {
                scene.close()
            }
        }
        val pointer = render(keyboard = false)
        val keyboard = render(keyboard = true)
        assertTrue(pointer == 0, "鼠标来源下即使持焦也不得画焦点环，实际 $pointer 个主色像素")
        assertTrue(keyboard > 100, "键盘来源下应画出焦点环，实际 $keyboard 个主色像素")
        // 焦点环是 2.dp 内缩描边：像素量应远小于整块 180×56 的填充（≈10080）。
        assertTrue(keyboard < 3000, "焦点环应是细描边而非整块填充，实际 $keyboard")
    }
}
