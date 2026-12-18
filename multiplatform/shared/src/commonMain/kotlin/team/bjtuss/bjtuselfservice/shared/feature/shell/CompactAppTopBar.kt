package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.accessibleAlpha
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSyncItem
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSyncItemState
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.solidChromeRequested

/**
 * FlClash `prism_ui` `FloatingHeader` (`sheet_header.dart` + `scaffold.dart`) 的 1:1 移植。
 */
internal val FloatingHeaderOverhang: Dp = 16.dp
internal const val FloatingHeaderAlpha: Float = 0.9f
internal const val FloatingHeaderFadeSteps: Int = 8
private val FloatingHeaderEaseInOut = CubicBezierEasing(0.42f, 0.0f, 0.58f, 1.0f)

internal fun floatingHeaderFadeStart(topInset: Dp, toolbarHeight: Dp): Float {
    val total = topInset.value + toolbarHeight.value
    if (total <= 0f) return 0f
    return (topInset.value / total).coerceIn(0f, 1f)
}

internal fun floatingHeaderScrimStops(
    backgroundColor: Color,
    totalHeightPx: Float,
    overhangPx: Float,
    fadeStart: Float,
): Array<Pair<Float, Color>> {
    val safeHeight = totalHeightPx.coerceAtLeast(1f)
    val start = (((safeHeight - overhangPx) * fadeStart) / safeHeight).coerceIn(0f, 1f)
    val stops = ArrayList<Pair<Float, Color>>(FloatingHeaderFadeSteps + 2)
    stops.add(0f to backgroundColor.copy(alpha = FloatingHeaderAlpha))
    for (i in 0..FloatingHeaderFadeSteps) {
        val t = i.toFloat() / FloatingHeaderFadeSteps
        val pos = (start + (1f - start) * t).coerceIn(0f, 1f)
        val alpha = (FloatingHeaderAlpha * (1f - FloatingHeaderEaseInOut.transform(t))).coerceIn(0f, 1f)
        stops.add(pos to backgroundColor.copy(alpha = alpha))
    }
    return stops.toTypedArray()
}

@Composable
internal fun FloatingTopBarHeader(
    backgroundColor: Color,
    fadeStart: Float,
    modifier: Modifier = Modifier,
    overhang: Dp = FloatingHeaderOverhang,
    content: @Composable () -> Unit,
) {
    val reduceTransparency = solidChromeRequested()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                if (reduceTransparency) {
                    drawRect(color = backgroundColor, size = size)
                } else {
                    val overhangPx = overhang.toPx()
                    val totalHeight = size.height + overhangPx
                    val stops = floatingHeaderScrimStops(
                        backgroundColor = backgroundColor,
                        totalHeightPx = totalHeight,
                        overhangPx = overhangPx,
                        fadeStart = fadeStart,
                    )
                    drawRect(
                        brush = Brush.verticalGradient(
                            colorStops = stops,
                            startY = 0f,
                            endY = totalHeight,
                        ),
                        size = Size(size.width, totalHeight),
                    )
                }
            },
    ) {
        content()
    }
}

internal val TopBarPillGap: Dp = 8.dp
internal val TopBarVisualSize: Dp = 40.dp
internal val TopBarDenseVisualSize: Dp = 34.dp

/**
 * 紧凑顶栏（非 iOS 壳层，iOS 始终走 `NativeChromeBar.swift` 原生 UIKit 导航栏）。
 *
 * 按键布局参考 FlClash `Scaffold` + `TonalButtonGroup`：
 * - 同质按钮（如 搜索+添加、日历+刷新、写信+刷新、首页状态+刷新）并进同一根连续 `40.dp` 玻璃胶囊；
 * - 不同胶囊之间统一 8.dp 紧凑间距（彻底消除上一版 48.dp 隐形触框带来的大黑缝）；
 * - 拥挤页面（作业等）收进右上角「…」FlClash 风格选单，不在顶栏堆满 3–4 个孤立大圆；
 * - 所有不可点击的被动状态不再占一个无效圆钮，失败时仅在刷新 / 更多图标右上角点亮小提示点。
 */
@Composable
internal fun CompactAppTopBar(
    title: String,
    isRefreshing: Boolean,
    isLoggingIn: Boolean = false,
    idleStatusText: String? = null,
    onRefresh: (() -> Unit)? = null,
    onStatusClick: (() -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
    leadingAction: (@Composable () -> Unit)? = null,
    titleAction: (@Composable () -> Unit)? = null,
    statusAsText: Boolean = false,
    onBack: (() -> Unit)? = null,
    dense: Boolean = false,
    floatingFade: Boolean = false,
    primaryActionLabel: String? = null,
    onPrimaryActionClick: (() -> Unit)? = null,
    searchState: PageSearchState? = null,
    overflowMenuItems: List<TopBarMenuItem> = emptyList(),
    overflowHasAlert: Boolean = false,
    mergedStatusAndRefresh: Boolean = onStatusClick != null ||
        title == AppSection.HOME.title ||
        title == AppSection.CITEL.title,
    showPassiveStatus: Boolean = false,
    showMergedBusySpinner: Boolean = true,
    /** macOS 宽屏：顶栏空白处可拖动窗口、双击切换缩放；按钮自身不受影响。 */
    titleBarDrag: Boolean = false,
) {
    val topBarContentHeight = if (dense) 42.dp else 52.dp
    val visualSize = if (dense) TopBarDenseVisualSize else TopBarVisualSize
    val busyText = when {
        isLoggingIn -> "登录中"
        isRefreshing -> "同步中"
        else -> null
    }
    val hasFailureAlert = idleStatusText in partialSyncFailureStatusTexts

    // macOS 宽屏：主内容顶栏从窗口顶边开始，只留 6.dp 呼吸边距，标题与按钮因此
    // 落在顶部统一工具栏带内。Windows 宽屏仍由侧栏/内容各自消费 32.dp。
    val desktopTopInset = LocalDesktopPageTopInset.current
    val desktopWindowChrome = LocalDesktopWindowChromeState.current
    val dragModifier =
        if (titleBarDrag) Modifier.desktopTitleBarDrag(desktopWindowChrome, primaryButtonOnly = true) else Modifier
    Surface(color = if (floatingFade) Color.Transparent else MaterialTheme.colorScheme.pageCanvas) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.topSystemBars)
                // 拖动层放在 padding 之前：顶边呼吸带与左右留白都参与拖动/双击，
                // 按钮、搜索框等子组件消费按下事件后由 desktopTitleBarDrag 自动放行。
                .then(dragModifier)
                .padding(top = desktopTopInset)
                .height(topBarContentHeight)
                .padding(start = if (onBack != null) 12.dp else 20.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                ChromeCircleButton(
                    onClick = onBack,
                    contentDescription = "返回",
                    visualSize = visualSize,
                ) {
                    BackChevron()
                }
                Spacer(modifier = Modifier.width(10.dp))
            }
            if (leadingAction != null) {
                leadingAction()
                Spacer(Modifier.width(TopBarPillGap))
            }
            Text(
                text = title,
                style = if (dense) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (titleAction == null) Modifier.weight(1f) else Modifier,
            )
            if (titleAction != null) {
                Spacer(Modifier.width(TopBarPillGap))
                titleAction()
                Spacer(Modifier.weight(1f))
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(TopBarPillGap),
            ) {
                if (overflowMenuItems.isNotEmpty()) {
                    val hasSearch = searchState != null
                    val hasPrimary = primaryActionLabel != null && onPrimaryActionClick != null
                    if (!hasSearch && !hasPrimary && (onRefresh != null || busyText != null)) {
                        TopBarRefreshOverflowGroup(
                            onRefresh = onRefresh,
                            busyText = busyText,
                            idleStatusText = idleStatusText,
                            hasAlert = overflowHasAlert || hasFailureAlert,
                            items = overflowMenuItems,
                            visualHeight = visualSize,
                        )
                    } else {
                    when {
                        hasSearch && hasPrimary -> {
                            TopBarGlassGroup(visualHeight = visualSize) {
                                TopBarGroupSlot(
                                    onClick = searchState::activate,
                                    contentDescription = "搜索",
                                    slotWidth = visualSize,
                                ) {
                                    TopBarSearchIcon(Modifier.size(19.dp))
                                }
                                TopBarGroupDivider()
                                TopBarGroupSlot(
                                    onClick = onPrimaryActionClick,
                                    contentDescription = primaryActionLabel,
                                    slotWidth = visualSize,
                                ) {
                                    TopBarActionGlyph(primaryActionLabel, Modifier.size(19.dp))
                                }
                            }
                        }
                        hasSearch -> {
                            TopBarSearchCircle(onClick = searchState::activate, visualSize = visualSize)
                        }
                        hasPrimary -> {
                            TopBarCalendarAction(primaryActionLabel, onPrimaryActionClick, visualSize = visualSize)
                        }
                    }
                    TopBarGlassOverflowMenu(
                        items = overflowMenuItems,
                        busy = busyText != null,
                        hasAlert = overflowHasAlert || hasFailureAlert,
                        busyText = busyText,
                    )
                    }
                } else {
                    if (action != null) {
                        action()
                    }
                    val canPairPrimaryWithRefresh = action == null &&
                        primaryActionLabel != null &&
                        onPrimaryActionClick != null &&
                        onRefresh != null &&
                        !mergedStatusAndRefresh

                    when {
                        canPairPrimaryWithRefresh -> {
                            TopBarGlassGroup(visualHeight = visualSize) {
                                TopBarGroupSlot(
                                    onClick = onPrimaryActionClick,
                                    contentDescription = primaryActionLabel,
                                    slotWidth = visualSize,
                                ) {
                                    TopBarActionGlyph(primaryActionLabel, Modifier.size(19.dp))
                                }
                                TopBarGroupDivider()
                                TopBarRefreshSlot(
                                    onClick = onRefresh,
                                    busy = busyText != null,
                                    hasAlert = hasFailureAlert,
                                    statusText = idleStatusText,
                                    slotSize = visualSize,
                                )
                            }
                        }
                        mergedStatusAndRefresh && (idleStatusText != null || onRefresh != null || busyText != null) -> {
                            if (primaryActionLabel != null && onPrimaryActionClick != null && action == null) {
                                TopBarCalendarAction(primaryActionLabel, onPrimaryActionClick, visualSize = visualSize)
                            }
                            if (searchState != null) {
                                TopBarSearchCircle(onClick = searchState::activate, visualSize = visualSize)
                            }
                            TopBarMergedStatusCapsule(
                                busyText = busyText,
                                idleStatusText = idleStatusText,
                                onStatusClick = onStatusClick,
                                onRefresh = onRefresh,
                                refreshEnabled = busyText == null,
                                showBusySpinner = showMergedBusySpinner,
                                visualHeight = visualSize,
                            )
                        }
                        else -> {
                            if (primaryActionLabel != null && onPrimaryActionClick != null && action == null) {
                                TopBarCalendarAction(primaryActionLabel, onPrimaryActionClick, visualSize = visualSize)
                            }
                            if (searchState != null) {
                                TopBarSearchCircle(onClick = searchState::activate, visualSize = visualSize)
                            }
                            if (showPassiveStatus && idleStatusText != null && busyText == null) {
                                if (statusAsText && onStatusClick != null) {
                                    TextButton(onClick = onStatusClick) {
                                        Text(idleStatusText, style = MaterialTheme.typography.labelMedium)
                                    }
                                } else if (statusAsText) {
                                    Text(
                                        idleStatusText,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    TopBarStatusCircle(
                                        text = idleStatusText,
                                        onClick = onStatusClick,
                                        enabled = onStatusClick != null,
                                    )
                                }
                            }
                            if (onRefresh != null) {
                                TopBarRefreshCircle(
                                    onClick = onRefresh,
                                    enabled = busyText == null,
                                    busy = busyText != null,
                                    hasAlert = hasFailureAlert,
                                    statusHint = idleStatusText,
                                    visualSize = visualSize,
                                )
                            } else if (busyText != null) {
                                TopBarBusyStatusCapsule(text = busyText, onClick = onStatusClick, visualHeight = visualSize)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopBarGroupSlot(
    onClick: () -> Unit,
    contentDescription: String,
    enabled: Boolean = true,
    slotWidth: Dp = 40.dp,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .width(slotWidth)
            .fillMaxHeight()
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
        content()
    }
}

@Composable
private fun TopBarGroupDivider() {
    Box(
        modifier = Modifier
            .width(0.67.dp)
            .height(18.dp)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
    )
}

@Composable
private fun TopBarRefreshSlot(
    onClick: () -> Unit,
    busy: Boolean,
    hasAlert: Boolean,
    statusText: String?,
    slotSize: Dp,
) {
    val colors = MaterialTheme.colorScheme
    val description = when {
        busy -> "同步中"
        hasAlert && statusText != null -> "刷新（$statusText）"
        else -> "刷新"
    }
    TopBarGroupSlot(
        onClick = onClick,
        enabled = !busy,
        contentDescription = description,
        slotWidth = slotSize,
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(15.dp),
                    strokeWidth = 1.8.dp,
                    color = colors.primary,
                )
            } else {
                FlClashRefreshIcon(
                    modifier = Modifier.size(19.dp),
                    tint = colors.onSurface,
                )
                if (hasAlert) {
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
    }
}

/**
 * 非搜索页顶栏右侧「[ 刷新 | … ]」合并胶囊：刷新与「…」更多选单并进同一根连续玻璃胶囊，
 * 高度、按压反馈、禁用态与主题完全复用 [TopBarGlassGroup] 与 [TopBarOverflowDropdownMenu]。
 */
@Composable
private fun TopBarRefreshOverflowGroup(
    onRefresh: (() -> Unit)?,
    busyText: String?,
    idleStatusText: String?,
    hasAlert: Boolean,
    items: List<TopBarMenuItem>,
    visualHeight: Dp = 40.dp,
) {
    val colors = MaterialTheme.colorScheme
    val busy = busyText != null
    var expanded by remember { mutableStateOf(false) }
    TopBarGlassGroup(visualHeight = visualHeight) {
        if (onRefresh != null) {
            TopBarRefreshSlot(
                onClick = onRefresh,
                busy = busy,
                hasAlert = hasAlert,
                statusText = idleStatusText,
                slotSize = visualHeight,
            )
            TopBarGroupDivider()
        }
        Box {
            val description = when {
                busy && busyText != null -> "更多操作，$busyText"
                hasAlert -> "更多操作，有同步提醒"
                else -> "更多操作"
            }
            TopBarGroupSlot(
                onClick = { expanded = true },
                contentDescription = description,
                slotWidth = visualHeight,
            ) {
                Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 1.8.dp,
                            color = colors.primary,
                        )
                    } else {
                        FlClashMoreIcon(modifier = Modifier.size(19.dp), tint = colors.onSurface)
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
}

/**
 * 首页与 CITEL 顶栏右侧合并宽胶囊：
 * 左侧是状态图标 + 简短状态文字（可点开同步详情），右侧紧邻分隔线与 FlClash 刷新图标；
 * 同步中平滑收束为「◌ 同步中」。
 */
@Composable
private fun TopBarMergedStatusCapsule(
    busyText: String?,
    idleStatusText: String?,
    onStatusClick: (() -> Unit)?,
    onRefresh: (() -> Unit)?,
    refreshEnabled: Boolean,
    showBusySpinner: Boolean,
    visualHeight: Dp = 40.dp,
) {
    val colors = MaterialTheme.colorScheme
    TopBarGlassGroup(
        modifier = Modifier.animateContentSize(),
        visualHeight = visualHeight,
    ) {
        when {
            busyText != null -> {
                val clickModifier = if (onStatusClick != null) {
                    Modifier.clickable(
                        role = Role.Button,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onStatusClick,
                    )
                } else {
                    Modifier
                }
                Row(
                    modifier = Modifier
                        .fillMaxHeight()
                        .then(clickModifier)
                        .padding(horizontal = 13.dp)
                        .semantics {
                            contentDescription = if (onStatusClick != null) "$busyText，点按查看同步详情" else busyText
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (showBusySpinner) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 1.8.dp,
                            color = colors.primary,
                        )
                    }
                    Text(
                        text = busyText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                    )
                }
            }
            else -> {
                if (idleStatusText != null) {
                    val shortText = compactMergedStatusLabel(idleStatusText)
                    val isFailure = idleStatusText in partialSyncFailureStatusTexts || idleStatusText.startsWith("同步失败")
                    val isSynced = idleStatusText == "已同步"
                    val tint = when {
                        isFailure -> colors.error
                        isSynced -> colors.primary
                        else -> colors.onSurfaceVariant
                    }
                    val statusDesc = if (onStatusClick != null) "$idleStatusText，点按查看同步详情" else idleStatusText
                    val statusClick = if (onStatusClick != null) {
                        Modifier.clickable(
                            role = Role.Button,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onStatusClick,
                        )
                    } else {
                        Modifier
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .then(statusClick)
                            .padding(
                                start = 12.dp,
                                end = if (onRefresh != null) 10.dp else 12.dp,
                            )
                            .semantics { contentDescription = statusDesc },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        when {
                            isFailure -> FlClashWarningIcon(Modifier.size(15.dp), tint = tint)
                            isSynced -> FlClashCheckIcon(Modifier.size(15.dp), tint = tint)
                            else -> FlClashInfoIcon(Modifier.size(15.dp), tint = tint)
                        }
                        Text(
                            text = shortText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (isFailure) colors.error else colors.onSurface,
                            maxLines = 1,
                        )
                    }
                }
                if (idleStatusText != null && onRefresh != null) {
                    TopBarGroupDivider()
                }
                if (onRefresh != null) {
                    TopBarGroupSlot(
                        onClick = onRefresh,
                        enabled = refreshEnabled,
                        contentDescription = "刷新",
                        slotWidth = visualHeight,
                    ) {
                        FlClashRefreshIcon(
                            modifier = Modifier.size(18.dp),
                            tint = if (refreshEnabled) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.42f),
                        )
                    }
                }
            }
        }
    }
}

private fun compactMergedStatusLabel(status: String): String = when {
    status == "已同步" -> "已同步"
    status == "部分同步失败" -> "部分失败"
    status.startsWith("同步失败") -> "同步失败"
    status.startsWith("等待同步") -> "待同步"
    status == "未同步" -> "未同步"
    else -> status.substringBefore("·").take(6)
}

@Composable
internal fun TopBarBusyStatusCapsule(
    text: String,
    onClick: (() -> Unit)?,
    visualHeight: Dp = 40.dp,
) {
    val colors = MaterialTheme.colorScheme
    TopBarGlassGroup(visualHeight = visualHeight, enabled = onClick != null) {
        val clickModifier = if (onClick != null) {
            Modifier.clickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
        } else {
            Modifier
        }
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .then(clickModifier)
                .padding(horizontal = 13.dp)
                .semantics { contentDescription = "$text，点按查看同步详情" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                strokeWidth = 1.8.dp,
                color = colors.primary,
            )
            Text(text, style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
        }
    }
}

@Composable
internal fun TopBarStatusCircle(
    text: String,
    onClick: (() -> Unit)?,
    enabled: Boolean,
) {
    val iconTint = if (enabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)
    }
    val description = if (enabled) "$text，点按查看同步详情" else text
    val content: @Composable () -> Unit = {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when {
                text == "已同步" -> FlClashCheckIcon(modifier = Modifier.size(17.dp), tint = iconTint)
                text in partialSyncFailureStatusTexts -> FlClashWarningIcon(
                    modifier = Modifier.size(17.dp),
                    tint = MaterialTheme.colorScheme.error,
                )
                else -> FlClashInfoIcon(modifier = Modifier.size(17.dp), tint = iconTint)
            }
        }
    }
    if (enabled && onClick != null) {
        ChromeCircleButton(onClick = onClick, contentDescription = description) { content() }
    } else {
        ChromeCircleButton(onClick = {}, enabled = false, contentDescription = description) { content() }
    }
}

@Composable
internal fun TopBarRefreshCircle(
    onClick: () -> Unit,
    enabled: Boolean,
    busy: Boolean = false,
    hasAlert: Boolean = false,
    statusHint: String? = null,
    visualSize: Dp = 40.dp,
) {
    val colors = MaterialTheme.colorScheme
    val description = when {
        busy -> "同步中"
        hasAlert && statusHint != null -> "刷新（$statusHint）"
        else -> "刷新"
    }
    ChromeCircleButton(
        onClick = onClick,
        enabled = enabled && !busy,
        contentDescription = description,
        visualSize = visualSize,
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(15.dp),
                    strokeWidth = 1.8.dp,
                    color = colors.primary,
                )
            } else {
                FlClashRefreshIcon(
                    modifier = Modifier.size(19.dp),
                    tint = if (enabled) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.42f),
                )
                if (hasAlert) {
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
    }
}

@Composable
internal fun TopBarSearchCircle(
    onClick: () -> Unit,
    visualSize: Dp = 40.dp,
) {
    ChromeCircleButton(onClick = onClick, contentDescription = "搜索", visualSize = visualSize) {
        TopBarSearchIcon(modifier = Modifier.size(19.dp))
    }
}

@Composable
internal fun TopBarSearchIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    FlClashSearchIcon(modifier = modifier, tint = tint)
}

@Composable
internal fun PartialSyncFailureDialog(
    failedItems: List<String>,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppleAlert(
        title = "部分同步失败",
        message = "以下内容本轮同步失败，可以稍后手动重试：\n" + failedItems.joinToString("\n") { "· $it" },
        actions = listOf(
            AppleAlertAction("关闭", AppleAlertRole.Cancel, onClick = onDismiss),
            AppleAlertAction("重试", onClick = onRetry),
        ),
        onDismissRequest = onDismiss,
    )
}

@Composable
internal fun HomeSyncDetailsDialog(
    title: String,
    items: List<HomeSyncItem>,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onEnterCaptcha: (() -> Unit)? = null,
    /** 仅 LOGIN_REQUIRED：在详情底部提供明确的“前往登录页”出口。 */
    onOpenLogin: (() -> Unit)? = null,
) {
    AppleSheet(
        onDismissRequest = onDismiss,
        title = title,
        confirmLabel = if (canRetry) "重试" else null,
        onConfirm = if (canRetry) onRetry else null,
        dismissLabel = null,
        fitContentHeight = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
        ) {
            items.forEachIndexed { index, item ->
                HomeSyncDetailRow(item, onEnterCaptcha.takeIf { item.requiresCaptcha })
                if (index != items.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 36.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.accessibleAlpha(0.7f),
                    )
                }
            }
            if (onOpenLogin != null) {
                OutlinedButton(
                    onClick = onOpenLogin,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                ) {
                    Text("前往登录页")
                }
            }
        }
    }
}

@Composable
internal fun HomeSyncDetailRow(item: HomeSyncItem, onEnterCaptcha: (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.size(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (item.state) {
                HomeSyncItemState.SYNCING -> CircularProgressIndicator(
                    modifier = Modifier.size(15.dp),
                    strokeWidth = 1.7.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
                HomeSyncItemState.SUCCESS -> TopBarSyncedIcon(
                    modifier = Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                HomeSyncItemState.FAILED -> Text(
                    "!",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                )
                HomeSyncItemState.WAITING -> Text(
                    "•",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                item.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
            )
            Text(
                item.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            item.lastSuccessText?.let { lastSuccess ->
                Text(
                    lastSuccess,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item.failureReason?.let { reason ->
                Text(
                    "失败原因：$reason",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        if (onEnterCaptcha != null) {
            androidx.compose.material3.TextButton(onClick = onEnterCaptcha) { Text("输入验证码") }
        }
    }
}

@Composable
private fun TopBarActionGlyph(
    label: String,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    when {
        label.contains("写信") -> FlClashComposeIcon(modifier, tint)
        label.contains("编辑") -> FlClashEditIcon(modifier, tint)
        label.contains("完成") -> FlClashCheckIcon(modifier, tint)
        label.contains("日历") -> FlClashCalendarAddIcon(modifier, tint)
        label.contains("导出") -> FlClashExportIcon(modifier, tint)
        label == "添加作业" || label.contains("添加") -> FlClashAddIcon(modifier, tint)
        else -> FlClashAddIcon(modifier, tint)
    }
}

/**
 * 顶栏页面级动作（图标化与玻璃统一，彻底去掉拥挤的多字文字大胶囊）：
 * - 「今」：40.dp 圆形玻璃钮 + 居中「今」；
 * - 「写信」「添加作业」「添加到日历」「导出」：40.dp 圆形玻璃钮 + FlClash 同源线性图标（无文字溢出）。
 */
@Composable
internal fun TopBarCalendarAction(
    label: String,
    onClick: () -> Unit,
    visualSize: Dp = 40.dp,
) {
    when {
        label == "今" -> {
            ChromeCircleButton(onClick, contentDescription = "回到今天", visualSize = visualSize) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        label.contains("写信") || label.contains("编辑") || label.contains("完成") ||
            label.contains("日历") || label.contains("导出") || label.contains("添加") -> {
            ChromeCircleButton(onClick, contentDescription = label, visualSize = visualSize) {
                TopBarActionGlyph(label, Modifier.size(19.dp))
            }
        }
        else -> {
            TopBarGlassGroup(visualHeight = visualSize) {
                Row(
                    modifier = Modifier
                        .fillMaxHeight()
                        .clickable(
                            role = Role.Button,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClick,
                        )
                        .padding(horizontal = 14.dp)
                        .semantics { contentDescription = label },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

/** 「写信」图标：直接复用 FlClash `AppGlyphs.compose`。 */
@Composable
internal fun ComposeMailGlyph(modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    FlClashComposeIcon(modifier, tint)
}

/** 顶栏刷新图标：直接复用 FlClash `AppGlyphs.refresh`。 */
@Composable
internal fun TopBarRefreshIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    FlClashRefreshIcon(modifier = modifier, tint = tint)
}

/** 顶栏「已同步」对勾：直接复用 FlClash `Glyphs.check`。 */
@Composable
internal fun TopBarSyncedIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    FlClashCheckIcon(modifier = modifier, tint = tint)
}

/** 返回箭头：直接复用 FlClash `Glyphs.chevronBack`。 */
@Composable
internal fun BackChevron() {
    FlClashChevronBackIcon(
        modifier = Modifier.size(20.dp),
        tint = MaterialTheme.colorScheme.onSurface,
    )
}
