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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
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
    val savedApiKeyOrigin: String = "",
    val custom: Map<HomeIdleBucket, List<String>> = emptyMap(),
    val remote: Map<HomeIdleBucket, List<String>> = emptyMap(),
    val customUpdatedAt: Long = 0L,
    val remoteUpdatedAt: Long = 0L,
    val customDate: String = "",
    val remoteDate: String = "",
    val remoteRevision: String = "",
    val remoteSource: String = "",
    val remoteContextLabel: String = "",
    val remoteModel: String = "",
    val remoteFetchedAt: Long = 0L,
    val generating: Boolean = false,
    val revision: Int = 0,
) {
    /** 已保存的 Key 是否允许用于目标 Base URL（origin 必须明确绑定且完全一致；缺失 origin 一律拒绝复用）。 */
    fun hasApiKeyFor(baseUrl: String): Boolean {
        if (!hasApiKey) return false
        if (savedApiKeyOrigin.isBlank()) return false
        val target = openAiBaseUrlOrigin(baseUrl) ?: return false
        return savedApiKeyOrigin == target
    }
}

internal sealed interface FlowerGenerationResult {
    data class Success(val preview: List<String>, val updatedAt: Long) : FlowerGenerationResult
    data class Failure(val message: String) : FlowerGenerationResult
}

internal sealed interface FlowerModelsResult {
    data class Success(val models: List<String>) : FlowerModelsResult
    data class Failure(val message: String) : FlowerModelsResult
}

/** 手动「立即拉取最新语料」的明确结果，用于配置页就地反馈。 */
internal sealed interface FlowerRemotePullResult {
    data class Updated(val revision: String, val updatedAt: Long) : FlowerRemotePullResult
    data object UpToDate : FlowerRemotePullResult
    data class Failure(val message: String) : FlowerRemotePullResult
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
    private val remoteUrls: List<String> = FLOWER_QUOTES_REMOTE_URLS,
    private val remoteTimeoutMillis: Long = FLOWER_QUOTES_REMOTE_TIMEOUT_MS,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val today: () -> LocalDate = {
        Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
    },
    /** 本地 BYOK 的个人图书馆预约语境；默认不生成，只在模型请求结束后用于选择本机模板。 */
    private val libraryContextProvider: (LocalDate, Long) -> FlowerLibraryPromptContext? = { _, _ -> null },
) {
    private var apiKey: String? = null
    private var keyLoaded = false
    private var remoteEtag: String? = cache.setting(KEY_REMOTE_ETAG)?.takeIf(String::isNotBlank)
    private var customAttemptDate: String = cache.setting(KEY_CUSTOM_ATTEMPT).orEmpty()
    private var lastRemoteFailureAt: Long = 0L
    private val remoteJobState = MutableStateFlow<Job?>(null)

    internal suspend fun awaitCurrentRefresh() {
        remoteJobState.value?.join()
    }

    private val keyMutex = Mutex()
    private val mutex = Mutex()
    private val remoteMutex = Mutex()
    private val beijingTimeZone = TimeZone.of("Asia/Shanghai")

    private val mutableState = MutableStateFlow(loadCachedState())
    val state: StateFlow<FlowerQuoteState> = mutableState.asStateFlow()

    val revision: Int get() = mutableState.value.revision
    val hasRemoteUrls: Boolean get() = usableRemoteUrls().isNotEmpty()

    fun poolsFor(preferences: AppPreferences): Map<HomeIdleBucket, List<String>> {
        val current = mutableState.value
        val provider = FlowerAiProvider.fromSetting(preferences.flowerAiProvider)
        val baseUrl = preferences.flowerAiBaseUrl.ifBlank { provider.defaultBaseUrl }
        return resolveFlowerQuotePools(
            customAiActive = preferences.flowerAiEnabled && current.hasApiKeyFor(baseUrl),
            custom = current.custom,
            remote = current.remote,
        )
    }

    /** 读取安全存储里的 Key 与绑定 Origin；与保存/清除共用 keyMutex，防止延迟返回覆盖新密钥状态。 */
    suspend fun initialize() {
        keyMutex.withLock {
            if (keyLoaded) return
            val vault = apiKeyVault
            if (vault == null) {
                keyLoaded = true
                return
            }
            val loaded = runCatching { vault.load() }
            // 读取异常（如钥匙串暂时锁定）不标记 keyLoaded，保留「曾保存」标记待下次重试。
            if (loaded.isFailure) return
            val credentials = loaded.getOrNull()
            val storedKey = credentials?.password?.takeIf(String::isNotBlank)
            apiKey = storedKey
            // Origin 以安全存储中随 Key 一起持久化的绑定值为准；旧版未绑定 Origin 的 Key 一律视为缺失。
            val storedOrigin = credentials?.username?.let(::decodeFlowerAiVaultOrigin).orEmpty()
            if (storedKey == null) {
                runCatching {
                    cache.deleteSetting(KEY_AI_KEY_PRESENT)
                    cache.deleteSetting(KEY_AI_KEY_ORIGIN)
                }
                if (mutableState.value.hasApiKey || mutableState.value.savedApiKeyOrigin.isNotEmpty()) {
                    updateState(bumpRevision = true) {
                        it.copy(hasApiKey = false, savedApiKeyOrigin = "")
                    }
                }
            } else {
                runCatching {
                    cache.putSetting(KEY_AI_KEY_PRESENT, "true")
                    if (storedOrigin.isNotBlank()) {
                        cache.putSetting(KEY_AI_KEY_ORIGIN, storedOrigin)
                    } else {
                        cache.deleteSetting(KEY_AI_KEY_ORIGIN)
                    }
                }
                if (!mutableState.value.hasApiKey || mutableState.value.savedApiKeyOrigin != storedOrigin) {
                    updateState(bumpRevision = true) {
                        it.copy(hasApiKey = true, savedApiKeyOrigin = storedOrigin)
                    }
                }
            }
            keyLoaded = true
        }
    }

    /**
     * 冷启动或回到首页时的静默检查：距上次检查超过 15 分钟或跨天（按北京时间上次检查日）时，
     * 带 `If-None-Match` 拉远端；304 只刷新 fetchedAt，200 且 revision/updatedAt
     * 变化时热更新首页词库。失败静默并退避，不阻塞首页。
     */
    fun refreshIfDue(preferences: AppPreferences, scope: CoroutineScope): Job? {
        if (!preferences.flowerQuotesEnabled) return null
        val active = remoteJobState.value
        if (active != null && !active.isCompleted) return active
        val candidate = scope.launch(start = CoroutineStart.LAZY) {
            try {
                initialize()
                if (remoteCheckDue()) {
                    try {
                        fetchRemoteIfDue()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // 单个地址失败已在 fetchRemoteLocked 内部汇总；这里只保护首页。
                    }
                }
                val date = today().toString()
                val provider = FlowerAiProvider.fromSetting(preferences.flowerAiProvider)
                val baseUrl = preferences.flowerAiBaseUrl.ifBlank { provider.defaultBaseUrl }
                if (preferences.flowerAiEnabled &&
                    mutableState.value.hasApiKeyFor(baseUrl) &&
                    customAttemptDate != date
                ) {
                    try {
                        generate(preferences, manual = false)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // 自定义 AI 静默失败不影响首页。
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 后台静默刷新失败不打扰首页。
            }
        }
        while (true) {
            val current = remoteJobState.value
            if (current != null && !current.isCompleted) {
                candidate.cancel()
                return current
            }
            if (remoteJobState.compareAndSet(current, candidate)) {
                candidate.invokeOnCompletion {
                    remoteJobState.compareAndSet(candidate, null)
                }
                candidate.start()
                return candidate
            }
        }
    }

    suspend fun saveApiKey(newKey: String, baseUrl: String = ""): Boolean {
        val trimmed = newKey.trim()
        val vault = apiKeyVault ?: return false
        if (trimmed.isEmpty()) return false
        val origin = openAiBaseUrlOrigin(baseUrl)?.takeIf(String::isNotBlank) ?: return false
        return keyMutex.withLock {
            val saved = runCatching {
                vault.save(Credentials(username = encodeFlowerAiVaultUser(origin), password = trimmed))
            }.isSuccess
            if (saved) {
                apiKey = trimmed
                keyLoaded = true
                runCatching {
                    cache.putSetting(KEY_AI_KEY_PRESENT, "true")
                    cache.putSetting(KEY_AI_KEY_ORIGIN, origin)
                }
                updateState(bumpRevision = true) {
                    it.copy(hasApiKey = true, savedApiKeyOrigin = origin)
                }
            }
            saved
        }
    }

    suspend fun clearApiKey(): Boolean = keyMutex.withLock {
        val cleared = runCatching { apiKeyVault?.clear() }.isSuccess
        if (cleared) {
            apiKey = null
            keyLoaded = true
            runCatching {
                cache.deleteSetting(KEY_AI_KEY_PRESENT)
                cache.deleteSetting(KEY_AI_KEY_ORIGIN)
            }
            updateState(bumpRevision = true) {
                it.copy(hasApiKey = false, savedApiKeyOrigin = "")
            }
        }
        cleared
    }

    /** 手动测试并生成：批量调用一次，把 10 个桶的新词一次写入本地缓存（每桶 8–10 句）。 */
    suspend fun generate(preferences: AppPreferences, manual: Boolean): FlowerGenerationResult {
        initialize()
        if (!preferences.flowerAiEnabled) return FlowerGenerationResult.Failure("请先开启自定义 AI 词库。")
        val provider = FlowerAiProvider.fromSetting(preferences.flowerAiProvider)
        val baseUrl = preferences.flowerAiBaseUrl.ifBlank { provider.defaultBaseUrl }
        if (baseUrl.isBlank()) return FlowerGenerationResult.Failure("请填写服务商 Base URL。")
        if (!isAllowedFlowerAiBaseUrl(baseUrl)) {
            return FlowerGenerationResult.Failure("Base URL 需要使用 https:// 开头（本机调试可用 localhost）。")
        }
        val (key, originAllowed) = keyMutex.withLock {
            apiKey to mutableState.value.hasApiKeyFor(baseUrl)
        }
        if (key == null) return FlowerGenerationResult.Failure("请先填写并保存 API Key。")
        if (!originAllowed) {
            return FlowerGenerationResult.Failure("服务商地址已变更或旧密钥缺少地址绑定，为保护密钥安全，请重新输入当前服务商的 API Key。")
        }
        val model = preferences.flowerAiModel.trim().ifBlank { provider.defaultModel }
        if (model.isBlank()) return FlowerGenerationResult.Failure("请填写模型 ID，或先拉取模型列表。")

        val dateLocal = today()
        val date = dateLocal.toString()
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
                    put("max_tokens", 4096)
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
                // 预约提醒只取本机模板，模型无须知道用户是否预约，也不能替用户编造签到时间。
                val context = runCatching { libraryContextProvider(dateLocal, updatedAt) }.getOrNull()
                val libraryBuckets = buildMap {
                    if (context != null && FLOWER_LIBRARY_BUCKET_MORNING in context.activeBuckets) {
                        put(FLOWER_LIBRARY_BUCKET_MORNING, listOf("明早有馆约，今晚早点睡"))
                    }
                    if (context != null && FLOWER_LIBRARY_BUCKET_CHECKIN in context.activeBuckets) {
                        put(FLOWER_LIBRARY_BUCKET_CHECKIN, listOf("记得在{checkInAt}前签到"))
                    }
                }
                val activeBucketNames = buckets.keys.map { it.name } + libraryBuckets.keys
                val stored = FlowerQuotePayload(
                    version = 3,
                    date = date,
                    updatedAt = updatedAt,
                    revision = "$date-$updatedAt",
                    source = "ai_generated",
                    activeBuckets = activeBucketNames,
                    model = model,
                    libraryBuckets = libraryBuckets,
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
        val provider = FlowerAiProvider.fromSetting(preferences.flowerAiProvider)
        val baseUrl = preferences.flowerAiBaseUrl.ifBlank { provider.defaultBaseUrl }
        if (baseUrl.isBlank()) return FlowerModelsResult.Failure("请填写服务商 Base URL。")
        if (!isAllowedFlowerAiBaseUrl(baseUrl)) {
            return FlowerModelsResult.Failure("Base URL 需要使用 https:// 开头（本机调试可用 localhost）。")
        }
        val override = keyOverride?.trim()?.takeIf(String::isNotBlank)
        val (storedKey, originAllowed) = keyMutex.withLock {
            apiKey to mutableState.value.hasApiKeyFor(baseUrl)
        }
        if (override == null && storedKey != null && !originAllowed) {
            return FlowerModelsResult.Failure("服务商地址已变更或旧密钥缺少地址绑定，为保护密钥安全，请重新输入当前服务商的 API Key。")
        }
        val key = override ?: storedKey
            ?: return FlowerModelsResult.Failure("请先填写 API Key。")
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

    /**
     * 「立即拉取最新语料」：绕过 15 分钟冷却与本地日期判断，依次尝试所有远端地址。
     * 返回明确结果，供配置页就地显示。
     */
    suspend fun pullLatestRemote(): FlowerRemotePullResult {
        initialize()
        return remoteMutex.withLock { fetchRemoteLocked() }
    }

    /** 清除远端缓存，恢复 App 内置词库；自定义 AI 缓存不受影响。 */
    suspend fun clearRemoteCache() {
        remoteJobState.getAndUpdate { null }?.cancel()
        remoteMutex.withLock {
            remoteEtag = null
            lastRemoteFailureAt = 0L
            runCatching {
                cache.deleteSetting(KEY_REMOTE_PAYLOAD)
                cache.deleteSetting(KEY_REMOTE_DATE)
                cache.deleteSetting(KEY_REMOTE_UPDATED_AT)
                cache.deleteSetting(KEY_REMOTE_REVISION)
                cache.deleteSetting(KEY_REMOTE_SOURCE)
                cache.deleteSetting(KEY_REMOTE_CONTEXT)
                cache.deleteSetting(KEY_REMOTE_MODEL)
                cache.deleteSetting(KEY_REMOTE_FETCHED_AT)
                cache.deleteSetting(KEY_REMOTE_ETAG)
                cache.deleteSetting(KEY_REMOTE_ATTEMPT)
            }
            updateState(bumpRevision = true) {
                it.copy(
                    remote = emptyMap(),
                    remoteUpdatedAt = 0L,
                    remoteDate = "",
                    remoteRevision = "",
                    remoteSource = "",
                    remoteContextLabel = "",
                    remoteModel = "",
                    remoteFetchedAt = 0L,
                )
            }
        }
    }

    private fun beijingDateOf(epochMillis: Long): LocalDate =
        Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(beijingTimeZone).date

    private fun remoteCheckDue(): Boolean {
        if (usableRemoteUrls().isEmpty()) return false
        val now = nowMillis()
        if (lastRemoteFailureAt > 0L && now - lastRemoteFailureAt < FLOWER_QUOTES_FAILURE_BACKOFF_MS) {
            return false
        }
        val current = mutableState.value
        if (current.remote.isEmpty()) return true
        if (current.remoteFetchedAt <= 0L) return true
        if (beijingDateOf(current.remoteFetchedAt) != beijingDateOf(now)) return true
        return now - current.remoteFetchedAt >= FLOWER_QUOTES_CHECK_INTERVAL_MS
    }

    private fun usableRemoteUrls(): List<String> =
        remoteUrls.map(String::trim).filter(String::isNotBlank).distinct()

    private suspend fun fetchRemoteIfDue(): FlowerRemotePullResult? =
        remoteMutex.withLock {
            if (!remoteCheckDue()) return@withLock null
            fetchRemoteLocked()
        }

    private suspend fun requestRemote(url: String, etag: String?): Triple<HttpStatusCode, String?, String> =
        withTimeout(remoteTimeoutMillis) {
            val response = client.get(url) {
                etag?.let { header(HttpHeaders.IfNoneMatch, it) }
            }
            val status = response.status
            val responseEtag = response.headers[HttpHeaders.ETag]
            val body = if (status.isSuccess()) response.bodyAsText() else ""
            Triple(status, responseEtag, body)
        }

    private suspend fun fetchRemoteLocked(): FlowerRemotePullResult {
        val urls = usableRemoteUrls()
        if (urls.isEmpty()) {
            return FlowerRemotePullResult.Failure("官方语料服务暂未开放，当前使用 App 内置词库。")
        }
        var lastError = "未知错误"
        for (url in urls) {
            if (!url.startsWith("https://")) {
                lastError = "地址必须使用 https"
                continue
            }
            try {
                var fetched = requestRemote(url, remoteEtag)
                if (fetched.first == HttpStatusCode.NotModified) {
                    if (mutableState.value.remote.isEmpty()) {
                        // 本地无有效正文却收到 304（如旧 ETag 残留），清 ETag 后无条件补拉一次。
                        remoteEtag = null
                        runCatching { cache.deleteSetting(KEY_REMOTE_ETAG) }
                        fetched = requestRemote(url, etag = null)
                    } else {
                        lastRemoteFailureAt = 0L
                        markRemoteChecked()
                        return FlowerRemotePullResult.UpToDate
                    }
                }
                if (!fetched.first.isSuccess()) {
                    lastError = "HTTP ${fetched.first.value}"
                    continue
                }
                val payload = parseOfficialRemoteFlowerQuotePayload(fetched.third)
                if (payload == null) {
                    lastError = "返回内容不符合官方语料格式"
                    continue
                }
                val incomingBuckets = flowerQuoteBuckets(payload)
                if (incomingBuckets.values.all { it.isEmpty() }) {
                    lastError = "返回词库没有可用台词"
                    continue
                }
                val currentState = mutableState.value
                val updatedAt = payload.updatedAt
                if (currentState.remoteUpdatedAt > 0L && updatedAt < currentState.remoteUpdatedAt) {
                    // 拒绝延迟备用源把本地较新的官方词库降级成旧版本。
                    lastError = "远端版本早于本机缓存"
                    continue
                }
                // 避免单个残缺桶覆写原有完整缓存：保留原有缓存中本次缺失的分桶。
                // 旧版远端 v2 可能没有 IN_CLASS / UPCOMING_SOON / UPCOMING_LATER，
                // 缺失的桶交由 resolveFlowerQuotePools 按桶回退 App 内置，不整体拒收。
                val mergedBuckets = if (currentState.remote.isEmpty()) {
                    incomingBuckets
                } else {
                    HomeIdleBucket.entries.mapNotNull { bucket ->
                        val lines = incomingBuckets[bucket]?.takeIf { it.isNotEmpty() }
                            ?: currentState.remote[bucket]?.takeIf { it.isNotEmpty() }
                        lines?.let { bucket to it }
                    }.toMap()
                }
                val revision = payload.effectiveRevision()
                val changed = currentState.remoteRevision != revision ||
                    currentState.remoteUpdatedAt != updatedAt ||
                    currentState.remote.isEmpty()
                val now = nowMillis()
                lastRemoteFailureAt = 0L
                val storedPayload = payload.copy(
                    buckets = mergedBuckets.mapKeys { it.key.name },
                )
                runCatching {
                    cache.putSetting(KEY_REMOTE_PAYLOAD, encodeFlowerQuotePayload(storedPayload))
                    cache.putSetting(KEY_REMOTE_DATE, payload.date)
                    cache.putSetting(KEY_REMOTE_UPDATED_AT, updatedAt.toString())
                    cache.putSetting(KEY_REMOTE_REVISION, revision)
                    cache.putSetting(KEY_REMOTE_SOURCE, payload.source)
                    cache.putSetting(KEY_REMOTE_CONTEXT, payload.contextLabel)
                    cache.putSetting(KEY_REMOTE_MODEL, payload.model)
                    cache.putSetting(KEY_REMOTE_FETCHED_AT, now.toString())
                    val etag = fetched.second?.takeIf(String::isNotBlank)
                    if (etag != null) {
                        remoteEtag = etag
                        cache.putSetting(KEY_REMOTE_ETAG, etag)
                    } else {
                        remoteEtag = null
                        cache.deleteSetting(KEY_REMOTE_ETAG)
                    }
                }
                updateState(bumpRevision = changed) {
                    it.copy(
                        remote = mergedBuckets,
                        remoteUpdatedAt = updatedAt,
                        remoteDate = payload.date,
                        remoteRevision = revision,
                        remoteSource = payload.source,
                        remoteContextLabel = payload.contextLabel,
                        remoteModel = payload.model,
                        remoteFetchedAt = now,
                    )
                }
                return if (changed) {
                    FlowerRemotePullResult.Updated(revision, updatedAt)
                } else {
                    FlowerRemotePullResult.UpToDate
                }
            } catch (timeout: TimeoutCancellationException) {
                lastError = "连接超时"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                lastError = "网络错误"
            }
        }
        lastRemoteFailureAt = nowMillis()
        return FlowerRemotePullResult.Failure(
            "无法获取官方语料库：$lastError（已依次尝试 ${urls.size} 个地址）",
        )
    }

    private fun markRemoteChecked() {
        val now = nowMillis()
        runCatching { cache.putSetting(KEY_REMOTE_FETCHED_AT, now.toString()) }
        updateState { it.copy(remoteFetchedAt = now) }
    }

    private fun loadCachedState(): FlowerQuoteState {
        val remotePayload = decodeFlowerQuotePayload(cache.setting(KEY_REMOTE_PAYLOAD))
        val customPayload = decodeFlowerQuotePayload(cache.setting(KEY_CUSTOM_PAYLOAD))
        val remote = remotePayload?.let(::flowerQuoteBuckets).orEmpty()
        val custom = customPayload?.let(::flowerQuoteBuckets).orEmpty()
        return FlowerQuoteState(
            hasApiKey = cache.setting(KEY_AI_KEY_PRESENT) == "true",
            savedApiKeyOrigin = cache.setting(KEY_AI_KEY_ORIGIN).orEmpty(),
            custom = custom,
            remote = remote,
            customUpdatedAt = cache.setting(KEY_CUSTOM_UPDATED_AT)?.toLongOrNull()
                ?: customPayload?.updatedAt ?: 0L,
            remoteUpdatedAt = cache.setting(KEY_REMOTE_UPDATED_AT)?.toLongOrNull()
                ?: remotePayload?.updatedAt ?: 0L,
            customDate = customPayload?.date.orEmpty(),
            remoteDate = remotePayload?.date.orEmpty(),
            remoteRevision = cache.setting(KEY_REMOTE_REVISION)
                ?: remotePayload?.effectiveRevision().orEmpty(),
            remoteSource = cache.setting(KEY_REMOTE_SOURCE) ?: remotePayload?.source.orEmpty(),
            remoteContextLabel = cache.setting(KEY_REMOTE_CONTEXT)
                ?: remotePayload?.contextLabel.orEmpty(),
            remoteModel = cache.setting(KEY_REMOTE_MODEL)
                ?: remotePayload?.model.orEmpty(),
            remoteFetchedAt = cache.setting(KEY_REMOTE_FETCHED_AT)?.toLongOrNull() ?: 0L,
            revision = if (custom.isNotEmpty() || remote.isNotEmpty()) 1 else 0,
        )
    }

    private fun updateState(
        bumpRevision: Boolean = false,
        transform: (FlowerQuoteState) -> FlowerQuoteState,
    ) {
        mutableState.update { current ->
            transform(current).copy(
                revision = if (bumpRevision) current.revision + 1 else current.revision,
            )
        }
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
internal val sharedFlowerQuoteHttpClient: HttpClient by lazy { createFlowerQuoteHttpClient() }

private fun encodeFlowerAiVaultUser(origin: String): String =
    "$FLOWER_AI_KEY_USER|$origin"

private fun decodeFlowerAiVaultOrigin(username: String): String {
    if (!username.startsWith("$FLOWER_AI_KEY_USER|")) return ""
    val raw = username.substringAfter("$FLOWER_AI_KEY_USER|")
    return openAiBaseUrlOrigin(raw).orEmpty()
}

private const val FLOWER_AI_KEY_USER = "flower-ai"
private const val KEY_AI_KEY_PRESENT = "flower.quotes.ai.keyPresent"
private const val KEY_AI_KEY_ORIGIN = "flower.quotes.ai.keyOrigin"
private const val KEY_REMOTE_PAYLOAD = "flower.quotes.remote.payload"
private const val KEY_REMOTE_DATE = "flower.quotes.remote.date"
private const val KEY_REMOTE_UPDATED_AT = "flower.quotes.remote.updatedAt"
private const val KEY_REMOTE_REVISION = "flower.quotes.remote.revision"
private const val KEY_REMOTE_SOURCE = "flower.quotes.remote.source"
private const val KEY_REMOTE_CONTEXT = "flower.quotes.remote.contextLabel"
private const val KEY_REMOTE_MODEL = "flower.quotes.remote.model"
private const val KEY_REMOTE_FETCHED_AT = "flower.quotes.remote.fetchedAt"
private const val KEY_REMOTE_ETAG = "flower.quotes.remote.etag"
/** v1 的「同一天只拉一次」标记；v2 已改用 fetchedAt + 15 分钟冷却，仅清理旧值。 */
private const val KEY_REMOTE_ATTEMPT = "flower.quotes.remote.attemptDate"
private const val KEY_CUSTOM_PAYLOAD = "flower.quotes.custom.payload"
private const val KEY_CUSTOM_DATE = "flower.quotes.custom.date"
private const val KEY_CUSTOM_UPDATED_AT = "flower.quotes.custom.updatedAt"
private const val KEY_CUSTOM_ATTEMPT = "flower.quotes.custom.attemptDate"
