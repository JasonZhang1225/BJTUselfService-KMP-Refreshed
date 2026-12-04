package team.bjtuss.bjtuselfservice.shared.feature.assignment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.domain.homework.formatManualAssignmentDeadline
import team.bjtuss.bjtuselfservice.shared.domain.homework.statusLabel
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollLazyColumn

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ManualAssignmentDetailWorkspace(
    item: ManualAssignment?,
    model: ManualAssignmentModel?,
    actions: ManualAssignmentActions?,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    loading: Boolean = false,
    loadFailed: Boolean = false,
    extraActions: (@Composable () -> Unit)? = null,
) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var saving by remember(item?.id) { mutableStateOf(false) }
    var feedback by remember(item?.id) { mutableStateOf<String?>(null) }
    val inset = if (expanded) 24.dp else 16.dp
    TopScrollLazyColumn(
        state = state,
        modifier = modifier.fillMaxSize().desktopTouchScroll(state),
        contentPadding = PaddingValues(
            start = inset, end = inset,
            top = 16.dp + LocalTopBarClearance.current,
            bottom = 16.dp + LocalBottomBarClearance.current,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (loadFailed && model != null) item("load-error") { ManualAssignmentLoadError(model::reload) }
        if (item == null) {
            if (loading) item("loading") { CircularProgressIndicator() }
            else if (!loadFailed) item("empty") { Text("这项作业已删除或不存在。") }
            return@TopScrollLazyColumn
        }
        item("summary") {
            Text(item.title, style = MaterialTheme.typography.titleLarge)
            Text(item.courseName.ifBlank { "未指定课程" }, style = MaterialTheme.typography.bodyLarge)
            Text("截止 · ${formatManualAssignmentDeadline(item.dueEpoch)}", style = MaterialTheme.typography.bodyMedium)
            Text("${AssignmentSource.MANUAL.displayLabel} · ${item.statusLabel}", style = MaterialTheme.typography.bodyMedium)
        }
        item("actions") {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (model != null) Button(enabled = !saving, onClick = {
                    saving = true
                    feedback = null
                    scope.launch {
                        try {
                            feedback = when (model.setCompleted(item, !item.completed)) {
                                ManualAssignmentWrite.Applied -> null
                                ManualAssignmentWrite.NoticeFailed -> "状态已保存，首页更新记录未能保存。"
                                ManualAssignmentWrite.Stale -> "这项作业已更新，请查看当前状态后重试。"
                                else -> "无法保存完成状态，请重试。"
                            }
                        } finally {
                            saving = false
                        }
                    }
                }) { Text(if (saving) "正在保存…" else if (item.completed) "取消完成" else "标记完成") }
                AssignmentIgnoreDetailButton(item.completionKey(), undoTitle = item.title)
            }
            AssignmentCompletionFeedback()
            feedback?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        item("content") {
            Text("内容", style = MaterialTheme.typography.titleMedium)
            SelectionContainer {
                Text(item.project.ifBlank { "未填写内容。" }, style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (actions != null) item("edit-actions") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !saving, onClick = { actions.edit(item) }) { Text("编辑") }
                TextButton(enabled = !saving, onClick = { actions.delete(item) }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (extraActions != null) item("export") { extraActions() }
    }
}
