package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope

internal interface LiquidGlassEffectBuilder {
    fun build(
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
    ): RenderEffect?
}

@Composable
internal expect fun rememberLiquidGlassEffectBuilder(): LiquidGlassEffectBuilder

internal expect fun supportsLiquidGlassRuntimeShader(): Boolean

internal expect fun createGaussianBlurRenderEffect(sigmaPx: Float): RenderEffect?

internal expect fun DrawScope.drawBlurredShadowPath(
    path: Path,
    color: Color,
    blurRadiusPx: Float,
    offset: Offset,
)
