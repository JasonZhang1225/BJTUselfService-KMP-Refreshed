package team.bjtuss.bjtuselfservice.shared

import team.bjtuss.bjtuselfservice.shared.feature.common.expressiveToggle
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import kotlinx.coroutines.CancellationException

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.toPath
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.imageResource
import team.bjtuss.bjtuselfservice.shared.resources.Res
import team.bjtuss.bjtuselfservice.shared.resources.app_mark
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.auth.AuthenticationResult
import team.bjtuss.bjtuselfservice.shared.auth.AutomaticLoginCoordinator
import team.bjtuss.bjtuselfservice.shared.auth.AutomaticLoginResult
import team.bjtuss.bjtuselfservice.shared.auth.CaptchaChallenge
import team.bjtuss.bjtuselfservice.shared.auth.CaptchaRecognizer
import team.bjtuss.bjtuselfservice.shared.auth.ChallengeResult
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.auth.EntryMode
import team.bjtuss.bjtuselfservice.shared.auth.LoginEvent
import team.bjtuss.bjtuselfservice.shared.auth.LoginFailure
import team.bjtuss.bjtuselfservice.shared.auth.LoginState
import team.bjtuss.bjtuselfservice.shared.auth.SchoolLoginProtocol
import team.bjtuss.bjtuselfservice.shared.auth.SchoolSessionRecovery
import team.bjtuss.bjtuselfservice.shared.auth.SilentAutoLoginFailure
import team.bjtuss.bjtuselfservice.shared.auth.StudentProfile
import team.bjtuss.bjtuselfservice.shared.auth.isEntryConnectivityFailure
import team.bjtuss.bjtuselfservice.shared.auth.reduceLoginState
import team.bjtuss.bjtuselfservice.shared.cache.CacheOpenState
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.cache.CacheStoreHandle
import team.bjtuss.bjtuselfservice.shared.data.grade.CacheStoreGradeLocalDataSource
import team.bjtuss.bjtuselfservice.shared.data.grade.DefaultGradeRepository
import team.bjtuss.bjtuselfservice.shared.data.grade.SchoolGradeRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.data.grade.SchoolTrainingProgramRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.data.course.CacheStoreCourseScheduleLocalDataSource
import team.bjtuss.bjtuselfservice.shared.data.course.DefaultCourseScheduleRepository
import team.bjtuss.bjtuselfservice.shared.data.course.SchoolCourseScheduleRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.data.exam.CacheStoreExamScheduleLocalDataSource
import team.bjtuss.bjtuselfservice.shared.data.exam.DefaultExamScheduleRepository
import team.bjtuss.bjtuselfservice.shared.data.exam.SchoolExamScheduleRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.data.homework.CacheStoreHomeworkLocalDataSource
import team.bjtuss.bjtuselfservice.shared.data.homework.DefaultHomeworkRepository
import team.bjtuss.bjtuselfservice.shared.data.homework.SchoolHomeworkRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.data.courseware.CacheStoreCoursewareLocalDataSource
import team.bjtuss.bjtuselfservice.shared.data.courseware.DefaultCoursewareRepository
import team.bjtuss.bjtuselfservice.shared.data.courseware.SchoolCoursewareRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.data.otherfunction.DefaultOtherFunctionRepository
import team.bjtuss.bjtuselfservice.shared.data.otherfunction.SchoolOtherFunctionRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.CacheStorePhyVlabLocalDataSource
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.DefaultPhyVlabRepository
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabSessionProtocol
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.SchoolPhyVlabRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.data.classroom.DefaultClassroomRepository
import team.bjtuss.bjtuselfservice.shared.data.classroom.SchoolClassroomRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.data.classroomoccupancy.DefaultClassroomOccupancyRepository
import team.bjtuss.bjtuselfservice.shared.data.classroomoccupancy.SchoolClassroomOccupancyRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.data.home.CacheStoreHomeStatusLocalDataSource
import team.bjtuss.bjtuselfservice.shared.data.home.DefaultHomeStatusRepository
import team.bjtuss.bjtuselfservice.shared.data.home.SchoolHomeStatusRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.data.home.CacheStoreHomeChangeFeedRepository
import team.bjtuss.bjtuselfservice.shared.data.home.courseChangeRecorder
import team.bjtuss.bjtuselfservice.shared.data.home.examChangeRecorder
import team.bjtuss.bjtuselfservice.shared.data.home.gradeChangeRecorder
import team.bjtuss.bjtuselfservice.shared.data.home.homeworkChangeRecorder
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseScheduleScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.exam.ExamScheduleScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.shell.AuthenticatedAppShell
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.grade.GradeScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.homework.HomeworkScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.courseware.CoursewareScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.otherfunction.OtherFunctionScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.phyvlab.PhyVlabScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.classroom.ClassroomScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.classroomoccupancy.ClassroomOccupancyScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppUpdateResultDialog
import team.bjtuss.bjtuselfservice.shared.feature.settings.RepositoryBrandIcons
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.settings.UpdateCheckState
import team.bjtuss.bjtuselfservice.shared.feature.settings.VersionAndProjectContent
import team.bjtuss.bjtuselfservice.shared.feature.mailbox.MailboxScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppCommandBus
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheetOrAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.bottomSystemBars
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetBodyScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetScrollContentPadding
import team.bjtuss.bjtuselfservice.shared.runtime.bindAuthenticatedSession
import androidx.compose.runtime.collectAsState
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackRecoveryAccess
import team.bjtuss.bjtuselfservice.shared.files.FileGateway
import team.bjtuss.bjtuselfservice.shared.files.DirectoryGateway
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.security.AccountSecurityStore
import team.bjtuss.bjtuselfservice.shared.security.CredentialRestoreResult
import team.bjtuss.bjtuselfservice.shared.calendar.SystemCalendarGateway
import team.bjtuss.bjtuselfservice.shared.webview.clearSchoolWebViewData
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole
import team.bjtuss.bjtuselfservice.shared.runtime.AppRuntime
import team.bjtuss.bjtuselfservice.shared.runtime.accountCommit
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext

@Composable
fun LoginRoute(
    runtime: AppRuntime,
    platform: PlatformInfo,
    windowClass: WindowClass,
    accountSecurityStore: AccountSecurityStore,
    cacheStoreHandle: CacheStoreHandle,
    fileGateway: FileGateway,
    directoryGateway: DirectoryGateway,
    systemCalendarGateway: SystemCalendarGateway,
    appCommandBus: AppCommandBus?,
    appPreferences: AppPreferences,
    onPreferencesChanged: (AppPreferences) -> Boolean,
    captchaRecognizer: CaptchaRecognizer,
    nativeNavigationEnabled: Boolean,
    nativeTabBarEnabled: Boolean = false,
    nativeHostState: team.bjtuss.bjtuselfservice.shared.feature.shell.NativeHostState? = null,
    onOpenNativeRoute: (String) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onAuthenticatedSessionChanged: (AuthenticatedSession?) -> Unit,
    playbackRecovery: PlaybackRecoveryAccess? = null,
) {
    val login = remember(runtime) { runtime.loginContext(accountSecurityStore) }
    val transport = login.transport
    val protocol = login.protocol
    val securityCoordinator = login.securityCoordinator
    val scope = login.scope
    var state by login.state
    var username by login.username
    var password by login.password
    var captchaAnswer by login.captchaAnswer
    var rememberCredentials by login.rememberCredentials
    var storageReady by login.storageReady
    var logoutCleanupPending by login.logoutCleanupPending
    var storageMessage by login.storageMessage
    var postLoginStorageFailure by login.postLoginStorageFailure
    var automationMessage by login.automationMessage
    var manualDialogChallenge by login.manualDialogChallenge
    var manualDialogMessage by login.manualDialogMessage
    var autoEntryProfile by login.autoEntryProfile
    var silentAutoLogin by login.silentAutoLogin
    var autoLoginFailure by login.autoLoginFailure
    val cacheStore = cacheStoreHandle.store
    val publishSession by rememberUpdatedState(onAuthenticatedSessionChanged)
    LaunchedEffect(runtime) {
        runtime.session.collectLatest { session ->
            session?.syncTasks?.homeCacheReady?.first { it }
            publishSession(session)
        }
    }

    /**
     * 静默入场失败后切换到离线/待登录态：先写 EntryMode，再放开 entryLoggingIn，
     * 保证 AccountSyncTasks 观察到的状态永远是「先离线、后允许启动」，不会误触发并发同步。
     */
    fun applyEntryMode(mode: EntryMode) {
        val session = runtime.session.value ?: return
        session.entryMode = mode
        session.entryLoggingIn = false
    }

    /** 用户选择「先看离线数据」：保留会话与缓存，只把入口切到待登录。 */
    fun continueOfflineAfterAutomaticFailure() {
        autoLoginFailure = null
        silentAutoLogin = false
        applyEntryMode(EntryMode.LOGIN_REQUIRED)
    }

    /** 回到登录页：结束静默入场会话但不清理离线缓存；有验证码挑战时直接续上。 */
    fun returnToLoginFromShell() {
        val account = runtime.currentAccount ?: return
        if (autoEntryProfile == null) return
        val pendingChallenge = autoLoginFailure?.challenge
        runtime.endAccount(account) {
            autoLoginFailure = null
            autoEntryProfile = null
            silentAutoLogin = false
            state = LoginState.SignedOut
            if (pendingChallenge != null) manualDialogChallenge = pendingChallenge
        }
    }

    suspend fun preparePendingCleanup(): Boolean {
        val ready = runtime.ensureCleanupReady(cacheStoreHandle.state != CacheOpenState.UNAVAILABLE)
        val report = runtime.cleanupCoordinator.lastReport.value
        if (!ready) {
            storageMessage = report?.failureLabels?.joinToString(separator = "、", prefix = "会话已退出，但", postfix = "清除失败。")
            automationMessage = null
            state = LoginState.SignedOut
        } else if (report?.request?.operation in setOf(
                team.bjtuss.bjtuselfservice.shared.cleanup.CleanupOperation.ALL_LOCAL_DATA,
                team.bjtuss.bjtuselfservice.shared.cleanup.CleanupOperation.PREPARE_UNINSTALL,
            ) && report?.localDataCleared == true) {
            runCatching { cacheStore.preferences() }.getOrNull()?.let { restored ->
                if (restored != appPreferences) onPreferencesChanged(restored)
            }
        }
        return ready
    }

    suspend fun finishLogin(
        profile: StudentProfile,
        credentials: Credentials,
        persistCredentials: Boolean,
    ): LoginState {
        currentCoroutineContext().ensureActive()
        val linking = LoginState.LinkingAcademicSystem(profile)
        state = linking
        // 教务关联失败不阻止进入：MIS、邮箱、物理在线等仍可用；课表/成绩/考试保留缓存，
        // 在同步详情里就地显示失败，之后刷新会经 SchoolSessionRecovery 重新关联。
        protocol.value.linkAcademicSystem()
        currentCoroutineContext().ensureActive()
        val cacheReady = runCatching {
            accountCommit { cacheStore.claimLegacyAccountData(profile.studentId) }
        }.isSuccess
        // 缓存档案快照：下次冷启动在自动登录完成前先用它渲染主界面。
        runCatching { accountCommit { cacheStore.saveCachedProfile(profile) } }
        currentCoroutineContext().ensureActive()
        val stored = if (credentials.isValid) {
            securityCoordinator.persistAfterLogin(
                credentials = credentials,
                rememberCredentials = persistCredentials,
            )
        } else {
            true
        }
        currentCoroutineContext().ensureActive()
        postLoginStorageFailure = if (!stored && persistCredentials && credentials.isValid) {
            if (platform.family == PlatformFamily.IOS) {
                "当前 iOS 安装包无法访问系统 Keychain，登录信息没有保存。请使用已签名的设备或模拟器运行；应用不会改用明文存储。"
            } else {
                "登录成功，但系统安全存储操作失败，登录信息没有保存。"
            }
        } else {
            null
        }
        storageMessage = when {
            !cacheReady -> "登录成功，但本地缓存初始化失败。"
            !stored -> "登录成功，但系统安全存储操作失败。"
            persistCredentials && credentials.isValid -> "登录信息已保存到系统安全存储。"
            else -> null
        }
        login.publishAccount(profile, entryLoggingIn = false, credentials = credentials)
        return LoginState.SignedIn(profile)
    }

    suspend fun requestManualChallenge(
        credentials: Credentials,
        persistCredentials: Boolean,
        messageOnSuccess: String? = null,
        failureWithoutCaptcha: LoginFailure = LoginFailure.MALFORMED_RESPONSE,
    ): LoginState {
        currentCoroutineContext().ensureActive()
        val previousChallenge = manualDialogChallenge
        val result = try {
            protocol.value.requestCaptchaChallenge(credentials.username)
        } catch (_: Exception) {
            ChallengeResult.Failed(LoginFailure.NETWORK)
        }
        currentCoroutineContext().ensureActive()
        return when (result) {
            is ChallengeResult.SessionActive -> {
                manualDialogChallenge = null
                manualDialogMessage = null
                finishLogin(result.profile, credentials, persistCredentials)
            }
            is ChallengeResult.Ready if !result.challenge.requiresCaptcha -> {
                // 统一身份认证当前不要求验证码：没有可手动输入的内容，回到登录页就地说明失败原因。
                captchaAnswer = ""
                manualDialogChallenge = null
                manualDialogMessage = null
                LoginState.Failed(failureWithoutCaptcha, canRetry = true)
            }
            is ChallengeResult.Ready -> {
                captchaAnswer = ""
                manualDialogChallenge = result.challenge
                manualDialogMessage = messageOnSuccess
                LoginState.AwaitingCaptcha(result.challenge)
            }
            is ChallengeResult.Failed -> {
                manualDialogMessage = when (result.reason) {
                    LoginFailure.NETWORK -> "无法获取新的验证码，请检查网络后重试。"
                    else -> loginFailureMessage(result.reason)
                }
                previousChallenge?.let(LoginState::AwaitingCaptcha)
                    ?: LoginState.Failed(result.reason, canRetry = true)
            }
        }
    }

    suspend fun performAutomaticLogin(
        credentials: Credentials,
        persistCredentials: Boolean,
    ): LoginState {
        currentCoroutineContext().ensureActive()
        if (!preparePendingCleanup()) return LoginState.SignedOut
        manualDialogChallenge = null
        manualDialogMessage = null
        captchaAnswer = ""
        state = LoginState.CheckingSession
        automationMessage = "正在检查登录，正在自动登录"
        val attemptContext = currentCoroutineContext()
        val automaticResult = try {
            AutomaticLoginCoordinator(
                gateway = protocol.value,
                captchaRecognizer = captchaRecognizer,
            ).login(credentials) { _, _ ->
                attemptContext.ensureActive()
                automationMessage = "正在检查登录状态…"
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        currentCoroutineContext().ensureActive()
        val nextState = when (automaticResult) {
            is AutomaticLoginResult.SessionActive -> finishLogin(
                profile = automaticResult.profile,
                credentials = credentials,
                persistCredentials = persistCredentials,
            )
            is AutomaticLoginResult.Authenticated -> finishLogin(
                profile = automaticResult.profile,
                credentials = credentials,
                persistCredentials = persistCredentials,
            )
            is AutomaticLoginResult.ManualRequired if automaticResult.reason == LoginFailure.ACCOUNT_REJECTED &&
                !silentAutoLogin -> LoginState.Failed(LoginFailure.ACCOUNT_REJECTED, canRetry = true)
            is AutomaticLoginResult.ManualRequired -> {
                if (silentAutoLogin) {
                    if (automaticResult.reason.isEntryConnectivityFailure) {
                        // 无网/超时/5xx/校外受限：不弹阻塞弹窗，保留缓存界面并进入离线模式。
                        autoLoginFailure = null
                        applyEntryMode(EntryMode.OFFLINE)
                    } else {
                        // 只有学校明确拒绝凭据/要求验证码/会话失效时才提示重新登录；
                        // 弹窗提供「先看离线数据」，不会把用户直接踢回登录页。
                        autoLoginFailure = SilentAutoLoginFailure(
                            reason = automaticResult.reason,
                            attempts = automaticResult.attempts,
                            challenge = automaticResult.challenge,
                        )
                    }
                    LoginState.SignedOut
                } else {
                    // Coordinator returns a challenge only before credentials are submitted.
                    val pendingChallenge = automaticResult.challenge
                    if (pendingChallenge != null) {
                        manualDialogChallenge = pendingChallenge
                        LoginState.AwaitingCaptcha(pendingChallenge)
                    } else {
                        requestManualChallenge(
                            credentials = credentials,
                            persistCredentials = persistCredentials,
                            failureWithoutCaptcha = automaticResult.reason,
                        )
                    }
                }
            }
            null -> if (silentAutoLogin) {
                // Coordinator 自身抛异常（非密码 POST）：按连接失败处理，不提供“返回登录页”死路。
                autoLoginFailure = null
                applyEntryMode(EntryMode.OFFLINE)
                LoginState.SignedOut
            } else {
                LoginState.Failed(LoginFailure.NETWORK, canRetry = true)
            }
        }
        // 静默入场时主界面可见：若用户在登录途中已退出，保留退出状态，不要用登录结果覆盖。
        currentCoroutineContext().ensureActive()
        val appliedState = if (state is LoginState.SignedOut && nextState !is LoginState.SignedOut) {
            LoginState.SignedOut
        } else {
            nextState
        }
        if (appliedState is LoginState.SignedIn) {
            silentAutoLogin = false
            autoEntryProfile = null
        }
        automationMessage = null
        state = appliedState
        return appliedState
    }

    fun startAutomaticLogin() {
        if (
            logoutCleanupPending ||
            state is LoginState.CheckingSession ||
            state is LoginState.SubmittingCredentials ||
            state is LoginState.LinkingAcademicSystem
        ) {
            return
        }
        val credentials = Credentials(username.trim(), password)
        if (!credentials.isValid) {
            state = LoginState.Failed(LoginFailure.INVALID_CREDENTIALS, canRetry = true)
            return
        }
        dismissPlatformKeyboard()
        state = LoginState.CheckingSession
        automationMessage = "正在检查登录，正在自动登录"
        login.launch {
            performAutomaticLogin(credentials, rememberCredentials)
        }
    }



    fun submitManualCaptcha(challenge: CaptchaChallenge) {
        if (
            logoutCleanupPending ||
            state is LoginState.SubmittingCredentials ||
            state is LoginState.CheckingSession ||
            state is LoginState.LinkingAcademicSystem
        ) return
        val credentials = Credentials(username.trim(), password)
        if (!credentials.isValid || captchaAnswer.isBlank()) {
            manualDialogMessage = "请输入当前验证码答案。"
            return
        }
        manualDialogMessage = null
        state = LoginState.SubmittingCredentials
        login.launch {
            if (!preparePendingCleanup()) return@launch
            state = try {
                val result = protocol.value.authenticateMis(credentials, challenge, captchaAnswer.trim())
                currentCoroutineContext().ensureActive()
                when (result) {
                    is AuthenticationResult.Failed -> requestManualChallenge(
                        credentials = credentials,
                        persistCredentials = rememberCredentials,
                        messageOnSuccess = when (result.reason) {
                            LoginFailure.CAPTCHA_REJECTED ->
                                "验证码未通过，已为你更换一张，请重新输入。"
                            else -> loginFailureMessage(result.reason)
                        },
                        failureWithoutCaptcha = result.reason,
                    )
                    is AuthenticationResult.Success -> {
                        manualDialogChallenge = null
                        manualDialogMessage = null
                        finishLogin(
                            profile = result.profile,
                            credentials = credentials,
                            persistCredentials = rememberCredentials,
                        )
                    }
                }
            } catch (_: Exception) {
                requestManualChallenge(
                    credentials = credentials,
                    persistCredentials = rememberCredentials,
                    messageOnSuccess = "网络连接失败，已为你更换一张验证码，请重试。",
                )
            }
        }
    }

    fun refreshManualChallenge() {
        val credentials = Credentials(username.trim(), password)
        if (!credentials.isValid) {
            manualDialogMessage = "账号或密码已失效，请返回重新填写。"
            return
        }
        manualDialogMessage = null
        state = LoginState.CheckingSession
        login.launch {
            state = requestManualChallenge(
                credentials = credentials,
                persistCredentials = rememberCredentials,
            )
        }
    }

    fun logout(accountScope: String, fullWipe: Boolean = false) {
        if (logoutCleanupPending) return
        val account = runtime.currentAccount ?: return
        if (account.accountScope != accountScope.trim()) return
        logoutCleanupPending = true
        val authentication = login.stopAuthentication()
        val previousCleanup = if (fullWipe) runtime.takeCompletedCleanup(account) else null
        runtime.endAccount(account)
        username = ""
        password = ""
        captchaAnswer = ""
        rememberCredentials = securityCoordinator.canStoreCredentials
        automationMessage = null
        manualDialogChallenge = null
        manualDialogMessage = null
        autoEntryProfile = null
        silentAutoLogin = false
        autoLoginFailure = null
        storageMessage = null
        postLoginStorageFailure = null
        state = reduceLoginState(state, LoginEvent.Logout)
        // 退出后桌面小组件不能继续展示上一个账号的课表。
        scope.launch {
            try {
                authentication.join()
                val report = previousCleanup ?: runtime.cleanup(account,
                    if (fullWipe) team.bjtuss.bjtuselfservice.shared.cleanup.CleanupOperation.ALL_LOCAL_DATA
                    else team.bjtuss.bjtuselfservice.shared.cleanup.CleanupOperation.SIGN_OUT)
                val failures = report.failureLabels
                storageMessage = failures.takeIf(List<String>::isNotEmpty)
                    ?.joinToString(separator = "、", prefix = "会话已退出，但", postfix = "清除失败。")
            } finally {
                logoutCleanupPending = false
            }
        }
    }

    SideEffect {
        login.bindPreferences(
            provider = { appPreferences },
            updater = { transform -> onPreferencesChanged(appPreferences.transform()) },
        )
        runtime.currentAccount?.rebindCallbacks(
            onPreferencesChanged = onPreferencesChanged,
            onLogout = { accountScope -> logout(accountScope) },
            onPurgeLogout = { accountScope -> logout(accountScope, fullWipe = true) },
        )
        login.bindAccountPublisher { profile, entryLoggingIn, credentials ->
            bindAuthenticatedSession(
                runtime = runtime,
                profile = profile,
                entryLoggingIn = entryLoggingIn,
                transport = transport.value,
                loginProtocol = protocol.value,
                cacheStore = cacheStore,
                platform = platform,
                appPreferences = appPreferences,
                onPreferencesChanged = onPreferencesChanged,
                securityCoordinator = securityCoordinator,
                captchaRecognizer = captchaRecognizer,
                username = credentials.username,
                password = credentials.password,
                fileGateway = fileGateway,
                playbackRecovery = playbackRecovery,
                directoryGateway = directoryGateway,
                systemCalendarGateway = systemCalendarGateway,
                onLogout = { accountScope -> logout(accountScope) },
                onPurgeLogout = { accountScope -> logout(accountScope, fullWipe = true) },
                initialAutomaticUpdateChecked = login.automaticUpdateCheckCompleted,
            )
        }
        login.startOnce {
            if (!preparePendingCleanup()) { storageReady = true; return@startOnce }
            val restored = securityCoordinator.restore()
            currentCoroutineContext().ensureActive()
            val restoredCredentials = when (restored) {
                CredentialRestoreResult.Empty,
                CredentialRestoreResult.Unavailable,
                -> null
                CredentialRestoreResult.Failed -> {
                    storageMessage = "无法读取已保存的登录信息，已恢复为手动登录。"
                    null
                }
                is CredentialRestoreResult.Restored -> {
                    username = restored.credentials.username
                    password = restored.credentials.password
                    rememberCredentials = true
                    restored.credentials
                }
            }
            when (cacheStoreHandle.state) {
                CacheOpenState.RECOVERED_AFTER_RESET -> {
                    storageMessage = "本地缓存损坏，已安全重建。"
                }
                CacheOpenState.MIGRATED_TO_ENCRYPTED -> {
                    storageMessage = "本地缓存已升级为加密格式，请重新同步离线数据和设置。"
                }
                CacheOpenState.UNAVAILABLE -> {
                    storageMessage = "本地数据暂时无法读取，原文件已保留。"
                }
                CacheOpenState.OPENED -> Unit
            }
            storageReady = true

            if (restoredCredentials != null) {
                // 这个账号之前登录过：跳过登录页直接进主界面，顶栏先显示“登录中”。
                autoEntryProfile = runCatching {
                    cacheStore.cachedProfile(restoredCredentials.username)
                }.getOrNull()
                silentAutoLogin = autoEntryProfile != null
                autoEntryProfile?.let { login.publishAccount(it, entryLoggingIn = true, credentials = restoredCredentials) }
                performAutomaticLogin(restoredCredentials, persistCredentials = true)
            }
        }
    }
    val runtimeSession by runtime.session.collectAsState()
    val homeCacheReady = runtimeSession?.syncTasks?.homeCacheReady?.collectAsState()?.value ?: true

    // 静默入场只显示一份完整的本地首页。读取期间沿用凭据恢复阶段的启动背景。
    if (!storageReady || !homeCacheReady) return

    val signedIn = state as? LoginState.SignedIn
    // 静默入场：自动登录完成前，用缓存档案先把主界面渲染出来。
    val shellProfile = signedIn?.profile ?: autoEntryProfile
    if (shellProfile != null && protocol.isInitialized() && runtimeSession != null) {
        val authenticatedSession = checkNotNull(runtimeSession)
        // 只有明确的鉴权失效才弹窗；连接类失败已由 performAutomaticLogin 直接切离线模式。
        val failure = autoLoginFailure
        if (failure != null && autoEntryProfile != null) {
            AppleAlert(
                title = "需要重新登录",
                message = when (failure.reason) {
                    LoginFailure.ACCOUNT_REJECTED ->
                        "学校返回学号或密码错误。为避免重复提交密码，已停止自动登录。\n\n" +
                            "你可以先查看离线数据，或前往登录页检查账号密码。"
                    LoginFailure.CAPTCHA_REJECTED,
                    LoginFailure.CAPTCHA_RECOGNITION_FAILED ->
                        "学校要求输入验证码，自动登录无法继续。\n\n" +
                            "你可以先查看离线数据，或前往登录页手动输入验证码。"
                    LoginFailure.SESSION_EXPIRED ->
                        "登录会话已失效，需要重新登录。\n\n" +
                            "你可以先查看离线数据，或前往登录页重新登录。"
                    else ->
                        "自动登录未完成。\n\n" +
                            "你可以先查看离线数据，或前往登录页重新登录。"
                },
                actions = listOf(
                    AppleAlertAction(
                        label = "先看离线数据",
                        role = AppleAlertRole.Cancel,
                        onClick = ::continueOfflineAfterAutomaticFailure,
                    ),
                    AppleAlertAction("重新登录", onClick = ::returnToLoginFromShell),
                ),
                // 点外部/返回键与「先看离线数据」一致：只关弹窗，保留会话与缓存。
                onDismissRequest = ::continueOfflineAfterAutomaticFailure,
            )
        }
        SideEffect {
            authenticatedSession.returnToLogin = ::returnToLoginFromShell
            onAuthenticatedSessionChanged(authenticatedSession)
        }
        if (nativeTabBarEnabled) {
            // M17 原生 tab 壳：一级入口各由宿主的一个独立 Compose 目的地承载。
            // 宿主只保留登录页与会话来源，这里不再渲染共享壳层，否则两份壳层并存
            // （双份聚合同步副作用 + 自绘底栏与系统玻璃 TabBar 叠在一起）。
            Spacer(modifier = Modifier.fillMaxSize())
        } else {
            AuthenticatedAppShell(
                session = authenticatedSession,
                platform = platform,
                windowClass = windowClass,
                appCommandBus = appCommandBus,
                nativeNavigationEnabled = nativeNavigationEnabled,
                nativeHostState = nativeHostState,
                onOpenNativeRoute = { routeId ->
                    // Android 从当前仍可交互的壳交接会话，再启动原生页面。后台恢复或旧宿主
                    // 延迟清理后不能只依赖上一次重组的 SideEffect，否则详情页会读到 null 并立即退出。
                    if (platform.family == PlatformFamily.Android) {
                        onAuthenticatedSessionChanged(authenticatedSession)
                    }
                    onOpenNativeRoute(routeId)
                },
                onOpenExternalUrl = onOpenExternalUrl,
            )
        }
        postLoginStorageFailure?.let { message ->
            AppleAlert(
                title = "登录信息未保存",
                message = message,
                actions = listOf(AppleAlertAction("知道了") { postLoginStorageFailure = null }),
                onDismissRequest = { postLoginStorageFailure = null },
            )
        }
        return
    }

    val updateCheckState by login.updateCoordinator.state.collectAsState()
    var versionInfoSheetVisible by remember { mutableStateOf(false) }
    var updateSourceSaveFailed by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val startManualUpdateCheck: () -> Unit = {
        scope.launch { login.updateCoordinator.checkForUpdate(silentOnMiss = false) }
    }

    LaunchedEffect(storageReady, logoutCleanupPending) {
        if (storageReady && !logoutCleanupPending && !runtime.cleanupBlocksLogin) {
            login.updateCoordinator.checkForUpdate(silentOnMiss = true)
        }
    }

    val loginContent = @Composable {
        LoginScreen(
            platform = platform,
            windowClass = windowClass,
            state = state,
            username = username,
            password = password,
            canRememberCredentials = securityCoordinator.canStoreCredentials,
            rememberCredentials = rememberCredentials,
            storageReady = storageReady && !logoutCleanupPending,
            storageMessage = storageMessage,
            automationMessage = automationMessage,
            onUsernameChange = { username = it },
            onPasswordChange = { password = it },
            onRememberCredentialsChange = { enabled ->
                rememberCredentials = enabled
                login.launch {
                    if (!securityCoordinator.setRememberCredentials(enabled)) {
                        storageMessage = if (enabled) {
                            "无法更新系统安全存储设置。"
                        } else {
                            "已取消保存，但系统安全存储清除失败。"
                        }
                    }
                }
            },
            onLogin = ::startAutomaticLogin,
            checkingUpdate = updateCheckState is UpdateCheckState.Checking,
            onOpenVersionInfo = {
                updateSourceSaveFailed = false
                versionInfoSheetVisible = true
            },
            onCheckUpdate = startManualUpdateCheck,
            onOpenRepository = uriHandler::openUri,
        )
    }

    fun dismissFallbackChallenge() {
        // Treat abandoning a partially authenticated CAS challenge exactly like
        // logout: block another login until server, WebView, and vault cleanup ends.
        logout(accountScope = "")
    }

    val fallbackChallenge = manualDialogChallenge
    if (fallbackChallenge != null) {
        AppleSheetOrAlert(
            onDismissRequest = ::dismissFallbackChallenge,
            title = "请输入验证码",
            confirmLabel = if (state is LoginState.SubmittingCredentials) "正在登录…" else "继续登录",
            confirmEnabled = captchaAnswer.isNotBlank() &&
                state !is LoginState.SubmittingCredentials &&
                state !is LoginState.CheckingSession,
            onConfirm = { submitManualCaptcha(fallbackChallenge) },
            dismissLabel = "修改账号和密码",
            dismissEnabled = state !is LoginState.SubmittingCredentials &&
                state !is LoginState.CheckingSession,
            needsFullHeight = true,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "学校要求验证码，请根据图片手动输入后继续登录。" +
                        "验证码不代表账号密码一定有误；如需修改，可返回登录页检查。",
                )
                manualDialogMessage?.let { message ->
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                CaptchaBlock(
                    challenge = fallbackChallenge,
                    loading = state is LoginState.CheckingSession,
                    answer = captchaAnswer,
                    enabled = state !is LoginState.SubmittingCredentials &&
                        state !is LoginState.CheckingSession,
                    onAnswerChange = { captchaAnswer = it },
                    onRefresh = ::refreshManualChallenge,
                    onSubmit = { submitManualCaptcha(fallbackChallenge) },
                )
            }
        }
    }
    if (versionInfoSheetVisible) {
        AppleSheet(
            onDismissRequest = {
                versionInfoSheetVisible = false
                updateSourceSaveFailed = false
            },
            title = "版本与项目",
        ) {
            val sheetScroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .sheetBodyScroll(sheetScroll)
                    .sheetScrollContentPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (updateSourceSaveFailed) {
                    Text(
                        text = "更新源设置保存失败，请重试。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                VersionAndProjectContent(
                    systemVersion = platform.displayName,
                    updateSource = appPreferences.updateSource,
                    checking = updateCheckState is UpdateCheckState.Checking,
                    onUpdateSource = { source ->
                        if (updateCheckState !is UpdateCheckState.Checking) {
                            val saved = onPreferencesChanged(appPreferences.copy(updateSource = source))
                            updateSourceSaveFailed = !saved
                            if (saved) login.updateCoordinator.dismissUpdateCheck()
                        }
                    },
                    onCheckUpdate = {
                        versionInfoSheetVisible = false
                        updateSourceSaveFailed = false
                        startManualUpdateCheck()
                    },
                    onOpenUri = uriHandler::openUri,
                )
            }
        }
    }
    if (fallbackChallenge == null && !versionInfoSheetVisible) {
        AppUpdateResultDialog(
            check = updateCheckState,
            onDismiss = login.updateCoordinator::dismissUpdateCheck,
            onPostpone = login.updateCoordinator::postponeUpdate,
        )
    }

    if (platform.family == PlatformFamily.MacOS) {
        // macOS：右键输入框用 AWT JPopupMenu 渲染原生样式菜单（剪切/拷贝/粘贴/全选）。
        ProvideNativeTextContextMenu { loginContent() }
    } else {
        loginContent()
    }
}
@Composable
fun LoginScreen(
    platform: PlatformInfo,
    windowClass: WindowClass,
    state: LoginState,
    username: String,
    password: String,
    canRememberCredentials: Boolean,
    rememberCredentials: Boolean,
    storageReady: Boolean,
    storageMessage: String?,
    automationMessage: String?,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onRememberCredentialsChange: (Boolean) -> Unit,
    onLogin: () -> Unit,
    checkingUpdate: Boolean = false,
    onOpenVersionInfo: () -> Unit = {},
    onCheckUpdate: () -> Unit = {},
    onOpenRepository: (String) -> Unit = {},
) {
    val scroll = rememberScrollState()
    val focusManager = LocalFocusManager.current
    val busy = !storageReady ||
        state is LoginState.CheckingSession ||
        state is LoginState.SubmittingCredentials ||
        state is LoginState.LinkingAcademicSystem
    val dismissKeyboardModifier = Modifier.pointerInput(Unit) {
        detectTapGestures {
            focusManager.clearFocus(force = true)
            dismissPlatformKeyboard()
        }
    }
    LaunchedEffect(busy) {
        if (busy) {
            // 登录开始后不再保留输入阶段由键盘/BringIntoView 推动的滚动偏移。
            // iOS 的原生 UITextField 位于 Compose 滚动层中；若加载态仍允许回弹，
            // 上拉时会移动互操作层并短暂露出黑色合成底层，看起来像假键盘。
            focusManager.clearFocus(force = true)
            dismissPlatformKeyboard()
            scroll.scrollTo(0)
        }
    }
    if (windowClass == WindowClass.Expanded) {
        val leftScroll = rememberScrollState()
        Row(
            modifier = Modifier
                .fillMaxSize()
                .platformLoginKeyboardAvoidance(enabled = !busy)
                .then(dismissKeyboardModifier)
                .padding(32.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(2f)
                    .verticalScroll(leftScroll)
                    .desktopTouchScroll(leftScroll),
            ) {
                LoginIntroduction(platform, windowClass, Modifier.fillMaxWidth())
                Spacer(Modifier.height(16.dp))
                LoginAboutAndUpdateActions(
                    checkingUpdate = checkingUpdate,
                    onOpenVersionInfo = onOpenVersionInfo,
                    onCheckUpdate = onCheckUpdate,
                    onOpenRepository = onOpenRepository,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                )
            }
            LoginCard(
                compact = false,
                state = state,
                username = username,
                password = password,
                canRememberCredentials = canRememberCredentials,
                rememberCredentials = rememberCredentials,
                storageReady = storageReady,
                storageMessage = storageMessage,
                automationMessage = automationMessage,
                onUsernameChange = onUsernameChange,
                onPasswordChange = onPasswordChange,
                onRememberCredentialsChange = onRememberCredentialsChange,
                onLogin = onLogin,
                modifier = Modifier
                    .weight(3f)
                    .heightIn(max = 760.dp)
                    .verticalScroll(scroll, enabled = !busy)
                    .desktopTouchScroll(scroll, enabled = !busy),
            )
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .platformLoginKeyboardAvoidance(enabled = !busy)
                .then(dismissKeyboardModifier)
                .verticalScroll(scroll, enabled = !busy)
                .desktopTouchScroll(scroll, enabled = !busy)
                // iOS 宿主已全屏延伸到状态栏后方；这里补回状态栏内边距，
                // 保持与此前“宿主位于状态栏下方”一致的居中布局。Android 维持原状。
                .then(
                    if (platform.family == PlatformFamily.IOS) {
                        Modifier.statusBarsPadding()
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.height(16.dp))
            LoginIntroduction(platform, windowClass, Modifier.fillMaxWidth())
            Spacer(Modifier.height(20.dp))
            LoginCard(
                compact = true,
                state = state,
                username = username,
                password = password,
                canRememberCredentials = canRememberCredentials,
                rememberCredentials = rememberCredentials,
                storageReady = storageReady,
                storageMessage = storageMessage,
                automationMessage = automationMessage,
                onUsernameChange = onUsernameChange,
                onPasswordChange = onPasswordChange,
                onRememberCredentialsChange = onRememberCredentialsChange,
                onLogin = onLogin,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            LoginAboutAndUpdateActions(
                checkingUpdate = checkingUpdate,
                onOpenVersionInfo = onOpenVersionInfo,
                onCheckUpdate = onCheckUpdate,
                onOpenRepository = onOpenRepository,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.bottomSystemBars))
        }
    }
}

/**
 * 登录页的版本/检查更新与仓库链接：**固定两行**，不参与自动换行。
 *
 * 之前用 `FlowRow` 把四个按钮排在一起，「正在检查更新…」比「检查更新」宽一截，
 * 一换标签就让后两个链接掉到第二行——用户看到的就是“一会儿一行、一会儿两行”。
 * 现在第一行固定放版本与检查更新（按钮宽度按文字自适应），第二行固定放仓库链接，
 * 因此无论检查更新处于哪个状态，行数与位置都不变。
 */
@Composable
internal fun LoginAboutAndUpdateActions(
    checkingUpdate: Boolean,
    onOpenVersionInfo: () -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenRepository: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onOpenVersionInfo,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("版本 v${AppUpdateChecker.CURRENT_VERSION}", maxLines = 1)
            }
            OutlinedButton(
                onClick = onCheckUpdate,
                enabled = !checkingUpdate,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                // 两种文案都占同一个最小宽度：更短的「检查更新」不会把这一行缩窄。
                Text(
                    if (checkingUpdate) "正在检查更新…" else "检查更新",
                    maxLines = 1,
                    modifier = Modifier.widthIn(min = 96.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = { onOpenRepository("https://github.com/${AppUpdateChecker.REPO}") },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(RepositoryBrandIcons.GitHub, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("GitHub")
            }
            TextButton(
                onClick = { onOpenRepository("https://gitee.com/${AppUpdateChecker.GITEE_REPO}") },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(RepositoryBrandIcons.Gitee, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Gitee")
            }
        }
    }
}

@Composable
private fun LoginIntroduction(
    platform: PlatformInfo,
    windowClass: WindowClass,
    modifier: Modifier,
) {
    val compact = windowClass != WindowClass.Expanded
    Column(
        modifier = modifier.padding(
            horizontal = if (compact) 4.dp else 8.dp,
            vertical = if (compact) 8.dp else 16.dp,
        ),
    ) {
        if (compact) {
            // 窄屏：图案贴在标题右侧，填补标题右边的空白。
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "交大自由行",
                    fontSize = 34.sp,
                    lineHeight = 40.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Spacer(Modifier.width(8.dp))
                LoginExpressiveMark(Modifier.size(width = 80.dp, height = 64.dp))
            }
        } else {
            // 先 padding 后 size：保证画布坐标与 80×64 设计稿一致，贴纸不因底部留白而错位。
            LoginExpressiveMark(Modifier.padding(bottom = 10.dp).size(width = 80.dp, height = 64.dp))
            Text(
                "交大自由行",
                fontSize = 44.sp,
                lineHeight = 52.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.semantics { heading() },
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "KMP Refreshed",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 登录页的 MD3 Expressive 形状标识（参考 `ExpressiveDetailPane.EmptyStateMark` 的克制画法）：
 * 一枚大的 `Cookie12Sided` 饼干纸片为主体，中央是 App 的吉祥物（取自启动图标、去掉方形底色
 * 的透明底素材 `app_mark`），右上叠一枚 `Sunny` 贴纸、右下叠一枚 `Clover4Leaf` 贴纸，
 * 右侧再配两粒小圆点。
 *
 * - 吉祥物本身是固定色插画，纸片底色取 `primaryContainer` 随色卡变化：交大蓝、莫奈壁纸取色、
 *   纯黑 OLED 下吉祥物都浮在同一层“当前配色的饼干”上；
 * - 纯装饰：`clearAndSetSemantics` 对读屏隐藏，也不拦截任何点按，不影响登录功能。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoginExpressiveMark(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val cookie = MaterialShapes.Cookie12Sided.toPath()
    val sunny = MaterialShapes.Sunny.toPath()
    val clover = MaterialShapes.Clover4Leaf.toPath()
    // 吉祥物素材：256×256 透明底 PNG（composeResources/drawable/app_mark.png）。
    val mascot = imageResource(Res.drawable.app_mark)
    Canvas(modifier.clearAndSetSemantics {}) {
        val cookieEdge = 60.dp.toPx()
        val stickerEdge = 22.dp.toPx()
        val cloverEdge = 16.dp.toPx()
        val cookieTop = 4.dp.toPx()
        // 主纸片：饼干形，占图案主体。
        translate(0f, cookieTop) {
            scale(cookieEdge, cookieEdge, pivot = Offset.Zero) { drawPath(cookie, colors.primaryContainer) }
        }
        // 吉祥物端端正正画在饼干正中间：以饼干（x 0..cookieEdge、y cookieTop..+cookieEdge）
        // 的中心为基准，而不是 80×64 画布的中心——画布右侧还有贴纸和小圆点，
        // 按画布居中会让吉祥物整体偏右、看起来“歪着放”。
        val markEdge = cookieEdge * 0.82f
        drawImage(
            image = mascot,
            dstOffset = IntOffset(
                ((cookieEdge - markEdge) / 2f).roundToInt(),
                (cookieTop + (cookieEdge - markEdge) / 2f).roundToInt(),
            ),
            dstSize = IntSize(markEdge.roundToInt(), markEdge.roundToInt()),
            filterQuality = FilterQuality.High,
        )
        // Sunny 贴纸右上，轻微叠在饼干右上角，像贴上去的。
        translate(cookieEdge - stickerEdge * 0.3f, 0f) {
            scale(stickerEdge, stickerEdge, pivot = Offset.Zero) { drawPath(sunny, colors.secondaryContainer) }
        }
        // Clover 贴纸右下，轻叠饼干右下角。
        translate(cookieEdge - cloverEdge * 0.15f, size.height - cloverEdge - 2.dp.toPx()) {
            scale(cloverEdge, cloverEdge, pivot = Offset.Zero) { drawPath(clover, colors.tertiaryContainer) }
        }
        drawCircle(
            colors.primary.copy(alpha = 0.55f),
            radius = 2.dp.toPx(),
            center = Offset(size.width - 3.dp.toPx(), stickerEdge + 8.dp.toPx()),
        )
        drawCircle(
            colors.primary.copy(alpha = 0.35f),
            radius = 1.6.dp.toPx(),
            center = Offset(size.width - 9.dp.toPx(), stickerEdge + 16.dp.toPx()),
        )
    }
}

/**
 * 自绘的小眼睛图标（不引入 material-icons 依赖）。[visible] 为 true 表示眼睛睁开
 * （密码可见），false 表示带斜线的闭眼（密码隐藏）。
 */
@Composable
private fun PasswordVisibilityIcon(visible: Boolean, tint: Color) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.08f, cap = StrokeCap.Round)
        // 眼睛外轮廓（杏仁形）
        drawOval(
            color = tint,
            topLeft = Offset(w * 0.08f, h * 0.22f),
            size = Size(w * 0.84f, h * 0.56f),
            style = stroke,
        )
        // 瞳孔
        drawCircle(
            color = tint,
            radius = w * 0.13f,
            center = Offset(w / 2f, h / 2f),
        )
        if (!visible) {
            // 隐藏：画一条左上到右下的斜线
            drawLine(
                color = tint,
                start = Offset(w * 0.16f, h * 0.16f),
                end = Offset(w * 0.84f, h * 0.84f),
                strokeWidth = w * 0.09f,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun LoginCard(
    compact: Boolean,
    state: LoginState,
    username: String,
    password: String,
    canRememberCredentials: Boolean,
    rememberCredentials: Boolean,
    storageReady: Boolean,
    storageMessage: String?,
    automationMessage: String?,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onRememberCredentialsChange: (Boolean) -> Unit,
    onLogin: () -> Unit,
    modifier: Modifier,
) {
    val busy = !storageReady ||
        state is LoginState.CheckingSession ||
        state is LoginState.SubmittingCredentials ||
        state is LoginState.LinkingAcademicSystem
    val canLogin = username.isNotBlank() && password.isNotBlank() && !busy

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(if (compact) 24.dp else 28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.contentCard),
    ) {
        Column(
            modifier = Modifier.padding(if (compact) 18.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp),
        ) {
            Text("登录", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "输入学号和密码。学校要求验证码时，请看图手动输入。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (automationMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ProgressRow(
                        message = automationMessage,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }

            storageMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            PlatformCredentialFields(
                username = username,
                password = password,
                enabled = !busy,
                onUsernameChange = onUsernameChange,
                onPasswordChange = onPasswordChange,
                onPasswordImeAction = {
                    dismissPlatformKeyboard()
                    if (canLogin) onLogin()
                },
                modifier = Modifier.fillMaxWidth(),
            )

            if (canRememberCredentials) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .expressiveToggle(
                            value = rememberCredentials,
                            shape = MaterialTheme.shapes.medium,
                            enabled = !busy,
                            role = Role.Checkbox,
                            onValueChange = onRememberCredentialsChange,
                        )
                        .semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = rememberCredentials,
                        onCheckedChange = null,
                        enabled = !busy,
                    )
                    Text(
                        "在此设备上安全保存登录信息",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            Button(
                onClick = onLogin,
                enabled = canLogin,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
            ) {
                Text(if (busy) "正在登录…" else "登录")
            }

            when (state) {
                LoginState.CheckingSession -> Unit
                LoginState.SubmittingCredentials -> Unit
                is LoginState.LinkingAcademicSystem -> ProgressRow("MIS 已通过，正在连接教务系统…")
                is LoginState.Failed -> ErrorMessage(state.reason)
                is LoginState.SignedIn -> Unit
                else -> Unit
            }
        }
    }
}

/** Android 以及原生 macOS helper 不可用时的 Compose 回退。 */
@Composable
internal fun ComposeCredentialFields(
    username: String,
    password: String,
    enabled: Boolean,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onPasswordImeAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var passwordVisible by remember { mutableStateOf(false) }
    val passwordFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        OutlinedTextField(
            value = username,
            onValueChange = onUsernameChange,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().credentialFieldKeyboardAvoidance(),
            label = { Text("学号") },
            singleLine = true,
            keyboardOptions = usernameKeyboardOptions().copy(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(
                onNext = { passwordFocusRequester.requestFocus() },
            ),
        )
        OutlinedTextField(
            value = password,
            onValueChange = onPasswordChange,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().focusRequester(passwordFocusRequester).credentialFieldKeyboardAvoidance(),
            label = { Text("密码") },
            singleLine = true,
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = if (showsPasswordVisibilityToggle) {
                {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        PasswordVisibilityIcon(
                            visible = passwordVisible,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                null
            },
            keyboardOptions = passwordKeyboardOptions().copy(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(
                onGo = {
                    focusManager.clearFocus(force = true)
                    onPasswordImeAction()
                },
            ),
        )
    }
}

@Composable
private fun CaptchaBlock(
    challenge: CaptchaChallenge?,
    loading: Boolean,
    answer: String,
    enabled: Boolean,
    onAnswerChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onSubmit: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val bitmap = remember(challenge?.imageBytes) {
        try {
            challenge?.imageBytes?.decodeToImageBitmap()
        } catch (_: Exception) {
            null
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                // 验证码本体约 130×42；区域常驻占位，加载完成前显示进度而非空白。
                modifier = Modifier
                    .width(150.dp)
                    .height(52.dp),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.controlSurface,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    when {
                        loading -> CircularProgressIndicator(
                            modifier = Modifier.width(22.dp).height(22.dp),
                            strokeWidth = 2.dp,
                        )
                        bitmap != null -> Image(
                            bitmap = bitmap,
                            contentDescription = "验证码图片",
                            modifier = Modifier.fillMaxSize().padding(4.dp),
                            // Fit 保留像素比例，避免 FillBounds 拉糊。
                            contentScale = ContentScale.Fit,
                        )
                        else -> Text("点击刷新获取", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            FilledTonalButton(
                onClick = {
                    focusManager.clearFocus(force = true)
                    dismissPlatformKeyboard()
                    onRefresh()
                },
                enabled = enabled,
            ) {
                Text("换一张")
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val dark = isSystemInDarkTheme()
            val fieldContainer = if (dark) Color(0xFF23262C) else Color(0xFFF1F3F8)
            val fieldText = if (dark) Color(0xFFF1F1F4) else Color(0xFF1A1B1F)
            val fieldOutline = if (dark) Color(0xFF8E939D) else Color(0xFF7A818C)
            OutlinedTextField(
                value = answer,
                onValueChange = onAnswerChange,
                enabled = enabled,
                modifier = Modifier.weight(1f).height(56.dp),
                placeholder = { Text("验证码答案") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = fieldText,
                    unfocusedTextColor = fieldText,
                    disabledTextColor = fieldText.copy(alpha = 0.55f),
                    focusedContainerColor = fieldContainer,
                    unfocusedContainerColor = fieldContainer,
                    disabledContainerColor = fieldContainer.copy(alpha = 0.55f),
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = fieldOutline,
                    disabledBorderColor = fieldOutline.copy(alpha = 0.55f),
                    focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    disabledPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    cursorColor = MaterialTheme.colorScheme.primary,
                ),
                keyboardOptions = KeyboardOptions(
                    // 旧 CAS 是算式验证码；统一身份认证的验证码含字母。
                    keyboardType = if (challenge?.autoRecognizable == false) KeyboardType.Ascii else KeyboardType.Number,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(
                    onGo = {
                        focusManager.clearFocus(force = true)
                        dismissPlatformKeyboard()
                        if (enabled && answer.isNotBlank()) onSubmit()
                    },
                ),
            )
        }
    }
}

@Composable
private fun ProgressRow(message: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(modifier = Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
        Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ErrorMessage(reason: LoginFailure) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            loginFailureMessage(reason),
            modifier = Modifier.padding(14.dp),
            color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private fun loginFailureMessage(reason: LoginFailure): String = when (reason) {
    LoginFailure.INVALID_CREDENTIALS -> "请完整填写学号和密码。"
    LoginFailure.ACCOUNT_REJECTED -> "学号或密码错误，请检查后重试。"
    LoginFailure.CAPTCHA_REJECTED -> "登录未通过，请手动输入当前验证码。"
    LoginFailure.CAPTCHA_RECOGNITION_FAILED -> "学校要求输入验证码，请看图手动输入。"
    LoginFailure.SESSION_EXPIRED -> "检测到旧会话，但缺少可恢复资料。请清除会话后重试。"
    LoginFailure.MALFORMED_RESPONSE -> "学校页面结构已变化，暂时无法继续登录。"
    LoginFailure.NETWORK -> "无法连接学校登录服务，请检查网络后重试。"
    LoginFailure.ACADEMIC_LINK_FAILED -> "MIS 已登录，但教务系统连接失败。"
}
