package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.awt.image.BufferedImage
import javax.swing.SwingUtilities
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.feature.theme.contrastRatio
import team.bjtuss.bjtuselfservice.shared.feature.theme.heroCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.feature.theme.relativeLuminance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 「外观」页预览卡的真实像素回归（壁纸取色动态色板）。
 *
 * 逻辑层单测只能证明调色板函数正确；这里直接把预览卡画出来，验证组件确实用了配对 token：
 * 1) 整张预览舞台里把未配对的 token（onSurfaceVariant / primary / tertiaryContainer）全部染成品红，
 *    只要出现品红像素，就说明组件又把「不配对的前景」写回去了（复现用户报告的 Bug）；
 * 2) 单独渲染预览锚点卡，断言主色仍等于 heroCard（primaryContainer），并且卡内真实画出了成对前景
 *    （onPrimaryContainer）的像素——深色容器配浅色文字，不会再出现暗底黑字。
 */
class PreviewCardRenderTest {
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Test
    fun wallpaperPreviewStagesNeverPaintUnpairedTokens() = onUiThread {
        schemes().forEach { (tag, scheme) ->
            val trap = trapScheme(scheme)
            PreviewPage.entries.forEach { page ->
                val image = renderStage(page, trap)
                assertEquals(
                    0,
                    countNear(image, trapMarker, 0.06f),
                    tag + "/" + page.label + "：预览舞台出现了未配对 token 的前景",
                )
            }
        }
    }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Test
    fun wallpaperPreviewAnchorsDrawPairedForegroundOnTheHeroContainer() = onUiThread {
        schemes().forEach { (tag, scheme) ->
            val palette = previewAnchorPalette(scheme)
            // 首页 / 作业 / 成绩三张预览卡逐个验收。
            PreviewPage.entries.forEach { page ->
                val rendered = renderAnchor(page, scheme)
                val label = tag + "/" + page.label
                assertTrue(
                    near(rendered.dominantColor, scheme.heroCard.toArgb(), 0.03f),
                    label + "：预览卡底色应为 heroCard（primaryContainer），实际 #" + hex(rendered.dominantColor) +
                        "，期望 #" + hex(scheme.heroCard.toArgb()),
                )
                val foreground = palette.foreground.toArgb()
                val ratio = contrastRatio(Color(foreground), Color(rendered.dominantColor))
                assertTrue(ratio >= 4.5, label + "：配对前景/底色对比度 " + ratio + " < 4.5（暗底黑字回归）")
                // 正文（displaySmall 数值）用成对前景整色绘制，锚点卡内必须出现足量该颜色的像素。
                val foregroundPixels = countNear(rendered.image, rendered.anchor, palette.foreground, 0.025f)
                assertTrue(
                    foregroundPixels > 120,
                    label + "：锚点卡内成对前景像素只有 " + foregroundPixels + "，文字可能仍用未配对 token",
                )
                if (Color(rendered.dominantColor).relativeLuminance() < 0.18) {
                    assertTrue(
                        Color(foreground).relativeLuminance() > 0.4,
                        label + "：深色锚点卡上必须是浅色文字，实际 #" + hex(foreground),
                    )
                }
            }
        }
    }

    private fun schemes(): List<Pair<String, ColorScheme>> = listOf(
        "wallpaper-light-dark-container" to wallpaperLightScheme(),
        "wallpaper-light-light-container" to wallpaperLightScheme(darkContainer = false),
        "wallpaper-dark" to wallpaperDarkScheme(),
        "wallpaper-dark-pure-black" to wallpaperDarkScheme().copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceDim = Color.Black,
        ),
    )

    /** 未配对 token 一律染成品红：任何一处误用都会在像素里暴露。 */
    private fun trapScheme(scheme: ColorScheme): ColorScheme = scheme.copy(
        onSurfaceVariant = trapMarker,
        primary = trapMarker,
        tertiaryContainer = trapMarker,
        onTertiaryContainer = trapMarker,
    )

    private data class Rendered(val image: BufferedImage, val anchor: IntRect, val dominantColor: Int)

    private data class IntRect(val left: Int, val top: Int, val right: Int, val bottom: Int)

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    private fun renderStage(page: PreviewPage, scheme: ColorScheme): BufferedImage {
        val scene = ImageComposeScene(
            width = 440,
            height = 420,
            density = Density(1f),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            MaterialExpressiveTheme(colorScheme = scheme) {
                Surface(Modifier.fillMaxSize(), color = scheme.pageCanvas) {
                    Box(Modifier.padding(12.dp)) { PreviewStage(page, scheme) }
                }
            }
        }
        return try {
            var time = 1_000_000_000L
            repeat(10) { scene.render(time).close(); time += 100_000_000L }
            scene.render(time).use { image ->
                val bytes = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
                javax.imageio.ImageIO.read(bytes.inputStream())
            }
        } finally {
            scene.close()
        }
    }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    private fun renderAnchor(page: PreviewPage, scheme: ColorScheme): Rendered {
        val anchor = page.anchor
        val scene = ImageComposeScene(
            width = 440,
            height = 220,
            density = Density(1f),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            MaterialExpressiveTheme(colorScheme = scheme) {
                Surface(Modifier.fillMaxSize(), color = scheme.pageCanvas) {
                    Box(Modifier.padding(12.dp)) {
                        PreviewAnchor(
                            label = anchor.label,
                            value = anchor.value,
                            title = anchor.title,
                            detail = anchor.detail,
                            modifier = Modifier.testTag("appearance-preview-anchor"),
                        )
                    }
                }
            }
        }
        return try {
            var time = 1_000_000_000L
            repeat(10) { scene.render(time).close(); time += 100_000_000L }
            val node = scene.nodes().first {
                it.config.getOrNull(SemanticsProperties.TestTag) == "appearance-preview-anchor"
            }
            val bounds = node.boundsInRoot
            val rect = IntRect(
                left = bounds.left.toInt() + 6,
                top = bounds.top.toInt() + 6,
                right = bounds.right.toInt() - 6,
                bottom = bounds.bottom.toInt() - 6,
            )
            val image = scene.render(time).use { rendered ->
                val bytes = rendered.encodeToData(EncodedImageFormat.PNG)!!.bytes
                javax.imageio.ImageIO.read(bytes.inputStream())
            }
            Rendered(image, rect, dominantColor(image, rect))
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    private fun pixels(image: BufferedImage): Sequence<Int> = sequence {
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                yield(image.getRGB(x, y))
            }
        }
    }

    private fun pixels(image: BufferedImage, rect: IntRect): Sequence<Int> = sequence {
        for (y in rect.top until rect.bottom) {
            for (x in rect.left until rect.right) {
                if (x in 0 until image.width && y in 0 until image.height) yield(image.getRGB(x, y))
            }
        }
    }

    /** 出现次数最多的不透明颜色就是锚点卡底色（避开圆角抗锯齿边缘）。 */
    private fun dominantColor(image: BufferedImage, rect: IntRect): Int =
        pixels(image, rect).filter { (it ushr 24) == 0xFF }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key

    private fun countNear(image: BufferedImage, expected: Color, tolerance: Float): Int =
        pixels(image).count { (it ushr 24) == 0xFF && near(it, expected.toArgb(), tolerance) }

    private fun countNear(image: BufferedImage, rect: IntRect, expected: Color, tolerance: Float): Int =
        pixels(image, rect).count { (it ushr 24) == 0xFF && near(it, expected.toArgb(), tolerance) }

    private fun near(argb: Int, expected: Int, tolerance: Float): Boolean {
        val a = Color(argb)
        val b = Color(expected)
        return kotlin.math.abs(a.red - b.red) < tolerance &&
            kotlin.math.abs(a.green - b.green) < tolerance &&
            kotlin.math.abs(a.blue - b.blue) < tolerance
    }

    private fun hex(argb: Int): String = String.format("%06X", argb and 0xFFFFFF)

    private fun onUiThread(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    private companion object {
        val trapMarker = Color(0xFFFF00FF)
    }
}

