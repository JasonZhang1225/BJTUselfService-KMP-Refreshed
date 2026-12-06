package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.runtime.Composable

/**
 * 播放器手势所需的平台能力注入点（Wave 6）。
 *
 * commonMain 只声明 expect：接口 [PlaybackGestureSystem] 与两个 CompositionLocal 都在
 * `PlaybackGestureLayer.kt` 里，避免这里再出现 `android.*` 之类平台类型。
 * Android 的 actual 在 `androidMain/.../player/PlaybackGestureSystem.android.kt`；
 * iOS 与桌面端的 actual 由编排者在合入时补（桌面端在系统浏览器播放，不会进入播放页）。
 */
@Composable
internal expect fun rememberPlaybackGestureSystem(): PlaybackGestureSystem

/** 读屏（TalkBack / VoiceOver）是否开启；开启时手势层整体禁用，只保留可点按钮。 */
@Composable
internal expect fun rememberPlaybackScreenReaderEnabled(): Boolean
