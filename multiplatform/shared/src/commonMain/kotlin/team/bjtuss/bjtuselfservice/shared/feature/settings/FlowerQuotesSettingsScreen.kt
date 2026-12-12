package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.Color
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
import team.bjtuss.bjtuselfservice.shared.credentialFieldKeyboardAvoidance
import team.bjtuss.bjtuselfservice.shared.feature.home.FLOWER_AI_SYSTEM_PROMPT
import team.bjtuss.bjtuselfservice.shared.feature.home.FlowerAiProvider
import team.bjtuss.bjtuselfservice.shared.feature.home.FlowerGenerationResult
import team.bjtuss.bjtuselfservice.shared.feature.home.FlowerModelsResult
import team.bjtuss.bjtuselfservice.shared.feature.home.FlowerQuoteRepository
import team.bjtuss.bjtuselfservice.shared.feature.home.FlowerQuoteState
import team.bjtuss.bjtuselfservice.shared.feature.home.formatFlowerUpdatedAt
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
 * 小花台词配置：默认官方共享词库，用户可选择 OpenAI 兼容 BYOK 生成专属词库。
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

    var provider by remember(preferences.flowerAiProvider) {
        mutableStateOf(FlowerAiProvider.fromSetting(preferences.flowerAiProvider))
    }
    var baseUrl by remember(preferences.flowerAiBaseUrl) {
        mutableStateOf(preferences.flowerAiBaseUrl.ifBlank { provider.defaultBaseUrl })
    }
    var modelId by remember(preferences.flowerAiModel) {
        mutableStateOf(
            preferences.flowerAiModel.ifBlank { provider.defaultModel },
        )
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
    var message by remember { mutableStateOf<String?>(null) }
    var messageError by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<List<String>>(emptyList()) }
    var previewAt by remember { mutableStateOf(0L) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmClearKey by remember { mutableStateOf(false) }

    LaunchedEffect(quotes) { quotes.initialize() }

    fun showMessage(text: String, error: Boolean = false) {
        message = text
        messageError = error
    }

    suspend fun commitConfig(): Boolean {
        model.updateFlowerAiConfig(
            provider = provider.name,
            baseUrl = baseUrl.trim().ifBlank { provider.defaultBaseUrl },
            model = modelId.trim(),
            userPrompt = userPrompt.trim(),
        )
        if (model.state.value.saveFailed) {
            showMessage("配置保存失败，请重试。", error = true)
            return false
        }
        if (apiKeyInput.isNotBlank()) {
            if (!quotes.saveApiKey(apiKeyInput)) {
                showMessage("API Key 保存失败，请检查系统安全存储后重试。", error = true)
                return false
            }
            apiKeyInput = ""
        }
        return true
    }

    suspend fun runGeneration(withPreview: Boolean) {
        if (!model.state.value.preferences.flowerAiEnabled) {
            showMessage("请先开启「启用自定义 AI 词库」。", error = true)
            return
        }
        if (!commitConfig()) return
        if (!quotes.state.value.hasApiKey && apiKeyInput.isBlank()) {
            showMessage("请先填写并保存 API Key。", error = true)
            return
        }
        generating = true
        showMessage(if (withPreview) "正在生成并校验专属词库…" else "正在刷新专属词库…")
        when (val result = quotes.generate(model.state.value.preferences, manual = true)) {
            is FlowerGenerationResult.Success -> {
                preview = result.preview
                previewAt = result.updatedAt
                showMessage(
                    "专属词库已更新：${formatFlowerUpdatedAt(result.updatedAt, TimeZone.currentSystemDefault())}。",
                )
            }
            is FlowerGenerationResult.Failure -> showMessage(result.message, error = true)
        }
        generating = false
    }

    fun applyProvider(next: FlowerAiProvider) {
        val previousDefaultModel = provider.defaultModel
        provider = next
        baseUrl = next.defaultBaseUrl
        if (modelId.isBlank() || modelId == previousDefaultModel) modelId = next.defaultModel
        models = emptyList()
        modelQuery = ""
    }

    if (confirmReset) {
        AppleAlert(
            title = "恢复默认词库？",
            message = "将删除已生成的自定义词库并关闭自定义 AI；官方共享词库与内置词库不受影响。API Key 仍保留在系统安全存储中。",
            actions = listOf(
                AppleAlertAction("取消", AppleAlertRole.Cancel) { confirmReset = false },
                AppleAlertAction("恢复默认", AppleAlertRole.Destructive) {
                    confirmReset = false
                    scope.launch {
                        quotes.clearCustomCache()
                        model.setFlowerAiEnabled(false)
                        preview = emptyList()
                        showMessage("已恢复默认词库。")
                    }
                },
            ),
            onDismissRequest = { confirmReset = false },
        )
    }

    if (confirmClearKey) {
        AppleAlert(
            title = "清除已保存的 API Key？",
            message = "删除密钥后将停用自定义 AI，改用共享或内置词库。已生成的自定义缓存会保留，可稍后重新填写密钥。",
            actions = listOf(
                AppleAlertAction("取消", AppleAlertRole.Cancel) { confirmClearKey = false },
                AppleAlertAction("清除 Key", AppleAlertRole.Destructive) {
                    confirmClearKey = false
                    scope.launch {
                        if (quotes.clearApiKey()) {
                            model.setFlowerAiEnabled(false)
                            showMessage("已清除 API Key，并恢复默认词库。")
                        } else {
                            showMessage("清除 API Key 失败，请稍后重试。", error = true)
                        }
                    }
                },
            ),
            onDismissRequest = { confirmClearKey = false },
        )
    }

    val scroll = rememberScrollState()
    TopScrollColumn(
        state = scroll,
        modifier = modifier.fillMaxSize().desktopTouchScroll(scroll),
        contentModifier = Modifier.padding(horizontal = 16.dp)
            .padding(top = 16.dp + LocalTopBarClearance.current, bottom = 16.dp + LocalBottomBarClearance.current),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlowerSection("来源") {
            Text(
                "小花自带台词，获取到共享词库后会优先使用共享台词。你也可以用自己的 API Key 生成专属台词。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("启用自定义 AI 词库", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "关闭后使用已缓存的共享台词，没有缓存时使用内置台词。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = preferences.flowerAiEnabled,
                    onCheckedChange = { enabled ->
                        model.setFlowerAiEnabled(enabled)
                        if (enabled && !quoteState.hasApiKey && apiKeyInput.isBlank()) {
                            showMessage("已开启；请填写并保存 API Key 后生成专属词库。")
                        }
                    },
                )
            }
            val activeCustom = preferences.flowerQuotesEnabled && preferences.flowerAiEnabled &&
                quoteState.hasApiKey && quoteState.custom.isNotEmpty()
            Text(
                when {
                    !preferences.flowerQuotesEnabled -> "小花台词已关闭"
                    activeCustom -> "当前使用自定义 AI 词库"
                    quoteState.remote.isNotEmpty() -> "当前使用官方共享词库"
                    else -> "当前使用内置词库"
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (activeCustom) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (preferences.flowerAiEnabled && !quoteState.hasApiKey) {
                Text(
                    "尚未保存 API Key，自定义 AI 暂未生效；完成下方配置后重新生成即可。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        FlowerSection("OpenAI 兼容服务") {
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
                onValueChange = { baseUrl = it },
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
                    Text(if (quoteState.hasApiKey) "已保存，留空表示不修改" else "sk-…")
                },
                singleLine = true,
                visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    PasswordVisibilityToggle(showApiKey) { showApiKey = !showApiKey }
                },
                modifier = Modifier.fillMaxWidth().credentialFieldKeyboardAvoidance(),
            )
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
                            showMessage("正在拉取模型列表…")
                            when (val result = quotes.fetchModels(model.state.value.preferences)) {
                                is FlowerModelsResult.Success -> {
                                    models = result.models
                                    showMessage("已拉取 ${result.models.size} 个模型，可搜索或点选。")
                                }
                                is FlowerModelsResult.Failure -> showMessage(result.message, error = true)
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
                        if (commitConfig()) showMessage("配置已保存；API Key 仅保存在本机系统安全存储。")
                    }
                },
                enabled = !generating && !loadingModels,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("保存配置") }
        }

        FlowerSection("生成与缓存") {
            Text(
                "生成只在每天首次进入且缓存过期，或你主动点击下方按钮时批量调用一次；不会在首页每次打开或点小花时调用 API。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            GenerationStatus(quoteState)
            Button(
                onClick = { scope.launch { runGeneration(withPreview = true) } },
                enabled = !generating && !loadingModels && preferences.flowerAiEnabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (generating) "正在生成…" else "测试并生成预览")
            }
            OutlinedButton(
                onClick = { scope.launch { runGeneration(withPreview = false) } },
                enabled = !generating && !loadingModels && preferences.flowerAiEnabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (generating) "正在生成…" else "立即生成 / 刷新专属词库")
            }
            Button(
                onClick = { confirmReset = true },
                enabled = !generating,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("恢复默认词库 / 清空自定义缓存") }

            message?.let { text ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (messageError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text,
                            Modifier.weight(1f),
                            color = if (messageError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = { message = null }) { Text("关闭") }
                    }
                }
            }
            if (preview.isNotEmpty()) {
                Text("生成样例", style = MaterialTheme.typography.titleSmall)
                Text(
                    "更新时间：${formatFlowerUpdatedAt(previewAt, TimeZone.currentSystemDefault())}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                preview.forEach { line ->
                    Text("· $line", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun FlowerSection(
    title: String,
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
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun GenerationStatus(state: FlowerQuoteState) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            "专属词库：${formatFlowerUpdatedAt(state.customUpdatedAt, TimeZone.currentSystemDefault())}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "官方共享词库：${formatFlowerUpdatedAt(state.remoteUpdatedAt, TimeZone.currentSystemDefault())}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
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
