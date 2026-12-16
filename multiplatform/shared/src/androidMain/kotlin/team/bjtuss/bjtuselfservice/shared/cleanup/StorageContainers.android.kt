package team.bjtuss.bjtuselfservice.shared.cleanup

import android.content.Context
import android.os.Process
import android.os.storage.StorageManager
import android.app.usage.StorageStatsManager
import kotlinx.io.files.Path
import team.bjtuss.bjtuselfservice.shared.feature.widget.androidWidgetCleanupContext

/**
 * Android 先用系统存储统计（与「设置 → 应用 → 存储」同源），拿不到就回退到文件遍历。
 *
 * `StorageStatsManager` 的文档要求 `PACKAGE_USAGE_STATS`，但查询自身包在很多系统上可以直接成功。
 * **本 App 不申请该权限**（会引导用户开启「使用情况访问」），一旦抛 `SecurityException` 或其他
 * 异常就退回 `sourceDir` / `dataDir` / `cacheDir` 遍历，并在界面上标注「估算」。
 */
internal actual suspend fun measureStorageContainers(): StorageContainers {
    val context = androidWidgetCleanupContext() ?: return StorageContainers()
    val info = context.applicationInfo
    val appRoot = info.sourceDir?.let { listOf(Path(it)) }.orEmpty()
    val dataRoot = listOf(Path(info.dataDir))
    val cacheRoot = listOf(Path(context.cacheDir.absolutePath))
    val stats = runCatching { querySelfStats(context) }.getOrNull()
    return if (stats != null) {
        StorageContainers(
            appRoots = appRoot,
            dataRoots = dataRoot,
            cacheRoots = cacheRoot,
            appBytes = stats.appBytes,
            // getDataBytes 含缓存，按段互斥要求扣除；getCacheBytes 是它的子集。
            dataBytes = (stats.dataBytes - stats.cacheBytes).coerceAtLeast(0L),
            cacheBytes = stats.cacheBytes,
            systemTotalBytes = stats.appBytes + stats.dataBytes,
            source = StorageMeasureSource.ANDROID_STORAGE_STATS,
            estimated = false,
        )
    } else {
        StorageContainers(
            appRoots = appRoot,
            dataRoots = dataRoot,
            cacheRoots = cacheRoot,
            source = StorageMeasureSource.FILE_MEASURED,
            estimated = true,
        )
    }
}

private class SelfStorageStats(val appBytes: Long, val dataBytes: Long, val cacheBytes: Long)

private fun querySelfStats(context: Context): SelfStorageStats? {
    val manager = context.getSystemService(StorageStatsManager::class.java) ?: return null
    val stats = manager.queryStatsForUid(StorageManager.UUID_DEFAULT, Process.myUid())
    return SelfStorageStats(
        appBytes = stats.appBytes,
        dataBytes = stats.dataBytes,
        cacheBytes = stats.cacheBytes,
    )
}
