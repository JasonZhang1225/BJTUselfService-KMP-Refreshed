package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme

/**
 * Wave 6 播放器控制层的无窗口渲染回归：1024×576 横屏，验证顶栏/中央/底栏都没有溢出，
 * 并把截图写到 `multiplatform/.artifacts/wave6-player/`（忽略目录，不进 Git）。
 */
class PlaybackPlayerRenderTest {
    private val outDir = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "AGENTS.md").isFile }
        .resolve("multiplatform/.artifacts/wave6-player")

    private val title = "第 3 章 · 极限的定义与性质"
    private val subtitle = "12:00 - 13:40 · 主楼 401"

    private fun landscapeController(): PlaybackPlayerController = PlaybackPlayerController(
        engine = null,
        initialState = PlaybackPlayerState(
            phase = PlaybackPhase.Playing,
            positionMillis = 8 * 60 * 1000 + 12 * 1000,
            durationMillis = 45 * 60 * 1000,
            bufferedMillis = 20 * 60 * 1000,
            streamLabels = listOf("教师画面", "屏幕课件"),
        ),
    )

    @Test
    fun landscapeChromeFitsWithoutOverflow() = SwingUtilities.invokeAndWait {
        val controller = landscapeController()
        val scene = playerScene(controller)
        try {
            scene.render(1_000_000_000L).close()
            val nodes = scene.nodes()

            val described = nodes.associateBy { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().firstOrNull().orEmpty()
            }
            listOf("返回", "暂停", "倍速", "全屏", "画面与声音").forEach { label ->
                val node = described[label] ?: error("控制层缺少「$label」按钮")
                val bounds = node.boundsInRoot
                assertTrue(
                    bounds.left >= -0.5f && bounds.top >= -0.5f && bounds.right <= 1024.5f && bounds.bottom <= 576.5f,
                    "「$label」必须完整落在 1024×576 画面内：$bounds",
                )
                assertTrue(bounds.width >= 44f && bounds.height >= 44f, "「$label」触区不小于 44.dp：$bounds")
            }

            val timeText = nodes.firstNotNullOfOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Text)
                    .orEmpty()
                    .firstOrNull { it.text.endsWith("/ 45:00") }
                    ?.text
            }
            assertEquals("08:12 / 45:00", timeText, "底栏时间文本必须显示当前/总时长")

            val progress = described["播放进度"] ?: error("进度条缺少读屏描述")
            assertTrue(progress.boundsInRoot.width > 900f, "进度条应铺满底栏可用宽度：${progress.boundsInRoot}")
            assertTrue(progress.boundsInRoot.bottom <= 576.5f, "进度条不能溢出画面底边：${progress.boundsInRoot}")

            val titleNode = nodes.firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == title }
            }
            assertTrue(titleNode != null, "顶栏必须显示课节标题")
            assertTrue(titleNode.boundsInRoot.right <= 1024.5f, "标题不能越过画面右边：${titleNode.boundsInRoot}")

            write(scene, "chrome-1024x576.png", scene.image(1_500_000_000L))
        } finally {
            scene.close()
        }
    }

    @Test
    fun lockedFullscreenKeepsOnlyTheLockButton() = SwingUtilities.invokeAndWait {
        val controller = PlaybackPlayerController(
            engine = null,
            initialState = PlaybackPlayerState(
                phase = PlaybackPhase.Playing,
                positionMillis = 60_000,
                durationMillis = 600_000,
                fullscreen = true,
                locked = true,
                controlsVisible = false,
                streamLabels = listOf("教师画面", "屏幕课件"),
            ),
        )
        val scene = playerScene(controller)
        try {
            scene.render(1_000_000_000L).close()
            val descriptions = scene.nodes().flatMap { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            }
            assertTrue("解锁" in descriptions, "锁屏后必须留下锁按钮")
            assertFalse("返回" in descriptions, "锁屏后不能有返回")
            assertFalse("暂停" in descriptions, "锁屏后不能有播放键")
            assertFalse("倍速" in descriptions, "锁屏后不能有倍速")
            assertFalse("全屏" in descriptions || "退出全屏" in descriptions, "锁屏后不能有全屏切换")
        } finally {
            scene.close()
        }
    }

    private fun playerScene(controller: PlaybackPlayerController): ImageComposeScene =
        ImageComposeScene(1024, 576, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(useDarkTheme = true, dynamicColorEnabled = false, paletteId = "sangiorgio", pureBlack = false) {
                Surface(Modifier.fillMaxSize(), color = PlaybackPlayerTokens.videoBackground) {
                    PlaybackPlayerChrome(
                        controller = controller,
                        modifier = Modifier.fillMaxSize(),
                        onBack = {},
                        title = title,
                        subtitle = subtitle,
                    )
                }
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
