package team.bjtuss.bjtuselfservice.shared.feature.assignment

import team.bjtuss.bjtuselfservice.shared.feature.common.LocalExpressiveDetailPane
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.SemanticRole
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberSemanticTone

/**
 * 四类作业二级详情页（手动作业 / 课程平台 / 物理在线 / CITEL）共用的 M3 Expressive 详情层级：
 * 顶部摘要 Hero 卡 → 明亮 `contentCard` 正文与附件分组卡 → 清晰一致的操作按钮区。
 */

/** 详情页顶部摘要 Hero 卡：课程小标 → 强调标题 → 来源胶囊 + 独立语义状态胶囊 → 醒目截止时间行。 */
@Composable
internal fun AssignmentDetailHeroCard(
    courseLabel: String,
    title: String,
    sourceLabel: String,
    statusLabel: String,
    statusRole: SemanticRole?,
    deadlineLabel: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val inDetailPane = LocalExpressiveDetailPane.current
    val background = colors.contentCard
    val tone = statusRole?.let { rememberSemanticTone(it, background) }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(ExpressiveCorners.anchor),
        color = if (inDetailPane) Color.Transparent else background,
        contentColor = colors.onSurface,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                courseLabel.ifBlank { "未指定课程" },
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = colors.onSurfaceVariant,
            )
            Text(title, style = MaterialTheme.typography.headlineSmallEmphasized)
            subtitle?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            // 来源与状态严格解耦：来源是中性标签，状态走独立交通灯语义胶囊。
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AssignmentDetailCapsule(
                    label = sourceLabel,
                    container = colors.controlSurface,
                    content = colors.onSurfaceVariant,
                )
                if (tone != null) {
                    AssignmentDetailCapsule(
                        label = statusLabel,
                        container = tone.container,
                        content = tone.onContainer,
                    )
                } else {
                    AssignmentDetailCapsule(
                        label = statusLabel,
                        container = colors.controlSurface,
                        content = colors.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "截止",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant,
                )
                Text(deadlineLabel, style = MaterialTheme.typography.titleLargeEmphasized)
            }
        }
    }
}

@Composable
private fun AssignmentDetailCapsule(
    label: String,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color,
) {
    Surface(shape = ExpressiveCorners.capsule, color = container, contentColor = content) {
        Text(
            label,
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** 详情页正文 / 附件 / 提交信息分组卡：统一 `titleSmall` 标签、16.dp 内边距与可选文本选择。 */
@Composable
internal fun AssignmentDetailSectionCard(
    title: String,
    modifier: Modifier = Modifier,
    selectable: Boolean = false,
    nestedInPane: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val inDetailPane = LocalExpressiveDetailPane.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(ExpressiveCorners.group),
        color = when {
            !inDetailPane -> colors.contentCard
            nestedInPane -> colors.nestedSurface
            else -> Color.Transparent
        },
        contentColor = colors.onSurface,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = colors.onSurfaceVariant,
            )
            if (selectable) SelectionContainer { Column(content = content) } else content()
        }
    }
}

/** 详情页操作按钮区：主操作实心全圆角、次操作 tonal/outlined，危险操作独立分隔并走系统警告框确认。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssignmentDetailActionBar(
    modifier: Modifier = Modifier,
    primary: (@Composable () -> Unit)? = null,
    secondary: List<@Composable () -> Unit> = emptyList(),
    destructive: (@Composable () -> Unit)? = null,
) {
    if (primary == null && secondary.isEmpty() && destructive == null) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            primary?.invoke()
            secondary.forEach { it() }
        }
        destructive?.let { action ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { action() }
        }
    }
}

/** 主操作：实心 `Button`（全圆角，按下允许 Expressive 形变）。 */
@Composable
internal fun AssignmentDetailPrimaryButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier) { Text(label) }
}

/** 次操作：`FilledTonalButton`。 */
@Composable
internal fun AssignmentDetailTonalButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilledTonalButton(onClick = onClick, enabled = enabled, modifier = modifier) { Text(label) }
}

/** 低强调次操作：`OutlinedButton`。 */
@Composable
internal fun AssignmentDetailOutlinedButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier) { Text(label) }
}

/** 危险操作：先经 `AppleAlert`（Destructive + Cancel）确认，按钮文字写明后果。 */
@Composable
internal fun AssignmentDetailDestructiveButton(
    label: String,
    confirmTitle: String,
    confirmMessage: String,
    enabled: Boolean,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirming by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = { confirming = true },
        enabled = enabled,
        modifier = modifier,
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.error,
        ),
    ) { Text(label) }
    if (confirming) {
        AppleAlert(
            title = confirmTitle,
            message = confirmMessage,
            actions = listOf(
                AppleAlertAction("取消", AppleAlertRole.Cancel, onClick = { confirming = false }),
                AppleAlertAction(label, AppleAlertRole.Destructive, onClick = {
                    confirming = false
                    onConfirm()
                }),
            ),
            onDismissRequest = { confirming = false },
        )
    }
}
