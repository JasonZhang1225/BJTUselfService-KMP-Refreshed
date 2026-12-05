package team.bjtuss.bjtuselfservice.shared.feature.common

import androidx.compose.foundation.selection.toggleable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.expressivePressScale
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberContentMotion
import kotlin.math.abs

/** Apply to the visual child of a stable hit target that owns [source] and disables indication. */
@Composable
internal fun Modifier.expressivePress(
    source: MutableInteractionSource,
    shape: Shape,
    pressSize: ExpressivePressSize,
    enabled: Boolean = true,
    ink: Color = MaterialTheme.colorScheme.onSurface,
    retreatPx: (() -> Float)? = null,
    rtl: Boolean = false,
): Modifier {
    val motion = rememberContentMotion()
    val ios = currentPlatform().family == PlatformFamily.IOS
    val bounds = expressivePressScale(pressSize, motion.reduced, ios)
    val pressed = source.collectIsPressedAsState()
    val hovered = source.collectIsHoveredAsState()
    val focused = source.collectIsFocusedAsState()
    val scale = animateFloatAsState(
        if (enabled && pressed.value) bounds.pressed else 1f,
        animationSpec = motion.scheme.fastSpatialSpec(),
        label = "press scale",
    )
    val tint = animateFloatAsState(
        targetValue = when {
            !enabled -> 0f
            pressed.value -> 0.10f
            hovered.value -> 0.06f
            else -> 0f
        },
        animationSpec = when {
            pressed.value -> snap()
            motion.reduced -> tween(120)
            else -> motion.scheme.fastEffectsSpec()
        },
        label = "press tint",
    )
    val focusColor = MaterialTheme.colorScheme.primary
    return graphicsLayer {
        val raw = if (motion.reduced) 1f else scale.value
        // Preserve the spring's velocity on re-press, while bounding its visible overshoot.
        val applied = raw.coerceIn(bounds.pressed, bounds.reboundLimit)
        val retreat = if (motion.reduced || ios) 0f else retreatPx?.invoke() ?: 0f
        scaleX = applied * (1f - abs(retreat) / size.width.coerceAtLeast(1f))
        scaleY = applied
        transformOrigin = TransformOrigin(
            if (retreat == 0f) 0.5f else if ((retreat < 0f) != rtl) 0f else 1f,
            0.5f,
        )
    }.drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawWithContent {
            drawContent()
            val amount = if (enabled && pressed.value) 0.10f else tint.value
            if (amount > 0f) drawOutline(outline, ink.copy(alpha = amount))
        }
    }.then(if (enabled && focused.value) Modifier.border(2.dp, focusColor, shape) else Modifier)
}

/** For full-sized, same-shape body actions that do not need separate visual and input boxes. */
@Composable
internal fun Modifier.expressiveClick(
    shape: Shape,
    onClick: () -> Unit,
    enabled: Boolean = true,
    color: Color = Color.Transparent,
    pressSize: ExpressivePressSize = ExpressivePressSize.ROW,
    role: Role = Role.Button,
): Modifier {
    val source = remember { MutableInteractionSource() }
    return heightIn(min = ExpressiveSpacing.touchTarget)
        .clickable(enabled = enabled, role = role, interactionSource = source, indication = null, onClick = onClick)
        .expressivePress(source, shape, pressSize, enabled)
        .background(color, shape)
}


@Composable
internal fun Modifier.expressiveToggle(
    value: Boolean,
    shape: Shape,
    role: Role,
    enabled: Boolean = true,
    onValueChange: (Boolean) -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    return heightIn(min = ExpressiveSpacing.touchTarget)
        .toggleable(value, source, indication = null, enabled = enabled, role = role, onValueChange = onValueChange)
        .expressivePress(source, shape, ExpressivePressSize.ROW, enabled)
}
