package team.bjtuss.bjtuselfservice.shared.feature.scroll

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import kotlin.time.TimeSource
import team.bjtuss.bjtuselfservice.shared.currentPlatform

/**
 * 桌面触控板横向滑动翻页。
 *
 * Compose Desktop 会把触控板/滚轮的横向滚动直接当成可滚动容器的原始滚动量交给 `HorizontalPager`，
 * 一次两指滑动会产生几十个事件，每个事件都推着 pager 往前滚，松手时的吸附就跨过好几页
 * （macOS 窄窗口切课表周次时实测一次滑了三周）。
 *
 * 这里在桌面端改成一个手势只翻一页：累计横向增量到阈值后翻一页，然后锁定到手势结束
 * （连续事件之间的静默超过 [quietMillis] 才算新手势），惯性尾巴与同一次滑动的后续事件都不再翻页。
 * 纵向滚动仍交给页面自己的滚动容器，不在这里拦截。
 */
internal class DesktopWheelPager(
    private val threshold: Float = 48f,
    private val quietMillis: Long = 250,
) {
    private var accumulated = 0f
    private var lastEventAt = Long.MIN_VALUE
    private var armed = true

    /**
     * 返回要翻的页数（-1 / 0 / +1）。[deltaX] 是 Compose 的 `scrollDelta.x`，
     * 正值表示内容向左滚（下一页）；[nowMillis] 用单调时钟，方便测试注入。
     */
    fun onScroll(deltaX: Float, nowMillis: Long): Int {
        if (deltaX == 0f) return 0
        // 距离上一个事件足够久：新手势，重新武装。
        if (nowMillis - lastEventAt > quietMillis) {
            armed = true
            accumulated = 0f
        }
        lastEventAt = nowMillis
        if (!armed) return 0
        accumulated += deltaX
        if (abs(accumulated) < threshold) return 0
        val direction = if (accumulated > 0f) 1 else -1
        accumulated = 0f
        armed = false
        return direction
    }
}

/**
 * 只在桌面端生效的翻页修饰符；移动端原样返回（保留原生 pager 手势）。
 * 调用方应同时把 pager 的 `userScrollEnabled` 设为 `!enabled`，避免同一次滚动被处理两遍。
 */
@Composable
fun Modifier.desktopPagerWheel(
    enabled: Boolean,
    onStep: (Int) -> Unit,
): Modifier {
    if (!enabled) return this
    val pager = remember { DesktopWheelPager() }
    val latestOnStep = rememberUpdatedState(onStep)
    val clock = remember { TimeSource.Monotonic.markNow() }
    // 用 commonMain 的 pointerInput 而不是桌面专属的 onPointerEvent：
    // 同一份代码要能在 Android/iOS 目标上编译（那里 enabled=false，直接跳过）。
    return pointerInput(enabled) {
        if (!enabled) return@pointerInput
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type != PointerEventType.Scroll) continue
                val change = event.changes.firstOrNull() ?: continue
                val delta = change.scrollDelta
                // 纵向滚动不接管：触控板上下滑仍给列表用。
                if (abs(delta.x) <= abs(delta.y)) continue
                event.changes.forEach { it.consume() }
                val step = pager.onScroll(delta.x, clock.elapsedNow().inWholeMilliseconds)
                if (step != 0) latestOnStep.value(step)
            }
        }
    }
}

/** 桌面端是否由 [desktopPagerWheel] 接管翻页。 */
@Composable
internal fun desktopPagerWheelEnabled(): Boolean = !currentPlatform().isMobile
