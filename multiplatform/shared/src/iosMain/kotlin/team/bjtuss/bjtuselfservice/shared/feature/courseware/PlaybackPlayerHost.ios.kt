package team.bjtuss.bjtuselfservice.shared.feature.courseware

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.interop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.MediaPlayer.MPVolumeView
import platform.UIKit.UIAccessibilityIsVoiceOverRunning
import platform.UIKit.UIAccessibilityVoiceOverStatusDidChangeNotification
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UIScreen
import platform.UIKit.UISlider
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKUserContentController
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream
import platform.WebKit.WKAudiovisualMediaTypeNone
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKNavigationTypeOther
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore
import platform.darwin.NSObject

actual val playbackPlaysInApp: Boolean = true
actual val playbackRecordingDownloadAvailable: Boolean = false

/** 播放页是本地 HTML：只放行首次加载，页面内任何跳转都拦掉。 */
private class PlaybackNavigationDelegate : NSObject(), WKNavigationDelegateProtocol {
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
            if (allow) {
                WKNavigationActionPolicy.WKNavigationActionPolicyAllow
            } else {
                WKNavigationActionPolicy.WKNavigationActionPolicyCancel
            },
        )
    }
}

private const val PLAYBACK_CHANNEL = "playbackInteraction"

@OptIn(ExperimentalForeignApi::class)
private class PlaybackInteractionBridge(private val session: () -> PlaybackPlayerSession) :
    NSObject(), WKScriptMessageHandlerProtocol {
    var webView: WKWebView? = null
    var volumeView: MPVolumeView? = null
    private var pageReady = false
    private var originalBrightness: Double? = null
    private var gestureBrightness = 0.0
    private var gestureVolume: Float? = null
    private var appliedOptions: Pair<Boolean, Float>? = null

    fun updateOptions() {
        if (!pageReady) return
        val state = session()
        val options = (state.gestures && !UIAccessibilityIsVoiceOverRunning()) to state.boost
        if (options == appliedOptions) return
        appliedOptions = options
        val speed = if (state.boost == PlaybackTuning.alternateBoost) PlaybackTuning.alternateBoost else PlaybackTuning.defaultBoost
        webView?.evaluateJavaScript("window.playbackOptions(${options.first}, $speed)", null)
    }

    fun restoreBrightness() {
        originalBrightness?.let { UIScreen.mainScreen.brightness = it }
        originalBrightness = null
        gestureVolume = null
    }

    fun suspendPlayback() {
        restoreBrightness()
        webView?.evaluateJavaScript(
            "if (window.playbackSuspend) window.playbackSuspend(); else document.querySelectorAll('video').forEach(v => v.pause());",
            null,
        )
    }

    override fun userContentController(userContentController: WKUserContentController, didReceiveScriptMessage: WKScriptMessage) {
        if (didReceiveScriptMessage.name != PLAYBACK_CHANNEL || !didReceiveScriptMessage.frameInfo.mainFrame || webView == null) return
        val body = didReceiveScriptMessage.body as? Map<*, *> ?: return
        val value = (body["value"] as? NSNumber)?.doubleValue?.takeIf { it.isFinite() } ?: return
        val screen = UIScreen.mainScreen
        when (body["command"]) {
            "ready" -> { pageReady = true; updateOptions() }
            "position" -> if (value in 0.0..Int.MAX_VALUE.toDouble()) session().onConfirmedPosition(value.toInt())
            "brightnessStart" -> if (session().gestures && !UIAccessibilityIsVoiceOverRunning()) {
                gestureBrightness = screen.brightness
                if (originalBrightness == null) originalBrightness = gestureBrightness
            }
            "brightness" -> if (originalBrightness != null && !UIAccessibilityIsVoiceOverRunning()) {
                screen.brightness = (gestureBrightness + value).coerceIn(0.01, 1.0)
            }
            "resetBrightness" -> restoreBrightness()
            "volumeStart" -> gestureVolume = volumeSlider()?.value
            "volume" -> if (session().gestures && !UIAccessibilityIsVoiceOverRunning()) {
                val start = gestureVolume ?: return
                val slider = volumeSlider() ?: return
                slider.setValue((start + value).coerceIn(0.0, 1.0).toFloat(), animated = false)
                slider.sendActionsForControlEvents(UIControlEventValueChanged)
            }
        }
    }

    // MPVolumeView supplies the system output slider, including the active audio route.
    private fun volumeSlider(): UISlider? = volumeView?.subviews?.filterIsInstance<UISlider>()?.firstOrNull()

    fun released() {
        restoreBrightness()
        pageReady = false
        appliedOptions = null
        webView = null
        volumeView = null
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun PlaybackPlayerView(html: String, baseUrl: String, modifier: Modifier, streams: List<PlaybackStream>, session: PlaybackPlayerSession) {
    val delegate = remember(html, baseUrl) { PlaybackNavigationDelegate() }
    val currentSession = rememberUpdatedState(session)
    val bridge = remember(delegate) { PlaybackInteractionBridge { currentSession.value } }
    DisposableEffect(bridge) {
        val notifications = NSNotificationCenter.defaultCenter
        val focus = notifications.addObserverForName(UIApplicationWillResignActiveNotification, null, NSOperationQueue.mainQueue) {
            bridge.suspendPlayback()
        }
        val voiceOver = notifications.addObserverForName(UIAccessibilityVoiceOverStatusDidChangeNotification, null, NSOperationQueue.mainQueue) {
            if (UIAccessibilityIsVoiceOverRunning()) bridge.restoreBrightness()
            bridge.updateOptions()
        }
        onDispose {
            notifications.removeObserver(focus)
            notifications.removeObserver(voiceOver)
        }
    }
    UIKitView(
        modifier = modifier,
        accessibilityEnabled = true,
        factory = {
            val config = WKWebViewConfiguration()
            config.websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore()
            config.allowsInlineMediaPlayback = true
            config.preferences.elementFullscreenEnabled = true
            config.allowsPictureInPictureMediaPlayback = false
            config.mediaTypesRequiringUserActionForPlayback = WKAudiovisualMediaTypeNone
            if (session.enhanced) config.userContentController.addScriptMessageHandler(bridge, PLAYBACK_CHANNEL)
            val webView = WKWebView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0), configuration = config)
            webView.navigationDelegate = delegate
            webView.setOpaque(false)
            webView.backgroundColor = UIColor.blackColor
            webView.scrollView.backgroundColor = UIColor.blackColor
            bridge.webView = webView
            if (session.enhanced) {
                val systemVolume = MPVolumeView(frame = CGRectMake(-44.0, -44.0, 44.0, 44.0))
                systemVolume.alpha = 0.01
                systemVolume.userInteractionEnabled = false
                webView.addSubview(systemVolume)
                bridge.volumeView = systemVolume
            }
            webView.loadHTMLString(html, baseURL = NSURL(string = baseUrl))
            webView
        },
        update = { bridge.updateOptions() },
        onRelease = { webView ->
            bridge.released()
            webView.configuration.userContentController.removeScriptMessageHandlerForName(PLAYBACK_CHANNEL)
            webView.stopLoading()
            webView.navigationDelegate = null
            webView.loadHTMLString("", baseURL = null)
        },
    )
}

actual fun openPlaybackInSystemBrowser(html: String): Boolean = false

@Composable
actual fun PlaybackFramePreview(url: String, fallbackLabel: String, modifier: Modifier) {
    key(url) {
        PlaybackPlayerView(
            html = androidx.compose.runtime.remember(url) { buildPlaybackPreviewHtml(url) },
            baseUrl = url.substringBefore("://") + "://" + url.substringAfter("://").substringBefore('/') + "/",
            modifier = modifier,
            session = PlaybackPlayerSession(enhanced = false),
        )
    }
}
