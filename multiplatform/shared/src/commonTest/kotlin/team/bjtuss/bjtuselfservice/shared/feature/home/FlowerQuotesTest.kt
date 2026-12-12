package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FlowerQuotesTest {
    @Test
    fun plaintextAiEndpointsAreRestrictedToLoopback() {
        assertTrue(isAllowedFlowerAiBaseUrl("http://localhost:18797/v1"))
        assertTrue(isAllowedFlowerAiBaseUrl("http://127.0.0.1:18797"))
        assertFalse(isAllowedFlowerAiBaseUrl("http://localhost.example.org"))
        assertFalse(isAllowedFlowerAiBaseUrl("http://127.0.0.1@example.org"))
    }

    @Test
    fun sharedWorkerContractMatchesHomeQuotes() {
        assertTrue(FLOWER_QUOTES_REMOTE_URL.endsWith("/api/v1/quotes/latest"))
        assertNull(parseFlowerQuotePayload("""{"version":2,"buckets":{}}"""))
        val line = "周".repeat(24)
        assertEquals(line, sanitizeFlowerQuoteLine(line))
        assertNull(sanitizeFlowerQuoteLine("周".repeat(23) + "🌸"))
    }

    @Test
    fun openAiBaseUrlNormalizesTrailingSlashesAndVersionSegments() {
        val expected = "https://api.deepseek.com/v1"
        listOf(
            "https://api.deepseek.com",
            "https://api.deepseek.com/",
            "https://api.deepseek.com/v1",
            "https://api.deepseek.com/v1/",
            "https://api.deepseek.com/v1/chat/completions",
            "https://api.deepseek.com/v1/models",
        ).forEach { raw ->
            assertEquals(expected, normalizeOpenAiBaseUrl(raw), raw)
            assertEquals("$expected/models", openAiModelsUrl(raw), raw)
            assertEquals("$expected/chat/completions", openAiChatCompletionsUrl(raw), raw)
        }
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai",
            normalizeOpenAiBaseUrl("https://generativelanguage.googleapis.com/v1beta/openai/"),
        )
        assertEquals(
            "https://openrouter.ai/api/v1",
            normalizeOpenAiBaseUrl("https://openrouter.ai/api/v1/"),
        )
        assertEquals(
            "https://example.com/custom/v1",
            normalizeOpenAiBaseUrl("https://example.com/custom/v1"),
        )
        assertEquals(
            "https://example.com/v1",
            normalizeOpenAiBaseUrl("https://example.com"),
        )
    }

    @Test
    fun parsesOpenAiCompatibleModelLists() {
        val wrapped = """{"object":"list","data":[{"id":"deepseek-chat"},{"id":"deepseek-reasoner"},{"id":"deepseek-chat"}]}"""
        assertEquals(listOf("deepseek-chat", "deepseek-reasoner"), parseOpenAiModelIds(wrapped))
        val plain = """["gpt-4o-mini","gemini-2.0-flash"]"""
        assertEquals(listOf("gemini-2.0-flash", "gpt-4o-mini"), parseOpenAiModelIds(plain))
        assertEquals(emptyList(), parseOpenAiModelIds("not json"))
    }

    @Test
    fun extractsJsonFromMarkdownFenceAndSanitizesQuotesAndLength() {
        val raw = """
            好的，下面是今天的词库：
            ```json
            {
              "version": 1,
              "date": "2026-12-12",
              "updatedAt": 123,
              "buckets": {
                "URGENT_DDL": ["“还有 {ddlCount} 项，先别急着睡”", "{ddlCount} 项还没交", "", "   ", "这一句已经明显超过了二十四个字的硬性上限所以必须被丢弃"],
                "LATE_NIGHT": ["- 夜深了，早点睡", "这句话里有非法占位符 {other}，不能要"],
                "FRIDAY_FINISHED": ["周五收工啦"],
                "FINISHED_HEAVY_DAY": ["熬完 {count} 节，先吃口饭"],
                "FINISHED_TODAY": ["今天课上完了"],
                "FREE_WEEKDAY": ["今天全天没课"],
                "FREE_WEEKEND": ["周末躺平"]
              }
            }
            ```
            希望你喜欢。
        """.trimIndent()
        val payload = assertNotNull(parseFlowerQuotePayload(raw))
        assertEquals(1, payload.version)
        val buckets = flowerQuoteBuckets(payload)
        assertEquals(listOf("还有 {ddlCount} 项，先别急着睡", "{ddlCount} 项还没交"), buckets[HomeIdleBucket.URGENT_DDL])
        assertEquals(listOf("夜深了，早点睡"), buckets[HomeIdleBucket.LATE_NIGHT])
        assertEquals(listOf("熬完 {count} 节，先吃口饭"), buckets[HomeIdleBucket.FINISHED_HEAVY_DAY])
        assertNull(sanitizeFlowerQuoteLine("这一句已经明显超过了二十四个字的硬性上限所以必须被丢弃"))
        assertNull(sanitizeFlowerQuoteLine("{unknown} 占位符"))
        assertNull(sanitizeFlowerQuoteLine("   "))
    }

    @Test
    fun perBucketPriorityFallsBackFromCustomToRemoteToBuiltin() {
        val custom = mapOf(HomeIdleBucket.FREE_WEEKDAY to listOf("自定义工作日"))
        val remote = mapOf(
            HomeIdleBucket.FREE_WEEKDAY to listOf("远端工作日"),
            HomeIdleBucket.FREE_WEEKEND to listOf("远端周末"),
        )
        val builtin = mapOf(
            HomeIdleBucket.FREE_WEEKDAY to listOf("内置工作日"),
            HomeIdleBucket.FREE_WEEKEND to listOf("内置周末"),
            HomeIdleBucket.LATE_NIGHT to listOf("内置深夜"),
        )
        val active = resolveFlowerQuotePools(
            customAiActive = true,
            custom = custom,
            remote = remote,
            builtin = builtin,
        )
        assertEquals(listOf("自定义工作日"), active[HomeIdleBucket.FREE_WEEKDAY])
        assertEquals(listOf("远端周末"), active[HomeIdleBucket.FREE_WEEKEND])
        assertEquals(listOf("内置深夜"), active[HomeIdleBucket.LATE_NIGHT])

        val disabled = resolveFlowerQuotePools(
            customAiActive = false,
            custom = custom,
            remote = remote,
            builtin = builtin,
        )
        assertEquals(listOf("远端工作日"), disabled[HomeIdleBucket.FREE_WEEKDAY])
        assertEquals(listOf("远端周末"), disabled[HomeIdleBucket.FREE_WEEKEND])
    }

    @Test
    fun disablingQuotesKeepsOnlyTheFactLineAsMainText() {
        val scene = HomeIdleScene(
            bucket = HomeIdleBucket.FINISHED_TODAY,
            day = LocalDate(2026, 12, 12),
            courseCount = 3,
            ddlCount = 0,
            secondaryText = "今日 3 节课已全部结束",
            factText = "今日 3 节课已全部结束",
        )
        val on = homeIdleText(scene, quotesEnabled = true, quoteTemplate = "开心比什么都贵")
        assertEquals("开心比什么都贵", on.main)
        assertEquals("今日 3 节课已全部结束", on.secondary)

        val off = homeIdleText(scene, quotesEnabled = false, quoteTemplate = "开心比什么都贵")
        assertEquals("今日 3 节课已全部结束", off.main)
        assertNull(off.secondary)
    }

    @Test
    fun presetPromptLocksBucketsPlaceholdersAndLength() {
        val prompt = buildFlowerAiSystemPrompt("2026-12-12")
        HomeIdleBucket.entries.forEach { assertTrue("\"${it.name}\"" in prompt, "缺少分桶 ${it.name}") }
        assertTrue("{ddlCount}" in prompt)
        assertTrue("{count}" in prompt)
        assertTrue("18" in prompt)
        assertFalse("YYYY-MM-DD" in prompt)
        assertTrue("2026-12-12" in prompt)
    }
}
