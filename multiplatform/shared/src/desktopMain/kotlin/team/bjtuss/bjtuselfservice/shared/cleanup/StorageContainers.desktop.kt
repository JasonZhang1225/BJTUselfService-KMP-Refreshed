package team.bjtuss.bjtuselfservice.shared.cleanup

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import team.bjtuss.bjtuselfservice.shared.agent.currentMacAppBundle

/**
 * 桌面端的容器根目录：
 * - macOS：`.app` 包本体、`~/Library/Application Support/BJTUselfServiceKMP`（数据）、
 *   `~/Library/{Caches,Logs}/BJTUselfServiceKMP`（缓存与日志，以前完全没被扫描）；
 * - Windows：安装目录（`jpackage.app-path` 的父目录，通常在 `Program Files` 下，只读枚举）、
 *   `%LOCALAPPDATA%\BJTUselfServiceKMP`（数据）、`%TEMP%\bjtu-*`（缓存）。
 *
 * 没有系统级「应用存储」数字，所以只给文件遍历实测，`systemTotalBytes` 保持 null。
 */
internal actual suspend fun measureStorageContainers(): StorageContainers = withContext(Dispatchers.IO) {
    val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
    val appRoots = listOfNotNull(installDirectory(windows))
    val dataRoots: List<Path>
    val cacheRoots: List<Path>
    if (windows) {
        val local = File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "BJTUselfServiceKMP")
        dataRoots = listOf(Path(local.absolutePath))
        val temporary = File(System.getProperty("java.io.tmpdir"))
        cacheRoots = temporary.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("bjtu-") && !Files.isSymbolicLink(it.toPath()) }
            ?.map { Path(it.absolutePath) }
            .orEmpty()
    } else {
        val home = File(System.getProperty("user.home"))
        dataRoots = listOf(Path(File(home, "Library/Application Support/BJTUselfServiceKMP").absolutePath))
        cacheRoots = listOf(
            File(home, "Library/Caches/BJTUselfServiceKMP"),
            File(home, "Library/Logs/BJTUselfServiceKMP"),
        ).map { Path(it.absolutePath) }
    }
    StorageContainers(
        appRoots = appRoots,
        dataRoots = dataRoots,
        cacheRoots = cacheRoots,
        source = StorageMeasureSource.FILE_MEASURED,
        estimated = false,
    )
}

/** `jpackage.app-path` 指向当前可执行文件：Windows 取其父目录，macOS 反推出 `.app` 包。 */
private fun installDirectory(windows: Boolean): Path? {
    if (windows) {
        val executable = System.getProperty("jpackage.app-path")?.let(::File) ?: return null
        val directory = executable.parentFile ?: return null
        return if (directory.isDirectory && !Files.isSymbolicLink(directory.toPath())) Path(directory.absolutePath) else null
    }
    return currentMacAppBundle()?.let { Path(it.absolutePath) }
}
