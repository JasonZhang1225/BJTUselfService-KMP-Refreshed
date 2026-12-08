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
     * 最大化/还原。macOS 保持 null，交给系统原生标题栏。
     */
    var dragWindowBy: ((Float, Float) -> Unit)? = null
    var toggleMaximize: (() -> Unit)? = null
}

/**
 * 标题条拖拽：可拖动区（Windows 宽/窄、登录页）用。
 * 双击在 500 ms 内、位移不超过 8 dp 时切换最大化/还原。
 */
@Composable
internal fun Modifier.desktopTitleBarDrag(chrome: DesktopWindowChromeState): Modifier {
    if (chrome.dragWindowBy == null) return this
    val dpi = LocalDensity.current.density
    return pointerInput(chrome, dpi) {
        var lastDownAt: TimeSource.Monotonic.ValueTimeMark? = null
        var lastDown = Offset.Zero
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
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
                val screen = pointerScreenPosition(event)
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
 * 页面顶栏交互内容需要额外让出的高度。
 *
 * 只在 macOS 宽屏且原生透明标题栏生效时为 32.dp：页面画布仍从 y=0 开始，
 * 但标题/同步胶囊必须落在原生标题栏拖拽区下方，否则点击会被窗口拖拽吞掉。
 * Windows 宽屏由侧栏和主内容区各自消费 32.dp，不经过这个 local。
 */
internal val LocalDesktopPageTopInset = staticCompositionLocalOf { 0.dp }

internal data class DesktopWindowChromeMetrics(
    /** 独立占位的标题栏行高度；宽屏为 0（由侧栏/页面各自消费 [sidebarTopInset]/[pageTopInset]）。 */
    val titleBarRowHeight: Dp = 0.dp,
    /** 宽屏侧栏顶部为红黄绿灯/原生拖拽区预留的高度。 */
    val sidebarTopInset: Dp = 0.dp,
    /** 宽屏主内容顶栏交互内容需要下移的高度。 */
    val pageTopInset: Dp = 0.dp,
    /** macOS 窄屏标题栏是否居中显示应用名。 */
    val showBrandInTitleBar: Boolean = false,
)

private val DesktopTitleBarHeight = 32.dp
private val MacTitleBarHeight = 28.dp
private val MacTrafficLightInset = 32.dp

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
            val inset = if (chrome.fullscreen) 0.dp else MacTrafficLightInset
            DesktopWindowChromeMetrics(sidebarTopInset = inset, pageTopInset = inset)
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
    val dragModifier = if (platform.isWindows) Modifier.desktopTitleBarDrag(chrome) else Modifier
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
