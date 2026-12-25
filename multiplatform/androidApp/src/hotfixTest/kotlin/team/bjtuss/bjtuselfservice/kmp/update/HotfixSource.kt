package team.bjtuss.bjtuselfservice.kmp.update

import android.app.Application
import java.io.File
import team.bjtuss.bjtuselfservice.kmp.BuildConfig
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

/** Only compiled with -PandroidHotfixTest=true, never part of the distributed application. */
internal object HotfixSource {
    private fun directory(app: Application): File {
        check(app.packageName.endsWith(".hftest"))
        return File(checkNotNull(app.getExternalFilesDir(null)), "test-feed")
    }

    fun testPrefix(@Suppress("UNUSED_PARAMETER") release: AppUpdateChecker.Release): String? = null

    suspend fun initialRelease(app: Application): AppUpdateChecker.Release? {
        android.util.Log.i("HotfixTest", team.bjtuss.bjtuselfservice.kmp.hotfix.HotfixRules.versionLabel(AppUpdateChecker.CURRENT_VERSION))
        val root = directory(app)
        val trigger = File(root, "offer")
        if (!trigger.isFile || !trigger.delete()) return null
        val tag = "v2.0.6"
        val prefix = "https://github.com/${AppUpdateChecker.REPO}/releases/"
        val filename = "android-${BuildConfig.HOTFIX_ID}-1.patch"
        return AppUpdateChecker.Release(
            tag, htmlUrl = prefix + "tag/$tag", body = "本机验证 · 仅更新 Android 修复代码",
            assets = listOf("full.apk", filename, "$filename.manifest").map {
                AppUpdateChecker.ReleaseAsset(it, prefix + "download/$tag/$it")
            },
        )
    }

    fun read(app: Application, location: String, limit: Int): ByteArray {
        val file = File(directory(app), location.substringAfterLast('/'))
        require(file.length() in 1..limit.toLong())
        return file.readBytes()
    }
}
