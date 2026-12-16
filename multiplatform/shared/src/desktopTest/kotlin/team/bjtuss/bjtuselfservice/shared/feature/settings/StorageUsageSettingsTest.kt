package team.bjtuss.bjtuselfservice.shared.feature.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageCategory
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageCategoryReport
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageMeasureSource
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageScanResult

/** 空间占用页的纯逻辑：1000 进位格式化、系统对照文案、只读分类说明。 */
class StorageUsageSettingsTest {
    @Test
    fun storageBytesUseDecimalUnitsWithOneDecimal() {
        assertEquals("0 B", formatStorageBytes(0L))
        assertEquals("999 B", formatStorageBytes(999L))
        // 1000 进位与系统「应用存储」显示一致，不再按 1024。
        assertEquals("1.0 KB", formatStorageBytes(1000L))
        assertEquals("1.5 KB", formatStorageBytes(1500L))
        assertEquals("54.4 MB", formatStorageBytes(54_400_000L))
        assertEquals("1.2 MB", formatStorageBytes(1_200_000L))
        // 四舍五入到 1000.0 之前先升单位，避免「1000.0 KB」。
        assertEquals("1.0 MB", formatStorageBytes(999_999L))
        assertEquals("1.0 GB", formatStorageBytes(999_999_999L))
    }

    @Test
    fun systemComparisonTextComesFromMeasuredSource() {
        val statBased = result(
            systemTotalBytes = 54_400_000L,
            source = StorageMeasureSource.ANDROID_STORAGE_STATS,
        )
        assertTrue("系统显示 54.4 MB" in systemUsageSummary(statBased))
        assertTrue(StorageMeasureSource.ANDROID_STORAGE_STATS.title in systemUsageSummary(statBased))
        assertEquals(54_400_000L - statBased.totalBytes, statBased.systemDifferenceBytes)

        val estimated = result(source = StorageMeasureSource.FILE_MEASURED, estimated = true)
        assertTrue("估算" in systemUsageSummary(estimated))

        val noReference = result(source = StorageMeasureSource.FILE_MEASURED)
        assertTrue("没有可读取的系统对照" in systemUsageSummary(noReference))
        assertEquals(null, noReference.systemDifferenceBytes)
    }

    @Test
    fun readOnlyRowsSayWhyTheyCannotBeCleared() {
        val systemCache = StorageCategoryReport(
            category = StorageCategory.SYSTEM_CACHE,
            bytes = 1000L,
            clearableBytes = 0L,
            itemCount = 0,
            detail = "系统缓存。",
            readOnly = true,
        )
        assertTrue("只读" in storageCategorySummary(systemCache))
        assertTrue("由系统管理" in storageCategorySummary(systemCache))

        val database = StorageCategoryReport(
            category = StorageCategory.DATABASE_AND_RECORDS,
            bytes = 4000L,
            clearableBytes = 1000L,
            itemCount = 3,
            detail = "数据库与离线记录。",
            readOnly = false,
        )
        val summary = storageCategorySummary(database)
        assertTrue("3 项" in summary)
        assertTrue("可清理 1.0 KB" in summary)

        val failed = database.copy(failed = true)
        assertTrue("读取失败" in storageCategorySummary(failed))
    }

    private fun result(
        systemTotalBytes: Long? = null,
        source: StorageMeasureSource = StorageMeasureSource.NONE,
        estimated: Boolean = false,
    ) = StorageScanResult(
        scannedAtEpochMillis = 1_700_000_000_000L,
        categories = emptyList(),
        databaseFileBytes = 0L,
        livePlaybackTaskCount = 0,
        appBytes = 12_000_000L,
        dataBytes = 20_000_000L,
        cacheBytes = 4_000_000L,
        measuredContainerBytes = 36_000_000L,
        systemTotalBytes = systemTotalBytes,
        systemSource = source,
        estimated = estimated,
    )
}
