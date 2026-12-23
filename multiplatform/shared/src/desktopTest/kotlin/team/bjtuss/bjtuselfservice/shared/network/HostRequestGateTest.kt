package team.bjtuss.bjtuselfservice.shared.network

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HostRequestGateTest {
    private val get = SchoolHttpRequest(SchoolHttpMethod.GET, "https://aa.bjtu.edu.cn/x")
    private val post = SchoolHttpRequest(SchoolHttpMethod.POST, "https://aa.bjtu.edu.cn/x")
    private fun response(status: Int) = SchoolHttpResponse(status, "https://aa.bjtu.edu.cn/x", emptyMap(), ByteArray(0))

    @Test fun defaultPolicySerializesAaAndBoundsSmartPlatformWithBackoff() {
        val aa = defaultHostRequestPolicy(AA_HOST)
        assertEquals(1, aa.maxConcurrent)
        assertTrue(aa.minStartIntervalMillis > 0)
        assertTrue(aa.throttleRetryDelaysMillis.isNotEmpty())
        assertTrue(aa.transientNetworkRetryDelaysMillis.isNotEmpty())
        assertEquals(1, defaultHostRequestPolicy("cas.bjtu.edu.cn").maxConcurrent)
        assertEquals(1, defaultHostRequestPolicy("sso.bjtu.edu.cn").maxConcurrent)
        // 智慧教学收敛为 2 并发 + 起始间隔 + 限流/瞬时网络退避，防止并发风暴触发风控。
        val smartIp = defaultHostRequestPolicy("123.121.147.7")
        val smartHttps = defaultHostRequestPolicy("bksycenter.bjtu.edu.cn")
        assertEquals(2, smartIp.maxConcurrent)
        assertEquals(2, smartHttps.maxConcurrent)
        assertTrue(smartIp.minStartIntervalMillis > 0)
        assertTrue(smartIp.throttleRetryDelaysMillis.isNotEmpty())
        assertTrue(smartIp.transientNetworkRetryDelaysMillis.isNotEmpty())
        // 录播服务器要并发抓分片。
        assertEquals(4, defaultHostRequestPolicy("lmt1.bjtu.edu.cn").maxConcurrent)
        assertEquals(2, defaultHostRequestPolicy("mail.bjtu.edu.cn").maxConcurrent)
    }

    @Test fun throttledGetIsRetriedWithBackoffUntilSuccess() = runBlocking {
        val gate = HostRequestGate(HostRequestPolicy(1, throttleRetryDelaysMillis = listOf(5, 5, 5)))
        val calls = AtomicInteger()
        val result = gate.run(get) { response(if (calls.incrementAndGet() < 3) 503 else 200) }
        assertEquals(200, result.statusCode)
        assertEquals(3, calls.get())
    }

    @Test fun aaPolicyRetriesNotFoundOnIdempotentGets() {
        val aa = defaultHostRequestPolicy(AA_HOST)
        assertTrue(aa.notFoundRetryDelaysMillis.isNotEmpty(), "aa policy must configure 404 retries")
        assertEquals(
            emptyList(),
            defaultHostRequestPolicy("mail.bjtu.edu.cn").notFoundRetryDelaysMillis,
            "deterministic 404s on other hosts must not be retried",
        )
    }

    @Test fun notFoundGetIsRetriedUntilNodeSucceeds() = runBlocking {
        val gate = HostRequestGate(HostRequestPolicy(1, notFoundRetryDelaysMillis = listOf(5, 5, 5)))
        val calls = AtomicInteger()
        // 404 → 404 → 200：随机节点场景，第二次重试命中正常节点。
        val result = gate.run(get) {
            val call = calls.incrementAndGet()
            response(if (call < 3) 404 else 200)
        }
        assertEquals(200, result.statusCode)
        assertEquals(3, calls.get())
    }

    @Test fun notFoundGetKeepsFinal404AfterAllDelays() = runBlocking {
        val gate = HostRequestGate(HostRequestPolicy(1, notFoundRetryDelaysMillis = listOf(5, 5)))
        val calls = AtomicInteger()
        val result = gate.run(get) { calls.incrementAndGet(); response(404) }
        assertEquals(404, result.statusCode)
        assertEquals(3, calls.get())
    }

    @Test fun notFoundLadderTakesOverAfterThrottleRetryTurns404() = runBlocking {
        val gate = HostRequestGate(
            HostRequestPolicy(1, throttleRetryDelaysMillis = listOf(5), notFoundRetryDelaysMillis = listOf(5)),
        )
        val calls = AtomicInteger()
        // 503 →（限流梯子重试）→ 404 →（404 梯子接手）→ 200。
        val result = gate.run(get) {
            when (calls.incrementAndGet()) {
                1 -> response(503)
                2 -> response(404)
                else -> response(200)
            }
        }
        assertEquals(200, result.statusCode)
        assertEquals(3, calls.get())
    }

    @Test fun notFoundRetryStopsOnOtherStatuses() = runBlocking {
        val gate = HostRequestGate(HostRequestPolicy(1, notFoundRetryDelaysMillis = listOf(5, 5)))
        val calls = AtomicInteger()
        // 401（会话失效）不能被 404 梯子吞掉重试。
        val result = gate.run(get) { calls.incrementAndGet(); response(401) }
        assertEquals(401, result.statusCode)
        assertEquals(1, calls.get())
    }

    @Test fun notFoundNeverReplaysPost() = runBlocking {
        val gate = HostRequestGate(HostRequestPolicy(1, notFoundRetryDelaysMillis = listOf(5, 5)))
        val calls = AtomicInteger()
        assertEquals(404, gate.run(post) { calls.incrementAndGet(); response(404) }.statusCode)
        assertEquals(1, calls.get())
    }

    @Test fun throttledGetGivesUpAfterConfiguredRetries() = runBlocking {
        val gate = HostRequestGate(HostRequestPolicy(1, throttleRetryDelaysMillis = listOf(5, 5)))
        val calls = AtomicInteger()
        val result = gate.run(get) { calls.incrementAndGet(); response(503) }
        assertEquals(503, result.statusCode)
        assertEquals(3, calls.get())
    }

    @Test fun postIsNeverReplayed() = runBlocking {
        val gate = HostRequestGate(HostRequestPolicy(1, throttleRetryDelaysMillis = listOf(5, 5)))
        val calls = AtomicInteger()
        assertEquals(503, gate.run(post) { calls.incrementAndGet(); response(503) }.statusCode)
        assertEquals(1, calls.get())
    }

    @Test fun startsAreSpacedAndConcurrencyIsBounded() = runBlocking {
        val gate = HostRequestGate(HostRequestPolicy(1, minStartIntervalMillis = 60))
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val starts = java.util.Collections.synchronizedList(mutableListOf<Long>())
        List(4) {
            async {
                gate.run(get) {
                    starts += System.nanoTime()
                    peak.updateAndGet { maxOf(it, active.incrementAndGet()) }
                    delay(5)
                    active.decrementAndGet()
                    response(200)
                }
            }
        }.awaitAll()
        assertEquals(1, peak.get())
        val gaps = starts.sorted().zipWithNext { a, b -> (b - a) / 1_000_000 }
        assertTrue(gaps.all { it >= 55 }, "gaps=$gaps")
    }

    @Test fun retries429And502WithRetryAfterAndJitter() = runBlocking {
        val waits = mutableListOf<Long>()
        val gate = HostRequestGate(
            policy = HostRequestPolicy(
                maxConcurrent = 1,
                throttleRetryDelaysMillis = listOf(100, 200),
                jitterRatio = 0.2,
                maxRetryDelayMillis = 5_000,
            ),
            jitterRandom = { 1.0 }, // 上界 +20%
            sleep = { waits += it },
        )
        val calls = AtomicInteger()
        val result = gate.run(get) {
            when (calls.incrementAndGet()) {
                1 -> SchoolHttpResponse(429, get.url, headers = mapOf("Retry-After" to listOf("2")))
                2 -> response(502)
                else -> response(200)
            }
        }
        assertEquals(200, result.statusCode)
        assertEquals(3, calls.get())
        // 第一次尊重 Retry-After=2s (+20% -> 2400ms)，第二次 200ms (+20% -> 240ms)
        assertEquals(listOf(2_400L, 240L), waits)
    }

    @Test fun interleaved404Then503StillRetriesUnderUnifiedBudget() = runBlocking {
        val gate = HostRequestGate(
            HostRequestPolicy(
                maxConcurrent = 1,
                throttleRetryDelaysMillis = listOf(10),
                notFoundRetryDelaysMillis = listOf(10),
                jitterRatio = 0.0,
            ),
            sleep = {},
        )
        val calls = AtomicInteger()
        // 404 → 503 → 200：修复旧实现先跑 503 梯子再跑 404 梯子导致 404 后遇 503 不重试的缺陷。
        val result = gate.run(get) {
            when (calls.incrementAndGet()) {
                1 -> response(404)
                2 -> response(503)
                else -> response(200)
            }
        }
        assertEquals(200, result.statusCode)
        assertEquals(3, calls.get())
    }

    @Test fun retriesTransientNetworkExceptionForGetButNeverForPost() = runBlocking {
        val gate = HostRequestGate(
            HostRequestPolicy(1, transientNetworkRetryDelaysMillis = listOf(10, 20), jitterRatio = 0.0),
            sleep = {},
        )
        val getCalls = AtomicInteger()
        val ok = gate.run(get) {
            if (getCalls.incrementAndGet() < 3) throw SchoolNetworkException("reset")
            response(200)
        }
        assertEquals(200, ok.statusCode)
        assertEquals(3, getCalls.get())

        val postCalls = AtomicInteger()
        val failed = runCatching {
            gate.run(post) {
                postCalls.incrementAndGet()
                throw SchoolNetworkException("reset")
            }
        }
        assertTrue(failed.exceptionOrNull() is SchoolNetworkException)
        assertEquals(1, postCalls.get())
    }

    @Test fun forbidden403IsNeverRetried() = runBlocking {
        val gate = HostRequestGate(
            HostRequestPolicy(
                maxConcurrent = 1,
                throttleRetryDelaysMillis = listOf(10, 20),
                notFoundRetryDelaysMillis = listOf(10, 20),
            ),
            sleep = {},
        )
        val calls = AtomicInteger()
        assertEquals(403, gate.run(get) { calls.incrementAndGet(); response(403) }.statusCode)
        assertEquals(1, calls.get())
    }

    @Test fun retryableFlagDefaultsToMethodSemantics() {
        assertTrue(get.retryable, "default GET keeps the existing retry behavior")
        assertFalse(post.retryable, "POST stays non-retryable by default")
        assertFalse(get.copy(retryable = false).retryable)
    }

    @Test fun getWithRetryableFalseIsNeverRetriedByAnyLadder() = runBlocking {
        val gate = HostRequestGate(
            HostRequestPolicy(
                maxConcurrent = 1,
                throttleRetryDelaysMillis = listOf(1),
                notFoundRetryDelaysMillis = listOf(1),
                transientNetworkRetryDelaysMillis = listOf(1),
                jitterRatio = 0.0,
            ),
            sleep = {},
        )
        val nonRetryable = get.copy(retryable = false)

        val httpCalls = AtomicInteger()
        assertEquals(503, gate.run(nonRetryable) { httpCalls.incrementAndGet(); response(503) }.statusCode)
        assertEquals(1, httpCalls.get())
        assertEquals(404, gate.run(nonRetryable) { httpCalls.incrementAndGet(); response(404) }.statusCode)
        assertEquals(2, httpCalls.get())

        val networkCalls = AtomicInteger()
        val failed = runCatching {
            gate.run(nonRetryable) {
                networkCalls.incrementAndGet()
                throw SchoolNetworkException("read timed out")
            }
        }
        assertTrue(failed.exceptionOrNull() is SchoolNetworkException)
        assertEquals(1, networkCalls.get())
    }
}
