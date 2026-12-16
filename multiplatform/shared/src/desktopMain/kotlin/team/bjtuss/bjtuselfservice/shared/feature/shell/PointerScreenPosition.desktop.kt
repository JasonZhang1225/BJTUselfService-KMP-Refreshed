package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent

internal actual fun pointerScreenPosition(event: PointerEvent): Offset? =
    event.awtEventOrNull?.locationOnScreen?.let { Offset(it.x.toFloat(), it.y.toFloat()) }
