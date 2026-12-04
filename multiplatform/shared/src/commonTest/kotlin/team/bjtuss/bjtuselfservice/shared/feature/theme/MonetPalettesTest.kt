package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MonetPalettesTest {
    @Test fun paletteListIsBoundedAndIdsAreUnique() {
        val ids = MonetPalettes.all.map { it.id }
        assertTrue(ids.size in 6..8, "色卡数量应在 6–8 组之间，实际 ${ids.size}")
        assertEquals(ids.size, ids.toSet().size, "色卡 id 必须唯一")
        assertEquals(MonetPalettes.BRAND_ID, ids.first(), "默认交大蓝应排在第一位")
        MonetPalettes.all.forEach { assertTrue(it.name.isNotBlank(), "色卡必须有中文名") }
    }

    @Test fun nullAndUnknownIdsFallBackToPlatformDefault() {
        assertNull(MonetPalettes.byId(null))
        assertNull(MonetPalettes.byId("no-such-palette"))
        assertNull(monetSchemeFor(null, darkTheme = false))
        assertNull(monetSchemeFor("no-such-palette", darkTheme = true))
        assertEquals(MonetPalettes.all.first().light, monetSchemeFor(MonetPalettes.BRAND_ID, darkTheme = false))
        assertEquals(MonetPalettes.all.first().dark, monetSchemeFor(MonetPalettes.BRAND_ID, darkTheme = true))
    }

    @Test fun errorRolesStayAtMaterialDefaultsSoSemanticsDoNotDrift() {
        val lightDefaults = lightColorScheme()
        val darkDefaults = darkColorScheme()
        MonetPalettes.all.forEach { palette ->
            assertEquals(lightDefaults.error, palette.light.error, "${palette.id} 浅色错误色被改写")
            assertEquals(lightDefaults.onError, palette.light.onError, "${palette.id} 浅色 onError 被改写")
            assertEquals(lightDefaults.errorContainer, palette.light.errorContainer, "${palette.id} 浅色 errorContainer 被改写")
            assertEquals(lightDefaults.onErrorContainer, palette.light.onErrorContainer, "${palette.id} 浅色 onErrorContainer 被改写")
            assertEquals(darkDefaults.error, palette.dark.error, "${palette.id} 深色错误色被改写")
            assertEquals(darkDefaults.onError, palette.dark.onError, "${palette.id} 深色 onError 被改写")
            assertEquals(darkDefaults.errorContainer, palette.dark.errorContainer, "${palette.id} 深色 errorContainer 被改写")
            assertEquals(darkDefaults.onErrorContainer, palette.dark.onErrorContainer, "${palette.id} 深色 onErrorContainer 被改写")
        }
    }

    @Test fun textPairsMeetContrastInLightAndDark() {
        MonetPalettes.all.forEach { palette ->
            listOf("浅色" to palette.light, "深色" to palette.dark).forEach { (mode, scheme) ->
                textPairs.forEach { (foreground, background, minimum) ->
                    val ratio = contrast(scheme.role(foreground), scheme.role(background))
                    assertTrue(
                        ratio >= minimum,
                        "${palette.id}/$mode：$foreground on $background 对比度 ${ratio.fmt()} < $minimum",
                    )
                }
            }
        }
    }

    @Test fun surfacesStayDistinctFromEachOther() {
        MonetPalettes.all.forEach { palette ->
            listOf("浅色" to palette.light, "深色" to palette.dark).forEach { (mode, scheme) ->
                val containers = listOf(
                    scheme.surfaceContainerLowest, scheme.surfaceContainerLow, scheme.surfaceContainer,
                    scheme.surfaceContainerHigh, scheme.surfaceContainerHighest,
                )
                containers.forEachIndexed { index, color ->
                    assertTrue(
                        containers.drop(index + 1).none { it == color },
                        "${palette.id}/$mode：容器色出现重复值 $color",
                    )
                }
                assertTrue(
                    scheme.primary != scheme.secondaryContainer,
                    "${palette.id}/$mode：主色与次容器色撞色",
                )
            }
        }
    }

    private val textPairs = listOf(
        Triple("onPrimary", "primary", 4.5),
        Triple("onPrimaryContainer", "primaryContainer", 4.5),
        Triple("onSecondary", "secondary", 4.5),
        Triple("onSecondaryContainer", "secondaryContainer", 4.5),
        Triple("onTertiary", "tertiary", 4.5),
        Triple("onTertiaryContainer", "tertiaryContainer", 4.5),
        Triple("onBackground", "background", 4.5),
        Triple("onSurface", "surface", 4.5),
        Triple("onSurfaceVariant", "surfaceVariant", 4.5),
        Triple("inverseOnSurface", "inverseSurface", 4.5),
        Triple("onSurface", "surfaceContainer", 4.5),
        Triple("onSurface", "surfaceContainerHigh", 4.5),
        Triple("onSurface", "surfaceContainerHighest", 4.5),
        Triple("onSurface", "surfaceContainerLow", 4.5),
        Triple("onSurface", "surfaceContainerLowest", 4.5),
        Triple("onSurfaceVariant", "surfaceContainer", 4.5),
        Triple("primary", "surface", 3.0),
        Triple("primary", "background", 3.0),
        Triple("outline", "surface", 3.0),
    )

    private fun ColorScheme.role(name: String): Color = when (name) {
        "primary" -> primary
        "onPrimary" -> onPrimary
        "primaryContainer" -> primaryContainer
        "onPrimaryContainer" -> onPrimaryContainer
        "secondary" -> secondary
        "onSecondary" -> onSecondary
        "secondaryContainer" -> secondaryContainer
        "onSecondaryContainer" -> onSecondaryContainer
        "tertiary" -> tertiary
        "onTertiary" -> onTertiary
        "tertiaryContainer" -> tertiaryContainer
        "onTertiaryContainer" -> onTertiaryContainer
        "background" -> background
        "onBackground" -> onBackground
        "surface" -> surface
        "onSurface" -> onSurface
        "surfaceVariant" -> surfaceVariant
        "onSurfaceVariant" -> onSurfaceVariant
        "inverseSurface" -> inverseSurface
        "inverseOnSurface" -> inverseOnSurface
        "outline" -> outline
        "surfaceContainer" -> surfaceContainer
        "surfaceContainerHigh" -> surfaceContainerHigh
        "surfaceContainerHighest" -> surfaceContainerHighest
        "surfaceContainerLow" -> surfaceContainerLow
        "surfaceContainerLowest" -> surfaceContainerLowest
        else -> error("未登记的色槽 $name")
    }
}

private fun Double.fmt(): String {
    val scaled = (this * 100).toInt()
    return "${scaled / 100}.${(scaled % 100).toString().padStart(2, '0')}"
}

/** WCAG 2.x 相对亮度对比度（1.0–21.0）。 */
internal fun contrast(foreground: Color, background: Color): Double {
    val a = foreground.relativeLuminance()
    val b = background.relativeLuminance()
    return (max(a, b) + 0.05) / (min(a, b) + 0.05)
}

internal fun Color.relativeLuminance(): Double {
    fun channel(value: Float): Double {
        val v = value.toDouble()
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(red) + 0.7152 * channel(green) + 0.0722 * channel(blue)
}
