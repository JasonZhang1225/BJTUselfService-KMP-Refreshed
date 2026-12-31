package team.bjtuss.bjtuselfservice.kmp.update

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CachedApkVerificationTest {
    @get:Rule val temporary = TemporaryFolder()
    private val digest = "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    private fun apk(): File = temporary.newFile("缓存 文件.apk").apply { writeText("abc") }

    @Test fun freshDownloadRechecksBytesWithoutNetwork() = runBlocking {
        val file = apk()
        assertEquals(ApkVerification.Verified, verifyCachedApk(file, digest, { error("offline") }) { true })
        file.writeText("abd")
        assertEquals(ApkVerification.Invalid, verifyCachedApk(file, digest, { digest }) { true })
    }

    @Test fun legacyDownloadsRequirePublishedDigestAndPackageCheck() = runBlocking {
        val file = apk()
        assertEquals(ApkVerification.Verified, verifyCachedApk(file, null, { digest }) { true })
        assertEquals(ApkVerification.Invalid, verifyCachedApk(file, null, { digest }) { false })
        file.writeText("abd")
        assertEquals(ApkVerification.Invalid, verifyCachedApk(file, null, { digest }) { true })
    }

    @Test fun lookupFailurePreservesCacheWithoutApprovingIt() = runBlocking {
        val file = apk()
        for (value in listOf(null, "sha256:bad")) {
            assertEquals(ApkVerification.Unavailable, verifyCachedApk(file, null, { value }) { true })
        }
        assertEquals(ApkVerification.Unavailable, verifyCachedApk(file, null, { throw IOException() }) { true })
        assertTrue(file.isFile)
    }

    @Test fun cancellationPropagates() {
        val file = apk()
        assertThrows(CancellationException::class.java) {
            runBlocking { verifyCachedApk(file, null, { throw CancellationException() }) { true } }
        }
    }
}
