package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.MediaPlayer.MPVolumeView
import platform.UIKit.UIApplication
import platform.UIKit.UIAccessibilityIsVoiceOverRunning
import platform.UIKit.UIAccessibilityVoiceOverStatusDidChangeNotification
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UIScreen
import platform.UIKit.UISlider
import platform.UIKit.UIView
import platform.UIKit.UIWindow
import platform.Foundation.NSNotificationCenter

/**
 * iOS 的全屏手势能力：屏幕亮度与系统音量。
 *
 * - 亮度：直接写 `UIScreen.mainScreen.brightness`（这是系统级亮度），进入播放器时记下原值，
 *   离开页面或退出全屏时恢复。iOS 没有像 Android 那样只改当前窗口亮度的公开接口。
 * - 音量：`AVAudioSession` 不提供系统音量设置，只能用 `MPVolumeView` 的滑杆代理。滑杆只有在
 *   视图层级里才会被创建，所以这里把 `MPVolumeView` 放进一个离屏窗口子视图，透明度压到最低，
 *   用户看不到它，拖动时由系统弹出音量 HUD。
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

    override fun adjustVolume(deltaFraction: Float) {
        if (deltaFraction == 0f) return
        val slider = volumeSlider() ?: return
        val next = (slider.value + deltaFraction).coerceIn(0f, 1f)
        slider.setValue(next, animated = false)
        // 只有真的派发 valueChanged，系统音量与 HUD 才会跟着变。
        slider.sendActionsForControlEvents(UIControlEventValueChanged)
    }

    override fun restoreBrightness() {
        val original = originalBrightness ?: return
        originalBrightness = null
        UIScreen.mainScreen.brightness = original
    }

    /** 懒创建离屏 `MPVolumeView` 并取出它的 `UISlider`；拿不到就返回 null（设备不支持时静默降级）。 */
    private fun volumeSlider(): UISlider? {
        val host = volumeHost ?: run {
            val window = (UIApplication.sharedApplication.windows.firstOrNull { (it as? UIWindow)?.isKeyWindow == true } as? UIWindow)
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

    /** 页面离开时移除离屏视图，避免残留。 */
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
            object1 = null,
            mainQueue = platform.Foundation.NSOperationQueue.mainQueue,
        ) { enabled = UIAccessibilityIsVoiceOverRunning() }
        onDispose { center.removeObserver(observer) }
    }
    return enabled
}
