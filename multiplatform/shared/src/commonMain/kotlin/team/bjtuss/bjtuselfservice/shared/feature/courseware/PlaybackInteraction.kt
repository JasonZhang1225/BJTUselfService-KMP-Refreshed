package team.bjtuss.bjtuselfservice.shared.feature.courseware

import kotlin.math.abs
import kotlin.math.roundToInt
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore

/** Shared tuning for Android and the generated browser player. Times are milliseconds. */
internal object PlaybackTuning {
    const val seekStep = 15_000
    const val seekWidthFraction = 0.10
    const val previewStep = 1_000
    const val androidSlopFactor = 1.0
    const val androidLongPressFactor = 1.0
    const val webTouchSlop = 10
    const val webLongPress = 500
    const val webDoubleTap = 300
    const val systemGestureFraction = 1.0
    const val defaultBoost = 2f
    const val alternateBoost = 3f
    val boostRates = listOf(defaultBoost, alternateBoost)
    const val webKeyboardHold = 450
    const val webKeyboardRepeat = 300
    const val webKeyboardSeekStep = 2_000
    const val seekTimeout = 3_000L
    const val webDrift = 300
    const val androidDrift = 500
    const val driftCooldown = 1_000L
    const val resumeInterval = 2_000
}

internal fun playbackRateLabel(rate: Float): String = rate.toString().removeSuffix(".0") + "×"

internal enum class PlaybackDrag {
    Pending, Seek, Brightness, Volume, PassThrough,
}

internal fun playbackDrag(dx: Double, dy: Double, slop: Double, fullscreen: Boolean, left: Boolean): PlaybackDrag =
    when {
        maxOf(abs(dx), abs(dy)) <= slop -> PlaybackDrag.Pending
        abs(dx) > abs(dy) -> PlaybackDrag.Seek
        !fullscreen -> PlaybackDrag.PassThrough
        left -> PlaybackDrag.Brightness
        else -> PlaybackDrag.Volume
    }

internal fun playbackDragTarget(origin: Int, dx: Double, width: Int, duration: Int): Int {
    val delta = dx / width.coerceAtLeast(1) / PlaybackTuning.seekWidthFraction * PlaybackTuning.seekStep
    val step = PlaybackTuning.previewStep
    return (origin + (delta / step).roundToInt() * step).coerceIn(0, duration)
}

internal class PlaybackGesture(
    private val origin: Int,
    private val width: Int,
    private val duration: Int,
    private val fullscreen: Boolean,
    private val left: Boolean,
) {
    var drag = PlaybackDrag.Pending
        private set
    var target: Int? = null
        private set

    fun move(dx: Double, dy: Double, slop: Double) {
        if (drag == PlaybackDrag.Pending) drag = playbackDrag(dx, dy, slop, fullscreen, left)
        if (drag == PlaybackDrag.Seek && duration > 0) target = playbackDragTarget(origin, dx, width, duration)
    }

    fun finish(commit: Boolean): Int? = target.takeIf { commit }.also { target = null }
}

internal data class PlaybackSpeed(val normal: Float = 1f, val temporary: Float? = null) {
    val effective: Float get() = temporary ?: normal
    fun restore(): PlaybackSpeed = copy(temporary = null)
}

internal class PlaybackSeekGeneration {
    data class Request(val generation: Long, val target: Int)
    private var generation = 0L
    fun request(target: Int): Request = Request(++generation, target)
    fun accepts(request: Request): Boolean = request.generation == generation
    fun invalidate() { generation++ }
}

/** Transient player configuration. The callback accepts only confirmed media time (zero on completion). */
data class PlaybackPlayerSession(
    val gestures: Boolean = true,
    val enhanced: Boolean = true,
    val boost: Float = PlaybackTuning.defaultBoost,
    val resumeMillis: Int = 0,
    val onConfirmedPosition: (Int) -> Unit = {},
)

internal const val PLAYBACK_RESUME_METADATA_PREFIX = "playback.resume."

class PlaybackPositionStore(private val cache: CacheStore, private val accountScope: String) {
    internal fun load(lessonKey: String): Int =
        cache.metadata(accountScope, PLAYBACK_RESUME_METADATA_PREFIX + lessonKey)?.toIntOrNull()?.coerceAtLeast(0) ?: 0

    internal fun save(lessonKey: String, millis: Int) {
        val key = PLAYBACK_RESUME_METADATA_PREFIX + lessonKey
        if (millis <= 0) cache.deleteMetadata(accountScope, key)
        else cache.putMetadata(accountScope, key, millis.toString())
    }

    internal fun setting(key: String): String? = cache.setting(key)
    internal fun saveSetting(key: String, value: String) = cache.putSetting(key, value)
}
