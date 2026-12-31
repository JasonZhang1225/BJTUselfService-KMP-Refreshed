package team.bjtuss.bjtuselfservice.shared.feature.courseware

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import team.bjtuss.bjtuselfservice.shared.agent.remote.validForRemoteSync
import team.bjtuss.bjtuselfservice.shared.agent.remote.remoteSha256
import team.bjtuss.bjtuselfservice.shared.cache.CACHE_METADATA_KEY_LIMIT
import team.bjtuss.bjtuselfservice.shared.runtime.AccountMutationLock
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore

/** Shared tuning for Android and the generated browser player. Times are milliseconds. */
internal object PlaybackTuning {
    const val seekStep = 15_000
    const val seekWidthFraction = 0.10
    const val previewStep = 1_000
    const val androidSlopFactor = 1.0
    const val androidLongPressFactor = 1.0
    const val systemGestureFraction = 1.0
    const val defaultBoost = 2f
    const val alternateBoost = 3f
    val boostRates = listOf(defaultBoost, alternateBoost)
    const val seekTimeout = 3_000L
    const val webDrift = 300
    const val androidDrift = 500
    const val driftCooldown = 1_000L
    const val resumeInterval = 2_000

    // 桌面网页播放器（`PlaybackPlayerWebTemplate` 模板）专用：键鼠手感与双路同步参数。
    /** `←` / `→` 单击的快进快退步长（B 站桌面口径 5 秒）。手机端横滑定位用的是上面的 [seekStep]，不受影响。 */
    const val webSeekStep = 5_000
    /** 单击与双击的仲裁窗口：窗口内出现第二次单击按双击处理。 */
    const val webClickArbitration = 220
    /** `←` 连退重复与 `→` 长按加速的触发阈值（PiliPlus 口径 250ms）。 */
    const val webHoldThreshold = 250
    /** `←` 按住后连续快退的重复间隔。 */
    const val webHoldRepeat = 300
    /** 鼠标静止多少毫秒后隐藏控栏与指针。 */
    const val webAutoHide = 2_500
    /** 双路平滑追齐的上限，超过后直接跳齐。 */
    const val webDriftSnap = 2_000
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

internal const val PLAYBACK_RESUME_METADATA_PREFIX = team.bjtuss.bjtuselfservice.shared.cache.PLAYBACK_RESUME_METADATA_PREFIX
internal const val PLAYBACK_BOOST_RATE_SETTING_KEY = "playback.boost_rate"
private const val PLAYBACK_SYNC_METADATA_KEY = team.bjtuss.bjtuselfservice.shared.cache.PLAYBACK_SYNC_METADATA_KEY
private const val PLAYBACK_SYNC_LIMIT = 500

/** 可跨设备同步的续播条目；positionMs=0 是看完后的清除墓碑，仍参与 LWW。 */
@Serializable
data class PlaybackProgressEntry(
    val lessonKey: String,
    val positionMs: Int,
    val durationMs: Int? = null,
    val updatedAt: Long,
)

class PlaybackPositionStore(
    private val cache: CacheStore,
    private val accountScope: String,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutableChanges = MutableSharedFlow<PlaybackProgressEntry>(extraBufferCapacity = 8)
    /** 本机确认过的位置变化；控制器只在这些事件上做节流上传。 */
    val changes: SharedFlow<PlaybackProgressEntry> = mutableChanges.asSharedFlow()
    private val lock = AccountMutationLock()
    private var entries: Map<String, PlaybackProgressEntry>? = null
    private var lastPersistAt = 0L
    private var lastResumeWrite: PlaybackProgressEntry? = null

    /** 清缓存后同步失效内存副本，防止下一次上传或保存把旧进度写回。 */
    internal fun invalidateAfterClear() = lock.withLock {
        entries = null
        lastPersistAt = 0L
        lastResumeWrite = null
    }

    internal fun load(lessonKey: String): Int =
        cache.metadata(accountScope, resumeKey(lessonKey))?.toIntOrNull()?.coerceAtLeast(0) ?: 0

    internal fun save(lessonKey: String, millis: Int, force: Boolean = false) {
        val entry = cache.mutate {
            lock.withLock {
                val normalized = millis.coerceAtLeast(0)
                val previous = entries()[lessonKey]
                val stamp = nowMillis()
                val updated = PlaybackProgressEntry(
                    lessonKey, normalized, previous?.durationMs, maxOf(stamp, (previous?.updatedAt ?: 0) + 1),
                )
                // 每两秒仍更新内存和同步事件。连续播放最多十秒写一次，切课、跳转、退出和看完立即写。
                val last = lastResumeWrite
                if (force || normalized == 0 || last == null || last.lessonKey != lessonKey ||
                    stamp - last.updatedAt !in 0L until 10_000L || normalized < last.positionMs ||
                    normalized - last.positionMs > 30_000
                ) {
                    writeResume(lessonKey, normalized)
                    lastResumeWrite = updated
                }
                val next = entries() + (lessonKey to updated)
                if (force || lastPersistAt == 0L || normalized == 0 || stamp - lastPersistAt >= 30_000) {
                    persist(next)
                    lastPersistAt = stamp
                } else {
                    entries = latest(next.values).associateBy { it.lessonKey }
                }
                updated
            }
        }
        mutableChanges.tryEmit(entry)
    }

    /** 可上传的条目（含 0 清除墓碑）；最多保留最近 500 条。 */
    internal fun syncEntries(): List<PlaybackProgressEntry> = lock.withLock { latest(entries().values) }

    /** Site 上的进度按 lessonKey LWW 合并；返回是否改动了本机。 */
    internal fun mergeRemote(remote: List<PlaybackProgressEntry>): Boolean = cache.mutate {
        lock.withLock {
            val current = entries().toMutableMap()
            var changed = false
            for (entry in remote) {
                if (!entry.validForRemoteSync()) continue
                val local = current[entry.lessonKey]
                if (local != null && mergeOrder.compare(entry, local) <= 0) continue
                current[entry.lessonKey] = entry
                writeResume(entry.lessonKey, entry.positionMs)
                if (lastResumeWrite?.lessonKey == entry.lessonKey) lastResumeWrite = null
                changed = true
            }
            if (changed) persist(current)
            changed
        }
    }

    private val mergeOrder = compareBy<PlaybackProgressEntry> { it.updatedAt }
        .thenBy { it.positionMs }.thenBy { it.durationMs ?: -1 }

    private fun latest(values: Collection<PlaybackProgressEntry>): List<PlaybackProgressEntry> =
        values.filter { it.validForRemoteSync() }
            .sortedWith(compareByDescending<PlaybackProgressEntry> { it.updatedAt }.thenByDescending { it.lessonKey })
            .take(PLAYBACK_SYNC_LIMIT)

    private fun entries(): Map<String, PlaybackProgressEntry> {
        entries?.let { return it }
        val loaded = runCatching {
            val saved = cache.metadata(accountScope, PLAYBACK_SYNC_METADATA_KEY) ?: return@runCatching mutableMapOf()
            json.decodeFromString(ListSerializer(PlaybackProgressEntry.serializer()), saved)
                .associateByTo(mutableMapOf()) { it.lessonKey }
        }.getOrDefault(mutableMapOf())
        entries = loaded
        return loaded
    }

    private fun persist(next: Map<String, PlaybackProgressEntry>) {
        val kept = latest(next.values)
        entries = kept.associateBy { it.lessonKey }
        cache.putMetadata(accountScope, PLAYBACK_SYNC_METADATA_KEY,
            json.encodeToString(ListSerializer(PlaybackProgressEntry.serializer()), kept))
    }

    private fun resumeKey(lessonKey: String): String {
        val key = PLAYBACK_RESUME_METADATA_PREFIX + lessonKey
        if (key.length <= CACHE_METADATA_KEY_LIMIT) return key
        return PLAYBACK_RESUME_METADATA_PREFIX + "." + remoteSha256(lessonKey.encodeToByteArray()).toHexString()
    }

    private fun writeResume(lessonKey: String, millis: Int) {
        val key = resumeKey(lessonKey)
        if (millis <= 0) cache.deleteMetadata(accountScope, key)
        else cache.putMetadata(accountScope, key, millis.toString())
    }

    internal fun setting(key: String): String? = cache.setting(key)
    internal fun saveSetting(key: String, value: String) = cache.putSetting(key, value)
}
