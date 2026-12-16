package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.feature.theme.argbFromHct
import team.bjtuss.bjtuselfservice.shared.feature.theme.hctFromArgb
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * 四端共用的动态变形花朵。
 *
 * - 5 种对称花形由极坐标参数曲线采样（同一份 144 个顶点），半径直接插值做 Morphing；
 * - 20 秒一圈的自转与点按的 +90° 快速旋转都在 `graphicsLayer` 里读取动画值，不触发重组；
 *   点按旋转使用临界阻尼弹簧，连续快点从当前角度继续加速、不回弹；
 * - 每 6.5 秒自动呼吸变形到下一形态；点击会立即变形并重置自动变形计时；
 * - `LocalReduceMotion` 开启时停止自转与周期变形，只保留静态高对比配色。
 */
@Composable
internal fun MorphingFlower(
    bucket: HomeIdleBucket,
    size: Dp,
    modifier: Modifier = Modifier,
    tapSignal: Int = 0,
) {
    val palette = rememberFlowerPalette(bucket)
    val reduceMotion = LocalReduceMotion.current
    val rotation = remember { Animatable(0f) }
    val spin = remember { Animatable(0f) }
    val morph = remember { Animatable(0f) }
    var shapeIndex by remember(bucket) {
        mutableIntStateOf(bucket.ordinal % FlowerShapes.size)
    }
    val taps = remember { Channel<Unit>(Channel.CONFLATED) }
    var seenTap by remember { mutableIntStateOf(tapSignal) }

    // 自动自转：动画值只在 graphicsLayer 中读取。
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            rotation.snapTo(0f)
            return@LaunchedEffect
        }
        while (true) {
            rotation.animateTo(rotation.value + 360f, tween(FLOWER_ROTATION_MS, easing = LinearEasing))
        }
    }

    // 点按：叠加 +90° 的临界阻尼快速旋转，并请求立即变形。
    LaunchedEffect(tapSignal, reduceMotion) {
        if (tapSignal == seenTap) return@LaunchedEffect
        seenTap = tapSignal
        if (reduceMotion) return@LaunchedEffect
        taps.trySend(Unit)
        spin.animateTo(
            spin.value + 90f,
            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 720f),
        )
    }

    // 自动/点按共用的变形驱动：单协程消费点按信号，避免多个 animateTo 互相取消。
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) return@LaunchedEffect
        while (true) {
            val tapped = withTimeoutOrNull(FLOWER_MORPH_INTERVAL_MS) { taps.receive() } != null
            morph.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (tapped) FLOWER_TAP_MORPH_MS else FLOWER_AUTO_MORPH_MS,
                    easing = FastOutSlowInEasing,
                ),
            )
            shapeIndex = (shapeIndex + 1) % FlowerShapes.size
            morph.snapTo(0f)
        }
    }

    val start = palette.start
    val end = palette.end
    val glow = palette.glow
    val heart = palette.heart
    val edge = palette.edge
    Canvas(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = "小花" }
            .graphicsLayer { rotationZ = rotation.value + spin.value },
    ) {
        val extent = this.size.minDimension
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        // 最大花形半径 1.42×基础半径，0.34 让最外瓣仍留在画布内。
        val baseRadius = extent * 0.34f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(glow.copy(alpha = 0.24f), Color.Transparent),
                center = center,
                radius = extent * 0.55f,
            ),
            radius = extent * 0.55f,
            center = center,
        )
        val from = FLOWER_RADII[FlowerShapes[shapeIndex]]!!
        val to = FLOWER_RADII[FlowerShapes[(shapeIndex + 1) % FlowerShapes.size]]!!
        val progress = morph.value
        val path = Path()
        for (index in from.indices) {
            val angle = (2.0 * PI * index / from.size).toFloat()
            val radius = (from[index] + (to[index] - from[index]) * progress) * baseRadius
            val x = center.x + cos(angle) * radius
            val y = center.y + sin(angle) * radius
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(
            path = path,
            brush = Brush.linearGradient(
                colors = listOf(start, end),
                start = Offset(center.x - baseRadius, center.y - baseRadius),
                end = Offset(center.x + baseRadius, center.y + baseRadius),
            ),
        )
        // 左上柔光：限制在花瓣轮廓内，给实色花瓣一点通透感。
        clipPath(path) {
            drawCircle(
                color = heart.copy(alpha = 0.22f),
                radius = baseRadius * 0.62f,
                center = Offset(center.x - baseRadius * 0.3f, center.y - baseRadius * 0.34f),
            )
        }
        drawPath(
            path = path,
            color = edge.copy(alpha = 0.5f),
            style = Stroke(width = 1.1.dp.toPx()),
        )
    }
}

internal enum class FlowerShape {
    /** 五瓣花。 */
    FIVE_PETAL,

    /** 四叶草。 */
    CLOVER,

    /** 八瓣曲奇。 */
    COOKIE,

    /** 六角柔和星芒。 */
    SOFT_STAR,

    /** 十二瓣太阳花。 */
    SUN,
}

internal val FlowerShapes: List<FlowerShape> = FlowerShape.entries

/** 采样后的花形半径表；所有形状共用同一顶点数，便于逐顶点 Morphing。 */
private val FLOWER_RADII: Map<FlowerShape, FloatArray> =
    FlowerShapes.associateWith { shape -> flowerRadii(shape) }

private const val FLOWER_SAMPLES = 144
private const val FLOWER_ROTATION_MS = 20_000
private const val FLOWER_MORPH_INTERVAL_MS = 6_500L
private const val FLOWER_AUTO_MORPH_MS = 1_350
private const val FLOWER_TAP_MORPH_MS = 780

/** 把 −1..1 的余弦映射成 0..1 的向外花瓣，避免花形凹成尖角星。 */
private fun petal(angle: Float): Float = (cos(angle) + 1f) / 2f

/** 极坐标参数曲线：返回值是基础半径 1 的倍数。 */
internal fun flowerRadius(shape: FlowerShape, angle: Float): Float = when (shape) {
    FlowerShape.FIVE_PETAL -> 1f + 0.32f * petal(5f * angle)
    FlowerShape.CLOVER -> 1f + 0.42f * petal(4f * angle)
    FlowerShape.COOKIE -> 1f + 0.16f * cos(8f * angle)
    FlowerShape.SOFT_STAR -> 1f + 0.34f * abs(cos(3f * angle)).pow(2.4f)
    FlowerShape.SUN -> 1f + 0.14f * petal(12f * angle)
}

internal fun flowerRadii(shape: FlowerShape, samples: Int = FLOWER_SAMPLES): FloatArray =
    FloatArray(samples) { index ->
        flowerRadius(shape, (2.0 * PI * index / samples).toFloat())
    }

private data class FlowerPalette(
    val start: Color,
    val end: Color,
    val edge: Color,
    val glow: Color,
    val heart: Color,
)

/**
 * 从当前主题主色派生小花配色：保留主色的彩度，只按分桶旋转少量色相，
 * 避免某些莫奈色卡的 tertiary 彩度过低而让整朵花发灰发棕。
 * 浅色主题往下压一档明度做渐变，深色主题往上提一档，保证在容器色上清晰可辨。
 */
@Composable
private fun rememberFlowerPalette(bucket: HomeIdleBucket): FlowerPalette {
    val primary = MaterialTheme.colorScheme.primary
    return remember(bucket, primary) {
        val hct = hctFromArgb(primary.toArgb())
        val shift = when (bucket) {
            HomeIdleBucket.URGENT_DDL -> 0.0
            HomeIdleBucket.LATE_NIGHT -> -18.0
            HomeIdleBucket.FRIDAY_FINISHED -> 16.0
            HomeIdleBucket.FINISHED_HEAVY_DAY -> -10.0
            HomeIdleBucket.FINISHED_TODAY -> 9.0
            HomeIdleBucket.FREE_WEEKDAY -> 22.0
            HomeIdleBucket.FREE_WEEKEND -> -22.0
            HomeIdleBucket.IN_CLASS -> 6.0
            HomeIdleBucket.UPCOMING_SOON -> 12.0
            HomeIdleBucket.UPCOMING_LATER -> -6.0
        }
        val hue = ((hct.hue + shift) % 360.0 + 360.0) % 360.0
        val lightTheme = hct.tone < 50.0
        val chroma = hct.chroma.coerceAtMost(72.0)
        val endTone = if (lightTheme) {
            (hct.tone - 10.0).coerceAtLeast(12.0)
        } else {
            (hct.tone + 10.0).coerceAtMost(95.0)
        }
        val edgeTone = if (lightTheme) {
            (hct.tone - 22.0).coerceAtLeast(0.0)
        } else {
            (hct.tone + 16.0).coerceAtMost(100.0)
        }
        FlowerPalette(
            start = Color(argbFromHct(hue, chroma, hct.tone)),
            end = Color(argbFromHct(hue, chroma, endTone)),
            edge = Color(argbFromHct(hue, chroma, edgeTone)),
            glow = Color(argbFromHct(hue, chroma, hct.tone)),
            heart = Color.White,
        )
    }
}
