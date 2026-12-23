package team.bjtuss.bjtuselfservice.shared.feature.settings

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.runBlocking
import kotlin.test.*
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql

class IndependentAccountGuideTest {
    private fun checkGuide(block: suspend (CacheStore) -> Unit) = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver)
        val cache = CacheStore(driver)
        try { block(cache) } finally { cache.close() }
    }

    private suspend fun CacheStore.start(scope: String = "first", vararg configured: GuideSite) =
        IndependentAccountGuide(this, scope).also { it.initialize { configured.toSet() } }

    @Test fun startsInOrderAndIgnoresStaleCallbacksAndHostRecreation() = checkGuide { cache ->
        val guide = cache.start()
        for (site in listOf(GuideSite.ONLINE, GuideSite.LAB, GuideSite.DEMO, GuideSite.CITEL)) {
            assertEquals(site, guide.current)
            assertFalse(guide.showNavigation)
            guide.finishNavigation()
            assertTrue(guide.advance(site))
            assertFalse(guide.advance(site, neverShow = true))
            guide.skipAll(site)
            guide.initialize { error("host recreation must not restart the guide") }
        }
        assertNull(guide.current)
        assertTrue(guide.showNavigation)
        assertTrue(guide.blocking)
        guide.finishNavigation()
        assertFalse(guide.blocking)
        assertEquals(GuideSite.ONLINE, cache.start().current)
    }

    @Test fun navigationFollowsLastPendingSiteAndIsRememberedPerAccount() = checkGuide { cache ->
        val all = GuideSite.entries.toTypedArray()
        val guide = cache.start("first", GuideSite.LAB, GuideSite.DEMO, GuideSite.CITEL)
        assertTrue(guide.advance(GuideSite.ONLINE, neverShow = true))
        assertTrue(guide.showNavigation)
        guide.initialize { error("do not restart after host recreation") }
        guide.finishNavigation()
        cache.clearAccountCache("first")
        assertFalse(cache.start("first", *all).blocking)
        assertTrue(cache.start("second", *all).showNavigation)
        cache.clearAccountData("first")
        assertTrue(cache.start("first", *all).showNavigation)
    }

    @Test fun failedInitializationDoesNotOpenNavigationOrMarkItSeen() = checkGuide { cache ->
        val guide = IndependentAccountGuide(cache, "first")
        assertTrue(guide.blocking)
        guide.initialize { error("unavailable") }
        assertFalse(guide.blocking)
        assertTrue(cache.start("first", *GuideSite.entries.toTypedArray()).showNavigation)
    }

    @Test fun upgradeSkipsExistingAccountsIncludingDisabledSites() = checkGuide { cache ->
        val guide = cache.start("first", GuideSite.ONLINE, GuideSite.DEMO)
        assertEquals(GuideSite.LAB, guide.current)
        guide.advance(GuideSite.LAB)
        assertEquals(GuideSite.CITEL, guide.current)
        assertNull(cache.start("first", *GuideSite.entries.toTypedArray()).current)
    }

    @Test fun skipAllOnlyEndsThisSessionAndPermanentSkipIsPerSiteAndAccount() = checkGuide { cache ->
        val guide = cache.start()
        assertTrue(guide.advance(GuideSite.ONLINE, neverShow = true))
        guide.skipAll(GuideSite.LAB)
        assertNull(guide.current)
        assertFalse(guide.blocking)
        assertTrue(cache.start("first", *GuideSite.entries.toTypedArray()).showNavigation)
        cache.clearAccountCache("first")
        assertEquals(GuideSite.LAB, cache.start().current)
        assertEquals(GuideSite.ONLINE, cache.start("second").current)
        cache.clearAccountData("first")
        assertEquals(GuideSite.ONLINE, cache.start().current)
    }

    @Test fun submissionRequiresBothFieldsAndLocksUntilCompletion() {
        val form = GuideForm()
        assertFalse(form.canSubmit)
        form.username = "fixture"
        form.password = "  "
        assertFalse(form.canSubmit)
        form.password = "fixture"
        assertTrue(form.canSubmit)
        form.busy = true
        assertFalse(form.canSubmit)
        form.busy = false
        form.password = ""
        form.needsEnable = true
        assertTrue(form.canSubmit)
    }
}
