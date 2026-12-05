package team.bjtuss.bjtuselfservice.shared.feature.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.graphics.shapes.Morph
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetShapeFamily
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberContentMotion

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExpressiveShapeMark(
    family: MonetShapeFamily,
    selected: Boolean,
    color: Color,
    onColor: Color,
    modifier: Modifier = Modifier,
    showCheck: Boolean = true,
) {
    val motion = rememberContentMotion()
    val target = if (selected) 1f else 0f
    val progress = if (motion.reduced) target else {
        val value by animateFloatAsState(target, motion.scheme.fastSpatialSpec(), label = "paper shape")
        value.coerceIn(0f, 1f)
    }
    val ink by animateColorAsState(color, motion.scheme.fastEffectsSpec(), label = "paper color")
    val morph = remember(family) {
        Morph(MaterialShapes.Circle, when (family) {
            MonetShapeFamily.COOKIE -> MaterialShapes.Cookie4Sided
            MonetShapeFamily.CLOVER -> MaterialShapes.Clover4Leaf
            MonetShapeFamily.SUNNY -> MaterialShapes.Sunny
            MonetShapeFamily.BURST -> MaterialShapes.SoftBurst
            MonetShapeFamily.FLOWER -> MaterialShapes.Flower
        })
    }
    val path = remember { Path() }
    val check = remember { Path() }
    Canvas(modifier) {
        val edge = size.minDimension
        scale(edge, edge, pivot = Offset.Zero) {
            drawPath(morph.toPath(progress, path), ink)
        }
        if (showCheck && progress > 0f) {
            check.rewind()
            check.moveTo(size.width * 0.31f, size.height * 0.51f)
            check.lineTo(size.width * 0.45f, size.height * 0.64f)
            check.lineTo(size.width * 0.69f, size.height * 0.38f)
            drawPath(
                check, onColor, alpha = progress,
                style = Stroke(edge * 0.069f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}
