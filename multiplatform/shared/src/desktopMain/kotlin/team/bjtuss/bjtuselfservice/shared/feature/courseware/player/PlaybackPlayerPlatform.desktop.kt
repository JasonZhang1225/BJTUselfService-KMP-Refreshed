package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream

// 桌面端在系统浏览器播放（见 PlaybackPlayerHost.desktop.kt），App 内只保留占位。
@Composable
actual fun PlaybackVideoSurface(controller: PlaybackPlayerController, modifier: Modifier) = Unit

@Composable
actual fun rememberPlaybackEngine(
    streams: List<PlaybackStream>,
    resumeMillis: Int,
    onConfirmedPosition: (Int, Boolean) -> Unit,
): PlaybackEngine? = null

@Composable
actual fun PlaybackSystemChrome(fullscreen: Boolean) = Unit
