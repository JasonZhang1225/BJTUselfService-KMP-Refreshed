package team.bjtuss.bjtuselfservice.shared

import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppSection
import team.bjtuss.bjtuselfservice.shared.feature.shell.HOMEWORK_DETAIL_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.feature.shell.PLAYBACK_PLAYER_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.feature.shell.PlaybackPlayerRoute
import team.bjtuss.bjtuselfservice.shared.feature.shell.bottomNavSections
import team.bjtuss.bjtuselfservice.shared.feature.shell.toAppRoute
import team.bjtuss.bjtuselfservice.shared.feature.shell.MAILBOX_COMPOSE_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.feature.shell.MAILBOX_DETAIL_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.feature.shell.isNativeTabRoute
import team.bjtuss.bjtuselfservice.shared.feature.shell.nativeRouteTitle
import team.bjtuss.bjtuselfservice.shared.feature.shell.shouldOpenNativeSectionRoute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * M17 原生壳桥接：宿主容器只能看到 routeId 字符串与静态标题，这里锁定它和 Compose
 * 自绘底栏使用同一份一级入口定义，避免两端各自维护列表后漂移。
 */
class NativeShellBridgeTest {
    @Test
    fun hostedRoutesKeepOneBackStackAcrossRotationAndUnfolding() {
        WindowClass.entries.forEach { windowClass ->
            assertTrue(team.bjtuss.bjtuselfservice.shared.feature.shell.usesNativeSecondaryRoutes(true, windowClass, true))
            assertFalse(team.bjtuss.bjtuselfservice.shared.feature.shell.usesNativeSecondaryRoutes(false, windowClass, true))
        }
        assertFalse(team.bjtuss.bjtuselfservice.shared.feature.shell.usesNativeSecondaryRoutes(true, WindowClass.Expanded, false))
        assertTrue(team.bjtuss.bjtuselfservice.shared.feature.shell.usesNativeSecondaryRoutes(true, WindowClass.Compact, false))
    }

    @Test
    fun compactBottomBarEntriesAreNativeTabs() {
        listOf("HOME", "SCHEDULE", "GRADES", "MORE", "SETTINGS").forEach {
            assertTrue(isNativeTabRoute(it), "$it 应被识别为一级入口")
        }
    }

    @Test
    fun secondLevelAndUnknownRoutesAreNotNativeTabs() {
        listOf("MAILBOX", "CHANGELOG", "HOMEWORK", "PHYVLAB", "MAILBOX_DETAIL", "CLASSROOM_DETAIL", "UNKNOWN_ROUTE").forEach {
            assertFalse(isNativeTabRoute(it), "$it 不是默认五槽位一级入口")
        }
    }

    @Test
    fun nativeTitlesCoverHostBarWithoutWaitingForCompose() {
        assertEquals("首页", nativeRouteTitle("HOME"))
        assertEquals("应用", nativeRouteTitle("MORE"))
        assertEquals("作业详情", nativeRouteTitle(HOMEWORK_DETAIL_ROUTE_ID))
        assertEquals("物理实验账号设置", nativeRouteTitle("PHYSICS_LAB_SETTINGS"))
        assertEquals("校历下载", nativeRouteTitle("CALENDAR"))
        assertEquals("邮件详情", nativeRouteTitle(MAILBOX_DETAIL_ROUTE_ID))
        assertEquals("回放播放与下载", nativeRouteTitle("PLAYBACK_DETAIL"))
        // Wave 6 独立播放页：Android / iOS 原生压栈，标题由宿主栏显示。
        assertEquals("课程回放", nativeRouteTitle(PLAYBACK_PLAYER_ROUTE_ID))
        assertFalse(isNativeTabRoute(PLAYBACK_PLAYER_ROUTE_ID))
        assertEquals(PlaybackPlayerRoute, PLAYBACK_PLAYER_ROUTE_ID.toAppRoute())
        assertFalse(isNativeTabRoute("PLAYBACK_DETAIL"))
        assertTrue(shouldOpenNativeSectionRoute("PLAYBACK_DETAIL", useNativeSecondaryRoutes = true))
        // 写信页的返回要先取消草稿，标题栏仍归页面自己，宿主不得抢先显示。
        assertEquals("", nativeRouteTitle(MAILBOX_COMPOSE_ROUTE_ID))
        assertEquals("", nativeRouteTitle("UNKNOWN_ROUTE"))
    }

    @Test
    fun firstLevelTabsStayInTheNativeTabBar() {
        assertFalse(shouldOpenNativeSectionRoute("GRADES", useNativeSecondaryRoutes = true))
        assertFalse(shouldOpenNativeSectionRoute("SCHEDULE", useNativeSecondaryRoutes = true))
        // 物理在线在 5 槽位默认配置下归入「应用」，手动加进底栏后不压栈。
        assertTrue(shouldOpenNativeSectionRoute("PHYVLAB", useNativeSecondaryRoutes = true))
        // 回退壳（iOS 26 以下）不开原生二级路由时仍走 Compose 栈。
        assertFalse(shouldOpenNativeSectionRoute("PHYVLAB", useNativeSecondaryRoutes = false))
        // 目录本身与真正在底栏上的入口都不该被压栈。
        assertFalse(shouldOpenNativeSectionRoute("MORE", useNativeSecondaryRoutes = true))
        assertFalse(shouldOpenNativeSectionRoute("SETTINGS", useNativeSecondaryRoutes = true))
    }

    @Test
    fun bottomBarNeverExceedsFiveSlotsEvenAfterLegacyUpgrade() {
        val upgraded = bottomNavSections(
            AppPreferences(bottomNavigationItems = listOf("ASSIGNMENTS", "SCHEDULE", "LIBRARY_SEATS")),
        )
        assertEquals(5, upgraded.size)
        assertEquals(listOf(AppSection.HOME, AppSection.ASSIGNMENTS, AppSection.SCHEDULE, AppSection.MORE, AppSection.SETTINGS), upgraded)
    }

}
