package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Instant

/** 自习室座位查询失败分类；界面按分类展示中文提示，不透传原始异常。 */
enum class LibrarySeatFailureKind {
    NETWORK,
    SESSION_EXPIRED,
    MALFORMED_RESPONSE,
    LOGIN_REQUIRED,
    LOGIN_REJECTED,
    SERVICE_UNAUTHORIZED,
    CAPTCHA_REQUIRED,
    SERVER,
}

data class LibrarySeatFailure(
    val kind: LibrarySeatFailureKind,
    val detail: String? = null,
) {
    val userMessage: String
        get() = when (kind) {
            LibrarySeatFailureKind.NETWORK -> "自习室座位系统暂时无法连接，请检查网络后重试。"
            LibrarySeatFailureKind.SESSION_EXPIRED -> "自习室座位登录状态已过期，请点击刷新重新登录。"
            LibrarySeatFailureKind.MALFORMED_RESPONSE -> "自习室座位系统返回格式有变化，暂时无法解析。"
            LibrarySeatFailureKind.LOGIN_REQUIRED -> "需要登录统一身份认证后才能使用自习室座位。"
            LibrarySeatFailureKind.LOGIN_REJECTED -> "统一身份认证拒绝了登录，请先在应用内重新登录。"
            LibrarySeatFailureKind.SERVICE_UNAUTHORIZED -> "自习室座位认证入口已调整，请更新应用后再试。"
            LibrarySeatFailureKind.CAPTCHA_REQUIRED -> "学校要求验证码，请在应用内重新登录后再试。"
            LibrarySeatFailureKind.SERVER -> detail?.takeIf { it.isNotBlank() } ?: "自习室座位服务暂时不可用，请稍后重试。"
        }

    override fun toString(): String = "LibrarySeatFailure(kind=$kind, detail=<redacted>)"
}

class LibrarySeatException(val failure: LibrarySeatFailure, cause: Throwable? = null) :
    Exception(failure.userMessage, cause)

/** 单个可预约时间段（北京时间 `HH:mm`）。 */
data class LibrarySeatTimeSlot(
    val startTime: String,
    val endTime: String,
) {
    val key: String get() = "$startTime-$endTime"
    val label: String get() = "$startTime–$endTime"

    /** 紧凑时段名：上午/下午/晚间。 */
    val shortTitle: String
        get() = when {
            startTime < "12:00" -> "上午"
            startTime < "17:00" -> "下午"
            else -> "晚间"
        }

    val startMinutes: Int? get() = parseClockMinutes(startTime)
    val endMinutes: Int? get() = parseClockMinutes(endTime)
}

/**
 * 某个时段/空间的开放与可查状态（与学校官方前端规则一致）：
 * - [OPEN]：已放座且尚未结束（包含正在进行中的时段，北交大允许预约已开始的当前时段），有真实实时统计。
 * - [ENDED]：当前北京时间已过该时段 `endTime`，服务端已结算离座记录，不再请求也不展示失真数字。
 * - [NOT_OPEN_YET]：尚未到该日期的放座时刻（`beforeOpenTimeStamp`，北交大为前一日 20:00）。
 * - [CLOSED]：该空间当日未开放或命中暂停预约区间（`isOpen == 1` / `seatPauseDate` / 无开放时段）。
 */
enum class LibrarySeatSlotAvailability {
    OPEN,
    ENDED,
    NOT_OPEN_YET,
    CLOSED,
}

/**
 * 某个自习室在某一个时间段内的座位状态统计。
 *
 * 北交大座位系统（deptId=24676）的 6 种真实座位状态：
 * 1. 未预约（空闲可约）：不在 `seatReserves` 中，且 `isReserve != 0`
 * 2. 待签到（`status = 0`）：已预约但尚未签到（超时未签到会释放）
 * 3. 使用中（`status = 1`）：已签到在座
 * 4. 暂离中（`status = 3`）：已签到后暂离
 * 5. 监督中（`status = 5`）：已签到被监督
 * 6. 不可选（`isReserve = 0`）：故障/停用座位（仅在座位网格中排除）
 */
data class LibrarySeatSlotStats(
    val slot: LibrarySeatTimeSlot,
    val capacity: Int,
    val availability: LibrarySeatSlotAvailability = LibrarySeatSlotAvailability.OPEN,
    /** 未被预约、当前可直接预约的空座数（仅 [availability] == OPEN 时有效）。 */
    val availableCount: Int = 0,
    /** 已预约但尚未签到（status = 0）的座位数。 */
    val waitCheckInCount: Int = 0,
    /** 已签到且正在使用中（status = 1）的座位数。 */
    val checkedInCount: Int = 0,
    /** 暂离中（status = 3）的座位数。 */
    val awayCount: Int = 0,
    /** 监督中（status = 5）的座位数。 */
    val supervisedCount: Int = 0,
    /** 其他未知占用状态座位数。 */
    val otherOccupiedCount: Int = 0,
    /** 该时段所有已被预约/占用的座位号（去重，纯编号不含任何个人信息）。 */
    val occupiedSeatNums: Set<String> = emptySet(),
    /** 该时段「已预约未签到」的座位号。 */
    val waitCheckInSeatNums: Set<String> = emptySet(),
    /** 按座位号记录的占用状态码（0 待签到 / 1 使用中 / 3 暂离 / 5 监督中），用于平面图上色。 */
    val seatStatusByNum: Map<String, Int> = emptyMap(),
) {
    val isOpen: Boolean get() = availability == LibrarySeatSlotAvailability.OPEN

    /** 已被预约的座位总数（含待签到与已签到）。 */
    val reservedCount: Int get() = if (isOpen) (capacity - availableCount).coerceAtLeast(0) else 0

    /** 已签到总计（使用中 + 暂离 + 其他占用，不含被监督，与「被监督」分开展示时四项严格相加等于总座位数）。 */
    val checkedInAndAwayCount: Int get() = checkedInCount + awayCount + otherOccupiedCount

    /** 已签到总计（使用中 + 暂离 + 监督 + 其他占用）。 */
    val signedInTotal: Int get() = checkedInCount + awayCount + supervisedCount + otherOccupiedCount

    /** 尚未签到的座位总数（未预约 + 已预约未签到）。 */
    val notCheckedInTotal: Int get() = availableCount + waitCheckInCount
}

/** 单个自习室/研讨室在一整天的座位概览。 */
data class LibrarySeatRoomOverview(
    val id: Long,
    val name: String,
    val capacity: Int,
    val curUsedCount: Int,
    val startSeatNum: Int = 1,
    val reserveBeforeDay: Int = 1,
    /** 当日预约放座时间戳（Epoch 毫秒，如前一日 20:00）；0 或 null 表示未提供。 */
    val beforeOpenEpochMillis: Long? = null,
    /** 该房间当日是否整天关闭/暂停。 */
    val isClosedToday: Boolean = false,
    val slotStats: List<LibrarySeatSlotStats>,
) {
    fun statsFor(slot: LibrarySeatTimeSlot): LibrarySeatSlotStats? =
        slotStats.firstOrNull { it.slot.key == slot.key }

    val openSlotStats: List<LibrarySeatSlotStats>
        get() = slotStats.filter { it.isOpen }
}

/** 全馆在某一个时间段内的汇总统计。 */
data class LibrarySeatSlotSummary(
    val slot: LibrarySeatTimeSlot,
    val availability: LibrarySeatSlotAvailability,
    val totalCapacity: Int,
    val availableCount: Int,
    val waitCheckInCount: Int,
    /** 已签到（含暂离与其他占用），对应红色胶囊。 */
    val checkedInAndAwayCount: Int,
    /** 被监督中，对应灰色胶囊。 */
    val supervisedCount: Int,
    val signedInTotal: Int,
    val roomsWithAvailableSeats: Int,
    val openRoomsCount: Int,
    val totalRooms: Int,
) {
    val isOpen: Boolean get() = availability == LibrarySeatSlotAvailability.OPEN
    val notCheckedInTotal: Int get() = availableCount + waitCheckInCount
}

/** 全馆在查询日期的整体状态。 */
enum class LibrarySeatDayStatus {
    /** 至少有一个时段开放且未结束，有实时余座数据。 */
    OPEN,
    /** 全馆尚未到该日期的放座时间（例如 20:00 前查看明天）。 */
    NOT_OPEN_YET,
    /** 当日所有时段均已结束（闭馆）。 */
    ALL_ENDED,
    /** 当日全馆暂停或未开放。 */
    CLOSED,
}

/** 某一天的全馆座位快照。 */
data class LibrarySeatDaySnapshot(
    val date: LocalDate,
    val slots: List<LibrarySeatTimeSlot>,
    val rooms: List<LibrarySeatRoomOverview>,
    /** 系统允许提前查看/预约的天数（北交大当前为 1，即支持今/明两天）。 */
    val maxAdvanceDays: Int,
    val fetchedAtEpochSeconds: Long,
    /** 若当日尚未放座，记录最早的放座时间戳（Epoch 毫秒）。 */
    val openAtEpochMillis: Long? = null,
) {
    val totalCapacity: Int get() = rooms.sumOf { it.capacity }

    /** 按全馆汇总每个时间段的余座、待签到与开放状态。 */
    val slotSummaries: List<LibrarySeatSlotSummary> by lazy {
        slots.map { slot ->
            var cap = 0
            var avail = 0
            var waitCheck = 0
            var checkedInAndAway = 0
            var supervised = 0
            var signedIn = 0
            var freeRooms = 0
            var openRooms = 0
            var notOpenYetRooms = 0
            var endedRooms = 0
            rooms.forEach { room ->
                val stats = room.statsFor(slot) ?: return@forEach
                when (stats.availability) {
                    LibrarySeatSlotAvailability.OPEN -> {
                        openRooms += 1
                        cap += stats.capacity
                        avail += stats.availableCount
                        waitCheck += stats.waitCheckInCount
                        checkedInAndAway += stats.checkedInAndAwayCount
                        supervised += stats.supervisedCount
                        signedIn += stats.signedInTotal
                        if (stats.availableCount > 0) freeRooms += 1
                    }
                    LibrarySeatSlotAvailability.NOT_OPEN_YET -> notOpenYetRooms += 1
                    LibrarySeatSlotAvailability.ENDED -> endedRooms += 1
                    LibrarySeatSlotAvailability.CLOSED -> Unit
                }
            }
            val availability = when {
                openRooms > 0 -> LibrarySeatSlotAvailability.OPEN
                notOpenYetRooms > 0 -> LibrarySeatSlotAvailability.NOT_OPEN_YET
                endedRooms > 0 -> LibrarySeatSlotAvailability.ENDED
                else -> LibrarySeatSlotAvailability.CLOSED
            }
            LibrarySeatSlotSummary(
                slot = slot,
                availability = availability,
                totalCapacity = cap,
                availableCount = avail,
                waitCheckInCount = waitCheck,
                checkedInAndAwayCount = checkedInAndAway,
                supervisedCount = supervised,
                signedInTotal = signedIn,
                roomsWithAvailableSeats = freeRooms,
                openRoomsCount = openRooms,
                totalRooms = rooms.size,
            )
        }
    }

    val openSlotSummaries: List<LibrarySeatSlotSummary>
        get() = slotSummaries.filter { it.isOpen }

    val dayStatus: LibrarySeatDayStatus
        get() = when {
            rooms.isEmpty() -> LibrarySeatDayStatus.CLOSED
            slotSummaries.any { it.availability == LibrarySeatSlotAvailability.OPEN } -> LibrarySeatDayStatus.OPEN
            slotSummaries.any { it.availability == LibrarySeatSlotAvailability.NOT_OPEN_YET } -> LibrarySeatDayStatus.NOT_OPEN_YET
            slotSummaries.any { it.availability == LibrarySeatSlotAvailability.ENDED } -> LibrarySeatDayStatus.ALL_ENDED
            else -> LibrarySeatDayStatus.CLOSED
        }
}

/** 个人有效预约状态（对应 `data/apps/seat/index` 中 `curReserves[].status`）。 */
@Serializable
enum class LibrarySeatReservationStatus(val label: String) {
    WAIT_CHECK_IN("待签到"),
    IN_USE("使用中"),
    AWAY("暂离中"),
    SUPERVISED("被监督"),
    OTHER("已预约"),
}

/** 用户的单条当前有效预约（来自 `data/apps/seat/index` 的 `curReserves`）。 */
data class LibrarySeatReservation(
    val id: Long,
    val roomId: Long,
    val roomName: String,
    val seatNum: String,
    val today: String,
    val startTimeEpochMillis: Long,
    val endTimeEpochMillis: Long,
    val expireTimeEpochMillis: Long,
    val durationHours: String = "",
    val status: LibrarySeatReservationStatus,
    val isPosition: Int = 8,
    val uid: Long = 0L,
    val deptId: Long = LibrarySeatEndpoints.BJTU_DEPT_ID,
    val signDurationMinutes: Int = 20,
    val reserveMode: Int = 0,
) {
    val canCancel: Boolean get() = status == LibrarySeatReservationStatus.WAIT_CHECK_IN
    val canSignIn: Boolean get() = status == LibrarySeatReservationStatus.WAIT_CHECK_IN
    val canReturnSeat: Boolean get() =
        status == LibrarySeatReservationStatus.AWAY || status == LibrarySeatReservationStatus.SUPERVISED
    val canLeave: Boolean get() = status == LibrarySeatReservationStatus.IN_USE
    val canSignBack: Boolean get() =
        status == LibrarySeatReservationStatus.IN_USE ||
            status == LibrarySeatReservationStatus.AWAY ||
            status == LibrarySeatReservationStatus.SUPERVISED
}

/**
 * 图书馆座位全局规则配置（来自 `data/apps/seat/index` 的 `seatConfig`）。
 *
 * 取消与违约相关字段为 2026-12-17 实测的北京交通大学图书馆配置：
 * `maxCancelPerDay=3`、`maxCancelPerWeek=10`、`violationType=1`、`violateTimes=3`、
 * `violationLimitDay=14`、`violationLimitDuration=7`、`openAutoRemoveBlackList=0`。
 * 字段缺失时沿用这些官方默认值。
 */
data class LibrarySeatConfig(
    val deptId: Long = LibrarySeatEndpoints.BJTU_DEPT_ID,
    val isPosition: Int = 8,
    val signDurationMinutes: Int = 20,
    val leaveDurationMinutes: Int = 30,
    val mealLeaveDurationMinutes: Int = 120,
    val maxCancelPerDay: Int = 3,
    val maxCancelPerWeek: Int = 10,
    val securityVerifyEnabled: Boolean = false,
    val renewalEnabled: Boolean = true,
    val reserveBeforeDay: Int = 1,
    val reserveBeforeTime: String = "20:00",
    /** 违约处罚口径：0 = 每周达到上限后暂停本周，1 = 每 N 天达到上限后暂停 M 天。 */
    val violationType: Int = 1,
    /** 处罚阈值；0 表示不限制违约次数。 */
    val violateTimes: Int = 3,
    /** `violationType == 1` 时回看的自然日天数。 */
    val violationLimitDay: Int = 14,
    /** `violationType == 1` 时暂停预约的天数。 */
    val violationLimitDuration: Int = 7,
    /** 是否自动移除违约黑名单（均在 `data/apps/seat/index` 返回，供展示/诊断）。 */
    val openAutoRemoveBlackList: Boolean = false,
)

/** 个人预约页摘要：当前有效预约 + 馆方规则配置。 */
data class LibrarySeatIndexSummary(
    val currentReservations: List<LibrarySeatReservation> = emptyList(),
    val seatConfig: LibrarySeatConfig? = null,
)

/** 预约/取消/签到/暂离/退座等写操作结果。 */
data class LibrarySeatActionResult(
    val success: Boolean,
    val message: String,
)

/** 房间平面图中的单个座位坐标点。 */
data class LibrarySeatGridPoint(
    val seatNum: String,
    val x: Int,
    val y: Int,
    val reservable: Boolean = true,
    /** 属性标签：1=有电源，2=电脑，3=无电源。 */
    val labelIds: List<Int> = emptyList(),
) {
    val hasPower: Boolean get() = 1 in labelIds
}

/** 房间平面图中的非座位建筑/设施元素（门、柱、窗、桌等）。 */
enum class LibrarySeatMapElementType {
    DESK,
    DOOR,
    COLUMN,
    WINDOW,
    SHELF,
    ELEVATOR,
    TOILET,
    OTHER,
}

data class LibrarySeatMapElement(
    val x: Int,
    val y: Int,
    val type: LibrarySeatMapElementType,
    val label: String = "",
)

/** 房间所有有效座位号与二维平面坐标（按需加载，支持空座编号与平面图选座）。 */
data class LibrarySeatRoomGrid(
    val roomId: Long,
    val seatNums: List<String>,
    val gridWidth: Int = 0,
    val gridHeight: Int = 0,
    val seats: List<LibrarySeatGridPoint> = emptyList(),
    val elements: List<LibrarySeatMapElement> = emptyList(),
) {
    val hasMapLayout: Boolean get() = seats.isNotEmpty() && gridWidth > 0 && gridHeight > 0

    fun freeSeatNums(occupied: Set<String>): List<String> =
        seatNums.filterNot { it in occupied }
}

interface LibrarySeatRepository {
    suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot

    suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid

    suspend fun loadIndexSummary(): LibrarySeatIndexSummary = LibrarySeatIndexSummary()

    /**
     * 拉取违约/取消规则总览：规则配置、当前周期统计与按时间倒序的记录列表。
     *
     * 默认实现返回空基线，保证既有 fake 仓库无需修改即可编译；真实仓库在会话过期时
     * 由 [DefaultLibrarySeatRepository] 统一重登一次，其余加载失败会降级为带标记的部分结果。
     */
    suspend fun loadRuleOverview(now: Instant = Clock.System.now()): LibrarySeatRuleOverview =
        LibrarySeatRuleOverview.empty(now)

    suspend fun submitReservation(
        roomId: Long,
        date: LocalDate,
        startTime: String,
        endTime: String,
        seatNum: String,
    ): LibrarySeatActionResult = LibrarySeatActionResult(false, "当前环境暂不支持预约操作。")

    suspend fun cancelReservation(reserveId: Long): LibrarySeatActionResult =
        LibrarySeatActionResult(false, "当前环境暂不支持取消预约。")

    suspend fun leaveReservation(reserveId: Long): LibrarySeatActionResult =
        LibrarySeatActionResult(false, "当前环境暂不支持暂离操作。")

    suspend fun signBackReservation(reserveId: Long): LibrarySeatActionResult =
        LibrarySeatActionResult(false, "当前环境暂不支持退座操作。")

    suspend fun signInReservation(reservation: LibrarySeatReservation): LibrarySeatActionResult =
        LibrarySeatActionResult(false, "当前环境暂不支持签到操作。")
}

fun interface LibrarySeatAuthenticator {
    suspend fun ensureSession(): LibrarySeatFailure?
}

internal fun parseClockMinutes(clock: String): Int? {
    val parts = clock.trim().split(':')
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..24 || minute !in 0..59) return null
    return hour * 60 + minute
}
