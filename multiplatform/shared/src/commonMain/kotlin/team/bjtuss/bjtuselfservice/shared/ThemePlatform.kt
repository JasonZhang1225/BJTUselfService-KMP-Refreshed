package team.bjtuss.bjtuselfservice.shared

import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetVariant
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 平台默认色板（不含用户选择的色卡；色卡叠加见 `feature/theme/ThemeResolution.kt`）。
 * Android 在 [dynamicColorEnabled] 且系统支持时用 Material You 动态取色；
 * iOS/macOS/Windows 固定品牌色，忽略动态取色开关（设置页也不展示壁纸取色）。
 *
 * 默认品牌色与 `MonetPalettes` 的第一组色卡「交大蓝」是同一份生成结果，
 * 所以「不选色卡」与「选中交大蓝」在视觉上完全一致。
 */
@Composable
internal expect fun platformColorScheme(
    darkTheme: Boolean,
    dynamicColorEnabled: Boolean,
    increasedContrast: Boolean,
): ColorScheme

/** 当前平台是否提供「动态取色」设置项（仅 Android，且需要 Android 12 才有壁纸取色）。 */
expect fun platformSupportsDynamicColor(): Boolean

/**
 * 把当前配色下 Compose 宿主在首帧之前应显示的底色同步给平台宿主。
 *
 * 只有 iOS 需要：UIKit 在 Compose 首帧之前先画宿主底色，顶栏液态玻璃的色调也取自同一个颜色，
 * 底色与 [androidx.compose.material3.ColorScheme.background] 不一致会闪白或在深色页面上出现亮带。
 * Android / 桌面宿主没有这层预绘制底色，实现为空操作。
 */
internal expect fun publishPlatformHostBackground(
    paletteId: String?,
    increasedContrast: Boolean,
    pureBlack: Boolean = false,
    darkThemeOverride: Boolean? = null,
    paletteVariant: MonetVariant = MonetVariant.STANDARD,
)

/**
 * Keep platform system controls readable over the resolved root canvas.
 *
 * 桌面端同时在这里应用原生窗口材质（macOS 侧边栏模糊 / Windows 11 云母），
 * 返回材质是否真实生效；移动端恒为 false，侧栏/页面保持原有实色。
 */
@Composable
internal expect fun ApplyPlatformSystemBarAppearance(
    background: Color,
    windowMaterialEnabled: Boolean,
): Boolean
