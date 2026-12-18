package team.bjtuss.bjtuselfservice.shared

import team.bjtuss.bjtuselfservice.shared.feature.shell.toAppRoute
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.data.home.HomeChangeFeedRepository
import team.bjtuss.bjtuselfservice.shared.auth.EntryMode
import team.bjtuss.bjtuselfservice.shared.auth.StudentProfile
import team.bjtuss.bjtuselfservice.shared.feature.classroom.ClassroomScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.classroomoccupancy.ClassroomOccupancyScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseScheduleScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.courseware.CoursewareScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.exam.ExamScheduleScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.grade.GradeScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.homework.HomeworkScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.mailbox.MailboxScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.otherfunction.OtherFunctionScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.phyvlab.PhyVlabScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.shell.AI_ASSISTANT_SETTINGS_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.feature.shell.CITEL_BATCH_CACHE_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.feature.shell.PHYSICS_DEMO_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.feature.shell.APPEARANCE_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.feature.shell.NAVIGATION_SETTINGS_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.feature.shell.STORAGE_USAGE_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.feature.shell.PHYSICS_DEMO_SETTINGS_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.feature.shell.PHYVLAB_SETTINGS_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.files.DirectoryGateway
import team.bjtuss.bjtuselfservice.shared.files.FileGateway
import team.bjtuss.bjtuselfservice.shared.calendar.SystemCalendarGateway

/**
 * 登录后页面共享的应用级会话。
 *
 * 平台原生导航会为二级页面创建新的 Activity/UIViewController，但它们必须继续观察同一组
 * ScreenModel 和会话状态，不能各自重新登录或重新创建 Repository。此对象只在当前进程内
 * 存活，不负责落盘，也不持有 Activity、UIViewController 或 Window。
 */
class AuthenticatedSession(
    profile: StudentProfile,
    entryLoggingIn: Boolean,
    val gradeModel: GradeScreenModel,
    val courseScheduleModel: CourseScheduleScreenModel,
    val examScheduleModel: ExamScheduleScreenModel,
    val homeworkModel: HomeworkScreenModel,
    val coursewareModel: CoursewareScreenModel,
    val otherFunctionModel: OtherFunctionScreenModel,
    val classroomModel: ClassroomScreenModel,
    val classroomOccupancyModel: ClassroomOccupancyScreenModel,
    val settingsModel: SettingsScreenModel,
    loginSyncPreferences: AppPreferences,
    val mailboxModel: MailboxScreenModel,
    val phyVlabModel: PhyVlabScreenModel,
    val homeModel: HomeScreenModel,
    val homeChangeFeed: HomeChangeFeedRepository,
    val fileGateway: FileGateway,
    val directoryGateway: DirectoryGateway,
    val systemCalendarGateway: SystemCalendarGateway,
    val onLogout: () -> Unit,
    /** 业务会话失效时，在 App 内复用当前内存中的 CAS 凭据恢复。 */
    val reauthenticateSession: (suspend () -> Boolean)? = null,
    /** 刷新前探测 MIS 会话；返回 false 时由共享刷新协调器触发恢复。 */
    val probeSession: (suspend () -> Boolean)? = null,
    val physicsLabModel: team.bjtuss.bjtuselfservice.shared.feature.physicslab.PhysicsLabModel? = null,
    val citelModel: team.bjtuss.bjtuselfservice.shared.feature.citel.CitelModel? = null,
    /** 图书馆（opac）借阅：随会话存活，登录态/借阅数据仅内存保存。 */
    val libraryModel: team.bjtuss.bjtuselfservice.shared.feature.library.LibraryModel,
    /** 图书馆座位只读查询（wfw.bjtu.edu.cn）：随会话存活，仅内存保存。 */
    val librarySeatModel: team.bjtuss.bjtuselfservice.shared.feature.libraryseat.LibrarySeatModel? = null,
    val aggregateFilterStore: team.bjtuss.bjtuselfservice.shared.feature.assignment.AggregateAssignmentFilterStore? = null,
    val physicsDemoModel: team.bjtuss.bjtuselfservice.shared.feature.phydemo.PhysicsDemoModel? = null,
    val phyVlabAccountModel: team.bjtuss.bjtuselfservice.shared.feature.phyvlab.PhyVlabAccountModel? = null,
    /** 全局刷新的公共执行者（App、CLI、后台任务共用）；预览/探针会话可为 null，由应用壳临时装配。 */
    val refreshCoordinator: team.bjtuss.bjtuselfservice.shared.sync.AppRefreshCoordinator? = null,
    /** 三个来源统一的作业详情；预览/探针会话可为 null。 */
    val assignmentDetails: team.bjtuss.bjtuselfservice.shared.agent.AgentAssignmentDetailService? = null,
    /** 本机 CLI 经 IPC 读取、提交作业时复用当前会话；预览/探针会话可为 null。 */
    val homeworkRepository: team.bjtuss.bjtuselfservice.shared.data.homework.HomeworkRepository? = null,
    /** 手机/平板的 ChatGPT 插件（每次刷新后上传快照）；电脑端由宿主另行提供常驻控制器，这里为 null。 */
    val remoteAgent: team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteAgentController? = null,
    /** 课件页“课程回放”分段；预览/探针会话可为 null，界面隐藏该分段。 */
    val playbackModel: team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackScreenModel? = null,
    /** 当前账号的本地手动完成标记；原生页面共享此实例，预览会话可不提供。 */
    val assignmentCompletionStore: team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionStore? = null,
    val accountWork: team.bjtuss.bjtuselfservice.shared.runtime.AccountWork? = null,
) {
    internal var manualAssignmentModel: team.bjtuss.bjtuselfservice.shared.feature.assignment.ManualAssignmentModel? = null
    /** 公开数据源（公告 + 节假日，只读原型）：与账号/MIS 会话解耦，离线或待登录状态也可刷新。 */
    internal var publicDataSource: team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataSourceRepository? = null
    /**
     * 聚合作业详情的选中项。放会话上而不是页面里：iPhone 玻璃壳的每个一级 Tab 是独立
     * Compose 根，首页与「作业」Tab 只能通过会话共享同一个选择。
     */
    internal val assignmentNavigation = team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentNavigationState()
    /**
     * 紧凑原生壳（iPhone 玻璃 TabBar / Android 单页）从首页跳到某个一级入口的详情时，
     * 详情必须由该入口自己的导航栈 push——首页所在栈不是它的栈。这里存一个待消费的路由 id，
     * 由归属页面在组合时消费一次，返回列表后不会重复打开。
     */
    internal var pendingNativeDetailRouteId: String? by mutableStateOf(null)
    internal val entryLoginState = MutableStateFlow(entryLoggingIn)
    /**
     * 静默入场的连接/鉴权状态。由登录页在自动登录失败后更新；
     * 启动网络同步、顶栏状态与离线重连都以它为准。
     */
    internal val entryModeState = MutableStateFlow(EntryMode.ONLINE)
    var entryMode: EntryMode
        get() = entryModeState.value
        internal set(value) { entryModeState.value = value }
    /** 宿主壳层请求回到登录页（离线态同步详情里的“前往登录页”）。 */
    internal var returnToLogin: (() -> Unit)? = null
    internal var accountGuide: team.bjtuss.bjtuselfservice.shared.feature.settings.IndependentAccountGuide? = null
    internal val pageStateModel: team.bjtuss.bjtuselfservice.shared.feature.presentation.AccountPageStateModel? by lazy {
        accountWork?.let { createPageStateModel(it.scope(kotlinx.coroutines.Dispatchers.Default)) }
    }

    internal fun createPageStateModel(scope: kotlinx.coroutines.CoroutineScope) =
        team.bjtuss.bjtuselfservice.shared.feature.presentation.AccountPageStateModel(
            team.bjtuss.bjtuselfservice.shared.feature.presentation.PresentationSources(
                settings = settingsModel.state, grades = gradeModel.state, courses = courseScheduleModel.state,
                exams = examScheduleModel.state, homework = homeworkModel.state, phyVlab = phyVlabModel.state,
                home = homeModel.state, library = libraryModel.state,
                citel = citelModel?.state ?: MutableStateFlow(team.bjtuss.bjtuselfservice.shared.feature.citel.CitelState()),
                physicsLab = physicsLabModel?.state ?: MutableStateFlow(team.bjtuss.bjtuselfservice.shared.feature.physicslab.PhysicsLabState()),
                physicsDemo = physicsDemoModel?.state ?: MutableStateFlow(team.bjtuss.bjtuselfservice.shared.feature.phydemo.PhysicsDemoState()),
                entryLoggingIn = entryLoginState,
                entryMode = entryModeState,
                recoveryInProgress = refreshCoordinator?.recoveryInProgress ?: MutableStateFlow(false),
                manualAssignments = manualAssignmentModel?.state ?: MutableStateFlow(team.bjtuss.bjtuselfservice.shared.feature.assignment.ManualAssignmentUiState()),
            ), scope, accountWork,
        )

    var profile: StudentProfile by mutableStateOf(profile)
        internal set
    var loginSyncPreferences: AppPreferences by mutableStateOf(loginSyncPreferences)
        internal set

    internal var refreshService: team.bjtuss.bjtuselfservice.shared.runtime.AccountRefresher? = null
    internal var syncTasks: team.bjtuss.bjtuselfservice.shared.runtime.AccountSyncTasks? = null
    /** 桌面/Windows 宿主通过 [AppRuntime.bindRemoteAgent] 绑定的常驻控制器；移动端使用构造注入的 [remoteAgent]。 */
    internal var hostRemoteAgent: team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteAgentController? = null
    internal var activeSyncRoute: team.bjtuss.bjtuselfservice.shared.feature.shell.AppRoute =
        team.bjtuss.bjtuselfservice.shared.feature.shell.AppSection.HOME
        private set
    private var rootSyncRoute = activeSyncRoute
    private var nativePageActive = false

    /** Host visibility/navigation input only; reporting a route never starts network work. */
    fun reportActivePage(routeId: String?) {
        nativePageActive = routeId != null
        activeSyncRoute = routeId?.let { it.toAppRoute() }
            ?: rootSyncRoute
    }

    internal fun reportRootPage(route: team.bjtuss.bjtuselfservice.shared.feature.shell.AppRoute) {
        rootSyncRoute = route
        if (!nativePageActive) activeSyncRoute = route
    }

    private val appResumeGenerationState = MutableStateFlow(0L)
    private val appForegroundGenerationState = MutableStateFlow(0L)
    /** 轻量用户态（忽略/回放）的拉取信号：进入前台或页面激活时递增，不触发学校刷新。 */
    private val lightSyncGenerationState = MutableStateFlow(0L)
    val lightSyncGeneration: StateFlow<Long> = lightSyncGenerationState.asStateFlow()
    private val appResumeMutex = Mutex()
    private var claimedAppResumeGeneration = 0L
    private var claimedAppForegroundGeneration = 0L
    private val foregroundRefreshPolicy = AppForegroundRefreshPolicy()
    private val idleClickRefreshPolicy = AppIdleClickRefreshPolicy()
    private val appIdleClickGenerationState = MutableStateFlow(0L)
    private var claimedAppIdleClickGeneration = 0L

    /** 平台回到前台时递增；账号任务会针对当前页面的失效请求自动重试一次。 */
    val appResumeGeneration: StateFlow<Long> = appResumeGenerationState.asStateFlow()
    /** iOS／桌面后台满阈值的全局刷新事件；不是每次聚焦事件。 */
    val appForegroundGeneration: StateFlow<Long> = appForegroundGenerationState.asStateFlow()

    /** 轻量用户态（手动作业、忽略与回放进度）同步信号；不触发学校全量刷新。 */
    fun notifyLightSync() {
        lightSyncGenerationState.update { it + 1L }
    }

    /** 短暂切换窗口不访问网络；后台满 15 分钟后，回前台全局刷新一次。 */
    fun notifyAppBecameActive() {
        notifyLightSync()
        if (foregroundRefreshPolicy.foreground()) appForegroundGenerationState.update { it + 1L }
    }

    val appIdleClickGeneration: StateFlow<Long> = appIdleClickGenerationState.asStateFlow()

    /** Windows: no work happens until the next content click after 15 idle minutes. */
    fun notifyFunctionClicked() {
        if (idleClickRefreshPolicy.clicked()) appIdleClickGenerationState.update { it + 1L }
    }

    internal suspend fun claimAppIdleClickRefresh(generation: Long): Boolean = appResumeMutex.withLock {
        if (generation <= claimedAppIdleClickGeneration) false
        else { claimedAppIdleClickGeneration = generation; true }
    }

    fun notifyAppBecameInactive() {
        foregroundRefreshPolicy.background()
    }

    internal suspend fun claimAppForegroundRefresh(generation: Long): Boolean = appResumeMutex.withLock {
        if (generation <= claimedAppForegroundGeneration) false
        else { claimedAppForegroundGeneration = generation; true }
    }

    /** Page navigation may recover expired school requests without triggering a full CITEL sync. */
    fun notifyPageBecameActive() {
        notifyLightSync()
        appResumeGenerationState.update { it + 1L }
    }

    internal suspend fun claimAppResume(generation: Long): Boolean = appResumeMutex.withLock {
        if (generation <= 0L || generation <= claimedAppResumeGeneration) {
            false
        } else {
            claimedAppResumeGeneration = generation
            true
        }
    }

    /**
     * 教室人数估计首页引导 Banner（请选择教学楼 / 人数仅供参考）
     * 是否已在本登录态关闭。
     */
    var classroomIntroBannerDismissed: Boolean = false

    /**
     * 静默入场期间的「登录中」标记。必须是可观察状态而不是构造常量：
     * 原生壳（M17 玻璃 TabBar）按会话实例装配一级入口，若登录完成就换一个新实例，
     * 整条 tab 栏会重建、各 tab 的返回栈被丢弃。改为在既有实例上更新，宿主只换状态不换人。
     */
    private var entryLoggingInValue: Boolean by mutableStateOf(entryLoggingIn)
    var entryLoggingIn: Boolean
        get() = entryLoggingInValue
        set(value) { entryLoggingInValue = value; entryLoginState.value = value }
}

/**
 * 可压入原生导航的页面，包括独立账号设置；是否实际压栈由窗口宽度与底栏配置决定。
 * Android 紧凑窗口会用此处校验 Activity 路由，遗漏会导致页面打开后立即关闭。
 */
fun isNativeDetailRoute(routeId: String): Boolean =
    team.bjtuss.bjtuselfservice.shared.feature.shell.AppSection.entries.any {
        it.name == routeId &&
            it.campusEntry == null &&
            it != team.bjtuss.bjtuselfservice.shared.feature.shell.AppSection.HOME &&
            it != team.bjtuss.bjtuselfservice.shared.feature.shell.AppSection.MORE
    } || routeId == "CLASSROOM_DETAIL" ||
        routeId == "CLASSROOM_OCCUPANCY_DETAIL" ||
        routeId == "HOMEWORK_DETAIL" ||
        routeId == team.bjtuss.bjtuselfservice.shared.feature.shell.ASSIGNMENT_DETAIL_ROUTE_ID ||
        routeId == team.bjtuss.bjtuselfservice.shared.feature.shell.MANUAL_ASSIGNMENT_DETAIL_ROUTE_ID ||
        routeId == "EXAM_DETAIL" ||
        routeId == "MAILBOX_DETAIL" ||
        routeId == "MAILBOX_COMPOSE" ||
        routeId == "CITEL_DETAIL" ||
        routeId == "CITEL_SETTINGS" ||
        routeId == CITEL_BATCH_CACHE_ROUTE_ID ||
        routeId == AI_ASSISTANT_SETTINGS_ROUTE_ID ||
        routeId == APPEARANCE_ROUTE_ID ||
        routeId == NAVIGATION_SETTINGS_ROUTE_ID ||
        routeId == STORAGE_USAGE_ROUTE_ID ||
        routeId == "PHYVLAB_DETAIL" ||
        routeId == PHYVLAB_SETTINGS_ROUTE_ID ||
        routeId == PHYSICS_DEMO_SETTINGS_ROUTE_ID ||
        routeId == PHYSICS_DEMO_ROUTE_ID ||
        routeId == "PHYSICS_LAB_SETTINGS" ||
        routeId == team.bjtuss.bjtuselfservice.shared.feature.shell.PLAYBACK_DETAIL_ROUTE_ID ||
        routeId == team.bjtuss.bjtuselfservice.shared.feature.shell.PLAYBACK_PLAYER_ROUTE_ID
