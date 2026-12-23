package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.feature.common.expressiveClick
import team.bjtuss.bjtuselfservice.shared.feature.common.expressivePress
import team.bjtuss.bjtuselfservice.shared.feature.home.CampusAccountEntry
import team.bjtuss.bjtuselfservice.shared.feature.home.CampusAccountEntryDialog
import team.bjtuss.bjtuselfservice.shared.feature.physicslab.PhysicsLabModel
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard

@Composable
internal fun MoreWorkspace(
    preferences: AppPreferences,
    onOpenSection: (AppSection) -> Unit,
    modifier: Modifier,
    physicsLabModel: PhysicsLabModel? = null,
    showPhysicsLabTile: Boolean = physicsLabModel != null,
    platformFamily: PlatformFamily = currentPlatform().family,
    onOpenPhysicsDemo: (() -> Unit)? = null,
    onOpenAgentPlugins: (() -> Unit)? = null,
    agentPluginTitle: String = "Agent 和 ChatGPT 插件",
    /** 顶栏「编辑 / 完成」驱动；进入编辑态后卡片可拖拽排序、右上角显示隐藏按钮。 */
    editMode: Boolean = false,
    /**
     * 草稿落盘回调：仅在隐藏动作结束、拖拽松手（顺序确有变化）时调用一次。
     * [orderChanged] 为 false 表示只有隐藏集合变化，保留既有默认/自定义顺序设置。
     */
    onPersistApplications: ((order: List<String>, hidden: Set<String>, orderChanged: Boolean) -> Unit)? = null,
) {
    val topClearance = LocalTopBarClearance.current
    val bottomClearance = LocalBottomBarClearance.current
    var activeAccountEntry by remember { mutableStateOf<CampusAccountEntry?>(null) }
    val tileSpecs = remember(
        preferences,
        showPhysicsLabTile,
        onOpenPhysicsDemo != null,
        onOpenAgentPlugins != null,
        agentPluginTitle,
    ) {
        applicationTiles(
            preferences = preferences,
            showPhysicsLabTile = showPhysicsLabTile,
            includePhysicsDemo = onOpenPhysicsDemo != null,
            includeAgentPlugins = onOpenAgentPlugins != null,
            agentPluginTitle = agentPluginTitle,
        )
    }
    val specById = remember(tileSpecs) { tileSpecs.associateBy { it.id } }
    val availableIds = remember(tileSpecs) { tileSpecs.map { it.id } }
    activeAccountEntry?.let { entry ->
        CampusAccountEntryDialog(
            entry = entry,
            family = platformFamily,
            onDismiss = { activeAccountEntry = null },
        )
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val columns = when {
            maxWidth >= 800.dp -> 4
            maxWidth >= 480.dp -> 3
            else -> 2
        }
        val density = LocalDensity.current
        val haptics = LocalHapticFeedback.current
        val reduceMotion = LocalReduceMotion.current
        val scope = rememberCoroutineScope()
        val gridState = rememberLazyGridState()
        val dragState = remember { ApplicationDragState() }
        val persisted = remember(availableIds, preferences.applicationOrder, preferences.hiddenApplications, columns) {
            ApplicationDraft.from(
                resolveApplicationLayout(
                    availableIds = availableIds,
                    savedOrder = preferences.applicationOrder,
                    savedHidden = preferences.hiddenApplications,
                    columns = columns,
                ),
            )
        }
        var draft by remember { mutableStateOf(persisted) }
        var committedOrder by remember { mutableStateOf(persisted.order) }
        var committedHidden by remember { mutableStateOf(persisted.hidden) }
        var dragStartOrder by remember { mutableStateOf(persisted.order) }
        var dragStartHidden by remember { mutableStateOf(persisted.hidden) }
        var settleJob by remember { mutableStateOf<Job?>(null) }
        val persistApplications by rememberUpdatedState(onPersistApplications)

        // 偏好变化（保存成功、恢复默认、隐藏面板恢复）后把草稿对齐到最新落盘状态。
        // 拖拽进行中不覆盖内存草稿。
        LaunchedEffect(persisted) {
            if (dragState.draggingId == null) {
                draft = persisted
                committedOrder = persisted.order
                committedHidden = persisted.hidden
            }
        }

        fun hideApplication(id: String) {
            // 拖拽进行中不接受隐藏点击（多指同时操作时避免把正在拖的卡片从网格移走）。
            if (dragState.draggingId != null) return
            val updated = draft.hide(id)
            if (updated == draft) return
            draft = updated
            committedOrder = updated.order
            committedHidden = updated.hidden
            persistApplications?.invoke(updated.order, updated.hidden, false)
        }

        // 编辑态被顶栏「完成」关闭时若仍有拖拽未收尾，按取消处理：恢复拖拽前草稿，不落盘。
        LaunchedEffect(editMode) {
            if (!editMode && dragState.draggingId != null) {
                draft = ApplicationDraft(dragStartOrder, dragStartHidden)
                dragState.draggingId = null
                dragState.settlingId = null
                dragState.settlingOffset = Offset.Zero
            }
        }

        fun startApplicationDrag(
            id: String,
            pointerInGrid: Offset,
            downPointerInGrid: Offset,
            tileSize: IntSize,
            slotOriginInGrid: Offset,
        ) {
            if (dragState.draggingId != null) return
            settleJob?.cancel()
            settleJob = null
            dragState.settlingId = null
            dragState.settlingOffset = Offset.Zero
            dragStartOrder = draft.order
            dragStartHidden = draft.hidden
            dragState.grabOffset = downPointerInGrid - slotOriginInGrid
            dragState.pointerInGrid = pointerInGrid
            dragState.tileSize = tileSize
            dragState.draggingId = id
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }

        fun moveApplicationDrag(pointerInGrid: Offset) {
            if (dragState.draggingId == null) return
            dragState.pointerInGrid = pointerInGrid
        }

        fun finishApplicationDrag(commit: Boolean, slotOriginInGrid: Offset) {
            val id = dragState.draggingId ?: return
            val liveTranslation = dragState.pointerInGrid - dragState.grabOffset - slotOriginInGrid
            if (!commit) {
                draft = ApplicationDraft(dragStartOrder, dragStartHidden)
            } else if (draft.order != dragStartOrder) {
                committedOrder = draft.order
                committedHidden = draft.hidden
                persistApplications?.invoke(draft.order, draft.hidden, true)
            }
            dragState.draggingId = null
            if (commit && !reduceMotion && liveTranslation != Offset.Zero) {
                dragState.settlingId = id
                dragState.settlingOffset = liveTranslation
                settleJob?.cancel()
                settleJob = scope.launch {
                    val animation = Animatable(liveTranslation, Offset.VectorConverter)
                    animation.animateTo(
                        targetValue = Offset.Zero,
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = 520f),
                    ) {
                        dragState.settlingOffset = value
                    }
                    dragState.settlingOffset = Offset.Zero
                    if (dragState.settlingId == id) dragState.settlingId = null
                }
            } else {
                dragState.settlingId = null
                dragState.settlingOffset = Offset.Zero
            }
        }

        // 拖拽帧循环：边缘自动平滑滚动 + 越过防抖阈值后换位（只改内存草稿）。
        val activeDragId = dragState.draggingId
        LaunchedEffect(activeDragId) {
            val draggedId = activeDragId ?: return@LaunchedEffect
            val cellWidth = (maxWidth - ApplicationGridPadding * 2 - ApplicationGridSpacing * (columns - 1)) / columns
            val hysteresisPx = with(density) {
                minOf(cellWidth + ApplicationGridSpacing, ApplicationTileHeight + ApplicationGridSpacing).toPx() *
                    ApplicationSwapHysteresisFraction
            }
            val edgeZonePx = with(density) { ApplicationAutoScrollEdgeZone.toPx() }
            val maxVelocityPx = with(density) { ApplicationAutoScrollMaxVelocity.toPx() }
            val topInsetPx = with(density) { topClearance.toPx() }
            val bottomInsetPx = with(density) { bottomClearance.toPx() }
            var lastFrameNanos = withFrameNanos { it }
            while (isActive) {
                val frameNanos = withFrameNanos { it }
                val dtSeconds = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastFrameNanos = frameNanos
                val pointer = dragState.pointerInGrid
                val velocity = applicationAutoScrollVelocity(
                    pointerY = pointer.y,
                    viewportHeight = dragState.gridSize.height.toFloat(),
                    topInset = topInsetPx,
                    bottomInset = bottomInsetPx,
                    edgeZone = edgeZonePx,
                    maxVelocity = maxVelocityPx,
                )
                if (velocity != 0f && dtSeconds > 0f) {
                    gridState.dispatchRawDelta(velocity * dtSeconds)
                }
                val current = draft
                val visible = current.visibleOrder
                val infos = gridState.layoutInfo.visibleItemsInfo
                // 换位后等待网格布局与新顺序对齐，避免用旧槽位把卡片换回去。
                val layoutInSync = infos.isNotEmpty() && infos.all { info ->
                    val key = info.key as? String
                    key != null && visible.getOrNull(info.index) == key
                }
                if (layoutInSync) {
                    val centers = buildMap {
                        infos.forEach { info ->
                            val key = info.key as? String ?: return@forEach
                            put(
                                key,
                                ApplicationDragPoint(
                                    x = info.offset.x + info.size.width / 2f,
                                    y = info.offset.y + info.size.height / 2f,
                                ),
                            )
                        }
                    }
                    val center = ApplicationDragPoint(
                        x = pointer.x - dragState.grabOffset.x + dragState.tileSize.width / 2f,
                        y = pointer.y - dragState.grabOffset.y + dragState.tileSize.height / 2f,
                    )
                    val targetId = applicationSwapTargetId(draggedId, visible, center, centers, hysteresisPx)
                    if (targetId != null) {
                        val targetIndex = visible.indexOf(targetId)
                        val moved = current.moveVisible(draggedId, targetIndex)
                        if (moved.order != current.order) {
                            draft = moved
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                }
            }
        }

        val nativeScrollReporter = LocalNativeScrollControllerReporter.current
        // 编辑态在 iOS 上临时交回 Compose 滚动：UIKit 原生滚动宿主的 pan 手势会取消长按拖拽；
        // 退出编辑态立即恢复原生滚动控制器与玻璃进度上报。
        CompositionLocalProvider(
            LocalNativeScrollControllerReporter provides if (editMode) null else nativeScrollReporter,
        ) {
            TopScrollLazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier
                    .fillMaxSize()
                    .desktopTouchScroll(gridState)
                    .onGloballyPositioned { coordinates ->
                        dragState.gridOriginInRoot = coordinates.positionInRoot()
                        dragState.gridSize = coordinates.size
                    },
                contentPadding = PaddingValues(
                    start = ApplicationGridPadding,
                    end = ApplicationGridPadding,
                    top = ApplicationGridPadding + topClearance,
                    bottom = ApplicationGridPadding + bottomClearance,
                ),
                horizontalArrangement = Arrangement.spacedBy(ApplicationGridSpacing),
                verticalArrangement = Arrangement.spacedBy(ApplicationGridSpacing),
            ) {
                val visibleIds = draft.visibleOrder
                if (visibleIds.isEmpty()) {
                    item(key = "application-grid-empty", span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "已隐藏全部应用，可在右上角「更多」→「已隐藏」中恢复。",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                items(visibleIds, key = { it }) { id ->
                    val spec = specById[id] ?: return@items
                    ApplicationGridTile(
                        spec = spec,
                        editMode = editMode,
                        dragState = dragState,
                        reduceMotion = reduceMotion,
                        onClick = {
                            val section = spec.section
                            when (spec.kind) {
                                ApplicationTileKind.PHYSICS_DEMO -> onOpenPhysicsDemo?.invoke()
                                ApplicationTileKind.AGENT_PLUGINS -> onOpenAgentPlugins?.invoke()
                                ApplicationTileKind.SECTION -> if (section != null) {
                                    if (section.campusEntry != null) activeAccountEntry = section.campusEntry
                                    else onOpenSection(section)
                                }
                            }
                        },
                        onHide = { hideApplication(id) },
                        onStartDrag = { draggedId, pointerInGrid, downPointerInGrid, tileSize, slotOrigin ->
                            startApplicationDrag(draggedId, pointerInGrid, downPointerInGrid, tileSize, slotOrigin)
                        },
                        onDragMove = { pointerInGrid -> moveApplicationDrag(pointerInGrid) },
                        onFinishDrag = { commit, slotOrigin -> finishApplicationDrag(commit, slotOrigin) },
                    )
                }
            }
        }
    }
}

/** 应用页副标题处固定卡高；与既有网格测试对齐。 */
private val ApplicationTileHeight = 104.dp
private val ApplicationGridPadding = 16.dp
private val ApplicationGridSpacing = 12.dp

/** 编辑态卡片右上角隐藏按钮 / 右下角拖拽把手共用触区。 */
private val ApplicationTileControlSize = 40.dp
private val ApplicationTileControlMargin = 4.dp

private const val ApplicationTileTitleMaxFontSize = 17f
private const val ApplicationTileTitleMinFontSize = 12f
private const val ApplicationTileTitleFontStep = 0.25f

private const val ApplicationDragLiftScale = 1.03f
private val ApplicationDragShadow = 14.dp
private val ApplicationAutoScrollEdgeZone = 72.dp
private val ApplicationAutoScrollMaxVelocity = 780.dp

/** 其余卡片让位：轻微欠阻尼弹簧，不过冲过头。 */
private val ApplicationReorderSpring = spring<IntOffset>(
    dampingRatio = 0.82f,
    stiffness = 420f,
    visibilityThreshold = IntOffset.VisibilityThreshold,
)

@Stable
private class ApplicationDragState {
    var draggingId by mutableStateOf<String?>(null)
    var pointerInGrid by mutableStateOf(Offset.Zero)
    var grabOffset by mutableStateOf(Offset.Zero)
    var tileSize by mutableStateOf(IntSize.Zero)
    var settlingId by mutableStateOf<String?>(null)
    var settlingOffset by mutableStateOf(Offset.Zero)
    var gridOriginInRoot by mutableStateOf(Offset.Zero)
    var gridSize by mutableStateOf(IntSize.Zero)
}

@Composable
private fun LazyGridItemScope.ApplicationGridTile(
    spec: ApplicationTileSpec,
    editMode: Boolean,
    dragState: ApplicationDragState,
    reduceMotion: Boolean,
    onClick: () -> Unit,
    onHide: () -> Unit,
    onStartDrag: (String, Offset, Offset, IntSize, Offset) -> Unit,
    onDragMove: (Offset) -> Unit,
    onFinishDrag: (Boolean, Offset) -> Unit,
) {
    val id = spec.id
    var tileCoordinates by remember(id) { mutableStateOf<LayoutCoordinates?>(null) }
    var slotOriginInGrid by remember(id) { mutableStateOf(Offset.Zero) }
    val latestStartDrag by rememberUpdatedState(onStartDrag)
    val latestDragMove by rememberUpdatedState(onDragMove)
    val latestFinishDrag by rememberUpdatedState(onFinishDrag)
    val draggingThis = dragState.draggingId == id
    val settlingThis = dragState.settlingId == id
    val lifted = draggingThis || settlingThis
    val liftedScale = animateFloatAsState(
        targetValue = if (lifted) ApplicationDragLiftScale else 1f,
        animationSpec = if (reduceMotion) snap() else spring(dampingRatio = 0.84f, stiffness = 520f),
        label = "application tile drag lift",
    )
    val cardShape = RoundedCornerShape(ExpressiveCorners.group)
    val dragPointerModifier = if (editMode) {
        Modifier.pointerInput(id) {
            awaitEachGesture {
                val tileSize = size
                val controlExtentPx = (ApplicationTileControlSize + ApplicationTileControlMargin).toPx()
                val down = awaitFirstDown(requireUnconsumed = true)
                val downPosition = down.position
                // 右上角隐藏按钮区域不触发拖拽；点击由子按钮处理。
                if (downPosition.x >= tileSize.width - controlExtentPx && downPosition.y <= controlExtentPx) {
                    return@awaitEachGesture
                }
                val onHandle = downPosition.x >= tileSize.width - controlExtentPx &&
                    downPosition.y >= tileSize.height - controlExtentPx
                val pointerId = down.id
                val startChange = if (down.type == PointerType.Mouse || onHandle) {
                    awaitTouchSlopOrCancellation(pointerId) { change, _ -> change.consume() }
                } else {
                    awaitLongPressOrCancellation(pointerId)?.also { it.consume() }
                }
                if (startChange == null) return@awaitEachGesture
                val coordinates = tileCoordinates ?: return@awaitEachGesture
                val downInGrid = coordinates.localToRoot(downPosition) - dragState.gridOriginInRoot
                val startInGrid = coordinates.localToRoot(startChange.position) - dragState.gridOriginInRoot
                val slotOrigin = slotOriginInGrid
                latestStartDrag(id, startInGrid, downInGrid, tileSize, slotOrigin)
                val completed = drag(pointerId) { change ->
                    val currentCoordinates = tileCoordinates
                    if (currentCoordinates != null) {
                        latestDragMove(currentCoordinates.localToRoot(change.position) - dragState.gridOriginInRoot)
                    }
                    change.consume()
                }
                latestFinishDrag(completed, slotOriginInGrid)
            }
        }
    } else {
        Modifier
    }
    Box(
        modifier = Modifier
            .animateItem(
                fadeInSpec = if (reduceMotion) null else tween(durationMillis = 220),
                placementSpec = if (reduceMotion || draggingThis) null else ApplicationReorderSpring,
                fadeOutSpec = if (reduceMotion) null else tween(durationMillis = 180, easing = FastOutLinearInEasing),
            )
            .zIndex(if (lifted) 2f else 0f)
            .onGloballyPositioned { coordinates ->
                tileCoordinates = coordinates
                slotOriginInGrid = coordinates.positionInRoot() - dragState.gridOriginInRoot
            }
            .then(dragPointerModifier)
            .fillMaxWidth(),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(ApplicationTileHeight)
                .graphicsLayer {
                    val dragging = dragState.draggingId == id
                    val settling = dragState.settlingId == id
                    val translation = when {
                        dragging -> dragState.pointerInGrid - dragState.grabOffset - slotOriginInGrid
                        settling -> dragState.settlingOffset
                        else -> Offset.Zero
                    }
                    translationX = translation.x
                    translationY = translation.y
                    val liftedNow = dragging || settling
                    val scale = if (liftedNow) liftedScale.value else 1f
                    scaleX = scale
                    scaleY = scale
                    shadowElevation = if (liftedNow) ApplicationDragShadow.toPx() else 0f
                    shape = cardShape
                    clip = false
                }
                .then(
                    if (editMode) {
                        Modifier
                    } else {
                        Modifier.expressiveClick(cardShape, onClick, pressSize = ExpressivePressSize.CONTROL)
                    },
                ),
            shape = cardShape,
            color = MaterialTheme.colorScheme.contentCard,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Box(Modifier.fillMaxSize()) {
                Column(
                    // 固定卡高下让放大的单行标题使用底部余量，避免 1.5 倍字号裁掉字底。
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 16.dp,
                            end = if (editMode) ApplicationTileControlSize + ApplicationTileControlMargin + 4.dp else 16.dp,
                            top = 14.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.Start,
                ) {
                    ApplicationTileGlyph(spec)
                    ApplicationTileTitle(spec.title)
                }
                if (editMode) {
                    ApplicationHideButton(
                        onClick = onHide,
                        contentDescription = "隐藏${spec.title}",
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = ApplicationTileControlMargin, end = ApplicationTileControlMargin),
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(bottom = ApplicationTileControlMargin, end = ApplicationTileControlMargin)
                            .size(ApplicationTileControlSize)
                            .semantics { contentDescription = "拖动排序：${spec.title}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        ApplicationDragGripIcon(Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun ApplicationHideButton(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(ApplicationTileControlSize)
            .clickable(
                role = Role.Button,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .expressivePress(
                    source = interaction,
                    shape = CircleShape,
                    pressSize = ExpressivePressSize.CHROME,
                    ink = Color.Transparent,
                )
                .background(colors.onSurface.copy(alpha = 0.07f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            FlClashHiddenIcon(Modifier.size(17.dp), tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun ApplicationDragGripIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier) {
        val scale = size.minDimension / 24f
        val radius = 1.5f * scale
        listOf(9f, 15f).forEach { x ->
            listOf(7f, 12f, 17f).forEach { y ->
                drawCircle(tint, radius, Offset(x * scale, y * scale))
            }
        }
    }
}

@Composable
internal fun ApplicationTileGlyph(spec: ApplicationTileSpec, modifier: Modifier = Modifier) {
    val tint = when {
        spec.kind == ApplicationTileKind.AGENT_PLUGINS -> MaterialTheme.colorScheme.primary
        spec.section != null -> applicationIconColor(spec.section)
        else -> MaterialTheme.colorScheme.primary
    }
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides tint) {
            // Keep shared navigation icons unchanged; enlarge only this page's drawing.
            Box(Modifier.size(24.dp).graphicsLayer { scaleX = 7f / 6f; scaleY = 7f / 6f }) {
                when {
                    spec.kind == ApplicationTileKind.AGENT_PLUGINS -> AgentTileIcon()
                    spec.section != null -> CompactTabIcon(spec.section)
                    else -> AgentTileIcon()
                }
            }
        }
    }
}

/**
 * 标题固定单行：默认 17.sp，超出卡片内宽就按 0.25.sp 步进缩到 12.sp，
 * 只有缩到下限仍放不下才交给 [TextOverflow.Ellipsis]。
 *
 * 这里不用 [androidx.compose.foundation.text.TextAutoSize.StepBased]：在 Compose Multiplatform
 * 1.12.0-beta03 的桌面渲染中，被省略号截断的单行文本没有报告溢出，StepBased 会一直停在最大字号
 * （已用渲染探针验证）。改为在布局前用 [TextMeasurer] 同步实测宽度，零 `onTextLayout` 回写、零闪烁。
 */
@Composable
private fun ApplicationTileTitle(title: String) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = MaterialTheme.typography.titleMedium.copy(
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold,
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val availableWidth = maxWidth
        val availableWidthPx = with(density) { availableWidth.toPx() }
        val fontSize = remember(title, availableWidthPx, style, textMeasurer) {
            fitApplicationTileTitleFontSize(title, availableWidthPx, style, textMeasurer)
        }
        Text(
            text = title,
            style = style.copy(fontSize = fontSize.sp),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun fitApplicationTileTitleFontSize(
    title: String,
    availableWidthPx: Float,
    style: TextStyle,
    textMeasurer: TextMeasurer,
): Float {
    if (!availableWidthPx.isFinite()) return ApplicationTileTitleMaxFontSize
    val steps = ((ApplicationTileTitleMaxFontSize - ApplicationTileTitleMinFontSize) / ApplicationTileTitleFontStep).roundToInt()
    for (step in steps downTo 0) {
        val size = ApplicationTileTitleMinFontSize + ApplicationTileTitleFontStep * step
        val measuredWidth = textMeasurer.measure(
            text = title,
            style = style.copy(fontSize = size.sp),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        ).size.width
        if (measuredWidth <= availableWidthPx) return size
    }
    return ApplicationTileTitleMinFontSize
}

@Composable
private fun AgentTileIcon() {
    val color = LocalContentColor.current
    Canvas(Modifier.fillMaxSize()) {
        val stroke = Stroke(1.8.dp.toPx())
        drawRoundRect(color, Offset(size.width * .12f, size.height * .25f),
            Size(size.width * .76f, size.height * .6f), CornerRadius(4.dp.toPx()), style = stroke)
        drawLine(color, Offset(size.width * .5f, size.height * .25f), Offset(size.width * .5f, size.height * .08f), 1.8.dp.toPx())
        drawCircle(color, 1.5.dp.toPx(), Offset(size.width * .35f, size.height * .52f))
        drawCircle(color, 1.5.dp.toPx(), Offset(size.width * .65f, size.height * .52f))
        drawLine(color, Offset(size.width * .35f, size.height * .7f), Offset(size.width * .65f, size.height * .7f), 1.8.dp.toPx())
    }
}

/** Gentle accents on icons only, with foreground shades for both theme backgrounds. */
@Composable
private fun applicationIconColor(section: AppSection): Color {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return when (section) {
        AppSection.GRADES, AppSection.REPORT_CARD_DOWNLOAD ->
            if (dark) Color(0xFFB5A0E8) else Color(0xFF7355AC)
        AppSection.CAMPUS_CARD -> if (dark) Color(0xFF83B9F3) else Color(0xFF286EB8)
        AppSection.ELECTRICITY -> MaterialTheme.colorScheme.tertiary
        AppSection.SCHEDULE, AppSection.CALENDAR, AppSection.MAILBOX ->
            if (dark) Color(0xFF82B5EB) else Color(0xFF286EB8)
        AppSection.EXAMS ->
            if (dark) Color(0xFFEAB477) else Color(0xFFA96620)
        AppSection.HOMEWORK, AppSection.CITEL, AppSection.ASSIGNMENTS, AppSection.MANUAL_ASSIGNMENTS ->
            if (dark) Color(0xFF91CFAD) else Color(0xFF347A53)
        AppSection.COURSEWARE, AppSection.PLAYBACK ->
            if (dark) Color(0xFF9EAFE9) else Color(0xFF566DAF)
        AppSection.CLASSROOM_OCCUPANCY, AppSection.CLASSROOMS, AppSection.PHYSICS_LAB, AppSection.CAMPUS_NETWORK ->
            if (dark) Color(0xFF85CBD1) else Color(0xFF267B83)
        AppSection.PHYVLAB ->
            if (dark) Color(0xFFB5ACE5) else Color(0xFF7565AD)
        AppSection.LIBRARY, AppSection.LIBRARY_SEATS ->
            if (dark) Color(0xFFE0B77A) else Color(0xFF8A5A1B)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
internal fun CampusCardTileIcon() {
    val color = androidx.compose.material3.LocalContentColor.current
    Canvas(Modifier.fillMaxSize()) {
        val left = 3.dp.toPx()
        val top = 5.dp.toPx()
        val cardWidth = size.width - left * 2
        val cardHeight = size.height - top * 2
        drawRoundRect(
            color = color,
            topLeft = Offset(left, top),
            size = Size(cardWidth, cardHeight),
            cornerRadius = CornerRadius(3.dp.toPx()),
            style = Stroke(1.8.dp.toPx()),
        )
        drawLine(color, Offset(left + 1.dp.toPx(), top + cardHeight * 0.38f), Offset(left + cardWidth - 1.dp.toPx(), top + cardHeight * 0.38f), 1.8.dp.toPx())
        drawRoundRect(
            color = color,
            topLeft = Offset(left + cardWidth * 0.16f, top + cardHeight * 0.60f),
            size = Size(cardWidth * 0.25f, 2.dp.toPx()),
            cornerRadius = CornerRadius(1.dp.toPx()),
        )
    }
}

@Composable
internal fun ElectricityTileIcon() {
    val color = LocalContentColor.current
    Canvas(Modifier.fillMaxSize()) {
        val bolt = Path().apply {
            moveTo(14.dp.toPx(), 2.dp.toPx())
            lineTo(4.dp.toPx(), 14.dp.toPx())
            lineTo(11.dp.toPx(), 14.dp.toPx())
            lineTo(10.dp.toPx(), 22.dp.toPx())
            lineTo(20.dp.toPx(), 10.dp.toPx())
            lineTo(13.dp.toPx(), 10.dp.toPx())
            close()
        }
        drawPath(bolt, color, style = Stroke(1.8.dp.toPx(), join = StrokeJoin.Round))
    }
}

@Composable
internal fun NetworkTileIcon() {
    val color = androidx.compose.material3.LocalContentColor.current
    Canvas(Modifier.fillMaxSize()) {
        val center = Offset(size.width / 2f, size.height * 0.72f)
        val stroke = 1.8.dp.toPx()
        // A 90° arc exposes only ~71% of its diameter; match the visible width
        // of adjacent tile icons rather than the arc's bounding-circle size.
        listOf(26.dp, 18.dp, 10.dp).forEach { diameter ->
            val px = diameter.toPx()
            drawArc(
                color = color,
                startAngle = 225f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(center.x - px / 2f, center.y - px / 2f),
                size = Size(px, px),
                style = Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round),
            )
        }
        drawCircle(color, radius = 1.2.dp.toPx(), center = Offset(center.x, center.y + 0.3.dp.toPx()))
    }
}
