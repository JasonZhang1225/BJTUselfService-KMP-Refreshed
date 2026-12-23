package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.encodeURLParameter
import io.ktor.http.takeFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.auth.ParseResult
import team.bjtuss.bjtuselfservice.shared.auth.SsoSm2
import team.bjtuss.bjtuselfservice.shared.auth.parseSsoLoginPage
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryEndpoints
import team.bjtuss.bjtuselfservice.shared.data.library.parseCasInitRedirect
import team.bjtuss.bjtuselfservice.shared.data.library.parseLibraryCallback
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpMethod
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpResponse
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.SchoolNetworkException
import team.bjtuss.bjtuselfservice.shared.network.parseOffMain

/**
 * 图书馆座位系统登录协议（纯 HTTPS，不依赖微信）：
 *
 * 1. `GET wfw.bjtu.edu.cn/reserve/front/third/apps/seat/index?fidEnc=...`
 *    - 若会话已有效则直接返回 200（直接复用，免握手）；
 *    - 否则 302 跳到 `opac.bjtu.edu.cn/OAuth2/bjtu/cas/init?isLogout=0&refer=<座位页>`。
 * 2. 解析 init 页内的 `window.location` → `sso.bjtu.edu.cn/sso/login?service=...`：
 *    - 优先复用 App 已有 SSO 会话（直接 302 回 `opac.bjtu.edu.cn/OAuth2/bjtu/cas/index`）；
 *    - 若落在 SSO 登录页，使用内存中统一身份认证凭据做一次 SM2 加密提交。
 * 3. 解析回调页的 `data/time/enc/displayName/firstReferer`，先调 `/OAuth2/bjtu/cas/login`
 *    确认 `{"status":true}`，再携带一次性参数访问 `firstReferer`（限定为 `wfw.bjtu.edu.cn`）
 *    完成座位系统会话写入。
 */
class LibrarySeatLoginProtocol(
    private val transport: SchoolHttpTransport,
    private val credentialsProvider: () -> Credentials? = { null },
) : LibrarySeatAuthenticator {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private var ssoFailure: LibrarySeatFailure? = null

    override suspend fun ensureSession(): LibrarySeatFailure? = mutex.withLock {
        try {
            handshake()
        } catch (error: CancellationException) {
            throw error
        } catch (_: SchoolNetworkException) {
            LibrarySeatFailure(LibrarySeatFailureKind.NETWORK)
        } catch (_: Exception) {
            LibrarySeatFailure(LibrarySeatFailureKind.NETWORK)
        }
    }

    private suspend fun handshake(): LibrarySeatFailure? {
        val landing = followAllowed(LibrarySeatEndpoints.SEAT_INDEX_URL)
            ?: return LibrarySeatFailure(LibrarySeatFailureKind.NETWORK)

        // 若 wfw 会话已经有效，直接落回座位首页，无需重新走 CAS。
        if (landing.statusCode in 200..299 && isSeatHomeUrl(landing.finalUrl)) {
            return null
        }

        // 未登录时 wfw 302 到了 opac/OAuth2/bjtu/cas/init。
        val ssoLoginUrl = parseOffMain { parseCasInitRedirect(landing.bodyText()) }
            ?: return LibrarySeatFailure(LibrarySeatFailureKind.MALFORMED_RESPONSE)

        val authorized = followAllowed(ssoLoginUrl)
            ?: return LibrarySeatFailure(LibrarySeatFailureKind.NETWORK)
        val callbackPage: SchoolHttpResponse = if (isSsoLoginPage(authorized)) {
            loginWithStoredCredentials(authorized)
                ?: return ssoFailure ?: LibrarySeatFailure(LibrarySeatFailureKind.MALFORMED_RESPONSE)
        } else {
            authorized
        }

        if (!callbackPage.finalUrl.startsWith(LibraryEndpoints.CAS_CALLBACK)) {
            return LibrarySeatFailure(LibrarySeatFailureKind.MALFORMED_RESPONSE)
        }
        val callback = parseOffMain { parseLibraryCallback(callbackPage.bodyText()) }
            ?: return LibrarySeatFailure(LibrarySeatFailureKind.MALFORMED_RESPONSE)

        val loginUrl = LibraryEndpoints.CAS_LOGIN +
            "?data=" + callback.data.encodeURLParameter() +
            "&time=" + callback.time +
            "&enc=" + callback.enc +
            "&displayName=" + callback.displayName.encodeURLParameter() +
            "&userRole=3"
        val exchanged = transport.executeWithoutRedirects(
            SchoolHttpRequest(
                method = SchoolHttpMethod.GET,
                url = loginUrl,
                headers = mapOf(
                    "Referer" to callbackPage.finalUrl,
                    "X-Requested-With" to "XMLHttpRequest",
                    "Accept" to "application/json, text/javascript, */*; q=0.01",
                ),
            ),
        )
        if (exchanged.statusCode !in 200..299) return LibrarySeatFailure(LibrarySeatFailureKind.NETWORK)
        val returned = runCatching {
            json.parseToJsonElement(exchanged.bodyText()) as? JsonObject
        }.getOrNull()
        if (returned?.get("status")?.toString() != "true") {
            return LibrarySeatFailure(LibrarySeatFailureKind.SERVER, "图书馆座位登录未通过，请稍后重试。")
        }

        val finishBase = seatFinishUrl(callback.firstReferer)
        val finishUrl = finishBase + (if ('?' in finishBase) "&" else "?") +
            "data=" + callback.data.encodeURLParameter() +
            "&time=" + callback.time +
            "&enc=" + callback.enc
        val finished = followAllowed(finishUrl)
            ?: return LibrarySeatFailure(LibrarySeatFailureKind.NETWORK)
        if (finished.statusCode !in 200..299 || !isSeatHomeUrl(finished.finalUrl)) {
            return LibrarySeatFailure(LibrarySeatFailureKind.MALFORMED_RESPONSE)
        }
        return null
    }

    private fun isSsoLoginPage(response: SchoolHttpResponse): Boolean =
        response.statusCode in 200..299 &&
            response.bodyText().contains("id=\"loginForm\"", ignoreCase = true)

    private suspend fun loginWithStoredCredentials(loginPage: SchoolHttpResponse): SchoolHttpResponse? {
        ssoFailure = null
        val parsed = parseOffMain { parseSsoLoginPage(loginPage.bodyText()) }
        val page = (parsed as? ParseResult.Success)?.value
        if (page == null) {
            ssoFailure = LibrarySeatFailure(LibrarySeatFailureKind.MALFORMED_RESPONSE)
            return null
        }
        if (page.error?.requiresCaptcha == true) {
            ssoFailure = LibrarySeatFailure(LibrarySeatFailureKind.CAPTCHA_REQUIRED)
            return null
        }
        if (page.error?.code == SSO_SERVICE_UNAUTHORIZED_CODE) {
            ssoFailure = LibrarySeatFailure(LibrarySeatFailureKind.SERVICE_UNAUTHORIZED)
            return null
        }
        val credentials = credentialsProvider()?.takeIf { it.isValid }
        if (credentials == null) {
            ssoFailure = LibrarySeatFailure(LibrarySeatFailureKind.LOGIN_REQUIRED)
            return null
        }
        val password = if (page.sm2PublicKey.isBlank()) {
            credentials.password
        } else {
            runCatching { SsoSm2.encryptPassword(credentials.password, page.sm2PublicKey) }
                .getOrElse {
                    ssoFailure = LibrarySeatFailure(LibrarySeatFailureKind.MALFORMED_RESPONSE)
                    return null
                }
        }
        val fields = page.fields.toMutableMap().apply {
            put("username", credentials.username)
            put("password", password)
            put("loginType", "username_password")
            put("captcha", "")
        }
        val submitted = transport.executeWithoutRedirects(
            SchoolHttpRequest(
                method = SchoolHttpMethod.POST,
                url = LibraryEndpoints.SSO_LOGIN,
                headers = mapOf(
                    "Referer" to loginPage.finalUrl,
                    "Origin" to LibraryEndpoints.SSO_ORIGIN,
                ),
                formFields = fields,
            ),
        )
        val landing = if (submitted.statusCode in 300..399) {
            val location = submitted.header("Location")
                ?: run {
                    ssoFailure = LibrarySeatFailure(LibrarySeatFailureKind.MALFORMED_RESPONSE)
                    return null
                }
            val nextUrl = resolveAllowed(submitted.finalUrl, location)
                ?: run {
                    ssoFailure = LibrarySeatFailure(LibrarySeatFailureKind.MALFORMED_RESPONSE)
                    return null
                }
            followAllowed(nextUrl)
                ?: run {
                    ssoFailure = LibrarySeatFailure(LibrarySeatFailureKind.NETWORK)
                    return null
                }
        } else {
            submitted
        }
        if (landing.finalUrl.startsWith(LibraryEndpoints.SSO_ORIGIN)) {
            val error = (parseOffMain { parseSsoLoginPage(landing.bodyText()) } as? ParseResult.Success)?.value?.error
            ssoFailure = when {
                error == null -> LibrarySeatFailure(LibrarySeatFailureKind.MALFORMED_RESPONSE)
                error.code == SSO_SERVICE_UNAUTHORIZED_CODE -> LibrarySeatFailure(LibrarySeatFailureKind.SERVICE_UNAUTHORIZED)
                error.requiresCaptcha -> LibrarySeatFailure(LibrarySeatFailureKind.CAPTCHA_REQUIRED)
                error.wrongCredentials -> LibrarySeatFailure(LibrarySeatFailureKind.LOGIN_REJECTED)
                else -> LibrarySeatFailure(LibrarySeatFailureKind.SERVER, error.message)
            }
            return null
        }
        return landing
    }

    /** 逐跳跟随，只允许座位系统、图书馆 OPAC 与 SSO 三个主机的 HTTPS 443。 */
    private suspend fun followAllowed(url: String, maxHops: Int = 12): SchoolHttpResponse? {
        var current = resolveAllowed(url, url) ?: return null
        repeat(maxHops) {
            val response = transport.executeWithoutRedirects(
                SchoolHttpRequest(
                    method = SchoolHttpMethod.GET,
                    url = current,
                    headers = mapOf("Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"),
                ),
            )
            if (response.statusCode !in 300..399) return response
            val location = response.header("Location") ?: return null
            current = resolveAllowed(response.finalUrl, location) ?: return null
        }
        return null
    }

    private fun resolveAllowed(base: String, location: String): String? {
        if (location.any(Char::isISOControl)) return null
        val target = runCatching {
            URLBuilder(Url(base)).apply { parameters.clear() }.takeFrom(location).build()
        }.getOrNull() ?: return null
        if (target.protocol.name != "https") return null
        if (target.port != 443 && target.port != 0) return null
        if (target.host !in ALLOWED_HOSTS) return null
        return target.toString()
    }

    private companion object {
        val ALLOWED_HOSTS = setOf("wfw.bjtu.edu.cn", "opac.bjtu.edu.cn", "sso.bjtu.edu.cn")
        const val SSO_SERVICE_UNAUTHORIZED_CODE = 40000
    }
}

internal fun isSeatHomeUrl(url: String): Boolean {
    val parsed = runCatching { Url(url) }.getOrNull() ?: return false
    return parsed.protocol.name == "https" &&
        parsed.host == "wfw.bjtu.edu.cn" &&
        parsed.encodedPath.startsWith("/reserve/front/third/apps/seat/")
}

/**
 * 仅允许收尾跳回 `wfw.bjtu.edu.cn` 的 HTTPS 默认端口，防止把一次性 `data/time/enc` 发往非目标站点。
 */
internal fun seatFinishUrl(firstReferer: String?): String {
    val candidate = firstReferer?.trim()?.takeIf { it.isNotEmpty() && it.none(Char::isISOControl) }
        ?: return LibrarySeatEndpoints.SEAT_INDEX_URL
    val parsed = runCatching { Url(candidate) }.getOrNull() ?: return LibrarySeatEndpoints.SEAT_INDEX_URL
    val trusted = parsed.protocol.name == "https" &&
        parsed.host == "wfw.bjtu.edu.cn" &&
        (parsed.specifiedPort == 0 || parsed.specifiedPort == 443) &&
        parsed.user == null && parsed.password == null &&
        parsed.encodedPath.startsWith("/reserve/")
    return if (trusted) parsed.toString() else LibrarySeatEndpoints.SEAT_INDEX_URL
}
