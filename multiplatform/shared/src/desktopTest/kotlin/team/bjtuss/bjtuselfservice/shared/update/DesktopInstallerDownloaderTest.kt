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
import kotlinx.coroutines.async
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
        ext: String = "exe",
        name: String = if (ext == "exe") "app-Setup.exe" else "app.$ext",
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

    private fun giteeReleaseJson(
        extraAssetNames: List<String> = emptyList(),
        body: String = "Notes ${AppUpdateChecker.MIRROR_READY}",
    ): String {
        val names = listOf("apk", "ipa", "dmg", "exe").map { if (it == "exe") "app-Setup.exe" else "app.$it" } + extraAssetNames
        val assets = names.joinToString(",") { name ->
            """{"name":"$name","browser_download_url":"${giteeBase()}/releases/download/$tag/$name"}"""
        }
        return """{"tag_name":"$tag","name":"release","body":"${jsonEscape(body)}",""" +
            """"created_at":"2026-12-16T00:00:00Z","prerelease":false,"assets":[$assets]}"""
    }

    private fun jsonEscape(value: String): String = buildString {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private fun patchAsset(
        source: UpdateSource,
        name: String,
        size: Long? = null,
        digest: String? = null,
    ): AppUpdateChecker.ReleaseAsset {
        val base = if (source == UpdateSource.GITHUB) githubBase() else giteeBase()
        return AppUpdateChecker.ReleaseAsset(name, "$base/releases/download/$tag/$name", size, digest)
    }


    private fun githubReleaseJson(
        ext: String = "exe",
        size: Long? = null,
        digest: String? = null,
    ): String {
        val name = if (ext == "exe") "app-Setup.exe" else "app.$ext"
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
                    url == "${githubBase()}/releases/download/$tag/app-Setup.exe" ->
                        respond("unavailable", HttpStatusCode.BadGateway)
                    url == "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag" ->
                        respond(giteeReleaseJson(), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    url == "${giteeBase()}/releases/download/$tag/app-Setup.exe" ->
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
                assertEquals(File(directory, "ready/$tag-Setup.exe"), complete.installer)
                assertContentEquals(payload, complete.installer.readBytes())
                assertFalse(File(directory, "partial-Setup.exe").exists())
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
                    "${giteeBase()}/releases/download/$tag/app-Setup.exe" ->
                        respond("denied", HttpStatusCode.ServiceUnavailable)
                    "https://api.github.com/repos/${AppUpdateChecker.REPO}/releases/tags/$tag" ->
                        respond(
                            githubReleaseJson(size = payload.size.toLong(), digest = digest),
                            HttpStatusCode.OK,
                            headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    "${githubBase()}/releases/download/$tag/app-Setup.exe" ->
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
                assertEquals(File(directory, "ready/$tag-Setup.exe"), complete.installer)
                assertContentEquals(payload, complete.installer.readBytes())
                assertFalse(File(directory, "partial-Setup.exe").exists())
                assertTrue(progress.any { it.first == UpdateSource.GITEE && it.second == null && !it.third })
                assertTrue(progress.any { it.first == UpdateSource.GITHUB && it.second == null && it.third })
                assertTrue(progress.any { it.first == UpdateSource.GITHUB && it.second == 1f && it.third })
            } finally {
                downloader.close()
            }
        }
    }

    @Test
    fun fullInstallersRequireAnIndependentValidDigest() = runBlocking {
        withTempDirectory { root ->
            val payload = "mirror bytes".encodeToByteArray()
            for (digest in listOf(null, "md5:invalid", "sha256:abc", "sha256:" + "z".repeat(64))) {
                val engine = MockEngine { request ->
                    if (request.url.host == "api.github.com") {
                        respond(githubReleaseJson(size = payload.size.toLong(), digest = digest))
                    } else {
                        respond(payload)
                    }
                }
                val downloader = DesktopInstallerDownloader(testClient(engine), root, windows) { true }
                try {
                    val mirror = release(UpdateSource.GITEE, digest = "sha256:${sha256(payload)}")
                    assertIs<DesktopInstallerDownloader.Result.Failed>(downloader.download(mirror) { _, _, _ -> })
                    assertFalse(File(root, "ready/$tag-Setup.exe").exists())
                    assertFalse(File(root, "partial-Setup.exe").exists())
                } finally {
                    downloader.close()
                }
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
                        "${githubBase()}/releases/download/$tag/app-Setup.exe" ->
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
                        release(UpdateSource.GITHUB, size = metadataSize, digest = "sha256:${sha256(body)}"),
                    ) { _, _, _ -> }
                    assertIs<DesktopInstallerDownloader.Result.Failed>(result)
                    assertFalse(File(directory, "ready/$tag-Setup.exe").exists())
                    assertFalse(File(directory, "partial-Setup.exe").exists())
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
                if (url == "${githubBase()}/releases/download/$tag/app-Setup.exe") {
                    respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payload.size.toString()))
                } else error("Unexpected request $url")
            }
            val downloader = DesktopInstallerDownloader(testClient(engine), directory, windows) { true }
            try {
                var cancelRequested = false
                var partialExisted = false
                lateinit var job: Job
                job = launch(start = CoroutineStart.LAZY) {
                    downloader.download(release(UpdateSource.GITHUB, size = payload.size.toLong(), digest = "sha256:${sha256(payload)}")) { _, fraction, _ ->
                        if (fraction != null && fraction > 0f) {
                            partialExisted = File(directory, "partial-Setup.exe").isFile
                            cancelRequested = true
                            job.cancel()
                        }
                    }
                }
                job.start()
                job.join()
                assertTrue(cancelRequested)
                assertTrue(partialExisted)
                assertFalse(File(directory, "partial-Setup.exe").exists())
                assertFalse(File(directory, "ready/$tag-Setup.exe").exists())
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
                    "${githubBase()}/releases/download/$tag/app-Setup.exe" ->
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
                val result = downloader.download(release(UpdateSource.GITHUB, size = payload.size.toLong(), digest = "sha256:${sha256(payload)}")) { _, _, _ -> }
                assertIs<DesktopInstallerDownloader.Result.Failed>(result)
                assertEquals(File(directory, "partial-Setup.exe").absolutePath, checkedPath)
                assertTrue(checkedFileExisted)
                assertFalse(File(directory, "partial-Setup.exe").exists())
                assertFalse(File(directory, "ready/$tag-Setup.exe").exists())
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
                    "${githubBase()}/releases/download/$tag/app-Setup.exe" -> respond(
                        "",
                        HttpStatusCode.Found,
                        headersOf(HttpHeaders.Location, "https://objects.githubusercontent.com/app-Setup.exe"),
                    )
                    "https://objects.githubusercontent.com/app-Setup.exe" ->
                        respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payload.size.toString()))
                    else -> error("Unexpected request $url")
                }
            }
            val dirHttps = File(root, "https")
            val httpsDownloader = DesktopInstallerDownloader(testClient(httpsEngine), dirHttps, windows) { true }
            try {
                val result = httpsDownloader.download(release(UpdateSource.GITHUB, digest = "sha256:${sha256(payload)}")) { _, _, _ -> }
                val complete = assertIs<DesktopInstallerDownloader.Result.Complete>(result)
                assertContentEquals(payload, complete.installer.readBytes())
            } finally {
                httpsDownloader.close()
            }

            val downgradeEngine = MockEngine { request ->
                val url = request.url.toString()
                when (url) {
                    "${githubBase()}/releases/download/$tag/app-Setup.exe" -> respond(
                        "",
                        HttpStatusCode.Found,
                        headersOf(HttpHeaders.Location, "http://objects.githubusercontent.com/app-Setup.exe"),
                    )
                    "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag" ->
                        respond("not found", HttpStatusCode.NotFound)
                    else -> error("Unexpected request $url")
                }
            }
            val dirDowngrade = File(root, "downgrade")
            val downgradeDownloader = DesktopInstallerDownloader(testClient(downgradeEngine), dirDowngrade, windows) { true }
            try {
                val result = downgradeDownloader.download(release(UpdateSource.GITHUB, digest = "sha256:${sha256(payload)}")) { _, _, _ -> }
                assertIs<DesktopInstallerDownloader.Result.Failed>(result)
                assertFalse(File(dirDowngrade, "ready/$tag-Setup.exe").exists())
                assertFalse(File(dirDowngrade, "partial-Setup.exe").exists())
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
                        githubReleaseJson(ext = "exe", size = payload.size.toLong(), digest = digest),
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    "${githubBase()}/releases/download/$tag/app-Setup.exe" ->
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
                        "${githubBase()}/releases/download/$tag/app-Setup.exe",
                    ),
                    requests,
                )
            } finally {
                downloader.close()
            }
        }
    }

    @Test
    fun downloadSelectedSwitchesFromGithubToGiteeHotpatchAndVerifiesDigest() = runBlocking {
        withTempDirectory { root ->
            val runtime = "0123456789abcdef".repeat(4)
            val patchName = "BJTUselfServiceKMP-$tag-build51-win-patch.zip"
            val payload = ByteArray(180_000) { (it % 239).toByte() }
            val digest = "sha256:${sha256(payload)}"
            val githubPatch = patchAsset(UpdateSource.GITHUB, patchName, payload.size.toLong(), digest)
            val githubRelease = AppUpdateChecker.Release(
                tagName = tag,
                htmlUrl = "${githubBase()}/releases/tag/$tag",
                source = UpdateSource.GITHUB,
                assets = listOf(patchAsset(UpdateSource.GITHUB, "app-Setup.exe"), githubPatch),
                winHotpatchBuild = 51,
                winHotpatchRuntime = runtime,
            )
            val progress = mutableListOf<Triple<UpdateSource, Float?, Boolean>>()
            val requests = mutableListOf<String>()
            val giteeApi = "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag"
            val giteeBody = "README 说明\n<!-- bjtu-win-hotpatch:v1 build=51 runtime=${runtime.uppercase()} --> ${AppUpdateChecker.MIRROR_READY}"
            val engine = MockEngine { request ->
                val url = request.url.toString()
                requests += url
                when (url) {
                    githubPatch.downloadUrl -> respond("unavailable", HttpStatusCode.BadGateway)
                    giteeApi -> respond(
                        giteeReleaseJson(listOf(patchName), giteeBody),
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    "${giteeBase()}/releases/download/$tag/$patchName" ->
                        respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payload.size.toString()))
                    else -> error("Unexpected request $url")
                }
            }
            val directory = File(root, "updates")
            val selectedReleases = mutableListOf<AppUpdateChecker.Release>()
            val downloader = DesktopInstallerDownloader(
                client = testClient(engine),
                directory = directory,
                platform = windows,
                acceptsInstaller = { it.isFile && it.readBytes().contentEquals(payload) },
            )
            try {
                val result = downloader.downloadSelected(
                    release = githubRelease,
                    targetFileName = patchName,
                    selectAsset = { candidate ->
                        selectedReleases += candidate
                        AppUpdateChecker.winHotpatchAsset(candidate)
                    },
                    onProgress = { source, fraction, switched -> progress += Triple(source, fraction, switched) },
                )
                val complete = assertIs<DesktopInstallerDownloader.Result.Complete>(result)
                assertEquals(UpdateSource.GITEE, complete.source)
                assertEquals(File(directory, "ready/$patchName"), complete.installer)
                assertContentEquals(payload, complete.installer.readBytes())
                assertFalse(File(directory, "partial-$patchName").exists())
                assertFalse(File(directory, "partial-Setup.exe").exists())
                assertFalse(File(directory, "ready/$tag-Setup.exe").exists())
                assertEquals(2, selectedReleases.size)
                assertEquals(UpdateSource.GITHUB, selectedReleases[0].source)
                val mirrorRelease = selectedReleases[1]
                assertEquals(UpdateSource.GITEE, mirrorRelease.source)
                assertEquals(51, mirrorRelease.winHotpatchBuild)
                assertEquals(runtime, mirrorRelease.winHotpatchRuntime)
                assertFalse(mirrorRelease.body!!.contains("bjtu-win-hotpatch"))
                assertTrue(mirrorRelease.body!!.startsWith("README 说明"))
                assertEquals(listOf(githubPatch.downloadUrl, giteeApi, "${giteeBase()}/releases/download/$tag/$patchName"), requests)
                assertTrue(progress.any { it == Triple(UpdateSource.GITHUB, null, false) })
                assertTrue(progress.any { it == Triple(UpdateSource.GITEE, null, true) })
                assertTrue(progress.any { it == Triple(UpdateSource.GITEE, 1f, true) })
            } finally {
                downloader.close()
            }
        }
    }

    @Test
    fun downloadSelectedRejectsUnsafeTargetFileNamesBeforeTouchingDiskOrNetwork() = runBlocking {
        withTempDirectory { root ->
            val patchName = "app-win-patch.zip"
            val release = AppUpdateChecker.Release(
                tagName = tag,
                htmlUrl = "${githubBase()}/releases/tag/$tag",
                source = UpdateSource.GITHUB,
                assets = listOf(patchAsset(UpdateSource.GITHUB, patchName)),
            )
            val invalidTargets = listOf(
                "",
                ".",
                "..",
                "../$patchName",
                "nested/$patchName",
                "nested\\$patchName",
                "app $patchName",
                "$patchName ",
                "$patchName\n",
                "补丁.zip",
                "app:patch.zip",
                "app*",
            )
            for ((index, target) in invalidTargets.withIndex()) {
                val requests = mutableListOf<String>()
                val engine = MockEngine { request ->
                    requests += request.url.toString()
                    error("Unexpected request")
                }
                val directory = File(root, "updates-$index")
                var selectorCalled = false
                val downloader = DesktopInstallerDownloader(testClient(engine), directory, windows) { true }
                try {
                    val result = downloader.downloadSelected(release, target, selectAsset = {
                        selectorCalled = true
                        AppUpdateChecker.winHotpatchAsset(it)
                    }) { _, _, _ -> }
                    assertIs<DesktopInstallerDownloader.Result.Failed>(result)
                    assertTrue(requests.isEmpty(), "Invalid target $target must not request $requests")
                    assertFalse(selectorCalled)
                    assertFalse(directory.exists(), "Invalid target $target must not create files")
                } finally {
                    downloader.close()
                }
            }
        }
    }

    @Test
    fun downloadSelectedRejectsArbitraryAssetUrlsFromSelector() = runBlocking {
        withTempDirectory { root ->
            val patchName = "app-win-patch.zip"
            val stable = patchAsset(UpdateSource.GITHUB, patchName)
            val release = AppUpdateChecker.Release(
                tagName = tag,
                htmlUrl = "${githubBase()}/releases/tag/$tag",
                source = UpdateSource.GITHUB,
                assets = listOf(stable),
            )
            val rejectedAssets = listOf(
                AppUpdateChecker.ReleaseAsset(patchName, "https://evil.example/$patchName"),
                AppUpdateChecker.ReleaseAsset(patchName, "http://github.com/${AppUpdateChecker.REPO}/releases/download/$tag/$patchName"),
                AppUpdateChecker.ReleaseAsset(patchName, "https://github.com/${AppUpdateChecker.REPO}/releases/download/v9.0.1/$patchName"),
                AppUpdateChecker.ReleaseAsset(patchName, "${stable.downloadUrl}?download=1"),
                AppUpdateChecker.ReleaseAsset("../$patchName", "${githubBase()}/releases/download/$tag/../$patchName"),
            )
            for ((index, rejected) in rejectedAssets.withIndex()) {
                val requests = mutableListOf<String>()
                val engine = MockEngine { request ->
                    val url = request.url.toString()
                    requests += url
                    when (url) {
                        "https://api.github.com/repos/${AppUpdateChecker.REPO}/releases/tags/$tag",
                        "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag" ->
                            respond("not found", HttpStatusCode.NotFound)
                        else -> error("Unexpected request $url")
                    }
                }
                val directory = File(root, "evil-$index")
                val downloader = DesktopInstallerDownloader(testClient(engine), directory, windows) { true }
                try {
                    val result = downloader.downloadSelected(release, patchName, selectAsset = { rejected }) { _, _, _ -> }
                    assertIs<DesktopInstallerDownloader.Result.Failed>(result)
                    assertTrue(
                        requests.all { it.startsWith("https://api.github.com/") || it.startsWith("https://gitee.com/api/") },
                        "Unexpected request: $requests",
                    )
                    assertFalse(File(directory, "ready/$patchName").exists())
                    assertFalse(File(directory, "partial-$patchName").exists())
                } finally {
                    downloader.close()
                }
            }
        }
    }

    @Test
    fun downloadSelectedRejectsSelectorAssetFromWrongSourceAfterSwitch() = runBlocking {
        withTempDirectory { root ->
            val patchName = "app-win-patch.zip"
            val runtime = "0123456789abcdef".repeat(4)
            val githubPatch = patchAsset(UpdateSource.GITHUB, patchName)
            val release = AppUpdateChecker.Release(
                tagName = tag,
                htmlUrl = "${githubBase()}/releases/tag/$tag",
                source = UpdateSource.GITHUB,
                assets = listOf(githubPatch),
                winHotpatchBuild = 51,
                winHotpatchRuntime = runtime,
            )
            val giteeApi = "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag"
            val requests = mutableListOf<String>()
            val engine = MockEngine { request ->
                val url = request.url.toString()
                requests += url
                when (url) {
                    githubPatch.downloadUrl -> respond("unavailable", HttpStatusCode.ServiceUnavailable)
                    giteeApi -> respond(
                        giteeReleaseJson(listOf(patchName), "Notes ${AppUpdateChecker.MIRROR_READY}"),
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    else -> error("Unexpected request $url")
                }
            }
            val directory = File(root, "updates")
            val downloader = DesktopInstallerDownloader(testClient(engine), directory, windows) { true }
            try {
                val result = downloader.downloadSelected(release, patchName, selectAsset = { candidate ->
                    if (candidate.source == UpdateSource.GITEE) githubPatch else AppUpdateChecker.winHotpatchAsset(candidate)
                }) { _, _, _ -> }
                assertIs<DesktopInstallerDownloader.Result.Failed>(result)
                assertEquals(listOf(githubPatch.downloadUrl, giteeApi), requests)
                assertFalse(File(directory, "ready/$patchName").exists())
                assertFalse(File(directory, "partial-$patchName").exists())
            } finally {
                downloader.close()
            }
        }
    }

    @Test
    fun downloadSelectedFailsVerificationAndCleansPerTargetPartial() = runBlocking {
        withTempDirectory { root ->
            val patchName = "app-win-patch.zip"
            val payload = ByteArray(70_000) { (it % 131).toByte() }
            data class Case(val asset: AppUpdateChecker.ReleaseAsset, val body: ByteArray, val headerLength: Int)
            val cases = listOf(
                Case(patchAsset(UpdateSource.GITHUB, patchName, payload.size.toLong(), "sha256:" + "0".repeat(64)), payload, payload.size),
                Case(patchAsset(UpdateSource.GITHUB, patchName, payload.size.toLong() + 10, "sha256:${sha256(payload)}"), payload, payload.size),
                Case(patchAsset(UpdateSource.GITHUB, patchName, payload.size.toLong(), "sha256:${sha256(payload)}"), payload.copyOf(40_000), payload.size),
            )
            for ((index, case) in cases.withIndex()) {
                val release = AppUpdateChecker.Release(
                    tagName = tag,
                    htmlUrl = "${githubBase()}/releases/tag/$tag",
                    source = UpdateSource.GITHUB,
                    assets = listOf(case.asset),
                )
                val engine = MockEngine { request ->
                    when (val url = request.url.toString()) {
                        case.asset.downloadUrl ->
                            respond(case.body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, case.headerLength.toString()))
                        "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag" ->
                            respond("not found", HttpStatusCode.NotFound)
                        else -> error("Unexpected request $url")
                    }
                }
                val directory = File(root, "updates-$index")
                val downloader = DesktopInstallerDownloader(testClient(engine), directory, windows) { true }
                try {
                    val result = downloader.downloadSelected(release, patchName, selectAsset = AppUpdateChecker::winHotpatchAsset) { _, _, _ -> }
                    assertIs<DesktopInstallerDownloader.Result.Failed>(result)
                    assertFalse(File(directory, "ready/$patchName").exists())
                    assertFalse(File(directory, "partial-$patchName").exists())
                    assertTrue(directory.listFiles().orEmpty().none { it.name.startsWith("partial") })
                } finally {
                    downloader.close()
                }
            }
        }
    }

    @Test
    fun downloadSelectedCancellationCleansPerTargetPartial() = runBlocking {
        withTempDirectory { root ->
            val patchName = "app-win-patch.zip"
            val payload = ByteArray(256 * 1024) { 5 }
            val asset = patchAsset(UpdateSource.GITHUB, patchName, payload.size.toLong())
            val release = AppUpdateChecker.Release(
                tagName = tag,
                htmlUrl = "${githubBase()}/releases/tag/$tag",
                source = UpdateSource.GITHUB,
                assets = listOf(asset),
            )
            val directory = File(root, "updates")
            val engine = MockEngine { request ->
                val url = request.url.toString()
                if (url == asset.downloadUrl) {
                    respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payload.size.toString()))
                } else error("Unexpected request $url")
            }
            val downloader = DesktopInstallerDownloader(testClient(engine), directory, windows) { true }
            try {
                var cancelRequested = false
                var partialExisted = false
                lateinit var job: Job
                job = launch(start = CoroutineStart.LAZY) {
                    downloader.downloadSelected(release, patchName, selectAsset = AppUpdateChecker::winHotpatchAsset) { _, fraction, _ ->
                        if (fraction != null && fraction > 0f && !cancelRequested) {
                            partialExisted = File(directory, "partial-$patchName").isFile
                            cancelRequested = true
                            job.cancel()
                        }
                    }
                }
                job.start()
                job.join()
                assertTrue(cancelRequested)
                assertTrue(partialExisted)
                assertFalse(File(directory, "partial-$patchName").exists())
                assertFalse(File(directory, "partial-Setup.exe").exists())
                assertFalse(File(directory, "ready/$patchName").exists())
            } finally {
                downloader.close()
            }
        }
    }

    @Test
    fun downloadSelectedKeepsPartialsIsolatedBetweenTargets() = runBlocking {
        withTempDirectory { root ->
            val patchA = "app-build51-win-patch.zip"
            val patchB = "app-build52-win-patch.zip"
            val payloadA = ByteArray(120_000) { (it % 97).toByte() }
            val payloadB = ByteArray(200_000) { (it % 89).toByte() }
            val assetA = patchAsset(UpdateSource.GITHUB, patchA, payloadA.size.toLong(), "sha256:${sha256(payloadA)}")
            val assetB = patchAsset(UpdateSource.GITHUB, patchB, payloadB.size.toLong(), "sha256:${sha256(payloadB)}")
            val release = AppUpdateChecker.Release(
                tagName = tag,
                htmlUrl = "${githubBase()}/releases/tag/$tag",
                source = UpdateSource.GITHUB,
                assets = listOf(assetA, assetB),
            )
            val engine = MockEngine { request ->
                when (val url = request.url.toString()) {
                    assetA.downloadUrl -> respond(payloadA, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payloadA.size.toString()))
                    assetB.downloadUrl -> respond(payloadB, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payloadB.size.toString()))
                    else -> error("Unexpected request $url")
                }
            }
            val directory = File(root, "updates")
            assertTrue(directory.mkdirs())
            val sentinel = File(directory, "partial-unrelated.zip")
            sentinel.writeText("keep")
            val downloader = DesktopInstallerDownloader(testClient(engine), directory, windows) { true }
            try {
                val observedA = mutableListOf<Boolean>()
                val observedB = mutableListOf<Boolean>()
                val jobA = async {
                    downloader.downloadSelected(release, patchA, selectAsset = { candidate -> candidate.assets.firstOrNull { it.name == patchA } }) { _, fraction, _ ->
                        if (fraction != null && fraction > 0f) observedA += File(directory, "partial-$patchA").isFile
                    }
                }
                val jobB = async {
                    downloader.downloadSelected(release, patchB, selectAsset = { candidate -> candidate.assets.firstOrNull { it.name == patchB } }) { _, fraction, _ ->
                        if (fraction != null && fraction > 0f) observedB += File(directory, "partial-$patchB").isFile
                    }
                }
                val completeA = assertIs<DesktopInstallerDownloader.Result.Complete>(jobA.await())
                val completeB = assertIs<DesktopInstallerDownloader.Result.Complete>(jobB.await())
                assertEquals(File(directory, "ready/$patchA"), completeA.installer)
                assertEquals(File(directory, "ready/$patchB"), completeB.installer)
                assertContentEquals(payloadA, completeA.installer.readBytes())
                assertContentEquals(payloadB, completeB.installer.readBytes())
                assertTrue(observedA.isNotEmpty() && observedA.all { it })
                assertTrue(observedB.isNotEmpty() && observedB.all { it })
                assertEquals("keep", sentinel.readText())
                assertFalse(File(directory, "partial-$patchA").exists())
                assertFalse(File(directory, "partial-$patchB").exists())
            } finally {
                downloader.close()
            }
        }
    }

    @Test
    fun downloadSelectedUsesPerAssetValidatorInsteadOfInstallerValidator() = runBlocking {
        withTempDirectory { root ->
            val patchName = "app-win-patch.zip"
            // A real ZIP local-file header (PK\x03\x04), unlike the Setup EXE header.
            val payload = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(64_000) { (it % 113).toByte() }
            val asset = patchAsset(UpdateSource.GITHUB, patchName, payload.size.toLong(), "sha256:${sha256(payload)}")
            val release = AppUpdateChecker.Release(
                tagName = tag,
                htmlUrl = "${githubBase()}/releases/tag/$tag",
                source = UpdateSource.GITHUB,
                assets = listOf(asset),
                winHotpatchBuild = 51,
                winHotpatchRuntime = "0123456789abcdef".repeat(4),
            )
            val requests = mutableListOf<String>()
            val engine = MockEngine { request ->
                val url = request.url.toString()
                requests += url
                when (url) {
                    asset.downloadUrl -> respond(
                        payload,
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentLength, payload.size.toString()),
                    )
                    else -> error("Unexpected request $url")
                }
            }
            val directory = File(root, "updates")
            val installerChecks = mutableListOf<String>()
            val assetChecks = mutableListOf<String>()
            val downloader = DesktopInstallerDownloader(
                testClient(engine),
                directory,
                windows,
                acceptsInstaller = {
                    installerChecks += it.name
                    false
                },
            )
            try {
                val result = downloader.downloadSelected(
                    release = release,
                    targetFileName = patchName,
                    selectAsset = AppUpdateChecker::winHotpatchAsset,
                    acceptsAsset = { file ->
                        assetChecks += file.name
                        file.isFile && file.readBytes().take(4).toByteArray().contentEquals(payload.copyOfRange(0, 4))
                    },
                ) { _, _, _ -> }
                val complete = assertIs<DesktopInstallerDownloader.Result.Complete>(result)
                assertEquals(UpdateSource.GITHUB, complete.source)
                assertContentEquals(payload, complete.installer.readBytes())
                assertEquals(listOf("partial-$patchName"), assetChecks)
                assertTrue(installerChecks.isEmpty(), "Setup validator must not be used for the hotpatch ZIP")
                assertEquals(listOf(asset.downloadUrl), requests)
                assertFalse(File(directory, "partial-$patchName").exists())
            } finally {
                downloader.close()
            }
        }
    }
}
