package team.bjtuss.bjtuselfservice.shared

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 桌面端原生窗口材质能力（仅 macOS / Windows 桌面宿主）。
 *
 * - [MACOS_VIBRANCY]：macOS `NSVisualEffectView` 侧边栏背景模糊。
 * - [WINDOWS_MICA]：Windows 11 22H2（Build 22621+）DWM 云母。
 * - [WINDOWS_MICA_UNAVAILABLE]：Windows 10/旧版 Windows 11，设置项置灰说明。
 * - [NONE]：移动端或其它平台，不展示设置项。
 */
enum class WindowMaterialSupport {
    NONE,
    MACOS_VIBRANCY,
    WINDOWS_MICA,
    WINDOWS_MICA_UNAVAILABLE,
}

/** 当前平台实际可用的原生窗口材质；结果只取决于运行环境，不随偏好变化。 */
expect fun platformWindowMaterialSupport(): WindowMaterialSupport

/**
 * 原生材质此刻是否已经生效。
 *
 * 只有在宿主成功应用原生材质后才为 true；侧栏据此决定画实色底色还是极轻主题色遮罩。
 * 平台不支持、macOS 非 Metal 后端、窗口句柄尚未就绪时为 false，保证可以随时退回纯色侧栏。
 * Windows 上 true 表示 DWM 云母已写入、侧栏改用材质配色（客户区仍是实色，见
 * `DesktopWindowAppearance` 的平台差异说明）。
 */
val LocalWindowMaterialActive = staticCompositionLocalOf { false }
