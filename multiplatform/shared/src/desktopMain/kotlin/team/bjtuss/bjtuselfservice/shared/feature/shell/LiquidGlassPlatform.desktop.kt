package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asSkiaPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.graphics.toArgb
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.MaskFilter
import org.jetbrains.skia.Paint as SkiaPaint
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

private object SkiaLiquidGlassProgram {
    val effect: RuntimeEffect? by lazy {
        runCatching { RuntimeEffect.makeForShader(LIQUID_GLASS_SHADER_SOURCE) }.getOrNull()
    }
}

private class DesktopLiquidGlassEffectBuilder : LiquidGlassEffectBuilder {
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
    ): RenderEffect? {
        if (widthDp <= 0f || heightDp <= 0f || texWidthPx <= 0f || texHeightPx <= 0f || density <= 0f) {
            return null
        }
        val effect = SkiaLiquidGlassProgram.effect ?: return null
        return runCatching {
            val curves = computeSymmetricSuperellipseCurves(widthDp, heightDp, cornerRadiusDp)
            val inner = liquidGlassInnerRect(widthDp, heightDp, cornerRadiusDp, style)
            val builder = RuntimeShaderBuilder(effect).apply {
                uniform("uCoord", padPx, padPx, density, 1f / density)
                uniform("uClamp", 0.5f, 0.5f, (texWidthPx - 0.5f).coerceAtLeast(0.5f), (texHeightPx - 0.5f).coerceAtLeast(0.5f))
                uniform("uShape", widthDp, heightDp, style.bevel, style.blur)
                uniform("uCornerRadius", cornerRadiusDp)
                uniform(
                    "uCurveAlong",
                    curves.along.n.toFloat(),
                    curves.along.jointX.toFloat(),
                    curves.along.jointY.toFloat(),
                    curves.along.radius.toFloat(),
                )
                uniform(
                    "uCurveAcross",
                    curves.across.n.toFloat(),
                    curves.across.jointX.toFloat(),
                    curves.across.jointY.toFloat(),
                    curves.across.radius.toFloat(),
                )
                uniform(
                    "uCurveCenters",
                    curves.along.centerX.toFloat(),
                    curves.along.centerY.toFloat(),
                    curves.across.centerX.toFloat(),
                    curves.across.centerY.toFloat(),
                )
                uniform("uOptics", style.refraction, style.saturation, style.brightness)
                uniform("uTint", style.tint.red, style.tint.green, style.tint.blue, style.tint.alpha)
                uniform("uLight", style.rim, style.rimWidth, style.endShade)
                uniform("uGlow", glow.center.x, glow.center.y, glow.strength, style.contrast)
                uniform("uGlowSpread", glow.reach, glow.wash)
                uniform("uEdge", style.hairline, style.dispersion, style.rimBlur)
                uniform("uRim", style.rimTail, style.rimFocus, style.rimAdded, style.effectiveHairlineSide)
                uniform("uInner", inner.left, inner.top, inner.right, inner.bottom)
                uniform("uSteadyBehind", if (steadyBehind) 1f else 0f)
            }
            ImageFilter.makeRuntimeShader(builder, "uTexture", null).asComposeRenderEffect()
        }.getOrNull()
    }
}

@Composable
internal actual fun rememberLiquidGlassEffectBuilder(): LiquidGlassEffectBuilder = remember {
    DesktopLiquidGlassEffectBuilder()
}

internal actual fun supportsLiquidGlassRuntimeShader(): Boolean = SkiaLiquidGlassProgram.effect != null

internal actual fun createGaussianBlurRenderEffect(sigmaPx: Float): RenderEffect? {
    if (sigmaPx <= 0.05f) return null
    return ImageFilter.makeBlur(sigmaPx, sigmaPx, FilterTileMode.CLAMP, null, null).asComposeRenderEffect()
}

internal actual fun DrawScope.drawBlurredShadowPath(
    path: Path,
    color: Color,
    blurRadiusPx: Float,
    offset: Offset,
) {
    if (color.alpha <= 0f) return
    val maskFilter = if (blurRadiusPx > 0.1f) {
        val sigma = MaskFilter.convertRadiusToSigma(blurRadiusPx.coerceAtLeast(0.5f))
        MaskFilter.makeBlur(FilterBlurMode.NORMAL, sigma)
    } else {
        null
    }
    val skiaPaint = SkiaPaint().apply {
        isAntiAlias = true
        this.color = color.toArgb()
        this.maskFilter = maskFilter
    }
    try {
        drawIntoCanvas { canvas ->
            canvas.save()
            canvas.translate(offset.x, offset.y)
            canvas.skiaCanvas.drawPath(path.asSkiaPath(), skiaPaint)
            canvas.restore()
        }
    } finally {
        maskFilter?.close()
        skiaPaint.close()
    }
}
