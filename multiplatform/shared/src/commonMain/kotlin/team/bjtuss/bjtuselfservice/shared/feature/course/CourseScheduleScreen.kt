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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopPagerWheel
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopPagerWheelEnabled
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import team.bjtuss.bjtuselfservice.shared.domain.course.displayScheduleCourseName
import team.bjtuss.bjtuselfservice.shared.domain.course.displayTitleWithTeacher
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import team.bjtuss.bjtuselfservice.shared.accessibleAlpha
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleSyncFailure
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.course.displayCoursePlace
import team.bjtuss.bjtuselfservice.shared.domain.course.displayShortCoursePlace
import team.bjtuss.bjtuselfservice.shared.domain.course.parseCourseWeeks
import team.bjtuss.bjtuselfservice.shared.domain.course.classTimeRange
import team.bjtuss.bjtuselfservice.shared.domain.time.schoolClockTextsAreUniform
import team.bjtuss.bjtuselfservice.shared.domain.time.displayTimeZone
import team.bjtuss.bjtuselfservice.shared.domain.time.schoolNow
import team.bjtuss.bjtuselfservice.shared.domain.time.displaySchoolClockText
import team.bjtuss.bjtuselfservice.shared.domain.time.schoolTimeConversionNote
import team.bjtuss.bjtuselfservice.shared.domain.course.STAGGERED_SLOT_INDEX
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.datetime.LocalDateTime
import team.bjtuss.bjtuselfservice.shared.domain.home.parseHmRange
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardRow
import team.bjtuss.bjtuselfservice.shared.feature.common.connectedGroupShape
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.theme.ContentMotion
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.contrastRatio
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberContentMotion

/** 详情/网格等完整日名。 */
private val dayLabels = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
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
 * 网格色块的基础留白；各色块在已定位容器内填满后再内缩，保证跨节合并后的相邻色块保持约 2.5dp 统一间距。
 */
private val CourseBlockGapInset = 1.25.dp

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

/** 连堂卡片以首节为代表，错峰时间取它实际覆盖的第二节。 */
private fun Course.staggeredStart(enabled: Boolean, slotSpan: Int, date: LocalDate): String? {
    val offset = STAGGERED_SLOT_INDEX - courseLocationIndex / 8
    if (!enabled || offset !in 0 until slotSpan) return null
    val entry = if (offset == 0) this else copy(courseLocationIndex = courseLocationIndex + offset * 8)
    return if (entry.isStaggered(enabled)) entry.displayStartTime(enabled, date) else null
}

@Composable
private fun StaggeredTimeMarker(start: String, tint: Color, showClockText: Boolean, modifier: Modifier) {
    BoxWithConstraints(
        modifier.clearAndSetSemantics { contentDescription = "第二节错峰，$start 开始" },
        contentAlignment = Alignment.BottomStart,
    ) {
        val style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 8.5.sp, lineHeight = 10.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Medium,
        )
        val icon = 10.dp
        val gap = ExpressiveSpacing.connection
        val measurer = rememberTextMeasurer()
        val fits = showClockText && '\n' !in start && with(LocalDensity.current) {
            measurer.measure(start, style).size.width.toDp() + icon + gap <= maxWidth
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
            Canvas(Modifier.size(icon)) {
                val unit = size.minDimension / 10
                drawCircle(tint, 4.2f * unit, style = Stroke(unit))
                drawLine(tint, center, center - Offset(0f, 2.5f * unit), unit, StrokeCap.Round)
                drawLine(tint, center, center + Offset(1.8f, unit), unit, StrokeCap.Round)
            }
            if (fits) Text(start, style = style, color = tint, maxLines = 1)
        }
    }
}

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
    colorByCourse: Boolean = false,
    showSaturday: Boolean = true,
    showSunday: Boolean = true,
) {
    val visibleDays = remember(showSaturday, showSunday) { scheduleGridDays(showSaturday, showSunday) }
    var showWeekPicker by remember { mutableStateOf(false) }
    val colorMode = if (colorByCourse) CourseColorMode.BY_COURSE else CourseColorMode.BY_CATEGORY
    var showDatePicker by remember { mutableStateOf(false) }
    var overlappingSlotCourseIds by remember { mutableStateOf<List<Int>?>(null) }
    val overlappingSlotCourses = remember(overlappingSlotCourseIds, state.visibleCourses) {
        overlappingSlotCourseIds?.let { ids ->
            val byId = state.visibleCourses.associateBy(Course::id)
            ids.mapNotNull(byId::get)
        }
    }
    LaunchedEffect(overlappingSlotCourseIds, overlappingSlotCourses) {
        if (overlappingSlotCourseIds != null && overlappingSlotCourses.isNullOrEmpty()) {
            overlappingSlotCourseIds = null
        }
    }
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
    val onPickDate = { showDatePicker = true }
    val selectedSpan = state.selectedCourse?.let { selected ->
        selectedOrdinaryCourseSpan(selected, state.visibleCourses)
    } ?: 1
    val weekScrollAccumulator = remember { CourseWeekScrollAccumulator() }
    val useFingerWeekPager = shouldUseFingerWeekPager(currentPlatform())
    // 只灌缓存；网络自动同步由 AuthenticatedAppShell 在登录成功后触发（可重试）。
    LaunchedEffect(model) {
        model.initialize(refreshFromNetwork = false)
    }

    Column(
        modifier = when {
            expanded -> modifier.padding(vertical = 4.dp)
            state.failure != null -> modifier.padding(top = 4.dp)
            else -> modifier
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
                                onToggleScheduleType = onToggleScheduleType,
                                onPickDate = onPickDate,
                                canPrevious = model.canMoveWeekBy(-1),
                                canNext = model.canMoveWeekBy(1),
                                onPrevious = { model.moveWeekBy(-1) },
                                onNext = { model.moveWeekBy(1) },
                                onOpenWeekPicker = { showWeekPicker = true },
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
                                        visibleDays = visibleDays,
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
                                            visibleDays = visibleDays,
                                            courses = state.coursesForPage(page.teachingWeek, page.startDate),
                                            courseTypesByCode = courseTypesByCode,
                                            colorMode = colorMode,
                                            colorSlots = courseColorSlots,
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
                            span = selectedSpan,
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
                            onToggleScheduleType = onToggleScheduleType,
                            onPickDate = onPickDate,
                            canPrevious = model.canMoveWeekBy(-1),
                            canNext = model.canMoveWeekBy(1),
                            onPrevious = { model.moveWeekBy(-1) },
                            onNext = { model.moveWeekBy(1) },
                            onOpenWeekPicker = { showWeekPicker = true },
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        CourseEmptyState(state.scheduleType, onRefresh)
                    }
                } else {
                    // 紧凑端：摘要 + 星期选择 + 日课表同一滚动体。
                    CourseCompactScrollableContent(
                        visibleDays = visibleDays,
                        state = state,
                        courseTypesByCode = courseTypesByCode,
                        colorMode = colorMode,
                        onToggleScheduleType = onToggleScheduleType,
                        onPickDate = onPickDate,
                        colorSlots = courseColorSlots,
                        model = model,
                        weekScrollAccumulator = weekScrollAccumulator,
                        onOpenWeekPicker = { showWeekPicker = true },
                        onOpen = model::showCourseDetails,
                        onOpenSlotCourses = { overlappingSlotCourseIds = it.map(Course::id) },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    overlappingSlotCourses?.takeIf(List<Course>::isNotEmpty)?.let { slotCourses ->
                        AppleSheet(
                            onDismissRequest = { overlappingSlotCourseIds = null },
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
                                            overlappingSlotCourseIds = null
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
                                span = selectedSpan,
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

    if (showDatePicker) {
        CourseDatePickerDialog(
            selectedDate = state.selectedDate,
            today = schoolNow().date,
            onSelect = { model.selectDate(it); showDatePicker = false },
            onDismiss = { showDatePicker = false },
        )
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

/** 双态切换文案（如「本学期/选课课表」）：当前激活侧加粗高亮，另一侧弱化。 */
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
        confirmLabel = "前往这一周",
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

/** 这一格的课此刻是否正在上：按北京时间的学校时钟判断；合并普通课逐节判断，课间不误标；实验/考试用自身时间。 */
internal fun courseOngoingNow(
    course: Course,
    schoolDate: LocalDate,
    staggered: Boolean,
    now: LocalDateTime,
    slotSpan: Int = 1,
): Boolean {
    // 教务解析沿用旧字段名，true 表示选课课表。
    if (course.isCurrentSemester || schoolDate != now.date) return false
    val minute = now.hour * 60 + now.minute
    if (course.scheduleEventKind != null) {
        if (course.eventDates.let { it.isNotEmpty() && schoolDate.toString() !in it }) return false
        val (start, end) = course.scheduleEventTime?.let(::parseHmRange) ?: return false
        return minute in start until end
    }
    val baseSlot = course.courseLocationIndex / 8
    val day = course.courseLocationIndex % 8
    return (0 until slotSpan.coerceAtLeast(1)).any { offset ->
        val slotCourse = if (offset == 0) course else course.copy(courseLocationIndex = (baseSlot + offset) * 8 + day)
        val (start, end) = slotCourse.classTimeRange(staggered)?.let(::parseHmRange) ?: return@any false
        minute in start until end
    }
}

internal fun selectedOrdinaryCourseSpan(selected: Course, visibleCourses: List<Course>): Int =
    if (selected.scheduleEventKind != null) 1
    else courseSlotSpan(
        visibleCourses.filter { it.scheduleEventKind == null }.groupBy(Course::courseLocationIndex),
        selected.courseLocationIndex,
    )

internal fun badgeContentColor(background: Color): Color {
    val bgLum = background.luminance()
    val whiteContrast = (1.05f) / (bgLum + 0.05f)
    val blackContrast = (bgLum + 0.05f) / 0.05f
    return if (blackContrast >= whiteContrast) Color.Black else Color.White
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
        val gridHeight = if (fontScale >= 1.3f) maxOf(maxHeight, (42.dp + 70.dp * 7) * fontScale)
            else if (fitAllSlots) maxOf(maxHeight, (42.dp + 36.dp * 7) * fontScale + 2.dp)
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
    visibleDays: List<Int>,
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
    val todayTint = colors.primary.copy(alpha = 0.04f)
    ReadableWeekGridViewport(modifier, fitAllSlots) { gridModifier ->
        Column(modifier = gridModifier) {
            val today = schoolNow().date
            Row(Modifier.fillMaxWidth().height(headerHeight)) {
                Box(modifier = Modifier.width(axisWidth).fillMaxHeight())
                visibleDays.forEach { index ->
                    WeekDayHeaderCell(
                        label = dayLabels[index],
                        date = weekStartDate?.plusDays(index),
                        today = today,
                        large = true,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(axisWidth).fillMaxHeight()) {
                    repeat(7) { slot ->
                        Box(
                            modifier = Modifier.width(axisWidth).weight(1f),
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
                    }
                }
                visibleDays.forEach { day ->
                    val cellDate = (weekStartDate ?: schoolNow().date).plusDays(day)
                    val isTodayCol = weekStartDate != null && cellDate == today
                    CourseDayColumn(
                        byLocation = byLocation,
                        day = day,
                        showClocks = showOccurrenceClocks,
                        compact = false,
                        modifier = Modifier.weight(1f).fillMaxHeight().then(if (isTodayCol) Modifier.background(todayTint) else Modifier),
                    ) { placement, cellModifier ->
                        CourseGridBlockCard(
                            schoolDate = cellDate,
                            showTime = showOccurrenceClocks,
                            course = placement.course,
                            slotSpan = placement.ordinarySlotSpan,
                            courseTypesByCode = courseTypesByCode,
                            colorMode = colorMode,
                            colorSlots = colorSlots,
                            selectedCourseId = selectedCourseId,
                            onOpen = onOpen,
                            modifier = cellModifier,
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

private val gridLevelSuffix = Regex("""[（(]([A-Za-z])[）)]\s*([IVXⅠ-Ⅻ]+)$""")

/** 窄列把课程等级作为一个整体排版，末行孤字与前一个汉字一起移下去。 */
@Composable
private fun gridTitle(
    text: String,
    width: Dp,
    size: androidx.compose.ui.unit.TextUnit,
    lines: Int,
    weight: FontWeight = FontWeight.SemiBold,
): String {
    if (lines < 2 || text.length < 4) return text
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(fontSize = size, fontWeight = weight, letterSpacing = 0.sp)
    val pixels = with(LocalDensity.current) { width.roundToPx().coerceAtLeast(1) }
    val constraints = androidx.compose.ui.unit.Constraints(maxWidth = pixels)
    val layout = measurer.measure(text, style, constraints = constraints)
    if (layout.lineCount > 1) {
        val suffix = gridLevelSuffix.find(text)
        if (suffix != null && layout.getLineStart(layout.lineCount - 1) > suffix.range.first) {
            val level = "(${suffix.groupValues[1]})${suffix.groupValues[2]}"
            val base = text.take(suffix.range.first).trimEnd()
            val split = if (base.length == 4 && measurer.measure(base, style).size.width > pixels) {
                base.take(2) + "\n" + base.takeLast(2)
            } else base
            val balanced = "$split\n$level"
            if (measurer.measure(level, style).size.width <= pixels &&
                measurer.measure(balanced, style, constraints = constraints).lineCount <= lines) return balanced
        }
    }
    if (layout.lineCount !in 2..lines) return text
    val last = layout.getLineStart(layout.lineCount - 1)
    if (last != text.lastIndex || text[last - 1] !in '一'..'鿿' ||
        last - layout.getLineStart(layout.lineCount - 2) < 3) return text
    return text.take(last - 1) + "\n" + text.takeLast(2)
}

/** 保留原始星期索引，隐藏周六后周日仍读取第七列。 */
internal fun scheduleGridDays(showSaturday: Boolean, showSunday: Boolean): List<Int> =
    (0..6).filter { it < 5 || (it == 5 && showSaturday) || (it == 6 && showSunday) }

internal fun courseSlotSpan(byLocation: Map<Int, List<Course>>, location: Int): Int {
    val first = byLocation[location]?.singleOrNull() ?: return 1
    if (first.scheduleEventKind != null || first.courseName.isBlank()) return 1
    var span = 1
    while (location / 8 + span < 7) {
        val next = byLocation[location + span * 8]?.singleOrNull() ?: break
        if (next.copy(id = first.id, courseLocationIndex = location) != first) break
        span++
    }
    return span
}

private data class EventGroupKey(
    val id: Int,
    val courseId: String,
    val kind: String,
    val time: String?,
    val name: String,
)

/**
 * 某一星期列内已按视觉规则合并的课表块：
 * - 连续且完全相同的普通课程合并为一块；
 * - 同一考试、物理实验或演示实验在连续节次上的片段合并为一块，避免被节次线切割。
 */
internal data class DayColumnBlock(
    val course: Course,
    val startSlot: Int,
    val endSlot: Int,
    val startOffsetFraction: Float,
    val endFraction: Float,
    val isMergedEvent: Boolean = false,
) {
    fun topPx(slotHeight: Float): Float = (startSlot + startOffsetFraction) * slotHeight
    fun bottomPx(slotHeight: Float): Float = (endSlot + endFraction) * slotHeight
}

internal data class DayBlockPlacement(
    val course: Course,
    val topPx: Float,
    val bottomPx: Float,
    val xFraction: Float,
    val widthFraction: Float,
    val groupCourses: List<Course> = listOf(course),
    val isMergedEvent: Boolean = false,
    val ordinarySlotSpan: Int = 1,
)

internal fun buildDayColumnBlocks(
    byLocation: Map<Int, List<Course>>,
    day: Int,
    showClocks: Boolean,
): List<DayColumnBlock> {
    val ordinaryByLocation = mutableMapOf<Int, MutableList<Course>>()
    val eventsByKey = linkedMapOf<EventGroupKey, MutableList<Pair<Int, Course>>>()
    for (slot in 0..6) {
        val location = slot * 8 + day + 1
        for (course in byLocation[location].orEmpty()) {
            val kind = course.scheduleEventKind
            if (kind == null) {
                ordinaryByLocation.getOrPut(location) { mutableListOf() } += course
            } else {
                val key = EventGroupKey(course.id, course.courseId, kind, course.scheduleEventTime, course.courseName)
                eventsByKey.getOrPut(key) { mutableListOf() } += slot to course
            }
        }
    }
    val blocks = mutableListOf<DayColumnBlock>()
    for ((_, items) in eventsByKey) {
        val sorted = items.sortedBy { it.first }.distinctBy { it.first }
        var runStart = 0
        while (runStart < sorted.size) {
            var runEnd = runStart
            while (runEnd + 1 < sorted.size && sorted[runEnd + 1].first == sorted[runEnd].first + 1) {
                runEnd++
            }
            val firstPair = sorted[runStart]
            val lastPair = sorted[runEnd]
            val startOffset = firstPair.second.eventSlotOffset.coerceIn(0f, 1f)
            val rawEnd = (lastPair.second.eventSlotOffset + lastPair.second.eventSlotHeight).coerceIn(0f, 1f)
            val endFraction = if (firstPair.first == lastPair.first) rawEnd.coerceAtLeast(startOffset) else rawEnd
            blocks += DayColumnBlock(
                course = firstPair.second.copy(eventSlotOffset = 0f, eventSlotHeight = 1f),
                startSlot = firstPair.first,
                endSlot = lastPair.first,
                startOffsetFraction = startOffset,
                endFraction = endFraction,
                isMergedEvent = runEnd > runStart,
            )
            runStart = runEnd + 1
        }
    }
    var slot = 0
    while (slot < 7) {
        val location = slot * 8 + day + 1
        val entries = ordinaryByLocation[location].orEmpty()
        if (entries.isEmpty()) {
            slot++
            continue
        }
        if (entries.size == 1 && !showClocks) {
            val span = courseSlotSpan(ordinaryByLocation, location)
            val course = entries.single()
            blocks += DayColumnBlock(
                course = course,
                startSlot = slot,
                endSlot = slot + span - 1,
                startOffsetFraction = 0f,
                endFraction = 1f,
            )
            slot += span
        } else {
            entries.forEach { course ->
                blocks += DayColumnBlock(
                    course = course,
                    startSlot = slot,
                    endSlot = slot,
                    startOffsetFraction = 0f,
                    endFraction = 1f,
                )
            }
            slot++
        }
    }
    return blocks
}

internal fun assignDayBlockPlacements(
    blocks: List<DayColumnBlock>,
    compact: Boolean,
    slotHeight: Float,
): List<DayBlockPlacement> {
    if (blocks.isEmpty()) return emptyList()
    val epsilon = 0.5f
    fun topOf(b: DayColumnBlock) = b.topPx(slotHeight)
    fun bottomOf(b: DayColumnBlock) = b.bottomPx(slotHeight)
    fun overlaps(a: DayColumnBlock, b: DayColumnBlock): Boolean =
        topOf(a) < bottomOf(b) - epsilon && topOf(b) < bottomOf(a) - epsilon
    fun overlapAmount(a: DayColumnBlock, b: DayColumnBlock): Float =
        (minOf(bottomOf(a), bottomOf(b)) - maxOf(topOf(a), topOf(b))).coerceAtLeast(0f)

    // 先按时间起点排序，同起点时跨度更长、事件优先、周次靠前的排在前。
    val sorted = blocks.sortedWith(
        compareBy<DayColumnBlock>(
            { topOf(it) },
            { -(bottomOf(it) - topOf(it)) },
            { it.course.scheduleEventKind == null },
            { parseCourseWeeks(it.course.courseTime).minOrNull() ?: Int.MAX_VALUE },
            { it.course.courseId },
            { it.course.id },
        ),
    )

    val clusters = mutableListOf<MutableList<DayColumnBlock>>()
    var clusterMaxBottom = Float.NEGATIVE_INFINITY
    for (block in sorted) {
        val top = topOf(block)
        val bottom = bottomOf(block)
        if (clusters.isEmpty() || top >= clusterMaxBottom - epsilon) {
            clusters += mutableListOf(block)
            clusterMaxBottom = bottom
        } else {
            clusters.last() += block
            clusterMaxBottom = maxOf(clusterMaxBottom, bottom)
        }
    }

    val placements = mutableListOf<DayBlockPlacement>()
    for (cluster in clusters) {
        if (cluster.size == 1) {
            val b = cluster.single()
            placements += DayBlockPlacement(
                course = b.course,
                topPx = topOf(b),
                bottomPx = bottomOf(b),
                xFraction = 0f,
                widthFraction = 1f,
                isMergedEvent = b.isMergedEvent,
                ordinarySlotSpan = if (b.course.scheduleEventKind == null) b.endSlot - b.startSlot + 1 else 1,
            )
            continue
        }
        val firstSlot = cluster.first().startSlot
        val sameSingleSlot = cluster.all { it.startSlot == firstSlot && it.endSlot == firstSlot }
        val allFullSlot = cluster.all { it.startOffsetFraction == 0f && it.endFraction == 1f }
        if (compact && sameSingleSlot && allFullSlot) {
            val cellTop = firstSlot * slotHeight
            val cellBottom = cellTop + slotHeight
            val ordered = cluster.sortedWith(
                compareBy<DayColumnBlock>(
                    { it.course.scheduleEventKind == null },
                    { parseCourseWeeks(it.course.courseTime).minOrNull() ?: Int.MAX_VALUE },
                    { it.course.courseId },
                    { it.course.id },
                ),
            )
            if (ordered.size == 2) {
                // 同槽两门课在手机端保持上下等分，避免单列过窄。
                val mid = (cellTop + cellBottom) / 2f
                placements += DayBlockPlacement(ordered[0].course, cellTop, mid, 0f, 1f)
                placements += DayBlockPlacement(ordered[1].course, mid, cellBottom, 0f, 1f)
            } else {
                val primary = ordered.first()
                placements += DayBlockPlacement(
                    course = primary.course,
                    topPx = cellTop,
                    bottomPx = cellBottom,
                    xFraction = 0f,
                    widthFraction = 1f,
                    groupCourses = ordered.map(DayColumnBlock::course).distinctBy(Course::id),
                )
            }
            continue
        }

        // 涉及跨节合并事件的重叠集群：桌面端不限列数并排，手机端最多 2 列并把多余条目收拢进「+N」。
        val lanes = mutableListOf<MutableList<DayColumnBlock>>()
        val overflowByBlock = mutableMapOf<DayColumnBlock, MutableList<Course>>()
        val laneLimit = if (compact) 2 else Int.MAX_VALUE
        for (block in cluster) {
            val targetLane = lanes.firstOrNull { lane -> lane.none { overlaps(it, block) } }
            when {
                targetLane != null -> targetLane += block
                lanes.size < laneLimit -> lanes += mutableListOf(block)
                else -> {
                    val host = lanes.flatten()
                        .filter { overlaps(it, block) }
                        .maxWithOrNull(
                            compareBy<DayColumnBlock>(
                                { overlapAmount(it, block) },
                                { it.course.scheduleEventKind != null },
                            ),
                        ) ?: lanes.first().first()
                    overflowByBlock.getOrPut(host) { mutableListOf() } += block.course
                }
            }
        }
        val laneCount = lanes.size.coerceAtLeast(1)
        lanes.forEachIndexed { laneIndex, lane ->
            lane.forEach { block ->
                val group = (listOf(block.course) + overflowByBlock[block].orEmpty()).distinctBy(Course::id)
                placements += DayBlockPlacement(
                    course = block.course,
                    topPx = topOf(block),
                    bottomPx = bottomOf(block),
                    xFraction = laneIndex.toFloat() / laneCount,
                    widthFraction = 1f / laneCount,
                    groupCourses = group,
                    isMergedEvent = block.isMergedEvent,
                    ordinarySlotSpan = if (block.course.scheduleEventKind == null) block.endSlot - block.startSlot + 1 else 1,
                )
            }
        }
    }
    return placements
}

@Composable
private fun CourseDayColumn(
    byLocation: Map<Int, List<Course>>,
    day: Int,
    showClocks: Boolean,
    compact: Boolean,
    modifier: Modifier,
    blockContent: @Composable (DayBlockPlacement, Modifier) -> Unit,
) {
    val line = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val blocks = remember(byLocation, day, showClocks) {
        buildDayColumnBlocks(byLocation, day, showClocks)
    }
    BoxWithConstraints(
        modifier = modifier.drawWithCache {
            val slotH = size.height / 7f
            val strokePx = 0.5.dp.toPx()
            val dash = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))
            onDrawBehind {
                for (slot in 1..6) {
                    val y = slotH * slot
                    drawLine(line, Offset(0f, y), Offset(size.width, y), strokePx, pathEffect = dash)
                }
            }
        },
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val placements = remember(blocks, compact, heightPx) {
            assignDayBlockPlacements(blocks, compact, heightPx / 7f)
        }
        placements.forEach { placement ->
            val xStart = (widthPx * placement.xFraction).roundToInt()
            val xEnd = (widthPx * (placement.xFraction + placement.widthFraction)).roundToInt()
            val yStart = placement.topPx.roundToInt()
            val yEnd = placement.bottomPx.roundToInt()
            val blockWidth = with(density) { (xEnd - xStart).coerceAtLeast(0).toDp() }
            val blockHeight = with(density) { (yEnd - yStart).coerceAtLeast(0).toDp() }
            blockContent(
                placement,
                Modifier
                    .offset { IntOffset(xStart, yStart) }
                    .size(width = blockWidth, height = blockHeight),
            )
        }
    }
}

@Composable
private fun CourseGridBlockCard(
    schoolDate: LocalDate,
    showTime: Boolean,
    course: Course,
    slotSpan: Int = 1,
    courseTypesByCode: Map<String, CourseType>?,
    colorMode: CourseColorMode,
    colorSlots: Map<String, Int>,
    selectedCourseId: Int?,
    onOpen: (Int) -> Unit,
    modifier: Modifier,
) {
    val staggered = LocalStaggeredClassTimes.current
    val schoolClock = schoolNow()
    val colors = resolvedCourseColors(course, courseTypesByCode, colorMode, colorSlots)
    val isSelected = course.id == selectedCourseId
    val ongoing = courseOngoingNow(course, schoolDate, staggered, schoolClock, slotSpan)
    val staggeredStart = course.staggeredStart(staggered, slotSpan, schoolDate)
    val place = displayShortCoursePlace(course.coursePlace)
    val teacher = course.courseTeacher.trim()
        .takeIf { it.isNotBlank() && course.scheduleEventKind != "exam" }
        .orEmpty()
    BoxWithConstraints(modifier) {
        val footer = if (staggeredStart == null) 0.dp else maxOf(10.dp, with(LocalDensity.current) { 10.sp.toDp() }) + 4.dp
        val effectiveHeight = maxHeight - footer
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
        val roomyForOngoing = effectiveHeight >= 52.dp
        val titleMaxLines = when {
            showTime -> 1
            effectiveHeight >= 110.dp && showTeacher && showLocation -> 4
            showTeacher && showLocation -> if (effectiveHeight >= 74.dp) 2 else 1
            effectiveHeight >= 96.dp -> 4
            else -> 2
        }
        val title = gridTitle(displayScheduleCourseName(course.courseName), maxWidth - 10.5.dp, titleSize, titleMaxLines)
        Surface(
            onClick = { onOpen(course.id) },
            modifier = Modifier.fillMaxSize().padding(CourseBlockGapInset),
            color = colors.container,
            shape = MaterialTheme.shapes.medium,
            border = androidx.compose.foundation.BorderStroke(
                width = when {
                    isSelected -> 2.dp
                    ongoing -> 1.5.dp
                    else -> 0.5.dp
                },
                color = when {
                    isSelected -> MaterialTheme.colorScheme.primary
                    ongoing -> colors.accent
                    else -> colors.accent.copy(alpha = 0.20f)
                },
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .padding(bottom = footer),
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = titleSize,
                        letterSpacing = 0.sp,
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
                    color = colors.onContainer.accessibleAlpha(0.92f),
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
                    color = colors.onContainer,
                )
                if (ongoing && roomyForOngoing) Text(
                    "进行中",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = badgeSize,
                        lineHeight = badgeLineHeight,
                    ),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    color = colors.onContainer,
                )
            }
            if (staggeredStart != null) {
                StaggeredTimeMarker(
                    staggeredStart, colors.onContainer, showClockText = !showTime,
                    modifier = Modifier.fillMaxSize().padding(4.dp),
                )
            }
        }
    }
}

/** 合并控制栏周次条的固定高度：44.dp。 */
internal val CourseControlBarHeight = 44.dp

/** 宽屏和横屏侧栏快捷操作按钮的最小高度。 */
internal val CourseControlActionHeight = 38.dp

/** 手机课表的三组操作共用一行，宽屏仍显示周日期区间。 */
@Composable
private fun CourseControlBar(
    state: CourseScheduleUiState,
    onToggleScheduleType: () -> Unit,
    onPickDate: () -> Unit,
    canPrevious: Boolean,
    canNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenWeekPicker: () -> Unit,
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
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 520.dp || LocalDensity.current.fontScale >= 1.3f) {
                CompactCourseControls(
                    scheduleType = state.scheduleType,
                    isOverview = state.selectedWeek == 0 && !state.isNonTeachingWeek,
                    weekLabel = weekLabel,
                    weekRange = weekRange,
                    onCurrentWeek = onCurrentWeek,
                    canPrevious = canPrevious,
                    canNext = canNext,
                    onToggleScheduleType = onToggleScheduleType,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    onOpenWeekPicker = onOpenWeekPicker,
                    onPickDate = onPickDate,
                )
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
                    )
                    SummaryAction(scheduleTypeLabel, scheduleTypeDescription, onToggleScheduleType)
                    SummaryAction("前往日期", "前往日期", onPickDate)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CourseControlActionRow(
    scheduleType: CourseScheduleType,
    onToggleScheduleType: () -> Unit,
    onPickDate: () -> Unit,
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
    val largeFont = LocalDensity.current.fontScale >= 1.3f
    if (!largeFont) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SummaryAction(scheduleTypeLabel, scheduleTypeDescription, onToggleScheduleType, Modifier.weight(1.3f))
            SummaryAction("前往日期", "前往日期", onPickDate, Modifier.weight(1f))
        }
    } else {
        FlowRow(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            SummaryAction(scheduleTypeLabel, scheduleTypeDescription, onToggleScheduleType)
            SummaryAction("前往日期", "前往日期", onPickDate)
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
                style = if (large) MaterialTheme.typography.labelLarge
                else MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp),
                fontWeight = FontWeight.SemiBold,
                autoSize = if (large) null else TextAutoSize.StepBased(8.sp, 12.sp, 0.5.sp),
                maxLines = 1,
                color = if (isToday) colors.onSecondaryContainer else colors.onSurface,
            )
            date?.let {
                Text(
                    it.displayMonthDay(),
                    style = if (large) MaterialTheme.typography.labelSmall
                    else MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 13.sp),
                    color = if (isToday) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun CourseCompactScrollableContent(
    visibleDays: List<Int>,
    state: CourseScheduleUiState,
    courseTypesByCode: Map<String, CourseType>?,
    colorMode: CourseColorMode,
    onToggleScheduleType: () -> Unit,
    onPickDate: () -> Unit,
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
            Row(
                Modifier.fillMaxSize().padding(top = if (state.failure == null) 4.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                LandscapeCourseControls(
                    state = state,
                    courseTypesByCode = courseTypesByCode,
                    colorMode = colorMode,
                    onToggleScheduleType = onToggleScheduleType,
                    onPickDate = onPickDate,
                    model = model,
                    onOpenWeekPicker = onOpenWeekPicker,
                    modifier = Modifier.width(landscapeControlsWidth).fillMaxHeight().padding(start = 16.dp),
                )
                val tableModifier = Modifier.weight(1f).fillMaxHeight()
                if (state.dateOutsideTeachingWeeks && state.selectedNonTeachingWeekStart == null) {
                    NonTeachingDateState(state.selectedDate, tableModifier)
                } else {
                    CompactWeekPager(
                        visibleDays = visibleDays,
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
            ) {
                CourseControlBar(
                    state = state,
                    onToggleScheduleType = onToggleScheduleType,
                    onPickDate = onPickDate,
                    canPrevious = model.canMoveWeekBy(-1),
                    canNext = model.canMoveWeekBy(1),
                    onPrevious = { model.moveWeekBy(-1) },
                    onNext = { model.moveWeekBy(1) },
                    onOpenWeekPicker = onOpenWeekPicker,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                if (state.dateOutsideTeachingWeeks && state.selectedNonTeachingWeekStart == null) {
                    NonTeachingDateState(state.selectedDate, if (shortViewport) Modifier.fillMaxWidth().height(gridHeight) else Modifier.weight(1f).fillMaxWidth())
                } else {
                    CompactWeekPager(
                        visibleDays = visibleDays,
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
    onPickDate: () -> Unit,
    model: CourseScheduleScreenModel,
    onOpenWeekPicker: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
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
            state.compactSummarySubtitle(includeToday = false)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        CourseControlActionRow(
            scheduleType = state.scheduleType,
            onToggleScheduleType = onToggleScheduleType,
            onPickDate = onPickDate,
            modifier = Modifier.fillMaxWidth(),
        )
        if (colorMode == CourseColorMode.BY_CATEGORY) {
            CourseTypeLegend(
                mappingLoaded = courseTypesByCode != null,
                modifier = Modifier.fillMaxWidth(),
                separateEvents = true,
            )
        }
        Text("左右滑动切换周数",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ExpandedWeekPager(
    visibleDays: List<Int>,
    state: CourseScheduleUiState,
    courseTypesByCode: Map<String, CourseType>?,
    colorMode: CourseColorMode,
    colorSlots: Map<String, Int>,
    model: CourseScheduleScreenModel,
    modifier: Modifier,
) {
    val pages = remember(
        state.academicWeeks,
        state.selectedNonTeachingWeekStart,
        state.selectedWeek,
        state.currentWeek,
        state.currentWeekOnly,
    ) {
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
                visibleDays = visibleDays,
                courses = state.coursesForPage(null, weekPage.startDate),
                courseTypesByCode = courseTypesByCode,
                colorMode = colorMode,
                colorSlots = colorSlots,
                weekStartDate = weekPage.startDate,
                selectedCourseId = state.selectedCourseId,
                onOpen = model::showCourseDetails,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            WeekGrid(
                visibleDays = visibleDays,
                courses = state.coursesForPage(weekPage.teachingWeek ?: 0, weekPage.startDate),
                courseTypesByCode = courseTypesByCode,
                colorMode = colorMode,
                colorSlots = colorSlots,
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
    visibleDays: List<Int>,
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
    val pages = remember(
        state.academicWeeks,
        state.selectedNonTeachingWeekStart,
        state.selectedWeek,
        state.currentWeek,
        state.currentWeekOnly,
    ) {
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
                    visibleDays = visibleDays,
                    courses = state.coursesForPage(null, weekPage.startDate),
                    courseTypesByCode = courseTypesByCode,
                    colorMode = colorMode,
                    colorSlots = colorSlots,
                    weekStartDate = weekPage.startDate,
                    selectedCourseId = state.selectedCourseId,
                    onOpen = model::showCourseDetails,
                    modifier = Modifier.fillMaxSize(),
                    fitAllSlots = fitAllSlots,
                )
            } else {
                CompactWeekGrid(
                    visibleDays = visibleDays,
                    isOverview = weekPage.isOverview,
                    courses = state.coursesForPage(weekPage.teachingWeek ?: 0, weekPage.startDate),
                    courseTypesByCode = courseTypesByCode,
                    colorMode = colorMode,
                    colorSlots = colorSlots,
                    weekStartDate = weekPage.startDate
                        ?: weekPage.teachingWeek?.let { state.weekDate(it)?.startDate },
                    onOpen = onOpen,
                    onOpenSlotCourses = onOpenSlotCourses,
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
    visibleDays: List<Int>,
    isOverview: Boolean,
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
    val headerHeight = (if (isOverview) 24.dp else 36.dp) * fontScale
    val colors = MaterialTheme.colorScheme
    val todayTint = colors.primary.copy(alpha = 0.04f)
    val axisWidth = 31.dp * fontScale.coerceAtMost(1.35f)
    ReadableWeekGridViewport(modifier, fitAllSlots) { gridModifier ->
        Column(modifier = gridModifier) {
            val today = schoolNow().date
            Row(Modifier.fillMaxWidth().height(headerHeight)) {
                Box(Modifier.width(axisWidth).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Text(
                        "节次",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 14.sp),
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceVariant,
                        autoSize = TextAutoSize.StepBased(8.sp, 10.sp, 0.5.sp),
                        maxLines = 1,
                    )
                }
                for (day in visibleDays) {
                    WeekDayHeaderCell(
                        label = dayLabels[day],
                        date = weekStartDate?.plusDays(day),
                        today = today,
                        large = false,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(axisWidth).fillMaxHeight()) {
                    repeat(7) { slot ->
                        Box(
                            modifier = Modifier.width(axisWidth).weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            val label = if (showOccurrenceClocks) (slot + 1).toString()
                            else displaySchoolClockText(compactSlotLabels[slot], weekStartDate ?: today, markerSeparator = "\n")
                            Text(
                                buildAnnotatedString {
                                    append(label)
                                    addStyle(
                                        SpanStyle(color = colors.onSurface, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                        0, 1,
                                    )
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 8.5.sp, lineHeight = 11.sp, letterSpacing = 0.sp,
                                ),
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                // 序号 + 开始时间 + 结束时间，换时区后可能多一行“前日/次日”。
                                maxLines = 4,
                            )
                        }
                    }
                }
                visibleDays.forEach { day ->
                    val cellDate = (weekStartDate ?: schoolNow().date).plusDays(day)
                    val isTodayCol = weekStartDate != null && cellDate == today
                    CourseDayColumn(
                        byLocation = byLocation,
                        day = day,
                        showClocks = showOccurrenceClocks,
                        compact = true,
                        modifier = Modifier.weight(1f).fillMaxHeight().then(if (isTodayCol) Modifier.background(todayTint) else Modifier),
                    ) { placement, cellModifier ->
                        val extraCount = (placement.groupCourses.size - 1).coerceAtLeast(0)
                        CompactCourseCard(
                            showTime = showOccurrenceClocks,
                            schoolDate = cellDate,
                            course = placement.course,
                            slotSpan = placement.ordinarySlotSpan,
                            courseTypesByCode = courseTypesByCode,
                            colorMode = colorMode,
                            colorSlots = colorSlots,
                            extraCount = extraCount,
                            onClick = {
                                if (extraCount > 0) onOpenSlotCourses(placement.groupCourses)
                                else onOpen(placement.course.id)
                            },
                            modifier = cellModifier,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactCourseCard(
    showTime: Boolean,
    schoolDate: LocalDate,
    course: Course,
    slotSpan: Int = 1,
    courseTypesByCode: Map<String, CourseType>?,
    colorMode: CourseColorMode,
    colorSlots: Map<String, Int>,
    extraCount: Int,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = resolvedCourseColors(course, courseTypesByCode, colorMode, colorSlots)
    val staggered = LocalStaggeredClassTimes.current
    val ongoing = courseOngoingNow(course, schoolDate, staggered, schoolNow(), slotSpan)
    val staggeredStart = course.staggeredStart(staggered, slotSpan, schoolDate)
    val name = displayScheduleCourseName(course.courseName)
    val teacher = course.courseTeacher.trim()
        .takeIf { it.isNotBlank() && course.scheduleEventKind != "exam" }
        .orEmpty()
    val shortPlace = displayShortCoursePlace(course.coursePlace)
    val eventType = when (course.scheduleEventKind) {
        "exam" -> "考试"
        "physicslab", "phydemo" -> "实验"
        else -> null
    }
    val eventLabel = course.scheduleEventTypeLabel?.takeIf { name.endsWith("（$it）") } ?: eventType
    val titleStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 10.sp, lineHeight = 11.5.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold,
    )
    val normalMetaStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 9.sp, lineHeight = 10.5.sp, letterSpacing = 0.sp,
    )
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val fontScale = density.fontScale.coerceAtLeast(1f)
        val footer = if (staggeredStart == null) 0.dp else maxOf(10.dp, with(density) { 10.sp.toDp() }) + 4.dp
        val normalizedHeight = (maxHeight - footer) / fontScale
        val showPlace = shortPlace.isNotBlank() && normalizedHeight >= 32.dp && !showTime
        val showTeacher = teacher.isNotBlank() && normalizedHeight >= 46.dp && !showTime
        val showOngoingLabel = ongoing && normalizedHeight >= 34.dp && !showTime
        val extraBottomLines = (if (showPlace) 1 else 0) + (if (showTeacher) 1 else 0) + (if (showOngoingLabel) 1 else 0)
        val titleMaxLines = when {
            normalizedHeight < 26.dp -> 1
            showTime -> 1
            normalizedHeight >= 90.dp && extraBottomLines <= 2 -> 4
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
        val inset = if (maxWidth < 44.dp) 3.dp else 4.dp
        val textWidth = maxWidth - (CourseBlockGapInset + inset) * 2
        val clock = if (showTime) course.displayStartTime(staggered, schoolDate) else null
        val metaLines = extraBottomLines + (clock?.lines()?.size ?: 0)
        val titleHeight = with(density) { titleStyle.lineHeight.toDp() } * titleMaxLines
        val lineHeight = with(density) { normalMetaStyle.lineHeight.toDp() }
        val gap = ExpressiveSpacing.connection
        val room = maxHeight - footer - CourseBlockGapInset * 2 - titleHeight - (lineHeight + gap) * metaLines
        // 仅在短卡接近显示阈值时收紧行距，避免末行「进行中」被截掉。
        val metaStyle = if (room < 0.dp) normalMetaStyle.copy(lineHeight = 9.sp) else normalMetaStyle
        val rowGap = when {
            room < 0.dp -> 0.dp
            room < 8.dp -> 1.dp
            else -> gap
        }
        // 事件类型优先放在末行。短卡或并排窄卡保留短前缀，不挤占原有的课名与地点行数。
        val status = eventLabel?.takeIf {
            !showTime && room >= lineHeight + gap + 6.dp &&
                textWidth >= with(density) { metaStyle.fontSize.toDp() } * it.length
        }
        val displayTitle = when {
            status != null -> name.removeSuffix("（$status）")
            eventType != null && !name.startsWith(eventType.first()) -> "[${eventType.first()}]$name"
            else -> name
        }
        val title = gridTitle(displayTitle, textWidth, titleStyle.fontSize, titleMaxLines, FontWeight.Bold)
        Surface(
            onClick = onClick,
            modifier = Modifier.fillMaxSize().padding(CourseBlockGapInset).semantics {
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
            shape = MaterialTheme.shapes.medium,
            border = androidx.compose.foundation.BorderStroke(
                width = if (ongoing) 1.5.dp else 0.5.dp,
                color = if (ongoing) colors.accent else colors.accent.copy(alpha = 0.20f),
            ),
        ) {
            Box(Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier.fillMaxSize()
                        .padding(horizontal = inset)
                        .padding(top = if (room < 8.dp) 2.dp else 4.dp, bottom = footer),
                    verticalArrangement = Arrangement.spacedBy(rowGap),
                    horizontalAlignment = Alignment.Start,
                ) {
                    Text(
                        title,
                        style = titleStyle,
                        maxLines = titleMaxLines,
                        overflow = TextOverflow.Ellipsis,
                        color = colors.onContainer,
                    )
                    if (clock != null) {
                        Text(clock, style = metaStyle, maxLines = 2, color = colors.onContainer)
                    }
                    if (showPlace) {
                        Text(
                            shortPlace,
                            style = metaStyle,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = colors.onContainer,
                        )
                    }
                    if (showTeacher) {
                        val muted = colors.onContainer.accessibleAlpha(0.82f)
                        Text(
                            teacher,
                            style = metaStyle,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (contrastRatio(muted.compositeOver(colors.container), colors.container) >= 4.5)
                                muted else colors.onContainer,
                        )
                    }
                    if (status != null) {
                        Text(status, style = metaStyle, fontWeight = FontWeight.Medium, maxLines = 1, color = colors.onContainer)
                    }
                    if (showOngoingLabel) {
                        Text("进行中", style = metaStyle, fontWeight = FontWeight.Bold, maxLines = 1, color = colors.onContainer)
                    }
                }
                if (staggeredStart != null) {
                    StaggeredTimeMarker(
                        staggeredStart, colors.onContainer, showClockText = !showTime && extraCount == 0,
                        modifier = Modifier.fillMaxSize().padding(start = inset, end = inset, bottom = 3.dp),
                    )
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
                            color = badgeContentColor(colors.accent),
                            maxLines = 1,
                        )
                    }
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
                color = colors.onContainer.accessibleAlpha(0.92f),
            )
        }
    }
}

@Composable
private fun CourseDetailPanel(course: Course?, span: Int, modifier: Modifier, weekStartDate: LocalDate?) {
    ExpressiveDetailPane(modifier) {
        if (course == null) {
            ExpressiveEmptyStateCard("选择一门课程", "查看上课时间、地点和周次。", DetailPaneIcon.COURSE)
        } else {
            ExpressiveDetailScroll(Modifier.fillMaxSize()) {
                CourseDetailContent(
                    course = course,
                    span = span,
                    schoolDate = course.dateInWeek(weekStartDate),
                    staggeredClassTimes = LocalStaggeredClassTimes.current,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
internal fun CourseDetailContent(course: Course, staggeredClassTimes: Boolean, modifier: Modifier, schoolDate: LocalDate = schoolNow().date, span: Int = 1) {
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
            val times = (0 until span).joinToString("\n") { offset ->
                val entry = course.copy(courseLocationIndex = course.courseLocationIndex + offset * 8)
                val slotName = slotLabels.getOrNull(slot + offset)?.substringBefore('\n') ?: "未知"
                val time = entry.displayClassTime(staggeredClassTimes, schoolDate).orEmpty()
                val note = if (entry.isStaggered(staggeredClassTimes)) "（错峰）" else ""
                "$slotName $time$note".trimEnd()
            }
            CourseDetailLine("时间", "${dayLabels.getOrElse(day) { "未知" }} · $times")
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
