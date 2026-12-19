package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSyncItemState

class PublicDataStatusTest {
    private val fixturePayload = (parsePublicDataSourceJson(PUBLIC_DATA_FIXTURE_V1_JSON) as PublicDataParseResult.Valid).payload
    @Test
    fun activityOnlyContentOmitsEmptyCategoriesAndSourceLabels() {
        val payload = fixturePayload.copy(
            announcements = emptyList(),
            holidays = emptyList(),
            activities = listOf(PublicDataActivity()),
        )
        assertEquals("活动主题 1 项", publicDataSourceSyncItem(PublicDataState(payload = payload)).detail)
    }

    private val successAt = 1_797_561_000L // 2026-12-18 10:30 北京时间

    @Test
    fun publicDataSourceAndSitesPersonalSyncAreSeparateRowsWithOwnSuccessAndFailure() {
        val publicOk = publicDataSourceSyncItem(
            PublicDataState(payload = fixturePayload, lastSuccessAtEpochSeconds = successAt),
        )
        assertEquals("公开数据源", publicOk.title)
        assertEquals(HomeSyncItemState.SUCCESS, publicOk.state)
        assertEquals("最近成功：12月18日 10:30", publicOk.lastSuccessText)
        assertNull(publicOk.failureReason)
        assertTrue("公告 2 条、校历日期 4 项" in publicOk.detail, publicOk.detail)
        assertTrue("非官方" !in publicOk.detail, publicOk.detail)
        assertEquals(false, publicOk.primary)

        val publicFailed = publicDataSourceSyncItem(
            PublicDataState(
                payload = fixturePayload,
                lastSuccessAtEpochSeconds = successAt,
                failureReason = "HTTP 503",
            ),
        )
        assertEquals("公开数据源", publicFailed.title)
        assertEquals(HomeSyncItemState.FAILED, publicFailed.state)
        assertEquals("最近成功：12月18日 10:30", publicFailed.lastSuccessText)
        assertEquals("HTTP 503", publicFailed.failureReason)
        assertTrue("已保留上次有效内容" in publicFailed.detail, publicFailed.detail)

        val sitesOk = sitesPersonalSyncItem(
            SitesPersonalSyncSnapshot(
                available = true,
                paired = true,
                phaseRunning = true,
                phaseLabel = "运行中。",
                lastSuccessAtEpochSeconds = successAt,
            ),
        )
        assertEquals("Sites 个人同步", sitesOk.title)
        assertEquals(HomeSyncItemState.SUCCESS, sitesOk.state)
        assertEquals("最近成功：12月18日 10:30", sitesOk.lastSuccessText)
        assertNull(sitesOk.failureReason)

        val sitesFailed = sitesPersonalSyncItem(
            SitesPersonalSyncSnapshot(
                available = true,
                paired = true,
                phaseFailure = true,
                phaseLabel = "已停止：Site 不再接受本机（设备被撤销或令牌失效），请重新配对。",
                lastSuccessAtEpochSeconds = 1_797_560_000L,
                lastError = "HTTP 401",
            ),
        )
        assertEquals("Sites 个人同步", sitesFailed.title)
        assertEquals(HomeSyncItemState.FAILED, sitesFailed.state)
        assertEquals("最近成功：12月18日 10:13", sitesFailed.lastSuccessText)
        assertEquals("HTTP 401", sitesFailed.failureReason)
        assertTrue("重新配对" in sitesFailed.detail, sitesFailed.detail)

        // 两行彼此独立：标题、最近成功时间与失败原因互不混用。
        assertNotEquals(publicOk.title, sitesOk.title)
        assertNotEquals(publicFailed.failureReason, sitesFailed.failureReason)
        assertNotEquals(publicFailed.lastSuccessText, sitesFailed.lastSuccessText)
        val rows = listOf(publicFailed, sitesFailed)
        assertEquals(listOf("公开数据源", "Sites 个人同步"), rows.map { it.title })
        assertEquals(listOf("HTTP 503", "HTTP 401"), rows.map { it.failureReason })
    }

    @Test
    fun sitesPersonalSyncShowsUnpairedTerminalAndWaitingStates() {
        val unpaired = sitesPersonalSyncItem(SitesPersonalSyncSnapshot(available = true, paired = false))
        assertEquals(HomeSyncItemState.WAITING, unpaired.state)
        assertEquals("尚未配对私人 Site", unpaired.detail)
        assertEquals("最近成功：尚未成功", unpaired.lastSuccessText)

        val unavailable = sitesPersonalSyncItem(SitesPersonalSyncSnapshot(available = false))
        assertEquals(HomeSyncItemState.WAITING, unavailable.state)
        assertTrue("未启用" in unavailable.detail, unavailable.detail)

        val terminalWithoutLastError = sitesPersonalSyncItem(
            SitesPersonalSyncSnapshot(
                available = true,
                paired = true,
                phaseFailure = true,
                phaseLabel = "已停止：电脑端与 Site 模板版本不一致，请更新。",
            ),
        )
        assertEquals(HomeSyncItemState.FAILED, terminalWithoutLastError.state)
        assertTrue("版本不一致" in terminalWithoutLastError.failureReason.orEmpty())
        assertEquals("最近成功：尚未成功", terminalWithoutLastError.lastSuccessText)

        val waitingLogin = sitesPersonalSyncItem(
            SitesPersonalSyncSnapshot(
                available = true,
                paired = true,
                phaseLabel = "等待 App 登录完成后开始同步。",
            ),
        )
        assertEquals(HomeSyncItemState.WAITING, waitingLogin.state)
        assertEquals("等待 App 登录完成后开始同步。", waitingLogin.detail)
        assertNull(waitingLogin.failureReason)
    }

    @Test
    fun publicDataSyncItemCoversWaitingRefreshingAndOfficialContent() {
        val waiting = publicDataSourceSyncItem(PublicDataState())
        assertEquals(HomeSyncItemState.WAITING, waiting.state)
        assertEquals("尚未刷新", waiting.detail)
        assertNull(waiting.lastSuccessText)
        assertNull(waiting.failureReason)

        val refreshing = publicDataSourceSyncItem(
            PublicDataState(payload = fixturePayload, lastSuccessAtEpochSeconds = successAt, isRefreshing = true),
        )
        assertEquals(HomeSyncItemState.SYNCING, refreshing.state)
        assertEquals("正在刷新公开数据", refreshing.detail)
        assertNull(refreshing.failureReason)
        assertEquals("最近成功：12月18日 10:30", refreshing.lastSuccessText)

        val neverSucceededFailed = publicDataSourceSyncItem(PublicDataState(failureReason = "连接超时"))
        assertEquals(HomeSyncItemState.FAILED, neverSucceededFailed.state)
        assertEquals("连接超时", neverSucceededFailed.failureReason)
        assertEquals("刷新失败，暂无缓存内容", neverSucceededFailed.detail)

        val officialPayload = fixturePayload.copy(origin = "official")
        val official = publicDataSourceSyncItem(PublicDataState(payload = officialPayload, lastSuccessAtEpochSeconds = successAt))
        assertTrue("官方发布" !in official.detail, official.detail)
        assertTrue("非官方" !in official.detail, official.detail)
    }

    @Test
    fun timeFormattingUsesBeijingTimeAndHandlesMissingValues() {
        assertEquals("尚未成功", formatPublicDataTime(null))
        assertEquals("尚未成功", formatPublicDataTime(0L))
        assertEquals("12月18日 10:30", formatPublicDataTime(successAt))
        assertEquals("最近成功：尚未成功", formatLastSuccessText(null))
        assertEquals("最近成功：12月18日 10:30", formatLastSuccessText(successAt))
    }
}
