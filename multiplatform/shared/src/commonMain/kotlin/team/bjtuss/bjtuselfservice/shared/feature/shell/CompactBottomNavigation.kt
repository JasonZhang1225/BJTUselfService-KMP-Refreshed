package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.solidChromeRequested
import team.bjtuss.bjtuselfservice.shared.feature.common.ElasticPressTokens
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.isDarkSurface
import team.bjtuss.bjtuselfservice.shared.system.rememberPlatformIncreasedContrast
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt

/** 紧凑底栏胶囊内容高度（紧凑贴近 FlClash `_barHeight`）；内留 4.dp 边距后每项仍固定 ≥48.dp 触区。 */
internal val CompactBottomBarContentHeight = 58.dp

/** 底栏内边距（逐项对齐 FlClash `_barPadding = 4`）：选中胶囊与外框四周保留 4.dp 呼吸间距，不顶死边缘。 */
internal val CompactBottomBarInnerPadding = 4.dp

/** 胶囊与屏幕底边的悬浮间距。 */
internal val CompactBottomBarBottomGap = 8.dp

/** 胶囊的左右外边距：悬浮而不是铺满整条。 */
internal val CompactBottomBarHorizontalMargin = 12.dp

/** 单入口在胶囊里的合理上限宽度（FlClash `_maxItemExtent = 86` 的宽松档）。 */
internal val CompactBottomBarMaxItemExtent = 104.dp

/** 多入口时整条胶囊的宽度上限（FlClash `_widestPhone = 440`）。 */
internal val CompactBottomBarMaxWidth = 440.dp

/**
 * 底栏离屏幕底边的实际留白（对齐 FlClash `math.max(_edgeMargin, padding.bottom)`）：
 * 已有系统手势条安全区时不再二次叠加 8.dp，避免底栏悬得过高。
 */
internal fun compactBottomBarBottomMargin(systemInset: Dp): Dp =
    maxOf(systemInset, CompactBottomBarBottomGap)

/**
 * 首帧尚未拿到实测高度时的稳定 fallback：
 * 胶囊内容 + 实际底边留白，与实测完整遮挡高度同构。
 */
internal fun estimatedCompactBottomBarInset(systemInset: Dp): Dp =
    CompactBottomBarContentHeight + compactBottomBarBottomMargin(systemInset)

/**
 * 胶囊该有多宽：2–3 个入口按 [CompactBottomBarMaxItemExtent] 自然收束并居中（不再拉成一条巨长的
 * 紫香肠），4–5 个入口铺满可用宽度但不超 [CompactBottomBarMaxWidth]。
 */
internal fun compactBottomBarWidth(available: Dp, count: Int): Dp {
    if (count <= 0) return 0.dp
    if (count <= 3) return minOf(available, CompactBottomBarMaxItemExtent * count.toFloat())
    return minOf(available, CompactBottomBarMaxWidth)
}

private object FloatingBarTokens {
    val press: AnimationSpec<Float> = spring(dampingRatio = 0.62f, stiffness = 360f)
    val travel: AnimationSpec<Float> = spring(dampingRatio = 0.83f, stiffness = 420f)
    val lift: AnimationSpec<Float> = spring(dampingRatio = 0.85f, stiffness = 780f)
    val settle: AnimationSpec<Float> = spring(dampingRatio = 0.74f, stiffness = 460f)
    val lensExpansion = 24.dp
    const val labelMagnification = 0.18f
    const val overdrag = 0.22f
}

/** The dock and its lifted selection share the same hit targets and bottom clearance. */
@Composable
internal fun CompactBottomNavigation(
    section: AppSection,
    sections: List<AppSection>,
    onSectionSelected: (AppSection) -> Unit,
    modifier: Modifier = Modifier,
    onMeasuredHeight: (Dp) -> Unit = {},
    backdrop: CompactDockBackdrop? = null,
) {
    val density = LocalDensity.current
    val selectedIndex = sections.indexOfFirst { item ->
        if (item == AppSection.MORE) section !in sections || section == AppSection.MORE else section == item
    }.coerceAtLeast(0)
    val systemBottom = WindowInsets.bottomSystemBars.asPaddingValues().calculateBottomPadding()
    val bottomMargin = compactBottomBarBottomMargin(systemBottom)
    Column(
        // onSizeChanged 放在最外层：回报的是「胶囊 + 实际底边留白」的完整遮挡高度。
        modifier = modifier.onSizeChanged { size -> onMeasuredHeight(with(density) { size.height.toDp() }) }
            .fillMaxWidth()
            .padding(
                start = CompactBottomBarHorizontalMargin,
                end = CompactBottomBarHorizontalMargin,
                bottom = bottomMargin,
            ),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val count = sections.size
            if (count > 0) {
                val barWidth = compactBottomBarWidth(maxWidth, count)
                FloatingGlassBar(
                    sections = sections,
                    selectedIndex = selectedIndex,
                    barWidth = barWidth,
                    contentHeight = CompactBottomBarContentHeight,
                    backdrop = backdrop,
                    onSelected = { index -> sections.getOrNull(index)?.let(onSectionSelected) },
                )
            }
        }
    }
}

@Composable
private fun FloatingGlassBar(
    sections: List<AppSection>,
    selectedIndex: Int,
    barWidth: Dp,
    contentHeight: Dp,
    backdrop: CompactDockBackdrop?,
    onSelected: (Int) -> Unit,
) {
    val density = LocalDensity.current
    val reduceMotion = LocalReduceMotion.current
    val solidLens = frostedChromeIsSolid(solidChromeRequested(), rememberPlatformIncreasedContrast())
    val liftEnabled = !reduceMotion && !solidLens
    val colors = MaterialTheme.colorScheme
    val dark = colors.isDarkSurface
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    val count = sections.size
    val innerPad = CompactBottomBarInnerPadding
    val innerPadPx = with(density) { innerPad.toPx() }
    val cellWidthPx = with(density) { ((barWidth - innerPad * 2).coerceAtLeast(0.dp) / count).toPx() }
    val contentHeightPx = with(density) { contentHeight.toPx() }
    val barWidthPx = with(density) { barWidth.toPx() }
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOnSelected by rememberUpdatedState(onSelected)
    val position = remember { Animatable(selectedIndex.toFloat()) }
    val localLift = remember { Animatable(0f) }
    val lift = backdrop?.lift ?: localLift
    val dockSwell = remember { Animatable(0f) }
    val stretch = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var barOrigin by remember { mutableStateOf(Offset.Zero) }
    var dragPosition by remember { mutableStateOf<Float?>(null) }
    var previewIndex by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(selectedIndex, reduceMotion) {
        if (reduceMotion) position.snapTo(selectedIndex.toFloat())
        else if (previewIndex == null && position.targetValue != selectedIndex.toFloat()) {
            position.animateTo(selectedIndex.toFloat(), FloatingBarTokens.travel)
        }
    }

    fun positionOf(xPx: Float): Float {
        val fromStart = if (direction > 0f) xPx else barWidthPx - xPx
        return (fromStart - innerPadPx) / cellWidthPx - 0.5f
    }

    fun indexOf(p: Float): Int = p.roundToInt().coerceIn(0, count - 1)

    val gesture = Modifier.pointerInput(count, cellWidthPx, innerPadPx, direction, reduceMotion, liftEnabled, lift) {
        if (cellWidthPx <= 0f) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val pressedIndex = indexOf(positionOf(down.position.x))
            val displayed = dragPosition ?: position.value
            val grabbingLens = indexOf(displayed) == pressedIndex
            val grabPosition = if (grabbingLens) displayed else pressedIndex.toFloat()
            previewIndex = pressedIndex
            val pressTravel = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                if (grabbingLens || reduceMotion) position.snapTo(grabPosition)
                else position.animateTo(grabPosition, FloatingBarTokens.travel)
            }
            dragPosition = null
            if (liftEnabled) {
                scope.launch { dockSwell.animateTo(1f, FloatingBarTokens.press) }
                scope.launch { lift.animateTo(1f, FloatingBarTokens.lift) }
            }
            val velocity = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
            var dragging = false
            var released = false
            var lastY = down.position.y
            var releaseSpeed = 0f
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                lastY = change.position.y
                if (!change.pressed) {
                    released = !change.isConsumed
                    change.consume()
                    break
                }
                val delta = change.position.x - down.position.x
                if (!dragging && abs(delta) > viewConfiguration.touchSlop) {
                    dragging = true
                    pressTravel.cancel()
                }
                if (dragging) {
                    change.consume()
                    velocity.addPosition(change.uptimeMillis, change.position)
                    releaseSpeed = (velocity.calculateVelocity().x * direction / cellWidthPx).coerceIn(-6f, 6f)
                    val raw = grabPosition + delta * direction / cellWidthPx
                    val limit = raw.coerceIn(0f, (count - 1).toFloat())
                    val target = limit + ElasticPressTokens.rubberBand(raw - limit, FloatingBarTokens.overdrag)
                    dragPosition = target
                    previewIndex = indexOf(target)
                    if (liftEnabled) {
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            stretch.snapTo((abs(releaseSpeed) / 70f).coerceAtMost(0.065f))
                        }
                    }
                }
            }

            val commit = released && (dragging || abs(lastY - down.position.y) < contentHeightPx * 1.8f)
            val target = if (commit) previewIndex ?: pressedIndex else currentSelectedIndex
            previewIndex = null
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                dragPosition?.let { position.snapTo(it) }
                dragPosition = null
                if (reduceMotion) position.snapTo(target.toFloat())
                else position.animateTo(target.toFloat(), FloatingBarTokens.travel, initialVelocity = releaseSpeed)
            }
            if (commit && target != currentSelectedIndex) currentOnSelected(target)
            if (liftEnabled) {
                scope.launch { dockSwell.animateTo(0f, FloatingBarTokens.settle) }
                scope.launch { lift.animateTo(0f, FloatingBarTokens.settle) }
                scope.launch { stretch.animateTo(0f, FloatingBarTokens.settle) }
            }
        }
    }

    val platterColor = if (solidLens) colors.secondaryContainer else lerp(colors.controlSurface, colors.secondaryContainer, 0.4f)
    Box(
        Modifier.width(barWidth).height(contentHeight)
            .onGloballyPositioned { barOrigin = it.positionInRoot() },
    ) {
        FrostedChromeSurface(
            role = FrostedChromeRole.FLOATING_BAR,
            shape = ExpressiveCorners.capsule,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                val swell = if (liftEnabled) dockSwell.value.coerceIn(0f, 1f) else 0f
                scaleX = 1f + 0.022f * swell
                scaleY = 1f + 0.042f * swell
            },
        ) {}

        Box(Modifier.fillMaxSize().drawWithCache {
            val clip = Path()
            val samplePaint = Paint()
            val lensHeight = (size.height - innerPadPx * 2).coerceAtLeast(0f)
            val growth = FloatingBarTokens.lensExpansion.toPx()
            onDrawBehind {
                val amount = if (liftEnabled) lift.value.coerceIn(0f, 1f) else 0f
                val deformation = stretch.value * amount
                val width = (cellWidthPx + growth * amount) * (1f + deformation)
                val height = (lensHeight + growth * amount) * (1f - deformation)
                val slotCenter = innerPadPx + (0.5f + (dragPosition ?: position.value)) * cellWidthPx
                val centerX = if (direction > 0f) slotCenter else size.width - slotCenter
                val bounds = Rect(
                    centerX - width / 2f,
                    center.y - height / 2f,
                    centerX + width / 2f,
                    center.y + height / 2f,
                )
                val radius = CornerRadius(minOf(width, height) / 2f)
                drawRoundRect(
                    color = platterColor,
                    topLeft = bounds.topLeft,
                    size = bounds.size,
                    cornerRadius = radius,
                    alpha = if (solidLens) 1f else 0.78f * (1f - amount),
                )
                if (!solidLens && amount > 0f) {
                    drawDockLens(bounds, clip, samplePaint, backdrop, barOrigin, colors.contentCard, dark, amount)
                }
            }
        })

        Row(
            Modifier.fillMaxSize().then(gesture).padding(horizontal = innerPad),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            sections.forEachIndexed { index, item ->
                CompactBottomBarItem(
                    item = item,
                    index = index,
                    position = { dragPosition ?: position.value },
                    lift = lift,
                    reduceMotion = reduceMotion,
                    selected = index == (previewIndex ?: selectedIndex),
                    solidLens = solidLens,
                    onClick = { currentOnSelected(index) },
                )
            }
        }
    }
}

@Composable
private fun RowScope.CompactBottomBarItem(
    item: AppSection,
    index: Int,
    position: () -> Float,
    lift: Animatable<Float, *>,
    reduceMotion: Boolean,
    selected: Boolean,
    solidLens: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val ink = if (selected && solidLens) colors.onSecondaryContainer else colors.onSurface
    Box(
        modifier = Modifier.weight(1f).fillMaxHeight()
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    if (!reduceMotion && !solidLens) {
                        val proximity = (1f - abs(position() - index)).coerceIn(0f, 1f)
                        val lensScale = 1f + FloatingBarTokens.labelMagnification * lift.value.coerceIn(0f, 1f) * proximity
                        scaleX = lensScale
                        scaleY = lensScale
                    }
                }
                .padding(horizontal = 2.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides ink) {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                    CompactTabIcon(item)
                }
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.labelSmall,
                color = ink,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 底部导航图标：与登录页密码眼睛一致用 Canvas 绘制，不引入图标库依赖。 */
@Composable
internal fun CompactTabIcon(section: AppSection) {
    val color = LocalContentColor.current
    Canvas(modifier = Modifier.size(24.dp)) {
        val strokeWidth = 1.8.dp.toPx()
        when (section) {
            AppSection.HOME -> {
                // Home uses a house silhouette so it remains distinct from the app-directory grid.
                val left = 5.dp.toPx()
                val right = size.width - left
                val roofPeak = Offset(size.width / 2f, 3.dp.toPx())
                val roofLeft = Offset(3.dp.toPx(), 11.dp.toPx())
                val roofRight = Offset(size.width - 3.dp.toPx(), 11.dp.toPx())
                val wallTop = 9.dp.toPx()
                val bottom = size.height - 3.dp.toPx()
                drawLine(color, roofLeft, roofPeak, strokeWidth, cap = StrokeCap.Round)
                drawLine(color, roofPeak, roofRight, strokeWidth, cap = StrokeCap.Round)
                drawLine(color, Offset(left, wallTop), Offset(left, bottom), strokeWidth, cap = StrokeCap.Round)
                drawLine(color, Offset(right, wallTop), Offset(right, bottom), strokeWidth, cap = StrokeCap.Round)
                drawLine(color, Offset(left, bottom), Offset(right, bottom), strokeWidth, cap = StrokeCap.Round)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(10.dp.toPx(), 14.dp.toPx()),
                    size = Size(4.dp.toPx(), 7.dp.toPx()),
                    cornerRadius = CornerRadius(0.8.dp.toPx()),
                    style = Stroke(width = strokeWidth),
                )
            }
            AppSection.MORE -> {
                // 2×2 圆角方块
                val cell = 7.dp.toPx()
                val gap = 3.dp.toPx()
                val start = (size.width - cell * 2 - gap) / 2
                val radius = CornerRadius(2.dp.toPx())
                for (row in 0..1) {
                    for (col in 0..1) {
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(start + col * (cell + gap), start + row * (cell + gap)),
                            size = Size(cell, cell),
                            cornerRadius = radius,
                        )
                    }
                }
            }
            AppSection.SCHEDULE, AppSection.CALENDAR -> {
                // 日历：圆角外框 + 顶部分隔线 + 两个挂环
                val left = 4.dp.toPx()
                val top = 5.dp.toPx()
                val right = size.width - left
                val bottom = size.height - 4.dp.toPx()
                drawRoundRect(
                    color = color,
                    topLeft = Offset(left, top),
                    size = Size(right - left, bottom - top),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                    style = Stroke(width = strokeWidth),
                )
                val divider = top + 4.dp.toPx()
                drawLine(color, Offset(left, divider), Offset(right, divider), strokeWidth)
                drawLine(
                    color,
                    Offset(left + 4.5.dp.toPx(), top - 2.dp.toPx()),
                    Offset(left + 4.5.dp.toPx(), top + 2.dp.toPx()),
                    strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color,
                    Offset(right - 4.5.dp.toPx(), top - 2.dp.toPx()),
                    Offset(right - 4.5.dp.toPx(), top + 2.dp.toPx()),
                    strokeWidth,
                    cap = StrokeCap.Round,
                )
            }
            AppSection.GRADES -> {
                // 三根高度递增的柱条
                val barWidth = 3.4.dp.toPx()
                val baseY = size.height - 4.dp.toPx()
                val xs = listOf(5.dp.toPx(), 10.3.dp.toPx(), 15.6.dp.toPx())
                val heights = listOf(6.dp.toPx(), 10.dp.toPx(), 14.dp.toPx())
                xs.zip(heights).forEach { (x, h) ->
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(x, baseY - h),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(1.2.dp.toPx()),
                    )
                }
            }
            AppSection.HOMEWORK, AppSection.CITEL, AppSection.ASSIGNMENTS -> {
                // 便签框 + 对勾
                val left = 5.dp.toPx()
                val top = 4.dp.toPx()
                val right = size.width - 5.dp.toPx()
                val bottom = size.height - 4.dp.toPx()
                drawRoundRect(
                    color = color,
                    topLeft = Offset(left, top),
                    size = Size(right - left, bottom - top),
                    cornerRadius = CornerRadius(3.dp.toPx()),
                    style = Stroke(width = strokeWidth),
                )
                drawLine(
                    color,
                    Offset(left + 3.dp.toPx(), top + 7.5.dp.toPx()),
                    Offset(left + 6.dp.toPx(), top + 10.5.dp.toPx()),
                    strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color,
                    Offset(left + 6.dp.toPx(), top + 10.5.dp.toPx()),
                    Offset(right - 3.dp.toPx(), top + 5.dp.toPx()),
                    strokeWidth,
                    cap = StrokeCap.Round,
                )
            }
            AppSection.PHYVLAB, AppSection.PHYSICS_LAB -> {
                // 物理在线：简化烧杯/实验瓶图标。
                val left = 5.dp.toPx()
                val right = size.width - left
                val top = 4.dp.toPx()
                val neckBottom = 9.dp.toPx()
                val bottom = size.height - 4.dp.toPx()
                drawLine(color, Offset(9.dp.toPx(), top), Offset(9.dp.toPx(), neckBottom), strokeWidth)
                drawLine(color, Offset(15.dp.toPx(), top), Offset(15.dp.toPx(), neckBottom), strokeWidth)
                drawLine(color, Offset(7.dp.toPx(), top), Offset(17.dp.toPx(), top), strokeWidth, cap = StrokeCap.Round)
                drawLine(color, Offset(9.dp.toPx(), neckBottom), Offset(left, bottom), strokeWidth, cap = StrokeCap.Round)
                drawLine(color, Offset(15.dp.toPx(), neckBottom), Offset(right, bottom), strokeWidth, cap = StrokeCap.Round)
                drawLine(color, Offset(left, bottom), Offset(right, bottom), strokeWidth, cap = StrokeCap.Round)
                drawLine(
                    color,
                    Offset(6.5.dp.toPx(), 15.dp.toPx()),
                    Offset(17.5.dp.toPx(), 15.dp.toPx()),
                    strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawCircle(color, radius = 1.2.dp.toPx(), center = Offset(12.dp.toPx(), 12.dp.toPx()))
            }
            AppSection.LIBRARY -> {
                // 图书馆：打开的书本（左右两页 + 中缝 + 两条文字线）。
                drawRoundRect(
                    color = color,
                    topLeft = Offset(4.dp.toPx(), 4.dp.toPx()),
                    size = Size(16.dp.toPx(), 16.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                    style = Stroke(width = strokeWidth),
                )
                drawLine(color, Offset(12.dp.toPx(), 4.dp.toPx()), Offset(12.dp.toPx(), 20.dp.toPx()), strokeWidth)
                drawLine(color, Offset(6.5.dp.toPx(), 8.dp.toPx()), Offset(10.dp.toPx(), 8.dp.toPx()), strokeWidth)
                drawLine(color, Offset(14.dp.toPx(), 8.dp.toPx()), Offset(17.5.dp.toPx(), 8.dp.toPx()), strokeWidth)
            }
            AppSection.MAILBOX -> {
                drawRoundRect(color, Offset(3.dp.toPx(), 5.dp.toPx()), Size(18.dp.toPx(), 14.dp.toPx()), CornerRadius(2.dp.toPx()), style = Stroke(strokeWidth))
                drawLine(color, Offset(3.dp.toPx(), 6.dp.toPx()), Offset(12.dp.toPx(), 13.dp.toPx()), strokeWidth)
                drawLine(color, Offset(12.dp.toPx(), 13.dp.toPx()), Offset(21.dp.toPx(), 6.dp.toPx()), strokeWidth)
            }
            AppSection.EXAMS -> {
                drawCircle(color, 8.dp.toPx(), style = Stroke(strokeWidth))
                drawLine(color, center, Offset(12.dp.toPx(), 6.dp.toPx()), strokeWidth, cap = StrokeCap.Round)
                drawLine(color, center, Offset(17.dp.toPx(), 14.dp.toPx()), strokeWidth, cap = StrokeCap.Round)
            }
            AppSection.CLASSROOM_OCCUPANCY, AppSection.CLASSROOMS -> {
                drawRect(color, Offset(4.dp.toPx(), 3.dp.toPx()), Size(16.dp.toPx(), 18.dp.toPx()), style = Stroke(strokeWidth))
                for (x in listOf(8f,16f)) for (y in listOf(7f,12f)) drawCircle(color, 1.dp.toPx(), Offset(x.dp.toPx(), y.dp.toPx()))
                drawRect(color, Offset(10.dp.toPx(), 16.dp.toPx()), Size(4.dp.toPx(), 5.dp.toPx()), style = Stroke(strokeWidth))
            }
            AppSection.SETTINGS -> {
                drawCircle(color, 7.dp.toPx(), style = Stroke(strokeWidth))
                drawCircle(color, 2.5.dp.toPx(), style = Stroke(strokeWidth))
                for (i in 0..7) {
                    val angle = i * PI / 4
                    drawLine(color, center + Offset((7 * kotlin.math.cos(angle)).toFloat().dp.toPx(), (7 * kotlin.math.sin(angle)).toFloat().dp.toPx()),
                        center + Offset((10 * kotlin.math.cos(angle)).toFloat().dp.toPx(), (10 * kotlin.math.sin(angle)).toFloat().dp.toPx()), strokeWidth)
                }
            }
            AppSection.PLAYBACK -> {
                // 屏幕外框 + 播放三角
                drawRoundRect(color, Offset(3.dp.toPx(), 5.dp.toPx()), Size(18.dp.toPx(), 14.dp.toPx()), CornerRadius(3.dp.toPx()), style = Stroke(strokeWidth))
                val triangle = androidx.compose.ui.graphics.Path().apply {
                    moveTo(10.dp.toPx(), 9.dp.toPx())
                    lineTo(15.5.dp.toPx(), 12.dp.toPx())
                    lineTo(10.dp.toPx(), 15.dp.toPx())
                    close()
                }
                drawPath(triangle, color)
            }
            AppSection.COURSEWARE, AppSection.REPORT_CARD_DOWNLOAD, AppSection.CHANGELOG -> {
                drawRoundRect(color, Offset(5.dp.toPx(), 3.dp.toPx()), Size(14.dp.toPx(), 18.dp.toPx()), CornerRadius(2.dp.toPx()), style = Stroke(strokeWidth))
                for (y in listOf(8f,12f,16f)) drawLine(color, Offset(8.dp.toPx(), y.dp.toPx()), Offset(16.dp.toPx(), y.dp.toPx()), strokeWidth)
                if (section == AppSection.COURSEWARE) drawLine(color, Offset(3.dp.toPx(), 6.dp.toPx()), Offset(3.dp.toPx(), 20.dp.toPx()), strokeWidth)
            }
            else -> {
                // 更多：三个圆点
                val radius = 1.7.dp.toPx()
                val cy = size.height / 2
                drawCircle(color, radius, Offset(5.5.dp.toPx(), cy))
                drawCircle(color, radius, Offset(size.width / 2, cy))
                drawCircle(color, radius, Offset(size.width - 5.5.dp.toPx(), cy))
            }
        }
    }
}
