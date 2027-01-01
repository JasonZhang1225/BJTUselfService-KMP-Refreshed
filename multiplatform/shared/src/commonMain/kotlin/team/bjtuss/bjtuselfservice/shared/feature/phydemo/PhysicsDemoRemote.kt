package team.bjtuss.bjtuselfservice.shared.feature.phydemo

import com.fleeksoft.ksoup.Ksoup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.network.CampusWebVpnAuthResult
import team.bjtuss.bjtuselfservice.shared.network.CampusWebVpnRoute
import team.bjtuss.bjtuselfservice.shared.network.CampusWebVpnSession
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpMethod
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.isCampusConnectivityFailure
import team.bjtuss.bjtuselfservice.shared.network.parseOffMain

data class PhysicsDemoFetchResult(
    val bookings: List<PhysicsDemoBooking>,
    val viaWebVpn: Boolean = false,
)

/** Read-only integration. The login POST is the only write request. */
class PhysicsDemoRemote internal constructor(
    private val transport: SchoolHttpTransport,
    private val webVpn: CampusWebVpnSession? = null,
) {
    constructor(transport: SchoolHttpTransport) : this(transport, null)

    suspend fun fetch(credentials: Credentials): List<PhysicsDemoBooking> = fetchWithRoute(credentials).bookings

    suspend fun fetchWithRoute(credentials: Credentials): PhysicsDemoFetchResult {
        suspend fun request(
            route: CampusWebVpnRoute,
            method: SchoolHttpMethod,
            path: String,
            fields: Map<String, String> = emptyMap(),
            retryable: Boolean = method == SchoolHttpMethod.GET,
        ): String {
            require(path in listOf("login", "appointment/"))
            val req = SchoolHttpRequest(
                method,
                "$DEMO_ORIGIN$DEMO_PREFIX$path",
                headers = mapOf("Cache-Control" to "no-cache", "Referer" to "$DEMO_ORIGIN${DEMO_PREFIX}login"),
                formFields = fields,
                retryable = retryable,
            )
            val response = if (route == CampusWebVpnRoute.WEBVPN && webVpn != null) {
                webVpn.requestViaWebVpn(req)
            } else {
                transport.executeWithoutRedirects(req)
            }
            if (response.statusCode in 300..399) {
                val target = response.header("Location").orEmpty()
                if (method == SchoolHttpMethod.POST && (target.startsWith(DEMO_PREFIX) || target.startsWith("$DEMO_ORIGIN$DEMO_PREFIX"))) return ""
                throw PhysicsDemoFailure("演示实验登录失效，请检查独立账号和密码。")
            }
            if (response.statusCode !in 200..299) throw PhysicsDemoFailure("演示实验系统暂时不可用。")
            // WebVPN 共享票据下若 POST 登录返回 200 而非跳转，说明凭据未通过，不得继续读旧会话预约页。
            if (route == CampusWebVpnRoute.WEBVPN && method == SchoolHttpMethod.POST) {
                throw PhysicsDemoFailure("演示实验登录失效，请检查独立账号和密码。")
            }
            return response.bodyText()
        }

        // 只在无凭据的登录页 GET 阶段决定通道；选定后 POST 登录与读取均锁定同一通道，不重放密码。
        var selectedRoute: CampusWebVpnRoute? = null
        var loginHtml: String? = null
        if (webVpn?.isCampusLikelyUnreachable() != true) {
            transport.clearPhysicsDemoSession()
            val directHtml = try {
                val timeoutMs = webVpn?.directProbeTimeoutMillis
                if (timeoutMs != null) {
                    withTimeoutOrNull(timeoutMs) {
                        request(CampusWebVpnRoute.DIRECT, SchoolHttpMethod.GET, "login", retryable = false)
                    }
                } else {
                    request(CampusWebVpnRoute.DIRECT, SchoolHttpMethod.GET, "login", retryable = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (webVpn != null && e.isCampusConnectivityFailure()) null
                else throw e
            }
            if (directHtml != null) {
                webVpn?.markCampusReachable()
                selectedRoute = CampusWebVpnRoute.DIRECT
                loginHtml = directHtml
            } else if (webVpn != null) {
                webVpn.markCampusUnreachable()
            } else {
                throw PhysicsDemoFailure("连接超时，请检查网络后重试。")
            }
        }
        if (selectedRoute == null) {
            val vpn = webVpn ?: throw PhysicsDemoFailure("连接超时，请检查网络后重试。")
            when (val auth = vpn.ensureAuthenticated()) {
                is CampusWebVpnAuthResult.Failed -> throw PhysicsDemoFailure(auth.reason.userMessage)
                CampusWebVpnAuthResult.Ready -> {
                    loginHtml = try {
                        withTimeoutOrNull(10_000L) {
                            request(CampusWebVpnRoute.WEBVPN, SchoolHttpMethod.GET, "login", retryable = false)
                        } ?: throw PhysicsDemoFailure("通过 WebVPN 连接演示实验超时，请稍后重试。")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: PhysicsDemoFailure) {
                        throw e
                    } catch (_: Exception) {
                        throw PhysicsDemoFailure("通过 WebVPN 连接演示实验失败，请稍后重试。")
                    }
                    selectedRoute = CampusWebVpnRoute.WEBVPN
                }
            }
        }

        val route = selectedRoute
        val doc = Ksoup.parse(loginHtml!!)
        val form = doc.selectFirst("form") ?: throw PhysicsDemoFailure("未找到演示实验登录表单。")
        val action = form.attr("action")
        if ((action != "${DEMO_PREFIX}login" && action != "$DEMO_ORIGIN${DEMO_PREFIX}login") ||
            !form.attr("method").equals("post", ignoreCase = true) || form.selectFirst("input[name=username]") == null ||
            form.selectFirst("input[name=password]") == null
        ) throw PhysicsDemoFailure("演示实验登录表单发生变化。")
        val fields = form.select("input[type=hidden][name]").associate { it.attr("name") to it.attr("value") }.toMutableMap()
        fields["username"] = credentials.username
        fields["password"] = credentials.password
        request(route, SchoolHttpMethod.POST, "login", fields)
        val appointments = request(route, SchoolHttpMethod.GET, "appointment/")
        val bookings = parseOffMain { parsePhysicsDemoBookings(appointments) }
        return PhysicsDemoFetchResult(bookings, viaWebVpn = route == CampusWebVpnRoute.WEBVPN)
    }
}
