package team.bjtuss.bjtuselfservice.shared.network

import kotlin.math.roundToLong
import kotlin.random.Random
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import team.bjtuss.bjtuselfservice.shared.logging.AppLog

/**
 * 每个学校主机的请求节流与退避重试策略。
 *
 * - 教务 aa 有短窗口限流（约 3 秒内超过 8 个请求返回 HTTP 503），且负载均衡部分节点对
 *   `/course_selection/...` 偶发随机 404（2026-10-10 / 2026-12-14 实网探测）。因此 aa 串行、
 *   控制起始间隔，并对幂等 GET 的 429/502/503/504、随机 404 与瞬时网络异常分层退避重试。
 * - 智慧教学平台（123.121.147.7 / bksycenter.bjtu.edu.cn）此前 5 并发无间隔且零重试，
 *   作业同步瞬间突发 30+ 请求易触发风控或连接复位；现收敛并发、增加起始间隔并补齐
 *   429/502/503/504 与瞬时断连的带抖动指数退避。
 * - 严格原则：只有显式允许重试的幂等请求才重试（[SchoolHttpRequest.retryable] 默认仅 GET）；
 *   以 GET 发出的非幂等写操作显式设 false，POST 永不重放；HTTP 401/403 永不重试，立即交由
 *   响应分类器区分会话失效与风控拦截。
 */
data class HostRequestPolicy(
    val maxConcurrent: Int,
    val minStartIntervalMillis: Long = 0,
    /** 幂等 GET 的限流/过载退避档（覆盖 HTTP 429 / 502 / 503 / 504）。 */
    val throttleRetryDelaysMillis: List<Long> = emptyList(),
    /**
     * 幂等 GET 的 404 退避档；只在 404 属随机节点故障的主机（aa）配置。
     * 其他主机的确定性 404 不重试，避免无谓放大请求量。
     */
    val notFoundRetryDelaysMillis: List<Long> = emptyList(),
    /** 幂等 GET 遇瞬时传输异常（超时/连接复位等 [SchoolNetworkException]）时的退避档。 */
    val transientNetworkRetryDelaysMillis: List<Long> = emptyList(),
    /** 退避等待的抖动比例（0.0..0.5），避免多端/多任务在固定点同时撞击限流窗口。 */
    val jitterRatio: Double = 0.2,
    /** `Retry-After` 头与抖动放大后的单次等待封顶，避免异常响应头长时间卡死线程。 */
    val maxRetryDelayMillis: Long = 10_000L,
) {
    init {
        require(maxConcurrent >= 1)
        require(minStartIntervalMillis >= 0)
        require(jitterRatio in 0.0..0.5)
        require(maxRetryDelayMillis >= 0)
    }
}

internal const val AA_HOST = "aa.bjtu.edu.cn"
internal const val HTTP_SERVICE_UNAVAILABLE = 503
internal const val HTTP_NOT_FOUND = 404

/** aa 课表节点随机 404 的退避档（5 次重试共 6 次尝试；叠加 450ms 起始间隔仍远低于限流线）。 */
internal val AA_NOT_FOUND_RETRY_DELAYS_MILLIS = listOf(400L, 800L, 1_500L, 2_500L, 4_000L)

fun defaultHostRequestPolicy(host: String): HostRequestPolicy = when {
    host == AA_HOST -> HostRequestPolicy(
        maxConcurrent = 1,
        minStartIntervalMillis = 450,
        throttleRetryDelaysMillis = listOf(1_000, 2_000, 4_000),
        notFoundRetryDelaysMillis = AA_NOT_FOUND_RETRY_DELAYS_MILLIS,
        transientNetworkRetryDelaysMillis = listOf(600, 1_500),
    )
    host == "cas.bjtu.edu.cn" || host == "sso.bjtu.edu.cn" -> HostRequestPolicy(
        maxConcurrent = 1,
        minStartIntervalMillis = 150,
        throttleRetryDelaysMillis = listOf(800, 1_600, 3_200),
        transientNetworkRetryDelaysMillis = listOf(500, 1_200),
    )
    host == "mis.bjtu.edu.cn" -> HostRequestPolicy(
        maxConcurrent = 2,
        minStartIntervalMillis = 120,
        throttleRetryDelaysMillis = listOf(800, 1_600, 3_200),
        transientNetworkRetryDelaysMillis = listOf(500, 1_200),
    )
    // 智慧教学（作业/课件）：从 5 并发无间隔收敛为 2 并发 + 150ms 间隔 + 退避重试，
    // 避免一次拉取 30+ 课程作业列表形成并发风暴触发限流或复位连接。
    host == "123.121.147.7" || host == "bksycenter.bjtu.edu.cn" -> HostRequestPolicy(
        maxConcurrent = 2,
        minStartIntervalMillis = 150,
        throttleRetryDelaysMillis = listOf(800, 1_600, 3_200),
        transientNetworkRetryDelaysMillis = listOf(600, 1_500),
    )
    host == "bksy.bjtu.edu.cn" -> HostRequestPolicy(
        maxConcurrent = 2,
        minStartIntervalMillis = 120,
        throttleRetryDelaysMillis = listOf(800, 1_600),
        transientNetworkRetryDelaysMillis = listOf(500, 1_200),
    )
    host == CampusWebVpn.HOST -> HostRequestPolicy(
        maxConcurrent = 2,
        minStartIntervalMillis = 150,
        throttleRetryDelaysMillis = listOf(800, 1_600),
        transientNetworkRetryDelaysMillis = listOf(500, 1_200),
    )
    // 录播服务器（lmtN.bjtu.edu.cn:8880）：课程回放要并发抓分片，给 4 条连接。
    host.startsWith("lmt") && host.endsWith(".bjtu.edu.cn") -> HostRequestPolicy(
        maxConcurrent = 4,
        throttleRetryDelaysMillis = listOf(500, 1_000),
        transientNetworkRetryDelaysMillis = listOf(500, 1_200),
    )
    else -> HostRequestPolicy(
        maxConcurrent = 2,
        throttleRetryDelaysMillis = listOf(800, 1_600),
        transientNetworkRetryDelaysMillis = listOf(500, 1_200),
    )
}

/**
 * 单个主机的并发闸门 + 起始间隔 + 统一预算退避重试（含随机抖动与 `Retry-After` 支持）。
 * 退避期间继续占用许可，让同主机其他请求一起等待；只重试 [SchoolHttpRequest.retryable] 为 true
 * 的请求（默认仅 GET），显式关闭的写请求与 POST 永不重放。
 */
internal class HostRequestGate(
    private val policy: HostRequestPolicy,
    private val jitterRandom: () -> Double = { Random.nextDouble() },
    private val sleep: suspend (Long) -> Unit = ::delay,
) {
    private val permits = Semaphore(policy.maxConcurrent)
    private val spacing = Mutex()
    private var lastStart: TimeSource.Monotonic.ValueTimeMark? = null

    suspend fun run(
        request: SchoolHttpRequest,
        execute: suspend () -> SchoolHttpResponse,
    ): SchoolHttpResponse = permits.withPermit {
        val retryable = request.retryable && request.method == SchoolHttpMethod.GET
        var throttleIndex = 0
        var notFoundIndex = 0
        var transientIndex = 0
        val maxTotalRetries =
            policy.throttleRetryDelaysMillis.size +
                policy.notFoundRetryDelaysMillis.size +
                policy.transientNetworkRetryDelaysMillis.size
        var totalRetries = 0

        while (true) {
            val response = try {
                spaced(execute)
            } catch (error: CancellationException) {
                throw error
            } catch (error: SchoolNetworkException) {
                if (
                    !retryable ||
                    transientIndex >= policy.transientNetworkRetryDelaysMillis.size ||
                    totalRetries >= maxTotalRetries
                ) {
                    throw error
                }
                val baseDelay = policy.transientNetworkRetryDelaysMillis[transientIndex++]
                totalRetries += 1
                val waitMillis = applyJitter(baseDelay)
                logRetry(request.url, reason = "net-${error.classifyNetworkFailure().name.lowercase()}", attempt = totalRetries, waitMillis = waitMillis)
                if (waitMillis > 0) sleep(waitMillis)
                continue
            }

            if (!retryable) return@withPermit response

            val retryDelayMillis: Long? = when {
                response.statusCode in THROTTLE_RETRY_STATUS_CODES &&
                    throttleIndex < policy.throttleRetryDelaysMillis.size &&
                    totalRetries < maxTotalRetries -> {
                    val base = policy.throttleRetryDelaysMillis[throttleIndex++]
                    val retryAfter = parseRetryAfterMillis(response.header("Retry-After"))
                    val effectiveBase = if (retryAfter != null) maxOf(base, retryAfter) else base
                    applyJitter(effectiveBase)
                }
                response.statusCode == HTTP_NOT_FOUND &&
                    notFoundIndex < policy.notFoundRetryDelaysMillis.size &&
                    totalRetries < maxTotalRetries -> {
                    applyJitter(policy.notFoundRetryDelaysMillis[notFoundIndex++])
                }
                else -> null
            }

            if (retryDelayMillis == null) return@withPermit response
            totalRetries += 1
            logRetry(request.url, reason = "http-${response.statusCode}", attempt = totalRetries, waitMillis = retryDelayMillis)
            if (retryDelayMillis > 0) sleep(retryDelayMillis)
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }

    private fun applyJitter(baseMillis: Long): Long {
        if (baseMillis <= 0L) return 0L
        val capped = if (policy.maxRetryDelayMillis > 0) minOf(baseMillis, policy.maxRetryDelayMillis) else baseMillis
        if (policy.jitterRatio <= 0.0) return capped
        val sample = jitterRandom().coerceIn(0.0, 1.0)
        // [-jitterRatio, +jitterRatio] 均匀抖动
        val factor = 1.0 + (sample * 2.0 - 1.0) * policy.jitterRatio
        val jittered = (capped * factor).roundToLong().coerceAtLeast(1L)
        return if (policy.maxRetryDelayMillis > 0) minOf(jittered, policy.maxRetryDelayMillis) else jittered
    }

    private suspend fun spaced(execute: suspend () -> SchoolHttpResponse): SchoolHttpResponse {
        if (policy.minStartIntervalMillis > 0) {
            spacing.withLock {
                val elapsed = lastStart?.elapsedNow()?.inWholeMilliseconds
                if (elapsed != null && elapsed < policy.minStartIntervalMillis) {
                    sleep(policy.minStartIntervalMillis - elapsed)
                }
                lastStart = TimeSource.Monotonic.markNow()
            }
        }
        return execute()
    }

    private fun logRetry(url: String, reason: String, attempt: Int, waitMillis: Long) {
        AppLog.d(
            "SchoolHttp",
            "retrying request url=${safeEndpointLabel(url)} reason=$reason attempt=$attempt waitMs=$waitMillis",
        )
    }
}

private val THROTTLE_RETRY_STATUS_CODES = setOf(
    HTTP_TOO_MANY_REQUESTS,
    HTTP_BAD_GATEWAY,
    HTTP_SERVICE_UNAVAILABLE,
    HTTP_GATEWAY_TIMEOUT,
)

internal fun parseRetryAfterMillis(headerValue: String?): Long? {
    val seconds = headerValue?.trim()?.toLongOrNull() ?: return null
    if (seconds <= 0L) return null
    return seconds.coerceAtMost(60L) * 1_000L
}
