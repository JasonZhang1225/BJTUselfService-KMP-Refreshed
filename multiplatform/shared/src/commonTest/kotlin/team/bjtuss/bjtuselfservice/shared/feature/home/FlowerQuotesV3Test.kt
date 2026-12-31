package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatBooking
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservationStatus

/** 小花 V3：兼容 V2、18/40 字硬上限、本地 BYOK 图书馆预约语境与公开词库隐私边界。 */
class FlowerQuotesV3Test {
    private val bj = TimeZone.of("Asia/Shanghai")

    private fun ms(text: String): Long = LocalDateTime.parse(text).toInstant(bj).toEpochMilliseconds()

    private fun booking(
        start: String,
        created: String? = null,
        end: String = start,
        expire: String? = null,
        status: LibrarySeatReservationStatus = LibrarySeatReservationStatus.WAIT_CHECK_IN,
    ) = LibrarySeatBooking(
        id = 1L,
        roomName = "第一自习室（5层）",
        seatNum = "042",
        startEpochMillis = ms(start),
        endEpochMillis = ms(end),
        createdAtEpochMillis = created?.let(::ms),
        expireTimeEpochMillis = expire?.let(::ms),
        status = status,
    )

    @Test
    fun parsesV2AndV3ButRejectsUnknownVersion() {
        val v2 = parseFlowerQuotePayload(
            """{"version":2,"date":"2026-12-18","updatedAt":1,"revision":"r2","source":"ai_generated","buckets":{"FREE_WEEKEND":["周末愉快"]}}""",
        )
        assertEquals(2, assertNotNull(v2).version)

        val v3 = parseFlowerQuotePayload(
            """{"version":3,"date":"2026-12-18","updatedAt":1,"revision":"r3","source":"ai_generated","buckets":{"FREE_WEEKEND":["周末愉快"]},"libraryBuckets":{"LIBRARY_MORNING":["明早有馆约，今晚早点睡"],"LIBRARY_CHECKIN":["签到{checkInAt}截止别忘了"]}}""",
        )
        assertEquals(3, assertNotNull(v3).version)
        assertEquals(listOf("签到{checkInAt}截止别忘了"), flowerQuoteLibraryBuckets(v3)["LIBRARY_CHECKIN"])
        assertNull(parseFlowerQuotePayload("""{"version":4,"date":"2026-12-18","updatedAt":1,"buckets":{"FREE_WEEKEND":["周末愉快"]}}"""))
    }

    @Test
    fun officialRemoteV2AndV3WithoutPersonalBucketsAreAcceptedButPersonalPayloadIsRejected() {
        val v2 = """{"version":2,"date":"2026-12-18","updatedAt":1,"revision":"r2","source":"ai_generated","buckets":{"FREE_WEEKEND":["周末愉快"]}}"""
        val v3 = """{"version":3,"date":"2026-12-18","updatedAt":1,"revision":"r3","source":"ai_generated","buckets":{"FREE_WEEKEND":["周末愉快"]}}"""
        assertEquals(2, assertNotNull(parseOfficialRemoteFlowerQuotePayload(v2)).version)
        assertEquals(3, assertNotNull(parseOfficialRemoteFlowerQuotePayload(v3)).version)
        val personal = """{"version":3,"date":"2026-12-18","updatedAt":1,"revision":"r3","source":"ai_generated","buckets":{"FREE_WEEKEND":["周末愉快"]},"libraryBuckets":{"LIBRARY_MORNING":["明早有馆约，今晚早点睡"]}}"""
        assertNull(parseOfficialRemoteFlowerQuotePayload(personal), "公开/共享词库不得携带个人预约桶")
    }

    @Test
    fun libraryBucketsRespect18CharDisplayAnd40CharRawLimits() {
        assertEquals(12, flowerQuoteDisplayLength("签到{checkInAt}截止别忘了"))
        val exact18 = "图".repeat(13) + "{checkInAt}"
        assertEquals(18, flowerQuoteDisplayLength(exact18))

        val cleaned = sanitizeLibraryFlowerQuoteBuckets(
            mapOf(
                "LIBRARY_MORNING" to listOf("明早有馆约，今晚早点睡", "图".repeat(19)),
                "LIBRARY_CHECKIN" to listOf(
                    exact18,
                    "签到{checkInAt}截止别忘了",
                    "图".repeat(14) + "{checkInAt}",
                    "图".repeat(31) + "{checkInAt}",
                    "还有{ddlCount}项作业",
                ),
            ),
        )
        assertEquals(
            listOf("明早有馆约，今晚早点睡"),
            cleaned[FLOWER_LIBRARY_BUCKET_MORNING],
        )
        assertEquals(
            listOf(exact18, "签到{checkInAt}截止别忘了"),
            cleaned[FLOWER_LIBRARY_BUCKET_CHECKIN],
        )
        assertNull(sanitizeFlowerQuoteLine("图".repeat(19), null, allowedLibraryFlowerPlaceholders(FLOWER_LIBRARY_BUCKET_MORNING)))
        assertNull(sanitizeFlowerQuoteLine("明早{checkInAt}去馆别忘了", null, allowedLibraryFlowerPlaceholders(FLOWER_LIBRARY_BUCKET_MORNING)))
        assertEquals("签到23:59截止别忘了", renderFlowerQuotePreview("签到{checkInAt}截止别忘了"))
    }

    @Test
    fun localLibraryContextCoversMorningReminderNearCheckInImmediateSystemPriorityAndMidnight() {
        val morning = buildFlowerLibraryContext(
            bookings = listOf(booking(start = "2026-12-19T08:00", created = "2026-12-18T20:00")),
            nowMillis = ms("2026-12-18T22:30"),
            zone = bj,
            tonightNoClass = true,
        )
        assertNotNull(morning)
        assertTrue(morning.personal)
        assertEquals(listOf(FLOWER_LIBRARY_BUCKET_MORNING), morning.activeBuckets)
        assertTrue("今晚已无课" in morning.promptText)
        assertTrue("2026-12-19 08:00" in morning.promptText)
        assertTrue("第一自习室（5层） 042" in morning.promptText)
        assertTrue("早起去馆" in morning.promptText)
        assertTrue("不上传共享词库" in morning.promptText)

        val near = buildFlowerLibraryContext(
            bookings = listOf(booking(start = "2026-12-18T14:00", created = "2026-12-18T08:05", end = "2026-12-18T16:00")),
            nowMillis = ms("2026-12-18T13:45"),
            zone = bj,
        )!!
        assertEquals(listOf(FLOWER_LIBRARY_BUCKET_CHECKIN), near.activeBuckets)
        assertTrue("签到截止 2026-12-18（周五）14:20" in near.promptText)

        val immediate = buildFlowerLibraryContext(
            bookings = listOf(booking(start = "2026-12-18T08:00", created = "2026-12-18T08:05", end = "2026-12-18T10:00")),
            nowMillis = ms("2026-12-18T08:06"),
            zone = bj,
        )!!
        assertTrue("签到截止 2026-12-18（周五）08:25" in immediate.promptText)

        val systemPriority = buildFlowerLibraryContext(
            bookings = listOf(booking(start = "2026-12-18T14:00", created = "2026-12-18T08:05", expire = "2026-12-18T14:30")),
            nowMillis = ms("2026-12-18T14:00"),
            zone = bj,
        )!!
        assertTrue("签到截止 2026-12-18（周五）14:30" in systemPriority.promptText)

        val crossMidnight = buildFlowerLibraryContext(
            bookings = listOf(booking(start = "2026-12-19T00:10", created = "2026-12-18T21:00")),
            nowMillis = ms("2026-12-18T23:55"),
            zone = bj,
        )!!
        assertTrue("签到截止 2026-12-19（周六）00:30" in crossMidnight.promptText)

        val inUse = buildFlowerLibraryContext(
            bookings = listOf(booking(start = "2026-12-18T14:00", created = "2026-12-18T08:05", status = LibrarySeatReservationStatus.IN_USE)),
            nowMillis = ms("2026-12-18T14:00"),
            zone = bj,
        )
        assertNull(inUse)
    }

    @Test
    fun byokPromptIsV3AndPublicPoolDoesNotMixPersonalReservations() {
        val date = "2026-12-18"
        val prompt = buildFlowerAiSystemPrompt(date)
        HomeIdleBucket.entries.forEach { assertTrue("\"${it.name}\"" in prompt, "缺少分桶 ${it.name}") }
        assertTrue("\"version\":3" in prompt)
        assertFalse("libraryBuckets" in prompt)
        assertFalse("LIBRARY_MORNING" in prompt || "LIBRARY_CHECKIN" in prompt)
        assertFalse("{checkInAt}" in prompt)
        assertTrue("18" in prompt)
        assertFalse("YYYY-MM-DD" in prompt)
        assertTrue(date in prompt)
        assertTrue("不要生成个人预约信息" in prompt)
    }
}
