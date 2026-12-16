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
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatException
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailure
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailureKind
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRepository
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatTimeSlot
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.runtime.AccountMutationLock
import team.bjtuss.bjtuselfservice.shared.runtime.AccountWork
import team.bjtuss.bjtuselfservice.shared.runtime.accountState
import team.bjtuss.bjtuselfservice.shared.runtime.inAccount

/**
 * 图书馆座位查询模型：仅内存保存，串行拉取全馆开放时段的占座明细。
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

    /** 首次进入页面时拉取「今天」的全馆座位；已有数据时不再重复联网。 */
    suspend fun initialize() {
        val currentDay = state.value.dayOption
        requestRefresh(day = currentDay, silent = true) {
            state.value.snapshotsByDay[currentDay] == null
        }
    }

    /** 主动刷新当前选中日期（今天或明天）的全馆座位数据。 */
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

    /** 点开某个自习室详情，并按需拉取一次该房间的座位号网格（已缓存则不重复请求）。 */
    suspend fun openRoomDetail(roomId: Long) = accountWork.inAccount {
        mutableState.update { it.copy(selectedRoomId = roomId, gridFailureMessage = null) }
        if (state.value.roomGrids.containsKey(roomId)) return@inAccount
        loadRoomGrid(roomId)
    }

    suspend fun retryRoomGrid(roomId: Long) = accountWork.inAccount {
        loadRoomGrid(roomId)
    }

    fun closeRoomDetail() {
        mutableState.update { current ->
            if (current.selectedRoomId == null) current
            else current.copy(selectedRoomId = null, gridFailureMessage = null)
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
 * - 「明天」默认选第一个开放时段（早场 08:00–14:00）；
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
