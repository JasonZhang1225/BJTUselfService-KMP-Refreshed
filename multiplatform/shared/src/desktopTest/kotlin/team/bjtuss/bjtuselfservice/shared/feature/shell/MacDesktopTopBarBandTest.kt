package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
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

/**
 * macOS 宽屏顶栏带与窗口手势的无窗口回归：
 *
 * - 主内容顶栏不再消费整条 32.dp 原生标题栏，只留 6.dp 顶边距；
 *   52.dp 内容行里的标题与按钮因此落在窗口顶部约 58.dp 的统一工具栏带内；
 * - 顶栏空白处左键双击切换窗口缩放；按钮点击/双击绝不误触发窗口缩放。
 */
class MacDesktopTopBarBandTest {
    private class Probe {
        var toggles = 0
        var refreshes = 0
        val chrome = DesktopWindowChromeState().apply {
            nativeTitleBarActive = true
            dragWindowBy = { _, _ -> }
            toggleMaximize = { toggles++ }
        }
    }

    private fun scene(probe: Probe) = ImageComposeScene(
        width = 900,
        height = 160,
        density = Density(1f),
        coroutineContext = Dispatchers.Unconfined,
    ) {
        MaterialTheme(colorScheme = lightColorScheme()) {
            CompositionLocalProvider(
                LocalDesktopWindowChromeState provides probe.chrome,
                LocalDesktopPageTopInset provides MacPageToolbarTopInset,
                LocalReduceMotion provides true,
            ) {
                Box(Modifier.fillMaxSize()) {
                    CompactAppTopBar(
                        title = "作业",
                        isRefreshing = false,
                        onRefresh = { probe.refreshes++ },
                        titleBarDrag = true,
                    )
                }
            }
        }
    }

    private fun ImageComposeScene.renderFrame(timeNanos: Long) {
        render(timeNanos).close()
    }

    private fun ImageComposeScene.tap(position: Offset) {
        sendPointerEvent(
            eventType = PointerEventType.Press,
            position = position,
            buttons = PointerButtons(isPrimaryPressed = true),
            button = PointerButton.Primary,
        )
        sendPointerEvent(
            eventType = PointerEventType.Release,
            position = position,
            buttons = PointerButtons(),
            button = PointerButton.Primary,
        )
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    private fun List<SemanticsNode>.refreshButton(): SemanticsNode = first { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == "刷新" } == true
    }

    private fun List<SemanticsNode>.titleNode(title: String): SemanticsNode = first { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == title } == true
    }

    @Test
    fun macWideTopBarSitsInTheTopToolbarBand() = SwingUtilities.invokeAndWait {
        val probe = Probe()
        val scene = scene(probe)
        try {
            repeat(4) { scene.renderFrame(1_000_000_000L + it * 16_000_000L) }
            val nodes = scene.nodes()
            val title = nodes.titleNode("作业").boundsInRoot
            val refresh = nodes.refreshButton().boundsInRoot

            // 6.dp 顶边距 + 52.dp 内容行：标题在窗口顶部 20.dp 以内，按钮触区在 8–56.dp。
            assertTrue(title.top < 20.dp.value, "标题应贴近窗口顶部，实际 top=${title.top}")
            assertTrue(refresh.top in 7f..9f, "刷新按钮触区顶边应约 8.dp，实际 ${refresh.top}")
            assertTrue(refresh.bottom <= 56.5f, "刷新按钮触区底边应留在 52.dp 内容行内，实际 ${refresh.bottom}")

            val rendered = scene.render(2_000_000_000L)
            try {
                val data = rendered.encodeToData(EncodedImageFormat.PNG)!!
                val file = File("build/reports/macos-topbar/mac-topbar-band.png")
                file.parentFile.mkdirs()
                file.writeBytes(data.bytes)
                data.close()
                assertTrue(file.length() > 500, "顶栏渲染图应包含像素")
            } finally {
                rendered.close()
            }
        } finally {
            scene.close()
        }
    }

    @Test
    fun doubleClickOnEmptyTitleBarTogglesNativeZoom() = SwingUtilities.invokeAndWait {
        val probe = Probe()
        val scene = scene(probe)
        try {
            repeat(4) { scene.renderFrame(1_000_000_000L + it * 16_000_000L) }
            val empty = Offset(420f, 30f)
            scene.tap(empty)
            scene.renderFrame(2_000_000_000L)
            assertEquals(0, probe.toggles, "单击标题条空白不应缩放窗口")

            scene.tap(empty)
            scene.renderFrame(2_100_000_000L)
            assertEquals(1, probe.toggles, "双击标题条空白应缩放一次窗口")
        } finally {
            scene.close()
        }
    }

    @Test
    fun doubleClickOnTopBarButtonNeverTogglesWindowAndStillClicks() = SwingUtilities.invokeAndWait {
        val probe = Probe()
        val scene = scene(probe)
        try {
            repeat(4) { scene.renderFrame(1_000_000_000L + it * 16_000_000L) }
            val refreshCenter = scene.nodes().refreshButton().boundsInRoot.center
            scene.tap(refreshCenter)
            scene.renderFrame(2_000_000_000L)
            scene.tap(refreshCenter)
            scene.renderFrame(2_100_000_000L)

            assertEquals(2, probe.refreshes, "按钮应正常收到两次点击")
            assertEquals(0, probe.toggles, "按钮双击绝不能误触发窗口缩放")
        } finally {
            scene.close()
        }
    }

    @Test
    fun draggingEmptyTitleBarUsesNativeWindowDragWithoutFallbackOrDoubleClick() = SwingUtilities.invokeAndWait {
        val probe = Probe()
        var nativeDrags = 0
        var fallbackDrags = 0
        var pointer = Offset(420f, 30f)
        probe.chrome.startNativeWindowDrag = {
            nativeDrags++
            true
        }
        probe.chrome.dragWindowBy = { _, _ -> fallbackDrags++ }
        probe.chrome.pointerScreenPositionFallback = { pointer }
        val scene = scene(probe)
        try {
            repeat(4) { scene.renderFrame(1_000_000_000L + it * 16_000_000L) }
            scene.sendPointerEvent(
                eventType = PointerEventType.Press,
                position = pointer,
                buttons = PointerButtons(isPrimaryPressed = true),
                button = PointerButton.Primary,
            )
            pointer = Offset(432f, 34f)
            scene.sendPointerEvent(
                eventType = PointerEventType.Move,
                position = pointer,
                buttons = PointerButtons(isPrimaryPressed = true),
            )
            scene.sendPointerEvent(
                eventType = PointerEventType.Release,
                position = pointer,
                buttons = PointerButtons(),
                button = PointerButton.Primary,
            )
            scene.renderFrame(2_000_000_000L)

            assertEquals(1, nativeDrags, "拖动超过阈值时应交由原生窗口拖动接管")
            assertEquals(0, fallbackDrags, "原生拖动接管后不应再叠加 setLocation 回退拖动")

            // 拖动松手后紧接着单击，绝不能被误判为双击缩放。
            scene.tap(Offset(420f, 30f))
            scene.renderFrame(2_100_000_000L)
            assertEquals(0, probe.toggles, "拖动后紧接着单击不应误触发窗口缩放")
        } finally {
            scene.close()
        }
    }

    @Test
    fun draggingEmptyTitleBarFallsBackToDragWindowByWhenNativeDragDeclines() = SwingUtilities.invokeAndWait {
        val probe = Probe()
        var nativeDrags = 0
        val deltas = mutableListOf<Offset>()
        var pointer = Offset(420f, 30f)
        probe.chrome.startNativeWindowDrag = {
            nativeDrags++
            false
        }
        probe.chrome.dragWindowBy = { dx, dy -> deltas += Offset(dx, dy) }
        probe.chrome.pointerScreenPositionFallback = { pointer }
        val scene = scene(probe)
        try {
            repeat(4) { scene.renderFrame(1_000_000_000L + it * 16_000_000L) }
            scene.sendPointerEvent(
                eventType = PointerEventType.Press,
                position = pointer,
                buttons = PointerButtons(isPrimaryPressed = true),
                button = PointerButton.Primary,
            )
            pointer = Offset(430f, 35f)
            scene.sendPointerEvent(
                eventType = PointerEventType.Move,
                position = pointer,
                buttons = PointerButtons(isPrimaryPressed = true),
            )
            pointer = Offset(445f, 40f)
            scene.sendPointerEvent(
                eventType = PointerEventType.Move,
                position = pointer,
                buttons = PointerButtons(isPrimaryPressed = true),
            )
            scene.sendPointerEvent(
                eventType = PointerEventType.Release,
                position = pointer,
                buttons = PointerButtons(),
                button = PointerButton.Primary,
            )
            scene.renderFrame(2_000_000_000L)

            assertTrue(nativeDrags >= 1, "应先尝试原生窗口拖动")
            assertEquals(listOf(Offset(15f, 5f)), deltas, "原生拖动不可用时应回退到 dragWindowBy")
        } finally {
            scene.close()
        }
    }
}
