package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream

// iOS 真实实现由 Wave 6 播放器任务替换（AVPlayer 双路）；先保留可编译的最小占位。
@Composable
actual fun PlaybackVideoSurface(controller: PlaybackPlayerController, modifier: Modifier) {
    Box(modifier.background(Color.Black))
}

@Composable
actual fun rememberPlaybackEngine(
    streams: List<PlaybackStream>,
    resumeMillis: Int,
    onConfirmedPosition: (Int) -> Unit,
): PlaybackEngine? = null

@Composable
actual fun PlaybackSystemChrome(fullscreen: Boolean) = Unit
