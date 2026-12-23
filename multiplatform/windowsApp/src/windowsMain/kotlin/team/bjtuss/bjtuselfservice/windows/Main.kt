package team.bjtuss.bjtuselfservice.windows

import team.bjtuss.bjtuselfservice.shared.runtime.AppRuntime
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import team.bjtuss.bjtuselfservice.shared.agent.remote.AppSessionRemoteExecutor
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteAgentController
import team.bjtuss.bjtuselfservice.shared.agent.remote.RemoteAgentStore
import team.bjtuss.bjtuselfservice.shared.feature.settings.LocalAppStartupHost
import team.bjtuss.bjtuselfservice.shared.feature.settings.LocalRemoteAgentController
import team.bjtuss.bjtuselfservice.shared.system.BACKGROUND_LAUNCH_ARGUMENT
import team.bjtuss.bjtuselfservice.shared.system.shouldStartHidden
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt
import java.awt.Dimension
import java.awt.Image
import java.awt.Toolkit
import java.awt.AWTEvent
import java.awt.event.AWTEventListener
import java.awt.event.MouseEvent
import javax.swing.SwingUtilities
import java.io.File
import javax.imageio.ImageIO
import kotlinx.coroutines.runBlocking
import team.bjtuss.bjtuselfservice.shared.App
import team.bjtuss.bjtuselfservice.shared.AuthenticatedSession
import team.bjtuss.bjtuselfservice.shared.auth.UnavailableCaptchaRecognizer
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppCommandBus
import team.bjtuss.bjtuselfservice.shared.feature.shell.DesktopWindowChromeState
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalDesktopWindowChromeState
import team.bjtuss.bjtuselfservice.shared.system.DesktopWindowAppearance
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.windows.update.RuntimeLeaseResult
import team.bjtuss.bjtuselfservice.windows.update.WindowsAppUpdateDownloads
import team.bjtuss.bjtuselfservice.windows.update.WindowsHotpatchUpdater
import team.bjtuss.bjtuselfservice.windows.update.WindowsInstallMigrationCli
import team.bjtuss.bjtuselfservice.windows.update.WindowsUpdateHost


/** 进程级持有，防止锁对象被回收；进程退出时系统释放。 */
private var appRunningLock: AutoCloseable? = null

fun main(args: Array<String>) {
    // 必须早于任何 AWT/Swing 类加载：缩放窗口时 Win32 WM_ERASEBKGND 不再用默认白底擦除，
    // 避免 Swapchain 重建间隙露白/闪烁。
    System.setProperty("sun.awt.noerasebackground", "true")
    if (args.firstOrNull() == WindowsInstallMigrationCli.ARGUMENT) {
        // 安装器迁移命令：不打开窗口，完成一次性旧整机→per-user 迁移并以状态码退出。
        System.setProperty("java.awt.headless", "true")
        val code = WindowsInstallMigrationCli.run(args.drop(1))
        kotlin.system.exitProcess(code)
    }
    // GUI、后台同步和 CLI 都必须在接触凭据或 SQLite 前取得共享锁。
    val runtimeLease = WindowsInstallMigrationCli.acquireRuntimeLease()
    if (runtimeLease != RuntimeLeaseResult.ACQUIRED) {
        // 包括“已持锁但存在未决 backup”的情况：绝不能当作无锁而直接无声 return。
        WindowsInstallMigrationCli.reportStartupBlocked(runtimeLease)
        return
    }
    // 热更引导激活的 slot 可能比编译期 CURRENT_BUILD 更新；更新提示判定必须使用运行期 build，
    // 否则同 tag 的 winHotpatchBuild 会一直提示有更新。
    val hotpatchRuntimeBuildProbe = WindowsHotpatchUpdater()
    AppUpdateChecker.installRuntimeBuildProvider { hotpatchRuntimeBuildProbe.effectiveRunningBuild() }
    if (args.firstOrNull() == "agent") {
        // AI Agent 命令行：在任何 AWT 类加载前切到 headless，不打开窗口。
        System.setProperty("java.awt.headless", "true")
        val code = team.bjtuss.bjtuselfservice.shared.agent.runAgentCli(args.drop(1), windowsAgentCliPlatform())
        kotlin.system.exitProcess(code)
    }
    // 1.8.6 起 Windows 不再内置验证码模型（旧 torch 模型已存档于 archive/legacy-android-and-captcha-model），
    // 需要验证码时由用户手动输入。
    val captchaRecognizer = UnavailableCaptchaRecognizer
    // 已有窗口进程（可能在后台运行远程同步）：请它显示窗口后本进程退出，不建立第二个会话。
    if (BACKGROUND_LAUNCH_ARGUMENT !in args &&
        team.bjtuss.bjtuselfservice.shared.agent.host.AppRefreshHost.showExistingWindow(windowsAgentCliPlatform().cacheDirectory)
    ) {
        // 只撤销本次引导预记的一次尝试，保留此前 GUI 启动失败记录。
        WindowsHotpatchUpdater.cancelWindowLaunchAttempt()
        return
    }
    val accountSecurityStore = createWindowsAccountSecurityStore()
    val cacheStoreHandle = createWindowsCacheStore()
    val appRuntime = AppRuntime()
    val playbackRecovery = WindowsPlaybackRecovery(
        File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "BJTUselfServiceKMP/playback-tasks"),
    )
    // 刷新执行者：持锁并开放本机 IPC，命令行 `cache update` 交给当前会话执行，避免两边各登录一次互相顶掉会话。
    // 后台命令行正在刷新时先请它交出执行权（最多等几秒），拿不到也照常启动。
    val currentSession = { appRuntime.session.value }
    val showRequests = MutableStateFlow(0L)
    appRunningLock = team.bjtuss.bjtuselfservice.shared.agent.host.AppRefreshHost.start(
        windowsAgentCliPlatform().cacheDirectory,
        sessionProvider = currentSession,
        onShowRequest = { showRequests.update { it + 1 } },
    )

    // 远程查询（手机）：默认关闭；开启后两个计时器在后台运行，关闭主窗口不停止，明确退出才停止。
    val remoteScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val remoteController = RemoteAgentController(
        store = RemoteAgentStore(cacheStoreHandle.store),
        secrets = WindowsRemoteSecretStore(),
        executor = AppSessionRemoteExecutor(currentSession, cacheStoreHandle.store),
        scope = remoteScope,
        host = WindowsRemoteHost(),
    )
    remoteController.start()
    // 关闭“后台定时同步”时，像手机端一样在每次 App 内刷新完成后上传。
    appRuntime.bindRemoteAgent(remoteController)
    remoteController.followAppRefreshes(appRuntime.session)
    remoteController.followLocalState(appRuntime.session)
    // 开机启动时按“静默启动”决定是否只留在托盘；没有托盘时总是显示窗口，不留无窗口进程。
    val startupHost = WindowsStartupHost()
    appRuntime.bindDeviceCleanup { startupHost.clearLocalSettings() }
    val traySupported = remoteController.host?.traySupported == true
    val startHidden = shouldStartHidden(args, startupHost.isSilentStart(), canReopen = traySupported)

    try {
        application {
            val state = rememberWindowState(width = 1080.dp, height = 720.dp)
            var windowVisible by remember { mutableStateOf(!startHidden) }
            val remoteConfig by remoteController.config.collectAsState()
            LaunchedEffect(Unit) {
                showRequests.collect { if (it > 0) windowVisible = true }
            }
            val showTray = traySupported && (remoteConfig.minimizeToTray || remoteConfig.runnable || !windowVisible)
            val trayTooltip = if (remoteConfig.runnable) "交大自由行 KMP（远程查询运行中）" else "交大自由行 KMP"
            val trayIconImage = remember { appTrayImage() }
            val tray = remember { mutableStateOf<WindowsTray?>(null) }
            // 安装更新前先关托盘并优雅退出；退出后由 finally 释放 AppRefreshHost 文件锁并关闭存储。
            val appUpdates = remember {
                WindowsAppUpdateDownloads(
                    onBeforeExit = {
                        tray.value?.close()
                        tray.value = null
                        exitApplication()
                    },
                )
            }
            DisposableEffect(appUpdates) {
                onDispose { appUpdates.close() }
            }
            DisposableEffect(showTray, trayIconImage) {
                if (showTray && trayIconImage != null) {
                    tray.value = runCatching {
                        WindowsTray(trayIconImage, trayTooltip, onOpen = { windowVisible = true }, onExit = ::exitApplication)
                    }.getOrNull()
                }
                onDispose {
                    tray.value?.close()
                    tray.value = null
                }
            }
            LaunchedEffect(trayTooltip, tray.value) { tray.value?.setTooltip(trayTooltip) }
            val appCommandBus = remember { AppCommandBus() }
            val shellSubscribers by appCommandBus.subscriptionCount.collectAsState()
            val authenticatedSession = remember { mutableStateOf<AuthenticatedSession?>(null) }
            val desktopChrome = remember { DesktopWindowChromeState() }
            // 自定义标题栏装好之前不显示窗口，避免先闪一帧系统标题条。
            var chromeReady by remember { mutableStateOf(false) }

            Window(
                // 最小化按钮照常最小化到任务栏；只有点关闭按钮才按偏好收进托盘。
                // 托盘偏好与上云授权独立；没有系统托盘时绝不隐藏成无法恢复的进程。
                onCloseRequest = {
                    if (remoteConfig.minimizeToTray && traySupported) windowVisible = false else exitApplication()
                },
                visible = windowVisible && chromeReady,
                title = "交大自由行 KMP",
                state = state,
                icon = appWindowIcon(),
            ) {
                // JBR 自定义标题栏必须在窗口 realized 之前安装：先隐藏原生标题栏，
                // 再由 Compose 从 y=0 铺满内容，避免先出现一帧系统标题条。
                LaunchedEffect(window) {
                    DesktopWindowAppearance.prepare(window)
                    desktopChrome.nativeTitleBarActive =
                        DesktopWindowAppearance.installNativeTitleBar(window, isWindowsAppsUseDarkTheme())
                    if (desktopChrome.nativeTitleBarActive) {
                        desktopChrome.dragWindowBy = { dx, dy ->
                            window.setLocation(
                                window.x + dx.roundToInt(),
                                window.y + dy.roundToInt(),
                            )
                        }
                        desktopChrome.toggleMaximize = {
                            DesktopWindowAppearance.toggleMaximize(window)
                        }
                    }
                    chromeReady = true
                    // 首帧与自定义标题栏已就绪：完成两振出局健康握手并清理旧槽位。
                    WindowsHotpatchUpdater.markCurrentBootHealthy()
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
                LaunchedEffect(windowVisible) {
                    if (windowVisible) {
                        window.toFront()
                        window.requestFocus()
                    }
                }
                LaunchedEffect(window) {
                    // 宽度需低于 600.dp 才能触发紧凑端标题栏（无侧栏 / 底栏），最小高度不变。
                    window.minimumSize = Dimension(480, 520)
                    // 多尺寸图标列表：Windows 按当前 DPI 选最合适尺寸，避免缩放模糊。
                    appWindowIconImages()?.let { images ->
                        window.iconImages = images
                    }
                }
                // Count completed content clicks only. Focus, mouse movement, wheel
                // scrolling and closing the native window never request a refresh.
                val clickListener = remember(window) {
                    AWTEventListener { event ->
                        val mouse = event as? MouseEvent
                        if (mouse?.id == MouseEvent.MOUSE_CLICKED &&
                            SwingUtilities.getWindowAncestor(mouse.component) === window) {
                            authenticatedSession.value?.notifyFunctionClicked()
                        }
                    }
                }
                DisposableEffect(window, clickListener) {
                    val toolkit = Toolkit.getDefaultToolkit()
                    toolkit.addAWTEventListener(clickListener, AWTEvent.MOUSE_EVENT_MASK)
                    onDispose { toolkit.removeAWTEventListener(clickListener) }
                }
                val fileGateway = remember(window) { WindowsFileGateway(owner = { window }) }
                CompositionLocalProvider(
                    LocalDesktopWindowChromeState provides desktopChrome,
                    LocalRemoteAgentController provides remoteController,
                    LocalAppStartupHost provides startupHost,
                ) {
                WindowsUpdateHost(appUpdates) {
                    App(
                        appRuntime = appRuntime,
                        accountSecurityStore = accountSecurityStore,
                        cacheStoreHandle = cacheStoreHandle,
                        fileGateway = fileGateway,
                        playbackRecovery = playbackRecovery,
                        directoryGateway = fileGateway,
                        appCommandBus = appCommandBus,
                        captchaRecognizer = captchaRecognizer,
                        onAuthenticatedSessionChanged = {
                                authenticatedSession.value = it
                            },
                    )
                }
                }
            }
        }
    } finally {
        // 先停 IPC、删端点再释放锁；异常退出时由系统释放锁，残留端点会因连不上被忽略。
        runCatching { appRunningLock?.close() }
        remoteController.close()
        remoteScope.cancel()
        kotlinx.coroutines.runBlocking { appRuntime.closeAndJoin() }
        cacheStoreHandle.store.close()
    }
}

/** 窗口标题栏/任务栏图标：从资源加载品牌 PNG，失败时回退默认图标。 */
private fun appWindowIcon(): BitmapPainter? {
    val stream = appWindowIconResource() ?: return null
    return runCatching {
        BitmapPainter(ImageIO.read(stream).toComposeImageBitmap())
    }.getOrNull()
}

/** 窗口标题栏/任务栏图标：多尺寸图标列表（Windows 自动选最合适尺寸，各 DPI 清晰）。 */
private fun appWindowIconImages(): List<Image>? {
    val stream = appWindowIconResource() ?: return null
    val source = runCatching { ImageIO.read(stream) }.getOrNull() ?: return null
    return listOf(
        source.getScaledInstance(16, 16, Image.SCALE_SMOOTH),
        source.getScaledInstance(32, 32, Image.SCALE_SMOOTH),
        source.getScaledInstance(48, 48, Image.SCALE_SMOOTH),
    )
}

/** 托盘图标：取原图，由系统按托盘尺寸缩放；读不到时不显示托盘（窗口照常可用）。 */
private fun appTrayImage(): Image? {
    val stream = appWindowIconResource() ?: return null
    return runCatching { ImageIO.read(stream) }.getOrNull()
}

private fun appWindowIconResource(): java.io.InputStream? =
    Thread.currentThread().contextClassLoader.getResourceAsStream("app-icon.png")

/**
 * 系统“应用模式”是否为深色；读不到时按浅色处理（与 Windows 默认一致）。
 *
 * 只在窗口首次创建时决定 JBR 标题栏按钮的初始深浅；之后由 Compose 主题
 * （`ApplyPlatformSystemBarAppearance` → `DesktopWindowAppearance`）实时接管，
 * 不再轮询系统主题，避免应用内主题与系统主题互相覆盖。
 */
private fun isWindowsAppsUseDarkTheme(): Boolean = runCatching {
    val lightTheme = Advapi32Util.registryGetIntValue(
        WinReg.HKEY_CURRENT_USER,
        "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
        "AppsUseLightTheme",
    )
    lightTheme == 0
}.getOrDefault(false)
