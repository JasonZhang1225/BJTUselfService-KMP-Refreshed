package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataActivityTheme

class PublicDataActivityThemeTest {
    @Test
    fun activityThemeOverridesOnlyAccentRolesAndPreservesWallpaperBackground() {
        val platform = lightColorScheme(
            primary = Color(0xFF0068B7),
            background = Color(0xFFE8F1F8),
            surface = Color(0xFFE8F1F8),
            surfaceContainerLowest = Color(0xFFFFFFFF),
            surfaceContainer = Color(0xFFDAE3EA),
        )
        val christmas = resolvePaletteScheme(
            platform, paletteId = null, darkTheme = false, increasedContrast = false, pureBlack = false,
            wallpaperColorActive = true, activityTheme = PublicDataActivityTheme.CHRISTMAS,
        )
        val changjinhu = resolvePaletteScheme(
            platform, paletteId = null, darkTheme = false, increasedContrast = false, pureBlack = false,
            wallpaperColorActive = true, activityTheme = PublicDataActivityTheme.CHANGJINHU,
        )
        assertNotEquals(christmas.primary, platform.primary)
        assertNotEquals(christmas.primary, changjinhu.primary)
        assertNotEquals(christmas.secondary, changjinhu.secondary)
        assertEquals(platform.background, christmas.background)
        assertEquals(platform.surface, christmas.surface)
        assertEquals(platform.surfaceContainerLowest, christmas.surfaceContainerLowest)
        assertEquals(platform.surfaceContainer, christmas.surfaceContainer)
        assertEquals(platform.background, changjinhu.background)
        assertEquals(platform.surfaceContainerLowest, changjinhu.surfaceContainerLowest)
        assertEquals(platform.onSurface, changjinhu.onSurface)
    }

    @Test
    fun activityThemeComposesOverUserPaletteWithoutMutatingSavedPreference() {
        val palette = MonetPalettes.byId("parliament")!!
        val platform = lightColorScheme()
        val base = resolvePaletteScheme(
            platform, paletteId = "parliament", darkTheme = false, increasedContrast = false, pureBlack = false,
        )
        val themed = resolvePaletteScheme(
            platform, paletteId = "parliament", darkTheme = false, increasedContrast = false, pureBlack = false,
            activityTheme = PublicDataActivityTheme.CHRISTMAS,
        )
        assertEquals(base.background, themed.background)
        assertEquals(base.surface, themed.surface)
        assertEquals(base.surfaceContainerHigh, themed.surfaceContainerHigh)
        assertEquals(palette.light.background, themed.background)
        assertNotEquals(base.primary, themed.primary)
        // 移除活动主题后原配色完全恢复。
        assertEquals(
            base,
            resolvePaletteScheme(
                platform, paletteId = "parliament", darkTheme = false, increasedContrast = false, pureBlack = false,
                activityTheme = null,
            ),
        )
    }

    @Test
    fun highContrastWinsOverActivityThemeAndPureBlackCanvasIsPreserved() {
        val highContrast = lightColorScheme(primary = Color(0xFF000000))
        val unchanged = resolvePaletteScheme(
            highContrast, paletteId = null, darkTheme = false, increasedContrast = true, pureBlack = false,
            activityTheme = PublicDataActivityTheme.CHRISTMAS,
        )
        assertEquals(highContrast, unchanged)

        val dark = darkColorScheme(background = Color(0xFF101010), surface = Color(0xFF101010))
        val themedBlack = resolvePaletteScheme(
            dark, paletteId = null, darkTheme = true, increasedContrast = false, pureBlack = true,
            wallpaperColorActive = true, activityTheme = PublicDataActivityTheme.CHRISTMAS,
        )
        assertEquals(Color.Black, themedBlack.background)
        assertEquals(Color.Black, themedBlack.surface)
        assertNotEquals(dark.primary, themedBlack.primary)
    }

    @Test
    fun bothActivityPalettesMaintainReadableCardAndDecorationContrastInLightAndDark() {
        for (theme in PublicDataActivityTheme.entries) {
            for (dark in listOf(false, true)) {
                val palette = publicDataActivityPalette(theme, dark)
                assertTrue(
                    contrastRatio(palette.onCardContainer, palette.cardContainer) >= 4.5,
                    "$theme dark=$dark card text contrast ${contrastRatio(palette.onCardContainer, palette.cardContainer)}",
                )
                assertTrue(
                    contrastRatio(palette.onCardAccent, palette.cardAccent) >= 4.5,
                    "$theme dark=$dark capsule contrast ${contrastRatio(palette.onCardAccent, palette.cardAccent)}",
                )
                assertTrue(
                    contrastRatio(palette.decoration, palette.cardContainer) >= 3.0,
                    "$theme dark=$dark decoration contrast ${contrastRatio(palette.decoration, palette.cardContainer)}",
                )
                assertNotEquals(palette.cardContainer, palette.onCardContainer)
            }
            val light = publicDataActivityPalette(theme, false)
            val dark = publicDataActivityPalette(theme, true)
            assertNotEquals(light.cardContainer, dark.cardContainer)
            assertTrue(light.cardContainer.relativeLuminance() > dark.cardContainer.relativeLuminance())
        }
        val christmas = publicDataActivityPalette(PublicDataActivityTheme.CHRISTMAS, false)
        val changjinhu = publicDataActivityPalette(PublicDataActivityTheme.CHANGJINHU, false)
        assertNotEquals(christmas.cardContainer, changjinhu.cardContainer)
        assertNotEquals(christmas.cardAccent, changjinhu.cardAccent)
    }

    @Test
    fun activityAccentRolesUseDifferentHuesForRedGreenAndIceBlueThemes() {
        val platform = lightColorScheme()
        val christmas = resolvePaletteScheme(
            platform, null, false, increasedContrast = false, pureBlack = false,
            activityTheme = PublicDataActivityTheme.CHRISTMAS,
        )
        val changjinhu = resolvePaletteScheme(
            platform, null, false, increasedContrast = false, pureBlack = false,
            activityTheme = PublicDataActivityTheme.CHANGJINHU,
        )
        // 圣诞主色偏红、副色偏绿；长津湖主色为低彩度冰蓝，与圣诞明显不同。
        val christmasPrimary = hctFromArgb(christmas.primary.toArgb())
        val christmasSecondary = hctFromArgb(christmas.secondary.toArgb())
        assertTrue(christmasPrimary.hue < 45.0 || christmasPrimary.hue > 340.0, "圣诞主色应偏红：$christmasPrimary")
        assertTrue(christmasSecondary.hue in 120.0..170.0, "圣诞副色应偏松绿：$christmasSecondary")
        val changjinPrimary = hctFromArgb(changjinhu.primary.toArgb())
        assertTrue(changjinPrimary.hue in 190.0..245.0, "长津湖主色应为冰蓝：$changjinPrimary")
        assertTrue(changjinPrimary.chroma < christmasPrimary.chroma, "长津湖主题应比圣诞更克制")
    }
}
