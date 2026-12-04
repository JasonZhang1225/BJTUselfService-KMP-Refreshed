package team.bjtuss.bjtuselfservice.shared.cleanup

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemTemporaryDirectory

internal actual fun platformStoragePaths(currentAccountScope: String, knownAccountScopes: Set<String>): StoragePaths {
    val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
    val support = if (windows) {
        File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "BJTUselfServiceKMP")
    } else {
        File(System.getProperty("user.home"), "Library/Application Support/BJTUselfServiceKMP")
    }
    val database = File(support, "bjtuselfservice_cache.db")
    val playback = mutableListOf<StoragePlaybackRoot>()
    if (windows) {
        val root = File(support, "playback-tasks")
        val known = knownAccountScopes.associateBy(::storageOwnerDigest)
        root.listFiles()?.filter { it.isDirectory && !Files.isSymbolicLink(it.toPath()) }?.forEach { directory ->
            playback += StoragePlaybackRoot(known[directory.name], Path(directory.absolutePath), persistent = true)
        }
    } else {
        val root = File(SystemTemporaryDirectory.toString(), "bjtu-playback-tasks")
        if (root.exists()) playback += StoragePlaybackRoot(null, Path(root.absolutePath), persistent = false)
    }
    return StoragePaths(
        databaseFiles = listOf(database, File("${database.absolutePath}-wal"), File("${database.absolutePath}-shm"))
            .map { Path(it.absolutePath) },
        playbackRoots = playback,
        temporaryRoots = listOf(
            StorageTemporaryRoot(
                Path(File(System.getProperty("java.io.tmpdir")).absolutePath),
                setOf("bjtu-preview-", "bjtu-frame-", "BJTUselfService-preview"),
            ),
        ),
    )
}

internal fun storageOwnerDigest(scope: String): String =
    MessageDigest.getInstance("SHA-256").digest(scope.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
