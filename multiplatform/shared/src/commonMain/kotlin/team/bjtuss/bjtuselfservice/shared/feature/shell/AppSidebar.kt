package team.bjtuss.bjtuselfservice.shared.feature.shell

import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.LocalWindowMaterialActive
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.zIndex
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.auth.StudentProfile
import team.bjtuss.bjtuselfservice.shared.feature.common.expressivePress
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberContentMotion

/** 侧栏右缘分隔线（FlClash `Surface(shape: BorderDirectional(end: Divider...)`）。 */
internal val SidebarDividerWidth = 0.5.dp

/** 原生材质透出时，侧栏叠加的极轻主题色遮罩（规格 6%–10%），保留主题色调统一。 */
internal const val SidebarMaterialTintAlpha = 0.08f

/** 原生材质透出时右缘改用 1.dp 克制分割线，避免 0.5.dp 在壁纸纹理上发虚。 */
internal val SidebarMaterialDividerWidth = 1.dp

private val SidebarGutter = 10.dp
private val SidebarIndicatorInset = 3.dp

/**
 * 侧栏底色：材质生效时只铺 8% 主题色遮罩——macOS 上让 NSVisualEffectView 透出来；
 * Windows 的装饰窗口无法逐像素透明，遮罩叠在 pageCanvas 实色上表达云母配色。
 * 关闭或后端不支持时恢复原来的实色 `surfaceContainerLow`，零视觉回归。
 */
internal fun sidebarBackgroundColor(colors: ColorScheme, materialActive: Boolean): Color =
    if (materialActive) colors.primary.copy(alpha = SidebarMaterialTintAlpha) else colors.surfaceContainerLow

internal fun sidebarDividerWidth(materialActive: Boolean): Dp =
    if (materialActive) SidebarMaterialDividerWidth else SidebarDividerWidth

internal val SidebarExpandedWidth = 228.dp
internal val SidebarCollapsedWidth = 74.dp

/**
 * 折叠态下收起按钮的圆心，**相对于侧栏内容区左缘**（内容区已被 [SidebarGutter] 缩进）。
 *
 * 菜单图标在侧栏坐标里的圆心是 37.dp（gutter 10 + 行内左留白 13 + 24.dp 图标框的一半，
 * 3x 密度下语义框实测 37），扣掉内容区缩进 10.dp 即 27.dp。折叠时收起按钮、菜单图标、
 * 账号头像三者圆心必须落在同一条竖线上，这是 FlClash 折叠轨的外观。
 */
internal val SidebarCollapsedIconCenter = 27.dp

/**
 * 展开态下收起按钮的圆心：**相对于侧栏内容区左缘**（内容区已被 [SidebarGutter] 缩进）。
 * 内容宽 = 228 − 2×10 = 208，按钮视觉 40.dp，所以圆心在 208 − 20 = 188。
 */
internal val SidebarExpandedToggleCenter = SidebarExpandedWidth - SidebarGutter * 2 - 20.dp

/**
 * 侧栏展开 / 收起的时长，对照 FlClash `plugins/prism_ui/lib/sidebar.dart:29
 * _expandDuration = 250ms`（`Easing.standard`）。本仓窗口更宽、内容更多，
 * 取规格给的 280ms，让主内容区每一次平移都看得见。
 */
internal const val SidebarResizeMillis = 280

internal fun sidebarWidth(expanded: Boolean): Dp = if (expanded) SidebarExpandedWidth else SidebarCollapsedWidth

/** 展开进度 0..1 对应的真实宽度。 */
internal fun sidebarWidthAtProgress(progress: Float): Dp {
    val clamped = progress.coerceIn(0f, 1f)
    return SidebarCollapsedWidth + (SidebarExpandedWidth - SidebarCollapsedWidth) * clamped
}

/** 展开进度 0..1，宽度与文字透明度都从它派生（FlClash `_SidebarPane.progress`）。 */
internal fun sidebarExpandProgress(width: Dp): Float {
    val span = (SidebarExpandedWidth - SidebarCollapsedWidth).value
    if (span <= 0f) return 1f
    return ((width.value - SidebarCollapsedWidth.value) / span).coerceIn(0f, 1f)
}

/** FlClash `_SidebarPane`：`((progress - 0.4) / 0.6).clamp(0, 1)`，文字比宽度更晚出现。 */
internal fun sidebarLabelAlpha(progress: Float): Float = ((progress - 0.4f) / 0.6f).coerceIn(0f, 1f)

private data class SidebarItemBounds(val top: Float, val height: Float)

/**
 * 宽屏 / 平板左侧导航轨。
 *
 * 结构照抄 FlClash `plugins/prism_ui/lib/sidebar.dart:NavigationSidebar`
 * + `lib/manager/app_manager.dart:AppSidebarContainer`：
 *
 * - 侧栏**真实宽度**随动画连续变化（`SizedBox(width: lerpDouble(compact, expanded, progress))`），
 *   父级 `Row` 因而每帧重排，右侧主内容区**连续平移**，不再一次性硬跳、也不会闪现跳位；
 * - 内部条目按展开宽度排一次版（FlClash `_DestinationRow` 的 `OverflowBox`），
 *   动画期间只裁切不重排，图标锚点因此绝不跳动；每条菜单胶囊、选中滑块、账号卡
 *   的外形随实时宽度**平滑拉伸 / 缩短**；
 * - 文字按 `((progress - 0.4) / 0.6)` 淡入淡出、单行不换行；
 * - 通高贴边：上 / 下贴齐窗口，只由侧栏内部消费一次系统安全区，
 *   右缘一条 [SidebarDividerWidth] 分隔线（`surfaceContainerLow` vs `pageCanvas` 层级差），
 *   不再是一张四周浮空的大圆角卡片。
 */
@Composable
internal fun AppSidebar(
    profile: StudentProfile,
    section: AppSection,
    showPhyVlab: Boolean,
    sections: List<AppSection> = bottomNavSections(showPhyVlab),
    onSectionSelected: (AppSection) -> Unit,
    modifier: Modifier,
    expanded: Boolean = true,
    onExpandedChange: (Boolean) -> Unit = {},
    /**
     * 渲染 / 测试用：把宽度钉死在这个展开进度（0 = 收起 74.dp，1 = 展开 228.dp），不播放动画。
     * 用来验证中间态（如 50%）的连续拉伸：条目不允许重叠、溢出或跳动。
     */
    resizeProgress: Float? = null,
    /**
     * 桌面宽屏原生标题栏/红黄绿灯的安全区。加在侧栏内部而非布局外：
     * 侧栏底色继续通高，品牌行和折叠按钮整体下移，分隔线从 y=0 连续到底。
     */
    topChromeInset: Dp = 0.dp,
) {
    val motion = rememberContentMotion()
    val colors = MaterialTheme.colorScheme
    val materialActive = LocalWindowMaterialActive.current
    val scroll = rememberScrollState()
    val targetWidth = sidebarWidth(expanded)
    val visualWidth = animateDpAsState(
        targetValue = targetWidth,
        animationSpec = if (motion.reduced) snap() else tween(SidebarResizeMillis, easing = FastOutSlowInEasing),
        label = "sidebar width",
    )
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // 动画读取全部下沉：宽度在测量阶段读（必须经 roundToPx 转像素，绝不能把 Dp.value 当像素），
    // 文字透明度在绘制阶段读，均不触发内容重组。
    val visibleWidthDp: () -> Dp = {
        when {
            resizeProgress != null -> sidebarWidthAtProgress(resizeProgress)
            motion.reduced -> targetWidth
            else -> visualWidth.value
        }
    }
    val labelAlpha: () -> Float = { sidebarLabelAlpha(sidebarExpandProgress(visibleWidthDp())) }
    val bounds = remember { mutableStateMapOf<AppSection, SidebarItemBounds>() }
    val selected = section.takeIf { it in sections } ?: AppSection.MORE.takeIf { it in sections }
    LaunchedEffect(sections) { bounds.keys.toList().filterNot { it in sections }.forEach { bounds.remove(it) } }

    Layout(
        modifier = modifier.zIndex(1f).drawBehind {
            drawRect(sidebarBackgroundColor(colors, materialActive))
            val divider = sidebarDividerWidth(materialActive).toPx()
            val x = if (rtl) 0f else size.width - divider
            drawRect(
                colors.outlineVariant.copy(alpha = if (materialActive) 0.5f else 0.55f),
                topLeft = Offset(x, 0f),
                size = Size(divider, size.height),
            )
        },
        content = {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    // 系统安全区只在侧栏内部消费一次：顶部状态栏、底部手势条。
                    .windowInsetsPadding(WindowInsets.topSystemBars)
                    .padding(top = topChromeInset)
                    .windowInsetsPadding(WindowInsets.bottomSystemBars)
                    .graphicsLayer {
                        shape = sidebarRevealShape(visibleWidthDp, 0.dp)
                        clip = true
                    }
                    // 横向顺序固定，动画期间不重排：内距按展开宽度算死。
                    .padding(horizontal = SidebarGutter, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(
                        "交大自由行",
                        modifier = Modifier.align(Alignment.CenterStart)
                            .padding(start = 6.dp, end = 52.dp)
                            .sidebarLabel(expanded, labelAlpha),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                    )
                    // 收起按钮按“当前可见宽度”摆放，而不是展开宽度的右缘 + offset：
                    // 侧栏用 graphicsLayer.clip 裁到可见宽度，按展开右缘对齐时按钮会整块落在裁切区外
                    // （实测折叠后语义框为 0×0，等于按钮消失）。展开态贴右缘，折叠态圆心与菜单图标同列。
                    Layout(
                        modifier = Modifier.align(Alignment.CenterStart),
                        content = {
                            ChromeCircleButton(
                                onClick = { onExpandedChange(!expanded) },
                                contentDescription = if (expanded) "收起侧栏" else "展开侧栏",
                            ) {
                                SidebarToggleGlyph(Modifier.size(20.dp), colors.onSurfaceVariant)
                            }
                        },
                    ) { measurables, constraints ->
                        val toggle = measurables.single().measure(constraints.copy(minHeight = 0, maxHeight = constraints.maxHeight))
                        layout(toggle.width, toggle.height) {
                            val visible = visibleWidthDp()
                            val expandedCenter = SidebarExpandedToggleCenter
                            val collapsedCenter = SidebarCollapsedIconCenter
                            val progress = sidebarExpandProgress(visible)
                            val center = collapsedCenter + (expandedCenter - collapsedCenter) * progress
                            // `placeRelative` 的原点就是这个 Layout 的左缘，而它本身已在被 gutter
                            // 缩进过的内容区里，所以这里直接用内容区坐标，不能再加一次 gutter。
                            val left = (center.roundToPx() - toggle.width / 2f).toInt()
                            toggle.placeRelative(left.coerceAtLeast(0), 0)
                        }
                    }
                }
                Box(
                    Modifier.weight(1f).fillMaxWidth()
                        .verticalScroll(scroll)
                        .desktopTouchScroll(scroll),
                ) {
                    if (selected != null) {
                        SidebarIndicator(selected, bounds, visibleWidthDp, targetWidth, rtl)
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth().selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(ExpressiveSpacing.connection),
                    ) {
                        sections.forEach { item ->
                            key(item) {
                                SidebarItem(
                                    section = item,
                                    selected = item == selected,
                                    expanded = expanded,
                                    labelAlpha = labelAlpha,
                                    visualWidth = visibleWidthDp,
                                    targetWidth = targetWidth,
                                    onClick = { onSectionSelected(item) },
                                    modifier = Modifier.onGloballyPositioned { coordinates ->
                                        val next = SidebarItemBounds(
                                            coordinates.positionInParent().y,
                                            coordinates.size.height.toFloat(),
                                        )
                                        if (bounds[item] != next) bounds[item] = next
                                    },
                                )
                            }
                        }
                    }
                }
                SidebarAccountBlock(profile, expanded, labelAlpha, visibleWidthDp, targetWidth)
            }
        },
    ) { measurables, constraints ->
        // 只在测量阶段读宽度动画并转真实像素：父级 Row 每帧重排 → 主内容区连续平移，
        // 高分屏（density 2x–3x）下侧栏占位与绘制宽度严格一致，绝不遮挡主内容区。
        val width = constraints.constrainWidth(visibleWidthDp().roundToPx().coerceAtLeast(0))
        val expandedWidth = SidebarExpandedWidth.roundToPx()
        val child = measurables.single()
            .measure(constraints.copy(minWidth = expandedWidth, maxWidth = expandedWidth))
        layout(width, child.height) { child.placeRelative(0, 0) }
    }
}

private fun sidebarRevealShape(width: () -> Dp, radius: Dp): Shape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val visible = width().toPx().coerceIn(0f, size.width)
        val left = if (layoutDirection == LayoutDirection.Rtl) size.width - visible else 0f
        Outline.Rounded(RoundRect(Rect(left, 0f, left + visible, size.height), CornerRadius(radius.toPx())))
    }
}

/**
 * 选中滑块。
 *
 * 位置与高度用 [snapshotFlow] 旁听 `bounds`（布局回调写、效果里读，**不在组合里读**），
 * 再喂给 [Animatable]；绘制时只读 `Animatable.value`。这样侧栏宽度每帧变化时
 * 不会因为 `bounds` 的布局回调连带重组整个侧栏，滑向「首页」时不会顿一下。
 */
@Composable
private fun BoxScope.SidebarIndicator(
    section: AppSection,
    bounds: Map<AppSection, SidebarItemBounds>,
    width: () -> Dp,
    targetWidth: Dp,
    rtl: Boolean,
) {
    val motion = rememberContentMotion()
    val colors = MaterialTheme.colorScheme
    val top = remember { Animatable(0f) }
    val itemHeight = remember { Animatable(0f) }
    LaunchedEffect(section, bounds) {
        snapshotFlow { bounds[section] }.distinctUntilChanged().collectLatest { value ->
            if (value == null) return@collectLatest
            // 首次量到行位置直接落位（没有从 0 滑过去的假动画），之后才用弹簧跟随。
            if (motion.reduced || (top.value == 0f && itemHeight.value == 0f)) {
                top.snapTo(value.top)
                itemHeight.snapTo(value.height)
            } else {
                coroutineScope {
                    launch { top.animateTo(value.top, motion.scheme.defaultSpatialSpec()) }
                    launch { itemHeight.animateTo(value.height, motion.scheme.defaultSpatialSpec()) }
                }
            }
        }
    }
    Canvas(Modifier.matchParentSize()) {
        if (itemHeight.value <= 0f) return@Canvas
        val itemTop = top.value
        val height = itemHeight.value
        val visibleWidth = (width() - SidebarGutter * 2).toPx().coerceIn(0f, size.width)
        val left = if (rtl) size.width - visibleWidth else 0f
        drawRoundRect(
            colors.primary.copy(alpha = 0.10f),
            topLeft = Offset(left, itemTop),
            size = Size(visibleWidth, height),
            cornerRadius = CornerRadius(16.dp.toPx()),
        )
        val markWidth = 3.dp.toPx()
        val markHeight = 18.dp.toPx()
        val inset = SidebarIndicatorInset.toPx()
        val markX = if (rtl) left + visibleWidth - inset - markWidth else left + inset
        drawRoundRect(
            colors.primary,
            topLeft = Offset(markX, itemTop + (height - markHeight) / 2f),
            size = Size(markWidth, markHeight),
            cornerRadius = CornerRadius(markWidth / 2f),
        )
    }
}

/** 侧栏折叠/展开图标：左轨道 + 右侧内容块（Canvas 自绘，不引入图标库）。 */
@Composable
private fun SidebarToggleGlyph(modifier: Modifier = Modifier, tint: androidx.compose.ui.graphics.Color) {
    Canvas(modifier) {
        val stroke = 1.8.dp.toPx()
        val radius = CornerRadius(2.5.dp.toPx())
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.12f, size.height * 0.18f),
            size = Size(size.width * 0.76f, size.height * 0.64f),
            cornerRadius = radius,
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
        drawLine(
            tint,
            Offset(size.width * 0.38f, size.height * 0.18f),
            Offset(size.width * 0.38f, size.height * 0.82f),
            stroke,
            StrokeCap.Round,
        )
    }
}

@Composable
private fun SidebarItem(
    section: AppSection,
    selected: Boolean,
    expanded: Boolean,
    labelAlpha: () -> Float,
    visualWidth: () -> Dp,
    targetWidth: Dp,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val reduced = LocalReduceMotion.current
    // 每条菜单胶囊随实时宽度拉伸 / 缩短（FlClash 用固定行宽 + ClipRect，本仓用同形裁切外形）。
    val shape = remember(visualWidth, targetWidth, reduced) {
        sidebarRevealShape({ visualWidth() - SidebarGutter * 2 }, 16.dp)
    }
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            Row(
                Modifier.fillMaxWidth().heightIn(min = ExpressiveSpacing.touchTarget)
                    .expressivePress(interaction, shape, ExpressivePressSize.CONTROL)
                    .clearAndSetSemantics {}
                    // 收起态胶囊宽 = 74 − 2×10 = 54.dp，图标框 24.dp 居中需要左内距 15.dp。
                    // 之前写 13.dp，图标圆心落在 25.dp 而胶囊中心是 27.dp，看上去偏左 2.dp；
                    // 账号头像（9.dp + 36.dp/2 = 27.dp）原本就是对中的，现在两者一致。
                    .padding(start = 15.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                    CompositionLocalProvider(LocalContentColor provides if (selected) colors.primary else colors.onSurfaceVariant) {
                        CompactTabIcon(section)
                    }
                }
                Text(
                    section.title,
                    modifier = Modifier.weight(1f).padding(start = 10.dp)
                        .sidebarLabel(expanded, labelAlpha),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }
            Box(
                Modifier.semantics { contentDescription = section.title }
                    .selectable(selected, interaction, indication = null, role = Role.Tab, onClick = onClick),
            )
        },
    ) { measurables, constraints ->
        val visual = measurables[0].measure(constraints)
        // The invisible remainder of the expanded row never intercepts content clicks.
        val hitWidth = (targetWidth - SidebarGutter * 2).roundToPx().coerceIn(0, visual.width)
        val hit = measurables[1].measure(Constraints.fixed(hitWidth, visual.height))
        layout(visual.width, visual.height) {
            visual.placeRelative(0, 0)
            hit.placeRelative(0, 0)
        }
    }
}

private fun Modifier.sidebarLabel(expanded: Boolean, alpha: () -> Float) =
    graphicsLayer { this.alpha = alpha() }.then(if (expanded) Modifier else Modifier.clearAndSetSemantics {})

@Composable
private fun SidebarAccountBlock(
    profile: StudentProfile,
    expanded: Boolean,
    labelAlpha: () -> Float,
    visualWidth: () -> Dp,
    targetWidth: Dp,
) {
    val colors = MaterialTheme.colorScheme
    val initial = profile.name.trim().firstOrNull()?.toString() ?: "学"
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .graphicsLayer {
                shape = sidebarRevealShape({ visualWidth() - SidebarGutter * 2 }, 16.dp)
                clip = true
            }
            .background(colors.contentCard)
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(36.dp).background(colors.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(initial, style = MaterialTheme.typography.labelLargeEmphasized, color = colors.onPrimaryContainer)
        }
        Column(Modifier.weight(1f).sidebarLabel(expanded, labelAlpha)) {
            Text(
                profile.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                profile.department, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
