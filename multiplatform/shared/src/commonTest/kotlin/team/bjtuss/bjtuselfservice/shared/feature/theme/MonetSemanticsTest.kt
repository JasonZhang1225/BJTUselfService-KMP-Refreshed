package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertTrue

class MonetSemanticsTest {
    @Test fun semanticColorsMeetContrastOnTheActualPaintedBackgrounds() {
        MonetPalettes.all.forEach { palette ->
            listOf("light" to palette.light, "dark" to palette.dark, "OLED" to palette.black).forEach { (mode, scheme) ->
                val backgrounds = mapOf(
                    "canvas" to scheme.background,
                    "lowest" to scheme.surfaceContainerLowest,
                    "low" to scheme.surfaceContainerLow,
                    "container" to scheme.surfaceContainer,
                    "normal" to scheme.surfaceContainerHigh,
                    "highest" to scheme.surfaceContainerHighest,
                    "today" to scheme.secondaryContainer,
                    "selected" to scheme.primaryContainer,
                )
                backgrounds.forEach { (name, background) ->
                    SemanticRole.entries.forEach { role ->
                        val tone = role.toneOn(background)
                        val sample = "${palette.id}/$mode/$name/$role"
                        assertTrue(contrastRatio(tone.mark, background) >= 3, "$sample mark contrast")
                        assertTrue(contrastRatio(tone.text, background) >= 4.5, "$sample label contrast")
                        assertTrue(contrastRatio(tone.onContainer, tone.container) >= 4.5, "$sample chip text contrast")
                        assertTrue(contrastRatio(tone.container, background) >= 1.16, "$sample chip separation")
                        val chroma = hctFromArgb(tone.container.toArgb()).chroma
                        assertTrue(chroma <= 19, "$sample container chroma $chroma")
                        val range = when (role) {
                            SemanticRole.DEADLINE -> 18.0..35.0
                            SemanticRole.SUBMITTED -> 135.0..155.0
                            SemanticRole.STARTING -> 72.0..95.0
                            SemanticRole.EXAM -> 335.0..355.0
                            else -> null
                        }
                        if (range != null) {
                            listOf(tone.mark, tone.text, tone.onContainer).forEach { color ->
                                val hue = hctFromArgb(color.toArgb()).hue
                                assertTrue(hue in range, "$sample hue $hue outside $range")
                            }
                        }
                    }
                }
            }
        }
    }
}
