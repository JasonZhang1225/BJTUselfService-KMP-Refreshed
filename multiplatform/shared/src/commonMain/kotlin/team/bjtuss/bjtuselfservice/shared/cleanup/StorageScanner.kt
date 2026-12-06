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

/** 本页数字的来源：系统存储统计、文件遍历实测，或两者都拿不到。 */
enum class StorageMeasureSource(val title: String) {
    ANDROID_STORAGE_STATS("Android 存储统计"),
    FILE_MEASURED("文件遍历实测"),
    NONE("无对照"),
}

/**
 * 应用本体、数据、缓存的容器根目录，以及（Android）系统存储统计给出的同一批数字。
 *
 * [appBytes]/[dataBytes]/[cacheBytes] 三段互斥：`dataBytes` 已扣除缓存，三者相加即可与
 * 系统显示的总占用对齐；为 null 表示该平台只能逐目录遍历。
 */
internal data class StorageContainers(
    val appRoots: List<Path> = emptyList(),
    val dataRoots: List<Path> = emptyList(),
    val cacheRoots: List<Path> = emptyList(),
    val appBytes: Long? = null,
    val dataBytes: Long? = null,
    val cacheBytes: Long? = null,
    val systemTotalBytes: Long? = null,
    val source: StorageMeasureSource = StorageMeasureSource.NONE,
    val estimated: Boolean = false,
)

/** 平台侧量一次容器：Android 用 `StorageStatsManager`，其余平台返回可遍历的根目录。 */
internal expect suspend fun measureStorageContainers(): StorageContainers

enum class StorageSection(val title: String) {
    APP("应用本体"),
    DATA("数据"),
    CACHE("缓存"),
}

/**
 * 互斥、可加总的分类：同一份字节只会落在一个分类里。
 *
 * 数据库文件与离线记录合成 [DATABASE_AND_RECORDS]（按 db/WAL/SHM 实测，记录内容不另外加总）；
 * [OTHER_ACCOUNTS] 的离线记录从该文件里按账号切出来单列，避免同一字节被计两次。
 */
enum class StorageCategory(val title: String, val section: StorageSection) {
    APP_BUNDLE("应用本体", StorageSection.APP),
    DATABASE_AND_RECORDS("数据库与离线记录", StorageSection.DATA),
    OTHER_ACCOUNTS("其他账号", StorageSection.DATA),
    PLAYBACK_WORK("回放工作目录与未完成分片", StorageSection.DATA),
    SAVED_PLAYBACK("已保存的回放", StorageSection.DATA),
    WIDGET("小组件快照与实时活动", StorageSection.DATA),
    REMOTE_AGENT("远程 Agent 配置与设备绑定", StorageSection.DATA),
    PREVIEWS_TEMP("预览与临时文件", StorageSection.CACHE),
    SYSTEM_CACHE("系统缓存与网页缓存", StorageSection.CACHE),
    OTHER_APP_DATA("其他应用数据", StorageSection.DATA),
    ;

    /** 只读分类：只能查看，不进入默认选择，也不进入任何清理集合。 */
    val readOnlyCategory: Boolean
        get() = this == APP_BUNDLE || this == SAVED_PLAYBACK || this == REMOTE_AGENT ||
            this == SYSTEM_CACHE || this == OTHER_APP_DATA
}

data class StorageCategoryReport(
    val category: StorageCategory,
    val bytes: Long,
    val clearableBytes: Long,
    val itemCount: Int,
    val detail: String,
    val readOnly: Boolean,
    val failed: Boolean = false,
    /** 归属到哪一段合计；默认取分类自身的段，保留默认值以便旧构造继续编译。 */
    val section: StorageSection = category.section,
    /** 是否真的量到了字节；false 表示平台不给权限或路径不存在。 */
    val measured: Boolean = true,
)

data class StorageScanResult(
    val scannedAtEpochMillis: Long,
    val categories: List<StorageCategoryReport>,
    val databaseFileBytes: Long,
    val livePlaybackTaskCount: Int,
    val appBytes: Long = 0L,
    val dataBytes: Long = 0L,
    val cacheBytes: Long = 0L,
    /** 平台侧量到的容器总量，用来算「未归类」；0 表示量不到。 */
    val measuredContainerBytes: Long = 0L,
    val systemTotalBytes: Long? = null,
    val systemSource: StorageMeasureSource = StorageMeasureSource.NONE,
    /** 数字来自文件遍历估算（Android 未取得系统存储统计时为 true）。 */
    val estimated: Boolean = false,
) {
    /** 三段之和，且恒等于各分类之和。 */
    val totalBytes: Long get() = appBytes + dataBytes + cacheBytes
    val clearableBytes: Long get() = categories.sumOf { it.clearableBytes }
    val hasFailures: Boolean get() = categories.any { it.failed }
    /** 容器里量到、但没有归入任何分类的字节；失败或口径重叠时按 0 处理。 */
    val unaccountedBytes: Long get() = (measuredContainerBytes - totalBytes).coerceAtLeast(0L)
    /** 系统显示与本页合计的差值；没有系统数字时为 null。 */
    val systemDifferenceBytes: Long? get() = systemTotalBytes?.let { it - totalBytes }
    val defaultCleanupCategories: Set<StorageCategory>
        get() = categories
            .filter { !it.readOnly && !it.category.readOnlyCategory && it.clearableBytes > 0L && it.category != StorageCategory.OTHER_ACCOUNTS }
            .map { it.category }.toSet()

    fun bytesIn(section: StorageSection): Long = categories.filter { it.section == section }.sumOf { it.bytes }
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
    private val containersProvider: suspend () -> StorageContainers = {
        runCatching { measureStorageContainers() }.getOrNull() ?: StorageContainers()
    },
    private val deleteTemporaryCandidate: suspend (Path) -> Boolean = ::deleteStorageTree,
    private val nowMillis: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
) : StorageMaintenance {
    private class Size(
        var bytes: Long = 0L,
        var count: Int = 0,
        var failed: Boolean = false,
        var clearableBytes: Long = 0L,
    ) {
        fun add(scan: StorageDirectoryScan) {
            bytes += scan.bytes
            count += scan.fileCount
            failed = failed || scan.failed
        }
    }

    override suspend fun scan(onProgress: (Float) -> Unit): StorageScanResult = withContext(Dispatchers.IO) {
        val paths = pathsProvider()
        val containers = containersProvider()
        val systemMode = containers.appBytes != null && containers.dataBytes != null && containers.cacheBytes != null
        val liveIds = livePlaybackTaskIds()
        val cacheSnapshot = runCatching { cache.storageSnapshot() }.getOrNull()
        val remoteConfig = runCatching { RemoteAgentStore(cache).loadConfig() }.getOrNull()
        val recordCount = runCatching { cache.rowCount() }.getOrNull()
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
        // 已量到的目录树（路径 -> 字节），用来把容器总量切成互斥的分类。
        val dataTrees = mutableListOf<Pair<Path, Long>>()
        val temporaryTrees = mutableListOf<Pair<Path, Long>>()
        val treeApp = Size()
        val treeData = Size()
        val treeCache = Size()
        val cacheTrees = mutableListOf<Pair<Path, Long>>()

        val containerSteps = if (systemMode) 0 else {
            containers.appRoots.size + containers.dataRoots.size + containers.cacheRoots.size
        }
        val steps = containerSteps + paths.databaseFiles.size + paths.playbackRoots.size +
            paths.temporaryRoots.size + paths.widgetFiles.size
        var completed = 0
        suspend fun step(block: suspend () -> Unit) {
            block()
            completed++
            onProgress(if (steps == 0) 1f else completed.toFloat() / steps)
        }
        if (steps == 0) onProgress(1f)

        // 先量三段容器（应用本体 / 数据 / 缓存），再逐类量细节。
        if (!systemMode) {
            for (root in containers.appRoots) step { treeApp.add(scanStorageDirectory(root)) }
            for (root in containers.dataRoots) step { treeData.add(scanStorageDirectory(root)) }
            for (root in containers.cacheRoots) step {
                val scanned = scanStorageDirectory(root)
                treeCache.add(scanned)
                cacheTrees += root to scanned.bytes
            }
        }

        for (file in paths.databaseFiles) step {
            val scanned = scanStorageDirectory(file)
            database.add(scanned)
            dataTrees += file to scanned.bytes
        }
        for (root in paths.playbackRoots) step {
            val scanned = scanStorageDirectory(root.path)
            val target = if (root.accountScope == null || root.accountScope == currentAccountScope) playback else otherPlayback
            target.add(scanned)
            if (root.persistent && root.accountScope != null) target.clearableBytes += scanned.bytes
            dataTrees += root.path to scanned.bytes
        }
        for (temporaryRoot in paths.temporaryRoots) step {
            val children = listStorageChildren(temporaryRoot.root)
            if (children == null) {
                temporary.failed = true
            } else if (temporaryRoot.prefixes.isEmpty()) {
                val scanned = scanStorageDirectory(temporaryRoot.root)
                temporary.add(scanned)
                temporaryTrees += temporaryRoot.root to scanned.bytes
            } else {
                for (child in children.filter { storageFileName(it) in temporaryRoot.prefixes || temporaryRoot.prefixes.any(storageFileName(it)::startsWith) }) {
                    val scanned = scanStorageDirectory(child)
                    temporary.add(scanned)
                    temporaryTrees += child to scanned.bytes
                }
            }
        }
        for (file in paths.widgetFiles) step {
            val scanned = scanStorageDirectory(file)
            widgets.add(scanned)
            dataTrees += file to scanned.bytes
        }

        // 容器总量切成互斥三段：数据段扣除落在其中的缓存目录与预览子树，
        // 缓存段扣除已单列的预览；剩下的才是「其他应用数据 / 系统缓存」。
        val appBytes = containers.appBytes ?: treeApp.bytes
        val dataExclusive = containers.dataBytes
            ?: (treeData.bytes - overlappingBytes(containers.dataRoots, cacheTrees)).coerceAtLeast(0)
        val cacheBase = containers.cacheBytes ?: treeCache.bytes
        val knownDataInData = overlappingBytes(containers.dataRoots, dataTrees)
        val previewInCache = if (systemMode) temporary.bytes else overlappingBytes(containers.cacheRoots, temporaryTrees)
        val previewInData = if (systemMode) 0L else overlappingBytes(containers.dataRoots, temporaryTrees)
        val otherAppDataBytes = (dataExclusive - knownDataInData - previewInData).coerceAtLeast(0)
        val systemCacheBytes = (cacheBase - previewInCache).coerceAtLeast(0)
        val measuredContainerBytes = containers.systemTotalBytes
            ?: (treeApp.bytes + treeData.bytes + treeCache.bytes).takeIf { it > 0L } ?: 0L

        val appMeasured = appBytes > 0L
        val dataMeasured = systemMode || containers.dataRoots.isNotEmpty()
        val cacheMeasured = systemMode || containers.cacheRoots.isNotEmpty()
        val clearableDatabase = minOf(database.bytes, current.clearableBytes + current.assignmentDetailBytes)
        // 同一个数据库文件按账号切分：其他账号的记录先单列，剩下的归当前账号这一类。
        val otherRecordsBytes = minOf(otherDatabaseBytes, database.bytes)
        val databaseBytes = (database.bytes - otherRecordsBytes).coerceAtLeast(0L)
        val otherAccountsBytes = otherRecordsBytes + otherPlayback.bytes
        // 三段必须等于各分类之和：容器里量不到的目录（App Group 小组件等）也计入数据段。
        val dataBytes = databaseBytes + otherAccountsBytes + playback.bytes + widgets.bytes + otherAppDataBytes
        val cacheBytes = temporary.bytes + systemCacheBytes

        val reports = listOf(
            StorageCategoryReport(
                StorageCategory.APP_BUNDLE,
                appBytes,
                0L,
                0,
                if (appMeasured) "应用安装包本体（含资源与签名），随安装包更新，不能在这里清理。"
                else "未识别应用安装位置，无法实测应用本体大小；系统对照见页面顶部。",
                readOnly = true,
                measured = appMeasured,
            ),
            StorageCategoryReport(
                StorageCategory.DATABASE_AND_RECORDS,
                databaseBytes,
                clearableDatabase,
                database.count,
                buildString {
                    append("成绩、课表、考试、作业等离线记录；按数据库文件（含 WAL/SHM）实测")
                    append("（共 ${recordCount ?: 0} 条记录），记录内容不再另外加总。")
                    if (otherRecordsBytes > 0L) append("其他账号的记录已切到「其他账号」单列。")
                    append("清理通过应用内事务完成，不会直接删除数据库文件。")
                },
                readOnly = false,
                failed = cacheSnapshot == null,
                measured = database.count > 0,
            ),
            StorageCategoryReport(
                StorageCategory.OTHER_ACCOUNTS,
                otherAccountsBytes,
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
                0L,
                0L,
                cacheSnapshot?.remoteAgentEntries ?: 0,
                if (remoteConfig?.paired == true) "已配对；配置与设备绑定存在同一个数据库文件里，不重复计字节；清理会使当前设备掉线。" else "未配对；配置与设备绑定存在同一个数据库文件里，仅展示。",
                readOnly = true,
                failed = cacheSnapshot == null || remoteConfig == null,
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
                StorageCategory.SYSTEM_CACHE,
                systemCacheBytes,
                0L,
                0,
                "系统缓存、网页（WebView）缓存与日志等；交给系统回收，本页不清理。",
                readOnly = true,
                measured = cacheMeasured,
            ),
            StorageCategoryReport(
                StorageCategory.OTHER_APP_DATA,
                otherAppDataBytes,
                0L,
                0,
                "容器里已量到但未归入上面分类的字节，含 WebView、共享库数据等；只读展示。",
                readOnly = true,
                measured = dataMeasured,
            ),
        )
        StorageScanResult(
            scannedAtEpochMillis = nowMillis(),
            categories = reports,
            databaseFileBytes = database.bytes,
            livePlaybackTaskCount = liveIds.size,
            appBytes = appBytes,
            dataBytes = dataBytes,
            cacheBytes = cacheBytes,
            measuredContainerBytes = measuredContainerBytes,
            systemTotalBytes = containers.systemTotalBytes,
            systemSource = containers.source,
            estimated = containers.estimated,
        )
    }

    override suspend fun clear(categories: Set<StorageCategory>): StorageCleanupResult = withContext(Dispatchers.IO) {
        val selected = categories.filterNot { it.readOnlyCategory }.toSet()
        val paths = pathsProvider()
        val liveIds = livePlaybackTaskIds()
        val failed = mutableSetOf<StorageCategory>()

        if (StorageCategory.DATABASE_AND_RECORDS in selected) {
            if (!attempt { clearCurrentAccountCache() }) failed += StorageCategory.DATABASE_AND_RECORDS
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

/** 路径包含判断：只在同一平台路径字符串上比较，不解析符号链接（扫描本身也不跟随）。 */
private fun storagePathContains(root: Path, child: Path): Boolean {
    val rootText = root.toString().replace('\\', '/').trimEnd('/')
    val childText = child.toString().replace('\\', '/').trimEnd('/')
    return childText == rootText || childText.startsWith("$rootText/")
}

private fun overlappingBytes(roots: List<Path>, measured: List<Pair<Path, Long>>): Long =
    if (roots.isEmpty()) 0L else measured.filter { (path, _) -> roots.any { storagePathContains(it, path) } }.sumOf { it.second }
