package team.bjtuss.bjtuselfservice.kmp.update

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal enum class ApkVerification { Verified, Unavailable, Invalid }

internal suspend fun verifyCachedApk(
    apk: File,
    inMemoryDigest: String?,
    refreshDigest: suspend () -> String?,
    acceptsPackage: (File) -> Boolean,
): ApkVerification = withContext(Dispatchers.IO) {
    val expected = try {
        inMemoryDigest ?: refreshDigest()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
    if (expected == null || !expected.matches(Regex("sha256:[0-9a-fA-F]{64}"))) {
        return@withContext ApkVerification.Unavailable
    }
    try {
        val hash = MessageDigest.getInstance("SHA-256")
        apk.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                hash.update(buffer, 0, count)
            }
        }
        val actual = hash.digest().joinToString("") { "%02x".format(it) }
        if (actual.equals(expected.substringAfter(':'), ignoreCase = true) && acceptsPackage(apk)) {
            ApkVerification.Verified
        } else ApkVerification.Invalid
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        ApkVerification.Invalid
    }
}
