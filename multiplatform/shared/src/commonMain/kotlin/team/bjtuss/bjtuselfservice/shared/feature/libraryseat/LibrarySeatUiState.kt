package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import kotlinx.datetime.LocalDate
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailure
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

/**
 * 图书馆座位查询页面状态：不可变快照 + 明确事件入口，所有网络副作用集中在 [LibrarySeatModel]。
 */
data class LibrarySeatUiState(
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val dayOption: LibrarySeatDayOption = LibrarySeatDayOption.TODAY,
    val todayDate: LocalDate? = null,
    /** 仅在已到次日放座时间（北交大为 20:00）后才展示「明天」切换，白天不占顶部一行。 */
    val tomorrowOpenNow: Boolean = false,
    val selectedSlotKey: String? = null,
    val onlyAvailableRooms: Boolean = false,
    val snapshotsByDay: Map<LibrarySeatDayOption, LibrarySeatDaySnapshot> = emptyMap(),
    val selectedRoomId: Long? = null,
    val roomGrids: Map<Long, LibrarySeatRoomGrid> = emptyMap(),
    val loadingGridRoomId: Long? = null,
    val gridFailureMessage: String? = null,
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
}
