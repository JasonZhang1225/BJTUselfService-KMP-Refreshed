package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.Canvas
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.min

private data class GlyphVertex(val x: Float, val y: Float, val radius: Float = 0f)

private fun DrawScope.glyphStrokeWidth(): Float = 1.8f * (size.minDimension / 24f)

private fun buildPolylinePath(
    vertices: List<GlyphVertex>,
    scale: Float,
    closed: Boolean = false,
): Path {
    val path = Path()
    val count = vertices.size
    if (count == 0) return path
    if (count == 1) {
        path.moveTo(vertices[0].x * scale, vertices[0].y * scale)
        return path
    }
    fun corner(index: Int): Pair<Offset, Offset> {
        val v = vertices[index]
        val prev = vertices[(index - 1 + count) % count]
        val next = vertices[(index + 1) % count]
        val dxPrev = prev.x - v.x
        val dyPrev = prev.y - v.y
        val dxNext = next.x - v.x
        val dyNext = next.y - v.y
        val dPrev = hypot(dxPrev, dyPrev).coerceAtLeast(1e-4f)
        val dNext = hypot(dxNext, dyNext).coerceAtLeast(1e-4f)
        val rPrev = min(v.radius, dPrev * 0.5f)
        val rNext = min(v.radius, dNext * 0.5f)
        val enter = Offset((v.x + dxPrev / dPrev * rPrev) * scale, (v.y + dyPrev / dPrev * rPrev) * scale)
        val exit = Offset((v.x + dxNext / dNext * rNext) * scale, (v.y + dyNext / dNext * rNext) * scale)
        return enter to exit
    }
    val start = if (closed) corner(0).second else Offset(vertices[0].x * scale, vertices[0].y * scale)
    path.moveTo(start.x, start.y)
    val last = if (closed) count else count - 1
    for (i in 1..last) {
        val idx = i % count
        val vertex = vertices[idx]
        if (!closed && i == count - 1) {
            path.lineTo(vertex.x * scale, vertex.y * scale)
            break
        }
        val (enter, exit) = corner(idx)
        path.lineTo(enter.x, enter.y)
        path.quadraticTo(vertex.x * scale, vertex.y * scale, exit.x, exit.y)
    }
    if (closed) path.close()
    return path
}

/** FlClash `AppGlyphs.refresh`. */
@Composable
internal fun FlClashRefreshIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val stroke = Stroke(width = glyphStrokeWidth(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val r = 7.78f * scale
        val c = Offset(12f * scale, 12f * scale)
        drawArc(
            color = tint,
            startAngle = (0.19 * 180.0).toFloat(),
            sweepAngle = (1.666 * 180.0).toFloat(),
            useCenter = false,
            topLeft = Offset(c.x - r, c.y - r),
            size = Size(r * 2f, r * 2f),
            style = stroke,
        )
        drawPath(
            path = buildPolylinePath(
                listOf(GlyphVertex(19f, 5f), GlyphVertex(19f, 8.6f, 0.4f), GlyphVertex(15.4f, 8.6f)),
                scale,
            ),
            color = tint,
            style = stroke,
        )
    }
}

/** FlClash `AppGlyphs.add`. */
@Composable
internal fun FlClashAddIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val sw = glyphStrokeWidth()
        drawLine(tint, Offset(12f * scale, 5f * scale), Offset(12f * scale, 19f * scale), sw, StrokeCap.Round)
        drawLine(tint, Offset(5f * scale, 12f * scale), Offset(19f * scale, 12f * scale), sw, StrokeCap.Round)
    }
}

/** FlClash `Glyphs.more` (vertical three dots). */
@Composable
internal fun FlClashMoreIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val r = 1.65f * scale
        drawCircle(tint, r, Offset(12f * scale, 4.2f * scale))
        drawCircle(tint, r, Offset(12f * scale, 12f * scale))
        drawCircle(tint, r, Offset(12f * scale, 19.8f * scale))
    }
}

/** FlClash `Glyphs.search`. */
@Composable
internal fun FlClashSearchIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val sw = glyphStrokeWidth()
        drawCircle(
            color = tint,
            radius = 6.9f * scale,
            center = Offset(10.3f * scale, 10.3f * scale),
            style = Stroke(width = sw, cap = StrokeCap.Round),
        )
        drawLine(
            color = tint,
            start = Offset(15.18f * scale, 15.18f * scale),
            end = Offset(20.6f * scale, 20.6f * scale),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
    }
}

/** FlClash `AppGlyphs.compose`. */
@Composable
internal fun FlClashComposeIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val sw = glyphStrokeWidth()
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(
            path = buildPolylinePath(
                listOf(
                    GlyphVertex(9.4f, 6.2f),
                    GlyphVertex(4f, 6.2f, 2.5f),
                    GlyphVertex(4f, 20.2f, 2.5f),
                    GlyphVertex(18f, 20.2f, 2.5f),
                    GlyphVertex(18f, 14.8f),
                ),
                scale,
            ),
            color = tint,
            style = stroke,
        )
        drawPath(
            path = buildPolylinePath(
                listOf(
                    GlyphVertex(9f, 15.2f, 1f),
                    GlyphVertex(13.75f, 13.95f, 1f),
                    GlyphVertex(20.75f, 6.95f, 1.5f),
                    GlyphVertex(17.25f, 3.45f, 1.5f),
                    GlyphVertex(10.25f, 10.45f, 1f),
                ),
                scale,
                closed = true,
            ),
            color = tint,
            style = stroke,
        )
        drawLine(
            color = tint,
            start = Offset(13.75f * scale, 6.95f * scale),
            end = Offset(17.25f * scale, 10.45f * scale),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
    }
}

/** FlClash `AppGlyphs.export`. */
@Composable
internal fun FlClashExportIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val sw = glyphStrokeWidth()
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(
            path = buildPolylinePath(
                listOf(
                    GlyphVertex(8.4f, 10.5f),
                    GlyphVertex(5f, 10.5f, 1.5f),
                    GlyphVertex(5f, 21f, 2.8f),
                    GlyphVertex(19f, 21f, 2.8f),
                    GlyphVertex(19f, 10.5f, 1.5f),
                    GlyphVertex(15.6f, 10.5f),
                ),
                scale,
            ),
            color = tint,
            style = stroke,
        )
        drawLine(tint, Offset(12f * scale, 15.6f * scale), Offset(12f * scale, 3f * scale), sw, StrokeCap.Round)
        drawPath(
            path = buildPolylinePath(
                listOf(GlyphVertex(8.2f, 6.8f), GlyphVertex(12f, 3f, 0.4f), GlyphVertex(15.8f, 6.8f)),
                scale,
            ),
            color = tint,
            style = stroke,
        )
    }
}

/** Calendar-add glyph on the 24x24 FlClash grid matching 1.8 stroke weight. */
@Composable
internal fun FlClashCalendarAddIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val sw = glyphStrokeWidth()
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Outer open calendar body leaving bottom-right open for `+`
        drawPath(
            path = buildPolylinePath(
                listOf(
                    GlyphVertex(11.5f, 20f),
                    GlyphVertex(4f, 20f, 2.5f),
                    GlyphVertex(4f, 5.5f, 2.5f),
                    GlyphVertex(19f, 5.5f, 2.5f),
                    GlyphVertex(19f, 12f),
                ),
                scale,
            ),
            color = tint,
            style = stroke,
        )
        // Calendar top divider & rings
        drawLine(tint, Offset(4f * scale, 9.5f * scale), Offset(19f * scale, 9.5f * scale), sw, StrokeCap.Round)
        drawLine(tint, Offset(8f * scale, 3.3f * scale), Offset(8f * scale, 6.5f * scale), sw, StrokeCap.Round)
        drawLine(tint, Offset(15f * scale, 3.3f * scale), Offset(15f * scale, 6.5f * scale), sw, StrokeCap.Round)
        // Bottom-right plus badge
        drawLine(tint, Offset(17.5f * scale, 14.5f * scale), Offset(17.5f * scale, 20.5f * scale), sw, StrokeCap.Round)
        drawLine(tint, Offset(14.5f * scale, 17.5f * scale), Offset(20.5f * scale, 17.5f * scale), sw, StrokeCap.Round)
    }
}

/** FlClash `Glyphs.chevronBack`. */
@Composable
internal fun FlClashChevronBackIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val stroke = Stroke(width = glyphStrokeWidth(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(
            path = buildPolylinePath(
                listOf(GlyphVertex(15.25f, 5.5f), GlyphVertex(8.75f, 12f, 0.4f), GlyphVertex(15.25f, 18.5f)),
                scale,
            ),
            color = tint,
            style = stroke,
        )
    }
}

/** FlClash `Glyphs.check`. */
@Composable
internal fun FlClashCheckIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val stroke = Stroke(width = glyphStrokeWidth(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(
            path = buildPolylinePath(
                listOf(GlyphVertex(4.8f, 12.5f), GlyphVertex(9.6f, 17.3f), GlyphVertex(19.4f, 6.7f)),
                scale,
            ),
            color = tint,
            style = stroke,
        )
    }
}

/** FlClash `AppGlyphs.checkCircle`. */
@Composable
internal fun FlClashCheckCircleIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val stroke = Stroke(width = glyphStrokeWidth(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(tint, 8.8f * scale, Offset(12f * scale, 12f * scale), style = stroke)
        drawPath(
            path = buildPolylinePath(
                listOf(GlyphVertex(7.59f, 12.3f), GlyphVertex(10.49f, 15.2f), GlyphVertex(16.41f, 8.79f)),
                scale,
            ),
            color = tint,
            style = stroke,
        )
    }
}

/** FlClash `AppGlyphs.warning`. */
@Composable
internal fun FlClashWarningIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val sw = glyphStrokeWidth()
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(
            path = buildPolylinePath(
                listOf(GlyphVertex(12f, 2.2f, 2.8f), GlyphVertex(21.5f, 20.1f, 2.4f), GlyphVertex(2.5f, 20.1f, 2.4f)),
                scale,
                closed = true,
            ),
            color = tint,
            style = stroke,
        )
        drawLine(tint, Offset(12f * scale, 9f * scale), Offset(12f * scale, 12.6f * scale), sw, StrokeCap.Round)
        drawCircle(tint, 1.3f * scale, Offset(12f * scale, 16.3f * scale))
    }
}

/** FlClash `AppGlyphs.info`. */
@Composable
internal fun FlClashInfoIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val sw = glyphStrokeWidth()
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(tint, 8.8f * scale, Offset(12f * scale, 12f * scale), style = stroke)
        drawCircle(tint, 1.3f * scale, Offset(12f * scale, 7.6f * scale))
        drawLine(tint, Offset(12f * scale, 11.6f * scale), Offset(12f * scale, 16.5f * scale), sw, StrokeCap.Round)
    }
}

/** 隐藏图标（带斜线的眼睛），用于应用页卡片隐藏按钮与「已隐藏」菜单项。 */
@Composable
internal fun FlClashHiddenIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val sw = glyphStrokeWidth()
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val eye = Path().apply {
            moveTo(2.6f * scale, 12f * scale)
            cubicTo(5.8f * scale, 5.6f * scale, 18.2f * scale, 5.6f * scale, 21.4f * scale, 12f * scale)
            cubicTo(18.2f * scale, 18.4f * scale, 5.8f * scale, 18.4f * scale, 2.6f * scale, 12f * scale)
            close()
        }
        drawPath(eye, color = tint, style = stroke)
        drawCircle(tint, 2.7f * scale, Offset(12f * scale, 12f * scale), style = stroke)
        drawLine(tint, Offset(4.4f * scale, 4.4f * scale), Offset(19.6f * scale, 19.6f * scale), sw, StrokeCap.Round)
    }
}

/** 编辑图标（铅笔），用于应用页顶栏「编辑」。 */
@Composable
internal fun FlClashEditIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val sw = glyphStrokeWidth()
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(
            path = buildPolylinePath(
                listOf(
                    GlyphVertex(4f, 20f),
                    GlyphVertex(5f, 15.4f),
                    GlyphVertex(15.8f, 4.6f, 1.4f),
                    GlyphVertex(19.4f, 8.2f, 1.4f),
                    GlyphVertex(8.6f, 18.6f),
                ),
                scale,
                closed = true,
            ),
            color = tint,
            style = stroke,
        )
        drawLine(tint, Offset(5f * scale, 15.4f * scale), Offset(8.6f * scale, 18.6f * scale), sw, StrokeCap.Round)
    }
}
