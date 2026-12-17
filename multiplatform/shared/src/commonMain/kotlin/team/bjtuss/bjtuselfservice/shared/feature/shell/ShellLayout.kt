package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.getValue
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEvent
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.WindowClass
import team.bjtuss.bjtuselfservice.shared.feature.assignment.*
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas

/**
 * 宽屏 / 桌面路由切换：纯淡入淡出，无缩放、无位移。
 *
 * 时长对照 FlClash `plugins/prism_ui/lib/motion.dart:7 fadeTabDuration = 220ms`（easeInOut）
 * 与 `fade_through.dart:44 PageTransitionSwitcher` 默认 300ms，取两者之间的 280ms。
 * 原来的 180ms 收得太快，用户反馈短窗口（13–14 寸）看不过来。减少动效时仍为 120ms 线性淡变。
 */
internal const val WideRouteFadeMillis = 280
internal const val WideRouteReducedFadeMillis = 120

internal fun wideRouteTransition(reduceMotion: Boolean): ContentTransform {
    val timing =
        if (reduceMotion) tween<Float>(WideRouteReducedFadeMillis, easing = LinearEasing)
        else tween<Float>(WideRouteFadeMillis, easing = FastOutSlowInEasing)
    return ContentTransform(fadeIn(timing), fadeOut(timing), sizeTransform = null)
}

@Composable
internal fun ShellLayout(ui: ShellUi) {
    val session = ui.session
    val profile = session.profile
    val platform = ui.platform
    val navigator = ui.navigator
    val backStack = navigator.backStack
    val currentRoute = navigator.currentRoute
    val section = navigator.sectionFor(currentRoute)
    val preferences by remember(session) { session.settingsModel.state.map { it.preferences }.distinctUntilChanged() }
        .collectAsState(initial = session.settingsModel.state.value.preferences)
    val compactBottomNavSections = ui.chrome.navigationSections
    val phyVlabEnabled = preferences.isPhyVlabEnabled
    val useNativeSecondaryRoutes = navigator.useNativeSecondaryRoutes
    val mailboxState = if (navigator.sectionFor(currentRoute) == AppSection.MAILBOX) {
        val state by session.mailboxModel.state.collectAsState()
        state
    } else null
    val mailboxReady = mailboxState as? team.bjtuss.bjtuselfservice.shared.feature.mailbox.MailboxUiState.Ready
    val mailboxInlineDetail = mailboxBackTarget(
        useNativeSecondaryRoutes = useNativeSecondaryRoutes,
        hasSelectedMessage = mailboxReady?.selectedMessage != null,
        isMessageLoading = mailboxReady?.isMessageLoading == true,
    ) == MailboxBackTarget.LIST
    val mailboxInlineCompose = !useNativeSecondaryRoutes &&
        (mailboxReady?.compose?.isLoading == true ||
            mailboxReady?.compose?.draft != null ||
            mailboxReady?.compose?.failure != null)
    val mailboxBack: () -> Unit = when {
        mailboxInlineCompose -> {
            { ui.scope.launch { session.mailboxModel.cancelCompose() } }
        }
        mailboxInlineDetail -> session.mailboxModel::clearSelectedMessage
        else -> navigator::pop
    }
    val handleBack: () -> Unit = { navigator.back(mailboxBack, mailboxInlineDetail, mailboxInlineCompose) }
    val navigateToSection: (AppSection) -> Unit = { target ->
        if (!ui.chrome.nativeHostState.openCampusShortcut(target.name, ownerRouteId = null)) {
            ui.actions.navigateToSection(target)
        }
    }
    val nativeTabBarEnabled = navigator.nativeTabBarEnabled
    val nativeNavigationEnabled = navigator.nativeNavigationEnabled

    if (navigator.hasForcedRoute) {
        ShellDestination(
            ui = ui,
            route = currentRoute,
            expanded = false,
            modifier = Modifier.fillMaxSize(),
        )
    } else if (navigator.windowClass == WindowClass.Expanded) {
        val reduceMotion = LocalReduceMotion.current
        var sidebarExpanded by rememberSaveable { mutableStateOf(true) }
        val playerImmersive = ui.view.playbackFullscreen.value
        val desktopChrome = LocalDesktopWindowChromeState.current
        val macDesktop = platform.family == PlatformFamily.MacOS && !platform.isWindows
        val chromeMetrics = desktopWindowChromeMetrics(
            platform = platform,
            windowClass = navigator.windowClass,
            chrome = desktopChrome,
            showBrand = false,
        )
        // 宽屏不另画一条双色标题栏：整条 Row 从 y=0 开始，侧栏和主内容区各自消费
        // 自己的顶部留白（macOS 全屏时平滑收回 0）。macOS 宽屏的侧栏留 32.dp 给红黄绿灯，
        // 主内容区只留 6.dp 呼吸边距：标题与右上角按钮贴近窗口顶部，顶部不再空一条带。
        // Windows 仍是两边各 32.dp；顶部拖动/双击由 desktopTitleBarDrag 处理。
        val sidebarTopInset by animateDpAsState(
            targetValue = if (playerImmersive) 0.dp else chromeMetrics.sidebarTopInset,
            animationSpec = if (reduceMotion) snap() else tween(200),
            label = "desktop sidebar top inset",
        )
        val pageTopInset by animateDpAsState(
            targetValue = if (playerImmersive) 0.dp else chromeMetrics.pageTopInset,
            animationSpec = if (reduceMotion) snap() else tween(200),
            label = "desktop page top inset",
        )
        // 照抄 FlClash `app_manager.dart:AppSidebarContainer` + `home.dart:_HomeShell`：
        // 整窗 Row 四边贴齐窗口（`Modifier.fillMaxSize()`，不再有 18.dp 外框与大间距），
        // 侧栏是通高导航轨（上/下/左贴边，右缘 0.5.dp 分隔线），系统安全区只由内部消费一次。
        Box(modifier = Modifier.fillMaxSize()) {
            Row(modifier = Modifier.fillMaxSize()) {
                if (!playerImmersive) {
                    val sidebar: @Composable () -> Unit = {
                        AppSidebar(
                            profile = profile,
                            section = section,
                            showPhyVlab = phyVlabEnabled,
                            sections = compactBottomNavSections,
                            onSectionSelected = { target -> navigateToSection(target) },
                            modifier = Modifier.fillMaxHeight(),
                            expanded = sidebarExpanded,
                            onExpandedChange = { sidebarExpanded = it },
                            topChromeInset = sidebarTopInset,
                        )
                    }
                    if (macDesktop) {
                        // macOS：侧栏顶部红黄绿灯所在的那条空带也属于窗口拖动区。
                        // 外层 Box 的宽度跟随侧栏实时宽度，拖拽层不会伸到右侧主内容区；
                        // 左侧 80.dp 让给原生交通灯按钮。
                        Box(Modifier.fillMaxHeight()) {
                            sidebar()
                            if (desktopChrome.nativeTitleBarActive && sidebarTopInset > 0.dp) {
                                Box(
                                    modifier = Modifier
                                        // 先由侧栏决定 Box 尺寸，再把手势限制在顶部空带内。
                                        .matchParentSize()
                                        .wrapContentHeight(Alignment.Top)
                                        .height(sidebarTopInset)
                                        // 侧栏自身 zIndex=1；拖拽层必须在它之上才能收到按下事件。
                                        .zIndex(2f)
                                        .desktopTitleBarDrag(
                                            chrome = desktopChrome,
                                            ignoreStartWidth = MacTrafficLightsDragExclusion,
                                            primaryButtonOnly = true,
                                        ),
                                )
                            }
                        }
                    } else {
                        sidebar()
                    }
                }
                val wideTransition = wideRouteTransition(reduceMotion)
                CompositionLocalProvider(LocalDesktopPageTopInset provides pageTopInset) {
                    NavDisplay(
                        backStack = backStack,
                        onBack = handleBack,
                        modifier = Modifier.weight(1f).fillMaxHeight().background(MaterialTheme.colorScheme.pageCanvas),
                        transitionSpec = { wideTransition },
                        popTransitionSpec = { wideTransition },
                        predictivePopTransitionSpec = { _: Int -> wideTransition },
                        entryProvider = entryProvider {
                            entry<AppSection> { route ->
                                ShellDestination(
                                    ui = ui,
                                    route = route,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            entry<ClassroomDetailRoute> {
                                ShellDestination(
                                    ui = ui,
                                    route = ClassroomDetailRoute,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            entry<ClassroomOccupancyDetailRoute> {
                                ShellDestination(
                                    ui = ui,
                                    route = ClassroomOccupancyDetailRoute,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            entry<HomeworkDetailRoute> {
                                ShellDestination(
                                    ui = ui,
                                    route = HomeworkDetailRoute,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            entry<AssignmentDetailRoute> {
                                ShellDestination(
                                    ui = ui,
                                    route = AssignmentDetailRoute,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            entry<ManualAssignmentDetailRoute> {
                                ShellDestination(
                                    ui = ui,
                                    route = ManualAssignmentDetailRoute,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            entry<ExamDetailRoute> {
                                ShellDestination(
                                    ui = ui,
                                    route = ExamDetailRoute,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            entry<CitelSettingsRoute> {
                                ShellDestination(
                                    ui = ui,
                                    route = CitelSettingsRoute,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            entry<CitelDetailRoute> {
                                ShellDestination(
                                    ui = ui,
                                    route = CitelDetailRoute,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            entry<PlaybackDetailRoute> {
                                ShellDestination(
                                    ui = ui,
                                    route = PlaybackDetailRoute,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            entry<PlaybackPlayerRoute> {
                                ShellDestination(
                                    ui = ui,
                                    route = PlaybackPlayerRoute,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            entry<PhyVlabDetailRoute> {
                                ShellDestination(
                                    ui = ui,
                                    route = PhyVlabDetailRoute,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            entry<MailboxDetailRoute> {
                                ShellDestination(
                                    ui = ui,
                                    route = MailboxDetailRoute,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            entry<MailboxComposeRoute> {
                                ShellDestination(
                                    ui = ui,
                                    route = MailboxComposeRoute,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            entry<CitelBatchCacheRoute> {
                                ShellDestination(ui, route = CitelBatchCacheRoute, expanded = false, modifier = Modifier.fillMaxSize())
                            }
                            entry<AiAssistantSettingsRoute> {
                                ShellDestination(ui, route = AiAssistantSettingsRoute, expanded = false, modifier = Modifier.fillMaxSize())
                            }
                            entry<AppearanceRoute> {
                                ShellDestination(ui, route = AppearanceRoute, expanded = false, modifier = Modifier.fillMaxSize())
                            }
                            entry<NavigationSettingsRoute> {
                                ShellDestination(ui, route = NavigationSettingsRoute, expanded = true, modifier = Modifier.fillMaxSize())
                            }
                            entry<FlowerQuotesSettingsRoute> {
                                ShellDestination(ui, route = FlowerQuotesSettingsRoute, expanded = false, modifier = Modifier.fillMaxSize())
                            }
                            entry<StorageUsageRoute> {
                                ShellDestination(ui, route = StorageUsageRoute, expanded = false, modifier = Modifier.fillMaxSize())
                            }
                            entry<PhysicsDemoSettingsRoute> {
                                ShellDestination(ui, route = PhysicsDemoSettingsRoute, expanded = false, modifier = Modifier.fillMaxSize())
                            }
                            entry<PhysicsDemoRoute> {
                                ShellDestination(ui, route = PhysicsDemoRoute, expanded = false, modifier = Modifier.fillMaxSize())
                            }
                            entry<PhyVlabSettingsRoute> {
                                ShellDestination(ui, route = PhyVlabSettingsRoute, expanded = false, modifier = Modifier.fillMaxSize())
                            }
                            entry<PhysicsLabSettingsRoute> {
                                ShellDestination(
                                    ui = ui,
                                    route = PhysicsLabSettingsRoute,
                                    expanded = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        },
                    )
                }
            }
            if (!playerImmersive && platform.isWindows && desktopChrome.nativeTitleBarActive && sidebarTopInset > 0.dp) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(sidebarTopInset)
                        .desktopTitleBarDrag(desktopChrome),
                )
            }
        }
    } else {
        val reduceMotion = LocalReduceMotion.current
        val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
        val appleSpatialSpec = spring<androidx.compose.ui.unit.IntOffset>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 320f,
        )
        val appleInteractiveSpec = tween<androidx.compose.ui.unit.IntOffset>(
            durationMillis = 350,
            easing = LinearEasing,
        )
        val androidOffsetSpec = tween<androidx.compose.ui.unit.IntOffset>(
            durationMillis = 350,
            easing = androidPredictiveEasing,
        )
        val androidScaleSpec = tween<Float>(
            durationMillis = 350,
            easing = androidPredictiveEasing,
        )

        // 紧凑端一级 tab 显示底栏；更多子页与详情路由隐藏。底栏在 NavDisplay 外，tab 切换不重建。
        // 是否出现只读壳层那一条判断，避免绘制与净空各判一次而错位。
        val showsCompactBottomBar = ui.showsCompactBottomBar
        val dockBackdrop = rememberCompactDockBackdrop(showsCompactBottomBar && platform.family != PlatformFamily.IOS)
        // 紧凑端非 iOS 底栏一级 Tab 互切方向（+1 向右切页、-1 向左切页），对齐 FlClash `_HomePageView` 横向滑动。
        var compactTabSlideDir by remember { mutableStateOf(0) }
        LaunchedEffect(backStack.size) {
            if (backStack.size > 1) compactTabSlideDir = 0
        }
        val compactTabSlideSpec = tween<IntOffset>(durationMillis = 300, easing = FastOutSlowInEasing)

        val desktopChrome = LocalDesktopWindowChromeState.current
        // 紧凑窗口没有侧栏：材质生效时根画布是透明的，这里必须整窗补实色，
        // 否则页面淡入淡出的间隙会透出桌面壁纸。
        Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
            // 窄窗没有侧栏：Windows 32.dp 空白页色条；macOS 28.dp 居中应用名；
            // 登录页在 LoginScreen 里另有透明版。
            if (!ui.view.playbackFullscreen.value) {
                PlatformWindowTitleBar(
                    platform = platform,
                    windowClass = ui.navigator.windowClass,
                    chrome = desktopChrome,
                    showBrand = true,
                )
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // Android 使用 Navigation 3 的 seekable 场景内核，并按 Google full-screen surface
            // predictive-back 规范让前景 100%→90%、后景 110%→100%，同时保留小幅横向预览。
            // 紧凑端一级底栏互切时（哪怕 Android 二级页走原生 Activity），在同 Activity 内播放 FlClash 式定向横滑。
            // iOS 使用可被 NavDisplay start-edge 手势 seek 的 UINavigationController 空间路径；
            // macOS 的紧凑窗口仍遵守桌面习惯，不播放手机式整页滑动。
            NavDisplay(
                backStack = backStack,
                onBack = handleBack,
                modifier = Modifier.fillMaxSize().then(
                    if (dockBackdrop == null) Modifier
                    else Modifier.captureCompactDockBackdrop(dockBackdrop).background(MaterialTheme.colorScheme.pageCanvas),
                ),
                transitionSpec = {
                    val isCompactTabSlide = !ui.navigator.nativeTabBarEnabled &&
                        platform.family != PlatformFamily.IOS &&
                        showsCompactBottomBar &&
                        compactTabSlideDir != 0
                    when {
                        isCompactTabSlide && reduceMotion ->
                            fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                        isCompactTabSlide -> {
                            val sign = direction * compactTabSlideDir
                            slideInHorizontally(initialOffsetX = { sign * it }, animationSpec = compactTabSlideSpec) togetherWith
                                slideOutHorizontally(targetOffsetX = { -sign * it }, animationSpec = compactTabSlideSpec)
                        }
                        nativeNavigationEnabled ->
                            EnterTransition.None togetherWith ExitTransition.None
                        reduceMotion ->
                            fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                        platform.family == PlatformFamily.Android ->
                            (slideInHorizontally(
                                initialOffsetX = { direction * it / 12 },
                                animationSpec = androidOffsetSpec,
                            ) + scaleIn(
                                initialScale = 0.96f,
                                animationSpec = androidScaleSpec,
                            ) + fadeIn(tween(220))) togetherWith
                                (slideOutHorizontally(
                                    targetOffsetX = { -direction * it / 20 },
                                    animationSpec = androidOffsetSpec,
                                ) + scaleOut(
                                    targetScale = 0.90f,
                                    animationSpec = androidScaleSpec,
                                ) + fadeOut(tween(280)))
                        platform.family == PlatformFamily.IOS ->
                            slideInHorizontally(
                                initialOffsetX = { direction * it },
                                animationSpec = appleSpatialSpec,
                            ) togetherWith slideOutHorizontally(
                                targetOffsetX = { -direction * it / 3 },
                                animationSpec = appleSpatialSpec,
                            )
                        else -> EnterTransition.None togetherWith ExitTransition.None
                    }
                },
                popTransitionSpec = {
                    val isCompactTabSlide = !ui.navigator.nativeTabBarEnabled &&
                        platform.family != PlatformFamily.IOS &&
                        showsCompactBottomBar &&
                        compactTabSlideDir != 0
                    when {
                        isCompactTabSlide && reduceMotion ->
                            fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                        isCompactTabSlide -> {
                            val sign = direction * compactTabSlideDir
                            slideInHorizontally(initialOffsetX = { sign * it }, animationSpec = compactTabSlideSpec) togetherWith
                                slideOutHorizontally(targetOffsetX = { -sign * it }, animationSpec = compactTabSlideSpec)
                        }
                        nativeNavigationEnabled ->
                            EnterTransition.None togetherWith ExitTransition.None
                        reduceMotion ->
                            fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                        platform.family == PlatformFamily.Android ->
                            (slideInHorizontally(
                                initialOffsetX = { -direction * it / 20 },
                                animationSpec = androidOffsetSpec,
                            ) + scaleIn(
                                initialScale = 1.10f,
                                animationSpec = androidScaleSpec,
                            ) + fadeIn(tween(280))) togetherWith
                                (slideOutHorizontally(
                                    targetOffsetX = { direction * it / 20 },
                                    animationSpec = androidOffsetSpec,
                                ) + scaleOut(
                                    targetScale = 0.90f,
                                    animationSpec = androidScaleSpec,
                                ) + fadeOut(tween(220)))
                        platform.family == PlatformFamily.IOS ->
                            slideInHorizontally(
                                initialOffsetX = { -direction * it / 3 },
                                animationSpec = appleSpatialSpec,
                            ) togetherWith slideOutHorizontally(
                                targetOffsetX = { direction * it },
                                animationSpec = appleSpatialSpec,
                            )
                        else -> EnterTransition.None togetherWith ExitTransition.None
                    }
                },
                predictivePopTransitionSpec = { swipeEdge: Int ->
                    val gestureDirection = if (swipeEdge == NavigationEvent.EDGE_RIGHT) -1 else 1
                    when {
                        nativeNavigationEnabled ->
                            EnterTransition.None togetherWith ExitTransition.None
                        reduceMotion ->
                            fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                        platform.family == PlatformFamily.Android ->
                            (slideInHorizontally(
                                initialOffsetX = { -gestureDirection * it / 20 },
                                animationSpec = androidOffsetSpec,
                            ) + scaleIn(
                                initialScale = 1.10f,
                                animationSpec = androidScaleSpec,
                            ) + fadeIn(tween(280))) togetherWith
                                (slideOutHorizontally(
                                    targetOffsetX = { gestureDirection * it / 20 },
                                    animationSpec = androidOffsetSpec,
                                ) + scaleOut(
                                    targetScale = 0.90f,
                                    animationSpec = androidScaleSpec,
                                ) + fadeOut(tween(220)))
                        platform.family == PlatformFamily.IOS ->
                            slideInHorizontally(
                                initialOffsetX = { -gestureDirection * it / 3 },
                                animationSpec = appleInteractiveSpec,
                            ) togetherWith slideOutHorizontally(
                                targetOffsetX = { gestureDirection * it },
                                animationSpec = appleInteractiveSpec,
                            )
                        else -> EnterTransition.None togetherWith ExitTransition.None
                    }
                },
                entryProvider = entryProvider {
                    entry<AppSection> { route ->
                        ShellDestination(
                            ui = ui,
                            route = route,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    entry<ClassroomDetailRoute> {
                        ShellDestination(
                            ui = ui,
                            route = ClassroomDetailRoute,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    entry<ClassroomOccupancyDetailRoute> {
                        ShellDestination(
                            ui = ui,
                            route = ClassroomOccupancyDetailRoute,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    entry<HomeworkDetailRoute> {
                        ShellDestination(
                            ui = ui,
                            route = HomeworkDetailRoute,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    entry<AssignmentDetailRoute> {
                        ShellDestination(
                            ui = ui,
                            route = AssignmentDetailRoute,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    entry<ManualAssignmentDetailRoute> {
                        ShellDestination(
                            ui = ui,
                            route = ManualAssignmentDetailRoute,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    entry<ExamDetailRoute> {
                        ShellDestination(
                            ui = ui,
                            route = ExamDetailRoute,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    entry<CitelSettingsRoute> {
                        ShellDestination(
                            ui = ui,
                            route = CitelSettingsRoute,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    entry<CitelDetailRoute> {
                        ShellDestination(
                            ui = ui,
                            route = CitelDetailRoute,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    entry<PlaybackDetailRoute> {
                        ShellDestination(
                            ui = ui,
                            route = PlaybackDetailRoute,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    entry<PlaybackPlayerRoute> {
                        ShellDestination(
                            ui = ui,
                            route = PlaybackPlayerRoute,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    entry<PhyVlabDetailRoute> {
                        ShellDestination(
                            ui = ui,
                            route = PhyVlabDetailRoute,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    entry<MailboxDetailRoute> {
                        ShellDestination(
                            ui = ui,
                            route = MailboxDetailRoute,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    entry<MailboxComposeRoute> {
                        ShellDestination(
                            ui = ui,
                            route = MailboxComposeRoute,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    entry<CitelBatchCacheRoute> {
                        ShellDestination(ui, route = CitelBatchCacheRoute, expanded = false, modifier = Modifier.fillMaxSize())
                    }
                    entry<AiAssistantSettingsRoute> {
                        ShellDestination(ui, route = AiAssistantSettingsRoute, expanded = false, modifier = Modifier.fillMaxSize())
                    }
                    entry<AppearanceRoute> {
                        ShellDestination(ui, route = AppearanceRoute, expanded = false, modifier = Modifier.fillMaxSize())
                    }
                    entry<NavigationSettingsRoute> {
                        ShellDestination(ui, route = NavigationSettingsRoute, expanded = false, modifier = Modifier.fillMaxSize())
                    }
                    entry<FlowerQuotesSettingsRoute> {
                        ShellDestination(ui, route = FlowerQuotesSettingsRoute, expanded = false, modifier = Modifier.fillMaxSize())
                    }
                    entry<StorageUsageRoute> {
                        ShellDestination(ui, route = StorageUsageRoute, expanded = false, modifier = Modifier.fillMaxSize())
                    }
                    entry<PhysicsDemoSettingsRoute> {
                        ShellDestination(ui, route = PhysicsDemoSettingsRoute, expanded = false, modifier = Modifier.fillMaxSize())
                    }
                    entry<PhysicsDemoRoute> {
                        ShellDestination(ui, route = PhysicsDemoRoute, expanded = false, modifier = Modifier.fillMaxSize())
                    }
                    entry<PhyVlabSettingsRoute> {
                        ShellDestination(ui, route = PhyVlabSettingsRoute, expanded = false, modifier = Modifier.fillMaxSize())
                    }
                    entry<PhysicsLabSettingsRoute> {
                        ShellDestination(
                            ui = ui,
                            route = PhysicsLabSettingsRoute,
                            expanded = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                },
            )
            if (showsCompactBottomBar) {
                CompactBottomNavigation(
                    section = section,
                    sections = compactBottomNavSections,
                    onSectionSelected = { target ->
                        val fromIndex = compactBottomNavSections.indexOf(section)
                        val toIndex = compactBottomNavSections.indexOf(target)
                        compactTabSlideDir = when {
                            fromIndex >= 0 && toIndex >= 0 && fromIndex != toIndex ->
                                if (toIndex > fromIndex) 1 else -1
                            else -> 0
                        }
                        navigateToSection(target)
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                    onMeasuredHeight = ui.chrome.onCompactBottomBarMeasured,
                    backdrop = dockBackdrop,
                )
            }
            }
        }
    }
}
