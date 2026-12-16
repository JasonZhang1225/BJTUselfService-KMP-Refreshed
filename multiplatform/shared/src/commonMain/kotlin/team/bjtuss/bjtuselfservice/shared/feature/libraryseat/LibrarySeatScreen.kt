package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot
import kotlin.time.Instant
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toLocalDateTime
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatActionResult
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatConfig
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDayStatus
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatEndpoints
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatMapElementType
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservation
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservationStatus
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomGrid
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotAvailability
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotSummary
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatTimeSlot
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AppleSegmentedControl
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveStatusIndicator
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardRow
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppErrorBanner
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollLazyColumn
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.SemanticRole
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberSemanticTone

private sealed interface SeatPendingConfirmation {
    data class BookSeat(
        val roomName: String,
        val date: LocalDate,
        val rangeLabel: String,
        val seatNum: String,
        val signDurationMinutes: Int,
    ) : SeatPendingConfirmation

    data class CancelReservation(
        val reservation: LibrarySeatReservation,
        val maxPerDay: Int,
        val maxPerWeek: Int,
    ) : SeatPendingConfirmation

    data class LeaveReservation(
        val reservation: LibrarySeatReservation,
        val leaveMinutes: Int,
        val mealLeaveMinutes: Int,
    ) : SeatPendingConfirmation

    data class SignBackReservation(
        val reservation: LibrarySeatReservation,
    ) : SeatPendingConfirmation

    data class SignInReservation(
        val reservation: LibrarySeatReservation,
        val isReturning: Boolean,
    ) : SeatPendingConfirmation
}

/**
 * 自习室座位工作区（手机与桌面端统一视觉语法）：
 * - 顶部今/明切换条在加载或切换日期期间始终固定保留，不随内容刷新消失；
 * - 有有效预约时展示「我的预约」状态与显式确认操作（签到/取消/暂离/退座）；
 * - 选中态采用不透明低饱和底色（与当前表面同明暗极性），避免在莫奈动态取色下触发语义胶囊反色；
 * - 自习室详情弹层支持单段或连续跨段选座（平面图 / 空座号双视图）。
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
    var pendingConfirm by remember { mutableStateOf<SeatPendingConfirmation?>(null) }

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
            LibrarySeatMainContent(
                state = state,
                nowSchool = nowSchool,
                expanded = expanded,
                listState = listState,
                onSelectDay = { day -> scope.launch { model.selectDay(day) } },
                onSelectSlot = model::selectSlot,
                onToggleOnlyAvailable = model::toggleOnlyAvailableRooms,
                onOpenRoom = { roomId -> scope.launch { model.openRoomDetail(roomId) } },
                onRetry = { scope.launch { model.retry() } },
                onDismissFailure = model::dismissFailure,
                onDismissNotice = model::dismissActionNotice,
                onRequestReservationConfirm = { pendingConfirm = it },
                onOpenBrowserHome = { onOpenExternalUrl(LibrarySeatEndpoints.SEAT_INDEX_URL) },
            )
        }

        val detailRoom = state.selectedRoom
        val detailSnapshot = state.activeSnapshot
        if (detailRoom != null && detailSnapshot != null) {
            LibrarySeatRoomDetailSheet(
                room = detailRoom,
                snapshot = detailSnapshot,
                bookingRange = state.selectedBookingRange,
                bookingSlotKeys = state.bookingSlotKeys,
                pickedSeatNum = state.pickedSeatNum,
                dayOption = state.dayOption,
                nowSchool = nowSchool,
                grid = state.selectedRoomGrid,
                loadingGrid = state.loadingGridRoomId == detailRoom.id,
                gridFailureMessage = state.gridFailureMessage,
                bookingErrorMessage = state.bookingErrorMessage,
                actionInProgress = state.actionInProgress,
                onToggleBookingSlot = model::toggleBookingSlot,
                onPickSeat = model::pickSeat,
                onRequestBook = { seatNum, range ->
                    pendingConfirm = SeatPendingConfirmation.BookSeat(
                        roomName = detailRoom.name,
                        date = detailSnapshot.date,
                        rangeLabel = range.spanTitle,
                        seatNum = seatNum,
                        signDurationMinutes = state.seatConfig?.signDurationMinutes ?: 20,
                    )
                },
                onRetryGrid = { scope.launch { model.retryRoomGrid(detailRoom.id) } },
                onOpenRoomInBrowser = {
                    onOpenExternalUrl(
                        LibrarySeatEndpoints.browserRoomSelectUrl(detailRoom.id, detailSnapshot.date.toString()),
                    )
                },
                onDismiss = model::closeRoomDetail,
            )
        }

        pendingConfirm?.let { confirm ->
            SeatConfirmationAlert(
                confirmation = confirm,
                onCancel = { pendingConfirm = null },
                onConfirm = {
                    pendingConfirm = null
                    scope.launch {
                        when (confirm) {
                            is SeatPendingConfirmation.BookSeat -> model.bookPickedSeat()
                            is SeatPendingConfirmation.CancelReservation -> model.cancelReservation(confirm.reservation.id)
                            is SeatPendingConfirmation.LeaveReservation -> model.leaveReservation(confirm.reservation.id)
                            is SeatPendingConfirmation.SignBackReservation -> model.signBackReservation(confirm.reservation.id)
                            is SeatPendingConfirmation.SignInReservation -> model.signInReservation(confirm.reservation)
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun SeatConfirmationAlert(
    confirmation: SeatPendingConfirmation,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val title: String
    val message: String
    val confirmLabel: String
    val confirmRole: AppleAlertRole
    when (confirmation) {
        is SeatPendingConfirmation.BookSeat -> {
            title = "确认预约座位"
            message = "${confirmation.roomName} · ${confirmation.seatNum}号\n" +
                "${confirmation.date} ${confirmation.rangeLabel}\n\n" +
                "预约成功后需在开始前后 ${confirmation.signDurationMinutes} 分钟内刷门禁入馆并完成签到，超时将记违约。"
            confirmLabel = "确认预约"
            confirmRole = AppleAlertRole.Default
        }
        is SeatPendingConfirmation.CancelReservation -> {
            title = "取消预约"
            message = "确定取消 ${confirmation.reservation.roomName} ${confirmation.reservation.seatNum}号 的预约吗？\n" +
                "每日最多取消 ${confirmation.maxPerDay} 次、每周最多 ${confirmation.maxPerWeek} 次。"
            confirmLabel = "取消预约"
            confirmRole = AppleAlertRole.Destructive
        }
        is SeatPendingConfirmation.LeaveReservation -> {
            title = "确认暂离"
            message = "操作暂离后，普通时段座位保留 ${confirmation.leaveMinutes} 分钟（午/晚餐时段 ${confirmation.mealLeaveMinutes} 分钟），需按时返回重新落座。"
            confirmLabel = "确认暂离"
            confirmRole = AppleAlertRole.Default
        }
        is SeatPendingConfirmation.SignBackReservation -> {
            title = "确认退座"
            message = "确定结束 ${confirmation.reservation.roomName} ${confirmation.reservation.seatNum}号 的当前使用并释放座位吗？"
            confirmLabel = "确认退座"
            confirmRole = AppleAlertRole.Destructive
        }
        is SeatPendingConfirmation.SignInReservation -> {
            title = if (confirmation.isReturning) "重新落座" else "座位签到"
            message = "将校验图书馆入馆状态并完成 ${confirmation.reservation.roomName} ${confirmation.reservation.seatNum}号 的${if (confirmation.isReturning) "落座" else "签到"}。"
            confirmLabel = if (confirmation.isReturning) "确认落座" else "确认签到"
            confirmRole = AppleAlertRole.Default
        }
    }
    AppleAlert(
        title = title,
        message = message,
        actions = listOf(
            AppleAlertAction(label = "返回", role = AppleAlertRole.Cancel, onClick = onCancel),
            AppleAlertAction(label = confirmLabel, role = confirmRole, onClick = onConfirm),
        ),
        onDismissRequest = onCancel,
    )
}

@Composable
private fun LibrarySeatMainContent(
    state: LibrarySeatUiState,
    nowSchool: LocalDateTime,
    expanded: Boolean,
    listState: LazyListState,
    onSelectDay: (LibrarySeatDayOption) -> Unit,
    onSelectSlot: (String) -> Unit,
    onToggleOnlyAvailable: () -> Unit,
    onOpenRoom: (Long) -> Unit,
    onRetry: () -> Unit,
    onDismissFailure: () -> Unit,
    onDismissNotice: () -> Unit,
    onRequestReservationConfirm: (SeatPendingConfirmation) -> Unit,
    onOpenBrowserHome: () -> Unit,
) {
    val topClearance = LocalTopBarClearance.current
    val bottomClearance = LocalBottomBarClearance.current
    val horizontal = if (expanded) ExpressiveSpacing.wideEdge else ExpressiveSpacing.compactEdge
    val snapshot = state.activeSnapshot
    val selectedSlot = state.selectedSlot
    val today = state.todayDate ?: snapshot?.date ?: nowSchool.date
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
        state.actionNotice?.let { notice ->
            item(key = "seat-action-notice") {
                Box(Modifier.padding(bottom = 10.dp)) {
                    LibrarySeatActionNoticeBanner(
                        notice = notice,
                        onDismiss = onDismissNotice,
                    )
                }
            }
        }

        if (state.currentReservations.isNotEmpty()) {
            item(key = "seat-my-reservations") {
                Box(Modifier.padding(bottom = 10.dp)) {
                    LibrarySeatMyReservationsCard(
                        reservations = state.currentReservations,
                        today = today,
                        seatConfig = state.seatConfig,
                        actionInProgress = state.actionInProgress,
                        onRequestConfirm = onRequestReservationConfirm,
                    )
                }
            }
        }

        if (state.showDayPicker || (state.failure != null && snapshot != null)) {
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
                    if (state.failure != null && snapshot != null) {
                        AppErrorBanner(
                            message = state.failure.userMessage,
                            onRetry = onRetry,
                            onDismiss = onDismissFailure,
                        )
                    }
                }
            }
        }

        if (snapshot == null) {
            if (state.failure != null) {
                item(key = "seat-loading-failure") {
                    LibrarySeatStartupFailureCard(
                        message = state.failure.userMessage,
                        onRetry = onRetry,
                    )
                }
            } else {
                item(key = "seat-loading-inline") {
                    LibrarySeatInlineLoadingCard(dayOption = state.dayOption)
                }
            }
            return@TopScrollLazyColumn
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
                        primaryActionLabel = if (state.dayOption == LibrarySeatDayOption.TODAY && state.tomorrowOpenNow) {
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
                            refreshing = state.refreshing || state.loading || state.actionInProgress,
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
 * 顶部「我的预约」状态卡片：仅在账号存在当前有效预约（待签到/使用中/暂离/被监督）时展示。
 * 每条预约固定三行等高结构：房间与座号+状态胶囊 / 单行时间与截止摘要 / 连接式等宽双操作条。
 */
@Composable
private fun LibrarySeatMyReservationsCard(
    reservations: List<LibrarySeatReservation>,
    today: LocalDate,
    seatConfig: LibrarySeatConfig?,
    actionInProgress: Boolean,
    onRequestConfirm: (SeatPendingConfirmation) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val cardBg = colors.contentCard
    val itemBg = colors.nestedSurface
    val greenTone = rememberSemanticTone(SemanticRole.SUBMITTED, itemBg)
    val yellowTone = rememberSemanticTone(SemanticRole.STARTING, itemBg)
    val redTone = rememberSemanticTone(SemanticRole.DEADLINE, itemBg)

    GroupedCardRow(
        position = GroupedCardPosition.SINGLE,
        color = cardBg,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "我的预约",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${reservations.size} 条有效",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
            }

            reservations.forEach { item ->
                val (badgeBg, badgeFg) = when (item.status) {
                    LibrarySeatReservationStatus.IN_USE -> greenTone.container to greenTone.onContainer
                    LibrarySeatReservationStatus.WAIT_CHECK_IN,
                    LibrarySeatReservationStatus.AWAY,
                    -> yellowTone.container to yellowTone.onContainer
                    LibrarySeatReservationStatus.SUPERVISED -> redTone.container to redTone.onContainer
                    LibrarySeatReservationStatus.OTHER -> colors.controlSurface to colors.onSurfaceVariant
                }
                val primaryLabel = when {
                    item.canReturnSeat -> "重新落座"
                    item.canSignIn -> "签到"
                    item.canLeave -> "暂离"
                    else -> null
                }
                val secondaryLabel = when {
                    item.canCancel -> "取消预约"
                    item.canSignBack -> "退座"
                    else -> null
                }
                val summaryLine = buildReservationSingleLineSummary(item, today)

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = itemBg,
                    border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.45f)),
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
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = item.roomName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = cardBg,
                                    border = BorderStroke(0.5.dp, colors.outlineVariant),
                                ) {
                                    Text(
                                        text = "${item.seatNum}号",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Bold,
                                        color = colors.onSurface,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            Surface(
                                shape = ExpressiveCorners.capsule,
                                color = badgeBg,
                                contentColor = badgeFg,
                            ) {
                                Text(
                                    text = item.status.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }

                        Text(
                            text = summaryLine,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = if (item.status == LibrarySeatReservationStatus.SUPERVISED) {
                                redTone.text
                            } else {
                                colors.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        if (primaryLabel != null || secondaryLabel != null) {
                            val hasBoth = primaryLabel != null && secondaryLabel != null
                            Row(
                                modifier = Modifier.fillMaxWidth().height(38.dp),
                                horizontalArrangement = Arrangement.spacedBy(ExpressiveSpacing.connection),
                            ) {
                                if (primaryLabel != null) {
                                    val leftShape = if (hasBoth) {
                                        RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp, topEnd = 4.dp, bottomEnd = 4.dp)
                                    } else {
                                        RoundedCornerShape(12.dp)
                                    }
                                    val primaryBg = if (item.canSignIn || item.canReturnSeat) {
                                        colors.primary.copy(alpha = 0.12f).compositeOver(cardBg)
                                    } else {
                                        colors.controlSurface
                                    }
                                    val primaryFg = if (item.canSignIn || item.canReturnSeat) {
                                        colors.primary
                                    } else {
                                        colors.onSurface
                                    }
                                    Surface(
                                        onClick = {
                                            when {
                                                item.canSignIn || item.canReturnSeat -> onRequestConfirm(
                                                    SeatPendingConfirmation.SignInReservation(
                                                        reservation = item,
                                                        isReturning = item.canReturnSeat,
                                                    ),
                                                )
                                                item.canLeave -> onRequestConfirm(
                                                    SeatPendingConfirmation.LeaveReservation(
                                                        reservation = item,
                                                        leaveMinutes = seatConfig?.leaveDurationMinutes ?: 30,
                                                        mealLeaveMinutes = seatConfig?.mealLeaveDurationMinutes ?: 120,
                                                    ),
                                                )
                                            }
                                        },
                                        enabled = !actionInProgress,
                                        shape = leftShape,
                                        color = primaryBg,
                                        contentColor = primaryFg,
                                        modifier = Modifier.weight(1f).fillMaxHeight(),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = primaryLabel,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                                if (secondaryLabel != null) {
                                    val rightShape = if (hasBoth) {
                                        RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 12.dp, bottomEnd = 12.dp)
                                    } else {
                                        RoundedCornerShape(12.dp)
                                    }
                                    Surface(
                                        onClick = {
                                            when {
                                                item.canCancel -> onRequestConfirm(
                                                    SeatPendingConfirmation.CancelReservation(
                                                        reservation = item,
                                                        maxPerDay = seatConfig?.maxCancelPerDay ?: 3,
                                                        maxPerWeek = seatConfig?.maxCancelPerWeek ?: 10,
                                                    ),
                                                )
                                                item.canSignBack -> onRequestConfirm(
                                                    SeatPendingConfirmation.SignBackReservation(item),
                                                )
                                            }
                                        },
                                        enabled = !actionInProgress,
                                        shape = rightShape,
                                        color = redTone.container,
                                        contentColor = redTone.onContainer,
                                        modifier = Modifier.weight(1f).fillMaxHeight(),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = secondaryLabel,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibrarySeatActionNoticeBanner(
    notice: LibrarySeatActionResult,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tone = rememberSemanticTone(
        if (notice.success) SemanticRole.SUBMITTED else SemanticRole.DEADLINE,
        colors.contentCard,
    )
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tone.container,
        contentColor = tone.onContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = notice.message,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text("知道了", color = tone.onContainer)
            }
        }
    }
}

@Composable
private fun LibrarySeatInlineLoadingCard(dayOption: LibrarySeatDayOption) {
    val label = if (dayOption == LibrarySeatDayOption.TOMORROW) "正在查询明天全馆座位…" else "正在查询全馆座位余量…"
    GroupedCardRow(
        position = GroupedCardPosition.SINGLE,
        color = MaterialTheme.colorScheme.contentCard,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveStatusIndicator(label = label, contained = true)
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 顶部「今天 / 明天」连接式切换条：
 * - 两端固定最小高 `58.dp`，在加载与切换日期期间始终留在顶部不消失；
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
                !enabled -> colors.controlSurface.copy(alpha = 0.65f).compositeOver(colors.contentCard)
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
                            border = if (isSelected && tomorrowOpenNow) {
                                BorderStroke(0.5.dp, openGreenTone.onContainer.copy(alpha = 0.28f))
                            } else {
                                null
                            },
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
 * 顶部全馆概览卡：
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
                    text = "全馆概览",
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

/**
 * 计算与当前页面表面同明暗极性的不透明选中底色。
 *
 * 绝不把半透明色或深色 `primaryContainer` 直接传给 `rememberSemanticTone`，
 * 否则在暖黄/高饱和莫奈动态取色下会误判为暗底，导致绿/黄/红数字胶囊与占比条反色。
 */
@Composable
private fun opaqueSlotSurfaceColor(selected: Boolean, interactive: Boolean): Color {
    val colors = MaterialTheme.colorScheme
    return when {
        selected -> colors.primary.copy(alpha = 0.08f).compositeOver(colors.contentCard)
        !interactive -> colors.nestedSurface.copy(alpha = 0.6f).compositeOver(colors.contentCard)
        else -> colors.nestedSurface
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
    val rowBg = opaqueSlotSurfaceColor(selected = selected, interactive = isInteractive)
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
                    fontWeight = if (isInteractive && (selected || phase == LibrarySeatSlotPhase.ACTIVE)) {
                        FontWeight.SemiBold
                    } else {
                        FontWeight.Normal
                    },
                    color = when {
                        !isInteractive -> colors.onSurfaceVariant.copy(alpha = 0.65f)
                        selected || phase == LibrarySeatSlotPhase.ACTIVE -> colors.primary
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
 * - 第二行：固定顺序的 4 色数字胶囊（绿 可选 · 黄 待签 · 红 已签 · 灰 监督）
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
 * 全页唯一的数字统计块（全馆概览、各房间卡片、详情弹层共用）：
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
                description = "已签到 $checkedInAndAway",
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

/** 与 4 色胶囊严格同序同色的四段占比条：绿(可选) | 黄(待签) | 红(已签) | 灰(监督)。 */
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
 * 自习室详情与选座弹层：
 * - 外层 `AppleSheet(fitContentHeight = true)` 统一负责各平台滚动与底部安全区，
 *   内部 Column **不再套** `sheetBodyScroll`/`verticalScroll`，修复 Android 嵌套滚动崩溃；
 * - 支持单段或连续跨段选座（如 上午+下午=08:00–18:00、全天=08:00–23:55），自动取全段空闲交集；
 * - 提供「空座号 / 平面图」双视图选座，确认后弹 `AppleAlert` 二次确认再提交。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibrarySeatRoomDetailSheet(
    room: LibrarySeatRoomOverview,
    snapshot: LibrarySeatDaySnapshot,
    bookingRange: LibrarySeatBookingRange?,
    bookingSlotKeys: Set<String>,
    pickedSeatNum: String?,
    dayOption: LibrarySeatDayOption,
    nowSchool: LocalDateTime,
    grid: LibrarySeatRoomGrid?,
    loadingGrid: Boolean,
    gridFailureMessage: String?,
    bookingErrorMessage: String?,
    actionInProgress: Boolean,
    onToggleBookingSlot: (String) -> Unit,
    onPickSeat: (String?) -> Unit,
    onRequestBook: (seatNum: String, range: LibrarySeatBookingRange) -> Unit,
    onRetryGrid: () -> Unit,
    onOpenRoomInBrowser: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val greenTone = rememberSemanticTone(SemanticRole.SUBMITTED, colors.contentCard)
    var pickerMode by remember(room.id) { mutableIntStateOf(0) } // 0 = 平面图（若可用）, 1 = 空座号
    var showAllSeats by remember(room.id, bookingRange?.label) { mutableStateOf(false) }

    AppleSheet(
        onDismissRequest = onDismiss,
        title = room.name,
        fitContentHeight = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${snapshot.date} · 点选单段或相邻时段可连选",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                SeatTotalRect(count = room.capacity)
            }

            SeatLegendBar(surfaceColor = colors.surface)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                room.slotStats.forEach { stats ->
                    val isSelected = stats.isOpen && (
                        stats.slot.key in bookingSlotKeys ||
                            (bookingSlotKeys.isEmpty() && bookingRange?.slots?.any { it.key == stats.slot.key } == true)
                        )
                    val phase = slotPhaseFor(dayOption, stats.slot, nowSchool)
                    val phaseText = when (stats.availability) {
                        LibrarySeatSlotAvailability.ENDED -> "已结束"
                        LibrarySeatSlotAvailability.NOT_OPEN_YET -> "未放座"
                        LibrarySeatSlotAvailability.CLOSED -> "未开放"
                        LibrarySeatSlotAvailability.OPEN -> if (phase == LibrarySeatSlotPhase.ACTIVE) "进行中" else "可预约"
                    }
                    val cardBg = opaqueSlotSurfaceColor(selected = isSelected, interactive = stats.isOpen)
                    Surface(
                        onClick = { if (stats.isOpen) onToggleBookingSlot(stats.slot.key) },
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
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = when {
                                        !stats.isOpen -> colors.onSurfaceVariant
                                        isSelected -> colors.primary
                                        else -> colors.onSurface
                                    },
                                )
                                Text(
                                    text = if (isSelected && (bookingRange?.slots?.size ?: 0) > 1) "已连选" else phaseText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = when {
                                        !stats.isOpen -> colors.onSurfaceVariant
                                        isSelected || phase == LibrarySeatSlotPhase.ACTIVE -> colors.primary
                                        else -> colors.onSurfaceVariant
                                    },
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

            if (bookingRange != null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${bookingRange.spanTitle} 选座",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (pickedSeatNum != null) {
                            Text(
                                text = "已选 ${pickedSeatNum}号",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = colors.primary,
                            )
                        }
                    }

                    when {
                        loadingGrid -> Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ExpressiveStatusIndicator(label = "正在加载座位图", modifier = Modifier.size(32.dp))
                            Text("正在加载座位图与编号…", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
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
                            val freeSeats = grid.freeSeatNums(bookingRange.occupiedSeatNums)
                            if (grid.hasMapLayout) {
                                AppleSegmentedControl(
                                    options = listOf("座位平面图", "空座号 (${freeSeats.size})"),
                                    selectedIndex = pickerMode,
                                    onSelect = { pickerMode = it },
                                )
                            }
                            val showMap = grid.hasMapLayout && pickerMode == 0
                            if (showMap) {
                                SeatRoomInteractiveMap(
                                    grid = grid,
                                    bookingRange = bookingRange,
                                    pickedSeatNum = pickedSeatNum,
                                    onPickSeat = onPickSeat,
                                )
                            } else if (freeSeats.isEmpty()) {
                                Text(
                                    text = "所选时段内暂无全段空闲座位，可尝试取消跨段连选或切换其他自习室。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            } else {
                                val displayed = if (showAllSeats) freeSeats else freeSeats.take(60)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    displayed.forEach { seatNum ->
                                        val isPicked = seatNum == pickedSeatNum
                                        Surface(
                                            onClick = { onPickSeat(seatNum) },
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isPicked) colors.primary else greenTone.container,
                                            contentColor = if (isPicked) colors.onPrimary else greenTone.onContainer,
                                        ) {
                                            Text(
                                                text = seatNum,
                                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                            )
                                        }
                                    }
                                }
                                if (!showAllSeats && freeSeats.size > displayed.size) {
                                    TextButton(onClick = { showAllSeats = true }) {
                                        Text("展开全部 ${freeSeats.size} 个可选空座")
                                    }
                                }
                            }
                        }
                    }
                }

                bookingErrorMessage?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.errorContainer,
                        contentColor = colors.onErrorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }

                Button(
                    onClick = {
                        val seat = pickedSeatNum ?: return@Button
                        onRequestBook(seat, bookingRange)
                    },
                    enabled = pickedSeatNum != null && !actionInProgress,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (actionInProgress) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.onPrimary,
                        )
                    } else {
                        Text(
                            text = if (pickedSeatNum != null) {
                                "预约 ${pickedSeatNum}号（${bookingRange.label}）"
                            } else {
                                "请先点选绿色空座"
                            },
                        )
                    }
                }
            }

            TextButton(
                onClick = onOpenRoomInBrowser,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("在浏览器打开此自习室")
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

/**
 * 自习室二维交互座位平面图：
 * - 还原官方 `seatgrid/roomid` 真实坐标 `(x, y)` 与门/柱/窗/桌等设施标识；
 * - 沿用全页统一 4 色（绿可选 / 黄待签 / 红已签 / 灰监督或不可选）；
 * - 缩放至足够粒度时直接在方格座位内绘出座号，点击任何座位都会立即给出状态反馈（可选则选中，已占则提示状态）；
 * - 支持 `100% / 175% / 260% / 350%` 缩放、复位居中与放大后拖拽平移，未放大时不抢占外层 sheet 纵向滚动。
 */
@Composable
private fun SeatRoomInteractiveMap(
    grid: LibrarySeatRoomGrid,
    bookingRange: LibrarySeatBookingRange,
    pickedSeatNum: String?,
    onPickSeat: (String?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val mapBg = colors.nestedSurface
    val greenTone = rememberSemanticTone(SemanticRole.SUBMITTED, mapBg)
    val yellowTone = rememberSemanticTone(SemanticRole.STARTING, mapBg)
    val redTone = rememberSemanticTone(SemanticRole.DEADLINE, mapBg)
    val textMeasurer = rememberTextMeasurer()

    var zoom by remember(grid.roomId) { mutableFloatStateOf(1f) }
    var panX by remember(grid.roomId) { mutableFloatStateOf(0f) }
    var panY by remember(grid.roomId) { mutableFloatStateOf(0f) }
    var inspectHint by remember(grid.roomId, bookingRange.label) { mutableStateOf<String?>(null) }

    val minX = remember(grid) {
        minOf(
            grid.seats.minOfOrNull { it.x } ?: 0,
            grid.elements.minOfOrNull { it.x } ?: Int.MAX_VALUE,
        ).coerceAtLeast(0)
    }
    val minY = remember(grid) {
        minOf(
            grid.seats.minOfOrNull { it.y } ?: 0,
            grid.elements.minOfOrNull { it.y } ?: Int.MAX_VALUE,
        ).coerceAtLeast(0)
    }
    val spanX = ((grid.gridWidth - minX) + 2).coerceAtLeast(6)
    val spanY = ((grid.gridHeight - minY) + 2).coerceAtLeast(6)
    val aspect = (spanX.toFloat() / spanY.toFloat()).coerceIn(0.95f, 1.45f)

    val statusText = when {
        pickedSeatNum != null -> "已选 ${pickedSeatNum}号 · 再次点按可取消"
        inspectHint != null -> inspectHint!!
        zoom > 1.01f -> "拖动查看各区，双击复位，点绿色选座"
        else -> "双击或点 + 放大看座号，点绿色选座"
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (pickedSeatNum != null) FontWeight.SemiBold else FontWeight.Normal,
                color = if (pickedSeatNum != null) colors.primary else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (zoom > 1.01f) {
                    Surface(
                        onClick = {
                            zoom = 1f
                            panX = 0f
                            panY = 0f
                        },
                        shape = RoundedCornerShape(8.dp),
                        color = colors.controlSurface,
                    ) {
                        Text(
                            "复位",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                        )
                    }
                }
                Surface(
                    onClick = {
                        zoom = (zoom - 0.75f).coerceAtLeast(1f)
                        if (zoom <= 1.01f) {
                            zoom = 1f
                            panX = 0f
                            panY = 0f
                        }
                    },
                    enabled = zoom > 1.01f,
                    shape = RoundedCornerShape(8.dp),
                    color = colors.controlSurface,
                ) {
                    Text("−", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
                Text(
                    text = "${(zoom * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.onSurfaceVariant,
                )
                Surface(
                    onClick = { zoom = (zoom + 0.75f).coerceAtMost(3.25f) },
                    enabled = zoom < 3.24f,
                    shape = RoundedCornerShape(8.dp),
                    color = colors.controlSurface,
                ) {
                    Text("+", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = mapBg,
            border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
                .clip(RoundedCornerShape(16.dp)),
        ) {
            val seatLabelStyle = MaterialTheme.typography.labelSmall.copy(
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            )
            val landmarkStyle = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(grid, bookingRange, zoom, panX, panY) {
                        detectTapGestures(
                            onDoubleTap = { tap ->
                                if (zoom > 1.01f) {
                                    zoom = 1f
                                    panX = 0f
                                    panY = 0f
                                } else {
                                    val nextZoom = 2.5f
                                    val maxShiftX = size.width * (nextZoom - 1f) * 0.65f
                                    val maxShiftY = size.height * (nextZoom - 1f) * 0.65f
                                    val dx = (size.width / 2f - tap.x) * (nextZoom - 1f)
                                    val dy = (size.height / 2f - tap.y) * (nextZoom - 1f)
                                    zoom = nextZoom
                                    panX = dx.coerceIn(-maxShiftX, maxShiftX)
                                    panY = dy.coerceIn(-maxShiftY, maxShiftY)
                                }
                            },
                            onTap = { tap ->
                                val pad = 12.dp.toPx()
                                val baseCell = minOf(
                                    (size.width - pad * 2) / spanX,
                                    (size.height - pad * 2) / spanY,
                                )
                                val cell = baseCell * zoom
                                val offsetX = (size.width - spanX * cell) / 2f + panX
                                val offsetY = (size.height - spanY * cell) / 2f + panY
                                val hitRadius = maxOf(cell * 1.15f, 22.dp.toPx())
                                var bestFree: String? = null
                                var bestFreeDist = hitRadius
                                var bestAnySeat: String? = null
                                var bestAnyDist = hitRadius
                                var bestAnyReservable = true
                                grid.seats.forEach { seat ->
                                    val cx = offsetX + (seat.x - minX + 1f) * cell
                                    val cy = offsetY + (seat.y - minY + 1f) * cell
                                    val d = hypot(tap.x - cx, tap.y - cy)
                                    if (d < bestAnyDist) {
                                        bestAnyDist = d
                                        bestAnySeat = seat.seatNum
                                        bestAnyReservable = seat.reservable
                                    }
                                    if (seat.reservable && seat.seatNum !in bookingRange.occupiedSeatNums && d < bestFreeDist) {
                                        bestFreeDist = d
                                        bestFree = seat.seatNum
                                    }
                                }
                                if (bestFree != null) {
                                    inspectHint = null
                                    onPickSeat(bestFree)
                                } else if (bestAnySeat != null) {
                                    val st = bookingRange.seatStatusByNum[bestAnySeat]
                                    val reason = when {
                                        !bestAnyReservable -> "不可预约"
                                        st == 0 -> "待签到（不可选）"
                                        st == 5 -> "被监督中（不可选）"
                                        else -> "已被占用（不可选）"
                                    }
                                    inspectHint = "${bestAnySeat}号 · $reason"
                                }
                            },
                        )
                    }
                    .then(
                        if (zoom > 1.01f) {
                            Modifier.pointerInput(zoom) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val maxShiftX = size.width * (zoom - 1f) * 0.65f
                                    val maxShiftY = size.height * (zoom - 1f) * 0.65f
                                    panX = (panX + dragAmount.x).coerceIn(-maxShiftX, maxShiftX)
                                    panY = (panY + dragAmount.y).coerceIn(-maxShiftY, maxShiftY)
                                }
                            }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                val pad = 12.dp.toPx()
                val baseCell = minOf(
                    (size.width - pad * 2) / spanX,
                    (size.height - pad * 2) / spanY,
                )
                val cell = baseCell * zoom
                val offsetX = (size.width - spanX * cell) / 2f + panX
                val offsetY = (size.height - spanY * cell) / 2f + panY
                val showSeatNumbers = cell >= 18.dp.toPx()
                val showLandmarks = cell >= 11.dp.toPx()

                // 绘制建筑设施（门/柱/窗/桌等）并标明文字
                grid.elements.forEach { el ->
                    val cx = offsetX + (el.x - minX + 1f) * cell
                    val cy = offsetY + (el.y - minY + 1f) * cell
                    if (cx < -cell || cx > size.width + cell || cy < -cell || cy > size.height + cell) return@forEach
                    val boxSize = maxOf(cell * 0.82f, 10.dp.toPx())
                    val elColor = when (el.type) {
                        LibrarySeatMapElementType.DOOR -> colors.primary.copy(alpha = 0.22f)
                        LibrarySeatMapElementType.WINDOW -> colors.secondary.copy(alpha = 0.22f)
                        LibrarySeatMapElementType.COLUMN -> colors.outline.copy(alpha = 0.28f)
                        else -> colors.outlineVariant.copy(alpha = 0.30f)
                    }
                    drawRoundRect(
                        color = elColor,
                        topLeft = Offset(cx - boxSize / 2f, cy - boxSize / 2f),
                        size = Size(boxSize, boxSize),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    )
                    if (showLandmarks) {
                        val glyph = el.label.take(1).ifBlank {
                            when (el.type) {
                                LibrarySeatMapElementType.DOOR -> "门"
                                LibrarySeatMapElementType.COLUMN -> "柱"
                                LibrarySeatMapElementType.WINDOW -> "窗"
                                LibrarySeatMapElementType.ELEVATOR -> "梯"
                                LibrarySeatMapElementType.TOILET -> "卫"
                                LibrarySeatMapElementType.SHELF -> "架"
                                else -> ""
                            }
                        }
                        if (glyph.isNotEmpty()) {
                            val measured = textMeasurer.measure(glyph, style = landmarkStyle)
                            drawText(
                                textLayoutResult = measured,
                                color = colors.onSurfaceVariant,
                                topLeft = Offset(
                                    cx - measured.size.width / 2f,
                                    cy - measured.size.height / 2f,
                                ),
                            )
                        }
                    }
                }

                // 绘制全部圆角方格座位（绿可选 / 黄待签 / 红已签 / 灰监督或不可选 / 主色高亮已选）
                val seatBox = (cell * 0.78f).coerceIn(5.dp.toPx(), 28.dp.toPx())
                val seatCorner = CornerRadius((seatBox * 0.28f).coerceIn(1.5.dp.toPx(), 6.dp.toPx()))
                grid.seats.forEach { seat ->
                    val cx = offsetX + (seat.x - minX + 1f) * cell
                    val cy = offsetY + (seat.y - minY + 1f) * cell
                    if (cx < -cell || cx > size.width + cell || cy < -cell || cy > size.height + cell) return@forEach
                    val isPicked = seat.seatNum == pickedSeatNum
                    val status = bookingRange.seatStatusByNum[seat.seatNum]
                    val fillColor = when {
                        isPicked -> colors.primary
                        !seat.reservable -> colors.outlineVariant.copy(alpha = 0.55f)
                        status == null -> greenTone.mark
                        status == 0 -> yellowTone.mark
                        status == 5 -> colors.outline
                        else -> redTone.mark
                    }
                    val drawSize = if (isPicked) seatBox * 1.15f else seatBox
                    drawRoundRect(
                        color = fillColor,
                        topLeft = Offset(cx - drawSize / 2f, cy - drawSize / 2f),
                        size = Size(drawSize, drawSize),
                        cornerRadius = seatCorner,
                    )
                    if (isPicked) {
                        val ringSize = drawSize + 4.dp.toPx()
                        drawRoundRect(
                            color = colors.primary,
                            topLeft = Offset(cx - ringSize / 2f, cy - ringSize / 2f),
                            size = Size(ringSize, ringSize),
                            cornerRadius = CornerRadius(seatCorner.x + 2.dp.toPx()),
                            style = Stroke(width = 1.6.dp.toPx()),
                        )
                    }
                    if (showSeatNumbers) {
                        val shortNum = seat.seatNum.trimStart('0').ifEmpty { "0" }
                        val measured = textMeasurer.measure(shortNum, style = seatLabelStyle)
                        val inkColor = when {
                            isPicked -> colors.onPrimary
                            fillColor.luminance() > 0.35f -> Color(0xFF141414)
                            else -> Color.White
                        }
                        drawText(
                            textLayoutResult = measured,
                            color = inkColor,
                            topLeft = Offset(
                                cx - measured.size.width / 2f,
                                cy - measured.size.height / 2f,
                            ),
                        )
                    }
                }
            }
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
private fun LibrarySeatStartupFailureCard(message: String, onRetry: () -> Unit) {
    GroupedCardRow(
        position = GroupedCardPosition.SINGLE,
        color = MaterialTheme.colorScheme.contentCard,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("无法查询自习室座位", style = MaterialTheme.typography.titleMedium)
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onRetry) { Text("重试") }
        }
    }
}

private fun buildReservationSingleLineSummary(item: LibrarySeatReservation, today: LocalDate): String {
    val window = formatReservationWindow(item, today)
    val deadline = reservationCompactDeadline(item)
    return if (deadline != null) "$window · $deadline" else window
}

private fun formatReservationWindow(item: LibrarySeatReservation, today: LocalDate): String {
    if (item.startTimeEpochMillis <= 0L || item.endTimeEpochMillis <= 0L) {
        return item.today.ifBlank { "有效预约" }
    }
    val start = Instant.fromEpochMilliseconds(item.startTimeEpochMillis).toLocalDateTime(SchoolTimeZone)
    val end = Instant.fromEpochMilliseconds(item.endTimeEpochMillis).toLocalDateTime(SchoolTimeZone)
    val dayLabel = when {
        start.date == today -> "今天"
        start.date == dateFor(LibrarySeatDayOption.TOMORROW, today) -> "明天"
        else -> "${start.date.monthNumber}月${start.date.dayOfMonth}日"
    }
    val sh = start.hour.toString().padStart(2, '0')
    val sm = start.minute.toString().padStart(2, '0')
    val eh = end.hour.toString().padStart(2, '0')
    val em = end.minute.toString().padStart(2, '0')
    return "$dayLabel $sh:$sm–$eh:$em"
}

private fun reservationCompactDeadline(item: LibrarySeatReservation): String? {
    if (item.expireTimeEpochMillis <= 0L) return item.durationHours.takeIf { it.isNotBlank() }?.let { "${it}小时" }
    val expire = Instant.fromEpochMilliseconds(item.expireTimeEpochMillis).toLocalDateTime(SchoolTimeZone)
    val hh = expire.hour.toString().padStart(2, '0')
    val mm = expire.minute.toString().padStart(2, '0')
    return when (item.status) {
        LibrarySeatReservationStatus.WAIT_CHECK_IN -> "$hh:$mm 前签到"
        LibrarySeatReservationStatus.AWAY -> "$hh:$mm 前落座"
        LibrarySeatReservationStatus.SUPERVISED -> "$hh:$mm 前确认"
        else -> item.durationHours.takeIf { it.isNotBlank() }?.let { "${it}小时" }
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
