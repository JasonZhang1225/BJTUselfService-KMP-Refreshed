package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.time.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toLocalDateTime
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatConfig
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRuleOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRuleRecord
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRuleRecordKind
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatViolationSummary
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.domain.time.schoolNow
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

/** 三张统计卡标题行统一最小高度，保证标题、大数字与底部提示三条基线齐平。 */
private val RuleStatTitleMinHeight = 22.dp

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
            headerDivider = true,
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
                    .padding(top = 4.dp, bottom = 16.dp),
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
                    .padding(start = 24.dp, end = 20.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = RulePanelTitle,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val overview = panel.overview
                        if (overview != null && !overview.violationsLoadFailed) {
                            RuleRestrictionStatusPill(
                                violation = overview.violation,
                                baseColor = colors.contentCard,
                            )
                        }
                    }
                    Text(
                        text = rulePanelUpdatedCaption(panel),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                RulePanelHeaderCapsuleButton(
                    label = if (panel.refreshing) "刷新中…" else "刷新",
                    enabled = !panel.loading && !panel.refreshing,
                    onClick = onRefresh,
                )
                RulePanelHeaderCapsuleButton(
                    label = "关闭",
                    enabled = true,
                    onClick = onDismiss,
                )
            }
            if (panel.refreshing && panel.overview != null) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .padding(bottom = 6.dp),
                )
            }
            RulePanelHeaderDivider()
            val scrollState = rememberScrollState()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clipToBounds(),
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
                        .padding(top = 10.dp, bottom = 20.dp),
                )
            }
        }
    }
}

@Composable
private fun RulePanelHeaderDivider() {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(0.5.dp)
            .background(colors.outlineVariant.copy(alpha = 0.35f)),
    )
}

/** 顶栏右侧「刷新」「关闭」统一的 32.dp 轻胶囊按钮。 */
@Composable
private fun RulePanelHeaderCapsuleButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = ExpressiveCorners.capsule
    val background = if (enabled) colors.controlSurface else colors.controlSurface.copy(alpha = 0.55f)
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(shape)
            .background(background, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.6f),
            maxLines = 1,
            softWrap = false,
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
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!wide) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = rulePanelUpdatedCaption(panel),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                RulePanelHeaderCapsuleButton(
                    label = if (panel.refreshing) "刷新中…" else "刷新",
                    enabled = !panel.loading && !panel.refreshing,
                    onClick = onRefresh,
                )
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

        RulePanelStatsRow(overview = overview, wide = wide)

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

        val referenceYear = overview.generatedAtEpochMillis.takeIf { it > 0L }
            ?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(SchoolTimeZone).year }
            ?: schoolNow().year

        RulePanelFilterAndRecords(
            panel = panel,
            overview = overview,
            referenceYear = referenceYear,
            onSelectFilter = onSelectFilter,
            onRetry = onRetry,
        )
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
    overview: LibrarySeatRuleOverview,
    wide: Boolean,
) {
    val cancellation = overview.cancellation
    val compact = !wide
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 8.dp),
    ) {
        RuleCancelStatTile(
            label = "今日取消",
            count = cancellation.cancelledToday,
            limit = cancellation.maxCancelPerDay,
            remaining = cancellation.remainingToday,
            limitReached = cancellation.dailyLimitReached,
            loadFailed = overview.cancellationsLoadFailed,
            compact = compact,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
        RuleCancelStatTile(
            label = "本周取消",
            count = cancellation.cancelledThisWeek,
            limit = cancellation.maxCancelPerWeek,
            remaining = cancellation.remainingThisWeek,
            limitReached = cancellation.weeklyLimitReached,
            loadFailed = overview.cancellationsLoadFailed,
            compact = compact,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
        RuleViolationStatTile(
            overview = overview,
            compact = compact,
            showStatusPill = compact,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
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
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val alertTone = rememberSemanticTone(SemanticRole.DEADLINE, colors.nestedSurface)
    val value = when {
        loadFailed -> "加载失败"
        limit > 0 -> "$count / $limit"
        else -> "$count"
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
                .padding(
                    horizontal = if (compact) 8.dp else 14.dp,
                    vertical = if (compact) 8.dp else 10.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = RuleStatTitleMinHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            Text(
                text = value,
                style = (if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                    .copy(fontFeatureSettings = "tnum"),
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
    compact: Boolean,
    showStatusPill: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val alertTone = rememberSemanticTone(SemanticRole.DEADLINE, colors.nestedSurface)
    val violation = overview.violation
    val loadFailed = overview.violationsLoadFailed
    val value = when {
        loadFailed -> "加载失败"
        !violation.hasLimit -> "不限制"
        else -> "${violation.countInWindow} / ${violation.limit}"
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
                .padding(
                    horizontal = if (compact) 8.dp else 14.dp,
                    vertical = if (compact) 8.dp else 10.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = RuleStatTitleMinHeight),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "违约统计",
                    style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (showStatusPill && !loadFailed) {
                    RuleRestrictionStatusPill(
                        violation = violation,
                        baseColor = colors.nestedSurface,
                        compact = true,
                    )
                }
            }
            Text(
                text = value,
                style = (if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                    .copy(fontFeatureSettings = "tnum"),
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
private fun RuleRestrictionStatusPill(
    violation: LibrarySeatViolationSummary,
    baseColor: Color,
    compact: Boolean = false,
) {
    val palette = rememberSeatStatusPalette()
    val alertTone = rememberSemanticTone(SemanticRole.DEADLINE, baseColor)
    if (violation.restricted) {
        RuleStatusPill(
            text = "受限中",
            bg = alertTone.container,
            fg = alertTone.onContainer,
            border = alertTone.mark.copy(alpha = 0.35f),
            compact = compact,
        )
    } else {
        RuleStatusPill(
            text = "未受限",
            bg = palette.available.capsuleBg,
            fg = palette.available.capsuleFg,
            border = palette.available.capsuleBorder,
            compact = compact,
        )
    }
}

@Composable
private fun RuleStatusPill(
    text: String,
    bg: Color,
    fg: Color,
    border: Color?,
    compact: Boolean = false,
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
            modifier = Modifier.padding(
                horizontal = if (compact) 4.dp else 8.dp,
                vertical = if (compact) 1.dp else 2.dp,
            ),
        )
    }
}

@Composable
private fun RulePanelRestrictionBanner(violation: LibrarySeatViolationSummary) {
    val colors = MaterialTheme.colorScheme
    val tone = rememberSemanticTone(SemanticRole.DEADLINE, colors.contentCard)
    val endText = violation.restrictionEndEpochMillis?.takeIf { it > 0L }?.let(::formatRuleDateTime)
    val summary = if (endText != null) {
        "限制期至 $endText 结束，期间暂停预约"
    } else {
        "当前处于违约限制期，期间暂停预约"
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = tone.container,
        border = BorderStroke(0.5.dp, tone.mark.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(18.dp)
                    .background(tone.mark, ExpressiveCorners.capsule),
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = tone.onContainer,
            )
        }
    }
}

@Composable
private fun RulePanelRuleNotes(config: LibrarySeatConfig, configDegraded: Boolean) {
    val colors = MaterialTheme.colorScheme
    val alertTone = rememberSemanticTone(SemanticRole.DEADLINE, colors.contentCard)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = ruleCompactDescription(config),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        if (configDegraded) {
            Text(
                text = "规则配置读取失败，以上按默认规则展示。",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = alertTone.text,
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
    referenceYear: Int,
    onSelectFilter: (LibrarySeatRuleRecordFilter) -> Unit,
    onRetry: () -> Unit,
) {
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
        verticalArrangement = Arrangement.spacedBy(8.dp),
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
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                records.forEach { record ->
                    RuleRecordCard(record = record, referenceYear = referenceYear)
                }
            }
        }
    }
}

@Composable
private fun RuleRecordCard(record: LibrarySeatRuleRecord, referenceYear: Int) {
    val colors = MaterialTheme.colorScheme
    val surface = colors.nestedSurface
    val alertTone = rememberSemanticTone(SemanticRole.DEADLINE, surface)
    val kindBg: Color
    val kindFg: Color
    val kindBorder: Color
    if (record.isViolation) {
        kindBg = alertTone.container
        kindFg = alertTone.onContainer
        kindBorder = alertTone.mark.copy(alpha = 0.35f)
    } else {
        kindBg = colors.controlSurface
        kindFg = colors.onSurfaceVariant
        kindBorder = colors.outlineVariant.copy(alpha = 0.5f)
    }
    val display = remember(record, referenceYear) { formatRuleRecordDisplay(record, referenceYear) }
    RuleInsetCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = display.roomTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        text = display.seatLabel,
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                RuleStatusPill(
                    text = display.kindLabel,
                    bg = kindBg,
                    fg = kindFg,
                    border = kindBorder,
                )
            }
            Text(
                text = display.reservationLine,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = colors.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = display.operationLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = display.operationTime,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                val reason = display.violationReason
                if (reason != null) {
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = alertTone.text,
                        modifier = Modifier.weight(1f),
                    )
                }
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
    panel.overview != null -> "更新于 ${formatRuleShortDateTime(panel.overview.generatedAtEpochMillis)}"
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

/** 压薄后的单行规则提示，内容与 [LibrarySeatConfig] 一致（0 或负数表示不限次数）。 */
internal fun ruleCompactDescription(config: LibrarySeatConfig): String {
    val daily = config.maxCancelPerDay
    val weekly = config.maxCancelPerWeek
    val cancelPart = when {
        daily > 0 && weekly > 0 -> "每日限取消 $daily 次、每周 $weekly 次"
        daily > 0 -> "每日限取消 $daily 次、每周不限"
        weekly > 0 -> "每日取消不限、每周限取消 $weekly 次"
        else -> "取消不限次数"
    }
    val limit = config.violateTimes
    val violationPart = when {
        limit <= 0 -> "不限制违约次数"
        config.violationType == 0 -> {
            val duration = config.violationLimitDuration.coerceAtLeast(0)
            "自然周违约满 $limit 次暂停本周预约（$duration 天）"
        }
        config.violationType == 1 -> {
            val days = config.violationLimitDay.coerceAtLeast(0) + 1
            val duration = config.violationLimitDuration.coerceAtLeast(0)
            "近 $days 日违约满 $limit 次暂停预约 $duration 天"
        }
        else -> "违约处罚口径暂未识别"
    }
    return "$cancelPart；$violationPart"
}

/** 记录事件时间，统一按北京时间显示为 `yyyy-MM-dd HH:mm`。 */
internal fun formatRuleDateTime(epochMillis: Long): String {
    if (epochMillis <= 0L) return "--"
    val dateTime = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(SchoolTimeZone)
    return "${dateTime.year}-${twoDigits(dateTime.monthNumber)}-${twoDigits(dateTime.dayOfMonth)} " +
        "${twoDigits(dateTime.hour)}:${twoDigits(dateTime.minute)}"
}

/** 顶栏副标题用的紧凑时间 `MM-dd HH:mm`（省略冗余年份，仍按北京时间换算）。 */
internal fun formatRuleShortDateTime(epochMillis: Long): String {
    if (epochMillis <= 0L) return "--"
    val dateTime = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(SchoolTimeZone)
    return "${twoDigits(dateTime.monthNumber)}-${twoDigits(dateTime.dayOfMonth)} " +
        "${twoDigits(dateTime.hour)}:${twoDigits(dateTime.minute)}"
}

/** 记录明细卡片的展示模型（仅展示层使用，不改动原始记录数据）。 */
internal data class RuleRecordDisplay(
    val roomTitle: String,
    val seatLabel: String,
    val kindLabel: String,
    val reservationLine: String,
    val operationLabel: String,
    val operationTime: String,
    val violationReason: String?,
)

private val RuleRoomFloorSuffix = Regex("\\s*[（(][^（）()]*层[）)]\\s*$")

/** 展示层移除自习室名称末尾的楼层括号（如「第四自习室（2层）」→「第四自习室」）。 */
internal fun cleanRuleRoomName(rawName: String): String {
    val trimmed = rawName.trim()
    if (trimmed.isEmpty()) return ""
    return trimmed.replace(RuleRoomFloorSuffix, "").trim().ifEmpty { trimmed }
}

/** 组装明细卡片三行展示文案；操作时间相对当前年份与预约日期做去重。 */
internal fun formatRuleRecordDisplay(record: LibrarySeatRuleRecord, currentYear: Int): RuleRecordDisplay {
    val kindLabel = if (record.isViolation) "违约" else "取消"
    val reason = if (record.isViolation) {
        record.statusLabel.takeIf { it.isNotBlank() && it != LibrarySeatRuleRecordKind.VIOLATION.label }
    } else {
        null
    }
    val roomTitle = cleanRuleRoomName(record.roomName).ifBlank { "自习室 #${record.roomId}" }
    return RuleRecordDisplay(
        roomTitle = roomTitle,
        seatLabel = "${record.seatNum.trim()}号",
        kindLabel = kindLabel,
        reservationLine = formatRuleReservationLine(record, currentYear),
        operationLabel = kindLabel,
        operationTime = formatRuleOperationTime(record, currentYear),
        violationReason = reason,
    )
}

/** 操作时间：与预约同日显示 `当日 HH:mm`，跨日显示 `MM-dd HH:mm`，跨年显示 `yyyy-MM-dd HH:mm`。 */
internal fun formatRuleOperationTime(record: LibrarySeatRuleRecord, currentYear: Int): String {
    val occurredAt = record.occurredAtEpochMillis.takeIf { it > 0L }
        ?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(SchoolTimeZone) }
        ?: return "--"
    val reservationDate = record.startTimeEpochMillis.takeIf { it > 0L }
        ?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(SchoolTimeZone).date }
        ?: record.reservationDate
    val clock = "${twoDigits(occurredAt.hour)}:${twoDigits(occurredAt.minute)}"
    return when {
        reservationDate != null && occurredAt.date == reservationDate -> "当日 $clock"
        occurredAt.year == currentYear -> "${twoDigits(occurredAt.monthNumber)}-${twoDigits(occurredAt.dayOfMonth)} $clock"
        else -> "${occurredAt.year}-${twoDigits(occurredAt.monthNumber)}-${twoDigits(occurredAt.dayOfMonth)} $clock"
    }
}

/** 预约时段（起止时间）或预约日期，统一按北京时间显示；跨年或非当前年份补全年份。 */
internal fun formatRuleReservationLine(record: LibrarySeatRuleRecord, currentYear: Int): String {
    val startMillis = record.startTimeEpochMillis
    val endMillis = record.endTimeEpochMillis
    if (startMillis > 0L && endMillis > 0L) {
        val start = Instant.fromEpochMilliseconds(startMillis).toLocalDateTime(SchoolTimeZone)
        val end = Instant.fromEpochMilliseconds(endMillis).toLocalDateTime(SchoolTimeZone)
        val startClock = "${twoDigits(start.hour)}:${twoDigits(start.minute)}"
        val endClock = "${twoDigits(end.hour)}:${twoDigits(end.minute)}"
        val fullYear = start.year != end.year || start.year != currentYear
        return when {
            start.date == end.date -> {
                val dateText = if (fullYear) formatRuleFullDate(start) else formatRuleMonthDay(start)
                "预约  $dateText $startClock–$endClock"
            }
            start.year == end.year && !fullYear ->
                "预约  ${formatRuleMonthDay(start)} $startClock – ${formatRuleMonthDay(end)} $endClock"
            else -> "预约  ${formatRuleFullDate(start)} $startClock – ${formatRuleFullDate(end)} $endClock"
        }
    }
    if (startMillis > 0L) {
        val start = Instant.fromEpochMilliseconds(startMillis).toLocalDateTime(SchoolTimeZone)
        val dateText = if (start.year == currentYear) formatRuleMonthDay(start) else formatRuleFullDate(start)
        return "预约  $dateText ${twoDigits(start.hour)}:${twoDigits(start.minute)}"
    }
    record.reservationDate?.let { date ->
        val dateText = if (date.year == currentYear) {
            "${twoDigits(date.monthNumber)}-${twoDigits(date.day)}"
        } else {
            "${date.year}-${twoDigits(date.monthNumber)}-${twoDigits(date.day)}"
        }
        return "预约  $dateText"
    }
    return "预约时段未知"
}

private fun formatRuleFullDate(dateTime: LocalDateTime): String =
    "${dateTime.year}-${twoDigits(dateTime.monthNumber)}-${twoDigits(dateTime.dayOfMonth)}"

private fun formatRuleMonthDay(dateTime: LocalDateTime): String =
    "${twoDigits(dateTime.monthNumber)}-${twoDigits(dateTime.dayOfMonth)}"

private fun twoDigits(value: Int): String = value.toString().padStart(2, '0')
