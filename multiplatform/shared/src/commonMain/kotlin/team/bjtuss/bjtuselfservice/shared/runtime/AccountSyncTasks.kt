package team.bjtuss.bjtuselfservice.shared.runtime

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import team.bjtuss.bjtuselfservice.shared.feature.shell.*
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.bjtuss.bjtuselfservice.shared.AuthenticatedSession
import team.bjtuss.bjtuselfservice.shared.auth.EntryMode
import team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleSyncFailure
import team.bjtuss.bjtuselfservice.shared.data.exam.ExamScheduleSyncFailure
import team.bjtuss.bjtuselfservice.shared.data.grade.GradeSyncFailure
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusFailure
import team.bjtuss.bjtuselfservice.shared.data.homework.HomeworkSyncFailure
import team.bjtuss.bjtuselfservice.shared.feature.classroomoccupancy.ClassroomOccupancyQueryState
import team.bjtuss.bjtuselfservice.shared.feature.mailbox.MailboxFailure
import team.bjtuss.bjtuselfservice.shared.feature.mailbox.MailboxUiState
import team.bjtuss.bjtuselfservice.shared.logging.AppLog
import team.bjtuss.bjtuselfservice.shared.logging.SyncTiming

private const val LIGHT_SYNC_MIN_INTERVAL_MILLIS = 30_000L

/** Account-owned automatic work. UI hosts supply route data, never own these jobs. */
internal class AccountSyncTasks(
    private val session: AuthenticatedSession,
    private val scope: CoroutineScope,
    private val refresher: AccountRefresher,
) {
    private val settingsModel = session.settingsModel
    val recoveryInProgress get() = refresher.recoveryInProgress
    private val onRecoveryStateChanged: (Boolean) -> Unit = refresher::setRecoveryState
    private val login = session.entryLoginState
    private val physicsLab = settingsModel.state.map { it.preferences.isPhysicsLabEnabled }.distinctUntilChanged()
    private val citel = settingsModel.state.map { it.preferences.isCitelEnabled }.distinctUntilChanged()
    private val phyVlab = settingsModel.state.map { it.preferences.isPhyVlabEnabled }.distinctUntilChanged()
    private val physicsLabEnabled get() = settingsModel.state.value.preferences.isPhysicsLabEnabled
    private val citelEnabled get() = settingsModel.state.value.preferences.isCitelEnabled
    private val phyVlabEnabled get() = settingsModel.state.value.preferences.isPhyVlabEnabled
    private val entryLoggingIn get() = login.value
    /** 只有在线入场才允许启动依赖 MIS 的同步；独立校园账号来源与公开检查另行按 `!entryLoggingIn` 启动。 */
    private val entryOnline get() = !entryLoggingIn && session.entryMode == EntryMode.ONLINE
    /** 离线态允许前台/恢复时静默重连；明确需要重新登录时不再自动提交密码。 */
    private val entryAutoRetryAllowed
        get() = !entryLoggingIn && session.entryMode != EntryMode.LOGIN_REQUIRED
    private var started = false
    private val mutableHomeCacheReady = MutableStateFlow(false)
    val homeCacheReady = mutableHomeCacheReady.asStateFlow()

    /** Idempotent across root reconstruction and native page creation. */
    fun start(onHomeCacheReady: () -> Unit = {}) {
        if (started) return
        started = true
        startObservers()
        if (!homeCacheReady.value) {
            observe {
                restoreHomeCache()
                mutableHomeCacheReady.value = true
                onHomeCacheReady()
            }
        } else {
            // 恢复已由其它入口完成时只启动发布器，避免重复恢复。
            scope.launch { onHomeCacheReady() }
        }
    }

    private suspend fun restoreHomeCache() = withContext(Dispatchers.Default) {
        // 只读本账号的缓存。在首个首页快照装好之前，自动同步和页面宿主都不会访问这些模型。
        val loaders = listOf<suspend () -> Unit>(
            { session.courseScheduleModel.initialize(refreshFromNetwork = false) },
            // 课程性质（必修/限选/任选…）由成绩模型承载；不在这里恢复，课表首帧会全部变灰。
            { session.gradeModel.initialize(refreshFromNetwork = false) },
            { session.homeworkModel.initialize(refreshFromNetwork = false) },
            { session.examScheduleModel.initialize(refreshFromNetwork = false) },
            { session.homeModel.initialize(refreshFromNetwork = false) },
            { session.manualAssignmentModel?.state?.first { !it.loading } },
            { if (phyVlabEnabled) session.phyVlabModel.initialize(refreshFromNetwork = false) },
            { if (citelEnabled) session.citelModel?.initialize() },
            { if (physicsLabEnabled) session.physicsLabModel?.initialize() },
            { session.physicsDemoModel?.initialize() },
        )
        loaders.forEach { load ->
            launch {
                try {
                    load()
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    AppLog.d("AccountSync", "Home cache restore failed: ${error::class.simpleName}")
                }
            }
        }
    }

    private fun startObservers() {
        val gradeModel = session.gradeModel
        val courseScheduleModel = session.courseScheduleModel
        val examScheduleModel = session.examScheduleModel
        val homeworkModel = session.homeworkModel
        val mailboxModel = session.mailboxModel
        val phyVlabModel = session.phyVlabModel

        observeAfterHomeCache { session.phyVlabAccountModel?.initialize() }

        // 仅当前账号持有时钟；切时区或跨零点后，即使没有网络刷新也更新作业和首页时间。
        observeAfterHomeCache {
            while (true) {
                homeworkModel.updateTime()
                delay(30_000L)
            }
        }

        observe {
            refresher.refreshCoordinator.recoveryInProgress.collect { onRecoveryStateChanged(it) }
        }
        observe {
            session.appForegroundGeneration.collect { generation ->
                if (homeCacheReady.value && !entryLoggingIn && session.claimAppForegroundRefresh(generation)) {
                    // 若启动时因彻底断网导致静默查更新失败，回到前台时允许补查一次（成功后本轮不再重复）。
                    launch { settingsModel.checkForUpdate(silentOnMiss = true) }
                    session.homeModel.refreshQuotesIfDue()
                    session.publicDataSource?.refreshIfDue(scope)
                    requestLightSync()
                    if (entryAutoRetryAllowed) {
                        refresher.refreshGlobal(false)
                    }
                }
            }
        }
        observe {
            session.appIdleClickGeneration.collect { generation ->
                if (homeCacheReady.value && !entryLoggingIn && session.claimAppIdleClickRefresh(generation)) {
                    launch { settingsModel.checkForUpdate(silentOnMiss = true) }
                    session.homeModel.refreshQuotesIfDue()
                    session.publicDataSource?.refreshIfDue(scope)
                    requestLightSync()
                    if (entryAutoRetryAllowed) {
                        refresher.refreshGlobal(true)
                    }
                }
            }
        }

        // 回到前台时，教学周仍未确认就补拉校历；已确认过期的当前页再自动重试一次。
        observe {
            session.appResumeGeneration.collect { generation ->
                if (!session.claimAppResume(generation) || !entryAutoRetryAllowed || !homeCacheReady.value) return@collect
                if (!courseScheduleModel.state.value.weekResolved) {
                    courseScheduleModel.ensureCalendarLoaded()
                }
                when (session.activeSyncRoute) {
                    PhyVlabDetailRoute -> refresher.retryIfExpired(
                        operation = { phyVlabModel?.loadSelectedActivityDetail(force = true) },
                        sessionExpired = { refresher.phyVlabDetailExpired },
                    )
                    AppSection.HOME -> coroutineScope {
                        launch {
                            refresher.retryIfExpired(
                                operation = session.homeModel::refresh,
                                sessionExpired = { session.homeModel.state.value.failure == HomeStatusFailure.SESSION_EXPIRED },
                            )
                        }
                        launch {
                            refresher.retryIfExpired(
                                operation = homeworkModel::refresh,
                                sessionExpired = { homeworkModel.state.value.failure == HomeworkSyncFailure.SESSION_EXPIRED },
                            )
                        }
                        launch {
                            refresher.retryIfExpired(
                                operation = examScheduleModel::refresh,
                                sessionExpired = { examScheduleModel.state.value.failure == ExamScheduleSyncFailure.SESSION_EXPIRED },
                            )
                        }
                        launch {
                            refresher.retryIfExpired(
                                operation = courseScheduleModel::refresh,
                                sessionExpired = { courseScheduleModel.state.value.failure == CourseScheduleSyncFailure.SESSION_EXPIRED },
                            )
                        }
                        launch { session.physicsLabModel?.refresh() }
                        launch { session.physicsDemoModel?.refresh() }
                        if (phyVlabEnabled) {
                            launch {
                                refresher.retryIfExpired(
                                    operation = { phyVlabModel?.refresh() },
                                    sessionExpired = { refresher.phyVlabExpired },
                                )
                            }
                        }
                        launch {
                            refresher.retryIfExpired(
                                operation = gradeModel::refresh,
                                sessionExpired = { gradeModel.state.value.failure == GradeSyncFailure.SESSION_EXPIRED },
                            )
                        }
                    }
                    AppSection.GRADES -> refresher.retryIfExpired(
                        operation = gradeModel::refresh,
                        sessionExpired = { gradeModel.state.value.failure == GradeSyncFailure.SESSION_EXPIRED },
                    )
                    AppSection.SCHEDULE -> refresher.retryIfExpired(
                        operation = courseScheduleModel::refresh,
                        sessionExpired = { courseScheduleModel.state.value.failure == CourseScheduleSyncFailure.SESSION_EXPIRED },
                    )
                    AppSection.EXAMS -> refresher.retryIfExpired(
                        operation = examScheduleModel::refresh,
                        sessionExpired = { examScheduleModel.state.value.failure == ExamScheduleSyncFailure.SESSION_EXPIRED },
                    )
                    AppSection.HOMEWORK -> refresher.retryIfExpired(
                        operation = homeworkModel::refresh,
                        sessionExpired = { homeworkModel.state.value.failure == HomeworkSyncFailure.SESSION_EXPIRED },
                    )
                    AppSection.COURSEWARE, AppSection.PLAYBACK -> refresher.retryIfExpired(
                        operation = session.coursewareModel::refresh,
                        sessionExpired = {
                            session.coursewareModel.state.value.failure ==
                                team.bjtuss.bjtuselfservice.shared.data.courseware.CoursewareSyncFailure.SESSION_EXPIRED
                        },
                    )
                    AppSection.CLASSROOMS -> Unit
                    AppSection.CLASSROOM_OCCUPANCY -> refresher.retryIfExpired(
                        operation = session.classroomOccupancyModel::refresh,
                        sessionExpired = {
                            (session.classroomOccupancyModel.state.value.queryState as? ClassroomOccupancyQueryState.Failed)
                                ?.reason ==
                                team.bjtuss.bjtuselfservice.shared.data.classroomoccupancy.ClassroomOccupancySyncFailure.SESSION_EXPIRED
                        },
                    )
                    AppSection.MAILBOX -> refresher.retryIfExpired(
                        operation = mailboxModel::refresh,
                        sessionExpired = {
                            when (val current = mailboxModel.state.value) {
                                MailboxUiState.SessionUnavailable -> true
                                is MailboxUiState.Ready -> current.failure == MailboxFailure.SESSION_EXPIRED
                                else -> false
                            }
                        },
                    )
                    AppSection.PHYVLAB -> if (phyVlabEnabled) {
                        refresher.retryIfExpired(
                            operation = { phyVlabModel?.refresh() },
                            sessionExpired = { refresher.phyVlabExpired },
                        )
                    }
                    else -> Unit
                }
            }
        }

        // 离线/待登录恢复为在线后，补齐一轮首轮数据；协调器会复用仍在途的同源刷新。
        observe {
            var previous = session.entryMode
            session.entryModeState.collect { mode ->
                val reconnected = previous != EntryMode.ONLINE && mode == EntryMode.ONLINE
                previous = mode
                if (reconnected && homeCacheReady.value && !session.entryLoggingIn) {
                    // 离线期间跳过了可选的校园网来源初始化；先补齐本地缓存，再跑一轮全局刷新。
                    restoreHomeCache()
                    session.homeModel.refreshQuotesIfDue()
                    session.publicDataSource?.refreshIfDue(scope)
                    requestLightSync()
                    // 若离线入场时因设备断网未能完成自动更新检查，恢复在线后补查一次。
                    launch { settingsModel.checkForUpdate(silentOnMiss = true) }
                    refresher.refreshGlobal(false)
                }
            }
        }

        // 登录未完成（静默自动登录中）或离线/待登录态不触发依赖主 MIS 会话的自动同步。
        observeAfterHomeCache(login) {
            if (!entryOnline) return@observeAfterHomeCache
            SyncTiming.measure("startup.home-status") { session.homeModel.initialize() }
        }
        observeAfterHomeCache(login) {
            if (!entryOnline) return@observeAfterHomeCache
            val sessionRefresh = SessionRefreshCoordinator(
                reauthenticate = session.reauthenticateSession,
                probeSession = session.probeSession,
                sessionVerifiedAtStart = true,
                onRecoveryStateChanged = onRecoveryStateChanged,
            )
            sessionRefresh.run(
                operation = { SyncTiming.measure("startup.grades") { gradeModel.initialize(refreshFromNetwork = true) } },
                sessionExpired = { gradeModel.state.value.failure == GradeSyncFailure.SESSION_EXPIRED },
            )
            if (gradeModel.state.value.courseTypesByCode == null) {
                gradeModel.ensureProgramCourseTypes()
            }
        }
        observeAfterHomeCache(login) {
            if (!entryOnline) return@observeAfterHomeCache
            val sessionRefresh = SessionRefreshCoordinator(
                reauthenticate = session.reauthenticateSession,
                probeSession = session.probeSession,
                sessionVerifiedAtStart = true,
                onRecoveryStateChanged = onRecoveryStateChanged,
            )
            coroutineScope {
                launch {
                    sessionRefresh.run(
                        operation = { SyncTiming.measure("startup.homework") { homeworkModel.initialize(refreshFromNetwork = true) } },
                        sessionExpired = { homeworkModel.state.value.failure == HomeworkSyncFailure.SESSION_EXPIRED },
                    )
                }
                launch {
                    sessionRefresh.run(
                        operation = { SyncTiming.measure("startup.exams") { examScheduleModel.initialize(refreshFromNetwork = true) } },
                        sessionExpired = { examScheduleModel.state.value.failure == ExamScheduleSyncFailure.SESSION_EXPIRED },
                    )
                    if (examScheduleModel.state.value.failure != null) {
                        delay(LOGIN_SYNC_RETRY_DELAY_MILLIS)
                        sessionRefresh.run(
                            operation = { examScheduleModel.refresh() },
                            sessionExpired = { examScheduleModel.state.value.failure == ExamScheduleSyncFailure.SESSION_EXPIRED },
                        )
                    }
                }
                launch {
                    courseScheduleModel.initialize(refreshFromNetwork = false)
                    sessionRefresh.run(
                        operation = { SyncTiming.measure("startup.schedule") { courseScheduleModel.initialize(refreshFromNetwork = true) } },
                        sessionExpired = {
                            courseScheduleModel.state.value.failure == CourseScheduleSyncFailure.SESSION_EXPIRED
                        },
                    )
                }
            }
        }

        // 首页「新邮件」徽标：登录完成后探测一次收件箱实际未读数。
        observeAfterHomeCache(login) {
            if (!entryOnline) return@observeAfterHomeCache
            SyncTiming.measure("startup.mail-unread") { mailboxModel.refreshUnreadInboxCount() }
        }

        // 独立校园网数据源随账号启动，原生二级页面仅共享状态。
        observeAfterHomeCache(login, citel) {
            val model = session.citelModel ?: return@observeAfterHomeCache
            model.setEnabled(citelEnabled)
            if (citelEnabled && !model.state.value.configured) settingsModel.setCitelEnabled(false)
            if (citelEnabled && !entryLoggingIn) {
                SyncTiming.measure("startup.citel") { model.refreshForAppEntry(0) }
            }
        }
        observeAfterHomeCache(login) {
            val demo = session.physicsDemoModel ?: return@observeAfterHomeCache
            demo.initialize()
            if (!entryLoggingIn) {
                SyncTiming.measure("startup.physics-demo") { demo.refresh(onlyIfUnsynced = true) }
            }
        }
        observeAfterHomeCache(login, physicsLab) {
            val labModel = session.physicsLabModel ?: return@observeAfterHomeCache
            labModel.setEnabled(physicsLabEnabled)
            if (physicsLabEnabled && !labModel.state.value.configured) settingsModel.setPhysicsLabEnabled(false)
            if (physicsLabEnabled && !entryLoggingIn) {
                SyncTiming.measure("startup.physics-lab") { labModel.refreshForAppEntry() }
            }
        }

        // 图书馆：登录后静默同步一次，用于首页借阅到期提醒；原生二级页宿主不重复同步。
        observeAfterHomeCache(login) {
            if (!entryOnline) return@observeAfterHomeCache
            SyncTiming.measure("startup.library") { session.libraryModel.refreshIfNeeded() }
        }

        observeAfterHomeCache(login, phyVlab) {
            if (entryLoggingIn || !phyVlabEnabled) return@observeAfterHomeCache
            phyVlabModel?.initialize(refreshFromNetwork = false)
            SyncTiming.measure("startup.physical-online") { phyVlabModel?.refresh() }
        }


        // 小花词库、公开数据源（公告/节假日）与 SitesGPT 轻量同步（手动作业/忽略/回放进度）独立于学校会话：
        // 离线/待登录启动后照常静默刷新，不触发任何 MIS 全量刷新。
        observeAfterHomeCache(login) {
            if (entryLoggingIn) return@observeAfterHomeCache
            session.homeModel.refreshQuotesIfDue()
            session.publicDataSource?.refreshIfDue(scope)
            requestLightSync()
        }

        // 更新检查访问公开仓库（GitHub/Gitee），独立于学校会话：
        // 即使因学校系统故障进入离线模式或待登录态，也应静默检查更新，确保老用户无需退出登录即可收到修复版。
        observeAfterHomeCache(login) {
            if (entryLoggingIn) return@observeAfterHomeCache
            settingsModel.checkForUpdate(silentOnMiss = true)
        }
    }

    /** 只同步手动作业、忽略状态与回放进度；优先使用移动端会话控制器，桌面端回退到宿主绑定控制器。 */
    private fun requestLightSync() {
        session.notifyLightSync()
        (session.remoteAgent ?: session.hostRemoteAgent)?.requestLightSync(
            delayMillis = 0,
            minIntervalMillis = LIGHT_SYNC_MIN_INTERVAL_MILLIS,
        )
    }

    private fun observeAfterHomeCache(vararg inputs: Flow<*>, block: suspend CoroutineScope.() -> Unit) {
        // 先等缓存就绪再订阅业务流，并按发射快照跳过 login=true；
        // 否则队列里陈旧的 [true, login=true] 会在 login 刚变为 false 后读到实时 false 并重复发请求。
        scope.launch {
            homeCacheReady.first { it }
            if (inputs.isEmpty()) {
                coroutineScope { block() }
            } else {
                combine(inputs.asList()) { it.toList() }.distinctUntilChanged().collectLatest { values ->
                    if (inputs.firstOrNull() === login && values.firstOrNull() == true) return@collectLatest
                    coroutineScope { block() }
                }
            }
        }
    }

    /** Key changes still cancel/restart the affected job, just as the old effect did. */
    private fun observe(vararg inputs: Flow<*>, block: suspend CoroutineScope.() -> Unit) {
        scope.launch {
            if (inputs.isEmpty()) coroutineScope { block() }
            else combine(inputs.asList()) { it.toList() }.distinctUntilChanged().collectLatest {
                coroutineScope { block() }
            }
        }
    }
}
