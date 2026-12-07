package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlin.test.Test
import kotlin.test.assertEquals
import team.bjtuss.bjtuselfservice.shared.auth.EntryMode

class HomeIdleStatusTest {
    @Test fun offlineModeWinsOverPerSourceFailures() {
        assertEquals(
            "离线模式",
            homeIdleStatusText(
                homeFailed = true,
                homeworkFailed = true,
                examFailed = true,
                courseFailed = true,
                hasAnySource = true,
                entryMode = EntryMode.OFFLINE,
            ),
        )
    }

    @Test fun loginRequiredUsesItsOwnStatusText() {
        assertEquals(
            "需要重新登录",
            homeIdleStatusText(
                homeFailed = false,
                homeworkFailed = false,
                examFailed = false,
                courseFailed = false,
                hasAnySource = true,
                entryMode = EntryMode.LOGIN_REQUIRED,
            ),
        )
    }

    @Test fun waitingSourceCannotShowTheSuccessCheckmark() {
        assertEquals("等待同步", homeIdleStatusText(false, false, false, false,
            hasAnySource = true, hasWaitingSource = true))
    }
    @Test
    fun homeFailureIsFullSyncFailureEvenIfChildrenSucceeded() {
        assertEquals(
            "同步失败",
            homeIdleStatusText(
                homeFailed = true,
                homeworkFailed = false,
                examFailed = false,
                courseFailed = false,
                hasAnySource = true,
            ),
        )
    }

    @Test
    fun onlyHomeworkFailureIsPartial() {
        assertEquals(
            "部分同步失败",
            homeIdleStatusText(
                homeFailed = false,
                homeworkFailed = true,
                examFailed = false,
                courseFailed = false,
                hasAnySource = true,
            ),
        )
    }

    @Test
    fun onlyPhyVlabFailureIsPartial() {
        assertEquals(
            "部分同步失败",
            homeIdleStatusText(
                homeFailed = false,
                homeworkFailed = false,
                examFailed = false,
                courseFailed = false,
                phyVlabFailed = true,
                hasAnySource = true,
            ),
        )
    }

    @Test
    fun noFailureWithSourceIsSynced() {
        assertEquals(
            "已同步",
            homeIdleStatusText(
                homeFailed = false,
                homeworkFailed = false,
                examFailed = false,
                courseFailed = false,
                hasAnySource = true,
            ),
        )
    }

    @Test
    fun noFailureWithoutSourceIsUnsynced() {
        assertEquals(
            "未同步",
            homeIdleStatusText(
                homeFailed = false,
                homeworkFailed = false,
                examFailed = false,
                courseFailed = false,
                hasAnySource = false,
            ),
        )
    }
}
