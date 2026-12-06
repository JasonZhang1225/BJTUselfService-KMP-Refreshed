package team.bjtuss.bjtuselfservice.shared.feature.courseware

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.data.courseware.CoursewareOperationResult
import team.bjtuss.bjtuselfservice.shared.data.courseware.CoursewareRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.courseware.CoursewareRepository
import team.bjtuss.bjtuselfservice.shared.data.courseware.HlsRecordingDownloader
import team.bjtuss.bjtuselfservice.shared.domain.courseware.CoursewareCourse
import team.bjtuss.bjtuselfservice.shared.domain.courseware.CoursewareNode
import team.bjtuss.bjtuselfservice.shared.domain.courseware.CoursewareSnapshot
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackDetail
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackLesson
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStreamKind
import team.bjtuss.bjtuselfservice.shared.files.FileContent
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpResponse
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport

/**
 * 独立播放页的请求生命周期（Wave 6）：进入播放页时把“哪一节、哪几路、从哪儿续播”写成一份不可变请求，
 * 返回即清空；桌面端仍在系统浏览器播放，不创建请求。
 */
class PlaybackPlayerRequestTest {
    private val course = CoursewareCourse(
        id = 7, name = "大学物理", courseNumber = "M7", groupId = "g", semesterCode = "2026-1",
        teacherId = null, children = emptyList(),
    )
    private val firstLesson = lesson(11)
    private val secondLesson = lesson(12)
    private val streams = listOf(
        PlaybackStream(PlaybackStreamKind.TEACHER, "https://lmt1.bjtu.edu.cn:8880/1/master.m3u8"),
        PlaybackStream(PlaybackStreamKind.SCREEN, "https://lmt1.bjtu.edu.cn:8880/2/master.m3u8"),
        PlaybackStream(PlaybackStreamKind.STUDENT, "https://lmt1.bjtu.edu.cn:8880/3/master.m3u8"),
    )

    @Test fun startPlayerBuildsOneShotRequestWithAtMostTwoStreams() {
        withModel { model, _ ->
            assertNull(model.playerRequest.value)
            model.startPlayer(detail(firstLesson), streams, courseName = course.name)

            val request = assertNotNull(model.playerRequest.value)
            assertEquals(firstLesson.stableKey, request.lessonKey)
            assertEquals(firstLesson.title, request.title)
            assertEquals("大学物理 · 2026-11-02 08:00-09:50 · SX305", request.subtitle)
            // 网页也只并排两路，多的路留给下载。
            assertEquals(listOf(PlaybackStreamKind.TEACHER, PlaybackStreamKind.SCREEN), request.streams.map { it.kind })
            assertEquals(0, request.resumeMillis)
        }
    }

    @Test fun resumePositionComesFromTheLocalPositionStore() {
        withModel { model, positions ->
            positions.save(firstLesson.stableKey, 93_000)
            model.startPlayer(detail(firstLesson), streams, courseName = course.name)
            assertEquals(93_000, model.playerRequest.value?.resumeMillis)
        }
    }

    @Test fun switchingLessonReplacesTheRequestAndStopClearsIt() {
        withModel { model, positions ->
            positions.save(secondLesson.stableKey, 12_000)
            model.startPlayer(detail(firstLesson), streams, courseName = course.name)
            model.startPlayer(detail(secondLesson), streams.take(1), courseName = course.name)
            assertEquals(secondLesson.stableKey, model.playerRequest.value?.lessonKey)
            assertEquals(12_000, model.playerRequest.value?.resumeMillis)
            assertEquals(1, model.playerRequest.value?.streams?.size)

            model.stopPlayer()
            assertNull(model.playerRequest.value)
        }
    }

    @Test fun confirmedPositionIsWrittenBackAndZeroClearsResumePoint() {
        withModel { model, positions ->
            model.savePosition(firstLesson.stableKey, 41_000)
            assertEquals(41_000, positions.load(firstLesson.stableKey))
            // 看完回 0：清掉续播点，下次从头播。
            model.savePosition(firstLesson.stableKey, 0)
            assertEquals(0, positions.load(firstLesson.stableKey))
        }
    }

    /** 桌面端（`playbackPlaysInApp == false`）继续把播放页交给系统浏览器，不经过 playerRequest。 */
    @Test fun desktopKeepsBrowserPlaybackInsteadOfTheInAppPlayer() {
        assertEquals(PlaybackPlayTarget.BROWSER, playbackPlayTarget(playsInApp = false))
        assertEquals(PlaybackPlayTarget.PLAYER, playbackPlayTarget(playsInApp = true))
        assertTrue(!playbackPlaysInApp, "桌面测试环境应在系统浏览器里播放")
    }

    private fun detail(lesson: PlaybackLesson) = PlaybackDetail(
        lesson = lesson,
        permitted = true,
        streams = streams,
        defaultKinds = listOf(PlaybackStreamKind.TEACHER, PlaybackStreamKind.SCREEN),
        sizeMegabytes = "512",
    )

    private fun lesson(id: Long) = PlaybackLesson(
        id = id, courseId = course.id, name = "", timeRange = "2026-11-02 08:00-09:50",
        classroom = "SX305", summary = "", hasRecording = true,
    )

    private fun withModel(block: (PlaybackScreenModel, PlaybackPositionStore) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            CacheDatabaseSql.Schema.create(driver)
            val positions = PlaybackPositionStore(CacheStore(driver), "test-account")
            block(
                PlaybackScreenModel(
                    repository = UnusedRepository,
                    taskManager = PlaybackTaskManager(scope, HlsRecordingDownloader(UnusedTransport, 0), { error("Not used") }, { null }),
                    scope = scope,
                    positions = positions,
                ),
                positions,
            )
        } finally {
            scope.cancel()
        }
    }

    private object UnusedRepository : CoursewareRepository {
        private val snapshot = CoursewareSnapshot(emptyList())
        override fun load(): CoursewareSnapshot = snapshot
        override suspend fun refresh(): CoursewareRefreshResult = CoursewareRefreshResult.Success(snapshot)
        override suspend fun downloadResource(node: CoursewareNode): CoursewareOperationResult<FileContent> = error("Not used")
        override suspend fun downloadTeachingCalendar(course: CoursewareCourse): CoursewareOperationResult<FileContent> = error("Not used")
        override suspend fun loadPlaybackLessons(course: CoursewareCourse): CoursewareOperationResult<List<PlaybackLesson>> = error("Not used")
    }

    private object UnusedTransport : SchoolHttpTransport {
        override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse = error("Not used")
        override fun clearSession() = Unit
    }
}
