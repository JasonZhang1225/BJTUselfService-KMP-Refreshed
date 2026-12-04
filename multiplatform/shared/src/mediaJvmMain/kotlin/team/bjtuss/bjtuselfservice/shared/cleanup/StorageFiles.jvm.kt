package team.bjtuss.bjtuselfservice.shared.cleanup

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path as JavaPath
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.io.files.Path
import team.bjtuss.bjtuselfservice.shared.media.deleteWorkTree

internal actual suspend fun scanStorageDirectory(
    root: Path,
    onFile: suspend (path: Path, bytes: Long) -> Unit,
): StorageDirectoryScan = scanStorageDirectoryJvm(root, onFile)

internal suspend fun scanStorageDirectoryJvm(
    root: Path,
    onFile: suspend (path: Path, bytes: Long) -> Unit,
): StorageDirectoryScan {
    var bytes = 0L
    var count = 0
    var failed = false
    var ignoredLinks = 0
    suspend fun visit(javaPath: JavaPath) {
        currentCoroutineContext().ensureActive()
        val attributes = try {
            Files.readAttributes(javaPath, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (_: NoSuchFileException) {
            return
        } catch (_: Exception) {
            failed = true
            return
        }
        if (attributes.isSymbolicLink || attributes.isOther) {
            ignoredLinks++
            return
        }
        if (attributes.isDirectory) {
            val children = try {
                Files.newDirectoryStream(javaPath).use { stream -> stream.toList() }
            } catch (_: Exception) {
                failed = true
                return
            }
            for (child in children) visit(child)
        } else if (attributes.isRegularFile) {
            bytes += attributes.size()
            count++
            onFile(Path(javaPath.toString()), attributes.size())
        }
    }
    visit(Paths.get(root.toString()))
    return StorageDirectoryScan(bytes, count, failed, ignoredLinks)
}

internal actual suspend fun listStorageChildren(root: Path): List<Path>? = listStorageChildrenJvm(root)

internal suspend fun listStorageChildrenJvm(root: Path): List<Path>? = try {
    val path = Paths.get(root.toString())
    if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) emptyList()
    else Files.newDirectoryStream(path).use { stream -> stream.map { Path(it.toString()) }.toList() }
} catch (_: Exception) {
    null
}

internal actual suspend fun deleteStorageTree(path: Path): Boolean =
    runCatching { deleteWorkTree(path) }.isSuccess
