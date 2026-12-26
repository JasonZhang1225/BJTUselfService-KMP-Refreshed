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
import team.bjtuss.bjtuselfservice.shared.presentation.course.CourseColorMode
import team.bjtuss.bjtuselfservice.shared.presentation.course.buildCourseColorSlotMap
import team.bjtuss.bjtuselfservice.shared.presentation.course.colorCategory
import team.bjtuss.bjtuselfservice.shared.presentation.course.courseCategoryColors
import team.bjtuss.bjtuselfservice.shared.presentation.course.courseDistinctColors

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
import androidx.compose.ui.graphics.RectangleShape
import team.bjtuss.bjtuselfservice.shared.domain.course.displayScheduleCourseName
import team.bjtuss.bjtuselfservice.shared.domain.course.displayTitleWithTeacher
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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
import team.bjtuss.bjtuselfservice.shared.domain.course.displayShortCoursePlace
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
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
    "1\n08:00\n09:50",
    "2\n10:10\n12:00",
    "3\n12:10\n14:00",
    "4\n14:10\n16:00",
    "5\n16:20\n18:10",
    "6\n19:00\n20:50",
    "7\n21:00\n21:50",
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
 * 网格色块的纵向位置：普通课程（含错峰课）原样占满当前节次，不再因错峰下移；
 * 仅实验/考试等按自身跨节偏移与高度定位。
 */
private fun Modifier.courseBlockPlacement(course: Course, cellHeight: Dp): Modifier =
    offset(y = cellHeight * course.eventSlotOffset).height(cellHeight * course.eventSlotHeight)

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
    studentName: String = "",
                                        ) {
    var showWeekPicker by remember { mutableStateOf(false) }
    var colorMode by remember { mutableStateOf(CourseColorMode.BY_COURSE) }
    var overlappingSlotCourses by remember { mutableStateOf<List<Course>?>(null) }
    val courseColorSlots = remember(state.scheduleCourses) {
        buildCourseColorSlotMap(state.scheduleCourses)
    }
    val onToggleScheduleType = {
        model.selectScheduleType(
            if (state.scheduleType == CourseScheduleType.CURRENT) {
                CourseScheduleType.SELECTION
            } else {
                CourseScheduleType.CURRENT
            },
        )
    }
    val onToggleCompactViewMode = {
        model.selectCompactViewMode(
            if (state.compactViewMode == CourseCompactViewMode.WEEK) {
                CourseCompactViewMode.DAY
            } else {
                CourseCompactViewMode.WEEK
            },
        )
    }
    val onToggleColorMode = {
        colorMode = if (colorMode == CourseColorMode.BY_COURSE) {
            CourseColorMode.BY_CATEGORY
        } else {
            CourseColorMode.BY_COURSE
        }
    }
    val weekScrollAccumulator = remember { CourseWeekScrollAccumulator() }
    val useFingerWeekPager = shouldUseFingerWeekPager(currentPlatform())
    val onBackToCurrentWeek = if (
        state.hasCurrentTeachingWeek &&
        state.selectedWeek != state.currentWeek &&
        state.selectedNonTeachingWeekStart == null
    ) {
        { model.selectWeek(state.currentWeek) }
    } else {
        null
    }

    // 只灌缓存；网络自动同步由 AuthenticatedAppShell 在登录成功后触发（可重试）。
    LaunchedEffect(model) {
        model.initialize(refreshFromNetwork = false)
    }

    Column(
        modifier = if (expanded) {
            modifier.padding(vertical = 4.dp)
        } else {
            modifier.padding(top = 4.dp)
        },
        verticalArrangement = Arrangement.spacedBy(if (expanded) 8.dp else 6.dp),
    ) {
        // 同步态在 DestinationPage 顶栏；此处不再放页内「同步课表」。
        state.failure?.let { failure ->
            Box(Modifier.padding(horizontal = if (expanded) 8.dp else 16.dp)) {
                CourseFailureBanner(
                    failure = failure,
                    hasContent = state.courses.isNotEmpty(),
                    onRetry = onRefresh,
                    onDismiss = model::dismissFailure,
                )
            }
        }

        when {
            state.isLoading && state.courses.isEmpty() && !expanded -> CourseLoadingState()
            else -> {
                if (expanded) {
                    Row(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        val showEmptySchedule = state.scheduleCourses.isEmpty() && !state.isNonTeachingWeek
                        val showOutsideTeaching = state.dateOutsideTeachingWeeks && state.selectedNonTeachingWeekStart == null
                        val weekPaneModifier = Modifier
                            .weight(0.65f)
                            .fillMaxHeight()
                        Column(
                            modifier = if (useFingerWeekPager || showEmptySchedule || showOutsideTeaching) {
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
                                colorMode = colorMode,
                                onToggleScheduleType = onToggleScheduleType,
                                onToggleCompactViewMode = null,
                                onToggleColorMode = onToggleColorMode,
                                canPrevious = model.canMoveWeekBy(-1),
                                canNext = model.canMoveWeekBy(1),
                                onPrevious = { model.moveWeekBy(-1) },
                                onNext = { model.moveWeekBy(1) },
                                onOpenWeekPicker = { showWeekPicker = true },
                                onBackToCurrentWeek = onBackToCurrentWeek,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                            if (showEmptySchedule) {
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                    if (state.isLoading) CourseLoadingState() else CourseEmptyState(state.scheduleType, onRefresh)
                                }
                            } else if (showOutsideTeaching) {
                                NonTeachingDateState(state.selectedDate, Modifier.weight(1f).fillMaxWidth())
                            } else {
                                if (colorMode == CourseColorMode.BY_CATEGORY) {
                                    CourseTypeLegend(
                                        mappingLoaded = courseTypesByCode != null,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                                    )
                                }
                                if (useFingerWeekPager) {
                                    ExpandedWeekPager(
                                        state = state,
                                        courseTypesByCode = courseTypesByCode,
                                        colorMode = colorMode,
                                        colorSlots = courseColorSlots,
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
                                            colorMode = colorMode,
                                            colorSlots = courseColorSlots,
                                            weekStartDate = page.startDate,
                                            selectedCourseId = state.selectedCourseId,
                                            onOpen = model::showCourseDetails,
                                            modifier = Modifier.fillMaxSize().padding(start = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                        CourseDetailPanel(
                            weekStartDate = state.selectedNonTeachingWeekStart ?: state.weekDate()?.startDate,
                            course = state.selectedCourse,
                            modifier = Modifier.weight(0.35f).fillMaxHeight().padding(end = 8.dp),
                        )
                    }
                } else if (state.scheduleCourses.isEmpty() && !state.isNonTeachingWeek) {
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CourseControlBar(
                            state = state,
                            colorMode = colorMode,
                            onToggleScheduleType = onToggleScheduleType,
                            onToggleCompactViewMode = onToggleCompactViewMode,
                            onToggleColorMode = onToggleColorMode,
                            canPrevious = model.canMoveWeekBy(-1),
                            canNext = model.canMoveWeekBy(1),
                            onPrevious = { model.moveWeekBy(-1) },
                            onNext = { model.moveWeekBy(1) },
                            onOpenWeekPicker = { showWeekPicker = true },
                            onBackToCurrentWeek = onBackToCurrentWeek,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        CourseEmptyState(state.scheduleType, onRefresh)
                    }
                } else {
                    // 紧凑端：摘要 + 星期选择 + 日课表同一滚动体。
                    CourseCompactScrollableContent(
                        state = state,
                        courseTypesByCode = courseTypesByCode,
                        colorMode = colorMode,
                        onToggleScheduleType = onToggleScheduleType,
                        onToggleCompactViewMode = onToggleCompactViewMode,
                        onToggleColorMode = onToggleColorMode,
                        colorSlots = courseColorSlots,
                        model = model,
                        weekScrollAccumulator = weekScrollAccumulator,
                        onOpenWeekPicker = { showWeekPicker = true },
                        onOpen = model::showCourseDetails,
                        onOpenSlotCourses = { overlappingSlotCourses = it },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    overlappingSlotCourses?.let { slotCourses ->
                        AppleSheet(
                            onDismissRequest = { overlappingSlotCourses = null },
                            title = "本节课程（${slotCourses.size} 门）",
                        ) {
                            val slotScrollState = rememberScrollState()
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .sheetBodyScroll(slotScrollState)
                                    .padding(horizontal = 20.dp, vertical = 8.dp)
                                    .padding(bottom = 20.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                slotCourses.forEachIndexed { index, course ->
                                    CourseListCard(
                                        course = course,
                                        courseTypesByCode = courseTypesByCode,
                                        colorMode = colorMode,
                                        colorSlots = courseColorSlots,
                                        onOpen = { courseId ->
                                            overlappingSlotCourses = null
                                            model.showCourseDetails(courseId)
                                        },
                                        showStaggeredTime = true,
                                        schoolDate = course.dateInWeek(
                                            state.selectedNonTeachingWeekStart ?: state.weekDate()?.startDate,
                                        ),
                                        position = groupedCardPosition(index, slotCourses.size),
                                    )
                                }
                            }
                        }
                    }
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

    if (showWeekPicker) {
        // iOS 按芯片实际高度展开（超出可用高度时由 sheet 滚动）；其他平台仍全屏展开。
        val fitPickerSheet = currentPlatform().family == PlatformFamily.IOS
        AppleSheet(
            onDismissRequest = { showWeekPicker = false },
            title = "前往周数",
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
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "选择教学周（第 1–${COURSE_PICKER_MAX_WEEK} 周）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val pickerPages = courseWeekPickerPages(state)
                    FilterChip(
                        selected = state.selectedWeek == 0 && state.selectedNonTeachingWeekStart == null,
                        onClick = {
                            model.selectWeek(0)
                            showWeekPicker = false
                        },
                        label = { Text("全部教学周") },
                    )
                    pickerPages.forEach { page ->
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
                                showWeekPicker = false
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
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    if (showCalendarExportSheet) {
        val staggered = LocalStaggeredClassTimes.current
        // 导出面板要放课程选择 + 导出动作，半屏放不下 → 全屏展开并可滚动到底。
        AppleSheet(
            onDismissRequest = onDismissCalendarExport,
            title = if (state.scheduleType == CourseScheduleType.SELECTION) "导出选课课表" else "添加到日历",
            needsFullHeight = true,
        ) {
            val exportScrollState = rememberScrollState()
            CourseCalendarExportSheet(
                courseState = state,
                staggeredClassTimes = staggered,
                courseTypesByCode = courseTypesByCode,
                studentName = studentName,
                fileGateway = fileGateway,
                systemCalendarGateway = systemCalendarGateway,
                onDone = onDismissCalendarExport,
                modifier = Modifier.sheetBodyScroll(exportScrollState),
            )
        }
    }
}

@Composable
private fun SummaryAction(
    label: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SummaryAction(
        label = AnnotatedString(label),
        description = description,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun SummaryAction(
    label: AnnotatedString,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        color = colors.controlSurface,
        contentColor = colors.onSurface,
        shape = ExpressiveCorners.capsule,
        modifier = modifier
            .heightIn(min = CourseControlActionHeight)
            .semantics { contentDescription = description },
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 双态切换文案（如「本学期/选课课表」「概览/列表」）：当前激活侧加粗高亮，另一侧弱化。 */
@Composable
private fun dualToggleLabel(
    first: String,
    second: String,
    firstActive: Boolean,
): AnnotatedString {
    val colors = MaterialTheme.colorScheme
    val activeStyle = SpanStyle(color = colors.primary, fontWeight = FontWeight.Bold)
    val inactiveStyle = SpanStyle(
        color = colors.onSurfaceVariant.accessibleAlpha(0.65f),
        fontWeight = FontWeight.Normal,
    )
    return buildAnnotatedString {
        withStyle(if (firstActive) activeStyle else inactiveStyle) {
            append(first)
        }
        withStyle(inactiveStyle) {
            append("/")
        }
        withStyle(if (!firstActive) activeStyle else inactiveStyle) {
            append(second)
        }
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

/** 连接式周次导航中央的文案：周次 / 概览（左右切换周数） / 非教学周，以及日期区间或非教学周状态。 */
internal fun courseWeekGroupLabels(state: CourseScheduleUiState): Pair<String, String?> {
    val label = when {
        state.isNonTeachingWeek -> "非教学周"
        state.selectedWeek == 0 -> "概览（左右切换周数）"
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
    // 教务解析沿用旧字段名，true 表示选课课表。
    if (course.isCurrentSemester || schoolDate != now.date) return false
    if (course.scheduleEventKind != null && course.eventDates.let { it.isNotEmpty() && schoolDate.toString() !in it }) return false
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
    colorMode: CourseColorMode,
    colorSlots: Map<String, Int>,
    weekStartDate: LocalDate?,
    selectedCourseId: Int?,
    onOpen: (Int) -> Unit,
    modifier: Modifier,
    fitAllSlots: Boolean = false,
) {
    val byLocation = courses.groupBy(Course::courseLocationIndex)
    val showOccurrenceClocks = weekNeedsOccurrenceClocks(weekStartDate)
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
    val headerHeight = 42.dp * fontScale
    val axisWidth = 54.dp * fontScale.coerceAtMost(1.3f)
    val colors = MaterialTheme.colorScheme
    val headerLine = colors.outlineVariant.copy(alpha = 0.45f)
    val slotLine = colors.outlineVariant.copy(alpha = 0.24f)
    val axisLine = colors.outlineVariant.copy(alpha = 0.35f)
    val todayTint = colors.primary.copy(alpha = 0.04f)
    val gridShape = RectangleShape
    ReadableWeekGridViewport(modifier, fitAllSlots) { gridModifier ->
        Column(
            modifier = gridModifier
                .clip(gridShape)
                .background(colors.contentCard, gridShape)
                .border(0.5.dp, colors.outlineVariant.copy(alpha = 0.55f), gridShape),
        ) {
            val today = schoolNow().date
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(headerHeight)
                    .drawBehind {
                        drawLine(headerLine, Offset(0f, size.height), Offset(size.width, size.height), 0.5.dp.toPx())
                    },
            ) {
                Box(modifier = Modifier.width(axisWidth).fillMaxHeight())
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
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .drawBehind {
                            if (slot > 0) {
                                drawLine(slotLine, Offset(0f, 0f), Offset(size.width, 0f), 0.5.dp.toPx())
                            }
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .width(axisWidth)
                            .fillMaxHeight()
                            .drawBehind {
                                drawLine(axisLine, Offset(size.width, 0f), Offset(size.width, size.height), 0.5.dp.toPx())
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (showOccurrenceClocks) slotLabels[slot].substringBefore('\n')
                            else slotLabel(slot, weekStartDate ?: schoolNow().date).replace('–', '\n'),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 4,
                        )
                    }
                    repeat(7) { day ->
                        val location = slot * 8 + day + 1
                        val cellDate = (weekStartDate ?: schoolNow().date).plusDays(day)
                        val isTodayCol = weekStartDate != null && cellDate == today
                        CourseGridCell(
                            schoolDate = cellDate,
                            showTime = showOccurrenceClocks,
                            courses = byLocation[location].orEmpty(),
                            courseTypesByCode = courseTypesByCode,
                            colorMode = colorMode,
                            colorSlots = colorSlots,
                            selectedCourseId = selectedCourseId,
                            onOpen = onOpen,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .then(if (isTodayCol) Modifier.background(todayTint) else Modifier),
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
    colorMode: CourseColorMode,
    colorSlots: Map<String, Int>,
    selectedCourseId: Int?,
    onOpen: (Int) -> Unit,
    modifier: Modifier,
) {
    val staggered = LocalStaggeredClassTimes.current
    val schoolClock = schoolNow()
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        if (courses.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxSize()) {
                courses.forEach { course ->
                    val colors = resolvedCourseColors(course, courseTypesByCode, colorMode, colorSlots)
                    val isSelected = course.id == selectedCourseId
                    val ongoing = courseOngoingNow(course, schoolDate, staggered, schoolClock)
                    val place = displayShortCoursePlace(course.coursePlace)
                    val teacher = course.courseTeacher.trim()
                        .takeIf { it.isNotBlank() && course.scheduleEventKind != "exam" }
                        .orEmpty()
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                        val effectiveHeight = maxHeight * course.eventSlotHeight
                        val roomyWidth = maxWidth >= 76.dp
                        val titleSize = if (roomyWidth) 13.5.sp else 11.5.sp
                        val titleLineHeight = if (roomyWidth) 16.sp else 13.5.sp
                        val metaSize = if (roomyWidth) 12.sp else 10.sp
                        val metaLineHeight = if (roomyWidth) 14.5.sp else 12.sp
                        val badgeSize = if (roomyWidth) 10.5.sp else 9.5.sp
                        val badgeLineHeight = if (roomyWidth) 13.sp else 11.5.sp
                        val showLocation = place.isNotBlank() && maxWidth >= 52.dp &&
                            effectiveHeight >= if (showTime) 72.dp else 44.dp
                        val showTeacher = teacher.isNotBlank() && maxWidth >= 52.dp &&
                            effectiveHeight >= 58.dp && !showTime
                        val roomyForOngoing = maxHeight >= 52.dp
                        val titleMaxLines = when {
                            showTime -> 1
                            showTeacher && showLocation -> if (effectiveHeight >= 74.dp) 2 else 1
                            else -> 2
                        }
                        Surface(
                            onClick = { onOpen(course.id) },
                            modifier = Modifier.fillMaxWidth().courseBlockPlacement(course, maxHeight),
                            color = colors.container,
                            shape = RectangleShape,
                            border = androidx.compose.foundation.BorderStroke(
                                width = when {
                                    isSelected -> 2.dp
                                    ongoing -> 1.5.dp
                                    else -> 0.5.dp
                                },
                                color = when {
                                    isSelected -> MaterialTheme.colorScheme.primary
                                    ongoing -> colors.accent
                                    else -> colors.accent.copy(alpha = 0.24f)
                                },
                            ),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 7.dp, vertical = 5.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                            ) {
                                Text(
                                    displayScheduleCourseName(course.courseName),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = titleSize,
                                        lineHeight = titleLineHeight,
                                    ),
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = titleMaxLines,
                                    overflow = TextOverflow.Ellipsis,
                                    color = colors.onContainer,
                                )
                                if (showTime) course.displayStartTime(staggered, schoolDate)?.let { clock ->
                                    Text(
                                        clock,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = badgeSize,
                                            lineHeight = badgeLineHeight,
                                        ),
                                        maxLines = 2,
                                        color = colors.onContainer,
                                    )
                                }
                                if (showTeacher) Text(
                                    teacher,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = metaSize,
                                        lineHeight = metaLineHeight,
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = colors.onContainer.accessibleAlpha(0.76f),
                                )
                                if (showLocation) Text(
                                    place,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = metaSize,
                                        lineHeight = metaLineHeight,
                                    ),
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = colors.onContainer.accessibleAlpha(0.86f),
                                )
                                if (ongoing && roomyForOngoing) Text(
                                    "进行中",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = badgeSize,
                                        lineHeight = badgeLineHeight,
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    color = colors.accent,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 合并控制栏周次条的固定高度：44.dp。 */
internal val CourseControlBarHeight = 44.dp

/** 第二排快捷操作按钮（本学期 / 选课课表 / 前往日期 / 前往周数）的统一最小高度。 */
internal val CourseControlActionHeight = 38.dp

/**
 * 课表顶部控制区：
 * - 第一排：连接式周次切换（‹ 第 X 周 / 概览（左右切换周数） ›）；点击中央打开「前往周数」；
 * - 第二排：本学期 / 选课课表（直接切换，不再藏进弹层）+ 前往日期 + 前往周数；
 * - 宽屏（可用 ≥ 620.dp 且常规字号）合并为单行；手机与窄屏/大字号下排成两行，
 *   第二排用 FlowRow 保证 1.5× 以上字号自然换行不截断。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CourseControlBar(
    state: CourseScheduleUiState,
    colorMode: CourseColorMode,
    onToggleScheduleType: () -> Unit,
    onToggleCompactViewMode: (() -> Unit)?,
    onToggleColorMode: () -> Unit,
    canPrevious: Boolean,
    canNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenWeekPicker: () -> Unit,
    onBackToCurrentWeek: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val (weekLabel, weekRange) = courseWeekGroupLabels(state)
    val onCurrentWeek = state.hasCurrentTeachingWeek &&
        state.selectedWeek == state.currentWeek &&
        state.selectedNonTeachingWeekStart == null
    val conversionNote = schoolTimeConversionNote()
    val scheduleTypeLabel = dualToggleLabel(
        first = "本学期",
        second = "选课课表",
        firstActive = state.scheduleType == CourseScheduleType.CURRENT,
    )
    val scheduleTypeDescription = if (state.scheduleType == CourseScheduleType.CURRENT) {
        "当前为本学期课表，点按切换到选课课表"
    } else {
        "当前为选课课表，点按切换到本学期课表"
    }
    val colorModeLabel = if (colorMode == CourseColorMode.BY_COURSE) "按课程着色" else "按性质着色"
    val colorModeDescription = if (colorMode == CourseColorMode.BY_COURSE) {
        "当前按课程分色，点按切换为按课程性质着色"
    } else {
        "当前按课程性质着色，点按切换为按课程分色"
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fontScale = LocalDensity.current.fontScale
            val stacked = maxWidth < 520.dp || fontScale >= 1.3f
            if (stacked) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CourseWeekNavigationGroup(
                        weekLabel = weekLabel,
                        subtitle = weekRange,
                        canPrevious = canPrevious,
                        canNext = canNext,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onOpenPicker = onOpenWeekPicker,
                        modifier = Modifier.fillMaxWidth(),
                        dense = true,
                        onCurrentWeek = onCurrentWeek,
                        onBackToCurrentWeek = onBackToCurrentWeek,
                    )
                    CourseControlActionRow(
                        scheduleType = state.scheduleType,
                        compactViewMode = state.compactViewMode,
                        colorMode = colorMode,
                        onToggleScheduleType = onToggleScheduleType,
                        onToggleCompactViewMode = onToggleCompactViewMode,
                        onToggleColorMode = onToggleColorMode,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CourseWeekNavigationGroup(
                        weekLabel = weekLabel,
                        subtitle = weekRange,
                        canPrevious = canPrevious,
                        canNext = canNext,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onOpenPicker = onOpenWeekPicker,
                        modifier = Modifier.weight(1f),
                        dense = true,
                        onCurrentWeek = onCurrentWeek,
                        onBackToCurrentWeek = onBackToCurrentWeek,
                    )
                    SummaryAction(scheduleTypeLabel, scheduleTypeDescription, onToggleScheduleType)
                    onToggleCompactViewMode?.let { toggleView ->
                        val viewLabel = dualToggleLabel(
                            first = "概览",
                            second = "列表",
                            firstActive = state.compactViewMode == CourseCompactViewMode.WEEK,
                        )
                        val viewDesc = if (state.compactViewMode == CourseCompactViewMode.WEEK) {
                            "当前为概览视图，点按切换到列表视图"
                        } else {
                            "当前为列表视图，点按切换到概览视图"
                        }
                        SummaryAction(viewLabel, viewDesc, toggleView)
                    }
                    SummaryAction(colorModeLabel, colorModeDescription, onToggleColorMode)
                }
            }
        }
        if (conversionNote != null) {
            Text(
                conversionNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 第二排操作按钮：紧凑端单行三枚切换按钮「本学期/选课课表」「色块概览/课程列表」「按课程/性质着色」。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CourseControlActionRow(
    scheduleType: CourseScheduleType,
    compactViewMode: CourseCompactViewMode,
    colorMode: CourseColorMode,
    onToggleScheduleType: () -> Unit,
    onToggleCompactViewMode: (() -> Unit)?,
    onToggleColorMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheduleTypeLabel = dualToggleLabel(
        first = "本学期",
        second = "选课课表",
        firstActive = scheduleType == CourseScheduleType.CURRENT,
    )
    val scheduleTypeDescription = if (scheduleType == CourseScheduleType.CURRENT) {
        "当前为本学期课表，点按切换到选课课表"
    } else {
        "当前为选课课表，点按切换到本学期课表"
    }
    val viewModeLabel = dualToggleLabel(
        first = "概览",
        second = "列表",
        firstActive = compactViewMode == CourseCompactViewMode.WEEK,
    )
    val viewModeDescription = if (compactViewMode == CourseCompactViewMode.WEEK) {
        "当前为概览视图，点按切换到列表视图"
    } else {
        "当前为列表视图，点按切换到概览视图"
    }
    val colorModeLabel = if (colorMode == CourseColorMode.BY_COURSE) "按课程着色" else "按性质着色"
    val colorModeDescription = if (colorMode == CourseColorMode.BY_COURSE) {
        "当前按课程分色，点按切换为按课程性质着色"
    } else {
        "当前按课程性质着色，点按切换为按课程分色"
    }
    val largeFont = LocalDensity.current.fontScale >= 1.3f
    if (!largeFont && onToggleCompactViewMode != null) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SummaryAction(scheduleTypeLabel, scheduleTypeDescription, onToggleScheduleType, Modifier.weight(1.3f))
            SummaryAction(viewModeLabel, viewModeDescription, onToggleCompactViewMode, Modifier.weight(0.85f))
            SummaryAction(colorModeLabel, colorModeDescription, onToggleColorMode, Modifier.weight(1f))
        }
    } else {
        FlowRow(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            SummaryAction(scheduleTypeLabel, scheduleTypeDescription, onToggleScheduleType)
            onToggleCompactViewMode?.let { toggleView ->
                SummaryAction(viewModeLabel, viewModeDescription, toggleView)
            }
            SummaryAction(colorModeLabel, colorModeDescription, onToggleColorMode)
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
    /** 当前选中的就是本周：紧凑态显示「第 X 周 本周」，完整态副文案后缀「· 本周」。 */
    onCurrentWeek: Boolean = false,
    /**
     * 一键回到当前教学周；不在本周时中央格右侧出现「本周」轻徽标，已在本周时传 null。
     */
    onBackToCurrentWeek: (() -> Unit)? = null,
) {
    val motion = rememberContentMotion()
    val colors = MaterialTheme.colorScheme
    // 读屏始终播报完整信息（周次 + 日期区间 + 本周状态），不受视觉降档影响。
    val fullAccessibilitySubtitle = listOfNotNull(
        subtitle,
        "本周".takeIf { onCurrentWeek },
    ).joinToString(" · ").takeIf { it.isNotEmpty() }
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
                description = listOfNotNull(weekLabel, fullAccessibilitySubtitle, "点按前往教学周")
                    .joinToString("，"),
                onClick = onOpenPicker, modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                if (dense) {
                    // 真实宽度实测降档：宽屏保留日期区间，窄屏省日期干净显示「第 X 周 本周」，绝不省略成「…」。
                    WeekNavDenseCenterContent(
                        weekLabel = weekLabel,
                        fullSubtitle = subtitle,
                        onCurrentWeek = onCurrentWeek,
                        onBackToCurrentWeek = onBackToCurrentWeek,
                    )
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
                        fullAccessibilitySubtitle?.let {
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
private fun CompactDaySelector(selectedDay: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    // 固定单行七等分，不随字号/机型折成两行（原 FlowRow +「周一」会在 Pro Max 上折行）。
    Surface(
        modifier = modifier,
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
    colorMode: CourseColorMode,
    onToggleScheduleType: () -> Unit,
    onToggleCompactViewMode: () -> Unit,
    onToggleColorMode: () -> Unit,
    colorSlots: Map<String, Int>,
    model: CourseScheduleScreenModel,
    weekScrollAccumulator: CourseWeekScrollAccumulator,
    onOpenWeekPicker: () -> Unit,
    onOpen: (Int) -> Unit,
    onOpenSlotCourses: (List<Course>) -> Unit,
    modifier: Modifier,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth >= 520.dp && maxWidth > maxHeight
        val landscapeControlsWidth = (maxWidth * 0.28f).coerceIn(210.dp, 280.dp)
        if (landscape) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LandscapeCourseControls(
                    state = state,
                    courseTypesByCode = courseTypesByCode,
                    colorMode = colorMode,
                    onToggleScheduleType = onToggleScheduleType,
                    onToggleCompactViewMode = onToggleCompactViewMode,
                    onToggleColorMode = onToggleColorMode,
                    model = model,
                    onOpenWeekPicker = onOpenWeekPicker,
                    modifier = Modifier.width(landscapeControlsWidth).fillMaxHeight().padding(start = 16.dp),
                )
                val tableModifier = Modifier.weight(1f).fillMaxHeight()
                if (state.dateOutsideTeachingWeeks && state.selectedNonTeachingWeekStart == null) {
                    NonTeachingDateState(state.selectedDate, tableModifier)
                } else if (state.compactViewMode == CourseCompactViewMode.DAY) {
                    CompactDayPager(
                        weekStartDate = state.selectedNonTeachingWeekStart ?: state.weekDate()?.startDate,
                        courses = state.visibleCourses,
                        courseTypesByCode = courseTypesByCode,
                        colorMode = colorMode,
                        colorSlots = colorSlots,
                        selectedDay = state.selectedDay,
                        onSelectDay = model::selectDay,
                        onOpen = onOpen,
                        modifier = tableModifier,
                    )
                } else {
                    CompactWeekPager(
                        state = state,
                        courseTypesByCode = courseTypesByCode,
                        colorMode = colorMode,
                        colorSlots = colorSlots,
                        model = model,
                        weekScrollAccumulator = weekScrollAccumulator,
                        onOpen = onOpen,
                        onOpenSlotCourses = onOpenSlotCourses,
                        modifier = tableModifier,
                        showLegend = false,
                        fitAllSlots = true,
                    )
                }
            }
        } else {
            val shortViewport = maxHeight < 300.dp
            val gridHeight = 42.dp + 56.dp * 7 * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f) + 50.dp
            Column(
                modifier = if (shortViewport) Modifier.fillMaxSize().verticalScroll(rememberScrollState()) else Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CourseControlBar(
                    state = state,
                    colorMode = colorMode,
                    onToggleScheduleType = onToggleScheduleType,
                    onToggleCompactViewMode = onToggleCompactViewMode,
                    onToggleColorMode = onToggleColorMode,
                    canPrevious = model.canMoveWeekBy(-1),
                    canNext = model.canMoveWeekBy(1),
                    onPrevious = { model.moveWeekBy(-1) },
                    onNext = { model.moveWeekBy(1) },
                    onOpenWeekPicker = onOpenWeekPicker,
                    onBackToCurrentWeek = if (
                        state.hasCurrentTeachingWeek &&
                        state.selectedWeek != state.currentWeek &&
                        state.selectedNonTeachingWeekStart == null
                    ) {
                        { model.selectWeek(state.currentWeek) }
                    } else {
                        null
                    },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                if (state.dateOutsideTeachingWeeks && state.selectedNonTeachingWeekStart == null) {
                    NonTeachingDateState(state.selectedDate, if (shortViewport) Modifier.fillMaxWidth().height(gridHeight) else Modifier.weight(1f).fillMaxWidth())
                } else if (state.compactViewMode == CourseCompactViewMode.DAY) {
                    CompactDaySelector(
                        state.selectedDay,
                        model::selectDay,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    CompactDayPager(
                        weekStartDate = state.selectedNonTeachingWeekStart ?: state.weekDate()?.startDate,
                        courses = state.visibleCourses,
                        courseTypesByCode = courseTypesByCode,
                        colorMode = colorMode,
                        colorSlots = colorSlots,
                        selectedDay = state.selectedDay,
                        onSelectDay = model::selectDay,
                        onOpen = onOpen,
                        modifier = if (shortViewport) Modifier.fillMaxWidth().height(gridHeight) else Modifier.weight(1f).fillMaxWidth(),
                    )
                } else {
                    CompactWeekPager(
                        state = state,
                        courseTypesByCode = courseTypesByCode,
                        colorMode = colorMode,
                        colorSlots = colorSlots,
                        model = model,
                        weekScrollAccumulator = weekScrollAccumulator,
                        onOpen = onOpen,
                        onOpenSlotCourses = onOpenSlotCourses,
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
    colorMode: CourseColorMode,
    onToggleScheduleType: () -> Unit,
    onToggleCompactViewMode: () -> Unit,
    onToggleColorMode: () -> Unit,
    model: CourseScheduleScreenModel,
    onOpenWeekPicker: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(
            bottom = if (state.compactViewMode == CourseCompactViewMode.DAY) LocalBottomBarClearance.current else 0.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.fillMaxWidth().expressiveClick(MaterialTheme.shapes.medium, onOpenWeekPicker, pressSize = ExpressivePressSize.CONTROL)) {
            Text(if (state.scheduleType == CourseScheduleType.CURRENT) "本学期课表" else "选课课表",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(when {
                state.isNonTeachingWeek -> "非教学周"
                state.selectedWeek == 0 -> "概览（左右切换周数）"
                else -> "第 ${state.selectedWeek} 周"
            }, style = MaterialTheme.typography.bodyMedium)
            state.compactSummarySubtitle(includeToday = state.compactViewMode == CourseCompactViewMode.DAY)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        CourseControlActionRow(
            scheduleType = state.scheduleType,
            compactViewMode = state.compactViewMode,
            colorMode = colorMode,
            onToggleScheduleType = onToggleScheduleType,
            onToggleCompactViewMode = onToggleCompactViewMode,
            onToggleColorMode = onToggleColorMode,
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.compactViewMode == CourseCompactViewMode.DAY) {
            CompactDaySelector(state.selectedDay, model::selectDay)
        }
        if (colorMode == CourseColorMode.BY_CATEGORY) {
            CourseTypeLegend(
                mappingLoaded = courseTypesByCode != null,
                modifier = Modifier.fillMaxWidth(),
                separateEvents = true,
            )
        }
        Text(if (state.compactViewMode == CourseCompactViewMode.WEEK) "左右滑动切换周数" else "左右滑动切换日期",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CompactDayPager(
    weekStartDate: LocalDate?,
    courses: List<Course>,
    courseTypesByCode: Map<String, CourseType>?,
    colorMode: CourseColorMode,
    colorSlots: Map<String, Int>,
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 18.dp + LocalBottomBarClearance.current),
        ) {
            items((0 until 7).toList(), key = { "day-$day-slot-$it" }) { slot ->
                val location = slot * 8 + day + 1
                DayScheduleSlotRow(
                    slotLabel = slotLabel(slot, (weekStartDate ?: schoolNow().date).plusDays(day)),
                    schoolDate = (weekStartDate ?: schoolNow().date).plusDays(day),
                    slotCourses = byLocation[location].orEmpty(),
                    courseTypesByCode = courseTypesByCode,
                    colorMode = colorMode,
                    colorSlots = colorSlots,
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
    colorMode: CourseColorMode,
    colorSlots: Map<String, Int>,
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
                courses = state.coursesForPage(null, weekPage.startDate),
                courseTypesByCode = courseTypesByCode,
                colorMode = colorMode,
                colorSlots = colorSlots,
                weekStartDate = weekPage.startDate,
                selectedCourseId = state.selectedCourseId,
                onOpen = model::showCourseDetails,
                modifier = Modifier.fillMaxSize().padding(start = 8.dp),
            )
        } else {
            WeekGrid(
                courses = state.coursesForPage(weekPage.teachingWeek ?: 0, weekPage.startDate),
                courseTypesByCode = courseTypesByCode,
                colorMode = colorMode,
                colorSlots = colorSlots,
                weekStartDate = weekPage.startDate
                    ?: weekPage.teachingWeek?.let { state.weekDate(it)?.startDate },
                selectedCourseId = state.selectedCourseId,
                onOpen = model::showCourseDetails,
                modifier = Modifier.fillMaxSize().padding(start = 8.dp),
            )
        }
    }
}

@Composable
private fun CompactWeekPager(
    state: CourseScheduleUiState,
    courseTypesByCode: Map<String, CourseType>?,
    colorMode: CourseColorMode,
    colorSlots: Map<String, Int>,
    model: CourseScheduleScreenModel,
    weekScrollAccumulator: CourseWeekScrollAccumulator,
    onOpen: (Int) -> Unit,
    onOpenSlotCourses: (List<Course>) -> Unit,
    modifier: Modifier,
    showLegend: Boolean = true,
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
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showLegend && colorMode == CourseColorMode.BY_CATEGORY) {
            CourseTypeLegend(
                mappingLoaded = courseTypesByCode != null,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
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
                    courses = state.coursesForPage(null, weekPage.startDate),
                    courseTypesByCode = courseTypesByCode,
                    colorMode = colorMode,
                    colorSlots = colorSlots,
                    weekStartDate = weekPage.startDate,
                    selectedCourseId = state.selectedCourseId,
                    onOpen = model::showCourseDetails,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                    fitAllSlots = fitAllSlots,
                )
            } else {
                CompactWeekGrid(
                    courses = state.coursesForPage(weekPage.teachingWeek ?: 0, weekPage.startDate),
                    courseTypesByCode = courseTypesByCode,
                    colorMode = colorMode,
                    colorSlots = colorSlots,
                    weekStartDate = weekPage.startDate
                        ?: weekPage.teachingWeek?.let { state.weekDate(it)?.startDate },
                    onOpen = onOpen,
                    onOpenSlotCourses = onOpenSlotCourses,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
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
    colorMode: CourseColorMode,
    colorSlots: Map<String, Int>,
    weekStartDate: LocalDate?,
    onOpen: (Int) -> Unit,
    onOpenSlotCourses: (List<Course>) -> Unit,
    modifier: Modifier,
    fitAllSlots: Boolean = false,
) {
    val byLocation = courses.groupBy(Course::courseLocationIndex)
    val showOccurrenceClocks = weekNeedsOccurrenceClocks(weekStartDate)
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
    val headerHeight = 36.dp * fontScale
    val colors = MaterialTheme.colorScheme
    val headerLine = colors.outlineVariant.copy(alpha = 0.45f)
    val slotLine = colors.outlineVariant.copy(alpha = 0.24f)
    val axisLine = colors.outlineVariant.copy(alpha = 0.35f)
    val todayTint = colors.primary.copy(alpha = 0.04f)
    val gridShape = RectangleShape
    val axisWidth = 31.dp * fontScale.coerceAtMost(1.35f)
    ReadableWeekGridViewport(modifier, fitAllSlots) { gridModifier ->
        Column(
            modifier = gridModifier
                .clip(gridShape)
                .background(colors.contentCard, gridShape)
                .border(0.5.dp, colors.outlineVariant.copy(alpha = 0.55f), gridShape),
        ) {
            val today = schoolNow().date
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(headerHeight)
                    .drawBehind {
                        drawLine(headerLine, Offset(0f, size.height), Offset(size.width, size.height), 0.5.dp.toPx())
                    },
            ) {
                Box(modifier = Modifier.width(axisWidth).fillMaxHeight())
                for (day in 0 until 7) {
                    WeekDayHeaderCell(
                        label = compactDayLabels[day],
                        date = weekStartDate?.plusDays(day),
                        today = today,
                        large = false,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
            repeat(7) { slot ->
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .drawBehind {
                            if (slot > 0) {
                                drawLine(slotLine, Offset(0f, 0f), Offset(size.width, 0f), 0.5.dp.toPx())
                            }
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .width(axisWidth)
                            .fillMaxHeight()
                            .drawBehind {
                                drawLine(axisLine, Offset(size.width, 0f), Offset(size.width, size.height), 0.5.dp.toPx())
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (showOccurrenceClocks) (slot + 1).toString()
                            else displaySchoolClockText(compactSlotLabels[slot], weekStartDate ?: schoolNow().date, markerSeparator = "\n"),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, lineHeight = 9.5.sp),
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            // 序号 + 开始时间 + 结束时间，换时区后可能多一行“前日/次日”。
                            maxLines = 4,
                        )
                    }
                    for (day in 0 until 7) {
                        val location = slot * 8 + day + 1
                        val cellDate = (weekStartDate ?: schoolNow().date).plusDays(day)
                        val isTodayCol = weekStartDate != null && cellDate == today
                        CompactCourseGridCell(
                            showTime = showOccurrenceClocks,
                            schoolDate = cellDate,
                            courses = byLocation[location].orEmpty(),
                            courseTypesByCode = courseTypesByCode,
                            colorMode = colorMode,
                            colorSlots = colorSlots,
                            onOpen = onOpen,
                            onOpenSlotCourses = onOpenSlotCourses,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .then(if (isTodayCol) Modifier.background(todayTint) else Modifier),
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
    colorMode: CourseColorMode,
    colorSlots: Map<String, Int>,
    onOpen: (Int) -> Unit,
    onOpenSlotCourses: (List<Course>) -> Unit,
    modifier: Modifier,
) {
    if (courses.isEmpty()) {
        Box(modifier)
        return
    }
    val sorted = remember(courses) {
        if (courses.size <= 1) courses
        else courses.sortedWith(
            compareBy<Course>(
                { parseCourseWeeks(it.courseTime).minOrNull() ?: Int.MAX_VALUE },
                Course::courseId,
                Course::id,
            ),
        )
    }
    if (sorted.size == 2) {
        // 两门重叠课（如概览态单双周）纵向紧贴叠排，占满整格且各自可点。
        Column(modifier = modifier) {
            sorted.forEach { course ->
                CompactCourseCard(
                    showTime = showTime,
                    schoolDate = schoolDate,
                    course = course,
                    courseTypesByCode = courseTypesByCode,
                    colorMode = colorMode,
                    colorSlots = colorSlots,
                    extraCount = 0,
                    onClick = { onOpen(course.id) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
        return
    }
    Box(modifier = modifier) {
        val primary = sorted.first()
        val extraCount = (sorted.size - 1).coerceAtLeast(0)
        CompactCourseCard(
            showTime = showTime,
            schoolDate = schoolDate,
            course = primary,
            courseTypesByCode = courseTypesByCode,
            colorMode = colorMode,
            colorSlots = colorSlots,
            extraCount = extraCount,
            onClick = {
                if (extraCount > 0) onOpenSlotCourses(sorted) else onOpen(primary.id)
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun CompactCourseCard(
    showTime: Boolean,
    schoolDate: LocalDate,
    course: Course,
    courseTypesByCode: Map<String, CourseType>?,
    colorMode: CourseColorMode,
    colorSlots: Map<String, Int>,
    extraCount: Int,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = resolvedCourseColors(course, courseTypesByCode, colorMode, colorSlots)
    val staggered = LocalStaggeredClassTimes.current
    val ongoing = courseOngoingNow(course, schoolDate, staggered, schoolNow())
    val name = displayScheduleCourseName(course.courseName)
    val teacher = course.courseTeacher.trim()
        .takeIf { it.isNotBlank() && course.scheduleEventKind != "exam" }
        .orEmpty()
    val shortPlace = displayShortCoursePlace(course.coursePlace)
    val eventTag = when (course.scheduleEventKind) {
        "exam" -> "考"
        "physicslab", "phydemo" -> "实"
        else -> null
    }
    val displayTitle = if (eventTag != null && !name.startsWith(eventTag)) "[$eventTag]$name" else name
    val nameSize = 9.sp
    val nameLineHeight = 10.5.sp
    val metaSize = 8.sp
    val metaLineHeight = 9.5.sp
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val effectiveHeight = maxHeight * course.eventSlotHeight
        val normalizedHeight = effectiveHeight / fontScale
        val showPlace = shortPlace.isNotBlank() && normalizedHeight >= 32.dp && !showTime
        val showTeacher = teacher.isNotBlank() && normalizedHeight >= 46.dp && !showTime
        val showOngoingLabel = ongoing && normalizedHeight >= 34.dp && !showTime
        val extraBottomLines = (if (showPlace) 1 else 0) + (if (showTeacher) 1 else 0) + (if (showOngoingLabel) 1 else 0)
        val titleMaxLines = when {
            normalizedHeight < 26.dp -> 1
            showTime -> 1
            extraBottomLines >= 3 -> if (normalizedHeight >= 72.dp) 2 else 1
            extraBottomLines == 2 -> when {
                normalizedHeight >= 66.dp -> 3
                normalizedHeight >= 52.dp -> 2
                else -> 1
            }
            extraBottomLines == 1 -> when {
                normalizedHeight >= 58.dp -> 3
                normalizedHeight >= 42.dp -> 2
                else -> 1
            }
            normalizedHeight >= 48.dp -> 3
            else -> 2
        }
        Surface(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().courseBlockPlacement(course, maxHeight).semantics {
                val time = course.displayEventTime(schoolDate)
                    ?: listOfNotNull(
                        course.displayClassTime(staggered, schoolDate).takeIf { course.isStaggered(staggered) || showTime },
                        course.courseTime,
                    ).joinToString(" ")
                val extraDesc = if (extraCount > 0) "，同节共 ${extraCount + 1} 门课" else ""
                val teacherDesc = if (teacher.isNotBlank()) "，$teacher" else ""
                contentDescription = "$name$teacherDesc，${course.eventDatesLabel()} $time，${displayCoursePlace(course.coursePlace)}" +
                    (if (ongoing) "，进行中" else "") + extraDesc + "，点按查看详情"
            },
            color = colors.container,
            shape = RectangleShape,
            border = androidx.compose.foundation.BorderStroke(
                width = if (ongoing) 1.5.dp else 0.5.dp,
                color = if (ongoing) colors.accent else colors.accent.copy(alpha = 0.24f),
            ),
        ) {
            Box(Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp, vertical = 3.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            displayTitle,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = nameSize,
                                lineHeight = nameLineHeight,
                            ),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = titleMaxLines,
                            overflow = TextOverflow.Ellipsis,
                            color = colors.onContainer,
                        )
                        if (showTime) {
                            course.displayStartTime(staggered, schoolDate)?.let { clock ->
                                Text(
                                    clock,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = metaSize,
                                        lineHeight = metaLineHeight,
                                    ),
                                    maxLines = 2,
                                    color = colors.onContainer,
                                )
                            }
                        }
                    }
                    if (showTeacher) {
                        Text(
                            teacher,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = metaSize,
                                lineHeight = metaLineHeight,
                            ),
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = colors.onContainer.accessibleAlpha(0.72f),
                        )
                    }
                    if (showOngoingLabel || showPlace) {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            if (showOngoingLabel) {
                                Text(
                                    "进行中",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 8.sp,
                                        lineHeight = 9.5.sp,
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    color = colors.accent,
                                )
                            }
                            if (showPlace) {
                                Text(
                                    shortPlace,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = metaSize,
                                        lineHeight = metaLineHeight,
                                    ),
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = colors.onContainer.accessibleAlpha(0.84f),
                                )
                            }
                        }
                    }
                }
                if (extraCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(2.dp)
                            .background(colors.accent, ExpressiveCorners.capsule)
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    ) {
                        Text(
                            "+$extraCount",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.5.sp, lineHeight = 9.sp),
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                }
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
    colorMode: CourseColorMode,
    colorSlots: Map<String, Int>,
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
                        course = course,
                        courseTypesByCode = courseTypesByCode,
                        colorMode = colorMode,
                        colorSlots = colorSlots,
                        onOpen = onOpen,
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
    colorMode: CourseColorMode,
    colorSlots: Map<String, Int>,
    onOpen: (Int) -> Unit,
    showStaggeredTime: Boolean,
    schoolDate: LocalDate,
    position: GroupedCardPosition,
) {
    val colors = resolvedCourseColors(course, courseTypesByCode, colorMode, colorSlots)
    val staggered = LocalStaggeredClassTimes.current
    val ongoing = courseOngoingNow(course, schoolDate, staggered, schoolNow())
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
                    Box(Modifier.size(8.dp).background(colors.accent, ExpressiveCorners.capsule))
                    Text(
                        "进行中",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = colors.onContainer,
                    )
                }
            }
            Text(
                course.displayTitleWithTeacher(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.onContainer,
            )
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
                "网络不可达，正在显示本地课表。"
            } else {
                "无法连接教务系统，请检查网络后重试。"
            }
            CourseScheduleSyncFailure.TIMEOUT -> if (hasContent) {
                "连接教务系统超时，正在显示本地课表，请稍后重试。"
            } else {
                "连接教务系统超时，请稍后重试。"
            }
            CourseScheduleSyncFailure.RATE_LIMITED -> if (hasContent) {
                "教务系统当前繁忙或触发频控（429/503），正在显示本地课表，请稍后重试。"
            } else {
                "教务系统当前繁忙或触发频控（429/503），请稍后重试。"
            }
            CourseScheduleSyncFailure.ACCESS_BLOCKED -> if (hasContent) {
                "请求被学校网关拦截（403），正在显示本地课表，请稍后再试。"
            } else {
                "请求被学校网关拦截（403），请稍后再试或检查校园网状态。"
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

@Composable
private fun resolvedCourseColors(
    course: Course,
    courseTypesByCode: Map<String, CourseType>?,
    colorMode: CourseColorMode,
    colorSlots: Map<String, Int>,
): CourseCategoryColors = when (colorMode) {
    CourseColorMode.BY_COURSE -> courseDistinctColors(course, colorSlots)
    CourseColorMode.BY_CATEGORY -> {
        val courseType = courseTypesByCode?.let { courseTypeForCourseName(course.courseId, it) }
            ?: CourseType.UNKNOWN
        scheduleCourseColors(course, courseType)
    }
}
