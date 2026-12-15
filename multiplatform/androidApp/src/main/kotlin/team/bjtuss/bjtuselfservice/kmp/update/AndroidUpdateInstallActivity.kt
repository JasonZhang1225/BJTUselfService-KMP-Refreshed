package team.bjtuss.bjtuselfservice.kmp.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.kmp.BjtuApplication

class AndroidUpdateFileProvider : FileProvider()

/** A visible Activity is the install entry point for both the App and the notification. */
class AndroidUpdateInstallActivity : ComponentActivity() {
    private val downloads get() = (application as BjtuApplication).appUpdates
    private val installPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        openWhenResumed(askForPermission = false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openWhenResumed(askForPermission = true)
    }

    private fun openWhenResumed(askForPermission: Boolean) {
        lifecycleScope.launch {
            lifecycle.withResumed { openInstaller(askForPermission) }
        }
    }

    private fun openInstaller(askForPermission: Boolean) {
        val tag = intent.getStringExtra(EXTRA_RELEASE_TAG)
        val apk = tag?.let(downloads::apkForInstall)
        if (tag == null || apk == null) {
            finish()
            return
        }
        try {
            if (packageManager.canRequestPackageInstalls()) {
                val uri = FileProvider.getUriForFile(this, "$packageName.updates", apk)
                startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                )
            } else if (askForPermission) {
                installPermission.launch(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", packageName, null)),
                )
                return
            } else {
                downloads.installUnavailable(tag, "请在系统设置中允许来自此应用的安装，然后再次点「安装更新」。")
            }
        } catch (_: RuntimeException) {
            downloads.installUnavailable(tag, "暂时无法打开系统安装界面，请重试。")
        }
        finish()
    }

    companion object {
        private const val EXTRA_RELEASE_TAG = "release-tag"

        internal fun intent(context: Context, tag: String): Intent =
            Intent(context, AndroidUpdateInstallActivity::class.java).putExtra(EXTRA_RELEASE_TAG, tag)
    }
}
