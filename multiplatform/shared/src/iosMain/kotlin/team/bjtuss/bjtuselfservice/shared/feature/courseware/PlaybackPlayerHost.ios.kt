package team.bjtuss.bjtuselfservice.shared.feature.courseware

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.interop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSURL
import platform.UIKit.UIColor
import platform.WebKit.WKAudiovisualMediaTypeNone
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKNavigationTypeOther
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore
import platform.darwin.NSObject

/**
 * iOS 的在线播放已改为原生 `AVPlayer` 双路（见 `feature.courseware.player`），
 * 这里只保留“选择画面”用的静态预览：一个自动跳到第 10 分钟、截一帧就停的静音 WebView。
 * 旧的内嵌双路 HTML 播放器与交互桥已随 Wave 6 删除。
 */
actual val playbackPlaysInApp: Boolean = true
actual val playbackRecordingDownloadAvailable: Boolean = false
actual fun openPlaybackInSystemBrowser(html: String): Boolean = false
actual fun playbackHlsEngineScript(): String? = null

/** 预览页只允许首次加载，页面内任何跳转都拦掉。 */
private class PreviewNavigationDelegate : NSObject(), WKNavigationDelegateProtocol {
    private var initialLoad = true

    override fun webView(
        webView: WKWebView,
        decidePolicyForNavigationAction: WKNavigationAction,
        decisionHandler: (WKNavigationActionPolicy) -> Unit,
    ) {
        val allow = initialLoad && decidePolicyForNavigationAction.navigationType == WKNavigationTypeOther &&
            decidePolicyForNavigationAction.targetFrame?.mainFrame == true
        if (allow) initialLoad = false
        decisionHandler(
            if (allow) WKNavigationActionPolicy.WKNavigationActionPolicyAllow
            else WKNavigationActionPolicy.WKNavigationActionPolicyCancel,
        )
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun PlaybackFramePreview(url: String, fallbackLabel: String, modifier: Modifier) {
    key(url) {
        val html = remember(url) { buildPlaybackPreviewHtml(url) }
        val baseUrl = remember(url) { previewBaseUrl(url) }
        val delegate = remember(url) { PreviewNavigationDelegate() }
        UIKitView(
            modifier = modifier,
            factory = {
                val config = WKWebViewConfiguration()
                config.websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore()
                config.allowsInlineMediaPlayback = true
                config.mediaTypesRequiringUserActionForPlayback = WKAudiovisualMediaTypeNone
                WKWebView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0), configuration = config).apply {
                    navigationDelegate = delegate
                    opaque = false
                    backgroundColor = UIColor.blackColor
                    scrollView.backgroundColor = UIColor.blackColor
                    loadHTMLString(html, baseURL = NSURL(string = baseUrl))
                }
            },
            onRelease = { webView ->
                webView.stopLoading()
                webView.navigationDelegate = null
                webView.loadHTMLString("", baseURL = null)
            },
        )
    }
}

/** 页面与媒体同源加载，避免相对路径与 CORS 问题；地址来自已校验的学校 HTTPS 流。 */
private fun previewBaseUrl(url: String): String =
    url.substringBefore("://") + "://" + url.substringAfter("://").substringBefore('/') + "/"
