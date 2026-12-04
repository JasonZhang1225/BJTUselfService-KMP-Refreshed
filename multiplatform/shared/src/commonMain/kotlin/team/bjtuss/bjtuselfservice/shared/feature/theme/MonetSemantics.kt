package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs

/**
 * 校园语义色：截止 / 已提交 / 即将开始 / 课程 / 实验 / 考试。
 *
 * 这些颜色**不随色卡变化**，但也不再是写死的十六进制：色相固定，明度按当前配色的中性表面
 * 现场求解，保证「标记 vs 表面 ≥ 3:1」「胶囊文字 vs 胶囊底 ≥ 4.5:1」，
 * 「胶囊底 vs 表面」也至少能看出差别。上一版写死的 `#16723B` / `#D5A000` 在深色表面上
 * 只有 1.6–2.3:1，正是「提醒色与背景融合」的来源。
 */
@Immutable
internal data class SemanticTone(
    /** 小圆点、色条、描边：与表面对比度 ≥ 3:1。 */
    val mark: Color,
    /** 胶囊 / 底色：彩度封顶 16，只做轻微提示，不铺成大色块。 */
    val container: Color,
    /** 胶囊文字：与 [container] 对比度 ≥ 4.5:1。 */
    val onContainer: Color,
)

@Immutable
internal data class MonetSemanticColors(
    /** 待提交 / 截止。 */
    val deadline: SemanticTone,
    /** 已提交 / 有利变化。 */
    val submitted: SemanticTone,
    /** 即将开始 / 进行中。 */
    val starting: SemanticTone,
    /** 课程日程。 */
    val course: SemanticTone,
    /** 实验。 */
    val lab: SemanticTone,
    /** 考试。 */
    val exam: SemanticTone,
    /** CITEL 题面来源。 */
    val citel: SemanticTone,
)

/** 语义色相（CAM16 色相 + 彩度）；明度由 [semanticTone] 按当前表面求解。 */
private val SEMANTIC_HUES = mapOf(
    "deadline" to (25.0 to 60.0),
    "submitted" to (145.0 to 48.0),
    "starting" to (85.0 to 70.0),
    "course" to (250.0 to 60.0),
    "lab" to (300.0 to 50.0),
    "exam" to (60.0 to 70.0),
    "citel" to (190.0 to 45.0),
)

/** 语义色相与主题主色太近时挪开，避免「绿色主题里的已提交绿」和主色糊成一片。 */
private const val HUE_CLASH_TOLERANCE = 22.0
private const val HUE_CLASH_SHIFT = 32.0

/** 朝远离主色的方向挪开，保证挪完一定离主色足够远（而不是从另一侧又撞上去）。 */
private fun clashFreeHue(hue: Double, primaryHue: Double): Double {
    val diff = ((hue - primaryHue + 540.0) % 360.0) - 180.0
    if (abs(diff) >= HUE_CLASH_TOLERANCE) return hue
    val direction = if (diff >= 0.0) 1.0 else -1.0
    return sanitizeDegrees(primaryHue + direction * (HUE_CLASH_TOLERANCE + HUE_CLASH_SHIFT))
}

/** 从 [start] 朝 [step] 方向找第一个满足对比度的明度；找不到时退回 [start]。 */
private fun toneMeeting(
    hue: Double,
    chroma: Double,
    background: Color,
    minimumContrast: Double,
    start: Int,
    step: Int,
): Int {
    var tone = start
    while (tone in 0..100) {
        val candidate = Color(argbFromHct(hue, chroma, tone.toDouble()))
        if (contrastRatio(candidate, background) >= minimumContrast) return tone
        tone += step
    }
    return start
}

private fun semanticTone(hue: Double, chroma: Double, surface: Color, dark: Boolean): SemanticTone {
    val markTone = toneMeeting(hue, chroma, surface, 3.0, if (dark) 78 else 40, if (dark) 1 else -1)
    val containerChroma = minOf(chroma, STATUS_CONTAINER_CHROMA_CAP)
    val containerTone = toneMeeting(hue, containerChroma, surface, 1.18, if (dark) 26 else 92, if (dark) 1 else -1)
    val container = Color(argbFromHct(hue, containerChroma, containerTone.toDouble()))
    val onContainerTone = toneMeeting(hue, chroma, container, 4.5, if (dark) 90 else 25, if (dark) 1 else -1)
    return SemanticTone(
        mark = Color(argbFromHct(hue, chroma, markTone.toDouble())),
        container = container,
        onContainer = Color(argbFromHct(hue, chroma, onContainerTone.toDouble())),
    )
}

/** 当前配色下的语义色；[scheme] 变化时重新求解。 */
internal fun semanticColorsFor(scheme: ColorScheme): MonetSemanticColors {
    val dark = scheme.background.relativeLuminance() < 0.5
    val primaryHue = hctFromArgb(scheme.primary.toArgb()).hue
    fun tone(name: String): SemanticTone {
        val (hue, chroma) = SEMANTIC_HUES.getValue(name)
        return semanticTone(clashFreeHue(hue, primaryHue), chroma, scheme.surface, dark)
    }
    return MonetSemanticColors(
        deadline = tone("deadline"),
        submitted = tone("submitted"),
        starting = tone("starting"),
        course = tone("course"),
        lab = tone("lab"),
        exam = tone("exam"),
        citel = tone("citel"),
    )
}

/** 页面里取语义色的入口：跟随当前主题，换色卡 / 切深浅 / 开纯黑都会重新求解。 */
@Composable
internal fun monetSemanticColors(): MonetSemanticColors {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) { semanticColorsFor(scheme) }
}
