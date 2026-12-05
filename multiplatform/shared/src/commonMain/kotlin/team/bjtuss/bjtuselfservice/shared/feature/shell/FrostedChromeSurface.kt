package team.bjtuss.bjtuselfservice.shared.feature.shell

import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.common.expressivePress
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.LocalReduceTransparency
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.isDarkSurface
import team.bjtuss.bjtuselfservice.shared.system.rememberPlatformIncreasedContrast

/**
 * 非 iOS 壳层的集中类液态玻璃材质（Android / macOS / Windows）。
 *
 * 配方借鉴 FlClash 的圆形液态玻璃返回键与顶栏圆钮：
 * - 半透明亮面底色（浅色基于 `contentCard` 约 0.82 alpha，深色基于 `surfaceContainerHigh` 约 0.86 alpha）；
 * - 顶部偏亮、底部渐淡的 0.75.dp 发丝高光环（`Brush.verticalGradient`），不刺眼发白；
 * - 柔和环境阴影（圆形按钮 4.dp、浮动胶囊 8.dp）；
 * - `fastSpatialSpec` 按压弹性缩放，只作用于视觉层，触区不变；
 * - 开启「减少透明度」时自动退回高对比实色；「减少动态效果」下关闭弹性缩放。
 *
 * **iOS 绝不调用本组件**：iOS 的顶栏、底栏、回顶按钮与弹层全部由 UIKit 原生液态玻璃负责，
 * 在 iOS 分支画仿玻璃会与系统玻璃叠成两层。
 */
internal enum class FrostedChromeRole {
    /** 顶栏圆形按钮：视觉 36.dp / 触区 ≥ 48.dp，阴影 4.dp。 */
    CIRCLE_BUTTON,

    /** 浮动胶囊操作条：阴影 8.dp。 */
    FLOATING_PILL,

    /** 悬浮紧凑底栏：阴影 6.dp。 */
    FLOATING_BAR,
}

/** 减少透明度或增强对比度时退实色（测试与调用点共用同一判定）。 */
internal fun frostedChromeIsSolid(reduceTransparency: Boolean, increasedContrast: Boolean = false): Boolean =
    reduceTransparency || increasedContrast

/** 半透明底色的实际 alpha：减少透明度时为 1f（实色）。 */
internal fun frostedChromeAlpha(dark: Boolean, reduceTransparency: Boolean): Float = when {
    reduceTransparency -> 1f
    dark -> 0.86f
    else -> 0.82f
}

@Composable
internal fun FrostedChromeSurface(
    role: FrostedChromeRole,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = when (role) {
        FrostedChromeRole.CIRCLE_BUTTON -> CircleShape
        FrostedChromeRole.FLOATING_PILL -> RoundedCornerShape(percent = 50)
        FrostedChromeRole.FLOATING_BAR -> RoundedCornerShape(28.dp)
    },
    /** 由外层更大的触区提供按压/焦点状态时传入，材质层只负责视觉反馈。 */
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val reduceTransparency = LocalReduceTransparency.current
    val increasedContrast = rememberPlatformIncreasedContrast()
    val dark = colors.isDarkSurface
    val solid = frostedChromeIsSolid(reduceTransparency, increasedContrast)
    val base = if (dark) colors.surfaceContainerHigh else colors.contentCard
    val tint = base.copy(alpha = frostedChromeAlpha(dark, reduceTransparency))
    val elevation = when (role) {
        FrostedChromeRole.CIRCLE_BUTTON -> 4.dp
        FrostedChromeRole.FLOATING_PILL -> 8.dp
        FrostedChromeRole.FLOATING_BAR -> 6.dp
    }
    // 顶部偏亮、底部渐淡的发丝高光；纯装饰，不承担边界识别（边界由实色回退承担）。
    val highlight = if (solid) {
        Brush.verticalGradient(listOf(colors.outlineVariant, colors.outlineVariant))
    } else {
        val top = (if (dark) Color.White else colors.surfaceContainerLowest)
            .copy(alpha = if (dark) 0.26f else 0.72f)
        Brush.verticalGradient(listOf(top, top.copy(alpha = 0f)))
    }
    val contentColor = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.42f)
    Box(
        modifier = modifier
            .then(if (interactionSource == null) Modifier else Modifier.expressivePress(
                interactionSource, shape, ExpressivePressSize.CHROME, enabled, contentColor,
            ))
            .shadow(if (solid) 0.dp else elevation, shape)
            .clip(shape)
            .background(tint, shape)
            .border(0.75.dp, highlight, shape),
        content = {
            CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
        },
    )
}

/**
 * 壳层圆形按钮的统一入口：非 iOS 走 [FrostedChromeSurface]（类液态玻璃），
 * iOS 保留原有 Compose 实色圆钮（原生栏上的按钮由 UIKit 画，不走这里）。
 *
 * 视觉 36.dp，触区固定 ≥ 48.dp。
 */
@Composable
internal fun ChromeCircleButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    contentDescription: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val ios = currentPlatform().family == PlatformFamily.IOS
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.size(48.dp)
            .clickable(enabled = enabled, role = Role.Button, interactionSource = interaction, indication = null, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        if (ios) {
            Box(
                Modifier.size(36.dp)
                    .expressivePress(interaction, CircleShape, ExpressivePressSize.CHROME, enabled)
                    .background(colors.controlSurface, CircleShape),
                contentAlignment = androidx.compose.ui.Alignment.Center,
            ) { content() }
        } else {
            FrostedChromeSurface(
                role = FrostedChromeRole.CIRCLE_BUTTON,
                modifier = Modifier.size(36.dp),
                enabled = enabled,
                interactionSource = interaction,
            ) {
                Box(Modifier.size(36.dp), contentAlignment = androidx.compose.ui.Alignment.Center) { content() }
            }
        }
    }
}
