package team.bjtuss.bjtuselfservice.shared.feature.shell

import kotlin.test.*
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences

class NewMigrationNavigationTest {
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
        assertEquals(listOf(AppSection.HOME, AppSection.MAILBOX, AppSection.EXAMS, AppSection.COURSEWARE, AppSection.GRADES, AppSection.MORE, AppSection.SETTINGS), tabs)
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
    @Test fun newInstallPutsAggregatedAssignmentsOnTheDefaultBar() {
        val tabs = bottomNavSections(AppPreferences())
        assertEquals(
            listOf(AppSection.HOME, AppSection.SCHEDULE, AppSection.GRADES, AppSection.ASSIGNMENTS, AppSection.MORE, AppSection.SETTINGS),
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

    @Test fun upgradeWithFourShortcutsKeepsAllFourAndPinsSettingsOnTheRight() {
        val legacyFourShortcuts = listOf("GRADES", "SCHEDULE", "ASSIGNMENTS", "MAILBOX")
        val upgraded = AppPreferences(bottomNavigationItems = legacyFourShortcuts)
        assertEquals(
            listOf(
                AppSection.HOME,
                AppSection.GRADES,
                AppSection.SCHEDULE,
                AppSection.ASSIGNMENTS,
                AppSection.MAILBOX,
                AppSection.MORE,
                AppSection.SETTINGS,
            ),
            bottomNavSections(upgraded),
        )
        // 手动关闭常驻后，原有 4 个自选快捷项完整保留、恢复 6 项底栏。
        val turnedOff = upgraded.copy(pinSettingsInNavigation = false)
        assertEquals(
            listOf(
                AppSection.HOME,
                AppSection.GRADES,
                AppSection.SCHEDULE,
                AppSection.ASSIGNMENTS,
                AppSection.MAILBOX,
                AppSection.MORE,
            ),
            bottomNavSections(turnedOff),
        )
    }

    @Test fun legacySettingsShortcutDoesNotDuplicateOrConsumeSlotWhenPinned() {
        val legacy = AppPreferences(bottomNavigationItems = listOf("GRADES", "SETTINGS", "SCHEDULE", "ASSIGNMENTS", "MAILBOX"))
        assertEquals(
            listOf(
                AppSection.HOME,
                AppSection.GRADES,
                AppSection.SCHEDULE,
                AppSection.ASSIGNMENTS,
                AppSection.MAILBOX,
                AppSection.MORE,
                AppSection.SETTINGS,
            ),
            bottomNavSections(legacy),
        )
    }
}
