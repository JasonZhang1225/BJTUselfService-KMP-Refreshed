package team.bjtuss.bjtuselfservice.shared.update

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo

class DesktopInstallerDownloaderTest {
    private val tag = "v9.0.0-KMP"
    private val windows = PlatformInfo(PlatformFamily.MacOS, "Windows", isWindows = true)
    private val macOS = PlatformInfo(PlatformFamily.MacOS, "macOS")

    private fun githubBase() = "https://github.com/${AppUpdateChecker.REPO}"
    private fun giteeBase() = "https://gitee.com/${AppUpdateChecker.GITEE_REPO}"

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun testClient(engine: MockEngine): HttpClient = HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = 5_000
            socketTimeoutMillis = 5_000
            requestTimeoutMillis = 30_000
        }
    }

    private fun release(
        source: UpdateSource,
        ext: String = "msi",
        name: String = "app.$ext",
        size: Long? = null,
        digest: String? = null,
    ): AppUpdateChecker.Release {
        val base = if (source == UpdateSource.GITHUB) githubBase() else giteeBase()
        return AppUpdateChecker.Release(
            tagName = tag,
            htmlUrl = "$base/releases/tag/$tag",
            source = source,
            assets = listOf(
                AppUpdateChecker.ReleaseAsset(
                    name = name,
                    downloadUrl = "$base/releases/download/$tag/$name",
                    size = size,
                    digest = digest,
                ),
            ),
        )
    }

    private fun giteeReleaseJson(): String {
        val assets = listOf("apk", "ipa", "dmg", "msi").joinToString(",") { ext ->
            val name = "app.$ext"
            """{"name":"$name","browser_download_url":"${giteeBase()}/releases/download/$tag/$name"}"""
        }
        return """{"tag_name":"$tag","name":"release","body":"Notes ${AppUpdateChecker.MIRROR_READY}",""" +
            """"created_at":"2026-12-16T00:00:00Z","prerelease":false,"assets":[$assets]}"""
    }

    private fun githubReleaseJson(
        ext: String = "msi",
        size: Long? = null,
        digest: String? = null,
    ): String {
        val name = "app.$ext"
        val fields = mutableListOf(
            "\"name\":\"$name\"",
            "\"browser_download_url\":\"${githubBase()}/releases/download/$tag/$name\"",
        )
        if (size != null) fields += "\"size\":$size"
        if (digest != null) fields += "\"digest\":\"$digest\""
        return """{"tag_name":"$tag","name":"release","html_url":"${githubBase()}/releases/tag/$tag",""" +
            """"draft":false,"prerelease":false,"assets":[{${fields.joinToString(",")}}]}"""
    }

    private suspend fun withTempDirectory(block: suspend (File) -> Unit) {
        val directory = Files.createTempDirectory("bjtu-desktop-updater-test").toFile()
        try {
            block(directory)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun githubFailureSwitchesToGiteeAndVerifiesDigest() = runBlocking {
        withTempDirectory { root ->
            val payload = ByteArray(200_000) { (it % 251).toByte() }
            val digest = "sha256:${sha256(payload)}"
            val progress = mutableListOf<Triple<UpdateSource, Float?, Boolean>>()
            val requests = mutableListOf<String>()
            val engine = MockEngine { request ->
                val url = request.url.toString()
                requests += url
                when {
                    url == "${githubBase()}/releases/download/$tag/app.msi" ->
                        respond("unavailable", HttpStatusCode.BadGateway)
                    url == "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag" ->
                        respond(giteeReleaseJson(), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    url == "${giteeBase()}/releases/download/$tag/app.msi" ->
                        respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payload.size.toString()))
                    else -> error("Unexpected request $url")
                }
            }
            val directory = File(root, "updates")
            val downloader = DesktopInstallerDownloader(
                client = testClient(engine),
                directory = directory,
                platform = windows,
                acceptsInstaller = { it.isFile && it.readBytes().contentEquals(payload) },
            )
            try {
                val result = downloader.download(release(UpdateSource.GITHUB, size = payload.size.toLong(), digest = digest)) {
                        source, fraction, switchedSource ->
                    progress += Triple(source, fraction, switchedSource)
                }
                val complete = assertIs<DesktopInstallerDownloader.Result.Complete>(result)
                assertEquals(UpdateSource.GITEE, complete.source)
                assertEquals(File(directory, "ready/$tag.msi"), complete.installer)
                assertContentEquals(payload, complete.installer.readBytes())
                assertFalse(File(directory, "partial.msi").exists())
                assertTrue(progress.any { it.first == UpdateSource.GITHUB && it.second == null && !it.third })
                assertTrue(progress.any { it.first == UpdateSource.GITEE && it.second == null && it.third })
                assertTrue(progress.any { it.first == UpdateSource.GITEE && it.second == 1f && it.third })
                assertEquals(3, requests.size)
            } finally {
                downloader.close()
            }
        }
    }

    @Test
    fun giteeFailureSwitchesToGithubSameTag() = runBlocking {
        withTempDirectory { root ->
            val payload = "installer-from-github".encodeToByteArray()
            val digest = "sha256:${sha256(payload)}"
            val progress = mutableListOf<Triple<UpdateSource, Float?, Boolean>>()
            val engine = MockEngine { request ->
                val url = request.url.toString()
                when (url) {
                    "${giteeBase()}/releases/download/$tag/app.msi" ->
                        respond("denied", HttpStatusCode.ServiceUnavailable)
                    "https://api.github.com/repos/${AppUpdateChecker.REPO}/releases/tags/$tag" ->
                        respond(
                            githubReleaseJson(size = payload.size.toLong(), digest = digest),
                            HttpStatusCode.OK,
                            headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    "${githubBase()}/releases/download/$tag/app.msi" ->
                        respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payload.size.toString()))
                    else -> error("Unexpected request $url")
                }
            }
            val directory = File(root, "updates")
            val downloader = DesktopInstallerDownloader(
                client = testClient(engine),
                directory = directory,
                platform = windows,
                acceptsInstaller = { true },
            )
            try {
                val result = downloader.download(release(UpdateSource.GITEE)) { source, fraction, switchedSource ->
                    progress += Triple(source, fraction, switchedSource)
                }
                val complete = assertIs<DesktopInstallerDownloader.Result.Complete>(result)
                assertEquals(UpdateSource.GITHUB, complete.source)
                assertEquals(File(directory, "ready/$tag.msi"), complete.installer)
                assertContentEquals(payload, complete.installer.readBytes())
                assertFalse(File(directory, "partial.msi").exists())
                assertTrue(progress.any { it.first == UpdateSource.GITEE && it.second == null && !it.third })
                assertTrue(progress.any { it.first == UpdateSource.GITHUB && it.second == null && it.third })
                assertTrue(progress.any { it.first == UpdateSource.GITHUB && it.second == 1f && it.third })
            } finally {
                downloader.close()
            }
        }
    }

    @Test
    fun downloadWithoutDigestMetadataStillCompletes() = runBlocking {
        withTempDirectory { root ->
            val payload = ByteArray(90_000) { (it % 113).toByte() }
            val engine = MockEngine { request ->
                val url = request.url.toString()
                if (url == "${giteeBase()}/releases/download/$tag/app.msi") {
                    respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payload.size.toString()))
                } else error("Unexpected request $url")
            }
            val directory = File(root, "updates")
            val downloader = DesktopInstallerDownloader(testClient(engine), directory, windows) { true }
            try {
                val result = downloader.download(release(UpdateSource.GITEE)) { _, _, _ -> }
                val complete = assertIs<DesktopInstallerDownloader.Result.Complete>(result)
                assertEquals(UpdateSource.GITEE, complete.source)
                assertEquals(File(directory, "ready/$tag.msi"), complete.installer)
                assertContentEquals(payload, complete.installer.readBytes())
            } finally {
                downloader.close()
            }
        }
    }

    @Test
    fun macDmgDownloadVerifiesSha256AndLength() = runBlocking {
        withTempDirectory { root ->
            val payload = ByteArray(150_000) { (it % 199).toByte() }
            val digest = "sha256:${sha256(payload)}"
            val engine = MockEngine { request ->
                val url = request.url.toString()
                if (url == "${githubBase()}/releases/download/$tag/app.dmg") {
                    respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payload.size.toString()))
                } else error("Unexpected request $url")
            }
            val directory = File(root, "updates")
            val downloader = DesktopInstallerDownloader(testClient(engine), directory, macOS) { true }
            try {
                val result = downloader.download(
                    release(UpdateSource.GITHUB, ext = "dmg", size = payload.size.toLong(), digest = digest),
                ) { _, _, _ -> }
                val complete = assertIs<DesktopInstallerDownloader.Result.Complete>(result)
                assertEquals(UpdateSource.GITHUB, complete.source)
                assertEquals(File(directory, "ready/$tag.dmg"), complete.installer)
                assertContentEquals(payload, complete.installer.readBytes())
            } finally {
                downloader.close()
            }
        }
    }

    @Test
    fun sha256MismatchFailsAndCleansTemporaryFile() = runBlocking {
        withTempDirectory { root ->
            val payload = "modified-bytes".encodeToByteArray()
            val wrongDigest = "sha256:" + "0".repeat(64)
            val engine = MockEngine { request ->
                val url = request.url.toString()
                when (url) {
                    "${giteeBase()}/releases/download/$tag/app.dmg" ->
                        respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payload.size.toString()))
                    "https://api.github.com/repos/${AppUpdateChecker.REPO}/releases/tags/$tag" ->
                        respond("not found", HttpStatusCode.NotFound)
                    else -> error("Unexpected request $url")
                }
            }
            val directory = File(root, "updates")
            val downloader = DesktopInstallerDownloader(testClient(engine), directory, macOS) { true }
            try {
                val result = downloader.download(
                    release(UpdateSource.GITEE, ext = "dmg", size = payload.size.toLong(), digest = wrongDigest),
                ) { _, _, _ -> }
                assertIs<DesktopInstallerDownloader.Result.Failed>(result)
                assertFalse(File(directory, "ready/$tag.dmg").exists())
                assertFalse(File(directory, "partial.dmg").exists())
            } finally {
                downloader.close()
            }
        }
    }

    @Test
    fun lengthMismatchFailsWithoutPublishingReadyFile() = runBlocking {
        withTempDirectory { root ->
            val cases = listOf(
                Triple(1_000L, 10, ByteArray(10) { 1 }), // Content-Length 与元数据不一致
                Triple(100L, 100, ByteArray(40) { 2 }), // 实际短于声明的长度
            )
            cases.forEachIndexed { index, (metadataSize, headerLength, body) ->
                val engine = MockEngine { request ->
                    val url = request.url.toString()
                    when (url) {
                        "${githubBase()}/releases/download/$tag/app.msi" ->
                            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, headerLength.toString()))
                        "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag" ->
                            respond("not found", HttpStatusCode.NotFound)
                        else -> error("Unexpected request $url")
                    }
                }
                val directory = File(root, "updates-$index")
                val downloader = DesktopInstallerDownloader(testClient(engine), directory, windows) { true }
                try {
                    val result = downloader.download(
                        release(UpdateSource.GITHUB, size = metadataSize),
                    ) { _, _, _ -> }
                    assertIs<DesktopInstallerDownloader.Result.Failed>(result)
                    assertFalse(File(directory, "ready/$tag.msi").exists())
                    assertFalse(File(directory, "partial.msi").exists())
                } finally {
                    downloader.close()
                }
            }
        }
    }

    @Test
    fun cancellationCleansTemporaryFileAndNeverPublishesReadyFile() = runBlocking {
        withTempDirectory { root ->
            val payload = ByteArray(256 * 1024) { 7 }
            val directory = File(root, "updates")
            val engine = MockEngine { request ->
                val url = request.url.toString()
                if (url == "${githubBase()}/releases/download/$tag/app.msi") {
                    respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payload.size.toString()))
                } else error("Unexpected request $url")
            }
            val downloader = DesktopInstallerDownloader(testClient(engine), directory, windows) { true }
            try {
                var cancelRequested = false
                var partialExisted = false
                lateinit var job: Job
                job = launch(start = CoroutineStart.LAZY) {
                    downloader.download(release(UpdateSource.GITHUB, size = payload.size.toLong())) { _, fraction, _ ->
                        if (fraction != null && fraction > 0f) {
                            partialExisted = File(directory, "partial.msi").isFile
                            cancelRequested = true
                            job.cancel()
                        }
                    }
                }
                job.start()
                job.join()
                assertTrue(cancelRequested)
                assertTrue(partialExisted)
                assertFalse(File(directory, "partial.msi").exists())
                assertFalse(File(directory, "ready/$tag.msi").exists())
            } finally {
                downloader.close()
            }
        }
    }

    @Test
    fun acceptsInstallerRejectionFailsAndRemovesPartialFile() = runBlocking {
        withTempDirectory { root ->
            val payload = ByteArray(80_000) { 3 }
            val engine = MockEngine { request ->
                val url = request.url.toString()
                when (url) {
                    "${githubBase()}/releases/download/$tag/app.msi" ->
                        respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payload.size.toString()))
                    "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag" ->
                        respond("not found", HttpStatusCode.NotFound)
                    else -> error("Unexpected request $url")
                }
            }
            val directory = File(root, "updates")
            var checkedPath: String? = null
            var checkedFileExisted = false
            val downloader = DesktopInstallerDownloader(testClient(engine), directory, windows) { file ->
                checkedPath = file.absolutePath
                checkedFileExisted = file.isFile
                false
            }
            try {
                val result = downloader.download(release(UpdateSource.GITHUB, size = payload.size.toLong())) { _, _, _ -> }
                assertIs<DesktopInstallerDownloader.Result.Failed>(result)
                assertEquals(File(directory, "partial.msi").absolutePath, checkedPath)
                assertTrue(checkedFileExisted)
                assertFalse(File(directory, "partial.msi").exists())
                assertFalse(File(directory, "ready/$tag.msi").exists())
            } finally {
                downloader.close()
            }
        }
    }

    @Test
    fun httpsRedirectIsFollowedAndHttpDowngradeIsRejected() = runBlocking {
        withTempDirectory { root ->
            val payload = "redirected-installer".encodeToByteArray()
            val httpsEngine = MockEngine { request ->
                val url = request.url.toString()
                when (url) {
                    "${githubBase()}/releases/download/$tag/app.msi" -> respond(
                        "",
                        HttpStatusCode.Found,
                        headersOf(HttpHeaders.Location, "https://objects.githubusercontent.com/app.msi"),
                    )
                    "https://objects.githubusercontent.com/app.msi" ->
                        respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payload.size.toString()))
                    else -> error("Unexpected request $url")
                }
            }
            val dirHttps = File(root, "https")
            val httpsDownloader = DesktopInstallerDownloader(testClient(httpsEngine), dirHttps, windows) { true }
            try {
                val result = httpsDownloader.download(release(UpdateSource.GITHUB)) { _, _, _ -> }
                val complete = assertIs<DesktopInstallerDownloader.Result.Complete>(result)
                assertContentEquals(payload, complete.installer.readBytes())
            } finally {
                httpsDownloader.close()
            }

            val downgradeEngine = MockEngine { request ->
                val url = request.url.toString()
                when (url) {
                    "${githubBase()}/releases/download/$tag/app.msi" -> respond(
                        "",
                        HttpStatusCode.Found,
                        headersOf(HttpHeaders.Location, "http://objects.githubusercontent.com/app.msi"),
                    )
                    "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag" ->
                        respond("not found", HttpStatusCode.NotFound)
                    else -> error("Unexpected request $url")
                }
            }
            val dirDowngrade = File(root, "downgrade")
            val downgradeDownloader = DesktopInstallerDownloader(testClient(downgradeEngine), dirDowngrade, windows) { true }
            try {
                val result = downgradeDownloader.download(release(UpdateSource.GITHUB)) { _, _, _ -> }
                assertIs<DesktopInstallerDownloader.Result.Failed>(result)
                assertFalse(File(dirDowngrade, "ready/$tag.msi").exists())
                assertFalse(File(dirDowngrade, "partial.msi").exists())
            } finally {
                downgradeDownloader.close()
            }
        }
    }

    @Test
    fun tagOnlyRetryLooksUpPrimarySourceFirst() = runBlocking {
        withTempDirectory { root ->
            val payload = "retry-from-failure-marker".encodeToByteArray()
            val digest = "sha256:${sha256(payload)}"
            val requests = mutableListOf<String>()
            val engine = MockEngine { request ->
                val url = request.url.toString()
                requests += url
                when (url) {
                    "https://api.github.com/repos/${AppUpdateChecker.REPO}/releases/tags/$tag" -> respond(
                        githubReleaseJson(ext = "msi", size = payload.size.toLong(), digest = digest),
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    "${githubBase()}/releases/download/$tag/app.msi" ->
                        respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payload.size.toString()))
                    else -> error("Unexpected request $url")
                }
            }
            val tagOnlyRelease = AppUpdateChecker.Release(
                tagName = tag,
                htmlUrl = "${githubBase()}/releases/tag/$tag",
                source = UpdateSource.GITHUB,
                assets = emptyList(),
            )
            val downloader = DesktopInstallerDownloader(testClient(engine), root, windows) { true }
            try {
                val result = downloader.download(tagOnlyRelease) { _, _, _ -> }
                val complete = assertIs<DesktopInstallerDownloader.Result.Complete>(result)
                assertEquals(UpdateSource.GITHUB, complete.source)
                assertContentEquals(payload, complete.installer.readBytes())
                assertEquals(
                    listOf(
                        "https://api.github.com/repos/${AppUpdateChecker.REPO}/releases/tags/$tag",
                        "${githubBase()}/releases/download/$tag/app.msi",
                    ),
                    requests,
                )
            } finally {
                downloader.close()
            }
        }
    }
}
