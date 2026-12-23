package team.bjtuss.bjtuselfservice.shared.feature.assignment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.domain.homework.formatManualAssignmentDeadline
import team.bjtuss.bjtuselfservice.shared.domain.homework.statusLabel
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveStatusIndicator
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollLazyColumn
import team.bjtuss.bjtuselfservice.shared.feature.theme.SemanticRole

/**
 * 手动作业二级详情页。
 *
 * 与课程平台 / 物理在线 / CITEL 三类详情页完全齐平：顶部摘要 Hero 卡 →
 * 明亮 `contentCard` 正文分组卡 → 规整的操作按钮区。
 * 保留全部完成同步、revision 冲突、忽略、编辑、删除与 `extraActions` 能力。
 */
@Composable
internal fun ManualAssignmentDetailWorkspace(
    item: ManualAssignment?,
    model: ManualAssignmentModel?,
    actions: ManualAssignmentActions?,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    loading: Boolean = false,
    loadFailed: Boolean = false,
    /** 宽屏由外层 AssignmentDetailPane 顶栏统一渲染「忽略这项作业」，正文区不再重复出现。 */
    showIgnoreInBody: Boolean = true,
    /** 窄屏二级页把 Markdown/忽略操作栏作为滚动内容首项，与左右分栏共用同一套导出入口。 */
    headerContent: (@Composable () -> Unit)? = null,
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
            // 与课程平台 / 物理在线 / CITEL 详情工作区一致（均为 12.dp），宽屏右栏首张 Hero 卡顶边对齐。
            top = 12.dp + LocalTopBarClearance.current,
            bottom = 16.dp + LocalBottomBarClearance.current,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (loadFailed && model != null) item("load-error") { ManualAssignmentLoadError(model::reload) }
        if (item == null) {
            if (loading) {
                item("loading") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                        ExpressiveStatusIndicator(label = "正在读取作业…")
                    }
                }
            } else if (!loadFailed) {
                item("empty") {
                    Text(
                        "这项作业已删除或不存在。",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@TopScrollLazyColumn
        }
        headerContent?.let { header -> item("header") { header() } }
        item("summary") {
            AssignmentDetailHeroCard(
                courseLabel = item.courseName.ifBlank { "未指定课程" },
                title = item.title,
                sourceLabel = AssignmentSource.MANUAL.displayLabel,
                statusLabel = item.statusLabel,
                statusRole = if (item.completed) SemanticRole.SUBMITTED else SemanticRole.DEADLINE,
                deadlineLabel = formatManualAssignmentDeadline(item.dueEpoch),
            )
        }
        item("info") {
            AssignmentDetailSectionCard(title = "作业信息") {
                Text("课程 · ${item.courseName.ifBlank { "未指定课程" }}", style = MaterialTheme.typography.bodyLarge)
                Text("截止时间 · ${formatManualAssignmentDeadline(item.dueEpoch)}", style = MaterialTheme.typography.bodyLarge)
                Text("完成状态 · ${item.statusLabel}", style = MaterialTheme.typography.bodyLarge)
            }
        }
        item("content") {
            // 与物理在线「作业要求」同层级：统一明亮 contentCard 分组卡。
            AssignmentDetailSectionCard(title = "作业内容", selectable = true) {
                Text(
                    item.project.ifBlank { "未填写内容。" },
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
        item("actions") {
            AssignmentDetailSectionCard(title = "操作") {
                AssignmentDetailActionBar(
                    primary = {
                        AssignmentDetailPrimaryButton(
                            label = if (saving) "正在保存…" else if (item.completed) "取消完成" else "标记完成",
                            enabled = !saving && model != null,
                            onClick = {
                                val target = model ?: return@AssignmentDetailPrimaryButton
                                saving = true
                                feedback = null
                                scope.launch {
                                    try {
                                        feedback = when (target.setCompleted(item, !item.completed)) {
                                            ManualAssignmentWrite.Applied -> null
                                            ManualAssignmentWrite.NoticeFailed -> "状态已保存，首页更新记录未能保存。"
                                            ManualAssignmentWrite.Stale -> "这项作业已更新，请查看当前状态后重试。"
                                            else -> "无法保存完成状态，请重试。"
                                        }
                                    } finally {
                                        saving = false
                                    }
                                }
                            },
                        )
                    },
                    secondary = buildList {
                        if (actions != null) {
                            add {
                                AssignmentDetailOutlinedButton(
                                    label = "编辑",
                                    enabled = !saving,
                                    onClick = { actions.edit(item) },
                                )
                            }
                        }
                        if (showIgnoreInBody) {
                            add {
                                AssignmentIgnoreDetailButton(item.completionKey(), undoTitle = item.title)
                            }
                        }
                    },
                    destructive = if (actions != null) {
                        {
                            AssignmentDetailDestructiveButton(
                                label = "删除这项作业",
                                confirmTitle = "删除这项作业？",
                                confirmMessage = "删除后无法恢复，首页提醒和列表里的这项作业都会消失。",
                                enabled = !saving,
                                onConfirm = { actions.delete(item) },
                            )
                        }
                    } else {
                        null
                    },
                )
                AssignmentCompletionFeedback()
                feedback?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (extraActions != null) item("export") { extraActions() }
    }
}
