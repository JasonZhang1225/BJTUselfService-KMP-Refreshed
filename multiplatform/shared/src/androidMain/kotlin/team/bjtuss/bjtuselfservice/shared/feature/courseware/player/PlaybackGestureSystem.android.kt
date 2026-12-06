package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import android.media.AudioManager
import android.provider.Settings
import android.view.Window
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Android 的全屏手势能力：窗口亮度、系统音量与读屏状态。
 *
 * 亮度只改当前 `Window` 的属性（不写系统设置）；`-1f` 表示跟随系统，退出播放器或退出全屏时恢复进入前的值。
 * 音量走 `AudioManager` 的 `STREAM_MUSIC`；设备音量由系统固定（`isVolumeFixed`）时整段空实现。
 */
private class AndroidPlaybackGestureSystem(
    private val window: Window?,
    private val audio: AudioManager?,
) : PlaybackGestureSystem {
    /** 进入播放器前的窗口亮度；null 表示还没改过。 */
    private var originalBrightness: Float? = null

    override fun currentBrightness(): Float {
        val current = window?.attributes?.screenBrightness ?: return 1f
        if (current >= 0f) return current.coerceIn(0.01f, 1f)
        // 跟随系统时用系统亮度做起点；读不到就从满亮度开始。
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

    override fun adjustVolume(deltaFraction: Float) {
        val manager = audio ?: return
        if (manager.isVolumeFixed) return
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0 || deltaFraction == 0f) return
        val steps = ceil(abs(deltaFraction) * max).toInt().coerceAtLeast(1)
        val direction = if (deltaFraction > 0f) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        runCatching { manager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0) }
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
    // 退出页面时若还留着调过的亮度，恢复成进入前的值（-1f 跟随系统）。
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
