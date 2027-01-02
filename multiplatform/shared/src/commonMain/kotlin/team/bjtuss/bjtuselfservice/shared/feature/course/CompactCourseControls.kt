package team.bjtuss.bjtuselfservice.shared.feature.course

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import team.bjtuss.bjtuselfservice.shared.feature.common.expressiveClick
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleMenuAnchor
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleMenuOption
import team.bjtuss.bjtuselfservice.shared.feature.shell.FlClashChevronBackIcon
import team.bjtuss.bjtuselfservice.shared.feature.shell.appleMenuAnchorHandlesTap
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing

@Composable
internal fun CompactCourseControls(
    scheduleType: CourseScheduleType,
    isOverview: Boolean,
    weekLabel: String,
    weekRange: String?,
    onCurrentWeek: Boolean,
    canPrevious: Boolean,
    canNext: Boolean,
    onToggleScheduleType: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenWeekPicker: () -> Unit,
    onPickDate: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val touch = ExpressiveSpacing.touchTarget
    val pill = ExpressiveCorners.capsule
    val density = LocalDensity.current
    val label = if (isOverview) "概览" else weekLabel
    val weekDescription = listOfNotNull(
        label, weekRange, "本周".takeIf { onCurrentWeek }, "点按前往教学周",
    ).joinToString("，")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 概览的可见胶囊为 136 dp，放大字号时为文字留出更多空间。具体周还要容纳「本周」。
        val preferredMiddle = if (isOverview) {
            maxOf(152.dp, touch * 2 + with(density) { 13.sp.toDp() * 2 } + 16.dp)
        } else {
            maxOf(176.dp, maxWidth / 2)
        }
        val side = ((maxWidth - preferredMiddle) / 2).coerceAtLeast(touch)
        val middle = maxWidth - side * 2
        val dateLabel = when {
            side >= with(density) { 12.sp.toDp() * 4 } + 22.dp -> "前往日期"
            side >= with(density) { 12.sp.toDp() * 2 } + 22.dp -> "日期"
            else -> null
        }
        val weekColor = colors.onPrimaryContainer
        val showCurrent = onCurrentWeek && middle - touch * 2 >= with(density) {
            11.sp.toDp() * 3.5f + 10.sp.toDp() * 2 + 20.dp
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ScheduleTypeMenu(scheduleType, onToggleScheduleType, Modifier.width(side))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                // 胶囊与两侧图标保持留白，箭头仍有完整的 48 dp 点击区域。
                Box(Modifier.matchParentSize().padding(8.dp).background(colors.primaryContainer, pill))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    WeekArrow(canPrevious, true, onPrevious)
                    Row(
                        Modifier.weight(1f)
                            .semantics { contentDescription = weekDescription }
                            .expressiveClick(pill, onOpenWeekPicker, pressSize = ExpressivePressSize.CONTROL),
                        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            label,
                            modifier = Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.titleSmall.copy(letterSpacing = 0.sp),
                            fontWeight = FontWeight.Bold,
                            color = weekColor,
                            autoSize = TextAutoSize.StepBased(9.sp, 13.sp, 0.5.sp),
                            maxLines = 1,
                            softWrap = false,
                        )
                        if (showCurrent) {
                            Text("本周", fontSize = 10.sp, color = weekColor, maxLines = 1)
                        }
                        FlClashChevronBackIcon(Modifier.size(12.dp).rotate(-90f), weekColor)
                    }
                    WeekArrow(canNext, false, onNext)
                }
            }
            Row(
                Modifier.width(side)
                    .semantics { contentDescription = "前往日期" }
                    .expressiveClick(pill, onPickDate, pressSize = ExpressivePressSize.CONTROL),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CalendarIcon(colors.primary)
                if (dateLabel != null) {
                    Text(
                        dateLabel, color = colors.primary, fontWeight = FontWeight.Medium,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, letterSpacing = 0.sp),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekArrow(enabled: Boolean, previous: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(ExpressiveSpacing.touchTarget)
            .semantics { contentDescription = if (previous) "切换到上一个周位" else "切换到下一个周位" }
            .expressiveClick(ExpressiveCorners.capsule, onClick, enabled, pressSize = ExpressivePressSize.CONTROL),
        contentAlignment = Alignment.Center,
    ) {
        FlClashChevronBackIcon(
            Modifier.size(16.dp).rotate(if (previous) 0f else 180f),
            if (enabled) colors.onPrimaryContainer else colors.onPrimaryContainer.copy(alpha = 0.38f),
        )
    }
}

private val scheduleOptions = listOf(
    AppleMenuOption(CourseScheduleType.CURRENT.name, "本学期课表"),
    AppleMenuOption(CourseScheduleType.SELECTION.name, "选课课表"),
)

@Composable
private fun ScheduleTypeMenu(type: CourseScheduleType, onToggle: () -> Unit, modifier: Modifier) {
    var expanded by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val current = type == CourseScheduleType.CURRENT
    val label = if (current) "本学期" else "选课课表"
    val select: (String) -> Unit = { key ->
        expanded = false
        if (key != type.name) onToggle()
    }
    BoxWithConstraints(modifier) {
        val fits = maxWidth >= with(LocalDensity.current) { 12.sp.toDp() * label.length } + 16.dp
        Row(
            Modifier.fillMaxWidth()
                .semantics {
                    contentDescription = "当前为$label，点按切换课表"
                    if (appleMenuAnchorHandlesTap) {
                        customActions = scheduleOptions.map { option ->
                            val suffix = if (option.key == type.name) "，已选中" else ""
                            CustomAccessibilityAction(option.title + suffix) {
                                select(option.key)
                                true
                            }
                        }
                    }
                }
                .expressiveClick(ExpressiveCorners.capsule, { expanded = true }, pressSize = ExpressivePressSize.CONTROL),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                if (fits) label else if (current) "本期" else "选课",
                modifier = Modifier.weight(1f, fill = false),
                color = if (pressed || expanded) colors.primary else colors.onSurface,
                style = MaterialTheme.typography.titleSmall.copy(letterSpacing = 0.sp),
                fontWeight = FontWeight.Bold,
                autoSize = TextAutoSize.StepBased(9.sp, 13.sp, 0.5.sp),
                maxLines = 1,
                softWrap = false,
            )
            FlClashChevronBackIcon(Modifier.size(12.dp).rotate(-90f), colors.onSurfaceVariant)
        }
        AppleMenuAnchor(
            options = scheduleOptions,
            selectedKey = type.name,
            expanded = expanded,
            onDismiss = { expanded = false },
            onSelect = select,
            onPressedChange = { pressed = it },
            modifier = Modifier.matchParentSize(),
        )
    }
}

@Composable
private fun CalendarIcon(tint: Color) {
    Canvas(Modifier.size(16.dp)) {
        val unit = size.minDimension / 18
        val stroke = 1.5f * unit
        drawRoundRect(tint, Offset(2 * unit, 3 * unit), Size(14 * unit, 13 * unit),
            CornerRadius(3 * unit), style = Stroke(stroke))
        drawLine(tint, Offset(2 * unit, 7 * unit), Offset(16 * unit, 7 * unit), stroke)
        for (x in 6..12 step 6) {
            drawLine(tint, Offset(x * unit, 1.5f * unit), Offset(x * unit, 4.5f * unit), stroke, StrokeCap.Round)
        }
    }
}
