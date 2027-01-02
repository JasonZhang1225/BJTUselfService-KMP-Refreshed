package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource
import team.bjtuss.bjtuselfservice.shared.feature.common.ConnectedChoiceRow
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardRow
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.navigationLayout
import team.bjtuss.bjtuselfservice.shared.feature.shell.NavigationLayout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AppleSegmentedControl
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.platformSupportsDynamicColor
import team.bjtuss.bjtuselfservice.shared.system.rememberPlatformIncreasedContrast
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.update.ReleaseNoteBlock
import team.bjtuss.bjtuselfservice.shared.update.annotatedInlineMarkdown
import team.bjtuss.bjtuselfservice.shared.update.parseReleaseNotes
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheetOrAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollColumn
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole

@Composable
internal fun AssignmentAggregationCard(
    enabled: Boolean,
    onEnabled: (Boolean) -> Unit,
) = SettingSwitchCard("作业聚合", "聚合课程平台、CITEL、物理在线和手动作业", enabled, onEnabled)

@Composable
internal fun StaggeredClassTimeCard(
    enabled: Boolean,
    onEnabled: (Boolean) -> Unit,
) = SettingSwitchCard(
    "错峰上课时间",
    "第二节在逸夫教学楼（YF）、思源西楼（SX）上课时，按 10:30–12:20 显示",
    enabled,
    onEnabled,
)

/** 单项开关卡：明亮 [contentCard] 纸面 + 与卡片同形的整行按压反馈。 */
@Composable
private fun SettingSwitchCard(
    title: String,
    detail: String,
    enabled: Boolean,
    onEnabled: (Boolean) -> Unit,
) {
    GroupedCardRow(GroupedCardPosition.SINGLE, color = MaterialTheme.colorScheme.contentCard) {
        SettingsSwitchContent(
            position = GroupedCardPosition.SINGLE,
            title = title,
            detail = detail,
            checked = enabled,
            onCheckedChange = onEnabled,
        )
    }
}

/** 功能开关行：标题 + 配置状态 + 独立的账号设置入口 + 开关。 */
@Composable
private fun FeatureSwitchRowContent(
    position: GroupedCardPosition,
    name: String,
    enabled: Boolean,
    configured: Boolean,
    onEnabled: (Boolean) -> Unit,
    onSettings: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = ExpressiveSpacing.touchTarget)
            .padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            if (onSettings != null && !configured) {
                Text(
                    "请先配置账号和密码",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        if (configured) {
            Surface(
                shape = ExpressiveCorners.capsule,
                color = colors.secondaryContainer,
                contentColor = colors.onSecondaryContainer,
            ) {
                Text(
                    "已配置",
                    Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
        }
        if (onSettings != null) {
            TextButton(
                onClick = onSettings,
                modifier = Modifier.semantics { contentDescription = "${name.removePrefix("启用").trim()}账号设置" },
            ) { Text("设置") }
        }
        Switch(
            checked = enabled,
            onCheckedChange = onEnabled,
            enabled = onSettings == null || configured || enabled,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

/**
 * 「小花会说台词」行：左侧标题 + 说明，右侧可选「自定义 AI」状态标签、
 * 「配置」入口与开关；布局与下方「启用物理在线」保持一致。
 */
@Composable
private fun FlowerQuotesRowContent(
    enabled: Boolean,
    configured: Boolean,
    onEnabled: (Boolean) -> Unit,
    onSettings: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = ExpressiveSpacing.touchTarget)
            .padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("小花会说台词", style = MaterialTheme.typography.titleSmall)
            Text(
                "开启后首页小花会结合课表与作业随机展示趣味台词；关闭后仅显示简洁状态说明",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        if (configured) {
            Surface(
                shape = ExpressiveCorners.capsule,
                color = colors.secondaryContainer,
                contentColor = colors.onSecondaryContainer,
            ) {
                Text(
                    "自定义 AI",
                    Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
        }
        TextButton(
            onClick = onSettings,
            modifier = Modifier.semantics { contentDescription = "小花会说台词配置" },
        ) { Text("配置") }
        Switch(
            checked = enabled,
            onCheckedChange = onEnabled,
            modifier = Modifier.padding(start = 4.dp)
                .semantics { contentDescription = "小花会说台词开关" },
        )
    }
}

@Composable
internal fun FeatureSwitchesCard(
    phyVlabEnabled: Boolean, physicsLabEnabled: Boolean, citelEnabled: Boolean,
    physicsLabConfigured: Boolean, citelConfigured: Boolean,
    onPhyVlabEnabled: (Boolean) -> Unit, onPhysicsLabEnabled: (Boolean) -> Unit, onCitelEnabled: (Boolean) -> Unit,
    onPhysicsLabSettings: () -> Unit, onCitelSettings: () -> Unit,
    physicsDemoEnabled: Boolean = false, physicsDemoConfigured: Boolean = false,
    onPhysicsDemoEnabled: (Boolean) -> Unit = {}, onPhysicsDemoSettings: () -> Unit = {},
    phyVlabConfigured: Boolean = false, onPhyVlabSettings: () -> Unit = {},
    agentPluginTitle: String? = null, agentPluginEnabled: Boolean = false, onAgentPluginEnabled: (Boolean) -> Unit = {},
) {
    val rows = buildFeatureSwitchRows(
        phyVlabEnabled = phyVlabEnabled,
        physicsLabEnabled = physicsLabEnabled,
        citelEnabled = citelEnabled,
        physicsLabConfigured = physicsLabConfigured,
        citelConfigured = citelConfigured,
        onPhyVlabEnabled = onPhyVlabEnabled,
        onPhysicsLabEnabled = onPhysicsLabEnabled,
        onCitelEnabled = onCitelEnabled,
        onPhysicsLabSettings = onPhysicsLabSettings,
        onCitelSettings = onCitelSettings,
        physicsDemoEnabled = physicsDemoEnabled,
        physicsDemoConfigured = physicsDemoConfigured,
        onPhysicsDemoEnabled = onPhysicsDemoEnabled,
        onPhysicsDemoSettings = onPhysicsDemoSettings,
        phyVlabConfigured = phyVlabConfigured,
        onPhyVlabSettings = onPhyVlabSettings,
        agentPluginTitle = agentPluginTitle,
        agentPluginEnabled = agentPluginEnabled,
        onAgentPluginEnabled = onAgentPluginEnabled,
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ExpressiveSpacing.connection),
    ) {
        rows.forEachIndexed { index, row ->
            key(row.key) {
                GroupedCardRow(
                    position = groupedCardPosition(index, rows.size),
                    color = MaterialTheme.colorScheme.contentCard,
                ) { row.content(groupedCardPosition(index, rows.size)) }
            }
        }
    }
}

/** 一行功能开关的数据描述：内容按组内位置取连接形状。 */
private class FeatureSwitchSpec(
    val key: String,
    val content: @Composable (GroupedCardPosition) -> Unit,
)

private fun buildFeatureSwitchRows(
    phyVlabEnabled: Boolean, physicsLabEnabled: Boolean, citelEnabled: Boolean,
    physicsLabConfigured: Boolean, citelConfigured: Boolean,
    onPhyVlabEnabled: (Boolean) -> Unit, onPhysicsLabEnabled: (Boolean) -> Unit, onCitelEnabled: (Boolean) -> Unit,
    onPhysicsLabSettings: () -> Unit, onCitelSettings: () -> Unit,
    physicsDemoEnabled: Boolean, physicsDemoConfigured: Boolean,
    onPhysicsDemoEnabled: (Boolean) -> Unit, onPhysicsDemoSettings: () -> Unit,
    phyVlabConfigured: Boolean, onPhyVlabSettings: () -> Unit,
    agentPluginTitle: String?, agentPluginEnabled: Boolean, onAgentPluginEnabled: (Boolean) -> Unit,
): List<FeatureSwitchSpec> = buildList {
    agentPluginTitle?.let { title ->
        add(FeatureSwitchSpec("settings-agent-plugin") { position ->
            SettingsSwitchContent(
                position = position,
                title = "启用 $title",
                detail = null,
                checked = agentPluginEnabled,
                onCheckedChange = onAgentPluginEnabled,
            )
        })
    }
    add(FeatureSwitchSpec("settings-phyvlab") { position ->
        FeatureSwitchRowContent(position, "启用物理在线", phyVlabEnabled, phyVlabConfigured, onPhyVlabEnabled, onPhyVlabSettings)
    })
    add(FeatureSwitchSpec("settings-physics-lab") { position ->
        FeatureSwitchRowContent(position, "启用物理实验", physicsLabEnabled, physicsLabConfigured, onPhysicsLabEnabled, onPhysicsLabSettings)
    })
    add(FeatureSwitchSpec("settings-physics-demo") { position ->
        FeatureSwitchRowContent(position, "启用演示实验", physicsDemoEnabled, physicsDemoConfigured, onPhysicsDemoEnabled, onPhysicsDemoSettings)
    })
    add(FeatureSwitchSpec("settings-citel") { position ->
        FeatureSwitchRowContent(position, "启用 CITEL", citelEnabled, citelConfigured, onCitelEnabled, onCitelSettings)
    })
}

@Composable
fun SettingsWorkspace(
    model: SettingsScreenModel,
    accountName: String,
    platform: PlatformInfo,
    expanded: Boolean,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
    physicsLabConfigured: Boolean = false,
    citelConfigured: Boolean = false,
    onPhysicsLabSettings: () -> Unit = {},
    onCitelSettings: () -> Unit = {},
    physicsDemoEnabled: Boolean = false,
    physicsDemoConfigured: Boolean = false,
    onPhysicsDemoEnabled: (Boolean) -> Unit = {},
    onPhysicsDemoSettings: () -> Unit = {},
    phyVlabConfigured: Boolean = false,
    onPhyVlabSettings: () -> Unit = {},
    flowerAiConfigured: Boolean = false,
    onOpenFlowerQuotesSettings: () -> Unit = {},
    onAgentPluginEnabled: (Boolean) -> Unit = model::setAgentPluginEnabled,
    onOpenAppearance: () -> Unit = {},
    onOpenNavigationSettings: () -> Unit = {},
    onOpenChangelog: () -> Unit = {},
    onOpenStorageUsage: () -> Unit = {},
    /** 公开数据源（公告 + 节假日，只读原型）卡片插槽；null 时（预览/未接入宿主）隐藏「公开信息」分组。 */
    publicDataCard: (@Composable () -> Unit)? = null,
) {
    val state by model.state.collectAsState()
    val scope = rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }
    var confirmUninstall by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val pageScrollState = rememberScrollState()
    // 真实偏移上报给壳层算玻璃浓度（手势累加会漂，读列表状态不会）。

    if (confirmClear) {
        AppleAlert(
            title = "清除当前账号离线缓存？",
            message = "成绩、课表、考试和作业的离线副本会被删除；不会退出账号。之后可从学校系统重新下载。",
            actions = listOf(
                AppleAlertAction("取消", AppleAlertRole.Cancel) { confirmClear = false },
                AppleAlertAction("清除缓存", AppleAlertRole.Destructive) {
                    confirmClear = false
                    scope.launch { model.clearOfflineCache() }
                },
            ),
            onDismissRequest = { confirmClear = false },
        )
    }

    if (confirmWipe) {
        AppleAlert(
            title = "清除全部本地数据？",
            message = "所有账号的离线缓存、应用设置和系统安全存储中的登录信息都会被删除，" +
                "清理成功后将立即退出登录。适合卸载应用前彻底清理本机数据。",
            actions = listOf(
                AppleAlertAction("取消", AppleAlertRole.Cancel) { confirmWipe = false },
                AppleAlertAction("全部清除", AppleAlertRole.Destructive) {
                    confirmWipe = false
                    scope.launch { model.clearAllLocalData() }
                },
            ),
            onDismissRequest = { confirmWipe = false },
        )
    }

    if (confirmUninstall) AppleAlert(
        title = "卸载前清理？",
        message = "删除所有账号的离线数据、应用设置和登录信息，并移除本 App 安装的 AI 助手。成功后退出登录。" +
            "App 正在运行时保留空数据库和加密密钥；退出 App 后可通过 agent uninstall-app --yes 删除剩余文件和密钥，并将 App 移到废纸篓。",
        actions = listOf(
            AppleAlertAction("取消", AppleAlertRole.Cancel) { confirmUninstall = false },
            AppleAlertAction("清理并退出登录", AppleAlertRole.Destructive) {
                confirmUninstall = false
                scope.launch { model.prepareForUninstall() }
            },
        ),
        onDismissRequest = { confirmUninstall = false },
    )

    // 检查结果弹窗提到 SettingsWorkspace 外层渲染：「前往下载」属于应用壳层导航动作，
    // 挂在页面里时用户不在设置页就永远看不到自动检测出的新版本提示。

    TopScrollColumn(
        state = pageScrollState,
        modifier = modifier.fillMaxSize().desktopTouchScroll(pageScrollState),
        contentModifier = Modifier.padding(
            horizontal = if (expanded) 8.dp else 16.dp,
            vertical = 14.dp,
        )
            // 原生栏 underlap 时视口顶边贴屏幕顶，首项靠这份顶边距让开（其余平台恒 0）。
            .padding(top = LocalTopBarClearance.current, bottom = LocalBottomBarClearance.current),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 首项：当前外观总览（明亮纸面 + 当前色卡几何纸片 + 主题模式/配色摘要）。
        AppearanceEntryCard(
            paletteId = state.preferences.paletteId,
            paletteVariant = state.preferences.paletteVariant,
            dynamicColorEnabled = state.preferences.dynamicColor,
            wallpaperColorAvailable = platformSupportsDynamicColor(),
            theme = state.preferences.theme,
            pureBlack = state.preferences.pureBlack,
            onClick = onOpenAppearance,
        )
        if (state.saveFailed) {
            Feedback("设置保存失败，请重试。", true, model::dismissFeedback)
        }

        SettingsGroupLabel("账号与登录")
        SettingsGroup(
            listOf(
                SettingsRow("settings-account") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            "当前账号",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            accountName.ifBlank { "未登录" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                },
            ),
        )

        SettingsGroupLabel("课程体验")
        SettingsGroup(
            buildList {
                add(SettingsRow("settings-aggregate") { position ->
                    SettingsSwitchContent(
                        position = position,
                        title = "作业聚合",
                        detail = "聚合课程平台、CITEL、物理在线和手动作业",
                        checked = state.preferences.aggregateAssignments,
                        onCheckedChange = model::setAggregateAssignments,
                    )
                })
                add(SettingsRow("settings-course-color") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("课表着色", style = MaterialTheme.typography.titleSmall)
                        AppleSegmentedControl(
                            options = listOf("按课程类别", "按课程名"),
                            selectedIndex = if (state.preferences.colorByCourse) 1 else 0,
                            onSelect = { model.setColorByCourse(it == 1) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                })
                add(SettingsRow("settings-schedule-saturday") { position ->
                    SettingsSwitchContent(
                        position = position,
                        title = "显示周六",
                        detail = "只影响周课表，导出仍保留周六课程",
                        checked = state.preferences.showScheduleSaturday,
                        onCheckedChange = model::setShowScheduleSaturday,
                    )
                })
                add(SettingsRow("settings-schedule-sunday") { position ->
                    SettingsSwitchContent(
                        position = position,
                        title = "显示周日",
                        detail = "只影响周课表，导出仍保留周日课程",
                        checked = state.preferences.showScheduleSunday,
                        onCheckedChange = model::setShowScheduleSunday,
                    )
                })
                add(SettingsRow("settings-staggered") { position ->
                    SettingsSwitchContent(
                        position = position,
                        title = "错峰上课时间",
                        detail = "第二节在逸夫教学楼（YF）、思源西楼（SX）上课时，按 10:30–12:20 显示",
                        checked = state.preferences.staggeredSecondSlot,
                        onCheckedChange = model::setStaggeredSecondSlot,
                    )
                })
                val featureRows = buildFeatureSwitchRows(
                    phyVlabEnabled = state.preferences.isPhyVlabEnabled,
                    physicsLabEnabled = state.preferences.isPhysicsLabEnabled,
                    citelEnabled = state.preferences.isCitelEnabled,
                    physicsLabConfigured = physicsLabConfigured,
                    citelConfigured = citelConfigured,
                    onPhyVlabEnabled = model::setPhyVlabEnabled,
                    onPhysicsLabEnabled = model::setPhysicsLabEnabled,
                    onCitelEnabled = model::setCitelEnabled,
                    onPhysicsLabSettings = onPhysicsLabSettings,
                    onCitelSettings = onCitelSettings,
                    physicsDemoEnabled = physicsDemoEnabled,
                    physicsDemoConfigured = physicsDemoConfigured,
                    onPhysicsDemoEnabled = onPhysicsDemoEnabled,
                    onPhysicsDemoSettings = onPhysicsDemoSettings,
                    phyVlabConfigured = phyVlabConfigured,
                    onPhyVlabSettings = onPhyVlabSettings,
                    agentPluginTitle = null,
                    agentPluginEnabled = false,
                    onAgentPluginEnabled = onAgentPluginEnabled,
                )
                // 前两行已固定，功能开关依次接在后面，整组共用一套连接形状。
                featureRows.forEach { row -> add(SettingsRow(row.key) { position -> row.content(position) }) }
            },
        )

        SettingsGroupLabel("公开数据与小花")
        publicDataCard?.invoke()
        SettingsGroup(
            listOf(
                SettingsRow("settings-flower-quotes") {
                    FlowerQuotesRowContent(
                        enabled = state.preferences.flowerQuotesEnabled,
                        configured = flowerAiConfigured,
                        onEnabled = model::setFlowerQuotesEnabled,
                        onSettings = onOpenFlowerQuotesSettings,
                    )
                },
            ),
        )

        SettingsGroupLabel("导航与本机行为")
        val navigation = navigationLayout(platform, expanded)
        SettingsGroup(
            buildList {
                add(SettingsRow("settings-pin-settings-nav") { position ->
                    SettingsSwitchContent(
                        position = position,
                        title = "设置常驻导航栏",
                        detail = when (navigation) {
                            NavigationLayout.IOS, NavigationLayout.MACOS -> "开启后「设置」固定显示在侧栏与底栏末尾（最多保留前 2 个自选功能）；关闭后可在「应用」中打开或最多自选 3 个功能"
                            NavigationLayout.ANDROID -> "开启后「设置」固定在导航栏末尾，最多自选 3 项。关闭后最多自选 4 项，可从「应用」打开设置。"
                            else -> "开启后「设置」固定在导航栏末尾，关闭后可从「应用」打开。侧栏不限数量，底栏最多显示 6 项。"
                        },
                        checked = state.preferences.pinSettingsInNavigation,
                        onCheckedChange = model::setPinSettingsInNavigation,
                    )
                })
                add(SettingsRow("settings-bottom-nav", onClick = onOpenNavigationSettings) {
                    SettingsActionContent(title = "侧栏与底栏")
                })
                // 电脑端的开机启动、静默启动与托盘：属于本机行为，不放在插件页里。
                LocalAppStartupHost.current?.let { host ->
                    add(SettingsRow("settings-startup") {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StartupSection(host, LocalRemoteAgentController.current)
                        }
                    })
                }
            },
        )

        SettingsGroupLabel("更新与关于")
        SettingsGroup(
            buildList {
                agentPluginTitle(platform)?.let { title ->
                    add(SettingsRow("settings-agent-plugin") { position ->
                        SettingsSwitchContent(
                            position = position,
                            title = "启用 $title",
                            detail = null,
                            checked = state.preferences.isAgentPluginEnabled,
                            onCheckedChange = onAgentPluginEnabled,
                        )
                    })
                }
                add(SettingsRow("settings-update-source") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("更新源", style = MaterialTheme.typography.titleSmall)
                        UpdateSourceSelector(
                            selected = state.preferences.updateSource,
                            enabled = state.updateCheck !is UpdateCheckState.Checking,
                            onSelect = model::setUpdateSource,
                        )
                        Text(
                            updateSourceDescription(state.preferences.updateSource),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                })
                add(SettingsRow("settings-check-update", onClick = {
                    scope.launch { model.checkForUpdate() }
                }) {
                    SettingsActionContent(
                        title = if (state.updateCheck is UpdateCheckState.Checking) "正在检查更新…" else "检查更新",
                        detail = "当前 v${LocalVersionLabel.current} · ${state.preferences.updateSource.label}",
                        showChevron = false,
                    )
                })
                add(SettingsRow("settings-changelog", onClick = onOpenChangelog) {
                    SettingsActionContent(title = "更新日志", detail = "按版本查看改动说明")
                })
                add(SettingsRow("settings-version") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("版本与项目", style = MaterialTheme.typography.titleSmall)
                        VersionInfoRow("系统版本", platform.displayName)
                        VersionInfoRow("App 版本", LocalVersionLabel.current)
                        VersionInfoRow("构建号", AppUpdateChecker.CURRENT_BUILD.toString())
                        VersionInfoRow("打包标识", team.bjtuss.bjtuselfservice.shared.update.PACKAGE_BUILD_ID)
                    }
                })
                add(SettingsRow("settings-repos") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("项目仓库", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RepositoryLinkButton(RepositoryBrandIcons.GitHub, "GitHub 仓库") {
                                uriHandler.openUri("https://github.com/${AppUpdateChecker.REPO}")
                            }
                            RepositoryLinkButton(RepositoryBrandIcons.Gitee, "Gitee 镜像") {
                                uriHandler.openUri("https://gitee.com/${AppUpdateChecker.GITEE_REPO}")
                            }
                        }
                        Text("相关仓库", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RepositoryLinkButton(RepositoryBrandIcons.GitHub, "NEO（原版）") {
                                uriHandler.openUri("https://github.com/HFDLYS/BJTUselfService")
                            }
                            RepositoryLinkButton(RepositoryBrandIcons.GitHub, "AIO（跨平台）") {
                                uriHandler.openUri("https://github.com/optsimauth/BJTUselfServiceAIO")
                            }
                        }
                    }
                })
            },
        )

        SettingsGroupLabel("本地数据与会话")
        SettingsGroup(
            buildList {
                if (model.storageMaintenanceAvailable) {
                    add(SettingsRow("settings-storage-usage", onClick = onOpenStorageUsage) {
                        SettingsActionContent(
                            title = "空间占用",
                            detail = "查看应用本体、数据与缓存的实际占用，并按分类清理。",
                        )
                    })
                }
                add(SettingsRow("settings-clear-cache", onClick = { confirmClear = true }) {
                    SettingsActionContent(
                        title = "清除离线缓存",
                        detail = "删除当前账号的成绩、课表、考试和作业离线副本；不会退出账号。",
                        showChevron = false,
                    )
                })
                // macOS/Windows 删除应用本体不会清 Application Support/注册表/Keychain，
                // 提供卸载前的应用内全量清理入口；移动端系统卸载本身即彻底清除。
                if (platform.family == PlatformFamily.MacOS) {
                    add(SettingsRow("settings-wipe", onClick = { confirmWipe = true }) {
                        SettingsActionContent(
                            title = "清除全部本地数据",
                            detail = "所有账号的离线缓存、应用设置与安全存储里的登录信息都会被删除。",
                            destructive = true,
                            showChevron = false,
                        )
                    })
                    add(SettingsRow("settings-uninstall", onClick = { confirmUninstall = true }) {
                        SettingsActionContent(
                            title = "卸载前清理（含移除 AI 助手）",
                            destructive = true,
                            showChevron = false,
                        )
                    })
                }
                add(SettingsRow("settings-logout", onClick = onLogout) {
                    SettingsActionContent(
                        title = "退出并清除登录信息",
                        destructive = true,
                        showChevron = false,
                    )
                })
            },
        )

        // 动作进度与结果就地反馈，不塞进分组卡里。
        when (state.cacheAction) {
            OfflineCacheActionState.Clearing -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            OfflineCacheActionState.Cleared ->
                Feedback("离线缓存已清除；账号仍保留。", false, model::dismissFeedback)
            OfflineCacheActionState.Failed ->
                Feedback("离线缓存清除失败，请稍后重试。", true, model::dismissFeedback)
            OfflineCacheActionState.Idle -> Unit
        }
        when (state.dataWipeAction) {
            OfflineCacheActionState.Clearing -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            OfflineCacheActionState.Cleared ->
                Feedback("本地数据已全部清除；下次启动需重新登录。", false, model::dismissFeedback)
            OfflineCacheActionState.Failed ->
                Feedback("本地数据清除失败，请重试或参考卸载清理指引。", true, model::dismissFeedback)
            OfflineCacheActionState.Idle -> Unit
        }
        // 仅桌面宽屏布局提示窗口行为；手机设置页不提 macOS。
        if (expanded && platform.family == PlatformFamily.MacOS) {
            Text(
                "关闭窗口只关闭窗口，不退出账号、不清除会话。",
                Modifier.padding(start = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** GitHub `published_at` 是 ISO-8601（如 2026-08-09T13:24:35Z），弹窗里只展示日期；格式不符时回退原文。 */
private fun formatPublishedAt(iso: String): String =
    if (iso.length >= 10 && iso[4] == '-' && iso[7] == '-') iso.substring(0, 10) else iso

sealed interface AppUpdateDownloadUi {
    data class Available(
        val onQuickFix: (() -> Unit)? = null,
        val withdrawalTag: String? = null,
        val installerReady: Boolean = false,
        val onStart: () -> Unit,
    ) : AppUpdateDownloadUi {
        fun quickFixLabel(displayedTag: String): String = when (withdrawalTag) {
            null -> "快速修复 · 下次启动生效"
            displayedTag -> "撤回修复 · 下次启动恢复"
            else -> "撤回 $withdrawalTag 修复 · 下次启动恢复"
        }
    }

    data class Downloading(
        val source: UpdateSource,
        val fraction: Float?,
        val switchedSource: Boolean = false,
        val onCancel: () -> Unit,
    ) : AppUpdateDownloadUi

    data class Failed(
        val detail: String,
        val onRetry: () -> Unit,
        val onClose: () -> Unit,
        val fullInstallerFallback: Boolean = false,
    ) : AppUpdateDownloadUi

    data class Complete(
        val source: UpdateSource,
        val onInstall: (() -> Unit)? = null,
        val detail: String = "安装包已下载",
        val confirmLabel: String = "安装更新",
        val onClose: () -> Unit,
    ) : AppUpdateDownloadUi
}

internal fun appUpdateCompleteConfirmLabel(complete: AppUpdateDownloadUi.Complete): String? =
    complete.onInstall?.let { complete.confirmLabel }

data class AppUpdateDownloadPrompt(val release: AppUpdateChecker.Release, val ui: AppUpdateDownloadUi)

fun interface AppUpdateDownloadHost {
    @Composable
    fun promptFor(release: AppUpdateChecker.Release?): AppUpdateDownloadPrompt?
}

val LocalAppUpdateDownloadHost = staticCompositionLocalOf<AppUpdateDownloadHost?> { null }
val LocalVersionLabel = staticCompositionLocalOf { AppUpdateChecker.CURRENT_VERSION }

// 旧名称保留为类型别名；Kotlin 类型别名不能展开嵌套类型，使用 AndroidUpdateDownloadUi.Available
// 等嵌套构造函数的旧调用点需改用 AppUpdateDownloadUi.*，仅作类型标注的调用点无需改动。
typealias AndroidUpdateDownloadUi = AppUpdateDownloadUi
typealias AndroidUpdateDownloadPrompt = AppUpdateDownloadPrompt
typealias AndroidUpdateDownloadHost = AppUpdateDownloadHost
val LocalAndroidUpdateDownloadHost = LocalAppUpdateDownloadHost

/**
 * 更新检测结果弹窗。应用壳（AuthenticatedAppShell）在 SettingsWorkspace 外层渲染它，
 * 因此自动/手动检查出的新版本提示不依赖用户停留在设置页。
 * 新版本 → 下载当前平台安装包直链；历史发行版没有附件时回到发布页；已最新/失败 → 轻量提示；Idle/Checking 不渲染。
 */
@Composable
fun AppUpdateResultDialog(
    check: UpdateCheckState,
    onDismiss: () -> Unit,
    onPostpone: () -> Unit = onDismiss,
    androidDownload: AppUpdateDownloadUi? = null,
) {
    val uriHandler = LocalUriHandler.current
    val releaseNotesScrollState = rememberScrollState()
    val done = check as? UpdateCheckState.Done
    // Silent checks suppress an already active tag. An explicit check still offers the APK.
    val sameVersionApk = done != null && !done.hasUpdate &&
        done.release.tagName == AppUpdateChecker.runningAndroidPatch?.tag &&
        AppUpdateChecker.installerDownloadUrl(done.release, currentPlatform()) != null
    val releaseToOffer = done?.takeIf { it.hasUpdate || sameVersionApk }?.release
    val prompt = LocalAppUpdateDownloadHost.current?.promptFor(releaseToOffer)
    val download = androidDownload ?: prompt?.ui
    when (val shown = prompt?.let { UpdateCheckState.Done(it.release, hasUpdate = true) } ?: check) {
        is UpdateCheckState.Done -> {
            if (shown.hasUpdate) {
                val platform = currentPlatform()
                val installerUrl = AppUpdateChecker.installerDownloadUrl(shown.release, platform)
                val failed = download as? AppUpdateDownloadUi.Failed
                val available = download as? AppUpdateDownloadUi.Available
                val quickFix = available?.onQuickFix
                val offerFullInstaller = quickFix != null || failed?.fullInstallerFallback == true || (sameVersionApk && available != null)
                val complete = download as? AppUpdateDownloadUi.Complete
                val startDownload = failed?.onRetry ?: (download as? AppUpdateDownloadUi.Available)?.onStart
                val downloading = download as? AppUpdateDownloadUi.Downloading
                AppleSheetOrAlert(
                    onDismissRequest = downloading?.onCancel ?: {
                        failed?.onClose?.invoke()
                        if (complete == null) onPostpone() else {
                            complete.onClose()
                            onDismiss()
                        }
                    },
                    title = when {
                        downloading != null -> "正在下载更新"
                        complete != null -> "下载完成"
                        sameVersionApk -> "已是最新版本"
                        else -> "发现新版本"
                    },
                    confirmLabel = when {
                        downloading != null || offerFullInstaller -> null
                        complete != null -> appUpdateCompleteConfirmLabel(complete)
                        installerUrl != null -> "下载安装包"
                        else -> "前往发布页"
                    },
                    onConfirm = complete?.onInstall ?: {
                        failed?.onClose?.invoke()
                        onDismiss()
                        uriHandler.openUri(installerUrl ?: shown.release.htmlUrl)
                    },
                    dismissLabel = when {
                        downloading != null -> "取消下载"
                        complete != null -> "关闭"
                        sameVersionApk -> "关闭"
                        else -> "暂不更新"
                    },
                    // The non-iOS fallback still renders dismissLabel. Avoid a second auto-generated
                    // "关闭" action wired to the browser download callback when confirmLabel is null.
                    showDismissButton = downloading == null && complete == null && !offerFullInstaller,
                    dismissible = downloading == null,
                    needsFullHeight = true,
                    scrollableBody = true,
                ) {
                    if (downloading != null) {
                        AppUpdateDownloadProgress(shown.release.tagName, downloading)
                    } else if (complete != null) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(shown.release.tagName, style = MaterialTheme.typography.titleMedium)
                            Text("下载来源：${complete.source.label}", style = MaterialTheme.typography.bodyMedium)
                            Text(complete.detail, style = MaterialTheme.typography.bodyMedium)
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(when {
                                    platform.family == PlatformFamily.IOS -> Modifier.weight(1f)
                                    startDownload != null -> Modifier.weight(1f, fill = false).heightIn(max = 560.dp)
                                    else -> Modifier.heightIn(max = 560.dp)
                                })
                                .verticalScroll(releaseNotesScrollState)
                                .desktopTouchScroll(releaseNotesScrollState)
                                .padding(horizontal = 20.dp, vertical = 16.dp)
                                // iOS 全高 sheet 的底部安全区放在滚动内容末尾，视口仍到底边。
                                .padding(bottom = LocalBottomBarClearance.current),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(shown.release.tagName, style = MaterialTheme.typography.titleMedium)
                            Text("下载来源：${shown.release.source.label}", style = MaterialTheme.typography.bodyMedium)
                            shown.release.publishedAt?.let { publishedAt ->
                                Text(
                                    "发布时间：${formatPublishedAt(publishedAt)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            shown.release.body?.takeIf { it.isNotBlank() }?.let { body ->
                                ReleaseNotesBody(body)
                            }
                        }
                        if (failed != null) {
                            Text(
                                failed.detail,
                                modifier = Modifier.padding(horizontal = 20.dp),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (startDownload != null) {
                            if (available != null && quickFix != null) {
                                TextButton(onClick = quickFix, modifier = Modifier.fillMaxWidth()) {
                                    Text(available.quickFixLabel(shown.release.tagName))
                                }
                            }
                            if (quickFix == null || installerUrl != null) {
                                Button(
                                    onClick = startDownload,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                                ) {
                                    Text(
                                        when {
                                            available?.installerReady == true -> "安装已下载的完整安装包"
                                            offerFullInstaller -> "下载完整安装包"
                                            failed != null -> "重试"
                                            else -> "开始更新"
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                AppleAlert(
                    title = "已是最新版本",
                    message = "当前 v${LocalVersionLabel.current} 无需更新。${shown.release.source.label} 当前可用版本为 ${shown.release.tagName}。",
                    actions = listOf(AppleAlertAction("好", onClick = onDismiss)),
                    onDismissRequest = onDismiss,
                )
            }
        }
        UpdateCheckState.Failed -> {
            AppleAlert(
                title = "检查更新失败",
                message = "无法获取所选更新源的完整发行版，请检查网络、稍后重试或切换更新源。",
                actions = listOf(AppleAlertAction("好", onClick = onDismiss)),
                onDismissRequest = onDismiss,
            )
        }
        UpdateCheckState.Idle, UpdateCheckState.Checking -> Unit
    }
}

@Composable
private fun AppUpdateDownloadProgress(tagName: String, download: AppUpdateDownloadUi.Downloading) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(tagName, style = MaterialTheme.typography.titleMedium)
        Text("下载来源：${download.source.label}", style = MaterialTheme.typography.bodyMedium)
        if (download.switchedSource) {
            Text("原下载源不可用，已切换下载源。", style = MaterialTheme.typography.bodyMedium)
        }
        val fraction = download.fraction
        if (fraction == null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            Text(
                "${(fraction * 100).roundToInt()}%",
                modifier = Modifier.align(Alignment.End),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun AutoSizeDialogTitle(text: String) {
    val baseStyle = MaterialTheme.typography.headlineSmall
    val startSize = baseStyle.fontSize.takeIf { it != TextUnit.Unspecified } ?: 22.sp
    val minSize = 14.sp
    var fontSize by remember(text, startSize) { mutableStateOf(startSize) }
    Text(
        text = text,
        style = baseStyle.copy(fontSize = fontSize),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        onTextLayout = { result ->
            if (result.hasVisualOverflow && fontSize > minSize) {
                val next = (fontSize.value - 1f).coerceAtLeast(minSize.value).sp
                if (next != fontSize) fontSize = next
            }
        },
    )
}

@Composable
internal fun ReleaseNotesBody(markdown: String) {
    val blocks = remember(markdown) { parseReleaseNotes(markdown) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is ReleaseNoteBlock.Heading -> InlineMarkdownText(
                    text = block.text,
                    style = when {
                        block.level <= 2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    },
                    fontWeight = FontWeight.SemiBold,
                )
                is ReleaseNoteBlock.Paragraph -> InlineMarkdownText(
                    text = block.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                is ReleaseNoteBlock.ListItems -> Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    block.items.forEach { item ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("•", style = MaterialTheme.typography.bodySmall)
                            InlineMarkdownText(
                                text = item,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                is ReleaseNoteBlock.Table -> ReleaseNotesTable(block)
            }
        }
    }
}

@Composable
private fun ReleaseNotesTable(table: ReleaseNoteBlock.Table) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        table.rows.forEach { row ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.nestedSurface,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (table.headers.size == 2 && row.size == 2) {
                        InlineMarkdownText(
                            text = row[0],
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        InlineMarkdownText(
                            text = row[1],
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        table.headers.zip(row).forEach { (header, cell) ->
                            InlineMarkdownText(
                                text = "$header：$cell",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineMarkdownText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
) {
    Text(
        text = remember(text) { annotatedInlineMarkdown(text) },
        modifier = modifier,
        style = style.merge(fontWeight = fontWeight),
        color = color,
    )
}

@Composable
private fun SettingCard(title: String, value: String) {
    ElevatedCard(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.contentCard)) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Feedback(message: String, isError: Boolean, onDismiss: () -> Unit) {
    Surface(
        color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                message,
                color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    }
}

@Composable
private fun VersionInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

private fun updateSourceDescription(source: UpdateSource): String = when (source) {
    UpdateSource.AUTO -> "优先连接 GitHub，连接失败时改用 Gitee 镜像。更新检测包含紧急修复等预发行版。"
    UpdateSource.GITHUB -> "只从 GitHub 检查更新，最先拿到新版本，包含紧急修复等预发行版。"
    UpdateSource.GITEE -> "只从 Gitee 镜像检查更新，国内网络更稳定；只提供同步完成的版本，可能稍晚。"
}

/** 更新源三段选择：Gitee / 自动 / GitHub，复用连接式选择行（按压轻退让、减少动效瞬切）。 */
@Composable
private fun UpdateSourceSelector(
    selected: UpdateSource,
    enabled: Boolean,
    onSelect: (UpdateSource) -> Unit,
) {
    ConnectedChoiceRow(
        options = listOf(UpdateSource.GITEE, UpdateSource.AUTO, UpdateSource.GITHUB),
        selected = selected,
        label = { it.label },
        onSelect = onSelect,
        enabled = enabled,
    )
}

@Composable
private fun RepositoryLinkButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

/** 版本与项目：系统/App 版本、构建号、更新源与仓库链接。 */
@Composable
internal fun VersionAndProjectCard(
    systemVersion: String,
    updateSource: UpdateSource,
    checking: Boolean,
    onUpdateSource: (UpdateSource) -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenUri: (String) -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.contentCard)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("版本与项目", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            VersionAndProjectContent(
                systemVersion = systemVersion,
                updateSource = updateSource,
                checking = checking,
                onUpdateSource = onUpdateSource,
                onCheckUpdate = onCheckUpdate,
                onOpenUri = onOpenUri,
            )
        }
    }
}

/** 复用于设置页卡片与登录页「版本与项目」弹层的内容部分（不含外层卡片与重复标题）。 */
@Composable
internal fun VersionAndProjectContent(
    systemVersion: String,
    updateSource: UpdateSource,
    checking: Boolean,
    onUpdateSource: (UpdateSource) -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenUri: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column {
            VersionInfoRow("系统版本", systemVersion)
            VersionInfoRow("App 版本", LocalVersionLabel.current)
            VersionInfoRow("构建号", AppUpdateChecker.CURRENT_BUILD.toString())
            VersionInfoRow(
                "打包标识",
                team.bjtuss.bjtuselfservice.shared.update.PACKAGE_BUILD_ID,
            )
        }
        Text("更新源", style = MaterialTheme.typography.titleSmall)
        UpdateSourceSelector(
            selected = updateSource,
            enabled = !checking,
            onSelect = onUpdateSource,
        )
        Text(
            updateSourceDescription(updateSource),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = onCheckUpdate,
            enabled = !checking,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (checking) "正在检查更新…" else "检查更新")
        }
        Text("项目仓库", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
        RepositoryLinkButton(RepositoryBrandIcons.GitHub, "GitHub 仓库") {
            onOpenUri("https://github.com/${AppUpdateChecker.REPO}")
        }
        RepositoryLinkButton(RepositoryBrandIcons.Gitee, "Gitee 仓库") {
            onOpenUri("https://gitee.com/${AppUpdateChecker.GITEE_REPO}")
        }
        Text("相关仓库", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
        RepositoryLinkButton(RepositoryBrandIcons.GitHub, "交大自由行 NEO（原版）") {
            onOpenUri("https://github.com/HFDLYS/BJTUselfService")
        }
        RepositoryLinkButton(RepositoryBrandIcons.GitHub, "交大自由行 AIO（跨平台）") {
            onOpenUri("https://github.com/optsimauth/BJTUselfServiceAIO")
        }
    }
}
