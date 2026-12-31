package team.bjtuss.bjtuselfservice.shared.agent.remote

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import team.bjtuss.bjtuselfservice.shared.network.boundedBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment

private const val MANUAL_ASSIGNMENTS_PATH = "/api/v1/device/manual-assignments"
private const val USER_STATE_PATH = "/api/v1/device/user-state"

internal const val MANUAL_ASSIGNMENT_UNSUPPORTED = "manual_endpoint_unsupported"

private fun manualAssignmentUpgrade(code: String? = null) = RemoteCall.Failure(
    RemoteFailureKind.PROTOCOL_MISMATCH, code ?: RemoteErrorCode.MANUAL_SCHEMA_MISMATCH, "请更新服务端",
)

internal fun decodeRemoteManualAssignments(body: JsonObject): RemoteCall<RemoteManualAssignmentList> {
    fun version(key: String): Int? = (body[key] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
    if (version("protocolVersion") != REMOTE_PROTOCOL_VERSION || version("schemaVersion") != REMOTE_MANUAL_ASSIGNMENT_SCHEMA_VERSION) {
        return manualAssignmentUpgrade()
    }
    return runCatching {
        val items = body["items"] as JsonArray
        require(items.all { it is JsonObject && it.hasManualCompletion() })
        remoteJson.decodeFromJsonElement(RemoteManualAssignmentList.serializer(), body)
    }.fold({ RemoteCall.Ok(it) }, { invalidManualResponse() })
}

private fun JsonObject.hasManualCompletion(): Boolean =
    (this["completed"] as? JsonPrimitive)?.let { !it.isString && it.booleanOrNull != null } == true

private fun invalidManualResponse() =
    RemoteCall.Failure(RemoteFailureKind.SERVER_ERROR, "bad_response", "Site 返回了无法识别的内容")

private fun RemoteCall<JsonObject>.decodeManualWrite(): RemoteCall<ManualAssignment> = when (this) {
    is RemoteCall.Failure -> this
    is RemoteCall.Ok -> runCatching {
        require(value.hasManualCompletion())
        remoteJson.decodeFromJsonElement(ManualAssignment.serializer(), value)
    }.fold({ RemoteCall.Ok(it) }, { invalidManualResponse() })
}

enum class RemoteFailureKind {
    /** 401：设备令牌无效或已撤销，需要重新配对。 */
    UNAUTHORIZED,
    /** 403：平台门槛或权限拒绝（如范围未授权、设备不匹配）。 */
    FORBIDDEN,
    /** 426：协议版本不一致，需要更新电脑端或 Site 模板。 */
    PROTOCOL_MISMATCH,
    /** 409：旧快照、旧租约、绑定变化等，按 code 区分。 */
    CONFLICT,
    /** 429：遵守服务器的 Retry-After。 */
    RATE_LIMITED,
    CLIENT_ERROR,
    SERVER_ERROR,
    NETWORK,
}

sealed interface RemoteCall<out T> {
    data class Ok<T>(val value: T) : RemoteCall<T>
    data class Failure(
        val kind: RemoteFailureKind,
        val code: String? = null,
        val message: String? = null,
        val retryAfterSeconds: Long? = null,
    ) : RemoteCall<Nothing>
}

/** 设备一侧调用私人 Site 的接口；Windows 主动连接，Site 不连回电脑。 */
interface RemoteSiteClient {
    suspend fun pair(request: RemotePairRequest): RemoteCall<RemotePairResponse>
    suspend fun pair(request: RemotePairRequest, access: String): RemoteCall<RemotePairResponse> = pair(request)
    /** 不需要设备令牌的版本探测；旧 Site 没有该接口时按失败处理。 */
    suspend fun health(): RemoteCall<RemoteHealth> = RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "unsupported")
    suspend fun putSnapshot(snapshot: RemoteSnapshot): RemoteCall<RemoteSnapshotAck>
    /** 旧模板没有这个接口：返回失败，调用方改传全量。 */
    suspend fun patchSnapshot(patch: RemoteSnapshotPatch): RemoteCall<RemoteSnapshotAck> =
        RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "unsupported")
    suspend fun getManualAssignments(binding: RemoteManualBinding? = null): RemoteCall<RemoteManualAssignmentList> =
        manualAssignmentUpgrade(MANUAL_ASSIGNMENT_UNSUPPORTED)
    suspend fun putManualAssignment(binding: RemoteManualBinding, request: RemoteManualAssignmentPut): RemoteCall<ManualAssignment> =
        manualAssignmentUpgrade(MANUAL_ASSIGNMENT_UNSUPPORTED)
    suspend fun deleteManualAssignment(binding: RemoteManualBinding, request: RemoteManualAssignmentDelete): RemoteCall<ManualAssignment> =
        manualAssignmentUpgrade(MANUAL_ASSIGNMENT_UNSUPPORTED)
    suspend fun getUserState(binding: RemoteManualBinding? = null): RemoteCall<RemoteUserState> =
        RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "user_state_unsupported")
    suspend fun putUserState(binding: RemoteManualBinding, state: RemoteUserState): RemoteCall<RemoteUserState> =
        RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "user_state_unsupported")
    suspend fun listAttachments(): RemoteCall<RemoteAttachmentList> = RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "unsupported")
    suspend fun putAttachment(meta: RemoteAttachmentMeta): RemoteCall<Unit> = RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "unsupported")
    suspend fun putAttachmentChunk(key: String, index: Int, bytes: ByteArray): RemoteCall<Unit> = RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "unsupported")
    suspend fun deleteAttachment(key: String): RemoteCall<Unit> = RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "unsupported")
    suspend fun putScopes(scopes: List<String>): RemoteCall<Unit>
    suspend fun putScopes(scopes: List<String>, scopesRevision: Long): RemoteCall<Unit> = putScopes(scopes)
    suspend fun poll(pollIntervalSeconds: Int? = null): RemoteCall<RemotePollResponse>
    suspend fun renewLease(requestId: String, leaseId: String, leaseSeconds: Int): RemoteCall<Unit>
    suspend fun submitResult(requestId: String, result: RemoteTaskResult): RemoteCall<RemoteTaskResultAck>
}

/**
 * Ktor 实现。只接受 [normalizeSiteUrl] 校验过的 https 地址；令牌在每次请求时从安全存储读取，
 * 不缓存在长生命周期字段里，也不出现在异常信息中。
 */
class KtorRemoteSiteClient(
    siteUrl: String,
    private val deviceToken: suspend () -> String?,
    private val platformAccess: suspend () -> String? = { null },
    private val client: HttpClient = defaultRemoteHttpClient(),
) : RemoteSiteClient {
    private val base: String = requireNotNull(normalizeSiteUrl(siteUrl)) { "Site 地址必须是 https" }

    internal suspend fun vaultCall(method: HttpMethod, binding: RemoteManualBinding, body: JsonObject) =
        call(method, "/api/v1/device/private-vault", body, JsonObject.serializer(), JsonObject.serializer(), manualBinding = binding)

    override suspend fun pair(request: RemotePairRequest) =
        call(HttpMethod.Post, "/api/v1/device/pair", request, RemotePairRequest.serializer(), RemotePairResponse.serializer(), device = false)

    override suspend fun pair(request: RemotePairRequest, access: String) =
        call(HttpMethod.Post, "/api/v1/device/pair", request, RemotePairRequest.serializer(), RemotePairResponse.serializer(),
            device = false, pairingAccess = access)

    override suspend fun health() =
        call(HttpMethod.Get, "/api/v1/health", "", String.serializer(), RemoteHealth.serializer(), device = false, raw = true)

    override suspend fun putSnapshot(snapshot: RemoteSnapshot) =
        call(HttpMethod.Put, "/api/v1/device/snapshot", snapshot, RemoteSnapshot.serializer(), RemoteSnapshotAck.serializer())

    override suspend fun patchSnapshot(patch: RemoteSnapshotPatch) =
        call(HttpMethod.Patch, "/api/v1/device/snapshot", patch, RemoteSnapshotPatch.serializer(), RemoteSnapshotAck.serializer())

    override suspend fun getManualAssignments(binding: RemoteManualBinding?): RemoteCall<RemoteManualAssignmentList> = when (
        val result = call(HttpMethod.Get, MANUAL_ASSIGNMENTS_PATH, "", String.serializer(), JsonObject.serializer(), raw = true, manualBinding = binding)
    ) {
        is RemoteCall.Failure -> result
        is RemoteCall.Ok -> decodeRemoteManualAssignments(result.value)
    }

    override suspend fun putManualAssignment(binding: RemoteManualBinding, request: RemoteManualAssignmentPut) =
        call(HttpMethod.Put, MANUAL_ASSIGNMENTS_PATH, request, RemoteManualAssignmentPut.serializer(), JsonObject.serializer(), manualBinding = binding).decodeManualWrite()

    override suspend fun deleteManualAssignment(binding: RemoteManualBinding, request: RemoteManualAssignmentDelete) =
        call(HttpMethod.Delete, MANUAL_ASSIGNMENTS_PATH, request, RemoteManualAssignmentDelete.serializer(), JsonObject.serializer(), manualBinding = binding).decodeManualWrite()

    override suspend fun getUserState(binding: RemoteManualBinding?): RemoteCall<RemoteUserState> =
        call(HttpMethod.Get, USER_STATE_PATH, "", String.serializer(), RemoteUserState.serializer(), raw = true, manualBinding = binding)

    override suspend fun putUserState(binding: RemoteManualBinding, state: RemoteUserState): RemoteCall<RemoteUserState> =
        call(HttpMethod.Put, USER_STATE_PATH, state, RemoteUserState.serializer(), RemoteUserState.serializer(), manualBinding = binding)

    override suspend fun listAttachments() =
        call(HttpMethod.Get, "/api/v1/device/attachments", "", String.serializer(), RemoteAttachmentList.serializer(), raw = true)

    override suspend fun putAttachment(meta: RemoteAttachmentMeta): RemoteCall<Unit> =
        call(HttpMethod.Put, "/api/v1/device/attachments/${attachmentPath(meta.key)}", meta, RemoteAttachmentMeta.serializer(), null)

    override suspend fun deleteAttachment(key: String): RemoteCall<Unit> =
        call(HttpMethod.Delete, "/api/v1/device/attachments/${attachmentPath(key)}", "", String.serializer(), null, raw = true)

    override suspend fun putAttachmentChunk(key: String, index: Int, bytes: ByteArray): RemoteCall<Unit> =
        call(HttpMethod.Put, "/api/v1/device/attachments/${attachmentPath(key)}/chunks/$index", "", String.serializer(), null, raw = true, binary = bytes)

    private fun attachmentPath(key: String): String {
        require(Regex("^[A-Za-z0-9_-]{8,96}$").matches(key)) { "非法附件 ID" }
        return key
    }

    override suspend fun putScopes(scopes: List<String>): RemoteCall<Unit> =
        call(HttpMethod.Put, "/api/v1/device/scopes", RemoteScopesUpdate(scopes), RemoteScopesUpdate.serializer(), null)

    override suspend fun putScopes(scopes: List<String>, scopesRevision: Long): RemoteCall<Unit> =
        call(HttpMethod.Put, "/api/v1/device/scopes", RemoteScopesUpdate(scopes, scopesRevision), RemoteScopesUpdate.serializer(), null)

    override suspend fun poll(pollIntervalSeconds: Int?) =
        call(HttpMethod.Post, "/api/v1/device/poll", pollIntervalSeconds?.let { """{"pollIntervalSeconds":$it}""" } ?: "{}",
            String.serializer(), RemotePollResponse.serializer(), raw = true)

    override suspend fun renewLease(requestId: String, leaseId: String, leaseSeconds: Int): RemoteCall<Unit> =
        call(HttpMethod.Post, "/api/v1/device/tasks/${pathId(requestId)}/renew", RemoteLeaseRenewal(leaseId, leaseSeconds),
            RemoteLeaseRenewal.serializer(), null)

    override suspend fun submitResult(requestId: String, result: RemoteTaskResult) =
        call(HttpMethod.Post, "/api/v1/device/tasks/${pathId(requestId)}/result", result, RemoteTaskResult.serializer(),
            RemoteTaskResultAck.serializer())

    private fun pathId(id: String): String {
        require(Regex("^[A-Za-z0-9_-]{8,64}$").matches(id)) { "非法任务 ID" }
        return id
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <B, R> call(
        method: HttpMethod,
        path: String,
        body: B,
        bodySerializer: KSerializer<B>,
        responseSerializer: KSerializer<R>?,
        device: Boolean = true,
        raw: Boolean = false,
        binary: ByteArray? = null,
        manualBinding: RemoteManualBinding? = null,
        pairingAccess: String? = null,
    ): RemoteCall<R> {
        val token = if (device) deviceToken() ?: return RemoteCall.Failure(RemoteFailureKind.UNAUTHORIZED, "no_token", "尚未配对") else null
        val access = pairingAccess ?: platformAccess()
        return try {
            val (status, text, retryAfter) = client.prepareRequest("$base$path") {
                this.method = method
                header("X-BJTU-Protocol", REMOTE_PROTOCOL_VERSION.toString())
                if (token != null) header("Authorization", "Bearer $token")
                if (access != null) header("OAI-Sites-Authorization", remotePlatformAuthorization(access))
                if (manualBinding != null) {
                    header("X-BJTU-Account-Binding", manualBinding.accountBindingId)
                    header("X-BJTU-Scopes-Revision", manualBinding.scopesRevision.toString())
                }
                val text = if (raw) body as String else remoteJson.encodeToString(bodySerializer, body)
                if (binary != null) setBody(ByteArrayContent(binary, ContentType.Application.OctetStream))
                else if (method != HttpMethod.Get && (method != HttpMethod.Delete || path == MANUAL_ASSIGNMENTS_PATH)) {
                    setBody(TextContent(text, ContentType.Application.Json))
                }
            }.execute { response ->
                Triple(
                    response.status.value,
                    response.boundedBody(8 * 1024 * 1024)?.decodeToString(),
                    response.headers["Retry-After"]?.trim()?.toLongOrNull(),
                )
            }
            if (text == null) return RemoteCall.Failure(RemoteFailureKind.SERVER_ERROR, "response_too_large", "Site 返回内容过大")
            if (status in 200..299) {
                if (path == USER_STATE_PATH) {
                    val bodyObject = runCatching { remoteJson.parseToJsonElement(text) }.getOrNull() as? JsonObject
                    val schema = bodyObject?.get("schemaVersion") as? JsonPrimitive
                    if (schema == null || schema.isString || schema.intOrNull != REMOTE_USER_STATE_SCHEMA_VERSION) {
                        return RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, RemoteErrorCode.USER_STATE_SCHEMA_MISMATCH)
                    }
                }
                if (responseSerializer == null) return RemoteCall.Ok(Unit as R)
                val decoded = runCatching { remoteJson.decodeFromString(responseSerializer, text) }.getOrNull()
                    ?: return RemoteCall.Failure(RemoteFailureKind.SERVER_ERROR, "bad_response", "Site 返回了无法识别的内容")
                return RemoteCall.Ok(decoded)
            }
            val error = runCatching { remoteJson.decodeFromString(RemoteErrorBody.serializer(), text).error }.getOrNull()
            if (status in listOf(401, 403) && error == null) {
                return RemoteCall.Failure(RemoteFailureKind.FORBIDDEN, "platform_auth_required",
                    "本站连接授权无效，请登录 Site 重新生成并复制完整配对信息。")
            }
            if (path == USER_STATE_PATH) {
                if (status == 404 || status == 405) return RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "user_state_unsupported")
                if (status == 426 && error?.code == RemoteErrorCode.USER_STATE_SCHEMA_MISMATCH) {
                    return RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, RemoteErrorCode.USER_STATE_SCHEMA_MISMATCH)
                }
            }
            if (path == MANUAL_ASSIGNMENTS_PATH) {
                if (status == 405 || (status == 404 && error?.code != RemoteErrorCode.MANUAL_NOT_FOUND)) {
                    return manualAssignmentUpgrade(MANUAL_ASSIGNMENT_UNSUPPORTED)
                }
                if (status == 426 || error?.code in setOf(RemoteErrorCode.MANUAL_SCHEMA_MISMATCH, RemoteErrorCode.MANUAL_STORAGE_UNAVAILABLE)) {
                    return manualAssignmentUpgrade(error?.code?.takeUnless { it == RemoteErrorCode.PROTOCOL_MISMATCH })
                }
            }
            val kind = when (status) {
                401 -> RemoteFailureKind.UNAUTHORIZED
                403 -> RemoteFailureKind.FORBIDDEN
                409 -> RemoteFailureKind.CONFLICT
                426 -> RemoteFailureKind.PROTOCOL_MISMATCH
                429 -> RemoteFailureKind.RATE_LIMITED
                in 400..499 -> RemoteFailureKind.CLIENT_ERROR
                else -> RemoteFailureKind.SERVER_ERROR
            }
            RemoteCall.Failure(kind, error?.code, error?.message?.take(200), retryAfter)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            RemoteCall.Failure(RemoteFailureKind.NETWORK, "network", "无法连接 Site（${failure::class.simpleName}）")
        }
    }
}

/** Sites 的 service access 使用 Bearer 方案；同时兼容已填入完整头值的旧设置。 */
internal fun remotePlatformAuthorization(value: String): String {
    require('\r' !in value && '\n' !in value) { "Invalid platform access credential" }
    val token = value.trim().replaceFirst(Regex("^Bearer +", RegexOption.IGNORE_CASE), "").trim()
    require(token.isNotEmpty() && token.none(Char::isWhitespace)) { "Invalid platform access credential" }
    return "Bearer $token"
}

fun defaultRemoteHttpClient(): HttpClient = HttpClient {
    expectSuccess = false
    followRedirects = false
    install(HttpTimeout) {
        connectTimeoutMillis = 15_000
        requestTimeoutMillis = 60_000
        socketTimeoutMillis = 60_000
    }
}
