package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberContentMotion

/**
 * 浮动胶囊操作条。
 *
 * 浮在列表上方，内容在它后面继续滚动；离底 10.dp 加真实底部安全区，
 * 列表末尾按 [onMeasuredHeight] 回报的实测高度让位，滚动视口一直到底边。
 *
 * - iOS：高可读实体容器（`surfaceContainerHigh`、0.5.dp `outlineVariant`、`shadowElevation = 8.dp`），原位淡入；
 * - Android / 桌面：[FrostedChromeSurface]（6–8.dp 阴影，减少透明度时切实色）。
 */
@Composable
internal fun FloatingActionPill(
    visible: Boolean,
    modifier: Modifier = Modifier,
    onMeasuredHeight: (Dp) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val reduceMotion = LocalReduceMotion.current
    val motion = rememberContentMotion()
    val ios = currentPlatform().family == PlatformFamily.IOS
    // 入场位移最多 8.dp：较高的胶囊不会把整条从屏幕外推上来。
    val maxEnterOffsetPx = with(density) { FloatingActionPillMaxEnterOffset.toPx() }.roundToInt()
    val enter = when {
        // iOS 原位淡入；减少动态效果时无位移直接显隐。
        reduceMotion || ios -> fadeIn(motion.scheme.defaultEffectsSpec())
        else -> fadeIn(motion.scheme.defaultEffectsSpec()) +
            slideInVertically(
                initialOffsetY = { (it / 6).coerceAtMost(maxEnterOffsetPx) },
                animationSpec = motion.scheme.defaultSpatialSpec(),
            )
    }
    AnimatedVisibility(
        visible = visible,
        // 调用方的 modifier（含外层 Box 的 align / padding）必须作用在动画容器上，
        // 否则胶囊会被摆到容器顶部而不是底部。
        modifier = modifier,
        enter = enter,
        exit = fadeOut(motion.scheme.fastEffectsSpec()),
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .onSizeChanged { onMeasuredHeight(with(density) { it.height.toDp() }) },
            contentAlignment = Alignment.Center,
        ) {
            // 退场动画期间仍保留实测净空；等 AnimatedVisibility 真正移除内容后再清零，
            // 列表底部不会在离场途中突然往上一跳。
            DisposableEffect(Unit) { onDispose { onMeasuredHeight(0.dp) } }
            if (ios) {
                Surface(
                    shape = RoundedCornerShape(percent = 50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 8.dp,
                ) { content() }
            } else {
                FrostedChromeSurface(
                    role = FrostedChromeRole.FLOATING_PILL,
                    shape = RoundedCornerShape(percent = 50),
                ) { content() }
            }
        }
    }
}

/** 浮动胶囊入场位移上限（DESIGN §10：局部浮动入场位移 ≤ 8.dp）。 */
internal val FloatingActionPillMaxEnterOffset = 8.dp

/** 浮动胶囊离底的固定间距；列表尾部让位 = 实测高度 + 这个间距。 */
internal val FloatingActionPillBottomGap = 10.dp

/** 列表末尾为浮动胶囊让出的总净空。 */
internal fun floatingActionPillClearance(measuredHeight: Dp): Dp =
    if (measuredHeight > 0.dp) measuredHeight + FloatingActionPillBottomGap else 0.dp
