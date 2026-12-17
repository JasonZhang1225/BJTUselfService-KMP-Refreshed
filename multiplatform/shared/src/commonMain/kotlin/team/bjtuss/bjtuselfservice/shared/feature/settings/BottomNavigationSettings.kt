package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.layout.heightIn
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.common.expressiveClick
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.feature.shell.*

@Composable
internal fun BottomNavigationSettings(preferences: AppPreferences, model: SettingsScreenModel) {
    val candidates = bottomNavigationCandidates(
        preferences.isPhyVlabEnabled,
        preferences.isPhysicsLabEnabled,
        preferences.isCitelEnabled,
        preferences.aggregateAssignments,
        preferences.pinSettingsInNavigation,
    )
    val maxShortcuts = maxNavigationShortcuts(preferences.pinSettingsInNavigation)
    val selected = navigationShortcuts(preferences)
    // Preview locally while dragging; save the final order on release.
    var order by remember(selected) { mutableStateOf(selected) }
    var dragged by remember(selected) { mutableStateOf<AppSection?>(null) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var limitAttempted by remember(selected) { mutableStateOf(false) }
    val stride = 64.dp
    val stridePx = with(LocalDensity.current) { stride.toPx() }
    val density = LocalDensity.current
    val finishDrag by rememberUpdatedState {
        if (order != selected) model.setBottomNavigationOrder(order.map { it.name })
        order = navigationShortcuts(model.state.value.preferences)
        dragged = null
    }
    val cancelDrag by rememberUpdatedState {
        order = selected
        dragged = null
    }
    val startDrag by rememberUpdatedState { section: AppSection ->
        dragY = order.indexOf(section) * stridePx
        dragged = section
    }
    val dragBy by rememberUpdatedState { section: AppSection, delta: Float ->
        dragY = (dragY + delta).coerceIn(0f, (order.size - 1).coerceAtLeast(0) * stridePx)
        val target = (dragY / stridePx).roundToInt().coerceIn(order.indices)
        val index = order.indexOf(section)
        if (index >= 0 && index != target) {
            order = order.toMutableList().apply { add(target, removeAt(index)) }
        }
    }

    Text("侧栏与底栏", style = MaterialTheme.typography.titleSmall)
    val limitWord = when (maxShortcuts) {
        2 -> "两"
        3 -> "三"
        4 -> "四"
        else -> "$maxShortcuts "
    }
    Text(
        if (preferences.pinSettingsInNavigation) {
            "首页、应用和设置固定显示。最多自选${limitWord}项，长按排序，点减号移出。"
        } else {
            "首页和应用固定显示。最多自选${limitWord}项，长按排序，点减号移出。"
        },
        style = MaterialTheme.typography.bodySmall,
    )
    FixedNavigationRow(AppSection.HOME)
    if (selected.isNotEmpty()) Box(Modifier.fillMaxWidth().height(stride * order.size)) {
        // Stable composition order keeps the gesture alive while rows change slots.
        selected.forEach { section ->
            key(section.name) {
                val active = dragged == section
                val y by animateFloatAsState(
                    targetValue = if (active) dragY else order.indexOf(section) * stridePx,
                    animationSpec = if (active) snap() else spring(stiffness = 700f),
                    label = "bottomNavigationPlacement",
                )
                val lift by animateFloatAsState(if (active) 1f else 0f, label = "bottomNavigationLift")
                BottomNavigationSettingRow(
                    section,
                    modifier = Modifier.offset { IntOffset(0, y.roundToInt()) }
                        .zIndex(if (active || lift > 0f) 1f else 0f)
                        .graphicsLayer {
                            scaleX = 1f + .02f * lift
                            scaleY = 1f + .02f * lift
                            shadowElevation = with(density) { 8.dp.toPx() } * lift
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                        }
                        .semantics {
                            contentDescription = "${section.title}，长按拖动排序"
                            customActions = listOf(
                                CustomAccessibilityAction("上移") { model.moveBottomNavigationItem(section.name, -1) },
                                CustomAccessibilityAction("下移") { model.moveBottomNavigationItem(section.name, 1) },
                                CustomAccessibilityAction("移出导航栏") { model.setBottomNavigationItem(section.name, false); true },
                            )
                        }
                        .pointerInput(section, stridePx) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { startDrag(section) },
                                onDragEnd = { finishDrag() },
                                onDragCancel = { cancelDrag() },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragBy(section, amount.y)
                                },
                            )
                        },
                    highlighted = active,
                ) {
                    IconButton(
                        enabled = dragged == null,
                        onClick = { model.setBottomNavigationItem(section.name, false) },
                        modifier = Modifier.semantics { contentDescription = "移出导航栏：${section.title}" },
                    ) { Text("−", style = MaterialTheme.typography.titleLarge) }
                }
            }
        }
    }

    fixedNavigationTail(preferences.pinSettingsInNavigation).forEach { FixedNavigationRow(it) }
    HorizontalDivider()
    Text("可添加", style = MaterialTheme.typography.titleSmall)
    Text("点一下功能即可加入导航栏。", style = MaterialTheme.typography.bodySmall)
    if (selected.size >= maxShortcuts) {
        Text(
            if (limitAttempted) "已达上限，请先移出一项再添加。" else "已达上限（${selected.size}/$maxShortcuts）。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    candidates.filter { it !in selected }.forEach { section ->
        BottomNavigationSettingRow(
            section,
            modifier = Modifier.semantics { contentDescription = "添加到导航栏：${section.title}" },
            enabled = dragged == null,
            onClick = {
                if (selected.size >= maxShortcuts) limitAttempted = true
                else model.setBottomNavigationItem(section.name, true)
            },
        ) {
            Text(
                "+", style = MaterialTheme.typography.titleLarge,
                color = if (selected.size >= maxShortcuts) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                modifier = Modifier.width(48.dp).wrapContentWidth(),
            )
        }
    }
    val state by model.state.collectAsState()
    if (state.saveFailed) {
        Text("导航栏设置保存失败，请重试。", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun FixedNavigationRow(section: AppSection) {
    BottomNavigationSettingRow(section) {
        Text("固定", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 16.dp))
    }
}

@Composable
private fun BottomNavigationSettingRow(
    section: AppSection,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    Surface(
        color = if (highlighted) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.contentCard,
        shape = shape,
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp)
            .then(if (onClick == null) Modifier else Modifier.expressiveClick(shape, onClick, enabled)),
    ) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CompactTabIcon(section)
            Text(section.title, modifier = Modifier.weight(1f).padding(start = 12.dp))
            trailing()
        }
    }
}
