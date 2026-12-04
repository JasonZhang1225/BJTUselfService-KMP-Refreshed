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
        assertTrue(ids.size in 12..16, "色卡数量应在 12–16 组之间，实际 ${ids.size}")
        assertEquals(ids.size, ids.toSet().size, "色卡 id 必须唯一")
        assertEquals(MonetPalettes.BRAND_ID, ids.first(), "默认交大蓝应排在第一位")
        MonetPalettes.all.forEach { assertTrue(it.name.isNotBlank(), "色卡必须有中文名") }
    }

    @Test fun legacyIdsSurviveTheExpansion() {
        // 老用户保存过的 id 必须仍然有效，否则升级后配色会悄悄回落到默认。
        listOf("bjtublue", "waterlily", "sunrise", "haystack", "japanesebridge", "gare", "parliament", "magpie")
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

    @Test fun roleTonesFollowTheMaterialTable() {
        MonetPalettes.all.forEach { palette ->
            val t = palette.tones
            listOf(false to palette.light, true to palette.dark).forEach { (dark, scheme) ->
                val label = "${palette.id}/${if (dark) "深色" else "浅色"}"
                assertEquals(t.primary.color(if (dark) 80 else 40), scheme.primary, "$label primary")
                assertEquals(t.primary.color(if (dark) 20 else 100), scheme.onPrimary, "$label onPrimary")
                assertEquals(t.primaryContainer.color(if (dark) 30 else 90), scheme.primaryContainer, "$label primaryContainer")
                assertEquals(t.primaryContainer.color(if (dark) 90 else 10), scheme.onPrimaryContainer, "$label onPrimaryContainer")
                assertEquals(t.secondary.color(if (dark) 80 else 40), scheme.secondary, "$label secondary")
                assertEquals(t.tertiary.color(if (dark) 80 else 40), scheme.tertiary, "$label tertiary")
                assertEquals(t.neutral.color(if (dark) 6 else 98), scheme.surface, "$label surface")
                assertEquals(t.neutral.color(if (dark) 6 else 98), scheme.background, "$label background")
                assertEquals(t.neutral.color(if (dark) 90 else 10), scheme.onSurface, "$label onSurface")
                assertEquals(t.neutralVariant.color(if (dark) 30 else 90), scheme.surfaceVariant, "$label surfaceVariant")
                assertEquals(t.neutralVariant.color(if (dark) 60 else 50), scheme.outline, "$label outline")
                assertEquals(t.neutral.color(if (dark) 4 else 100), scheme.surfaceContainerLowest, "$label surfaceContainerLowest")
                assertEquals(t.neutral.color(if (dark) 12 else 94), scheme.surfaceContainer, "$label surfaceContainer")
                assertEquals(t.neutral.color(if (dark) 22 else 90), scheme.surfaceContainerHighest, "$label surfaceContainerHighest")
            }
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
            assertEquals(Color.Black, black.surfaceContainerLowest, "${palette.id}：纯黑最低容器应为纯黑")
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

    @Test fun surfacesStayNeutralEnoughToAvoidTintedSlabs() {
        // 中性表面彩度过高会让红 / 粉 / 绿主题整页染色（上一版实机反馈的大片粉红底块）。
        MonetPalettes.all.forEach { palette ->
            modes(palette).forEach { (mode, scheme) ->
                listOf(scheme.background, scheme.surface, scheme.surfaceContainer).forEach { color ->
                    val chroma = hctFromArgb(color.toArgbInt()).chroma
                    assertTrue(chroma <= 6.0, "${palette.id}/$mode：表面彩度 $chroma 过高（${color.toArgbInt().toHex()}）")
                }
            }
        }
    }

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

private fun Int.toHex(): String = (this and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')
