package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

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
    /** Text drawn directly on the supplied background, at least 4.5:1. */
    val text: Color,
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

/** Use the opaque, composited color underneath the mark or label. */
internal enum class SemanticRole(private val hue: Double, private val chroma: Double) {
    DEADLINE(25.0, 68.0),
    SUBMITTED(145.0, 54.0),
    STARTING(82.0, 64.0),
    COURSE(250.0, 60.0),
    LAB(300.0, 50.0),
    EXAM(60.0, 70.0),
    CITEL(190.0, 45.0);

    fun toneOn(background: Color): SemanticTone {
        val dark = prefersLightInk(background)
        val container = matchingColor(
            background, minOf(chroma, STATUS_CONTAINER_CHROMA_CAP), 1.18,
            start = if (dark) 26 else 92, lighter = dark,
        )
        return SemanticTone(
            mark = matchingColor(background, chroma, 3.0, if (dark) 78 else 40, dark),
            text = readableColor(background),
            container = container,
            onContainer = readableColor(container),
        )
    }

    private fun readableColor(background: Color): Color {
        val lighter = prefersLightInk(background)
        return matchingColor(background, chroma, 4.5, if (lighter) 86 else 30, lighter)
    }

    private fun matchingColor(
        background: Color,
        chroma: Double,
        minimumContrast: Double,
        start: Int,
        lighter: Boolean,
    ): Color {
        val tones = if (lighter) start..100 else start downTo 0
        for (tone in tones) {
            val color = Color(argbFromHct(hue, chroma, tone.toDouble()))
            if (contrastRatio(color, background) >= minimumContrast) return color
        }
        return if (lighter) Color.White else Color.Black
    }
}

/** At this luminance black and white have the same contrast; the stronger polarity reaches 4.5:1. */
private fun prefersLightInk(background: Color): Boolean = background.relativeLuminance() < 0.1791288

internal fun semanticColorsFor(scheme: ColorScheme, background: Color = scheme.surface): MonetSemanticColors =
    semanticColorsOn(background)

private fun semanticColorsOn(background: Color) = MonetSemanticColors(
    deadline = SemanticRole.DEADLINE.toneOn(background),
    submitted = SemanticRole.SUBMITTED.toneOn(background),
    starting = SemanticRole.STARTING.toneOn(background),
    course = SemanticRole.COURSE.toneOn(background),
    lab = SemanticRole.LAB.toneOn(background),
    exam = SemanticRole.EXAM.toneOn(background),
    citel = SemanticRole.CITEL.toneOn(background),
)

@Composable
internal fun rememberSemanticTone(role: SemanticRole, background: Color): SemanticTone =
    remember(role, background) { role.toneOn(background) }

@Composable
internal fun monetSemanticColors(background: Color = MaterialTheme.colorScheme.surface): MonetSemanticColors =
    remember(background) { semanticColorsOn(background) }
