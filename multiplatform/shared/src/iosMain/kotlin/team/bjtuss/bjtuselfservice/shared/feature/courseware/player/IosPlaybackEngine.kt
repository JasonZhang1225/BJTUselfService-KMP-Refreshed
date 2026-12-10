package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.roundToInt
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionModeMoviePlayback
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.setActive
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemAccessLogEvent
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemErrorLogEvent
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemStatus
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVPlayerItemStatusUnknown
import platform.AVFoundation.AVPlayerTimeControlStatus
import platform.AVFoundation.AVPlayerTimeControlStatusPaused
import platform.AVFoundation.AVPlayerTimeControlStatusPlaying
import platform.AVFoundation.AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.accessLog
import platform.AVFoundation.canPlayFastForward
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.errorLog
import platform.AVFoundation.isPlaybackBufferEmpty
import platform.AVFoundation.isPlaybackLikelyToKeepUp
import platform.AVFoundation.pause
import platform.AVFoundation.playImmediatelyAtRate
import platform.AVFoundation.rate
import platform.AVFoundation.reasonForWaitingToPlay
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVFoundation.setAutomaticallyWaitsToMinimizeStalling
import platform.AVFoundation.setDefaultRate
import platform.AVFoundation.setMuted
import platform.AVFoundation.setPreferredForwardBufferDuration
import platform.AVFoundation.setRate
import platform.AVFoundation.setVolume
import platform.AVFoundation.timeControlStatus
import platform.CoreMedia.CMTime
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSError
import platform.Foundation.NSNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSUnderlyingErrorKey
import platform.Foundation.NSURL
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackTuning
import team.bjtuss.bjtuselfservice.shared.logging.AppLog

/**
 * iOS 播放引擎：每路录像一个 `AVPlayer`（最多两路）。
 *
 * 分工与约束：
 * - 第 0 路是主时钟；0.5 秒周期观察回调读主路时间，从路偏差超过 0.3 秒且连续两拍才修正，
 *   修正后冷却 1 秒，避免两路互相追着 seek。
 * - 所有 `AVPlayer` 调用都在主线程（Compose 与周期观察回调都在主线程）；不跨线程共享状态。
 * - 音频会话只在整个引擎存活期间激活，`release()` 停播并交还音频；不留后台声音。
 * - 本类不依赖 Compose，视频画面由 [IosPlaybackLayersView] 读取 [activePlayers] 后挂到 layer 上。
 */
@OptIn(ExperimentalForeignApi::class)
internal class IosPlaybackEngine(
    private val streams: List<PlaybackStream>,
    private val resumeMillis: Int,
    private val onConfirmedPosition: (Int, Boolean) -> Unit,
) : PlaybackEngine {

    private class Slot(val player: AVPlayer, val item: AVPlayerItem)

    private val labels: List<String> = streams.map { it.kind.label }
    private var slots: List<Slot> = emptyList()
    private var listener: ((PlaybackEngineState) -> Unit)? = null
    private var snapshot = PlaybackEngineState(phase = PlaybackPhase.Loading, streamLabels = labels)
    private var phase = PlaybackPhase.Loading
    private var errorMessage: String? = null

    private var started = false
    private var released = false
    private var intentPlaying = false
    private var seeking = false
    private var normalRate = 1f
    private var audioIndex = 0
    private var layout = PLAYBACK_LAYOUT_ALL
    private var durationMillis = 0

    private var resumeApplied = false
    private var lastConfirmedMillis = resumeMillis.coerceAtLeast(0)
    private var seekGeneration = 0L
    private var seekTargetMillis = 0

    private val notificationObservers = mutableListOf<Any>()
    private var driftMismatches = 0
    private var lastCorrectionUptime = Double.NEGATIVE_INFINITY
    /** 最近一次改速前的播放位置与时间，用于识别改速后瞬间“跳到片尾”的假完播。 */
    private var lastRateChangeUptime = Double.NEGATIVE_INFINITY
    private var positionBeforeLastRateChangeMillis = 0
    private var rateAtLastChange = 1f
    private var seekGenerationAtRateChange = 0L

    /**
     * `addPeriodicTimeObserverForInterval` 只在播放时间轴推进/跳转时回调；
     * 未起播时它不触发，而 `resumeApplied` 又由 tick 里的 `applyResume()` 设置，
     * 于是「等 tick → 等起播」互相等待。这里改用与播放时间轴无关的主队列定时 tick。
     */
    private var tickGeneration = 0L
    private var waitingTicks = 0
    private var stalledTicks = 0
    private var lastWatchedPositionMillis = 0

    // 仅 Debug 诊断：证明/排除「周期观察器不触发 → 状态机永不推进」一类卡死。
    private var tickLogCounter = 0
    private var diagnosticsTicks = 0
    private var lastDiagnosticStatuses: List<AVPlayerItemStatus> = emptyList()
    private var lastDiagnosticTimeControls: List<AVPlayerTimeControlStatus> = emptyList()
    private var lastItemErrorDescriptions = List(2) { "" }
    private var lastPlayerErrorDescriptions = List(2) { "" }
    private val loggedErrorEvents = IntArray(2)
    private val loggedAccessEvents = IntArray(2)

    /** 画面层在渲染前读取；`start()` 之前为空，`release()` 之后也为空。 */
    internal val activePlayers: List<AVPlayer> get() = slots.map { it.player }

    internal val streamCount: Int get() = labels.size

    override fun observe(onState: (PlaybackEngineState) -> Unit) {
        listener = onState
        onState(snapshot)
    }

    /** 由 `LaunchedEffect` 触发一次：建立媒体与观察者，避免在组合过程中启动网络加载。 */
    internal fun start() {
        if (started || released) return
        started = true
        waitingTicks = 0
        stalledTicks = 0
        lastWatchedPositionMillis = 0
        ReplayDebug.log("engine.start streams=${streams.size} resumeMillis=$resumeMillis audioIndex=$audioIndex")
        streams.forEachIndexed { index, stream ->
            ReplayDebug.log(
                "engine.stream[$index] kind=${stream.kind} label=${stream.kind.label} " +
                    "rawUrl=${stream.hlsUrl} parseable=${NSURL.URLWithString(stream.hlsUrl) != null}",
            )
        }
        startDiagnostics()
        if (!createSlots()) return
        attachObservers()
        IosPlaybackEngineRegistry.attach(this)
        publish()
    }

    /** 按当前 `streams` 重建 AVPlayer；重试时会替换掉失败的 item（失败的 item 无法复活）。 */
    private fun createSlots(): Boolean {
        val created = mutableListOf<Slot>()
        streams.forEachIndexed { index, stream ->
            val url = NSURL.URLWithString(stream.hlsUrl)
            if (url == null) {
                ReplayDebug.log("slot[$index] NSURL parse failed rawUrl=${stream.hlsUrl}")
                fail("视频地址无效，请返回重试。")
                return false
            }
            val item = AVPlayerItem(asset = AVURLAsset(uRL = url, options = null))
            // 点播 HLS 不需要等缓冲攒够再播，首帧更快；缓冲判断仍以 bufferEmpty/likelyToKeepUp 为准。
            item.setPreferredForwardBufferDuration(5.0)
            val player = AVPlayer(playerItem = item)
            player.setAutomaticallyWaitsToMinimizeStalling(false)
            player.setVolume(1f)
            player.setMuted(index != audioIndex)
            ReplayDebug.log(
                "slot[$index] created url=${url.absoluteString} muted=${index != audioIndex} " +
                    "item=$item player=$player",
            )
            created += Slot(player, item)
        }
        if (created.isEmpty() || released) {
            created.forEach { detachSlot(it) }
            return false
        }
        slots = created
        return true
    }

    /** 出错后重试：换新 item，从当前上报位置重新开始，不再套用首帧续播。 */
    private fun reload(positionMillis: Int) {
        detachObservers()
        slots.forEach { detachSlot(it) }
        slots = emptyList()
        waitingTicks = 0
        stalledTicks = 0
        lastWatchedPositionMillis = positionMillis.coerceAtLeast(0)
        if (!createSlots()) return
        attachObservers()
        errorMessage = null
        phase = PlaybackPhase.Loading
        resumeApplied = true
        intentPlaying = true
        activateAudioSession()
        val target = if (durationMillis > 0) positionMillis.coerceIn(0, durationMillis) else positionMillis.coerceAtLeast(0)
        val generation = ++seekGeneration
        seeking = true
        seekTargetMillis = target
        val time = timeAt(target)
        slots.forEachIndexed { index, slot ->
            slot.player.seekToTime(time, ZERO_TIME, ZERO_TIME) { _ ->
                // finished=false 也必须清 seeking，否则 seek 失败会永久卡在缓冲/转圈。
                onSeekCompleted(index, generation, target)
            }
        }
        publish()
    }

    override fun play() {
        if (released) return
        if (phase == PlaybackPhase.Error) {
            intentPlaying = true
            reload(snapshot.positionMillis)
            return
        }
        // 播完后再次“播放”等同于重播：只有确实在片尾才回 0；中途的假 Ended 从当前位置继续。
        if (phase == PlaybackPhase.Ended) {
            val duration = durationMillis.takeIf { it > 0 } ?: mediaDurationMillis()
            val position = positionMillis()
            if (playbackReachedEnd(duration, position)) {
                ReplayDebug.log("play.restartFromStart pos=$position duration=$duration")
                seekTo(0)
            } else {
                ReplayDebug.log("play.falseEndedRecovered pos=$position duration=$duration")
                phase = PlaybackPhase.Buffering
            }
        }
        intentPlaying = true
        stalledTicks = 0
        lastWatchedPositionMillis = positionMillis()
        activateAudioSession()
        startPlaybackIfReady()
        publish()
    }

    override fun pause() {
        if (released) return
        intentPlaying = false
        stalledTicks = 0
        slots.forEach { it.player.pause() }
        confirmPosition(force = true)
        if (phase == PlaybackPhase.Playing || phase == PlaybackPhase.Buffering) phase = PlaybackPhase.Ready
        publish()
    }

    override fun seekTo(millis: Int) {
        if (released) return
        val upper = if (durationMillis > 0) durationMillis else millis.coerceAtLeast(0)
        val target = millis.coerceIn(0, upper)
        val generation = ++seekGeneration
        seeking = true
        seekTargetMillis = target
        driftMismatches = 0
        lastCorrectionUptime = NSProcessInfo.processInfo.systemUptime
        val time = timeAt(target)
        slots.forEachIndexed { index, slot ->
            slot.player.seekToTime(time, ZERO_TIME, ZERO_TIME) { _ ->
                // finished=false 也必须清 seeking，否则 seek 失败会永久卡在缓冲/转圈。
                onSeekCompleted(index, generation, target)
            }
        }
        if (slots.isEmpty()) seeking = false
        publish()
    }

    override fun setRate(rate: Float) {
        if (released || !rate.isFinite() || rate <= 0f) return
        positionBeforeLastRateChangeMillis = positionMillis()
        lastRateChangeUptime = NSProcessInfo.processInfo.systemUptime
        seekGenerationAtRateChange = seekGeneration
        val maxRate = maxSupportedRate()
        val applied = rate.coerceAtMost(maxRate)
        normalRate = applied
        rateAtLastChange = applied
        val wasPlaying = intentPlaying
        slots.forEach { slot ->
            // 暂停时写 rate 会直接开始播放，所以暂停只改 defaultRate，恢复播放时再用它起播。
            slot.player.setDefaultRate(applied)
            if (wasPlaying) slot.player.setRate(applied)
        }
        ReplayDebug.log(
            "rate.set requested=$rate applied=$applied max=$maxRate wasPlaying=$wasPlaying " +
                "pos=${positionMillis()} duration=$durationMillis " +
                "canFastForward=${slots.map { it.item.canPlayFastForward }} " +
                "statuses=${slots.map { ReplayDebug.itemStatus(it.item.status) }} " +
                "rates=${slots.map { it.player.rate }} tc=${slots.map { ReplayDebug.timeControl(it.player.timeControlStatus()) }}",
        )
        publish()
    }

    override fun selectAudio(index: Int) {
        if (released) return
        audioIndex = if (index in labels.indices) index else 0
        // 不选的那一路只静音，继续解码，切换回来不用重新缓冲，时间轴也不掉队。
        slots.forEachIndexed { slotIndex, slot -> slot.player.setMuted(slotIndex != audioIndex) }
        publish()
    }

    override fun selectLayout(layout: Int) {
        if (released) return
        val valid = layout == PLAYBACK_LAYOUT_ALL || layout in labels.indices
        this.layout = if (valid) layout else if (labels.size > 1) PLAYBACK_LAYOUT_ALL else 0
        publish()
    }

    override fun release() {
        if (released) return
        slots.forEach { it.player.pause() }
        confirmPosition(force = true)
        released = true
        intentPlaying = false
        seeking = false
        ReplayDebug.log("engine.release streams=${streams.size}")
        detachObservers()
        slots.forEach { detachSlot(it) }
        slots = emptyList()
        IosPlaybackEngineRegistry.detach(this)
        listener = null
        deactivateAudioSession()
    }

    private fun detachObservers() {
        stopTicking()
        val center = NSNotificationCenter.defaultCenter
        notificationObservers.forEach { center.removeObserver(it) }
        notificationObservers.clear()
    }

    private fun attachObservers() {
        val master = slots.firstOrNull() ?: return
        val center = NSNotificationCenter.defaultCenter
        notificationObservers += center.addObserverForName(
            AVPlayerItemDidPlayToEndTimeNotification,
            master.item,
            NSOperationQueue.mainQueue,
        ) { notification -> onEnded(notification) }
        notificationObservers += center.addObserverForName(
            AVPlayerItemFailedToPlayToEndTimeNotification,
            master.item,
            NSOperationQueue.mainQueue,
        ) { notification -> onFailedToPlayToEnd(notification) }
        startTicking()
        ReplayDebug.log(
            "observers.attached slots=${slots.size} tickMillis=${TICK_INTERVAL_NANOS / 1_000_000} " +
                "notificationQueue=main",
        )
    }

    /** 启动与播放时间轴解耦的主队列 tick；`release()` / 重建 item 时停掉旧循环。 */
    private fun startTicking() {
        if (released) return
        val generation = ++tickGeneration
        scheduleTick(generation)
    }

    private fun scheduleTick(generation: Long) {
        if (released || generation != tickGeneration) return
        dispatch_after(
            dispatch_time(DISPATCH_TIME_NOW, TICK_INTERVAL_NANOS),
            dispatch_get_main_queue(),
        ) {
            if (released || generation != tickGeneration) return@dispatch_after
            onTick()
            scheduleTick(generation)
        }
    }

    private fun stopTicking() {
        tickGeneration++
    }

    private fun onTick() {
        if (released) return
        if (phase == PlaybackPhase.Error) return
        val master = slots.firstOrNull() ?: return
        tickLogCounter++
        if (tickLogCounter <= 10 || tickLogCounter % 10 == 0) {
            ReplayDebug.log(
                "tick.fired #$tickLogCounter phase=$phase intent=$intentPlaying seeking=$seeking " +
                    "resumeApplied=$resumeApplied maxRate=${maxSupportedRate()} " +
                    "statuses=${slots.map { ReplayDebug.itemStatus(it.item.status) }} " +
                    "tc=${ReplayDebug.timeControl(master.player.timeControlStatus())} " +
                    "pos=${positionMillis()}",
            )
        }
        if (slots.any { it.item.status == AVPlayerItemStatusFailed }) {
            fail("画面加载失败，请返回重试。")
            return
        }
        val ready = slots.all { it.item.status == AVPlayerItemStatusReadyToPlay }
        if (ready) {
            waitingTicks = 0
        } else {
            waitingTicks++
            // 永不 ready（坏流、被拦截、服务器挂起）时不能无限转圈。
            if (waitingTicks >= LOAD_TIMEOUT_TICKS) {
                fail("视频加载超时，请检查网络后重试。")
                return
            }
        }
        if (!resumeApplied) {
            if (!ready) {
                phase = PlaybackPhase.Loading
                publish()
                return
            }
            applyResume()
        }
        val mediaDuration = mediaDurationMillis()
        if (mediaDuration > 0) durationMillis = mediaDuration

        if (intentPlaying && !seeking) startPlaybackIfReady()

        if (intentPlaying) {
            syncFollower()
            val status = master.player.timeControlStatus()
            phase = when {
                slots.any { it.item.isPlaybackBufferEmpty() } ||
                    status == AVPlayerTimeControlStatusPlaying && !master.item.isPlaybackLikelyToKeepUp() ->
                    PlaybackPhase.Buffering
                status == AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate -> PlaybackPhase.Buffering
                status == AVPlayerTimeControlStatusPlaying -> PlaybackPhase.Playing
                else -> PlaybackPhase.Buffering
            }
            updateStallWatchdog()
            if (phase == PlaybackPhase.Error) return
        } else if (ready && phase != PlaybackPhase.Ended) {
            phase = PlaybackPhase.Ready
        }
        confirmPosition()
        publish()
    }

    /** 起播后长时间位置不前进（流挂起或网络断开）时给出错误，而不是一直缓冲。 */
    private fun updateStallWatchdog() {
        if (!intentPlaying) {
            stalledTicks = 0
            return
        }
        if (seeking) {
            stalledTicks = 0
            lastWatchedPositionMillis = seekTargetMillis
            return
        }
        val position = positionMillis()
        if (abs(position - lastWatchedPositionMillis) >= PROGRESS_EPSILON_MILLIS) {
            lastWatchedPositionMillis = position
            stalledTicks = 0
            return
        }
        stalledTicks++
        if (stalledTicks >= STALL_TIMEOUT_TICKS) {
            fail("播放长时间没有进度，请检查网络后重试。")
        }
    }

    private fun startPlaybackIfReady() {
        if (released || !intentPlaying || seeking || !resumeApplied) return
        if (slots.isEmpty() || slots.any { it.item.status != AVPlayerItemStatusReadyToPlay }) return
        if (phase == PlaybackPhase.Ended) return
        val maxRate = maxSupportedRate()
        if (normalRate > maxRate) {
            ReplayDebug.log("rate.clampForStart requested=$normalRate applied=$maxRate")
            normalRate = maxRate
            rateAtLastChange = maxRate
            positionBeforeLastRateChangeMillis = positionMillis()
            lastRateChangeUptime = NSProcessInfo.processInfo.systemUptime
            seekGenerationAtRateChange = seekGeneration
        }
        slots.forEach { slot ->
            // 只在真正暂停时起播；缓冲等待（waiting）中重复调用会打乱 AVPlayer 自己的填缓冲节奏。
            if (slot.player.timeControlStatus() == AVPlayerTimeControlStatusPaused) {
                slot.player.setDefaultRate(normalRate)
                slot.player.playImmediatelyAtRate(normalRate)
            }
        }
    }

    private fun applyResume() {
        resumeApplied = true
        if (resumeMillis <= 0) return
        lastConfirmedMillis = resumeMillis
        if (durationMillis > 0) seekTargetMillis = resumeMillis.coerceAtMost(durationMillis)
        val time = timeAt(resumeMillis)
        slots.forEach { it.player.seekToTime(time, ZERO_TIME, ZERO_TIME) }
        seekTargetMillis = resumeMillis
        // 续播本身把主轨跳到 resumeMillis；把它作为新的“改速前位置”基准，避免假完播回退到片头。
        positionBeforeLastRateChangeMillis = resumeMillis
        rateAtLastChange = normalRate
        lastRateChangeUptime = NSProcessInfo.processInfo.systemUptime
        seekGenerationAtRateChange = seekGeneration
    }

    private fun onSeekCompleted(index: Int, generation: Long, target: Int) {
        if (released || generation != seekGeneration) return
        if (index != 0) return
        seeking = false
        seekTargetMillis = target
        stalledTicks = 0
        lastWatchedPositionMillis = target
        if (slots.size > 1) {
            // 同步 seek 的落点受关键帧影响，主路落定后再按实际位置校准从路一次。
            val actual = slots[0].player.currentTime().millisOrZero()
            val time = timeAt(actual)
            slots[1].player.seekToTime(time, ZERO_TIME, ZERO_TIME)
            lastCorrectionUptime = NSProcessInfo.processInfo.systemUptime
            driftMismatches = 0
        }
        // 先离开 Ended/Error 再起播，否则重播会被 startPlaybackIfReady 的 Ended 保护拦下。
        phase = if (intentPlaying) PlaybackPhase.Playing else PlaybackPhase.Ready
        if (intentPlaying) startPlaybackIfReady()
        publish()
    }

    private fun syncFollower() {
        if (slots.size < 2) return
        val masterMillis = slots[0].player.currentTime().millisOrZero()
        val followerMillis = slots[1].player.currentTime().millisOrZero()
        val drift = masterMillis - followerMillis
        if (abs(drift) <= DRIFT_TOLERANCE_MILLIS) {
            driftMismatches = 0
            return
        }
        driftMismatches++
        if (driftMismatches < DRIFT_STRIKES) return
        val now = NSProcessInfo.processInfo.systemUptime
        if (now - lastCorrectionUptime < DRIFT_COOLDOWN_SECONDS) return
        driftMismatches = 0
        lastCorrectionUptime = now
        slots[1].player.seekToTime(timeAt(masterMillis), ZERO_TIME, ZERO_TIME)
    }

    private fun confirmPosition(force: Boolean = false) {
        if (!resumeApplied || seeking || phase == PlaybackPhase.Error || phase == PlaybackPhase.Ended) return
        val position = positionMillis()
        if (position <= 0) return
        if (!force && abs(position - lastConfirmedMillis) < PlaybackTuning.resumeInterval) return
        lastConfirmedMillis = position
        onConfirmedPosition(position, force)
    }

    private fun onEnded(notification: NSNotification?) {
        if (released) return
        val master = slots.firstOrNull() ?: return
        val eventItem = notification?.`object` as? AVPlayerItem
        val matchesMaster = eventItem != null && eventItem.isEqual(master.item)
        val position = master.player.currentTime().millisOrNull() ?: -1
        // 完播以主轨自身时长为准；durationMillis 是双路最短时长，只用于进度条与 seek 上界。
        val duration = master.item.duration.millisOrNull()?.takeIf { it > 0 } ?: durationMillis
        val nearEnd = playbackReachedEnd(duration, position)
        ReplayDebug.log(
            "ended.received match=$matchesMaster intent=$intentPlaying seeking=$seeking " +
                "phase=$phase pos=$position duration=$duration nearEnd=$nearEnd " +
                "rates=${slots.map { it.player.rate }} tc=${slots.map { ReplayDebug.timeControl(it.player.timeControlStatus()) }} " +
                "statuses=${slots.map { ReplayDebug.itemStatus(it.item.status) }} " +
                "canFastForward=${slots.map { it.item.canPlayFastForward }} " +
                "masterReason=${master.player.reasonForWaitingToPlay ?: "none"}",
        )
        if (!matchesMaster) {
            ReplayDebug.log("ended.ignored reason=notification-item-mismatch")
            return
        }
        if (phase == PlaybackPhase.Ended) return
        if (!intentPlaying || seeking) {
            ReplayDebug.log("ended.ignored reason=intent=$intentPlaying seeking=$seeking")
            return
        }
        if (!nearEnd &&
            master.player.timeControlStatus() == AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
        ) {
            ReplayDebug.log("ended.ignored reason=waiting-to-play")
            startPlaybackIfReady()
            return
        }
        if (!nearEnd) {
            // AVPlayer/HLS 在改速或缓冲时可能误发完播通知；中途绝不进 Ended，下一次 tick 会继续起播。
            ReplayDebug.log("ended.ignored reason=not-near-end remaining=${duration - position}")
            startPlaybackIfReady()
            return
        }
        val sinceRateChange = NSProcessInfo.processInfo.systemUptime - lastRateChangeUptime
        val remainingBeforeRateChange = duration - positionBeforeLastRateChangeMillis
        val advancedSinceRateChange = position - positionBeforeLastRateChangeMillis
        val maxAdvancedSinceRateChange =
            sinceRateChange.coerceAtLeast(0.0) * (rateAtLastChange + 0.25) * 1000.0 + 2_000.0
        val recentRateJump = seekGeneration == seekGenerationAtRateChange &&
            sinceRateChange in 0.0..RATE_CHANGE_END_GUARD_SECONDS &&
            remainingBeforeRateChange > RATE_CHANGE_END_MIN_REMAINING_MILLIS
        // 没有 seek 却比 3× 上限还快地从改速前位置冲到片尾，只可能是 AVPlayer 跳到片尾的假完播。
        val impossibleAdvance = seekGeneration == seekGenerationAtRateChange &&
            sinceRateChange >= 0.0 &&
            advancedSinceRateChange > maxAdvancedSinceRateChange
        if (recentRateJump || impossibleAdvance) {
            val rollback = positionBeforeLastRateChangeMillis.coerceIn(0, (duration - 1_000).coerceAtLeast(0))
            ReplayDebug.log(
                "ended.ignored reason=rate-change-jump recent=$recentRateJump impossible=$impossibleAdvance " +
                    "since=${sinceRateChange}s advanced=$advancedSinceRateChange " +
                    "maxAdvanced=${maxAdvancedSinceRateChange.roundToInt()} remainingBefore=$remainingBeforeRateChange " +
                    "rollback=$rollback",
            )
            seekTo(rollback)
            positionBeforeLastRateChangeMillis = rollback
            rateAtLastChange = normalRate
            lastRateChangeUptime = NSProcessInfo.processInfo.systemUptime
            seekGenerationAtRateChange = seekGeneration
            return
        }
        intentPlaying = false
        seeking = false
        stalledTicks = 0
        slots.forEach { it.player.pause() }
        phase = PlaybackPhase.Ended
        lastConfirmedMillis = 0
        onConfirmedPosition(0, true)
        ReplayDebug.log("ended.confirmed pos=$position duration=$duration")
        publish()
    }

    private fun onFailedToPlayToEnd(notification: NSNotification?) {
        if (released) return
        val master = slots.firstOrNull() ?: return
        val eventItem = notification?.`object` as? AVPlayerItem
        val matchesMaster = eventItem != null && eventItem.isEqual(master.item)
        ReplayDebug.log(
            "failedToPlayToEnd.received match=$matchesMaster phase=$phase " +
                "pos=${positionMillis()} duration=$durationMillis " +
                "itemError=${ReplayDebug.error(master.item.error)} playerError=${ReplayDebug.error(master.player.error)}",
        )
        if (!matchesMaster) {
            ReplayDebug.log("failedToPlayToEnd.ignored reason=notification-item-mismatch")
            return
        }
        fail("播放中断，请重试。")
    }

    private fun fail(message: String) {
        if (released) return
        ReplayDebug.log(
            "engine.fail message=$message phase=$phase slots=${slots.size} " +
                "statuses=${slots.map { ReplayDebug.itemStatus(it.item.status) }} " +
                "itemErrors=${slots.map { ReplayDebug.error(it.item.error) }} " +
                "playerErrors=${slots.map { ReplayDebug.error(it.player.error) }}",
        )
        stopTicking()
        intentPlaying = false
        seeking = false
        stalledTicks = 0
        errorMessage = message
        phase = PlaybackPhase.Error
        slots.forEach { it.player.pause() }
        publish()
    }

    private fun publish() {
        val current = snapshot.copy(
            phase = phase,
            positionMillis = positionMillis(),
            durationMillis = durationMillis,
            rate = normalRate,
            maxRate = maxSupportedRate(),
            audioIndex = audioIndex,
            layout = layout,
            streamLabels = labels,
            errorMessage = errorMessage.takeIf { phase == PlaybackPhase.Error },
        )
        snapshot = current
        listener?.invoke(current)
    }

    private fun positionMillis(): Int {
        if (seeking) return seekTargetMillis.coerceAtLeast(0)
        val actual = slots.firstOrNull()?.player?.currentTime()?.millisOrNull() ?: return snapshot.positionMillis
        val upper = if (durationMillis > 0) durationMillis else actual
        return actual.coerceIn(0, upper)
    }

    private fun mediaDurationMillis(): Int {
        var shortest = 0
        slots.forEach { slot ->
            if (slot.item.status != AVPlayerItemStatusReadyToPlay) return@forEach
            val millis = slot.item.duration.millisOrNull() ?: return@forEach
            if (millis <= 0) return@forEach
            shortest = if (shortest == 0) millis else minOf(shortest, millis)
        }
        return shortest
    }

    /**
     * `AVPlayerItem.canPlayFastForward` 只表示 >2× 的能力；1–2× 在 readyToPlay 后始终可播。
     * 学校 HLS 没有 I-frame-only 变体时该值为 false，此时 3× 会触发系统异常/假完播，
     * 统一钳到 2×，并把 2× 作为前端可选的最高档。
     */
    private fun maxSupportedRate(): Float {
        val ready = slots.filter { it.item.status == AVPlayerItemStatusReadyToPlay }
        if (ready.isEmpty()) return MAX_PLAYBACK_RATE
        return if (ready.all { it.item.canPlayFastForward }) MAX_PLAYBACK_RATE else SAFE_HLS_FAST_FORWARD_RATE
    }

    private fun startDiagnostics() {
        if (!AppLog.enabled) return
        ReplayDebug.log(
            "diagnostics.start intervalSeconds=$DIAGNOSTICS_INTERVAL_SECONDS maxTicks=$DIAGNOSTICS_MAX_TICKS",
        )
        scheduleDiagnosticsTick()
    }

    /** 与播放时间轴无关的主队列轮询，只读状态并打日志，不参与状态机。 */
    private fun scheduleDiagnosticsTick() {
        if (released) return
        dispatch_after(
            dispatch_time(DISPATCH_TIME_NOW, DIAGNOSTICS_INTERVAL_NANOS),
            dispatch_get_main_queue(),
        ) { diagnosticsTick() }
    }

    private fun diagnosticsTick() {
        if (released) return
        diagnosticsTicks++
        val tick = diagnosticsTicks
        val master = slots.firstOrNull()
        val statuses = slots.map { it.item.status }
        val timeControls = slots.map { it.player.timeControlStatus() }
        ReplayDebug.log(
            "diag[$tick] phase=$phase intent=$intentPlaying seeking=$seeking resumeApplied=$resumeApplied " +
                "slots=${slots.size} pos=${positionMillis()} duration=$durationMillis maxRate=${maxSupportedRate()} " +
                "masterReason=${master?.player?.reasonForWaitingToPlay ?: "none"}",
        )
        slots.forEachIndexed { index, slot ->
            val itemError = ReplayDebug.error(slot.item.error)
            val playerError = ReplayDebug.error(slot.player.error)
            ReplayDebug.log(
                "diag[$tick] slot[$index] status=${ReplayDebug.itemStatus(slot.item.status)} " +
                    "tc=${ReplayDebug.timeControl(slot.player.timeControlStatus())} " +
                    "bufferEmpty=${slot.item.isPlaybackBufferEmpty()} " +
                    "likelyKeepUp=${slot.item.isPlaybackLikelyToKeepUp()} " +
                    "itemError=$itemError playerError=$playerError",
            )
            if (itemError != lastItemErrorDescriptions[index]) {
                lastItemErrorDescriptions = lastItemErrorDescriptions.toMutableList().also { it[index] = itemError }
                ReplayDebug.log("diag[$tick] slot[$index] item.error.changed -> $itemError")
            }
            if (playerError != lastPlayerErrorDescriptions[index]) {
                lastPlayerErrorDescriptions = lastPlayerErrorDescriptions.toMutableList().also { it[index] = playerError }
                ReplayDebug.log("diag[$tick] slot[$index] player.error.changed -> $playerError")
            }
            logErrorLogEvents(tick, index, slot.item)
            logAccessLogEvents(tick, index, slot.item)
        }
        if (statuses != lastDiagnosticStatuses) {
            lastDiagnosticStatuses = statuses
            ReplayDebug.log("diag[$tick] item.status.changed -> ${statuses.map(ReplayDebug::itemStatus)}")
        }
        if (timeControls != lastDiagnosticTimeControls) {
            lastDiagnosticTimeControls = timeControls
            ReplayDebug.log("diag[$tick] timeControlStatus.changed -> ${timeControls.map(ReplayDebug::timeControl)}")
        }
        if (tick < DIAGNOSTICS_MAX_TICKS) {
            scheduleDiagnosticsTick()
        } else {
            ReplayDebug.log("diagnostics.stop ticks=$tick")
        }
    }

    private fun logErrorLogEvents(tick: Int, index: Int, item: AVPlayerItem) {
        val events = item.errorLog()?.events ?: return
        if (events.size <= loggedErrorEvents[index]) return
        for (eventIndex in loggedErrorEvents[index] until events.size) {
            when (val event = events[eventIndex]) {
                is AVPlayerItemErrorLogEvent -> ReplayDebug.log(
                    "diag[$tick] errorLog[$index][$eventIndex] uri=${event.URI} " +
                        "server=${event.serverAddress} httpStatus=${event.errorStatusCode} " +
                        "domain=${event.errorDomain} comment=${event.errorComment}",
                )
                else -> ReplayDebug.log("diag[$tick] errorLog[$index][$eventIndex] event=$event")
            }
        }
        loggedErrorEvents[index] = events.size
    }

    private fun logAccessLogEvents(tick: Int, index: Int, item: AVPlayerItem) {
        val events = item.accessLog()?.events ?: return
        if (events.size <= loggedAccessEvents[index]) return
        for (eventIndex in loggedAccessEvents[index] until events.size) {
            when (val event = events[eventIndex]) {
                is AVPlayerItemAccessLogEvent -> ReplayDebug.log(
                    "diag[$tick] accessLog[$index][$eventIndex] uri=${event.URI} " +
                        "server=${event.serverAddress} requests=${event.numberOfMediaRequests} " +
                        "stalls=${event.numberOfStalls} observedBitrate=${event.observedBitrate} " +
                        "indicatedBitrate=${event.indicatedBitrate} startupTime=${event.startupTime} " +
                        "durationWatched=${event.durationWatched}",
                )
                else -> ReplayDebug.log("diag[$tick] accessLog[$index][$eventIndex] event=$event")
            }
        }
        loggedAccessEvents[index] = events.size
    }

    private fun activateAudioSession() {
        val result = runCatching {
            AVAudioSession.sharedInstance().apply {
                val categoryApplied = setCategory(
                    AVAudioSessionCategoryPlayback,
                    mode = AVAudioSessionModeMoviePlayback,
                    options = 0uL,
                    error = null,
                )
                val activated = setActive(true, error = null)
                categoryApplied to activated
            }
        }
        ReplayDebug.log("audio.activate result=${result.getOrNull()} failure=${result.exceptionOrNull()}")
    }

    private fun deactivateAudioSession() {
        val result = runCatching {
            AVAudioSession.sharedInstance().setActive(
                false,
                withOptions = AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation,
                error = null,
            )
        }
        ReplayDebug.log("audio.deactivate result=${result.getOrNull()} failure=${result.exceptionOrNull()}")
    }

    private fun detachSlot(slot: Slot) {
        slot.player.pause()
        slot.player.replaceCurrentItemWithPlayerItem(null)
    }

    private fun timeAt(millis: Int) = CMTimeMakeWithSeconds(millis.coerceAtLeast(0) / 1000.0, 1000)

    private companion object {
        const val TICK_INTERVAL_NANOS = 500_000_000L
        /** 40 × 0.5s：20 秒仍无一路 ready 就报错，避免无限转圈。 */
        const val LOAD_TIMEOUT_TICKS = 40
        /** 60 × 0.5s：起播/缓冲中位置 30 秒不前进视为流挂起。 */
        const val STALL_TIMEOUT_TICKS = 60
        const val PROGRESS_EPSILON_MILLIS = 100
        const val DRIFT_TOLERANCE_MILLIS = 300
        const val DRIFT_STRIKES = 2
        const val DRIFT_COOLDOWN_SECONDS = 1.0
        /** 改速后这段时间内不可能从中途正常播到片尾；配合下面的剩余时长阈值识别跳尾假完播。 */
        const val RATE_CHANGE_END_GUARD_SECONDS = 5.0
        const val RATE_CHANGE_END_MIN_REMAINING_MILLIS = 20_000
        const val DIAGNOSTICS_INTERVAL_SECONDS = 1.0
        const val DIAGNOSTICS_INTERVAL_NANOS = 1_000_000_000L
        const val DIAGNOSTICS_MAX_TICKS = 180
        val ZERO_TIME: CValue<CMTime> = CMTimeMake(0, 1)
    }
}

/** Debug 诊断日志；`AppLog` 在 Release 默认关闭，不会留下播放地址与错误细节。 */
private object ReplayDebug {
    private const val TAG = "ReplayDebug"

    fun log(message: String) {
        if (!AppLog.enabled) return
        // 只用 println：Kotlin/Native 把 Kotlin String 传给 ObjC 变参 NSLog("%@") 会 SIGTRAP。
        AppLog.d(TAG, message)
    }

    fun itemStatus(status: AVPlayerItemStatus): String = when (status) {
        AVPlayerItemStatusUnknown -> "unknown(0)"
        AVPlayerItemStatusReadyToPlay -> "readyToPlay(1)"
        AVPlayerItemStatusFailed -> "failed(2)"
        else -> "unknownStatus($status)"
    }

    fun timeControl(status: AVPlayerTimeControlStatus): String = when (status) {
        AVPlayerTimeControlStatusPaused -> "paused(0)"
        AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate -> "waiting(1)"
        AVPlayerTimeControlStatusPlaying -> "playing(2)"
        else -> "unknownTimeControl($status)"
    }

    fun error(error: NSError?): String {
        if (error == null) return "none"
        val text = StringBuilder()
        appendError(text, error, 0)
        return text.toString()
    }

    private fun appendError(text: StringBuilder, error: NSError, depth: Int) {
        if (text.isNotEmpty()) text.append(" <- ")
        text.append("domain=${error.domain} code=${error.code} desc=${error.localizedDescription}")
        if (depth >= 2) return
        val underlying = error.userInfo?.get(NSUnderlyingErrorKey) as? NSError ?: return
        appendError(text, underlying, depth + 1)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun CValue<CMTime>.millisOrNull(): Int? {
    val seconds = CMTimeGetSeconds(this)
    if (!seconds.isFinite() || seconds < 0.0) return null
    return (seconds * 1000.0).roundToInt()
}

@OptIn(ExperimentalForeignApi::class)
private fun CValue<CMTime>.millisOrZero(): Int = millisOrNull() ?: 0

/**
 * 画面层按契约拿不到引擎实例（`PlaybackVideoSurface(controller, modifier)` 只收控制器），
 * 因此引擎在 `start()` 时把自己登记进来，画面层订阅这个槽位。播放页同一时刻只有一个引擎。
 */
internal object IosPlaybackEngineRegistry {
    private val activeEngine = MutableStateFlow<IosPlaybackEngine?>(null)
    val active: StateFlow<IosPlaybackEngine?> = activeEngine.asStateFlow()

    fun attach(engine: IosPlaybackEngine) {
        activeEngine.value = engine
    }

    fun detach(engine: IosPlaybackEngine) {
        if (activeEngine.value === engine) activeEngine.value = null
    }
}
