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
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplication
import team.bjtuss.bjtuselfservice.shared.data.homework.isSchoolPlaybackStreamUrl
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream

internal const val IOS_PLAYBACK_FULLSCREEN_NOTIFICATION = "BJTUPlaybackFullscreenChanged"
internal const val IOS_PLAYBACK_FULLSCREEN_KEY = "fullscreen"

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
    onConfirmedPosition: (Int, Boolean) -> Unit,
): PlaybackEngine? {
    val safeStreams = remember(streams) {
        streams.filter { isSchoolPlaybackStreamUrl(it.hlsUrl) }.take(2)
    }
    if (safeStreams.isEmpty()) return null
    val currentOnConfirmedPosition = rememberUpdatedState(onConfirmedPosition)
    val engine = remember(safeStreams) {
        IosPlaybackEngine(safeStreams, resumeMillis) { position, final -> currentOnConfirmedPosition.value(position, final) }
    }
    LaunchedEffect(engine) { engine.start() }
    DisposableEffect(engine) {
        onDispose { engine.release() }
    }
    return engine
}

/**
 * iOS 真全屏桥接：保持屏幕常亮，并通过 `NSNotificationCenter` 通知原生宿主
 * （`TabRootNavigationController` / `NativeNavigationController`）隐藏/恢复导航栏、底栏、
 * 状态栏并切换横屏方向。退出全屏或页面离开时自动还原。
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun PlaybackSystemChrome(fullscreen: Boolean) {
    val application = UIApplication.sharedApplication
    DisposableEffect(fullscreen) {
        val previousIdle = application.idleTimerDisabled
        if (fullscreen) application.idleTimerDisabled = true
        postIosPlaybackFullscreen(fullscreen)
        onDispose {
            application.idleTimerDisabled = previousIdle
            if (fullscreen) postIosPlaybackFullscreen(false)
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun postIosPlaybackFullscreen(fullscreen: Boolean) {
    NSNotificationCenter.defaultCenter.postNotificationName(
        aName = IOS_PLAYBACK_FULLSCREEN_NOTIFICATION,
        `object` = null,
        userInfo = mapOf(IOS_PLAYBACK_FULLSCREEN_KEY to fullscreen),
    )
}
