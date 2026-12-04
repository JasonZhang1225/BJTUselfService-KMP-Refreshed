package team.bjtuss.bjtuselfservice.shared

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalettes
import team.bjtuss.bjtuselfservice.shared.feature.theme.monetSchemeFor

/** 平台默认 = 「交大蓝」色卡；逐值相同，选中第一组色卡与不选色卡看不出差别。 */
private val LightColors: ColorScheme get() = MonetPalettes.brand.light
private val DarkColors: ColorScheme get() = MonetPalettes.brand.dark

private val HighContrastLightColors = LightColors.copy(
    primary = Color(0xFF00407A),
    onPrimary = Color.White,
    onBackground = Color.Black,
    onSurface = Color.Black,
    onSurfaceVariant = Color(0xFF20242A),
    outline = Color(0xFF3B424C),
    outlineVariant = Color(0xFF626A76),
)

private val HighContrastDarkColors = DarkColors.copy(
    primary = Color(0xFFCFDFEF),
    onPrimary = Color(0xFF001D3A),
    onBackground = Color.White,
    onSurface = Color.White,
    onSurfaceVariant = Color(0xFFE1E3E8),
    outline = Color(0xFFC6CAD2),
    outlineVariant = Color(0xFF969CA7),
)

@Composable
internal actual fun platformColorScheme(
    darkTheme: Boolean,
    dynamicColorEnabled: Boolean,
    increasedContrast: Boolean,
): ColorScheme {
    // iOS 无 Material You 动态取色；开关忽略，仅品牌色 + 高对比。
    return when {
        darkTheme && increasedContrast -> HighContrastDarkColors
        darkTheme -> DarkColors
        increasedContrast -> HighContrastLightColors
        else -> LightColors
    }
}

actual fun platformSupportsDynamicColor(): Boolean = false

internal actual fun publishPlatformHostBackground(
    paletteId: String?,
    increasedContrast: Boolean,
    pureBlack: Boolean,
) {
    val light: Color
    val dark: Color
    if (increasedContrast) {
        light = HighContrastLightColors.background
        dark = HighContrastDarkColors.background
    } else {
        light = (monetSchemeFor(paletteId, darkTheme = false) ?: LightColors).background
        dark = (monetSchemeFor(paletteId, darkTheme = true, pureBlack = pureBlack) ?: DarkColors).background
    }
    IosHostBackground.publish(light = light, dark = dark)
}
