package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class PublicDataActivityTest {
    private val starts = "2026-12-18T00:00:00+08:00"
    private val ends = "2026-12-28T00:00:00+08:00"
    private val startInstant = parseExplicitPublicDataTime(starts)!!
    private val endInstant = parseExplicitPublicDataTime(ends)!!
    private val inside = Instant.fromEpochMilliseconds(1797580800000L) // 2026-12-18 16:00 北京时间
    private val beforeStart = Instant.fromEpochMilliseconds(startInstant.toEpochMilliseconds() - 1L)

    private fun payloadJson(activitiesJson: String, announcementsJson: String = """
        [{"id":"a1","title":"示例公告","body":"公告正文"}]
    """.trimIndent()): String = """
        {
          "version": 1,
          "updatedAt": 1797580800000,
          "revision": "activity-test-1",
          "announcements": $announcementsJson,
          "activities": $activitiesJson
        }
    """.trimIndent()

    private fun parseValid(json: String): PublicDataPayload =
        assertIs<PublicDataParseResult.Valid>(parsePublicDataSourceJson(json), json).payload

    private fun activity(
        id: String = "christmas-1",
        theme: String = "christmas",
        decoration: String = "snowflake",
        priority: Int = 10,
        startsAt: String = starts,
        endsAt: String = ends,
        announcement: String = "圣诞祝福",
    ): String = """
        {"id":"$id","announcement":"$announcement","startsAt":"$startsAt","endsAt":"$endsAt",
         "priority":$priority,"themeId":"$theme","decorationId":"$decoration"}
    """.trimIndent().replace("\n", " ")

    @Test
    fun legacyJsonWithoutActivitiesStillParsesAndHasNoActivity() {
        val payload = parseValid(
            """{"version":1,"updatedAt":123,"announcements":[{"id":"old","title":"旧公告"}],"holidays":[]}""",
        )
        assertTrue(payload.activities.isEmpty())
        assertNull(selectActivePublicDataActivity(payload, inside))
        val view = publicDataActivityViewAt(
            PublicDataState(payload = payload, lastSuccessAtEpochSeconds = 1L),
            inside,
        )
        assertNull(view.activity)
        assertNull(view.theme)
        assertFalse(view.themeApplied)
        assertEquals("旧公告", payload.announcements.single().title)
    }

    @Test
    fun parsesActivitiesWithWhitelistedThemeAndDecorationOnly() {
        val payload = parseValid(
            payloadJson(
                "[${activity()}, ${activity(id = "c2", theme = "changjinhu", decoration = "snow_mountain", priority = 5)}]",
            ),
        )
        assertEquals(2, payload.activities.size)
        val first = payload.activities[0]
        assertEquals("christmas", first.themeId)
        assertEquals("snowflake", first.decorationId)
        assertEquals(PublicDataActivityTheme.CHRISTMAS, first.effectiveTheme)
        assertEquals(PublicDataActivityDecoration.SNOWFLAKE, first.effectiveDecoration)
        assertEquals(10, first.priority)
        assertTrue(first.isActiveAt(inside))
        assertEquals(PublicDataActivityTheme.CHANGJINHU, payload.activities[1].effectiveTheme)
    }

    @Test
    fun unknownThemeOrDecorationDropsOnlyThatActivityAndKeepsAnnouncements() {
        val json = payloadJson(
            listOf(
                activity(id = "unknown-theme", theme = "halloween", decoration = "snowflake"),
                activity(id = "unknown-decoration", theme = "christmas", decoration = "fireworks"),
                activity(id = "mismatched", theme = "changjinhu", decoration = "snowflake"),
                activity(id = "valid", theme = "christmas", decoration = "pine_branch"),
            ).joinToString(prefix = "[", postfix = "]"),
        )
        val payload = parseValid(json)
        assertEquals(listOf("valid"), payload.activities.map { it.id })
        assertEquals("示例公告", payload.announcements.single().title)
        assertEquals("公告正文", payload.announcements.single().body)
        val view = publicDataActivityViewAt(PublicDataState(payload = payload, lastSuccessAtEpochSeconds = 1L), inside)
        assertEquals("valid", view.activity?.id)
        assertEquals(PublicDataActivityDecoration.PINE_BRANCH, view.activity?.effectiveDecoration)
        assertEquals(PublicDataActivityTheme.CHRISTMAS, view.theme)
        val before = publicDataActivityViewAt(PublicDataState(payload = payload), beforeStart)
        assertNull(before.activity)
        assertNull(before.theme)
    }

    @Test
    fun activityTimesMustCarryExplicitTimezoneAndEndAfterStart() {
        val payload = parseValid(
            payloadJson(
                listOf(
                    activity(id = "local-time", startsAt = "2026-12-18T00:00:00", endsAt = ends),
                    activity(id = "utc-ok", startsAt = "2026-12-17T16:00:00Z", endsAt = "2026-12-27T16:00:00Z"),
                    activity(id = "bad-date", startsAt = "2026-02-30T00:00:00+08:00", endsAt = ends),
                    activity(id = "reversed", startsAt = ends, endsAt = starts),
                    activity(id = "same", startsAt = starts, endsAt = starts),
                    activity(id = "offset-ok", startsAt = starts, endsAt = ends),
                ).joinToString(prefix = "[", postfix = "]"),
            ),
        )
        assertEquals(listOf("utc-ok", "offset-ok"), payload.activities.map { it.id })
        val local = PublicDataActivity(id = "x", announcement = "x", startsAt = "2026-12-18T00:00:00", endsAt = ends, priority = 1, themeId = "christmas", decorationId = "snowflake")
        assertNull(local.startsAtInstant)
        assertFalse(local.isActiveAt(inside))
        assertNull(parseExplicitPublicDataTime("2026-12-18"))
    }

    @Test
    fun activeWindowIsStartInclusiveEndExclusiveAndOfflineExpiryStillWorks() {
        val payload = parseValid(payloadJson("[${activity()}]"))
        val state = PublicDataState(payload = payload, lastSuccessAtEpochSeconds = 1L)
        assertEquals("christmas-1", selectActivePublicDataActivity(payload, startInstant)?.id)
        assertEquals("christmas-1", selectActivePublicDataActivity(payload, inside)?.id)
        assertNull(selectActivePublicDataActivity(payload, endInstant), "到期时刻必须立即失效")
        assertNull(selectActivePublicDataActivity(payload, Instant.fromEpochMilliseconds(endInstant.toEpochMilliseconds() + 1L)))

        assertEquals(PublicDataActivityTheme.CHRISTMAS, publicDataActivityViewAt(state, inside).theme)
        assertEquals(PublicDataActivityView(), publicDataActivityViewAt(state, endInstant))
        val offlineFailedState = state.copy(failureReason = "网络错误")
        assertEquals(
            PublicDataActivityView(),
            publicDataActivityViewAt(offlineFailedState, endInstant),
            "断网/失败保留公告，但主题仍按本地时间结束",
        )
        assertEquals(endInstant, nextPublicDataActivityBoundary(payload, inside))
        assertEquals(startInstant, nextPublicDataActivityBoundary(payload, beforeStart))
        assertNull(nextPublicDataActivityBoundary(payload, endInstant))
    }

    @Test
    fun overlappingActivitiesUseHighestPriorityOnlyAndTieBreakDeterministically() {
        val overlap = payloadJson(
            listOf(
                activity(id = "changjin", theme = "changjinhu", decoration = "snow_mountain", priority = 10, announcement = "长津湖文案"),
                activity(id = "christmas", theme = "christmas", decoration = "snowflake", priority = 20, announcement = "圣诞文案"),
                activity(id = "lower", theme = "christmas", decoration = "pine_branch", priority = 1, endsAt = "2026-12-27T00:00:00+08:00"),
            ).joinToString(prefix = "[", postfix = "]"),
        )
        val payload = parseValid(overlap)
        val view = publicDataActivityViewAt(PublicDataState(payload = payload), inside)
        assertEquals("christmas", view.activity?.id)
        assertEquals("圣诞文案", view.activity?.announcement)
        assertEquals(PublicDataActivityTheme.CHRISTMAS, view.theme)
        assertTrue(payload.activities.count { it.isActiveAt(inside) } >= 2, "测试数据应同时存在多个生效活动")

        // 修改测试 JSON 的优先级即可无重装切换主题。
        val changjinWins = parseValid(
            payloadJson(
                listOf(
                    activity(id = "changjin", theme = "changjinhu", decoration = "snow_mountain", priority = 30, announcement = "长津湖文案"),
                    activity(id = "christmas", theme = "christmas", decoration = "snowflake", priority = 20, announcement = "圣诞文案"),
                ).joinToString(prefix = "[", postfix = "]"),
            ),
        )
        val switched = publicDataActivityViewAt(PublicDataState(payload = changjinWins), inside)
        assertEquals("changjin", switched.activity?.id)
        assertEquals(PublicDataActivityTheme.CHANGJINHU, switched.theme)
        assertEquals("长津湖文案", switched.activity?.announcement)

        val tie = parseValid(
            payloadJson(
                listOf(
                    activity(id = "b", priority = 10, startsAt = starts, endsAt = "2026-12-26T00:00:00+08:00"),
                    activity(id = "a", priority = 10, startsAt = starts, endsAt = "2026-12-26T00:00:00+08:00"),
                    activity(id = "shorter", priority = 10, startsAt = starts, endsAt = "2026-12-24T00:00:00+08:00"),
                ).joinToString(prefix = "[", postfix = "]"),
            ),
        )
        assertEquals("a", selectActivePublicDataActivity(tie, inside)?.id)
    }

    @Test
    fun dismissingThemeKeepsActivityAnnouncementAndDoesNotFallBackToLowerPriority() {
        val payload = parseValid(
            payloadJson(
                listOf(
                    activity(id = "christmas", priority = 20, announcement = "圣诞公告保留"),
                    activity(id = "changjin", theme = "changjinhu", decoration = "snow_mountain", priority = 10, announcement = "长津湖公告"),
                ).joinToString(prefix = "[", postfix = "]"),
            ),
        )
        val dismissed = PublicDataState(payload = payload, dismissedActivityThemeIds = setOf("christmas"))
        val view = publicDataActivityViewAt(dismissed, inside)
        assertEquals("christmas", view.activity?.id)
        assertEquals("圣诞公告保留", view.activity?.announcement)
        assertFalse(view.themeApplied)
        assertNull(view.theme)
        assertEquals("示例公告", dismissed.announcements.single().title)
        // 只关闭最高优先级活动，不回退到重叠的较低优先级活动。
        assertEquals(PublicDataActivityTheme.CHRISTMAS, activePublicDataActivityTheme(PublicDataState(payload = payload), inside))
        assertNull(activePublicDataActivityTheme(dismissed, inside))
    }

    @Test
    fun unknownFieldsAreIgnoredAndDisabledOrDuplicatedActivitiesAreCleaned() {
        val payload = parseValid(
            payloadJson(
                """
                [
                  {"id":"dup","announcement":"第一条","startsAt":"$starts","endsAt":"$ends","priority":1,
                   "themeId":"christmas","decorationId":"snowflake","css":"body{display:none}","image":"https://evil.example/x.png"},
                  {"id":"dup","announcement":"重复","startsAt":"$starts","endsAt":"$ends","priority":2,
                   "themeId":"changjinhu","decorationId":"snow_mountain"},
                  {"id":"blank","announcement":"   ","startsAt":"$starts","endsAt":"$ends","priority":1,
                   "themeId":"christmas","decorationId":"snowflake"},
                  {"id":"controls","announcement":"标题\u0001注入","startsAt":"$starts","endsAt":"$ends","priority":1,
                   "themeId":"christmas","decorationId":"snowflake"}
                ]
                """.trimIndent(),
            ),
        )
        assertEquals(1, payload.activities.size)
        assertEquals("dup", payload.activities.single().id)
        assertEquals("第一条", payload.activities.single().announcement)
        val encoded = encodePublicDataPayload(payload)
        assertFalse(encoded.contains("evil.example"))
        assertFalse(encoded.contains("css"))
        assertFalse(encoded.contains("image"))
        val decoded = assertNotNull(decodeCachedPublicDataPayload(encoded))
        assertEquals(payload.activities, decoded.activities)
    }

    @Test
    fun cachedPayloadWithActivitiesRoundTripsAndLegacyCacheStaysValid() {
        val current = parseValid(payloadJson("[${activity()}]"))
        val encoded = encodePublicDataPayload(current)
        val decoded = assertNotNull(decodeCachedPublicDataPayload(encoded))
        assertEquals(current, decoded)
        assertEquals("christmas-1", decoded.activities.single().id)

        val legacy = parseValid("""{"version":1,"updatedAt":1,"announcements":[{"id":"a","title":"旧公告"}]}""")
        val legacyEncoded = encodePublicDataPayload(legacy)
        val legacyDecoded = assertNotNull(decodeCachedPublicDataPayload(legacyEncoded))
        assertTrue(legacyDecoded.activities.isEmpty())
    }

    @Test
    fun debugPreviewProvidesBothThemesWithoutDates() {
        for (theme in PublicDataActivityTheme.entries) {
            val view = publicDataActivityViewAt(
                state = PublicDataState(payload = parseValid(
                    """{"version":1,"updatedAt":1,"announcements":[{"id":"a","title":"公告"}]}""",
                )),
                now = Instant.fromEpochMilliseconds(0L),
                previewTheme = theme,
            )
            assertEquals(theme, view.theme)
            assertTrue(view.themeApplied)
            assertTrue(view.isDebugPreview)
            assertEquals(theme, view.activity?.effectiveTheme)
            assertNotNull(view.activity?.effectiveDecoration)
            assertTrue(view.activity?.announcement?.isNotBlank() == true)
        }
        assertEquals(
            PublicDataActivityDecoration.SNOW_MOUNTAIN,
            debugPreviewPublicDataActivity(PublicDataActivityTheme.CHANGJINHU).effectiveDecoration,
        )
    }
}
