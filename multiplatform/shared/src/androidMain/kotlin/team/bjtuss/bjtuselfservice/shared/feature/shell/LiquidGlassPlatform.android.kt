package team.bjtuss.bjtuselfservice.shared.feature.shell

import android.graphics.BlurMaskFilter
import android.graphics.Paint as AndroidPaint
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb

private object UnavailableAndroidEffectBuilder : LiquidGlassEffectBuilder {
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

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AndroidLiquidGlassEffectBuilder : LiquidGlassEffectBuilder {
    private var shader: RuntimeShader? = runCatching { RuntimeShader(LIQUID_GLASS_SHADER_SOURCE) }.getOrNull()
    private var failed: Boolean = shader == null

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
        if (failed || widthDp <= 0f || heightDp <= 0f || texWidthPx <= 0f || texHeightPx <= 0f || density <= 0f) {
            return null
        }
        val activeShader = shader ?: return null
        return runCatching {
            val curves = computeSymmetricSuperellipseCurves(widthDp, heightDp, cornerRadiusDp)
            val inner = liquidGlassInnerRect(widthDp, heightDp, cornerRadiusDp, style)
            activeShader.setFloatUniform("uCoord", padPx, padPx, density, 1f / density)
            activeShader.setFloatUniform("uClamp", 0.5f, 0.5f, (texWidthPx - 0.5f).coerceAtLeast(0.5f), (texHeightPx - 0.5f).coerceAtLeast(0.5f))
            activeShader.setFloatUniform("uShape", widthDp, heightDp, style.bevel, style.blur)
            activeShader.setFloatUniform("uCornerRadius", cornerRadiusDp)
            activeShader.setFloatUniform(
                "uCurveAlong",
                curves.along.n.toFloat(),
                curves.along.jointX.toFloat(),
                curves.along.jointY.toFloat(),
                curves.along.radius.toFloat(),
            )
            activeShader.setFloatUniform(
                "uCurveAcross",
                curves.across.n.toFloat(),
                curves.across.jointX.toFloat(),
                curves.across.jointY.toFloat(),
                curves.across.radius.toFloat(),
            )
            activeShader.setFloatUniform(
                "uCurveCenters",
                curves.along.centerX.toFloat(),
                curves.along.centerY.toFloat(),
                curves.across.centerX.toFloat(),
                curves.across.centerY.toFloat(),
            )
            activeShader.setFloatUniform("uOptics", style.refraction, style.saturation, style.brightness)
            activeShader.setFloatUniform("uTint", style.tint.red, style.tint.green, style.tint.blue, style.tint.alpha)
            activeShader.setFloatUniform("uLight", style.rim, style.rimWidth, style.endShade)
            activeShader.setFloatUniform("uGlow", glow.center.x, glow.center.y, glow.strength, style.contrast)
            activeShader.setFloatUniform("uGlowSpread", glow.reach, glow.wash)
            activeShader.setFloatUniform("uEdge", style.hairline, style.dispersion, style.rimBlur)
            activeShader.setFloatUniform("uRim", style.rimTail, style.rimFocus, style.rimAdded, style.effectiveHairlineSide)
            activeShader.setFloatUniform("uInner", inner.left, inner.top, inner.right, inner.bottom)
            activeShader.setFloatUniform("uSteadyBehind", if (steadyBehind) 1f else 0f)
            AndroidRenderEffect.createRuntimeShaderEffect(activeShader, "uTexture").asComposeRenderEffect()
        }.getOrElse {
            failed = true
            shader = null
            null
        }
    }
}

@Composable
internal actual fun rememberLiquidGlassEffectBuilder(): LiquidGlassEffectBuilder = remember {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        AndroidLiquidGlassEffectBuilder()
    } else {
        UnavailableAndroidEffectBuilder
    }
}

internal actual fun supportsLiquidGlassRuntimeShader(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

private var cachedBlurBucket: Int = -1
private var cachedBlurEffect: RenderEffect? = null

internal actual fun createGaussianBlurRenderEffect(sigmaPx: Float): RenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || sigmaPx <= 0.05f) return null
    val radiusPx = sigmaPx.coerceAtLeast(0.5f)
    val bucket = (radiusPx * 4f).toInt()
    if (bucket == cachedBlurBucket && cachedBlurEffect != null) {
        return cachedBlurEffect
    }
    val effect = AndroidRenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP).asComposeRenderEffect()
    cachedBlurBucket = bucket
    cachedBlurEffect = effect
    return effect
}

internal actual fun DrawScope.drawBlurredShadowPath(
    path: Path,
    color: Color,
    blurRadiusPx: Float,
    offset: Offset,
) {
    if (color.alpha <= 0f) return
    val androidPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb()
        if (blurRadiusPx > 0.1f) {
            maskFilter = BlurMaskFilter(blurRadiusPx.coerceAtLeast(0.5f), BlurMaskFilter.Blur.NORMAL)
        }
    }
    drawIntoCanvas { canvas ->
        canvas.save()
        canvas.translate(offset.x, offset.y)
        canvas.nativeCanvas.drawPath(path.asAndroidPath(), androidPaint)
        canvas.restore()
    }
}
