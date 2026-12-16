package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 手势规格（Wave 6，代码级复刻 PiliPlus `lib/plugin/pl_player/view/view.dart`）。
 * 全部以纯 Kotlin 常量表达，便于在桌面与 iOS 单元测试里逐条断言。
 */
internal object PlaybackGestureTokens {
    /** 四边边缘保护宽度（PiliPlus `_kOffsetThreshold = 25.0`），留给系统返回与通知栏下拉。 */
    val edgeMargin = 25.dp

    /** 轴锁定前的最小位移。 */
    val touchSlop = 8.dp

    /** 轴锁定比例（PiliPlus `dx > 3 * dy` / `dy > 3 * dx`），避免斜滑误触。 */
    const val axisRatio = 3.0f

    /** 长按进入倍速的阈值：300ms（PiliPlus `view.dart:1175`）。 */
    const val longPressMillis = 300L

    /** 双击窗口 300ms。 */
    const val doubleTapMillis = 300L

    /** 双击的第二次抬起位移上限 24dp。 */
    val doubleTapSlop = 24.dp

    /** 双击左/右快退快进单次步长（PiliPlus `Pref.fastForBackwardDuration = 10`）。 */
    const val quickSeekSeconds = 10

    /** 双击快进快退连续点击累加窗口（PiliPlus `BackwardSeekIndicator` 400ms）。 */
    const val quickSeekAccumulateMillis = 400L

    /** 横滑全程：屏幕宽度默认对应 90 秒（1 秒步进）。 */
    const val seekFullWidthMillis = 90_000
    const val seekStepMillis = 1_000

    /** 横滑取消角：顶部 12.5% 高度内的左右 12.5% 区域（PiliPlus `view.dart:1017-1020`）。 */
    const val seekCancelCornerFraction = 0.125f

    /** 纵滑灵敏度（PiliPlus `view.dart:1055,1090`）：亮度 `dy / (3 * H)`，音量 `dy / (0.5 * H)`。 */
    const val brightnessHeightFactor = 3.0f
    const val volumeHeightFactor = 0.5f

    /** 中 1/3 上下滑进退全屏的触发位移阈值。 */
    val fullscreenSlideThreshold = 24.dp

    /** 亮度/音量 HUD 停滑后的自动消失延迟（PiliPlus `200ms`）。 */
    const val meterHudHideMillis = 200L
}

/** 按下后根据位移锁定的手势轴。 */
internal enum class PlaybackDragAxis {
    /** 还没超过 slop 或方向不够明确，继续观察。 */
    Pending,

    /** 横滑 seek。 */
    Seek,

    /** 左 1/3 纵滑亮度。 */
    Brightness,

    /** 中 1/3 纵滑进/退全屏。 */
    FullscreenSlide,

    /** 右 1/3 纵滑音量。 */
    Volume,

    /** 不接管。 */
    PassThrough,
}

/** 双击水平三分区（PiliPlus `view.dart:1111-1121`：左 1/4、中 2/4、右 1/4）。 */
internal enum class PlaybackDoubleTapZone { Left, Center, Right }

/** 纵滑水平三分区（PiliPlus `view.dart:982-1006`：左 1/3 亮度、中 1/3 全屏、右 1/3 音量）。 */
internal enum class PlaybackVerticalZone { Left, Center, Right }

/**
 * 一次按下时冻结的手势上下文。
 */
internal data class PlaybackGestureContext(
    val playing: Boolean,
    val fullscreen: Boolean,
    val verticalZone: PlaybackVerticalZone,
    val hasSystemControls: Boolean,
    val originMillis: Int,
    val durationMillis: Int,
    val widthPx: Float,
    val heightPx: Float,
    val startBrightness: Float,
    val startVolume: Float,
    val allowSlideGestures: Boolean = true,
)

/**
 * 一次按下 → 抬起之间的手势仲裁状态机（纯 Kotlin，对标 PiliPlus `view.dart`）。
 */
internal class PlaybackGestureArbiter(private val context: PlaybackGestureContext) {
    var axis: PlaybackDragAxis = PlaybackDragAxis.Pending
        private set

    /** 横滑目标位置；只有 [axis] 为 [PlaybackDragAxis.Seek] 时非空。 */
    var seekTargetMillis: Int? = null
        private set

    /** 亮度目标 0..1（绝对）；只有 [axis] 为 Brightness 时非空。 */
    var brightnessFraction: Float? = null
        private set

    /** 音量目标 0..1（绝对）；只有 [axis] 为 Volume 时非空。 */
    var volumeFraction: Float? = null
        private set

    /** 中 1/3 上下滑触发的目标全屏状态（只触发一次）。 */
    var fullscreenSlideTarget: Boolean? = null
        private set

    private var fullscreenSlideFired = false

    /** 长按加速是否已进入。 */
    var boosting: Boolean = false
        private set

    /** 位移是否已锁定轴。 */
    val moved: Boolean get() = axis != PlaybackDragAxis.Pending

    /** 长按是否允许：必须正在播放、未锁轴、未加速。 */
    fun canBoost(): Boolean = context.playing && !boosting && axis == PlaybackDragAxis.Pending

    /** 进入长按加速。 */
    fun startBoost(): Boolean {
        if (!canBoost()) return false
        boosting = true
        return true
    }

    /** 退出长按加速。 */
    fun endBoost(): Boolean {
        if (!boosting) return false
        boosting = false
        return true
    }

    /**
     * 消费一次移动。
     * 注意：与 PiliPlus `LongPressGestureRecognizer` 一致，一旦进入 [boosting]，
     * 后续手指微移不会切轴也不会自动取消加速，直到手指抬起才结束。
     */
    fun move(dxPx: Float, dyPx: Float, slopPx: Float, fullscreenThresholdPx: Float = slopPx * 3f): PlaybackDragAxis {
        if (boosting) return axis
        if (!context.allowSlideGestures) return PlaybackDragAxis.PassThrough
        val ax = abs(dxPx)
        val ay = abs(dyPx)
        if (axis == PlaybackDragAxis.Pending) {
            if (max(ax, ay) <= slopPx) return axis
            axis = lockAxis(ax, ay)
        }
        when (axis) {
            PlaybackDragAxis.Seek -> {
                seekTargetMillis = playbackSeekTarget(
                    originMillis = context.originMillis,
                    dxPx = dxPx,
                    widthPx = context.widthPx,
                    durationMillis = context.durationMillis,
                )
            }
            PlaybackDragAxis.Brightness -> {
                val denom = safeHeight() * PlaybackGestureTokens.brightnessHeightFactor
                brightnessFraction = (context.startBrightness - dyPx / denom).coerceIn(0f, 1f)
            }
            PlaybackDragAxis.Volume -> {
                val denom = safeHeight() * PlaybackGestureTokens.volumeHeightFactor
                volumeFraction = (context.startVolume - dyPx / denom).coerceIn(0f, 1f)
            }
            PlaybackDragAxis.FullscreenSlide -> {
                if (!fullscreenSlideFired) {
                    if (dyPx < -fullscreenThresholdPx && !context.fullscreen) {
                        fullscreenSlideFired = true
                        fullscreenSlideTarget = true
                    } else if (dyPx > fullscreenThresholdPx && context.fullscreen) {
                        fullscreenSlideFired = true
                        fullscreenSlideTarget = false
                    }
                }
            }
            PlaybackDragAxis.Pending, PlaybackDragAxis.PassThrough -> Unit
        }
        return axis
    }

    private fun lockAxis(ax: Float, ay: Float): PlaybackDragAxis {
        val horizontal = ax > ay * PlaybackGestureTokens.axisRatio
        val vertical = ay > ax * PlaybackGestureTokens.axisRatio
        return when {
            horizontal -> if (context.durationMillis > 0) PlaybackDragAxis.Seek else PlaybackDragAxis.PassThrough
            !vertical -> PlaybackDragAxis.Pending
            else -> when (context.verticalZone) {
                PlaybackVerticalZone.Left -> if (context.hasSystemControls) PlaybackDragAxis.Brightness else PlaybackDragAxis.PassThrough
                PlaybackVerticalZone.Center -> PlaybackDragAxis.FullscreenSlide
                PlaybackVerticalZone.Right -> if (context.hasSystemControls) PlaybackDragAxis.Volume else PlaybackDragAxis.PassThrough
            }
        }
    }

    private fun safeHeight(): Float = context.heightPx.coerceAtLeast(1f)
}

/**
 * 滑动手势是否允许从 `(x, y)` 启动（对标 PiliPlus `_isPositionAllowed`：四边 25dp 内禁用滑动，避免误触系统手势）。
 * 轻点显隐控制栏不受边缘限制。
 */
internal fun playbackSlideAllowedAt(
    x: Float,
    y: Float,
    widthPx: Float,
    heightPx: Float,
    edgePx: Float,
): Boolean {
    if (widthPx <= 0f || heightPx <= 0f) return true
    return x >= edgePx && y >= edgePx && x <= widthPx - edgePx && y <= heightPx - edgePx
}

/** 纵滑三分区：左 1/3 亮度、中 1/3 全屏切换、右 1/3 音量。 */
internal fun playbackVerticalZone(x: Float, widthPx: Float): PlaybackVerticalZone {
    if (widthPx <= 0f) return PlaybackVerticalZone.Center
    val third = widthPx / 3f
    return when {
        x < third -> PlaybackVerticalZone.Left
        x < third * 2f -> PlaybackVerticalZone.Center
        else -> PlaybackVerticalZone.Right
    }
}

/** 双击三分区：左 1/4 快退、中 2/4 播放/暂停、右 1/4 快进（PiliPlus `view.dart:1111-1121`）。 */
internal fun playbackDoubleTapZone(x: Float, widthPx: Float): PlaybackDoubleTapZone {
    if (widthPx <= 0f) return PlaybackDoubleTapZone.Center
    val quarter = widthPx / 4f
    return when {
        x < quarter -> PlaybackDoubleTapZone.Left
        x < quarter * 3f -> PlaybackDoubleTapZone.Center
        else -> PlaybackDoubleTapZone.Right
    }
}

/** 横滑取消角：顶部 12.5% 高度的左右 12.5% 宽度内（PiliPlus `view.dart:1017-1020`）。 */
internal fun playbackInSeekCancelCorner(
    x: Float,
    y: Float,
    widthPx: Float,
    heightPx: Float,
): Boolean {
    if (widthPx <= 0f || heightPx <= 0f) return false
    val f = PlaybackGestureTokens.seekCancelCornerFraction
    return y <= heightPx * f && (x <= widthPx * f || x >= widthPx * (1f - f))
}

/** 横滑距离换算：以按下位置为基准，全宽 90 秒，按 1 秒取整。 */
internal fun playbackSeekTarget(originMillis: Int, dxPx: Float, widthPx: Float, durationMillis: Int): Int {
    if (durationMillis <= 0) return 0
    val width = widthPx.coerceAtLeast(1f)
    val deltaMillis = (dxPx / width) * PlaybackGestureTokens.seekFullWidthMillis
    val stepped = (deltaMillis / PlaybackGestureTokens.seekStepMillis).roundToInt() * PlaybackGestureTokens.seekStepMillis
    return (originMillis + stepped).coerceIn(0, durationMillis)
}

/** 单击/双击仲裁结果。 */
internal sealed interface PlaybackTapResult {
    /** 第一次轻点：在 [timeoutMillis] 后若无第二次轻点则执行显隐控制层。 */
    data class PendingSingle(val timeoutMillis: Long) : PlaybackTapResult

    /** 第二次轻点在窗口内且位置足够近：按 [zone] 分发快退 / 播放暂停 / 快进。 */
    data class DoubleTap(val zone: PlaybackDoubleTapZone) : PlaybackTapResult
}

/** 单击延迟与双击判定（纯 Kotlin）。 */
internal class PlaybackTapArbiter(
    private val windowMillis: Long = PlaybackGestureTokens.doubleTapMillis,
    private val maxDistancePx: Float = 48f,
) {
    private var pendingAt: Long = -1L
    private var pendingX: Float = 0f
    private var pendingY: Float = 0f

    val hasPending: Boolean get() = pendingAt >= 0L

    fun tap(timeMillis: Long, x: Float, y: Float, widthPx: Float): PlaybackTapResult {
        val previous = pendingAt
        if (previous >= 0L) {
            val delta = timeMillis - previous
            val near = abs(x - pendingX) <= maxDistancePx && abs(y - pendingY) <= maxDistancePx
            pendingAt = -1L
            if (delta in 0..windowMillis && near) {
                return PlaybackTapResult.DoubleTap(playbackDoubleTapZone(x, widthPx))
            }
        }
        pendingAt = timeMillis
        pendingX = x
        pendingY = y
        return PlaybackTapResult.PendingSingle(windowMillis)
    }

    /** 任何滑动、长按或锁屏都作废待定的单击。 */
    fun cancel() {
        pendingAt = -1L
    }
}

/**
 * 控制层是否允许在 3 秒后自动隐藏（对标 PiliPlus `hideTaskControls`）。
 */
internal fun playbackControlsAutoHideAllowed(
    state: PlaybackPlayerState,
    interacting: Boolean = false,
    menuOpen: Boolean = false,
): Boolean = state.controlsVisible &&
    !state.locked &&
    state.playing &&
    state.scrubMillis == null &&
    !state.longPressBoosting &&
    !state.showGestureGuide &&
    !interacting &&
    !menuOpen &&
    state.phase != PlaybackPhase.Ended &&
    state.phase != PlaybackPhase.Error

/** HUD 百分比文案，例如 `62%`。 */
internal fun playbackPercentLabel(fraction: Float): String {
    val percent = (fraction.coerceIn(0f, 1f) * 100f).roundToInt()
    return "$percent%"
}

/** 横滑差值文案，例如 `+15s` / `-10s`。 */
internal fun playbackSeekDeltaLabel(deltaMillis: Int): String {
    val seconds = (deltaMillis / 1000f).roundToInt()
    return if (seconds >= 0) "+${seconds}s" else "${seconds}s"
}
