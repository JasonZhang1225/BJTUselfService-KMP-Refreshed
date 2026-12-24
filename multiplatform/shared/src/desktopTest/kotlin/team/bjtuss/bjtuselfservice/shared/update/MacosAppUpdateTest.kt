package team.bjtuss.bjtuselfservice.shared.update

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class MacosAppUpdateTest {
    private val tempDirs = mutableListOf<File>()

    @AfterTest
    fun cleanupTemporaryDirectories() {
        tempDirs.forEach { runCatching { it.deleteRecursively() } }
    }

    private fun tempDir(name: String): File =
        Files.createTempDirectory(name).toFile().also { tempDirs += it }

    private fun fakeBundle(root: File, name: String = "交大自由行 KMP.app"): File =
        File(root, name).apply {
            File(this, "Contents/MacOS").mkdirs()
            File(this, "Contents/Info.plist").writeText("<plist/>")
        }

    @Test
    fun appBundleOfRecognizesBundledExecutableWithChineseAndSpaces() {
        val bundle = appBundleOf("/Applications/交大自由行 KMP.app/Contents/MacOS/BJTUselfServiceKMP")
        assertEquals("交大自由行 KMP.app", bundle?.name)
        assertEquals("/Applications/交大自由行 KMP.app", bundle?.path?.replace('\\', '/'))

        val windowsStyle = appBundleOf("C:\\Applications\\My App.app\\Contents\\MacOS\\BJTUselfServiceKMP")
        assertEquals("My App.app", windowsStyle?.name)

        assertNull(appBundleOf(""))
        assertNull(appBundleOf("   "))
        assertNull(appBundleOf("/Applications/交大自由行 KMP/Contents/MacOS/BJTUselfServiceKMP"))
        assertNull(appBundleOf("/Applications/交大自由行 KMP.app/MacOS/BJTUselfServiceKMP"))
        assertNull(appBundleOf("/Applications/交大自由行 KMP.app/Contents/Resources/BJTUselfServiceKMP"))
        assertNull(appBundleOf("/Applications/交大自由行 KMP.app/Contents/MacOS"))
        assertNull(appBundleOf("/Applications/.app/Contents/MacOS/BJTUselfServiceKMP"))
    }

    @Test
    fun canReplaceRequiresWritableRegularBundleOutsideTranslocationAndMountedVolumes() {
        val root = tempDir("mac-can-replace")
        val bundle = fakeBundle(root)

        assertTrue(MacosAppUpdate(bundle, isWritable = { true }).canReplace)
        assertTrue(MacosAppUpdate(bundle).canReplace)

        val translocated = File(
            "/private/var/folders/ab/cdef/T/AppTranslocation/12345678-1234-1234-1234-123456789abc/d/交大自由行 KMP.app",
        )
        assertFalse(MacosAppUpdate(translocated, isWritable = { true }).canReplace)

        val volume = File("/Volumes/交大自由行 安装盘/交大自由行 KMP.app")
        assertFalse(MacosAppUpdate(volume, isWritable = { true }).canReplace)

        assertFalse(MacosAppUpdate(File(root, "交大自由行 KMP")).canReplace)
        assertFalse(MacosAppUpdate(bundle, isWritable = { false }).canReplace)
        assertFalse(MacosAppUpdate(bundle, isWritable = { it != bundle }).canReplace)
        assertFalse(MacosAppUpdate(bundle, isWritable = { it != bundle.parentFile }).canReplace)
    }

    private data class StageFixture(
        val bundle: File,
        val dmg: File,
        val runner: MacosProcessRunner,
        val commands: MutableList<Pair<String, List<String>>>,
    )

    private fun stagingFixture(
        stagedBundleId: String = "team.bjtuss.bjtuselfservice.kmp.macos",
        failDitto: Boolean = false,
        mountApps: List<String> = listOf("BJTUselfServiceKMP.app"),
    ): StageFixture {
        val root = tempDir("mac-stage")
        val bundle = fakeBundle(root, "交大自由行 KMP.app")
        val staging = File(root, "updates").apply { mkdirs() }
        val dmg = File(staging, "v9.9.9-KMP.dmg").apply { writeText("fake dmg") }
        val commands = mutableListOf<Pair<String, List<String>>>()
        val runner = MacosProcessRunner { executable, arguments ->
            commands += executable to arguments
            when {
                executable == "hdiutil" && arguments.firstOrNull() == "attach" -> {
                    val mount = File(arguments[arguments.indexOf("-mountpoint") + 1])
                    mountApps.forEach { appName -> File(mount, appName).mkdirs() }
                    File(mount, ".DS_Store").writeText("")
                    MacosProcessResult(0, "attached\n", "")
                }
                executable == "ditto" -> {
                    if (failDitto) MacosProcessResult(1, "", "ditto: copy failed")
                    else {
                        File(arguments[1]).mkdirs()
                        MacosProcessResult(0, "", "")
                    }
                }
                executable == "hdiutil" && arguments.firstOrNull() == "detach" -> {
                    val mount = File(arguments[1])
                    mount.listFiles()?.forEach { it.deleteRecursively() }
                    MacosProcessResult(0, "", "")
                }
                executable == "plutil" -> {
                    val staged = arguments.last().contains("updates")
                    val id = if (staged) stagedBundleId else "team.bjtuss.bjtuselfservice.kmp.macos"
                    MacosProcessResult(0, "$id\n", "")
                }
                executable == "xattr" -> MacosProcessResult(0, "", "")
                else -> error("unexpected command: $executable $arguments")
            }
        }
        return StageFixture(bundle, dmg, runner, commands)
    }

    @Test
    fun stageRunsExactCommandSequenceAndCleansUpMountAndDmg() {
        val fixture = stagingFixture()
        val bundle = fixture.bundle
        val dmg = fixture.dmg
        val runner = fixture.runner
        val commands = fixture.commands
        val staging = dmg.parentFile
        val mount = File(staging, "mount")
        val staged = File(staging, bundle.name)

        val updater = MacosAppUpdate(bundle, processRunner = runner)
        val result = updater.stage(dmg, staging)

        assertEquals(staged, result)
        assertTrue(staged.isDirectory)
        assertFalse(dmg.exists())
        assertFalse(mount.exists())

        val steps = commands.map { (executable, arguments) ->
            if (executable == "hdiutil") "hdiutil ${arguments.first()}" else executable
        }
        assertEquals(
            listOf("hdiutil attach", "ditto", "hdiutil detach", "plutil", "plutil", "xattr"),
            steps,
        )

        val attachArgs = commands[0].second
        assertEquals(
            listOf(
                "attach",
                dmg.absolutePath,
                "-nobrowse",
                "-readonly",
                "-noautoopen",
                "-mountpoint",
                mount.absolutePath,
            ),
            attachArgs,
        )
        assertEquals(
            listOf(File(mount, "BJTUselfServiceKMP.app").absolutePath, staged.absolutePath),
            commands[1].second,
        )
        assertEquals(listOf("detach", mount.absolutePath, "-force"), commands[2].second)
        assertEquals(
            listOf(
                "-extract",
                "CFBundleIdentifier",
                "raw",
                "-o",
                "-",
                File(bundle, "Contents/Info.plist").absolutePath,
            ),
            commands[3].second,
        )
        assertEquals(
            listOf(
                "-extract",
                "CFBundleIdentifier",
                "raw",
                "-o",
                "-",
                File(staged, "Contents/Info.plist").absolutePath,
            ),
            commands[4].second,
        )
        assertEquals(
            listOf("-dr", "com.apple.quarantine", staged.absolutePath),
            commands[5].second,
        )
    }

    @Test
    fun stageRejectsBundleIdentifierMismatchAfterDetaching() {
        val fixture = stagingFixture(stagedBundleId = "com.example.other")
        val updater = MacosAppUpdate(fixture.bundle, processRunner = fixture.runner)

        val error = assertFailsWith<MacosUpdateException> { updater.stage(fixture.dmg, fixture.dmg.parentFile) }
        assertTrue(error.message.orEmpty().contains("com.example.other"))
        assertTrue(fixture.commands.any { (executable, arguments) ->
            executable == "hdiutil" && arguments.firstOrNull() == "detach"
        })
        assertFalse(fixture.commands.any { (executable, _) -> executable == "xattr" })
    }

    @Test
    fun stageDetachesAndCleansMountWhenDittoFails() {
        val fixture = stagingFixture(failDitto = true)
        val bundle = fixture.bundle
        val dmg = fixture.dmg
        val runner = fixture.runner
        val commands = fixture.commands
        val mount = File(dmg.parentFile, "mount")
        val updater = MacosAppUpdate(bundle, processRunner = runner)

        val error = assertFailsWith<MacosUpdateException> { updater.stage(dmg, dmg.parentFile) }
        assertTrue(error.message.orEmpty().contains("ditto"))
        assertEquals(
            listOf("hdiutil attach", "ditto", "hdiutil detach"),
            commands.map { (executable, arguments) ->
                if (executable == "hdiutil") "hdiutil ${arguments.first()}" else executable
            },
        )
        assertFalse(mount.exists())
        assertFalse(dmg.exists())
    }

    @Test
    fun stageRejectsMountWithMoreThanOneAppButStillDetaches() {
        val fixture = stagingFixture(
            mountApps = listOf("交大自由行 KMP.app", "交大自由行 KMP Old.app"),
        )
        val updater = MacosAppUpdate(fixture.bundle, processRunner = fixture.runner)

        val error = assertFailsWith<MacosUpdateException> { updater.stage(fixture.dmg, fixture.dmg.parentFile) }
        assertTrue(error.message.orEmpty().contains("2 apps"))
        assertTrue(fixture.commands.any { (executable, arguments) ->
            executable == "hdiutil" && arguments.firstOrNull() == "detach"
        })
    }

    @Test
    fun stageToleratesXattrFailureWhenNoQuarantineAttributeExists() {
        val root = tempDir("mac-stage-xattr")
        val bundle = fakeBundle(root)
        val staging = File(root, "updates").apply { mkdirs() }
        val dmg = File(staging, "update.dmg").apply { writeText("dmg") }
        val runner = MacosProcessRunner { executable, arguments ->
            when {
                executable == "hdiutil" && arguments.firstOrNull() == "attach" -> {
                    val mount = File(arguments[arguments.indexOf("-mountpoint") + 1])
                    File(mount, "Toy.app").mkdirs()
                    MacosProcessResult(0, "", "")
                }
                executable == "ditto" -> {
                    File(arguments[1]).mkdirs()
                    MacosProcessResult(0, "", "")
                }
                executable == "hdiutil" -> {
                    File(arguments[1]).listFiles()?.forEach { it.deleteRecursively() }
                    MacosProcessResult(0, "", "")
                }
                executable == "plutil" -> MacosProcessResult(0, "team.bjtuss.bjtuselfservice.kmp.macos\n", "")
                executable == "xattr" && arguments.firstOrNull() == "-dr" ->
                    MacosProcessResult(1, "", "xattr: No such xattr: com.apple.quarantine")
                executable == "xattr" -> MacosProcessResult(0, "", "")
                else -> error("unexpected command: $executable $arguments")
            }
        }
        val updater = MacosAppUpdate(bundle, processRunner = runner)
        assertEquals(File(staging, bundle.name), updater.stage(dmg, staging))
    }

    @Test
    fun checkWritableFailureBlocksInstallWithoutStartingSwapScript() {
        val root = tempDir("mac-install")
        val bundle = fakeBundle(root)
        val blocker = File(bundle, "Contents/.update-check").apply { mkdirs() }
        val staged = File(File(root, "updates"), bundle.name).apply { mkdirs() }
        val marker = File(root, "updates/install-failed")
        var started: Pair<String, List<String>>? = null
        val updater = MacosAppUpdate(
            bundle = bundle,
            processRunner = MacosProcessRunner { _, _ -> MacosProcessResult(0, "", "") },
            detachedStarter = MacosDetachedStarter { executable, arguments -> started = executable to arguments },
            isWritable = { true },
            opener = "/usr/bin/open",
            currentPid = 4242L,
        )

        assertFailsWith<MacosUpdateException> { updater.checkWritable() }
        val installError = assertFailsWith<MacosUpdateException> { updater.install(staged, "v9.9.9-KMP", marker) }
        assertTrue(installError.message.orEmpty().contains("App 管理"))
        assertNull(started)
        assertFalse(marker.exists())

        blocker.delete()
        updater.checkWritable()
        assertFalse(File(bundle, "Contents/.update-check").exists())

        marker.writeText("stale failure")
        assertTrue(updater.install(staged, "v9.9.9-KMP", marker))
        assertFalse(marker.exists())
        assertEquals("/bin/sh", started?.first)
        assertEquals(
            listOf(
                "-c",
                MACOS_SWAP_SCRIPT,
                "bjtuss-update",
                "4242",
                bundle.absolutePath,
                staged.absolutePath,
                marker.absolutePath,
                "v9.9.9-KMP",
                "/usr/bin/open",
                "300",
            ),
            started?.second,
        )
        // 已发起安装后重复点击不会再启动第二个脚本。
        assertFalse(updater.install(staged, "v9.9.9-KMP", marker))

        val script = MACOS_SWAP_SCRIPT
        assertTrue(script.contains("mkdir \"\$lock\" 2>/dev/null || exit 0"))
        assertTrue(script.contains("ps -p \"\$pid\" -o comm="))
        assertTrue(script.contains("\"\$app\"/Contents/MacOS/*"))
        assertTrue(script.contains("sleep 0.1"))
        assertTrue(script.contains("ditto \"\$staged\" \"\$new\""))
        assertTrue(script.contains("mv \"\$app\" \"\$old\""))
        assertTrue(script.contains("mv \"\$new\" \"\$app\""))
        assertTrue(script.contains("mv \"\$old\" \"\$app\""))
        assertTrue(script.contains("rm -rf \"\$old\""))
        assertTrue(script.contains("rm -rf \"\$staged\""))
        assertTrue(script.contains("rm -f \"\$marker\""))
        assertTrue(script.contains("\"\$opener\" \"\$app\" >/dev/null 2>&1"))
        assertTrue(script.contains("\"\$opener\" -n \"\$app\""))
        assertTrue(script.contains("relaunch"))
        assertFalse(script.contains("¥"))
    }

    @Test
    fun swapLaunchesOnlyOnceWhenAppIsNotYetVisibleToProcessChecks() {
        verifySwapLaunch(0, listOf("forced"))
    }

    @Test
    fun rejectedLaunchFallsBackToOrdinaryOpenOnlyOnce() {
        verifySwapLaunch(1, listOf("forced", "ordinary"))
    }

    private fun verifySwapLaunch(exitCode: Int, expected: List<String>) {
        if (!System.getProperty("os.name").startsWith("Mac")) return
        val root = tempDir("mac-swap")
        val app = fakeBundle(root)
        val staged = fakeBundle(File(root, "stage"))
        File(staged, "updated").writeText("new")
        val opener = File(root, "open").apply {
            writeText("""
                #!/bin/sh
                if [ "¥1" = "-n" ]; then
                  echo forced >> calls
                  exit $exitCode
                fi
                echo ordinary >> calls
            """.trimIndent().replace('¥', '$'))
            assertTrue(setExecutable(true))
        }
        val process = ProcessBuilder(
            "/bin/sh", "-c", MACOS_SWAP_SCRIPT, "bjtuss-update",
            "1", app.path, staged.path, "marker", "test", opener.path, "1",
        ).directory(root).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), output)
        assertTrue(File(app, "updated").exists())
        assertFalse(File(root, "marker.lock").exists())
        assertEquals(expected, File(root, "calls").readLines())
    }

    @Test
    fun takeMacosInstallFailureReadsTagAndReasonThenDeletesMarker() {
        val root = tempDir("mac-marker")
        val marker = File(root, "install-failed")
        assertNull(takeMacosInstallFailure(marker))

        marker.writeText("v9.9.9-KMP\n权限不足\n第二行\n", Charsets.UTF_8)
        assertEquals(
            MacosInstallFailure("v9.9.9-KMP", "权限不足\n第二行"),
            takeMacosInstallFailure(marker),
        )
        assertFalse(marker.exists())

        marker.writeText("")
        assertNull(takeMacosInstallFailure(marker))
        assertFalse(marker.exists())
    }

    @Test
    fun clearUpdateDirectoryRemovesNestedFilesAndStagingApps() {
        val root = tempDir("mac-clear")
        val marker = File(root, "install-failed").apply { writeText("x") }
        val staged = File(File(root, "交大自由行 KMP.app/Contents"), "Info.plist").apply {
            parentFile.mkdirs()
            writeText("plist")
        }
        assertTrue(marker.exists())

        clearUpdateDirectory(root)

        assertFalse(root.exists())
    }

    // ---- MacosDmgDownloader ----

    private val tag = "v9.9.9-KMP"

    private fun hashOf(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun githubBase() = "https://github.com/${AppUpdateChecker.REPO}"
    private fun giteeBase() = "https://gitee.com/${AppUpdateChecker.GITEE_REPO}"

    private fun dmgAsset(
        source: UpdateSource,
        payload: String,
        digest: String? = "sha256:${hashOf(payload)}",
        size: Long? = payload.toByteArray(Charsets.UTF_8).size.toLong(),
    ): AppUpdateChecker.ReleaseAsset =
        AppUpdateChecker.ReleaseAsset(
            name = "app.dmg",
            downloadUrl = "${if (source == UpdateSource.GITHUB) githubBase() else giteeBase()}/releases/download/$tag/app.dmg",
            size = size,
            digest = digest,
        )

    private fun release(
        source: UpdateSource,
        assets: List<AppUpdateChecker.ReleaseAsset>,
    ): AppUpdateChecker.Release = AppUpdateChecker.Release(
        tagName = tag,
        htmlUrl = "${githubBase()}/releases/tag/$tag",
        source = source,
        assets = assets,
    )

    private fun giteeMirrorJson(payload: String, dmgAsset: AppUpdateChecker.ReleaseAsset? = null): String {
        val base = "${giteeBase()}/releases/download/$tag"
        val assets = listOf(".apk", ".ipa", ".dmg", "-Setup.exe").joinToString(",") { extension ->
            val name = "app$extension"
            val fields = mutableListOf(
                "\"name\":\"$name\"",
                "\"browser_download_url\":\"$base/$name\"",
            )
            if (extension == ".dmg" && dmgAsset != null) {
                dmgAsset.size?.let { fields += "\"size\":$it" }
                dmgAsset.digest?.let { fields += "\"digest\":\"$it\"" }
            }
            "{${fields.joinToString(",")}}"
        }
        return """{"tag_name":"$tag","body":"Notes ${AppUpdateChecker.MIRROR_READY}","created_at":"2026-12-16T00:00:00Z","prerelease":false,"assets":[$assets]}"""
    }

    private fun githubReleaseJson(asset: AppUpdateChecker.ReleaseAsset): String {
        val size = asset.size?.toString() ?: "null"
        val digest = asset.digest?.let { "\"$it\"" } ?: "null"
        return """{"tag_name":"$tag","html_url":"${githubBase()}/releases/tag/$tag","draft":false,"assets":[{"name":"${asset.name}","browser_download_url":"${asset.downloadUrl}","size":$size,"digest":$digest}]}"""
    }

    private val macOsPlatform = PlatformInfo(PlatformFamily.MacOS, "macOS", isWindows = false)

    private fun macDownloader(client: HttpClient, directory: File): DesktopInstallerDownloader =
        DesktopInstallerDownloader(client, directory, macOsPlatform) { it.isFile && it.length() > 0L }

    private fun mockClient(engine: MockEngine): HttpClient = HttpClient(engine) {
        followRedirects = false
        expectSuccess = false
    }

    @Test
    fun downloaderVerifiesSha256ContentLengthProgressAndAtomicMove() = runBlocking {
        val directory = tempDir("mac-download")
        val payload = "verified-dmg-payload"
        val asset = dmgAsset(UpdateSource.GITHUB, payload)
        val requests = mutableListOf<String>()
        val client = mockClient(MockEngine { request ->
            requests += request.url.toString()
            respond(payload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, payload.length.toString()))
        })
        val progress = mutableListOf<Triple<UpdateSource, Float?, Boolean>>()
        val result = macDownloader(client, directory).download(release(UpdateSource.GITHUB, listOf(asset))) { source, fraction, switched ->
            progress += Triple(source, fraction, switched)
        }

        val complete = assertIs<DesktopInstallerDownloader.Result.Complete>(result)
        assertEquals(UpdateSource.GITHUB, complete.source)
        assertEquals(File(directory, "ready/$tag.dmg"), complete.installer)
        assertEquals(payload, complete.installer.readText())
        assertFalse(File(directory, "partial.dmg").exists())
        assertEquals(listOf(asset.downloadUrl), requests)
        assertEquals(Triple(UpdateSource.GITHUB, null, false), progress.first())
        assertEquals(1f, progress.last().second)
        assertTrue(progress.all { it.first == UpdateSource.GITHUB && !it.third })
    }

    @Test
    fun downloaderSwitchesFromGithubToGiteeMirror() = runBlocking {
        val directory = tempDir("mac-download-switch")
        val payload = "gitee-dmg-payload"
        val original = dmgAsset(UpdateSource.GITHUB, payload)
        val giteeAsset = dmgAsset(UpdateSource.GITEE, payload, digest = null, size = null)
        val giteeApi = "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag"
        val requests = mutableListOf<String>()
        val client = mockClient(MockEngine { request ->
            val url = request.url.toString()
            requests += url
            when (url) {
                original.downloadUrl -> respond("", HttpStatusCode.InternalServerError)
                giteeApi -> respond(giteeMirrorJson(payload, giteeAsset), HttpStatusCode.OK)
                giteeAsset.downloadUrl -> respond(
                    payload,
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentLength, payload.length.toString()),
                )
                else -> error("unexpected request: $url")
            }
        })
        val progress = mutableListOf<Triple<UpdateSource, Float?, Boolean>>()
        val result = macDownloader(client, directory).download(release(UpdateSource.GITHUB, listOf(original))) { source, fraction, switched ->
            progress += Triple(source, fraction, switched)
        }

        val complete = assertIs<DesktopInstallerDownloader.Result.Complete>(result)
        assertEquals(UpdateSource.GITEE, complete.source)
        assertEquals(payload, complete.installer.readText())
        assertEquals(listOf(original.downloadUrl, giteeApi, giteeAsset.downloadUrl), requests)
        assertTrue(progress.first() == Triple(UpdateSource.GITHUB, null, false))
        assertTrue(progress.any { it.first == UpdateSource.GITEE && it.second == null && it.third })
        assertTrue(progress.last().let { it.first == UpdateSource.GITEE && it.third && it.second == 1f })
        assertFalse(File(directory, "partial.dmg").exists())
    }

    @Test
    fun downloaderSwitchesFromGiteeToGithub() = runBlocking {
        val directory = tempDir("mac-download-reverse")
        val payload = "github-dmg-payload"
        val original = dmgAsset(UpdateSource.GITEE, payload)
        val fallbackAsset = AppUpdateChecker.ReleaseAsset(
            name = "app.dmg",
            downloadUrl = "${githubBase()}/releases/download/$tag/app.dmg",
            size = payload.toByteArray(Charsets.UTF_8).size.toLong(),
            digest = "sha256:${hashOf(payload)}",
        )
        val githubApi = "https://api.github.com/repos/${AppUpdateChecker.REPO}/releases/tags/$tag"
        val client = mockClient(MockEngine { request ->
            val url = request.url.toString()
            when (url) {
                original.downloadUrl -> respond("", HttpStatusCode.NotFound)
                githubApi -> respond(githubReleaseJson(fallbackAsset), HttpStatusCode.OK)
                fallbackAsset.downloadUrl -> respond(
                    payload,
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentLength, payload.length.toString()),
                )
                else -> error("unexpected request: $url")
            }
        })
        val progress = mutableListOf<Triple<UpdateSource, Float?, Boolean>>()
        val result = macDownloader(client, directory).download(release(UpdateSource.GITEE, listOf(original))) { source, fraction, switched ->
            progress += Triple(source, fraction, switched)
        }

        val complete = assertIs<DesktopInstallerDownloader.Result.Complete>(result)
        assertEquals(UpdateSource.GITHUB, complete.source)
        assertEquals(payload, complete.installer.readText())
        assertTrue(progress.any { it.first == UpdateSource.GITHUB && it.third })
    }

    @Test
    fun downloaderRejectsChecksumAndContentLengthMismatches() = runBlocking {
        val payload = "mismatch-dmg-payload"
        val cases = listOf(
            dmgAsset(UpdateSource.GITHUB, payload, digest = "sha256:" + "0".repeat(64)),
            dmgAsset(UpdateSource.GITHUB, payload, size = payload.length + 10L),
        )
        for (asset in cases) {
            val directory = tempDir("mac-download-bad")
            val giteeApi = "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag"
            val client = mockClient(MockEngine { request ->
                when (request.url.toString()) {
                    asset.downloadUrl -> respond(
                        payload,
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentLength, payload.length.toString()),
                    )
                    giteeApi -> respond("", HttpStatusCode.NotFound)
                    else -> error("unexpected request: ${request.url}")
                }
            })
            val result = macDownloader(client, directory).download(release(UpdateSource.GITHUB, listOf(asset))) { _, _, _ -> }
            assertIs<DesktopInstallerDownloader.Result.Failed>(result)
            assertFalse(File(directory, "ready/$tag.dmg").exists())
            assertFalse(File(directory, "partial.dmg").exists())
        }
    }

    @Test
    fun downloaderRejectsHttpsDowngradeRedirectAndFallsBackToMirror() = runBlocking {
        val directory = tempDir("mac-download-downgrade")
        val payload = "safe-mirror-payload"
        val original = dmgAsset(UpdateSource.GITHUB, payload)
        val giteeAsset = dmgAsset(UpdateSource.GITEE, payload, digest = null, size = null)
        val giteeApi = "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag"
        val requests = mutableListOf<String>()
        val client = mockClient(MockEngine { request ->
            val url = request.url.toString()
            requests += url
            when (url) {
                original.downloadUrl -> respond(
                    "",
                    HttpStatusCode.Found,
                    headersOf(HttpHeaders.Location, "http://insecure.example/$tag.dmg"),
                )
                giteeApi -> respond(giteeMirrorJson(payload, giteeAsset), HttpStatusCode.OK)
                giteeAsset.downloadUrl -> respond(
                    payload,
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentLength, payload.length.toString()),
                )
                else -> error("unexpected request: $url")
            }
        })
        val progress = mutableListOf<Triple<UpdateSource, Float?, Boolean>>()
        val result = macDownloader(client, directory).download(release(UpdateSource.GITHUB, listOf(original))) { source, fraction, switched ->
            progress += Triple(source, fraction, switched)
        }

        val complete = assertIs<DesktopInstallerDownloader.Result.Complete>(result)
        assertEquals(UpdateSource.GITEE, complete.source)
        assertEquals(payload, complete.installer.readText())
        assertTrue(requests.none { it.startsWith("http://") })
        assertTrue(progress.any { it.third && it.first == UpdateSource.GITEE })
    }
}
