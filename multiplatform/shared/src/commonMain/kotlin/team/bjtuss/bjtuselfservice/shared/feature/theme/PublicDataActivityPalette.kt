package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataActivityTheme

/**
 * 活动主题集中色板。
 *
 * 活动只作为**临时覆盖**：不写入用户偏好，不改页面圆角、排版、壁纸背景或浅深色表面阶梯；
 * 仅把现有 [ColorScheme] 的强调色角色替换成活动色，并为首页活动公告卡提供专用容器色。
 * 圣诞用克制的红绿配暖白；长津湖纪念用冰蓝、雪白与灰绿，避免节庆感。
 */
@Immutable
internal data class PublicDataActivityPalette(
    val theme: PublicDataActivityTheme,
    val dark: Boolean,
    val cardContainer: Color,
    val onCardContainer: Color,
    val cardAccent: Color,
    val onCardAccent: Color,
    val decoration: Color,
    val decorationSecondary: Color,
)

private fun hct(hue: Double, chroma: Double, tone: Double): Color =
    Color(argbFromHct(hue, chroma, tone))

private data class ActivityAccentSpec(
    val primaryHue: Double,
    val primaryChroma: Double,
    val secondaryHue: Double,
    val secondaryChroma: Double,
    val tertiaryHue: Double,
    val tertiaryChroma: Double,
    val cardHue: Double,
    val cardChroma: Double,
    val decorationHue: Double,
    val decorationChroma: Double,
    val decorationSecondaryHue: Double,
    val decorationSecondaryChroma: Double,
    val cardAccentHue: Double,
    val cardAccentChroma: Double,
)

private fun activityAccentSpec(theme: PublicDataActivityTheme): ActivityAccentSpec = when (theme) {
    PublicDataActivityTheme.CHRISTMAS -> ActivityAccentSpec(
        primaryHue = 25.0, primaryChroma = 58.0,
        secondaryHue = 148.0, secondaryChroma = 40.0,
        tertiaryHue = 75.0, tertiaryChroma = 26.0,
        cardHue = 161.0, cardChroma = 42.0,
        decorationHue = 148.0, decorationChroma = 36.0,
        decorationSecondaryHue = 25.0, decorationSecondaryChroma = 45.0,
        cardAccentHue = 25.0, cardAccentChroma = 52.0,
    )
    PublicDataActivityTheme.CHANGJINHU -> ActivityAccentSpec(
        primaryHue = 220.0, primaryChroma = 30.0,
        secondaryHue = 158.0, secondaryChroma = 16.0,
        tertiaryHue = 205.0, tertiaryChroma = 14.0,
        cardHue = 215.0, cardChroma = 8.0,
        decorationHue = 215.0, decorationChroma = 22.0,
        decorationSecondaryHue = 158.0, decorationSecondaryChroma = 14.0,
        cardAccentHue = 220.0, cardAccentChroma = 26.0,
    )
}

internal fun publicDataActivityAccentScheme(
    base: ColorScheme,
    theme: PublicDataActivityTheme,
    dark: Boolean,
): ColorScheme {
    val spec = activityAccentSpec(theme)
    fun accent(hue: Double, chroma: Double): AccentTones = if (dark) {
        AccentTones(
            primary = hct(hue, chroma, 80.0),
            onPrimary = hct(hue, chroma, 20.0),
            primaryContainer = hct(hue, chroma, 30.0),
            onPrimaryContainer = hct(hue, chroma, 90.0),
        )
    } else {
        AccentTones(
            primary = hct(hue, chroma, 40.0),
            onPrimary = hct(hue, chroma, 100.0),
            primaryContainer = hct(hue, chroma * 0.72, 91.0),
            onPrimaryContainer = hct(hue, chroma * 0.72, 12.0),
        )
    }
    val primary = accent(spec.primaryHue, spec.primaryChroma)
    val secondary = accent(spec.secondaryHue, spec.secondaryChroma)
    val tertiary = accent(spec.tertiaryHue, spec.tertiaryChroma)
    return base.copy(
        primary = primary.primary,
        onPrimary = primary.onPrimary,
        primaryContainer = primary.primaryContainer,
        onPrimaryContainer = primary.onPrimaryContainer,
        secondary = secondary.primary,
        onSecondary = secondary.onPrimary,
        secondaryContainer = secondary.primaryContainer,
        onSecondaryContainer = secondary.onPrimaryContainer,
        tertiary = tertiary.primary,
        onTertiary = tertiary.onPrimary,
        tertiaryContainer = tertiary.primaryContainer,
        onTertiaryContainer = tertiary.onPrimaryContainer,
    )
}

private data class AccentTones(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
)

internal fun ColorScheme.withPublicDataActivityTheme(
    theme: PublicDataActivityTheme?,
    darkTheme: Boolean,
): ColorScheme {
    if (theme == null) return this
    return publicDataActivityAccentScheme(this, theme, darkTheme)
}

internal fun publicDataActivityPalette(
    theme: PublicDataActivityTheme,
    dark: Boolean,
): PublicDataActivityPalette {
    val spec = activityAccentSpec(theme)
    if (theme == PublicDataActivityTheme.CHRISTMAS) {
        return PublicDataActivityPalette(
            theme = theme,
            dark = dark,
            cardContainer = if (dark) Color(0xFF073E32) else Color(0xFF11604A),
            onCardContainer = Color(0xFFFFF8E9),
            cardAccent = Color(0xFFFFDF91),
            onCardAccent = Color(0xFF632213),
            decoration = Color(0xFFA7E4BE),
            decorationSecondary = Color(0xFFFF6966),
        )
    }
    return if (dark) {
        PublicDataActivityPalette(
            theme = theme,
            dark = true,
            cardContainer = hct(spec.cardHue, spec.cardChroma, 20.0),
            onCardContainer = hct(spec.cardHue, 10.0, 92.0),
            cardAccent = hct(spec.cardAccentHue, spec.cardAccentChroma, 78.0),
            onCardAccent = hct(spec.cardAccentHue, spec.cardAccentChroma, 20.0),
            decoration = hct(spec.decorationHue, spec.decorationChroma, 78.0),
            decorationSecondary = hct(spec.decorationSecondaryHue, spec.decorationSecondaryChroma, 78.0),
        )
    } else {
        PublicDataActivityPalette(
            theme = theme,
            dark = false,
            cardContainer = hct(spec.cardHue, spec.cardChroma, 96.0),
            onCardContainer = hct(spec.cardHue, 16.0, 18.0),
            cardAccent = hct(spec.cardAccentHue, spec.cardAccentChroma, 40.0),
            onCardAccent = hct(spec.cardAccentHue, spec.cardAccentChroma, 100.0),
            decoration = hct(spec.decorationHue, spec.decorationChroma, 38.0),
            decorationSecondary = hct(spec.decorationSecondaryHue, spec.decorationSecondaryChroma, 42.0),
        )
    }
}

internal val LocalPublicDataActivityPalette = staticCompositionLocalOf<PublicDataActivityPalette?> { null }
