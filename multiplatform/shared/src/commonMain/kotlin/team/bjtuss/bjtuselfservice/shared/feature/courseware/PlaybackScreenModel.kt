package team.bjtuss.bjtuselfservice.shared.feature.courseware

import team.bjtuss.bjtuselfservice.shared.runtime.AccountWork
import team.bjtuss.bjtuselfservice.shared.runtime.inAccount
import team.bjtuss.bjtuselfservice.shared.runtime.accountState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import team.bjtuss.bjtuselfservice.shared.data.courseware.CoursewareOperationResult
import team.bjtuss.bjtuselfservice.shared.data.courseware.CoursewareRepository
import team.bjtuss.bjtuselfservice.shared.data.courseware.CoursewareSyncFailure
import team.bjtuss.bjtuselfservice.shared.domain.courseware.CoursewareCourse
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackCompositeQuality
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackDetail
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackLesson
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream
import team.bjtuss.bjtuselfservice.shared.files.FileGateway

/**
 * 进入独立播放页所需的一次性请求（Wave 6）。
 *
 * 播放页只认这一份不可变快照：换课节就是换请求，页面退出即清空，
 * 不再把 `playing` 之类的播放状态放在页面的 `remember` 里——那样旋转/进程重建就会丢。
 */
data class PlaybackPlayerRequest(
    val lessonKey: String,
    val title: String,
    val subtitle: String,
    val streams: List<PlaybackStream>,
    val resumeMillis: Int,
)

data class PlaybackUiState(
    val courseId: Int? = null,
    val lessons: List<PlaybackLesson> = emptyList(),
    val lessonsLoading: Boolean = false,
    val lessonsFailure: CoursewareSyncFailure? = null,
    val selectedLessonKey: String? = null,
    val detail: PlaybackDetail? = null,
    val detailLoading: Boolean = false,
    val detailFailure: CoursewareSyncFailure? = null,
    /** 发起下载时的即时提示（如保存面板不可用），由界面展示后清除。 */
    val downloadMessage: String? = null,
) {
    val selectedLesson: PlaybackLesson?
        get() = lessons.firstOrNull { it.stableKey == selectedLessonKey }
}

/**
 * 课程回放：选课程 → 选课节 → 读取各路录像地址 → 播放；桌面端另可入队下载/合成。
 * 课程列表沿用课件页的课程（同一个智慧教学会话）；下载在模型自己的作用域里进行，
 * 离开回放页不会中断，只有用户点“取消”或退出登录时才停止。
 */
class PlaybackScreenModel(
    private val repository: CoursewareRepository,
    val taskManager: PlaybackTaskManager,
    private val scope: CoroutineScope,
    private val reauthenticate: (suspend () -> Boolean)? = null,
    private val accountWork: AccountWork? = null,
    internal val positions: PlaybackPositionStore? = null,
) {
    private val mutableState = accountWork.accountState(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = mutableState.asStateFlow()

    /** 非空表示独立播放页正在播放这一节课；退出账号时随会话一起清空。 */
    private val mutablePlayerRequest = accountWork.accountState<PlaybackPlayerRequest?>(null)
    val playerRequest: StateFlow<PlaybackPlayerRequest?> = mutablePlayerRequest.asStateFlow()

    private val loadMutex = Mutex()
    private var detailJob: Job? = null
    private val lessonCache = mutableMapOf<Int, List<PlaybackLesson>>()
    private var lessonsJob: Job? = null
    private var lessonsJobCourseId: Int? = null
    /** 每次课节请求一个编号；只有最新一次能清掉加载标记，旧请求收尾不会改动新选择的状态。 */
    private var lessonsRequest = 0

    /**
     * 界面选课/默认选课/重试的入口：在模型自己的作用域里加载课节。
     * 不能放在页面的 rememberCoroutineScope 里：离开页面会取消请求，模型却还停在“正在读取课节”。
     * 换课或强制重试时取消上一门仍在进行的请求，免得新课排在旧请求后面等到超时；
     * 非强制地再选同一门课则沿用正在进行的请求。
     */
    fun selectCourse(course: CoursewareCourse?, force: Boolean = false) {
        val running = lessonsJob?.takeIf { it.isActive }
        if (running != null && !force && lessonsJobCourseId == course?.id) return
        running?.cancel()
        lessonsJobCourseId = course?.id
        lessonsJob = scope.launch { showCourse(course, force) }
    }

    /** 进入回放页或切换课程时调用；同一门课已加载过就直接复用（[force] 时重新拉取）。 */
    suspend fun showCourse(course: CoursewareCourse?, force: Boolean = false) = accountWork.inAccount { showCourseInAccount(course = course, force = force) }

    private suspend fun showCourseInAccount(course: CoursewareCourse?, force: Boolean = false) {
        if (course == null) {
            mutableState.value = mutableState.value.copy(courseId = null, lessons = emptyList(), selectedLessonKey = null, detail = null)
            return
        }
        val current = mutableState.value
        if (!force && current.courseId == course.id && (current.lessons.isNotEmpty() || current.lessonsLoading)) return
        if (current.courseId != course.id) {
            detailJob?.cancel()
            mutableState.value = current.copy(
                courseId = course.id,
                lessons = lessonCache[course.id].orEmpty(),
                // 没有缓存就马上显示加载中（包括排队等请求锁的时候），不误报“没有录播课节”。
                lessonsLoading = !lessonCache.containsKey(course.id) || force,
                lessonsFailure = null,
                selectedLessonKey = null,
                detail = null,
                detailLoading = false,
                detailFailure = null,
            )
        }
        if (!force && lessonCache.containsKey(course.id)) return
        val request = ++lessonsRequest
        mutableState.value = mutableState.value.copy(lessonsLoading = true, lessonsFailure = null)
        try {
            loadMutex.withLock {
                if (mutableState.value.courseId != course.id) return
                val result = withRecovery { repository.loadPlaybackLessons(course) }
                if (mutableState.value.courseId != course.id) return
                mutableState.value = when (result) {
                    is CoursewareOperationResult.Success -> {
                        lessonCache[course.id] = result.value
                        mutableState.value.copy(lessons = result.value, lessonsLoading = false)
                    }
                    is CoursewareOperationResult.Failure ->
                        mutableState.value.copy(lessonsLoading = false, lessonsFailure = result.reason)
                }
            }
        } finally {
            // 被取消、出错或中途换了课都会走到这里：只由最新一次请求复位，否则再进同一门课会一直转圈。
            if (request == lessonsRequest && mutableState.value.lessonsLoading) {
                mutableState.value = mutableState.value.copy(lessonsLoading = false)
            }
        }
    }

    fun selectLesson(course: CoursewareCourse, lessonKey: String) {
        val lesson = mutableState.value.lessons.firstOrNull { it.stableKey == lessonKey } ?: return
        detailJob?.cancel()
        mutableState.value = mutableState.value.copy(
            selectedLessonKey = lessonKey,
            detail = null,
            detailFailure = null,
            detailLoading = lesson.hasRecording,
        )
        if (!lesson.hasRecording) return
        detailJob = scope.launch {
            val result = withRecovery { repository.loadPlaybackDetail(course, lesson) }
            if (mutableState.value.selectedLessonKey != lessonKey) return@launch
            mutableState.value = when (result) {
                is CoursewareOperationResult.Success -> mutableState.value.copy(detail = result.value, detailLoading = false)
                is CoursewareOperationResult.Failure ->
                    mutableState.value.copy(detailLoading = false, detailFailure = result.reason)
            }
        }
    }

    fun clearSelection() {
        detailJob?.cancel()
        mutableState.value = mutableState.value.copy(selectedLessonKey = null, detail = null, detailLoading = false, detailFailure = null)
    }

    /** 入队下载（会先弹系统保存面板）；结果说明放进 [PlaybackUiState.downloadMessage]。 */
    suspend fun download(
        detail: PlaybackDetail,
        streams: List<PlaybackStream>,
        gateway: FileGateway,
        courseName: String,
        composite: Boolean,
        quality: PlaybackCompositeQuality = PlaybackCompositeQuality.HIGH,
    ): PlaybackEnqueueResult = accountWork.inAccount { downloadInAccount(detail = detail, streams = streams, gateway = gateway, courseName = courseName, composite = composite, quality = quality) }

    private suspend fun downloadInAccount(
        detail: PlaybackDetail,
        streams: List<PlaybackStream>,
        gateway: FileGateway,
        courseName: String,
        composite: Boolean,
        quality: PlaybackCompositeQuality = PlaybackCompositeQuality.HIGH,
    ): PlaybackEnqueueResult {
        val result = taskManager.enqueue(detail, streams, courseName, composite, gateway, quality)
        mutableState.value = mutableState.value.copy(
            downloadMessage = when (result) {
                is PlaybackEnqueueResult.Started -> null
                PlaybackEnqueueResult.Cancelled -> null
                is PlaybackEnqueueResult.Failed -> result.message
            },
        )
        return result
    }

    fun dismissDownloadMessage() {
        mutableState.value = mutableState.value.copy(downloadMessage = null)
    }

    /**
     * 打开独立播放页。续播位置从本机位置表读，最多并排两路（与网页行为一致）。
     * 桌面端（`playbackPlaysInApp == false`）不走这里，仍在系统浏览器播放。
     */
    fun startPlayer(detail: PlaybackDetail, streams: List<PlaybackStream>, courseName: String) {
        val lesson = detail.lesson
        val key = lesson.stableKey
        val subtitle = listOf(courseName, lesson.timeRange, lesson.classroom)
            .filter(String::isNotBlank)
            .joinToString(" · ")
        mutablePlayerRequest.value = PlaybackPlayerRequest(
            lessonKey = key,
            title = lesson.title,
            subtitle = subtitle,
            streams = streams.take(2),
            resumeMillis = positions?.load(key) ?: 0,
        )
    }

    /** 离开播放页：清掉请求，页面不再有可播放目标。 */
    fun stopPlayer() {
        mutablePlayerRequest.value = null
    }

    /** 播放中确认过的位置写回本机位置表；0 表示看完，清除续播点。 */
    fun savePosition(lessonKey: String, millis: Int, force: Boolean = false) {
        positions?.save(lessonKey, millis, force)
    }

    /** 读取本机保存的长按倍速档位（1.5× / 2× / 3×），默认 2×。 */
    fun loadBoostRate(): Float {
        val raw = positions?.setting(PLAYBACK_BOOST_RATE_SETTING_KEY)?.toFloatOrNull()
        return raw?.takeIf { it in team.bjtuss.bjtuselfservice.shared.feature.courseware.player.playbackBoostRates }
            ?: team.bjtuss.bjtuselfservice.shared.feature.courseware.player.DEFAULT_PLAYBACK_BOOST_RATE
    }

    /** 保存用户在播放器“更多”菜单里选择的长按倍速档位。 */
    fun saveBoostRate(rate: Float) {
        if (rate !in team.bjtuss.bjtuselfservice.shared.feature.courseware.player.playbackBoostRates) return
        positions?.saveSetting(PLAYBACK_BOOST_RATE_SETTING_KEY, rate.toString())
    }

    fun close() {
        scope.cancel()
    }

    private suspend fun <T> withRecovery(
        operation: suspend () -> CoursewareOperationResult<T>,
    ): CoursewareOperationResult<T> {
        val result = operation()
        if (result !is CoursewareOperationResult.Failure || result.reason != CoursewareSyncFailure.SESSION_EXPIRED) {
            return result
        }
        val recovered = try {
            reauthenticate?.invoke() == true
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            false
        }
        return if (recovered) operation() else result
    }
}

internal fun playbackFileName(courseName: String, lesson: PlaybackLesson, label: String): String {
    val time = lesson.timeRange.replace(':', '.').replace(' ', '_')
    return listOf(courseName, lesson.name.takeIf(String::isNotBlank), time, label)
        .filterNotNull()
        .filter(String::isNotBlank)
        .joinToString("_") + ".mp4"
}
