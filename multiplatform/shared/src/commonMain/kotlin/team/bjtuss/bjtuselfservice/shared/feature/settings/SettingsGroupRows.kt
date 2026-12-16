package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardRow
import team.bjtuss.bjtuselfservice.shared.feature.common.expressiveToggle
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardOuterRadius
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardShape
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard

/**
 * 设置页的一行：组内行由 [GroupedCardRow] 连接（外 24.dp、内 4→10.dp、2.dp 缝隙），
 * 整行浮在 `pageCanvas` 上的 [contentCard] 纸面里。
 */
internal class SettingsRow(
    val key: String,
    val onClick: (() -> Unit)? = null,
    /** 内容按组内位置取连接形状：首项只放大顶侧角，末项只放大底侧角。 */
    val content: @Composable (GroupedCardPosition) -> Unit,
)

/** 分组标题：小号字，靠内容左缘 4.dp，与上方组留出呼吸。 */
@Composable
internal fun SettingsGroupLabel(text: String) {
    Text(
        text,
        modifier = Modifier.padding(start = 4.dp, top = 2.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun SettingsGroup(rows: List<SettingsRow>) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ExpressiveSpacing.connection),
    ) {
        rows.forEachIndexed { index, row ->
            key(row.key) {
                GroupedCardRow(
                    position = groupedCardPosition(index, rows.size),
                    color = MaterialTheme.colorScheme.contentCard,
                    onClick = row.onClick,
                ) {
                    row.content(groupedCardPosition(index, rows.size))
                }
            }
        }
    }
}

/** 动作行内容：标题 + 说明 + 右侧箭头；破坏性动作只用错误色文字，不铺整块错误底。 */
@Composable
internal fun SettingsActionContent(
    title: String,
    detail: String? = null,
    destructive: Boolean = false,
    showChevron: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = if (destructive) colors.error else colors.onSurface,
            )
            if (!detail.isNullOrBlank()) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        if (showChevron) SettingsChevron(if (destructive) colors.error else colors.onSurfaceVariant)
    }
}

/**
 * 开关行内容：固定 ≥48.dp 触区，整行走 [expressiveToggle]
 * （零矩形水波纹 + 与所在分组卡同形的状态层），右侧 [Switch] 只承担视觉。
 */
@Composable
internal fun SettingsSwitchContent(
    position: GroupedCardPosition,
    title: String,
    detail: String?,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val shape = groupedCardShape(position, groupedCardOuterRadius(position), ExpressiveCorners.connection)
    Row(
        modifier = Modifier.fillMaxWidth()
            .expressiveToggle(checked, shape, Role.Switch, enabled) { onCheckedChange(it) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (!detail.isNullOrBlank()) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        trailing ?: Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
internal fun SettingsChevron(color: Color) {
    Canvas(Modifier.size(16.dp)) {
        val x = size.width
        val y = size.height
        val path = Path().apply {
            moveTo(x * .36f, y * .22f)
            lineTo(x * .64f, y * .50f)
            lineTo(x * .36f, y * .78f)
        }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
