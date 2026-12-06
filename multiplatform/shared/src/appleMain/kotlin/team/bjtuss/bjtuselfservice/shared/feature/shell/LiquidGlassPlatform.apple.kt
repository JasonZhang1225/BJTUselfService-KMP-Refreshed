package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate

private object AppleNoOpLiquidGlassEffectBuilder : LiquidGlassEffectBuilder {
    override fun build(
        style: LiquidGlassStyle,
        glow: LiquidGlassGlow,
        widthDp: Float,
        heightDp: Float,
        cornerRadiusDp: Float,
        density: Float,
        padPx: Float,
        texWidthPx: Float,
        texHeightPx: Float,
        steadyBehind: Boolean,
    ): RenderEffect? = null
}

@Composable
internal actual fun rememberLiquidGlassEffectBuilder(): LiquidGlassEffectBuilder = remember {
    AppleNoOpLiquidGlassEffectBuilder
}

internal actual fun supportsLiquidGlassRuntimeShader(): Boolean = false

internal actual fun createGaussianBlurRenderEffect(sigmaPx: Float): RenderEffect? = null

internal actual fun DrawScope.drawBlurredShadowPath(
    path: Path,
    color: Color,
    blurRadiusPx: Float,
    offset: Offset,
) {
    if (color.alpha <= 0f) return
    val reach = blurRadiusPx.coerceAtLeast(1f)
    translate(offset.x, offset.y) {
        val bands = 4
        val step = reach / bands
        for (band in 1..bands) {
            val weight = band.toFloat() / bands
            drawPath(
                path = path,
                color = color.copy(alpha = color.alpha * (1f - weight) * 0.55f),
                style = Stroke(width = step * band),
            )
        }
    }
}
