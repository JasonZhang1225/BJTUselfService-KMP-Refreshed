package team.bjtuss.bjtuselfservice.kmp.update

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource

class HotfixInstallTest {
    private class FakeLedger(
        override var reserved: Long = 0,
        override var withdrawn: Boolean = false,
    ) : HotfixLedger {
        val tags = mutableMapOf<String, String>()
        val notes = mutableMapOf<String, String?>()
        override fun tagFor(patchId: String): String? = tags[patchId]
        override fun notesFor(patchId: String): String? = notes[patchId]
        override fun commitRevoke(sequence: Long): Boolean {
            reserved = sequence
            withdrawn = true
            return true
        }
        override fun commitPatch(sequence: Long, patchId: String, tag: String, notes: String?): Boolean {
            reserved = sequence
            withdrawn = false
            tags[patchId] = tag
            this.notes[patchId] = notes
            return true
        }
    }

    private class FakeGuard(
        override val loadedPatchId: String? = null,
        var cleared: Boolean = true,
        var quarantined: Boolean = false,
        var cleanupError: String? = null,
    ) : HotfixGuardAccess {
        var clearCalls = 0
        override fun ensureClearedAfterWithdrawal(): Boolean {
            clearCalls += 1
            return cleared
        }
        override fun rejects(file: File): Boolean = quarantined
        override fun lastCleanupError(): String? = cleanupError
    }

    private fun release(source: UpdateSource, tag: String = "v2.0.6", body: String? = "notes") =
        AppUpdateChecker.Release(tagName = tag, htmlUrl = "", body = body, source = source)

    private fun offerFor(source: UpdateSource, sequence: Long = 3, revoke: Boolean = false) =
        HotfixOffer(release(source), "https://example.test/$sequence", sequence, revoke)

    private suspend fun runInstall(
        fix: HotfixOffer,
        ledger: FakeLedger = FakeLedger(),
        guard: FakeGuard = FakeGuard(),
        filesDir: File,
        isTestSource: Boolean = false,
        lookup: suspend (UpdateSource, String) -> AppUpdateChecker.Release? = { src, tag -> release(src, tag) },
        offerFn: (AppUpdateChecker.Release) -> HotfixOffer? = { rel -> offerFor(rel.source, fix.sequence, fix.revoke) },
        verifyAndRead: (HotfixOffer) -> ByteArray? = { "ok".encodeToByteArray() },
        activeResults: ConcurrentHashMap<String, CompletableDeferred<Boolean>> = ConcurrentHashMap(),
        submitPatch: (String) -> Boolean = { path -> activeResults[path]?.complete(true); true },
        timeoutMillis: Long = 500L,
    ): HotfixInstallResult = executeHotfixInstall(
        fix = fix,
        offer = offerFn,
        isTestSource = { isTestSource },
        lookup = lookup,
        verifyAndRead = verifyAndRead,
        ledger = ledger,
        guard = guard,
        filesDir = filesDir,
        patchServiceRunning = { false },
        patchIdOf = { "a".repeat(32) },
        activeResults = activeResults,
        submitPatch = submitPatch,
        onRunningPatchChanged = {},
        progress = {},
        timeoutMillis = timeoutMillis,
    )

    @Test
    fun fallsBackToGiteeOnIoErrorAndReverifiesAlternate() = runBlocking {
        val dir = Files.createTempDirectory("hotfix-install-fallback").toFile()
        try {
            val ledger = FakeLedger()
            val visited = mutableListOf<UpdateSource>()
            val ok = runInstall(
                fix = offerFor(UpdateSource.GITHUB, sequence = 3),
                ledger = ledger,
                filesDir = dir,
                verifyAndRead = { candidate ->
                    visited += candidate.release.source
                    if (candidate.release.source == UpdateSource.GITHUB) throw IOException("timeout")
                    "verified-from-gitee".encodeToByteArray()
                },
            )
            assertEquals(HotfixInstallResult.Applied(UpdateSource.GITEE), ok)
            assertEquals(listOf(UpdateSource.GITHUB, UpdateSource.GITEE), visited)
            assertEquals(3L, ledger.reserved)

            val badGiteeLedger = FakeLedger()
            val badGitee = runInstall(
                fix = offerFor(UpdateSource.GITHUB, sequence = 4),
                ledger = badGiteeLedger,
                filesDir = dir,
                verifyAndRead = { candidate ->
                    if (candidate.release.source == UpdateSource.GITHUB) throw IOException("timeout")
                    throw HotfixVerificationException("signature_invalid")
                },
            )
            val failed = assertIs<HotfixInstallResult.Failed>(badGitee)
            assertEquals(HotfixFailureReason.VERIFICATION, failed.reason)
            assertFalse(failed.reserved)
            assertEquals(0L, badGiteeLedger.reserved)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun verificationFailureOnPrimaryDoesNotFallback() = runBlocking {
        val dir = Files.createTempDirectory("hotfix-install-verify").toFile()
        try {
            var lookupCalled = false
            val ledger = FakeLedger()
            val result = runInstall(
                fix = offerFor(UpdateSource.GITHUB, sequence = 2),
                ledger = ledger,
                filesDir = dir,
                lookup = { src, tag -> lookupCalled = true; release(src, tag) },
                verifyAndRead = { throw HotfixVerificationException("signature_invalid") },
            )
            val failed = assertIs<HotfixInstallResult.Failed>(result)
            assertEquals(HotfixFailureReason.VERIFICATION, failed.reason)
            assertFalse(lookupCalled)
            assertFalse(failed.reserved)
            assertEquals(0L, ledger.reserved)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun revokeAndPostWithdrawalCleanupStateTransitions() = runBlocking {
        val dir = Files.createTempDirectory("hotfix-install-withdraw").toFile()
        try {
            val ledger = FakeLedger()
            val revoked = runInstall(
                fix = offerFor(UpdateSource.GITHUB, sequence = 5, revoke = true),
                ledger = ledger,
                filesDir = dir,
                verifyAndRead = { null },
            )
            assertEquals(HotfixInstallResult.Applied(UpdateSource.GITHUB), revoked)
            assertEquals(5L, ledger.reserved)
            assertTrue(ledger.withdrawn)

            val blockedGuard = FakeGuard(cleared = false, cleanupError = "SecurityException")
            val blocked = runInstall(
                fix = offerFor(UpdateSource.GITHUB, sequence = 6),
                ledger = ledger,
                guard = blockedGuard,
                filesDir = dir,
            )
            val blockedFail = assertIs<HotfixInstallResult.Failed>(blocked)
            assertEquals(HotfixFailureReason.CLEANUP_PENDING, blockedFail.reason)
            assertFalse(blockedFail.reserved)
            assertEquals(1, blockedGuard.clearCalls)
            assertEquals(5L, ledger.reserved)

            val recoveredGuard = FakeGuard(cleared = true)
            val recovered = runInstall(
                fix = offerFor(UpdateSource.GITHUB, sequence = 6),
                ledger = ledger,
                guard = recoveredGuard,
                filesDir = dir,
            )
            assertEquals(HotfixInstallResult.Applied(UpdateSource.GITHUB), recovered)
            assertEquals(6L, ledger.reserved)
            assertFalse(ledger.withdrawn)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun quarantinedAndPostReserveFailuresReportDistinctReasonsAndCleanup() = runBlocking {
        val dir = Files.createTempDirectory("hotfix-install-errors").toFile()
        try {
            val qLedger = FakeLedger()
            val quarantined = runInstall(
                fix = offerFor(UpdateSource.GITHUB, sequence = 7),
                ledger = qLedger,
                guard = FakeGuard(quarantined = true),
                filesDir = dir,
            )
            val qFail = assertIs<HotfixInstallResult.Failed>(quarantined)
            assertEquals(HotfixFailureReason.QUARANTINED, qFail.reason)
            assertFalse(qFail.reserved)
            assertEquals(0L, qLedger.reserved)
            assertFalse(File(dir, "hotfix-7.apk").exists())

            val submitLedger = FakeLedger()
            val submitResult = runInstall(
                fix = offerFor(UpdateSource.GITHUB, sequence = 8),
                ledger = submitLedger,
                filesDir = dir,
                submitPatch = { false },
            )
            val sFail = assertIs<HotfixInstallResult.Failed>(submitResult)
            assertEquals(HotfixFailureReason.APPLY_FAILED, sFail.reason)
            assertTrue(sFail.reserved)
            assertEquals(8L, submitLedger.reserved)
            assertFalse(File(dir, "hotfix-8.apk").exists())

            val timeoutLedger = FakeLedger()
            val timeoutResult = runInstall(
                fix = offerFor(UpdateSource.GITHUB, sequence = 9),
                ledger = timeoutLedger,
                filesDir = dir,
                submitPatch = { true },
                timeoutMillis = 50L,
            )
            val tFail = assertIs<HotfixInstallResult.Failed>(timeoutResult)
            assertEquals(HotfixFailureReason.APPLY_TIMEOUT, tFail.reason)
            assertTrue(tFail.reserved)
            assertEquals(9L, timeoutLedger.reserved)
            // Retained while patch service may still read it; late callback cleans it up.
            val staged = File(dir, "hotfix-9.apk")
            assertTrue(staged.isFile)
            assertTrue(deleteLateStagedHotfixFile(dir, staged.absolutePath))
            assertFalse(staged.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
