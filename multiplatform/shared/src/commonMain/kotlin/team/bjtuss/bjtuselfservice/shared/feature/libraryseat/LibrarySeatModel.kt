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
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatActionResult
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatException
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailure
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailureKind
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRepository
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservation
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatTimeSlot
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
    private var inFlightRefresh: Refresh? = null

    private class Refresh(val day: LibrarySeatDayOption, var silent: Boolean) {
        var started = false
        lateinit var completion: Deferred<Unit>
    }

    /** 首次进入页面时拉取「今天」的全馆座位与个人预约；已有数据时不再重复联网。 */
    suspend fun initialize() {
        val currentDay = state.value.dayOption
        requestRefresh(day = currentDay, silent = true) {
            state.value.snapshotsByDay[currentDay] == null
        }
    }

    /** 主动刷新当前选中日期（今天或明天）的全馆座位数据与个人预约。 */
    suspend fun refresh(silent: Boolean = false) {
        requestRefresh(day = state.value.dayOption, silent = silent)
    }

    suspend fun retry() = accountWork.inAccount {
        dismissFailure()
        refresh(silent = false)
    }

    /** 切换「今天 / 明天」：未到放座时间（20:00 前）禁止切到明天；开放后首次切入自动拉取，已有则复用缓存。 */
    suspend fun selectDay(day: LibrarySeatDayOption) {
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
                bookingErrorMessage = null,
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

    fun toggleOnlyAvailableRooms() {
        mutableState.update { current ->
            current.copy(onlyAvailableRooms = !current.onlyAvailableRooms)
        }
    }

    fun dismissFailure() {
        mutableState.update { current ->
            if (current.failure == null) current else current.copy(failure = null)
        }
    }

    fun dismissActionNotice() {
        mutableState.update { current ->
            if (current.actionNotice == null) current else current.copy(actionNotice = null)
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
                bookingErrorMessage = null,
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
                bookingErrorMessage = null,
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

            val updated = current.copy(bookingSlotKeys = nextKeys, bookingErrorMessage = null)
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
            current.copy(pickedSeatNum = next, bookingErrorMessage = null)
        }
    }

    /** 提交当前选定自习室 + 连续时段 + 空座号的预约（必须经界面弹窗二次确认后调用）。 */
    suspend fun bookPickedSeat() = accountWork.inAccount {
        val current = state.value
        val room = current.selectedRoom ?: return@inAccount
        val snapshot = current.activeSnapshot ?: return@inAccount
        val range = current.selectedBookingRange ?: return@inAccount
        val seatNum = current.pickedSeatNum?.takeIf { it.isNotBlank() } ?: return@inAccount
        if (current.actionInProgress) return@inAccount

        mutableState.update { it.copy(actionInProgress = true, bookingErrorMessage = null, actionNotice = null) }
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
                        bookingErrorMessage = null,
                        actionNotice = LibrarySeatActionResult(
                            success = true,
                            message = "${room.name} ${seatNum}号（${range.label}）预约成功，请按时入馆签到。",
                        ),
                    )
                }
                refresh(silent = false)
            } else {
                mutableState.update {
                    it.copy(
                        actionInProgress = false,
                        bookingErrorMessage = result.message,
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
                    bookingErrorMessage = failure.userMessage,
                )
            }
        }
    }

    suspend fun cancelReservation(reserveId: Long) = runReservationAction {
        repository.cancelReservation(reserveId)
    }

    suspend fun leaveReservation(reserveId: Long) = runReservationAction {
        repository.leaveReservation(reserveId)
    }

    suspend fun signBackReservation(reserveId: Long) = runReservationAction {
        repository.signBackReservation(reserveId)
    }

    suspend fun signInReservation(reservation: LibrarySeatReservation) = runReservationAction {
        repository.signInReservation(reservation)
    }

    private suspend fun runReservationAction(
        block: suspend () -> LibrarySeatActionResult,
    ) = accountWork.inAccount {
        if (state.value.actionInProgress) return@inAccount
        mutableState.update { it.copy(actionInProgress = true, actionNotice = null) }
        try {
            val result = mutex.withLock { block() }
            mutableState.update { it.copy(actionInProgress = false, actionNotice = result) }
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
                    actionNotice = LibrarySeatActionResult(false, failure.userMessage),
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
        try {
            val snapshot = repository.loadDaySnapshot(targetDate)
            val indexSummary = runCatching { repository.loadIndexSummary() }
                .getOrElse { error ->
                    if (error is CancellationException) throw error
                    null
                }
            val syncAt = clock.now().epochSeconds
            finishRefresh(refresh) {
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
                copy(
                    loading = false,
                    refreshing = false,
                    todayDate = now.date,
                    tomorrowOpenNow = isTomorrowOpenAt(now, todayOpenAt),
                    snapshotsByDay = nextSnapshots,
                    currentReservations = indexSummary?.currentReservations ?: currentReservations,
                    seatConfig = indexSummary?.seatConfig ?: seatConfig,
                    selectedSlotKey = nextSlotKey,
                    failure = null,
                    lastSyncEpochSeconds = syncAt,
                )
            }
        } catch (error: CancellationException) {
            finishRefresh(refresh) { copy(loading = false, refreshing = false) }
            throw error
        } catch (error: Exception) {
            val failure = error.asLibrarySeatFailure()
            finishRefresh(refresh) { copy(loading = false, refreshing = false, failure = failure) }
        }
    }

    private fun finishRefresh(refresh: Refresh, update: LibrarySeatUiState.() -> LibrarySeatUiState) {
        refreshLock.withLock {
            if (inFlightRefresh === refresh) {
                inFlightRefresh = null
                mutableState.update(update)
            }
        }
    }

    fun currentSchoolDateTime(): LocalDateTime = nowSchoolDateTime()

    private fun nowSchoolDateTime(): LocalDateTime =
        clock.now().toLocalDateTime(timeZone)

    private fun Throwable.asLibrarySeatFailure(): LibrarySeatFailure = when (this) {
        is LibrarySeatException -> failure
        else -> LibrarySeatFailure(LibrarySeatFailureKind.SERVER)
    }
}

internal fun dateFor(option: LibrarySeatDayOption, today: LocalDate): LocalDate =
    if (option.offsetDays == 0) today else today.plus(DatePeriod(days = option.offsetDays))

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
