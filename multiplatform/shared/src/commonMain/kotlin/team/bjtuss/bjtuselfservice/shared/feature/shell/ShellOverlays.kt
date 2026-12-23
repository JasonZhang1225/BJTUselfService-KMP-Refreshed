package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteAgentConfig
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteAgentStatus
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemotePhase
import team.bjtuss.bjtuselfservice.shared.auth.EntryMode
import team.bjtuss.bjtuselfservice.shared.feature.assignment.*
import team.bjtuss.bjtuselfservice.shared.feature.grade.GradeChangeNoticeDialog
import team.bjtuss.bjtuselfservice.shared.feature.home.LiveActivityPermissionIntroDialog
import team.bjtuss.bjtuselfservice.shared.feature.home.homeSyncDialogTitle
import team.bjtuss.bjtuselfservice.shared.feature.home.rememberLiveActivityPermissionIntro
import team.bjtuss.bjtuselfservice.shared.feature.phyvlab.PhyVlabCaptchaSheet
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataState
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.SitesPersonalSyncSnapshot
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.publicDataSourceSyncItem
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.sitesPersonalSyncItem
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppUpdateResultDialog
import team.bjtuss.bjtuselfservice.shared.feature.settings.IndependentAccountGuideSheet
import team.bjtuss.bjtuselfservice.shared.feature.settings.NavigationGuideSheet
import team.bjtuss.bjtuselfservice.shared.feature.settings.configuredGuideSites
import team.bjtuss.bjtuselfservice.shared.feature.settings.remotePhaseText

@Composable
internal fun ShellOverlays(
    ui: ShellUi,
    forcedRouteId: String?,
) {
    val session = ui.session
    val data = rememberShellData(session, ui.sessionRecoveryInProgress, overlays = true)
    val settingsModel = session.settingsModel
    val settingsState = data.settingsState
    val gradeModel = session.gradeModel
    val gradeState = data.gradeState

    val phyVlabModel = session.phyVlabModel
    val scope = ui.scope
    val citelState = data.citelState
    val entryLoggingIn = ui.entryLoggingIn
    val homeSyncInProgress = data.homeSyncInProgress
    val homeSyncFailureItems = data.homeSyncFailureItems
    val homeSyncItems = data.homeSyncItems
    // 公开数据源与 Sites 个人同步在同步状态面板中各自独立成行，互不合并，也不改变既有 Sites 同步行为。
    val publicDataState = session.publicDataSource?.state?.collectAsState()?.value ?: PublicDataState()
    val remoteAgentController = session.remoteAgent ?: session.hostRemoteAgent
    val remoteStatus = remoteAgentController?.status?.collectAsState()?.value ?: RemoteAgentStatus()
    val remoteConfig = remoteAgentController?.config?.collectAsState()?.value ?: RemoteAgentConfig()
    val syncDetailItems = homeSyncItems + listOf(
        publicDataSourceSyncItem(publicDataState),
        sitesPersonalSyncItem(
            SitesPersonalSyncSnapshot(
                available = remoteAgentController != null,
                paired = remoteConfig.paired,
                phaseRunning = remoteStatus.phase == RemotePhase.RUNNING,
                phaseFailure = remoteStatus.phase == RemotePhase.ACCOUNT_MISMATCH ||
                    remoteStatus.phase == RemotePhase.NEEDS_PAIRING ||
                    remoteStatus.phase == RemotePhase.PROTOCOL_MISMATCH,
                phaseLabel = remotePhaseText(remoteStatus.phase),
                lastSuccessAtEpochSeconds = remoteStatus.lastUploadAt,
                lastError = remoteStatus.lastError,
            ),
        ),
    )
    val navigateToSection: (AppSection) -> Unit = ui.actions::navigateToSection
    val refresh: () -> Unit = ui.actions::refresh
    val openPhyVlabCaptcha: (Boolean) -> Unit = ui.actions::openPhyVlabCaptcha
    val closePhyVlabCaptcha: () -> Unit = ui.actions::closePhyVlabCaptcha
    val refreshPhyVlabAfterLogin: () -> Unit = ui.actions::refreshPhyVlabAfterLogin
    var phyVlabCaptchaAccount by ui.view.phyVlabCaptchaAccount
    var phyVlabCaptchaOrigin by ui.view.phyVlabCaptchaOrigin
    var citelSyncDialogVisible by ui.view.citelSyncDialogVisible
    var homeSyncDialogVisible by ui.view.homeSyncDialogVisible
    var partialSyncFailureDialogItems by ui.view.partialSyncFailureDialogItems

    val showGuideOnThisHost = !entryLoggingIn &&
        (forcedRouteId == null || forcedRouteId == AppSection.HOME.name)
    // 离线和需要重新登录时不询问独立账号。在线后先完成引导，再显示通知权限和更新提示。
    val guide = session.accountGuide?.takeIf { showGuideOnThisHost && data.entryMode == EntryMode.ONLINE }
    if (guide != null) LaunchedEffect(guide) {
        guide.initialize(session::configuredGuideSites)
    }
    val blockingGuideVisible = guide?.blocking == true

    if (citelSyncDialogVisible && !blockingGuideVisible) AppleAlert(
        title = "CITEL 同步状态",
        message = citelState.message ?: if (citelState.fromCache) "本轮尚未同步，当前显示上次同步的缓存。" else "尚未同步 CITEL 作业。",
        actions = listOf(
            AppleAlertAction("关闭", AppleAlertRole.Cancel) { citelSyncDialogVisible = false },
            AppleAlertAction("刷新") {
                citelSyncDialogVisible = false
                scope.launch { session.citelModel?.refresh() }
            },
        ),
        onDismissRequest = { citelSyncDialogVisible = false },
    )

    // 检查结果弹窗放在整个壳内容之后渲染：发现新版本时无论当前在哪个页面都能看到
    // 「前往下载」，不依赖用户停留在设置页（设置页内按钮触发的结果也走同一弹窗）。
    val liveActivityPermissionIntro = if (showGuideOnThisHost && !blockingGuideVisible) {
        rememberLiveActivityPermissionIntro()
    } else {
        null
    }
    when {
        guide != null && guide.showNavigation -> key(guide) {
            NavigationGuideSheet(
                model = settingsModel,
                layout = ui.navigator.navigationLayout,
                // 上一步可能刚验证成功，不能复用引导启动时的站点快照。
                physicsLabConfigured = session.physicsLabModel?.state?.collectAsState()?.value?.configured == true,
                onFinish = guide::finishNavigation,
            )
        }
        guide != null && blockingGuideVisible -> guide.current?.let { site ->
            key(guide, site) { IndependentAccountGuideSheet(session, guide, site) }
        }
        liveActivityPermissionIntro != null -> LiveActivityPermissionIntroDialog(liveActivityPermissionIntro)
        else -> AppUpdateResultDialog(settingsState.updateCheck, settingsModel::dismissUpdateCheck, settingsModel::postponeUpdate)
    }
    partialSyncFailureDialogItems?.takeUnless { blockingGuideVisible }?.let { items ->
        PartialSyncFailureDialog(
            failedItems = items,
            onRetry = {
                partialSyncFailureDialogItems = null
                refresh()
            },
            onDismiss = { partialSyncFailureDialogItems = null },
        )
    }
    if (homeSyncDialogVisible && !blockingGuideVisible) {
        HomeSyncDetailsDialog(
            title = homeSyncDialogTitle(
                isLoggingIn = entryLoggingIn,
                isSyncing = homeSyncInProgress,
                hasFailures = homeSyncFailureItems.isNotEmpty(),
                entryMode = data.entryMode,
            ),
            items = syncDetailItems,
            canRetry = !entryLoggingIn && homeSyncFailureItems.isNotEmpty() && !homeSyncInProgress,
            onRetry = {
                homeSyncDialogVisible = false
                refresh()
            },
            onDismiss = { homeSyncDialogVisible = false },
            onEnterCaptcha = { openPhyVlabCaptcha(false) },
            onOpenLogin = if (data.entryMode == EntryMode.LOGIN_REQUIRED) {
                {
                    homeSyncDialogVisible = false
                    session.returnToLogin?.invoke()
                }
            } else {
                null
            },
        )
    }
    if (!blockingGuideVisible) phyVlabCaptchaAccount?.let { account ->
        PhyVlabCaptchaSheet(
            account = account,
            prepare = phyVlabModel::prepareManualLogin,
            runInAccount = phyVlabModel::runManualLogin,
            submit = phyVlabModel::submitManualLogin,
            onSuccess = {
                // 与自动路径一致：保存会话、通知会话变更、清空失败态，再由会话刷新协调器提交刷新。
                val saved = phyVlabModel.manualLoginSucceeded(account.username)
                refreshPhyVlabAfterLogin()
                saved
            },
            onRejected = phyVlabModel::manualCredentialsRejected,
            onCompleted = {
                phyVlabCaptchaAccount = null
                phyVlabCaptchaOrigin = null
            },
            onDismiss = closePhyVlabCaptcha,
        )
    }
    gradeState.pendingChangeNotice?.takeUnless { blockingGuideVisible }?.let { notice ->
        GradeChangeNoticeDialog(
            changes = notice,
            onDismiss = gradeModel::dismissChangeNotice,
            onOpenGrades = {
                gradeModel.dismissChangeNotice()
                navigateToSection(AppSection.GRADES)
            },
        )
    }

}
