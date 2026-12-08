package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import android.media.AudioManager
import android.provider.Settings
import android.view.Window
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

/**
 * Android 的播放器手势能力：窗口亮度、系统媒体绝对音量与读屏状态。
 *
 * - 亮度只改当前 `Window` 属性，退出播放器时恢复进入前的值（`-1f` 跟随系统）。
 * - 音量使用 `AudioManager.setStreamVolume` 按真实百分比精准设置（`flags = 0` 不弹系统音量条，
 *   由 PiliPlus 居中音量胶囊统一展示）。
 */
private class AndroidPlaybackGestureSystem(
    private val window: Window?,
    private val audio: AudioManager?,
) : PlaybackGestureSystem {
    private var originalBrightness: Float? = null

    override fun currentBrightness(): Float {
        val current = window?.attributes?.screenBrightness ?: return 1f
        if (current >= 0f) return current.coerceIn(0.01f, 1f)
        val context = window?.context ?: return 1f
        val system = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 255)
        return (system / 255f).coerceIn(0.01f, 1f)
    }

    override fun setScreenBrightness(fraction: Float) {
        val target = window ?: return
        if (originalBrightness == null) originalBrightness = target.attributes.screenBrightness
        target.attributes = target.attributes.apply {
            screenBrightness = fraction.coerceIn(0.01f, 1f)
        }
    }

    override fun currentVolume(): Float {
        val manager = audio ?: return 0.5f
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return 0.5f
        val current = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (current.toFloat() / max.toFloat()).coerceIn(0f, 1f)
    }

    override fun setVolume(fraction: Float) {
        val manager = audio ?: return
        if (manager.isVolumeFixed) return
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return
        val targetIndex = (fraction.coerceIn(0f, 1f) * max).roundToInt().coerceIn(0, max)
        runCatching { manager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIndex, 0) }
    }

    override fun restoreBrightness() {
        val target = window ?: return
        val original = originalBrightness ?: return
        originalBrightness = null
        target.attributes = target.attributes.apply { screenBrightness = original }
    }
}

@Composable
internal actual fun rememberPlaybackGestureSystem(): PlaybackGestureSystem {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val audio = remember(context) { context.getSystemService(AudioManager::class.java) }
    val system = remember(activity, audio) { AndroidPlaybackGestureSystem(activity?.window, audio) }
    DisposableEffect(system) {
        onDispose { system.restoreBrightness() }
    }
    return system
}

@Composable
internal actual fun rememberPlaybackScreenReaderEnabled(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var enabled by remember(manager) { mutableStateOf(manager?.isTouchExplorationEnabled == true) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { enabled = it }
        manager?.addTouchExplorationStateChangeListener(listener)
        onDispose { manager?.removeTouchExplorationStateChangeListener(listener) }
    }
    return enabled
}

@Composable
internal actual fun PlaybackFullscreenBackHandler(enabled: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val componentActivity = remember(context) { context.findActivity() as? ComponentActivity } ?: return
    val currentOnBack by rememberUpdatedState(onBack)
    val callback = remember(componentActivity) {
        object : OnBackPressedCallback(enabled) {
            override fun handleOnBackPressed() {
                currentOnBack()
            }
        }
    }
    callback.isEnabled = enabled
    DisposableEffect(componentActivity, callback) {
        componentActivity.onBackPressedDispatcher.addCallback(callback)
        onDispose { callback.remove() }
    }
}
