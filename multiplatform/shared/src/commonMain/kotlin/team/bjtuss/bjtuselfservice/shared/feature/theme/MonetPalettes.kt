package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * 一组莫奈色系。色值不再手写：每组只给一个**种子色 + 风格**，完整配色由 [MonetColorScience] 的
 * HCT 引擎按 Material 3 的角色明度表生成，浅色 / 深色 / 纯黑三套都从同一份色调表派生。
 *
 * 风格决定表现力：主色与容器的彩度、次色与三色的色相偏移，以及**表面彩度**。
 * 表面彩度一律压到 3–4 以下（参考 FlClash 的 `_surfaceChroma`）：红 / 粉 / 绿主题下
 * 中性色一旦带彩度，整页就会变成大片粉红或深绿底块，正是上一版实机反馈的问题。
 */
enum class MonetStyle(
    val primaryChroma: Double,
    val secondaryChroma: Double,
    val secondaryHueShift: Double,
    val tertiaryChroma: Double,
    val tertiaryHueShift: Double,
    val neutralChroma: Double,
    val neutralVariantChroma: Double,
) {
    /** 柔和：低彩度主色，适合雾、霜、雪这类题材。 */
    SOFT(28.0, 12.0, 0.0, 18.0, 60.0, 3.0, 6.0),

    /** 标准 Material You 色调。 */
    TONAL(36.0, 16.0, 0.0, 24.0, 60.0, 4.0, 8.0),

    /** 浓郁：默认风格，比标准更饱和，三色更贴近主色。 */
    RICH(48.0, 22.0, 0.0, 32.0, 45.0, 4.0, 8.0),

    /** 鲜明：主色接近色域上限，只用于需要强烈性格的题材。 */
    VIVID(64.0, 28.0, 0.0, 40.0, 30.0, 4.0, 8.0),

    /** 近中性：几乎不带彩度的灰调。 */
    NEUTRAL(16.0, 8.0, 0.0, 12.0, 60.0, 2.0, 3.0),
}

/** 容器彩度上限：高饱和绿 / 红在 tone 90 会变成刺眼的大色块（FlClash `_primaryContainerChroma`）。 */
private const val CONTAINER_CHROMA_CAP = 48.0

/** 语义状态容器彩度上限（FlClash `_statusContainerChroma`）。 */
internal const val STATUS_CONTAINER_CHROMA_CAP = 16.0

/** 一条色调表：固定色相与彩度，按明度取色。生成后只读，浅色 / 深色 / 纯黑共用。 */
internal class MonetTones(
    val primary: ToneTable,
    val primaryContainer: ToneTable,
    val secondary: ToneTable,
    val secondaryContainer: ToneTable,
    val tertiary: ToneTable,
    val tertiaryContainer: ToneTable,
    val neutral: ToneTable,
    val neutralVariant: ToneTable,
    val error: ToneTable,
)

/** 角色明度表用到的全部明度；一次性算好，之后只读。 */
private val SCHEME_TONES = listOf(
    0, 4, 6, 8, 10, 11, 12, 16, 17, 18, 20, 22, 24, 30, 40, 50, 60, 80, 87, 90, 92, 94, 95, 96, 98, 100,
)

/** 纯黑模式下容器层整体下移的明度（等于深色 surface 的明度），保留卡片层级而不是全部压平。 */
private const val PURE_BLACK_SHIFT = 6

data class MonetPalette(
    val id: String,
    val name: String,
    /** 种子色（0xAARRGGBB）；只决定色相，彩度与明度由 [style] 和角色表决定。 */
    val seed: Long,
    val style: MonetStyle,
) {
    internal val tones: MonetTones by lazy {
        val hct = hctFromArgb(seed.toInt())
        val hue = hct.hue
        val secondaryHue = sanitizeDegrees(hue + style.secondaryHueShift)
        val tertiaryHue = sanitizeDegrees(hue + style.tertiaryHueShift)
        MonetTones(
            primary = TonalPalette(hue, style.primaryChroma).let { ToneTable(it.snapshot(SCHEME_TONES)) },
            primaryContainer = TonalPalette(hue, minOf(style.primaryChroma, CONTAINER_CHROMA_CAP))
                .let { ToneTable(it.snapshot(SCHEME_TONES)) },
            secondary = TonalPalette(secondaryHue, style.secondaryChroma).let { ToneTable(it.snapshot(SCHEME_TONES)) },
            secondaryContainer = TonalPalette(secondaryHue, minOf(style.secondaryChroma, CONTAINER_CHROMA_CAP))
                .let { ToneTable(it.snapshot(SCHEME_TONES)) },
            tertiary = TonalPalette(tertiaryHue, style.tertiaryChroma).let { ToneTable(it.snapshot(SCHEME_TONES)) },
            tertiaryContainer = TonalPalette(tertiaryHue, minOf(style.tertiaryChroma, CONTAINER_CHROMA_CAP))
                .let { ToneTable(it.snapshot(SCHEME_TONES)) },
            neutral = TonalPalette(hue, style.neutralChroma).let { ToneTable(it.snapshot(SCHEME_TONES)) },
            neutralVariant = TonalPalette(hue, style.neutralVariantChroma).let { ToneTable(it.snapshot(SCHEME_TONES)) },
            // 错误色不随主题变化：始终是 Material 的红色调，语义不会因为换色卡而漂移。
            error = TonalPalette(ERROR_HUE, ERROR_CHROMA).let { ToneTable(it.snapshot(SCHEME_TONES)) },
        )
    }

    val light: ColorScheme by lazy { buildScheme(dark = false, pureBlack = false) }
    val dark: ColorScheme by lazy { buildScheme(dark = true, pureBlack = false) }
    val black: ColorScheme by lazy { buildScheme(dark = true, pureBlack = true) }

    fun scheme(darkTheme: Boolean, pureBlack: Boolean = false): ColorScheme = when {
        !darkTheme -> light
        pureBlack -> black
        else -> dark
    }

    /** 色卡按钮与列表预览用到的三个代表色，浅色 / 深色各一套。 */
    internal fun swatch(darkTheme: Boolean): MonetSwatch {
        val scheme = scheme(darkTheme)
        return MonetSwatch(
            primary = scheme.primary,
            primaryContainer = scheme.primaryContainer,
            tertiaryContainer = scheme.tertiaryContainer,
        )
    }

    private fun buildScheme(dark: Boolean, pureBlack: Boolean): ColorScheme {
        val t = tones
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
                background = t.neutral.color(6),
                onBackground = t.neutral.color(90),
                surface = t.neutral.color(6),
                onSurface = t.neutral.color(90),
                surfaceVariant = t.neutralVariant.color(30),
                onSurfaceVariant = t.neutralVariant.color(80),
                outline = t.neutralVariant.color(60),
                outlineVariant = t.neutralVariant.color(30),
                inverseSurface = t.neutral.color(90),
                inverseOnSurface = t.neutral.color(20),
                surfaceTint = primary,
                surfaceBright = t.neutral.color(24),
                surfaceDim = t.neutral.color(6),
                surfaceContainerLowest = t.neutral.color(4),
                surfaceContainerLow = t.neutral.color(10),
                surfaceContainer = t.neutral.color(12),
                surfaceContainerHigh = t.neutral.color(17),
                surfaceContainerHighest = t.neutral.color(22),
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
                background = t.neutral.color(98),
                onBackground = t.neutral.color(10),
                surface = t.neutral.color(98),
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
                surfaceContainerLowest = t.neutral.color(100),
                surfaceContainerLow = t.neutral.color(96),
                surfaceContainer = t.neutral.color(94),
                surfaceContainerHigh = t.neutral.color(92),
                surfaceContainerHighest = t.neutral.color(90),
                error = t.error.color(40),
                onError = t.error.color(100),
                errorContainer = t.error.color(90),
                onErrorContainer = t.error.color(30),
                scrim = t.neutral.color(0),
            )
        }
        if (!pureBlack) return scheme
        // 纯黑（OLED）：只把页面底色压成纯黑，容器层整体下移 surface 的明度，
        // 保留卡片 / 区块 / 嵌套槽之间的层级差，而不是把所有表面都压成一片黑。
        return scheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceDim = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = t.neutral.color(10 - PURE_BLACK_SHIFT),
            surfaceContainer = t.neutral.color(12 - PURE_BLACK_SHIFT),
            surfaceContainerHigh = t.neutral.color(17 - PURE_BLACK_SHIFT),
            surfaceContainerHighest = t.neutral.color(22 - PURE_BLACK_SHIFT),
            surfaceBright = t.neutral.color(24 - PURE_BLACK_SHIFT),
        )
    }
}

/** 色卡按钮上的三色预览。 */
internal data class MonetSwatch(
    val primary: Color,
    val primaryContainer: Color,
    val tertiaryContainer: Color,
)

internal const val ERROR_HUE = 25.0
internal const val ERROR_CHROMA = 84.0

/**
 * 可选色卡。`null` / 未知 id 表示使用平台默认配色（Android 可为系统壁纸取色）。
 *
 * 15 组种子沿用莫奈画作意象；原有 8 个 id 全部保留，老用户保存的配色不会失效。
 * 交大蓝从原来的 `0xFF385885`（偏紫、且与平台默认完全相同）换成真正的校徽蓝，
 * 平台默认配色也改成同一份，所以「不选色卡」与「选中交大蓝」仍然等价。
 */
object MonetPalettes {
    /** 与各端平台默认配色一致的交大蓝；Android 上选中它等于关闭壁纸取色。 */
    const val BRAND_ID = "bjtublue"

    val all: List<MonetPalette> = listOf(
        MonetPalette(BRAND_ID, "交大蓝", 0xFF0068B7, MonetStyle.RICH),
        MonetPalette("gare", "圣拉扎尔", 0xFF546E7A, MonetStyle.NEUTRAL),
        MonetPalette("magpie", "喜鹊", 0xFF1382A8, MonetStyle.SOFT),
        MonetPalette("cliff", "埃特勒塔", 0xFF00838F, MonetStyle.RICH),
        MonetPalette("lagoon", "威尼斯礁湖", 0xFF00897B, MonetStyle.RICH),
        MonetPalette("waterlily", "睡莲", 0xFF1A7A58, MonetStyle.RICH),
        MonetPalette("japanesebridge", "日本桥", 0xFF2E7D32, MonetStyle.RICH),
        MonetPalette("giverny", "吉维尼草甸", 0xFF5D8722, MonetStyle.RICH),
        MonetPalette("haystack", "干草堆", 0xFFB5850B, MonetStyle.RICH),
        MonetPalette("sunflower", "向阳金", 0xFFD47400, MonetStyle.VIVID),
        MonetPalette("sunrise", "日出·印象", 0xFFC7522A, MonetStyle.RICH),
        // 取色参考 macOS Chrome 下载页那种粉 / 玫瑰色；名字仍按莫奈画作取（圣乔治马焦雷岛的黄昏）。
        MonetPalette("sangiorgio", "圣乔治马焦雷", 0xFFD64B80, MonetStyle.VIVID),
        MonetPalette("camellia", "山茶粉紫", 0xFFAD4089, MonetStyle.VIVID),
        MonetPalette("parliament", "议会大厦", 0xFF7B4CA0, MonetStyle.RICH),
        MonetPalette("iris", "鸢尾花", 0xFF4B5BBF, MonetStyle.RICH),
    )

    /** 平台默认配色：与第一组色卡完全相同。 */
    val brand: MonetPalette get() = all.first()

    fun byId(id: String?): MonetPalette? = if (id == null) null else all.firstOrNull { it.id == id }
}

/** 用户选中的色卡对应的配色；null 或未知 id 返回 null，由调用方回落到平台默认。 */
internal fun monetSchemeFor(paletteId: String?, darkTheme: Boolean, pureBlack: Boolean = false): ColorScheme? =
    MonetPalettes.byId(paletteId)?.scheme(darkTheme, pureBlack)
