package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import team.bjtuss.bjtuselfservice.shared.platformColorScheme

/**
 * 根主题实际使用的配色：在平台默认配色之上叠加用户选择的莫奈色卡。
 *
 * - [paletteId] 为 null 或未知 id 时完全走平台默认，行为与加入色卡之前一致。
 * - 系统「增强对比度」开启时回落到各端现有的高对比方案（色卡不参与），
 *   这样系统无障碍开关始终压过装饰性配色。
 */
@Composable
internal fun resolveColorScheme(
    paletteId: String?,
    darkTheme: Boolean,
    dynamicColorEnabled: Boolean,
    increasedContrast: Boolean,
): ColorScheme {
    val platform = platformColorScheme(
        darkTheme = darkTheme,
        dynamicColorEnabled = dynamicColorEnabled,
        increasedContrast = increasedContrast,
    )
    if (increasedContrast) return platform
    return monetSchemeFor(paletteId, darkTheme) ?: platform
}
