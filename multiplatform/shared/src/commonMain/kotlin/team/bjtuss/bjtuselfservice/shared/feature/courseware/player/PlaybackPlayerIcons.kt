package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion

/**
 * 播放器前端矢量图标（全 Canvas 自绘，零图标库依赖，四端一致）。
 */
internal enum class PlaybackIcon {
    Play,
    Pause,
    Replay,
    Back,
    Fullscreen,
    ExitFullscreen,
    Lock,
    Unlock,
    More,
    Check,
    Error,
    FastForward,
    FastRewind,
    VolumeOff,
    VolumeDown,
    VolumeUp,
    BrightnessLow,
    BrightnessMedium,
    BrightnessHigh,
}

@Composable
internal fun PlaybackIcon(
    icon: PlaybackIcon,
    tint: Color,
    modifier: Modifier = Modifier,
    iconSize: Dp = PlaybackPlayerTokens.iconSize,
) {
    Canvas(modifier.size(iconSize)) {
        val stroke = Stroke(
            width = (this.size.minDimension * 0.09f).coerceAtLeast(1.2.dp.toPx()),
            cap = StrokeCap.Round,
        )
        when (icon) {
            PlaybackIcon.Play -> drawPlay(tint)
            PlaybackIcon.Pause -> drawPause(tint)
            PlaybackIcon.Replay -> {
                drawReplayArc(tint, stroke)
                drawReplayHead(tint)
            }
            PlaybackIcon.Back -> drawChevron(tint, stroke)
            PlaybackIcon.Fullscreen -> drawCorners(tint, stroke, inward = false)
            PlaybackIcon.ExitFullscreen -> drawCorners(tint, stroke, inward = true)
            PlaybackIcon.Lock -> {
                drawLockBody(tint)
                drawLockShackle(tint, stroke, open = false)
            }
            PlaybackIcon.Unlock -> {
                drawLockBody(tint)
                drawLockShackle(tint, stroke, open = true)
            }
            PlaybackIcon.More -> drawDots(tint)
            PlaybackIcon.Check -> drawCheck(tint, stroke)
            PlaybackIcon.Error -> {
                drawLine(tint, p(0.5f, 0.2f), p(0.5f, 0.58f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawCircle(tint, radius = this.size.minDimension * 0.055f, center = p(0.5f, 0.82f))
            }
            PlaybackIcon.FastForward -> drawDoubleTriangle(tint, forward = true)
            PlaybackIcon.FastRewind -> drawDoubleTriangle(tint, forward = false)
            PlaybackIcon.VolumeOff -> drawVolume(tint, stroke, level = 0)
            PlaybackIcon.VolumeDown -> drawVolume(tint, stroke, level = 1)
            PlaybackIcon.VolumeUp -> drawVolume(tint, stroke, level = 2)
            PlaybackIcon.BrightnessLow -> drawBrightness(tint, stroke, rays = 0)
            PlaybackIcon.BrightnessMedium -> drawBrightness(tint, stroke, rays = 1)
            PlaybackIcon.BrightnessHigh -> drawBrightness(tint, stroke, rays = 2)
        }
    }
}

/**
 * 复刻 PiliPlus `PlayOrPauseButton` 的 200ms 播放↔暂停形变过渡图标。
 * `progress = 0` 为播放三角形，`progress = 1` 为暂停双竖条，中间连续插值。
 */
@Composable
internal fun AnimatedPlayPauseIcon(
    playing: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    iconSize: Dp = PlaybackPlayerTokens.iconSize,
) {
    val reduceMotion = LocalReduceMotion.current
    val progress by animateFloatAsState(
        targetValue = if (playing) 1f else 0f,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else PlaybackPlayerTokens.playPauseMorphMillis),
        label = "playPauseMorph",
    )
    Canvas(modifier.size(iconSize)) {
        fun lerp(a: Float, b: Float): Float = a + (b - a) * progress
        val w = size.width
        val h = size.height
        // 左半（Play 左梯形 → Pause 左竖条）
        val left = Path().apply {
            moveTo(w * lerp(0.24f, 0.24f), h * lerp(0.16f, 0.17f))
            lineTo(w * lerp(0.54f, 0.41f), h * lerp(0.33f, 0.17f))
            lineTo(w * lerp(0.54f, 0.41f), h * lerp(0.67f, 0.83f))
            lineTo(w * lerp(0.24f, 0.24f), h * lerp(0.84f, 0.83f))
            close()
        }
        // 右半（Play 右尖三角 → Pause 右竖条）
        val right = Path().apply {
            moveTo(w * lerp(0.54f, 0.59f), h * lerp(0.33f, 0.17f))
            lineTo(w * lerp(0.84f, 0.76f), h * lerp(0.50f, 0.17f))
            lineTo(w * lerp(0.84f, 0.76f), h * lerp(0.50f, 0.83f))
            lineTo(w * lerp(0.54f, 0.59f), h * lerp(0.67f, 0.83f))
            close()
        }
        drawPath(left, tint)
        drawPath(right, tint)
    }
}

/**
 * 长按倍速顶部胶囊里的三个依次脉动向右箭头，让用户一眼感知正在倍速快进。
 */
@Composable
internal fun LongPressSpeedArrows(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = LocalReduceMotion.current
    val phase = if (reduceMotion) {
        0.5f
    } else {
        val transition = rememberInfiniteTransition(label = "longPressArrows")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 3f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 750, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "longPressArrowsPhase",
        )
        animated
    }
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        for (i in 0..2) {
            val alpha = if (reduceMotion) {
                0.85f
            } else {
                val dist = ((phase - i + 3f) % 3f)
                when {
                    dist < 1f -> 1f - dist * 0.55f
                    dist > 2f -> 0.45f + (dist - 2f) * 0.55f
                    else -> 0.35f
                }
            }
            Canvas(Modifier.size(width = 6.dp, height = 10.dp)) {
                val path = Path().apply {
                    moveTo(size.width * 0.15f, size.height * 0.12f)
                    lineTo(size.width * 0.88f, size.height * 0.5f)
                    lineTo(size.width * 0.15f, size.height * 0.88f)
                    close()
                }
                drawPath(path, tint.copy(alpha = alpha))
            }
        }
    }
}

private fun DrawScope.p(x: Float, y: Float): Offset = Offset(x * size.width, y * size.height)

private fun DrawScope.drawPlay(tint: Color) {
    val path = Path().apply {
        moveTo(size.width * 0.24f, size.height * 0.16f)
        lineTo(size.width * 0.84f, size.height * 0.5f)
        lineTo(size.width * 0.24f, size.height * 0.84f)
        close()
    }
    drawPath(path, tint)
}

private fun DrawScope.drawPause(tint: Color) {
    val barWidth = size.width * 0.15f
    val barHeight = size.height * 0.66f
    val top = (size.height - barHeight) / 2f
    drawRoundRect(
        tint,
        topLeft = Offset(size.width * 0.26f, top),
        size = Size(barWidth, barHeight),
        cornerRadius = CornerRadius(barWidth / 2f),
    )
    drawRoundRect(
        tint,
        topLeft = Offset(size.width * 0.59f, top),
        size = Size(barWidth, barHeight),
        cornerRadius = CornerRadius(barWidth / 2f),
    )
}

private fun DrawScope.drawDoubleTriangle(tint: Color, forward: Boolean) {
    fun tri(xTip: Float, xBase: Float) {
        val path = Path().apply {
            moveTo(size.width * xBase, size.height * 0.22f)
            lineTo(size.width * xTip, size.height * 0.5f)
            lineTo(size.width * xBase, size.height * 0.78f)
            close()
        }
        drawPath(path, tint)
    }
    if (forward) {
        tri(xTip = 0.52f, xBase = 0.14f)
        tri(xTip = 0.90f, xBase = 0.52f)
    } else {
        tri(xTip = 0.10f, xBase = 0.48f)
        tri(xTip = 0.48f, xBase = 0.86f)
    }
}

private fun DrawScope.drawVolume(tint: Color, stroke: Stroke, level: Int) {
    // 喇叭主体
    val speaker = Path().apply {
        moveTo(size.width * 0.14f, size.height * 0.38f)
        lineTo(size.width * 0.32f, size.height * 0.38f)
        lineTo(size.width * 0.52f, size.height * 0.20f)
        lineTo(size.width * 0.52f, size.height * 0.80f)
        lineTo(size.width * 0.32f, size.height * 0.62f)
        lineTo(size.width * 0.14f, size.height * 0.62f)
        close()
    }
    drawPath(speaker, tint)
    when (level) {
        0 -> {
            drawLine(tint, p(0.64f, 0.36f), p(0.88f, 0.64f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            drawLine(tint, p(0.88f, 0.36f), p(0.64f, 0.64f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        1 -> {
            drawArc(
                color = tint,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(size.width * 0.46f, size.height * 0.32f),
                size = Size(size.width * 0.28f, size.height * 0.36f),
                style = stroke,
            )
        }
        else -> {
            drawArc(
                color = tint,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(size.width * 0.46f, size.height * 0.34f),
                size = Size(size.width * 0.24f, size.height * 0.32f),
                style = stroke,
            )
            drawArc(
                color = tint,
                startAngle = -52f,
                sweepAngle = 104f,
                useCenter = false,
                topLeft = Offset(size.width * 0.42f, size.height * 0.20f),
                size = Size(size.width * 0.46f, size.height * 0.60f),
                style = stroke,
            )
        }
    }
}

private fun DrawScope.drawBrightness(tint: Color, stroke: Stroke, rays: Int) {
    val cx = size.width * 0.5f
    val cy = size.height * 0.5f
    val coreRadius = size.minDimension * if (rays == 0) 0.18f else 0.21f
    if (rays >= 2) {
        drawCircle(tint, radius = coreRadius, center = Offset(cx, cy))
    } else {
        drawCircle(tint, radius = coreRadius, center = Offset(cx, cy), style = stroke)
    }
    val rayInner = size.minDimension * 0.31f
    val rayOuter = size.minDimension * when (rays) {
        0 -> 0.38f
        1 -> 0.43f
        else -> 0.46f
    }
    val count = 8
    for (i in 0 until count) {
        val rad = i * (2.0 * PI / count)
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        drawLine(
            color = tint,
            start = Offset(cx + cosA * rayInner, cy + sinA * rayInner),
            end = Offset(cx + cosA * rayOuter, cy + sinA * rayOuter),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawReplayArc(tint: Color, stroke: Stroke) {
    drawArc(
        color = tint,
        startAngle = -58f,
        sweepAngle = 292f,
        useCenter = false,
        topLeft = Offset(size.width * 0.16f, size.height * 0.16f),
        size = Size(size.width * 0.68f, size.height * 0.68f),
        style = stroke,
    )
}

private fun DrawScope.drawReplayHead(tint: Color) {
    val path = Path().apply {
        moveTo(size.width * 0.46f, size.height * 0.06f)
        lineTo(size.width * 0.72f, size.height * 0.22f)
        lineTo(size.width * 0.46f, size.height * 0.38f)
        close()
    }
    drawPath(path, tint)
}

private fun DrawScope.drawChevron(tint: Color, stroke: Stroke) {
    val path = Path().apply {
        moveTo(size.width * 0.62f, size.height * 0.18f)
        lineTo(size.width * 0.34f, size.height * 0.5f)
        lineTo(size.width * 0.62f, size.height * 0.82f)
    }
    drawPath(path, tint, style = stroke)
}

private fun DrawScope.drawCheck(tint: Color, stroke: Stroke) {
    val path = Path().apply {
        moveTo(size.width * 0.2f, size.height * 0.52f)
        lineTo(size.width * 0.42f, size.height * 0.74f)
        lineTo(size.width * 0.8f, size.height * 0.28f)
    }
    drawPath(path, tint, style = stroke)
}

/** 全屏/退出全屏的四个直角括号（对齐 Material `fullscreen` / `fullscreen_exit`）。 */
private fun DrawScope.drawCorners(tint: Color, stroke: Stroke, inward: Boolean) {
    fun line(xa: Float, ya: Float, xb: Float, yb: Float) =
        drawLine(tint, Offset(xa, ya), Offset(xb, yb), strokeWidth = stroke.width, cap = StrokeCap.Round)

    if (!inward) {
        val x0 = size.width * 0.16f
        val y0 = size.height * 0.16f
        val x1 = size.width * 0.84f
        val y1 = size.height * 0.84f
        val armX = size.width * 0.22f
        val armY = size.height * 0.22f
        line(x0, y0, x0 + armX, y0); line(x0, y0, x0, y0 + armY)
        line(x1, y0, x1 - armX, y0); line(x1, y0, x1, y0 + armY)
        line(x0, y1, x0 + armX, y1); line(x0, y1, x0, y1 - armY)
        line(x1, y1, x1 - armX, y1); line(x1, y1, x1, y1 - armY)
    } else {
        // 退出全屏：四个 L 角顶在中心外侧、开口朝四角（Material Icons.fullscreen_exit）
        val innerL = size.width * 0.36f
        val innerR = size.width * 0.64f
        val innerT = size.height * 0.36f
        val innerB = size.height * 0.64f
        val outerL = size.width * 0.16f
        val outerR = size.width * 0.84f
        val outerT = size.height * 0.16f
        val outerB = size.height * 0.84f
        line(innerL, innerT, outerL, innerT); line(innerL, innerT, innerL, outerT)
        line(innerR, innerT, outerR, innerT); line(innerR, innerT, innerR, outerT)
        line(innerL, innerB, outerL, innerB); line(innerL, innerB, innerL, outerB)
        line(innerR, innerB, outerR, innerB); line(innerR, innerB, innerR, outerB)
    }
}

private fun DrawScope.drawLockBody(tint: Color) {
    drawRoundRect(
        tint,
        topLeft = Offset(size.width * 0.2f, size.height * 0.46f),
        size = Size(size.width * 0.6f, size.height * 0.44f),
        cornerRadius = CornerRadius(size.width * 0.1f),
    )
}

private fun DrawScope.drawLockShackle(tint: Color, stroke: Stroke, open: Boolean) {
    drawArc(
        color = tint,
        startAngle = if (open) 210f else 180f,
        sweepAngle = if (open) 220f else 180f,
        useCenter = false,
        topLeft = Offset(size.width * 0.32f, size.height * 0.14f),
        size = Size(size.width * 0.36f, size.height * 0.4f),
        style = stroke,
    )
}

private fun DrawScope.drawDots(tint: Color) {
    val radius = size.minDimension * 0.085f
    listOf(0.24f, 0.5f, 0.76f).forEach { y ->
        drawCircle(tint, radius = radius, center = Offset(size.width * 0.5f, size.height * y))
    }
}
