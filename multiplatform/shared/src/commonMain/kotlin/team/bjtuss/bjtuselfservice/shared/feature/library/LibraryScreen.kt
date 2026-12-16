package team.bjtuss.bjtuselfservice.shared.feature.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryLoan
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryReminder
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryRenewResult
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryUser
import team.bjtuss.bjtuselfservice.shared.feature.common.ConnectedChoiceRow
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardRow
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.SemanticRole
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberSemanticTone
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppErrorBanner
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheetOrAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollLazyColumn
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.FloatingActionPill
import team.bjtuss.bjtuselfservice.shared.feature.shell.FloatingActionPillBottomGap
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole

/** 续借确认弹窗的待确认内容；[syncSelection] 为 true 时表示单本续借，确认后再把选择同步成这一本。 */
private data class PendingRenew(
    val loans: List<LibraryLoan>,
    val syncSelection: Boolean,
)

/**
 * 图书馆工作区：当前借阅（可多选续借）与借阅历史两个 tab。
 *
 * 网络请求只通过 [LibraryModel] 发起；本组件只负责渲染快照和收集用户事件。
 * 首次进入时由 [LaunchedEffect] 触发一次同步，避免在组合路径里直接发请求。
 */
@Composable
fun LibraryWorkspace(
    model: LibraryModel,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    holdNetwork: Boolean = false,
) {
    val state by model.state.collectAsState()
    val reminder by model.reminder.collectAsState()
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var pendingRenew by remember { mutableStateOf<PendingRenew?>(null) }

    // 以 holdNetwork 为 key：静默登录期间先不发请求，登录结束后重新触发；initialize 本身幂等。
    LaunchedEffect(holdNetwork) {
        if (!holdNetwork) model.initialize()
    }
    // 切 tab 后从列表顶部重新看，避免沿用上一个列表的滚动位置。
    LaunchedEffect(state.tab, state.user) {
        if (state.user != null) listState.scrollToItem(0)
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = if (expanded) {
                Modifier.widthIn(max = 980.dp).fillMaxSize()
            } else {
                Modifier.fillMaxSize()
            },
        ) {
            when {
                state.user == null && state.failure != null -> Box(
                    Modifier.fillMaxSize().padding(top = LocalTopBarClearance.current),
                ) {
                    LibraryStartupFailure(
                        message = state.failure!!.userMessage,
                        onRetry = { scope.launch { model.retry() } },
                    )
                }

                state.user == null -> Box(
                    Modifier.fillMaxSize().padding(top = LocalTopBarClearance.current),
                ) { LibraryStartupLoading() }

                else -> LibraryReadyContent(
                    state = state,
                    reminder = reminder,
                    expanded = expanded,
                    listState = listState,
                    onRefresh = { scope.launch { model.refresh() } },
                    onRetry = { scope.launch { model.retry() } },
                    onTab = model::updateTab,
                    onToggleSelect = model::toggleSelect,
                    onSelectAll = model::selectAllVisible,
                    onDismissFailure = model::dismissFailure,
                    onDismissMessage = model::consumeMessage,
                    onRenewOne = { loan -> pendingRenew = PendingRenew(listOf(loan), syncSelection = true) },
                    onRenewSelected = {
                        val selected = state.selectedLoans
                        if (selected.isNotEmpty()) pendingRenew = PendingRenew(selected, syncSelection = false)
                    },
                )
            }
        }

        pendingRenew?.let { pending ->
            RenewConfirmDialog(
                pending = pending,
                onDismiss = { pendingRenew = null },
                onConfirm = {
                    pendingRenew = null
                    scope.launch {
                        if (pending.syncSelection) {
                            // 单本续借：确认后才把选择改成这一本，取消时不动用户原有选择。
                            model.clearSelection()
                            pending.loans.firstOrNull()?.let { model.toggleSelect(it.loanId) }
                        }
                        model.renewSelected()
                    }
                },
            )
        }

        state.renewResult?.let { result ->
            RenewResultDialog(result = result, message = state.message, onDismiss = model::consumeRenewResult)
        }
    }
}

@Composable
private fun LibraryReadyContent(
    state: LibraryUiState,
    reminder: LibraryReminder,
    expanded: Boolean,
    listState: LazyListState,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onTab: (LibraryTab) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onSelectAll: () -> Unit,
    onDismissFailure: () -> Unit,
    onDismissMessage: () -> Unit,
    onRenewOne: (LibraryLoan) -> Unit,
    onRenewSelected: () -> Unit,
) {
    val topClearance = LocalTopBarClearance.current
    val bottomClearance = LocalBottomBarClearance.current
    val horizontal = if (expanded) 24.dp else 16.dp
    // 续借浮层只在当前借阅真的有可续借的书时出现：没有可操作项、或卡被冻结不可续借时整条隐藏。
    val showActionBar = state.tab == LibraryTab.CURRENT &&
        state.loans.isNotEmpty() && state.user?.isFrozen != true
    // 悬浮底栏浮在内容上：浮层离底距离 = 壳层测得的完整遮挡高度（栏高 + 系统安全区）+ 10.dp，
    // 与成绩页自选胶囊同一套规则，既不压住底栏也不重复叠加安全区。
    val pillBottomOffset = bottomClearance + FloatingActionPillBottomGap
    var pillHeight by remember { mutableStateOf(0.dp) }

    Box(modifier = Modifier.fillMaxSize()) {
        // 账户摘要与分组随内容滚动：内容可以滚进 iOS 原生玻璃顶栏后面，
        // 横屏矮视口也不会被固定头部挤成一条细缝。
        TopScrollLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().desktopTouchScroll(listState),
            contentPadding = PaddingValues(
                start = horizontal,
                end = horizontal,
                top = 8.dp + topClearance,
                // 浮层压在列表上方：视口一直到底边，末尾按实测高度 + 浮层自身离底距离让位。
                bottom = if (showActionBar) pillHeight + pillBottomOffset + 16.dp else 24.dp + bottomClearance,
            ),
            // 组间 10.dp、组内 2.dp 连接缝隙都写在每项自己身上，列表不再统一加间距。
            verticalArrangement = Arrangement.Top,
        ) {
            item(key = "library-header") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LibraryAccountCard(
                        user = state.user!!,
                        loansTotal = state.loansTotal,
                        currentCount = state.loans.size,
                        reminder = reminder,
                        refreshing = state.refreshing || state.loading,
                        expanded = expanded,
                        onRefresh = onRefresh,
                    )
                    LibraryTabRow(tab = state.tab, onTab = onTab)
                }
            }
            // 已有数据时刷新失败只做页内提示条，不清空列表；续借结果对话框打开时不重复亮红条。
            if (state.failure != null && state.renewResult == null) {
                item(key = "library-failure") {
                    Box(Modifier.padding(top = 10.dp)) {
                        AppErrorBanner(
                            message = state.failure.userMessage,
                            onRetry = onRetry,
                            onDismiss = onDismissFailure,
                        )
                    }
                }
            }
            if (state.message != null && state.renewResult == null && state.failure == null && !state.renewing) {
                item(key = "library-message") {
                    Box(Modifier.padding(top = 10.dp)) {
                        LibraryMessageBar(message = state.message, onDismiss = onDismissMessage)
                    }
                }
            }
            when (state.tab) {
                LibraryTab.CURRENT -> currentLoanItems(
                    state = state,
                    reminder = reminder,
                    onToggleSelect = onToggleSelect,
                    onRenewOne = onRenewOne,
                    onRefresh = onRefresh,
                )

                LibraryTab.HISTORY -> historyItems(state = state, onRefresh = onRefresh)
            }
        }
        FloatingActionPill(
            visible = showActionBar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                // 横屏刘海侧：浮层避开水平安全区。
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(start = horizontal, end = horizontal, bottom = pillBottomOffset)
                .fillMaxWidth(),
            onMeasuredHeight = { pillHeight = it },
        ) {
            LibraryRenewBarContent(
                state = state,
                onToggleAll = onSelectAll,
                onRenew = onRenewSelected,
            )
        }
    }
}

@Composable
private fun LibraryAccountCard(
    user: LibraryUser,
    loansTotal: Int,
    currentCount: Int,
    reminder: LibraryReminder,
    refreshing: Boolean,
    expanded: Boolean,
    onRefresh: () -> Unit,
) {
    GroupedCardRow(GroupedCardPosition.SINGLE, color = MaterialTheme.colorScheme.contentCard) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (expanded) 20.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = user.name.ifBlank { "图书馆读者" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = libraryUserSubtitle(user),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = onRefresh, enabled = !refreshing) {
                    Text(if (refreshing) "同步中…" else "刷新")
                }
            }
            if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = "当前借阅 ${loansTotal.coerceAtLeast(currentCount)} 本",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = if (user.isFrozen) "卡状态 · 冻结" else "卡状态 · 正常",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (user.isFrozen) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
            if (user.isFrozen) {
                Text(
                    text = "冻结状态无法续借，请先到图书馆解除冻结。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            libraryReminderWarning(reminder)?.let { warning ->
                Text(
                    text = warning,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun LibraryTabRow(tab: LibraryTab, onTab: (LibraryTab) -> Unit) {
    // 二选一的互斥切换用连接式选择行，不再用两枚筛选胶囊拼成一组。
    ConnectedChoiceRow(
        options = LibraryTab.entries,
        selected = tab,
        label = { if (it == LibraryTab.CURRENT) "当前借阅" else "借阅历史" },
        onSelect = onTab,
    )
}

private fun LazyListScope.currentLoanItems(
    state: LibraryUiState,
    reminder: LibraryReminder,
    onToggleSelect: (Long) -> Unit,
    onRenewOne: (LibraryLoan) -> Unit,
    onRefresh: () -> Unit,
) {
    if (state.loans.isEmpty()) {
        item(key = "library-current-empty") {
            Box(Modifier.padding(top = 10.dp)) {
                LibraryEmptyHint(
                    title = "暂无当前借阅",
                    description = "在图书馆借书后，这里会显示应还日期和续借入口。",
                    onRefresh = onRefresh,
                )
            }
        }
        return
    }
    val overdueIds = reminder.overdue.mapTo(mutableSetOf(), LibraryLoan::loanId)
    val dueSoonIds = reminder.dueSoon.mapTo(mutableSetOf(), LibraryLoan::loanId)
    itemsIndexed(items = state.loans, key = { _, loan -> loan.loanId }) { index, loan ->
        Box(
            Modifier
                .padding(top = if (index == 0) 10.dp else ExpressiveSpacing.connection)
                .animateItem(),
        ) {
            LibraryLoanCard(
                loan = loan,
                checked = loan.loanId in state.selectedLoanIds,
                renewing = state.renewing,
                frozen = state.user?.isFrozen == true,
                overdue = loan.loanId in overdueIds,
                dueSoon = loan.loanId in dueSoonIds,
                position = groupedCardPosition(index, state.loans.size),
                onToggle = { onToggleSelect(loan.loanId) },
                onRenew = { onRenewOne(loan) },
            )
        }
    }
}

private fun LazyListScope.historyItems(state: LibraryUiState, onRefresh: () -> Unit) {
    if (state.history.isEmpty()) {
        item(key = "library-history-empty") {
            Box(Modifier.padding(top = 10.dp)) {
                LibraryEmptyHint(
                    title = "暂无借阅历史",
                    description = "已归还的图书会保留在这里，方便回看借还时间。",
                    onRefresh = onRefresh,
                )
            }
        }
        return
    }
    // 历史记录只读、不可交互，不设 key：同一本书多次借还时服务器可能复用 loanId，
    // 用 loanId 作 key 会让 LazyColumn 因重复 key 崩溃。
    itemsIndexed(items = state.history) { index, loan ->
        Box(
            Modifier
                .padding(top = if (index == 0) 10.dp else ExpressiveSpacing.connection)
                .animateItem(),
        ) {
            LibraryHistoryCard(loan, groupedCardPosition(index, state.history.size))
        }
    }
    if (state.historyHasMore) {
        item(key = "library-history-more") {
            Box(Modifier.padding(top = 10.dp)) {
                Text(
                    text = "仅显示最近 ${state.history.size} 条，共 ${state.historyTotal} 条。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryLoanCard(
    loan: LibraryLoan,
    checked: Boolean,
    renewing: Boolean,
    frozen: Boolean,
    overdue: Boolean,
    dueSoon: Boolean,
    position: GroupedCardPosition,
    onToggle: () -> Unit,
    onRenew: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // 超期和即将到期均用锁定的语义色相（红 / 琥珀），不把整行铺成错误色，也不随主题 tertiary 漂色。
    val overdueTone = rememberSemanticTone(SemanticRole.DEADLINE, colors.contentCard)
    val dueSoonTone = rememberSemanticTone(SemanticRole.STARTING, colors.contentCard)
    // 整张卡片可点选：复选框、续借按钮本身会消费点击，不会与卡片点击重复触发。
    GroupedCardRow(
        position = position,
        color = colors.contentCard,
        selected = checked,
        primarySelection = true,
        enabled = !renewing,
        onClick = onToggle,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 6.dp, end = 10.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = { onToggle() },
                enabled = !renewing,
                modifier = Modifier.semantics { contentDescription = "选择《${loan.title}》" },
            )
            Column(
                modifier = Modifier.weight(1f).padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = loan.title.ifBlank { "未命名图书" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (loan.author.isNotBlank()) {
                    Text(
                        text = loan.author,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                LibraryLoanLine("索书号", loan.callNo.ifBlank { "未提供" })
                LibraryLoanLine(
                    "馆藏地",
                    listOf(loan.locationName, loan.libName)
                        .map(String::trim)
                        .filter(String::isNotBlank)
                        .distinct()
                        .joinToString(" · ")
                        .ifBlank { "未提供" },
                )
                // 借出/应还：放得下就同一行，放不下时整段换行，避免“应还日期”被拆成两行。
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "借出 ${loan.loanDate.ifBlank { "未提供" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = libraryDueDateText(loan, overdue, dueSoon),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (overdue || dueSoon) FontWeight.Medium else FontWeight.Normal,
                        color = when {
                            overdue -> overdueTone.text
                            dueSoon -> dueSoonTone.text
                            else -> colors.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                    )
                    if (overdue) {
                        Surface(
                            shape = ExpressiveCorners.capsule,
                            color = overdueTone.container,
                            contentColor = overdueTone.onContainer,
                        ) {
                            Text(
                                "已逾期",
                                Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
                Text(
                    text = libraryRenewalText(loan),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = onRenew,
                enabled = !renewing && !frozen,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Text(if (renewing) "续借中…" else "续借")
            }
        }
    }
}

@Composable
private fun LibraryHistoryCard(loan: LibraryLoan, position: GroupedCardPosition) {
    val colors = MaterialTheme.colorScheme
    GroupedCardRow(position = position, color = colors.contentCard) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = loan.title.ifBlank { "未命名图书" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (loan.author.isNotBlank()) {
                Text(
                    text = loan.author,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "借出 ${loan.loanDate.ifBlank { "未提供" }}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                text = "应还 ${loan.dueDate.ifBlank { "未提供" }}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Text(
                text = "归还 ${loan.returnDate?.takeIf(String::isNotBlank) ?: "未归还"}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = colors.primary,
            )
        }
    }
}

/**
 * 续借浮层的内容：全选、已选数量与续借动作。
 * 容器（iOS 高可读实体胶囊 / 非 iOS 磨砂）由共享 [FloatingActionPill] 提供，
 * 离底距离、实测高度回报与列表让位也在那里统一处理。
 */
@Composable
private fun LibraryRenewBarContent(
    state: LibraryUiState,
    onToggleAll: () -> Unit,
    onRenew: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = state.allVisibleSelected,
            onCheckedChange = { onToggleAll() },
            enabled = !state.renewing,
            modifier = Modifier.semantics { contentDescription = "全选当前借阅" },
        )
        Text("全选", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.weight(1f))
        Button(onClick = onRenew, enabled = state.canRenew) {
            if (state.renewing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = LocalContentColor.current,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
                Text("正在续借…")
            } else {
                Text("续借(${state.selectedLoanIds.size})")
            }
        }
    }
}

@Composable
private fun RenewConfirmDialog(
    pending: PendingRenew,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AppleAlert(
        title = "确认续借",
        message = renewConfirmMessage(pending.loans.map { it.title }),
        actions = listOf(
            AppleAlertAction("取消", AppleAlertRole.Cancel, onClick = onDismiss),
            AppleAlertAction("续借", onClick = onConfirm),
        ),
        onDismissRequest = onDismiss,
    )
}

/** 续借确认文案：最多列 5 本书名，其余只计数。 */
internal fun renewConfirmMessage(titles: List<String>): String = buildString {
    append("将续借以下 ${titles.size} 本图书：")
    titles.take(5).forEach { append("\n· ").append(it.ifBlank { "未命名图书" }) }
    if (titles.size > 5) append("\n等 ${titles.size} 本")
    append("\n\n续借结果以图书馆返回的应还日期为准。")
}

@Composable
private fun RenewResultDialog(result: LibraryRenewResult, message: String?, onDismiss: () -> Unit) {
    AppleSheetOrAlert(
        onDismissRequest = onDismiss,
        title = renewResultTitle(result),
        confirmLabel = "关闭",
        onConfirm = onDismiss,
        showDismissButton = false,
        fitContentHeight = true,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = message ?: "续借操作已完成，请核对新的应还日期。",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (result.renewedDueDates.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = "新的应还日期",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                result.renewedDueDates.take(8).forEach { dueDate ->
                    Text(
                        text = "· $dueDate",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (result.failureReasons.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = "失败原因",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                result.failureReasons.take(8).forEach { reason ->
                    Text(
                        text = "· $reason",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (result.failureReasons.size > 8) {
                    Text(
                        text = "另有 ${result.failureReasons.size - 8} 条原因未显示。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryMessageBar(message: String, onDismiss: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = message, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    }
}

@Composable
private fun LibraryLoanLine(label: String, value: String) {
    Text(
        text = "$label · $value",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun LibraryEmptyHint(title: String, description: String, onRefresh: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onRefresh) { Text("刷新") }
    }
}

@Composable
private fun LibraryStartupLoading() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator()
            Text("正在同步图书借阅…", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun LibraryStartupFailure(message: String, onRetry: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        GroupedCardRow(GroupedCardPosition.SINGLE, color = MaterialTheme.colorScheme.contentCard) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "图书馆暂时无法加载",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onRetry) { Text("重试") }
            }
        }
    }
}

private fun libraryUserSubtitle(user: LibraryUser): String = listOf(
    user.userGroupName,
    user.department,
    user.major,
).map(String::trim).filter(String::isNotBlank).distinct().joinToString(" · ").ifBlank { "图书馆账户" }

private fun libraryReminderWarning(reminder: LibraryReminder): String? {
    if (!reminder.hasWarning) return null
    val parts = buildList {
        if (reminder.overdue.isNotEmpty()) add("逾期 ${reminder.overdue.size} 本")
        if (reminder.dueSoon.isNotEmpty()) add("即将到期 ${reminder.dueSoon.size} 本")
    }
    return parts.joinToString(" / ")
}

private fun libraryDueDateText(loan: LibraryLoan, overdue: Boolean, dueSoon: Boolean): String {
    val base = "应还 ${loan.dueDate.ifBlank { "未提供" }}"
    return when {
        overdue -> "$base · 已逾期"
        dueSoon -> "$base · 即将到期"
        else -> base
    }
}

private fun libraryRenewalText(loan: LibraryLoan): String {
    val base = "已续借 ${loan.renewTimes} 次"
    return loan.remainingRenewals?.let { "$base · 剩余 $it 次" } ?: base
}

private fun renewResultTitle(result: LibraryRenewResult): String = when {
    result.allSucceeded -> "续借完成"
    result.anySucceeded -> "部分续借成功"
    else -> "续借失败"
}
