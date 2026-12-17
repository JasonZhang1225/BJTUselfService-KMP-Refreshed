package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.feature.shell.*

@Composable
internal fun NavigationGuideSheet(
    model: SettingsScreenModel,
    layout: NavigationLayout,
    physicsLabConfigured: Boolean,
    onFinish: () -> Unit,
    platform: PlatformFamily = currentPlatform().family,
) {
    val state by model.state.collectAsState()
    val preferences = state.preferences.navigationGuidePreferences(physicsLabConfigured)
    val candidates = applicationSections(preferences)
    val limit = layout.shortcutLimit(preferences.pinSettingsInNavigation)
    // Windows 宽窄窗共用一份草稿，缩窄时只编辑前几个位置。
    val fullLayout = if (layout == NavigationLayout.WINDOWS_BAR) NavigationLayout.WINDOWS_SIDEBAR else layout
    val initial = navigationShortcuts(preferences, fullLayout)
    var draft by remember(model, initial) { mutableStateOf(initial) }
    val selected = draft.take(limit ?: draft.size)
    var saveFailed by remember(model) { mutableStateOf(false) }
    val atLimit = limit != null && selected.size >= limit
    val title = if (layout == NavigationLayout.WINDOWS_SIDEBAR) "自定义侧栏与底栏" else "自定义底栏"
    fun confirm() {
        if (draft == initial || model.saveNavigationGuide(draft, fullLayout, physicsLabConfigured)) {
            onFinish()
        } else {
            saveFailed = true
        }
    }

    val body: @Composable ColumnScope.() -> Unit = {
        val colors = MaterialTheme.colorScheme
        val scroll = Modifier.fillMaxWidth().sheetBodyScroll(rememberScrollState())
        Column(
            if (platform == PlatformFamily.MacOS) scroll else scroll.sheetScrollContentPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val fixed = if (preferences.pinSettingsInNavigation) "首页、应用和设置" else "首页和应用"
            Text("${fixed}固定显示。以后可在「设置」→「侧栏与底栏」中调整。",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            val count = if (limit == null) "已选 ${selected.size} 项" else "已选 ${selected.size} / $limit"
            Text(count, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            if (selected.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    selected.forEach { item ->
                        FilterChip(
                            selected = true,
                            onClick = { draft = draft - item },
                            label = { Text(item.title) },
                            trailingIcon = { Text("×") },
                            modifier = Modifier.semantics { contentDescription = "移出导航栏：${item.title}" },
                        )
                    }
                }
            }
            if (limit == null) {
                val visible = NavigationLayout.WINDOWS_BAR.shortcutLimit(preferences.pinSettingsInNavigation)
                Text("侧栏显示全部已选功能，窄窗底栏显示前 $visible 项。",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Text(if (atLimit) "已选满。点上方的 × 移出一项，再添加其他功能。" else "点选下方功能，按点选顺序排列。",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                candidates.filterNot { it in selected }.forEach { item ->
                    FilterChip(
                        selected = false,
                        enabled = !atLimit,
                        onClick = {
                            if (item !in draft && (limit == null || draft.size < limit)) draft = draft + item
                        },
                        label = { Text(item.title) },
                    )
                }
            }
            if (saveFailed) Text("导航栏设置保存失败，请重试。", color = colors.error)
        }
    }
    if (platform == PlatformFamily.Android) {
        AppleSheet(
            title = title, confirmLabel = "完成", onConfirm = ::confirm,
            dismissLabel = "跳过", onDismissRequest = onFinish, content = body,
        )
    } else {
        AppleSheetOrAlert(
            title = title, confirmLabel = "完成", onConfirm = ::confirm,
            dismissLabel = "跳过", onDismissRequest = onFinish, content = body,
        )
    }
}
