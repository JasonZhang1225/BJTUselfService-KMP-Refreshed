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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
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
 * 配方逐项对齐 FlClash `plugins/prism_ui/lib/liquid_glass.dart` 的
 * `LiquidGlassStyle.regular` / `LiquidGlassStyle.pill` 与 `navigation_dock.dart` 的 `dockShadows`：
 *
 * - **阴影只画在玻璃轮廓外部**：FlClash `LiquidGlassPane._paintShadows` 先
 *   `clipPath(rect.inflate(reach) 减去玻璃外形, evenOdd)` 再画阴影。上一版直接在
 *   `alpha = 0.82` 的半透明填充下套 `Modifier.shadow`，阴影透过半透明内部显露，与 0.75.dp
 *   发白描边叠成「白圆环套灰内圈」的双层叠层（正是 `current_outbound.dart:861`
 *   “as one under glass would show through” 警告的形态）。现在阴影被挖空内部后只在
 *   外圈扩散，玻璃内部绝对干净。
 * - **发丝边 0.67.dp**（`liquid_glass.dart:21 _hairlineWidth = 0.67`）：黑色 15% 折光线，
 *   用「双倍线宽 + 外形裁切」只留内侧半条；**折射高光 1.2.dp**（`rim = 0.28`、
 *   `rimWidth = 1.2`）用 white 0.28 → 0.042 → 0.14 的左上到右下线性渐变。
 * - **通透底色 + 顶部柔亮**：不再是死白粗圈，而是平滑的 tint 填充 + 上半部柔亮折射。
 * - 按压沿用 [ElasticPressTokens] 的 `_pressSpring`（stiffness 311 / ratio 0.593）；
 *   开启「减少透明度」或「增强对比度」退回高对比实色；「减少动态效果」关闭弹性。
 *
 * **iOS 绝不调用本组件**：iOS 的顶栏、底栏、回顶按钮与弹层全部由 UIKit 原生液态玻璃负责，
 * 在 iOS 分支画仿玻璃会与系统玻璃叠成两层。
 */
internal enum class FrostedChromeRole {
    /** 顶栏圆形按钮：视觉 36.dp / 触区 ≥ 48.dp。 */
    CIRCLE_BUTTON,

    /** 浮动胶囊操作条。 */
    FLOATING_PILL,

    /** 悬浮紧凑底栏：透出后方内容，抬起的选中胶囊单独采样。 */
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

/** FlClash `_hairlineWidth`：玻璃边缘的折光线宽度。 */
internal val FrostedChromeHairlineWidth: Dp = 0.67.dp

/** FlClash `LiquidGlassStyle.regular` 的 `rimWidth`：折射高光宽度。 */
internal val FrostedChromeRimWidth: Dp = 1.2.dp

/** 一项玻璃材质的全部绘制参数（测试据此断言「没有双层内圈」「阴影只在外部」）。 */
@Immutable
internal data class FrostedChromeGlassSpec(
    val alpha: Float,
    val solid: Boolean,
    /** FlClash `rim = 0.28`。 */
    val rimAlpha: Float,
    val rimWidth: Dp,
    val hairlineWidth: Dp,
    val hairlineAlpha: Float,
    /** 顶部柔亮折射的最大 alpha。 */
    val sheenAlpha: Float,
    /** 只在轮廓外圈绘制的柔和扩散影总强度。 */
    val shadowAlpha: Float,
) {
}

internal fun frostedChromeSpec(dark: Boolean, reduceTransparency: Boolean, increasedContrast: Boolean): FrostedChromeGlassSpec {
    val solid = frostedChromeIsSolid(reduceTransparency, increasedContrast)
    return when {
        solid -> FrostedChromeGlassSpec(
            alpha = 1f,
            solid = true,
            rimAlpha = 0f,
            rimWidth = FrostedChromeHairlineWidth,
            hairlineWidth = 0.75.dp,
            hairlineAlpha = 1f,
            sheenAlpha = 0f,
            shadowAlpha = 0f,
        )
        dark -> FrostedChromeGlassSpec(
            alpha = frostedChromeAlpha(dark = true, reduceTransparency = false),
            solid = false,
            rimAlpha = 0.28f,
            rimWidth = FrostedChromeRimWidth,
            hairlineWidth = FrostedChromeHairlineWidth,
            hairlineAlpha = 0.113f,
            sheenAlpha = 0.16f,
            shadowAlpha = 0.10f,
        )
        else -> FrostedChromeGlassSpec(
            alpha = frostedChromeAlpha(dark = false, reduceTransparency = false),
            solid = false,
            rimAlpha = 0.28f,
            rimWidth = FrostedChromeRimWidth,
            hairlineWidth = FrostedChromeHairlineWidth,
            hairlineAlpha = 0.15f,
            sheenAlpha = 0.30f,
            shadowAlpha = 0.075f,
        )
    }
}

private fun Outline.asPath(): Path = when (this) {
    is Outline.Rectangle -> Path().apply { addRect(rect) }
    is Outline.Rounded -> Path().apply { addRoundRect(roundRect) }
    is Outline.Generic -> path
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
    /** 壳层玻璃按钮 / 底栏透镜开启 FlClash 同款橡胶轻拉；其它用途保持克制。 */
    elasticPull: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val reduceTransparency = LocalReduceTransparency.current
    val increasedContrast = rememberPlatformIncreasedContrast()
    val dark = colors.isDarkSurface
    val spec = remember(dark, reduceTransparency, increasedContrast, role) {
        val default = frostedChromeSpec(dark, reduceTransparency, increasedContrast)
        if (role == FrostedChromeRole.FLOATING_BAR && !default.solid) {
            default.copy(
                alpha = if (dark) 0.70f else 0.56f,
                rimAlpha = if (dark) 0.2f else 0.46f,
                rimWidth = 1.dp,
                hairlineAlpha = if (dark) 0.1f else 0.08f,
                sheenAlpha = if (dark) 0.10f else 0.15f,
                shadowAlpha = 0.045f,
            )
        } else {
            default
        }
    }
    val base = if (dark) colors.surfaceContainerHigh else colors.contentCard
    val tint = base.copy(alpha = spec.alpha)
    val shadowColor = Color.Black.copy(alpha = spec.shadowAlpha)
    val rim = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = spec.rimAlpha),
            Color.White.copy(alpha = spec.rimAlpha * 0.15f),
            Color.White.copy(alpha = spec.rimAlpha * 0.5f),
        ),
        start = Offset.Zero,
        end = Offset.Infinite,
    )
    val sheen = Brush.verticalGradient(
        0f to (if (dark) Color.White else colors.surfaceContainerLowest).copy(alpha = spec.sheenAlpha),
        0.62f to Color.Transparent,
    )
    val contentColor = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.42f)
    Box(
        modifier = modifier
            .then(
                if (interactionSource == null) {
                    Modifier
                } else {
                    Modifier.expressivePress(
                        source = interactionSource,
                        shape = shape,
                        pressSize = ExpressivePressSize.CHROME,
                        enabled = enabled,
                        ink = contentColor,
                        elasticPull = elasticPull,
                    )
                },
            )
            .glassPane(
                shape = shape,
                tint = tint,
                rim = if (spec.solid) null else rim,
                rimWidth = spec.rimWidth,
                hairline = if (spec.solid) colors.outlineVariant else Color.Black.copy(alpha = spec.hairlineAlpha),
                hairlineWidth = spec.hairlineWidth,
                sheen = if (spec.solid) null else sheen,
                shadow = if (spec.solid) null else shadowColor,
            ),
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
                elasticPull = true,
            ) {
                Box(Modifier.size(36.dp), contentAlignment = androidx.compose.ui.Alignment.Center) { content() }
            }
        }
    }
}

/**
 * 玻璃的绘制管道：阴影只在轮廓外 → 裁到外形 → 通透底色 + 顶部柔亮 → 折射高光 + 发丝折边。
 *
 * 顺序与 FlClash `LiquidGlassPane.paint` 一致：先 `_paintShadows`（clipped outside），
 * 再 `_drawFrost`（fill + rim + hairline，双倍线宽由裁切只留内侧一半）。
 * 阴影一定要在 `.clip(shape)` **之前**并自己挖空内部，否则半透明填充会让它透进玻璃里。
 */
private fun Modifier.glassPane(
    shape: Shape,
    tint: Color,
    rim: Brush?,
    rimWidth: Dp,
    hairline: Color?,
    hairlineWidth: Dp,
    sheen: Brush?,
    shadow: Color?,
): Modifier = this
    .drawBehind { shadow?.let { drawOutsideOnlyShadow(shape, it) } }
    .clip(shape)
    .drawBehind {
        drawPath(shape.createOutline(size, layoutDirection, this).asPath(), tint)
        if (sheen != null) drawRect(sheen)
    }
    .drawWithContent {
        drawContent()
        val outline = shape.createOutline(size, layoutDirection, this)
        if (rim != null) {
            drawOutline(outline, brush = rim, style = Stroke(width = rimWidth.toPx() * 2f))
        }
        if (hairline != null) {
            drawOutline(outline, color = hairline, style = Stroke(width = hairlineWidth.toPx() * 2f))
        }
    }

/** 只在玻璃轮廓外部画的柔和扩散影：挖空内部后再叠几层递减的外环，内部绝不留灰圈。 */
private fun DrawScope.drawOutsideOnlyShadow(shape: Shape, color: Color) {
    if (color.alpha <= 0f) return
    val path = shape.createOutline(size, layoutDirection, this).asPath()
    val reach = 8.dp.toPx()
    val clip = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(Rect(-reach, -reach, size.width + reach, size.height + reach))
        addPath(path)
    }
    clipPath(clip) {
        val bands = 5
        val step = reach / bands
        for (band in 1..bands) {
            val weight = band.toFloat() / bands
            drawPath(
                path = path,
                color = color.copy(alpha = color.alpha * (1f - weight) * 0.7f),
                style = Stroke(width = step * band),
            )
        }
    }
}

/** Sample the live page beneath the raised lens. Foreground labels are drawn separately. */
internal fun DrawScope.drawDockLens(
    bounds: Rect,
    clip: Path,
    samplePaint: Paint,
    backdrop: CompactDockBackdrop?,
    barOrigin: Offset,
    tint: Color,
    dark: Boolean,
    lift: Float,
) {
    val radius = CornerRadius(minOf(bounds.height, bounds.width) / 2f)
    clip.rewind()
    clip.addRoundRect(RoundRect(bounds, radius))
    clipPath(clip) {
        val hasSample = backdrop != null && backdrop.layer.size.width > 0
        if (hasSample && backdrop != null) {
            val zoom = 1f + 0.22f * lift
            val offset = backdrop.origin - barOrigin
            samplePaint.alpha = lift
            drawContext.canvas.withSaveLayer(bounds, samplePaint) {
                withTransform({
                    scale(zoom, zoom, pivot = bounds.center)
                    translate(offset.x, offset.y)
                }) {
                    drawLayer(backdrop.layer)
                }
            }
        }
        drawRoundRect(
            color = tint,
            topLeft = bounds.topLeft,
            size = bounds.size,
            cornerRadius = radius,
            alpha = when {
                !hasSample -> 0.14f
                dark -> 0.66f
                else -> 0.56f
            } * lift,
        )
        drawRoundRect(
            brush = Brush.linearGradient(
                0f to Color.White.copy(alpha = if (dark) 0.46f else 0.84f),
                0.36f to Color.White.copy(alpha = 0.07f),
                0.70f to Color.White.copy(alpha = 0.03f),
                1f to Color.White.copy(alpha = if (dark) 0.36f else 0.64f),
                start = bounds.topLeft,
                end = bounds.bottomRight,
            ),
            topLeft = bounds.topLeft,
            size = bounds.size,
            cornerRadius = radius,
            alpha = lift,
            style = Stroke(2.2.dp.toPx()),
        )
        drawRoundRect(
            color = if (dark) Color.White else Color.Black,
            topLeft = bounds.topLeft,
            size = bounds.size,
            cornerRadius = radius,
            alpha = 0.13f * lift,
            style = Stroke(1.34.dp.toPx()),
        )
    }
}
