package team.bjtuss.bjtuselfservice.shared.update

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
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

internal fun createDesktopUpdateHttpClient(): HttpClient = HttpClient(CIO) {
    followRedirects = false
    expectSuccess = false
    install(HttpTimeout) {
        connectTimeoutMillis = 8_000
        socketTimeoutMillis = 15_000
        requestTimeoutMillis = 15 * 60_000L
    }
}

private val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
private const val MAX_REDIRECTS = 8

/**
 * macOS `.dmg` 应用内更新下载器：从发现更新的来源开始（GitHub ↔ Gitee 互相兜底），
 * 仅接受 HTTPS 及 HTTPS 重定向（防降级），校验 Content-Length 与 `sha256:` 摘要，
 * 写入 `partial.dmg` 后原子移动到 `${tag}.dmg`，失败或取消时清理临时文件。
 */
class MacosDmgDownloader internal constructor(
    private val client: HttpClient,
    private val directory: File,
) {
    constructor(directory: File) : this(createDesktopUpdateHttpClient(), directory)

    sealed interface Result {
        data class Complete(val source: UpdateSource, val dmg: File) : Result
        data class Failed(val message: String) : Result
    }

    private val macos = PlatformInfo(PlatformFamily.MacOS, "macOS")

    suspend fun download(
        release: AppUpdateChecker.Release,
        onProgress: (source: UpdateSource, fraction: Float?, switchedSource: Boolean) -> Unit,
    ): Result = withContext(Dispatchers.IO) {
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

        val original = AppUpdateChecker.installerDownloadAsset(release, macos)
        val partial = File(directory, "partial.dmg")
        val destination = File(directory, "${release.tagName}.dmg")
        var mirrorMissing = false
        for (source in listOf(first, second)) {
            currentCoroutineContext().ensureActive()
            val switchedSource = source != first
            onProgress(source, null, switchedSource)
            try {
                val asset = if (!switchedSource) {
                    // 启动失败重试时拿到的释放对象可能没有附件元数据，按 tag 回查首选源补全。
                    original ?: findRelease(source, release.tagName)?.let {
                        AppUpdateChecker.installerDownloadAsset(it, macos)
                    }
                } else {
                    findRelease(source, release.tagName)?.let {
                        AppUpdateChecker.installerDownloadAsset(it, macos, original?.name)
                            ?: AppUpdateChecker.installerDownloadAsset(it, macos)
                    }
                }
                if (asset == null) {
                    mirrorMissing = switchedSource
                    continue
                }

                fetchDmg(asset, original, partial) { onProgress(source, it, switchedSource) }
                currentCoroutineContext().ensureActive()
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
            "${first.label} 下载失败，${second.label} 暂无 ${release.tagName} 的 DMG。"
        } else {
            "GitHub 和 Gitee 都未能下载 ${release.tagName}，请稍后重试。"
        }
        Result.Failed(message)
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

    private suspend fun fetchDmg(
        asset: AppUpdateChecker.ReleaseAsset,
        original: AppUpdateChecker.ReleaseAsset?,
        partial: File,
        progress: (Float?) -> Unit,
    ) {
        val expectedSize = (original?.size ?: asset.size)?.takeIf { it > 0 }
        val expectedHash = original?.digest ?: asset.digest
        val sha256 = expectedHash?.takeIf { it.startsWith("sha256:") }?.let { MessageDigest.getInstance("SHA-256") }
        fetchFollowingHttps(asset.downloadUrl) { response ->
            val reportedSize = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()?.takeIf { it > 0 }
            if (expectedSize != null && reportedSize != null && expectedSize != reportedSize) {
                throw IOException("DMG length differs from release metadata")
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
                    if (total != null && downloaded > total) throw IOException("DMG is longer than expected")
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
            if (downloaded == 0L || (total != null && downloaded != total)) throw IOException("DMG is incomplete")
            if (sha256 != null) {
                val actualHash = sha256.digest().joinToString("") { "%02x".format(it) }
                if (!actualHash.equals(expectedHash.substringAfter(':'), ignoreCase = true)) {
                    throw IOException("DMG checksum differs from release metadata")
                }
            }
        }
    }

    /** 手动跟随重定向，但每一步都要求 HTTPS，禁止从 HTTPS 降级到明文 HTTP。 */
    private suspend fun fetchFollowingHttps(
        initialUrl: String,
        onResponse: suspend (HttpResponse) -> Unit,
    ) {
        var url = initialUrl
        var redirects = 0
        while (true) {
            requireHttps(url)
            var nextUrl: String? = null
            client.prepareGet(url).execute { response ->
                val status = response.status.value
                if (status in REDIRECT_STATUSES) {
                    val location = response.headers[HttpHeaders.Location]
                        ?: throw IOException("DMG redirect is missing Location")
                    nextUrl = resolveHttps(url, location)
                } else if (status == HttpStatusCode.OK.value) {
                    onResponse(response)
                } else {
                    throw IOException("DMG download returned $status")
                }
            }
            val next = nextUrl ?: return
            redirects += 1
            if (redirects > MAX_REDIRECTS) throw IOException("Too many redirects")
            url = next
        }
    }

    private fun requireHttps(url: String) {
        if (!url.startsWith("https://", ignoreCase = true)) {
            throw IOException("DMG download requires HTTPS")
        }
    }

    private fun resolveHttps(currentUrl: String, location: String): String {
        val resolved = runCatching { URI(currentUrl).resolve(location.trim()) }
            .getOrElse { throw IOException("DMG redirect target is invalid") }
        if (!resolved.scheme.equals("https", ignoreCase = true)) {
            throw IOException("DMG download redirect is not HTTPS")
        }
        return resolved.toString()
    }
}
