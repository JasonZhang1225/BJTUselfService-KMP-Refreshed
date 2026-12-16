package team.bjtuss.bjtuselfservice.shared.feature.assignment

import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveEmptyStateCard
import team.bjtuss.bjtuselfservice.shared.feature.common.DetailPaneIcon
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.files.*
import team.bjtuss.bjtuselfservice.shared.files.FileContent
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.time.Clock
import team.bjtuss.bjtuselfservice.shared.feature.citel.CitelTaskCard
import team.bjtuss.bjtuselfservice.shared.feature.homework.HomeworkCard
import team.bjtuss.bjtuselfservice.shared.feature.homework.HomeworkSummaryBanner
import team.bjtuss.bjtuselfservice.shared.feature.phyvlab.PhyVlabActivityRow
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.*

@Composable
internal fun AggregatedAssignmentWorkspace(
    assignments: List<AggregatedAssignment>, sync: List<AssignmentSourceSync>,
    store: AggregateAssignmentFilterStore?, onInitialize: suspend () -> Unit,
    onOpen: (AggregatedAssignment) -> Unit, onRefreshSource: (AssignmentSource) -> Unit,
    showSyncDetails: Boolean, onDismissSyncDetails: () -> Unit, modifier: Modifier = Modifier,
    expanded: Boolean = false,
    fileGateway: FileGateway,
    markdown: (AggregatedAssignment) -> String,
    detailContent: @Composable (AggregatedAssignment) -> Unit,
    search: PageSearchState? = null,
    onEnterCaptcha: (() -> Unit)? = null,
    manualLoadFailed: Boolean = false,
    onRetryManual: () -> Unit = {},
    /** 会话级选中项；宽屏右栏、紧凑页内详情与首页跳转共用。null 表示没有显式选中。 */
    selectedKey: String? = null,
    onSelect: (String?) -> Unit = {},
    /** 宽屏未显式选中时对首项的视觉预览：只加载详情，不写入选中状态。 */
    onPreview: (AggregatedAssignment) -> Unit = {},
) {
    var filters by remember(store) { mutableStateOf(store?.load() ?: AggregateAssignmentFilters()) }
    var showFilters by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(Clock.System.now().epochSeconds) }
    val list = rememberLazyListState()
    val completion = assignmentCompletionState()
    val (visible, ignored) = partitionIgnoredAssignments(filterAggregateAssignments(assignments, filters, now),
        completion.completedKeys, { it.schoolSubmitted }, { it.completionKey() })
    var ignoredExpanded by rememberIgnoredSectionExpanded()
    // 搜索是独立的一层：结果来自全部作业，不经过筛选；列表顶部的同步横幅和筛选 banner 一并让位。
    val searchActive = search?.active == true
    val query = search?.query.orEmpty()
    val results = if (searchActive) searchAggregateAssignments(assignments, query, filters.sortOrder) else emptyList()
    LaunchedEffect(Unit) { onInitialize() }
    LaunchedEffect(Unit) { while (true) { now = Clock.System.now().epochSeconds; delay(30_000) } }
    ResetAssignmentScrollOnFilterChange(list, filters, searchActive, query)
    val dueSoon = visible.count { !it.submitted && it.dueTime?.let { time -> time in now..(now + 48 * 3600) } == true }
    val subtitle = (if (dueSoon > 0) "未来 48 小时内有 $dueSoon 项待完成" else "未来 48 小时内暂无临近截止项") +
        if (filters.active) " · 已筛选" else ""
    val top = LocalTopBarClearance.current
    val bottom = LocalBottomBarClearance.current
    // 仅宽屏左右分栏存在并排详情面板，卡片才展示选中态与临时置顶；
    // 移动端/窄屏返回列表后没有并排详情，不应残留选中高亮和左侧指示条。
    val activeSelectionKey = selectedKey.takeIf { expanded }
    val selected = activeSelectionKey?.let { key -> assignments.firstOrNull { it.key == key } }
    val displayed = if (searchActive) results else visible
    // 选中项被当前筛选/搜索藏住时临时钉在列表顶部并说明原因；不清空用户的筛选。
    val pinnedSelection = selected?.takeIf { item ->
        displayed.none { it.key == item.key } && ignored.none { it.key == item.key }
    }
    val open: (AggregatedAssignment) -> Unit = { item ->
        onSelect(item.key)
        onOpen(item)
    }
    val renderList: @Composable (Modifier) -> Unit = { listModifier ->
        AssignmentListWithScrollToTop(list, listModifier) { scrollModifier, overlayClearance ->
        TopScrollLazyColumn(state = list, modifier = scrollModifier.desktopTouchScroll(list),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp + top, bottom = 24.dp + overlayClearance + bottom),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (completion.failure != null) item("completion-error") { AssignmentCompletionFeedback() }
            if (manualLoadFailed) item("manual-load-error") {
                Box(Modifier.animateItem()) { ManualAssignmentLoadError(onRetryManual) }
            }
            pinnedSelection?.let { item ->
                item("pinned:${item.key}") {
                    Column(Modifier.animateItem().fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "当前选中的作业被筛选隐藏，已临时置顶。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        AggregatedAssignmentCard(item, now, selected = true) { open(item) }
                    }
                }
            }
            if (searchActive) {
                if (results.isEmpty()) item("search-empty") {
                    PageSearchEmptyState(query, hint = "搜索课程名、作业标题或来源", modifier = Modifier.animateItem())
                }
            } else {
                sync.filter { it.failed }.forEach { status ->
                    item("failure:${status.source}") {
                        Box(Modifier.animateItem()) {
                            val enterCaptcha = onEnterCaptcha.takeIf { status.requiresCaptcha }
                            AppErrorBanner(
                                title = "${status.source.displayLabel} · ${status.status}",
                                message = status.message ?: "请检查网络或登录状态后重试。",
                                onRetry = enterCaptcha ?: { onRefreshSource(status.source) },
                                retryLabel = if (enterCaptcha == null) "重试" else "输入验证码",
                            )
                        }
                    }
                }
                item("summary") {
                    Box(Modifier.animateItem()) { HomeworkSummaryBanner(visible.size, subtitle, onOpenFilter = { showFilters = true }) }
                }
                if (visible.isEmpty() && pinnedSelection == null) item("empty") {
                    Column(Modifier.animateItem().fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(assignmentEmptyTitle(assignments.isNotEmpty(), ignored.isNotEmpty(), filters.active),
                            style = MaterialTheme.typography.titleMedium)
                        if (assignments.isNotEmpty() && filters.active) TextButton(onClick = { showFilters = true }) { Text("调整筛选") }
                    }
                }
            }
            // 同一作业在列表与结果里沿用同一 key：打开搜索时匹配的卡片留在原地，其余淡出。
            items(displayed.filterNot { it.key == pinnedSelection?.key }, key = { it.key }) { item ->
                Box(Modifier.animateItem()) {
                    CompositionLocalProvider(LocalAssignmentSwipeToIgnore provides !searchActive) {
                        AggregatedAssignmentCard(item, now, item.key == activeSelectionKey) { open(item) }
                    }
                }
            }
            if (!searchActive) ignoredAssignmentsSection(ignored, ignoredExpanded, { ignoredExpanded = !ignoredExpanded },
                key = { it.key }) { item ->
                AggregatedAssignmentCard(item, now, item.key == activeSelectionKey) { open(item) }
            }
        }
        }
    }
    if (expanded) {
        // 宽屏右栏：未显式选中（含选中项已删除）时预览筛选后的首项，只加载详情、不写入会话选中。
        val preview = selected ?: visible.firstOrNull() ?: assignments.firstOrNull()
        LaunchedEffect(selected, preview?.key) {
            if (selected == null && preview != null) onPreview(preview)
        }
        // Both panes scroll independently; neither may become an iOS primary scroller.
        CompositionLocalProvider(LocalNativeScrollControllerReporter provides null) {
            Row(modifier.fillMaxSize().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                renderList(Modifier.weight(0.4f).fillMaxHeight())
                AssignmentDetailPane(
                    preview,
                    fileGateway,
                    preview?.let(markdown),
                    Modifier.weight(0.6f).fillMaxHeight().padding(top = top + 8.dp, bottom = 8.dp),
                ) {
                    preview?.let { item -> key(item.key) { detailContent(item) } }
                }
            }
        }
    } else renderList(modifier.fillMaxSize())
    if (showFilters) AppleSheet(onDismissRequest = { showFilters = false }, title = "作业筛选", fitContentHeight = true) {
        AggregateAssignmentFilterSheet(assignments, sync.map { it.source }, filters,
            ignoredAssignmentCount(assignments, completion.completedKeys, { it.schoolSubmitted }, { it.completionKey() })) { next ->
            store?.save(next)
            filters = next
        }
    }
    if (showSyncDetails) AppleSheet(onDismissRequest = onDismissSyncDetails, title = "作业同步状态") {
        AssignmentSyncDetails(sync, onRefreshSource, onEnterCaptcha)
    }
}

@Composable
internal fun AggregatedAssignmentCard(
    item: AggregatedAssignment, now: Long, selected: Boolean = false,
    onOpen: () -> Unit,
) {
    when (item.source) {
        AssignmentSource.COURSE_PLATFORM -> item.homework?.let {
            HomeworkCard(it, selected, { onOpen() }, source = item.source)
        }
        AssignmentSource.PHYVLAB -> item.physical?.let {
            PhyVlabActivityRow(it, now, onOpen, source = item.source, selected = selected)
        }
        AssignmentSource.CITEL -> item.citel?.let {
            CitelTaskCard(it, onOpen, source = item.source, selected = selected)
        }
        AssignmentSource.MANUAL -> item.manual?.let { ManualAssignmentCard(it, onOpen, selected) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AggregateAssignmentFilterSheet(assignments: List<AggregatedAssignment>, sources: List<AssignmentSource>,
    filters: AggregateAssignmentFilters, ignoredCount: Int, onChange: (AggregateAssignmentFilters) -> Unit) {
    // 弹层按内容定高（fitContentHeight），滚动和底部安全区由弹层负责，这里不再套滚动。
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text("筛选与排序", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        sources.forEach { source ->
            val courses = assignments.filter { it.source == source }.distinctBy { it.courseId }
            val options = courses.map { it.courseId }.toSet()
            val selected = filters.forSource(source)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${source.displayLabel}课程", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected.allCourses || (options.isNotEmpty() && selected.courses.containsAll(options)),
                        { onChange(filters.withSource(source, selected.toggleAll(options))) }, label = { Text("全部") })
                    courses.forEach { course ->
                        FilterChip(selected.matches(course.courseId),
                            { onChange(filters.withSource(source, selected.toggleCourse(course.courseId, options))) },
                            label = { Text(course.courseName, maxLines = 1, overflow = TextOverflow.Ellipsis) })
                    }
                }
            }
        }
        AssignmentDeadlineFilter(filters.hideExpired, filters.untilEpoch) { hideExpired, until ->
            onChange(filters.withDeadlineScope(hideExpired, until))
        }
        AssignmentSubmissionFilter(filters.hideSubmitted, ignoredCount) { onChange(filters.copy(hideSubmitted = it)) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("排序", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("原顺序", "由近到远", "由远到近").forEachIndexed { order, label ->
                    FilterChip(filters.sortOrder == order, { onChange(filters.copy(sortOrder = order)) }, label = { Text(label) })
                }
            }
        }
    }
}

@Composable
internal fun AssignmentSyncDetails(
    sync: List<AssignmentSourceSync>,
    onRefreshSource: (AssignmentSource) -> Unit,
    onEnterCaptcha: (() -> Unit)? = null,
) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            sync.forEach { status ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AssignmentSourceBadge(status.source)
                            Text(status.status, color = if (status.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                        }
                        if (status.busy) CircularProgressIndicator(Modifier.size(24.dp))
                        else if (status.requiresCaptcha && onEnterCaptcha != null) {
                            TextButton(onClick = onEnterCaptcha) { Text("输入验证码") }
                        } else TextButton(onClick = { onRefreshSource(status.source) }) { Text("刷新") }
                    }
                    if (status.failed) status.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
}

/**
 * 宽屏分栏右栏：直接落在 [team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas] 画布上，
 * 不再套整块白色大圆角卡；顶部一条紧凑操作栏与左侧列表顶部齐平。
 *
 * 内层详情工作区自带顶栏净空，这里统一提供 0.dp，避免右栏为顶栏再让一次而出现大段空白。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssignmentDetailPane(item: AggregatedAssignment?, gateway: FileGateway,
    markdown: String?, modifier: Modifier, content: @Composable () -> Unit) {
    if (item == null) {
        ExpressiveEmptyStateCard("选择一项作业", "查看作业要求、截止时间和附件。", DetailPaneIcon.ASSIGNMENT, modifier)
        return
    }
    Column(modifier.fillMaxSize()) {
        // 全部四种来源（含手动添加）在宽屏详情右栏共享同一条顶部「作业详情 + Markdown 导出 + 忽略」操作栏。
        // 左右内边距与下方详情工作区一致（24.dp），避免操作栏与卡片错位。
        AssignmentMarkdownActions(
            item, gateway, markdown.orEmpty(),
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
            showHeading = true,
        )
        CompositionLocalProvider(
            LocalTopBarClearance provides 0.dp,
            LocalNativeScrollControllerReporter provides null,
            LocalReportTopScroll provides null,
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}

/** 宽屏详情框架和手机独立详情页共用导出与忽略入口；按钮在窄屏或大字号下自动换行。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssignmentMarkdownActions(item: AggregatedAssignment, gateway: FileGateway,
    markdown: String, modifier: Modifier = Modifier, showHeading: Boolean = false, showIgnore: Boolean = true) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var feedback by remember(item.key) { mutableStateOf<String?>(null) }
    var saving by remember(item.key) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (showHeading) Text(
                "作业详情",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.align(Alignment.CenterVertically).padding(end = 4.dp),
            )
            TextButton(onClick = { clipboard.setText(AnnotatedString(markdown)); feedback = "已复制为 Markdown" }) { Text("复制为 Markdown") }
            OutlinedButton(enabled = gateway.isAvailable && !saving, onClick = {
                scope.launch {
                    saving = true
                    feedback = null
                    try {
                        val title = item.homework?.title ?: item.physical?.title ?: item.citel?.title ?: item.manual?.title.orEmpty()
                        val result = gateway.saveFile(FileContent(safeExportFileName("${item.courseName}-$title.md"),
                            "text/markdown", markdown.encodeToByteArray()))
                        feedback = when (result) {
                            FileSaveResult.Saved -> "Markdown 已保存"
                            FileSaveResult.Cancelled -> null
                            is FileSaveResult.Failed -> "无法保存 Markdown，请重试。"
                        }
                    } finally { saving = false }
                }
            }) { Text("保存为 Markdown") }
            if (showIgnore) AssignmentIgnoreDetailButton(item) { ignored ->
                feedback = if (ignored) "已忽略，不再计入截止提醒" else "已取消忽略"
            }
        }
        feedback?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
    }
}
