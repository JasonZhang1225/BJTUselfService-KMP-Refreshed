package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.time.Instant
import kotlinx.datetime.toLocalDateTime
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatConfig
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRuleOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRuleRecord
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatViolationSummary
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AppleSegmentedControl
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveStatusIndicator
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppErrorBanner
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleWideDialog
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.SemanticRole
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberSemanticTone

private const val RulePanelTitle = "违约与取消记录"
private const val RulePanelWideDescription = "违约与取消记录弹窗"

/**
 * 「违约与取消记录」统计与记录面板。
 *
 * - 窄屏复用 [AppleSheet]（`fitContentHeight`，由 sheet 外层测高并滚动，正文内部不再嵌套纵向滚动）；
 * - 宽屏 / 横屏（`expanded` 或宽度 >= 680.dp）复用 [AppleWideDialog] 居中宽弹窗，正文限宽 960.dp 单列滚动；
 * - 显示、加载、刷新、重试与筛选均由 [LibrarySeatRulePanelState] / `LibrarySeatModel` 驱动。
 */
@Composable
internal fun LibrarySeatRulePanel(
    panel: LibrarySeatRulePanelState,
    wideLayout: Boolean,
    onSelectFilter: (LibrarySeatRuleRecordFilter) -> Unit,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (wideLayout) {
        AppleWideDialog(onDismissRequest = onDismiss) {
            RulePanelWideSurface(
                panel = panel,
                onSelectFilter = onSelectFilter,
                onRefresh = onRefresh,
                onRetry = onRetry,
                onDismiss = onDismiss,
            )
        }
    } else {
        AppleSheet(
            onDismissRequest = onDismiss,
            title = RulePanelTitle,
            fitContentHeight = true,
            dragDismissOnlyFromHeader = true,
        ) {
            RulePanelContent(
                panel = panel,
                wide = false,
                onSelectFilter = onSelectFilter,
                onRefresh = onRefresh,
                onRetry = onRetry,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = RulePanelTitle }
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun RulePanelWideSurface(
    panel: LibrarySeatRulePanelState,
    onSelectFilter: (LibrarySeatRuleRecordFilter) -> Unit,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .semantics { contentDescription = RulePanelWideDescription },
        shape = RoundedCornerShape(ExpressiveCorners.group),
        color = colors.contentCard,
        border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.55f)),
        shadowElevation = 12.dp,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = RulePanelTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = rulePanelUpdatedCaption(panel),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = onRefresh,
                    enabled = !panel.loading && !panel.refreshing,
                ) {
                    Text(if (panel.refreshing) "刷新中…" else "刷新")
                }
                RulePanelCloseButton(onDismiss = onDismiss)
            }
            if (panel.refreshing && panel.overview != null) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                )
            }
            val scrollState = rememberScrollState()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.TopCenter,
            ) {
                RulePanelContent(
                    panel = panel,
                    wide = true,
                    onSelectFilter = onSelectFilter,
                    onRefresh = onRefresh,
                    onRetry = onRetry,
                    modifier = Modifier
                        .widthIn(max = 960.dp)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .desktopTouchScroll(scrollState)
                        .padding(horizontal = 24.dp)
                        .padding(top = 4.dp, bottom = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun RulePanelCloseButton(onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onDismiss,
        shape = RoundedCornerShape(8.dp),
        color = colors.controlSurface,
    ) {
        Text(
            text = "关闭",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun RulePanelContent(
    panel: LibrarySeatRulePanelState,
    wide: Boolean,
    onSelectFilter: (LibrarySeatRuleRecordFilter) -> Unit,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!wide) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = rulePanelUpdatedCaption(panel),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onRefresh,
                    enabled = !panel.loading && !panel.refreshing,
                ) {
                    Text(if (panel.refreshing) "刷新中…" else "刷新")
                }
            }
            if (panel.refreshing && panel.overview != null) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        val overview = panel.overview
        if (overview == null) {
            if (panel.errorMessage != null && !panel.loading) {
                RulePanelFailureCard(message = panel.errorMessage, onRetry = onRetry)
            } else {
                RulePanelLoadingCard()
            }
            return@Column
        }

        panel.errorMessage?.let { message ->
            AppErrorBanner(
                title = "刷新记录失败",
                message = message,
                onRetry = onRetry,
            )
        }
        if (overview.hasLoadFailure) {
            AppErrorBanner(
                title = "部分数据加载失败",
                message = rulePanelDegradationMessage(overview),
                onRetry = onRetry,
            )
        }

        RulePanelStatsRow(panel = panel, overview = overview, wide = wide)

        if (overview.violation.restricted) {
            RulePanelRestrictionBanner(violation = overview.violation)
        }

        RulePanelRuleNotes(
            config = overview.config,
            configDegraded = overview.configDegraded,
        )

        if (overview.isPartial) {
            RulePanelPartialHint()
        }

        RulePanelFilterAndRecords(
            panel = panel,
            overview = overview,
            onSelectFilter = onSelectFilter,
            onRetry = onRetry,
        )
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun RulePanelLoadingCard() {
    val colors = MaterialTheme.colorScheme
    val label = "正在加载违约与取消记录…"
    RuleInsetCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ExpressiveStatusIndicator(label = label, contained = true)
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RulePanelFailureCard(message: String, onRetry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    RuleInsetCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "无法加载违约与取消记录",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            Button(onClick = onRetry) { Text("重试") }
        }
    }
}

@Composable
private fun RulePanelStatsRow(
    panel: LibrarySeatRulePanelState,
    overview: LibrarySeatRuleOverview,
    wide: Boolean,
) {
    val palette = rememberSeatStatusPalette()
    val cancellation = overview.cancellation
    if (wide) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            RuleCancelStatTile(
                label = "今日取消",
                count = cancellation.cancelledToday,
                limit = cancellation.maxCancelPerDay,
                remaining = cancellation.remainingToday,
                limitReached = cancellation.dailyLimitReached,
                loadFailed = overview.cancellationsLoadFailed,
                modifier = Modifier.weight(1f),
            )
            RuleCancelStatTile(
                label = "本周取消",
                count = cancellation.cancelledThisWeek,
                limit = cancellation.maxCancelPerWeek,
                remaining = cancellation.remainingThisWeek,
                limitReached = cancellation.weeklyLimitReached,
                loadFailed = overview.cancellationsLoadFailed,
                modifier = Modifier.weight(1f),
            )
            RuleViolationStatTile(
                overview = overview,
                palette = palette,
                modifier = Modifier.weight(1.25f),
            )
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                RuleCancelStatTile(
                    label = "今日取消",
                    count = cancellation.cancelledToday,
                    limit = cancellation.maxCancelPerDay,
                    remaining = cancellation.remainingToday,
                    limitReached = cancellation.dailyLimitReached,
                    loadFailed = overview.cancellationsLoadFailed,
                    modifier = Modifier.weight(1f),
                )
                RuleCancelStatTile(
                    label = "本周取消",
                    count = cancellation.cancelledThisWeek,
                    limit = cancellation.maxCancelPerWeek,
                    remaining = cancellation.remainingThisWeek,
                    limitReached = cancellation.weeklyLimitReached,
                    loadFailed = overview.cancellationsLoadFailed,
                    modifier = Modifier.weight(1f),
                )
            }
            RuleViolationStatTile(
                overview = overview,
                palette = palette,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun RuleCancelStatTile(
    label: String,
    count: Int,
    limit: Int,
    remaining: Int?,
    limitReached: Boolean,
    loadFailed: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val alertTone = rememberSemanticTone(SemanticRole.DEADLINE, colors.nestedSurface)
    val value = when {
        loadFailed -> "加载失败"
        limit > 0 -> "$count / $limit 次"
        else -> "$count 次"
    }
    val hint = when {
        loadFailed -> "取消记录未能加载"
        limit <= 0 -> "不限次数"
        limitReached -> "已达上限"
        else -> "剩余 ${remaining ?: 0} 次"
    }
    val alert = loadFailed || (limit > 0 && limitReached)
    RuleInsetCard(modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = if (alert) alertTone.text else colors.onSurface,
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (alert) FontWeight.Medium else FontWeight.Normal,
                color = if (alert) alertTone.text else colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RuleViolationStatTile(
    overview: LibrarySeatRuleOverview,
    palette: SeatStatusPalette,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val alertTone = rememberSemanticTone(SemanticRole.DEADLINE, colors.nestedSurface)
    val violation = overview.violation
    val loadFailed = overview.violationsLoadFailed
    val value = when {
        loadFailed -> "加载失败"
        !violation.hasLimit -> "不限制"
        else -> "${violation.countInWindow} / ${violation.limit} 次"
    }
    val hint = when {
        loadFailed -> "违约记录未能加载"
        !violation.hasLimit -> "不限制违约次数"
        violation.limitReached -> "窗口内已达上限"
        else -> "剩余 ${violation.remaining ?: 0} 次"
    }
    val alert = loadFailed || violation.limitReached
    RuleInsetCard(modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "违约统计",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = if (alert) alertTone.text else colors.onSurface,
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (alert) FontWeight.Medium else FontWeight.Normal,
                color = if (alert) alertTone.text else colors.onSurfaceVariant,
            )
            if (!loadFailed) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (violation.restricted) {
                        RuleStatusPill(
                            text = "限制期中",
                            bg = alertTone.container,
                            fg = alertTone.onContainer,
                            border = alertTone.mark.copy(alpha = 0.35f),
                        )
                        Text(
                            text = "暂停至 ${formatRuleDateTime(violation.restrictionEndEpochMillis ?: 0L)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = alertTone.text,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    } else {
                        RuleStatusPill(
                            text = "未受限",
                            bg = palette.available.capsuleBg,
                            fg = palette.available.capsuleFg,
                            border = palette.available.capsuleBorder,
                        )
                        Text(
                            text = if (violation.hasLimit && violation.limitReached) {
                                "已达上限，当前不在限制期"
                            } else {
                                "当前未触发限制期"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (violation.hasLimit && violation.limitReached) {
                                alertTone.text
                            } else {
                                colors.onSurfaceVariant
                            },
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RuleStatusPill(
    text: String,
    bg: Color,
    fg: Color,
    border: Color?,
) {
    Surface(
        shape = ExpressiveCorners.capsule,
        color = bg,
        contentColor = fg,
        border = border?.let { BorderStroke(0.75.dp, it) },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun RulePanelRestrictionBanner(violation: LibrarySeatViolationSummary) {
    val colors = MaterialTheme.colorScheme
    val tone = rememberSemanticTone(SemanticRole.DEADLINE, colors.contentCard)
    val startText = violation.restrictionStartEpochMillis?.let(::formatRuleDateTime)
    val endText = violation.restrictionEndEpochMillis?.let(::formatRuleDateTime)
    val detail = when {
        endText != null && startText != null ->
            "限制期自 $startText 起至 $endText 止（共 ${violation.restrictionDurationDays} 天），期间暂停预约。"
        endText != null ->
            "暂停预约至 $endText（共 ${violation.restrictionDurationDays} 天）。"
        else -> "当前处于违约限制期，期间暂停预约。"
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = tone.container,
        border = BorderStroke(0.5.dp, tone.mark.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .heightIn(min = 36.dp)
                    .background(tone.mark, ExpressiveCorners.capsule),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = "当前处于违约限制期",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = tone.onContainer,
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tone.onContainer,
                )
            }
        }
    }
}

@Composable
private fun RulePanelRuleNotes(config: LibrarySeatConfig, configDegraded: Boolean) {
    val colors = MaterialTheme.colorScheme
    val alertTone = rememberSemanticTone(SemanticRole.DEADLINE, colors.nestedSurface)
    RuleInsetCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "规则说明",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = ruleCancellationDescription(config),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                text = ruleViolationDescription(config),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            if (configDegraded) {
                Text(
                    text = "规则配置读取失败，以上按默认规则展示。",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = alertTone.text,
                )
            }
            Text(
                text = "记录时间均按北京时间（UTC+8）显示。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RulePanelPartialHint() {
    val colors = MaterialTheme.colorScheme
    val tone = rememberSemanticTone(SemanticRole.STARTING, colors.contentCard)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = tone.container,
    ) {
        Text(
            text = "提示：记录可能不完整，部分分页未加载完全或违约详情缺失，以下为当前已加载内容。",
            style = MaterialTheme.typography.bodySmall,
            color = tone.onContainer,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun RulePanelFilterAndRecords(
    panel: LibrarySeatRulePanelState,
    overview: LibrarySeatRuleOverview,
    onSelectFilter: (LibrarySeatRuleRecordFilter) -> Unit,
    onRetry: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val palette = rememberSeatStatusPalette()
    val filter = panel.filter
    val filters = LibrarySeatRuleRecordFilter.entries

    fun countUnknown(target: LibrarySeatRuleRecordFilter): Boolean = when (target) {
        LibrarySeatRuleRecordFilter.ALL ->
            overview.cancellationsLoadFailed || overview.violationsLoadFailed
        LibrarySeatRuleRecordFilter.VIOLATION -> overview.violationsLoadFailed
        LibrarySeatRuleRecordFilter.CANCELLATION -> overview.cancellationsLoadFailed
    }

    fun filterCountLabel(target: LibrarySeatRuleRecordFilter): String =
        if (countUnknown(target)) "—" else panel.countFor(target).toString()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AppleSegmentedControl(
            options = filters.map { "${it.label} (${filterCountLabel(it)})" },
            selectedIndex = filter.ordinal,
            onSelect = { index -> onSelectFilter(filters[index]) },
            modifier = Modifier.fillMaxWidth(),
        )

        val records = panel.filteredRecords
        val selectedListFailed = when (filter) {
            LibrarySeatRuleRecordFilter.ALL ->
                overview.cancellationsLoadFailed && overview.violationsLoadFailed
            LibrarySeatRuleRecordFilter.VIOLATION -> overview.violationsLoadFailed
            LibrarySeatRuleRecordFilter.CANCELLATION -> overview.cancellationsLoadFailed
        }
        val partialFailure = filter == LibrarySeatRuleRecordFilter.ALL && overview.hasLoadFailure

        if (records.isEmpty()) {
            when {
                selectedListFailed -> RulePanelDegradedListCard(
                    message = when (filter) {
                        LibrarySeatRuleRecordFilter.ALL -> "取消与违约记录均未能加载，暂无法确认是否存在记录。"
                        LibrarySeatRuleRecordFilter.VIOLATION -> "违约记录加载失败，暂无法展示违约明细。"
                        LibrarySeatRuleRecordFilter.CANCELLATION -> "取消记录加载失败，暂无法展示取消明细。"
                    },
                    onRetry = onRetry,
                )
                partialFailure -> RulePanelDegradedListCard(
                    message = "部分记录未能加载，当前已加载分类中没有记录，无法确认是否存在对应记录。",
                    onRetry = onRetry,
                )
                else -> RulePanelEmptyListCard(filter = filter)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "记录明细",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "共 ${records.size} 条 · 按时间倒序",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                records.forEach { record ->
                    RuleRecordCard(record = record, palette = palette)
                }
            }
        }
    }
}

@Composable
private fun RuleRecordCard(record: LibrarySeatRuleRecord, palette: SeatStatusPalette) {
    val colors = MaterialTheme.colorScheme
    val surface = colors.nestedSurface
    val alertTone = rememberSemanticTone(SemanticRole.DEADLINE, surface)
    val kindSwatch = if (record.isViolation) palette.checkedIn else palette.supervised
    RuleInsetCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RuleStatusPill(
                    text = if (record.isViolation) "违约" else "取消",
                    bg = kindSwatch.capsuleBg,
                    fg = kindSwatch.capsuleFg,
                    border = kindSwatch.capsuleBorder,
                )
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "事件时间（北京时间）",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                    Text(
                        text = formatRuleDateTime(record.occurredAtEpochMillis),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                    )
                }
            }
            Text(
                text = "${record.roomName.ifBlank { "自习室 #${record.roomId}" }}  ${record.seatNum}号",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatRuleReservationWindow(record),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = colors.onSurfaceVariant,
            )
            if (record.isViolation) {
                Text(
                    text = "违约原因：${record.statusLabel}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                )
                val deadline = record.violationDeadlineEpochMillis
                if (record.detailLoaded && deadline != null && deadline > 0L) {
                    val deadlineLabel = record.violationType?.deadlineLabel?.takeIf { it.isNotBlank() } ?: "违约时间"
                    Text(
                        text = "$deadlineLabel ${formatRuleDateTime(deadline)}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = colors.onSurfaceVariant,
                    )
                }
            } else {
                Text(
                    text = "状态：${record.statusLabel}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = alertTone.text,
                )
            }
        }
    }
}

@Composable
private fun RulePanelEmptyListCard(filter: LibrarySeatRuleRecordFilter) {
    val colors = MaterialTheme.colorScheme
    val title = when (filter) {
        LibrarySeatRuleRecordFilter.ALL -> "暂无违约与取消记录"
        LibrarySeatRuleRecordFilter.VIOLATION -> "暂无违约记录"
        LibrarySeatRuleRecordFilter.CANCELLATION -> "暂无取消记录"
    }
    val description = when (filter) {
        LibrarySeatRuleRecordFilter.ALL -> "当前账号暂无违约或取消预约记录。"
        LibrarySeatRuleRecordFilter.VIOLATION -> "当前账号暂无违约记录。"
        LibrarySeatRuleRecordFilter.CANCELLATION -> "当前账号暂无取消预约记录。"
    }
    RuleInsetCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RulePanelDegradedListCard(message: String, onRetry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    RuleInsetCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "记录未能完整加载",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            TextButton(onClick = onRetry) { Text("重试") }
        }
    }
}

@Composable
private fun RuleInsetCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.nestedSurface,
        border = BorderStroke(0.5.dp, colors.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

private fun rulePanelUpdatedCaption(panel: LibrarySeatRulePanelState): String = when {
    panel.refreshing -> "正在刷新记录…"
    panel.overview != null -> "更新于 ${formatRuleDateTime(panel.overview.generatedAtEpochMillis)}（北京时间）"
    panel.loading -> "正在加载记录…"
    panel.errorMessage != null -> "记录加载失败"
    else -> "官方规则与记录"
}

/** 部分数据降级时的明确提示文案（配置读取失败 / 某个列表加载失败）。 */
internal fun rulePanelDegradationMessage(overview: LibrarySeatRuleOverview): String {
    val parts = buildList {
        if (overview.configDegraded) add("规则配置读取失败，已按默认规则展示")
        if (overview.cancellationsLoadFailed) add("取消记录加载失败，取消次数暂不可用")
        if (overview.violationsLoadFailed) add("违约记录加载失败，违约次数暂不可用")
    }
    if (parts.isEmpty()) return "部分数据未能加载，可点击重试。"
    return parts.joinToString("；") + "。未加载部分不会按 0 条展示，可点击重试重新加载。"
}

/** 取消日/周限次规则说明，内容与 [LibrarySeatConfig] 一致（0 或负数表示不限次数）。 */
internal fun ruleCancellationDescription(config: LibrarySeatConfig): String {
    val daily = if (config.maxCancelPerDay > 0) {
        "每日最多取消 ${config.maxCancelPerDay} 次"
    } else {
        "每日取消不限次数"
    }
    val weekly = if (config.maxCancelPerWeek > 0) {
        "每周最多取消 ${config.maxCancelPerWeek} 次"
    } else {
        "每周取消不限次数"
    }
    val limitTail = if (config.maxCancelPerDay > 0 || config.maxCancelPerWeek > 0) {
        "；达到上限后对应周期内不可再取消"
    } else {
        ""
    }
    return "取消限制：$daily，$weekly$limitTail。"
}

/** 违约窗口 / 阈值 / 禁约时长规则说明，内容与 [LibrarySeatConfig] 一致。 */
internal fun ruleViolationDescription(config: LibrarySeatConfig): String {
    val limit = config.violateTimes
    return when {
        limit <= 0 -> "违约处罚：不限制违约次数（违约次数上限配置为 0）。"
        config.violationType == 0 ->
            "违约处罚：自然周内违约达到 $limit 次后暂停本周预约（配置禁约时长 ${config.violationLimitDuration} 天）。"
        config.violationType == 1 -> {
            val days = config.violationLimitDay.coerceAtLeast(0)
            val duration = config.violationLimitDuration.coerceAtLeast(0)
            "违约处罚：统计近 $days 天（含今日共 ${days + 1} 天）的违约次数，达到 $limit 次后暂停预约 $duration 天。"
        }
        else -> "违约处罚：当前处罚口径未识别，暂不限制违约次数。"
    }
}

/** 记录事件时间，统一按北京时间显示为 `yyyy-MM-dd HH:mm`。 */
internal fun formatRuleDateTime(epochMillis: Long): String {
    if (epochMillis <= 0L) return "--"
    val dateTime = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(SchoolTimeZone)
    return "${dateTime.year}-${twoDigits(dateTime.monthNumber)}-${twoDigits(dateTime.dayOfMonth)} " +
        "${twoDigits(dateTime.hour)}:${twoDigits(dateTime.minute)}"
}

/** 预约时段（起止时间）或预约日期，统一按北京时间显示。 */
internal fun formatRuleReservationWindow(record: LibrarySeatRuleRecord): String {
    val startMillis = record.startTimeEpochMillis
    val endMillis = record.endTimeEpochMillis
    if (startMillis > 0L && endMillis > 0L) {
        val start = Instant.fromEpochMilliseconds(startMillis).toLocalDateTime(SchoolTimeZone)
        val end = Instant.fromEpochMilliseconds(endMillis).toLocalDateTime(SchoolTimeZone)
        val startDate = "${start.year}-${twoDigits(start.monthNumber)}-${twoDigits(start.dayOfMonth)}"
        val startClock = "${twoDigits(start.hour)}:${twoDigits(start.minute)}"
        val endClock = "${twoDigits(end.hour)}:${twoDigits(end.minute)}"
        return if (start.date == end.date) {
            "预约时段 $startDate $startClock–$endClock"
        } else {
            "预约时段 $startDate $startClock – ${end.year}-${twoDigits(end.monthNumber)}-${twoDigits(end.dayOfMonth)} $endClock"
        }
    }
    record.reservationDate?.let { date ->
        return "预约日期 ${date.year}-${twoDigits(date.monthNumber)}-${twoDigits(date.dayOfMonth)}"
    }
    return "预约时段未知"
}

private fun twoDigits(value: Int): String = value.toString().padStart(2, '0')
