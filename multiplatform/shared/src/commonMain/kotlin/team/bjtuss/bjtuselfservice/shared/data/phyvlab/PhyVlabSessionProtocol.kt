package team.bjtuss.bjtuselfservice.shared.data.phyvlab

import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.network.SchoolEndpoints
import team.bjtuss.bjtuselfservice.shared.network.PhyVlabLoginSession

import com.fleeksoft.ksoup.Ksoup
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.takeFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import team.bjtuss.bjtuselfservice.shared.network.CampusWebVpnAuthResult
import team.bjtuss.bjtuselfservice.shared.network.CampusWebVpnRoute
import team.bjtuss.bjtuselfservice.shared.network.CampusWebVpnSession
import team.bjtuss.bjtuselfservice.shared.network.isCampusConnectivityFailure
import team.bjtuss.bjtuselfservice.shared.security.CredentialVault
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlin.time.Clock
import team.bjtuss.bjtuselfservice.shared.network.KtorSchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.schoolHttpEngineFactory
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpMethod
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpResponse
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.parseOffMain

internal val PHYVLAB_LOGIN_URL = "${SchoolEndpoints.PHYVLAB_ORIGIN}/login/index.php"
private val PHYVLAB_HOME_URL = "${SchoolEndpoints.PHYVLAB_ORIGIN}/"
private val PHYVLAB_COURSES_URL = "${SchoolEndpoints.PHYVLAB_ORIGIN}/my/courses.php"
private val PHYVLAB_CAPTCHA_VERIFY_URL = "${SchoolEndpoints.PHYVLAB_ORIGIN}/login/captcha_verify.php"

private const val PHYVLAB_HOST = "phyvlab.bjtu.edu.cn"

sealed interface PhyVlabSessionResult {
    data class Ready(val homeUrl: String) : PhyVlabSessionResult
    /** 尚未配置物理在线独立账号；需要用户在设置里填写。 */
    data object AccountRequired : PhyVlabSessionResult
    /** 学校要求用户在登录页手动完成点选。 */
    data object CaptchaRequired : PhyVlabSessionResult
    data object CaptchaRejected : PhyVlabSessionResult
    /** 已配置的独立账号被 Moodle 拒绝（“登录无效”）。 */
    data object CredentialsRejected : PhyVlabSessionResult
    /**
     * `detail` is deliberately a coarse, non-sensitive diagnostic label.  It
     * never contains a URL query, cookie, or Moodle session key.
     */
    data class Failed(
        val reason: PhyVlabRemoteFailure,
        val detail: String? = null,
    ) : PhyVlabSessionResult
}

/**
 * 物理在线人机验证策略。
 *
 * [SILENT_FIRST] 是给开发者的一键总闸：置 false 就整体回到“显示图片、用户点选”的人工面板，
 * 它不替代每次登录按学校响应 `ok` 字段做的运行时判断，也不是用户可见设置。
 */
internal object PhyVlabCaptchaPolicy {
    const val SILENT_FIRST = true
}

/** 静默打卡的结果；只用于本次自动尝试，不参与 [PhyVlabCaptchaProof] 的类型语义。 */
internal sealed interface PhyVlabSilentCaptchaOutcome {
    /** 学校放行；`degraded` 为 null 表示响应里没有该字段（页面 JS 只看 `ok === true`）。 */
    data class Passed(val degraded: Boolean?) : PhyVlabSilentCaptchaOutcome

    data class Rejected(val detail: String?) : PhyVlabSilentCaptchaOutcome

    /** 非 2xx、非预期形状或网络异常：保守地退回人工面板，不当成凭证错误。 */
    data class Unavailable(val detail: String?) : PhyVlabSilentCaptchaOutcome
}

/**
 * 物理在线 Moodle 会话。
 *
 * 学校统一身份认证迁移后，物理在线的 OAuth 回跳暂不可用，当前使用独立账号密码：
 * 已有 MoodleSession 时直接复用；否则取 `/login/index.php` 的 `form#login`（含 logintoken），
 * 旧版无验证码表单可直接提交；有点选验证码时先静默打卡一次（学校当前对打卡内容降级放行），
 * 只有本次响应 `ok === true` 才提交密码，否则退回“用户完成学校网页点选”的人工面板。
 *
 * 安全边界：只访问 phyvlab 的 HTTPS 443，跳转到任何其它主机、HTTP 或未知端口立即停止。
 * 凭据只由调用方从系统安全存储读出后传入，本类不保存、不记录。
 */
class PhyVlabSessionProtocol internal constructor(
    private val transport: SchoolHttpTransport,
    private val sessionVault: CredentialVault? = null,
    private val credentials: suspend () -> Credentials? = { null },
    private val webVpn: CampusWebVpnSession? = null,
    private val skipDirectSessionRestore: Boolean = false,
) {
    constructor(
        transport: SchoolHttpTransport,
        sessionVault: CredentialVault? = null,
        credentials: suspend () -> Credentials? = { null },
    ) : this(transport, sessionVault, credentials, webVpn = null, skipDirectSessionRestore = false)

    private fun currentRoute(): CampusWebVpnRoute = webVpn?.phyVlabRoute ?: CampusWebVpnRoute.DIRECT

    private suspend fun executeNoRedirect(
        request: SchoolHttpRequest,
        route: CampusWebVpnRoute = currentRoute(),
    ): SchoolHttpResponse =
        if (route == CampusWebVpnRoute.WEBVPN && webVpn != null) webVpn.requestViaWebVpn(request)
        else transport.executeWithoutRedirects(request)
    internal val loginMutex = Mutex()
    private val sessionGeneration = MutableStateFlow(0L)
    internal val loginGeneration: Long get() = sessionGeneration.value

    internal fun markSessionChanged() {
        sessionGeneration.update { it + 1 }
    }

    private enum class VerifiedSessionSource {
        DIRECT_ADOPTED,
        WEBVPN_ADOPTED,
        WEBVPN_ISOLATED,
    }

    private val sessionVaultMutex = Mutex()
    private var lastSavedSession: Credentials? = null
    // 会话归属按路由隔离；WebVPN 归属还绑定到当前票据代次，防止跨通道或跨账号误认旧会话。
    @Volatile
    private var activeDirectSessionUsername: String? = null
    @Volatile
    private var activeWebVpnSession: Pair<Long, String>? = null
    // 记录最近一次手动/设置页校验的真实来源，避免隔离 WebVPN 校验成功后把旧直连 Cookie 记到新账号名下。
    @Volatile
    private var lastVerifiedSource: VerifiedSessionSource? = null

    suspend fun establishSession(): PhyVlabSessionResult = establishSession { }

    internal suspend fun establishSession(onSessionRead: (Long) -> Unit): PhyVlabSessionResult =
        loginMutex.withLock {
            onSessionRead(loginGeneration)
            establishSessionLocked()
        }

    private suspend fun establishSessionLocked(): PhyVlabSessionResult = try {
        val (route, loginPage) = selectRouteAndLoadLoginPage()
        if (parseOffMain { loginPage.pageMarks() }.authenticated) {
            if (route == CampusWebVpnRoute.WEBVPN) {
                val currentGen = webVpn?.sessionGeneration ?: 0L
                val owner = activeWebVpnSession?.takeIf { it.first == currentGen }?.second
                val account = credentials()?.takeIf { it.isValid }
                if (owner == null || account?.username != owner) {
                    // WebVPN 归属未知、票据已更新或与当前账号不符时，先注销旧会话再重登。
                    activeWebVpnSession = null
                    val loggedOut = logoutCurrentWebVpnSession(loginPage)
                    when {
                        account == null -> PhyVlabSessionResult.AccountRequired
                        !loggedOut -> PhyVlabSessionResult.Failed(
                            PhyVlabRemoteFailure.SESSION_EXPIRED,
                            detail = "webvpn-session-owner-mismatch",
                        )
                        else -> {
                            val freshPage = loadLoginPage(route)
                            if (parseOffMain { freshPage.pageMarks() }.authenticated) {
                                PhyVlabSessionResult.Failed(
                                    PhyVlabRemoteFailure.SESSION_EXPIRED,
                                    detail = "webvpn-session-owner-mismatch",
                                )
                            } else {
                                restoreSessionOrLogin(freshPage, account, route)
                            }
                        }
                    }
                } else {
                    PhyVlabSessionResult.Ready(PHYVLAB_HOME_URL)
                }
            } else {
                val owner = activeDirectSessionUsername
                val account = if (sessionVault != null || owner != null) credentials() else null
                if ((sessionVault != null || owner != null) && (owner == null || account?.username != owner)) {
                    // A new app account may share the login runtime's transport. Restore only
                    // a session tied to this account, even if that transport still has a cookie.
                    transport.clearPhyVlabSession()
                    activeDirectSessionUsername = null
                    if (account == null) PhyVlabSessionResult.AccountRequired
                    else restoreSessionOrLogin(loadLoginPage(route), account, route)
                } else {
                    lastVerifiedSource = VerifiedSessionSource.DIRECT_ADOPTED
                    if (sessionVault != null && account != null) rememberCurrentSession(account.username)
                    PhyVlabSessionResult.Ready(PHYVLAB_HOME_URL)
                }
            }
        } else {
            val account = credentials()?.takeIf { it.isValid }
            if (account == null) PhyVlabSessionResult.AccountRequired
            else restoreSessionOrLogin(loginPage, account, route)
        }
    } catch (error: PhyVlabWebVpnAuthException) {
        PhyVlabSessionResult.Failed(PhyVlabRemoteFailure.NETWORK, detail = error.userMessage)
    } catch (error: PhyVlabRemoteException) {
        PhyVlabSessionResult.Failed(error.reason, detail = error.reason.name.lowercase())
    }

    private suspend fun logoutCurrentWebVpnSession(loginPage: SchoolHttpResponse): Boolean {
        val logout = parseOffMain { parsePhyVlabLogoutUrl(loginPage.bodyText()) } ?: return false
        val response = executeRaw(logout, referer = loginPage.finalUrl, route = CampusWebVpnRoute.WEBVPN)
        if (response.statusCode in 300..399) followHandshake(response, route = CampusWebVpnRoute.WEBVPN)
        return true
    }

    private suspend fun selectRouteAndLoadLoginPage(): Pair<CampusWebVpnRoute, SchoolHttpResponse> {
        val vpn = webVpn ?: return CampusWebVpnRoute.DIRECT to loadLoginPage(CampusWebVpnRoute.DIRECT)
        if (vpn.isCampusLikelyUnreachable()) {
            when (val auth = vpn.ensureAuthenticated()) {
                is CampusWebVpnAuthResult.Failed -> throw PhyVlabWebVpnAuthException(auth.reason.userMessage)
                CampusWebVpnAuthResult.Ready -> {
                    vpn.setPhyVlabRoute(CampusWebVpnRoute.WEBVPN)
                    return CampusWebVpnRoute.WEBVPN to loadLoginPage(CampusWebVpnRoute.WEBVPN)
                }
            }
        }
        val directProbe = try {
            withTimeoutOrNull(vpn.directProbeTimeoutMillis) {
                transport.executeWithoutRedirects(
                    SchoolHttpRequest(
                        method = SchoolHttpMethod.GET,
                        url = PHYVLAB_LOGIN_URL,
                        headers = mapOf(
                            "Accept" to "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8",
                            "Referer" to PHYVLAB_HOME_URL,
                        ),
                        retryable = false,
                    ),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.isCampusConnectivityFailure()) null
            else throw PhyVlabRemoteException(PhyVlabRemoteFailure.NETWORK)
        }
        if (directProbe != null) {
            vpn.markCampusReachable()
            vpn.setPhyVlabRoute(CampusWebVpnRoute.DIRECT)
            val settled = if (directProbe.statusCode in 300..399) {
                followHandshake(directProbe, route = CampusWebVpnRoute.DIRECT)
            } else {
                directProbe
            }
            if (settled.statusCode !in 200..299) {
                throw PhyVlabRemoteException(PhyVlabRemoteFailure.NETWORK)
            }
            return CampusWebVpnRoute.DIRECT to settled
        }
        vpn.markCampusUnreachable()
        when (val auth = vpn.ensureAuthenticated()) {
            is CampusWebVpnAuthResult.Failed -> throw PhyVlabWebVpnAuthException(auth.reason.userMessage)
            CampusWebVpnAuthResult.Ready -> {
                vpn.setPhyVlabRoute(CampusWebVpnRoute.WEBVPN)
                return CampusWebVpnRoute.WEBVPN to loadLoginPage(CampusWebVpnRoute.WEBVPN)
            }
        }
    }

    private suspend fun restoreSessionOrLogin(
        loginPage: SchoolHttpResponse,
        account: Credentials,
        route: CampusWebVpnRoute,
    ): PhyVlabSessionResult {
        // WebVPN 模式下 MoodleSession 由学校网关服务端托管；跳过直连 Cookie 恢复，以免误删校内已保存会话。
        if (route == CampusWebVpnRoute.DIRECT && !skipDirectSessionRestore) {
            val saved = readRememberedSession(account.username)
            val cookie = saved?.password?.let(PhyVlabLoginSession::fromCookie)
            if (cookie != null) {
                when (probeAndAdoptSession(cookie)) {
                    SessionProbe.READY -> {
                        activeDirectSessionUsername = account.username
                        lastVerifiedSource = VerifiedSessionSource.DIRECT_ADOPTED
                        rememberCurrentSession(account.username)
                        return PhyVlabSessionResult.Ready(PHYVLAB_HOME_URL)
                    }
                    SessionProbe.EXPIRED -> forgetExpiredSession(saved)
                    SessionProbe.UNAVAILABLE ->
                        return PhyVlabSessionResult.Failed(PhyVlabRemoteFailure.NETWORK, "saved-session-unconfirmed")
                }
            }
        }
        return submitLoginWithSilentCaptcha(loginPage, account, route).also {
            if (it is PhyVlabSessionResult.Ready) {
                if (route == CampusWebVpnRoute.WEBVPN) {
                    activeWebVpnSession = (webVpn?.sessionGeneration ?: 0L) to account.username
                } else {
                    activeDirectSessionUsername = account.username
                    lastVerifiedSource = VerifiedSessionSource.DIRECT_ADOPTED
                    rememberCurrentSession(account.username)
                }
            }
        }
    }

    /**
     * 登录页要求验证码时，先静默打卡一次，再决定走哪条路：
     * 只有这一次响应 `ok === true` 才带着“已通过”标记提交密码（一次登录最多打卡一次、提交一次）；
     * `ok !== true`、非 2xx 或网络异常都返回 [PhyVlabSessionResult.CaptchaRequired]，由人工面板兜底，
     * 不记成密码错误，也不清掉已保存的会话。
     */
    private suspend fun submitLoginWithSilentCaptcha(
        loginPage: SchoolHttpResponse,
        account: Credentials,
        route: CampusWebVpnRoute = currentRoute(),
    ): PhyVlabSessionResult {
        if (!PhyVlabCaptchaPolicy.SILENT_FIRST) return submitLogin(loginPage, account, route = route)
        if (!parseOffMain { phyVlabLoginRequiresCaptcha(loginPage.bodyText()) }) {
            return submitLogin(loginPage, account, route = route)
        }
        return when (trySilentCaptchaPass(route)) {
            is PhyVlabSilentCaptchaOutcome.Passed -> submitLogin(loginPage, account, captchaVerified = true, route = route)
            is PhyVlabSilentCaptchaOutcome.Rejected,
            is PhyVlabSilentCaptchaOutcome.Unavailable,
            -> PhyVlabSessionResult.CaptchaRequired
        }
    }

    /**
     * 用明显是占位的四字段 JSON 在**当前会话**里打卡。
     *
     * 学校当前对人机验证结果是降级放行（只要求本会话打过一次卡），是否放行完全由本次响应决定：
     * 学校恢复真校验后 `ok === false`，这里自然退回人工面板，App 不用发版。
     * 占位值只用于内部探测，不进入 [PhyVlabCaptchaProof]。
     */
    private suspend fun trySilentCaptchaPass(
        route: CampusWebVpnRoute = currentRoute(),
    ): PhyVlabSilentCaptchaOutcome {
        val response = try {
            executeNoRedirect(
                SchoolHttpRequest(
                    method = SchoolHttpMethod.POST,
                    url = PHYVLAB_CAPTCHA_VERIFY_URL,
                    headers = mapOf("Referer" to PHYVLAB_LOGIN_URL, "Origin" to SchoolEndpoints.PHYVLAB_ORIGIN),
                    rawBody = phyVlabSilentCaptchaBody().encodeToByteArray(),
                    rawBodyContentType = "application/json",
                ),
                route = route,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            phyVlabDebug("captcha_probe unavailable=exception")
            return PhyVlabSilentCaptchaOutcome.Unavailable("exception")
        }
        val verdict = if (response.statusCode in 200..299) {
            parseOffMain { parsePhyVlabSilentCaptchaVerdict(response.bodyText()) }
        } else {
            null
        }
        return when {
            verdict == null -> {
                phyVlabDebug("captcha_probe unavailable=status-${response.statusCode}")
                PhyVlabSilentCaptchaOutcome.Unavailable("status-${response.statusCode}")
            }
            verdict.ok -> {
                phyVlabDebug("captcha_probe ok=true degraded=${verdict.degraded?.toString() ?: "absent"}")
                PhyVlabSilentCaptchaOutcome.Passed(verdict.degraded)
            }
            else -> {
                phyVlabDebug("captcha_probe ok=false")
                PhyVlabSilentCaptchaOutcome.Rejected("ok=false")
            }
        }
    }

    private fun phyVlabSilentCaptchaBody(): String = buildJsonObject {
        put("lot_number", JsonPrimitive("0".repeat(32)))
        put("captcha_output", JsonPrimitive("degraded-probe"))
        put("pass_token", JsonPrimitive("0".repeat(64)))
        put("gen_time", JsonPrimitive(Clock.System.now().epochSeconds.toString()))
    }.toString()

    internal suspend fun rememberCurrentSession(username: String) {
        val source = lastVerifiedSource
        lastVerifiedSource = null
        when (source) {
            VerifiedSessionSource.WEBVPN_ISOLATED -> {
                // 隔离 WebVPN 校验未替换直连 Cookie 也未接管共享 WebVPN 会话；保留原直连归属并避免写入旧 Cookie。
                if (activeWebVpnSession?.second != username) activeWebVpnSession = null
                return
            }
            VerifiedSessionSource.WEBVPN_ADOPTED -> {
                // 已接管的 WebVPN 会话不写入直连 MoodleSession 保险箱，保留原直连归属。
                return
            }
            VerifiedSessionSource.DIRECT_ADOPTED -> Unit
            null -> {
                if (currentRoute() == CampusWebVpnRoute.WEBVPN || skipDirectSessionRestore) {
                    if (activeWebVpnSession?.second != username) activeWebVpnSession = null
                    return
                }
            }
        }
        activeDirectSessionUsername = username
        val vault = sessionVault ?: return
        try {
            sessionVaultMutex.withLock {
                val cookie = transport.phyVlabSessionCookie() ?: return
                val entry = Credentials(username, cookie.value)
                if (entry != lastSavedSession) {
                    vault.save(entry)
                    lastSavedSession = entry
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            phyVlabDebug("secure session save unavailable")
        }
    }

    internal suspend fun clearRememberedSession() {
        val shouldLogoutWebVpn = sessionVaultMutex.withLock {
            val hadWebVpnSession = webVpn != null &&
                (activeWebVpnSession != null || currentRoute() == CampusWebVpnRoute.WEBVPN)
            try {
                activeDirectSessionUsername = null
                activeWebVpnSession = null
                lastVerifiedSource = null
                sessionVault?.clear()
                lastSavedSession = null
                markSessionChanged()
            } finally {
                transport.clearPhyVlabSession()
            }
            hadWebVpnSession
        }
        if (shouldLogoutWebVpn) {
            try {
                val page = loadLoginPage(CampusWebVpnRoute.WEBVPN)
                if (parseOffMain { page.pageMarks() }.authenticated) {
                    logoutCurrentWebVpnSession(page)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 离线或票据失效时尽力注销；本地归属与代次已清空，后续操作必须重新验证登录态。
                phyVlabDebug("best-effort webvpn logout skipped")
            }
        }
    }

    private suspend fun readRememberedSession(username: String): Credentials? {
        val vault = sessionVault ?: return null
        return try {
            sessionVaultMutex.withLock {
                val entry = vault.load()
                lastSavedSession = entry
                entry?.takeIf { it.username == username }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            phyVlabDebug("secure session read unavailable")
            null
        }
    }

    private suspend fun forgetExpiredSession(saved: Credentials?) {
        try {
            sessionVaultMutex.withLock {
                if (saved == lastSavedSession) {
                    sessionVault?.clear()
                    lastSavedSession = null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            phyVlabDebug("expired secure session clear unavailable")
        }
    }

    /**
     * 设置页“保存”时校验新账号：即使当前 MoodleSession 属于旧账号，也先注销再用新账号登录，
     * 只有登录成功才算校验通过。
     */
    suspend fun signInWith(account: Credentials): PhyVlabSessionResult = try {
        val route = currentRoute()
        var loginPage = loadLoginPage(route)
        if (parseOffMain { loginPage.pageMarks() }.authenticated) {
            if (route == CampusWebVpnRoute.WEBVPN) activeWebVpnSession = null
            else activeDirectSessionUsername = null
            parseOffMain { parsePhyVlabLogoutUrl(loginPage.bodyText()) }?.let { logout ->
                val response = executeRaw(logout, referer = loginPage.finalUrl, route = route)
                if (response.statusCode in 300..399) followHandshake(response, route = route)
            }
            loginPage = loadLoginPage(route)
        }
        submitLoginWithSilentCaptcha(loginPage, account, route = route).also { result ->
            if (result is PhyVlabSessionResult.Ready) {
                if (route == CampusWebVpnRoute.WEBVPN) {
                    activeWebVpnSession = (webVpn?.sessionGeneration ?: 0L) to account.username
                } else {
                    activeDirectSessionUsername = account.username
                }
            }
        }
    } catch (error: PhyVlabRemoteException) {
        PhyVlabSessionResult.Failed(error.reason, detail = error.reason.name.lowercase())
    }

    private enum class SessionProbe { READY, EXPIRED, UNAVAILABLE }

    /** 只在课程页明确确认登录后接入应用会话。网络错误保留已保存的 Cookie。 */
    private suspend fun probeAndAdoptSession(session: PhyVlabLoginSession): SessionProbe = try {
        var expired = false
        val accepted = transport.adoptPhyVlabSession(session) { page ->
            val marks = if (page.statusCode in 200..299) parseOffMain { page.pageMarks() } else null
            expired = marks?.phyVlabLoginPage == true || (
                page.statusCode in 300..399 && page.header("Location")?.let {
                    resolveAllowedTarget(page.finalUrl, it)?.substringBefore('?') == PHYVLAB_LOGIN_URL
                } == true
            )
            page.finalUrl.substringBefore('?') == PHYVLAB_COURSES_URL &&
                marks?.let { it.authenticated && !it.phyVlabLoginPage } == true
        }
        when {
            accepted -> SessionProbe.READY
            expired -> SessionProbe.EXPIRED
            else -> SessionProbe.UNAVAILABLE
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        SessionProbe.UNAVAILABLE
    }

    internal suspend fun verifyConfiguration(account: Credentials): PhyVlabSessionResult =
        verifyConfigurationWithFactories(
            account = account,
            directTransportFactory = { KtorSchoolHttpTransport(schoolHttpEngineFactory()) },
            webVpnTransportFactory = { KtorSchoolHttpTransport(schoolHttpEngineFactory()) },
        )

    internal suspend fun verifyConfigurationWithFactories(
        account: Credentials,
        directTransportFactory: () -> SchoolHttpTransport,
        webVpnTransportFactory: () -> SchoolHttpTransport,
    ): PhyVlabSessionResult = try {
        val attempt = prepareManualLoginWithFactories(
            directTransportFactory = directTransportFactory,
            webVpnTransportFactory = webVpnTransportFactory,
            adoptWebVpnOnSuccess = false,
            bypassUnreachableCache = false,
        )
        try {
            // 登录页要求验证码时，complete 内部先尝试一次静默打卡（与后台登录同一口径），
            // 打卡被拒才返回 CaptchaRequired，由设置页弹人工点选面板。
            attempt.complete(account)
        } finally {
            attempt.close()
        }
    } catch (error: PhyVlabWebVpnAuthException) {
        PhyVlabSessionResult.Failed(PhyVlabRemoteFailure.NETWORK, detail = error.userMessage)
    }

    internal suspend fun prepareManualLogin(): PhyVlabManualLogin =
        prepareManualLoginWithFactories(
            directTransportFactory = { KtorSchoolHttpTransport(schoolHttpEngineFactory()) },
            webVpnTransportFactory = { KtorSchoolHttpTransport(schoolHttpEngineFactory()) },
            adoptWebVpnOnSuccess = true,
            bypassUnreachableCache = true,
        )

    internal suspend fun prepareManualLoginWithFactories(
        directTransportFactory: () -> SchoolHttpTransport,
        webVpnTransportFactory: () -> SchoolHttpTransport,
        adoptWebVpnOnSuccess: Boolean = false,
        bypassUnreachableCache: Boolean = false,
    ): PhyVlabManualLogin {
        val vpn = webVpn
        if (vpn != null && !bypassUnreachableCache && vpn.isCampusLikelyUnreachable()) {
            return prepareManualLoginViaWebVpn(vpn, webVpnTransportFactory, adoptOnSuccess = adoptWebVpnOnSuccess)
        }
        // A failed first configuration must leave any previously working session alone.
        val isolated = directTransportFactory()
        if (vpn == null) return prepareManualLogin(isolated, isolated::close)
        val directResult = try {
            withTimeoutOrNull(vpn.directProbeTimeoutMillis) {
                prepareManualLogin(isolated, isolated::close)
            }
        } catch (e: CancellationException) {
            isolated.close()
            throw e
        } catch (e: Exception) {
            isolated.close()
            if (e.isCampusConnectivityFailure()) null
            else throw e
        }
        if (directResult != null) {
            vpn.markCampusReachable()
            return directResult
        }
        isolated.close()
        vpn.markCampusUnreachable()
        return prepareManualLoginViaWebVpn(vpn, webVpnTransportFactory, adoptOnSuccess = adoptWebVpnOnSuccess)
    }

    internal suspend fun prepareManualLoginViaWebVpn(
        vpn: CampusWebVpnSession,
        isolatedTransportFactory: () -> SchoolHttpTransport = { KtorSchoolHttpTransport(schoolHttpEngineFactory()) },
        adoptOnSuccess: Boolean = false,
    ): PhyVlabManualLogin {
        vpn.existingLatchedFailure()?.let { reason ->
            throw PhyVlabWebVpnAuthException(reason.userMessage)
        }
        // 使用独立 WebVPN 传输与票据会话，避免复用已登录的共享会话导致登录页无表单，且失败时不扰动现有会话。
        val isolatedTransport = isolatedTransportFactory()
        val isolatedVpn = vpn.createIsolatedSession(isolatedTransport)
        var adopted = false
        val release = {
            isolatedVpn.clear()
            if (!adopted) isolatedTransport.close()
        }
        try {
            when (val auth = isolatedVpn.ensureAuthenticated()) {
                is CampusWebVpnAuthResult.Failed -> {
                    vpn.adoptLatchedFailureFrom(isolatedVpn)
                    throw PhyVlabWebVpnAuthException(auth.reason.userMessage)
                }
                CampusWebVpnAuthResult.Ready -> Unit
            }
            val bridge = object : SchoolHttpTransport {
                override suspend fun execute(request: SchoolHttpRequest) = isolatedVpn.requestViaWebVpn(request)
                override suspend fun executeWithoutRedirects(request: SchoolHttpRequest) = isolatedVpn.requestViaWebVpn(request)
                override fun clearSession() = isolatedTransport.clearSession()
            }
            return prepareManualLoginInternal(
                isolated = bridge,
                close = release,
                skipAdopt = true,
                onWebVpnSuccess = { account ->
                    if (adoptOnSuccess) {
                        val newGeneration = vpn.adoptAuthenticatedTransport(isolatedTransport)
                        adopted = true
                        activeWebVpnSession = newGeneration to account.username
                        lastVerifiedSource = VerifiedSessionSource.WEBVPN_ADOPTED
                    } else {
                        lastVerifiedSource = VerifiedSessionSource.WEBVPN_ISOLATED
                    }
                },
            )
        } catch (e: Exception) {
            release()
            throw e
        }
    }

    internal suspend fun prepareManualLogin(
        isolated: SchoolHttpTransport,
        close: () -> Unit,
    ): PhyVlabManualLogin = prepareManualLoginInternal(isolated, close, skipAdopt = false)

    private suspend fun prepareManualLoginInternal(
        isolated: SchoolHttpTransport,
        close: () -> Unit,
        skipAdopt: Boolean,
        onWebVpnSuccess: (suspend (Credentials) -> Unit)? = null,
    ): PhyVlabManualLogin {
        try {
            val protocol = PhyVlabSessionProtocol(isolated, skipDirectSessionRestore = skipAdopt)
            val page = protocol.loadLoginPage()
            val body = page.bodyText()
            val requiresCaptcha = parseOffMain { phyVlabLoginRequiresCaptcha(body) }
            val captchaId = parseOffMain { parsePhyVlabCaptchaId(body) }
            if (requiresCaptcha) {
                captchaId ?: throw PhyVlabRemoteException(PhyVlabRemoteFailure.PARSE)
            } else if (parseOffMain { parsePhyVlabLoginForm(body) } == null) {
                throw PhyVlabRemoteException(PhyVlabRemoteFailure.PARSE)
            }
            return PhyVlabManualLogin(captchaId, close) { account, proof ->
                try {
                    if (captchaId != null) {
                        if (proof == null) {
                            // 设置页“校验账号”没有真实点选结果：与后台登录同一口径，先尝试静默打卡，
                            // 被拒或不可用时才把控制权交回人工面板。
                            val silent = PhyVlabCaptchaPolicy.SILENT_FIRST &&
                                protocol.trySilentCaptchaPass() is PhyVlabSilentCaptchaOutcome.Passed
                            if (!silent) return@PhyVlabManualLogin PhyVlabSessionResult.CaptchaRequired
                        } else {
                            val verified = isolated.executeWithoutRedirects(
                                SchoolHttpRequest(
                                    SchoolHttpMethod.POST,
                                    PHYVLAB_CAPTCHA_VERIFY_URL,
                                    headers = mapOf(
                                        "Referer" to PHYVLAB_LOGIN_URL,
                                        "Origin" to SchoolEndpoints.PHYVLAB_ORIGIN,
                                    ),
                                    rawBody = proof.toJson().encodeToByteArray(),
                                    rawBodyContentType = "application/json",
                                ),
                            )
                            val passed = verified.statusCode == 200 && parseOffMain {
                                runCatching {
                                    val json = Json.parseToJsonElement(verified.bodyText()) as? JsonObject
                                    (json?.get("ok") as? JsonPrimitive)?.let { !it.isString && it.booleanOrNull == true } == true
                                }.getOrDefault(false)
                            }
                            if (!passed) {
                                return@PhyVlabManualLogin if (verified.statusCode == 200) PhyVlabSessionResult.CaptchaRejected
                                else PhyVlabSessionResult.Failed(PhyVlabRemoteFailure.NETWORK)
                            }
                        }
                    }
                    when (val result = protocol.submitLogin(page, account, captchaVerified = captchaId != null)) {
                        is PhyVlabSessionResult.Ready -> {
                            if (skipAdopt) {
                                onWebVpnSuccess?.invoke(account)
                                result
                            } else {
                                val session = isolated.phyVlabSessionCookie()
                                when (session?.let { probeAndAdoptSession(it) }) {
                                    SessionProbe.READY -> {
                                        activeDirectSessionUsername = account.username
                                        lastVerifiedSource = VerifiedSessionSource.DIRECT_ADOPTED
                                        result
                                    }
                                    SessionProbe.UNAVAILABLE -> PhyVlabSessionResult.Failed(PhyVlabRemoteFailure.NETWORK, "manual-session-probe")
                                    SessionProbe.EXPIRED, null ->
                                        PhyVlabSessionResult.Failed(PhyVlabRemoteFailure.SESSION_EXPIRED, "manual-session-unconfirmed")
                                }
                            }
                        }
                        else -> result
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    PhyVlabSessionResult.Failed(PhyVlabRemoteFailure.NETWORK)
                }
            }
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    private suspend fun loadLoginPage(
        route: CampusWebVpnRoute = currentRoute(),
    ): SchoolHttpResponse {
        val login = executeRaw(PHYVLAB_LOGIN_URL, referer = PHYVLAB_HOME_URL, route = route)
        // Moodle/反向代理有时会先把登录入口规范化到带语言或 redirect 参数的地址。
        val page = if (login.statusCode in 300..399) followHandshake(login, route = route) else login
        if (page.statusCode !in 200..299) {
            throw PhyVlabRemoteException(PhyVlabRemoteFailure.NETWORK)
        }
        return page
    }

    private suspend fun submitLogin(
        loginPage: SchoolHttpResponse,
        account: Credentials,
        captchaVerified: Boolean = false,
        route: CampusWebVpnRoute = currentRoute(),
    ): PhyVlabSessionResult {
        if (!account.isValid) return PhyVlabSessionResult.AccountRequired
        if (!captchaVerified && parseOffMain { phyVlabLoginRequiresCaptcha(loginPage.bodyText()) }) {
            return PhyVlabSessionResult.CaptchaRequired
        }
        val fields = parseOffMain { parsePhyVlabLoginForm(loginPage.bodyText()) }
            ?: return PhyVlabSessionResult.Failed(PhyVlabRemoteFailure.PARSE, detail = "login-form-missing")
        val submitted = try {
            executeNoRedirect(
                SchoolHttpRequest(
                    method = SchoolHttpMethod.POST,
                    url = PHYVLAB_LOGIN_URL,
                    headers = mapOf(
                        "Referer" to PHYVLAB_LOGIN_URL,
                        "Origin" to SchoolEndpoints.PHYVLAB_ORIGIN,
                    ),
                    formFields = fields + mapOf(
                        "username" to account.username,
                        "password" to account.password,
                    ),
                ),
                route = route,
            )
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            throw PhyVlabRemoteException(PhyVlabRemoteFailure.NETWORK)
        }
        phyVlabDebug("login POST -> ${submitted.statusCode}")
        val landing = if (submitted.statusCode in 300..399) followHandshake(submitted, route = route) else submitted
        val marks = parseOffMain { landing.pageMarks() }
        if (marks.authenticated) return PhyVlabSessionResult.Ready(PHYVLAB_HOME_URL)
        if (marks.phyVlabLoginPage) return loginRejection(landing)

        // 登录后的落地页可能只是无导航的中间页；再探测一次“我的课程”确认登录态。
        val probe = executeRaw(PHYVLAB_COURSES_URL, referer = landing.finalUrl, route = route)
        val settled = if (probe.statusCode in 300..399) followHandshake(probe, route = route) else probe
        val settledMarks = parseOffMain { settled.pageMarks() }
        phyVlabDebug(
            "login landing ${safePhyVlabEndpoint(settled.finalUrl)} " +
                "auth=${settledMarks.authenticated} loginPage=${settledMarks.phyVlabLoginPage}",
        )
        return when {
            settledMarks.authenticated -> PhyVlabSessionResult.Ready(PHYVLAB_HOME_URL)
            settledMarks.phyVlabLoginPage -> loginRejection(settled)
            else -> PhyVlabSessionResult.Failed(PhyVlabRemoteFailure.SESSION_EXPIRED, detail = "phyvlab-session-unconfirmed")
        }
    }

    private suspend fun loginRejection(page: SchoolHttpResponse): PhyVlabSessionResult = parseOffMain {
        val html = page.bodyText()
        val message = Ksoup.parse(html).select("[role=alert], #loginerrormessage").text()
        when {
            "登录无效" in message || "Invalid login" in message -> PhyVlabSessionResult.CredentialsRejected
            phyVlabLoginRequiresCaptcha(html) -> PhyVlabSessionResult.CaptchaRequired
            else -> PhyVlabSessionResult.Failed(PhyVlabRemoteFailure.SESSION_EXPIRED, "login-result-unconfirmed")
        }
    }

    /** 依次处理 Moodle 的 303 跳转（testsession、wantsurl），只在 phyvlab 内跟随。 */
    private suspend fun followHandshake(
        first: SchoolHttpResponse,
        route: CampusWebVpnRoute = currentRoute(),
    ): SchoolHttpResponse {
        var current = first
        repeat(MAX_HOPS) {
            if (current.statusCode !in 300..399) return current
            val location = current.header("Location")?.trim().orEmpty()
            if (location.isEmpty()) return current
            val target = resolveAllowedTarget(current.finalUrl, location)
                ?: throw PhyVlabRemoteException(PhyVlabRemoteFailure.SESSION_EXPIRED)
            current = executeRaw(url = target, referer = current.finalUrl, route = route)
            if (current.statusCode !in 300..399) return current
        }
        return current
    }

    private suspend fun executeRaw(
        url: String,
        referer: String,
        route: CampusWebVpnRoute = currentRoute(),
    ): SchoolHttpResponse = try {
        val request = SchoolHttpRequest(
            method = SchoolHttpMethod.GET,
            url = url,
            headers = mapOf(
                "Accept" to "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8",
                "Referer" to referer,
            ),
        )
        val response = executeNoRedirect(request, route = route)
        phyVlabDebug(
            "raw GET ${safePhyVlabEndpoint(url)} -> ${response.statusCode} " +
                "${safePhyVlabEndpoint(response.finalUrl)} bytes=${response.body.size}",
        )
        response
    } catch (error: kotlinx.coroutines.CancellationException) {
        throw error
    } catch (error: Exception) {
        phyVlabDebug("raw GET ${safePhyVlabEndpoint(url)} -> exception")
        throw PhyVlabRemoteException(PhyVlabRemoteFailure.NETWORK, error)
    }
}

private suspend fun SchoolHttpTransport.phyVlabSessionCookie(): PhyVlabLoginSession? =
    sessionCookiesFor(PHYVLAB_COURSES_URL).singleOrNull {
        it.name == "MoodleSession" && it.domain == PHYVLAB_HOST && it.secure && it.path == "/"
    }?.let { PhyVlabLoginSession.fromCookie(it.value) }

private fun resolveAllowedTarget(base: String, location: String): String? {
    if (location.any(Char::isISOControl) || '#' in location) return null
    val parsed = runCatching {
        // takeFrom 会把 Location 的查询追加到旧查询后面；先清空，避免 testsession 等参数串到下一跳。
        URLBuilder(Url(base)).apply { parameters.clear() }.takeFrom(location).build()
    }.getOrNull() ?: return null
    if (parsed.protocol.name != "https") return null
    if (parsed.host == PHYVLAB_HOST && (parsed.port == 443 || parsed.port == 0)) {
        return parsed.toString()
    }
    return null
}

private fun phyVlabLoginRequiresCaptcha(html: String): Boolean =
    Ksoup.parse(html).selectFirst("form#login #aliyun-captcha-element") != null ||
        "/login/captcha_verify.php" in html

internal fun parsePhyVlabCaptchaId(html: String): String? {
    if (!phyVlabLoginRequiresCaptcha(html)) return null
    return Regex("""initAlicom4\s*\(\s*\{\s*captchaId\s*:\s*['"]([a-fA-F0-9]{32})['"]""")
        .find(html)?.groupValues?.get(1)
}

/** Moodle 登录表单：保留 logintoken/anchor 等隐藏字段，账号密码由调用方填入。 */
internal fun parsePhyVlabLoginForm(html: String): Map<String, String>? {
    val form = Ksoup.parse(html).selectFirst("form#login") ?: return null
    val action = form.attr("action")
    if (action.isNotBlank() && resolveAllowedTarget(PHYVLAB_LOGIN_URL, action)?.substringBefore('?') != PHYVLAB_LOGIN_URL) {
        return null
    }
    if (form.selectFirst("input[name=username]") == null || form.selectFirst("input[name=password]") == null) return null
    val fields = form.select("input[type=hidden][name]").associate { it.attr("name") to it.attr("value") }
    if (fields["logintoken"].isNullOrBlank()) return null
    return fields
}

/** 已登录页面右上角菜单里的注销链接（带 sesskey），只接受 phyvlab 自己的地址。 */
internal fun parsePhyVlabLogoutUrl(html: String): String? =
    Ksoup.parse(html).select("a[href*='/login/logout.php']")
        .asSequence()
        .mapNotNull { resolveAllowedTarget(PHYVLAB_LOGIN_URL, it.attr("href")) }
        .firstOrNull { Url(it).parameters["sesskey"].orEmpty().isNotBlank() }

/** 握手页面的登录态标记：一次在后台算齐，调试日志与判断共用，不再逐项重复解析整页。 */
private class PhyVlabPageMarks(
    val authenticated: Boolean,
    val phyVlabLoginPage: Boolean,
)

private fun SchoolHttpResponse.pageMarks(): PhyVlabPageMarks {
    val body = bodyText()
    return PhyVlabPageMarks(
        authenticated = isPhyVlabAuthenticatedPage(finalUrl, body),
        phyVlabLoginPage = looksLikePhyVlabLoginPage(body),
    )
}

private fun isPhyVlabAuthenticatedPage(url: String, html: String): Boolean {
    if (!url.startsWith(SchoolEndpoints.PHYVLAB_ORIGIN)) return false
    val doc = Ksoup.parse(html)
    val logout = doc.selectFirst("a[href*='/login/logout.php']") != null
    // “我的课程/个人主页”链接在访客页也可能出现，不能单独作为登录态凭据；
    // Moodle 登录后的全局菜单会稳定提供退出链接。
    val userMenu = doc.selectFirst("[data-region='usermenu'], a[href='/user/profile.php']") != null
    val body = doc.title() + " " + doc.text()
    val confirmedLoggedIn = "您已经以" in body && "身份登录" in body
    return logout || userMenu || confirmedLoggedIn
}

private fun looksLikePhyVlabLoginPage(html: String): Boolean {
    val document = Ksoup.parse(html)
    return document.selectFirst("a[href*='/auth/oauth2/login.php']") != null ||
        document.selectFirst("form[action*='/login/index.php']") != null ||
        (document.text().contains("用户名或邮箱") && document.text().contains("密码"))
}

private const val MAX_HOPS = 12

internal class PhyVlabWebVpnAuthException(val userMessage: String) : Exception(userMessage)

/** 仅透传面向用户的中文失败原因，粗粒度 ASCII 诊断标签回退到调用方文案。 */
internal fun phyVlabFailureMessage(detail: String?, fallback: String): String =
    detail?.trim()?.takeIf { text -> text.isNotEmpty() && text.any { it.code > 0x7F } } ?: fallback


internal class PhyVlabManualLogin(
    val captchaId: String?,
    val close: () -> Unit,
    private val submit: suspend (Credentials, PhyVlabCaptchaProof?) -> PhyVlabSessionResult,
) {
    private val submitted = Mutex()

    suspend fun complete(account: Credentials, proof: PhyVlabCaptchaProof? = null): PhyVlabSessionResult {
        if (!submitted.tryLock()) return PhyVlabSessionResult.CaptchaRejected
        return submit(account, proof)
    }
}

/**
 * 学校打卡接口的响应判定。放行口径与登录页 JS 完全一致：只看 `ok === true`；
 * `degraded` 只用于日志与文案，不作为额外门槛（学校改字段名时不能误判成“需要人工”）。
 */
internal data class PhyVlabSilentCaptchaVerdict(
    val ok: Boolean,
    val degraded: Boolean?,
    val message: String?,
)

internal fun parsePhyVlabSilentCaptchaVerdict(body: String): PhyVlabSilentCaptchaVerdict? {
    if (body.length > 8192) return null
    val json = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
    val ok = (json["ok"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: return null
    val degraded = (json["degraded"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
    val message = (json["msg"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.take(120)
    return PhyVlabSilentCaptchaVerdict(ok = ok, degraded = degraded, message = message)
}

internal class PhyVlabCaptchaProof private constructor(private val fields: JsonObject) {
    fun toJson(): String = fields.toString()
    override fun toString(): String = "PhyVlabCaptchaProof(<redacted>)"

    companion object {
        private val names = setOf("lot_number", "captcha_output", "pass_token", "gen_time")

        fun parse(value: String): PhyVlabCaptchaProof? {
            if (value.length > 8192) return null
            val json = runCatching { Json.parseToJsonElement(value) as? JsonObject }.getOrNull() ?: return null
            if (json.keys != names || json.values.any { it !is JsonPrimitive || !it.isString || it.content.isBlank() }) return null
            return PhyVlabCaptchaProof(json)
        }
    }
}
