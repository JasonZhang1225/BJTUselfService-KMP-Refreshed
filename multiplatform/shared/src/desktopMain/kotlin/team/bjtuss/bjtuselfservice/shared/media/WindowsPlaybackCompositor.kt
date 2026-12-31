package team.bjtuss.bjtuselfservice.shared.media

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackCompositeQuality

/**
 * Windows：调用随 App 打包的合成小程序 `BJTUPlaybackCompositor.exe`
 * （Media Foundation 解码 → 等比缩放 → 左右并排 → H.264 编码 → MP4）。
 *
 * 小程序以资源形式放在 jar 里（`native/BJTUPlaybackCompositor.exe`），首次使用时释放到
 * `%LOCALAPPDATA%\BJTUselfServiceKMP\tools\`；没编译过（打包机没有 C++ 工具链）时
 * [isAvailable] 为 false，任务改为分别保存两路视频。
 */
internal object WindowsPlaybackCompositor : ProgressiveVideoCompositor {

    override val isAvailable: Boolean get() = locateHelper() != null
    override val retainsEncodedSegmentsOnInterrupt: Boolean get() = false

    override suspend fun openProgressive(work: MediaWorkDirectory, durationSeconds: Double,
        quality: PlaybackCompositeQuality): ProgressiveComposition = withContext(Dispatchers.IO) {
        WindowsProgressiveComposition(work, durationSeconds, quality)
    }

    override suspend fun composeSideBySide(
        leftPath: String,
        rightPath: String,
        outputPath: String,
        quality: PlaybackCompositeQuality,
        onProgress: (Float) -> Unit,
        onStatus: (String?) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val helper = locateHelper() ?: throw CompositionException("缺少合成组件")
        val process = ProcessBuilder(
            helper.absolutePath,
            "compose",
            leftPath,
            rightPath,
            outputPath,
            quality.width.toString(),
            quality.height.toString(),
            quality.bitRate.toString(),
            "--parent-pid",
            ProcessHandle.current().pid().toString(),
        )
            .redirectError(ProcessBuilder.Redirect.PIPE)
            .start()
        try {
            val result = awaitPlaybackHelper(process, onProgress, onStatus) { device ->
                onStatus(device?.let { "合成设备：$it" })
            }
            if (result.code != 0) {
                val reason = result.diagnostic.ifBlank { "退出码 ${result.code}" }
                File(outputPath).delete()
                throw CompositionException(reason)
            }
        } catch (error: CancellationException) {
            process.destroyForcibly()
            File(outputPath).delete()
            throw error
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }
}

/** 仅在源码环境没有打包资源时才允许指定调试路径。 */
private const val HELPER_PROPERTY = "bjtu.playback.compositor.helper"

private const val HELPER_RESOURCE = "/native/BJTUPlaybackCompositor.exe"

/** 合成小程序所在的工具目录（MSI 卸载时会连带清掉 `%LOCALAPPDATA%\BJTUselfServiceKMP`）。 */
internal fun windowsHelperDirectory(): File {
    val root = System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home")
    return File(root, "BJTUselfServiceKMP/tools")
}

internal fun locateHelper(): File? {
    if (WindowsPlaybackCompositor::class.java.getResource(HELPER_RESOURCE) != null) return extractHelper()
    return System.getProperty(HELPER_PROPERTY)
        ?.let(::File)
        ?.takeIf { it.isFile }
}

/**
 * 把 jar 里的合成小程序释放到 `%LOCALAPPDATA%\BJTUselfServiceKMP\tools\`。
 *
 * 文件名带内容摘要：版本变化时不会覆盖正在运行的旧文件，也不用反复释放。
 */
@Synchronized
internal fun extractHelper(): File? {
    val bytes = WindowsPlaybackCompositor::class.java.getResourceAsStream(HELPER_RESOURCE)
        ?.use { it.readBytes() }
        ?: return null
    return writeHelperFile(windowsHelperDirectory(), bytes)
}

/**
 * 把小程序字节写成可执行文件；文件名带内容摘要。
 *
 * 摘要来自文件内容：同一个版本反复调用不会重复写盘（正在运行的那份也不会被覆盖）。
 */
internal fun writeHelperFile(directory: File, bytes: ByteArray): File? {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    val tag = digest.joinToString("") { "%02x".format(it) }
    if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) return null
    val target = File(directory, "BJTUPlaybackCompositor-$tag.exe")
    fun matches(): Boolean {
        if (!Files.isRegularFile(target.toPath(), LinkOption.NOFOLLOW_LINKS) || target.length() != bytes.size.toLong()) return false
        return Files.newInputStream(target.toPath(), LinkOption.NOFOLLOW_LINKS).use { input ->
            input.readNBytes(bytes.size).contentEquals(bytes) && input.read() == -1
        }
    }
    try {
        if (matches()) return target
        val temporary = Files.createTempFile(directory.toPath(), "compositor-", ".tmp")
        try {
            Files.write(temporary, bytes)
            try {
                Files.move(temporary, target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
        if (!matches()) return null
    } catch (_: IOException) {
        return null
    }
    val oldHelper = Regex("""BJTUPlaybackCompositor-(?:[0-9a-f]{8}|[0-9a-f]{64})\.exe""")
    directory.listFiles()
        ?.filter { it.name != target.name && oldHelper.matches(it.name) && it.isFile }
        ?.forEach { it.delete() }
    return target
}
