package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.credentialFieldKeyboardAvoidance
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AppleSegmentedControl
import team.bjtuss.bjtuselfservice.shared.feature.home.FLOWER_AI_SYSTEM_PROMPT
import team.bjtuss.bjtuselfservice.shared.feature.home.FlowerAiProvider
import team.bjtuss.bjtuselfservice.shared.feature.home.FlowerGenerationResult
import team.bjtuss.bjtuselfservice.shared.feature.home.FlowerModelsResult
import team.bjtuss.bjtuselfservice.shared.feature.home.FlowerQuoteRepository
import team.bjtuss.bjtuselfservice.shared.feature.home.FlowerQuoteState
import team.bjtuss.bjtuselfservice.shared.feature.home.FlowerRemotePullResult
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeIdleBucket
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeIdleQuotePools
import team.bjtuss.bjtuselfservice.shared.feature.home.flowerQuoteSourceLabel
import team.bjtuss.bjtuselfservice.shared.feature.home.formatFlowerUpdatedAt
import team.bjtuss.bjtuselfservice.shared.feature.home.openAiBaseUrlOrigin
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollColumn
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface

/**
 * 小花台词配置：顶部在「官方语料库」与「自定义 AI 生成」之间分段切换。
 *
 * API Key 只写入各平台系统安全存储；本页的状态与错误信息都不包含 Key 本身。
 */
@Composable
internal fun FlowerQuotesSettingsScreen(
    model: SettingsScreenModel,
    quotes: FlowerQuoteRepository,
    modifier: Modifier = Modifier,
) {
    val state by model.state.collectAsState()
    val quoteState by quotes.state.collectAsState()
    val preferences = state.preferences
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(0) }
    var provider by remember(preferences.flowerAiProvider) {
        mutableStateOf(FlowerAiProvider.fromSetting(preferences.flowerAiProvider))
    }
    var baseUrl by remember(preferences.flowerAiBaseUrl) {
        mutableStateOf(preferences.flowerAiBaseUrl.ifBlank { provider.defaultBaseUrl })
    }
    var modelId by remember(preferences.flowerAiModel) {
        mutableStateOf(preferences.flowerAiModel.ifBlank { provider.defaultModel })
    }
    var userPrompt by remember(preferences.flowerAiUserPrompt) {
        mutableStateOf(preferences.flowerAiUserPrompt)
    }
    var apiKeyInput by remember { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var showPresetPrompt by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var modelQuery by remember { mutableStateOf("") }
    var loadingModels by remember { mutableStateOf(false) }
    var generating by remember { mutableStateOf(false) }
    var remotePulling by remember { mutableStateOf(false) }
    var customMessage by remember { mutableStateOf<String?>(null) }
    var customMessageError by remember { mutableStateOf(false) }
    var officialMessage by remember { mutableStateOf<String?>(null) }
    var officialMessageError by remember { mutableStateOf(false) }
    var selectedOfficialBucket by remember { mutableStateOf(HomeIdleBucket.URGENT_DDL) }
    var selectedCustomBucket by remember { mutableStateOf(HomeIdleBucket.URGENT_DDL) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmClearKey by remember { mutableStateOf(false) }
    var confirmClearRemote by remember { mutableStateOf(false) }

    LaunchedEffect(quotes) { quotes.initialize() }

    fun showCustomMessage(text: String, error: Boolean = false) {
        customMessage = text
        customMessageError = error
    }

    fun showOfficialMessage(text: String, error: Boolean = false) {
        officialMessage = text
        officialMessageError = error
    }

    val effectiveBaseUrl = baseUrl.trim().ifBlank { provider.defaultBaseUrl }
    val keyNeedsRebind = quoteState.hasApiKey && !quoteState.hasApiKeyFor(effectiveBaseUrl)
    val keyMissingOrigin = quoteState.hasApiKey && quoteState.savedApiKeyOrigin.isBlank()

    suspend fun commitConfig(): Boolean {
        val targetBaseUrl = baseUrl.trim().ifBlank { provider.defaultBaseUrl }
        val requiresNewKey = quoteState.hasApiKey && !quoteState.hasApiKeyFor(targetBaseUrl)
        if (requiresNewKey && apiKeyInput.isBlank()) {
            showCustomMessage(
                if (quoteState.savedApiKeyOrigin.isBlank()) {
                    "旧版已保存的 API Key 缺少服务商绑定，请重新输入当前服务商的 API Key。"
                } else {
                    "服务商地址已变更，不能复用旧服务商的 API Key；请重新输入新服务商的 API Key。"
                },
                error = true,
            )
            return false
        }
        // 先写安全存储再写偏好配置，避免 Key 写入失败留下「新地址 + 旧 Key」的撕裂状态。
        val hadPendingKey = apiKeyInput.isNotBlank()
        if (hadPendingKey) {
            if (!quotes.saveApiKey(apiKeyInput, targetBaseUrl)) {
                showCustomMessage("API Key 保存失败，请检查 Base URL 与系统安全存储后重试。", error = true)
                return false
            }
        }
        model.updateFlowerAiConfig(
            provider = provider.name,
            baseUrl = targetBaseUrl,
            model = modelId.trim(),
            userPrompt = userPrompt.trim(),
        )
        if (model.state.value.saveFailed) {
            showCustomMessage("配置保存失败，请重试。", error = true)
            return false
        }
        if (hadPendingKey) {
            apiKeyInput = ""
        }
        return true
    }

    suspend fun runGeneration() {
        if (!model.state.value.preferences.flowerAiEnabled) {
            showCustomMessage("请先开启「启用自定义 AI 词库」。", error = true)
            return
        }
        if (!commitConfig()) return
        val savedBaseUrl = model.state.value.preferences.flowerAiBaseUrl
            .ifBlank { FlowerAiProvider.fromSetting(model.state.value.preferences.flowerAiProvider).defaultBaseUrl }
        if (!quotes.state.value.hasApiKeyFor(savedBaseUrl) && apiKeyInput.isBlank()) {
            showCustomMessage("请先填写并保存当前服务商的 API Key。", error = true)
            return
        }
        generating = true
        showCustomMessage("正在生成并校验专属词库…")
        when (val result = quotes.generate(model.state.value.preferences, manual = true)) {
            is FlowerGenerationResult.Success -> {
                showCustomMessage(
                    "专属词库已更新：${formatFlowerUpdatedAt(result.updatedAt, TimeZone.currentSystemDefault())}。",
                )
            }
            is FlowerGenerationResult.Failure -> showCustomMessage(result.message, error = true)
        }
        generating = false
    }

    fun applyProvider(next: FlowerAiProvider) {
        val previousDefaultModel = provider.defaultModel
        val oldEffective = baseUrl.trim().ifBlank { provider.defaultBaseUrl }
        if (shouldClearPendingApiKey(oldEffective, next.defaultBaseUrl)) {
            apiKeyInput = ""
        }
        provider = next
        baseUrl = next.defaultBaseUrl
        if (modelId.isBlank() || modelId == previousDefaultModel) modelId = next.defaultModel
        models = emptyList()
        modelQuery = ""
    }

    val savedBaseUrlForActive = preferences.flowerAiBaseUrl
        .ifBlank { FlowerAiProvider.fromSetting(preferences.flowerAiProvider).defaultBaseUrl }
    val activeCustom = preferences.flowerQuotesEnabled && preferences.flowerAiEnabled &&
        quoteState.hasApiKeyFor(savedBaseUrlForActive) && quoteState.custom.isNotEmpty()
    val activeOfficial = preferences.flowerQuotesEnabled && !activeCustom && quoteState.remote.isNotEmpty()
    val activeSourceLabel = when {
        !preferences.flowerQuotesEnabled -> "小花台词已关闭"
        activeCustom -> "自定义 AI 专属词库"
        quoteState.remote.isNotEmpty() -> flowerQuoteSourceLabel(quoteState.remoteSource)
        else -> "App 内置词库"
    }

    if (confirmReset) {
        AppleAlert(
            title = "清空专属缓存？",
            message = "将删除已生成的自定义词库；启用开关保持现状，首页会先回到官方或 App 内置词库，下次刷新会重新生成。API Key 仍保留在系统安全存储中。",
            actions = listOf(
                AppleAlertAction("取消", AppleAlertRole.Cancel) { confirmReset = false },
                AppleAlertAction("清空缓存", AppleAlertRole.Destructive) {
                    confirmReset = false
                    scope.launch {
                        quotes.clearCustomCache()
                        showCustomMessage("已清空专属词库缓存。")
                    }
                },
            ),
            onDismissRequest = { confirmReset = false },
        )
    }

    if (confirmClearKey) {
        AppleAlert(
            title = "清除已保存的 API Key？",
            message = "删除密钥后将停用自定义 AI，改用官方或 App 内置词库。已生成的自定义缓存会保留，可稍后重新填写密钥。",
            actions = listOf(
                AppleAlertAction("取消", AppleAlertRole.Cancel) { confirmClearKey = false },
                AppleAlertAction("清除 Key", AppleAlertRole.Destructive) {
                    confirmClearKey = false
                    scope.launch {
                        if (quotes.clearApiKey()) {
                            model.setFlowerAiEnabled(false)
                            showCustomMessage("已清除 API Key，并切回官方语料库。")
                        } else {
                            showCustomMessage("清除 API Key 失败，请稍后重试。", error = true)
                        }
                    }
                },
            ),
            onDismissRequest = { confirmClearKey = false },
        )
    }

    if (confirmClearRemote) {
        AppleAlert(
            title = "清除官方语料缓存？",
            message = "清除后无自定义 AI 词库时将改用 App 内置词库；重新拉取即可恢复。自定义 AI 缓存不受影响。",
            actions = listOf(
                AppleAlertAction("取消", AppleAlertRole.Cancel) { confirmClearRemote = false },
                AppleAlertAction("清除缓存", AppleAlertRole.Destructive) {
                    confirmClearRemote = false
                    scope.launch {
                        quotes.clearRemoteCache()
                        if (activeCustom) {
                            showOfficialMessage("已清除官方语料缓存（当前仍在使用自定义 AI 词库）。")
                        } else {
                            showOfficialMessage("已清除官方语料缓存，当前使用 App 内置词库。")
                        }
                    }
                },
            ),
            onDismissRequest = { confirmClearRemote = false },
        )
    }
    val builtinPools = remember { HomeIdleQuotePools.all() }

    val scroll = rememberScrollState()
    TopScrollColumn(
        state = scroll,
        modifier = modifier.fillMaxSize().desktopTouchScroll(scroll),
        contentModifier = Modifier.padding(horizontal = 16.dp)
            .padding(top = 16.dp + LocalTopBarClearance.current, bottom = 16.dp + LocalBottomBarClearance.current),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlowerSection("语料来源") {
            AppleSegmentedControl(
                options = listOf("官方语料库", "自定义 AI 生成"),
                selectedIndex = tab,
                onSelect = { tab = it },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("首页当前生效", style = MaterialTheme.typography.titleSmall)
                    Text(
                        activeSourceLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (activeCustom) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (activeCustom || activeOfficial) {
                    SourceBadge("生效中")
                }
            }
            Text(
                "浏览另一侧配置不会切换当前生效来源；只有开启自定义 AI 并生成成功，或在左栏切回官方语料库时才会改变。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (tab == 0) {
            OfficialPanel(
                active = activeOfficial,
                activeCustom = activeCustom,
                hasRemoteUrls = quotes.hasRemoteUrls,
                state = quoteState,
                builtinPools = builtinPools,
                selectedBucket = selectedOfficialBucket,
                onSelectBucket = { selectedOfficialBucket = it },
                pulling = remotePulling,
                message = officialMessage,
                messageError = officialMessageError,
                onDismissMessage = { officialMessage = null },
                onPull = {
                    scope.launch {
                        remotePulling = true
                        showOfficialMessage("正在拉取最新语料…")
                        when (val result = quotes.pullLatestRemote()) {
                            is FlowerRemotePullResult.Updated -> {
                                val time = formatFlowerUpdatedAt(result.updatedAt, TimeZone.currentSystemDefault())
                                showOfficialMessage("已更新至最新语料（$time）。")
                            }
                            FlowerRemotePullResult.UpToDate -> showOfficialMessage("当前已是最新版本。")
                            is FlowerRemotePullResult.Failure -> showOfficialMessage(result.message, error = true)
                        }
                        remotePulling = false
                    }
                },
                onClearCache = { confirmClearRemote = true },
                onBackToOfficial = {
                    model.setFlowerAiEnabled(false)
                    showOfficialMessage("已切回官方语料库。")
                },
            )
        } else {
            CustomPanel(
                preferences = preferences,
                quoteState = quoteState,
                active = activeCustom,
                selectedBucket = selectedCustomBucket,
                onSelectBucket = { selectedCustomBucket = it },
                onToggleEnabled = { enabled ->
                    model.setFlowerAiEnabled(enabled)
                    if (enabled && !quoteState.hasApiKey && apiKeyInput.isBlank()) {
                        showCustomMessage("已开启；请填写并保存 API Key 后生成专属词库。")
                    }
                },
                generating = generating,
                config = {
                    Text("服务商", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FlowerAiProvider.entries.forEach { option ->
                            FilterChip(
                                selected = provider == option,
                                onClick = { applyProvider(option) },
                                label = { Text(option.label) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { nextUrl ->
                            val oldEffective = baseUrl.trim().ifBlank { provider.defaultBaseUrl }
                            val nextEffective = nextUrl.trim().ifBlank { provider.defaultBaseUrl }
                            if (shouldClearPendingApiKey(oldEffective, nextEffective)) {
                                apiKeyInput = ""
                            }
                            baseUrl = nextUrl
                        },
                        label = { Text("Base URL") },
                        placeholder = { Text(provider.defaultBaseUrl.ifBlank { "https://…" }) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "会自动兼容末尾 /、/v1 与常见 OpenAI 路径，并拼出 /models、/chat/completions。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text("API Key") },
                        placeholder = {
                            Text(
                                when {
                                    keyMissingOrigin -> "旧版 Key 缺少服务商绑定，请重新输入"
                                    keyNeedsRebind -> "已切换服务商，请重新输入新 API Key"
                                    quoteState.hasApiKey -> "已保存，留空表示不修改"
                                    else -> "sk-…"
                                },
                            )
                        },
                        singleLine = true,
                        visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            PasswordVisibilityToggle(showApiKey) { showApiKey = !showApiKey }
                        },
                        modifier = Modifier.fillMaxWidth().credentialFieldKeyboardAvoidance(),
                    )
                    if (keyNeedsRebind && apiKeyInput.isBlank()) {
                        Text(
                            if (keyMissingOrigin) {
                                "旧版已保存的 API Key 缺少服务商绑定，请重新输入当前服务商的 API Key。"
                            } else {
                                "服务商地址已变化，不能复用旧服务商的 API Key；请重新输入新服务商的 API Key。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(
                        "API Key 只保存在本机系统安全存储（与账号密码同级），不会写入日志，也不会随同步上传。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (quoteState.hasApiKey) {
                        TextButton(onClick = { confirmClearKey = true }) {
                            Text("清除已保存的 API Key", color = MaterialTheme.colorScheme.error)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = modelId,
                            onValueChange = { modelId = it },
                            label = { Text("模型 ID") },
                            placeholder = { Text("也可以手动填写任意模型 ID") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    if (!commitConfig()) return@launch
                                    loadingModels = true
                                    showCustomMessage("正在拉取模型列表…")
                                    when (val result = quotes.fetchModels(model.state.value.preferences)) {
                                        is FlowerModelsResult.Success -> {
                                            models = result.models
                                            showCustomMessage("已拉取 ${result.models.size} 个模型，可搜索或点选。")
                                        }
                                        is FlowerModelsResult.Failure -> showCustomMessage(result.message, error = true)
                                    }
                                    loadingModels = false
                                }
                            },
                            enabled = !loadingModels && !generating,
                        ) { Text(if (loadingModels) "拉取中…" else "拉取模型列表") }
                    }
                    if (models.isNotEmpty()) {
                        OutlinedTextField(
                            value = modelQuery,
                            onValueChange = { modelQuery = it },
                            label = { Text("搜索模型") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val filtered = remember(models, modelQuery) {
                            if (modelQuery.isBlank()) models else models.filter {
                                it.contains(modelQuery, ignoreCase = true)
                            }
                        }
                        if (filtered.isEmpty()) {
                            Text(
                                "没有匹配的模型，可直接在上方手动填写。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                filtered.take(60).forEach { id ->
                                    FilterChip(
                                        selected = modelId == id,
                                        onClick = { modelId = id },
                                        label = { Text(id) },
                                    )
                                }
                            }
                            if (filtered.size > 60) {
                                Text(
                                    "仅展示前 60 个，继续输入可缩小范围。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = userPrompt,
                        onValueChange = { userPrompt = it },
                        label = { Text("补充风格偏好（选填）") },
                        placeholder = {
                            Text("例如：多来点周深或周杰伦的歌词梗、语气轻松吐槽不要太鸡汤、可以带一点物理/写代码梗")
                        },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "补充偏好会拼在内置预设提示词之后；预设中的 7 桶 JSON 结构、每桶 8–10 条和 18 字以内等硬约束不会被覆盖。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { showPresetPrompt = !showPresetPrompt }) {
                        Text(if (showPresetPrompt) "收起预设提示词" else "查看预设提示词")
                    }
                    if (showPresetPrompt) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.nestedSurface,
                        ) {
                            Text(
                                FLOWER_AI_SYSTEM_PROMPT,
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                if (commitConfig()) showCustomMessage("配置已保存；API Key 仅保存在本机系统安全存储。")
                            }
                        },
                        enabled = !generating && !loadingModels,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("保存配置") }
                },
                onGenerate = { scope.launch { runGeneration() } },
                onClearCache = { confirmReset = true },
                message = customMessage,
                messageError = customMessageError,
                onDismissMessage = { customMessage = null },
            )
        }

        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun OfficialPanel(
    active: Boolean,
    activeCustom: Boolean,
    hasRemoteUrls: Boolean,
    state: FlowerQuoteState,
    builtinPools: Map<HomeIdleBucket, List<String>>,
    selectedBucket: HomeIdleBucket,
    onSelectBucket: (HomeIdleBucket) -> Unit,
    pulling: Boolean,
    message: String?,
    messageError: Boolean,
    onDismissMessage: () -> Unit,
    onPull: () -> Unit,
    onClearCache: () -> Unit,
    onBackToOfficial: () -> Unit,
) {
    val zone = TimeZone.currentSystemDefault()
    FlowerSection("官方语料库", badge = if (active) "生效中" else null) {
        if (activeCustom) {
            OutlinedButton(
                onClick = onBackToOfficial,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("切回官方语料库") }
        }
        InfoRow(
            "当前生效来源",
            when {
                activeCustom -> "自定义 AI 专属词库"
                state.remote.isNotEmpty() -> flowerQuoteSourceLabel(state.remoteSource)
                else -> "App 内置词库"
            },
        )
        InfoRow("今日语境", state.remoteContextLabel.ifBlank { "尚未获取" })
        InfoRow(
            "参考语料",
            state.remoteCorpusUsed.takeIf { it.isNotEmpty() }?.joinToString("、") ?: "尚未获取",
        )
        InfoRow("远端发布时间", formatFlowerUpdatedAt(state.remoteUpdatedAt, zone))
        InfoRow(
            "本机上次检查",
            if (state.remoteFetchedAt <= 0L) "尚未检查" else formatFlowerUpdatedAt(state.remoteFetchedAt, zone),
        )
        InfoRow("官方总句数", if (state.remote.isEmpty()) "远端 0 句 · 使用 App 内置" else "远端 ${state.remote.values.sumOf { it.size }} 句")
        if (!hasRemoteUrls) {
            Text(
                "官方语料服务暂未开放，当前使用 App 内置词库",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(
            onClick = onPull,
            enabled = !pulling && hasRemoteUrls,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (pulling) "正在拉取最新语料…" else "立即拉取最新语料") }
        TextButton(onClick = onClearCache, enabled = !pulling && state.remote.isNotEmpty()) {
            Text(
                "清除缓存（恢复 App 内置）",
                color = if (!pulling && state.remote.isNotEmpty()) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        MessageSurface(message, messageError, onDismissMessage)
    }

    FlowerSection("分桶语料预览") {
        BucketChips(
            selected = selectedBucket,
            onSelect = onSelectBucket,
            buckets = HomeIdleBucket.entries.associateWith { bucket ->
                val remote = state.remote[bucket].orEmpty()
                BucketSummary(
                    count = remote.size.takeIf { remote.isNotEmpty() }
                        ?: builtinPools[bucket].orEmpty().size,
                    source = if (remote.isNotEmpty()) "官方" else "App 内置",
                )
            },
        )
        val remote = state.remote[selectedBucket].orEmpty()
        val lines = remote.ifEmpty { builtinPools[selectedBucket].orEmpty() }
        Text(
            "当前展示：${if (remote.isNotEmpty()) "官方在线语料" else "App 内置"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BucketLines(lines)
    }
}

@Composable
private fun CustomPanel(
    preferences: AppPreferences,
    quoteState: FlowerQuoteState,
    active: Boolean,
    selectedBucket: HomeIdleBucket,
    onSelectBucket: (HomeIdleBucket) -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    generating: Boolean,
    config: @Composable ColumnScope.() -> Unit,
    onGenerate: () -> Unit,
    onClearCache: () -> Unit,
    message: String?,
    messageError: Boolean,
    onDismissMessage: () -> Unit,
) {
    FlowerSection("自定义 AI 生成", badge = if (active) "生效中" else null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("启用自定义 AI 词库", style = MaterialTheme.typography.titleSmall)
                Text(
                    "关闭后使用官方共享词库；没有缓存时使用 App 内置词库。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = preferences.flowerAiEnabled,
                onCheckedChange = onToggleEnabled,
            )
        }
        InfoRow("上次生成时间", formatFlowerUpdatedAt(quoteState.customUpdatedAt, TimeZone.currentSystemDefault()))
        InfoRow(
            "使用模型",
            preferences.flowerAiModel.trim()
                .ifBlank { FlowerAiProvider.fromSetting(preferences.flowerAiProvider).defaultModel }
                .ifBlank { "未配置" },
        )
        InfoRow("已缓存句数", "${quoteState.custom.values.sumOf { it.size }} 句")
        val savedBaseUrl = preferences.flowerAiBaseUrl
            .ifBlank { FlowerAiProvider.fromSetting(preferences.flowerAiProvider).defaultBaseUrl }
        if (preferences.flowerAiEnabled && !quoteState.hasApiKeyFor(savedBaseUrl)) {
            Text(
                if (quoteState.hasApiKey) {
                    "已保存的 API Key 与当前服务商地址不匹配或缺少绑定，请重新输入后生成。"
                } else {
                    "尚未保存 API Key，自定义 AI 暂未生效；完成下方配置后重新生成即可。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }

    FlowerSection("OpenAI 兼容服务") {
        config()
    }

    FlowerSection("生成与预览") {
        Text(
            "生成只在每天首次进入且缓存过期，或你主动点击下方按钮时批量调用一次；不会在首页每次打开或点小花时调用 API。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onGenerate,
            enabled = !generating,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (generating) "正在生成…" else "立即生成 / 刷新专属词库")
        }
        OutlinedButton(
            onClick = onClearCache,
            enabled = !generating,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("清空专属缓存") }
        MessageSurface(message, messageError, onDismissMessage)

        BucketChips(
            selected = selectedBucket,
            onSelect = onSelectBucket,
            buckets = HomeIdleBucket.entries.associateWith { bucket ->
                val customLines = quoteState.custom[bucket].orEmpty()
                val remoteLines = quoteState.remote[bucket].orEmpty()
                when {
                    customLines.isNotEmpty() -> BucketSummary(count = customLines.size, source = "专属")
                    remoteLines.isNotEmpty() -> BucketSummary(count = 0, source = "官方")
                    else -> BucketSummary(count = 0, source = "App 内置")
                }
            },
        )
        Text(
            "更新时间：${formatFlowerUpdatedAt(quoteState.customUpdatedAt, TimeZone.currentSystemDefault())}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BucketLines(quoteState.custom[selectedBucket].orEmpty())
    }
}

internal fun shouldClearPendingApiKey(previousBaseUrl: String, nextBaseUrl: String): Boolean =
    openAiBaseUrlOrigin(previousBaseUrl) != openAiBaseUrlOrigin(nextBaseUrl)

private data class BucketSummary(val count: Int, val source: String)

@Composable
private fun BucketChips(
    selected: HomeIdleBucket,
    onSelect: (HomeIdleBucket) -> Unit,
    buckets: Map<HomeIdleBucket, BucketSummary>,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HomeIdleBucket.entries.forEach { bucket ->
            val summary = buckets[bucket]
            FilterChip(
                selected = selected == bucket,
                onClick = { onSelect(bucket) },
                label = {
                    Text("${bucketShortLabel(bucket)} ${summary?.count ?: 0} · ${summary?.source ?: "—"}")
                },
            )
        }
    }
}

@Composable
private fun BucketLines(lines: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (lines.isEmpty()) {
            Text(
                "这个分桶暂时没有可用台词。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            lines.forEach { line ->
                Text("· $line", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = androidx.compose.ui.Alignment.Top,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Composable
private fun SourceBadge(text: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun MessageSurface(
    message: String?,
    messageError: Boolean,
    onDismiss: () -> Unit,
) {
    message ?: return
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (messageError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                message,
                Modifier.weight(1f),
                color = if (messageError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    }
}

@Composable
private fun FlowerSection(
    title: String,
    badge: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.contentCard,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                badge?.let { SourceBadge(it) }
            }
            content()
        }
    }
}

private fun bucketShortLabel(bucket: HomeIdleBucket): String = when (bucket) {
    HomeIdleBucket.URGENT_DDL -> "紧急 DDL"
    HomeIdleBucket.LATE_NIGHT -> "深夜"
    HomeIdleBucket.FRIDAY_FINISHED -> "周五放学"
    HomeIdleBucket.FINISHED_HEAVY_DAY -> "满课结束"
    HomeIdleBucket.FINISHED_TODAY -> "今日结束"
    HomeIdleBucket.FREE_WEEKDAY -> "工作日空闲"
    HomeIdleBucket.FREE_WEEKEND -> "周末"
}

@Composable
private fun PasswordVisibilityToggle(visible: Boolean, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val description = if (visible) "隐藏 API Key" else "显示 API Key"
    IconButton(
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = description },
    ) {
        Canvas(Modifier.size(22.dp)) {
            val stroke = 1.8.dp.toPx()
            drawOval(
                color = color,
                topLeft = Offset(size.width * 0.08f, size.height * 0.28f),
                size = Size(size.width * 0.84f, size.height * 0.44f),
                style = Stroke(width = stroke),
            )
            drawCircle(
                color = color,
                radius = size.minDimension * 0.12f,
                center = Offset(size.width / 2f, size.height / 2f),
            )
            if (!visible) {
                drawLine(
                    color = color,
                    start = Offset(size.width * 0.14f, size.height * 0.14f),
                    end = Offset(size.width * 0.86f, size.height * 0.86f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}
