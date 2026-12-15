package team.bjtuss.bjtuselfservice.desktop.update

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppUpdateDownloadHost
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppUpdateDownloadPrompt
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppUpdateDownloadUi
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.update.DesktopInstallerDownloader
import team.bjtuss.bjtuselfservice.shared.update.MACOS_INSTALL_FAILURE_MARKER
import team.bjtuss.bjtuselfservice.shared.update.MacosAppUpdate
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource
import team.bjtuss.bjtuselfservice.shared.update.appBundleOf
import team.bjtuss.bjtuselfservice.shared.update.clearUpdateDirectory
import team.bjtuss.bjtuselfservice.shared.update.takeMacosInstallFailure

private val MACOS_UPDATE_PLATFORM = PlatformInfo(PlatformFamily.MacOS, "macOS", isWindows = false)
private val RELEASE_TAG_PATTERN = Regex("[A-Za-z0-9._-]+")

/**
 * 识别当前是否从可写的 macOS `.app` 包运行：源码运行（没有 `jpackage.app-path`）、
 * App Translocation、挂载卷或标准用户无权写 `/Applications` 时返回 null，宿主回退为浏览器下载。
 */
fun desktopMacosAppUpdater(
    executablePath: String? = System.getProperty("jpackage.app-path"),
    isMacOS: Boolean = System.getProperty("os.name").orEmpty().lowercase().contains("mac"),
): MacosAppUpdate? {
    if (!isMacOS) return null
    val bundle = appBundleOf(executablePath ?: return null) ?: return null
    return MacosAppUpdate(bundle).takeIf { it.canReplace }
}

/**
 * 桌面宿主（macOS）的应用内更新状态机：下载 DMG → 静默挂载并暂存 `.app` → 提示「安装更新」→
 * 写入权限探测并启动脱离进程的换包脚本 → 回调退出旧应用并自动重启。
 * 启动时通过 [settleUpdateDownloads] 消费上次安装失败标记并清理缓存目录。
 */
class MacosAppUpdateDownloads(
    private val updater: MacosAppUpdate?,
    private val updateDirectory: File,
    private val scope: CoroutineScope,
    private val onExitRequested: () -> Unit,
    private val downloaderFactory: (File) -> DesktopInstallerDownloader = { directory ->
        DesktopInstallerDownloader(
            directory = directory,
            platform = MACOS_UPDATE_PLATFORM,
            acceptsInstaller = { it.isFile && it.length() > 0L },
        )
    },
) : AppUpdateDownloadHost {
    private val active = MutableStateFlow<AppUpdateDownloadPrompt?>(null)
    private var transfer: Job? = null
    private var installing = false
    private var ready: ReadyUpdate? = null

    fun close() {
        transfer?.cancel()
        transfer = null
    }

    private data class ReadyUpdate(
        val release: AppUpdateChecker.Release,
        val source: UpdateSource,
        val staged: File,
    )

    private val failureMarker: File get() = File(updateDirectory, MACOS_INSTALL_FAILURE_MARKER)

    @Composable
    override fun promptFor(release: AppUpdateChecker.Release?): AppUpdateDownloadPrompt? {
        val current by active.collectAsState()
        if (current != null) return current
        if (updater?.canReplace != true) return null
        if (release == null) return null
        val availableReady = ready?.takeIf {
            it.release.tagName == release.tagName && it.staged.isDirectory
        }
        return if (availableReady != null) {
            completedPrompt(availableReady)
        } else {
            AppUpdateDownloadPrompt(
                release,
                AppUpdateDownloadUi.Available { start(release) },
            )
        }
    }

    /** 启动时调用：先读出失败标记（若有），再清理旧缓存，失败时弹出可重试/可跳发布页的提示。 */
    suspend fun settleUpdateDownloads() {
        val marker = failureMarker
        val failure = withContext(Dispatchers.IO) {
            val taken = takeMacosInstallFailure(marker)
            clearUpdateDirectory(updateDirectory)
            taken
        }
        if (failure == null) return
        val release = releaseForTag(failure.tag)
        val detail = buildString {
            append("上次更新安装失败")
            if (failure.reason.isNotBlank()) append("：").append(failure.reason.trim())
            append("。可以重试，或前往发布页手动下载安装包。")
        }
        active.value = AppUpdateDownloadPrompt(
            release,
            AppUpdateDownloadUi.Failed(
                detail = detail,
                onRetry = { start(release) },
                onClose = { active.value = null },
            ),
        )
    }

    private fun releaseForTag(tag: String): AppUpdateChecker.Release {
        val safeTag = tag.takeIf { it.matches(RELEASE_TAG_PATTERN) }
        val htmlUrl = if (safeTag != null) {
            "https://github.com/${AppUpdateChecker.REPO}/releases/tag/$safeTag"
        } else {
            "https://github.com/${AppUpdateChecker.REPO}/releases"
        }
        return AppUpdateChecker.Release(
            tagName = safeTag ?: "更新",
            htmlUrl = htmlUrl,
            source = UpdateSource.GITHUB,
        )
    }

    private fun start(release: AppUpdateChecker.Release) {
        if (transfer != null || installing) return
        val availableUpdater = updater?.takeIf { it.canReplace }
        if (availableUpdater == null) {
            active.value = AppUpdateDownloadPrompt(
                release,
                AppUpdateDownloadUi.Failed(
                    detail = "当前运行环境无法应用内更新，请前往发布页下载安装包。",
                    onRetry = { active.value = null },
                    onClose = { active.value = null },
                ),
            )
            return
        }
        ready = null
        active.value = AppUpdateDownloadPrompt(
            release,
            AppUpdateDownloadUi.Downloading(release.source, null, onCancel = ::cancel),
        )
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var downloader: DesktopInstallerDownloader? = null
            try {
                withContext(Dispatchers.IO) { clearUpdateDirectory(updateDirectory) }
                downloader = downloaderFactory(updateDirectory)
                val result = downloader.download(release) { source, fraction, switched ->
                    active.value = AppUpdateDownloadPrompt(
                        release,
                        AppUpdateDownloadUi.Downloading(source, fraction, switched, ::cancel),
                    )
                }
                when (result) {
                    is DesktopInstallerDownloader.Result.Failed -> fail(release, result.message)
                    is DesktopInstallerDownloader.Result.Complete -> {
                        val staged = withContext(Dispatchers.IO) {
                            availableUpdater.stage(result.installer, updateDirectory)
                        }
                        currentCoroutineContext().ensureActive()
                        val next = ReadyUpdate(release, result.source, staged)
                        ready = next
                        active.value = completedPrompt(next)
                    }
                }
            } catch (cancelled: CancellationException) {
                active.value = null
                withContext(NonCancellable + Dispatchers.IO) { clearUpdateDirectory(updateDirectory) }
                throw cancelled
            } catch (error: Exception) {
                withContext(Dispatchers.IO) { clearUpdateDirectory(updateDirectory) }
                fail(release, error.message?.takeIf { it.isNotBlank() } ?: "更新包准备失败，请稍后重试。")
            } finally {
                runCatching { downloader?.close() }
                if (transfer === currentCoroutineContext()[Job]) transfer = null
            }
        }
        transfer = job
        job.start()
    }

    private fun cancel() {
        active.value = null
        val job = transfer
        transfer = null
        job?.cancel()
    }

    private fun fail(release: AppUpdateChecker.Release, message: String) {
        active.value = AppUpdateDownloadPrompt(
            release,
            AppUpdateDownloadUi.Failed(message, { start(release) }, { active.value = null }),
        )
    }

    private fun completedPrompt(readyUpdate: ReadyUpdate): AppUpdateDownloadPrompt = AppUpdateDownloadPrompt(
        readyUpdate.release,
        AppUpdateDownloadUi.Complete(
            source = readyUpdate.source,
            onInstall = { install(readyUpdate) },
            detail = "更新包已下载并校验完成，点击「安装更新」后应用会退出并自动重启。",
            onClose = { active.value = null },
        ),
    )

    private fun install(readyUpdate: ReadyUpdate) {
        val availableUpdater = updater ?: return
        if (installing) return
        installing = true
        scope.launch {
            try {
                val started = withContext(Dispatchers.IO) {
                    availableUpdater.install(readyUpdate.staged, readyUpdate.release.tagName, failureMarker)
                }
                if (started) {
                    ready = null
                    active.value = null
                    onExitRequested()
                } else {
                    installing = false
                }
            } catch (cancelled: CancellationException) {
                installing = false
                throw cancelled
            } catch (error: Exception) {
                installing = false
                active.value = AppUpdateDownloadPrompt(
                    readyUpdate.release,
                    AppUpdateDownloadUi.Failed(
                        detail = error.message?.takeIf { it.isNotBlank() }
                            ?: "无法安装更新，请前往发布页下载安装包。",
                        onRetry = { install(readyUpdate) },
                        onClose = { active.value = null },
                    ),
                )
            }
        }
    }
}
