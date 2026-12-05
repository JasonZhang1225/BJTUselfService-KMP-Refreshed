package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

enum class MonetVariant(val label: String) {
    STANDARD("默认配方"), CONTRASTING("撞色"), RICH("浓郁");

    internal companion object {
        fun fromSetting(value: String?): MonetVariant = entries.firstOrNull { it.name == value } ?: STANDARD
    }
}

internal enum class MonetShapeFamily { COOKIE, CLOVER, SUNNY, BURST, FLOWER }

/** Each palette has its own three accents and a separate neutral canvas. */
internal data class MonetRecipe(
    val primaryChroma: Double,
    val secondaryHue: Double,
    val secondaryChroma: Double,
    val tertiaryHue: Double,
    val tertiaryChroma: Double,
    val canvasHue: Double,
    val canvasChroma: Double,
    val lightCanvasTone: Int,
    val darkCanvasTone: Int,
) {
    fun withVariant(variant: MonetVariant, primaryHue: Double) = when (variant) {
        MonetVariant.STANDARD -> this
        MonetVariant.CONTRASTING -> copy(
            secondaryHue = sanitizeDegrees(primaryHue + 180),
            secondaryChroma = 35.0,
            tertiaryHue = sanitizeDegrees(primaryHue + 105),
            tertiaryChroma = 46.0,
        )
        MonetVariant.RICH -> copy(
            primaryChroma = primaryChroma + 15,
            secondaryChroma = secondaryChroma + 10,
            tertiaryChroma = tertiaryChroma + 12,
            canvasChroma = canvasChroma + 5,
            lightCanvasTone = lightCanvasTone - 2,
        )
    }
}

private const val CONTAINER_CHROMA_CAP = 48.0
internal const val STATUS_CONTAINER_CHROMA_CAP = 16.0

/**
 * 表面阶梯明度（与 Material 3 官方 / Android 壁纸动态取色同构）。
 *
 * 浅色严格单调递减：Lowest(100) > Low(97) > Container(92–94) > High(90) > Highest(87)。
 * 深色严格单调递增：Lowest(4) < background(6–8) < Low(10) < Container(15) < High(20) < Highest(26)。
 * 纯黑 OLED：background/surface 为 #000000，容器阶梯整体下移但保留层级（2 / 6 / 11 / 16 / 22）。
 */
private const val LIGHT_CONTAINER_TONE_MIN = 92
private const val LIGHT_CONTAINER_TONE_MAX = 94
private const val DARK_CANVAS_TONE_MIN = 6
private const val DARK_CANVAS_TONE_MAX = 8
private const val CANVAS_CHROMA_MIN = 5.5
private const val CANVAS_CHROMA_MAX = 8.5
private const val RICH_CANVAS_CHROMA_BOOST = 4.0

private val SCHEME_TONES = setOf(
    0, 2, 4, 6, 8, 10, 11, 12, 14, 15, 16, 18, 20, 21, 22, 24, 26, 27, 30, 40, 50, 60, 80, 87, 89, 90,
    93, 95, 96, 97, 98, 100,
)

internal class MonetPalette(
    val id: String,
    val name: String,
    val seed: Long,
    val family: MonetShapeFamily,
    private val recipe: MonetRecipe,
) {
    private val primaryHue by lazy { hctFromArgb(seed.toInt()).hue }
    private val standard by lazy { Schemes(recipe, MonetVariant.STANDARD) }
    private val contrasting by lazy { Schemes(recipe.withVariant(MonetVariant.CONTRASTING, primaryHue), MonetVariant.CONTRASTING) }
    private val rich by lazy { Schemes(recipe.withVariant(MonetVariant.RICH, primaryHue), MonetVariant.RICH) }

    val light: ColorScheme get() = standard.light
    val dark: ColorScheme get() = standard.dark
    val black: ColorScheme get() = standard.black

    fun scheme(
        darkTheme: Boolean,
        pureBlack: Boolean = false,
        variant: MonetVariant = MonetVariant.STANDARD,
    ): ColorScheme {
        val schemes = when (variant) {
            MonetVariant.STANDARD -> standard
            MonetVariant.CONTRASTING -> contrasting
            MonetVariant.RICH -> rich
        }
        return when {
            !darkTheme -> schemes.light
            pureBlack -> schemes.black
            else -> schemes.dark
        }
    }

    private inner class Schemes(private val recipe: MonetRecipe, private val variant: MonetVariant) {
        private fun table(hue: Double, chroma: Double): ToneTable =
            ToneTable(TonalPalette(hue, chroma).snapshot(SCHEME_TONES))

        /**
         * 画布容器彩度：标准档克制自然（5.5–8.5），浓郁档再抬一档。
         * 与 [MonetRecipe.canvasChroma] 解耦，保证 15 组色卡的大气底色都落在同一个可读区间。
         */
        private val containerChroma = when (variant) {
            MonetVariant.RICH -> recipe.canvasChroma.coerceIn(CANVAS_CHROMA_MIN, CANVAS_CHROMA_MAX) + RICH_CANVAS_CHROMA_BOOST
            else -> recipe.canvasChroma.coerceIn(CANVAS_CHROMA_MIN, CANVAS_CHROMA_MAX)
        }
        private val lightContainerTone = recipe.lightCanvasTone.coerceIn(LIGHT_CONTAINER_TONE_MIN, LIGHT_CONTAINER_TONE_MAX)
        private val darkCanvasTone = recipe.darkCanvasTone.coerceIn(DARK_CANVAS_TONE_MIN, DARK_CANVAS_TONE_MAX)

        val primary by lazy { table(primaryHue, recipe.primaryChroma) }
        val primaryContainer by lazy { table(primaryHue, minOf(recipe.primaryChroma, CONTAINER_CHROMA_CAP)) }
        val secondary by lazy { table(recipe.secondaryHue, recipe.secondaryChroma) }
        val secondaryContainer by lazy { table(recipe.secondaryHue, minOf(recipe.secondaryChroma, CONTAINER_CHROMA_CAP)) }
        val tertiary by lazy { table(recipe.tertiaryHue, recipe.tertiaryChroma) }
        val tertiaryContainer by lazy { table(recipe.tertiaryHue, minOf(recipe.tertiaryChroma, CONTAINER_CHROMA_CAP)) }
        val neutral by lazy { table(recipe.canvasHue, containerChroma * 0.55) }
        val neutralVariant by lazy { table(recipe.canvasHue, containerChroma + 3) }
        val error get() = errorTones

        val light by lazy { buildScheme(this, dark = false, pureBlack = false) }
        val dark by lazy { buildScheme(this, dark = true, pureBlack = false) }
        val black by lazy { buildScheme(this, dark = true, pureBlack = true) }

        fun canvas(dark: Boolean) = Color(argbFromHct(
            recipe.canvasHue,
            containerChroma,
            (if (dark) darkCanvasTone else lightContainerTone).toDouble(),
        ))
    }

    private fun buildScheme(t: Schemes, dark: Boolean, pureBlack: Boolean): ColorScheme {
        val canvas = t.canvas(dark)
        val primary = t.primary.color(if (dark) 80 else 40)
        val scheme = if (dark) {
            darkColorScheme(
                primary = primary,
                onPrimary = t.primary.color(20),
                primaryContainer = t.primaryContainer.color(30),
                onPrimaryContainer = t.primaryContainer.color(90),
                inversePrimary = t.primary.color(40),
                secondary = t.secondary.color(80),
                onSecondary = t.secondary.color(20),
                secondaryContainer = t.secondaryContainer.color(30),
                onSecondaryContainer = t.secondaryContainer.color(90),
                tertiary = t.tertiary.color(80),
                onTertiary = t.tertiary.color(20),
                tertiaryContainer = t.tertiaryContainer.color(30),
                onTertiaryContainer = t.tertiaryContainer.color(90),
                background = canvas,
                onBackground = t.neutral.color(90),
                surface = canvas,
                onSurface = t.neutral.color(90),
                surfaceVariant = t.neutralVariant.color(30),
                onSurfaceVariant = t.neutralVariant.color(80),
                outline = t.neutralVariant.color(60),
                outlineVariant = t.neutralVariant.color(30),
                inverseSurface = t.neutral.color(90),
                inverseOnSurface = t.neutral.color(20),
                surfaceTint = primary,
                surfaceBright = t.neutral.color(30),
                surfaceDim = canvas,
                // 深色阶梯与官方 M3 同构：Lowest(4) < background(6–8) < Low(10) < Container(15) < High(20) < Highest(26)。
                surfaceContainerLowest = t.neutral.color(4),
                surfaceContainerLow = t.neutral.color(10),
                surfaceContainer = t.neutral.color(15),
                surfaceContainerHigh = t.neutral.color(20),
                surfaceContainerHighest = t.neutral.color(26),
                error = t.error.color(80),
                onError = t.error.color(20),
                errorContainer = t.error.color(30),
                onErrorContainer = t.error.color(90),
                scrim = t.neutral.color(0),
            )
        } else {
            lightColorScheme(
                primary = primary,
                onPrimary = t.primary.color(100),
                primaryContainer = t.primaryContainer.color(90),
                onPrimaryContainer = t.primaryContainer.color(10),
                inversePrimary = t.primary.color(80),
                secondary = t.secondary.color(40),
                onSecondary = t.secondary.color(100),
                secondaryContainer = t.secondaryContainer.color(90),
                onSecondaryContainer = t.secondaryContainer.color(10),
                tertiary = t.tertiary.color(40),
                onTertiary = t.tertiary.color(100),
                tertiaryContainer = t.tertiaryContainer.color(90),
                onTertiaryContainer = t.tertiaryContainer.color(10),
                background = canvas,
                onBackground = t.neutral.color(10),
                surface = canvas,
                onSurface = t.neutral.color(10),
                surfaceVariant = t.neutralVariant.color(90),
                onSurfaceVariant = t.neutralVariant.color(30),
                outline = t.neutralVariant.color(50),
                outlineVariant = t.neutralVariant.color(80),
                inverseSurface = t.neutral.color(20),
                inverseOnSurface = t.neutral.color(95),
                surfaceTint = primary,
                surfaceBright = t.neutral.color(98),
                surfaceDim = t.neutral.color(87),
                // 浅色阶梯与官方 M3 同构：Lowest(100) > Low(97) > Container(92–94) > High(90) > Highest(87)。
                // Container 就是每张色卡的大气画布底色，`ExpressiveSurfaces.pageCanvas` 浅色取的就是它。
                surfaceContainerLowest = t.neutral.color(100),
                surfaceContainerLow = t.neutral.color(97),
                surfaceContainer = canvas,
                surfaceContainerHigh = t.neutral.color(90),
                surfaceContainerHighest = t.neutral.color(87),
                error = t.error.color(40),
                onError = t.error.color(100),
                errorContainer = t.error.color(90),
                onErrorContainer = t.error.color(30),
                scrim = t.neutral.color(0),
            )
        }
        val fixedRoles = scheme.copy(
            primaryFixed = t.primaryContainer.color(90),
            primaryFixedDim = t.primaryContainer.color(80),
            onPrimaryFixed = t.primaryContainer.color(10),
            onPrimaryFixedVariant = t.primaryContainer.color(30),
            secondaryFixed = t.secondaryContainer.color(90),
            secondaryFixedDim = t.secondaryContainer.color(80),
            onSecondaryFixed = t.secondaryContainer.color(10),
            onSecondaryFixedVariant = t.secondaryContainer.color(30),
            tertiaryFixed = t.tertiaryContainer.color(90),
            tertiaryFixedDim = t.tertiaryContainer.color(80),
            onTertiaryFixed = t.tertiaryContainer.color(10),
            onTertiaryFixedVariant = t.tertiaryContainer.color(30),
        )
        if (!pureBlack) return fixedRoles
        // 纯黑（OLED）：只把页面底色压成纯黑，容器阶梯整体下移并保留层级差，
        // 而不是把所有表面都压成一片黑。卡片（contentCard = surfaceContainer）仍比纯黑底亮 11 个明度阶。
        return fixedRoles.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceDim = Color.Black,
            surfaceContainerLowest = t.neutral.color(2),
            surfaceContainerLow = t.neutral.color(6),
            surfaceContainer = t.neutral.color(11),
            surfaceContainerHigh = t.neutral.color(16),
            surfaceContainerHighest = t.neutral.color(22),
            surfaceBright = t.neutral.color(26),
        )
    }
}

internal const val ERROR_HUE = 25.0
internal const val ERROR_CHROMA = 84.0
private val errorTones by lazy { ToneTable(TonalPalette(ERROR_HUE, ERROR_CHROMA).snapshot(SCHEME_TONES)) }

/** Stable IDs are stored in preferences. The first palette also supplies the platform brand theme. */
internal object MonetPalettes {
    const val BRAND_ID = "bjtublue"

    // Recipe columns: primary chroma; secondary hue/chroma; tertiary hue/chroma; canvas hue/chroma; light/dark canvas tone.
    val all = listOf(
        MonetPalette(BRAND_ID, "交大蓝", 0xFF0068B7, MonetShapeFamily.COOKIE,
            MonetRecipe(54.0, 244.0, 19.0, 57.0, 31.0, 241.0, 9.0, 94, 7)),
        MonetPalette("gare", "圣拉扎尔", 0xFF5D6084, MonetShapeFamily.BURST,
            MonetRecipe(27.0, 245.0, 14.0, 40.0, 30.0, 67.0, 7.5, 92, 8)),
        MonetPalette("magpie", "喜鹊", 0xFF628BAB, MonetShapeFamily.FLOWER,
            MonetRecipe(38.0, 301.0, 19.0, 73.0, 27.0, 96.0, 11.0, 96, 9)),
        MonetPalette("cliff", "埃特勒塔", 0xFF007C98, MonetShapeFamily.BURST,
            MonetRecipe(55.0, 239.0, 32.0, 78.0, 45.0, 222.0, 11.0, 92, 6)),
        MonetPalette("lagoon", "威尼斯礁湖", 0xFF007665, MonetShapeFamily.CLOVER,
            MonetRecipe(55.0, 286.0, 36.0, 37.0, 44.0, 290.0, 12.0, 91, 8)),
        MonetPalette("waterlily", "睡莲", 0xFF65814D, MonetShapeFamily.FLOWER,
            MonetRecipe(39.0, 308.0, 34.0, 350.0, 40.0, 348.0, 11.0, 94, 8)),
        MonetPalette("japanesebridge", "日本桥", 0xFF176649, MonetShapeFamily.CLOVER,
            MonetRecipe(43.0, 186.0, 25.0, 67.0, 36.0, 160.0, 12.0, 92, 6)),
        MonetPalette("giverny", "吉维尼草甸", 0xFF718120, MonetShapeFamily.CLOVER,
            MonetRecipe(55.0, 80.0, 33.0, 267.0, 33.0, 122.0, 12.0, 94, 8)),
        MonetPalette("haystack", "干草堆", 0xFF986417, MonetShapeFamily.SUNNY,
            MonetRecipe(49.0, 41.0, 33.0, 230.0, 25.0, 68.0, 11.0, 93, 7)),
        MonetPalette("sunflower", "向阳金", 0xFFB78C00, MonetShapeFamily.SUNNY,
            MonetRecipe(66.0, 68.0, 42.0, 272.0, 40.0, 101.0, 12.0, 95, 9)),
        MonetPalette("sunrise", "日出·印象", 0xFFD9562C, MonetShapeFamily.SUNNY,
            MonetRecipe(65.0, 244.0, 20.0, 253.0, 47.0, 45.0, 12.0, 91, 6)),
        MonetPalette("sangiorgio", "圣乔治马焦雷", 0xFFB9415D, MonetShapeFamily.BURST,
            MonetRecipe(61.0, 74.0, 40.0, 281.0, 38.0, 22.0, 12.0, 92, 7)),
        MonetPalette("camellia", "山茶粉紫", 0xFFAD328B, MonetShapeFamily.FLOWER,
            MonetRecipe(65.0, 314.0, 27.0, 195.0, 31.0, 326.0, 12.0, 94, 8)),
        MonetPalette("parliament", "议会大厦", 0xFF754392, MonetShapeFamily.COOKIE,
            MonetRecipe(54.0, 251.0, 21.0, 79.0, 42.0, 309.0, 11.0, 91, 6)),
        MonetPalette("iris", "鸢尾花", 0xFF4E58BB, MonetShapeFamily.FLOWER,
            MonetRecipe(61.0, 292.0, 36.0, 113.0, 41.0, 278.0, 11.0, 94, 7)),
    )

    val brand: MonetPalette get() = all.first()

    fun byId(id: String?): MonetPalette? = all.firstOrNull { it.id == id }
}

internal fun monetSchemeFor(paletteId: String?, darkTheme: Boolean, pureBlack: Boolean = false): ColorScheme? =
    MonetPalettes.byId(paletteId)?.scheme(darkTheme, pureBlack)
