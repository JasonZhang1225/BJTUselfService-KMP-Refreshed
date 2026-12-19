package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.publicBackendUrls
import kotlin.time.Instant

/**
 * 官方语料库的有序远端地址：统一由 `PUBLIC_BACKEND_ORIGINS` 派生，主自定义域名在前、
 * `workers.dev` 长期兜底在后，单个地址约 6 秒超时。
 *
 * 后续新增绑定到同一个 Worker 的域名时只需更新 `PublicBackendEndpoints.kt`；
 * 请求失败、超时或内容校验失败都会自动降级到下一个地址，并最终静默回退到本地缓存与内置词库。
 */
internal val FLOWER_QUOTES_REMOTE_URLS: List<String> = publicBackendUrls("/v1/flower-quotes.json")

/** 两次静默检查之间的最短间隔；手动「立即拉取」不受此限制。 */
internal const val FLOWER_QUOTES_CHECK_INTERVAL_MS = 15 * 60 * 1000L

/** 全部远端地址失败后的静默退避间隔，避免切回首页反复撞超时。 */
internal const val FLOWER_QUOTES_FAILURE_BACKOFF_MS = 5 * 60 * 1000L

/** 单个远端地址的超时。 */
internal const val FLOWER_QUOTES_REMOTE_TIMEOUT_MS = 6_000L

/** 单句显示长度硬上限（占位符按两位数字 "99" 计）。 */
internal const val FLOWER_QUOTE_MAX_DISPLAY_CHARS = 18

/** 单句原始字符串安全上限（含占位符名称）。 */
internal const val FLOWER_QUOTE_MAX_RAW_CHARS = 40

/** 每个分桶最多保留的句数，与 Worker 端 `MAX_PER_BUCKET` 保持同步。 */
internal const val MAX_PER_BUCKET = 30

/** 小花 V3 的个人图书馆预约桶；仅本地/受鉴权语境生成，不来自公开共享词库。 */
internal val FLOWER_LIBRARY_BUCKET_NAMES: List<String> = listOf("LIBRARY_MORNING", "LIBRARY_CHECKIN")
internal const val FLOWER_LIBRARY_BUCKET_MORNING = "LIBRARY_MORNING"
internal const val FLOWER_LIBRARY_BUCKET_CHECKIN = "LIBRARY_CHECKIN"

/** 兼容旧引用别名。 */
internal const val FLOWER_QUOTE_MAX_CHARS = FLOWER_QUOTE_MAX_DISPLAY_CHARS

/** 远端与 BYOK 共用的 7 桶 JSON 结构。 */
@Serializable
internal data class FlowerQuotePayload(
    val version: Int = 1,
    val date: String = "",
    val updatedAt: Long = 0L,
    val revision: String = "",
    val source: String = "",
    val contextLabel: String = "",
    val activeBuckets: List<String> = emptyList(),
    val model: String = "",
    /** 本地/受鉴权 V3 可选个人图书馆预约桶；公开共享词库不得携带。 */
    val libraryBuckets: Map<String, List<String>> = emptyMap(),
    val buckets: Map<String, List<String>> = emptyMap(),
)

/** v2 使用显式 revision；v1 没有该字段时用日期与更新时间派生。 */
internal fun FlowerQuotePayload.effectiveRevision(): String =
    revision.ifBlank { "$date-$updatedAt" }

/** 服务端来源枚举的中文说明；不向用户暴露分桶、继承等实现细节。 */
internal fun flowerQuoteSourceLabel(source: String): String = when (source) {
    "ai_generated", "mixed_override" -> "官方每日更新"
    "manual_override" -> "官方精选下发"
    "worker_fallback" -> "官方默认词库"
    "" -> "官方语料库"
    else -> "官方语料库"
}

/** OpenAI 兼容服务商预置；自定义允许用户填任意兼容地址。 */
internal enum class FlowerAiProvider(
    val label: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
) {
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    GEMINI("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.0-flash"),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", ""),
    CUSTOM("自定义", "", ""),
    ;

    companion object {
        fun fromSetting(value: String?): FlowerAiProvider =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: DEEPSEEK
    }
}

/**
 * 内置预设提示词：锁住 JSON 结构、10 个分桶、条数、字数与占位符。
 * 用户补充偏好只追加在后面，不能覆盖这些硬约束；BYOK 保持每桶 8–10 句。
 */
internal val FLOWER_AI_SYSTEM_PROMPT: String = """
你是北京交通大学学生常用 App 的文案编辑。请只输出一个 JSON 对象，不要输出 Markdown 代码块、解释或前后缀文字。

输出格式必须严格为：
{"version":3,"date":"YYYY-MM-DD","updatedAt":0,"buckets":{"URGENT_DDL":["..."],"LATE_NIGHT":["..."],"FRIDAY_FINISHED":["..."],"FINISHED_HEAVY_DAY":["..."],"FINISHED_TODAY":["..."],"FREE_WEEKDAY":["..."],"FREE_WEEKEND":["..."],"IN_CLASS":["..."],"UPCOMING_SOON":["..."],"UPCOMING_LATER":["..."]}}
若用户消息明确提供“图书馆座位预约语境（仅本机生成）”，可在同一 JSON 内额外输出 "libraryBuckets":{"LIBRARY_MORNING":["..."],"LIBRARY_CHECKIN":["..."]}；没有提供该语境时必须省略 libraryBuckets，也不得编造任何个人预约信息。

要求：
1. 十个场景键必须全部出现，顺序不限；每个场景生成 8–10 条中文短句。
2. 单句严格控制在 18 个汉字以内，宁短勿长；不要多余引号、序号、项目符号或换行。
3. 面向中国大学生日常：轻松、有画面感，可以吐槽，但不要鸡汤说教、不要低俗、不要政治或敏感内容。
4. URGENT_DDL 表示 48 小时内有多项作业待完成，仅允许用 {ddlCount} 指代数量，例如“还有 {ddlCount} 项，先别急着睡”。
5. FRIDAY_FINISHED、FINISHED_HEAVY_DAY、FINISHED_TODAY 仅允许用 {count} 指代今日课程节数，例如“熬完 {count} 节，先奖励自己一口饭”。
6. 其它场景（LATE_NIGHT、FREE_WEEKDAY、FREE_WEEKEND、IN_CLASS、UPCOMING_SOON、UPCOMING_LATER）禁止使用任何占位符或花括号。
7. IN_CLASS 表示当前正在上课中，写提醒专心听讲、撑住这节课、别犯困等轻松陪伴短句。
8. UPCOMING_SOON 表示距离开课不超过 60 分钟，写准备出门、带齐东西、往教室走、别迟到等带有临近感的短句。
9. UPCOMING_LATER 表示距离上课还有超过 60 分钟（今天稍后还有课但时间宽裕），写今天稍后有课、现在时间还宽裕、先缓一缓、吃口饭、做点别的事等从容短句；严禁出现“快出门”“马上上课”“要迟到了”“冲去教室”等催促词，也不要写赶路、迟到、冲刺一类表达。
10. 每句必须是独立、可直接展示的完整短句；不要重复同一句。
11. 个人图书馆预约桶仅在用户消息提供图书馆预约语境时生成：LIBRARY_MORNING 表示今晚已无课且明早有预约（提醒今晚早睡、明早去馆）；LIBRARY_CHECKIN 表示临近签到窗口（必须写清语境给出的具体签到截止 HH:mm，如确需占位只允许 {checkInAt}）。两条都只保存在本机词库缓存，不上传公开或共享词库。
""".trim()

private val flowerQuoteJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

/**
 * 规范化 OpenAI 兼容 Base URL：
 * - 去掉末尾 `/`，并允许用户误粘贴 `/models` 或 `/chat/completions`；
 * - 已知服务商在缺少路径时补全默认版本段；
 * - 自定义服务器保留用户路径，只有纯域名时补 `/v1`。
 */
internal fun normalizeOpenAiBaseUrl(raw: String): String {
    var value = raw.trim()
    if (value.isEmpty()) return ""
    value = value.trimEnd('/')
    value = value.removeSuffix("/chat/completions").removeSuffix("/models").trimEnd('/')
    if (value.isEmpty()) return ""
    val lower = value.lowercase()
    return when {
        lower.endsWith("/v1") ||
            lower.endsWith("/v1beta") ||
            lower.endsWith("/v1beta/openai") ||
            lower.endsWith("/openai") ||
            lower.endsWith("/api/v1") -> value
        lower == "https://api.deepseek.com" -> "$value/v1"
        lower == "https://openrouter.ai" -> "$value/api/v1"
        lower == "https://generativelanguage.googleapis.com" -> "$value/v1beta/openai"
        else -> {
            val afterScheme = value.substringAfter("://", value)
            if ('/' in afterScheme) value else "$value/v1"
        }
    }
}

internal fun openAiModelsUrl(baseUrl: String): String =
    normalizeOpenAiBaseUrl(baseUrl).trimEnd('/') + "/models"

internal fun openAiChatCompletionsUrl(baseUrl: String): String =
    normalizeOpenAiBaseUrl(baseUrl).trimEnd('/') + "/chat/completions"

/** 只允许 HTTPS；为本机调试保留 localhost / 127.0.0.1 的 HTTP。 */
internal fun isAllowedFlowerAiBaseUrl(baseUrl: String): Boolean {
    val normalized = normalizeOpenAiBaseUrl(baseUrl).lowercase()
    val host = normalized.substringAfter("://", "").substringBefore('/')
    if (host.isBlank() || '@' in host || '\\' in host) return false
    return normalized.startsWith("https://") ||
        (normalized.startsWith("http://") && Regex("""(localhost|127\.0\.0\.1)(:\d{1,5})?""").matches(host))
}

/** 提取规范化后的服务商 Origin（`scheme://host[:port]`），用于将 API Key 与服务商强绑定。 */
internal fun openAiBaseUrlOrigin(baseUrl: String): String? {
    val normalized = normalizeOpenAiBaseUrl(baseUrl).trim().lowercase()
    val schemeEnd = normalized.indexOf("://")
    if (schemeEnd <= 0) return null
    val scheme = normalized.substring(0, schemeEnd)
    if (scheme != "https" && scheme != "http") return null
    val authority = normalized.substring(schemeEnd + 3).substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isBlank() || '@' in authority || '\\' in authority) return null
    val canonicalAuthority = when {
        scheme == "https" && authority.endsWith(":443") -> authority.removeSuffix(":443")
        scheme == "http" && authority.endsWith(":80") -> authority.removeSuffix(":80")
        else -> authority
    }
    return "$scheme://$canonicalAuthority"
}

/** 解析 `GET /models`：兼容 OpenAI `{data:[{id}]}` 与直接数组。 */
internal fun parseOpenAiModelIds(body: String): List<String> {
    val element = runCatching { flowerQuoteJson.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
    val array: JsonArray = when (element) {
        is JsonArray -> element
        is JsonObject -> element["data"] as? JsonArray ?: element["models"] as? JsonArray ?: return emptyList()
        else -> return emptyList()
    }
    return array.mapNotNull { item ->
        val id = when (item) {
            is JsonPrimitive -> item.content
            is JsonObject -> item["id"]?.jsonPrimitive?.content ?: item["name"]?.jsonPrimitive?.content
            else -> null
        }
        id?.trim()?.takeIf(String::isNotEmpty)
    }.distinct().sorted()
}

private val OUTER_QUOTE_PAIRS: List<Pair<Char, Char>> = listOf(
    '"' to '"',
    '“' to '”',
    '\'' to '\'',
    '‘' to '’',
    '「' to '」',
)

private val PLACEHOLDER_REGEX = Regex("""\{([^{}]*)\}""")
private val URL_REGEX = Regex("""(?:https?://|www\.)""", RegexOption.IGNORE_CASE)
private val ISO_DATE_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")

internal fun allowedFlowerPlaceholders(bucket: HomeIdleBucket): Set<String> = when (bucket) {
    HomeIdleBucket.URGENT_DDL -> setOf("ddlCount")
    HomeIdleBucket.FRIDAY_FINISHED,
    HomeIdleBucket.FINISHED_HEAVY_DAY,
    HomeIdleBucket.FINISHED_TODAY -> setOf("count")
    HomeIdleBucket.LATE_NIGHT,
    HomeIdleBucket.FREE_WEEKDAY,
    HomeIdleBucket.FREE_WEEKEND,
    HomeIdleBucket.IN_CLASS,
    HomeIdleBucket.UPCOMING_SOON,
    HomeIdleBucket.UPCOMING_LATER -> emptySet()
}

/** 图书馆个人桶的占位符白名单：MORNING 无占位符，CHECKIN 仅允许 {checkInAt}。 */
internal fun allowedLibraryFlowerPlaceholders(bucket: String): Set<String> =
    if (bucket == FLOWER_LIBRARY_BUCKET_CHECKIN) setOf("checkInAt") else emptySet()

private fun stripOuterQuotes(raw: String): String {
    var text = raw.trim()
    var changed = true
    while (changed && text.length >= 2) {
        changed = false
        for ((open, close) in OUTER_QUOTE_PAIRS) {
            if (text.first() == open && text.last() == close) {
                text = text.substring(1, text.length - 1).trim()
                changed = true
                break
            }
        }
    }
    return text
}

private fun unicodeCodePointCount(text: String): Int {
    var count = 0
    var i = 0
    while (i < text.length) {
        if (text[i].isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
            i += 2
        } else {
            i += 1
        }
        count += 1
    }
    return count
}

internal fun flowerQuoteDisplayLength(text: String): Int {
    val rendered = text
        .replace("{ddlCount}", "99")
        .replace("{count}", "99")
        .replace("{checkInAt}", "23:59")
    return unicodeCodePointCount(rendered)
}

private fun containsForbiddenControlChars(raw: String): Boolean = raw.any { ch ->
    val code = ch.code
    code in 0x0000..0x001F ||
        code in 0x007F..0x009F ||
        code == 0x2028 ||
        code == 0x2029 ||
        code in 0x200B..0x200D ||
        code == 0xFEFF
}

/**
 * 客户端清洗：拒绝换行/控制字符/Unicode 行分隔符，剥离首尾包裹引号与列表序号，
 * 按分桶校验占位符，并按实际显示长度（占位符按 "99" 计）严格卡控 ≤ 18 字。
 * 返回 null 表示整句丢弃，由调用方按桶回退。
 */
internal fun sanitizeFlowerQuoteLine(
    raw: String,
    bucket: HomeIdleBucket? = null,
    allowedOverride: Set<String>? = null,
): String? {
    if (containsForbiddenControlChars(raw)) return null
    var text = stripOuterQuotes(raw)
    if (text.isEmpty()) return null
    text = text.replace(Regex("""^[-*•]\s*"""), "")
    text = text.replace(Regex("""^[\d一二三四五六七八九十]+[.、)．]\s*"""), "")
    text = text.replace(Regex("[ \\t]+"), " ").trim()
    text = stripOuterQuotes(text)
    if (text.isEmpty()) return null
    if (text.length > FLOWER_QUOTE_MAX_RAW_CHARS) return null
    if (text.contains("```") || URL_REGEX.containsMatchIn(text)) return null
    if (text.none { it.isLetterOrDigit() }) return null

    val allowed = allowedOverride ?: bucket?.let(::allowedFlowerPlaceholders) ?: setOf("count", "ddlCount")
    var invalidPlaceholder = false
    val stripped = PLACEHOLDER_REGEX.replace(text) { match ->
        if (match.groupValues[1] !in allowed) invalidPlaceholder = true
        ""
    }
    if (invalidPlaceholder) return null
    if ('{' in stripped || '}' in stripped) return null
    if (flowerQuoteDisplayLength(text) > FLOWER_QUOTE_MAX_DISPLAY_CHARS) return null
    return text
}

/** 把远端/BYOK 的原始分桶过滤成首页可用的 10 桶。只保留非空桶，每桶最多 30 句。 */
internal fun sanitizeFlowerQuoteBuckets(raw: Map<String, List<String>>): Map<HomeIdleBucket, List<String>> {
    val result = mutableMapOf<HomeIdleBucket, List<String>>()
    HomeIdleBucket.entries.forEach { bucket ->
        val entries = raw.entries.firstOrNull { it.key.equals(bucket.name, ignoreCase = true) }?.value.orEmpty()
        val cleaned = entries.mapNotNull { sanitizeFlowerQuoteLine(it, bucket) }.distinct().take(MAX_PER_BUCKET)
        if (cleaned.isNotEmpty()) result[bucket] = cleaned
    }
    return result
}

/** 清洗 V3 个人图书馆桶：仅 LIBRARY_MORNING / LIBRARY_CHECKIN，同样受 18 字显示 / 40 字原始上限。 */
internal fun sanitizeLibraryFlowerQuoteBuckets(raw: Map<String, List<String>>): Map<String, List<String>> {
    val result = mutableMapOf<String, List<String>>()
    FLOWER_LIBRARY_BUCKET_NAMES.forEach { bucket ->
        val entries = raw.entries.firstOrNull { it.key.equals(bucket, ignoreCase = true) }?.value.orEmpty()
        val allowed = allowedLibraryFlowerPlaceholders(bucket)
        val cleaned = entries.mapNotNull { sanitizeFlowerQuoteLine(it, null, allowed) }.distinct().take(MAX_PER_BUCKET)
        if (cleaned.isNotEmpty()) result[bucket] = cleaned
    }
    return result
}

/** 从可能带 Markdown 代码块或前后说明的文本中提取第一个完整 JSON 对象。 */
internal fun extractJsonObject(text: String): String? {
    var start = -1
    var depth = 0
    var inString = false
    var escaped = false
    text.forEachIndexed { index, char ->
        if (inString) {
            when {
                escaped -> escaped = false
                char == '\\' -> escaped = true
                char == '"' -> inString = false
            }
            return@forEachIndexed
        }
        when (char) {
            '"' -> inString = true
            '{' -> {
                if (depth == 0) start = index
                depth++
            }
            '}' -> if (depth > 0) {
                depth--
                if (depth == 0 && start >= 0) return text.substring(start, index + 1)
            }
        }
    }
    return null
}

/** 解析 BYOK / 本地缓存返回（宽松提取 JSON 对象）；兼容 v1、v2 与 v3，其他版本返回 null。 */
internal fun parseFlowerQuotePayload(text: String): FlowerQuotePayload? {
    val jsonText = extractJsonObject(text) ?: return null
    val payload = runCatching {
        flowerQuoteJson.decodeFromString<FlowerQuotePayload>(jsonText)
    }.getOrNull() ?: return null
    if (payload.version !in 1..3) return null
    return payload
}

/**
 * 严格解析官方远端 JSON：要求顶层就是合法 JSON 对象且核心元数据完整
 * （合法 date、正整数 updatedAt、v2/v3 具备非空 revision），避免残缺或劫持响应覆盖缓存。
 * 公开/共享词库不得携带个人图书馆预约桶，因此官方远端响应出现非空 libraryBuckets 一律拒收。
 */
internal fun parseOfficialRemoteFlowerQuotePayload(text: String): FlowerQuotePayload? {
    val trimmed = text.trim()
    if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
    val payload = runCatching {
        flowerQuoteJson.decodeFromString<FlowerQuotePayload>(trimmed)
    }.getOrNull() ?: return null
    if (payload.version !in 1..3) return null
    if (!ISO_DATE_REGEX.matches(payload.date)) return null
    if (payload.updatedAt <= 0L) return null
    if (payload.version >= 2 && payload.revision.isBlank()) return null
    if (payload.buckets.isEmpty()) return null
    if (payload.libraryBuckets.isNotEmpty()) return null
    return payload
}

internal fun flowerQuoteBuckets(payload: FlowerQuotePayload): Map<HomeIdleBucket, List<String>> =
    sanitizeFlowerQuoteBuckets(payload.buckets)

/** V3 本地/受鉴权个人图书馆桶；同样遵守 18 字显示与 40 字原始上限。 */
internal fun flowerQuoteLibraryBuckets(payload: FlowerQuotePayload): Map<String, List<String>> =
    sanitizeLibraryFlowerQuoteBuckets(payload.libraryBuckets)

/**
 * 三级优先级：自定义 AI → 远端共享词库 → 内置词库；按单个桶独立回退。
 * 旧版远端或旧自定义缓存缺少新增的上课/临课三桶时，仅缺失的桶回退 App 内置，
 * 不整体拒收；自定义词库激活时也不会把官方课程台词混入用户词库。
 */
internal fun resolveFlowerQuotePools(
    customAiActive: Boolean,
    custom: Map<HomeIdleBucket, List<String>>,
    remote: Map<HomeIdleBucket, List<String>>,
    builtin: Map<HomeIdleBucket, List<String>> = HomeIdleQuotePools.all(),
): Map<HomeIdleBucket, List<String>> = HomeIdleBucket.entries.associateWith { bucket ->
    val isClassBucket = bucket == HomeIdleBucket.IN_CLASS ||
        bucket == HomeIdleBucket.UPCOMING_SOON ||
        bucket == HomeIdleBucket.UPCOMING_LATER
    when {
        customAiActive && !custom[bucket].isNullOrEmpty() -> custom.getValue(bucket)
        customAiActive && isClassBucket -> builtin[bucket].orEmpty()
        !remote[bucket].isNullOrEmpty() -> remote.getValue(bucket)
        else -> builtin[bucket].orEmpty()
    }
}

internal fun encodeFlowerQuotePayload(payload: FlowerQuotePayload): String =
    flowerQuoteJson.encodeToString(FlowerQuotePayload.serializer(), payload)

internal fun decodeFlowerQuotePayload(text: String?): FlowerQuotePayload? =
    text?.takeIf(String::isNotBlank)?.let { parseFlowerQuotePayload(it) }

/** 首页关闭「小花会说台词」时只保留事实主行，不显示副行。 */
internal data class HomeIdleText(
    val main: String,
    val secondary: String?,
)

internal fun homeIdleText(
    scene: HomeIdleScene,
    quotesEnabled: Boolean,
    quoteTemplate: String,
): HomeIdleText = homeIdleText(
    quotesEnabled = quotesEnabled,
    quoteTemplate = quoteTemplate,
    secondaryText = scene.secondaryText,
    factText = scene.factText,
)

internal fun homeIdleText(
    quotesEnabled: Boolean,
    quoteTemplate: String,
    secondaryText: String,
    factText: String,
): HomeIdleText = if (quotesEnabled) {
    HomeIdleText(main = quoteTemplate, secondary = secondaryText)
} else {
    HomeIdleText(main = factText, secondary = null)
}

/** 配置页展示用：Unix 毫秒 → 本地 `YYYY-MM-DD HH:mm`；0 表示尚未更新。 */
internal fun formatFlowerUpdatedAt(epochMillis: Long, zone: kotlinx.datetime.TimeZone): String {
    if (epochMillis <= 0L) return "尚未生成"
    val dateTime = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone)
    return "${dateTime.year}-${(dateTime.month.ordinal + 1).twoDigits()}-${dateTime.day.twoDigits()} " +
        "${dateTime.hour.twoDigits()}:${dateTime.minute.twoDigits()}"
}

/** 信息卡短时间：本地 `MM-dd HH:mm`；0 表示尚未同步。 */
internal fun formatFlowerTimestampShort(epochMillis: Long, zone: kotlinx.datetime.TimeZone): String {
    if (epochMillis <= 0L) return "尚未同步"
    val dateTime = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone)
    return "${(dateTime.month.ordinal + 1).twoDigits()}-${dateTime.day.twoDigits()} " +
        "${dateTime.hour.twoDigits()}:${dateTime.minute.twoDigits()}"
}

/** 只显示本地时刻 `HH:mm`，用于「上次检查」这类低调脚注。 */
internal fun formatFlowerClock(epochMillis: Long, zone: kotlinx.datetime.TimeZone): String {
    if (epochMillis <= 0L) return ""
    val dateTime = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone)
    return "${dateTime.hour.twoDigits()}:${dateTime.minute.twoDigits()}"
}

/** 预览时把模板占位符换成自然示例数字，绝不把 `{ddlCount}` / `{count}` 裸露给用户。 */
internal fun renderFlowerQuotePreview(text: String): String = text
    .replace("{ddlCount}", FLOWER_PREVIEW_SAMPLE_COUNT)
    .replace("{count}", FLOWER_PREVIEW_SAMPLE_COUNT)
    .replace("{checkInAt}", FLOWER_PREVIEW_CHECKIN_SAMPLE)

private const val FLOWER_PREVIEW_SAMPLE_COUNT = "3"
private const val FLOWER_PREVIEW_CHECKIN_SAMPLE = "23:59"

private fun Int.twoDigits(): String = toString().padStart(2, '0')
