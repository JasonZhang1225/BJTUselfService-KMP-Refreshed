package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInCubic
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import kotlin.math.exp
import kotlinx.coroutines.isActive
import kotlinx.datetime.LocalDate
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.domain.course.displayScheduleCourseName
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeNowSession
import team.bjtuss.bjtuselfservice.shared.domain.home.HOME_NOW_UPCOMING_LEAD_MINUTES
import team.bjtuss.bjtuselfservice.shared.presentation.course.CourseColorCategory
import team.bjtuss.bjtuselfservice.shared.presentation.course.tones
import team.bjtuss.bjtuselfservice.shared.feature.common.LocalFocusRingVisible
import team.bjtuss.bjtuselfservice.shared.feature.widget.compactWidgetPlace
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion

/**
 * 首页“正在上/下一节”卡片对应的一项日程，交给系统实时活动（iOS 灵动岛、Android 实时动态）显示。
 * 字段与课程小组件快照一致，iOS 宿主按 [id] 在快照里找到同一项；找不到时用这里的内容兜底。
 */
data class LiveActivityTarget(
    val id: String,
    val date: LocalDate,
    val name: String,
    val place: String,
    val teacher: String,
    val startMinute: Int,
    val endMinute: Int,
    /** 课程类别强调色 0xRRGGBB。 */
    val color: Long,
    /** 课程类别（CourseColorCategory.widgetKind）。 */
    val kind: String,
)

/**
 * 实时活动里一项日程的标识：`yyyy-MM-dd|开始分钟|结束分钟|课名`。
 * 与 iOS `courseLiveActivityOccurrenceId`（CourseLiveActivityAttributes.swift）同一格式，改一边要同步另一边。
 */
fun liveActivityOccurrenceId(date: LocalDate, startMinute: Int, endMinute: Int, name: String): String =
    "$date|$startMinute|$endMinute|$name"

/** 课名、地点与课程小组件快照（buildCourseWidgetSnapshot）同一规则，保证两边的 [LiveActivityTarget.id] 相同。 */
internal fun HomeNowSession.liveActivityTarget(date: LocalDate, category: CourseColorCategory): LiveActivityTarget {
    val name = displayScheduleCourseName(course.courseName.trim())
    return LiveActivityTarget(
        id = liveActivityOccurrenceId(date, startMinutes, endMinutes, name),
        date = date,
        name = name,
        place = compactWidgetPlace(course.coursePlace),
        teacher = course.courseTeacher.trim(),
        startMinute = startMinutes,
        endMinute = endMinutes,
        color = category.tones.accent,
        kind = category.widgetKind,
    )
}

/**
 * 首页课程卡右侧的花瓣按钮（FlClash 仪表盘开始钮同款构图）：一枚 Material 3 Expressive
 * 饼干形纸片，开启时填主题主色并缓慢旋转，关闭时形变成圆形停转，按下有 0.92 弹性回弹。
 * 点开菜单可重新开启或关闭这一项的实时活动；课前 10 或 20 分钟（菜单里选）会自动出现。
 * iOS 为实时活动（灵动岛），Android 16+ 为实时动态（Live Updates）；不支持的端由
 * [DecorativePetalButton] 保留同款花瓣装饰，点击交给调用方（打开课程详情）。
 *
 * 摆放由调用方决定（放在卡片右侧的垂直居中槽位），这个按钮自身只是那块纸片。
 *
 * [nowMinute] 只在不支持实时活动的端上使用：装饰态据此画「课前消耗环 / 课中进度环 / 时钟」。
 */
@Composable
internal expect fun LiveActivityButton(
    target: LiveActivityTarget,
    modifier: Modifier = Modifier,
    onOpenCourse: () -> Unit = {},
    nowMinute: Int? = null,
    /** 递增信号：仅叠加一段短暂的前景花瓣加速旋转，不改变任何点击/菜单行为。 */
    spinSignal: Int = 0,
)

/** 花瓣按钮的三种视觉状态：实时活动显示中 / 已关闭待机 / 不支持端的纯装饰。 */
internal enum class PetalMode { Active, Idle, Decorative }

/**
 * 没有实时活动设置入口的降级端默认课前显示窗口：
 * 进入最后 20 分钟才把静态时钟换成消耗环，更早保持时钟。
 * 与首页状态卡提前把「即将开始」排进列表的窗口（[HOME_NOW_UPCOMING_LEAD_MINUTES]）是同一个数值：
 * 卡片一出现就自带消耗环，不依赖用户是否开启实时活动。
 */
internal const val DECORATIVE_PRE_CLASS_WINDOW_MINUTES = HOME_NOW_UPCOMING_LEAD_MINUTES

internal enum class DecorativeRingPhase { UPCOMING, ONGOING }

/**
 * 降级端花瓣环的阶段与比例。[fraction] 已夹在 0..1：
 * 课前 = 剩余 / 窗口（1 → 0，满圈消耗）；课中 = 已上 / 总时长（0 → 1，顺时针累积）。
 */
internal data class DecorativeRingProgress(
    val phase: DecorativeRingPhase,
    val fraction: Float,
) {
    /** 从 12 点顺时针扫过的角度；0 时不画弧，避免圆头笔帽在 12 点留下一个圆点。 */
    val sweepDegrees: Float get() = 360f * fraction
}

/**
 * 花瓣的视觉边长；触区由调用方的 [LiveActivityPetalSlot] 槽位保证（DESIGN §6 的 48.dp 下限）。
 */
internal val LiveActivityPetalSize = 72.dp

/** 花瓣的点击槽位：四周留出余量，点按区域 ≥48.dp。 */
internal val LiveActivityPetalSlot = 84.dp

/** 前景持续慢转基准角速度：18°/s（20s/圈），慢而不晃眼。 */
internal const val PETAL_BASE_SPIN_DEG_PER_SEC = 18f

/** 形变（Circle ↔ Cookie9Sided）自带 1 个花瓣节距转体（40°）。 */
private const val PETAL_MORPH_TWIST_DEGREES = 40f

/**
 * 点击台词时前景瞬时角速度脉冲参数：
 * 增量 180°/s、指数衰减率 4.5/s → 单次额外转角 = 180 / 4.5 = 40°（1 个花瓣节距），约 800ms 柔和回落。
 */
internal const val PETAL_IMPULSE_DEG_PER_SEC = 180f
internal const val PETAL_IMPULSE_DECAY_PER_SEC = 4.5f
internal const val PETAL_MAX_BOOST_DEG_PER_SEC = 360f

private const val BOOST_STOP_EPSILON_DEG_PER_SEC = 0.05f
private const val MAX_FRAME_DT_SECONDS = 5f

/** 角速度脉冲衰减参数：点击叠加瞬时角速度并按 `e^(-decayPerSec * t)` 平滑指数回落至 0。 */
internal data class PetalSpinSpec(
    val impulseDegPerSec: Float,
    val decayPerSec: Float,
    val maxBoostDegPerSec: Float,
) {
    /** 单次点击积分总额外转角：∫₀^∞ v₀·e^(-λt) dt = v₀ / λ。 */
    val singleTapTotalDegrees: Float get() = impulseDegPerSec / decayPerSec
}

internal val ForegroundPetalSpinSpec = PetalSpinSpec(
    impulseDegPerSec = PETAL_IMPULSE_DEG_PER_SEC,
    decayPerSec = PETAL_IMPULSE_DECAY_PER_SEC,
    maxBoostDegPerSec = PETAL_MAX_BOOST_DEG_PER_SEC,
)

/**
 * 连续角速度脉冲积分器：
 * 每一帧推进 `angle += (baseDegPerSec + boostDegPerSec) * dt`，其中额外角速度按指数平滑衰减回 0；
 * 连续点击仅累加并封顶 `boostDegPerSec`，不打断当前帧，也不回弹。
 */
internal class PetalSpinStepper(
    initialAngle: Float = 0f,
    private val spec: PetalSpinSpec,
) {
    var angle: Float = normalizeSpinAngle(initialAngle)
        private set

    var boostDegPerSec: Float = 0f
        private set

    val isBoosting: Boolean
        get() = boostDegPerSec > BOOST_STOP_EPSILON_DEG_PER_SEC

    fun addImpulse(tapCount: Int = 1) {
        if (tapCount <= 0) return
        boostDegPerSec = (boostDegPerSec + tapCount * spec.impulseDegPerSec)
            .coerceAtMost(spec.maxBoostDegPerSec)
    }

    fun clearBoost() {
        boostDegPerSec = 0f
    }

    fun step(baseDegPerSec: Float, dtSeconds: Float): Float {
        if (dtSeconds <= 0f) return 0f
        val dt = dtSeconds.coerceAtMost(MAX_FRAME_DT_SECONDS)
        val baseDelta = baseDegPerSec * dt
        val boostDelta = if (boostDegPerSec > BOOST_STOP_EPSILON_DEG_PER_SEC) {
            val decay = exp(-spec.decayPerSec * dt)
            val area = boostDegPerSec * (1f - decay) / spec.decayPerSec
            boostDegPerSec *= decay
            if (boostDegPerSec <= BOOST_STOP_EPSILON_DEG_PER_SEC) {
                boostDegPerSec = 0f
            }
            area
        } else {
            boostDegPerSec = 0f
            0f
        }
        val delta = baseDelta + boostDelta
        angle = normalizeSpinAngle(angle + delta)
        return delta
    }
}

private fun normalizeSpinAngle(degrees: Float): Float {
    val wrapped = degrees % 360f
    return if (wrapped < 0f) wrapped + 360f else wrapped
}

/**
 * 帧驱动的旋转角状态：将基准慢转与点击脉冲衰减合进同一条 `withFrameNanos` 帧循环，
 * 连续点击台词只递增脉冲角速度、不重建协程，尊重 [reduceMotion]。
 */
@Composable
internal fun rememberPetalSpinAngle(
    baseDegPerSec: Float,
    spinSignal: Int,
    reduceMotion: Boolean,
    spec: PetalSpinSpec,
    initialAngle: Float = 0f,
    acceptImpulse: Boolean = true,
): Float {
    val stepper = remember(initialAngle, spec) { PetalSpinStepper(initialAngle, spec) }
    val angleState = remember(stepper) { mutableFloatStateOf(stepper.angle) }
    var seenSpinSignal by remember(stepper) { mutableIntStateOf(spinSignal) }
    var boosting by remember(stepper) { mutableStateOf(false) }
    val currentBaseDegPerSec by rememberUpdatedState(baseDegPerSec)

    LaunchedEffect(spinSignal, reduceMotion, acceptImpulse, stepper) {
        if (reduceMotion || !acceptImpulse) {
            stepper.clearBoost()
            boosting = false
            seenSpinSignal = spinSignal
            return@LaunchedEffect
        }
        val taps = spinSignal - seenSpinSignal
        seenSpinSignal = spinSignal
        if (taps > 0) {
            stepper.addImpulse(taps)
            boosting = stepper.isBoosting
        }
    }

    val activeLoop = !reduceMotion && (baseDegPerSec != 0f || (acceptImpulse && boosting))
    LaunchedEffect(activeLoop, stepper) {
        if (!activeLoop) return@LaunchedEffect
        var lastFrameNanos = withFrameNanos { it }
        while (isActive && (currentBaseDegPerSec != 0f || stepper.isBoosting)) {
            withFrameNanos { frameNanos ->
                val dtSeconds = ((frameNanos - lastFrameNanos).coerceAtLeast(0L)) / 1_000_000_000f
                lastFrameNanos = frameNanos
                stepper.step(currentBaseDegPerSec, dtSeconds)
                angleState.floatValue = stepper.angle
                boosting = stepper.isBoosting
            }
        }
    }

    return angleState.floatValue
}

/**
 * 花瓣按钮本体（四端共用）：只画视觉——形状形变（圆 ↔ cookie9）、持续慢转、中心图标、
 * 内缩焦点描边与按压回弹。旋转仅作用于底层形变图形的 `graphicsLayer`，中心图标保持水平正向；
 * 不带任何点击或语义——点击/菜单由各平台的原生实现负责。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LiveActivityPetal(
    mode: PetalMode,
    ongoing: Boolean,
    pressed: Boolean,
    focused: Boolean,
    modifier: Modifier = Modifier,
    petalSize: Dp = LiveActivityPetalSize,
    /** 装饰态环形进度（0..1，课前剩余或课中已过）；null 画时钟。 */
    progress: Float? = null,
    /** 递增信号：开启/装饰态叠加一段柔和顺时针角速度脉冲，待机正圆态保持静止。 */
    spinSignal: Int = 0,
) {
    val motion = LocalReduceMotion.current
    val focusRingVisible = LocalFocusRingVisible.current
    val scheme = MaterialTheme.colorScheme
    val petal = mode != PetalMode.Idle
    val fill = when (mode) {
        PetalMode.Active -> scheme.primary
        PetalMode.Idle -> scheme.controlSurface
        PetalMode.Decorative -> scheme.primary
    }
    val ink = when (mode) {
        PetalMode.Active -> scheme.onPrimary
        PetalMode.Idle -> scheme.onSurfaceVariant
        PetalMode.Decorative -> scheme.onPrimary
    }
    // 按下立即叠 10% 状态层，与 expressivePress 同一档位；颜色临界阻尼无过冲。
    val tintedFill by animateColorAsState(
        if (pressed) ink.copy(alpha = 0.10f).compositeOver(fill) else fill,
        animationSpec = if (motion) snap() else tween(150),
        label = "petal fill",
    )
    // `MaterialShapes` 的图形是 @Composable getter，引用必须在组合期取一次；
    // 开启/装饰态为 Cookie9Sided 异形花瓣，待机/静音态形变为正圆并保持安静停转。
    val circle = MaterialShapes.Circle
    val cookie9 = MaterialShapes.Cookie9Sided
    val morph = remember(circle, cookie9) { Morph(circle, cookie9) }
    val morphTarget = if (petal) 1f else 0f
    val morphProgress by animateFloatAsState(
        targetValue = morphTarget,
        animationSpec = when {
            motion -> snap()
            petal -> tween(450, easing = EaseOutBack)
            else -> tween(450, easing = EaseInCubic)
        },
        label = "petal morph",
    )
    val baseDegPerSec = if (mode == PetalMode.Active || (mode == PetalMode.Decorative && ongoing)) {
        PETAL_BASE_SPIN_DEG_PER_SEC
    } else {
        0f
    }
    val spinAngle = rememberPetalSpinAngle(
        baseDegPerSec = baseDegPerSec,
        spinSignal = spinSignal,
        reduceMotion = motion,
        spec = ForegroundPetalSpinSpec,
        acceptImpulse = petal,
    )
    // 按压缩放：按下立即到 0.92，松手走 MediumBouncy 弹回（用户规格）；减少动效时不缩放。
    val pressScale = remember { Animatable(1f) }
    LaunchedEffect(pressed, motion) {
        when {
            motion -> pressScale.snapTo(1f)
            pressed -> pressScale.animateTo(0.92f, spring(dampingRatio = 0.593f, stiffness = 311f))
            else -> pressScale.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 311f),
            )
        }
    }
    val shapePath = remember(morph, morphProgress) { morph.toPath(morphProgress.coerceIn(0f, 1f)) }
    Box(modifier.size(petalSize)) {
        // 异形背景层：仅此处通过 graphicsLayer { rotationZ = ... } 旋转，不重算路径、不触发重组。
        Canvas(
            Modifier
                .matchParentSize()
                .graphicsLayer { rotationZ = spinAngle + morphProgress * PETAL_MORPH_TWIST_DEGREES },
        ) {
            val edge = size.minDimension
            val grow = pressScale.value
            val scaledEdge = edge * grow
            translate((size.width - scaledEdge) / 2f, (size.height - scaledEdge) / 2f) {
                scale(scaledEdge, scaledEdge, pivot = Offset.Zero) {
                    drawPath(shapePath, tintedFill)
                }
            }
            if (focused && focusRingVisible) {
                // 描边宽度换算回 0..1 归一化路径坐标系；再用内缩 3.dp 边长画环，
                // 保证环贴着花瓣本体、宽度恒为 2.dp，不跟随按压缩放抖动。
                val inset = 3.dp.toPx()
                val ringEdge = (edge - inset * 2f).coerceAtLeast(1f)
                val strokeWidthPx = 2.dp.toPx()
                val ringColor = if (mode == PetalMode.Idle) scheme.primary else scheme.onPrimary
                translate((size.width - ringEdge) / 2f, (size.height - ringEdge) / 2f) {
                    scale(ringEdge, ringEdge, pivot = Offset.Zero) {
                        drawPath(shapePath, ringColor, style = Stroke(width = strokeWidthPx / ringEdge))
                    }
                }
            }
        }
        // 中心图标层：不应用 rotationZ，保持水平正向。
        Canvas(Modifier.matchParentSize()) {
            val edge = size.minDimension
            val iconEdge = edge * 0.36f * pressScale.value
            val centerOffset = Offset(size.width / 2f, size.height / 2f)
            when (mode) {
                PetalMode.Active -> drawBellWaves(ink, centerOffset, iconEdge)
                PetalMode.Idle -> drawBellOff(ink, centerOffset, iconEdge)
                PetalMode.Decorative ->
                    if (progress != null) drawProgressRing(ink, centerOffset, iconEdge, progress)
                    else drawClockGlyph(ink, centerOffset, iconEdge)
            }
        }
    }
}

/**
 * 不支持实时活动的端（桌面、Android 16 以下、iOS 宿主未接入）的装饰花瓣按钮：
 * 保留花瓣视觉与旋转，点击交给调用方（打开课程详情），按压缩放与触感反馈照常。
 */
@Composable
internal fun DecorativePetalButton(
    target: LiveActivityTarget,
    modifier: Modifier = Modifier,
    onOpenCourse: () -> Unit = {},
    nowMinute: Int? = null,
    spinSignal: Int = 0,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val haptics = LocalHapticFeedback.current
    val ring = decorativeRingProgress(target, nowMinute)
    Box(modifier.size(LiveActivityPetalSlot), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(LiveActivityPetalSlot)
                .semantics {
                    role = Role.Button
                    contentDescription = "课程详情"
                }
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = "打开课程详情",
                ) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onOpenCourse()
                },
        ) {
            LiveActivityPetal(
                mode = PetalMode.Decorative,
                ongoing = ring?.phase == DecorativeRingPhase.ONGOING,
                pressed = pressed,
                focused = focused,
                progress = ring?.fraction,
                spinSignal = spinSignal,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

/**
 * 降级端花瓣环：
 * - 距开始超过 [leadMinutes]：null，保持静态时钟；
 * - 课前窗口内：剩余 / 窗口，满圈 → 空圈（越临近上课越短）；
 * - 课中（含结束时刻）：已上 / 总时长，空圈 → 满圈；
 * - 其它（无效分钟、课程异常）：null。
 *
 * 分母至少为 1、比例夹在 0..1，越界时间戳不会产生 NaN 或负角度。
 */
internal fun decorativeRingProgress(
    target: LiveActivityTarget,
    nowMinute: Int?,
    leadMinutes: Int = DECORATIVE_PRE_CLASS_WINDOW_MINUTES,
): DecorativeRingProgress? {
    val minute = nowMinute ?: return null
    if (minute !in 0 until 24 * 60) return null
    if (minute < target.startMinute) {
        val window = leadMinutes.coerceAtLeast(1)
        val remaining = target.startMinute.toLong() - minute.toLong()
        if (remaining > window) return null
        return DecorativeRingProgress(
            DecorativeRingPhase.UPCOMING,
            (remaining.toFloat() / window).coerceIn(0f, 1f),
        )
    }
    if (minute > target.endMinute) return null
    val total = (target.endMinute.toLong() - target.startMinute.toLong()).coerceAtLeast(1L)
    val elapsed = minute.toLong() - target.startMinute.toLong()
    return DecorativeRingProgress(
        DecorativeRingPhase.ONGOING,
        (elapsed.toFloat() / total).coerceIn(0f, 1f),
    )
}

/** 中心圆点 + 左右各两道弧的铃铛波纹（NotificationsActive 语义）。 */
private fun DrawScope.drawBellWaves(tint: Color, center: Offset, edge: Float) {
    val stroke = Stroke(width = edge * 0.11f, cap = StrokeCap.Round)
    drawBellBody(tint, center, edge, stroke)
    val waveRadius = edge * 0.62f
    val waveStroke = Stroke(width = edge * 0.10f, cap = StrokeCap.Round)
    listOf(-1f, 1f).forEach { side ->
        val startAngle = if (side < 0f) 214f else 306f
        drawArc(
            tint,
            startAngle,
            40f,
            useCenter = false,
            topLeft = Offset(center.x - waveRadius, center.y - waveRadius),
            size = Size(waveRadius * 2, waveRadius * 2),
            style = waveStroke,
        )
    }
}

/** 铃铛 + 斜杠（NotificationsOff 语义）：斜杠直接叠画在铃身上。 */
private fun DrawScope.drawBellOff(tint: Color, center: Offset, edge: Float) {
    val stroke = Stroke(width = edge * 0.11f, cap = StrokeCap.Round)
    drawBellBody(tint, center, edge, stroke)
    val slash = edge * 0.46f
    drawLine(
        tint,
        Offset(center.x - slash, center.y - slash),
        Offset(center.x + slash, center.y + slash),
        stroke.width,
        StrokeCap.Round,
    )
}

private fun DrawScope.drawBellBody(tint: Color, center: Offset, edge: Float, stroke: Stroke) {
    fun x(u: Float) = center.x + u * edge
    fun y(v: Float) = center.y + v * edge
    val body = androidx.compose.ui.graphics.Path().apply {
        moveTo(x(-0.34f), y(0.16f))
        lineTo(x(-0.34f), y(0.24f))
        cubicTo(x(-0.34f), y(-0.16f), x(-0.18f), y(-0.34f), x(0f), y(-0.34f))
        cubicTo(x(0.18f), y(-0.34f), x(0.34f), y(-0.16f), x(0.34f), y(0.16f))
        lineTo(x(0.34f), y(0.24f))
        moveTo(x(-0.34f), y(0.24f))
        lineTo(x(0.34f), y(0.24f))
    }
    drawPath(body, tint, style = stroke)
    drawCircle(tint, radius = edge * 0.07f, center = Offset(x(0f), y(0.40f)))
}

/** 时钟（即将上课的装饰图标）：表圈 + 指向 12 点与 4 点的两根针。 */
private fun DrawScope.drawClockGlyph(tint: Color, center: Offset, edge: Float) {
    val stroke = Stroke(width = edge * 0.11f, cap = StrokeCap.Round)
    val radius = edge * 0.34f
    drawCircle(tint, radius = radius, center = center, style = stroke)
    drawLine(tint, center, Offset(center.x, center.y - radius * 0.62f), stroke.width, StrokeCap.Round)
    drawLine(
        tint,
        center,
        Offset(center.x + radius * 0.44f, center.y + radius * 0.30f),
        stroke.width,
        StrokeCap.Round,
    )
}

/**
 * 进度环：高对比 onPrimary——满圈轨道 45% 透明度、实色弧从 12 点顺时针扫过。
 * 课前传剩余比例（满 → 空），课中传已过比例（空 → 满）。
 * 比例为 0 时不画弧：圆头笔帽会在 12 点方向留下一个多余的圆点。
 */
private fun DrawScope.drawProgressRing(tint: Color, center: Offset, edge: Float, progress: Float) {
    val stroke = Stroke(width = edge * 0.12f, cap = StrokeCap.Round)
    val radius = edge * 0.32f
    val topLeft = Offset(center.x - radius, center.y - radius)
    val arcSize = Size(radius * 2, radius * 2)
    drawCircle(tint.copy(alpha = 0.45f), radius = radius, center = center, style = stroke)
    val sweep = 360f * progress.coerceIn(0f, 1f)
    if (sweep <= 0f) return
    drawArc(
        tint,
        -90f,
        sweep,
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = stroke,
    )
}

/**
 * 实时活动要先授权的平台（Android 的通知权限）在首次进入主界面时说明一次用途；
 * 已授权、问过或不需要授权的平台（iOS 实时活动不依赖通知权限）返回 null。
 * 由壳层排进启动弹窗队列，排在版本说明之后，不与其它弹窗叠在一起。
 */
@Composable
internal expect fun rememberLiveActivityPermissionIntro(): LiveActivityPermissionIntro?

internal class LiveActivityPermissionIntro(val onAllow: () -> Unit, val onLater: () -> Unit)

@Composable
internal fun LiveActivityPermissionIntroDialog(intro: LiveActivityPermissionIntro) {
    AppleAlert(
        title = "允许通知，显示课程实时动态",
        message = "上课前，交大自由行会在状态栏和通知栏顶部显示下一节课的倒计时，上课时显示距下课还有多久。\n\n" +
            "这需要通知权限，只用于实时动态，不会推送其他消息。之后也可以在首页课程卡片的 Live 菜单里开启或关闭。",
        actions = listOf(
            AppleAlertAction("暂不", AppleAlertRole.Cancel, onClick = intro.onLater),
            AppleAlertAction("允许", onClick = intro.onAllow),
        ),
        onDismissRequest = intro.onLater,
    )
}
