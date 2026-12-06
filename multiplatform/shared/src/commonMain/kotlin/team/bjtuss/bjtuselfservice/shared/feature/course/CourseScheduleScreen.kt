package team.bjtuss.bjtuselfservice.shared.feature.course

import team.bjtuss.bjtuselfservice.shared.feature.common.expressiveClick
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.common.expressivePress
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveDetailPane
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveEmptyStateCard
import team.bjtuss.bjtuselfservice.shared.feature.common.DetailPaneIcon
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveDetailScroll
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.presentation.course.CourseCategoryColors
import team.bjtuss.bjtuselfservice.shared.presentation.course.CourseColorCategory
import team.bjtuss.bjtuselfservice.shared.presentation.course.colorCategory
import team.bjtuss.bjtuselfservice.shared.presentation.course.courseCategoryColors

import team.bjtuss.bjtuselfservice.shared.domain.course.eventDates
import team.bjtuss.bjtuselfservice.shared.domain.course.eventDatesLabel

import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance

import team.bjtuss.bjtuselfservice.shared.feature.common.WorkspaceEmptyState
import team.bjtuss.bjtuselfservice.shared.feature.common.WorkspaceLoadingState
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheetOrAlert

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopPagerWheel
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopPagerWheelEnabled
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import team.bjtuss.bjtuselfservice.shared.domain.course.displayScheduleCourseName
import team.bjtuss.bjtuselfservice.shared.domain.course.displayTitleWithTeacher
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import team.bjtuss.bjtuselfservice.shared.accessibleAlpha
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleSyncFailure
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.course.coursesForWeek
import team.bjtuss.bjtuselfservice.shared.domain.course.displayCoursePlace
import team.bjtuss.bjtuselfservice.shared.domain.course.parseCourseWeeks
import team.bjtuss.bjtuselfservice.shared.domain.course.classTimeRange
import team.bjtuss.bjtuselfservice.shared.domain.time.schoolClockTextsAreUniform
import team.bjtuss.bjtuselfservice.shared.domain.time.displayTimeZone
import team.bjtuss.bjtuselfservice.shared.domain.time.schoolNow
import team.bjtuss.bjtuselfservice.shared.domain.time.displaySchoolClockText
import team.bjtuss.bjtuselfservice.shared.domain.time.schoolTimeConversionNote
import team.bjtuss.bjtuselfservice.shared.domain.course.isStaggered
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import team.bjtuss.bjtuselfservice.shared.domain.grade.CourseType
import team.bjtuss.bjtuselfservice.shared.domain.grade.courseTypeForCourseName
import team.bjtuss.bjtuselfservice.shared.domain.grade.displayName
import team.bjtuss.bjtuselfservice.shared.calendar.SystemCalendarGateway
import team.bjtuss.bjtuselfservice.shared.feature.calendar.CourseCalendarExportSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppErrorBanner
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.files.FileGateway
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetBodyScroll
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.datetime.LocalDateTime
import team.bjtuss.bjtuselfservice.shared.domain.home.parseHmRange
import team.bjtuss.bjtuselfservice.shared.feature.common.ConnectedChoiceRow
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardRow
import team.bjtuss.bjtuselfservice.shared.feature.common.connectedGroupShape
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.theme.ContentMotion
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberContentMotion
import team.bjtuss.bjtuselfservice.shared.presentation.course.courseCategoryAccent
import team.bjtuss.bjtuselfservice.shared.presentation.course.courseColorCategory

/** 详情/网格等完整日名。 */
private val dayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
/**
 * 紧凑端日选择：单字保证任意机型单行七等分；比「周一」或 Mon 更省宽。
 * 选中态用容器色区分，不依赖长文案。
 */
private val compactDayLabels = listOf("一", "二", "三", "四", "五", "六", "日")
private val compactSlotLabels = listOf(
    "1\n08:00",
    "2\n10:10",
    "3\n12:10",
    "4\n14:10",
    "5\n16:20",
    "6\n19:00",
    "7\n21:00",
)
private val slotLabels = listOf(
    "第一节\n08:00–09:50",
    "第二节\n10:10–12:00",
    "第三节\n12:10–14:00",
    "第四节\n14:10–16:00",
    "第五节\n16:20–18:10",
    "第六节\n19:00–20:50",
    "第七节\n21:00–21:50",
)
private const val MILLIS_PER_DAY = 86_400_000L

/** 设置里的「错峰上课时间」；壳层统一提供。原生 sheet 是独立组合，进 sheet 前要读出来显式传。 */
internal val LocalStaggeredClassTimes = staticCompositionLocalOf { false }

/**
 * 网格色块的纵向位置。错峰课不新增节次，只把色块微微下移：顶边让出约 1/8 格（最多 7dp），
 * 底边越过格子内边距压到格线上，读起来是“比这一节晚一点开始、稍晚结束”。
 */
private fun Modifier.courseBlockPlacement(course: Course, cellHeight: Dp, staggered: Boolean): Modifier {
    if (!course.isStaggered(staggered)) {
        return offset(y = cellHeight * course.eventSlotOffset).height(cellHeight * course.eventSlotHeight)
    }
    val shift = (cellHeight * 0.125f).coerceAtMost(7.dp)
    return offset(y = shift).height(cellHeight - shift + minOf(shift, 2.dp))
}

/** 所选北京周的实际上课日期，供课程详情使用该日的夏令时偏移。 */
internal fun Course.dateInWeek(weekStartDate: LocalDate?): LocalDate =
    weekStartDate?.plusDays((courseLocationIndex % 8 - 1).coerceIn(0, 6))
        ?: schoolNow().date

/** "10:30-12:20" → "10:30–12:20"，与节次标签的排版一致。 */
private fun Course.displayClassTime(staggered: Boolean, schoolDate: LocalDate): String? =
    classTimeRange(staggered)?.replace('-', '–')?.let { displaySchoolClockText(it, schoolDate) }

/** 节次标签里的北京时间换成手机时区；东八区原样。 */
private fun slotLabel(slot: Int, schoolDate: LocalDate): String = displaySchoolClockText(slotLabels[slot], schoolDate)

/** 有具体日期的事件（实验、考试）按它自己的北京日期换算时刻。 */
private fun Course.displayEventTime(occurrenceDate: LocalDate? = null): String? = scheduleEventTime?.let { time ->
    val date = occurrenceDate?.takeIf { it.toString() in eventDates } ?: (scheduleEventDates.firstOrNull() ?: scheduleEventDate)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    if (date != null) displaySchoolClockText(time, date) else displaySchoolClockText(time, occurrenceDate ?: schoolNow().date)
}

/** 共享周轴无法表达周内夏令时变化；此时仅保留节次，时刻移到各课程格内。 */
internal fun weekNeedsOccurrenceClocks(weekStartDate: LocalDate?, zone: kotlinx.datetime.TimeZone = displayTimeZone()): Boolean =
    weekStartDate != null && !schoolClockTextsAreUniform(slotLabels,
        (0..6).map { weekStartDate.plusDays(it) }, zone)

private fun Course.displayStartTime(staggered: Boolean, schoolDate: LocalDate): String? =
    (displayEventTime(schoolDate) ?: displayClassTime(staggered, schoolDate))
        ?.substringBefore('–')?.substringBefore('-')
        ?.replace("前日 ", "前日\n")?.replace("次日 ", "次日\n")

@OptIn(
    ExperimentalLayoutApi::class,
    ExperimentalMaterial3Api::class,
)
@Composable
fun CourseScheduleWorkspace(
    state: CourseScheduleUiState,
    courseTypesByCode: Map<String, CourseType>?,
    expanded: Boolean,
    model: CourseScheduleScreenModel,
    fileGateway: FileGateway,
    systemCalendarGateway: SystemCalendarGateway,
    showCalendarExportSheet: Boolean,
    onDismissCalendarExport: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier,
                                        ) {
    var showSchedulePicker by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    val weekScrollAccumulator = remember { CourseWeekScrollAccumulator() }
    val useFingerWeekPager = shouldUseFingerWeekPager(currentPlatform())

    // 只灌缓存；网络自动同步由 AuthenticatedAppShell 在登录成功后触发（可重试）。
    LaunchedEffect(model) {
        model.initialize(refreshFromNetwork = false)
    }

    Column(
        modifier = if (expanded) {
            modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        } else {
            modifier.padding(horizontal = 16.dp).padding(top = 8.dp)
        },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 同步态在 DestinationPage 顶栏；此处不再放页内「同步课表」。
        state.failure?.let { failure ->
            CourseFailureBanner(
                failure = failure,
                hasContent = state.courses.isNotEmpty(),
                onRetry = onRefresh,
                onDismiss = model::dismissFailure,
            )
        }

        when {
            state.isLoading && state.courses.isEmpty() && !expanded -> CourseLoadingState()
            else -> {
                if (expanded) {
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (state.scheduleCourses.isEmpty() && !state.isNonTeachingWeek) {
                            Box(Modifier.weight(0.65f).fillMaxHeight()) {
                                if (state.isLoading) CourseLoadingState() else CourseEmptyState(state.scheduleType, onRefresh)
                            }
                        } else if (state.dateOutsideTeachingWeeks && state.selectedNonTeachingWeekStart == null) {
                            NonTeachingDateState(state.selectedDate, Modifier.weight(0.65f).fillMaxHeight())
                        } else {
                            val weekPaneModifier = Modifier
                                .weight(0.65f)
                                .fillMaxHeight()
                            Column(
                                modifier = if (useFingerWeekPager) {
                                    weekPaneModifier
                                } else {
                                    weekPaneModifier.courseWeekScrollNavigation(weekScrollAccumulator) { direction ->
                                        when (direction) {
                                            CourseWeekScrollDirection.PREVIOUS -> model.moveWeekBy(-1)
                                            CourseWeekScrollDirection.NEXT -> model.moveWeekBy(1)
                                        }
                                    }
                                },
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CourseControlBar(
                                    state = state,
                                    canPrevious = model.canMoveWeekBy(-1),
                                    canNext = model.canMoveWeekBy(1),
                                    onPrevious = { model.moveWeekBy(-1) },
                                    onNext = { model.moveWeekBy(1) },
                                    onOpenPicker = { showSchedulePicker = true },
                                    onOpenDatePicker = { showDatePicker = true },
                                    onBackToCurrentWeek = if (
                                        state.currentWeek > 0 &&
                                        state.selectedWeek != state.currentWeek &&
                                        state.selectedNonTeachingWeekStart == null
                                    ) {
                                        { model.selectWeek(state.currentWeek) }
                                    } else {
                                        null
                                    },
                                )
                                CourseTypeLegend(
                                    mappingLoaded = courseTypesByCode != null,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                if (useFingerWeekPager) {
                                    ExpandedWeekPager(
                                        state = state,
                                        courseTypesByCode = courseTypesByCode,
                                        model = model,
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                    )
                                } else {
                                    AnimatedContent(
                                        targetState = CourseScheduleWeekPage(
                                            teachingWeek = state.selectedWeek.takeIf {
                                                state.selectedNonTeachingWeekStart == null
                                            },
                                            startDate = state.selectedNonTeachingWeekStart
                                                ?: state.weekDate()?.startDate,
                                            isOverview = state.selectedWeek == 0 &&
                                                state.selectedNonTeachingWeekStart == null,
                                        ),
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                        transitionSpec = {
                                            val movingForward = courseWeekTransitionMovesForward(
                                                initial = initialState,
                                                target = targetState,
                                            )
                                            val pagingSpring = spring<IntOffset>(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMediumLow,
                                            )
                                            (slideInHorizontally(
                                                animationSpec = pagingSpring,
                                                initialOffsetX = { width -> if (movingForward) width else -width },
                                            ) + fadeIn(tween(180))) togetherWith
                                                (slideOutHorizontally(
                                                    animationSpec = pagingSpring,
                                                    targetOffsetX = { width -> if (movingForward) -width else width },
                                                ) + fadeOut(tween(140)))
                                        },
                                        label = "desktop-course-week",
                                    ) { page ->
                                        WeekGrid(
                                            courses = state.coursesForPage(page.teachingWeek, page.startDate),
                                            courseTypesByCode = courseTypesByCode,
                                            weekStartDate = page.startDate,
                                            selectedCourseId = state.selectedCourseId,
                                            onOpen = model::showCourseDetails,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }
                        CourseDetailPanel(
                            weekStartDate = state.selectedNonTeachingWeekStart ?: state.weekDate()?.startDate,
                            course = state.selectedCourse,
                            modifier = Modifier.weight(0.35f).fillMaxHeight(),
                        )
                    }
                } else if (state.scheduleCourses.isEmpty() && !state.isNonTeachingWeek) {
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CourseSummary(
                            state = state,
                            compact = true,
                            onOpenPicker = { showSchedulePicker = true },
                            onOpenDatePicker = { showDatePicker = true },
                        )
                        CourseEmptyState(state.scheduleType, onRefresh)
                    }
                } else {
                    // 紧凑端：摘要 + 星期选择 + 日课表同一滚动体。
                    CourseCompactScrollableContent(
                        state = state,
                        courseTypesByCode = courseTypesByCode,
                        model = model,
                        weekScrollAccumulator = weekScrollAccumulator,
                        onOpenPicker = { showSchedulePicker = true },
                        onOpenDatePicker = { showDatePicker = true },
                        onOpen = model::showCourseDetails,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    state.selectedCourse?.let { course ->
                        val staggered = LocalStaggeredClassTimes.current
                        // 详情半屏就能放完 → 允许 medium 停靠（半屏透、全屏实）。
                        AppleSheet(
                            onDismissRequest = model::dismissCourseDetails,
                            title = "课程详情",
                        ) {
                            val detailScrollState = rememberScrollState()
                            CourseDetailContent(
                                course = course,
                                schoolDate = course.dateInWeek(state.selectedNonTeachingWeekStart ?: state.weekDate()?.startDate),
                                staggeredClassTimes = staggered,
                                modifier = Modifier.fillMaxWidth()
                                    .sheetBodyScroll(detailScrollState)
                                    .padding(horizontal = 24.dp, vertical = 8.dp)
                                    .padding(bottom = 20.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSchedulePicker) {
        // iOS 按芯片实际高度展开（超出可用高度时由 sheet 滚动）；其他平台仍全屏展开。
        val fitPickerSheet = currentPlatform().family == PlatformFamily.IOS
        AppleSheet(
            onDismissRequest = { showSchedulePicker = false },
            title = "课表与周数",
            needsFullHeight = !fitPickerSheet,
            fitContentHeight = fitPickerSheet,
        ) {
            val pickerScrollState = rememberScrollState()
            Column(
                modifier = Modifier.fillMaxWidth()
                    .then(
                        if (fitPickerSheet) Modifier
                        else Modifier.verticalScroll(pickerScrollState).desktopTouchScroll(pickerScrollState),
                    )
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    "课表类型",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                ConnectedChoiceRow(
                    options = listOf(CourseScheduleType.CURRENT, CourseScheduleType.SELECTION),
                    selected = state.scheduleType,
                    label = { if (it == CourseScheduleType.CURRENT) "本学期课表" else "选课课表" },
                    onSelect = model::selectScheduleType,
                )
                Text(
                    "教学周",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val weekPages = courseScheduleWeekPages(state)
                    FilterChip(
                        selected = state.selectedWeek == 0 && state.selectedNonTeachingWeekStart == null,
                        onClick = {
                            model.selectWeek(0)
                            showSchedulePicker = false
                        },
                        label = { Text("全部教学周") },
                    )
                    val datedPages = weekPages.filterNot { it.isOverview }
                    if (datedPages.isEmpty()) {
                        (1..COURSE_MAX_WEEK).forEach { week ->
                            FilterChip(
                                selected = state.selectedWeek == week &&
                                    state.selectedNonTeachingWeekStart == null,
                                onClick = {
                                    model.selectWeek(week)
                                    showSchedulePicker = false
                                },
                                label = { Text(courseWeekLabel(state, week)) },
                            )
                        }
                    } else {
                        datedPages.forEach { page ->
                            FilterChip(
                                selected = when {
                                    page.isNonTeachingWeek ->
                                        state.selectedNonTeachingWeekStart == page.startDate
                                    else -> state.selectedNonTeachingWeekStart == null &&
                                        state.selectedWeek == page.teachingWeek
                                },
                                onClick = {
                                    when {
                                        page.isNonTeachingWeek -> page.startDate?.let(model::selectNonTeachingWeek)
                                        else -> page.teachingWeek?.let(model::selectWeek)
                                    }
                                    showSchedulePicker = false
                                },
                                label = {
                                    CourseWeekChipLabel(
                                        primary = page.teachingWeek?.let { week ->
                                            courseWeekLabel(state, week)
                                        } ?: "非教学周",
                                        startDate = page.startDate,
                                    )
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    if (showDatePicker) {
        CourseDatePickerDialog(
            selectedDate = state.selectedDate,
            today = schoolNow().date,
            locateWeekOnly = expanded || state.compactViewMode == CourseCompactViewMode.WEEK,
            onSelect = { date ->
                model.selectDate(date)
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false },
        )
    }

    if (showCalendarExportSheet) {
        val staggered = LocalStaggeredClassTimes.current
        // 导出面板要放课程选择 + 两个动作，半屏放不下 → 全屏展开。
        AppleSheet(
            onDismissRequest = onDismissCalendarExport,
            title = "添加到日历",
            needsFullHeight = true,
        ) {
            CourseCalendarExportSheet(
                courseState = state,
                staggeredClassTimes = staggered,
                fileGateway = fileGateway,
                systemCalendarGateway = systemCalendarGateway,
                onDone = onDismissCalendarExport,
            )
        }
    }
}

/** 手机不在东八区时，在课表标题下说明时刻已换算、格子仍按北京时间排。 */
@Composable
private fun CourseSummary(
    state: CourseScheduleUiState,
    compact: Boolean = false,
    onOpenPicker: () -> Unit,
    onOpenDatePicker: () -> Unit,
) {
    val note = schoolTimeConversionNote()
    if (note == null) {
        CourseSummaryBody(state, compact, onOpenPicker, onOpenDatePicker)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CourseSummaryBody(state, compact, onOpenPicker, onOpenDatePicker)
        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CourseSummaryBody(
    state: CourseScheduleUiState,
    compact: Boolean,
    onOpenPicker: () -> Unit,
    onOpenDatePicker: () -> Unit,
) {
    val typeLabel = if (state.scheduleType == CourseScheduleType.CURRENT) "本学期课表" else "选课课表"
    if (compact) {
        val isOverview = state.compactViewMode == CourseCompactViewMode.WEEK
        val compactWeekLabel = when {
            state.isNonTeachingWeek -> "非教学周"
            state.selectedWeek == 0 -> "全部教学周"
            else -> "第 ${state.selectedWeek} 周"
        }
        val selectedDateSuffix = when {
            state.isNonTeachingWeek -> state.selectedNonTeachingWeekStart
                ?.let { " · ${it.displayWeekRange()}" }
                .orEmpty()
            !isOverview && state.selectedWeek > 0 -> state.selectedDate
                ?.let { " · ${it.displayChineseMonthDay()}" }
                .orEmpty()
            else -> ""
        }
        val subtitle = state.compactSummarySubtitle(includeToday = !isOverview)
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .expressiveClick(MaterialTheme.shapes.medium, onOpenPicker, pressSize = ExpressivePressSize.CONTROL)
                    .padding(horizontal = 2.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    "$typeLabel · $compactWeekLabel$selectedDateSuffix",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                subtitle?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            SummaryAction("前往日期", "选择日期并前往对应课程", onOpenDatePicker)
            Surface(
                onClick = onOpenPicker,
                color = MaterialTheme.colorScheme.controlSurface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.semantics { contentDescription = "切换课表类型与周次" },
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ExchangeArrowsIcon(modifier = Modifier.size(18.dp))
                }
            }
        }
        return
    }
    val weekLabel = when {
        state.isNonTeachingWeek -> state.selectedNonTeachingWeekStart
            ?.displayWeekRange()
            ?: state.selectedDate?.displayDate()
            ?: "非教学周"
        state.selectedWeek == 0 -> "全部教学周"
        else -> "第 ${state.selectedWeek} 周"
    }
    // 副行只保留当前教学周提示；条数对用户无意义，已去掉。
    val subtitle = state.semesterStatusSubtitle()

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
                    .expressiveClick(MaterialTheme.shapes.medium, onOpenPicker, pressSize = ExpressivePressSize.CONTROL)
                    .padding(vertical = 2.dp, horizontal = 4.dp),
            ) {
                Text(
                    "$typeLabel·$weekLabel",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.accessibleAlpha(0.78f),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                SummaryAction("前往日期", "选择日期并前往对应教学周", onOpenDatePicker)
                Surface(
                    onClick = onOpenPicker,
                    color = MaterialTheme.colorScheme.surface.accessibleAlpha(0.86f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.semantics { contentDescription = "切换课表类型与周次" },
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExchangeArrowsIcon(modifier = Modifier.size(19.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryAction(label: String, description: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surface.accessibleAlpha(0.86f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier.semantics { contentDescription = description },
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CourseDatePickerDialog(
    selectedDate: LocalDate?,
    today: LocalDate,
    locateWeekOnly: Boolean,
    onSelect: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val isIos = currentPlatform().family == PlatformFamily.IOS
    val initialMillis = (selectedDate ?: today).toEpochDays() * MILLIS_PER_DAY
    var nativeSelectedDate by remember(selectedDate, today) {
        mutableStateOf(selectedDate ?: today)
    }
    val pickerState = if (!isIos) {
        rememberDatePickerState(initialSelectedDateMillis = initialMillis)
    } else {
        null
    }
    AppleSheetOrAlert(
        onDismissRequest = onDismiss,
        title = "前往日期",
        confirmLabel = if (locateWeekOnly) "前往这一周" else "前往这一天",
        confirmEnabled = isIos || pickerState?.selectedDateMillis != null,
        onConfirm = {
            if (isIos) {
                onSelect(nativeSelectedDate)
            } else {
                pickerState?.selectedDateMillis?.let { millis ->
                    onSelect(LocalDate.fromEpochDays(millis.floorDiv(MILLIS_PER_DAY)))
                }
            }
        },
        todayLabel = if (isIos) "今天" else null,
        onToday = if (isIos) ({ onSelect(today) }) else null,
        dismissLabel = "取消",
        // iOS 按日历实际高度展开（约半屏），不再整屏铺开；超出可用高度时由 sheet 负责滚动。
        fitContentHeight = isIos,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (isIos) {
                IosNativeDatePicker(
                    selectedDate = nativeSelectedDate,
                    onDateSelected = { nativeSelectedDate = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                DatePicker(
                    state = requireNotNull(pickerState),
                    title = null,
                    showModeToggle = true,
                )
            }
            if (!isIos) {
                TextButton(
                    onClick = {
                        nativeSelectedDate = today
                        onSelect(today)
                    },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text("今天")
                }
            }
        }
    }
}

@Composable
private fun NonTeachingDateState(date: LocalDate?, modifier: Modifier) {
    Box(modifier = modifier.padding(20.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                date?.displayDate() ?: "所选日期",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "不在当前学期的教学周内",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Text(
                "可能是假期、考试周，或当前学期校历未覆盖这一天。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.accessibleAlpha(0.76f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** SwapHoriz 风格：上下两条对向箭头。 */
@Composable
private fun ExchangeArrowsIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier = modifier) {
        val stroke = 1.9.dp.toPx()
        val left = 2.dp.toPx()
        val right = size.width - left
        val head = 4.5.dp.toPx()
        val topY = size.height * 0.34f
        val bottomY = size.height * 0.66f

        // 上箭头：左 → 右
        drawLine(tint, Offset(left, topY), Offset(right, topY), stroke, StrokeCap.Round)
        drawLine(tint, Offset(right - head, topY - head * 0.7f), Offset(right, topY), stroke, StrokeCap.Round)
        drawLine(tint, Offset(right - head, topY + head * 0.7f), Offset(right, topY), stroke, StrokeCap.Round)

        // 下箭头：右 → 左
        drawLine(tint, Offset(right, bottomY), Offset(left, bottomY), stroke, StrokeCap.Round)
        drawLine(tint, Offset(left + head, bottomY - head * 0.7f), Offset(left, bottomY), stroke, StrokeCap.Round)
        drawLine(tint, Offset(left + head, bottomY + head * 0.7f), Offset(left, bottomY), stroke, StrokeCap.Round)
    }
}

private fun LocalDate.plusDays(days: Int): LocalDate = plus(days, DateTimeUnit.DAY)

private fun LocalDate.displayMonthDay(): String = "${month.ordinal + 1}/${day}"

private fun LocalDate.displayChineseMonthDay(): String = "${month.ordinal + 1}月${day}日"

private fun LocalDate.displayDate(): String = "${year}年${month.ordinal + 1}月${day}日"

private fun LocalDate.displayWeekRange(): String {
    val end = plusDays(6)
    return "${displayMonthDay()}–${end.displayMonthDay()}"
}

private fun courseWeekLabel(state: CourseScheduleUiState, week: Int): String =
    if (state.scheduleType == CourseScheduleType.CURRENT && week == state.currentWeek) {
        "第${week}周（当前）"
    } else {
        "第${week}周"
    }

/** 连接式周次导航中央的文案：周次 / 概览 / 非教学周，以及日期区间或非教学周状态。 */
internal fun courseWeekGroupLabels(state: CourseScheduleUiState): Pair<String, String?> {
    val label = when {
        state.isNonTeachingWeek -> "非教学周"
        state.selectedWeek == 0 -> "概览"
        else -> "第 ${state.selectedWeek} 周"
    }
    val start = state.selectedNonTeachingWeekStart ?: state.weekDate()?.startDate
    val subtitle = when {
        start != null -> start.displayWeekRange()
        state.isNonTeachingWeek -> "校历未安排教学周"
        else -> null
    }
    return label to subtitle
}

/** 这一格的课此刻是否正在上：按北京时间的学校时钟判断；实验/考试用自身时间。 */
internal fun courseOngoingNow(
    course: Course,
    schoolDate: LocalDate,
    staggered: Boolean,
    now: LocalDateTime,
): Boolean {
    if (schoolDate != now.date) return false
    val range = course.scheduleEventTime ?: course.classTimeRange(staggered) ?: return false
    val (start, end) = parseHmRange(range) ?: return false
    return now.hour * 60 + now.minute in start until end
}

@Composable
private fun CourseWeekChipLabel(
    primary: String,
    startDate: LocalDate?,
) {
    if (startDate == null) {
        Text(primary)
    } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(primary, maxLines = 1)
            Text(
                startDate.displayWeekRange(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

private fun CourseScheduleUiState.compactSummarySubtitle(includeToday: Boolean): String? {
    val currentWeekText = semesterStatusSubtitle()
    val todayText = if (includeToday) todayDate?.let { "今天是 ${it.displayChineseMonthDay()}" } else null
    return listOfNotNull(currentWeekText, todayText).joinToString("，").ifBlank { null }
}

/** Keep seven time slots readable in a short viewport; horizontal week paging stays independent. */
@Composable
private fun ReadableWeekGridViewport(modifier: Modifier, fitAllSlots: Boolean = false, content: @Composable (Modifier) -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        // Normal portrait and unfolded views fit all seven slots. Only genuinely
        // short landscape viewports retain a larger scrollable grid.
        val gridHeight = if (fitAllSlots) maxOf(maxHeight, (42.dp + 36.dp * 7) * fontScale + 2.dp)
            else if (maxHeight >= 300.dp * fontScale) maxHeight
            else maxOf(maxHeight, (42.dp + 56.dp * 7) * fontScale + 2.dp)
        val scrollState = rememberScrollState()
        Box(Modifier.fillMaxSize().verticalScroll(scrollState)) {
            content(Modifier.fillMaxWidth().height(gridHeight))
        }
    }
}

@Composable
private fun WeekGrid(
    courses: List<Course>,
    courseTypesByCode: Map<String, CourseType>?,
    weekStartDate: LocalDate?,
    selectedCourseId: Int?,
    onOpen: (Int) -> Unit,
    modifier: Modifier,
    fitAllSlots: Boolean = false,
) {
    val byLocation = courses.groupBy(Course::courseLocationIndex)
    val showOccurrenceClocks = weekNeedsOccurrenceClocks(weekStartDate)
    val headerHeight = 42.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
    ReadableWeekGridViewport(modifier, fitAllSlots) { gridModifier ->
        Column(
            modifier = gridModifier
                .background(MaterialTheme.colorScheme.contentCard, RoundedCornerShape(16.dp))
                .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(16.dp),
            ).padding(1.dp),
        ) {
            val today = schoolNow().date
            Row(modifier = Modifier.fillMaxWidth().height(headerHeight)) {
                Box(modifier = Modifier.width(78.dp).fillMaxHeight())
                dayLabels.forEachIndexed { index, day ->
                    WeekDayHeaderCell(
                        label = day,
                        date = weekStartDate?.plusDays(index),
                        today = today,
                        large = true,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
            repeat(7) { slot ->
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Box(
                        modifier = Modifier.width(78.dp).fillMaxHeight()
                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (showOccurrenceClocks) slotLabels[slot].substringBefore('\n')
                            else slotLabel(slot, weekStartDate ?: schoolNow().date),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    repeat(7) { day ->
                        val location = slot * 8 + day + 1
                        CourseGridCell(
                            schoolDate = (weekStartDate ?: schoolNow().date).plusDays(day),
                            showTime = showOccurrenceClocks,
                            courses = byLocation[location].orEmpty(),
                            courseTypesByCode = courseTypesByCode,
                            selectedCourseId = selectedCourseId,
                            onOpen = onOpen,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NonTeachingWeekGrid(
    startDate: LocalDate?,
    modifier: Modifier,
) {
    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.contentCard, RoundedCornerShape(16.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "非教学周",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                startDate?.let { "${it.displayChineseMonthDay()} 这一周" } ?: "校历未安排教学周",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "校历未安排课程，作业或考试安排仍可能出现在首页日程。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun CourseGridCell(
    schoolDate: LocalDate,
    showTime: Boolean,
    courses: List<Course>,
    courseTypesByCode: Map<String, CourseType>?,
    selectedCourseId: Int?,
    onOpen: (Int) -> Unit,
    modifier: Modifier,
) {
    val staggered = LocalStaggeredClassTimes.current
    val schoolClock = schoolNow()
    Box(
        modifier = modifier.border(0.5.dp, MaterialTheme.colorScheme.outlineVariant).padding(2.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (courses.isEmpty()) {
            Text("—", color = MaterialTheme.colorScheme.outlineVariant)
        } else {
            Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                courses.forEach { course ->
                    val courseType = courseTypesByCode?.let { mapping ->
                        courseTypeForCourseName(course.courseId, mapping)
                    } ?: CourseType.UNKNOWN
                    val colors = scheduleCourseColors(course, courseType)
                    val isSelected = course.id == selectedCourseId
                    val ongoing = courseOngoingNow(course, schoolDate, staggered, schoolClock)
                    val accent = courseCategoryAccent(courseColorCategory(course, courseTypesByCode))
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                        val showLocation = maxWidth >= 56.dp && maxHeight * course.eventSlotHeight >= if (showTime) 80.dp else 52.dp
                        val roomyForOngoing = maxHeight >= 56.dp
                        Surface(
                            onClick = { onOpen(course.id) },
                            modifier = Modifier.fillMaxWidth().courseBlockPlacement(course, maxHeight, staggered),
                            color = colors.container,
                            shape = RoundedCornerShape(7.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                width = if (isSelected || ongoing) 2.dp else 0.5.dp,
                                color = when {
                                    isSelected -> MaterialTheme.colorScheme.primary
                                    ongoing -> accent
                                    else -> colors.border
                                },
                            ),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    displayScheduleCourseName(course.courseName),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = if (showTime) 1 else 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = colors.onContainer,
                                )
                                if (showTime) course.displayStartTime(staggered, schoolDate)?.let { clock ->
                                    Text(clock, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                                        maxLines = 2, textAlign = TextAlign.Center, color = colors.onContainer)
                                }
                                if (showLocation) Text(
                                    displayCoursePlace(course.coursePlace),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = colors.onContainer.accessibleAlpha(0.78f),
                                )
                                // 格子不增高：只有高度放得下才写「进行中」，否则靠类别色描边表达。
                                if (ongoing && roomyForOngoing) Text(
                                    "进行中",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                                    maxLines = 1,
                                    color = colors.onContainer,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 合并控制栏的固定高度：44.dp 一行放得下「‹ 第 12 周 · 11/30–12/6 ›」+ 类型 + 前往日期。 */
internal val CourseControlBarHeight = 44.dp

/**
 * 课表顶部**唯一**的一条控制栏（Wave E · 补充 13）。
 *
 * 上一版把「本学期课表 · 第 12 周 + 前往日期 + ⇄」放成一条 `primaryContainer` 大横幅，
 * 下面又紧跟一条大号「‹ 第 12 周 11/30–12/6 ›」，两个「第 12 周」重复，吃掉近 180.dp
 * 垂直高度把网格往下挤。现在合并为一条 44.dp 单行：
 * - 左：连接式周次切换（中格仍是打开课表/周次选择的入口；在本周时副标题写「本周」，
 *   不在本周时右侧出现「本周」轻徽标，一点回本周）；
 * - 右：课表类型（本学期 / 选课，配 ⇄ 图标）+「前往日期」胶囊；
 * - 窄屏（可用 < 340.dp）时动作另起一行紧凑排布，不挤掉周次标签。
 * 功能与读屏语义不变：周次切换、回本周、选课课表、前往日期、导出仍在原入口。
 */
@Composable
private fun CourseControlBar(
    state: CourseScheduleUiState,
    canPrevious: Boolean,
    canNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenPicker: () -> Unit,
    onOpenDatePicker: () -> Unit,
    onBackToCurrentWeek: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val (weekLabel, weekRange) = courseWeekGroupLabels(state)
    val onCurrentWeek = state.currentWeek > 0 &&
        state.selectedWeek == state.currentWeek &&
        state.selectedNonTeachingWeekStart == null
    val subtitle = listOfNotNull(weekRange, "本周".takeIf { onCurrentWeek }).joinToString(" · ")
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val stacked = maxWidth < 340.dp
        if (stacked) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CourseWeekNavigationGroup(
                    weekLabel = weekLabel,
                    subtitle = subtitle.takeIf { it.isNotEmpty() },
                    canPrevious = canPrevious,
                    canNext = canNext,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onOpenPicker = onOpenPicker,
                    modifier = Modifier.fillMaxWidth(),
                    dense = true,
                    onBackToCurrentWeek = onBackToCurrentWeek,
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ScheduleTypeSwitch(state.scheduleType, onOpenPicker)
                    SummaryAction("前往日期", "选择日期并前往对应课程", onOpenDatePicker)
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CourseWeekNavigationGroup(
                    weekLabel = weekLabel,
                    subtitle = subtitle.takeIf { it.isNotEmpty() },
                    canPrevious = canPrevious,
                    canNext = canNext,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onOpenPicker = onOpenPicker,
                    modifier = Modifier.weight(1f),
                    dense = true,
                    onBackToCurrentWeek = onBackToCurrentWeek,
                )
                ScheduleTypeSwitch(state.scheduleType, onOpenPicker)
                SummaryAction("前往日期", "选择日期并前往对应课程", onOpenDatePicker)
            }
        }
    }
}

/** 课表类型：紧凑胶囊显示当前是哪一张课表，点击打开已有选择弹层（⇄ = 可切换）。 */
@Composable
private fun ScheduleTypeSwitch(type: CourseScheduleType, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        color = colors.controlSurface,
        contentColor = colors.onSurface,
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier
            .height(CourseControlBarHeight)
            .semantics { contentDescription = "切换课表类型与周次" },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                if (type == CourseScheduleType.CURRENT) "本学期" else "选课",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            ExchangeArrowsIcon(modifier = Modifier.size(16.dp))
        }
    }
}

/**
 * 连接式周次导航：上一周 / 当前周 / 下一周。
 * 箭头是命令按钮，中央打开已有的课表与周次选择；外端半高圆角、内侧 4→8.dp 形变、2.dp 缝隙。
 * 边界周次禁用箭头；读屏播报周次与日期范围。手指横滑仍由 Pager 单独处理，这里不接管手势。
 */
@Composable
internal fun CourseWeekNavigationGroup(
    weekLabel: String,
    subtitle: String?,
    canPrevious: Boolean,
    canNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenPicker: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 紧凑单行（44.dp）：与「课表类型 / 前往日期」同排组成一条控制栏，
     * 不再在它上面另放一条大号课表横幅（真机上因此叠出了两个「第 12 周」）。
     */
    dense: Boolean = false,
    /**
     * 一键回到当前教学周；不在本周时中央格右侧出现「本周」轻徽标，已在本周时传 null。
     */
    onBackToCurrentWeek: (() -> Unit)? = null,
) {
    val motion = rememberContentMotion()
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val spread = motion.neighborRetreat.takeIf {
            maxWidth >= 280.dp && LocalDensity.current.fontScale < 1.3f
        } ?: 0.dp
        val sources = remember { List(3) { MutableInteractionSource() } }
        val pressed = sources.map { it.collectIsPressedAsState().value }
        val pressedIndex = pressed.indexOfFirst { it }
        val arrowWidth = if (dense) 44.dp else 64.dp
        Row(
            modifier = Modifier.fillMaxWidth()
                .then(if (dense) Modifier.height(CourseControlBarHeight) else Modifier.height(IntrinsicSize.Min)),
            horizontalArrangement = Arrangement.spacedBy(ExpressiveSpacing.connection),
        ) {
            WeekNavSegment(
                index = 0, lastIndex = 2, motion = motion, interaction = sources[0],
                spread = spread, pressedIndex = pressedIndex, enabled = canPrevious,
                container = colors.controlSurface, contentColor = colors.onSurface,
                description = "切换到上一个周位", onClick = onPrevious, modifier = Modifier.width(arrowWidth).fillMaxHeight(),
            ) {
                Text("‹", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
            }
            WeekNavSegment(
                index = 1, lastIndex = 2, motion = motion, interaction = sources[1],
                spread = spread, pressedIndex = pressedIndex, enabled = true,
                container = colors.primaryContainer, contentColor = colors.onPrimaryContainer,
                description = listOfNotNull(weekLabel, subtitle, "点按选择课表类型与周次").joinToString("，"),
                onClick = onOpenPicker, modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                if (dense) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    ) {
                        Text(
                            weekLabel,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        subtitle?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                        if (onBackToCurrentWeek != null) {
                            Text(
                                "本周",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onPrimaryContainer,
                                maxLines = 1,
                                modifier = Modifier
                                    .background(colors.onPrimaryContainer.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                                    .clickable(
                                        role = Role.Button,
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = onBackToCurrentWeek,
                                    )
                                    .semantics { contentDescription = "回到本周" }
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                } else {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            weekLabel,
                            style = MaterialTheme.typography.headlineSmallEmphasized,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        subtitle?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
            WeekNavSegment(
                index = 2, lastIndex = 2, motion = motion, interaction = sources[2],
                spread = spread, pressedIndex = pressedIndex, enabled = canNext,
                container = colors.controlSurface, contentColor = colors.onSurface,
                description = "切换到下一个周位", onClick = onNext, modifier = Modifier.width(arrowWidth).fillMaxHeight(),
            ) {
                Text("›", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun WeekNavSegment(
    index: Int,
    lastIndex: Int,
    motion: ContentMotion,
    interaction: MutableInteractionSource,
    spread: Dp,
    pressedIndex: Int,
    enabled: Boolean,
    container: Color,
    contentColor: Color,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val pressed by interaction.collectIsPressedAsState()
    val innerTarget = if (pressed) ExpressiveCorners.activeConnection else ExpressiveCorners.connection
    val inner by animateDpAsState(innerTarget, motion.scheme.fastSpatialSpec(), label = "week nav corners")
    val retreatTarget = when {
        pressedIndex < 0 || pressedIndex == index -> 0.dp
        index < pressedIndex -> -spread
        else -> spread
    }
    val retreat by animateDpAsState(retreatTarget, motion.scheme.fastSpatialSpec(), label = "week nav spacing")
    val shape = connectedGroupShape(index, lastIndex, if (motion.reduced) innerTarget else inner)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        modifier
            .heightIn(min = ExpressiveSpacing.touchTarget)
            .semantics { contentDescription = description }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxSize().heightIn(min = ExpressiveSpacing.touchTarget)
                .expressivePress(
                    interaction, shape, ExpressivePressSize.CONTROL, enabled,
                    retreatPx = { with(density) { retreat.coerceIn(-spread, spread).toPx() } }, rtl = rtl,
                )
                .background(if (enabled) container else colors.controlSurface, shape),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides if (enabled) contentColor else colors.onSurfaceVariant,
            ) { content() }
        }
    }
}

/** 周网格表头的一格：今天用 secondaryContainer 轻亮标出，并整体播报「今天」。 */
@Composable
private fun WeekDayHeaderCell(
    label: String,
    date: LocalDate?,
    today: LocalDate,
    large: Boolean,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val isToday = date != null && date == today
    Box(
        modifier
            .padding(horizontal = 2.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isToday) colors.secondaryContainer else Color.Transparent)
            .clearAndSetSemantics {
                contentDescription = listOfNotNull(
                    if (isToday) "今天" else null,
                    label,
                    date?.displayMonthDay(),
                ).joinToString("，")
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                label,
                style = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (isToday) colors.onSecondaryContainer else colors.onSurface,
            )
            date?.let {
                Text(
                    it.displayMonthDay(),
                    style = if (large) MaterialTheme.typography.labelSmall
                    else MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = if (isToday) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CompactDaySelector(selectedDay: Int, onSelect: (Int) -> Unit) {
    // 固定单行七等分，不随字号/机型折成两行（原 FlowRow +「周一」会在 Pro Max 上折行）。
    Surface(
        color = MaterialTheme.colorScheme.controlSurface,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            compactDayLabels.forEachIndexed { index, label ->
                val selected = selectedDay == index
                Surface(
                    onClick = { onSelect(index) },
                    modifier = Modifier.weight(1f).heightIn(min = 40.dp),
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
                        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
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

/**
 * 紧凑课表：
 * - 轻量控制栏 + 星期选择 **固定** 在上方（不随列表滚走）
 * - 下方 LazyColumn **占满剩余高度**，即使当天课很少也能在列表区域过滚/下拉刷新
 *
 * 以前把控制区塞进 LazyColumn：内容不满屏时整页几乎不能滑；内容超屏时控制区
 * 又跟着滚，观感都不对。
 */
@Composable
private fun CourseCompactScrollableContent(
    state: CourseScheduleUiState,
    courseTypesByCode: Map<String, CourseType>?,
    model: CourseScheduleScreenModel,
    weekScrollAccumulator: CourseWeekScrollAccumulator,
    onOpenPicker: () -> Unit,
    onOpenDatePicker: () -> Unit,
    onOpen: (Int) -> Unit,
    modifier: Modifier,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth >= 520.dp && maxWidth > maxHeight
        val landscapeControlsWidth = (maxWidth * 0.28f).coerceIn(210.dp, 280.dp)
        if (landscape) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LandscapeCourseControls(
                    state = state, courseTypesByCode = courseTypesByCode, model = model,
                    onOpenPicker = onOpenPicker, onOpenDatePicker = onOpenDatePicker,
                    modifier = Modifier.width(landscapeControlsWidth).fillMaxHeight(),
                )
                val tableModifier = Modifier.weight(1f).fillMaxHeight()
                if (state.dateOutsideTeachingWeeks && state.selectedNonTeachingWeekStart == null) {
                    NonTeachingDateState(state.selectedDate, tableModifier)
                } else if (state.compactViewMode == CourseCompactViewMode.DAY) {
                    CompactDayPager(
                        weekStartDate = state.selectedNonTeachingWeekStart ?: state.weekDate()?.startDate,
                        courses = state.visibleCourses, courseTypesByCode = courseTypesByCode,
                        selectedDay = state.selectedDay, onSelectDay = model::selectDay, onOpen = onOpen,
                        modifier = tableModifier,
                    )
                } else {
                    CompactWeekPager(
                        state = state, courseTypesByCode = courseTypesByCode, model = model,
                        weekScrollAccumulator = weekScrollAccumulator,
                        onOpen = onOpen, modifier = tableModifier, showControls = false, fitAllSlots = true,
                    )
                }
            }
        } else {
            val shortViewport = maxHeight < 300.dp
            val gridHeight = 42.dp + 56.dp * 7 * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f) + 50.dp
            Column(
                modifier = if (shortViewport) Modifier.fillMaxSize().verticalScroll(rememberScrollState()) else Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CourseControlBar(
                    state = state,
                    canPrevious = model.canMoveWeekBy(-1),
                    canNext = model.canMoveWeekBy(1),
                    onPrevious = { model.moveWeekBy(-1) },
                    onNext = { model.moveWeekBy(1) },
                    onOpenPicker = onOpenPicker,
                    onOpenDatePicker = onOpenDatePicker,
                    onBackToCurrentWeek = if (
                        state.currentWeek > 0 &&
                        state.selectedWeek != state.currentWeek &&
                        state.selectedNonTeachingWeekStart == null
                    ) {
                        { model.selectWeek(state.currentWeek) }
                    } else {
                        null
                    },
                )
                CompactViewModeSelector(state.compactViewMode, model::selectCompactViewMode)
                if (state.dateOutsideTeachingWeeks && state.selectedNonTeachingWeekStart == null) {
                    NonTeachingDateState(state.selectedDate, if (shortViewport) Modifier.fillMaxWidth().height(gridHeight) else Modifier.weight(1f).fillMaxWidth())
                } else if (state.compactViewMode == CourseCompactViewMode.DAY) {
                    CompactDaySelector(state.selectedDay, model::selectDay)
                    CompactDayPager(
                        weekStartDate = state.selectedNonTeachingWeekStart ?: state.weekDate()?.startDate,
                        courses = state.visibleCourses,
                        courseTypesByCode = courseTypesByCode,
                        selectedDay = state.selectedDay,
                        onSelectDay = model::selectDay,
                        onOpen = onOpen,
                        modifier = if (shortViewport) Modifier.fillMaxWidth().height(gridHeight) else Modifier.weight(1f).fillMaxWidth(),
                    )
                } else {
                    CompactWeekPager(
                        state = state,
                        courseTypesByCode = courseTypesByCode,
                        model = model,
                        weekScrollAccumulator = weekScrollAccumulator,
                        onOpen = onOpen,
                        modifier = if (shortViewport) Modifier.fillMaxWidth().height(gridHeight) else Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun LandscapeCourseControls(
    state: CourseScheduleUiState,
    courseTypesByCode: Map<String, CourseType>?,
    model: CourseScheduleScreenModel,
    onOpenPicker: () -> Unit,
    onOpenDatePicker: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(
            bottom = if (state.compactViewMode == CourseCompactViewMode.DAY) LocalBottomBarClearance.current else 0.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.fillMaxWidth().expressiveClick(MaterialTheme.shapes.medium, onOpenPicker, pressSize = ExpressivePressSize.CONTROL)) {
            Text(if (state.scheduleType == CourseScheduleType.CURRENT) "本学期课表" else "选课课表",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(when {
                state.isNonTeachingWeek -> "非教学周"
                state.selectedWeek == 0 -> "全部教学周"
                else -> "第 ${state.selectedWeek} 周"
            }, style = MaterialTheme.typography.bodyMedium)
            state.compactSummarySubtitle(includeToday = state.compactViewMode == CourseCompactViewMode.DAY)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SummaryAction("课表／周次", "切换课表类型与周次", onOpenPicker)
            SummaryAction("前往日期", "选择日期并前往对应课程", onOpenDatePicker)
        }
        CompactViewModeSelector(state.compactViewMode, model::selectCompactViewMode)
        if (state.compactViewMode == CourseCompactViewMode.DAY) {
            CompactDaySelector(state.selectedDay, model::selectDay)
        }
        CourseTypeLegend(mappingLoaded = courseTypesByCode != null, modifier = Modifier.fillMaxWidth(), separateEvents = true)
        Text(if (state.compactViewMode == CourseCompactViewMode.WEEK) "左右滑动切换周数" else "左右滑动切换日期",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 周网格 / 课程列表：两项互斥切换走连接式选择，窄屏与大字体下不截断。 */
@Composable
private fun CompactViewModeSelector(
    mode: CourseCompactViewMode,
    onSelect: (CourseCompactViewMode) -> Unit,
) {
    ConnectedChoiceRow(
        options = listOf(CourseCompactViewMode.WEEK, CourseCompactViewMode.DAY),
        selected = mode,
        label = { if (it == CourseCompactViewMode.WEEK) "色块概览" else "课程列表" },
        onSelect = onSelect,
    )
}

@Composable
private fun CompactDayPager(
    weekStartDate: LocalDate?,
    courses: List<Course>,
    courseTypesByCode: Map<String, CourseType>?,
    selectedDay: Int,
    onSelectDay: (Int) -> Unit,
    onOpen: (Int) -> Unit,
    modifier: Modifier,
) {
    val pagerState = rememberPagerState(initialPage = selectedDay) { 7 }
    LaunchedEffect(pagerState.currentPage) {
        if (selectedDay != pagerState.currentPage) onSelectDay(pagerState.currentPage)
    }
    LaunchedEffect(selectedDay) {
        if (selectedDay != pagerState.currentPage) pagerState.scrollToPage(selectedDay)
    }
    // 桌面触控板一次滑动只切一天；移动端保留原生 pager 手势。
    val scope = rememberCoroutineScope()
    val desktopWheel = desktopPagerWheelEnabled()
    HorizontalPager(
        state = pagerState,
        modifier = modifier.desktopPagerWheel(desktopWheel) { step ->
            val target = (pagerState.currentPage + step).coerceIn(0, 6)
            if (target != pagerState.currentPage) scope.launch { pagerState.animateScrollToPage(target) }
        },
        userScrollEnabled = !desktopWheel,
        beyondViewportPageCount = 1,
        pageSpacing = 12.dp,
    ) { day ->
        val byLocation = courses.groupBy(Course::courseLocationIndex)
        val listState = rememberLazyListState()
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().desktopTouchScroll(listState),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 18.dp + LocalBottomBarClearance.current),
        ) {
            items((0 until 7).toList(), key = { "day-$day-slot-$it" }) { slot ->
                val location = slot * 8 + day + 1
                DayScheduleSlotRow(
                    slotLabel = slotLabel(slot, (weekStartDate ?: schoolNow().date).plusDays(day)),
                    schoolDate = (weekStartDate ?: schoolNow().date).plusDays(day),
                    slotCourses = byLocation[location].orEmpty(),
                    courseTypesByCode = courseTypesByCode,
                    onOpen = onOpen,
                )
            }
        }
    }
}

@Composable
private fun ExpandedWeekPager(
    state: CourseScheduleUiState,
    courseTypesByCode: Map<String, CourseType>?,
    model: CourseScheduleScreenModel,
    modifier: Modifier,
) {
    val pages = remember(state.academicWeeks, state.selectedNonTeachingWeekStart) {
        courseScheduleWeekPages(state)
    }
    val selectedPage = pages.indexOfFirst { page ->
        when {
            page.isOverview -> state.selectedWeek == 0 && state.selectedNonTeachingWeekStart == null
            page.isNonTeachingWeek -> page.startDate == state.selectedNonTeachingWeekStart
            else -> page.teachingWeek == state.selectedWeek
        }
    }.takeIf { it >= 0 } ?: 0
    val pagerState = rememberPagerState(initialPage = selectedPage) { pages.size }
    var programmaticTargetPage by remember { mutableStateOf<Int?>(null) }
    val latestPages by rememberUpdatedState(pages)
    val latestState by rememberUpdatedState(state)
    LaunchedEffect(pagerState, pages) {
        var firstSettledEmission = true
        snapshotFlow { pagerState.settledPage }.collect { pageIndex ->
            // Replacing the semester/校历 can rebuild the page list while UIKit/Compose
            // still reports the old settled index. That first value is not a user swipe.
            if (firstSettledEmission) {
                firstSettledEmission = false
                if (pageIndex != selectedPage) return@collect
            }
            val target = programmaticTargetPage
            if (target != null) {
                if (pageIndex == target) programmaticTargetPage = null
                return@collect
            }
            val page = latestPages[pageIndex.coerceIn(latestPages.indices)]
            when {
                page.isOverview -> if (latestState.selectedWeek != 0 || latestState.selectedNonTeachingWeekStart != null) {
                    model.selectWeek(0)
                }
                page.isNonTeachingWeek -> page.startDate?.let { start ->
                    if (latestState.selectedNonTeachingWeekStart != start) model.selectNonTeachingWeek(start)
                }
                else -> page.teachingWeek?.let { week ->
                    if (latestState.selectedWeek != week || latestState.selectedNonTeachingWeekStart != null) {
                        model.selectWeek(week)
                    }
                }
            }
        }
    }
    LaunchedEffect(selectedPage, pages) {
        if (selectedPage != pagerState.currentPage && !pagerState.isScrollInProgress) {
            programmaticTargetPage = selectedPage
            pagerState.animateScrollToPage(selectedPage)
            if (pagerState.settledPage == selectedPage) programmaticTargetPage = null
        }
    }
    // 桌面触控板一次滑动只切一周，避免一次两指滑动跨过好几周。
    val scope = rememberCoroutineScope()
    val desktopWheel = desktopPagerWheelEnabled()
    HorizontalPager(
        state = pagerState,
        modifier = modifier.desktopPagerWheel(desktopWheel) { step ->
            val target = (pagerState.currentPage + step).coerceIn(0, pages.lastIndex.coerceAtLeast(0))
            if (target != pagerState.currentPage) scope.launch { pagerState.animateScrollToPage(target) }
        },
        userScrollEnabled = !desktopWheel,
        beyondViewportPageCount = 1,
        pageSpacing = 8.dp,
    ) { page ->
        val weekPage = pages[page]
        if (weekPage.isNonTeachingWeek) {
            WeekGrid(
                courses = state.coursesForPage(null, weekPage.startDate), courseTypesByCode = courseTypesByCode,
                weekStartDate = weekPage.startDate, selectedCourseId = state.selectedCourseId,
                onOpen = model::showCourseDetails, modifier = Modifier.fillMaxSize(),
            )
        } else {
            WeekGrid(
                courses = state.coursesForPage(weekPage.teachingWeek ?: 0, weekPage.startDate),
                courseTypesByCode = courseTypesByCode,
                weekStartDate = weekPage.startDate
                    ?: weekPage.teachingWeek?.let { state.weekDate(it)?.startDate },
                selectedCourseId = state.selectedCourseId,
                onOpen = model::showCourseDetails,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun CompactWeekPager(
    state: CourseScheduleUiState,
    courseTypesByCode: Map<String, CourseType>?,
    model: CourseScheduleScreenModel,
    weekScrollAccumulator: CourseWeekScrollAccumulator,
    onOpen: (Int) -> Unit,
    modifier: Modifier,
    showControls: Boolean = true,
    fitAllSlots: Boolean = false,
) {
    // Page 0 仍是“全部教学周”；其后的页面严格按校历自然周排序，
    // 中间缺失的周会显示为非教学周，而不是直接从第 3 周跳到第 4 周。
    val pages = remember(state.academicWeeks, state.selectedNonTeachingWeekStart) {
        courseScheduleWeekPages(state)
    }
    val selectedPage = pages.indexOfFirst { page ->
        when {
            page.isOverview -> state.selectedWeek == 0 && state.selectedNonTeachingWeekStart == null
            page.isNonTeachingWeek -> page.startDate == state.selectedNonTeachingWeekStart
            else -> page.teachingWeek == state.selectedWeek
        }
    }.takeIf { it >= 0 } ?: 0
    val pagerState = rememberPagerState(initialPage = selectedPage) { pages.size }
    var programmaticTargetPage by remember { mutableStateOf<Int?>(null) }
    val latestPages by rememberUpdatedState(pages)
    val latestState by rememberUpdatedState(state)
    LaunchedEffect(pagerState, pages) {
        var firstSettledEmission = true
        snapshotFlow { pagerState.settledPage }.collect { pageIndex ->
            if (firstSettledEmission) {
                firstSettledEmission = false
                if (pageIndex != selectedPage) return@collect
            }
            val target = programmaticTargetPage
            if (target != null) {
                if (pageIndex == target) programmaticTargetPage = null
                return@collect
            }
            val page = latestPages[pageIndex.coerceIn(latestPages.indices)]
            when {
                page.isOverview -> if (latestState.selectedWeek != 0 || latestState.selectedNonTeachingWeekStart != null) {
                    model.selectWeek(0)
                }
                page.isNonTeachingWeek -> page.startDate?.let { start ->
                    if (latestState.selectedNonTeachingWeekStart != start) model.selectNonTeachingWeek(start)
                }
                else -> page.teachingWeek?.let { week ->
                    if (latestState.selectedWeek != week || latestState.selectedNonTeachingWeekStart != null) {
                        model.selectWeek(week)
                    }
                }
            }
        }
    }
    LaunchedEffect(selectedPage, pages) {
        if (selectedPage != pagerState.currentPage) {
            programmaticTargetPage = selectedPage
            pagerState.scrollToPage(selectedPage)
            if (pagerState.settledPage == selectedPage) programmaticTargetPage = null
        }
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (showControls) Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CourseTypeLegend(mappingLoaded = courseTypesByCode != null, modifier = Modifier.weight(1f))
            Text(
                "滑动切换周数",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        // 桌面窄屏与宽屏共用同一套触摸板切周逻辑；移动端仍保留原生 Pager 手势。
        val desktopWeekNavigation = !shouldUseFingerWeekPager(currentPlatform())
        val weekNavigationModifier = if (desktopWeekNavigation) {
            Modifier.courseWeekScrollNavigation(weekScrollAccumulator) { direction ->
                when (direction) {
                    CourseWeekScrollDirection.PREVIOUS -> model.moveWeekBy(-1)
                    CourseWeekScrollDirection.NEXT -> model.moveWeekBy(1)
                }
            }
        } else {
            Modifier
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth().then(weekNavigationModifier),
            userScrollEnabled = !desktopWeekNavigation,
            beyondViewportPageCount = 1,
            pageSpacing = 12.dp,
        ) { page ->
            val weekPage = pages[page]
            if (weekPage.isNonTeachingWeek) {
                WeekGrid(
                courses = state.coursesForPage(null, weekPage.startDate), courseTypesByCode = courseTypesByCode,
                weekStartDate = weekPage.startDate, selectedCourseId = state.selectedCourseId,
                onOpen = model::showCourseDetails, modifier = Modifier.fillMaxSize(),
                fitAllSlots = fitAllSlots,
            )
            } else {
                CompactWeekGrid(
                    courses = state.coursesForPage(weekPage.teachingWeek ?: 0, weekPage.startDate),
                    courseTypesByCode = courseTypesByCode,
                    aggregateAllWeeks = weekPage.isOverview,
                    weekStartDate = weekPage.startDate
                        ?: weekPage.teachingWeek?.let { state.weekDate(it)?.startDate },
                    onOpen = onOpen,
                    modifier = Modifier.fillMaxSize(),
                    fitAllSlots = fitAllSlots,
                )
            }
        }
    }
}

@Composable
private fun CourseTypeLegend(
    mappingLoaded: Boolean,
    modifier: Modifier = Modifier,
    separateEvents: Boolean = false,
) {
    val types = listOf(
        CourseType.REQUIRED,
        CourseType.LIMITED,
        CourseType.ELECTIVE,
        CourseType.PHYSICAL_EDUCATION,
        CourseType.UNKNOWN,
    )
    val unknownLabel = if (mappingLoaded) "未知" else "未同步"
    val courseEntries = types.map { type ->
        (if (type == CourseType.UNKNOWN) unknownLabel else type.displayName()) to courseScheduleTypeColors(type)
    }
    val eventEntries = listOf("实验" to scheduleEventColors("physicslab"), "考试" to scheduleEventColors("exam"))
    val legendModifier = modifier.semantics {
        contentDescription = "课程性质图例：必修、限选、任选、体育、$unknownLabel、实验、考试"
    }
    if (separateEvents) {
        // 横屏左栏按语义分成课程性质与特殊安排，避免最后一枚标签孤零零换行。
        Column(legendModifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CourseLegendRow(courseEntries, Modifier.fillMaxWidth())
            CourseLegendRow(eventEntries, Modifier.fillMaxWidth())
        }
    } else {
        CourseLegendRow(courseEntries + eventEntries, legendModifier)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CourseLegendRow(
    entries: List<Pair<String, CourseCategoryColors>>,
    modifier: Modifier,
) {
    androidx.compose.foundation.layout.FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        entries.forEach { (label, colors) ->
            Surface(
                color = colors.container,
                shape = RoundedCornerShape(7.dp),
                border = androidx.compose.foundation.BorderStroke(0.5.dp, colors.border),
            ) {
                Text(
                    label,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = colors.onContainer,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CompactWeekGrid(
    courses: List<Course>,
    courseTypesByCode: Map<String, CourseType>?,
    aggregateAllWeeks: Boolean,
    weekStartDate: LocalDate?,
    onOpen: (Int) -> Unit,
    modifier: Modifier,
    fitAllSlots: Boolean = false,
) {
    val byLocation = courses.groupBy(Course::courseLocationIndex)
    val showOccurrenceClocks = weekNeedsOccurrenceClocks(weekStartDate)
    val headerHeight = 38.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
    ReadableWeekGridViewport(modifier, fitAllSlots) { gridModifier ->
        Column(
            modifier = gridModifier
                .background(MaterialTheme.colorScheme.contentCard, RoundedCornerShape(13.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(13.dp))
                .padding(1.dp),
        ) {
            val today = schoolNow().date
            Row(modifier = Modifier.fillMaxWidth().height(headerHeight)) {
                Box(modifier = Modifier.width(45.dp).fillMaxHeight())
                compactDayLabels.forEachIndexed { day, label ->
                    WeekDayHeaderCell(
                        label = label,
                        date = weekStartDate?.plusDays(day),
                        today = today,
                        large = false,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
            repeat(7) { slot ->
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Box(
                        modifier = Modifier.width(45.dp).fillMaxHeight()
                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (showOccurrenceClocks) (slot + 1).toString()
                            else displaySchoolClockText(compactSlotLabels[slot], weekStartDate ?: schoolNow().date, markerSeparator = "\n"),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            // 换时区后可能多一行“前日/次日”。
                            maxLines = 3,
                        )
                    }
                    repeat(7) { day ->
                        val location = slot * 8 + day + 1
                        CompactCourseGridCell(
                            showTime = showOccurrenceClocks,
                            schoolDate = (weekStartDate ?: schoolNow().date).plusDays(day),
                            courses = byLocation[location].orEmpty(),
                            courseTypesByCode = courseTypesByCode,
                            aggregateAllWeeks = aggregateAllWeeks,
                            onOpen = onOpen,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactCourseGridCell(
    showTime: Boolean,
    schoolDate: LocalDate,
    courses: List<Course>,
    courseTypesByCode: Map<String, CourseType>?,
    aggregateAllWeeks: Boolean,
    onOpen: (Int) -> Unit,
    modifier: Modifier,
) {
    val cellModifier = modifier
        .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
        .padding(2.dp)
    if (courses.size > 1) {
        // “全部教学周”把同一时间位置的单双周/交替课程并排分格；具体周页仍只显示当周课程。
        Row(
            modifier = cellModifier,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            courses.sortedWith(
                compareBy<Course>(
                    { parseCourseWeeks(it.courseTime).minOrNull() ?: Int.MAX_VALUE },
                    Course::courseId,
                    Course::id,
                ),
            ).forEach { course ->
                CompactCourseColorBlock(
                    showTime = showTime,
                    schoolDate = schoolDate,
                    course = course,
                    courseTypesByCode = courseTypesByCode,
                    onOpen = onOpen,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
        return
    }
    Column(
        modifier = cellModifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        courses.forEach { course ->
            CompactCourseColorBlock(
                showTime = showTime,
                schoolDate = schoolDate,
                course = course,
                courseTypesByCode = courseTypesByCode,
                onOpen = onOpen,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun CompactCourseColorBlock(
    showTime: Boolean,
    schoolDate: LocalDate,
    course: Course,
    courseTypesByCode: Map<String, CourseType>?,
    onOpen: (Int) -> Unit,
    modifier: Modifier,
) {
    // 与成绩页共用培养方案的“课程号 → 课程性质”映射；未同步/未命中才显示灰色未知。
    val courseType = courseTypesByCode?.let { mapping ->
        courseTypeForCourseName(course.courseId, mapping)
    } ?: CourseType.UNKNOWN
    val colors = scheduleCourseColors(course, courseType)
    val staggered = LocalStaggeredClassTimes.current
    val ongoing = courseOngoingNow(course, schoolDate, staggered, schoolNow())
    val accent = courseCategoryAccent(courseColorCategory(course, courseTypesByCode))
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val roomyForOngoing = maxHeight >= 26.dp
        Surface(
            onClick = { onOpen(course.id) },
            modifier = Modifier.fillMaxWidth().courseBlockPlacement(course, maxHeight, staggered).semantics {
                val time = course.displayEventTime(schoolDate)
                    ?: listOfNotNull(course.displayClassTime(staggered, schoolDate).takeIf { course.isStaggered(staggered) || showTime }, course.courseTime).joinToString(" ")
                contentDescription = "${displayScheduleCourseName(course.courseName)}，${course.eventDatesLabel()} $time，${displayCoursePlace(course.coursePlace)}" +
                    (if (ongoing) "，进行中" else "") + "，点按查看详情"
            },
            color = colors.container,
            shape = RoundedCornerShape(5.dp),
            border = androidx.compose.foundation.BorderStroke(
                width = if (ongoing) 2.dp else 0.5.dp,
                color = if (ongoing) accent else colors.border,
            ),
        ) {
            Box(Modifier.fillMaxSize().padding(1.dp), contentAlignment = Alignment.Center) {
                // 色块只放得下一行：优先显示发生时刻，其次才是「进行中」。
                val label = if (showTime) course.displayStartTime(staggered, schoolDate)
                else if (ongoing && roomyForOngoing) "进行中" else null
                if (label != null) Text(
                    label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 10.sp),
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    color = colors.onContainer,
                )
            }
        }
    }
}

@Composable
private fun DayScheduleSlotRow(
    slotLabel: String,
    schoolDate: LocalDate,
    slotCourses: List<Course>,
    courseTypesByCode: Map<String, CourseType>?,
    onOpen: (Int) -> Unit,
) {
    val staggered = LocalStaggeredClassTimes.current
    // 整节都是错峰课：左侧标签直接写错峰时间；与普通课混在一节时标签不变，错峰课在卡片上单独写时间。
    val staggeredLabel = slotCourses.firstOrNull()?.takeIf { slotCourses.all { it.isStaggered(staggered) } }
        ?.displayClassTime(staggered, schoolDate)?.let { "${slotLabel.substringBefore('\n')}\n$it" }
    val label = staggeredLabel ?: slotLabel
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Text(
            label,
            modifier = Modifier.width(88.dp).padding(top = 12.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (slotCourses.isEmpty()) {
                // 单层淡底 + 弱化文字，避免「外圈深、内块浅」的双层方框感。
                Text(
                    "无课",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 14.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.accessibleAlpha(0.55f),
                )
            } else {
                slotCourses.forEachIndexed { index, course ->
                    CourseListCard(
                        course, courseTypesByCode, onOpen,
                        showStaggeredTime = staggeredLabel == null,
                        schoolDate = schoolDate,
                        position = groupedCardPosition(index, slotCourses.size),
                    )
                }
            }
        }
    }
}

@Composable
private fun CourseListCard(
    course: Course,
    courseTypesByCode: Map<String, CourseType>?,
    onOpen: (Int) -> Unit,
    showStaggeredTime: Boolean,
    schoolDate: LocalDate,
    position: GroupedCardPosition,
) {
    // 底色与「色块概览」同源：培养方案课程号 → 课程性质 → 配色；未命中用 UNKNOWN 灰。
    val courseType = courseTypesByCode?.let { mapping ->
        courseTypeForCourseName(course.courseId, mapping)
    } ?: CourseType.UNKNOWN
    val colors = scheduleCourseColors(course, courseType)
    val staggered = LocalStaggeredClassTimes.current
    val ongoing = courseOngoingNow(course, schoolDate, staggered, schoolNow())
    val accent = courseCategoryAccent(courseColorCategory(course, courseTypesByCode))
    // 同一节的多门课收拢为连接行；无 elevation 阴影描边，避免外圈偏深、正文区又叠浅色矩形的双层感。
    GroupedCardRow(
        position = position,
        color = colors.container,
        onClick = { onOpen(course.id) },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (ongoing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(8.dp).background(accent, ExpressiveCorners.capsule))
                    Text(
                        "进行中",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = colors.onContainer,
                    )
                }
            }
            Text(course.displayTitleWithTeacher(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.onContainer)
            Text(
                displayCoursePlace(course.coursePlace),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onContainer.accessibleAlpha(0.78f),
            )
            Text(
                course.displayEventTime(schoolDate)?.let { "${course.eventDatesLabel()} · $it" }
                    ?: course.displayClassTime(staggered, schoolDate)?.takeIf { showStaggeredTime && course.isStaggered(staggered) }
                        ?.let { "$it · ${course.courseTime}" }
                    ?: course.courseTime,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onContainer.accessibleAlpha(0.72f),
            )
        }
    }
}

@Composable
private fun CourseDetailPanel(course: Course?, modifier: Modifier, weekStartDate: LocalDate?) {
    ExpressiveDetailPane(modifier) {
        if (course == null) {
            ExpressiveEmptyStateCard("选择一门课程", "查看上课时间、地点和周次。", DetailPaneIcon.COURSE)
        } else {
            ExpressiveDetailScroll(Modifier.fillMaxSize()) {
                CourseDetailContent(
                    course = course,
                    schoolDate = course.dateInWeek(weekStartDate),
                    staggeredClassTimes = LocalStaggeredClassTimes.current,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
internal fun CourseDetailContent(course: Course, staggeredClassTimes: Boolean, modifier: Modifier, schoolDate: LocalDate = schoolNow().date) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(displayScheduleCourseName(course.courseName), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        if (course.scheduleEventKind == null) CourseDetailLine("编号", course.courseId)
        if (course.scheduleEventKind != "exam") CourseDetailLine("教师", course.courseTeacher.ifBlank { "未提供" })
        if (course.scheduleEventKind == null) CourseDetailLine("周次", course.courseTime)
        CourseDetailLine("地点", displayCoursePlace(course.coursePlace))
        val slot = course.courseLocationIndex / 8
        val day = course.courseLocationIndex % 8 - 1
        if (course.scheduleEventTime != null) {
            CourseDetailLine("日期", course.eventDates.joinToString("\n"))
            CourseDetailLine("时间", course.displayEventTime(schoolDate).orEmpty())
        } else {
            val slotName = slotLabels.getOrNull(slot)?.substringBefore('\n') ?: "未知"
            val time = course.displayClassTime(staggeredClassTimes, schoolDate).orEmpty()
            val note = if (course.isStaggered(staggeredClassTimes)) "（错峰）" else ""
            CourseDetailLine("时间", "${dayLabels.getOrElse(day) { "未知" }} · $slotName $time$note".trimEnd())
        }
        CourseDetailLine(
            "类型",
            when (course.scheduleEventKind) {
                "physicslab" -> course.scheduleEventTypeLabel ?: "物理实验"
                "phydemo" -> "演示实验"
                "exam" -> "考试"
                else -> if (course.isCurrentSemester) "选课课表" else "本学期课表"
            },
        )
    }
}

@Composable
private fun CourseDetailLine(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            label,
            modifier = Modifier.width(48.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun CourseFailureBanner(
    failure: CourseScheduleSyncFailure,
    hasContent: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppErrorBanner(
        message = when (failure) {
            CourseScheduleSyncFailure.NETWORK -> if (hasContent) {
                "同步失败，正在显示本地课表。"
            } else {
                "无法连接教务系统，请检查网络后重试。"
            }
            CourseScheduleSyncFailure.SESSION_EXPIRED -> "教务会话已失效，请点击右上角刷新重试登录。"
            CourseScheduleSyncFailure.MALFORMED_RESPONSE -> "教务课表页面结构已变化，暂时无法解析。"
            CourseScheduleSyncFailure.CACHE -> "本地课表缓存操作失败。"
        },
        onRetry = if (failure != CourseScheduleSyncFailure.CACHE) onRetry else null,
        onDismiss = onDismiss,
    )
}

@Composable
private fun CourseLoadingState() = WorkspaceLoadingState("正在读取本地课表并连接教务系统…")

@Composable
private fun CourseEmptyState(type: CourseScheduleType, onRefresh: () -> Unit) = WorkspaceEmptyState(
    title = "暂无课表",
    description = if (type == CourseScheduleType.CURRENT) {
        "本地和教务系统均没有返回本学期课程。"
    } else {
        "教务系统当前没有可显示的选课课表。"
    },
    onRefresh = onRefresh,
)

@Composable
private fun scheduleEventColors(kind: String): CourseCategoryColors =
    courseCategoryColors(if (kind == "physicslab" || kind == "phydemo") CourseColorCategory.LAB else CourseColorCategory.EXAM)

@Composable
private fun courseScheduleTypeColors(type: CourseType): CourseCategoryColors =
    courseCategoryColors(type.colorCategory())

@Composable
private fun scheduleCourseColors(course: Course, type: CourseType) =
    course.scheduleEventKind?.let { scheduleEventColors(it) } ?: courseScheduleTypeColors(type)
