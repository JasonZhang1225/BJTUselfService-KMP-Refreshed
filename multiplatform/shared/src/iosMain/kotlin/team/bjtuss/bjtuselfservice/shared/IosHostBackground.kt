package team.bjtuss.bjtuselfservice.shared

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSNotificationCenter
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** Swift 宿主监听此通知，给已存在的 Compose 宿主视图与顶栏玻璃重新取色。 */
const val HOST_BACKGROUND_DID_CHANGE_NOTIFICATION = "BJTUHostBackgroundDidChange"

/**
 * iOS 宿主（UIKit）在 Compose 首帧之前显示的底色，也是顶栏液态玻璃色调的来源。
 *
 * 共享层每次解析出主题配色后调用 [publish]；Swift 侧的动态 `UIColor` 按 traits 读取，
 * 因此浅色/深色切换不需要额外通知。读写都发生在主线程（Compose 组合与 UIKit 布局）。
 */
object IosHostBackground {
    // 与 ThemePlatform.ios.kt 的默认背景一致，作为共享层尚未发布时的初值。
    private var lightArgb: Long = 0xFFF4F5F9
    private var darkArgb: Long = 0xFF101216

    /** 0xAARRGGBB；Swift 侧按 `traits.userInterfaceStyle` 取对应值。 */
    fun backgroundArgb(darkTheme: Boolean): Long = if (darkTheme) darkArgb else lightArgb

    @OptIn(ExperimentalForeignApi::class)
    internal fun publish(light: Color, dark: Color) {
        val nextLight = light.toArgb().toLong() and 0xFFFFFFFF
        val nextDark = dark.toArgb().toLong() and 0xFFFFFFFF
        if (nextLight == lightArgb && nextDark == darkArgb) return
        lightArgb = nextLight
        darkArgb = nextDark
        // 组合期间不直接回调宿主：等本轮主线程任务结束再让 UIKit 重新取色。
        dispatch_async(dispatch_get_main_queue()) {
            NSNotificationCenter.defaultCenter.postNotificationName(
                HOST_BACKGROUND_DID_CHANGE_NOTIFICATION,
                `object` = null,
            )
        }
    }
}
