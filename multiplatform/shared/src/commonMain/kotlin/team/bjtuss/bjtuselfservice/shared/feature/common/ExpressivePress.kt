package team.bjtuss.bjtuselfservice.shared.feature.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.expressivePressScale
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberContentMotion
import kotlin.math.abs

/**
 * 按压弹性参数，逐项对齐 FlClash `plugins/prism_ui/lib/navigation_dock.dart`：
 *
 * - `_pressSpring = SpringDescription.withDampingRatio(mass 1, stiffness 311, ratio 0.593)`
 *   ——按下与回弹共用，是「Q 弹」的来源，替换了原先 stiffness 1400 的硬弹簧；
 * - `_jellySpring = stiffness 100, ratio 0.4` ——松手后一点果冻余韵（只用于玻璃壳按钮/底栏透镜）；
 * - `_pressGrowth = 1 / 8`、`_maxPressGrowth = 16`，`growthOf(side) = min(1/4, 16/side)`；
 * - `_rubberBand(overshoot, limit) = limit * (1 - 1/(|overshoot|*0.55/limit + 1)) * sign`
 *   ——手指按住微拖时位移阻尼收敛到 [limit] 以内，永远拉不出触区；
 * - `_pullStretch = 0.5` ——拉伸幅度 = |pull| / 边长 × 0.5。
 *
 * 与 FlClash 的唯一差别是幅度：FlClash 的 25% 膨胀用于底栏透镜，本仓壳层圆钮只有 36.dp，
 * 因此按压缩放仍走 [expressivePressScale] 的克制档位，橡胶位移上限取 4.dp（规格要求的 3–5.dp）。
 */
/** 短按补脉冲的时长（ms）：够短促，不至于让轻点变成一次可见的「按住」。 */
internal const val SHORT_TAP_PULSE_MILLIS = 50

/** 缩放离目标按压值还差多少就认为「动画没跑出明显深度」，需要补脉冲。 */
internal const val SHORT_TAP_DEPTH_SLACK = 0.004f

internal object ElasticPressTokens {
    /** `_pressSpring`：stiffness 311 / ratio 0.593。 */
    val pressSpec: AnimationSpec<Float> = spring(dampingRatio = 0.593f, stiffness = 311f)

    /** `_jellySpring`：stiffness 100 / ratio 0.4，果冻余韵。 */
    val jellySpec: AnimationSpec<Float> = spring(dampingRatio = 0.4f, stiffness = 100f)

    /** FlClash 的 `_pullStretch`。 */
    const val pullStretch: Float = 0.5f

    /** 手指拖动时允许的橡胶位移上限（dp），规格要求收敛在 3–5.dp。 */
    val pullLimit: Dp = 4.dp

    /** `growthOf(side)`：FlClash 一次全按的膨胀比例。 */
    fun growthOf(side: Float): Float = minOf(0.25f, 16f / side.coerceAtLeast(1f))

    fun rubberBand(overshoot: Float, limit: Float): Float {
        if (limit <= 0f) return 0f
        val pull = 1f - 1f / (abs(overshoot) * 0.55f / limit + 1f)
        val signed = if (overshoot < 0f) -limit * pull else limit * pull
        return signed
    }
}

/**
 * 玻璃壳按钮/底栏入口的「可轻拉」状态。
 *
 * 位移用跟手值（1:1 跟随橡胶曲线），松手由一个 [settle] 因子带着 [ElasticPressTokens.pressSpec]
 * 弹回 0，于是抬手时按钮会先被拉出去一点再 Q 弹回位。只在布局/绘制层读取，不参与组合。
 */
@Stable
internal class ElasticPullState {
    var pull by mutableStateOf(Offset.Zero)
        internal set

    internal val settle = Animatable(1f)

    /** 重新按住时先把「松开回弹」因子拉回 1（幂等，运行中会被取消）。 */
    internal fun begin(scope: CoroutineScope) {
        scope.launch { settle.snapTo(1f) }
    }

    internal fun drag(dx: Float, dy: Float, limitPx: Float) {
        pull = Offset(
            ElasticPressTokens.rubberBand(dx, limitPx),
            ElasticPressTokens.rubberBand(dy, limitPx),
        )
    }
}

/** Apply to the visual child of a stable hit target that owns [source] and disables indication. */
@Composable
internal fun Modifier.expressivePress(
    source: MutableInteractionSource,
    shape: Shape,
    pressSize: ExpressivePressSize,
    enabled: Boolean = true,
    ink: Color = MaterialTheme.colorScheme.onSurface,
    retreatPx: (() -> Float)? = null,
    rtl: Boolean = false,
    /** 非 iOS 壳层玻璃按钮 / 悬浮底栏入口开启同款橡胶拉拽；分组行保持克制，不开启。 */
    elasticPull: Boolean = false,
    pullLimit: Dp = ElasticPressTokens.pullLimit,
    /** 松手回位弹簧；null 沿用按下的 [ElasticPressTokens.pressSpec]。首页花瓣按钮按用户规格
     *  传 Spring.DampingRatioMediumBouncy，其余调用方保持全仓一致的 Q 弹档位。 */
    releaseSpec: AnimationSpec<Float>? = null,
): Modifier {
    val motion = rememberContentMotion()
    val ios = currentPlatform().family == PlatformFamily.IOS
    val bounds = expressivePressScale(pressSize, motion.reduced, ios)
    val pressed = source.collectIsPressedAsState()
    val hovered = source.collectIsHoveredAsState()
    val focused = source.collectIsFocusedAsState()
    // 按压缩放不能用 `animateFloatAsState(if (pressed) … else 1f)`：
    // 在可滚动容器里 Compose 会延迟 100ms 才发出 `PressInteraction.Press`，而触屏轻点常常只有 50–90ms，
    // `Press` 与 `Release` 落在同一帧或相邻帧，动画还没离开 1f 就被重置，平板/手机上几乎零回弹
    // （桌面鼠标按住时间长，所以「电脑端回弹不错」）。
    // 现在直接听 `source.interactions`：按下立即压下去；短按在 Release 时先补一段约 50ms 的轻压脉冲，
    // 再交给 FlClash `_pressSpring`(stiffness 311 / ratio 0.593) 弹回，四端手感一致。
    val scale = remember { Animatable(1f) }
    val pressSpec = if (motion.reduced) snap() else ElasticPressTokens.pressSpec
    LaunchedEffect(source, enabled, motion.reduced, bounds) {
        if (!enabled || motion.reduced) {
            scale.snapTo(1f)
            return@LaunchedEffect
        }
        coroutineScope {
            var animJob: Job? = null
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        animJob?.cancel()
                        animJob = launch { scale.animateTo(bounds.pressed, pressSpec) }
                    }
                    is PressInteraction.Release -> {
                        animJob?.cancel()
                        animJob = launch {
                            val settleSpec = releaseSpec ?: pressSpec
                            if (scale.value > bounds.pressed + SHORT_TAP_DEPTH_SLACK) {
                                // 极快轻点：动画还没跑出明显深度，先补一段短促的压脉冲，再按松手弹簧回位。
                                scale.animateTo(bounds.pressed, tween(SHORT_TAP_PULSE_MILLIS))
                            }
                            scale.animateTo(1f, settleSpec)
                        }
                    }
                    is PressInteraction.Cancel -> {
                        // 手指滑走变成滚动：柔和回位，不补脉冲。
                        animJob?.cancel()
                        animJob = launch { scale.animateTo(1f, releaseSpec ?: pressSpec) }
                    }
                }
            }
        }
    }
    val tint = animateFloatAsState(
        targetValue = when {
            !enabled -> 0f
            pressed.value -> 0.10f
            hovered.value -> 0.06f
            else -> 0f
        },
        animationSpec = when {
            pressed.value -> snap()
            motion.reduced -> tween(120)
            else -> motion.scheme.fastEffectsSpec()
        },
        label = "press tint",
    )
    val focusColor = MaterialTheme.colorScheme.primary
    // 只有键盘导航才画焦点环（`:focus-visible`）：鼠标点完控件虽然仍有焦点，但用户不想看到蓝框。
    val focusRingVisible = LocalFocusRingVisible.current
    val trackPull = elasticPull && !motion.reduced && !ios
    val pullState = remember { ElasticPullState() }
    val pullScope = rememberCoroutineScope()
    return graphicsLayer {
        val raw = if (motion.reduced) 1f else scale.value
        // 保留弹簧的过冲速度，只留一个宽松的护栏（不再把回弹剪死在 1.02）。
        val applied = if (motion.reduced) 1f else raw.coerceIn(bounds.pressed - 0.04f, 1.06f)
        val retreat = if (motion.reduced || ios) 0f else retreatPx?.invoke() ?: 0f
        val settleValue = if (trackPull) pullState.settle.value else 0f
        val pull = if (trackPull) pullState.pull * settleValue else Offset.Zero
        val width = size.width.coerceAtLeast(1f)
        val height = size.height.coerceAtLeast(1f)
        // 保持等比缩放（绝不把圆形玻璃按钮拉成扁椭圆），拉拽反馈只通过柔和橡胶位移表达。
        scaleX = applied * (1f - abs(retreat) / width)
        scaleY = applied
        translationX = pull.x
        translationY = pull.y
        transformOrigin = TransformOrigin(
            if (retreat == 0f) 0.5f else if ((retreat < 0f) != rtl) 0f else 1f,
            0.5f,
        )
    }.then(
        if (!trackPull) {
            Modifier
        } else {
            Modifier.pointerInput(pullState, pullLimit) {
                val limitPx = pullLimit.toPx()
                awaitEachGesture {
                    // Initial pass + 不消费：只是旁听，不影响点击、纵向滚动与读屏点击。
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val origin = down.position
                    pullState.begin(pullScope)
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        pullState.drag(change.position.x - origin.x, change.position.y - origin.y, limitPx)
                    }
                    pullScope.launch {
                        pullState.settle.animateTo(0f, ElasticPressTokens.pressSpec)
                    }
                }
            }
        },
    ).drawWithContent {
        drawContent()
        val amount = if (enabled && pressed.value) 0.10f else tint.value
        val showFocus = enabled && focusRingVisible && focused.value
        if (amount > 0f || showFocus) {
            // 在绘制期现算 outline，避免动态 Shape（如侧栏收起胶囊）在缓存中残留展开期宽度、焦点框伸出侧栏。
            val outline = shape.createOutline(size, layoutDirection, this)
            if (amount > 0f) drawOutline(outline, ink.copy(alpha = amount))
            if (showFocus) {
                // 焦点描边往内收：原来沿 outline 中心线画 2.dp，外半侧会跑到行外，
                // 被侧栏 / 列表的 clip 切掉一条边（侧栏第一个图标的顶边就被裁过）。
                // 改成向内缩 1.dp 再画，整条描边都落在形状内部，任何 clip 下都完整。
                val focusStroke = 2.dp.toPx()
                val focusOutline = shape
                    .createOutline(Size(size.width - focusStroke, size.height - focusStroke), layoutDirection, this)
                translate(focusStroke / 2f, focusStroke / 2f) {
                    drawOutline(focusOutline, focusColor, style = Stroke(width = focusStroke))
                }
            }
        }
    }
}

/** For full-sized, same-shape body actions that do not need separate visual and input boxes. */
@Composable
internal fun Modifier.expressiveClick(
    shape: Shape,
    onClick: () -> Unit,
    enabled: Boolean = true,
    color: Color = Color.Transparent,
    pressSize: ExpressivePressSize = ExpressivePressSize.ROW,
    role: Role = Role.Button,
): Modifier {
    val source = remember { MutableInteractionSource() }
    return heightIn(min = ExpressiveSpacing.touchTarget)
        .clickable(enabled = enabled, role = role, interactionSource = source, indication = null, onClick = onClick)
        .expressivePress(source, shape, pressSize, enabled)
        .background(color, shape)
}

@Composable
internal fun Modifier.expressiveToggle(
    value: Boolean,
    shape: Shape,
    role: Role,
    enabled: Boolean = true,
    onValueChange: (Boolean) -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    return heightIn(min = ExpressiveSpacing.touchTarget)
        .toggleable(value, source, indication = null, enabled = enabled, role = role, onValueChange = onValueChange)
        .expressivePress(source, shape, ExpressivePressSize.ROW, enabled)
}
