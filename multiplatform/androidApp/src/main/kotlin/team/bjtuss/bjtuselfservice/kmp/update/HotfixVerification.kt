package team.bjtuss.bjtuselfservice.kmp.update

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.Certificate
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource

internal enum class HotfixStage {
    OFFER,
    FETCH,
    VERIFY,
    PRECHECK,
    STAGE,
    RESERVE,
    SUBMIT,
    WAIT,
}

internal enum class HotfixFailureReason {
    NETWORK,
    VERIFICATION,
    PRECONDITION,
    QUARANTINED,
    CLEANUP_PENDING,
    APPLY_TIMEOUT,
    APPLY_FAILED,
}

internal sealed interface HotfixInstallResult {
    data class Applied(val source: UpdateSource) : HotfixInstallResult

    data class Failed(
        val reason: HotfixFailureReason,
        val reserved: Boolean,
        val stage: HotfixStage,
        val errorType: String? = null,
    ) : HotfixInstallResult
}

internal class HotfixVerificationException(
    code: String,
    cause: Throwable? = null,
) : SecurityException(code, cause)

internal data class ExpectedHotfixManifest(
    val baseId: String,
    val packageName: String,
    val versionCode: Long,
    val tag: String,
    val fileName: String,
    val baseSha256: String,
    val sequence: Long,
    val revoke: Boolean,
)

internal data class VerifiedHotfixManifest(
    val length: Int,
    val digest: String,
    val revoke: Boolean,
)

internal interface HotfixLedger {
    val reserved: Long
    val withdrawn: Boolean
    fun tagFor(patchId: String): String?
    fun notesFor(patchId: String): String?
    fun commitRevoke(sequence: Long): Boolean
    fun commitPatch(sequence: Long, patchId: String, tag: String, notes: String?): Boolean
}

internal interface HotfixGuardAccess {
    val loadedPatchId: String?
    fun ensureClearedAfterWithdrawal(): Boolean
    fun rejects(file: File): Boolean
    fun lastCleanupError(): String?
}

internal const val MAX_HOTFIX_MANIFEST_BYTES = 4096
internal const val MAX_HOTFIX_PATCH_BYTES = 2_097_152
internal const val MAX_HOTFIX_NOTES_LENGTH = 65_536
internal const val HOTFIX_APPLY_TIMEOUT_MILLIS = 90_000L

private val STAGED_HOTFIX_FILE = Regex("""hotfix-[1-9][0-9]{0,17}\.apk""")
private val SHA256_HEX = Regex("""[0-9a-f]{64}""")

internal fun shouldOfferHotfix(
    isDebug: Boolean,
    sdkInt: Int,
    primaryAbi: String?,
    isNewerRelease: Boolean,
    versionOrderVsRunning: Int,
): Boolean = !isDebug &&
    sdkInt in 36..37 &&
    primaryAbi == "arm64-v8a" &&
    isNewerRelease &&
    versionOrderVsRunning >= 0

internal fun verifyHotfixManifest(
    envelope: ByteArray,
    cert: Certificate,
    expected: ExpectedHotfixManifest,
): VerifiedHotfixManifest {
    if (envelope.isEmpty() || envelope.size > MAX_HOTFIX_MANIFEST_BYTES) {
        throw HotfixVerificationException("envelope_size")
    }
    val text = try {
        envelope.decodeToString(throwOnInvalidSequence = true)
    } catch (failure: CharacterCodingException) {
        throw HotfixVerificationException("envelope_utf8", failure)
    }
    if ('\r' in text) throw HotfixVerificationException("envelope_format")
    val rows = text.split('\n')
    if (rows.size != 2 || rows[0].isEmpty() || rows[1].isEmpty()) {
        throw HotfixVerificationException("envelope_format")
    }
    val signatureBytes = try {
        Base64.getDecoder().decode(rows[1])
    } catch (failure: IllegalArgumentException) {
        throw HotfixVerificationException("signature_encoding", failure)
    }
    val signatureValid = try {
        Signature.getInstance("SHA256withRSA").run {
            initVerify(cert)
            update(rows[0].toByteArray(Charsets.UTF_8))
            verify(signatureBytes)
        }
    } catch (failure: GeneralSecurityException) {
        throw HotfixVerificationException("signature_error", failure)
    }
    if (!signatureValid) throw HotfixVerificationException("signature_invalid")

    val fields = rows[0].split('|')
    if (fields.size != 9) throw HotfixVerificationException("field_count")
    if (fields[0] != expected.baseId) throw HotfixVerificationException("field_mismatch:base_id")
    if (fields[1] != expected.packageName) throw HotfixVerificationException("field_mismatch:package")
    if (fields[2] != expected.versionCode.toString()) throw HotfixVerificationException("field_mismatch:version_code")
    if (fields[3] != expected.tag) throw HotfixVerificationException("field_mismatch:tag")
    if (fields[4] != expected.fileName) throw HotfixVerificationException("field_mismatch:file_name")
    if (fields[5] != expected.baseSha256) throw HotfixVerificationException("field_mismatch:base_sha256")
    if (fields[6] != expected.sequence.toString()) throw HotfixVerificationException("field_mismatch:sequence")

    if (expected.revoke) {
        if (fields[7] != "0" || fields[8] != "revoke") {
            throw HotfixVerificationException("field_mismatch:revoke")
        }
        return VerifiedHotfixManifest(length = 0, digest = "revoke", revoke = true)
    }

    val length = fields[7].toIntOrNull() ?: throw HotfixVerificationException("length_format")
    if (length !in 1..MAX_HOTFIX_PATCH_BYTES) throw HotfixVerificationException("length_out_of_range")
    val digest = fields[8]
    if (!SHA256_HEX.matches(digest)) throw HotfixVerificationException("digest_format")
    return VerifiedHotfixManifest(length = length, digest = digest, revoke = false)
}

internal fun verifyHotfixPayload(payload: ByteArray, manifest: VerifiedHotfixManifest): ByteArray {
    if (payload.size != manifest.length) throw HotfixVerificationException("payload_length_mismatch")
    val actual = sha256Hex(payload.inputStream())
    if (actual != manifest.digest) throw HotfixVerificationException("payload_digest_mismatch")
    return payload
}

internal fun sha256Hex(stream: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    stream.use {
        val buffer = ByteArray(65536)
        while (true) {
            val count = it.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

internal fun isStagedHotfixFileName(name: String): Boolean =
    name == "hotfix.part" || STAGED_HOTFIX_FILE.matches(name)

// Shared by all hosts in this process. After registration, activePaths protects the APK
// while Tinker works outside the lock. The service check also covers a previous process.
private val stagingMutex = Mutex()

internal suspend fun cleanupStagedHotfixFiles(
    filesDir: File,
    activePaths: Set<String>,
    patchServiceRunning: () -> Boolean,
): Int = stagingMutex.withLock {
    cleanupStagedHotfixFilesLocked(filesDir, activePaths, patchServiceRunning())
}

private fun cleanupStagedHotfixFilesLocked(
    filesDir: File,
    activePaths: Set<String>,
    patchServiceRunning: Boolean,
): Int {
    if (patchServiceRunning || !filesDir.isDirectory) return 0
    val children = filesDir.listFiles() ?: return 0
    val activeCanonical = activePaths.mapNotNullTo(mutableSetOf()) {
        runCatching { File(it).canonicalPath }.getOrNull()
    }
    var deleted = 0
    for (child in children) {
        if (!isStagedHotfixFileName(child.name)) continue
        val path = child.toPath()
        if (Files.isSymbolicLink(path) || !child.isFile) continue
        val canonical = runCatching { child.canonicalPath }.getOrNull() ?: continue
        if (canonical in activeCanonical) continue
        if (child.delete()) deleted += 1
    }
    return deleted
}

internal fun deleteLateStagedHotfixFile(filesDir: File, rawPath: String): Boolean {
    val candidate = File(rawPath)
    if (!isStagedHotfixFileName(candidate.name)) return false
    val path = candidate.toPath()
    if (Files.isSymbolicLink(path) || !candidate.isFile) return false
    val root = runCatching { filesDir.canonicalFile }.getOrNull() ?: return false
    val parent = runCatching { candidate.canonicalFile.parentFile }.getOrNull() ?: return false
    if (parent != root) return false
    return candidate.delete()
}

internal suspend fun executeHotfixInstall(
    fix: HotfixOffer,
    offer: (AppUpdateChecker.Release) -> HotfixOffer?,
    isTestSource: (AppUpdateChecker.Release) -> Boolean,
    lookup: suspend (UpdateSource, String) -> AppUpdateChecker.Release?,
    verifyAndRead: (HotfixOffer) -> ByteArray?,
    ledger: HotfixLedger,
    guard: HotfixGuardAccess,
    filesDir: File,
    patchServiceRunning: () -> Boolean,
    patchIdOf: (File) -> String?,
    activeResults: ConcurrentHashMap<String, CompletableDeferred<Boolean>>,
    submitPatch: (String) -> Boolean,
    onRunningPatchChanged: () -> Unit,
    progress: (UpdateSource) -> Unit,
    onFailure: (HotfixInstallResult.Failed) -> Unit = {},
    timeoutMillis: Long = HOTFIX_APPLY_TIMEOUT_MILLIS,
): HotfixInstallResult {
    var stage = HotfixStage.OFFER
    var reservedCommitted = false
    fun fail(reason: HotfixFailureReason, errorType: String? = null): HotfixInstallResult.Failed {
        return HotfixInstallResult.Failed(reason, reservedCommitted, stage, errorType).also(onFailure)
    }

    progress(fix.release.source)
    return try {
        if (offer(fix.release) != fix) {
            return fail(HotfixFailureReason.PRECONDITION, "offer_changed")
        }
        stage = HotfixStage.FETCH
        val first = fix.release.source
        val (source, patch) = try {
            first to verifyAndRead(fix)
        } catch (failure: java.io.IOException) {
            // Switch only on transport errors, never on an invalid signature or incompatible APK.
            if (isTestSource(fix.release)) throw failure
            currentCoroutineContext().ensureActive()
            val other = if (first == UpdateSource.GITHUB) UpdateSource.GITEE else UpdateSource.GITHUB
            progress(other)
            val release = lookup(other, fix.release.tagName)
                ?: return fail(HotfixFailureReason.NETWORK, "alternate_release_missing")
            val alternate = offer(release)
                ?: throw HotfixVerificationException("alternate_offer_mismatch")
            if (release.tagName != fix.release.tagName || release.source != other ||
                alternate.sequence != fix.sequence || alternate.revoke != fix.revoke
            ) {
                throw HotfixVerificationException("alternate_offer_mismatch")
            }
            stage = HotfixStage.VERIFY
            other to verifyAndRead(alternate)
        }
        val staged = File(filesDir, "hotfix-${fix.sequence}.apk")
        val path = staged.absolutePath
        val result = CompletableDeferred<Boolean>()
        stagingMutex.withLock {
            currentCoroutineContext().ensureActive()
            stage = HotfixStage.PRECHECK
            if (offer(fix.release) != fix) {
                return fail(HotfixFailureReason.PRECONDITION, "offer_changed")
            }
            if (fix.revoke) {
                stage = HotfixStage.RESERVE
                if (!ledger.commitRevoke(fix.sequence)) {
                    return fail(HotfixFailureReason.APPLY_FAILED, "ledger_commit_failed")
                }
                reservedCommitted = true
                onRunningPatchChanged()
                return HotfixInstallResult.Applied(source)
            }
            if (patch == null) {
                return fail(HotfixFailureReason.VERIFICATION, "missing_payload")
            }
            if (ledger.withdrawn && !guard.ensureClearedAfterWithdrawal()) {
                return fail(HotfixFailureReason.CLEANUP_PENDING, guard.lastCleanupError() ?: "withdrawal_not_cleared")
            }

            stage = HotfixStage.STAGE
            cleanupStagedHotfixFilesLocked(filesDir, activeResults.keys, patchServiceRunning())
            val part = File(filesDir, "hotfix.part")
            try {
                part.outputStream().use {
                    it.write(patch)
                    it.fd.sync()
                }
                if (guard.rejects(part)) {
                    return fail(HotfixFailureReason.QUARANTINED, "startup_guard_blocked")
                }
                Files.move(part.toPath(), staged.toPath(), ATOMIC_MOVE)
            } finally {
                part.delete()
            }

            try {
                currentCoroutineContext().ensureActive()
                stage = HotfixStage.RESERVE
                // Reserve before crossing the process boundary. A lost callback must not allow replay.
                // Tinker's file ID is only a lookup key. verifyAndRead already checked
                // the signed tag, base APK, sequence and SHA-256 of this payload.
                val id = patchIdOf(staged)
                if (id.isNullOrBlank() || id == guard.loadedPatchId) {
                    return fail(HotfixFailureReason.PRECONDITION, "invalid_or_active_patch_id")
                }
                val notes = fix.release.body?.takeIf { it.length <= MAX_HOTFIX_NOTES_LENGTH }
                if (!ledger.commitPatch(fix.sequence, id, fix.release.tagName, notes)) {
                    return fail(HotfixFailureReason.APPLY_FAILED, "ledger_commit_failed")
                }
                reservedCommitted = true
                activeResults[path] = result
            } finally {
                if (!reservedCommitted) staged.delete()
            }
        }

        var submitted = false
        try {
            onRunningPatchChanged()
            stage = HotfixStage.SUBMIT
            submitted = submitPatch(path)
            if (!submitted) {
                return fail(HotfixFailureReason.APPLY_FAILED, "patch_submit_rejected")
            }
            stage = HotfixStage.WAIT
            when (withTimeoutOrNull(timeoutMillis) { result.await() }) {
                true -> HotfixInstallResult.Applied(source)
                false -> fail(HotfixFailureReason.APPLY_FAILED, "patch_apply_failed")
                null -> fail(HotfixFailureReason.APPLY_TIMEOUT, "patch_apply_timeout")
            }
        } finally {
            activeResults.remove(path)
            // Keep the staged file only when submission happened and the patch service
            // has not yet replied; HotfixResultService or startup cleanup removes it later.
            if (!submitted || result.isCompleted) staged.delete()
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: HotfixVerificationException) {
        fail(HotfixFailureReason.VERIFICATION, failure.message ?: failure.javaClass.simpleName)
    } catch (failure: GeneralSecurityException) {
        fail(HotfixFailureReason.VERIFICATION, failure.javaClass.simpleName)
    } catch (failure: java.io.IOException) {
        fail(HotfixFailureReason.NETWORK, failure.javaClass.simpleName)
    } catch (failure: Exception) {
        val reason = if (reservedCommitted) HotfixFailureReason.APPLY_FAILED else HotfixFailureReason.PRECONDITION
        fail(reason, failure.javaClass.simpleName)
    }
}
