package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackPlayerRequest

/**
 * 独立播放页（Wave 6）：整页黑底、只有画面与播放器自己的覆盖层。
 *
 * 页面不再套滚动容器、不画页面标题栏：竖屏顶部用宿主的原生玻璃栏，全屏时由
 * [PlaybackSystemChrome] 隐藏系统栏，标题与返回由 [PlaybackPlayerChrome] 作为画面覆盖层画。
 * 这样视频不会被玻璃栏压住左上角，长按也不会落到可选择的文字上。
 *
 * 生命周期：播放状态在 [PlaybackPlayerController] 里，引擎由 [rememberPlaybackEngine] 持有；
 * 页面销毁时两者一起释放，确认过的播放位置已由 [onConfirmedPosition] 写回会话级位置表，
 * 所以旋转、返回再进都能续播。
 */
@Composable
fun PlaybackPlayerScreen(
    request: PlaybackPlayerRequest,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** 播放中确认过的位置（节次键由调用方绑定），用于跨次续播。 */
    onConfirmedPosition: (Int) -> Unit = {},
) {
    val engine = rememberPlaybackEngine(request.streams, request.resumeMillis, onConfirmedPosition)
    // 引擎回报 streamLabels 之前先用请求里的标签，避免首帧前顶栏标题为空。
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

    // 竖屏不进全屏：系统栏保持可见；切到全屏时由平台实现隐藏系统栏并锁横屏。
    PlaybackSystemChrome(state.fullscreen)

    Box(modifier.background(Color.Black)) {
        PlaybackVideoSurface(controller, Modifier.fillMaxSize())
        PlaybackPlayerChrome(
            controller = controller,
            modifier = Modifier.fillMaxSize(),
            onBack = onBack,
        )
    }
}
