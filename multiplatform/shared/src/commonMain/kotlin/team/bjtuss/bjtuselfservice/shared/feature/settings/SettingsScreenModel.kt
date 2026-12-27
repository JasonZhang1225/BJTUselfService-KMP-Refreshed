package team.bjtuss.bjtuselfservice.shared.feature.settings

import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetVariant
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataActivityTheme
import team.bjtuss.bjtuselfservice.shared.runtime.AccountWork
import team.bjtuss.bjtuselfservice.shared.runtime.inAccount
import team.bjtuss.bjtuselfservice.shared.runtime.accountState
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppSection
import team.bjtuss.bjtuselfservice.shared.feature.shell.NavigationLayout
import team.bjtuss.bjtuselfservice.shared.feature.shell.applicationSections
import team.bjtuss.bjtuselfservice.shared.feature.shell.navigationShortcuts
import team.bjtuss.bjtuselfservice.shared.feature.theme.ThemeMode
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageCategory
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageMaintenance
import team.bjtuss.bjtuselfservice.shared.cleanup.StorageScanResult
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

/** 设备可能保留其他账号的功能开关。引导只展示当前账号已配置且开启的物理实验。 */
internal fun AppPreferences.navigationGuidePreferences(physicsLabConfigured: Boolean): AppPreferences =
    if (physicsLabConfigured) this else copy(physicsLabEnabled = false)

sealed interface OfflineCacheActionState {
    data object Idle : OfflineCacheActionState
    data object Clearing : OfflineCacheActionState
    data object Cleared : OfflineCacheActionState
    data object Failed : OfflineCacheActionState
}

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState

    /** 已拿到最新 Release（无论有无更新）；[hasUpdate] 供 UI 决定是否突出显示。 */
    data class Done(
        val release: AppUpdateChecker.Release,
        val hasUpdate: Boolean,
    ) : UpdateCheckState

    data object Failed : UpdateCheckState
}

data class StorageMaintenanceState(
    val scanning: Boolean = false,
    val progress: Float = 0f,
    val scan: StorageScanResult? = null,
    val cleaning: Boolean = false,
    val message: String? = null,
    val error: Boolean = false,
)

data class SettingsUiState(
    val preferences: AppPreferences,
    val cacheAction: OfflineCacheActionState = OfflineCacheActionState.Idle,
    val dataWipeAction: OfflineCacheActionState = OfflineCacheActionState.Idle,
    val saveFailed: Boolean = false,
    val updateCheck: UpdateCheckState = UpdateCheckState.Idle,
    val storage: StorageMaintenanceState = StorageMaintenanceState(),
    /** Debug 本地预览的活动主题 wireId；只存在内存，不改保存的外观偏好。 */
    val activityThemePreviewId: String? = null,
)

/**
 * 设置状态只保存普通偏好；凭据与 Cookie 仍由现有安全退出路径管理。
 * 浅深色始终跟随系统；[AppPreferences.dynamicColor] 只在 Android 生效，设置页已并入「外观」卡片。
 */
class SettingsScreenModel(
    initialPreferences: AppPreferences,
    private val persistPreferences: (AppPreferences) -> Boolean,
    private val clearAccountCache: suspend () -> Boolean,
    private val wipeAllLocalData: suspend () -> Boolean,
    private val checkLatestRelease: suspend () -> AppUpdateChecker.Result,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val prepareUninstall: (suspend () -> Boolean)? = null,
    private val checkReleaseFromSource: (suspend (UpdateSource) -> AppUpdateChecker.Result)? = null,
    private val accountWork: AccountWork? = null,
    initialAutomaticUpdateChecked: Boolean = false,
    private val storageMaintenance: StorageMaintenance? = null,
    private val platform: PlatformInfo = currentPlatform(),
    /** 运行期实际生效的 build（Windows 热更后为 active slot 的签名 build），默认读 AppUpdateChecker 的 provider。 */
    private val currentBuildProvider: () -> Int = { AppUpdateChecker.currentRunningBuild() },
) {
    private val mutableState = MutableStateFlow(SettingsUiState(initialPreferences.copy(
        autoSyncGrades = true, autoSyncHomework = true, autoSyncSchedule = true, autoSyncExams = true,
    )))
    val state: StateFlow<SettingsUiState> = mutableState.asStateFlow()
    @Volatile
    private var automaticUpdateChecked = initialAutomaticUpdateChecked
    private var postponedUntilMillis = initialPreferences.updatePostponedUntilMillis
    private val storageScope = if (storageMaintenance == null) null else
        accountWork?.scope(Dispatchers.Default) ?: CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var storageScanJob: Job? = null
    private var storageScanGeneration = 0L
    val storageMaintenanceAvailable: Boolean get() = storageMaintenance != null

    /** 确认引导只写入顺序，不把临时过滤后的功能开关写回设置。 */
    internal fun saveNavigationGuide(
        selected: List<AppSection>,
        layout: NavigationLayout,
        physicsLabConfigured: Boolean,
    ): Boolean {
        val allowed = state.value.preferences.navigationGuidePreferences(physicsLabConfigured)
        val ids = selected.map { it.name }
        if (navigationShortcuts(allowed.copy(bottomNavigationItems = ids), layout) != selected) return false
        updatePreferences { copy(bottomNavigationItems = ids) }
        return !state.value.saveFailed
    }

    internal fun setBottomNavigationItem(routeId: String, enabled: Boolean, layout: NavigationLayout = NavigationLayout.IOS) {
        val current = mutableState.value.preferences
        val candidates = applicationSections(current)
        if (candidates.none { it.name == routeId }) return
        val limit = layout.shortcutLimit(current.pinSettingsInNavigation)
        val selected = navigationShortcuts(current, layout).map { it.name }
        if (enabled == (routeId in selected) || (enabled && limit != null && selected.size >= limit)) return
        val updated = if (enabled) selected + routeId else selected - routeId
        val order = updated + current.hiddenSidebarItems(layout, selected.size)
        updatePreferences {
            copy(bottomNavigationItems = order)
        }
    }

    /** Windows 窄窗只编辑当前可见的前几项。后面的侧栏项依次保留，移出时自动补位。 */
    private fun AppPreferences.hiddenSidebarItems(layout: NavigationLayout, visibleCount: Int): List<String> =
        if (layout == NavigationLayout.WINDOWS_BAR) {
            navigationShortcuts(this, NavigationLayout.WINDOWS_SIDEBAR).drop(visibleCount).map { it.name }
        } else emptyList()

    fun setPinSettingsInNavigation(enabled: Boolean) = updatePreferences {
        copy(pinSettingsInNavigation = enabled)
    }

    internal fun setBottomNavigationOrder(routeIds: List<String>, layout: NavigationLayout = NavigationLayout.IOS): Boolean {
        val current = mutableState.value.preferences
        val selected = navigationShortcuts(current, layout).map { it.name }
        // Reordering cannot add, remove, duplicate, or move the fixed entries.
        if (routeIds.size != selected.size || routeIds.toSet() != selected.toSet()) return false
        val order = routeIds + current.hiddenSidebarItems(layout, selected.size)
        updatePreferences { copy(bottomNavigationItems = order) }
        return !mutableState.value.saveFailed
    }

    internal fun moveBottomNavigationItem(routeId: String, direction: Int, layout: NavigationLayout = NavigationLayout.IOS): Boolean {
        if (direction != -1 && direction != 1) return false
        val current = mutableState.value.preferences
        val selected = navigationShortcuts(current, layout).map { it.name }.toMutableList()
        val index = selected.indexOf(routeId)
        val target = index + direction
        if (index < 0 || target !in selected.indices) return false
        selected.add(target, selected.removeAt(index))
        return setBottomNavigationOrder(selected, layout)
    }

    /**
     * 保存「应用」页的显示顺序与已隐藏集合。
     * 调用方只在松手 / 隐藏等单次动作结束后调用，拖动过程中不触碰这里。
     */
    internal fun setApplicationLayout(order: List<String>, hidden: Set<String>): Boolean {
        updatePreferences { copy(applicationOrder = order, hiddenApplications = hidden) }
        return !mutableState.value.saveFailed
    }

    /** 只更新已隐藏集合（隐藏/恢复单个入口时保留默认顺序或既有自定义顺序）。 */
    internal fun setHiddenApplications(hidden: Set<String>): Boolean {
        updatePreferences { copy(hiddenApplications = hidden) }
        return !mutableState.value.saveFailed
    }

    /** 「恢复默认」：清除自定义顺序并恢复显示全部应用入口。 */
    internal fun resetApplicationLayout(): Boolean {
        updatePreferences { copy(applicationOrder = null, hiddenApplications = emptySet()) }
        return !mutableState.value.saveFailed
    }

    fun setAutoSyncPhyVlab(enabled: Boolean) = updatePreferences {
        copy(autoSyncPhyVlab = enabled)
    }

    fun setShowPhyVlabInBottomNav(enabled: Boolean) = updatePreferences {
        copy(showPhyVlabInBottomNav = enabled)
    }

    fun setPhysicsLabEnabled(enabled: Boolean) = updatePreferences { copy(physicsLabEnabled = enabled) }
    fun setAggregateAssignments(enabled: Boolean) = updatePreferences { copy(aggregateAssignments = enabled) }
    fun setCitelEnabled(enabled: Boolean) = updatePreferences { copy(citelEnabled = enabled) }
    fun setShowScheduleSaturday(enabled: Boolean) = updatePreferences { copy(showScheduleSaturday = enabled) }
    fun setShowScheduleSunday(enabled: Boolean) = updatePreferences { copy(showScheduleSunday = enabled) }
    fun setColorByCourse(enabled: Boolean) = updatePreferences { copy(colorByCourse = enabled) }
    fun setStaggeredSecondSlot(enabled: Boolean) = updatePreferences { copy(staggeredSecondSlot = enabled) }
    fun setFlowerQuotesEnabled(enabled: Boolean) = updatePreferences { copy(flowerQuotesEnabled = enabled) }
    fun setFlowerAiEnabled(enabled: Boolean) = updatePreferences { copy(flowerAiEnabled = enabled) }
    fun setFlowerAiProvider(provider: String) = updatePreferences { copy(flowerAiProvider = provider) }
    fun setFlowerAiBaseUrl(baseUrl: String) = updatePreferences { copy(flowerAiBaseUrl = baseUrl) }
    fun setFlowerAiModel(model: String) = updatePreferences { copy(flowerAiModel = model) }
    fun setFlowerAiUserPrompt(prompt: String) = updatePreferences { copy(flowerAiUserPrompt = prompt) }

    /** 配置页一次性保存服务商、地址、模型与补充偏好，避免多次落盘造成中间态。 */
    fun updateFlowerAiConfig(
        provider: String,
        baseUrl: String,
        model: String,
        userPrompt: String,
    ) = updatePreferences {
        copy(
            flowerAiProvider = provider,
            flowerAiBaseUrl = baseUrl,
            flowerAiModel = model,
            flowerAiUserPrompt = userPrompt,
        )
    }

    fun setAgentGradesAllowed(allowed: Boolean) = updatePreferences { copy(agentGradesAllowed = allowed) }

    fun setAgentPluginEnabled(enabled: Boolean) = updatePreferences { copy(agentPluginEnabled = enabled) }

    fun setPhyVlabEnabled(enabled: Boolean) = updatePreferences {
        copy(
            autoSyncPhyVlab = enabled,
            showPhyVlabInBottomNav = enabled,
        )
    }

    fun setUpdateSource(source: UpdateSource) {
        if (mutableState.value.updateCheck == UpdateCheckState.Checking) return
        updatePreferences { copy(updateSource = source) }
        if (!mutableState.value.saveFailed) dismissUpdateCheck()
    }

    /** Android Material You 动态取色；设置页已并入「外观」的「壁纸取色」档，保留给底层偏好与测试。 */
    fun setDynamicColor(enabled: Boolean) = updatePreferences {
        copy(dynamicColor = enabled)
    }

    /** 选中一组色卡；同时关掉壁纸取色，避免两个开关互相矛盾。 */
    fun setPalette(paletteId: String) = updatePreferences {
        copy(paletteId = paletteId, dynamicColor = false)
    }

    fun setPaletteVariant(variant: MonetVariant) = updatePreferences { copy(paletteVariant = variant) }
    fun setLiquidGlassEnabled(enabled: Boolean) = updatePreferences { copy(liquidGlassEnabled = enabled) }

    /** 桌面端原生窗口材质（macOS 侧边栏模糊 / Windows 11 云母）。 */
    fun setWindowMaterialEnabled(enabled: Boolean) = updatePreferences { copy(windowMaterialEnabled = enabled) }

    /** Android「壁纸取色」：回到平台默认配色并开启动态取色；其它平台设置页不展示这一档。 */
    fun setWallpaperColor() = updatePreferences {
        copy(paletteId = null, dynamicColor = true)
    }

    /** 主题模式：跟随系统 / 浅色 / 深色。 */
    fun setThemeMode(mode: ThemeMode) = updatePreferences { copy(theme = mode.setting) }

    /** 纯黑（OLED）：只影响深色。 */
    fun setPureBlack(enabled: Boolean) = updatePreferences { copy(pureBlack = enabled) }

    /** Debug 本地预览活动主题；不改用户保存的色卡、壁纸取色或自定义配色。 */
    fun setActivityThemePreview(themeId: String?) {
        val resolved = PublicDataActivityTheme.fromWire(themeId)?.wireId
        mutableState.value = mutableState.value.copy(activityThemePreviewId = resolved)
    }

    suspend fun clearOfflineCache() = accountWork.inAccount { clearOfflineCacheInAccount() }

    private suspend fun clearOfflineCacheInAccount() {
        if (mutableState.value.cacheAction == OfflineCacheActionState.Clearing) return
        mutableState.value = mutableState.value.copy(cacheAction = OfflineCacheActionState.Clearing)
        mutableState.value = mutableState.value.copy(
            cacheAction = if (runCatching { clearAccountCache() }.getOrDefault(false)) {
                OfflineCacheActionState.Cleared
            } else {
                OfflineCacheActionState.Failed
            },
        )
    }

    /**
     * 清除全部本地数据：所有账号的离线缓存、应用设置与系统安全存储中的登录信息。
     * 供桌面端卸载前的兜底清理（macOS 删除 .app 不会清 Application Support/Keychain）。
     */
    suspend fun clearAllLocalData() { runDataWipe(wipeAllLocalData) }

    suspend fun prepareForUninstall() { runDataWipe(prepareUninstall ?: return) }

    private suspend fun runDataWipe(action: suspend () -> Boolean) {
        if (mutableState.value.dataWipeAction == OfflineCacheActionState.Clearing) return
        mutableState.value = mutableState.value.copy(dataWipeAction = OfflineCacheActionState.Clearing)
        val wiped = try {
            action()
        } catch (_: Exception) {
            false
        }
        mutableState.value = mutableState.value.copy(
            dataWipeAction = if (wiped) OfflineCacheActionState.Cleared else OfflineCacheActionState.Failed,
            // 全量清除后持久化偏好已为空，回到默认值，避免界面继续显示旧设置。
            preferences = if (wiped) AppPreferences() else mutableState.value.preferences,
        )
    }

    fun dismissFeedback() {
        mutableState.value = mutableState.value.copy(
            cacheAction = OfflineCacheActionState.Idle,
            dataWipeAction = OfflineCacheActionState.Idle,
            saveFailed = false,
        )
    }

    /** 进入「空间占用」二级页：没有结果时自动开扫，已有结果保留不重扫。 */
    fun enterStorageUsage() {
        if (mutableState.value.storage.scan == null && !mutableState.value.storage.scanning) scanStorageMaintenance()
    }

    /** 离开页面：只取消正在跑的扫描，已得到的结果与提示保留给下次进入。 */
    fun leaveStorageUsage() {
        storageScanGeneration++
        storageScanJob?.cancel()
        storageScanJob = null
        mutableState.value = mutableState.value.copy(
            storage = mutableState.value.storage.copy(scanning = false, progress = 0f),
        )
    }

    fun scanStorageMaintenance(clearMessage: Boolean = true) {
        val maintenance = storageMaintenance ?: return
        val generation = ++storageScanGeneration
        storageScanJob?.cancel()
        mutableState.value = mutableState.value.copy(
            storage = mutableState.value.storage.copy(
                scanning = true,
                progress = 0f,
                error = false,
                message = if (clearMessage) null else mutableState.value.storage.message,
            ),
        )
        storageScanJob = storageScope?.launch {
            try {
                val result = maintenance.scan { progress ->
                    if (generation == storageScanGeneration) {
                        mutableState.value = mutableState.value.copy(
                            storage = mutableState.value.storage.copy(progress = progress.coerceIn(0f, 1f)),
                        )
                    }
                }
                if (generation == storageScanGeneration) {
                    mutableState.value = mutableState.value.copy(
                        storage = mutableState.value.storage.copy(scanning = false, progress = 1f, scan = result),
                    )
                }
            } catch (cancelled: CancellationException) {
                if (generation == storageScanGeneration) {
                    mutableState.value = mutableState.value.copy(storage = mutableState.value.storage.copy(scanning = false))
                }
                throw cancelled
            } catch (_: Exception) {
                if (generation == storageScanGeneration) {
                    mutableState.value = mutableState.value.copy(
                        storage = mutableState.value.storage.copy(scanning = false, error = true, message = "扫描失败，请稍后重试。"),
                    )
                }
            }
        }
    }

    suspend fun clearStorageMaintenance(categories: Set<StorageCategory>) = accountWork.inAccount {
        val maintenance = storageMaintenance ?: return@inAccount
        if (mutableState.value.storage.cleaning || categories.isEmpty()) return@inAccount
        mutableState.value = mutableState.value.copy(
            storage = mutableState.value.storage.copy(cleaning = true, message = null, error = false),
        )
        val result = try {
            maintenance.clear(categories)
        } catch (cancelled: CancellationException) {
            mutableState.value = mutableState.value.copy(storage = mutableState.value.storage.copy(cleaning = false))
            throw cancelled
        } catch (_: Exception) {
            null
        }
        val message = when {
            result == null -> "清理失败，请稍后重试。"
            result.succeeded -> buildString {
                append("已清理所选项目。")
                if (result.skippedLiveTaskCount > 0) append("已跳过 ${result.skippedLiveTaskCount} 个运行中的回放任务。")
            }
            else -> "部分项目清理失败，请查看刷新后的列表并重试。"
        }
        mutableState.value = mutableState.value.copy(
            storage = mutableState.value.storage.copy(cleaning = false, message = message, error = result?.succeeded != true),
        )
        scanStorageMaintenance(clearMessage = false)
    }

    fun dismissStorageMessage() {
        mutableState.value = mutableState.value.copy(storage = mutableState.value.storage.copy(message = null, error = false))
    }

    /**
     * 触发更新检测；进行中不重复发起。结果写入 [SettingsUiState.updateCheck]。
     *
     * @param silentOnMiss 自动检测（进主界面后）为 true：无更新或失败时回到 Idle 不打扰用户；
     * 手动点「检查更新」为 false：始终弹结果（已最新/失败也明确告知）。
     */
    suspend fun checkForUpdate(silentOnMiss: Boolean = false) = accountWork.inAccount { checkForUpdateInAccount(silentOnMiss = silentOnMiss) }

    private suspend fun checkForUpdateInAccount(silentOnMiss: Boolean = false) {
        if (mutableState.value.updateCheck == UpdateCheckState.Checking) return
        if (silentOnMiss) {
            if (automaticUpdateChecked || !mutableState.value.preferences.checkUpdate || nowMillis() < postponedUntilMillis) return
            automaticUpdateChecked = true
        }
        mutableState.value = mutableState.value.copy(updateCheck = UpdateCheckState.Checking)
        val result = try {
            checkReleaseFromSource?.invoke(mutableState.value.preferences.updateSource) ?: checkLatestRelease()
        } catch (cancelled: CancellationException) {
            if (silentOnMiss) automaticUpdateChecked = false
            mutableState.value = mutableState.value.copy(updateCheck = UpdateCheckState.Idle)
            throw cancelled
        } catch (_: Exception) {
            AppUpdateChecker.Result.Unavailable
        }
        val nextUpdateCheck = when (result) {
            is AppUpdateChecker.Result.Success -> {
                val hasUpdate = AppUpdateChecker.isNewerForPlatform(
                    result.release, platform, currentBuild = currentBuildProvider(),
                )
                if ((!silentOnMiss || nowMillis() >= postponedUntilMillis) && (hasUpdate || !silentOnMiss)) {
                    UpdateCheckState.Done(release = result.release, hasUpdate = hasUpdate)
                } else {
                    UpdateCheckState.Idle
                }
            }
            else -> {
                // 静默自动检查因无网/超时失败时不永久锁死，允许恢复在线或回到前台后补查一次。
                if (silentOnMiss) automaticUpdateChecked = false
                if (silentOnMiss) UpdateCheckState.Idle else UpdateCheckState.Failed
            }
        }
        mutableState.value = mutableState.value.copy(updateCheck = nextUpdateCheck)
    }

    fun postponeUpdate() {
        if ((mutableState.value.updateCheck as? UpdateCheckState.Done)?.hasUpdate == true) {
            postponedUntilMillis = nowMillis() + 24L * 60 * 60 * 1000
            updatePreferences { copy(updatePostponedUntilMillis = postponedUntilMillis) }
        }
        dismissUpdateCheck()
    }

    /** 关闭更新结果（弹窗/提示），回到 Idle。 */
    fun dismissUpdateCheck() {
        mutableState.value = mutableState.value.copy(updateCheck = UpdateCheckState.Idle)
    }

    private fun updatePreferences(transform: AppPreferences.() -> AppPreferences) {
        val updated = mutableState.value.preferences.transform()
        val saved = runCatching { persistPreferences(updated) }.getOrDefault(false)
        mutableState.value = mutableState.value.copy(
            preferences = if (saved) updated else mutableState.value.preferences,
            saveFailed = !saved,
        )
    }
}

/**
 * 与系统显示一致按 1000 进位、固定一位小数（`1.0 KB`、`54.4 MB`）。
 * 系统「应用存储」用十进制单位，旧的 1024 进位会让同字节数偏大约 4.9%。
 */
internal fun formatStorageBytes(bytes: Long): String {
    if (bytes < 1000L) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1000.0
    var unit = 0
    // 进位前先按四舍五入判断，避免出现「1000.0 KB」这种该升单位的写法。
    while (unit < units.lastIndex && value >= 999.95) {
        value /= 1000.0
        unit++
    }
    val tenths = (value * 10.0).roundToInt()
    return "${tenths / 10}.${tenths % 10} ${units[unit]}"
}
