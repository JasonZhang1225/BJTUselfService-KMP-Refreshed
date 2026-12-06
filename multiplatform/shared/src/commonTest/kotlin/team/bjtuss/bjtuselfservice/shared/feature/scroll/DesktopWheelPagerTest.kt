package team.bjtuss.bjtuselfservice.shared.feature.scroll

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 触控板横向翻页的手势状态机：一次两指滑动只允许翻一页。
 * 复现 macOS 窄窗口下切课表周次“滑一下跳三周”的场景：Compose Desktop 会把一次滑动拆成
 * 几十个横向滚动事件，惯性尾巴还会持续几百毫秒。
 */
class DesktopWheelPagerTest {

    @Test fun belowThresholdDoesNotTurnPage() {
        val pager = DesktopWheelPager(threshold = 48f, quietMillis = 250)
        assertEquals(0, pager.onScroll(10f, 0))
        assertEquals(0, pager.onScroll(10f, 16))
        assertEquals(0, pager.onScroll(10f, 32))
    }

    @Test fun crossingThresholdTurnsExactlyOnePage() {
        val pager = DesktopWheelPager(threshold = 48f, quietMillis = 250)
        assertEquals(0, pager.onScroll(30f, 0))
        assertEquals(1, pager.onScroll(30f, 16))
    }

    @Test fun momentumTailOfSameGestureIsIgnored() {
        val pager = DesktopWheelPager(threshold = 48f, quietMillis = 250)
        assertEquals(0, pager.onScroll(30f, 0))
        assertEquals(1, pager.onScroll(30f, 16))
        // 同一次滑动的后续事件（含惯性）即使很大的增量也不再翻页。
        assertEquals(0, pager.onScroll(80f, 60))
        assertEquals(0, pager.onScroll(80f, 120))
        assertEquals(0, pager.onScroll(80f, 200))
    }

    @Test fun newGestureAfterQuietPeriodTurnsAgain() {
        val pager = DesktopWheelPager(threshold = 48f, quietMillis = 250)
        assertEquals(1, pager.onScroll(60f, 0))
        // 静默超过 quietMillis 之后重新武装。
        assertEquals(0, pager.onScroll(30f, 300))
        assertEquals(1, pager.onScroll(30f, 320))
    }

    @Test fun oppositeDirectionTurnsBack() {
        val pager = DesktopWheelPager(threshold = 48f, quietMillis = 250)
        assertEquals(-1, pager.onScroll(-60f, 0))
    }

    @Test fun zeroDeltaIsNoOp() {
        val pager = DesktopWheelPager()
        assertEquals(0, pager.onScroll(0f, 0))
        assertEquals(0, pager.onScroll(0f, 1_000))
    }
}
