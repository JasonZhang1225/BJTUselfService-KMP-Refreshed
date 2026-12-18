package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.feature.common.expressivePress
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.isDarkSurface
import team.bjtuss.bjtuselfservice.shared.solidChromeRequested
import team.bjtuss.bjtuselfservice.shared.system.rememberPlatformIncreasedContrast
import kotlin.math.min

/**
 * 非 iOS 壳层的集中类液态玻璃材质（Android / macOS / Windows）。
 *
 * 配方逐项对齐 FlClash `plugins/prism_ui/lib/liquid_glass.dart` 的
 * `LiquidGlassStyle.regular` / `LiquidGlassStyle.pill`：
 * - 阴影只画在玻璃轮廓外部（EvenOdd 挖空内部 + blurred shadow），玻璃内部绝不留灰圈；
 * - Glass ON 时调用真实 `drawLiquidGlassPane`（有滑动内容时实时折射+对比度+饱和度+高光+发丝边，无滚动内容时保持单层澄澈玻璃）；
 * - Glass OFF（或系统减少透明度 / 增强对比度）切换为 FlClash 实色悬浮控件底色；
 * - **iOS 绝不调用本组件画玻璃**：iOS 原生导航栏 / 底栏 / 选单全交 UIKit。
 */
internal enum class FrostedChromeRole {
    /** 顶栏圆形按钮：视觉 40.dp / 垂直触区 48.dp。 */
    CIRCLE_BUTTON,

    /** 顶栏合并胶囊 / 浮动胶囊操作条。 */
    FLOATING_PILL,

    /** 悬浮紧凑底栏角色 Token。 */
    FLOATING_BAR,
}

/** 减少透明度、关闭液态玻璃或增强对比度时退回实色（测试与调用点共用同一判定）。 */
internal fun frostedChromeIsSolid(reduceTransparency: Boolean, increasedContrast: Boolean = false): Boolean =
    reduceTransparency || increasedContrast

/** 半透明底色的实际 alpha：减少透明度时为 1f（实色）。 */
internal fun frostedChromeAlpha(dark: Boolean, reduceTransparency: Boolean): Float = when {
    reduceTransparency -> 1f
    dark -> 0.86f
    else -> 0.82f
}

/** FlClash `_hairlineWidth`：玻璃边缘的折光线宽度。 */
internal val FrostedChromeHairlineWidth: Dp = 0.67.dp

/** FlClash `LiquidGlassStyle.regular` 的 `rimWidth`：折射高光宽度。 */
internal val FrostedChromeRimWidth: Dp = 1.2.dp

/** 一项玻璃材质的全部绘制参数（测试据此断言「没有双层内圈」「阴影只在外部」）。 */
@Immutable
internal data class FrostedChromeGlassSpec(
    val alpha: Float,
    val solid: Boolean,
    /** FlClash `rim = 0.28`。 */
    val rimAlpha: Float,
    val rimWidth: Dp,
    val hairlineWidth: Dp,
    val hairlineAlpha: Float,
    /** 顶部柔亮折射的最大 alpha。 */
    val sheenAlpha: Float,
    /** 只在轮廓外圈绘制的柔和扩散影总强度。 */
    val shadowAlpha: Float,
)

internal fun frostedChromeSpec(dark: Boolean, reduceTransparency: Boolean, increasedContrast: Boolean): FrostedChromeGlassSpec {
    val solid = frostedChromeIsSolid(reduceTransparency, increasedContrast)
    return when {
        solid -> FrostedChromeGlassSpec(
            alpha = 1f,
            solid = true,
            rimAlpha = 0f,
            rimWidth = FrostedChromeHairlineWidth,
            hairlineWidth = 0.75.dp,
            hairlineAlpha = 1f,
            sheenAlpha = 0f,
            shadowAlpha = 0f,
        )
        dark -> FrostedChromeGlassSpec(
            alpha = frostedChromeAlpha(dark = true, reduceTransparency = false),
            solid = false,
            rimAlpha = 0.28f,
            rimWidth = FrostedChromeRimWidth,
            hairlineWidth = FrostedChromeHairlineWidth,
            hairlineAlpha = 0.113f,
            sheenAlpha = 0.16f,
            shadowAlpha = 0.10f,
        )
        else -> FrostedChromeGlassSpec(
            alpha = frostedChromeAlpha(dark = false, reduceTransparency = false),
            solid = false,
            rimAlpha = 0.28f,
            rimWidth = FrostedChromeRimWidth,
            hairlineWidth = FrostedChromeHairlineWidth,
            hairlineAlpha = 0.15f,
            sheenAlpha = 0.30f,
            shadowAlpha = 0.075f,
        )
    }
}

@Composable
internal fun FrostedChromeSurface(
    role: FrostedChromeRole,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = when (role) {
        FrostedChromeRole.CIRCLE_BUTTON -> CircleShape
        FrostedChromeRole.FLOATING_PILL -> RoundedCornerShape(percent = 50)
        FrostedChromeRole.FLOATING_BAR -> RoundedCornerShape(28.dp)
    },
    interactionSource: MutableInteractionSource? = null,
    elasticPull: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val reduceTransparency = solidChromeRequested()
    val increasedContrast = rememberPlatformIncreasedContrast()
    val dark = colors.isDarkSurface
    val spec = remember(dark, reduceTransparency, increasedContrast, role) {
        frostedChromeSpec(dark, reduceTransparency, increasedContrast)
    }
    val density = LocalDensity.current.density
    val backdrop = if (spec.solid) null else LocalChromeBackdrop.current
    val regularStyle = remember(colors, dark) { LiquidGlassStyle.regular(colors) }
    val glassLayerState = rememberLiquidGlassLayerState()
    var paneOrigin by remember { mutableStateOf(Offset.Zero) }
    var glowCenterDp by remember { mutableStateOf(Offset.Zero) }
    val glowAlpha = remember { Animatable(0f) }

    if (!spec.solid && interactionSource != null) {
        LaunchedEffect(interactionSource) {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        glowCenterDp = Offset(
                            interaction.pressPosition.x / density,
                            interaction.pressPosition.y / density,
                        )
                        glowAlpha.animateTo(1f, tween(100))
                    }
                    is PressInteraction.Release, is PressInteraction.Cancel -> {
                        glowAlpha.animateTo(0f, tween(420))
                    }
                }
            }
        }
    }

    val glassShadows = remember(dark, spec.solid, enabled) {
        if (spec.solid || !enabled) emptyList()
        else listOf(
            DockShadowSpec(
                color = Color.Black.copy(alpha = if (dark) 0.16f else 0.06f),
                blurRadius = 8.dp,
                offsetY = 2.dp,
            ),
        )
    }
    val solidFill = if (dark) colors.surfaceContainerHigh else colors.contentCard
    val solidShadows = remember(dark, increasedContrast, enabled) {
        if (!enabled || increasedContrast) emptyList()
        else listOf(
            DockShadowSpec(
                color = Color.Black.copy(alpha = if (dark) 0.18f else 0.07f),
                blurRadius = 6.dp,
                offsetY = 1.5.dp,
            ),
        )
    }
    val solidShapePath = remember { Path() }
    val solidShadowClip = remember { Path() }
    val contentColor = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.42f)

    Box(
        modifier = modifier
            .onGloballyPositioned { paneOrigin = it.positionInRoot() }
            .then(
                if (interactionSource == null) {
                    Modifier
                } else {
                    Modifier.expressivePress(
                        source = interactionSource,
                        shape = shape,
                        pressSize = ExpressivePressSize.CHROME,
                        enabled = enabled,
                        ink = if (spec.solid) contentColor else Color.Transparent,
                        elasticPull = elasticPull,
                    )
                },
            )
            .drawBehind {
                val bounds = Rect(0f, 0f, size.width, size.height)
                val cornerDp = (min(size.width, size.height) * 0.5f) / this.density
                if (spec.solid) {
                    val cornerPx = (cornerDp * this.density).coerceAtMost(min(size.width, size.height) * 0.5f)
                    solidShapePath.rewind()
                    addRoundedSuperellipse(solidShapePath, bounds, cornerPx)
                    if (solidShadows.isNotEmpty()) {
                        drawOutsideOnlyShadows(solidShapePath, solidShadowClip, bounds, solidShadows)
                    }
                    drawPath(solidShapePath, color = solidFill)
                    if (increasedContrast) {
                        drawPath(
                            solidShapePath,
                            color = colors.outlineVariant,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
                        )
                    }
                } else {
                    val touchGlow = if (glowAlpha.value > 0.002f) {
                        LiquidGlassGlow(
                            center = glowCenterDp,
                            reach = 28f,
                            strength = 0.06f * glowAlpha.value * glowAlpha.value,
                            wash = 0.7f,
                        )
                    } else {
                        LiquidGlassGlow.None
                    }
                    drawLiquidGlassPane(
                        state = glassLayerState,
                        bounds = bounds,
                        cornerRadiusDp = cornerDp,
                        style = regularStyle,
                        backdrop = backdrop,
                        containerBaseOrigin = paneOrigin,
                        containerSize = size,
                        glow = touchGlow,
                        shadows = glassShadows,
                    )
                }
            }
            .clip(shape),
        content = {
            CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
        },
    )
}

/**
 * 壳层圆形按钮：非 iOS 走 FlClash `LiquidGlassStyle.regular`（40.dp 视觉圆 / 48.dp 高度触区），
 * 去掉水平两侧的多余空白以保持顶栏按钮间 8.dp 紧凑间距；
 * iOS 保留普通 Compose 实色回退圆钮（原生栏按钮由 UIKit 画）。
 */
@Composable
internal fun ChromeCircleButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    contentDescription: String,
    modifier: Modifier = Modifier,
    visualSize: Dp = 40.dp,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val ios = currentPlatform().family == PlatformFamily.IOS
    val interaction = remember { MutableInteractionSource() }
    val hitWidth = if (ios) maxOf(visualSize, 48.dp) else visualSize
    Box(
        modifier
            .defaultMinSize(minWidth = hitWidth, minHeight = 48.dp)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        if (ios) {
            Box(
                Modifier.size(minOf(visualSize, 36.dp))
                    .expressivePress(interaction, CircleShape, ExpressivePressSize.CHROME, enabled)
                    .background(colors.controlSurface, CircleShape),
                contentAlignment = Alignment.Center,
            ) { content() }
        } else {
            FrostedChromeSurface(
                role = FrostedChromeRole.CIRCLE_BUTTON,
                modifier = Modifier.size(visualSize),
                enabled = enabled,
                interactionSource = interaction,
                elasticPull = true,
            ) {
                Box(Modifier.size(visualSize), contentAlignment = Alignment.Center) { content() }
            }
        }
    }
}

/**
 * FlClash `TonalButtonGroup` 对标实现：把多个相邻顶栏动作放进同一个 40.dp 连续玻璃胶囊里，
 * 任一子项按下时整条胶囊统一 Q 弹膨胀（`ElasticPress`）与发光。
 */
@Composable
internal fun TopBarGlassGroup(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    visualHeight: Dp = 40.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val groupInteraction = remember { MutableInteractionSource() }
    val scope = rememberCoroutineScope()
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .pointerInput(enabled, groupInteraction) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val press = PressInteraction.Press(down.position)
                    scope.launch { groupInteraction.emit(press) }
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) {
                            scope.launch { groupInteraction.emit(PressInteraction.Release(press)) }
                            break
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        FrostedChromeSurface(
            role = FrostedChromeRole.FLOATING_PILL,
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.height(visualHeight),
            enabled = enabled,
            interactionSource = groupInteraction,
            elasticPull = true,
        ) {
            Row(
                modifier = Modifier.height(visualHeight),
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }
}

internal enum class TopBarMenuGlyph {
    REFRESH,
    CHECK_CIRCLE,
    WARNING,
    INFO,
    ADD,
    SEARCH,
    CALENDAR_ADD,
    EXPORT,
    COMPOSE,
    HIDDEN,
    RESTORE,
}

internal data class TopBarMenuItem(
    val title: String,
    val subtitle: String? = null,
    val glyph: TopBarMenuGlyph = TopBarMenuGlyph.INFO,
    val isAlert: Boolean = false,
    val isHighlighted: Boolean = false,
    val enabled: Boolean = true,
    val onClick: (() -> Unit)? = null,
)

@Composable
internal fun TopBarMenuGlyphIcon(
    glyph: TopBarMenuGlyph,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    when (glyph) {
        TopBarMenuGlyph.REFRESH -> FlClashRefreshIcon(modifier, tint)
        TopBarMenuGlyph.CHECK_CIRCLE -> FlClashCheckCircleIcon(modifier, tint)
        TopBarMenuGlyph.WARNING -> FlClashWarningIcon(modifier, tint)
        TopBarMenuGlyph.INFO -> FlClashInfoIcon(modifier, tint)
        TopBarMenuGlyph.ADD -> FlClashAddIcon(modifier, tint)
        TopBarMenuGlyph.SEARCH -> FlClashSearchIcon(modifier, tint)
        TopBarMenuGlyph.CALENDAR_ADD -> FlClashCalendarAddIcon(modifier, tint)
        TopBarMenuGlyph.EXPORT -> FlClashExportIcon(modifier, tint)
        TopBarMenuGlyph.COMPOSE -> FlClashComposeIcon(modifier, tint)
        TopBarMenuGlyph.HIDDEN -> FlClashHiddenIcon(modifier, tint)
        TopBarMenuGlyph.RESTORE -> FlClashRefreshIcon(modifier, tint)
    }
}

/**
 * 顶栏右上「…」更多选单按钮与 FlClash 风格圆角弹出选单：
 * 容纳次级动作与同步状态，避免顶栏塞下太多按钮导致拥挤。
 */
@Composable
internal fun TopBarGlassOverflowMenu(
    items: List<TopBarMenuItem>,
    busy: Boolean,
    hasAlert: Boolean,
    busyText: String? = null,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box(modifier = modifier) {
        val description = when {
            busy && busyText != null -> "更多操作，$busyText"
            hasAlert -> "更多操作，有同步提醒"
            else -> "更多操作"
        }
        ChromeCircleButton(
            onClick = { expanded = true },
            contentDescription = description,
        ) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 1.9.dp,
                        color = colors.primary,
                    )
                } else {
                    FlClashMoreIcon(modifier = Modifier.size(20.dp), tint = colors.onSurface)
                }
                if (hasAlert && !busy) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 2.dp, y = (-1).dp)
                            .size(6.dp)
                            .background(colors.error, CircleShape),
                    )
                }
            }
        }
        TopBarOverflowDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            items = items,
            onItemClick = { item ->
                expanded = false
                item.onClick?.invoke()
            },
        )
    }
}

/** FlClash 风格圆角选单本体；合并胶囊内的「…」与独立更多按钮共用同一套样式与可访问语义。 */
@Composable
internal fun TopBarOverflowDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    items: List<TopBarMenuItem>,
    onItemClick: (TopBarMenuItem) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.isDarkSurface
    val glassMenu = !frostedChromeIsSolid(solidChromeRequested(), rememberPlatformIncreasedContrast())
    val menuBg = when {
        glassMenu && dark -> darkGlassTint(colors).copy(alpha = 0.94f)
        glassMenu -> colors.surfaceBright.copy(alpha = 0.96f)
        else -> colors.contentCard
    }
    val menuBorder = if (dark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        offset = DpOffset(0.dp, 6.dp),
        containerColor = menuBg,
        shape = ExpressiveCorners.menuContainerShape,
        tonalElevation = 0.dp,
        shadowElevation = 12.dp,
        border = BorderStroke(FrostedChromeHairlineWidth, menuBorder),
    ) {
        Column(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .widthIn(min = 204.dp, max = 264.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items.forEach { item ->
                val interactive = item.enabled && item.onClick != null
                val iconTint = when {
                    !interactive && !item.isAlert -> colors.onSurfaceVariant.copy(alpha = 0.72f)
                    item.isAlert -> colors.error
                    item.isHighlighted -> colors.primary
                    else -> colors.onSurface
                }
                val titleColor = when {
                    !item.enabled && item.onClick != null -> colors.onSurface.copy(alpha = 0.42f)
                    item.isAlert -> colors.error
                    else -> colors.onSurface
                }
                val rowShape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(rowShape)
                        .then(
                            if (interactive) {
                                Modifier.clickable(role = Role.Button) {
                                    onItemClick(item)
                                }
                            } else {
                                Modifier
                            },
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                        TopBarMenuGlyphIcon(
                            glyph = item.glyph,
                            modifier = Modifier.size(19.dp),
                            tint = iconTint,
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = titleColor,
                        )
                        item.subtitle?.let { sub ->
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
