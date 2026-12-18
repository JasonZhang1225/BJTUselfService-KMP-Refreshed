package team.bjtuss.bjtuselfservice.shared.runtime

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.cleanup.CleanupPlatform
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PUBLIC_DATA_FIXTURE_V1_ETAG
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PUBLIC_DATA_FIXTURE_V1_JSON
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataSourceFetcher
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataSourceFetchResult

/** 设备级公开数据源不创建账号会话即可刷新，模拟完全未登录 MIS 的启动路径。 */
class DevicePublicDataSourceTest {
    private val cleanup = object : CleanupPlatform {
        override suspend fun clearPresentation(allLocalData: Boolean): Boolean = true
        override suspend fun clearManagedTemporaryFiles(): Boolean = true
        override suspend fun clearDeviceSettings(removeAgent: Boolean): Boolean = true
    }

    @Test
    fun deviceRepositoryRefreshesWithoutAnyMisAccountOrSession() = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { CacheDatabaseSql.Schema.create(it) }
        val cache = CacheStore(driver)
        val runtime = AppRuntime(Dispatchers.Unconfined, cleanup) { error("MIS transport must not be created") }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            var calls = 0
            val fetcher = object : PublicDataSourceFetcher {
                override suspend fun fetch(etag: String?): PublicDataSourceFetchResult {
                    calls += 1
                    return if (etag == PUBLIC_DATA_FIXTURE_V1_ETAG) {
                        PublicDataSourceFetchResult.NotModified(etag)
                    } else {
                        PublicDataSourceFetchResult.Updated(PUBLIC_DATA_FIXTURE_V1_JSON, PUBLIC_DATA_FIXTURE_V1_ETAG)
                    }
                }
            }
            runtime.bindPublicDataSource(cache, fetcher)
            val repository = assertNotNull(runtime.publicDataSourceRepository)
            assertNull(runtime.session.value, "尚未登录时没有账号会话")
            assertNull(runtime.currentAccount)
            val job = assertNotNull(repository.refreshIfDue(scope))
            job.join()
            assertEquals(1, calls)
            val state = repository.state.value
            assertNotNull(state.payload)
            assertEquals(2, state.announcements.size)
            assertEquals(4, state.holidays.size)
            assertNull(runtime.session.value)
        } finally {
            scope.cancel()
            runtime.close()
            cache.close()
            runCatching { driver.close() }
        }
    }
}
