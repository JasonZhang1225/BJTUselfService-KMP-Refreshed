package team.bjtuss.bjtuselfservice.shared.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.settings.UpdateCheckState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AppUpdateCoordinatorTest {
    @Test
    fun activeAndroidTagSkipsDuplicateChecksButAllowsAnotherSequenceOrWithdrawal(): Unit = runBlocking {
        val android = PlatformInfo(PlatformFamily.Android, "Android", isWindows = false)
        val patch = AppUpdateChecker.AndroidPatch("bjtu_50_123_1", "v2.0.5Hotfix1", 2, null)
        val prefix = "https://github.com/${AppUpdateChecker.REPO}/releases/download/${patch.tag}/"
        fun release(vararg operations: String) = AppUpdateChecker.Release(
            tagName = patch.tag,
            htmlUrl = "",
            assets = (listOf("app.apk") + operations.map { "android-${patch.baseId}-$it" })
                .map { AppUpdateChecker.ReleaseAsset(it, prefix + it) },
        )
        val current = release("2.patch", "2.patch.manifest")
        val previous = AppUpdateChecker.runningAndroidPatch
        try {
            AppUpdateChecker.installRunningAndroidPatch(patch)
            val coordinator = AppUpdateCoordinator(
                preferencesProvider = { AppPreferences() },
                updatePreferences = { true },
                fetchLatest = { AppUpdateChecker.Result.Success(current) },
                platform = android,
            )
            val settings = SettingsScreenModel(
                initialPreferences = AppPreferences(),
                persistPreferences = { true },
                clearAccountCache = { true },
                wipeAllLocalData = { true },
                checkLatestRelease = { AppUpdateChecker.Result.Success(current) },
                platform = android,
            )
            coordinator.checkForUpdate(silentOnMiss = true)
            settings.checkForUpdate(silentOnMiss = true)
            assertIs<UpdateCheckState.Idle>(coordinator.state.value)
            assertIs<UpdateCheckState.Idle>(settings.state.value.updateCheck)
            coordinator.checkForUpdate(silentOnMiss = false)
            settings.checkForUpdate(silentOnMiss = false)
            assertFalse(assertIs<UpdateCheckState.Done>(coordinator.state.value).hasUpdate)
            assertFalse(assertIs<UpdateCheckState.Done>(settings.state.value.updateCheck).hasUpdate)
            assertFalse(AppUpdateChecker.isNewerForPlatform(release("3.patch"), android))
            assertFalse(AppUpdateChecker.isNewerForPlatform(release("2.revoke"), android))
            assertTrue(AppUpdateChecker.isNewerForPlatform(release("3.revoke"), android))
            assertTrue(AppUpdateChecker.isNewerForPlatform(release("3.patch", "3.patch.manifest"), android))
            assertTrue(
                AppUpdateChecker.isNewerForPlatform(
                    release("3.patch", "3.patch.manifest"),
                    android,
                    current = "v${AppUpdateChecker.CURRENT_VERSION}",
                ),
            )
            assertFalse(
                AppUpdateChecker.isNewerForPlatform(
                    current,
                    android,
                    current = "v${AppUpdateChecker.CURRENT_VERSION}",
                ),
            )
            // A genuinely different explicit current version falls back to plain version comparison.
            assertTrue(AppUpdateChecker.isNewerForPlatform(current.copy(tagName = "v2.0.5"), android, current = "2.0.4"))
            assertTrue(AppUpdateChecker.isNewerForPlatform(current.copy(tagName = "v2.0.6"), android))
            assertFalse(AppUpdateChecker.isNewerForPlatform(current.copy(tagName = "v2.0.5"), android))
            AppUpdateChecker.installRunningAndroidPatch(null)
            assertEquals(AppUpdateChecker.isNewer(current), AppUpdateChecker.isNewerForPlatform(current, android))
        } finally {
            AppUpdateChecker.installRunningAndroidPatch(previous)
        }
    }

    @Test
    fun preLoginSilentCheckSurfacesNewerReleaseAndPassesDeduplicationToSettings(): Unit = runBlocking {
        var prefs = AppPreferences()
        var preLoginCalls = 0
        val coordinator = AppUpdateCoordinator(
            preferencesProvider = { prefs },
            updatePreferences = { transform -> prefs = prefs.transform(); true },
            fetchLatest = {
                preLoginCalls++
                AppUpdateChecker.Result.Success(
                    AppUpdateChecker.Release(
                        tagName = "v9.9.9-KMP",
                        htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases/tag/v9.9.9-KMP",
                    ),
                )
            },
        )

        coordinator.checkForUpdate(silentOnMiss = true)
        assertEquals(1, preLoginCalls)
        assertTrue(coordinator.automaticCheckSucceeded)
        val done = assertIs<UpdateCheckState.Done>(coordinator.state.value)
        assertTrue(done.hasUpdate)

        // 登录前已成功完成本轮自动更新检查时，登录后不再重复静默请求或重复弹窗。
        var postLoginCalls = 0
        val settings = SettingsScreenModel(
            initialPreferences = prefs,
            persistPreferences = { prefs = it; true },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = {
                postLoginCalls++
                AppUpdateChecker.Result.Unavailable
            },
            initialAutomaticUpdateChecked = coordinator.automaticCheckSucceeded,
        )
        settings.checkForUpdate(silentOnMiss = true)
        assertEquals(0, postLoginCalls)
        assertIs<UpdateCheckState.Idle>(settings.state.value.updateCheck)
    }

    @Test
    fun failedPreLoginSilentCheckLeavesPostLoginAutoCheckEnabled(): Unit = runBlocking {
        var prefs = AppPreferences()
        val coordinator = AppUpdateCoordinator(
            preferencesProvider = { prefs },
            updatePreferences = { transform -> prefs = prefs.transform(); true },
            fetchLatest = { AppUpdateChecker.Result.Unavailable },
        )

        coordinator.checkForUpdate(silentOnMiss = true)
        assertTrue(coordinator.automaticCheckAttempted)
        assertFalse(coordinator.automaticCheckSucceeded)
        assertIs<UpdateCheckState.Idle>(coordinator.state.value)

        var postLoginCalls = 0
        val settings = SettingsScreenModel(
            initialPreferences = prefs,
            persistPreferences = { prefs = it; true },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = {
                postLoginCalls++
                AppUpdateChecker.Result.Success(
                    AppUpdateChecker.Release(
                        tagName = "v9.9.9-KMP",
                        htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases/tag/v9.9.9-KMP",
                    ),
                )
            },
            initialAutomaticUpdateChecked = coordinator.automaticCheckSucceeded,
        )
        settings.checkForUpdate(silentOnMiss = true)
        assertEquals(1, postLoginCalls)
        assertIs<UpdateCheckState.Done>(settings.state.value.updateCheck)
    }

    @Test
    fun postponeAndCheckUpdatePreferenceGateSilentCheckButAllowManualCheck(): Unit = runBlocking {
        var now = 1_000L
        var prefs = AppPreferences(checkUpdate = false)
        var calls = 0
        var seenSource: UpdateSource? = null
        val coordinator = AppUpdateCoordinator(
            preferencesProvider = { prefs },
            updatePreferences = { transform -> prefs = prefs.transform(); true },
            fetchLatest = { source ->
                calls++
                seenSource = source
                AppUpdateChecker.Result.Success(
                    AppUpdateChecker.Release(
                        tagName = "v9.9.9-KMP",
                        htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases/tag/v9.9.9-KMP",
                    ),
                )
            },
            nowMillis = { now },
        )

        coordinator.checkForUpdate(silentOnMiss = true)
        assertEquals(0, calls)

        prefs = prefs.copy(checkUpdate = true, updateSource = UpdateSource.GITEE)
        coordinator.checkForUpdate(silentOnMiss = true)
        assertEquals(1, calls)
        assertEquals(UpdateSource.GITEE, seenSource)
        assertIs<UpdateCheckState.Done>(coordinator.state.value)

        coordinator.postponeUpdate()
        assertEquals(1_000L + 24L * 60 * 60 * 1000, prefs.updatePostponedUntilMillis)
        assertIs<UpdateCheckState.Idle>(coordinator.state.value)

        // 手动检查绕过自动去重与推迟窗口，已最新与失败都明确展示。
        coordinator.checkForUpdate(silentOnMiss = false)
        assertEquals(2, calls)
        assertIs<UpdateCheckState.Done>(coordinator.state.value)
    }

    @Test
    fun cancelledSilentCheckResetsAttemptFlag(): Unit = runBlocking {
        var prefs = AppPreferences()
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<AppUpdateChecker.Result>()
        val coordinator = AppUpdateCoordinator(
            preferencesProvider = { prefs },
            updatePreferences = { transform -> prefs = prefs.transform(); true },
            fetchLatest = {
                started.complete(Unit)
                gate.await()
            },
        )

        val job = async { coordinator.checkForUpdate(silentOnMiss = true) }
        started.await()
        job.cancel()
        assertFailsWith<CancellationException> { job.await() }
        assertFalse(coordinator.automaticCheckAttempted)
        assertIs<UpdateCheckState.Idle>(coordinator.state.value)
    }

    @Test
    fun sameVersionWindowsHotpatchReleaseOnlyPromptsAndTriggersOnWindows(): Unit = runBlocking {
        val windows = PlatformInfo(PlatformFamily.MacOS, "Windows", isWindows = true)
        val nonWindowsPlatforms = listOf(
            PlatformInfo(PlatformFamily.MacOS, "macOS", isWindows = false),
            PlatformInfo(PlatformFamily.Android, "Android", isWindows = false),
            PlatformInfo(PlatformFamily.IOS, "iOS", isWindows = false),
        )
        val release = AppUpdateChecker.Release(
            tagName = AppUpdateChecker.CURRENT_VERSION,
            htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases/tag/${AppUpdateChecker.CURRENT_VERSION}",
            winHotpatchBuild = AppUpdateChecker.CURRENT_BUILD + 1,
            winHotpatchRuntime = "0123456789abcdef".repeat(4),
        )
        for (platform in nonWindowsPlatforms + windows) {
            val isWindows = platform.isWindows
            var prefs = AppPreferences()
            val coordinator = AppUpdateCoordinator(
                preferencesProvider = { prefs },
                updatePreferences = { transform -> prefs = prefs.transform(); true },
                fetchLatest = { AppUpdateChecker.Result.Success(release) },
                platform = platform,
            )
            coordinator.checkForUpdate(silentOnMiss = true)
            assertTrue(coordinator.automaticCheckSucceeded)
            if (isWindows) {
                assertTrue(
                    assertIs<UpdateCheckState.Done>(coordinator.state.value).hasUpdate,
                    "coordinator platform=${platform.displayName}",
                )
            } else {
                // Non-Windows silent checks must not surface a same-version prompt at all.
                assertIs<UpdateCheckState.Idle>(coordinator.state.value)
            }
            coordinator.checkForUpdate(silentOnMiss = false)
            assertEquals(
                isWindows,
                assertIs<UpdateCheckState.Done>(coordinator.state.value).hasUpdate,
                "coordinator manual platform=${platform.displayName}",
            )

            val settings = SettingsScreenModel(
                initialPreferences = prefs,
                persistPreferences = { prefs = it; true },
                clearAccountCache = { true },
                wipeAllLocalData = { true },
                checkLatestRelease = { AppUpdateChecker.Result.Success(release) },
                platform = platform,
            )
            settings.checkForUpdate(silentOnMiss = true)
            if (isWindows) {
                assertTrue(assertIs<UpdateCheckState.Done>(settings.state.value.updateCheck).hasUpdate)
            } else {
                assertIs<UpdateCheckState.Idle>(settings.state.value.updateCheck)
            }
            settings.checkForUpdate(silentOnMiss = false)
            assertEquals(
                isWindows,
                assertIs<UpdateCheckState.Done>(settings.state.value.updateCheck).hasUpdate,
                "settings platform=${platform.displayName}",
            )
        }
    }

    @Test
    fun runtimeBuildFromActivatedHotpatchIsUsedByCoordinatorAndSettings(): Unit = runBlocking {
        val windows = PlatformInfo(PlatformFamily.MacOS, "Windows", isWindows = true)
        val runningBuild = AppUpdateChecker.CURRENT_BUILD + 1
        val release = AppUpdateChecker.Release(
            tagName = AppUpdateChecker.CURRENT_VERSION,
            htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases/tag/${AppUpdateChecker.CURRENT_VERSION}",
            winHotpatchBuild = runningBuild,
            winHotpatchRuntime = "0123456789abcdef".repeat(4),
        )
        var prefs = AppPreferences()
        val coordinator = AppUpdateCoordinator(
            preferencesProvider = { prefs },
            updatePreferences = { transform -> prefs = prefs.transform(); true },
            fetchLatest = { AppUpdateChecker.Result.Success(release) },
            platform = windows,
            currentBuildProvider = { runningBuild },
        )
        coordinator.checkForUpdate(silentOnMiss = true)
        assertTrue(coordinator.automaticCheckSucceeded)
        assertIs<UpdateCheckState.Idle>(coordinator.state.value)
        coordinator.checkForUpdate(silentOnMiss = false)
        assertFalse(assertIs<UpdateCheckState.Done>(coordinator.state.value).hasUpdate)

        val settings = SettingsScreenModel(
            initialPreferences = prefs,
            persistPreferences = { prefs = it; true },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = { AppUpdateChecker.Result.Success(release) },
            platform = windows,
            currentBuildProvider = { runningBuild },
        )
        settings.checkForUpdate(silentOnMiss = true)
        assertIs<UpdateCheckState.Idle>(settings.state.value.updateCheck)
        settings.checkForUpdate(silentOnMiss = false)
        assertFalse(assertIs<UpdateCheckState.Done>(settings.state.value.updateCheck).hasUpdate)
    }
}
