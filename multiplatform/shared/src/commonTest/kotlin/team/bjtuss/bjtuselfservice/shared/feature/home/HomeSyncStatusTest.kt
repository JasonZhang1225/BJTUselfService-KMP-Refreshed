package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.auth.EntryMode
import team.bjtuss.bjtuselfservice.shared.feature.presentation.buildHomeSyncItems

class HomeSyncStatusTest {
    @Test fun citelStartupStateTracksScheduledWork() {
        fun item(busy: Boolean = false) = buildHomeSyncItems(
            isLoggingIn = false, homeBusy = false, homeFailed = false, homeReady = true,
            gradeBusy = false, gradeFailed = false, gradeReady = true,
            homeworkBusy = false, homeworkFailed = false, homeworkReady = true,
            examBusy = false, examFailed = false, examReady = true,
            courseBusy = false, courseFailed = false, courseReady = true,
            phyVlabEnabled = false, phyVlabBusy = false, phyVlabFailed = false, phyVlabReady = false,
            citelEnabled = true, citelBusy = busy,
        ).single { it.title == "CITEL 作业" }
        assertEquals("等待同步", item().detail)
        assertEquals(HomeSyncItemState.SYNCING, item(true).state)
        assertEquals("正在读取作业折扣与截止时间", item(true).detail)
    }

    @Test fun physicsItemsSitTogetherWithoutCampusNetworkSuffix() {
        val items = buildHomeSyncItems(
            isLoggingIn = false, homeBusy = false, homeFailed = false, homeReady = true,
            gradeBusy = false, gradeFailed = false, gradeReady = true,
            homeworkBusy = false, homeworkFailed = false, homeworkReady = true,
            examBusy = false, examFailed = false, examReady = true,
            courseBusy = false, courseFailed = false, courseReady = true,
            phyVlabEnabled = true, phyVlabBusy = true, phyVlabFailed = false, phyVlabReady = false,
            physicsLabEnabled = true, physicsLabBusy = true,
            physicsDemoEnabled = true, physicsDemoBusy = true,
            citelEnabled = true,
        )
        val titles = items.map { it.title }
        val physics = listOf("物理实验", "演示实验", "物理在线")
        val start = titles.indexOf("物理实验")
        assertEquals(physics, titles.subList(start, start + 3))
        assertTrue(items.filter { it.title in physics }.none { "需要校园网" in it.detail })
    }

    @Test
    fun offlineEntryShowsAuthFailureAndDialogTitle() {
        val items = buildHomeSyncItems(
            isLoggingIn = false, homeBusy = false, homeFailed = false, homeReady = true,
            gradeBusy = false, gradeFailed = false, gradeReady = true,
            homeworkBusy = false, homeworkFailed = false, homeworkReady = true,
            examBusy = false, examFailed = false, examReady = true,
            courseBusy = false, courseFailed = false, courseReady = true,
            phyVlabEnabled = false, phyVlabBusy = false, phyVlabFailed = false, phyVlabReady = false,
            entryMode = EntryMode.OFFLINE,
        )

        val auth = items.single { it.title == "统一身份认证" }
        assertEquals(HomeSyncItemState.FAILED, auth.state)
        assertEquals("无法连接 MIS，正在显示本地缓存", auth.detail)
        assertEquals(
            "离线模式",
            homeSyncDialogTitle(isLoggingIn = false, isSyncing = false, hasFailures = true, entryMode = EntryMode.OFFLINE),
        )
    }

    @Test fun certificateAndResponseFailuresAreDistinguishableFromOffline() {
        for ((mode, reason) in listOf(EntryMode.OFFLINE_CERTIFICATE to "证书", EntryMode.OFFLINE_RESPONSE to "响应异常")) {
            val items = buildHomeSyncItems(
                isLoggingIn = false, homeBusy = false, homeFailed = false, homeReady = true,
                gradeBusy = false, gradeFailed = false, gradeReady = true,
                homeworkBusy = false, homeworkFailed = false, homeworkReady = true,
                examBusy = false, examFailed = false, examReady = true,
                courseBusy = false, courseFailed = false, courseReady = true,
                phyVlabEnabled = false, phyVlabBusy = false, phyVlabFailed = false, phyVlabReady = false,
                entryMode = mode, citelEnabled = true, citelFailed = true, citelFailureDetail = "连接超时",
            )
            assertTrue(items.single { it.title == "统一身份认证" }.detail.contains(reason))
            assertEquals("连接超时", items.single { it.title == "CITEL 作业" }.detail)
        }
    }

    @Test
    fun loginRequiredEntryAsksForManualLogin() {
        val items = buildHomeSyncItems(
            isLoggingIn = false, homeBusy = false, homeFailed = false, homeReady = true,
            gradeBusy = false, gradeFailed = false, gradeReady = true,
            homeworkBusy = false, homeworkFailed = false, homeworkReady = true,
            examBusy = false, examFailed = false, examReady = true,
            courseBusy = false, courseFailed = false, courseReady = true,
            phyVlabEnabled = false, phyVlabBusy = false, phyVlabFailed = false, phyVlabReady = false,
            entryMode = EntryMode.LOGIN_REQUIRED,
        )

        val auth = items.single { it.title == "统一身份认证" }
        assertEquals(HomeSyncItemState.FAILED, auth.state)
        assertEquals("登录已失效，需要重新登录", auth.detail)
        assertEquals(
            "需要重新登录",
            homeSyncDialogTitle(isLoggingIn = false, isSyncing = false, hasFailures = true, entryMode = EntryMode.LOGIN_REQUIRED),
        )
    }

    @Test
    fun loginTakesPriorityOverSyncInDialogTitle() {
        assertEquals(
            "登录中",
            homeSyncDialogTitle(isLoggingIn = true, isSyncing = true, hasFailures = true),
        )
    }

    @Test
    fun syncTakesPriorityOverFailureWhileOtherModulesAreStillRunning() {
        assertEquals(
            "同步中",
            homeSyncDialogTitle(isLoggingIn = false, isSyncing = true, hasFailures = true),
        )
    }

    @Test
    fun failureIsShownOnlyAfterAllActiveSyncWorkStops() {
        assertEquals(
            "同步失败",
            homeSyncDialogTitle(isLoggingIn = false, isSyncing = false, hasFailures = true),
        )
    }
}
