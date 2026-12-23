package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatActionResult
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatException
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailure
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailureKind
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRepository
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservation
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatTimeSlot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.saveLibrarySeatBookings
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.toLibrarySeatBooking
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.runtime.AccountMutationLock
import team.bjtuss.bjtuselfservice.shared.runtime.AccountWork
import team.bjtuss.bjtuselfservice.shared.runtime.accountState
import team.bjtuss.bjtuselfservice.shared.runtime.inAccount

/**
 * 自习室座位页面模型：仅内存保存，串行拉取全馆开放时段占座明细与个人有效预约，
 * 并集中处理用户显式确认后的预约、取消、签到、暂离与退座动作。
 */
class LibrarySeatModel(
    private val repository: LibrarySeatRepository,
    private val clock: Clock = Clock.System,
    private val timeZone: TimeZone = SchoolTimeZone,
    private val accountWork: AccountWork? = null,
    private val refreshScope: CoroutineScope? = null,
    private val cache: CacheStore? = null,
    private val studentId: String = "",
) {
    private val mutableState = accountWork.accountState(
        LibrarySeatUiState(
            todayDate = nowSchoolDateTime().date,
            tomorrowOpenNow = isTomorrowOpenAt(nowSchoolDateTime(), null),
        ),
    )
    val state: StateFlow<LibrarySeatUiState> = mutableState.asStateFlow()

    private val mutex = Mutex()
    private val refreshLock = AccountMutationLock()
    private val ruleLoadLock = AccountMutationLock()
    private var inFlightRefresh: Refresh? = null
    private var inFlightRuleLoad: RuleLoad? = null
    private var nextDialogId: Long = 0L

    private class Refresh(val day: LibrarySeatDayOption, var silent: Boolean) {
        var started = false
        lateinit var completion: Deferred<Unit>
    }

    private class RuleLoad {
        lateinit var completion: Deferred<Unit>
    }

    /** 相对日期缓存只在同一个北京时间自然日内有效。 */
    internal fun reconcileDate(): Boolean = refreshLock.withLock {
        val now = nowSchoolDateTime()
        val changed = state.value.todayDate != now.date
        if (changed) {
            // 旧请求即使晚到，也不能写回新一天。
            inFlightRefresh = null
            mutableState.update { old ->
                LibrarySeatUiState(
                    todayDate = now.date,
                    tomorrowOpenNow = isTomorrowOpenAt(now, null),
                    actionInProgress = old.actionInProgress,
                    resultDialog = old.resultDialog,
                    bookingSuccessSeq = old.bookingSuccessSeq,
                    rulePanel = old.rulePanel,
                )
            }
        } else {
            val reference = state.value.snapshotsByDay[LibrarySeatDayOption.TODAY]?.rooms
                ?.firstNotNullOfOrNull { it.beforeOpenEpochMillis }
            val open = isTomorrowOpenAt(now, reference)
            if (open != state.value.tomorrowOpenNow) mutableState.update { it.copy(tomorrowOpenNow = open) }
        }
        changed
    }

    /** 首次进入页面时拉取「今天」的全馆座位与个人预约；已有数据时不再重复联网。 */
    suspend fun initialize() {
        reconcileDate()
        val currentDay = state.value.dayOption
        requestRefresh(day = currentDay, silent = true) {
            state.value.snapshotsByDay[currentDay] == null
        }
    }

    /** 主动刷新当前选中日期（今天或明天）的全馆座位数据与个人预约。 */
    suspend fun refresh(silent: Boolean = false) {
        reconcileDate()
        requestRefresh(day = state.value.dayOption, silent = silent)
    }

    suspend fun retry() = accountWork.inAccount {
        dismissFailure()
        refresh(silent = false)
    }

    /** 切换「今天 / 明天」：未到放座时间（20:00 前）禁止切到明天；开放后首次切入自动拉取，已有则复用缓存。 */
    suspend fun selectDay(day: LibrarySeatDayOption) {
        if (reconcileDate()) return initialize()
        if (day == LibrarySeatDayOption.TOMORROW && !state.value.canSelectTomorrow) return
        val now = nowSchoolDateTime()
        val nowMillis = clock.now().toEpochMilliseconds()
        val todayOpenAt = state.value.snapshotsByDay[LibrarySeatDayOption.TODAY]?.rooms
            ?.firstNotNullOfOrNull { it.beforeOpenEpochMillis }
        val tomorrowOpen = isTomorrowOpenAt(now, todayOpenAt)
        if (day == LibrarySeatDayOption.TOMORROW && !tomorrowOpen) return
        mutableState.update { current ->
            val snapshot = current.snapshotsByDay[day]
            val nextSlotKey = snapshot?.let { chooseDefaultSlotKey(day, it, now) }
            current.copy(
                dayOption = day,
                todayDate = now.date,
                tomorrowOpenNow = tomorrowOpen,
                selectedSlotKey = nextSlotKey,
                selectedRoomId = null,
                bookingSlotKeys = emptySet(),
                pickedSeatNum = null,
                gridFailureMessage = null,
                failure = null,
            )
        }
        requestRefresh(day = day, silent = false) {
            val existing = state.value.snapshotsByDay[day]
            val targetDate = dateFor(day, now.date)
            val crossedOpenTime = existing?.openAtEpochMillis?.let { nowMillis >= it } == true
            existing == null || existing.date != targetDate || crossedOpenTime
        }
    }

    /** 仅允许切换到当前开放可查的时段；已结束/未放座时段不可选。 */
    fun selectSlot(slotKey: String) {
        mutableState.update { current ->
            val isOpenSlot = current.openSlots.any { it.key == slotKey }
            if (!isOpenSlot || current.selectedSlotKey == slotKey) current
            else current.copy(selectedSlotKey = slotKey)
        }
    }

    fun dismissFailure() {
        mutableState.update { current ->
            if (current.failure == null) current else current.copy(failure = null)
        }
    }

    fun dismissResultDialog() {
        mutableState.update { current ->
            if (current.resultDialog == null) current else current.copy(resultDialog = null)
        }
    }

    /**
     * 打开「违约与取消记录」面板并按需拉取规则总览。
     *
     * 已有 overview 时先展示缓存并在后台刷新（[LibrarySeatRulePanelState.refreshing]）；
     * 首次打开显示加载态（[LibrarySeatRulePanelState.loading]）。并发调用会合并为同一网络请求。
     */
    suspend fun openRulePanel() = accountWork.inAccount {
        mutableState.update { current ->
            val panel = current.rulePanel
            if (panel.visible) current else current.copy(rulePanel = panel.copy(visible = true))
        }
        requestRuleLoad()
    }

    /** 刷新已打开的「违约与取消记录」面板；不会关闭面板或清空已有 overview。 */
    suspend fun refreshRulePanel() = accountWork.inAccount {
        if (!state.value.rulePanel.visible) return@inAccount
        requestRuleLoad()
    }

    /** 失败后重试加载规则总览（清空错误并重新请求，保持面板打开）。 */
    suspend fun retryRulePanel() = accountWork.inAccount {
        if (!state.value.rulePanel.visible) return@inAccount
        mutableState.update { current ->
            val panel = current.rulePanel
            if (panel.errorMessage == null) current else current.copy(rulePanel = panel.copy(errorMessage = null))
        }
        requestRuleLoad()
    }

    /** 关闭规则面板；缓存的总览与当前筛选保留，下次打开可立即展示并后台刷新。 */
    fun closeRulePanel() {
        mutableState.update { current ->
            val panel = current.rulePanel
            if (!panel.visible) current else current.copy(rulePanel = panel.copy(visible = false))
        }
    }

    /** 切换记录筛选标签（全部 / 违约 / 取消）。 */
    fun selectRuleFilter(filter: LibrarySeatRuleRecordFilter) {
        mutableState.update { current ->
            val panel = current.rulePanel
            if (panel.filter == filter) current else current.copy(rulePanel = panel.copy(filter = filter))
        }
    }

    /** 点开某个自习室详情，初始化连续选座窗口并按需拉取一次该房间的座位平面图（已缓存则不重复请求）。 */
    suspend fun openRoomDetail(roomId: Long) = accountWork.inAccount {
        mutableState.update { current ->
            val room = current.activeSnapshot?.rooms?.firstOrNull { it.id == roomId }
            val initialKey = current.selectedSlot?.key?.takeIf { key ->
                room?.openSlotStats?.any { it.slot.key == key } == true
            } ?: room?.openSlotStats?.firstOrNull()?.slot?.key
            current.copy(
                selectedRoomId = roomId,
                bookingSlotKeys = initialKey?.let(::setOf) ?: emptySet(),
                pickedSeatNum = null,
                gridFailureMessage = null,
            )
        }
        if (state.value.roomGrids.containsKey(roomId)) return@inAccount
        loadRoomGrid(roomId)
    }

    suspend fun retryRoomGrid(roomId: Long) = accountWork.inAccount {
        loadRoomGrid(roomId)
    }

    fun closeRoomDetail() {
        mutableState.update { current ->
            if (current.selectedRoomId == null) current
            else current.copy(
                selectedRoomId = null,
                bookingSlotKeys = emptySet(),
                pickedSeatNum = null,
                gridFailureMessage = null,
            )
        }
    }

    /**
     * 详情弹层中勾选/连选时段（对齐学校官方 `timeType === 1` 连续跨段规则）：
     * - 点选相邻开放时段会自动扩展成连续区间（例如 上午+下午=08:00–18:00、全天=08:00–23:55）；
     * - 若已多选，再点已选中的某一段会收敛为仅选该段；
     * - 若目标段与已选段不连续，直接切换为仅选目标段。
     */
    fun toggleBookingSlot(slotKey: String) {
        mutableState.update { current ->
            val room = current.selectedRoom ?: return@update current
            val orderedSlots = room.slotStats.sortedBy { it.slot.startMinutes ?: Int.MAX_VALUE }
            val tappedIdx = orderedSlots.indexOfFirst { it.slot.key == slotKey }
            if (tappedIdx < 0 || !orderedSlots[tappedIdx].isOpen) return@update current

            val currentKeys = current.bookingSlotKeys
            val nextKeys: Set<String> = when {
                currentKeys.isEmpty() -> setOf(slotKey)
                slotKey in currentKeys -> setOf(slotKey)
                else -> {
                    val selectedIndices = orderedSlots.indices.filter { orderedSlots[it].slot.key in currentKeys }
                    if (selectedIndices.isEmpty()) {
                        setOf(slotKey)
                    } else {
                        val minIdx = minOf(selectedIndices.first(), tappedIdx)
                        val maxIdx = maxOf(selectedIndices.last(), tappedIdx)
                        val span = (minIdx..maxIdx).map { orderedSlots[it] }
                        val allOpen = span.all { it.isOpen }
                        val contiguous = span.zipWithNext().all { (a, b) -> a.slot.endTime == b.slot.startTime }
                        if (allOpen && contiguous) {
                            span.mapTo(linkedSetOf()) { it.slot.key }
                        } else {
                            setOf(slotKey)
                        }
                    }
                }
            }

            val updated = current.copy(bookingSlotKeys = nextKeys)
            val range = updated.selectedBookingRange
            val keepSeat = updated.pickedSeatNum != null &&
                range != null &&
                updated.pickedSeatNum !in range.occupiedSeatNums
            updated.copy(pickedSeatNum = if (keepSeat) updated.pickedSeatNum else null)
        }
    }

    /** 在详情弹层里点选/取消点选一个空座号。 */
    fun pickSeat(seatNum: String?) {
        mutableState.update { current ->
            val next = if (seatNum == null || current.pickedSeatNum == seatNum) null else seatNum
            current.copy(pickedSeatNum = next)
        }
    }

    /** 提交当前选定自习室 + 连续时段 + 空座号的预约（必须经界面弹窗二次确认后调用）。 */
    suspend fun bookPickedSeat() = accountWork.inAccount {
        if (reconcileDate()) {
            initialize()
            return@inAccount
        }
        val current = state.value
        val room = current.selectedRoom ?: return@inAccount
        val snapshot = current.activeSnapshot ?: return@inAccount
        val range = current.selectedBookingRange ?: return@inAccount
        val seatNum = current.pickedSeatNum?.takeIf { it.isNotBlank() } ?: return@inAccount
        if (current.actionInProgress) return@inAccount

        mutableState.update { it.copy(actionInProgress = true, resultDialog = null) }
        try {
            val result = mutex.withLock {
                repository.submitReservation(
                    roomId = room.id,
                    date = snapshot.date,
                    startTime = range.startTime,
                    endTime = range.endTime,
                    seatNum = seatNum,
                )
            }
            if (result.success) {
                mutableState.update {
                    it.copy(
                        actionInProgress = false,
                        selectedRoomId = null,
                        bookingSlotKeys = emptySet(),
                        pickedSeatNum = null,
                        bookingSuccessSeq = it.bookingSuccessSeq + 1L,
                        resultDialog = LibrarySeatResultDialog(
                            title = "预约成功",
                            message = "${room.name} ${seatNum}号（${range.label}）预约成功，请按时入馆签到。",
                            success = true,
                            id = ++nextDialogId,
                        ),
                    )
                }
                refresh(silent = false)
            } else {
                mutableState.update {
                    it.copy(
                        actionInProgress = false,
                        resultDialog = LibrarySeatResultDialog(
                            title = "预约失败",
                            message = result.message.trim().ifBlank { "预约未成功，请稍后重试。" },
                            success = false,
                            id = ++nextDialogId,
                        ),
                    )
                }
            }
        } catch (error: CancellationException) {
            mutableState.update { it.copy(actionInProgress = false) }
            throw error
        } catch (error: Exception) {
            val failure = error.asLibrarySeatFailure()
            mutableState.update {
                it.copy(
                    actionInProgress = false,
                    resultDialog = LibrarySeatResultDialog(
                        title = "预约失败",
                        message = failure.userMessage,
                        success = false,
                        id = ++nextDialogId,
                    ),
                )
            }
        }
    }

    suspend fun cancelReservation(reserveId: Long) = runReservationAction(ReservationActionKind.CANCEL) {
        repository.cancelReservation(reserveId)
    }

    suspend fun leaveReservation(reserveId: Long) = runReservationAction(ReservationActionKind.LEAVE) {
        repository.leaveReservation(reserveId)
    }

    suspend fun signBackReservation(reserveId: Long) = runReservationAction(ReservationActionKind.SIGN_BACK) {
        repository.signBackReservation(reserveId)
    }

    suspend fun signInReservation(reservation: LibrarySeatReservation) = runReservationAction(
        if (reservation.canReturnSeat) ReservationActionKind.SIGN_BACK_IN else ReservationActionKind.SIGN_IN,
    ) {
        repository.signInReservation(reservation)
    }

    private suspend fun runReservationAction(
        kind: ReservationActionKind,
        block: suspend () -> LibrarySeatActionResult,
    ) = accountWork.inAccount {
        if (state.value.actionInProgress) return@inAccount
        mutableState.update { it.copy(actionInProgress = true, resultDialog = null) }
        try {
            val result = mutex.withLock { block() }
            mutableState.update {
                it.copy(
                    actionInProgress = false,
                    resultDialog = LibrarySeatResultDialog(
                        title = if (result.success) kind.successTitle else kind.failureTitle,
                        message = result.message.trim().ifEmpty {
                            if (result.success) kind.successTitle else "${kind.failureTitle}，请稍后重试。"
                        },
                        success = result.success,
                        id = ++nextDialogId,
                    ),
                )
            }
            if (result.success) {
                refresh(silent = false)
            }
        } catch (error: CancellationException) {
            mutableState.update { it.copy(actionInProgress = false) }
            throw error
        } catch (error: Exception) {
            val failure = error.asLibrarySeatFailure()
            mutableState.update {
                it.copy(
                    actionInProgress = false,
                    resultDialog = LibrarySeatResultDialog(
                        title = kind.failureTitle,
                        message = failure.userMessage,
                        success = false,
                        id = ++nextDialogId,
                    ),
                )
            }
        }
    }

    private suspend fun loadRoomGrid(roomId: Long) {
        mutableState.update { it.copy(loadingGridRoomId = roomId, gridFailureMessage = null) }
        try {
            val grid = mutex.withLock { repository.loadRoomGrid(roomId) }
            mutableState.update { current ->
                current.copy(
                    roomGrids = current.roomGrids + (roomId to grid),
                    loadingGridRoomId = if (current.loadingGridRoomId == roomId) null else current.loadingGridRoomId,
                    gridFailureMessage = null,
                )
            }
        } catch (error: CancellationException) {
            mutableState.update { current ->
                if (current.loadingGridRoomId == roomId) current.copy(loadingGridRoomId = null) else current
            }
            throw error
        } catch (error: Exception) {
            val failure = error.asLibrarySeatFailure()
            mutableState.update { current ->
                current.copy(
                    loadingGridRoomId = if (current.loadingGridRoomId == roomId) null else current.loadingGridRoomId,
                    gridFailureMessage = failure.userMessage,
                )
            }
        }
    }

    private suspend fun requestRefresh(
        day: LibrarySeatDayOption,
        silent: Boolean,
        shouldRefresh: () -> Boolean = { true },
    ) = accountWork.inAccount {
        var checked = false
        while (true) {
            val restarted = coroutineScope {
                val completion = refreshLock.withLock {
                    if (!checked) {
                        checked = true
                        if (!shouldRefresh()) return@withLock null
                    }
                    val active = inFlightRefresh
                    if (active != null && active.day == day && !active.completion.isCompleted) {
                        if (!silent && active.silent) {
                            active.silent = false
                            if (active.started) {
                                mutableState.update { current ->
                                    current.copy(refreshing = !current.loading)
                                }
                            }
                        }
                        return@withLock active.completion
                    }
                    val next = Refresh(day, silent)
                    next.completion = (refreshScope ?: this).async(start = CoroutineStart.LAZY) {
                        mutex.withLock { loadDay(next) }
                    }
                    inFlightRefresh = next
                    next.completion
                } ?: return@coroutineScope false
                try {
                    completion.await()
                    false
                } catch (error: CancellationException) {
                    if (refreshScope != null || !currentCoroutineContext().isActive) throw error
                    refreshLock.withLock {
                        if (inFlightRefresh?.completion === completion) inFlightRefresh = null
                    }
                    true
                }
            }
            if (!restarted) return@inAccount
        }
    }

    private suspend fun loadDay(refresh: Refresh) {
        val now = nowSchoolDateTime()
        val targetDate = dateFor(refresh.day, now.date)
        refreshLock.withLock {
            if (inFlightRefresh !== refresh || state.value.todayDate != now.date) return@withLock
            refresh.started = true
            mutableState.update { before ->
                val firstLoad = before.snapshotsByDay[refresh.day] == null
                before.copy(
                    todayDate = now.date,
                    loading = firstLoad,
                    refreshing = !firstLoad && !refresh.silent,
                    failure = null,
                )
            }
        }
        if (!refresh.started) {
            finishRefresh(refresh) { this }
            return
        }
        try {
            val snapshot = repository.loadDaySnapshot(targetDate)
            var indexSummaryFailure: LibrarySeatFailure? = null
            val indexSummary = try {
                repository.loadIndexSummary()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val failure = error.asLibrarySeatFailure()
                if (failure.kind == LibrarySeatFailureKind.SESSION_EXPIRED) throw error
                indexSummaryFailure = failure
                null
            }
            val syncAt = clock.now().epochSeconds
            val applied = finishRefresh(refresh) {
                val openSlotKeys = snapshot.openSlotSummaries.mapTo(mutableSetOf()) { it.slot.key }
                val keepManualSlot = dayOption == refresh.day &&
                    selectedSlotKey != null &&
                    selectedSlotKey in openSlotKeys
                val nextSlotKey = when {
                    dayOption != refresh.day -> selectedSlotKey
                    keepManualSlot -> selectedSlotKey
                    else -> chooseDefaultSlotKey(refresh.day, snapshot, now)
                }
                val nextSnapshots = snapshotsByDay + (refresh.day to snapshot)
                val todayOpenAt = nextSnapshots[LibrarySeatDayOption.TODAY]?.rooms?.firstNotNullOfOrNull { it.beforeOpenEpochMillis }
                // 与新的开放时段求交集：原勾选时段过期后不能静默留下指向旧 key 的选中区间。
                val nextBookingSlotKeys = if (dayOption != refresh.day || selectedRoomId == null) {
                    bookingSlotKeys
                } else {
                    val remaining = bookingSlotKeys.filterTo(linkedSetOf()) { it in openSlotKeys }
                    when {
                        remaining.isNotEmpty() -> remaining
                        bookingSlotKeys.isNotEmpty() -> setOfNotNull(nextSlotKey)
                        else -> emptySet()
                    }
                }
                val nextState = copy(
                    loading = false,
                    refreshing = false,
                    todayDate = now.date,
                    tomorrowOpenNow = isTomorrowOpenAt(now, todayOpenAt),
                    snapshotsByDay = nextSnapshots,
                    currentReservations = indexSummary?.currentReservations ?: currentReservations,
                    seatConfig = indexSummary?.seatConfig ?: seatConfig,
                    selectedSlotKey = nextSlotKey,
                    bookingSlotKeys = nextBookingSlotKeys,
                    failure = indexSummaryFailure,
                    lastSyncEpochSeconds = syncAt,
                )
                // 新快照里已占用的座位不能再作为 pickedSeatNum 留在按钮上（避免提交已占座）。
                val nextRange = nextState.selectedBookingRange
                nextState.copy(
                    pickedSeatNum = nextState.pickedSeatNum?.takeIf { seatNum ->
                        nextRange != null && seatNum !in nextRange.occupiedSeatNums
                    },
                )
            }
            if (applied && indexSummary != null) {
                storeLibrarySeatBookings(indexSummary.currentReservations)
            }
        } catch (error: CancellationException) {
            finishRefresh(refresh) { copy(loading = false, refreshing = false) }
            throw error
        } catch (error: Exception) {
            val failure = error.asLibrarySeatFailure()
            finishRefresh(refresh) { copy(loading = false, refreshing = false, failure = failure) }
        }
    }

    private fun finishRefresh(refresh: Refresh, update: LibrarySeatUiState.() -> LibrarySeatUiState): Boolean =
        refreshLock.withLock {
            if (inFlightRefresh === refresh) {
                inFlightRefresh = null
                mutableState.update(update)
                true
            } else {
                false
            }
        }

    /**
     * 规则总览的单飞加载：并发 open/refresh/retry 共用同一 in-flight Deferred；
     * 取消行为与 [requestRefresh] 一致（账户停止时由 [accountWork] 取消，调用方取消不会让状态卡在加载中）。
     */
    private suspend fun requestRuleLoad() {
        while (true) {
            val restarted = coroutineScope {
                val completion = ruleLoadLock.withLock {
                    val active = inFlightRuleLoad
                    if (active != null && !active.completion.isCompleted) {
                        return@withLock active.completion
                    }
                    val next = RuleLoad()
                    next.completion = (refreshScope ?: this).async(start = CoroutineStart.LAZY) {
                        mutex.withLock { loadRuleOverview(next) }
                    }
                    inFlightRuleLoad = next
                    next.completion
                }
                try {
                    completion.await()
                    false
                } catch (error: CancellationException) {
                    if (refreshScope != null || !currentCoroutineContext().isActive) throw error
                    ruleLoadLock.withLock {
                        if (inFlightRuleLoad?.completion === completion) inFlightRuleLoad = null
                    }
                    true
                }
            }
            if (!restarted) return
        }
    }

    private suspend fun loadRuleOverview(load: RuleLoad) {
        val now = clock.now()
        mutableState.update { current ->
            val panel = current.rulePanel
            current.copy(
                rulePanel = panel.copy(
                    loading = panel.overview == null,
                    refreshing = panel.overview != null,
                    errorMessage = null,
                ),
            )
        }
        try {
            val overview = repository.loadRuleOverview(now)
            finishRuleLoad(load) { panel ->
                panel.copy(
                    overview = overview,
                    loading = false,
                    refreshing = false,
                    errorMessage = null,
                )
            }
        } catch (error: CancellationException) {
            finishRuleLoad(load) { panel -> panel.copy(loading = false, refreshing = false) }
            throw error
        } catch (error: Exception) {
            val failure = error.asLibrarySeatFailure()
            finishRuleLoad(load) { panel ->
                panel.copy(
                    loading = false,
                    refreshing = false,
                    errorMessage = failure.userMessage,
                )
            }
        }
    }

    private fun finishRuleLoad(
        load: RuleLoad,
        update: (LibrarySeatRulePanelState) -> LibrarySeatRulePanelState,
    ) {
        ruleLoadLock.withLock {
            if (inFlightRuleLoad === load) {
                inFlightRuleLoad = null
                mutableState.update { current ->
                    current.copy(rulePanel = update(current.rulePanel))
                }
            }
        }
    }

    fun currentSchoolDateTime(): LocalDateTime = nowSchoolDateTime()

    private fun nowSchoolDateTime(): LocalDateTime =
        clock.now().toLocalDateTime(timeZone)

    /**
     * 把成功取得的当前有效预约写进本机预约语境缓存（agent.library.reservations），
     * 供 CLI、私人 Site 快照和首页小花提醒读取；写缓存失败不影响页面状态。
     */
    private fun storeLibrarySeatBookings(reservations: List<LibrarySeatReservation>) {
        val store = cache ?: return
        if (studentId.isBlank()) return
        runCatching { saveLibrarySeatBookings(store, studentId, reservations.map { it.toLibrarySeatBooking() }) }
    }

    private fun Throwable.asLibrarySeatFailure(): LibrarySeatFailure = when (this) {
        is LibrarySeatException -> failure
        else -> LibrarySeatFailure(LibrarySeatFailureKind.SERVER)
    }
}

internal fun dateFor(option: LibrarySeatDayOption, today: LocalDate): LocalDate =
    if (option.offsetDays == 0) today else today.plus(DatePeriod(days = option.offsetDays))

private enum class ReservationActionKind(
    val successTitle: String,
    val failureTitle: String,
) {
    CANCEL("预约已取消", "取消预约失败"),
    LEAVE("已暂离", "暂离失败"),
    SIGN_BACK("已退座", "退座失败"),
    SIGN_IN("签到成功", "签到失败"),
    SIGN_BACK_IN("落座成功", "落座失败"),
}

internal fun slotPhaseFor(
    dayOption: LibrarySeatDayOption,
    slot: LibrarySeatTimeSlot,
    now: LocalDateTime,
): LibrarySeatSlotPhase {
    if (dayOption != LibrarySeatDayOption.TODAY) return LibrarySeatSlotPhase.UPCOMING
    val nowMinutes = now.hour * 60 + now.minute
    val start = slot.startMinutes ?: return LibrarySeatSlotPhase.ACTIVE
    val end = slot.endMinutes ?: return LibrarySeatSlotPhase.ACTIVE
    return when {
        nowMinutes < start -> LibrarySeatSlotPhase.UPCOMING
        nowMinutes < end -> LibrarySeatSlotPhase.ACTIVE
        else -> LibrarySeatSlotPhase.ENDED
    }
}

/**
 * 仅从当前「开放可查」的时段中挑选默认聚焦时段：
 * - 「明天」默认选第一个开放时段（上午 08:00–14:00）；
 * - 「今天」优先选正在进行的时段，其次选最近即将开始的时段；若全天均已结束或未放座则返回 null。
 */
internal fun chooseDefaultSlotKey(
    dayOption: LibrarySeatDayOption,
    snapshot: LibrarySeatDaySnapshot,
    now: LocalDateTime,
): String? {
    val openSlots = snapshot.openSlotSummaries.map { it.slot }
    if (openSlots.isEmpty()) return null
    if (dayOption != LibrarySeatDayOption.TODAY) return openSlots.first().key
    val active = openSlots.firstOrNull { slotPhaseFor(dayOption, it, now) == LibrarySeatSlotPhase.ACTIVE }
    if (active != null) return active.key
    val upcoming = openSlots.firstOrNull { slotPhaseFor(dayOption, it, now) == LibrarySeatSlotPhase.UPCOMING }
    if (upcoming != null) return upcoming.key
    return openSlots.first().key
}

/**
 * 判断当前北京时间是否已到次日放座时间（官方配置为 20:00，优先从当日 `beforeOpenTimeStamp` 推导时分）。
 */
internal fun isTomorrowOpenAt(now: LocalDateTime, referenceOpenEpochMillis: Long?): Boolean {
    val openMinutes = if (referenceOpenEpochMillis != null && referenceOpenEpochMillis > 0L) {
        val openClock = Instant.fromEpochMilliseconds(referenceOpenEpochMillis).toLocalDateTime(SchoolTimeZone)
        openClock.hour * 60 + openClock.minute
    } else {
        20 * 60
    }
    return now.hour * 60 + now.minute >= openMinutes
}
