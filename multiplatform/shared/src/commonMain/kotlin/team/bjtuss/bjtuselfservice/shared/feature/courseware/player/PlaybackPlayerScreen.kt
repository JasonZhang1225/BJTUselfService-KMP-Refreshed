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
import androidx.compose.runtime.mutableStateOf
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
    /** 长按倍速初始档位（1.5× / 2× / 3×，默认 2×）。 */
    initialBoostRate: Float = DEFAULT_PLAYBACK_BOOST_RATE,
    /** 用户在「更多」面板调整长按倍速后回调持久化。 */
    onBoostRateChange: (Float) -> Unit = {},
    /** 播放中确认过的位置（节次键由调用方绑定），用于跨次续播。 */
    onConfirmedPosition: (Int) -> Unit = {},
    /** 从播放转为暂停/停止时回调，用于把续播位置立即同步到其他设备。 */
    onPause: () -> Unit = {},
    /** 全屏变化通知壳层：宽屏/桌面全屏时隐藏 App 侧栏，退出或离页时恢复。 */
    onFullscreenChange: (Boolean) -> Unit = {},
) {
    val engine = rememberPlaybackEngine(request.streams, request.resumeMillis, onConfirmedPosition)
    val safeInitialBoost = initialBoostRate.takeIf { it in playbackBoostRates } ?: DEFAULT_PLAYBACK_BOOST_RATE
    val controller = remember(engine) {
        PlaybackPlayerController(
            engine,
            PlaybackPlayerState(
                streamLabels = request.streams.map { it.kind.label },
                boostRate = safeInitialBoost,
            ),
        )
    }
    DisposableEffect(controller) {
        onDispose { controller.release() }
    }
    val state by controller.state.collectAsState()
    val latestPause = rememberUpdatedState(onPause)
    val wasPlaying = remember { mutableStateOf(false) }
    LaunchedEffect(state.playing) {
        if (wasPlaying.value && !state.playing) latestPause.value()
        wasPlaying.value = state.playing
    }
    val latestBoostRateChange = rememberUpdatedState(onBoostRateChange)
    LaunchedEffect(state.boostRate) { latestBoostRateChange.value(state.boostRate) }

    val latestFullscreenChange = rememberUpdatedState(onFullscreenChange)
    LaunchedEffect(state.fullscreen) { latestFullscreenChange.value(state.fullscreen) }
    DisposableEffect(Unit) {
        onDispose { latestFullscreenChange.value(false) }
    }

    // 教学遮罩 / 「更多」抽屉打开或全屏状态下按系统返回键：按层级逐次关闭，不直接离开播放页。
    PlaybackFullscreenBackHandler(
        enabled = state.showGestureGuide || state.morePanelVisible || state.fullscreen,
    ) {
        when {
            state.showGestureGuide -> controller.setShowGestureGuide(false)
            state.morePanelVisible -> controller.setMorePanelVisible(false)
            else -> controller.setFullscreen(false)
        }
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
