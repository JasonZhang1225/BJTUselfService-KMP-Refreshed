package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.LocalReduceTransparency
import team.bjtuss.bjtuselfservice.shared.system.rememberPlatformIncreasedContrast

internal class CompactDockBackdrop(val layer: GraphicsLayer) {
    val lift = Animatable(0f)
    val isActive by derivedStateOf { lift.value > 0f }
    var origin by mutableStateOf(Offset.Zero)
}

@Composable
internal fun rememberCompactDockBackdrop(enabled: Boolean = true): CompactDockBackdrop? {
    if (!enabled || LocalReduceMotion.current ||
        frostedChromeIsSolid(LocalReduceTransparency.current, rememberPlatformIncreasedContrast())
    ) return null

    val layer = rememberGraphicsLayer()
    return remember(layer) { CompactDockBackdrop(layer) }
}

/** Keep the live page in a GPU layer while a lifted lens needs to sample it. */
internal fun Modifier.captureCompactDockBackdrop(backdrop: CompactDockBackdrop?): Modifier {
    if (backdrop == null) return this
    return onGloballyPositioned { backdrop.origin = it.positionInRoot() }
        .drawWithContent {
            if (backdrop.isActive) {
                backdrop.layer.record { this@drawWithContent.drawContent() }
                drawLayer(backdrop.layer)
            } else {
                drawContent()
            }
        }
}
