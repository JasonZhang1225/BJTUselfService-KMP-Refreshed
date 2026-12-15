package team.bjtuss.bjtuselfservice.windows.update

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppUpdateDownloadHost
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppUpdateDownloadPrompt
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppUpdateDownloadUi
import team.bjtuss.bjtuselfservice.shared.feature.settings.LocalAppUpdateDownloadHost
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.update.DesktopInstallerDownloader
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource

private val WINDOWS_UPDATE_PLATFORM = PlatformInfo(PlatformFamily.MacOS, "Windows", isWindows = true)
private val UPDATE_TAG_PATTERN = Regex("[A-Za-z0-9._-]+")

private data class ReadyInstaller(val tag: String, val source: UpdateSource, val file: File)

/**
 * Windows 端应用内更新状态：提供共享更新弹窗的 [AppUpdateDownloadHost]，
 * 已安装版走应用内下载 / MSI 安装，源码运行或非安装版自动回退为浏览器下载安装包。
 */
internal class WindowsAppUpdateDownloads internal constructor(
    private val updater: WindowsMsiUpdater,
    private val platform: PlatformInfo,
    private val scope: CoroutineScope,
    private val onBeforeExit: () -> Unit,
    providedDownloader: DesktopInstallerDownloader?,
) {
    constructor(
        updater: WindowsMsiUpdater = WindowsMsiUpdater(),
        onBeforeExit: () -> Unit = {},
    ) : this(
        updater = updater,
        platform = WINDOWS_UPDATE_PLATFORM,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        onBeforeExit = onBeforeExit,
        providedDownloader = null,
    )

    private val settlement = if (updater.supported) updater.settleUpdateDownloads() else UpdateSettlement(null, null)
    private val pendingFailure = MutableStateFlow(settlement.failure)
    private val ready = MutableStateFlow(
        settlement.ready?.let { state ->
            val file = updater.readyFile(state.tag)
            if (file.isFile) ReadyInstaller(state.tag, state.source, file) else null
        },
    )
    private val active = MutableStateFlow<AppUpdateDownloadPrompt?>(null)
    private var transfer: Job? = null
    private var installStarted = false
    private val downloaderDelegate = lazy {
        providedDownloader ?: DesktopInstallerDownloader(
            updater.updateDirectory,
            platform,
            updater::isValidInstaller,
        )
    }
    private val downloader: DesktopInstallerDownloader get() = downloaderDelegate.value

    val installedBuildSupported: Boolean get() = updater.supported

    fun close() {
        transfer?.cancel()
        scope.cancel()
        if (downloaderDelegate.isInitialized()) downloaderDelegate.value.close()
    }

    @Composable
    fun promptFor(release: AppUpdateChecker.Release?): AppUpdateDownloadPrompt? {
        val current = active.collectAsState().value
        val failure = pendingFailure.collectAsState().value
        val downloaded = ready.collectAsState().value
        if (current != null) return current
        if (!updater.supported) return null
        if (failure != null) {
            val matches = if (release != null) {
                failure.tag.isEmpty() || failure.tag == release.tagName
            } else {
                UPDATE_TAG_PATTERN.matches(failure.tag)
            }
            if (matches) {
                val shownRelease = release ?: releaseForTag(failure.tag)
                return AppUpdateDownloadPrompt(
                    shownRelease,
                    AppUpdateDownloadUi.Failed(
                        detail = failure.userMessage(),
                        onRetry = {
                            pendingFailure.value = null
                            val installer = downloaded?.takeIf { it.tag == shownRelease.tagName && it.file.isFile }
                            if (installer != null) install(installer, shownRelease) else start(shownRelease)
                        },
                        onClose = { pendingFailure.value = null },
                    ),
                )
            }
        }
        if (release == null) return null
        if (downloaded != null && downloaded.tag == release.tagName && downloaded.file.isFile) {
            return completedPrompt(downloaded, release)
        }
        return AppUpdateDownloadPrompt(release, AppUpdateDownloadUi.Available { start(release) })
    }

    private fun releaseForTag(tag: String): AppUpdateChecker.Release = AppUpdateChecker.Release(
        tagName = tag,
        htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases/tag/$tag",
        source = UpdateSource.GITHUB,
    )

    private fun start(release: AppUpdateChecker.Release) {
        if (!updater.supported) return
        if (transfer?.isCompleted == false) return
        pendingFailure.value = null
        installStarted = false
        active.value = AppUpdateDownloadPrompt(
            release,
            AppUpdateDownloadUi.Downloading(release.source, null, onCancel = ::cancel),
        )
        transfer = scope.launch {
            try {
                val result = downloader.download(release) { source, fraction, switchedSource ->
                    active.value = AppUpdateDownloadPrompt(
                        release,
                        AppUpdateDownloadUi.Downloading(source, fraction, switchedSource, onCancel = ::cancel),
                    )
                }
                when (result) {
                    is DesktopInstallerDownloader.Result.Failed -> failed(release, result.message)
                    is DesktopInstallerDownloader.Result.Complete -> {
                        updater.recordReadyInstaller(release.tagName, result.source)
                        val installer = ReadyInstaller(release.tagName, result.source, result.installer)
                        ready.value = installer
                        active.value = completedPrompt(installer, release)
                    }
                }
            } catch (cancelled: CancellationException) {
                if (active.value?.ui is AppUpdateDownloadUi.Downloading) active.value = null
                throw cancelled
            } finally {
                transfer = null
            }
        }
    }

    private fun cancel() {
        if (active.value?.ui is AppUpdateDownloadUi.Downloading) active.value = null
        transfer?.cancel()
        transfer = null
    }

    private fun completedPrompt(downloaded: ReadyInstaller, release: AppUpdateChecker.Release): AppUpdateDownloadPrompt =
        AppUpdateDownloadPrompt(
            release,
            AppUpdateDownloadUi.Complete(
                source = downloaded.source,
                onInstall = { install(downloaded, release) },
                detail = "安装包已下载，安装时将请求管理员权限并自动重启应用。",
                onClose = { active.value = null },
            ),
        )

    private fun install(downloaded: ReadyInstaller, release: AppUpdateChecker.Release) {
        if (!updater.supported) {
            failed(release, "当前不是安装版，无法在应用内安装更新。")
            return
        }
        if (installStarted) return
        if (!downloaded.file.isFile) {
            ready.value = null
            updater.forgetReadyInstaller()
            failed(release, "更新安装包已不存在，请重新下载。")
            return
        }
        if (!updater.isValidInstaller(downloaded.file)) {
            ready.value = null
            updater.forgetReadyInstaller(downloaded.tag)
            failed(release, "更新安装包校验失败，请重新下载后再安装。")
            return
        }
        when (val result = updater.startInstall(downloaded.tag, downloaded.file)) {
            is WindowsMsiUpdater.InstallResult.Started -> {
                installStarted = true
                onBeforeExit()
            }
            is WindowsMsiUpdater.InstallResult.Failed -> failed(release, result.message)
        }
    }

    private fun failed(release: AppUpdateChecker.Release, message: String) {
        active.value = AppUpdateDownloadPrompt(
            release,
            AppUpdateDownloadUi.Failed(
                detail = message,
                onRetry = { start(release) },
                onClose = { active.value = null },
            ),
        )
    }
}

@Composable
internal fun WindowsUpdateHost(downloads: WindowsAppUpdateDownloads, content: @Composable () -> Unit) {
    val host = remember(downloads) {
        AppUpdateDownloadHost { release -> downloads.promptFor(release) }
    }
    CompositionLocalProvider(LocalAppUpdateDownloadHost provides host, content = content)
}
