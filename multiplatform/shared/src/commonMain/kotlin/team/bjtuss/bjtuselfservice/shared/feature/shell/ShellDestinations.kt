package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import team.bjtuss.bjtuselfservice.shared.feature.assignment.ADD_MANUAL_ASSIGNMENT_LABEL
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.datetime.toLocalDateTime
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeChangeDomain
import team.bjtuss.bjtuselfservice.shared.domain.homework.stableKey
import team.bjtuss.bjtuselfservice.shared.feature.assignment.*
import team.bjtuss.bjtuselfservice.shared.feature.citel.CitelDetailWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.classroom.ClassroomBuildingWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.classroom.ClassroomWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.classroomoccupancy.ClassroomOccupancyBuildingWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.classroomoccupancy.ClassroomOccupancyWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseCompactViewMode
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseScheduleContentSource
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseScheduleWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.courseware.CoursewareContentSource
import team.bjtuss.bjtuselfservice.shared.feature.courseware.CoursewareWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackScreen
import team.bjtuss.bjtuselfservice.shared.feature.courseware.player.PlaybackPlayerScreen
import team.bjtuss.bjtuselfservice.shared.feature.exam.ExamScheduleContentSource
import team.bjtuss.bjtuselfservice.shared.feature.exam.ExamScheduleDetailWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.exam.ExamScheduleWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.grade.GradeContentSource
import team.bjtuss.bjtuselfservice.shared.feature.grade.GradeWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSyncItemState
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.home.homeIdleStatusText
import team.bjtuss.bjtuselfservice.shared.feature.home.entryModeStatusText
import team.bjtuss.bjtuselfservice.shared.feature.homework.HomeworkContentSource
import team.bjtuss.bjtuselfservice.shared.feature.homework.HomeworkDetailWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.homework.HomeworkWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.homework.loadHomeworkDetailsWithRecovery
import team.bjtuss.bjtuselfservice.shared.feature.library.LibraryTab
import team.bjtuss.bjtuselfservice.shared.feature.library.LibraryWorkspace
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatEndpoints
import team.bjtuss.bjtuselfservice.shared.feature.libraryseat.LibrarySeatWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.mailbox.MailboxComposeScreen
import team.bjtuss.bjtuselfservice.shared.feature.mailbox.MailboxUiState
import team.bjtuss.bjtuselfservice.shared.feature.mailbox.MailboxWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.otherfunction.ReportCardDownloadWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.otherfunction.SCHOOL_CALENDAR_ARTICLE_URL
import team.bjtuss.bjtuselfservice.shared.feature.otherfunction.SchoolCalendarArticleWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.physicslab.PhysicsLabSettings
import team.bjtuss.bjtuselfservice.shared.feature.phyvlab.PhyVlabContentSource
import team.bjtuss.bjtuselfservice.shared.feature.phyvlab.PhyVlabDetailWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.phyvlab.PhyVlabWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsWorkspace
import team.bjtuss.bjtuselfservice.shared.logging.SyncTiming

@Composable
internal fun ShellDestination(
    ui: ShellUi,
    route: AppRoute,
    expanded: Boolean,
    modifier: Modifier,
) {
    val session = ui.session
    val data = rememberShellData(session, ui.sessionRecoveryInProgress, route = route)
    val platform = ui.platform
    val profile = session.profile
    val scope = ui.scope
    val navigator = ui.navigator
    val backStack = navigator.backStack
    val useNativeSecondaryRoutes = navigator.useNativeSecondaryRoutes
    val isPushedHostDestination = navigator.isPushedHostDestination
    val popBackStack: () -> Unit = navigator::pop
    val nativeNavigationEnabled = ui.chrome.nativeNavigationEnabled
    val entryLoggingIn = ui.entryLoggingIn
    val navigateToSection: (AppSection) -> Unit = ui.actions::navigateToSection
    val refresh: () -> Unit = ui.actions::refresh
    val refreshAssignmentSource: (AssignmentSource) -> Unit = ui.actions::refreshAssignmentSource
    val retryPhyVlabDetail: () -> Unit = ui.actions::retryPhyVlabDetail
    val openPhyVlabSettings: () -> Unit = ui.actions::openPhyVlabSettings
    val openExamDetail: (Int) -> Unit = ui.actions::openExamDetail
    val latestNavigateToSection = rememberUpdatedState<(AppSection) -> Unit> { navigateToSection(it) }
    val openScheduleFromHome = remember { { latestNavigateToSection.value(AppSection.SCHEDULE) } }
    val startMailboxComposeFromTopBar: () -> Unit = ui.actions::startMailboxCompose
    val onOpenNativeRoute: (String) -> Unit = ui.actions::openNativeRoute
    val onOpenExternalUrl = ui.chrome.onOpenExternalUrl
    val onLogout: () -> Unit = ui.actions::logout
    val reauthenticateSession = session.reauthenticateSession
    val fileGateway = ui.chrome.fileGateway
    val directoryGateway = ui.chrome.directoryGateway
    val systemCalendarGateway = ui.chrome.systemCalendarGateway
    val compactBottomNavSections = ui.chrome.navigationSections
    val gradeModel = session.gradeModel
    val gradeState = data.gradeState
    val courseScheduleModel = session.courseScheduleModel
    val courseState = data.courseState
    val scheduleStateWithEvents = data.scheduleStateWithEvents
    val examScheduleModel = session.examScheduleModel
    val examState = data.examState
    val homeworkModel = session.homeworkModel
    val homeworkState = data.homeworkState
    val coursewareModel = session.coursewareModel
    val coursewareState = data.coursewareState
    val classroomModel = session.classroomModel
    val classroomState = data.classroomState
    val classroomOccupancyModel = session.classroomOccupancyModel
    val classroomOccupancyState = data.classroomOccupancyState
    val mailboxModel = session.mailboxModel
    val mailboxState = data.mailboxState
    val mailboxReadyState = data.mailboxReadyState
    val mailboxMessageLoading = data.mailboxMessageLoading
    val mailboxUnread = data.mailboxUnread
    val mailboxInlineDetail = mailboxBackTarget(
        useNativeSecondaryRoutes = useNativeSecondaryRoutes,
        hasSelectedMessage = mailboxReadyState?.selectedMessage != null,
        isMessageLoading = mailboxReadyState?.isMessageLoading == true,
    ) == MailboxBackTarget.LIST
    val mailboxInlineCompose = !useNativeSecondaryRoutes &&
        (mailboxReadyState?.compose?.isLoading == true ||
            mailboxReadyState?.compose?.draft != null ||
            mailboxReadyState?.compose?.failure != null)
    val mailboxBack: () -> Unit = when {
        mailboxInlineCompose -> {
            { scope.launch { mailboxModel.cancelCompose() } }
        }
        mailboxInlineDetail -> mailboxModel::clearSelectedMessage
        else -> popBackStack
    }
    val phyVlabModel = session.phyVlabModel
    val phyVlabState = data.phyVlabState
    val phyVlabAccountState = data.phyVlabAccountState
    val phyVlabEnabled = data.phyVlabEnabled
    val physicsLabState = data.physicsLabState
    val physicsDemoState = data.physicsDemoState
    val physicsLabEnabled = data.physicsLabEnabled
    val citelEnabled = data.citelEnabled
    val citelState = data.citelState
    val citelEvents = data.citelEvents
    val settingsModel = session.settingsModel
    val settingsState = data.settingsState
    val homeModel = session.homeModel
    val homeState = data.homeState
    val flowerQuotes = homeModel.flowerQuotes
    val flowerQuoteState = flowerQuotes?.state?.collectAsState()?.value
    val flowerAiConfigured = settingsState.preferences.flowerAiEnabled && flowerQuoteState?.hasApiKey == true
    val publicDataSource = session.publicDataSource
    val publicDataState = publicDataSource?.state?.collectAsState()?.value
    val previewActivityTheme = team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataActivityTheme
        .fromWire(settingsState.activityThemePreviewId)
    val publicDataActivityView = team.bjtuss.bjtuselfservice.shared.feature.publicdata
        .rememberPublicDataActivityView(publicDataState, previewTheme = previewActivityTheme)
    val homeChangeFeed = session.homeChangeFeed
    val homeScheduleEvents = data.homeScheduleEvents
    val homeChanges = data.homeChanges
    val aggregatedAssignments = data.aggregatedAssignments
    val assignmentSync = data.assignmentSync
    val homeSyncItems = data.homeSyncItems
    val homeSyncFailureItems = data.homeSyncFailureItems
    val homeSyncInProgress = data.homeSyncInProgress
    val entryStatus = entryModeStatusText(data.entryMode)
    val otherFunctionModel = session.otherFunctionModel
    val libraryModel = session.libraryModel
    val libraryState = data.libraryState
    val librarySeatModel = session.librarySeatModel
    val librarySeatState = data.librarySeatState
    val libraryReminder = data.libraryReminder
    val staggeredClassTimes = data.staggeredClassTimes
    val remoteAgent = team.bjtuss.bjtuselfservice.shared.feature.settings.LocalRemoteAgentController.current
        ?: session.remoteAgent
    LaunchedEffect(remoteAgent, session) {
        session.lightSyncGeneration.drop(1).collect {
            remoteAgent?.requestLightSync(delayMillis = 0, minIntervalMillis = 30_000)
        }
    }
    LaunchedEffect(flowerQuotes, route) {
        if (route == AppSection.SETTINGS || route == FlowerQuotesSettingsRoute) {
            flowerQuotes?.initialize()
        }
        if (route == AppSection.HOME) {
            // 回到首页时按 15 分钟冷却与跨天判断静默检查远端，后台执行、不阻塞首帧。
            homeModel.refreshQuotesIfDue()
        }
    }
    LaunchedEffect(publicDataSource, route) {
        if (route == AppSection.HOME || route == AppSection.SETTINGS) publicDataSource?.refreshIfDue(scope)
    }
    LaunchedEffect(remoteAgent, route) {
        if (route in setOf(AppSection.ASSIGNMENTS, AppSection.HOMEWORK, AppSection.MANUAL_ASSIGNMENTS,
                AssignmentDetailRoute, ManualAssignmentDetailRoute, AppSection.PLAYBACK, PlaybackDetailRoute)) {
            remoteAgent?.requestLightSync(delayMillis = 0, minIntervalMillis = 45_000)
        }
    }
        ?: session.remoteAgent
    var homeTodayRequest by ui.view.homeTodayRequest
    var homeTodaySelected by ui.view.homeTodaySelected
    var homeSyncDialogVisible by ui.view.homeSyncDialogVisible
    var citelSyncDialogVisible by ui.view.citelSyncDialogVisible
    var aggregateSyncDialogVisible by ui.view.aggregateSyncDialogVisible
    var showCourseCalendarExport by ui.view.showCourseCalendarExport
    var classroomIntroBannerDismissed by ui.view.classroomIntroBannerDismissed
    val dismissClassroomIntroBanner: () -> Unit = {
        session.classroomIntroBannerDismissed = true
        classroomIntroBannerDismissed = true
    }
    val assignmentSearch = ui.view.assignmentSearch
    val manualAssignmentModel = session.manualAssignmentModel.also { model ->
        // 只读本机缓存，不访问网络；聚合模式也需要课表课程名作为课程选项。
        LaunchedEffect(model, route) {
            if (model != null && route in setOf(AppSection.ASSIGNMENTS, AssignmentDetailRoute,
                    AppSection.HOMEWORK, AppSection.MANUAL_ASSIGNMENTS, ManualAssignmentDetailRoute)) {
                courseScheduleModel.initialize(refreshFromNetwork = false)
            }
        }
    }
    val manualActions = rememberManualAssignmentActions(manualAssignmentModel, courseState.courses)
    val openPhyVlabCaptcha: (Boolean) -> Unit = ui.actions::openPhyVlabCaptcha
    val requestManualPhyVlabCaptcha: () -> Unit = ui.actions::requestManualPhyVlabCaptcha
    val refreshPhyVlabAfterLogin: () -> Unit = ui.actions::refreshPhyVlabAfterLogin
    val renderAssignmentMarkdownActions: @Composable (AssignmentSource) -> Unit = { source ->
        val selected = when (source) {
            AssignmentSource.COURSE_PLATFORM -> aggregateAssignments(listOfNotNull(homeworkState.selectedHomework), emptyList(), emptyList())
            AssignmentSource.PHYVLAB -> aggregateAssignments(emptyList(), listOfNotNull(phyVlabState.selectedActivity), emptyList())
            AssignmentSource.CITEL -> aggregateAssignments(emptyList(), emptyList(), listOfNotNull(citelState.selectedTask))
            AssignmentSource.MANUAL -> emptyList()
        }.singleOrNull()
        selected?.let { item ->
            // 紧凑端详情可能由原生容器另起组合，壳层的 CompositionLocal 不一定传得过去，这里显式提供。
            CompositionLocalProvider(
                team.bjtuss.bjtuselfservice.shared.feature.assignment.LocalAssignmentCompletionStore provides session.assignmentCompletionStore,
            ) {
                AssignmentMarkdownActions(item, fileGateway,
                    aggregateAssignmentMarkdown(item, homeworkState, phyVlabState, citelState))
            }
        }
    }

    val assignmentNavigation = session.assignmentNavigation
    val aggregateAssignmentsEnabled = data.settingsState.preferences.aggregateAssignments
    /**
     * 紧凑端详情承载方式：
     * - 桌面 / Android / iPad 等可拉伸窗口在页面内切换，拉宽窗口时原地展开为列表 + 详情分栏；
     * - iPhone 玻璃 TabBar 与被宿主 push 的页面没有可自绘返回顶栏，继续交给原生导航。
     */
    val inlineCompactDetailAllowed = !expanded && !navigator.nativeTabBarEnabled && !isPushedHostDestination

    // 首页跳转到某一级入口的详情时，先写完来源模型的选中，详情页/右栏才能立刻有内容。
    val selectAssignmentSource: (AggregatedAssignment) -> Unit = { item ->
        when (item.source) {
            AssignmentSource.MANUAL -> item.manual?.let { manualAssignmentModel?.select(it.id) }
            AssignmentSource.COURSE_PLATFORM -> item.homework?.let { homework ->
                val key = homework.stableKey()
                if (homeworkModel.state.value.selectedHomeworkKey != key) {
                    homeworkModel.selectHomework(key)
                    scope.launch { loadHomeworkDetailsWithRecovery(homeworkModel, key, reauthenticateSession) }
                }
            }
            AssignmentSource.PHYVLAB -> item.physical?.let(phyVlabModel::showActivityDetails)
            AssignmentSource.CITEL -> item.citel?.let { task -> session.citelModel?.showTask(task) }
        }
    }

    /**
     * 聚合开启时：首页任何来源的作业都收敛为「作业」页内的选中状态。
     * 原生紧凑壳再请求一次详情 push（归属「作业」，保留液态玻璃与系统侧滑返回）。
     */
    val openAggregatedAssignment: (AggregatedAssignment) -> Unit = { item ->
        selectAssignmentSource(item)
        assignmentNavigation.select(item.key)
        navigateToSection(AppSection.ASSIGNMENTS)
        // 目标页自己决定是页内展开还是交给宿主 push；这里只把「要看这条详情」的意图传过去。
        if (useNativeSecondaryRoutes) assignmentNavigation.requestNativeDetail()
    }

    /**
     * 聚合关闭时：来源详情仍回各自子应用。紧凑原生壳先把详情请求交给归属入口，
     * 由它在自己的导航栈里 push，避免落在首页栈上、侧栏/底栏高亮错位。
     */
    val openSourceAssignmentDetail: (AppRoute, String, AppSection) -> Unit = { detailRoute, routeId, section ->
        if (useNativeSecondaryRoutes) {
            session.pendingNativeDetailRouteId = routeId
            navigateToSection(section)
        } else {
            navigator.pushOrOpen(detailRoute, routeId)
        }
    }
    // 归属页面消费一次性 push 请求（只在确实由本页承载时才执行）。
    val pendingNativeDetailRouteId = session.pendingNativeDetailRouteId
    LaunchedEffect(pendingNativeDetailRouteId, route) {
        if (pendingNativeDetailRouteId != null && useNativeSecondaryRoutes) {
            val pendingRoute = pendingNativeDetailRouteId.toAppRoute()
            if (pendingRoute != null && navigator.sectionFor(pendingRoute) == route) {
                session.pendingNativeDetailRouteId = null
                onOpenNativeRoute(pendingNativeDetailRouteId)
            }
        }
    }

    val assignmentMarkdown: (AggregatedAssignment) -> String = { item ->
        aggregateAssignmentMarkdown(item, homeworkState, phyVlabState, citelState)
    }
    val aggregatedDetailHeader: @Composable (AggregatedAssignment) -> Unit = { item ->
        AssignmentMarkdownActions(item, fileGateway, assignmentMarkdown(item), showHeading = false)
    }
    /** 四类来源共用同一详情骨架；宽屏右栏由外层固定操作栏（header = null），窄屏把操作栏放进滚动内容。 */
    val aggregatedDetailBody: @Composable (AggregatedAssignment, Boolean, (@Composable () -> Unit)?) -> Unit =
        { item, inPane, header ->
            when (item.source) {
                AssignmentSource.MANUAL -> item.manual?.let { manual ->
                    ManualAssignmentDetailWorkspace(
                        item = manual,
                        model = manualAssignmentModel,
                        actions = manualActions,
                        expanded = inPane,
                        showIgnoreInBody = false,
                        headerContent = header,
                    )
                }
                AssignmentSource.COURSE_PLATFORM -> HomeworkDetailWorkspace(
                    model = homeworkModel,
                    fileGateway = fileGateway,
                    onReauthenticate = reauthenticateSession,
                    modifier = Modifier.fillMaxSize(),
                    headerContent = header,
                )
                AssignmentSource.PHYVLAB -> PhyVlabDetailWorkspace(
                    model = phyVlabModel,
                    fileGateway = fileGateway,
                    onOpenActivity = { url -> onOpenExternalUrl(upgradePhyVlabUrlToHttps(url)) },
                    onRetry = retryPhyVlabDetail,
                    modifier = Modifier.fillMaxSize(),
                    headerContent = header,
                )
                AssignmentSource.CITEL -> session.citelModel?.let { model ->
                    CitelDetailWorkspace(
                        model = model,
                        fileGateway = fileGateway,
                        onOpen = onOpenExternalUrl,
                        modifier = Modifier.fillMaxSize(),
                        directoryGateway = directoryGateway,
                        headerContent = header,
                    )
                }
            }
        }

    when (route) {
        AppSection.CAMPUS_CARD, AppSection.CAMPUS_NETWORK, AppSection.ELECTRICITY ->
            error("Campus shortcuts open a dialog without navigating")
        AppSection.HOME -> DestinationPage(
            title = AppSection.HOME.title,
            topBarActionLabel = "今".takeUnless { homeTodaySelected },
            onTopBarActionClick = { homeTodayRequest += 1 },
            expanded = expanded,
            refreshable = true,
            isRefreshing = homeSyncInProgress,
            topEdgeRefreshProgress = true,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            // 与成绩/课表一致：同步态并入顶栏右上胶囊，勿只留孤图标。
            // 首页聚合邮件/校园卡自身失败才写「同步失败」；作业等切片失败写「部分同步失败」，
            // 避免作业红条把整个首页说成全挂。
            idleStatusText = homeIdleStatusText(
                homeFailed = homeState.failure != null,
                hasWaitingSource = homeSyncItems.any { it.state == HomeSyncItemState.WAITING },
                homeworkFailed = homeworkState.failure != null,
                examFailed = examState.failure != null,
                courseFailed = courseState.failure != null,
                phyVlabFailed = (phyVlabEnabled &&
                    (phyVlabState.failure != null || phyVlabState.accountLoginRequired)) ||
                    (physicsLabEnabled && physicsLabState.failed) || (physicsDemoState.enabled && physicsDemoState.failed) || (citelState.enabled && citelState.failed),
                hasAnySource = homeworkState.source != null ||
                    examState.source != null ||
                    courseState.source != null ||
                    homeState.status != null ||
                    (phyVlabEnabled && (
                        phyVlabState.courses.isNotEmpty() ||
                            phyVlabState.agendaEvents.isNotEmpty()
                        )),
                entryMode = data.entryMode,
            ),
            onStatusClick = { homeSyncDialogVisible = true },
            syncFailureItems = homeSyncFailureItems,
            scrollUnderTopBar = true,
        ) {
            val homeToday = homeworkState.nowInstant.toLocalDateTime(team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone).date
            val homeSchedulePresentation = remember(courseState.courses, homeScheduleEvents,
                courseState.homeAcademicWeeks, courseState.currentWeek, homeToday, gradeState.courseTypesByCode, staggeredClassTimes) {
                team.bjtuss.bjtuselfservice.shared.feature.home.HomeSchedulePresentation(
                    courses = courseState.courses,
                    supplementalCourses = homeScheduleEvents,
                    academicWeeks = courseState.homeAcademicWeeks,
                    currentWeek = courseState.currentWeek,
                    today = homeToday,
                    courseTypesByCode = gradeState.courseTypesByCode,
                    staggeredClassTimes = staggeredClassTimes,
                    onOpenSchedule = openScheduleFromHome,
                )
            }
            val homeAgendaEvents = remember(phyVlabEnabled, phyVlabState.agendaEvents, citelEvents) {
                (if (phyVlabEnabled) phyVlabState.agendaEvents else emptyList()) + citelEvents
            }
            CompositionLocalProvider(
                team.bjtuss.bjtuselfservice.shared.feature.home.LocalHomeSchedule provides homeSchedulePresentation,
            ) {
                HomeWorkspace(
                    todayRequest = homeTodayRequest,
                    onTodaySelectedChanged = { homeTodaySelected = it },
                    model = homeModel,
                    platform = platform,
                    expanded = expanded,
                    mailboxUnread = mailboxUnread,
                    libraryReminder = libraryReminder.takeIf { libraryState.user != null },
                    onOpenLibrary = { navigateToSection(AppSection.LIBRARY) },
                    onOpenBookReturn = {
                        libraryModel.updateTab(LibraryTab.CURRENT)
                        navigateToSection(AppSection.LIBRARY)
                    },
                    holdNetwork = entryLoggingIn,
                    homework = homeworkState.homework,
                    exams = examState.exams,
                    phyVlabEvents = homeAgendaEvents,
                    reminderAssignments = aggregatedAssignments,
                    manualAssignments = data.manualAssignmentState.items,
                    // 与学校作业一致：点首页那条手动作业直接进入它自己的详情。
                    // 聚合开启时收敛到「作业」页内选中；关闭时回「手动作业」独立入口的详情。
                    onOpenManual = { manual ->
                        if (aggregateAssignmentsEnabled) {
                            openAggregatedAssignment(manual.asAggregatedAssignment())
                        } else {
                            manualAssignmentModel?.select(manual.id)
                            openSourceAssignmentDetail(
                                ManualAssignmentDetailRoute, MANUAL_ASSIGNMENT_DETAIL_ROUTE_ID, AppSection.MANUAL_ASSIGNMENTS,
                            )
                        }
                    },
                    currentWeek = courseState.currentWeek,
                    academicWeeks = courseState.homeAcademicWeeks,
                    // 已有带日期的本学期校历缓存时，先用它展示；后台仍会确认。
                    isWeekResolved = courseState.weekResolved || courseState.homeAcademicWeeks.isNotEmpty(),
                    hasCourseSchedule = courseState.hasHomeScheduleSnapshot,
                    now = homeworkState.now,
                    nowInstant = homeworkState.nowInstant,
                    timeZone = homeworkState.timeZone,
                    hasCachedAgenda = homeworkState.source != null || courseState.hasHomeScheduleSnapshot ||
                        examState.source != null,
                    isAgendaLoading = homeworkState.isLoading || examState.isLoading ||
                        courseState.isLoading || (phyVlabEnabled && phyVlabState.isLoading) || citelState.refreshing,
                    animateAgendaChanges = !homeSyncInProgress &&
                        homeSyncItems.none { it.state == HomeSyncItemState.SYNCING },
                    flowerQuotesEnabled = settingsState.preferences.flowerQuotesEnabled,
                    publicDataActivity = publicDataActivityView.activity,
                    publicDataActivityThemeApplied = publicDataActivityView.themeApplied,
                    onDismissPublicDataActivityTheme = { activityId ->
                        if (previewActivityTheme != null) {
                            settingsModel.setActivityThemePreview(null)
                        } else {
                            publicDataSource?.dismissActivityTheme(activityId)
                        }
                    },
                    onRestorePublicDataActivityTheme = { activityId ->
                        if (previewActivityTheme != null) {
                            settingsModel.setActivityThemePreview(previewActivityTheme.wireId)
                        } else {
                            publicDataSource?.restoreActivityTheme(activityId)
                        }
                    },
                    publicDataAnnouncements = publicDataState?.announcements.orEmpty(),
                    readAnnouncementIds = publicDataState?.readAnnouncementIds.orEmpty(),
                    onMarkAnnouncementRead = { key -> publicDataSource?.markAnnouncementRead(key) },
                    onMarkAnnouncementsRead = { keys -> publicDataSource?.markAnnouncementsRead(keys) },
                    onOpenExternalUrl = onOpenExternalUrl,
                    onOpenMailbox = { navigateToSection(AppSection.MAILBOX) },
                    onOpenHomework = { navigateToSection(AppSection.HOMEWORK) },
                    onOpenHomeworkDetail = { homework ->
                        val item = aggregateAssignments(listOf(homework), emptyList(), emptyList()).firstOrNull()
                        if (item != null) {
                            if (aggregateAssignmentsEnabled) {
                                openAggregatedAssignment(item)
                            } else {
                                selectAssignmentSource(item)
                                openSourceAssignmentDetail(HomeworkDetailRoute, HOMEWORK_DETAIL_ROUTE_ID, AppSection.HOMEWORK)
                            }
                        }
                    },
                    onOpenExams = { exam -> openExamDetail(exam.id) },
                    onOpenPhyVlab = { event ->
                        if (event.id.startsWith("citel-")) {
                            // 与作业/考试一致：直接定位该 CITEL 作业。
                            val taskId = event.id.substringAfterLast('-').toIntOrNull()
                            val task = citelState.tasks.firstOrNull { it.id == taskId }
                            val item = task?.let { aggregateAssignments(emptyList(), emptyList(), listOf(it)).firstOrNull() }
                            if (task != null && item != null && session.citelModel != null) {
                                if (aggregateAssignmentsEnabled) {
                                    openAggregatedAssignment(item)
                                } else {
                                    session.citelModel.showTask(task)
                                    openSourceAssignmentDetail(CitelDetailRoute, CITEL_DETAIL_ROUTE_ID, AppSection.CITEL)
                                }
                            } else {
                                navigateToSection(AppSection.CITEL)
                            }
                        } else {
                            // 首页事件可能来自任一物理在线课程；当前页 activities 只含所选课程。
                            val activity = phyVlabModel.findActivityForEvent(event)
                            val item = activity?.let { aggregateAssignments(emptyList(), listOf(it), emptyList()).firstOrNull() }
                            if (activity != null && item != null) {
                                if (aggregateAssignmentsEnabled) {
                                    openAggregatedAssignment(item)
                                } else {
                                    phyVlabModel.showActivityDetails(activity)
                                    openSourceAssignmentDetail(PhyVlabDetailRoute, PHYVLAB_DETAIL_ROUTE_ID, AppSection.PHYVLAB)
                                }
                            } else {
                                event.eventUrl?.let { onOpenExternalUrl(upgradePhyVlabUrlToHttps(it)) }
                            }
                        }
                    },
                    changes = homeChanges,
                    onClearAllChanges = { scope.launch { homeChangeFeed.clear() } },
                    onClearChangeDomain = { domain -> scope.launch { homeChangeFeed.clear(domain) } },
                    onOpenChangeDomain = { domain ->
                        if (domain == HomeChangeDomain.PHYSICS_DEMO) {
                            navigator.pushOrOpen(PhysicsDemoRoute, PHYSICS_DEMO_ROUTE_ID)
                        } else navigateToSection(domain.toAppSection(aggregateAssignmentsEnabled))
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        AppSection.GRADES -> DestinationPage(
            title = AppSection.GRADES.title,
            expanded = expanded,
            refreshable = true,
            isRefreshing = gradeState.isRefreshing,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
            // 与课表一致：同步态在顶栏右上，banner 内只放成绩摘要与筛选入口。
            idleStatusText = entryStatus ?: when {
                gradeState.failure != null -> "同步失败"
                gradeState.source == GradeContentSource.NETWORK -> "已同步"
                gradeState.source == GradeContentSource.CACHE -> "已同步"
                else -> "未同步"
            },
            onStatusClick = entryStatus?.let { { homeSyncDialogVisible = true } },
        ) {
            GradeWorkspace(
                state = gradeState,
                expanded = expanded,
                model = gradeModel,
                onRefresh = refresh,
                modifier = Modifier.fillMaxSize(),
            )
        }
        AppSection.SCHEDULE -> DestinationPage(
            title = AppSection.SCHEDULE.title,
            expanded = expanded,
            refreshable = true,
            isRefreshing = courseState.isRefreshing || examState.isRefreshing || physicsLabState.refreshing || physicsDemoState.refreshing,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            // 同步状态放在顶栏右上；有失败横幅时不要仍显示「已同步」。
            idleStatusText = entryStatus ?: when {
                courseState.failure != null -> "同步失败"
                courseState.source == CourseScheduleContentSource.NETWORK -> "已同步"
                courseState.source == CourseScheduleContentSource.CACHE -> "已同步"
                else -> "未同步"
            },
            // 离线/待登录时点状态查看同步详情；详情里有「前往登录页」出口。
            onStatusClick = entryStatus?.let { { homeSyncDialogVisible = true } },
            // 「添加到日历 / 导出」声明成文字 + 回调，好让系统导航栏能直接画它。
            topBarActionLabel = when {
                courseState.scheduleType == team.bjtuss.bjtuselfservice.shared.feature.course.CourseScheduleType.SELECTION -> "导出"
                systemCalendarGateway.isAvailable -> "添加到日历"
                else -> "导出"
            },
            onTopBarActionClick = { showCourseCalendarExport = true },
            // 固定周表仅缩小表格内部；按日列表通过滚动内容末尾避让胶囊。
            // 顶栏 underlap 暂不启用：按日列表视口被固定的摘要/模式/日期三段头挡在栏下，
            // 内容到不了栏后；硬上只会把三段头顶进状态栏。等表头随滚 redesign 再议。
            // 且关闭滚动过渡：栏后永远是纯色，过渡只会凭空闪一下。
            staticTopBar = true,
        ) {
            CourseScheduleWorkspace(
                state = scheduleStateWithEvents,
                courseTypesByCode = gradeState.courseTypesByCode,
                expanded = expanded,
                model = courseScheduleModel,
                fileGateway = fileGateway,
                systemCalendarGateway = systemCalendarGateway,
                showCalendarExportSheet = showCourseCalendarExport,
                onDismissCalendarExport = { showCourseCalendarExport = false },
                onRefresh = refresh,
                studentName = session.profile.name,
                modifier = Modifier.fillMaxSize().then(
                    if (courseState.compactViewMode == CourseCompactViewMode.WEEK)
                        Modifier.padding(bottom = LocalBottomBarClearance.current)
                    else Modifier,
                ),
            )
        }
        AppSection.EXAMS -> DestinationPage(
            title = AppSection.EXAMS.title,
            expanded = expanded,
            refreshable = true,
            isRefreshing = examState.isRefreshing,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
            // 与成绩/作业一致：同步态顶栏右上，banner 内放类型筛选入口。
            idleStatusText = entryStatus ?: when {
                examState.failure != null -> "同步失败"
                examState.source == ExamScheduleContentSource.NETWORK -> "已同步"
                examState.source == ExamScheduleContentSource.CACHE -> "已同步"
                else -> "未同步"
            },
            onStatusClick = entryStatus?.let { { homeSyncDialogVisible = true } },
        ) {
            ExamScheduleWorkspace(
                state = examState,
                expanded = expanded,
                model = examScheduleModel,
                fileGateway = fileGateway,
                systemCalendarGateway = systemCalendarGateway,
                onRefresh = refresh,
                modifier = Modifier.fillMaxSize(),
            )
        }
        ExamDetailRoute -> DestinationPage(
            title = "考试详情",
            expanded = expanded,
            refreshable = false,
            isRefreshing = false,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            ExamScheduleDetailWorkspace(
                state = examState,
                model = examScheduleModel,
                modifier = Modifier.fillMaxSize(),
            )
        }
        AppSection.ASSIGNMENTS -> {
            val selectedKey = assignmentNavigation.selectedKey
            val selectedItem = selectedKey?.let { key -> aggregatedAssignments.firstOrNull { it.key == key } }
            // iPhone 玻璃 TabBar 从首页跳过来：切到「作业」后由本页 push 原生详情页。
            val pendingNativeDetail = assignmentNavigation.pendingNativeDetail
            LaunchedEffect(pendingNativeDetail) {
                if (pendingNativeDetail) {
                    if (useNativeSecondaryRoutes && !inlineCompactDetailAllowed) onOpenNativeRoute(ASSIGNMENT_DETAIL_ROUTE_ID)
                    assignmentNavigation.consumeNativeDetailRequest()
                }
            }
            // 可拉伸紧凑窗口（桌面 / iPad / Android 平板）页内显示详情，系统返回先回列表。
            val inlineDetail = inlineCompactDetailAllowed && selectedItem != null
            if (inlineDetail) {
                val backToList: () -> Unit = { assignmentNavigation.clear() }
                NavigationBackHandler(
                    state = rememberNavigationEventState(NavigationEventInfo.None),
                    isBackEnabled = true,
                    onBackCompleted = backToList,
                )
                DestinationPage(
                    title = "作业详情", expanded = expanded, refreshable = false, isRefreshing = false,
                    showBack = true, onBack = backToList, ownsBackAction = true,
                    modifier = modifier, scrollUnderTopBar = true,
                ) {
                    aggregatedDetailBody(selectedItem, false) { aggregatedDetailHeader(selectedItem) }
                }
            } else {
                DestinationPage(
                    title = "作业", expanded = expanded, refreshable = true,
                    refreshAction = { aggregateSyncDialogVisible = true; refresh() },
                    isRefreshing = assignmentSync.any { it.busy },
                    idleStatusText = entryStatus ?: aggregateAssignmentSyncStatus(assignmentSync),
                    onStatusClick = entryStatus?.let { { homeSyncDialogVisible = true } }
                        ?: { aggregateSyncDialogVisible = true },
                    search = assignmentSearch, searchPrompt = "搜索课程、作业或来源",
                    showBack = isPushedHostDestination || route !in compactBottomNavSections,
                    modifier = modifier, scrollUnderTopBar = true,
                    topBarActionLabel = ADD_MANUAL_ASSIGNMENT_LABEL.takeIf { manualActions != null },
                    onTopBarActionClick = { manualActions?.add() },
                ) {
                    AggregatedAssignmentWorkspace(
                        assignments = aggregatedAssignments,
                        sync = assignmentSync,
                        store = session.aggregateFilterStore,
                        onInitialize = {
                            homeworkModel.initialize(refreshFromNetwork = false)
                            if (phyVlabEnabled) phyVlabModel.initialize(refreshFromNetwork = false)
                            if (citelEnabled) session.citelModel?.let { model ->
                                model.setEnabled(true)
                                SyncTiming.measure("feature.citel") { model.refreshForAppEntry(0) }
                            }
                        },
                        onOpen = { item ->
                            selectAssignmentSource(item)
                            if (useNativeSecondaryRoutes && !inlineCompactDetailAllowed) {
                                onOpenNativeRoute(ASSIGNMENT_DETAIL_ROUTE_ID)
                            }
                        },
                        onRefreshSource = { source -> refreshAssignmentSource(source) },
                        showSyncDetails = aggregateSyncDialogVisible,
                        onDismissSyncDetails = { aggregateSyncDialogVisible = false },
                        modifier = Modifier.fillMaxSize(),
                        expanded = expanded,
                        fileGateway = fileGateway,
                        markdown = assignmentMarkdown,
                        detailContent = { item -> aggregatedDetailBody(item, true, null) },
                        search = assignmentSearch,
                        onEnterCaptcha = { openPhyVlabCaptcha(true) },
                        manualLoadFailed = data.manualAssignmentState.loadFailed,
                        onRetryManual = { manualAssignmentModel?.reload() },
                        selectedKey = selectedKey,
                        onSelect = { assignmentNavigation.select(it) },
                        onPreview = selectAssignmentSource,
                    )
                }
            }
        }
        AppSection.MANUAL_ASSIGNMENTS -> {
            val manualItems = data.manualAssignmentState.items
            val selectedKey = assignmentNavigation.selectedKey
            val selectedManual = selectedKey
                ?.takeIf { it.startsWith("manual:") }
                ?.removePrefix("manual:")
                ?.let { id -> manualItems.firstOrNull { it.id == id && !it.deleted } }
            val inlineDetail = inlineCompactDetailAllowed && selectedManual != null
            if (inlineDetail) {
                val backToList: () -> Unit = { assignmentNavigation.clear() }
                NavigationBackHandler(
                    state = rememberNavigationEventState(NavigationEventInfo.None),
                    isBackEnabled = true,
                    onBackCompleted = backToList,
                )
                DestinationPage(
                    title = "手动作业详情", expanded = expanded, refreshable = false, isRefreshing = false,
                    showBack = true, onBack = backToList, ownsBackAction = true,
                    modifier = modifier, scrollUnderTopBar = true,
                ) {
                    val item = selectedManual.asAggregatedAssignment()
                    ManualAssignmentDetailWorkspace(
                        item = selectedManual,
                        model = manualAssignmentModel,
                        actions = manualActions,
                        expanded = false,
                        showIgnoreInBody = false,
                        headerContent = { AssignmentMarkdownActions(item, fileGateway, assignmentMarkdown(item), showHeading = false) },
                    )
                }
            } else {
                DestinationPage(
                    title = AppSection.MANUAL_ASSIGNMENTS.title,
                    expanded = expanded,
                    refreshable = false,
                    isRefreshing = false,
                    showBack = isPushedHostDestination || route !in compactBottomNavSections,
                    modifier = modifier,
                    scrollUnderTopBar = true,
                    topBarActionLabel = ADD_MANUAL_ASSIGNMENT_LABEL.takeIf { manualActions != null },
                    onTopBarActionClick = { manualActions?.add() },
                ) {
                    ManualAssignmentsWorkspace(
                        items = manualItems,
                        loadFailed = data.manualAssignmentState.loadFailed,
                        onRetry = { manualAssignmentModel?.reload() },
                        selectedKey = selectedKey,
                        onSelect = { assignmentNavigation.select(it) },
                        onOpen = { item ->
                            selectAssignmentSource(item)
                            if (useNativeSecondaryRoutes && !inlineCompactDetailAllowed) {
                                onOpenNativeRoute(MANUAL_ASSIGNMENT_DETAIL_ROUTE_ID)
                            }
                        },
                        onPreview = selectAssignmentSource,
                        expanded = expanded,
                        fileGateway = fileGateway,
                        markdown = assignmentMarkdown,
                        detailContent = { item ->
                            item.manual?.let { manual ->
                                ManualAssignmentDetailWorkspace(
                                    item = manual,
                                    model = manualAssignmentModel,
                                    actions = manualActions,
                                    expanded = true,
                                    showIgnoreInBody = false,
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        AppSection.HOMEWORK -> DestinationPage(
            title = AppSection.HOMEWORK.title,
            expanded = expanded,
            refreshable = true,
            isRefreshing = homeworkState.isRefreshing,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
            search = assignmentSearch,
            searchPrompt = "搜索课程或作业",
            // 与课表/成绩一致：同步态在顶栏右上，banner 内只放摘要与筛选入口。
            idleStatusText = entryStatus ?: when {
                homeworkState.failure != null -> "同步失败"
                homeworkState.source == HomeworkContentSource.NETWORK -> "已同步"
                homeworkState.source == HomeworkContentSource.CACHE -> "已同步"
                else -> "未同步"
            },
            onStatusClick = entryStatus?.let { { homeSyncDialogVisible = true } },
        ) {
            // 手动作业已收口到独立的「手动作业」入口（关闭聚合时）或「作业」（开启聚合时），
            // 本页只保留课程平台作业，也不再提供「添加作业」。
            HomeworkWorkspace(
                state = homeworkState,
                expanded = expanded,
                model = homeworkModel,
                fileGateway = fileGateway,
                onReauthenticate = reauthenticateSession,
                onRefresh = refresh,
                onOpenDetail = {
                    // 先写完选中再 push（onOpen 里已 selectHomework），避免详情页打开时为空。
                    if (useNativeSecondaryRoutes) {
                        onOpenNativeRoute(HOMEWORK_DETAIL_ROUTE_ID)
                    } else if (backStack.lastOrNull() != HomeworkDetailRoute) {
                        backStack.add(HomeworkDetailRoute)
                    }
                },
                modifier = Modifier.fillMaxSize(),
                search = assignmentSearch,
            )
        }
        AppSection.COURSEWARE -> DestinationPage(
            title = AppSection.COURSEWARE.title,
            expanded = expanded,
            refreshable = true,
            isRefreshing = coursewareState.isRefreshing,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            // 课程选择卡片与目录标题都是列表项，内容穿到玻璃顶栏后。
            scrollUnderTopBar = true,
            // 与成绩/作业一致：右上角「已同步」+ sync 同一胶囊，勿只留孤图标。
            idleStatusText = when {
                coursewareState.failure != null -> "同步失败"
                coursewareState.source == CoursewareContentSource.NETWORK -> "已同步"
                coursewareState.source == CoursewareContentSource.CACHE -> "已同步"
                else -> "未同步"
            },
        ) {
            CoursewareWorkspace(
                state = coursewareState,
                expanded = expanded,
                model = coursewareModel,
                fileGateway = fileGateway,
                directoryGateway = directoryGateway,
                onRefresh = refresh,
                modifier = Modifier.fillMaxSize(),
            )
        }
        PlaybackDetailRoute -> DestinationPage(
            title = "回放播放与下载", expanded = expanded, refreshable = false,
            isRefreshing = false, showBack = true, modifier = modifier, scrollUnderTopBar = true,
        ) {
            session.playbackModel?.let { model ->
                team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackDetailWorkspace(
                    model, coursewareState.courses, fileGateway, Modifier.fillMaxSize(),
                    onOpenPlayer = { navigator.pushOrOpen(PlaybackPlayerRoute, PLAYBACK_PLAYER_ROUTE_ID) },
                )
            }
        }
        // 独立播放页（Wave 6）：整页黑底，不套 DestinationPage 与滚动容器。
        PlaybackPlayerRoute -> {
            val playbackModel = session.playbackModel
            val request = playbackModel?.playerRequest?.collectAsState()?.value
            if (playbackModel == null || request == null) {
                // 请求已清空（返回或换课节）：不留黑屏，直接回上一页。
                LaunchedEffect(Unit) { if (backStack.lastOrNull() == PlaybackPlayerRoute) popBackStack() }
                Box(Modifier.fillMaxSize().background(Color.Black))
            } else {
                LaunchedEffect(remoteAgent, request.lessonKey) {
                    remoteAgent?.requestLightSync(delayMillis = 0, minIntervalMillis = 45_000)
                }
                DisposableEffect(playbackModel) {
                    onDispose {
                        playbackModel.stopPlayer()
                    }
                }
                PlaybackPlayerScreen(
                    request = request,
                    onBack = {
                        playbackModel.stopPlayer()
                        popBackStack()
                    },
                    modifier = modifier.fillMaxSize(),
                    initialBoostRate = playbackModel.loadBoostRate(),
                    onBoostRateChange = playbackModel::saveBoostRate,
                    onConfirmedPosition = { millis, final ->
                        playbackModel.savePosition(request.lessonKey, millis, force = final)
                        remoteAgent?.requestPlaybackSync(force = final)
                    },
                    onFullscreenChange = { fullscreen -> ui.view.playbackFullscreen.value = fullscreen },
                )
            }
        }
        AppSection.PLAYBACK -> DestinationPage(
            title = AppSection.PLAYBACK.title,
            expanded = expanded,
            refreshable = true,
            isRefreshing = coursewareState.isRefreshing,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
            idleStatusText = when {
                coursewareState.failure != null -> "同步失败"
                coursewareState.source != null -> "已同步"
                else -> "未同步"
            },
        ) {
            val playbackModel = session.playbackModel
            if (playbackModel == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("当前会话不支持课程回放。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                PlaybackScreen(
                    coursewareState = coursewareState,
                    coursewareModel = coursewareModel,
                    model = playbackModel,
                    fileGateway = fileGateway,
                    expanded = expanded,
                    onRefresh = refresh,
                    modifier = Modifier.fillMaxSize(),
                    // 紧凑端课节详情一律走二级页面（Android 走原生 Activity，平板小窗同样走紧凑分支），
                    // 只有宽屏用右侧详情窗格，不再用可下滑的 sheet。
                    onOpenDetail = if (expanded) null else {
                        { navigator.pushOrOpen(PlaybackDetailRoute, PLAYBACK_DETAIL_ROUTE_ID) }
                    },
                    onOpenPlayer = { navigator.pushOrOpen(PlaybackPlayerRoute, PLAYBACK_PLAYER_ROUTE_ID) },
                )
            }
        }
        AppSection.LIBRARY -> DestinationPage(
            title = AppSection.LIBRARY.title,
            expanded = expanded,
            refreshable = true,
            isRefreshing = libraryState.loading || libraryState.refreshing,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            // 账户摘要与 tab 随列表滚动，内容滚进原生玻璃顶栏后面（与考试/作业页一致）。
            scrollUnderTopBar = true,
            idleStatusText = when {
                libraryState.failure != null -> "同步失败"
                libraryState.lastSyncEpochSeconds != null -> "已同步"
                else -> "未同步"
            },
        ) {
            LibraryWorkspace(
                model = libraryModel,
                expanded = expanded,
                holdNetwork = entryLoggingIn,
                modifier = Modifier.fillMaxSize(),
            )
        }
        AppSection.LIBRARY_SEATS -> DestinationPage(
            title = AppSection.LIBRARY_SEATS.title,
            expanded = expanded,
            refreshable = librarySeatModel != null,
            isRefreshing = librarySeatState.loading || librarySeatState.refreshing,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
            showRefreshProgressBar = false,
            idleStatusText = when {
                librarySeatState.failure != null -> "查询失败"
                librarySeatState.lastSyncEpochSeconds != null -> "已更新"
                else -> "未查询"
            },
            topBarOverflowItems = librarySeatModel?.let { model ->
                listOf(
                    TopBarOverflowAction(
                        title = "违约与取消记录",
                        subtitle = "查看取消/违约次数、限制期与明细",
                        glyph = TopBarMenuGlyph.INFO,
                        iconKey = "info",
                        onClick = { scope.launch { model.openRulePanel() } },
                    ),
                    TopBarOverflowAction(
                        title = "在浏览器打开预约网页",
                        subtitle = "学校官方座位预约页面",
                        glyph = TopBarMenuGlyph.EXPORT,
                        iconKey = "export",
                        onClick = { onOpenExternalUrl(LibrarySeatEndpoints.SEAT_INDEX_URL) },
                    ),
                )
            }.orEmpty(),
        ) {
            if (librarySeatModel != null) {
                LibrarySeatWorkspace(
                    model = librarySeatModel,
                    expanded = expanded,
                    onOpenExternalUrl = onOpenExternalUrl,
                    holdNetwork = entryLoggingIn,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        AppSection.CALENDAR -> DestinationPage(
            title = AppSection.CALENDAR.title,
            expanded = expanded,
            refreshable = false,
            isRefreshing = false,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            SchoolCalendarArticleWorkspace(
                expanded = expanded,
                onOpenArticle = { onOpenExternalUrl(SCHOOL_CALENDAR_ARTICLE_URL) },
                modifier = Modifier.fillMaxSize(),
            )
        }
        AppSection.REPORT_CARD_DOWNLOAD -> DestinationPage(
            title = AppSection.REPORT_CARD_DOWNLOAD.title,
            expanded = expanded,
            refreshable = false,
            isRefreshing = false,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            ReportCardDownloadWorkspace(
                model = otherFunctionModel,
                expanded = expanded,
                modifier = Modifier.fillMaxSize(),
            )
        }
        AppSection.CLASSROOMS -> DestinationPage(
            title = AppSection.CLASSROOMS.title,
            expanded = expanded,
            refreshable = true,
            isRefreshing = classroomState.isLoading,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            idleStatusText = classroomIdleStatusText(classroomState),
            scrollUnderTopBar = true,
        ) {
            ClassroomWorkspace(
                model = classroomModel,
                expanded = expanded,
                introBannerVisible = !classroomIntroBannerDismissed,
                onDismissIntroBanner = dismissClassroomIntroBanner,
                onOpenBuilding = {
                    // 先写完选中再 push，避免详情页打开时 selectedBuilding 仍为空。
                    if (useNativeSecondaryRoutes) {
                        onOpenNativeRoute(CLASSROOM_DETAIL_ROUTE_ID)
                    } else if (backStack.lastOrNull() != ClassroomDetailRoute) {
                        backStack.add(ClassroomDetailRoute)
                    }
                },
                onRefresh = refresh,
                modifier = Modifier.fillMaxSize(),
            )
        }
        AppSection.CLASSROOM_OCCUPANCY -> DestinationPage(
            title = AppSection.CLASSROOM_OCCUPANCY.title,
            expanded = expanded,
            refreshable = false,
            isRefreshing = false,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            ClassroomOccupancyWorkspace(
                model = classroomOccupancyModel,
                expanded = expanded,
                onOpenBuilding = {
                    // 先写完选中再 push，避免详情页打开时 selectedBuilding 仍为空。
                    if (useNativeSecondaryRoutes) {
                        onOpenNativeRoute(CLASSROOM_OCCUPANCY_DETAIL_ROUTE_ID)
                    } else if (backStack.lastOrNull() != ClassroomOccupancyDetailRoute) {
                        backStack.add(ClassroomOccupancyDetailRoute)
                    }
                },
                onRefresh = refresh,
                modifier = Modifier.fillMaxSize(),
            )
        }
        ClassroomDetailRoute -> DestinationPage(
            // 二级页标题用教学楼名；顶栏返回即原生层级返回，页内不再放「返回教学楼」。
            title = classroomState.selectedBuilding ?: AppSection.CLASSROOMS.title,
            expanded = expanded,
            refreshable = true,
            isRefreshing = classroomState.isLoading,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            idleStatusText = classroomIdleStatusText(classroomState),
            // 顶栏 underlap 暂不启用：搜索框与筛选芯片固定在列表上方，视口到不了栏后。
            // 且关闭滚动过渡：栏后永远是纯色，过渡只会凭空闪一下。
            staticTopBar = true,
        ) {
            ClassroomBuildingWorkspace(
                model = classroomModel,
                onRefresh = refresh,
                modifier = Modifier.fillMaxSize(),
            )
        }
        ClassroomOccupancyDetailRoute -> DestinationPage(
            // 二级页标题用教学楼名；顶栏返回即原生层级返回，页内不再放「返回教学楼」。
            title = classroomOccupancyState.selectedBuilding?.name ?: AppSection.CLASSROOM_OCCUPANCY.title,
            expanded = expanded,
            refreshable = true,
            isRefreshing = classroomOccupancyState.isLoading,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            // 顶栏 underlap 暂不启用：周/图例/星期三段筛选头固定在列表上方，视口到不了栏后。
            // 且关闭滚动过渡：栏后永远是纯色，过渡只会凭空闪一下。
            staticTopBar = true,
            denseTopBar = true,
        ) {
            ClassroomOccupancyBuildingWorkspace(
                model = classroomOccupancyModel,
                onRefresh = refresh,
                modifier = Modifier.fillMaxSize(),
            )
        }
        ManualAssignmentDetailRoute -> DestinationPage(
            title = "手动作业详情",
            expanded = expanded,
            refreshable = false,
            isRefreshing = false,
            showBack = true,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            val selectedId = manualAssignmentModel?.selectedId?.collectAsState()?.value
            val item = data.manualAssignmentState.items.firstOrNull { it.id == selectedId }
            val aggregated = item?.asAggregatedAssignment()
            ManualAssignmentDetailWorkspace(
                item = item,
                model = manualAssignmentModel,
                actions = manualActions,
                expanded = expanded,
                loading = data.manualAssignmentState.loading,
                loadFailed = data.manualAssignmentState.loadFailed,
                showIgnoreInBody = false,
                headerContent = aggregated?.let { target ->
                    { AssignmentMarkdownActions(target, fileGateway, assignmentMarkdown(target), showHeading = false) }
                },
            )
        }
        AssignmentDetailRoute -> DestinationPage(
            // 聚合模式下的作业详情二级页：只由 iPhone/Android 紧凑原生壳 push，归属「作业」。
            title = "作业详情",
            expanded = expanded,
            refreshable = false,
            isRefreshing = false,
            showBack = true,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            val selected = assignmentNavigation.selectedKey
                ?.let { key -> aggregatedAssignments.firstOrNull { it.key == key } }
            if (selected == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("这项作业已删除或不存在。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                aggregatedDetailBody(selected, expanded) { aggregatedDetailHeader(selected) }
            }
        }
        HomeworkDetailRoute -> DestinationPage(
            // 二级页顶栏固定显示「作业详情」，页内不再重复标题；返回即原生层级返回。
            title = "作业详情",
            expanded = expanded,
            refreshable = false,
            isRefreshing = false,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            HomeworkDetailWorkspace(
                model = homeworkModel,
                fileGateway = fileGateway,
                onReauthenticate = reauthenticateSession,
                modifier = Modifier.fillMaxSize(),
                headerContent = { renderAssignmentMarkdownActions(AssignmentSource.COURSE_PLATFORM) },
            )
        }
        AppSection.CHANGELOG -> DestinationPage(
            title = AppSection.CHANGELOG.title,
            expanded = expanded,
            refreshable = false,
            isRefreshing = false,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            team.bjtuss.bjtuselfservice.shared.feature.changelog.ChangelogWorkspace(Modifier.fillMaxSize())
        }
        AppSection.SETTINGS -> DestinationPage(
            title = AppSection.SETTINGS.title,
            expanded = expanded,
            refreshable = false,
            isRefreshing = false,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            SettingsWorkspace(
                model = settingsModel,
                accountName = "${profile.name} · ${profile.studentId}",
                platform = platform,
                expanded = expanded,
                onLogout = onLogout,
                modifier = Modifier.fillMaxSize(),
                physicsLabConfigured = physicsLabState.configured,
                physicsDemoConfigured = physicsDemoState.configured,
                phyVlabConfigured = phyVlabAccountState.configured,
                onPhyVlabSettings = openPhyVlabSettings,
                flowerAiConfigured = flowerAiConfigured,
                onOpenFlowerQuotesSettings = {
                    navigator.pushOrOpen(FlowerQuotesSettingsRoute, FLOWER_QUOTES_SETTINGS_ROUTE_ID)
                },
                onAgentPluginEnabled = { enabled ->
                    settingsModel.setAgentPluginEnabled(enabled)
                    // 关闭功能同时暂停上云同步，不在入口隐藏后继续悄悄上传。
                    if (!enabled) remoteAgent?.setEnabled(false)
                },
                physicsDemoEnabled = physicsDemoState.enabled,
                onPhysicsDemoEnabled = { enabled -> scope.launch { session.physicsDemoModel?.setEnabled(enabled) } },
                onPhysicsDemoSettings = {
                    navigator.pushOrOpen(PhysicsDemoSettingsRoute, PHYSICS_DEMO_SETTINGS_ROUTE_ID)
                },
                citelConfigured = citelState.configured,
                onPhysicsLabSettings = {
                    navigator.pushOrOpen(PhysicsLabSettingsRoute, PHYSICS_LAB_SETTINGS_ROUTE_ID)
                },
                onCitelSettings = {
                    navigator.pushOrOpen(CitelSettingsRoute, CITEL_SETTINGS_ROUTE_ID)
                },
                onOpenAppearance = {
                    navigator.pushOrOpen(AppearanceRoute, APPEARANCE_ROUTE_ID)
                },
                onOpenNavigationSettings = {
                    navigator.pushOrOpen(NavigationSettingsRoute, NAVIGATION_SETTINGS_ROUTE_ID)
                },
                onOpenStorageUsage = {
                    navigator.pushOrOpen(StorageUsageRoute, STORAGE_USAGE_ROUTE_ID)
                },
                // 更新日志仍按「更多」子页处理：返回一定回到更多目录，不会把设置挤成两级。
                onOpenChangelog = { navigateToSection(AppSection.CHANGELOG) },
                publicDataCard = publicDataState?.let { state ->
                    {
                        team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataSourceCard(
                            state = state,
                            onRefresh = { scope.launch { publicDataSource?.refresh() } },
                            expanded = expanded,
                            nowInstant = homeworkState.nowInstant,
                            timeZone = homeworkState.timeZone,
                            onMarkAnnouncementRead = { key -> publicDataSource?.markAnnouncementRead(key) },
                            onMarkAnnouncementsRead = { keys -> publicDataSource?.markAnnouncementsRead(keys) },
                            onOpenExternalUrl = onOpenExternalUrl,
                        )
                    }
                },
            )
        }
        AppSection.MAILBOX -> DestinationPage(
            title = AppSection.MAILBOX.title,
            expanded = expanded,
            refreshable = true,
            isRefreshing = mailboxState == MailboxUiState.Preparing ||
                mailboxReadyState?.isListLoading == true,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            onBack = mailboxBack,
            // 邮箱右上角只有一个可执行的列表刷新圆钮：不要再传 idleStatusText，
            // 否则状态圆圈也会画一个刷新 glyph，和刷新圆钮重复成两个。
            // 同步中时顶栏显示 KMP 风格「同步中」胶囊。
            topBarActionLabel = if (mailboxReadyState != null && !mailboxInlineCompose && !mailboxInlineDetail) "写信" else null,
            onTopBarActionClick = startMailboxComposeFromTopBar,
            modifier = modifier,
            // 文件夹选单与邮件同在一个列表里，内容穿到玻璃顶栏后。
            scrollUnderTopBar = true,
        ) {
            MailboxWorkspace(
                model = mailboxModel,
                expanded = expanded,
                onRefresh = refresh,
                onReauthenticate = reauthenticateSession,
                fileGateway = fileGateway,
                onOpenNativeDetail = if (useNativeSecondaryRoutes) {
                    { onOpenNativeRoute(MAILBOX_DETAIL_ROUTE_ID) }
                } else {
                    null
                },
                onOpenNativeCompose = if (useNativeSecondaryRoutes) {
                    { onOpenNativeRoute(MAILBOX_COMPOSE_ROUTE_ID) }
                } else {
                    null
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        MailboxDetailRoute -> DestinationPage(
            title = "邮件详情",
            expanded = expanded,
            refreshable = false,
            isRefreshing = mailboxMessageLoading,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            MailboxWorkspace(
                model = mailboxModel,
                expanded = false,
                nativeDetail = true,
                onRefresh = refresh,
                onReauthenticate = reauthenticateSession,
                fileGateway = fileGateway,
                onOpenNativeCompose = { onOpenNativeRoute(MAILBOX_COMPOSE_ROUTE_ID) },
                modifier = Modifier.fillMaxSize(),
            )
        }
        MailboxComposeRoute -> DestinationPage(
            title = if (mailboxReadyState?.compose?.draft?.isReply == true) "回复邮件" else "写信",
            expanded = expanded,
            refreshable = false,
            isRefreshing = false,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            onBack = {
                scope.launch {
                    mailboxModel.cancelCompose()
                    popBackStack()
                }
            },
            ownsBackAction = true,
            modifier = modifier,
        ) {
            MailboxComposeScreen(
                model = mailboxModel,
                onSent = popBackStack,
                modifier = Modifier.fillMaxSize(),
            )
        }
        AppSection.PHYVLAB -> DestinationPage(
            title = AppSection.PHYVLAB.title,
            expanded = expanded,
            refreshable = true,
            isRefreshing = phyVlabState.isLoading,
            // 物理在线与首页/课表/作业平级，是完整底栏里的一级页；只有真正被
            // 非底栏路由 push 进来时才显示系统返回按钮。
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
            idleStatusText = when {
                (phyVlabState.failure != null || phyVlabState.accountLoginRequired) &&
                    phyVlabState.contentSource == PhyVlabContentSource.CACHE -> "同步失败·正显示缓存"
                phyVlabState.failure != null || phyVlabState.accountLoginRequired -> "同步失败"
                phyVlabState.contentSource == PhyVlabContentSource.CACHE -> "未同步·缓存"
                phyVlabState.contentSource == PhyVlabContentSource.NETWORK &&
                    phyVlabState.failure == null -> "已同步"
                else -> "未同步"
            },
        ) {
            PhyVlabWorkspace(
                model = phyVlabModel,
                holdNetwork = entryLoggingIn,
                fileGateway = fileGateway,
                onRefresh = refresh,
                showDetailSheet = !useNativeSecondaryRoutes,
                onOpenAccountSettings = openPhyVlabSettings,
                onEnterManualCaptcha = requestManualPhyVlabCaptcha,
                onOpenCourse = { url -> onOpenExternalUrl(upgradePhyVlabUrlToHttps(url)) },
                onOpenActivity = { url -> onOpenExternalUrl(upgradePhyVlabUrlToHttps(url)) },
                onOpenActivityDetail = { activity ->
                    // 先写入选中作业再 push，详情页会基于同一 session model 读取并加载详情。
                    phyVlabModel.showActivityDetails(activity)
                    if (useNativeSecondaryRoutes) {
                        onOpenNativeRoute(PHYVLAB_DETAIL_ROUTE_ID)
                    }
                },
                onLogout = onLogout,
                onRetryDetail = retryPhyVlabDetail,
                modifier = Modifier.fillMaxSize(),
            )
        }
        PhyVlabDetailRoute -> DestinationPage(
            title = "物理作业详情",
            expanded = expanded,
            refreshable = true,
            isRefreshing = phyVlabState.isDetailLoading,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            PhyVlabDetailWorkspace(
                model = phyVlabModel,
                fileGateway = fileGateway,
                onRetry = retryPhyVlabDetail,
                onOpenActivity = { url -> onOpenExternalUrl(upgradePhyVlabUrlToHttps(url)) },
                modifier = Modifier.fillMaxSize(),
                headerContent = { renderAssignmentMarkdownActions(AssignmentSource.PHYVLAB) },
            )
        }
        AiAssistantSettingsRoute -> DestinationPage(
            title = team.bjtuss.bjtuselfservice.shared.feature.settings.agentPluginTitle(platform), expanded = expanded, refreshable = false,
            isRefreshing = false, showBack = true, modifier = modifier, scrollUnderTopBar = true,
        ) {
            CompositionLocalProvider(team.bjtuss.bjtuselfservice.shared.feature.settings.LocalRemoteAgentController provides remoteAgent) {
                team.bjtuss.bjtuselfservice.shared.feature.settings.AiAssistantSettingsScreen(
                    settingsModel, platform, Modifier.fillMaxSize(),
                    passwordAccounts = session.passwordAccounts,
                    onOpenCitelCache = if (citelEnabled && citelState.enabled) ({
                        navigator.pushOrOpen(CitelBatchCacheRoute, CITEL_BATCH_CACHE_ROUTE_ID)
                    }) else null,
                )
            }
        }
        AppearanceRoute -> DestinationPage(
            title = nativeRouteTitle(APPEARANCE_ROUTE_ID),
            expanded = expanded,
            refreshable = false,
            isRefreshing = false,
            showBack = true,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            team.bjtuss.bjtuselfservice.shared.feature.settings.AppearanceScreen(
                model = settingsModel,
                wallpaperColorAvailable = team.bjtuss.bjtuselfservice.shared.platformSupportsDynamicColor(),
                increasedContrast = team.bjtuss.bjtuselfservice.shared.system.rememberPlatformIncreasedContrast(),
                modifier = Modifier.fillMaxSize(),
            )
        }
        NavigationSettingsRoute -> DestinationPage(
            title = nativeRouteTitle(NAVIGATION_SETTINGS_ROUTE_ID),
            expanded = expanded,
            refreshable = false,
            isRefreshing = false,
            showBack = true,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            team.bjtuss.bjtuselfservice.shared.feature.settings.NavigationSettingsScreen(
                model = settingsModel,
                layout = navigator.navigationLayout,
                expanded = expanded,
            )
        }
        FlowerQuotesSettingsRoute -> DestinationPage(
            title = nativeRouteTitle(FLOWER_QUOTES_SETTINGS_ROUTE_ID),
            expanded = expanded,
            refreshable = false,
            isRefreshing = false,
            showBack = true,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            flowerQuotes?.let { quotes ->
                team.bjtuss.bjtuselfservice.shared.feature.settings.FlowerQuotesSettingsScreen(
                    model = settingsModel,
                    quotes = quotes,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        StorageUsageRoute -> DestinationPage(
            title = nativeRouteTitle(STORAGE_USAGE_ROUTE_ID),
            expanded = expanded,
            // 顶栏只放刷新：清理是批量业务动作，按 DESIGN 4.3/6 落在底部浮动胶囊。
            refreshable = true,
            refreshAction = { settingsModel.scanStorageMaintenance() },
            isRefreshing = data.settingsState.storage.scanning,
            showBack = true,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            team.bjtuss.bjtuselfservice.shared.feature.settings.StorageUsageScreen(
                model = settingsModel,
                modifier = Modifier.fillMaxSize(),
            )
        }
        CitelBatchCacheRoute -> DestinationPage(
            title = nativeRouteTitle(CITEL_BATCH_CACHE_ROUTE_ID),
            expanded = expanded,
            refreshable = citelEnabled && citelState.enabled && !entryLoggingIn,
            isRefreshing = citelState.refreshing,
            showBack = true,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            session.citelModel?.let { model ->
                team.bjtuss.bjtuselfservice.shared.feature.citel.CitelBatchCacheScreen(
                    model, Modifier.fillMaxSize(), holdNetwork = entryLoggingIn,
                )
            }
        }
        PhysicsDemoSettingsRoute -> DestinationPage(
            title = "演示实验账号设置", expanded = expanded, refreshable = false,
            isRefreshing = physicsDemoState.refreshing, showBack = true,
            modifier = modifier, scrollUnderTopBar = true,
        ) {
            session.physicsDemoModel?.let {
                team.bjtuss.bjtuselfservice.shared.feature.phydemo.PhysicsDemoSettingsScreen(
                    it, Modifier.fillMaxSize(), onAccountSaved = popBackStack)
            }
        }
        PhyVlabSettingsRoute -> DestinationPage(
            title = "物理在线账号设置", expanded = expanded, refreshable = false,
            isRefreshing = phyVlabAccountState.saving, showBack = true,
            modifier = modifier, scrollUnderTopBar = true,
        ) {
            session.phyVlabAccountModel?.let {
                team.bjtuss.bjtuselfservice.shared.feature.phyvlab.PhyVlabAccountSettingsScreen(
                    model = it,
                    prepareManualLogin = phyVlabModel::prepareManualLogin,
                    runInAccount = phyVlabModel::runManualLogin,
                    submitManualLogin = phyVlabModel::submitManualLogin,
                    modifier = Modifier.fillMaxSize(),
                    onAccountSaved = {
                        settingsModel.setPhyVlabEnabled(true)
                        refreshPhyVlabAfterLogin()
                        popBackStack()
                    },
                    onTestSessionCleared = { refreshPhyVlabAfterLogin() },
                )
            }
        }
        PhysicsDemoRoute -> DestinationPage(
            title = "演示实验查询", expanded = expanded,
            refreshable = physicsDemoState.enabled && physicsDemoState.configured,
            refreshAction = { session.physicsDemoModel?.let { demoModel -> scope.launch { demoModel.refresh() } } },
            isRefreshing = physicsDemoState.refreshing, showBack = true,
            modifier = modifier, scrollUnderTopBar = true,
        ) {
            session.physicsDemoModel?.let {
                team.bjtuss.bjtuselfservice.shared.feature.phydemo.PhysicsDemoScreen(it, Modifier.fillMaxSize())
            }
        }
        AppSection.PHYSICS_LAB, PhysicsLabSettingsRoute -> DestinationPage(
            title = if (route == PhysicsLabSettingsRoute) "物理实验账号设置" else "物理实验同步",
            expanded = expanded,
            refreshable = route == AppSection.PHYSICS_LAB && physicsLabEnabled,
            isRefreshing = route == AppSection.PHYSICS_LAB && physicsLabState.refreshing,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
        ) {
            session.physicsLabModel?.let { labModel ->
                PhysicsLabSettings(
                    model = labModel,
                    modifier = Modifier.fillMaxSize(),
                    showTitle = false,
                    showAccountFields = route == PhysicsLabSettingsRoute,
                    showLabPreferences = route == AppSection.PHYSICS_LAB,
                    onAccountSaved = {
                        settingsModel.setPhysicsLabEnabled(true)
                        popBackStack()
                    },
                    onAccountCleared = { settingsModel.setPhysicsLabEnabled(false) },
                )
            }
        }
        AppSection.CITEL -> DestinationPage(
            title = AppSection.CITEL.title,
            expanded = expanded,
            refreshable = citelState.enabled,
            isRefreshing = citelState.refreshing,
            showBack = isPushedHostDestination || route !in compactBottomNavSections,
            modifier = modifier,
            scrollUnderTopBar = true,
            onStatusClick = { citelSyncDialogVisible = true },
            idleStatusText = when {
                citelState.failed -> "同步失败" + if (citelState.fromCache) "·正显示缓存" else ""
                citelState.fromCache -> "等待同步·正显示缓存"
                citelState.lastSync != null -> "已同步"
                else -> "未同步"
            },
        ) {
            session.citelModel?.let { model ->
                team.bjtuss.bjtuselfservice.shared.feature.citel.CitelWorkspace(
                    model, entryLoggingIn, onOpenExternalUrl, Modifier.fillMaxSize(), fileGateway = fileGateway,
                    showDetailSheet = !useNativeSecondaryRoutes, directoryGateway = directoryGateway,
                    onOpenTask = {
                        if (useNativeSecondaryRoutes) onOpenNativeRoute(CITEL_DETAIL_ROUTE_ID)
                    })
            }
        }
        CitelDetailRoute -> DestinationPage(title = "作业详情", expanded = expanded, refreshable = true,
            isRefreshing = citelState.submissionBusy, showBack = true, modifier = modifier, scrollUnderTopBar = true) {
            session.citelModel?.let { model ->
                team.bjtuss.bjtuselfservice.shared.feature.citel.CitelDetailWorkspace(model, fileGateway,
                    onOpenExternalUrl, entryLoggingIn, Modifier.fillMaxSize(), directoryGateway = directoryGateway,
                    headerContent = { renderAssignmentMarkdownActions(AssignmentSource.CITEL) })
            }
        }
        CitelSettingsRoute -> DestinationPage(title = "CITEL 账号设置", expanded = expanded, refreshable = false,
            isRefreshing = false, showBack = true, modifier = modifier, scrollUnderTopBar = true) {
            session.citelModel?.let { model ->
                team.bjtuss.bjtuselfservice.shared.feature.citel.CitelSettingsWorkspace(model, Modifier.fillMaxSize(), entryLoggingIn,
                    onSaved = {
                        settingsModel.setCitelEnabled(true)
                        popBackStack()
                    }, onCleared = { settingsModel.setCitelEnabled(false) })
            }
        }
        AppSection.MORE -> {
            var moreEditing by remember { mutableStateOf(false) }
            var moreHiddenSheetVisible by remember { mutableStateOf(false) }
            var moreResetConfirmVisible by remember { mutableStateOf(false) }
            val moreAgentPluginTitle = team.bjtuss.bjtuselfservice.shared.feature.settings.agentPluginTitle(platform)
            val moreIncludeAgentPlugins = settingsState.preferences.isAgentPluginEnabled &&
                (platform.family == PlatformFamily.MacOS || remoteAgent != null)
            val moreIncludePhysicsDemo = session.physicsDemoModel?.let { physicsDemoState.enabled } == true
            val moreShowPhysicsLabTile = session.physicsLabModel != null
            val moreTileSpecs = remember(
                settingsState.preferences,
                moreShowPhysicsLabTile,
                moreIncludePhysicsDemo,
                moreIncludeAgentPlugins,
                moreAgentPluginTitle,
            ) {
                applicationTiles(
                    preferences = settingsState.preferences,
                    showPhysicsLabTile = moreShowPhysicsLabTile,
                    includePhysicsDemo = moreIncludePhysicsDemo,
                    includeAgentPlugins = moreIncludeAgentPlugins,
                    agentPluginTitle = moreAgentPluginTitle,
                )
            }
            val moreHiddenTiles = remember(
                moreTileSpecs,
                settingsState.preferences.applicationOrder,
                settingsState.preferences.hiddenApplications,
            ) {
                val layout = resolveApplicationLayout(
                    availableIds = moreTileSpecs.map { it.id },
                    savedOrder = settingsState.preferences.applicationOrder,
                    savedHidden = settingsState.preferences.hiddenApplications,
                )
                val specs = moreTileSpecs.associateBy { it.id }
                layout.hiddenOrder.mapNotNull { specs[it] }
            }
            DestinationPage(
                title = AppSection.MORE.title,
                expanded = expanded,
                refreshable = false,
                isRefreshing = false,
                showBack = isPushedHostDestination || route !in compactBottomNavSections,
                modifier = modifier,
                scrollUnderTopBar = true,
                // 与作业页相同的顶栏组合：右上页面级动作（编辑↔完成）+「更多（三点）」溢出菜单。
                topBarActionLabel = if (moreEditing) "完成" else "编辑",
                onTopBarActionClick = { moreEditing = !moreEditing },
                topBarOverflowItems = listOf(
                    TopBarOverflowAction(
                        title = "已隐藏",
                        subtitle = if (moreHiddenTiles.isEmpty()) {
                            "查看并恢复已隐藏的应用"
                        } else {
                            "已隐藏 ${moreHiddenTiles.size} 个应用，可一键恢复"
                        },
                        glyph = TopBarMenuGlyph.HIDDEN,
                        iconKey = "hidden",
                        onClick = { moreHiddenSheetVisible = true },
                    ),
                    TopBarOverflowAction(
                        title = "恢复默认",
                        subtitle = "还原默认显示顺序并显示全部应用",
                        glyph = TopBarMenuGlyph.RESTORE,
                        iconKey = "restore",
                        onClick = { moreResetConfirmVisible = true },
                    ),
                ),
            ) {
                MoreWorkspace(
                    agentPluginTitle = moreAgentPluginTitle,
                    onOpenAgentPlugins = if (moreIncludeAgentPlugins) ({
                        navigator.pushOrOpen(AiAssistantSettingsRoute, AI_ASSISTANT_SETTINGS_ROUTE_ID)
                    }) else null,
                    preferences = settingsState.preferences,
                    physicsLabModel = session.physicsLabModel,
                    showPhysicsLabTile = moreShowPhysicsLabTile,
                    onOpenPhysicsDemo = session.physicsDemoModel?.takeIf { physicsDemoState.enabled }?.let { {
                        navigator.pushOrOpen(PhysicsDemoRoute, PHYSICS_DEMO_ROUTE_ID)
                    } },
                    onOpenSection = { target -> navigateToSection(target) },
                    modifier = Modifier.fillMaxSize(),
                    platformFamily = platform.family,
                    editMode = moreEditing,
                    onPersistApplications = { order, hidden, orderChanged ->
                        if (orderChanged) {
                            settingsModel.setApplicationLayout(order, hidden)
                        } else {
                            settingsModel.setHiddenApplications(hidden)
                        }
                    },
                )
            }
            if (moreHiddenSheetVisible) {
                ApplicationHiddenApplicationsSheet(
                    hiddenTiles = moreHiddenTiles,
                    onDismissRequest = { moreHiddenSheetVisible = false },
                    onRestore = { id ->
                        val currentHidden = settingsState.preferences.hiddenApplications
                        if (id in currentHidden) settingsModel.setHiddenApplications(currentHidden - id)
                    },
                    onRestoreAll = {
                        settingsModel.setHiddenApplications(emptySet())
                        moreHiddenSheetVisible = false
                    },
                )
            }
            if (moreResetConfirmVisible) {
                AppleAlert(
                    title = "恢复默认应用布局？",
                    message = "将恢复默认显示顺序，并显示所有已隐藏的应用。",
                    actions = listOf(
                        AppleAlertAction(label = "取消", role = AppleAlertRole.Cancel) {
                            moreResetConfirmVisible = false
                        },
                        AppleAlertAction(label = "恢复默认", role = AppleAlertRole.Destructive) {
                            moreResetConfirmVisible = false
                            moreEditing = false
                            settingsModel.resetApplicationLayout()
                        },
                    ),
                    onDismissRequest = { moreResetConfirmVisible = false },
                )
            }
        }
    }
}
