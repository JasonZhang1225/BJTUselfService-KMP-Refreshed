package team.bjtuss.bjtuselfservice.shared.feature.courseware

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.Window
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt

@Composable
internal fun PlaybackStageGestures(
    fullscreen: Boolean,
    interactionEpoch: Int,
    boostRate: Float,
    seekDuration: Int,
    gestureWindow: Window?,
    audioManager: AudioManager?,
    position: () -> Int,
    onPreview: (Int?) -> Unit,
    seek: (Int) -> Unit,
    toggle: () -> Unit,
    boost: () -> Boolean,
    restore: () -> Unit,
) {
    val readPosition by rememberUpdatedState(position)
    val gestureDuration by rememberUpdatedState(seekDuration)
    val onReleaseSeek by rememberUpdatedState(seek)
    val onTap by rememberUpdatedState(toggle)
    val onBoost by rememberUpdatedState(boost)
    val onRestore by rememberUpdatedState(restore)
    Box(Modifier.fillMaxSize().pointerInput(fullscreen, interactionEpoch, boostRate, gestureWindow, audioManager) {
        var lastTapTime = 0L
        var lastTapPoint = Offset.Unspecified
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            val slop = viewConfiguration.touchSlop * PlaybackTuning.androidSlopFactor
            if (down.position.x < slop || down.position.x > size.width - slop) return@awaitEachGesture
            val left = down.position.x < size.width / 2f
            val gesture = PlaybackGesture(readPosition(), size.width, gestureDuration, fullscreen, left)
            val brightStart = gestureWindow?.takeIf { fullscreen && left }?.let { window ->
                window.attributes.screenBrightness.takeIf { it >= 0f } ?: systemBrightness(window.context)
            }
            val volumeControl = audioManager?.takeIf { fullscreen && !left && !it.isVolumeFixed }
            val volumeStart = volumeControl?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
            val volumeMax = volumeControl?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
            var appliedVolume = volumeStart
            val longPressAt = down.uptimeMillis + (viewConfiguration.longPressTimeoutMillis * PlaybackTuning.androidLongPressFactor).toLong()
            var checkHold = true
            var held = false
            var tapRecorded = false
            try {
                while (true) {
                    val event = if (checkHold) {
                        withTimeoutOrNull((longPressAt - SystemClock.uptimeMillis()).coerceAtLeast(1)) { awaitPointerEvent() }
                    } else awaitPointerEvent()
                    if (event == null) {
                        checkHold = false
                        lastTapTime = 0
                        held = onBoost()
                        continue
                    }
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    val outside = change.position.x < 0 || change.position.x > size.width ||
                        change.position.y < 0 || change.position.y > size.height
                    if (change.isConsumed || outside || event.changes.any { it.id != down.id && it.pressed }) break
                    val delta = change.position - down.position
                    if (!held) {
                        gesture.move(delta.x.toDouble(), delta.y.toDouble(), slop)
                    }
                    if (gesture.drag != PlaybackDrag.Pending) {
                        checkHold = false
                        lastTapTime = 0
                    }
                    if (gesture.drag == PlaybackDrag.PassThrough) break
                    if (!change.pressed) {
                        gesture.finish(commit = true)?.let(onReleaseSeek)
                        if (checkHold && gestureDuration > 0 && change.uptimeMillis < longPressAt) {
                            val elapsed = change.uptimeMillis - lastTapTime
                            if (elapsed in viewConfiguration.doubleTapMinTimeMillis..viewConfiguration.doubleTapTimeoutMillis &&
                                lastTapPoint.isSpecified && (change.position - lastTapPoint).getDistance() <= slop * 2) {
                                lastTapTime = 0
                                onTap()
                                change.consume()
                            } else {
                                lastTapTime = change.uptimeMillis
                                lastTapPoint = change.position
                                tapRecorded = true
                            }
                        } else if (held || gesture.drag != PlaybackDrag.Pending) change.consume()
                        break
                    }
                    val adjustment = -delta.y / size.height.coerceAtLeast(1) * PlaybackTuning.systemGestureFraction
                    when (gesture.drag) {
                        PlaybackDrag.Seek -> { onPreview(gesture.target); change.consume() }
                        PlaybackDrag.Brightness -> {
                            val window = gestureWindow
                            if (window != null && brightStart != null) {
                                window.attributes = window.attributes.apply {
                                    screenBrightness = (brightStart + adjustment).coerceIn(0.01, 1.0).toFloat()
                                }
                            }
                            change.consume()
                        }
                        PlaybackDrag.Volume -> {
                            val requested = (volumeStart + adjustment * volumeMax).roundToInt().coerceIn(0, volumeMax)
                            if (volumeControl != null && appliedVolume != requested) {
                                try {
                                    volumeControl.setStreamVolume(AudioManager.STREAM_MUSIC, requested, 0)
                                    appliedVolume = requested
                                } catch (_: SecurityException) {
                                    // The system audio policy owns this route.
                                }
                            }
                            change.consume()
                        }
                        PlaybackDrag.Pending -> if (held) change.consume()
                        PlaybackDrag.PassThrough -> Unit
                    }
                    if (!change.isConsumed && awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }) break
                }
            } finally {
                onPreview(gesture.finish(commit = false))
                if (held) onRestore()
                if (!tapRecorded) lastTapTime = 0
            }
        }
    })
}

private fun systemBrightness(context: Context): Float =
    android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
