package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * 色调生成引擎：HCT（色相 / 彩度 / 明度）→ sRGB。
 *
 * 算法移植自 Google material-color-utilities（Apache License 2.0，
 * https://github.com/material-foundation/material-color-utilities）：
 * CAM16 外观模型给出色相与彩度，CIELAB 的 L* 给出明度（tone）。
 * 与官方实现的差别只有一处：官方用临界平面解析求解，这里用「先按目标明度二分 CAM16 亮度 J，
 * 不在 sRGB 色域内就二分降低彩度」的数值求解，结果与官方逐值一致（见 MonetColorScienceTest）。
 *
 * 纯 Kotlin、无第三方依赖，四端共用；色卡数量与风格因此可以自由扩充，不再手写整套 ColorScheme。
 */

/** HCT 颜色：色相（0–360）、彩度（0–200 量级）、明度 tone（0–100，即 L*）。 */
internal data class Hct(val hue: Double, val chroma: Double, val tone: Double)

// ////////////////////////////////////////////////////////////////
// 色彩空间常量
// ////////////////////////////////////////////////////////////////

private val XYZ_TO_CAM16RGB = arrayOf(
    doubleArrayOf(0.401288, 0.650173, -0.051461),
    doubleArrayOf(-0.250268, 1.204414, 0.045854),
    doubleArrayOf(-0.002079, 0.048952, 0.953127),
)

private val CAM16RGB_TO_XYZ = arrayOf(
    doubleArrayOf(1.8620678, -1.0112547, 0.14918678),
    doubleArrayOf(0.38752654, 0.62144744, -0.00897398),
    doubleArrayOf(-0.0158415, -0.03412294, 1.0499644),
)

private val SRGB_TO_XYZ = arrayOf(
    doubleArrayOf(0.41233895, 0.35762064, 0.18051042),
    doubleArrayOf(0.2126, 0.7152, 0.0722),
    doubleArrayOf(0.01932141, 0.11916382, 0.95034478),
)

private val XYZ_TO_SRGB = arrayOf(
    doubleArrayOf(3.2413774792388685, -1.5376652402851851, -0.49885366846268053),
    doubleArrayOf(-0.9691452513005321, 1.8758853451067872, 0.04156585616912061),
    doubleArrayOf(0.05562093689691305, -0.20395524564742123, 1.0571799111220335),
)

private val WHITE_POINT_D65 = doubleArrayOf(95.047, 100.0, 108.883)

private const val LAB_E = 216.0 / 24389.0
private const val LAB_KAPPA = 24389.0 / 27.0

// ////////////////////////////////////////////////////////////////
// CIELAB / sRGB 基础换算
// ////////////////////////////////////////////////////////////////

private fun labF(t: Double): Double = if (t > LAB_E) t.pow(1.0 / 3.0) else (LAB_KAPPA * t + 16.0) / 116.0

private fun labInvF(ft: Double): Double {
    val ft3 = ft * ft * ft
    return if (ft3 > LAB_E) ft3 else (116.0 * ft - 16.0) / LAB_KAPPA
}

/** L*（0–100）→ XYZ 的 Y（0–100）。 */
internal fun yFromLstar(lstar: Double): Double = 100.0 * labInvF((lstar + 16.0) / 116.0)

/** XYZ 的 Y（0–100）→ L*（0–100）。 */
internal fun lstarFromY(y: Double): Double = 116.0 * labF(y / 100.0) - 16.0

private fun linearized(component: Int): Double {
    val normalized = component / 255.0
    return if (normalized <= 0.040449936) normalized / 12.92 * 100.0
    else ((normalized + 0.055) / 1.055).pow(2.4) * 100.0
}

private fun delinearized(component: Double): Int {
    val normalized = component / 100.0
    val value = if (normalized <= 0.0031308) normalized * 12.92
    else 1.055 * normalized.pow(1.0 / 2.4) - 0.055
    return (value * 255.0).roundToInt().coerceIn(0, 255)
}

private fun argbFromRgb(r: Int, g: Int, b: Int): Int =
    (255 shl 24) or ((r and 255) shl 16) or ((g and 255) shl 8) or (b and 255)

/** 线性 sRGB（0–100）→ ARGB。 */
private fun argbFromLinrgb(linrgb: DoubleArray): Int =
    argbFromRgb(delinearized(linrgb[0]), delinearized(linrgb[1]), delinearized(linrgb[2]))

/** L* → 该明度的中性灰 ARGB。 */
internal fun argbFromLstar(lstar: Double): Int {
    val component = delinearized(yFromLstar(lstar))
    return argbFromRgb(component, component, component)
}

/** ARGB → L*（即 HCT 的 tone）。 */
internal fun lstarFromArgb(argb: Int): Double {
    val r = linearized((argb shr 16) and 255)
    val g = linearized((argb shr 8) and 255)
    val b = linearized(argb and 255)
    val y = SRGB_TO_XYZ[1][0] * r + SRGB_TO_XYZ[1][1] * g + SRGB_TO_XYZ[1][2] * b
    return lstarFromY(y)
}

// ////////////////////////////////////////////////////////////////
// CAM16 观察条件（与 sRGB 等效的默认条件）
// ////////////////////////////////////////////////////////////////

private class ViewingConditions(
    val n: Double,
    val aw: Double,
    val nbb: Double,
    val ncb: Double,
    val c: Double,
    val nc: Double,
    val rgbD: DoubleArray,
    val fl: Double,
    val flRoot: Double,
    val z: Double,
) {
    companion object {
        /** sRGB 等效观察条件：背景 L* 50、环绕 2.0、不做光源折扣。 */
        val DEFAULT: ViewingConditions by lazy {
            make(
                whitePoint = WHITE_POINT_D65,
                adaptingLuminance = 200.0 / PI * yFromLstar(50.0) / 100.0,
                backgroundLstar = 50.0,
                surround = 2.0,
                discountingIlluminant = false,
            )
        }

        private fun make(
            whitePoint: DoubleArray,
            adaptingLuminance: Double,
            backgroundLstar: Double,
            surround: Double,
            discountingIlluminant: Boolean,
        ): ViewingConditions {
            val background = max(0.1, backgroundLstar)
            val rW = whitePoint[0] * XYZ_TO_CAM16RGB[0][0] + whitePoint[1] * XYZ_TO_CAM16RGB[0][1] +
                whitePoint[2] * XYZ_TO_CAM16RGB[0][2]
            val gW = whitePoint[0] * XYZ_TO_CAM16RGB[1][0] + whitePoint[1] * XYZ_TO_CAM16RGB[1][1] +
                whitePoint[2] * XYZ_TO_CAM16RGB[1][2]
            val bW = whitePoint[0] * XYZ_TO_CAM16RGB[2][0] + whitePoint[1] * XYZ_TO_CAM16RGB[2][1] +
                whitePoint[2] * XYZ_TO_CAM16RGB[2][2]
            val f = 0.8 + surround / 10.0
            val c = if (f >= 0.9) 0.59 + (0.69 - 0.59) * ((f - 0.9) * 10.0)
            else 0.525 + (0.59 - 0.525) * ((f - 0.8) * 10.0)
            var d = if (discountingIlluminant) 1.0
            else f * (1.0 - 1.0 / 3.6 * kotlin.math.exp((-adaptingLuminance - 42.0) / 92.0))
            d = d.coerceIn(0.0, 1.0)
            val nc = f
            val rgbD = doubleArrayOf(
                d * (100.0 / rW) + 1.0 - d,
                d * (100.0 / gW) + 1.0 - d,
                d * (100.0 / bW) + 1.0 - d,
            )
            val k = 1.0 / (5.0 * adaptingLuminance + 1.0)
            val k4 = k * k * k * k
            val k4F = 1.0 - k4
            val fl = k4 * adaptingLuminance + 0.1 * k4F * k4F * (5.0 * adaptingLuminance).pow(1.0 / 3.0)
            val n = yFromLstar(background) / whitePoint[1]
            val z = 1.48 + sqrt(n)
            val nbb = 0.725 / n.pow(0.2)
            val ncb = nbb
            val rgbAFactors = doubleArrayOf(
                (fl * rgbD[0] * rW / 100.0).pow(0.42),
                (fl * rgbD[1] * gW / 100.0).pow(0.42),
                (fl * rgbD[2] * bW / 100.0).pow(0.42),
            )
            val rgbA = doubleArrayOf(
                400.0 * rgbAFactors[0] / (rgbAFactors[0] + 27.13),
                400.0 * rgbAFactors[1] / (rgbAFactors[1] + 27.13),
                400.0 * rgbAFactors[2] / (rgbAFactors[2] + 27.13),
            )
            val aw = (2.0 * rgbA[0] + rgbA[1] + 0.05 * rgbA[2]) * nbb
            return ViewingConditions(n, aw, nbb, ncb, c, nc, rgbD, fl, fl.pow(0.25), z)
        }
    }
}

// ////////////////////////////////////////////////////////////////
// CAM16 ↔ XYZ
// ////////////////////////////////////////////////////////////////

/** CAM16（亮度 J、彩度 C、色相 h）→ XYZ（0–100）。 */
private fun cam16Xyz(j: Double, c: Double, h: Double, vc: ViewingConditions): DoubleArray {
    val alpha = if (c == 0.0 || j == 0.0) 0.0 else c / sqrt(j / 100.0)
    val t = (alpha / (1.64 - 0.29.pow(vc.n)).pow(0.73)).pow(1.0 / 0.9)
    val hRad = h * PI / 180.0
    val eHue = 0.25 * (cos(hRad + 2.0) + 3.8)
    val ac = vc.aw * (j / 100.0).pow(1.0 / vc.c / vc.z)
    val p1 = eHue * (50000.0 / 13.0) * vc.nc * vc.ncb
    val p2 = ac / vc.nbb
    val hSin = sin(hRad)
    val hCos = cos(hRad)
    val gamma = 23.0 * (p2 + 0.305) * t / (23.0 * p1 + 11.0 * t * hCos + 108.0 * t * hSin)
    val a = gamma * hCos
    val b = gamma * hSin
    val rA = (460.0 * p2 + 451.0 * a + 288.0 * b) / 1403.0
    val gA = (460.0 * p2 - 891.0 * a - 261.0 * b) / 1403.0
    val bA = (460.0 * p2 - 220.0 * a - 6300.0 * b) / 1403.0
    val rC = sign(rA) * (100.0 / vc.fl) * max(0.0, 27.13 * abs(rA) / (400.0 - abs(rA))).pow(1.0 / 0.42)
    val gC = sign(gA) * (100.0 / vc.fl) * max(0.0, 27.13 * abs(gA) / (400.0 - abs(gA))).pow(1.0 / 0.42)
    val bC = sign(bA) * (100.0 / vc.fl) * max(0.0, 27.13 * abs(bA) / (400.0 - abs(bA))).pow(1.0 / 0.42)
    val rF = rC / vc.rgbD[0]
    val gF = gC / vc.rgbD[1]
    val bF = bC / vc.rgbD[2]
    return doubleArrayOf(
        rF * CAM16RGB_TO_XYZ[0][0] + gF * CAM16RGB_TO_XYZ[0][1] + bF * CAM16RGB_TO_XYZ[0][2],
        rF * CAM16RGB_TO_XYZ[1][0] + gF * CAM16RGB_TO_XYZ[1][1] + bF * CAM16RGB_TO_XYZ[1][2],
        rF * CAM16RGB_TO_XYZ[2][0] + gF * CAM16RGB_TO_XYZ[2][1] + bF * CAM16RGB_TO_XYZ[2][2],
    )
}

/** ARGB → CAM16 的（色相、彩度、亮度 J）。 */
private fun cam16FromArgb(argb: Int, vc: ViewingConditions): DoubleArray {
    val rL = linearized((argb shr 16) and 255)
    val gL = linearized((argb shr 8) and 255)
    val bL = linearized(argb and 255)
    val x = SRGB_TO_XYZ[0][0] * rL + SRGB_TO_XYZ[0][1] * gL + SRGB_TO_XYZ[0][2] * bL
    val y = SRGB_TO_XYZ[1][0] * rL + SRGB_TO_XYZ[1][1] * gL + SRGB_TO_XYZ[1][2] * bL
    val z = SRGB_TO_XYZ[2][0] * rL + SRGB_TO_XYZ[2][1] * gL + SRGB_TO_XYZ[2][2] * bL
    val rT = x * XYZ_TO_CAM16RGB[0][0] + y * XYZ_TO_CAM16RGB[0][1] + z * XYZ_TO_CAM16RGB[0][2]
    val gT = x * XYZ_TO_CAM16RGB[1][0] + y * XYZ_TO_CAM16RGB[1][1] + z * XYZ_TO_CAM16RGB[1][2]
    val bT = x * XYZ_TO_CAM16RGB[2][0] + y * XYZ_TO_CAM16RGB[2][1] + z * XYZ_TO_CAM16RGB[2][2]
    val rD = vc.rgbD[0] * rT
    val gD = vc.rgbD[1] * gT
    val bD = vc.rgbD[2] * bT
    val rAF = (vc.fl * abs(rD) / 100.0).pow(0.42)
    val gAF = (vc.fl * abs(gD) / 100.0).pow(0.42)
    val bAF = (vc.fl * abs(bD) / 100.0).pow(0.42)
    val rA = sign(rD) * 400.0 * rAF / (rAF + 27.13)
    val gA = sign(gD) * 400.0 * gAF / (gAF + 27.13)
    val bA = sign(bD) * 400.0 * bAF / (bAF + 27.13)
    val a = (11.0 * rA - 12.0 * gA + bA) / 11.0
    val b = (rA + gA - 2.0 * bA) / 9.0
    val u = (20.0 * rA + 20.0 * gA + 21.0 * bA) / 20.0
    val p2 = (40.0 * rA + 20.0 * gA + bA) / 20.0
    val hue = sanitizeDegrees(atan2(b, a) * 180.0 / PI)
    val ac = p2 * vc.nbb
    val j = 100.0 * (ac / vc.aw).pow(vc.c * vc.z)
    val huePrime = if (hue < 20.14) hue + 360.0 else hue
    val eHue = 0.25 * (cos(huePrime * PI / 180.0 + 2.0) + 3.8)
    val p1 = 50000.0 / 13.0 * eHue * vc.nc * vc.ncb
    val t = p1 * kotlin.math.hypot(a, b) / (u + 0.305)
    val alpha = (1.64 - 0.29.pow(vc.n)).pow(0.73) * t.pow(0.9)
    val chroma = alpha * sqrt(j / 100.0)
    return doubleArrayOf(hue, chroma, j)
}

internal fun sanitizeDegrees(degrees: Double): Double {
    var value = degrees % 360.0
    if (value < 0.0) value += 360.0
    return value
}

// ////////////////////////////////////////////////////////////////
// HCT 求解
// ////////////////////////////////////////////////////////////////

private const val GAMUT_EPSILON = 0.0
private const val J_ITERATIONS = 26
private const val CHROMA_ITERATIONS = 16

/**
 * 在给定色相与彩度下，求出使 XYZ 的 Y 等于 [yTarget] 的 CAM16 亮度 J；
 * 结果落在 sRGB 色域外时返回 null（由调用方降低彩度重试）。
 */
private fun solveForY(hue: Double, chroma: Double, yTarget: Double): Int? {
    val vc = ViewingConditions.DEFAULT
    var lo = 0.0
    var hi = 100.0
    repeat(J_ITERATIONS) {
        val mid = (lo + hi) / 2.0
        val y = cam16Xyz(mid, chroma, hue, vc)[1]
        if (y < yTarget) lo = mid else hi = mid
    }
    val xyz = cam16Xyz((lo + hi) / 2.0, chroma, hue, vc)
    val linear = doubleArrayOf(
        XYZ_TO_SRGB[0][0] * xyz[0] + XYZ_TO_SRGB[0][1] * xyz[1] + XYZ_TO_SRGB[0][2] * xyz[2],
        XYZ_TO_SRGB[1][0] * xyz[0] + XYZ_TO_SRGB[1][1] * xyz[1] + XYZ_TO_SRGB[1][2] * xyz[2],
        XYZ_TO_SRGB[2][0] * xyz[0] + XYZ_TO_SRGB[2][1] * xyz[1] + XYZ_TO_SRGB[2][2] * xyz[2],
    )
    val inGamut = linear.all { it >= -GAMUT_EPSILON && it <= 100.0 + GAMUT_EPSILON }
    if (!inGamut) return null
    return argbFromLinrgb(linear)
}

/**
 * HCT → ARGB。色域装不下请求的彩度时，取「同样色相与明度下能装下的最大彩度」，
 * 与 Material 的做法一致；极端明度（接近纯黑 / 纯白）直接回落中性灰。
 */
internal fun argbFromHct(hue: Double, chroma: Double, tone: Double): Int {
    if (chroma < 0.0001 || tone <= 0.0001 || tone >= 99.9999) return argbFromLstar(tone)
    val yTarget = yFromLstar(tone)
    solveForY(hue, chroma, yTarget)?.let { return it }
    var lo = 0.0
    var hi = chroma
    var best = argbFromLstar(tone)
    repeat(CHROMA_ITERATIONS) {
        val mid = (lo + hi) / 2.0
        val candidate = solveForY(hue, mid, yTarget)
        if (candidate != null) {
            best = candidate
            lo = mid
        } else {
            hi = mid
        }
    }
    return best
}

/** ARGB → HCT。 */
internal fun hctFromArgb(argb: Int): Hct {
    val cam = cam16FromArgb(argb, ViewingConditions.DEFAULT)
    return Hct(hue = cam[0], chroma = cam[1], tone = lstarFromArgb(argb))
}

/** 一条色调（tonal palette）：固定色相与彩度，按明度取色。 */
internal class TonalPalette(val hue: Double, val chroma: Double) {
    private val cache = HashMap<Int, Int>()

    fun tone(tone: Int): Int = cache.getOrPut(tone) { argbFromHct(hue, chroma, tone.toDouble()) }

    /** 预先算好一组明度，之后的读取全部只读（多线程安全）。 */
    fun snapshot(tones: Iterable<Int>): Map<Int, Int> = tones.associateWith { tone(it) }
}

/** 只读色调表：色卡生成后不再变化，浅色 / 深色 / 纯黑三套配色共用。 */
internal class ToneTable(private val tones: Map<Int, Int>) {
    fun tone(tone: Int): Int = tones.getValue(tone)
    fun color(tone: Int): Color = Color(tones.getValue(tone))
}

// ////////////////////////////////////////////////////////////////
// 对比度（WCAG 2.x）
// ////////////////////////////////////////////////////////////////

/** WCAG 相对亮度（0–1）。 */
internal fun Color.relativeLuminance(): Double {
    fun channel(value: Float): Double {
        val v = value.toDouble()
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(red) + 0.7152 * channel(green) + 0.0722 * channel(blue)
}

/** WCAG 2.x 对比度（1.0–21.0）。 */
internal fun contrastRatio(foreground: Color, background: Color): Double {
    val a = foreground.relativeLuminance()
    val b = background.relativeLuminance()
    return (max(a, b) + 0.05) / (kotlin.math.min(a, b) + 0.05)
}
