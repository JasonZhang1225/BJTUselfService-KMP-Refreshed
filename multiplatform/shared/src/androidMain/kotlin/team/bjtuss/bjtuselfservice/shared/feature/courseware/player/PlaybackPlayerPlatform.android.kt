package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.Bundle
import android.app.Application
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import team.bjtuss.bjtuselfservice.shared.data.homework.isSchoolPlaybackStreamUrl
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream

/**
 * 当前活动的 Android 播放引擎。契约里 [PlaybackVideoSurface] 只拿得到控制器，
 * 而引擎由 [rememberPlaybackEngine] 先创建，所以画面层按“最近注册的引擎”绑定：
 * 只可能有一张播放页存在（路由不会叠加），页面释放时注销自身，不会串台。
 */
internal object AndroidPlaybackRegistry {
    var current: AndroidPlaybackEngine? = null
        private set

    fun register(engine: AndroidPlaybackEngine) {
        current = engine
    }

    fun unregister(engine: AndroidPlaybackEngine) {
        if (current === engine) current = null
    }
}

/** 窄屏（手机竖屏）双路上下排，宽屏/横屏左右并排。 */
private const val STACK_BREAKPOINT_DP = 500f
private const val STACK_ASPECT = 1.1f

@Composable
actual fun rememberPlaybackEngine(
    streams: List<PlaybackStream>,
    resumeMillis: Int,
    onConfirmedPosition: (Int, Boolean) -> Unit,
): PlaybackEngine? {
    // 只播学校白名单里的 HTTPS 地址，且最多两路（与网页行为一致）。
    val sources = remember(streams) { streams.filter { isSchoolPlaybackStreamUrl(it.hlsUrl) }.take(2) }
    val confirmed by rememberUpdatedState(onConfirmedPosition)
    if (sources.isEmpty()) return null
    val engine = remember(sources) {
        AndroidPlaybackEngine(
            streams = sources.map { it.kind.label to it.hlsUrl },
            resumeMillis = resumeMillis,
            onConfirmedPosition = { millis, final -> confirmed(millis, final) },
        ).also(AndroidPlaybackRegistry::register)
    }
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    // Activity 暂停/停止（来电、锁屏、切后台）先暂停并保存位置，回来仍是同一播放页。
    DisposableEffect(activity, engine) {
        val callbacks = activity?.let { host ->
            object : Application.ActivityLifecycleCallbacks {
                private fun pauseIfHost(target: Activity) {
                    if (target === host) engine.pause()
                }

                override fun onActivityPaused(activity: Activity) = pauseIfHost(activity)
                override fun onActivityStopped(activity: Activity) = pauseIfHost(activity)
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityStarted(activity: Activity) = Unit
                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            }
        }
        callbacks?.let { activity?.application?.registerActivityLifecycleCallbacks(it) }
        onDispose { callbacks?.let { activity?.application?.unregisterActivityLifecycleCallbacks(it) } }
    }

    DisposableEffect(engine) {
        onDispose {
            AndroidPlaybackRegistry.unregister(engine)
            engine.releaseAndSave()
        }
    }
    return engine
}

@Composable
actual fun PlaybackVideoSurface(controller: PlaybackPlayerController, modifier: Modifier) {
    val engine = remember(controller) { AndroidPlaybackRegistry.current }
    val state by controller.state.collectAsState()
    if (engine == null) {
        Box(modifier.background(PlaybackPlayerTokens.videoBackground))
        return
    }
    BoxWithConstraints(modifier.background(PlaybackPlayerTokens.videoBackground)) {
        val stacked = engine.tracks.size > 1 &&
            maxWidth < STACK_BREAKPOINT_DP.dp && maxWidth < maxHeight * STACK_ASPECT
        val sideBySide = engine.tracks.size > 1 && !stacked
        val paneWidth = if (sideBySide) maxWidth / engine.tracks.size else maxWidth
        val paneHeight = if (stacked) maxHeight / engine.tracks.size else maxHeight
        // 布局切换只改位置与透明度：播放中重建 Surface 会黑屏一小会儿。
        engine.tracks.forEach { track ->
            key(track.index) {
                val visible = state.layout == PLAYBACK_LAYOUT_ALL || state.layout == track.index
                Column(
                    Modifier
                        .offset(
                            x = if (sideBySide) paneWidth * track.index else 0.dp,
                            y = if (stacked) paneHeight * track.index else 0.dp,
                        )
                        .size(paneWidth, paneHeight),
                ) {
                    PlaybackTextureView(track, visible, Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun PlaybackTextureView(track: AndroidPlaybackTrack, visible: Boolean, modifier: Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            TextureView(context).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                        AndroidPlaybackRegistry.current?.attach(track.index, this@apply, texture)
                    }

                    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
                        AndroidPlaybackRegistry.current?.tracks?.getOrNull(track.index)?.fit(width, height)
                    }

                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                        AndroidPlaybackRegistry.current?.detach(track.index, this@apply)
                        return true
                    }

                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                }
            }
        },
        update = { it.alpha = if (visible) 1f else 0f },
    )
}

/**
 * 全屏时隐藏系统栏、锁横屏并保持常亮；退出或销毁时恢复原方向与系统栏。
 * 不新建 Dialog：旧实现在全屏 Dialog 上会被系统再叠一个关闭按钮，正好压在画面左上角。
 */
@Composable
actual fun PlaybackSystemChrome(fullscreen: Boolean) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() } ?: return
    DisposableEffect(activity, fullscreen) {
        val window = activity.window
        val previousOrientation = activity.requestedOrientation
        val previousCutoutMode = if (Build.VERSION.SDK_INT >= 28) {
            window.attributes.layoutInDisplayCutoutMode
        } else {
            0
        }
        if (fullscreen) {
            if (Build.VERSION.SDK_INT >= 28) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            hideSystemBars(activity)
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            showSystemBars(activity)
        }
        onDispose {
            // 只恢复本页改过的东西：方向、挖孔模式、系统栏与常亮标志一律恢复进入前的值。
            if (fullscreen) {
                activity.requestedOrientation = previousOrientation
                if (Build.VERSION.SDK_INT >= 28) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode = previousCutoutMode
                    }
                }
            }
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            showSystemBars(activity)
        }
    }
}

private fun hideSystemBars(activity: Activity) {
    val window = activity.window
    if (Build.VERSION.SDK_INT >= 30) {
        window.insetsController?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        }
    } else {
        immersiveLegacyFlags(window.decorView)
    }
}

private fun showSystemBars(activity: Activity) {
    val window = activity.window
    if (Build.VERSION.SDK_INT >= 30) {
        window.insetsController?.show(WindowInsets.Type.systemBars())
    } else {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }
}

@Suppress("DEPRECATION")
private fun immersiveLegacyFlags(view: View) {
    view.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
