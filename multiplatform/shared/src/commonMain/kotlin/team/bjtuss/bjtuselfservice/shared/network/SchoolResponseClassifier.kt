package team.bjtuss.bjtuselfservice.shared.network

import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.Url
import team.bjtuss.bjtuselfservice.shared.logging.AppLog

/**
 * 统一的学校 HTTP 响应/异常失败分类，避免把限流、WAF 拦截、跳回登录页、
 * 超时与真正断网一律吞成通用 `network`。
 */
enum class SchoolHttpFailureKind {
    /** 真正断网、DNS/连接拒绝、TLS 握手失败或其他非特定服务端错误。 */
    NETWORK,

    /** 连接、读取或整请求超时。 */
    TIMEOUT,

    /** HTTP 429 / 503 限流，或响应体明确提示频率过快/触发限流。 */
    RATE_LIMITED,

    /** HTTP 403（非登录页）或明确 WAF/安全拦截页。 */
    ACCESS_BLOCKED,

    /** HTTP 401、重定向至登录页、响应体含登录表单或会话失效提示。 */
    SESSION_EXPIRED,

    /** HTTP 2xx 但业务 HTML/JSON 解析失败。 */
    MALFORMED_RESPONSE,
}

/** 根据异常链区分超时与普通网络错误（不读取或输出任何敏感载荷）。 */
fun Throwable.classifyNetworkFailure(): SchoolHttpFailureKind {
    var current: Throwable? = this
    var depth = 0
    while (current != null && depth < 6) {
        if (
            current is HttpRequestTimeoutException ||
            current is ConnectTimeoutException ||
            current is SocketTimeoutException
        ) {
            return SchoolHttpFailureKind.TIMEOUT
        }
        val simpleName = current::class.simpleName.orEmpty()
        if ("Timeout" in simpleName) return SchoolHttpFailureKind.TIMEOUT
        val msg = current.message.orEmpty()
        if (
            msg.contains("timed out", ignoreCase = true) ||
            msg.contains("timeout", ignoreCase = true)
        ) {
            return SchoolHttpFailureKind.TIMEOUT
        }
        current = current.cause
        depth += 1
    }
    return SchoolHttpFailureKind.NETWORK
}

/** 响应 URL 或正文是否明确表现为跳回登录页 / 会话过期（不含纯 403 WAF 拦截）。 */
fun SchoolHttpResponse.looksLikeLoginOrSessionExpiredBodyOrUrl(): Boolean {
    if (statusCode == 401) return true
    val url = finalUrl.lowercase()
    if (
        url.contains("/auth/login") ||
        url.contains("/login/") ||
        url.contains("/timeout.jsp") ||
        url.contains("cas.bjtu.edu.cn/auth/") ||
        url.contains("sso.bjtu.edu.cn/o/authorize") ||
        url.contains("sso.bjtu.edu.cn/sso/")
    ) {
        return true
    }

    val bodyText = bodyText()
    val start = bodyText.indexOfFirst { !it.isWhitespace() }
    if (start < 0) return false
    if (SESSION_EXPIRED_KEYWORDS.any { bodyText.contains(it, ignoreCase = true) }) {
        return true
    }
    // 智慧教学平台老页面（如 /ve/Timeout.jsp）使用 GBK 编码返回「会话结束」，UTF-8 解码会变成乱码。
    if (
        body.size <= MAX_CLASSIFIER_SCAN_BYTES &&
        header("Content-Type")?.contains("gb", ignoreCase = true) == true
    ) {
        val gbkText = bodyTextGbk()
        if (SESSION_EXPIRED_KEYWORDS.any { gbkText.contains(it, ignoreCase = true) }) {
            return true
        }
    }

    val looksLikeHtml = bodyText.startsWith("<!doctype html", start, ignoreCase = true) ||
        bodyText.startsWith("<html", start, ignoreCase = true) ||
        bodyText.contains("<form", ignoreCase = true)
    val hasCredentialField = CREDENTIAL_FIELD_MARKERS.any { bodyText.contains(it, ignoreCase = true) }
    return looksLikeHtml && hasCredentialField
}

/** 是否表现为限流 / 频控（HTTP 429 / 503 或明确频控文案）。 */
fun SchoolHttpResponse.looksLikeRateLimited(): Boolean {
    if (statusCode == HTTP_TOO_MANY_REQUESTS || statusCode == HTTP_SERVICE_UNAVAILABLE) return true
    if (body.isEmpty() || body.size > MAX_CLASSIFIER_SCAN_BYTES) return false
    val text = bodyText()
    return RATE_LIMIT_KEYWORDS.any { text.contains(it, ignoreCase = true) }
}

/** 是否表现为 HTTP 403 或 WAF/安全网关拦截（非登录页）。 */
fun SchoolHttpResponse.looksLikeAccessBlocked(): Boolean {
    if (statusCode == HTTP_FORBIDDEN && !looksLikeLoginOrSessionExpiredBodyOrUrl()) return true
    if (body.isEmpty() || body.size > MAX_CLASSIFIER_SCAN_BYTES) return false
    val text = bodyText()
    val start = text.indexOfFirst { !it.isWhitespace() }
    if (start < 0) return false
    val looksLikeHtml = text.startsWith("<!doctype html", start, ignoreCase = true) ||
        text.startsWith("<html", start, ignoreCase = true) ||
        text.startsWith("<title", start, ignoreCase = true) ||
        text.startsWith("<center", start, ignoreCase = true)
    if (!looksLikeHtml && statusCode in 200..299) return false
    return WAF_BLOCK_KEYWORDS.any { text.contains(it, ignoreCase = true) }
}

/**
 * 统一判定响应是否属于非正常业务响应。返回 `null` 表示 HTTP 2xx 且未命中
 * 会话过期、限流或 WAF 拦截，可交给业务 HTML/JSON 解析器。
 *
 * 关键：先判 401/403/429/503 与登录跳转，再兜底其他非 2xx 为 NETWORK，
 * 避免 401/403/429/503 被 `statusCode !in 200..299` 提前吞成通用 NETWORK。
 */
fun SchoolHttpResponse.classifyFailure(
    expectedOriginPrefix: String? = null,
    treat3xxAsSessionExpired: Boolean = false,
): SchoolHttpFailureKind? {
    if (treat3xxAsSessionExpired && statusCode in 300..399) {
        return SchoolHttpFailureKind.SESSION_EXPIRED
    }
    if (statusCode == HTTP_UNAUTHORIZED) {
        return SchoolHttpFailureKind.SESSION_EXPIRED
    }
    if (statusCode == HTTP_TOO_MANY_REQUESTS || statusCode == HTTP_SERVICE_UNAVAILABLE) {
        return SchoolHttpFailureKind.RATE_LIMITED
    }
    if (statusCode == HTTP_FORBIDDEN) {
        return if (looksLikeLoginOrSessionExpiredBodyOrUrl()) {
            SchoolHttpFailureKind.SESSION_EXPIRED
        } else {
            SchoolHttpFailureKind.ACCESS_BLOCKED
        }
    }
    if (statusCode !in 200..299) {
        if (looksLikeLoginOrSessionExpiredBodyOrUrl()) return SchoolHttpFailureKind.SESSION_EXPIRED
        if (looksLikeRateLimited()) return SchoolHttpFailureKind.RATE_LIMITED
        return SchoolHttpFailureKind.NETWORK
    }
    if (looksLikeLoginOrSessionExpiredBodyOrUrl()) {
        return SchoolHttpFailureKind.SESSION_EXPIRED
    }
    if (expectedOriginPrefix != null && !finalUrl.startsWith(expectedOriginPrefix)) {
        return SchoolHttpFailureKind.SESSION_EXPIRED
    }
    if (looksLikeRateLimited()) {
        return SchoolHttpFailureKind.RATE_LIMITED
    }
    if (looksLikeAccessBlocked()) {
        return SchoolHttpFailureKind.ACCESS_BLOCKED
    }
    return null
}

/**
 * 输出脱敏诊断日志：仅记录模块、去 query 的 host+path、状态码、分类与字节数/异常类名；
 * 绝不记录 Cookie、Token、密码、查询参数、学号或响应正文。
 */
internal fun logClassifiedFailure(
    tag: String,
    requestUrl: String,
    response: SchoolHttpResponse?,
    kind: SchoolHttpFailureKind,
    cause: Throwable? = null,
) {
    val reqPath = safeEndpointLabel(requestUrl)
    val detail = if (response != null) {
        val finalPath = safeEndpointLabel(response.finalUrl)
        val contentType = response.header("Content-Type")?.substringBefore(';')?.trim()?.take(48).orEmpty()
        "status=${response.statusCode} final=$finalPath bytes=${response.body.size} ct=$contentType"
    } else {
        val causeClass = cause?.let { it.cause?.let { inner -> "${it::class.simpleName}/${inner::class.simpleName}" } ?: it::class.simpleName }
            ?: "unknown"
        "cause=$causeClass"
    }
    AppLog.d("SchoolSync", "[$tag] kind=$kind url=$reqPath $detail")
}

internal fun safeEndpointLabel(url: String): String = runCatching {
    val parsed = Url(url)
    val portPart = if (
        (parsed.protocol.name == "https" && parsed.port == 443) ||
        (parsed.protocol.name == "http" && parsed.port == 80)
    ) {
        ""
    } else {
        ":${parsed.port}"
    }
    "${parsed.protocol.name}://${parsed.host}$portPart${parsed.encodedPath}"
}.getOrElse { url.substringBefore('?').substringBefore('#') }

private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_FORBIDDEN = 403
internal const val HTTP_TOO_MANY_REQUESTS = 429
internal const val HTTP_BAD_GATEWAY = 502
internal const val HTTP_GATEWAY_TIMEOUT = 504
private const val MAX_CLASSIFIER_SCAN_BYTES = 16 * 1024

private val SESSION_EXPIRED_KEYWORDS = listOf(
    "会话失效",
    "会话结束",
    "登录失效",
    "登录超时",
    "未登录",
    "请重新登录",
    "session expired",
    "session timeout",
    "not logged in",
)

private val CREDENTIAL_FIELD_MARKERS = listOf(
    "type=\"password\"",
    "type='password'",
    "name=\"password\"",
    "name='password'",
    "id=\"id_captcha",
    "name=\"loginname\"",
)

private val RATE_LIMIT_KEYWORDS = listOf(
    "访问过于频繁",
    "请求过于频繁",
    "操作过于频繁",
    "请求次数过多",
    "频率过高",
    "系统繁忙，请稍后再试",
    "too many requests",
    "rate limit",
)

private val WAF_BLOCK_KEYWORDS = listOf(
    "403 forbidden",
    "access denied",
    "安全拦截",
    "请求被拦截",
    "防火墙拦截",
    "web应用防火墙",
    "waf拦截",
    "禁止访问",
)
