package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import io.ktor.client.engine.mock.respond
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.feature.home.FLOWER_QUOTES_REMOTE_URLS

/**
 * 生产源边界回归：正式构建的默认公开数据源与小花台词都必须从 [PUBLIC_BACKEND_ORIGINS] 派生，
 * 优先走可直连的自定义域名，并保留 `flower-quotes-worker.zjgworkpsn.workers.dev` 长期兜底；
 * 不得包含任何测试 Worker 地址（public-data-worker / bjtu-public-data-test）。
 */
class PublicDataSourceProductionUrlTest {
    @Test
    fun unavailableResponseSurvivesFallbackNetworkFailure() = kotlinx.coroutines.runBlocking {
        val client = io.ktor.client.HttpClient(io.ktor.client.engine.mock.MockEngine { request ->
            if (request.url.host == "backup.invalid") error("offline")
            respond("{}", io.ktor.http.HttpStatusCode.ServiceUnavailable)
        })
        try {
            val result = HttpPublicDataSourceFetcher(
                client = client,
                urls = listOf("https://first.invalid/", "https://backup.invalid/"),
            ).fetch(null)
            assertTrue(result is PublicDataSourceFetchResult.Failure)
            assertTrue("服务器已响应" in result.reason && "503" in result.reason)
        } finally {
            client.close()
        }
    }

    @Test
    fun productionDefaultPublicDataUrlsPreferCustomDomainAndKeepWorkersDevFallback() {
        val expectedUrls = listOf(
            "https://flower.myaiworkplatformzjg.xyz/v3/public-data.json",
            "https://flower-quotes-worker.zjgworkpsn.workers.dev/v3/public-data.json",
        )
        assertEquals(expectedUrls, PUBLIC_DATA_REMOTE_URLS)
        assertEquals(expectedUrls.first(), PUBLIC_DATA_PRODUCTION_REMOTE_URL)
        assertEquals(
            listOf(PUBLIC_BACKEND_CUSTOM_ORIGIN, PUBLIC_BACKEND_WORKERS_DEV_ORIGIN),
            PUBLIC_BACKEND_ORIGINS,
        )

        PUBLIC_DATA_REMOTE_URLS.forEach { url ->
            assertTrue(url.startsWith("https://", ignoreCase = true), "只允许 HTTPS 公开地址: $url")
            val uri = URI(url)
            assertEquals("https", uri.scheme)
            assertTrue(
                uri.host in ALLOWED_PRODUCTION_HOSTS,
                "公开数据地址必须落在已登记的正式公有后端域名：${uri.host}",
            )
            assertEquals("/v3/public-data.json", uri.path)
            assertNoForbiddenTokens(url)
        }
        assertEquals(CUSTOM_PRODUCTION_HOST, URI(PUBLIC_DATA_REMOTE_URLS.first()).host)
        assertEquals(WORKERS_DEV_PRODUCTION_HOST, URI(PUBLIC_DATA_REMOTE_URLS.last()).host)
    }

    @Test
    fun defaultFetcherUsesHttpFetcherAgainstProductionUrls() {
        assertTrue(PUBLIC_DATA_REMOTE_URLS.isNotEmpty())
        assertTrue(
            defaultPublicDataSourceFetcher() is HttpPublicDataSourceFetcher,
            "配置了正式生产地址时应走 HTTPS 只读取数器",
        )
        assertFalse(
            defaultPublicDataSourceFetcher() is FixturePublicDataSourceFetcher,
            "生产默认取数器不得回退到仓库 fixture",
        )
    }

    @Test
    fun flowerQuotesDefaultsShareSameOrderedOriginsAsPublicData() {
        val expectedUrls = listOf(
            "https://flower.myaiworkplatformzjg.xyz/v1/flower-quotes.json",
            "https://flower-quotes-worker.zjgworkpsn.workers.dev/v1/flower-quotes.json",
        )
        assertEquals(expectedUrls, FLOWER_QUOTES_REMOTE_URLS)
        FLOWER_QUOTES_REMOTE_URLS.forEach { url ->
            val uri = URI(url)
            assertEquals("https", uri.scheme)
            assertTrue(uri.host in ALLOWED_PRODUCTION_HOSTS)
            assertEquals("/v1/flower-quotes.json", uri.path)
            assertNoForbiddenTokens(url)
        }
    }

    private fun assertNoForbiddenTokens(url: String) {
        val lower = url.lowercase()
        listOf(
            "bjtu-public-data-test",
            "public-data-test",
            "public-data-worker",
            "public-data/v1.json",
            "localhost",
            "127.0.0.1",
        ).forEach { forbidden ->
            assertFalse(
                lower.contains(forbidden),
                "生产默认公有后端地址不得命中测试 Worker 或本地地址：$forbidden",
            )
        }
    }

    private companion object {
        const val CUSTOM_PRODUCTION_HOST = "flower.myaiworkplatformzjg.xyz"
        const val WORKERS_DEV_PRODUCTION_HOST = "flower-quotes-worker.zjgworkpsn.workers.dev"
        val ALLOWED_PRODUCTION_HOSTS = setOf(CUSTOM_PRODUCTION_HOST, WORKERS_DEV_PRODUCTION_HOST)
    }
}
