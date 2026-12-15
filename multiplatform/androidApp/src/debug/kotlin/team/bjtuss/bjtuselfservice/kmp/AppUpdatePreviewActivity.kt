package team.bjtuss.bjtuselfservice.kmp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import team.bjtuss.bjtuselfservice.shared.feature.settings.AndroidUpdateDownloadUi
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppUpdateResultDialog
import team.bjtuss.bjtuselfservice.shared.feature.settings.UpdateCheckState
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource

/** 仅 debug：用固定发行版和进度预览更新弹窗。 */
class AppUpdatePreviewActivity : ComponentActivity() {
    private var downloading by mutableStateOf(false)
    private val previewUriHandler = object : UriHandler {
        override fun openUri(uri: String) = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = "https://github.com/${AppUpdateChecker.REPO}"
        val tagName = "v2.0.4-KMP"
        val asset = "BJTUSelfService-KMP-2.0.4-KMP-arm64-v8a.apk"
        val release = AppUpdateChecker.Release(
            tagName = tagName,
            htmlUrl = "https://example.invalid/releases/tag/$tagName",
            body = "更新弹窗预览。",
            assets = listOf(AppUpdateChecker.ReleaseAsset(asset, "$repository/releases/download/$tagName/$asset")),
        )
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) {
                CompositionLocalProvider(LocalUriHandler provides previewUriHandler) {
                    AppUpdateResultDialog(
                        check = UpdateCheckState.Done(release, hasUpdate = true),
                        onDismiss = ::finish,
                        androidDownload = if (downloading) {
                            AndroidUpdateDownloadUi.Downloading(UpdateSource.GITHUB, 0.48f) { downloading = false }
                        } else {
                            AndroidUpdateDownloadUi.Available { downloading = true }
                        },
                    )
                }
            }
        }
    }
}
