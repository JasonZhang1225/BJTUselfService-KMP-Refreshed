package team.bjtuss.bjtuselfservice.shared.feature.settings

import team.bjtuss.bjtuselfservice.shared.update.UpdateSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppUpdateDownloadUiTest {
    @Test
    fun completeConfirmLabelDefaultsToInstallUpdate() {
        val complete = AppUpdateDownloadUi.Complete(source = UpdateSource.GITHUB, onInstall = {}, onClose = {})
        assertEquals("安装更新", complete.confirmLabel)
        assertEquals("安装更新", appUpdateCompleteConfirmLabel(complete))
    }

    @Test
    fun completeUsesCustomConfirmLabelOnlyWhenInstallActionExists() {
        val installable = AppUpdateDownloadUi.Complete(
            source = UpdateSource.GITEE,
            onInstall = {},
            detail = "补丁已下载",
            confirmLabel = "立即重启并安装",
            onClose = {},
        )
        assertEquals("立即重启并安装", appUpdateCompleteConfirmLabel(installable))
        assertNull(appUpdateCompleteConfirmLabel(installable.copy(onInstall = null)))
    }

    @Test
    fun completeTrailingLambdaCallSiteKeepsWorkingWithDefaultConfirmLabel() {
        var installed = false
        var closed = false
        val complete = AppUpdateDownloadUi.Complete(UpdateSource.GITHUB, { installed = true }, "已下载") { closed = true }
        assertEquals("安装更新", complete.confirmLabel)
        assertEquals("已下载", complete.detail)
        assertEquals("安装更新", appUpdateCompleteConfirmLabel(complete))
        complete.onInstall?.invoke()
        complete.onClose()
        assertTrue(installed)
        assertTrue(closed)
    }
}
