package team.bjtuss.bjtuselfservice.shared.feature.courseware

/**
 * iOS 的在线播放已改为原生 `AVPlayer` 双路（见 `feature.courseware.player`）。
 * “选择画面”的静态预览已改为离屏单分片解码，见 `PlaybackPreview.ios.kt`；
 * 旧的内嵌 WebView 预览与交互桥已移除，列表滚动时不再有原生视图漂移。
 */
actual val playbackPlaysInApp: Boolean = true
actual val playbackRecordingDownloadAvailable: Boolean = false
actual fun openPlaybackInSystemBrowser(html: String): Boolean = false
actual fun playbackHlsEngineScript(): String? = null
