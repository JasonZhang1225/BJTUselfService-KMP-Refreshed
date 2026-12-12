package team.bjtuss.bjtuselfservice.shared.system

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import com.jetbrains.JBR
import com.jetbrains.WindowDecorations
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Structure
import org.jetbrains.skiko.GraphicsApi
import org.jetbrains.skiko.SkiaLayer
import team.bjtuss.bjtuselfservice.shared.WindowMaterialSupport
import team.bjtuss.bjtuselfservice.shared.feature.theme.relativeLuminance
import java.awt.Component
import java.awt.Container
import java.awt.Frame
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.util.Collections
import java.util.IdentityHashMap
import javax.swing.JComponent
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
 * 桌面原生窗口材质（macOS 侧边栏模糊 / Windows 11 云母）也在这里接管：
 * 只调整已创建窗口的 AppKit/DWM 属性与 Skia 透明清屏，不重建窗口、不改 Window 装饰位。
 * 材质失败或渲染后端回退时自动回到纯色侧栏，`materialActive` 是侧栏是否改用材质配色的唯一依据。
 *
 * 平台差异（实测结论，改动前务必先读）：
 * - macOS 的 CAMetalLayer 支持逐像素 alpha，装饰窗口也能透明，侧栏能真正透出 NSVisualEffectView；
 * - Windows 的 AWT 拒绝给装饰窗口开逐像素透明（setBackground(alpha<255) 抛
 *   IllegalComponentStateException: The frame is decorated），Skia 的透明像素只会露出 AWT
 *   自己的不透明后备缓冲（实测为白底）。所以 Windows 只把云母写进 DWM，Compose 表面保持实色，
 *   侧栏用主题色遮罩表达材质；若强行打开透明表面，侧栏会变成刺眼的白色。
 *
 * 所有原生调用都允许失败：失败时回退系统标题栏/纯色背景，不出现双标题栏或黑块。
 *
 * 关键约束：这些操作会改 AWT 背景、触发重绘并调用 DWM，不能在每次 Compose
 * 重组时重跑。这里按「窗口 + 颜色 + 材质状态」记账，只有主题色或开关真正变化
 * （或窗口第一次真正显示、句柄可用）时才应用一次；窗口缩放期间不做任何多余的原生重绘。
 */
object DesktopWindowAppearance {
    private val windows: MutableSet<Window> =
        Collections.synchronizedSet(Collections.newSetFromMap(IdentityHashMap()))

    private val jbrTitleBars: MutableMap<Window, JbrTitleBar> =
        Collections.synchronizedMap(IdentityHashMap())

    /** 已经成功同步过的窗口状态；颜色、材质开关、深浅色任一变化才重新应用。 */
    private val appliedStates: MutableMap<Window, AppliedState> =
        Collections.synchronizedMap(IdentityHashMap())

    /** 窗口从隐藏变为显示时补一次同步：此时 AWT peer / DWM 句柄才真正可用。 */
    private val shownHooks: MutableMap<Window, ComponentAdapter> =
        Collections.synchronizedMap(IdentityHashMap())

    /** 已注册原生材质（NSVisualEffectView / Mica backdrop）的窗口。 */
    private val nativeMaterialWindows: MutableSet<Window> =
        Collections.synchronizedSet(Collections.newSetFromMap(IdentityHashMap()))

    /** 已在 SkiaLayer 渲染后端变化时重新评估材质的窗口。 */
    private val rendererHooks: MutableSet<Window> =
        Collections.synchronizedSet(Collections.newSetFromMap(IdentityHashMap()))

    @Volatile
    private var lastBackground: Color? = null

    @Volatile
    private var lastMaterialRequested: Boolean = false

    private val materialActiveState = mutableStateOf(false)

    private val macMaterialBridge: MacWindowMaterialBridge? by lazy {
        if (DesktopWindowMaterialRuntime.isMac()) MacWindowMaterialBridge.loadOrNull() else null
    }

    /**
     * 原生材质是否已经真实生效（仅桌面端会为 true）。
     * 侧栏用它决定材质配色或实色回退，因此必须反映「渲染后端 + 原生调用都成功」。
     * Windows 上它表示 DWM 云母属性已写入（客户区仍是实色，原因见对象注释）。
     */
    val materialActive: Boolean get() = materialActiveState.value

    /** 在 App 组合之前调用：登记窗口并应用 macOS 原生透明标题栏。 */
    fun prepare(window: Window): Boolean {
        windows.add(window)
        appliedStates.remove(window)
        registerShownHook(window)
        if (DesktopWindowMaterialRuntime.supportsNativeMaterial) prepareTransparentSurface(window)
        lastBackground?.let { background ->
            runOnEdt { applyWindow(window, background, lastMaterialRequested) }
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
            runOnEdt { applyWindow(window, background, lastMaterialRequested) }
        }
        return true
    }

    /** 强制重新同步一个窗口：窗口首次真正显示或渲染后端变化后调用。 */
    fun refresh(window: Window) {
        val background = lastBackground ?: return
        runOnEdt {
            appliedStates.remove(window)
            applyWindow(window, background, lastMaterialRequested)
        }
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

    /**
     * macOS 原生窗口拖动：委托给 AppKit `NSWindow.performWindowDragWithEvent:`，
     * 避免 AWT `window.setLocation` 增量更新与原生标题栏拖动打架导致窗口跳动。
     */
    fun startMacWindowDrag(window: Window): Boolean {
        if (!isMac()) return false
        val handle = windowHandleOf(window) ?: return false
        val bridge = macMaterialBridge ?: return false
        return runCatching { bridge.bjtuStartWindowDrag(handle) == 1 }.getOrDefault(false)
    }

    private fun windowHandleOf(window: Window): Long? {
        val handle = (window as? androidx.compose.ui.awt.ComposeWindow)?.windowHandle ?: return null
        return handle.takeIf { it != 0L }
    }

    fun unregister(window: Window) {
        windows.remove(window)
        jbrTitleBars.remove(window)
        appliedStates.remove(window)
        nativeMaterialWindows.remove(window)
        rendererHooks.remove(window)
        shownHooks.remove(window)?.let(window::removeComponentListener)
        refreshMaterialState()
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

    /**
     * 由 `ApplyPlatformSystemBarAppearance(pageCanvas, windowMaterialEnabled)` 在主题/开关变化时调用。
     *
     * @return 原生材质此刻是否生效；侧栏据此决定透明遮罩或实色回退。
     */
    fun apply(background: Color, windowMaterialRequested: Boolean): Boolean {
        // 必须先读一次状态再返回：调用方在组合中读取返回值，只有真正读到
        // materialActiveState 才会在原生材质稍后就绪（窗口登记/句柄可用/后端确定）时触发重组，
        // 否则首帧返回 false 后侧栏会一直停在实色。
        val activeBefore = materialActiveState.value
        lastBackground = background
        lastMaterialRequested = windowMaterialRequested
        val snapshot = synchronized(windows) { windows.toList() }
        if (snapshot.isEmpty()) return activeBefore
        // 颜色、材质开关都没变且每个窗口都已同步过：直接返回，避免重组时反复设置 AWT 背景/DWM。
        val targets = snapshot.filter { needsApply(it, background, windowMaterialRequested) }
        if (targets.isEmpty()) return materialActiveState.value
        val task = {
            for (window in targets) applyWindow(window, background, windowMaterialRequested)
        }
        if (SwingUtilities.isEventDispatchThread()) task() else SwingUtilities.invokeLater(task)
        return materialActiveState.value
    }

    private fun needsApply(window: Window, background: Color, materialRequested: Boolean): Boolean {
        val state = appliedStates[window] ?: return true
        return state.background != background || state.materialRequested != materialRequested ||
            state.dark != isDark(background)
    }

    private fun applyWindow(window: Window, background: Color, materialRequested: Boolean) {
        val dark = isDark(background)
        val materialActive = resolveNativeMaterial(window, background, dark, materialRequested)
        // 逐像素透明只在 macOS/Metal 上可用；Windows 的装饰窗口被 AWT 禁止透明，
        // 打开透明表面只会露出白色后备缓冲，所以 Windows 保持实色表面（详见对象注释）。
        val transparentSurfaces = materialActive &&
            DesktopWindowMaterialRuntime.support == WindowMaterialSupport.MACOS_VIBRANCY
        applySurfaces(window, background, transparentSurfaces)
        jbrTitleBars[window]?.setDark(dark)
        if (isWindows()) {
            if (!applyWindowsDwmIfPossible(window, dark, background.toAwtColor(), materialActive)) {
                // AWT peer 还没创建：不要记账，等 componentShown/下一次 apply 再补。
                appliedStates.remove(window)
                refreshMaterialState()
                return
            }
        }
        appliedStates[window] = AppliedState(background, materialRequested, dark, materialActive)
        refreshMaterialState()
    }

    private fun refreshMaterialState() {
        val active = synchronized(appliedStates) { appliedStates.values.any { it.materialActive } }
        if (materialActiveState.value != active) materialActiveState.value = active
    }

    // ---------------------------------------------------------------------------------------
    // 原生窗口材质
    // ---------------------------------------------------------------------------------------

    private fun prepareTransparentSurface(window: Window) {
        val content = (window as? javax.swing.RootPaneContainer)?.contentPane ?: return
        val layer = findSkiaLayer(content)
        // 必须在 Skia 首次初始化 Metal 设备前打开；此时窗口尚未显示。
        // Windows 不开透明表面：装饰窗口的客户区后面是 AWT 的不透明后备缓冲（白底）。
        if (DesktopWindowMaterialRuntime.support == WindowMaterialSupport.MACOS_VIBRANCY &&
            layer != null && !layer.transparency
        ) {
            layer.transparency = true
            layer.setBackground(TRANSPARENT)
        }
        if (rendererHooks.add(window)) {
            layer?.onStateChanged(SkiaLayer.PropertyKind.Renderer) { refresh(window) }
        }
    }

    private fun resolveNativeMaterial(
        window: Window,
        background: Color,
        dark: Boolean,
        requested: Boolean,
    ): Boolean {
        if (!requested) {
            disableNativeMaterial(window, background)
            return false
        }
        val runtime = DesktopWindowMaterialRuntime
        if (!runtime.supportsNativeMaterial) return false
        val applied = when (runtime.support) {
            WindowMaterialSupport.MACOS_VIBRANCY -> {
                // 透明清屏只有在 Metal 上才是真实 alpha；OpenGL/软件回退保持纯色侧栏。
                val content = (window as? javax.swing.RootPaneContainer)?.contentPane
                val layer = content?.let(::findSkiaLayer)
                if (layer == null || layer.renderApi != GraphicsApi.METAL) {
                    false
                } else {
                    val handle = windowHandleOf(window)
                    val bridge = macMaterialBridge
                    if (handle == null || bridge == null) {
                        false
                    } else {
                        runCatching {
                            bridge.bjtuApplyWindowMaterial(
                                windowHandle = handle,
                                enabled = 1,
                                dark = if (dark) 1 else 0,
                                backgroundArgb = background.toAwtColor().rgb and 0xFFFFFF,
                            ) == 1
                        }.getOrDefault(false)
                    }
                }
            }
            // Windows 只把云母写进 DWM：客户区由 Compose 实色绘制，不依赖渲染后端 alpha。
            WindowMaterialSupport.WINDOWS_MICA -> applyWindowsMaterial(window, dark, background, enabled = true)
            else -> false
        }
        if (!applied) {
            disableNativeMaterial(window, background)
            return false
        }
        nativeMaterialWindows.add(window)
        return true
    }

    private fun disableNativeMaterial(window: Window, background: Color) {
        if (!nativeMaterialWindows.remove(window)) return
        val dark = isDark(background)
        when (DesktopWindowMaterialRuntime.support) {
            WindowMaterialSupport.MACOS_VIBRANCY -> {
                val handle = windowHandleOf(window) ?: return
                macMaterialBridge?.let { bridge ->
                    runCatching {
                        bridge.bjtuApplyWindowMaterial(
                            windowHandle = handle,
                            enabled = 0,
                            dark = if (dark) 1 else 0,
                            backgroundArgb = background.toAwtColor().rgb and 0xFFFFFF,
                        )
                    }
                }
            }
            WindowMaterialSupport.WINDOWS_MICA -> {
                applyWindowsMaterial(window, dark, background, enabled = false)
            }
            else -> Unit
        }
    }

    private fun applySurfaces(window: Window, background: Color, transparentSurfaces: Boolean) {
        val awt = background.toAwtColor()
        val root = window as? javax.swing.RootPaneContainer
        val content = root?.contentPane
        if (transparentSurfaces) {
            // 仅 macOS 会走到这里。`bjtuApplyWindowMaterial` 已将 NSWindow 设为
            // opaque=NO + clearColor，这里不能再写 `window.background = awt`（否则
            // AWT 的 CPlatformWindow.setBackground 会把 NSWindow 背景色覆盖回实色）；
            // 只让 Swing 容器不绘制、由 Skia 透明清屏把侧栏像素交还给 NSVisualEffectView。
            root?.rootPane?.let {
                it.isOpaque = false
                it.background = TRANSPARENT
            }
            (content as? JComponent)?.let {
                it.isOpaque = false
                it.background = TRANSPARENT
            }
            updateComposePanelOpacity(content, opaque = false)
            content?.let { findSkiaLayer(it) }?.let { layer ->
                layer.transparency = true
                layer.setBackground(TRANSPARENT)
            }
        } else {
            root?.rootPane?.isOpaque = true
            (content as? JComponent)?.isOpaque = true
            updateComposePanelOpacity(content, opaque = true)
            applyToWindow(window, background)
        }
    }

    /** 只调整 Compose Swing 容器的不透明标记；SkiaLayer 自身由 transparency 控制。 */
    private fun updateComposePanelOpacity(component: Component?, opaque: Boolean) {
        if (component == null) return
        if (component is SkiaLayer) return
        if (component is JComponent) component.isOpaque = opaque
        if (component is Container) {
            for (child in component.components) updateComposePanelOpacity(child, opaque)
        }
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

    private fun registerShownHook(window: Window) {
        if (!DesktopWindowMaterialRuntime.supportsNativeMaterial && !isWindows()) return
        if (shownHooks[window] != null) return
        val hook = object : ComponentAdapter() {
            override fun componentShown(e: ComponentEvent) {
                refresh(window)
            }
        }
        shownHooks[window] = hook
        window.addComponentListener(hook)
    }

    private fun runOnEdt(block: () -> Unit) {
        if (SwingUtilities.isEventDispatchThread()) block() else SwingUtilities.invokeLater(block)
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

    private fun isDark(background: Color): Boolean = background.relativeLuminance() < 0.18

    private fun isWindows(): Boolean = DesktopWindowMaterialRuntime.isWindows()

    private fun isMac(): Boolean = DesktopWindowMaterialRuntime.isMac()

    private data class AppliedState(
        val background: Color,
        val materialRequested: Boolean,
        val dark: Boolean,
        val materialActive: Boolean,
    )

    // ---------------------------------------------------------------------------------------
    // Windows DWM
    // ---------------------------------------------------------------------------------------

    /**
     * 返回 false 表示窗口还没有可用的原生句柄（AWT peer 未创建），调用方不要记账。
     * 非 ComposeWindow（测试/探针）没有可同步的 DWM 属性，视为成功。
     */
    private fun applyWindowsDwmIfPossible(
        window: Window,
        dark: Boolean,
        background: AwtColor,
        materialActive: Boolean,
    ): Boolean {
        val composeWindow = window as? androidx.compose.ui.awt.ComposeWindow ?: return true
        val handle = composeWindow.windowHandle
        if (handle == 0L) return false
        setIntAttribute(handle, DWMWA_USE_IMMERSIVE_DARK_MODE, if (dark) 1 else 0)
        if (materialActive) {
            // 云母由 DWM 绘制整窗背景；标题/边框颜色设为 NONE 才能让材质透出。
            setIntAttribute(handle, DWMWA_BORDER_COLOR, DWMWA_COLOR_NONE)
            setIntAttribute(handle, DWMWA_CAPTION_COLOR, DWMWA_COLOR_NONE)
        } else {
            setColorAttribute(handle, DWMWA_BORDER_COLOR, background)
            setColorAttribute(handle, DWMWA_CAPTION_COLOR, background)
        }
        setIntAttribute(handle, DWMWA_TEXT_COLOR, if (dark) 0xFFFFFF else 0x000000)
        setIntAttribute(handle, DWMWA_WINDOW_CORNER_PREFERENCE, DWMWCP_ROUND)
        return true
    }

    /**
     * 开关 Windows 11 云母。只影响 DWM 合成，不动窗口样式位、不重建窗口；
     * `SetWindowPos(SWP_FRAMECHANGED)` 是 DWM 文档要求的样式刷新。
     */
    private fun applyWindowsMaterial(window: Window, dark: Boolean, background: Color, enabled: Boolean): Boolean {
        val handle = windowHandleOf(window) ?: return false
        setIntAttribute(handle, DWMWA_USE_IMMERSIVE_DARK_MODE, if (dark) 1 else 0)
        val backdropResult = runCatching {
            Dwmapi.INSTANCE.DwmSetWindowAttribute(
                handle,
                DWMWA_SYSTEMBACKDROP_TYPE,
                intArrayOf(if (enabled) DWMSBT_MAINWINDOW else DWMSBT_NONE),
                Int.SIZE_BYTES,
            )
        }.getOrDefault(-1)
        val margins = Margins().apply {
            val edge = if (enabled) -1 else 0
            cxLeftWidth = edge
            cxRightWidth = edge
            cyTopHeight = edge
            cyBottomHeight = edge
        }
        val extendResult = runCatching {
            Dwmapi.INSTANCE.DwmExtendFrameIntoClientArea(handle, margins)
        }.getOrDefault(-1)
        refreshWindowFrame(handle)
        // 关闭时即使属性写入失败（例如系统版本边界）也要继续恢复纯色界面。
        return !enabled || (backdropResult == 0 && extendResult == 0)
    }

    private fun refreshWindowFrame(handle: Long) {
        runCatching {
            User32Api.INSTANCE.SetWindowPos(
                handle,
                0L,
                0,
                0,
                0,
                0,
                SWP_NOSIZE or SWP_NOMOVE or SWP_NOZORDER or SWP_NOACTIVATE or SWP_FRAMECHANGED,
            )
        }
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

    @Structure.FieldOrder("cxLeftWidth", "cxRightWidth", "cyTopHeight", "cyBottomHeight")
    class Margins : Structure() {
        @JvmField
        var cxLeftWidth: Int = 0

        @JvmField
        var cxRightWidth: Int = 0

        @JvmField
        var cyTopHeight: Int = 0

        @JvmField
        var cyBottomHeight: Int = 0
    }

    private interface Dwmapi : Library {
        fun DwmSetWindowAttribute(
            hwnd: Long,
            attribute: Int,
            pvAttribute: IntArray,
            cbAttribute: Int,
        ): Int

        fun DwmExtendFrameIntoClientArea(hwnd: Long, margins: Margins): Int

        companion object {
            val INSTANCE: Dwmapi by lazy { Native.load("Dwmapi", Dwmapi::class.java) }
        }
    }

    /** 只用 jna（不用 jna-platform）：把标题条拖拽交还给 Win32 的非客户区处理。 */
    private interface User32Api : Library {
        fun IsZoomed(hwnd: Long): Boolean
        fun ShowWindow(hwnd: Long, cmd: Int): Boolean
        fun SetWindowPos(
            hwnd: Long,
            insertAfter: Long,
            x: Int,
            y: Int,
            cx: Int,
            cy: Int,
            flags: Int,
        ): Boolean

        companion object {
            val INSTANCE: User32Api by lazy { Native.load("user32", User32Api::class.java) }
        }
    }

    private val TRANSPARENT = AwtColor(0, 0, 0, 0)

    private const val DWMWA_USE_IMMERSIVE_DARK_MODE = 20
    private const val DWMWA_WINDOW_CORNER_PREFERENCE = 33
    private const val DWMWA_BORDER_COLOR = 34
    private const val DWMWA_CAPTION_COLOR = 35
    private const val DWMWA_TEXT_COLOR = 36
    private const val DWMWA_SYSTEMBACKDROP_TYPE = 38
    private const val DWMWCP_ROUND = 2
    private const val DWMWA_COLOR_NONE = 0xFFFFFFFE.toInt()
    private const val DWMSBT_NONE = 1
    private const val DWMSBT_MAINWINDOW = 2
    private const val SWP_NOSIZE = 0x0001
    private const val SWP_NOMOVE = 0x0002
    private const val SWP_NOZORDER = 0x0004
    private const val SWP_NOACTIVATE = 0x0010
    private const val SWP_FRAMECHANGED = 0x0020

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
