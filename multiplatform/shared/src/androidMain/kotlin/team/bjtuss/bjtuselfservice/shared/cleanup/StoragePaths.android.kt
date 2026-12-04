package team.bjtuss.bjtuselfservice.shared.cleanup

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.io.files.Path
import team.bjtuss.bjtuselfservice.shared.feature.widget.androidCourseWidgetSnapshotFile
import team.bjtuss.bjtuselfservice.shared.feature.widget.androidWidgetCleanupContext

internal actual fun platformStoragePaths(currentAccountScope: String, knownAccountScopes: Set<String>): StoragePaths {
    val context = androidWidgetCleanupContext() ?: return StoragePaths()
    val database = context.getDatabasePath("bjtuselfservice_cache.db")
    val playback = mutableListOf<StoragePlaybackRoot>()
    val root = File(context.filesDir, "playback-tasks")
    val known = knownAccountScopes.associateBy(::storageOwnerDigest)
    root.listFiles()?.filter { it.isDirectory && !Files.isSymbolicLink(it.toPath()) }?.forEach { directory ->
        playback += StoragePlaybackRoot(known[directory.name], Path(directory.absolutePath), persistent = true)
    }
    return StoragePaths(
        databaseFiles = listOf(database, File("${database.absolutePath}-wal"), File("${database.absolutePath}-shm"))
            .map { Path(it.absolutePath) },
        playbackRoots = playback,
        temporaryRoots = listOf(StorageTemporaryRoot(Path(File(context.cacheDir, "previews").absolutePath), emptySet())),
        widgetFiles = listOf(Path(androidCourseWidgetSnapshotFile(context).absolutePath)),
    )
}

private fun storageOwnerDigest(scope: String): String =
    MessageDigest.getInstance("SHA-256").digest(scope.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
