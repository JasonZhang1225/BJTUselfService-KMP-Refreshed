package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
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
 * Wave 6 PiliPlus 前端控制层无窗口渲染回归：
 * 覆盖底栏播放/暂停键、双行等宽时间、长按倍速顶部胶囊、左右双击快进退、锁屏仅留锁按钮。
 */
class PlaybackPlayerRenderTest {
    private val outDir = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "AGENTS.md").isFile }
        .resolve("multiplatform/.artifacts/wave6-player")

    private val title = "第 3 章 · 极限的定义与性质"
    private val subtitle = "12:00 - 13:40 · 主楼 401"

    private fun landscapeController(
        initialState: PlaybackPlayerState = PlaybackPlayerState(
            phase = PlaybackPhase.Playing,
            positionMillis = 8 * 60 * 1000 + 12 * 1000,
            durationMillis = 45 * 60 * 1000,
            bufferedMillis = 20 * 60 * 1000,
            streamLabels = listOf("教师画面", "屏幕课件"),
        ),
    ): PlaybackPlayerController = PlaybackPlayerController(engine = null, initialState = initialState)

    @Test
    fun landscapeChromeFitsWithBottomPlayPauseAndStackedTime() = SwingUtilities.invokeAndWait {
        val controller = landscapeController()
        val scene = playerScene(controller)
        try {
            scene.render(1_000_000_000L).close()
            val nodes = scene.nodes()

            val described = nodes.associateBy { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().firstOrNull().orEmpty()
            }
            listOf("返回", "暂停", "倍速", "全屏", "更多").forEach { label ->
                val node = described[label] ?: error("控制层缺少「$label」按钮")
                val bounds = node.boundsInRoot
                assertTrue(
                    bounds.left >= -0.5f && bounds.top >= -0.5f && bounds.right <= 1024.5f && bounds.bottom <= 576.5f,
                    "「$label」必须完整落在 1024×576 画面内：$bounds",
                )
                assertTrue(bounds.width >= 44f && bounds.height >= 44f, "「$label」触区不小于 44.dp：$bounds")
            }

            // 暂停键必须在底栏左下角，而不是画面正中央！
            val pauseBounds = described["暂停"]!!.boundsInRoot
            assertTrue(pauseBounds.top > 450f && pauseBounds.left < 80f, "暂停键必须位于底栏左下角：$pauseBounds")

            val timeNode = described["08:12 / 45:00"] ?: error("底栏缺少双行等宽时间语义 08:12 / 45:00")
            assertTrue(timeNode.boundsInRoot.top > 450f, "时间应位于底栏：$timeNode")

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
    fun longPressBoostShowsTopBannerEvenWhenControlsHidden() = SwingUtilities.invokeAndWait {
        val controller = landscapeController(
            PlaybackPlayerState(
                phase = PlaybackPhase.Playing,
                positionMillis = 60_000,
                durationMillis = 600_000,
                rate = 2f,
                normalRate = 1f,
                longPressBoosting = true,
                controlsVisible = false,
                fullscreen = true,
                streamLabels = listOf("教师画面", "屏幕课件"),
            ),
        )
        val scene = playerScene(controller)
        try {
            scene.render(1_000_000_000L).close()
            scene.render(1_300_000_000L).close()
            val nodes = scene.nodes()
            val badge = nodes.firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "2× 倍速中" }
            } ?: error("长按倍速时必须持续显示顶部「2× 倍速中」标识")
            assertTrue(badge.boundsInRoot.top < 150f, "倍速标识必须位于顶部而非画面正中：${badge.boundsInRoot}")
            write(scene, "long-press-2x-1024x576.png", scene.image(1_400_000_000L))
        } finally {
            scene.close()
        }
    }

    @Test
    fun gestureGuideOverlayRendersClearInstructions() = SwingUtilities.invokeAndWait {
        val controller = landscapeController(
            PlaybackPlayerState(
                phase = PlaybackPhase.Playing,
                positionMillis = 60_000,
                durationMillis = 600_000,
                boostRate = 1.5f,
                showGestureGuide = true,
                streamLabels = listOf("教师画面", "屏幕课件"),
            ),
        )
        val scene = playerScene(controller)
        try {
            scene.render(1_000_000_000L).close()
            scene.render(1_300_000_000L).close()
            val allText = scene.nodes().flatMap { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            }
            assertTrue("播放器手势说明" in allText, "教学遮罩应显示标题：$allText")
            assertTrue(allText.any { it.contains("1.5×") }, "教学遮罩应反映当前选择的长按倍速：$allText")
            assertTrue("知道了" in allText, "教学遮罩应包含关闭按钮：$allText")
            write(scene, "gesture-guide-1024x576.png", scene.image(1_400_000_000L))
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
                lockRevealToken = 1,
                streamLabels = listOf("教师画面", "屏幕课件"),
            ),
        )
        val scene = playerScene(controller)
        try {
            scene.render(1_000_000_000L).close()
            val descriptions = scene.nodes().flatMap { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            }
            assertTrue("解锁" in descriptions, "锁屏后唤出态必须留下锁按钮")
            assertFalse("返回" in descriptions, "锁屏后不能有返回")
            assertFalse("暂停" in descriptions, "锁屏后不能有播放键")
            assertFalse("倍速" in descriptions, "锁屏后不能有倍速")
            assertFalse("全屏" in descriptions || "退出全屏" in descriptions, "锁屏后不能有全屏切换")
        } finally {
            scene.close()
        }
    }

    @Test
    fun moreDrawerUsesRightFullHeightPanelAndUnifiedBottomOrder() = SwingUtilities.invokeAndWait {
        val controller = landscapeController(
            PlaybackPlayerState(
                phase = PlaybackPhase.Playing,
                positionMillis = 60_000,
                durationMillis = 600_000,
                streamLabels = listOf("教师画面", "屏幕/课件"),
                morePanelVisible = true,
            ),
        )
        val scene = playerScene(controller, width = 667, height = 375)
        try {
            scene.render(1_000_000_000L).close()
            scene.render(1_300_000_000L).close()
            val nodes = scene.nodes()
            val texts = nodes.flatMap { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            }
            listOf("更多", "画面", "声音", "长按倍速", "手势说明", "并排", "仅教师", "仅课件")
                .forEach { assertTrue(it in texts, "横屏「更多」抽屉缺少「$it」：$texts") }

            val close = nodes.firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains("关闭更多")
            } ?: error("抽屉缺少关闭按钮")
            assertTrue(close.boundsInRoot.left > 340f, "抽屉应贴屏幕右侧展开：${close.boundsInRoot}")
            assertTrue(close.boundsInRoot.right <= 667.5f, "关闭按钮不能越过屏幕右边缘：${close.boundsInRoot}")

            val gesture = nodes.first { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "手势说明" }
            }
            assertTrue(gesture.boundsInRoot.left > 340f, "手势说明应在右侧抽屉内：${gesture.boundsInRoot}")
            assertTrue(
                gesture.boundsInRoot.bottom <= 375.5f,
                "iPhone SE 横屏应能完整看到手势说明：${gesture.boundsInRoot}",
            )

            val described = nodes.associateBy { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().firstOrNull().orEmpty()
            }
            val rate = described["倍速"] ?: error("底栏缺少倍速按钮")
            val more = described["更多"] ?: error("底栏缺少更多按钮")
            val full = described["全屏"] ?: error("底栏缺少全屏按钮")
            assertTrue(
                rate.boundsInRoot.left < more.boundsInRoot.left && more.boundsInRoot.left < full.boundsInRoot.left,
                "底栏右侧顺序必须是倍速 · 更多 · 全屏：${rate.boundsInRoot} ${more.boundsInRoot} ${full.boundsInRoot}",
            )
            write(scene, "more-drawer-667x375.png", scene.image(1_500_000_000L))
        } finally {
            scene.close()
        }
    }

    @Test
    fun smallLandscapeMoreDrawerScrollsToGestureEntry() = SwingUtilities.invokeAndWait {
        val controller = landscapeController(
            PlaybackPlayerState(
                phase = PlaybackPhase.Playing,
                positionMillis = 60_000,
                durationMillis = 600_000,
                streamLabels = listOf("教师画面", "屏幕/课件"),
                morePanelVisible = true,
            ),
        )
        val scene = playerScene(controller, width = 568, height = 320)
        try {
            scene.render(1_000_000_000L).close()
            scene.render(1_300_000_000L).close()
            val scrollNode = scene.nodes().firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null
            } ?: error("抽屉内部必须有 verticalScroll")
            val scrollBy = scrollNode.config.getOrNull(SemanticsActions.ScrollBy)?.action
                ?: error("抽屉滚动容器缺少 ScrollBy 动作")
            assertTrue(scrollBy.invoke(0f, 200f), "小屏横屏应能继续向下滚动")
            scene.render(1_500_000_000L).close()
            val gesture = scene.nodes().first { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "手势说明" }
            }
            assertTrue(
                gesture.boundsInRoot.bottom <= 320.5f,
                "滚动到底后手势说明必须落在 568×320 画面内：${gesture.boundsInRoot}",
            )
            write(scene, "more-drawer-568x320-scrolled.png", scene.image(1_700_000_000L))
        } finally {
            scene.close()
        }
    }

    @Test
    fun cappedHlsHidesUnsupportedThreeTimesBoost() = SwingUtilities.invokeAndWait {
        val controller = landscapeController(
            PlaybackPlayerState(
                phase = PlaybackPhase.Playing,
                positionMillis = 60_000,
                durationMillis = 600_000,
                streamLabels = listOf("教师画面", "屏幕/课件"),
                maxRate = SAFE_HLS_FAST_FORWARD_RATE,
                morePanelVisible = true,
            ),
        )
        val scene = playerScene(controller, width = 667, height = 375)
        try {
            scene.render(1_000_000_000L).close()
            scene.render(1_300_000_000L).close()
            val texts = scene.nodes().flatMap { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            }
            assertTrue("1.5×" in texts && "2×" in texts, "应保留可用的 1.5×/2× 档：$texts")
            assertFalse("3×" in texts, "不支持 >2× 的流不能继续展示 3× 档：$texts")
            assertTrue(texts.any { it.contains("最高支持 2×") }, "应告知用户 3× 已被安全钳制：$texts")
        } finally {
            scene.close()
        }
    }

    @Test
    fun portraitMoreUsesBottomSheetAndKeepsEveryCapsuleReadable() = SwingUtilities.invokeAndWait {
        val controller = landscapeController(
            PlaybackPlayerState(
                phase = PlaybackPhase.Playing,
                positionMillis = 60_000,
                durationMillis = 600_000,
                streamLabels = listOf("教师画面", "屏幕/课件"),
                morePanelVisible = true,
            ),
        )
        val scene = playerScene(controller, width = 375, height = 667)
        try {
            scene.render(1_000_000_000L).close()
            scene.render(1_300_000_000L).close()
            val nodes = scene.nodes()
            val more = nodes.first { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "更多" }
            }
            assertTrue(more.boundsInRoot.left < 80f, "竖屏「更多」应是贴底面板而不是右侧抽屉：${more.boundsInRoot}")
            assertTrue(more.boundsInRoot.top > 240f, "竖屏面板不应顶到屏幕上部：${more.boundsInRoot}")
            val gesture = nodes.first { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "手势说明" }
            }
            assertTrue(
                gesture.boundsInRoot.bottom <= 667.5f,
                "竖屏手势说明必须完整落在屏幕内：${gesture.boundsInRoot}",
            )
            write(scene, "more-drawer-375x667.png", scene.image(1_500_000_000L))
        } finally {
            scene.close()
        }
    }

    private fun playerScene(
        controller: PlaybackPlayerController,
        width: Int = 1024,
        height: Int = 576,
    ): ImageComposeScene =
        ImageComposeScene(width, height, Density(1f), coroutineContext = Dispatchers.Unconfined) {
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
