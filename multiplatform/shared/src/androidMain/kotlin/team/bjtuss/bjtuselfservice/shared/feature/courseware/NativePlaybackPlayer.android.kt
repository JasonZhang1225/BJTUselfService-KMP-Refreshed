package team.bjtuss.bjtuselfservice.shared.feature.courseware

import android.graphics.SurfaceTexture
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import team.bjtuss.bjtuselfservice.shared.data.homework.isSchoolPlaybackStreamUrl
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream

actual val playbackPlaysInApp: Boolean = true
actual val playbackRecordingDownloadAvailable: Boolean = false
actual fun openPlaybackInSystemBrowser(html: String): Boolean = false

/** Android WebView 的 video 元素不可靠地支持 HLS，直接使用系统 MediaPlayer。 */
@Composable
actual fun PlaybackPlayerView(
    html: String,
    baseUrl: String,
    modifier: Modifier,
    streams: List<PlaybackStream>,
    session: PlaybackPlayerSession,
) {
    val sources = remember(streams) { streams.filter { isSchoolPlaybackStreamUrl(it.hlsUrl) }.take(2) }
    val enhanced = session.enhanced
    val players = remember(sources, enhanced) { sources.map { NativeHlsPlayer(it.hlsUrl) } }
    val master = players.firstOrNull()
    val follower = players.getOrNull(1)
    var playing by remember(players) { mutableStateOf(false) }
    var audio by remember(players) { mutableIntStateOf(0) }
    var layout by remember(players) { mutableIntStateOf(-1) }
    var speed by remember(players) { mutableStateOf(PlaybackSpeed()) }
    var position by remember(players) { mutableIntStateOf(if (enhanced) session.resumeMillis else 0) }
    var previewPosition by remember(players) { mutableStateOf<Int?>(null) }
    var seekPosition by remember(players) { mutableStateOf<Int?>(null) }
    var seekFailed by remember(players) { mutableStateOf(false) }
    var rateFailed by remember(players) { mutableStateOf(false) }
    var resume by remember(players) { mutableIntStateOf(if (enhanced) session.resumeMillis else 0) }
    var lastSaved by remember(players) { mutableIntStateOf(resume) }
    var fullscreen by remember(players) { mutableStateOf(false) }
    var interactionEpoch by remember(players) { mutableIntStateOf(0) }
    val activity = LocalContext.current.findActivity()
    val accessibility = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    var touchExploration by remember(accessibility) { mutableStateOf(accessibility?.isTouchExplorationEnabled == true) }
    val ready = players.isNotEmpty() && players.all { it.prepared }
    val duration = master?.duration ?: 0
    val seekDuration = if (enhanced) players.minOfOrNull { it.duration } ?: 0 else duration
    val currentSession by rememberUpdatedState(session)
    val requests = remember(players) { Channel<PlaybackSeekGeneration.Request>(Channel.CONFLATED) }
    val generation = remember(players) { PlaybackSeekGeneration() }

    fun savePosition(force: Boolean) {
        if (!enhanced || master == null || !master.prepared || resume != 0 || seekPosition != null || seekFailed || master.seeking) return
        val actual = if (master.completed) 0 else master.position
        if (actual != lastSaved && (force || abs(actual - lastSaved) >= PlaybackTuning.resumeInterval)) {
            lastSaved = actual
            currentSession.onConfirmedPosition(actual)
        }
    }

    fun setSpeed(next: PlaybackSpeed): Boolean {
        if (players.isEmpty() || players.any { !it.prepared }) return false
        val previous = speed.effective
        val accepted = players.map { it.rate(next.effective) }.all { it }
        if (accepted) speed = next
        else players.forEach { it.rate(previous) }
        rateFailed = !accepted
        return accepted
    }

    fun restoreSpeed() {
        if (speed.temporary == null) return
        val normal = speed.restore()
        if (!setSpeed(normal)) {
            // Do not continue at the held speed if the engine failed during a lifecycle transition.
            speed = normal
            playing = false
            players.forEach { it.play(false) }
        }
    }

    fun cancelInteraction() {
        interactionEpoch++
        previewPosition = null
        restoreSpeed()
    }

    fun togglePlay() {
        cancelInteraction()
        if (!playing && rateFailed && !setSpeed(speed.restore())) return
        playing = !playing
        if (seekFailed && playing && players.none { it.seeking }) seekFailed = false
        if (!playing) savePosition(force = true)
    }

    fun seek(value: Int) {
        if (!ready || seekDuration <= 0) return
        val target = value.coerceIn(0, seekDuration)
        if (enhanced) {
            resume = 0
            seekPosition = target
            seekFailed = false
            requests.trySend(generation.request(target))
        } else {
            players.forEach { it.seek(target) }
            position = target
        }
    }

    DisposableEffect(accessibility) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { touchExploration = it }
        accessibility?.addTouchExplorationStateChangeListener(listener)
        onDispose { accessibility?.removeTouchExplorationStateChangeListener(listener) }
    }
    DisposableEffect(players) {
        onDispose {
            savePosition(force = true)
            requests.close()
            players.forEach { it.release() }
        }
    }
    DisposableEffect(activity, players) {
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStopped(stopped: Activity) { if (stopped === activity) playing = false }
            override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
            override fun onActivityStarted(a: Activity) = Unit
            override fun onActivityResumed(a: Activity) = Unit
            override fun onActivityPaused(a: Activity) {
                if (a !== activity || !enhanced) return
                cancelInteraction()
                playing = false
                players.forEach { it.play(false) }
                savePosition(force = true)
            }
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
            override fun onActivityDestroyed(a: Activity) = Unit
        }
        activity?.application?.registerActivityLifecycleCallbacks(callbacks)
        onDispose { activity?.application?.unregisterActivityLifecycleCallbacks(callbacks) }
    }
    LaunchedEffect(players, ready, seekDuration) {
        if (ready && resume > 0) seek(resume)
    }
    LaunchedEffect(players, ready) { if (ready) setSpeed(speed.restore()) }
    LaunchedEffect(players, playing, audio, ready, seekPosition != null) {
        players.forEachIndexed { index, player ->
            player.volume(index == audio)
            player.play(playing && ready && seekPosition == null && !seekFailed)
        }
    }

    if (enhanced && master != null) {
        LaunchedEffect(players) {
            for (request in requests) {
                if (!generation.accepts(request)) continue
                players.forEach { it.play(false) }
                val settled = withTimeoutOrNull(PlaybackTuning.seekTimeout) {
                    players.forEach { it.awaitSeek() }
                    if (!generation.accepts(request)) return@withTimeoutOrNull false
                    val landed = coroutineScope {
                        val secondary = follower?.let { async { it.seekAndWait(request.target) } }
                        val primary = master.seekAndWait(request.target)
                        val secondaryOk = secondary?.await() ?: true
                        primary && secondaryOk
                    }
                    if (!landed || !generation.accepts(request)) return@withTimeoutOrNull false
                    if (follower != null && abs(follower.position - master.position) > PlaybackTuning.androidDrift) {
                        follower.seekAndWait(master.position.coerceAtMost(follower.duration))
                    } else true
                } == true
                if (!generation.accepts(request)) continue
                seekFailed = !settled
                seekPosition = null
                if (settled) {
                    position = master.position
                    savePosition(force = true)
                } else playing = false
            }
        }
    }
    LaunchedEffect(players) {
        var driftSamples = 0
        var lastRepair = 0L
        while (true) {
            delay(400)
            if (master == null) continue
            if (seekPosition == null && !seekFailed && resume == 0) position = master.position
            if (master.completed || (!enhanced && master.prepared && !master.isPlaying && position >= master.duration - 500 && master.duration > 0)) {
                if (playing) cancelInteraction()
                playing = false
                savePosition(force = true)
            } else savePosition(force = false)

            if (follower == null) continue
            val canAlign = playing && previewPosition == null && master.isPlaying && follower.prepared &&
                (!enhanced || (seekPosition == null && speed.temporary == null && players.all { it.canAlign }))
            if (!canAlign || abs(follower.position - position) <= PlaybackTuning.androidDrift) {
                driftSamples = 0
                continue
            }
            val now = SystemClock.uptimeMillis()
            if (!enhanced) follower.seek(position)
            else if (++driftSamples >= 2 && now - lastRepair >= PlaybackTuning.driftCooldown) {
                driftSamples = 0
                lastRepair = now
                follower.beginSeek(position)
            }
        }
    }
    @Composable
    fun content(contentModifier: Modifier) {
        MaterialTheme(colorScheme = darkColorScheme()) {
            Column(contentModifier.background(Color.Black).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val sliderInteractions = remember { MutableInteractionSource() }
                LaunchedEffect(sliderInteractions) {
                    sliderInteractions.interactions.collect { event ->
                        if (event is DragInteraction.Cancel) previewPosition = null
                    }
                }
                val gestureWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
                val audioManager = LocalContext.current.getSystemService(AudioManager::class.java)
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val stacked = !fullscreen && maxWidth < 500.dp && layout == -1 && players.size > 1
                    val sideBySide = !stacked && layout == -1 && players.size > 1
                    val paneWidth = if (sideBySide) maxWidth / players.size else maxWidth
                    val paneHeight = if (stacked) maxHeight / players.size else maxHeight
                    players.forEachIndexed { index, player ->
                        key(player) {
                            val visible = layout == -1 || layout == index
                            Column(
                                Modifier.offset(
                                    x = if (sideBySide) paneWidth * index else 0.dp,
                                    y = if (stacked) paneHeight * index else 0.dp,
                                ).size(paneWidth, paneHeight),
                            ) {
                                if (visible) Text(sources[index].kind.label, color = Color.White, style = MaterialTheme.typography.labelSmall)
                                NativeVideoSurface(player, Modifier.weight(1f).fillMaxWidth(), visible = visible)
                            }
                        }
                    }
                    if (enhanced && session.gestures && !touchExploration) {
                        PlaybackStageGestures(
                            fullscreen = fullscreen,
                            interactionEpoch = interactionEpoch,
                            boostRate = session.boost,
                            seekDuration = if (ready) seekDuration else 0,
                            gestureWindow = gestureWindow,
                            audioManager = audioManager,
                            position = {
                                if (seekPosition != null || seekFailed) position else master?.position ?: position
                            },
                            onPreview = { previewPosition = it },
                            seek = ::seek,
                            toggle = ::togglePlay,
                            boost = {
                                playing && master?.isPlaying == true && seekPosition == null &&
                                    setSpeed(speed.copy(temporary = session.boost))
                            },
                            restore = ::restoreSpeed,
                        )
                    }
                    val feedback = when {
                        speed.temporary != null -> "${playbackRateLabel(speed.effective)} 播放中"
                        previewPosition != null -> "${videoTime(previewPosition ?: 0)} / ${videoTime(duration)}"
                        else -> null
                    }
                    if (feedback != null) Surface(
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Text(feedback, Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                    }
                }
                val error = players.firstNotNullOfOrNull { it.error }
                if (error != null) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        cancelInteraction()
                        playing = false
                        generation.invalidate()
                        seekPosition = null
                        seekFailed = false
                        resume = lastSaved
                        players.forEach { it.reload() }
                    }) { Text("重新加载") }
                } else if (!ready) Text("正在加载画面…", color = Color.White)
                else if (seekFailed) Text("跳转未确认，请重试或选择单路播放", color = MaterialTheme.colorScheme.error)
                else if (rateFailed) Text("当前设备无法应用所选倍速", color = MaterialTheme.colorScheme.error)
                else if (seekPosition != null) Text("正在跳转…")
                else if (players.any { it.buffering }) Text("缓冲中…")
                val displayPosition = previewPosition ?: seekPosition ?: position
                val time = "${videoTime(displayPosition)} / ${videoTime(duration)}"
                Slider(value = displayPosition.toFloat().coerceIn(0f, seekDuration.coerceAtLeast(1).toFloat()),
                    onValueChange = { previewPosition = it.toInt() },
                    onValueChangeFinished = {
                        val target = previewPosition
                        previewPosition = null
                        target?.let(::seek)
                    },
                    valueRange = 0f..seekDuration.coerceAtLeast(1).toFloat(),
                    enabled = ready && seekDuration > 0,
                    modifier = Modifier.semantics { stateDescription = time },
                    interactionSource = sliderInteractions)
                Text(time, color = Color.White, style = MaterialTheme.typography.labelSmall)
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = ::togglePlay, enabled = ready) { Text(if (playing) "暂停" else "播放") }
                    TextButton(onClick = {
                        cancelInteraction()
                        if (!enhanced) layout = -1
                        fullscreen = !fullscreen
                    }) { Text(if (fullscreen) "退出全屏" else "全屏") }
                    TextButton(onClick = { seek((seekPosition ?: position) - PlaybackTuning.seekStep) }, enabled = ready) { Text("−15 秒") }
                    TextButton(onClick = { seek((seekPosition ?: position) + PlaybackTuning.seekStep) }, enabled = ready) { Text("+15 秒") }
                    val rates = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
                    PlayerChoice("倍速 ${playbackRateLabel(speed.effective)}", rates.map(::playbackRateLabel), rates.indexOf(speed.normal), ::cancelInteraction) {
                        setSpeed(PlaybackSpeed(normal = rates[it]))
                    }
                    if (players.size > 1) {
                        PlayerChoice("声音：${sources[audio].kind.label}", sources.map { it.kind.label }, audio, ::cancelInteraction) { audio = it }
                        PlayerChoice("画面：${if (layout < 0) "两路" else sources[layout].kind.label}", listOf("两路") + sources.map { it.kind.label },
                            layout + 1, ::cancelInteraction) { layout = it - 1 }
                    }
                }
            }
        }
    }
    if (fullscreen) {
        Box(modifier.background(Color.Black))
        DisposableEffect(activity) {
            val previous = activity?.requestedOrientation
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            onDispose { if (previous != null) activity?.requestedOrientation = previous }
        }
        Dialog(onDismissRequest = { cancelInteraction(); fullscreen = false }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            val view = LocalView.current
            DisposableEffect(view) {
                val window = (view.parent as? DialogWindowProvider)?.window
                val originalBrightness = window?.attributes?.screenBrightness
                window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                view.post {
                    if (Build.VERSION.SDK_INT >= 30) {
                        window?.insetsController?.apply {
                            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                            hide(WindowInsets.Type.systemBars())
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        view.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    }
                }
                onDispose {
                    if (window != null && originalBrightness != null) {
                        window.attributes = window.attributes.apply { screenBrightness = originalBrightness }
                    }
                }
            }
            content(Modifier.fillMaxSize())
        }
    } else content(modifier)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun PlayerChoice(label: String, choices: List<String>, selectedIndex: Int, onOpen: () -> Unit, select: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { onOpen(); expanded = true }) { Text(label) }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            choices.forEachIndexed { index, text ->
                DropdownMenuItem(
                    text = { Text(text) },
                    modifier = Modifier.semantics { selected = index == selectedIndex },
                    onClick = { select(index); expanded = false },
                )
            }
        }
    }
}

@Composable
actual fun PlaybackFramePreview(url: String, fallbackLabel: String, modifier: Modifier) {
    val player = remember(url) { NativeHlsPlayer(url, preview = true) }
    DisposableEffect(player) { onDispose { player.release() } }
    Box(modifier.background(Color.Black)) {
        val poster = player.poster
        if (poster != null) Image(poster.asImageBitmap(), fallbackLabel, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else NativeVideoSurface(player, Modifier.fillMaxSize())
        if (player.error != null) Text("$fallbackLabel · 预览加载失败", color = Color.White, style = MaterialTheme.typography.bodySmall)
        else if (!player.frameShown) CircularProgressIndicator(Modifier.size(24.dp))
    }
}

@Composable
private fun NativeVideoSurface(player: NativeHlsPlayer, modifier: Modifier, visible: Boolean = true) {
    AndroidView(modifier = modifier, factory = { context ->
        TextureView(context).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) { player.attach(this@apply, texture) }
                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) { player.fit(width, height) }
                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { player.detach(this@apply); return true }
                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) { player.capturePreview() }
            }
        }
    }, update = { it.alpha = if (visible) 1f else 0f }, onRelease = { player.detach(it) })
}

private class NativeHlsPlayer(private val url: String, private val preview: Boolean = false) {
    var prepared by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var duration by mutableIntStateOf(0)
    var frameShown by mutableStateOf(false)
    var poster by mutableStateOf<Bitmap?>(null)
        private set
    private var media: MediaPlayer? = null
    private var surface: Surface? = null
    private var view: TextureView? = null
    private var videoWidth = 0
    private var videoHeight = 0
    private var stopped = false
    private var desiredPlaying = false
    private var surfaceReadyAt = 0L
    private var pendingSeek: CompletableDeferred<Boolean>? = null
    var completed = false
        private set
    var buffering by mutableStateOf(false)
        private set
    val seeking: Boolean get() = pendingSeek != null
    val canAlign: Boolean get() = prepared && !buffering && !seeking && surface != null && SystemClock.uptimeMillis() >= surfaceReadyAt

    val position: Int get() = if (prepared) runCatching { media?.currentPosition ?: 0 }.getOrDefault(0) else 0
    val isPlaying: Boolean get() = prepared && runCatching { media?.isPlaying == true }.getOrDefault(false)

    fun attach(target: TextureView, texture: SurfaceTexture) {
        view = target
        val previous = surface
        surface = Surface(texture)
        surfaceReadyAt = SystemClock.uptimeMillis() + PlaybackTuning.driftCooldown
        if (media == null) reload() else media?.setSurface(surface)
        previous?.release()
        fit(target.width, target.height)
        if (prepared && desiredPlaying) runCatching { media?.start() }
    }

    fun reload() {
        media?.release()
        media = null
        prepared = false
        pendingSeek?.complete(false)
        pendingSeek = null
        buffering = false
        completed = false
        duration = 0
        error = null
        frameShown = false
        if (stopped || surface == null || !isSchoolPlaybackStreamUrl(url)) return
        try {
            media = MediaPlayer().apply {
                setSurface(surface)
                setVolume(0f, 0f)
                setOnErrorListener { player, _, _ ->
                    if (player === media) {
                        error = "画面加载失败，请检查网络后重新加载。"
                        prepared = false
                        buffering = false
                        pendingSeek?.complete(false)
                        pendingSeek = null
                    }
                    true
                }
                setOnVideoSizeChangedListener { player, width, height ->
                    if (player === media) {
                        this@NativeHlsPlayer.videoWidth = width
                        this@NativeHlsPlayer.videoHeight = height
                        view?.let { fit(it.width, it.height) }
                    }
                }
                setOnPreparedListener {
                    if (it === media) {
                        this@NativeHlsPlayer.duration = it.duration.coerceAtLeast(0)
                        prepared = true
                        if (preview) it.seekTo(minOf(600_000, duration / 2).toLong(), MediaPlayer.SEEK_CLOSEST)
                    }
                }
                setOnSeekCompleteListener {
                    if (it === media) {
                        pendingSeek?.complete(true)
                        pendingSeek = null
                        if (preview && !frameShown) it.start()
                    }
                }
                setOnCompletionListener { if (it === media) completed = true }
                setOnInfoListener { player, what, _ ->
                    if (player === media) when (what) {
                        MediaPlayer.MEDIA_INFO_BUFFERING_START -> buffering = true
                        MediaPlayer.MEDIA_INFO_BUFFERING_END -> buffering = false
                        MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> {
                            frameShown = true
                            if (preview) view?.postDelayed({ play(false) }, 150)
                        }
                    }
                    false
                }
                setDataSource(url)
                prepareAsync()
            }
        } catch (_: Exception) { error = "画面加载失败，请检查网络后重新加载。" }
    }

    fun fit(width: Int, height: Int) {
        if (width <= 0 || height <= 0 || videoWidth <= 0 || videoHeight <= 0) return
        val scale = minOf(width.toFloat() / videoWidth, height.toFloat() / videoHeight)
        val matrix = android.graphics.Matrix()
        matrix.setScale(videoWidth * scale / width, videoHeight * scale / height, width / 2f, height / 2f)
        view?.setTransform(matrix)
    }
    fun capturePreview() {
        if (!preview || !frameShown || poster != null) return
        if (videoWidth <= 0 || videoHeight <= 0) return
        // TextureView.bitmap 默认按容器尺寸拉伸拷贝；宽卡片会因此得到变形的海报。
        // 用源视频宽高比截帧，再交给 Image 的 Fit 居中留边。
        val width = minOf(videoWidth, 768)
        val height = (width.toLong() * videoHeight / videoWidth).toInt().coerceAtLeast(1)
        val bitmap = view?.getBitmap(width, height) ?: return
        poster = bitmap
        // 预览成为静态图片后释放解码器，三路预览不能占住正式播放需要的硬件资源。
        play(false)
        media?.release()
        media = null
        prepared = false
        stopped = true
    }
    fun play(value: Boolean) {
        desiredPlaying = value
        if (!prepared) return
        runCatching {
            if (value && surface != null) {
                media?.start()
                completed = false
            } else if (!value) media?.pause()
        }
    }

    fun volume(audible: Boolean) {
        val level = if (audible && !preview) 1f else 0f
        if (prepared) runCatching { media?.setVolume(level, level) }
    }

    fun rate(value: Float): Boolean {
        if (!prepared) return false
        val player = media ?: return false
        return runCatching {
            val wasPlaying = player.isPlaying
            try {
                player.playbackParams = player.playbackParams.setSpeed(value)
                abs(player.playbackParams.speed - value) < 0.01f
            } finally {
                if (!wasPlaying && player.isPlaying) player.pause()
            }
        }.getOrDefault(false)
    }

    fun seek(value: Int): Boolean {
        val player = media?.takeIf { prepared } ?: return false
        return runCatching {
            player.seekTo(value.toLong().coerceIn(0, duration.toLong()), MediaPlayer.SEEK_CLOSEST)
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

    suspend fun awaitSeek() { pendingSeek?.await() }

    suspend fun seekAndWait(value: Int): Boolean {
        if (!prepared) return false
        if (position == value && !completed) return true
        return beginSeek(value)?.await() == true
    }
    fun detach(target: TextureView) {
        if (view !== target) return // 全屏切换时旧 View 的迟到回调不能拆掉新 Surface。
        if (prepared) runCatching { media?.pause() }
        media?.setSurface(null); surface?.release(); surface = null; view = null
    }
    fun release() {
        stopped = true
        media?.release()
        media = null
        pendingSeek?.complete(false)
        pendingSeek = null
        prepared = false
        surface?.release()
        surface = null
        view = null
    }
}

private fun videoTime(millis: Int): String {
    val seconds = millis / 1000
    return "%02d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
}
