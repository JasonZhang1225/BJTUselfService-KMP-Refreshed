package team.bjtuss.bjtuselfservice.shared.feature.home

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.security.CredentialVault
import kotlin.time.Clock

/** 首页文案加载的静态摘要；首页只在数据变化时重排，不在每次重组里读缓存。 */
internal data class FlowerQuoteState(
    val hasApiKey: Boolean = false,
    val custom: Map<HomeIdleBucket, List<String>> = emptyMap(),
    val remote: Map<HomeIdleBucket, List<String>> = emptyMap(),
    val customUpdatedAt: Long = 0L,
    val remoteUpdatedAt: Long = 0L,
    val customDate: String = "",
    val remoteDate: String = "",
    val generating: Boolean = false,
    val revision: Int = 0,
)

internal sealed interface FlowerGenerationResult {
    data class Success(val preview: List<String>, val updatedAt: Long) : FlowerGenerationResult
    data class Failure(val message: String) : FlowerGenerationResult
}

internal sealed interface FlowerModelsResult {
    data class Success(val models: List<String>) : FlowerModelsResult
    data class Failure(val message: String) : FlowerModelsResult
}

/**
 * 小花台词的三级数据源：
 * 1. 用户 BYOK 生成缓存；2. 全员共享远端词库缓存；3. 内置词库。
 *
 * 所有网络操作只在后台进行。构造时同步读取本地缓存，因此首页首帧永远不需要等网络。
 * API Key 只进系统安全存储（[CredentialVault]），绝不写入日志、偏好或同步载荷。
 */
internal class FlowerQuoteRepository(
    private val cache: CacheStore,
    private val apiKeyVault: CredentialVault?,
    private val client: HttpClient = sharedFlowerQuoteHttpClient,
    private val remoteUrl: String = FLOWER_QUOTES_REMOTE_URL,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val today: () -> LocalDate = {
        Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
    },
) {
    private var apiKey: String? = null
    private var keyLoaded = false
    private var remoteEtag: String? = cache.setting(KEY_REMOTE_ETAG)?.takeIf(String::isNotBlank)
    private var remoteAttemptDate: String = cache.setting(KEY_REMOTE_ATTEMPT).orEmpty()
    private var customAttemptDate: String = cache.setting(KEY_CUSTOM_ATTEMPT).orEmpty()
    private var dailyJob: Job? = null
    private val mutex = Mutex()

    private val mutableState = MutableStateFlow(loadCachedState())
    val state: StateFlow<FlowerQuoteState> = mutableState.asStateFlow()

    val revision: Int get() = mutableState.value.revision

    fun poolsFor(preferences: AppPreferences): Map<HomeIdleBucket, List<String>> {
        val current = mutableState.value
        return resolveFlowerQuotePools(
            customAiActive = preferences.flowerAiEnabled && current.hasApiKey,
            custom = current.custom,
            remote = current.remote,
        )
    }

    /** 读取安全存储里的 Key；不进偏好、不上传。 */
    suspend fun initialize() {
        if (keyLoaded) return
        keyLoaded = true
        val vault = apiKeyVault ?: return
        val loaded = runCatching { vault.load() }
        // 读取异常（如钥匙串暂时锁定）保留「曾保存」标记，继续用本地自定义缓存。
        if (loaded.isFailure) return
        val storedKey = loaded.getOrNull()?.password?.takeIf(String::isNotBlank)
        apiKey = storedKey
        if (storedKey == null) {
            runCatching { cache.deleteSetting(KEY_AI_KEY_PRESENT) }
            if (mutableState.value.hasApiKey) {
                updateState(bumpRevision = true) { it.copy(hasApiKey = false) }
            }
        } else if (!mutableState.value.hasApiKey) {
            runCatching { cache.putSetting(KEY_AI_KEY_PRESENT, "true") }
            updateState(bumpRevision = true) { it.copy(hasApiKey = true) }
        }
    }

    /**
     * 每天最多一次后台刷新：先远端共享词库，再按需批量生成 BYOK 词库。
     * 失败静默，不阻塞首页，也不在当天反复重试烧额度。
     */
    fun refreshIfDue(preferences: AppPreferences, scope: CoroutineScope) {
        if (!preferences.flowerQuotesEnabled) return
        if (dailyJob?.isActive == true) return
        dailyJob = scope.launch {
            runCatching {
                initialize()
                val date = today().toString()
                if (remoteAttemptDate != date) {
                    runCatching { fetchRemoteDaily(date) }
                }
                if (preferences.flowerAiEnabled && mutableState.value.hasApiKey && customAttemptDate != date) {
                    runCatching { generate(preferences, manual = false) }
                }
            }
        }
    }

    suspend fun saveApiKey(newKey: String): Boolean {
        val trimmed = newKey.trim()
        val vault = apiKeyVault ?: return false
        if (trimmed.isEmpty()) return false
        val saved = runCatching {
            vault.save(Credentials(username = FLOWER_AI_KEY_USER, password = trimmed))
        }.isSuccess
        if (saved) {
            apiKey = trimmed
            keyLoaded = true
            runCatching { cache.putSetting(KEY_AI_KEY_PRESENT, "true") }
            updateState(bumpRevision = true) { it.copy(hasApiKey = true) }
        }
        return saved
    }

    suspend fun clearApiKey(): Boolean {
        val cleared = runCatching { apiKeyVault?.clear() }.isSuccess
        if (cleared) {
            apiKey = null
            keyLoaded = true
            runCatching { cache.deleteSetting(KEY_AI_KEY_PRESENT) }
            updateState(bumpRevision = true) { it.copy(hasApiKey = false) }
        }
        return cleared
    }

    /** 手动测试并生成：批量调用一次，把 7 个桶的新词一次写入本地缓存。 */
    suspend fun generate(preferences: AppPreferences, manual: Boolean): FlowerGenerationResult {
        initialize()
        if (!preferences.flowerAiEnabled) return FlowerGenerationResult.Failure("请先开启自定义 AI 词库。")
        val key = apiKey ?: return FlowerGenerationResult.Failure("请先填写并保存 API Key。")
        val provider = FlowerAiProvider.fromSetting(preferences.flowerAiProvider)
        val baseUrl = preferences.flowerAiBaseUrl.ifBlank { provider.defaultBaseUrl }
        if (baseUrl.isBlank()) return FlowerGenerationResult.Failure("请填写服务商 Base URL。")
        if (!isAllowedFlowerAiBaseUrl(baseUrl)) {
            return FlowerGenerationResult.Failure("Base URL 需要使用 https:// 开头（本机调试可用 localhost）。")
        }
        val model = preferences.flowerAiModel.trim().ifBlank { provider.defaultModel }
        if (model.isBlank()) return FlowerGenerationResult.Failure("请填写模型 ID，或先拉取模型列表。")

        val date = today().toString()
        return mutex.withLock {
            // 后台任务与手动生成竞争时，今天已有词库就不重复调用 API，避免烧额度。
            if (!manual) {
                val current = mutableState.value
                if (current.custom.isNotEmpty() && current.customDate == date) {
                    return@withLock FlowerGenerationResult.Success(
                        preview = emptyList(),
                        updatedAt = current.customUpdatedAt,
                    )
                }
            }
            updateState { it.copy(generating = true) }
            // 先记为今天已尝试，避免失败后每次进首页都重试并消耗额度。
            customAttemptDate = date
            runCatching { cache.putSetting(KEY_CUSTOM_ATTEMPT, date) }
            try {
                val systemPrompt = buildFlowerAiSystemPrompt(date)
                val userPreference = preferences.flowerAiUserPrompt.trim()
                val userMessage = buildString {
                    append("请生成 ")
                    append(date)
                    append(" 的词库。")
                    if (userPreference.isNotEmpty()) {
                        append("\n用户补充偏好：")
                        append(userPreference)
                    }
                }
                val requestBody = buildJsonObject {
                    put("model", model)
                    put("temperature", 0.9)
                    put("max_tokens", 3000)
                    put(
                        "messages",
                        buildJsonArray {
                            add(buildJsonObject {
                                put("role", "system")
                                put("content", systemPrompt)
                            })
                            add(buildJsonObject {
                                put("role", "user")
                                put("content", userMessage)
                            })
                        },
                    )
                }
                val response = client.post(openAiChatCompletionsUrl(baseUrl)) {
                    header(HttpHeaders.Authorization, "Bearer $key")
                    setBody(TextContent(requestBody.toString(), ContentType.Application.Json))
                }
                val body = response.bodyAsText()
                if (!response.status.isSuccess()) {
                    return@withLock FlowerGenerationResult.Failure(httpErrorMessage(response.status.value))
                }
                val content = extractAiText(body)
                    ?: return@withLock FlowerGenerationResult.Failure("AI 返回内容为空，请稍后重试。")
                val payload = parseFlowerQuotePayload(content)
                    ?: return@withLock FlowerGenerationResult.Failure("AI 返回的不是有效 JSON，请检查模型是否支持中文 JSON 输出。")
                val buckets = flowerQuoteBuckets(payload)
                if (buckets.values.all { it.isEmpty() }) {
                    return@withLock FlowerGenerationResult.Failure("AI 返回的短句全部未通过校验，请换一个模型或补充提示词。")
                }
                val updatedAt = nowMillis()
                val stored = FlowerQuotePayload(
                    version = 1,
                    date = date,
                    updatedAt = updatedAt,
                    buckets = buckets.mapKeys { it.key.name }.mapValues { it.value },
                )
                runCatching {
                    cache.putSetting(KEY_CUSTOM_PAYLOAD, encodeFlowerQuotePayload(stored))
                    cache.putSetting(KEY_CUSTOM_DATE, date)
                    cache.putSetting(KEY_CUSTOM_UPDATED_AT, updatedAt.toString())
                }
                updateState(bumpRevision = true) {
                    it.copy(
                        custom = buckets,
                        customUpdatedAt = updatedAt,
                        customDate = date,
                    )
                }
                FlowerGenerationResult.Success(
                    preview = buckets.values.flatten().take(6),
                    updatedAt = updatedAt,
                )
            } catch (timeout: HttpRequestTimeoutException) {
                FlowerGenerationResult.Failure("连接 AI 服务超时，请检查网络或稍后重试。")
            } catch (_: Exception) {
                FlowerGenerationResult.Failure("无法连接 AI 服务，请检查网络和 Base URL。")
            } finally {
                updateState { it.copy(generating = false) }
            }
        }
    }

    /** 拉取 OpenAI 兼容 `/models`；失败时用户仍可手动填写模型 ID。 */
    suspend fun fetchModels(
        preferences: AppPreferences,
        keyOverride: String? = null,
    ): FlowerModelsResult {
        initialize()
        val key = keyOverride?.trim()?.takeIf(String::isNotBlank) ?: apiKey
            ?: return FlowerModelsResult.Failure("请先填写 API Key。")
        val provider = FlowerAiProvider.fromSetting(preferences.flowerAiProvider)
        val baseUrl = preferences.flowerAiBaseUrl.ifBlank { provider.defaultBaseUrl }
        if (baseUrl.isBlank()) return FlowerModelsResult.Failure("请填写服务商 Base URL。")
        if (!isAllowedFlowerAiBaseUrl(baseUrl)) {
            return FlowerModelsResult.Failure("Base URL 需要使用 https:// 开头（本机调试可用 localhost）。")
        }
        return try {
            val response = client.get(openAiModelsUrl(baseUrl)) {
                header(HttpHeaders.Authorization, "Bearer $key")
            }
            val body = response.bodyAsText()
            if (!response.status.isSuccess()) {
                FlowerModelsResult.Failure(httpErrorMessage(response.status.value))
            } else {
                val models = parseOpenAiModelIds(body)
                if (models.isEmpty()) {
                    FlowerModelsResult.Failure("服务没有返回模型列表，可手动填写模型 ID。")
                } else {
                    FlowerModelsResult.Success(models)
                }
            }
        } catch (timeout: HttpRequestTimeoutException) {
            FlowerModelsResult.Failure("拉取模型列表超时，可稍后重试或手动填写。")
        } catch (_: Exception) {
            FlowerModelsResult.Failure("无法连接模型列表接口，请检查网络和 Base URL。")
        }
    }

    suspend fun clearCustomCache() {
        mutex.withLock {
            runCatching {
                cache.deleteSetting(KEY_CUSTOM_PAYLOAD)
                cache.deleteSetting(KEY_CUSTOM_DATE)
                cache.deleteSetting(KEY_CUSTOM_UPDATED_AT)
                cache.deleteSetting(KEY_CUSTOM_ATTEMPT)
            }
            customAttemptDate = ""
            updateState(bumpRevision = true) {
                it.copy(
                    custom = emptyMap(),
                    customUpdatedAt = 0L,
                    customDate = "",
                )
            }
        }
    }

    private suspend fun fetchRemoteDaily(date: String) {
        remoteAttemptDate = date
        runCatching { cache.putSetting(KEY_REMOTE_ATTEMPT, date) }
        val response = client.get(remoteUrl) {
            remoteEtag?.let { header(HttpHeaders.IfNoneMatch, it) }
        }
        if (response.status == HttpStatusCode.NotModified) return
        if (!response.status.isSuccess()) return
        val payload = parseFlowerQuotePayload(response.bodyAsText()) ?: return
        val buckets = flowerQuoteBuckets(payload)
        if (buckets.values.all { it.isEmpty() }) return
        val updatedAt = payload.updatedAt.takeIf { it > 0L } ?: nowMillis()
        runCatching {
            cache.putSetting(KEY_REMOTE_PAYLOAD, encodeFlowerQuotePayload(payload))
            cache.putSetting(KEY_REMOTE_DATE, payload.date)
            cache.putSetting(KEY_REMOTE_UPDATED_AT, updatedAt.toString())
            response.headers[HttpHeaders.ETag]?.takeIf(String::isNotBlank)?.let {
                remoteEtag = it
                cache.putSetting(KEY_REMOTE_ETAG, it)
            }
        }
        updateState(bumpRevision = true) {
            it.copy(
                remote = buckets,
                remoteUpdatedAt = updatedAt,
                remoteDate = payload.date,
            )
        }
    }

    private fun loadCachedState(): FlowerQuoteState {
        val remotePayload = decodeFlowerQuotePayload(cache.setting(KEY_REMOTE_PAYLOAD))
        val customPayload = decodeFlowerQuotePayload(cache.setting(KEY_CUSTOM_PAYLOAD))
        val remote = remotePayload?.let(::flowerQuoteBuckets).orEmpty()
        val custom = customPayload?.let(::flowerQuoteBuckets).orEmpty()
        return FlowerQuoteState(
            hasApiKey = cache.setting(KEY_AI_KEY_PRESENT) == "true",
            custom = custom,
            remote = remote,
            customUpdatedAt = cache.setting(KEY_CUSTOM_UPDATED_AT)?.toLongOrNull() ?: customPayload?.updatedAt ?: 0L,
            remoteUpdatedAt = cache.setting(KEY_REMOTE_UPDATED_AT)?.toLongOrNull() ?: remotePayload?.updatedAt ?: 0L,
            customDate = customPayload?.date.orEmpty(),
            remoteDate = remotePayload?.date.orEmpty(),
            revision = if (custom.isNotEmpty() || remote.isNotEmpty()) 1 else 0,
        )
    }

    private fun updateState(
        bumpRevision: Boolean = false,
        transform: (FlowerQuoteState) -> FlowerQuoteState,
    ) {
        val current = mutableState.value
        mutableState.value = transform(current).copy(
            revision = if (bumpRevision) current.revision + 1 else current.revision,
        )
    }

    private fun httpErrorMessage(status: Int): String = when (status) {
        401, 403 -> "API Key 无效或没有权限（HTTP $status）。"
        400 -> "请求格式或模型 ID 无效（HTTP 400）。"
        404 -> "接口地址不存在（HTTP 404），请检查 Base URL。"
        429 -> "请求过于频繁或额度不足（HTTP 429）。"
        in 500..599 -> "AI 服务暂时不可用（HTTP $status）。"
        else -> "请求失败（HTTP $status）。"
    }
}

internal fun buildFlowerAiSystemPrompt(date: String): String =
    FLOWER_AI_SYSTEM_PROMPT.replace("YYYY-MM-DD", date)

private fun extractAiText(body: String): String? {
    val root = runCatching {
        Json.parseToJsonElement(body) as? JsonObject
    }.getOrNull() ?: return null
    val choices = root["choices"] as? JsonArray ?: return null
    val first = choices.firstOrNull() as? JsonObject ?: return null
    val message = first["message"] as? JsonObject
    val contentElement = message?.get("content") ?: first["text"]
    return when (contentElement) {
        is JsonPrimitive -> contentElement.content.takeIf(String::isNotBlank)
        is JsonArray -> contentElement.mapNotNull { part ->
            (part as? JsonObject)?.get("text")?.jsonPrimitive?.content
        }.joinToString("").takeIf(String::isNotBlank)
        else -> null
    }
}

private fun createFlowerQuoteHttpClient(): HttpClient = HttpClient {
    expectSuccess = false
    followRedirects = false
    install(HttpTimeout) {
        connectTimeoutMillis = 12_000
        requestTimeoutMillis = 30_000
        socketTimeoutMillis = 30_000
    }
}

/** 全 App 共享一个客户端；不随账号切换重复创建连接池。 */
private val sharedFlowerQuoteHttpClient: HttpClient by lazy { createFlowerQuoteHttpClient() }

private const val FLOWER_AI_KEY_USER = "flower-ai"
private const val KEY_AI_KEY_PRESENT = "flower.quotes.ai.keyPresent"
private const val KEY_REMOTE_PAYLOAD = "flower.quotes.remote.payload"
private const val KEY_REMOTE_DATE = "flower.quotes.remote.date"
private const val KEY_REMOTE_UPDATED_AT = "flower.quotes.remote.updatedAt"
private const val KEY_REMOTE_ETAG = "flower.quotes.remote.etag"
private const val KEY_REMOTE_ATTEMPT = "flower.quotes.remote.attemptDate"
private const val KEY_CUSTOM_PAYLOAD = "flower.quotes.custom.payload"
private const val KEY_CUSTOM_DATE = "flower.quotes.custom.date"
private const val KEY_CUSTOM_UPDATED_AT = "flower.quotes.custom.updatedAt"
private const val KEY_CUSTOM_ATTEMPT = "flower.quotes.custom.attemptDate"
