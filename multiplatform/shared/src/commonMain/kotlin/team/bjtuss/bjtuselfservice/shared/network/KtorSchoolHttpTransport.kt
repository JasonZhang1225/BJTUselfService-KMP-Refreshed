package team.bjtuss.bjtuselfservice.shared.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import team.bjtuss.bjtuselfservice.shared.logging.SyncTiming
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineName
import io.ktor.client.plugins.cookies.AcceptAllCookiesStorage
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.plugins.UserAgent
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.headers
import io.ktor.client.request.request
import io.ktor.client.request.prepareGet
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readAvailable
import io.ktor.util.date.GMTDate
import io.ktor.http.ContentType
import io.ktor.http.Cookie
import io.ktor.http.HttpMethod
import io.ktor.http.Headers as KtorHeaders
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.Url
import io.ktor.http.content.ByteArrayContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import team.bjtuss.bjtuselfservice.shared.logging.AppLog

expect fun schoolHttpEngineFactory(): HttpClientEngineFactory<*>

fun createSchoolHttpTransport(): SchoolHttpTransport = KtorSchoolHttpTransport(
    engineFactory = schoolHttpEngineFactory(),
)

class KtorSchoolHttpTransport(
    private val engineFactory: HttpClientEngineFactory<*>,
    private val hostPolicy: (String) -> HostRequestPolicy = ::defaultHostRequestPolicy,
) : SchoolHttpTransport {
    @Volatile
    private var cookieStorage = AcceptAllCookiesStorage()
    private val phyVlabSessionMutex = Mutex()
    private var phyVlabSessionGeneration = 0L
    private var client = newClient(cookieStorage, sessionScoped = true)
    private var rawClient = newClient(cookieStorage, sessionScoped = true, followRedirects = false)
    /**
     * 公开页旁路：无 Cookie、不进 network gates、更短超时。
     * 仅用于 bksy 校历等不依赖登录的页面；切勿用它拉 aa/CAS。
     */
    private val publicClient = newClient(AcceptAllCookiesStorage(), sessionScoped = false)
    // Ktor 3.5.1 protects its Cookie storage with an internal mutex. Bound network
    // concurrency per service instead of holding one lock across every HTTP request.
    // 各主机策略见 [defaultHostRequestPolicy]：aa 限流必须串行并退避，CAS 串行，智慧教学放宽。
    private val gateRegistry = Mutex()
    private val serviceGates = mutableMapOf<String, HostRequestGate>()
    private val physicsLabRequests = HostRequestGate(HostRequestPolicy(maxConcurrent = 2))
    private val physicsDemoRequests = HostRequestGate(HostRequestPolicy(maxConcurrent = 1))
    private val webVpnRequests = HostRequestGate(defaultHostRequestPolicy(CampusWebVpn.HOST))
    private suspend fun gateFor(request: SchoolHttpRequest): HostRequestGate {
        val host = Url(request.url).host
        return gateRegistry.withLock {
            serviceGates.getOrPut(host) { HostRequestGate(hostPolicy(host)) }
        }
    }
    private var physicsLabClient = newClient(AcceptAllCookiesStorage(), sessionScoped = true, followRedirects = false)
    private var physicsDemoClient = newClient(AcceptAllCookiesStorage(), sessionScoped = true, followRedirects = false)
    // WebVPN 会话与 MIS/直连物理 Cookie 罐完全隔离，仅驻内存。
    @Volatile
    private var webVpnClient = newClient(AcceptAllCookiesStorage(), sessionScoped = true, followRedirects = false)

    companion object {
        /**
         * 与原 Android App 登录请求一致的浏览器标识。学校 CAS 对缺少
         * 浏览器 User-Agent 的验证码提交会判定“认证码错误”，必须保留。
         */
        const val SCHOOL_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36 Edg/142.0.0.0"
    }

    override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse =
        executeTimed(request, "school", gateFor(request)) { client }

    override suspend fun stream(
        request: SchoolHttpRequest,
        onHeaders: suspend (SchoolHttpResponse) -> Unit,
        onChunk: suspend (ByteArray) -> Unit,
    ) {
        require(request.method == SchoolHttpMethod.GET)
        gateFor(request).run(request) {
            client.prepareGet(request.url) {
                timeout { requestTimeoutMillis = LARGE_TRANSFER_REQUEST_TIMEOUT_MILLIS }
                headers { request.headers.forEach { (name, value) -> append(name, value) } }
            }.execute { response ->
                val metadata = SchoolHttpResponse(
                    statusCode = response.status.value,
                    finalUrl = response.call.request.url.toString(),
                    headers = response.headers.entries().associate { it.key to it.value },
                    body = byteArrayOf(),
                )
                onHeaders(metadata)
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = channel.readAvailable(buffer, 0, buffer.size)
                    if (count == -1) break
                    if (count > 0) onChunk(buffer.copyOf(count))
                }
                metadata
            }
        }
    }

    override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse =
        if (Url(request.url).host in setOf("wlsy.bjtu.edu.cn", "59.64.5.228")) {
            require(request.url in setOf(
                "http://wlsy.bjtu.edu.cn/", "http://wlsy.bjtu.edu.cn/Student/Teach/Course/CourseResult.aspx",
                "http://59.64.5.228/", "http://59.64.5.228/Student/Teach/Course/CourseResult.aspx",
            ))
            require(request.method == SchoolHttpMethod.GET || request.url.endsWith("/"))
            executeTimed(request, "physics-lab", physicsLabRequests) { physicsLabClient }
        } else if (Url(request.url).host == "physpace.bjtu.edu.cn") {
            require(request.url in setOf("https://physpace.bjtu.edu.cn:8089/phydemo/login", "https://physpace.bjtu.edu.cn:8089/phydemo/appointment/"))
            require(request.method == SchoolHttpMethod.GET || request.url.endsWith("/login"))
            executeTimed(request, "physics-demo", physicsDemoRequests) { physicsDemoClient }
        } else if (Url(request.url).host.equals(CampusWebVpn.HOST, ignoreCase = true)) {
            require(CampusWebVpn.isAllowedWebVpnRequest(request))
            executeTimed(request, "campus-webvpn", webVpnRequests) { webVpnClient }
        } else executeTimed(request, "school-no-redirect", gateFor(request)) { rawClient }

    override suspend fun executePublic(request: SchoolHttpRequest): SchoolHttpResponse =
        // Public pages remain outside authenticated service gates.
        executeTimed(request, "public", null) { publicClient }

    private suspend fun executeTimed(request: SchoolHttpRequest, lane: String, gate: HostRequestGate?, httpClient: () -> HttpClient): SchoolHttpResponse {
        if (SyncTiming.sink == null) {
            return if (gate == null) executeOn(httpClient(), request)
            else gate.run(request) { executeOn(httpClient(), request) }
        }
        val id = SyncTiming.nextId()
        val queued = TimeSource.Monotonic.markNow()
        val module = currentCoroutineContext()[CoroutineName]?.name ?: "unscoped"
        val label = "id=$id module=$module lane=$lane host=${Url(request.url).host} method=${request.method}"
        SyncTiming.record("request-queued $label")
        val operation: suspend () -> SchoolHttpResponse = {
            val wait = queued.elapsedNow().inWholeMilliseconds
            val start = TimeSource.Monotonic.markNow()
            SyncTiming.record("request-start $label wait_ms=$wait")
            var result = "failed"
            try {
                executeOn(httpClient(), request).also { result = "http-${it.statusCode}" }
            } catch (error: CancellationException) { result = "cancelled"; throw error }
            // Class name only: messages may carry URLs or response details.
            catch (error: Exception) { result = "error-${error::class.simpleName}"; throw error }
            finally {
                SyncTiming.record("request-end $label wait_ms=$wait request_ms=${start.elapsedNow().inWholeMilliseconds} outcome=$result")
            }
        }
        return if (gate == null) operation() else gate.run(request, operation)
    }

    override fun close() {
        client.close()
        rawClient.close()
        physicsLabClient.close()
        physicsDemoClient.close()
        webVpnClient.close()
        publicClient.close()
    }
    override fun clearPhysicsDemoSession() {
        physicsDemoClient.close()
        physicsDemoClient = newClient(AcceptAllCookiesStorage(), sessionScoped = true, followRedirects = false)
    }

    override fun clearWebVpnSession() {
        val previous = webVpnClient
        webVpnClient = newClient(AcceptAllCookiesStorage(), sessionScoped = true, followRedirects = false)
        previous.close()
    }

    override fun clearSession() {
        client.close()
        rawClient.close()
        physicsLabClient.close()
        physicsDemoClient.close()
        clearWebVpnSession()
        physicsLabClient = newClient(AcceptAllCookiesStorage(), sessionScoped = true, followRedirects = false)
        physicsDemoClient = newClient(AcceptAllCookiesStorage(), sessionScoped = true, followRedirects = false)
        cookieStorage = AcceptAllCookiesStorage()
        client = newClient(cookieStorage, sessionScoped = true)
        rawClient = newClient(cookieStorage, sessionScoped = true, followRedirects = false)
    }

    private suspend fun executeOn(
        httpClient: HttpClient,
        request: SchoolHttpRequest,
    ): SchoolHttpResponse {
        try {
            val response = httpClient.request(request.url) {
                method = when (request.method) {
                    SchoolHttpMethod.GET -> HttpMethod.Get
                    SchoolHttpMethod.POST -> HttpMethod.Post
                }
                if (request.largeTransfer) {
                    // 30 秒整体上限会截断几十 MB 的课件；只放宽整体时长，socket 超时仍沿用客户端配置。
                    timeout { requestTimeoutMillis = LARGE_TRANSFER_REQUEST_TIMEOUT_MILLIS }
                }
                headers {
                    var hasAccept = false
                    var hasAcceptLanguage = false
                    request.headers.forEach { (name, value) ->
                        // 不透传手工 Host 头：Ktor 引擎会按当前目标 URL 生成精确 Host，
                        // 手工塞入 Host 在跨域重定向（如 aa -> sso）时会污染目标主机触发 400/403。
                        if (name.equals(HttpHeaders.Host, ignoreCase = true)) return@forEach
                        // ByteArrayContent 会根据 rawBodyContentType 写入 Content-Type；
                        // 跳过调用方重复提供的同名头，避免 Ktor 合并出两个 Content-Type。
                        if (request.rawBody != null && name.equals(HttpHeaders.ContentType, ignoreCase = true)) {
                            return@forEach
                        }
                        if (name.equals(HttpHeaders.Accept, ignoreCase = true)) hasAccept = true
                        if (name.equals(HttpHeaders.AcceptLanguage, ignoreCase = true)) hasAcceptLanguage = true
                        append(name, value)
                    }
                    if (!hasAcceptLanguage) {
                        append(HttpHeaders.AcceptLanguage, DEFAULT_ACCEPT_LANGUAGE)
                    }
                    if (!hasAccept && request.method == SchoolHttpMethod.GET) {
                        append(HttpHeaders.Accept, DEFAULT_NAVIGATION_ACCEPT)
                    }
                }
                if (request.rawBody != null) {
                    setBody(
                        ByteArrayContent(
                            bytes = request.rawBody,
                            contentType = ContentType.parse(request.rawBodyContentType),
                        ),
                    )
                } else if (request.multipartFiles.isNotEmpty()) {
                    setBody(
                        MultiPartFormDataContent(
                            formData {
                                request.formFields.forEach { (name, value) ->
                                    append(name, value)
                                }
                                request.multipartFiles.forEach { file ->
                                    append(
                                        file.fieldName,
                                        file.bytes,
                                        KtorHeaders.build {
                                            append(
                                                HttpHeaders.ContentDisposition,
                                                "filename=\"${file.fileName.safeMultipartFileName()}\"",
                                            )
                                            append(HttpHeaders.ContentType, file.contentType)
                                        },
                                    )
                                }
                            },
                        ),
                    )
                } else if (request.formFields.isNotEmpty()) {
                    setBody(
                        FormDataContent(
                            Parameters.build {
                                request.formFields.forEach { (name, value) -> append(name, value) }
                            },
                        ),
                    )
                }
            }
            return SchoolHttpResponse(
                statusCode = response.status.value,
                finalUrl = response.call.request.url.toString(),
                headers = response.headers.entries().associate { it.key to it.value },
                body = response.bodyAsBytes(),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            // 只记录可定位问题的形状信息：异常类型+分类、方法、脱敏 URL、是否 multipart、
            // 文件字节数。不记录文件名、正文、Cookie 或会话值。
            val failureKind = error.classifyNetworkFailure()
            AppLog.d(
                "SchoolHttp",
                "SchoolHttpRequest failed: kind=$failureKind method=${request.method} " +
                    "url=${safeEndpointLabel(request.url)} " +
                    "multipart=${request.multipartFiles.isNotEmpty()} " +
                    "bytes=${request.multipartFiles.sumOf { it.bytes.size }} " +
                    "cause=${error::class.simpleName}: ${error.message?.take(160)}",
            )
            throw SchoolNetworkException("School request failed ($failureKind)", error)
        }
    }

    override suspend fun sessionCookiesFor(url: String): List<SchoolSessionCookie> =
        cookieStorage.get(Url(url)).map { cookie ->
                SchoolSessionCookie(
                    name = cookie.name,
                    value = cookie.value,
                    path = cookie.path ?: "/",
                    secure = cookie.secure,
                    domain = cookie.domain,
                )
            }

    override suspend fun adoptPhyVlabSession(
        session: PhyVlabLoginSession,
        verify: suspend (SchoolHttpResponse) -> Boolean,
    ): Boolean {
        val url = Url("${SchoolEndpoints.PHYVLAB_ORIGIN}/my/courses.php")
        val request = SchoolHttpRequest(SchoolHttpMethod.GET, url.toString())
        val (currentStorage, generation) = phyVlabSessionMutex.withLock {
            cookieStorage to phyVlabSessionGeneration
        }
        val candidate = AcceptAllCookiesStorage()
        candidate.addCookie(url, Cookie("MoodleSession", session.value, path = "/", secure = true, httpOnly = true))
        val verifier = newClient(candidate, sessionScoped = false, followRedirects = false)
        return try {
            val response = executeTimed(request, "phyvlab-manual-probe", gateFor(request)) { verifier }
            if (!verify(response)) return false
            val confirmed = candidate.get(url).singleOrNull {
                it.name == "MoodleSession" && it.path == "/" && it.secure &&
                    it.domain == url.host && PhyVlabLoginSession.fromCookie(it.value) != null
            } ?: return false
            phyVlabSessionMutex.withLock {
                currentCoroutineContext().ensureActive()
                if (currentStorage !== cookieStorage || generation != phyVlabSessionGeneration) {
                    return@withLock false
                }
                currentStorage.addCookie(url, confirmed)
                true
            }
        } finally {
            verifier.close()
        }
    }

    override suspend fun clearPhyVlabSession() {
        val url = Url(SchoolEndpoints.PHYVLAB_ORIGIN)
        phyVlabSessionMutex.withLock {
            phyVlabSessionGeneration += 1
            cookieStorage.addCookie(
                url,
                Cookie("MoodleSession", "", expires = GMTDate(0L), path = "/", secure = true, httpOnly = true),
            )
        }
    }

    private fun newClient(
        storage: AcceptAllCookiesStorage,
        sessionScoped: Boolean,
        followRedirects: Boolean = true,
    ): HttpClient = HttpClient(engineFactory) {
        this.followRedirects = followRedirects
        install(HttpCookies) {
            this.storage = storage
        }
        install(UserAgent) {
            agent = SCHOOL_USER_AGENT
        }
        install(HttpTimeout) {
            if (sessionScoped) {
                // 智慧教学平台在递归拉取课件资源树时响应较慢（真实观察到个别子
                // 文件夹请求触发默认超时）；给明文旧链路与常规请求留出足够余量。
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 30_000
            } else {
                // 公开页（如 bksy 校历）：代理下挂起时尽快失败，别拖业务 UI。
                requestTimeoutMillis = 8_000
                connectTimeoutMillis = 5_000
                socketTimeoutMillis = 8_000
            }
        }
    }
}

internal const val LARGE_TRANSFER_REQUEST_TIMEOUT_MILLIS = 15 * 60_000L
private const val DEFAULT_ACCEPT_LANGUAGE = "zh-CN,zh;q=0.9,en;q=0.8"
private const val DEFAULT_NAVIGATION_ACCEPT =
    "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"

private fun String.safeMultipartFileName(): String =
    substringAfterLast('/').substringAfterLast('\\').replace('"', '_').ifBlank { "upload.bin" }
