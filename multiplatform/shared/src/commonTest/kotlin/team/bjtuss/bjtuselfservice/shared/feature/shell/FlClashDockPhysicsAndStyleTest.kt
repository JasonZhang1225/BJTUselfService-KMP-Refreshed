package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalettes
import team.bjtuss.bjtuselfservice.shared.feature.theme.hctFromArgb
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FlClashDockPhysicsAndStyleTest {
    @Test fun dockSpringsConvergeSmoothlyAndExhibitExpectedQBounce() {
        // Underdamped jelly spring (stiffness=100, ratio=0.4) must overshoot past target cleanly.
        val jelly = DockSpring(0.0)
        jelly.springTo(1.0, DockSprings.jelly)
        var maxJelly = 0.0
        var t = 0.0
        repeat(120) {
            t += 1.0 / 60.0
            jelly.tick(t)
            if (jelly.valueDouble > maxJelly) maxJelly = jelly.valueDouble
        }
        assertTrue(maxJelly > 1.2, "Jelly spring (ratio=0.4) should overshoot > 1.2, got $maxJelly")
        repeat(200) {
            t += 1.0 / 60.0
            jelly.tick(t)
        }
        assertEquals(1.0, jelly.valueDouble, 0.01)
        assertFalse(jelly.isActive)

        // Mid-flight retargeting preserves instantaneous value & velocity without jumping.
        val travel = DockSpring(0.0)
        travel.springTo(3.0, DockSprings.travel)
        var sec = 0.0
        travel.tick(sec)
        repeat(6) {
            sec += 1.0 / 60.0
            travel.tick(sec)
        }
        val beforeValue = travel.valueDouble
        val beforeVel = travel.velocity
        assertTrue(beforeValue in 0.1..2.8 && beforeVel > 1.0)
        travel.springTo(1.0, DockSprings.travel)
        assertEquals(beforeValue, travel.valueDouble, 1e-6)
        assertEquals(beforeVel, travel.velocity, 1e-6)
    }

    @Test fun rubberBandAndLayoutMatchFlClashConstants() {
        assertEquals(0.0, dockRubberBand(0.0, 10.0))
        val nearOriginSlope = dockRubberBand(0.01, 10.0) / 0.01
        assertEquals(0.55, nearOriginSlope, 0.01)
        val clamped = dockRubberBand(10000.0, 10.0)
        assertTrue(clamped in 9.9..10.0)
        assertEquals(-clamped, dockRubberBand(-10000.0, 10.0), 1e-6)

        val two = computeDockLayout(spanDp = 172f, labelWidthsDp = listOf(22f, 22f))
        assertEquals(2, two.cells.size)
        assertEquals(4f, two.inset, 0.01f)
        assertEquals(82f, two.cells[0], 0.01f)
        assertEquals(90f, two.lenses[0], 0.01f)

        val five = computeDockLayout(spanDp = 340f, labelWidthsDp = listOf(22f, 32f, 22f, 22f, 22f))
        assertEquals(5, five.cells.size)
        val totalCovered = five.cells.sum() + five.inset * 2f
        assertEquals(340f, totalCovered, 0.05f)
        assertEquals(0f, five.positionOf(five.centers[0]), 0.01f)
        assertEquals(4f, five.positionOf(five.centers[4]), 0.01f)
    }

    @Test fun stylesMatchPrismUiLightAndDarkRecipes() {
        val light = MonetPalettes.all.first().scheme(darkTheme = false, pureBlack = false)
        val dark = MonetPalettes.all.first().scheme(darkTheme = true, pureBlack = true)

        val pillLight = LiquidGlassStyle.pill(light)
        assertEquals(Color(0x52F6F6F6), pillLight.tint)
        assertEquals(0.22f, pillLight.haze)
        assertEquals(6.0f, pillLight.hazeBlur)
        assertEquals(0.18f, pillLight.contrast)
        assertEquals(1.85f, pillLight.saturation)
        assertEquals(0.32f, pillLight.hairline)

        val pillDark = LiquidGlassStyle.pill(dark)
        val surfaceTone = hctFromArgb(dark.surfaceContainer.toArgb()).tone
        val glassTintTone = hctFromArgb(pillDark.tint.copy(alpha = 1f).toArgb()).tone
        assertTrue(abs((glassTintTone - surfaceTone) - 7.0) < 1.5, "Dark glass tint shifts tone by +7 ($surfaceTone -> $glassTintTone)")
        assertEquals(0.30f, pillDark.tint.alpha, 0.01f)
        assertEquals(-0.18f, pillDark.contrast)
        assertEquals(1.75f, pillDark.saturation)

        val lensDark = LiquidGlassStyle.lens(dark)
        assertEquals(-4.3f, lensDark.refraction)
        assertEquals(5.5f, lensDark.bevel)
        assertEquals(6.5f, lensDark.dispersion)
        assertEquals(1.33f, lensDark.brightness)

        val scaledHalf = lensDark.scale(0.5f)
        assertEquals(-2.15f, scaledHalf.refraction, 1e-4f)
        assertEquals(3.25f, scaledHalf.dispersion, 1e-4f)
        assertEquals(1.165f, scaledHalf.brightness, 1e-3f)

        val lensContentDark = LiquidGlassStyle.lensContent(dark)
        assertEquals(14f, lensContentDark.refraction)
        assertEquals(11.2f, lensContentDark.bevel)
        assertEquals(3.6f, lensContentDark.dispersion)
        assertEquals(2.5f, lensContentDark.rimBlur)

        val innerEmptyForLens = liquidGlassInnerRect(80f, 54f, 27f, lensDark)
        assertEquals(0f, innerEmptyForLens.width)

        val curves = computeSymmetricSuperellipseCurves(340f, 62f, 31f)
        assertTrue(curves.along.n >= 2.0 && curves.across.n >= 2.0)
    }
}
