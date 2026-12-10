package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlin.math.abs
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream

/**
 * 播放器公共契约（Wave 6，对标 PiliPlus `PlPlayerController` 状态模型）。
 *
 * 分工：
 * - [PlaybackEngine] 是平台解码器的抽象，Android 用系统 `MediaPlayer`，iOS 用两个 `AVPlayer`；
 *   它只负责“播、停、跳、倍速、两路声音与布局”，并异步回报 [PlaybackEngineState]。
 * - [PlaybackPlayerController] 是纯 Kotlin 的前端状态机，保存控制层、拖动预览、长按倍速、
 *   左右双击快进退、亮度/音量 HUD、锁屏与全屏状态，不持有平台对象，桌面测试可直接驱动。
 * - 前端 Composable（`PlaybackPlayerChrome`）与画面层（`PlaybackVideoSurface`）由 commonMain
 *   统一编排，平台只提供画面承载与系统亮度/音量/全屏桥接。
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

/** 默认长按倍速。 */
const val DEFAULT_PLAYBACK_BOOST_RATE: Float = 2f

/** 长按加速的可选档位：1.5× / 2× / 3×。 */
val playbackBoostRates: List<Float> = listOf(1.5f, 2f, 3f)

/** 倍速菜单档位（与 PiliPlus `Pref.speedList` 对齐）。 */
val playbackRateOptions: List<Float> = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f)

/** 常规最高倍速。 */
const val MAX_PLAYBACK_RATE: Float = 3f

/** iOS HLS 不支持大于 2× 快进时的安全上限（1–2× 在 readyToPlay 后始终可播）。 */
const val SAFE_HLS_FAST_FORWARD_RATE: Float = 2f

/** 距片尾多少毫秒内才允许判定为“播放完毕”，防止中途缓冲/变速误弹重播。 */
const val PLAYBACK_END_TOLERANCE_MILLIS: Int = 2_000

/** 只有在时长有效且播放头已到片尾容差内时，才可能是真正的完播。 */
internal fun playbackReachedEnd(
    durationMillis: Int,
    positionMillis: Int,
    toleranceMillis: Int = PLAYBACK_END_TOLERANCE_MILLIS,
): Boolean = durationMillis > 0 && positionMillis >= durationMillis - toleranceMillis

/** 引擎回报给前端的快照；不含任何界面状态（控制层、锁屏等由控制器自己维护）。 */
data class PlaybackEngineState(
    val phase: PlaybackPhase = PlaybackPhase.Idle,
    val positionMillis: Int = 0,
    val durationMillis: Int = 0,
    val rate: Float = 1f,
    /** 当前流可安全使用的最高倍速；iOS HLS 不支持 >2× 时回报 2f。 */
    val maxRate: Float = MAX_PLAYBACK_RATE,
    val audioIndex: Int = 0,
    val layout: Int = PLAYBACK_LAYOUT_ALL,
    val streamLabels: List<String> = emptyList(),
    val errorMessage: String? = null,
    /** 已缓冲到的位置（毫秒）。拿不到时为 0，进度条不画缓冲段。 */
    val bufferedMillis: Int = 0,
) {
    /** 双路同步的可跳转时长取两路较短的一路。 */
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

/** 一次性文本提示（保留兼容）；长按倍速、拖动进度、亮度、音量各自使用独立状态，不再互抢。 */
data class PlaybackHint(val kind: PlaybackHintKind, val text: String)

enum class PlaybackHintKind { Seek, Rate, Brightness, Volume }

/** 双击左/右快退快进指示器状态（对标 PiliPlus `BackwardSeekIndicator` / `ForwardSeekIndicator`）。 */
enum class PlaybackQuickSeekDirection { Backward, Forward }

data class PlaybackQuickSeek(
    val direction: PlaybackQuickSeekDirection,
    val seconds: Int,
    val token: Int,
)

/** 居中亮度/音量胶囊状态（对标 PiliPlus `volumeIndicator` / `_brightnessIndicator`）。 */
enum class PlaybackMeterKind { Brightness, Volume }

data class PlaybackMeterHud(
    val kind: PlaybackMeterKind,
    val fraction: Float,
    val token: Int,
)

/** 前端状态。字段全部不可变，方便 `StateFlow` 去重与桌面测试逐帧断言。 */
data class PlaybackPlayerState(
    val phase: PlaybackPhase = PlaybackPhase.Idle,
    val positionMillis: Int = 0,
    val durationMillis: Int = 0,
    val bufferedMillis: Int = 0,
    val rate: Float = 1f,
    val normalRate: Float = 1f,
    /** 当前流可安全使用的最高倍速；容量由引擎回报，移动端据此隐藏不可用档位。 */
    val maxRate: Float = MAX_PLAYBACK_RATE,
    /** 长按加速使用的目标倍速（1.5× / 2× / 3×），默认 2×，可在「更多」面板调整。 */
    val boostRate: Float = DEFAULT_PLAYBACK_BOOST_RATE,
    /** 长按倍速进行中：只要手指按住就一直为 true，顶部倍速胶囊常驻显示，松手才消失。 */
    val longPressBoosting: Boolean = false,
    /** 「学习手势」教学遮罩是否显示。 */
    val showGestureGuide: Boolean = false,
    /** 右侧「更多」抽屉是否展开；横屏通高贴边，竖屏限高贴底。 */
    val morePanelVisible: Boolean = false,
    val audioIndex: Int = 0,
    val layout: Int = PLAYBACK_LAYOUT_ALL,
    val streamLabels: List<String> = emptyList(),
    val fullscreen: Boolean = false,
    val locked: Boolean = false,
    val controlsVisible: Boolean = true,
    /** 锁屏状态下单击画面唤醒锁按钮的计数；每次单击自增，触发锁按钮展示 3 秒后自动隐藏。 */
    val lockRevealToken: Int = 0,
    /** 拖动进度条或横滑手势时的预览位置；非空时顶部时间胶囊与进度条同步预览。 */
    val scrubMillis: Int? = null,
    /** 横滑拖动起点，用于在顶部胶囊显示 `(+15s)` / `(-10s)` 偏移。 */
    val scrubOriginMillis: Int? = null,
    /** 横滑进入顶角取消区时为 true，提示「松开手指，取消进退」。 */
    val scrubCancelActive: Boolean = false,
    /** 双击左 1/4 或右 1/4 时的连续快退/快进指示层。 */
    val quickSeek: PlaybackQuickSeek? = null,
    /** 纵滑调整亮度/音量时的居中胶囊；停滑 200ms 后淡出。 */
    val meterHud: PlaybackMeterHud? = null,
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
 * 前端状态机（对标 PiliPlus `PlPlayerController`）。只依赖 [PlaybackEngine]，不依赖平台 API。
 */
class PlaybackPlayerController(engine: PlaybackEngine?, initialState: PlaybackPlayerState = PlaybackPlayerState()) {
    private val engine: PlaybackEngine? = engine
    private val mutableState = MutableStateFlow(initialState)
    val state: StateFlow<PlaybackPlayerState> = mutableState.asStateFlow()

    private var quickSeekToken = 0
    private var meterToken = 0
    /**
     * 最近一次主动 seek 的乐观目标位置与时间戳：引擎异步 seek 落定前若回推旧位置快照，
     * 在短宽限期内拒绝回退，避免拖动进度条松手后先闪回原位置再跳到目标位置。
     */
    private var pendingSeekTargetMillis: Int? = null
    private var pendingSeekMark: TimeSource.Monotonic.ValueTimeMark? = null

    init {
        engine?.observe { snapshot -> applyEngineState(snapshot) }
    }

    private fun applyEngineState(snapshot: PlaybackEngineState) {
        val reportedPosition = snapshot.positionMillis.coerceAtLeast(0)
        val effectivePosition = resolveEnginePosition(reportedPosition)
        var clampRateTo: Float? = null
        mutableState.update { current ->
            val maxRate = snapshot.maxRate.coerceAtLeast(1f)
            val normalRate = current.normalRate.coerceAtMost(maxRate)
            val boostRate = current.boostRate.coerceAtMost(maxRate)
            val rate = snapshot.rate.coerceAtMost(maxRate)
            if (current.normalRate > maxRate) {
                // 长按中只压当前临时倍速，不要把用户的正常倍速提前写进引擎（松手后再恢复）。
                clampRateTo = if (current.longPressBoosting) rate else normalRate
            }
            current.copy(
                phase = snapshot.phase,
                positionMillis = effectivePosition,
                durationMillis = snapshot.durationMillis.coerceAtLeast(0),
                bufferedMillis = snapshot.bufferedMillis.coerceAtLeast(0),
                rate = rate,
                maxRate = maxRate,
                normalRate = normalRate,
                boostRate = boostRate,
                audioIndex = snapshot.audioIndex,
                layout = snapshot.layout,
                streamLabels = snapshot.streamLabels.ifEmpty { current.streamLabels },
                errorMessage = snapshot.errorMessage ?: current.errorMessage.takeIf { snapshot.phase == PlaybackPhase.Error },
                // 引擎自己结束（播放完成、出错）时恢复控制层，避免用户找不到重播/重试入口。
                controlsVisible = if (snapshot.phase == PlaybackPhase.Ended || snapshot.phase == PlaybackPhase.Error) true else current.controlsVisible,
            )
        }
        // 引擎上报的流容量比当前正常倍速低时，立即把实际播放速度压回安全上限。
        clampRateTo?.let { engine?.setRate(it) }
    }

    private fun resolveEnginePosition(reportedPosition: Int): Int {
        val target = pendingSeekTargetMillis ?: return reportedPosition
        val elapsed = pendingSeekMark?.elapsedNow()?.inWholeMilliseconds ?: Long.MAX_VALUE
        if (abs(reportedPosition - target) <= SEEK_SETTLE_TOLERANCE_MILLIS || elapsed >= SEEK_SETTLE_TIMEOUT_MILLIS) {
            pendingSeekTargetMillis = null
            pendingSeekMark = null
            return reportedPosition
        }
        return target
    }

    fun toggle() {
        if (mutableState.value.phase == PlaybackPhase.Error) return retry()
        if (mutableState.value.playing) pause() else play()
    }

    fun play() {
        val current = mutableState.value
        if (current.phase == PlaybackPhase.Ended &&
            playbackReachedEnd(current.durationMillis, current.positionMillis)
        ) {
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
        val maxRate = mutableState.value.maxRate
        if (rate !in playbackRateOptions || rate > maxRate) return
        // 先更新前端，再让引擎回报实际值；引擎可能因 HLS 能力把 >2× 钳到 2×。
        mutableState.update { it.copy(normalRate = rate, rate = rate) }
        engine?.setRate(rate)
    }

    /** 设置长按倍速档位（1.5× / 2× / 3×）；不改变正常播放倍速。 */
    fun setBoostRate(rate: Float) {
        if (rate !in playbackBoostRates || rate > mutableState.value.maxRate) return
        val boosting = mutableState.value.longPressBoosting
        mutableState.update { current ->
            current.copy(
                boostRate = rate,
                rate = if (boosting) rate else current.rate,
            )
        }
        if (boosting) engine?.setRate(rate)
    }

    /** 打开或关闭「学习手势」半透明教学遮罩。 */
    fun setShowGestureGuide(show: Boolean) {
        mutableState.update { it.copy(showGestureGuide = show) }
    }

    /** 打开或关闭右侧「更多」抽屉；打开时收起手势说明以外的浮层。 */
    fun setMorePanelVisible(visible: Boolean) {
        mutableState.update {
            it.copy(
                morePanelVisible = visible,
                showGestureGuide = if (visible) false else it.showGestureGuide,
            )
        }
    }

    /**
     * 长按加速的进入/退出（对标 PiliPlus `setLongPressStatus`）。
     * 长按期间 [PlaybackPlayerState.longPressBoosting] 保持为 true，驱动顶部胶囊常驻显示；
     * 松手恢复 [PlaybackPlayerState.normalRate] 并立即关闭胶囊。
     */
    fun boost(active: Boolean, rate: Float = mutableState.value.boostRate) {
        val current = mutableState.value
        if (active && current.locked) return
        val target = if (active) {
            rate.coerceAtMost(current.maxRate).takeIf { it in playbackBoostRates }
                ?: playbackBoostRates.lastOrNull { it <= current.maxRate }
                ?: current.boostRate
        } else {
            current.normalRate
        }
        // 先更新前端，引擎回报的 rate 才是实际可用的倍速（iOS 可能把 3× 钳到 2×）。
        mutableState.update {
            it.copy(
                rate = target,
                longPressBoosting = active,
                hint = if (active) PlaybackHint(PlaybackHintKind.Rate, "${playbackRateLabelFor(target)}倍速中") else null,
            )
        }
        engine?.setRate(target)
    }

    fun seekTo(millis: Int) {
        val target = clampTime(millis)
        pendingSeekTargetMillis = target
        pendingSeekMark = TimeSource.Monotonic.markNow()
        mutableState.update { it.copy(positionMillis = target) }
        engine?.seekTo(target)
    }

    fun beginScrub(millis: Int, originMillis: Int? = null, showControls: Boolean = true) {
        mutableState.update {
            it.copy(
                scrubMillis = clampTime(millis),
                scrubOriginMillis = originMillis?.let(::clampTime),
                scrubCancelActive = false,
                controlsVisible = if (showControls && !it.locked) true else it.controlsVisible,
            )
        }
    }

    fun updateScrub(millis: Int) {
        mutableState.update { it.copy(scrubMillis = clampTime(millis), scrubCancelActive = false) }
    }

    fun setScrubCancelActive(active: Boolean) {
        mutableState.update {
            if (it.scrubMillis == null || it.scrubCancelActive == active) it
            else it.copy(scrubCancelActive = active)
        }
    }

    fun commitScrub() {
        val state = mutableState.value
        val target = state.scrubMillis ?: return
        val cancelled = state.scrubCancelActive
        mutableState.update { it.copy(scrubMillis = null, scrubOriginMillis = null, scrubCancelActive = false) }
        if (!cancelled) seekTo(target)
    }

    fun cancelScrub() {
        mutableState.update { it.copy(scrubMillis = null, scrubOriginMillis = null, scrubCancelActive = false) }
    }

    /**
     * 触发或累加左右双击快退/快进（对标 PiliPlus `BackwardSeekIndicator.increment` / `ForwardSeekIndicator.increment`）。
     * 400ms 内连续双击同侧会累加秒数，超时后由 [commitQuickSeek] 一次性下发 seek。
     */
    fun triggerQuickSeek(
        direction: PlaybackQuickSeekDirection,
        stepSeconds: Int = PlaybackGestureTokens.quickSeekSeconds,
    ) {
        val current = mutableState.value
        if (current.locked || current.durationMillis <= 0) return
        val nextSeconds = if (current.quickSeek?.direction == direction) {
            current.quickSeek.seconds + stepSeconds
        } else {
            stepSeconds
        }
        val token = ++quickSeekToken
        mutableState.update {
            it.copy(quickSeek = PlaybackQuickSeek(direction = direction, seconds = nextSeconds, token = token))
        }
    }

    /** 提交当前累积的快退/快进（仅匹配 [token] 或 [token] == null 时提交，避免旧定时误清）。 */
    fun commitQuickSeek(token: Int? = null) {
        val current = mutableState.value
        val pending = current.quickSeek ?: return
        if (token != null && pending.token != token) return
        val deltaMillis = pending.seconds * 1_000 * if (pending.direction == PlaybackQuickSeekDirection.Forward) 1 else -1
        val target = clampTime(current.positionMillis + deltaMillis)
        mutableState.update { it.copy(quickSeek = null) }
        seekTo(target)
    }

    fun showMeterHud(kind: PlaybackMeterKind, fraction: Float) {
        val token = ++meterToken
        mutableState.update {
            it.copy(meterHud = PlaybackMeterHud(kind = kind, fraction = fraction.coerceIn(0f, 1f), token = token))
        }
    }

    fun clearMeterHud(token: Int? = null) {
        mutableState.update { current ->
            val hud = current.meterHud ?: return@update current
            if (token != null && hud.token != token) current else current.copy(meterHud = null)
        }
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
        mutableState.update {
            it.copy(
                fullscreen = fullscreen,
                controlsVisible = true,
                locked = if (fullscreen) it.locked else false,
            )
        }
    }

    /** 全屏状态下返回先退出全屏，非全屏才离开播放页（对标 PiliPlus `onPopInvokedWithResult`）。 */
    fun handleBack(onExitPage: () -> Unit) {
        if (mutableState.value.fullscreen) {
            setFullscreen(false)
        } else {
            onExitPage()
        }
    }

    fun setLocked(locked: Boolean) {
        mutableState.update {
            it.copy(
                locked = locked,
                controlsVisible = !locked,
                morePanelVisible = if (locked) false else it.morePanelVisible,
                lockRevealToken = if (locked) it.lockRevealToken + 1 else it.lockRevealToken,
            )
        }
    }

    /** 锁屏时单击画面：唤出锁按钮 3 秒再隐藏，不展示顶底控制栏。 */
    fun pokeLockOverlay() {
        mutableState.update { current ->
            if (!current.locked) current else current.copy(lockRevealToken = current.lockRevealToken + 1)
        }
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

    private companion object {
        const val SEEK_SETTLE_TOLERANCE_MILLIS = 3_000
        const val SEEK_SETTLE_TIMEOUT_MILLIS = 1_500L
    }
}

internal fun playbackRateLabelFor(rate: Float): String = when {
    rate == rate.toInt().toFloat() -> "${rate.toInt()}×"
    else -> (rate.toString().removeSuffix("0").trimEnd('.') + "×")
}

/** 底栏倍速标签风格（与桌面网页一致）：`1.0×`、`1.25×`、`2.0×`。 */
internal fun playbackPiliRateLabelFor(rate: Float): String {
    val raw = rate.toString()
    val formatted = if (raw.contains('.')) {
        val trimmed = raw.trimEnd('0')
        if (trimmed.endsWith('.')) "${trimmed}0" else trimmed
    } else {
        "$raw.0"
    }
    return "${formatted}×"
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
    onConfirmedPosition: (Int, Boolean) -> Unit,
): PlaybackEngine?

/** 全屏时的系统栏/方向/常亮；平台实现负责恢复原状。 */
@Composable
expect fun PlaybackSystemChrome(fullscreen: Boolean)
