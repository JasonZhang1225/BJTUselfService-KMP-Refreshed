package team.bjtuss.bjtuselfservice.shared.feature.assignment

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.files.FileGateway

/**
 * 关闭「作业聚合」时手动作业的独立入口页。
 *
 * 数据、卡片与详情完全复用聚合作业那套受控选中组件：宽屏左列表右详情、可拉伸紧凑窗口
 * 页内切换、原生紧凑壳（iPhone/Android）push 各自详情页；不再有第二套手动作业 UI。
 */
@Composable
internal fun ManualAssignmentsWorkspace(
    items: List<ManualAssignment>,
    loadFailed: Boolean,
    onRetry: () -> Unit,
    selectedKey: String?,
    onSelect: (String?) -> Unit,
    onOpen: (AggregatedAssignment) -> Unit,
    onPreview: (AggregatedAssignment) -> Unit,
    expanded: Boolean,
    fileGateway: FileGateway,
    markdown: (AggregatedAssignment) -> String,
    detailContent: @Composable (AggregatedAssignment) -> Unit,
    modifier: Modifier = Modifier,
) {
    val assignments = remember(items) { items.filterNot { it.deleted }.map { it.asAggregatedAssignment() } }
    AggregatedAssignmentWorkspace(
        assignments = assignments,
        // 只为本页课程筛选提供来源与课程选项；没有同步失败可展示。
        sync = remember { listOf(AssignmentSourceSync(AssignmentSource.MANUAL, busy = false, failed = false, ready = true)) },
        store = null,
        onInitialize = {},
        onOpen = onOpen,
        onRefreshSource = {},
        showSyncDetails = false,
        onDismissSyncDetails = {},
        modifier = modifier,
        expanded = expanded,
        fileGateway = fileGateway,
        markdown = markdown,
        detailContent = detailContent,
        manualLoadFailed = loadFailed,
        onRetryManual = onRetry,
        selectedKey = selectedKey,
        onSelect = onSelect,
        onPreview = onPreview,
    )
}
