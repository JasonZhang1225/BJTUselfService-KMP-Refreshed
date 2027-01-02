package team.bjtuss.bjtuselfservice.shared.feature.physicslab

import com.fleeksoft.ksoup.Ksoup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDate
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.network.CampusWebVpnAuthResult
import team.bjtuss.bjtuselfservice.shared.network.CampusWebVpnRoute
import team.bjtuss.bjtuselfservice.shared.network.CampusWebVpnSession
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpMethod
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.isCampusConnectivityFailure

class PhysicsLabFailure(val userMessage: String) : Exception(userMessage)

data class PhysicsLabFetchResult(
    val labs: List<PhysicsLab>,
    val viaWebVpn: Boolean = false,
)

fun parsePhysicsLabs(html: String): List<PhysicsLab> {
    val doc = Ksoup.parse(html)
    if (doc.selectFirst("input[name$=tbPassword]") != null || doc.selectFirst("input[id$=tbPassword_I]") != null) {
        throw PhysicsLabFailure("账号或密码错误，或登录已失效。")
    }
    val table = doc.selectFirst("table[id$=ASPxGridViewCourseList_DXMainTable]")
        ?: throw PhysicsLabFailure("选课结果结构发生变化，保留上次缓存。")
    return table.select("tr").mapNotNull { row ->
        if (row.className().contains("EmptyDataRow", ignoreCase = true)) return@mapNotNull null
        val cells = row.children().filter { it.tagName() == "td" || it.tagName() == "th" }.map { it.text().trim() }
        if (cells.size < 4) {
            if (row.className().contains("DataRow", ignoreCase = true)) throw PhysicsLabFailure("实验数据缺少字段，保留上次缓存。")
            return@mapNotNull null
        }
        val dateText = cells[1]
        if (!Regex("20\\d{2}[/\\-]\\d{1,2}[/\\-]\\d{1,2}").matches(dateText)) {
            if (row.className().contains("DataRow", ignoreCase = true) || dateText.any(Char::isDigit)) {
                throw PhysicsLabFailure("实验日期无法识别，保留上次缓存。")
            }
            return@mapNotNull null
        }
        val pieces = dateText.split('/', '-').map { it.toInt() }
        val date = runCatching { LocalDate(pieces[0], pieces[1], pieces[2]) }.getOrNull()
            ?: throw PhysicsLabFailure("实验日期无法识别，保留上次缓存。")
        val period = cells[2].toIntOrNull()?.takeIf { it in 1..6 }
            ?: throw PhysicsLabFailure("实验时段无法识别，保留上次缓存。")
        if (cells[3].isBlank()) throw PhysicsLabFailure("实验名称缺失，保留上次缓存。")
        PhysicsLab(date, period, cells[3], cells.getOrElse(4) { "" }, cells.getOrElse(5) { "" }, physicsLabWeekCount(cells[3]))
    }.distinct()
}

class PhysicsLabRemote internal constructor(
    private val transport: SchoolHttpTransport,
    private val webVpn: CampusWebVpnSession? = null,
) {
    constructor(transport: SchoolHttpTransport) : this(transport, null)

    suspend fun fetch(credentials: Credentials): List<PhysicsLab> = fetchWithRoute(credentials).labs

    suspend fun fetchWithRoute(credentials: Credentials): PhysicsLabFetchResult {
        suspend fun request(
            origin: String,
            route: CampusWebVpnRoute,
            method: SchoolHttpMethod,
            url: String,
            fields: Map<String, String> = emptyMap(),
            retryable: Boolean = method == SchoolHttpMethod.GET,
        ): String {
            // 禁止自动跟随重定向，以免凭据或 Cookie 被发给其他系统。
            val req = SchoolHttpRequest(
                method,
                url,
                headers = mapOf("Cache-Control" to "no-cache", "Pragma" to "no-cache", "Referer" to "$origin/"),
                formFields = fields,
                retryable = retryable,
            )
            val response = if (route == CampusWebVpnRoute.WEBVPN && webVpn != null) {
                webVpn.requestViaWebVpn(req)
            } else {
                transport.executeWithoutRedirects(req)
            }
            if (response.statusCode in 300..399) {
                val location = response.header("Location").orEmpty()
                if (method != SchoolHttpMethod.POST ||
                    !(location.startsWith("/") && !location.startsWith("//") || location.startsWith("$origin/"))) {
                    throw PhysicsLabFailure("实验系统登录失效或跳转地址异常。")
                }
                // 登录 POST 的同域跳转无需访问；随后 GET 受保护选课结果验证登录。
                return ""
            }
            if (response.statusCode !in 200..299) throw PhysicsLabFailure("实验系统暂时不可用，请稍后重试。")
            val body = response.bodyText()
            // WebVPN 共享票据下旧会话可能仍留在服务端；若登录 POST 返回 200 登录表单，绝不能继续读旧结果页。
            if (route == CampusWebVpnRoute.WEBVPN &&
                method == SchoolHttpMethod.POST &&
                body.contains("tbPassword", ignoreCase = true)
            ) {
                throw PhysicsLabFailure("账号或密码错误，或登录已失效。")
            }
            return body
        }
        // 只在发送密码前选择端点与通道；主域名超时不能耗尽整个同步的 25 秒预算。
        var selectedOrigin: String? = null
        var selectedRoute = CampusWebVpnRoute.DIRECT
        var loginFields: Map<String, String>? = null
        var lastFailure: Exception? = null
        var lastHttpFailure: PhysicsLabFailure? = null
        var hadConnectivityFailure = false
        var sawCampusHttpError = false
        val directTimeoutMs = minOf(6_000L, webVpn?.directProbeTimeoutMillis ?: 6_000L)
        if (webVpn?.isCampusLikelyUnreachable() != true) {
            for (origin in physicsLabOrigins) {
                try {
                    val prepared = withTimeoutOrNull(directTimeoutMs) {
                        val doc = Ksoup.parse(
                            request(origin, CampusWebVpnRoute.DIRECT, SchoolHttpMethod.GET, "$origin/", retryable = false),
                        )
                        val form = doc.selectFirst("form") ?: throw PhysicsLabFailure("未找到实验系统登录表单。")
                        prepareLoginFields(form, credentials)
                    }
                    if (prepared != null) {
                        webVpn?.markCampusReachable()
                        selectedOrigin = origin
                        selectedRoute = CampusWebVpnRoute.DIRECT
                        loginFields = prepared
                        break
                    } else {
                        hadConnectivityFailure = true
                    }
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) {
                    if (e.isCampusConnectivityFailure()) hadConnectivityFailure = true
                    else {
                        sawCampusHttpError = true
                        if (e is PhysicsLabFailure) lastHttpFailure = e
                    }
                    lastFailure = e
                }
            }
        }
        if (selectedOrigin == null && webVpn != null &&
            (!sawCampusHttpError && (hadConnectivityFailure || webVpn.isCampusLikelyUnreachable()))
        ) {
            if (hadConnectivityFailure) webVpn.markCampusUnreachable()
            when (val auth = webVpn.ensureAuthenticated()) {
                is CampusWebVpnAuthResult.Failed -> throw PhysicsLabFailure(auth.reason.userMessage)
                CampusWebVpnAuthResult.Ready -> {
                    val origin = PHYSICS_LAB_ORIGIN
                    val prepared = try {
                        withTimeoutOrNull(10_000L) {
                            val doc = Ksoup.parse(
                                request(origin, CampusWebVpnRoute.WEBVPN, SchoolHttpMethod.GET, "$origin/", retryable = false),
                            )
                            val form = doc.selectFirst("form") ?: throw PhysicsLabFailure("未找到实验系统登录表单。")
                            prepareLoginFields(form, credentials)
                        } ?: throw PhysicsLabFailure("通过 WebVPN 连接实验系统超时，请稍后重试。")
                    } catch (e: CancellationException) { throw e
                    } catch (e: PhysicsLabFailure) { throw e
                    } catch (_: Exception) {
                        throw PhysicsLabFailure("通过 WebVPN 连接实验系统失败，请稍后重试。")
                    }
                    selectedOrigin = origin
                    selectedRoute = CampusWebVpnRoute.WEBVPN
                    loginFields = prepared
                }
            }
        }
        val origin = selectedOrigin ?: throw (lastHttpFailure ?: lastFailure ?: PhysicsLabFailure("连接超时，请检查网络后重试。"))
        // POST 及结果验证不在回退循环中，任何失败都不会向另一个端点或通道重放密码。
        request(origin, selectedRoute, SchoolHttpMethod.POST, "$origin/", loginFields!!)
        val labs = parsePhysicsLabs(
            request(origin, selectedRoute, SchoolHttpMethod.GET, "$origin/Student/Teach/Course/CourseResult.aspx"),
        )
        return PhysicsLabFetchResult(labs, viaWebVpn = selectedRoute == CampusWebVpnRoute.WEBVPN)
    }

    private fun prepareLoginFields(form: com.fleeksoft.ksoup.nodes.Element, credentials: Credentials): Map<String, String> {
        val fields = mutableMapOf<String, String>()
        form.select("input[name]").forEach { input ->
            val type = input.attr("type").lowercase()
            if (type !in listOf("submit", "button", "image", "file", "reset") &&
                (type !in listOf("checkbox", "radio") || input.hasAttr("checked"))) {
                fields[input.attr("name")] = input.attr("value")
            }
        }
        fun field(suffix: String): String = fields.keys.singleOrNull { it.endsWith(suffix) }
            ?: throw PhysicsLabFailure("实验系统登录表单发生变化。")
        fields[field("tbUserId")] = credentials.username
        fields[field("tbPassword")] = credentials.password
        fields[field("ASPxRadioButtonListType")] = "0"
        repeat(3) { fields[field("RB$it")] = if (it == 0) "C" else "U" }
        fields.getOrPut("__EVENTTARGET") { "" }
        fields.getOrPut("__EVENTARGUMENT") { "" }
        val submit = form.selectFirst("input[type=submit][name$=btnLogin]")
            ?: throw PhysicsLabFailure("未找到登录按钮。")
        fields[submit.attr("name")] = submit.attr("value").ifBlank { "登录" }
        return fields
    }
}
