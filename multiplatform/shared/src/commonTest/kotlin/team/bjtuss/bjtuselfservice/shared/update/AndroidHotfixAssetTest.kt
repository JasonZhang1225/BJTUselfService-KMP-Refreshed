package team.bjtuss.bjtuselfservice.shared.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AndroidHotfixAssetTest {
    private val base = "bjtu_50_123_1"
    private val prefix = "https://github.com/${AppUpdateChecker.REPO}/releases/download/v2.0.6/"
    private fun select(vararg entries: String, reserved: Long = 0, host: String = prefix): AndroidHotfixAsset? {
        val assets = entries.map {
            val name = "android-$base-$it"
            AppUpdateChecker.ReleaseAsset(name, host + name)
        }
        return AppUpdateChecker.Release("v2.0.6", htmlUrl = "", assets = assets)
            .androidHotfixAsset(base, prefix, reserved)
    }

    @Test
    fun newestSequenceWinsAndWithdrawalCannotBeReplayed() {
        assertEquals(10L, select("9.revoke", "10.patch", "10.patch.manifest")?.sequence)
        assertEquals(true, select("1.patch", "1.patch.manifest", "2.revoke")?.revoke)
        assertNull(select("2.revoke", reserved = 2))
        assertNull(select("1.patch", "1.patch.manifest", reserved = 2))
    }

    @Test
    fun bothTaggedSourcesRequireTheSameReleaseAndCompleteMirror() {
        val tag = "v2.0.6"
        for (source in listOf(UpdateSource.GITHUB, UpdateSource.GITEE)) {
            val root = if (source == UpdateSource.GITHUB) "https://github.com/${AppUpdateChecker.REPO}"
                else "https://gitee.com/${AppUpdateChecker.GITEE_REPO}"
            val url = "$root/releases/download/$tag/"
            val names = listOf("app.apk", "app.dmg", "app.ipa", "app-Setup.exe",
                "android-$base-9.patch", "android-$base-9.patch.manifest")
            val assets = names.joinToString { """{"name":"$it","browser_download_url":"$url$it"}""" }
            val json = """{"tag_name":"$tag","html_url":"$root","body":"<!-- bjtu-mirror-ready:v1 -->","assets":[$assets]}"""
            val release = requireNotNull(AppUpdateChecker.decodeTaggedRelease(source, tag, json))
            assertEquals(9L, release.androidHotfixAsset(base, url, 8)?.sequence)
            assertNull(AppUpdateChecker.decodeTaggedRelease(source, "v2.0.7", json))
            if (source == UpdateSource.GITEE) {
                assertNull(AppUpdateChecker.decodeTaggedRelease(source, tag, json.replace("mirror-ready", "pending")))
            }
        }
    }

    @Test
    fun rejectsPartialDuplicateConflictingOrForeignAssets() {
        assertNull(select("1.revoke", "2.patch"))
        assertNull(select("1.revoke", "2.patch.manifest"))
        assertNull(select("1.patch", "1.patch.manifest", "1.revoke"))
        assertNull(select("1.revoke", "1.revoke"))
        assertNull(select("1.revoke", host = "https://example.org/"))
        assertNull(select("0.revoke"))
    }
}
