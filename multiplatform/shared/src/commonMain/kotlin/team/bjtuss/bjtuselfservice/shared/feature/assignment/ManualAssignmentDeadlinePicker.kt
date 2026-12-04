package team.bjtuss.bjtuselfservice.shared.feature.assignment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerLayoutType
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.domain.homework.formatManualAssignmentDeadline
import team.bjtuss.bjtuselfservice.shared.feature.course.IosCompactSchoolDateTimePicker

private const val MILLIS_PER_DAY = 86_400_000L
private enum class DeadlinePart { Date, Time }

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
        TextButton(enabled = enabled && form.time != "24:00", onClick = { onChange(form.date, "24:00") }) {
            Text("设为所选日期的 24:00")
        }
        form.dueEpoch?.let {
            Text(formatManualAssignmentDeadline(it), style = MaterialTheme.typography.bodySmall)
        }
        return
    }

    var part by remember { mutableStateOf<DeadlinePart?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = enabled, onClick = { part = DeadlinePart.Date }) { Text("日期 ${form.date}") }
        OutlinedButton(enabled = enabled, onClick = { part = DeadlinePart.Time }) { Text("时间 ${form.time}") }
    }
    // The controls expand inside the editor sheet. Their drafts are applied only by the corresponding button.
    when (part) {
        DeadlinePart.Date -> {
            val initialMillis = LocalDate.parse(form.date).toEpochDays() * MILLIS_PER_DAY
            val state = rememberDatePickerState(initialSelectedDateMillis = initialMillis, yearRange = 1970..9999)
            DatePicker(state, title = null, headline = null, showModeToggle = false)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = enabled, onClick = { part = null }) { Text("取消选择") }
                TextButton(enabled = enabled && state.selectedDateMillis != null, onClick = {
                    state.selectedDateMillis?.let { millis ->
                        onChange(LocalDate.fromEpochDays((millis / MILLIS_PER_DAY).toInt()).toString(), form.time)
                    }
                    part = null
                }) { Text("使用此日期") }
            }
        }
        DeadlinePart.Time -> {
            val state = rememberTimePickerState(
                initialHour = form.time.substringBefore(':').toInt() % 24,
                initialMinute = form.time.substringAfter(':').toInt(),
                is24Hour = true,
            )
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { TimePicker(state, layoutType = TimePickerLayoutType.Vertical) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = enabled, onClick = { part = null }) { Text("取消选择") }
                TextButton(enabled = enabled, onClick = {
                    onChange(form.date, "24:00")
                    part = null
                }) { Text("使用 24:00（当天结束）") }
                TextButton(enabled = enabled, onClick = {
                    onChange(form.date, "${state.hour.toString().padStart(2, '0')}:${state.minute.toString().padStart(2, '0')}")
                    part = null
                }) { Text("使用钟面时间") }
            }
        }
        null -> Unit
    }
}
