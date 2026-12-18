package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalettes
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetVariant
import team.bjtuss.bjtuselfservice.shared.feature.theme.SemanticRole
import team.bjtuss.bjtuselfservice.shared.feature.theme.argbFromHct
import team.bjtuss.bjtuselfservice.shared.feature.theme.argbFromLstar
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.contrastRatio
import team.bjtuss.bjtuselfservice.shared.feature.theme.heroCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.heroCardColors
import team.bjtuss.bjtuselfservice.shared.feature.theme.relativeLuminance

/**
 * 「外观」页预览卡的前景/背景配对回归。
 *
 * 用户报告的 Bug：壁纸取色（Android 12+ 动态色板）下预览卡出现「暗底黑字」，真实页面正常。
 * 根因是预览卡把 heroCard（primaryContainer）当底色，却把文字写成 onSurfaceVariant / primary /
 * onSurface —— 这些 token 并不与 primaryContainer 配对，动态色板的 primaryContainer 一旦偏深
 * 就会撞成暗底黑字。
 *
 * 这里对所有会出现在「外观」页的配色断言：预览锚点卡必须与成绩页 Hero 卡使用同一对
 * primaryContainer / onPrimaryContainer，且任意明暗极性下对比度都达标。
 */
class PreviewCardContrastTest {
    @Test
    fun previewAnchorCardReusesTheGradeHeroPairInEveryScheme() {
        allSchemes().forEach { (tag, scheme) ->
            val palette = previewAnchorPalette(scheme)
            val anchor = scheme.heroCardColors
            assertEquals(anchor.container, palette.background, tag + "：预览锚点底色必须是 heroCard（primaryContainer）")
            assertEquals(anchor.content, palette.foreground, tag + "：预览锚点前景必须是配对的 onPrimaryContainer")
            assertEquals(scheme.heroCard, palette.background, tag + "：必须与成绩页 Hero 卡底色一致")
            assertEquals(scheme.onPrimaryContainer, palette.foreground, tag + "：必须与成绩页 Hero 卡前景一致")
            // 深容器上未配对 token 必须与成对前景不同：相同就说明 token 选错了。
            if (scheme.primaryContainer.relativeLuminance() < 0.18) {
                assertTrue(palette.foreground != scheme.onSurfaceVariant, tag + "：前景不能退回 onSurfaceVariant")
                assertTrue(palette.foreground != scheme.primary, tag + "：前景不能退回 primary")
            }
        }
    }

    @Test
    fun previewAnchorTextStaysReadableOnEveryScheme() {
        allSchemes().forEach { (tag, scheme) ->
            val palette = previewAnchorPalette(scheme)
            val title = contrastRatio(palette.foreground, palette.background)
            assertTrue(title >= 4.5, tag + "：锚点主文字对比度 " + title + " < 4.5（暗底黑字回归）")
            // 次级说明文字与成绩页 Hero 卡一致走 onPrimaryContainer × 0.78（accessibleAlpha），
            // 按实际合成底色验收；开启「减少透明度」时回到整色前景（上面的 4.5:1 已覆盖）。
            val muted = palette.foreground.copy(alpha = PREVIEW_ANCHOR_MUTED_ALPHA).compositeOver(palette.background)
            val mutedContrast = contrastRatio(muted, palette.background)
            assertTrue(mutedContrast >= 4.0, tag + "：锚点次级文字对比度 " + mutedContrast + " < 4.0（暗底黑字回归）")
            // 角标：与成绩页 Hero 卡上的筛选 pill 同一对 contentCard / onSurface。
            assertEquals(scheme.contentCard, palette.badgeBackground, tag + "：角标底色必须与真实页面一致")
            assertEquals(scheme.onSurface, palette.badgeForeground, tag + "：角标前景必须与真实页面一致")
            val badge = contrastRatio(palette.badgeForeground, palette.badgeBackground)
            assertTrue(badge >= 4.5, tag + "：角标对比度 " + badge + " < 4.5")
            val badgeOnCard = contrastRatio(palette.badgeBackground, palette.background)
            assertTrue(badgeOnCard >= 1.2, tag + "：角标与锚点卡底区分度 " + badgeOnCard + " 过低")
        }
    }

    @Test
    fun previewAnchorNeverPutsDarkInkOnADarkContainer() {
        allSchemes().forEach { (tag, scheme) ->
            val palette = previewAnchorPalette(scheme)
            val background = palette.background.relativeLuminance()
            val foreground = palette.foreground.relativeLuminance()
            if (background < 0.18) {
                assertTrue(
                    foreground > 0.4,
                    tag + "：深色锚点卡（L=" + background + "）上的文字必须是浅色，实际 L=" + foreground,
                )
            } else {
                assertTrue(
                    foreground < 0.5,
                    tag + "：浅色锚点卡（L=" + background + "）上的文字必须是深色，实际 L=" + foreground,
                )
            }
        }
    }

    @Test
    fun previewEventRowsPairContentCardWithOnSurfaceAndSemanticTones() {
        allSchemes().forEach { (tag, scheme) ->
            listOf<SemanticRole?>(null, SemanticRole.DEADLINE, SemanticRole.SUBMITTED).forEach { role ->
                val palette = previewEventPalette(scheme, role)
                val label = tag + "/" + (role?.name ?: "plain")
                assertEquals(scheme.contentCard, palette.background, label + "：条目底必须是 contentCard")
                assertEquals(scheme.onSurface, palette.title, label + "：条目标题必须是 onSurface")
                val title = contrastRatio(palette.title, palette.background)
                assertTrue(title >= 4.5, label + "：条目标题对比度 " + title + " < 4.5")
                val detail = contrastRatio(palette.detail, palette.background)
                assertTrue(detail >= 4.5, label + "：条目数值对比度 " + detail + " < 4.5")
                val mark = palette.mark
                if (role == null) {
                    assertNull(mark, label + "：无角色时不应有标记色")
                } else {
                    assertTrue(mark != null, label + "：语义角色必须给出标记色")
                    val markContrast = contrastRatio(mark, palette.background)
                    assertTrue(markContrast >= 3.0, label + "：标记对比度 " + markContrast + " < 3.0")
                }
            }
        }
    }

    @Test
    fun pureBlackWallpaperKeepsThePreviewReadable() {
        // 「壁纸取色」磁贴与预览曾忽略纯黑开关，导致预览与真实页面不同源。
        val pureBlackWallpaper = wallpaperDarkScheme().copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceDim = Color.Black,
        )
        val preview = previewAnchorPalette(pureBlackWallpaper)
        val content = contrastRatio(preview.foreground, preview.background)
        assertTrue(content >= 4.5, "纯黑壁纸取色下锚点对比度 " + content + " < 4.5")
    }

    private fun allSchemes(): List<Pair<String, ColorScheme>> {
        val schemes = mutableListOf<Pair<String, ColorScheme>>()
        // Android 壁纸动态取色的典型形态：浅色容器深、浅色容器浅、深色、深色纯黑。
        schemes += "wallpaper-light-dark-container" to wallpaperLightScheme()
        schemes += "wallpaper-light-light-container" to wallpaperLightScheme(darkContainer = false)
        schemes += "wallpaper-dark" to wallpaperDarkScheme()
        schemes += "wallpaper-dark-pure-black" to wallpaperDarkScheme().copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceDim = Color.Black,
        )
        MonetPalettes.all.forEach { palette ->
            MonetVariant.entries.forEach { variant ->
                schemes += (palette.id + "/" + variant.name + "/light") to palette.scheme(false, false, variant)
                schemes += (palette.id + "/" + variant.name + "/dark") to palette.scheme(true, false, variant)
                schemes += (palette.id + "/" + variant.name + "/black") to palette.scheme(true, true, variant)
            }
        }
        return schemes
    }
}

/**
 * 模拟 Android 12+ dynamicLightColorScheme：容器阶梯与官方同构（98 / 96 / 94 / 92 / 87）。
 *
 * darkContainer = true 复现用户截图里的壁纸色板：primaryContainer 是深金色（tone 30），
 * onPrimaryContainer 是浅色（tone 90），onSurface 仍是深色（tone 10）。这正是「底色深、
 * 旧代码却用 onSurface 写字」而撞成暗底黑字的组合。
 */
internal fun wallpaperLightScheme(darkContainer: Boolean = true): ColorScheme = lightColorScheme(
    primary = accent(42),
    onPrimary = Color.White,
    primaryContainer = if (darkContainer) accent(42) else accent(90),
    onPrimaryContainer = if (darkContainer) Color(0xFFFFF8E4) else Color(0xFF221A00),
    secondary = accent(45),
    onSecondary = Color.White,
    secondaryContainer = accent(90),
    onSecondaryContainer = Color(0xFF221A00),
    tertiary = Color(argbFromHct(150.0, 40.0, 40.0)),
    onTertiary = Color.White,
    tertiaryContainer = Color(argbFromHct(150.0, 40.0, 90.0)),
    onTertiaryContainer = Color(argbFromHct(150.0, 40.0, 10.0)),
    background = neutral(98),
    onBackground = neutral(10),
    surface = neutral(98),
    onSurface = neutral(10),
    surfaceVariant = neutral(94),
    onSurfaceVariant = neutral(30),
    outline = neutral(50),
    outlineVariant = neutral(80),
    surfaceContainerLowest = neutral(100),
    surfaceContainerLow = neutral(96),
    surfaceContainer = neutral(94),
    surfaceContainerHigh = neutral(92),
    surfaceContainerHighest = neutral(87),
)

/** 模拟 dynamicDarkColorScheme：底色 tone 6，容器阶梯 4 / 10 / 12 / 17 / 22。 */
internal fun wallpaperDarkScheme(): ColorScheme = darkColorScheme(
    primary = accent(80),
    onPrimary = accent(20),
    primaryContainer = accent(30),
    onPrimaryContainer = accent(90),
    secondary = accent(80),
    onSecondary = accent(20),
    secondaryContainer = accent(30),
    onSecondaryContainer = accent(90),
    tertiary = Color(argbFromHct(150.0, 40.0, 80.0)),
    onTertiary = Color(argbFromHct(150.0, 40.0, 20.0)),
    tertiaryContainer = Color(argbFromHct(150.0, 40.0, 30.0)),
    onTertiaryContainer = Color(argbFromHct(150.0, 40.0, 90.0)),
    background = neutral(6),
    onBackground = neutral(90),
    surface = neutral(6),
    onSurface = neutral(90),
    surfaceVariant = neutral(30),
    onSurfaceVariant = neutral(80),
    outline = neutral(60),
    outlineVariant = neutral(30),
    surfaceContainerLowest = neutral(4),
    surfaceContainerLow = neutral(10),
    surfaceContainer = neutral(12),
    surfaceContainerHigh = neutral(17),
    surfaceContainerHighest = neutral(22),
)

/** 壁纸主色的金色色相（与用户截图中的动态金色容器一致）。 */
private fun accent(value: Int): Color = Color(argbFromHct(80.0, 48.0, value.toDouble()))

private fun neutral(value: Int): Color = Color(argbFromLstar(value.toDouble()))

