package team.bjtuss.bjtuselfservice.shared.feature.settings

import team.bjtuss.bjtuselfservice.shared.feature.common.expressiveToggle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageCategory
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetScrollContentPadding

@Composable
internal fun StorageMaintenanceSection(model: SettingsScreenModel, state: SettingsUiState) {
    if (!model.storageMaintenanceAvailable) return
    var selected by remember { mutableStateOf(emptySet<StorageCategory>()) }
    var confirmClear by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val storage = state.storage
    val scan = storage.scan

    DisposableEffect(model) {
        onDispose { model.closeStorageMaintenance() }
    }

    LaunchedEffect(scan?.scannedAtEpochMillis) {
        selected = scan?.defaultCleanupCategories.orEmpty()
    }

    OutlinedButton(
        onClick = model::openStorageMaintenance,
        enabled = !storage.cleaning && !storage.scanning,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(if (scan == null) "扫描占用空间" else "查看占用空间")
    }
    if (!storage.visible) {
        storage.message?.let { message ->
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = if (storage.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (storage.visible) {
        AppleSheet(
            onDismissRequest = model::closeStorageMaintenance,
            title = "占用空间",
            confirmLabel = "清理所选",
            confirmEnabled = selected.isNotEmpty() && !storage.scanning && !storage.cleaning,
            onConfirm = { confirmClear = true },
            dismissLabel = "关闭",
            dismissEnabled = !storage.cleaning,
            fitContentHeight = true,
        ) {
            Column(
                modifier = Modifier.sheetScrollContentPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (storage.scanning) {
                    LinearProgressIndicator(
                        progress = { storage.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("正在扫描 App 自有目录…", style = MaterialTheme.typography.bodySmall)
                }
                storage.message?.let { message ->
                    Text(
                        message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (storage.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (storage.error && scan == null) {
                    Text("无法完成扫描，请关闭后重试。", color = MaterialTheme.colorScheme.error)
                }
                scan?.let { result ->
                    Text(
                        "合计 ${formatStorageBytes(result.totalBytes)} · 可清理 ${formatStorageBytes(result.clearableBytes)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "扫描时间 ${formatStorageScanTime(result.scannedAtEpochMillis)}。数据库分类按记录内容估算；" +
                            "数据库文件（含 WAL/SHM）实际占 ${formatStorageBytes(result.databaseFileBytes)}，不与分类合计重复。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (result.hasFailures) {
                        Text(
                            "部分目录无法读取，已在对应分类标明；失败项不会被清理。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    result.categories.forEach { report ->
                        StorageCategoryRow(
                            report = report,
                            selected = report.category in selected,
                            enabled = !storage.scanning && !storage.cleaning,
                            onToggle = { checked ->
                                selected = if (checked) selected + report.category else selected - report.category
                            },
                        )
                    }
                    Text(
                        "导出目录永不扫描、永不清理。数据库清理通过应用内事务完成，不会直接删除数据库文件。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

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
}

@Composable
private fun StorageCategoryRow(
    report: team.bjtuss.bjtuselfservice.shared.cleanup.StorageCategoryReport,
    selected: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val canClean = !report.readOnly && report.clearableBytes > 0L && !report.failed
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(if (canClean) Modifier.expressiveToggle(selected, MaterialTheme.shapes.medium, androidx.compose.ui.semantics.Role.Checkbox, enabled, onToggle) else Modifier)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (canClean) {
            Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    report.category.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                Text(formatStorageBytes(report.bytes), style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                buildString {
                    append(report.detail)
                    if (report.itemCount > 0) append(" ${report.itemCount} 项。")
                    if (report.failed) append(" 读取失败，保留原状。")
                    else if (report.readOnly) append(" 只读。")
                    else if (report.clearableBytes < report.bytes) append(" 可清理 ${formatStorageBytes(report.clearableBytes)}。")
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (report.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatStorageScanTime(epochMillis: Long): String =
    Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.currentSystemDefault())
        .toString().replace('T', ' ').take(16)
