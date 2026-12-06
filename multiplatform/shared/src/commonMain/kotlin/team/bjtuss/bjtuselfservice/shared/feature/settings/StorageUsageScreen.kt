package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageCategory
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageCategoryReport
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageScanResult
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageSection
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardRow
import team.bjtuss.bjtuselfservice.shared.feature.common.expressiveToggle
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole
import team.bjtuss.bjtuselfservice.shared.feature.shell.FloatingActionPill
import team.bjtuss.bjtuselfservice.shared.feature.shell.FloatingActionPillBottomGap
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollLazyColumn
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.heroCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface

/**
 * 「空间占用」二级页：一个总数字 + 应用本体/数据/缓存三段 + 系统对照，
 * 下面是互斥、可加总的分类列表；可清理行带勾选，只读行只说明来源。
 *
 * 顶栏只有刷新（清理属批量业务动作，按 DESIGN 4.3/6 放进底部浮动胶囊），
 * 扫描进页面自动开始，已有结果不会被重扫清空。
 */
@Composable
internal fun StorageUsageScreen(
    model: SettingsScreenModel,
    modifier: Modifier = Modifier,
) {
    val state by model.state.collectAsState()
    val storage = state.storage
    val scan = storage.scan
    var selected by remember { mutableStateOf(emptySet<StorageCategory>()) }
    var confirmClear by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    DisposableEffect(model) {
        model.enterStorageUsage()
        onDispose { model.leaveStorageUsage() }
    }
    // 每次扫描结果变了都回到默认清理集合：其他账号与只读类永远不在里面。
    LaunchedEffect(scan?.scannedAtEpochMillis) {
        selected = scan?.defaultCleanupCategories.orEmpty()
    }

    val topClearance = LocalTopBarClearance.current
    val bottomClearance = LocalBottomBarClearance.current
    val listState = rememberLazyListState()
    val selectedClearable = scan?.categories.orEmpty()
        .filter { it.category in selected }
        .sumOf { it.clearableBytes }
    val canClear = !storage.cleaning && !storage.scanning && selected.isNotEmpty()
    val showActionPill = scan != null && selected.isNotEmpty()
    var pillHeight by remember { mutableStateOf(0.dp) }

    if (confirmClear) {
        val includesOtherAccounts = StorageCategory.OTHER_ACCOUNTS in selected
        AppleAlert(
            title = if (includesOtherAccounts) "清理其他账号数据？" else "清理所选本地数据？",
            message = if (includesOtherAccounts) {
                "其他账号的离线记录与回放工作目录会被删除，无法撤销；当前账号和你导出的文件不受影响。"
            } else {
                "所选的离线记录与 App 临时文件会被删除，无法撤销；你导出的文件不受影响。"
            },
            actions = listOf(
                AppleAlertAction("取消", AppleAlertRole.Cancel) { confirmClear = false },
                AppleAlertAction(
                    if (includesOtherAccounts) "清理所选（含其他账号）" else "清理所选",
                    AppleAlertRole.Destructive,
                ) {
                    confirmClear = false
                    val requested = selected.toSet()
                    scope.launch { model.clearStorageMaintenance(requested) }
                },
            ),
            onDismissRequest = { confirmClear = false },
        )
    }

    // 宽屏单列：边距 24.dp、正文最宽 720.dp；窄端 16.dp。按实际可用宽度判断，
    // 不看壳层传进来的 expanded（宽屏右栏与紧凑页用的是同一份页面）。
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val horizontal = if (maxWidth >= 600.dp) 24.dp else 16.dp
        Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            TopScrollLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().desktopTouchScroll(listState),
                contentPadding = PaddingValues(
                    start = horizontal,
                    end = horizontal,
                    top = 16.dp + topClearance,
                    // 胶囊压在列表上方：视口一直到底边，末尾按实测高度 + 胶囊离底距离让位。
                    bottom = if (showActionPill) pillHeight + FloatingActionPillBottomGap + bottomClearance + 16.dp
                    else 24.dp + bottomClearance,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "storage-hero") {
                    StorageUsageHero(
                        scan = scan,
                        scanning = storage.scanning,
                        progress = storage.progress,
                        estimatedHint = storage.error,
                        onRetry = model::scanStorageMaintenance,
                    )
                }
                storage.message?.let { message ->
                    item(key = "storage-message") {
                        StorageMessageCard(message = message, error = storage.error, onDismiss = model::dismissStorageMessage)
                    }
                }
                scan?.let { result ->
                    StorageSection.entries.forEach { section ->
                        val reports = result.categories.filter { it.section == section }
                        if (reports.isEmpty()) return@forEach
                        item(key = "storage-section-${section.name}") {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(ExpressiveGroupGap),
                            ) {
                                SettingsGroupLabel(section.title)
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    reports.forEachIndexed { index, report ->
                                        GroupedCardRow(
                                            position = groupedCardPosition(index, reports.size),
                                            color = MaterialTheme.colorScheme.contentCard,
                                        ) {
                                            StorageCategoryRow(
                                                report = report,
                                                selected = report.category in selected,
                                                enabled = !storage.scanning && !storage.cleaning,
                                                onToggle = { checked ->
                                                    selected = if (checked) selected + report.category else selected - report.category
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item(key = "storage-notes") { StorageUsageNotes(result) }
                }
            }
            FloatingActionPill(
                visible = showActionPill,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(start = horizontal, end = horizontal, bottom = bottomClearance + FloatingActionPillBottomGap)
                    .fillMaxWidth(),
                onMeasuredHeight = { pillHeight = it },
            ) {
                StorageClearBarContent(
                    selectedCount = selected.size,
                    clearableBytes = selectedClearable,
                    cleaning = storage.cleaning,
                    enabled = canClear,
                    onClear = { confirmClear = true },
                )
            }
        }
    }
}

/** 分组标题与上一组之间的呼吸；DESIGN 8：组间 10–12.dp。 */
private val ExpressiveGroupGap = 12.dp

@Composable
private fun StorageUsageHero(
    scan: StorageScanResult?,
    scanning: Boolean,
    progress: Float,
    estimatedHint: Boolean,
    onRetry: () -> Unit,
) {
    GroupedCardRow(GroupedCardPosition.SINGLE, color = MaterialTheme.colorScheme.heroCard) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("总计占用", style = MaterialTheme.typography.labelLarge, color = LocalContentColor.current.copy(alpha = 0.75f))
            // 一个总数字就是本页的视觉锚点；不在这里重复页名。
            Text(
                text = scan?.let { formatStorageBytes(it.totalBytes) } ?: if (scanning) "统计中…" else "—",
                style = MaterialTheme.typography.displaySmallEmphasized,
            )
            if (scan != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    StorageSection.entries.forEach { section ->
                        val bytes = scan.bytesIn(section)
                        Column {
                            Text(section.title, style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = 0.75f))
                            Text(formatStorageBytes(bytes), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Text(
                    systemUsageSummary(scan),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalContentColor.current.copy(alpha = 0.85f),
                )
                Text(
                    "可清理 ${formatStorageBytes(scan.clearableBytes)} · 扫描时间 ${formatStorageScanTime(scan.scannedAtEpochMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalContentColor.current.copy(alpha = 0.85f),
                )
                val scanNotes = buildList {
                    if (scan.unaccountedBytes > 0L) add("未归类 ${formatStorageBytes(scan.unaccountedBytes)}")
                    if (scan.hasFailures) add("部分目录读取失败，失败项不会被清理")
                }
                if (scanNotes.isNotEmpty()) {
                    Text(
                        scanNotes.joinToString("；", postfix = "。"),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalContentColor.current.copy(alpha = 0.85f),
                    )
                }
            }
            if (scanning) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Text("正在统计应用本体、数据与缓存…", style = MaterialTheme.typography.bodySmall)
            }
            if (estimatedHint && scan == null) {
                Text(
                    "无法取得系统存储统计，本页会用文件遍历估算；也可能没有读取权限。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = onRetry, modifier = Modifier.padding(top = 2.dp)) { Text("重试扫描") }
            } else if (scan == null && !scanning) {
                Button(onClick = onRetry) { Text("开始扫描") }
            }
        }
    }
}

@Composable
private fun StorageMessageCard(message: String, error: Boolean, onDismiss: () -> Unit) {
    GroupedCardRow(GroupedCardPosition.SINGLE, color = MaterialTheme.colorScheme.nestedSurface) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (error) {
                Button(onClick = onDismiss) { Text("知道了") }
            }
        }
    }
}

@Composable
private fun StorageCategoryRow(
    report: StorageCategoryReport,
    selected: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val selectable = !report.readOnly && report.clearableBytes > 0L && !report.failed
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(
                if (selectable) Modifier.expressiveToggle(
                    selected,
                    RoundedCornerShape(ExpressiveCorners.connection),
                    Role.Checkbox,
                    enabled,
                    onToggle,
                ) else Modifier,
            )
            .padding(start = if (selectable) 8.dp else 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (selectable) {
            Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    report.category.title,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    formatStorageBytes(report.bytes),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
            }
            Text(
                storageCategorySummary(report),
                style = MaterialTheme.typography.bodySmall,
                color = if (report.failed) colors.error else colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StorageUsageNotes(result: StorageScanResult) {
    GroupedCardRow(GroupedCardPosition.SINGLE, color = MaterialTheme.colorScheme.contentCard) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            result.systemDifferenceBytes?.let { difference ->
                Text(
                    if (difference > 0L) {
                        "系统统计比本页多 ${formatStorageBytes(difference)}：系统还会把共享库、WebView 和系统缓存算进 App，分类里能单列的都已列出。"
                    } else if (difference < 0L) {
                        "本页比系统统计多 ${formatStorageBytes(-difference)}：系统未把部分本地文件计入，二者统计方式不同。"
                    } else {
                        "本页合计与系统统计一致。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (result.unaccountedBytes > 0L) {
                Text(
                    "未归类 ${formatStorageBytes(result.unaccountedBytes)}：已量到但没能归入上面任何分类，通常是读取中途失败或系统保留的共享数据。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "导出目录永不扫描、永不清理；数据库清理通过应用内事务完成，不会直接删除数据库文件；" +
                    "系统缓存交系统回收，本页不清理。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StorageClearBarContent(
    selectedCount: Int,
    clearableBytes: Long,
    cleaning: Boolean,
    enabled: Boolean,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("已选 $selectedCount 项", style = MaterialTheme.typography.bodyMedium)
            Text(
                "可清理约 ${formatStorageBytes(clearableBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(onClick = onClear, enabled = enabled) {
            Text(if (cleaning) "正在清理…" else "清理所选")
        }
    }
}

internal fun systemUsageSummary(scan: StorageScanResult): String = when {
    scan.systemTotalBytes != null -> "系统显示 ${formatStorageBytes(scan.systemTotalBytes)}（来源：${scan.systemSource.title}）"
    scan.estimated -> "系统统计不可用，本页为文件遍历估算"
    else -> "没有可读取的系统对照（本页为文件遍历实测）"
}

internal fun storageCategorySummary(report: StorageCategoryReport): String = buildString {
    append(report.detail)
    if (report.itemCount > 0) append(" ${report.itemCount} 项。")
    when {
        report.failed -> append(" 读取失败，保留原状。")
        !report.measured -> append(" 未能实测。")
        report.readOnly && report.category == StorageCategory.SYSTEM_CACHE -> append(" 由系统管理，只读。")
        report.readOnly -> append(" 只读。")
        report.clearableBytes < report.bytes -> append(" 可清理 ${formatStorageBytes(report.clearableBytes)}。")
    }
}

private fun formatStorageScanTime(epochMillis: Long): String =
    Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.currentSystemDefault())
        .toString().replace('T', ' ').take(16)
