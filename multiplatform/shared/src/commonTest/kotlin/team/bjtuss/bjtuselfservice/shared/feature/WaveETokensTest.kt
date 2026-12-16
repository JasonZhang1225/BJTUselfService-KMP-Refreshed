package team.bjtuss.bjtuselfservice.shared.feature

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.feature.common.ElasticPressTokens
import team.bjtuss.bjtuselfservice.shared.feature.shell.CompactBottomBarBottomGap
import team.bjtuss.bjtuselfservice.shared.feature.shell.CompactBottomBarContentHeight
import team.bjtuss.bjtuselfservice.shared.feature.shell.CompactBottomBarHorizontalMargin
import team.bjtuss.bjtuselfservice.shared.feature.shell.CompactBottomBarInnerPadding
import team.bjtuss.bjtuselfservice.shared.feature.shell.CompactBottomBarMaxItemExtent
import team.bjtuss.bjtuselfservice.shared.feature.shell.CompactBottomBarMaxWidth
import team.bjtuss.bjtuselfservice.shared.feature.shell.FloatingHeaderAlpha
import team.bjtuss.bjtuselfservice.shared.feature.shell.FloatingHeaderFadeSteps
import team.bjtuss.bjtuselfservice.shared.feature.shell.FloatingHeaderOverhang
import team.bjtuss.bjtuselfservice.shared.feature.shell.FrostedChromeHairlineWidth
import team.bjtuss.bjtuselfservice.shared.feature.shell.FrostedChromeRimWidth
import team.bjtuss.bjtuselfservice.shared.feature.shell.SidebarCollapsedWidth
import team.bjtuss.bjtuselfservice.shared.feature.shell.SidebarDividerWidth
import team.bjtuss.bjtuselfservice.shared.feature.shell.SidebarExpandedWidth
import team.bjtuss.bjtuselfservice.shared.feature.shell.SidebarResizeMillis
import team.bjtuss.bjtuselfservice.shared.feature.shell.WideRouteFadeMillis
import team.bjtuss.bjtuselfservice.shared.feature.shell.WideRouteReducedFadeMillis
import team.bjtuss.bjtuselfservice.shared.feature.shell.compactBottomBarBottomMargin
import team.bjtuss.bjtuselfservice.shared.feature.shell.compactBottomBarWidth
import team.bjtuss.bjtuselfservice.shared.feature.shell.floatingHeaderFadeStart
import team.bjtuss.bjtuselfservice.shared.feature.shell.floatingHeaderScrimStops
import team.bjtuss.bjtuselfservice.shared.feature.shell.frostedChromeAlpha
import team.bjtuss.bjtuselfservice.shared.feature.shell.frostedChromeSpec
import team.bjtuss.bjtuselfservice.shared.feature.shell.sidebarExpandProgress
import team.bjtuss.bjtuselfservice.shared.feature.shell.sidebarLabelAlpha
import team.bjtuss.bjtuselfservice.shared.feature.shell.sidebarWidthAtProgress

/**
 * Wave E 的纯参数契约（不涉及绘制，四端同源，可在 commonTest 里跑）。
 *
 * 每条断言都对应一条真机现象：玻璃双层内圈、按压太硬拉不动、宽屏淡变太快、
 * 侧栏一次性跳位、底栏 2 个入口被拉成巨长香肠。
 */
class WaveETokensTest {
    @Test fun glassUsesFlClashHairlineAndRimInsteadOfASecondRing() {
        // FlClash `liquid_glass.dart:21 _hairlineWidth = 0.67`、`LiquidGlassStyle.regular.rimWidth = 1.2`。
        assertEquals(0.67f, FrostedChromeHairlineWidth.value, 0.0001f)
        assertEquals(1.2f, FrostedChromeRimWidth.value, 0.0001f)
        val light = frostedChromeSpec(dark = false, reduceTransparency = false, increasedContrast = false)
        val dark = frostedChromeSpec(dark = true, reduceTransparency = false, increasedContrast = false)
        // 阴影只在外圈，且强度远低于上一版透过内部的 4–8.dp elevation 投影。
        assertTrue(light.shadowAlpha in 0.01f..0.12f)
        assertTrue(dark.shadowAlpha in 0.01f..0.12f)
        // 没有第二层描边：只有一条 rim + 一条 hairline。
        assertEquals(false, light.solid)
        assertEquals(0.28f, light.rimAlpha, 0.0001f, "FlClash rim = 0.28")
        assertEquals(0.28f, dark.rimAlpha, 0.0001f)
        assertTrue(light.hairlineAlpha < 0.2f, "折光线是 15% 黑，不是死白粗圈")
        assertTrue(light.sheenAlpha in 0.1f..0.4f, "顶部柔亮折射，不刺眼")
    }

    @Test fun reducingTransparencyFallsBackToSolidOpaqueGlass() {
        val solid = frostedChromeSpec(dark = false, reduceTransparency = true, increasedContrast = false)
        assertTrue(solid.solid)
        assertEquals(1f, solid.alpha)
        assertEquals(0f, solid.shadowAlpha, "实色模式不再叠任何穿透影")
        val contrast = frostedChromeSpec(dark = true, reduceTransparency = false, increasedContrast = true)
        assertTrue(contrast.solid)
        assertEquals(1f, contrast.alpha)
        assertEquals(1f, frostedChromeAlpha(dark = true, reduceTransparency = true))
    }

    @Test fun wideRouteFadeIsLongerThanBeforeAndStillPurelyAFade() {
        // FlClash `fadeTabDuration = 220ms`、`PageTransitionSwitcher` 默认 300ms；本仓取 280ms。
        assertEquals(280, WideRouteFadeMillis)
        assertEquals(120, WideRouteReducedFadeMillis)
        assertTrue(WideRouteFadeMillis in 260..300, "用户反馈 180ms 太快，规格要求 260–300ms")
    }

    @Test fun sidebarStretchesContinuouslyBetweenCollapsedAndExpanded() {
        assertEquals(228.dp, SidebarExpandedWidth)
        assertEquals(74.dp, SidebarCollapsedWidth)
        assertEquals(0f, sidebarExpandProgress(SidebarCollapsedWidth))
        assertEquals(1f, sidebarExpandProgress(SidebarExpandedWidth))
        assertEquals(0.5f, sidebarExpandProgress(sidebarWidthAtProgress(0.5f)), 0.001f)
        // 中间态是真实宽度而不是一次性跳变：151.dp 正好在 74 与 228 中间。
        assertEquals(151.dp, sidebarWidthAtProgress(0.5f))
        assertEquals(74.dp, sidebarWidthAtProgress(-1f))
        assertEquals(228.dp, sidebarWidthAtProgress(3f))
        // 文字比宽度更晚出现（FlClash `(progress - 0.4) / 0.6`），展开到一半时文字还基本看不见。
        assertEquals(0f, sidebarLabelAlpha(0.4f))
        assertEquals(0.333f, sidebarLabelAlpha(0.6f), 0.01f)
        assertEquals(1f, sidebarLabelAlpha(1f))
        assertTrue(sidebarLabelAlpha(0.5f) < sidebarLabelAlpha(0.8f))
        assertTrue(SidebarResizeMillis in 260..320, "侧栏展开约 280–300ms")
        assertEquals(0.5f, SidebarDividerWidth.value, 0.0001f, "贴边导航轨只留 0.5.dp 右缘分隔线")
    }

    @Test fun twoEntryBarIsNotStretchedIntoScreenWideSausage() {
        assertEquals(62.dp, CompactBottomBarContentHeight)
        assertEquals(21.dp, CompactBottomBarHorizontalMargin)
        assertEquals(86.dp, CompactBottomBarMaxItemExtent)
        assertEquals(398.dp, CompactBottomBarMaxWidth)
        val phone = 390.dp - CompactBottomBarHorizontalMargin * 2
        val innerPad = CompactBottomBarInnerPadding * 2
        // 2–3 个入口：按 FlClash _maxItemExtent(86) * count + 8.dp 内边距收束并居中，绝不铺满整屏。
        assertEquals(CompactBottomBarMaxItemExtent * 2 + innerPad, compactBottomBarWidth(phone, 2))
        assertEquals(CompactBottomBarMaxItemExtent * 3 + innerPad, compactBottomBarWidth(phone, 3))
        assertTrue(compactBottomBarWidth(phone, 2) < phone, "两个入口的胶囊必须窄于可用宽度")
        // 4–5 个入口铺满可用宽度，但不超 398.dp（440 - 2 * 21）。
        assertEquals(phone, compactBottomBarWidth(phone, 4))
        assertEquals(phone, compactBottomBarWidth(phone, 5))
        assertEquals(CompactBottomBarMaxWidth, compactBottomBarWidth(900.dp, 5))
        // 极窄窗口仍先保证不溢出。
        assertEquals(120.dp, compactBottomBarWidth(120.dp, 2))
    }

    @Test fun everyBarEntryKeepsAFortyEightDpTouchTarget() {
        val phone = 390.dp - CompactBottomBarHorizontalMargin * 2
        for (count in 2..5) {
            val cell = (compactBottomBarWidth(phone, count) - CompactBottomBarInnerPadding * 2) * (1f / count)
            assertTrue(cell >= 48.dp, "$count 个入口时单格 $cell 必须 ≥ 48.dp 触区")
        }
    }

    @Test fun pressSpringsMatchFlClashAndRubberBandStaysInsideTheLimit() {
        // FlClash `_pressSpring`(311 / 0.593)、`_jellySpring`(100 / 0.4)、`_pullLimit = 7/32` 的克制档。
        assertTrue(ElasticPressTokens.pullLimit.value in 3f..5f, "橡胶位移上限收敛在规格要求的 3–5.dp")
        assertEquals(0f, ElasticPressTokens.rubberBand(0f, 4f))
        val pulled = ElasticPressTokens.rubberBand(400f, 4f)
        assertTrue(pulled > 3.9f && pulled < 4f, "拉得再远也只能逼近上限 4.dp，实际 $pulled")
        assertTrue(pulled < ElasticPressTokens.rubberBand(800f, 4f) || pulled > 3.99f)
        assertEquals(-pulled, ElasticPressTokens.rubberBand(-400f, 4f), 0.0001f)
        // FlClash `_rubberBand` 的起始斜率是 0.55（`|o| * 0.55 / limit`），
        // 所以微拖就跟手、越拉越沉，松手再由 `_pressSpring` 弹回——这就是「拉得动」的手感。
        val small = ElasticPressTokens.rubberBand(0.5f, 4f)
        assertEquals(0.5f * 0.55f / (1f + 0.55f * 0.5f / 4f), small, 0.0001f)
        assertTrue(small > 0.2f)
    }

    @Test fun bottomBarMarginMatchesFlClashMaxWithoutDoubleStackingSystemInset() {
        assertEquals(CompactBottomBarBottomGap, compactBottomBarBottomMargin(0.dp))
        assertEquals(CompactBottomBarBottomGap, compactBottomBarBottomMargin(4.dp))
        assertEquals(24.dp, compactBottomBarBottomMargin(24.dp))
    }

    @Test fun floatingHeaderMatchesFlClashScrimStopsAndEasing() {
        // FlClash `prism_ui` `FloatingHeader`: _alpha=0.9, _fadeSteps=8, _headerOverhang=16.
        assertEquals(16.dp, FloatingHeaderOverhang)
        assertEquals(0.9f, FloatingHeaderAlpha, 0.0001f)
        assertEquals(8, FloatingHeaderFadeSteps)
        // 桌面无状态栏：fadeStart = 0；手机状态栏 36.dp + 顶栏 52.dp：fadeStart = 36 / 88。
        assertEquals(0f, floatingHeaderFadeStart(0.dp, 52.dp), 0.0001f)
        val phoneFadeStart = floatingHeaderFadeStart(36.dp, 52.dp)
        assertEquals(36f / 88f, phoneFadeStart, 0.0001f)
        val stops = floatingHeaderScrimStops(
            backgroundColor = Color.White,
            totalHeightPx = 104f,
            overhangPx = 16f,
            fadeStart = phoneFadeStart,
        )
        assertEquals(FloatingHeaderFadeSteps + 2, stops.size)
        assertEquals(0f, stops.first().first, 0.0001f)
        // Compose Color 8-bit ARGB 量化：0.9f 对应 230/255 ≈ 0.90196f。
        assertEquals(0.9f, stops.first().second.alpha, 0.005f)
        // 状态栏底（36 / 104）仍保持 0.9 不透明，再向下经 easeInOut 渐隐到 0。
        assertEquals(36f / 104f, stops[1].first, 0.0001f)
        assertEquals(0.9f, stops[1].second.alpha, 0.005f)
        // easeInOut 中点（i=4, t=0.5）正好减半：0.45。
        assertEquals(0.45f, stops[5].second.alpha, 0.01f)
        assertEquals(1f, stops.last().first, 0.0001f)
        assertEquals(0f, stops.last().second.alpha, 0.0001f)
    }
}
