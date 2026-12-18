package team.bjtuss.bjtuselfservice.shared

import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetVariant
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.cache.CacheStoreHandle
import team.bjtuss.bjtuselfservice.shared.feature.common.FocusVisibleGate
import team.bjtuss.bjtuselfservice.shared.feature.shell.NativeHostState
import team.bjtuss.bjtuselfservice.shared.feature.shell.PLAYBACK_PLAYER_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.feature.theme.ThemeMode
import team.bjtuss.bjtuselfservice.shared.feature.theme.expressiveShapes
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.feature.theme.expressiveTypography
import team.bjtuss.bjtuselfservice.shared.feature.theme.isDarkSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.LocalPublicDataActivityPalette
import team.bjtuss.bjtuselfservice.shared.feature.theme.publicDataActivityPalette
import team.bjtuss.bjtuselfservice.shared.feature.theme.resolveColorScheme
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataActivityTheme
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataState
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.rememberPublicDataActivityView
import kotlinx.coroutines.flow.collect
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppCommandBus
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalNativeSheetPresenter
import team.bjtuss.bjtuselfservice.shared.feature.shell.NativeSheetPresenter
import team.bjtuss.bjtuselfservice.shared.security.AccountSecurityStore
import team.bjtuss.bjtuselfservice.shared.files.FileGateway
import team.bjtuss.bjtuselfservice.shared.files.UnavailableFileGateway
import team.bjtuss.bjtuselfservice.shared.files.DirectoryGateway
import team.bjtuss.bjtuselfservice.shared.files.UnavailableDirectoryGateway
import team.bjtuss.bjtuselfservice.shared.system.rememberPlatformIncreasedContrast
import team.bjtuss.bjtuselfservice.shared.system.rememberPlatformFontScale
import team.bjtuss.bjtuselfservice.shared.system.rememberPlatformReduceMotion
import team.bjtuss.bjtuselfservice.shared.system.rememberPlatformReduceTransparency
import team.bjtuss.bjtuselfservice.shared.auth.CaptchaRecognizer
import team.bjtuss.bjtuselfservice.shared.auth.UnavailableCaptchaRecognizer
import team.bjtuss.bjtuselfservice.shared.calendar.SystemCalendarGateway
import team.bjtuss.bjtuselfservice.shared.calendar.UnavailableSystemCalendarGateway
import team.bjtuss.bjtuselfservice.shared.webview.openExternalUrl
import team.bjtuss.bjtuselfservice.shared.runtime.AppRuntime
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackRecoveryAccess

@Composable
fun App(
    accountSecurityStore: AccountSecurityStore,
    cacheStoreHandle: CacheStoreHandle,
    fileGateway: FileGateway = UnavailableFileGateway,
    directoryGateway: DirectoryGateway = UnavailableDirectoryGateway,
    systemCalendarGateway: SystemCalendarGateway = UnavailableSystemCalendarGateway,
    appCommandBus: AppCommandBus? = null,
    captchaRecognizer: CaptchaRecognizer = UnavailableCaptchaRecognizer,
    nativeNavigationEnabled: Boolean = false,
    /** M17：一级入口由宿主原生 tab 容器承载，本组合只负责产出登录与会话。 */
    nativeTabBarEnabled: Boolean = false,
    /** iOS uses the host's real UISheetPresentationController for shared sheets. */
    nativeSheetPresenter: NativeSheetPresenter? = null,
    onOpenNativeRoute: (String) -> Unit = {},
    onOpenExternalUrl: (String) -> Unit = ::openExternalUrl,
    onAuthenticatedSessionChanged: (AuthenticatedSession?) -> Unit = {},
    appRuntime: AppRuntime,
    nativeHostState: NativeHostState? = null,
    playbackRecovery: PlaybackRecoveryAccess? = null,
) {
    if (cacheStoreHandle.state == team.bjtuss.bjtuselfservice.shared.cache.CacheOpenState.UNAVAILABLE) {
        CacheStorageFailureScreen()
        return
    }
    val hostState = nativeHostState ?: remember { NativeHostState() }
    val cacheStore = cacheStoreHandle.store
    val runtime = appRuntime
    val services = remember(runtime) { runtime.hostServices(playbackRecovery) }
    remember(runtime, cacheStore, accountSecurityStore) {
        runtime.bindCleanupResources(cacheStore, accountSecurityStore, services.playbackRecovery,
            cacheAvailable = cacheStoreHandle.state != team.bjtuss.bjtuselfservice.shared.cache.CacheOpenState.UNAVAILABLE)
    }
    // 公开数据源是设备级只读数据：未登录 MIS 时也由 LoginRoute 启动刷新，不挂在账号会话上。
    remember(runtime, cacheStore) { runtime.bindPublicDataSource(cacheStore) }
    DisposableEffect(services, fileGateway, directoryGateway, systemCalendarGateway) {
        val release = services.attach(fileGateway, directoryGateway, systemCalendarGateway)
        onDispose { release() }
    }
    var appPreferences by remember(cacheStore) {
        mutableStateOf(runCatching(cacheStore::prepareRedesignPreferences).getOrDefault(AppPreferences(bottomNavigationItems = emptyList())))
    }
    // 主题模式（跟随系统 / 浅色 / 深色）与纯黑都来自偏好；Android 可按 preferences.dynamicColor 启用 Material You 动态取色。
    val themeMode = ThemeMode.fromSetting(appPreferences.theme)
    val useDarkTheme = themeMode.isDark(isSystemInDarkTheme())
    val onPreferencesChanged: (AppPreferences) -> Boolean = { updated ->
        runCatching { cacheStore.savePreferences(updated) }.isSuccess.also { saved ->
            if (saved) appPreferences = updated
        }
    }

    val publicDataRepository = runtime.publicDataSourceRepository
    val publicDataState by produceState(
        initialValue = publicDataRepository?.state?.value ?: PublicDataState(),
        publicDataRepository,
    ) {
        val repo = publicDataRepository
        if (repo == null) value = PublicDataState() else repo.state.collect { value = it }
    }
    val activeSession by runtime.session.collectAsState()
    val previewThemeId by produceState<String?>(initialValue = null, activeSession) {
        val model = activeSession?.settingsModel
        if (model == null) value = null else model.state.collect { value = it.activityThemePreviewId }
    }
    val activityView = rememberPublicDataActivityView(
        state = publicDataState,
        previewTheme = PublicDataActivityTheme.fromWire(previewThemeId),
    )
    PlatformAppTheme(
        useDarkTheme = useDarkTheme,
        dynamicColorEnabled = appPreferences.dynamicColor,
        paletteId = appPreferences.paletteId,
        paletteVariant = appPreferences.paletteVariant,
        pureBlack = appPreferences.pureBlack,
        liquidGlassEnabled = appPreferences.liquidGlassEnabled,
        windowMaterialEnabled = appPreferences.windowMaterialEnabled,
        themeMode = themeMode,
        activityTheme = activityView.theme,
    ) { effectiveFontScale ->
        CompositionLocalProvider(LocalNativeSheetPresenter provides nativeSheetPresenter) {
            // 材质生效时根画布不铺实色：macOS 上侧栏遮罩才能叠在 NSVisualEffectView 上，
            // Windows 上由 Skia 用 pageCanvas 清屏（两者视觉一致）。
            // 登录页与右侧内容各自补实色，保证除侧栏外没有像素透出桌面。
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = if (LocalWindowMaterialActive.current) Color.Transparent else MaterialTheme.colorScheme.pageCanvas,
                // Color.Transparent 无法匹配 contentColorFor，必须显式保留主题正文色，
                // 否则深色模式开窗口材质时未指定 color 的 Text 会退回黑色。
                contentColor = MaterialTheme.colorScheme.onBackground,
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize().then(
                    if (currentPlatform().family == PlatformFamily.IOS) {
                        Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    } else Modifier,
                )) {
                    LoginRoute(
                        runtime = runtime,
                        platform = currentPlatform(),
                        windowClass = adaptiveWindowClassFor(
                            widthDp = maxWidth.value.toInt(),
                            fontScale = effectiveFontScale,
                        ),
                        accountSecurityStore = accountSecurityStore,
                        cacheStoreHandle = cacheStoreHandle,
                        fileGateway = services.files,
                        playbackRecovery = services.playbackRecovery,
                        directoryGateway = services.directories,
                        systemCalendarGateway = services.calendar,
                        appCommandBus = appCommandBus,
                        appPreferences = appPreferences,
                        onPreferencesChanged = onPreferencesChanged,
                        captchaRecognizer = captchaRecognizer,
                        nativeNavigationEnabled = nativeNavigationEnabled,
                        nativeTabBarEnabled = nativeTabBarEnabled,
                        nativeHostState = hostState,
                        onOpenNativeRoute = onOpenNativeRoute,
                        onOpenExternalUrl = onOpenExternalUrl,
                        onAuthenticatedSessionChanged = onAuthenticatedSessionChanged,
                    )
                }
            }
        }
    }
}

/** 平台 Activity/UIViewController 中渲染单个原生导航目的地。 */
@Composable
fun AuthenticatedDestinationApp(
    session: AuthenticatedSession,
    routeId: String,
    fileGateway: FileGateway = session.fileGateway,
    directoryGateway: DirectoryGateway = session.directoryGateway,
    nativeTabBarEnabled: Boolean = false,
    useNativeTitleBar: Boolean = false,
    /** iOS uses the host's real UISheetPresentationController for shared sheets. */
    nativeSheetPresenter: NativeSheetPresenter? = null,
    onOpenNativeRoute: (String) -> Unit,
    onCloseNativeRoute: () -> Unit,
    onSelectNativeTab: (String) -> Unit = {},
    onNativeTitleChanged: (String) -> Unit = {},
    onNativeActionChanged: (team.bjtuss.bjtuselfservice.shared.feature.shell.NativeBarAction?) -> Unit = {},
    onOpenExternalUrl: (String) -> Unit = ::openExternalUrl,
    nativeHostState: NativeHostState? = null,
    onNativeTabItemsChanged: (List<String>) -> Unit = {},
) {
    val hostState = nativeHostState ?: remember { NativeHostState() }
    // 跟设置页开关同一 StateFlow，切换动态取色时原生二级页也会立刻换色。
    val settingsState by session.settingsModel.state.collectAsState()
    val themeMode = ThemeMode.fromSetting(settingsState.preferences.theme)
    val publicDataRepository = session.publicDataSource
    val publicDataState by produceState(
        initialValue = publicDataRepository?.state?.value ?: PublicDataState(),
        publicDataRepository,
    ) {
        val repo = publicDataRepository
        if (repo == null) value = PublicDataState() else repo.state.collect { value = it }
    }
    val activityView = rememberPublicDataActivityView(
        state = publicDataState,
        previewTheme = PublicDataActivityTheme.fromWire(settingsState.activityThemePreviewId),
    )
    PlatformAppTheme(
        useDarkTheme = themeMode.isDark(isSystemInDarkTheme()),
        dynamicColorEnabled = settingsState.preferences.dynamicColor,
        paletteId = settingsState.preferences.paletteId,
        paletteVariant = settingsState.preferences.paletteVariant,
        pureBlack = settingsState.preferences.pureBlack,
        liquidGlassEnabled = settingsState.preferences.liquidGlassEnabled,
        windowMaterialEnabled = settingsState.preferences.windowMaterialEnabled,
        themeMode = themeMode,
        activityTheme = activityView.theme,
    ) { effectiveFontScale ->
        CompositionLocalProvider(LocalNativeSheetPresenter provides nativeSheetPresenter) {
            // 材质生效时根画布不铺实色：macOS 上侧栏遮罩才能叠在 NSVisualEffectView 上，
            // Windows 上由 Skia 用 pageCanvas 清屏（两者视觉一致）。
            // 页面自己（ShellPageScaffold / NavDisplay）补实色，保证除侧栏外没有像素透出。
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = if (LocalWindowMaterialActive.current) Color.Transparent else MaterialTheme.colorScheme.pageCanvas,
                // Color.Transparent 无法匹配 contentColorFor，必须显式保留主题正文色，
                // 否则深色模式开窗口材质时未指定 color 的 Text 会退回黑色。
                contentColor = MaterialTheme.colorScheme.onBackground,
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize().then(
                    if (currentPlatform().family == PlatformFamily.IOS &&
                        !hostState.systemManagedContentBounds &&
                        routeId != PLAYBACK_PLAYER_ROUTE_ID
                    ) {
                        Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    } else Modifier,
                )) {
                    team.bjtuss.bjtuselfservice.shared.feature.shell.AuthenticatedAppShell(
                        session = session,
                        platform = currentPlatform(),
                        windowClass = adaptiveWindowClassFor(
                            widthDp = maxWidth.value.toInt(),
                            fontScale = effectiveFontScale,
                        ),
                        nativeNavigationEnabled = true,
                        nativeTabBarEnabled = nativeTabBarEnabled,
                        nativeHostState = hostState,
                        useNativeTitleBar = useNativeTitleBar,
                        onOpenNativeRoute = onOpenNativeRoute,
                        onSelectNativeTab = onSelectNativeTab,
                        onNativeTabItemsChanged = onNativeTabItemsChanged,
                        onNativeTitleChanged = onNativeTitleChanged,
                        onNativeActionChanged = onNativeActionChanged,
                        onOpenExternalUrl = onOpenExternalUrl,
                        forcedRouteId = routeId,
                        onCloseNativeRoute = onCloseNativeRoute,
                        fileGatewayOverride = fileGateway,
                        directoryGatewayOverride = directoryGateway,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlatformAppTheme(
    useDarkTheme: Boolean,
    dynamicColorEnabled: Boolean,
    paletteId: String? = null,
    pureBlack: Boolean = false,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    paletteVariant: MonetVariant = MonetVariant.STANDARD,
    liquidGlassEnabled: Boolean = true,
    /** 桌面端原生窗口材质开关（macOS 侧边栏模糊 / Windows 11 云母）；移动端忽略。 */
    windowMaterialEnabled: Boolean = true,
    /** 临时活动主题覆盖（只改强调色与活动公告卡容器色，不改已保存外观偏好）。 */
    activityTheme: PublicDataActivityTheme? = null,
    content: @Composable (effectiveFontScale: Float) -> Unit,
) {
    val systemDensity = LocalDensity.current
    val effectiveFontScale = rememberPlatformFontScale(systemDensity.fontScale)
    val increasedContrast = rememberPlatformIncreasedContrast()
    val reduceMotion = rememberPlatformReduceMotion()
    val reduceTransparency = rememberPlatformReduceTransparency()
    val effectiveActivityTheme = activityTheme?.takeUnless { increasedContrast }
    val colorScheme = resolveColorScheme(
        paletteId = paletteId,
        darkTheme = useDarkTheme,
        dynamicColorEnabled = dynamicColorEnabled,
        increasedContrast = increasedContrast,
        pureBlack = pureBlack,
        paletteVariant = paletteVariant,
        activityTheme = effectiveActivityTheme,
    )
    val activityPalette = effectiveActivityTheme?.let {
        publicDataActivityPalette(it, colorScheme.isDarkSurface)
    }
    // 减少透明度/增强对比度是系统级可访问性要求，此时不启用原生材质，侧栏保持实色。
    val windowMaterialActive = ApplyPlatformSystemBarAppearance(
        background = colorScheme.pageCanvas,
        windowMaterialEnabled = windowMaterialEnabled && !reduceTransparency && !increasedContrast,
    )
    // iOS 宿主在 Compose 首帧之前先画底色，顶栏玻璃色调也取自它；换色卡后要同步。
    SideEffect {
        val darkOverride = useDarkTheme.takeUnless { themeMode == ThemeMode.SYSTEM }
        publishPlatformHostBackground(paletteId, increasedContrast, pureBlack, darkOverride, paletteVariant)
    }
    CompositionLocalProvider(
        LocalDensity provides Density(systemDensity.density, effectiveFontScale),
        LocalReduceMotion provides reduceMotion,
        LocalReduceTransparency provides reduceTransparency,
        LocalLiquidGlassEnabled provides liquidGlassEnabled,
        LocalWindowMaterialActive provides windowMaterialActive,
        LocalPublicDataActivityPalette provides activityPalette,
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = if (reduceMotion) ReducedMotionScheme else MotionScheme.expressive(),
            shapes = expressiveShapes,
            typography = expressiveTypography,
        ) {
            // 桌面/Windows 鼠标点击后控件仍有焦点，但焦点框只在键盘导航时出现（`:focus-visible`）。
            // 闸门放在主题里，主界面与所有原生二级页共用同一套判定。
            FocusVisibleGate { content(effectiveFontScale) }
        }
    }
}

internal fun adaptiveWindowClassFor(widthDp: Int, fontScale: Float): WindowClass {
    val widthClass = windowClassFor(widthDp)
    return if (widthClass == WindowClass.Expanded && fontScale >= 1.5f) {
        WindowClass.Medium
    } else {
        widthClass
    }
}
