package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 色调引擎的黄金测试。期望值全部来自 Google 官方 `material-color-utilities`
 * （`TonalPalette.fromHueAndChroma(h, c).tone(t)`，npm `@material/material-color-utilities`），
 * 逐值比对：矩阵常量、明度换算或色域判定写错一个数，这里就会失败。
 */
class MonetColorScienceTest {
    @Test fun hctFromArgbMatchesOfficialLibrary() {
        val hct = hctFromArgb(0xFF6750A4.toInt())
        assertClose(hct.hue, 298.9810, 0.01, "hue")
        assertClose(hct.chroma, 47.8565, 0.01, "chroma")
        assertClose(hct.tone, 40.0832, 0.01, "tone")
    }

    @Test fun solverMatchesOfficialTonalPalette() {
        goldenTones.forEach { case ->
            assertEquals(
                case.expected,
                argbFromHct(case.hue, case.chroma, case.tone.toDouble()),
                "HCT(${case.hue}, ${case.chroma}, ${case.tone})",
            )
        }
    }

    @Test fun extremeTonesFallBackToGrayscale() {
        assertEquals(0xFF000000.toInt(), argbFromHct(120.0, 48.0, 0.0))
        assertEquals(0xFFFFFFFF.toInt(), argbFromHct(120.0, 48.0, 100.0))
        // 彩度为 0 时就是同明度的中性灰。
        assertEquals(argbFromLstar(40.0), argbFromHct(120.0, 0.0, 40.0))
    }

    @Test fun lstarRoundTripsThroughGrayscale() {
        listOf(0.0, 10.0, 40.0, 50.0, 90.0, 98.0, 100.0).forEach { tone ->
            assertClose(lstarFromArgb(argbFromLstar(tone)), tone, 0.5, "L* 往返 $tone")
        }
    }

    @Test fun contrastRatioMatchesWcagExtremes() {
        assertEquals(21.0, contrastRatio(Color.White, Color.Black), 0.001)
        assertEquals(1.0, contrastRatio(Color.White, Color.White), 0.001)
    }

    @Test fun oklabDistanceUsesLinearSrgbAndUnitLightness() {
        assertEquals(0.0, okLabDistance(Color.Red, Color.Red), 0.00001)
        assertEquals(1.0, okLabDistance(Color.White, Color.Black), 0.00001)
        assertEquals(0.53709, okLabDistance(Color.Red, Color.Blue), 0.0001)
    }

    @Test fun toneTableKeepsTheSolverColorsOnRepeatedReads() {
        val tones = listOf(40, 80, 90)
        val table = ToneTable(250.0, 48.0, tones)
        repeat(2) {
            for (tone in tones) {
                val expected = argbFromHct(250.0, 48.0, tone.toDouble())
                assertEquals(expected, table.tone(tone))
                assertEquals(Color(expected), table.color(tone))
            }
        }
    }

    private fun assertClose(actual: Double, expected: Double, tolerance: Double, what: String) {
        assertTrue(abs(actual - expected) <= tolerance, "$what：实际 $actual，期望 $expected（±$tolerance）")
    }

    private data class GoldenTone(val hue: Double, val chroma: Double, val tone: Int, val expected: Int)

    private companion object {
        /** (色相, 彩度, 明度) → 官方库给出的 ARGB。 */
        val goldenTones = listOf(
            GoldenTone(298.981, 36.0, 40, 0xFF65558F.toInt()),
            GoldenTone(298.981, 36.0, 90, 0xFFE9DDFF.toInt()),
            GoldenTone(298.981, 16.0, 40, 0xFF625B71.toInt()),
            GoldenTone(358.981, 24.0, 40, 0xFF7E5260.toInt()),
            GoldenTone(25.0, 84.0, 40, 0xFFBA1A1A.toInt()),
            GoldenTone(25.0, 84.0, 90, 0xFFFFDAD6.toInt()),
            GoldenTone(25.0, 84.0, 30, 0xFF93000A.toInt()),
            GoldenTone(120.0, 48.0, 40, 0xFF566500.toInt()),
            GoldenTone(120.0, 48.0, 80, 0xFFBDD062.toInt()),
            GoldenTone(200.0, 60.0, 40, 0xFF00696C.toInt()),
            GoldenTone(200.0, 60.0, 90, 0xFF47F9FF.toInt()),
            GoldenTone(55.0, 70.0, 40, 0xFF944B00.toInt()),
            GoldenTone(55.0, 70.0, 20, 0xFF4F2500.toInt()),
            GoldenTone(320.0, 40.0, 95, 0xFFFEEBFF.toInt()),
            GoldenTone(10.0, 30.0, 6, 0xFF2C050E.toInt()),
            GoldenTone(250.0, 90.0, 50, 0xFF007CC4.toInt()),
            GoldenTone(180.0, 12.0, 98, 0xFFEBFEF7.toInt()),
            GoldenTone(90.0, 150.0, 60, 0xFFB28B00.toInt()),
            GoldenTone(300.0, 5.0, 50, 0xFF79767B.toInt()),
        )
    }
}


// The test matrix measures the final sRGB rendering, after HCT gamut mapping.
internal fun okLabDistance(first: Color, second: Color): Double {
    val a = first.okLab()
    val b = second.okLab()
    return sqrt(a.zip(b).sumOf { (x, y) -> (x - y) * (x - y) })
}

private fun Color.okLab(): List<Double> {
    fun linear(channel: Float): Double =
        if (channel <= 0.04045f) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
    val r = linear(red)
    val g = linear(green)
    val b = linear(blue)
    val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
    return listOf(
        0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
        1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
        0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
    )
}
