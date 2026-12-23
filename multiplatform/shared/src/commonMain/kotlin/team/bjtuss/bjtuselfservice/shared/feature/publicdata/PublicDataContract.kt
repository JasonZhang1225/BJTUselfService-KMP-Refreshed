package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * 公开数据源（公告 + 节假日）版本化 JSON 契约。
 *
 * 同一份 JSON 既可由 Git 静态托管，也可由只读 Worker 返回；客户端只解析/校验数据，
 * 不加载或执行任何远程代码。完整说明见 `docs/public-data/data-contract-v1.md`。
 */
internal const val PUBLIC_DATA_SCHEMA_VERSION = 1
internal const val PUBLIC_DATA_MIN_SUPPORTED_VERSION = 1
internal const val PUBLIC_DATA_MAX_SUPPORTED_VERSION = 1

/** 单份响应/缓存文本上限，避免异常大的载荷占用解析内存。 */
internal const val PUBLIC_DATA_MAX_RAW_CHARS = 256 * 1024
internal const val PUBLIC_DATA_MAX_ANNOUNCEMENTS = 30
internal const val PUBLIC_DATA_MAX_HOLIDAYS = 120

private const val MAX_ID_CHARS = 64
private const val MAX_TITLE_CHARS = 80
private const val MAX_BODY_CHARS = 600
private const val MAX_PUBLISHED_AT_CHARS = 40
private const val MAX_ANNOUNCEMENT_LEVEL_CHARS = 24
private const val MAX_URL_CHARS = 300
private const val MAX_HOLIDAY_DATE_CHARS = 10
private const val MAX_HOLIDAY_NAME_CHARS = 60
private const val MAX_HOLIDAY_KIND_CHARS = 20
private const val MAX_NOTE_CHARS = 160
private const val MAX_REVISION_CHARS = 80

private val ISO_DATE_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")
private val WHITESPACE_RUN = Regex("""[ \t\n\r]+""")
private const val INVALID_PAYLOAD_MESSAGE = "返回内容不符合公开数据源格式"

@Serializable
data class PublicDataAnnouncement(
    val id: String = "",
    val title: String = "",
    val body: String = "",
    val publishedAt: String = "",
    val expiresAt: String? = null,
    val url: String? = null,
    val pinned: Boolean = false,
    val level: String = "",
    val priority: Int = 0,
)

@Serializable
internal data class PublicDataHoliday(
    val date: String = "",
    val name: String = "",
    val kind: String = "holiday",
    val note: String = "",
)

@Serializable
internal data class PublicDataPayload(
    val version: Int = PUBLIC_DATA_SCHEMA_VERSION,
    val updatedAt: Long = 0L,
    val revision: String = "",
    val origin: String = PublicDataOrigin.COMMUNITY.wire,
    val announcements: List<PublicDataAnnouncement> = emptyList(),
    val holidays: List<PublicDataHoliday> = emptyList(),
    /** v1 可选活动主题；旧 JSON 不带此字段时为空列表，不影响公告与节假日。 */
    val activities: List<PublicDataActivity> = emptyList(),
) {
    /** 内容修订标识；v1 起允许省略 `revision`，由版本与更新时间派生。 */
    fun effectiveRevision(): String = revision.ifBlank { "v$version-$updatedAt" }

    /** 来源未知或缺失时按非官方（community）处理，绝不默认标成官方。 */
    val originType: PublicDataOrigin get() = resolvePublicDataOrigin(origin)
}

internal enum class PublicDataOrigin(
    val wire: String,
    val label: String,
    val notice: String,
) {
    OFFICIAL(
        wire = "official",
        label = "官方发布",
        notice = "由官方渠道发布，安排仍请以学校最新通知为准。",
    ),
    COMMUNITY(
        wire = "community",
        label = "非官方 · 社区整理",
        notice = "非学校官方发布，内容来自社区维护的公开数据源，请以学校官网与通知为准。",
    ),
    ;

    companion object {
        fun fromWire(raw: String): PublicDataOrigin = entries.firstOrNull {
            it.wire.equals(raw.trim(), ignoreCase = true)
        } ?: COMMUNITY
    }
}

internal fun resolvePublicDataOrigin(raw: String?): PublicDataOrigin =
    PublicDataOrigin.fromWire(raw.orEmpty())

internal sealed interface PublicDataParseResult {
    data class Valid(val payload: PublicDataPayload) : PublicDataParseResult

    /** 只携带面向用户的失败原因，不包含响应正文或其它敏感数据。 */
    data class Invalid(val reason: String) : PublicDataParseResult
}

private val publicDataJson = Json {
    ignoreUnknownKeys = true
    isLenient = false
    coerceInputValues = true
    encodeDefaults = true
}

/**
 * 严格解析远端/源 JSON：
 * - 顶层必须是 JSON 对象，带合法版本号与正数 `updatedAt`；
 * - 版本必须在支持范围内，否则整体拒绝（旧客户端不会误解新格式）；
 * - 单条缺字段/非法条目会被丢弃，但公告与节假日都为空时整份无效；
 * - 未知字段忽略，便于后续版本向前兼容新增字段。
 */
internal fun parsePublicDataSourceJson(text: String): PublicDataParseResult {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return PublicDataParseResult.Invalid("返回内容为空")
    if (trimmed.length > PUBLIC_DATA_MAX_RAW_CHARS) return PublicDataParseResult.Invalid("返回内容过大")
    if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
        return PublicDataParseResult.Invalid("返回内容不是 JSON 对象")
    }
    val element = runCatching { publicDataJson.parseToJsonElement(trimmed) }.getOrNull()
        ?: return PublicDataParseResult.Invalid("返回内容不是合法 JSON")
    val root = element as? JsonObject
        ?: return PublicDataParseResult.Invalid("返回内容不是 JSON 对象")

    val version = (root["version"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
        ?: return PublicDataParseResult.Invalid("缺少有效的版本号 version")
    if (version !in PUBLIC_DATA_MIN_SUPPORTED_VERSION..PUBLIC_DATA_MAX_SUPPORTED_VERSION) {
        return PublicDataParseResult.Invalid(
            "不支持的数据版本：$version（当前支持 $PUBLIC_DATA_MIN_SUPPORTED_VERSION）",
        )
    }
    val updatedAt = (root["updatedAt"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
    if (updatedAt == null || updatedAt <= 0L) {
        return PublicDataParseResult.Invalid("缺少有效的更新时间 updatedAt")
    }
    val decoded = runCatching {
        publicDataJson.decodeFromJsonElement(PublicDataPayload.serializer(), root)
    }.getOrNull() ?: return PublicDataParseResult.Invalid(INVALID_PAYLOAD_MESSAGE)

    val normalized = normalizePublicDataPayload(decoded)
        ?: return PublicDataParseResult.Invalid(INVALID_PAYLOAD_MESSAGE)
    if (normalized.announcements.isEmpty() && normalized.holidays.isEmpty() && normalized.activities.isEmpty()) {
        return PublicDataParseResult.Invalid("返回内容没有可用的公告、节假日或活动")
    }
    return PublicDataParseResult.Valid(normalized)
}

/** 从已缓存的规范化 JSON 恢复内容；损坏、版本不支持或为空都视为无缓存。 */
internal fun decodeCachedPublicDataPayload(text: String?): PublicDataPayload? =
    text?.takeIf(String::isNotBlank)?.let { cached ->
        (parsePublicDataSourceJson(cached) as? PublicDataParseResult.Valid)?.payload
    }

internal fun encodePublicDataPayload(payload: PublicDataPayload): String =
    publicDataJson.encodeToString(PublicDataPayload.serializer(), payload)

private fun normalizePublicDataPayload(raw: PublicDataPayload): PublicDataPayload? {
    if (raw.version !in PUBLIC_DATA_MIN_SUPPORTED_VERSION..PUBLIC_DATA_MAX_SUPPORTED_VERSION) return null
    if (raw.updatedAt <= 0L) return null
    val revision = cleanSingleLine(raw.revision, MAX_REVISION_CHARS)
        ?.takeIf(String::isNotBlank)
        ?: "v${raw.version}-${raw.updatedAt}"
    val announcements = raw.announcements
        .asSequence()
        .mapNotNull(::normalizeAnnouncement)
        .distinctBy { it.id }
        .take(PUBLIC_DATA_MAX_ANNOUNCEMENTS)
        .toList()
    val holidays = raw.holidays
        .asSequence()
        .mapNotNull(::normalizeHoliday)
        .sortedWith(compareBy({ it.date }, { it.name }))
        .take(PUBLIC_DATA_MAX_HOLIDAYS)
        .toList()
    val activities = normalizePublicDataActivities(raw.activities)
    return raw.copy(
        revision = revision,
        origin = resolvePublicDataOrigin(raw.origin).wire,
        announcements = announcements,
        holidays = holidays,
        activities = activities,
    )
}

private fun normalizeAnnouncement(raw: PublicDataAnnouncement): PublicDataAnnouncement? {
    val id = cleanSingleLine(raw.id, MAX_ID_CHARS)?.takeIf(String::isNotBlank) ?: return null
    val title = cleanSingleLine(raw.title, MAX_TITLE_CHARS)?.takeIf(String::isNotBlank) ?: return null
    val body = cleanMultiline(raw.body, MAX_BODY_CHARS).orEmpty()
    val publishedAt = cleanSingleLine(raw.publishedAt, MAX_PUBLISHED_AT_CHARS).orEmpty()
    val expiresAt = cleanSingleLine(raw.expiresAt.orEmpty(), MAX_PUBLISHED_AT_CHARS)?.takeIf(String::isNotBlank)
    val url = normalizeHttpsUrl(raw.url)
    val level = cleanSingleLine(raw.level, MAX_ANNOUNCEMENT_LEVEL_CHARS)?.lowercase().orEmpty()
    return PublicDataAnnouncement(
        id = id,
        title = title,
        body = body,
        publishedAt = publishedAt,
        expiresAt = expiresAt,
        url = url,
        pinned = raw.pinned,
        level = level,
        priority = raw.priority,
    )
}

private fun normalizeHoliday(raw: PublicDataHoliday): PublicDataHoliday? {
    val date = cleanSingleLine(raw.date, MAX_HOLIDAY_DATE_CHARS)?.takeIf { candidate ->
        ISO_DATE_REGEX.matches(candidate) && runCatching { LocalDate.parse(candidate) }.isSuccess
    } ?: return null
    val name = cleanSingleLine(raw.name, MAX_HOLIDAY_NAME_CHARS)?.takeIf(String::isNotBlank) ?: return null
    val kind = cleanSingleLine(raw.kind, MAX_HOLIDAY_KIND_CHARS)
        ?.lowercase()
        ?.takeIf { it in setOf("holiday", "makeup", "school_event") }
        ?: "holiday"
    val note = cleanSingleLine(raw.note, MAX_NOTE_CHARS).orEmpty()
    return PublicDataHoliday(date = date, name = name, kind = kind, note = note)
}

private fun normalizeHttpsUrl(raw: String?): String? {
    val value = cleanSingleLine(raw.orEmpty(), MAX_URL_CHARS)?.takeIf(String::isNotBlank) ?: return null
    if (!value.startsWith("https://", ignoreCase = true)) return null
    if (value.any { it.isWhitespace() || it == '"' || it == '\'' }) return null
    return value
}

internal fun cleanSingleLine(raw: String, maxChars: Int): String? {
    if (containsForbiddenControlChar(raw, allowLineBreaks = false)) return null
    val collapsed = WHITESPACE_RUN.replace(raw, " ").trim()
    if (collapsed.isEmpty()) return ""
    return if (collapsed.length > maxChars) collapsed.take(maxChars).trimEnd() else collapsed
}

internal fun cleanMultiline(raw: String, maxChars: Int): String? {
    if (containsForbiddenControlChar(raw, allowLineBreaks = true)) return null
    val normalized = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
    if (normalized.isEmpty()) return ""
    return if (normalized.length > maxChars) normalized.take(maxChars).trimEnd() else normalized
}

private fun containsForbiddenControlChar(raw: String, allowLineBreaks: Boolean): Boolean = raw.any { ch ->
    val code = ch.code
    val isAllowedLineBreak = allowLineBreaks && (ch == '\n' || ch == '\r' || ch == '\t')
    (code in 0x0000..0x001F && !isAllowedLineBreak) ||
        code in 0x007F..0x009F ||
        code == 0x2028 ||
        code == 0x2029 ||
        code in 0x200B..0x200D ||
        code == 0xFEFF
}

internal fun PublicDataHoliday.kindLabel(): String = when (kind) {
    "makeup" -> "调休上班"
    "school_event" -> "校历事件"
    else -> "节假日"
}
