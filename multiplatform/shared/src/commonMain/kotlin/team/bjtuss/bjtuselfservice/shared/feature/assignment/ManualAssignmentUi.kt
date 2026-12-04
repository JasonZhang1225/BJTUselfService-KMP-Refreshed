package team.bjtuss.bjtuselfservice.shared.feature.assignment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.time.Clock
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.domain.homework.formatManualAssignmentDeadline
import team.bjtuss.bjtuselfservice.shared.feature.course.IosCompactSchoolDateTimePicker
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppErrorBanner
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleMenuOption
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleMenuPickerCard
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetBodyScroll

internal const val ADD_MANUAL_ASSIGNMENT_LABEL = "添加作业"
private const val OTHER_MANUAL_COURSE_KEY = ""

/** Add/edit/delete entry points owned by one page; shared by every list that shows manual items. */
class ManualAssignmentActions(
    val add: () -> Unit,
    val edit: (ManualAssignment) -> Unit,
    val delete: (ManualAssignment) -> Unit,
)

private data class EditorRequest(val original: ManualAssignment? = null)

/** One presentation owner per page, including the non-aggregated course platform view. */
@Composable
internal fun rememberManualAssignmentActions(model: ManualAssignmentModel?, courses: List<Course>): ManualAssignmentActions? {
    if (model == null) return null
    var editor by remember(model) { mutableStateOf<EditorRequest?>(null) }
    var deleting by remember(model) { mutableStateOf<ManualAssignment?>(null) }
    var deletionBusy by remember(model) { mutableStateOf(false) }
    var feedback by remember(model) { mutableStateOf<Pair<String, String>?>(null) }
    val scope = rememberCoroutineScope()
    val courseOptions = remember(courses, editor != null) { if (editor != null) manualCourseOptions(courses) else emptyList() }

    editor?.let { request ->
        ManualAssignmentEditor(request.original, courseOptions, model, onClose = { editor = null }, onNoticeFailed = {
            feedback = "作业已保存" to "首页更新记录未能保存，作业仍保存在本机。"
        })
    }
    deleting?.let { item ->
        AppleAlert(
            title = "删除手动作业？",
            message = "「${item.title}」将从作业列表和首页截止提醒移除，无法撤销。",
            actions = listOf(
                AppleAlertAction("取消", AppleAlertRole.Cancel) { deleting = null },
                AppleAlertAction("删除作业", AppleAlertRole.Destructive) {
                    deleting = null
                    if (!deletionBusy) {
                        deletionBusy = true
                        scope.launch {
                            try {
                                feedback = when (model.delete(item)) {
                                    ManualAssignmentWrite.Applied -> null
                                    ManualAssignmentWrite.NoticeFailed -> "作业已删除" to "首页更新记录未能保存。"
                                    ManualAssignmentWrite.Stale -> "未删除作业" to "作业已更新或删除，请查看列表中的最新版本。"
                                    else -> "未删除作业" to "无法写入本机，请重试。"
                                }
                            } finally { deletionBusy = false }
                        }
                    }
                },
            ),
            onDismissRequest = { deleting = null },
        )
    }
    feedback?.let { (title, message) ->
        AppleAlert(title, message, listOf(AppleAlertAction("关闭", AppleAlertRole.Cancel) { feedback = null }),
            onDismissRequest = { feedback = null })
    }
    return remember(model) {
        ManualAssignmentActions(
            add = { editor = EditorRequest() },
            edit = { editor = EditorRequest(it) },
            delete = { if (!deletionBusy) deleting = it },
        )
    }
}

@Composable
private fun ManualAssignmentEditor(
    original: ManualAssignment?,
    courses: List<ManualCourseOption>,
    model: ManualAssignmentModel,
    onClose: () -> Unit,
    onNoticeFailed: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val latestClose by rememberUpdatedState(onClose)
    val latestNoticeFailed by rememberUpdatedState(onNoticeFailed)
    val initialDeadline = remember(original) { (Clock.System.now().epochSeconds / 60) * 60 + 3600 }
    var form by remember(original) { mutableStateOf(original?.let(ManualAssignmentForm::from)
        ?: ManualAssignmentForm().withDeadline(initialDeadline)) }
    var attempted by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var writeError by remember { mutableStateOf<String?>(null) }
    var stale by remember { mutableStateOf(false) }
    val options = remember(courses) {
        courses.map { AppleMenuOption(it.key, it.name, it.code) } + AppleMenuOption(OTHER_MANUAL_COURSE_KEY, "其他")
    }
    AppleSheet(
        onDismissRequest = { if (!saving) latestClose() },
        title = if (original == null) ADD_MANUAL_ASSIGNMENT_LABEL else "编辑作业",
        dismissLabel = "取消",
        dismissEnabled = !saving,
        dismissible = !saving,
        confirmLabel = if (saving) "正在保存…" else "保存",
        confirmEnabled = !saving && !stale,
        onConfirm = {
            if (!saving && !stale) {
                attempted = true
                val draft = form
                if (draft.dueEpoch != null && draft.titleError == null && draft.courseError == null && draft.projectError == null) {
                    saving = true
                    writeError = null
                    scope.launch {
                        try {
                            when (model.save(draft, original)) {
                                ManualAssignmentWrite.Applied -> latestClose()
                                ManualAssignmentWrite.NoticeFailed -> { latestClose(); latestNoticeFailed() }
                                ManualAssignmentWrite.Stale -> {
                                    stale = true
                                    writeError = "作业已更新或删除。请取消并重新打开。"
                                }
                                ManualAssignmentWrite.Invalid -> writeError = "请检查标题、截止时间和选填字段。"
                                ManualAssignmentWrite.Failed -> writeError = "无法保存到本机，请重试。"
                            }
                        } finally { saving = false }
                    }
                }
            }
        },
    ) {
        Column(
            Modifier.fillMaxWidth().sheetBodyScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val selected = if (form.otherCourse) OTHER_MANUAL_COURSE_KEY else courses
                .firstOrNull { it.id == form.courseId && it.name == form.courseName }?.key
            AppleMenuPickerCard(
                label = "课程（选填）",
                value = if (form.otherCourse) "其他" else form.courseName,
                options = options,
                selectedKey = selected,
                onSelect = { selectedKey -> if (!saving) form = form.selectCourse(courses.firstOrNull { it.key == selectedKey }) },
                accessibilityName = "课程",
            )
            if (!form.otherCourse && selected == null) Text(
                "当前课表中未找到原课程。不切换将保留原课程名。",
                style = MaterialTheme.typography.bodySmall,
            )
            if (form.otherCourse) ManualAssignmentTextField("课程名（选填）", form.courseName, !saving,
                form.courseError, onChange = { form = form.copy(courseName = it) })
            ManualAssignmentTextField("作业标题（必填）", form.title, !saving,
                form.titleError.takeIf { attempted || form.title.isNotBlank() }, onChange = { form = form.copy(title = it) })
            Text(if (currentPlatform().family == PlatformFamily.IOS) "截止时间（必填）" else "截止时间（必填，北京时间）",
                style = MaterialTheme.typography.titleSmall)
            if (currentPlatform().family == PlatformFamily.IOS) {
                // 系统控件按本机时区选择；保存的是绝对时刻，下方换算成学校时区供核对。
                IosCompactSchoolDateTimePicker(form.dueEpoch ?: initialDeadline, enabled = !saving,
                    onDeadlineSelected = { form = form.withDeadline(it) })
                form.dueEpoch?.let { Text("北京时间 ${formatManualAssignmentDeadline(it)}", style = MaterialTheme.typography.bodySmall) }
            } else {
                ManualAssignmentTextField("日期（YYYY-MM-DD）", form.date, !saving,
                    form.dateError.takeIf { attempted || form.date.isNotBlank() }, onChange = { form = form.copy(date = it) })
                ManualAssignmentTextField("时间（HH:mm，24 小时制）", form.time, !saving,
                    form.timeError.takeIf { attempted || form.time.isNotBlank() }, onChange = { form = form.copy(time = it) })
            }
            if (attempted && form.dueEpoch == null && form.dateError == null && form.timeError == null) {
                Text("截止时间超出可保存范围。", color = MaterialTheme.colorScheme.error)
            }
            ManualAssignmentTextField("内容（选填）", form.project, !saving, form.projectError, singleLine = false,
                onChange = { form = form.copy(project = it) })
            writeError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun ManualAssignmentTextField(
    label: String, value: String, enabled: Boolean, error: String?, singleLine: Boolean = true, onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        singleLine = singleLine, minLines = if (singleLine) 1 else 3,
        label = { Text(label) }, isError = error != null,
        supportingText = error?.let { { Text(it) } },
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ManualAssignmentCard(item: ManualAssignment, actions: ManualAssignmentActions?) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AssignmentSourceBadge(AssignmentSource.MANUAL)
                if (item.courseName.isNotBlank()) Text(item.courseName, style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
            }
            Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("截止：${formatManualAssignmentDeadline(item.dueEpoch)}（北京时间）", style = MaterialTheme.typography.bodyMedium)
            if (item.project.isNotBlank()) Text(item.project, style = MaterialTheme.typography.bodyMedium,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (actions != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { actions.edit(item) }) { Text("编辑") }
                TextButton(onClick = { actions.delete(item) }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
internal fun ManualAssignmentLoadError(onRetry: () -> Unit) {
    AppErrorBanner(title = "无法读取手动作业", message = "未能读取本机作业，请重试。", onRetry = onRetry)
}
