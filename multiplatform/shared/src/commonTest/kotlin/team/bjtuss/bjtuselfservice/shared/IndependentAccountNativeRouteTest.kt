package team.bjtuss.bjtuselfservice.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.WindowClass
import team.bjtuss.bjtuselfservice.shared.feature.shell.*

class IndependentAccountNativeRouteTest {
    @Test
    fun allFourAccountSettingsCanOpenInAnAndroidActivity() {
        val routes = mapOf(
            PHYVLAB_SETTINGS_ROUTE_ID to PhyVlabSettingsRoute,
            PHYSICS_LAB_SETTINGS_ROUTE_ID to PhysicsLabSettingsRoute,
            PHYSICS_DEMO_SETTINGS_ROUTE_ID to PhysicsDemoSettingsRoute,
            CITEL_SETTINGS_ROUTE_ID to CitelSettingsRoute,
        )
        routes.forEach { (id, route) ->
            assertEquals(route, id.toAppRoute())
            assertTrue(isNativeDetailRoute(id), "Android rejected account settings: $id")
            assertTrue(nativeRouteTitle(id).isNotBlank())
        }
    }

    @Test
    fun citelBatchCacheCanOpenFromAgentSettingsInNativeNavigation() {
        assertTrue(isNativeDetailRoute(AI_ASSISTANT_SETTINGS_ROUTE_ID))
        assertTrue(isNativeDetailRoute(CITEL_BATCH_CACHE_ROUTE_ID))
        assertEquals(CitelBatchCacheRoute, CITEL_BATCH_CACHE_ROUTE_ID.toAppRoute())
        assertEquals("CITEL 题面缓存", nativeRouteTitle(CITEL_BATCH_CACHE_ROUTE_ID))
    }

    @Test
    fun physicsDemoQueryCanOpenInAnAndroidActivity() {
        assertEquals(PhysicsDemoRoute, PHYSICS_DEMO_ROUTE_ID.toAppRoute())
        assertTrue(isNativeDetailRoute(PHYSICS_DEMO_ROUTE_ID))
    }

    @Test
    fun smallWindowsUseActivitiesWhileExpandedRootUsesInlineNavigation() {
        assertTrue(usesNativeSecondaryRoutes(true, WindowClass.Compact, false))
        assertFalse(usesNativeSecondaryRoutes(true, WindowClass.Expanded, false))
        assertTrue(usesNativeSecondaryRoutes(true, WindowClass.Expanded, true))
    }

    @Test
    fun storageUsagePageCanOpenInAnAndroidActivity() {
        assertEquals(StorageUsageRoute, STORAGE_USAGE_ROUTE_ID.toAppRoute())
        assertTrue(isNativeDetailRoute(STORAGE_USAGE_ROUTE_ID), "Android 拒绝了空间占用页")
        assertEquals("空间占用", nativeRouteTitle(STORAGE_USAGE_ROUTE_ID))
        assertFalse(isNativeTabRoute(STORAGE_USAGE_ROUTE_ID))
    }

    @Test
    fun navigationSettingsOpensAsANativeDetail() {
        assertEquals(NavigationSettingsRoute, NAVIGATION_SETTINGS_ROUTE_ID.toAppRoute())
        assertTrue(isNativeDetailRoute(NAVIGATION_SETTINGS_ROUTE_ID))
        assertEquals("侧栏与底栏", nativeRouteTitle(NAVIGATION_SETTINGS_ROUTE_ID))
        assertFalse(isNativeTabRoute(NAVIGATION_SETTINGS_ROUTE_ID))
    }

    @Test
    fun appearancePageCanOpenInAnAndroidActivity() {
        assertEquals(AppearanceRoute, APPEARANCE_ROUTE_ID.toAppRoute())
        assertTrue(isNativeDetailRoute(APPEARANCE_ROUTE_ID), "Android 拒绝了外观页")
        assertEquals("外观", nativeRouteTitle(APPEARANCE_ROUTE_ID))
        assertFalse(isNativeTabRoute(APPEARANCE_ROUTE_ID))
    }

    @Test
    fun flowerQuotesSettingsPageCanOpenInAnAndroidActivity() {
        assertEquals(FlowerQuotesSettingsRoute, FLOWER_QUOTES_SETTINGS_ROUTE_ID.toAppRoute())
        assertTrue(isNativeDetailRoute(FLOWER_QUOTES_SETTINGS_ROUTE_ID), "Android 拒绝了小花台词配置页")
        assertEquals("小花台词", nativeRouteTitle(FLOWER_QUOTES_SETTINGS_ROUTE_ID))
        assertFalse(isNativeTabRoute(FLOWER_QUOTES_SETTINGS_ROUTE_ID))
    }
}
