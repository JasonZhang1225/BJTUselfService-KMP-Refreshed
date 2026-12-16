package team.bjtuss.bjtuselfservice.shared.feature.common

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected as selectedState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberContentMotion

internal enum class GroupedCardPosition { SINGLE, FIRST, MIDDLE, LAST }

internal fun groupedCardPosition(index: Int, size: Int): GroupedCardPosition = when {
    size == 1 -> GroupedCardPosition.SINGLE
    index == 0 -> GroupedCardPosition.FIRST
    index == size - 1 -> GroupedCardPosition.LAST
    else -> GroupedCardPosition.MIDDLE
}

/** 分组卡外角：单项用主锚点 28.dp，连通组用 24.dp。 */
internal fun groupedCardOuterRadius(position: GroupedCardPosition): Dp =
    if (position == GroupedCardPosition.SINGLE) ExpressiveCorners.anchor else ExpressiveCorners.group

/**
 * 诊断 / 测试计数器：真正走「有交互」分支的分组卡组合次数。
 * 纯展示卡（`onClick == null && !selected`）走快路径，不建 interaction source、不订阅按压、
 * 不跑圆角动画，因此不会增加这个计数。普通 Int，不参与 Compose 快照，不触发任何重组。
 */
internal var groupedCardInteractiveCompositions = 0

internal fun groupedCardShape(position: GroupedCardPosition, outer: Dp, inner: Dp): RoundedCornerShape {
    val top = if (position == GroupedCardPosition.FIRST || position == GroupedCardPosition.SINGLE) outer else inner
    val bottom = if (position == GroupedCardPosition.LAST || position == GroupedCardPosition.SINGLE) outer else inner
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

@Composable
internal fun GroupedCardRow(
    position: GroupedCardPosition,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    primarySelection: Boolean = false,
    enabled: Boolean = true,
    color: Color = if (selected && !primarySelection) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.contentCard,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val outer = groupedCardOuterRadius(position)
    // 纯展示分组卡（教室占用、教室人数等）走零分配快路径：
    // 不建 MutableInteractionSource、不订阅按压、不跑圆角动画——一屏 60+ 行时这是最大的一笔组合开销。
    if (onClick == null && !selected && !primarySelection) {
        val shape = groupedCardShape(position, outer, ExpressiveCorners.connection)
        val contentColor = contentColorFor(color).takeOrElse { colors.onSurface }
        Box(
            modifier.fillMaxWidth().heightIn(min = ExpressiveSpacing.touchTarget),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                Modifier.fillMaxWidth().heightIn(min = ExpressiveSpacing.touchTarget)
                    .background(color, shape),
                contentAlignment = Alignment.CenterStart,
            ) {
                CompositionLocalProvider(LocalContentColor provides contentColor) {
                    content()
                }
            }
        }
        return
    }
    groupedCardInteractiveCompositions += 1
    val motion = rememberContentMotion()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val target = when {
        pressed -> ExpressiveCorners.pressedGroupConnection
        selected -> ExpressiveCorners.activeConnection
        else -> ExpressiveCorners.connection
    }
    val animated by animateDpAsState(target, motion.scheme.fastSpatialSpec(), label = "grouped card corners")
    val inner = if (motion.reduced) target else animated.coerceIn(ExpressiveCorners.connection, ExpressiveCorners.pressedGroupConnection)
    val shape = groupedCardShape(position, outer, inner)
    val marked = primarySelection && selected
    val painted = if (marked) colors.primary.copy(alpha = 0.07f).compositeOver(color) else color
    val interactive = if (onClick == null) Modifier else Modifier
        .semantics { if (primarySelection || selected) selectedState = selected }
        .clickable(enabled = enabled, role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
    Box(
        modifier.fillMaxWidth().heightIn(min = ExpressiveSpacing.touchTarget).then(interactive),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier.fillMaxWidth().heightIn(min = ExpressiveSpacing.touchTarget)
                .then(if (onClick != null) Modifier.expressivePress(interaction, shape, ExpressivePressSize.ROW, enabled) else Modifier)
                .background(painted, shape),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (marked) {
                Box(Modifier.padding(start = 5.dp).width(3.dp).height(18.dp).background(colors.primary, ExpressiveCorners.capsule))
            }
            val contentColor = contentColorFor(color).takeOrElse { colors.onSurface }
            CompositionLocalProvider(LocalContentColor provides contentColor) {
                content()
            }
        }
    }
}
