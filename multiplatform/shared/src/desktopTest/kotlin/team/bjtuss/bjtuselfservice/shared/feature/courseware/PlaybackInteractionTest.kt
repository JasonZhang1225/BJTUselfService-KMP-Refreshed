package team.bjtuss.bjtuselfservice.shared.feature.courseware

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.runtime.AccountWork

class PlaybackInteractionTest {
    @Test fun horizontalDragLocksAxisAndCommitsOnlyOnce() {
        val gesture = PlaybackGesture(30_000, 400, 90_000, fullscreen = false, left = true)
        gesture.move(4.0, 2.0, 10.0)
        assertEquals(PlaybackDrag.Pending, gesture.drag)
        gesture.move(40.0, 0.0, 10.0)
        assertEquals(45_000, gesture.target)
        gesture.move(-40.0, 90.0, 10.0)
        assertEquals(PlaybackDrag.Seek, gesture.drag)
        assertEquals(15_000, gesture.finish(commit = true))
        assertNull(gesture.finish(commit = true))
    }

    @Test fun cancellationAndVerticalDragsDoNotSeek() {
        val cancelled = PlaybackGesture(20_000, 400, 30_000, fullscreen = false, left = false)
        cancelled.move(200.0, 0.0, 10.0)
        assertEquals(30_000, cancelled.target)
        assertNull(cancelled.finish(commit = false))
        assertNull(cancelled.target)
        assertEquals(PlaybackDrag.PassThrough, playbackDrag(1.0, 40.0, 10.0, fullscreen = false, left = false))
        assertEquals(PlaybackDrag.Brightness, playbackDrag(1.0, 40.0, 10.0, fullscreen = true, left = true))
        assertEquals(PlaybackDrag.Volume, playbackDrag(1.0, 40.0, 10.0, fullscreen = true, left = false))
    }

    @Test fun temporaryRatesRestorePreviouslyAppliedSpeed() {
        val normal = PlaybackSpeed(normal = 1.25f)
        for (boost in listOf(PlaybackTuning.defaultBoost, PlaybackTuning.alternateBoost)) {
            val held = normal.copy(temporary = boost)
            assertEquals(boost, held.effective)
            assertEquals(normal, held.restore())
        }
    }

    @Test fun onlyLatestSeekCanPublishItsLanding() {
        val seeks = PlaybackSeekGeneration()
        val before = seeks.request(20_000)
        val latest = seeks.request(35_000)
        assertFalse(seeks.accepts(before))
        assertTrue(seeks.accepts(latest))
        assertEquals(35_000, latest.target)
        seeks.invalidate()
        assertFalse(seeks.accepts(latest))
    }

    @Test fun playbackProgressSyncEntriesUsePerLessonLwwAndKeepZeroTombstone() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver).value
        val cache = CacheStore(driver)
        try {
            var now = 1_000L
            val store = PlaybackPositionStore(cache, "playback-sync", nowMillis = { now })
            val lesson = "playback:12:34"
            store.save(lesson, 120_000)
            val local = store.syncEntries().single()
            assertEquals(lesson, local.lessonKey)
            assertEquals(120_000, local.positionMs)
            assertEquals(1_000, local.updatedAt)

            now = 2_000
            assertFalse(store.mergeRemote(listOf(PlaybackProgressEntry(lesson, 5_000, updatedAt = 999))))
            assertEquals(120_000, store.load(lesson), "更旧进度不能覆盖")
            assertTrue(store.mergeRemote(listOf(PlaybackProgressEntry(lesson, 0, durationMs = 300_000, updatedAt = 2_001))))
            assertEquals(0, store.load(lesson))
            val cleared = PlaybackPositionStore(cache, "playback-sync").syncEntries().single()
            assertEquals(0, cleared.positionMs)
            assertEquals(2_001, cleared.updatedAt)

            // 另一台设备读到的是同一份 map；本机重启后仍能看到清除墓碑。
            assertEquals(lesson, PlaybackPositionStore(cache, "playback-sync").syncEntries().single().lessonKey)
        } finally {
            cache.close()
        }
    }

    @Test fun resumePositionIsScopedAndRemovedOnCompletionAndCleanup() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver).value
        val cache = CacheStore(driver)
        try {
            val account = PlaybackPositionStore(cache, "playback-test-a")
            val other = PlaybackPositionStore(cache, "playback-test-b")
            val firstLesson = "playback:1:2"
            val secondLesson = "playback:1:3"
            account.save(firstLesson, 25_000)
            account.save(secondLesson, 360_000)
            other.save(firstLesson, 53_000)
            assertEquals(25_000, PlaybackPositionStore(cache, "playback-test-a").load(firstLesson))
            assertEquals("25000", cache.metadata("playback-test-a", PLAYBACK_RESUME_METADATA_PREFIX + firstLesson))
            account.save(firstLesson, 0)
            assertEquals(0, account.load(firstLesson))
            assertEquals(360_000, account.load(secondLesson))
            cache.clearAccountCache("playback-test-a")
            assertEquals(0, account.load(secondLesson))
            assertEquals(53_000, other.load(firstLesson))

            val work = AccountWork()
            val guarded = PlaybackPositionStore(cache.guardedBy(work), "playback-test-a")
            guarded.save(secondLesson, 42_000)
            work.stop()
            cache.clearAccountData("playback-test-a")
            assertFailsWith<CancellationException> { guarded.save(secondLesson, 45_000) }
            assertEquals(0, account.load(secondLesson))
            cache.clearAll()
            assertEquals(0, other.load(firstLesson))
        } finally {
            cache.close()
        }
    }
}
