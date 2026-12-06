package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.SystemClock
import android.view.Surface
import android.view.TextureView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackTuning

/**
 * Android 播放引擎（Wave 6）：每路画面一个系统 `MediaPlayer` + 一个 `TextureView` 的 `Surface`。
 *
 * 为什么不用 ExoPlayer / WebView：学校每节课是两路独立的 HLS，网页播放器只是把两个
 * `<video>` 并排；`MediaPlayer` 已经能解 HLS，本地零依赖，也支持 `PlaybackParams` 倍速。
 * 双路以第一路为主时钟：只对第二路做漂移修正，避免两路互相拉。
 *
 * 线程约定：[PlaybackEngine] 的所有方法都在主线程调用，`MediaPlayer` 的回调也回主线程
 * （`MediaPlayer` 用创建线程的 Looper 回调），所以内部状态不需要额外加锁。
 */
internal class AndroidPlaybackEngine(
    streams: List<Pair<String, String>>,
    private val resumeMillis: Int,
    private val onConfirmedPosition: (Int) -> Unit,
) : PlaybackEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val tracks: List<AndroidPlaybackTrack> = streams.mapIndexed { index, (label, url) ->
        AndroidPlaybackTrack(index, label, url, onChange = ::onTrackChanged)
    }
    private var listener: ((PlaybackEngineState) -> Unit)? = null

    private var wantPlaying = false
    private var released = false
    private var positionMillis = 0
    private var durationMillis = 0
    private var rate = 1f
    private var audioIndex = 0
    private var layout = PLAYBACK_LAYOUT_ALL
    private var errorMessage: String? = null
    private var seekInFlight = false
    private var lastSeekAt = Long.MIN_VALUE
    private var lastConfirmed = -1
    private var pendingResume = resumeMillis.coerceAtLeast(0)
    private var resumeApplied = pendingResume == 0
    private var driftSamples = 0
    private var lastRepairAt = 0L

    private val master: AndroidPlaybackTrack? get() = tracks.firstOrNull()
    private val follower: AndroidPlaybackTrack? get() = tracks.getOrNull(1)

    init {
        if (tracks.isNotEmpty()) {
            scope.launch {
                while (isActive) {
                    delay(TICK_INTERVAL_MILLIS)
                    tick()
                }
            }
        }
    }

    override fun observe(onState: (PlaybackEngineState) -> Unit) {
        listener = onState
        onState(snapshot())
    }

    override fun play() {
        if (released) return
        wantPlaying = true
        applyPlaying()
        publish()
    }

    override fun pause() {
        if (released) return
        wantPlaying = false
        applyPlaying()
        confirmPosition(force = true)
        publish()
    }

    override fun seekTo(millis: Int) {
        if (released || tracks.isEmpty()) return
        val target = if (durationMillis > 0) millis.coerceIn(0, durationMillis) else millis.coerceAtLeast(0)
        val resumeAfter = wantPlaying
        seekInFlight = true
        lastSeekAt = SystemClock.uptimeMillis()
        wantPlaying = false
        applyPlaying()
        scope.launch {
            val primary = master?.seekAndWait(target) ?: false
            if (primary) {
                val second = follower
                if (second != null) second.seekAndWait(target.coerceAtMost(second.mediaDuration.coerceAtLeast(0)))
            }
            if (released) return@launch
            if (primary) positionMillis = target
            seekInFlight = false
            wantPlaying = resumeAfter && primary
            resumeApplied = true
            applyPlaying()
            publish()
        }
    }

    override fun setRate(rate: Float) {
        if (released) return
        val prepared = tracks.filter { it.prepared }
        if (prepared.isEmpty()) {
            this.rate = rate
            return
        }
        val accepted = prepared.all { it.rate(rate) }
        this.rate = if (accepted) rate else this.rate
        errorMessage = if (accepted) null else "当前设备无法应用所选倍速，已保持 ${playbackRateLabelFor(this.rate)}。"
        publish()
    }

    override fun selectAudio(index: Int) {
        if (released) return
        audioIndex = index.coerceIn(0, tracks.lastIndex.coerceAtLeast(0))
        tracks.forEach { it.volume(if (it.index == audioIndex) 1f else 0f) }
        publish()
    }

    override fun selectLayout(layout: Int) {
        if (released) return
        this.layout = layout
        publish()
    }

    /** Activity 暂停/停止、退出播放页时统一走这里：先保存位置，再释放解码器与 Surface。 */
    fun releaseAndSave() {
        confirmPosition(force = true)
        release()
    }

    override fun release() {
        if (released) return
        released = true
        listener = null
        scope.cancel()
        tracks.forEach { it.release() }
        AndroidPlaybackRegistry.unregister(this)
    }

    // region 画面绑定

    internal fun attach(index: Int, view: TextureView, texture: SurfaceTexture) {
        if (released) return
        tracks.getOrNull(index)?.attach(view, texture)
    }

    internal fun detach(index: Int, view: TextureView) {
        tracks.getOrNull(index)?.detach(view)
    }

    // endregion

    private fun onTrackChanged() {
        if (released) return
        applyPlaying()
        publish()
    }

    private fun applyPlaying() {
        tracks.forEach { track ->
            track.play(wantPlaying && !seekInFlight)
        }
        if (wantPlaying) {
            // 暂停/跳转都会让 MediaPlayer 记住上次的 playbackParams，这里只补一次首播倍速。
            val target = rate
            if (target != 1f) tracks.filter { it.prepared && it.appliedRate != target }.forEach { it.rate(target) }
        }
    }

    private fun tick() {
        if (released) return
        val master = master
        if (master != null && master.prepared) {
            if (!seekInFlight) positionMillis = if (master.completed) master.mediaDuration else master.position
        }
        val prepared = tracks.filter { it.prepared }
        if (prepared.isNotEmpty()) {
            // 双路可跳转时长取较短的一路，避免一路先结束后拖动越界。
            durationMillis = prepared.minOf { it.mediaDuration.coerceAtLeast(0) }
        }
        if (master != null && master.completed && wantPlaying) {
            wantPlaying = false
            applyPlaying()
            positionMillis = master.mediaDuration
        }
        maybeApplyResume()
        confirmPosition(force = false)
        repairDrift()
        publish()
    }

    private fun maybeApplyResume() {
        if (resumeApplied || pendingResume <= 0) return
        if (tracks.any { !it.prepared }) return
        val target = pendingResume
        pendingResume = 0
        resumeApplied = true
        seekTo(target)
    }

    private fun repairDrift() {
        val master = master ?: return
        val follower = follower ?: return
        if (!wantPlaying || seekInFlight || !master.isPlaying || !follower.canAlign) {
            driftSamples = 0
            return
        }
        if (abs(follower.position - positionMillis) <= PlaybackTuning.androidDrift) {
            driftSamples = 0
            return
        }
        val now = SystemClock.uptimeMillis()
        if (++driftSamples < 2 || now - lastRepairAt < PlaybackTuning.driftCooldown) return
        driftSamples = 0
        lastRepairAt = now
        follower.beginSeek(positionMillis)
    }

    /**
     * 续播位置只在“确认过的播放位置”变化 ≥ 2 秒时回调；跳转、未就绪和刚跳完的瞬间都不写，
     * 播完回 0（清除续播点）。移动进度条时引擎仍在正常播放，位置本身就是准的，不需要另设判断。
     */
    private fun confirmPosition(force: Boolean) {
        if (!resumeApplied) return
        if (seekInFlight || SystemClock.uptimeMillis() - lastSeekAt < SEEK_GRACE_MILLIS) return
        val actual = if (master?.completed == true) 0 else positionMillis
        if (actual == lastConfirmed) return
        val changed = lastConfirmed < 0 || abs(actual - lastConfirmed) >= PlaybackTuning.resumeInterval
        if (!force && !changed && actual != 0) return
        lastConfirmed = actual
        onConfirmedPosition(actual)
    }

    private fun snapshot() = PlaybackEngineState(
        phase = phase(),
        positionMillis = positionMillis.coerceAtLeast(0),
        durationMillis = durationMillis.coerceAtLeast(0),
        rate = rate,
        audioIndex = audioIndex,
        layout = layout,
        streamLabels = tracks.map { it.label },
        errorMessage = errorMessage ?: tracks.firstNotNullOfOrNull { it.error },
    )

    private fun phase(): PlaybackPhase = when {
        tracks.isEmpty() -> PlaybackPhase.Idle
        // 只有主路失败或所有路都失败才整页报错：从路（课件/教室）偶发失败时仍能看另一路，
        // 错误文案由 [snapshot] 带出，不把整页变成错误页。
        errorMessage != null || master?.error != null || (tracks.isNotEmpty() && tracks.all { it.error != null }) -> PlaybackPhase.Error
        tracks.any { !it.prepared } -> PlaybackPhase.Loading
        master?.completed == true -> PlaybackPhase.Ended
        wantPlaying -> if (tracks.any { it.buffering }) PlaybackPhase.Buffering else PlaybackPhase.Playing
        else -> PlaybackPhase.Ready
    }

    private fun publish() {
        if (released) return
        listener?.invoke(snapshot())
    }

    private companion object {
        const val TICK_INTERVAL_MILLIS = 400L
        /** 跳转完成后的一小段时间里不写续播位置，避免媒体回调的旧位置盖掉目标位置。 */
        const val SEEK_GRACE_MILLIS = 1_000L
    }
}

/** 单路画面：一个 `MediaPlayer` 绑定一个 `TextureView` 提供的 `Surface`。 */
internal class AndroidPlaybackTrack(
    val index: Int,
    val label: String,
    private val url: String,
    private val onChange: () -> Unit,
) {
    var prepared = false
        private set
    var mediaDuration = 0
        private set
    var appliedRate = 1f
        private set
    var buffering = false
        private set
    var completed = false
        private set
    var error: String? = null
        private set

    private var media: MediaPlayer? = null
    private var surface: Surface? = null
    private var view: TextureView? = null
    private var sourceWidth = 0
    private var sourceHeight = 0
    private var surfaceReadyAt = 0L
    private var wantPlaying = false
    private var released = false
    private var pendingSeek: CompletableDeferred<Boolean>? = null

    val position: Int
        get() = if (prepared) runCatching { media?.currentPosition ?: 0 }.getOrDefault(0) else 0
    val isPlaying: Boolean
        get() = prepared && runCatching { media?.isPlaying == true }.getOrDefault(false)
    val canAlign: Boolean
        get() = prepared && !buffering && pendingSeek == null && surface != null &&
            SystemClock.uptimeMillis() >= surfaceReadyAt

    fun attach(target: TextureView, texture: SurfaceTexture) {
        if (released) return
        view = target
        val previous = surface
        surface = Surface(texture)
        surfaceReadyAt = SystemClock.uptimeMillis() + PlaybackTuning.driftCooldown
        if (media == null) createMedia() else media?.setSurface(surface)
        previous?.release()
        fit(target.width, target.height)
        if (prepared && wantPlaying) runCatching { media?.start() }
        onChange()
    }

    fun detach(target: TextureView) {
        // 全屏切换/重建 View 时旧 View 的迟到回调不能拆掉新 Surface。
        if (view !== target) return
        if (prepared) runCatching { media?.pause() }
        media?.setSurface(null)
        surface?.release()
        surface = null
        view = null
    }

    fun fit(width: Int, height: Int) {
        if (width <= 0 || height <= 0 || sourceWidth <= 0 || sourceHeight <= 0) return
        val scale = minOf(width.toFloat() / sourceWidth, height.toFloat() / sourceHeight)
        val matrix = Matrix()
        matrix.setScale(sourceWidth * scale / width, sourceHeight * scale / height, width / 2f, height / 2f)
        view?.setTransform(matrix)
    }

    fun play(value: Boolean) {
        wantPlaying = value
        if (!prepared) return
        runCatching {
            if (value && surface != null) {
                media?.start()
                completed = false
            } else if (!value) {
                media?.pause()
            }
        }
        // 不在这里回调 onChange：调用方（引擎）会紧跟一次 publish，互相回调会递归。
    }

    fun volume(level: Float) {
        if (!prepared) return
        runCatching { media?.setVolume(level, level) }
    }

    fun rate(value: Float): Boolean {
        if (!prepared) return false
        val player = media ?: return false
        return runCatching {
            val wasPlaying = player.isPlaying
            try {
                player.playbackParams = player.playbackParams.setSpeed(value)
                (abs(player.playbackParams.speed - value) < 0.01f).also { accepted ->
                    if (accepted) appliedRate = value
                }
            } finally {
                if (!wasPlaying && player.isPlaying) player.pause()
            }
        }.getOrDefault(false)
    }

    fun seek(value: Int): Boolean {
        val player = media?.takeIf { prepared } ?: return false
        return runCatching {
            val target = value.coerceIn(0, mediaDuration.coerceAtLeast(0))
            player.seekTo(target.toLong(), MediaPlayer.SEEK_CLOSEST)
            completed = false
            true
        }.getOrDefault(false)
    }

    fun beginSeek(value: Int): CompletableDeferred<Boolean>? {
        if (pendingSeek != null || !prepared) return null
        val completion = CompletableDeferred<Boolean>()
        pendingSeek = completion
        if (!seek(value)) {
            pendingSeek = null
            return null
        }
        return completion
    }

    suspend fun seekAndWait(value: Int): Boolean {
        if (!prepared) return false
        if (position == value && !completed) return true
        return beginSeek(value)?.await() == true
    }

    fun release() {
        released = true
        wantPlaying = false
        pendingSeek?.complete(false)
        pendingSeek = null
        runCatching { media?.release() }
        media = null
        prepared = false
        buffering = false
        surface?.release()
        surface = null
        view = null
    }

    private fun createMedia() {
        if (released || surface == null) return
        error = null
        try {
            media = MediaPlayer().apply {
                setSurface(surface)
                setVolume(0f, 0f)
                setOnErrorListener { player, what, extra ->
                    if (player === media) {
                        // 带上系统错误码，用户反馈时能区分“网络不可达”和“编解码器不支持”。
                        error = "画面加载失败（$what/$extra），请检查网络后重试。"
                        prepared = false
                        buffering = false
                        pendingSeek?.complete(false)
                        pendingSeek = null
                        onChange()
                    }
                    true
                }
                setOnVideoSizeChangedListener { player, width, height ->
                    if (player === media) {
                        sourceWidth = width
                        sourceHeight = height
                        view?.let { fit(it.width, it.height) }
                    }
                }
                setOnPreparedListener {
                    if (it === media) {
                        mediaDuration = it.duration.coerceAtLeast(0)
                        prepared = true
                        it.setVolume(0f, 0f)
                        onChange()
                    }
                }
                setOnSeekCompleteListener {
                    if (it === media) {
                        pendingSeek?.complete(true)
                        pendingSeek = null
                        if (wantPlaying && surface != null) runCatching { it.start() }
                        onChange()
                    }
                }
                setOnCompletionListener {
                    if (it === media) {
                        completed = true
                        wantPlaying = false
                        onChange()
                    }
                }
                setOnInfoListener { player, what, _ ->
                    if (player === media) when (what) {
                        MediaPlayer.MEDIA_INFO_BUFFERING_START -> { buffering = true; onChange() }
                        MediaPlayer.MEDIA_INFO_BUFFERING_END -> { buffering = false; onChange() }
                        else -> Unit
                    }
                    false
                }
                setDataSource(url)
                prepareAsync()
            }
        } catch (_: Exception) {
            media = null
            error = "画面加载失败，请检查网络后重新加载。"
            onChange()
        }
    }
}
