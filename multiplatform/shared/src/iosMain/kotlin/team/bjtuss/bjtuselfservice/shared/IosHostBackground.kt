package team.bjtuss.bjtuselfservice.shared

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.cinterop.ExperimentalForeignApi
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalettes
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import platform.Foundation.NSNotificationCenter
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** Swift 宿主监听此通知，给已存在的 Compose 宿主视图与顶栏玻璃重新取色。 */
const val HOST_BACKGROUND_DID_CHANGE_NOTIFICATION = "BJTUHostBackgroundDidChange"

/**
 * iOS 宿主（UIKit）在 Compose 首帧之前显示的底色，也是顶栏液态玻璃色调的来源。
 *
 * 共享层按已选色卡和配色风格解析两套底色后调用 [publish]；Swift 侧的动态 `UIColor` 按 traits 读取，
 * 因此浅色/深色切换不需要额外通知。读写都发生在主线程（Compose 组合与 UIKit 布局）。
 */
object IosHostBackground {
    // 与 ThemePlatform.ios.kt 的默认背景一致，作为共享层尚未发布时的初值。
    private var lightArgb = MonetPalettes.brand.light.pageCanvas.hostArgb()
    private var darkArgb = MonetPalettes.brand.dark.pageCanvas.hostArgb()
    private var darkOverride: Boolean? = null

    /** 0xAARRGGBB；Swift 侧按 `traits.userInterfaceStyle` 取对应值。 */
    fun backgroundArgb(darkTheme: Boolean): Long = if (darkOverride ?: darkTheme) darkArgb else lightArgb

    @OptIn(ExperimentalForeignApi::class)
    internal fun publish(light: Color, dark: Color, darkThemeOverride: Boolean?) {
        val nextLight = light.hostArgb()
        val nextDark = dark.hostArgb()
        if (nextLight == lightArgb && nextDark == darkArgb && darkThemeOverride == darkOverride) return
        darkOverride = darkThemeOverride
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

private fun Color.hostArgb(): Long = toArgb().toLong() and 0xFFFFFFFF
