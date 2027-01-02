package team.bjtuss.bjtuselfservice.shared.feature.home

import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.common.expressivePress
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import team.bjtuss.bjtuselfservice.shared.domain.home.AgendaWeekMarks
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveShapeMark
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveStatusIndicator
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardRow
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetShapeFamily
import team.bjtuss.bjtuselfservice.shared.feature.theme.PendingBadgeColors
import team.bjtuss.bjtuselfservice.shared.feature.theme.SemanticRole
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.heroCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.pendingBadgeColors
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberSemanticTone
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberContentMotion
import team.bjtuss.bjtuselfservice.shared.domain.time.chineseLabel
import team.bjtuss.bjtuselfservice.shared.domain.time.deadlineDisplay
import team.bjtuss.bjtuselfservice.shared.domain.time.formatHomeDeadline
import team.bjtuss.bjtuselfservice.shared.domain.time.formatSchoolDeadline
import team.bjtuss.bjtuselfservice.shared.feature.shell.bottomSystemBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance

import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetScrollContentPadding
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollLazyColumn
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.course.displayScheduleCourseName
import team.bjtuss.bjtuselfservice.shared.domain.course.displayTitleWithTeacher
import team.bjtuss.bjtuselfservice.shared.domain.course.classTimeRange
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseDetailContent
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import team.bjtuss.bjtuselfservice.shared.domain.homework.parseSchoolLocalDateTime
import team.bjtuss.bjtuselfservice.shared.domain.home.phyVlabEventHasInstant
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.domain.time.displaySchoolClockText
import team.bjtuss.bjtuselfservice.shared.domain.time.displayTimeZone
import team.bjtuss.bjtuselfservice.shared.domain.time.schoolEpochSeconds
import kotlinx.coroutines.flow.collect
import kotlin.time.Instant
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusFailure
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryReminder
import team.bjtuss.bjtuselfservice.shared.feature.mailbox.MailboxUnreadSummary
import team.bjtuss.bjtuselfservice.shared.domain.change.DataChangeKind
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.OccupancyWeekDate
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.AcademicWeekSlot
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.academicWeekSlots
import team.bjtuss.bjtuselfservice.shared.domain.exam.ExamSchedule
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeAgenda
import team.bjtuss.bjtuselfservice.shared.domain.home.agendaWeekMarks
import team.bjtuss.bjtuselfservice.shared.feature.theme.monetSemanticColors
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AggregatedAssignment
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentSource
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentSourceBadge
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeAgendaDay
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeBookReturn
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeChangeDomain
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeChangeRecord
import team.bjtuss.bjtuselfservice.shared.domain.home.isFavorableChange
import team.bjtuss.bjtuselfservice.shared.domain.home.matchExamChange
import team.bjtuss.bjtuselfservice.shared.domain.home.matchHomeworkChange
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeStatus
import team.bjtuss.bjtuselfservice.shared.domain.home.buildHomeAgenda
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.domain.homework.stableKey
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabEvent
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabEventKind
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseWeekScrollAccumulator
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseWeekScrollDirection
import team.bjtuss.bjtuselfservice.shared.feature.course.courseWeekScrollNavigation
import team.bjtuss.bjtuselfservice.shared.domain.home.HOME_MAX_TEACHING_WEEK
import team.bjtuss.bjtuselfservice.shared.domain.home.resolveHomeAgendaWeekStart
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.HomeAnnouncementBar
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataAnnouncement
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataAnnouncementSheet
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.activePublicDataAnnouncements
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.stableReadKey
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetBodyScroll
import team.bjtuss.bjtuselfservice.shared.feature.common.expressiveClick

@Composable
fun HomeWorkspace(
    model: HomeScreenModel,
    platform: PlatformInfo,
    expanded: Boolean,
    mailboxUnread: MailboxUnreadSummary? = null,
    /** 图书馆当前借阅提醒；null 表示尚未同步或未登录，不显示卡片。 */
    libraryReminder: LibraryReminder? = null,
    onOpenLibrary: () -> Unit = {},
    homework: List<Homework>,
    exams: List<ExamSchedule>,
    phyVlabEvents: List<PhyVlabEvent> = emptyList(),
    currentWeek: Int,
    academicWeeks: List<OccupancyWeekDate> = emptyList(),
    /** 是否有带日期的校历可供展示，包含已读出的本学期校历缓存。 */
    isWeekResolved: Boolean = true,
    now: LocalDateTime,
    timeZone: TimeZone,
    isAgendaLoading: Boolean,
    onOpenMailbox: () -> Unit,
    onOpenHomework: () -> Unit,
    onOpenHomeworkDetail: (Homework) -> Unit = {},
    onOpenExams: (ExamSchedule) -> Unit,
    onOpenPhyVlab: (PhyVlabEvent) -> Unit = {},
    changes: List<HomeChangeRecord>,
    onClearAllChanges: () -> Unit,
    onClearChangeDomain: (HomeChangeDomain) -> Unit,
    onOpenChangeDomain: (HomeChangeDomain) -> Unit,
    // 首次同步的登录门禁由账号任务负责；保留此参数兼容既有页面装配。
    holdNetwork: Boolean = false,
    todayRequest: Int = 0,
    onTodaySelectedChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    /** 未经作业页筛选的来源数据，仅用于把截止提醒关联到本地完成标记。 */
    reminderAssignments: List<team.bjtuss.bjtuselfservice.shared.feature.assignment.AggregatedAssignment> = emptyList(),
    nowInstant: Instant = now.toInstant(timeZone),
    /** 本机手动作业，进入 48 小时截止提醒与周日程；点按进入该作业的手动作业详情。 */
    manualAssignments: List<ManualAssignment> = emptyList(),
    onOpenManual: (ManualAssignment) -> Unit = {},
    hasCachedAgenda: Boolean = false,
    animateAgendaChanges: Boolean = true,
    hasCourseSchedule: Boolean = true,
    /** 关闭后只显示事实主行；小花保留动效与点按彩蛋，但不切台词。 */
    flowerQuotesEnabled: Boolean = true,
    /** 当前优先级最高的活动（可选）；卡片作为普通列表项插入，不遮小花、课表或作业。 */
    publicDataActivity: team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataActivity? = null,
    publicDataActivityThemeApplied: Boolean = true,
    onDismissPublicDataActivityTheme: (String) -> Unit = {},
    onRestorePublicDataActivityTheme: (String) -> Unit = {},
    /** 公开数据源公告与已读状态；仅在存在未读活跃公告时在主锚点正上方展示单行紧凑公告条。 */
    publicDataAnnouncements: List<PublicDataAnnouncement> = emptyList(),
    readAnnouncementIds: Set<String> = emptySet(),
    onMarkAnnouncementRead: (String) -> Unit = {},
    onMarkAnnouncementsRead: (Collection<String>) -> Unit = {},
    onOpenExternalUrl: ((String) -> Unit)? = null,
    onOpenBookReturn: () -> Unit = onOpenLibrary,
) {
    val state by model.state.collectAsState()
    val pageListState = rememberLazyListState()
    LaunchedEffect(todayRequest) {
        if (todayRequest > 0) pageListState.scrollToItem(0)
    }
    var selectedChangeDomain by remember { mutableStateOf<HomeChangeDomain?>(null) }
    var selectedChangeCourse by remember { mutableStateOf<Course?>(null) }
    var selectedAgendaCourse by remember { mutableStateOf<HomeCourseOccurrence?>(null) }
    var selectedAnnouncementKey by remember { mutableStateOf<String?>(null) }
    val activeAnnouncements = remember(publicDataAnnouncements, nowInstant) {
        activePublicDataAnnouncements(publicDataAnnouncements, nowInstant)
    }
    val unreadAnnouncements = remember(activeAnnouncements, readAnnouncementIds) {
        activeAnnouncements.filter { it.stableReadKey() !in readAnnouncementIds }
    }
    val homeSchedule = LocalHomeSchedule.current
    selectedAnnouncementKey?.let { key ->
        if (activeAnnouncements.isNotEmpty()) {
            PublicDataAnnouncementSheet(
                announcements = activeAnnouncements,
                initialAnnouncementKey = key,
                readIds = readAnnouncementIds,
                expanded = expanded,
                nowInstant = nowInstant,
                timeZone = timeZone,
                onMarkRead = onMarkAnnouncementRead,
                onMarkAllRead = onMarkAnnouncementsRead,
                onOpenExternalUrl = onOpenExternalUrl,
                onDismiss = { selectedAnnouncementKey = null },
            )
        } else {
            selectedAnnouncementKey = null
        }
    }
    selectedChangeDomain?.let { domain ->
        HomeChangeDialog(
            domain = domain,
            changes = changes.filter { it.domain == domain },
            onDismiss = { selectedChangeDomain = null },
            onMarkRead = {
                selectedChangeDomain = null
                onClearChangeDomain(domain)
            },
            onOpenRecord = { record ->
                selectedChangeDomain = null
                openHomeChangeRecord(
                    record = record,
                    homework = homework,
                    exams = exams,
                    phyVlabEvents = phyVlabEvents,
                    courses = homeSchedule.courses + homeSchedule.supplementalCourses,
                    onOpenHomeworkDetail = onOpenHomeworkDetail,
                    onOpenExams = onOpenExams,
                    onOpenPhyVlab = onOpenPhyVlab,
                    onOpenCourse = { selectedChangeCourse = it },
                    onOpenChangeDomain = onOpenChangeDomain,
                )
            },
        )
    }
    selectedChangeCourse?.let { course ->
        AppleSheet(onDismissRequest = { selectedChangeCourse = null }, title = "课程详情") {
            val detailScroll = rememberScrollState()
            CourseDetailContent(
                course,
                homeSchedule.staggeredClassTimes,
                Modifier.fillMaxWidth().sheetBodyScroll(detailScroll)
                    .padding(horizontal = 24.dp, vertical = 8.dp).padding(bottom = 20.dp),
            )
        }
    }
    selectedAgendaCourse?.let { occurrence ->
        AppleSheet(onDismissRequest = { selectedAgendaCourse = null }, title = "课程详情") {
            val detailScroll = rememberScrollState()
            CourseDetailContent(
                occurrence.course,
                homeSchedule.staggeredClassTimes,
                Modifier.fillMaxWidth().sheetBodyScroll(detailScroll)
                    .padding(horizontal = 24.dp, vertical = 8.dp).padding(bottom = 20.dp),
                schoolDate = occurrence.schoolDate,
            )
        }
    }

    // 日期/钟面展示保留分钟精度；截止比较另带原始时刻。
    // 夏令时回拨时两次同名分钟不能共用提醒结果，remember 也必须包含 nowInstant。
    val agendaNow = remember(now.date, now.hour, now.minute) {
        LocalDateTime(now.date, LocalTime(now.hour, now.minute))
    }
    val activeManual = remember(manualAssignments) { manualAssignments.filterNot { it.deleted } }
    val bookReturns = remember(libraryReminder) { libraryReminder?.homeBookReturns().orEmpty() }
    val reminderAgenda = remember(homework, exams, phyVlabEvents, agendaNow, timeZone, nowInstant, activeManual, bookReturns) {
        buildHomeAgenda(homework, exams, agendaNow.date, agendaNow, timeZone, phyVlabEvents, nowInstant = nowInstant,
            manualAssignments = activeManual, bookReturns = bookReturns)
    }
    val reminders = rememberHomeAssignmentReminders(reminderAgenda, reminderAssignments)
    val homeYear = nowInstant.toLocalDateTime(SchoolTimeZone).year
    val dueSoonItems = remember(reminders, homeYear, reminderAssignments) {
        dueSoonSummaryItems(
            homework = reminders.dueSoonHomework,
            events = reminders.dueSoonEvents,
            currentYear = homeYear,
            manual = reminders.dueSoonManual,
            books = reminders.dueSoonBooks,
            assignments = reminderAssignments,
        )
    }
    val discountSoonItems = remember(reminders, homeYear, reminderAssignments) {
        dueSoonSummaryItems(
            homework = emptyList(),
            events = reminders.dueSoonDiscountEvents,
            currentYear = homeYear,
            assignments = reminderAssignments,
        )
    }
    val hasMeaningfulChanges = remember(changes) { meaningfulHomeChanges(changes).isNotEmpty() }
    val status = state.status
    val hasCachedContent = hasCachedAgenda || status != null || mailboxUnread != null || libraryReminder != null ||
        homework.isNotEmpty() || exams.isNotEmpty() || phyVlabEvents.isNotEmpty() || activeManual.isNotEmpty() ||
        homeSchedule.courses.isNotEmpty() || homeSchedule.supplementalCourses.isNotEmpty() || hasMeaningfulChanges
    if (!hasCachedContent && (holdNetwork || isAgendaLoading || state.isRefreshing) && state.failure == null) {
        Box(
            modifier.fillMaxSize().padding(top = LocalTopBarClearance.current, bottom = LocalBottomBarClearance.current),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExpressiveStatusIndicator("正在加载日程", contained = true)
                Text("正在加载日程", Modifier.clearAndSetSemantics {})
            }
        }
        return
    }
    val agendaCompletion = rememberHomeAgendaCompletion(reminderAssignments)
    // 30 秒时钟只在 Hero 锚点那一项里读；这里只保留「有没有正在上的课」与
    // 48h 卡是否需要承接台词宿主这两项摘要，值不变就不写快照状态，避免周历随 tick 大面积重组。
    val hasSessionNow = remember { mutableStateOf<Boolean?>(null) }
    val sessionNowPresent = hasSessionNow.value == true
    val dueSoonHostScene = remember { mutableStateOf<HomeIdleScene?>(null) }
    val dueSoonHostSceneValue = dueSoonHostScene.value
    val agendaHost = rememberHomeAgendaHost(
        todayRequest = todayRequest,
        platform = platform,
        currentWeek = currentWeek,
        academicWeeks = academicWeeks,
        now = agendaNow,
        nowInstant = nowInstant,
        isWeekResolved = isWeekResolved,
        onTodaySelectedChanged = onTodaySelectedChanged,
    )
    val weekProjection = rememberHomeWeekProjection(
        currentAgenda = reminderAgenda,
        homework = homework,
        exams = exams,
        phyVlabEvents = phyVlabEvents,
        manualAssignments = activeManual,
        bookReturns = bookReturns,
        today = agendaNow.date,
        now = agendaNow,
        nowInstant = nowInstant,
        timeZone = timeZone,
    )
    val selectedAgenda = weekProjection.agendaFor(agendaHost.selectedSlot.startDate)
    val selectedDate = agendaHost.selectedDateFor(agendaHost.selectedSlot)
    val selectedDay = selectedAgenda.days.firstOrNull { it.date == selectedDate } ?: selectedAgenda.days.first()
    val dayEntries = rememberHomeDayEntries(
        day = selectedDay,
        timeZone = timeZone,
        assignments = reminderAssignments,
        onOpenHomeworkDetail = onOpenHomeworkDetail,
        onOpenExams = onOpenExams,
        onOpenPhyVlab = onOpenPhyVlab,
        onOpenManual = onOpenManual,
        onOpenLibrary = onOpenBookReturn,
        onOpenCourse = { selectedAgendaCourse = it },
    )
    val swipeThresholdPx = with(LocalDensity.current) { 56.dp.toPx() }
    val weekScrollAccumulator = remember { CourseWeekScrollAccumulator() }
    // 宽屏没有 Pager：触摸板/滚轮切周直接改当前周；紧凑端的日详情横滑交给 Pager。
    val weekScrollModifier = if (agendaHost.fingerPager) {
        Modifier
    } else {
        Modifier.courseWeekScrollNavigation(weekScrollAccumulator) { direction ->
            val offset = when (direction) {
                CourseWeekScrollDirection.PREVIOUS -> -1
                CourseWeekScrollDirection.NEXT -> 1
            }
            agendaHost.adjacentWeek(agendaHost.selectedSlot, offset)?.let(agendaHost.selection::selectWeek)
        }
    }
    val onSwipeWeek: (Int) -> Unit = remember(agendaHost) {
        { direction ->
            val pager = agendaHost.pagerState
            if (pager != null) {
                val target = pager.settledPage + direction
                if (target in agendaHost.weekSlots.indices) agendaHost.selection.swipeTargetPage = target
            } else {
                agendaHost.adjacentWeek(agendaHost.selectedSlot, direction)?.let(agendaHost.selection::selectWeek)
            }
        }
    }
    Box(
        modifier = modifier.fillMaxSize(),
    ) {
        CompositionLocalProvider(LocalHomeAgendaCompletion provides agendaCompletion) {
            TopScrollLazyColumn(
                state = pageListState,
                modifier = Modifier.fillMaxSize().desktopTouchScroll(pageListState),
                contentPadding = PaddingValues(
                    start = if (expanded) ExpressiveSpacing.wideEdge else ExpressiveSpacing.compactEdge,
                    end = if (expanded) ExpressiveSpacing.wideEdge else ExpressiveSpacing.compactEdge,
                    // 原生栏 underlap 时首项靠这份顶边距让开，视口本身画到屏幕顶。
                    top = 14.dp + LocalTopBarClearance.current,
                    // 视口延伸到胶囊下方，滚到末尾时内容通过内部尾部净空让开胶囊。
                    bottom = 14.dp + LocalBottomBarClearance.current,
                ),
                // 间距由每块自己带：日程组内只有 2.dp 连接缝隙，整层统一 12.dp 会把分组卡拆散。
                verticalArrangement = Arrangement.Top,
            ) {
                // 间距在 LazyListScope 同步构建阶段就取定：`homeAgendaItems` 在构建期只调一次，
                // 而 item 的 Modifier lambda 要到组合期才求值。若把 `gap()` 直接写进 item 里，
                // 周历那段就会抢先拿到首块的 0.dp，跟「48 小时待完成」锚点卡 0.dp 贴死。
                var nextGap = 0.dp
                fun gap(): Dp = nextGap.also { nextGap = 12.dp }
                state.failure?.let { failure ->
                    val failureGap = gap()
                    item(key = "home-failure") {
                        Text(
                            failure.message(state.status != null),
                            modifier = Modifier.padding(top = failureGap),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                if (unreadAnnouncements.isNotEmpty()) {
                    val announcementGap = gap()
                    item(key = "home-public-data-announcement") {
                        Box(Modifier.fillMaxWidth().padding(top = announcementGap)) {
                            HomeAnnouncementBar(
                                unreadAnnouncements = unreadAnnouncements,
                                onOpen = { selectedAnnouncementKey = it.stableReadKey() },
                                onDismissTop = { onMarkAnnouncementRead(it.stableReadKey()) },
                            )
                        }
                    }
                }
                val anchorGap = gap()
                item(key = "home-anchor") {
                    Box(Modifier.fillMaxWidth().padding(top = anchorGap)) {
                        HomeAnchorSection(
                            nowInstant = nowInstant,
                            dueSoonItems = dueSoonItems,
                            showEmpty = hasCourseSchedule && isWeekResolved,
                            onOpenHomework = onOpenHomework,
                            onOpenHomeworkDetail = onOpenHomeworkDetail,
                            onOpenPhyVlab = onOpenPhyVlab,
                            onOpenManual = onOpenManual,
                            onOpenLibrary = onOpenBookReturn,
                            onSessionPresence = { present ->
                                if (hasSessionNow.value != present) hasSessionNow.value = present
                            },
                            onDueSoonHostScene = { scene ->
                                if (dueSoonHostScene.value != scene) dueSoonHostScene.value = scene
                            },
                            idleQuotes = model.idleQuotes,
                            quotesEnabled = flowerQuotesEnabled,
                        )
                    }
                }
                val discountGap = gap()
                if (discountSoonItems.isNotEmpty()) {
                    item(key = "home-discount-soon") {
                        Box(Modifier.fillMaxWidth().padding(top = discountGap)) {
                            HomeDueSoonSection(
                                discountSoonItems, onOpenHomework, onOpenHomeworkDetail, onOpenPhyVlab,
                                onOpenManual, onOpenBookReturn, reminderLabel = "开始折扣", quotesEnabled = flowerQuotesEnabled,
                            )
                        }
                    }
                }
                // 有一节课在进行/即将开始时，48 小时截止提醒排在折扣下面；
                // 无课时它已经在首屏锚点里升格显示，这里不再重复一遍。
                val dueSoonGap = gap()
                if (dueSoonItems.isNotEmpty() && sessionNowPresent) {
                    item(key = "home-due-soon") {
                        Box(Modifier.fillMaxWidth().padding(top = dueSoonGap)) {
                            HomeDueSoonSection(
                                dueSoonItems, onOpenHomework, onOpenHomeworkDetail, onOpenPhyVlab, onOpenManual, onOpenBookReturn,
                                // 远期待上课且有 48h 作业时，48h 卡承接唯一宿主；其余情况保持紧凑事实。
                                idleScene = dueSoonHostSceneValue,
                                idleDeck = if (dueSoonHostSceneValue != null) model.idleQuotes else null,
                                quotesEnabled = flowerQuotesEnabled,
                            )
                        }
                    }
                }
                publicDataActivity?.let { activity ->
                    val activityGap = gap()
                    item(key = "home-public-data-activity") {
                        Box(Modifier.fillMaxWidth().padding(top = activityGap)) {
                            team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataActivityCard(
                                activity = activity,
                                themeApplied = publicDataActivityThemeApplied,
                                onDismissTheme = { onDismissPublicDataActivityTheme(activity.id) },
                                onRestoreTheme = { onRestorePublicDataActivityTheme(activity.id) },
                            )
                        }
                    }
                }
                val changesGap = gap()
                if (hasMeaningfulChanges) {
                    item(key = "home-change-feed") {
                        Box(Modifier.fillMaxWidth().padding(top = changesGap)) {
                            HomeChangeFeedSection(
                                changes = changes,
                                onSelectDomain = { selectedChangeDomain = it },
                                onClearAll = onClearAllChanges,
                            )
                        }
                    }
                }
                val weekGap = gap()
                homeAgendaItems(
                    host = agendaHost,
                    projection = weekProjection,
                    entries = dayEntries,
                    selectedSlot = agendaHost.selectedSlot,
                    selectedDate = selectedDate,
                    homework = homework,
                    exams = exams,
                    phyVlabEvents = phyVlabEvents,
                    isLoading = isAgendaLoading,
                    animateEntries = animateAgendaChanges,
                    gapBefore = weekGap,
                    swipeThresholdPx = swipeThresholdPx,
                    weekScrollModifier = weekScrollModifier,
                    onSelectWeek = agendaHost.selection::selectWeek,
                    onSelectDate = { slot, date -> agendaHost.selection.selectDate(slot.startDate, date) },
                    onSwipeWeek = onSwipeWeek,
                )
                val servicesGap = gap()
                item(key = "home-services") {
                    Box(Modifier.fillMaxWidth().padding(top = servicesGap)) {
                        HomeServices(status, mailboxUnread, libraryReminder, platform.family, onOpenMailbox, onOpenLibrary)
                    }
                }
            }
        }
    }
}

/** 首页首屏锚点：倒计时 / 48 小时截止 / 空态三选一，只有这一项随 30 秒时钟重组。 */
@Composable
private fun HomeAnchorSection(
    nowInstant: Instant,
    dueSoonItems: List<DueSoonSummaryItem>,
    showEmpty: Boolean,
    onOpenHomework: () -> Unit,
    onOpenHomeworkDetail: (Homework) -> Unit,
    onOpenPhyVlab: (PhyVlabEvent) -> Unit,
    onOpenManual: (ManualAssignment) -> Unit,
    onOpenLibrary: () -> Unit,
    onSessionPresence: (Boolean) -> Unit,
    onDueSoonHostScene: (HomeIdleScene?) -> Unit,
    idleQuotes: HomeIdleQuoteDeck,
    quotesEnabled: Boolean,
) {
    val schoolNow = rememberHomeSchoolTime(nowInstant, SchoolTimeZone)
    val schedule = LocalHomeSchedule.current
    val schoolMinute = schoolNow.hour * 60 + schoolNow.minute
    val sessions = remember(schedule, schoolNow.date, schoolMinute) { schedule.nowSessions(schoolNow) }
    // 今日课表事实：只用于文案副行与分桶，不参与 Hero 优先级。
    val todayCourseCount = remember(schedule, schoolNow.date) {
        homeCoursesOnDate(schedule, schoolNow.date).size +
            homePhysicsLabsOnDate(schedule, schoolNow.date).size
    }
    val factBucket = remember(schoolNow.date, schoolMinute, todayCourseCount, sessions.isEmpty()) {
        homeIdleBucket(
            date = schoolNow.date,
            minuteOfDay = schoolMinute,
            courseCount = todayCourseCount,
            allCoursesEnded = sessions.isEmpty(),
            hasFollowUpCourses = sessions.isNotEmpty(),
        )
    }
    val arbitration = arbitrateHomeFlowerHost(
        sessions = sessions,
        nowMinute = schoolMinute,
        hasDeadlineCard = dueSoonItems.isNotEmpty(),
    )
    val dueSoonHostScene = if (
        sessions.isNotEmpty() &&
        arbitration.showOnDeadlineCard &&
        dueSoonItems.isNotEmpty()
    ) {
        homeIdleSceneForDeadline(
            day = schoolNow.date,
            courseCount = todayCourseCount,
            ddlCount = dueSoonItems.size,
            factBucket = null,
            hasFollowUpCourses = true,
        )
    } else {
        null
    }
    SideEffect {
        onSessionPresence(sessions.isNotEmpty())
        onDueSoonHostScene(dueSoonHostScene)
    }
    when (homeAnchor(sessions.isNotEmpty(), dueSoonItems.size)) {
        HomeAnchor.SESSION -> HomeNowSection(
            sessions,
            schoolNow,
            idleDeck = if (arbitration.showOnClassCard) idleQuotes else null,
            quotesEnabled = quotesEnabled,
        )
        HomeAnchor.DEADLINES -> HomeDueSoonSection(
            dueSoonItems, onOpenHomework, onOpenHomeworkDetail, onOpenPhyVlab, onOpenManual, onOpenLibrary, hero = true,
            // 小花与催交文案直接嵌在 48 小时卡片顶部色块内，不再另叠空态横幅。
            idleScene = homeIdleSceneForDeadline(
                day = schoolNow.date,
                courseCount = todayCourseCount,
                ddlCount = dueSoonItems.size,
                factBucket = factBucket,
                hasFollowUpCourses = sessions.isNotEmpty(),
            ),
            idleDeck = if (arbitration.showOnDeadlineCard) idleQuotes else null,
            quotesEnabled = quotesEnabled,
        )
        HomeAnchor.EMPTY -> if (showEmpty) {
            val scene = homeIdleSceneForEmpty(
                date = schoolNow.date,
                minuteOfDay = schoolMinute,
                courseCount = todayCourseCount,
                allCoursesEnded = sessions.isEmpty(),
            )
            if (scene != null) {
                HomeIdleEmptyBanner(scene, idleQuotes, quotesEnabled = quotesEnabled)
            } else {
                // 课表时间无法确认时保留原来的保守文案，不臆测「全天无课」。
                HomeEmptyStatus("今天没有后续课程。")
            }
        }
    }
}

internal enum class HomeAnchor { SESSION, DEADLINES, EMPTY }

internal fun homeAnchor(hasSession: Boolean, deadlineCount: Int): HomeAnchor = when {
    hasSession -> HomeAnchor.SESSION
    deadlineCount > 0 -> HomeAnchor.DEADLINES
    else -> HomeAnchor.EMPTY
}

@Composable
private fun HomeEmptyStatus(label: String, showMark: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showMark) ExpressiveShapeMark(
            MonetShapeFamily.CLOVER, true, colors.secondaryContainer, colors.onSecondaryContainer,
            modifier = Modifier.size(36.dp), showCheck = false,
        )
        Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    }
}

private fun mondayOf(date: LocalDate): LocalDate =
    date.minus(date.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)

/**
 * 首页自动跟随的目标周：用户手动选周后永不覆盖（异步结果不得把用户正在看的周顶掉）；
 * 未确认时不跟随；其它情况下只要目标与当前不同就跟随。
 *
 * 比较必须用整个槽（含周号）而不仅是开始日期：启动时无校历的回退槽与校历确认后的
 * 真实槽可能落在同一天（都是本周一），只比日期会把错误的第 1 周永远留在台面上。
 */
internal fun nextAutoFollowedWeekSlot(
    selectedSlot: AcademicWeekSlot,
    automaticSlot: AcademicWeekSlot?,
    weekWasManuallySelected: Boolean,
): AcademicWeekSlot? {
    if (weekWasManuallySelected) return null
    if (automaticSlot == null) return null
    return if (automaticSlot != selectedSlot) automaticSlot else null
}

/** 首页与课表共用校历时间轴；没有校历时保留旧的 1..30 周兜底。 */
internal fun homeAgendaWeekSlots(
    currentWeek: Int,
    today: LocalDate,
    academicWeeks: List<OccupancyWeekDate>,
    schoolToday: LocalDate = today,
): List<AcademicWeekSlot> {
    val calendarSlots = academicWeekSlots(academicWeeks, HOME_MAX_TEACHING_WEEK)
    val datedSlots = if (calendarSlots.isEmpty()) {
        (1..HOME_MAX_TEACHING_WEEK).map { week ->
            AcademicWeekSlot(
                teachingWeek = week,
                startDate = resolveHomeAgendaWeekStart(currentWeek, week, schoolToday, academicWeeks),
            )
        }
    } else calendarSlots
    val todayMonday = mondayOf(today)
    return if (datedSlots.any { it.startDate == todayMonday }) {
        datedSlots
    } else {
        // 当前日期可能落在校历范围之外；保留这一个自然周，避免首页变成
        // “没有周数”而丢掉当天的作业开始/截止事件。
        (datedSlots + AcademicWeekSlot(null, todayMonday)).sortedBy(AcademicWeekSlot::startDate)
    }
}

/** 首页按当地“今天”选自然周，不能直接使用北京今天的教学周号。 */
internal fun homeAgendaTodaySlot(slots: List<AcademicWeekSlot>, today: LocalDate): AcademicWeekSlot =
    slots.firstOrNull { it.startDate == mondayOf(today) } ?: AcademicWeekSlot(null, mondayOf(today))

@Composable
private fun HomeServices(
    status: HomeStatus?,
    mailboxUnread: MailboxUnreadSummary?,
    libraryReminder: LibraryReminder?,
    family: PlatformFamily,
    onOpenMailbox: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    var campusEntry by remember { mutableStateOf<CampusAccountEntry?>(null) }
    campusEntry?.let { CampusAccountEntryDialog(it, family, onDismiss = { campusEntry = null }) }
    val mailCount = mailboxUnread?.let { if (it.capped) "${it.count}+" else it.count.toString() } ?: status?.newMailCount
    val libraryText = libraryReminder?.let { reminder ->
        when {
            reminder.overdue.isNotEmpty() -> "${reminder.overdue.size} 本逾期"
            reminder.dueSoon.isNotEmpty() -> "${reminder.dueSoon.size} 本 7 天内到期"
            reminder.total > 0 -> "${reminder.total} 本在借"
            else -> "暂无借阅"
        }
    }
    val entries = buildList {
        add(HomeService("邮箱", mailCount?.let { "$it 封未读" }, onOpenMailbox))
        if (libraryReminder != null) add(HomeService("图书借阅", libraryText, onOpenLibrary))
        add(HomeService("校园卡", null) { campusEntry = CampusAccountEntry.CAMPUS_CARD })
        add(HomeService("校园网", null) { campusEntry = CampusAccountEntry.NETWORK })
        add(HomeService(CampusAccountEntry.ELECTRICITY.title, null) { campusEntry = CampusAccountEntry.ELECTRICITY })
    }
    Column(verticalArrangement = Arrangement.spacedBy(ExpressiveSpacing.connection)) {
        entries.forEachIndexed { index, entry ->
            GroupedCardRow(groupedCardPosition(index, entries.size), onClick = entry.open) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(entry.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    entry.summary?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Text("›", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}

private data class HomeService(val title: String, val summary: String?, val open: () -> Unit)

/** 48 小时内开始折扣或截止的作业与事项，两类分别显示。 */
@Composable
private fun HomeDueSoonSection(
    items: List<DueSoonSummaryItem>,
    onOpenHomework: () -> Unit,
    onOpenHomeworkDetail: (Homework) -> Unit,
    onOpenPhyVlab: (PhyVlabEvent) -> Unit,
    onOpenManual: (ManualAssignment) -> Unit,
    onOpenLibrary: () -> Unit,
    reminderLabel: String = "截止",
    hero: Boolean = false,
    idleScene: HomeIdleScene? = null,
    idleDeck: HomeIdleQuoteDeck? = null,
    quotesEnabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val role = if (reminderLabel == "截止") SemanticRole.DEADLINE else SemanticRole.STARTING
    // 催交台词中的数量只指作业，纯还书卡保留小花和事实行。
    val assignmentCount = items.count { it.target != DueSoonTarget.Library }
    val onlyBooks = assignmentCount == 0
    val showQuotes = quotesEnabled && !onlyBooks
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(items.size) {
        if (items.size <= 3) expanded = false
    }
    val motion = rememberContentMotion()
    // 额外条目只做纵向展开/收起。外层不再挂 animateContentSize：它把宽度与高度一起插值并裁切，
    // 侧栏收起/展开或拖窗口改变可用宽度时，卡片左右边缘会晚一拍，右边缘切掉小花与来源胶囊。
    val itemExpand = expandVertically(motion.scheme.defaultSpatialSpec())
    val itemShrink = shrinkVertically(motion.scheme.fastSpatialSpec())
    val itemFadeIn = fadeIn(motion.scheme.defaultEffectsSpec())
    val itemFadeOut = fadeOut(motion.scheme.fastEffectsSpec())
    // 每一行回到自己的二级详情，不再统一落到作业一级页。
    val openItem: (DueSoonSummaryItem) -> Unit = { item ->
        when (val target = item.target) {
            is DueSoonTarget.HomeworkItem -> onOpenHomeworkDetail(target.homework)
            is DueSoonTarget.EventItem -> onOpenPhyVlab(target.event)
            is DueSoonTarget.ManualItem -> onOpenManual(target.manual)
            DueSoonTarget.Library -> onOpenLibrary()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(ExpressiveSpacing.connection)) {
        val headerColor = if (hero) colors.heroCard else colors.contentCard
        GroupedCardRow(GroupedCardPosition.FIRST, color = headerColor) {
            val deck = idleDeck
            val scene = idleScene.takeIf { deck != null && role == SemanticRole.DEADLINE }
            val quote = if (deck != null && scene != null) rememberHomeIdleQuote(deck, scene) else null
            var tapSignal by remember { mutableIntStateOf(0) }
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (hero) ChristmasLights()
                val tone = rememberSemanticTone(role, headerColor)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (hero) {
                            Text("48 小时内截止", style = MaterialTheme.typography.titleMedium, color = tone.text)
                            Text(
                                "${items.size} 项待完成",
                                style = if (LocalDensity.current.fontScale >= 1.3f) MaterialTheme.typography.headlineMediumEmphasized
                                    else MaterialTheme.typography.displaySmallEmphasized,
                                color = colors.onPrimaryContainer,
                            )
                        } else if (role == SemanticRole.DEADLINE) {
                            // 非首屏 hero 的 48h 卡：保留紧凑标题、计数与最近截止；成为宿主时再由下方内嵌台词。
                            Text("48 小时内截止", style = MaterialTheme.typography.titleMedium, color = tone.text)
                            Text(
                                "${items.size} 项待完成",
                                style = MaterialTheme.typography.titleMediumEmphasized,
                                color = colors.onSurface,
                            )
                        } else {
                            Text("48 小时内有 ${items.size} 项待完成作业$reminderLabel",
                                style = MaterialTheme.typography.titleMedium, color = tone.text)
                        }
                        Text(
                            "最近$reminderLabel · ${items.first().dueText}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            color = if (hero) colors.onPrimaryContainer else colors.onSurfaceVariant,
                        )
                    }
                    if (quote != null && scene != null) {
                        HomeDeadlineFlowerButton(
                            bucket = scene.bucket,
                            tapSignal = tapSignal,
                            switchQuotes = showQuotes,
                            onClick = {
                                tapSignal++
                                if (showQuotes) quote.advance()
                            },
                        )
                    }
                }
                if (quote != null && scene != null) {
                    Spacer(Modifier.height(6.dp))
                    HomeIdleQuoteBox(
                        quoteTemplate = quote.template,
                        courseCount = scene.courseCount,
                        ddlCount = assignmentCount,
                        secondaryText = scene.secondaryText,
                        factText = if (onlyBooks) "有 ${items.size} 本图书待归还" else scene.factText,
                        quotesEnabled = showQuotes,
                        hero = hero,
                        headerColor = headerColor,
                        onTap = {
                            tapSignal++
                            if (showQuotes) quote.advance()
                        },
                    )
                }
            }
        }
        items.take(3).forEach { item ->
            HomeDueSoonItemRow(item) { openItem(item) }
        }
        // 只有第 4 项及之后的额外条目参与动画，卡片宽度始终由 fillMaxWidth 直接决定。
        AnimatedVisibility(
            visible = expanded,
            enter = itemExpand + itemFadeIn,
            exit = itemShrink + itemFadeOut,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(ExpressiveSpacing.connection)) {
                items.drop(3).forEach { item ->
                    HomeDueSoonItemRow(item) { openItem(item) }
                }
            }
        }
        GroupedCardRow(GroupedCardPosition.LAST) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                HomeDueSoonFooterAction(onClick = if (onlyBooks) onOpenLibrary else onOpenHomework, modifier = Modifier.weight(1f)) {
                    Text(if (onlyBooks) "查看借阅" else "查看作业", style = MaterialTheme.typography.labelLargeEmphasized, color = colors.primary)
                }
                if (items.size > 3) {
                    HomeDueSoonFooterAction(
                        onClick = { expanded = !expanded },
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                if (expanded) "收起" else "展开其余 ${items.size - 3} 项",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.primary,
                                fontWeight = FontWeight.Medium,
                            )
                            HomeDueSoonChevron(expanded, colors.primary)
                        }
                    }
                }
            }
        }
    }
}

/** 单条 48 小时条目：课程名 + 来源胶囊、标题、截止时间三行；展开/收起只在外部纵向动画。 */
@Composable
private fun HomeDueSoonItemRow(item: DueSoonSummaryItem, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    GroupedCardRow(GroupedCardPosition.MIDDLE, onClick = onClick) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    item.courseName,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.primary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                item.source?.let { AssignmentSourceBadge(it, compact = true) }
            }
            Text(
                item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                item.dueText,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HomeDueSoonFooterAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.CenterStart,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .expressiveClick(ExpressiveCorners.capsule, onClick, pressSize = ExpressivePressSize.ROW)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = contentAlignment,
    ) {
        content()
    }
}

@Composable
private fun HomeDueSoonChevron(expanded: Boolean, tint: Color) {
    Canvas(Modifier.size(16.dp)) {
        val edgeY = size.height * if (expanded) .62f else .38f
        val centerY = size.height * if (expanded) .38f else .62f
        val stroke = 1.6.dp.toPx()
        drawLine(tint, Offset(size.width * .25f, edgeY), Offset(size.width / 2f, centerY), stroke, StrokeCap.Round)
        drawLine(tint, Offset(size.width / 2f, centerY), Offset(size.width * .75f, edgeY), stroke, StrokeCap.Round)
    }
}

// ---------------------------------------------------------------------------
// 首页周历与当日日程
//
// 结构：周历卡（含图例）、选中日期标题、当日各条事件都是外层 TopScrollLazyColumn 的
// 独立 Lazy item。事件以「种类 + 日期 + 业务 id」为稳定键，事件密集日（30–80 条）只
// 组合视口内的条目。周数据按「数据代际 + weekStartDate」缓存在 HomeWeekProjection 里，
// HorizontalPager 滑动与常规重组不再反复全量过滤排序课程/作业/实验/考试。
// ---------------------------------------------------------------------------

/** 周历卡片内边距：移动 Pager 与宽屏共用同一份 16.dp 横向、14.dp 纵向舒适留白。 */
internal val HomeAgendaCardHorizontalPadding = 16.dp
internal val HomeAgendaCardVerticalPadding = 14.dp

/** 周历每行列数：主流手机到桌面一律单排 7 天，只有极端超窄窗口（< 260.dp）才退回 4 列兜底。 */
internal fun agendaColumnCount(width: androidx.compose.ui.unit.Dp): Int =
    if (width >= AgendaSixColumnFallbackWidth) 7 else 4

/** 单排 7 天的兜底门槛：低于这个宽度连字母与数字都放不下，才允许折成两排。 */
internal val AgendaSixColumnFallbackWidth = 260.dp

/** 日期格平均宽度，排版日期数字时按最窄列取整。 */
internal fun agendaDayCellWidth(width: androidx.compose.ui.unit.Dp, columns: Int): androidx.compose.ui.unit.Dp {
    val gap = ExpressiveSpacing.connection
    return ((width - gap * (columns - 1)) / columns.toFloat()).coerceAtLeast(0.dp)
}

/**
 * 首页周历与日详情的交互状态。
 *
 * 只持有真正会变的选择：当前周、用户是否手动选过周、每周选中的日期、日详情左右滑切周的目标页。
 * 沿用既有的自动跟随约束——异步结果不得把用户正在看的周顶掉。
 */
@Stable
internal class HomeAgendaSelection(initialSlot: AcademicWeekSlot) {
    var selectedSlot by mutableStateOf(initialSlot)
        internal set
    var weekWasManuallySelected by mutableStateOf(false)
        internal set

    /** 日详情左右滑切周的目标页；由 Pager 侧的 effect 消费后清空。 */
    var swipeTargetPage by mutableStateOf<Int?>(null)

    private val selectedDates = mutableStateMapOf<LocalDate, LocalDate>()

    fun selectedDateFor(slot: AcademicWeekSlot, today: LocalDate): LocalDate {
        val weekStartDate = slot.startDate
        val weekEndDate = weekStartDate.plus(6, DateTimeUnit.DAY)
        return selectedDates[weekStartDate]?.takeIf { it >= weekStartDate && it <= weekEndDate }
            ?: if (today >= weekStartDate && today <= weekEndDate) today else weekStartDate
    }

    fun selectWeek(slot: AcademicWeekSlot) {
        weekWasManuallySelected = true
        selectedSlot = slot
    }

    fun selectDate(weekStartDate: LocalDate, date: LocalDate) {
        selectedDates[weekStartDate] = date
    }

    fun jumpToToday(weekSlots: List<AcademicWeekSlot>, todayMonday: LocalDate, today: LocalDate) {
        val slot = weekSlots.firstOrNull { it.startDate == todayMonday } ?: AcademicWeekSlot(null, todayMonday)
        selectedDates[slot.startDate] = today
        selectedSlot = slot
        weekWasManuallySelected = true
    }
}

/** 一次组合内可见的周时间轴快照 + 选择状态 + 手指横滑 Pager（宽屏为 null）。 */
@Stable
internal class HomeAgendaHost(
    val today: LocalDate,
    val todayMonday: LocalDate,
    val weekSlots: List<AcademicWeekSlot>,
    val weekValueIsPending: Boolean,
    val pagerState: PagerState?,
    val selection: HomeAgendaSelection,
) {
    val selectedSlot: AcademicWeekSlot get() = selection.selectedSlot

    val fingerPager: Boolean get() = pagerState != null

    fun weekForPage(page: Int): AcademicWeekSlot = weekSlots[page.coerceIn(weekSlots.indices)]

    fun pageForWeek(slot: AcademicWeekSlot): Int =
        weekSlots.indexOfFirst { it.startDate == slot.startDate }.coerceAtLeast(0)

    fun adjacentWeek(slot: AcademicWeekSlot, offset: Int): AcademicWeekSlot? {
        val index = weekSlots.indexOfFirst { it.startDate == slot.startDate }
        return weekSlots.getOrNull(index + offset)
    }

    fun selectedDateFor(slot: AcademicWeekSlot): LocalDate = selection.selectedDateFor(slot, today)
}

/**
 * 周历 / 日详情的状态与副作用。
 *
 * Pager 状态在页面级创建：周历卡作为 Lazy item 被回收再组合时页码不丢，
 * 日详情与「回到今天」也仍以同一份 `settledPage` 为准。
 */
@Composable
private fun rememberHomeAgendaHost(
    todayRequest: Int,
    platform: PlatformInfo,
    currentWeek: Int,
    academicWeeks: List<OccupancyWeekDate>,
    now: LocalDateTime,
    nowInstant: Instant,
    isWeekResolved: Boolean,
    onTodaySelectedChanged: (Boolean) -> Unit,
): HomeAgendaHost {
    val today = now.date
    // 有带日期的校历就直接显示，缺少校历时只显示「日程」。
    val weekValueIsPending = !isWeekResolved
    val schoolToday = nowInstant.toLocalDateTime(SchoolTimeZone).date
    val weekSlots = remember(currentWeek, academicWeeks, today, schoolToday) {
        homeAgendaWeekSlots(currentWeek, today, academicWeeks, schoolToday)
    }
    val todayMonday = remember(today) { mondayOf(today) }
    val initialSlot = homeAgendaTodaySlot(weekSlots, today)
    val useFingerWeekPager = platform.family == PlatformFamily.Android ||
        platform.family == PlatformFamily.IOS
    // Keep the first visible week stable while the calendar is still being
    // resolved. Otherwise a changing pager list can reuse the same page index
    // for a different week and look like an unwanted swipe on launch.
    val startupSlot = remember { initialSlot }
    val pagerState = if (useFingerWeekPager) {
        rememberPagerState(initialPage = weekSlots.indexOfFirst { it.startDate == startupSlot.startDate }.coerceAtLeast(0)) {
            weekSlots.size
        }
    } else {
        null
    }
    val selection = remember { HomeAgendaSelection(startupSlot) }
    val host = remember(today, todayMonday, weekSlots, weekValueIsPending, pagerState, selection) {
        HomeAgendaHost(today, todayMonday, weekSlots, weekValueIsPending, pagerState, selection)
    }
    // 登录后/校历刷新可能先给出缓存周，再给出校历校准周；只有用户没有手动选周时，
    // 才让首页自动跟随这个更新，避免把用户正在看的周强行跳回第 1 周。
    // 周数尚未由校历确认时不自动跟随：否则会先跳到中间值、再跳到最终值。
    val automaticSlot = initialSlot.takeIf { isWeekResolved }
    LaunchedEffect(automaticSlot, isWeekResolved) {
        nextAutoFollowedWeekSlot(selection.selectedSlot, automaticSlot, selection.weekWasManuallySelected)?.let { slot ->
            selection.selectedSlot = slot
        }
    }
    LaunchedEffect(todayRequest) {
        if (todayRequest > 0) selection.jumpToToday(weekSlots, todayMonday, today)
    }
    val selectedSlot = selection.selectedSlot
    val selectedDate = selection.selectedDateFor(selectedSlot, today)
    SideEffect {
        onTodaySelectedChanged(selectedSlot.startDate == todayMonday && selectedDate == today)
    }
    if (pagerState != null) {
        val pagerTargetSlot = if (!selection.weekWasManuallySelected) {
            automaticSlot ?: selectedSlot
        } else {
            selectedSlot
        }
        val pagerTargetPage = host.pageForWeek(pagerTargetSlot)
        var pagerProgrammaticTargetPage by remember(pagerState) { mutableStateOf<Int?>(null) }
        LaunchedEffect(pagerState, host) {
            snapshotFlow { pagerState.settledPage }
                .collect { page ->
                    val programmaticTarget = pagerProgrammaticTargetPage
                    if (programmaticTarget != null) {
                        if (page == programmaticTarget) pagerProgrammaticTargetPage = null
                        return@collect
                    }
                    val slot = host.weekForPage(page)
                    if (selection.selectedSlot.startDate != slot.startDate) selection.selectWeek(slot)
                }
        }
        LaunchedEffect(pagerTargetPage, pagerState, host) {
            if (pagerTargetPage != pagerState.currentPage && !pagerState.isScrollInProgress) {
                // This scroll is caused by an arrow click, a current-week refresh,
                // or a changed holiday/week mapping; it must not be interpreted as
                // a new manual swipe by the settled-page observer above.
                pagerProgrammaticTargetPage = pagerTargetPage
                pagerState.scrollToPage(pagerTargetPage)
                if (pagerState.settledPage == pagerTargetPage) pagerProgrammaticTargetPage = null
            }
        }
        LaunchedEffect(selection.swipeTargetPage, pagerState, host) {
            val targetPage = selection.swipeTargetPage ?: return@LaunchedEffect
            if (
                targetPage in host.weekSlots.indices &&
                !pagerState.isScrollInProgress &&
                targetPage != pagerState.settledPage
            ) {
                pagerState.animateScrollToPage(targetPage)
            }
            selection.swipeTargetPage = null
        }
    }
    return host
}

/** 周投影缓存：数据代际（remember 的输入 key）或本周输入变化就换一个新的实例。 */
@Composable
private fun rememberHomeWeekProjection(
    currentAgenda: HomeAgenda,
    homework: List<Homework>,
    exams: List<ExamSchedule>,
    phyVlabEvents: List<PhyVlabEvent>,
    manualAssignments: List<ManualAssignment>,
    bookReturns: List<HomeBookReturn>,
    today: LocalDate,
    now: LocalDateTime,
    nowInstant: Instant,
    timeZone: TimeZone,
): HomeWeekProjection {
    val homeSchedule = LocalHomeSchedule.current
    return remember(currentAgenda, homework, exams, phyVlabEvents, manualAssignments, bookReturns, today, now, nowInstant, timeZone, homeSchedule) {
        HomeWeekProjection { weekStartDate ->
            // 临近提醒已经算过本周，不重复按日期归档作业、考试和实验。
            val agenda = if (weekStartDate == currentAgenda.days.first().date) currentAgenda else buildHomeAgenda(
                homework = homework,
                exams = exams,
                today = today,
                now = now,
                nowInstant = nowInstant,
                timeZone = timeZone,
                phyVlabEvents = phyVlabEvents,
                weekStartDate = weekStartDate,
                manualAssignments = manualAssignments,
                bookReturns = bookReturns,
            )
            agenda.withCourses(homeSchedule, timeZone)
        }
    }
}

/** 周历图例：一次画在卡片里，不跟着 Pager 每页复制。 */
@Composable
private fun HomeAgendaLegend() {
    val cardColor = MaterialTheme.colorScheme.contentCard
    val legend = monetSemanticColors(cardColor)
    val pendingBadge = remember(cardColor, legend.deadline.mark) {
        pendingBadgeColors(cardColor, legend.deadline.mark)
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AgendaLegendItem(AgendaEventKind.COURSE.label) { AgendaDot(legend.course.mark) }
        AgendaLegendItem(AgendaEventKind.LAB.label) { AgendaDot(legend.lab.mark) }
        AgendaLegendItem(AgendaEventKind.EXAM.label) { AgendaDot(legend.exam.mark) }
        AgendaLegendItem(AgendaEventKind.HOMEWORK_START.label) { AgendaDot(legend.starting.mark) }
        // 两个完成状态优先一起换行，在极窄窗口或大字号下仍可分行。
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AgendaLegendItem("待完成") {
                Box(Modifier.size(width = 12.dp, height = 6.dp).background(pendingBadge.fill, ExpressiveCorners.capsule))
            }
            AgendaLegendItem("已完成") { AgendaCheck(legend.submitted.mark) }
        }
    }
}

@Composable
private fun AgendaLegendItem(label: String, mark: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        mark()
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

/**
 * 首页周历卡：Android / iOS 用按周横滑的 Pager，宽屏与校历未确认时用一张静态周卡。
 * 内边距与图例由卡片统一提供，日期格只负责自己的内容。
 */
@Composable
private fun HomeAgendaWeekCard(
    host: HomeAgendaHost,
    projection: HomeWeekProjection,
    homework: List<Homework>,
    exams: List<ExamSchedule>,
    phyVlabEvents: List<PhyVlabEvent>,
    isLoading: Boolean,
    onSelectWeek: (AcademicWeekSlot) -> Unit,
    onSelectDate: (AcademicWeekSlot, LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val today = host.today
    val pagerState = host.pagerState
    val usePager = pagerState != null && !host.weekValueIsPending
    HomeCard(modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = HomeAgendaCardHorizontalPadding, vertical = HomeAgendaCardVerticalPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (usePager) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val columns = agendaColumnCount(maxWidth)
                    val cellWidth = agendaDayCellWidth(maxWidth, columns)
                    val fontScale = LocalDensity.current.fontScale
                    val density = LocalDensity.current.density
                    // 周历 Pager 里只有周标题、日期格与图例，高度在横滑过程中必须稳定。
                    // 这里做一次高度求解：只保留已组合页的最大高度；字号或列宽变化时
                    // 从 0 重新测，既不把旧高度回灌给 Pager，也不会缩字号后仍撑高。
                    var calendarHeightPx by remember(host.weekSlots, columns, fontScale, density) {
                        mutableStateOf(0)
                    }
                    val calendarHeightModifier = calendarHeightPx.takeIf { it > 0 }?.let { heightPx ->
                        with(LocalDensity.current) { Modifier.height(heightPx.toDp()) }
                    } ?: Modifier
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxWidth().then(calendarHeightModifier),
                        beyondViewportPageCount = 0,
                        pageSpacing = 12.dp,
                        verticalAlignment = Alignment.Top,
                    ) { page ->
                        val weekSlot = host.weekForPage(page)
                        HomeAgendaCalendarContent(
                            weekSlot = weekSlot,
                            weekAgenda = projection.agendaFor(weekSlot.startDate),
                            today = today,
                            homework = homework,
                            exams = exams,
                            phyVlabEvents = phyVlabEvents,
                            isLoading = isLoading,
                            isWeekPending = host.weekValueIsPending,
                            showWeekButtons = false,
                            previousWeek = host.adjacentWeek(weekSlot, -1),
                            nextWeek = host.adjacentWeek(weekSlot, 1),
                            onSelectWeek = onSelectWeek,
                            selectedDate = host.selectedDateFor(weekSlot),
                            // A horizontal pager drag can end over a day cell. Do
                            // not turn that release point into a date click while
                            // the pager is still settling.
                            onSelectDate = { date ->
                                if (!pagerState.isScrollInProgress && pagerState.currentPage == pagerState.settledPage) {
                                    onSelectDate(weekSlot, date)
                                }
                            },
                            showLegend = false,
                            columns = columns,
                            cellWidth = cellWidth,
                            modifier = Modifier.fillMaxWidth().onSizeChanged { size ->
                                if (size.height > calendarHeightPx) calendarHeightPx = size.height
                            },
                        )
                    }
                }
            } else {
                val weekSlot = host.selectedSlot
                HomeAgendaCalendarContent(
                    weekSlot = weekSlot,
                    weekAgenda = projection.agendaFor(weekSlot.startDate),
                    today = today,
                    homework = homework,
                    exams = exams,
                    phyVlabEvents = phyVlabEvents,
                    isLoading = isLoading,
                    isWeekPending = host.weekValueIsPending,
                    // 手指横滑切周只在紧凑端；宽屏与校历未确认时用按钮或提示。
                    showWeekButtons = !host.fingerPager && !host.weekValueIsPending,
                    previousWeek = host.adjacentWeek(weekSlot, -1),
                    nextWeek = host.adjacentWeek(weekSlot, 1),
                    onSelectWeek = onSelectWeek,
                    selectedDate = host.selectedDateFor(weekSlot),
                    onSelectDate = { date -> onSelectDate(weekSlot, date) },
                    showLegend = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            HomeAgendaLegend()
        }
    }
}

@Composable
internal fun HomeAgendaCalendarContent(
    weekSlot: AcademicWeekSlot,
    weekAgenda: HomeAgenda,
    today: LocalDate,
    homework: List<Homework>,
    exams: List<ExamSchedule>,
    phyVlabEvents: List<PhyVlabEvent>,
    isLoading: Boolean,
    isWeekPending: Boolean,
    showWeekButtons: Boolean,
    previousWeek: AcademicWeekSlot?,
    nextWeek: AcademicWeekSlot?,
    onSelectWeek: (AcademicWeekSlot) -> Unit,
    selectedDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    onOpenManual: () -> Unit = {},
    /** 卡片级已画图例时关掉，避免 Pager 每页复制一份。 */
    showLegend: Boolean = true,
    /** 外层已量好列数/格宽时传入，日期格不用再各建一个 BoxWithConstraints。 */
    columns: Int? = null,
    cellWidth: androidx.compose.ui.unit.Dp? = null,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    when {
                        isWeekPending -> "日程"
                        weekSlot.isNonTeachingWeek -> "非教学周"
                        else -> "第 ${weekSlot.teachingWeek} 教学周"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                if (!isWeekPending) {
                    Text(
                        text = when {
                            weekSlot.isNonTeachingWeek -> "校历未安排教学周，仍显示本周日程"
                            else -> "作业、考试与课表安排"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (!isWeekPending) {
                Column(horizontalAlignment = Alignment.End) {
                    if (showWeekButtons) {
                        HomeWeekNavigationControls(
                            previousWeek = previousWeek,
                            nextWeek = nextWeek,
                            onPrevious = { previousWeek?.let(onSelectWeek) },
                            onNext = { nextWeek?.let(onSelectWeek) },
                        )
                    } else {
                        Text(
                            "左右滑动切周",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (columns != null && cellWidth != null) {
            AgendaDayGrid(weekAgenda, columns, cellWidth, selectedDate, today, onSelectDate)
        } else {
            // 独立使用（宽屏、测试、探针）时仍只做一次响应式断点。
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val measuredColumns = agendaColumnCount(maxWidth)
                AgendaDayGrid(
                    weekAgenda = weekAgenda,
                    columns = measuredColumns,
                    cellWidth = agendaDayCellWidth(maxWidth, measuredColumns),
                    selectedDate = selectedDate,
                    today = today,
                    onSelectDate = onSelectDate,
                )
            }
        }
        if (showLegend) HomeAgendaLegend()
    }
}

@Composable
private fun AgendaDayGrid(
    weekAgenda: HomeAgenda,
    columns: Int,
    cellWidth: androidx.compose.ui.unit.Dp,
    selectedDate: LocalDate,
    today: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
) {
    val gap = ExpressiveSpacing.connection
    val dateStyle = agendaDateStyle(weekAgenda, cellWidth)
    Column(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        weekAgenda.days.chunked(columns).forEach { days ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                days.forEach { day ->
                    AgendaDayCell(
                        day,
                        day.date == selectedDate,
                        day.date == today,
                        onClick = { onSelectDate(day.date) },
                        modifier = Modifier.weight(1f),
                        dateStyle = dateStyle,
                    )
                }
                repeat(columns - days.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// Row 按权重分配余下的像素，相邻列可能相差 1 px。整周共用能放进最窄列的字号。
@Composable
private fun agendaDateStyle(week: HomeAgenda, cellWidth: Dp): TextStyle {
    val style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
    val density = LocalDensity.current
    if (density.fontScale <= 1f) return style
    val widthPx = with(density) { cellWidth.toPx().toInt() }
    val measurer = rememberTextMeasurer()
    return remember(week.days.first().date, widthPx, style, measurer) {
        var candidate = style
        while (candidate.fontSize > 8.sp && week.days.any { day ->
            measurer.measure(day.date.day.toString(), style = candidate, softWrap = false, maxLines = 1)
                .size.width > widthPx
        }) {
            candidate = style.copy(fontSize = (candidate.fontSize.value - 0.5f).sp)
        }
        candidate
    }
}

// ---------------------------------------------------------------------------
// 当日日程条目
// ---------------------------------------------------------------------------

internal enum class HomeDayEntryKind { EVENT, GROUP_HEADER, EMPTY }

/** 当日日程的一条 Lazy item：事件行、分组标题（当天实验 / 当天课表）或空态。 */
internal data class HomeDayEntry(
    val key: String,
    val kind: HomeDayEntryKind,
    /** 与上一项的间距：组内 2.dp 连接缝隙，组间 12.dp 呼吸。 */
    val gap: Dp,
    val header: String = "",
    val event: AgendaEventItem? = null,
    val position: GroupedCardPosition = GroupedCardPosition.SINGLE,
)

/** 稳定业务键：事件种类 + 日期 + 业务 id，日程内容更新时不会把整组项换成新键。 */
internal fun agendaEntryKey(kind: AgendaEventKind, date: LocalDate, id: String): String = "${kind.name}@$date#$id"

/**
 * 把一天拆成可单独懒加载的 Lazy items：普通事件、当天实验、当天课表各成一组，
 * 组内仍按 [groupedCardPosition] 连接成一张分组卡。
 */
private data class SortableAgendaEvent(
    val item: AgendaEventItem,
    val tier: Int,
    val dueEpoch: Long?,
    val courseName: String,
    val title: String,
    val originalIndex: Int,
)

internal fun homeDayEntries(
    day: HomeAgendaDay,
    timeZone: TimeZone,
    completion: HomeAgendaCompletion,
    schedule: HomeSchedulePresentation,
    openHomework: (Homework) -> Unit,
    openExams: (ExamSchedule) -> Unit,
    openPhyVlab: (PhyVlabEvent) -> Unit,
    openManual: (ManualAssignment) -> Unit,
    openCourse: (HomeCourseOccurrence) -> Unit,
    assignments: List<AggregatedAssignment> = emptyList(),
    openLibrary: () -> Unit = {},
): List<HomeDayEntry> {
    val date = day.date
    if (day.eventCount == 0) {
        return listOf(HomeDayEntry(key = "home-day-empty@$date", kind = HomeDayEntryKind.EMPTY, gap = 12.dp))
    }
    var seq = 0
    val rawEvents = buildList {
        day.exams.forEach { exam ->
            val courseName = displayScheduleCourseName(exam.courseName).trim()
            add(
                SortableAgendaEvent(
                    item = AgendaEventItem(
                        AgendaEventKind.EXAM,
                        courseName,
                        team.bjtuss.bjtuselfservice.shared.domain.exam.displayExamTimeAndPlace(exam.examTimeAndPlace),
                        id = "exam-${exam.id}",
                        open = { openExams(exam) },
                    ),
                    tier = 0,
                    dueEpoch = null,
                    courseName = courseName,
                    title = courseName,
                    originalIndex = seq++,
                ),
            )
        }
        day.homeworkStarting.forEach { item ->
            val courseName = displayScheduleCourseName(item.courseName).trim()
            add(
                SortableAgendaEvent(
                    item = AgendaEventItem(
                        AgendaEventKind.HOMEWORK_START,
                        item.title,
                        courseName,
                        id = "homework-start-${item.stableKey()}",
                        open = { openHomework(item) },
                    ),
                    tier = 2,
                    dueEpoch = null,
                    courseName = courseName,
                    title = item.title.trim(),
                    originalIndex = seq++,
                ),
            )
        }
        day.homeworkDue.forEach { item ->
            val kind = AgendaEventKind.HOMEWORK_DEADLINE
            val status = kind.status(completion.homework(item))
            val courseName = displayScheduleCourseName(item.courseName).trim()
            add(
                SortableAgendaEvent(
                    item = AgendaEventItem(
                        kind,
                        item.title,
                        "$courseName · ${formatSchoolDeadline(item.endTime)}",
                        status,
                        id = "homework-due-${item.stableKey()}",
                        open = { openHomework(item) },
                    ),
                    tier = if (status == AgendaEventStatus.COMPLETED) 3 else 1,
                    dueEpoch = parseSchoolLocalDateTime(item.endTime)?.schoolEpochSeconds(),
                    courseName = courseName,
                    title = item.title.trim(),
                    originalIndex = seq++,
                ),
            )
        }
        day.bookReturns.forEach { book ->
            add(
                SortableAgendaEvent(
                    item = AgendaEventItem(
                        AgendaEventKind.BOOK_RETURN,
                        book.title,
                        "图书馆 · " + book.dueText(date.year),
                        AgendaEventStatus.PENDING,
                        id = "loan-${book.loanId}",
                        open = openLibrary,
                    ),
                    tier = 1,
                    dueEpoch = book.deadline.epochSeconds,
                    courseName = AgendaEventKind.BOOK_RETURN.label,
                    title = book.title,
                    originalIndex = seq++,
                ),
            )
        }
        day.manualDue.forEach { item ->
            val kind = AgendaEventKind.MANUAL_DEADLINE
            val status = kind.status(completion.manual(item))
            val courseName = displayScheduleCourseName(item.courseName).trim()
            add(
                SortableAgendaEvent(
                    item = AgendaEventItem(
                        kind,
                        item.title,
                        listOf(
                            courseName,
                            team.bjtuss.bjtuselfservice.shared.domain.homework.formatManualAssignmentDeadline(item.dueEpoch),
                        ).filter(String::isNotBlank).joinToString(" · "),
                        status,
                        id = "manual-${item.id}",
                        open = { openManual(item) },
                    ),
                    tier = if (status == AgendaEventStatus.COMPLETED) 3 else 1,
                    dueEpoch = item.dueEpoch,
                    courseName = courseName,
                    title = item.title.trim(),
                    originalIndex = seq++,
                ),
            )
        }
        day.phyVlabEvents.forEach { event ->
            val kind = event.agendaEventKind()
            val status = kind.status(completion.event(event))
            val presentation = event.homeDueEventText(assignments)
            val courseName = displayScheduleCourseName(presentation.courseName).trim()
            val title = presentation.title.trim().ifBlank { event.title.trim() }
            val dateText = formatPhyVlabAgendaDate(event, timeZone)
            val detail = listOf(courseName, dateText).filter(String::isNotBlank).joinToString(" · ")
            val tier = when (status) {
                AgendaEventStatus.PENDING -> 1
                AgendaEventStatus.ORDINARY -> 2
                AgendaEventStatus.COMPLETED -> 3
            }
            add(
                SortableAgendaEvent(
                    item = AgendaEventItem(
                        kind,
                        title,
                        detail,
                        status,
                        id = event.id,
                        open = { openPhyVlab(event) },
                    ),
                    tier = tier,
                    dueEpoch = event.dayTimestamp,
                    courseName = courseName,
                    title = title,
                    originalIndex = seq++,
                ),
            )
        }
    }
    // 首页截止项不分平台：未完成在上、已完成在下，各档内严格按截止时刻升序，同截止时刻按课程名 → 作业标题字典序。
    val events = rawEvents
        .sortedWith(
            compareBy<SortableAgendaEvent> { it.tier }
                .thenBy { if (it.tier == 1 || it.tier == 3) (it.dueEpoch ?: Long.MAX_VALUE) else 0L }
                .thenBy { if (it.tier == 1 || it.tier == 3) it.courseName else "" }
                .thenBy { if (it.tier == 1 || it.tier == 3) it.title else "" }
                .thenBy { it.originalIndex },
        )
        .map(SortableAgendaEvent::item)
    // 按手机日期归日的课程保留原北京发生日期，以便显示该日正确的当地时钟。
    val labs = homePhysicsLabOccurrencesOnLocalDate(schedule, date, timeZone)
    val courses = homeCourseOccurrencesOnLocalDate(schedule, date, timeZone)
    val entries = mutableListOf<HomeDayEntry>()
    val keyCounts = mutableMapOf<String, Int>()
    var gap = 12.dp
    fun addGroup(label: String?, items: List<AgendaEventItem>) {
        if (items.isEmpty()) return
        if (label != null) {
            entries += HomeDayEntry(key = "home-day-group@$date#$label", kind = HomeDayEntryKind.GROUP_HEADER, gap = gap, header = label)
            gap = 8.dp
        }
        items.forEachIndexed { index, item ->
            val baseKey = agendaEntryKey(item.kind, date, item.id)
            val occurrence = keyCounts[baseKey] ?: 0
            keyCounts[baseKey] = occurrence + 1
            entries += HomeDayEntry(
                // 上游重复返回同一条记录时，保留每行并给重复项分配独立的键。
                key = if (occurrence == 0) baseKey else "home-day-occurrence-$occurrence@$baseKey",
                kind = HomeDayEntryKind.EVENT,
                gap = gap,
                event = item,
                position = groupedCardPosition(index, items.size),
            )
            gap = ExpressiveSpacing.connection
        }
        gap = 12.dp
    }
    addGroup(null, events)
    addGroup("当天实验", labs.map { occurrence -> occurrence.agendaItem(AgendaEventKind.LAB, schedule, timeZone, openCourse) })
    addGroup("当天课表", courses.map { occurrence -> occurrence.agendaItem(AgendaEventKind.COURSE, schedule, timeZone, openCourse) })
    if (entries.isEmpty()) {
        entries += HomeDayEntry(key = "home-day-empty@$date", kind = HomeDayEntryKind.EMPTY, gap = 12.dp)
    }
    return entries
}

private fun HomeCourseOccurrence.agendaItem(
    kind: AgendaEventKind,
    schedule: HomeSchedulePresentation,
    timeZone: TimeZone,
    open: (HomeCourseOccurrence) -> Unit,
): AgendaEventItem {
    val (course, schoolDate) = this
    val time = (course.scheduleEventTime ?: course.classTimeRange(schedule.staggeredClassTimes))
        ?.let { displaySchoolClockText(it.replace('-', '–'), schoolDate, timeZone, markDayShift = false) }.orEmpty()
    val category = team.bjtuss.bjtuselfservice.shared.presentation.course.courseColorCategory(
        course, schedule.courseTypesByCode,
    )
    return AgendaEventItem(
        kind,
        if (kind == AgendaEventKind.LAB) {
            course.copy(courseName = course.courseName.removeSuffix("（实验）")).displayTitleWithTeacher()
        } else {
            course.displayTitleWithTeacher()
        },
        listOf(time, team.bjtuss.bjtuselfservice.shared.domain.course.displayCoursePlace(course.coursePlace))
            .filter(String::isNotBlank).joinToString(" · "),
        courseAccent = team.bjtuss.bjtuselfservice.shared.presentation.course.courseCategoryAccent(category),
        id = "$schoolDate/${course.courseLocationIndex}/course-${course.courseId}",
        open = { open(this) },
    )
}

/**
 * 当日日程条目：每个事件一条独立 Lazy item，保持组内连接缝隙与组间呼吸，
 * 切日时新旧条目按 [androidx.compose.foundation.lazy.LazyItemScope.animateItem] 淡入淡出。
 */
@Composable
private fun HomeDayEntryItem(entry: HomeDayEntry, canNavigate: () -> Boolean, onSwipeWeek: (Int) -> Unit, thresholdPx: Float) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .padding(top = entry.gap)
            .then(if (entry.kind == HomeDayEntryKind.GROUP_HEADER) Modifier else Modifier.agendaWeekSwipe(thresholdPx, onSwipeWeek)),
    ) {
        when (entry.kind) {
            HomeDayEntryKind.EVENT -> entry.event?.let { event ->
                AgendaEventRow(event, entry.position, canNavigate)
            }
            HomeDayEntryKind.GROUP_HEADER -> Text(entry.header, style = MaterialTheme.typography.titleSmall)
            HomeDayEntryKind.EMPTY -> HomeEmptyStatus("当天没有安排。", showMark = false)
        }
    }
}

/** 日详情区域左右滑动切周：沿用原来「在日详情上也能横滑换周」的手势。 */
private fun Modifier.agendaWeekSwipe(thresholdPx: Float, onSwipeWeek: (Int) -> Unit): Modifier =
    pointerInput(thresholdPx) {
        var totalDrag = 0f
        detectHorizontalDragGestures(
            onDragStart = { totalDrag = 0f },
            onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
            onDragEnd = {
                when {
                    totalDrag <= -thresholdPx -> onSwipeWeek(1)
                    totalDrag >= thresholdPx -> onSwipeWeek(-1)
                }
            },
            onDragCancel = { totalDrag = 0f },
        )
    }

/**
 * 首页周历与当日日程的全部 Lazy items：周历卡、日期标题、各条事件。
 * 事件以稳定业务键标识，事件密集日只组合视口内的条目。
 */
internal fun LazyListScope.homeAgendaItems(
    host: HomeAgendaHost,
    projection: HomeWeekProjection,
    entries: List<HomeDayEntry>,
    selectedSlot: AcademicWeekSlot,
    selectedDate: LocalDate,
    homework: List<Homework>,
    exams: List<ExamSchedule>,
    phyVlabEvents: List<PhyVlabEvent>,
    isLoading: Boolean,
    animateEntries: Boolean,
    gapBefore: Dp,
    swipeThresholdPx: Float,
    weekScrollModifier: Modifier,
    onSelectWeek: (AcademicWeekSlot) -> Unit,
    onSelectDate: (AcademicWeekSlot, LocalDate) -> Unit,
    onSwipeWeek: (Int) -> Unit,
) {
    item(key = "home-week-card") {
        Box(Modifier.fillMaxWidth().padding(top = gapBefore).then(weekScrollModifier)) {
            HomeAgendaWeekCard(
                host = host,
                projection = projection,
                homework = homework,
                exams = exams,
                phyVlabEvents = phyVlabEvents,
                isLoading = isLoading,
                onSelectWeek = onSelectWeek,
                onSelectDate = onSelectDate,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    item(key = "home-day-header") {
        Text(
            "${shortDate(selectedDate)} · ${weekdayName(selectedDate)}",
            modifier = Modifier.fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 12.dp)
                .agendaWeekSwipe(swipeThresholdPx, onSwipeWeek),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
    items(items = entries, key = { it.key }) { entry ->
        // 数据源逐项回包时直接更新位置，避免一屏项目反复动画并重算无障碍边界。
        Box(if (animateEntries) Modifier.animateItem() else Modifier) {
            HomeDayEntryItem(
                entry = entry,
                canNavigate = { host.selection.swipeTargetPage == null },
                onSwipeWeek = onSwipeWeek,
                thresholdPx = swipeThresholdPx,
            )
        }
    }
}

@Composable
private fun rememberHomeDayEntries(
    day: HomeAgendaDay,
    timeZone: TimeZone,
    assignments: List<AggregatedAssignment>,
    onOpenHomeworkDetail: (Homework) -> Unit,
    onOpenExams: (ExamSchedule) -> Unit,
    onOpenPhyVlab: (PhyVlabEvent) -> Unit,
    onOpenManual: (ManualAssignment) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenCourse: (HomeCourseOccurrence) -> Unit,
): List<HomeDayEntry> {
    val schedule = LocalHomeSchedule.current
    val completion = LocalHomeAgendaCompletion.current
    // 回调只通过 rememberUpdatedState 读取，日程条目不会因为壳层重建 lambda 而重算。
    val openHomework by rememberUpdatedState(onOpenHomeworkDetail)
    val openExams by rememberUpdatedState(onOpenExams)
    val openPhyVlab by rememberUpdatedState(onOpenPhyVlab)
    val openManual by rememberUpdatedState(onOpenManual)
    val openLibrary by rememberUpdatedState(onOpenLibrary)
    val openCourse by rememberUpdatedState(onOpenCourse)
    return remember(day, timeZone, schedule, completion, assignments) {
        homeDayEntries(
            day = day,
            timeZone = timeZone,
            completion = completion,
            schedule = schedule,
            openHomework = { openHomework(it) },
            openExams = { openExams(it) },
            openPhyVlab = { openPhyVlab(it) },
            openManual = { openManual(it) },
            openLibrary = { openLibrary() },
            openCourse = { openCourse(it) },
            assignments = assignments,
        )
    }
}

@Composable
private fun HomeWeekNavigationControls(
    previousWeek: AcademicWeekSlot?,
    nextWeek: AcademicWeekSlot?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HomeWeekNavigationButton(
            label = "‹",
            contentDescription = previousWeek?.description() ?: "没有更早的教学周",
            enabled = previousWeek != null,
            onClick = onPrevious,
        )
        HomeWeekNavigationButton(
            label = "›",
            contentDescription = nextWeek?.description() ?: "没有更晚的教学周",
            enabled = nextWeek != null,
            onClick = onNext,
        )
    }
}

private fun AcademicWeekSlot.description(): String = teachingWeek?.let { "切换到第${it}教学周" }
    ?: "切换到非教学周"

@Composable
private fun HomeWeekNavigationButton(
    label: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(34.dp)
            .semantics { this.contentDescription = contentDescription },
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
        }
    }
}

internal fun LibraryReminder.homeBookReturns(): List<HomeBookReturn> = currentLoans.mapNotNull { loan ->
    if (loan.isReturned) return@mapNotNull null
    val date = loan.dueDateOrNull ?: return@mapNotNull null
    val raw = loan.dueDate.trim()
    // 非 10 位且解析不了的时间文本（如带时区偏移的完整时间串）按纯日期全天处理，不能把整条借阅丢掉。
    val time = if (raw.length == 10) null else parseSchoolLocalDateTime(raw)?.time
    HomeBookReturn(loan.loanId, loan.title.trim().ifBlank { "未命名图书" }, date, time)
}

private fun HomeBookReturn.dueText(currentYear: Int): String {
    val year = if (date.year == currentYear) "" else "${date.year}年"
    val clock = time?.let { " " + it.toString().take(5) }.orEmpty()
    return "$year${shortDate(date)}$clock · 周${weekdayShortName(date)}"
}

/** 首页临近截止提醒的一行：作业和应还图书按截止时间合并排序。 */
internal data class DueSoonSummaryItem(
    val sortKey: Long,
    val courseName: String,
    val title: String,
    val source: AssignmentSource?,
    val dueText: String,
    /** 点按该行要打开的二级详情；不同来源各自回到自己的详情页。 */
    val target: DueSoonTarget,
)

internal sealed interface DueSoonTarget {
    data class HomeworkItem(val homework: Homework) : DueSoonTarget
    data class EventItem(val event: PhyVlabEvent) : DueSoonTarget
    data class ManualItem(val manual: ManualAssignment) : DueSoonTarget
    data object Library : DueSoonTarget
}

internal fun dueSoonSummaryItems(
    homework: List<Homework>,
    events: List<PhyVlabEvent>,
    currentYear: Int,
    manual: List<ManualAssignment> = emptyList(),
    assignments: List<AggregatedAssignment> = emptyList(),
    books: List<HomeBookReturn> = emptyList(),
): List<DueSoonSummaryItem> {
    val bookItems = books.map { book ->
        DueSoonSummaryItem(
            sortKey = book.deadline.epochSeconds,
            courseName = AgendaEventKind.BOOK_RETURN.label,
            title = book.title,
            source = null,
            dueText = book.dueText(currentYear),
            target = DueSoonTarget.Library,
        )
    }
    val manualItems = manual.map { item ->
        DueSoonSummaryItem(
            sortKey = item.dueEpoch,
            courseName = item.courseName.trim().ifBlank { "其他" },
            title = item.title,
            source = AssignmentSource.MANUAL,
            dueText = formatHomeDeadline(item.dueEpoch, currentYear),
            target = DueSoonTarget.ManualItem(item),
        )
    }
    val homeworkItems = homework.map { item ->
        val dueEpoch = parseSchoolLocalDateTime(item.endTime)?.schoolEpochSeconds()
        DueSoonSummaryItem(
            sortKey = dueEpoch ?: Long.MAX_VALUE,
            courseName = displayScheduleCourseName(item.courseName).trim().ifBlank { "其他" },
            title = item.title,
            source = AssignmentSource.COURSE_PLATFORM,
            dueText = dueEpoch?.let { formatHomeDeadline(it, currentYear) } ?: "未指定",
            target = DueSoonTarget.HomeworkItem(item),
        )
    }
    val eventItems = events.map { event ->
        val presentation = event.homeDueEventText(assignments)
        DueSoonSummaryItem(
            sortKey = event.dayTimestamp,
            courseName = presentation.courseName.trim().ifBlank { "其他" },
            title = presentation.title.trim().ifBlank { event.title },
            source = if (event.id.startsWith("citel-")) AssignmentSource.CITEL else AssignmentSource.PHYVLAB,
            dueText = formatHomeDeadline(event.dayTimestamp, currentYear),
            target = DueSoonTarget.EventItem(event),
        )
    }
    return (homeworkItems + eventItems + manualItems + bookItems).sortedWith(
        compareBy(DueSoonSummaryItem::sortKey)
            .thenBy { displayScheduleCourseName(it.courseName).trim() }
            .thenBy { it.title.trim() },
    )
}

private data class HomeDueEventText(val courseName: String, val title: String)

/** 物理在线活动标题自带课程名；CITEL 事件只带任务名，课程名从聚合作业补回。 */
private fun PhyVlabEvent.homeDueEventText(assignments: List<AggregatedAssignment>): HomeDueEventText {
    if (id.startsWith("citel-")) {
        val taskId = id.substringAfterLast('-').toIntOrNull()
        val task = assignments.firstNotNullOfOrNull { assignment ->
            assignment.citel?.takeIf { candidate ->
                taskId != null && candidate.id == taskId && (eventUrl == null || candidate.url == eventUrl)
            }
        }
        val taskTitle = title.removePrefix("CITEL · ")
            .substringBefore(" · 截止")
            .substringBefore(" · 开始折扣")
            .substringBefore(" · 开始")
        return HomeDueEventText(task?.courseName.orEmpty(), taskTitle.ifBlank { title })
    }
    val activity = eventUrl?.let { url ->
        assignments.firstNotNullOfOrNull { it.physical?.takeIf { candidate -> candidate.activityUrl == url } }
    }
    val activitySplit = if (id.startsWith("activity-")) {
        title.split(" · ", limit = 2).takeIf { it.size == 2 }
    } else {
        null
    }
    val resolvedCourse = activity?.courseName ?: activitySplit?.get(0).orEmpty()
    val resolvedTitle = activitySplit?.get(1)
        ?: resolvedCourse.takeIf { it.isNotBlank() }?.let { course ->
            title.removePrefix("$course · ").takeIf { it != title }
        }
        ?: title
    return HomeDueEventText(
        courseName = resolvedCourse,
        title = resolvedTitle,
    )
}

internal fun agendaDayDescription(date: LocalDate, isToday: Boolean, selected: Boolean, marks: AgendaWeekMarks): String =
    buildList {
        add("${shortDate(date)}${weekdayName(date)}")
        if (isToday) add("今天")
        if (selected) add("已选")
        add("待完成 ${marks.pendingHomework} 项")
        add("已完成 ${marks.submittedHomework} 项")
        if (marks.courses > 0) add("课程 ${marks.courses} 节")
        if (marks.labs > 0) add("实验 ${marks.labs} 项")
        if (marks.exams > 0) add("考试 ${marks.exams} 项")
        if (marks.startingHomework > 0) add("${AgendaEventKind.HOMEWORK_START.label} ${marks.startingHomework} 项")
    }.joinToString("，")

@Composable
internal fun AgendaDayCell(
    day: HomeAgendaDay,
    selected: Boolean,
    isToday: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dateStyle: TextStyle = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
) {
    val colors = MaterialTheme.colorScheme
    val completion = LocalHomeAgendaCompletion.current
    val marks = remember(day, completion) {
        agendaWeekMarks(day, completion::homework, completion::event, completion::manual)
    }
    // 未选中日期格不铺灰砖块：星期与数字在 contentCard 上通透呼吸，
    // 只有「今天」与「选中」才出现柔和的大圆角胶囊（悬停/按压时微柔显示）。
    val filled = selected || isToday
    val cellColor = when {
        selected -> colors.primaryContainer
        isToday -> colors.secondaryContainer
        else -> Color.Transparent
    }
    val ink = when {
        selected -> colors.onPrimaryContainer
        isToday -> colors.onSecondaryContainer
        else -> colors.onSurface
    }
    // 语义色按实际绘制背景求解：未选中格画在 contentCard 上。
    val surfaceBackground = if (filled) cellColor else colors.contentCard
    val semanticColors = monetSemanticColors(surfaceBackground)
    val pendingBadge = remember(surfaceBackground, semanticColors.deadline.mark) {
        pendingBadgeColors(surfaceBackground, semanticColors.deadline.mark)
    }
    val interaction = remember { MutableInteractionSource() }
    // 圆角固定：选中只换柔色底与文字色。上一版按「选中 / 按压 / 常态」动画切圆角，
    // 点一下就能看到边角缩一下再弹回来，像在抖。
    val shape = RoundedCornerShape(ExpressiveCorners.agendaDay)
    // 大字号时把日期格两侧的留白让给数量和绿勾，仍在格内居中。
    val sidePadding = if (LocalDensity.current.fontScale > 1f) 0.dp else 3.dp
    Box(
        modifier.heightIn(min = ExpressiveSpacing.touchTarget)
            .semantics { contentDescription = agendaDayDescription(day.date, isToday, selected, marks) }
            .selectable(selected, interaction, indication = null, role = Role.RadioButton, onClick = onClick),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .expressivePress(interaction, shape, ExpressivePressSize.CONTROL, ink = ink)
                .background(cellColor, shape)
                .clearAndSetSemantics {}.padding(horizontal = sidePadding, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(if (isToday) "今" else weekdayShortName(day.date), style = MaterialTheme.typography.labelSmall, color = ink)
            Text(day.date.day.toString(), style = dateStyle, color = ink, maxLines = 1, softWrap = false)
            AgendaDayMarks(
                pendingCount = marks.pendingHomework,
                completed = marks.submittedHomework > 0,
                pendingBadge = pendingBadge,
                checkColor = semanticColors.submitted.mark,
            )
            Row(Modifier.height(5.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (marks.courses > 0) AgendaDot(semanticColors.course.mark)
                if (marks.labs > 0) AgendaDot(semanticColors.lab.mark)
                if (marks.exams > 0) AgendaDot(semanticColors.exam.mark)
                if (marks.startingHomework > 0) AgendaDot(semanticColors.starting.mark)
            }
        }
    }
}

internal fun formatAgendaPendingCount(pendingCount: Int): String =
    if (pendingCount > 99) "99+" else pendingCount.toString()

/** 日期格底部一组标记的横向排布（红数字胶囊 + 绿勾），单位 px。 */
internal data class AgendaMarksPlacement(val capsuleX: Int, val checkX: Int)

/**
 * 红色数字胶囊与绿勾的居中规则：
 * - 两者都在（有截止、已完成）：按「胶囊 + 间距 + 绿勾」整体宽度居中，绿勾接在胶囊右侧；
 * - **只有绿勾**（已完成、无待完成）：绿勾自己居中；
 * - **只有红数字胶囊**：胶囊自己居中。
 */
internal fun agendaMarksPlacement(width: Int, capsuleWidth: Int?, checkWidth: Int, gap: Int): AgendaMarksPlacement {
    val capsule = capsuleWidth ?: 0
    val check = if (checkWidth > 0) checkWidth else 0
    val groupWidth = when {
        capsuleWidth != null && check > 0 -> capsule + gap + check
        capsuleWidth != null -> capsule
        else -> check
    }
    val startX = ((width - groupWidth) / 2).coerceAtLeast(0)
    return AgendaMarksPlacement(
        capsuleX = startX,
        checkX = if (capsuleWidth != null && check > 0) startX + capsule + gap else startX,
    )
}

/**
 * 日期格的未完成截止数量微胶囊与完成绿勾。
 *
 * 标记行随字号增高，最小 14.dp，空日期保留相同高度。窄屏列宽受限且同时含 3 字符 + 绿勾时
 * 先收紧间距至 2.dp，仍超宽才让出绿勾，确保数字胶囊不折行、不溢出列宽。
 */
@Composable
private fun AgendaDayMarks(
    pendingCount: Int,
    completed: Boolean,
    pendingBadge: PendingBadgeColors,
    checkColor: Color,
) {
    val hasPending = pendingCount > 0
    val badgeHeight = with(LocalDensity.current) { 14.sp.toDp().coerceAtLeast(14.dp) }
    val rowModifier = Modifier.fillMaxWidth().height(badgeHeight)
    if (!hasPending && !completed) {
        Spacer(rowModifier)
        return
    }
    Layout(
        modifier = rowModifier,
        content = {
            if (hasPending) AgendaPendingBadge(pendingCount, pendingBadge, badgeHeight)
            if (completed) AgendaCheck(checkColor)
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        var index = 0
        val badgeMeasurable = if (hasPending) measurables[index++] else null
        val checkMeasurable = if (completed) measurables[index] else null
        val preferredGap = 3.dp.roundToPx()
        val tightGap = 2.dp.roundToPx()
        val badgePlaceable = badgeMeasurable?.measure(constraints.copy(minWidth = 0))
        val measuredCheck = checkMeasurable?.measure(androidx.compose.ui.unit.Constraints())
        val (checkPlaceable, gap) = when {
            measuredCheck == null -> null to preferredGap
            badgePlaceable == null -> measuredCheck to preferredGap
            badgePlaceable.width + preferredGap + measuredCheck.width <= width -> measuredCheck to preferredGap
            badgePlaceable.width + tightGap + measuredCheck.width <= width -> measuredCheck to tightGap
            else -> null to preferredGap
        }
        val placement = agendaMarksPlacement(
            width = width,
            capsuleWidth = badgePlaceable?.width,
            checkWidth = checkPlaceable?.width ?: 0,
            gap = gap,
        )
        layout(width, constraints.maxHeight) {
            badgePlaceable?.placeRelative(placement.capsuleX, (constraints.maxHeight - badgePlaceable.height) / 2)
            checkPlaceable?.placeRelative(placement.checkX, (constraints.maxHeight - checkPlaceable.height) / 2)
        }
    }
}

@Composable
private fun AgendaPendingBadge(pendingCount: Int, colors: PendingBadgeColors, badgeHeight: Dp) {
    val text = formatAgendaPendingCount(pendingCount)
    val horizontalPadding = if (text.length >= 3 || badgeHeight > 14.dp) 3.dp else 4.dp
    val borderModifier = colors.border?.let { stroke ->
        Modifier.border(0.5.dp, stroke, ExpressiveCorners.capsule)
    } ?: Modifier
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = maxOf(18.dp, badgeHeight))
            .background(colors.fill, ExpressiveCorners.capsule)
            .then(borderModifier)
            .padding(horizontal = horizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = colors.content,
            // 极大字号下仅在「99+」横向放不下时收紧数字，保留完整计数。
            autoSize = if (text.length >= 3 && badgeHeight > 14.dp) {
                TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = 9.5.sp, stepSize = 0.25.sp)
            } else null,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                lineHeight = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both,
                ),
            ),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun AgendaDot(color: Color) {
    Canvas(Modifier.size(5.dp)) { drawCircle(color) }
}

@Composable
private fun AgendaCheck(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(10.dp)) {
        val elbow = Offset(size.width * .42f, size.height * .74f)
        drawLine(color, Offset(size.width * .12f, size.height * .47f), elbow, 1.8.dp.toPx(), StrokeCap.Round)
        drawLine(color, elbow, Offset(size.width * .88f, size.height * .24f), 1.8.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
internal fun AgendaCourseIcon(tint: Color, modifier: Modifier = Modifier) {
    // 纯装饰小图标：旁边始终有「课程/正在上课」文字标签，读屏不重复报“课程”。
    Canvas(modifier.size(24.dp)) {
        val scale = size.width / 24f
        val outline = Path().apply {
            moveTo(12f * scale, 5f * scale)
            cubicTo(9f * scale, 3f * scale, 5f * scale, 3f * scale, 2f * scale, 4f * scale)
            lineTo(2f * scale, 20f * scale)
            cubicTo(5f * scale, 19f * scale, 9f * scale, 19f * scale, 12f * scale, 21f * scale)
            cubicTo(15f * scale, 19f * scale, 19f * scale, 19f * scale, 22f * scale, 20f * scale)
            lineTo(22f * scale, 4f * scale)
            cubicTo(19f * scale, 3f * scale, 15f * scale, 3f * scale, 12f * scale, 5f * scale)
            close()
        }
        drawPath(outline, tint, style = Stroke(1.8f * scale))
        drawLine(tint, Offset(12f * scale, 5f * scale), Offset(12f * scale, 21f * scale), 1.8f * scale)
        for (y in listOf(8f, 11f, 14f)) {
            drawLine(tint, Offset(15f * scale, y * scale), Offset(20f * scale, (y - 1f) * scale), scale)
        }
    }
}

internal enum class AgendaEventKind(val label: String, val semanticRole: SemanticRole) {
    HOMEWORK_START("作业开始", SemanticRole.STARTING),
    HOMEWORK_DEADLINE("截止", SemanticRole.DEADLINE),
    MANUAL_DEADLINE("手动截止", SemanticRole.DEADLINE),
    BOOK_RETURN("归还所需图书", SemanticRole.DEADLINE),
    CITEL_START("CITEL开始", SemanticRole.STARTING),
    CITEL_DISCOUNT("折扣开始", SemanticRole.STARTING),
    CITEL_DEADLINE("CITEL截止", SemanticRole.DEADLINE),
    PHYSICS_START("物理开始", SemanticRole.STARTING),
    PHYSICS_DEADLINE("物理截止", SemanticRole.DEADLINE),
    EXAM("考试", SemanticRole.EXAM),
    LAB("实验", SemanticRole.LAB),
    COURSE("课程", SemanticRole.COURSE),
}

internal enum class AgendaEventStatus { ORDINARY, PENDING, COMPLETED }

internal fun AgendaEventKind.status(completed: Boolean): AgendaEventStatus = when {
    semanticRole != SemanticRole.DEADLINE && this != AgendaEventKind.CITEL_DISCOUNT -> AgendaEventStatus.ORDINARY
    completed -> AgendaEventStatus.COMPLETED
    else -> AgendaEventStatus.PENDING
}

internal fun PhyVlabEvent.agendaEventKind(): AgendaEventKind = when (kind) {
    PhyVlabEventKind.DISCOUNT -> AgendaEventKind.CITEL_DISCOUNT
    PhyVlabEventKind.START -> if (id.startsWith("citel-")) AgendaEventKind.CITEL_START else AgendaEventKind.PHYSICS_START
    PhyVlabEventKind.DEADLINE -> if (id.startsWith("citel-")) AgendaEventKind.CITEL_DEADLINE else AgendaEventKind.PHYSICS_DEADLINE
}

internal data class AgendaEventItem(
    val kind: AgendaEventKind,
    val title: String,
    val detail: String,
    val status: AgendaEventStatus = AgendaEventStatus.ORDINARY,
    val courseAccent: Color? = null,
    /** 业务身份（作业 / 考试 / 案例 / 课程 id），与种类和日期一起组成 Lazy item 的稳定键。 */
    val id: String = "",
    val open: () -> Unit,
)
@Composable
private fun AgendaEventRow(item: AgendaEventItem, position: GroupedCardPosition, canNavigate: () -> Boolean) {
    val colors = MaterialTheme.colorScheme
    // 日程条目已拆为外层 LazyColumn 直接落在 pageCanvas 上的独立行，使用明亮 contentCard 保持清晰层次。
    val background = colors.contentCard
    val typeTone = rememberSemanticTone(item.kind.semanticRole, background)
    val completed = item.status == AgendaEventStatus.COMPLETED
    val description = remember(item.kind, item.title, item.detail, completed) {
        listOf(item.kind.label, if (completed) "已完成" else "", item.title, item.detail)
            .filter(String::isNotBlank).joinToString("，")
    }
    GroupedCardRow(
        position,
        modifier = Modifier.semantics { contentDescription = description },
        enabled = canNavigate(),
        color = background,
        onClick = { if (canNavigate()) item.open() },
    ) {
        // 行本身保留完整读屏说明与点击动作，绘制用的标签无需各占一个无障碍节点。
        Column(
            Modifier.fillMaxWidth().clearAndSetSemantics {}.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (item.kind == AgendaEventKind.COURSE) AgendaCourseIcon(item.courseAccent ?: typeTone.mark)
                    Text(item.kind.label, color = typeTone.text, style = MaterialTheme.typography.labelLargeEmphasized)
                }
                if (completed) {
                    val tone = rememberSemanticTone(SemanticRole.SUBMITTED, background)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        AgendaCheck(tone.mark)
                        Text("已完成", color = tone.text, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (item.detail.isNotBlank()) Text(item.detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

private fun weekdayShortName(date: LocalDate): String =
    listOf("一", "二", "三", "四", "五", "六", "日")[date.dayOfWeek.isoDayNumber - 1]

private fun weekdayName(date: LocalDate): String = "星期${weekdayShortName(date)}"

private fun formatPhyVlabAgendaDate(event: PhyVlabEvent, timeZone: TimeZone): String {
    // 由作业截止生成的事件（物理在线活动、CITEL）：零点截止显示为前一天 24:00，与它所在的日程日一致。
    // 带真实时刻的事件按手机时区显示；Moodle 日历格子的日期标记仍按北京时间那天。
    val zone = if (phyVlabEventHasInstant(event)) timeZone else SchoolTimeZone
    if (event.kind == PhyVlabEventKind.DEADLINE || event.kind == PhyVlabEventKind.DISCOUNT) {
        val shown = deadlineDisplay(Instant.fromEpochSeconds(event.dayTimestamp).toLocalDateTime(zone))
        return "${shown.date} ${shown.clock} · ${shown.date.dayOfWeek.chineseLabel()}"
    }
    if (Regex("·\\s*周[一二三四五六日]").containsMatchIn(event.dateText)) return event.dateText
    val weekday = runCatching {
        Instant.fromEpochSeconds(event.dayTimestamp)
            .toLocalDateTime(zone)
            .date
    }.getOrNull()?.let { date -> "周${weekdayShortName(date)}" }
    return if (weekday == null || event.dateText.isBlank()) {
        event.dateText
    } else {
        "${event.dateText} · $weekday"
    }
}

private fun shortDate(date: LocalDate): String = "${date.month.ordinal + 1}月${date.day}日"

internal fun meaningfulHomeChanges(changes: List<HomeChangeRecord>): List<HomeChangeRecord> =
    changes.filterNot { it.kind == DataChangeKind.MODIFIED && it.beforeDetail == it.afterDetail }

@Composable
internal fun HomeChangeFeedSection(
    changes: List<HomeChangeRecord>,
    onSelectDomain: (HomeChangeDomain) -> Unit,
    onClearAll: () -> Unit,
) {
    // 过滤历史误报：原/现文案完全相同的「修改」不算变动。
    val meaningful = meaningfulHomeChanges(changes)
    if (meaningful.isEmpty()) return
    val domains = meaningful.groupBy(HomeChangeRecord::domain)
    val visibleDomains = HomeChangeDomain.entries.filter { it in domains }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ExpressiveSpacing.connection)) {
        GroupedCardRow(GroupedCardPosition.FIRST, color = MaterialTheme.colorScheme.contentCard) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("数据变动", style = MaterialTheme.typography.titleMedium)
                    Text("${meaningful.size} 项未读", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = onClearAll) { Text("全部标记已读") }
            }
        }
        visibleDomains.forEachIndexed { index, domain ->
            ChangeDomainRow(domain, domains.getValue(domain), groupedCardPosition(index + 1, visibleDomains.size + 1), onSelectDomain)
        }
    }
}

@Composable
private fun HomeChangeDialog(
    domain: HomeChangeDomain,
    changes: List<HomeChangeRecord>,
    onDismiss: () -> Unit,
    onMarkRead: () -> Unit,
    onOpenRecord: (HomeChangeRecord) -> Unit,
) {
    ChangeRecordsSheet(
        title = "${domain.title}有更新",
        changes = changes,
        actionLabel = "标记已读",
        onAction = onMarkRead,
        onDismiss = onDismiss,
        onOpenRecord = onOpenRecord,
    )
}

/**
 * 变动明细弹层：首页各数据域与同步后的成绩变动共用，卡片样式一致。
 * iOS 主操作放进原生标题栏左侧，其它平台放底部按钮。
 */
@Composable
internal fun ChangeRecordsSheet(
    title: String,
    changes: List<HomeChangeRecord>,
    actionLabel: String,
    onAction: () -> Unit,
    onDismiss: () -> Unit,
    onOpenRecord: (HomeChangeRecord) -> Unit,
) {
    val isIos = currentPlatform().family == PlatformFamily.IOS
    val changeScrollState = rememberScrollState()
    val visible = changes.filterNot {
        it.kind == DataChangeKind.MODIFIED && it.beforeDetail == it.afterDetail && it.fields.isEmpty()
    }
    AppleSheet(
        onDismissRequest = onDismiss,
        title = title,
        confirmLabel = if (isIos) actionLabel else null,
        onConfirm = if (isIos) onAction else null,
        dismissLabel = if (isIos) null else "关闭",
    ) {
        if (isIos) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // iOS 26 标题栏的玻璃按钮比栏底更低，正文顶部让开它。
                    .padding(top = IosChangeSheetHeaderClearance)
                    .sheetBodyScroll(changeScrollState)
                    .sheetScrollContentPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HomeChangeDialogCards(visible, onOpenRecord)
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp)
                        .verticalScroll(changeScrollState)
                        .desktopTouchScroll(changeScrollState)
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HomeChangeDialogCards(visible, onOpenRecord)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.bottomSystemBars)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(onClick = onAction) { Text(actionLabel) }
                }
            }
        }
    }
}

/**
 * 正文视口本来就从原生标题栏底边开始；iOS 26 的玻璃按钮比栏底再低约 8pt，
 * 只需让出这一截，正文就不会滑到按钮底下。
 */
private val IosChangeSheetHeaderClearance = 12.dp

@Composable
private fun HomeChangeDialogCards(
    visible: List<HomeChangeRecord>,
    onOpenRecord: (HomeChangeRecord) -> Unit,
) {
    if (visible.isEmpty()) {
        Text("检测到数量变化，点条目可打开详情。")
    } else {
        visible.forEach { change ->
            ChangeDetailCard(change, onClick = { onOpenRecord(change) })
        }
    }
}

private fun openHomeChangeRecord(
    record: HomeChangeRecord,
    homework: List<Homework>,
    exams: List<ExamSchedule>,
    phyVlabEvents: List<PhyVlabEvent>,
    courses: List<Course>,
    onOpenHomeworkDetail: (Homework) -> Unit,
    onOpenExams: (ExamSchedule) -> Unit,
    onOpenPhyVlab: (PhyVlabEvent) -> Unit,
    onOpenCourse: (Course) -> Unit,
    onOpenChangeDomain: (HomeChangeDomain) -> Unit,
) {
    when (record.domain) {
        HomeChangeDomain.HOMEWORK -> matchHomeworkChange(record, homework)?.let(onOpenHomeworkDetail)
        HomeChangeDomain.EXAMS -> matchExamChange(record, exams)?.let(onOpenExams)
        HomeChangeDomain.PHYVLAB ->
            phyVlabEvents.firstOrNull { it.title == record.title }?.let(onOpenPhyVlab)
        HomeChangeDomain.COURSES ->
            courses.firstOrNull { it.courseName == record.title }?.let(onOpenCourse)
        HomeChangeDomain.GRADES -> Unit
        HomeChangeDomain.MANUAL_ASSIGNMENT -> onOpenChangeDomain(record.domain)
        HomeChangeDomain.CITEL, HomeChangeDomain.PHYSICS_LAB, HomeChangeDomain.PHYSICS_DEMO -> onOpenChangeDomain(record.domain)
    }
}

@Composable
private fun ChangeDomainRow(
    domain: HomeChangeDomain,
    changes: List<HomeChangeRecord>,
    position: GroupedCardPosition,
    onSelectDomain: (HomeChangeDomain) -> Unit,
) {
    GroupedCardRow(position, onClick = { onSelectDomain(domain) }) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(domain.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(changeCountSummary(changes), style = MaterialTheme.typography.bodySmall)
            Text("›", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
internal fun ChangeDetailCard(change: HomeChangeRecord, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChangeKindBadge(change.kind)
                Text(
                    change.title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                )
            }
            change.displayFields().forEach { field ->
                ChangeFieldDiffRow(field, change.kind)
            }
        }
    }
}

@Composable
private fun ChangeKindBadge(kind: DataChangeKind) {
    val scheme = MaterialTheme.colorScheme
    val (label, container, content) = when (kind) {
        DataChangeKind.ADDED -> Triple("新增", scheme.primary, scheme.onPrimary)
        DataChangeKind.MODIFIED -> Triple("变更", scheme.tertiary, scheme.onTertiary)
        DataChangeKind.DELETED -> Triple("删除", scheme.error, scheme.onError)
    }
    Surface(shape = RoundedCornerShape(6.dp), color = container, contentColor = content) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun ChangeFieldDiffRow(field: team.bjtuss.bjtuselfservice.shared.domain.home.HomeChangeField, kind: DataChangeKind) {
    val scheme = MaterialTheme.colorScheme
    val changed = field.before != field.after
    val pair = kind == DataChangeKind.MODIFIED
    val emphasize = when (kind) {
        DataChangeKind.MODIFIED -> changed
        DataChangeKind.ADDED, DataChangeKind.DELETED -> true
    }
    // 已提交、AC、截止延后这类利好变更用语义绿，和作业卡片“已提交”胶囊同一组色值。
    val favorable = pair && field.isFavorableChange()
    val semantics = monetSemanticColors()
    val background = when {
        kind == DataChangeKind.ADDED -> scheme.primaryContainer
        kind == DataChangeKind.DELETED -> scheme.errorContainer
        favorable -> semantics.submitted.container
        emphasize -> scheme.tertiaryContainer
        else -> Color.Transparent
    }
    val valueColor = when {
        kind == DataChangeKind.ADDED -> scheme.onPrimaryContainer
        kind == DataChangeKind.DELETED -> scheme.onErrorContainer
        favorable -> semantics.submitted.onContainer
        emphasize -> scheme.onTertiaryContainer
        else -> scheme.onSurface
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = background,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                field.label,
                modifier = Modifier.width(72.dp),
                style = MaterialTheme.typography.labelSmall,
                color = if (emphasize) valueColor else scheme.onSurfaceVariant,
            )
            Text(
                fieldValueText(field, kind, pair, changed),
                modifier = Modifier.weight(1f),
                style = if (emphasize) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                fontWeight = if (emphasize && pair) FontWeight.SemiBold else FontWeight.Normal,
                color = valueColor,
            )
        }
    }
}

private fun fieldValueText(
    field: team.bjtuss.bjtuselfservice.shared.domain.home.HomeChangeField,
    kind: DataChangeKind,
    pair: Boolean,
    changed: Boolean,
): String {
    fun shown(value: String) = value.ifBlank { "未填写" }
    return when {
        pair && changed -> "${shown(field.before)}  →  ${shown(field.after)}"
        kind == DataChangeKind.DELETED -> shown(field.before)
        else -> shown(field.after)
    }
}

private val DataChangeKind.label: String
    get() = when (this) {
        DataChangeKind.ADDED -> "新增"
        DataChangeKind.MODIFIED -> "变更"
        DataChangeKind.DELETED -> "删除"
    }

private fun changeCountSummary(changes: List<HomeChangeRecord>): String = buildList {
    DataChangeKind.entries.forEach { kind ->
        val count = changes.count { it.kind == kind }
        if (count > 0) add("${kind.label} $count")
    }
}.joinToString(" · ")

private fun HomeStatusFailure.message(hasCache: Boolean): String = when (this) {
    HomeStatusFailure.NETWORK -> if (hasCache) "网络不可用，正在显示上次状态。" else "无法连接 MIS 状态服务。"
    HomeStatusFailure.SESSION_EXPIRED -> if (hasCache) {
        "登录会话已失效，正在显示上次状态；请点击右上角刷新重试登录。"
    } else {
        "登录会话已失效，请点击右上角刷新重试登录。"
    }
    HomeStatusFailure.PARSE -> if (hasCache) "学校返回格式变化，正在显示上次状态。" else "无法读取学校返回的状态。"
    HomeStatusFailure.CACHE -> if (hasCache) "最新状态未能写入本地，仍显示上次状态。" else "无法保存最新状态。"
}
