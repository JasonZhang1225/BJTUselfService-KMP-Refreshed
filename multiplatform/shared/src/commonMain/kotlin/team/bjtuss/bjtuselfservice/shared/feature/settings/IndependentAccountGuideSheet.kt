package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.AuthenticatedSession
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.credentialFieldKeyboardAvoidance
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.feature.phyvlab.PhyVlabCaptchaSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheetOrAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetBodyScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetScrollContentPadding

@Composable
internal fun IndependentAccountGuideSheet(
    session: AuthenticatedSession,
    guide: IndependentAccountGuide,
    site: GuideSite,
) {
    val scope = rememberCoroutineScope()
    val form = remember { GuideForm() }
    var challenge by remember { mutableStateOf<Credentials?>(null) }

    fun finish() {
        form.password = ""
        if (!session.enableGuideSite(site)) {
            form.needsEnable = true
            form.error = "账号已保存，启用失败。请重试或稍后在设置中开启。"
            return
        }
        if (site == GuideSite.ONLINE) session.refreshService?.refreshPhyVlabAfterAccountSaved()
        guide.advance(site)
    }

    fun login() {
        if (!form.canSubmit || guide.current != site) return
        if (form.needsEnable) return finish()
        form.busy = true
        form.error = null
        val account = Credentials(form.username.trim(), form.password)
        scope.launch {
            try {
                when (val result = session.loginFromGuide(site, account)) {
                    GuideLoginResult.Saved -> finish()
                    is GuideLoginResult.Captcha -> challenge = result.account
                    is GuideLoginResult.Failed -> form.error = result.message ?: "登录失败，请检查账号、密码和网络。"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                form.error = "登录失败，请稍后重试。"
            } finally {
                form.busy = false
            }
        }
    }

    // 验证码占用同一个弹层位置。取消后保留本次输入，切站或离开会话即销毁。
    val account = challenge
    if (account != null) {
        val model = checkNotNull(session.phyVlabAccountModel)
        PhyVlabCaptchaSheet(
            account = account,
            prepare = session.phyVlabModel::prepareManualLogin,
            runInAccount = session.phyVlabModel::runManualLogin,
            submit = session.phyVlabModel::submitManualLogin,
            onSuccess = { model.saveVerifiedConfiguration(account) },
            onCompleted = { challenge = null; finish() },
            onRejected = { form.error = "物理在线账号或密码错误，请检查后重试。" },
            onDismiss = { challenge = null },
        )
    } else {
        GuideDialog(site, form, onLogin = ::login, onSkip = {
            if (!guide.advance(site, form.neverShow)) form.error = "无法保存提醒设置，请重试。"
        }, onSkipAll = { guide.skipAll(site) })
    }
}

/** 输入只存在于当前站点的组合内，不进入可恢复状态或普通偏好。 */
internal class GuideForm {
    var username by mutableStateOf("")
    var password by mutableStateOf("")
    var busy by mutableStateOf(false)
    var needsEnable by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var neverShow by mutableStateOf(false)
    val canSubmit get() = !busy && (needsEnable || (username.isNotBlank() && password.isNotBlank()))
}

@Composable
internal fun GuideDialog(
    site: GuideSite,
    form: GuideForm,
    onLogin: () -> Unit,
    onSkip: () -> Unit,
    onSkipAll: () -> Unit,
    platform: PlatformFamily = currentPlatform().family,
) {
    val dismiss = { if (!form.busy) onSkipAll() }
    val body: @Composable ColumnScope.() -> Unit = {
        val focus = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        fun submit(action: () -> Unit) {
            if (form.busy) return
            focus.clearFocus(force = true)
            keyboard?.hide()
            action()
        }
        val scheme = MaterialTheme.colorScheme
        val scroll = Modifier.fillMaxWidth().sheetBodyScroll(rememberScrollState())
        Column(
            if (platform == PlatformFamily.MacOS) scroll else scroll.sheetScrollContentPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (platform != PlatformFamily.IOS) Text(site.title, Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = scheme.onSurface)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("账号配置", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                Text("${site.ordinal + 1} / ${GuideSite.entries.size}", style = MaterialTheme.typography.bodyMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GuideSite.entries.forEach {
                    Box(Modifier.weight(1f).height(5.dp).background(
                        if (it <= site) scheme.primary else scheme.outlineVariant, ExpressiveCorners.capsule))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(site.description, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                Text("请使用${site.title}的独立账号和密码。", style = MaterialTheme.typography.bodyMedium)
            }
            GuideField(form, password = false, onDone = { focus.moveFocus(FocusDirection.Next) })
            GuideField(form, password = true, onDone = { if (form.canSubmit) submit(onLogin) })
            if (site != GuideSite.CITEL) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GuideIcon(GuideGlyph.WIFI)
                    Text("需要连接校园网", style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (site == GuideSite.LAB) {
                Text("物理实验使用 HTTP 明文传输账号、密码和实验数据，请仅在可信校园网使用。",
                    style = MaterialTheme.typography.bodyMedium, color = scheme.error)
            }
            form.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.error) }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val stacked = maxWidth < 208.dp * LocalDensity.current.fontScale
                @Composable fun skipButton(modifier: Modifier) {
                    FilledTonalButton(
                        onClick = { submit(onSkip) }, enabled = !form.busy, modifier = modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer),
                        contentPadding = PaddingValues(12.dp),
                    ) { Text("跳过") }
                }
                @Composable fun loginButton(modifier: Modifier) {
                    Button(onClick = { submit(onLogin) }, enabled = form.canSubmit,
                        modifier = modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(12.dp)) {
                        if (form.busy) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(when {
                            form.busy -> "登录中"
                            form.needsEnable -> "重新启用"
                            else -> "登录"
                        })
                    }
                }
                if (stacked) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    skipButton(Modifier.fillMaxWidth())
                    loginButton(Modifier.fillMaxWidth())
                } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    skipButton(Modifier.weight(1f))
                    loginButton(Modifier.weight(1f))
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(form.neverShow, enabled = !form.busy, role = Role.Checkbox,
                    onValueChange = { form.neverShow = it }),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Checkbox(checked = form.neverShow, onCheckedChange = null, enabled = !form.busy)
                Text("不再显示此网站的登录提示", style = MaterialTheme.typography.bodyMedium, letterSpacing = 0.sp)
            }
            Text("之后可在「应用 → 设置」中配置。", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { submit(onSkipAll) }, enabled = !form.busy, modifier = Modifier.fillMaxWidth()) {
                Text("跳过全部，稍后配置", textAlign = TextAlign.Center)
            }
        }
    }
    if (platform == PlatformFamily.Android) {
        AppleSheet(
            onDismissRequest = dismiss, showDismissButton = false, dismissible = !form.busy,
            content = body,
        )
    } else {
        AppleSheetOrAlert(
            title = if (platform == PlatformFamily.IOS) site.title else null,
            showDismissButton = false, dismissible = !form.busy,
            onDismissRequest = dismiss, content = body,
        )
    }
}

@Composable
private fun GuideField(form: GuideForm, password: Boolean, onDone: () -> Unit) {
    val label = if (password) "密码" else "账号"
    TextField(
        value = if (password) form.password else form.username,
        onValueChange = {
            if (password) form.password = it else form.username = it
            form.error = null
        },
        enabled = !form.busy && !form.needsEnable, singleLine = true,
        placeholder = { Text(label) },
        leadingIcon = { GuideIcon(if (password) GuideGlyph.LOCK else GuideGlyph.PERSON) },
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
            imeAction = if (password) ImeAction.Done else ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(onNext = { onDone() }, onDone = { onDone() }),
        shape = MaterialTheme.shapes.medium,
        colors = TextFieldDefaults.colors(unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent),
        modifier = Modifier.fillMaxWidth().credentialFieldKeyboardAvoidance().semantics { contentDescription = label },
    )
}

private enum class GuideGlyph { PERSON, LOCK, WIFI }

@Composable
private fun GuideIcon(glyph: GuideGlyph) {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(22.dp)) {
        val u = size.width / 24
        val line = Stroke(1.8f * u, cap = StrokeCap.Round)
        when (glyph) {
            GuideGlyph.PERSON -> {
                drawCircle(tint, 4 * u, Offset(12 * u, 7 * u), style = line)
                drawArc(tint, 180f, 180f, false, Offset(4 * u, 14 * u), Size(16 * u, 14 * u), style = line)
            }
            GuideGlyph.LOCK -> {
                drawArc(tint, 180f, 180f, false, Offset(7 * u, 3 * u), Size(10 * u, 14 * u), style = line)
                drawRoundRect(tint, Offset(4 * u, 10 * u), Size(16 * u, 11 * u),
                    androidx.compose.ui.geometry.CornerRadius(2 * u), style = line)
            }
            GuideGlyph.WIFI -> {
                for (r in listOf(7f, 12f, 17f)) {
                    drawArc(tint, 230f, 80f, false, Offset((12 - r) * u, (21 - r) * u), Size(2 * r * u, 2 * r * u), style = line)
                }
                drawCircle(tint, 1.5f * u, Offset(12 * u, 20 * u))
            }
        }
    }
}
