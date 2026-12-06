package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import team.bjtuss.bjtuselfservice.shared.solidChromeRequested
import team.bjtuss.bjtuselfservice.shared.system.rememberPlatformIncreasedContrast

internal val LocalChromeBackdrop = staticCompositionLocalOf<CompactDockBackdrop?> { null }

internal class CompactDockBackdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
    private var rawRevision = 0L
    var revision by mutableLongStateOf(0L)
        private set

    fun notifyRecorded() {
        rawRevision += 1L
        revision = rawRevision
    }
}

@Composable
internal fun rememberCompactDockBackdrop(enabled: Boolean = true): CompactDockBackdrop? {
    if (!enabled || frostedChromeIsSolid(solidChromeRequested(), rememberPlatformIncreasedContrast())) {
        return null
    }
    val layer = rememberGraphicsLayer()
    return remember(layer) { CompactDockBackdrop(layer) }
}

/** Keep the live page in a GPU layer so the glass dock and lifted lens can refract it. */
internal fun Modifier.captureCompactDockBackdrop(backdrop: CompactDockBackdrop?): Modifier {
    if (backdrop == null) return this
    return onGloballyPositioned { backdrop.origin = it.positionInRoot() }
        .drawWithContent {
            backdrop.layer.record { this@drawWithContent.drawContent() }
            backdrop.notifyRecorded()
            drawLayer(backdrop.layer)
        }
}
