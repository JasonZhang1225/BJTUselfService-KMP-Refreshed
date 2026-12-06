package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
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

/**
 * 播放器 chrome 的图标。仓库不引图标库，全部用 [Canvas] 按几何比例自绘，
 * 默认 20.dp 视觉尺寸（`PlaybackPlayerTokens.iconSize`）。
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

/**
 * 全屏/退出全屏的四个直角括号。[inward] 时开口朝外、短线朝内收拢，避免两个图标完全同形。
 */
private fun DrawScope.drawCorners(tint: Color, stroke: Stroke, inward: Boolean) {
    val inset = if (inward) 0.3f else 0.16f
    val arm = if (inward) 0.16f else 0.22f
    val x0 = size.width * inset
    val y0 = size.height * inset
    val x1 = size.width * (1f - inset)
    val y1 = size.height * (1f - inset)
    val armX = size.width * arm
    val armY = size.height * arm
    fun line(xa: Float, ya: Float, xb: Float, yb: Float) =
        drawLine(tint, Offset(xa, ya), Offset(xb, yb), strokeWidth = stroke.width, cap = StrokeCap.Round)

    // 左上
    line(x0, y0, x0 + armX, y0)
    line(x0, y0, x0, y0 + armY)
    // 右上
    line(x1, y0, x1 - armX, y0)
    line(x1, y0, x1, y0 + armY)
    // 左下
    line(x0, y1, x0 + armX, y1)
    line(x0, y1, x0, y1 - armY)
    // 右下
    line(x1, y1, x1 - armX, y1)
    line(x1, y1, x1, y1 - armY)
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
