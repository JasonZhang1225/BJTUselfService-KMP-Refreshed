package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDayStatus
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatEndpoints
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomGrid
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotAvailability
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotStats
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotSummary
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatTimeSlot
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardRow
import team.bjtuss.bjtuselfservice.shared.feature.common.WorkspaceLoadingState
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppErrorBanner
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollLazyColumn
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetBodyScroll
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.SemanticRole
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberSemanticTone

/**
 * 图书馆座位查询工作区（纯只读，手机与桌面端统一视觉语法）。
 *
 * 全页仅使用同一套数字语言（顶部统一图例一次说明，下方不再零散堆叠说明小字）：
 * - 浅描边矩形：总数（全馆或单间）
 * - 绿胶囊 / 绿条：可选（未预约）
 * - 黄胶囊 / 黄条：待签到（已预约未签到）
 * - 红胶囊 / 红条：已签到（含暂离）
 * - 灰胶囊 / 灰条：被监督
 */
@Composable
fun LibrarySeatWorkspace(
    model: LibrarySeatModel,
    expanded: Boolean,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
    holdNetwork: Boolean = false,
) {
    val state by model.state.collectAsState()
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val nowSchool = model.currentSchoolDateTime()

    LaunchedEffect(holdNetwork) {
        if (!holdNetwork) model.initialize()
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = if (expanded) {
                Modifier.widthIn(max = 980.dp).fillMaxSize()
            } else {
                Modifier.fillMaxSize()
            },
        ) {
            when {
                state.activeSnapshot == null && state.failure != null -> Box(
                    Modifier.fillMaxSize().padding(top = LocalTopBarClearance.current),
                ) {
                    LibrarySeatStartupFailure(
                        message = state.failure!!.userMessage,
                        onRetry = { scope.launch { model.retry() } },
                    )
                }

                state.activeSnapshot == null -> Box(
                    Modifier.fillMaxSize().padding(top = LocalTopBarClearance.current),
                ) {
                    WorkspaceLoadingState("正在查询全馆座位余量…")
                }

                else -> LibrarySeatReadyContent(
                    state = state,
                    snapshot = state.activeSnapshot!!,
                    nowSchool = nowSchool,
                    expanded = expanded,
                    listState = listState,
                    onSelectDay = { day -> scope.launch { model.selectDay(day) } },
                    onSelectSlot = model::selectSlot,
                    onToggleOnlyAvailable = model::toggleOnlyAvailableRooms,
                    onOpenRoom = { roomId -> scope.launch { model.openRoomDetail(roomId) } },
                    onRetry = { scope.launch { model.retry() } },
                    onDismissFailure = model::dismissFailure,
                    onOpenBrowserHome = { onOpenExternalUrl(LibrarySeatEndpoints.SEAT_INDEX_URL) },
                )
            }
        }

        val detailRoom = state.selectedRoom
        val detailSnapshot = state.activeSnapshot
        if (detailRoom != null && detailSnapshot != null) {
            LibrarySeatRoomDetailSheet(
                room = detailRoom,
                snapshot = detailSnapshot,
                selectedSlot = state.selectedSlot,
                dayOption = state.dayOption,
                nowSchool = nowSchool,
                grid = state.selectedRoomGrid,
                loadingGrid = state.loadingGridRoomId == detailRoom.id,
                gridFailureMessage = state.gridFailureMessage,
                onSelectSlot = model::selectSlot,
                onRetryGrid = { scope.launch { model.retryRoomGrid(detailRoom.id) } },
                onOpenRoomInBrowser = {
                    onOpenExternalUrl(
                        LibrarySeatEndpoints.browserRoomSelectUrl(detailRoom.id, detailSnapshot.date.toString()),
                    )
                },
                onDismiss = model::closeRoomDetail,
            )
        }
    }
}

@Composable
private fun LibrarySeatReadyContent(
    state: LibrarySeatUiState,
    snapshot: LibrarySeatDaySnapshot,
    nowSchool: LocalDateTime,
    expanded: Boolean,
    listState: LazyListState,
    onSelectDay: (LibrarySeatDayOption) -> Unit,
    onSelectSlot: (String) -> Unit,
    onToggleOnlyAvailable: () -> Unit,
    onOpenRoom: (Long) -> Unit,
    onRetry: () -> Unit,
    onDismissFailure: () -> Unit,
    onOpenBrowserHome: () -> Unit,
) {
    val topClearance = LocalTopBarClearance.current
    val bottomClearance = LocalBottomBarClearance.current
    val horizontal = if (expanded) ExpressiveSpacing.wideEdge else ExpressiveSpacing.compactEdge
    val selectedSlot = state.selectedSlot
    val today = state.todayDate ?: snapshot.date
    val todayOpenRef = state.snapshotsByDay[LibrarySeatDayOption.TODAY]?.rooms
        ?.firstNotNullOfOrNull { it.beforeOpenEpochMillis }
    val tomorrowReleaseBadge = tomorrowOpenBadgeText(todayOpenRef)

    TopScrollLazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().desktopTouchScroll(listState),
        contentPadding = PaddingValues(
            start = horizontal,
            end = horizontal,
            top = 8.dp + topClearance,
            bottom = 24.dp + bottomClearance,
        ),
        verticalArrangement = Arrangement.Top,
    ) {
        if (state.showDayPicker || state.failure != null) {
            item(key = "seat-day-picker") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (state.showDayPicker) {
                        LibrarySeatDaySwitcher(
                            selected = state.dayOption,
                            today = today,
                            tomorrowReleaseBadge = tomorrowReleaseBadge,
                            tomorrowOpenNow = state.tomorrowOpenNow,
                            onSelect = onSelectDay,
                        )
                    }
                    if (state.failure != null) {
                        AppErrorBanner(
                            message = state.failure.userMessage,
                            onRetry = onRetry,
                            onDismiss = onDismissFailure,
                        )
                    }
                }
            }
        }

        when (snapshot.dayStatus) {
            LibrarySeatDayStatus.NOT_OPEN_YET -> {
                item(key = "seat-not-open-yet") {
                    LibrarySeatDayStatusCard(
                        title = "尚未到放座时间",
                        description = notOpenYetDescription(snapshot, today),
                        primaryActionLabel = "去网页查看",
                        onPrimaryAction = onOpenBrowserHome,
                    )
                }
            }

            LibrarySeatDayStatus.ALL_ENDED -> {
                item(key = "seat-all-ended") {
                    LibrarySeatDayStatusCard(
                        title = "今日自习室已闭馆",
                        description = "今日全部 ${snapshot.slots.size} 个预约时段均已结束。",
                        primaryActionLabel = if (state.dayOption == LibrarySeatDayOption.TODAY && state.canSelectTomorrow) {
                            "查看明天座位"
                        } else {
                            null
                        },
                        onPrimaryAction = { onSelectDay(LibrarySeatDayOption.TOMORROW) },
                    )
                }
            }

            LibrarySeatDayStatus.CLOSED -> {
                item(key = "seat-closed") {
                    LibrarySeatDayStatusCard(
                        title = "当日暂未开放",
                        description = "该日期暂无开放预约的自习室，可能为闭馆或暂停预约日。",
                        primaryActionLabel = "去网页确认",
                        onPrimaryAction = onOpenBrowserHome,
                    )
                }
            }

            LibrarySeatDayStatus.OPEN -> {
                item(key = "seat-hero") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LibrarySeatOverviewCard(
                            snapshot = snapshot,
                            dayOption = state.dayOption,
                            selectedSlot = selectedSlot,
                            nowSchool = nowSchool,
                            refreshing = state.refreshing || state.loading,
                            expanded = expanded,
                            onSelectSlot = onSelectSlot,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = state.onlyAvailableRooms,
                                onClick = onToggleOnlyAvailable,
                                label = { Text("仅看有空座") },
                            )
                            TextButton(onClick = onOpenBrowserHome) {
                                Text("去网页预约")
                            }
                        }
                    }
                }

                val rooms = state.visibleRooms
                if (rooms.isEmpty()) {
                    item(key = "seat-empty-filtered") {
                        Box(Modifier.padding(top = 12.dp)) {
                            LibrarySeatEmptyFilteredHint(onShowAll = onToggleOnlyAvailable)
                        }
                    }
                } else {
                    item(key = "seat-section-title") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = 6.dp, start = 4.dp, end = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = selectedSlot?.let { "${it.shortTitle} ${it.label}" } ?: "各自习室",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "${rooms.size} 间",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    itemsIndexed(
                        items = rooms,
                        key = { _, room -> room.id },
                    ) { index, room ->
                        Box(
                            Modifier
                                .padding(top = if (index == 0) 0.dp else ExpressiveSpacing.connection)
                                .animateItem(),
                        ) {
                            LibrarySeatRoomCard(
                                room = room,
                                selectedSlot = selectedSlot,
                                position = groupedCardPosition(index, rooms.size),
                                onClick = { onOpenRoom(room.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 顶部「今天 / 明天」连接式切换条：
 * - 两端固定最小高 `58.dp`，手机与桌面端完全一致；
 * - 「明天」第二行始终展示放座胶囊（如「20点开放」）：未到 20:00 为灰色且禁用不可切，
 *   到达 20:00 后变为绿色并允许点击切换。
 */
@Composable
private fun LibrarySeatDaySwitcher(
    selected: LibrarySeatDayOption,
    today: LocalDate,
    tomorrowReleaseBadge: String,
    tomorrowOpenNow: Boolean,
    onSelect: (LibrarySeatDayOption) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(ExpressiveSpacing.connection),
    ) {
        LibrarySeatDayOption.entries.forEachIndexed { idx, option ->
            val isSelected = option == selected
            val shape = if (idx == 0) {
                RoundedCornerShape(
                    topStart = 20.dp,
                    bottomStart = 20.dp,
                    topEnd = 6.dp,
                    bottomEnd = 6.dp,
                )
            } else {
                RoundedCornerShape(
                    topStart = 6.dp,
                    bottomStart = 6.dp,
                    topEnd = 20.dp,
                    bottomEnd = 20.dp,
                )
            }
            val isTomorrow = option == LibrarySeatDayOption.TOMORROW
            val enabled = !isTomorrow || tomorrowOpenNow
            val bg = when {
                isSelected -> colors.primaryContainer
                !enabled -> colors.controlSurface.copy(alpha = 0.65f)
                else -> colors.controlSurface
            }
            val fg = when {
                isSelected -> colors.onPrimaryContainer
                !enabled -> colors.onSurfaceVariant.copy(alpha = 0.68f)
                else -> colors.onSurfaceVariant
            }
            val openGreenTone = rememberSemanticTone(SemanticRole.SUBMITTED, bg)

            Surface(
                onClick = { if (enabled) onSelect(option) },
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 58.dp)
                    .semantics(mergeDescendants = true) { this.selected = isSelected },
                shape = shape,
                color = bg,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = dayOptionLabel(option, today),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isTomorrow) {
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            shape = ExpressiveCorners.capsule,
                            color = if (tomorrowOpenNow) openGreenTone.container else colors.surfaceContainerHighest,
                            contentColor = if (tomorrowOpenNow) openGreenTone.onContainer else colors.onSurfaceVariant,
                        ) {
                            Text(
                                text = tomorrowReleaseBadge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 顶部全馆总览卡：
 * - 右上角唯一展示全馆总数矩形（不再重复）；
 * - 统一图例（总数 / 可选 / 待签 / 已签 / 监督）；
 * - 上午 / 下午 / 晚间采用横向全宽圆角矩形纵向排列，与下方自习室卡片完全同构，点选即可切换聚焦时段。
 */
@Composable
private fun LibrarySeatOverviewCard(
    snapshot: LibrarySeatDaySnapshot,
    dayOption: LibrarySeatDayOption,
    selectedSlot: LibrarySeatTimeSlot?,
    nowSchool: LocalDateTime,
    refreshing: Boolean,
    expanded: Boolean,
    onSelectSlot: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme

    GroupedCardRow(
        position = GroupedCardPosition.SINGLE,
        color = colors.contentCard,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (expanded) 20.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "全馆余座",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                SeatTotalRect(count = snapshot.totalCapacity)
            }

            // 全页唯一的统一图例：矩形=总数，绿=可选，黄=待签，红=已签，灰=监督。
            SeatLegendBar(surfaceColor = colors.contentCard)

            if (refreshing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            // 上午 / 下午 / 晚间：横向全宽圆角矩形纵向排列，与下方自习室卡片完全统一。
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                snapshot.slotSummaries.forEach { summary ->
                    val isSelected = summary.isOpen && summary.slot.key == selectedSlot?.key
                    val phase = slotPhaseFor(dayOption, summary.slot, nowSchool)
                    LibrarySeatOverviewSlotRow(
                        summary = summary,
                        phase = phase,
                        selected = isSelected,
                        onClick = { if (summary.isOpen) onSelectSlot(summary.slot.key) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeatLegendBar(surfaceColor: Color) {
    val colors = MaterialTheme.colorScheme
    val greenTone = rememberSemanticTone(SemanticRole.SUBMITTED, surfaceColor)
    val yellowTone = rememberSemanticTone(SemanticRole.STARTING, surfaceColor)
    val redTone = rememberSemanticTone(SemanticRole.DEADLINE, surfaceColor)

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = colors.nestedSurface,
                border = BorderStroke(1.dp, colors.outlineVariant),
                modifier = Modifier.size(width = 14.dp, height = 10.dp),
            ) {}
            Text("总数", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1)
        }
        LegendCapsuleItem(color = greenTone.mark, label = "可选")
        LegendCapsuleItem(color = yellowTone.mark, label = "待签")
        LegendCapsuleItem(color = redTone.mark, label = "已签")
        LegendCapsuleItem(color = colors.outline, label = "监督")
    }
}

@Composable
private fun LegendCapsuleItem(color: Color, label: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = ExpressiveCorners.capsule,
            color = color,
            modifier = Modifier.size(width = 14.dp, height = 8.dp),
        ) {}
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun LibrarySeatOverviewSlotRow(
    summary: LibrarySeatSlotSummary,
    phase: LibrarySeatSlotPhase,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val isEnded = summary.availability == LibrarySeatSlotAvailability.ENDED
    val isInteractive = summary.isOpen
    val rowBg = when {
        selected -> colors.primaryContainer.copy(alpha = 0.45f)
        !isInteractive -> colors.nestedSurface.copy(alpha = 0.55f)
        else -> colors.nestedSurface
    }
    val border = if (selected) {
        BorderStroke(1.5.dp, colors.primary)
    } else {
        BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = if (isInteractive) 0.45f else 0.25f))
    }
    val statusText = when {
        isEnded -> "已结束"
        !isInteractive -> "未开放"
        phase == LibrarySeatSlotPhase.ACTIVE -> "进行中"
        else -> "可预约"
    }

    Surface(
        onClick = onClick,
        enabled = isInteractive,
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = if (isInteractive) {
                    "${summary.slot.shortTitle} ${summary.slot.label}，$statusText，可选 ${summary.availableCount}，待签 ${summary.waitCheckInCount}，已签 ${summary.checkedInAndAwayCount}，监督 ${summary.supervisedCount}"
                } else {
                    "${summary.slot.shortTitle} ${summary.slot.label}，$statusText"
                }
            },
        shape = RoundedCornerShape(14.dp),
        color = rowBg,
        border = border,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = if (isInteractive) 10.dp else 9.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = summary.slot.shortTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = when {
                            !isInteractive -> colors.onSurfaceVariant.copy(alpha = 0.7f)
                            selected -> colors.primary
                            else -> colors.onSurface
                        },
                        maxLines = 1,
                    )
                    Text(
                        text = summary.slot.label,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = colors.onSurfaceVariant.copy(alpha = if (isInteractive) 1f else 0.65f),
                        maxLines = 1,
                    )
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isInteractive && phase == LibrarySeatSlotPhase.ACTIVE) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        !isInteractive -> colors.onSurfaceVariant.copy(alpha = 0.65f)
                        phase == LibrarySeatSlotPhase.ACTIVE -> colors.primary
                        else -> colors.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
            if (isInteractive) {
                SeatUnifiedMetricsBlock(
                    total = summary.totalCapacity,
                    available = summary.availableCount,
                    waitCheckIn = summary.waitCheckInCount,
                    checkedInAndAway = summary.checkedInAndAwayCount,
                    supervised = summary.supervisedCount,
                    surfaceColor = rowBg,
                    showTotalInline = false,
                )
            }
        }
    }
}

/**
 * 统一的自习室卡片（手机与桌面端完全同构）：
 * - 第一行：房间名 + 总数小矩形
 * - 第二行：固定顺序的 4 色数字胶囊（绿 可选 · 黄 待签到 · 红 已签到含暂离 · 灰 被监督）
 * - 第三行：同序同色 4 段占比条
 */
@Composable
private fun LibrarySeatRoomCard(
    room: LibrarySeatRoomOverview,
    selectedSlot: LibrarySeatTimeSlot?,
    position: GroupedCardPosition,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val activeStats = selectedSlot?.let { room.statsFor(it) } ?: room.openSlotStats.firstOrNull()

    GroupedCardRow(
        position = position,
        color = colors.contentCard,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = room.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                SeatTotalRect(count = room.capacity)
            }

            if (activeStats != null && activeStats.isOpen) {
                SeatUnifiedMetricsBlock(
                    total = activeStats.capacity,
                    available = activeStats.availableCount,
                    waitCheckIn = activeStats.waitCheckInCount,
                    checkedInAndAway = activeStats.checkedInAndAwayCount,
                    supervised = activeStats.supervisedCount,
                    surfaceColor = colors.contentCard,
                    showTotalInline = false,
                )
            } else {
                Text(
                    text = "暂未开放",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 全页唯一的数字统计块（全馆总览、各房间卡片、详情弹层共用）：
 * - 上行：可选 `[总数]` 矩形 + 固定顺序 4 色数字胶囊（绿 / 黄 / 红 / 灰）
 * - 下行：同色同序 4 段占比条（绿 | 黄 | 红 | 灰，段间 2.dp 间隙）
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeatUnifiedMetricsBlock(
    total: Int,
    available: Int,
    waitCheckIn: Int,
    checkedInAndAway: Int,
    supervised: Int,
    surfaceColor: Color,
    showTotalInline: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val greenTone = rememberSemanticTone(SemanticRole.SUBMITTED, surfaceColor)
    val yellowTone = rememberSemanticTone(SemanticRole.STARTING, surfaceColor)
    val redTone = rememberSemanticTone(SemanticRole.DEADLINE, surfaceColor)
    val grayBg = colors.controlSurface
    val grayFg = colors.onSurfaceVariant

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (showTotalInline) {
                SeatTotalRect(count = total)
            }
            SeatNumberCapsule(
                count = available,
                container = greenTone.container,
                content = greenTone.onContainer,
                description = "可选 $available",
            )
            SeatNumberCapsule(
                count = waitCheckIn,
                container = yellowTone.container,
                content = yellowTone.onContainer,
                description = "待签到 $waitCheckIn",
            )
            SeatNumberCapsule(
                count = checkedInAndAway,
                container = redTone.container,
                content = redTone.onContainer,
                description = "已签到（含暂离） $checkedInAndAway",
            )
            SeatNumberCapsule(
                count = supervised,
                container = grayBg,
                content = grayFg,
                description = "被监督 $supervised",
            )
        }

        SeatFourSegmentBar(
            total = total,
            available = available,
            waitCheckIn = waitCheckIn,
            checkedInAndAway = checkedInAndAway,
            supervised = supervised,
            availableColor = greenTone.mark,
            waitColor = yellowTone.mark,
            checkedInColor = redTone.mark,
            supervisedColor = colors.outline,
            trackColor = colors.controlSurface,
        )
    }
}

/** 浅描边小矩形：代表总数。 */
@Composable
private fun SeatTotalRect(count: Int) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = colors.nestedSurface,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = "总数 $count"
        },
    ) {
        Text(
            text = "$count",
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
        )
    }
}

/** 纯数字彩色胶囊：颜色含义由顶部统一图例定义，单行不折行。 */
@Composable
private fun SeatNumberCapsule(
    count: Int,
    container: Color,
    content: Color,
    description: String,
    compact: Boolean = false,
) {
    Surface(
        shape = ExpressiveCorners.capsule,
        color = container,
        contentColor = content,
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = description
        },
    ) {
        Text(
            text = "$count",
            style = (if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge)
                .copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(
                horizontal = if (compact) 7.dp else 10.dp,
                vertical = if (compact) 2.dp else 3.dp,
            ),
        )
    }
}

/** 与 4 色胶囊严格同序同色的四段占比条：绿(可选) | 黄(待签到) | 红(已签到含暂离) | 灰(被监督)。 */
@Composable
private fun SeatFourSegmentBar(
    total: Int,
    available: Int,
    waitCheckIn: Int,
    checkedInAndAway: Int,
    supervised: Int,
    availableColor: Color,
    waitColor: Color,
    checkedInColor: Color,
    supervisedColor: Color,
    trackColor: Color,
) {
    val safeTotal = total.coerceAtLeast(1).toFloat()
    val segments = listOf(
        (available / safeTotal) to availableColor,
        (waitCheckIn / safeTotal) to waitColor,
        (checkedInAndAway / safeTotal) to checkedInColor,
        (supervised / safeTotal) to supervisedColor,
    ).filter { it.first > 0f }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .semantics {
                contentDescription = "可选 $available，待签到 $waitCheckIn，已签到 $checkedInAndAway，被监督 $supervised"
            },
    ) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        if (segments.isEmpty()) {
            drawRoundRect(color = trackColor, cornerRadius = radius)
            return@Canvas
        }
        val gap = if (segments.size > 1) 2.dp.toPx() else 0f
        val usableWidth = (size.width - gap * (segments.size - 1)).coerceAtLeast(0f)
        val sum = segments.sumOf { it.first.toDouble() }.toFloat().coerceAtLeast(0.0001f)
        var x = 0f
        segments.forEachIndexed { idx, (fraction, color) ->
            val remaining = (size.width - x).coerceAtLeast(0f)
            val w = if (idx == segments.lastIndex) {
                remaining
            } else {
                (usableWidth * (fraction / sum)).coerceAtLeast(size.height).coerceAtMost(remaining)
            }
            if (w > 0f) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, 0f),
                    size = Size(w, size.height),
                    cornerRadius = radius,
                )
            }
            x += w + gap
        }
    }
}

@Composable
private fun LibrarySeatDayStatusCard(
    title: String,
    description: String,
    primaryActionLabel: String? = null,
    onPrimaryAction: () -> Unit = {},
) {
    GroupedCardRow(
        position = GroupedCardPosition.SINGLE,
        color = MaterialTheme.colorScheme.contentCard,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (primaryActionLabel != null) {
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = onPrimaryAction) {
                    Text(primaryActionLabel)
                }
            }
        }
    }
}

/**
 * 自习室详情弹层：延续同一套 4 色胶囊 + 占比条展示该空间全部时段对比，
 * 并列出当前聚焦时段的可预约空座编号清单。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibrarySeatRoomDetailSheet(
    room: LibrarySeatRoomOverview,
    snapshot: LibrarySeatDaySnapshot,
    selectedSlot: LibrarySeatTimeSlot?,
    dayOption: LibrarySeatDayOption,
    nowSchool: LocalDateTime,
    grid: LibrarySeatRoomGrid?,
    loadingGrid: Boolean,
    gridFailureMessage: String?,
    onSelectSlot: (String) -> Unit,
    onRetryGrid: () -> Unit,
    onOpenRoomInBrowser: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val greenTone = rememberSemanticTone(SemanticRole.SUBMITTED, colors.nestedSurface)
    val activeStats = selectedSlot?.let { room.statsFor(it) }?.takeIf { it.isOpen }
        ?: room.openSlotStats.firstOrNull()
    val scrollState = rememberScrollState()

    AppleSheet(
        onDismissRequest = onDismiss,
        title = room.name,
        fitContentHeight = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetBodyScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${snapshot.date}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                SeatTotalRect(count = room.capacity)
            }

            SeatLegendBar(surfaceColor = colors.surface)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                room.slotStats.forEach { stats ->
                    val isSelected = stats.isOpen && stats.slot.key == activeStats?.slot?.key
                    val phase = slotPhaseFor(dayOption, stats.slot, nowSchool)
                    val phaseText = when (stats.availability) {
                        LibrarySeatSlotAvailability.ENDED -> "已结束"
                        LibrarySeatSlotAvailability.NOT_OPEN_YET -> "未放座"
                        LibrarySeatSlotAvailability.CLOSED -> "未开放"
                        LibrarySeatSlotAvailability.OPEN -> if (phase == LibrarySeatSlotPhase.ACTIVE) "进行中" else "可预约"
                    }
                    val cardBg = when {
                        isSelected -> colors.primaryContainer.copy(alpha = 0.45f)
                        !stats.isOpen -> colors.nestedSurface.copy(alpha = 0.55f)
                        else -> colors.nestedSurface
                    }
                    Surface(
                        onClick = { if (stats.isOpen) onSelectSlot(stats.slot.key) },
                        enabled = stats.isOpen,
                        shape = RoundedCornerShape(14.dp),
                        color = cardBg,
                        border = if (isSelected) BorderStroke(1.5.dp, colors.primary) else null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${stats.slot.shortTitle} ${stats.slot.label}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (stats.isOpen) colors.onSurface else colors.onSurfaceVariant,
                                )
                                Text(
                                    text = phaseText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (stats.isOpen && phase == LibrarySeatSlotPhase.ACTIVE) colors.primary else colors.onSurfaceVariant,
                                )
                            }
                            if (stats.isOpen) {
                                SeatUnifiedMetricsBlock(
                                    total = stats.capacity,
                                    available = stats.availableCount,
                                    waitCheckIn = stats.waitCheckInCount,
                                    checkedInAndAway = stats.checkedInAndAwayCount,
                                    supervised = stats.supervisedCount,
                                    surfaceColor = cardBg,
                                    showTotalInline = false,
                                )
                                if (stats.awayCount > 0) {
                                    Text(
                                        text = "其中暂离 ${stats.awayCount} 座",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            } else {
                                Text(
                                    text = when (stats.availability) {
                                        LibrarySeatSlotAvailability.ENDED -> "该时段已结束"
                                        LibrarySeatSlotAvailability.NOT_OPEN_YET -> "尚未到达放座时间"
                                        else -> "该时段未开放预约"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            if (activeStats != null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${activeStats.slot.label} 可预约空座号",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    when {
                        activeStats.availableCount == 0 -> Text(
                            text = "该时段当前无未预约空座（待签到 ${activeStats.waitCheckInCount} 座）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )

                        loadingGrid -> Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("正在加载座位编号…", style = MaterialTheme.typography.bodySmall)
                        }

                        gridFailureMessage != null -> Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = gridFailureMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.error,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onRetryGrid) { Text("重试") }
                        }

                        grid != null -> {
                            val freeSeats = grid.freeSeatNums(activeStats.occupiedSeatNums)
                            if (freeSeats.isEmpty()) {
                                Text(
                                    text = "未匹配到可约座位号，请在网页中确认最新座位图。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            } else {
                                val displayed = freeSeats.take(60)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    displayed.forEach { seatNum ->
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = greenTone.container,
                                            contentColor = greenTone.onContainer,
                                        ) {
                                            Text(
                                                text = seatNum,
                                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            )
                                        }
                                    }
                                }
                                if (freeSeats.size > displayed.size) {
                                    Text(
                                        text = "以上显示前 ${displayed.size} 个，共 ${freeSeats.size} 个可预约空座。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onOpenRoomInBrowser,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("在浏览器打开此自习室")
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun LibrarySeatEmptyFilteredHint(onShowAll: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("当前时段暂无有空座的自习室", style = MaterialTheme.typography.titleMedium)
        Text(
            text = "可关闭「仅看有空座」查看各空间待签到情况，或切换其他时段。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onShowAll) { Text("显示全部自习室") }
    }
}

@Composable
private fun LibrarySeatStartupFailure(message: String, onRetry: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("无法查询图书馆座位", style = MaterialTheme.typography.titleMedium)
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onRetry) { Text("重试") }
        }
    }
}

private fun dayOptionLabel(option: LibrarySeatDayOption, today: LocalDate): String {
    val date = dateFor(option, today)
    val prefix = if (option == LibrarySeatDayOption.TODAY) "今天" else "明天"
    return "$prefix ${date.monthNumber}月${date.dayOfMonth}日"
}

private fun tomorrowOpenBadgeText(referenceOpenEpochMillis: Long?): String {
    if (referenceOpenEpochMillis != null && referenceOpenEpochMillis > 0L) {
        val dt = Instant.fromEpochMilliseconds(referenceOpenEpochMillis).toLocalDateTime(SchoolTimeZone)
        return if (dt.minute == 0) "${dt.hour}点开放" else "${dt.hour}:${dt.minute.toString().padStart(2, '0')}开放"
    }
    return "20点开放"
}

private fun notOpenYetDescription(snapshot: LibrarySeatDaySnapshot, today: LocalDate): String {
    val openAtMillis = snapshot.openAtEpochMillis
    val timeText = if (openAtMillis != null && openAtMillis > 0L) {
        val dt = Instant.fromEpochMilliseconds(openAtMillis).toLocalDateTime(SchoolTimeZone)
        val dayPrefix = when (dt.date) {
            today -> "今日"
            else -> "${dt.date.monthNumber}月${dt.date.dayOfMonth}日"
        }
        val hh = dt.hour.toString().padStart(2, '0')
        val mm = dt.minute.toString().padStart(2, '0')
        "将于 $dayPrefix $hh:$mm 开放预约"
    } else {
        "尚未到达开放预约时间"
    }
    return "${snapshot.date} 的座位$timeText（全馆 ${snapshot.rooms.size} 间共 ${snapshot.totalCapacity} 座）。"
}
