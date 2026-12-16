package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import kotlinx.datetime.LocalDate
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatActionResult
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatConfig
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailure
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservation
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomGrid
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotSummary
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatTimeSlot

enum class LibrarySeatDayOption(val offsetDays: Int) {
    TODAY(0),
    TOMORROW(1),
}

/** 某时段相对于当前北京时间的进行状态。 */
enum class LibrarySeatSlotPhase {
    UPCOMING,
    ACTIVE,
    ENDED,
}

/** 详情弹层中用户选定的单段或连续多段预约窗口。 */
data class LibrarySeatBookingRange(
    val slots: List<LibrarySeatTimeSlot>,
    val startTime: String,
    val endTime: String,
    val occupiedSeatNums: Set<String>,
    val seatStatusByNum: Map<String, Int>,
) {
    val label: String get() = "$startTime–$endTime"
    val spanTitle: String
        get() = when {
            slots.isEmpty() -> ""
            slots.size == 1 -> "${slots.first().shortTitle} ${label}"
            else -> "${slots.first().shortTitle}至${slots.last().shortTitle} ${label}"
        }
}

/**
 * 自习室座位页面状态：不可变快照 + 明确事件入口，所有网络副作用集中在 [LibrarySeatModel]。
 */
data class LibrarySeatUiState(
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val dayOption: LibrarySeatDayOption = LibrarySeatDayOption.TODAY,
    val todayDate: LocalDate? = null,
    /** 是否已到次日放座时间（北交大为 20:00）；未到前「明天」保持可见但禁用并显示灰色「20点开放」。 */
    val tomorrowOpenNow: Boolean = false,
    val selectedSlotKey: String? = null,
    val onlyAvailableRooms: Boolean = false,
    val snapshotsByDay: Map<LibrarySeatDayOption, LibrarySeatDaySnapshot> = emptyMap(),
    /** 当前账号有效预约（来自 `data/apps/seat/index` 的 `curReserves`，今天与明天可同时存在）。 */
    val currentReservations: List<LibrarySeatReservation> = emptyList(),
    val seatConfig: LibrarySeatConfig? = null,
    val selectedRoomId: Long? = null,
    /** 详情弹层内已勾选的连续预约时段键（单段或多段连选，如 上午+下午=08:00–18:00）。 */
    val bookingSlotKeys: Set<String> = emptySet(),
    /** 详情弹层内已点选准备预约的空座号。 */
    val pickedSeatNum: String? = null,
    val roomGrids: Map<Long, LibrarySeatRoomGrid> = emptyMap(),
    val loadingGridRoomId: Long? = null,
    val gridFailureMessage: String? = null,
    val actionInProgress: Boolean = false,
    /** 主页面操作反馈（预约/取消/签到/暂离/退座结果）。 */
    val actionNotice: LibrarySeatActionResult? = null,
    /** 弹层内预约失败提示（保持弹层打开以便直接换座或换时段）。 */
    val bookingErrorMessage: String? = null,
    val failure: LibrarySeatFailure? = null,
    val lastSyncEpochSeconds: Long? = null,
) {
    val activeSnapshot: LibrarySeatDaySnapshot?
        get() = snapshotsByDay[dayOption]

    /** 仅包含当前仍开放可查的时段。 */
    val openSlots: List<LibrarySeatTimeSlot>
        get() = activeSnapshot?.openSlotSummaries?.map { it.slot }.orEmpty()

    val selectedSlot: LibrarySeatTimeSlot?
        get() = openSlots.firstOrNull { it.key == selectedSlotKey } ?: openSlots.firstOrNull()

    val selectedSlotSummary: LibrarySeatSlotSummary?
        get() {
            val slot = selectedSlot ?: return null
            return activeSnapshot?.slotSummaries?.firstOrNull { it.slot.key == slot.key }
        }

    val canSelectTomorrow: Boolean
        get() = (snapshotsByDay[LibrarySeatDayOption.TODAY]?.maxAdvanceDays ?: 1) >= 1

    /** 始终在允许提前预约时展示今/明切换；未到 20:00 时在「明天」下方附灰色「20点开放」胶囊。 */
    val showDayPicker: Boolean
        get() = canSelectTomorrow

    val visibleRooms: List<LibrarySeatRoomOverview>
        get() {
            val rooms = activeSnapshot?.rooms.orEmpty()
            if (!onlyAvailableRooms) return rooms
            val slot = selectedSlot ?: return rooms
            return rooms.filter {
                val stats = it.statsFor(slot)
                stats != null && stats.isOpen && stats.availableCount > 0
            }
        }

    val selectedRoom: LibrarySeatRoomOverview?
        get() = selectedRoomId?.let { id -> activeSnapshot?.rooms?.firstOrNull { it.id == id } }

    val selectedRoomGrid: LibrarySeatRoomGrid?
        get() = selectedRoomId?.let { roomGrids[it] }

    /** 当前打开自习室里勾选的连续预约时间窗口，以及全段合并占用集合（跨时段全空闲才可选）。 */
    val selectedBookingRange: LibrarySeatBookingRange?
        get() {
            val room = selectedRoom ?: return null
            val openStats = room.openSlotStats
            if (openStats.isEmpty()) return null
            val chosen = openStats.filter { it.slot.key in bookingSlotKeys }
                .ifEmpty {
                    val fallback = selectedSlot?.let { room.statsFor(it) }?.takeIf { it.isOpen }
                        ?: openStats.first()
                    listOf(fallback)
                }
            val ordered = chosen.sortedBy { it.slot.startMinutes ?: Int.MAX_VALUE }
            val occupied = linkedSetOf<String>()
            val statusByNum = linkedMapOf<String, Int>()
            ordered.forEach { stats ->
                occupied.addAll(stats.occupiedSeatNums)
                stats.seatStatusByNum.forEach { (seat, status) ->
                    val prev = statusByNum[seat]
                    if (prev == null || statusMergePriority(status) > statusMergePriority(prev)) {
                        statusByNum[seat] = status
                    }
                }
            }
            return LibrarySeatBookingRange(
                slots = ordered.map { it.slot },
                startTime = ordered.first().slot.startTime,
                endTime = ordered.last().slot.endTime,
                occupiedSeatNums = occupied,
                seatStatusByNum = statusByNum,
            )
        }
}

private fun statusMergePriority(status: Int): Int = when (status) {
    1 -> 5
    3 -> 4
    5 -> 3
    0 -> 1
    else -> 2
}
