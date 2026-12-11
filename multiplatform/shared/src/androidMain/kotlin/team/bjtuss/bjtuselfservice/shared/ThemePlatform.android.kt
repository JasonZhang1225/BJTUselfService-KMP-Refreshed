package team.bjtuss.bjtuselfservice.shared

import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetVariant
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalettes
import team.bjtuss.bjtuselfservice.shared.feature.theme.relativeLuminance

/** 平台默认 = 「交大蓝」色卡；逐值相同，选中第一组色卡与不选色卡看不出差别。 */
private val LightColors: ColorScheme get() = MonetPalettes.brand.light
private val DarkColors: ColorScheme get() = MonetPalettes.brand.dark

private val HighContrastLightColors by lazy {
    LightColors.copy(
        primary = Color(0xFF00407A),
        onPrimary = Color.White,
        onBackground = Color.Black,
        onSurface = Color.Black,
        onSurfaceVariant = Color(0xFF20242A),
        outline = Color(0xFF3B424C),
        outlineVariant = Color(0xFF626A76),
    )
}

private val HighContrastDarkColors by lazy {
    DarkColors.copy(
        primary = Color(0xFFCFDFEF),
        onPrimary = Color(0xFF001D3A),
        onBackground = Color.White,
        onSurface = Color.White,
        onSurfaceVariant = Color(0xFFE1E3E8),
        outline = Color(0xFFC6CAD2),
        outlineVariant = Color(0xFF969CA7),
    )
}

@Composable
internal actual fun platformColorScheme(
    darkTheme: Boolean,
    dynamicColorEnabled: Boolean,
    increasedContrast: Boolean,
): ColorScheme {
    // 高对比优先于动态取色，保证系统「增强对比度」可访问。
    if (increasedContrast) {
        return if (darkTheme) HighContrastDarkColors else HighContrastLightColors
    }
    if (dynamicColorEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        return if (darkTheme) {
            dynamicDarkColorScheme(context)
        } else {
            dynamicLightColorScheme(context)
        }
    }
    return if (darkTheme) DarkColors else LightColors
}

actual fun platformSupportsDynamicColor(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

internal actual fun publishPlatformHostBackground(
    paletteId: String?, increasedContrast: Boolean, pureBlack: Boolean, darkThemeOverride: Boolean?,
    paletteVariant: MonetVariant,
) {
    // Android 窗口底色由 Compose Surface 铺满，没有需要同步的预绘制宿主底色。
}


@Composable
internal actual fun ApplyPlatformSystemBarAppearance(
    background: Color,
    windowMaterialEnabled: Boolean,
): Boolean {
    val view = LocalView.current
    val window = LocalContext.current.hostActivity()?.window ?: return false
    val controller = remember(window, view) { WindowCompat.getInsetsController(window, view) }
    val lightBackground = background.relativeLuminance() >= 0.18
    SideEffect {
        controller.isAppearanceLightStatusBars = lightBackground
        controller.isAppearanceLightNavigationBars = lightBackground
    }
    return false
}

private tailrec fun Context.hostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.hostActivity()
    else -> null
}
