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
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.time.TimeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 播放器手势触达的平台能力：屏幕亮度与系统媒体音量（绝对值 0..1）。
 */
internal interface PlaybackGestureSystem {
    /** 当前屏幕亮度 0..1。 */
    fun currentBrightness(): Float = 1f

    /** 设置当前窗口/屏幕亮度 0..1。 */
    fun setScreenBrightness(fraction: Float)

    /** 当前媒体音量 0..1。 */
    fun currentVolume(): Float = 0.5f

    /** 设置媒体绝对音量 0..1（不弹系统音量框，由播放器居中胶囊统一展示）。 */
    fun setVolume(fraction: Float)

    /** 退出播放器时恢复进入前的亮度。 */
    fun restoreBrightness()
}

/** 平台宿主注入；默认 null 表示没有亮度/音量能力。 */
internal val LocalPlaybackGestureSystem = staticCompositionLocalOf<PlaybackGestureSystem?> { null }

/** 读屏（TalkBack / VoiceOver）是否开启；开启时整层手势禁用，只保留可点按钮。 */
internal val LocalPlaybackScreenReaderEnabled = staticCompositionLocalOf { false }

/**
 * 覆盖画面区的手势层（Wave 6，代码级复刻 PiliPlus `view.dart`）。
 *
 * - 锁屏态：允许轻点唤出锁按钮 3 秒，屏蔽双击/长按/滑动；
 * - 未锁屏：
 *   - 单击：显隐顶底控制栏；
 *   - 双击三分区：左 1/4 快退 10s（连击累加）、中 2/4 播放/暂停、右 1/4 快进 10s（连击累加）；
 *   - 长按（300ms）：轻震进入临时倍速，顶部胶囊持续常驻，**手指微抖不打断**，松手恢复原倍速；
 *   - 横滑（3:1 轴锁）：全宽 90 秒预览，拖入顶角取消区提示「松开手指，取消进退」，松手提交一次 seek；
 *   - 纵滑三分区（3:1 轴锁）：左 1/3 亮度、中 1/3 上下滑进退全屏、右 1/3 真实百分比音量；
 *   - 四边 25dp 边缘不启动滑动，保留系统返回与通知栏手势。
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
    val fullscreenThresholdPx = with(density) { PlaybackGestureTokens.fullscreenSlideThreshold.toPx() }

    var brightness by remember { mutableStateOf(1f) }
    var boosting by remember { mutableStateOf(false) }

    LaunchedEffect(system) {
        brightness = system?.currentBrightness() ?: 1f
    }

    // 暂停 / 锁屏 / 结束时自动退出长按倍速。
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
                Modifier.pointerInput(system, edgePx, slopPx, doubleTapSlopPx, fullscreenThresholdPx, boostRate) {
                    val taps = PlaybackTapArbiter(
                        windowMillis = PlaybackGestureTokens.doubleTapMillis,
                        maxDistancePx = doubleTapSlopPx,
                    )
                    var pendingTapJob: Job? = null

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        val snapshot = latestState
                        val widthPx = size.width.toFloat()
                        val heightPx = size.height.toFloat()

                        // 锁屏态：仅处理轻点以唤醒锁按钮 3 秒，禁止双击/长按/滑动。
                        if (snapshot.locked) {
                            taps.cancel()
                            pendingTapJob?.cancel()
                            pendingTapJob = null
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed) break
                                val delta = change.position - down.position
                                if (!change.pressed) {
                                    if (max(abs(delta.x), abs(delta.y)) <= slopPx) {
                                        controller.pokeLockOverlay()
                                        change.consume()
                                    }
                                    break
                                }
                                if (max(abs(delta.x), abs(delta.y)) > slopPx) break
                            }
                            return@awaitEachGesture
                        }

                        val currentSystem = latestSystem
                        val startBrightness = currentSystem?.currentBrightness() ?: brightness
                        brightness = startBrightness
                        val startVolume = currentSystem?.currentVolume() ?: 0.5f
                        val slideAllowed = playbackSlideAllowedAt(
                            x = down.position.x,
                            y = down.position.y,
                            widthPx = widthPx,
                            heightPx = heightPx,
                            edgePx = edgePx,
                        )

                        val arbiter = PlaybackGestureArbiter(
                            PlaybackGestureContext(
                                playing = snapshot.playing,
                                fullscreen = snapshot.fullscreen,
                                verticalZone = playbackVerticalZone(down.position.x, widthPx),
                                hasSystemControls = currentSystem != null,
                                originMillis = snapshot.displayPositionMillis,
                                durationMillis = snapshot.durationMillis,
                                widthPx = widthPx,
                                heightPx = heightPx,
                                startBrightness = startBrightness,
                                startVolume = startVolume,
                                allowSlideGestures = slideAllowed,
                            ),
                        )

                        var held = false
                        var checkHold = snapshot.playing
                        // 用单调时钟算绝对截止时间：真机高刷触控屏在手指静止按住时每帧都会产生
                        // 微小电容抖动（ACTION_MOVE），若直接重置 withTimeoutOrNull(300ms) 会导致
                        // 长按计时无限被重置、永远无法触发倍速！
                        val holdMark = TimeSource.Monotonic.markNow()
                        var scrubbing = false
                        var committed = false
                        var lastBrightnessPercent = -1
                        var lastVolumePercent = -1
                        var lastVolumeUpdateUptime = 0L

                        fun enterLongPressBoost() {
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
                        }

                        try {
                            while (true) {
                                val event = if (checkHold) {
                                    val remaining = PlaybackGestureTokens.longPressMillis - holdMark.elapsedNow().inWholeMilliseconds
                                    if (remaining <= 0L) {
                                        enterLongPressBoost()
                                        continue
                                    }
                                    withTimeoutOrNull(remaining) { awaitPointerEvent() }
                                } else {
                                    awaitPointerEvent()
                                }
                                if (event == null) {
                                    // 300ms 内未锁轴且未抬指：进入长按倍速，顶部胶囊常驻显示直到抬指。
                                    enterLongPressBoost()
                                    continue
                                }

                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (event.changes.any { it.id != down.id && it.pressed }) break
                                if (change.isConsumed) break
                                if (latestState.locked) break

                                val position = change.position
                                val delta = position - down.position

                                if (held) {
                                    // 对标 PiliPlus：进入长按倍速后手指微抖不取消，直到抬起才恢复原倍速。
                                    change.consume()
                                    if (!change.pressed) {
                                        arbiter.endBoost()
                                        held = false
                                        boosting = false
                                        controller.boost(false)
                                        break
                                    }
                                    continue
                                }

                                // 未触发长按前如果位移超过 slop，取消长按计时。
                                if (checkHold && max(abs(delta.x), abs(delta.y)) > slopPx) {
                                    checkHold = false
                                }

                                val axis = arbiter.move(delta.x, delta.y, slopPx, fullscreenThresholdPx)
                                if (axis != PlaybackDragAxis.Pending && axis != PlaybackDragAxis.PassThrough) {
                                    checkHold = false
                                    taps.cancel()
                                    pendingTapJob?.cancel()
                                    pendingTapJob = null
                                }

                                when (axis) {
                                    PlaybackDragAxis.Seek -> {
                                        val inCancelCorner = playbackInSeekCancelCorner(
                                            x = position.x,
                                            y = position.y,
                                            widthPx = widthPx,
                                            heightPx = heightPx,
                                        )
                                        if (!scrubbing) {
                                            val target = arbiter.seekTargetMillis ?: snapshot.displayPositionMillis
                                            scrubbing = true
                                            controller.beginScrub(
                                                millis = target,
                                                originMillis = snapshot.displayPositionMillis,
                                                showControls = false,
                                            )
                                        }
                                        if (inCancelCorner) {
                                            controller.setScrubCancelActive(true)
                                        } else {
                                            arbiter.seekTargetMillis?.let { controller.updateScrub(it) }
                                        }
                                        change.consume()
                                    }
                                    PlaybackDragAxis.Brightness -> {
                                        val fraction = arbiter.brightnessFraction
                                        if (fraction != null) {
                                            brightness = fraction
                                            currentSystem?.setScreenBrightness(fraction)
                                            val percent = (fraction * 100f).roundToInt()
                                            if (percent != lastBrightnessPercent) {
                                                lastBrightnessPercent = percent
                                                controller.showMeterHud(PlaybackMeterKind.Brightness, fraction)
                                            }
                                            change.consume()
                                        }
                                    }
                                    PlaybackDragAxis.Volume -> {
                                        val fraction = arbiter.volumeFraction
                                        if (fraction != null) {
                                            val now = change.uptimeMillis
                                            val percent = (fraction * 100f).roundToInt()
                                            // 20ms 节流（对齐 PiliPlus EasyThrottle 20ms）
                                            if (percent != lastVolumePercent || now - lastVolumeUpdateUptime >= 20L) {
                                                lastVolumePercent = percent
                                                lastVolumeUpdateUptime = now
                                                currentSystem?.setVolume(fraction)
                                                controller.showMeterHud(PlaybackMeterKind.Volume, fraction)
                                            }
                                            change.consume()
                                        }
                                    }
                                    PlaybackDragAxis.FullscreenSlide -> {
                                        val targetFs = arbiter.fullscreenSlideTarget
                                        if (targetFs != null && targetFs != latestState.fullscreen) {
                                            controller.setFullscreen(targetFs)
                                        }
                                        change.consume()
                                    }
                                    PlaybackDragAxis.Pending -> Unit
                                    PlaybackDragAxis.PassThrough -> {
                                        if (max(abs(delta.x), abs(delta.y)) > slopPx) break
                                    }
                                }

                                if (!change.pressed) {
                                    if (scrubbing) {
                                        if (!latestState.scrubCancelActive) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        controller.commitScrub()
                                        committed = true
                                        scrubbing = false
                                    } else if (
                                        (axis == PlaybackDragAxis.Pending || axis == PlaybackDragAxis.PassThrough) &&
                                        max(abs(delta.x), abs(delta.y)) <= slopPx &&
                                        change.uptimeMillis - down.uptimeMillis <= PlaybackGestureTokens.longPressMillis
                                    ) {
                                        when (val result = taps.tap(change.uptimeMillis, position.x, position.y, widthPx)) {
                                            is PlaybackTapResult.DoubleTap -> {
                                                pendingTapJob?.cancel()
                                                pendingTapJob = null
                                                when (result.zone) {
                                                    PlaybackDoubleTapZone.Left -> controller.triggerQuickSeek(PlaybackQuickSeekDirection.Backward)
                                                    PlaybackDoubleTapZone.Center -> controller.toggle()
                                                    PlaybackDoubleTapZone.Right -> controller.triggerQuickSeek(PlaybackQuickSeekDirection.Forward)
                                                }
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
