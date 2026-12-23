package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard

internal const val APPLICATION_HIDDEN_SHEET_TITLE = "已隐藏的应用"

/**
 * 顶栏右上角「更多（三点）」→「已隐藏」打开的内容弹层：
 * 列出全部已隐藏的应用入口，每项可一键恢复；标题栏左侧提供「全部恢复」。
 */
@Composable
internal fun ApplicationHiddenApplicationsSheet(
    hiddenTiles: List<ApplicationTileSpec>,
    onDismissRequest: () -> Unit,
    onRestore: (String) -> Unit,
    onRestoreAll: () -> Unit,
) {
    AppleSheet(
        onDismissRequest = onDismissRequest,
        title = APPLICATION_HIDDEN_SHEET_TITLE,
        fitContentHeight = true,
        confirmLabel = if (hiddenTiles.isNotEmpty()) "全部恢复" else null,
        confirmEnabled = hiddenTiles.isNotEmpty(),
        onConfirm = if (hiddenTiles.isNotEmpty()) onRestoreAll else null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (hiddenTiles.isEmpty()) {
                Text(
                    text = "没有已隐藏的应用。在应用页点右上角「编辑」，再点卡片右上角的隐藏按钮即可收起不常用的入口。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                )
            } else {
                hiddenTiles.forEach { spec ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(ExpressiveCorners.group),
                        color = MaterialTheme.colorScheme.contentCard,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            ApplicationTileGlyph(spec)
                            Text(
                                text = spec.title,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(
                                onClick = { onRestore(spec.id) },
                                modifier = Modifier.semantics { contentDescription = "恢复${spec.title}" },
                            ) { Text("恢复") }
                        }
                    }
                }
            }
        }
    }
}
