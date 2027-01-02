package team.bjtuss.bjtuselfservice.shared.network

import com.fleeksoft.ksoup.Ksoup
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.takeFrom
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.auth.ParseResult
import team.bjtuss.bjtuselfservice.shared.auth.SsoSm2
import team.bjtuss.bjtuselfservice.shared.auth.parseSsoLoginPage
import team.bjtuss.bjtuselfservice.shared.auth.secureRandomBytes
import team.bjtuss.bjtuselfservice.shared.logging.AppLog

/**
 * 北交大官方 Wengine WebVPN（`https://webvpn.bjtu.edu.cn`）受限适配。
 *
 * 安全边界：
 * - 仅用于校园网不可达时回退访问物理实验（`wlsy.bjtu.edu.cn`）、演示实验（`physpace.bjtu.edu.cn:8089/phydemo/`）
 *   和物理在线（`phyvlab.bjtu.edu.cn`）；不提供通用代理能力，也不接受任意目标域名。
 * - 使用独立内存 Cookie 罐（`KtorSchoolHttpTransport.webVpnClient`），不与 MIS/教务 Cookie 混合，也不持久化票据。
 * - 仅在无凭据 GET 探测发生网络/超时失败时触发回退；密码 POST 与作业写操作绝不跨通道重放。
 * - 物理在线 `/pluginfile.php/` 附件响应原样透传字节，不做正文重写。
 */
internal object CampusWebVpn {
    const val HOST = "webvpn.bjtu.edu.cn"
    const val ORIGIN = "https://$HOST"

    private const val SSO_ENC_HOST = "77726476706e69737468656265737421e3e44ed2253a7c45300d8db9d6562d"
    private const val SELF_ENC_HOST = "77726476706e69737468656265737421e7f2438a373e2652741c9ce29d51367b9231"
    private const val PHYSICS_LAB_ENC_HOST = "77726476706e69737468656265737421e7fb5285693262446b468ca88d1b203b"
    private const val PHYSICS_DEMO_ENC_HOST = "77726476706e69737468656265737421e0ff588f37316b55300a83b88d1b26311046ac77"
    private const val PHYVLAB_ENC_HOST = "77726476706e69737468656265737421e0ff588a2b316a1e7c029db9d6502720e8e4db"

    const val WEBVPN_SSO_PATH = "/https/$SSO_ENC_HOST"
    const val WEBVPN_SELF_PATH = "/https/$SELF_ENC_HOST"
    const val PHYSICS_LAB_PATH = "/http/$PHYSICS_LAB_ENC_HOST"
    const val PHYSICS_DEMO_PATH = "/https-8089/$PHYSICS_DEMO_ENC_HOST"
    const val PHYVLAB_PATH = "/https/$PHYVLAB_ENC_HOST"

    const val LOGIN_URL = "$ORIGIN/login"
    const val SET_FINGERPRINT_URL = "$ORIGIN/set-fingerprint"
    const val SSO_LOGIN_URL = "$ORIGIN$WEBVPN_SSO_PATH/sso/login"
    const val SELF_LOGIN_URL = "$ORIGIN$WEBVPN_SELF_PATH/login"

    private const val PHYSICS_LAB_CANONICAL = "http://wlsy.bjtu.edu.cn"
    private const val PHYSICS_DEMO_CANONICAL = "https://physpace.bjtu.edu.cn:8089"
    private const val PHYVLAB_CANONICAL = SchoolEndpoints.PHYVLAB_ORIGIN

    private const val PORTAL_MARKER = "资源访问控制系统"

    private data class Mapping(
        val canonicalOrigin: String,
        val canonicalProtocol: String,
        val canonicalHost: String,
        val canonicalPort: Int,
        val webVpnPathPrefix: String,
        val requiredPathPrefix: String? = null,
    ) {
        val webVpnOriginPrefix: String = "$ORIGIN$webVpnPathPrefix"
        val escapedWebVpnOrigin: String = webVpnOriginPrefix.replace("/", "\\/")
        val escapedWebVpnPath: String = webVpnPathPrefix.replace("/", "\\/")
    }

    private val physicsMappings = listOf(
        Mapping(
            canonicalOrigin = PHYSICS_LAB_CANONICAL,
            canonicalProtocol = "http",
            canonicalHost = "wlsy.bjtu.edu.cn",
            canonicalPort = 80,
            webVpnPathPrefix = PHYSICS_LAB_PATH,
        ),
        Mapping(
            canonicalOrigin = PHYSICS_DEMO_CANONICAL,
            canonicalProtocol = "https",
            canonicalHost = "physpace.bjtu.edu.cn",
            canonicalPort = 8089,
            webVpnPathPrefix = PHYSICS_DEMO_PATH,
            requiredPathPrefix = "/phydemo/",
        ),
        Mapping(
            canonicalOrigin = PHYVLAB_CANONICAL,
            canonicalProtocol = "https",
            canonicalHost = "phyvlab.bjtu.edu.cn",
            canonicalPort = 443,
            webVpnPathPrefix = PHYVLAB_PATH,
        ),
    )

    private val mappingRewriteRegexes = physicsMappings.map { mapping ->
        val abs = Regex(Regex.escape(mapping.webVpnOriginPrefix) + """(?=[/"'\\?#\s)]|$)""")
        val absEscaped = Regex(Regex.escape(mapping.escapedWebVpnOrigin) + """(?=\\/|["'?#\s)]|$)""")
        val rel = Regex("""([="'(\s,])""" + Regex.escape(mapping.webVpnPathPrefix) + """(?=[/"'\\?#\s)]|$)""")
        val relEscaped = Regex("""([="'(\s,])""" + Regex.escape(mapping.escapedWebVpnPath) + """(?=\\/|["'?#\s)]|$)""")
        RewriteRule(mapping, abs, absEscaped, rel, relEscaped)
    }

    private data class RewriteRule(
        val mapping: Mapping,
        val abs: Regex,
        val absEscaped: Regex,
        val rel: Regex,
        val relEscaped: Regex,
    )

    private val allowedAuthPaths = setOf(
        "/",
        "/login",
        "/fingerprint",
        "/set-fingerprint",
        "$WEBVPN_SELF_PATH/login",
        "$WEBVPN_SSO_PATH/sso/login",
    )

    /** 仅接受三个物理站点的精确规范地址，其余一律返回 null。 */
    fun toWebVpnUrl(canonicalUrl: String): String? {
        if (canonicalUrl.isBlank() || '\\' in canonicalUrl || canonicalUrl.any(Char::isISOControl)) return null
        val parsed = runCatching { Url(canonicalUrl) }.getOrNull() ?: return null
        if (parsed.user != null || parsed.password != null) return null
        val path = parsed.encodedPath.ifEmpty { "/" }
        if (hasPathTraversal(path)) return null
        val mapping = physicsMappings.firstOrNull { m ->
            parsed.protocol.name == m.canonicalProtocol &&
                parsed.host.equals(m.canonicalHost, ignoreCase = true) &&
                parsed.port == m.canonicalPort &&
                (m.requiredPathPrefix == null || path.startsWith(m.requiredPathPrefix))
        } ?: return null
        val query = parsed.encodedQuery.takeIf { it.isNotEmpty() }?.let { "?$it" }.orEmpty()
        val fragment = parsed.encodedFragment.takeIf { it.isNotEmpty() }?.let { "#$it" }.orEmpty()
        return "${mapping.webVpnOriginPrefix}$path$query$fragment"
    }

    /** 将 WebVPN 绝对或根相对路径还原为精确规范物理站点 URL；非白名单地址返回 null。 */
    fun fromWebVpnUrl(webVpnUrl: String): String? {
        val raw = webVpnUrl.trim()
        if (raw.isBlank() || '\\' in raw || raw.any(Char::isISOControl)) return null
        val full = when {
            raw.startsWith("$ORIGIN/") -> raw
            raw.startsWith("/") && !raw.startsWith("//") -> "$ORIGIN$raw"
            else -> return null
        }
        val parsed = runCatching { Url(full) }.getOrNull() ?: return null
        if (parsed.protocol.name != "https" || !parsed.host.equals(HOST, ignoreCase = true)) return null
        if (parsed.port != 443 && parsed.port != 0) return null
        if (parsed.user != null || parsed.password != null) return null
        val fullPath = parsed.encodedPath
        for (mapping in physicsMappings) {
            if (fullPath == mapping.webVpnPathPrefix || fullPath.startsWith("${mapping.webVpnPathPrefix}/")) {
                val innerPath = fullPath.removePrefix(mapping.webVpnPathPrefix).ifEmpty { "/" }
                if (hasPathTraversal(innerPath)) return null
                if (mapping.requiredPathPrefix != null && !innerPath.startsWith(mapping.requiredPathPrefix)) return null
                val query = parsed.encodedQuery.takeIf { it.isNotEmpty() }?.let { "?$it" }.orEmpty()
                val fragment = parsed.encodedFragment.takeIf { it.isNotEmpty() }?.let { "#$it" }.orEmpty()
                return "${mapping.canonicalOrigin}$innerPath$query$fragment"
            }
        }
        return null
    }

    /** [KtorSchoolHttpTransport] 专用硬白名单：阻止任何非预期路径或方法走 WebVPN 客户端。 */
    fun isAllowedWebVpnRequest(request: SchoolHttpRequest): Boolean {
        val raw = request.url
        if (raw.isBlank() || '\\' in raw || raw.any(Char::isISOControl)) return false
        val parsed = runCatching { Url(raw) }.getOrNull() ?: return false
        if (parsed.protocol.name != "https" || !parsed.host.equals(HOST, ignoreCase = true)) return false
        if (parsed.port != 443 && parsed.port != 0) return false
        if (parsed.user != null || parsed.password != null) return false
        val path = parsed.encodedPath.ifEmpty { "/" }
        if (hasPathTraversal(path)) return false
        return when (path) {
            "/", "/login", "/fingerprint", "/set-fingerprint", "$WEBVPN_SELF_PATH/login" ->
                request.method == SchoolHttpMethod.GET
            "$WEBVPN_SSO_PATH/sso/login" -> true
            "$PHYSICS_LAB_PATH/" -> true
            "$PHYSICS_LAB_PATH/Student/Teach/Course/CourseResult.aspx" ->
                request.method == SchoolHttpMethod.GET
            "$PHYSICS_DEMO_PATH/phydemo/login" -> true
            "$PHYSICS_DEMO_PATH/phydemo/appointment/" ->
                request.method == SchoolHttpMethod.GET
            else -> path.startsWith("$PHYVLAB_PATH/")
        }
    }

    fun isWebVpnAuthRedirect(url: String): Boolean {
        val parsed = runCatching { Url(url) }.getOrNull() ?: return false
        if (!parsed.host.equals(HOST, ignoreCase = true)) return false
        val path = parsed.encodedPath.ifEmpty { "/" }
        return path == "/login" || path == "/fingerprint" || path == "/set-fingerprint" ||
            path == "$WEBVPN_SSO_PATH/sso/login"
    }

    /** 兼容绝对地址与网关相对 Location（例如 `/login`），用于识别 WebVPN 票据过期跳转。 */
    fun isWebVpnAuthRedirectLocation(location: String, base: String = ORIGIN): Boolean {
        val raw = location.trim()
        if (raw.isEmpty()) return false
        if (isWebVpnAuthRedirect(raw)) return true
        val resolved = resolveAuthTarget(base, raw) ?: return false
        return isWebVpnAuthRedirect(resolved)
    }

    fun isPortalAuthenticatedPage(response: SchoolHttpResponse): Boolean {
        if (response.statusCode !in 200..299) return false
        val parsed = runCatching { Url(response.finalUrl) }.getOrNull() ?: return false
        if (parsed.protocol.name != "https" || !parsed.host.equals(HOST, ignoreCase = true)) return false
        val path = parsed.encodedPath.ifEmpty { "/" }
        if (path != "/") return false
        val body = response.bodyText()
        return PORTAL_MARKER in body && !body.contains("id=\"loginForm\"", ignoreCase = true)
    }

    fun rewriteOutgoingHeaders(headers: Map<String, String>): Map<String, String> =
        buildMap {
            headers.forEach { (name, value) ->
                when {
                    name.equals("Origin", ignoreCase = true) -> {
                        val trimmed = value.trim().trimEnd('/')
                        if (trimmed == ORIGIN ||
                            trimmed == SchoolEndpoints.SSO_ORIGIN ||
                            physicsMappings.any { trimmed == it.canonicalOrigin }
                        ) {
                            put(name, ORIGIN)
                        }
                    }
                    name.equals("Referer", ignoreCase = true) -> {
                        val mapped = toWebVpnUrl(value)
                        when {
                            mapped != null -> put(name, mapped)
                            value.startsWith("$ORIGIN/") || value == ORIGIN -> put(name, value)
                        }
                    }
                    else -> put(name, value)
                }
            }
        }

    fun rewriteResponse(
        requestUrl: String,
        response: SchoolHttpResponse,
        skipBodyRewrite: Boolean = false,
    ): SchoolHttpResponse {
        val mappedFinalUrl = fromWebVpnUrl(response.finalUrl) ?: response.finalUrl
        val mappedHeaders = response.headers.mapValues { (key, values) ->
            if (key.equals("Location", ignoreCase = true)) {
                values.map { raw -> fromWebVpnUrl(raw) ?: raw }
            } else {
                values
            }
        }
        val shouldRewriteBody = !skipBodyRewrite &&
            response.body.isNotEmpty() &&
            !requestUrl.substringBefore('?').contains("/pluginfile.php/") &&
            isRewritableContentType(response.header("Content-Type"))
        val mappedBody = if (shouldRewriteBody) {
            val original = response.bodyText()
            val rewritten = rewriteHtmlUrls(original)
            if (rewritten === original) response.body else rewritten.encodeToByteArray()
        } else {
            response.body
        }
        return response.copy(
            finalUrl = mappedFinalUrl,
            headers = mappedHeaders,
            body = mappedBody,
        )
    }

    internal fun rewriteHtmlUrls(text: String): String {
        if (text.isEmpty() || !text.contains("77726476706e69737468656265737421")) return text
        var current = text
        for (rule in mappingRewriteRegexes) {
            val canonical = rule.mapping.canonicalOrigin
            val escapedCanonical = canonical.replace("/", "\\/")
            current = rule.abs.replace(current) { canonical }
            current = rule.absEscaped.replace(current) { escapedCanonical }
            current = rule.rel.replace(current) { match -> match.groupValues[1] + canonical }
            current = rule.relEscaped.replace(current) { match -> match.groupValues[1] + escapedCanonical }
        }
        return current
    }

    internal fun resolveAuthTarget(base: String, location: String): String? {
        if (location.any(Char::isISOControl) || '#' in location) return null
        val target = runCatching {
            URLBuilder(Url(base)).apply { parameters.clear() }.takeFrom(location).build()
        }.getOrNull() ?: return null
        if (target.protocol.name != "https" || !target.host.equals(HOST, ignoreCase = true)) return null
        if (target.port != 443 && target.port != 0) return null
        if (target.user != null || target.password != null) return null
        val path = target.encodedPath.ifEmpty { "/" }
        if (hasPathTraversal(path) || path !in allowedAuthPaths) return null
        return target.toString()
    }

    internal fun looksLikeMfaChallenge(html: String): Boolean {
        val doc = Ksoup.parse(html)
        val hasVisibleOtpInput = doc.select("input[name]").any { input ->
            val type = input.attr("type").lowercase()
            if (type == "hidden") return@any false
            val name = input.attr("name").lowercase()
            val placeholder = input.attr("placeholder")
            name in setOf("tokencode", "smscode", "otp", "mfacode", "dynamiccode", "sms") ||
                "短信" in placeholder || "动态口令" in placeholder || "动态码" in placeholder
        }
        if (hasVisibleOtpInput) return true
        val visibleText = doc.body().text()
        return MFA_MARKERS.any { it in visibleText }
    }

    internal fun hasPathTraversal(encodedPath: String): Boolean {
        val lower = encodedPath.lowercase()
        if ("%2e" in lower || "%5c" in lower || "%2f" in lower || '\u0000' in encodedPath) return true
        return encodedPath.split('/').any { it == ".." || it == "." }
    }

    private fun isRewritableContentType(contentType: String?): Boolean {
        val ct = contentType?.lowercase()?.trim().orEmpty()
        if (ct.isEmpty()) return true
        return "html" in ct || "xml" in ct || "json" in ct || "javascript" in ct
    }

    private val MFA_MARKERS = listOf("短信验证码", "动态口令", "二次认证", "双因素认证")
}

internal enum class CampusWebVpnService {
    PHYSICS_LAB,
    PHYSICS_DEMO,
    PHYVLAB,
}

internal enum class CampusWebVpnRoute {
    DIRECT,
    WEBVPN,
}

internal enum class CampusWebVpnFailure {
    NETWORK,
    CREDENTIALS_MISSING,
    CREDENTIALS_REJECTED,
    CAPTCHA_REQUIRED,
    MFA_REQUIRED,
    SERVICE_ERROR,
    ;

    val userMessage: String
        get() = when (this) {
            NETWORK -> "无法连接校园网及 WebVPN，请检查网络后重试。"
            CREDENTIALS_MISSING -> "校园网不可达；请重新登录主账号后再通过 WebVPN 访问。"
            CREDENTIALS_REJECTED -> "校园网不可达；WebVPN 统一身份认证被拒绝，请检查主账号密码。"
            CAPTCHA_REQUIRED -> "校园网不可达；WebVPN 需要验证码，请连接校园网后重试。"
            MFA_REQUIRED -> "校园网不可达；WebVPN 需要短信或二次验证，暂不支持自动登录。"
            SERVICE_ERROR -> "校园网不可达；WebVPN 登录服务暂时异常，请稍后重试。"
        }
}

internal sealed interface CampusWebVpnAuthResult {
    data object Ready : CampusWebVpnAuthResult
    data class Failed(val reason: CampusWebVpnFailure) : CampusWebVpnAuthResult
}

internal fun Throwable.isCampusConnectivityFailure(): Boolean {
    if (this is TimeoutCancellationException || this is SchoolNetworkException) return true
    if (this is CancellationException) return false
    var current: Throwable? = this
    var depth = 0
    while (current != null && depth < 6) {
        if (current is SchoolNetworkException || current is TimeoutCancellationException) return true
        val name = current::class.simpleName.orEmpty()
        if ("Timeout" in name || "ConnectException" in name || "UnknownHost" in name) return true
        current = current.cause
        depth++
    }
    return false
}

/**
 * 账号作用域的 WebVPN 内存会话与选路器。
 *
 * - 三个物理系统并发刷新时共用同一轮在途认证（`inFlightAuth`），只发起一次 WebVPN 统一身份认证；
 *   同一轮等待者共享成功或瞬时失败结果，避免 503 等失败后排队调用重放密码 POST，后续新一轮操作仍可重试。
 * - 直连失败仅在短窗口（默认 60 秒）内跳过重复直连等待；任一直连成功立即清除。
 * - 若 WebVPN 拒绝凭据或要求验证码/短信二次验证，对同一份凭据锁存失败，避免连续轰炸 SSO。
 */
internal class CampusWebVpnSession(
    private val transport: SchoolHttpTransport,
    private val credentialsProvider: () -> Credentials?,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    val directProbeTimeoutMillis: Long = DEFAULT_DIRECT_PROBE_TIMEOUT_MS,
    private val campusUnreachableCacheMillis: Long = DEFAULT_CAMPUS_UNREACHABLE_CACHE_MS,
    private val fingerprintProvider: () -> String = ::randomFingerprintHex,
) {
    private val stateMutex = Mutex()
    private var inFlightAuth: CompletableDeferred<CampusWebVpnAuthResult>? = null

    @Volatile
    private var activeWebVpnTransport: SchoolHttpTransport = transport

    @Volatile
    private var ownedAdoptedTransport: SchoolHttpTransport? = null

    @Volatile
    private var campusUnreachableUntilMillis: Long = 0L

    @Volatile
    private var authenticated: Boolean = false

    @Volatile
    var sessionGeneration: Long = 0L
        private set

    @Volatile
    private var latchedFailure: Pair<Credentials, CampusWebVpnFailure>? = null

    @Volatile
    var phyVlabRoute: CampusWebVpnRoute = CampusWebVpnRoute.DIRECT
        private set

    fun isCampusLikelyUnreachable(): Boolean = nowMillis() < campusUnreachableUntilMillis

    fun markCampusReachable() {
        campusUnreachableUntilMillis = 0L
    }

    fun markCampusUnreachable() {
        campusUnreachableUntilMillis = nowMillis() + campusUnreachableCacheMillis
    }

    fun setPhyVlabRoute(route: CampusWebVpnRoute) {
        phyVlabRoute = route
    }

    fun existingLatchedFailure(): CampusWebVpnFailure? {
        val credentials = credentialsProvider()?.takeIf(Credentials::isValid) ?: return null
        return latchedFailure?.takeIf { it.first == credentials }?.second
    }

    fun adoptLatchedFailureFrom(other: CampusWebVpnSession) {
        val otherLatched = other.latchedFailure ?: return
        val current = credentialsProvider()?.takeIf(Credentials::isValid) ?: return
        if (otherLatched.first == current) {
            latchedFailure = otherLatched
        }
    }

    fun createIsolatedSession(isolatedTransport: SchoolHttpTransport): CampusWebVpnSession {
        val snapshot = credentialsProvider()?.takeIf(Credentials::isValid)
        return CampusWebVpnSession(
            transport = isolatedTransport,
            credentialsProvider = { snapshot },
            nowMillis = nowMillis,
            directProbeTimeoutMillis = directProbeTimeoutMillis,
            campusUnreachableCacheMillis = campusUnreachableCacheMillis,
            fingerprintProvider = fingerprintProvider,
        )
    }

    fun clear() {
        val toClose: SchoolHttpTransport?
        campusUnreachableUntilMillis = 0L
        authenticated = false
        sessionGeneration += 1L
        latchedFailure = null
        phyVlabRoute = CampusWebVpnRoute.DIRECT
        toClose = ownedAdoptedTransport
        ownedAdoptedTransport = null
        activeWebVpnTransport = transport
        toClose?.close()
    }

    /** 接管手动验证成功的独立 WebVPN 传输与票据会话，返回新代次；旧接管传输随即关闭。 */
    suspend fun adoptAuthenticatedTransport(newTransport: SchoolHttpTransport): Long {
        val previousOwned: SchoolHttpTransport?
        val newGeneration: Long
        stateMutex.withLock {
            previousOwned = ownedAdoptedTransport
            activeWebVpnTransport = newTransport
            ownedAdoptedTransport = newTransport
            authenticated = true
            sessionGeneration += 1L
            newGeneration = sessionGeneration
            latchedFailure = null
            phyVlabRoute = CampusWebVpnRoute.WEBVPN
        }
        if (previousOwned != null && previousOwned !== newTransport) {
            previousOwned.close()
        }
        return newGeneration
    }

    private suspend fun invalidateAuthenticatedState(): Long = stateMutex.withLock {
        if (authenticated) {
            authenticated = false
        }
        sessionGeneration += 1L
        sessionGeneration
    }

    private suspend fun invalidateIfGenerationMatches(expectedGeneration: Long): Boolean = stateMutex.withLock {
        if (sessionGeneration != expectedGeneration) return@withLock false
        authenticated = false
        sessionGeneration += 1L
        true
    }

    suspend fun requestViaWebVpn(
        request: SchoolHttpRequest,
        skipBodyRewrite: Boolean = false,
    ): SchoolHttpResponse {
        val mappedUrl = CampusWebVpn.toWebVpnUrl(request.url)
            ?: throw SchoolNetworkException("Unsupported WebVPN target")
        val mappedRequest = request.copy(
            url = mappedUrl,
            headers = CampusWebVpn.rewriteOutgoingHeaders(request.headers),
        )
        val (requestTransport, requestGeneration) = stateMutex.withLock {
            activeWebVpnTransport to sessionGeneration
        }
        val response = requestTransport.executeWithoutRedirects(mappedRequest)
        val authRedirectTarget = if (response.statusCode in 300..399) {
            val location = response.header("Location").orEmpty()
            if (location.isNotBlank()) {
                CampusWebVpn.resolveAuthTarget(response.finalUrl, location)
                    ?.takeIf(CampusWebVpn::isWebVpnAuthRedirect)
            } else {
                null
            }
        } else {
            null
        }
        if (authRedirectTarget != null) {
            // 仅当代次仍与发起时一致才失效，防止迟到的旧请求响应把新接管的 WebVPN 会话冲掉。
            if (invalidateIfGenerationMatches(requestGeneration)) {
                AppLog.d("CampusWebVpn", "session expired during request, auth redirect received")
            }
        }
        val rewritten = parseOffMain {
            CampusWebVpn.rewriteResponse(request.url, response, skipBodyRewrite = skipBodyRewrite)
        }
        if (authRedirectTarget == null) return rewritten
        val normalizedHeaders = rewritten.headers.mapValues { (key, values) ->
            if (key.equals("Location", ignoreCase = true)) {
                values.map { raw ->
                    if (CampusWebVpn.isWebVpnAuthRedirect(raw)) raw else authRedirectTarget
                }
            } else {
                values
            }
        }
        return rewritten.copy(headers = normalizedHeaders)
    }

    suspend fun ensureAuthenticated(): CampusWebVpnAuthResult {
        val existing: CompletableDeferred<CampusWebVpnAuthResult>?
        val mine: CompletableDeferred<CampusWebVpnAuthResult>?
        stateMutex.withLock {
            val current = inFlightAuth
            if (current != null) {
                existing = current
                mine = null
            } else {
                val created = CompletableDeferred<CampusWebVpnAuthResult>()
                inFlightAuth = created
                existing = null
                mine = created
            }
        }
        if (existing != null) {
            return existing.await()
        }
        val deferred = checkNotNull(mine)
        var outcome: CampusWebVpnAuthResult? = null
        try {
            val result = ensureAuthenticatedLeader()
            outcome = result
            return result
        } catch (e: CancellationException) {
            // 领导者被取消时不能把取消传播给其它未取消的等待者，也不能让等待者立刻重放可能已发出的密码 POST。
            outcome = CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.NETWORK)
            throw e
        } finally {
            withContext(NonCancellable) {
                stateMutex.withLock {
                    if (inFlightAuth === deferred) {
                        inFlightAuth = null
                    }
                }
            }
            deferred.complete(outcome ?: CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.NETWORK))
        }
    }

    private suspend fun ensureAuthenticatedLeader(): CampusWebVpnAuthResult {
        var startGeneration = sessionGeneration
        val credentials = credentialsProvider()?.takeIf(Credentials::isValid)
        if (authenticated) {
            val probe = runCatching {
                withTimeoutOrNull(WEBVPN_PROBE_TIMEOUT_MS) {
                    activeWebVpnTransport.executeWithoutRedirects(
                        SchoolHttpRequest(
                            method = SchoolHttpMethod.GET,
                            url = "${CampusWebVpn.ORIGIN}/",
                            retryable = false,
                        ),
                    )
                }
            }.getOrElse { error ->
                if (error is CancellationException && error !is TimeoutCancellationException) throw error
                null
            }
            if (probe != null && parseOffMain { CampusWebVpn.isPortalAuthenticatedPage(probe) }) {
                return CampusWebVpnAuthResult.Ready
            }
            if (probe == null || probe.statusCode in 500..599) {
                return CampusWebVpnAuthResult.Failed(
                    if (probe == null) CampusWebVpnFailure.NETWORK else CampusWebVpnFailure.SERVICE_ERROR,
                )
            }
            // 更新代次基线：本轮主动失效后的失败仍需锁存，同时仍能识别外部 clear()。
            startGeneration = invalidateAuthenticatedState()
        }
        if (credentials == null) {
            return CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.CREDENTIALS_MISSING)
        }
        latchedFailure?.let { (failedCreds, reason) ->
            if (failedCreds == credentials) {
                return CampusWebVpnAuthResult.Failed(reason)
            }
            latchedFailure = null
        }

        val outcome = try {
            authenticateOnce(credentials)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.NETWORK)
        }
        stateMutex.withLock {
            if (sessionGeneration == startGeneration) {
                when (outcome) {
                    CampusWebVpnAuthResult.Ready -> {
                        authenticated = true
                        sessionGeneration += 1L
                        latchedFailure = null
                    }
                    is CampusWebVpnAuthResult.Failed -> {
                        authenticated = false
                        if (outcome.reason in LATCHED_FAILURES) {
                            latchedFailure = credentials to outcome.reason
                        }
                    }
                }
            }
        }
        return outcome
    }

    private sealed interface SsoPageCheck {
        data object MfaRequired : SsoPageCheck
        data class Parsed(val result: ParseResult<team.bjtuss.bjtuselfservice.shared.auth.SsoLoginPage>) : SsoPageCheck
    }

    private suspend fun authenticateOnce(credentials: Credentials): CampusWebVpnAuthResult {
        val start = followAuthRedirects(CampusWebVpn.LOGIN_URL)
            ?: return CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.NETWORK)
        if (parseOffMain { CampusWebVpn.isPortalAuthenticatedPage(start) }) return CampusWebVpnAuthResult.Ready

        val ssoPage = if (start.finalUrl.substringBefore('?').endsWith("/fingerprint")) {
            val fp = fingerprintProvider()
            val afterFp = followAuthRedirects("${CampusWebVpn.SET_FINGERPRINT_URL}?fingerprint=$fp")
                ?: return CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.NETWORK)
            if (parseOffMain { CampusWebVpn.isPortalAuthenticatedPage(afterFp) }) return CampusWebVpnAuthResult.Ready
            afterFp
        } else {
            start
        }

        if (!ssoPage.finalUrl.startsWith(CampusWebVpn.SSO_LOGIN_URL)) {
            return CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.SERVICE_ERROR)
        }
        val pageCheck = parseOffMain {
            val body = ssoPage.bodyText()
            if (CampusWebVpn.looksLikeMfaChallenge(body)) SsoPageCheck.MfaRequired
            else SsoPageCheck.Parsed(parseSsoLoginPage(body))
        }
        if (pageCheck is SsoPageCheck.MfaRequired) {
            return CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.MFA_REQUIRED)
        }
        val parsed = ((pageCheck as SsoPageCheck.Parsed).result as? ParseResult.Success)?.value
            ?: return CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.SERVICE_ERROR)
        if (parsed.error?.requiresCaptcha == true) {
            return CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.CAPTCHA_REQUIRED)
        }
        if (parsed.error?.code != null && parsed.error.code != 0) {
            return CampusWebVpnAuthResult.Failed(
                if (parsed.error.wrongCredentials) CampusWebVpnFailure.CREDENTIALS_REJECTED
                else CampusWebVpnFailure.SERVICE_ERROR,
            )
        }

        val encryptedPassword = if (parsed.sm2PublicKey.isBlank()) {
            credentials.password
        } else {
            runCatching { SsoSm2.encryptPassword(credentials.password, parsed.sm2PublicKey) }
                .getOrElse { return CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.SERVICE_ERROR) }
        }
        val fields = parsed.fields.toMutableMap().apply {
            put("username", credentials.username)
            put("password", encryptedPassword)
            put("loginType", "username_password")
            put("captcha", "")
        }

        // 密码 POST 至多一次；任何失败均立即返回，绝不重放。
        val submitted = activeWebVpnTransport.executeWithoutRedirects(
            SchoolHttpRequest(
                method = SchoolHttpMethod.POST,
                url = CampusWebVpn.SSO_LOGIN_URL,
                headers = mapOf(
                    "Referer" to ssoPage.finalUrl,
                    "Origin" to CampusWebVpn.ORIGIN,
                ),
                formFields = fields,
                retryable = false,
            ),
        )
        if (submitted.statusCode in 500..599) {
            return CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.SERVICE_ERROR)
        }
        val landing = if (submitted.statusCode in 300..399) {
            val location = submitted.header("Location")
                ?: return CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.SERVICE_ERROR)
            val target = CampusWebVpn.resolveAuthTarget(submitted.finalUrl, location)
                ?: return CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.SERVICE_ERROR)
            followAuthRedirects(target)
                ?: return CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.NETWORK)
        } else {
            submitted
        }
        return parseOffMain {
            if (CampusWebVpn.isPortalAuthenticatedPage(landing)) {
                return@parseOffMain CampusWebVpnAuthResult.Ready
            }
            val landingBody = landing.bodyText()
            when {
                CampusWebVpn.looksLikeMfaChallenge(landingBody) ->
                    CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.MFA_REQUIRED)
                landing.finalUrl.startsWith(CampusWebVpn.SSO_LOGIN_URL) -> {
                    val error = (parseSsoLoginPage(landingBody) as? ParseResult.Success)?.value?.error
                    CampusWebVpnAuthResult.Failed(
                        when {
                            error?.requiresCaptcha == true -> CampusWebVpnFailure.CAPTCHA_REQUIRED
                            error?.wrongCredentials == true -> CampusWebVpnFailure.CREDENTIALS_REJECTED
                            else -> CampusWebVpnFailure.SERVICE_ERROR
                        },
                    )
                }
                else -> CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.SERVICE_ERROR)
            }
        }
    }

    private suspend fun followAuthRedirects(startUrl: String, maxHops: Int = 10): SchoolHttpResponse? {
        var current = CampusWebVpn.resolveAuthTarget(startUrl, startUrl) ?: return null
        repeat(maxHops) {
            val response = withTimeoutOrNull(WEBVPN_PROBE_TIMEOUT_MS) {
                activeWebVpnTransport.executeWithoutRedirects(
                    SchoolHttpRequest(
                        method = SchoolHttpMethod.GET,
                        url = current,
                        headers = mapOf("Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"),
                        retryable = false,
                    ),
                )
            } ?: return null
            if (response.statusCode !in 300..399) return response
            val location = response.header("Location") ?: return null
            current = CampusWebVpn.resolveAuthTarget(response.finalUrl, location) ?: return null
        }
        return null
    }

    companion object {
        const val DEFAULT_DIRECT_PROBE_TIMEOUT_MS = 4_000L
        const val DEFAULT_CAMPUS_UNREACHABLE_CACHE_MS = 60_000L
        private const val WEBVPN_PROBE_TIMEOUT_MS = 10_000L
        private val LATCHED_FAILURES = setOf(
            CampusWebVpnFailure.CREDENTIALS_REJECTED,
            CampusWebVpnFailure.CAPTCHA_REQUIRED,
            CampusWebVpnFailure.MFA_REQUIRED,
        )
    }
}

private fun randomFingerprintHex(): String {
    val hex = "0123456789abcdef"
    val bytes = secureRandomBytes(16)
    return buildString(bytes.size * 2) {
        bytes.forEach { b ->
            val v = b.toInt() and 0xFF
            append(hex[v ushr 4])
            append(hex[v and 0x0F])
        }
    }
}
