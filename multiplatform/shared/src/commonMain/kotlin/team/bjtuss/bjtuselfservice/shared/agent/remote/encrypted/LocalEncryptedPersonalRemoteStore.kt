package team.bjtuss.bjtuselfservice.shared.agent.remote.encrypted

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteCall
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteErrorBody
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteFailureKind
import team.bjtuss.bjtuselfservice.shared.agent.remote.defaultRemoteHttpClient
import team.bjtuss.bjtuselfservice.shared.agent.remote.remoteJson

/**
 * 隔离本地测试服务地址。原型只接受回环 `http` 地址，明确拒绝站点、局域网或任何公网地址，
 * 防止原型误连生产；以后接入真实设备时再单独定义需要认证与 TLS 的正式服务端点。
 */
class EncryptedPersonalSyncEndpoint private constructor(val baseUrl: String) {
    fun recordUrl(recordKey: EncryptedRecordKey): String =
        "$baseUrl/v1/encrypted-records/${recordKey.accountBindingId}/${recordKey.resource}"

    override fun toString(): String = baseUrl

    companion object {
        private val loopbackPattern = Regex("^http://(127\\.0\\.0\\.1|localhost|\\[::1\\]):([0-9]{1,5})$")

        fun parse(raw: String): EncryptedPersonalSyncEndpoint {
            val normalized = raw.trim().trimEnd('/')
            val match = loopbackPattern.matchEntire(normalized)
                ?: throw IllegalArgumentException("个人同步本地测试服务地址必须是回环 http 地址")
            val port = match.groupValues[2].toInt()
            require(port in 1..65535) { "个人同步本地测试服务端口无效" }
            return EncryptedPersonalSyncEndpoint(normalized)
        }
    }
}

/**
 * 个人同步加密原型的本地测试服务 HTTP 适配器：
 * - 只与 [EncryptedPersonalSyncEndpoint] 校验过的回环测试服务通信，不连接 Sites 或生产环境；
 * - 传输内容只有 `EncryptedRecordWriteRequest` / `EncryptedStoredRecord`（密文 + 最少元数据）；
 * - 网络异常时用同一个 `writeId` 重试同一写入请求（幂等），不会自动改用其他接口或明文上传。
 */
class KtorEncryptedPersonalRemoteStore(
    endpoint: EncryptedPersonalSyncEndpoint,
    client: HttpClient? = null,
    private val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    private val retryDelayMillis: Long = DEFAULT_RETRY_DELAY_MILLIS,
) : EncryptedPersonalRemoteStore {
    private val endpoint: EncryptedPersonalSyncEndpoint = endpoint
    private val http: HttpClient = client ?: defaultRemoteHttpClient()
    private val ownsClient: Boolean = client == null

    init {
        require(maxAttempts >= 1) { "maxAttempts 至少为 1" }
        require(retryDelayMillis >= 0) { "retryDelayMillis 不能为负" }
    }

    override suspend fun read(recordKey: EncryptedRecordKey): RemoteCall<EncryptedStoredRecord?> =
        when (val response = call(HttpMethod.Get, endpoint.recordUrl(recordKey), body = null)) {
            is RemoteCall.Failure -> response
            is RemoteCall.Ok -> {
                val payload = response.value
                when (payload.status) {
                    200 -> decodeRecord(payload.text)
                    404 -> {
                        val error = parseError(payload.text)
                        if (error?.code == "not_found") RemoteCall.Ok(null) else badResponse()
                    }
                    else -> mapError(payload.status, payload.text)
                }
            }
        }

    override suspend fun compareAndSwap(
        recordKey: EncryptedRecordKey,
        request: EncryptedRecordWriteRequest,
    ): RemoteCall<EncryptedStoredRecord> {
        val body = remoteJson.encodeToString(EncryptedRecordWriteRequest.serializer(), request)
        return when (val response = call(HttpMethod.Put, endpoint.recordUrl(recordKey), body)) {
            is RemoteCall.Failure -> response
            is RemoteCall.Ok -> {
                val payload = response.value
                if (payload.status == 200) decodeRecord(payload.text) else mapError(payload.status, payload.text)
            }
        }
    }

    fun close() {
        if (ownsClient) http.close()
    }

    private data class HttpPayload(val status: Int, val text: String)

    private suspend fun call(method: HttpMethod, url: String, body: String?): RemoteCall<HttpPayload> {
        var lastFailure: RemoteCall.Failure? = null
        for (attempt in 1..maxAttempts) {
            val result = singleCall(method, url, body)
            if (result is RemoteCall.Failure && result.kind == RemoteFailureKind.NETWORK && attempt < maxAttempts) {
                lastFailure = result
                if (retryDelayMillis > 0) delay(retryDelayMillis)
                continue
            }
            return result
        }
        return lastFailure ?: RemoteCall.Failure(RemoteFailureKind.NETWORK, "network", "无法连接个人同步本地测试服务")
    }

    private suspend fun singleCall(method: HttpMethod, url: String, body: String?): RemoteCall<HttpPayload> = try {
        val response = http.request(url) {
            this.method = method
            header("Accept", "application/json")
            if (body != null) {
                header("Content-Type", "application/json")
                setBody(TextContent(body, ContentType.Application.Json))
            }
        }
        RemoteCall.Ok(HttpPayload(response.status.value, response.bodyAsText()))
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (failure: Exception) {
        RemoteCall.Failure(
            RemoteFailureKind.NETWORK,
            "network",
            "无法连接个人同步本地测试服务（${failure::class.simpleName}）",
        )
    }

    private fun decodeRecord(text: String): RemoteCall<EncryptedStoredRecord> =
        runCatching { remoteJson.decodeFromString(EncryptedStoredRecord.serializer(), text) }
            .fold({ RemoteCall.Ok(it) }, { badResponse() })

    private fun parseError(text: String) =
        runCatching { remoteJson.decodeFromString(RemoteErrorBody.serializer(), text).error }.getOrNull()

    private fun badResponse() =
        RemoteCall.Failure(RemoteFailureKind.SERVER_ERROR, "bad_response", "本地测试服务返回了无法识别的内容")

    private fun mapError(status: Int, text: String): RemoteCall.Failure {
        val error = parseError(text)
        val kind = when (status) {
            401 -> RemoteFailureKind.UNAUTHORIZED
            403 -> RemoteFailureKind.FORBIDDEN
            409 -> RemoteFailureKind.CONFLICT
            426 -> RemoteFailureKind.PROTOCOL_MISMATCH
            429 -> RemoteFailureKind.RATE_LIMITED
            in 400..499 -> RemoteFailureKind.CLIENT_ERROR
            else -> RemoteFailureKind.SERVER_ERROR
        }
        return RemoteCall.Failure(kind, error?.code ?: "http_$status", error?.message?.take(200))
    }

    companion object {
        const val DEFAULT_MAX_ATTEMPTS = 3
        const val DEFAULT_RETRY_DELAY_MILLIS = 50L
    }
}
