package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PublicDataContractTest {
    @Test
    fun fixtureParsesAnnouncementsHolidaysAndNonOfficialOrigin() {
        val result = parsePublicDataSourceJson(PUBLIC_DATA_FIXTURE_V1_JSON)
        val payload = assertIs<PublicDataParseResult.Valid>(result, result.toString()).payload
        assertEquals(1, payload.version)
        assertEquals(1797552000000L, payload.updatedAt)
        assertEquals("2026-12-18-fixture-1", payload.revision)
        assertEquals(PublicDataOrigin.COMMUNITY, payload.originType)
        assertEquals("非官方 · 社区整理", payload.originType.label)
        assertEquals(2, payload.announcements.size)
        val first = payload.announcements.first()
        assertEquals("fixture-announcement-1", first.id)
        assertEquals("【示例】期末考试周日程提醒", first.title)
        assertTrue(first.body.isNotBlank())
        assertEquals("https://example.invalid/notices/fixture-1", first.url)
        assertEquals(4, payload.holidays.size)
        assertEquals(listOf("2027-01-01", "2027-01-16", "2027-02-22", "2027-02-28"), payload.holidays.map { it.date })
        assertEquals("调休上班", payload.holidays.last().kindLabel())
        assertEquals("校历事件", payload.holidays[2].kindLabel())
    }

    @Test
    fun missingOptionalFieldsAndUnknownKeysAreTolerated() {
        val json = """
            {
              "version": 1,
              "updatedAt": 123,
              "futureTopLevelField": {"anything": true},
              "holidays": [
                {"date": "2027-01-01", "name": "元旦", "futureHolidayField": 1}
              ]
            }
        """.trimIndent()
        val payload = assertIs<PublicDataParseResult.Valid>(parsePublicDataSourceJson(json)).payload
        assertTrue(payload.announcements.isEmpty())
        assertEquals(1, payload.holidays.size)
        assertEquals("v1-123", payload.effectiveRevision())
        assertEquals("community", payload.origin)
        assertEquals(PublicDataOrigin.COMMUNITY, payload.originType)
        assertEquals("holiday", payload.holidays.single().kind)

        val announcementsOnly = """
            {"version":1,"updatedAt":456,"announcements":[{"id":"a1","title":"示例公告"}]}
        """.trimIndent()
        val parsed = assertIs<PublicDataParseResult.Valid>(parsePublicDataSourceJson(announcementsOnly)).payload
        assertEquals(1, parsed.announcements.size)
        assertEquals("", parsed.announcements.single().body)
        assertTrue(parsed.holidays.isEmpty())
        assertNull(parsed.announcements.single().url)
    }

    @Test
    fun missingOrUnsupportedRequiredFieldsRejectTheWholePayload() {
        val missingVersion = """{"updatedAt":1,"holidays":[{"date":"2027-01-01","name":"元旦"}]}"""
        val missingVersionReason = assertIs<PublicDataParseResult.Invalid>(parsePublicDataSourceJson(missingVersion)).reason
        assertTrue("version" in missingVersionReason, missingVersionReason)

        val futureVersion = """{"version":2,"updatedAt":1,"holidays":[{"date":"2027-01-01","name":"元旦"}]}"""
        val futureReason = assertIs<PublicDataParseResult.Invalid>(parsePublicDataSourceJson(futureVersion)).reason
        assertTrue("不支持的数据版本：2" in futureReason, futureReason)

        val missingUpdatedAt = """{"version":1,"holidays":[{"date":"2027-01-01","name":"元旦"}]}"""
        val updatedAtReason = assertIs<PublicDataParseResult.Invalid>(parsePublicDataSourceJson(missingUpdatedAt)).reason
        assertTrue("updatedAt" in updatedAtReason, updatedAtReason)

        val zeroUpdatedAt = """{"version":1,"updatedAt":0,"holidays":[{"date":"2027-01-01","name":"元旦"}]}"""
        assertIs<PublicDataParseResult.Invalid>(parsePublicDataSourceJson(zeroUpdatedAt))

        val noContent = """{"version":1,"updatedAt":1,"announcements":[],"holidays":[]}"""
        val emptyReason = assertIs<PublicDataParseResult.Invalid>(parsePublicDataSourceJson(noContent)).reason
        assertTrue("没有可用" in emptyReason, emptyReason)

        assertIs<PublicDataParseResult.Invalid>(parsePublicDataSourceJson(""))
        assertIs<PublicDataParseResult.Invalid>(parsePublicDataSourceJson("not json"))
        assertIs<PublicDataParseResult.Invalid>(parsePublicDataSourceJson("[]"))
        assertIs<PublicDataParseResult.Invalid>(parsePublicDataSourceJson("<html><body>hi</body></html>"))
        val truncated = """{"version":1,"updatedAt":1,"holidays":[{"date":"2027-01-01","name":"元旦"}]} trailing"""
        assertIs<PublicDataParseResult.Invalid>(parsePublicDataSourceJson(truncated))
    }

    @Test
    fun missingFieldsInsideItemsDropOnlyAffectedItems() {
        val json = """
            {
              "version": 1,
              "updatedAt": 1000,
              "announcements": [
                {"id": "missing-title", "body": "无标题"},
                {"title": "缺少 id"},
                {"id": "valid-1", "title": "有效公告", "body": "正文"},
                {"id": "valid-1", "title": "重复 id 应被去重"}
              ],
              "holidays": [
                {"date": "2027-13-40", "name": "非法日期"},
                {"date": "2027-01-01"},
                {"date": "2027-01-02", "name": "有效假日", "kind": "unknown-kind"}
              ]
            }
        """.trimIndent()
        val payload = assertIs<PublicDataParseResult.Valid>(parsePublicDataSourceJson(json)).payload
        assertEquals(listOf("valid-1"), payload.announcements.map { it.id })
        assertEquals("有效公告", payload.announcements.single().title)
        assertEquals(listOf("2027-01-02"), payload.holidays.map { it.date })
        assertEquals("holiday", payload.holidays.single().kind)

        val allInvalidItems = """
            {"version":1,"updatedAt":1000,"announcements":[{"id":"x"}],"holidays":[{"date":"bad","name":"y"}]}
        """.trimIndent()
        val reason = assertIs<PublicDataParseResult.Invalid>(parsePublicDataSourceJson(allInvalidItems)).reason
        assertTrue("没有可用" in reason, reason)
    }

    @Test
    fun officialOriginOnlyWhenExplicitlyMarkedOtherwiseCommunity() {
        val official = """
            {"version":1,"updatedAt":1,"origin":"official","holidays":[{"date":"2027-01-01","name":"元旦"}]}
        """.trimIndent()
        val officialPayload = assertIs<PublicDataParseResult.Valid>(parsePublicDataSourceJson(official)).payload
        assertEquals(PublicDataOrigin.OFFICIAL, officialPayload.originType)
        assertEquals("官方发布", officialPayload.originType.label)

        val upperCaseOfficial = """
            {"version":1,"updatedAt":1,"origin":" OFFICIAL ","holidays":[{"date":"2027-01-01","name":"元旦"}]}
        """.trimIndent()
        val upperPayload = assertIs<PublicDataParseResult.Valid>(parsePublicDataSourceJson(upperCaseOfficial)).payload
        assertEquals(PublicDataOrigin.OFFICIAL, upperPayload.originType)

        for (origin in listOf("community", "unknown", "")) {
            val payload = assertIs<PublicDataParseResult.Valid>(
                parsePublicDataSourceJson(
                    """{"version":1,"updatedAt":1,"origin":"$origin","holidays":[{"date":"2027-01-01","name":"元旦"}]}""",
                ),
            ).payload
            assertEquals(PublicDataOrigin.COMMUNITY, payload.originType, "origin=$origin")
        }
        assertEquals(PublicDataOrigin.COMMUNITY, PublicDataState().origin)
        assertEquals("非官方 · 社区整理", PublicDataOrigin.COMMUNITY.label)
        assertTrue(PublicDataOrigin.COMMUNITY.notice.contains("非学校官方发布"))
        assertTrue(PublicDataOrigin.OFFICIAL.notice.contains("官方"))
    }

    @Test
    fun sanitizesTextUrlsAndCapsEntries() {
        val json = """
            {
              "version": 1,
              "updatedAt": 1000,
              "announcements": [
                {"id": "u1", "title": "坏链接", "url": "javascript:alert(1)"},
                {"id": "u2", "title": "明文", "url": "http://example.invalid/a"},
                {"id": "u3", "title": "控制字符\u0001标题", "url": "https://example.invalid/a"},
                {"id": "u4", "title": "多行", "body": "第一行\n第二行\t制表", "publishedAt": " 2026-12-16 "},
                {"id": "u5", "title": "长正文", "body": "长"}
              ],
              "holidays": [{"date": "2027-01-01", "name": "元旦"}]
            }
        """.trimIndent()
        val payload = assertIs<PublicDataParseResult.Valid>(parsePublicDataSourceJson(json)).payload
        // 控制字符（NUL/SOH）出现在标题的条目被丢弃，而不是渲染成乱码。
        assertEquals(listOf("u1", "u2", "u4", "u5"), payload.announcements.map { it.id })
        assertNull(payload.announcements[0].url)
        assertNull(payload.announcements[1].url)
        assertEquals("第一行\n第二行\t制表", payload.announcements[2].body)
        assertEquals("2026-12-16", payload.announcements[2].publishedAt)
        assertEquals(PublicDataHoliday("2027-01-01", "元旦"), payload.holidays.single())

        val many = buildString {
            append("""{"version":1,"updatedAt":1,"announcements":[""")
            repeat(PUBLIC_DATA_MAX_ANNOUNCEMENTS + 5) { index ->
                if (index > 0) append(',')
                append("""{"id":"id-$index","title":"公告$index"}""")
            }
            append("],\"holidays\":[")
            repeat(PUBLIC_DATA_MAX_HOLIDAYS + 5) { index ->
                if (index > 0) append(',')
                val day = (index % 28) + 1
                val month = (index / 28) % 12 + 1
                val date = "2027-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
                append("""{"date":"$date","name":"假日$index"}""")
            }
            append("]}")
        }
        val capped = assertIs<PublicDataParseResult.Valid>(parsePublicDataSourceJson(many)).payload
        assertEquals(PUBLIC_DATA_MAX_ANNOUNCEMENTS, capped.announcements.size)
        assertEquals(PUBLIC_DATA_MAX_HOLIDAYS, capped.holidays.size)

        val longBody = """{"version":1,"updatedAt":1,"announcements":[{"id":"long","title":"长","body":"${"字".repeat(1_000)}"}]}"""
        val truncated = assertIs<PublicDataParseResult.Valid>(parsePublicDataSourceJson(longBody)).payload
        assertEquals(600, truncated.announcements.single().body.length)
    }

    @Test
    fun cachedPayloadRoundTripsAndRejectsIncompatibleCache() {
        val payload = assertIs<PublicDataParseResult.Valid>(parsePublicDataSourceJson(PUBLIC_DATA_FIXTURE_V1_JSON)).payload
        val encoded = encodePublicDataPayload(payload)
        val decoded = assertNotNull(decodeCachedPublicDataPayload(encoded))
        assertEquals(payload, decoded)
        assertNull(decodeCachedPublicDataPayload(""))
        assertNull(decodeCachedPublicDataPayload("corrupt"))
        assertNull(decodeCachedPublicDataPayload("""{"version":2,"updatedAt":1,"holidays":[{"date":"2027-01-01","name":"元旦"}]}"""))
        assertFalse(encoded.isEmpty())
    }
}
