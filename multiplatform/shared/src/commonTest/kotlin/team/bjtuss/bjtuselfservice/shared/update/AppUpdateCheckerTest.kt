package team.bjtuss.bjtuselfservice.shared.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo

class AppUpdateCheckerTest {
    @Test
    fun hotfixTagsPreserveDisplayTextAndCompareByNumber() {
        val patch = AppUpdateChecker.AndroidPatch("base", "v2.0.5Hotfix1", 1, null)
        assertEquals("2.0.5Hotfix1", patch.version)
        assertTrue(AppUpdateChecker.compareVersions(patch.tag, "2.0.5") > 0)
        assertTrue(AppUpdateChecker.compareVersions("2.0.5Hotfix10", "v2.0.5Hotfix2") > 0)
        assertEquals(0, AppUpdateChecker.compareVersions("v2.0.5-hotfix01", patch.version))
        assertTrue(AppUpdateChecker.compareVersions("2.0.6", "v2.0.5Hotfix10") > 0)
    }

    @Test
    fun kmpASuffixIsNewerThanPlainKmp() {
        assertTrue(AppUpdateChecker.compareVersions("v1.7.2-KMP-A", "1.7.2-KMP") > 0)
        assertTrue(AppUpdateChecker.compareVersions("1.7.2-KMP", "v1.7.2-KMP-A") < 0)
        assertTrue(AppUpdateChecker.compareVersions("v1.7.2-KMP-A", "1.7.2-KMP-A") == 0)
        assertTrue(AppUpdateChecker.compareVersions("v1.7.3-KMP-A", "1.7.3-KMP") > 0)
        assertTrue(AppUpdateChecker.compareVersions("1.7.3-A-KMP", "1.7.3-KMP") < 0)
        assertTrue(AppUpdateChecker.compareVersions("v1.7.3-KMP-B", "1.7.3-KMP-A") > 0)
        assertTrue(AppUpdateChecker.compareVersions("1.7.3-B", "1.7.3-KMP-A") < 0)
    }

    @Test
    fun bareASuffixIsOlderThanKmp() {
        // 1.7.2-A 的后缀按字典序小于 KMP，不能当热修版本号。
        assertTrue(AppUpdateChecker.compareVersions("1.7.2-A", "1.7.2-KMP") < 0)
    }

    @Test
    fun formalVersionOnlyOffersNewerReleases() {
        assertTrue(AppUpdateChecker.CURRENT_VERSION == "2.0.5-Beta")
        assertTrue(AppUpdateChecker.CURRENT_BUILD == 50)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "2.0.1-KMP") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "2.0.0-KMP") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "2.0.0-Alpha") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "2.0.0-Beta") > 0)
        assertFalse(AppUpdateChecker.isNewer(AppUpdateChecker.Release("v2.0.0-KMP", htmlUrl = "https://github.com/release")))
        assertFalse(AppUpdateChecker.isNewer(AppUpdateChecker.Release("v2.0.1-Alpha", htmlUrl = "https://github.com/release")))
        assertFalse(AppUpdateChecker.isNewer(AppUpdateChecker.Release("v2.0.1-KMP", htmlUrl = "https://github.com/release")))
        assertFalse(AppUpdateChecker.isNewer(AppUpdateChecker.Release("v2.0.2-Alpha-fix", htmlUrl = "https://github.com/release")))
        assertFalse(AppUpdateChecker.isNewer(AppUpdateChecker.Release("v2.0.2-KMP", htmlUrl = "https://github.com/release")))
        assertFalse(AppUpdateChecker.isNewer(AppUpdateChecker.Release("v2.0.3-Alpha", htmlUrl = "https://github.com/release")))
        assertFalse(AppUpdateChecker.isNewer(AppUpdateChecker.Release("v2.0.3-KMP", htmlUrl = "https://github.com/release")))
        assertFalse(AppUpdateChecker.isNewer(AppUpdateChecker.Release("v2.0.4-Alpha", htmlUrl = "https://github.com/release")))
        assertFalse(AppUpdateChecker.isNewer(AppUpdateChecker.Release("v2.0.4-Expressive", htmlUrl = "https://github.com/release")))
        assertFalse(AppUpdateChecker.isNewer(AppUpdateChecker.Release("v2.0.5-Alpha", htmlUrl = "https://github.com/release")))
        assertFalse(AppUpdateChecker.isNewer(AppUpdateChecker.Release("v2.0.5-Beta", htmlUrl = "https://github.com/release")))
        assertTrue(AppUpdateChecker.compareVersions("2.0.1-KMP", AppUpdateChecker.CURRENT_VERSION) < 0)
        assertTrue(AppUpdateChecker.compareVersions("2.0.1-Beta", AppUpdateChecker.CURRENT_VERSION) < 0)
        assertTrue(AppUpdateChecker.compareVersions("v2.0.2-Alpha-fix", AppUpdateChecker.CURRENT_VERSION) < 0)
        assertTrue(AppUpdateChecker.compareVersions("v2.0.3-Alpha", AppUpdateChecker.CURRENT_VERSION) < 0)
        assertTrue(AppUpdateChecker.compareVersions("v2.0.3-KMP", AppUpdateChecker.CURRENT_VERSION) < 0)
        assertTrue(AppUpdateChecker.compareVersions("v2.0.4-Expressive", AppUpdateChecker.CURRENT_VERSION) < 0)
        assertTrue(AppUpdateChecker.compareVersions("v2.0.5-Alpha", AppUpdateChecker.CURRENT_VERSION) < 0)
        assertTrue(AppUpdateChecker.compareVersions("v2.0.5-Beta", AppUpdateChecker.CURRENT_VERSION) == 0)
        assertTrue(AppUpdateChecker.isNewer(AppUpdateChecker.Release("v2.0.5-KMP", htmlUrl = "https://github.com/release")))
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.6-KMP") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.6-Alpha") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.6-Beta2") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.6-Beta") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.5-EmergencyFix1") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.5-AgentAlpha") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.4-Candidate3") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.4-Beta3") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "v1.8.4-KMP") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.3-KMP") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.4-Alpha-phydemo-fix2") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.4-Beta-SheetFix-Widget") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.4-Beta-SheetFix-Widget-fix2") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.4-Beta2") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.5-KMP") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.5-EmergencyFix2") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.3-Beta-ci") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.3-Alpha-ci") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.8.2-KMP") > 0)
        assertTrue(AppUpdateChecker.compareVersions(AppUpdateChecker.CURRENT_VERSION, "1.7.4-KMP") > 0)
        assertTrue(AppUpdateChecker.compareVersions("1.8.3-alpha-ci", "1.8.3-KMP") > 0)
        assertTrue(AppUpdateChecker.compareVersions("1.8.3-beta-ci", "1.8.3-KMP") > 0)
    }

    private fun release(tag: String, build: Int? = null, runtime: String? = null) =
        AppUpdateChecker.Release(
            tagName = tag,
            htmlUrl = "https://github.com/release",
            winHotpatchBuild = build,
            winHotpatchRuntime = runtime,
        )

    private val windowsPlatform = PlatformInfo(PlatformFamily.MacOS, "Windows", isWindows = true)
    private val macosPlatform = PlatformInfo(PlatformFamily.MacOS, "macOS", isWindows = false)
    private val androidPlatform = PlatformInfo(PlatformFamily.Android, "Android", isWindows = false)
    private val iosPlatform = PlatformInfo(PlatformFamily.IOS, "iOS", isWindows = false)

    @Test
    fun sameVersionOnlyNewerHotpatchBuildOffersUpdateOnWindows() {
        val runtime = "0123456789abcdef".repeat(4)
        assertTrue(AppUpdateChecker.isNewer(release("v2.0.5-Beta", 51, runtime), platform = windowsPlatform))
        assertTrue(AppUpdateChecker.isNewer(release("2.0.5-Beta", 51), current = "v2.0.5-Beta", currentBuild = 50, platform = windowsPlatform))
        assertTrue(AppUpdateChecker.isNewer(release("v9.9.9", 1), current = "v9.9.9", currentBuild = 0, platform = windowsPlatform))
        assertFalse(AppUpdateChecker.isNewer(release("v2.0.5-Beta", 50, runtime), platform = windowsPlatform))
        assertFalse(AppUpdateChecker.isNewer(release("v2.0.5-Beta", 49, runtime), platform = windowsPlatform))
        assertFalse(AppUpdateChecker.isNewer(release("v2.0.5-Beta"), platform = windowsPlatform))
        assertFalse(AppUpdateChecker.isNewer(release("v2.0.5-Beta", 51), current = "v2.0.5-Beta", currentBuild = 51, platform = windowsPlatform))
        assertFalse(AppUpdateChecker.isNewer(release("v2.0.5-Beta", 0), platform = windowsPlatform))
    }

    @Test
    fun sameVersionHotpatchNeverPromptsOrTriggersUpdatesOnNonWindowsPlatforms() {
        val runtime = "0123456789abcdef".repeat(4)
        for (platform in listOf(macosPlatform, androidPlatform, iosPlatform)) {
            val windowsPatch = release("v2.0.5-Beta", 9999, runtime)
            assertFalse(AppUpdateChecker.isNewer(windowsPatch, platform = platform))
            assertFalse(AppUpdateChecker.isNewer(windowsPatch, current = "v2.0.5-Beta", currentBuild = 0, platform = platform))
            assertFalse(AppUpdateChecker.isNewerForPlatform(windowsPatch, platform))
            // A genuinely newer tag still offers an update on every platform.
            assertTrue(AppUpdateChecker.isNewer(release("v2.0.6-KMP", 1, runtime), platform = platform))
        }
    }

    @Test
    fun lowerVersionNeverOffersUpdateEvenWithHigherBuild() {
        val runtime = "0123456789abcdef".repeat(4)
        assertFalse(AppUpdateChecker.isNewer(release("v2.0.4-Expressive", 9999, runtime)))
        assertFalse(AppUpdateChecker.isNewer(release("v2.0.0-KMP", Int.MAX_VALUE, runtime), current = "v2.0.5-Beta", currentBuild = 50))
        assertFalse(AppUpdateChecker.isNewer(release("v2.0.1-KMP", 51), current = "2.0.5-Beta", currentBuild = 50))
    }

    @Test
    fun newerVersionOffersUpdateRegardlessOfHotpatchBuild() {
        assertTrue(AppUpdateChecker.isNewer(release("v2.0.5-KMP")))
        assertTrue(AppUpdateChecker.isNewer(release("v2.0.5-KMP", 1)))
        assertTrue(AppUpdateChecker.isNewer(release("v2.0.6-Beta", 1), current = "v2.0.5-Beta", currentBuild = 50))
    }

    @Test
    fun runtimeBuildProviderStopsSameTagHotpatchPromptAfterActivation() {
        val alreadyApplied = release("v2.0.5-Beta", 51, "0123456789abcdef".repeat(4))
        try {
            AppUpdateChecker.installRuntimeBuildProvider { 51 }
            assertEquals(51, AppUpdateChecker.currentRunningBuild())
            // 已激活 build 51 的热更后，远端同 tag 的 build 51 不应再被当成“有更新”。
            assertFalse(AppUpdateChecker.isNewer(alreadyApplied, platform = windowsPlatform))
            assertFalse(AppUpdateChecker.isNewerForPlatform(alreadyApplied, windowsPlatform))
            // 只有真正大于运行期 build 的下一版热更才提示。
            assertTrue(AppUpdateChecker.isNewer(release("v2.0.5-Beta", 52), platform = windowsPlatform))
        } finally {
            AppUpdateChecker.installRuntimeBuildProvider(null)
        }
        assertEquals(AppUpdateChecker.CURRENT_BUILD, AppUpdateChecker.currentRunningBuild())
        assertTrue(AppUpdateChecker.isNewer(alreadyApplied, platform = windowsPlatform))
    }

    @Test
    fun releaseHotpatchFieldsDefaultToNullAndAreNotSerialized() {
        val plain = AppUpdateChecker.Release("v2.0.5-Beta", htmlUrl = "https://github.com/release")
        assertTrue(plain.winHotpatchBuild == null)
        assertTrue(plain.winHotpatchRuntime == null)
        assertFalse(AppUpdateChecker.isNewer(plain))
    }
}
