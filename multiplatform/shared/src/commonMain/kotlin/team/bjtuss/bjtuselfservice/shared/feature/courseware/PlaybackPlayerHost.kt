package team.bjtuss.bjtuselfservice.shared.feature.courseware

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** iOS 用 WKWebView，Android 用系统 MediaPlayer；桌面端交给系统浏览器。 */
expect val playbackPlaysInApp: Boolean

/**
 * 课程回放录像的下载与合成是否对用户开放。
 * 仅 Windows / macOS 为 true；Android / iOS 只保留在线播放（课件文件下载不受此项影响）。
 */
expect val playbackRecordingDownloadAvailable: Boolean

/** 把播放页写进应用临时目录并用系统浏览器打开；不支持的平台返回 false。 */
expect fun openPlaybackInSystemBrowser(html: String): Boolean

/**
 * 桌面浏览器播放页的内联 MSE 引擎脚本（hls.js），用于不支持原生 HLS 的浏览器（Edge/Chrome/Firefox）。
 * 随 shared 桌面资源打包（`desktopMain/resources/playback/`）；资源缺失或非桌面平台返回 null，
 * 模板会退回“仅原生 HLS”的注释占位。iOS 的 WKWebView 与 Safari 自带原生 HLS，不参与。
 */
expect fun playbackHlsEngineScript(): String?

/**
 * 单路画面的静态预览（取第 10 分钟左右的一帧），用来在选择画面时认出是哪一路。
 * iOS 用 WebView、Android 用系统 MediaPlayer 解 HLS；macOS 调用随 App 打包的 AVFoundation 截帧小程序；
 * 其他平台没有预览时显示 [fallbackLabel]。
 */
@Composable
expect fun PlaybackFramePreview(url: String, fallbackLabel: String, modifier: Modifier = Modifier)
