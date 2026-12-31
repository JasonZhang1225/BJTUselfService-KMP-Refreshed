package team.bjtuss.bjtuselfservice.shared.update

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.readAvailable
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo

private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)
private const val MAX_REDIRECTS = 5
private val SAFE_NAME_PATTERN = Regex("[A-Za-z0-9._-]+")

internal fun createDesktopUpdateHttpClient(): HttpClient = HttpClient(CIO) {
    expectSuccess = false
    followRedirects = false
    install(HttpTimeout) {
        connectTimeoutMillis = 8_000
        socketTimeoutMillis = 15_000
        requestTimeoutMillis = 15 * 60_000L
    }
}

/**
 * 桌面端安装包（Windows `-Setup.exe` 与 macOS `.dmg`）应用内下载器。
 *
 * 行为与 Android 端对齐：先尝试发现更新的来源，失败后只切换到另一站同版本（同 `tagName`）
 * 安装包；校验 Content-Length 与元数据中的 `sha256:` 摘要，完整安装包缺少 GitHub 摘要时中止；
 * 取消或失败时清理临时文件，成功后原子移动到 `<directory>/ready/<tagName>.<ext>`。
 * 重定向只允许 HTTPS，拒绝任何降级到 HTTP 的重定向。
 */
class DesktopInstallerDownloader(
    private val client: HttpClient,
    private val directory: File,
    private val platform: PlatformInfo,
    private val acceptsInstaller: (File) -> Boolean,
) {
    constructor(
        directory: File,
        platform: PlatformInfo,
        acceptsInstaller: (File) -> Boolean,
    ) : this(createDesktopUpdateHttpClient(), directory, platform, acceptsInstaller)

    sealed interface Result {
        data class Complete(val source: UpdateSource, val installer: File, val verifiedDigest: String? = null) : Result
        data class Failed(val message: String) : Result
    }

    fun close() {
        client.close()
    }

    /**
     * 下载当前平台的安装包（Windows `-Setup.exe` / macOS `.dmg`），保持原有换源与进度行为。
     */
    suspend fun download(
        release: AppUpdateChecker.Release,
        onProgress: (source: UpdateSource, fraction: Float?, switchedSource: Boolean) -> Unit,
    ): Result {
        val extension = installerExtension(platform)
            ?: return Result.Failed("当前平台不支持应用内下载安装包。")
        var preferredAssetName: String? = null
        val selectAsset: (AppUpdateChecker.Release) -> AppUpdateChecker.ReleaseAsset? = { candidate ->
            val preferred = preferredAssetName
            val picked = AppUpdateChecker.installerDownloadAsset(candidate, platform, preferred)
                ?: AppUpdateChecker.installerDownloadAsset(candidate, platform)
            if (picked != null && preferred == null && candidate.source == release.source) {
                preferredAssetName = picked.name
            }
            picked
        }
        return downloadInternal(
            release = release,
            targetFileName = "${release.tagName}$extension",
            partialFileName = "partial$extension",
            selectAsset = selectAsset,
            acceptsAsset = acceptsInstaller,
            onProgress = onProgress,
        )
    }

    /**
     * 下载由 [selectAsset] 选出的资产到 `<directory>/ready/<targetFileName>`。
     *
     * [targetFileName] 只允许 `[A-Za-z0-9._-]+` 且不能是 `.`/`..`，不使用 tag 作为落盘文件名；
     * 首个来源失败后只切换到另一站的同一 tag，在新 Release 上重新调用 [selectAsset]，
     * 并再次通过 [AppUpdateChecker.isStableReleaseAsset] 校验名称与稳定下载地址。
     * 下载完成后使用 [acceptsAsset] 校验落盘文件（默认沿用构造时的 [acceptsInstaller]），
     * 使 Windows 热更 ZIP 与 EXE/DMG 可以使用各自的文件格式校验。
     * 每个目标使用独立的 `partial-<targetFileName>` 临时文件，成功后原子移动，失败或取消时清理。
     */
    suspend fun downloadSelected(
        release: AppUpdateChecker.Release,
        targetFileName: String,
        selectAsset: (AppUpdateChecker.Release) -> AppUpdateChecker.ReleaseAsset?,
        acceptsAsset: (File) -> Boolean = acceptsInstaller,
        onProgress: (source: UpdateSource, fraction: Float?, switchedSource: Boolean) -> Unit,
    ): Result = downloadInternal(
        release = release,
        targetFileName = targetFileName,
        partialFileName = "partial-$targetFileName",
        selectAsset = selectAsset,
        acceptsAsset = acceptsAsset,
        onProgress = onProgress,
    )

    private suspend fun downloadInternal(
        release: AppUpdateChecker.Release,
        targetFileName: String,
        partialFileName: String,
        selectAsset: (AppUpdateChecker.Release) -> AppUpdateChecker.ReleaseAsset?,
        acceptsAsset: (File) -> Boolean,
        onProgress: (source: UpdateSource, fraction: Float?, switchedSource: Boolean) -> Unit,
    ): Result = withContext(Dispatchers.IO) {
        val first = release.source
        val second = when (first) {
            UpdateSource.GITHUB -> UpdateSource.GITEE
            UpdateSource.GITEE -> UpdateSource.GITHUB
            UpdateSource.AUTO -> return@withContext Result.Failed("无法确定这个版本的下载来源。")
        }
        if (!release.tagName.matches(SAFE_NAME_PATTERN) || release.tagName == "." || release.tagName == "..") {
            return@withContext Result.Failed("无法识别这个版本的发行标签。")
        }
        if (!targetFileName.matches(SAFE_NAME_PATTERN) || targetFileName == "." || targetFileName == "..") {
            return@withContext Result.Failed("无法识别更新文件名。")
        }
        if (!directory.isDirectory && !directory.mkdirs()) {
            return@withContext Result.Failed("无法写入应用缓存，请检查可用空间后重试。")
        }

        var referenceAsset = selectStableAsset(release, selectAsset)
        // 热更 ZIP 另有独立的签名清单，保留其既有下载与验证流程。
        val fullInstaller = targetFileName.endsWith("-Setup.exe") || targetFileName.endsWith(".dmg")
        var github = release.takeIf { it.source == UpdateSource.GITHUB && referenceAsset != null }
        val partial = File(directory, partialFileName)
        val packageDirectory = File(directory, "ready")
        val destination = File(packageDirectory, targetFileName)
        var mirrorMissing = false
        for (source in listOf(first, second)) {
            currentCoroutineContext().ensureActive()
            val switchedSource = source != first
            onProgress(source, null, switchedSource)
            try {
                if (fullInstaller && github == null) {
                    github = findRelease(UpdateSource.GITHUB, release.tagName)
                    if (github == null) break
                }
                val asset = if (!switchedSource && referenceAsset != null) referenceAsset else {
                    val candidate = if (fullInstaller && source == UpdateSource.GITHUB) github else findRelease(source, release.tagName)
                    candidate?.let { found ->
                        selectStableAsset(found, selectAsset)
                    }
                }
                if (!switchedSource && referenceAsset == null) referenceAsset = asset
                if (asset == null) {
                    mirrorMissing = switchedSource
                    continue
                }

                val trusted = if (fullInstaller) {
                    val primary = github ?: break
                    val selected = selectStableAsset(primary, selectAsset) ?: break
                    if (selected.name != asset.name) continue
                    AppUpdateChecker.installerReference(primary, release.tagName, asset)
                        ?: return@withContext Result.Failed("发布页缺少有效的安装包校验信息，请稍后重试。")
                } else referenceAsset
                fetchInstaller(asset, trusted, partial) { onProgress(source, it, switchedSource) }
                if (!acceptsAsset(partial)) throw IOException("Installer could not be verified")
                currentCoroutineContext().ensureActive()
                Files.createDirectories(packageDirectory.toPath())
                Files.move(
                    partial.toPath(),
                    destination.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
                return@withContext Result.Complete(source, destination, trusted?.digest?.lowercase())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
            } finally {
                partial.delete()
            }
        }
        val message = if (fullInstaller && github == null) {
            "无法从 GitHub 核对安装包，请检查网络后重试，或前往发布页。"
        } else if (mirrorMissing) {
            "${first.label} 下载失败，${second.label} 暂无 ${release.tagName} 的安装包。"
        } else {
            "GitHub 和 Gitee 都未能下载 ${release.tagName}，请稍后重试。"
        }
        Result.Failed(message)
    }

    private fun selectStableAsset(
        release: AppUpdateChecker.Release,
        selectAsset: (AppUpdateChecker.Release) -> AppUpdateChecker.ReleaseAsset?,
    ): AppUpdateChecker.ReleaseAsset? {
        val selected = runCatching { selectAsset(release) }.getOrNull() ?: return null
        return selected.takeIf { AppUpdateChecker.isStableReleaseAsset(release, it) }
    }

    private fun installerExtension(platform: PlatformInfo): String? = when {
        platform.isWindows -> "-Setup.exe"
        platform.family == PlatformFamily.MacOS -> ".dmg"
        else -> null
    }

    private suspend fun findRelease(source: UpdateSource, tag: String): AppUpdateChecker.Release? {
        val url = when (source) {
            UpdateSource.GITHUB -> "https://api.github.com/repos/${AppUpdateChecker.REPO}/releases/tags/$tag"
            UpdateSource.GITEE -> "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag"
            UpdateSource.AUTO -> return null
        }
        val response = client.get(url) {
            header(HttpHeaders.Accept, "application/json")
            timeout { requestTimeoutMillis = if (source == UpdateSource.GITHUB) 5_000 else 8_000 }
        }
        if (response.status == HttpStatusCode.NotFound) return null
        if (response.status != HttpStatusCode.OK) throw IOException("Release lookup returned ${response.status.value}")
        return AppUpdateChecker.decodeTaggedRelease(source, tag, response.bodyAsText())
    }

    private suspend fun fetchInstaller(
        asset: AppUpdateChecker.ReleaseAsset,
        original: AppUpdateChecker.ReleaseAsset?,
        partial: File,
        progress: (Float?) -> Unit,
    ) {
        val expectedSize = (original?.size ?: asset.size)?.takeIf { it > 0 }
        val expectedHash = original?.digest ?: asset.digest
        val sha256 = expectedHash?.takeIf { it.startsWith("sha256:") }?.let { MessageDigest.getInstance("SHA-256") }
        var currentUrl = asset.downloadUrl
        var redirects = 0
        while (true) {
            requireHttps(currentUrl)
            var redirectTarget: String? = null
            client.prepareGet(currentUrl).execute { response ->
                val status = response.status.value
                if (status in REDIRECT_STATUS_CODES) {
                    val location = response.headers[HttpHeaders.Location]
                        ?: throw IOException("Installer redirect is missing a location")
                    redirectTarget = resolveHttpsRedirect(currentUrl, location)
                    return@execute
                }
                if (response.status != HttpStatusCode.OK) throw IOException("Installer download returned $status")
                val reportedSize = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()?.takeIf { it > 0 }
                if (expectedSize != null && reportedSize != null && expectedSize != reportedSize) {
                    throw IOException("Installer length differs from release metadata")
                }
                val total = expectedSize ?: reportedSize
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(64 * 1024)
                var downloaded = 0L
                var lastPercent = -1
                partial.outputStream().buffered().use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = channel.readAvailable(buffer, 0, buffer.size)
                        if (count == -1) break
                        downloaded += count
                        if (total != null && downloaded > total) throw IOException("Installer is longer than expected")
                        output.write(buffer, 0, count)
                        sha256?.update(buffer, 0, count)
                        if (total != null) {
                            val percent = (downloaded * 100 / total).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                progress(percent / 100f)
                            }
                        }
                    }
                }
                if (downloaded == 0L || (total != null && downloaded != total)) {
                    throw IOException("Installer is incomplete")
                }
                if (sha256 != null) {
                    val actualHash = sha256.digest().joinToString("") { "%02x".format(it) }
                    if (!actualHash.equals(expectedHash.substringAfter(':'), ignoreCase = true)) {
                        throw IOException("Installer checksum differs from release metadata")
                    }
                }
            }
            val next = redirectTarget ?: return
            redirects++
            if (redirects > MAX_REDIRECTS) throw IOException("Too many installer redirects")
            currentUrl = next
        }
    }

    private fun requireHttps(url: String) {
        val scheme = runCatching { URI(url).scheme }.getOrNull()
        if (!scheme.equals("https", ignoreCase = true)) throw IOException("Installer download must use HTTPS")
    }

    private fun resolveHttpsRedirect(baseUrl: String, location: String): String {
        val resolved = try {
            URI(baseUrl).resolve(location.trim()).toString()
        } catch (_: Exception) {
            throw IOException("Installer redirect is invalid")
        }
        requireHttps(resolved)
        return resolved
    }
}
