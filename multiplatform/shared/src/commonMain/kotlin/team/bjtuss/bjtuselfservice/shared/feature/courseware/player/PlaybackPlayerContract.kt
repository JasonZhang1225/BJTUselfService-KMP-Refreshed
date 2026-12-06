package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream

/**
 * 播放器公共契约（Wave 6）。
 *
 * 分工：
 * - [PlaybackEngine] 是平台解码器的抽象，Android 用系统 `MediaPlayer`，iOS 用两个 `AVPlayer`；
 *   它只负责“播、停、跳、倍速、两路声音与布局”，并异步回报 [PlaybackEngineState]。
 * - [PlaybackPlayerController] 是纯 Kotlin 的前端状态机，保存控制层、拖动预览、锁屏、全屏等界面状态，
 *   不持有 Android/iOS 对象，因此可以在桌面测试里用假引擎跑。
 * - 前端 Composable（`PlaybackPlayerChrome`）与画面层（`PlaybackVideoSurface`）都由平台注入，
 *   但布局、手势与视觉规则在 commonMain 统一定义。
 */
enum class PlaybackPhase {
    /** 还没有可用画面（未选择或未开始加载）。 */
    Idle,
    /** 正在建立媒体（首帧未出）。 */
    Loading,
    /** 已就绪但尚未播放（含用户暂停后的状态）。 */
    Ready,
    Playing,
    Buffering,
    Ended,
    Error,
}

/** 两路并排（默认）。 */
const val PLAYBACK_LAYOUT_ALL: Int = -1

/** 长按加速的档位，与现有设置页的选项保持一致。 */
val playbackBoostRates: List<Float> = listOf(2f, 3f)

/** 倍速菜单档位。 */
val playbackRateOptions: List<Float> = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

/** 引擎回报给前端的快照；不含任何界面状态（控制层、锁屏等由控制器自己维护）。 */
data class PlaybackEngineState(
    val phase: PlaybackPhase = PlaybackPhase.Idle,
    val positionMillis: Int = 0,
    val durationMillis: Int = 0,
    val rate: Float = 1f,
    val audioIndex: Int = 0,
    val layout: Int = PLAYBACK_LAYOUT_ALL,
    val streamLabels: List<String> = emptyList(),
    val errorMessage: String? = null,
    /**
     * 已缓冲到的位置（Wave 6 只追加字段）。进度条要画“已播 / 缓冲 / 拇指”三段；
     * 平台解码器能拿到 loadedTime（Android `MediaPlayer.bufferingUpdate`、iOS `AVPlayerItem.loadedTimeRanges`）
     * 就回报它，暂时拿不到时保持 0，进度条只画已播与拇指，不会出现错误刻度。
     */
    val bufferedMillis: Int = 0,
) {
    /** 双路同步的可跳转时长取两路较短的一路，见调研 §4。 */
    val seekableDurationMillis: Int get() = durationMillis.coerceAtLeast(0)
}

/**
 * 平台解码器。所有方法都必须可以从主线程调用；实现内部自行切到需要的线程。
 * 回调 [onState] 可能来自任意线程，控制器只做不可变替换。
 */
interface PlaybackEngine {
    /** 注册状态回调；实现应立即用当前快照回调一次。 */
    fun observe(onState: (PlaybackEngineState) -> Unit)

    fun play()
    fun pause()
    fun seekTo(millis: Int)
    fun setRate(rate: Float)
    fun selectAudio(index: Int)
    fun selectLayout(layout: Int)

    /** 页面离开时释放解码器与 Surface；释放后不再回调。 */
    fun release()
}

/** 一次性手势提示（HUD）。由前端在展示后调用 [PlaybackPlayerController.consumeHint] 清空。 */
data class PlaybackHint(val kind: PlaybackHintKind, val text: String)

enum class PlaybackHintKind { Seek, Rate, Brightness, Volume }

/** 前端状态。字段全部不可变，方便 `StateFlow` 去重与桌面测试逐帧断言。 */
data class PlaybackPlayerState(
    val phase: PlaybackPhase = PlaybackPhase.Idle,
    val positionMillis: Int = 0,
    val durationMillis: Int = 0,
    val bufferedMillis: Int = 0,
    val rate: Float = 1f,
    val normalRate: Float = 1f,
    val audioIndex: Int = 0,
    val layout: Int = PLAYBACK_LAYOUT_ALL,
    val streamLabels: List<String> = emptyList(),
    val fullscreen: Boolean = false,
    val locked: Boolean = false,
    val controlsVisible: Boolean = true,
    /** 拖动进度条时的预览位置；非空时时间与进度都用它渲染。 */
    val scrubMillis: Int? = null,
    val hint: PlaybackHint? = null,
    val errorMessage: String? = null,
) {
    val playing: Boolean get() = phase == PlaybackPhase.Playing || phase == PlaybackPhase.Buffering
    val ready: Boolean get() = phase != PlaybackPhase.Idle && phase != PlaybackPhase.Loading && phase != PlaybackPhase.Error
    val displayPositionMillis: Int get() = scrubMillis ?: positionMillis
    val progress: Float
        get() = if (durationMillis <= 0) 0f else (displayPositionMillis.toFloat() / durationMillis).coerceIn(0f, 1f)
    /** 缓冲进度；引擎没回报时为 0，进度条不画缓冲段。 */
    val bufferedProgress: Float
        get() = if (durationMillis <= 0) 0f else (bufferedMillis.toFloat() / durationMillis).coerceIn(0f, 1f)
    val hasSecondStream: Boolean get() = streamLabels.size > 1
}

/**
 * 前端状态机。只依赖 [PlaybackEngine]，不依赖平台 API，因此可以用假引擎在桌面测试。
 *
 * 约定：
 * - 播放意图（播放/暂停）由控制器决定：引擎只回报“当前是否在播”，暂停后引擎回到 [PlaybackPhase.Ready]。
 * - 长按加速不改写 [PlaybackPlayerState.normalRate]，松手恢复；正常倍速变更才会写回。
 * - 所有 seek 都是“拖动先预览、松手提交一次”，由 UI 调 [beginScrub] / [updateScrub] / [commitScrub]。
 */
class PlaybackPlayerController(engine: PlaybackEngine?, initialState: PlaybackPlayerState = PlaybackPlayerState()) {
    private val engine: PlaybackEngine? = engine
    private val mutableState = MutableStateFlow(initialState)
    val state: StateFlow<PlaybackPlayerState> = mutableState.asStateFlow()

    init {
        engine?.observe { snapshot -> applyEngineState(snapshot) }
    }

    private fun applyEngineState(snapshot: PlaybackEngineState) {
        mutableState.update { current ->
            current.copy(
                phase = snapshot.phase,
                positionMillis = snapshot.positionMillis.coerceAtLeast(0),
                durationMillis = snapshot.durationMillis.coerceAtLeast(0),
                bufferedMillis = snapshot.bufferedMillis.coerceAtLeast(0),

                rate = snapshot.rate,
                audioIndex = snapshot.audioIndex,
                layout = snapshot.layout,
                streamLabels = snapshot.streamLabels.ifEmpty { current.streamLabels },
                errorMessage = snapshot.errorMessage ?: current.errorMessage.takeIf { snapshot.phase == PlaybackPhase.Error },
                // 引擎自己结束（播放完成、出错）时恢复控制层，避免用户找不到重播入口。
                controlsVisible = if (snapshot.phase == PlaybackPhase.Ended || snapshot.phase == PlaybackPhase.Error) true else current.controlsVisible,
            )
        }
    }

    fun toggle() {
        if (mutableState.value.phase == PlaybackPhase.Error) return retry()
        if (mutableState.value.playing) pause() else play()
    }

    fun play() {
        val current = mutableState.value
        if (current.phase == PlaybackPhase.Ended) {
            engine?.seekTo(0)
        }
        engine?.play()
        mutableState.update { it.copy(controlsVisible = true) }
    }

    fun pause() {
        engine?.pause()
        mutableState.update { it.copy(controlsVisible = true) }
    }

    fun retry() {
        mutableState.update { it.copy(phase = PlaybackPhase.Loading, errorMessage = null) }
        engine?.seekTo(mutableState.value.positionMillis)
        engine?.play()
    }

    /** 正常倍速；长按加速请用 [boost]，不要改 normalRate。 */
    fun setRate(rate: Float) {
        if (rate !in playbackRateOptions) return
        engine?.setRate(rate)
        mutableState.update { it.copy(normalRate = rate, rate = rate) }
    }

    /** 长按加速的进入/退出；同一个控制器最多一个临时速率。 */
    fun boost(active: Boolean, rate: Float = playbackBoostRates.first()) {
        val target = if (active) rate else mutableState.value.normalRate
        engine?.setRate(target)
        mutableState.update {
            it.copy(
                rate = target,
                hint = if (active) PlaybackHint(PlaybackHintKind.Rate, "${playbackRateLabelFor(target)} 播放中") else it.hint,
            )
        }
    }

    fun seekTo(millis: Int) {
        val target = clampTime(millis)
        engine?.seekTo(target)
        mutableState.update { it.copy(positionMillis = target) }
    }

    fun beginScrub(millis: Int) {
        mutableState.update { it.copy(scrubMillis = clampTime(millis), controlsVisible = true) }
    }

    fun updateScrub(millis: Int) {
        mutableState.update { it.copy(scrubMillis = clampTime(millis)) }
    }

    fun commitScrub() {
        val target = mutableState.value.scrubMillis ?: return
        mutableState.update { it.copy(scrubMillis = null) }
        seekTo(target)
    }

    fun cancelScrub() {
        mutableState.update { it.copy(scrubMillis = null) }
    }

    fun selectAudio(index: Int) {
        engine?.selectAudio(index)
        mutableState.update { it.copy(audioIndex = index) }
    }

    fun selectLayout(layout: Int) {
        engine?.selectLayout(layout)
        mutableState.update { it.copy(layout = layout) }
    }

    fun setFullscreen(fullscreen: Boolean) {
        mutableState.update { it.copy(fullscreen = fullscreen, controlsVisible = true, locked = if (fullscreen) it.locked else false) }
    }

    fun setLocked(locked: Boolean) {
        mutableState.update { it.copy(locked = locked, controlsVisible = !locked) }
    }

    fun showControls() {
        if (mutableState.value.locked) return
        mutableState.update { it.copy(controlsVisible = true) }
    }

    fun hideControls() {
        if (mutableState.value.locked || mutableState.value.scrubMillis != null) return
        mutableState.update { it.copy(controlsVisible = false) }
    }

    fun toggleControls() {
        if (mutableState.value.locked) return
        mutableState.update { it.copy(controlsVisible = !it.controlsVisible) }
    }

    fun showHint(hint: PlaybackHint) {
        mutableState.update { it.copy(hint = hint) }
    }

    fun consumeHint() {
        if (mutableState.value.hint == null) return
        mutableState.update { it.copy(hint = null) }
    }

    fun dismissError() {
        mutableState.update { it.copy(errorMessage = null) }
    }

    fun release() {
        engine?.release()
    }

    private fun clampTime(millis: Int): Int = millis.coerceIn(0, mutableState.value.durationMillis.coerceAtLeast(0))
}

internal fun playbackRateLabelFor(rate: Float): String = when {
    rate == rate.toInt().toFloat() -> "${rate.toInt()}×"
    else -> (rate.toString().removeSuffix("0").trimEnd('.') + "×")
}

/** 画面层；两路布局由 [PlaybackPlayerState.layout] 决定，平台实现只负责把视频画出来。 */
@Composable
expect fun PlaybackVideoSurface(controller: PlaybackPlayerController, modifier: Modifier)

/**
 * 平台播放引擎的创建入口。返回 null 表示没有可用画面。
 * [onConfirmedPosition] 只在“确认过的播放位置”变化时回调（用于跨次续播），拖动过程中不回调。
 */
@Composable
expect fun rememberPlaybackEngine(
    streams: List<PlaybackStream>,
    resumeMillis: Int,
    onConfirmedPosition: (Int) -> Unit,
): PlaybackEngine?

/** 全屏时的系统栏/方向/常亮；平台实现负责恢复原状。 */
@Composable
expect fun PlaybackSystemChrome(fullscreen: Boolean)
