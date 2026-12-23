package team.bjtuss.bjtuselfservice.shared.feature.shell

import kotlin.test.*
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences

class NewMigrationNavigationTest {
    @Test fun navigationCapacityIncludesFixedEntriesAndKeepsFiveOnIosAndMacInBothWindowSizes() {
        val choices = listOf("CAMPUS_CARD", "CAMPUS_NETWORK", "ELECTRICITY", "GRADES", "SCHEDULE", "MAILBOX")
        for (pinned in listOf(true, false)) {
            val prefs = AppPreferences(pinSettingsInNavigation = pinned, bottomNavigationItems = choices)
            for (expanded in listOf(true, false)) {
                fun tabs(family: PlatformFamily, windows: Boolean = false) =
                    bottomNavSections(prefs, navigationLayout(PlatformInfo(family, "fixture", isWindows = windows), expanded))
                fun expected(limit: Int) = listOf("HOME") + choices.take(limit) +
                    if (pinned) listOf("MORE", "SETTINGS") else listOf("MORE")
                val fiveSlots = expected(if (pinned) 2 else 3)
                assertEquals(fiveSlots, tabs(PlatformFamily.IOS).map { it.name })
                assertEquals(fiveSlots, tabs(PlatformFamily.MacOS).map { it.name })
                val bar = expected(if (pinned) 3 else 4)
                assertEquals(bar, tabs(PlatformFamily.Android).map { it.name })
                assertEquals(if (expanded) expected(choices.size) else bar, tabs(PlatformFamily.MacOS, windows = true).map { it.name })
            }
        }
    }

    @Test fun campusServicesOpenOnTheCurrentHostWithoutCreatingPageRoutes() {
        val host = NativeHostState()
        val services = applicationSections(AppPreferences()).filter { it.campusEntry != null }
        assertEquals(listOf("校园卡", "校园网", "电费缴纳"), services.map { it.title })
        for (service in services) {
            assertNull(service.name.toAppRoute())
            assertFalse(shouldOpenNativeSectionRoute(service.name, true))
            assertTrue(host.openCampusShortcut(service.name, "GRADES"))
            assertEquals("GRADES", host.campusShortcut?.first)
            assertEquals(service.campusEntry, host.campusShortcut?.second)
            host.campusShortcut = null
            assertFalse(host.openCampusShortcut("SCHEDULE", "GRADES"))
            assertNull(host.campusShortcut)
        }
    }

    @Test fun changelogReplacesSettingsAtTheEndOfApplications() {
        val preferences = AppPreferences(bottomNavigationItems = emptyList())
        val sections = applicationSections(preferences)
        assertFalse(AppSection.SETTINGS in sections)
        assertEquals(listOf(AppSection.REPORT_CARD_DOWNLOAD, AppSection.CHANGELOG), sections.takeLast(2))
        assertFalse(shouldOpenNativeSectionRoute("SETTINGS", true, bottomNavSections(preferences)))
        assertEquals("设置", nativeRouteTitle("SETTINGS"))
        assertTrue(shouldOpenNativeSectionRoute("CHANGELOG", true, bottomNavSections(preferences)))
        assertEquals("更新日志", nativeRouteTitle("CHANGELOG"))
    }

    @Test fun fixedEntriesAndLimitSurviveMalformedSavedConfiguration() {
        val preferences = AppPreferences(bottomNavigationItems = listOf("HOME", "MAILBOX", "MAILBOX", "UNKNOWN", "CLASSROOMS", "EXAMS", "COURSEWARE", "SETTINGS", "GRADES", "MORE"))
        val tabs = bottomNavSections(preferences)
        assertEquals(listOf(AppSection.HOME, AppSection.MAILBOX, AppSection.EXAMS, AppSection.MORE, AppSection.SETTINGS), tabs)
        // 底栏只是快捷方式：已加到底栏的入口仍应出现在应用目录中。
        assertTrue(tabs.drop(1).dropLast(2).all { it in applicationSections(preferences) })
        assertFalse(AppSection.CLASSROOMS in applicationSections(preferences))
    }
    @Test fun emptySelectionKeepsThreeFixedTabs() {
        val preferences = AppPreferences(bottomNavigationItems = emptyList())
        assertEquals(listOf(AppSection.HOME, AppSection.MORE, AppSection.SETTINGS), bottomNavSections(preferences))
        assertTrue(AppSection.SCHEDULE in applicationSections(preferences))
        assertTrue(AppSection.GRADES in applicationSections(preferences))
        assertTrue(shouldOpenNativeSectionRoute("GRADES", true, bottomNavSections(preferences)))
    }
    @Test fun optionalPhysicsFeaturesFollowIndependentMasterSwitches() {
        val enabled = AppPreferences(bottomNavigationItems = emptyList(), physicsLabEnabled = true, aggregateAssignments = false)
        val sections = applicationSections(enabled)
        assertEquals(sections.indexOf(AppSection.PHYVLAB) + 1, sections.indexOf(AppSection.PHYSICS_LAB))
        val offline = enabled.copy(autoSyncPhyVlab = false, showPhyVlabInBottomNav = false)
        assertFalse(AppSection.PHYVLAB in applicationSections(offline))
        assertTrue(AppSection.PHYSICS_LAB in applicationSections(offline))
        val disabled = offline.copy(physicsLabEnabled = false)
        assertFalse(AppSection.PHYSICS_LAB in applicationSections(disabled))
        assertFalse(AppSection.PHYSICS_LAB in bottomNavSections(disabled.copy(bottomNavigationItems = listOf("PHYSICS_LAB"))))
        val pinned = enabled.copy(bottomNavigationItems = listOf("PHYSICS_LAB"))
        assertTrue(AppSection.PHYSICS_LAB in bottomNavSections(pinned))
        // 加到底栏后仍保留在应用目录。
        assertTrue(AppSection.PHYSICS_LAB in applicationSections(pinned))
        assertFalse(shouldOpenNativeSectionRoute("PHYSICS_LAB", true, bottomNavSections(pinned)))
        assertTrue(shouldOpenNativeSectionRoute("PHYSICS_LAB", true, bottomNavSections(enabled)))
    }
    @Test fun newInstallKeepsFiveTabsWithPinnedSettings() {
        val tabs = bottomNavSections(AppPreferences())
        assertEquals(
            listOf(AppSection.HOME, AppSection.SCHEDULE, AppSection.GRADES, AppSection.MORE, AppSection.SETTINGS),
            tabs,
        )
        assertFalse(AppSection.HOMEWORK in tabs)
        assertFalse(AppSection.PHYVLAB in tabs)
        assertFalse(AppSection.CITEL in tabs)
    }
    @Test fun configuredMailboxBecomesTabWhileUnpinnedScheduleBecomesSecondaryRoute() {
        val tabs = bottomNavSections(AppPreferences(bottomNavigationItems = listOf("MAILBOX")))
        assertFalse(shouldOpenNativeSectionRoute("MAILBOX", true, tabs))
        assertTrue(shouldOpenNativeSectionRoute("SCHEDULE", true, tabs))
    }

    @Test fun unpinnedSettingsReturnsToApplicationsAndShortcuts() {
        val unpinned = AppPreferences(bottomNavigationItems = emptyList(), pinSettingsInNavigation = false)
        assertEquals(listOf(AppSection.HOME, AppSection.MORE), bottomNavSections(unpinned))
        assertEquals(listOf(AppSection.SETTINGS, AppSection.CHANGELOG), applicationSections(unpinned).takeLast(2))
        assertTrue(shouldOpenNativeSectionRoute("SETTINGS", true, bottomNavSections(unpinned)))

        val manuallyPinned = unpinned.copy(bottomNavigationItems = listOf("SETTINGS"))
        assertEquals(listOf(AppSection.HOME, AppSection.SETTINGS, AppSection.MORE), bottomNavSections(manuallyPinned))
        assertFalse(shouldOpenNativeSectionRoute("SETTINGS", true, bottomNavSections(manuallyPinned)))
    }

    @Test fun upgradeFromFullFiveTabsDropsLastShortcutToFitPinnedSettings() {
        // 升级前 1+3+1 满 5 槽位（首页 + 作业 + 课程表 + 自习室座位 + 应用）
        val legacyThreeShortcuts = listOf("ASSIGNMENTS", "SCHEDULE", "LIBRARY_SEATS")
        val upgraded = AppPreferences(bottomNavigationItems = legacyThreeShortcuts)
        // 升级后全端统一变成 1+2+1+1 = 5 项，直接丢掉最后一项，不再超 5 项
        assertEquals(
            listOf(AppSection.HOME, AppSection.ASSIGNMENTS, AppSection.SCHEDULE, AppSection.MORE, AppSection.SETTINGS),
            bottomNavSections(upgraded),
        )
        // 手动关闭常驻后：恢复 1+3+1 = 5 项
        assertEquals(
            listOf(AppSection.HOME, AppSection.ASSIGNMENTS, AppSection.SCHEDULE, AppSection.LIBRARY_SEATS, AppSection.MORE),
            bottomNavSections(upgraded.copy(pinSettingsInNavigation = false)),
        )
    }

    @Test fun legacyFourShortcutsAlsoTruncateToFiveTabs() {
        val legacyFourShortcuts = listOf("GRADES", "SCHEDULE", "ASSIGNMENTS", "MAILBOX")
        val upgraded = AppPreferences(bottomNavigationItems = legacyFourShortcuts)
        assertEquals(
            listOf(AppSection.HOME, AppSection.GRADES, AppSection.SCHEDULE, AppSection.MORE, AppSection.SETTINGS),
            bottomNavSections(upgraded),
        )
        assertEquals(
            listOf(AppSection.HOME, AppSection.GRADES, AppSection.SCHEDULE, AppSection.ASSIGNMENTS, AppSection.MORE),
            bottomNavSections(upgraded.copy(pinSettingsInNavigation = false)),
        )
    }

    @Test fun legacySettingsShortcutDoesNotDuplicateOrConsumeSlotWhenPinned() {
        val legacy = AppPreferences(bottomNavigationItems = listOf("GRADES", "SETTINGS", "SCHEDULE", "ASSIGNMENTS"))
        assertEquals(
            listOf(AppSection.HOME, AppSection.GRADES, AppSection.SCHEDULE, AppSection.MORE, AppSection.SETTINGS),
            bottomNavSections(legacy),
        )
    }
}
