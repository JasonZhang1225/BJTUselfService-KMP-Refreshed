package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.LocalPublicDataActivityPalette
import team.bjtuss.bjtuselfservice.shared.feature.theme.PublicDataActivityPalette
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 首页活动公告卡。
 *
 * 装饰只画在卡片内部右上角：圣诞是彩灯松树与礼物，长津湖纪念是静态雪山/冰纹；不遮挡小花、
 * 课表或作业。关闭活动主题只恢复原外观与去掉装饰，公告文案仍保留，且可再次恢复。
 */
@Composable
internal fun PublicDataActivityCard(
    activity: PublicDataActivity,
    themeApplied: Boolean,
    onDismissTheme: () -> Unit,
    onRestoreTheme: () -> Unit,
    modifier: Modifier = Modifier,
    onDismissPreview: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val theme = activity.effectiveTheme
    val decoration = activity.effectiveDecoration
    val palette = if (themeApplied) {
        LocalPublicDataActivityPalette.current?.takeIf { it.theme == theme }
    } else {
        null
    }
    val christmas = palette?.theme == PublicDataActivityTheme.CHRISTMAS
    val container = palette?.cardContainer ?: colors.contentCard
    val content = palette?.onCardContainer ?: colors.onSurface
    val secondary = palette?.onCardContainer?.copy(alpha = 0.86f) ?: colors.onSurfaceVariant
    val accent = palette?.cardAccent ?: colors.controlSurface
    val onAccent = palette?.onCardAccent ?: colors.onSurfaceVariant
    val actionLabel = if (themeApplied) "关闭活动主题" else "恢复活动主题"
    val label = if (themeApplied && theme != null) theme.label else "活动主题"

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(ExpressiveCorners.group),
        color = container,
        contentColor = content,
    ) {
        Box(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, end = if (christmas) 108.dp else 16.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(end = if (!christmas && palette != null && decoration != null) 64.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = ExpressiveCorners.capsule,
                        color = accent,
                        contentColor = onAccent,
                    ) {
                        Text(
                            label,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Text(
                    activity.announcement,
                    modifier = Modifier.fillMaxWidth().padding(
                        end = if (!christmas && palette != null && decoration != null) 66.dp else 0.dp,
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = content,
                )
                TextButton(
                    onClick = {
                        if (themeApplied) {
                            if (onDismissPreview != null) onDismissPreview() else onDismissTheme()
                        } else {
                            onRestoreTheme()
                        }
                    },
                    modifier = Modifier.padding(start = 0.dp),
                ) {
                    Text(actionLabel, color = if (palette != null) palette.cardAccent else colors.primary)
                }
            }
            if (christmas && palette != null) {
                Canvas(Modifier.align(Alignment.CenterEnd).padding(end = 6.dp).size(102.dp)) {
                    drawChristmasTree(palette)
                }
                if (decoration != null) {
                    ActivityDecoration(decoration, palette, Modifier.align(Alignment.TopEnd).padding(6.dp).size(30.dp))
                }
            } else if (palette != null && decoration != null) {
                ActivityDecoration(
                    decoration = decoration,
                    palette = palette,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp).size(76.dp),
                )
            }
        }
    }
}

@Composable
private fun ActivityDecoration(
    decoration: PublicDataActivityDecoration,
    palette: PublicDataActivityPalette,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = LocalReduceMotion.current
    val christmasMotion = !reduceMotion && palette.theme == PublicDataActivityTheme.CHRISTMAS
    val motion = if (christmasMotion) {
        val transition = rememberInfiniteTransition(label = "activity-decoration")
        val rotation by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(28_000, easing = LinearEasing)),
            label = "activity-decoration-rotation",
        )
        val tilt by transition.animateFloat(
            initialValue = -4f,
            targetValue = 4f,
            animationSpec = infiniteRepeatable(tween(3_600), RepeatMode.Reverse),
            label = "activity-decoration-tilt",
        )
        rotation to tilt
    } else {
        0f to 0f
    }
    val rotation = if (decoration == PublicDataActivityDecoration.SNOWFLAKE) motion.first else 0f
    val tilt = if (decoration == PublicDataActivityDecoration.PINE_BRANCH) motion.second else 0f
    Canvas(
        modifier = modifier
            .clearAndSetSemantics {}
            .clip(RoundedCornerShape(18.dp))
            .graphicsLayer {
                rotationZ = if (decoration == PublicDataActivityDecoration.SNOWFLAKE) rotation else tilt
                transformOrigin = TransformOrigin(0.72f, 0.28f)
            },
    ) {
        when (decoration) {
            PublicDataActivityDecoration.SNOWFLAKE -> drawSnowflake(palette.decoration, palette.decorationSecondary)
            PublicDataActivityDecoration.PINE_BRANCH -> drawPineBranch(palette.decoration, palette.decorationSecondary)
            PublicDataActivityDecoration.SNOW_MOUNTAIN -> drawSnowMountain(palette.decoration, palette.decorationSecondary)
            PublicDataActivityDecoration.ICE_PATTERN -> drawIcePattern(palette.decoration, palette.decorationSecondary)
        }
    }
}

private fun DrawScope.drawSnowflake(primary: Color, secondary: Color) {
    val c = Offset(size.width * 0.62f, size.height * 0.42f)
    val radius = size.minDimension * 0.34f
    val stroke = size.minDimension * 0.045f
    for (index in 0 until 6) {
        val angle = index * PI / 3.0 - PI / 2.0
        val dx = cos(angle).toFloat()
        val dy = sin(angle).toFloat()
        drawLine(primary, c, Offset(c.x + dx * radius, c.y + dy * radius), stroke, StrokeCap.Round)
        val branchStart = Offset(c.x + dx * radius * 0.58f, c.y + dy * radius * 0.58f)
        for (side in listOf(-1.0, 1.0)) {
            val branchAngle = angle + side * PI / 3.2
            val length = radius * 0.27f
            drawLine(
                secondary,
                branchStart,
                Offset(branchStart.x + cos(branchAngle).toFloat() * length, branchStart.y + sin(branchAngle).toFloat() * length),
                stroke * 0.75f,
                StrokeCap.Round,
            )
        }
    }
    drawCircle(secondary, radius * 0.12f, c)
}

private fun DrawScope.drawPineBranch(primary: Color, secondary: Color) {
    val stroke = size.minDimension * 0.05f
    val path = Path().apply {
        moveTo(size.width * 0.2f, size.height * 0.78f)
        cubicTo(size.width * 0.32f, size.height * 0.55f, size.width * 0.52f, size.height * 0.42f, size.width * 0.82f, size.height * 0.3f)
    }
    drawPath(path, primary, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    for (index in 0 until 7) {
        val t = 0.12f + index * 0.11f
        val base = Offset(
            size.width * (0.2f + 0.61f * t),
            size.height * (0.78f - 0.48f * t * t - 0.06f * t),
        )
        val needleLength = size.minDimension * (0.14f + 0.03f * (index % 3))
        val angleUp = -PI / 3.2
        val angleDown = -PI / 6.2
        drawLine(
            secondary,
            base,
            Offset(base.x + cos(angleUp).toFloat() * needleLength, base.y + sin(angleUp).toFloat() * needleLength),
            stroke * 0.72f,
            StrokeCap.Round,
        )
        drawLine(
            secondary.copy(alpha = 0.82f),
            base,
            Offset(base.x + cos(angleDown).toFloat() * needleLength * 0.85f, base.y + sin(angleDown).toFloat() * needleLength * 0.85f),
            stroke * 0.72f,
            StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawSnowMountain(primary: Color, secondary: Color) {
    val w = size.width
    val h = size.height
    val back = Path().apply {
        moveTo(w * 0.08f, h * 0.80f)
        lineTo(w * 0.34f, h * 0.38f)
        lineTo(w * 0.48f, h * 0.58f)
        lineTo(w * 0.64f, h * 0.30f)
        lineTo(w * 0.92f, h * 0.80f)
        close()
    }
    drawPath(back, primary.copy(alpha = 0.18f))
    val front = Path().apply {
        moveTo(w * 0.16f, h * 0.82f)
        lineTo(w * 0.46f, h * 0.50f)
        lineTo(w * 0.57f, h * 0.66f)
        lineTo(w * 0.72f, h * 0.46f)
        lineTo(w * 0.96f, h * 0.82f)
        close()
    }
    drawPath(front, primary.copy(alpha = 0.30f))
    // 雪线与山脊保持静态，不添加节庆动效。
    val stroke = size.minDimension * 0.04f
    drawPath(
        Path().apply {
            moveTo(w * 0.16f, h * 0.82f)
            lineTo(w * 0.46f, h * 0.50f)
            lineTo(w * 0.57f, h * 0.66f)
            lineTo(w * 0.72f, h * 0.46f)
            lineTo(w * 0.96f, h * 0.82f)
        },
        primary,
        style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(
        Path().apply {
            moveTo(w * 0.38f, h * 0.61f)
            lineTo(w * 0.46f, h * 0.55f)
            lineTo(w * 0.50f, h * 0.60f)
            lineTo(w * 0.54f, h * 0.57f)
        },
        secondary,
        style = Stroke(stroke * 0.72f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawLine(primary.copy(alpha = 0.55f), Offset(w * 0.10f, h * 0.84f), Offset(w * 0.92f, h * 0.84f), stroke * 0.6f, StrokeCap.Round)
}

private fun DrawScope.drawIcePattern(primary: Color, secondary: Color) {
    val c = Offset(size.width * 0.62f, size.height * 0.44f)
    val radius = size.minDimension * 0.33f
    val stroke = size.minDimension * 0.04f
    val points = (0 until 6).map { index ->
        val angle = index * PI / 3.0 - PI / 2.0
        Offset(c.x + cos(angle).toFloat() * radius, c.y + sin(angle).toFloat() * radius)
    }
    for (index in points.indices) {
        drawLine(primary, points[index], points[(index + 1) % points.size], stroke, StrokeCap.Round)
        drawLine(primary.copy(alpha = 0.72f), c, points[index], stroke * 0.72f, StrokeCap.Round)
    }
    val inner = points.map { point ->
        Offset(c.x + (point.x - c.x) * 0.52f, c.y + (point.y - c.y) * 0.52f)
    }
    for (index in inner.indices) {
        drawLine(secondary, inner[index], inner[(index + 1) % inner.size], stroke * 0.66f, StrokeCap.Round)
    }
    drawCircle(secondary, radius * 0.1f, c)
}

private fun DrawScope.drawChristmasTree(palette: PublicDataActivityPalette) {
    val unit = size.minDimension / 100f
    fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
    val gold = palette.cardAccent
    val berry = palette.decorationSecondary
    val snow = palette.onCardContainer
    repeat(17) { i ->
        drawCircle(snow.copy(alpha = 0.72f), unit * (0.6f + i % 3 * 0.4f),
            point(5f + i * 37 % 90, 4f + i * 23 % 82))
    }
    drawLine(gold, point(50f, 75f), point(50f, 91f), 7 * unit)
    for (level in 2 downTo 0) {
        val y = 15f + level * 15
        val span = 18f + level * 7
        val branch = Path().apply {
            moveTo(50 * unit, y * unit)
            lineTo((50 + span) * unit, (y + 32) * unit)
            quadraticTo(50 * unit, (y + 41) * unit, (50 - span) * unit, (y + 32) * unit)
            close()
        }
        drawPath(branch, palette.decoration.copy(alpha = 0.6f + (2 - level) * 0.2f))
        for (i in -2..2) {
            drawCircle(if ((i + level) % 2 == 0) berry else gold, 2.6f * unit,
                point(50 + i * span * 0.32f, y + 28 - i * i))
        }
    }
    val star = Path()
    repeat(10) { i ->
        val angle = (i * 36 - 90) * PI / 180
        val r = if (i % 2 == 0) 10f else 4.5f
        val p = point(50 + r * cos(angle).toFloat(), 13 + r * sin(angle).toFloat())
        if (i == 0) star.moveTo(p.x, p.y) else star.lineTo(p.x, p.y)
    }
    star.close()
    drawPath(star, gold)
    for (x in listOf(23f, 71f)) {
        drawRect(berry, point(x - 10, 78f), androidx.compose.ui.geometry.Size(20 * unit, 16 * unit))
        drawLine(gold, point(x, 78f), point(x, 94f), 3 * unit)
        drawLine(gold, point(x - 10, 83f), point(x + 10, 83f), 2 * unit)
    }
}
