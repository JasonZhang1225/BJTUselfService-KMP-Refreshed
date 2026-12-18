package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * 公开数据源的取数边界。
 *
 * 同一份版本化 JSON 将来既可由 Git 静态托管，也可由 Worker 返回；两者都只通过 HTTP GET
 * 返回纯数据，客户端不加载/执行任何远程代码。原型阶段默认使用仓库脱敏 fixture
 * （[FixturePublicDataSourceFetcher]），尚未配置任何真实远端地址，不部署。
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
 * 将来接入真实来源时的有序 HTTPS 地址（主地址在前）。原型阶段故意留空：
 * 默认走仓库 fixture，不访问网络。
 */
internal val PUBLIC_DATA_REMOTE_URLS: List<String> = emptyList()

internal const val PUBLIC_DATA_FETCH_TIMEOUT_MS = 6_000L
internal const val PUBLIC_DATA_MAX_BODY_CHARS = PUBLIC_DATA_MAX_RAW_CHARS

private const val PUBLIC_DATA_ACCEPT = "application/json"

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
    private val client: HttpClient,
    private val urls: List<String> = PUBLIC_DATA_REMOTE_URLS,
    private val timeoutMillis: Long = PUBLIC_DATA_FETCH_TIMEOUT_MS,
) : PublicDataSourceFetcher {
    override suspend fun fetch(etag: String?): PublicDataSourceFetchResult {
        val usable = urls.map(String::trim).filter(String::isNotBlank).distinct()
        if (usable.isEmpty()) return PublicDataSourceFetchResult.Failure("公开数据源尚未配置地址")
        var lastError = "未知错误"
        for (url in usable) {
            if (!url.startsWith("https://", ignoreCase = true)) {
                lastError = "地址必须使用 https"
                continue
            }
            try {
                val result = withTimeout(timeoutMillis) {
                    val response = client.get(url) {
                        header(HttpHeaders.Accept, PUBLIC_DATA_ACCEPT)
                        if (etag != null) header(HttpHeaders.IfNoneMatch, etag)
                    }
                    val status = response.status
                    val responseEtag = response.headers[HttpHeaders.ETag]?.takeIf(String::isNotBlank)
                    when {
                        status == HttpStatusCode.NotModified -> PublicDataSourceFetchResult.NotModified(responseEtag ?: etag)
                        status.isSuccess() -> {
                            val body = response.bodyAsText()
                            if (body.length > PUBLIC_DATA_MAX_BODY_CHARS) {
                                PublicDataSourceFetchResult.Failure("返回内容过大")
                            } else {
                                PublicDataSourceFetchResult.Updated(body = body, etag = responseEtag)
                            }
                        }
                        else -> PublicDataSourceFetchResult.Failure("HTTP ${status.value}")
                    }
                }
                if (result is PublicDataSourceFetchResult.Failure) {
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
        return PublicDataSourceFetchResult.Failure(
            "无法获取公开数据源：$lastError（已依次尝试 ${usable.size} 个地址）",
        )
    }
}
