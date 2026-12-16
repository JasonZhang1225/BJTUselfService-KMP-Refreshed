package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.lightColorScheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * 配色风格（MonetVariant）：持久化取值回退、解析优先级，以及 15 色卡 × 3 风格 × 浅/深/纯黑的关键对比度。
 * 风格只改配方，不改无障碍优先级：增强对比度与壁纸取色仍然压过风格。
 */
class MonetVariantTest {
    @Test fun settingRoundTripAndUnknownValuesFallBackToStandard() {
        assertEquals(3, MonetVariant.entries.size)
        MonetVariant.entries.forEach { variant ->
            assertEquals(variant, MonetVariant.fromSetting(variant.name), variant.name)
            assertTrue(variant.label.isNotBlank(), variant.name)
        }
        assertEquals(MonetVariant.STANDARD, MonetVariant.fromSetting(null))
        assertEquals(MonetVariant.STANDARD, MonetVariant.fromSetting(""))
        assertEquals(MonetVariant.STANDARD, MonetVariant.fromSetting("no-such-variant"))
    }

    @Test fun everyVariantProducesItsOwnSchemeForTheSamePalette() {
        val palette = MonetPalettes.byId("waterlily")!!
        val standard = palette.scheme(darkTheme = false, variant = MonetVariant.STANDARD)
        val contrasting = palette.scheme(darkTheme = false, variant = MonetVariant.CONTRASTING)
        val rich = palette.scheme(darkTheme = false, variant = MonetVariant.RICH)
        assertEquals(palette.light, standard)
        assertNotEquals(standard.secondary, contrasting.secondary, "撞色应换掉次色色相")
        assertNotEquals(standard.primary, rich.primary, "浓郁应抬高主色彩度")
        // 纯黑只在深色下生效，风格不改变这条规则。
        assertEquals(palette.black, palette.scheme(darkTheme = true, pureBlack = true, variant = MonetVariant.STANDARD))
        assertNotEquals(
            palette.scheme(darkTheme = true, pureBlack = true, variant = MonetVariant.RICH).background,
            palette.scheme(darkTheme = true, pureBlack = false, variant = MonetVariant.RICH).background,
        )
    }

    @Test fun resolutionAppliesVariantButKeepsAccessibilityPriority() {
        val platform = lightColorScheme()
        // 未选色卡且默认风格：完全走平台默认。
        assertEquals(
            platform,
            resolvePaletteScheme(platform, null, darkTheme = false, increasedContrast = false, pureBlack = false),
        )
        // 选中色卡时风格作用在所选色卡上。
        assertEquals(
            MonetPalettes.byId("waterlily")!!.scheme(false, false, MonetVariant.RICH),
            resolvePaletteScheme(
                platform, "waterlily", darkTheme = false, increasedContrast = false, pureBlack = false,
                paletteVariant = MonetVariant.RICH,
            ),
        )
        // 未选色卡时风格作用在默认交大蓝上。
        assertEquals(
            MonetPalettes.brand.scheme(false, false, MonetVariant.CONTRASTING),
            resolvePaletteScheme(
                platform, null, darkTheme = false, increasedContrast = false, pureBlack = false,
                paletteVariant = MonetVariant.CONTRASTING,
            ),
        )
        // 增强对比度与壁纸取色始终压过风格。
        assertEquals(
            platform,
            resolvePaletteScheme(
                platform, "waterlily", darkTheme = false, increasedContrast = true, pureBlack = false,
                paletteVariant = MonetVariant.RICH,
            ),
        )
        assertEquals(
            platform,
            resolvePaletteScheme(
                platform, "waterlily", darkTheme = false, increasedContrast = false, pureBlack = false,
                wallpaperColorActive = true, paletteVariant = MonetVariant.CONTRASTING,
            ),
        )
    }

    @Test fun everyPaletteAndVariantKeepsKeyTextContrast() {
        MonetPalettes.all.forEach { palette ->
            MonetVariant.entries.forEach { variant ->
                listOf(false, true).forEach { dark ->
                    listOf(false, true).forEach { pureBlack ->
                        if (pureBlack && !dark) return@forEach
                        val scheme = palette.scheme(dark, pureBlack, variant)
                        val tag = "${palette.id}/${variant.name}/dark=$dark/black=$pureBlack"
                        assertTrue(contrastRatio(scheme.onPrimary, scheme.primary) >= 4.5, "onPrimary $tag")
                        assertTrue(
                            contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5,
                            "onPrimaryContainer $tag",
                        )
                        assertTrue(
                            contrastRatio(scheme.onSecondaryContainer, scheme.secondaryContainer) >= 4.5,
                            "onSecondaryContainer $tag",
                        )
                        assertTrue(contrastRatio(scheme.onSurface, scheme.surface) >= 4.5, "onSurface $tag")
                        // 连接式选择未选中态：surfaceContainerHighest 上的正文。
                        assertTrue(
                            contrastRatio(scheme.onSurface, scheme.surfaceContainerHighest) >= 4.5,
                            "onSurface on surfaceContainerHighest $tag",
                        )
                    }
                }
            }
        }
    }
}
