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
 * 桌面端安装包（Windows `.msi` 与 macOS `.dmg`）应用内下载器。
 *
 * 行为与 Android 端对齐：先尝试发现更新的来源，失败后只切换到另一站同版本（同 `tagName`）
 * 安装包；校验 Content-Length 与元数据中的 `sha256:` 摘要，跳过没有摘要元数据的资产校验；
 * 取消或失败时清理临时文件，成功后原子移动到 `<directory>/ready/<tagName>.<ext>`。
 * 重定向只允许 HTTPS，拒绝任何降级到 HTTP 的重定向。
 */
class DesktopInstallerDownloader internal constructor(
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
        data class Complete(val source: UpdateSource, val installer: File) : Result
        data class Failed(val message: String) : Result
    }

    fun close() {
        client.close()
    }

    suspend fun download(
        release: AppUpdateChecker.Release,
        onProgress: (source: UpdateSource, fraction: Float?, switchedSource: Boolean) -> Unit,
    ): Result = withContext(Dispatchers.IO) {
        val extension = installerExtension(platform)
            ?: return@withContext Result.Failed("当前平台不支持应用内下载安装包。")
        val first = release.source
        val second = when (first) {
            UpdateSource.GITHUB -> UpdateSource.GITEE
            UpdateSource.GITEE -> UpdateSource.GITHUB
            UpdateSource.AUTO -> return@withContext Result.Failed("无法确定这个版本的下载来源。")
        }
        if (!release.tagName.matches(Regex("[A-Za-z0-9._-]+"))) {
            return@withContext Result.Failed("无法识别这个版本的发行标签。")
        }
        if (!directory.isDirectory && !directory.mkdirs()) {
            return@withContext Result.Failed("无法写入应用缓存，请检查可用空间后重试。")
        }

        var referenceAsset = AppUpdateChecker.installerDownloadAsset(release, platform)
        val partial = File(directory, "partial$extension")
        val packageDirectory = File(directory, "ready")
        val destination = File(packageDirectory, "${release.tagName}$extension")
        var mirrorMissing = false
        for (source in listOf(first, second)) {
            currentCoroutineContext().ensureActive()
            val switchedSource = source != first
            onProgress(source, null, switchedSource)
            try {
                val asset = if (!switchedSource && referenceAsset != null) referenceAsset else {
                    findRelease(source, release.tagName)?.let {
                        AppUpdateChecker.installerDownloadAsset(it, platform, referenceAsset?.name)
                            ?: AppUpdateChecker.installerDownloadAsset(it, platform)
                    }
                }
                if (!switchedSource && referenceAsset == null) referenceAsset = asset
                if (asset == null) {
                    mirrorMissing = switchedSource
                    continue
                }

                fetchInstaller(asset, referenceAsset, partial) { onProgress(source, it, switchedSource) }
                if (!acceptsInstaller(partial)) throw IOException("Installer could not be verified")
                currentCoroutineContext().ensureActive()
                Files.createDirectories(packageDirectory.toPath())
                Files.move(
                    partial.toPath(),
                    destination.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
                return@withContext Result.Complete(source, destination)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
            } finally {
                partial.delete()
            }
        }
        val message = if (mirrorMissing) {
            "${first.label} 下载失败，${second.label} 暂无 ${release.tagName} 的安装包。"
        } else {
            "GitHub 和 Gitee 都未能下载 ${release.tagName}，请稍后重试。"
        }
        Result.Failed(message)
    }

    private fun installerExtension(platform: PlatformInfo): String? = when {
        platform.isWindows -> ".msi"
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
