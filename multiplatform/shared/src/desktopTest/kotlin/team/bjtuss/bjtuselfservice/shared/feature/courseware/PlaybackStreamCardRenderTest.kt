package team.bjtuss.bjtuselfservice.shared.feature.courseware

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStreamKind

/**
 * “选择画面”卡片的稳定布局回归：
 * 勾选/取消只改状态文字，不换行、不改卡片高度；选满 2 路后的第 3 张卡保留描边和预览区域。
 */
class PlaybackStreamCardRenderTest {
    private val outDir = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "AGENTS.md").isFile }
        .resolve("multiplatform/.artifacts/wave6-player")

    @Test
    fun selectionAndLimitStatesKeepCardHeightAndPreview() = SwingUtilities.invokeAndWait {
        renderAndCheck(dark = false, fontScale = 1f, name = "playback-stream-cards-light-375.png")
    }

    @Test
    fun disabledCardKeepsPreviewInDarkModeAndLargeText() = SwingUtilities.invokeAndWait {
        renderAndCheck(dark = true, fontScale = 1.5f, name = "playback-stream-cards-dark-large-375.png")
    }

    private fun fakePreview(color: Color): ImageBitmap {
        val bitmap = ImageBitmap(64, 36)
        Canvas(bitmap).drawRect(0f, 0f, 64f, 36f, Paint().apply { this.color = color })
        return bitmap
    }

    private fun renderAndCheck(dark: Boolean, fontScale: Float, name: String) {
        val scene = ImageComposeScene(
            375,
            900,
            Density(1f, fontScale),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(useDarkTheme = dark, dynamicColorEnabled = false, paletteId = "sangiorgio", pureBlack = false) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.width(343.dp).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PlaybackStreamCard(
                            stream = PlaybackStream(PlaybackStreamKind.TEACHER, "https://lmt6.bjtu.edu.cn:8880/a.m3u8"),
                            selected = false,
                            preview = PlaybackPreviewFrameState.Ready(fakePreview(Color(0xFF4C6FFF))),
                            onToggle = {},
                        )
                        PlaybackStreamCard(
                            stream = PlaybackStream(PlaybackStreamKind.SCREEN, "https://lmt6.bjtu.edu.cn:8880/b.m3u8"),
                            selected = true,
                            preview = PlaybackPreviewFrameState.Ready(fakePreview(Color(0xFFE8B04B))),
                            onToggle = {},
                        )
                        PlaybackStreamCard(
                            stream = PlaybackStream(PlaybackStreamKind.STUDENT, "https://lmt6.bjtu.edu.cn:8880/c.m3u8"),
                            selected = false,
                            blockedByLimit = true,
                            preview = PlaybackPreviewFrameState.Ready(fakePreview(Color(0xFF4C6FFF))),
                            onToggle = {},
                        )
                    }
                }
            }
        }
        try {
            scene.render(1_000_000_000L).close()
            val nodes = scene.nodes()
            val cards = nodes.filter { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                    .any { it.startsWith("画面卡片：") }
            }
            assertEquals(3, cards.size, "三张画面卡片都要有可定位的语义节点")
            val heights = cards.map { it.boundsInRoot.height }
            val widths = cards.map { it.boundsInRoot.width }
            assertEquals(heights[0], heights[1], 0.5f, "勾选前后卡片高度必须一致：$heights")
            assertEquals(heights[0], heights[2], 0.5f, "禁用卡片高度必须一致：$heights")
            assertEquals(widths[0], widths[1], 0.5f, "勾选前后卡片宽度必须一致：$widths")
            assertEquals(widths[0], widths[2], 0.5f, "禁用卡片宽度必须一致：$widths")

            val previews = nodes.filter { node ->
                node.config.getOrNull(SemanticsProperties.TestTag) == "playback-preview"
            }
            assertEquals(3, previews.size, "禁用态也必须保留预览图区域")
            assertTrue(
                previews.all { it.boundsInRoot.width > 0f && it.boundsInRoot.height > 0f },
                "预览区域不能塌成 0：${previews.map { it.boundsInRoot }}",
            )

            val texts = nodes.flatMap { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            }
            assertTrue("已选满 2 路" in texts, "第 3 张卡必须显示已选满提示：$texts")
            assertTrue("✓ 已选" in texts, "已选卡必须显示状态：$texts")
            assertTrue("选择" in texts, "未选卡必须显示状态：$texts")

            write(scene, name, scene.image(1_500_000_000L))
        } finally {
            scene.close()
        }
    }

    private fun write(scene: ImageComposeScene, name: String, image: BufferedImage) {
        outDir.mkdirs()
        val file = outDir.resolve(name)
        ImageIO.write(image, "png", file)
        assertTrue(file.length() > 1_000L, "$name 写盘成功")
        assertTrue(scene.nodes().isNotEmpty(), "渲染结果必须有语义节点")
    }

    private fun ImageComposeScene.image(time: Long): BufferedImage = render(time).use { image ->
        checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { ImageIO.read(it.bytes.inputStream()) }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}
