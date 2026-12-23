package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.feature.common.LocalFocusRingVisible
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.isDarkSurface
import team.bjtuss.bjtuselfservice.shared.solidChromeRequested
import team.bjtuss.bjtuselfservice.shared.system.rememberPlatformIncreasedContrast
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

/** FlClash `navigation_dock.dart`: dock pill height = 62.dp. */
internal val CompactBottomBarContentHeight = DOCK_BAR_HEIGHT_DP.dp

/** FlClash `navigation_dock.dart`: inner padding around slider track = 4.dp. */
internal val CompactBottomBarInnerPadding = DOCK_BAR_PADDING_DP.dp

/** Floating gap above bottom screen edge when system gesture bar is small/absent. */
internal val CompactBottomBarBottomGap = 8.dp

/** FlClash `navigation_dock.dart`: `_edgeMargin = 21.dp`. */
internal val CompactBottomBarHorizontalMargin = DOCK_EDGE_MARGIN_DP.dp

/** FlClash `navigation_dock.dart`: `_maxItemExtent = 86.dp`. */
internal val CompactBottomBarMaxItemExtent = DOCK_MAX_ITEM_EXTENT_DP.dp

/** FlClash `navigation_dock.dart`: `_widestPhone (440) - 2 * _edgeMargin (21) = 398.dp`. */
internal val CompactBottomBarMaxWidth = (DOCK_WIDEST_PHONE_DP - DOCK_EDGE_MARGIN_DP * 2f).dp

internal fun compactBottomBarBottomMargin(systemInset: Dp): Dp =
    maxOf(systemInset, CompactBottomBarBottomGap)

internal fun estimatedCompactBottomBarInset(systemInset: Dp): Dp =
    CompactBottomBarContentHeight + compactBottomBarBottomMargin(systemInset)

/**
 * Matches FlClash `_width`: expands up to `_maxItemExtent * count + _barPadding * 2`
 * capped at `CompactBottomBarMaxWidth` (`398.dp`) and available horizontal space.
 */
internal fun compactBottomBarWidth(available: Dp, count: Int): Dp {
    if (count <= 0) return 0.dp
    val natural = CompactBottomBarMaxItemExtent * count.toFloat() + CompactBottomBarInnerPadding * 2f
    return minOf(available, minOf(CompactBottomBarMaxWidth, natural))
}

@Stable
internal class FloatingDockController(initialIndex: Int) {
    private val positionSpring = DockSpring(initialIndex.toDouble())
    private val liftSpring = DockSpring(0.0)
    private val swellSpring = DockSpring(0.0)
    private val stretchSpring = DockSpring(0.0)
    private val jellySpring = DockSpring(0.0, rest = DOCK_JELLY_REST)
    private val glowSpring = DockSpring(0.0)
    private val glowSpreadSpring = DockSpring(0.0)

    var position by mutableFloatStateOf(initialIndex.toFloat())
        private set
    var lift by mutableFloatStateOf(0f)
        private set
    var swell by mutableFloatStateOf(0f)
        private set
    var stretchPx by mutableFloatStateOf(0f)
        private set
    var jelly by mutableFloatStateOf(0f)
        private set
    var glow by mutableFloatStateOf(0f)
        private set
    var glowSpread by mutableFloatStateOf(0f)
        private set
    var glowCenterDp by mutableStateOf(Offset.Zero)
    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)

    suspend fun runTickerLoop() {
        while (currentCoroutineContext().isActive) {
            if (!hasActiveAnimations()) {
                wakeSignal.receive()
                continue
            }
            val frameNanos = withFrameNanos { it }
            step(frameNanos)
        }
    }

    private var pressedIndex: Int? = null
    private var dragging: Boolean = false
    private var dropping: Boolean = false
    private var dropStartSec: Double = Double.NaN
    private var lastFrameSec: Double = 0.0
    private var committedSelectedIndex: Int = initialIndex

    fun currentTouchGlow(): LiquidGlassGlow {
        if (glow <= 0.001f) return LiquidGlassGlow.None
        return LiquidGlassGlow(
            center = glowCenterDp,
            reach = DOCK_GLOW_REACH_DP * (1f + DOCK_GLOW_GROWTH * glowSpread),
            strength = DOCK_GLOW_PEAK * glow * glow,
            wash = DOCK_GLOW_WASH,
        )
    }

    fun hasActiveAnimations(): Boolean =
        dropping ||
            positionSpring.isActive ||
            liftSpring.isActive ||
            swellSpring.isActive ||
            stretchSpring.isActive ||
            jellySpring.isActive ||
            glowSpring.isActive ||
            glowSpreadSpring.isActive

    fun syncSelectedIndex(selectedIndex: Int, reduceMotion: Boolean) {
        committedSelectedIndex = selectedIndex
        if (reduceMotion) {
            snapTo(selectedIndex)
            return
        }
        val target = selectedIndex.toDouble()
        if (pressedIndex == null && positionSpring.target != target) {
            positionSpring.springTo(target, DockSprings.travel)
            wake()
        }
    }

    fun snapTo(selectedIndex: Int) {
        committedSelectedIndex = selectedIndex
        pressedIndex = null
        dragging = false
        dropping = false
        dropStartSec = Double.NaN
        positionSpring.jumpTo(selectedIndex.toDouble())
        liftSpring.jumpTo(0.0)
        swellSpring.jumpTo(0.0)
        stretchSpring.jumpTo(0.0)
        jellySpring.jumpTo(0.0)
        glowSpring.jumpTo(0.0)
        glowSpreadSpring.jumpTo(0.0)
        publishValues()
    }

    fun onPressDown(
        targetIndex: Int,
        localPosDp: Offset,
        liftEnabled: Boolean,
        reduceMotion: Boolean,
    ) {
        pressedIndex = targetIndex
        dragging = false
        dropping = false
        dropStartSec = Double.NaN
        glowCenterDp = localPosDp
        if (reduceMotion) {
            snapTo(targetIndex)
            return
        }
        glowSpreadSpring.jumpTo(0.0)
        glowSpring.springTo(1.0, DockSprings.glowIn)
        swellSpring.springTo(1.0, DockSprings.press)
        if (liftEnabled) {
            liftSpring.springTo(1.0, DockSprings.lift)
        }
        positionSpring.springTo(targetIndex.toDouble(), DockSprings.travel)
        wake()
    }

    fun onDragMove(
        positionValue: Float,
        newActiveIndex: Int,
        overshootPx: Float,
        barHeightPx: Float,
        localPosDp: Offset,
        reduceMotion: Boolean,
    ): Boolean {
        if (reduceMotion) return false
        dragging = true
        glowCenterDp = localPosDp
        val limitPx = (barHeightPx * DOCK_PULL_LIMIT).toDouble()
        stretchSpring.springTo(dockRubberBand(overshootPx.toDouble(), limitPx), DockSprings.track)
        positionSpring.springTo(positionValue.toDouble(), DockSprings.follow)
        val indexChanged = newActiveIndex != pressedIndex
        pressedIndex = newActiveIndex
        updateJellyTarget()
        wake()
        return indexChanged
    }

    fun onRelease(
        commit: Boolean,
        fallbackIndex: Int,
        flingTargetIndex: Int?,
        liftEnabled: Boolean,
        reduceMotion: Boolean,
    ): Int {
        val rawIndex = flingTargetIndex ?: pressedIndex ?: fallbackIndex
        val finalTarget = if (commit) rawIndex else committedSelectedIndex
        pressedIndex = null
        dragging = false
        if (reduceMotion) {
            snapTo(finalTarget)
            return finalTarget
        }
        positionSpring.springTo(finalTarget.toDouble(), DockSprings.travel)
        swellSpring.springTo(0.0, DockSprings.press)
        stretchSpring.springTo(0.0, DockSprings.press)
        glowSpring.springTo(0.0, DockSprings.glowOut)
        glowSpreadSpring.springTo(1.0, DockSprings.glowOut)
        if (liftEnabled) {
            dropping = true
            dropStartSec = Double.NaN
            tryDropLift(lastFrameSec)
        } else {
            dropping = false
            liftSpring.springTo(0.0, DockSprings.lift)
        }
        updateJellyTarget()
        wake()
        return finalTarget
    }

    fun step(frameNanos: Long): Boolean {
        val nowSec = frameNanos / 1_000_000_000.0
        lastFrameSec = nowSec

        val posActive = positionSpring.tick(nowSec)
        val liftActive = liftSpring.tick(nowSec)
        val swellActive = swellSpring.tick(nowSec)
        val stretchActive = stretchSpring.tick(nowSec)

        updateJellyTarget()
        val jellyActive = jellySpring.tick(nowSec)
        val glowActive = glowSpring.tick(nowSec)
        val glowSpreadActive = glowSpreadSpring.tick(nowSec)

        tryDropLift(nowSec)
        publishValues()

        val more = dropping || posActive || liftActive || swellActive || stretchActive || jellyActive || glowActive || glowSpreadActive
        if (!more) {
            positionSpring.markIdle()
            liftSpring.markIdle()
            swellSpring.markIdle()
            stretchSpring.markIdle()
            jellySpring.markIdle()
            glowSpring.markIdle()
            glowSpreadSpring.markIdle()
        }
        return more
    }

    private fun updateJellyTarget() {
        val vel = positionSpring.velocity
        val braking = max(0.0, -positionSpring.acceleration * sign(vel))
        val target = DOCK_JELLY_STRETCH * dockSaturate(abs(vel) / DOCK_JELLY_SPEED) -
            DOCK_JELLY_SQUASH * dockSaturate(braking / DOCK_JELLY_BRAKE)
        if (abs(target - jellySpring.target) > 1e-4) {
            jellySpring.springTo(target, DockSprings.jelly)
        }
    }

    private fun tryDropLift(nowSec: Double) {
        if (!dropping || pressedIndex != null) return
        if (dropStartSec.isNaN() && nowSec > 0.0) {
            dropStartSec = nowSec
        }
        val timedOut = !dropStartSec.isNaN() && (nowSec - dropStartSec) >= 0.45
        val readyToDrop =
            (liftSpring.valueDouble >= DOCK_LIFT_SNAP &&
                abs(positionSpring.target - positionSpring.valueDouble) <= DOCK_LIFT_RELEASE) ||
                timedOut
        if (readyToDrop) {
            dropping = false
            dropStartSec = Double.NaN
            liftSpring.springTo(0.0, DockSprings.lift)
            wake()
        }
    }

    private fun publishValues() {
        position = positionSpring.value
        lift = liftSpring.value.coerceIn(0f, 1.08f)
        swell = swellSpring.value
        stretchPx = stretchSpring.value
        jelly = jellySpring.value
        glow = glowSpring.value.coerceIn(0f, 1.05f)
        glowSpread = glowSpreadSpring.value.coerceIn(0f, 1.05f)
    }

    private fun wake() {
        wakeSignal.trySend(Unit)
    }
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
    val sideMargin = CompactBottomBarHorizontalMargin
    Column(
        modifier = modifier
            .onSizeChanged { size -> onMeasuredHeight(with(density) { size.height.toDp() }) }
            .fillMaxWidth()
            .padding(
                start = sideMargin,
                end = sideMargin,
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
    val haptics = LocalHapticFeedback.current
    val reduceMotion = LocalReduceMotion.current
    // 键盘焦点环由全局输入来源闸门统一决定（见 FocusVisibleGate），这里不再自己跟踪按键。
    val focusRingVisible = LocalFocusRingVisible.current
    val solidChrome = frostedChromeIsSolid(solidChromeRequested(), rememberPlatformIncreasedContrast())
    val glassEnabled = !solidChrome
    val liftEnabled = !reduceMotion
    val colors = MaterialTheme.colorScheme
    val dark = colors.isDarkSurface
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    val count = sections.size

    val innerPad = CompactBottomBarInnerPadding
    val innerPadDp = innerPad.value
    val barSpanDp = (barWidth.value - innerPadDp * 2f).coerceAtLeast(0f)

    // Measure label widths matching FlClash (`10.sp` font size) for `_DockLayout`.
    val textMeasurer = rememberTextMeasurer()
    val baseLabelStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = DOCK_LABEL_SIZE_SP.sp,
        lineHeight = DOCK_LABEL_LEADING_SP.sp,
        fontWeight = FontWeight.Medium,
    )
    val measuredLabels = remember(sections, density, baseLabelStyle) {
        sections.map { item ->
            textMeasurer.measure(
                text = item.title,
                style = baseLabelStyle,
                maxLines = 1,
                softWrap = false,
            ).size.width.toFloat() / density.density
        }
    }
    val dockLayout = remember(barSpanDp, measuredLabels) {
        computeDockLayout(spanDp = barSpanDp, labelWidthsDp = measuredLabels)
    }
    val labelScale = remember(dockLayout, measuredLabels) {
        var scale = 1f
        for (i in measuredLabels.indices) {
            val room = (dockLayout.cells[i] - DOCK_LABEL_INSET_DP * 2f).coerceAtLeast(1f)
            if (measuredLabels[i] > room) {
                scale = min(scale, room / measuredLabels[i])
            }
        }
        max(scale, DOCK_MIN_LABEL_SIZE_SP / DOCK_LABEL_SIZE_SP)
    }
    val effectiveLabelStyle = remember(baseLabelStyle, labelScale) {
        if (labelScale < 0.999f) {
            baseLabelStyle.copy(fontSize = (DOCK_LABEL_SIZE_SP * labelScale).sp)
        } else {
            baseLabelStyle
        }
    }

    val barWidthPx = with(density) { barWidth.toPx() }
    val contentHeightPx = with(density) { contentHeight.toPx() }
    val innerPadPx = with(density) { innerPad.toPx() }
    val trackHeightDp = (contentHeight.value - innerPadDp * 2f).coerceAtLeast(0f)
    val barCornerDp = contentHeight.value * 0.5f

    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOnSelected by rememberUpdatedState(onSelected)
    val currentLayout by rememberUpdatedState(dockLayout)

    val controller = remember { FloatingDockController(selectedIndex) }
    LaunchedEffect(selectedIndex, reduceMotion) {
        controller.syncSelectedIndex(selectedIndex, reduceMotion)
    }
    LaunchedEffect(controller) {
        controller.runTickerLoop()
    }

    var baseBarOrigin by remember { mutableStateOf(Offset.Zero) }
    val barSurfaceLayer = rememberGraphicsLayer()
    val lensItemsSourceLayer = rememberGraphicsLayer()
    val pillGlassState = rememberLiquidGlassLayerState()
    val lensGlassState = rememberLiquidGlassLayerState()
    val lensContentGlassState = rememberLiquidGlassLayerState()
    val pillShapePath = remember { Path() }
    val lensShapePath = remember { Path() }
    val outsideClipPath = remember { Path() }
    val outsideShadowsClipPath = remember { Path() }

    val pillStyle = remember(colors, dark) { LiquidGlassStyle.pill(colors) }
    val lensStyle = remember(colors, dark) { LiquidGlassStyle.lens(colors) }
    val lensContentStyle = remember(colors, dark) { LiquidGlassStyle.lensContent(colors) }
    val restingPlatter = remember(colors, dark) { dockRestingPlatterColor(colors) }
    val offBarColor = if (dark) colors.surfaceContainerHigh else colors.contentCard
    val offSliderBaseColor = if (dark) colors.controlSurface else colors.surfaceContainerHigh
    val offDockShadowSpecs = remember(dark) { dockShadows(dark) }

    fun localPositionToDock(xPx: Float): Float {
        val layout = currentLayout
        val fromStartPx = if (direction > 0f) xPx else barWidthPx - xPx
        val dxDp = (fromStartPx - innerPadPx) / density.density
        val raw = layout.positionOf(dxDp)
        val lastIdx = (count - 1).toFloat()
        return when {
            raw < 0f -> dockRubberBand(raw.toDouble(), DOCK_OVERDRAG.toDouble()).toFloat()
            raw > lastIdx -> lastIdx + dockRubberBand((raw - lastIdx).toDouble(), DOCK_OVERDRAG.toDouble()).toFloat()
            else -> raw
        }
    }

    fun indexOfPosition(pos: Float): Int {
        val layout = currentLayout
        return layout.indexAt(layout.centerAt(pos)).coerceIn(0, count - 1)
    }

    val gesture = Modifier.pointerInput(sections, barWidthPx, contentHeightPx, direction, reduceMotion, liftEnabled, glassEnabled) {
        if (barWidthPx <= 0f || count <= 0) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val pressedSlot = indexOfPosition(localPositionToDock(down.position.x))
            val downDp = Offset(down.position.x / density.density, down.position.y / density.density)
            controller.onPressDown(
                targetIndex = pressedSlot,
                localPosDp = downDp,
                liftEnabled = liftEnabled,
                reduceMotion = reduceMotion,
            )
            val velocityTracker = VelocityTracker().apply {
                addPosition(down.uptimeMillis, down.position)
            }
            var dragging = false
            var released = false
            var activeIndex = pressedSlot
            var lastY = down.position.y
            var lastX = down.position.x
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                lastY = change.position.y
                lastX = change.position.x
                if (!change.pressed) {
                    released = !change.isConsumed
                    change.consume()
                    break
                }
                val dx = change.position.x - down.position.x
                if (!dragging && abs(dx) > viewConfiguration.touchSlop) {
                    dragging = true
                }
                if (dragging) {
                    change.consume()
                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                    val pos = localPositionToDock(change.position.x)
                    val newIdx = indexOfPosition(pos)
                    val overshootPx = change.position.x - change.position.x.coerceIn(0f, barWidthPx)
                    val moveDp = Offset(change.position.x / density.density, change.position.y / density.density)
                    val changed = controller.onDragMove(
                        positionValue = pos,
                        newActiveIndex = newIdx,
                        overshootPx = overshootPx,
                        barHeightPx = contentHeightPx,
                        localPosDp = moveDp,
                        reduceMotion = reduceMotion,
                    )
                    if (changed) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    activeIndex = newIdx
                }
            }

            val commit = released && (dragging || abs(lastY - down.position.y) < contentHeightPx * 1.8f)
            var flingTarget: Int? = null
            if (commit && dragging) {
                val velX = velocityTracker.calculateVelocity().x
                val pitchDp = currentLayout.pitchAt(controller.position)
                val pitchPx = pitchDp * density.density
                val projected = if (pitchPx > 1f && abs(velX) > pitchPx * 6f) {
                    val lead = (velX / pitchPx) * direction * DOCK_FLING_PROJECTION_SEC
                    kotlin.math.round(controller.position + lead).toInt()
                        .coerceIn(activeIndex - 1, activeIndex + 1)
                        .coerceIn(0, count - 1)
                } else {
                    activeIndex
                }
                if (projected != activeIndex) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                flingTarget = projected
            }
            val finalIndex = controller.onRelease(
                commit = commit,
                fallbackIndex = activeIndex,
                flingTargetIndex = flingTarget,
                liftEnabled = liftEnabled,
                reduceMotion = reduceMotion,
            )
            if (commit && finalIndex != currentSelectedIndex) {
                // 弹窗快捷项不会切换路由，松手后把选中指示器归还给原页面。
                if (sections[finalIndex].campusEntry != null) controller.syncSelectedIndex(currentSelectedIndex, reduceMotion)
                currentOnSelected(finalIndex)
            }
            // Keep unused ref suppressed cleanly
            @Suppress("UNUSED_EXPRESSION")
            lastX
        }
    }

    fun resolveLensRectDp(liveLift: Float): Rect {
        val ltr = dockLayout.lensRect(
            position = controller.position,
            stretch = controller.jelly,
            innerHeight = trackHeightDp,
            lift = liveLift,
        )
        val mirrored = if (direction > 0f) {
            ltr
        } else {
            Rect(barSpanDp - ltr.right, ltr.top, barSpanDp - ltr.left, ltr.bottom)
        }
        return mirrored.translate(Offset(innerPadDp, innerPadDp))
    }

    fun Rect.toPxRect(scale: Float): Rect = Rect(
        left * scale,
        top * scale,
        right * scale,
        bottom * scale,
    )

    val pressGrowthFactor = dockPressGrowthOf(maxOf(barWidth.value, contentHeight.value))

    // Outer unscaled wrapper provides layout bounds & pointer hit target.
    Box(
        modifier = Modifier
            .width(barWidth)
            .height(contentHeight)
            .onGloballyPositioned { baseBarOrigin = it.positionInRoot() }
            .then(gesture),
    ) {
        // Whole-dock _PressTransform wraps background glass + platter + icons + lens + lens content
        // so tapping feels cohesive and unified rather than zooming only the backdrop!
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val swellAmount = if (reduceMotion) 0f else controller.swell
                    val stretchPx = if (reduceMotion) 0f else controller.stretchPx
                    val swellScale = 1f + swellAmount * pressGrowthFactor
                    clip = false
                    scaleX = swellScale * (1f + abs(stretchPx) / barWidthPx.coerceAtLeast(1f) * DOCK_PULL_STRETCH)
                    scaleY = swellScale
                    translationX = stretchPx
                    transformOrigin = TransformOrigin.Center
                },
        ) {
            // 1. Background surface (Glass ON Ultra vs Glass OFF Solid) + resting platter + _GlassLens
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        @Suppress("UNUSED_EXPRESSION")
                        backdrop?.revision
                        val liveLift = if (liftEnabled) controller.lift.coerceIn(0f, 1.05f) else 0f
                        val swellAmount = if (reduceMotion) 0f else controller.swell
                        val stretchPx = if (reduceMotion) 0f else controller.stretchPx
                        val swellScale = 1f + swellAmount * pressGrowthFactor
                        val barScaleX = swellScale * (1f + abs(stretchPx) / barWidthPx.coerceAtLeast(1f) * DOCK_PULL_STRETCH)
                        val barScaleY = swellScale
                        val currentLensRectDp = resolveLensRectDp(liveLift)
                        val lensRectPx = currentLensRectDp.toPxRect(this.density)
                        val lensRadiusDp = min(currentLensRectDp.width, currentLensRectDp.height) * 0.5f

                        val barBounds = Rect(0f, 0f, size.width, size.height)
                        val barCornerPx = (barCornerDp * this.density).coerceAtMost(size.height * 0.5f)
                        pillShapePath.rewind()
                        addRoundedSuperellipse(pillShapePath, barBounds, barCornerPx)

                        val lensCornerPx = (lensRadiusDp * this.density)
                            .coerceIn(0f, min(lensRectPx.width, lensRectPx.height) * 0.5f)
                        lensShapePath.rewind()
                        addRoundedSuperellipse(lensShapePath, lensRectPx, lensCornerPx)

                        if (glassEnabled) {
                            val touchGlow = controller.currentTouchGlow()
                            if (liveLift > 0.001f) {
                                // Record dock surface cleanly into barSurfaceLayer so _GlassLens refracts both backdrop AND dock glass!
                                barSurfaceLayer.record(
                                    density = Density(this.density, fontScale),
                                    layoutDirection = layoutDirection,
                                    size = IntSize(ceil(size.width).toInt().coerceAtLeast(1), ceil(size.height).toInt().coerceAtLeast(1)),
                                ) {
                                    drawLiquidGlassPane(
                                        state = pillGlassState,
                                        bounds = barBounds,
                                        cornerRadiusDp = barCornerDp,
                                        style = pillStyle,
                                        backdrop = backdrop,
                                        containerBaseOrigin = baseBarOrigin,
                                        containerSize = size,
                                        containerScale = Offset(barScaleX, barScaleY),
                                        containerTranslation = Offset(stretchPx, 0f),
                                        glow = touchGlow,
                                    )
                                }
                                drawLayer(barSurfaceLayer)
                            } else {
                                drawLiquidGlassPane(
                                    state = pillGlassState,
                                    bounds = barBounds,
                                    cornerRadiusDp = barCornerDp,
                                    style = pillStyle,
                                    backdrop = backdrop,
                                    containerBaseOrigin = baseBarOrigin,
                                    containerSize = size,
                                    containerScale = Offset(barScaleX, barScaleY),
                                    containerTranslation = Offset(stretchPx, 0f),
                                    glow = touchGlow,
                                )
                            }

                            // Resting platter fades away smoothly as the crystal droplet lifts (`1 - lift`).
                            val platterAlpha = (1f - liveLift).coerceIn(0f, 1f) * restingPlatter.alpha
                            if (platterAlpha > 0.002f) {
                                drawPath(
                                    path = lensShapePath,
                                    color = restingPlatter.copy(alpha = platterAlpha),
                                )
                            }

                            // Raised crystal droplet + outside-only shadow.
                            if (liveLift > 0.001f) {
                                drawLiquidGlassPane(
                                    state = lensGlassState,
                                    bounds = lensRectPx,
                                    cornerRadiusDp = lensRadiusDp,
                                    style = lensStyle.scale(liveLift),
                                    backdrop = backdrop,
                                    containerBaseOrigin = baseBarOrigin,
                                    containerSize = size,
                                    containerScale = Offset(barScaleX, barScaleY),
                                    containerTranslation = Offset(stretchPx, 0f),
                                    shadows = lensShadows(dark, liveLift),
                                    extraContent = { drawLayer(barSurfaceLayer) },
                                )
                            }
                        } else {
                            // Glass OFF: solid floating pill with FlClash dockShadows + solid slider pill.
                            drawOutsideOnlyShadows(pillShapePath, outsideShadowsClipPath, barBounds, offDockShadowSpecs)
                            drawPath(pillShapePath, color = offBarColor)

                            val pressOverlay = colors.onSurface.copy(alpha = 0.08f * liveLift)
                            val blendedSlider = Color(
                                red = offSliderBaseColor.red * (1f - pressOverlay.alpha) + pressOverlay.red * pressOverlay.alpha,
                                green = offSliderBaseColor.green * (1f - pressOverlay.alpha) + pressOverlay.green * pressOverlay.alpha,
                                blue = offSliderBaseColor.blue * (1f - pressOverlay.alpha) + pressOverlay.blue * pressOverlay.alpha,
                                alpha = 1f,
                            )
                            drawPath(lensShapePath, color = blendedSlider)
                        }
                    },
            )

            // 2. Interactive / Accessible hit row (`Role.Tab` spans full 62.dp height for touch & occlusion tests).
            DockSlotsLayout(
                layout = dockLayout,
                innerPadDp = innerPadDp,
                modifier = Modifier
                    .fillMaxSize(),
            ) {
                sections.forEachIndexed { index, item ->
                    val interaction = remember(item) { MutableInteractionSource() }
                    val focused by interaction.collectIsFocusedAsState()
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .selectable(
                                selected = index == selectedIndex,
                                interactionSource = interaction,
                                indication = null,
                                role = Role.Tab,
                                onClick = {
                                    if (index != selectedIndex) currentOnSelected(index)
                                },
                            )
                            .focusable(interactionSource = interaction)
                            .then(
                                if (focused && focusRingVisible) {
                                    Modifier.drawWithContent {
                                        val pad = innerPadDp.dp.toPx()
                                        val focusHeight = (size.height - pad * 2f).coerceAtLeast(0f)
                                        val r = focusHeight * 0.5f
                                        drawRoundRect(
                                            color = colors.onSurface.copy(alpha = 0.1f),
                                            topLeft = Offset(0f, pad),
                                            size = Size(size.width, focusHeight),
                                            cornerRadius = CornerRadius(r, r),
                                        )
                                        drawRoundRect(
                                            color = colors.primary,
                                            topLeft = Offset(0f, pad),
                                            size = Size(size.width, focusHeight),
                                            cornerRadius = CornerRadius(r, r),
                                            style = Stroke(2.dp.toPx()),
                                        )
                                        drawContent()
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                    )
                }
            }

            // Outside copy: drawn strictly OUTSIDE lensShapePath so 1.0x gray icons never ghost under magnified primary icons!
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        val liveLift = if (liftEnabled) controller.lift.coerceIn(0f, 1.05f) else 0f
                        val currentLensRectDp = resolveLensRectDp(liveLift)
                        val lensRectPx = currentLensRectDp.toPxRect(this.density)
                        val lensRadiusDp = min(currentLensRectDp.width, currentLensRectDp.height) * 0.5f
                        lensShapePath.rewind()
                        val lensCornerPx = (lensRadiusDp * this.density)
                            .coerceIn(0f, min(lensRectPx.width, lensRectPx.height) * 0.5f)
                        addRoundedSuperellipse(lensShapePath, lensRectPx, lensCornerPx)
                        outsideClipPath.rewind()
                        outsideClipPath.fillType = PathFillType.EvenOdd
                        val outerRect = Rect(-32f, -32f, size.width + 32f, size.height + 32f)
                        outsideClipPath.addRect(outerRect)
                        outsideClipPath.addPath(lensShapePath)
                        clipPath(outsideClipPath) {
                            this@drawWithContent.drawContent()
                        }
                    },
            ) {
                DockTabItemsRow(
                    sections = sections,
                    layout = dockLayout,
                    innerPadDp = innerPadDp,
                    itemScaleProvider = null,
                    tint = colors.onSurfaceVariant,
                    labelStyle = effectiveLabelStyle,
                )
            }

            // 3. Inside-lens magnified primary copy (`_LensContent`):
            //    When Glass ON + lifted -> warped via `LiquidGlassStyle.lensContent` + magnified `1 + 0.16 * lift`.
            //    Otherwise -> magnified `1 + 0.16 * lift` (equals 1.0 at rest), clipped cleanly to `lensShapePath`.
            val shaderAvailable = supportsLiquidGlassRuntimeShader()
            val insideTint = if (glassEnabled && !shaderAvailable) {
                val b = lensContentStyle.brightness
                Color(
                    red = min(colors.primary.red * b, 1f),
                    green = min(colors.primary.green * b, 1f),
                    blue = min(colors.primary.blue * b, 1f),
                    alpha = colors.primary.alpha,
                )
            } else {
                colors.primary
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clearAndSetSemantics {}
                    .drawWithContent {
                        val liveLift = if (liftEnabled) controller.lift.coerceIn(0f, 1.05f) else 0f
                        val currentLensRectDp = resolveLensRectDp(liveLift)
                        val lensRectPx = currentLensRectDp.toPxRect(this.density)
                        val lensRadiusDp = min(currentLensRectDp.width, currentLensRectDp.height) * 0.5f
                        lensShapePath.rewind()
                        val lensCornerPx = (lensRadiusDp * this.density)
                            .coerceIn(0f, min(lensRectPx.width, lensRectPx.height) * 0.5f)
                        addRoundedSuperellipse(lensShapePath, lensRectPx, lensCornerPx)
                        val useShaderContentWarp = glassEnabled && liveLift > 0.001f && shaderAvailable
                        if (useShaderContentWarp) {
                            lensItemsSourceLayer.record {
                                this@drawWithContent.drawContent()
                            }
                            drawLiquidGlassPane(
                                state = lensContentGlassState,
                                bounds = lensRectPx,
                                cornerRadiusDp = lensRadiusDp,
                                style = lensContentStyle.scale(liveLift),
                                backdrop = null,
                                containerBaseOrigin = baseBarOrigin,
                                pureContentOnly = true,
                                extraContent = { drawLayer(lensItemsSourceLayer) },
                            )
                        } else {
                            clipPath(lensShapePath, clipOp = ClipOp.Intersect) {
                                this@drawWithContent.drawContent()
                            }
                        }
                    },
            ) {
                DockTabItemsRow(
                    sections = sections,
                    layout = dockLayout,
                    innerPadDp = innerPadDp,
                    itemScaleProvider = {
                        val liveLift = if (liftEnabled) controller.lift.coerceIn(0f, 1.05f) else 0f
                        1f + DOCK_LENS_MAGNIFY * liveLift
                    },
                    tint = insideTint,
                    labelStyle = effectiveLabelStyle,
                )
            }
        }
    }
}

@Composable
private fun DockSlotsLayout(
    layout: DockLayout,
    innerPadDp: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val totalWidth = constraints.maxWidth
        val totalHeight = constraints.maxHeight
        val startPx = ((innerPadDp + layout.inset) * density).roundToInt().coerceIn(0, totalWidth / 2)
        val availablePx = (totalWidth - startPx * 2).coerceAtLeast(0)
        val sumDp = layout.cells.sum().coerceAtLeast(1e-4f)
        val xEdges = IntArray(measurables.size + 1)
        var accDp = 0f
        xEdges[0] = startPx
        for (i in measurables.indices) {
            accDp += layout.cells.getOrElse(i) { 0f }
            val frac = (accDp / sumDp).coerceIn(0f, 1f)
            xEdges[i + 1] = startPx + (availablePx * frac).roundToInt()
        }
        val placeables = measurables.mapIndexed { index, measurable ->
            val cellW = (xEdges[index + 1] - xEdges[index]).coerceAtLeast(0)
            measurable.measure(Constraints.fixed(cellW, totalHeight))
        }
        layout(totalWidth, totalHeight) {
            placeables.forEachIndexed { index, placeable ->
                placeable.placeRelative(x = xEdges[index], y = 0)
            }
        }
    }
}

@Composable
private fun DockTabItemsRow(
    sections: List<AppSection>,
    layout: DockLayout,
    innerPadDp: Float,
    itemScaleProvider: (() -> Float)?,
    tint: Color,
    labelStyle: androidx.compose.ui.text.TextStyle,
) {
    DockSlotsLayout(
        layout = layout,
        innerPadDp = innerPadDp,
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = innerPadDp.dp),
    ) {
        sections.forEach { item ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        clip = false
                        val itemScale = itemScaleProvider?.invoke() ?: 1f
                        if (itemScale != 1f) {
                            scaleX = itemScale
                            scaleY = itemScale
                            transformOrigin = TransformOrigin.Center
                        }
                    }
                    .padding(start = DOCK_LABEL_INSET_DP.dp, end = DOCK_LABEL_INSET_DP.dp, bottom = DOCK_CONTENT_LIFT_DP.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(DOCK_LABEL_GAP_DP.dp, Alignment.CenterVertically),
                ) {
                    CompositionLocalProvider(LocalContentColor provides tint) {
                        Box(Modifier.size(DOCK_ICON_SIZE_DP.dp), contentAlignment = Alignment.Center) {
                            CompactTabIcon(item)
                        }
                    }
                    Text(
                        text = item.title,
                        style = labelStyle,
                        color = tint,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** 底部导航图标：与登录页密码眼睛一致用 Canvas 绘制，不引入图标库依赖。 */
@Composable
internal fun CompactTabIcon(section: AppSection) {
    when (section) {
        AppSection.CAMPUS_CARD -> return CampusCardTileIcon()
        AppSection.CAMPUS_NETWORK -> return NetworkTileIcon()
        AppSection.ELECTRICITY -> return ElectricityTileIcon()
        else -> Unit
    }
    val color = LocalContentColor.current
    Canvas(modifier = Modifier.size(24.dp)) {
        val strokeWidth = 1.8.dp.toPx()
        when (section) {
            AppSection.HOME -> {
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
            AppSection.HOMEWORK, AppSection.CITEL, AppSection.ASSIGNMENTS, AppSection.MANUAL_ASSIGNMENTS -> {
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
            AppSection.LIBRARY_SEATS -> {
                // 自习室座位/书桌图标：椅背、座面与桌腿，简洁高辨识。
                drawRoundRect(
                    color = color,
                    topLeft = Offset(6.dp.toPx(), 4.dp.toPx()),
                    size = Size(12.dp.toPx(), 8.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                    style = Stroke(width = strokeWidth),
                )
                drawLine(color, Offset(4.5.dp.toPx(), 14.5.dp.toPx()), Offset(19.5.dp.toPx(), 14.5.dp.toPx()), strokeWidth, cap = StrokeCap.Round)
                drawLine(color, Offset(7.dp.toPx(), 14.5.dp.toPx()), Offset(7.dp.toPx(), 20.dp.toPx()), strokeWidth, cap = StrokeCap.Round)
                drawLine(color, Offset(17.dp.toPx(), 14.5.dp.toPx()), Offset(17.dp.toPx(), 20.dp.toPx()), strokeWidth, cap = StrokeCap.Round)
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
                for (x in listOf(8f, 16f)) for (y in listOf(7f, 12f)) drawCircle(color, 1.dp.toPx(), Offset(x.dp.toPx(), y.dp.toPx()))
                drawRect(color, Offset(10.dp.toPx(), 16.dp.toPx()), Size(4.dp.toPx(), 5.dp.toPx()), style = Stroke(strokeWidth))
            }
            AppSection.SETTINGS -> {
                drawCircle(color, 7.dp.toPx(), style = Stroke(strokeWidth))
                drawCircle(color, 2.5.dp.toPx(), style = Stroke(strokeWidth))
                for (i in 0..7) {
                    val angle = i * PI / 4
                    drawLine(
                        color,
                        center + Offset((7 * kotlin.math.cos(angle)).toFloat().dp.toPx(), (7 * kotlin.math.sin(angle)).toFloat().dp.toPx()),
                        center + Offset((10 * kotlin.math.cos(angle)).toFloat().dp.toPx(), (10 * kotlin.math.sin(angle)).toFloat().dp.toPx()),
                        strokeWidth,
                    )
                }
            }
            AppSection.PLAYBACK -> {
                drawRoundRect(color, Offset(3.dp.toPx(), 5.dp.toPx()), Size(18.dp.toPx(), 14.dp.toPx()), CornerRadius(3.dp.toPx()), style = Stroke(strokeWidth))
                val triangle = Path().apply {
                    moveTo(10.dp.toPx(), 9.dp.toPx())
                    lineTo(15.5.dp.toPx(), 12.dp.toPx())
                    lineTo(10.dp.toPx(), 15.dp.toPx())
                    close()
                }
                drawPath(triangle, color)
            }
            AppSection.COURSEWARE, AppSection.REPORT_CARD_DOWNLOAD, AppSection.CHANGELOG -> {
                drawRoundRect(color, Offset(5.dp.toPx(), 3.dp.toPx()), Size(14.dp.toPx(), 18.dp.toPx()), CornerRadius(2.dp.toPx()), style = Stroke(strokeWidth))
                for (y in listOf(8f, 12f, 16f)) drawLine(color, Offset(8.dp.toPx(), y.dp.toPx()), Offset(16.dp.toPx(), y.dp.toPx()), strokeWidth)
                if (section == AppSection.COURSEWARE) drawLine(color, Offset(3.dp.toPx(), 6.dp.toPx()), Offset(3.dp.toPx(), 20.dp.toPx()), strokeWidth)
            }
            else -> {
                val radius = 1.7.dp.toPx()
                val cy = size.height / 2
                drawCircle(color, radius, Offset(5.5.dp.toPx(), cy))
                drawCircle(color, radius, Offset(size.width / 2, cy))
                drawCircle(color, radius, Offset(size.width - 5.5.dp.toPx(), cy))
            }
        }
    }
}
