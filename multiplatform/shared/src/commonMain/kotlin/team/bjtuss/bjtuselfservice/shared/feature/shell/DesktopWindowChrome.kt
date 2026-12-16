package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.WindowClass
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas

/**
 * 桌面窗口原生标题栏的运行时状态，由 Windows/macOS 宿主提供。
 *
 * [nativeTitleBarActive] 只有在 JBR `CustomTitleBar` 成功接管，或 macOS
 * `apple.awt.fullWindowContent`/`transparentTitleBar` 成功应用后才为 true。
 * 失败时所有桌面标题栏避让归零，继续使用系统原生标题栏，不出现“双标题栏”。
 */
@Stable
class DesktopWindowChromeState {
    var nativeTitleBarActive by mutableStateOf(false)
    var fullscreen by mutableStateOf(false)

    /**
     * Windows：Compose 的重量级画布会先吃掉标题条上的客户区鼠标消息，JBR 原生标题栏
     * 因此收不到 `WM_NCHITTEST → HTCAPTION`，原生拖动/双击失效。这里由 Windows 宿主
     * 注入拖动与最大化动作：拖动用 `window.setLocation`（JBR 的 caption 按钮与悬停
     * Snap Layouts 仍由系统原生处理；拖到屏幕边缘的 Aero Snap 不再支持），双击切换
     * 最大化/还原。
     *
     * macOS：全窗口内容下标题条是一条透明拖拽带，Compose 内容盖在它上面时原生拖动与
     * 双击缩放都不可靠。macOS 宿主同样注入一套动作，双击在浮动与 `Frame.MAXIMIZED_BOTH`
     * （AppKit `zoom:`，不是独立全屏空间）之间切换。
     */
    var dragWindowBy: ((Float, Float) -> Unit)? by mutableStateOf(null)
    var toggleMaximize: (() -> Unit)? by mutableStateOf(null)

    /**
     * 优先使用的原生窗口拖动入口（macOS：`NSWindow.performWindowDragWithEvent:`）。
     *
     * 返回 true 表示系统已接管本次拖动，Compose 不再调用 [dragWindowBy] 手动改窗口位置；
     * 返回 false 或为 null 时自动回退到 [dragWindowBy]。
     */
    var startNativeWindowDrag: (() -> Boolean)? by mutableStateOf(null)

    /**
     * 拖拽时的屏幕指针位置（可选，优先于 AWT 事件坐标）。
     *
     * macOS 的 Skiko 把鼠标拖拽转成 Compose `Move` 时，`nativeEvent` 可能为空，
     * [pointerScreenPosition] 因此拿不到 AWT 的 `locationOnScreen`；macOS 宿主注入
     * `MouseInfo.getPointerInfo().location`，始终返回当前物理指针位置。Windows 不需要，
     * 保持 null，继续使用 AWT 事件自带的屏幕坐标。
     */
    var pointerScreenPositionFallback: (() -> Offset?)? by mutableStateOf(null)
}

/**
 * 标题条拖拽：可拖动区（Windows 宽/窄、macOS 宽/窄与登录页）用。
 * 双击在 500 ms 内、位移不超过 8 dp 时切换最大化/还原。
 *
 * 按钮、输入框等子组件会先消费按下事件；这里看到 `down.isConsumed` 就直接放行，
 * 绝不把顶栏按钮的点击/双击误判成窗口拖拽。macOS 的红黄绿灯区域由
 * [ignoreStartWidth] 让开（交通灯是原生按钮，宽度约 80.dp）；[primaryButtonOnly]
 * 保证右键菜单和辅助键不会拖动窗口。
 */
@Composable
internal fun Modifier.desktopTitleBarDrag(
    chrome: DesktopWindowChromeState,
    ignoreStartWidth: Dp = 0.dp,
    primaryButtonOnly: Boolean = false,
): Modifier {
    if ((chrome.dragWindowBy == null && chrome.startNativeWindowDrag == null) || chrome.fullscreen) return this
    val dpi = LocalDensity.current.density
    val ignoreStartPx = with(LocalDensity.current) { ignoreStartWidth.toPx() }
    val nativeDragThresholdPx = 3f * dpi
    return pointerInput(chrome, dpi, ignoreStartPx, primaryButtonOnly) {
        var lastDownAt: TimeSource.Monotonic.ValueTimeMark? = null
        var lastDown = Offset.Zero
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // 子组件（顶栏按钮、搜索框等）已经接管这次按下：不拖动、不双击、不消费。
            if (down.isConsumed) return@awaitEachGesture
            if (primaryButtonOnly && !currentEvent.buttons.isPrimaryPressed) {
                return@awaitEachGesture
            }
            if (ignoreStartPx > 0f && down.position.x < ignoreStartPx) {
                return@awaitEachGesture
            }
            val now = TimeSource.Monotonic.markNow()
            val previousDownAt = lastDownAt
            val doubleClick = previousDownAt != null && now - previousDownAt <= 500.milliseconds &&
                (down.position - lastDown).getDistance() <= 8f * dpi
            if (doubleClick) {
                lastDownAt = null
                down.consume()
                chrome.toggleMaximize?.invoke()
                waitForUpOrCancellation()
                return@awaitEachGesture
            }
            lastDownAt = now
            lastDown = down.position
            var lastScreen: Offset? = null
            down.consume()
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    change.consume()
                    break
                }
                val startNativeDrag = chrome.startNativeWindowDrag
                if (
                    startNativeDrag != null &&
                    (change.position - down.position).getDistance() >= nativeDragThresholdPx &&
                    startNativeDrag.invoke()
                ) {
                    // 拖动已移交系统 WindowServer，清掉双击窗口避免松手后单击误缩放。
                    lastDownAt = null
                    change.consume()
                    break
                }
                // macOS 优先用宿主提供的 MouseInfo 坐标：Skiko 的拖拽 Move 事件
                // 可能不带 AWT 原生事件，而 MouseInfo 始终是当前物理指针位置。
                val screen = chrome.pointerScreenPositionFallback?.invoke() ?: pointerScreenPosition(event)
                if (screen != null) {
                    val previous = lastScreen
                    if (previous != null) {
                        val delta = screen - previous
                        if (delta != Offset.Zero) {
                            chrome.dragWindowBy?.invoke(delta.x, delta.y)
                        }
                    }
                    lastScreen = screen
                }
                change.consume()
            }
        }
    }
}

val LocalDesktopWindowChromeState = staticCompositionLocalOf { DesktopWindowChromeState() }

/**
 * 宽屏主内容顶栏需要相对窗口顶边额外下移的高度。
 *
 * - Windows 宽屏：32.dp，给原生 caption 按钮留位；侧栏另消费同样的 32.dp。
 * - macOS 宽屏：仅 6.dp 呼吸边距。红黄绿灯只压在左侧侧栏上，右侧主内容不再为
 *   整条原生标题栏留出一大块空白；标题与右上角操作按钮落在窗口顶部约 58.dp 高的
 *   统一工具栏带内（52.dp 内容行 + 6.dp 顶边距）。
 */
internal val LocalDesktopPageTopInset = staticCompositionLocalOf { 0.dp }

internal data class DesktopWindowChromeMetrics(
    /** 独立占位的标题栏行高度；宽屏为 0（由侧栏/页面各自消费 [sidebarTopInset]/[pageTopInset]）。 */
    val titleBarRowHeight: Dp = 0.dp,
    /** 宽屏侧栏顶部为红黄绿灯/原生拖拽区预留的高度。 */
    val sidebarTopInset: Dp = 0.dp,
    /** 宽屏主内容顶栏相对窗口顶边下移的高度。 */
    val pageTopInset: Dp = 0.dp,
    /** macOS 窄屏标题栏是否居中显示应用名。 */
    val showBrandInTitleBar: Boolean = false,
)

private val DesktopTitleBarHeight = 32.dp
internal val MacTitleBarHeight = 28.dp
private val MacTrafficLightInset = 32.dp

/** macOS 宽屏主内容顶栏与窗口顶边的呼吸间距；与 52.dp 顶栏合成统一顶部工具栏带。 */
internal val MacPageToolbarTopInset = 6.dp

/** macOS 红黄绿灯占用的左上角宽度；Compose 自绘拖拽区从这里之后开始。 */
internal val MacTrafficLightsDragExclusion = 80.dp

internal fun desktopWindowChromeMetrics(
    platform: PlatformInfo,
    windowClass: WindowClass,
    chrome: DesktopWindowChromeState,
    showBrand: Boolean,
): DesktopWindowChromeMetrics {
    if (!chrome.nativeTitleBarActive) return DesktopWindowChromeMetrics()
    val macDesktop = platform.family == PlatformFamily.MacOS && !platform.isWindows
    return when {
        platform.isWindows -> if (windowClass == WindowClass.Expanded) {
            DesktopWindowChromeMetrics(
                sidebarTopInset = DesktopTitleBarHeight,
                pageTopInset = DesktopTitleBarHeight,
            )
        } else {
            DesktopWindowChromeMetrics(titleBarRowHeight = DesktopTitleBarHeight)
        }

        macDesktop -> if (windowClass == WindowClass.Expanded) {
            // 原生全屏时红绿灯和标题条一起消失，两种留白都收回 0。
            DesktopWindowChromeMetrics(
                sidebarTopInset = if (chrome.fullscreen) 0.dp else MacTrafficLightInset,
                pageTopInset = if (chrome.fullscreen) 0.dp else MacPageToolbarTopInset,
            )
        } else {
            DesktopWindowChromeMetrics(
                titleBarRowHeight = MacTitleBarHeight,
                showBrandInTitleBar = showBrand,
            )
        }

        else -> DesktopWindowChromeMetrics()
    }
}

/**
 * 登录页专用：登录页没有侧栏，Windows 宽屏也需要一条透明标题栏行来避开原生按钮。
 * macOS 宽屏为 0，红黄绿灯直接压在登录背景上；macOS 窄屏为 28.dp。
 */
internal fun desktopWindowLoginTitleBarHeight(
    platform: PlatformInfo,
    windowClass: WindowClass,
    chrome: DesktopWindowChromeState,
): Dp {
    if (!chrome.nativeTitleBarActive) return 0.dp
    if (platform.isWindows) return DesktopTitleBarHeight
    val macDesktop = platform.family == PlatformFamily.MacOS && !platform.isWindows
    if (!macDesktop) return 0.dp
    return if (windowClass == WindowClass.Expanded) 0.dp else MacTitleBarHeight
}

/**
 * 桌面标题栏的视觉部分。
 *
 * - Windows：宽屏不调用（侧栏/内容各自避让），窄屏是一条 32.dp 空白页色条，
 *   右上角原生 caption buttons 由 JBR 画在它上面；
 * - macOS 宽屏：不调用，红黄绿灯压在侧栏顶部，页面顶栏自己避让；
 * - macOS 窄屏：28.dp 居中显示 `交大自由行 KMP`，左侧不放可点击控件；
 * - 登录页：透明行，只占位，不显示应用名，避免与登录正文重复。
 */
@Composable
internal fun PlatformWindowTitleBar(
    platform: PlatformInfo,
    windowClass: WindowClass,
    chrome: DesktopWindowChromeState,
    showBrand: Boolean = false,
    isLogin: Boolean = false,
    transparent: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val metrics = if (isLogin) {
        DesktopWindowChromeMetrics(
            titleBarRowHeight = desktopWindowLoginTitleBarHeight(platform, windowClass, chrome),
        )
    } else {
        desktopWindowChromeMetrics(platform, windowClass, chrome, showBrand)
    }
    val height = metrics.titleBarRowHeight
    if (height <= 0.dp) return
    val macDesktop = platform.family == PlatformFamily.MacOS && !platform.isWindows
    // Windows 窄屏的整条 32.dp 都是拖拽条；macOS 窄屏让开左侧红黄绿灯后，
    // 标题行其余空白与居中应用名都参与窗口拖动和双击缩放。
    val dragModifier = when {
        platform.isWindows -> Modifier.desktopTitleBarDrag(chrome)
        macDesktop -> Modifier.desktopTitleBarDrag(
            chrome,
            ignoreStartWidth = MacTrafficLightsDragExclusion,
            primaryButtonOnly = true,
        )
        else -> Modifier
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(
                if (transparent) Color.Transparent else MaterialTheme.colorScheme.pageCanvas,
            )
            .then(dragModifier),
        contentAlignment = Alignment.Center,
    ) {
        if (!isLogin && macDesktop && metrics.showBrandInTitleBar) {
            Text(
                text = "交大自由行 KMP",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}
