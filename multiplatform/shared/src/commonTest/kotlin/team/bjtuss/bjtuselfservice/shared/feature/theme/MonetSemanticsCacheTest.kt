package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * 语义色全局缓存（Wave E · 问题 3 / 问题 8）。
 *
 * 一套语义色要跑 7 个角色 × 每个角色最多 ~70 次 HCT 求值 + 对比度二分。首页一次挂载有 Hero、
 * 7 个日期格、图例与当日日程；教室占用一屏 60+ 间教室、每间 7 个格子。逐个格子现算会让
 * 主线程第一帧掉进「HCT 二分风暴」，侧栏滑块的动画直接掉帧。这里断言：同一背景只解一次。
 */
class MonetSemanticsCacheTest {
    @Test fun sameBackgroundIsSolvedOnlyOnce() {
        resetSemanticColorsCache()
        val background = Color(0xFFFDFBF7)
        val first = currentSemanticColors(background)
        assertEquals(1, semanticColorsSolveCount(), "第一次必须真的解一遍")
        repeat(50) { currentSemanticColors(background) }
        assertEquals(1, semanticColorsSolveCount(), "同一背景 51 次取用只应解 1 次")
        assertEquals(50, semanticColorsCacheHits())
        val again = currentSemanticColors(background)
        assertTrue(first == again, "缓存命中必须返回等值对象")
    }

    @Test fun sixtyClassroomsAndTheirCellsCostOneSolveEachSurface() {
        resetSemanticColorsCache()
        val surfaces = listOf(Color(0xFFFDFBF7), Color(0xFF151313))
        // 模拟 60 间教室 × 7 个格子的取色：两套表面 → 只应发生 2 次求解。
        repeat(60) {
            repeat(7) {
                surfaces.forEach { currentSemanticColors(it) }
            }
        }
        assertEquals(surfaces.size, semanticColorsSolveCount(), "60 间教室 × 7 格也只为两个不同背景各解一次")
        assertTrue(semanticColorsCacheHits() >= 60 * 7 * surfaces.size - surfaces.size)
    }

    @Test fun distinctBackgroundsStillGetCorrectButDistinctTones() {
        resetSemanticColorsCache()
        val light = currentSemanticColors(Color(0xFFFDFBF7))
        val dark = currentSemanticColors(Color(0xFF151313))
        assertEquals(2, semanticColorsSolveCount())
        assertNotEquals(light.deadline.mark, dark.deadline.mark, "浅色与深色表面的语义色不能一样")
        // 缓存零污染：再来一次结果必须与第一次完全相同。
        assertEquals(light, currentSemanticColors(Color(0xFFFDFBF7)))
        assertEquals(2, semanticColorsSolveCount())
    }

    @Test fun cacheKeepsThirtyTwoSurfacesAndEvictsTheOldest() {
        resetSemanticColorsCache()
        val capacity = 32
        val backgrounds = (0 until capacity).map { index -> Color(0xFF000000.toInt() or (index * 4099)) }
        backgrounds.forEach { currentSemanticColors(it) }
        assertEquals(capacity, semanticColorsSolveCount())
        // 全部命中，不再求解。
        backgrounds.forEach { currentSemanticColors(it) }
        assertEquals(capacity, semanticColorsSolveCount())
        // 第 33 个表面挤掉最久未用的一个：容量有界，不无限增长。
        val extra = Color(0xFF123456)
        currentSemanticColors(extra)
        assertEquals(capacity + 1, semanticColorsSolveCount())
        // 最早的背景被淘汰后再取会重新求解（且只解 1 次）。
        currentSemanticColors(backgrounds.first())
        assertEquals(capacity + 2, semanticColorsSolveCount())
    }
}
