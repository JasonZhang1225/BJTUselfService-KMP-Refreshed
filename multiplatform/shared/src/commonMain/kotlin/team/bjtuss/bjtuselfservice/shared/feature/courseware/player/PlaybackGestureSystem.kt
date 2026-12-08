package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.runtime.Composable

/**
 * 播放器手势与系统返回键的平台能力注入点（Wave 6）。
 */
@Composable
internal expect fun rememberPlaybackGestureSystem(): PlaybackGestureSystem

/** 读屏（TalkBack / VoiceOver）是否开启；开启时手势层整体禁用，只保留可点按钮。 */
@Composable
internal expect fun rememberPlaybackScreenReaderEnabled(): Boolean

/**
 * 全屏状态拦截系统返回键/侧滑返回（Android 接 `OnBackPressedDispatcher`），
 * 优先退出全屏而不是直接关掉播放页（对标 PiliPlus `onPopInvokedWithResult`）。
 */
@Composable
internal expect fun PlaybackFullscreenBackHandler(enabled: Boolean, onBack: () -> Unit)
