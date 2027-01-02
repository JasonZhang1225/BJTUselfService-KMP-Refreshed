package team.bjtuss.bjtuselfservice.kmp.update

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.kmp.BjtuApplication
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.feature.settings.LocalVersionLabel
import team.bjtuss.bjtuselfservice.kmp.BuildConfig
import team.bjtuss.bjtuselfservice.shared.feature.settings.AndroidUpdateDownloadHost
import team.bjtuss.bjtuselfservice.shared.feature.settings.LocalAndroidUpdateDownloadHost

internal fun ComponentActivity.observeAndroidUpdateInstallation() {
    val downloads = (application as BjtuApplication).appUpdates
    lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onResume(owner: LifecycleOwner) = downloads.hostResumed()
        override fun onPause(owner: LifecycleOwner) = downloads.hostPaused()
    })
    lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.RESUMED) {
            downloads.automaticInstallPending.collect { pending ->
                if (pending) downloads.openInstallerIfPending()
            }
        }
    }
}

@Composable
internal fun ComponentActivity.AndroidUpdateHost(content: @Composable () -> Unit) {
    val downloads = (application as BjtuApplication).appUpdates
    LaunchedEffect(downloads) { downloads.checkTestFeed() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val host = remember(downloads, permission) {
        AndroidUpdateDownloadHost { release ->
            downloads.promptFor(release) {
                if (downloads.shouldRequestNotifications()) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }
    CompositionLocalProvider(
        LocalAndroidUpdateDownloadHost provides host,
        LocalVersionLabel provides (AppUpdateChecker.runningAndroidPatch?.version ?: BuildConfig.VERSION_NAME),
        content = content,
    )
}
