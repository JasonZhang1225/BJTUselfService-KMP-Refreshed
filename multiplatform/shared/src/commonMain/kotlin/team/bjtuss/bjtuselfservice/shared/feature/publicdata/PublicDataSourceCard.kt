package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import team.bjtuss.bjtuselfservice.shared.domain.time.displayTimeZone
import team.bjtuss.bjtuselfservice.shared.feature.common.expressivePress
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * 设置页公开数据源摘要、历史公告与校历明细。活动主题公告在首页按生效时间展示。
 *
 * - 展示最近成功时间、刷新中状态与失败原因；失败时保留上次有效内容继续展示；
 * - 公告列表支持点击查看完整详情，即使已在首页关闭/已读，仍可在此随时查阅；
 * - 正文只作为纯文本渲染，不加载或执行任何远程代码。
 */
@Composable
internal fun PublicDataSourceCard(
    state: PublicDataState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    nowInstant: Instant? = null,
    timeZone: TimeZone = displayTimeZone(),
    onMarkAnnouncementRead: (String) -> Unit = {},
    onMarkAnnouncementsRead: (Collection<String>) -> Unit = {},
    onOpenExternalUrl: ((String) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val effectiveNow = nowInstant ?: remember { Clock.System.now() }
    val currentYear = remember(effectiveNow, timeZone) { effectiveNow.toLocalDateTime(timeZone).year }
    val sortedAnnouncements = remember(state.announcements) {
        sortPublicDataAnnouncements(state.announcements)
    }
    var selectedAnnouncementKey by remember { mutableStateOf<String?>(null) }

    selectedAnnouncementKey?.let { key ->
        if (sortedAnnouncements.isNotEmpty()) {
            PublicDataAnnouncementSheet(
                announcements = sortedAnnouncements,
                initialAnnouncementKey = key,
                readIds = state.readAnnouncementIds,
                expanded = expanded,
                nowInstant = effectiveNow,
                timeZone = timeZone,
                onMarkRead = onMarkAnnouncementRead,
                onMarkAllRead = onMarkAnnouncementsRead,
                onOpenExternalUrl = onOpenExternalUrl,
                onDismiss = { selectedAnnouncementKey = null },
            )
        } else {
            selectedAnnouncementKey = null
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(ExpressiveCorners.group),
        color = colors.contentCard,
        contentColor = colors.onSurface,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        "公开数据源",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                FilledTonalButton(
                    onClick = onRefresh,
                    enabled = !state.isRefreshing,
                ) {
                    Text(if (state.isRefreshing) "刷新中…" else "刷新")
                }
            }
            Text(
                state.payload?.summary() ?: "公告、校历日期与活动主题",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "由社区维护。校历日期包括放假、调休和校园活动当日，具体安排以学校通知为准。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            state.lastSuccessAtEpochSeconds?.let {
                Text(formatLastSuccessText(it), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            state.failureReason?.takeIf { !state.isRefreshing }?.let { reason ->
                Text(
                    text = if (state.hasContent) {
                        "刷新失败：$reason（已保留上次有效内容）"
                    } else {
                        "刷新失败：$reason"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            }
            val payload = state.payload
            if (payload == null) {
                if (!state.isRefreshing && state.failureReason == null) Text("点按“刷新”获取公开内容。")
                return@Column
            }
            if (sortedAnnouncements.isNotEmpty()) {
                PublicDataSectionHeader(title = "公告", count = "${sortedAnnouncements.size} 条")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sortedAnnouncements.forEach { announcement ->
                        val key = announcement.stableReadKey()
                        val isRead = key in state.readAnnouncementIds
                        val isExpired = !isAnnouncementActiveAt(announcement, effectiveNow)
                        PublicDataAnnouncementItem(
                            announcement = announcement,
                            isRead = isRead,
                            isExpired = isExpired,
                            currentYear = currentYear,
                            timeZone = timeZone,
                            onClick = { selectedAnnouncementKey = key },
                        )
                    }
                }
            }
            if (payload.holidays.isNotEmpty()) {
                PublicDataSectionHeader(title = "校历日期", count = "${payload.holidays.size} 项")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    payload.holidays.forEach { holiday ->
                        PublicDataHolidayItem(holiday)
                    }
                }
            }
        }
    }
}

@Composable
private fun PublicDataSectionHeader(title: String, count: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        Text(
            count,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun PublicDataAnnouncementItem(
    announcement: PublicDataAnnouncement,
    isRead: Boolean,
    isExpired: Boolean,
    currentYear: Int,
    timeZone: TimeZone,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val source = remember(announcement.stableReadKey()) { MutableInteractionSource() }
    val publishedText = formatAnnouncementTime(announcement.publishedAt, currentYear, timeZone)
    val expiresText = formatAnnouncementTime(announcement.expiresAt, currentYear, timeZone)
    val statusLabel = when {
        isExpired -> "已过期"
        isRead -> "已读"
        else -> "未读"
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(
                role = Role.Button,
                interactionSource = source,
                indication = null,
                onClick = onClick,
            )
            .expressivePress(source, shape, ExpressivePressSize.ROW),
        shape = shape,
        color = colors.nestedSurface,
        contentColor = colors.onSurface,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    announcement.title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isRead || isExpired) FontWeight.Normal else FontWeight.Medium,
                    color = if (isExpired) colors.onSurfaceVariant else colors.onSurface,
                )
                AnnouncementStatusTag(
                    label = statusLabel,
                    container = if (!isRead && !isExpired) colors.primaryContainer else colors.controlSurface,
                    content = if (!isRead && !isExpired) colors.onPrimaryContainer else colors.onSurfaceVariant,
                )
            }
            if (announcement.body.isNotBlank()) {
                Text(
                    announcement.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (publishedText != null || expiresText != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    publishedText?.let {
                        Text("发布 $it", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    }
                    expiresText?.let {
                        Text("有效至 $it", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun PublicDataHolidayItem(holiday: PublicDataHoliday) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        PublicDataCapsule(
            label = holiday.date,
            container = colors.controlSurface,
            content = colors.onSurfaceVariant,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                holiday.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
            val detail = buildList {
                add(holiday.kindLabel())
                holiday.note.takeIf(String::isNotBlank)?.let(::add)
            }.joinToString(" · ")
            Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun PublicDataCapsule(
    label: String,
    container: Color,
    content: Color,
) {
    Surface(
        shape = ExpressiveCorners.capsule,
        color = container,
        contentColor = content,
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
