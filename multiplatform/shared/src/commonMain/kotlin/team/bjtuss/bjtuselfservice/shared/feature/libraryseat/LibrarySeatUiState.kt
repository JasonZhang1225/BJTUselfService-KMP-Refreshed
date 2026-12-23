package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import kotlinx.datetime.LocalDate
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatConfig
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailure
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservation
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRuleOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRuleRecord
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
 * 主页面写操作结果弹窗模型（预约、签到、暂离、退座、取消共用）：
 * 居中系统警告框用 [title] 说明操作与结果，用 [message] 展示学校返回的成功提示或失败原因。
 */
data class LibrarySeatResultDialog(
    val title: String,
    val message: String,
    val success: Boolean,
    val id: Long = 0L,
)

/** 「违约与取消记录」面板中的记录筛选标签（顺序与分段控件一致）。 */
enum class LibrarySeatRuleRecordFilter(val label: String) {
    ALL("全部"),
    VIOLATION("违约"),
    CANCELLATION("取消"),
}

/**
 * 「违约与取消记录」面板状态：由 [LibrarySeatModel] 统一驱动显示、加载、刷新、失败与筛选，
 * 保证顶栏菜单入口、重试按钮与并发请求都经过同一份状态。
 */
data class LibrarySeatRulePanelState(
    val visible: Boolean = false,
    /** 首次加载（尚无 overview）时为 true。 */
    val loading: Boolean = false,
    /** 已有 overview 时后台刷新为 true。 */
    val refreshing: Boolean = false,
    val overview: LibrarySeatRuleOverview? = null,
    /** 整次加载失败（抛异常）时的错误原因；部分数据降级由 [LibrarySeatRuleOverview.hasLoadFailure] 表达。 */
    val errorMessage: String? = null,
    val filter: LibrarySeatRuleRecordFilter = LibrarySeatRuleRecordFilter.ALL,
) {
    /** 当前筛选条件下的记录；排序沿用数据层的事件时间倒序。 */
    val filteredRecords: List<LibrarySeatRuleRecord>
        get() {
            val records = overview?.records.orEmpty()
            return when (filter) {
                LibrarySeatRuleRecordFilter.ALL -> records
                LibrarySeatRuleRecordFilter.VIOLATION -> records.filter { it.isViolation }
                LibrarySeatRuleRecordFilter.CANCELLATION -> records.filter { it.isCancellation }
            }
        }

    /** 指定筛选条件下的记录条数（仅统计已加载到 overview 中的记录）。 */
    fun countFor(filter: LibrarySeatRuleRecordFilter): Int = when (filter) {
        LibrarySeatRuleRecordFilter.ALL -> overview?.records?.size ?: 0
        LibrarySeatRuleRecordFilter.VIOLATION -> overview?.violationRecords?.size ?: 0
        LibrarySeatRuleRecordFilter.CANCELLATION -> overview?.cancellationRecords?.size ?: 0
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
    /** 主页面操作结果弹窗（预约/取消/签到/暂离/退座成功与失败统一使用居中警告框；为 null 时不显示）。 */
    val resultDialog: LibrarySeatResultDialog? = null,
    /** 每次新预约成功递增，界面据此在预约卡插入后平滑回顶展示「我的预约」而不影响普通刷新位置。 */
    val bookingSuccessSeq: Long = 0L,
    /** 顶栏「…」菜单打开的「违约与取消记录」面板状态。 */
    val rulePanel: LibrarySeatRulePanelState = LibrarySeatRulePanelState(),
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
            // 已勾选的 key 非空却一个都匹配不上：说明所选时段已过期，必须 fail-closed，
            // 不能静默回退到 selectedSlot 的时段（那会被当成未选中的可提交区间）。
            if (chosen.isEmpty() && bookingSlotKeys.isNotEmpty()) return null
            val ordered = chosen.ifEmpty {
                val fallback = selectedSlot?.let { room.statsFor(it) }?.takeIf { it.isOpen }
                    ?: openStats.first()
                listOf(fallback)
            }.sortedBy { it.slot.startMinutes ?: Int.MAX_VALUE }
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
