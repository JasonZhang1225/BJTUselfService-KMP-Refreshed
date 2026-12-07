package team.bjtuss.bjtuselfservice.shared.feature.home

import team.bjtuss.bjtuselfservice.shared.domain.home.countdownLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.course.displayScheduleCourseName
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeNowSession
import team.bjtuss.bjtuselfservice.shared.domain.home.pickHomeNowSessions
import team.bjtuss.bjtuselfservice.shared.domain.time.displaySchoolClockText
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardRow
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseDetailContent
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetBodyScroll
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.presentation.course.courseCategoryAccent
import team.bjtuss.bjtuselfservice.shared.presentation.course.courseColorCategory

@Composable
internal fun rememberHomeSchoolTime(initialTime: Instant, timeZone: TimeZone): LocalDateTime {
    var now by remember(initialTime, timeZone) { mutableStateOf(initialTime.toLocalDateTime(timeZone)) }
    LaunchedEffect(initialTime, timeZone) {
        while (true) {
            delay(30_000)
            now = Clock.System.now().toLocalDateTime(timeZone)
        }
    }
    return now
}

@Composable
internal fun HomeNowSection(sessions: List<HomeNowSession>, now: LocalDateTime) {
    val schedule = LocalHomeSchedule.current
    var selected by remember { mutableStateOf<Course?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(ExpressiveSpacing.group)) {
        val first = sessions.first()
        val category = courseColorCategory(first.course, schedule.courseTypesByCode)
        val liveTarget = remember(first, now.date, category) { first.liveActivityTarget(now.date, category) }
        val colors = MaterialTheme.colorScheme
        Surface(
            onClick = { selected = first.course },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(ExpressiveCorners.anchor),
            color = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer,
        ) {
            BoxWithConstraints(Modifier.padding(16.dp)) {
                val countdown = first.countdownLabel(now.hour * 60 + now.minute)
                val compact = maxWidth / LocalDensity.current.fontScale < 290.dp
                // 倒计时始终排成一行：宽度不够时缩字号，绝不换行（“还剩 1 小时 42 / 分”会很丑）。
                val countdownMax = MaterialTheme.typography.displaySmallEmphasized.fontSize * 1.35f
                val countdownMin = MaterialTheme.typography.headlineSmallEmphasized.fontSize
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // 实时活动纸片正好落在锚点卡右下角：与标题行右对齐、占一个 60.dp 槽位，
                    // 标题文字单独一行排（不再与右上角的状态胶囊挤在同一行）。
                    Box(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    countdown,
                                    Modifier.weight(1f),
                                    style = if (compact) MaterialTheme.typography.headlineMediumEmphasized
                                        else MaterialTheme.typography.displaySmallEmphasized,
                                    maxLines = 1,
                                    softWrap = false,
                                    autoSize = TextAutoSize.StepBased(
                                        minFontSize = countdownMin,
                                        maxFontSize = countdownMax,
                                    ),
                                )
                                SessionStatus(first)
                            }
                        }
                        LiveActivityButton(
                            liveTarget,
                            Modifier.align(Alignment.BottomEnd).offset(x = 12.dp, y = 12.dp),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.size(8.dp).background(courseCategoryAccent(category), ExpressiveCorners.capsule))
                        Text(first.course.scheduleTitle(), style = MaterialTheme.typography.titleLargeEmphasized)
                    }
                    SessionDetails(first, now.date)
                }
            }
        }
        if (sessions.size > 1) {
            Column(verticalArrangement = Arrangement.spacedBy(ExpressiveSpacing.connection)) {
                sessions.drop(1).forEachIndexed { index, session ->
                    val rowCategory = courseColorCategory(session.course, schedule.courseTypesByCode)
                    val target = remember(session, now.date, rowCategory) { session.liveActivityTarget(now.date, rowCategory) }
                    GroupedCardRow(groupedCardPosition(index, sessions.size - 1), onClick = { selected = session.course }) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(8.dp).background(courseCategoryAccent(rowCategory), ExpressiveCorners.capsule))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(session.course.scheduleTitle(), style = MaterialTheme.typography.titleMedium)
                                SessionDetails(session, now.date)
                            }
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                SessionStatus(session)
                                LiveActivityButton(target)
                            }
                        }
                    }
                }
            }
        }
    }
    selected?.let { course ->
        AppleSheet(onDismissRequest = { selected = null }, title = "课程详情") {
            val scroll = rememberScrollState()
            CourseDetailContent(
                course, schedule.staggeredClassTimes,
                Modifier.fillMaxWidth().sheetBodyScroll(scroll)
                    .padding(horizontal = 24.dp, vertical = 8.dp).padding(bottom = 20.dp),
                schoolDate = now.date,
            )
        }
    }
}

private fun Course.scheduleTitle() = displayScheduleCourseName(courseName).ifBlank { courseName }

@Composable
private fun SessionDetails(session: HomeNowSession, date: LocalDate) {
    val style = MaterialTheme.typography.bodyMedium
    val place = wrapFriendlyPlace(session.course.coursePlace)
    if (place.isNotBlank()) Text(place, style = style)
    val details = listOf(session.course.courseTeacher.trim(), displaySchoolClockText(session.timeRange, date))
        .filter(String::isNotBlank).joinToString(" · ")
    if (details.isNotBlank()) Text(details, style = style)
}

@Composable
private fun SessionStatus(session: HomeNowSession) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = ExpressiveCorners.capsule,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
    ) {
        Text(
            when {
                session.ongoing -> "进行中"
                session.isLab -> "下一场"
                else -> "下一节"
            },
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** 校区/楼宇/教室拆开，方便窄屏换行。 */
internal fun wrapFriendlyPlace(place: String): String {
    val parts = place.split(Regex("[,，]")).map(String::trim).filter { it.isNotBlank() }
    return if (parts.size >= 2) parts.reversed().joinToString(" · ") else place.trim()
}
