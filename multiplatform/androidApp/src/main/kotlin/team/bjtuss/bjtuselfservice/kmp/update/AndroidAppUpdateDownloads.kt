package team.bjtuss.bjtuselfservice.kmp.update

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import team.bjtuss.bjtuselfservice.kmp.BuildConfig
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppUpdateDownloadUi
import team.bjtuss.bjtuselfservice.shared.feature.settings.AndroidUpdateDownloadPrompt
import team.bjtuss.bjtuselfservice.shared.update.AndroidApkDownloader
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource

/** Application-owned state shared by login, the signed-in hosts, and the download service. */
class AndroidAppUpdateDownloads(private val application: Application) {
    private val settings = application.getSharedPreferences("app-update", Context.MODE_PRIVATE)
    private val directory = File(application.cacheDir, "app-updates")
    private var ready = restoreReady()
    private val automaticInstall = MutableStateFlow(ready != null && settings.getBoolean("auto-install", false))
    val automaticInstallPending = automaticInstall.asStateFlow()
    private val active = MutableStateFlow<AndroidUpdateDownloadPrompt?>(ready?.let { completedPrompt(it) })
    private var resumedHosts = 0
    private var waiting: AppUpdateChecker.Release? = null
    private val hotfix by lazy { AndroidHotfix(application) { source, tag -> downloader.findRelease(source, tag) } }
    init {
        AppUpdateChecker.installRunningAndroidPatch(hotfix.runningPatch())
    }

    private var requestedFix: HotfixOffer? = null
    private val initialRelease = MutableStateFlow<AppUpdateChecker.Release?>(null)
    private var transfer: Job? = null

    suspend fun checkTestFeed() {
        withContext(Dispatchers.IO) { hotfix.cleanupStaleFiles() }
        val release = HotfixSource.initialRelease(application) ?: return
        if (hotfix.offer(release) != null) initialRelease.value = release
    }

    private val downloader by lazy {
        AndroidApkDownloader(directory) { apk ->
            @Suppress("DEPRECATION")
            val archive = application.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)
            archive != null && archive.packageName == application.packageName &&
                archive.longVersionCode >= BuildConfig.VERSION_CODE
        }
    }

    @Composable
    fun promptFor(
        release: AppUpdateChecker.Release?,
        onDownloadStarted: () -> Unit,
    ): AndroidUpdateDownloadPrompt? = active.collectAsState().value ?: (release ?: initialRelease.collectAsState().value)?.let {
        val downloaded = ready?.takeIf { downloaded -> downloaded.tag == it.tagName }
        val offer = selectHotfixOffer(it, AppUpdateChecker.runningAndroidPatch?.tag, hotfix::offer)
        if (downloaded != null && offer?.revoke != true) completedPrompt(downloaded, it) else {
            val quickFix: (() -> Unit)? = offer?.let { patch ->
                { start(it, fix = patch) }
            }
            val withdrawalTag = offer?.takeIf { fix -> fix.revoke }?.release?.tagName
            val available = AppUpdateDownloadUi.Available(quickFix, withdrawalTag, installerReady = downloaded != null) {
                if (downloaded != null) openInstaller(downloaded.tag) else start(it, onDownloadStarted)
            }
            AndroidUpdateDownloadPrompt(it, available)
        }
    }

    fun hostResumed() { resumedHosts++ }

    fun hostPaused() { resumedHosts-- }

    fun openInstallerIfPending() {
        if (automaticInstall.value) ready?.let { openInstaller(it.tag) }
    }

    fun shouldRequestNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < 33 ||
            application.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED ||
            settings.getBoolean("asked-notifications", false)
        ) return false
        settings.edit().putBoolean("asked-notifications", true).apply()
        return true
    }

    private fun start(
        release: AppUpdateChecker.Release,
        onDownloadStarted: () -> Unit = {},
        fix: HotfixOffer? = null,
    ) {
        if (waiting != null || transfer?.isCompleted == false) return
        initialRelease.value = null
        requestedFix = fix
        waiting = release
        active.value = AndroidUpdateDownloadPrompt(
            fix?.release ?: release, AppUpdateDownloadUi.Downloading(release.source, null, onCancel = ::cancel),
        )
        try {
            application.startForegroundService(Intent(application, AndroidUpdateDownloadService::class.java))
        } catch (_: RuntimeException) {
            failToStart()
            return
        }
        onDownloadStarted()
    }

    fun failToStart() {
        val fix = requestedFix
        requestedFix = null
        takeRequest()?.let { failed(it, "系统未能启动后台下载，请回到 App 后重试。", fix) }
    }

    fun takeRequest(): AppUpdateChecker.Release? = waiting.also { waiting = null }

    suspend fun transfer(
        release: AppUpdateChecker.Release,
        notifyProgress: (UpdateSource, Float?) -> Unit,
    ) {
        transfer = currentCoroutineContext()[Job]
        val fix = requestedFix
        requestedFix = null
        try {
            if (fix != null) {
                val result = hotfix.install(fix) { downloadingFrom ->
                    val switched = downloadingFrom != release.source
                    active.value = AndroidUpdateDownloadPrompt(
                        fix.release, AppUpdateDownloadUi.Downloading(downloadingFrom, null, switched, ::cancel),
                    )
                    notifyProgress(downloadingFrom, null)
                }
                when (result) {
                    is HotfixInstallResult.Applied -> {
                        active.value = AndroidUpdateDownloadPrompt(
                            fix.release,
                            AppUpdateDownloadUi.Complete(
                                result.source,
                                detail = if (fix.revoke) "已确认撤回，下次启动将恢复安装包内的版本。"
                                    else "快速修复已就绪，下次完全退出并重新打开应用时生效。",
                            ) { active.value = null },
                        )
                    }
                    is HotfixInstallResult.Failed -> {
                        val message = hotfixFailureMessage(result, isTestSource = HotfixSource.testPrefix(release) != null)
                        if (HotfixSource.testPrefix(release) != null) {
                            failed(release, message, fix)
                        } else {
                            active.value = AndroidUpdateDownloadPrompt(
                                release,
                                AppUpdateDownloadUi.Failed(
                                    message,
                                    { start(release) },
                                    { active.value = null },
                                    fullInstallerFallback = true,
                                ),
                            )
                        }
                    }
                }
                return
            }
            val result = downloader.download(release) { source, fraction, switchedSource ->
                active.value = AndroidUpdateDownloadPrompt(
                    release, AppUpdateDownloadUi.Downloading(source, fraction, switchedSource, ::cancel),
                )
                notifyProgress(source, fraction)
            }
            when (result) {
                is AndroidApkDownloader.Result.Failed -> failed(release, result.message)
                is AndroidApkDownloader.Result.Complete -> {
                    val previous = ready
                    val downloaded = ReadyApk(release.tagName, result.source, result.apk)
                    ready = downloaded
                    settings.edit()
                        .putString("tag", downloaded.tag)
                        .putString("source", downloaded.source.name)
                        .putInt("base-build", BuildConfig.VERSION_CODE)
                        .putString("base-version", BuildConfig.VERSION_NAME)
                        .putBoolean("auto-install", true)
                        .apply()
                    if (previous != null && previous.file != downloaded.file) previous.file.delete()
                    active.value = completedPrompt(downloaded, release)
                    if (resumedHosts == 0) postUpdateReadyNotification(application, downloaded.tag)
                    automaticInstall.value = true
                }
            }
        } catch (cancelled: CancellationException) {
            if (cancelled is AndroidUpdateServiceInterrupted) {
                failed(release, cancelled.message.orEmpty(), fix)
            } else {
                active.value = null
            }
            throw cancelled
        } finally {
            transfer = null
        }
    }

    fun apkForInstall(tag: String): File? {
        val downloaded = readyFor(tag) ?: return null
        consumeAutomaticInstall()
        return downloaded.file
    }

    fun installUnavailable(tag: String, detail: String) {
        readyFor(tag)?.let { active.value = completedPrompt(it, detail = detail) }
    }

    private fun openInstaller(tag: String) {
        if (apkForInstall(tag) == null) return
        try {
            application.startActivity(AndroidUpdateInstallActivity.intent(application, tag).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: RuntimeException) {
            installUnavailable(tag, "暂时无法打开系统安装界面，请重试。")
        }
    }

    private fun consumeAutomaticInstall() {
        automaticInstall.value = false
        settings.edit().putBoolean("auto-install", false).apply()
        application.getSystemService(NotificationManager::class.java)?.cancel(UPDATE_READY_NOTIFICATION_ID)
    }

    private fun cancel() {
        if (takeRequest() != null) {
            requestedFix = null
            active.value = null
        } else transfer?.cancel()
    }

    private fun failed(release: AppUpdateChecker.Release, message: String, fix: HotfixOffer? = null) {
        active.value = AndroidUpdateDownloadPrompt(
            release, AppUpdateDownloadUi.Failed(message, { start(release, fix = fix) }, { active.value = null }),
        )
    }

    private fun completedPrompt(
        downloaded: ReadyApk,
        release: AppUpdateChecker.Release = AppUpdateChecker.Release(downloaded.tag, htmlUrl = "", source = downloaded.source),
        detail: String = "安装包已下载",
    ): AndroidUpdateDownloadPrompt = AndroidUpdateDownloadPrompt(
        release,
        AppUpdateDownloadUi.Complete(downloaded.source, { openInstaller(downloaded.tag) }, detail) {
            consumeAutomaticInstall()
            active.value = null
        },
    )

    private fun hotfixFailureMessage(
        failure: HotfixInstallResult.Failed,
        isTestSource: Boolean,
    ): String {
        if (isTestSource) {
            return when (failure.reason) {
                HotfixFailureReason.NETWORK -> "测试补丁下载失败，请检查网络后重新检查。"
                HotfixFailureReason.VERIFICATION -> "测试补丁校验未通过，已拒绝应用。"
                HotfixFailureReason.QUARANTINED -> "测试补丁已被本地保护停用，请重新检查。"
                HotfixFailureReason.CLEANUP_PENDING -> "上次撤回尚未完成清理，请重启应用后再试。"
                HotfixFailureReason.APPLY_TIMEOUT -> "测试补丁处理超时，本次序号不再重试。"
                HotfixFailureReason.APPLY_FAILED ->
                    if (failure.reserved) "测试补丁未能应用，本次序号不再重试。" else "测试补丁不可用，请重新检查。"
                HotfixFailureReason.PRECONDITION -> "测试补丁状态已变化，请重新检查。"
            }
        }
        return when (failure.reason) {
            HotfixFailureReason.NETWORK -> "快速修复下载失败。可改用完整安装包。"
            HotfixFailureReason.VERIFICATION -> "快速修复校验未通过，已拒绝应用。可改用完整安装包。"
            HotfixFailureReason.QUARANTINED -> "该快速修复已被本地保护停用，可改用完整安装包。"
            HotfixFailureReason.CLEANUP_PENDING -> "上次撤回尚未完成清理，请重启应用后再试，或改用完整安装包。"
            HotfixFailureReason.APPLY_TIMEOUT -> "快速修复处理超时，本次序号不再重试。可改用完整安装包。"
            HotfixFailureReason.APPLY_FAILED ->
                if (failure.reserved) "快速修复未能应用，本次序号不再重试。可改用完整安装包。"
                else "快速修复不可用。可改用完整安装包。"
            HotfixFailureReason.PRECONDITION -> "快速修复不可用。可改用完整安装包。"
        }
    }

    private fun readyFor(tag: String): ReadyApk? = ready?.takeIf { it.tag == tag }?.let {
        if (it.file.isFile) it else {
            ready = null
            if (active.value?.ui is AppUpdateDownloadUi.Complete) active.value = null
            consumeAutomaticInstall()
            null
        }
    }

    private fun restoreReady(): ReadyApk? {
        val tag = settings.getString("tag", null)?.takeIf { it.matches(Regex("[A-Za-z0-9._-]+")) } ?: return null
        val source = UpdateSource.fromSetting(settings.getString("source", null))
        val apk = File(directory, "ready/$tag.apk")
        if (settings.getInt("base-build", -1) != BuildConfig.VERSION_CODE ||
            settings.getString("base-version", null) != BuildConfig.VERSION_NAME
        ) {
            apk.delete()
            application.getSystemService(NotificationManager::class.java)?.cancel(UPDATE_READY_NOTIFICATION_ID)
            return null
        }
        return if (source != UpdateSource.AUTO && apk.isFile) ReadyApk(tag, source, apk) else null
    }

    private data class ReadyApk(val tag: String, val source: UpdateSource, val file: File)
}

internal class AndroidUpdateServiceInterrupted(message: String) : CancellationException(message)
