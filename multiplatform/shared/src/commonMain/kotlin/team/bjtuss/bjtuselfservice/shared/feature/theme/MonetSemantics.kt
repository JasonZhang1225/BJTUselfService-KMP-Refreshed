package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/**
 * 校园语义色：截止 / 已提交 / 即将开始 / 课程 / 实验 / 考试。
 *
 * 这些颜色**不随色卡变化**，但也不再是写死的十六进制：色相固定，明度按当前配色的中性表面
 * 现场求解，保证「标记 vs 表面 ≥ 3:1」「胶囊文字 vs 胶囊底 ≥ 4.5:1」，
 * 「胶囊底 vs 表面」也至少能看出差别。上一版写死的 `#16723B` / `#D5A000` 在深色表面上
 * 只有 1.6–2.3:1，正是「提醒色与背景融合」的来源。
 */
@Immutable
internal data class SemanticTone(
    /** 小圆点、色条、描边：与表面对比度 ≥ 3:1。 */
    val mark: Color,
    /** Text drawn directly on the supplied background, at least 4.5:1. */
    val text: Color,
    /** 胶囊 / 底色：彩度封顶 16，只做轻微提示，不铺成大色块。 */
    val container: Color,
    /** 胶囊文字：与 [container] 对比度 ≥ 4.5:1。 */
    val onContainer: Color,
)

@Immutable
internal data class MonetSemanticColors(
    /** 待提交 / 截止。 */
    val deadline: SemanticTone,
    /** 已提交 / 有利变化。 */
    val submitted: SemanticTone,
    /** 即将开始 / 进行中。 */
    val starting: SemanticTone,
    /** 课程日程。 */
    val course: SemanticTone,
    /** 实验。 */
    val lab: SemanticTone,
    /** 考试。 */
    val exam: SemanticTone,
    /** CITEL 题面来源。 */
    val citel: SemanticTone,
)

/** Use the opaque, composited color underneath the mark or label. */
internal enum class SemanticRole(private val hue: Double, private val chroma: Double) {
    DEADLINE(25.0, 68.0),
    SUBMITTED(145.0, 54.0),
    STARTING(82.0, 64.0),
    COURSE(250.0, 60.0),
    LAB(300.0, 50.0),
    EXAM(345.0, 70.0),
    CITEL(190.0, 45.0);

    fun toneOn(background: Color): SemanticTone {
        val dark = prefersLightInk(background)
        val container = matchingColor(
            background, minOf(chroma, STATUS_CONTAINER_CHROMA_CAP), 1.18,
            start = if (dark) 26 else 92, lighter = dark,
        )
        return SemanticTone(
            mark = matchingColor(background, chroma, 3.0, if (dark) 78 else 40, dark),
            text = readableColor(background),
            container = container,
            onContainer = readableColor(container),
        )
    }

    private fun readableColor(background: Color): Color {
        val lighter = prefersLightInk(background)
        return matchingColor(background, chroma, 4.5, if (lighter) 86 else 30, lighter)
    }

    private fun matchingColor(
        background: Color,
        chroma: Double,
        minimumContrast: Double,
        start: Int,
        lighter: Boolean,
    ): Color {
        val tones = if (lighter) start..100 else start downTo 0
        for (tone in tones) {
            val color = Color(argbFromHct(hue, chroma, tone.toDouble()))
            if (contrastRatio(color, background) >= minimumContrast) return color
        }
        return if (lighter) Color.White else Color.Black
    }
}

/** At this luminance black and white have the same contrast; the stronger polarity reaches 4.5:1. */
private fun prefersLightInk(background: Color): Boolean = background.relativeLuminance() < 0.1791288

internal fun semanticColorsFor(scheme: ColorScheme, background: Color = scheme.surface): MonetSemanticColors =
    semanticColorsOn(background)

/**
 * 语义色的全局缓存（纯 Kotlin，四端共用，兼容 iOS Native）。
 *
 * 一套语义色要跑 7 个角色 × 每个角色最多 ~70 次 HCT 求值 + 对比度二分（`SemanticRole.toneOn`）。
 * 首页一次挂载有 Hero、7 个日期格、图例与当日日程；教室占用一屏 60+ 间教室、每间 7 个格子。
 * 逐个格子现算会让主线程第一帧掉进「HCT 二分风暴」，侧栏滑块的动画直接被抢掉帧。
 * 这里按实际绘制的背景色做 LRU（容量 32）：同一表面只解一次，之后 O(1) 命中。
 *
 * 只在 Compose 主线程（组合 / 布局 / 绘制）读写，不做跨线程同步：
 * 快照读取本身发生在 UI 线程，读到的值都是不可变对象，缓存条目整体替换。
 */
private const val SEMANTIC_CACHE_CAPACITY = 32

private val semanticCacheKeys = IntArray(SEMANTIC_CACHE_CAPACITY) { Int.MIN_VALUE }
private val semanticCacheValues = arrayOfNulls<MonetSemanticColors>(SEMANTIC_CACHE_CAPACITY)
private val semanticCacheStamp = IntArray(SEMANTIC_CACHE_CAPACITY)
private var semanticCacheTick = 0
private var semanticCacheLookups = 0
private var semanticCacheHits = 0
private var semanticCacheSolves = 0

/** 一次真正跑 HCT 求解的次数（测试用：断言不会重复求解）。 */
internal fun semanticColorsSolveCount(): Int = semanticCacheSolves

internal fun semanticColorsCacheHits(): Int = semanticCacheHits

internal fun semanticColorsCacheLookups(): Int = semanticCacheLookups

internal fun resetSemanticColorsCache() {
    semanticCacheKeys.fill(Int.MIN_VALUE)
    semanticCacheValues.fill(null)
    semanticCacheStamp.fill(0)
    semanticCacheTick = 0
    semanticCacheLookups = 0
    semanticCacheHits = 0
    semanticCacheSolves = 0
}

private fun semanticColorsOn(background: Color): MonetSemanticColors {
    val key = background.toArgb()
    semanticCacheLookups++
    val slot = slotOf(key)
    if (slot >= 0) {
        semanticCacheHits++
        semanticCacheStamp[slot] = ++semanticCacheTick
        return semanticCacheValues[slot]!!
    }
    val solved = solveSemanticColors(background)
    semanticCacheSolves++
    store(key, solved)
    return solved
}

private fun slotOf(key: Int): Int {
    for (index in 0 until SEMANTIC_CACHE_CAPACITY) {
        if (semanticCacheKeys[index] == key) return index
    }
    return -1
}

/** 写进最久未命中的槽位（LRU）。 */
private fun store(key: Int, value: MonetSemanticColors) {
    var victim = 0
    var oldest = Int.MAX_VALUE
    for (index in 0 until SEMANTIC_CACHE_CAPACITY) {
        if (semanticCacheKeys[index] == key) {
            victim = index
            break
        }
        if (semanticCacheStamp[index] < oldest) {
            oldest = semanticCacheStamp[index]
            victim = index
        }
    }
    semanticCacheKeys[victim] = key
    semanticCacheValues[victim] = value
    semanticCacheStamp[victim] = ++semanticCacheTick
}

private fun solveSemanticColors(background: Color) = MonetSemanticColors(
    deadline = SemanticRole.DEADLINE.toneOn(background),
    submitted = SemanticRole.SUBMITTED.toneOn(background),
    starting = SemanticRole.STARTING.toneOn(background),
    course = SemanticRole.COURSE.toneOn(background),
    lab = SemanticRole.LAB.toneOn(background),
    exam = SemanticRole.EXAM.toneOn(background),
    citel = SemanticRole.CITEL.toneOn(background),
)

@Composable
internal fun rememberSemanticTone(role: SemanticRole, background: Color): SemanticTone =
    remember(role, background) { role.toneOn(background) }

@Composable
internal fun monetSemanticColors(background: Color = MaterialTheme.colorScheme.surface): MonetSemanticColors =
    remember(background) { semanticColorsOn(background) }

/** 一次性取整套配色表（不做 `remember`），供列表派生数据在 `LazyColumn` 外算好再透传。 */
internal fun currentSemanticColors(background: Color): MonetSemanticColors = semanticColorsOn(background)

@Immutable
internal data class PendingBadgeColors(
    val fill: Color,
    val content: Color,
    val border: Color?,
)

/**
 * 周历「待完成数量」红色微胶囊配色：
 * - 浅色表面直接沿用 [deadlineMark]（与白字对比度 ≥ 4.5:1）；
 * - 深色表面 [deadlineMark] 会升到高明度浅粉红以保证细条可见，直接写白字会发灰发糊；
 *   此时改取同色相高饱和红色（保证白字对比度 ≥ 4.5:1），并在深色容器底上补 0.5.dp 提亮描边，
 *   确保普通深灰底、今日底与选中态底均清晰可辨。
 */
internal fun pendingBadgeColors(background: Color, deadlineMark: Color): PendingBadgeColors {
    val fill = if (contrastRatio(Color.White, deadlineMark) >= 4.5) {
        deadlineMark
    } else {
        darkRedBadgeFill
    }
    val border = if (contrastRatio(fill, background) < 3.0) {
        Color.White.copy(alpha = 0.24f)
    } else {
        null
    }
    return PendingBadgeColors(fill = fill, content = Color.White, border = border)
}

private val darkRedBadgeFill: Color by lazy {
    for (tone in 50 downTo 20) {
        val candidate = Color(argbFromHct(25.0, 72.0, tone.toDouble()))
        if (contrastRatio(Color.White, candidate) >= 4.5) return@lazy candidate
    }
    Color(0xFFC62828)
}
