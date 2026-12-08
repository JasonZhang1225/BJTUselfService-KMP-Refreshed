package team.bjtuss.bjtuselfservice.shared.domain.home

import kotlinx.datetime.LocalDateTime
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.course.classTimeRange

/** 首页卡片提前多久把「即将开始」也排进来（分钟），与花瓣课前消耗环窗口同一数值。 */
const val HOME_NOW_UPCOMING_LEAD_MINUTES: Int = 20

/**
 * 首页顶部「现在该去哪」：正在上的课、进行中的实验，或今天还没开始的下一场。
 * 今天已经上完则不占位置。
 */
data class HomeNowSession(
    val course: Course,
    val timeRange: String,
    val startMinutes: Int,
    val endMinutes: Int,
    val ongoing: Boolean,
    val isLab: Boolean,
)

internal fun HomeNowSession.countdownLabel(nowMinute: Int): String =
    if (ongoing) "还剩 ${countdownDuration(nowMinute)}" else "距开始 ${countdownDuration(nowMinute)}"

/** 距离下课/上课还剩多少分钟，不带的“还剩/距开始”前缀——首页新卡片把它放进键值列单独排版。 */
internal fun HomeNowSession.countdownMinutes(nowMinute: Int): Int =
    (if (ongoing) endMinutes - nowMinute else startMinutes - nowMinute).coerceAtLeast(0)

/** 裸时长文案：“15 分钟”“1 小时 19 分”“2 小时”，与 [countdownLabel] 同一份规则。 */
internal fun formatCountdownDuration(minutes: Int): String = when {
    minutes < 60 -> "$minutes 分钟"
    minutes % 60 == 0 -> "${minutes / 60} 小时"
    else -> "${minutes / 60} 小时 ${minutes % 60} 分"
}

private fun HomeNowSession.countdownDuration(nowMinute: Int): String =
    formatCountdownDuration(countdownMinutes(nowMinute))

/**
 * 首页顶部状态卡的展示列表。
 *
 * 规则（2026-12-08 用户要求，打破「进行中 / 即将开始」硬互斥）：
 * 1. 有进行中的事件时，先列**全部**进行中（按开始时间），再追加**距开始 ≤ [upcomingLeadMinutes]**
 *    的下一批待开始事件（同样按开始时间）。无缝连堂（上一节下课即下一节上课）因此能同屏两张卡。
 *    20 分钟窗口与花瓣课前消耗环 `DECORATIVE_PRE_CLASS_WINDOW_MINUTES` 严格一致，卡片一出现就自带
 *    消耗环，不依赖是否开启实时活动。
 * 2. 没有进行中事件时保持原行为：只给最近的一场（可能是几小时后），> 20 分钟显示静态时钟。
 * 3. 同一事件不会重复：进行中用 `start <= now < end`，待开始用 `0 < start - now <= lead`，
 *    边界 `now == start` 只落在进行中一侧。
 */
fun pickHomeNowSessions(
    todayCourses: List<Course>,
    todayLabs: List<Course>,
    now: LocalDateTime,
    staggeredClassTimes: Boolean = false,
    upcomingLeadMinutes: Int = HOME_NOW_UPCOMING_LEAD_MINUTES,
): List<HomeNowSession> {
    val minute = now.hour * 60 + now.minute
    val sessions = todayCourses.mapNotNull { it.toNowSession(isLab = false, minute, staggeredClassTimes) } +
        todayLabs.mapNotNull { it.toNowSession(isLab = true, minute, staggeredClassTimes) }
    val ongoing = sessions.filter { it.ongoing }.sortedBy { it.startMinutes }
    if (ongoing.isNotEmpty()) {
        val lead = upcomingLeadMinutes.coerceAtLeast(0)
        val imminent = sessions
            .filter { !it.ongoing }
            .filter { it.startMinutes - minute in 1..lead }
            .sortedBy { it.startMinutes }
        return ongoing + imminent
    }
    return listOfNotNull(
        sessions.filter { it.startMinutes > minute }.minByOrNull { it.startMinutes },
    )
}

private fun Course.toNowSession(isLab: Boolean, minuteOfDay: Int, staggeredClassTimes: Boolean): HomeNowSession? {
    val range = if (isLab) {
        scheduleEventTime?.trim().orEmpty()
    } else {
        classTimeRange(staggeredClassTimes).orEmpty()
    }
    val (start, end) = parseHmRange(range) ?: return null
    return HomeNowSession(
        course = this,
        timeRange = range.replace('~', '–').replace('-', '–'),
        startMinutes = start,
        endMinutes = end,
        ongoing = minuteOfDay in start until end,
        isLab = isLab,
    )
}

internal fun parseHmRange(range: String): Pair<Int, Int>? {
    val parts = range.split('-', '–', '~').map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.size < 2) return null
    val start = parseHm(parts[0]) ?: return null
    val end = parseHm(parts[1]) ?: return null
    if (end <= start) return null
    return start to end
}

private fun parseHm(value: String): Int? {
    val pieces = value.split(':')
    if (pieces.size < 2) return null
    val hour = pieces[0].toIntOrNull() ?: return null
    val minute = pieces[1].take(2).toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}
