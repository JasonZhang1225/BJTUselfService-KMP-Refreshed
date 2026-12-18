package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * 集中语义表面角色。
 *
 * 页面**禁止**散乱猜测 `surfaceVariant` / `surfaceContainerLow` / `surfaceContainerLowest`：
 * 同一个角色在 15 组莫奈色卡与 Android 壁纸动态取色（`dynamicLightColorScheme` /
 * `dynamicDarkColorScheme`）下必须落到同一个明度阶梯上，否则前景和背景会糊成一片。
 *
 * 映射规则（按当前 [ColorScheme] 的实际明暗判定，不看调用方传进来的布尔值）：
 *
 * | 角色 | 浅色 | 深色 / 纯黑 |
 * | --- | --- | --- |
 * | [pageCanvas] | `surfaceContainer`（tone 92–94，壁纸取色为 94） | `background`（tone 6–8，纯黑为 `#000000`） |
 * | [contentCard] | `surfaceContainerLowest`（tone 100，比画布高 6–7 阶） | `surfaceContainer`（tone 12–16，比暗底高 6–10 阶） |
 * | [nestedSurface] | `surfaceContainer`（落在纯白卡片内清晰可辨） | `surfaceContainerHigh` |
 * | [controlSurface] | `surfaceContainerHigh`（tone 90–92） | `surfaceContainerHighest`（tone 18–26） |
 * | [heroCard] | `primaryContainer` | `primaryContainer` |
 *
 * 关键点：深色下 [contentCard] **绝不**落到 `surfaceContainerLowest`（壁纸深色里它是 tone 4，
 * 比 tone 6 的底色还黑，卡片会直接消失在页面里）。
 */

/** 当前配色实际是深色表面（纯黑 OLED 同样为 true）。 */
internal val ColorScheme.isDarkSurface: Boolean get() = background.relativeLuminance() < 0.18

/** 整页底层画布：`App.kt` 根底色、页面容器、iOS 宿主预绘制底色与系统栏明暗判定都用它。 */
internal val ColorScheme.pageCanvas: Color get() = if (isDarkSurface) background else surfaceContainer

/** 普通内容卡片 / 应用磁贴 / 列表分组行 / 详情卡。 */
internal val ColorScheme.contentCard: Color get() = if (isDarkSurface) surfaceContainer else surfaceContainerLowest

/** 卡片内部需要分层的次级槽 / 子区块。 */
internal val ColorScheme.nestedSurface: Color get() = if (isDarkSurface) surfaceContainerHigh else surfaceContainer

/** 未选中连接按钮、分段轨道、搜索槽、侧栏轨道等次级控件。 */
internal val ColorScheme.controlSurface: Color get() = if (isDarkSurface) surfaceContainerHighest else surfaceContainerHigh

/** 每屏唯一的视觉锚点。 */
internal val ColorScheme.heroCard: Color get() = primaryContainer

/**
 * 主锚点卡片的**成对** token：容器 + 唯一配对的前景。
 *
 * 所有画在 `heroCard` 上的文字、图标都必须取 [content]（即 `onPrimaryContainer`），
 * 不允许再混用 `onSurface` / `onSurfaceVariant` / `primary` —— 壁纸取色（Android 12+）与
 * 15 组莫奈色卡下 `primaryContainer` 的明度跨度极大，混用会在深容器上得到「暗底黑字」。
 * 真实页面（成绩 Hero、首页 48h 锚点）与「外观」页预览卡共用这一个配对来源。
 */
@Immutable
internal data class AnchorCardColors(
    val container: Color,
    val content: Color,
)

/** 主视觉锚点卡成对配色：`primaryContainer` 容器 + `onPrimaryContainer` 前景。 */
internal val ColorScheme.heroCardColors: AnchorCardColors
    get() = AnchorCardColors(container = heroCard, content = onPrimaryContainer)

/** 次强调锚点（今天、当前项）。 */
internal val ColorScheme.secondaryAnchor: Color get() = secondaryContainer
