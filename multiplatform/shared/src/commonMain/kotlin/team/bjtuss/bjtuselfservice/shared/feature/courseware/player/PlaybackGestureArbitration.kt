package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 手势规格（Wave 6）。参数取自调研报告 `player-ux-gap.md` §5 与 PiliPlus `view/view.dart`，
 * 全部以纯 Kotlin 常量表达，便于在桌面测试里逐条断言；不依赖 Compose 运行时。
 */
internal object PlaybackGestureTokens {
    /** 屏幕左右边缘留给系统返回手势的宽度；边缘内不接管。 */
    val edgeMargin = 24.dp

    /** 轴锁定前的最小位移（等效 viewConfiguration.touchSlop 的固定值，测试可复现）。 */
    val touchSlop = 8.dp

    /** 横滑 / 纵滑的轴锁定比例：`|dx| > 1.2|dy|` 判横滑，反之判纵滑。 */
    const val axisRatio = 1.2f

    /** 长按 400 ms。 */
    const val longPressMillis = 400L

    /** 双击窗口 300 ms。 */
    const val doubleTapMillis = 300L

    /** 双击的第二次抬起位移上限 24 dp。 */
    val doubleTapSlop = 24.dp

    /** 横滑全程：屏幕宽度对应 90 秒（旧 `PlaybackTuning.seekWidthFraction` 是 150 秒，偏快）。 */
    const val seekFullWidthMillis = 90_000

    /** 横滑步进 1 秒。 */
    const val seekStepMillis = 1_000

    /** 全屏纵滑：一屏高度改变 40% 亮度 / 100% 音量。 */
    const val brightnessPerScreen = 0.4f
    const val volumePerScreen = 1.0f
}

/** 按下后根据位移锁定的手势轴。 */
internal enum class PlaybackDragAxis {
    /** 还没超过 slop，继续观察。 */
    Pending,

    /** 横滑 seek。 */
    Seek,

    /** 全屏左半屏亮度。 */
    Brightness,

    /** 全屏右半屏音量。 */
    Volume,

    /** 不接管：把事件留给页面滚动或系统。 */
    PassThrough,
}

/**
 * 一次按下时必须冻结的手势上下文。
 *
 * 长按、横滑、纵滑都基于“按下那一刻”的播放位置与状态判定，异步引擎回报不参与本手势，
 * 避免播放位置在滑动过程中跳动、或暂停后仍进入加速。
 */
internal data class PlaybackGestureContext(
    val playing: Boolean,
    val fullscreen: Boolean,
    val leftHalf: Boolean,
    val originMillis: Int,
    val durationMillis: Int,
    val widthPx: Float,
    val heightPx: Float,
    val startBrightness: Float,
)

/**
 * 一次按下 → 抬起之间的手势仲裁状态机（纯 Kotlin）。
 *
 * 仲裁顺序（与调研 §5 一致）：边缘/锁屏由 [playbackGestureAcceptsStart] 挡在外面，
 * 控件与进度条由它们自己的 pointerInput 先消费；本类负责
 * 轴锁定 → 长按 → 横滑/纵滑。单击与双击的延迟由 [PlaybackTapArbiter] 单独处理。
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

    /** 音量相对按下时的累计变化 -1..1；只有 [axis] 为 Volume 时非空。 */
    var volumeDelta: Float = 0f
        private set

    /** 长按加速是否已进入。 */
    var boosting: Boolean = false
        private set

    /** 位移是否已超过 slop（用于取消单击/长按判定）。 */
    val moved: Boolean get() = axis != PlaybackDragAxis.Pending

    /** 长按是否仍然允许：必须正在播放、未位移、未加速。 */
    fun canBoost(): Boolean = context.playing && !boosting && axis == PlaybackDragAxis.Pending

    /** 进入长按加速；返回是否真的进入（未播放或已位移时返回 false）。 */
    fun startBoost(): Boolean {
        if (!canBoost()) return false
        boosting = true
        return true
    }

    /** 退出长按加速；返回是否真的退出，避免重复调用 `boost(false)`。 */
    fun endBoost(): Boolean {
        if (!boosting) return false
        boosting = false
        return true
    }

    /**
     * 消费一次移动。返回本帧锁定的轴；[PlaybackDragAxis.Pending] 表示还没超过 slop 或斜滑不明显。
     * 长按进行中不再切换轴（由调用方处理“移动即恢复原速”）。
     */
    fun move(dxPx: Float, dyPx: Float, slopPx: Float): PlaybackDragAxis {
        if (boosting) return axis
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
                brightnessFraction = (context.startBrightness - dyPx / safeHeight() * PlaybackGestureTokens.brightnessPerScreen)
                    .coerceIn(0f, 1f)
            }
            PlaybackDragAxis.Volume -> {
                volumeDelta = (-dyPx / safeHeight() * PlaybackGestureTokens.volumePerScreen).coerceIn(-1f, 1f)
            }
            PlaybackDragAxis.Pending, PlaybackDragAxis.PassThrough -> Unit
        }
        return axis
    }

    private fun lockAxis(ax: Float, ay: Float): PlaybackDragAxis {
        if (context.durationMillis <= 0) return PlaybackDragAxis.PassThrough
        val horizontal = ax > ay * PlaybackGestureTokens.axisRatio
        val vertical = ay > ax * PlaybackGestureTokens.axisRatio
        return when {
            horizontal -> PlaybackDragAxis.Seek
            !vertical -> PlaybackDragAxis.Pending
            !context.fullscreen -> PlaybackDragAxis.PassThrough
            context.leftHalf -> PlaybackDragAxis.Brightness
            else -> PlaybackDragAxis.Volume
        }
    }

    private fun safeHeight(): Float = context.heightPx.coerceAtLeast(1f)
}

/**
 * 屏幕边缘与锁屏时不接管手势：边缘留给系统返回，锁屏后单击/双击/滑动全部失效。
 */
internal fun playbackGestureAcceptsStart(x: Float, widthPx: Float, edgePx: Float, locked: Boolean): Boolean {
    if (locked) return false
    if (widthPx <= 0f) return true
    return x > edgePx && x < widthPx - edgePx
}

/**
 * 横滑距离换算：以按下位置为基准，屏幕宽度 = [PlaybackGestureTokens.seekFullWidthMillis]，按 1 秒取整。
 *
 * 这里没有复用 `PlaybackTuning.seekWidthFraction`（10% = 15 秒）：那是桌面 HTML 与旧 Android
 * 播放器的参数，改动会影响仍在运行的旧前端；新前端自己按“全宽 90 秒”换算并在此说明。
 */
internal fun playbackSeekTarget(originMillis: Int, dxPx: Float, widthPx: Float, durationMillis: Int): Int {
    if (durationMillis <= 0) return originMillis.coerceIn(0, 0)
    val width = widthPx.coerceAtLeast(1f)
    val deltaMillis = (dxPx / width) * PlaybackGestureTokens.seekFullWidthMillis
    val stepped = (deltaMillis / PlaybackGestureTokens.seekStepMillis).roundToInt() * PlaybackGestureTokens.seekStepMillis
    return (originMillis + stepped).coerceIn(0, durationMillis)
}

/** 单击/双击仲裁结果。 */
internal sealed interface PlaybackTapResult {
    /** 第一次轻点：必须在 [timeoutMillis] 之后才执行“显隐控制层”。 */
    data class PendingSingle(val timeoutMillis: Long) : PlaybackTapResult

    /** 第二次轻点在窗口内且位置足够近：立即播放/暂停。 */
    data object DoubleTap : PlaybackTapResult
}

/**
 * 单击延迟与双击判定（纯 Kotlin）。
 *
 * 单击要等到双击窗口结束才显隐控制层，否则每次单击都会先闪一下控制层；双击窗口由
 * 第二次“按下—抬起”的完整时间≤ [windowMillis] 与抬起位移 ≤ [maxDistancePx] 共同决定。
 */
internal class PlaybackTapArbiter(
    private val windowMillis: Long = PlaybackGestureTokens.doubleTapMillis,
    private val maxDistancePx: Float = 48f,
) {
    private var pendingAt: Long = -1L
    private var pendingX: Float = 0f
    private var pendingY: Float = 0f

    val hasPending: Boolean get() = pendingAt >= 0L

    fun tap(timeMillis: Long, x: Float, y: Float): PlaybackTapResult {
        val previous = pendingAt
        if (previous >= 0L) {
            // 上一次抬起 → 这一次抬起；窗口按“第二次抬起距第一次抬起”计算。
            val delta = timeMillis - previous
            val near = abs(x - pendingX) <= maxDistancePx && abs(y - pendingY) <= maxDistancePx
            pendingAt = -1L
            if (delta in 0..windowMillis && near) return PlaybackTapResult.DoubleTap
        }
        pendingAt = timeMillis
        pendingX = x
        pendingY = y
        return PlaybackTapResult.PendingSingle(windowMillis)
    }

    /** 任何滑动、长按或锁屏都作废待定的单击，避免拖动中弹出控制层。 */
    fun cancel() {
        pendingAt = -1L
    }
}

/**
 * 控制层是否允许在 3 秒后自动隐藏。
 *
 * 暂停/结束/出错时保持常显（用户要能找到播放与重试入口）；拖动进度条、长按加速、菜单打开、
 * 正在点按（[interacting]）与锁屏都不计时 —— 对应调研 §5“交互中暂停计时”。
 */
internal fun playbackControlsAutoHideAllowed(
    state: PlaybackPlayerState,
    interacting: Boolean = false,
    menuOpen: Boolean = false,
): Boolean = state.controlsVisible &&
    !state.locked &&
    state.playing &&
    state.scrubMillis == null &&
    !interacting &&
    !menuOpen &&
    state.rate == state.normalRate &&
    state.phase != PlaybackPhase.Ended &&
    state.phase != PlaybackPhase.Error

/** HUD 百分比文案，例如“亮度 62%”。 */
internal fun playbackPercentLabel(fraction: Float): String {
    val percent = (fraction.coerceIn(0f, 1f) * 100f).roundToInt()
    return "$percent%"
}

/** 音量相对变化的带符号文案，例如“音量 +23%” / “音量 -10%”。 */
internal fun playbackSignedPercentLabel(delta: Float): String {
    val percent = (delta.coerceIn(-1f, 1f) * 100f).roundToInt()
    return if (percent >= 0) "+$percent%" else "$percent%"
}
