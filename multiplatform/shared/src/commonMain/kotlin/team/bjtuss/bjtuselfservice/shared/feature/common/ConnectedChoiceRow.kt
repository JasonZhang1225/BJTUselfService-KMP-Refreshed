package team.bjtuss.bjtuselfservice.shared.feature.common

import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberContentMotion

/** Stable equal-width interaction slots. Press feedback stays within the original group bounds. */
@Composable
internal fun <T> ConnectedChoiceRow(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    require(options.size in 2..3)
    val motion = rememberContentMotion()
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val spread = motion.neighborRetreat.takeIf { maxWidth >= 280.dp && LocalDensity.current.fontScale < 1.3f } ?: 0.dp
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val sources = remember(options) { options.map { MutableInteractionSource() } }
        val pressed = sources.map { it.collectIsPressedAsState().value }
        val pressedIndex = pressed.indexOfFirst { it }
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(ExpressiveSpacing.connection),
        ) {
            options.forEachIndexed { index, option ->
                key(option) {
                    val checked = option == selected
                    val source = sources[index]
                    val innerTarget = if (checked || pressed[index]) ExpressiveCorners.activeConnection
                        else ExpressiveCorners.connection
                    val retreatTarget = when {
                        pressedIndex < 0 || pressedIndex == index -> 0.dp
                        index < pressedIndex -> -spread
                        else -> spread
                    }
                    val inner by animateDpAsState(innerTarget, motion.scheme.fastSpatialSpec(), label = "choice corners")
                    val retreat by animateDpAsState(retreatTarget, motion.scheme.fastSpatialSpec(), label = "choice spacing")
                    val shape = connectedGroupShape(index, options.lastIndex, if (motion.reduced) innerTarget else inner)
                    val background = when {
                        !enabled -> colors.controlSurface
                        checked -> colors.primaryContainer
                        else -> colors.controlSurface
                    }
                    val foreground = if (checked && enabled) colors.onPrimaryContainer else colors.onSurface
                    Box(
                        Modifier.weight(1f).heightIn(min = ExpressiveSpacing.touchTarget)
                            .selectable(
                                selected = checked, enabled = enabled, role = Role.RadioButton,
                                interactionSource = source, indication = null,
                                onClick = { onSelect(option) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.fillMaxWidth().heightIn(min = ExpressiveSpacing.touchTarget)
                                .expressivePress(
                                    source, shape, ExpressivePressSize.CONTROL, enabled,
                                    retreatPx = { with(density) { retreat.coerceIn(-spread, spread).toPx() } }, rtl = rtl,
                                )
                                .background(background, shape)
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label(option), color = foreground,
                                style = if (checked) MaterialTheme.typography.labelLargeEmphasized
                                    else MaterialTheme.typography.labelLarge,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 连接组的统一外形：两端半高圆角，内侧按压/选中时由 [ExpressiveCorners.connection] 放大到 [ExpressiveCorners.activeConnection]。 */
@Composable
internal fun connectedGroupShape(index: Int, lastIndex: Int, innerRadius: Dp): androidx.compose.ui.graphics.Shape {
    val inner = CornerSize(innerRadius.coerceIn(ExpressiveCorners.connection, ExpressiveCorners.activeConnection))
    val outside = CornerSize(50)
    return when (index) {
        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes(
            shape = RoundedCornerShape(outside, inner, inner, outside),
        ).shape
        lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes(
            shape = RoundedCornerShape(inner, outside, outside, inner),
        ).shape
        else -> ButtonGroupDefaults.connectedMiddleButtonShapes(shape = RoundedCornerShape(inner)).shape
    }
}
