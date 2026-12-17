package team.bjtuss.bjtuselfservice.shared

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.feature.shell.bottomNavSections

class AuthenticatedSessionRouteTest {
    @Test
    fun everyApplicationEntryCanOpenAfterRemovingItFromTheBottomBar() {
        val tabs = bottomNavSections(AppPreferences(bottomNavigationItems = emptyList()))
        team.bjtuss.bjtuselfservice.shared.feature.shell.AppSection.entries.forEach { section ->
            if (team.bjtuss.bjtuselfservice.shared.feature.shell.shouldOpenNativeSectionRoute(section.name, true, tabs)) {
                assertTrue(isNativeDetailRoute(section.name), "Rejected application entry: ${section.name}")
            }
        }
        assertFalse(isNativeDetailRoute("HOME"))
        assertFalse(isNativeDetailRoute("MORE"))
        // 关闭「设置常驻导航栏」后，Android 原生详情页需要能打开设置。
        assertTrue(isNativeDetailRoute("SETTINGS"))
        assertFalse(
            team.bjtuss.bjtuselfservice.shared.feature.shell.shouldOpenNativeSectionRoute(
                "SETTINGS",
                true,
                tabs,
            ),
        )
        assertTrue(
            team.bjtuss.bjtuselfservice.shared.feature.shell.shouldOpenNativeSectionRoute(
                "SETTINGS",
                true,
                bottomNavSections(AppPreferences(bottomNavigationItems = emptyList(), pinSettingsInNavigation = false)),
            ),
        )
        assertTrue(isNativeDetailRoute("CHANGELOG"))
    }
    @Test
    fun mailboxRootAndDetailsArePlatformNativeRoutes() {
        assertTrue(isNativeDetailRoute("MAILBOX"))
        assertTrue(isNativeDetailRoute("MAILBOX_DETAIL"))
        assertTrue(isNativeDetailRoute("MAILBOX_COMPOSE"))
        assertTrue(isNativeDetailRoute("PHYVLAB_DETAIL"))
        assertTrue(isNativeDetailRoute("PHYSICS_LAB_SETTINGS"))
        // Wave 6 独立播放页：漏掉白名单会导致 Android 原生页打开即关。
        assertTrue(isNativeDetailRoute("PLAYBACK_PLAYER"))
        assertFalse(isNativeDetailRoute("UNKNOWN_ROUTE"))
    }
}
