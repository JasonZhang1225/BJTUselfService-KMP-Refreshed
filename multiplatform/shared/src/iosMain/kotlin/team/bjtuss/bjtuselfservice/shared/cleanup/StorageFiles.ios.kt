package team.bjtuss.bjtuselfservice.shared.cleanup

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.io.files.Path
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSFileType
import platform.Foundation.NSFileTypeDirectory
import platform.Foundation.NSFileTypeRegular
import platform.Foundation.NSFileTypeSymbolicLink
import platform.Foundation.NSNumber

@OptIn(ExperimentalForeignApi::class)
internal actual suspend fun scanStorageDirectory(
    root: Path,
    onFile: suspend (path: Path, bytes: Long) -> Unit,
): StorageDirectoryScan {
    val manager = NSFileManager.defaultManager
    var bytes = 0L
    var count = 0
    var failed = false
    var ignoredLinks = 0
    suspend fun visit(path: String) {
        currentCoroutineContext().ensureActive()
        val attributes = manager.attributesOfItemAtPath(path, null) ?: return
        val type = attributes[NSFileType] as? String
        if (type == NSFileTypeSymbolicLink) {
            ignoredLinks++
            return
        }
        if (type == NSFileTypeDirectory) {
            val children = manager.contentsOfDirectoryAtPath(path, null)?.filterIsInstance<String>()
            if (children == null) {
                failed = true
                return
            }
            for (child in children) visit("$path/$child")
        } else if (type == NSFileTypeRegular) {
            val size = (attributes[NSFileSize] as? NSNumber)?.longLongValue ?: 0L
            bytes += size
            count++
            onFile(Path(path), size)
        }
    }
    visit(root.toString())
    return StorageDirectoryScan(bytes, count, failed, ignoredLinks)
}

@OptIn(ExperimentalForeignApi::class)
internal actual suspend fun listStorageChildren(root: Path): List<Path>? {
    val manager = NSFileManager.defaultManager
    if (manager.attributesOfItemAtPath(root.toString(), null) == null) return emptyList()
    return manager.contentsOfDirectoryAtPath(root.toString(), null)?.filterIsInstance<String>()
        ?.map { Path("${root.toString()}/$it") }
}

@OptIn(ExperimentalForeignApi::class)
internal actual suspend fun deleteStorageTree(path: Path): Boolean {
    val manager = NSFileManager.defaultManager
    val attributes = manager.attributesOfItemAtPath(path.toString(), null) ?: return true
    if ((attributes[NSFileType] as? String) == NSFileTypeDirectory) {
        val children = manager.contentsOfDirectoryAtPath(path.toString(), null)?.filterIsInstance<String>() ?: return false
        for (child in children) {
            if (!deleteStorageTree(Path("${path.toString()}/$child"))) return false
        }
    }
    return manager.removeItemAtPath(path.toString(), null)
}
