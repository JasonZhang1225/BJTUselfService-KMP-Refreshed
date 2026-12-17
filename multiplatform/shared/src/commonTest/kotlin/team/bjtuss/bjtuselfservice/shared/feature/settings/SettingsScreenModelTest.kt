package team.bjtuss.bjtuselfservice.shared.feature.settings

import kotlinx.coroutines.runBlocking
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppSection
import team.bjtuss.bjtuselfservice.shared.feature.shell.NavigationLayout
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SettingsScreenModelTest {
    @Test fun navigationGuideValidatesAccountAndLimitWithoutChangingFeatureSwitches() {
        val model = model(AppPreferences(physicsLabEnabled = true))
        val lab = listOf(AppSection.PHYSICS_LAB)
        assertFalse(model.saveNavigationGuide(lab, NavigationLayout.ANDROID, physicsLabConfigured = false))
        assertFalse(model.saveNavigationGuide(lab + lab, NavigationLayout.IOS, true))
        assertFalse(model.saveNavigationGuide(lab + AppSection.HOME, NavigationLayout.IOS, true))
        assertFalse(model.saveNavigationGuide(lab + AppSection.MAILBOX + AppSection.EXAMS, NavigationLayout.IOS, true))
        assertTrue(model.saveNavigationGuide(lab, NavigationLayout.ANDROID, true))
        assertEquals(listOf("PHYSICS_LAB"), model.state.value.preferences.bottomNavigationItems)
        assertTrue(model.saveNavigationGuide(emptyList(), NavigationLayout.ANDROID, false))
        assertTrue(model.state.value.preferences.isPhysicsLabEnabled)
        model.setPhysicsLabEnabled(false)
        assertFalse(model.saveNavigationGuide(lab, NavigationLayout.ANDROID, true))
    }

    @Test fun navigationGuideFailedSaveKeepsPreviousShortcuts() {
        val initial = AppPreferences(bottomNavigationItems = listOf("GRADES"))
        val model = model(initial, persistPreferences = { false })
        assertFalse(model.saveNavigationGuide(listOf(AppSection.SCHEDULE), NavigationLayout.IOS, false))
        assertEquals(initial.bottomNavigationItems, model.state.value.preferences.bottomNavigationItems)
    }

    @Test fun campusServicesRespectThePlatformLimitWithAndWithoutPinnedSettings() {
        val items = listOf("CAMPUS_CARD", "CAMPUS_NETWORK", "ELECTRICITY", "EXAMS", "SCHEDULE")
        for (layout in NavigationLayout.entries) {
            val model = model(AppPreferences(bottomNavigationItems = emptyList()))
            val limit = when (layout) {
                NavigationLayout.IOS, NavigationLayout.MACOS -> 2
                NavigationLayout.ANDROID, NavigationLayout.WINDOWS_BAR -> 3
                NavigationLayout.WINDOWS_SIDEBAR -> items.size
            }
            items.forEach { model.setBottomNavigationItem(it, true, layout) }
            assertEquals(items.take(limit), model.state.value.preferences.bottomNavigationItems)
            model.setPinSettingsInNavigation(false)
            items.forEach { model.setBottomNavigationItem(it, true, layout) }
            assertEquals(items.take(limit + 1), model.state.value.preferences.bottomNavigationItems)
        }
    }

    @Test fun editingWindowsBarPreservesTheRestOfTheSidebarInOrder() {
        val model = model(AppPreferences(bottomNavigationItems = emptyList()))
        val bar = NavigationLayout.WINDOWS_BAR
        val items = listOf("GRADES", "SCHEDULE", "MAILBOX", "CAMPUS_CARD", "CAMPUS_NETWORK", "ELECTRICITY")
        items.forEach { model.setBottomNavigationItem(it, true, NavigationLayout.WINDOWS_SIDEBAR) }
        assertTrue(model.moveBottomNavigationItem("SCHEDULE", -1, bar))
        assertEquals(listOf("SCHEDULE", "GRADES") + items.drop(2), model.state.value.preferences.bottomNavigationItems)
        model.setBottomNavigationItem("GRADES", false, bar)
        assertEquals(items.drop(1), model.state.value.preferences.bottomNavigationItems)
        assertTrue(model.moveBottomNavigationItem("CAMPUS_CARD", -1, bar))
        assertEquals(listOf("SCHEDULE", "CAMPUS_CARD", "MAILBOX", "CAMPUS_NETWORK", "ELECTRICITY"),
            model.state.value.preferences.bottomNavigationItems)
    }

    @Test fun updateSourcePersistsAndRejectsSaveFailure() {
        var saved = AppPreferences()
        var success = true
        val model = model(persistPreferences = { if (success) saved = it; success })
        model.setUpdateSource(team.bjtuss.bjtuselfservice.shared.update.UpdateSource.GITEE)
        assertEquals(team.bjtuss.bjtuselfservice.shared.update.UpdateSource.GITEE, saved.updateSource)
        success = false
        model.setUpdateSource(team.bjtuss.bjtuselfservice.shared.update.UpdateSource.GITHUB)
        assertEquals(team.bjtuss.bjtuselfservice.shared.update.UpdateSource.GITEE, model.state.value.preferences.updateSource)
        assertTrue(model.state.value.saveFailed)
    }

    // The fixtures must stay newer than the running build after a version bump.
    private fun newerReleaseTag(majorOffset: Int): String {
        val major = AppUpdateChecker.CURRENT_VERSION.substringBefore('.').toInt()
        return "v${major + majorOffset}.0.0-KMP"
    }

    @Test fun everyManualCheckUsesFreshReleaseEvenAfterHigherTestVersion() = runBlocking {
        var calls = 0
        val versions = listOf(newerReleaseTag(2), newerReleaseTag(1), "v1.0.0-KMP")
        val model = model(checkLatestRelease = {
            AppUpdateChecker.Result.Success(AppUpdateChecker.Release(versions[calls++], htmlUrl = "https://github.com/release"))
        })
        versions.forEachIndexed { index, version ->
            model.checkForUpdate()
            val result = assertIs<UpdateCheckState.Done>(model.state.value.updateCheck)
            assertEquals(version, result.release.tagName)
            assertEquals(index < 2, result.hasUpdate)
            model.dismissUpdateCheck()
        }
        assertEquals(3, calls)
    }

    @Test fun newLoginChecksSourceAgainAfterPreviousSessionSawTestVersion() = runBlocking {
        var calls = 0
        var stored = AppPreferences()
        val nextTag = newerReleaseTag(1)
        val fetch: suspend () -> AppUpdateChecker.Result = {
            calls++
            AppUpdateChecker.Result.Success(AppUpdateChecker.Release(
                if (calls == 1) newerReleaseTag(2) else nextTag, htmlUrl = "https://github.com/release"))
        }
        val firstLogin = model(persistPreferences = { stored = it; true }, checkLatestRelease = fetch)
        firstLogin.checkForUpdate(silentOnMiss = true)
        // Persist an unrelated preference just as a real session would before signing out.
        firstLogin.setDynamicColor(false)
        val nextLogin = model(initialPreferences = stored, checkLatestRelease = fetch)
        nextLogin.checkForUpdate(silentOnMiss = true)
        assertEquals(2, calls)
        val result = assertIs<UpdateCheckState.Done>(nextLogin.state.value.updateCheck)
        assertEquals(nextTag, result.release.tagName)
        assertTrue(result.hasUpdate)
    }

    @Test fun selectedSourceReachesFetcher() = runBlocking {
        var source: team.bjtuss.bjtuselfservice.shared.update.UpdateSource? = null
        val model = SettingsScreenModel(AppPreferences(), { true }, { true }, { true },
            { error("source-aware fetch expected") }, checkReleaseFromSource = {
                source = it
                AppUpdateChecker.Result.Unavailable
            })
        model.setUpdateSource(team.bjtuss.bjtuselfservice.shared.update.UpdateSource.GITEE)
        model.checkForUpdate()
        assertEquals(team.bjtuss.bjtuselfservice.shared.update.UpdateSource.GITEE, source)
    }

    @Test fun citelSwitchControlsItsEntryAndKeepsOtherFeatureSwitches() {
        var stored = AppPreferences(physicsLabEnabled = true, citelEnabled = true, bottomNavigationItems = listOf("CITEL"), aggregateAssignments = false)
        val model = model(initialPreferences = stored, persistPreferences = { stored = it; true })
        model.setCitelEnabled(false)
        assertFalse(stored.isCitelEnabled)
        assertTrue(stored.isPhysicsLabEnabled)
        assertTrue(stored.isPhyVlabEnabled)
        assertTrue(team.bjtuss.bjtuselfservice.shared.feature.shell.bottomNavSections(stored).none { it.name == "CITEL" })
        assertTrue(team.bjtuss.bjtuselfservice.shared.feature.shell.applicationSections(stored).none { it.name == "CITEL" })
        model.setCitelEnabled(true)
        assertTrue(team.bjtuss.bjtuselfservice.shared.feature.shell.bottomNavSections(stored).any { it.name == "CITEL" })
    }
    @Test
    fun release183GuideStaysPendingUntilAllOldGuidesAcknowledged() {
        assertFalse(AppPreferences(redesignGuideAcknowledged = true, citelGuideAcknowledged = true,
            assignmentAggregateGuideAcknowledged = true).release183GuidePending)
        assertTrue(AppPreferences(redesignGuideAcknowledged = true, citelGuideAcknowledged = true).release183GuidePending)
        assertTrue(AppPreferences(citelGuideAcknowledged = true, assignmentAggregateGuideAcknowledged = true).release183GuidePending)
    }

    private fun model(
        initialPreferences: AppPreferences = AppPreferences(),
        nowMillis: () -> Long = { 1_000L },
        persistPreferences: (AppPreferences) -> Boolean = { true },
        clearAccountCache: () -> Boolean = { true },
        clearAllLocalData: () -> Boolean = { true },
        checkLatestRelease: suspend () -> AppUpdateChecker.Result = {
            AppUpdateChecker.Result.Unavailable
        },
    ) = SettingsScreenModel(
        initialPreferences = initialPreferences,
        nowMillis = nowMillis,
        persistPreferences = persistPreferences,
        clearAccountCache = clearAccountCache,
        wipeAllLocalData = clearAllLocalData,
        checkLatestRelease = checkLatestRelease,
    )

    @Test
    fun physicsLabSwitchPersistsAndControlsPinningIndependently() {
        val saved = mutableListOf<AppPreferences>()
        val model = model(initialPreferences = AppPreferences(bottomNavigationItems = emptyList()),
            persistPreferences = { saved += it; true })
        model.setPhysicsLabEnabled(true)
        model.setBottomNavigationItem("PHYSICS_LAB", true)
        assertTrue(saved.last().isPhysicsLabEnabled)
        assertTrue(model.state.value.preferences.isPhyVlabEnabled)
        assertEquals(listOf("PHYSICS_LAB"), model.state.value.preferences.bottomNavigationItems)
        model.setPhysicsLabEnabled(false)
        assertFalse(model.state.value.preferences.isPhysicsLabEnabled)
        assertTrue(model.state.value.preferences.isPhyVlabEnabled)
        model.setPhysicsLabEnabled(true)
        assertEquals(listOf("PHYSICS_LAB"), model.state.value.preferences.bottomNavigationItems)
    }

    @Test
    fun physicsLabSwitchKeepsPreviousStateWhenSavingFails() {
        val model = model(initialPreferences = AppPreferences(physicsLabEnabled = true), persistPreferences = { false })
        model.setPhysicsLabEnabled(false)
        assertTrue(model.state.value.preferences.isPhysicsLabEnabled)
        assertTrue(model.state.value.saveFailed)
    }

    @Test
    fun freshPreferencesEnableEveryAutomaticSync() {
        val preferences = AppPreferences()

        assertTrue(preferences.autoSyncGrades)
        assertTrue(preferences.autoSyncHomework)
        assertTrue(preferences.autoSyncSchedule)
        assertTrue(preferences.autoSyncExams)
        assertTrue(preferences.autoSyncPhyVlab)
        assertTrue(preferences.showPhyVlabInBottomNav)
        assertTrue(preferences.isPhyVlabEnabled)
        assertTrue(preferences.aggregateAssignments)
        assertFalse(preferences.citelGuideAcknowledged)
        assertFalse(preferences.assignmentAggregateGuideAcknowledged)
    }

    @Test
    fun previousCoreSyncOptOutIsAlwaysEnabledOnRestore() {
        val model = model(initialPreferences = AppPreferences(
            autoSyncGrades = false, autoSyncHomework = false, autoSyncSchedule = false, autoSyncExams = false,
        ))
        assertTrue(model.state.value.preferences.autoSyncGrades)
        assertTrue(model.state.value.preferences.autoSyncHomework)
        assertTrue(model.state.value.preferences.autoSyncSchedule)
        assertTrue(model.state.value.preferences.autoSyncExams)
    }

    @Test
    fun dynamicColorTogglePersists() {
        val saved = mutableListOf<AppPreferences>()
        val model = model(
            initialPreferences = AppPreferences(dynamicColor = true),
            persistPreferences = { saved += it; true },
        )

        model.setDynamicColor(false)

        assertEquals(1, saved.size)
        assertFalse(model.state.value.preferences.dynamicColor)
        assertFalse(model.state.value.saveFailed)
    }

    @Test
    fun physicalOnlineMasterToggleControlsSyncAndBottomNav() {
        val saved = mutableListOf<AppPreferences>()
        val model = model(
            initialPreferences = AppPreferences(showPhyVlabInBottomNav = true),
            persistPreferences = { saved += it; true },
        )

        model.setPhyVlabEnabled(false)

        assertEquals(1, saved.size)
        assertFalse(model.state.value.preferences.autoSyncPhyVlab)
        assertFalse(model.state.value.preferences.showPhyVlabInBottomNav)
        assertFalse(model.state.value.preferences.isPhyVlabEnabled)
        assertFalse(model.state.value.saveFailed)
    }

    @Test
    fun failedOptionalPhysicsSyncSaveKeepsPreviousValueAndReportsFailure() {
        val model = model(persistPreferences = { false })

        model.setAutoSyncPhyVlab(false)

        assertTrue(model.state.value.preferences.autoSyncPhyVlab)
        assertTrue(model.state.value.saveFailed)
    }

    @Test
    fun successfulCacheClearReportsSuccessAndCanBeDismissed() {
        runBlocking {
            var calls = 0
            val model = model(clearAccountCache = {
                calls += 1
                true
            })

            model.clearOfflineCache()

            assertEquals(1, calls)
            assertIs<OfflineCacheActionState.Cleared>(model.state.value.cacheAction)
            model.dismissFeedback()
            assertIs<OfflineCacheActionState.Idle>(model.state.value.cacheAction)
        }
    }

    @Test
    fun cacheClearExceptionReportsFailure() {
        runBlocking {
            val model = model(clearAccountCache = { error("database") })

            model.clearOfflineCache()

            assertIs<OfflineCacheActionState.Failed>(model.state.value.cacheAction)
        }
    }

    @Test
    fun successfulFullWipeClearsDataAndResetsDisplayedPreferences() {
        runBlocking {
            var calls = 0
            val model = model(
                initialPreferences = AppPreferences(autoSyncGrades = false, dynamicColor = true),
                clearAllLocalData = {
                    calls += 1
                    true
                },
            )

            model.clearAllLocalData()

            assertEquals(1, calls)
            assertIs<OfflineCacheActionState.Cleared>(model.state.value.dataWipeAction)
            // 全量清除后持久化偏好为空，界面回默认值。
            assertEquals(AppPreferences(), model.state.value.preferences)
            model.dismissFeedback()
            assertIs<OfflineCacheActionState.Idle>(model.state.value.dataWipeAction)
        }
    }

    @Test
    fun fullWipeFailureKeepsPreviousPreferencesAndReportsFailure() {
        runBlocking {
            val model = model(
                initialPreferences = AppPreferences(autoSyncGrades = false),
                clearAllLocalData = { false },
            )

            model.clearAllLocalData()

            assertIs<OfflineCacheActionState.Failed>(model.state.value.dataWipeAction)
            assertTrue(model.state.value.preferences.autoSyncGrades)
        }
    }

    @Test
    fun newerRemoteReleaseReportsUpdateAndCanBeDismissed() {
        runBlocking {
            val newer = AppUpdateChecker.Release(
                tagName = "v9.9.9-KMP",
                body = "更新说明",
                htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases/tag/v9.9.9-KMP",
            )
            val model = model(
                checkLatestRelease = { AppUpdateChecker.Result.Success(newer) },
            )

            model.checkForUpdate()

            val done = assertIs<UpdateCheckState.Done>(model.state.value.updateCheck)
            assertTrue(done.hasUpdate)
            assertEquals(newer, done.release)

            model.dismissUpdateCheck()
            assertIs<UpdateCheckState.Idle>(model.state.value.updateCheck)
        }
    }

    @Test
    fun sameVersionRemoteReleaseReportsNoUpdate() {
        runBlocking {
            val model = model(
                checkLatestRelease = {
                    AppUpdateChecker.Result.Success(
                        AppUpdateChecker.Release(
                            tagName = AppUpdateChecker.CURRENT_VERSION,
                            htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases",
                        ),
                    )
                },
            )

            model.checkForUpdate()

            val done = assertIs<UpdateCheckState.Done>(model.state.value.updateCheck)
            assertFalse(done.hasUpdate)
        }
    }

    @Test
    fun unavailableOrThrowingUpdateCheckReportsFailure() {
        runBlocking {
            val unavailable = model(
                checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
            )
            unavailable.checkForUpdate()
            assertIs<UpdateCheckState.Failed>(unavailable.state.value.updateCheck)

            val throwing = model(
                checkLatestRelease = { error("network") },
            )
            throwing.checkForUpdate()
            assertIs<UpdateCheckState.Failed>(throwing.state.value.updateCheck)
        }
    }

    @Test
    fun silentAutoCheckStaysIdleWithoutUpdateButStillSurfacesNewerRelease() {
        runBlocking {
            // 自动检测（silentOnMiss=true）：无更新 → 回 Idle，不打扰用户。
            val upToDate = model(
                checkLatestRelease = {
                    AppUpdateChecker.Result.Success(
                        AppUpdateChecker.Release(
                            tagName = AppUpdateChecker.CURRENT_VERSION,
                            htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases",
                        ),
                    )
                },
            )
            upToDate.checkForUpdate(silentOnMiss = true)
            assertIs<UpdateCheckState.Idle>(upToDate.state.value.updateCheck)

            // 失败同样静默。
            val failed = model(
                checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
            )
            failed.checkForUpdate(silentOnMiss = true)
            assertIs<UpdateCheckState.Idle>(failed.state.value.updateCheck)

            // 但有新版本时仍然弹。
            val newer = model(
                checkLatestRelease = {
                    AppUpdateChecker.Result.Success(
                        AppUpdateChecker.Release(
                            tagName = "v9.9.9-KMP",
                            htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases/tag/v9.9.9-KMP",
                        ),
                    )
                },
            )
            newer.checkForUpdate(silentOnMiss = true)
            val done = assertIs<UpdateCheckState.Done>(newer.state.value.updateCheck)
            assertTrue(done.hasUpdate)
        }
    }
    @Test
    fun postponeSurvivesRecreationAndExpiresAtExactly24Hours(): Unit = runBlocking {
        var now = 1000L
        var stored = AppPreferences()
        var checks = 0
        val fetch: suspend () -> AppUpdateChecker.Result = {
            checks++
            AppUpdateChecker.Result.Success(AppUpdateChecker.Release(tagName = "v9.9.9", htmlUrl = "https://example.com/release"))
        }
        val first = model(nowMillis = { now }, persistPreferences = { stored = it; true }, checkLatestRelease = fetch)
        first.checkForUpdate(silentOnMiss = true)
        first.postponeUpdate()
        val until = 1000L + 24L * 60 * 60 * 1000
        assertEquals(until, stored.updatePostponedUntilMillis)
        now = until - 1
        val restored = model(initialPreferences = stored, nowMillis = { now }, checkLatestRelease = fetch)
        restored.checkForUpdate(silentOnMiss = true)
        assertEquals(1, checks)
        assertIs<UpdateCheckState.Idle>(restored.state.value.updateCheck)
        now = until
        restored.checkForUpdate(silentOnMiss = true)
        assertEquals(2, checks)
        assertIs<UpdateCheckState.Done>(restored.state.value.updateCheck)
    }

    @Test
    fun pageRecreationDoesNotRepeatAutomaticCheckAndManualCheckRemainsAvailable(): Unit = runBlocking {
        var calls = 0
        val model = model(checkLatestRelease = {
            calls++
            AppUpdateChecker.Result.Success(AppUpdateChecker.Release(tagName = "v9.9.9", htmlUrl = "https://example.com/release"))
        })
        model.checkForUpdate(silentOnMiss = true)
        model.postponeUpdate()
        repeat(6) { model.checkForUpdate(silentOnMiss = true) }
        assertEquals(1, calls)
        model.checkForUpdate()
        assertEquals(2, calls)
        assertIs<UpdateCheckState.Done>(model.state.value.updateCheck)
    }

    @Test
    fun failedSilentAutoCheckCanRetryOnceLaterAndStopsAfterSuccess(): Unit = runBlocking {
        var calls = 0
        val nextTag = newerReleaseTag(1)
        val model = model(checkLatestRelease = {
            calls++
            if (calls == 1) {
                AppUpdateChecker.Result.Unavailable
            } else {
                AppUpdateChecker.Result.Success(
                    AppUpdateChecker.Release(tagName = nextTag, htmlUrl = "https://example.com/release"),
                )
            }
        })

        // 首次静默检查失败（如设备彻底断网）不弹窗，也不永久锁死本轮自动检查。
        model.checkForUpdate(silentOnMiss = true)
        assertEquals(1, calls)
        assertIs<UpdateCheckState.Idle>(model.state.value.updateCheck)

        // 网络恢复后再次触发静默检查可成功弹出更新。
        model.checkForUpdate(silentOnMiss = true)
        assertEquals(2, calls)
        val done = assertIs<UpdateCheckState.Done>(model.state.value.updateCheck)
        assertTrue(done.hasUpdate)
        assertEquals(nextTag, done.release.tagName)

        // 一旦本轮静默检查已成功拿到结果，后续重复触发不再重复请求。
        model.dismissUpdateCheck()
        model.checkForUpdate(silentOnMiss = true)
        assertEquals(2, calls)
        assertIs<UpdateCheckState.Idle>(model.state.value.updateCheck)
    }

    @Test
    fun bottomNavigationSelectionIsLimitedAndDoesNotDisableUnpinnedPhysics() {
        val model = model(initialPreferences = AppPreferences(aggregateAssignments = false))
        model.setBottomNavigationItem("MAILBOX", true)
        assertEquals(null, model.state.value.preferences.bottomNavigationItems)
        model.setBottomNavigationItem("SCHEDULE", false)
        model.setBottomNavigationItem("MAILBOX", true)
        assertEquals(listOf("GRADES", "MAILBOX"), model.state.value.preferences.bottomNavigationItems)
        model.setBottomNavigationItem("PHYVLAB", false)
        assertTrue(model.state.value.preferences.isPhyVlabEnabled)
        listOf("GRADES", "MAILBOX").forEach { model.setBottomNavigationItem(it, false) }
        assertEquals(emptyList(), model.state.value.preferences.bottomNavigationItems)
        model.setBottomNavigationItem("HOME", false)
        assertEquals(emptyList(), model.state.value.preferences.bottomNavigationItems)
    }
    @Test
    fun reorderingPersistsOnlySelectedItemsAndKeepsBounds() {
        var stored = AppPreferences(aggregateAssignments = false)
        val model = model(initialPreferences = stored, persistPreferences = { stored = it; true })
        assertTrue(model.moveBottomNavigationItem("GRADES", -1))
        assertEquals(listOf("GRADES", "SCHEDULE"), stored.bottomNavigationItems)
        assertFalse(model.moveBottomNavigationItem("GRADES", -1))
        assertFalse(model.moveBottomNavigationItem("HOME", 1))
        assertFalse(model.moveBottomNavigationItem("SETTINGS", -1))
        assertFalse(model.moveBottomNavigationItem("SCHEDULE", 1))
        assertFalse(model.moveBottomNavigationItem("MAILBOX", 1))
        assertTrue(model.moveBottomNavigationItem("GRADES", 1))
        assertEquals(listOf("SCHEDULE", "GRADES"), stored.bottomNavigationItems)
        val restored = model(initialPreferences = stored)
        assertEquals(stored.bottomNavigationItems, restored.state.value.preferences.bottomNavigationItems)
    }

    @Test
    fun dragOrderAndMembershipSurviveReopeningSettings() {
        var stored = AppPreferences(aggregateAssignments = false)
        val first = model(initialPreferences = stored, persistPreferences = { stored = it; true })
        first.setBottomNavigationItem("SCHEDULE", false)
        first.setBottomNavigationItem("MAILBOX", true)
        assertTrue(first.setBottomNavigationOrder(listOf("MAILBOX", "GRADES")))
        val reopened = model(initialPreferences = stored)
        assertEquals(listOf("MAILBOX", "GRADES"), reopened.state.value.preferences.bottomNavigationItems)
    }

    @Test
    fun dragOrderRejectsChangedMembershipAndRollsBackFailedSave() {
        var saves = 0
        val model = model(initialPreferences = AppPreferences(aggregateAssignments = false), persistPreferences = { saves++; false })
        assertFalse(model.setBottomNavigationOrder(listOf("HOME", "SCHEDULE")))
        assertFalse(model.setBottomNavigationOrder(listOf("SCHEDULE", "GRADES", "HOMEWORK")))
        assertEquals(0, saves)
        assertFalse(model.setBottomNavigationOrder(listOf("GRADES", "SCHEDULE")))
        assertEquals(1, saves)
        assertEquals(null, model.state.value.preferences.bottomNavigationItems)
        assertTrue(model.state.value.saveFailed)
    }

    @Test
    fun pinSettingsInNavigationDefaultsOnAndCapsShortcutsAtTwoPinnedAndThreeUnpinned() {
        var stored = AppPreferences(bottomNavigationItems = listOf("ASSIGNMENTS", "SCHEDULE", "LIBRARY_SEATS"))
        val model = model(initialPreferences = stored, persistPreferences = { stored = it; true })
        assertTrue(model.state.value.preferences.pinSettingsInNavigation)
        // 常驻开启时上限 2 项：不能新增第 3 项，SETTINGS 也不允许再加进自选快捷项
        model.setBottomNavigationItem("SETTINGS", true)
        model.setBottomNavigationItem("MAILBOX", true)
        assertEquals(listOf("ASSIGNMENTS", "SCHEDULE", "LIBRARY_SEATS"), stored.bottomNavigationItems)
        model.setBottomNavigationItem("ASSIGNMENTS", false)
        assertEquals(listOf("SCHEDULE"), stored.bottomNavigationItems)
        model.setBottomNavigationItem("LIBRARY_SEATS", true)
        assertEquals(listOf("SCHEDULE", "LIBRARY_SEATS"), stored.bottomNavigationItems)

        // 关闭常驻后上限放宽到 3 项（1+3+1=5），并允许手动把 SETTINGS 加进自选快捷项
        model.setPinSettingsInNavigation(false)
        assertFalse(stored.pinSettingsInNavigation)
        model.setBottomNavigationItem("SETTINGS", true)
        assertEquals(listOf("SCHEDULE", "LIBRARY_SEATS", "SETTINGS"), stored.bottomNavigationItems)
        model.setBottomNavigationItem("MAILBOX", true)
        assertEquals(listOf("SCHEDULE", "LIBRARY_SEATS", "SETTINGS"), stored.bottomNavigationItems)

        model.setPinSettingsInNavigation(true)
        assertTrue(stored.pinSettingsInNavigation)
    }

}
