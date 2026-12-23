package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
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
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toLocalDateTime
import team.bjtuss.bjtuselfservice.shared.currentPlatform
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
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleWideDialog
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
    val focusManager = LocalFocusManager.current
    val nowSchool = model.currentSchoolDateTime()
    var pendingConfirm by remember(state.todayDate) { mutableStateOf<SeatPendingConfirmation?>(null) }

    // LazyColumn 默认按首个可见 item 的 key 锚定：首次加载前「日期切换器」是第 0 项，
    // 加载完成后在其上方插入「我的预约」会把列表锚回日期切换器，使预约卡被滚出顶栏上方。
    // 除了固定顶部锚点 item key（见 LibrarySeatMainContent）外，这里在首次加载完成且用户
    // 尚未手动滚动时再归位到 index 0 兜底；已经手动滚动过则保持当前浏览位置，刷新不拉回。
    var listUserScrolled by remember(listState) { mutableStateOf(false) }
    var initialTopRestored by remember(listState) { mutableStateOf(false) }
    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            if (index != 0 || offset != 0) listUserScrolled = true
        }
    }
    val initialSnapshotReady = state.activeSnapshot != null
    LaunchedEffect(listState, initialSnapshotReady) {
        if (initialSnapshotReady && !initialTopRestored) {
            if (!listUserScrolled && !listState.canScrollBackward) {
                listState.requestScrollToItem(0, 0)
            }
            initialTopRestored = true
        }
    }

    // 预约成功后会紧接着刷新并把「我的预约」插入列表最顶部；用户在下面挑自习室时若不回顶，
    // 新插入的预约卡会被锚点推到顶栏上方。这里仅在预约成功事件后回顶两次（立即一次 + 刷新落地后一次），
    // 普通手动刷新仍保持用户当前滚动位置。
    var lastHandledBookingSeq by remember(listState) { mutableLongStateOf(state.bookingSuccessSeq) }
    var pendingPostBookingTopAlign by remember(listState) { mutableStateOf(false) }
    LaunchedEffect(listState, state.bookingSuccessSeq) {
        if (state.bookingSuccessSeq > lastHandledBookingSeq) {
            lastHandledBookingSeq = state.bookingSuccessSeq
            pendingPostBookingTopAlign = true
            listState.requestScrollToItem(0, 0)
        }
    }
    LaunchedEffect(listState, pendingPostBookingTopAlign, state.refreshing, state.loading, state.currentReservations.size) {
        if (pendingPostBookingTopAlign && !state.refreshing && !state.loading) {
            listState.requestScrollToItem(0, 0)
            pendingPostBookingTopAlign = false
        }
    }

    // 主列表一开始滚动就清掉当前焦点，避免点选过的自习室卡片保留焦点框并被 LazyColumn Pin 住。
    LaunchedEffect(listState, focusManager) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) focusManager.clearFocus(force = true)
        }
    }

    LaunchedEffect(model, holdNetwork) {
        if (holdNetwork) return@LaunchedEffect
        model.initialize()
        while (true) {
            kotlinx.coroutines.delay(1_000)
            if (model.reconcileDate()) {
                model.initialize()
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // 可用宽度达到阈值或宿主进入宽屏布局（桌面/平板）时，选座详情使用左右分栏居中弹窗；
        // 竖屏手机保留底部 Sheet（仅标题区可下拉关闭）。
        val wideDetailLayout = expanded || maxWidth >= SeatDetailWideMinWidth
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
                onOpenRoom = { roomId -> scope.launch { model.openRoomDetail(roomId) } },
                onRetry = { scope.launch { model.retry() } },
                onDismissFailure = model::dismissFailure,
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
                actionInProgress = state.actionInProgress,
                wideLayout = wideDetailLayout,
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

        // 预约/签到/暂离/退座/取消的成功或失败结果统一用居中系统警告框展示，
        // 放在最上层组合，预约失败时也能压在仍打开的选座 sheet 之上。
        state.resultDialog?.let { dialog ->
            SeatResultAlert(
                dialog = dialog,
                onDismiss = model::dismissResultDialog,
            )
        }

        // 顶栏「…」菜单打开的「违约与取消记录」面板：宽屏居中宽弹窗、窄屏二级 Sheet，
        // 显示/加载/刷新/关闭完全由模型状态驱动。
        if (state.rulePanel.visible) {
            LibrarySeatRulePanel(
                panel = state.rulePanel,
                wideLayout = wideDetailLayout,
                onSelectFilter = model::selectRuleFilter,
                onRefresh = { scope.launch { model.refreshRulePanel() } },
                onRetry = { scope.launch { model.retryRulePanel() } },
                onDismiss = model::closeRulePanel,
            )
        }
    }
}

@Composable
private fun SeatResultAlert(
    dialog: LibrarySeatResultDialog,
    onDismiss: () -> Unit,
) {
    AppleAlert(
        title = dialog.title,
        message = dialog.message,
        actions = listOf(
            // Default 角色没有 Cancel 语义：Android/桌面回退对话框不能点外部或按返回键误关，
            // 与「座位签到」二次确认弹窗采用同一套 AppleAlert 外观。
            AppleAlertAction(label = "知道了", role = AppleAlertRole.Default, onClick = onDismiss),
        ),
        onDismissRequest = onDismiss,
    )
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
    onOpenRoom: (Long) -> Unit,
    onRetry: () -> Unit,
    onDismissFailure: () -> Unit,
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
        // 固定顶部锚点 item（key 永不随预约/日期条显隐或加载阶段变化）：
        // 「我的预约」与日期切换器始终同属第 0 项，异步插入预约不会改变首个 item 的 key，
        // LazyColumn 不会把日期切换器当成旧锚点而把新插入的预约卡挤出视口上方；
        // 切换日期或加载刷新期间顶部日期选择器也保持原位。
        item(key = "seat-top-anchor") {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (state.currentReservations.isNotEmpty()) {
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
                if (state.showDayPicker || (state.failure != null && snapshot != null)) {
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
                    LibrarySeatOverviewCard(
                        snapshot = snapshot,
                        dayOption = state.dayOption,
                        selectedSlot = selectedSlot,
                        nowSchool = nowSchool,
                        expanded = expanded,
                        onSelectSlot = onSelectSlot,
                    )
                }

                // 默认显示全部自习室，不再提供「仅看有空座」筛选或顶部网页预约入口。
                val rooms = snapshot.rooms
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
                    // 6 间自习室顺序稳定，不加 animateItem 位置补间：避免被 PinnableContainer 挂起的离屏卡片
                    // 在重新进屏时做跨屏飞行动画。
                    Box(
                        Modifier.padding(top = if (index == 0) 0.dp else ExpressiveSpacing.connection),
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
    val palette = rememberSeatStatusPalette()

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
                val statusSwatch = when (item.status) {
                    LibrarySeatReservationStatus.IN_USE -> palette.available
                    LibrarySeatReservationStatus.WAIT_CHECK_IN,
                    LibrarySeatReservationStatus.AWAY,
                    -> palette.waitCheckIn
                    LibrarySeatReservationStatus.SUPERVISED -> palette.checkedIn
                    LibrarySeatReservationStatus.OTHER -> palette.supervised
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
                                color = statusSwatch.capsuleBg,
                                contentColor = statusSwatch.capsuleFg,
                                border = BorderStroke(0.75.dp, statusSwatch.capsuleBorder),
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
                                palette.checkedIn.bar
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
                                        color = palette.checkedIn.capsuleBg,
                                        contentColor = palette.checkedIn.capsuleFg,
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
    expanded: Boolean,
    onSelectSlot: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val palette = rememberSeatStatusPalette()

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
                SeatTotalRect(count = snapshot.totalCapacity, palette = palette)
            }

            // 全页唯一的统一图例：与下方总数框、4 色数字胶囊及占比条像素级同色。
            SeatLegendBar(palette = palette)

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
                        palette = palette,
                        onClick = { if (summary.isOpen) onSelectSlot(summary.slot.key) },
                    )
                }
            }
        }
    }
}

/**
 * 顶部统一图例：
 * - 「总数」复用与右上角数字框完全一致的描边矩形；
 * - 「可选 / 待签 / 已签 / 监督」直接复用与下方数字胶囊完全一致的底色、描边与文字色，
 *   并在胶囊左侧嵌一枚同色相小圆点与下方 4 段占比条及 2D 平面图一一对应。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeatLegendBar(palette: SeatStatusPalette) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = palette.totalBg,
            border = BorderStroke(1.dp, palette.totalBorder),
        ) {
            Text(
                text = "总数",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = palette.totalFg,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
        LegendStatusChip(swatch = palette.available, label = "可选")
        LegendStatusChip(swatch = palette.waitCheckIn, label = "待签")
        LegendStatusChip(swatch = palette.checkedIn, label = "已签")
        LegendStatusChip(swatch = palette.supervised, label = "监督")
    }
}

@Composable
private fun LegendStatusChip(swatch: SeatStatusSwatch, label: String) {
    Surface(
        shape = ExpressiveCorners.capsule,
        color = swatch.capsuleBg,
        contentColor = swatch.capsuleFg,
        border = BorderStroke(0.75.dp, swatch.capsuleBorder),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        ) {
            Surface(
                shape = ExpressiveCorners.capsule,
                color = swatch.bar,
                modifier = Modifier.size(6.dp),
            ) {}
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = swatch.capsuleFg,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun LibrarySeatOverviewSlotRow(
    summary: LibrarySeatSlotSummary,
    phase: LibrarySeatSlotPhase,
    selected: Boolean,
    palette: SeatStatusPalette,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val isEnded = summary.availability == LibrarySeatSlotAvailability.ENDED
    val isInteractive = summary.isOpen
    val rowBg = when {
        selected -> palette.selectedSlotBg
        !isInteractive -> palette.disabledSlotBg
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
                    palette = palette,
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
    val palette = rememberSeatStatusPalette()
    val activeStats = selectedSlot?.let { room.statsFor(it) } ?: room.openSlotStats.firstOrNull()

    GroupedCardRow(
        position = position,
        // 鼠标点击打开/关闭选座后不保留焦点，卡片不会挂着蓝色焦点框并被列表复用。
        modifier = Modifier.focusProperties { canFocus = false },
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
                SeatTotalRect(count = room.capacity, palette = palette)
            }

            if (activeStats != null && activeStats.isOpen) {
                SeatUnifiedMetricsBlock(
                    total = activeStats.capacity,
                    available = activeStats.availableCount,
                    waitCheckIn = activeStats.waitCheckInCount,
                    checkedInAndAway = activeStats.checkedInAndAwayCount,
                    supervised = activeStats.supervisedCount,
                    palette = palette,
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
 * - 上行：可选 `[总数]` 矩形 + 固定顺序 4 色数字胶囊（绿 / 黄 / 红 / 灰，与顶部图例同色板）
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
    palette: SeatStatusPalette,
    showTotalInline: Boolean,
) {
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
                SeatTotalRect(count = total, palette = palette)
            }
            SeatNumberCapsule(
                count = available,
                swatch = palette.available,
                description = "可选 $available",
            )
            SeatNumberCapsule(
                count = waitCheckIn,
                swatch = palette.waitCheckIn,
                description = "待签到 $waitCheckIn",
            )
            SeatNumberCapsule(
                count = checkedInAndAway,
                swatch = palette.checkedIn,
                description = "已签到 $checkedInAndAway",
            )
            SeatNumberCapsule(
                count = supervised,
                swatch = palette.supervised,
                description = "被监督 $supervised",
            )
        }

        SeatFourSegmentBar(
            total = total,
            available = available,
            waitCheckIn = waitCheckIn,
            checkedInAndAway = checkedInAndAway,
            supervised = supervised,
            availableColor = palette.available.bar,
            waitColor = palette.waitCheckIn.bar,
            checkedInColor = palette.checkedIn.bar,
            supervisedColor = palette.supervised.bar,
            trackColor = palette.barTrack,
        )
    }
}

/** 浅描边小矩形：代表总数。 */
@Composable
private fun SeatTotalRect(count: Int, palette: SeatStatusPalette) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = palette.totalBg,
        border = BorderStroke(1.dp, palette.totalBorder),
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = "总数 $count"
        },
    ) {
        Text(
            text = "$count",
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = palette.totalFg,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
        )
    }
}

/** 纯数字彩色胶囊：与顶部图例胶囊共用 [SeatStatusSwatch]，单行不折行。 */
@Composable
private fun SeatNumberCapsule(
    count: Int,
    swatch: SeatStatusSwatch,
    description: String,
    compact: Boolean = false,
) {
    Surface(
        shape = ExpressiveCorners.capsule,
        color = swatch.capsuleBg,
        contentColor = swatch.capsuleFg,
        border = BorderStroke(0.75.dp, swatch.capsuleBorder),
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

private val SeatDetailWideMinWidth = 680.dp

private const val SEAT_MAP_MIN_ZOOM = 1f
private const val SEAT_MAP_MAX_ZOOM = 3.5f
private const val SEAT_MAP_DOUBLE_TAP_ZOOM = 2.5f
private const val SEAT_MAP_ZOOM_STEP = 0.75f
private const val SEAT_MAP_PAN_LIMIT_FACTOR = 0.65f

/**
 * 2D 座位平面图的缩放/平移状态：双指捏合、双击、按钮、桌面滚轮与拖拽共享同一份数据，
 * 百分比文本与按钮双向同步；缩小回 100% 时平移复位。
 */
@Stable
internal class SeatMapTransformState {
    var zoom by mutableFloatStateOf(SEAT_MAP_MIN_ZOOM)
        private set
    var panX by mutableFloatStateOf(0f)
        private set
    var panY by mutableFloatStateOf(0f)
        private set
    var viewportWidth by mutableFloatStateOf(0f)
        private set
    var viewportHeight by mutableFloatStateOf(0f)
        private set

    val isZoomed: Boolean get() = zoom > 1.01f

    fun updateViewport(width: Float, height: Float) {
        viewportWidth = width
        viewportHeight = height
        if (isZoomed) clampPanToBounds() else reset()
    }

    fun reset() {
        zoom = SEAT_MAP_MIN_ZOOM
        panX = 0f
        panY = 0f
    }

    /** 以 [focalPoint]（画布像素坐标）为中心缩放并按双指位移平移，用于双指捏合与桌面滚轮。 */
    fun applyPinch(scaleChange: Float, panChange: Offset, focalPoint: Offset) {
        if (viewportWidth <= 0f || viewportHeight <= 0f) return
        val oldZoom = zoom
        val targetZoom = (oldZoom * scaleChange).coerceIn(SEAT_MAP_MIN_ZOOM, SEAT_MAP_MAX_ZOOM)
        val nextZoom = if (targetZoom <= SEAT_MAP_MIN_ZOOM + 0.01f) SEAT_MAP_MIN_ZOOM else targetZoom
        val ratio = nextZoom / oldZoom
        val focalX = focalPoint.x - viewportWidth / 2f
        val focalY = focalPoint.y - viewportHeight / 2f
        panX = panX + panChange.x + (focalX - panX) * (1f - ratio)
        panY = panY + panChange.y + (focalY - panY) * (1f - ratio)
        zoom = nextZoom
        if (isZoomed) clampPanToBounds() else reset()
    }

    fun panBy(delta: Offset) {
        if (!isZoomed) return
        panX += delta.x
        panY += delta.y
        clampPanToBounds()
    }

    fun zoomIn() = zoomTo(zoom + SEAT_MAP_ZOOM_STEP)

    fun zoomOut() = zoomTo(zoom - SEAT_MAP_ZOOM_STEP)

    fun zoomTo(targetZoom: Float) {
        val next = targetZoom.coerceIn(SEAT_MAP_MIN_ZOOM, SEAT_MAP_MAX_ZOOM)
        if (next <= SEAT_MAP_MIN_ZOOM + 0.01f) {
            reset()
            return
        }
        zoom = next
        clampPanToBounds()
    }

    fun applyDoubleTap(tap: Offset) {
        if (isZoomed) {
            reset()
            return
        }
        if (viewportWidth <= 0f || viewportHeight <= 0f) return
        val nextZoom = SEAT_MAP_DOUBLE_TAP_ZOOM
        val dx = (viewportWidth / 2f - tap.x) * (nextZoom - 1f)
        val dy = (viewportHeight / 2f - tap.y) * (nextZoom - 1f)
        zoom = nextZoom
        panX = dx
        panY = dy
        clampPanToBounds()
    }

    private fun clampPanToBounds() {
        if (!isZoomed) {
            reset()
            return
        }
        if (viewportWidth <= 0f || viewportHeight <= 0f) return
        val maxShiftX = viewportWidth * (zoom - 1f) * SEAT_MAP_PAN_LIMIT_FACTOR
        val maxShiftY = viewportHeight * (zoom - 1f) * SEAT_MAP_PAN_LIMIT_FACTOR
        panX = panX.coerceIn(-maxShiftX, maxShiftX)
        panY = panY.coerceIn(-maxShiftY, maxShiftY)
    }
}

private sealed interface SeatMapGestureOutcome {
    data class Tap(val position: Offset) : SeatMapGestureOutcome
    data object Ignored : SeatMapGestureOutcome
}

private fun centroidOf(points: Collection<Offset>): Offset {
    if (points.isEmpty()) return Offset.Zero
    var sumX = 0f
    var sumY = 0f
    points.forEach { sumX += it.x; sumY += it.y }
    val count = points.size.toFloat()
    return Offset(sumX / count, sumY / count)
}

private fun spanOf(points: Collection<Offset>): Float {
    val iterator = points.iterator()
    if (!iterator.hasNext()) return 0f
    val first = iterator.next()
    if (!iterator.hasNext()) return 0f
    val second = iterator.next()
    return (first - second).getDistance()
}

/**
 * 平面图单次手势判定：
 * - 检测到双指后始终消费事件，按双指中心缩放/平移，双指数变化不产生点击；
 * - 放大后单指拖动始终消费并平移，外层滚动容器与弹层无法抢走手势；
 * - 未放大时单指拖动不消费，交给外层滚动；轻点返回 [SeatMapGestureOutcome.Tap]。
 */
private suspend fun AwaitPointerEventScope.trackSeatMapGesture(
    firstDown: PointerInputChange,
    transform: SeatMapTransformState,
    touchSlop: Float,
): SeatMapGestureOutcome {
    val active = mutableMapOf<PointerId, Offset>(firstDown.id to firstDown.position)
    val downPosition = firstDown.position
    val firstPointerId = firstDown.id
    var lastSinglePosition = firstDown.position
    var maxDistance = 0f
    var multiTouch = false
    var dragging = false
    var centroidReady = false
    var prevCentroid = Offset.Zero
    var prevSpan = 0f
    var prevRemainderPosition: Offset? = null

    while (true) {
        val event = awaitPointerEvent()
        val changes = event.changes
        changes.forEach { change ->
            if (change.pressed) active[change.id] = change.position else active.remove(change.id)
        }
        val pressedCount = active.size
        if (pressedCount == 0) {
            val wasConsumedByOther = changes.any { it.isConsumed }
            if (multiTouch || dragging) {
                changes.forEach { if (!it.isConsumed) it.consume() }
            }
            val upChange = changes.firstOrNull { it.id == firstPointerId }
            return if (!multiTouch && !dragging && maxDistance <= touchSlop && !wasConsumedByOther) {
                SeatMapGestureOutcome.Tap(upChange?.position ?: lastSinglePosition)
            } else {
                SeatMapGestureOutcome.Ignored
            }
        }
        if (pressedCount >= 2) {
            if (!multiTouch) {
                multiTouch = true
                dragging = false
            }
            changes.forEach { if (!it.isConsumed) it.consume() }
            val points = active.values.toList()
            val centroid = centroidOf(points)
            val span = spanOf(points)
            if (centroidReady) {
                val zoomChange = if (prevSpan > 0f && span > 0f) span / prevSpan else 1f
                val panChange = centroid - prevCentroid
                if (zoomChange != 1f || panChange != Offset.Zero) {
                    transform.applyPinch(zoomChange, panChange, centroid)
                }
            }
            prevCentroid = centroid
            prevSpan = span
            centroidReady = true
            prevRemainderPosition = null
            continue
        }
        if (multiTouch) {
            // 双指抬起一根后剩下一指：放大态继续跟手平移并消费事件，避免外层滚动接管。
            changes.forEach { if (!it.isConsumed) it.consume() }
            val remaining = active.values.firstOrNull() ?: continue
            val previous = prevRemainderPosition
            if (previous != null) {
                val delta = remaining - previous
                if (delta != Offset.Zero && transform.isZoomed) transform.panBy(delta)
            }
            prevRemainderPosition = remaining
            continue
        }
        val change = changes.firstOrNull { it.id == firstPointerId } ?: continue
        if (change.isConsumed && !dragging) {
            // 外层先前已滚走时仍继续监听：若第二指随后落下，立即交给多指分支消费并捏合缩放。
            continue
        }
        val delta = change.position - lastSinglePosition
        lastSinglePosition = change.position
        maxDistance = maxOf(maxDistance, (change.position - downPosition).getDistance())
        if (transform.isZoomed) {
            if (!dragging && maxDistance > touchSlop) dragging = true
            if (dragging) {
                if (!change.isConsumed) change.consume()
                if (delta != Offset.Zero) transform.panBy(delta)
            }
        }
    }
}

private data class SeatMapBounds(
    val minX: Int,
    val minY: Int,
    val spanX: Int,
    val spanY: Int,
    val aspect: Float,
)

private fun seatMapBoundsFor(grid: LibrarySeatRoomGrid): SeatMapBounds {
    val minX = minOf(
        grid.seats.minOfOrNull { it.x } ?: 0,
        grid.elements.minOfOrNull { it.x } ?: Int.MAX_VALUE,
    ).coerceAtLeast(0)
    val minY = minOf(
        grid.seats.minOfOrNull { it.y } ?: 0,
        grid.elements.minOfOrNull { it.y } ?: Int.MAX_VALUE,
    ).coerceAtLeast(0)
    val spanX = ((grid.gridWidth - minX) + 2).coerceAtLeast(6)
    val spanY = ((grid.gridHeight - minY) + 2).coerceAtLeast(6)
    val aspect = (spanX.toFloat() / spanY.toFloat()).coerceIn(0.95f, 1.45f)
    return SeatMapBounds(minX, minY, spanX, spanY, aspect)
}

internal fun seatMapStatusText(
    pickedSeatNum: String?,
    inspectHint: String?,
    zoomed: Boolean,
    mobileHints: Boolean,
): String = when {
    pickedSeatNum != null -> "再次点按可取消"
    inspectHint != null -> inspectHint
    zoomed -> "拖动查看，双击复位，点绿色选座"
    mobileHints -> "双指缩放或双击放大，点绿色选座"
    else -> "滚轮或按钮缩放，点绿色选座"
}

@Composable
private fun SeatMapZoomControls(
    transform: SeatMapTransformState,
    colors: ColorScheme,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (transform.isZoomed) {
            Surface(
                onClick = transform::reset,
                shape = RoundedCornerShape(8.dp),
                color = colors.controlSurface,
                modifier = Modifier.semantics { contentDescription = "重置座位图缩放" },
            ) {
                Text(
                    "复位",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                )
            }
        }
        Surface(
            onClick = transform::zoomOut,
            enabled = transform.isZoomed,
            shape = RoundedCornerShape(8.dp),
            color = colors.controlSurface,
            modifier = Modifier.semantics { contentDescription = "缩小座位图" },
        ) {
            Text("−", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
        }
        Text(
            text = "${(transform.zoom * 100).toInt()}%",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = colors.onSurfaceVariant,
        )
        Surface(
            onClick = transform::zoomIn,
            enabled = transform.zoom < SEAT_MAP_MAX_ZOOM - 0.01f,
            shape = RoundedCornerShape(8.dp),
            color = colors.controlSurface,
            modifier = Modifier.semantics { contentDescription = "放大座位图" },
        ) {
            Text("+", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
        }
    }
}

@Composable
private fun SeatMapStatusRow(
    statusText: String,
    highlighted: Boolean,
    highlightColor: Color,
    colors: ColorScheme,
    transform: SeatMapTransformState,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
            color = if (highlighted) highlightColor else colors.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        SeatMapZoomControls(transform = transform, colors = colors)
    }
}

@Composable
private fun SeatDetailCloseButton(onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onDismiss,
        shape = RoundedCornerShape(8.dp),
        color = colors.controlSurface,
    ) {
        Text(
            text = "关闭",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun SeatRoomDateHeader(
    snapshot: LibrarySeatDaySnapshot,
    capacity: Int,
    palette: SeatStatusPalette,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${snapshot.date}，点选单段或相邻时段可连选",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        SeatTotalRect(count = capacity, palette = palette)
    }
}

@Composable
private fun SeatRoomSlotList(
    room: LibrarySeatRoomOverview,
    bookingSlotKeys: Set<String>,
    bookingRange: LibrarySeatBookingRange?,
    dayOption: LibrarySeatDayOption,
    nowSchool: LocalDateTime,
    palette: SeatStatusPalette,
    onToggleBookingSlot: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            val cardBg = when {
                isSelected -> palette.selectedSlotBg
                !stats.isOpen -> palette.disabledSlotBg
                else -> colors.nestedSurface
            }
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
                            palette = palette,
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
}

@Composable
private fun SeatGridLoadingRow() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExpressiveStatusIndicator(label = "正在加载座位图", modifier = Modifier.size(32.dp))
        Text("正在加载座位图与编号…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SeatGridFailureRow(message: String, onRetry: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRetry) { Text("重试") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeatFreeSeatGrid(
    freeSeats: List<String>,
    pickedSeatNum: String?,
    palette: SeatStatusPalette,
    showAllSeats: Boolean,
    onShowAllSeats: () -> Unit,
    onPickSeat: (String?) -> Unit,
) {
    val displayed = if (showAllSeats) freeSeats else freeSeats.take(60)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            displayed.forEach { seatNum ->
                val isPicked = seatNum == pickedSeatNum
                val pickedColors = palette.pickedSeat
                Surface(
                    onClick = { onPickSeat(seatNum) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (isPicked) pickedColors.fill else palette.available.capsuleBg,
                    contentColor = if (isPicked) pickedColors.onFill else palette.available.capsuleFg,
                    border = if (isPicked) {
                        BorderStroke(1.dp, pickedColors.ring)
                    } else {
                        BorderStroke(0.75.dp, palette.available.capsuleBorder)
                    },
                    modifier = Modifier.semantics { selected = isPicked },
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
            TextButton(onClick = onShowAllSeats) {
                Text("展开全部 ${freeSeats.size} 个可选空座")
            }
        }
    }
}

@Composable
private fun SeatBookButton(
    roomName: String,
    dayOption: LibrarySeatDayOption,
    pickedSeatNum: String?,
    bookingRange: LibrarySeatBookingRange?,
    loadingGrid: Boolean,
    gridFailureMessage: String?,
    hasSelectableSeat: Boolean,
    actionInProgress: Boolean,
    onRequestBook: (String, LibrarySeatBookingRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    val busy = actionInProgress || loadingGrid
    val enabled = pickedSeatNum != null &&
        bookingRange != null &&
        hasSelectableSeat &&
        !busy &&
        gridFailureMessage == null
    val pickedLabel = pickedSeatNum?.takeIf { bookingRange != null }?.let {
        "确认预约 ${formatSeatPickLabel(roomName, it)} 座位"
    }
    val label = when {
        actionInProgress -> "正在预约…"
        loadingGrid -> "正在加载座位图…"
        pickedLabel != null -> pickedLabel
        else -> "请先点选绿色空座"
    }
    val secondaryLabel = if (!busy && pickedLabel != null && bookingRange != null) {
        formatBookingRangeSummary(dayOption, bookingRange)
    } else {
        null
    }
    Button(
        onClick = {
            val seat = pickedSeatNum ?: return@Button
            val range = bookingRange ?: return@Button
            onRequestBook(seat, range)
        },
        enabled = enabled,
        modifier = modifier.heightIn(min = if (secondaryLabel != null) 56.dp else 44.dp),
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = LocalContentColor.current,
            )
            Spacer(Modifier.width(8.dp))
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(label)
            if (secondaryLabel != null) {
                Text(
                    text = secondaryLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalContentColor.current.copy(alpha = 0.85f),
                )
            }
        }
    }
}

/**
 * 预约按钮可用性除了「还有空座」外，还必须确认当前 pickedSeatNum 仍在 freeSeats 里：
 * loadDay 刷新后旧选中可能已被别人占，按钮不能因此放行。
 */
internal fun isPickedSeatBookable(pickedSeatNum: String?, freeSeats: List<String>): Boolean =
    pickedSeatNum != null && pickedSeatNum in freeSeats

/**
 * 自习室二维交互座位平面图：
 * - 还原官方 `seatgrid/roomid` 真实坐标 `(x, y)` 与门/柱/窗/桌等设施标识；
 * - 沿用全页统一 4 色（绿可选 / 黄待签 / 红已签 / 灰监督或不可选）；
 * - 缩放至足够粒度时直接在方格座位内绘出座号，点击任何座位都会立即给出状态反馈（可选则选中，已占则提示状态）；
 * - 支持双指捏合（以双指中心缩放）、桌面滚轮、`+ / − / 复位` 按钮、双击居中放大/复位与放大后单指拖拽平移；
 *   未放大时单指拖动不消费，留给外层滚动；检测到双指或放大后拖动时消费事件，防止外层滚动/弹层抢手势。
 */
@Composable
private fun SeatMapCanvas(
    grid: LibrarySeatRoomGrid,
    bookingRange: LibrarySeatBookingRange,
    pickedSeatNum: String?,
    palette: SeatStatusPalette,
    transform: SeatMapTransformState,
    onInspectHintChange: (String?) -> Unit,
    onPickSeat: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val mapBg = colors.nestedSurface
    val textMeasurer = rememberTextMeasurer()
    val bounds = remember(grid) { seatMapBoundsFor(grid) }
    val minX = bounds.minX
    val minY = bounds.minY
    val spanX = bounds.spanX
    val spanY = bounds.spanY
    val currentOnPickSeat by rememberUpdatedState(onPickSeat)
    val currentOnInspectHintChange by rememberUpdatedState(onInspectHintChange)

    val seatLabelStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 8.5.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
    )
    val landmarkStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 9.sp,
        fontWeight = FontWeight.SemiBold,
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = mapBg,
        border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.55f)),
        modifier = modifier.clip(RoundedCornerShape(16.dp)),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { transform.updateViewport(it.width.toFloat(), it.height.toFloat()) }
                .semantics { contentDescription = "可缩放座位平面图" }
                .pointerInput(grid.roomId, bookingRange, transform, minX, minY, spanX, spanY) {
                    val padPx = 12.dp.toPx()
                    val hitRadiusFloor = 22.dp.toPx()
                    val touchSlop = viewConfiguration.touchSlop
                    val doubleTapTimeoutMillis = viewConfiguration.doubleTapTimeoutMillis
                    val doubleTapSlop = touchSlop * 2f

                    fun handleSeatTap(tap: Offset) {
                        val width = transform.viewportWidth
                        val height = transform.viewportHeight
                        if (width <= 0f || height <= 0f) return
                        val baseCell = minOf(
                            (width - padPx * 2) / spanX,
                            (height - padPx * 2) / spanY,
                        )
                        val cell = baseCell * transform.zoom
                        val offsetX = (width - spanX * cell) / 2f + transform.panX
                        val offsetY = (height - spanY * cell) / 2f + transform.panY
                        val hitRadius = maxOf(cell * 1.15f, hitRadiusFloor)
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
                            currentOnInspectHintChange(null)
                            currentOnPickSeat(bestFree)
                        } else if (bestAnySeat != null) {
                            val st = bookingRange.seatStatusByNum[bestAnySeat]
                            val reason = when {
                                !bestAnyReservable -> "不可预约"
                                st == 0 -> "待签到（不可选）"
                                st == 5 -> "被监督中（不可选）"
                                else -> "已被占用（不可选）"
                            }
                            currentOnInspectHintChange("${bestAnySeat}号，$reason")
                        }
                    }

                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        val firstOutcome = trackSeatMapGesture(firstDown, transform, touchSlop)
                        if (firstOutcome is SeatMapGestureOutcome.Tap) {
                            val secondDown = withTimeoutOrNull(doubleTapTimeoutMillis) {
                                awaitFirstDown(requireUnconsumed = false)
                            }
                            if (secondDown == null) {
                                handleSeatTap(firstOutcome.position)
                            } else {
                                val secondOutcome = trackSeatMapGesture(secondDown, transform, touchSlop)
                                if (secondOutcome is SeatMapGestureOutcome.Tap) {
                                    val distance = (secondOutcome.position - firstOutcome.position).getDistance()
                                    if (distance <= doubleTapSlop) {
                                        transform.applyDoubleTap(secondOutcome.position)
                                    } else {
                                        handleSeatTap(firstOutcome.position)
                                        handleSeatTap(secondOutcome.position)
                                    }
                                } else {
                                    handleSeatTap(firstOutcome.position)
                                }
                            }
                        }
                    }
                }
                .pointerInput(grid.roomId, transform) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type != PointerEventType.Scroll) continue
                            val change = event.changes.firstOrNull() ?: continue
                            val wheelDelta = change.scrollDelta.y
                            if (wheelDelta == 0f) continue
                            val zoomIn = wheelDelta < 0f
                            if (zoomIn || transform.isZoomed) {
                                val factor = if (zoomIn) 1.12f else 1f / 1.12f
                                transform.applyPinch(factor, Offset.Zero, change.position)
                                change.consume()
                            }
                        }
                    }
                },
        ) {
            val pad = 12.dp.toPx()
            val width = size.width
            val height = size.height
            val zoom = transform.zoom
            val panX = transform.panX
            val panY = transform.panY
            val baseCell = minOf(
                (width - pad * 2) / spanX,
                (height - pad * 2) / spanY,
            )
            val cell = baseCell * zoom
            val offsetX = (width - spanX * cell) / 2f + panX
            val offsetY = (height - spanY * cell) / 2f + panY
            val showSeatNumbers = cell >= 18.dp.toPx()
            val showLandmarks = cell >= 11.dp.toPx()

            // 绘制建筑设施（门/柱/窗/桌等）并标明文字
            grid.elements.forEach { el ->
                val cx = offsetX + (el.x - minX + 1f) * cell
                val cy = offsetY + (el.y - minY + 1f) * cell
                if (cx < -cell || cx > width + cell || cy < -cell || cy > height + cell) return@forEach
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

            // 绘制全部圆角方格座位（绿可选 / 黄待签 / 红已签 / 灰监督或不可选 / 固定语义蓝高亮已选）
            val seatBox = (cell * 0.78f).coerceIn(5.dp.toPx(), 28.dp.toPx())
            val seatCorner = CornerRadius((seatBox * 0.28f).coerceIn(1.5.dp.toPx(), 6.dp.toPx()))
            grid.seats.forEach { seat ->
                val cx = offsetX + (seat.x - minX + 1f) * cell
                val cy = offsetY + (seat.y - minY + 1f) * cell
                if (cx < -cell || cx > width + cell || cy < -cell || cy > height + cell) return@forEach
                val isPicked = seat.seatNum == pickedSeatNum
                val status = bookingRange.seatStatusByNum[seat.seatNum]
                val (fillColor, inkColor) = when {
                    isPicked -> palette.pickedSeat.fill to palette.pickedSeat.onFill
                    !seat.reservable -> colors.outlineVariant.copy(alpha = 0.55f) to colors.onSurfaceVariant
                    status == null -> palette.available.bar to palette.available.onBar
                    status == 0 -> palette.waitCheckIn.bar to palette.waitCheckIn.onBar
                    status == 5 -> palette.supervised.bar to palette.supervised.onBar
                    else -> palette.checkedIn.bar to palette.checkedIn.onBar
                }
                val drawSize = if (isPicked) seatBox * 1.15f else seatBox
                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset(cx - drawSize / 2f, cy - drawSize / 2f),
                    size = Size(drawSize, drawSize),
                    cornerRadius = seatCorner,
                )
                if (isPicked) {
                    // 实心纯色圆角方块 + 紧贴外缘的一圈高亮描边（无间隙、无中心圆点）。
                    val ringStroke = 1.8.dp.toPx()
                    val ringSize = drawSize + ringStroke
                    drawRoundRect(
                        color = palette.pickedSeat.ring,
                        topLeft = Offset(cx - ringSize / 2f, cy - ringSize / 2f),
                        size = Size(ringSize, ringSize),
                        cornerRadius = CornerRadius(seatCorner.x + ringStroke / 2f),
                        style = Stroke(width = ringStroke),
                    )
                }
                if (showSeatNumbers) {
                    val shortNum = seat.seatNum.trimStart('0').ifEmpty { "0" }
                    val measured = textMeasurer.measure(shortNum, style = seatLabelStyle)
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

/**
 * 自习室详情与选座弹层：
 * - 竖屏手机：底部 `AppleSheet(fitContentHeight = true)`，只有顶部抓手/标题区可下拉关闭，
 *   正文滚动与平面图手势不会误关；内部 Column 不再套 `verticalScroll`，避免 Android 嵌套滚动崩溃；
 * - 横屏平板 / 桌面宽屏（可用宽度 ≥ 680.dp 或宽屏宿主）：左右分栏居中弹窗（约 88% × 86%），
 *   左栏时段与固定底部预约按钮，右栏顶部视图切换 + 缩放/关闭，下方整块高度给平面图或空座号网格；
 * - 支持单段或连续跨段选座（如 上午+下午=08:00–18:00、全天=08:00–23:55），自动取全段空闲交集；
 * - 提供「座位平面图 / 空座号」双视图选座，确认后弹 `AppleAlert` 二次确认再提交。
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
    actionInProgress: Boolean,
    wideLayout: Boolean,
    onToggleBookingSlot: (String) -> Unit,
    onPickSeat: (String?) -> Unit,
    onRequestBook: (seatNum: String, range: LibrarySeatBookingRange) -> Unit,
    onRetryGrid: () -> Unit,
    onOpenRoomInBrowser: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val palette = rememberSeatStatusPalette()
    val mobileHints = remember { currentPlatform().isMobile }
    var pickerMode by remember(room.id) { mutableIntStateOf(0) } // 0 = 平面图（若可用）, 1 = 空座号
    var showAllSeats by remember(room.id, bookingRange?.label) { mutableStateOf(false) }
    var inspectHint by remember(room.id, bookingRange?.label) { mutableStateOf<String?>(null) }
    val mapTransform = remember(room.id) { SeatMapTransformState() }
    val freeSeats = remember(grid, bookingRange) {
        if (grid != null && bookingRange != null) grid.freeSeatNums(bookingRange.occupiedSeatNums) else emptyList()
    }
    val hasSelectableSeat = grid != null &&
        bookingRange != null &&
        !loadingGrid &&
        gridFailureMessage == null &&
        freeSeats.isNotEmpty() &&
        isPickedSeatBookable(pickedSeatNum, freeSeats)
    val statusText = seatMapStatusText(pickedSeatNum, inspectHint, mapTransform.isZoomed, mobileHints)
    val showMap = grid != null && grid.hasMapLayout && pickerMode == 0
    val emptySeatsMessage = "所选时段内暂无全段空闲座位，可尝试取消跨段连选或切换其他自习室。"

    if (wideLayout) {
        AppleWideDialog(onDismissRequest = onDismiss) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = "自习室选座分栏弹窗" },
                shape = RoundedCornerShape(ExpressiveCorners.group),
                color = colors.contentCard,
                border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.55f)),
                shadowElevation = 12.dp,
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    // 左栏（约 36%）：房间名称、日期、图例、时段卡片，栏内独立滚动，底部固定主操作按钮。
                    Column(modifier = Modifier.weight(36f).fillMaxHeight().background(colors.nestedSurface)) {
                        val leftScroll = rememberScrollState()
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(leftScroll)
                                .desktopTouchScroll(leftScroll)
                                .padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = room.name,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            SeatRoomDateHeader(snapshot = snapshot, capacity = room.capacity, palette = palette)
                            SeatLegendBar(palette = palette)
                            SeatRoomSlotList(
                                room = room,
                                bookingSlotKeys = bookingSlotKeys,
                                bookingRange = bookingRange,
                                dayOption = dayOption,
                                nowSchool = nowSchool,
                                palette = palette,
                                onToggleBookingSlot = onToggleBookingSlot,
                            )
                            TextButton(
                                onClick = onOpenRoomInBrowser,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("在浏览器打开此自习室")
                            }
                        }
                        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                            SeatBookButton(
                                roomName = room.name,
                                dayOption = dayOption,
                                pickedSeatNum = pickedSeatNum,
                                bookingRange = bookingRange,
                                loadingGrid = loadingGrid,
                                gridFailureMessage = gridFailureMessage,
                                hasSelectableSeat = hasSelectableSeat,
                                actionInProgress = actionInProgress,
                                onRequestBook = onRequestBook,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    // 右栏（约 64%）：顶部视图切换 + 缩放控件 + 关闭按钮，其余高度全部给平面图或空座号网格。
                    Column(modifier = Modifier.weight(64f).fillMaxHeight().padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (grid != null && grid.hasMapLayout) {
                                AppleSegmentedControl(
                                    options = listOf("座位平面图", "空座号 (${freeSeats.size})"),
                                    selectedIndex = pickerMode,
                                    onSelect = { pickerMode = it },
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            if (showMap) {
                                SeatMapZoomControls(transform = mapTransform, colors = colors)
                            }
                            SeatDetailCloseButton(onDismiss = onDismiss)
                        }
                        if (bookingRange != null) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${bookingRange.spanTitle} 选座",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (pickedSeatNum != null) {
                                        Text(
                                            text = "选中 ${pickedSeatNum}号",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.pickedSeat.text,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (pickedSeatNum != null) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (pickedSeatNum != null) palette.pickedSeat.text else colors.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Box(modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp)) {
                            when {
                                bookingRange == null -> {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "当前自习室暂无开放可预约时段",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                        )
                                    }
                                }
                                loadingGrid -> {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        SeatGridLoadingRow()
                                    }
                                }
                                gridFailureMessage != null -> {
                                    SeatGridFailureRow(message = gridFailureMessage, onRetry = onRetryGrid)
                                }
                                grid != null -> {
                                    if (showMap) {
                                        SeatMapCanvas(
                                            grid = grid,
                                            bookingRange = bookingRange,
                                            pickedSeatNum = pickedSeatNum,
                                            palette = palette,
                                            transform = mapTransform,
                                            onInspectHintChange = { inspectHint = it },
                                            onPickSeat = onPickSeat,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else if (freeSeats.isEmpty()) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Text(
                                                text = emptySeatsMessage,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.onSurfaceVariant,
                                            )
                                        }
                                    } else {
                                        val gridScroll = rememberScrollState()
                                        Column(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .verticalScroll(gridScroll)
                                                .desktopTouchScroll(gridScroll)
                                                .padding(bottom = 8.dp),
                                        ) {
                                            SeatFreeSeatGrid(
                                                freeSeats = freeSeats,
                                                pickedSeatNum = pickedSeatNum,
                                                palette = palette,
                                                showAllSeats = showAllSeats,
                                                onShowAllSeats = { showAllSeats = true },
                                                onPickSeat = onPickSeat,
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
    } else {
        AppleSheet(
            onDismissRequest = onDismiss,
            title = room.name,
            fitContentHeight = true,
            dragDismissOnlyFromHeader = true,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SeatRoomDateHeader(snapshot = snapshot, capacity = room.capacity, palette = palette)
                SeatLegendBar(palette = palette)
                SeatRoomSlotList(
                    room = room,
                    bookingSlotKeys = bookingSlotKeys,
                    bookingRange = bookingRange,
                    dayOption = dayOption,
                    nowSchool = nowSchool,
                    palette = palette,
                    onToggleBookingSlot = onToggleBookingSlot,
                )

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
                                    text = "选中 ${pickedSeatNum}号",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.pickedSeat.text,
                                )
                            }
                        }

                        when {
                            loadingGrid -> SeatGridLoadingRow()

                            gridFailureMessage != null -> SeatGridFailureRow(message = gridFailureMessage, onRetry = onRetryGrid)

                            grid != null -> {
                                if (grid.hasMapLayout) {
                                    AppleSegmentedControl(
                                        options = listOf("座位平面图", "空座号 (${freeSeats.size})"),
                                        selectedIndex = pickerMode,
                                        onSelect = { pickerMode = it },
                                    )
                                }
                                if (showMap) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        SeatMapStatusRow(
                                            statusText = statusText,
                                            highlighted = pickedSeatNum != null,
                                            highlightColor = palette.pickedSeat.text,
                                            colors = colors,
                                            transform = mapTransform,
                                        )
                                        val bounds = remember(grid) { seatMapBoundsFor(grid) }
                                        SeatMapCanvas(
                                            grid = grid,
                                            bookingRange = bookingRange,
                                            pickedSeatNum = pickedSeatNum,
                                            palette = palette,
                                            transform = mapTransform,
                                            onInspectHintChange = { inspectHint = it },
                                            onPickSeat = onPickSeat,
                                            modifier = Modifier.fillMaxWidth().aspectRatio(bounds.aspect),
                                        )
                                    }
                                } else if (freeSeats.isEmpty()) {
                                    Text(
                                        text = emptySeatsMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                } else {
                                    SeatFreeSeatGrid(
                                        freeSeats = freeSeats,
                                        pickedSeatNum = pickedSeatNum,
                                        palette = palette,
                                        showAllSeats = showAllSeats,
                                        onShowAllSeats = { showAllSeats = true },
                                        onPickSeat = onPickSeat,
                                    )
                                }
                            }
                        }
                    }

                    SeatBookButton(
                        roomName = room.name,
                        dayOption = dayOption,
                        pickedSeatNum = pickedSeatNum,
                        bookingRange = bookingRange,
                        loadingGrid = loadingGrid,
                        gridFailureMessage = gridFailureMessage,
                        hasSelectableSeat = hasSelectableSeat,
                        actionInProgress = actionInProgress,
                        onRequestBook = onRequestBook,
                        modifier = Modifier.fillMaxWidth(),
                    )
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

/** 将房间名压缩为选座按钮简称：`第四自习室（2层）` → `4`，`中厅研讨室（5层）` → `中厅`。 */
private fun seatRoomShortName(roomName: String): String {
    val clean = cleanRuleRoomName(roomName)
    val ordinal = Regex("^第([一二三四五六七八九十]+)自习室$").find(clean)
    if (ordinal != null) {
        chineseNumeralToInt(ordinal.groupValues[1])?.let { return it.toString() }
    }
    val stripped = clean
        .removeSuffix("研讨室")
        .removeSuffix("自习室")
        .removeSuffix("阅览室")
        .trim()
    return stripped.ifEmpty { clean }
}

/** 选座按钮上的紧凑座位标识：`第四自习室（2层）` + `203` → `4-203`，`中厅研讨室（5层）` + `015` → `中厅 15`。 */
internal fun formatSeatPickLabel(roomName: String, seatNum: String): String {
    val seat = seatNum.trim().trimStart('0').ifEmpty { "0" }
    val room = seatRoomShortName(roomName)
    if (room.isEmpty()) return seat
    return if (room.all(Char::isDigit)) "$room-$seat" else "$room $seat"
}

/** 确认按钮第二行：今天/明天 + 起始时段（单段）或起止时段（连选），晚间在按钮上显示为晚上。 */
internal fun formatBookingRangeSummary(dayOption: LibrarySeatDayOption, range: LibrarySeatBookingRange): String {
    val day = when (dayOption) {
        LibrarySeatDayOption.TODAY -> "今天"
        LibrarySeatDayOption.TOMORROW -> "明天"
    }
    val slots = range.slots
    if (slots.isEmpty()) return day
    val first = bookingPeriodName(slots.first())
    val last = bookingPeriodName(slots.last())
    return if (slots.size == 1 || first == last) "$day$first" else "${day}${first}到${last}"
}

private fun bookingPeriodName(slot: LibrarySeatTimeSlot): String = when (slot.shortTitle) {
    "晚间" -> "晚上"
    else -> slot.shortTitle
}

private fun chineseNumeralToInt(text: String): Int? {
    val digits = mapOf('一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
    if (text == "十") return 10
    if (text.length == 1) return digits[text[0]]
    val tenIndex = text.indexOf('十')
    if (tenIndex < 0) return null
    val tens = if (tenIndex == 0) 1 else digits[text[0]] ?: return null
    val onesPart = text.substring(tenIndex + 1)
    val ones = when {
        onesPart.isEmpty() -> 0
        onesPart.length == 1 -> digits[onesPart[0]] ?: return null
        else -> return null
    }
    return tens * 10 + ones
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
