package team.bjtuss.bjtuselfservice.shared.feature.assignment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.TimePickerLayoutType
import androidx.compose.material3.isInputValid
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.domain.homework.formatManualAssignmentDeadline
import team.bjtuss.bjtuselfservice.shared.feature.course.IosCompactSchoolDateTimePicker

private const val MILLIS_PER_DAY = 86_400_000L

/** 圆形表盘加标题与底部按钮约需 490.dp；矮窗口让表盘在弹窗内滚动，确认按钮保持固定。 */
private val TIME_DIALOG_DIAL_MIN_HEIGHT = 520.dp
private val TIME_DIALOG_CHROME_HEIGHT = 140.dp

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun ManualAssignmentDeadlinePicker(
    form: ManualAssignmentForm,
    initialDeadline: Long,
    enabled: Boolean,
    onChange: (date: String, time: String) -> Unit,
) {
    val isIos = currentPlatform().family == PlatformFamily.IOS
    Text("截止时间（必填，北京时间）", style = MaterialTheme.typography.titleSmall)
    if (isIos) {
        IosCompactSchoolDateTimePicker(form.dueEpoch ?: initialDeadline, enabled = enabled, onDeadlineSelected = {
            val updated = form.withDeadline(it)
            onChange(updated.date, updated.time)
        })
        SetEndOfDayButton(form, enabled, onChange)
        DeadlineSummary(form)
        return
    }

    var showDateDialog by remember { mutableStateOf(false) }
    var showTimeDialog by remember { mutableStateOf(false) }
    val windowHeight = LocalWindowInfo.current.containerDpSize.height
    val dialAvailable = windowHeight >= TIME_DIALOG_DIAL_MIN_HEIGHT
    val dialViewportHeight = (windowHeight - TIME_DIALOG_CHROME_HEIGHT).coerceAtLeast(180.dp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = enabled, onClick = { showDateDialog = true }) { Text("日期 ${form.date}") }
        OutlinedButton(enabled = enabled, onClick = { showTimeDialog = true }) { Text("时间 ${form.time}") }
    }
    SetEndOfDayButton(form, enabled, onChange)
    DeadlineSummary(form)

    if (showDateDialog) {
        ManualDeadlineDateDialog(
            date = form.date,
            enabled = enabled,
            onDismiss = { showDateDialog = false },
            onConfirm = { date ->
                onChange(date, form.time)
                showDateDialog = false
            },
        )
    }
    if (showTimeDialog) {
        ManualDeadlineTimeDialog(
            time = form.time,
            enabled = enabled,
            dialAvailable = dialAvailable,
            dialViewportHeight = dialViewportHeight,
            onDismiss = { showTimeDialog = false },
            onConfirm = { time ->
                onChange(form.date, time)
                showTimeDialog = false
            },
        )
    }
}

@Composable
private fun SetEndOfDayButton(
    form: ManualAssignmentForm,
    enabled: Boolean,
    onChange: (date: String, time: String) -> Unit,
) {
    TextButton(enabled = enabled && form.time != "24:00", onClick = { onChange(form.date, "24:00") }) {
        Text("设为 24:00")
    }
}

@Composable
private fun DeadlineSummary(form: ManualAssignmentForm) {
    form.dueEpoch?.let {
        Text(formatManualAssignmentDeadline(it), style = MaterialTheme.typography.bodySmall)
    }
}

/** 独立模态日历：底部按钮固定，确认后才写回表单。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManualDeadlineDateDialog(
    date: String,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val initialMillis = runCatching { LocalDate.parse(date).toEpochDays() * MILLIS_PER_DAY }.getOrNull()
    val state = rememberDatePickerState(initialSelectedDateMillis = initialMillis, yearRange = 1970..9999)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = enabled && state.selectedDateMillis != null,
                onClick = {
                    state.selectedDateMillis?.let { millis ->
                        onConfirm(LocalDate.fromEpochDays(millis.floorDiv(MILLIS_PER_DAY).toInt()).toString())
                    }
                },
            ) { Text("确定", maxLines = 1, softWrap = false) }
        },
        dismissButton = {
            TextButton(enabled = enabled, onClick = onDismiss) { Text("取消", maxLines = 1, softWrap = false) }
        },
    ) {
        DatePicker(
            state = state,
            title = { Text("截止日期", Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) },
        )
    }
}

/**
 * 独立模态时间选择。桌面默认数字输入，Android 默认表盘；弹窗内可随时切换。
 * 标题行右侧是切换按钮，底部固定“取消 / 确定”；“设为 24:00”只留在弹窗外的表单里。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManualDeadlineTimeDialog(
    time: String,
    enabled: Boolean,
    dialAvailable: Boolean,
    dialViewportHeight: Dp,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var displayMode by remember {
        mutableStateOf(defaultTimeDisplayMode(currentPlatform().family, dialAvailable))
    }
    val state = rememberTimePickerState(
        initialHour = timePickerHour(time),
        initialMinute = timePickerMinute(time),
        is24Hour = true,
    )
    TimePickerDialog(
        onDismissRequest = onDismiss,
        title = {
            // 标题与模式切换同排：左标题、右切换，避免中间多出一行空白。
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "截止时间",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    softWrap = false,
                )
                TextButton(
                    enabled = enabled,
                    onClick = {
                        displayMode = if (displayMode == TimePickerDisplayMode.Picker) TimePickerDisplayMode.Input
                        else TimePickerDisplayMode.Picker
                    },
                ) {
                    Text(
                        if (displayMode == TimePickerDisplayMode.Picker) "数字输入" else "表盘",
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        },
        modifier = Modifier.widthIn(min = 280.dp),
        confirmButton = {
            TextButton(enabled = enabled && state.isInputValid, onClick = {
                onConfirm(clockText(state.hour, state.minute))
            }) { Text("确定", maxLines = 1, softWrap = false) }
        },
        dismissButton = {
            TextButton(enabled = enabled, onClick = onDismiss) { Text("取消", maxLines = 1, softWrap = false) }
        },
    ) {
        if (displayMode == TimePickerDisplayMode.Picker) {
            if (dialAvailable) {
                TimePicker(state = state, layoutType = TimePickerLayoutType.Vertical)
            } else {
                // 矮窗口把表盘限制在弹窗标题与按钮之间滚动，底部操作始终留在视口里。
                Box(Modifier.heightIn(max = dialViewportHeight).verticalScroll(rememberScrollState())) {
                    TimePicker(state = state, layoutType = TimePickerLayoutType.Vertical)
                }
            }
        } else {
            TimeInput(state = state)
        }
    }
}

/** Android 优先表盘，桌面优先数字键盘；空间不足时都退回数字输入。 */
internal fun defaultTimeDisplayMode(family: PlatformFamily, dialAvailable: Boolean): TimePickerDisplayMode =
    if (dialAvailable && family == PlatformFamily.Android) TimePickerDisplayMode.Picker
    else TimePickerDisplayMode.Input

private fun timePickerHour(time: String): Int =
    time.substringBefore(':').toIntOrNull()?.let { it % 24 } ?: 0

private fun timePickerMinute(time: String): Int =
    time.substringAfter(':', "0").toIntOrNull()?.coerceIn(0, 59) ?: 0

private fun clockText(hour: Int, minute: Int): String =
    "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
