package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import kotlinx.datetime.LocalDate
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.domain.course.displayScheduleCourseName
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeNowSession
import team.bjtuss.bjtuselfservice.shared.presentation.course.CourseColorCategory
import team.bjtuss.bjtuselfservice.shared.presentation.course.tones
import team.bjtuss.bjtuselfservice.shared.feature.widget.compactWidgetPlace
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole

/**
 * 首页“正在上/下一节”卡片对应的一项日程，交给系统实时活动（iOS 灵动岛、Android 实时动态）显示。
 * 字段与课程小组件快照一致，iOS 宿主按 [id] 在快照里找到同一项；找不到时用这里的内容兜底。
 */
data class LiveActivityTarget(
    val id: String,
    val date: LocalDate,
    val name: String,
    val place: String,
    val teacher: String,
    val startMinute: Int,
    val endMinute: Int,
    /** 课程类别强调色 0xRRGGBB。 */
    val color: Long,
    /** 课程类别（CourseColorCategory.widgetKind）。 */
    val kind: String,
)

/**
 * 实时活动里一项日程的标识：`yyyy-MM-dd|开始分钟|结束分钟|课名`。
 * 与 iOS `courseLiveActivityOccurrenceId`（CourseLiveActivityAttributes.swift）同一格式，改一边要同步另一边。
 */
fun liveActivityOccurrenceId(date: LocalDate, startMinute: Int, endMinute: Int, name: String): String =
    "$date|$startMinute|$endMinute|$name"

/** 课名、地点与课程小组件快照（buildCourseWidgetSnapshot）同一规则，保证两边的 [LiveActivityTarget.id] 相同。 */
internal fun HomeNowSession.liveActivityTarget(date: LocalDate, category: CourseColorCategory): LiveActivityTarget {
    val name = displayScheduleCourseName(course.courseName.trim())
    return LiveActivityTarget(
        id = liveActivityOccurrenceId(date, startMinutes, endMinutes, name),
        date = date,
        name = name,
        place = compactWidgetPlace(course.coursePlace),
        teacher = course.courseTeacher.trim(),
        startMinute = startMinutes,
        endMinute = endMinutes,
        color = category.tones.accent,
        kind = category.widgetKind,
    )
}

/**
 * 卡片状态胶囊下方的 Live 按钮：点开菜单可重新开启或关闭这一项的实时活动；课前 10 或 20 分钟（菜单里选）会自动出现。
 * iOS 为实时活动（灵动岛），Android 16+ 为实时动态（Live Updates）；其余平台不占位置。
 */
@Composable
internal expect fun LiveActivityButton(target: LiveActivityTarget, modifier: Modifier = Modifier)

/**
 * 实时活动要先授权的平台（Android 的通知权限）在首次进入主界面时说明一次用途；
 * 已授权、问过或不需要授权的平台（iOS 实时活动不依赖通知权限）返回 null。
 * 由壳层排进启动弹窗队列，排在版本说明之后，不与其它弹窗叠在一起。
 */
@Composable
internal expect fun rememberLiveActivityPermissionIntro(): LiveActivityPermissionIntro?

internal class LiveActivityPermissionIntro(val onAllow: () -> Unit, val onLater: () -> Unit)

@Composable
internal fun LiveActivityPermissionIntroDialog(intro: LiveActivityPermissionIntro) {
    AppleAlert(
        title = "允许通知，显示课程实时动态",
        message = "上课前，交大自由行会在状态栏和通知栏顶部显示下一节课的倒计时，上课时显示距下课还有多久。\n\n" +
            "这需要通知权限，只用于实时动态，不会推送其他消息。之后也可以在首页课程卡片的 Live 菜单里开启或关闭。",
        actions = listOf(
            AppleAlertAction("暂不", AppleAlertRole.Cancel, onClick = intro.onLater),
            AppleAlertAction("允许", onClick = intro.onAllow),
        ),
        onDismissRequest = intro.onLater,
    )
}

/**
 * Live 胶囊的外观：与卡片上的“下一节/正在上”状态胶囊同高同形，图标为无线电波。
 * 开启时用课程类别色（同“正在上”），未开启时用中性灰（同“下一节”）。按下时整体变淡。
 */
@Composable
internal fun LiveActivityChip(
    active: Boolean,
    accent: Color,
    pressed: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val label = MaterialTheme.typography.labelSmall
    // 与状态胶囊里一行 labelSmall 文字等高，随系统字号一起缩放。
    val lineHeight = with(LocalDensity.current) {
        (if (label.lineHeight.isSpecified) label.lineHeight else 16.sp).toDp()
    }
    val tint = if (active) accent else scheme.onSurfaceVariant
    Surface(
        modifier = modifier.alpha(if (pressed) 0.55f else 1f),
        shape = RoundedCornerShape(999.dp),
        color = if (active) accent.copy(alpha = 0.16f) else scheme.controlSurface,
    ) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), contentAlignment = Alignment.Center) {
            RadioWavesIcon(tint, Modifier.size(width = lineHeight * 1.5f, height = lineHeight))
        }
    }
}

/** 中心圆点 + 左右各两道弧，对应 SF Symbol `dot.radiowaves.left.and.right`。 */
@Composable
private fun RadioWavesIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val h = size.height
        val center = Offset(size.width / 2f, h / 2f)
        val stroke = Stroke(width = h * 0.1f, cap = StrokeCap.Round)
        drawCircle(tint, radius = h * 0.12f, center = center)
        listOf(h * 0.3f, h * 0.48f).forEach { radius ->
            val topLeft = Offset(center.x - radius, center.y - radius)
            val arcSize = Size(radius * 2, radius * 2)
            drawArc(tint, startAngle = -40f, sweepAngle = 80f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
            drawArc(tint, startAngle = 140f, sweepAngle = 80f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
        }
    }
}
