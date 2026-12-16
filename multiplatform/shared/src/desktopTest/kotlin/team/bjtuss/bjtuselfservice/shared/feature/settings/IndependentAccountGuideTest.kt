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
            assertTrue(guide.advance(site))
            assertFalse(guide.advance(site, neverShow = true))
            guide.skipAll(site)
            guide.initialize { error("host recreation must not restart the guide") }
        }
        assertNull(guide.current)
        assertEquals(GuideSite.ONLINE, cache.start().current)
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
