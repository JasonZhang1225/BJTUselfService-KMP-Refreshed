package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface

/**
 * 设置页「公开信息」分组的公开数据源卡片：公告 + 节假日（只读原型）。
 *
 * - 来源胶囊清晰区分「官方发布」与「非官方 · 社区整理」，非官方附风险提示；
 * - 展示最近成功时间、刷新中状态与失败原因；失败时保留上次有效内容继续展示；
 * - 正文只作为纯文本渲染，不加载或执行任何远程代码。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PublicDataSourceCard(
    state: PublicDataState,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val origin = state.origin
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
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        PublicDataCapsule(
                            label = "公告与节假日",
                            container = colors.controlSurface,
                            content = colors.onSurfaceVariant,
                        )
                        PublicDataCapsule(
                            label = origin.label,
                            container = when (origin) {
                                PublicDataOrigin.OFFICIAL -> colors.primaryContainer
                                PublicDataOrigin.COMMUNITY -> colors.tertiaryContainer
                            },
                            content = when (origin) {
                                PublicDataOrigin.OFFICIAL -> colors.onPrimaryContainer
                                PublicDataOrigin.COMMUNITY -> colors.onTertiaryContainer
                            },
                        )
                    }
                }
                FilledTonalButton(
                    onClick = onRefresh,
                    enabled = !state.isRefreshing,
                ) {
                    Text(if (state.isRefreshing) "刷新中…" else "刷新")
                }
            }
            Text(
                origin.notice,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                formatLastSuccessText(state.lastSuccessAtEpochSeconds),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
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
                Text(
                    "尚未获取公告与节假日，点按“刷新”读取公开数据。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                return@Column
            }
            if (payload.announcements.isNotEmpty()) {
                PublicDataSectionHeader(title = "公告", count = "${payload.announcements.size} 条")
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    payload.announcements.forEach { announcement ->
                        PublicDataAnnouncementItem(announcement)
                    }
                }
            }
            if (payload.holidays.isNotEmpty()) {
                PublicDataSectionHeader(title = "节假日", count = "${payload.holidays.size} 项")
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
private fun PublicDataAnnouncementItem(announcement: PublicDataAnnouncement) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            announcement.title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = colors.onSurface,
        )
        if (announcement.body.isNotBlank()) {
            Text(
                announcement.body,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        val meta = buildList {
            announcement.publishedAt.takeIf(String::isNotBlank)?.let { add("发布 $it") }
            announcement.expiresAt?.takeIf(String::isNotBlank)?.let { add("有效至 $it") }
        }.joinToString(" · ")
        if (meta.isNotBlank()) {
            Text(meta, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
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
