package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import team.bjtuss.bjtuselfservice.shared.platformColorScheme
import team.bjtuss.bjtuselfservice.shared.platformSupportsDynamicColor

/**
 * 根主题实际使用的配色：在平台默认配色之上叠加用户选择的莫奈色卡。
 *
 * - [paletteId] 为 null 或未知 id 时完全走平台默认，行为与加入色卡之前一致
 *   （平台默认本身就是「交大蓝」色卡，所以两者视觉上等价）。
 * - [pureBlack] 只在深色下生效：页面底色压成纯黑，容器层整体下移，保留卡片层级。
 * - 系统「增强对比度」开启时回落到各端现有的高对比方案（色卡不参与），
 *   这样系统无障碍开关始终压过装饰性配色。
 */
@Composable
internal fun resolveColorScheme(
    paletteId: String?,
    darkTheme: Boolean,
    dynamicColorEnabled: Boolean,
    increasedContrast: Boolean,
    pureBlack: Boolean = false,
): ColorScheme {
    val platform = platformColorScheme(
        darkTheme = darkTheme,
        dynamicColorEnabled = dynamicColorEnabled,
        increasedContrast = increasedContrast,
    )
    if (increasedContrast) return platform
    MonetPalettes.byId(paletteId)?.let { return it.scheme(darkTheme, pureBlack) }
    // 没有选色卡时平台默认就是交大蓝；纯黑要作用在它上面（Android 壁纸取色期间不参与）。
    val wallpaperColorActive = platformSupportsDynamicColor() && dynamicColorEnabled
    if (pureBlack && darkTheme && !wallpaperColorActive) return MonetPalettes.brand.black
    return platform
}
