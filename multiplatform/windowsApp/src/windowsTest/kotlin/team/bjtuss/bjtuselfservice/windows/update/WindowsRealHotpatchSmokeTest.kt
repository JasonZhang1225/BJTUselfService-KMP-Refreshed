package team.bjtuss.bjtuselfservice.windows.update

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.windows.bootstrap.HotpatchManifestCodec
import team.bjtuss.bjtuselfservice.windows.bootstrap.WindowsBootstrapMain

/**
 * Opt-in real app-image hotpatch smoke. Requires BJTU_REAL_HOTPATCH_SMOKE=1,
 * BJTU_REAL_HOTPATCH_APP_ROOT (app-image root containing the launcher exe and
 * app/), and BJTU_REAL_HOTPATCH_ZIP (a patch built with the temporary test key
 * against that image). The temporary test-key build is only for local machine
 * evidence; production builds must reject the same patch.
 */
class WindowsRealHotpatchSmokeTest {
    private val productionPublicKey = "MCowBQYDK2VwAyEAJisUM9DH56WK+fWHsCR14LeB7uB0O4CghCHQNUPJHrE="

    private data class CliResult(val exitCode: Int, val output: String)

    private data class ScenarioEnv(val localAppData: File, val updatesRoot: File)

    private fun runRealCli(executable: File, workingDirectory: File, localAppData: File): CliResult {
        val builder = ProcessBuilder(executable.absolutePath, "agent", "help")
            .directory(workingDirectory)
            .redirectErrorStream(true)
        builder.environment()["LOCALAPPDATA"] = localAppData.absolutePath
        val process = builder.start()
        val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
        val exitCode = process.waitFor()
        return CliResult(exitCode, output)
    }

    private fun failureReason(updatesRoot: File): String? {
        val marker = File(updatesRoot, "install-failed")
        if (!marker.isFile) return null
        return marker.readLines().firstOrNull { it.startsWith("reason=") }?.removePrefix("reason=")
    }

    private fun freshUpdatesRoot(parent: File, name: String): ScenarioEnv {
        val localAppData = File(parent, name).apply { mkdirs() }
        val updatesRoot = File(localAppData, "BJTUselfServiceKMP/app-updates").apply { mkdirs() }
        return ScenarioEnv(localAppData, updatesRoot)
    }

    private fun copyArchive(source: File, destination: File): File {
        destination.parentFile.mkdirs()
        source.copyTo(destination, overwrite = true)
        return destination
    }

    private fun updater(
        appRoot: File,
        updatesRoot: File,
        key: String,
        launchReplacement: (InstalledWindowsApp, Long) -> Unit = { _, _ -> },
    ): WindowsHotpatchUpdater = WindowsHotpatchUpdater(
        appDir = File(appRoot, "app"),
        updatesRoot = updatesRoot,
        installedApp = InstalledWindowsApp(File(appRoot, "BJTUselfServiceKMP-HotpatchSmoke.exe"), appRoot),
        publicKeyBase64 = key,
        bootstrapped = true,
        currentRunningBuild = HotpatchTestFixtures.BASE_BUILD,
        processId = 4242,
        launchReplacement = launchReplacement,
    )

    @Test
    fun realImageHotpatchDownloadActivateRestartAndFailureFallbacks() {
        if (System.getenv("BJTU_REAL_HOTPATCH_SMOKE") != "1") return
        val appRoot = File(System.getenv("BJTU_REAL_HOTPATCH_APP_ROOT")!!)
        val patchZip = File(System.getenv("BJTU_REAL_HOTPATCH_ZIP")!!)
        assertTrue(File(appRoot, "app/libs").isDirectory, "real app image is required: $appRoot")
        assertTrue(patchZip.isFile, "real hotpatch zip is required: $patchZip")
        val root = Files.createTempDirectory("bjtu-real-hotpatch-smoke-").toFile()
        try {
            val tag = "v2.0.6-KMP"
            val build = 51
            // 1) Real activation + real launcher restart through the test-key app image.
            val validEnv = freshUpdatesRoot(root, "valid")
            val updates = validEnv.updatesRoot
            val launched = mutableListOf<CliResult>()
            val launch: (InstalledWindowsApp, Long) -> Unit = { app, _ ->
                launched += runRealCli(app.executable, app.installDirectory, validEnv.localAppData)
            }
            val testKeyUpdater = updater(appRoot, updates, HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64, launch)
            assertTrue(testKeyUpdater.supported)
            val prepared = assertIs<HotpatchPrepareResult.Ready>(
                testKeyUpdater.prepareDownloadedPatch(copyArchive(patchZip, File(root, "download1/patch.zip")), tag, build),
            )
            assertEquals("$tag-b$build", prepared.ready.slotDirectory.name)
            assertFalse(File(updates, "hotpatch/active.properties").exists())
            assertFalse(File(root, "download1/patch.zip").exists())
            assertIs<HotpatchRestartResult.Started>(testKeyUpdater.activateAndRestart(tag, build))
            assertEquals(1, launched.size)
            assertEquals(0, launched.single().exitCode)
            assertTrue(launched.single().output.contains("用法"), launched.single().output.take(200))
            val plan = WindowsBootstrapMain.prepare(
                File(appRoot, "app").toPath(), updates.toPath(), arrayOf("agent", "help"),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_HOTPATCH, plan.mode())
            assertEquals("$tag-b$build", plan.slotName())
            assertTrue(plan.classpath().any { it.startsWith(prepared.ready.slotDirectory.toPath()) })
            assertTrue(prepared.ready.slotDirectory.isDirectory)
            assertEquals(null, failureReason(updates))
            println("REAL_SMOKE valid: launcher exit=0, bootstrap plan=HOTPATCH slot=${plan.slotName()}")

            // 2) The same real artifact signed with the temporary test key is rejected by production trust.
            val prodEnv = freshUpdatesRoot(root, "prod-trust")
            val prodUpdates = prodEnv.updatesRoot
            val prodUpdater = updater(appRoot, prodUpdates, productionPublicKey)
            val rejected = assertIs<HotpatchPrepareResult.Rejected>(
                prodUpdater.prepareDownloadedPatch(copyArchive(patchZip, File(root, "download-prod/patch.zip")), tag, build),
            )
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_SIGNATURE, rejected.reason)
            assertFalse(File(prodUpdates, "hotpatch/slots/$tag-b$build").exists())
            println("REAL_SMOKE production trust rejects test-key patch: reason=${rejected.reason}")

            // 3) Missing trust configuration refuses download/staging/activation (MSI fallback remains available).
            val noTrustEnv = freshUpdatesRoot(root, "no-trust")
            val noTrustUpdates = noTrustEnv.updatesRoot
            val noTrust = updater(appRoot, noTrustUpdates, "")
            assertFalse(noTrust.supported)
            val rejectedNoTrust = assertIs<HotpatchPrepareResult.Rejected>(
                noTrust.prepareDownloadedPatch(copyArchive(patchZip, File(root, "download-no-trust/patch.zip")), tag, build),
            )
            assertEquals("trust_not_configured", rejectedNoTrust.reason)
            println("REAL_SMOKE no trust config: reason=${rejectedNoTrust.reason}, supported=false")

            // 4) Signature failure on a staged slot: real launcher falls back to the verified base and records the reason.
            val badSigEnv = freshUpdatesRoot(root, "bad-signature")
            val badSigUpdates = badSigEnv.updatesRoot
            val badSigUpdater = updater(appRoot, badSigUpdates, HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64)
            val badSigReady = assertIs<HotpatchPrepareResult.Ready>(
                badSigUpdater.prepareDownloadedPatch(copyArchive(patchZip, File(root, "download-badsig/patch.zip")), tag, build),
            ).ready
            assertIs<HotpatchRestartResult.Started>(badSigUpdater.activateAndRestart(tag, build))
            val signatureFile = File(badSigReady.slotDirectory, "manifest.sig")
            val signatureBytes = signatureFile.readBytes()
            signatureBytes[0] = (signatureBytes[0].toInt() xor 1).toByte()
            signatureFile.writeBytes(signatureBytes)
            val badSigRun = runRealCli(File(appRoot, "BJTUselfServiceKMP-HotpatchSmoke.exe"), appRoot, badSigEnv.localAppData)
            assertEquals(0, badSigRun.exitCode)
            assertTrue(badSigRun.output.contains("用法"))
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_SIGNATURE, failureReason(badSigUpdates))
            assertFalse(File(badSigUpdates, "hotpatch/active.properties").exists())
            assertFalse(badSigReady.slotDirectory.exists())
            println("REAL_SMOKE signature failure: launcher exit=0 (base), reason=${failureReason(badSigUpdates)}")

            // 5) Corrupt patch JAR: real launcher verifies every SHA-256 and falls back to base.
            val badJarEnv = freshUpdatesRoot(root, "bad-jar")
            val badJarUpdates = badJarEnv.updatesRoot
            val badJarUpdater = updater(appRoot, badJarUpdates, HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64)
            val badJarReady = assertIs<HotpatchPrepareResult.Ready>(
                badJarUpdater.prepareDownloadedPatch(copyArchive(patchZip, File(root, "download-badjar/patch.zip")), tag, build),
            ).ready
            assertIs<HotpatchRestartResult.Started>(badJarUpdater.activateAndRestart(tag, build))
            val jarFile = File(badJarReady.slotDirectory, "jars").listFiles()!!.first { it.isFile }
            val jarBytes = jarFile.readBytes()
            jarBytes[0] = (jarBytes[0].toInt() xor 0x7F).toByte()
            jarFile.writeBytes(jarBytes)
            val badJarRun = runRealCli(File(appRoot, "BJTUselfServiceKMP-HotpatchSmoke.exe"), appRoot, badJarEnv.localAppData)
            assertEquals(0, badJarRun.exitCode)
            assertTrue(badJarRun.output.contains("用法"))
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_BOOT, failureReason(badJarUpdates))
            assertFalse(File(badJarUpdates, "hotpatch/active.properties").exists())
            assertFalse(badJarReady.slotDirectory.exists())
            println("REAL_SMOKE corrupt jar: launcher exit=0 (base), reason=${failureReason(badJarUpdates)}")
            assertNotNull(File(appRoot, "BJTUselfServiceKMP-HotpatchSmoke.exe").takeIf { it.isFile })
        } finally {
            root.deleteRecursively()
        }
    }
}
