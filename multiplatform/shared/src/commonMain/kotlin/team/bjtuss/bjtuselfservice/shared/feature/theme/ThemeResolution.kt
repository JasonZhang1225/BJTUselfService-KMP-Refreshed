package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataActivityTheme
import team.bjtuss.bjtuselfservice.shared.platformColorScheme
import team.bjtuss.bjtuselfservice.shared.platformSupportsDynamicColor

/**
 * 根主题实际使用的配色：在平台默认配色之上叠加用户选择的莫奈色卡。
 *
 * 未选择有效色卡时，莫奈配方应用于默认的交大蓝。壁纸取色与增强对比度由平台提供。
 * - [pureBlack] 只在深色下生效：页面底色压成纯黑，容器层整体下移，保留卡片层级。
 * - 系统「增强对比度」开启时回落到各端现有的高对比方案（色卡与活动主题不参与），
 *   这样系统无障碍开关始终压过装饰性配色。
 * - [activityTheme] 是临时的活动强调色覆盖：只替换强调色角色，保留用户色卡/壁纸背景、
 *   表面阶梯与浅深色适配；不修改任何已保存的外观偏好。
 */
@Composable
internal fun resolveColorScheme(
    paletteId: String?,
    darkTheme: Boolean,
    dynamicColorEnabled: Boolean,
    increasedContrast: Boolean,
    pureBlack: Boolean = false,
    paletteVariant: MonetVariant = MonetVariant.STANDARD,
    activityTheme: PublicDataActivityTheme? = null,
): ColorScheme {
    val wallpaperActive = platformSupportsDynamicColor() && dynamicColorEnabled && MonetPalettes.byId(paletteId) == null
    val platform = platformColorScheme(
        darkTheme = darkTheme,
        dynamicColorEnabled = wallpaperActive,
        increasedContrast = increasedContrast,
    )
    return resolvePaletteScheme(
        platform, paletteId, darkTheme, increasedContrast, pureBlack,
        wallpaperColorActive = wallpaperActive,
        paletteVariant = paletteVariant,
        activityTheme = activityTheme,
    )
}

internal fun resolvePaletteScheme(
    platform: ColorScheme,
    paletteId: String?,
    darkTheme: Boolean,
    increasedContrast: Boolean,
    pureBlack: Boolean,
    wallpaperColorActive: Boolean = false,
    paletteVariant: MonetVariant = MonetVariant.STANDARD,
    activityTheme: PublicDataActivityTheme? = null,
): ColorScheme {
    if (increasedContrast) return platform
    val base = when {
        // 壁纸取色由系统路径主导；纯黑仍然要生效：只压黑画布，保留系统给的容器阶梯。
        wallpaperColorActive -> if (pureBlack && darkTheme) platform.withPureBlackCanvas() else platform
        else -> {
            val palette = MonetPalettes.byId(paletteId)
            if (palette == null && paletteVariant == MonetVariant.STANDARD && !(pureBlack && darkTheme)) {
                platform
            } else {
                (palette ?: MonetPalettes.brand).scheme(darkTheme, pureBlack, paletteVariant)
            }
        }
    }
    return base.withPublicDataActivityTheme(activityTheme, darkTheme)
}

/**
 * 纯黑画布：只把页面底色压成 `#000000`，容器阶梯原样保留。
 *
 * Android 壁纸取色下系统已经给出 4 / 10 / 12 / 17 / 22 的阶梯，
 * `ExpressiveSurfaces.contentCard` 深色取 `surfaceContainer`（约 tone 12），
 * 因此纯黑底上卡片依然清晰可见，不会退化成「比底更黑」。
 */
internal fun ColorScheme.withPureBlackCanvas(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
)
