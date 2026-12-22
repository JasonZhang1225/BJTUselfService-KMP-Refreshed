package team.bjtuss.bjtuselfservice.shared.feature.exam

import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardRow
import team.bjtuss.bjtuselfservice.shared.feature.common.expressiveClick
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveDetailPane
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveEmptyStateCard
import team.bjtuss.bjtuselfservice.shared.feature.common.DetailPaneIcon
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.domain.exam.displayExamTimeAndPlace

import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance

import team.bjtuss.bjtuselfservice.shared.feature.common.WorkspaceEmptyState
import team.bjtuss.bjtuselfservice.shared.feature.common.WorkspaceLoadingState

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.accessibleAlpha
import team.bjtuss.bjtuselfservice.shared.data.exam.ExamScheduleSyncFailure
import team.bjtuss.bjtuselfservice.shared.domain.exam.ExamSchedule
import team.bjtuss.bjtuselfservice.shared.calendar.SystemCalendarGateway
import team.bjtuss.bjtuselfservice.shared.feature.calendar.SingleExamCalendarSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppErrorBanner
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollLazyColumn
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollColumn
import team.bjtuss.bjtuselfservice.shared.feature.homework.subtitleWithBoldFilterMarker
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.files.FileGateway

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ExamScheduleWorkspace(
    state: ExamScheduleUiState,
    expanded: Boolean,
    model: ExamScheduleScreenModel,
    fileGateway: FileGateway,
    systemCalendarGateway: SystemCalendarGateway,
    onRefresh: () -> Unit,
    modifier: Modifier,
) {
    // 只灌缓存；网络自动同步由 shell 在登录成功后触发。
    LaunchedEffect(model) {
        model.initialize(refreshFromNetwork = false)
    }
    var showFilterSheet by remember { mutableStateOf(false) }
    var examToCalendar by remember { mutableStateOf<ExamSchedule?>(null) }

    // 原生栏 underlap 时外层不再做布局占位（作业页同款）：视口顶边贴屏幕顶。
    val topClearance = LocalTopBarClearance.current
    Column(
        modifier = if (expanded) {
            modifier.padding(top = topClearance).padding(horizontal = 8.dp, vertical = 4.dp)
        } else {
            modifier.padding(horizontal = 16.dp).padding(top = if (topClearance > 0.dp) 0.dp else 8.dp)
        },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 同步进度条由 DestinationPage 钉在顶栏下，此处不再重复。
        // 失败横幅：宽屏仍钉顶部；紧凑端 underlap 时收进列表首项（外层已跳过）。
        if (expanded || topClearance <= 0.dp) {
            state.failure?.let { failure ->
                ExamFailureBanner(
                    failure = failure,
                    hasContent = state.exams.isNotEmpty(),
                    onRetry = onRefresh,
                    onDismiss = model::dismissFailure,
                )
            }
        }

        when {
            expanded -> Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(Modifier.weight(0.58f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (state.exams.isNotEmpty()) {
                        ExamSummary(state, onOpenFilter = { showFilterSheet = true })
                    }
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        when {
                            state.isLoading && state.exams.isEmpty() -> ExamLoadingState()
                            state.exams.isEmpty() -> ExamEmptyState(onRefresh)
                            state.visibleExams.isEmpty() -> Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text("当前类型下没有考试安排", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                TextButton(onClick = { showFilterSheet = true }) { Text("调整筛选") }
                            }
                            else -> ExamList(state.visibleExams, state.selectedExamId, model::showExamDetails, Modifier.fillMaxSize())
                        }
                    }
                }
                ExamDetailPanel(
                    exam = state.selectedExam,
                    onAddToCalendar = { examToCalendar = it },
                    modifier = Modifier.weight(0.42f).fillMaxHeight(),
                )
            }
            state.isLoading && state.exams.isEmpty() -> Box(
                Modifier.fillMaxWidth().padding(top = 8.dp + topClearance),
            ) { ExamLoadingState() }
            state.exams.isEmpty() -> Box(
                Modifier.fillMaxWidth().padding(top = 8.dp + topClearance),
            ) { ExamEmptyState(onRefresh) }
            else -> {
                // 紧凑端：同步态在顶栏；Banner 内筛选入口；类型 chips 进 sheet。
                ExamScrollableContent(
                    state = state,
                    onOpenFilter = { showFilterSheet = true },
                    onOpen = model::showExamDetails,
                    onRetry = onRefresh,
                    onDismissFailure = model::dismissFailure,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                state.selectedExam?.let { exam ->
                    // 详情只有几行：按正文高度展开（iOS 自定义 detent，其他平台底部 sheet 本来就按内容定高），
                    // 不再一上来铺满全屏；超出可用高度时由 sheet 负责滚动。
                    AppleSheet(
                        onDismissRequest = model::dismissExamDetails,
                        title = "考试详情",
                        fitContentHeight = true,
                    ) {
                        ExamDetailSheetBody(
                            exam = exam,
                            onAddToCalendar = {
                                model.dismissExamDetails()
                                examToCalendar = exam
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp)
                                .padding(bottom = 28.dp),
                        )
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        AppleSheet(
            onDismissRequest = { showFilterSheet = false },
            title = "考试筛选",
            // 只有几个类型选项，按内容定高，不铺满全屏。
            fitContentHeight = true,
        ) {
            ExamFilterSheet(
                state = state,
                model = model,
                onDone = { showFilterSheet = false },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
            )
        }
    }

    examToCalendar?.let { exam ->
        AppleSheet(
            onDismissRequest = { examToCalendar = null },
            title = "添加到日历",
            fitContentHeight = true,
        ) {
            SingleExamCalendarSheet(
                exam = exam,
                fileGateway = fileGateway,
                systemCalendarGateway = systemCalendarGateway,
                onDone = { examToCalendar = null },
            )
        }
    }
}

/** 首页日程直接打开的考试详情二级页。离开详情路由时清掉共享选择，避免之后打开考试页弹出旧详情。 */
@Composable
internal fun ExamScheduleDetailWorkspace(
    state: ExamScheduleUiState,
    model: ExamScheduleScreenModel,
    modifier: Modifier = Modifier,
) {
    DisposableEffect(model) {
        onDispose { model.dismissExamDetails() }
    }
    val exam = state.selectedExam
    if (exam == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("这项考试安排已不可用。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    TopScrollColumn(
        state = rememberScrollState(),
        modifier = modifier.fillMaxSize(),
        contentModifier = Modifier.padding(
            start = 18.dp,
            end = 18.dp,
            top = 12.dp + LocalTopBarClearance.current,
            bottom = 12.dp + LocalBottomBarClearance.current,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(exam.courseName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        ExamDetailLine("类型", exam.examType)
        ExamDetailLine("时间地点", displayExamTimeAndPlace(exam.examTimeAndPlace))
        ExamDetailLine("状态", exam.examStatus)
        ExamDetailLine("详情", exam.detail.ifBlank { "未提供" })
    }
}

@Composable
private fun ExamSummary(
    state: ExamScheduleUiState,
    onOpenFilter: (() -> Unit)? = null,
) {
    val filtered = state.selectedType != null
    val subtitle = buildString {
        append(state.selectedType ?: "全部类型")
        if (filtered) append(" · 已筛选")
    }
    // 与成绩/作业对齐：摘要 + 右侧筛选 pill；同步态在顶栏右上。
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (onOpenFilter != null) {
                            Modifier
                                .expressiveClick(MaterialTheme.shapes.medium, onOpenFilter)
                                .padding(vertical = 2.dp, horizontal = 4.dp)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Text(
                    "考试安排：${state.visibleExams.size} 项",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitleWithBoldFilterMarker(subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.accessibleAlpha(0.78f),
                )
            }
            if (onOpenFilter != null) {
                Surface(
                    onClick = onOpenFilter,
                    color = MaterialTheme.colorScheme.surface.accessibleAlpha(0.86f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.semantics { contentDescription = "筛选考试类型" },
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExamFilterFunnelIcon(modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ExamFilterFunnelIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()
        val left = 2.5.dp.toPx()
        val right = size.width - left
        val top = 3.dp.toPx()
        val midY = size.height * 0.48f
        val neckLeft = size.width * 0.42f
        val neckRight = size.width * 0.58f
        val bottom = size.height - 2.5.dp.toPx()
        drawLine(tint, Offset(left, top), Offset(right, top), stroke, StrokeCap.Round)
        drawLine(tint, Offset(left, top), Offset(neckLeft, midY), stroke, StrokeCap.Round)
        drawLine(tint, Offset(right, top), Offset(neckRight, midY), stroke, StrokeCap.Round)
        drawLine(tint, Offset(neckLeft, midY), Offset(neckLeft, bottom), stroke, StrokeCap.Round)
        drawLine(tint, Offset(neckRight, midY), Offset(neckRight, bottom), stroke, StrokeCap.Round)
        drawLine(tint, Offset(neckLeft, bottom), Offset(neckRight, bottom), stroke, StrokeCap.Round)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExamTypeFilters(state: ExamScheduleUiState, model: ExamScheduleScreenModel) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = state.selectedType == null,
            onClick = { model.selectType(null) },
            label = { Text("全部") },
        )
        state.typeOptions.forEach { type ->
            FilterChip(
                selected = state.selectedType == type,
                onClick = { model.selectType(type) },
                // 考试类型名往往很长，允许多行完整显示，不在 chip 内截断。
                label = { Text(type) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExamFilterSheet(
    state: ExamScheduleUiState,
    model: ExamScheduleScreenModel,
    onDone: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("筛选考试类型", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(
            "选择要查看的考试类型，列表会立即更新。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ExamTypeFilters(state, model)
        TextButton(onClick = onDone, modifier = Modifier.align(Alignment.End)) {
            Text("完成")
        }
    }
}

@Composable
private fun ExamScrollableContent(
    state: ExamScheduleUiState,
    onOpenFilter: () -> Unit,
    onOpen: (Int) -> Unit,
    onRetry: () -> Unit = {},
    onDismissFailure: () -> Unit = {},
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    // CompositionLocal 不能在 LazyColumn 的 DSL 作用域里读，提到可组合上下文。
    val topClearance = LocalTopBarClearance.current
    // 真实偏移上报给壳层算玻璃浓度（手势累加会漂，读列表状态不会）。
    TopScrollLazyColumn(
        state = listState,
        modifier = modifier.desktopTouchScroll(listState),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(
            // 首项靠内部顶边距让开原生栏（外层已不再占位）：8.dp 还原起笔位置。
            top = 8.dp + topClearance,
            bottom = 18.dp + LocalBottomBarClearance.current,
        ),
    ) {
        // underlap 时失败横幅也收进列表（外层已跳过），平时保持外层旧布局。
        if (topClearance > 0.dp) {
            state.failure?.let { failure ->
                item(key = "exam-failure") {
                    ExamFailureBanner(
                        failure = failure,
                        hasContent = state.exams.isNotEmpty(),
                        onRetry = onRetry,
                        onDismiss = onDismissFailure,
                    )
                }
            }
        }
        item(key = "exam-summary") {
            ExamSummary(state = state, onOpenFilter = onOpenFilter)
        }
        if (state.visibleExams.isEmpty()) {
            item(key = "exam-empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("当前类型下没有考试安排", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = onOpenFilter) { Text("调整筛选") }
                    }
                }
            }
        } else {
            items(state.visibleExams, key = ExamSchedule::id) { exam ->
                ExamCard(
                    exam = exam,
                    selected = exam.id == state.selectedExamId,
                    onOpen = onOpen,
                )
            }
        }
    }
}

@Composable
private fun ExamList(
    exams: List<ExamSchedule>,
    selectedExamId: Int?,
    onOpen: (Int) -> Unit,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = modifier.desktopTouchScroll(listState),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 18.dp + LocalBottomBarClearance.current),
    ) {
        items(exams, key = ExamSchedule::id) { exam ->
            ExamCard(
                exam = exam,
                selected = exam.id == selectedExamId,
                onOpen = onOpen,
            )
        }
    }
}

@Composable
private fun ExamCard(
    exam: ExamSchedule,
    selected: Boolean,
    onOpen: (Int) -> Unit,
) {
    GroupedCardRow(
        position = GroupedCardPosition.SINGLE,
        selected = selected,
        primarySelection = true,
        onClick = { onOpen(exam.id) },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                exam.courseName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                exam.examType,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            ExamCardLine("时间地点", displayExamTimeAndPlace(exam.examTimeAndPlace))
            ExamCardLine("状态", exam.examStatus)
            if (exam.detail.isNotBlank()) {
                ExamCardLine("详情", exam.detail)
            }
        }
    }
}

@Composable
private fun ExamCardLine(label: String, value: String) {
    Text(
        "$label · ${value.ifBlank { "未提供" }}",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ExamDetailPanel(
    exam: ExamSchedule?,
    onAddToCalendar: (ExamSchedule) -> Unit,
    modifier: Modifier,
) {
    ExpressiveDetailPane(modifier) {
        if (exam == null) {
            ExpressiveEmptyStateCard("选择一项考试", "查看考试时间、地点和相关说明。", DetailPaneIcon.EXAM)
        } else {
            ExamDetailContent(
                exam = exam,
                onAddToCalendar = onAddToCalendar,
                contentPadding = PaddingValues(22.dp),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun ExamDetailContent(
    exam: ExamSchedule,
    onAddToCalendar: (ExamSchedule) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val detailScrollState = rememberScrollState()
    TopScrollColumn(
        state = detailScrollState,
        modifier = modifier.desktopTouchScroll(detailScrollState),
        contentModifier = Modifier.padding(contentPadding),
    ) {
        ExamDetailSheetBody(exam, onAddToCalendar = onAddToCalendar)
    }
}

@Composable
private fun ExamDetailSheetBody(
    exam: ExamSchedule,
    onAddToCalendar: (ExamSchedule) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(exam.courseName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        ExamDetailLine("类型", exam.examType)
        ExamDetailLine("时间地点", displayExamTimeAndPlace(exam.examTimeAndPlace))
        ExamDetailLine("状态", exam.examStatus)
        ExamDetailLine("详情", exam.detail.ifBlank { "未提供" })
        Button(onClick = { onAddToCalendar(exam) }, modifier = Modifier.fillMaxWidth()) {
            Text("添加到日历")
        }
    }
}

@Composable
private fun ExamDetailLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ExamFailureBanner(
    failure: ExamScheduleSyncFailure,
    hasContent: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppErrorBanner(
        message = when (failure) {
            ExamScheduleSyncFailure.NETWORK -> if (hasContent) {
                "网络不可达，正在显示本地考试安排。"
            } else {
                "无法连接教务系统，请检查网络后重试。"
            }
            ExamScheduleSyncFailure.TIMEOUT -> if (hasContent) {
                "连接教务系统超时，正在显示本地考试安排，请稍后重试。"
            } else {
                "连接教务系统超时，请稍后重试。"
            }
            ExamScheduleSyncFailure.RATE_LIMITED -> if (hasContent) {
                "教务系统当前繁忙或触发频控（429/503），正在显示本地考试安排，请稍后重试。"
            } else {
                "教务系统当前繁忙或触发频控（429/503），请稍后重试。"
            }
            ExamScheduleSyncFailure.ACCESS_BLOCKED -> if (hasContent) {
                "请求被学校网关拦截（403），正在显示本地考试安排，请稍后再试。"
            } else {
                "请求被学校网关拦截（403），请稍后再试。"
            }
            ExamScheduleSyncFailure.SESSION_EXPIRED -> "教务会话已失效，请点击右上角刷新重试登录。"
            ExamScheduleSyncFailure.MALFORMED_RESPONSE -> "教务考试页面结构已变化，暂时无法解析。"
            ExamScheduleSyncFailure.CACHE -> "本地考试缓存操作失败。"
        },
        onRetry = if (failure != ExamScheduleSyncFailure.CACHE) onRetry else null,
        onDismiss = onDismiss,
    )
}

@Composable
private fun ExamLoadingState() = WorkspaceLoadingState("正在读取本地考试安排并连接教务系统…")

@Composable
private fun ExamEmptyState(onRefresh: () -> Unit) = WorkspaceEmptyState(
    title = "暂无考试安排",
    description = "本地没有缓存，教务系统也没有返回可显示的考试。",
    onRefresh = onRefresh,
)
