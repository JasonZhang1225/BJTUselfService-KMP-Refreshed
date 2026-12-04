package team.bjtuss.bjtuselfservice.shared.feature.assignment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlin.time.Clock
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.domain.homework.formatManualAssignmentDeadline
import team.bjtuss.bjtuselfservice.shared.domain.homework.statusLabel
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
internal class ManualAssignmentActions(
    val add: () -> Unit,
    val edit: (ManualAssignment) -> Unit,
    val delete: (ManualAssignment) -> Unit,
)

private class EditorRequest(val original: ManualAssignment? = null) {
    val initialDeadline = (Clock.System.now().epochSeconds / 60) * 60 + 3600
    // Preserve both the text and its editing session through popup focus changes and sheet recomposition.
    var title by mutableStateOf(TextFieldValue(original?.title.orEmpty()))
    var content by mutableStateOf(TextFieldValue(original?.project.orEmpty()))
    var details by mutableStateOf(original?.let(ManualAssignmentForm::from)
        ?: ManualAssignmentForm().withDeadline(initialDeadline))
    val draft get() = details.copy(title = title.text, project = content.text)
}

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
        key(request) {
            ManualAssignmentEditor(request, courseOptions, model, onClose = { editor = null }, onNoticeFailed = {
                feedback = "作业已保存" to "首页更新记录未能保存，作业仍保存在本机。"
            })
        }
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
    request: EditorRequest,
    courses: List<ManualCourseOption>,
    model: ManualAssignmentModel,
    onClose: () -> Unit,
    onNoticeFailed: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val latestClose by rememberUpdatedState(onClose)
    val latestNoticeFailed by rememberUpdatedState(onNoticeFailed)
    val original = request.original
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
                val draft = request.draft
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
            val form = request.draft
            val selected = if (form.otherCourse) OTHER_MANUAL_COURSE_KEY else courses
                .firstOrNull { it.id == form.courseId && it.name == form.courseName }?.key
            AppleMenuPickerCard(
                label = "课程（选填）",
                value = if (form.otherCourse) "其他" else form.courseName,
                options = options,
                selectedKey = selected,
                onSelect = { selectedKey -> if (!saving) request.details = request.details.selectCourse(courses.firstOrNull { it.key == selectedKey }) },
                accessibilityName = "课程",
            )
            if (!form.otherCourse && selected == null) Text(
                "当前课表中未找到原课程。不切换将保留原课程名。",
                style = MaterialTheme.typography.bodySmall,
            )
            if (form.otherCourse) OutlinedTextField(
                value = form.courseName, onValueChange = { request.details = request.details.copy(courseName = it) },
                enabled = !saving, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("课程名（选填）") }, isError = form.courseError != null,
                supportingText = form.courseError?.let { error -> { Text(error) } },
            )
            ManualAssignmentTextField("作业标题（必填）", request.title, !saving,
                form.titleError.takeIf { attempted || form.title.isNotBlank() }, onChange = { request.title = it })
            ManualAssignmentDeadlinePicker(form, request.initialDeadline, !saving) { date, time ->
                request.details = request.details.copy(date = date, time = time)
            }
            if (attempted && form.dueEpoch == null && form.dateError == null && form.timeError == null) {
                Text("截止时间超出可保存范围。", color = MaterialTheme.colorScheme.error)
            }
            ManualAssignmentTextField("内容（选填）", request.content, !saving, form.projectError, singleLine = false,
                onChange = { request.content = it })
            writeError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun ManualAssignmentTextField(
    label: String, value: TextFieldValue, enabled: Boolean, error: String?, singleLine: Boolean = true,
    onChange: (TextFieldValue) -> Unit,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        singleLine = singleLine, minLines = if (singleLine) 1 else 3,
        label = { Text(label) }, isError = error != null,
        supportingText = error?.let { { Text(it) } },
    )
}

@Composable
internal fun ManualAssignmentCard(item: ManualAssignment, onOpen: () -> Unit, selected: Boolean = false) {
    AssignmentCard(item.completionKey(), item.title, submitted = false, onOpen = onOpen,
        containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
    ) {
        AssignmentCardHeader(
            course = item.courseName,
            title = item.title,
            submitted = item.completed,
            source = AssignmentSource.MANUAL,
            statusLabel = item.statusLabel,
        )
        Text("截止 · ${formatManualAssignmentDeadline(item.dueEpoch)}", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ManualAssignmentLoadError(onRetry: () -> Unit) {
    AppErrorBanner(title = "无法读取手动作业", message = "未能读取本机作业，请重试。", onRetry = onRetry)
}
