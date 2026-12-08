package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackPlayerRequest

/**
 * 独立播放页（Wave 6，对标 PiliPlus `PLVideoPlayer`）：整页黑底，只有画面、手势层与播放器覆盖层。
 *
 * 叠放顺序固定为「画面 → 手势层 → chrome」：手势层拿不到 chrome 已消费的事件，
 * 亮度/音量纵滑也不会挡住进度条与按钮；全屏时隐藏宽屏侧栏与系统栏，按系统返回键优先退出全屏。
 */
@Composable
fun PlaybackPlayerScreen(
    request: PlaybackPlayerRequest,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** 播放中确认过的位置（节次键由调用方绑定），用于跨次续播。 */
    onConfirmedPosition: (Int) -> Unit = {},
    /** 全屏变化通知壳层：宽屏/桌面全屏时隐藏 App 侧栏，退出或离页时恢复。 */
    onFullscreenChange: (Boolean) -> Unit = {},
) {
    val engine = rememberPlaybackEngine(request.streams, request.resumeMillis, onConfirmedPosition)
    val controller = remember(engine) {
        PlaybackPlayerController(
            engine,
            PlaybackPlayerState(streamLabels = request.streams.map { it.kind.label }),
        )
    }
    DisposableEffect(controller) {
        onDispose { controller.release() }
    }
    val state by controller.state.collectAsState()
    val latestFullscreenChange = rememberUpdatedState(onFullscreenChange)
    LaunchedEffect(state.fullscreen) { latestFullscreenChange.value(state.fullscreen) }
    DisposableEffect(Unit) {
        onDispose { latestFullscreenChange.value(false) }
    }

    // 全屏状态下按系统返回键先退出全屏（与顶栏返回键一致）。
    PlaybackFullscreenBackHandler(enabled = state.fullscreen) {
        controller.setFullscreen(false)
    }

    // 切到全屏时由平台实现隐藏系统栏、锁横屏（手机）与常亮。
    PlaybackSystemChrome(state.fullscreen)

    CompositionLocalProvider(
        LocalPlaybackGestureSystem provides rememberPlaybackGestureSystem(),
        LocalPlaybackScreenReaderEnabled provides rememberPlaybackScreenReaderEnabled(),
    ) {
        Box(modifier.background(PlaybackPlayerTokens.videoBackground)) {
            PlaybackVideoSurface(controller, Modifier.fillMaxSize())
            PlaybackGestureLayer(controller, Modifier.fillMaxSize())
            PlaybackPlayerChrome(
                controller = controller,
                modifier = Modifier.fillMaxSize(),
                onBack = onBack,
                title = request.title,
                subtitle = request.subtitle,
            )
        }
    }
}
