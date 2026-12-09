package team.bjtuss.bjtuselfservice.shared.feature.courseware

/**
 * Android 端 App 内播放（Wave 6）。
 *
 * 正式播放已搬到独立播放页（`feature.courseware.player`），这里只保留三端 expect 的落地点；
 * “选择画面”的静态预览已改为离屏单分片解码，见 `PlaybackPreview.android.kt`。
 */
actual val playbackPlaysInApp: Boolean = true
actual val playbackRecordingDownloadAvailable: Boolean = false
actual fun openPlaybackInSystemBrowser(html: String): Boolean = false
actual fun playbackHlsEngineScript(): String? = null
