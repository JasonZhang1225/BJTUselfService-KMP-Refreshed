package team.bjtuss.bjtuselfservice.shared.feature.shell

import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import team.bjtuss.bjtuselfservice.shared.auth.StudentProfile
import team.bjtuss.bjtuselfservice.shared.feature.common.expressivePress
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberContentMotion

internal val SidebarExpandedWidth = 228.dp
internal val SidebarCollapsedWidth = 74.dp
private val SidebarGutter = 10.dp
private val SidebarIndicatorInset = 3.dp

internal fun sidebarWidth(expanded: Boolean): Dp = if (expanded) SidebarExpandedWidth else SidebarCollapsedWidth

private data class SidebarItemBounds(val top: Float, val height: Float)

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
) {
    val motion = rememberContentMotion()
    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    val targetWidth = sidebarWidth(expanded)
    val visualWidth = animateDpAsState(targetWidth, motion.scheme.defaultSpatialSpec(), label = "sidebar reveal")
    val labelAlpha = animateFloatAsState(if (expanded) 1f else 0f, motion.scheme.defaultEffectsSpec(), label = "sidebar labels")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val bounds = remember { mutableStateMapOf<AppSection, SidebarItemBounds>() }
    val selected = section.takeIf { it in sections } ?: AppSection.MORE.takeIf { it in sections }
    LaunchedEffect(sections) { bounds.keys.toList().filterNot { it in sections }.forEach { bounds.remove(it) } }

    // Commit the parent slot once. The measured child stays at expanded width and animates its clip.
    Layout(
        modifier = modifier.width(targetWidth).zIndex(1f),
        content = {
            Column(
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer {
                        val width = if (motion.reduced) targetWidth else visualWidth.value
                        shape = sidebarRevealShape({ width }, ExpressiveCorners.group)
                        clip = true
                    }
                    .background(colors.surfaceContainerLow)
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
                        overflow = TextOverflow.Ellipsis,
                    )
                    ChromeCircleButton(
                        onClick = { onExpandedChange(!expanded) },
                        contentDescription = if (expanded) "收起侧栏" else "展开侧栏",
                        modifier = Modifier.align(Alignment.CenterEnd).offset {
                            val visible = if (motion.reduced) targetWidth else visualWidth.value
                            IntOffset((visible - SidebarExpandedWidth).roundToPx(), 0)
                        },
                    ) {
                        SidebarToggleGlyph(Modifier.size(20.dp), colors.onSurfaceVariant)
                    }
                }
                Box(
                    Modifier.weight(1f).fillMaxWidth()
                        .verticalScroll(scroll)
                        .desktopTouchScroll(scroll),
                ) {
                    val selectedBounds = selected?.let { bounds[it] }
                    if (selectedBounds != null) {
                        SidebarIndicator(selectedBounds, visualWidth, targetWidth, rtl)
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
                                    visualWidth = visualWidth,
                                    targetWidth = targetWidth,
                                    onClick = { onSectionSelected(item) },
                                    modifier = Modifier.onGloballyPositioned { coordinates ->
                                        val next = SidebarItemBounds(coordinates.positionInParent().y, coordinates.size.height.toFloat())
                                        if (bounds[item] != next) bounds[item] = next
                                    },
                                )
                            }
                        }
                    }
                }
                SidebarAccountBlock(profile, expanded, labelAlpha, visualWidth, targetWidth)
            }
        },
    ) { measurables, constraints ->
        val width = constraints.constrainWidth(targetWidth.roundToPx())
        val expandedWidth = SidebarExpandedWidth.roundToPx()
        val child = measurables.single().measure(constraints.copy(minWidth = expandedWidth, maxWidth = expandedWidth))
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

@Composable
private fun BoxScope.SidebarIndicator(
    bounds: SidebarItemBounds,
    width: State<Dp>,
    targetWidth: Dp,
    rtl: Boolean,
) {
    val motion = rememberContentMotion()
    val colors = MaterialTheme.colorScheme
    val y = animateFloatAsState(bounds.top, motion.scheme.defaultSpatialSpec(), label = "sidebar selection position")
    val height = animateFloatAsState(bounds.height, motion.scheme.defaultSpatialSpec(), label = "sidebar selection height")
    Canvas(Modifier.matchParentSize()) {
        val top = if (motion.reduced) bounds.top else y.value
        val itemHeight = if (motion.reduced) bounds.height else height.value
        val visibleWidth = ((if (motion.reduced) targetWidth else width.value) - SidebarGutter * 2).toPx()
            .coerceIn(0f, size.width)
        val left = if (rtl) size.width - visibleWidth else 0f
        drawRoundRect(
            colors.primary.copy(alpha = 0.10f),
            topLeft = Offset(left, top),
            size = Size(visibleWidth, itemHeight),
            cornerRadius = CornerRadius(16.dp.toPx()),
        )
        val markWidth = 3.dp.toPx()
        val markHeight = 18.dp.toPx()
        val inset = SidebarIndicatorInset.toPx()
        val markX = if (rtl) left + visibleWidth - inset - markWidth else left + inset
        drawRoundRect(
            colors.primary,
            topLeft = Offset(markX, top + (itemHeight - markHeight) / 2f),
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
    labelAlpha: State<Float>,
    visualWidth: State<Dp>,
    targetWidth: Dp,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val reduced = LocalReduceMotion.current
    val shape = remember(visualWidth, targetWidth, reduced) {
        sidebarRevealShape({ (if (reduced) targetWidth else visualWidth.value) - SidebarGutter * 2 }, 16.dp)
    }
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            Row(
                Modifier.fillMaxWidth().heightIn(min = ExpressiveSpacing.touchTarget)
                    .expressivePress(interaction, shape, ExpressivePressSize.CONTROL)
                    .clearAndSetSemantics {}
                    .padding(start = 13.dp, end = 8.dp),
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
                    overflow = TextOverflow.Ellipsis,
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

private fun Modifier.sidebarLabel(expanded: Boolean, alpha: State<Float>) =
    graphicsLayer { this.alpha = alpha.value }.then(if (expanded) Modifier else Modifier.clearAndSetSemantics {})

@Composable
private fun SidebarAccountBlock(
    profile: StudentProfile,
    expanded: Boolean,
    labelAlpha: State<Float>,
    visualWidth: State<Dp>,
    targetWidth: Dp,
) {
    val colors = MaterialTheme.colorScheme
    val motion = rememberContentMotion()
    val initial = profile.name.trim().firstOrNull()?.toString() ?: "学"
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .graphicsLayer {
                val width = if (motion.reduced) targetWidth else visualWidth.value
                shape = sidebarRevealShape({ width - SidebarGutter * 2 }, 16.dp)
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
