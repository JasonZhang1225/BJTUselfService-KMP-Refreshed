package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.runtime.Stable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.AuthenticatedSession
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.phyVlabDebug
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentSource

/**
 * 页面可以发起的动作。只暴露“做什么”，不暴露模型和状态；
 * 具体选择/压栈/刷新分别交给模型与 [ShellRefresher]，页面不需要知道实现。
 */
@Stable
internal class ShellActions(
    private val session: AuthenticatedSession,
    private val navigator: ShellNavigator,
    private val scope: CoroutineScope,
    private val refresher: ShellRefresher,
    private val view: ShellViewState,
    /** 当前页刷新（section/route 由壳层在调用时决定）。 */
    private val refreshAction: () -> Unit,
) {
    fun navigateToSection(target: AppSection) {
        val preferences = session.settingsModel.state.value.preferences
        navigator.navigateToSection(target, preferences, bottomNavSections(preferences, navigator.navigationLayout))
    }

    fun openNativeRoute(routeId: String) {
        navigator.openNativeRoute(routeId)
    }

    fun refresh() {
        refreshAction()
    }

    fun refreshAssignmentSource(source: AssignmentSource) {
        refresher.refreshAssignmentSource(source)
    }

    fun retryPhyVlabDetail() {
        refresher.retryPhyVlabDetail()
    }

    fun openPhyVlabSettings() {
        navigator.openPhyVlabSettings()
    }

    fun openExamDetail(examId: Int) {
        session.examScheduleModel.showExamDetails(examId)
        navigator.pushOrOpen(ExamDetailRoute, EXAM_DETAIL_ROUTE_ID)
    }

    fun startMailboxCompose() {
        if (navigator.useNativeSecondaryRoutes) navigator.openNativeRoute(MAILBOX_COMPOSE_ROUTE_ID)
        scope.launch { session.mailboxModel.startCompose() }
    }

    fun logout() = session.onLogout()

    fun openPhyVlabCaptcha(fromAssignments: Boolean) {
        openPhyVlabCaptcha(if (fromAssignments) PhyVlabCaptchaOrigin.ASSIGNMENTS else PhyVlabCaptchaOrigin.HOME_SYNC)
    }

    /** 物理在线页面常驻的「手动完成人机验证」入口：自动失败后用户仍能自己点一次。 */
    fun requestManualPhyVlabCaptcha() {
        openPhyVlabCaptcha(PhyVlabCaptchaOrigin.PHYVLAB_PAGE)
    }

    private fun openPhyVlabCaptcha(origin: PhyVlabCaptchaOrigin) {
        // The native sync sheet can cover the Compose host while this account lookup runs.
        phyVlabDebug("openPhyVlabCaptcha requested origin=$origin alreadyOpen=${view.phyVlabCaptchaAccount.value != null}")
        scope.launch(Dispatchers.Main.immediate) {
            if (view.phyVlabCaptchaAccount.value != null) return@launch
            val account = session.phyVlabAccountModel?.credentials()
            phyVlabDebug("openPhyVlabCaptcha credentialsLoaded=${account != null}")
            if (account == null) return@launch
            // 自动登录可能还在探测验证码；等它结束再打开面板，避免两个流程并发 submitLogin。
            session.phyVlabModel.awaitAutoLoginIdle()
            if (view.phyVlabCaptchaAccount.value != null) return@launch
            view.phyVlabCaptchaOrigin.value = origin
            view.phyVlabCaptchaAccount.value = account
            view.homeSyncDialogVisible.value = false
            view.aggregateSyncDialogVisible.value = false
        }
    }

    fun closePhyVlabCaptcha() {
        val origin = view.phyVlabCaptchaOrigin.value
        phyVlabDebug("closePhyVlabCaptcha origin=$origin")
        view.phyVlabCaptchaAccount.value = null
        view.phyVlabCaptchaOrigin.value = null
        when (origin) {
            PhyVlabCaptchaOrigin.ASSIGNMENTS -> view.aggregateSyncDialogVisible.value = true
            PhyVlabCaptchaOrigin.HOME_SYNC -> view.homeSyncDialogVisible.value = true
            PhyVlabCaptchaOrigin.PHYVLAB_PAGE, null -> Unit
        }
    }

    fun refreshPhyVlabAfterLogin() { session.refreshService?.refreshPhyVlabAfterAccountSaved() }
}
