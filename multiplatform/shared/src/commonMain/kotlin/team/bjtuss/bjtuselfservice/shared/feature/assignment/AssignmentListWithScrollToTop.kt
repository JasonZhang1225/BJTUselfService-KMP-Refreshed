package team.bjtuss.bjtuselfservice.shared.feature.assignment

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.feature.shell.FrostedChromeRole
import team.bjtuss.bjtuselfservice.shared.feature.shell.FrostedChromeSurface
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance

/** Keep the saved position on entry. Only a filter, sort or search change starts a new list. */
@Composable
internal fun ResetAssignmentScrollOnFilterChange(state: LazyListState, vararg filters: Any?) {
    val currentFilters = filters.toList()
    val previousFilters = remember(state) { mutableStateOf(currentFilters) }
    LaunchedEffect(state, currentFilters) {
        if (previousFilters.value != currentFilters) {
            state.scrollToItem(0)
            previousFilters.value = currentFilters
        }
    }
}

/** The overlay belongs to the list pane, including in a list/detail layout. */
@Composable
internal fun AssignmentListWithScrollToTop(
    state: LazyListState,
    modifier: Modifier = Modifier,
    bottomAction: (@Composable (Modifier) -> Unit)? = null,
    content: @Composable (Modifier, Dp) -> Unit,
) {
    val visible by remember(state) {
        derivedStateOf {
            // Foundation estimates distance for variable-height lazy items. Compare with
            // the actual viewport so the threshold follows rotation and window resizing.
            val indicator = state.scrollIndicatorState
            state.canScrollBackward && indicator != null &&
                indicator.viewportSize > 0 && indicator.scrollOffset > indicator.viewportSize
        }
    }
    val scope = rememberCoroutineScope()
    val reduceMotion = LocalReduceMotion.current
    val bottomClearance = LocalBottomBarClearance.current
    val undo = LocalAssignmentCompletionStore.current?.undo?.collectAsState()?.value
    // The existing undo capsule is drawn by the shell above this page. Leave room
    // for its touch target and scaled text while it is on screen.
    val density = LocalDensity.current
    val undoClearance = if (undo != null) 64.dp * maxOf(1f, density.fontScale) else 0.dp
    val actionBottomGap = 10.dp
    var actionHeight by remember { mutableStateOf(0.dp) }
    val actionClearance = if (bottomAction != null) actionHeight + actionBottomGap else 0.dp
    val overlayOffset = undoClearance + actionClearance
    Box(modifier) {
        // Reserve space at the end of the content, keeping the scrolling viewport
        // full height so it continues behind the system bars.
        content(Modifier.fillMaxSize(), 48.dp + overlayOffset)
        if (bottomAction != null) {
            bottomAction(
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = bottomClearance + undoClearance + actionBottomGap)
                    .onSizeChanged { actionHeight = with(density) { it.height.toDp() } },
            )
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 12.dp + bottomClearance + overlayOffset),
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
        ) {
            AssignmentScrollToTopButton(
                modifier = Modifier.size(48.dp),
                onClick = {
                    scope.launch {
                        if (reduceMotion) state.scrollToItem(0) else state.animateScrollToItem(0)
                    }
                },
            )
        }
    }
}

@Composable
internal expect fun AssignmentScrollToTopButton(modifier: Modifier, onClick: () -> Unit)

@Composable
internal fun DefaultAssignmentScrollToTopButton(modifier: Modifier, onClick: () -> Unit) {
    val arrowColor = MaterialTheme.colorScheme.onPrimaryContainer
    val interaction = remember { MutableInteractionSource() }
    // 触区固定 48.dp：点击与无障碍语义挂在外层，材质层只负责视觉与按压弹性。
    Box(
        modifier.size(48.dp)
            .clickable(
                role = Role.Button,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .semantics { contentDescription = "回到顶部" },
        contentAlignment = Alignment.Center,
    ) {
        // Android / 桌面走集中封装的类液态玻璃圆钮；iOS 原生回顶按钮不经过这里。
        FrostedChromeSurface(
            role = FrostedChromeRole.CIRCLE_BUTTON,
            modifier = Modifier.size(36.dp),
            interactionSource = interaction,
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(22.dp)) {
                    val tip = Offset(size.width * 0.5f, size.height * 0.2f)
                    val stroke = 2.dp.toPx()
                    drawLine(arrowColor, Offset(size.width * 0.5f, size.height * 0.8f), tip,
                        strokeWidth = stroke, cap = StrokeCap.Round)
                    drawLine(arrowColor, Offset(size.width * 0.2f, size.height * 0.5f), tip,
                        strokeWidth = stroke, cap = StrokeCap.Round)
                    drawLine(arrowColor, Offset(size.width * 0.8f, size.height * 0.5f), tip,
                        strokeWidth = stroke, cap = StrokeCap.Round)
                }
            }
        }
    }
}
