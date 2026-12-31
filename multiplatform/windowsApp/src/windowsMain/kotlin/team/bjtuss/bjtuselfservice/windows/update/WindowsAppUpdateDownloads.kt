package team.bjtuss.bjtuselfservice.windows.update

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
internal val SETUP_DIGEST_PATTERN = Regex("sha256:[0-9a-fA-F]{64}")
private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

internal fun hasZipMagic(header: ByteArray): Boolean =
    header.size >= ZIP_MAGIC.size && ZIP_MAGIC.indices.all { header[it] == ZIP_MAGIC[it] }

/** 标准非空 ZIP 本地文件头 `PK\x03\x04`；热更包必须是 ZIP，不能沿用 Setup 的 PE 文件头校验。 */
internal fun isValidHotpatchArchive(file: File): Boolean {
    if (!file.isFile || file.length() < ZIP_MAGIC.size) return false
    return runCatching {
        val header = ByteArray(ZIP_MAGIC.size)
        val read = file.inputStream().use { input -> input.readNBytes(header, 0, header.size) }
        read == ZIP_MAGIC.size && hasZipMagic(header)
    }.getOrDefault(false)
}

/**
 * Decides whether a release can enter the incremental path without spending
 * patch download traffic. The signed manifest is still rechecked locally after
 * download; a missing hint is allowed and falls back to the setup executable if unstable.
 */
internal fun shouldAttemptWindowsHotpatch(
    release: AppUpdateChecker.Release,
    hotpatchSupported: Boolean,
    localRuntimeFingerprint: String?,
): Boolean {
    if (!hotpatchSupported || localRuntimeFingerprint.isNullOrBlank()) return false
    if (AppUpdateChecker.winHotpatchAsset(release) == null) return false
    val announcedRuntime = release.winHotpatchRuntime ?: return true
    return announcedRuntime == localRuntimeFingerprint
}

private fun AppUpdateChecker.Release.setupAsset(): AppUpdateChecker.ReleaseAsset? {
    val url = AppUpdateChecker.installerDownloadUrl(this, WINDOWS_UPDATE_PLATFORM) ?: return null
    return assets.firstOrNull { it.downloadUrl == url }
}

private fun AppUpdateChecker.Release.setupDigest(): String? =
    setupAsset()?.digest?.takeIf(SETUP_DIGEST_PATTERN::matches)?.lowercase()

private fun AppUpdateChecker.Release.sameTargetAs(other: AppUpdateChecker.Release): Boolean =
    tagName == other.tagName && winHotpatchBuild == other.winHotpatchBuild &&
        setupDigest() == other.setupDigest() && setupAsset()?.size == other.setupAsset()?.size

private data class ReadyInstaller(
    val tag: String,
    val source: UpdateSource,
    val file: File,
    val targetBuild: Int?,
    val targetDigest: String?,
) {
    fun matches(release: AppUpdateChecker.Release): Boolean {
        // Old state files only identified the installed base. A tag alone cannot
        // distinguish two builds, including a retry with no live release metadata.
        if (targetDigest == null || release.source != UpdateSource.GITHUB) return false
        if (tag != release.tagName || targetBuild != release.winHotpatchBuild || targetDigest != release.setupDigest()) return false
        val expectedSize = release.setupAsset()?.size?.takeIf { it > 0 }
        return file.isFile && (expectedSize == null || file.length() == expectedSize)
    }
}

internal data class ReadyHotpatch(val ready: HotpatchReady, val source: UpdateSource)

/**
 * Windows 端应用内更新状态：提供共享更新弹窗的 [AppUpdateDownloadHost]，
 * 已安装版走应用内下载 / Setup 安装，源码运行或非安装版自动回退为浏览器下载安装包。
 */
internal class WindowsAppUpdateDownloads internal constructor(
    private val updater: WindowsSetupUpdater,
    private val hotpatchUpdater: WindowsHotpatchUpdater,
    private val platform: PlatformInfo,
    private val scope: CoroutineScope,
    private val onBeforeExit: () -> Unit,
    providedDownloader: DesktopInstallerDownloader?,
    /** All signature/hash verification and disk probing runs on this dispatcher, never on the Compose thread. */
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val uiDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    constructor(
        updater: WindowsSetupUpdater = WindowsSetupUpdater(),
        hotpatchUpdater: WindowsHotpatchUpdater = WindowsHotpatchUpdater(),
        onBeforeExit: () -> Unit = {},
    ) : this(
        updater = updater,
        hotpatchUpdater = hotpatchUpdater,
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
            if (file.isFile) ReadyInstaller(state.tag, state.source, file, state.targetBuild, state.targetDigest) else null
        },
    )
    private val hotpatchReady = MutableStateFlow<ReadyHotpatch?>(null)
    /** Result of the asynchronous on-disk probe for a previously staged slot; never filled on the UI thread. */
    private val stagedReady = MutableStateFlow<ReadyHotpatch?>(null)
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
        val downloadedHotpatch = hotpatchReady.collectAsState().value
        val staged = stagedReady.collectAsState().value
        // Composable recomposition must stay cheap: probe staged slots in a
        // LaunchedEffect whose disk verification runs on ioDispatcher.
        LaunchedEffect(release?.tagName, release?.winHotpatchBuild, release?.winHotpatchRuntime) {
            if (release != null) probeStagedPatch(release)
        }
        return buildPrompt(release, current, failure, downloaded, downloadedHotpatch, staged)
    }

    /** 非 Composable 状态读取入口，供集成测试同步驱动与观察真实的下载/回退状态机。 */
    internal fun currentPrompt(release: AppUpdateChecker.Release?): AppUpdateDownloadPrompt? =
        buildPrompt(release, active.value, pendingFailure.value, ready.value, hotpatchReady.value, stagedReady.value)

    /**
     * Re-validates a previously staged slot off the UI thread and publishes the
     * result for prompt rendering. Called from LaunchedEffect in production and
     * directly by tests.
     */
    internal suspend fun probeStagedPatch(release: AppUpdateChecker.Release): ReadyHotpatch? {
        if (!shouldAttemptHotpatch(release)) return null
        val found = withContext(ioDispatcher) {
            hotpatchUpdater.findReadySlot(release.tagName, release.winHotpatchBuild)
        }
        if (found == null) {
            val existing = stagedReady.value
            if (existing != null && existing.ready.tag == release.tagName &&
                (release.winHotpatchBuild == null || existing.ready.build == release.winHotpatchBuild)
            ) {
                stagedReady.value = null
            }
            return null
        }
        val ready = ReadyHotpatch(found, release.source)
        stagedReady.value = ready
        return ready
    }

    private fun buildPrompt(
        release: AppUpdateChecker.Release?,
        current: AppUpdateDownloadPrompt?,
        failure: InstallFailure?,
        downloaded: ReadyInstaller?,
        downloadedHotpatch: ReadyHotpatch?,
        stagedReady: ReadyHotpatch?,
    ): AppUpdateDownloadPrompt? {
        if (current != null && (release == null || current.ui is AppUpdateDownloadUi.Downloading ||
                current.release.sameTargetAs(release))
        ) return current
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
                            val installer = downloaded?.takeIf { it.matches(shownRelease) }
                            if (installer != null) install(installer, shownRelease) else start(shownRelease)
                        },
                        onClose = { pendingFailure.value = null },
                    ),
                )
            }
        }
        if (release == null) return null
        if (downloadedHotpatch != null && downloadedHotpatch.matches(release)) {
            return completedPromptHotpatch(downloadedHotpatch, release)
        }
        if (stagedReady != null && stagedReady.matches(release)) {
            return completedPromptHotpatch(stagedReady, release)
        }
        if (downloaded != null && downloaded.matches(release)) {
            return completedPromptSetup(downloaded, release)
        }
        if (release.setupAsset() == null && !shouldAttemptHotpatch(release)) return null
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
        hotpatchReady.value = null
        active.value = AppUpdateDownloadPrompt(
            release,
            AppUpdateDownloadUi.Downloading(release.source, null, onCancel = ::cancel),
        )
        transfer = scope.launch {
            try {
                if (shouldAttemptHotpatch(release)) {
                    val staged = probeStagedPatch(release)
                    if (staged != null) {
                        hotpatchReady.value = staged
                        active.value = completedPromptHotpatch(staged, release)
                        return@launch
                    }
                    if (tryHotpatch(release)) return@launch
                }
                // Reject a mirror that still serves the previous build under the same tag.
                // Failure markers may only have a tag, so remember the actual lookup result.
                var target = release.takeIf { it.setupAsset() != null }
                val result = downloader.downloadSelected(
                    release,
                    "${release.tagName}-Setup.exe",
                    selectAsset = { candidate ->
                        val expectedBuild = release.winHotpatchBuild ?: target?.winHotpatchBuild
                        if (expectedBuild != null && candidate.winHotpatchBuild != expectedBuild) null
                        else candidate.setupAsset()?.also { if (target == null) target = candidate }
                    },
                ) { source, fraction, switchedSource ->
                    active.value = AppUpdateDownloadPrompt(
                        release,
                        AppUpdateDownloadUi.Downloading(source, fraction, switchedSource, onCancel = ::cancel),
                    )
                }
                when (result) {
                    is DesktopInstallerDownloader.Result.Failed -> failed(release, result.message)
                    is DesktopInstallerDownloader.Result.Complete -> {
                        val resolved = target ?: release
                        val build = resolved.winHotpatchBuild
                        val digest = result.verifiedDigest
                        updater.recordReadyInstaller(resolved.tagName, result.source, build, digest)
                        val installer = ReadyInstaller(resolved.tagName, result.source, result.installer, build, digest)
                        ready.value = installer
                        active.value = completedPromptSetup(installer, resolved)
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

    private suspend fun tryHotpatch(release: AppUpdateChecker.Release): Boolean {
        val targetFileName = hotpatchTargetFileName(release) ?: return false
        val result = downloader.downloadSelected(
            release,
            targetFileName,
            AppUpdateChecker::winHotpatchAsset,
            acceptsAsset = ::isValidHotpatchArchive,
        ) { source, fraction, switchedSource ->
            active.value = AppUpdateDownloadPrompt(
                release,
                AppUpdateDownloadUi.Downloading(source, fraction, switchedSource, onCancel = ::cancel),
            )
        }
        if (result !is DesktopInstallerDownloader.Result.Complete) return false
        val prepared = withContext(ioDispatcher) {
            hotpatchUpdater.prepareDownloadedPatch(result.installer, release.tagName, release.winHotpatchBuild)
        }
        val hotpatch = (prepared as? HotpatchPrepareResult.Ready)?.ready ?: return false
        val downloaded = ReadyHotpatch(hotpatch, result.source)
        hotpatchReady.value = downloaded
        stagedReady.value = null
        active.value = completedPromptHotpatch(downloaded, release)
        return true
    }

    private fun shouldAttemptHotpatch(release: AppUpdateChecker.Release): Boolean {
        if (hotpatchTargetFileName(release) == null) return false
        return shouldAttemptWindowsHotpatch(
            release,
            hotpatchUpdater.supported,
            hotpatchUpdater.runtimeFingerprint,
        )
    }

    private fun hotpatchTargetFileName(release: AppUpdateChecker.Release): String? =
        "win-patch-${release.tagName}.zip".takeIf {
            it.matches(Regex("[A-Za-z0-9._-]+")) && it != "." && it != ".."
        }

    private fun ReadyHotpatch.matches(release: AppUpdateChecker.Release): Boolean =
        ready.tag == release.tagName &&
            (release.winHotpatchBuild == null || ready.build == release.winHotpatchBuild) &&
            ready.slotDirectory.isDirectory

    private fun cancel() {
        if (active.value?.ui is AppUpdateDownloadUi.Downloading) active.value = null
        transfer?.cancel()
        transfer = null
    }

    private fun completedPromptSetup(downloaded: ReadyInstaller, release: AppUpdateChecker.Release): AppUpdateDownloadPrompt =
        AppUpdateDownloadPrompt(
            release,
            AppUpdateDownloadUi.Complete(
                source = downloaded.source,
                onInstall = { install(downloaded, release) },
                detail = "安装包已下载，安装时将请求管理员权限并自动重启应用。",
                onClose = { active.value = null },
            ),
        )

    private fun completedPromptHotpatch(downloaded: ReadyHotpatch, release: AppUpdateChecker.Release): AppUpdateDownloadPrompt =
        AppUpdateDownloadPrompt(
            release,
            AppUpdateDownloadUi.Complete(
                source = downloaded.source,
                onInstall = { installHotpatch(downloaded.ready, release) },
                detail = "增量更新已就绪，无需管理员权限，点击「立即重启更新」即可生效。",
                onClose = { active.value = null },
                confirmLabel = "立即重启更新",
            ),
        )

    private fun installHotpatch(ready: HotpatchReady, release: AppUpdateChecker.Release) {
        if (installStarted) return
        // Keep the click handler non-blocking: activateAndRestart re-verifies
        // the signed manifest and every JAR SHA-256 before switching state.
        installStarted = true
        scope.launch {
            val result = withContext(ioDispatcher) {
                hotpatchUpdater.activateAndRestart(ready.tag, release.winHotpatchBuild ?: ready.build)
            }
            when (result) {
                is HotpatchRestartResult.Started -> withContext(uiDispatcher) { onBeforeExit() }
                is HotpatchRestartResult.Failed -> {
                    installStarted = false
                    hotpatchReady.value = null
                    stagedReady.value = null
                    failed(release, result.message)
                }
            }
        }
    }

    private fun install(downloaded: ReadyInstaller, release: AppUpdateChecker.Release) {
        if (ready.value != downloaded) return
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
        installStarted = true
        scope.launch {
            val result = withContext(ioDispatcher) {
                updater.startInstall(downloaded.tag, downloaded.file, downloaded.targetDigest)
            }
            when (result) {
                is WindowsSetupUpdater.InstallResult.Started -> withContext(uiDispatcher) { onBeforeExit() }
                is WindowsSetupUpdater.InstallResult.Failed -> {
                    installStarted = false
                    if (result.retryInstall) {
                        failed(release, result.message) { install(downloaded, release) }
                    } else {
                        ready.value = null
                        updater.forgetReadyInstaller(downloaded.tag)
                        failed(release, result.message)
                    }
                }
            }
        }
    }

    private fun failed(
        release: AppUpdateChecker.Release,
        message: String,
        retry: () -> Unit = { start(release) },
    ) {
        active.value = AppUpdateDownloadPrompt(
            release,
            AppUpdateDownloadUi.Failed(
                detail = message,
                onRetry = retry,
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
