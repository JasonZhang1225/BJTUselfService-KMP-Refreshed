package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 播放器手势需要触达的平台能力：屏幕亮度与音量。
 *
 * 这里**没有**用 `expect/actual`：Android / iOS 的播放器实现由并行代理在同一个
 * `androidMain`/`iosMain` 的 `player` 目录里落地，`expect` 会额外要求他们同步补 actual，
 * 且重复的 actual 声明会直接编译失败。改为在 commonMain 声明接口，由平台宿主通过
 * [LocalPlaybackGestureSystem] 注入；没有注入时手势层只处理 seek/单击/双击/长按，
 * 全屏纵滑按“不接管”处理（不消费事件）。
 */
internal interface PlaybackGestureSystem {
    /** 当前屏幕亮度 0..1；拿不到就返回 1f（第一次纵滑从满亮度开始）。 */
    fun currentBrightness(): Float = 1f

    /** 设置当前窗口亮度 0..1。 */
    fun setScreenBrightness(fraction: Float)

    /** 在当前音量上叠加 [deltaFraction]（-1..1，一屏高度为 1）。 */
    fun adjustVolume(deltaFraction: Float)

    /** 退出播放器 / 退出全屏时恢复系统亮度。 */
    fun restoreBrightness()
}

/** 平台宿主注入；默认 null 表示没有亮度/音量能力。 */
internal val LocalPlaybackGestureSystem = staticCompositionLocalOf<PlaybackGestureSystem?> { null }

/**
 * 读屏（TalkBack / VoiceOver）是否开启。compose-ui 公共的 `AccessibilityManager` 只暴露
 * `calculateRecommendedTimeoutMillis`，四端无法在 commonMain 判断“读屏已开”，所以由平台宿主
 * （`AccessibilityManager.isEnabled && isTouchExplorationEnabled`、`UIAccessibilityIsVoiceOverRunning`）
 * 注入这一位；开启时整层手势禁用，只保留可点按钮。
 */
internal val LocalPlaybackScreenReaderEnabled = staticCompositionLocalOf { false }

/**
 * 覆盖画面区的手势层（Wave 6）。叠在 `PlaybackVideoSurface` 之上、`PlaybackPlayerChrome` 之下：
 *
 * - 控件与进度条在自己的 pointerInput 里先消费，本层拿不到它们的事件；
 * - 屏幕左右 24.dp 边缘不接管，留给系统返回；
 * - 单击延迟到双击窗口结束才显隐控制层；
 * - 非全屏纵滑不消费（让页面继续滚动）；
 * - 锁屏或读屏开启时整层不接管。
 *
 * 本层没有自己的尺寸：调用方必须传 `Modifier.fillMaxSize()` 之类的约束，让它与画面区重合。
 *
 * @param boostRate 长按加速的临时倍速，取用户在设置里选的档位（默认 2×）。
 */
@Composable
internal fun PlaybackGestureLayer(
    controller: PlaybackPlayerController,
    modifier: Modifier = Modifier,
    system: PlaybackGestureSystem? = LocalPlaybackGestureSystem.current,
    boostRate: Float = playbackBoostRates.first(),
) {
    val state by controller.state.collectAsState()
    val screenReaderEnabled = LocalPlaybackScreenReaderEnabled.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val tapScope = rememberCoroutineScope()
    val latestState by rememberUpdatedState(state)
    val latestSystem by rememberUpdatedState(system)

    val edgePx = with(density) { PlaybackGestureTokens.edgeMargin.toPx() }
    val slopPx = with(density) { PlaybackGestureTokens.touchSlop.toPx() }
    val doubleTapSlopPx = with(density) { PlaybackGestureTokens.doubleTapSlop.toPx() }
    val seekStepMillis = PlaybackGestureTokens.seekStepMillis

    // 亮度没有系统级 getter 时从满亮度起算，本层记住“上一次调到的亮度”，下次纵滑接着调。
    var brightness by remember { mutableStateOf(1f) }
    var boosting by remember { mutableStateOf(false) }

    LaunchedEffect(system) {
        brightness = system?.currentBrightness() ?: 1f
    }

    // “暂停 / 锁屏 / 播放结束”都不允许继续加速；离开页面由 DisposableEffect 兜底。
    LaunchedEffect(state.playing, state.locked) {
        if (boosting && (!state.playing || state.locked)) {
            boosting = false
            controller.boost(false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (boosting) controller.boost(false)
            latestSystem?.restoreBrightness()
        }
    }

    val gesturesEnabled = !screenReaderEnabled
    Spacer(
        modifier.then(
            if (gesturesEnabled) {
                Modifier.pointerInput(system, edgePx, slopPx, doubleTapSlopPx, seekStepMillis, boostRate) {
                    val taps = PlaybackTapArbiter(
                        windowMillis = PlaybackGestureTokens.doubleTapMillis,
                        maxDistancePx = doubleTapSlopPx,
                    )
                    var pendingTapJob: Job? = null

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        val snapshot = latestState
                        if (!playbackGestureAcceptsStart(down.position.x, size.width.toFloat(), edgePx, snapshot.locked)) {
                            taps.cancel()
                            pendingTapJob?.cancel()
                            pendingTapJob = null
                            return@awaitEachGesture
                        }
                        val currentSystem = latestSystem
                        val arbiter = PlaybackGestureArbiter(
                            PlaybackGestureContext(
                                playing = snapshot.playing,
                                fullscreen = snapshot.fullscreen && currentSystem != null,
                                leftHalf = down.position.x < size.width / 2f,
                                originMillis = snapshot.displayPositionMillis,
                                durationMillis = snapshot.durationMillis,
                                widthPx = size.width.toFloat(),
                                heightPx = size.height.toFloat(),
                                startBrightness = brightness,
                            ),
                        )
                        var held = false
                        var checkHold = true
                        var scrubbing = false
                        var committed = false
                        var appliedVolume = 0f
                        var lastBrightnessPercent = -1
                        var lastVolumePercent = Int.MIN_VALUE
                        try {
                            while (true) {
                                val event = if (checkHold) {
                                    withTimeoutOrNull(PlaybackGestureTokens.longPressMillis) { awaitPointerEvent() }
                                } else {
                                    awaitPointerEvent()
                                }
                                if (event == null) {
                                    // 400 ms 没移动也没抬起：进入长按加速。
                                    checkHold = false
                                    taps.cancel()
                                    pendingTapJob?.cancel()
                                    pendingTapJob = null
                                    if (arbiter.startBoost()) {
                                        held = true
                                        boosting = true
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        controller.boost(true, boostRate)
                                    }
                                    continue
                                }
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (event.changes.any { it.id != down.id && it.pressed }) break
                                if (change.isConsumed) break
                                if (latestState.locked) break
                                val position = change.position
                                if (position.x < 0f || position.x > size.width || position.y < 0f || position.y > size.height) break
                                val delta = position - down.position

                                if (held) {
                                    // 长按期间移动或抬指都恢复原速，并且不再把这次手势解释成 seek。
                                    if (!change.pressed || abs(delta.x) > slopPx || abs(delta.y) > slopPx) {
                                        arbiter.endBoost()
                                        held = false
                                        boosting = false
                                        controller.boost(false)
                                        change.consume()
                                        break
                                    }
                                    change.consume()
                                    continue
                                }

                                val axis = arbiter.move(delta.x, delta.y, slopPx)
                                if (axis != PlaybackDragAxis.Pending) {
                                    checkHold = false
                                    taps.cancel()
                                    pendingTapJob?.cancel()
                                    pendingTapJob = null
                                }
                                when (axis) {
                                    PlaybackDragAxis.Seek -> {
                                        val target = arbiter.seekTargetMillis
                                        if (target != null) {
                                            if (!scrubbing) {
                                                scrubbing = true
                                                controller.beginScrub(target)
                                            } else {
                                                controller.updateScrub(target)
                                            }
                                            controller.showHint(PlaybackHint(PlaybackHintKind.Seek, formatPlayerTime(target)))
                                            change.consume()
                                        }
                                    }
                                    PlaybackDragAxis.Brightness -> {
                                        val fraction = arbiter.brightnessFraction
                                        if (fraction != null) {
                                            brightness = fraction
                                            currentSystem?.setScreenBrightness(fraction)
                                            val percent = (fraction * 100f).roundToInt()
                                            if (percent != lastBrightnessPercent) {
                                                lastBrightnessPercent = percent
                                                controller.showHint(
                                                    PlaybackHint(PlaybackHintKind.Brightness, "亮度 ${playbackPercentLabel(fraction)}"),
                                                )
                                            }
                                            change.consume()
                                        }
                                    }
                                    PlaybackDragAxis.Volume -> {
                                        val target = arbiter.volumeDelta
                                        if (target != appliedVolume) {
                                            currentSystem?.adjustVolume(target - appliedVolume)
                                            appliedVolume = target
                                            val percent = (target * 100f).roundToInt()
                                            if (percent != lastVolumePercent) {
                                                lastVolumePercent = percent
                                                controller.showHint(
                                                    PlaybackHint(PlaybackHintKind.Volume, "音量 ${playbackSignedPercentLabel(target)}"),
                                                )
                                            }
                                        }
                                        change.consume()
                                    }
                                    PlaybackDragAxis.Pending -> Unit
                                    // 非全屏纵滑 / 没时长：不消费，让页面继续滚动。
                                    PlaybackDragAxis.PassThrough -> break
                                }

                                if (!change.pressed) {
                                    if (scrubbing) {
                                        controller.commitScrub()
                                        committed = true
                                        scrubbing = false
                                    } else if (
                                        axis == PlaybackDragAxis.Pending &&
                                        change.uptimeMillis - down.uptimeMillis <= PlaybackGestureTokens.longPressMillis
                                    ) {
                                        // 超过长按时长的按住不算轻点（暂停时长按不应变成显隐控制层）。
                                        // 单击：必须等双击窗口结束才显隐控制层。
                                        when (val result = taps.tap(change.uptimeMillis, position.x, position.y)) {
                                            is PlaybackTapResult.DoubleTap -> {
                                                pendingTapJob?.cancel()
                                                pendingTapJob = null
                                                controller.toggle()
                                            }
                                            is PlaybackTapResult.PendingSingle -> {
                                                pendingTapJob?.cancel()
                                                pendingTapJob = tapScope.launch {
                                                    delay(result.timeoutMillis)
                                                    controller.toggleControls()
                                                }
                                            }
                                        }
                                    }
                                    change.consume()
                                    break
                                }
                            }
                        } finally {
                            if (held || arbiter.boosting) {
                                held = false
                                boosting = false
                                arbiter.endBoost()
                                controller.boost(false)
                            }
                            if (scrubbing && !committed) controller.cancelScrub()
                        }
                    }
                }
            } else {
                Modifier
            },
        ),
    )
}
