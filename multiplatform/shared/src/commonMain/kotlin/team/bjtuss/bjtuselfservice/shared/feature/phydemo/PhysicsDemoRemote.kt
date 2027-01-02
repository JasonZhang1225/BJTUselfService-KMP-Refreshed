package team.bjtuss.bjtuselfservice.shared.feature.phydemo

import com.fleeksoft.ksoup.Ksoup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.network.CampusWebVpnAuthResult
import team.bjtuss.bjtuselfservice.shared.network.CampusWebVpnRoute
import team.bjtuss.bjtuselfservice.shared.network.CampusWebVpnSession
import team.bjtuss.bjtuselfservice.shared.network.KtorSchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpMethod
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.isCampusConnectivityFailure
import team.bjtuss.bjtuselfservice.shared.network.parseOffMain
import team.bjtuss.bjtuselfservice.shared.network.schoolHttpEngineFactory

data class PhysicsDemoFetchResult(
    val bookings: List<PhysicsDemoBooking>,
    val viaWebVpn: Boolean = false,
)

/** Read-only integration. The login POST is the only write request. */
class PhysicsDemoRemote internal constructor(
    private val transport: SchoolHttpTransport,
    private val webVpn: CampusWebVpnSession? = null,
    private val isolatedTransportFactory: () -> SchoolHttpTransport = { KtorSchoolHttpTransport(schoolHttpEngineFactory()) },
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
            activeWebVpn: CampusWebVpnSession? = webVpn,
        ): String {
            require(path in listOf("login", "appointment/"))
            val req = SchoolHttpRequest(
                method,
                "$DEMO_ORIGIN$DEMO_PREFIX$path",
                headers = mapOf("Cache-Control" to "no-cache", "Referer" to "$DEMO_ORIGIN${DEMO_PREFIX}login"),
                formFields = fields,
                retryable = retryable,
            )
            val response = if (route == CampusWebVpnRoute.WEBVPN && activeWebVpn != null) {
                activeWebVpn.requestViaWebVpn(req)
            } else {
                transport.executeWithoutRedirects(req)
            }
            if (response.statusCode in 300..399) {
                val target = response.header("Location").orEmpty()
                if (method == SchoolHttpMethod.POST && (target.startsWith(DEMO_PREFIX) || target.startsWith("$DEMO_ORIGIN$DEMO_PREFIX"))) return ""
                if (route == CampusWebVpnRoute.WEBVPN &&
                    method == SchoolHttpMethod.GET &&
                    path == "login" &&
                    (target.startsWith(DEMO_PREFIX) || target.startsWith("$DEMO_ORIGIN$DEMO_PREFIX"))
                ) {
                    throw StaleDemoWebVpnSessionException()
                }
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
        var activeWebVpn: CampusWebVpnSession? = webVpn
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
        var isolatedTransport: SchoolHttpTransport? = null
        var isolatedVpn: CampusWebVpnSession? = null
        try {
            if (selectedRoute == null) {
                val vpn = webVpn ?: throw PhysicsDemoFailure("连接超时，请检查网络后重试。")
                when (val auth = vpn.ensureAuthenticated()) {
                    is CampusWebVpnAuthResult.Failed -> throw PhysicsDemoFailure(auth.reason.userMessage)
                    CampusWebVpnAuthResult.Ready -> {
                        val sharedLoginHtml = try {
                            withTimeoutOrNull(10_000L) {
                                request(CampusWebVpnRoute.WEBVPN, SchoolHttpMethod.GET, "login", retryable = false, activeWebVpn = vpn)
                            } ?: throw PhysicsDemoFailure("通过 WebVPN 连接演示实验超时，请稍后重试。")
                        } catch (_: StaleDemoWebVpnSessionException) {
                            null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: PhysicsDemoFailure) {
                            throw e
                        } catch (_: Exception) {
                            throw PhysicsDemoFailure("通过 WebVPN 连接演示实验失败，请稍后重试。")
                        }
                        if (sharedLoginHtml != null && parseOffMain { hasValidDemoLoginForm(sharedLoginHtml) }) {
                            loginHtml = sharedLoginHtml
                        } else {
                            // 共享 WebVPN 票据若残留旧演示实验登录导致登录页跳转或无表单，绝不把跳转当作已登录，
                            // 改为在未发送任何密码前切换到一次性独立 WebVPN 票据重新取登录表单。
                            vpn.existingLatchedFailure()?.let { throw PhysicsDemoFailure(it.userMessage) }
                            val freshTransport = isolatedTransportFactory()
                            isolatedTransport = freshTransport
                            val freshVpn = vpn.createIsolatedSession(freshTransport)
                            isolatedVpn = freshVpn
                            when (val freshAuth = freshVpn.ensureAuthenticated()) {
                                is CampusWebVpnAuthResult.Failed -> {
                                    vpn.adoptLatchedFailureFrom(freshVpn)
                                    throw PhysicsDemoFailure(freshAuth.reason.userMessage)
                                }
                                CampusWebVpnAuthResult.Ready -> Unit
                            }
                            loginHtml = try {
                                withTimeoutOrNull(10_000L) {
                                    request(
                                        CampusWebVpnRoute.WEBVPN,
                                        SchoolHttpMethod.GET,
                                        "login",
                                        retryable = false,
                                        activeWebVpn = freshVpn,
                                    )
                                } ?: throw PhysicsDemoFailure("通过 WebVPN 连接演示实验超时，请稍后重试。")
                            } catch (_: StaleDemoWebVpnSessionException) {
                                throw PhysicsDemoFailure("演示实验登录失效，请检查独立账号和密码。")
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: PhysicsDemoFailure) {
                                throw e
                            } catch (_: Exception) {
                                throw PhysicsDemoFailure("通过 WebVPN 连接演示实验失败，请稍后重试。")
                            }
                            activeWebVpn = freshVpn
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
            request(route, SchoolHttpMethod.POST, "login", fields, activeWebVpn = activeWebVpn)
            val appointments = request(route, SchoolHttpMethod.GET, "appointment/", activeWebVpn = activeWebVpn)
            val bookings = parseOffMain { parsePhysicsDemoBookings(appointments) }
            return PhysicsDemoFetchResult(bookings, viaWebVpn = route == CampusWebVpnRoute.WEBVPN)
        } finally {
            isolatedVpn?.clear()
            isolatedTransport?.close()
        }
    }

    private fun hasValidDemoLoginForm(html: String): Boolean {
        val doc = Ksoup.parse(html)
        val form = doc.selectFirst("form") ?: return false
        val action = form.attr("action")
        return (action == "${DEMO_PREFIX}login" || action == "$DEMO_ORIGIN${DEMO_PREFIX}login") &&
            form.attr("method").equals("post", ignoreCase = true) &&
            form.selectFirst("input[name=username]") != null &&
            form.selectFirst("input[name=password]") != null
    }
}

private class StaleDemoWebVpnSessionException : Exception()
