package team.bjtuss.bjtuselfservice.shared.update

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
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

internal fun createAndroidUpdateHttpClient(): HttpClient = HttpClient(OkHttp) {
    followRedirects = false
    engine {
        config {
            followRedirects(true)
            followSslRedirects(false)
            retryOnConnectionFailure(false)
        }
    }
    install(HttpTimeout) {
        connectTimeoutMillis = 8_000
        socketTimeoutMillis = 15_000
        requestTimeoutMillis = 15 * 60_000L
    }
}

class AndroidApkDownloader internal constructor(
    private val client: HttpClient,
    private val directory: File,
    private val acceptsPackage: (File) -> Boolean,
) {
    constructor(directory: File, acceptsPackage: (File) -> Boolean) :
        this(createAndroidUpdateHttpClient(), directory, acceptsPackage)

    sealed interface Result {
        data class Complete(val source: UpdateSource, val apk: File, val verifiedDigest: String? = null) : Result
        data class Failed(val message: String) : Result
    }

    private val android = PlatformInfo(PlatformFamily.Android, "Android")

    /** 恢复旧下载时只向发布源重新取摘要，不信任本地缓存的摘要或镜像提供的值。 */
    suspend fun publishedApkDigest(tag: String): String? {
        if (tag == "." || tag == ".." || !tag.matches(Regex("[A-Za-z0-9._-]+"))) return null
        val release = findRelease(UpdateSource.GITHUB, tag) ?: return null
        val apk = AppUpdateChecker.installerDownloadAsset(release, android) ?: return null
        return AppUpdateChecker.installerReference(release, tag, apk)?.digest
    }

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

        val original = AppUpdateChecker.installerDownloadAsset(release, android)
        var github = release.takeIf { it.source == UpdateSource.GITHUB && original != null }
        val partial = File(directory, "partial.apk")
        val packageDirectory = File(directory, "ready")
        val destination = File(packageDirectory, "${release.tagName}.apk")
        var mirrorMissing = false
        for (source in listOf(first, second)) {
            currentCoroutineContext().ensureActive()
            val switchedSource = source != first
            onProgress(source, null, switchedSource)
            try {
                val primary = github ?: findRelease(UpdateSource.GITHUB, release.tagName)?.also { github = it }
                    ?: return@withContext Result.Failed("无法从 GitHub 核对 APK，请稍后重试。")
                val asset = if (!switchedSource && original != null) original else {
                    val candidate = if (source == UpdateSource.GITHUB) primary else findRelease(source, release.tagName)
                    candidate?.let {
                        AppUpdateChecker.installerDownloadAsset(it, android, original?.name)
                            ?: AppUpdateChecker.installerDownloadAsset(it, android)
                    }
                }
                if (asset == null) {
                    mirrorMissing = switchedSource
                    continue
                }

                val trusted = AppUpdateChecker.installerReference(primary, release.tagName, asset) ?: continue
                fetchApk(asset, trusted, partial) { onProgress(source, it, switchedSource) }
                if (!acceptsPackage(partial)) throw IOException("APK package could not be verified")
                currentCoroutineContext().ensureActive()
                Files.createDirectories(packageDirectory.toPath())
                Files.move(partial.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                return@withContext Result.Complete(source, destination, trusted.digest)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
            } finally {
                partial.delete()
            }
        }
        val message = if (mirrorMissing) {
            "${first.label} 下载失败，${second.label} 暂无 ${release.tagName} 的 APK。"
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

    private suspend fun fetchApk(
        asset: AppUpdateChecker.ReleaseAsset,
        original: AppUpdateChecker.ReleaseAsset,
        partial: File,
        progress: (Float?) -> Unit,
    ) {
        val expectedSize = (original.size ?: asset.size)?.takeIf { it > 0 }
        val expectedHash = requireNotNull(original.digest)
        val sha256 = MessageDigest.getInstance("SHA-256")
        client.prepareGet(asset.downloadUrl).execute { response ->
            if (response.status != HttpStatusCode.OK) throw IOException("APK download returned ${response.status.value}")
            val reportedSize = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()?.takeIf { it > 0 }
            if (expectedSize != null && reportedSize != null && expectedSize != reportedSize) {
                throw IOException("APK length differs from release metadata")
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
                    if (total != null && downloaded > total) throw IOException("APK is longer than expected")
                    output.write(buffer, 0, count)
                    sha256.update(buffer, 0, count)
                    if (total != null) {
                        val percent = (downloaded * 100 / total).toInt()
                        if (percent != lastPercent) {
                            lastPercent = percent
                            progress(percent / 100f)
                        }
                    }
                }
            }
            if (downloaded == 0L || (total != null && downloaded != total)) throw IOException("APK is incomplete")
            val actualHash = sha256.digest().joinToString("") { "%02x".format(it) }
            if (!actualHash.equals(expectedHash.substringAfter(':'), ignoreCase = true)) {
                throw IOException("APK checksum differs from release metadata")
            }
        }
    }
}
