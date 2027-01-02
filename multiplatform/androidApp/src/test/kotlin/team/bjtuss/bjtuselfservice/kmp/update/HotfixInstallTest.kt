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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
        val onPartWritten: (File) -> Unit = {},
    ) : HotfixGuardAccess {
        var clearCalls = 0
        override fun ensureClearedAfterWithdrawal(): Boolean {
            clearCalls += 1
            return cleared
        }
        override fun rejects(file: File): Boolean {
            onPartWritten(file)
            return quarantined
        }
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
        patchIdOf: (File) -> String = { "a".repeat(32) },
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
        patchIdOf = patchIdOf,
        activeResults = activeResults,
        submitPatch = submitPatch,
        onRunningPatchChanged = {},
        progress = {},
        timeoutMillis = timeoutMillis,
    )

    @Test
    fun cleanupWaitsForRegistrationButNotForTinkerResult() = runBlocking {
        val dir = Files.createTempDirectory("hotfix-concurrent-cleanup").toFile()
        val active = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
        val cleanups = mutableListOf<Deferred<Int>>()
        val submitted = CompletableDeferred<String>()
        fun requestCleanup(file: File) {
            assertTrue(file.isFile)
            // Run immediately up to the first suspension, without relying on scheduler timing.
            val cleanup = async(start = CoroutineStart.UNDISPATCHED) {
                cleanupStagedHotfixFiles(dir, active.keys) { false }
            }
            cleanups += cleanup
            assertFalse(cleanup.isCompleted, "Cleanup ran before registration at ${file.name}")
        }
        try {
            val install = async {
                runInstall(
                    fix = offerFor(UpdateSource.GITHUB),
                    filesDir = dir,
                    guard = FakeGuard(onPartWritten = ::requestCleanup),
                    patchIdOf = {
                        requestCleanup(it)
                        "a".repeat(32)
                    },
                    activeResults = active,
                    submitPatch = { path -> submitted.complete(path) },
                    timeoutMillis = 10_000,
                )
            }
            withTimeout(5_000) {
                val path = submitted.await()
                assertEquals(2, cleanups.size)
                cleanups.forEach { assertEquals(0, it.await()) }
                assertFalse(install.isCompleted)
                assertEquals("ok", File(path).readText())
                active.getValue(path).complete(true)
                assertIs<HotfixInstallResult.Applied>(install.await())
                assertTrue(active.isEmpty())
                assertFalse(File(path).exists())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun failureAfterRenameReleasesLockAndAllowsRetry() = runBlocking {
        val dir = Files.createTempDirectory("hotfix-staging-failure").toFile()
        val ledger = FakeLedger()
        val active = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
        val fix = offerFor(UpdateSource.GITHUB)
        try {
            val failure = runInstall(
                fix = fix,
                ledger = ledger,
                filesDir = dir,
                activeResults = active,
                patchIdOf = { error("Cannot read staged patch ID") },
            )
            assertFalse(assertIs<HotfixInstallResult.Failed>(failure).reserved)
            assertEquals(0L, ledger.reserved)
            assertTrue(active.isEmpty())
            assertTrue(dir.listFiles()!!.isEmpty())
            withTimeout(5_000) {
                val retry = runInstall(fix = fix, ledger = ledger, filesDir = dir, activeResults = active)
                assertIs<HotfixInstallResult.Applied>(retry)
                assertEquals(fix.sequence, ledger.reserved)
                assertTrue(active.isEmpty())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun withdrawalKeepsOriginalTagThroughVerificationAndSourceSwitch() = runBlocking {
        val dir = Files.createTempDirectory("hotfix-tagged-revoke").toFile()
        try {
            val ledger = FakeLedger(reserved = 2)
            val original = offerFor(UpdateSource.GITHUB, revoke = true)
            val latest = release(UpdateSource.GITHUB, tag = "v2.0.7").copy(androidWithdrawal = original.release)
            val selected = selectHotfixOffer(latest, original.release.tagName) {
                assertEquals(original.release, it)
                original
            }
            val verified = mutableListOf<HotfixOffer>()
            val result = runInstall(
                fix = assertIs<HotfixOffer>(selected),
                ledger = ledger,
                filesDir = dir,
                lookup = { source, tag ->
                    assertEquals(original.release.tagName, tag)
                    release(source, tag)
                },
                verifyAndRead = {
                    verified += it
                    if (it.release.source == UpdateSource.GITHUB) throw IOException("offline")
                    null
                },
            )
            assertEquals(HotfixInstallResult.Applied(UpdateSource.GITEE), result)
            assertEquals(listOf(original, offerFor(UpdateSource.GITEE, revoke = true)), verified)
            assertTrue(ledger.withdrawn)
            assertEquals(3L, ledger.reserved)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun staleOrNonWithdrawalCandidateCannotReplaceLatestOffer() {
        val original = offerFor(UpdateSource.GITHUB)
        val latest = release(UpdateSource.GITHUB, tag = "v2.0.7").copy(androidWithdrawal = original.release)
        val next = HotfixOffer(latest, "https://example.test/4", 4, false)
        assertEquals(next, selectHotfixOffer(latest, original.release.tagName) {
            if (it == latest) next else original
        })
        assertEquals(next, selectHotfixOffer(latest, null) {
            assertEquals(latest, it)
            next
        })
    }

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
