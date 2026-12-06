package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIApplication
import team.bjtuss.bjtuselfservice.shared.data.homework.isSchoolPlaybackStreamUrl
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream

/**
 * 画面层：两个 `AVPlayerLayer` 由 [IosPlaybackLayersView] 承载，Compose 控制层画在它上面。
 * 原生视图不接受触摸，避免与 Compose 手势层抢事件。
 */
@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
@Composable
actual fun PlaybackVideoSurface(controller: PlaybackPlayerController, modifier: Modifier) {
    val state by controller.state.collectAsState()
    val engine by IosPlaybackEngineRegistry.active.collectAsState()
    val players = engine?.activePlayers.orEmpty()
    UIKitView(
        factory = { IosPlaybackLayersView() },
        modifier = modifier,
        update = { view -> view.bind(players, state.layout, state.streamLabels.size) },
        onRelease = { view -> view.unbind() },
        properties = UIKitInteropProperties(
            // 原生层只负责显示：放在 Compose 内容之下，触摸与读屏全部交给 Compose。
            placedAsOverlay = false,
            isNativeAccessibilityEnabled = false,
        ),
    )
}

/**
 * 引擎与播放页一样长：`streams` 变化（换课节/换默认两路）才重建，`resumeMillis` 只在创建时读取一次，
 * 之后续播位置由 `onConfirmedPosition` 写回。
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun rememberPlaybackEngine(
    streams: List<PlaybackStream>,
    resumeMillis: Int,
    onConfirmedPosition: (Int) -> Unit,
): PlaybackEngine? {
    val safeStreams = remember(streams) {
        streams.filter { isSchoolPlaybackStreamUrl(it.hlsUrl) }.take(2)
    }
    if (safeStreams.isEmpty()) return null
    val currentOnConfirmedPosition = rememberUpdatedState(onConfirmedPosition)
    val engine = remember(safeStreams) {
        IosPlaybackEngine(safeStreams, resumeMillis) { position -> currentOnConfirmedPosition.value(position) }
    }
    // 建立 AVPlayer 与周期观察会启动网络加载，放在一次性副作用里，不在组合路径上做。
    LaunchedEffect(engine) { engine.start() }
    DisposableEffect(engine) {
        onDispose { engine.release() }
    }
    return engine
}

/**
 * 全屏常亮；退出全屏（或页面离开）恢复宿主原来的设置。
 *
 * 隐藏状态栏需要宿主 `UIViewController.prefersStatusBarHidden` 配合，Swift 侧本轮不改，
 * 因此这里不做状态栏处理，控制层由 Compose 按安全区自行留白。屏幕旋转也交给系统。
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun PlaybackSystemChrome(fullscreen: Boolean) {
    val application = UIApplication.sharedApplication
    DisposableEffect(fullscreen) {
        val previous = application.idleTimerDisabled
        if (fullscreen) application.idleTimerDisabled = true
        onDispose { application.idleTimerDisabled = previous }
    }
}
