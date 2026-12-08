package team.bjtuss.bjtuselfservice.shared.feature.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalInputModeManager

/**
 * 是否应该绘制键盘焦点描边（Web 里 `:focus-visible` 的语义）。
 *
 * 桌面端的鼠标点击会让控件拿到焦点，但用户并不想看到焦点框；只有键盘 Tab / 方向键
 * 导航时才需要。Compose 自带的 `InputModeManager` 不够用：`RootNodeOwner` 只在指针事件
 * 携带 `button` 时才请求 Touch 模式，普通鼠标点击常常不触发，于是点完仍停留在 Keyboard，
 * 各处的 `collectIsFocusedAsState()` 描边就被当成键盘焦点画了出来。
 *
 * 默认 `true`：没有装 [FocusVisibleGate] 的场景（预览、单组件渲染测试）保持原行为。
 */
internal val LocalFocusRingVisible = compositionLocalOf { true }

/**
 * 「最近一次输入来自键盘」的小状态机，独立于组合便于单测。
 *
 * - 任何指针按下（鼠标点击 / 触屏）= 指针输入，隐藏焦点环；
 * - 任何按键 = 键盘输入，显示焦点环；
 * - 输入模式变化时以系统模式为准（触屏设备初始就是 Touch，桌面初始是 Keyboard）。
 */
@Stable
internal class FocusVisibleTracker(initialKeyboard: Boolean) {
    var visible by mutableStateOf(initialKeyboard)
        private set

    fun onPointerPress() {
        visible = false
    }

    fun onKeyEvent() {
        visible = true
    }

    fun onInputModeChanged(mode: InputMode) {
        visible = mode == InputMode.Keyboard
    }
}

/**
 * 在整棵界面外提供 [LocalFocusRingVisible]。
 *
 * 指针监听走 Initial 通道且不消费，不影响点击、滚动与读屏；键盘监听同样只旁听。
 */
@Composable
internal fun FocusVisibleGate(content: @Composable () -> Unit) {
    val inputModeManager = LocalInputModeManager.current
    val tracker = remember(inputModeManager) {
        FocusVisibleTracker(inputModeManager.inputMode == InputMode.Keyboard)
    }
    LaunchedEffect(inputModeManager) {
        snapshotFlow { inputModeManager.inputMode }.collect(tracker::onInputModeChanged)
    }
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent {
                tracker.onKeyEvent()
                false
            }
            .pointerInput(tracker) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) tracker.onPointerPress()
                    }
                }
            },
    ) {
        CompositionLocalProvider(LocalFocusRingVisible provides tracker.visible, content = content)
    }
}
