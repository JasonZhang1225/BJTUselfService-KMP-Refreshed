package team.bjtuss.bjtuselfservice.shared.feature.presentation

import team.bjtuss.bjtuselfservice.shared.auth.EntryMode
import team.bjtuss.bjtuselfservice.shared.feature.phyvlab.PhyVlabContentSource
import team.bjtuss.bjtuselfservice.shared.feature.phyvlab.loginMessage

import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSyncItem
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSyncItemState

internal fun buildHomeSyncItems(
    isLoggingIn: Boolean,
    homeBusy: Boolean,
    homeFailed: Boolean,
    homeReady: Boolean,
    gradeBusy: Boolean,
    gradeFailed: Boolean,
    gradeReady: Boolean,
    gradeFailureDetail: String? = null,
    homeworkBusy: Boolean,
    homeworkFailed: Boolean,
    homeworkReady: Boolean,
    homeworkFailureDetail: String? = null,
    examBusy: Boolean,
    examFailed: Boolean,
    examReady: Boolean,
    examFailureDetail: String? = null,
    courseBusy: Boolean,
    courseFailed: Boolean,
    courseReady: Boolean,
    courseFailureDetail: String? = null,
    phyVlabEnabled: Boolean,
    phyVlabBusy: Boolean,
    phyVlabFailed: Boolean,
    phyVlabReady: Boolean,
    phyVlabRequiresCaptcha: Boolean = false,
    phyVlabFailureMessage: String? = null,
    physicsLabEnabled: Boolean = false,
    physicsLabBusy: Boolean = false,
    physicsLabFailed: Boolean = false,
    physicsLabReady: Boolean = false,
    citelEnabled: Boolean = false,
    citelBusy: Boolean = false,
    citelFailed: Boolean = false,
    citelReady: Boolean = false,
    physicsDemoEnabled: Boolean = false,
    physicsDemoBusy: Boolean = false,
    physicsDemoFailed: Boolean = false,
    physicsDemoReady: Boolean = false,
    entryMode: EntryMode = EntryMode.ONLINE,
): List<HomeSyncItem> = buildList {
    val entryFailed = entryMode != EntryMode.ONLINE
    add(
        homeSyncItem(
            title = "统一身份认证",
            busy = isLoggingIn,
            failed = entryFailed && !isLoggingIn,
            ready = !isLoggingIn && !entryFailed,
            busyDetail = "正在检查登录状态",
            failureDetail = when (entryMode) {
                EntryMode.OFFLINE -> "无法连接 MIS，正在显示本地缓存"
                EntryMode.LOGIN_REQUIRED -> "登录已失效，需要重新登录"
                EntryMode.ONLINE -> "本轮同步失败"
            },
        ),
    )
    add(
        homeSyncItem(
            title = "首页账户状态",
            busy = homeBusy,
            failed = homeFailed,
            ready = homeReady,
            busyDetail = "正在读取邮箱与校园账户状态",
        ),
    )
    add(
        homeSyncItem(
            title = "成绩",
            busy = gradeBusy,
            failed = gradeFailed,
            ready = gradeReady,
            busyDetail = "正在同步成绩",
            failureDetail = gradeFailureDetail ?: "本轮同步失败",
        ),
    )
    add(
        homeSyncItem(
            title = "课程表与校历周数",
            busy = courseBusy,
            failed = courseFailed,
            ready = courseReady,
            busyDetail = "正在同步课表并校准教学周",
            failureDetail = courseFailureDetail ?: "本轮同步失败",
        ),
    )
    add(
        homeSyncItem(
            title = "课程平台作业",
            busy = homeworkBusy,
            failed = homeworkFailed,
            ready = homeworkReady,
            busyDetail = "正在同步作业",
            failureDetail = homeworkFailureDetail ?: "本轮同步失败",
        ),
    )
    add(
        homeSyncItem(
            title = "考试安排",
            busy = examBusy,
            failed = examFailed,
            ready = examReady,
            busyDetail = "正在同步考试安排",
            failureDetail = examFailureDetail ?: "本轮同步失败",
        ),
    )
    if (physicsLabEnabled) {
        add(homeSyncItem("物理实验", physicsLabBusy, physicsLabFailed, physicsLabReady,
            busyDetail = "正在读取已选实验（需要校园网）", primary = false))
    }
    if (physicsDemoEnabled) {
        add(homeSyncItem("演示实验", physicsDemoBusy, physicsDemoFailed, physicsDemoReady,
            busyDetail = "正在读取已预约演示实验（需要校园网）", primary = false))
    }
    // 物理相关的三项（都需要校园网）排在一起。
    if (phyVlabEnabled) {
        add(
            homeSyncItem(
                title = "物理在线",
                busy = phyVlabBusy,
                failed = phyVlabFailed,
                ready = phyVlabReady,
                busyDetail = "正在同步物理在线安排（需要校园网）",
                failureDetail = phyVlabFailureMessage ?: "本轮同步失败",
                primary = false,
            ).copy(requiresCaptcha = phyVlabFailed && !phyVlabBusy && phyVlabRequiresCaptcha),
        )
    }
    if (citelEnabled) {
        add(homeSyncItem("CITEL 作业", citelBusy, citelFailed, citelReady,
            busyDetail = "正在读取作业折扣与截止时间", primary = false))
    }
}

internal fun homeSyncItem(
    title: String,
    busy: Boolean,
    failed: Boolean,
    ready: Boolean,
    busyDetail: String,
    failureDetail: String = "本轮同步失败",
    primary: Boolean = true,
): HomeSyncItem {
    val state = when {
        failed -> HomeSyncItemState.FAILED
        busy -> HomeSyncItemState.SYNCING
        ready -> HomeSyncItemState.SUCCESS
        else -> HomeSyncItemState.WAITING
    }
    val detail = when (state) {
        HomeSyncItemState.FAILED -> failureDetail
        HomeSyncItemState.SYNCING -> busyDetail
        HomeSyncItemState.SUCCESS -> "已完成"
        HomeSyncItemState.WAITING -> "等待同步"
    }
    return HomeSyncItem(title = title, detail = detail, state = state, primary = primary)
}

internal fun composeHomeSyncItems(input: PresentationInputs): List<HomeSyncItem> {
    val gradeState = input.gradeState
    val courseState = input.courseState
    val examState = input.examState
    val homeworkState = input.homeworkState
    val phyVlabState = input.phyVlabState
    val citelState = input.citelState
    val physicsLabState = input.physicsLabState
    val physicsDemoState = input.physicsDemoState
    val homeState = input.homeState
    val isLoggingIn = input.entryLoggingIn
    val physicsLabEnabled = input.settingsState.preferences.isPhysicsLabEnabled
    val phyVlabEnabled = input.settingsState.preferences.isPhyVlabEnabled
    val citelEnabled = input.settingsState.preferences.isCitelEnabled
    return buildHomeSyncItems(
        isLoggingIn = isLoggingIn,
        homeBusy = homeState.isRefreshing,
        homeFailed = homeState.failure != null,
        homeReady = homeState.status != null,
        gradeBusy = gradeState.isLoading || gradeState.isRefreshing,
        gradeFailed = gradeState.failure != null,
        gradeReady = gradeState.source != null,
        gradeFailureDetail = gradeState.failure?.name?.let(::syncFailureReasonLabel),
        homeworkBusy = homeworkState.isLoading || homeworkState.isRefreshing,
        homeworkFailed = homeworkState.failure != null,
        homeworkReady = homeworkState.source != null,
        homeworkFailureDetail = homeworkState.failure?.name?.let(::syncFailureReasonLabel),
        examBusy = examState.isLoading || examState.isRefreshing,
        examFailed = examState.failure != null,
        examReady = examState.source != null,
        examFailureDetail = examState.failure?.name?.let(::syncFailureReasonLabel),
        courseBusy = courseState.isLoading || courseState.isRefreshing || courseState.isCalendarLoading,
        courseFailed = courseState.failure != null || courseState.calendarFailed,
        courseReady = courseState.source != null && courseState.weekResolved,
        courseFailureDetail = courseState.failure?.name?.let(::syncFailureReasonLabel)
            ?: if (courseState.calendarFailed) "未获取到本学期校历，保留本地课表" else null,
        physicsLabEnabled = physicsLabEnabled,
        physicsLabBusy = physicsLabState.refreshing,
        physicsLabFailed = physicsLabState.failed,
        physicsLabReady = physicsLabState.synced,
        physicsDemoEnabled = physicsDemoState.enabled,
        physicsDemoBusy = physicsDemoState.refreshing,
        physicsDemoFailed = physicsDemoState.failed,
        physicsDemoReady = physicsDemoState.synced,
        citelEnabled = citelEnabled,
        citelBusy = citelState.refreshing,
        citelFailed = citelState.failed,
        citelReady = citelState.lastSync != null && !citelState.fromCache,
        phyVlabEnabled = phyVlabEnabled,
        phyVlabBusy = phyVlabEnabled && phyVlabState.isLoading,
        phyVlabFailed = phyVlabEnabled && (phyVlabState.failure != null || phyVlabState.accountLoginRequired),
        phyVlabReady = phyVlabEnabled &&
            (phyVlabState.contentSource == PhyVlabContentSource.NETWORK ||
                phyVlabState.courses.isNotEmpty() || phyVlabState.agendaEvents.isNotEmpty()),
        phyVlabRequiresCaptcha = phyVlabState.captchaRequired,
        phyVlabFailureMessage = phyVlabState.loginMessage,
        entryMode = input.entryMode,
    )
}

private fun syncFailureReasonLabel(reasonName: String): String = when (reasonName.uppercase()) {
    "TIMEOUT" -> "请求超时，保留本地缓存"
    "RATE_LIMITED" -> "触发学校频控或繁忙（429/503），保留本地缓存"
    "ACCESS_BLOCKED" -> "请求被学校网关拦截（403），保留本地缓存"
    "SESSION_EXPIRED" -> "登录会话已失效，需要重新登录"
    "MALFORMED_RESPONSE" -> "页面或接口结构变化，解析失败"
    "SECURE_CHANNEL_UNAVAILABLE" -> "通道地址受限，保留本地缓存"
    "NETWORK" -> "网络连接失败，保留本地缓存"
    "CACHE" -> "本地缓存读写失败"
    else -> "本轮同步失败"
}
