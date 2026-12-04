package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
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

    @Test fun tonalPaletteSnapshotIsStable() {
        val palette = TonalPalette(250.0, 48.0)
        val first = palette.snapshot(listOf(40, 80, 90))
        assertEquals(first, palette.snapshot(listOf(40, 80, 90)))
        val table = ToneTable(first)
        assertEquals(first.getValue(40), table.tone(40))
        assertEquals(Color(first.getValue(90)), table.color(90))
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
