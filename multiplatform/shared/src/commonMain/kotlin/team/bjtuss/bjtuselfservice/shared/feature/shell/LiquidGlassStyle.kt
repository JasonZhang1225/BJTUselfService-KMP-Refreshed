package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.feature.theme.argbFromHct
import team.bjtuss.bjtuselfservice.shared.feature.theme.hctFromArgb
import team.bjtuss.bjtuselfservice.shared.feature.theme.isDarkSurface
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** FlClash `prism_ui/lib/liquid_glass.dart`: hairline stroke width in dp. */
internal const val LIQUID_GLASS_HAIRLINE_DP = 0.67f

private const val DARK_GLASS_TONE_SHIFT = 7.0
private const val RIM_REACH_DP = 10f
private const val CORNER_GAP_RATIO = 0.03f
private const val OCTANT_GAP = 0.2928932188134524 // 1 - sqrt(0.5)

private data class OctantFit(val ratio: Double, val n: Double, val k: Double)

/** By the ratio of an octant's side to its radius: `n`, and `1 / (1 - xJ / a)`. */
private val OCTANT_FITS = arrayOf(
    OctantFit(2.0, 2.00000000, 1.13276676),
    OctantFit(2.1, 2.18349805, 1.20311921),
    OctantFit(2.2, 2.33888662, 1.28698796),
    OctantFit(2.3, 2.48660575, 1.36351941),
    OctantFit(2.4, 2.62226596, 1.44717976),
    OctantFit(2.5, 2.75148990, 1.53385819),
    OctantFit(3.0, 3.36298265, 1.98288283),
    OctantFit(3.5, 4.08649929, 2.23811846),
    OctantFit(4.0, 4.85481134, 2.47563463),
    OctantFit(4.5, 5.62945551, 2.72948597),
    OctantFit(5.0, 6.43023796, 2.98020421),
)

private val darkGlassTintCache = LinkedHashMap<Int, Color>(16)

/**
 * Shift `colors.surfaceContainer` up by 7 HCT tones for dark liquid glass tint,
 * matching FlClash `_darkGlassTint`.
 */
internal fun darkGlassTint(colors: ColorScheme): Color {
    val key = colors.surfaceContainer.toArgb()
    darkGlassTintCache[key]?.let { return it }
    if (darkGlassTintCache.size >= 8) {
        darkGlassTintCache.clear()
    }
    val hct = hctFromArgb(key)
    val shifted = Color(argbFromHct(hct.hue, hct.chroma, (hct.tone + DARK_GLASS_TONE_SHIFT).coerceIn(0.0, 100.0)))
    darkGlassTintCache[key] = shifted
    return shifted
}

/**
 * Resting selection platter color on glass: secondary hue/chroma at tone 90 (light)
 * or tone 4 (dark), alpha 0.85, matching FlClash `_Lens`.
 */
internal fun dockRestingPlatterColor(colors: ColorScheme): Color {
    val dark = colors.isDarkSurface
    val tone = if (dark) 4.0 else 90.0
    val alpha = if (dark) 0.52f else 0.58f
    val secondary = hctFromArgb(colors.secondary.toArgb())
    return Color(argbFromHct(secondary.hue, secondary.chroma, tone)).copy(alpha = alpha)
}

@Immutable
internal data class DockShadowSpec(
    val color: Color,
    val blurRadius: Dp,
    val offsetY: Dp,
)

/** Soft drop shadows used when Liquid Glass is OFF (`navigation_dock.dart:dockShadows`). */
internal fun dockShadows(dark: Boolean): List<DockShadowSpec> {
    val strength = if (dark) 3.0f else 1.0f
    return listOf(
        DockShadowSpec(
            color = Color.Black.copy(alpha = 0.08f * strength),
            blurRadius = 24.dp,
            offsetY = 8.dp,
        ),
        DockShadowSpec(
            color = Color.Black.copy(alpha = 0.04f * strength),
            blurRadius = 3.dp,
            offsetY = 1.dp,
        ),
    )
}

/** Shadow cast beneath the lifted glass lens (`navigation_dock.dart:_lensShadows`). */
internal fun lensShadows(dark: Boolean, lift: Float): List<DockShadowSpec> {
    val clamped = lift.coerceIn(0f, 1f)
    if (clamped <= 0f) return emptyList()
    val strength = if (dark) 3.0f else 1.0f
    return listOf(
        DockShadowSpec(
            color = Color.Black.copy(alpha = 0.055f * strength * clamped),
            blurRadius = 5.dp,
            offsetY = 8.dp,
        ),
    )
}

/**
 * 1:1 port of FlClash `LiquidGlassStyle` (`prism_ui/lib/liquid_glass.dart`).
 * All length fields are in dp.
 */
@Immutable
internal data class LiquidGlassStyle(
    val tint: Color,
    val contrast: Float = 0f,
    val blur: Float = 2.5f,
    val haze: Float = 0f,
    val hazeBlur: Float = 0f,
    val refraction: Float = 60f,
    val bevel: Float = 20f,
    val saturation: Float = 1.5f,
    val brightness: Float = 1f,
    val rim: Float = 0.6f,
    val rimWidth: Float = 1.3f,
    val rimTail: Float = 0f,
    val rimFocus: Float = 0f,
    val rimAdded: Float = 0f,
    val endShade: Float = 0f,
    val dispersion: Float = 0f,
    val rimBlur: Float = 0f,
    val hairline: Float = 0f,
    val hairlineSide: Float? = null,
) {
    val effectiveHairlineSide: Float get() = hairlineSide ?: hairline

    /** Eases in from bare air, as glass materializes by bending, not fading. */
    fun scale(t: Float): LiquidGlassStyle {
        val amount = t.coerceIn(0f, 1f)
        return LiquidGlassStyle(
            tint = tint.copy(alpha = tint.alpha * amount),
            contrast = contrast * amount,
            blur = blur * amount,
            haze = haze * amount,
            hazeBlur = hazeBlur,
            refraction = refraction * amount,
            bevel = bevel,
            saturation = 1f + (saturation - 1f) * amount,
            brightness = 1f + (brightness - 1f) * amount,
            rim = rim * amount,
            rimWidth = rimWidth,
            rimTail = rimTail,
            rimFocus = rimFocus,
            rimAdded = rimAdded,
            endShade = endShade * amount,
            dispersion = dispersion * amount,
            rimBlur = rimBlur * amount,
            hairline = hairline * amount,
            hairlineSide = hairlineSide?.times(amount),
        )
    }

    companion object {
        fun regular(colors: ColorScheme): LiquidGlassStyle {
            val dark = colors.isDarkSurface
            return if (dark) {
                LiquidGlassStyle(
                    tint = darkGlassTint(colors).copy(alpha = 0.62f),
                    contrast = -0.4f,
                    saturation = 2.84f,
                    rim = 0.28f,
                    rimWidth = 1.2f,
                    rimTail = 0.17f,
                    rimFocus = 1f,
                    rimAdded = 0.38f,
                    hairlineSide = 0.75f,
                )
            } else {
                LiquidGlassStyle(
                    tint = Color(0x8AFDFDFD),
                    contrast = 0.4f,
                    saturation = 2.08f,
                    rim = 0.28f,
                    rimWidth = 1.2f,
                    rimTail = 0.17f,
                    rimFocus = 1f,
                    rimAdded = 0.38f,
                    hairline = 0.25f,
                    hairlineSide = 0.75f,
                )
            }
        }

        fun pill(colors: ColorScheme): LiquidGlassStyle {
            val dark = colors.isDarkSurface
            return if (dark) {
                LiquidGlassStyle(
                    tint = darkGlassTint(colors).copy(alpha = 0.30f),
                    contrast = -0.18f,
                    blur = 1.8f,
                    haze = 0.22f,
                    hazeBlur = 6.0f,
                    refraction = 52f,
                    bevel = 18f,
                    saturation = 1.75f,
                    rim = 0.38f,
                )
            } else {
                LiquidGlassStyle(
                    tint = Color(0x52F6F6F6),
                    contrast = 0.18f,
                    blur = 1.8f,
                    haze = 0.22f,
                    hazeBlur = 6.0f,
                    refraction = 52f,
                    bevel = 18f,
                    saturation = 1.85f,
                    rim = 0.45f,
                    hairline = 0.32f,
                )
            }
        }

        fun tinted(colors: ColorScheme, color: Color): LiquidGlassStyle {
            val dark = colors.isDarkSurface
            return LiquidGlassStyle(
                tint = color.copy(alpha = 0.82f),
                saturation = 1.2f,
                rim = if (dark) 0.14f else 0.2f,
                rimWidth = 1.2f,
                rimTail = 0.17f,
                rimFocus = 1f,
                rimAdded = 0.38f,
                hairline = if (dark) 0f else 0.34f,
                hairlineSide = if (dark) 0.73f else 0.5f,
            )
        }

        fun menu(colors: ColorScheme): LiquidGlassStyle {
            val dark = colors.isDarkSurface
            return if (dark) {
                LiquidGlassStyle(
                    tint = darkGlassTint(colors).copy(alpha = 0.63f),
                    contrast = -0.53f,
                    blur = 12f,
                    saturation = 1.75f,
                    brightness = 1.8f,
                    rim = 0f,
                )
            } else {
                LiquidGlassStyle(
                    tint = colors.surfaceBright.copy(alpha = 0.55f),
                    blur = 12f,
                    saturation = 2f,
                    brightness = 1.1f,
                    rim = 0f,
                )
            }
        }

        fun lens(colors: ColorScheme): LiquidGlassStyle {
            val dark = colors.isDarkSurface
            return LiquidGlassStyle(
                tint = Color.Transparent,
                blur = 0f,
                refraction = -4.3f,
                bevel = 5.5f,
                saturation = 1f,
                brightness = if (dark) 1.33f else 1f,
                rim = if (dark) 0.3f else 0.6f,
                rimWidth = 1.1f,
                endShade = 0.045f,
                dispersion = 6.5f,
                rimBlur = 1.5f,
                hairline = 0.42f,
            )
        }

        fun lensContent(colors: ColorScheme): LiquidGlassStyle {
            val dark = colors.isDarkSurface
            return LiquidGlassStyle(
                tint = Color.Transparent,
                blur = 0f,
                refraction = 14f,
                bevel = 11.2f,
                saturation = 1f,
                brightness = if (dark) 1.33f else 1f,
                rim = 0f,
                dispersion = 3.6f,
                rimBlur = 2.5f,
            )
        }
    }
}

@Immutable
internal data class LiquidGlassGlow(
    val center: Offset,
    val reach: Float,
    val strength: Float,
    val wash: Float = 0f,
) {
    companion object {
        val None = LiquidGlassGlow(center = Offset.Zero, reach = 1f, strength = 0f, wash = 0f)
    }
}

@Immutable
internal data class SuperellipseOctant(
    val n: Double,
    val jointX: Double,
    val jointY: Double,
    val centerX: Double,
    val centerY: Double,
    val radius: Double,
) {
    companion object {
        val None = SuperellipseOctant(0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
    }
}

@Immutable
internal data class SymmetricSuperellipseCurves(
    val along: SuperellipseOctant,
    val across: SuperellipseOctant,
)

private fun octantFit(ratio: Double): Pair<Double, Double> {
    val last = OCTANT_FITS.last()
    val past = ratio - last.ratio
    if (past > 0.0) {
        return (last.n + 1.559599389 * past) to (1.0 - 1.0 / (last.k + 0.522807185 * past))
    }
    var index = 0
    while (index < OCTANT_FITS.size - 2 && ratio > OCTANT_FITS[index + 1].ratio) {
        index++
    }
    val a = OCTANT_FITS[index]
    val b = OCTANT_FITS[index + 1]
    val t = max(0.0, (ratio - a.ratio) / (b.ratio - a.ratio))
    val n = a.n + (b.n - a.n) * t
    val k = a.k + (b.k - a.k) * t
    return n to (1.0 - 1.0 / k)
}

/**
 * Port of `ComputeOctant` in `impeller/geometry/round_superellipse_param.cc`
 * via FlClash `prism_ui/lib/liquid_glass.dart`.
 */
internal fun computeSuperellipseOctant(a: Double, radius: Double): SuperellipseOctant {
    if (radius <= 1e-3 || a <= 1e-3) {
        return SuperellipseOctant.None
    }
    val clampedRadius = min(radius, a)
    val (n, jointAt) = octantFit(a * 2.0 / clampedRadius)
    val jointX = jointAt * a
    val jointY = (1.0 - jointAt.pow(n)).coerceAtLeast(0.0).pow(1.0 / n) * a
    val ratioXY = if (jointY > 1e-9) jointX / jointY else 1e6
    val tangent = ratioXY.pow(n - 1.0)
    val diagonal = (jointX - tangent * jointY) / (1.0 - tangent)
    val meet = a - OCTANT_GAP * clampedRadius
    val arc = (meet - diagonal) * sqrt(2.0)
    val chordX = meet - jointX
    val chordY = meet - jointY
    val chordDistSq = chordX * chordX + chordY * chordY
    val chordDist = sqrt(chordDistSq)
    val reach = sqrt(max(0.0, arc * arc - chordDistSq / 4.0))
    val midX = (jointX + meet) * 0.5
    val midY = (jointY + meet) * 0.5
    val centerX = if (chordDist > 1e-9) midX + (chordY / chordDist) * reach else midX
    val centerY = if (chordDist > 1e-9) midY - (chordX / chordDist) * reach else midY
    return SuperellipseOctant(
        n = n,
        jointX = jointX,
        jointY = jointY,
        centerX = centerX,
        centerY = centerY,
        radius = arc,
    )
}

internal fun computeSymmetricSuperellipseCurves(
    width: Float,
    height: Float,
    cornerRadius: Float,
): SymmetricSuperellipseCurves {
    val halfW = width.toDouble() * 0.5
    val halfH = height.toDouble() * 0.5
    val r = min(cornerRadius.toDouble().coerceAtLeast(0.0), min(halfW, halfH))
    return SymmetricSuperellipseCurves(
        along = computeSuperellipseOctant(halfW, r),
        across = computeSuperellipseOctant(halfH, r),
    )
}

/**
 * Builds a closed rounded superellipse [Path] matching the shader's `cornerInset`
 * geometry (`round_superellipse_param.cc`), so clip masks and outer shadows align
 * cleanly with the shader's hairline and bevel.
 */
internal fun addRoundedSuperellipse(path: Path, rect: Rect, cornerRadiusPx: Float) {
    if (rect.width <= 0f || rect.height <= 0f) return
    val halfW = rect.width * 0.5
    val halfH = rect.height * 0.5
    val r = min(cornerRadiusPx.toDouble().coerceAtLeast(0.0), min(halfW, halfH))
    if (r <= 1e-3) {
        path.addRect(rect)
        return
    }
    val curves = computeSymmetricSuperellipseCurves(rect.width, rect.height, r.toFloat())
    val along = curves.along
    val across = curves.across
    if (along.n < 2.0 || across.n < 2.0) {
        path.addRect(rect)
        return
    }
    val cx = rect.center.x.toDouble()
    val cy = rect.center.y.toDouble()
    val c = halfW - halfH
    val meetX = halfW - OCTANT_GAP * r
    val meetY = halfH - OCTANT_GAP * r

    val qx = ArrayList<Double>(64)
    val qy = ArrayList<Double>(64)
    val superSteps = 12
    val arcSteps = 6

    // 1. Along superellipse: qx from 0 to along.jointX
    for (i in 0..superSteps) {
        val ox = along.jointX * i / superSteps
        val oy = halfW * (1.0 - (ox / halfW).pow(along.n)).coerceAtLeast(0.0).pow(1.0 / along.n)
        qx.add(ox)
        qy.add(oy - c)
    }
    // 2. Along circular arc: from along.joint to meet
    run {
        val a0 = atan2(along.jointY - along.centerY, along.jointX - along.centerX)
        val a1 = atan2(meetX - along.centerY, meetX - along.centerX)
        var delta = a1 - a0
        while (delta > 0.0) delta -= 2.0 * PI
        while (delta < -PI) delta += 2.0 * PI
        for (i in 1..arcSteps) {
            val ang = a0 + delta * i / arcSteps
            val ox = along.centerX + along.radius * cos(ang)
            val oy = along.centerY + along.radius * sin(ang)
            qx.add(ox)
            qy.add(oy - c)
        }
    }
    // 3. Across circular arc: from meet to across.joint (in across coordinates: ox_a = qy, oy_a = qx - c)
    run {
        val meetAcrossX = halfH - OCTANT_GAP * r
        val a0 = atan2(meetAcrossX - across.centerY, meetAcrossX - across.centerX)
        val a1 = atan2(across.jointY - across.centerY, across.jointX - across.centerX)
        var delta = a1 - a0
        while (delta < 0.0) delta += 2.0 * PI
        while (delta > PI) delta -= 2.0 * PI
        for (i in 1..arcSteps) {
            val ang = a0 + delta * i / arcSteps
            val oxA = across.centerX + across.radius * cos(ang)
            val oyA = across.centerY + across.radius * sin(ang)
            qx.add(oyA + c)
            qy.add(oxA)
        }
    }
    // 4. Across superellipse: qy from across.jointX down to 0
    for (i in 1..superSteps) {
        val oxA = across.jointX * (superSteps - i) / superSteps
        val oyA = halfH * (1.0 - (oxA / halfH).pow(across.n)).coerceAtLeast(0.0).pow(1.0 / across.n)
        qx.add(oyA + c)
        qy.add(oxA)
    }

    // Trace all 4 quadrants clockwise in screen space (x right, y down):
    // Top-right (qx, -qy) -> Bottom-right (qx, +qy) -> Bottom-left (-qx, +qy) -> Top-left (-qx, -qy)
    path.moveTo((cx + qx[0]).toFloat(), (cy - qy[0]).toFloat())
    for (i in 1 until qx.size) {
        path.lineTo((cx + qx[i]).toFloat(), (cy - qy[i]).toFloat())
    }
    for (i in qx.size - 2 downTo 0) {
        path.lineTo((cx + qx[i]).toFloat(), (cy + qy[i]).toFloat())
    }
    for (i in 1 until qx.size) {
        path.lineTo((cx - qx[i]).toFloat(), (cy + qy[i]).toFloat())
    }
    for (i in qx.size - 2 downTo 1) {
        path.lineTo((cx - qx[i]).toFloat(), (cy - qy[i]).toFloat())
    }
    path.close()
}

/**
 * Region in dp where the shader skips rim math (no bevel, highlight, hairline, or dispersion).
 * Returns [Rect.Zero] for raised lenses or shaded ends (`liquid_glass.dart:liquidGlassInner`).
 */
internal fun liquidGlassInnerRect(
    widthDp: Float,
    heightDp: Float,
    cornerRadiusDp: Float,
    style: LiquidGlassStyle,
): Rect {
    if (style.refraction < 0f || style.endShade != 0f) {
        return Rect.Zero
    }
    val halfMinor = min(widthDp, heightDp) * 0.5f
    val rimReach = max(RIM_REACH_DP, LIQUID_GLASS_HAIRLINE_DP + style.rimWidth)
    val shaderBevel = min(style.bevel, halfMinor * 0.5f)
    val depth = max(shaderBevel, rimReach + CORNER_GAP_RATIO * halfMinor) + 0.01f
    val withinCornerArc = max(cornerRadiusDp - depth, 0f) * (1f - 0.70710678f)
    val inset = depth + withinCornerArc
    val left = inset
    val top = inset
    val right = widthDp - inset
    val bottom = heightDp - inset
    if (right <= left || bottom <= top) return Rect.Zero
    return Rect(left, top, right, bottom)
}

/**
 * 1:1 port of FlClash `shaders/liquid_glass.frag` written in the common subset of
 * Android AGSL (API 33+) and Skia SkSL (`RuntimeEffect.makeForShader` + `ImageFilter.makeRuntimeShader`).
 */
internal const val LIQUID_GLASS_SHADER_SOURCE: String = """
uniform shader uTexture;
uniform float4 uCoord;
uniform float4 uClamp;
uniform float4 uShape;
uniform float uCornerRadius;
uniform float4 uCurveAlong;
uniform float4 uCurveAcross;
uniform float4 uCurveCenters;
uniform float3 uOptics;
uniform float4 uTint;
uniform float3 uLight;
uniform float4 uGlow;
uniform float2 uGlowSpread;
uniform float3 uEdge;
uniform float4 uRim;
uniform float4 uInner;
uniform float uSteadyBehind;

const float3 kLuma = float3(0.2126, 0.7152, 0.0722);
const float kGoldenAngle = 2.39996322973;
const float kFrostReach = 2.07846096908;
const float kLine = 0.67;
const float kLineCap = 0.298;
const float kCornerGap = 0.03;
const float kEndShade = 3.0;
const float kPartReach = 10.0;
const float kPartHold = 7.0;
const float kRimTail = 4.5;
const float kSteadyFrost = 8.0;

float4 texel(float2 pixel) {
  return float4(uTexture.eval(clamp(pixel, uClamp.xy, uClamp.zw)));
}

float4 sampleGlass(float2 point) {
  return texel(point * uCoord.z + uCoord.xy);
}

float4 frostDisc16(float2 center, float reach, float falloff) {
  float decay = exp(-falloff / 16.0);
  float weight = sqrt(decay);
  float2 turn = float2(cos(kGoldenAngle), sin(kGoldenAngle));
  float2 ray = float2(1.0, 0.0);
  float4 sum = float4(0.0);
  float total = 0.0;
  for (int i = 0; i < 16; i++) {
    float spread = sqrt((float(i) + 0.5) / 16.0);
    sum += texel(center + ray * reach * spread) * weight;
    total += weight;
    weight *= decay;
    ray = float2(ray.x * turn.x - ray.y * turn.y, ray.x * turn.y + ray.y * turn.x);
  }
  return sum / total;
}

float4 frostDisc32(float2 center, float reach, float falloff) {
  float decay = exp(-falloff / 32.0);
  float weight = sqrt(decay);
  float2 turn = float2(cos(kGoldenAngle), sin(kGoldenAngle));
  float2 ray = float2(1.0, 0.0);
  float4 sum = float4(0.0);
  float total = 0.0;
  for (int i = 0; i < 32; i++) {
    float spread = sqrt((float(i) + 0.5) / 32.0);
    sum += texel(center + ray * reach * spread) * weight;
    total += weight;
    weight *= decay;
    ray = float2(ray.x * turn.x - ray.y * turn.y, ray.x * turn.y + ray.y * turn.x);
  }
  return sum / total;
}

float4 frostDisc64(float2 center, float reach, float falloff) {
  float decay = exp(-falloff / 64.0);
  float weight = sqrt(decay);
  float2 turn = float2(cos(kGoldenAngle), sin(kGoldenAngle));
  float2 ray = float2(1.0, 0.0);
  float4 sum = float4(0.0);
  float total = 0.0;
  for (int i = 0; i < 64; i++) {
    float spread = sqrt((float(i) + 0.5) / 64.0);
    sum += texel(center + ray * reach * spread) * weight;
    total += weight;
    weight *= decay;
    ray = float2(ray.x * turn.x - ray.y * turn.y, ray.x * turn.y + ray.y * turn.x);
  }
  return sum / total;
}

float4 sampleFrosted(float2 point, float frost) {
  float sigma = frost * uCoord.z;
  float reach = max(sigma - 0.5, 0.0) * kFrostReach;
  if (reach <= 0.0) {
    return sampleGlass(point);
  }
  float ratio = reach / max(sigma, 1e-4);
  float falloff = 0.5 * ratio * ratio;
  float2 center = point * uCoord.z + uCoord.xy;
  if (sigma <= 3.5) {
    return frostDisc16(center, reach, falloff);
  }
  return frostDisc32(center, reach, falloff);
}

float4 sampleBehind(float2 point) {
  if (uSteadyBehind > 0.5 || uShape.w >= kSteadyFrost) {
    return sampleGlass(point);
  }
  float s = max(uShape.w, 4.0);
  float2 spread = float2(s, -s);
  return 0.25 * (
    sampleGlass(point + spread.xx)
    + sampleGlass(point + spread.yy)
    + sampleGlass(point + spread.xy)
    + sampleGlass(point + spread.yx)
  );
}

float roundedBoxDistance(float2 p, float2 halfSize, float radius) {
  float2 q = abs(p) - halfSize + radius;
  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

float2 roundedBoxNormal(float2 p, float2 halfSize, float radius) {
  float2 q = abs(p) - halfSize + radius;
  float2 n = (q.x > 0.0 && q.y > 0.0)
      ? normalize(q)
      : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
  return n * float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
}

float octantInset(float2 point, float a, float4 curve, float2 center) {
  float2 fromCenter = point - center;
  float2 toJoint = curve.yz - center;
  if (toJoint.x * fromCenter.y < toJoint.y * fromCenter.x) {
    return curve.w - length(fromCenter);
  }
  float n = curve.x;
  float2 s = max(point, 0.0) / max(a, 1e-4);
  float major = max(max(s.x, s.y), 1e-4);
  float minor = min(s.x, s.y);
  float norm = major * pow(1.0 + pow(max(minor / major, 1e-6), n), 1.0 / n);
  float2 slope = pow(max(s / norm, float2(1e-6)), float2(n - 1.0));
  return a * (1.0 - norm) / max(length(slope), 1e-4);
}

float cornerInset(float2 p, float2 halfSize) {
  float2 q = abs(p);
  if (uCurveAlong.x < 2.0) {
    return min(halfSize.x - q.x, halfSize.y - q.y);
  }
  float c = halfSize.x - halfSize.y;
  if (q.y + c >= q.x) {
    return octantInset(float2(q.x, q.y + c), halfSize.x, uCurveAlong, uCurveCenters.xy);
  }
  return octantInset(float2(q.y, q.x - c), halfSize.y, uCurveAcross, uCurveCenters.zw);
}

half4 main(float2 fragCoord) {
  float2 point = (fragCoord - uCoord.xy) * uCoord.w;
  float2 halfSize = uShape.xy * 0.5;
  float halfMinor = min(halfSize.x, halfSize.y);
  float2 centered = point - halfSize;
  float pixelDp = uCoord.w;
  bool inner = uInner.z > uInner.x
      && point.x > uInner.x + pixelDp
      && point.y > uInner.y + pixelDp
      && point.x < uInner.z - pixelDp
      && point.y < uInner.w - pixelDp;

  float inset = 0.0;
  float2 normal = float2(0.0, -1.0);
  float edge = 0.0;
  bool lens = uOptics.x < 0.0;
  float2 shift = float2(0.0);
  float frost = uShape.w;

  if (!inner) {
    bool lit = uEdge.x > 0.0 || uRim.w > 0.0 || uLight.x > 0.0;
    float traced = lit ? (kLine + uLight.y) : 0.0;
    float radius = min(uCornerRadius, halfMinor);
    inset = max(-roundedBoxDistance(centered, halfSize, radius), 0.0);
    normal = roundedBoxNormal(centered, halfSize, radius);
    edge = inset;
    if (traced > 0.0 && inset < traced + pixelDp + kCornerGap * radius) {
      edge = max(cornerInset(centered, halfSize), 0.0);
    }

    float bevel = max(min(uShape.z, halfMinor * 0.5), 1e-3);
    float rise = 1.0 - clamp(inset / bevel, 0.0, 1.0);
    if (lens) {
      shift = normal * -uOptics.x * smoothstep(0.0, bevel, inset)
          * (1.0 - smoothstep(bevel, halfMinor, inset));
    } else {
      float depth = min(uOptics.x, halfMinor) * (1.0 - sqrt(max(1.0 - rise * rise, 0.0)));
      shift = -normal * depth;
    }
    frost = uShape.w + uEdge.z * rise * rise;
  }

  float4 base = sampleFrosted(point + shift, frost);
  if (!inner && uEdge.y > 0.0 && inset < kPartReach) {
    float2 part = normal.yx * 0.5 * uEdge.y
        * (0.6 + 0.4 * abs(normal.y) * max(1.0 - inset / kPartHold, 0.0))
        * (1.0 - smoothstep(kPartHold, kPartReach, inset));
    float4 red = sampleFrosted(point + shift + part, frost);
    float4 blue = sampleFrosted(point + shift - part, frost);
    base = float4(red.r, base.g, blue.b, max(base.a, max(red.a, blue.a)));
  }

  float alpha = base.a;
  float3 color = base.rgb / max(alpha, 1e-4);
  color = mix(float3(dot(color, kLuma)), color, uOptics.y) * uOptics.z;
  if (!inner) {
    color *= 1.0 - uLight.z * abs(normal.x) * exp(-inset / kEndShade);
  }

  float clash = 0.0;
  if (uGlow.w != 0.0) {
    float4 behind = sampleBehind(halfSize)
        + sampleBehind(halfSize * float2(0.4, 0.6))
        + sampleBehind(halfSize * float2(1.6, 0.6))
        + sampleBehind(halfSize * float2(0.4, 1.4))
        + sampleBehind(halfSize * float2(1.6, 1.4));
    behind *= 0.2;
    float behindLuma = dot(behind.rgb / max(behind.a, 1e-4), kLuma);
    float signContrast = uGlow.w >= 0.0 ? 1.0 : -1.0;
    clash = clamp(
      (signContrast * (dot(uTint.rgb, kLuma) - behindLuma) - 0.3) / 0.5,
      0.0,
      1.0
    );
  }
  float cover = uTint.a + (1.0 - uTint.a) * clash * abs(uGlow.w);
  float coverage = alpha * (1.0 - cover) + cover;
  float3 glass = color * alpha * (1.0 - cover) + uTint.rgb * cover;

  if (!inner) {
    float within = max(edge - kLine, 0.0);
    float facing;
    if (lens) {
      facing = smoothstep(0.65, 0.95, abs(normal.y));
    } else {
      float rise2 = normal.y * normal.y;
      float rise4 = rise2 * rise2;
      float rise16 = rise4 * rise4 * rise4 * rise4;
      facing = mix(rise2, 0.5 * rise2 * abs(normal.y) * (1.0 + rise16), uRim.y);
    }
    float band = clamp(1.0 - within / max(uLight.y, 1e-3), 0.0, 1.0);
    float tail = clamp(1.0 - max(inset - kLine, 0.0) / kRimTail, 0.0, 1.0);
    float shine = min(uLight.x * facing * mix(band, tail, uRim.x), 1.0);
    glass += (float3(coverage) - (1.0 - uRim.z) * glass) * shine;

    float line = clamp((kLine - edge) / max(pixelDp, 1e-4) + 0.5, 0.0, 1.0);
    float across = abs(normal.x);
    float darken = mix(uEdge.x, uRim.w, across * across * across);
    if ((uEdge.x > 0.0 || uRim.w > 0.0) && line > 0.0) {
      float4 under = sampleGlass(point);
      float3 dark = max(under.rgb - kLineCap * under.a, 0.22 * under.rgb);
      glass = mix(glass, mix(under.rgb, dark, darken), line);
      coverage = mix(coverage, under.a, line);
    }
  }

  float2 toGlow = point - uGlow.xy;
  float reach = max(uGlowSpread.x * uGlowSpread.x, 1.0);
  glass += uGlow.z * coverage
      * mix(exp(-dot(toGlow, toGlow) / reach), 1.0, uGlowSpread.y);

  return half4(min(glass, float3(coverage)), coverage);
}
"""
