package team.bjtuss.bjtuselfservice.windows

import kotlinx.coroutines.runBlocking
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.security.CredentialVaultException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WindowsDpapiCredentialVaultTest {

    @Test
    fun temporaryByteArraysAreWipedOnSuccessAndFailure() {
        val bytes = byteArrayOf(1, 2, 3)
        assertEquals(6, bytes.useSecretBytes { it.sum() })
        assertTrue(bytes.all { it == 0.toByte() })
        bytes.fill(1)
        assertFailsWith<IllegalStateException> { bytes.useSecretBytes { error("invalid payload") } }
        assertTrue(bytes.all { it == 0.toByte() })
    }

    @Test
    fun dpapiRoundTripsWithoutChangingCallerOwnedBuffers() {
        val data = "synthetic data".encodeToByteArray()
        val entropy = "test-only".encodeToByteArray()
        val encrypted = Dpapi.cryptProtect(data, entropy)
        Dpapi.cryptUnprotect(encrypted, entropy).useSecretBytes {
            assertTrue(it.contentEquals(data))
        }
        assertEquals("synthetic data", data.decodeToString())
        assertEquals("test-only", entropy.decodeToString())
    }

    @Test
    fun `dpapi save load round trip`() = runBlocking<Unit> {
        val vault = WindowsDpapiCredentialVault(
            service = "test.service.${System.nanoTime()}",
            account = "roundtrip",
        )
        val credentials = Credentials("21370000", "test-password-123")
        vault.save(credentials)
        assertEquals(credentials, vault.load())
        vault.clear()
        assertNull(vault.load())
    }

    @Test
    fun `dpapi clear removes payload`() = runBlocking<Unit> {
        val vault = WindowsDpapiCredentialVault(
            service = "test.service.${System.nanoTime()}",
            account = "clear",
        )
        vault.save(Credentials("21370001", "pw"))
        vault.clear()
        assertNull(vault.load())
    }

    @Test
    fun `dpapi protects against ciphertext tampering`() = runBlocking<Unit> {
        val service = "test.service.${System.nanoTime()}"
        val vault = WindowsDpapiCredentialVault(
            service = service,
            account = "tamper",
        )
        try {
            vault.save(Credentials("21370002", "pw"))
            // DPAPI 完整性校验：篡改 base64 后解密必须失败（抛异常而非返回错误数据）
            assertFailsWith<CredentialVaultException> {
                val node = java.util.prefs.Preferences.userRoot()
                    .node("/team/bjtuss/bjtuselfservice/kmp/credentials")
                    .node("$service/tamper")
                val payload = node.get("credential_payload", "")
                if (payload.isNotEmpty()) {
                    // 把第一个非 'A' 字符替换为 'A'，确保密文确实被改动
                    val index = payload.indexOfFirst { it != 'A' }
                    val tampered = if (index >= 0) {
                        payload.substring(0, index) + "A" + payload.substring(index + 1)
                    } else {
                        "B" + payload.substring(1)
                    }
                    node.put("credential_payload", tampered)
                    node.flush()
                }
                vault.load()
            }
        } finally {
            vault.clear()
        }
    }

    @Test
    fun `dpapi flowerAi isolated test service save load clear round trip`() = runBlocking<Unit> {
        val isolatedService = "test.flowerai.${System.nanoTime()}"
        val vault = WindowsDpapiCredentialVault(
            service = isolatedService,
            account = "primary",
        )
        try {
            val testCreds = Credentials("flower-ai|https://api.deepseek.com", "sk-windows-dpapi-test-key")
            vault.save(testCreds)
            assertEquals(testCreds, vault.load())
            vault.clear()
            assertNull(vault.load())
        } finally {
            runCatching { vault.clear() }
        }
    }

    @Test
    fun `windows account security store wires flowerAiVault without touching production slot`() {
        val store = createWindowsAccountSecurityStore()
        val flowerVault = store.flowerAiVault
        assertTrue(
            flowerVault is WindowsDpapiCredentialVault,
            "Windows AccountSecurityStore must wire WindowsDpapiCredentialVault for flowerAiVault",
        )
        val serviceField = WindowsDpapiCredentialVault::class.java.getDeclaredField("service").apply {
            isAccessible = true
        }
        val accountField = WindowsDpapiCredentialVault::class.java.getDeclaredField("account").apply {
            isAccessible = true
        }
        assertEquals("team.bjtuss.bjtuselfservice.kmp.flowerai", serviceField.get(flowerVault))
        assertEquals("primary", accountField.get(flowerVault))
    }
}
