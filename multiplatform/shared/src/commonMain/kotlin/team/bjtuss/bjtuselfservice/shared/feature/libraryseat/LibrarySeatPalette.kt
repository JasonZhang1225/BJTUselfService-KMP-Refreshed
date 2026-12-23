package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import team.bjtuss.bjtuselfservice.shared.feature.theme.argbFromHct
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.contrastRatio
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.isDarkSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface

/**
 * 单个座位状态的完整色彩组：图例、数字胶囊、占比条与 2D 座位平面图全部共用同一套求解结果，
 * 保证全页任意位置色相与明暗完全一致，并在全部 15 套莫奈色卡、浅/深/纯黑模式与壁纸动态取色下
 * 严格满足对比度与可辨识度。
 */
@Immutable
internal data class SeatStatusSwatch(
    /** 胶囊填充色（图例胶囊与数字胶囊像素级一致）。 */
    val capsuleBg: Color,
    /** 胶囊内文字色（与 [capsuleBg] 对比度 ≥ 5.0:1）。 */
    val capsuleFg: Color,
    /** 胶囊细描边色（防止同色系莫奈底色下胶囊边缘融进背景）。 */
    val capsuleBorder: Color,
    /** 占比条段色、图例小圆点色与 2D 平面图座位色（与全部卡片表面对比度 ≥ 3.0:1）。 */
    val bar: Color,
    /** 平面图放大后写在 [bar] 色块内的座号文字色（与 [bar] 对比度 ≥ 4.5:1）。 */
    val onBar: Color,
)

/**
 * 已选座位的固定语义蓝色（不随 App 主题色变化）。
 *
 * 无论粉色/绿色/黄色等主题色，已选座位都固定使用这套高辨识度蓝色，避免与
 * 可选（绿）、待签（黄）、已签（红粉）撞色；蓝底座号统一使用白色。
 */
@Immutable
internal data class SeatSelectedPalette(
    /** 平面图选中方块与空座号选中胶囊的填充色。 */
    val fill: Color,
    /** 紧贴已选座位外缘的高亮描边色。 */
    val ring: Color,
    /** 选中提示文字（右上角「选中 203号」与状态行）颜色。 */
    val text: Color,
    /** 蓝底上的座号文字色。 */
    val onFill: Color,
)

@Immutable
internal data class SeatStatusPalette(
    val isDark: Boolean,
    val selectedSlotBg: Color,
    /** 已选座位固定语义蓝色（不跟随主题色）。 */
    val pickedSeat: SeatSelectedPalette,
    val disabledSlotBg: Color,
    val totalBg: Color,
    val totalFg: Color,
    val totalBorder: Color,
    /** 绿：可选（未预约）。 */
    val available: SeatStatusSwatch,
    /** 琥珀黄：待签到（已预约未签到）。 */
    val waitCheckIn: SeatStatusSwatch,
    /** 红：已签到（含暂离）。 */
    val checkedIn: SeatStatusSwatch,
    /** 中性灰：被监督（低彩度中性色，不随暖黄/红/绿莫奈底色偏色）。 */
    val supervised: SeatStatusSwatch,
    val barTrack: Color,
)

@Composable
internal fun rememberSeatStatusPalette(): SeatStatusPalette {
    val colors = MaterialTheme.colorScheme
    return remember(colors) { seatStatusPaletteFor(colors) }
}

/**
 * 基于当前 [ColorScheme] 一次性求解全页座位语义色板。
 *
 * 关键不变量：
 * 1. 所有卡片表面（[ColorScheme.contentCard]、[ColorScheme.nestedSurface]、选中行合成底色）
 *    共同参与对比度约束，确保图例、概览行、选中行、房间卡片与详情弹层使用完全同一套色值；
 * 2. 选中行底色为不透明合成色，永远保持与当前主题一致的明暗极性，绝不触发胶囊反色；
 * 3. 「监督」使用纯低彩度中性灰（chroma = 4），在暖黄/绿/红等高饱和莫奈色卡上也能清晰辨识为灰色，
 *    不再像 `controlSurface` 那样融进浅米色卡片底面。
 */
internal fun seatStatusPaletteFor(colors: ColorScheme): SeatStatusPalette {
    val dark = colors.isDarkSurface
    val cardBg = colors.contentCard
    val slotBg = colors.nestedSurface
    val selectedSlotBg = colors.primary.copy(alpha = if (dark) 0.14f else 0.08f).compositeOver(cardBg)
    val disabledSlotBg = slotBg.copy(alpha = 0.65f).compositeOver(cardBg)
    val checkSurfaces = listOf(cardBg, slotBg, selectedSlotBg)

    return SeatStatusPalette(
        isDark = dark,
        selectedSlotBg = selectedSlotBg,
        pickedSeat = seatSelectedPaletteFor(dark),
        disabledSlotBg = disabledSlotBg,
        totalBg = slotBg,
        totalFg = colors.onSurface,
        totalBorder = colors.outlineVariant,
        available = solveSeatSwatch(
            hue = 145.0,
            capsuleChroma = if (dark) 24.0 else 28.0,
            barChroma = 56.0,
            surfaces = checkSurfaces,
            dark = dark,
            minCapsuleContrast = if (dark) 1.28 else 1.14,
            lightCapsuleStart = 88,
            darkCapsuleStart = 28,
            lightBarStart = 44,
            darkBarStart = 76,
        ),
        waitCheckIn = solveSeatSwatch(
            hue = 72.0,
            capsuleChroma = if (dark) 26.0 else 32.0,
            barChroma = 68.0,
            surfaces = checkSurfaces,
            dark = dark,
            minCapsuleContrast = if (dark) 1.28 else 1.14,
            lightCapsuleStart = 88,
            darkCapsuleStart = 28,
            lightBarStart = 50,
            darkBarStart = 78,
        ),
        checkedIn = solveSeatSwatch(
            hue = 25.0,
            capsuleChroma = if (dark) 26.0 else 30.0,
            barChroma = 68.0,
            surfaces = checkSurfaces,
            dark = dark,
            minCapsuleContrast = if (dark) 1.28 else 1.14,
            lightCapsuleStart = 88,
            darkCapsuleStart = 28,
            lightBarStart = 46,
            darkBarStart = 74,
        ),
        supervised = solveSeatSwatch(
            hue = 240.0,
            capsuleChroma = 4.0,
            barChroma = 6.0,
            surfaces = checkSurfaces,
            dark = dark,
            minCapsuleContrast = if (dark) 1.32 else 1.26,
            lightCapsuleStart = 83,
            darkCapsuleStart = 30,
            lightBarStart = 48,
            darkBarStart = 66,
        ),
        barTrack = colors.controlSurface,
    )
}

/** 浅色固定语义蓝：白字对比度 ≥ 5.0:1，深色固定语义蓝：在深色底面更醒目。 */
internal val SeatSelectedPaletteLight = SeatSelectedPalette(
    fill = Color(0xFF2563EB),
    ring = Color(0xFF007AFF),
    text = Color(0xFF2563EB),
    onFill = Color.White,
)

internal val SeatSelectedPaletteDark = SeatSelectedPalette(
    fill = Color(0xFF3B82F6),
    ring = Color(0xFF4DA3FF),
    text = Color(0xFF4DA3FF),
    onFill = Color.White,
)

internal fun seatSelectedPaletteFor(dark: Boolean): SeatSelectedPalette =
    if (dark) SeatSelectedPaletteDark else SeatSelectedPaletteLight

private fun solveSeatSwatch(
    hue: Double,
    capsuleChroma: Double,
    barChroma: Double,
    surfaces: List<Color>,
    dark: Boolean,
    minCapsuleContrast: Double,
    lightCapsuleStart: Int,
    darkCapsuleStart: Int,
    lightBarStart: Int,
    darkBarStart: Int,
): SeatStatusSwatch {
    val capsuleBg = solveAgainstAll(
        hue = hue,
        chroma = capsuleChroma,
        surfaces = surfaces,
        minContrast = minCapsuleContrast,
        startTone = if (dark) darkCapsuleStart else lightCapsuleStart,
        lighter = dark,
    )
    val capsuleFg = solveTextOn(
        hue = hue,
        chroma = if (capsuleChroma <= 6.0) 6.0 else minOf(barChroma, 52.0),
        background = capsuleBg,
        minContrast = 5.0,
        lighter = dark,
    )
    val bar = solveAgainstAll(
        hue = hue,
        chroma = barChroma,
        surfaces = surfaces,
        minContrast = 3.0,
        startTone = if (dark) darkBarStart else lightBarStart,
        lighter = dark,
    )
    val darkInk = Color(0xFF141414)
    val lightInk = Color.White
    val onBar = if (contrastRatio(lightInk, bar) >= contrastRatio(darkInk, bar)) lightInk else darkInk
    val capsuleBorder = bar.copy(alpha = if (dark) 0.36f else 0.26f)
    return SeatStatusSwatch(
        capsuleBg = capsuleBg,
        capsuleFg = capsuleFg,
        capsuleBorder = capsuleBorder,
        bar = bar,
        onBar = onBar,
    )
}

private fun solveAgainstAll(
    hue: Double,
    chroma: Double,
    surfaces: List<Color>,
    minContrast: Double,
    startTone: Int,
    lighter: Boolean,
): Color {
    val tones = if (lighter) startTone..98 else startTone downTo 10
    for (tone in tones) {
        val candidate = Color(argbFromHct(hue, chroma, tone.toDouble()))
        if (surfaces.all { contrastRatio(candidate, it) >= minContrast }) {
            return candidate
        }
    }
    val fallbackTone = if (lighter) 92.0 else 22.0
    return Color(argbFromHct(hue, chroma, fallbackTone))
}

private fun solveTextOn(
    hue: Double,
    chroma: Double,
    background: Color,
    minContrast: Double,
    lighter: Boolean,
): Color {
    val tones = if (lighter) 86..100 else 30 downTo 0
    for (tone in tones) {
        val candidate = Color(argbFromHct(hue, chroma, tone.toDouble()))
        if (contrastRatio(candidate, background) >= minContrast) {
            return candidate
        }
    }
    return if (lighter) Color.White else Color.Black
}
