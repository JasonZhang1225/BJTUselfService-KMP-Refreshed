package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.withoutVisualEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp

@Composable
internal fun TopScrollLazyColumn(
    state: LazyListState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: LazyListScope.() -> Unit,
) {
    val nativeReporter = LocalNativeScrollControllerReporter.current
    val nativeTranslation = remember(state) { mutableFloatStateOf(0f) }
    val translateNativeScroll = remember(state) { { px: Float -> nativeTranslation.floatValue = px } }
    val consumeNativeScroll = remember(state) { { delta: Float -> state.dispatchRawDelta(delta) } }
    if (nativeReporter != null) {
        val controller = NativeScrollController(-1f, state.canScrollBackward, state.canScrollForward, consumeNativeScroll,
            remember(state) { { state.requestScrollToItem(0) } }, translateNativeScroll)
        SideEffect { nativeReporter(controller) }
        DisposableEffect(nativeReporter, state) { onDispose { nativeReporter(null) } }
    }
    val topClearance = LocalTopBarClearance.current
    var previousClearance by remember { mutableStateOf(topClearance) }
    if (previousClearance != topClearance) {
        val wasAtTop = state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0
        SideEffect {
            // A newly measured or rotated bar changes content padding. LazyColumn
            // otherwise preserves the old physical anchor and hides the first item
            // behind the bar even when the user has never scrolled.
            if (wasAtTop) state.requestScrollToItem(0)
            previousClearance = topClearance
        }
    }
    VisualTopScrollContainer(
        modifier = modifier.graphicsLayer { translationY = if (nativeReporter != null) nativeTranslation.floatValue else 0f },
        logicalOffset = {
            if (state.firstVisibleItemIndex > 0) Float.MAX_VALUE
            else state.firstVisibleItemScrollOffset.toFloat()
        },
    ) { viewportModifier, effect ->
        CompositionLocalProvider(LocalNativeScrollControllerReporter provides null) {
            LazyColumn(
                state = state,
                modifier = viewportModifier,
                contentPadding = contentPadding,
                verticalArrangement = verticalArrangement,
                horizontalAlignment = horizontalAlignment,
                overscrollEffect = effect,
                userScrollEnabled = nativeReporter == null,
                content = content,
            )
        }
    }
}

/**
 * [TopScrollLazyColumn] 的网格同款：应用页自由排序需要按条目 key 复用卡片，
 * 同时保留壳层顶栏浓度上报、iOS 原生滚动桥接和顶部栏净空重置逻辑。
 */
@Composable
internal fun TopScrollLazyVerticalGrid(
    columns: GridCells,
    state: LazyGridState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    content: LazyGridScope.() -> Unit,
) {
    val nativeReporter = LocalNativeScrollControllerReporter.current
    val nativeTranslation = remember(state) { mutableFloatStateOf(0f) }
    val translateNativeScroll = remember(state) { { px: Float -> nativeTranslation.floatValue = px } }
    val consumeNativeScroll = remember(state) { { delta: Float -> state.dispatchRawDelta(delta) } }
    if (nativeReporter != null) {
        val controller = NativeScrollController(-1f, state.canScrollBackward, state.canScrollForward, consumeNativeScroll,
            remember(state) { { state.requestScrollToItem(0) } }, translateNativeScroll)
        SideEffect { nativeReporter(controller) }
        DisposableEffect(nativeReporter, state) { onDispose { nativeReporter(null) } }
    }
    val topClearance = LocalTopBarClearance.current
    var previousClearance by remember { mutableStateOf(topClearance) }
    if (previousClearance != topClearance) {
        val wasAtTop = state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0
        SideEffect {
            if (wasAtTop) state.requestScrollToItem(0)
            previousClearance = topClearance
        }
    }
    VisualTopScrollContainer(
        modifier = modifier.graphicsLayer { translationY = if (nativeReporter != null) nativeTranslation.floatValue else 0f },
        logicalOffset = {
            if (state.firstVisibleItemIndex > 0) Float.MAX_VALUE
            else state.firstVisibleItemScrollOffset.toFloat()
        },
    ) { viewportModifier, effect ->
        CompositionLocalProvider(LocalNativeScrollControllerReporter provides null) {
            LazyVerticalGrid(
                columns = columns,
                state = state,
                modifier = viewportModifier,
                contentPadding = contentPadding,
                verticalArrangement = verticalArrangement,
                horizontalArrangement = horizontalArrangement,
                overscrollEffect = effect,
                userScrollEnabled = nativeReporter == null,
                content = content,
            )
        }
    }
}

@Composable
internal fun TopScrollColumn(
    state: ScrollState,
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    enabled: Boolean = true,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val nativeReporter = LocalNativeScrollControllerReporter.current.takeIf { enabled }
    val nativeTranslation = remember(state) { mutableFloatStateOf(0f) }
    val translateNativeScroll = remember(state) { { px: Float -> nativeTranslation.floatValue = px } }
    val consumeNativeScroll = remember(state) { { delta: Float -> state.dispatchRawDelta(delta) } }
    if (nativeReporter != null) {
        val range = state.maxValue.takeUnless { it == Int.MAX_VALUE }?.toFloat() ?: -1f
        val controller = NativeScrollController(range, state.canScrollBackward, state.canScrollForward, consumeNativeScroll,
            remember(state) { { state.dispatchRawDelta(-state.value.toFloat()); Unit } }, translateNativeScroll)
        SideEffect { nativeReporter(controller) }
        DisposableEffect(nativeReporter, state) { onDispose { nativeReporter(null) } }
    }
    VisualTopScrollContainer(
        modifier.graphicsLayer { translationY = if (nativeReporter != null) nativeTranslation.floatValue else 0f },
        { state.value.toFloat() }, enabled,
    ) { viewportModifier, effect ->
        CompositionLocalProvider(LocalNativeScrollControllerReporter provides null) {
            Column(
                // enabled 只控制是否向壳层上报顶栏浓度；内嵌（宽屏详情窗格）时仍须响应滚轮/触控板，
                // 与 TopScrollLazyColumn 的 userScrollEnabled 一致，只在原生代理接管时关闭。
                modifier = viewportModifier.verticalScroll(state, enabled = nativeReporter == null, overscrollEffect = effect).then(contentModifier).padding(contentPadding),
                verticalArrangement = verticalArrangement,
                horizontalAlignment = horizontalAlignment,
                content = content,
            )
        }
    }
}

/** Render the native elastic effect once, outside the measured scrolling content. */
@Composable
private fun VisualTopScrollContainer(
    modifier: Modifier,
    logicalOffset: () -> Float,
    enabled: Boolean = true,
    content: @Composable (Modifier, OverscrollEffect?) -> Unit,
) {
    val effect = if (LocalNativeScrollControllerReporter.current == null) rememberOverscrollEffect() else null
    val report = LocalReportTopScroll.current.takeIf { enabled }
    val currentOffset by rememberUpdatedState(logicalOffset)
    val wrapsOverscroll = enabled && LocalTopBarClearance.current > 0.dp
    var viewportTop by remember { mutableStateOf<Float?>(null) }
    var contentTop by remember { mutableStateOf<Float?>(null) }
    if (report != null) {
        LaunchedEffect(report, wrapsOverscroll) {
            snapshotFlow {
                resolveVisualTopScrollOffset(
                    currentOffset(),
                    viewportTop.takeIf { wrapsOverscroll },
                    contentTop.takeIf { wrapsOverscroll },
                )
            }.collect { report(it) }
        }
    }
    if (wrapsOverscroll) {
        // Preserve the viewport layout and overscroll layer even when no host reads offsets.
        val viewport = if (report != null) modifier.onGloballyPositioned { viewportTop = it.positionInRoot().y } else modifier
        val scrollContent = Modifier.fillMaxSize().overscroll(effect)
        val measuredContent = if (report != null) {
            scrollContent.onGloballyPositioned { contentTop = it.positionInRoot().y }
        } else scrollContent
        Box(viewport) {
            content(measuredContent, effect?.withoutVisualEffect())
        }
    } else {
        content(modifier, effect)
    }
}
