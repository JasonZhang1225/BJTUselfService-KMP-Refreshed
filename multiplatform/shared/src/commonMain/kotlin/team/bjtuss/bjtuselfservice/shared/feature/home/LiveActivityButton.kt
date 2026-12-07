package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
 * 首页课程卡右下角的实时活动按钮：一枚 Material 3 Expressive 饼干形纸片，按下有弹簧回弹，
 * 点开菜单可重新开启或关闭这一项的实时活动；课前 10 或 20 分钟（菜单里选）会自动出现。
 * iOS 为实时活动（灵动岛），Android 16+ 为实时动态（Live Updates）；其余平台不占位置。
 *
 * 摆放由调用方决定（`Modifier.align(Alignment.BottomEnd)`），这个按钮自身只是那块纸片。
 */
@Composable
internal expect fun LiveActivityButton(target: LiveActivityTarget, modifier: Modifier = Modifier)

/**
 * 实时活动按钮的「饼干纸片」外观（四端共用）：不开启时是当前色卡里的中性纸片，
 * 开启后填成课程类别色。只画视觉，不带任何点击或语义——按压缩放由调用方的
 * `expressivePress` 负责，点击/菜单由各平台的原生实现负责。
 *
 * 形状取 `MonetShapeFamily.COOKIE`（MD3 `MaterialShapes.Cookie12Sided`）的静止形，
 * 与 FlClash 主页「看是/暂停」圆钮同一种“整块纸片 + 中心图形”的构图。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LiveActivityPaper(
    active: Boolean,
    accent: Color,
    pressed: Boolean,
    modifier: Modifier = Modifier,
    paperSize: Dp = LiveActivityPaperSize,
) {
    val scheme = MaterialTheme.colorScheme
    val ink by animateColorAsState(
        if (active) accent else scheme.onSurfaceVariant,
        label = "live paper ink",
    )
    val fill = if (active) accent else scheme.controlSurface
    val onFill = if (active) scheme.onPrimary else ink
    // `MaterialShapes` 的图形是 @Composable getter，路径必须在组合期取一次。
    val cookie = MaterialShapes.Cookie12Sided.toPath()
    Canvas(modifier.size(paperSize)) {
        // `MaterialShapes.*.toPath()` 返回的是 0..1 归一化路径（实测 getBounds() = (0,0,1,1)），
        // 不是 100×100 设计稿。因此缩放系数就是目标边长本身，并且 pivot 取 Zero（缩放前坐标），
        // 再靠外层 translate 居中。写错这两处会得到一张空白图。
        val edge = size.minDimension
        val grow = if (pressed) 0.92f else 1f
        translate((size.width - edge) / 2f, (size.height - edge) / 2f) {
            scale(edge * grow, edge * grow, pivot = Offset.Zero) {
                drawPath(cookie, fill)
            }
        }
        // 中心图形：进行中画两道竖条（pause），待机画无线波纹（play 位的动作含义）。
        val graphEdge = edge * 0.40f
        val cx = size.width / 2f
        val cy = size.height / 2f
        if (active) {
            val barWidth = graphEdge * 0.26f
            listOf(-1f, 1f).forEach { side ->
                val barCx = cx + side * graphEdge * 0.26f
                drawRoundRect(
                    color = onFill,
                    topLeft = Offset(barCx - barWidth / 2f, cy - graphEdge / 2f),
                    size = Size(barWidth, graphEdge),
                    cornerRadius = CornerRadius(barWidth / 2f),
                )
            }
        } else {
            drawRadioWaves(ink, Offset(cx, cy), graphEdge)
        }
    }
}

/** 中心圆点 + 左右各两道弧，对应 SF Symbol `dot.radiowaves.left.and.right`。 */
private fun DrawScope.drawRadioWaves(tint: Color, center: Offset, edge: Float) {
    val stroke = Stroke(width = edge * 0.13f, cap = StrokeCap.Round)
    drawCircle(tint, radius = edge * 0.14f, center = center)
    listOf(edge * 0.30f, edge * 0.50f).forEach { radius ->
        val topLeft = Offset(center.x - radius, center.y - radius)
        val arcSize = Size(radius * 2, radius * 2)
        drawArc(tint, -42f, 84f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
        drawArc(tint, 138f, 84f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
    }
}

/** 饼干的视觉边长；触区由调用方的 48.dp 槽位保证（DESIGN §6）。 */
internal val LiveActivityPaperSize = 52.dp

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
