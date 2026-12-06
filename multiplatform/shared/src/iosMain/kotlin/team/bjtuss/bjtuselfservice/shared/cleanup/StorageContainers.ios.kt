package team.bjtuss.bjtuselfservice.shared.cleanup

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.io.files.Path
import platform.Foundation.NSBundle
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSTemporaryDirectory

/**
 * iOS / iPadOS 容器口径：
 * - 应用本体：`Bundle.main.bundlePath` 递归（含 `_CodeSignature` 与资源）；
 * - 数据：`NSHomeDirectory()` 下的 `Documents`、`Library`（**排除 `Caches`**）与 `tmp`；
 * - 缓存：`Library/Caches`（WebKit、URLCache 等系统缓存都在这里）。
 *
 * 小组件快照位于 App Group 容器，不属于主 App 容器，由 [platformStoragePaths] 单列。
 * 系统「设置 → 通用 → iPhone 存储空间」里的数字由系统统计，App 读不到，这里不伪造对照。
 */
@OptIn(ExperimentalForeignApi::class)
internal actual suspend fun measureStorageContainers(): StorageContainers {
    val manager = NSFileManager.defaultManager
    val home = NSHomeDirectory()
    val library = "$home/Library"
    val dataRoots = buildList {
        add(Path("$home/Documents"))
        val libraryChildren = manager.contentsOfDirectoryAtPath(library, null)?.filterIsInstance<String>()
        if (libraryChildren == null) {
            add(Path(library))
        } else {
            // 逐个加入 Library 的子目录并排除 Caches，数据段与缓存段才互斥。
            libraryChildren.filter { it != "Caches" }.forEach { add(Path("$library/$it")) }
        }
        add(Path(NSTemporaryDirectory().trimEnd('/')))
    }
    val appRoot = NSBundle.mainBundle.bundlePath
    return StorageContainers(
        appRoots = listOf(Path(appRoot)),
        dataRoots = dataRoots,
        cacheRoots = listOf(Path("$library/Caches")),
        source = StorageMeasureSource.FILE_MEASURED,
        estimated = false,
    )
}
