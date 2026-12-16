package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDate
import org.jetbrains.skia.EncodedImageFormat
import java.awt.Color as AwtColor
import java.awt.Font
import java.awt.Graphics2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme

/**
 * 首页花瓣按钮降级环的渲染与方向回归：
 * - 课前 20 分钟窗口内从满圈消耗到空圈，更早是静态时钟；
 * - 课中从空圈顺时针累积到满圈；
 * - 0% 时不画圆头弧，12 点方向没有多余圆点。
 *
 * 产物写到仓库根 `.artifacts/course-ring/`，供验收目视。
 */
class CourseRingRenderTest {
    private val start = 8 * 60
    private val end = 10 * 60
    private val target = LiveActivityTarget(
        id = "2026-12-08|480|600|测试",
        date = LocalDate(2026, 12, 8),
        name = "测试",
        place = "",
        teacher = "",
        startMinute = start,
        endMinute = end,
        color = 0x4F6FD8,
        kind = "required",
    )
    private val outDir = File("../../.artifacts/course-ring").apply { mkdirs() }

    @Test fun rendersUpcomingConsumptionAndOngoingAccumulation() = SwingUtilities.invokeAndWait {
        val cases = listOf(
            459 to "clock-outside-window",
            460 to "upcoming-100",
            465 to "upcoming-75",
            470 to "upcoming-50",
            475 to "upcoming-25",
            479 to "upcoming-05",
            480 to "ongoing-00",
            510 to "ongoing-25",
            540 to "ongoing-50",
            570 to "ongoing-75",
            600 to "ongoing-100",
        )
        val rendered = cases.map { (minute, name) ->
            val ring = decorativeRingProgress(target, minute)
            val image = render(ring).image
            val file = File(outDir, "$name.png")
            ImageIO.write(image, "png", file)
            assertTrue(file.length() > 0, "render not written: ${file.absolutePath}")
            name to image
        }
        writeContactSheet(rendered, "overview.png")
        // 深色主题同一组状态：环是 onPrimary，纸片是 primary，两套主题都要能看清。
        val dark = cases.map { (minute, name) ->
            name to render(decorativeRingProgress(target, minute), dark = true).image
        }
        writeContactSheet(dark, "overview-dark.png")
    }

    @Test fun sweepStartsAtTwelveAndRunsClockwise() = SwingUtilities.invokeAndWait {
        // 采样 12 点顺时针 45°、135°、225°、315° 四个点，用实色弧是否覆盖判断方向。
        assertSweep(475, expected = listOf(true, false, false, false)) // 25%：12 → 3
        assertSweep(470, expected = listOf(true, true, false, false)) // 50%：12 → 6
        assertSweep(465, expected = listOf(true, true, true, false)) // 75%：12 → 9
        assertSweep(480, expected = listOf(false, false, false, false)) // 0%：只剩轨道
        assertSweep(600, expected = listOf(true, true, true, true)) // 100%：整圈
    }

    private fun assertSweep(nowMinute: Int, expected: List<Boolean>) {
        val rendered = render(decorativeRingProgress(target, nowMinute))
        val actual = listOf(45, 135, 225, 315).map(rendered::isArc)
        assertEquals(
            expected,
            actual,
            "minute $nowMinute: 圆弧必须从 12 点起顺时针扫过，实际=$actual",
        )
    }

    private data class Rendered(val image: BufferedImage, val ink: Int) {
        /** 采样环上从 12 点顺时针 [angleDegrees] 处的像素，判断是否被实色弧覆盖。 */
        fun isArc(angleDegrees: Int): Boolean {
            val radius = 96f * 0.36f * 0.32f
            val theta = angleDegrees * PI / 180.0
            val x = (image.width / 2f + radius * sin(theta)).roundToInt()
            val y = (image.height / 2f - radius * cos(theta)).roundToInt()
            // 圆头笔帽和抗锯齿会让中心像素略微混色，允许小范围偏移后取最近值。
            var best = Int.MAX_VALUE
            for (dx in -1..1) {
                for (dy in -1..1) {
                    val px = x + dx
                    val py = y + dy
                    if (px !in 0 until image.width || py !in 0 until image.height) continue
                    best = minOf(best, colorDistance(image.getRGB(px, py), ink))
                }
            }
            return best <= 24
        }
    }

    private fun render(ring: DecorativeRingProgress?, dark: Boolean = false): Rendered {
        var ink = 0
        val scene = ImageComposeScene(
            112,
            112,
            density = Density(1f),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(dark, false) {
                val scheme = MaterialTheme.colorScheme
                SideEffect { ink = scheme.onPrimary.toArgb() }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LiveActivityPetal(
                        mode = PetalMode.Decorative,
                        ongoing = ring?.phase == DecorativeRingPhase.ONGOING,
                        pressed = false,
                        focused = false,
                        petalSize = 96.dp,
                        progress = ring?.fraction,
                    )
                }
            }
        }
        try {
            repeat(4) { scene.render(System.nanoTime()).close() }
            return Rendered(scene.readImage(System.nanoTime()), ink)
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.readImage(time: Long): BufferedImage = render(time).use { image ->
        checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { ImageIO.read(it.bytes.inputStream()) }
    }

    /** 2 行 × 6 列的验收接触表，文件名作标题，方便和状态一一对应。 */
    private fun writeContactSheet(images: List<Pair<String, BufferedImage>>, fileName: String) {
        val cellWidth = 112
        val cellHeight = 112
        val captionHeight = 24
        val columns = 6
        val rows = (images.size + columns - 1) / columns
        val sheet = BufferedImage(
            cellWidth * columns,
            (cellHeight + captionHeight) * rows,
            BufferedImage.TYPE_INT_RGB,
        )
        val graphics: Graphics2D = sheet.createGraphics()
        try {
            graphics.color = AwtColor.WHITE
            graphics.fillRect(0, 0, sheet.width, sheet.height)
            graphics.font = Font(Font.SANS_SERIF, Font.PLAIN, 11)
            images.forEachIndexed { index, (name, image) ->
                val column = index % columns
                val row = index / columns
                val x = column * cellWidth
                val y = row * (cellHeight + captionHeight)
                graphics.drawImage(image, x, y, cellWidth, cellHeight, null)
                graphics.color = AwtColor.DARK_GRAY
                graphics.drawString(name, x + 6, y + cellHeight + 16)
            }
        } finally {
            graphics.dispose()
        }
        ImageIO.write(sheet, "png", File(outDir, fileName))
    }

}

private fun colorDistance(a: Int, b: Int): Int {
    val dr = abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF))
    val dg = abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF))
    val db = abs((a and 0xFF) - (b and 0xFF))
    return dr + dg + db
}
