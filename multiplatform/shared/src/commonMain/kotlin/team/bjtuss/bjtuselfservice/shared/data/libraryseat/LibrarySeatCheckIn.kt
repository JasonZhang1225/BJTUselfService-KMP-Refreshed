package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import kotlinx.serialization.Serializable

/** 默认签到窗口半径（分钟），与服务端 seatConfig.signDuration 默认值 20 一致。 */
const val LIBRARY_SEAT_DEFAULT_SIGN_MINUTES = 20

/** 预约时序：提前预约 / 现约（开始时间不晚于预约创建时刻，或即时入座）。 */
@Serializable
enum class LibrarySeatBookingTiming(val wire: String, val label: String) {
    ADVANCE("advance", "提前预约"),
    IMMEDIATE("immediate", "现约"),
}

/** 签到窗口来源；优先采用系统返回字段，缺失时才按规则兜底。 */
@Serializable
enum class LibrarySeatCheckInSource(val wire: String) {
    /** 系统直接给出起止时间。 */
    SYSTEM_WINDOW("system_window"),
    /** 系统给出 expireTime（签到截止）作为窗口终点。 */
    SYSTEM_EXPIRE("system_expire"),
    /** 提前预约兜底：开始时间 ± signDuration（默认 20 分钟）。 */
    ADVANCE_RULE("advance_rule"),
    /** 现约兜底：预约创建时刻起 signDuration（默认 20 分钟）截止。 */
    IMMEDIATE_RULE("immediate_rule"),
}

/**
 * 图书馆座位单条预约语境（纯数据，不含账号凭据）。
 *
 * 线上返回的 curReserves 可在不绑定未知字段的前提下映射进来：
 * startTime/endTime/expireTime/signDuration/status 对应已有字段；
 * 若系统明确返回签到窗口起止，填 [checkInStartEpochMillis]/[checkInEndEpochMillis]。
 */
@Serializable
data class LibrarySeatBooking(
    val id: Long,
    val roomName: String,
    val seatNum: String,
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    /** 预约创建时刻；用于区分提前预约/现约与现约兜底截止。 */
    val createdAtEpochMillis: Long? = null,
    /** 系统返回的签到截止（expireTime，Epoch 毫秒）。 */
    val expireTimeEpochMillis: Long? = null,
    /** 系统返回的签到窗口分钟数（signDuration），缺省 20。 */
    val signDurationMinutes: Int? = null,
    /** 系统显式返回的签到窗口起点/终点（Epoch 毫秒）；两者齐全时最优先。 */
    val checkInStartEpochMillis: Long? = null,
    val checkInEndEpochMillis: Long? = null,
    val status: LibrarySeatReservationStatus = LibrarySeatReservationStatus.WAIT_CHECK_IN,
    /** 即时入座/现场选座：即使开始时间晚于创建时刻也按现约处理。 */
    val immediateSeating: Boolean = false,
) {
    val signMinutes: Int get() = signDurationMinutes?.takeIf { it > 0 } ?: LIBRARY_SEAT_DEFAULT_SIGN_MINUTES

    override fun toString(): String =
        "LibrarySeatBooking(id=$id, room=<$roomName>, seat=<$seatNum>, status=$status)"
}

/** 计算出的签到窗口（Epoch 毫秒，闭区间）。 */
@Serializable
data class LibrarySeatCheckInWindow(
    val timing: LibrarySeatBookingTiming,
    val source: LibrarySeatCheckInSource,
    val startEpochMillis: Long,
    val endEpochMillis: Long,
) {
    /** 最晚签到时刻（即窗口终点）。 */
    val deadlineEpochMillis: Long get() = endEpochMillis

    fun isOpenAt(epochMillis: Long): Boolean = epochMillis in startEpochMillis..endEpochMillis

    fun isBefore(epochMillis: Long): Boolean = epochMillis < startEpochMillis

    fun isPast(epochMillis: Long): Boolean = epochMillis > endEpochMillis
}

/** 开始时间等于/早于预约创建时刻，或即时入座 → 现约；否则提前预约。 */
fun librarySeatBookingTiming(booking: LibrarySeatBooking): LibrarySeatBookingTiming {
    val created = booking.createdAtEpochMillis?.takeIf { it > 0L }
    return if (booking.immediateSeating || (created != null && booking.startEpochMillis <= created)) {
        LibrarySeatBookingTiming.IMMEDIATE
    } else {
        LibrarySeatBookingTiming.ADVANCE
    }
}

/**
 * 计算单条预约的签到窗口；数据无法构成有效窗口时返回 null。
 *
 * 优先级：
 * 1. 系统显式签到窗口（checkInStart/checkInEnd）→ [LibrarySeatCheckInSource.SYSTEM_WINDOW]
 * 2. 系统签到截止（expireTime 或单侧终点）→ [LibrarySeatCheckInSource.SYSTEM_EXPIRE]
 *    - 提前预约：窗口起点 = 开始时间 − signDuration（默认 20 分钟）
 *    - 现约：窗口起点 = 预约创建时刻（缺失时用开始时间/截止时刻兜底）
 * 3. 系统字段缺失时按规则兜底：
 *    - 提前预约：开始时间 ± signDuration（如 08:05 约 14:00 → 13:40–14:20）
 *    - 现约：创建时刻起 signDuration 截止（如 08:05 约 → 08:25 前签到）
 */
fun librarySeatCheckInWindow(booking: LibrarySeatBooking): LibrarySeatCheckInWindow? {
    if (booking.startEpochMillis <= 0L) return null
    val timing = librarySeatBookingTiming(booking)
    val signMillis = booking.signMinutes * 60_000L
    val created = booking.createdAtEpochMillis?.takeIf { it > 0L }
    val systemStart = booking.checkInStartEpochMillis?.takeIf { it > 0L }
    val systemEnd = booking.checkInEndEpochMillis?.takeIf { it > 0L }

    if (systemStart != null && systemEnd != null && systemEnd >= systemStart) {
        return LibrarySeatCheckInWindow(
            timing = timing,
            source = LibrarySeatCheckInSource.SYSTEM_WINDOW,
            startEpochMillis = systemStart,
            endEpochMillis = systemEnd,
        )
    }

    val systemDeadline = booking.expireTimeEpochMillis?.takeIf { it > 0L } ?: systemEnd
    if (systemDeadline != null) {
        val start = when {
            systemStart != null -> systemStart
            timing == LibrarySeatBookingTiming.ADVANCE -> booking.startEpochMillis - signMillis
            else -> created ?: minOf(booking.startEpochMillis, systemDeadline)
        }
        if (systemDeadline >= start) {
            return LibrarySeatCheckInWindow(
                timing = timing,
                source = LibrarySeatCheckInSource.SYSTEM_EXPIRE,
                startEpochMillis = start,
                endEpochMillis = systemDeadline,
            )
        }
    }

    return when (timing) {
        LibrarySeatBookingTiming.ADVANCE -> LibrarySeatCheckInWindow(
            timing = timing,
            source = LibrarySeatCheckInSource.ADVANCE_RULE,
            startEpochMillis = booking.startEpochMillis - signMillis,
            endEpochMillis = booking.startEpochMillis + signMillis,
        )
        LibrarySeatBookingTiming.IMMEDIATE -> {
            val base = created ?: booking.startEpochMillis
            LibrarySeatCheckInWindow(
                timing = timing,
                source = LibrarySeatCheckInSource.IMMEDIATE_RULE,
                startEpochMillis = base,
                endEpochMillis = base + signMillis,
            )
        }
    }
}

/** 把线上已解析的预约记录映射为语境模型；签到窗口可用显式字段覆盖。 */
fun LibrarySeatReservation.toLibrarySeatBooking(
    createdAtEpochMillis: Long? = null,
    checkInStartEpochMillis: Long? = null,
    checkInEndEpochMillis: Long? = null,
    immediateSeating: Boolean = false,
): LibrarySeatBooking = LibrarySeatBooking(
    id = id,
    roomName = roomName,
    seatNum = seatNum,
    startEpochMillis = startTimeEpochMillis,
    endEpochMillis = endTimeEpochMillis,
    createdAtEpochMillis = createdAtEpochMillis,
    expireTimeEpochMillis = expireTimeEpochMillis.takeIf { it > 0L },
    signDurationMinutes = signDurationMinutes,
    checkInStartEpochMillis = checkInStartEpochMillis,
    checkInEndEpochMillis = checkInEndEpochMillis,
    status = status,
    immediateSeating = immediateSeating,
)
