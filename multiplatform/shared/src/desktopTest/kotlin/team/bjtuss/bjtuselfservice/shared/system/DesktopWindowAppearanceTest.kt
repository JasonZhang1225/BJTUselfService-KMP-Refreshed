package team.bjtuss.bjtuselfservice.shared.system

import java.awt.Frame
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * macOS 双击缩放只允许在「浮动 ↔ 原生缩放（MAXIMIZED_BOTH）」之间切换。
 *
 * AWT 在 macOS 上把 MAXIMIZED_BOTH 映射为 AppKit `zoom:`，不会进入独立全屏空间；
 * 这里锁定状态位，防止以后误用 `WindowPlacement.Fullscreen` 或清掉最小化等其它位。
 */
class DesktopWindowAppearanceTest {
    @Test
    fun floatingWindowBecomesMaximizedWhenDoubleClicked() {
        val zoomed = DesktopWindowAppearance.macZoomExtendedState(Frame.NORMAL)

        assertTrue(zoomed and Frame.MAXIMIZED_BOTH == Frame.MAXIMIZED_BOTH)
        assertFalse(zoomed and Frame.ICONIFIED != 0)
    }

    @Test
    fun zoomedWindowReturnsToFloatingWhenDoubleClickedAgain() {
        val zoomed = Frame.NORMAL or Frame.MAXIMIZED_BOTH
        val restored = DesktopWindowAppearance.macZoomExtendedState(zoomed)

        assertEquals(Frame.NORMAL, restored)
        assertFalse(restored and Frame.MAXIMIZED_BOTH != 0)
    }

    @Test
    fun zoomToggleKeepsUnrelatedExtendedStateBits() {
        val iconified = Frame.ICONIFIED
        val zoomed = DesktopWindowAppearance.macZoomExtendedState(iconified)

        assertEquals(Frame.ICONIFIED, zoomed and Frame.ICONIFIED)
        assertEquals(Frame.MAXIMIZED_BOTH, zoomed and Frame.MAXIMIZED_BOTH)
    }
}
