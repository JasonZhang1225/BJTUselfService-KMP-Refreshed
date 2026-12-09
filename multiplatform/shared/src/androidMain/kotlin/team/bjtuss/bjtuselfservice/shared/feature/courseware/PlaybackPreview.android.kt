package team.bjtuss.bjtuselfservice.shared.feature.courseware

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/**
 * Android 预览只解码 App 从学校 HLS 取回并转封装的单个分片：
 * 不再用 MediaPlayer + TextureView 起完整播放器，也不占用正式播放要用的硬件解码器。
 * 本地分片失败时退回系统 HLS 探测（MediaMetadataRetriever 直接读流）。
 */
internal actual suspend fun decodePlaybackPreviewMp4(
    url: String,
    positionMillis: Int,
    mp4: ByteArray,
    maxWidthPx: Int,
): ByteArray? = withContext(Dispatchers.IO) {
    val file = runCatching { File.createTempFile("bjtu-preview-", ".mp4") }.getOrNull()
    try {
        val local = file?.let {
            runCatching {
                it.writeBytes(mp4)
                decodeJpeg(maxWidthPx) { retriever ->
                    retriever.setDataSource(it.absolutePath)
                    retriever.frameAt(0L)
                }
            }.getOrNull()
        }
        local ?: runCatching {
            decodeJpeg(maxWidthPx) { retriever ->
                retriever.setDataSource(url, emptyMap<String, String>())
                retriever.frameAt(positionMillis * 1_000L)
            }
        }.getOrNull()
    } finally {
        file?.delete()
    }
}

internal actual fun decodePlaybackPreviewImage(bytes: ByteArray): ImageBitmap? =
    runCatching {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()

private inline fun decodeJpeg(maxWidthPx: Int, block: (MediaMetadataRetriever) -> Bitmap?): ByteArray? {
    val retriever = MediaMetadataRetriever()
    return try {
        val bitmap = block(retriever) ?: return null
        try {
            val scaled = bitmap.scaledToWidth(maxWidthPx)
            try {
                ByteArrayOutputStream().use { output ->
                    if (!scaled.compress(Bitmap.CompressFormat.JPEG, 82, output)) return null
                    output.toByteArray()
                }
            } finally {
                if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
            }
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    } catch (_: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

private fun MediaMetadataRetriever.frameAt(timeUs: Long): Bitmap? =
    getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)

/** 按 640 px 宽等比缩小；解码器给的原始帧通常 1920×1080，直接留在内存里太浪费。 */
private fun Bitmap.scaledToWidth(maxWidthPx: Int): Bitmap {
    if (width <= maxWidthPx) return this
    val targetWidth = maxWidthPx.coerceAtLeast(1)
    val targetHeight = (height.toLong() * targetWidth / width).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(this, targetWidth, targetHeight, true)
}
