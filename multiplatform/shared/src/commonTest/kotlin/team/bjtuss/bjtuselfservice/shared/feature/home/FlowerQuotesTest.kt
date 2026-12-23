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
        assertTrue(FLOWER_QUOTES_REMOTE_URLS.isNotEmpty(), "官方远端语料地址不能为空，否则拉取按钮不可用")
        assertTrue(
            FLOWER_QUOTES_REMOTE_URLS.all { it.startsWith("https://") && it.endsWith("/v1/flower-quotes.json") },
            "官方远端语料地址应为 HTTPS v2 接口",
        )
        assertNull(parseFlowerQuotePayload("""{"version":4,"buckets":{}}"""))
        val exact18 = "周".repeat(18)
        assertEquals(exact18, sanitizeFlowerQuoteLine(exact18, HomeIdleBucket.FREE_WEEKEND))
        assertNull(sanitizeFlowerQuoteLine("周".repeat(19), HomeIdleBucket.FREE_WEEKEND))
        // {ddlCount} counts as 2 display chars ("99"), so 16 Han + {ddlCount} = 18 display chars.
        val ddl18 = "还有{ddlCount}项重要作业要尽快交上去呀"
        assertEquals(ddl18, sanitizeFlowerQuoteLine(ddl18, HomeIdleBucket.URGENT_DDL))
        assertNull(sanitizeFlowerQuoteLine("还有{ddlCount}项超级紧急的期末大作业要今晚交上去呀", HomeIdleBucket.URGENT_DDL))
        // Reject newlines and Unicode line/paragraph separators.
        assertNull(sanitizeFlowerQuoteLine("夜深了\n早点睡", HomeIdleBucket.LATE_NIGHT))
        assertNull(sanitizeFlowerQuoteLine("夜深了\u2028早点睡", HomeIdleBucket.LATE_NIGHT))
        assertNull(sanitizeFlowerQuoteLine("夜深了\u2029早点睡", HomeIdleBucket.LATE_NIGHT))
        // Per-bucket placeholder rules.
        assertNotNull(sanitizeFlowerQuoteLine("周五 {count} 节课全收工", HomeIdleBucket.FRIDAY_FINISHED))
        assertNotNull(sanitizeFlowerQuoteLine("今天 {count} 节课圆满结束", HomeIdleBucket.FINISHED_TODAY))
        assertNull(sanitizeFlowerQuoteLine("今天 {count} 节没课", HomeIdleBucket.FREE_WEEKDAY))
        assertNull(sanitizeFlowerQuoteLine("还有 {ddlCount} 项", HomeIdleBucket.FINISHED_TODAY))
    }

    @Test
    fun sourceLabelsAreUserFriendlyAndNeverLeakRawUnknownValues() {
        assertEquals("官方每日更新", flowerQuoteSourceLabel("ai_generated"))
        assertEquals("官方每日更新", flowerQuoteSourceLabel("mixed_override"))
        assertEquals("官方精选下发", flowerQuoteSourceLabel("manual_override"))
        assertEquals("官方默认词库", flowerQuoteSourceLabel("worker_fallback"))
        assertEquals("官方语料库", flowerQuoteSourceLabel("internal_debug_v9"))
        assertEquals("官方语料库", flowerQuoteSourceLabel(""))
    }

    @Test
    fun previewReplacesTemplatePlaceholdersWithNaturalSampleNumbers() {
        assertEquals(
            "还有 3 项，上完 3 节就收工",
            renderFlowerQuotePreview("还有 {ddlCount} 项，上完 {count} 节就收工"),
        )
        assertEquals("周末愉快", renderFlowerQuotePreview("周末愉快"))
    }

    @Test
    fun formatsShortTimestampsAndClockForInfoCard() {
        val zone = kotlinx.datetime.TimeZone.of("Asia/Shanghai")
        val epoch = kotlin.time.Instant.parse("2026-12-13T16:06:00Z").toEpochMilliseconds()
        assertEquals("12-14 00:06", formatFlowerTimestampShort(epoch, zone))
        assertEquals("00:06", formatFlowerClock(epoch, zone))
        assertEquals("尚未同步", formatFlowerTimestampShort(0L, zone))
        assertEquals("", formatFlowerClock(0L, zone))
    }

    @Test
    fun switchingSourceModeImmediatelyInvalidatesDeckWhileHotUpdatePreservesCurrentQuote() {
        var aiEnabled = true
        var rev = 1
        var remoteLine = "官方第一句"
        val deck = HomeIdleQuoteDeck(
            pools = {
                if (aiEnabled) {
                    mapOf(HomeIdleBucket.FREE_WEEKEND to listOf("专属自定义句"))
                } else {
                    mapOf(HomeIdleBucket.FREE_WEEKEND to listOf(remoteLine))
                }
            },
            sourcesRevision = { rev },
            sourceModeKey = { "$aiEnabled:true" },
        )
        val scene = HomeIdleScene(
            bucket = HomeIdleBucket.FREE_WEEKEND,
            day = LocalDate(2026, 12, 12),
            courseCount = 0,
            ddlCount = 0,
            secondaryText = "周末全天无课",
        )
        assertEquals("专属自定义句", deck.settle(scene))

        // Active switch from custom AI to official immediately switches the displayed quote.
        aiEnabled = false
        assertEquals("官方第一句", deck.settle(scene))

        // Background hot-update bumps revision only -> current quote stays stable until advance().
        remoteLine = "官方热更新句"
        rev = 2
        assertEquals("官方第一句", deck.settle(scene))
        assertEquals("官方热更新句", deck.advance(scene))
    }

    @Test
    fun parsesBothV2AndLegacyV1Payloads() {
        val v2 = assertNotNull(
            parseFlowerQuotePayload(
                """
                {
                  "version": 2,
                  "date": "2026-12-12",
                  "updatedAt": 1765518720000,
                  "revision": "2026-12-12-1765518720000",
                  "source": "manual_override",
                  "contextLabel": "农历冬月初四 · 冬季 · 周六",
                  "activeBuckets": ["URGENT_DDL"],
                  "model": "gemini-4-neon",
                  "buckets": {"URGENT_DDL": ["还有 {ddlCount} 项"]}
                }
                """.trimIndent(),
            ),
        )
        assertEquals(2, v2.version)
        assertEquals("2026-12-12-1765518720000", v2.effectiveRevision())
        assertEquals("官方精选下发", flowerQuoteSourceLabel(v2.source))
        assertEquals("gemini-4-neon", v2.model)

        val v1 = assertNotNull(
            parseFlowerQuotePayload(
                """{"version":1,"date":"2026-12-12","updatedAt":123,"buckets":{"LATE_NIGHT":["夜深了"]}}""",
            ),
        )
        assertEquals("2026-12-12-123", v1.effectiveRevision())
        assertEquals("官方语料库", flowerQuoteSourceLabel(v1.source))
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
        assertEquals(10, HomeIdleBucket.entries.size)
        assertTrue("UPCOMING_SOON" in prompt && "UPCOMING_LATER" in prompt)
        assertFalse("UPCOMING_CLASS" in prompt)
        for (forbidden in listOf("快出门", "马上上课", "要迟到了", "冲去教室")) {
            assertTrue(forbidden in prompt, "UPCOMING_LATER 提示词应明确禁止 $forbidden")
        }
        assertTrue("{ddlCount}" in prompt)
        assertTrue("{count}" in prompt)
        assertTrue("18" in prompt)
        assertFalse("YYYY-MM-DD" in prompt)
        assertTrue("2026-12-12" in prompt)
    }

    @Test
    fun classBucketsParseWithoutPlaceholdersAndRespectThirtyCap() {
        assertEquals(30, MAX_PER_BUCKET)
        listOf(
            HomeIdleBucket.IN_CLASS,
            HomeIdleBucket.UPCOMING_SOON,
            HomeIdleBucket.UPCOMING_LATER,
        ).forEach { bucket ->
            assertTrue(allowedFlowerPlaceholders(bucket).isEmpty(), bucket.name)
        }
        assertNull(sanitizeFlowerQuoteLine("这节课有 {count} 节", HomeIdleBucket.IN_CLASS))
        assertNull(sanitizeFlowerQuoteLine("还有 {ddlCount} 项", HomeIdleBucket.UPCOMING_SOON))
        assertNull(sanitizeFlowerQuoteLine("还有 {count} 节", HomeIdleBucket.UPCOMING_LATER))
        val payload = parseFlowerQuotePayload(
            """
            {
              "version": 2,
              "date": "2026-12-14",
              "updatedAt": 1766000000000,
              "revision": "2026-12-14-1766000000000",
              "buckets": {
                "IN_CLASS": ["撑住，这节课很快就过去", "认真听讲别犯困"],
                "UPCOMING_SOON": ["收拾好东西，准备去上课"],
                "UPCOMING_LATER": ["今天稍后还有课，先缓一缓"]
              }
            }
            """.trimIndent(),
        )
        val buckets = flowerQuoteBuckets(assertNotNull(payload))
        assertEquals(listOf("撑住，这节课很快就过去", "认真听讲别犯困"), buckets[HomeIdleBucket.IN_CLASS])
        assertEquals(listOf("收拾好东西，准备去上课"), buckets[HomeIdleBucket.UPCOMING_SOON])
        assertEquals(listOf("今天稍后还有课，先缓一缓"), buckets[HomeIdleBucket.UPCOMING_LATER])

        val many = mapOf(
            "IN_CLASS" to (1..40).map { index -> "课堂短句${index}要专心" },
        )
        assertEquals(30, sanitizeFlowerQuoteBuckets(many)[HomeIdleBucket.IN_CLASS]?.size)
    }

    @Test
    fun oldRemoteOrCustomCacheMissingClassBucketsFallsBackOnlyThoseBucketsToBuiltin() {
        val builtin = HomeIdleQuotePools.all()
        val remoteOld = mapOf(
            HomeIdleBucket.URGENT_DDL to listOf("远端催交句"),
            HomeIdleBucket.FREE_WEEKEND to listOf("远端周末句"),
        )
        val official = resolveFlowerQuotePools(
            customAiActive = false,
            custom = emptyMap(),
            remote = remoteOld,
            builtin = builtin,
        )
        assertEquals(listOf("远端催交句"), official[HomeIdleBucket.URGENT_DDL])
        assertEquals(builtin.getValue(HomeIdleBucket.IN_CLASS), official[HomeIdleBucket.IN_CLASS])
        assertEquals(builtin.getValue(HomeIdleBucket.UPCOMING_SOON), official[HomeIdleBucket.UPCOMING_SOON])
        assertEquals(builtin.getValue(HomeIdleBucket.UPCOMING_LATER), official[HomeIdleBucket.UPCOMING_LATER])

        // Old BYOK cache with only the original seven buckets: new class buckets fall back
        // to builtin (not the official remote pool) while existing custom buckets win.
        val customOld = mapOf(
            HomeIdleBucket.URGENT_DDL to listOf("自定义催交句"),
            HomeIdleBucket.FREE_WEEKEND to listOf("自定义周末句"),
        )
        val remoteWithNew = mapOf(
            HomeIdleBucket.URGENT_DDL to listOf("远端催交句"),
            HomeIdleBucket.IN_CLASS to listOf("远端上课句"),
            HomeIdleBucket.UPCOMING_SOON to listOf("远端即将上课句"),
            HomeIdleBucket.UPCOMING_LATER to listOf("远端稍后有课句"),
        )
        val custom = resolveFlowerQuotePools(
            customAiActive = true,
            custom = customOld,
            remote = remoteWithNew,
            builtin = builtin,
        )
        assertEquals(listOf("自定义催交句"), custom[HomeIdleBucket.URGENT_DDL])
        assertEquals(builtin.getValue(HomeIdleBucket.IN_CLASS), custom[HomeIdleBucket.IN_CLASS])
        assertEquals(builtin.getValue(HomeIdleBucket.UPCOMING_SOON), custom[HomeIdleBucket.UPCOMING_SOON])
        assertEquals(builtin.getValue(HomeIdleBucket.UPCOMING_LATER), custom[HomeIdleBucket.UPCOMING_LATER])
        assertEquals(builtin.getValue(HomeIdleBucket.LATE_NIGHT), custom[HomeIdleBucket.LATE_NIGHT])

        val officialNew = resolveFlowerQuotePools(
            customAiActive = false,
            custom = emptyMap(),
            remote = remoteWithNew,
            builtin = builtin,
        )
        assertEquals(listOf("远端上课句"), officialNew[HomeIdleBucket.IN_CLASS])
        assertEquals(listOf("远端即将上课句"), officialNew[HomeIdleBucket.UPCOMING_SOON])
        assertEquals(listOf("远端稍后有课句"), officialNew[HomeIdleBucket.UPCOMING_LATER])
    }
}
