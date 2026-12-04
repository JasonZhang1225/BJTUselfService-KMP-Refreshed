package team.bjtuss.bjtuselfservice.shared.feature.classroomoccupancy

import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import team.bjtuss.bjtuselfservice.shared.domain.classroom.CLASSROOM_BUILDINGS
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.feature.theme.monetSemanticColors
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import team.bjtuss.bjtuselfservice.shared.accessibleAlpha
import team.bjtuss.bjtuselfservice.shared.data.classroomoccupancy.ClassroomOccupancySyncFailure
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.ClassroomOccupancy
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.OccupancyBuilding
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.OccupancyKind
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.OccupancyWeekDate
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.SLOT_TIME_RANGES
import team.bjtuss.bjtuselfservice.shared.domain.time.displaySchoolClockText
import team.bjtuss.bjtuselfservice.shared.domain.time.schoolNow
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.currentFreeRoomNames
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.currentFreeSummary
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.currentOccupancyPeriod
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.currentOrNextOccupancyPeriod
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppErrorBanner
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollLazyColumn
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetBodyScroll

private val weekdayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/**
 * 教室占用一级页：教学楼列表（单选）。compact 下点选后先写选中再由 shell
 * 原生 push（或压栈）出详情页；expanded 下列表与详情并排。
 */
@Composable
fun ClassroomOccupancyWorkspace(
    model: ClassroomOccupancyScreenModel,
    expanded: Boolean,
    /** compact 下选中教学楼后由 shell 原生 push 出详情页；expanded 并排布局用不到。 */
    onOpenBuilding: () -> Unit = {},
    /** 由应用壳提供会话感知刷新；独立预览/测试时回退到模型刷新。 */
    onRefresh: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val state by model.state.collectAsState()
    val scope = rememberCoroutineScope()
    val refresh: () -> Unit = onRefresh ?: fun() {
        scope.launch { model.refresh() }
    }

    // 进页面只写默认周/星期（幂等、无网络）；未选楼不查询，查询由选楼触发。
    LaunchedEffect(model) {
        model.initialize()
    }
    // 后台预取校历日期：用户还在选楼时就拉好，弹层打开时尽量已有日期、少闪一下。
    // 公开通道不占会话锁，代理下也不会堵后续 room_view。
    LaunchedEffect(model) {
        model.ensureWeekDatesLoaded()
    }

    // 选中楼变化后（selectBuilding 只同步写状态、不发起查询）由这里补一次查询；
    // 紧凑端 push 动画因此不再被网络请求延迟。
    LaunchedEffect(state.selectedBuilding) {
        val building = state.selectedBuilding
        if (building != null && state.queryState == ClassroomOccupancyQueryState.Idle) {
            refresh()
        }
    }

    if (expanded) {
        Row(
            modifier = modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OccupancyBuildingList(
                buildings = state.buildings,
                showListHeading = true,
                onSelect = { building -> model.selectBuilding(building) },
                modifier = Modifier.weight(0.32f).fillMaxHeight(),
            )
            OccupancyDetail(
                state = state,
                model = model,
                onRefresh = refresh,
                showBuildingHeader = true,
                emptyMessage = "从左侧选择教学楼",
                emptyHint = "选择后显示该楼教室的排课/调课/考试占用。",
                modifier = Modifier.weight(0.68f).fillMaxHeight(),
            )
        }
    } else {
        // 紧凑端：只列教学楼；点选后同步写选中（不等待网络）再原生 push，
        // 详情页打开后由上面的 LaunchedEffect 触发查询，动画不被请求延迟。
        OccupancyBuildingList(
            buildings = state.buildings,
            showListHeading = false,
            onSelect = { building ->
                model.selectBuilding(building)
                onOpenBuilding()
            },
            modifier = modifier.fillMaxSize(),
        )
    }
}

/**
 * 教室占用二级页（紧凑端原生详情页）：周/星期筛选 + 节次时段 + 图例 + 教室卡片。
 * 返回依赖顶栏/系统边缘手势，页内不再放「返回教学楼」；标题由 shell 显示楼名。
 */
@Composable
fun ClassroomOccupancyBuildingWorkspace(
    model: ClassroomOccupancyScreenModel,
    /** 由应用壳提供会话感知刷新；独立预览/测试时回退到模型刷新。 */
    onRefresh: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val state by model.state.collectAsState()
    val scope = rememberCoroutineScope()
    val refresh: () -> Unit = onRefresh ?: fun() {
        scope.launch { model.refresh() }
    }
    LaunchedEffect(model) {
        // 详情页可能是原生二级页直接重建（initialize 幂等、无网络）。
        model.initialize()
    }
    // 详情页同样后台预取校历（幂等）；从一级页已拉过则瞬间返回。
    LaunchedEffect(model) {
        model.ensureWeekDatesLoaded()
    }
    // 详情页重建（原生 push 后模型已含选中楼但未查询）时补一次查询。
    LaunchedEffect(state.selectedBuilding) {
        val building = state.selectedBuilding
        if (building != null && state.queryState == ClassroomOccupancyQueryState.Idle) {
            refresh()
        }
    }
    OccupancyDetail(
        state = state,
        model = model,
        onRefresh = refresh,
        // 楼名与刷新在顶栏；页内只保留数据窗口说明与筛选。
        showBuildingHeader = false,
        emptyMessage = "正在打开教学楼…",
        emptyHint = "若长时间无内容，请返回后重新选择。",
        modifier = modifier.fillMaxSize(),
    )
}

/** 教学楼列表：整块圆角容器 + 行间细分隔线 + chevron，与“更多”页分块列表一致。 */
@Composable
private fun OccupancyBuildingList(
    buildings: List<OccupancyBuilding>,
    showListHeading: Boolean,
    onSelect: (OccupancyBuilding) -> Unit,
    modifier: Modifier,
) {
    // 与成绩/作业/更多一致：紧凑端水平 16.dp，避免卡片贴边占满屏宽。
    val listState = rememberLazyListState()
    // CompositionLocal 不能在 LazyColumn 的 DSL 作用域里读，提到可组合上下文。
    val topClearance = LocalTopBarClearance.current
    // 真实偏移上报给壳层算玻璃浓度（手势累加会漂，读列表状态不会）。
    TopScrollLazyColumn(
        state = listState,
        modifier = modifier
            .desktopTouchScroll(listState)
            .padding(horizontal = 16.dp)
            .padding(top = if (topClearance > 0.dp) 0.dp else 8.dp),
        contentPadding = PaddingValues(
            // 首项靠内部顶边距让开原生栏（外层已不再占位）：8.dp 还原起笔位置。
            top = 8.dp + topClearance,
            bottom = 16.dp + LocalBottomBarClearance.current,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showListHeading) {
            item(key = "list-heading") {
                Text(
                    "选择教学楼",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }
        }
        item(key = "building-list") {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    buildings.forEachIndexed { index, building ->
                        Surface(
                            onClick = { onSelect(building) },
                            color = Color.Transparent,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    building.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                )
                                if (building.name in CLASSROOM_BUILDINGS) {
                                    PeopleTag(onClick = { onSelect(building) })
                                    Spacer(Modifier.width(12.dp))
                                }
                                OccupancyEntryChevron()
                            }
                        }
                        if (index < buildings.lastIndex) {
                            Spacer(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp)
                                    .height(0.5.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant.accessibleAlpha(0.55f)),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 与人数估计相邻的轻量查询入口。 */
@Composable
private fun PeopleTag(onClick: () -> Unit, loading: Boolean = false) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Surface(onClick = onClick, enabled = !loading,
            shape = RoundedCornerShape(5.dp),
            color = MaterialTheme.colorScheme.primaryContainer.accessibleAlpha(0.6f),
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.semantics { contentDescription = "查询当前人数估计" },
        ) {
            Text(if (loading) "查询中" else "人数", style = MaterialTheme.typography.labelSmall,
                maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
}

@Composable
private fun OccupancyEntryChevron() {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier = Modifier.size(8.dp, 14.dp)) {
        val strokeWidth = 1.8.dp.toPx()
        val mid = size.height / 2
        drawLine(
            color,
            Offset(2.dp.toPx(), 2.dp.toPx()),
            Offset(size.width - 1.dp.toPx(), mid),
            strokeWidth,
            cap = StrokeCap.Round,
        )
        drawLine(
            color,
            Offset(size.width - 1.dp.toPx(), mid),
            Offset(2.dp.toPx(), size.height - 2.dp.toPx()),
            strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

/**
 * 选中楼后的占用视图：周/学期选择 + 星期 chips + 节次时段说明 + 图例 + 教室卡片。
 * expanded 时楼名标题在页内（带刷新按钮）；compact 时标题在 shell 顶栏。
 * 弹层状态 [showWeekPicker] 存在本层，二级页重建（如原生返回重进）会自动复位。
 */
@Composable
private fun OccupancyDetail(
    state: ClassroomOccupancyUiState,
    model: ClassroomOccupancyScreenModel,
    onRefresh: () -> Unit,
    showBuildingHeader: Boolean,
    emptyMessage: String,
    emptyHint: String,
    modifier: Modifier,
) {
    var showWeekPicker by remember { mutableStateOf(false) }
    // 弹层选周必须挂这个 scope：弹层 dismiss 会销毁弹层自己的 scope，否则 selectWeek 被取消 → 「同步中」卡死。
    val hostScope = rememberCoroutineScope()
    val selected = state.selectedBuilding
    if (selected == null) {
        Surface(modifier = modifier, color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(emptyMessage, style = MaterialTheme.typography.titleLarge)
                Text(
                    emptyHint,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        return
    }

    LaunchedEffect(selected.id) { model.refreshPeople() }
    val nowLocal = rememberOccupancyNow()
    val selectedSchoolDate = model.weekDateOf(state.selectedWeek)?.startDate
        ?.plus(state.selectedWeekday - 1, DateTimeUnit.DAY) ?: nowLocal.date
    val viewingCurrentSchedule = state.selectedSemester == null &&
        !state.isNonTeachingWeek &&
        state.selectedWeek == model.currentWeek &&
        state.selectedWeekday == nowLocal.dayOfWeek.isoDayNumber
    val currentPeriod = if (viewingCurrentSchedule) {
        currentOrNextOccupancyPeriod(nowLocal.hour * 60 + nowLocal.minute)
    } else {
        null
    }
    val upcomingPeriod = currentPeriod != null && currentOccupancyPeriod(nowLocal.hour * 60 + nowLocal.minute) == null
    // 与其它页一致水平 16.dp；筛选与说明留给列表剩余高度。
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Column(
            modifier = modifier.padding(horizontal = 16.dp).padding(top = 2.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (showBuildingHeader) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        selected.name,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Button(onClick = onRefresh, enabled = !state.isLoading) { Text("刷新") }
                }
            }

            if (selected.name in CLASSROOM_BUILDINGS) {
                Text(
                    "人数估计由第三方提供" + state.peopleSnapshotRange.takeIf { it.isNotEmpty() }
                        ?.let { " · ${classroomPeopleRangeOnOneLine(it)}" }.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            }

            // 一行日期工具区；星期与周次保持可用，不占据教室列表主体。
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    OccupancyCompactDaySelector(state.selectedWeekday, onSelect = { model.selectWeekday(it) })
                }
                ClassroomOccupancyFilters(state, model, onOpenWeekPicker = { showWeekPicker = true })
            }
            var showSlotTimes by remember { mutableStateOf(false) }
            Column(modifier = Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OccupancyLegendRow(showSlotTimes, onToggleSlotTimes = { showSlotTimes = !showSlotTimes })
                AnimatedVisibility(visible = showSlotTimes, enter = fadeIn(), exit = fadeOut()) {
                    SlotTimeRangesLegend(selectedSchoolDate)
                }
            }
            if (state.isNonTeachingWeek) {
                NonTeachingOccupancyState(
                    startDate = state.selectedNonTeachingWeekStart,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
            } else when (val query = state.queryState) {
                ClassroomOccupancyQueryState.Idle, ClassroomOccupancyQueryState.Loading -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator()
                        Text("正在查询教室占用…", modifier = Modifier.padding(top = 10.dp))
                    }
                }
                is ClassroomOccupancyQueryState.Failed -> {
                    AppErrorBanner(
                        message = when (query.reason) {
                            ClassroomOccupancySyncFailure.NETWORK -> "无法连接教务系统，请检查网络后重试。"
                            ClassroomOccupancySyncFailure.SESSION_EXPIRED -> "教务会话已过期，请点击右上角刷新重试登录。"
                            ClassroomOccupancySyncFailure.MALFORMED_RESPONSE -> "教务教室页面结构已变化，暂时无法解析。"
                        },
                        onRetry = onRefresh,
                    )
                }
                is ClassroomOccupancyQueryState.Loaded -> {
                    // 刷新进度只靠 shell 顶栏「同步中」；页内不再叠一条 LinearProgress，避免双进度条。
                    // 有旧列表时刷新中继续展示；无列表时整页转圈（首查/空结果再刷）。
                    if (query.rooms.isEmpty()) {
                        if (query.refreshing) {
                            Column(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                CircularProgressIndicator()
                                Text("正在查询教室占用…", modifier = Modifier.padding(top = 10.dp))
                            }
                        } else {
                            Box(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "当前条件下没有教室占用数据",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        val freeRooms = if (currentPeriod != null) {
                            currentFreeRoomNames(query.rooms, state.selectedWeekday, currentPeriod)
                        } else {
                            emptyList()
                        }
                        val listState = rememberLazyListState()
                        if (viewingCurrentSchedule) {
                            Text(
                                if (currentPeriod == null) "今日节次已结束" else currentFreeSummary(currentPeriod, freeRooms, upcoming = upcomingPeriod),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().semantics {
                                    contentDescription = if (currentPeriod == null) {
                                        "今日节次已结束"
                                    } else {
                                        currentFreeSummary(currentPeriod, freeRooms, upcoming = upcomingPeriod)
                                    }
                                },
                            )
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.weight(1f, fill = true).desktopTouchScroll(listState),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 8.dp + LocalBottomBarClearance.current),
                        ) {
                            items(query.rooms, key = ClassroomOccupancy::room) { room ->
                                ClassroomOccupancyCard(
                                    room = room, weekday = state.selectedWeekday,
                                    schoolDate = selectedSchoolDate,
                                    currentPeriod = currentPeriod,
                                    people = matchingRoomPeople(room.room, state.people),
                                    supportsPeople = selected.name in CLASSROOM_BUILDINGS,
                                    peopleLoading = state.peopleLoading,
                                    onRefreshPeople = { hostScope.launch { model.refreshPeople() } },
                                )
                            }
                        }
                    }
                }
            }

        }
    }

    if (showWeekPicker) {
        OccupancyWeekPickerSheet(
            state = state,
            model = model,
            // 必须用详情页 scope 发起查询：弹层 onClick 里立刻 onDismiss 会销毁弹层
            // 自己的 rememberCoroutineScope，把 selectWeek 协程取消掉 → 「同步中」永不结束。
            hostScope = hostScope,
            onDismiss = { showWeekPicker = false },
        )
    }
}

/**
 * 学期 + 教学周选择弹层。
 * [hostScope] 必须来自详情页：弹层 dismiss 会销毁弹层自己的 scope，
 * 若 selectWeek 挂在弹层 scope 上会被取消 → 「同步中」永不结束。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun OccupancyWeekPickerSheet(
    state: ClassroomOccupancyUiState,
    model: ClassroomOccupancyScreenModel,
    hostScope: kotlinx.coroutines.CoroutineScope,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(Unit) {
        model.ensureSemestersLoaded()
        model.ensureWeekDatesLoaded()
    }
    AppleSheet(
        onDismissRequest = onDismiss,
        title = "学期与教学周",
        needsFullHeight = true,
    ) {
        val pickerScrollState = rememberScrollState()
        Column(
            modifier = Modifier.fillMaxWidth()
                .sheetBodyScroll(pickerScrollState)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "学期",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            SemesterChipsRow(
                state = state,
                model = model,
                hostScope = hostScope,
                onDismiss = onDismiss,
            )
            Text(
                "教学周",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "周次对应日期来自学校校历，供参考。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val weekSlots = model.weekSlots()
                FilterChip(
                    selected = state.selectedNonTeachingWeekStart == null &&
                        state.selectedWeek == model.currentWeek,
                    onClick = {
                        onDismiss()
                        hostScope.launch { model.selectWeek(model.currentWeek) }
                    },
                    label = {
                        WeekChipLabel(
                            date = model.weekDateOf(model.currentWeek),
                            primary = "本周（第${model.currentWeek}周）",
                        )
                    },
                )
                if (weekSlots.isEmpty()) {
                    (MIN_WEEK..MAX_WEEK).forEach { week ->
                        FilterChip(
                            selected = state.selectedNonTeachingWeekStart == null &&
                                state.selectedWeek == week,
                            onClick = {
                                onDismiss()
                                hostScope.launch { model.selectWeek(week) }
                            },
                            label = {
                                WeekChipLabel(
                                    date = model.weekDateOf(week),
                                    primary = "第${week}周",
                                )
                            },
                        )
                    }
                } else {
                    weekSlots.forEach { slot ->
                        FilterChip(
                            selected = if (slot.isNonTeachingWeek) {
                                state.selectedNonTeachingWeekStart == slot.startDate
                            } else {
                                state.selectedNonTeachingWeekStart == null &&
                                    state.selectedWeek == slot.teachingWeek
                            },
                            onClick = {
                                onDismiss()
                                if (slot.isNonTeachingWeek) {
                                    model.selectNonTeachingWeek(slot.startDate)
                                } else {
                                    slot.teachingWeek?.let { week ->
                                        hostScope.launch { model.selectWeek(week) }
                                    }
                                }
                            },
                            label = {
                                if (slot.isNonTeachingWeek) {
                                    NonTeachingWeekChipLabel(slot.startDate)
                                } else {
                                    WeekChipLabel(
                                        date = model.weekDateOf(slot.teachingWeek ?: MIN_WEEK),
                                        primary = "第${slot.teachingWeek}周",
                                    )
                                }
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

/** 学期 chips：横滑 Row，「当前学期」在前，其后新到旧。 */
@Composable
private fun SemesterChipsRow(
    state: ClassroomOccupancyUiState,
    model: ClassroomOccupancyScreenModel,
    hostScope: kotlinx.coroutines.CoroutineScope,
    onDismiss: () -> Unit,
) {
    val scrollState = rememberScrollState()
    val selectedIndex = state.selectedSemester?.let { semester ->
        state.semesters.indexOf(semester).takeIf { it >= 0 }?.plus(1)
    } ?: 0
    val density = LocalDensity.current
    LaunchedEffect(selectedIndex, state.semesters.size) {
        with(density) { scrollState.scrollTo((selectedIndex * 132).dp.roundToPx()) }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .desktopTouchScroll(scrollState, orientation = Orientation.Horizontal),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val currentLabel = state.currentSemesterLabel
        FilterChip(
            selected = state.selectedSemester == null,
            onClick = {
                onDismiss()
                hostScope.launch { model.selectSemester(null) }
            },
            label = {
                Text(
                    if (currentLabel != null) "当前学期（$currentLabel）" else "当前学期",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                )
            },
        )
        state.semesters.forEach { semester ->
            FilterChip(
                selected = state.selectedSemester == semester,
                onClick = {
                    onDismiss()
                    hostScope.launch { model.selectSemester(semester) }
                },
                label = {
                    Text(semester.label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                },
            )
        }
    }
}

/** 周 chip 文案：上行周次，下行校历日期（有数据时，次要色小字）。 */
@Composable
private fun WeekChipLabel(
    date: OccupancyWeekDate?,
    primary: String,
) {
    if (date == null) {
        Text(primary, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(primary, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            Text(
                "${date.startMonthDay}-${date.endMonthDay}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun NonTeachingWeekChipLabel(startDate: LocalDate) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("非教学周", style = MaterialTheme.typography.labelMedium, maxLines = 1)
        Text(
            displayWeekRange(startDate),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

private fun displayWeekRange(startDate: LocalDate): String {
    val endDate = startDate.plus(6, DateTimeUnit.DAY)
    return "${displayMonthDay(startDate)}–${displayMonthDay(endDate)}"
}

private fun displayMonthDay(date: LocalDate): String = "${date.month.ordinal + 1}/${date.day}"

/** 筛选区：周选择箭头 + 可点击周文本（开学期/周弹层）。星期条已拆到详情层。 */
@Composable
private fun ClassroomOccupancyFilters(
    state: ClassroomOccupancyUiState,
    model: ClassroomOccupancyScreenModel,
    onOpenWeekPicker: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    Row(

        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        WeekArrow(
            label = "‹",
            contentDescription = "上一周",
            enabled = model.canMoveWeekBy(-1),
            onClick = { scope.launch { model.moveWeekBy(-1) } },
        )
        // 次要周次入口；学期和完整日期范围保留在弹层中。
        Surface(
            onClick = onOpenWeekPicker,
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            shape = RoundedCornerShape(999.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (state.isNonTeachingWeek) "非教学周" else "第 ${state.selectedWeek} 周",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )

                }
                Text(
                    "▾",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
        WeekArrow(
            label = "›",
            contentDescription = "下一周",
            enabled = model.canMoveWeekBy(1),
            onClick = { scope.launch { model.moveWeekBy(1) } },
        )
    }
}

@Composable
private fun NonTeachingOccupancyState(
    startDate: LocalDate?,
    modifier: Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant.accessibleAlpha(0.48f),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("非教学周", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            startDate?.let {
                Text(
                    displayWeekRange(it),
                    modifier = Modifier.padding(top = 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "校历未安排教学周，教室占用查询不发送虚构周数。",
                modifier = Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 星期选择：固定单行七等分（对齐课程表 CompactDaySelector 的写法）。 */
@Composable
private fun OccupancyCompactDaySelector(
    selectedDay: Int,
    onSelect: (Int) -> Unit,
) {
    val labels = listOf("一", "二", "三", "四", "五", "六", "日")
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.accessibleAlpha(0.48f),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            labels.forEachIndexed { index, label ->
                val selected = selectedDay == index + 1
                Surface(
                    onClick = { onSelect(index + 1) },
                    modifier = Modifier.weight(1f).heightIn(min = 32.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color.Transparent
                    },
                    contentColor = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    shape = RoundedCornerShape(11.dp),
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekArrow(
    label: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    // Surface onClick 自带 ripple，与“更多”菜单等可点元素一致。
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier.semantics { this.contentDescription = contentDescription },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** 7 个节次完整时间段（与 aa stuschedule 表头一致，每节为两小节连上的大节）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlotTimeRangesLegend(schoolDate: LocalDate) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SLOT_TIME_RANGES.forEachIndexed { index, range ->
            Text(
                "第${index + 1}节 ${displaySchoolClockText(range, schoolDate)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 点状图例与时段说明入口；不使用大块彩色按钮占据列表视口。
 */
@Composable
private fun OccupancyLegendRow(showSlotTimes: Boolean, onToggleSlotTimes: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        legendEntries().forEach { (kind, label) ->
            val (bg, _) = occupancyCellColors(kind)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.size(7.dp).background(bg, RoundedCornerShape(2.dp)))
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Surface(onClick = onToggleSlotTimes, color = Color.Transparent, shape = RoundedCornerShape(6.dp)) {
            Text(if (showSlotTimes) "时段▴" else "时段▾", modifier = Modifier.padding(vertical = 6.dp),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun legendEntries(): List<Pair<OccupancyKind, String>> = listOf(
    OccupancyKind.FREE to "空闲",
    OccupancyKind.SCHEDULED to "排课",
    OccupancyKind.RESCHEDULED to "调课",
    OccupancyKind.EXAM to "考试",
    OccupancyKind.EXPERIMENT to "实验",
    // 「其他」合并未知兜底：格子仍可能染未知色，图例不单列，凑齐六格 + 时段钮。
    OccupancyKind.OTHER to "其他",
)

/**
 * 占用格配色（背景 to 文字）。
 * 空闲用明确的浅绿，和其他占用态拉开对比（原先 surfaceVariant 太接近「其他/未知」）。
 * 实验改用 secondary 偏蓝绿容器，避免与空闲纯绿撞色；其余仍对齐教务语义。
 */
@Composable
private fun occupancyCellColors(kind: OccupancyKind): Pair<Color, Color> = when (kind) {
    // 空闲：语义绿（对比度按当前表面现场求解），亮/暗主题都比灰阶好认。
    OccupancyKind.FREE -> monetSemanticColors().submitted.let { it.container to it.onContainer }
    OccupancyKind.SCHEDULED ->
        MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    OccupancyKind.RESCHEDULED ->
        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    OccupancyKind.EXAM ->
        MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    // 实验：与空闲绿区分，用主题 secondary（偏蓝绿/紫绿，不跟 #D8F5E2 撞）。
    OccupancyKind.EXPERIMENT ->
        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    OccupancyKind.OTHER ->
        MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    OccupancyKind.UNKNOWN ->
        MaterialTheme.colorScheme.surfaceVariant.accessibleAlpha(0.6f) to
            MaterialTheme.colorScheme.onSurfaceVariant
}

/** 教室卡片：`SY101 · 90 座` + 所选星期的 7 节占用格（格内含节次号与开始时间）。 */
@Composable
internal fun ClassroomOccupancyCard(
    room: ClassroomOccupancy,
    weekday: Int,
    people: team.bjtuss.bjtuselfservice.shared.domain.classroom.ClassroomCapacity? = null,
    supportsPeople: Boolean = false,
    peopleLoading: Boolean = false,
    currentPeriod: Int? = null,
    onRefreshPeople: () -> Unit = {},
    schoolDate: LocalDate = team.bjtuss.bjtuselfservice.shared.domain.time.schoolNow().date,
) {
    ElevatedCard(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(room.room, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    if (room.capacity > 0) Text("${room.capacity}座", style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (supportsPeople) {
                    Text(people?.let { "估计 ${it.used}/${it.capacity}" } ?: "估计 —",
                        style = MaterialTheme.typography.labelSmall, maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    PeopleTag(onClick = onRefreshPeople, loading = peopleLoading)
                }
                currentPeriod?.let { period -> CurrentOccupancyTag(room.kindAt(weekday, period)) }
            }
            // 光晕直接画在当前格子上并盖住邻格，允许轻轻染到相邻格子。
            Box {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (1..7).forEach { period ->
                        OccupancyCell(
                            kind = room.kindAt(weekday, period),
                            period = period,
                            schoolDate = schoolDate,
                            emphasized = currentPeriod == period,
                            modifier = Modifier.weight(1f).then(
                                if (currentPeriod == period) {
                                    Modifier.zIndex(1f).currentPeriodGlow(room.kindAt(weekday, period))
                                } else {
                                    Modifier
                                },
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** 卡片右上角的当前节次状态：空闲 / 占用，配色取当前格子那一套，和发光的格子对得上。未知不标。 */
@Composable
private fun CurrentOccupancyTag(kind: OccupancyKind) {
    if (kind == OccupancyKind.UNKNOWN) return
    val free = kind == OccupancyKind.FREE
    val (background, content) = occupancyCellColors(kind)
    Text(
        if (free) "空闲" else "占用",
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = content,
        maxLines = 1,
        modifier = Modifier
            .background(background, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp)
            .semantics { contentDescription = if (free) "当前节次空闲" else "当前节次占用" },
    )
}

/**
 * 占用格：上行节次号 + 下行开始时间（如「1 / 08:00」）。
 * 时间来自 [SLOT_TIME_RANGES]，与教务 stuschedule 表头一致。
 */
@Composable
private fun OccupancyCell(
    schoolDate: LocalDate,
    kind: OccupancyKind,
    period: Int,
    emphasized: Boolean,
    modifier: Modifier,
) {
    val (background, content) = occupancyCellColors(kind)
    val startTime = SLOT_TIME_RANGES.getOrNull(period - 1)?.substringBefore('-')?.let { displaySchoolClockText(it, schoolDate) } ?: ""
    Surface(
        color = background,
        contentColor = content,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
            .height(36.dp)
            .semantics {
                contentDescription = buildString {
                    append("第${period}节 $startTime ${kind.name}")
                    if (emphasized) append(" 当前节次")
                }
            },
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "$period",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (emphasized) FontWeight.ExtraBold else FontWeight.SemiBold,
                fontSize = if (emphasized) 13.sp else 11.sp,
                lineHeight = 13.sp,
                maxLines = 1,
            )
            Text(
                startTime,
                style = MaterialTheme.typography.labelSmall,
                fontSize = if (emphasized) 9.5.sp else 9.sp,
                fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Normal,
                lineHeight = 12.sp,
                maxLines = 1,
            )
        }
    }
}

/**
 * 当前节次的光晕：向四周均匀散开、不偏移、不描边，颜色取格子自身那一套；画在格子上方，会轻微染到邻格。
 * 浅色主题格子是浅粉/浅绿，同色光在白卡上看不出，改用同色系的深色（格子文字色）半透明发光。
 * 深色主题保留格子色相、拉高饱和度和亮度，外圈本色柔光，内圈一道偏白的细亮边，红格也能看清边缘。
 */
@Composable
private fun Modifier.currentPeriodGlow(kind: OccupancyKind): Modifier {
    val (background, content) = occupancyCellColors(kind)
    val shape = RoundedCornerShape(6.dp)
    if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) {
        return dropShadow(shape, Shadow(radius = 10.dp, color = content.copy(alpha = 0.42f), spread = 3.dp))
    }
    // 「其他」格是带一点蓝的灰，放大饱和度会变成明显的蓝光，只提亮不加色。
    val neutral = kind == OccupancyKind.OTHER || kind == OccupancyKind.UNKNOWN
    val vivid = vividGlowColor(background, neutral)
    return dropShadow(shape, Shadow(radius = 14.dp, color = vivid.copy(alpha = 0.85f), spread = 2.dp))
        .dropShadow(shape, Shadow(radius = 4.dp, color = lerp(vivid, Color.White, 0.45f), spread = 1.dp))
}

/** 保留格子色相，把饱和度和亮度拉高，得到深色背景上“发光”的本色；灰色格子只提亮不加色。 */
private fun vividGlowColor(base: Color, neutral: Boolean = false): Color {
    val r = base.red
    val g = base.green
    val b = base.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val hue = when {
        delta == 0f -> 0f
        max == r -> 60f * (((g - b) / delta).mod(6f))
        max == g -> 60f * ((b - r) / delta + 2f)
        else -> 60f * ((r - g) / delta + 4f)
    }
    val saturation = if (max == 0f) 0f else delta / max
    return if (neutral || saturation < 0.12f) {
        Color.hsv(hue, minOf(saturation, 0.08f), 0.85f)
    } else {
        Color.hsv(hue, 0.78f, 0.95f)
    }
}

/** 北京时间的“现在”：当前节次按北京时间的节次表判断。 */
@Composable
private fun rememberOccupancyNow(): LocalDateTime {
    var now by remember {
        mutableStateOf(schoolNow())
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = schoolNow()
        }
    }
    return now
}

/** 去掉年份，只留月日和时间，避免「人数估计由第三方提供」折成两行。 */
internal fun classroomPeopleRangeOnOneLine(range: String): String {
    if (range.isEmpty()) return range
    val parts = range.split('—')
    if (parts.size == 2) {
        return stripClassroomPeopleYear(parts[0]) + "—" + stripClassroomPeopleYear(parts[1])
    }
    return stripClassroomPeopleYear(range)
}

private fun stripClassroomPeopleYear(value: String): String {
    val trimmed = value.trim()
    return Regex("""^\d{4}-(.+)$""").matchEntire(trimmed)?.groupValues?.get(1) ?: trimmed
}
