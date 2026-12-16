package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent

/**
 * 指针在屏幕上的绝对位置（AWT 逻辑单位）。
 *
 * 拖动窗口不能用「指针相对窗口的位移」：窗口跟着移动后，同一个指针会不断产生新的相对
 * 位移，形成正反馈，窗口会越跑越快甚至跑到屏幕外。桌面端从 AWT 鼠标事件的
 * `locationOnScreen` 取绝对坐标；其他平台不使用该拖拽，返回 null。
 */
internal expect fun pointerScreenPosition(event: PointerEvent): Offset?
