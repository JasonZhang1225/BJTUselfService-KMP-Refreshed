package team.bjtuss.bjtuselfservice.windows.update

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppUpdateDownloadPrompt
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppUpdateDownloadUi
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.update.DesktopInstallerDownloader
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource
import team.bjtuss.bjtuselfservice.windows.bootstrap.HotpatchManifestCodec

/**
 * End-to-end regression for the Windows update download host: the real
 * [WindowsSetupUpdater.isValidInstaller] (x64 PE header check) is wired into
 * [DesktopInstallerDownloader] exactly like the production constructor, yet a
 * hotpatch ZIP must be accepted by its own ZIP-header validator on the first
 * source and must never fall through to a second patch download or the Setup.
 */
class WindowsAppUpdateDownloadsTest {
    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun waitForTerminal(downloads: WindowsAppUpdateDownloads, release: AppUpdateChecker.Release): AppUpdateDownloadPrompt =
        runBlocking {
            var terminal: AppUpdateDownloadPrompt? = null
            withTimeout(20_000) {
                while (terminal == null) {
                    val prompt = downloads.currentPrompt(release)
                    val ui = prompt?.ui
                    if (ui is AppUpdateDownloadUi.Complete || ui is AppUpdateDownloadUi.Failed) {
                        terminal = prompt
                    } else {
                        delay(20)
                    }
                }
            }
            terminal!!
        }

    private fun testClient(engine: MockEngine): HttpClient = HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = 5_000
            socketTimeoutMillis = 5_000
            requestTimeoutMillis = 30_000
        }
    }

    @Test
    fun cachedSetupMatchesTargetBuildAcrossRestartAndRetry() {
        HotpatchTestFixtures.withTemp { root ->
            val tag = "v2.0.6-KMP"
            val url = "https://github.com/${AppUpdateChecker.REPO}/releases/download/$tag/app-Setup.exe"
            val bytes = setupFixture()
            val release = AppUpdateChecker.Release(
                tagName = tag, htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases/tag/$tag",
                assets = listOf(AppUpdateChecker.ReleaseAsset("app-Setup.exe", url, bytes.size.toLong(), "sha256:${sha256(bytes)}")),
                winHotpatchBuild = 51,
            )
            val newer = release.copy(winHotpatchBuild = 52)
            val platform = PlatformInfo(PlatformFamily.MacOS, "Windows", isWindows = true)
            val updates = File(root, "updates")
            var installs = 0
            val setup = WindowsSetupUpdater(
                app = InstalledWindowsApp(File(root, "app.exe"), root), updateDirectory = updates,
                launchMonitorScript = { installs++ },
            )
            val requests = mutableListOf<String>()
            fun host(): WindowsAppUpdateDownloads {
                val client = testClient(MockEngine { request ->
                    requests += request.url.toString()
                    respond(bytes, HttpStatusCode.OK)
                })
                return WindowsAppUpdateDownloads(
                    setup, WindowsHotpatchUpdater(appDir = null), platform,
                    CoroutineScope(SupervisorJob() + Dispatchers.Default), {},
                    DesktopInstallerDownloader(client, updates, platform, setup::isValidInstaller),
                )
            }
            val first = host()
            try {
                assertIs<AppUpdateDownloadUi.Available>(first.currentPrompt(release)?.ui).onStart()
                assertIs<AppUpdateDownloadUi.Complete>(waitForTerminal(first, release).ui)
                assertIs<AppUpdateDownloadUi.Available>(first.currentPrompt(newer)?.ui)
                val resized = release.copy(assets = listOf(release.assets.single().copy(size = bytes.size + 1L)))
                assertIs<AppUpdateDownloadUi.Available>(first.currentPrompt(resized)?.ui)
            } finally {
                first.close()
            }
            val reopened = host()
            try {
                assertIs<AppUpdateDownloadUi.Complete>(reopened.currentPrompt(release)?.ui)
                assertIs<AppUpdateDownloadUi.Available>(reopened.currentPrompt(newer)?.ui)
                assertIs<AppUpdateDownloadUi.Available>(reopened.currentPrompt(release.copy(winHotpatchBuild = null))?.ui)
            } finally {
                reopened.close()
            }
            writeInstallFailure(updates, InstallFailure(tag, "elevation_cancelled"))
            val retry = host()
            try {
                assertIs<AppUpdateDownloadUi.Failed>(retry.currentPrompt(newer)?.ui).onRetry()
                assertEquals(0, installs)
                assertIs<AppUpdateDownloadUi.Complete>(waitForTerminal(retry, newer).ui)
                assertEquals(listOf(url, url), requests)
            } finally {
                retry.close()
            }

            val digest = "sha256:${sha256(bytes)}"
            val unnumbered = release.copy(
                winHotpatchBuild = null, assets = listOf(release.assets.single().copy(digest = digest)),
            )
            assertTrue(setup.recordReadyInstaller(tag, UpdateSource.GITHUB, targetDigest = digest))
            val digestHost = host()
            try {
                assertIs<AppUpdateDownloadUi.Complete>(digestHost.currentPrompt(unnumbered)?.ui)
                val changed = unnumbered.copy(assets = listOf(unnumbered.assets.single().copy(digest = "sha256:${"0".repeat(64)}")))
                assertIs<AppUpdateDownloadUi.Available>(digestHost.currentPrompt(changed)?.ui)
            } finally {
                digestHost.close()
            }
            assertTrue(setup.recordReadyInstaller(tag, UpdateSource.GITHUB))
            val legacy = host()
            try {
                assertIs<AppUpdateDownloadUi.Available>(legacy.currentPrompt(newer)?.ui)
                assertIs<AppUpdateDownloadUi.Available>(legacy.currentPrompt(release.copy(winHotpatchBuild = null))?.ui)
            } finally {
                legacy.close()
            }
        }
    }

    private fun installedAppFor(root: File): InstalledWindowsApp {
        val installDirectory = File(root, "installed").apply { mkdirs() }
        val executable = File(installDirectory, "交大自由行 KMP.exe").apply { writeBytes(byteArrayOf(1)) }
        return InstalledWindowsApp(executable, installDirectory)
    }

    private fun patchRelease(
        tag: String,
        runtime: String,
        patchName: String = "BJTUselfServiceKMP-2.0.6-KMP-build51-win-patch.zip",
        build: Int = 51,
    ): AppUpdateChecker.Release {
        val base = "https://github.com/${AppUpdateChecker.REPO}/releases/download/$tag"
        return AppUpdateChecker.Release(
            tagName = tag,
            htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases/tag/$tag",
            source = UpdateSource.GITHUB,
            assets = listOf(
                AppUpdateChecker.ReleaseAsset("app-Setup.exe", "$base/app-Setup.exe"),
                AppUpdateChecker.ReleaseAsset(patchName, "$base/$patchName"),
            ),
            winHotpatchBuild = build,
            winHotpatchRuntime = runtime,
        )
    }

    @Test
    fun missingTrustConfigSkipsHotpatchAndFallsBackToSetupDownload() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val installed = installedAppFor(root)
            val updatesRoot = File(root, "setup-updates")
            val setupUpdater = WindowsSetupUpdater(app = installed, updateDirectory = updatesRoot, launchMonitorScript = {})
            val untrustedHotpatch = WindowsHotpatchUpdater(
                appDir = fixture.appDir,
                updatesRoot = fixture.updatesRoot,
                installedApp = installed,
                publicKeyBase64 = "",
                bootstrapped = true,
                currentRunningBuild = HotpatchTestFixtures.BASE_BUILD,
            )
            assertFalse(untrustedHotpatch.supported)
            val tag = "v2.0.6-KMP"
            val setupBytes = setupFixture() + ByteArray(256)
            val original = patchRelease(tag, fixture.runtimeFingerprint)
            val release = original.copy(assets = original.assets.map {
                if (it.name.endsWith(".exe")) it.copy(digest = "sha256:${sha256(setupBytes)}") else it
            })
            val requests = mutableListOf<String>()
            val engine = MockEngine { request ->
                val url = request.url.toString()
                requests += url
                if (url.endsWith("-win-patch.zip")) error("hotpatch must not be requested without a trust key")
                respond(setupBytes, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, setupBytes.size.toString()))
            }
            val platform = PlatformInfo(PlatformFamily.MacOS, "Windows", isWindows = true)
            val downloader = DesktopInstallerDownloader(
                testClient(engine), updatesRoot, platform, setupUpdater::isValidInstaller,
            )
            val downloads = WindowsAppUpdateDownloads(
                setupUpdater,
                untrustedHotpatch,
                platform,
                CoroutineScope(SupervisorJob() + Dispatchers.Default),
                {},
                downloader,
                ioDispatcher = Dispatchers.IO,
                uiDispatcher = Dispatchers.Unconfined,
            )
            try {
                val available = assertIs<AppUpdateDownloadUi.Available>(downloads.currentPrompt(release)?.ui)
                available.onStart()
                val terminal = waitForTerminal(downloads, release)
                val complete = assertIs<AppUpdateDownloadUi.Complete>(terminal.ui)
                assertEquals("安装更新", complete.confirmLabel)
                assertTrue(complete.detail.contains("管理员权限"))
                assertEquals(listOf("${release.assets.first().downloadUrl}"), requests)
                assertTrue(setupUpdater.readyFile(tag).isFile)
                assertFalse(File(fixture.hotpatchDir, "slots/$tag-b51").exists())
            } finally {
                downloads.close()
                downloader.close()
            }
        }
    }

    @Test
    fun stagedSlotProbeAndActivationRunOffCallingThread() {
        HotpatchTestFixtures.withTemp { root ->
            runBlocking {
            val fixture = HotpatchTestFixtures.createBase(root)
            val installed = installedAppFor(root)
            val tag = "v2.0.6-KMP"
            val slot = HotpatchTestFixtures.createSlot(
                fixture, tag = tag, version = "2.0.6-KMP", build = 51,
            )
            val release = patchRelease(tag, fixture.runtimeFingerprint)
            val hookStages = Collections.synchronizedList(mutableListOf<String>())
            val hookThreads = Collections.synchronizedList(mutableListOf<String>())
            val delays = mapOf("find" to 700L, "activate" to 600L)
            val hook: (String) -> Unit = { stage ->
                hookStages += stage
                hookThreads += Thread.currentThread().name
                Thread.sleep(delays[stage] ?: 0L)
            }
            val launches = AtomicInteger(0)
            val exits = AtomicInteger(0)
            val hotpatch = WindowsHotpatchUpdater(
                appDir = fixture.appDir,
                updatesRoot = fixture.updatesRoot,
                installedApp = installed,
                publicKeyBase64 = HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
                bootstrapped = true,
                currentRunningBuild = HotpatchTestFixtures.BASE_BUILD,
                processId = 4242,
                launchReplacement = { _, _ -> launches.incrementAndGet() },
                verificationHook = hook,
            )
            val setupUpdater = WindowsSetupUpdater(
                app = installed, updateDirectory = File(root, "setup-updates"), launchMonitorScript = {},
            )
            val platform = PlatformInfo(PlatformFamily.MacOS, "Windows", isWindows = true)
            val downloads = WindowsAppUpdateDownloads(
                setupUpdater,
                hotpatch,
                platform,
                CoroutineScope(SupervisorJob() + Dispatchers.Default),
                { exits.incrementAndGet() },
                null,
                ioDispatcher = Dispatchers.IO,
                uiDispatcher = Dispatchers.Unconfined,
            )
            try {
                val callingThread = Thread.currentThread().name
                // Rendering the prompt must never run signature/hash verification inline.
                val promptStart = System.nanoTime()
                assertIs<AppUpdateDownloadUi.Available>(downloads.currentPrompt(release)?.ui)
                val promptMs = (System.nanoTime() - promptStart) / 1_000_000L
                assertTrue(promptMs < 100L, "currentPrompt blocked $promptMs ms")
                assertTrue(hookStages.isEmpty())

                val probe = async(Dispatchers.Default) { downloads.probeStagedPatch(release) }
                val probeStart = System.nanoTime()
                var maxPromptMs = 0L
                while (!probe.isCompleted) {
                    val start = System.nanoTime()
                    downloads.currentPrompt(release)
                    maxPromptMs = maxOf(maxPromptMs, (System.nanoTime() - start) / 1_000_000L)
                    delay(10)
                }
                val probeMs = (System.nanoTime() - probeStart) / 1_000_000L
                val ready = assertNotNull(probe.await())
                assertEquals(slot.build, ready.ready.build)
                assertTrue(probeMs >= 650L, "injected verification delay was not observed: ${probeMs} ms")
                assertTrue(maxPromptMs < 100L, "UI prompt stalled ${maxPromptMs} ms during verification")
                assertTrue(hookStages.contains("find"))
                assertTrue(hookThreads.none { it == callingThread }, "verification ran on calling thread: $hookThreads")
                val stagedComplete = assertIs<AppUpdateDownloadUi.Complete>(downloads.currentPrompt(release)?.ui)
                assertEquals("立即重启更新", stagedComplete.confirmLabel)

                hookStages.clear()
                hookThreads.clear()
                var maxActivationPromptMs = 0L
                val activationStart = System.nanoTime()
                val clickStart = System.nanoTime()
                stagedComplete.onInstall?.invoke()
                val clickMs = (System.nanoTime() - clickStart) / 1_000_000L
                assertTrue(clickMs < 100L, "restart click blocked $clickMs ms on validation")
                while (exits.get() == 0 && (System.nanoTime() - activationStart) / 1_000_000L < 10_000L) {
                    val start = System.nanoTime()
                    downloads.currentPrompt(release)
                    maxActivationPromptMs = maxOf(maxActivationPromptMs, (System.nanoTime() - start) / 1_000_000L)
                    delay(10)
                }
                val activationMs = (System.nanoTime() - activationStart) / 1_000_000L
                assertEquals(1, launches.get(), "replacement process should start after background validation")
                assertEquals(1, exits.get())
                assertTrue(activationMs >= 550L, "injected activation delay was not observed: $activationMs ms")
                assertTrue(maxActivationPromptMs < 100L, "UI prompt stalled ${maxActivationPromptMs} ms during activation")
                assertTrue(hookStages.contains("activate"))
                assertTrue(hookThreads.none { it == callingThread }, "activation verification ran on calling thread: $hookThreads")
                assertEquals(
                    HotpatchManifestCodec.ActiveState(slot.slotName, "", 0),
                    HotpatchTestFixtures.readActive(fixture),
                )
            } finally {
                downloads.close()
            }
            }
        }
    }

    @Test
    fun downloadPreparationVerificationRunsOffUiThread() {
        HotpatchTestFixtures.withTemp { root ->
            runBlocking {
            val fixture = HotpatchTestFixtures.createBase(root)
            val installed = installedAppFor(root)
            val tag = "v2.0.6-KMP"
            val slot = HotpatchTestFixtures.createSlot(
                fixture, tag = tag, version = "2.0.6-KMP", build = 51, writeDirectory = false,
            )
            val zipSource = slot.toZip(File(root, "downloads/patch.zip"))
            val zipBytes = zipSource.readBytes()
            zipSource.delete()
            val base = "https://github.com/${AppUpdateChecker.REPO}/releases/download/$tag"
            val patchName = "BJTUselfServiceKMP-2.0.6-KMP-build51-win-patch.zip"
            val release = AppUpdateChecker.Release(
                tagName = tag,
                htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases/tag/$tag",
                source = UpdateSource.GITHUB,
                assets = listOf(
                    AppUpdateChecker.ReleaseAsset("app-Setup.exe", "$base/app-Setup.exe"),
                    AppUpdateChecker.ReleaseAsset(
                        patchName,
                        "$base/$patchName",
                        size = zipBytes.size.toLong(),
                        digest = "sha256:${sha256(zipBytes)}",
                    ),
                ),
                winHotpatchBuild = 51,
                winHotpatchRuntime = fixture.runtimeFingerprint,
            )
            val hookStages = Collections.synchronizedList(mutableListOf<String>())
            val hookThreads = Collections.synchronizedList(mutableListOf<String>())
            val hook: (String) -> Unit = { stage ->
                hookStages += stage
                hookThreads += Thread.currentThread().name
                if (stage == "prepare") Thread.sleep(600L)
            }
            val hotpatch = WindowsHotpatchUpdater(
                appDir = fixture.appDir,
                updatesRoot = fixture.updatesRoot,
                installedApp = installed,
                publicKeyBase64 = HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
                bootstrapped = true,
                currentRunningBuild = HotpatchTestFixtures.BASE_BUILD,
                processId = 4242,
                launchReplacement = { _, _ -> },
                verificationHook = hook,
            )
            val updatesRoot = File(root, "setup-updates")
            val setupUpdater = WindowsSetupUpdater(app = installed, updateDirectory = updatesRoot, launchMonitorScript = {})
            val requests = Collections.synchronizedList(mutableListOf<String>())
            val giteeApi = "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag"
            val engine = MockEngine { request ->
                val url = request.url.toString()
                requests += url
                when (url) {
                    "$base/$patchName" -> respond(
                        zipBytes, HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, zipBytes.size.toString()),
                    )
                    giteeApi -> respond("not found", HttpStatusCode.NotFound)
                    else -> error("Unexpected request $url")
                }
            }
            val platform = PlatformInfo(PlatformFamily.MacOS, "Windows", isWindows = true)
            val downloader = DesktopInstallerDownloader(
                testClient(engine), updatesRoot, platform, setupUpdater::isValidInstaller,
            )
            val downloads = WindowsAppUpdateDownloads(
                setupUpdater,
                hotpatch,
                platform,
                CoroutineScope(SupervisorJob() + Dispatchers.Default),
                {},
                downloader,
                ioDispatcher = Dispatchers.IO,
                uiDispatcher = Dispatchers.Unconfined,
            )
            try {
                val callingThread = Thread.currentThread().name
                val available = assertIs<AppUpdateDownloadUi.Available>(downloads.currentPrompt(release)?.ui)
                val clickStart = System.nanoTime()
                available.onStart()
                val clickMs = (System.nanoTime() - clickStart) / 1_000_000L
                assertTrue(clickMs < 100L, "start download click blocked $clickMs ms on verification")
                assertIs<AppUpdateDownloadUi.Downloading>(downloads.currentPrompt(release)?.ui)

                val start = System.nanoTime()
                var terminal: AppUpdateDownloadPrompt? = null
                var maxPromptMs = 0L
                while (terminal == null && (System.nanoTime() - start) / 1_000_000L < 15_000L) {
                    val promptStart = System.nanoTime()
                    val prompt = downloads.currentPrompt(release)
                    maxPromptMs = maxOf(maxPromptMs, (System.nanoTime() - promptStart) / 1_000_000L)
                    val ui = prompt?.ui
                    if (ui is AppUpdateDownloadUi.Complete || ui is AppUpdateDownloadUi.Failed) terminal = prompt
                    else delay(10)
                }
                val elapsedMs = (System.nanoTime() - start) / 1_000_000L
                val complete = assertIs<AppUpdateDownloadUi.Complete>(assertNotNull(terminal).ui)
                assertEquals("立即重启更新", complete.confirmLabel)
                assertTrue(elapsedMs >= 550L, "injected prepare delay was not observed: $elapsedMs ms")
                assertTrue(maxPromptMs < 100L, "UI prompt stalled ${maxPromptMs} ms during prepare")
                assertTrue(hookStages.contains("prepare"))
                assertTrue(hookThreads.none { it == callingThread }, "prepare verification ran on UI thread: $hookThreads")
                assertEquals(listOf("$base/$patchName"), requests)
                assertEquals(File(fixture.hotpatchDir, "slots/$tag-b51"), hotpatch.findReadySlot(tag, 51)?.slotDirectory)
            } finally {
                downloads.close()
                downloader.close()
            }
            }
        }
    }

    @Test
    fun setupFallbackOnlyDownloadsTheRequestedBuildFromMirror() {
        HotpatchTestFixtures.withTemp { root ->
            val tag = "v2.0.6-KMP"
            val primary = "https://github.com/${AppUpdateChecker.REPO}/releases/download/$tag/app-Setup.exe"
            val mirror = "https://gitee.com/${AppUpdateChecker.GITEE_REPO}/releases/download/$tag"
            val lookup = "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag"
            val release = AppUpdateChecker.Release(
                tagName = tag, htmlUrl = primary,
                assets = listOf(AppUpdateChecker.ReleaseAsset("app-Setup.exe", primary, digest = "sha256:${sha256(setupFixture())}")),
                winHotpatchBuild = 52,
            )
            val assets = listOf("app.apk", "app.ipa", "app.dmg", "app-Setup.exe").joinToString(",") { name ->
                """{"name":"$name","browser_download_url":"$mirror/$name"}"""
            }
            val platform = PlatformInfo(PlatformFamily.MacOS, "Windows", isWindows = true)
            for (build in listOf(51, 52)) {
                val body = "${AppUpdateChecker.MIRROR_READY} <!-- bjtu-win-hotpatch:v1 build=$build runtime=${"a".repeat(64)} -->"
                val requests = mutableListOf<String>()
                val client = testClient(MockEngine { request ->
                    val url = request.url.toString()
                    requests += url
                    when (url) {
                        primary -> respond("unavailable", HttpStatusCode.ServiceUnavailable)
                        lookup -> respond("""{"tag_name":"$tag","body":"$body","assets":[$assets]}""")
                        "$mirror/app-Setup.exe" -> respond(setupFixture())
                        else -> error("Unexpected request $url")
                    }
                })
                val setup = WindowsSetupUpdater(
                    app = InstalledWindowsApp(File(root, "app.exe"), root), updateDirectory = File(root, "updates-$build"),
                    launchMonitorScript = { error("Unexpected install") },
                )
                val host = WindowsAppUpdateDownloads(
                    setup, WindowsHotpatchUpdater(appDir = null), platform,
                    CoroutineScope(SupervisorJob() + Dispatchers.Default), {},
                    DesktopInstallerDownloader(client, setup.updateDirectory, platform, setup::isValidInstaller),
                )
                try {
                    assertIs<AppUpdateDownloadUi.Available>(host.currentPrompt(release)?.ui).onStart()
                    val terminal = waitForTerminal(host, release)
                    if (build == 51) {
                        assertIs<AppUpdateDownloadUi.Failed>(terminal.ui)
                        assertEquals(listOf(primary, lookup), requests)
                        assertFalse(setup.readyFile(tag).exists())
                    } else {
                        assertEquals(UpdateSource.GITEE, assertIs<AppUpdateDownloadUi.Complete>(terminal.ui).source)
                        assertEquals(listOf(primary, lookup, "$mirror/app-Setup.exe"), requests)
                        assertEquals(52, setup.settleUpdateDownloads().ready?.targetBuild)
                    }
                } finally {
                    host.close()
                }
            }
        }
    }

    @Test
    fun hotpatchZipPassesDefaultSetupValidatorWiringWithoutRedownloadOrSetupFallback() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val installDirectory = File(root, "installed").apply { mkdirs() }
            val executable = File(installDirectory, "交大自由行 KMP.exe").apply { writeBytes(byteArrayOf(1)) }
            val installed = InstalledWindowsApp(executable, installDirectory)
            val updatesRoot = File(root, "setup-updates")
            val setupUpdater = WindowsSetupUpdater(app = installed, updateDirectory = updatesRoot)
            val hotpatchUpdater = WindowsHotpatchUpdater(
                appDir = fixture.appDir,
                updatesRoot = fixture.updatesRoot,
                installedApp = installed,
                publicKeyBase64 = HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
                bootstrapped = true,
                currentRunningBuild = HotpatchTestFixtures.BASE_BUILD,
            )
            val tag = "v2.0.6-KMP"
            val slot = HotpatchTestFixtures.createSlot(
                fixture, tag = tag, version = "2.0.6-KMP", build = 51, writeDirectory = false,
            )
            val zipSource = slot.toZip(File(root, "downloads/patch.zip"))
            val zipBytes = zipSource.readBytes()
            assertTrue(hasZipMagic(zipBytes.copyOfRange(0, 4)))
            assertFalse(setupUpdater.isValidInstaller(zipSource), "precondition: Setup validator rejects a ZIP")
            zipSource.delete()

            val base = "https://github.com/${AppUpdateChecker.REPO}/releases/download/$tag"
            val patchName = "BJTUselfServiceKMP-2.0.6-KMP-build51-win-patch.zip"
            val patchAsset = AppUpdateChecker.ReleaseAsset(
                name = patchName,
                downloadUrl = "$base/$patchName",
                size = zipBytes.size.toLong(),
                digest = "sha256:${sha256(zipBytes)}",
            )
            val setupBytes = setupFixture() + ByteArray(1024)
            val setupAsset = AppUpdateChecker.ReleaseAsset(
                name = "app-Setup.exe", downloadUrl = "$base/app-Setup.exe", digest = "sha256:${sha256(setupBytes)}",
            )
            val release = AppUpdateChecker.Release(
                tagName = tag,
                htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases/tag/$tag",
                source = UpdateSource.GITHUB,
                assets = listOf(setupAsset, patchAsset),
                winHotpatchBuild = 51,
                winHotpatchRuntime = fixture.runtimeFingerprint,
            )
            val requests = mutableListOf<String>()
            val giteeApi = "https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/$tag"
            val engine = MockEngine { request ->
                val url = request.url.toString()
                requests += url
                when (url) {
                    patchAsset.downloadUrl -> respond(
                        zipBytes,
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentLength, zipBytes.size.toString()),
                    )
                    giteeApi -> respond("not found", HttpStatusCode.NotFound)
                    setupAsset.downloadUrl -> respond(
                        setupBytes,
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentLength, setupBytes.size.toString()),
                    )
                    else -> error("Unexpected request $url")
                }
            }
            val platform = PlatformInfo(PlatformFamily.MacOS, "Windows", isWindows = true)
            // Mirrors WindowsAppUpdateDownloads's default downloader wiring: the
            // shared downloader is constructed with the Setup-only validator.
            val downloader = DesktopInstallerDownloader(
                testClient(engine),
                updatesRoot,
                platform,
                setupUpdater::isValidInstaller,
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val downloads = WindowsAppUpdateDownloads(
                updater = setupUpdater,
                hotpatchUpdater = hotpatchUpdater,
                platform = platform,
                scope = scope,
                onBeforeExit = {},
                providedDownloader = downloader,
            )
            try {
                val initialPrompt = assertNotNull(downloads.currentPrompt(release))
                val available = assertIs<AppUpdateDownloadUi.Available>(initialPrompt.ui)
                available.onStart()

                val terminal = waitForTerminal(downloads, release)
                val complete = assertIs<AppUpdateDownloadUi.Complete>(terminal.ui)
                assertEquals("立即重启更新", complete.confirmLabel)
                assertEquals(UpdateSource.GITHUB, complete.source)
                assertTrue(complete.detail.contains("增量更新"))
                val ready = assertNotNull(hotpatchUpdater.findReadySlot(tag, 51))
                assertEquals(File(fixture.hotpatchDir, "slots/$tag-b51"), ready.slotDirectory)
                assertTrue(File(ready.slotDirectory, "manifest.sig").isFile)
                assertEquals(listOf(patchAsset.downloadUrl), requests)
                assertFalse(File(updatesRoot, "ready/$tag-Setup.exe").exists())
                assertTrue(updatesRoot.resolve("ready").listFiles().orEmpty().isEmpty())
            } finally {
                downloads.close()
                downloader.close()
            }
        }
    }
}
