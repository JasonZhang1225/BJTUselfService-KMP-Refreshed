package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.prepareGet
import io.ktor.client.request.header
import team.bjtuss.bjtuselfservice.shared.network.boundedBody
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * 公开数据源的取数边界。
 *
 * 同一份版本化 JSON 由正式公有后端（「交大自由行公有后端」flower-quotes-worker）的 V3
 * 入口返回；只通过 HTTP GET 返回纯数据，客户端不加载/执行任何远程代码。默认读取
 * [PUBLIC_DATA_REMOTE_URLS]；测试/离线场景可注入 [FixturePublicDataSourceFetcher]。
 * 生产构建绝不连接测试 Worker（bjtu-public-data-test / public-data-worker）。
 */
public sealed interface PublicDataSourceFetchResult {
    /** 返回了新的正文（或同一正文），并附带可选 ETag。 */
    public data class Updated(val body: String, val etag: String?) : PublicDataSourceFetchResult

    /** 服务端返回 304，本地缓存仍有效。 */
    public data class NotModified(val etag: String?) : PublicDataSourceFetchResult

    /** 面向用户的失败原因；不包含响应正文或凭据。 */
    public data class Failure(val reason: String) : PublicDataSourceFetchResult
}

/**
 * 公开数据源的取数器：只负责拿到原始 JSON 文本，校验、缓存与状态归 [PublicDataSourceRepository]。
 */
public interface PublicDataSourceFetcher {
    public suspend fun fetch(etag: String?): PublicDataSourceFetchResult
}

/**
 * 公开数据源的有序 HTTPS 地址（主自定义域名在前，`workers.dev` 长期兜底在后）。
 *
 * 统一由 [PUBLIC_BACKEND_ORIGINS] 派生，指向正式公有后端 flower-quotes-worker 的 V3 公开数据入口
 * （与 V1/V2 小花台词接口共用同一套域名优先级、独立 KV key `config:public-data`）；只读 GET，
 * 不发送任何 Cookie/凭据，不依赖 MIS 登录。测试 Worker 地址不得出现在生产默认配置中。
 */
internal const val PUBLIC_DATA_V3_PATH = "/v3/public-data.json"

internal const val PUBLIC_DATA_PRODUCTION_REMOTE_URL =
    "$PUBLIC_BACKEND_CUSTOM_ORIGIN$PUBLIC_DATA_V3_PATH"

internal val PUBLIC_DATA_REMOTE_URLS: List<String> = publicBackendUrls(PUBLIC_DATA_V3_PATH)

internal const val PUBLIC_DATA_FETCH_TIMEOUT_MS = 6_000L
internal const val PUBLIC_DATA_MAX_BODY_CHARS = PUBLIC_DATA_MAX_RAW_CHARS

private const val PUBLIC_DATA_ACCEPT = "application/json"

private fun createPublicDataHttpClient(): HttpClient = HttpClient {
    expectSuccess = false
    followRedirects = false
    install(HttpTimeout) {
        connectTimeoutMillis = 12_000
        requestTimeoutMillis = 30_000
        socketTimeoutMillis = 30_000
    }
}

/** 全 App 共享一个只读客户端；不随账号切换重复创建连接池。 */
internal val sharedPublicDataHttpClient: HttpClient by lazy { createPublicDataHttpClient() }

/** 设备级默认取数器：配置了远端地址就严格走 HTTPS，否则回退仓库 fixture。 */
internal fun defaultPublicDataSourceFetcher(): PublicDataSourceFetcher =
    if (PUBLIC_DATA_REMOTE_URLS.isEmpty()) {
        FixturePublicDataSourceFetcher()
    } else {
        HttpPublicDataSourceFetcher()
    }

/**
 * 原型取数器：返回仓库内脱敏 fixture。支持 ETag 语义（第二次相同 ETag 返回 304），
 * 可用于离线/待登录状态下的刷新路径与测试。
 */
internal class FixturePublicDataSourceFetcher(
    private val fixtureJson: String = PUBLIC_DATA_FIXTURE_V1_JSON,
    private val etag: String = PUBLIC_DATA_FIXTURE_V1_ETAG,
    private val failureReason: String? = null,
) : PublicDataSourceFetcher {
    override suspend fun fetch(etag: String?): PublicDataSourceFetchResult {
        failureReason?.let { return PublicDataSourceFetchResult.Failure(it) }
        return if (etag != null && etag == this.etag) {
            PublicDataSourceFetchResult.NotModified(this.etag)
        } else {
            PublicDataSourceFetchResult.Updated(body = fixtureJson, etag = this.etag)
        }
    }
}

/**
 * 只读 HTTP(S) 取数器：只接受 `https://` 地址、不跟随重定向、不发 Cookie/凭据、不执行响应中的任何代码。
 * 响应正文超过上限直接失败；格式与版本由仓库在后台线程严格校验。
 */
internal class HttpPublicDataSourceFetcher(
    private val client: HttpClient = sharedPublicDataHttpClient,
    private val urls: List<String> = PUBLIC_DATA_REMOTE_URLS,
    private val timeoutMillis: Long = PUBLIC_DATA_FETCH_TIMEOUT_MS,
) : PublicDataSourceFetcher {
    override suspend fun fetch(etag: String?): PublicDataSourceFetchResult {
        val usable = urls.map(String::trim).filter(String::isNotBlank).distinct()
        if (usable.isEmpty()) return PublicDataSourceFetchResult.Failure("公开数据源尚未配置地址")
        var lastError = "未知错误"
        var receivedUnavailable = false
        for (url in usable) {
            if (!url.startsWith("https://", ignoreCase = true)) {
                lastError = "地址必须使用 https"
                continue
            }
            try {
                val result = withTimeout(timeoutMillis) {
                    client.prepareGet(url) {
                        header(HttpHeaders.Accept, PUBLIC_DATA_ACCEPT)
                        if (etag != null) header(HttpHeaders.IfNoneMatch, etag)
                    }.execute { response ->
                        val status = response.status
                        val responseEtag = response.headers[HttpHeaders.ETag]?.takeIf(String::isNotBlank)
                        when {
                            status == HttpStatusCode.NotModified -> PublicDataSourceFetchResult.NotModified(responseEtag ?: etag)
                            status.isSuccess() -> {
                                val body = response.boundedBody(4 * PUBLIC_DATA_MAX_BODY_CHARS)?.decodeToString()
                                    ?: return@execute PublicDataSourceFetchResult.Failure("返回内容过大")
                                val trimmed = body.trim()
                                when {
                                    body.length > PUBLIC_DATA_MAX_BODY_CHARS ->
                                        PublicDataSourceFetchResult.Failure("返回内容过大")
                                    // 域名过期停靠页/网关 HTML 响应常返回 200；拒绝非 JSON 以便自动降级到下一个备用地址。
                                    !trimmed.startsWith("{") || !trimmed.endsWith("}") ->
                                        PublicDataSourceFetchResult.Failure("返回内容不是 JSON")
                                    else ->
                                        PublicDataSourceFetchResult.Updated(body = body, etag = responseEtag)
                                }
                            }
                            else -> PublicDataSourceFetchResult.Failure("HTTP ${status.value}")
                        }
                    }
                }
                if (result is PublicDataSourceFetchResult.Failure) {
                    if (result.reason == "HTTP 503") receivedUnavailable = true
                    lastError = result.reason
                    continue
                }
                return result
            } catch (timeout: TimeoutCancellationException) {
                lastError = "连接超时"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                lastError = "网络错误"
            }
        }
        if (receivedUnavailable) {
            return PublicDataSourceFetchResult.Failure("服务器已响应，公开内容暂不可用（HTTP 503）")
        }
        return PublicDataSourceFetchResult.Failure(
            "无法获取公开数据源：$lastError（已依次尝试 ${usable.size} 个地址）",
        )
    }
}
