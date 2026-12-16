package team.bjtuss.bjtuselfservice.shared.cleanup

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.io.files.Path
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUserDomainMask
import team.bjtuss.bjtuselfservice.shared.feature.widget.iosCourseWidgetSnapshotPath

@OptIn(ExperimentalForeignApi::class)
internal actual fun platformStoragePaths(currentAccountScope: String, knownAccountScopes: Set<String>): StoragePaths {
    val manager = NSFileManager.defaultManager
    val support = manager.URLForDirectory(
        directory = NSApplicationSupportDirectory,
        inDomain = NSUserDomainMask,
        appropriateForURL = null,
        create = false,
        error = null,
    )?.path
    val databases = support?.let {
        listOf("$it/databases/bjtuselfservice_cache.db", "$it/bjtuselfservice_cache.db")
    }.orEmpty()
    val temporary = Path(NSTemporaryDirectory().trimEnd('/'))
    val playback = Path(temporary, "bjtu-playback-tasks")
    return StoragePaths(
        databaseFiles = databases.flatMap { listOf(it, "$it-wal", "$it-shm") }.map(::Path),
        playbackRoots = if (manager.attributesOfItemAtPath(playback.toString(), null) != null) {
            listOf(StoragePlaybackRoot(null, playback, persistent = false))
        } else emptyList(),
        temporaryRoots = listOf(
            StorageTemporaryRoot(temporary, setOf("bjtu-preview-", "bjtu-homework-")),
        ),
        widgetFiles = listOfNotNull(iosCourseWidgetSnapshotPath()?.let(::Path)),
    )
}
