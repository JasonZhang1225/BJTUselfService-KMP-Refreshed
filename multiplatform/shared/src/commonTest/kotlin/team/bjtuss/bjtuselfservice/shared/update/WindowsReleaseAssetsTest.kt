package team.bjtuss.bjtuselfservice.shared.update

import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import kotlin.test.*

class WindowsReleaseAssetsTest {
    @Test fun exeOnlyReleaseSelectsSetupOnBothSources() {
        val platform = PlatformInfo(PlatformFamily.MacOS, "Windows", isWindows = true)
        val tag = "v2.0.5-KMP"
        val stem = "BJTUselfServiceKMP-2.0.5-build123.1"
        val names = listOf("$stem-Setup.exe", "app.apk", "app.ipa", "app.dmg", "app-win-patch.zip", "other.exe")
        for (source in listOf(UpdateSource.GITHUB, UpdateSource.GITEE)) {
            val base = if (source == UpdateSource.GITHUB) "https://github.com/${AppUpdateChecker.REPO}"
                else "https://gitee.com/${AppUpdateChecker.GITEE_REPO}"
            val assets = names.joinToString(",") { name ->
                """{"name":"$name","browser_download_url":"$base/releases/download/$tag/$name","size":123}"""
            }
            val body = """{"tag_name":"$tag","html_url":"$base/releases/tag/$tag","body":"$stem-Setup.exe ${AppUpdateChecker.MIRROR_READY}","assets":[$assets]}"""
            val release = assertNotNull(AppUpdateChecker.decodeTaggedRelease(source, tag, body))
            assertTrue(AppUpdateChecker.isNewer(release, "2.0.4-Expressive"))
            assertEquals("$base/releases/download/$tag/$stem-Setup.exe", AppUpdateChecker.installerDownloadUrl(release, platform))
            assertNull(AppUpdateChecker.installerDownloadUrl(release.copy(
                assets = release.assets.filterNot { it.name.endsWith("-Setup.exe") },
            ), platform))
            if (source == UpdateSource.GITEE) {
                assertNull(AppUpdateChecker.decodeTaggedRelease(source, tag, body.replace("$stem-Setup.exe", "missing.txt")))
                assertNull(AppUpdateChecker.decodeTaggedRelease(source, tag, body.replace(AppUpdateChecker.MIRROR_READY, "")))
            }
        }
    }
}
