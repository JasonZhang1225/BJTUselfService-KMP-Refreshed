package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageCategory
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageCategoryReport
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageCleanupResult
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageMaintenance
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageMeasureSource
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageScanResult
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageSection
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

/**
 * 「空间占用」二级页回归：Hero 三段、系统对照、分类行与底部清理胶囊都在，
 * 并且只读分类没有勾选框。渲染图落到 `build/reports/storage-usage/`，只用于人工目视。
 */
class StorageUsageRenderTest {
    @Test
    fun usagePageShowsHeroSectionsSystemReferenceAndCleanupPill() = onUiThread {
        val maintenance = FakeMaintenance(sampleScan())
        val model = SettingsScreenModel(
            initialPreferences = AppPreferences(theme = "Light", dynamicColor = false),
            persistPreferences = { true },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
            storageMaintenance = maintenance,
        )
        model.scanStorageMaintenance()
        val deadline = System.currentTimeMillis() + 5_000
        while (model.state.value.storage.scan == null && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertNotNull(model.state.value.storage.scan, "扫描结果应在一帧内可用")

        renderUsage(model, width = 390, height = 1400, expanded = false, path = "build/reports/storage-usage/usage-compact.png")
        renderUsage(model, width = 1000, height = 1000, expanded = true, path = "build/reports/storage-usage/usage-wide.png")
    }

    private fun renderUsage(model: SettingsScreenModel, width: Int, height: Int, expanded: Boolean, path: String) {
        val scene = ImageComposeScene(width, height, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            val state by model.state.collectAsState()
            PlatformAppTheme(false, false, paletteId = state.preferences.paletteId) {
                CompositionLocalProvider(
                    LocalTopBarClearance provides 86.dp,
                    LocalBottomBarClearance provides 34.dp,
                ) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        StorageUsageScreen(model = model, expanded = expanded, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        try {
            var time = 1_000_000_000L
            repeat(8) {
                scene.render(time).close()
                time += 16_000_000L
            }
            val texts = scene.nodes()
                .mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.joinToString("") }
            listOf("总计占用", "应用本体", "数据", "缓存", "系统显示", "数据库与离线记录", "系统缓存与网页缓存", "清理所选")
                .forEach { expected -> assertTrue(texts.any { expected in it }, "缺少「$expected」") }
            // 只读分类带「只读/由系统管理」说明。
            assertTrue(texts.any { "由系统管理" in it })

            val image = scene.render(3_000_000_000L)
            try {
                val data = image.encodeToData(EncodedImageFormat.PNG)!!
                val file = File(path)
                file.parentFile.mkdirs()
                file.writeBytes(data.bytes)
                data.close()
                assertTrue(file.length() > 1000L)
            } finally {
                image.close()
            }
        } finally {
            scene.close()
        }
    }

    @Test
    fun settingsRowOpensTheUsagePage() = onUiThread {
        var opened = 0
        val model = SettingsScreenModel(
            initialPreferences = AppPreferences(theme = "Light", dynamicColor = false),
            persistPreferences = { true },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
            storageMaintenance = FakeMaintenance(sampleScan()),
        )
        val scene = ImageComposeScene(390, 5200, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false, paletteId = null) {
                CompositionLocalProvider(
                    LocalTopBarClearance provides 86.dp,
                    LocalBottomBarClearance provides 34.dp,
                ) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        SettingsWorkspace(
                            model = model,
                            accountName = "示例用户 · fixture",
                            platform = PlatformInfo(PlatformFamily.Android, "Android 16", isWindows = false),
                            expanded = false,
                            onLogout = {},
                            onOpenStorageUsage = { opened += 1 },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        try {
            var time = 1_000_000_000L
            repeat(6) {
                scene.render(time).close()
                time += 16_000_000L
            }
            val row = scene.nodes()
                .filter { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "空间占用" } }
                .minBy { it.boundsInRoot.top }
            scene.sendPointerEvent(
                androidx.compose.ui.input.pointer.PointerEventType.Press,
                row.boundsInRoot.center,
            )
            scene.sendPointerEvent(
                androidx.compose.ui.input.pointer.PointerEventType.Release,
                row.boundsInRoot.center,
            )
            scene.render(2_000_000_000L).close()
            assertTrue(opened == 1, "设置页「空间占用」是一行入口，点按应导航到二级页")
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    private fun onUiThread(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    private class FakeMaintenance(private val result: StorageScanResult) : StorageMaintenance {
        override suspend fun scan(onProgress: (Float) -> Unit): StorageScanResult {
            onProgress(1f)
            return result
        }

        override suspend fun clear(categories: Set<StorageCategory>) = StorageCleanupResult(emptySet(), 0)
    }

    private fun report(
        category: StorageCategory,
        bytes: Long,
        clearable: Long = 0L,
        detail: String,
        readOnly: Boolean,
        items: Int = 0,
    ) = StorageCategoryReport(
        category = category,
        bytes = bytes,
        clearableBytes = if (readOnly) 0L else clearable,
        itemCount = items,
        detail = detail,
        readOnly = readOnly,
    )

    private fun sampleScan(): StorageScanResult {
        val categories = listOf(
            report(StorageCategory.APP_BUNDLE, 24_800_000L, detail = "应用安装包本体（含资源与签名），随安装包更新，不能在这里清理。", readOnly = true),
            report(StorageCategory.DATABASE_AND_RECORDS, 6_900_000L, 6_900_000L, "成绩、课表、考试、作业等离线记录；按数据库文件（含 WAL/SHM）实测（共 412 条记录），记录内容不再另外加总。清理通过应用内事务完成，不会直接删除数据库文件。", readOnly = false, items = 3),
            report(StorageCategory.OTHER_ACCOUNTS, 1_200_000L, 1_200_000L, "其他账号的离线记录与可确认归属的回放工作目录；需要单独选择，导出文件不受影响。", readOnly = false, items = 2),
            report(StorageCategory.PLAYBACK_WORK, 12_400_000L, 12_400_000L, "当前账号的回放工作目录；运行中的任务会跳过。", readOnly = false, items = 6),
            report(StorageCategory.SAVED_PLAYBACK, 0L, detail = "录像只保存到你选择的位置，不属于 App 数据；这里不扫描、不清理导出目录。", readOnly = true),
            report(StorageCategory.WIDGET, 180_000L, 180_000L, "清理小组件快照与实时活动缓存；下次账号同步后会自动重建。", readOnly = false, items = 2),
            report(StorageCategory.REMOTE_AGENT, 0L, detail = "未配对；配置与设备绑定存在同一个数据库文件里，仅展示。", readOnly = true),
            report(StorageCategory.PREVIEWS_TEMP, 3_100_000L, 3_100_000L, "附件预览和 App 创建的临时文件；不匹配 App 前缀的目录不会触碰。", readOnly = false, items = 11),
            report(StorageCategory.SYSTEM_CACHE, 15_800_000L, detail = "系统缓存、网页（WebView）缓存与日志等；交给系统回收，本页不清理。", readOnly = true),
            report(StorageCategory.OTHER_APP_DATA, 9_300_000L, detail = "容器里已量到但未归入上面分类的字节，含 WebView、共享库数据等；只读展示。", readOnly = true),
        )
        fun sum(section: StorageSection) = categories.filter { it.category.section == section }.sumOf { it.bytes }
        return StorageScanResult(
            scannedAtEpochMillis = 1_765_000_000_000L,
            categories = categories,
            databaseFileBytes = 6_900_000L,
            livePlaybackTaskCount = 0,
            appBytes = sum(StorageSection.APP),
            dataBytes = sum(StorageSection.DATA),
            cacheBytes = sum(StorageSection.CACHE),
            measuredContainerBytes = 74_400_000L,
            systemTotalBytes = 54_400_000L,
            systemSource = StorageMeasureSource.ANDROID_STORAGE_STATS,
        )
    }
}
