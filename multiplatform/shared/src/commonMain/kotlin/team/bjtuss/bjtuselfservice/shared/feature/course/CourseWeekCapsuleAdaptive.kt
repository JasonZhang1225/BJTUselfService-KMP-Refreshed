package team.bjtuss.bjtuselfservice.shared.feature.course

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 周次切换胶囊的三档排版：
 * - [WeekCapsuleMode.FULL]：完整态（宽屏 / 宽度足够）——主文案 + 日期区间副文案，本周再带「· 本周」；
 * - [WeekCapsuleMode.COMPACT]：紧凑态——完整态按默认字号放不下时省略日期区间（下方周一至周日
 *   表头已有完整日期），本周显示「第 X 周 本周」，非本周只居中显示「第 X 周」；
 * - [WeekCapsuleMode.COMPACT_TIGHT]：兜底微调——极窄屏 / 大字号 / 双位数周次下紧凑态仍放不下时，
 *   主/副字号各缩 1–2sp 并适度收紧水平内边距。
 * 决策只依据 TextMeasurer 实测宽度，不按设备类型硬编码；任何一档都绝不出现省略号。
 */
internal enum class WeekCapsuleMode { FULL, COMPACT, COMPACT_TIGHT }

/** 一档排版参数：主/副字号（完整态副文案与徽标沿用副字号档）与水平内边距、文案间距。 */
internal data class WeekCapsuleStep(
    val mainFontSize: TextUnit,
    val secondaryFontSize: TextUnit,
    val horizontalPadding: Dp,
    val gap: Dp,
)

/** 选档结果：渲染器与测试共用同一份参数，保证「实测放得下」与实际布局一致。 */
internal data class WeekCapsulePlan(val mode: WeekCapsuleMode, val step: WeekCapsuleStep)

/**
 * 档位表：默认档 + 两档微调 + 极窄兜底。
 * - 前两档只缩 1–2sp、内边距 10→8（DESIGN §8 允许的间距）；
 * - 第三档起水平内边距收到 4.dp（不再继续吃文字空间）；
 * - 仍放不下时按 0.5sp 步进继续缩短，主文最低 11sp、副文最低 8sp。
 * 默认字号下 360–393dp 手机停在第三档即可完整显示；更极端的大字号才继续缩到下限。
 */
internal fun weekCapsuleSteps(mainFontSize: TextUnit, secondaryFontSize: TextUnit): List<WeekCapsuleStep> {
    fun shrink(size: TextUnit, delta: Float) = TextUnit(size.value - delta, size.type)
    val steps = mutableListOf(
        WeekCapsuleStep(mainFontSize, secondaryFontSize, 10.dp, 6.dp),
        WeekCapsuleStep(shrink(mainFontSize, 1f), shrink(secondaryFontSize, 1f), 8.dp, 6.dp),
        WeekCapsuleStep(shrink(mainFontSize, 2f), shrink(secondaryFontSize, 2f), 4.dp, 4.dp),
    )
    var mainValue = mainFontSize.value - 2f
    var secondaryValue = secondaryFontSize.value - 2f
    while (mainValue > 11f || secondaryValue > 8f) {
        mainValue = (mainValue - 0.5f).coerceAtLeast(11f)
        secondaryValue = (secondaryValue - 0.5f).coerceAtLeast(8f)
        steps += WeekCapsuleStep(
            TextUnit(mainValue, mainFontSize.type),
            TextUnit(secondaryValue, secondaryFontSize.type),
            4.dp,
            4.dp,
        )
    }
    return steps
}

/** 决策保留的防抖安全边距：比「刚好塞满」更早降档，避免 1.dp 宽度抖动导致来回切换。 */
internal val WeekCapsuleFitMargin = 2.dp

/** 非本周「回本周」徽标的水平内边距（决策时计入徽标占宽）。 */
internal val WeekCapsuleBadgeHorizontalPadding = 8.dp

/**
 * 纯函数决策（便于单测）：用 [textMeasurer] 实测各档宽度，按 完整 → 紧凑 → 微调 选档。
 * 完整态只按默认字号评估：放不下（哪怕差一点）就按规格省略日期，不为日期缩字号；
 * 返回的档位保证文字连同该档左右内边距一起放得下；三档都放不下时取最小档兜底，
 * 渲染用 Clip 裁切，不出现省略号。
 *
 * [containerWidth] 是胶囊自身的完整宽度（含内边距），决策内部按各档内边距折算内容宽度。
 */
internal fun resolveWeekCapsulePlan(
    containerWidth: Dp,
    mainText: String,
    fullSecondaryText: String?,
    compactSecondaryText: String?,
    showBadge: Boolean,
    mainStyle: TextStyle,
    secondaryStyle: TextStyle,
    textMeasurer: TextMeasurer,
    density: Density,
): WeekCapsulePlan {
    fun measuredWidth(text: String, style: TextStyle): Dp =
        with(density) { textMeasurer.measure(text, style, maxLines = 1).size.width.toDp() }

    val mainBaseSize = mainStyle.fontSize.takeIf { it != TextUnit.Unspecified } ?: 16.sp
    val secondaryBaseSize = secondaryStyle.fontSize.takeIf { it != TextUnit.Unspecified } ?: 11.sp
    val steps = weekCapsuleSteps(mainBaseSize, secondaryBaseSize)

    fun compactWidthAt(step: WeekCapsuleStep): Dp {
        val mainStepStyle = mainStyle.copy(fontSize = step.mainFontSize)
        val secondaryStepStyle = secondaryStyle.copy(fontSize = step.secondaryFontSize)
        return measuredWidth(mainText, mainStepStyle) +
            (compactSecondaryText?.takeIf { it.isNotEmpty() }
                ?.let { step.gap + measuredWidth(it, secondaryStepStyle) } ?: 0.dp) +
            step.horizontalPadding * 2
    }

    val baseStep = steps.first()
    val baseSecondaryStyle = secondaryStyle.copy(fontSize = baseStep.secondaryFontSize)
    val fullWidth = measuredWidth(mainText, mainStyle.copy(fontSize = baseStep.mainFontSize)) +
        (fullSecondaryText?.takeIf { it.isNotEmpty() }
            ?.let { baseStep.gap + measuredWidth(it, baseSecondaryStyle) } ?: 0.dp) +
        (if (showBadge) {
            baseStep.gap +
                measuredWidth("本周", baseSecondaryStyle.copy(fontWeight = FontWeight.SemiBold)) +
                WeekCapsuleBadgeHorizontalPadding * 2
        } else {
            0.dp
        }) +
        baseStep.horizontalPadding * 2
    if (fullWidth <= containerWidth - WeekCapsuleFitMargin) {
        return WeekCapsulePlan(WeekCapsuleMode.FULL, baseStep)
    }

    steps.forEachIndexed { index, step ->
        if (compactWidthAt(step) <= containerWidth - WeekCapsuleFitMargin) {
            val mode = if (index == 0) WeekCapsuleMode.COMPACT else WeekCapsuleMode.COMPACT_TIGHT
            return WeekCapsulePlan(mode, step)
        }
    }
    return WeekCapsulePlan(WeekCapsuleMode.COMPACT_TIGHT, steps.last())
}

/**
 * 紧凑单行周次胶囊中央格的自适应排版（44.dp 控制栏内）：
 * 实测宽度选档（完整 → 紧凑省日期 → 微调字号），任何档位都不出现省略号；
 * 读屏描述由调用方始终携带完整信息（周次 + 日期区间 + 本周状态），不受视觉降档影响。
 */
@Composable
internal fun WeekNavDenseCenterContent(
    weekLabel: String,
    fullSubtitle: String?,
    onCurrentWeek: Boolean,
    onBackToCurrentWeek: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val textMeasurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val mainStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
        val secondaryStyle = MaterialTheme.typography.labelSmall
        val showBadge = !onCurrentWeek && onBackToCurrentWeek != null
        // 完整态本周保持「M/D–M/D · 本周」；紧凑态省略日期，只留「本周」并靠间距与主文案分隔。
        val fullSecondary = listOfNotNull(
            fullSubtitle?.takeIf { it.isNotEmpty() },
            "本周".takeIf { onCurrentWeek },
        ).joinToString(" · ").takeIf { it.isNotEmpty() }
        val plan = remember(
            maxWidth, weekLabel, fullSecondary, onCurrentWeek, showBadge, mainStyle, secondaryStyle, textMeasurer,
        ) {
            resolveWeekCapsulePlan(
                containerWidth = maxWidth,
                mainText = weekLabel,
                fullSecondaryText = fullSecondary,
                compactSecondaryText = "本周".takeIf { onCurrentWeek },
                showBadge = showBadge,
                mainStyle = mainStyle,
                secondaryStyle = secondaryStyle,
                textMeasurer = textMeasurer,
                density = density,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = plan.step.horizontalPadding, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(plan.step.gap, Alignment.CenterHorizontally),
        ) {
            Text(
                weekLabel,
                style = mainStyle.copy(fontSize = plan.step.mainFontSize),
                maxLines = 1,
                overflow = TextOverflow.Clip,
                textAlign = TextAlign.Center,
            )
            if (plan.mode == WeekCapsuleMode.FULL) {
                fullSecondary?.let { subtitle ->
                    Text(
                        subtitle,
                        style = secondaryStyle.copy(fontSize = plan.step.secondaryFontSize),
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        textAlign = TextAlign.Center,
                    )
                }
                // 非本周：右侧「回本周」轻徽标（一点回本周）；紧凑态省略徽标，回本周走箭头或周次选择。
                if (!onCurrentWeek) {
                    onBackToCurrentWeek?.let { back ->
                        Text(
                            "本周",
                            style = secondaryStyle.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onPrimaryContainer,
                            maxLines = 1,
                            modifier = Modifier
                                .background(colors.onPrimaryContainer.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                                .clickable(
                                    role = Role.Button,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = back,
                                )
                                .semantics { contentDescription = "回到本周" }
                                .padding(horizontal = WeekCapsuleBadgeHorizontalPadding, vertical = 2.dp),
                        )
                    }
                }
            } else if (onCurrentWeek) {
                Text(
                    "本周",
                    style = secondaryStyle.copy(fontSize = plan.step.secondaryFontSize),
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
