package team.bjtuss.bjtuselfservice.shared.system

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.jetbrains.JBR
import com.jetbrains.WindowDecorations
import com.sun.jna.Library
import com.sun.jna.Native
import org.jetbrains.skiko.SkiaLayer
import team.bjtuss.bjtuselfservice.shared.feature.theme.relativeLuminance
import java.awt.Component
import java.awt.Container
import java.awt.Frame
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.util.Collections
import java.util.IdentityHashMap
import javax.swing.JFrame
import javax.swing.JRootPane
import javax.swing.SwingUtilities
import java.awt.Color as AwtColor

/**
 * 桌面窗口的原生外观接线：
 *
 * - 注册主窗口，把 Compose 主题的 `pageCanvas` 同步到 AWT 窗口、contentPane、
 *   rootPane、SkiaLayer 及其内部重量级 Canvas/所有子 Component；
 * - Windows 通过 JBR `Window$WindowDecorations` 接管自定义标题栏，并同步 DWM 边框/深色属性；
 * - macOS 通过 `JRootPane` 的三个 `apple.awt.*` client property 启用全窗口内容与透明标题栏，
 *   双击顶部空白时用 [toggleMacZoom] 走 AppKit 原生缩放（不进入全屏空间）。
 *
 * 所有原生调用都允许失败：失败时回退系统标题栏，不出现双标题栏。
 *
 * 关键约束：这些操作会改 AWT 背景、触发重绘并调用 DWM，不能在每次 Compose
 * 重组时重跑。这里按「窗口 + 颜色」记账，只有主题色真正变化（或窗口第一次
 * 真正显示、句柄可用）时才应用一次；窗口缩放期间不做任何多余的原生重绘。
 */
object DesktopWindowAppearance {
    private val windows: MutableSet<Window> =
        Collections.synchronizedSet(Collections.newSetFromMap(IdentityHashMap()))

    private val jbrTitleBars: MutableMap<Window, JbrTitleBar> =
        Collections.synchronizedMap(IdentityHashMap())

    /** 已经成功同步过背景（以及 Windows 下的 DWM 属性）的窗口与颜色。 */
    private val appliedBackgrounds: MutableMap<Window, Color> =
        Collections.synchronizedMap(IdentityHashMap())

    /** 窗口从隐藏变为显示时补一次同步：此时 AWT peer / DWM 句柄才真正可用。 */
    private val shownHooks: MutableMap<Window, ComponentAdapter> =
        Collections.synchronizedMap(IdentityHashMap())

    @Volatile
    private var lastBackground: Color? = null

    /** 在 App 组合之前调用：登记窗口并应用 macOS 原生透明标题栏。 */
    fun prepare(window: Window): Boolean {
        windows.add(window)
        appliedBackgrounds.remove(window)
        if (isWindows()) {
            val existing = shownHooks[window]
            if (existing == null) {
                val hook = object : ComponentAdapter() {
                    override fun componentShown(e: ComponentEvent) {
                        refresh(window)
                    }
                }
                shownHooks[window] = hook
                window.addComponentListener(hook)
            }
        }
        lastBackground?.let { background ->
            runOnEdt { applyWindow(window, background) }
        }
        if (!isMac() || window !is JFrame) return false
        return runCatching { applyMacWindowChrome(window.rootPane) }.getOrDefault(false)
    }

    /**
     * 在窗口显示之前调用（Windows）：JBR 接管 32.dp 自定义标题栏。
     * macOS 已在 [prepare] 完成，返回 true。
     */
    fun installNativeTitleBar(window: Window, dark: Boolean): Boolean {
        if (isMac()) return window is JFrame
        if (!isWindows() || window !is Frame) return false
        val titleBar = runCatching { JbrTitleBar.install(window, dark) }.getOrNull() ?: return false
        jbrTitleBars[window] = titleBar
        lastBackground?.let { background ->
            runOnEdt { applyWindow(window, background) }
        }
        return true
    }

    /** 强制重新同步一个窗口：窗口首次真正显示后调用。 */
    fun refresh(window: Window) {
        val background = lastBackground ?: return
        runOnEdt { applyWindow(window, background) }
    }

    /**
     * 双击标题条时的最大化/还原。拖动本身由 Compose 的 `desktopTitleBarDrag` 直接移动窗口：
     * Compose 的 SkiaLayer 是重量级子窗口，它在标题条上先吃掉客户区鼠标消息，JBR 的
     * 原生命中测试拿不到 `HTCAPTION`；直接 `WM_NCLBUTTONDOWN` 又会因为鼠标捕获在 Canvas
     * 上而卡住原生移动循环。这里只保留确定性的最大化切换，拖动走 `window.setLocation`。
     */
    fun toggleMaximize(window: Window) {
        val handle = windowHandleOf(window) ?: return
        runCatching {
            if (User32Api.INSTANCE.IsZoomed(handle)) {
                User32Api.INSTANCE.ShowWindow(handle, SW_RESTORE)
            } else {
                User32Api.INSTANCE.ShowWindow(handle, SW_MAXIMIZE)
            }
        }
    }

    /**
     * macOS 双击窗口顶部空白时的原生缩放（AppKit `zoom:`）。
     *
     * AWT 把 `Frame.MAXIMIZED_BOTH` 映射到 `NSWindow zoom:`：只在浮动与「系统最大窗口
     * 区域」之间切换，不进入独立的全屏桌面空间（`WindowPlacement.Fullscreen`）。
     * 其它 extended state 位（如最小化）原样保留。只在 macOS 上生效。
     */
    fun toggleMacZoom(window: Window) {
        if (!isMac()) return
        val frame = window as? Frame ?: return
        runOnEdt {
            frame.extendedState = macZoomExtendedState(frame.extendedState)
        }
    }

    /** 纯状态变换，便于在非 macOS 测试机上验证「绝不进入全屏」的边界。 */
    internal fun macZoomExtendedState(current: Int): Int =
        if (current and Frame.MAXIMIZED_BOTH == Frame.MAXIMIZED_BOTH) {
            current and Frame.MAXIMIZED_BOTH.inv()
        } else {
            current or Frame.MAXIMIZED_BOTH
        }

    private fun windowHandleOf(window: Window): Long? {
        val handle = (window as? androidx.compose.ui.awt.ComposeWindow)?.windowHandle ?: return null
        return handle.takeIf { it != 0L }
    }

    fun unregister(window: Window) {
        windows.remove(window)
        jbrTitleBars.remove(window)
        appliedBackgrounds.remove(window)
        shownHooks.remove(window)?.let(window::removeComponentListener)
    }

    /**
     * macOS 原生全屏：窗口边界与屏幕边界完全重合（菜单栏与程序坞被隐藏）。
     * 普通「缩放」只铺满可见区域，y 仍大于 0，不会被误判。Windows 没有这种全屏语义，恒为 false。
     */
    fun isFullscreen(window: Window): Boolean {
        if (!isMac()) return false
        val graphics = window.graphicsConfiguration ?: return false
        val screen = graphics.bounds
        val bounds = window.bounds
        return bounds.x == screen.x && bounds.y == screen.y &&
            bounds.width == screen.width && bounds.height == screen.height
    }

    /** 由 `ApplyPlatformSystemBarAppearance(pageCanvas)` 在主题变化时调用。 */
    fun apply(background: Color) {
        lastBackground = background
        val snapshot = synchronized(windows) { windows.toList() }
        // 颜色没变且每个窗口都已同步过：直接返回，避免重组时反复设置 AWT 背景/DWM。
        val pending = snapshot.filter { appliedBackgrounds[it] != background }
        if (pending.isEmpty()) return
        val task = {
            for (window in pending) applyWindow(window, background)
        }
        if (SwingUtilities.isEventDispatchThread()) task() else SwingUtilities.invokeLater(task)
    }

    private fun applyWindow(window: Window, background: Color) {
        applyToWindow(window, background)
        val dark = background.relativeLuminance() < 0.18
        jbrTitleBars[window]?.setDark(dark)
        if (isWindows()) {
            if (!applyWindowsDwmIfPossible(window, dark, background.toAwtColor())) {
                // AWT peer 还没创建：不要记账，等 componentShown/下一次 apply 再补。
                appliedBackgrounds.remove(window)
                return
            }
        }
        appliedBackgrounds[window] = background
    }

    private fun runOnEdt(block: () -> Unit) {
        if (SwingUtilities.isEventDispatchThread()) block() else SwingUtilities.invokeLater(block)
    }

    private fun applyToWindow(window: Window, background: Color) {
        val awt = background.toAwtColor()
        window.background = awt
        val root = window as? javax.swing.RootPaneContainer
        root?.contentPane?.background = awt
        root?.rootPane?.background = awt
        val content = root?.contentPane ?: return
        findSkiaLayer(content)?.setBackground(awt)
        applyBackgroundRecursively(content, awt)
    }

    /** 递归覆盖重量级 Canvas（HardwareLayer）及其所有子 Component，避免 Swapchain 间隙露白。 */
    private fun applyBackgroundRecursively(component: Component, color: AwtColor) {
        component.background = color
        if (component is Container) {
            for (child in component.components) applyBackgroundRecursively(child, color)
        }
    }

    private fun findSkiaLayer(component: Component): SkiaLayer? {
        if (component is SkiaLayer) return component
        if (component is Container) {
            for (child in component.components) {
                findSkiaLayer(child)?.let { return it }
            }
        }
        return null
    }

    /** 返回 true 表示三个透明的 macOS client property 已写入。 */
    internal fun applyMacWindowChrome(rootPane: JRootPane): Boolean {
        rootPane.putClientProperty("apple.awt.fullWindowContent", true)
        rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
        rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
        return true
    }

    internal fun Color.toAwtColor(): AwtColor = AwtColor(
        (red * 255f).toInt().coerceIn(0, 255),
        (green * 255f).toInt().coerceIn(0, 255),
        (blue * 255f).toInt().coerceIn(0, 255),
        (alpha * 255f).toInt().coerceIn(0, 255),
    )

    private fun isWindows(): Boolean =
        System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

    private fun isMac(): Boolean =
        System.getProperty("os.name").startsWith("Mac", ignoreCase = true)

    // ---------------------------------------------------------------------------------------
    // Windows DWM
    // ---------------------------------------------------------------------------------------

    /**
     * 返回 false 表示窗口还没有可用的原生句柄（AWT peer 未创建），调用方不要记账。
     * 非 ComposeWindow（测试/探针）没有可同步的 DWM 属性，视为成功。
     */
    private fun applyWindowsDwmIfPossible(window: Window, dark: Boolean, background: AwtColor): Boolean {
        val composeWindow = window as? androidx.compose.ui.awt.ComposeWindow ?: return true
        val handle = composeWindow.windowHandle
        if (handle == 0L) return false
        setIntAttribute(handle, DWMWA_USE_IMMERSIVE_DARK_MODE, if (dark) 1 else 0)
        setColorAttribute(handle, DWMWA_BORDER_COLOR, background)
        setColorAttribute(handle, DWMWA_CAPTION_COLOR, background)
        setIntAttribute(handle, DWMWA_TEXT_COLOR, if (dark) 0xFFFFFF else 0x000000)
        setIntAttribute(handle, DWMWA_WINDOW_CORNER_PREFERENCE, DWMWCP_ROUND)
        return true
    }

    private fun setIntAttribute(handle: Long, attribute: Int, value: Int) {
        runCatching {
            Dwmapi.INSTANCE.DwmSetWindowAttribute(handle, attribute, intArrayOf(value), Int.SIZE_BYTES)
        }
    }

    private fun setColorAttribute(handle: Long, attribute: Int, color: AwtColor) {
        val colorRef = color.red or (color.green shl 8) or (color.blue shl 16)
        setIntAttribute(handle, attribute, colorRef)
    }

    private interface Dwmapi : Library {
        fun DwmSetWindowAttribute(
            hwnd: Long,
            attribute: Int,
            pvAttribute: IntArray,
            cbAttribute: Int,
        ): Int

        companion object {
            val INSTANCE: Dwmapi by lazy { Native.load("Dwmapi", Dwmapi::class.java) }
        }
    }

    /** 只用 jna（不用 jna-platform）：把标题条拖拽交还给 Win32 的非客户区处理。 */
    private interface User32Api : Library {
        fun IsZoomed(hwnd: Long): Boolean
        fun ShowWindow(hwnd: Long, cmd: Int): Boolean

        companion object {
            val INSTANCE: User32Api by lazy { Native.load("user32", User32Api::class.java) }
        }
    }

    private const val DWMWA_USE_IMMERSIVE_DARK_MODE = 20
    private const val DWMWA_WINDOW_CORNER_PREFERENCE = 33
    private const val DWMWA_BORDER_COLOR = 34
    private const val DWMWA_CAPTION_COLOR = 35
    private const val DWMWA_TEXT_COLOR = 36
    private const val DWMWCP_ROUND = 2

    private const val SW_MAXIMIZE = 3
    private const val SW_RESTORE = 9

    // ---------------------------------------------------------------------------------------
    // JBR custom title bar
    // ---------------------------------------------------------------------------------------

    /**
     * JBR 官方 API 的薄包装。
     *
     * 用 `com.jetbrains.JBR` 而不是反射 `java.awt.Window$WindowDecorations`：
     * 后者需要 `--add-opens java.desktop/java.awt=ALL-UNNAMED`，而 jpackage 生成的启动器
     * 不会带这个参数；官方 API 在非 JBR 运行时返回 null，天然可以回退。
     */
    private class JbrTitleBar(
        private val titleBar: WindowDecorations.CustomTitleBar,
    ) {
        private var dark: Boolean? = null

        fun setDark(dark: Boolean) {
            if (this.dark == dark) return
            titleBar.putProperty("controls.dark", dark)
            this.dark = dark
        }

        companion object {
            private const val HEIGHT_DP = 32f

            fun install(frame: Frame, dark: Boolean): JbrTitleBar? {
                if (!JBR.isWindowDecorationsSupported()) return null
                val decorations = JBR.getWindowDecorations() ?: return null
                val titleBar = decorations.createCustomTitleBar() ?: return null
                // JBR 的 setHeight 用的是「用户空间」单位（与 AWT 逻辑像素 1:1），
                // 不要乘 DPI 缩放。实测 JBR 21.0.11（150% 缩放）：
                // setHeight(32) → 关闭按钮红底 31 逻辑像素高，与原生 DWM 的 28 接近；
                // setHeight(48) → 47 逻辑像素高，等于把按钮放大一倍，会向下压住顶栏胶囊。
                titleBar.setHeight(HEIGHT_DP)
                titleBar.putProperty("controls.dark", dark)
                decorations.setCustomTitleBar(frame, titleBar)
                return JbrTitleBar(titleBar).also { it.dark = dark }
            }
        }
    }
}
