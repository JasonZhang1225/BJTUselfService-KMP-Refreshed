package team.bjtuss.bjtuselfservice.shared.feature.courseware

import java.awt.Desktop
import java.io.File
import java.nio.file.Files

actual val playbackPlaysInApp: Boolean = false
actual val playbackRecordingDownloadAvailable: Boolean = true

/**
 * 写入当前用户的系统临时目录后交给默认浏览器（页面完全自包含：Safari 走原生 HLS，
 * Edge/Chrome/Firefox 用内联的 hls.js）。
 * 每次打开前清掉上一份，进程退出时再删一次；页面里没有账号信息，只有公开的录播地址。
 */
actual fun openPlaybackInSystemBrowser(html: String): Boolean = runCatching {
    if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) return false
    val root = File(System.getProperty("java.io.tmpdir"), "BJTUselfService-playback").apply { mkdirs() }
    root.listFiles()?.forEach { it.delete() }
    val page = Files.createTempFile(root.toPath(), "playback-", ".html").toFile()
    page.writeText(html, Charsets.UTF_8)
    page.deleteOnExit()
    Desktop.getDesktop().browse(page.toURI())
    true
}.getOrDefault(false)

private const val HLS_ENGINE_RESOURCE = "/playback/hls.light.min.js"

@Volatile
private var cachedEngineScript: String? = null

actual fun playbackHlsEngineScript(): String? {
    cachedEngineScript?.let { return it }
    val text = runCatching {
        object {}.javaClass.getResourceAsStream(HLS_ENGINE_RESOURCE)?.use { stream ->
            stream.readBytes().toString(Charsets.UTF_8)
        }
    }.getOrNull()
    cachedEngineScript = text
    return text
}
