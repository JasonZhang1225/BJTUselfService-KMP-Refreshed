package team.bjtuss.bjtuselfservice.desktop

import team.bjtuss.bjtuselfservice.shared.runtime.AppRuntime
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import team.bjtuss.bjtuselfservice.desktop.update.MacosAppUpdateDownloads
import team.bjtuss.bjtuselfservice.desktop.update.desktopMacosAppUpdater
import team.bjtuss.bjtuselfservice.shared.agent.remote.*
import team.bjtuss.bjtuselfservice.shared.feature.settings.LocalAppUpdateDownloadHost
import team.bjtuss.bjtuselfservice.shared.feature.settings.LocalRemoteAgentController
import java.awt.Dimension
import java.awt.Desktop
import java.awt.MouseInfo
import java.awt.desktop.AppReopenedListener
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import java.io.File
import team.bjtuss.bjtuselfservice.shared.App
import team.bjtuss.bjtuselfservice.shared.AuthenticatedSession
import team.bjtuss.bjtuselfservice.shared.registerDesktopCredentialWindowHandle
import team.bjtuss.bjtuselfservice.shared.cache.createDesktopCacheStore
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppCommand
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppCommandBus
import team.bjtuss.bjtuselfservice.shared.security.createDesktopAccountSecurityStore
import team.bjtuss.bjtuselfservice.shared.system.DesktopWindowHandle
import team.bjtuss.bjtuselfservice.shared.system.MacLaunchAgentStartupHost
import team.bjtuss.bjtuselfservice.shared.system.shouldStartHidden
import team.bjtuss.bjtuselfservice.shared.feature.settings.LocalAppStartupHost
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt
import team.bjtuss.bjtuselfservice.shared.feature.shell.DesktopWindowChromeState
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalDesktopWindowChromeState
import team.bjtuss.bjtuselfservice.shared.system.DesktopWindowAppearance
import team.bjtuss.bjtuselfservice.shared.system.DesktopWindowLifecycle
import team.bjtuss.bjtuselfservice.shared.DesktopSyncStatusSmoke

private const val SYNC_STATUS_SMOKE_ARGUMENT = "--sync-status-smoke"

/** 进程级持有，防止锁对象被回收；进程退出时系统释放。 */
private var appRunningLock: AutoCloseable? = null

fun main(args: Array<String>) {
    // 必须早于任何 AWT/Swing 类加载：缩放窗口时不再用默认白底擦除背景。
    System.setProperty("sun.awt.noerasebackground", "true")
    if (args.firstOrNull() == "agent") {
        // AI Agent 命令行：在任何 AWT 类加载前切到 headless，不出现 Dock 图标、不打开窗口。
        System.setProperty("java.awt.headless", "true")
        val code = team.bjtuss.bjtuselfservice.shared.agent.runAgentCli(
            args.drop(1),
            team.bjtuss.bjtuselfservice.shared.agent.macOsAgentCliPlatform(),
        )
        kotlin.system.exitProcess(code)
    }
    if ("--sync-timing" in args) {
        // Enable only sanitized timing events; general business/debug logs stay off.
        team.bjtuss.bjtuselfservice.shared.logging.SyncTiming.sink = { println(it) }
    }
    if ("--playback-ui-harness" in args) {
        val rest = args.toList().dropWhile { it != "--playback-ui-harness" }.drop(1).toTypedArray()
        team.bjtuss.bjtuselfservice.shared.runDesktopPlaybackUiHarness(rest)
        return
    }
    if ("--update-source-smoke" in args || "--remote-ui-smoke" in args || SYNC_STATUS_SMOKE_ARGUMENT in args || "--schedule-events-smoke" in args || "--new-migration-smoke" in args || "--agent-ui-smoke" in args) {
        application {
            Window(
                onCloseRequest = { exitApplication() },
                title = "同步状态 · 本地测试",
                state = rememberWindowState(width = if ("--narrow" in args) 420.dp else 1080.dp, height = 720.dp),
            ) {
                if ("--update-source-smoke" in args) team.bjtuss.bjtuselfservice.shared.DesktopUpdateSourceSmoke(live = "--live-gitee" in args, largeText = "--large-text" in args) else if ("--remote-ui-smoke" in args) team.bjtuss.bjtuselfservice.shared.DesktopRemoteAgentSmoke() else if ("--agent-ui-smoke" in args) team.bjtuss.bjtuselfservice.shared.DesktopAgentUiSmoke() else if ("--new-migration-smoke" in args) team.bjtuss.bjtuselfservice.shared.feature.shell.NewMigrationUiProbe() else if ("--schedule-events-smoke" in args) team.bjtuss.bjtuselfservice.shared.DesktopScheduleEventsSmoke() else DesktopSyncStatusSmoke()
            }
        }
        return
    }
    val accountSecurityStore = createDesktopAccountSecurityStore()
    val cacheStoreHandle = createDesktopCacheStore()
    val appRuntime = AppRuntime()
    // 刷新执行者：持锁并开放本机 IPC，命令行 `cache update` 交给当前会话执行，避免两边各登录一次互相顶掉会话。
    // 后台命令行正在刷新时先请它交出执行权（最多等几秒），拿不到也照常启动。
    val currentSession = { appRuntime.session.value }
    appRunningLock = team.bjtuss.bjtuselfservice.shared.agent.host.AppRefreshHost.start(
        File(System.getProperty("user.home"), "Library/Application Support/BJTUselfServiceKMP"),
        sessionProvider = currentSession,
    )

    val remoteScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val remoteController = RemoteAgentController(
        store = RemoteAgentStore(cacheStoreHandle.store),
        secrets = VaultRemoteSecretStore(requireNotNull(accountSecurityStore.remoteVault)),
        executor = AppSessionRemoteExecutor(currentSession, cacheStoreHandle.store),
        scope = remoteScope,
        host = object : RemoteHostPlatform {
            override val usesDockForBackground = true
            override val deviceName = "${System.getProperty("user.name", "本机")} 的 Mac（macOS）".take(64)
        },
    )
    if (cacheStoreHandle.state == team.bjtuss.bjtuselfservice.shared.cache.CacheOpenState.OPENED) remoteController.start()
    // 关闭“后台定时同步”时，像手机端一样在每次 App 内刷新完成后上传。
    appRuntime.bindRemoteAgent(remoteController)
    remoteController.followAppRefreshes(appRuntime.session)
    remoteController.followLocalState(appRuntime.session)

    // 开机登录项带 --background 启动：用户开了静默启动就不弹窗口，点程序坞图标再打开（同一个窗口）。
    val startupHost = MacLaunchAgentStartupHost()
    appRuntime.bindDeviceCleanup { startupHost.clearLocalSettings() }
    val startHidden = shouldStartHidden(args, startupHost.isSilentStart(), canReopen = Desktop.isDesktopSupported())

    try {
        application {
            val updateScope = rememberCoroutineScope()
            val updateDownloads = remember(updateScope) {
                val supportDirectory = File(
                    System.getProperty("user.home"),
                    "Library/Application Support/BJTUselfServiceKMP",
                )
                MacosAppUpdateDownloads(
                    updater = desktopMacosAppUpdater(),
                    updateDirectory = File(supportDirectory, "updates"),
                    scope = updateScope,
                    onExitRequested = {
                        // 换包脚本要等本进程退出后才替换 .app：先停远程代理与后台 IPC 并释放运行锁，
                        // 再走正常退出流程让 Main 的 finally 收尾。
                        remoteController.close()
                        remoteScope.cancel()
                        appRunningLock?.let { lock -> runCatching { lock.close() } }
                        appRunningLock = null
                        exitApplication()
                    },
                )
            }
            DisposableEffect(updateDownloads) {
                onDispose { updateDownloads.close() }
            }
            LaunchedEffect(updateDownloads) {
                updateDownloads.settleUpdateDownloads()
            }
            val state = rememberWindowState(width = 1080.dp, height = 720.dp)
            val appCommandBus = remember { AppCommandBus() }
            val lifecycle = remember { DesktopWindowLifecycle() }
            val shellSubscribers by appCommandBus.subscriptionCount.collectAsState()
            val shellReady = shellSubscribers > 0
            val desktop = remember {
                if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null
            }
            val authenticatedSession = remember { mutableStateOf<AuthenticatedSession?>(null) }
            val windowVisible = remember { mutableStateOf(!startHidden) }
            // 透明标题栏装好之前不显示窗口，避免先闪一帧系统纯白标题条。
            var chromeReady by remember { mutableStateOf(false) }
            val reopenListener = remember(lifecycle) {
                AppReopenedListener {
                    // 静默启动时窗口内容可能尚未挂上生命周期句柄：改由 Compose 的可见状态显示同一个窗口。
                    if (!lifecycle.reopenWindow()) windowVisible.value = true
                    authenticatedSession.value?.notifyAppBecameActive()
                }
            }

            DisposableEffect(desktop, reopenListener) {
                desktop?.addAppEventListener(reopenListener)
                onDispose { desktop?.removeAppEventListener(reopenListener) }
            }

            Window(
                onCloseRequest = { lifecycle.closeWindow() },
                title = "交大自由行 KMP",
                state = state,
                // 只决定首次是否显示；之后的隐藏/显示仍由 DesktopWindowLifecycle 直接操作这一个窗口。
                visible = windowVisible.value && chromeReady,
            ) {
                val desktopChrome = remember { DesktopWindowChromeState() }
                // macOS：全窗口内容 + 透明标题栏，红黄绿灯直接压在侧栏/页面画布上。
                // 透明标题条不再可靠地把拖动/双击交给 AppKit，宿主补一套等价动作：
                // 顶部空白拖动窗口，左键双击在浮动与原生缩放（MAXIMIZED_BOTH）之间切换。
                LaunchedEffect(window) {
                    val nativeChrome = DesktopWindowAppearance.prepare(window)
                    if (nativeChrome) {
                        desktopChrome.startNativeWindowDrag = {
                            DesktopWindowAppearance.startMacWindowDrag(window)
                        }
                        desktopChrome.dragWindowBy = { dx, dy ->
                            window.setLocation(
                                window.x + dx.roundToInt(),
                                window.y + dy.roundToInt(),
                            )
                        }
                        desktopChrome.toggleMaximize = {
                            DesktopWindowAppearance.toggleMacZoom(window)
                        }
                        // Skiko 在 macOS 上可能不给拖拽 Move 事件附带 AWT MouseEvent，
                        // 用当前指针的屏幕坐标兜底，窗口才能跟手移动。
                        desktopChrome.pointerScreenPositionFallback = {
                            MouseInfo.getPointerInfo()?.location?.let {
                                Offset(it.x.toFloat(), it.y.toFloat())
                            }
                        }
                    }
                    desktopChrome.nativeTitleBarActive = nativeChrome
                    chromeReady = true
                }
                LaunchedEffect(window) {
                    while (isActive) {
                        val fullscreen = DesktopWindowAppearance.isFullscreen(window)
                        if (desktopChrome.fullscreen != fullscreen) desktopChrome.fullscreen = fullscreen
                        delay(250)
                    }
                }
                DisposableEffect(window) {
                    onDispose { DesktopWindowAppearance.unregister(window) }
                }
                val windowHandle = remember(window, desktop) {
                    object : DesktopWindowHandle {
                        override fun hide() {
                            window.isVisible = false
                        }

                        override fun showAndFocus() {
                            window.isVisible = true
                            window.toFront()
                            window.requestFocus()
                            desktop?.requestForeground(true)
                        }
                    }
                }
                DisposableEffect(lifecycle, windowHandle) {
                    lifecycle.attach(windowHandle)
                    onDispose { lifecycle.detach(windowHandle) }
                }
                val focusListener = remember(window) {
                    object : WindowFocusListener {
                        override fun windowGainedFocus(event: WindowEvent) {
                            authenticatedSession.value?.notifyAppBecameActive()
                        }

                        override fun windowLostFocus(event: WindowEvent) {
                            authenticatedSession.value?.notifyAppBecameInactive()
                        }
                    }
                }
                DisposableEffect(window, focusListener) {
                    window.addWindowFocusListener(focusListener)
                    onDispose { window.removeWindowFocusListener(focusListener) }
                }
                LaunchedEffect(window) {
                    registerDesktopCredentialWindowHandle(window.windowHandle)
                }
                DisposableEffect(window) {
                    onDispose { registerDesktopCredentialWindowHandle(0L) }
                }
                    MenuBar {
                        // 与壳层一级入口一致；考试/课件/教室/邮箱/设置走「更多」或菜单二级。
                        Menu("前往") {
                            Item("首页", onClick = { appCommandBus.send(AppCommand.NAVIGATE_HOME) }, enabled = shellReady)
                            Item("课程表", onClick = { appCommandBus.send(AppCommand.NAVIGATE_SCHEDULE) }, enabled = shellReady)
                            Item("成绩", onClick = { appCommandBus.send(AppCommand.NAVIGATE_GRADES) }, enabled = shellReady)
                            Item("作业", onClick = { appCommandBus.send(AppCommand.NAVIGATE_HOMEWORK) }, enabled = shellReady)
                            Separator()
                            Item("考试安排", onClick = { appCommandBus.send(AppCommand.NAVIGATE_EXAMS) }, enabled = shellReady)
                            Item("课件", onClick = { appCommandBus.send(AppCommand.NAVIGATE_COURSEWARE) }, enabled = shellReady)
                            Item("课程回放", onClick = { appCommandBus.send(AppCommand.NAVIGATE_PLAYBACK) }, enabled = shellReady)
                            Item("教室查询", onClick = { appCommandBus.send(AppCommand.NAVIGATE_CLASSROOM_OCCUPANCY) }, enabled = shellReady)
                            Item("邮箱", onClick = { appCommandBus.send(AppCommand.NAVIGATE_MAILBOX) }, enabled = shellReady)
                            Separator()
                            Item(
                                "设置…",
                                onClick = { appCommandBus.send(AppCommand.NAVIGATE_SETTINGS) },
                                shortcut = KeyShortcut(Key.Comma, meta = true),
                                enabled = shellReady,
                            )
                        }
                        Menu("数据") {
                            Item(
                                "刷新当前页面",
                                onClick = { appCommandBus.send(AppCommand.REFRESH_CURRENT) },
                                shortcut = KeyShortcut(Key.R, meta = true),
                                enabled = shellReady,
                            )
                        }
                    }
                    LaunchedEffect(Unit) {
                        // 宽度需低于 600.dp 才能触发紧凑端标题栏（无侧栏 / 底栏），最小高度不变。
                        window.minimumSize = Dimension(480, 520)
                    }
                    val fileGateway = remember(window) {
                        DesktopFileGateway { window }
                    }
                    val systemCalendarGateway = remember { DesktopSystemCalendarGateway() }
                    CompositionLocalProvider(
                        LocalDesktopWindowChromeState provides desktopChrome,
                        LocalAppStartupHost provides startupHost,
                        LocalRemoteAgentController provides remoteController,
                        LocalAppUpdateDownloadHost provides updateDownloads,
                    ) {
                    App(
                        appRuntime = appRuntime,
                        accountSecurityStore = accountSecurityStore,
                        cacheStoreHandle = cacheStoreHandle,
                        fileGateway = fileGateway,
                        directoryGateway = fileGateway,
                        systemCalendarGateway = systemCalendarGateway,
                        appCommandBus = appCommandBus,
                        onAuthenticatedSessionChanged = {
                            authenticatedSession.value = it
                        },
                    )
                    }
            }
        }
    } finally {
        // 先停 IPC、删端点再释放锁；异常退出时由系统释放锁，残留端点会因连不上被忽略。
        remoteController.close()
        remoteScope.cancel()
        runCatching { appRunningLock?.close() }
        kotlinx.coroutines.runBlocking { appRuntime.closeAndJoin() }
        cacheStoreHandle.store.close()
    }
}
