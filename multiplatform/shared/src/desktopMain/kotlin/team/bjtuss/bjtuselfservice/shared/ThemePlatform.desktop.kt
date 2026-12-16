package team.bjtuss.bjtuselfservice.shared

import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetVariant
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalettes
import team.bjtuss.bjtuselfservice.shared.system.DesktopWindowAppearance

/** 平台默认 = 「交大蓝」色卡；逐值相同，选中第一组色卡与不选色卡看不出差别。 */
internal val LightColors: ColorScheme get() = MonetPalettes.brand.light
internal val DarkColors: ColorScheme get() = MonetPalettes.brand.dark

internal val HighContrastLightColors = LightColors.copy(
    primary = Color(0xFF00407A),
    onPrimary = Color.White,
    onBackground = Color.Black,
    onSurface = Color.Black,
    onSurfaceVariant = Color(0xFF20242A),
    outline = Color(0xFF3B424C),
    outlineVariant = Color(0xFF626A76),
)

internal val HighContrastDarkColors = DarkColors.copy(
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
    // Desktop/macOS 固定品牌色；不提供动态取色。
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
    darkThemeOverride: Boolean?,
    paletteVariant: MonetVariant,
) {
    // 桌面窗口底色由 Compose Surface 铺满，没有需要同步的预绘制宿主底色。
}

@Composable
internal actual fun ApplyPlatformSystemBarAppearance(
    background: Color,
    windowMaterialEnabled: Boolean,
): Boolean {
    // 桌面窗口的 AWT/SkiaLayer 背景、DWM 边框、JBR 标题栏按钮深浅色与
    // macOS 侧边栏模糊 / Windows 11 云母都跟随应用主题与开关。
    return DesktopWindowAppearance.apply(background, windowMaterialEnabled)
}
