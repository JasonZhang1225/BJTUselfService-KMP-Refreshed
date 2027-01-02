package team.bjtuss.bjtuselfservice.shared.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.settings.UpdateCheckState
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpResponse
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import kotlin.test.*

class UpdateSourceTest {
    private val github = """[{"tag_name":"v9.0.0-KMP","html_url":"https://github.com/release","prerelease":true}]"""
    private fun mirror(
        tag: String = "v9.0.0-KMP",
        ready: Boolean = true,
        missing: String = "",
        unsafe: Boolean = false,
        test: Boolean = false,
        notes: String = "Notes",
        hotpatch: String? = null,
        patch: Boolean = false,
        patchName: String = "app-win-patch.zip",
    ): String {
        val installers = listOf("apk", "ipa", "dmg", "exe").filter { it != missing }.map { ext ->
            val name = if (ext == "exe") "app-Setup.exe" else "app.$ext"
            val url = if (unsafe) "https://example.com/$name" else "https://gitee.com/${AppUpdateChecker.GITEE_REPO}/releases/download/$tag/$name"
            """{"name":"$name","browser_download_url":"$url"}"""
        }
        val extras = if (patch) {
            listOf("""{"name":"$patchName","browser_download_url":"https://gitee.com/${AppUpdateChecker.GITEE_REPO}/releases/download/$tag/$patchName"}""")
        } else emptyList()
        val files = (installers + extras).joinToString(",")
        val markerBody = if (ready) "$notes ${AppUpdateChecker.MIRROR_READY}${if (test) " ${AppUpdateChecker.MIRROR_TEST}" else ""}" else notes
        val body = if (hotpatch != null) "$hotpatch\n$markerBody" else markerBody
        return """{"tag_name":"$tag","body":"${jsonEscape(body)}","created_at":"2026-10-22T15:00:00Z","prerelease":$test,"assets":[$files]}"""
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
    private class Transport(val respond: suspend (SchoolHttpRequest) -> SchoolHttpResponse) : SchoolHttpTransport {
        val urls = mutableListOf<String>()
        override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse = error("Must use public client")
        override suspend fun executePublic(request: SchoolHttpRequest): SchoolHttpResponse {
            urls += request.url
            return respond(request)
        }
        override fun clearSession() = Unit
    }
    private fun response(body: String, status: Int = 200) = SchoolHttpResponse(status, "https://example.com", body = body.encodeToByteArray())

    private val android = PlatformInfo(PlatformFamily.Android, "Android")
    private val patch = AppUpdateChecker.AndroidPatch("bjtu_50_123_1", "v2.0.6", 2, null)
    private val revoke = "android-${patch.baseId}-3.revoke"

    private fun githubRelease(tag: String, vararg extra: String): String {
        val prefix = "https://github.com/${AppUpdateChecker.REPO}/releases/download/$tag/"
        val assets = (listOf("app.apk") + extra).joinToString(",") {
            """{"name":"$it","browser_download_url":"$prefix$it"}"""
        }
        return """{"tag_name":"$tag","html_url":"https://github.com/release","assets":[$assets]}"""
    }

    private fun withRunningPatch(block: suspend () -> Unit) = runBlocking {
        val previous = AppUpdateChecker.runningAndroidPatch
        try {
            AppUpdateChecker.installRunningAndroidPatch(patch)
            block()
        } finally {
            AppUpdateChecker.installRunningAndroidPatch(previous)
        }
    }

    @Test fun automaticAndManualChecksKeepLatestApkAndFindWithdrawalInSamePage() = withRunningPatch {
        val transport = Transport {
            response("[${githubRelease("v2.0.7")},${githubRelease(patch.tag, revoke)}]")
        }
        val coordinator = AppUpdateCoordinator(
            preferencesProvider = { AppPreferences() },
            updatePreferences = { true },
            fetchLatest = { AppUpdateChecker.fetchLatest(transport, it, android) },
            platform = android,
        )
        val settings = SettingsScreenModel(
            initialPreferences = AppPreferences(),
            persistPreferences = { true },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = { AppUpdateChecker.fetchLatest(transport, platform = android) },
            platform = android,
        )
        coordinator.checkForUpdate(silentOnMiss = true)
        settings.checkForUpdate(silentOnMiss = false)
        for (state in listOf(coordinator.state.value, settings.state.value.updateCheck)) {
            val done = assertIs<UpdateCheckState.Done>(state)
            assertTrue(done.hasUpdate)
            assertEquals("v2.0.7", done.release.tagName)
            assertTrue(AppUpdateChecker.installerDownloadUrl(done.release, android)!!.endsWith("/v2.0.7/app.apk"))
            val original = assertNotNull(done.release.androidWithdrawal)
            assertEquals(patch.tag, original.tagName)
            assertTrue(patch.nextAction(original, android)!!.revoke)
        }
        assertEquals(2, transport.urls.size)
    }

    @Test fun missingRunningTagUsesActualFallbackSourceAndRequiresCompleteMirror() = withRunningPatch {
        for (ready in listOf(true, false)) {
            val transport = Transport {
                when {
                    it.url.startsWith("https://api.github.com/") -> response("", 503)
                    it.url.endsWith("/tags/${patch.tag}") ->
                        response(mirror(patch.tag, ready = ready, patch = true, patchName = revoke))
                    else -> response("[${mirror("v2.0.7")}]")
                }
            }
            val latest = assertIs<AppUpdateChecker.Result.Success>(
                AppUpdateChecker.fetchLatest(transport, platform = android),
            ).release
            assertEquals("v2.0.7", latest.tagName)
            assertEquals(ready, latest.androidWithdrawal != null)
            assertEquals("https://gitee.com/api/v5/repos/${AppUpdateChecker.GITEE_REPO}/releases/tags/${patch.tag}", transport.urls.last())
        }
    }

    @Test fun invalidOrFailedTaggedLookupLeavesNewInstallerAvailable() = withRunningPatch {
        for (invalid in listOf(
            response("", 404), response("malformed"), response(githubRelease("v2.0.5", revoke)),
            response(githubRelease(patch.tag, revoke.replace("-3.", "-2."))),
            response(githubRelease(patch.tag, "android-other-3.revoke")),
            response(githubRelease(patch.tag, revoke, "android-${patch.baseId}-4.patch")),
            response(githubRelease(patch.tag, revoke).replace("https://github.com/", "https://example.org/")),
            response(githubRelease(patch.tag, revoke).replaceFirst("{", """{"draft":true,""")),
        )) {
            val transport = Transport { if (it.url.endsWith("/releases")) response("[${githubRelease("v2.0.7")}]") else invalid }
            val latest = assertIs<AppUpdateChecker.Result.Success>(
                AppUpdateChecker.fetchLatest(transport, UpdateSource.GITHUB, android),
            ).release
            assertEquals("v2.0.7", latest.tagName)
            assertNull(latest.androidWithdrawal)
            assertEquals("https://api.github.com/repos/${AppUpdateChecker.REPO}/releases/tags/${patch.tag}", transport.urls.last())
        }
    }

    @Test fun withdrawalSurvivesOlderLatestAndCancellationPropagates() = withRunningPatch {
        val transport = Transport {
            if (it.url.endsWith("/releases")) response("[${githubRelease("v2.0.5")}]")
            else response(githubRelease(patch.tag, revoke))
        }
        val result = assertIs<AppUpdateChecker.Result.Success>(AppUpdateChecker.fetchLatest(transport, platform = android))
        assertEquals(patch.tag, result.release.tagName)
        assertTrue(AppUpdateChecker.isNewerForPlatform(result.release, android))
        val cancelled = Transport {
            if (it.url.endsWith("/releases")) response(github) else throw CancellationException("cancel lookup")
        }
        assertFailsWith<CancellationException> { AppUpdateChecker.fetchLatest(cancelled, platform = android) }
        AppUpdateChecker.fetchLatest(cancelled, platform = PlatformInfo(PlatformFamily.IOS, "iOS"))
        assertEquals(3, cancelled.urls.size)
    }

    @Test fun disposableTestMarkerSurvivesRetaggingWithoutLeakingIntoNotes() = runBlocking {
        val release = assertIs<AppUpdateChecker.Result.Success>(AppUpdateChecker.fetchLatest(
            Transport { response("[${mirror(tag = "v2.0.0", test = true)}]") }, UpdateSource.GITEE)).release
        assertTrue(release.disposableTest)
        assertEquals("Notes", release.body)
    }

    @Test fun installerLinksMatchAllFourPlatformsAndActualSource() {
        val platforms = listOf(
            team.bjtuss.bjtuselfservice.shared.PlatformInfo(team.bjtuss.bjtuselfservice.shared.PlatformFamily.Android, "Android") to ".apk",
            team.bjtuss.bjtuselfservice.shared.PlatformInfo(team.bjtuss.bjtuselfservice.shared.PlatformFamily.IOS, "iOS") to ".ipa",
            team.bjtuss.bjtuselfservice.shared.PlatformInfo(team.bjtuss.bjtuselfservice.shared.PlatformFamily.MacOS, "macOS") to ".dmg",
            team.bjtuss.bjtuselfservice.shared.PlatformInfo(team.bjtuss.bjtuselfservice.shared.PlatformFamily.MacOS, "Windows", isWindows = true) to "-Setup.exe",
        )
        for (source in listOf(UpdateSource.GITHUB, UpdateSource.GITEE)) {
            val base = if (source == UpdateSource.GITHUB) "https://github.com/${AppUpdateChecker.REPO}" else "https://gitee.com/${AppUpdateChecker.GITEE_REPO}"
            val assets = platforms.map { (_, ext) -> AppUpdateChecker.ReleaseAsset("app$ext", "$base/releases/download/v9.0.0/app$ext") }
            val release = AppUpdateChecker.Release("v9.0.0", htmlUrl = base, source = source, assets = assets)
            for ((platform, ext) in platforms) {
                assertEquals("$base/releases/download/v9.0.0/app$ext", AppUpdateChecker.installerDownloadUrl(release, platform))
                assertNull(AppUpdateChecker.installerDownloadUrl(release.copy(assets = emptyList()), platform))
                assertNull(AppUpdateChecker.installerDownloadUrl(release.copy(assets = assets.map { it.copy(downloadUrl = "https://example.com/installer") }), platform))
            }
        }
    }

    @Test fun githubAndGiteeResponsesPreserveInstallerAssets() = runBlocking {
        val gitee = assertIs<AppUpdateChecker.Result.Success>(AppUpdateChecker.fetchLatest(Transport { response("[${mirror()}]") }, UpdateSource.GITEE)).release
        assertEquals(4, gitee.assets.size)
        val platform = team.bjtuss.bjtuselfservice.shared.PlatformInfo(team.bjtuss.bjtuselfservice.shared.PlatformFamily.MacOS, "macOS")
        assertTrue(AppUpdateChecker.installerDownloadUrl(gitee, platform)!!.endsWith("app.dmg"))
        val withAssets = github.replace("\"prerelease\":true", "\"prerelease\":true,\"assets\":[{\"name\":\"app.dmg\",\"browser_download_url\":\"https://github.com/${AppUpdateChecker.REPO}/releases/download/v9.0.0-KMP/app.dmg\"}]")
        val gh = assertIs<AppUpdateChecker.Result.Success>(AppUpdateChecker.fetchLatest(Transport { response(withAssets) }, UpdateSource.GITHUB)).release
        assertTrue(AppUpdateChecker.installerDownloadUrl(gh, platform)!!.contains("github.com"))
    }

    @Test fun automaticUsesGithubAndPreservesEmergencyPrerelease() = runBlocking {
        val transport = Transport { response(github) }
        val release = assertIs<AppUpdateChecker.Result.Success>(AppUpdateChecker.fetchLatest(transport)).release
        assertEquals(UpdateSource.GITHUB, release.source)
        assertTrue(release.prerelease)
        assertEquals(1, transport.urls.size)
    }

    @Test fun automaticFallsBackForHttpParseEmptyAndNetworkFailures() = runBlocking {
        for (failure in listOf<suspend () -> SchoolHttpResponse>(
            { response("rate limited", 403) }, { response("bad gateway", 502) },
            { response("<html>login</html>") }, { response("[]") }, { throw IllegalStateException("offline") },
        )) {
            val transport = Transport { if (it.url.contains("api.github.com")) failure() else response("[${mirror()}]") }
            val release = assertIs<AppUpdateChecker.Result.Success>(AppUpdateChecker.fetchLatest(transport)).release
            assertEquals(UpdateSource.GITEE, release.source)
            assertEquals("Notes", release.body)
            assertEquals("https://gitee.com/${AppUpdateChecker.GITEE_REPO}/releases/tag/v9.0.0-KMP", release.htmlUrl)
            assertEquals(2, transport.urls.size)
        }
    }

    @Test fun explicitModesNeverContactOtherSource() = runBlocking {
        for (source in listOf(UpdateSource.GITHUB, UpdateSource.GITEE)) {
            val transport = Transport { response("failure", 500) }
            assertIs<AppUpdateChecker.Result.Unavailable>(AppUpdateChecker.fetchLatest(transport, source))
            assertEquals(1, transport.urls.size)
            assertEquals(source == UpdateSource.GITHUB, transport.urls.single().contains("api.github.com"))
        }
    }

    @Test fun incompleteMirrorUnsafeLinksAndInvalidTagsAreIgnored() = runBlocking {
        for (body in listOf(mirror(ready = false), mirror(missing = "exe"), mirror(unsafe = true), mirror(tag = "not-a-version"))) {
            assertIs<AppUpdateChecker.Result.Unavailable>(AppUpdateChecker.fetchLatest(Transport { response("[$body]") }, UpdateSource.GITEE))
        }
    }

    @Test fun oldMirrorRetriedLaterCannotReplaceNewerRelease() = runBlocking {
        val transport = Transport { response("[${mirror("v8.0.0-KMP")},${mirror("v10.0.0-EmergencyFix1")},${mirror("v9.0.0-KMP")},${mirror("v11.0.0-KMP", ready = false)}]") }
        val release = assertIs<AppUpdateChecker.Result.Success>(AppUpdateChecker.fetchLatest(transport, UpdateSource.GITEE)).release
        assertEquals("v10.0.0-EmergencyFix1", release.tagName)
    }

    @Test fun githubDraftsAreSkippedAsBefore() = runBlocking {
        val transport = Transport { response("""[{"tag_name":"v99","html_url":"https://example.com","draft":true},${github.removePrefix("[").removeSuffix("]")}]""") }
        assertEquals("v9.0.0-KMP", assertIs<AppUpdateChecker.Result.Success>(AppUpdateChecker.fetchLatest(transport)).release.tagName)
    }

    @Test fun githubTimeoutFallsBackAfterFiveSeconds() = runBlocking {
        val started = kotlin.time.TimeSource.Monotonic.markNow()
        val transport = Transport {
            if (it.url.contains("api.github.com")) kotlinx.coroutines.delay(60_000L)
            response("[${mirror()}]")
        }
        assertEquals(UpdateSource.GITEE, assertIs<AppUpdateChecker.Result.Success>(AppUpdateChecker.fetchLatest(transport)).release.source)
        assertEquals(2, transport.urls.size)
        assertTrue(started.elapsedNow().inWholeMilliseconds in 4_900L..10_000L)
    }

    @Test fun cancellationNeverTriggersFallback() = runBlocking {
        val transport = Transport { throw CancellationException("closed") }
        assertFailsWith<CancellationException> { AppUpdateChecker.fetchLatest(transport) }
        assertEquals(1, transport.urls.size)
    }

    private val runtimeHex = "0123456789abcdef".repeat(4)

    private fun hotpatchComment(build: Int = 51, runtime: String = runtimeHex): String =
        "<!-- bjtu-win-hotpatch:v1 build=$build runtime=$runtime -->"

    private fun githubReleaseJson(
        tag: String = "v9.0.0-KMP",
        body: String? = null,
        assetsJson: String = "",
    ): String {
        val bodyField = if (body != null) ",\"body\":\"" + jsonEscape(body) + "\"" else ""
        return "{\"tag_name\":\"$tag\",\"html_url\":\"https://github.com/release\"$bodyField,\"assets\":[$assetsJson]}"
    }

    @Test fun githubListExtractsHotpatchMetadataAndStripsComment() = runBlocking {
        val comment = hotpatchComment(runtime = runtimeHex.uppercase())
        val body = "$comment\nREADME 说明\n\n- 修复内容\n"
        val json = "[" + githubReleaseJson(body = body) + "]"
        val release = assertIs<AppUpdateChecker.Result.Success>(
            AppUpdateChecker.fetchLatest(Transport { response(json) }, UpdateSource.GITHUB),
        ).release
        assertEquals(51, release.winHotpatchBuild)
        assertEquals(runtimeHex, release.winHotpatchRuntime)
        assertEquals("README 说明\n\n- 修复内容", release.body)
        assertFalse(release.body!!.contains("bjtu-win-hotpatch"))
    }

    @Test fun giteeListExtractsHotpatchMetadataAndKeepsExtraPatchAsset() = runBlocking {
        val json = mirror(hotpatch = hotpatchComment(build = 52), patch = true, notes = "README 说明")
        val release = assertIs<AppUpdateChecker.Result.Success>(
            AppUpdateChecker.fetchLatest(Transport { response("[$json]") }, UpdateSource.GITEE),
        ).release
        assertEquals(52, release.winHotpatchBuild)
        assertEquals(runtimeHex, release.winHotpatchRuntime)
        assertEquals("README 说明", release.body)
        assertEquals(5, release.assets.size)
        val patch = assertNotNull(AppUpdateChecker.winHotpatchAsset(release))
        assertEquals("app-win-patch.zip", patch.name)
        assertTrue(patch.downloadUrl.endsWith("/releases/download/v9.0.0-KMP/app-win-patch.zip"))
    }

    @Test fun decodeTaggedReleaseParsesGithubAndGiteeHotpatchMetadata() {
        val spacedComment = "<!--\n  bjtu-win-hotpatch:v1\n  build = 53 \n  runtime = ${runtimeHex.uppercase()}\n-->"
        val githubJson = githubReleaseJson(tag = "v2.0.5-Alpha", body = "$spacedComment\n\nREADME\n")
        val github = assertNotNull(AppUpdateChecker.decodeTaggedRelease(UpdateSource.GITHUB, "v2.0.5-Alpha", githubJson))
        assertEquals(53, github.winHotpatchBuild)
        assertEquals(runtimeHex, github.winHotpatchRuntime)
        assertEquals("README", github.body)

        val giteeJson = mirror(tag = "v2.0.5-Alpha", hotpatch = hotpatchComment(build = 54), patch = true, notes = "README 说明")
        val gitee = assertNotNull(AppUpdateChecker.decodeTaggedRelease(UpdateSource.GITEE, "v2.0.5-Alpha", giteeJson))
        assertEquals(54, gitee.winHotpatchBuild)
        assertEquals(runtimeHex, gitee.winHotpatchRuntime)
        assertEquals("README 说明", gitee.body)
        assertNotNull(AppUpdateChecker.winHotpatchAsset(gitee))
        assertNull(AppUpdateChecker.decodeTaggedRelease(UpdateSource.AUTO, "v2.0.5-Alpha", giteeJson))
    }

    @Test fun malformedHotpatchMetadataIsStrippedAndIgnored() = runBlocking {
        val malformed = listOf(
            "<!-- bjtu-win-hotpatch:v1 build=0 runtime=$runtimeHex -->",
            "<!-- bjtu-win-hotpatch:v1 build=abc runtime=$runtimeHex -->",
            "<!-- bjtu-win-hotpatch:v1 build=-51 runtime=$runtimeHex -->",
            "<!-- bjtu-win-hotpatch:v1 build=51 runtime=${runtimeHex.dropLast(1)} -->",
            "<!-- bjtu-win-hotpatch:v1 build=51 runtime=${runtimeHex.dropLast(1)}z -->",
            "<!-- bjtu-win-hotpatch:v1 build=51 -->",
            "<!-- bjtu-win-hotpatch:v1 runtime=$runtimeHex -->",
            "<!-- bjtu-win-hotpatch:v1 build=51 runtime=$runtimeHex extra=1 -->",
            "<!-- bjtu-win-hotpatch:v1 build=51 build=52 runtime=$runtimeHex -->",
            "<!-- bjtu-win-hotpatch:v1 -->",
        )
        for (comment in malformed) {
            val body = "README 说明\n\n$comment\n"
            val release = assertIs<AppUpdateChecker.Result.Success>(
                AppUpdateChecker.fetchLatest(Transport { response("[" + githubReleaseJson(body = body) + "]") }, UpdateSource.GITHUB),
            ).release
            assertNull(release.winHotpatchBuild)
            assertNull(release.winHotpatchRuntime)
            assertEquals("README 说明", release.body)
            val tagged = assertNotNull(AppUpdateChecker.decodeTaggedRelease(UpdateSource.GITHUB, "v9.0.0-KMP", githubReleaseJson(body = body)))
            assertNull(tagged.winHotpatchBuild)
            assertNull(tagged.winHotpatchRuntime)
            assertEquals("README 说明", tagged.body)
        }
        val giteeJson = mirror(hotpatch = "<!-- bjtu-win-hotpatch:v1 build=0 runtime=xyz -->", patch = true, notes = "README 说明")
        val gitee = assertIs<AppUpdateChecker.Result.Success>(
            AppUpdateChecker.fetchLatest(Transport { response("[$giteeJson]") }, UpdateSource.GITEE),
        ).release
        assertNull(gitee.winHotpatchBuild)
        assertNull(gitee.winHotpatchRuntime)
        assertEquals("README 说明", gitee.body)
        assertNotNull(AppUpdateChecker.winHotpatchAsset(gitee))
        Unit
    }

    @Test fun onlyV1HotpatchMetadataIsAccepted() {
        val v2 = "<!-- bjtu-win-hotpatch:v2 build=51 runtime=$runtimeHex -->\nREADME"
        val release = assertNotNull(AppUpdateChecker.decodeTaggedRelease(UpdateSource.GITHUB, "v9.0.0-KMP", githubReleaseJson(body = v2)))
        assertNull(release.winHotpatchBuild)
        assertNull(release.winHotpatchRuntime)
    }

    @Test fun giteeExtraPatchAssetDoesNotBypassInstallerCompleteness() = runBlocking {
        val missingSetup = mirror(missing = "exe", patch = true, hotpatch = hotpatchComment())
        assertIs<AppUpdateChecker.Result.Unavailable>(AppUpdateChecker.fetchLatest(Transport { response("[$missingSetup]") }, UpdateSource.GITEE))
        val notReady = mirror(ready = false, patch = true, hotpatch = hotpatchComment())
        assertIs<AppUpdateChecker.Result.Unavailable>(AppUpdateChecker.fetchLatest(Transport { response("[$notReady]") }, UpdateSource.GITEE))
        val complete = mirror(patch = true, hotpatch = hotpatchComment())
        val release = assertIs<AppUpdateChecker.Result.Success>(
            AppUpdateChecker.fetchLatest(Transport { response("[$complete]") }, UpdateSource.GITEE),
        ).release
        assertEquals(5, release.assets.size)
        assertNotNull(AppUpdateChecker.winHotpatchAsset(release))
        assertEquals(51, release.winHotpatchBuild)
    }

    @Test fun winHotpatchAssetRequiresStableUrlSafeNameAndMatchingTag() {
        val name = "BJTUselfServiceKMP-2.0.5-Alpha-build51-win-patch.zip"
        val tag = "v2.0.5-Alpha"
        for ((source, base) in listOf(
            UpdateSource.GITHUB to "https://github.com/${AppUpdateChecker.REPO}",
            UpdateSource.GITEE to "https://gitee.com/${AppUpdateChecker.GITEE_REPO}",
        )) {
            val asset = AppUpdateChecker.ReleaseAsset(name, "$base/releases/download/$tag/$name", size = 42)
            val release = AppUpdateChecker.Release(tag, htmlUrl = "$base/releases/tag/$tag", source = source, assets = listOf(asset))
            assertEquals(asset, AppUpdateChecker.winHotpatchAsset(release))
            assertEquals(
                asset,
                AppUpdateChecker.winHotpatchAsset(release.copy(assets = listOf(
                    AppUpdateChecker.ReleaseAsset("app-Setup.exe", "$base/releases/download/$tag/app-Setup.exe"),
                    asset,
                ))),
            )
            assertNull(AppUpdateChecker.winHotpatchAsset(release.copy(assets = listOf(asset.copy(downloadUrl = "$base/releases/download/v2.0.5-KMP/$name")))))
            assertNull(AppUpdateChecker.winHotpatchAsset(release.copy(source = UpdateSource.AUTO)))
            val otherBase = if (source == UpdateSource.GITHUB) "https://gitee.com/${AppUpdateChecker.GITEE_REPO}" else "https://github.com/${AppUpdateChecker.REPO}"
            assertNull(AppUpdateChecker.winHotpatchAsset(release.copy(assets = listOf(asset.copy(downloadUrl = "$otherBase/releases/download/$tag/$name")))))
            for (url in listOf(
                "https://example.com/releases/download/$tag/$name",
                "http://${asset.downloadUrl.removePrefix("https://")}",
                "${asset.downloadUrl}?download=1",
                "${asset.downloadUrl}#fragment",
                "${asset.downloadUrl}/",
                "$base/releases/download/$tag/../$name",
                "$base/releases/download/$tag/b64-$name",
            )) {
                assertNull(AppUpdateChecker.winHotpatchAsset(release.copy(assets = listOf(asset.copy(downloadUrl = url)))))
            }
            for (badTag in listOf("", "..", ".", "bad/tag", "bad tag", "v2.0.5+Alpha")) {
                val badAsset = AppUpdateChecker.ReleaseAsset(name, "$base/releases/download/$badTag/$name")
                assertNull(AppUpdateChecker.winHotpatchAsset(release.copy(tagName = badTag, assets = listOf(badAsset))))
            }
            val badNames = listOf(
                "app-win-patch.ZIP",
                "app-win-patch.zip.exe",
                "app-win-patch.zip.zip",
                "app-win-patch.zip ",
                "win-patch.zip",
                "-win-patch.zip",
                "app windows-patch.zip",
                "app_windows-patch.zip",
                "app-win-patch.7z",
                "app-win-patch.zip/extra",
                "app-win-patch.zip\n",
                "../app-win-patch.zip",
            )
            for (badName in badNames) {
                val badAsset = AppUpdateChecker.ReleaseAsset(badName, "$base/releases/download/$tag/$badName")
                assertNull(AppUpdateChecker.winHotpatchAsset(release.copy(assets = listOf(badAsset))))
            }
        }
    }
}
