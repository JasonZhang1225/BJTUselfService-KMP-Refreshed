package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.LocalReduceTransparency
import team.bjtuss.bjtuselfservice.shared.feature.common.ElasticPressTokens
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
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

/**
 * 底栏动效参数，逐项对齐 FlClash `plugins/prism_ui/lib/navigation_dock.dart`：
 *
 * - `_pressSpring`(stiffness 311 / ratio 0.593) ——按下的柔润弹力；
 * - `_followSpring`(stiffness 1024 / ratio 0.9) ——透镜跟手滑移；
 * - `_travelSpring`(400ms, bounce 0.15) ——点击切换时透镜的落定；
 * - `_liftSpring`(250ms) ——按下时透镜抬起；
 * - `_jellySpring`(stiffness 100 / ratio 0.4) ——滑动时的果冻拉伸 / 挤压；
 * - `_settleSpring`(500ms, bounce 0.32) ——松手后兜住过冲；
 * - `_pressGrowth`、`_lensGrowth = 8`、`_lensMagnify = 0.16`、`_jellyStretch = 0.2`、`_jellySquash = 0.15`、
 *   `_jellyAspect = 1.4`、`_overdrag = 0.35`。
 */
internal object FloatingBarTokens {
    /** `_pressSpring`。 */
    val press: AnimationSpec<Float> = spring(dampingRatio = 0.593f, stiffness = 311f)

    /** `_followSpring`：跟手但不晃。 */
    val follow: AnimationSpec<Float> = spring(dampingRatio = 0.9f, stiffness = 1024f)

    /** `_travelSpring`：落定，允许一点点回弹。 */
    val travel: AnimationSpec<Float> = spring(dampingRatio = 0.85f, stiffness = 320f)

    /** `_liftSpring`：抬起。 */
    val lift: AnimationSpec<Float> = spring(dampingRatio = 0.92f, stiffness = 620f)

    /** `_jellySpring`。 */
    val jelly: AnimationSpec<Float> = spring(dampingRatio = 0.4f, stiffness = 100f)

    /** `_settleSpring`：松手兜住过冲。 */
    val settle: AnimationSpec<Float> = spring(dampingRatio = 0.68f, stiffness = 260f)

    /** `_lensGrowth * 2`：透镜抬起时的最大膨胀（FlClash 为 16.dp，本仓胶囊更矮取 8.dp）。 */
    val lensGrowth: Dp = 8.dp

    /** `_jellyAspect`。 */
    const val jellyAspect: Float = 1.4f

    /** `_jellyStretch / _jellySquash` 的合成上限。 */
    const val jellyStretch: Float = 0.2f

    /** `_overdrag`：拖出边界时透镜的橡胶位移（以「一个入口」为单位）。 */
    const val overdrag: Float = 0.35f

    /** 一次拖动里每 px 位移折算成多少果冻形变。 */
    fun jellyOf(deltaX: Float, cellPx: Float): Float {
        if (cellPx <= 0f) return 0f
        return (deltaX / cellPx).coerceIn(-0.6f, 0.6f) * jellyStretch
    }
}

/**
 * 紧凑底栏：可滑动的液态玻璃胶囊，机制照抄 FlClash `plugins/prism_ui/lib/navigation_dock.dart`。
 *
 * - 外层是可交互的滑动玻璃透镜：按住即膨胀抬起（`_pressSpring` + `_lensGrowth`），
 *   左右拖动时透镜实时跟手滑移（`_followSpring`）、按速度产生果冻拉伸 / 挤压（`_jellySpring`），
 *   拖过边界时按 `_rubberBand(overshoot, _overdrag)` 阻尼收敛；松手按 `_travelSpring` 落定并切 Tab；
 * - 静止时透镜是一枚干净的高透玻璃（顶部镜面高光 + 0.67.dp 折边 + 底部 4.5% 暗角），
 *   不再是扁平紫色块；外层胶囊同样只画外部柔和环境影，阴影绝不透进半透明内部；
 * - 2–3 个入口时胶囊自然收束居中（单入口 ≤ [CompactBottomBarMaxItemExtent]），4 个以上铺满宽度；
 * - 每个入口固定 ≥48.dp 触区，单击仍由 `selectable` 负责（拖拽时消费手势，不会误触）；
 * - 「减少透明度 / 增强对比度」退实色；「减少动态效果」关闭果冻与过冲、直接切换；
 * - 量到的高度包含系统导航栏安全区与悬浮间距，作为壳层唯一的底栏净空来源。
 *
 * iOS 紧凑分支不使用本组件（系统 `UITabBar` 负责），也绝不调用磨砂壳。
 */
@Composable
internal fun CompactBottomNavigation(
    section: AppSection,
    sections: List<AppSection>,
    onSectionSelected: (AppSection) -> Unit,
    modifier: Modifier = Modifier,
    onMeasuredHeight: (Dp) -> Unit = {},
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
    onSelected: (Int) -> Unit,
) {
    val density = LocalDensity.current
    val reduceMotion = LocalReduceMotion.current
    val reduceTransparency = LocalReduceTransparency.current
    val increasedContrast = rememberPlatformIncreasedContrast()
    val solidLens = frostedChromeIsSolid(reduceTransparency, increasedContrast)
    val colors = MaterialTheme.colorScheme
    val count = sections.size
    val innerPad = CompactBottomBarInnerPadding
    val innerPadPx = with(density) { innerPad.toPx() }
    val trackWidth = (barWidth - innerPad * 2).coerceAtLeast(0.dp)
    val lensHeight = (contentHeight - innerPad * 2).coerceAtLeast(48.dp)
    val cellWidth = if (count > 0) trackWidth * (1f / count) else trackWidth
    val cellWidthPx = with(density) { cellWidth.toPx() }
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentOnSelected by rememberUpdatedState(onSelected)
    val contentHeightPx = with(density) { contentHeight.toPx() }
    val dockMaxPullXPx = with(density) { 6.dp.toPx() }
    val dockMaxPullYPx = with(density) { 4.dp.toPx() }
    // 透镜位置以「入口序号」为单位，动画值只在绘制/布局阶段读，不触发内容重组。
    val position = remember { Animatable(selectedIndex.toFloat()) }
    val lift = remember { Animatable(0f) }
    val jelly = remember { Animatable(0f) }
    // 整个背景底栏本体的 Q 弹膨胀与阻尼偏移（对齐 FlClash `ElasticPress` / `_PressTransform`）。
    val dockSwell = remember { Animatable(0f) }
    val dockPullX = remember { Animatable(0f) }
    val dockPullY = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var activeIndex by remember { mutableStateOf(selectedIndex) }
    // 普通点击 / 键盘切换：透镜顺滑移向目标，不再在原地把它压扁成椭圆。
    LaunchedEffect(selectedIndex, reduceMotion) {
        activeIndex = selectedIndex
        if (reduceMotion) position.snapTo(selectedIndex.toFloat())
        else position.animateTo(selectedIndex.toFloat(), FloatingBarTokens.travel)
    }

    fun positionOf(xPx: Float): Float {
        if (cellWidthPx <= 0f || count <= 0) return 0f
        val raw = (xPx - innerPadPx) / cellWidthPx - 0.5f
        val last = (count - 1).toFloat()
        return when {
            raw < 0f -> ElasticPressTokens.rubberBand(raw, FloatingBarTokens.overdrag)
            raw > last -> last + ElasticPressTokens.rubberBand(raw - last, FloatingBarTokens.overdrag)
            else -> raw
        }
    }

    fun indexOf(p: Float): Int = p.roundToInt().coerceIn(0, count - 1)

    val gesture = Modifier.pointerInput(count, cellWidthPx, innerPadPx, reduceMotion) {
        if (count <= 0 || cellWidthPx <= 0f) return@pointerInput
        awaitEachGesture {
            // Initial 通道：统一接管拖拽与点击，始终读取最新的 currentSelectedIndex / currentOnSelected，
            // 彻底根治旧闭包导致「拖到最右不切页」和「有时点不动」的问题；selectable 仍保留给读屏与键盘焦点。
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val pressedIndex = indexOf(positionOf(down.position.x))
            activeIndex = pressedIndex
            if (reduceMotion) {
                scope.launch { position.snapTo(pressedIndex.toFloat()) }
            } else {
                scope.launch { dockSwell.animateTo(1f, FloatingBarTokens.press) }
                scope.launch { lift.animateTo(1f, FloatingBarTokens.lift) }
                scope.launch { position.animateTo(pressedIndex.toFloat(), FloatingBarTokens.travel) }
            }
            var dragging = false
            var releasedCleanly = false
            var lastX = down.position.x
            var lastY = down.position.y
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                lastX = change.position.x
                lastY = change.position.y
                if (!change.pressed) {
                    releasedCleanly = true
                    // 消费抬起事件，由本手势统一触发一次切换，避免既可能被吞又可能双触发。
                    change.consume()
                    break
                }
                val totalDx = change.position.x - down.position.x
                val totalDy = change.position.y - down.position.y
                if (!dragging && abs(totalDx) > viewConfiguration.touchSlop) {
                    dragging = true
                }
                if (!reduceMotion) {
                    scope.launch { dockPullX.snapTo(ElasticPressTokens.rubberBand(totalDx * 0.25f, dockMaxPullXPx)) }
                    scope.launch { dockPullY.snapTo(ElasticPressTokens.rubberBand(totalDy * 0.25f, dockMaxPullYPx)) }
                }
                if (dragging) {
                    change.consume()
                    val target = positionOf(change.position.x)
                    val index = indexOf(target)
                    if (index != activeIndex) activeIndex = index
                    if (reduceMotion) {
                        scope.launch { position.snapTo(target) }
                    } else {
                        scope.launch { position.animateTo(target, FloatingBarTokens.follow) }
                        scope.launch {
                            jelly.animateTo(
                                (FloatingBarTokens.jellyOf(change.position.x - change.previousPosition.x, cellWidthPx))
                                    .coerceIn(-0.035f, 0.035f),
                                FloatingBarTokens.jelly,
                            )
                        }
                    }
                }
            }
            val insideVertically = abs(lastY - down.position.y) < contentHeightPx * 1.8f
            val finalIndex = when {
                dragging -> indexOf(positionOf(lastX))
                releasedCleanly && insideVertically -> pressedIndex
                else -> currentSelectedIndex
            }
            activeIndex = finalIndex
            if (releasedCleanly && (dragging || insideVertically) && finalIndex != currentSelectedIndex) {
                currentOnSelected(finalIndex)
            }
            if (!reduceMotion) {
                scope.launch {
                    if (dockSwell.value < 0.55f) {
                        dockSwell.animateTo(0.88f, androidx.compose.animation.core.tween(48))
                    }
                    dockSwell.animateTo(0f, FloatingBarTokens.settle)
                }
                scope.launch { dockPullX.animateTo(0f, FloatingBarTokens.settle) }
                scope.launch { dockPullY.animateTo(0f, FloatingBarTokens.settle) }
                scope.launch { lift.animateTo(0f, FloatingBarTokens.settle) }
                scope.launch { jelly.animateTo(0f, FloatingBarTokens.jelly) }
                scope.launch {
                    position.animateTo(finalIndex.toFloat(), FloatingBarTokens.travel)
                }
            } else {
                scope.launch { position.snapTo(finalIndex.toFloat()) }
            }
        }
    }

    Box(
        modifier = Modifier
            .width(barWidth)
            .height(contentHeight)
            .graphicsLayer {
                if (!reduceMotion) {
                    // 整条背景底栏随按压/拖拽明显 Q 弹膨胀（+4.5%）并轻跟手偏移。
                    val dockScale = 1f + 0.045f * dockSwell.value
                    scaleX = dockScale
                    scaleY = dockScale
                    translationX = dockPullX.value
                    translationY = dockPullY.value
                }
            },
    ) {
        // 1. 底部胶囊：类液态玻璃，阴影只在外圈；点击与拖动时随整个底栏一起 Q 弹微涨。
        FrostedChromeSurface(
            role = FrostedChromeRole.FLOATING_BAR,
            shape = ExpressiveCorners.capsule,
            modifier = Modifier.fillMaxSize(),
        ) {}
        // 2. 选中透镜：四周留 4.dp 内距；按住/拖拽时明显膨胀抬起（等比放大至 ~1.24x，肉眼可见越出底栏上下缘，
        //    复刻 FlClash `_lensGrowth = 8` 每侧 +8.dp 的凸面玻璃泡泡），绝不压扁成椭圆。
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .width(cellWidth)
                .height(lensHeight)
                .graphicsLayer {
                    translationX = innerPadPx + (position.value + 0.5f) * cellWidthPx - size.width / 2f
                    val liftValue = lift.value.coerceIn(0f, 1.15f)
                    val magnify = 1f + 0.24f * liftValue
                    val vBias = if (reduceMotion) 0f else abs(jelly.value).coerceIn(0f, 0.035f)
                    scaleX = magnify * (1f + vBias)
                    scaleY = magnify * (1f - vBias * 0.25f)
                },
        ) {
            // 静止时是一枚干净的二调内衬（选中项必须一眼可辨），按住/拖动时它让位给高透液态玻璃透镜，
            // 与 FlClash `_Lens` 的 platter 随 lift 淡出、`_GlassLens` 随 lift 亮起是同一套交接。
            val liftValue = if (reduceMotion) 0f else lift.value.coerceIn(0f, 1f)
            Box(
                Modifier.fillMaxSize().background(
                    colors.secondaryContainer.copy(alpha = 0.92f * (1f - liftValue)),
                    ExpressiveCorners.capsule,
                ),
            )
            if (!solidLens) {
                GlassLensSurface(
                    modifier = Modifier.fillMaxSize(),
                    shape = ExpressiveCorners.capsule,
                    lift = liftValue,
                )
            }
        }
        // 3. 入口：水平内缩 4.dp 与透镜轨道严格对齐；玻璃透镜滑过时图标与文字同步轻微光学放大（_lensMagnify）。
        Row(
            Modifier.fillMaxSize().then(gesture).padding(horizontal = innerPad),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            sections.forEachIndexed { index, item ->
                CompactBottomBarItem(
                    item = item,
                    index = index,
                    position = position,
                    lift = lift,
                    reduceMotion = reduceMotion,
                    selected = index == activeIndex,
                    enabled = true,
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
    position: Animatable<Float, *>,
    lift: Animatable<Float, *>,
    reduceMotion: Boolean,
    selected: Boolean,
    enabled: Boolean,
    solidLens: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val ink = when {
        !enabled -> colors.onSurfaceVariant.copy(alpha = 0.38f)
        selected && solidLens -> colors.onSecondaryContainer
        selected -> colors.onSurface
        else -> colors.onSurfaceVariant
    }
    Box(
        modifier = Modifier.weight(1f).fillMaxHeight()
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Tab,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    if (!reduceMotion) {
                        val proximity = (1f - abs(position.value - index)).coerceIn(0f, 1f)
                        val lensScale = 1f + 0.14f * lift.value.coerceIn(0f, 1f) * proximity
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
