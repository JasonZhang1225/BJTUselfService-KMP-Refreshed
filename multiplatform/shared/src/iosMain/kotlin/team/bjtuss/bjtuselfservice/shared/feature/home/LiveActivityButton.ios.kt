package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIAction
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIButton
import platform.UIKit.UIColor
import platform.UIKit.UIImage
import platform.UIKit.UIMenu
import platform.UIKit.UIMenuElementAttributesDestructive
import platform.UIKit.UIMenuOptionsDisplayInline

// 与 iosApp/iosApp/CourseLiveActivityCoordinator.swift 的 CourseLiveActivityBridge 一一对应。
private const val COMMAND_NOTIFICATION = "BJTULiveActivityCommand"
private const val STATUS_NOTIFICATION = "BJTULiveActivityStatusDidChange"
private const val SUPPORTED_KEY = "BJTULiveActivity.supported"
private const val ENABLED_KEY = "BJTULiveActivity.enabled"
private const val ACTIVE_ID_KEY = "BJTULiveActivity.activeId"
private const val LEAD_MINUTES_KEY = "BJTULiveActivity.leadMinutes"

/** 课前多久自动出现，与 Swift `courseLiveActivityLeadMinuteOptions` / `courseLiveActivityDefaultLeadMinutes` 一致。 */
private val LEAD_MINUTE_OPTIONS = listOf(10, 20)
private const val DEFAULT_LEAD_MINUTES = 10

private data class LiveActivityStatus(
    /** 系统设置里允许实时活动。 */
    val enabled: Boolean,
    /** 正在显示的那一项（[LiveActivityTarget.id]）。 */
    val activeId: String?,
    /** 课前多少分钟自动出现。 */
    val leadMinutes: Int,
)

/** 宿主协调器还没写过状态时返回 null，不显示按钮。 */
private fun readLiveActivityStatus(): LiveActivityStatus? {
    val defaults = NSUserDefaults.standardUserDefaults
    if (!defaults.boolForKey(SUPPORTED_KEY)) return null
    val lead = defaults.integerForKey(LEAD_MINUTES_KEY).toInt().takeIf { it in LEAD_MINUTE_OPTIONS } ?: DEFAULT_LEAD_MINUTES
    return LiveActivityStatus(defaults.boolForKey(ENABLED_KEY), defaults.stringForKey(ACTIVE_ID_KEY), lead)
}

@Composable
private fun rememberLiveActivityStatus(): LiveActivityStatus? {
    var status by remember { mutableStateOf(readLiveActivityStatus()) }
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val token = center.addObserverForName(
            name = STATUS_NOTIFICATION,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ -> status = readLiveActivityStatus() }
        status = readLiveActivityStatus()
        onDispose { center.removeObserver(token) }
    }
    return status
}

/**
 * - start：立即显示这一项（可早于自动出现的时间），也用于误关后重新开启；
 * - arm：恢复“课前 N 分钟自动显示”，不立即出现；
 * - lead：只换了提前时间（已写入 UserDefaults），让宿主重新对齐；
 * - stop：关闭，这一项不再自动出现。
 */
private fun sendLiveActivityCommand(action: String, target: LiveActivityTarget) {
    val info = mapOf<Any?, Any?>(
        "action" to action,
        "id" to target.id,
        "day" to target.date.toString(),
        "name" to target.name,
        "place" to target.place,
        "teacher" to target.teacher,
        "startMinute" to target.startMinute.toString(),
        "endMinute" to target.endMinute.toString(),
        "color" to target.color.toString(),
        "kind" to target.kind,
    )
    NSNotificationCenter.defaultCenter.postNotificationName(COMMAND_NOTIFICATION, `object` = null, userInfo = info)
}

@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
@Composable
internal actual fun LiveActivityButton(
    target: LiveActivityTarget,
    modifier: Modifier,
    onOpenCourse: () -> Unit,
    nowMinute: Int?,
    spinSignal: Int,
) {
    val status = rememberLiveActivityStatus()
    if (status == null) {
        // 宿主协调器没接入（旧构建/侧载缺 entitlements）：保留花瓣装饰，点击打开课程详情。
        DecorativePetalButton(target, modifier, onOpenCourse, nowMinute, spinSignal)
        return
    }
    val active = status.activeId == target.id
    var pressed by remember { mutableStateOf(false) }
    val description = when {
        !status.enabled -> "实时活动，已在系统设置中关闭"
        active -> "实时活动，已开启"
        else -> "实时活动，未开启"
    }
    // [LiveActivityPetalSlot] 槽位：花瓣四周留出余量，点按区域仍 ≥48.dp（DESIGN §6）。
    Box(
        modifier.size(LiveActivityPetalSlot),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            // 纸片本身挂无障碍与读屏动作；原生菜单对读屏不可达，所以读屏双击直接开关，
            // 提前时间以自定义操作提供。
            Modifier.matchParentSize().semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = description
                if (!status.enabled) {
                    onClick(label = "前往设置开启") {
                        openLiveActivitySettings()
                        true
                    }
                } else {
                    onClick(label = if (active) "关闭" else "开启") {
                        sendLiveActivityCommand(if (active) "stop" else "start", target)
                        true
                    }
                    customActions = LEAD_MINUTE_OPTIONS.map { minutes ->
                        val selected = if (minutes == status.leadMinutes) "，已选中" else ""
                        CustomAccessibilityAction(leadTitle(target, minutes) + selected) {
                            chooseLeadMinutes(minutes, target, active)
                            true
                        }
                    }
                }
            },
        ) {
            LiveActivityPetal(
                mode = if (active) PetalMode.Active else PetalMode.Idle,
                ongoing = false,
                pressed = pressed,
                focused = false,
                spinSignal = spinSignal,
                modifier = Modifier.align(Alignment.Center),
            )
            UIKitView(
                factory = { LiveActivityMenuButton(onPressedChange = { pressed = it }) },
                modifier = Modifier.matchParentSize(),
                update = { view -> view.menu = buildMenu(target, active, status) },
                onRelease = { view -> view.onPressedChange = {} },
                properties = UIKitInteropProperties(
                    // 默认的协同模式会先扣住触摸约 150ms 判断是否滚动：快速点按弹不出菜单，
                    // 外层卡片还会同时出现按压态。按钮很小，触摸直接交给 UIKit。
                    interactionMode = UIKitInteropInteractionMode.NonCooperative,
                    // 花瓣纸片由 Compose 画（随主题主色变色），原生按钮透明叠在上面只负责弹菜单。
                    placedAsOverlay = true,
                    isNativeAccessibilityEnabled = false,
                ),
            )
        }
    }
}

/** 透明的原生按钮：原生 UIMenu 必须挂在真正的 UIButton 上；按下状态回传给 Compose 纸片。 */
@OptIn(ExperimentalForeignApi::class)
private class LiveActivityMenuButton(
    var onPressedChange: (Boolean) -> Unit,
) : UIButton(
    frame = CGRectMake(
        0.0,
        0.0,
        LiveActivityPetalSlot.value.toDouble(),
        LiveActivityPetalSlot.value.toDouble(),
    ),
) {
    init {
        showsMenuAsPrimaryAction = true
        backgroundColor = UIColor.clearColor
    }

    override fun setHighlighted(highlighted: Boolean) {
        super.setHighlighted(highlighted)
        onPressedChange(highlighted)
    }
}

private fun buildMenu(target: LiveActivityTarget, active: Boolean, status: LiveActivityStatus): UIMenu {
    if (!status.enabled) {
        val settings = UIAction.actionWithTitle(
            title = "前往设置开启",
            image = UIImage.systemImageNamed("gear"),
            identifier = null,
        ) { _ -> openLiveActivitySettings() }
        return UIMenu.menuWithTitle(title = "实时活动已在系统设置中关闭", children = listOf(settings))
    }
    // 选中的提前时间打勾，并记作以后所有课程的默认值；没在显示时顺便恢复这一项的自动出现。
    val leads = LEAD_MINUTE_OPTIONS.map { minutes ->
        UIAction.actionWithTitle(
            title = leadTitle(target, minutes),
            image = if (minutes == status.leadMinutes) UIImage.systemImageNamed("checkmark") else null,
            identifier = null,
        ) { _ -> chooseLeadMinutes(minutes, target, active) }
    }
    val control = if (active) {
        UIAction.actionWithTitle(
            title = "关闭",
            image = UIImage.systemImageNamed("xmark.circle"),
            identifier = null,
        ) { _ -> sendLiveActivityCommand("stop", target) }.also {
            it.attributes = UIMenuElementAttributesDestructive
        }
    } else {
        UIAction.actionWithTitle(
            title = if (isWithinLeadWindow(target, status.leadMinutes)) "重新开启" else "立即开启",
            image = UIImage.systemImageNamed("dot.radiowaves.left.and.right"),
            identifier = null,
        ) { _ -> sendLiveActivityCommand("start", target) }
    }
    return UIMenu.menuWithTitle(
        title = "",
        children = listOf(
            UIMenu.menuWithTitle(
                title = "",
                image = null,
                identifier = null,
                options = UIMenuOptionsDisplayInline,
                children = leads,
            ),
            control,
        ),
    )
}

private fun leadTitle(target: LiveActivityTarget, minutes: Int): String =
    "课前 $minutes 分钟显示 (${team.bjtuss.bjtuselfservice.shared.feature.widget.widgetClock((target.startMinute - minutes).coerceAtLeast(0), target.date)})"

/** 记作以后所有课程的默认提前时间；没在显示时顺便恢复这一项的自动出现。 */
private fun chooseLeadMinutes(minutes: Int, target: LiveActivityTarget, active: Boolean) {
    NSUserDefaults.standardUserDefaults.setInteger(minutes.toLong(), LEAD_MINUTES_KEY)
    sendLiveActivityCommand(if (active) "lead" else "arm", target)
}

private fun openLiveActivitySettings() {
    NSURL.URLWithString(UIApplicationOpenSettingsURLString)?.let {
        UIApplication.sharedApplication.openURL(it, options = emptyMap<Any?, Any?>(), completionHandler = null)
    }
}

/** 已到课前 N 分钟：此时没在显示说明被关掉了，按钮叫“重新开启”。 */
private fun isWithinLeadWindow(target: LiveActivityTarget, leadMinutes: Int): Boolean {
    // 课程的日期和分钟都是北京时间，“现在”也按北京时间取才能直接比较。
    val now = Clock.System.now().toLocalDateTime(team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone)
    if (now.date != target.date) return now.date > target.date
    val minute = now.hour * 60 + now.minute
    return minute >= target.startMinute - leadMinutes
}

/** iOS 实时活动有单独的系统开关，不依赖通知权限，不必先问。 */
@Composable
internal actual fun rememberLiveActivityPermissionIntro(): LiveActivityPermissionIntro? = null
