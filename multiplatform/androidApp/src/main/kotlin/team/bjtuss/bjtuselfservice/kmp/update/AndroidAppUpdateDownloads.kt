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
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    private var transfer: Job? = null
    private val downloader by lazy { AndroidApkDownloader(directory, ::acceptsPackage) }

    private fun acceptsPackage(apk: File): Boolean {
        @Suppress("DEPRECATION")
        val archive = application.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)
        return archive != null && archive.packageName == application.packageName &&
            archive.longVersionCode >= BuildConfig.VERSION_CODE
    }

    @Composable
    fun promptFor(
        release: AppUpdateChecker.Release?,
        onDownloadStarted: () -> Unit,
    ): AndroidUpdateDownloadPrompt? = active.collectAsState().value ?: release?.let {
        val downloaded = ready?.takeIf { downloaded -> downloaded.tag == it.tagName }
        if (downloaded != null) completedPrompt(downloaded, it) else {
            AndroidUpdateDownloadPrompt(it, AppUpdateDownloadUi.Available { start(it, onDownloadStarted) })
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

    private fun start(release: AppUpdateChecker.Release, onDownloadStarted: () -> Unit = {}) {
        if (waiting != null || transfer?.isCompleted == false) return
        waiting = release
        active.value = AndroidUpdateDownloadPrompt(
            release, AppUpdateDownloadUi.Downloading(release.source, null, onCancel = ::cancel),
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
        takeRequest()?.let { failed(it, "系统未能启动后台下载，请回到 App 后重试。") }
    }

    fun takeRequest(): AppUpdateChecker.Release? = waiting.also { waiting = null }

    suspend fun transfer(
        release: AppUpdateChecker.Release,
        notifyProgress: (UpdateSource, Float?) -> Unit,
    ) {
        transfer = currentCoroutineContext()[Job]
        try {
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
                    val downloaded = ReadyApk(release.tagName, result.source, result.apk, result.verifiedDigest)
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
                failed(release, cancelled.message.orEmpty())
            } else {
                active.value = null
            }
            throw cancelled
        } finally {
            transfer = null
        }
    }

    suspend fun apkForInstall(tag: String): File? {
        val downloaded = readyFor(tag) ?: return null
        consumeAutomaticInstall()
        val result = verifyCachedApk(
            downloaded.file, downloaded.inMemoryDigest, { downloader.publishedApkDigest(tag) }, ::acceptsPackage,
        )
        if (ready !== downloaded) return null
        when (result) {
            ApkVerification.Verified -> return downloaded.file
            ApkVerification.Unavailable -> installUnavailable(tag, "暂时无法从 GitHub 核对安装包，请联网后重试。")
            ApkVerification.Invalid -> {
                ready = null
                settings.edit().remove("tag").apply()
                downloaded.file.delete()
                val release = AppUpdateChecker.Release(tag, htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases/tag/$tag")
                failed(release, "安装包校验失败，请重新下载。")
            }
        }
        return null
    }

    fun installUnavailable(tag: String, detail: String) {
        readyFor(tag)?.let { active.value = completedPrompt(it, detail = detail) }
    }

    private fun openInstaller(tag: String) {
        if (readyFor(tag) == null) return
        consumeAutomaticInstall()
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
        if (takeRequest() != null) active.value = null else transfer?.cancel()
    }

    private fun failed(release: AppUpdateChecker.Release, message: String) {
        active.value = AndroidUpdateDownloadPrompt(
            release, AppUpdateDownloadUi.Failed(message, { start(release) }, { active.value = null }),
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

    private data class ReadyApk(val tag: String, val source: UpdateSource, val file: File, val inMemoryDigest: String? = null)
}

internal class AndroidUpdateServiceInterrupted(message: String) : CancellationException(message)
