package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.domain.time.displayTimeZone
import kotlin.time.Instant

private val DATE_ONLY_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")
private val OFFSET_DATE_TIME_REGEX = Regex(
    """^(\d{4}-\d{2}-\d{2})[ T](\d{2}:\d{2})(?::(\d{2})(?:\.(\d{1,9}))?)?(Z|[+-]\d{2}:?\d{2})$""",
)
private val LOCAL_DATE_TIME_REGEX = Regex(
    """^(\d{4}-\d{2}-\d{2})[ T](\d{2}:\d{2})(?::(\d{2})(?:\.(\d{1,9}))?)?$""",
)

internal sealed interface ParsedAnnouncementTime {
    data class DateTime(val instant: Instant) : ParsedAnnouncementTime
    data class DateOnly(val date: LocalDate) : ParsedAnnouncementTime
}

/**
 * 公告已读集合的稳定唯一键：
 * 优先使用公告 `id`；若构造对象缺少 `id`，回退为「标题 + 发布时间」的 64 位 FNV-1a 稳定哈希。
 */
internal fun PublicDataAnnouncement.stableReadKey(): String {
    val explicit = id.trim()
    if (explicit.isNotBlank()) return explicit
    val seed = "${title.trim()}\u0000${publishedAt.trim()}"
    return "hash:${fnv1a64Hex(seed)}"
}

/** 公告级别排序权重：越重要越大，未知/缺省为 0。 */
internal fun announcementLevelRank(level: String): Int = when (level.trim().lowercase()) {
    "urgent", "critical", "emergency" -> 3
    "important", "high", "warning", "warn" -> 2
    "notice", "normal", "info" -> 1
    else -> 0
}

internal fun announcementLevelLabel(level: String): String? = when (level.trim().lowercase()) {
    "urgent", "critical", "emergency" -> "紧急"
    "important", "high", "warning", "warn" -> "重要"
    else -> null
}

/**
 * 解析公告发布/过期时间：
 * - 带 `Z`、`±HH:MM` 或 `±HHMM` 偏移的 ISO 时间直接转 [Instant]；
 * - 无时区偏移的日期时间按 [fallbackTimeZone]（默认北京时间）解释；
 * - 纯日期 `YYYY-MM-DD` 保留为 [ParsedAnnouncementTime.DateOnly]；
 * - 非法格式返回 `null`，调用方做安全兜底。
 */
internal fun parseAnnouncementTimestamp(
    raw: String,
    fallbackTimeZone: TimeZone = SchoolTimeZone,
): ParsedAnnouncementTime? {
    val value = raw.trim()
    if (value.isEmpty()) return null
    if (DATE_ONLY_REGEX.matches(value)) {
        return runCatching { LocalDate.parse(value) }.getOrNull()?.let(ParsedAnnouncementTime::DateOnly)
    }
    OFFSET_DATE_TIME_REGEX.matchEntire(value)?.let { match ->
        val date = match.groupValues[1]
        val hourMinute = match.groupValues[2]
        val seconds = match.groupValues[3].ifEmpty { "00" }
        val fraction = match.groupValues[4].takeIf(String::isNotEmpty)?.let { ".$it" }.orEmpty()
        val rawOffset = match.groupValues[5]
        val offset = if (rawOffset != "Z" && ':' !in rawOffset) {
            "${rawOffset.substring(0, 3)}:${rawOffset.substring(3, 5)}"
        } else {
            rawOffset
        }
        val normalized = "${date}T$hourMinute:$seconds$fraction$offset"
        return runCatching { Instant.parse(normalized) }.getOrNull()?.let(ParsedAnnouncementTime::DateTime)
    }
    LOCAL_DATE_TIME_REGEX.matchEntire(value)?.let { match ->
        val date = match.groupValues[1]
        val hourMinute = match.groupValues[2]
        val seconds = match.groupValues[3].ifEmpty { "00" }
        val fraction = match.groupValues[4].takeIf(String::isNotEmpty)?.let { ".$it" }.orEmpty()
        val normalized = "${date}T$hourMinute:$seconds$fraction"
        return runCatching {
            LocalDateTime.parse(normalized).toInstant(fallbackTimeZone)
        }.getOrNull()?.let(ParsedAnnouncementTime::DateTime)
    }
    return null
}

/**
 * 将公告发布/截止时间格式化为人类可读的本地时间：
 * - 同年：`12月23日 10:32`（纯日期为 `12月23日`）；
 * - 跨年：`2025年12月23日 10:32`（纯日期为 `2027年1月10日`）；
 * - 空字符串返回 `null`；无法解析的非空文本原样返回作为兜底。
 */
internal fun formatAnnouncementTime(
    raw: String?,
    currentYear: Int,
    timeZone: TimeZone = displayTimeZone(),
): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    return when (val parsed = parseAnnouncementTimestamp(trimmed)) {
        is ParsedAnnouncementTime.DateTime -> {
            val local = parsed.instant.toLocalDateTime(timeZone)
            val month = local.month.ordinal + 1
            val dateText = if (local.year != currentYear) {
                "${local.year}年${month}月${local.day}日"
            } else {
                "${month}月${local.day}日"
            }
            "$dateText ${local.hour.twoDigits()}:${local.minute.twoDigits()}"
        }
        is ParsedAnnouncementTime.DateOnly -> {
            val date = parsed.date
            val month = date.month.ordinal + 1
            if (date.year != currentYear) {
                "${date.year}年${month}月${date.day}日"
            } else {
                "${month}月${date.day}日"
            }
        }
        null -> trimmed
    }
}

/**
 * 判断公告在 [now] 时刻是否仍处于有效期内：
 * - 无 `expiresAt` 视为长期有效；
 * - 完整时间戳按 `now < expiresAt` 判断；
 * - 纯日期 `YYYY-MM-DD` 视为北京时间当日全天有效（次日 00:00 过期）；
 * - 无法解析的过期时间 fail-open 保持有效，避免格式异常导致误隐藏。
 */
internal fun isAnnouncementActiveAt(
    announcement: PublicDataAnnouncement,
    now: Instant,
    schoolTimeZone: TimeZone = SchoolTimeZone,
): Boolean {
    val expires = announcement.expiresAt?.trim().orEmpty()
    if (expires.isEmpty()) return true
    return when (val parsed = parseAnnouncementTimestamp(expires, schoolTimeZone)) {
        is ParsedAnnouncementTime.DateTime -> now < parsed.instant
        is ParsedAnnouncementTime.DateOnly -> {
            val endExclusive = parsed.date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(schoolTimeZone)
            now < endExclusive
        }
        null -> true
    }
}

/** 按置顶 > 级别 > 优先级数值 > 发布时间倒序排列（同等条件保持原顺序）。 */
internal fun sortPublicDataAnnouncements(
    announcements: List<PublicDataAnnouncement>,
): List<PublicDataAnnouncement> = announcements.sortedWith(
    compareByDescending<PublicDataAnnouncement> { it.pinned }
        .thenByDescending { announcementLevelRank(it.level) }
        .thenByDescending { it.priority }
        .thenByDescending { announcementPublishedSortMillis(it) },
)

/** 返回当前有效且按优先级排好序的全部公告。 */
internal fun activePublicDataAnnouncements(
    announcements: List<PublicDataAnnouncement>,
    now: Instant,
    schoolTimeZone: TimeZone = SchoolTimeZone,
): List<PublicDataAnnouncement> = sortPublicDataAnnouncements(
    announcements.filter { isAnnouncementActiveAt(it, now, schoolTimeZone) },
)

/** 返回当前有效且尚未被用户标记已读的公告（已按优先级排序）。 */
internal fun unreadActivePublicDataAnnouncements(
    announcements: List<PublicDataAnnouncement>,
    readIds: Set<String>,
    now: Instant,
    schoolTimeZone: TimeZone = SchoolTimeZone,
): List<PublicDataAnnouncement> = activePublicDataAnnouncements(announcements, now, schoolTimeZone)
    .filter { it.stableReadKey() !in readIds }

private fun announcementPublishedSortMillis(announcement: PublicDataAnnouncement): Long =
    when (val parsed = parseAnnouncementTimestamp(announcement.publishedAt)) {
        is ParsedAnnouncementTime.DateTime -> parsed.instant.toEpochMilliseconds()
        is ParsedAnnouncementTime.DateOnly -> parsed.date.atStartOfDayIn(SchoolTimeZone).toEpochMilliseconds()
        null -> Long.MIN_VALUE
    }

private fun Int.twoDigits(): String = toString().padStart(2, '0')

private fun fnv1a64Hex(input: String): String {
    var hash = -3750763034362895579L // 0xcbf29ce484222325
    val prime = 1099511628211L       // 0x100000001b3
    for (byte in input.encodeToByteArray()) {
        hash = (hash xor (byte.toLong() and 0xffL)) * prime
    }
    val hexChars = "0123456789abcdef"
    return buildString(16) {
        for (shift in 60 downTo 0 step 4) {
            append(hexChars[((hash ushr shift) and 0xfL).toInt()])
        }
    }
}
