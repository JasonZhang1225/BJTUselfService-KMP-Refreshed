package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import team.bjtuss.bjtuselfservice.shared.agent.AgentCalendarKind
import team.bjtuss.bjtuselfservice.shared.agent.AgentCalendarOptions
import team.bjtuss.bjtuselfservice.shared.agent.agentCalendar
import team.bjtuss.bjtuselfservice.shared.agent.loadAgentSnapshot
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatBooking
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservationStatus
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.librarySeatCheckInWindow
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.loadLibrarySeatBookings
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone

/** 临近签到窗的提前提醒时长，与 Worker V3 context.ts 保持同构。 */
internal const val FLOWER_LIBRARY_CHECKIN_NEAR_MILLIS = 30 * 60_000L

/** 本地 BYOK 个人图书馆预约语境；仅为内存提示，不上传共享词库。 */
internal data class FlowerLibraryPromptContext(
    val promptText: String,
    val activeBuckets: List<String>,
    val hints: List<String>,
) {
    val personal: Boolean get() = true
}

private val FLOWER_WEEKDAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

private fun flowerWeekdayName(date: kotlinx.datetime.LocalDate): String =
    FLOWER_WEEKDAY_NAMES[date.dayOfWeek.ordinal]

private fun flowerDateTimeText(epochMillis: Long, zone: TimeZone): String {
    val local = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone)
    val week = flowerWeekdayName(local.date)
    return "${local.date}（${week}）${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
}

private fun flowerClockText(epochMillis: Long, zone: TimeZone): String {
    val local = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone)
    return "${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
}

/**
 * 构造个人图书馆预约语境（与 Worker context.ts buildLibrarySeatContext 同构）：
 * - 临近签到窗（窗口前 30 分钟至截止）→ LIBRARY_CHECKIN，提醒具体签到截止时刻；
 * - 今晚已无课且明早（12:00 前）有预约 → LIBRARY_MORNING，提醒今晚早睡、明早去馆。
 * 仅本地 BYOK 使用，不得写入公开或共享词库。
 */
internal fun buildFlowerLibraryContext(
    bookings: List<LibrarySeatBooking>,
    nowMillis: Long,
    zone: TimeZone = SchoolTimeZone,
    tonightNoClass: Boolean = false,
): FlowerLibraryPromptContext? {
    if (bookings.isEmpty()) return null
    val nowLocal = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(zone)
    val today = nowLocal.date
    val tomorrow = today.plus(1, DateTimeUnit.DAY)
    val hints = mutableListOf<String>()
    val activeBuckets = mutableListOf<String>()
    bookings.forEach { booking ->
        if (booking.startEpochMillis <= 0L) return@forEach
        val startLocal = Instant.fromEpochMilliseconds(booking.startEpochMillis).toLocalDateTime(zone)
        val startTime = "${startLocal.hour.toString().padStart(2, '0')}:${startLocal.minute.toString().padStart(2, '0')}"
        val room = booking.roomName.trim().ifBlank { "图书馆" }
        val seat = booking.seatNum.trim()
        val label = if (seat.isNotEmpty()) "$room $seat" else room
        val waitCheckIn = booking.status == LibrarySeatReservationStatus.WAIT_CHECK_IN
        val window = librarySeatCheckInWindow(booking)
        if (waitCheckIn && window != null &&
            nowMillis >= window.startEpochMillis - FLOWER_LIBRARY_CHECKIN_NEAR_MILLIS &&
            nowMillis <= window.endEpochMillis
        ) {
            if (FLOWER_LIBRARY_BUCKET_CHECKIN !in activeBuckets) activeBuckets += FLOWER_LIBRARY_BUCKET_CHECKIN
            val deadline = flowerDateTimeText(window.endEpochMillis, zone)
            val deadlineClock = flowerClockText(window.endEpochMillis, zone)
            val hint = "临近图书馆座位签到窗口：$label，签到截止 $deadline（$deadlineClock），请及时签到。"
            if (hint !in hints) hints += hint
        }
        if (waitCheckIn && tonightNoClass && startLocal.date == tomorrow && startLocal.hour < 12) {
            if (FLOWER_LIBRARY_BUCKET_MORNING !in activeBuckets) activeBuckets += FLOWER_LIBRARY_BUCKET_MORNING
            val hint = "今晚已无课，明早 ${startLocal.date} $startTime 有图书馆预约（$label），记得早起去馆。"
            if (hint !in hints) hints += hint
        }
    }
    if (hints.isEmpty()) return null
    val promptText = buildString {
        append("图书馆座位预约语境（仅本机生成，不上传共享词库）：")
        hints.forEach { hint ->
            append("\n- ")
            append(hint)
        }
    }
    return FlowerLibraryPromptContext(promptText = promptText, activeBuckets = activeBuckets, hints = hints)
}

/**
 * 从本机缓存读取图书馆预约，并结合本地课表判断今晚是否已无课。
 * 仅在存在预约时读取课表；任何读取失败都降级为不生成个人提醒，不影响 BYOK。
 */
internal fun loadFlowerLibraryContext(
    cache: CacheStore,
    studentId: String,
    nowMillis: Long,
): FlowerLibraryPromptContext? {
    val bookings = runCatching { loadLibrarySeatBookings(cache, studentId) }.getOrDefault(emptyList())
    if (bookings.isEmpty()) return null
    val nowInstant = Instant.fromEpochMilliseconds(nowMillis)
    val nowLocal = nowInstant.toLocalDateTime(SchoolTimeZone)
    val tonightNoClass = if (nowLocal.hour < 12) {
        false
    } else {
        runCatching {
            val snapshot = loadAgentSnapshot(cache, studentId, nowLocal.date)
            agentCalendar(
                snapshot,
                nowLocal.date,
                nowLocal.date,
                nowInstant,
                AgentCalendarOptions(kinds = setOf(AgentCalendarKind.CLASS, AgentCalendarKind.LAB)),
            ).none { item -> (item.end ?: item.start) > nowInstant.epochSeconds }
        }.getOrDefault(false)
    }
    return buildFlowerLibraryContext(bookings, nowMillis, tonightNoClass = tonightNoClass)
}
