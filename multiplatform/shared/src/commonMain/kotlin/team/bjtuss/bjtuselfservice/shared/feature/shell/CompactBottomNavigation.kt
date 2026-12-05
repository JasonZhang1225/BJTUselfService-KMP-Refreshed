package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.feature.common.expressivePress
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberContentMotion
import kotlin.math.PI
import kotlin.math.roundToInt

/** 紧凑底栏胶囊内容高度；每个入口在胶囊里固定 ≥48.dp 触区。 */
internal val CompactBottomBarContentHeight = 64.dp

/** 胶囊与屏幕底边的悬浮间距。 */
internal val CompactBottomBarBottomGap = 8.dp

/** 胶囊的左右外边距：悬浮而不是铺满整条。 */
internal val CompactBottomBarHorizontalMargin = 12.dp

/**
 * 首帧尚未拿到实测高度时的稳定 fallback：
 * 胶囊内容 + 悬浮间距 + 系统导航栏安全区，与实测完整遮挡高度同构。
 */
internal fun estimatedCompactBottomBarInset(systemInset: Dp): Dp =
    CompactBottomBarContentHeight + CompactBottomBarBottomGap + maxOf(systemInset, 0.dp)

/**
 * 紧凑底栏：悬浮磨砂胶囊。
 *
 * - 入口来源仍是 `bottomNavSections()`（含「物理在线」隐藏与自定义顺序），一级 tab 切换时实例不销毁；
 * - Android / 桌面用 [FrostedChromeSurface]（半透明主题 tint + 0.75.dp 顶部高光 + 轻阴影），
 *   开启「减少透明度」或「增强对比度」时自动退回高对比实色；
 * - 选中指示器是一枚共享的 X 轴滑动胶囊，按各入口实测横坐标与宽度滑移，减少动态效果时瞬切；
 * - 每个入口固定 ≥48.dp 触区，按压走 [expressivePress]（无矩形水波纹）；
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
    val motion = rememberContentMotion()
    val reduceMotion = LocalReduceMotion.current
    val colors = MaterialTheme.colorScheme
    val itemBounds = remember { mutableStateMapOf<Int, Rect>() }
    val selectedIndex = sections.indexOfFirst { item ->
        if (item == AppSection.MORE) section !in sections || section == AppSection.MORE else section == item
    }.coerceAtLeast(0)
    val indicatorX = remember { Animatable(0f) }
    val indicatorWidth = remember { Animatable(0f) }
    val targetBounds = itemBounds[selectedIndex]
    LaunchedEffect(targetBounds, reduceMotion) {
        val rect = targetBounds ?: return@LaunchedEffect
        if (indicatorWidth.value <= 0f || reduceMotion) {
            indicatorX.snapTo(rect.left)
            indicatorWidth.snapTo(rect.width)
        } else {
            // 共享指示器从当前值带着速度重指向，连续点按不会先闪回再滑过去。
            coroutineScope {
                launch { indicatorX.animateTo(rect.left, motion.scheme.fastSpatialSpec()) }
                launch { indicatorWidth.animateTo(rect.width, motion.scheme.fastSpatialSpec()) }
            }
        }
    }
    val horizontalInsetPx = with(density) { 4.dp.toPx() }
    val verticalInsetPx = with(density) { 6.dp.toPx() }
    Column(
        // onSizeChanged 放在最外层：回报的是「胶囊 + 悬浮间距 + 系统安全区」的完整遮挡高度。
        modifier = modifier.onSizeChanged { size -> onMeasuredHeight(with(density) { size.height.toDp() }) }
            .fillMaxWidth()
            // 系统导航栏/手势条安全区由底栏自己消费，壳层净空不再二次叠加。
            .windowInsetsPadding(WindowInsets.bottomSystemBars)
            .padding(
                start = CompactBottomBarHorizontalMargin,
                end = CompactBottomBarHorizontalMargin,
                bottom = CompactBottomBarBottomGap,
            ),
    ) {
        FrostedChromeSurface(
            role = FrostedChromeRole.FLOATING_BAR,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(Modifier.fillMaxWidth().height(CompactBottomBarContentHeight)) {
                if (targetBounds != null && indicatorWidth.value > 0f) {
                    Box(
                        Modifier
                            .offset { IntOffset((indicatorX.value + horizontalInsetPx).roundToInt(), verticalInsetPx.roundToInt()) }
                            .width(with(density) { (indicatorWidth.value - 2 * horizontalInsetPx).coerceAtLeast(0f).toDp() })
                            .height(CompactBottomBarContentHeight - 12.dp)
                            .background(colors.secondaryContainer, ExpressiveCorners.capsule),
                    )
                }
                Row(Modifier.fillMaxSize()) {
                    sections.forEachIndexed { index, item ->
                        CompactBottomBarItem(
                            item = item,
                            selected = index == selectedIndex,
                            enabled = true,
                            onClick = { onSectionSelected(item) },
                            onMeasured = { rect -> itemBounds[index] = rect },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.CompactBottomBarItem(
    item: AppSection,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onMeasured: (Rect) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val ink = when {
        selected -> colors.onSecondaryContainer
        else -> colors.onSurfaceVariant
    }
    Box(
        modifier = Modifier.weight(1f).fillMaxHeight()
            .onGloballyPositioned { onMeasured(it.boundsInParent()) }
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
                .expressivePress(interaction, ExpressiveCorners.capsule, ExpressivePressSize.CONTROL, enabled, ink = ink)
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
