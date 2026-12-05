package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Dispatchers
import team.bjtuss.bjtuselfservice.shared.DarkColors
import team.bjtuss.bjtuselfservice.shared.HighContrastDarkColors
import team.bjtuss.bjtuselfservice.shared.HighContrastLightColors
import team.bjtuss.bjtuselfservice.shared.LightColors
import team.bjtuss.bjtuselfservice.shared.publishPlatformHostBackground
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 桌面端验证装配规则：`paletteId = null` 时行为与加入色卡之前完全一致，
 * 增强对比度始终压过色卡，「交大蓝」与平台默认逐值相同。
 */
class ThemeResolutionDesktopTest {
    @Test fun nullPaletteKeepsPlatformDefault() {
        assertEquals(roles(LightColors), roles(resolve(null, darkTheme = false, increasedContrast = false)))
        assertEquals(roles(DarkColors), roles(resolve(null, darkTheme = true, increasedContrast = false)))
    }

    @Test fun brandPaletteEqualsPlatformDefault() {
        assertEquals(roles(LightColors), roles(resolve(MonetPalettes.BRAND_ID, darkTheme = false, increasedContrast = false)))
        assertEquals(roles(DarkColors), roles(resolve(MonetPalettes.BRAND_ID, darkTheme = true, increasedContrast = false)))
    }

    @Test fun selectedPaletteOverridesPlatformDefault() {
        val palette = MonetPalettes.byId("waterlily")!!
        assertEquals(roles(palette.light), roles(resolve("waterlily", darkTheme = false, increasedContrast = false)))
        assertEquals(roles(palette.dark), roles(resolve("waterlily", darkTheme = true, increasedContrast = false)))
    }

    @Test fun increasedContrastWinsOverPalette() {
        assertEquals(
            roles(HighContrastLightColors),
            roles(resolve("waterlily", darkTheme = false, increasedContrast = true)),
        )
        assertEquals(
            roles(HighContrastDarkColors),
            roles(resolve("waterlily", darkTheme = true, increasedContrast = true)),
        )
    }

    @Test fun unknownPaletteIdFallsBackToPlatformDefault() {
        assertEquals(roles(LightColors), roles(resolve("no-such-palette", darkTheme = false, increasedContrast = false)))
    }

    @Test fun pureBlackOnlyAffectsDarkAndKeepsTheDefaultPalette() {
        // 不选色卡时平台默认就是交大蓝，纯黑要作用在它上面。
        assertEquals(roles(MonetPalettes.brand.black), roles(resolve(null, darkTheme = true, increasedContrast = false, pureBlack = true)))
        // 浅色下纯黑不生效。
        assertEquals(roles(LightColors), roles(resolve(null, darkTheme = false, increasedContrast = false, pureBlack = true)))
        // 选中色卡时纯黑作用在所选色卡上。
        assertEquals(
            roles(MonetPalettes.byId("waterlily")!!.black),
            roles(resolve("waterlily", darkTheme = true, increasedContrast = false, pureBlack = true)),
        )
        // 增强对比度始终压过纯黑。
        assertEquals(
            roles(HighContrastDarkColors),
            roles(resolve("waterlily", darkTheme = true, increasedContrast = true, pureBlack = true)),
        )
    }

    @Test fun hostAndComposeShareDefaultOledAndWallpaperPriority() {
        val platform = DarkColors.copy(background = Color.Blue)
        assertEquals(
            Color.Black,
            resolvePaletteScheme(platform, null, true, increasedContrast = false, pureBlack = true).background,
        )
        // 壁纸取色 + 纯黑：只压黑画布，系统给的容器阶梯原样保留（卡片仍比纯黑底亮）。
        val wallpaperOled = resolvePaletteScheme(
            platform, null, true, increasedContrast = false, pureBlack = true, wallpaperColorActive = true,
        )
        assertEquals(Color.Black, wallpaperOled.background)
        assertEquals(Color.Black, wallpaperOled.surface)
        assertEquals(platform.surfaceContainer, wallpaperOled.surfaceContainer)
        // 壁纸取色 + 非纯黑：平台底色原样保留。
        assertEquals(
            Color.Blue,
            resolvePaletteScheme(platform, null, true, increasedContrast = false, pureBlack = false,
                wallpaperColorActive = true).background,
        )
        assertEquals(
            HighContrastDarkColors.background,
            resolvePaletteScheme(HighContrastDarkColors, null, true, increasedContrast = true, pureBlack = true).background,
        )
    }

    @Test fun desktopHostBackgroundPublishIsANoOp() {
        // 桌面窗口底色由 Compose Surface 铺满；只要求不抛异常。
        publishPlatformHostBackground("waterlily", increasedContrast = false)
        publishPlatformHostBackground(null, increasedContrast = true, pureBlack = true)
    }

    private fun resolve(
        paletteId: String?,
        darkTheme: Boolean,
        increasedContrast: Boolean,
        pureBlack: Boolean = false,
    ): ColorScheme {
        lateinit var scheme: ColorScheme
        val scene = ImageComposeScene(
            width = 32,
            height = 32,
            density = Density(1f),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            scheme = resolveColorScheme(
                paletteId = paletteId,
                darkTheme = darkTheme,
                dynamicColorEnabled = false,
                increasedContrast = increasedContrast,
                pureBlack = pureBlack,
            )
        }
        try {
            repeat(3) { scene.render() }
        } finally {
            scene.close()
        }
        return scheme
    }

    private fun roles(scheme: ColorScheme): List<Pair<String, Color>> = listOf(
        "primary" to scheme.primary,
        "onPrimary" to scheme.onPrimary,
        "primaryContainer" to scheme.primaryContainer,
        "onPrimaryContainer" to scheme.onPrimaryContainer,
        "inversePrimary" to scheme.inversePrimary,
        "secondary" to scheme.secondary,
        "onSecondary" to scheme.onSecondary,
        "secondaryContainer" to scheme.secondaryContainer,
        "onSecondaryContainer" to scheme.onSecondaryContainer,
        "tertiary" to scheme.tertiary,
        "onTertiary" to scheme.onTertiary,
        "tertiaryContainer" to scheme.tertiaryContainer,
        "onTertiaryContainer" to scheme.onTertiaryContainer,
        "background" to scheme.background,
        "onBackground" to scheme.onBackground,
        "surface" to scheme.surface,
        "onSurface" to scheme.onSurface,
        "surfaceVariant" to scheme.surfaceVariant,
        "onSurfaceVariant" to scheme.onSurfaceVariant,
        "surfaceTint" to scheme.surfaceTint,
        "inverseSurface" to scheme.inverseSurface,
        "inverseOnSurface" to scheme.inverseOnSurface,
        "error" to scheme.error,
        "onError" to scheme.onError,
        "errorContainer" to scheme.errorContainer,
        "onErrorContainer" to scheme.onErrorContainer,
        "outline" to scheme.outline,
        "outlineVariant" to scheme.outlineVariant,
        "scrim" to scheme.scrim,
        "surfaceBright" to scheme.surfaceBright,
        "surfaceDim" to scheme.surfaceDim,
        "surfaceContainer" to scheme.surfaceContainer,
        "surfaceContainerHigh" to scheme.surfaceContainerHigh,
        "surfaceContainerHighest" to scheme.surfaceContainerHighest,
        "surfaceContainerLow" to scheme.surfaceContainerLow,
        "surfaceContainerLowest" to scheme.surfaceContainerLowest,
    )
}
