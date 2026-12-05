package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 语义表面层级回归。
 *
 * 用户反馈的根因是「很多板块选错了 Material 3 表面角色」，而且只改调色板不改各板块选色位置，
 * Android 壁纸动态取色下一样会发糊。这里同时覆盖：
 * - 标准 M3 浅色 / 深色壁纸阶梯（模拟 `dynamicLightColorScheme` / `dynamicDarkColorScheme`）；
 * - 15 组莫奈色卡 × 3 风格 × 浅色 / 深色 / 纯黑 OLED。
 *
 * 断言 `contentCard` 与 `pageCanvas` 始终存在清晰明度差、绝不反转。
 */
class ExpressiveSurfacesTest {
    @Test fun wallpaperLightAndDarkLaddersKeepCardsAboveTheCanvas() {
        // Android 12+ 壁纸取色的典型阶梯：浅色 bg=98 / low=96 / container=94 / lowest=100；
        // 深色 bg=6 / lowest=4 / low=10 / container=12 / high=17。
        val wallpaperLight = lightColorScheme(
            background = tone(98), surface = tone(98),
            surfaceContainerLowest = tone(100), surfaceContainerLow = tone(96),
            surfaceContainer = tone(94), surfaceContainerHigh = tone(92),
            surfaceContainerHighest = tone(90),
        )
        val wallpaperDark = darkColorScheme(
            background = tone(6), surface = tone(6),
            surfaceContainerLowest = tone(4), surfaceContainerLow = tone(10),
            surfaceContainer = tone(12), surfaceContainerHigh = tone(17),
            surfaceContainerHighest = tone(22),
        )
        listOf(wallpaperLight to "wallpaper-light", wallpaperDark to "wallpaper-dark").forEach { (scheme, tag) ->
            assertLayering(scheme, tag)
        }
        // 深色下卡片绝不能落到比底更黑的 surfaceContainerLowest（tone 4）。
        assertEquals(tone(12), wallpaperDark.contentCard, "深色壁纸下卡片必须是 surfaceContainer")
        assertEquals(tone(6), wallpaperDark.pageCanvas, "深色壁纸下画布必须是 background")
        assertEquals(tone(100), wallpaperLight.contentCard, "浅色壁纸下卡片必须是 surfaceContainerLowest")
        assertEquals(tone(94), wallpaperLight.pageCanvas, "浅色壁纸下画布必须是 surfaceContainer")
    }

    @Test fun everyMonetPaletteVariantAndModeKeepsCardsAboveTheCanvas() {
        MonetPalettes.all.forEach { palette ->
            MonetVariant.entries.forEach { variant ->
                listOf(false, true).forEach { dark ->
                    listOf(false, true).forEach { pureBlack ->
                        if (pureBlack && !dark) return@forEach
                        val scheme = palette.scheme(dark, pureBlack, variant)
                        assertLayering(scheme, "${palette.id}/${variant.name}/dark=$dark/black=$pureBlack")
                    }
                }
            }
        }
    }

    @Test fun monetLaddersStayMonotonicAndIsomorphicWithMaterialThree() {
        MonetPalettes.all.forEach { palette ->
            val light = palette.light
            val dark = palette.dark
            val black = palette.black
            // 浅色严格单调递减：100 > 97 > 92–94 > 90 > 87。
            val lightLadder = listOf(
                light.surfaceContainerLowest, light.surfaceContainerLow, light.surfaceContainer,
                light.surfaceContainerHigh, light.surfaceContainerHighest,
            ).map { lstarFromArgb(it.toArgb()) }
            assertTrue(
                lightLadder.zipWithNext().all { (first, next) -> first > next },
                "${palette.id} 浅色阶梯不单调：$lightLadder",
            )
            // 深色严格单调递增：4 < 10 < 15 < 20 < 26。
            val darkLadder = listOf(
                dark.surfaceContainerLowest, dark.surfaceContainerLow, dark.surfaceContainer,
                dark.surfaceContainerHigh, dark.surfaceContainerHighest,
            ).map { lstarFromArgb(it.toArgb()) }
            assertTrue(
                darkLadder.zipWithNext().all { (first, next) -> first < next },
                "${palette.id} 深色阶梯不单调：$darkLadder",
            )
            // 纯黑：底色纯黑，容器阶梯仍保留清晰层级。
            assertEquals(Color.Black, black.background, palette.id)
            assertEquals(Color.Black, black.surface, palette.id)
            assertTrue(black.surfaceContainer != Color.Black, "${palette.id}：纯黑下卡片容器不能也是纯黑")
        }
    }

    @Test fun pureBlackOnWallpaperKeepsTheSystemContainerLadder() {
        val wallpaperDark = darkColorScheme(
            background = tone(6), surface = tone(6),
            surfaceContainerLowest = tone(4), surfaceContainerLow = tone(10),
            surfaceContainer = tone(12), surfaceContainerHigh = tone(17),
            surfaceContainerHighest = tone(22),
        )
        val resolved = resolvePaletteScheme(
            wallpaperDark, null, darkTheme = true, increasedContrast = false, pureBlack = true,
            wallpaperColorActive = true,
        )
        assertEquals(Color.Black, resolved.background)
        assertEquals(Color.Black, resolved.surface)
        // 系统给的容器阶梯原样保留，卡片仍比纯黑底亮。
        assertEquals(tone(12), resolved.surfaceContainer)
        assertLayering(resolved, "wallpaper-dark+pureBlack")
    }

    private fun assertLayering(scheme: ColorScheme, tag: String) {
        val canvas = scheme.pageCanvas
        val card = scheme.contentCard
        val nested = scheme.nestedSurface
        val control = scheme.controlSurface
        // 浅色：卡片比画布更亮；深色 / 纯黑：卡片同样比画布更亮（绝不反转、绝不粘连）。
        val canvasL = lstarFromArgb(canvas.toArgb())
        val cardL = lstarFromArgb(card.toArgb())
        assertTrue(
            cardL > canvasL + 3.0,
            "$tag：contentCard(${cardL.toInt()}) 必须明显亮于 pageCanvas(${canvasL.toInt()})",
        )
        // 卡内次级槽必须与卡片本身可区分（不出现「白卡套近似白」）。
        val nestedL = lstarFromArgb(nested.toArgb())
        assertTrue(
            kotlin.math.abs(nestedL - cardL) >= 3.0,
            "$tag：nestedSurface($nestedL) 与 contentCard($cardL) 必须分层",
        )
        // 未选中控件与画布、卡片都拉开。
        val controlL = lstarFromArgb(control.toArgb())
        assertTrue(
            kotlin.math.abs(controlL - canvasL) >= 1.5 || kotlin.math.abs(controlL - cardL) >= 3.0,
            "$tag：controlSurface($controlL) 必须与画布($canvasL)/卡片($cardL) 拉开",
        )
    }

    private fun tone(value: Int): Color = Color(argbFromLstar(value.toDouble()))
}
