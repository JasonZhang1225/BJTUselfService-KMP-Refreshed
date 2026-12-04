package team.bjtuss.bjtuselfservice.shared.cleanup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteAgentStore
import team.bjtuss.bjtuselfservice.shared.cache.CacheStorageAccount
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackRecoveryAccess
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackTaskManager
import team.bjtuss.bjtuselfservice.shared.media.MediaWorkDirectory

/** 只扫描 App 自己创建或管理的路径；用户导出目录从不传入布局。 */
internal data class StorageTemporaryRoot(val root: Path, val prefixes: Set<String>)

internal data class StoragePlaybackRoot(
    val accountScope: String?,
    val path: Path,
    val persistent: Boolean,
)

internal data class StoragePaths(
    val databaseFiles: List<Path> = emptyList(),
    val playbackRoots: List<StoragePlaybackRoot> = emptyList(),
    val temporaryRoots: List<StorageTemporaryRoot> = emptyList(),
    val widgetFiles: List<Path> = emptyList(),
)

internal data class StorageDirectoryScan(
    val bytes: Long,
    val fileCount: Int,
    val failed: Boolean,
    val ignoredSymbolicLinks: Int,
)

internal expect suspend fun scanStorageDirectory(
    root: Path,
    onFile: suspend (path: Path, bytes: Long) -> Unit = { _, _ -> },
): StorageDirectoryScan

internal expect suspend fun listStorageChildren(root: Path): List<Path>?

/** 只接受扫描布局生成的 App 自有路径；实现不跟随符号链接。 */
internal expect suspend fun deleteStorageTree(path: Path): Boolean

internal expect fun platformStoragePaths(currentAccountScope: String, knownAccountScopes: Set<String>): StoragePaths

enum class StorageCategory(val title: String) {
    CURRENT_ACCOUNT_DATABASE("当前账号缓存数据库"),
    ASSIGNMENT_DETAILS("作业详情与附件元数据"),
    OTHER_ACCOUNTS("其他账号"),
    PLAYBACK_WORK("回放工作目录与未完成分片"),
    SAVED_PLAYBACK("已保存的回放"),
    PREVIEWS_TEMP("预览与临时文件"),
    WIDGET("小组件快照与实时活动"),
    REMOTE_AGENT("远程 Agent 配置与设备绑定"),
}

data class StorageCategoryReport(
    val category: StorageCategory,
    val bytes: Long,
    val clearableBytes: Long,
    val itemCount: Int,
    val detail: String,
    val readOnly: Boolean,
    val failed: Boolean = false,
)

data class StorageScanResult(
    val scannedAtEpochMillis: Long,
    val categories: List<StorageCategoryReport>,
    val databaseFileBytes: Long,
    val livePlaybackTaskCount: Int,
) {
    val totalBytes: Long get() = categories.sumOf { it.bytes }
    val clearableBytes: Long get() = categories.sumOf { it.clearableBytes }
    val hasFailures: Boolean get() = categories.any { it.failed }
    val defaultCleanupCategories: Set<StorageCategory>
        get() = categories.filter { !it.readOnly && it.clearableBytes > 0L && it.category != StorageCategory.OTHER_ACCOUNTS }
            .map { it.category }.toSet()
}

data class StorageCleanupResult(
    val failedCategories: Set<StorageCategory>,
    val skippedLiveTaskCount: Int,
) {
    val succeeded: Boolean get() = failedCategories.isEmpty()
}

interface StorageMaintenance {
    suspend fun scan(onProgress: (Float) -> Unit = {}): StorageScanResult
    suspend fun clear(categories: Set<StorageCategory>): StorageCleanupResult
}

/** 数据库记录与文件系统分开统计；所有遍历都在 IO 线程并可取消。 */
internal class StorageMaintenanceService(
    private val cache: CacheStore,
    private val currentAccountScope: String,
    private val platform: CleanupPlatform = platformCleanup(),
    private val playbackRecovery: PlaybackRecoveryAccess? = null,
    private val playbackTaskManager: () -> PlaybackTaskManager? = { null },
    private val clearCurrentAccountCache: suspend () -> Boolean = {
        cache.clearAccountCache(currentAccountScope)
        true
    },
    private val pathsProvider: () -> StoragePaths = {
        val known = cache.accountScopes() + currentAccountScope + playbackRecovery?.knownAccountScopes().orEmpty()
        platformStoragePaths(currentAccountScope, known)
    },
    private val deleteTemporaryCandidate: suspend (Path) -> Boolean = ::deleteStorageTree,
    private val nowMillis: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
) : StorageMaintenance {
    private data class Size(
        var bytes: Long = 0L,
        var count: Int = 0,
        var failed: Boolean = false,
        var clearableBytes: Long = 0L,
    )

    override suspend fun scan(onProgress: (Float) -> Unit): StorageScanResult = withContext(Dispatchers.IO) {
        val paths = pathsProvider()
        val liveIds = livePlaybackTaskIds()
        val cacheSnapshot = runCatching { cache.storageSnapshot() }.getOrNull()
        val remoteConfig = runCatching { RemoteAgentStore(cache).loadConfig() }.getOrNull()
        val current = cacheSnapshot?.accounts.orEmpty()[currentAccountScope] ?: CacheStorageAccount(currentAccountScope, 0L, 0L, 0L)
        val otherAccounts = cacheSnapshot?.accounts.orEmpty()
            .filterKeys { it != currentAccountScope }
            .values
        val otherDatabaseBytes = otherAccounts.sumOf { it.bytes + it.assignmentDetailBytes }
        val otherDatabaseClearable = otherAccounts.sumOf { it.clearableBytes + it.assignmentDetailBytes }
        val otherDatabaseItems = otherAccounts.sumOf { if (it.bytes > 0L || it.assignmentDetailBytes > 0L) 1 else 0 }

        val playback = Size()
        val otherPlayback = Size()
        val temporary = Size()
        val widgets = Size()
        val database = Size()
        val steps = paths.databaseFiles.size + paths.playbackRoots.size + paths.temporaryRoots.size + paths.widgetFiles.size
        var completed = 0
        suspend fun step(block: suspend () -> Unit) {
            block()
            completed++
            onProgress(if (steps == 0) 1f else completed.toFloat() / steps)
        }
        if (steps == 0) onProgress(1f)

        for (file in paths.databaseFiles) step {
            val scanned = scanStorageDirectory(file)
            database.bytes += scanned.bytes
            database.count += scanned.fileCount
            database.failed = database.failed || scanned.failed
        }
        for (root in paths.playbackRoots) step {
            val scanned = scanStorageDirectory(root.path)
            val target = if (root.accountScope == null || root.accountScope == currentAccountScope) playback else otherPlayback
            target.bytes += scanned.bytes
            target.count += scanned.fileCount
            target.failed = target.failed || scanned.failed
            if (root.persistent && root.accountScope != null) target.clearableBytes += scanned.bytes
        }
        for (temporaryRoot in paths.temporaryRoots) step {
            val children = listStorageChildren(temporaryRoot.root)
            if (children == null) {
                temporary.failed = true
            } else if (temporaryRoot.prefixes.isEmpty()) {
                val scanned = scanStorageDirectory(temporaryRoot.root)
                temporary.bytes += scanned.bytes
                temporary.count += scanned.fileCount
                temporary.failed = temporary.failed || scanned.failed
            } else {
                for (child in children.filter { storageFileName(it) in temporaryRoot.prefixes || temporaryRoot.prefixes.any(storageFileName(it)::startsWith) }) {
                    val scanned = scanStorageDirectory(child)
                    temporary.bytes += scanned.bytes
                    temporary.count += scanned.fileCount
                    temporary.failed = temporary.failed || scanned.failed
                }
            }
        }
        for (file in paths.widgetFiles) step {
            val scanned = scanStorageDirectory(file)
            widgets.bytes += scanned.bytes
            widgets.count += scanned.fileCount
            widgets.failed = widgets.failed || scanned.failed
        }

        val reports = listOf(
            StorageCategoryReport(
                StorageCategory.CURRENT_ACCOUNT_DATABASE,
                current.bytes,
                current.clearableBytes,
                if (current.bytes > 0L) 1 else 0,
                "成绩、课表、考试和作业等可重新下载的数据；本地选择、完成标记与筛选会保留。",
                readOnly = false,
                failed = cacheSnapshot == null,
            ),
            StorageCategoryReport(
                StorageCategory.ASSIGNMENT_DETAILS,
                current.assignmentDetailBytes,
                current.assignmentDetailBytes,
                if (current.assignmentDetailBytes > 0L) 1 else 0,
                "数据库中的作业详情与附件元数据；不会删除已保存到所选位置的附件。",
                readOnly = false,
                failed = cacheSnapshot == null,
            ),
            StorageCategoryReport(
                StorageCategory.OTHER_ACCOUNTS,
                otherDatabaseBytes + otherPlayback.bytes,
                otherDatabaseClearable + otherPlayback.clearableBytes,
                otherDatabaseItems + otherPlayback.count,
                "其他账号的离线记录与可确认归属的回放工作目录；需要单独选择，导出文件不受影响。",
                readOnly = false,
                failed = cacheSnapshot == null || otherPlayback.failed,
            ),
            StorageCategoryReport(
                StorageCategory.PLAYBACK_WORK,
                playback.bytes,
                if (playback.failed) 0L else playback.clearableBytes,
                playback.count,
                if (liveIds.isNotEmpty()) "检测到 ${liveIds.size} 个运行中的回放任务，扫描与清理都会跳过。" else "当前账号的回放工作目录；运行中的任务会跳过。",
                readOnly = false,
                failed = playback.failed,
            ),
            StorageCategoryReport(
                StorageCategory.SAVED_PLAYBACK,
                0L,
                0L,
                0,
                "录像只保存到你选择的位置，不属于 App 数据；这里不扫描、不清理导出目录。",
                readOnly = true,
            ),
            StorageCategoryReport(
                StorageCategory.PREVIEWS_TEMP,
                temporary.bytes,
                if (temporary.failed) 0L else temporary.bytes,
                temporary.count,
                "附件预览和 App 创建的临时文件；不匹配 App 前缀的目录不会触碰。",
                readOnly = false,
                failed = temporary.failed,
            ),
            StorageCategoryReport(
                StorageCategory.WIDGET,
                widgets.bytes,
                if (widgets.failed) 0L else widgets.bytes,
                widgets.count,
                "清理小组件快照与实时活动缓存；下次账号同步后会自动重建。",
                readOnly = false,
                failed = widgets.failed,
            ),
            StorageCategoryReport(
                StorageCategory.REMOTE_AGENT,
                cacheSnapshot?.remoteAgentBytes ?: 0L,
                0L,
                cacheSnapshot?.remoteAgentEntries ?: 0,
                if (remoteConfig?.paired == true) "已配对；配置与设备绑定仅展示，清理会使当前设备掉线。" else "未配对；配置与设备绑定仅展示，不作为可清理项。",
                readOnly = true,
                failed = cacheSnapshot == null || remoteConfig == null,
            ),
        )
        StorageScanResult(nowMillis(), reports, database.bytes, liveIds.size)
    }

    override suspend fun clear(categories: Set<StorageCategory>): StorageCleanupResult = withContext(Dispatchers.IO) {
        val selected = categories.filter { it != StorageCategory.SAVED_PLAYBACK && it != StorageCategory.REMOTE_AGENT }.toSet()
        val paths = pathsProvider()
        val liveIds = livePlaybackTaskIds()
        val failed = mutableSetOf<StorageCategory>()

        if (StorageCategory.CURRENT_ACCOUNT_DATABASE in selected) {
            if (!attempt { clearCurrentAccountCache() }) failed += StorageCategory.CURRENT_ACCOUNT_DATABASE
        }
        if (StorageCategory.ASSIGNMENT_DETAILS in selected && StorageCategory.CURRENT_ACCOUNT_DATABASE !in selected) {
            if (!attempt { cache.clearAssignmentDetailCache(currentAccountScope) }) failed += StorageCategory.ASSIGNMENT_DETAILS
        }
        if (StorageCategory.OTHER_ACCOUNTS in selected) {
            val otherScopes = runCatching { cache.accountScopes() - currentAccountScope }.getOrDefault(emptySet())
            val playbackScopes = paths.playbackRoots.mapNotNull { it.accountScope }.toSet() - currentAccountScope
            var ok = true
            for (scope in otherScopes) {
                if (!attempt { cache.clearAccountData(scope) }) ok = false
            }
            for (root in paths.playbackRoots) {
                val scope = root.accountScope ?: continue
                if (scope == currentAccountScope || scope !in playbackScopes || !root.persistent) continue
                val recovery = playbackRecovery ?: continue
                if (!attempt {
                    clearStoredPlaybackData(recovery.storeFor(scope), recovery::restoreDestination, liveIds)
                }) ok = false
            }
            if (!ok) failed += StorageCategory.OTHER_ACCOUNTS
        }
        if (StorageCategory.PLAYBACK_WORK in selected) {
            var ok = true
            for (root in paths.playbackRoots) {
                if (root.accountScope != currentAccountScope || !root.persistent) continue
                val recovery = playbackRecovery ?: continue
                if (!attempt {
                    clearStoredPlaybackData(recovery.storeFor(currentAccountScope), recovery::restoreDestination, liveIds)
                }) ok = false
            }
            if (!ok) failed += StorageCategory.PLAYBACK_WORK
        }
        if (StorageCategory.PREVIEWS_TEMP in selected) {
            var ok = true
            for (temporaryRoot in paths.temporaryRoots) {
                val children = runCatching { listStorageChildren(temporaryRoot.root) }.getOrNull()
                if (children == null) {
                    ok = false
                    continue
                }
                val candidates = if (temporaryRoot.prefixes.isEmpty()) listOf(temporaryRoot.root) else children.filter { child ->
                    val name = storageFileName(child)
                    name in temporaryRoot.prefixes || temporaryRoot.prefixes.any(name::startsWith)
                }
                for (candidate in candidates) {
                    if (!attempt { deleteTemporaryCandidate(candidate) }) ok = false
                }
            }
            if (!ok) failed += StorageCategory.PREVIEWS_TEMP
        }
        if (StorageCategory.WIDGET in selected && !attempt { platform.clearPresentation(false) }) {
            failed += StorageCategory.WIDGET
        }
        StorageCleanupResult(failed, liveIds.size)
    }

    private suspend fun attempt(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private suspend fun livePlaybackTaskIds(): Set<String> =
        MediaWorkDirectory.liveTaskIds() + playbackTaskManager()?.tasks?.value.orEmpty().filter { it.isActive }.map { it.id }.toSet()
}

private fun storageFileName(path: Path): String = path.toString().replace('\\', '/').substringAfterLast('/')
