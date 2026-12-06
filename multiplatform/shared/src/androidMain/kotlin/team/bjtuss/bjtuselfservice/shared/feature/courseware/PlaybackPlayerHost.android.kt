package team.bjtuss.bjtuselfservice.shared.feature.courseware

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import team.bjtuss.bjtuselfservice.shared.data.homework.isSchoolPlaybackStreamUrl
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream
import team.bjtuss.bjtuselfservice.shared.feature.courseware.player.PlaybackPlayerController
import team.bjtuss.bjtuselfservice.shared.feature.courseware.player.PlaybackPlayerState
import team.bjtuss.bjtuselfservice.shared.feature.courseware.player.PlaybackVideoSurface
import team.bjtuss.bjtuselfservice.shared.feature.courseware.player.rememberPlaybackEngine

/**
 * Android 端 App 内播放（Wave 6）。
 *
 * 正式播放已搬到独立播放页（`feature.courseware.player`），这里只保留三端 expect 的落地点
 * 与“选择画面”用的静态预览；旧的内嵌 WebView/增强播放器开关已随 Wave 6 删除。
 */
actual val playbackPlaysInApp: Boolean = true
actual val playbackRecordingDownloadAvailable: Boolean = false
actual fun openPlaybackInSystemBrowser(html: String): Boolean = false

/**
 * 旧的内嵌播放容器（桌面/iOS 仍用 HTML）。Android 已没有页面调用它，
 * 但 `androidApp` 的调试用播放视觉页仍按这个签名构建，因此保留为独立播放页同一套引擎的最小适配。
 */
@Composable
actual fun PlaybackPlayerView(
    html: String,
    baseUrl: String,
    modifier: Modifier,
    streams: List<PlaybackStream>,
    session: PlaybackPlayerSession,
) {
    val engine = rememberPlaybackEngine(streams, session.resumeMillis, session.onConfirmedPosition)
    val controller = remember(engine) {
        PlaybackPlayerController(engine, PlaybackPlayerState(streamLabels = streams.map { it.kind.label }))
    }
    DisposableEffect(controller) {
        onDispose { controller.release() }
    }
    PlaybackVideoSurface(controller, modifier)
}

@Composable
actual fun PlaybackFramePreview(url: String, fallbackLabel: String, modifier: Modifier) {
    val player = remember(url) { PlaybackPreviewPlayer(url) }
    DisposableEffect(player) { onDispose { player.release() } }
    Box(modifier.background(Color.Black)) {
        val poster = player.poster
        if (poster != null) {
            Image(poster.asImageBitmap(), fallbackLabel, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
                TextureView(context).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                            player.attach(this@apply, texture)
                        }

                        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) =
                            player.fit(width, height)

                        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                            player.detach(this@apply)
                            return true
                        }

                        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = player.capture(this@apply)
                    }
                }
            })
        }
        if (player.error != null) {
            Text("$fallbackLabel · 预览加载失败", color = Color.White, style = MaterialTheme.typography.bodySmall)
        } else if (!player.frameShown) {
            CircularProgressIndicator(Modifier.size(24.dp))
        }
    }
}

/**
 * 预览专用：解第 10 分钟左右的一帧就停，截成静态图后立刻释放解码器，
 * 免得三路预览占住正式播放要用的硬件解码器。
 */
private class PlaybackPreviewPlayer(private val url: String) {
    var frameShown by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var poster by mutableStateOf<Bitmap?>(null)
        private set

    private var media: MediaPlayer? = null
    private var surface: Surface? = null
    private var view: TextureView? = null
    private var sourceWidth = 0
    private var sourceHeight = 0
    private var stopped = false

    fun attach(target: TextureView, texture: SurfaceTexture) {
        view = target
        val previous = surface
        surface = Surface(texture)
        if (media == null) start() else media?.setSurface(surface)
        previous?.release()
        fit(target.width, target.height)
    }

    private fun start() {
        if (stopped || surface == null || !isSchoolPlaybackStreamUrl(url)) return
        try {
            media = MediaPlayer().apply {
                setSurface(surface)
                setVolume(0f, 0f)
                setOnErrorListener { player, _, _ ->
                    if (player === media) {
                        error = "预览加载失败"
                        frameShown = false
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
                setOnPreparedListener { prepared ->
                    if (prepared !== media) return@setOnPreparedListener
                    val target = minOf(PREVIEW_POSITION_MILLIS, prepared.duration.coerceAtLeast(0) / 2)
                    prepared.seekTo(target.toLong(), MediaPlayer.SEEK_CLOSEST)
                }
                setOnInfoListener { player, what, _ ->
                    if (player === media && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                        frameShown = true
                        view?.postDelayed({ runCatching { player.start() } }, 150)
                    }
                    false
                }
                setDataSource(url)
                prepareAsync()
            }
        } catch (_: Exception) {
            error = "预览加载失败"
        }
    }

    fun fit(width: Int, height: Int) {
        if (width <= 0 || height <= 0 || sourceWidth <= 0 || sourceHeight <= 0) return
        val scale = minOf(width.toFloat() / sourceWidth, height.toFloat() / sourceHeight)
        val matrix = android.graphics.Matrix()
        matrix.setScale(sourceWidth * scale / width, sourceHeight * scale / height, width / 2f, height / 2f)
        view?.setTransform(matrix)
    }

    fun capture(target: TextureView) {
        if (!frameShown || poster != null || sourceWidth <= 0 || sourceHeight <= 0) return
        // TextureView.bitmap 默认按容器尺寸拉伸；用源比例截帧，宽卡片才不会得到变形的海报。
        val width = minOf(sourceWidth, 768)
        val height = (width.toLong() * sourceHeight / sourceWidth).toInt().coerceAtLeast(1)
        val bitmap = target.getBitmap(width, height) ?: return
        poster = bitmap
        release()
    }

    fun detach(target: TextureView) {
        if (view !== target) return
        runCatching { media?.pause() }
        media?.setSurface(null)
        surface?.release()
        surface = null
        view = null
    }

    fun release() {
        stopped = true
        runCatching { media?.release() }
        media = null
        surface?.release()
        surface = null
    }

    private companion object {
        const val PREVIEW_POSITION_MILLIS = 600_000
    }
}
