package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.feature.home.FLOWER_QUOTES_REMOTE_URLS

/**
 * 生产源边界回归：正式构建的默认公开数据源必须指向 flower-quotes-worker 的 V3 入口，
 * 不得包含任何测试 Worker 地址（public-data-worker / bjtu-public-data-test）。
 */
class PublicDataSourceProductionUrlTest {
    @Test
    fun productionDefaultPublicDataUrlTargetsFlowerQuotesWorkerV3() {
        assertEquals(
            listOf(PUBLIC_DATA_PRODUCTION_REMOTE_URL),
            PUBLIC_DATA_REMOTE_URLS,
            "默认公开数据地址列表应只包含正式公有后端 V3 入口",
        )
        val url = PUBLIC_DATA_REMOTE_URLS.single()
        assertEquals(
            "https://flower-quotes-worker.zjgworkpsn.workers.dev/v3/public-data.json",
            url,
        )
        assertTrue(url.startsWith("https://", ignoreCase = true), "只允许 HTTPS 公开地址")
        val uri = URI(url)
        assertEquals("https", uri.scheme)
        assertEquals("flower-quotes-worker.zjgworkpsn.workers.dev", uri.host)
        assertEquals("/v3/public-data.json", uri.path)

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
                "生产默认公开数据地址不得命中测试 Worker 或本地地址：$forbidden",
            )
        }
        assertEquals("flower-quotes-worker.zjgworkpsn.workers.dev", PUBLIC_DATA_PRODUCTION_HOST)
        assertTrue(
            PUBLIC_DATA_REMOTE_URLS.all { URI(it).host == PUBLIC_DATA_PRODUCTION_HOST },
            "所有默认公开数据地址都必须落在正式公有后端域名",
        )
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
    fun legacyFlowerQuotesDefaultStillTargetsProductionFlowerQuotesWorker() {
        assertEquals(1, FLOWER_QUOTES_REMOTE_URLS.size)
        val uri = URI(FLOWER_QUOTES_REMOTE_URLS.single())
        assertEquals("https", uri.scheme)
        assertEquals("flower-quotes-worker.zjgworkpsn.workers.dev", uri.host)
        assertEquals("/v1/flower-quotes.json", uri.path)
        val lower = FLOWER_QUOTES_REMOTE_URLS.single().lowercase()
        assertFalse(lower.contains("public-data-test"))
        assertFalse(lower.contains("public-data-worker"))
        assertFalse(lower.contains("bjtu-public-data-test"))
    }

    private companion object {
        const val PUBLIC_DATA_PRODUCTION_HOST = "flower-quotes-worker.zjgworkpsn.workers.dev"
    }
}
