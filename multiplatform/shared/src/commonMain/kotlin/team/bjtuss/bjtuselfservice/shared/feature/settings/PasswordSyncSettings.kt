package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlin.time.Clock
import kotlinx.coroutines.*
import team.bjtuss.bjtuselfservice.shared.agent.remote.*
import team.bjtuss.bjtuselfservice.shared.feature.shell.*

internal expect fun passwordQrMatrix(value: String): List<String>
@Composable internal expect fun rememberPasswordScanner(onResult: (String?) -> Unit): () -> Unit
internal expect val scanPasswordLabel: String

private enum class VaultSheet { CHOOSE, CREATE, RESTORE, SHOW }

@Composable
internal fun PasswordSyncSettings(controller: RemoteAgentController, accounts: PasswordAccounts) {
    val config by controller.config.collectAsState()
    PasswordSyncControls(controller.passwordSync, config, accounts)
}

@Composable
internal fun PasswordSyncControls(sync: PasswordSync, config: RemoteAgentConfig, accounts: PasswordAccounts) {
    val enabled by sync.enabled.collectAsState()
    val notice by sync.notice.collectAsState()
    val scope = rememberCoroutineScope()
    val available = config.runnable && config.accountScope == accounts.owner
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var sheet by remember { mutableStateOf<VaultSheet?>(null) }
    var confirm by remember { mutableStateOf<VaultAction?>(null) }
    var secret by remember { mutableStateOf("") }
    var transfer by remember { mutableStateOf<TransferCode?>(null) }
    var backedUp by remember { mutableStateOf(false) }
    var seconds by remember { mutableStateOf(0) }

    fun close() {
        secret = ""
        backedUp = false
        transfer = null
        sheet = null
    }
    fun perform(action: VaultAction, value: String = "") {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val grant = sync.run(accounts, action, value)
                close()
                if (grant != null) {
                    transfer = grant
                    sheet = VaultSheet.SHOW
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                error = (e as? VaultProblem)?.hint ?: "同步未完成，请检查安全存储和网络。部分账号可能已保存，请重试。"
            } finally { busy = false }
        }
    }
    LaunchedEffect(config.accountBindingId, available, accounts) {
        close()
        try { sync.refreshState(accounts) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "无法读取同步密钥，请检查本机安全存储。" }
    }
    DisposableEffect(transfer) {
        val grant = transfer
        onDispose {
            if (grant != null) accounts.work?.scope(Dispatchers.Default)?.launch {
                try { sync.dismissGrant(grant) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { /* Server enforces the same two-minute deadline. */ }
            }
        }
    }
    LaunchedEffect(transfer) {
        val code = transfer ?: return@LaunchedEffect
        do {
            seconds = (code.until - Clock.System.now().epochSeconds).toInt()
            if (seconds <= 0) {
                close()
                error = "授权码已过期，请重新生成。"
                break
            }
            delay(1000)
        } while (true)
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text("端到端加密", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Switch(checked = enabled, enabled = !busy && (available || enabled),
            modifier = Modifier.semantics { contentDescription = "同步四个子账号的密码" },
            onCheckedChange = {
                error = null
                if (it) sheet = VaultSheet.CHOOSE else confirm = VaultAction.DISABLE
            })
    }
    Text("仅同步已记住的物理在线、物理实验、演示实验和 CITEL 账号密码。私人 Site 只保存密文，ChatGPT 无法查询密码。统一认证密码和登录会话不参与同步。")
    if (!available) Text("请先为当前学校账号配对私人 Site 并开启同步。")
    if (busy) Text("正在处理…")
    if (enabled && available) {
        Text("App 刷新后自动同步。清除本机密码不会自动删除云端副本。")
        OutlinedButton(onClick = { perform(VaultAction.SYNC) }, enabled = !busy) { Text("立即同步密码") }
        OutlinedButton(onClick = { perform(VaultAction.OFFER) }, enabled = !busy) { Text("授权新设备") }
        TextButton(onClick = { confirm = VaultAction.PULL }, enabled = !busy) { Text("从 Site 恢复密码") }
        TextButton(onClick = { confirm = VaultAction.PUSH }, enabled = !busy) { Text("用本机密码替换云端副本") }
    }
    if (notice.isNotEmpty()) Text(notice, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (sheet == null) error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

    confirm?.let { action ->
        val (label, message) = when (action) {
            VaultAction.DISABLE -> "关闭并移除密钥" to "保留本机子账号和云端密文。再次开启需要其他设备授权或恢复码。"
            VaultAction.PUSH -> "替换云端副本" to "仅保留本机已记住的子账号，云端其他密码将被移除。"
            else -> "恢复密码" to "云端同一来源的密码会覆盖本机保存的密码。未开启的来源仍保持关闭。"
        }
        AppleAlert(label, message, listOf(
            AppleAlertAction("取消", AppleAlertRole.Cancel) { confirm = null },
            AppleAlertAction(label, AppleAlertRole.Destructive) { confirm = null; perform(action) },
        ), onDismissRequest = { confirm = null })
    }
    sheet?.let { page ->
        AppleSheet(
            title = when (page) {
                VaultSheet.CHOOSE -> "开启密码同步"
                VaultSheet.CREATE -> "保存恢复码"
                VaultSheet.RESTORE -> "使用恢复码"
                VaultSheet.SHOW -> "授权新设备"
            },
            onDismissRequest = {
                if (!busy) {
                    close()
                }
            },
            dismissEnabled = !busy, dismissible = !busy, fitContentHeight = true,
            confirmLabel = when (page) {
                VaultSheet.CREATE -> "开启"
                VaultSheet.RESTORE -> "恢复"
                else -> null
            },
            confirmEnabled = !busy && if (page == VaultSheet.CREATE) backedUp else secret.isNotBlank(),
            onConfirm = {
                if (page == VaultSheet.CREATE) perform(VaultAction.CREATE, secret)
                if (page == VaultSheet.RESTORE) perform(VaultAction.RESTORE, secret)
            },
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (page) {
                    VaultSheet.CHOOSE -> {
                        Text("首次使用请创建密钥。已有密码副本时，请在原设备点“授权新设备”，或输入恢复码。恢复会替换本机同一来源的密码。")
                        val scan = rememberPasswordScanner { result ->
                            if (result == null) error = "未能读取授权码，请重试或使用恢复码。"
                            else if (available && sheet == VaultSheet.CHOOSE) perform(VaultAction.SCAN, result)
                        }
                        OutlinedButton(onClick = scan, enabled = !busy) { Text(scanPasswordLabel) }
                        OutlinedButton(onClick = { error = null; sheet = VaultSheet.RESTORE }, enabled = !busy) { Text("输入恢复码") }
                        TextButton(onClick = {
                            error = null
                            secret = newRecoveryCode()
                            sheet = VaultSheet.CREATE
                        }, enabled = !busy) { Text("首次使用，创建密钥") }
                    }
                    VaultSheet.CREATE -> {
                        Text("请抄下恢复码，区分大小写。持有此码和密文的人可以读取密码。不要发送给他人或粘贴进聊天。丢失全部设备和恢复码后无法找回。")
                        Text(secret, style = MaterialTheme.typography.titleMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace))
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(backedUp, { backedUp = it }, enabled = !busy, modifier = Modifier.semantics { contentDescription = "已安全保存恢复码" })
                            Text("我已安全保存，开启后上传密文")
                        }
                    }
                    VaultSheet.RESTORE -> {
                        OutlinedTextField(secret, { if (it.length <= 96) secret = it },
                            label = { Text("恢复码") }, singleLine = true, enabled = !busy,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
                        Text("恢复后，未开启的来源仍保持关闭。")
                    }
                    VaultSheet.SHOW -> transfer?.let { grant ->
                        Text("在新设备配对同一私人 Site，打开密码同步并扫码。授权仅限一次，剩余 $seconds 秒。请勿转发或上传到云相册。桌面端也可使用恢复码。")
                        val matrix = remember(grant) { passwordQrMatrix(grant.text) }
                        Canvas(Modifier.size(240.dp).align(androidx.compose.ui.Alignment.CenterHorizontally)
                            .semantics { contentDescription = "一次性设备授权二维码" }) {
                            drawRect(Color.White)
                            val step = (size.minDimension / (matrix.size + 8)).toInt().toFloat()
                            val start = (size.minDimension - matrix.size * step) / 2
                            matrix.forEachIndexed { y, row -> row.forEachIndexed { x, bit ->
                                if (bit == '1') drawRect(Color.Black, Offset(start + x * step, start + y * step), Size(step, step))
                            } }
                        }
                    }
                }
                if (busy) Text("正在处理…")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
