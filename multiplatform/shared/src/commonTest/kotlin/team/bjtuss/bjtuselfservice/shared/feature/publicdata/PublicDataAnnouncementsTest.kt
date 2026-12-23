package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class PublicDataAnnouncementsTest {
    private val beijing = TimeZone.of("Asia/Shanghai")
    private val losAngeles = TimeZone.of("America/Los_Angeles")
    private val now = Instant.parse("2026-12-23T12:00:00+08:00")

    @Test
    fun stableReadKeyUsesIdOrDeterministicHashFallback() {
        val withId = PublicDataAnnouncement(id = "  ann-2026-1 ", title = "标题", publishedAt = "2026-12-23T10:32:00+08:00")
        assertEquals("ann-2026-1", withId.stableReadKey())

        val withoutIdA = PublicDataAnnouncement(id = "", title = "无 ID 公告", publishedAt = "2026-12-23T10:32:00+08:00")
        val withoutIdB = PublicDataAnnouncement(id = "   ", title = "无 ID 公告", publishedAt = "2026-12-23T10:32:00+08:00")
        val withoutIdDifferentTime = PublicDataAnnouncement(id = "", title = "无 ID 公告", publishedAt = "2026-12-24T10:32:00+08:00")
        val withoutIdDifferentTitle = PublicDataAnnouncement(id = "", title = "另一条公告", publishedAt = "2026-12-23T10:32:00+08:00")

        assertTrue(withoutIdA.stableReadKey().startsWith("hash:"))
        assertEquals(withoutIdA.stableReadKey(), withoutIdB.stableReadKey())
        assertNotEquals(withoutIdA.stableReadKey(), withoutIdDifferentTime.stableReadKey())
        assertNotEquals(withoutIdA.stableReadKey(), withoutIdDifferentTitle.stableReadKey())
    }

    @Test
    fun sortsByPinnedLevelPriorityAndPublishedTimeDescending() {
        val normalOld = PublicDataAnnouncement(
            id = "old",
            title = "较早普通公告",
            publishedAt = "2026-12-20T08:00:00+08:00",
        )
        val normalNew = PublicDataAnnouncement(
            id = "new",
            title = "较新普通公告",
            publishedAt = "2026-12-23T10:32:00+08:00",
        )
        val higherPriority = PublicDataAnnouncement(
            id = "prio",
            title = "高数值优先级公告",
            publishedAt = "2026-12-19T08:00:00+08:00",
            priority = 10,
        )
        val important = PublicDataAnnouncement(
            id = "important",
            title = "重要公告",
            publishedAt = "2026-12-18T08:00:00+08:00",
            level = "important",
        )
        val urgent = PublicDataAnnouncement(
            id = "urgent",
            title = "紧急公告",
            publishedAt = "2026-12-17T08:00:00+08:00",
            level = "urgent",
        )
        val pinned = PublicDataAnnouncement(
            id = "pinned",
            title = "置顶公告",
            publishedAt = "2026-12-10T08:00:00+08:00",
            pinned = true,
        )

        val sorted = sortPublicDataAnnouncements(listOf(normalOld, normalNew, higherPriority, important, urgent, pinned))
        assertEquals(
            listOf("pinned", "urgent", "important", "prio", "new", "old"),
            sorted.map { it.id },
        )
    }

    @Test
    fun filtersExpiredAndReadAnnouncementsAndSurfacesNewIds() {
        val activeUnread = PublicDataAnnouncement(
            id = "a-active",
            title = "活跃未读公告",
            publishedAt = "2026-12-23T10:32:00+08:00",
            expiresAt = "2026-12-23",
        )
        val activeRead = PublicDataAnnouncement(
            id = "a-read",
            title = "活跃已读公告",
            publishedAt = "2026-12-23T11:00:00+08:00",
            expiresAt = "2026-12-24T00:00:00+08:00",
        )
        val expiredTimestamp = PublicDataAnnouncement(
            id = "a-expired-ts",
            title = "时间戳已过期",
            publishedAt = "2026-12-20T09:00:00+08:00",
            expiresAt = "2026-12-23T11:59:59+08:00",
        )
        val expiredDateOnly = PublicDataAnnouncement(
            id = "a-expired-date",
            title = "日期已过期",
            publishedAt = "2026-12-18T09:00:00+08:00",
            expiresAt = "2026-12-22",
        )
        val invalidExpiry = PublicDataAnnouncement(
            id = "a-invalid-expiry",
            title = "异常过期时间兜底有效",
            publishedAt = "2026-12-22T09:00:00+08:00",
            expiresAt = "not-a-date",
        )

        val all = listOf(activeUnread, activeRead, expiredTimestamp, expiredDateOnly, invalidExpiry)
        assertTrue(isAnnouncementActiveAt(activeUnread, now, beijing), "纯日期过期时间在当天结束前应保持有效")
        assertFalse(isAnnouncementActiveAt(expiredTimestamp, now, beijing))
        assertFalse(isAnnouncementActiveAt(expiredDateOnly, now, beijing))
        assertTrue(isAnnouncementActiveAt(invalidExpiry, now, beijing), "无法解析的过期时间应 fail-open")

        val active = activePublicDataAnnouncements(all, now, beijing)
        assertEquals(listOf("a-read", "a-active", "a-invalid-expiry"), active.map { it.id })

        val unread = unreadActivePublicDataAnnouncements(all, readIds = setOf("a-read"), now = now, schoolTimeZone = beijing)
        assertEquals(listOf("a-active", "a-invalid-expiry"), unread.map { it.id })

        val allRead = unreadActivePublicDataAnnouncements(
            all,
            readIds = setOf("a-read", "a-active", "a-invalid-expiry"),
            now = now,
            schoolTimeZone = beijing,
        )
        assertTrue(allRead.isEmpty())

        val withNewAnnouncement = all + PublicDataAnnouncement(
            id = "a-new-arrival",
            title = "新到达公告",
            publishedAt = "2026-12-23T11:50:00+08:00",
        )
        val afterNewArrival = unreadActivePublicDataAnnouncements(
            withNewAnnouncement,
            readIds = setOf("a-read", "a-active", "a-invalid-expiry"),
            now = now,
            schoolTimeZone = beijing,
        )
        assertEquals(listOf("a-new-arrival"), afterNewArrival.map { it.id })
    }

    @Test
    fun formatsIsoTimestampsAcrossTimezonesYearsAndInvalidFallbacks() {
        assertEquals(
            "12月23日 10:32",
            formatAnnouncementTime("2026-12-23T10:32:00+08:00", currentYear = 2026, timeZone = beijing),
        )
        assertEquals(
            "12月23日 10:32",
            formatAnnouncementTime("2026-12-23T02:32:00Z", currentYear = 2026, timeZone = beijing),
        )
        assertEquals(
            "12月23日 10:32",
            formatAnnouncementTime("2026-12-23T10:32:00.456+0800", currentYear = 2026, timeZone = beijing),
        )
        assertEquals(
            "12月23日 10:32",
            formatAnnouncementTime("2026-12-23T10:32+08:00", currentYear = 2026, timeZone = beijing),
        )
        assertEquals(
            "12月23日 10:32",
            formatAnnouncementTime("2026-12-23 10:32", currentYear = 2026, timeZone = beijing),
        )
        // 跨年显示年份
        assertEquals(
            "2026年12月23日 10:32",
            formatAnnouncementTime("2026-12-23T10:32:00+08:00", currentYear = 2027, timeZone = beijing),
        )
        // 时区换算触发跨年（北京 2026-01-01 02:00 = 洛杉矶 2025-12-31 10:00）
        assertEquals(
            "2025年12月31日 10:00",
            formatAnnouncementTime("2026-01-01T02:00:00+08:00", currentYear = 2026, timeZone = losAngeles),
        )
        // 纯日期同年与跨年
        assertEquals(
            "12月23日",
            formatAnnouncementTime("2026-12-23", currentYear = 2026, timeZone = beijing),
        )
        assertEquals(
            "2027年1月10日",
            formatAnnouncementTime("2027-01-10", currentYear = 2026, timeZone = beijing),
        )
        // 空串与非法字符串安全兜底
        assertNull(formatAnnouncementTime(null, currentYear = 2026, timeZone = beijing))
        assertNull(formatAnnouncementTime("   ", currentYear = 2026, timeZone = beijing))
        assertEquals(
            "2026-13-40",
            formatAnnouncementTime("2026-13-40", currentYear = 2026, timeZone = beijing),
        )
        assertEquals(
            "待定",
            formatAnnouncementTime(" 待定 ", currentYear = 2026, timeZone = beijing),
        )
    }

    @Test
    fun contractParsesOptionalPinnedLevelAndPriorityAndRoundTripsCache() {
        val json = """
            {
              "version": 1,
              "updatedAt": 1797993600000,
              "announcements": [
                {
                  "id": "ann-pinned",
                  "title": "置顶重要公告",
                  "body": "正文内容",
                  "publishedAt": "2026-12-23T10:32:00+08:00",
                  "pinned": true,
                  "level": " IMPORTANT ",
                  "priority": 50
                }
              ]
            }
        """.trimIndent()
        val parsed = assertIs<PublicDataParseResult.Valid>(parsePublicDataSourceJson(json)).payload
        val item = parsed.announcements.single()
        assertTrue(item.pinned)
        assertEquals("important", item.level)
        assertEquals(50, item.priority)
        assertEquals("重要", announcementLevelLabel(item.level))

        val decoded = decodeCachedPublicDataPayload(encodePublicDataPayload(parsed))
        assertEquals(parsed, decoded)
    }
}
