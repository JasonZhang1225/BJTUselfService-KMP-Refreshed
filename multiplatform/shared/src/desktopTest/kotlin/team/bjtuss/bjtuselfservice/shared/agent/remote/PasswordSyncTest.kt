package team.bjtuss.bjtuselfservice.shared.agent.remote

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import javax.swing.SwingUtilities
import kotlinx.coroutines.Dispatchers
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.feature.settings.PasswordSyncControls
import com.google.zxing.RGBLuminanceSource
import io.ktor.http.HttpMethod
import java.util.concurrent.TimeUnit
import kotlin.test.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.feature.settings.passwordQrMatrix
import team.bjtuss.bjtuselfservice.shared.feature.settings.readPasswordQr

private class FakeAccounts : PasswordAccounts {
    override var owner = "fixture-account"
    val logins = mutableMapOf<PasswordSite, Credentials>()
    override suspend fun read() = logins.toMap()
    override suspend fun restore(site: PasswordSite, expected: Credentials?, next: Credentials) {
        check(logins[site] == expected)
        logins[site] = next
    }
}

private class SiteBridge : AutoCloseable {
    private val node = ProcessBuilder("node", "--no-warnings", System.getProperty("passwordSyncBridge")).start()
    private val input = node.inputStream.bufferedReader()
    private val output = node.outputStream.bufferedWriter()
    var writes = 0
    val wire = StringBuilder()
    var mutate: (JsonObject) -> JsonObject = { it }
    fun request(method: HttpMethod, binding: RemoteManualBinding, body: JsonObject): RemoteCall<JsonObject> {
        if (method == HttpMethod.Put) writes++
        val line = buildJsonObject {
            put("method", method.value)
            put("binding", binding.accountBindingId)
            put("body", body)
        }.toString()
        wire.append(line)
        output.write(line)
        output.newLine()
        output.flush()
        val reply = Json.parseToJsonElement(checkNotNull(input.readLine())).jsonObject
        wire.append(reply)
        val value = reply.getValue("body").jsonObject
        return if (reply.getValue("status").jsonPrimitive.int == 200) RemoteCall.Ok(mutate(value))
        else RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, value["error"]?.jsonObject?.get("code")?.jsonPrimitive?.content)
    }
    override fun close() {
        output.close()
        if (!node.waitFor(5, TimeUnit.SECONDS)) node.destroyForcibly()
        input.close()
    }
}

private class Device(val bridge: SiteBridge, first: Boolean) {
    val accounts = FakeAccounts()
    var stored: String? = null
    val config = RemoteAgentConfig(enabled = true, siteUrl = "https://fixture.invalid", deviceId = "fixture",
        accountScope = accounts.owner, consentAtEpochSeconds = 1,
        accountBindingId = if (first) "bind_exampleAccount01" else "bind_secondDevice01")
    fun restart() = PasswordSync({ config }, { accounts.owner }, { stored }, { stored = it }, bridge::request, { 100 })
    val sync = restart()
    suspend fun act(action: VaultAction, value: String = "") = sync.run(accounts, action, value)
}

private fun scanned(value: String): String {
    val rows = passwordQrMatrix(value)
    val width = (rows.size + 8) * 5
    val pixels = IntArray(width * width) { index ->
        if (rows.getOrNull(index / width / 5 - 4)?.getOrNull(index % width / 5 - 4) == '1') 0 else 0xffffff
    }
    return assertNotNull(readPasswordQr(RGBLuminanceSource(width, width, pixels)))
}

class PasswordSyncTest {
    @Test fun settingsOffByDefaultAndRecoveryEntryWorksAtLargeType() = SwingUtilities.invokeAndWait {
        SiteBridge().use { site ->
            for ((width, dark) in listOf(360 to true, 760 to false)) {
                val device = Device(site, true)
                val scene = ImageComposeScene(width, 780, density = Density(1f, if (dark) 1.5f else 1f),
                    coroutineContext = Dispatchers.Unconfined) {
                    PlatformAppTheme(useDarkTheme = dark, dynamicColorEnabled = false) {
                        Surface(Modifier.fillMaxSize()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                PasswordSyncControls(device.sync, device.config, device.accounts)
                            }
                        }
                    }
                }
                try {
                    var frame = 0L
                    fun render() = repeat(10) { scene.render(++frame * 80_000_000L).close() }
                    fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
                    fun nodes() = scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
                    fun find(text: String) = nodes().firstOrNull { node ->
                        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
                    }
                    fun click(node: SemanticsNode) {
                        val action = generateSequence(node) { it.parent }
                            .firstNotNullOfOrNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }
                        assertTrue(assertNotNull(action).invoke())
                        render()
                    }
                    render()
                    assertNotNull(find("端到端加密"))
                    assertFalse(device.sync.enabled.value)
                    click(nodes().first { it.config.getOrNull(SemanticsProperties.ToggleableState) != null })
                    assertNotNull(find("首次使用，创建密钥"))
                    click(assertNotNull(find("输入恢复码")))
                    assertNotNull(find("恢复码"))
                    assertTrue(site.wire.isEmpty())
                } finally { scene.close() }
            }
        }
    }

    @Test fun twoDevicesRecoverAndSyncWithoutSendingSecrets() = runBlocking<Unit> {
        SiteBridge().use { site ->
            val a = Device(site, true)
            val b = Device(site, false)
            a.sync.afterRefresh(a.accounts)
            assertTrue(site.wire.isEmpty())
            for (entry in PasswordSite.entries) a.accounts.logins[entry] = Credentials("fictional-" + entry.name, "example-password-中文")
            val code = newRecoveryCode()
            a.act(VaultAction.CREATE, code)
            assertFailsWith<VaultProblem> { b.act(VaultAction.CREATE, newRecoveryCode()) }
            assertFailsWith<VaultProblem> { b.act(VaultAction.RESTORE, newRecoveryCode()) }
            assertFailsWith<VaultProblem> { b.act(VaultAction.SYNC) }
            assertTrue(b.accounts.logins.isEmpty())
            assertNull(b.stored)
            assertEquals(1, site.writes)
            b.act(VaultAction.RESTORE, code)
            assertEquals(a.accounts.logins, b.accounts.logins)
            a.accounts.logins[PasswordSite.LAB] = Credentials("fictional-LAB", "updated-password")
            a.restart().afterRefresh(a.accounts)
            b.restart().afterRefresh(b.accounts)
            assertEquals(a.accounts.logins, b.accounts.logins)
            assertEquals(2, site.writes)
            b.act(VaultAction.DISABLE)
            assertNull(b.stored)
            b.accounts.logins.clear()
            val grant = assertNotNull(a.act(VaultAction.OFFER))
            b.act(VaultAction.SCAN, scanned(grant.text))
            assertEquals(a.accounts.logins, b.accounts.logins)
            b.act(VaultAction.DISABLE)
            assertFailsWith<VaultProblem> { b.act(VaultAction.SCAN, grant.text) }
            val cancel = assertNotNull(a.act(VaultAction.OFFER))
            a.sync.dismissGrant(cancel)
            assertFailsWith<VaultProblem> { b.act(VaultAction.SCAN, cancel.text) }
            for (marker in listOf("fictional-", "example-password", "updated-password", code.replace(" ", ""),
                grant.text.substringAfter(":"), "fixture-account", "CITEL")) assertFalse(site.wire.contains(marker))
        }
    }

    @Test fun explicitReplacementDoesNotResurrectRemovedSites() = runBlocking<Unit> {
        SiteBridge().use { site ->
            val a = Device(site, true)
            val b = Device(site, false)
            val code = newRecoveryCode()
            for (entry in PasswordSite.entries) a.accounts.logins[entry] = Credentials("demo", "sample")
            a.act(VaultAction.CREATE, code)
            b.act(VaultAction.RESTORE, code)
            a.accounts.logins.remove(PasswordSite.DEMO)
            assertFailsWith<VaultProblem> { a.act(VaultAction.SYNC) }
            a.act(VaultAction.PUSH)
            b.act(VaultAction.SYNC)
            b.restart().afterRefresh(b.accounts)
            assertEquals(2, site.writes)
            assertEquals(4, b.accounts.logins.size)
            b.act(VaultAction.DISABLE)
            b.accounts.logins.clear()
            b.act(VaultAction.RESTORE, code)
            assertFalse(PasswordSite.DEMO in b.accounts.logins)
        }
    }

    @Test fun concurrentEditAccountSwitchAndWrongCiphertextFailClosed() = runBlocking<Unit> {
        SiteBridge().use { site ->
            val a = Device(site, true)
            val b = Device(site, false)
            val code = newRecoveryCode()
            val target = PasswordSite.CITEL
            a.accounts.logins[target] = Credentials("demo", "sample-one")
            a.act(VaultAction.CREATE, code)
            b.act(VaultAction.RESTORE, code)
            a.accounts.logins[target] = Credentials("demo", "sample-two")
            b.accounts.logins[target] = Credentials("demo", "sample-three")
            a.act(VaultAction.SYNC)
            assertFailsWith<VaultProblem> { b.act(VaultAction.SYNC) }
            assertEquals("sample-three", b.accounts.logins[target]?.password)
            b.act(VaultAction.PULL)
            assertEquals(a.accounts.logins, b.accounts.logins)
            site.mutate = { JsonObject(it + ("version" to JsonPrimitive(3))) }
            assertFailsWith<VaultProblem> { b.act(VaultAction.PUSH) }
            site.mutate = { JsonObject(it + ("version" to JsonPrimitive(1))) }
            assertFailsWith<VaultProblem> { b.act(VaultAction.SYNC) }
            b.accounts.owner = "different"
            assertFailsWith<VaultProblem> { b.act(VaultAction.SYNC) }
            assertEquals(2, site.writes)
        }
    }
}
