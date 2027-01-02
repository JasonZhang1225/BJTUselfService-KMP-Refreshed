package team.bjtuss.bjtuselfservice.kmp.update

import java.io.File
import java.nio.file.Files
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.Certificate
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.BeforeClass

class HotfixVerificationTest {
    private val baseDigest = "a".repeat(64)
    private val payload = "patch-payload-bytes".encodeToByteArray()
    private val payloadDigest = sha256Hex(payload.inputStream())
    private val expected = ExpectedHotfixManifest(
        baseId = "bjtu_50_123_1",
        packageName = "team.bjtuss.bjtuselfservice.kmp",
        versionCode = 50L,
        tag = "v2.0.6",
        fileName = "android-bjtu_50_123_1-3.patch",
        baseSha256 = baseDigest,
        sequence = 3L,
        revoke = false,
    )

    private fun manifestRow(
        baseId: String = expected.baseId,
        packageName: String = expected.packageName,
        versionCode: String = expected.versionCode.toString(),
        tag: String = expected.tag,
        fileName: String = expected.fileName,
        baseSha256: String = expected.baseSha256,
        sequence: String = expected.sequence.toString(),
        length: String = payload.size.toString(),
        digest: String = payloadDigest,
    ): String = listOf(baseId, packageName, versionCode, tag, fileName, baseSha256, sequence, length, digest)
        .joinToString("|")

    private fun sign(row: String, key: PrivateKey = primaryKey): ByteArray {
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(key)
            update(row.toByteArray(Charsets.UTF_8))
            sign()
        }
        return (row + "\n" + Base64.getEncoder().encodeToString(signature)).toByteArray(Charsets.UTF_8)
    }

    @Test
    fun acceptsValidPatchAndPayload() {
        val verified = verifyHotfixManifest(sign(manifestRow()), primaryCert, expected)
        assertEquals(payload.size, verified.length)
        assertEquals(payloadDigest, verified.digest)
        assertFalse(verified.revoke)
        assertContentEquals(payload, verifyHotfixPayload(payload, verified))
    }

    @Test
    fun acceptsValidRevokeManifest() {
        val revokeExpected = expected.copy(fileName = "android-bjtu_50_123_1-4.revoke", sequence = 4L, revoke = true)
        val row = manifestRow(
            fileName = revokeExpected.fileName,
            sequence = "4",
            length = "0",
            digest = "revoke",
        )
        val verified = verifyHotfixManifest(sign(row), primaryCert, revokeExpected)
        assertTrue(verified.revoke)
        assertEquals(0, verified.length)
        assertEquals("revoke", verified.digest)
    }

    @Test
    fun rejectsTamperedSignatureWrongKeyAndMalformedEnvelope() {
        val valid = sign(manifestRow())
        val tampered = valid.copyOf().also { it[0] = if (it[0] == 'b'.code.toByte()) 'c'.code.toByte() else 'b'.code.toByte() }
        assertFailsWith<HotfixVerificationException> { verifyHotfixManifest(tampered, primaryCert, expected) }
        assertFailsWith<HotfixVerificationException> { verifyHotfixManifest(sign(manifestRow(), otherKey), primaryCert, expected) }
        assertFailsWith<HotfixVerificationException> { verifyHotfixManifest(ByteArray(0), primaryCert, expected) }
        assertFailsWith<HotfixVerificationException> {
            verifyHotfixManifest((String(valid, Charsets.UTF_8) + "\n").toByteArray(Charsets.UTF_8), primaryCert, expected)
        }
        assertFailsWith<HotfixVerificationException> {
            verifyHotfixManifest(String(valid, Charsets.UTF_8).replace("\n", "\r\n").toByteArray(Charsets.UTF_8), primaryCert, expected)
        }
        assertFailsWith<HotfixVerificationException> {
            verifyHotfixManifest(byteArrayOf(0xff.toByte(), 0xfe.toByte()), primaryCert, expected)
        }
    }

    @Test
    fun rejectsMismatchOnEveryManifestFieldAndPayloadCheck() {
        val badRows = listOf(
            manifestRow(baseId = "bjtu_50_999_1"),
            manifestRow(packageName = "com.example.other"),
            manifestRow(versionCode = "51"),
            manifestRow(tag = "v2.0.7"),
            manifestRow(fileName = "android-bjtu_50_123_1-4.patch"),
            manifestRow(baseSha256 = "b".repeat(64)),
            manifestRow(sequence = "2"),
            manifestRow(length = "0"),
            manifestRow(length = (MAX_HOTFIX_PATCH_BYTES + 1).toString()),
            manifestRow(length = "not-a-number"),
            manifestRow(digest = "INVALID"),
        )
        for (row in badRows) {
            assertFailsWith<HotfixVerificationException>(row) {
                verifyHotfixManifest(sign(row), primaryCert, expected)
            }
        }

        val revokeExpected = expected.copy(fileName = "android-bjtu_50_123_1-4.revoke", sequence = 4L, revoke = true)
        assertFailsWith<HotfixVerificationException> {
            verifyHotfixManifest(sign(manifestRow(fileName = revokeExpected.fileName, sequence = "4", length = "1", digest = "revoke")), primaryCert, revokeExpected)
        }
        assertFailsWith<HotfixVerificationException> {
            verifyHotfixManifest(sign(manifestRow(fileName = revokeExpected.fileName, sequence = "4", length = "0", digest = payloadDigest)), primaryCert, revokeExpected)
        }

        val verified = verifyHotfixManifest(sign(manifestRow()), primaryCert, expected)
        assertFailsWith<HotfixVerificationException> { verifyHotfixPayload(payload + 0, verified) }
        val altered = payload.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertFailsWith<HotfixVerificationException> { verifyHotfixPayload(altered, verified) }
    }

    @Test
    fun offerGateEnforcesDebugSdkAbiAndVersionOrder() {
        assertTrue(shouldOfferHotfix(false, 36, "arm64-v8a", true, 0))
        assertTrue(shouldOfferHotfix(false, 37, "arm64-v8a", true, 1))
        assertFalse(shouldOfferHotfix(true, 36, "arm64-v8a", true, 0))
        assertFalse(shouldOfferHotfix(false, 35, "arm64-v8a", true, 0))
        assertFalse(shouldOfferHotfix(false, 38, "arm64-v8a", true, 0))
        assertFalse(shouldOfferHotfix(false, 36, "x86_64", true, 0))
        assertFalse(shouldOfferHotfix(false, 36, null, true, 0))
        assertFalse(shouldOfferHotfix(false, 36, "arm64-v8a", false, 0))
        assertFalse(shouldOfferHotfix(false, 36, "arm64-v8a", true, -1))
    }

    @Test
    fun stagedCleanupDeletesOnlyInactiveOrLateFilesInsideFilesDir() = runBlocking {
        val dir = Files.createTempDirectory("hotfix-cleanup-test").toFile()
        val outside = Files.createTempFile("hotfix-outside", ".apk").toFile()
        try {
            val active = File(dir, "hotfix-2.apk").apply { writeText("active") }
            val stale = File(dir, "hotfix-1.apk").apply { writeText("stale") }
            val part = File(dir, "hotfix.part").apply { writeText("part") }
            val keep = File(dir, "other.apk").apply { writeText("keep") }
            assertEquals(0, cleanupStagedHotfixFiles(dir, emptySet()) { true })
            assertTrue(stale.isFile && part.isFile)
            assertEquals(2, cleanupStagedHotfixFiles(dir, setOf(active.absolutePath)) { false })
            assertTrue(active.isFile && keep.isFile)
            assertFalse(stale.isFile)
            assertFalse(part.isFile)

            assertFalse(deleteLateStagedHotfixFile(dir, outside.absolutePath))
            assertTrue(outside.isFile)
            val late = File(dir, "hotfix-3.apk").apply { writeText("late") }
            assertTrue(deleteLateStagedHotfixFile(dir, late.absolutePath))
            assertFalse(late.isFile)
            assertFalse(deleteLateStagedHotfixFile(dir, keep.absolutePath))
            assertTrue(keep.isFile)
        } finally {
            outside.delete()
            dir.deleteRecursively()
        }
    }

    companion object {
        private lateinit var primaryKey: PrivateKey
        private lateinit var primaryCert: Certificate
        private lateinit var otherKey: PrivateKey

        @JvmStatic
        @BeforeClass
        fun generateTestCertificates() {
            val tempDir = Files.createTempDirectory("hotfix-test-keys").toFile()
            try {
                val (k1, c1) = generateKeyPair(File(tempDir, "primary.p12"), "primary")
                val (k2, _) = generateKeyPair(File(tempDir, "other.p12"), "other")
                primaryKey = k1
                primaryCert = c1
                otherKey = k2
            } finally {
                tempDir.deleteRecursively()
            }
        }

        private fun generateKeyPair(storeFile: File, alias: String): Pair<PrivateKey, Certificate> {
            val keytool = File(System.getProperty("java.home"), if (File.separatorChar == '\\') "bin/keytool.exe" else "bin/keytool")
            val password = "test-only-password"
            val exit = ProcessBuilder(
                keytool.absolutePath,
                "-genkeypair",
                "-alias", alias,
                "-storetype", "PKCS12",
                "-keystore", storeFile.absolutePath,
                "-storepass", password,
                "-keypass", password,
                "-keyalg", "RSA",
                "-keysize", "2048",
                "-validity", "1",
                "-dname", "CN=$alias",
            ).redirectErrorStream(true).start().waitFor()
            check(exit == 0) { "keytool failed with exit code $exit" }
            val store = KeyStore.getInstance(storeFile, password.toCharArray())
            return (store.getKey(alias, password.toCharArray()) as PrivateKey) to store.getCertificate(alias)
        }
    }
}
