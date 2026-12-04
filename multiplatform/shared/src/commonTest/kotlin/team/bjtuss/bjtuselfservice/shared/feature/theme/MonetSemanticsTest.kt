package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 语义色门禁：每组色卡 ×（浅色 / 深色 / 纯黑）下，标记、胶囊底、胶囊文字都必须满足对比度，
 * 且胶囊底不能和表面融成一片。这些正是上一版「提醒色与背景融合」的根因。
 */
class MonetSemanticsTest {
    @Test fun semanticTonesMeetContrastOnEverySurface() {
        MonetPalettes.all.forEach { palette ->
            modes(palette).forEach { (mode, scheme) ->
                val semantics = semanticColorsFor(scheme)
                val surfaces = listOf(
                    "surface" to scheme.surface,
                    "background" to scheme.background,
                    "surfaceContainerLow" to scheme.surfaceContainerLow,
                    "surfaceContainer" to scheme.surfaceContainer,
                    "surfaceContainerHigh" to scheme.surfaceContainerHigh,
                    "surfaceContainerHighest" to scheme.surfaceContainerHighest,
                )
                semantics.all().forEach { (name, tone) ->
                    surfaces.forEach { (surfaceName, surface) ->
                        val markRatio = contrastRatio(tone.mark, surface)
                        assertTrue(
                            markRatio >= 3.0,
                            "${palette.id}/$mode：$name 标记在 $surfaceName 上对比度 ${markRatio.fmt()} < 3.0",
                        )
                    }
                    val onContainerRatio = contrastRatio(tone.onContainer, tone.container)
                    assertTrue(
                        onContainerRatio >= 4.5,
                        "${palette.id}/$mode：$name 胶囊文字对比度 ${onContainerRatio.fmt()} < 4.5",
                    )
                    val containerRatio = contrastRatio(tone.container, scheme.surface)
                    assertTrue(
                        containerRatio >= 1.12,
                        "${palette.id}/$mode：$name 胶囊底与表面只差 ${containerRatio.fmt()}，会融成一片",
                    )
                }
            }
        }
    }

    @Test fun semanticContainersStayMuted() {
        // 状态胶囊的彩度封顶 16：绿色在 tone 90 彩度约 60 时会变成一整块刺眼的色板。
        MonetPalettes.all.forEach { palette ->
            modes(palette).forEach { (mode, scheme) ->
                semanticColorsFor(scheme).all().forEach { (name, tone) ->
                    val chroma = hctFromArgb(tone.container.toArgb()).chroma
                    assertTrue(chroma <= 20.0, "${palette.id}/$mode：$name 容器彩度 $chroma 过高")
                }
            }
        }
    }

    @Test fun semanticTonesDoNotCollideWithThemeAccents() {
        // 语义色相与主题主色太近时会自动挪开，避免「绿色主题里的已提交绿」和主色糊在一起。
        MonetPalettes.all.forEach { palette ->
            val primaryHue = hctFromArgb(palette.light.primary.toArgb()).hue
            val semantics = semanticColorsFor(palette.light)
            semantics.all().forEach { (name, tone) ->
                val hue = hctFromArgb(tone.mark.toArgb()).hue
                val delta = kotlin.math.abs(((hue - primaryHue + 180.0) % 360.0 + 360.0) % 360.0 - 180.0)
                assertTrue(delta >= 18.0, "${palette.id}：$name 色相 $hue 与主色 $primaryHue 只差 $delta")
            }
        }
    }

    private fun modes(palette: MonetPalette): List<Pair<String, ColorScheme>> = listOf(
        "浅色" to palette.light,
        "深色" to palette.dark,
        "纯黑" to palette.black,
    )

    private fun MonetSemanticColors.all(): List<Pair<String, SemanticTone>> = listOf(
        "截止" to deadline,
        "已提交" to submitted,
        "即将开始" to starting,
        "课程" to course,
        "实验" to lab,
        "考试" to exam,
        "CITEL" to citel,
    )
}

private fun Double.fmt(): String {
    val scaled = (this * 100).toInt()
    return "${scaled / 100}.${(scaled % 100).toString().padStart(2, '0')}"
}
