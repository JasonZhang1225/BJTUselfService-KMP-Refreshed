package team.bjtuss.bjtuselfservice.windows.update

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource

class WindowsHotpatchSelectionTest {
    private val tag = "v2.0.8-KMP"
    private val base = "https://github.com/${AppUpdateChecker.REPO}/releases/download/$tag"
    private val runtime = "a".repeat(64)

    private fun release(
        assets: List<AppUpdateChecker.ReleaseAsset> = listOf(
            AppUpdateChecker.ReleaseAsset("app.msi", "$base/app.msi"),
            AppUpdateChecker.ReleaseAsset(
                "BJTUselfServiceKMP-2.0.8-KMP-build52-win-patch.zip",
                "$base/BJTUselfServiceKMP-2.0.8-KMP-build52-win-patch.zip",
            ),
        ),
        hintRuntime: String? = runtime,
    ) = AppUpdateChecker.Release(
        tagName = tag,
        htmlUrl = "https://github.com/${AppUpdateChecker.REPO}/releases/tag/$tag",
        source = UpdateSource.GITHUB,
        assets = assets,
        winHotpatchBuild = 52,
        winHotpatchRuntime = hintRuntime,
    )

    @Test
    fun runtimeMismatchAndMissingSupportSkipPatchBeforeAnyDownload() {
        assertFalse(shouldAttemptWindowsHotpatch(release(), false, runtime))
        assertFalse(shouldAttemptWindowsHotpatch(release(), true, null))
        assertFalse(shouldAttemptWindowsHotpatch(release(), true, ""))
        assertFalse(shouldAttemptWindowsHotpatch(release(hintRuntime = "b".repeat(64)), true, runtime))
    }

    @Test
    fun matchingOrAbsentHintAllowsPatchAttempt() {
        assertTrue(shouldAttemptWindowsHotpatch(release(), true, runtime))
        assertTrue(shouldAttemptWindowsHotpatch(release(hintRuntime = null), true, runtime))
    }

    @Test
    fun missingMisnamedOrUnstablePatchAssetSkipsPatchPath() {
        assertFalse(shouldAttemptWindowsHotpatch(release(assets = emptyList()), true, runtime))
        assertFalse(
            shouldAttemptWindowsHotpatch(
                release(
                    assets = listOf(
                        AppUpdateChecker.ReleaseAsset(
                            "BJTUselfServiceKMP-2.0.8-KMP-build52-win-patch.ZIP",
                            "$base/BJTUselfServiceKMP-2.0.8-KMP-build52-win-patch.ZIP",
                        ),
                    ),
                ),
                true,
                runtime,
            ),
        )
        assertFalse(
            shouldAttemptWindowsHotpatch(
                release(
                    assets = listOf(
                        AppUpdateChecker.ReleaseAsset(
                            "notes-win-patch.zip",
                            "https://example.com/notes-win-patch.zip",
                        ),
                    ),
                ),
                true,
                runtime,
            ),
        )
    }
}
