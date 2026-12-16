package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.runtime.Composable

/**
 * 桌面端不会进入 App 内播放页（回放在系统浏览器播放，见 `PlaybackPlayerHost.desktop.kt`），
 * 这里只提供空实现，保证 expect 在四个目标上都能落地。
 */
private object DesktopPlaybackGestureSystem : PlaybackGestureSystem {
    override fun setScreenBrightness(fraction: Float) = Unit
    override fun setVolume(fraction: Float) = Unit
    override fun restoreBrightness() = Unit
}

@Composable
internal actual fun rememberPlaybackGestureSystem(): PlaybackGestureSystem = DesktopPlaybackGestureSystem

@Composable
internal actual fun rememberPlaybackScreenReaderEnabled(): Boolean = false

@Composable
internal actual fun PlaybackFullscreenBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit
