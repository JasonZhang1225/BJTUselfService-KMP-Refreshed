package team.bjtuss.bjtuselfservice.shared.feature.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetShapeFamily

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExpressiveStatusIndicator(
    label: String,
    modifier: Modifier = Modifier,
    progress: (() -> Float)? = null,
    contained: Boolean = false,
) {
    val tagged = modifier.clearAndSetSemantics {
        contentDescription = label
        progressBarRangeInfo = progress?.let { ProgressBarRangeInfo(it().coerceIn(0f, 1f), 0f..1f) }
            ?: ProgressBarRangeInfo.Indeterminate
    }
    val colors = MaterialTheme.colorScheme
    when {
        LocalReduceMotion.current -> {
            val container = if (contained) Modifier.background(colors.primaryContainer, ExpressiveCorners.capsule) else Modifier
            Box(tagged.size(48.dp).then(container), contentAlignment = Alignment.Center) {
                ExpressiveShapeMark(
                    MonetShapeFamily.COOKIE, selected = true,
                    color = if (contained) colors.onPrimaryContainer else colors.primary,
                    onColor = colors.onPrimary, modifier = Modifier.size(22.dp), showCheck = false,
                )
            }
        }
        progress != null && contained -> ContainedLoadingIndicator(progress, tagged)
        progress != null -> LoadingIndicator(progress, tagged)
        contained -> ContainedLoadingIndicator(
            modifier = tagged,
            polygons = listOf(MaterialShapes.Circle, MaterialShapes.Cookie4Sided, MaterialShapes.SoftBurst),
        )
        else -> LoadingIndicator(
            modifier = tagged,
            polygons = listOf(MaterialShapes.Circle, MaterialShapes.Cookie4Sided, MaterialShapes.SoftBurst),
        )
    }
}
