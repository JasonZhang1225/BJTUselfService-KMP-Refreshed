package team.bjtuss.bjtuselfservice.shared.feature.courseware

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.data.homework.isSchoolPlaybackStreamUrl
import team.bjtuss.bjtuselfservice.shared.media.awaitPlaybackHelper

/**
 * 桌面预览复用 App 从学校 HLS 取回的单个分片：Windows 交给随包 Media Foundation 小程序，
 * macOS 交给 AVFoundation 小程序；两边都只解码一帧。系统缺小程序时返回 null。
 */
internal actual suspend fun decodePlaybackPreviewMp4(
    url: String,
    positionMillis: Int,
    mp4: ByteArray,
    maxWidthPx: Int,
): ByteArray? = withContext(Dispatchers.IO) {
    val helper = locateVideoFrameHelper() ?: return@withContext null
    val windows = currentPlatform().isWindows
    val media = Files.createTempFile("bjtu-preview-", ".mp4").toFile()
    val output = Files.createTempFile("bjtu-preview-", if (windows) ".bmp" else ".jpg").toFile()
    try {
        media.writeBytes(mp4)
        val local = runCatching {
            runVideoFrameHelper(
                helper,
                listOf("thumbnail", media.absolutePath, output.absolutePath, maxWidthPx.toString()),
            )
            if (windows) bmpToJpeg(output.readBytes()) else output.readBytes()
        }.getOrNull()?.takeIf { it.isNotEmpty() }
        // macOS 旧版小程序没有 thumbnail 子命令时退回它原有的远程 URL 截帧，保证升级期可用。
        local ?: if (!windows) captureUrlFrame(helper, url, positionMillis, maxWidthPx) else null
    } finally {
        media.delete()
        output.delete()
    }
}

internal actual fun decodePlaybackPreviewImage(bytes: ByteArray): ImageBitmap? =
    runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

private suspend fun runVideoFrameHelper(helper: File, arguments: List<String>) {
    val process = ProcessBuilder(listOf(helper.absolutePath) + arguments).start()
    try {
        check(awaitPlaybackHelper(process, {}).code == 0)
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
}

private suspend fun captureUrlFrame(
    helper: File,
    url: String,
    positionMillis: Int,
    maxWidthPx: Int,
): ByteArray? {
    if (!isSchoolPlaybackStreamUrl(url)) return null
    val output = Files.createTempFile("bjtu-preview-", ".jpg").toFile()
    return try {
        runVideoFrameHelper(
            helper,
            listOf(url, (positionMillis / 1000).toString(), output.absolutePath, maxWidthPx.toString()),
        )
        output.readBytes().takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    } finally {
        output.delete()
    }
}

private fun bmpToJpeg(bytes: ByteArray): ByteArray? = runCatching {
    Image.makeFromEncoded(bytes).encodeToData(EncodedImageFormat.JPEG, 82)?.bytes
}.getOrNull()

private const val VIDEO_FRAME_HELPER_PROPERTY = "bjtu.video-frame.helper"

/** 与日历助手同一套查找规则：打包后的 App 用自身 Resources，`desktopApp:run` 回退到 Gradle 注入的路径。 */
internal fun locateVideoFrameHelper(): File? {
    val executable = ProcessHandle.current().info().command().orElse(null)?.let(::File)
    val contents = executable?.parentFile?.parentFile
    contents?.let { File(it, "Resources/VideoFrame/BJTUVideoFrameHelper") }
        ?.takeIf(File::canExecute)
        ?.let { return it }
    return System.getProperty(VIDEO_FRAME_HELPER_PROPERTY)?.let(::File)?.takeIf(File::canExecute)
}
