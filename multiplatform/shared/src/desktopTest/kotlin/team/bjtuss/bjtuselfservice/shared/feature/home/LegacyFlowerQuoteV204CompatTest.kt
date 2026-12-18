package team.bjtuss.bjtuselfservice.shared.feature.home

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.feature.home.legacyv204.HomeIdleBucket as LegacyHomeIdleBucket
import team.bjtuss.bjtuselfservice.shared.feature.home.legacyv204.effectiveRevision as legacyEffectiveRevision
import team.bjtuss.bjtuselfservice.shared.feature.home.legacyv204.flowerQuoteBuckets as legacyFlowerQuoteBuckets
import team.bjtuss.bjtuselfservice.shared.feature.home.legacyv204.parseOfficialRemoteFlowerQuotePayload as parseLegacyOfficialRemoteFlowerQuotePayload

/**
 * 真实旧版 2.0.4（origin/main 3108eb9f）解析器对照测试：
 * 新 Worker 的 /v1/flower-quotes.json（公开 V2 契约）与 /api/v1/quotes/latest（V1 契约）
 * 必须能被旧版解析器完整接受并解析出可展示的小花台词。
 *
 * 设置环境变量 BJTU_LEGACY_RESPONSE_DIR 时读取本地隔离 Worker 实测保存的响应文件
 * legacy-v2-response.json / legacy-v1-response.json；未设置时使用同契约内嵌样本。
 * 设置 BJTU_LEGACY_REPORT_FILE 时把解析结果写入 JSON 报告。
 */
class LegacyFlowerQuoteV204CompatTest {
    @Test
    fun legacyV204ParserParsesProductionV2ResponseWithAllTenBuckets() {
        val source = responseSource("legacy-v2-response.json", EMBEDDED_V2)
        val payload = assertNotNull(
            parseLegacyOfficialRemoteFlowerQuotePayload(source.text),
            "2.0.4 旧版解析器必须接受新 Worker 的 /v1/flower-quotes.json 响应",
        )
        assertEquals(2, payload.version, "公开 V2 契约版本必须保持为 2")
        assertTrue(Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(payload.date), "V2 date 必须为 YYYY-MM-DD: ${payload.date}")
        if (source.origin == "embedded-sample") {
            assertEquals("2026-12-18", payload.date)
        }
        assertTrue(payload.revision.isNotBlank(), "V2 响应必须带非空 revision")
        val buckets = legacyFlowerQuoteBuckets(payload)
        assertEquals(
            LegacyHomeIdleBucket.entries.toSet(),
            buckets.keys,
            "旧版解析器应把 10 个分桶全部解析为可展示台词",
        )
        assertTrue(buckets.values.all { it.isNotEmpty() }, "每个分桶都应保留台词")
        if (source.origin == "embedded-sample") {
            assertTrue(
                buckets.getValue(LegacyHomeIdleBucket.URGENT_DDL).contains("还有{ddlCount}项待办要清"),
                "占位符台词应原样通过旧版 18 字与占位符校验",
            )
        }
        assertTrue(
            buckets.containsKey(LegacyHomeIdleBucket.IN_CLASS) &&
                buckets.containsKey(LegacyHomeIdleBucket.UPCOMING_SOON) &&
                buckets.containsKey(LegacyHomeIdleBucket.UPCOMING_LATER),
            "上课/临课三桶应被旧版识别",
        )
        recordReport("v2", source, payload.version, payload.revision, payload.date, buckets.mapKeys { it.key.name })
    }

    @Test
    fun legacyV204ParserParsesLegacyV1ResponseWithSevenBuckets() {
        val source = responseSource("legacy-v1-response.json", EMBEDDED_V1)
        val payload = assertNotNull(
            parseLegacyOfficialRemoteFlowerQuotePayload(source.text),
            "2.0.4 旧版解析器必须接受 /api/v1/quotes/latest 的 V1 响应",
        )
        assertEquals(1, payload.version)
        assertTrue(Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(payload.date), "V1 date 必须为 YYYY-MM-DD: ${payload.date}")
        if (source.origin == "embedded-sample") {
            assertEquals("2026-12-18", payload.date)
        }
        val buckets = legacyFlowerQuoteBuckets(payload)
        assertEquals(
            setOf(
                LegacyHomeIdleBucket.URGENT_DDL,
                LegacyHomeIdleBucket.LATE_NIGHT,
                LegacyHomeIdleBucket.FRIDAY_FINISHED,
                LegacyHomeIdleBucket.FINISHED_HEAVY_DAY,
                LegacyHomeIdleBucket.FINISHED_TODAY,
                LegacyHomeIdleBucket.FREE_WEEKDAY,
                LegacyHomeIdleBucket.FREE_WEEKEND,
            ),
            buckets.keys,
            "V1 契约只包含七个旧版分桶",
        )
        assertTrue(buckets.values.all { it.isNotEmpty() }, "七个旧版分桶都应保留台词")
        recordReport("v1", source, payload.version, payload.legacyEffectiveRevision(), payload.date, buckets.mapKeys { it.key.name })
    }

    @Test
    fun legacyV204ParserRejectsInternalV3SchemaSoPublicProjectionMustStayAtTwo() {
        val internalV3 = EMBEDDED_V2.replace("\"version\":2", "\"version\":3")
        assertNull(
            parseLegacyOfficialRemoteFlowerQuotePayload(internalV3),
            "2.0.4 解析器只接受 version 1..2；这正是公开 V2 投影必须输出 version 2 的原因",
        )
    }

    private data class ResponseSource(val text: String, val origin: String)

    private fun responseSource(fileName: String, fallback: String): ResponseSource {
        val dir = System.getenv("BJTU_LEGACY_RESPONSE_DIR")?.trim().orEmpty()
        if (dir.isNotEmpty()) {
            val file = File(dir, fileName)
            if (file.isFile) return ResponseSource(file.readText(), file.absolutePath)
        }
        return ResponseSource(fallback, "embedded-sample")
    }

    private fun recordReport(
        contract: String,
        source: ResponseSource,
        version: Int,
        revision: String,
        date: String,
        buckets: Map<String, List<String>>,
    ) {
        val path = System.getenv("BJTU_LEGACY_REPORT_FILE")?.trim().orEmpty()
        if (path.isEmpty()) return
        val file = File(path)
        file.parentFile?.mkdirs()
        val entry = buildString {
            append("  \"").append(contract).append("\": {")
            append("\"source\": \"").append(source.origin.replace("\\", "/")).append("\",")
            append("\"version\": ").append(version).append(",")
            append("\"revision\": \"").append(revision).append("\",")
            append("\"date\": \"").append(date).append("\",")
            append("\"parsedBucketCount\": ").append(buckets.size).append(",")
            append("\"sampleQuotes\": {")
            val sample = buckets.entries.take(3).joinToString(",") { (key, lines) ->
                "\"" + key + "\": \"" + lines.first().replace("\"", "\\\"") + "\""
            }
            append(sample)
            append("}}")
        }
        val existing = if (file.isFile) file.readText().trim() else ""
        val merged = if (existing.startsWith("{") && existing.endsWith("}")) {
            val inner = existing.substring(1, existing.length - 1).trim()
            if (inner.isEmpty()) "{\n" + entry + "\n}\n" else "{\n" + inner + ",\n" + entry + "\n}\n"
        } else {
            "{\n" + entry + "\n}\n"
        }
        file.writeText(merged)
    }

    private companion object {
        const val EMBEDDED_V2 = """{"version":2,"date":"2026-12-18","updatedAt":1766000000000,"revision":"2026-12-18-1766000000000","source":"manual_override","contextLabel":"测试语境","activeBuckets":["URGENT_DDL","LATE_NIGHT","FRIDAY_FINISHED","FINISHED_HEAVY_DAY","FINISHED_TODAY","FREE_WEEKDAY","FREE_WEEKEND","IN_CLASS","UPCOMING_SOON","UPCOMING_LATER"],"model":"test-model","buckets":{"URGENT_DDL":["还有{ddlCount}项待办要清","先做最急的那一件"],"LATE_NIGHT":["夜深了早点休息吧","明天再继续加油吧"],"FRIDAY_FINISHED":["周五啦上完{count}节课","周末终于可以歇一歇"],"FINISHED_HEAVY_DAY":["今天满课辛苦自己了","上完{count}节课放松下"],"FINISHED_TODAY":["今天课程全部结束啦","好好吃一顿犒劳自己"],"FREE_WEEKDAY":["今天没课慢慢安排就好","按自己的节奏过一天"],"FREE_WEEKEND":["周末无课把时间留给日常","睡到自然醒也很幸福"],"IN_CLASS":["撑住这节课很快就过去","认真听讲别犯困哦"],"UPCOMING_SOON":["收拾好东西准备去上课","带齐东西往教室走吧"],"UPCOMING_LATER":["今天稍后还有课先缓一缓","时间还宽裕先做点别的"]}}"""

        const val EMBEDDED_V1 = """{"version":1,"date":"2026-12-18","updatedAt":1766000000000,"buckets":{"URGENT_DDL":["还有{ddlCount}项待办要清","先做最急的那一件"],"LATE_NIGHT":["夜深了早点休息吧","明天再继续加油吧"],"FRIDAY_FINISHED":["周五啦上完{count}节课","周末终于可以歇一歇"],"FINISHED_HEAVY_DAY":["今天满课辛苦自己了","上完{count}节课放松下"],"FINISHED_TODAY":["今天课程全部结束啦","好好吃一顿犒劳自己"],"FREE_WEEKDAY":["今天没课慢慢安排就好","按自己的节奏过一天"],"FREE_WEEKEND":["周末无课把时间留给日常","睡到自然醒也很幸福"]}}"""
    }
}
