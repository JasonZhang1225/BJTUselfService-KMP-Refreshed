package team.bjtuss.bjtuselfservice.shared.feature.courseware

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlin.time.Clock
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.Buffer
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.readByteArray
import team.bjtuss.bjtuselfservice.shared.data.courseware.HlsMediaPlaylist
import team.bjtuss.bjtuselfservice.shared.data.courseware.HlsRecordingDownloader
import team.bjtuss.bjtuselfservice.shared.data.courseware.fetchHlsBytes
import team.bjtuss.bjtuselfservice.shared.data.homework.isSchoolPlaybackStreamUrl
import team.bjtuss.bjtuselfservice.shared.logging.AppLog
import team.bjtuss.bjtuselfservice.shared.media.TsToMp4Remuxer
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.createSchoolHttpTransport

/** 选择画面预览统一取第 10 分钟；短视频由 [playbackPreviewSegmentIndex] 回退到中点。 */
internal const val PLAYBACK_PREVIEW_POSITION_MILLIS = 600_000
internal const val PLAYBACK_PREVIEW_MAX_WIDTH_PX = 640

/** 预览帧的三种可见状态；缓存命中时在首帧组合里直接是 [Ready]。 */
internal sealed interface PlaybackPreviewFrameState {
    data object Loading : PlaybackPreviewFrameState
    class Ready(val image: ImageBitmap) : PlaybackPreviewFrameState
    data object Failed : PlaybackPreviewFrameState
}

/**
 * 三路画面并发取预览：每路独立的 `launch`，谁先解码完谁先显示，
 * 离开页面或切换课节时随组合作用域一起取消。
 */
@Composable
internal fun rememberPlaybackPreviewFrames(
    urls: List<String>,
): SnapshotStateMap<String, PlaybackPreviewFrameState> {
    val frames = remember(urls) {
        mutableStateMapOf<String, PlaybackPreviewFrameState>().apply {
            urls.forEach { url ->
                PlaybackPreviewRepository.peek(url)?.let {
                    put(url, PlaybackPreviewFrameState.Ready(it))
                }
            }
        }
    }
    LaunchedEffect(urls) {
        coroutineScope {
            urls.forEach { url ->
                if (frames[url] is PlaybackPreviewFrameState.Ready) return@forEach
                launch {
                    frames[url] = PlaybackPreviewFrameState.Loading
                    // 一路失败不能取消另外两路：结构化并发里子协程异常会连坐整个 scope。
                    val image = try {
                        PlaybackPreviewRepository.load(url)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    }
                    frames[url] = if (image != null) {
                        PlaybackPreviewFrameState.Ready(image)
                    } else {
                        PlaybackPreviewFrameState.Failed
                    }
                }
            }
        }
    }
    return frames
}

/**
 * 单路预览缩略图（调试视觉验证与外部复用）；生产列表由 `PlaybackStreamCard` 消费同一缓存。
 * 预览取不到时显示 [label] 对应的失败文案，不会留下空洞。
 */
@Composable
fun PlaybackStreamPreview(
    url: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val urls = remember(url) { listOf(url) }
    val frames = rememberPlaybackPreviewFrames(urls)
    Box(modifier) {
        PlaybackStreamPreviewContent(frames[url] ?: PlaybackPreviewFrameState.Loading, label)
    }
}

@Composable
internal fun PlaybackStreamPreviewContent(state: PlaybackPreviewFrameState, label: String) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        when (state) {
            is PlaybackPreviewFrameState.Ready -> Image(
                bitmap = state.image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            PlaybackPreviewFrameState.Loading -> CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = Color.White.copy(alpha = 0.85f),
                strokeWidth = 2.dp,
            )
            PlaybackPreviewFrameState.Failed -> Text(
                "$label · 预览不可用",
                modifier = Modifier.padding(horizontal = 8.dp),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.8f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

/**
 * 预览帧内存 + 磁盘二级缓存。
 *
 * 内存 LRU 只在主线程读写（Compose 的 `LaunchedEffect` 恢复在主线程），
 * 磁盘读写和取帧都在 IO 调度器；页面内反复勾选、滚动和短时间内重新进入同一课节都直接命中。
 *
 * 缓存键去掉查询串（学校地址可能带易变 token）后加上目标时间点；
 * 指纹相同的 URL 复用同一张图，磁盘文件名再用稳定哈希缩短。
 */
internal object PlaybackPreviewRepository {
    private const val TAG = "PlaybackPreview"
    private const val MAX_MEMORY_ENTRIES = 16
    private const val TIMEOUT_MILLIS = 25_000L
    private val memory = LinkedHashMap<String, ImageBitmap>()
    private val transport: SchoolHttpTransport by lazy { createSchoolHttpTransport() }

    /** 仅允许主线程访问；命中后把条目移到 LRU 末尾。 */
    fun peek(
        url: String,
        positionMillis: Int = PLAYBACK_PREVIEW_POSITION_MILLIS,
    ): ImageBitmap? {
        val key = playbackPreviewCacheKey(url, positionMillis)
        val image = memory.remove(key) ?: return null
        memory[key] = image
        return image
    }

    suspend fun load(
        url: String,
        positionMillis: Int = PLAYBACK_PREVIEW_POSITION_MILLIS,
        maxWidthPx: Int = PLAYBACK_PREVIEW_MAX_WIDTH_PX,
    ): ImageBitmap? {
        val started = TimeSource.Monotonic.markNow()
        peek(url, positionMillis)?.let {
            AppLog.d(TAG, "cache=memory elapsed=${started.elapsedNow().inWholeMilliseconds}ms")
            return it
        }
        val key = playbackPreviewCacheKey(url, positionMillis)
        val diskStarted = TimeSource.Monotonic.markNow()
        playbackPreviewDiskCache.read(key)?.let { bytes ->
            val image = withContext(Dispatchers.Default) { decodePlaybackPreviewImage(bytes) }
            if (image != null) {
                remember(key, image)
                AppLog.d(
                    TAG,
                    "cache=disk elapsed=${diskStarted.elapsedNow().inWholeMilliseconds}ms size=${bytes.size}",
                )
                return image
            }
        }
        val jpeg = withTimeoutOrNull(TIMEOUT_MILLIS) {
            capturePlaybackPreviewJpeg(url, positionMillis, maxWidthPx, transport)
        }
        val image = if (jpeg != null) {
            withContext(Dispatchers.Default) { decodePlaybackPreviewImage(jpeg) }
        } else {
            null
        }
        if (jpeg != null && image != null) {
            remember(key, image)
            playbackPreviewDiskCache.write(key, jpeg)
            AppLog.d(
                TAG,
                "cache=network elapsed=${started.elapsedNow().inWholeMilliseconds}ms size=${jpeg.size}",
            )
            return image
        }
        AppLog.d(TAG, "cache=miss elapsed=${started.elapsedNow().inWholeMilliseconds}ms")
        return null
    }

    private fun remember(key: String, image: ImageBitmap) {
        memory.remove(key)
        memory[key] = image
        while (memory.size > MAX_MEMORY_ENTRIES) {
            val oldest = memory.keys.firstOrNull() ?: break
            memory.remove(oldest)
        }
    }
}

/**
 * 轻量取帧：只解析播放列表、定位目标时间所在的单个分片并转封装，
 * 由平台解码首帧后立即释放解码器；不会起完整播放器，也不会全量缓冲。
 */
internal suspend fun capturePlaybackPreviewJpeg(
    url: String,
    positionMillis: Int,
    maxWidthPx: Int,
    transport: SchoolHttpTransport,
): ByteArray? = withContext(Dispatchers.IO) {
    if (!isSchoolPlaybackStreamUrl(url)) return@withContext null
    val playlistStarted = TimeSource.Monotonic.markNow()
    // 预览选低码率子流：画面够辨认即可，少下几百 KB。正式下载仍取原有变体。
    val playlist = HlsRecordingDownloader(transport, retryDelayMillis = 1_000)
        .resolvePlaylist(url, preferLowestVariant = true)
    val playlistMillis = playlistStarted.elapsedNow().inWholeMilliseconds
    val index = playbackPreviewSegmentIndex(playlist, positionMillis)
    val segmentStarted = TimeSource.Monotonic.markNow()
    val segment = fetchHlsBytes(transport, playlist.segmentUrls[index], retryDelayMillis = 1_000)
    val segmentMillis = segmentStarted.elapsedNow().inWholeMilliseconds
    val remuxStarted = TimeSource.Monotonic.markNow()
    // 极少数分片可能没有带 SPS/PPS，转封装失败；交给平台退回直接读远程 HLS。
    // Windows 小程序只认本地 MP4，此时返回 null，UI 显示“预览不可用”。
    val mp4 = try {
        remuxPlaybackPreviewMp4(segment)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        AppLog.d("PlaybackPreview", "remux=failed segment=$index/${playlist.segmentUrls.size}")
        null
    }
    if (mp4 != null) {
        AppLog.d(
            "PlaybackPreview",
            "playlist=${playlistMillis}ms segment=$index/${playlist.segmentUrls.size} " +
                "segment=${segmentMillis}ms remux=${remuxStarted.elapsedNow().inWholeMilliseconds}ms " +
                "ts=${segment.size} mp4=${mp4.size}",
        )
    }
    decodePlaybackPreviewMp4(url, positionMillis, mp4 ?: ByteArray(0), maxWidthPx)
}

/** 播放列表中的分片长度近似均匀；短课取中点，其他取第 10 分钟附近。 */
internal fun playbackPreviewSegmentIndex(
    playlist: HlsMediaPlaylist,
    positionMillis: Int = PLAYBACK_PREVIEW_POSITION_MILLIS,
): Int {
    require(playlist.segmentUrls.isNotEmpty() && playlist.durationSeconds > 0)
    val second = minOf(positionMillis / 1000.0, playlist.durationSeconds / 2)
    return (second / playlist.durationSeconds * playlist.segmentUrls.size)
        .toInt()
        .coerceIn(playlist.segmentUrls.indices)
}

/** 单个分片无损转封装为本地 MP4，交给各平台系统解码器取第一帧。 */
internal suspend fun remuxPlaybackPreviewMp4(segment: ByteArray): ByteArray {
    val chunks = mutableListOf<ByteArray>()
    val remuxer = TsToMp4Remuxer(writeSample = { chunks += it })
    remuxer.feed(segment)
    remuxer.finish()
    val header = remuxer.buildHeader()
    val size = header.size + chunks.sumOf { it.size }
    return ByteArray(size).also { output ->
        header.copyInto(output)
        var offset = header.size
        chunks.forEach { chunk ->
            chunk.copyInto(output, offset)
            offset += chunk.size
        }
    }
}

/** 缓存键：去掉查询串/片段，只留稳定路径与目标秒数。 */
internal fun playbackPreviewCacheKey(url: String, positionMillis: Int): String =
    url.substringBefore('#').substringBefore('?') + "#" + (positionMillis / 1000)

/** 把 MP4 首帧解码为 JPEG；平台实现负责缩放、释放解码资源。 */
internal expect suspend fun decodePlaybackPreviewMp4(
    url: String,
    positionMillis: Int,
    mp4: ByteArray,
    maxWidthPx: Int,
): ByteArray?

/** 把磁盘/内存里的 JPEG 解码成 Compose 位图。 */
internal expect fun decodePlaybackPreviewImage(bytes: ByteArray): ImageBitmap?

/**
 * 预览磁盘缓存：文件名用稳定 64 位指纹，附带时间戳旁车文件。
 * 14 天过期；超过 60 张或 48 MB 时从最旧的开始删。写盘先落 `.part` 再原子改名。
 */
internal class PlaybackPreviewDiskCache(
    private val root: Path = Path(SystemTemporaryDirectory, "BJTUselfService-playback-previews"),
    private val maxFiles: Int = 60,
    private val maxBytes: Long = 48L * 1024 * 1024,
    private val maxAgeSeconds: Long = 14L * 24 * 60 * 60,
    private val nowSeconds: () -> Long = { Clock.System.now().epochSeconds },
) {
    suspend fun read(key: String): ByteArray? = withContext(Dispatchers.IO) {
        val path = imageFile(key)
        if (!SystemFileSystem.exists(path)) return@withContext null
        val stamp = readStamp(key)
        if (stamp == null || nowSeconds() - stamp > maxAgeSeconds) {
            delete(key)
            return@withContext null
        }
        runCatching { SystemFileSystem.source(path).buffered().use { it.readByteArray() } }.getOrNull()
    }

    suspend fun write(key: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        runCatching {
            SystemFileSystem.createDirectories(root)
            val part = Path(root, "${stem(key)}.part")
            val buffer = Buffer().apply { write(bytes) }
            SystemFileSystem.sink(part).buffered().use { it.write(buffer, buffer.size) }
            val target = imageFile(key)
            SystemFileSystem.delete(target, mustExist = false)
            SystemFileSystem.atomicMove(part, target)
            writeStamp(key)
            trim()
        }
    }

    private fun delete(key: String) {
        SystemFileSystem.delete(imageFile(key), mustExist = false)
        SystemFileSystem.delete(stampFile(key), mustExist = false)
    }

    private fun readStamp(key: String): Long? = readStampFile(stampFile(key))

    private fun readStampFile(path: Path): Long? = runCatching {
        SystemFileSystem.source(path).buffered().use {
            it.readByteArray().decodeToString().toLongOrNull()
        }
    }.getOrNull()

    private fun writeStamp(key: String) {
        val buffer = Buffer().apply { write(nowSeconds().toString().encodeToByteArray()) }
        SystemFileSystem.sink(stampFile(key)).buffered().use { it.write(buffer, buffer.size) }
    }

    private fun trim() {
        val files = runCatching {
            SystemFileSystem.list(root).filter { it.name.endsWith(".jpg") }.toList()
        }.getOrNull() ?: return
        if (files.isEmpty()) return
        val entries = files.mapNotNull { path ->
            val size = SystemFileSystem.metadataOrNull(path)?.size ?: return@mapNotNull null
            val stamp = readStampFile(Path(root, path.name.removeSuffix(".jpg") + ".stamp")) ?: 0L
            Triple(path, size, stamp)
        }.sortedBy { it.third }
        var count = entries.size
        var total = entries.sumOf { it.second }
        for ((path, size, stamp) in entries) {
            if (nowSeconds() - stamp > maxAgeSeconds || count > maxFiles || total > maxBytes) {
                SystemFileSystem.delete(path, mustExist = false)
                SystemFileSystem.delete(
                    Path(root, path.name.removeSuffix(".jpg") + ".stamp"),
                    mustExist = false,
                )
                count--
                total -= size
            }
        }
    }

    private fun imageFile(key: String): Path = Path(root, "${stem(key)}.jpg")
    private fun stampFile(key: String): Path = Path(root, "${stem(key)}.stamp")

    private fun stem(key: String): String {
        var hash = -3750763034362895579L
        key.encodeToByteArray().forEach { byte ->
            hash = (hash xor (byte.toLong() and 255)) * 1099511628211L
        }
        return hash.toULong().toString(16).padStart(16, '0')
    }
}

internal val playbackPreviewDiskCache = PlaybackPreviewDiskCache()
