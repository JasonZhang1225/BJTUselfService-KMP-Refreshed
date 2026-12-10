package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.WindowClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 四种桌面场景的标题栏避让口径：
 * Windows 宽/窄、macOS 宽/窄，以及原生标题栏失败时的完全回退。
 */
class DesktopWindowChromeMetricsTest {
    private val windows = PlatformInfo(PlatformFamily.MacOS, "Windows 11", isWindows = true)
    private val mac = PlatformInfo(PlatformFamily.MacOS, "macOS 27", isWindows = false)

    private fun activeState(fullscreen: Boolean = false) = DesktopWindowChromeState().apply {
        nativeTitleBarActive = true
        this.fullscreen = fullscreen
    }

    @Test
    fun windowsWideConsumesInsetInsideSidebarAndPageInsteadOfTitleBarRow() {
        val metrics = desktopWindowChromeMetrics(
            platform = windows,
            windowClass = WindowClass.Expanded,
            chrome = activeState(),
            showBrand = true,
        )
        assertEquals(0.dp, metrics.titleBarRowHeight)
        assertEquals(32.dp, metrics.sidebarTopInset)
        assertEquals(32.dp, metrics.pageTopInset)
        assertFalse(metrics.showBrandInTitleBar)
    }

    @Test
    fun windowsNarrowKeepsBlankDragStripAndNeverRepeatsTheBrand() {
        val metrics = desktopWindowChromeMetrics(
            platform = windows,
            windowClass = WindowClass.Compact,
            chrome = activeState(),
            showBrand = true,
        )
        assertEquals(32.dp, metrics.titleBarRowHeight)
        assertEquals(0.dp, metrics.sidebarTopInset)
        assertEquals(0.dp, metrics.pageTopInset)
        assertFalse(metrics.showBrandInTitleBar)
    }

    @Test
    fun macWideKeepsTrafficLightSpaceInSidebarAndAlignsPageTopBarWithWindowTop() {
        val windowed = desktopWindowChromeMetrics(
            platform = mac,
            windowClass = WindowClass.Expanded,
            chrome = activeState(),
            showBrand = true,
        )
        assertEquals(0.dp, windowed.titleBarRowHeight)
        // 红黄绿灯只在左侧侧栏上方：侧栏仍让 32.dp。
        assertEquals(32.dp, windowed.sidebarTopInset)
        // 右侧主内容不再复述整条原生标题栏，只留 6.dp 呼吸边距。
        assertEquals(MacPageToolbarTopInset, windowed.pageTopInset)
        assertEquals(6.dp, windowed.pageTopInset)

        val fullscreen = desktopWindowChromeMetrics(
            platform = mac,
            windowClass = WindowClass.Expanded,
            chrome = activeState(fullscreen = true),
            showBrand = true,
        )
        assertEquals(0.dp, fullscreen.sidebarTopInset)
        assertEquals(0.dp, fullscreen.pageTopInset)
    }

    @Test
    fun macNarrowCentersTheBrandInItsOwnTitleBarRow() {
        val metrics = desktopWindowChromeMetrics(
            platform = mac,
            windowClass = WindowClass.Compact,
            chrome = activeState(),
            showBrand = true,
        )
        assertEquals(28.dp, metrics.titleBarRowHeight)
        assertEquals(0.dp, metrics.sidebarTopInset)
        assertEquals(0.dp, metrics.pageTopInset)
        assertTrue(metrics.showBrandInTitleBar)
    }

    @Test
    fun everyScenarioFallsBackToZeroWhenTheNativeTitleBarIsUnavailable() {
        val inactive = DesktopWindowChromeState()
        for (platform in listOf(windows, mac)) {
            for (windowClass in WindowClass.entries) {
                val metrics = desktopWindowChromeMetrics(platform, windowClass, inactive, showBrand = true)
                assertEquals(DesktopWindowChromeMetrics(), metrics)
                assertEquals(0.dp, desktopWindowLoginTitleBarHeight(platform, windowClass, inactive))
            }
        }
    }

    @Test
    fun loginTitleBarOnlyReservesSpaceWhereNativeButtonsOverlapContent() {
        // Windows 登录页：宽/窄都留 32.dp 透明行，避免原生按钮压住表单。
        assertEquals(32.dp, desktopWindowLoginTitleBarHeight(windows, WindowClass.Expanded, activeState()))
        assertEquals(32.dp, desktopWindowLoginTitleBarHeight(windows, WindowClass.Compact, activeState()))
        // macOS 宽屏：红黄绿灯直接压在登录背景上，不额外占位。
        assertEquals(0.dp, desktopWindowLoginTitleBarHeight(mac, WindowClass.Expanded, activeState()))
        // macOS 窄屏：28.dp 占位，居中标题由 PlatformWindowTitleBar 的登录分支保持隐藏。
        assertEquals(28.dp, desktopWindowLoginTitleBarHeight(mac, WindowClass.Compact, activeState()))
    }
}
