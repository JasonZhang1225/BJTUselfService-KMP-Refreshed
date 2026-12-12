package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Instant

/**
 * 方案 A：全员共享每日词库的默认只读地址。
 *
 * 正式 Worker 上线后只需要替换这一处；请求失败、未配置、超时或内容校验失败都会
 * 静默回退到本地缓存与内置词库，首页首帧从不等待它。
 */
internal const val FLOWER_QUOTES_REMOTE_URL =
    "https://flower-quotes-worker.zjgworkpsn.workers.dev/api/v1/quotes/latest"

/** 单句硬上限：超过即视为异常内容，不进入首页文案池。 */
internal const val FLOWER_QUOTE_MAX_CHARS = 24

/** 远端与 BYOK 共用的 7 桶 JSON 结构。 */
@Serializable
internal data class FlowerQuotePayload(
    val version: Int = 1,
    val date: String = "",
    val updatedAt: Long = 0L,
    val buckets: Map<String, List<String>> = emptyMap(),
)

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
 * 内置预设提示词：锁住 JSON 结构、7 个分桶、条数、字数与占位符。
 * 用户补充偏好只追加在后面，不能覆盖这些硬约束。
 */
internal val FLOWER_AI_SYSTEM_PROMPT: String = """
你是北京交通大学学生常用 App 的文案编辑。请只输出一个 JSON 对象，不要输出 Markdown 代码块、解释或前后缀文字。

输出格式必须严格为：
{"version":1,"date":"YYYY-MM-DD","updatedAt":0,"buckets":{"URGENT_DDL":["..."],"LATE_NIGHT":["..."],"FRIDAY_FINISHED":["..."],"FINISHED_HEAVY_DAY":["..."],"FINISHED_TODAY":["..."],"FREE_WEEKDAY":["..."],"FREE_WEEKEND":["..."]}}

要求：
1. 七个分桶键必须全部出现，顺序不限；每个桶生成 8–10 条中文短句。
2. 单句严格控制在 18 个汉字以内，宁短勿长；不要多余引号、序号、项目符号或换行。
3. 面向中国大学生日常：轻松、有画面感，可以吐槽，但不要鸡汤说教、不要低俗、不要政治或敏感内容。
4. URGENT_DDL 表示 48 小时内有多项作业待完成，用 {ddlCount} 指代数量，例如“还有 {ddlCount} 项，先别急着睡”。
5. FINISHED_HEAVY_DAY 表示今天课程很多且已全部结束，用 {count} 指代节数，例如“熬完 {count} 节，先奖励自己一口饭”。
6. 其它桶不要使用占位符；FREE_WEEKDAY 是工作日无课，FREE_WEEKEND 是周末无课，LATE_NIGHT 是 23 点后的深夜。
7. 每句必须是独立、可直接展示的完整短句；不要重复同一句。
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

/**
 * 客户端清洗：去空白/换行/包裹引号/序号，过滤空句、超长句和非法占位符。
 * 返回 null 表示整句丢弃，由调用方按桶回退。
 */
internal fun sanitizeFlowerQuoteLine(raw: String): String? {
    var text = raw.replace('\r', ' ').replace('\n', ' ').trim()
    if (text.isEmpty()) return null
    text = text.trim(
        ' ', '\t', '"', '\'', '“', '”', '‘', '’', '「', '」', '『', '』', '`', '。', '，', ',', '.',
    )
    text = text.replace(Regex("""^[-*•]\s*"""), "")
    text = text.replace(Regex("""^[\d一二三四五六七八九十]+[.、)．]\s*"""), "")
    text = text.replace(Regex("\\s+"), " ").trim()
    text = text.trim(
        '"', '\'', '“', '”', '‘', '’', '「', '」', '『', '』', '`',
    )
    if (text.isEmpty()) return null
    if (text.length > FLOWER_QUOTE_MAX_CHARS) return null
    if (text.contains("```")) return null
    if (text.none { it.isLetterOrDigit() }) return null
    val withoutValidPlaceholders = text.replace("{count}", "").replace("{ddlCount}", "")
    if ('{' in withoutValidPlaceholders || '}' in withoutValidPlaceholders) return null
    return text
}

/** 把远端/BYOK 的原始分桶过滤成首页可用的 7 桶。只保留非空桶。 */
internal fun sanitizeFlowerQuoteBuckets(raw: Map<String, List<String>>): Map<HomeIdleBucket, List<String>> {
    val result = mutableMapOf<HomeIdleBucket, List<String>>()
    HomeIdleBucket.entries.forEach { bucket ->
        val entries = raw.entries.firstOrNull { it.key.equals(bucket.name, ignoreCase = true) }?.value.orEmpty()
        val cleaned = entries.mapNotNull(::sanitizeFlowerQuoteLine).distinct().take(30)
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

/** 解析 LLM / 远端返回；非法 JSON、版本异常或结构不符都返回 null。 */
internal fun parseFlowerQuotePayload(text: String): FlowerQuotePayload? {
    val jsonText = extractJsonObject(text) ?: return null
    val payload = runCatching {
        flowerQuoteJson.decodeFromString<FlowerQuotePayload>(jsonText)
    }.getOrNull() ?: return null
    if (payload.version != 1) return null
    return payload
}

internal fun flowerQuoteBuckets(payload: FlowerQuotePayload): Map<HomeIdleBucket, List<String>> =
    sanitizeFlowerQuoteBuckets(payload.buckets)

/** 三级优先级：自定义 AI → 远端共享词库 → 内置词库；按单个桶独立回退。 */
internal fun resolveFlowerQuotePools(
    customAiActive: Boolean,
    custom: Map<HomeIdleBucket, List<String>>,
    remote: Map<HomeIdleBucket, List<String>>,
    builtin: Map<HomeIdleBucket, List<String>> = HomeIdleQuotePools.all(),
): Map<HomeIdleBucket, List<String>> = HomeIdleBucket.entries.associateWith { bucket ->
    when {
        customAiActive && !custom[bucket].isNullOrEmpty() -> custom.getValue(bucket)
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
    fun Int.twoDigits(): String = toString().padStart(2, '0')
    return "${dateTime.year}-${(dateTime.month.ordinal + 1).twoDigits()}-${dateTime.day.twoDigits()} " +
        "${dateTime.hour.twoDigits()}:${dateTime.minute.twoDigits()}"
}
