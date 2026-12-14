package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInCubic
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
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

/** 前景持续慢转一步的角度：cookie9 是 9 折对称，每步恰好 1/9 圈，任意一步停下都回到对称位。 */
private const val PETAL_SPIN_STEP_DEGREES = 40f

/** 前景一步的时长：9 步一圈 ≈ 20s/圈，慢而不晃眼。 */
private const val PETAL_SPIN_STEP_MILLIS = 2_200

/** 点台词换句时的前景角度冲量：3 步 = 120°，正好回到 9 折对称位，随后自然回落原节奏。 */
private const val PETAL_SPIN_IMPULSE_DEGREES = PETAL_SPIN_STEP_DEGREES * 3f

private const val PETAL_SPIN_IMPULSE_MILLIS = 650

/**
 * 花瓣按钮本体（四端共用）：只画视觉——形状形变（圆 ↔ cookie9）、持续慢转、中心图标、
 * 内缩焦点描边与按压回弹。不带任何点击或语义——点击/菜单由各平台的原生实现负责。
 *
 * 与 FlClash `_StartToggle` 的对应关系：
 * - 形变 `Morph(circle → cookie9Sided)`，450ms，正向 easeOutBack、反向 easeInCubic，
 *   形变自带 40°（2π/9）转体，停在 9 折对称位；
 * - 图标 = 尺寸 × 0.36；按压填色里叠 10% 状态层；
 * - 差异：FlClash 按下是「膨胀」，本仓按用户规格按下收缩到 0.92、松手走
 *   Spring.DampingRatioMediumBouncy 弹回。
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
    /** 递增信号：叠加一段 ease-out 角度冲量，不打断持续慢转或进度环。 */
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
    // Morph 一次构建、每次绘制只算插值路径。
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
    val spinOn = !motion && (mode == PetalMode.Active || (mode == PetalMode.Decorative && ongoing))
    val spinAngle = remember { Animatable(0f) }
    LaunchedEffect(spinOn) {
        if (!spinOn) return@LaunchedEffect
        while (true) {
            spinAngle.animateTo(
                spinAngle.value + PETAL_SPIN_STEP_DEGREES,
                tween(PETAL_SPIN_STEP_MILLIS, easing = LinearEasing),
            )
        }
    }
    // 换句冲量：叠加在持续慢转之上；尊重减少动态效果，连续点按从当前位置继续加速。
    val spinBoost = remember { Animatable(0f) }
    var seenSpinSignal by remember { mutableIntStateOf(spinSignal) }
    LaunchedEffect(spinSignal, motion) {
        if (motion) {
            spinBoost.snapTo(0f)
            seenSpinSignal = spinSignal
            return@LaunchedEffect
        }
        if (spinSignal == seenSpinSignal) return@LaunchedEffect
        seenSpinSignal = spinSignal
        spinBoost.animateTo(
            targetValue = spinBoost.value + PETAL_SPIN_IMPULSE_DEGREES,
            animationSpec = tween(PETAL_SPIN_IMPULSE_MILLIS, easing = EaseOutCubic),
        )
    }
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
    Canvas(modifier.size(petalSize)) {
        val edge = size.minDimension
        val grow = pressScale.value
        // 形变路径按 0..1 取（easeOutBack 会短暂越过 1，路径插值必须夹住）；转体用原始值，
        // 过冲的那 4° 会平滑落回对称位。
        val path = morph.toPath(morphProgress.coerceIn(0f, 1f))
        rotate(spinAngle.value + spinBoost.value + morphProgress * PETAL_SPIN_STEP_DEGREES, pivot = center) {
            translate((size.width - edge) / 2f, (size.height - edge) / 2f) {
                scale(edge * grow, edge * grow, pivot = Offset.Zero) {
                    drawPath(path, tintedFill)
                }
            }
        }
        if (focused && focusRingVisible) {
            // 焦点环的“巨型粗蓝弧”根因：花瓣路径是 0..1 的归一化轮廓，绘制时用
            // `scale(边长)` 放大到实际像素，**描边宽度也一起被放大**。上一版把 `Stroke(2.dp)`
            // 直接交给 `scale(66)` 的画布，实际线宽变成约 132px（2 × 66），从花瓣轮廓向内外各
            // 溢出 66px，被卡片上下裁切成两条巨型蓝弧。
            // 修法：描边宽度先除以缩放因子，换算回 0..1 路径坐标系；再用小 3.dp 的边长画环，
            // 环就只会贴着花瓣本体、宽度恒为 2.dp，也不跟随按压缩放抖动。
            // 颜色取与花瓣填色对比的一侧：课中/装饰态花瓣是 primary，环用 onPrimary；
            // 待机态花瓣是 controlSurface，环用 primary。
            val inset = 3.dp.toPx()
            val ringEdge = (edge - inset * 2f).coerceAtLeast(1f)
            val strokeWidthPx = 2.dp.toPx()
            val ringColor = if (mode == PetalMode.Idle) scheme.primary else scheme.onPrimary
            rotate(spinAngle.value + spinBoost.value + morphProgress * PETAL_SPIN_STEP_DEGREES, pivot = center) {
                translate((size.width - ringEdge) / 2f, (size.height - ringEdge) / 2f) {
                    scale(ringEdge, ringEdge, pivot = Offset.Zero) {
                        drawPath(path, ringColor, style = Stroke(width = strokeWidthPx / ringEdge))
                    }
                }
            }
        }
        val cx = size.width / 2f
        val cy = size.height / 2f
        val iconEdge = edge * 0.36f * grow
        when (mode) {
            PetalMode.Active -> drawBellWaves(ink, Offset(cx, cy), iconEdge)
            PetalMode.Idle -> drawBellOff(ink, Offset(cx, cy), iconEdge)
            PetalMode.Decorative ->
                if (progress != null) drawProgressRing(ink, Offset(cx, cy), iconEdge, progress)
                else drawClockGlyph(ink, Offset(cx, cy), iconEdge)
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
