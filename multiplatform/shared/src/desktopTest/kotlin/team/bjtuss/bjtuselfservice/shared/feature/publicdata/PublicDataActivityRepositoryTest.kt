package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql

class PublicDataActivityRepositoryTest {
    private class StoreFixture(val store: CacheStore, val driver: JdbcSqliteDriver) {
        fun close() {
            store.close()
            runCatching { driver.close() }
        }
    }

    private fun memoryStore(): StoreFixture {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { CacheDatabaseSql.Schema.create(it) }
        return StoreFixture(CacheStore(driver), driver)
    }

    private fun json(priority: Int = 20, updatedAt: Long = 1797580800000L, theme: String = "christmas"): String {
        val otherTheme = if (theme == "christmas") "changjinhu" else "christmas"
        val decoration = if (theme == "christmas") "snowflake" else "snow_mountain"
        val otherDecoration = if (theme == "christmas") "snow_mountain" else "snowflake"
        val label = if (theme == "christmas") "圣诞祝福" else "长津湖纪念"
        return """
            {
              "version": 1,
              "updatedAt": $updatedAt,
              "revision": "activity-repo-$updatedAt",
              "announcements": [{"id":"a1","title":"示例公告"}],
              "holidays": [],
              "activities": [
                {
                  "id": "$theme-2026",
                  "announcement": "$label",
                  "startsAt": "2026-12-18T00:00:00+08:00",
                  "endsAt": "2026-12-28T00:00:00+08:00",
                  "priority": $priority,
                  "themeId": "$theme",
                  "decorationId": "$decoration"
                },
                {
                  "id": "other-theme",
                  "announcement": "另一套活动",
                  "startsAt": "2026-12-18T00:00:00+08:00",
                  "endsAt": "2026-12-28T00:00:00+08:00",
                  "priority": $priority,
                  "themeId": "$otherTheme",
                  "decorationId": "$otherDecoration"
                }
              ]
            }
        """.trimIndent()
    }

    private fun rel(path: String): String = java.io.File("").absoluteFile.let { cwd ->
        generateSequence(cwd) { it.parentFile }.first { java.io.File(it, "AGENTS.md").isFile }
            .resolve(path).readText()
    }

    @Test
    fun workerTestConfigParsesWithActivitiesAndKeepsLegacyFields() {
        val config = rel("cloudflare/public-data-worker/config/public-data.v1.json")
        val payload = assertIs<PublicDataParseResult.Valid>(parsePublicDataSourceJson(config)).payload
        assertEquals(2, payload.announcements.size)
        assertEquals(4, payload.holidays.size)
        assertEquals(listOf("christmas-2026-test", "changjinhu-2026-test"), payload.activities.map { it.id })
        assertEquals(PublicDataActivityTheme.CHRISTMAS, payload.activities[0].effectiveTheme)
        assertEquals(PublicDataActivityTheme.CHANGJINHU, payload.activities[1].effectiveTheme)
        assertEquals(20, payload.activities[0].priority)
        assertEquals(10, payload.activities[1].priority)
        val now = parseExplicitPublicDataTime("2026-12-18T16:00:00+08:00")!!
        val view = publicDataActivityViewAt(PublicDataState(payload = payload), now)
        assertEquals("christmas-2026-test", view.activity?.id)
        assertEquals(PublicDataActivityTheme.CHRISTMAS, view.theme)
    }

    @Test
    fun dismissAndRestoreThemePersistSeparatelyFromAnnouncementsAndPreferences() = runBlocking {
        val fixture = memoryStore()
        try {
            val fetcher = object : PublicDataSourceFetcher {
                override suspend fun fetch(etag: String?): PublicDataSourceFetchResult =
                    PublicDataSourceFetchResult.Updated(json(), "\"etag-1\"")
            }
            val repository = PublicDataSourceRepository(fixture.store, fetcher, nowEpochSeconds = { 1_000L })
            assertIs<PublicDataRefreshResult.Updated>(repository.refresh())
            val payload = assertNotNull(repository.state.value.payload)
            assertEquals(1, repository.state.value.announcements.size)
            assertEquals(2, repository.state.value.activities.size)

            val now = parseExplicitPublicDataTime("2026-12-18T16:00:00+08:00")!!
            assertEquals(PublicDataActivityTheme.CHRISTMAS, publicDataActivityViewAt(repository.state.value, now).theme)
            repository.dismissActivityTheme("christmas-2026")
            val dismissedState = repository.state.value
            assertTrue("christmas-2026" in dismissedState.dismissedActivityThemeIds)
            assertEquals(payload, dismissedState.payload, "关闭主题不改公告内容或活动数据")
            val dismissedView = publicDataActivityViewAt(dismissedState, now)
            assertEquals("christmas-2026", dismissedView.activity?.id)
            assertFalse(dismissedView.themeApplied)
            assertNull(dismissedView.theme)

            // 重新创建仓库（模拟重启）后关闭状态仍生效，而公告继续保留。
            val reloaded = PublicDataSourceRepository(
                fixture.store,
                object : PublicDataSourceFetcher {
                    override suspend fun fetch(etag: String?): PublicDataSourceFetchResult = PublicDataSourceFetchResult.Failure("离线")
                },
                nowEpochSeconds = { 2_000L },
            )
            assertTrue("christmas-2026" in reloaded.state.value.dismissedActivityThemeIds)
            assertEquals(1, reloaded.state.value.announcements.size)
            assertNull(publicDataActivityViewAt(reloaded.state.value, now).theme)

            // 恢复主题后原偏好依然未被改动。
            reloaded.restoreActivityTheme("christmas-2026")
            assertTrue(reloaded.state.value.dismissedActivityThemeIds.isEmpty())
            assertEquals(PublicDataActivityTheme.CHRISTMAS, publicDataActivityViewAt(reloaded.state.value, now).theme)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun badJsonOrFailedRefreshKeepsLastValidPayloadAndThemeStillExpiresOffline() = runBlocking {
        val fixture = memoryStore()
        try {
            var mode = "ok"
            var nowSeconds = 1_000L
            val fetcher = object : PublicDataSourceFetcher {
                override suspend fun fetch(etag: String?): PublicDataSourceFetchResult = when (mode) {
                    "ok" -> PublicDataSourceFetchResult.Updated(json(), "\"etag-1\"")
                    "bad-json" -> PublicDataSourceFetchResult.Updated("{not valid json", "\"etag-bad\"")
                    "http-503" -> PublicDataSourceFetchResult.Failure("HTTP 503")
                    else -> error(mode)
                }
            }
            val repository = PublicDataSourceRepository(fixture.store, fetcher, nowEpochSeconds = { nowSeconds })
            assertIs<PublicDataRefreshResult.Updated>(repository.refresh())
            val valid = assertNotNull(repository.state.value.payload)
            val inside = parseExplicitPublicDataTime("2026-12-20T08:00:00+08:00")!!
            val expired = parseExplicitPublicDataTime("2026-12-28T00:00:00+08:00")!!
            assertEquals(PublicDataActivityTheme.CHRISTMAS, publicDataActivityViewAt(repository.state.value, inside).theme)

            mode = "bad-json"
            nowSeconds = 2_000L
            val bad = assertIs<PublicDataRefreshResult.Failure>(repository.refresh())
            assertTrue("JSON" in bad.reason, bad.reason)
            assertEquals(valid, repository.state.value.payload)
            assertEquals(1, repository.state.value.announcements.size)
            assertEquals(PublicDataActivityTheme.CHRISTMAS, publicDataActivityViewAt(repository.state.value, inside).theme)

            mode = "http-503"
            nowSeconds = 3_000L
            val offline = assertIs<PublicDataRefreshResult.Failure>(repository.refresh())
            assertEquals("HTTP 503", offline.reason)
            assertEquals(valid, repository.state.value.payload)
            assertEquals(PublicDataActivityTheme.CHRISTMAS, publicDataActivityViewAt(repository.state.value, inside).theme)
            assertEquals(
                PublicDataActivityView(),
                publicDataActivityViewAt(repository.state.value, expired),
                "断网保留上次公告，但主题按缓存里的明确时区时间到期结束",
            )
            assertEquals(1, repository.state.value.announcements.size)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun editingJsonSwitchesThemeWithoutReinstallAndRejectsOlderUpdatedAt() = runBlocking {
        val fixture = memoryStore()
        try {
            var body = json(priority = 20, theme = "christmas", updatedAt = 1797580800000L)
            var currentEtag = "\"etag-christmas\""
            val fetcher = object : PublicDataSourceFetcher {
                override suspend fun fetch(etag: String?): PublicDataSourceFetchResult =
                    if (etag == currentEtag) {
                        PublicDataSourceFetchResult.NotModified(currentEtag)
                    } else {
                        PublicDataSourceFetchResult.Updated(body, currentEtag)
                    }
            }
            val repository = PublicDataSourceRepository(fixture.store, fetcher, nowEpochSeconds = { 1_000L })
            assertIs<PublicDataRefreshResult.Updated>(repository.refresh())
            val now = parseExplicitPublicDataTime("2026-12-18T16:00:00+08:00")!!
            assertEquals(PublicDataActivityTheme.CHRISTMAS, publicDataActivityViewAt(repository.state.value, now).theme)

            // 测试 Worker 的 JSON 修改后（更新 updatedAt/priority/theme），同一仓库刷新即可切换。
            body = json(priority = 10, theme = "changjinhu", updatedAt = 1797580800000L + 60_000L)
            currentEtag = "\"etag-changjinhu\""
            val switched = assertIs<PublicDataRefreshResult.Updated>(repository.refresh())
            assertTrue("activity-repo" in switched.revision, switched.revision)
            assertEquals(PublicDataActivityTheme.CHANGJINHU, publicDataActivityViewAt(repository.state.value, now).theme)
            assertEquals("长津湖纪念", publicDataActivityViewAt(repository.state.value, now).activity?.announcement)
            assertEquals(1, repository.state.value.announcements.size)

            // 更旧的 updatedAt 不得覆盖当前有效内容。
            body = json(priority = 20, theme = "christmas", updatedAt = 1797580800000L)
            currentEtag = "\"etag-older\""
            val older = assertIs<PublicDataRefreshResult.Failure>(repository.refresh())
            assertTrue("早于本机缓存" in older.reason, older.reason)
            assertEquals(PublicDataActivityTheme.CHANGJINHU, publicDataActivityViewAt(repository.state.value, now).theme)
            assertTrue(repository.state.value.failureReason?.contains("早于本机缓存") == true)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun dismissedActivityThemeIdsKeepNewestWhenAtLimit() = runBlocking {
        val fixture = memoryStore()
        try {
            val offlineFetcher = object : PublicDataSourceFetcher {
                override suspend fun fetch(etag: String?): PublicDataSourceFetchResult =
                    PublicDataSourceFetchResult.Failure("离线")
            }
            val repository = PublicDataSourceRepository(fixture.store, offlineFetcher, nowEpochSeconds = { 1_000L })
            (1..32).forEach { repository.dismissActivityTheme("theme-$it") }
            assertEquals(32, repository.state.value.dismissedActivityThemeIds.size)

            repository.dismissActivityTheme("theme-new")
            val dismissed = repository.state.value.dismissedActivityThemeIds
            assertTrue("theme-new" in dismissed, "满 32 条后新关闭的主题不能被 take(...) 切掉")
            assertFalse("theme-1" in dismissed)
            assertEquals(32, dismissed.size)

            val reloaded = PublicDataSourceRepository(fixture.store, offlineFetcher, nowEpochSeconds = { 2_000L })
            assertTrue("theme-new" in reloaded.state.value.dismissedActivityThemeIds)
            assertEquals(dismissed, reloaded.state.value.dismissedActivityThemeIds)
        } finally {
            fixture.close()
        }
    }
}
