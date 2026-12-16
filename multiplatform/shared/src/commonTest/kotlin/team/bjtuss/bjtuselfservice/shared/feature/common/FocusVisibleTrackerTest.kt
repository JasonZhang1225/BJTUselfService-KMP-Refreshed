package team.bjtuss.bjtuselfservice.shared.feature.common

import androidx.compose.ui.input.InputMode
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `:focus-visible` 判定（桌面端鼠标点击不出焦点框、键盘导航才出）：
 * 这是蓝框回归的核心状态机，指针 / 按键 / 系统输入模式三条来源都必须正确。
 */
class FocusVisibleTrackerTest {
    @Test
    fun desktopStartsVisibleBecauseSystemModeIsKeyboard() {
        assertTrue(FocusVisibleTracker(initialKeyboard = true).visible)
    }

    @Test
    fun touchDeviceStartsHidden() {
        assertFalse(FocusVisibleTracker(initialKeyboard = false).visible)
    }

    @Test
    fun pointerPressHidesRingAndKeyEventRestoresIt() {
        val tracker = FocusVisibleTracker(initialKeyboard = true)
        tracker.onPointerPress()
        assertFalse(tracker.visible, "鼠标点击后不应保留焦点框")
        tracker.onKeyEvent()
        assertTrue(tracker.visible, "按 Tab / 方向键后焦点框应重新出现")
    }

    @Test
    fun systemInputModeChangeWins() {
        val tracker = FocusVisibleTracker(initialKeyboard = false)
        tracker.onInputModeChanged(InputMode.Keyboard)
        assertTrue(tracker.visible)
        tracker.onInputModeChanged(InputMode.Touch)
        assertFalse(tracker.visible, "触屏操作后不应显示焦点框")
    }
}
