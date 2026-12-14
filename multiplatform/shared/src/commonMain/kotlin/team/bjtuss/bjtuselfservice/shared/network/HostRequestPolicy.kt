package team.bjtuss.bjtuselfservice.shared.network

import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * 每个学校主机的请求节流策略。
 *
 * 教务 aa 有短窗口限流：约 3 秒内超过 8 个请求就返回 HTTP 503（约 600 字节，几十毫秒即回），
 * 按 1 次/秒持续请求不会触发，且 1 秒内恢复（2026-10-10 实网探测）。因此 aa 串行、
 * 控制起始间隔，并对幂等 GET 的 503 退避重试；智慧教学可承受更高并发。
 *
 * 2026-12-14 实网探测：aa 的负载均衡部分节点把 course_selection 课表路径下线，
 * 同一 GET 随机返回 404（179 字节 Not Found 页，秒回），notice/examine/score 等其余
 * 路径不受影响。404 属随机节点分配、不随时间恢复，单独用更短更密的退避档
 * （[AA_NOT_FOUND_RETRY_DELAYS_MILLIS]）多试几次即可，拉长等待不提高命中率。
 * 节奏仍 ≤1 次/秒（叠加 400ms 起始间隔），远低于 3 秒 8 请求的限流线。
 */
data class HostRequestPolicy(
    val maxConcurrent: Int,
    val minStartIntervalMillis: Long = 0,
    /** 幂等 GET 的 503 退避档。 */
    val throttleRetryDelaysMillis: List<Long> = emptyList(),
    /**
     * 幂等 GET 的 404 退避档；只在 404 属随机节点故障的主机（aa）配置。
     * 其他主机的确定性 404 不重试，避免无谓放大请求量。
     */
    val notFoundRetryDelaysMillis: List<Long> = emptyList(),
) {
    init {
        require(maxConcurrent >= 1)
        require(minStartIntervalMillis >= 0)
    }
}

internal const val AA_HOST = "aa.bjtu.edu.cn"
internal const val HTTP_SERVICE_UNAVAILABLE = 503
internal const val HTTP_NOT_FOUND = 404

/** aa 课表节点 404 的退避档：短而密（节点随机分配，等久了没用）。末档后放弃，保持响应体。 */
internal val AA_NOT_FOUND_RETRY_DELAYS_MILLIS = listOf(500L, 1_000L, 2_000L, 4_000L)

fun defaultHostRequestPolicy(host: String): HostRequestPolicy = when {
    host == AA_HOST -> HostRequestPolicy(
        maxConcurrent = 1,
        minStartIntervalMillis = 400,
        throttleRetryDelaysMillis = listOf(1_000, 2_000, 4_000),
        notFoundRetryDelaysMillis = AA_NOT_FOUND_RETRY_DELAYS_MILLIS,
    )
    host == "cas.bjtu.edu.cn" || host == "sso.bjtu.edu.cn" -> HostRequestPolicy(maxConcurrent = 1)
    // 智慧教学（作业/课件）：原 Android 由 OkHttp 默认每主机 5 并发。
    host == "123.121.147.7" || host == "bksycenter.bjtu.edu.cn" -> HostRequestPolicy(maxConcurrent = 5)
    // 录播服务器（lmtN.bjtu.edu.cn:8880）：课程回放要并发抓分片，给 4 条连接，
    // 与共享层的分片并发数一致；录播服务器本来就是给浏览器多路播放用的。
    host.startsWith("lmt") && host.endsWith(".bjtu.edu.cn") -> HostRequestPolicy(maxConcurrent = 4)
    else -> HostRequestPolicy(maxConcurrent = 2)
}

/**
 * 单个主机的并发闸门 + 起始间隔 + 503/404 退避；退避期间继续占用许可，
 * 让同主机其他请求一起等待。404 重试只给 aa 的幂等 GET；POST 永不重放。
 */
internal class HostRequestGate(private val policy: HostRequestPolicy) {
    private val permits = Semaphore(policy.maxConcurrent)
    private val spacing = Mutex()
    private var lastStart: TimeSource.Monotonic.ValueTimeMark? = null

    suspend fun run(
        request: SchoolHttpRequest,
        execute: suspend () -> SchoolHttpResponse,
    ): SchoolHttpResponse = permits.withPermit {
        var response = spaced(execute)
        if (request.method != SchoolHttpMethod.GET) return@withPermit response
        // 503 限流梯子（2026-10-10 实测节奏）与 404 随机节点梯子分开走：
        // 任一次拿到第三种状态码（200 正常、401/403 会话失效等）都立即交给调用方。
        for (backoff in policy.throttleRetryDelaysMillis) {
            if (response.statusCode != HTTP_SERVICE_UNAVAILABLE) break
            delay(backoff)
            response = spaced(execute)
        }
        for (backoff in policy.notFoundRetryDelaysMillis) {
            if (response.statusCode != HTTP_NOT_FOUND) break
            delay(backoff)
            response = spaced(execute)
        }
        response
    }

    private suspend fun spaced(execute: suspend () -> SchoolHttpResponse): SchoolHttpResponse {
        if (policy.minStartIntervalMillis > 0) {
            spacing.withLock {
                val elapsed = lastStart?.elapsedNow()?.inWholeMilliseconds
                if (elapsed != null && elapsed < policy.minStartIntervalMillis) {
                    delay(policy.minStartIntervalMillis - elapsed)
                }
                lastStart = TimeSource.Monotonic.markNow()
            }
        }
        return execute()
    }
}
