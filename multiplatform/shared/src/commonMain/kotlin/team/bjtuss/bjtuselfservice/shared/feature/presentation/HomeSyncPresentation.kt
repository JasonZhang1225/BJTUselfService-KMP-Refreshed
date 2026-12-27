package team.bjtuss.bjtuselfservice.shared.feature.presentation

import team.bjtuss.bjtuselfservice.shared.auth.EntryMode
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseScheduleContentSource
import team.bjtuss.bjtuselfservice.shared.feature.exam.ExamScheduleContentSource
import team.bjtuss.bjtuselfservice.shared.feature.grade.GradeContentSource
import team.bjtuss.bjtuselfservice.shared.feature.homework.HomeworkContentSource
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
    citelFailureDetail: String? = null,
    physicsDemoEnabled: Boolean = false,
    physicsDemoBusy: Boolean = false,
    physicsDemoFailed: Boolean = false,
    physicsDemoReady: Boolean = false,
    entryMode: EntryMode = EntryMode.ONLINE,
    calendarBusy: Boolean = false,
    calendarReady: Boolean = false,
    calendarFailed: Boolean = false,
    calendarPartial: Boolean = false,
    cachedSources: Set<String> = emptySet(),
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
                EntryMode.OFFLINE_CERTIFICATE -> "学校登录服务证书校验失败，正在显示本地缓存"
                EntryMode.OFFLINE_RESPONSE -> "学校登录页响应异常，正在显示本地缓存"
                EntryMode.OFFLINE -> "无法连接 MIS，正在显示本地缓存"
                EntryMode.LOGIN_REQUIRED -> "登录已失效，需要重新登录"
                EntryMode.ONLINE -> "本轮同步失败"
            },
        ),
    )
    // 只有依赖统一认证的来源受入口状态约束，独立账号和公开数据各自报告结果。
    fun schoolItem(title: String, busy: Boolean, failed: Boolean, ready: Boolean,
                   busyDetail: String, failureDetail: String = "本轮同步失败"): HomeSyncItem {
        val blocked = isLoggingIn || entryFailed
        val detail = when {
            isLoggingIn -> "等待登录完成"
            title in cachedSources -> "未同步，仅显示本地缓存"
            entryFailed -> "未同步，等待统一身份认证"
            else -> "等待同步"
        }
        return homeSyncItem(title, busy && !blocked, failed && !blocked, ready && !blocked,
            busyDetail, failureDetail, waitingDetail = detail)
    }
    add(
        schoolItem(
            title = "首页账户状态",
            busy = homeBusy,
            failed = homeFailed,
            ready = homeReady,
            busyDetail = "正在读取邮箱与校园账户状态",
        ),
    )
    add(
        schoolItem(
            title = "成绩",
            busy = gradeBusy,
            failed = gradeFailed,
            ready = gradeReady,
            busyDetail = "正在同步成绩",
            failureDetail = gradeFailureDetail ?: "本轮同步失败",
        ),
    )
    add(
        schoolItem(
            title = "课程表",
            busy = courseBusy,
            failed = courseFailed,
            ready = courseReady,
            busyDetail = "正在同步课表",
            failureDetail = courseFailureDetail ?: "本轮同步失败",
        ),
    )
    add(homeSyncItem(
        title = "校历周数", busy = calendarBusy, failed = calendarFailed,
        ready = calendarReady, busyDetail = "正在校准教学周",
        failureDetail = "暂时无法获取校历，课表同步结果不受影响",
        successDetail = if (calendarPartial) "已核对本周，完整校历暂不可用" else "已完成",
        waitingDetail = if ("校历周数" in cachedSources) "仅显示本地校历" else "等待同步",
    ))
    add(
        schoolItem(
            title = "课程平台作业",
            busy = homeworkBusy,
            failed = homeworkFailed,
            ready = homeworkReady,
            busyDetail = "正在同步作业",
            failureDetail = homeworkFailureDetail ?: "本轮同步失败",
        ),
    )
    add(
        schoolItem(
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
            busyDetail = "正在读取作业折扣与截止时间", failureDetail = citelFailureDetail ?: "本轮同步失败", primary = false))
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
    waitingDetail: String = "等待同步",
    successDetail: String = "已完成",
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
        HomeSyncItemState.SUCCESS -> successDetail
        HomeSyncItemState.WAITING -> waitingDetail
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
        homeReady = homeState.refreshedFromNetwork,
        gradeBusy = gradeState.isLoading || gradeState.isRefreshing,
        gradeFailed = gradeState.failure != null,
        gradeReady = gradeState.source == GradeContentSource.NETWORK,
        gradeFailureDetail = gradeState.failure?.name?.let(::syncFailureReasonLabel),
        homeworkBusy = homeworkState.isLoading || homeworkState.isRefreshing,
        homeworkFailed = homeworkState.failure != null,
        homeworkReady = homeworkState.source == HomeworkContentSource.NETWORK,
        homeworkFailureDetail = homeworkState.failure?.name?.let(::syncFailureReasonLabel),
        examBusy = examState.isLoading || examState.isRefreshing,
        examFailed = examState.failure != null,
        examReady = examState.source == ExamScheduleContentSource.NETWORK,
        examFailureDetail = examState.failure?.name?.let(::syncFailureReasonLabel),
        courseBusy = courseState.isLoading || courseState.isRefreshing,
        courseFailed = courseState.failure != null,
        courseReady = courseState.source == CourseScheduleContentSource.NETWORK,
        courseFailureDetail = courseState.failure?.name?.let(::syncFailureReasonLabel),
        calendarBusy = courseState.isCalendarLoading,
        calendarReady = courseState.weekResolved,
        calendarFailed = courseState.calendarFailed,
        calendarPartial = courseState.currentWeekOnly,
        cachedSources = buildSet {
            if (homeState.status != null) add("首页账户状态")
            if (gradeState.source != null) add("成绩")
            if (courseState.source != null) add("课程表")
            if (homeworkState.source != null) add("课程平台作业")
            if (examState.source != null) add("考试安排")
            if (courseState.homeAcademicWeeks.isNotEmpty()) add("校历周数")
        },
        physicsLabEnabled = physicsLabEnabled,
        physicsLabBusy = physicsLabState.refreshing,
        physicsLabFailed = physicsLabState.failed,
        physicsLabReady = physicsLabState.synced && !physicsLabState.fromCache,
        physicsDemoEnabled = physicsDemoState.enabled,
        physicsDemoBusy = physicsDemoState.refreshing,
        physicsDemoFailed = physicsDemoState.failed,
        physicsDemoReady = physicsDemoState.synced && !physicsDemoState.fromCache,
        citelEnabled = citelEnabled,
        citelBusy = citelState.refreshing,
        citelFailed = citelState.failed,
        citelFailureDetail = citelState.message.takeIf { citelState.failed },
        citelReady = citelState.lastSync != null && !citelState.fromCache,
        phyVlabEnabled = phyVlabEnabled,
        phyVlabBusy = phyVlabEnabled && phyVlabState.isLoading,
        phyVlabFailed = phyVlabEnabled && (phyVlabState.failure != null || phyVlabState.accountLoginRequired),
        phyVlabReady = phyVlabEnabled && phyVlabState.contentSource == PhyVlabContentSource.NETWORK,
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
