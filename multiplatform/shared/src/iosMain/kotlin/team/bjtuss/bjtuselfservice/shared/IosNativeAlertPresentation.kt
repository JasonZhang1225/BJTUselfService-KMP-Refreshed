package team.bjtuss.bjtuselfservice.shared

import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDefault
import platform.UIKit.UIAlertActionStyleDestructive
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleAlert
import platform.UIKit.UIViewController
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole
import team.bjtuss.bjtuselfservice.shared.feature.shell.NativeAlertPresentation

/**
 * [team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlert] 的 iOS 实现：系统 `UIAlertController`，
 * 外观（iOS 26 起的液态玻璃）、按钮排布和关闭动画都由 UIKit 负责。
 *
 * 按钮回调按下标取最新一次 [update] 的动作，重组换了闭包也不会调到旧状态。
 * 与 [IosNativeSheetPresenter.SheetHostCoordinator] 协调：若宿主上的 sheet 正在开/关，
 * 先排队等转场完成回调再弹，避免与正在关闭的 sheet 竞争呈现槽位或反复重试。
 */
internal class IosNativeAlertPresentation(
    private val host: IosNativeSheetPresenter.SheetHostCoordinator,
) : NativeAlertPresentation {
    private var title: String = ""
    private var message: String? = null
    private var actions: List<AppleAlertAction> = emptyList()
    private var alert: UIAlertController? = null
    private var nativeActions: List<UIAlertAction> = emptyList()
    private var wantsPresent = false
    private var retryCount = 0
    private var retryToken = 0L

    override fun update(title: String, message: String?, actions: List<AppleAlertAction>) {
        this.title = title
        this.message = message
        this.actions = actions
        val current = alert ?: return
        if (current.title != title) current.title = title
        if (current.message != message) current.message = message
        nativeActions.forEachIndexed { index, nativeAction ->
            val enabled = actions.getOrNull(index)?.enabled ?: false
            if (nativeAction.enabled != enabled) nativeAction.enabled = enabled
        }
    }

    override fun present() {
        wantsPresent = true
        if (alert != null) return
        attemptPresent()
    }

    internal fun presentIfPending() {
        if (!wantsPresent || alert != null) return
        attemptPresent()
    }

    private fun attemptPresent() {
        if (!wantsPresent || alert != null) return
        if (host.isSheetTransitioning()) {
            // sheet 正在关闭或打开：排队等 SheetHostCoordinator 完成回调，同时挂低频兜底定时器防止漏回调。
            host.queueAlert(this)
            scheduleRetry()
            return
        }
        val ownerVc = host.owner()
        if (ownerVc.viewIfLoaded?.window == null) {
            scheduleRetry()
            return
        }
        val presenter = topPresenter(ownerVc)
        val presented = presenter.presentedViewController
        if (
            presenter.isBeingDismissed() ||
            presenter.isBeingPresented() ||
            presented?.isBeingDismissed() == true ||
            presented?.isBeingPresented() == true
        ) {
            scheduleRetry()
            return
        }

        val controller = UIAlertController.alertControllerWithTitle(
            title = title,
            message = message,
            preferredStyle = UIAlertControllerStyleAlert,
        )
        var actionFired = false
        val created = actions.mapIndexed { index, action ->
            UIAlertAction.actionWithTitle(
                title = action.label,
                style = when (action.role) {
                    AppleAlertRole.Default -> UIAlertActionStyleDefault
                    AppleAlertRole.Cancel -> UIAlertActionStyleCancel
                    AppleAlertRole.Destructive -> UIAlertActionStyleDestructive
                },
            ) { _ ->
                if (actionFired) return@actionWithTitle
                actionFired = true
                // UIKit 已在关闭警告框；先断开引用并作废重试令牌，Compose 随后移除组合时不会再去 dismiss。
                if (alert === controller) {
                    alert = null
                    nativeActions = emptyList()
                    wantsPresent = false
                    retryCount = 0
                    retryToken += 1
                    host.clearQueuedAlert(this)
                }
                actions.getOrNull(index)?.onClick?.invoke()
            }.also {
                it.enabled = action.enabled
                controller.addAction(it)
            }
        }
        // 只有一个普通动作配一个取消时，把普通动作设为首选（加粗），与系统确认框一致。
        actions.withIndex()
            .filter { it.value.role == AppleAlertRole.Default }
            .singleOrNull()
            ?.takeIf { actions.any { action -> action.role == AppleAlertRole.Cancel } }
            ?.let { controller.preferredAction = created[it.index] }

        presenter.presentViewController(controller, animated = true, completion = null)
        if (controller.presentingViewController == null) {
            // 别的弹层正在开/关时 UIKit 会拒绝这次呈现；稍后重试，不让弹窗丢失。
            scheduleRetry()
            return
        }
        host.clearQueuedAlert(this)
        retryCount = 0
        retryToken += 1
        alert = controller
        nativeActions = created
    }

    override fun dismiss() {
        wantsPresent = false
        retryCount = 0
        retryToken += 1
        host.clearQueuedAlert(this)
        val current = alert ?: return
        alert = null
        nativeActions = emptyList()
        if (current.presentingViewController != null && !current.isBeingDismissed()) {
            current.dismissViewControllerAnimated(flag = true, completion = null)
        }
    }

    private fun topPresenter(root: UIViewController): UIViewController {
        var top = root
        while (true) {
            val next = top.presentedViewController ?: break
            if (next.isBeingDismissed()) break
            top = next
        }
        return top
    }

    private fun scheduleRetry() {
        if (retryCount >= MAX_ALERT_PRESENT_RETRIES) {
            // 实在弹不出来：仅在当前控制器位于可见窗口时复位 Compose 显示状态，避免后台离屏 tab 误清共享弹窗。
            val visible = host.owner().viewIfLoaded?.window != null
            retryCount = 0
            wantsPresent = false
            retryToken += 1
            host.clearQueuedAlert(this)
            if (visible) {
                val fallback = actions.firstOrNull { it.role == AppleAlertRole.Cancel } ?: actions.singleOrNull()
                fallback?.onClick?.invoke()
            }
            return
        }
        retryCount += 1
        val token = ++retryToken
        dispatch_after(
            dispatch_time(DISPATCH_TIME_NOW, ALERT_PRESENT_RETRY_DELAY_NS),
            dispatch_get_main_queue(),
        ) {
            if (token == retryToken && wantsPresent && alert == null) attemptPresent()
        }
    }
}

private const val MAX_ALERT_PRESENT_RETRIES = 10
private const val ALERT_PRESENT_RETRY_DELAY_NS = 120_000_000L
