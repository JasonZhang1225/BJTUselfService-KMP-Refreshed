package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 色卡规则：数量与 id、角色明度表、错误色不随主题漂移、文本对比度、容器阶梯、纯黑规则。
 * 任一色卡改色或改风格后，这里的断言会立刻告诉我们哪里被破坏了。
 */
class MonetPalettesTest {
    @Test fun paletteListIsBoundedAndIdsAreUnique() {
        val ids = MonetPalettes.all.map { it.id }
        assertEquals(15, ids.size)
        assertEquals(ids.size, ids.toSet().size, "色卡 id 必须唯一")
        assertEquals(MonetPalettes.BRAND_ID, ids.first(), "默认交大蓝应排在第一位")
        MonetPalettes.all.forEach { assertTrue(it.name.isNotBlank(), "色卡必须有中文名") }
    }

    @Test fun legacyIdsSurviveTheExpansion() {
        // 老用户保存过的 id 必须仍然有效，否则升级后配色会悄悄回落到默认。
        listOf(
            "bjtublue", "gare", "magpie", "cliff", "lagoon", "waterlily", "japanesebridge", "giverny",
            "haystack", "sunflower", "sunrise", "sangiorgio", "camellia", "parliament", "iris",
        )
            .forEach { id -> assertTrue(MonetPalettes.byId(id) != null, "旧 id $id 失效") }
    }

    @Test fun nullAndUnknownIdsFallBackToPlatformDefault() {
        assertNull(MonetPalettes.byId(null))
        assertNull(MonetPalettes.byId("no-such-palette"))
        assertNull(monetSchemeFor(null, darkTheme = false))
        assertNull(monetSchemeFor("no-such-palette", darkTheme = true))
        assertEquals(MonetPalettes.brand.light, monetSchemeFor(MonetPalettes.BRAND_ID, darkTheme = false))
        assertEquals(MonetPalettes.brand.dark, monetSchemeFor(MonetPalettes.BRAND_ID, darkTheme = true))
    }

    @Test fun emotionCanvasAndContainerTonesMatchTheDesign() {
        MonetPalettes.all.forEach { palette ->
            val light = palette.light
            val dark = palette.dark
            assertEquals(light.background, light.surface, palette.id)
            assertEquals(dark.background, dark.surface, palette.id)
            val canvas = hctFromArgb(light.background.toArgb())
            assertTrue(canvas.tone in 90.7..96.3, "${palette.id} light canvas tone ${canvas.tone}")
            assertTrue(canvas.chroma in 4.5..12.8, "${palette.id} light canvas chroma ${canvas.chroma}")
            assertTrue(lstarFromArgb(dark.background.toArgb()) in 4.7..9.3, "${palette.id} dark canvas")
            assertTrue(lstarFromArgb(light.surfaceContainerLowest.toArgb()) in 98.0..100.0)
            assertTrue(okLabDistance(light.background, light.surfaceContainerLowest) >= 0.028, palette.id)
            assertEquals(40.0, lstarFromArgb(light.primary.toArgb()), 0.25, palette.id)
            assertEquals(80.0, lstarFromArgb(dark.primary.toArgb()), 0.25, palette.id)
            val lightLadder = light.containers().map { lstarFromArgb(it.toArgb()) }
            val darkLadder = dark.containers().map { lstarFromArgb(it.toArgb()) }
            assertTrue(lightLadder.zipWithNext().all { (first, next) -> first > next }, palette.id)
            assertTrue(darkLadder.zipWithNext().all { (first, next) -> first < next }, palette.id)
        }
    }

    @Test fun nearbyPalettesHaveDistinctCanvasOrAccentsInBothModes() {
        val ids = listOf("gare", "magpie", "cliff", "lagoon", "waterlily", "japanesebridge")
        val palettes = ids.map { requireNotNull(MonetPalettes.byId(it)) }
        for (dark in listOf(false, true)) {
            palettes.forEachIndexed { index, first ->
                palettes.drop(index + 1).forEach { second ->
                    val a = first.scheme(dark)
                    val b = second.scheme(dark)
                    val distances = listOf(
                        okLabDistance(a.background, b.background),
                        okLabDistance(a.surfaceContainerLow, b.surfaceContainerLow),
                        okLabDistance(a.primary, b.primary),
                        okLabDistance(a.secondaryContainer, b.secondaryContainer),
                        okLabDistance(a.tertiaryContainer, b.tertiaryContainer),
                    )
                    val thresholds = listOf(0.016, 0.014, 0.035, 0.026, 0.027)
                    assertTrue(
                        distances.zip(thresholds).count { (distance, minimum) -> distance >= minimum } >= 2,
                        "${first.id}/${second.id} dark=$dark OKLab distances $distances",
                    )
                }
            }
        }
    }

    @Test fun previewVariantsLeaveTheSavedRecipeIntact() {
        MonetPalettes.all.forEach { palette ->
            val standard = palette.scheme(false)
            val contrasting = palette.scheme(false, variant = MonetVariant.CONTRASTING)
            val rich = palette.scheme(false, variant = MonetVariant.RICH)
            assertEquals(standard.background, contrasting.background)
            assertTrue(standard.secondary != contrasting.secondary || standard.tertiary != contrasting.tertiary)
            assertTrue(standard.background != rich.background || standard.primary != rich.primary)
            assertEquals(standard, palette.scheme(false))
        }
    }

    @Test fun errorRolesAreIdenticalAcrossPalettes() {
        val reference = MonetPalettes.brand.light
        MonetPalettes.all.forEach { palette ->
            assertEquals(reference.error, palette.light.error, "${palette.id} 浅色错误色被改写")
            assertEquals(reference.errorContainer, palette.light.errorContainer, "${palette.id} 浅色 errorContainer 被改写")
            assertEquals(reference.onErrorContainer, palette.light.onErrorContainer, "${palette.id} 浅色 onErrorContainer 被改写")
        }
        // 错误色必须仍是 Material 的红色调（色相 25、彩度 84），语义不能因为换色卡而漂移。
        assertEquals(0xFFBA1A1A.toInt(), reference.error.toArgbInt(), "浅色错误色应等于 Material 默认")
        assertEquals(0xFFFFDAD6.toInt(), reference.errorContainer.toArgbInt(), "浅色错误容器应等于 Material 默认")
    }

    @Test fun textPairsMeetContrastInEveryMode() {
        MonetPalettes.all.forEach { palette ->
            modes(palette).forEach { (mode, scheme) ->
                textPairs.forEach { (foreground, background, minimum) ->
                    val ratio = contrastRatio(scheme.role(foreground), scheme.role(background))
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
            modes(palette).forEach { (mode, scheme) ->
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
                assertTrue(scheme.primary != scheme.secondaryContainer, "${palette.id}/$mode：主色与次容器色撞色")
                assertTrue(scheme.primary != scheme.tertiaryContainer, "${palette.id}/$mode：主色与三色容器撞色")
            }
        }
    }

    @Test fun pureBlackKeepsTheSurfaceLadder() {
        MonetPalettes.all.forEach { palette ->
            val black = palette.black
            assertEquals(Color.Black, black.background, "${palette.id}：纯黑背景应为纯黑")
            assertEquals(Color.Black, black.surface, "${palette.id}：纯黑表面应为纯黑")
            assertTrue(black.surfaceContainerLowest != Color.Black, palette.id)
            palette.dark.containers().zip(black.containers()).forEach { (dark, oled) ->
                assertTrue(lstarFromArgb(dark.toArgb()) > lstarFromArgb(oled.toArgb()), palette.id)
            }
            // 卡片层级必须保留，否则无描边的卡片会和页面底色融成一片。
            assertTrue(black.surfaceContainer != Color.Black, "${palette.id}：纯黑下卡片容器不能也是纯黑")
            assertTrue(
                contrastRatio(black.onSurface, black.surfaceContainer) >= 4.5,
                "${palette.id}：纯黑下卡片文字对比度不足",
            )
            assertTrue(black.primary == palette.dark.primary, "${palette.id}：纯黑不应改动主色")
            // 纯黑只影响深色。
            assertEquals(palette.light, palette.scheme(darkTheme = false, pureBlack = true))
        }
    }

    private fun ColorScheme.containers() = listOf(
        surfaceContainerLowest, surfaceContainerLow, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest,
    )

    private fun modes(palette: MonetPalette): List<Pair<String, ColorScheme>> = listOf(
        "浅色" to palette.light,
        "深色" to palette.dark,
        "纯黑" to palette.black,
    )

    private val textPairs = listOf(
        Triple("onPrimary", "primary", 4.5),
        Triple("onPrimaryContainer", "primaryContainer", 4.5),
        Triple("onSecondary", "secondary", 4.5),
        Triple("onSecondaryContainer", "secondaryContainer", 4.5),
        Triple("onTertiary", "tertiary", 4.5),
        Triple("onTertiaryContainer", "tertiaryContainer", 4.5),
        Triple("onError", "error", 4.5),
        Triple("onErrorContainer", "errorContainer", 4.5),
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
        // 课程名等用主色画在卡片上：必须达到正文对比度。
        Triple("primary", "surfaceContainerLow", 4.5),
        Triple("primary", "surfaceContainer", 4.5),
        Triple("primary", "surfaceContainerHigh", 4.5),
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
        "error" -> error
        "onError" -> onError
        "errorContainer" -> errorContainer
        "onErrorContainer" -> onErrorContainer
        "background" -> background
        "onBackground" -> onBackground
        "surface" -> surface
        "onSurface" -> onSurface
        "surfaceVariant" -> surfaceVariant
        "onSurfaceVariant" -> onSurfaceVariant
        "inverseSurface" -> inverseSurface
        "inverseOnSurface" -> inverseOnSurface
        "outline" -> outline
        "outlineVariant" -> outlineVariant
        "surfaceContainer" -> surfaceContainer
        "surfaceContainerHigh" -> surfaceContainerHigh
        "surfaceContainerHighest" -> surfaceContainerHighest
        "surfaceContainerLow" -> surfaceContainerLow
        "surfaceContainerLowest" -> surfaceContainerLowest
        else -> error("未登记的色槽 $name")
    }
}

private fun Color.toArgbInt(): Int = toArgb()

private fun Double.fmt(): String {
    val scaled = (this * 100).toInt()
    return "${scaled / 100}.${(scaled % 100).toString().padStart(2, '0')}"
}
