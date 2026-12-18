package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import kotlinx.serialization.Serializable
import kotlin.time.Instant

/**
 * v1 公开数据源的可选活动主题字段。
 *
 * - 只接受明确带时区偏移（[+-]HH:MM）或 Z 的 ISO-8601 时间；
 * - 只接受 App 认识的主题与装饰 ID，未知条目在解析时丢弃，不影响公告与节假日；
 * - 每个活动只携带 ID、公告文案、起止时间、优先级、主题与装饰 ID，不执行任何远程代码或图片。
 */
internal const val PUBLIC_DATA_MAX_ACTIVITIES = 12
internal const val PUBLIC_DATA_MAX_ACTIVITY_ANNOUNCEMENT_CHARS = 240
private const val PUBLIC_DATA_MAX_ACTIVITY_ID_CHARS = 64
private const val PUBLIC_DATA_MAX_ACTIVITY_TIME_CHARS = 40

private val ACTIVITY_EXPLICIT_TIME_REGEX = Regex(
    """^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,9})?(?:Z|[+-]\d{2}:\d{2})$""",
)

/** App 认识的活动主题。wireId 是 JSON 契约中唯一允许的写法。 */
public enum class PublicDataActivityTheme(val wireId: String, val label: String) {
    CHRISTMAS("christmas", "圣诞"),
    CHANGJINHU("changjinhu", "长津湖纪念"),
    ;

    companion object {
        fun fromWire(raw: String?): PublicDataActivityTheme? {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireId == normalized }
        }
    }
}

/** App 认识的活动装饰；每个装饰只属于一个主题。 */
public enum class PublicDataActivityDecoration(val wireId: String, val theme: PublicDataActivityTheme) {
    SNOWFLAKE("snowflake", PublicDataActivityTheme.CHRISTMAS),
    PINE_BRANCH("pine_branch", PublicDataActivityTheme.CHRISTMAS),
    SNOW_MOUNTAIN("snow_mountain", PublicDataActivityTheme.CHANGJINHU),
    ICE_PATTERN("ice_pattern", PublicDataActivityTheme.CHANGJINHU),
    ;

    companion object {
        fun fromWire(raw: String?): PublicDataActivityDecoration? {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireId == normalized }
        }
    }
}

@Serializable
data class PublicDataActivity(
    val id: String = "",
    val announcement: String = "",
    val startsAt: String = "",
    val endsAt: String = "",
    val priority: Int = 0,
    val themeId: String = "",
    val decorationId: String = "",
) {
    /** 只有主题与装饰都认识且互相匹配时才生效。 */
    val effectiveTheme: PublicDataActivityTheme?
        get() {
            val theme = PublicDataActivityTheme.fromWire(themeId) ?: return null
            val decoration = PublicDataActivityDecoration.fromWire(decorationId) ?: return null
            return theme.takeIf { decoration.theme == it }
        }

    val effectiveDecoration: PublicDataActivityDecoration?
        get() = PublicDataActivityDecoration.fromWire(decorationId)?.takeIf { it.theme == effectiveTheme }

    val startsAtInstant: Instant? get() = parseExplicitPublicDataTime(startsAt)
    val endsAtInstant: Instant? get() = parseExplicitPublicDataTime(endsAt)

    fun isActiveAt(now: Instant): Boolean {
        val start = startsAtInstant ?: return false
        val end = endsAtInstant ?: return false
        return now >= start && now < end
    }
}

/** 活动时间必须显式带时区，拒绝没有偏移的本地时间。 */
internal fun parseExplicitPublicDataTime(raw: String): Instant? {
    val value = raw.trim()
    if (!ACTIVITY_EXPLICIT_TIME_REGEX.matches(value)) return null
    return runCatching { Instant.parse(value) }.getOrNull()
}

internal fun normalizePublicDataActivities(raw: List<PublicDataActivity>): List<PublicDataActivity> =
    raw.asSequence()
        .mapNotNull(::normalizePublicDataActivity)
        .distinctBy { it.id }
        .take(PUBLIC_DATA_MAX_ACTIVITIES)
        .toList()

private fun normalizePublicDataActivity(raw: PublicDataActivity): PublicDataActivity? {
    val id = cleanSingleLine(raw.id, PUBLIC_DATA_MAX_ACTIVITY_ID_CHARS)?.takeIf(String::isNotBlank) ?: return null
    val announcement = cleanMultiline(raw.announcement, PUBLIC_DATA_MAX_ACTIVITY_ANNOUNCEMENT_CHARS)
        ?.takeIf(String::isNotBlank) ?: return null
    val startsAt = cleanSingleLine(raw.startsAt, PUBLIC_DATA_MAX_ACTIVITY_TIME_CHARS)
        ?.takeIf { parseExplicitPublicDataTime(it) != null } ?: return null
    val endsAt = cleanSingleLine(raw.endsAt, PUBLIC_DATA_MAX_ACTIVITY_TIME_CHARS)
        ?.takeIf { parseExplicitPublicDataTime(it) != null } ?: return null
    val starts = parseExplicitPublicDataTime(startsAt) ?: return null
    val ends = parseExplicitPublicDataTime(endsAt) ?: return null
    if (ends <= starts) return null
    val theme = PublicDataActivityTheme.fromWire(raw.themeId) ?: return null
    val decoration = PublicDataActivityDecoration.fromWire(raw.decorationId)?.takeIf { it.theme == theme } ?: return null
    return PublicDataActivity(
        id = id,
        announcement = announcement,
        startsAt = startsAt,
        endsAt = endsAt,
        priority = raw.priority,
        themeId = theme.wireId,
        decorationId = decoration.wireId,
    )
}

/**
 * 同一时刻只选一个活动：优先级高者胜；同优先级按结束时间更晚者优先，再按 ID 字典序保证确定性。
 * 解析阶段已丢弃未知主题/装饰，因此这里的活动都对应 App 认识的主题。
 */
internal fun selectActivePublicDataActivity(
    payload: PublicDataPayload?,
    now: Instant,
): PublicDataActivity? = payload?.activities.orEmpty()
    .asSequence()
    .filter { it.effectiveTheme != null && it.isActiveAt(now) }
    .sortedWith(
        compareByDescending<PublicDataActivity> { it.priority }
            .thenByDescending { it.endsAtInstant?.toEpochMilliseconds() ?: Long.MIN_VALUE }
            .thenBy { it.id },
    )
    .firstOrNull()

/** 活动主题是否生效：最高优先级的生效活动被用户关闭后，不再回退到较低优先级的重叠活动。 */
internal fun activePublicDataActivityTheme(
    state: PublicDataState?,
    now: Instant,
): PublicDataActivityTheme? = selectActivePublicDataActivity(state?.payload, now)
    ?.takeIf { it.id !in state?.dismissedActivityThemeIds.orEmpty() }
    ?.effectiveTheme

/** 下一次活动开始或结束的时间点；离线时也用它按时结束主题。 */
internal fun nextPublicDataActivityBoundary(
    payload: PublicDataPayload?,
    now: Instant,
): Instant? {
    val boundaries = payload?.activities.orEmpty()
        .flatMap { activity -> listOfNotNull(activity.startsAtInstant, activity.endsAtInstant) }
        .filter { it > now }
    return boundaries.minOrNull()
}

internal data class PublicDataActivityView(
    val activity: PublicDataActivity? = null,
    val themeApplied: Boolean = false,
    val isDebugPreview: Boolean = false,
) {
    val theme: PublicDataActivityTheme? get() = activity?.effectiveTheme?.takeIf { themeApplied }
}

/** 计算当前首页活动卡片与主题：只取优先级最高的一条；关闭主题不影响公告内容。 */
internal fun publicDataActivityViewAt(
    state: PublicDataState?,
    now: Instant,
    previewTheme: PublicDataActivityTheme? = null,
): PublicDataActivityView {
    if (previewTheme != null) {
        return PublicDataActivityView(
            activity = debugPreviewPublicDataActivity(previewTheme),
            themeApplied = true,
            isDebugPreview = true,
        )
    }
    val active = selectActivePublicDataActivity(state?.payload, now) ?: return PublicDataActivityView()
    val dismissed = state?.dismissedActivityThemeIds.orEmpty()
    return PublicDataActivityView(
        activity = active,
        themeApplied = active.id !in dismissed,
        isDebugPreview = false,
    )
}

/** Debug 本地预览用合成活动，不依赖日期或测试 Worker。 */
internal fun debugPreviewPublicDataActivity(theme: PublicDataActivityTheme): PublicDataActivity = when (theme) {
    PublicDataActivityTheme.CHRISTMAS -> PublicDataActivity(
        id = "debug-preview-christmas",
        announcement = "圣诞快乐！愿这个冬天有热饮、好梦和如期而至的好消息。",
        startsAt = "1970-01-01T00:00:00Z",
        endsAt = "2999-01-01T00:00:00Z",
        priority = Int.MAX_VALUE,
        themeId = PublicDataActivityTheme.CHRISTMAS.wireId,
        decorationId = PublicDataActivityDecoration.SNOWFLAKE.wireId,
    )
    PublicDataActivityTheme.CHANGJINHU -> PublicDataActivity(
        id = "debug-preview-changjinhu",
        announcement = "铭记长津湖，致敬最可爱的人。愿山河无恙，吾辈自强。",
        startsAt = "1970-01-01T00:00:00Z",
        endsAt = "2999-01-01T00:00:00Z",
        priority = Int.MAX_VALUE,
        themeId = PublicDataActivityTheme.CHANGJINHU.wireId,
        decorationId = PublicDataActivityDecoration.SNOW_MOUNTAIN.wireId,
    )
}
