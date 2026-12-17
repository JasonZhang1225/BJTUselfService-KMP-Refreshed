package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.runtime.Composable
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import androidx.compose.runtime.Stable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import team.bjtuss.bjtuselfservice.shared.AuthenticatedSession
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.files.DirectoryGateway
import team.bjtuss.bjtuselfservice.shared.files.FileGateway
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionStore
import team.bjtuss.bjtuselfservice.shared.calendar.SystemCalendarGateway

/**
 * 一次登录态下页面可以读取的全部上下文。
 *
 * 目的地分别读取展示数据，动作 [actions] 和页面局部交互 [view] 由当前宿主装配。
 * 原生壳/窗口信息 [chrome]。壳层只负责装配这几组对象，不再直接理解业务状态。
 */
@Stable
internal class ShellUi(
    val session: AuthenticatedSession,
    val platform: PlatformInfo,
    val navigator: ShellNavigator,
    val actions: ShellActions,
    val view: ShellViewState,
    val chrome: ShellChrome,
    val scope: kotlinx.coroutines.CoroutineScope,
) {
    val entryLoggingIn: Boolean get() = chrome.entryLoggingIn
    val sessionRecoveryInProgress: Boolean get() = chrome.sessionRecoveryInProgress
    val compactBottomBarOverlayPadding: Dp get() = chrome.compactBottomBarOverlayPadding

    /** 唯一一条「紧凑底栏是否出现」判断：绘制与净空都读它。 */
    val showsCompactBottomBar: Boolean get() = chrome.showsCompactBottomBar
}

/** 页面骨架/顶栏依赖但不属于业务的数据。 */
@Stable
internal class ShellChrome(
    val navigationSections: List<AppSection>,
    val entryLoggingIn: Boolean,
    val sessionRecoveryInProgress: Boolean,
    val compactBottomBarOverlayPadding: Dp,
    /** 一级入口且底栏由 Compose 绘制时为 true；ShellLayout 与 ShellPageScaffold 共用。 */
    val showsCompactBottomBar: Boolean,
    /** 底栏上报的完整遮挡高度（栏高 + 悬浮间距 + 系统安全区）。 */
    val onCompactBottomBarMeasured: (Dp) -> Unit,
    val nativeNavigationEnabled: Boolean,
    val useNativeTitleBar: Boolean,
    val popBackStack: () -> Unit,
    val onNativeTitleChanged: (String) -> Unit,
    val onNativeActionChanged: (NativeBarAction?) -> Unit,
    val onOpenExternalUrl: (String) -> Unit,
    val fileGateway: FileGateway,
    val directoryGateway: DirectoryGateway,
    val nativeHostState: NativeHostState,
    val systemCalendarGateway: SystemCalendarGateway,
    val assignmentCompletionStore: AssignmentCompletionStore?,
)

/** 手动验证码面板的打开来源；关闭面板时据此决定是否恢复原来的同步弹层。 */
internal enum class PhyVlabCaptchaOrigin {
    HOME_SYNC,
    ASSIGNMENTS,

    /** 物理在线页面上的「手动完成人机验证」入口：关闭后不恢复任何同步弹层。 */
    PHYVLAB_PAGE,
}

/** 页面级交互状态：跨页面导航时保持原生命周期（与上一个版本的壳层状态一致）。 */
@Stable
internal class ShellViewState(
    session: AuthenticatedSession,
    val homeTodayRequest: MutableState<Int>,
    val homeTodaySelected: MutableState<Boolean>,
    val homeSyncDialogVisible: MutableState<Boolean>,
    val citelSyncDialogVisible: MutableState<Boolean>,
    val aggregateSyncDialogVisible: MutableState<Boolean>,
    val partialSyncFailureDialogItems: MutableState<List<String>?>,
    val assignmentSearch: PageSearchState,
) {
    val phyVlabCaptchaAccount = mutableStateOf<Credentials?>(null)
    val phyVlabCaptchaOrigin = mutableStateOf<PhyVlabCaptchaOrigin?>(null)
    val showCourseCalendarExport = mutableStateOf(false)
    val classroomIntroBannerDismissed = mutableStateOf(session.classroomIntroBannerDismissed)
    /** 独立播放页进入全屏时隐藏宽屏侧栏，退出或离页时恢复。 */
    val playbackFullscreen = mutableStateOf(false)
}

internal val LocalShellUi = staticCompositionLocalOf<ShellUi> {
    error("ShellUi is not provided; AuthenticatedAppShell must wrap its destinations.")
}

@Composable
internal fun rememberShellViewState(session: AuthenticatedSession): ShellViewState {
    val homeTodayRequest = remember { mutableStateOf(0) }
    val homeTodaySelected = remember { mutableStateOf(true) }
    val homeSyncDialogVisible = remember { mutableStateOf(false) }
    val citelSyncDialogVisible = remember { mutableStateOf(false) }
    val aggregateSyncDialogVisible = remember { mutableStateOf(false) }
    val partialSyncFailureDialogItems = remember { mutableStateOf<List<String>?>(null) }
    val assignmentSearch = remember { PageSearchState() }
    return remember(session) {
        ShellViewState(
            session,
            homeTodayRequest,
            homeTodaySelected,
            homeSyncDialogVisible,
            citelSyncDialogVisible,
            aggregateSyncDialogVisible,
            partialSyncFailureDialogItems,
            assignmentSearch,
        )
    }
}
