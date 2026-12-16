package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Reusable Compose layer cache for FlClash [LiquidGlassStyle] rendering (`pane` + optional `haze`).
 */
@Stable
internal class LiquidGlassLayerState(
    val paneLayer: GraphicsLayer,
    val hazeLayer: GraphicsLayer,
    val effectBuilder: LiquidGlassEffectBuilder,
) {
    val shapePath = Path()
    val outsideShadowClip = Path()
}

@Composable
internal fun rememberLiquidGlassLayerState(): LiquidGlassLayerState {
    val paneLayer = rememberGraphicsLayer()
    val hazeLayer = rememberGraphicsLayer()
    val effectBuilder = rememberLiquidGlassEffectBuilder()
    return remember(paneLayer, hazeLayer, effectBuilder) {
        LiquidGlassLayerState(
            paneLayer = paneLayer,
            hazeLayer = hazeLayer,
            effectBuilder = effectBuilder,
        )
    }
}

internal fun DrawScope.drawOutsideOnlyShadows(
    shapePath: Path,
    outsideClipPath: Path,
    bounds: Rect,
    shadows: List<DockShadowSpec>,
) {
    if (shadows.isEmpty()) return
    val maxReachPx = shadows.maxOf { it.blurRadius.toPx() + kotlin.math.abs(it.offsetY.toPx()) } + 4f
    outsideClipPath.rewind()
    outsideClipPath.fillType = PathFillType.EvenOdd
    outsideClipPath.addRect(bounds.inflate(maxReachPx))
    outsideClipPath.addPath(shapePath)
    clipPath(outsideClipPath) {
        for (spec in shadows) {
            drawBlurredShadowPath(
                path = shapePath,
                color = spec.color,
                blurRadiusPx = spec.blurRadius.toPx(),
                offset = Offset(0f, spec.offsetY.toPx()),
            )
        }
    }
}

/**
 * Renders a [LiquidGlassStyle] superellipse at [bounds] in the current [DrawScope].
 *
 * When [backdrop] (or [pureContentOnly] with [extraContent]) is available and runtime shaders are
 * supported (Android 13+ AGSL / Desktop Skiko SkSL), the pane records an offscreen bleed-padded
 * [GraphicsLayer], applies FlClash's haze layer (if `style.haze > 0`) and `LIQUID_GLASS_SHADER_SOURCE`,
 * and composites the result clipped cleanly to the matching impellers superellipse.
 */
internal fun DrawScope.drawLiquidGlassPane(
    state: LiquidGlassLayerState,
    bounds: Rect,
    cornerRadiusDp: Float,
    style: LiquidGlassStyle,
    backdrop: CompactDockBackdrop?,
    containerBaseOrigin: Offset,
    containerSize: Size = size,
    containerScale: Offset = Offset.One,
    containerTranslation: Offset = Offset.Zero,
    glow: LiquidGlassGlow = LiquidGlassGlow.None,
    shadows: List<DockShadowSpec> = emptyList(),
    pureContentOnly: Boolean = false,
    extraContent: (DrawScope.() -> Unit)? = null,
) {
    if (bounds.width <= 1f || bounds.height <= 1f) return
    val cornerRadiusPx = (cornerRadiusDp * density).coerceIn(0f, min(bounds.width, bounds.height) * 0.5f)
    state.shapePath.rewind()
    addRoundedSuperellipse(state.shapePath, bounds, cornerRadiusPx)

    if (shadows.isNotEmpty() && !pureContentOnly) {
        drawOutsideOnlyShadows(state.shapePath, state.outsideShadowClip, bounds, shadows)
    }

    val widthDp = bounds.width / density
    val heightDp = bounds.height / density
    val clampedRadiusDp = cornerRadiusPx / density

    val canUseBackdrop = !pureContentOnly && backdrop != null && backdrop.layer.size.width > 0 && backdrop.layer.size.height > 0
    val shaderSupported = supportsLiquidGlassRuntimeShader()

    if ((canUseBackdrop || pureContentOnly) && shaderSupported) {
        val rawPadDp = max(
            absMaxRefractionDp(style),
            max(if (style.haze > 0f) style.hazeBlur else 0f, style.blur * 2f),
        )
        val bleedPx = if (pureContentOnly && style.refraction == 0f && style.dispersion == 0f) {
            0
        } else {
            ceil(rawPadDp * density).toInt().coerceIn(8, 56)
        }
        val paneW = ceil(bounds.width).toInt().coerceAtLeast(1)
        val paneH = ceil(bounds.height).toInt().coerceAtLeast(1)
        val layerW = paneW + bleedPx * 2
        val layerH = paneH + bleedPx * 2
        val padPx = bleedPx.toFloat()

        fun DrawScope.drawInputScene() {
            if (canUseBackdrop && backdrop != null) {
                val safeScaleX = if (containerScale.x > 1e-4f) containerScale.x else 1f
                val safeScaleY = if (containerScale.y > 1e-4f) containerScale.y else 1f
                val halfW = containerSize.width * 0.5f
                val halfH = containerSize.height * 0.5f
                withTransform({
                    translate(
                        left = padPx - bounds.left + halfW,
                        top = padPx - bounds.top + halfH,
                    )
                    if (safeScaleX != 1f || safeScaleY != 1f) {
                        scale(1f / safeScaleX, 1f / safeScaleY, pivot = Offset.Zero)
                    }
                    translate(
                        left = -(halfW + containerTranslation.x + containerBaseOrigin.x - backdrop.origin.x),
                        top = -(halfH + containerTranslation.y + containerBaseOrigin.y - backdrop.origin.y),
                    )
                }) {
                    drawLayer(backdrop.layer)
                }
            }
            if (extraContent != null) {
                translate(left = padPx - bounds.left, top = padPx - bounds.top) {
                    extraContent()
                }
            }
        }

        val fixedDensity = Density(density, fontScale)
        val hasHaze = canUseBackdrop && style.haze > 0f && style.hazeBlur > 0.05f
        val hazeEffect = if (hasHaze) createGaussianBlurRenderEffect(style.hazeBlur * density) else null
        if (hazeEffect != null) {
            state.hazeLayer.alpha = 1f
            state.hazeLayer.renderEffect = hazeEffect
            state.hazeLayer.record(
                density = fixedDensity,
                layoutDirection = layoutDirection,
                size = IntSize(layerW, layerH),
            ) {
                drawInputScene()
            }
        } else {
            state.hazeLayer.renderEffect = null
        }

        val shaderEffect = state.effectBuilder.build(
            style = style,
            glow = glow,
            widthDp = widthDp,
            heightDp = heightDp,
            cornerRadiusDp = clampedRadiusDp,
            density = density,
            padPx = padPx,
            texWidthPx = layerW.toFloat(),
            texHeightPx = layerH.toFloat(),
            steadyBehind = hasHaze && hazeEffect != null,
        )
        state.paneLayer.alpha = 1f
        state.paneLayer.renderEffect = shaderEffect
        state.paneLayer.record(
            density = fixedDensity,
            layoutDirection = layoutDirection,
            size = IntSize(layerW, layerH),
        ) {
            drawInputScene()
            if (hasHaze && hazeEffect != null) {
                state.hazeLayer.alpha = style.haze.coerceIn(0f, 1f)
                drawLayer(state.hazeLayer)
                state.hazeLayer.alpha = 1f
            }
        }

        if (shaderEffect != null) {
            clipPath(state.shapePath) {
                translate(left = bounds.left - padPx, top = bounds.top - padPx) {
                    drawLayer(state.paneLayer)
                }
            }
            return
        }
    }

    // Fallback (static top bar without backdrop, Android API < 33, or Apple fallback preview).
    clipPath(state.shapePath) {
        if (canUseBackdrop && backdrop != null) {
            val blurSigmaDp = if (style.haze > 0f) style.hazeBlur * style.haze else style.blur
            val blurEffect = createGaussianBlurRenderEffect((blurSigmaDp * density).coerceAtLeast(0f))
            if (blurEffect != null) {
                val paneW = ceil(bounds.width).toInt().coerceAtLeast(1)
                val paneH = ceil(bounds.height).toInt().coerceAtLeast(1)
                state.hazeLayer.alpha = 1f
                state.hazeLayer.renderEffect = blurEffect
                state.hazeLayer.record(
                    density = Density(density, fontScale),
                    layoutDirection = layoutDirection,
                    size = IntSize(paneW, paneH),
                ) {
                    translate(
                        left = backdrop.origin.x - containerBaseOrigin.x - bounds.left,
                        top = backdrop.origin.y - containerBaseOrigin.y - bounds.top,
                    ) {
                        drawLayer(backdrop.layer)
                    }
                    if (extraContent != null) {
                        translate(left = -bounds.left, top = -bounds.top) {
                            extraContent()
                        }
                    }
                }
                translate(left = bounds.left, top = bounds.top) {
                    drawLayer(state.hazeLayer)
                }
            }
        } else if (pureContentOnly && extraContent != null) {
            extraContent()
            return@clipPath
        }

        if (style.tint.alpha > 0f) {
            drawPath(state.shapePath, color = style.tint)
        }

        if (glow.strength > 0.0005f) {
            val glowCenter = bounds.topLeft + glow.center * density
            val glowRadius = (glow.reach * density).coerceAtLeast(1f)
            val baseAlpha = (glow.strength * 4f).coerceIn(0f, 0.28f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = baseAlpha),
                        Color.White.copy(alpha = baseAlpha * glow.wash * 0.45f),
                        Color.Transparent,
                    ),
                    center = glowCenter,
                    radius = glowRadius,
                ),
                radius = glowRadius,
                center = glowCenter,
            )
        }

        if (style.rim > 0.001f) {
            val rimAlpha = style.rim.coerceIn(0f, 1f)
            val rimWidthPx = (style.rimWidth * density).coerceAtLeast(0.8f)
            drawPath(
                path = state.shapePath,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = rimAlpha),
                        Color.White.copy(alpha = rimAlpha * 0.16f),
                        Color.White.copy(alpha = rimAlpha * 0.55f),
                    ),
                    start = bounds.topLeft,
                    end = bounds.bottomRight,
                ),
                style = Stroke(width = rimWidthPx * 2f),
            )
        }

        val hairlineAlpha = max(style.hairline, style.effectiveHairlineSide).coerceIn(0f, 1f)
        if (hairlineAlpha > 0.001f) {
            drawPath(
                path = state.shapePath,
                color = Color.Black.copy(alpha = hairlineAlpha * 0.4f),
                style = Stroke(width = LIQUID_GLASS_HAIRLINE_DP * density * 2f),
            )
        }
    }
}

private fun absMaxRefractionDp(style: LiquidGlassStyle): Float =
    max(kotlin.math.abs(style.refraction).coerceAtMost(24f), style.dispersion * 2f)

private val Offset.Companion.One: Offset get() = Offset(1f, 1f)
