package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.outputVolume
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSNotificationCenter
import platform.MediaPlayer.MPVolumeView
import platform.UIKit.UIAccessibilityIsVoiceOverRunning
import platform.UIKit.UIAccessibilityVoiceOverStatusDidChangeNotification
import platform.UIKit.UIApplication
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UIScreen
import platform.UIKit.UISlider
import platform.UIKit.UIView
import platform.UIKit.UIWindow

/**
 * iOS 的播放器手势能力：屏幕亮度与系统绝对音量（对标 PiliPlus iOS 体验）。
 *
 * - 亮度：读写 `UIScreen.mainScreen.brightness`，离开页面恢复进入前的值。
 * - 音量：读 `AVAudioSession.sharedInstance().outputVolume` 得到真实百分比，写通过离屏
 *   `MPVolumeView` 的 `UISlider` 直接设绝对值（避免系统音量大弹窗遮挡，由 PiliPlus 居中胶囊展示）。
 * - 读屏：`UIAccessibilityIsVoiceOverRunning()`。
 */
@OptIn(ExperimentalForeignApi::class)
private class IosPlaybackGestureSystem : PlaybackGestureSystem {
    private var originalBrightness: Double? = null
    private var volumeView: MPVolumeView? = null
    private var volumeHost: UIView? = null

    override fun currentBrightness(): Float =
        UIScreen.mainScreen.brightness.toFloat().coerceIn(0.01f, 1f)

    override fun setScreenBrightness(fraction: Float) {
        val screen = UIScreen.mainScreen
        if (originalBrightness == null) originalBrightness = screen.brightness
        screen.brightness = fraction.coerceIn(0.01f, 1f).toDouble()
    }

    override fun currentVolume(): Float =
        runCatching { AVAudioSession.sharedInstance().outputVolume.coerceIn(0f, 1f) }.getOrDefault(0.5f)

    override fun setVolume(fraction: Float) {
        val slider = volumeSlider() ?: return
        val target = fraction.coerceIn(0f, 1f)
        slider.setValue(target, animated = false)
        slider.sendActionsForControlEvents(UIControlEventValueChanged)
    }

    override fun restoreBrightness() {
        val original = originalBrightness ?: return
        originalBrightness = null
        UIScreen.mainScreen.brightness = original
    }

    /** 懒创建离屏 `MPVolumeView` 并取出它的 `UISlider`；放离屏容器可抑制系统音量框弹出。 */
    private fun volumeSlider(): UISlider? {
        val host = volumeHost ?: run {
            val window = (UIApplication.sharedApplication.windows
                .firstOrNull { (it as? UIWindow)?.isKeyWindow() == true } as? UIWindow)
                ?: (UIApplication.sharedApplication.windows.firstOrNull() as? UIWindow)
                ?: return null
            val container = UIView(frame = CGRectMake(-2048.0, -2048.0, 120.0, 40.0))
            container.alpha = 0.01
            val view = MPVolumeView(frame = CGRectMake(0.0, 0.0, 120.0, 40.0))
            container.addSubview(view)
            window.addSubview(container)
            volumeHost = container
            volumeView = view
            container
        }
        host.layoutIfNeeded()
        volumeView?.layoutIfNeeded()
        return volumeView?.subviews?.firstOrNull { it is UISlider } as? UISlider
    }

    fun dispose() {
        restoreBrightness()
        volumeHost?.removeFromSuperview()
        volumeHost = null
        volumeView = null
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun rememberPlaybackGestureSystem(): PlaybackGestureSystem {
    val system = remember { IosPlaybackGestureSystem() }
    DisposableEffect(system) {
        onDispose { system.dispose() }
    }
    return system
}

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun rememberPlaybackScreenReaderEnabled(): Boolean {
    var enabled by remember { mutableStateOf(UIAccessibilityIsVoiceOverRunning()) }
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val observer = center.addObserverForName(
            UIAccessibilityVoiceOverStatusDidChangeNotification,
            null,
            platform.Foundation.NSOperationQueue.mainQueue,
        ) { enabled = UIAccessibilityIsVoiceOverRunning() }
        onDispose { center.removeObserver(observer) }
    }
    return enabled
}

@Composable
internal actual fun PlaybackFullscreenBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit
