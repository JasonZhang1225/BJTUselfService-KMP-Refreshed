package team.bjtuss.bjtuselfservice.shared.feature.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalReportTopScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalNativeScrollControllerReporter
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollColumn
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard

internal val LocalExpressiveDetailPane = staticCompositionLocalOf { false }

@Composable
internal fun ExpressiveDetailPane(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(ExpressiveCorners.anchor),
        color = MaterialTheme.colorScheme.contentCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        CompositionLocalProvider(
            LocalExpressiveDetailPane provides true,
            LocalNativeScrollControllerReporter provides null,
            LocalReportTopScroll provides null,
        ) {
            Box(Modifier.fillMaxSize(), content = content)
        }
    }
}

@Composable
internal fun ExpressiveDetailScroll(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    TopScrollColumn(
        state = scroll,
        enabled = false,
        modifier = modifier.desktopTouchScroll(scroll),
        contentModifier = Modifier.padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

internal enum class DetailPaneIcon { ASSIGNMENT, COURSE, CLASSROOM, EXAM, GRADE, MAIL, FILE, PLAYBACK }

@Composable
internal fun ExpressiveEmptyStateCard(
    title: String,
    description: String,
    icon: DetailPaneIcon,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
        // The empty pane can still scroll in a short window or at large text sizes.
        val scroll = rememberScrollState()
        TopScrollColumn(
            state = scroll,
            enabled = false,
            modifier = Modifier.desktopTouchScroll(scroll),
            contentModifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EmptyStateMark(icon)
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EmptyStateMark(icon: DetailPaneIcon) {
    val colors = MaterialTheme.colorScheme
    val polygon = when (icon) {
        DetailPaneIcon.COURSE, DetailPaneIcon.EXAM -> MaterialShapes.Clover4Leaf
        DetailPaneIcon.MAIL, DetailPaneIcon.PLAYBACK -> MaterialShapes.SoftBurst
        else -> MaterialShapes.Cookie9Sided
    }
    val paper = polygon.toPath()
    // The mark and its two accents are decorative. The adjacent title supplies the semantics.
    Canvas(Modifier.size(width = 98.dp, height = 80.dp)) {
        val edge = 70.dp.toPx()
        val corner = Offset((size.width - edge) / 2f, (size.height - edge) / 2f)
        translate(corner.x, corner.y) {
            scale(edge, edge, pivot = Offset.Zero) { drawPath(paper, colors.secondaryContainer) }
        }
        drawCircle(colors.primary.copy(alpha = 0.55f), radius = 2.dp.toPx(), center = Offset(size.width * 0.13f, size.height * 0.26f))
        drawCircle(colors.primary.copy(alpha = 0.38f), radius = 2.5.dp.toPx(), center = Offset(size.width * 0.87f, size.height * 0.70f))
        val ink = colors.onSecondaryContainer
        val unit = 1.dp.toPx()
        translate(center.x - 16 * unit, center.y - 16 * unit) {
            scale(unit, unit, pivot = Offset.Zero) {
                fun line(x: Int, y: Int, endX: Int, endY: Int) {
                    drawLine(ink, Offset(x.toFloat(), y.toFloat()), Offset(endX.toFloat(), endY.toFloat()), 2f, StrokeCap.Round)
                }
                fun frame(x: Float, y: Float, width: Float, height: Float) {
                    drawRoundRect(ink, Offset(x, y), Size(width, height), CornerRadius(3f), style = Stroke(2f))
                }
                when (icon) {
                    DetailPaneIcon.COURSE, DetailPaneIcon.EXAM -> {
                        frame(3f, 6f, 26f, 23f)
                        line(3, 13, 29, 13)
                        line(10, 3, 10, 9)
                        line(22, 3, 22, 9)
                        if (icon == DetailPaneIcon.EXAM) {
                            line(11, 21, 15, 24)
                            line(15, 24, 22, 18)
                        } else {
                            line(11, 20, 15, 20)
                            line(19, 20, 23, 20)
                        }
                    }
                    DetailPaneIcon.CLASSROOM -> {
                        frame(6f, 4f, 20f, 24f)
                        line(3, 28, 29, 28)
                        line(12, 10, 20, 10)
                        line(12, 16, 20, 16)
                        line(16, 22, 16, 27)
                    }
                    DetailPaneIcon.GRADE -> {
                        line(5, 26, 27, 26)
                        line(9, 22, 9, 15)
                        line(16, 22, 16, 10)
                        line(23, 22, 23, 5)
                    }
                    DetailPaneIcon.MAIL -> {
                        frame(3f, 7f, 26f, 18f)
                        line(4, 9, 16, 18)
                        line(16, 18, 28, 9)
                    }
                    DetailPaneIcon.PLAYBACK -> {
                        frame(3f, 5f, 26f, 22f)
                        line(13, 11, 13, 21)
                        line(13, 21, 21, 16)
                        line(21, 16, 13, 11)
                    }
                    DetailPaneIcon.ASSIGNMENT, DetailPaneIcon.FILE -> {
                        frame(7f, 3f, 18f, 26f)
                        line(12, 10, 20, 10)
                        line(12, 15, 20, 15)
                        if (icon == DetailPaneIcon.ASSIGNMENT) {
                            line(12, 21, 15, 24)
                            line(15, 24, 21, 19)
                        } else {
                            line(12, 20, 18, 20)
                        }
                    }
                }
            }
        }
    }
}
