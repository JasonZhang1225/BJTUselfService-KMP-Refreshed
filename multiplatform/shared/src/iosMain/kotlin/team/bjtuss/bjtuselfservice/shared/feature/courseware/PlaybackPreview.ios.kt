package team.bjtuss.bjtuselfservice.shared.feature.courseware

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import platform.AVFoundation.AVAssetImageGenerator
import platform.AVFoundation.AVURLAsset
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTime
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import kotlin.random.Random

/**
 * iOS 预览改为离屏系统解码：从学校 HLS 只取目标时间所在的一个分片，转封装成本地 MP4，
 * 用 `AVAssetImageGenerator` 解第一帧后立刻删除临时文件并释放解码器。
 *
 * 列表里不再出现 `UIKitView`，所以滚动时没有原生视图漂移、黑边或玻璃异常。
 * 万一单个分片无法解码，再退回让 AVFoundation 直接读远程 HLS（只在失败时发生）。
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal actual suspend fun decodePlaybackPreviewMp4(
    url: String,
    positionMillis: Int,
    mp4: ByteArray,
    maxWidthPx: Int,
): ByteArray? = withContext(Dispatchers.IO) {
    val path = NSTemporaryDirectory().trimEnd('/') +
        "/bjtu-preview-" + Random.nextLong().toULong().toString(16) + ".mp4"
    val wrote = runCatching {
        mp4.toNSData().writeToFile(path, atomically = true)
    }.getOrDefault(false)
    val local = if (wrote) {
        runCatching {
            generateJpeg(NSURL.fileURLWithPath(path), CMTimeMake(0, 600), maxWidthPx)
        }.getOrNull()
    } else {
        null
    }
    if (wrote) NSFileManager.defaultManager.removeItemAtPath(path, null)
    local ?: runCatching {
        generateJpeg(
            NSURL(string = url),
            CMTimeMake(positionMillis.toLong(), 1000),
            maxWidthPx,
        )
    }.getOrNull()
}

internal actual fun decodePlaybackPreviewImage(bytes: ByteArray): ImageBitmap? =
    runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun generateJpeg(url: NSURL, time: CValue<CMTime>, maxWidthPx: Int): ByteArray? {
    val asset = AVURLAsset(uRL = url, options = null)
    val generator = AVAssetImageGenerator(asset = asset).apply {
        appliesPreferredTrackTransform = true
        maximumSize = CGSizeMake(maxWidthPx.toDouble(), maxWidthPx.toDouble())
        // 允许落在邻近关键帧：HLS 每 10 秒一个分片，精确到帧没有意义。
        requestedTimeToleranceBefore = CMTimeMake(2, 1)
        requestedTimeToleranceAfter = CMTimeMake(2, 1)
    }
    val cgImage = generator.copyCGImageAtTime(time, null, null) ?: return null
    val image = UIImage.imageWithCGImage(cgImage)
    val data = UIImageJPEGRepresentation(image, 0.82) ?: return null
    return data.toByteArray()
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun ByteArray.toNSData(): NSData {
    if (isEmpty()) return NSData()
    return usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = size.convert())
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    if (length == 0uL) return byteArrayOf()
    return bytes!!.reinterpret<ByteVar>().readBytes(length.toInt())
}
