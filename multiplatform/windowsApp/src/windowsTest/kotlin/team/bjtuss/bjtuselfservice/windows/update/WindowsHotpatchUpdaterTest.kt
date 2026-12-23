package team.bjtuss.bjtuselfservice.windows.update

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.windows.bootstrap.HotpatchManifestCodec

class WindowsHotpatchUpdaterTest {
    private fun installedApp(fixture: HotpatchTestFixtures.Fixture): InstalledWindowsApp {
        val installDirectory = File(fixture.root, "installed").apply { mkdirs() }
        val executable = File(installDirectory, "交大自由行 KMP.exe").apply { writeBytes(byteArrayOf(1)) }
        return InstalledWindowsApp(executable, installDirectory)
    }

    private fun updater(
        fixture: HotpatchTestFixtures.Fixture,
        processId: Long = 4242,
        currentRunningBuild: Int = HotpatchTestFixtures.BASE_BUILD,
        launch: (InstalledWindowsApp, Long) -> Unit = { _, _ -> },
    ): WindowsHotpatchUpdater = WindowsHotpatchUpdater(
        appDir = fixture.appDir,
        updatesRoot = fixture.updatesRoot,
        installedApp = installedApp(fixture),
        publicKeyBase64 = HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
        bootstrapped = true,
        currentRunningBuild = currentRunningBuild,
        processId = processId,
        launchReplacement = launch,
    )

    private fun archiveFor(fixture: HotpatchTestFixtures.Fixture, slot: HotpatchTestFixtures.Slot, name: String): File =
        slot.toZip(File(fixture.root, name))

    @Test
    fun prepareStagesWithoutActivatingAndActivationStartsReplacement() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val slot = HotpatchTestFixtures.createSlot(fixture, writeDirectory = false)
            val zip = archiveFor(fixture, slot, "download/patch.zip")
            val launches = mutableListOf<Pair<InstalledWindowsApp, Long>>()
            val updater = updater(fixture) { app, pid -> launches += app to pid }
            assertTrue(updater.supported)
            assertNull(updater.findReadySlot(slot.tag, slot.build))

            val prepared = assertIs<HotpatchPrepareResult.Ready>(
                updater.prepareDownloadedPatch(zip, slot.tag, slot.build),
            )
            assertEquals(slot.build, prepared.ready.build)
            assertTrue(File(prepared.ready.slotDirectory, "manifest.txt").isFile)
            assertTrue(File(prepared.ready.slotDirectory, "jars/shared-desktop-2.0.6.jar").isFile)
            assertFalse(zip.exists())
            assertFalse(File(fixture.hotpatchDir, "active.properties").exists())
            assertEquals(prepared.ready, updater.findReadySlot(slot.tag, slot.build))

            assertIs<HotpatchRestartResult.Started>(updater.activateAndRestart(slot.tag, slot.build))
            assertEquals(1, launches.size)
            assertEquals(4242L, launches.single().second)
            assertEquals(
                HotpatchManifestCodec.ActiveState(slot.slotName, "", 0),
                HotpatchTestFixtures.readActive(fixture),
            )
        }
    }

    @Test
    fun traversalDuplicateAndUnexpectedEntriesAreRejectedBeforeStaging() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val slot = HotpatchTestFixtures.createSlot(fixture, writeDirectory = false)
            val updater = updater(fixture)

            fun writeRawZip(name: String, vararg extra: Pair<String, ByteArray>): File {
                val zip = File(root, name)
                ZipOutputStream(Files.newOutputStream(zip.toPath())).use { output ->
                    fun put(entryName: String, bytes: ByteArray) {
                        val entry = ZipEntry(entryName)
                        output.putNextEntry(entry)
                        output.write(bytes)
                        output.closeEntry()
                    }
                    put("manifest.txt", slot.manifestBytes)
                    put("manifest.sig", slot.signature)
                    extra.forEach { (entryName, bytes) -> put(entryName, bytes) }
                }
                return zip
            }

            val traversal = writeRawZip(
                "traversal.zip",
                "jars/shared-desktop-2.0.6.jar" to slot.patchJars.values.first(),
                "jars/../escaped.jar" to "evil".encodeToByteArray(),
            )
            assertEquals("invalid_zip_entry", assertIs<HotpatchPrepareResult.Rejected>(
                updater.prepareDownloadedPatch(traversal, slot.tag, slot.build),
            ).reason)
            assertFalse(traversal.exists())
            assertFalse(File(fixture.root, "escaped.jar").exists())
            assertFalse(File(fixture.root, "local-app-updates/escaped.jar").exists())

            val unexpected = writeRawZip(
                "unexpected.zip",
                *slot.patchJars.map { (name, bytes) -> "jars/$name" to bytes }.toTypedArray(),
                "extra.txt" to "unexpected".encodeToByteArray(),
            )
            assertEquals("unexpected_or_missing_entries", assertIs<HotpatchPrepareResult.Rejected>(
                updater.prepareDownloadedPatch(unexpected, slot.tag, slot.build),
            ).reason)

            // A syntactically valid extra jar that is not covered by the signed manifest is rejected too.
            val extraJar = writeRawZip(
                "extra-jar.zip",
                *slot.patchJars.map { (name, bytes) -> "jars/$name" to bytes }.toTypedArray(),
                "jars/unlisted.jar" to "extra".encodeToByteArray(),
            )
            assertEquals("unexpected_or_missing_entries", assertIs<HotpatchPrepareResult.Rejected>(
                updater.prepareDownloadedPatch(extraJar, slot.tag, slot.build),
            ).reason)
            assertFalse(slot.directory.exists())
        }
    }

    @Test
    fun tamperedSignatureManifestAndJarAreRejected() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val slot = HotpatchTestFixtures.createSlot(fixture, writeDirectory = false)
            val updater = updater(fixture)

            val badManifest = slot.copy(manifestBytes = slot.manifestBytes + '\n'.code.toByte())
            assertEquals(
                HotpatchManifestCodec.FAILURE_REASON_SIGNATURE,
                assertIs<HotpatchPrepareResult.Rejected>(
                    updater.prepareDownloadedPatch(archiveFor(fixture, badManifest, "bad-manifest.zip"), slot.tag, slot.build),
                ).reason,
            )

            val badSignature = slot.copy(signature = slot.signature.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() })
            assertEquals(
                HotpatchManifestCodec.FAILURE_REASON_SIGNATURE,
                assertIs<HotpatchPrepareResult.Rejected>(
                    updater.prepareDownloadedPatch(archiveFor(fixture, badSignature, "bad-signature.zip"), slot.tag, slot.build),
                ).reason,
            )

            val firstJar = slot.patchJars.keys.first()
            val badJar = slot.copy(
                patchJars = slot.patchJars.toMutableMap().apply {
                    put(firstJar, getValue(firstJar).copyOf().also { it[0] = (it[0].toInt() xor 0x33).toByte() })
                },
            )
            assertEquals(
                "jar_hash_mismatch",
                assertIs<HotpatchPrepareResult.Rejected>(
                    updater.prepareDownloadedPatch(archiveFor(fixture, badJar, "bad-jar.zip"), slot.tag, slot.build),
                ).reason,
            )
            assertNull(updater.findReadySlot(slot.tag, slot.build))
        }
    }

    @Test
    fun incompatibleRuntimeBuildOrNonNewerPatchAreRejected() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val updater = updater(fixture)
            val incompatible = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.9-KMP", runtimeFingerprint = "f".repeat(64), writeDirectory = false,
            )
            assertEquals(
                HotpatchManifestCodec.FAILURE_REASON_RUNTIME,
                assertIs<HotpatchPrepareResult.Rejected>(
                    updater.prepareDownloadedPatch(archiveFor(fixture, incompatible, "runtime.zip"), incompatible.tag, incompatible.build),
                ).reason,
            )

            val valid = HotpatchTestFixtures.createSlot(fixture, writeDirectory = false)
            assertEquals(
                "build_mismatch",
                assertIs<HotpatchPrepareResult.Rejected>(
                    updater.prepareDownloadedPatch(archiveFor(fixture, valid, "build-mismatch.zip"), valid.tag, valid.build + 1),
                ).reason,
            )

            // Rebuild a signed manifest whose build is not newer than the base.
            val oldSlot = HotpatchTestFixtures.createSlot(fixture, tag = "v2.0.5-KMP", version = "2.0.5-KMP", build = HotpatchTestFixtures.BASE_BUILD, writeDirectory = false)
            assertEquals(
                "build_not_newer",
                assertIs<HotpatchPrepareResult.Rejected>(
                    updater.prepareDownloadedPatch(archiveFor(fixture, oldSlot, "not-newer.zip"), oldSlot.tag, oldSlot.build),
                ).reason,
            )
        }
    }

    @Test
    fun activationKeepsOnePreviousStableSlotAndRestoresStateOnSpawnFailure() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            var failLaunch = false
            val launches = mutableListOf<String>()
            val updater = updater(fixture) { _, _ ->
                if (failLaunch) throw java.io.IOException("spawn failed")
                launches += "started"
            }
            val first = HotpatchTestFixtures.createSlot(fixture, tag = "v2.0.6-KMP", version = "2.0.6-KMP", build = 51, writeDirectory = false)
            val second = HotpatchTestFixtures.createSlot(fixture, tag = "v2.0.7-KMP", version = "2.0.7-KMP", build = 52, writeDirectory = false)
            val third = HotpatchTestFixtures.createSlot(fixture, tag = "v2.0.8-KMP", version = "2.0.8-KMP", build = 53, writeDirectory = false)
            for ((slot, name) in listOf(first to "first.zip", second to "second.zip", third to "third.zip")) {
                assertIs<HotpatchPrepareResult.Ready>(
                    updater.prepareDownloadedPatch(archiveFor(fixture, slot, name), slot.tag, slot.build),
                )
            }
            assertIs<HotpatchRestartResult.Started>(updater.activateAndRestart(first.tag, first.build))
            assertEquals(HotpatchManifestCodec.ActiveState(first.slotName, "", 0), HotpatchTestFixtures.readActive(fixture))
            assertIs<HotpatchRestartResult.Started>(updater.activateAndRestart(second.tag, second.build))
            assertEquals(HotpatchManifestCodec.ActiveState(second.slotName, first.slotName, 0), HotpatchTestFixtures.readActive(fixture))

            failLaunch = true
            val before = HotpatchTestFixtures.readActive(fixture)
            val failed = assertIs<HotpatchRestartResult.Failed>(updater.activateAndRestart(third.tag, third.build))
            assertTrue(failed.message.contains("保留当前"))
            assertEquals(before, HotpatchTestFixtures.readActive(fixture))
            assertEquals(2, launches.size)
        }
    }

    @Test
    fun activationRevalidatesJarHashesBeforeSpawning() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            var launched = false
            val updater = updater(fixture) { _, _ -> launched = true }
            val slot = HotpatchTestFixtures.createSlot(fixture, writeDirectory = false)
            val ready = assertIs<HotpatchPrepareResult.Ready>(
                updater.prepareDownloadedPatch(archiveFor(fixture, slot, "slot.zip"), slot.tag, slot.build),
            ).ready
            val jar = File(ready.slotDirectory, "jars/shared-desktop-2.0.6.jar")
            jar.writeBytes(jar.readBytes().also { it[0] = (it[0].toInt() xor 0x55).toByte() })
            assertIs<HotpatchRestartResult.Failed>(updater.activateAndRestart(slot.tag, slot.build))
            assertFalse(launched)
            assertFalse(File(fixture.hotpatchDir, "active.properties").exists())
        }
    }

    @Test
    fun healthyHandshakeResetsAttemptsAndRemovesOnlyObsoleteSlots() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val active = File(fixture.hotpatchDir, "slots/v2.0.7-KMP").apply { mkdirs() }
            val previous = File(fixture.hotpatchDir, "slots/v2.0.6-KMP").apply { mkdirs() }
            val obsolete = File(fixture.hotpatchDir, "slots/v2.0.5-KMP").apply { mkdirs() }
            File(obsolete, "old.jar").writeText("old")
            HotpatchTestFixtures.writeActive(fixture, HotpatchManifestCodec.ActiveState(active.name, previous.name, 2))

            WindowsHotpatchUpdater.markCurrentBootHealthy(fixture.hotpatchDir, active.name)
            assertEquals(
                HotpatchManifestCodec.ActiveState(active.name, previous.name, 0),
                HotpatchTestFixtures.readActive(fixture),
            )
            assertTrue(active.isDirectory)
            assertTrue(previous.isDirectory)
            assertFalse(obsolete.exists())
        }
    }

    @Test
    fun missingOrInvalidArchiveIsRejectedAndInvocationDoesNotWriteActiveSlot() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val updater = updater(fixture)
            val missing = File(root, "missing.zip")
            assertEquals("invalid_archive", assertIs<HotpatchPrepareResult.Rejected>(
                updater.prepareDownloadedPatch(missing, "v2.0.6-KMP", 51),
            ).reason)

            val invalid = File(root, "invalid.zip").apply { writeText("not a zip") }
            assertEquals("archive_invalid", assertIs<HotpatchPrepareResult.Rejected>(
                updater.prepareDownloadedPatch(invalid, "v2.0.6-KMP", 51),
            ).reason)
            assertFalse(invalid.exists())
            assertFalse(File(fixture.hotpatchDir, "active.properties").exists())
        }
    }

    @Test
    fun sameTagHigherBuildStagesBesideActiveSlotAndKeepsPreviousBuild() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val launches = mutableListOf<String>()
            val updater = updater(fixture) { _, _ -> launches += "started" }
            val tag = "v2.0.6-KMP"
            val build51 = HotpatchTestFixtures.createSlot(
                fixture, tag = tag, version = "2.0.6-KMP", build = 51, writeDirectory = false,
            )
            val build52 = HotpatchTestFixtures.createSlot(
                fixture, tag = tag, version = "2.0.6-KMP", build = 52, writeDirectory = false,
            )

            val ready51 = assertIs<HotpatchPrepareResult.Ready>(
                updater.prepareDownloadedPatch(archiveFor(fixture, build51, "b51.zip"), tag, 51),
            ).ready
            assertEquals("$tag-b51", ready51.slotDirectory.name)
            assertIs<HotpatchRestartResult.Started>(updater.activateAndRestart(tag, 51))
            assertEquals(
                HotpatchManifestCodec.ActiveState("$tag-b51", "", 0),
                HotpatchTestFixtures.readActive(fixture),
            )

            val ready52 = assertIs<HotpatchPrepareResult.Ready>(
                updater.prepareDownloadedPatch(archiveFor(fixture, build52, "b52.zip"), tag, 52),
            ).ready
            assertEquals("$tag-b52", ready52.slotDirectory.name)
            assertTrue(ready51.slotDirectory.isDirectory)
            assertEquals(
                HotpatchManifestCodec.ActiveState("$tag-b51", "", 0),
                HotpatchTestFixtures.readActive(fixture),
            )
            assertEquals(ready52, updater.findReadySlot(tag, 52))
            assertEquals(ready52, updater.findReadySlot(tag))
            assertNull(updater.findReadySlot(tag, 51))

            // Re-downloading the already staged build is idempotent and does not recopy for a second source.
            val repeated52 = HotpatchTestFixtures.createSlot(
                fixture, tag = tag, version = "2.0.6-KMP", build = 52, writeDirectory = false,
            )
            assertEquals(
                ready52,
                assertIs<HotpatchPrepareResult.Ready>(
                    updater.prepareDownloadedPatch(archiveFor(fixture, repeated52, "b52-again.zip"), tag, 52),
                ).ready,
            )

            assertIs<HotpatchRestartResult.Started>(updater.activateAndRestart(tag, 52))
            assertEquals(
                HotpatchManifestCodec.ActiveState("$tag-b52", "$tag-b51", 0),
                HotpatchTestFixtures.readActive(fixture),
            )
            assertTrue(ready51.slotDirectory.isDirectory)
            assertEquals(2, launches.size)

            val sameAsRunning = HotpatchTestFixtures.createSlot(
                fixture, tag = tag, version = "2.0.6-KMP", build = 52, writeDirectory = false,
            )
            assertEquals(
                "build_not_newer",
                assertIs<HotpatchPrepareResult.Rejected>(
                    updater.prepareDownloadedPatch(archiveFor(fixture, sameAsRunning, "b52-dup.zip"), tag, 52),
                ).reason,
            )
            assertNull(updater.findReadySlot(tag, 52))
        }
    }

    @Test
    fun patchBuildMustExceedConfiguredAndActiveRunningBuild() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val updater = updater(fixture, currentRunningBuild = 51)
            assertEquals(51, updater.effectiveRunningBuild())
            val build51 = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.6-KMP", version = "2.0.6-KMP", build = 51, writeDirectory = false,
            )
            assertEquals(
                "build_not_newer",
                assertIs<HotpatchPrepareResult.Rejected>(
                    updater.prepareDownloadedPatch(archiveFor(fixture, build51, "configured-51.zip"), build51.tag, 51),
                ).reason,
            )
            val build52 = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.6-KMP", version = "2.0.6-KMP", build = 52, writeDirectory = false,
            )
            assertIs<HotpatchPrepareResult.Ready>(
                updater.prepareDownloadedPatch(archiveFor(fixture, build52, "configured-52.zip"), build52.tag, 52),
            )
        }
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            // Active slot build 51 is signed and valid, while the compiled
            // constant still says 50. The active build must raise the floor.
            val active = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.6-KMP", version = "2.0.6-KMP", build = 51,
            )
            HotpatchTestFixtures.writeActive(
                fixture,
                HotpatchManifestCodec.ActiveState(active.slotName, "", 0),
            )
            val updater = updater(fixture, currentRunningBuild = HotpatchTestFixtures.BASE_BUILD)
            // 共享更新提示判定直接读取这个值；active slot 的签名 build 必须抬高运行期 build。
            assertEquals(active.build, updater.effectiveRunningBuild())
            val sameAsActive = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.6-KMP", version = "2.0.6-KMP", build = 51, writeDirectory = false,
            )
            assertEquals(
                "build_not_newer",
                assertIs<HotpatchPrepareResult.Rejected>(
                    updater.prepareDownloadedPatch(archiveFor(fixture, sameAsActive, "active-51.zip"), "v2.0.6-KMP", 51),
                ).reason,
            )
            val next = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.6-KMP", version = "2.0.6-KMP", build = 52, writeDirectory = false,
            )
            val ready = assertIs<HotpatchPrepareResult.Ready>(
                updater.prepareDownloadedPatch(archiveFor(fixture, next, "active-52.zip"), "v2.0.6-KMP", 52),
            ).ready
            assertEquals("v2.0.6-KMP-b52", ready.slotDirectory.name)
        }
    }

    @Test
    fun missingTrustConfigDisablesHotpatchAndProductionKeyRejectsTestSignedPatch() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val slot = HotpatchTestFixtures.createSlot(fixture, writeDirectory = false)
            val zip = archiveFor(fixture, slot, "download/patch.zip")
            for (configured in listOf("", " ", "not-base64", HotpatchTestFixtures.LEGACY_TEST_PUBLIC_KEY_BASE64)) {
                val untrusted = updaterWithKey(fixture, configured)
                assertFalse(untrusted.supported, "key=$configured")
                assertNull(untrusted.findReadySlot(slot.tag, slot.build))
                val rejected = assertIs<HotpatchPrepareResult.Rejected>(
                    untrusted.prepareDownloadedPatch(zip.copyTo(File(root, "copy-${configured.hashCode()}.zip"), overwrite = true), slot.tag, slot.build),
                )
                assertEquals("trust_not_configured", rejected.reason)
                assertFalse(File(root, "copy-${configured.hashCode()}.zip").exists())
                val restart = assertIs<HotpatchRestartResult.Failed>(untrusted.activateAndRestart(slot.tag, slot.build))
                assertTrue(restart.message.contains("信任"))
                assertFalse(File(fixture.hotpatchDir, "active.properties").exists())
            }
            // A valid test-key signed patch must be rejected by the compiled production public key.
            assertEquals("trust_not_configured", assertIs<HotpatchPrepareResult.Rejected>(
                untrustedPrepare(fixture, zip, slot, " "),
            ).reason)
            val production = updaterWithKey(fixture, HotpatchTestFixtures.PRODUCTION_PUBLIC_KEY_BASE64)
            assertTrue(production.supported)
            assertNull(production.findReadySlot(slot.tag, slot.build))
            val rejected = assertIs<HotpatchPrepareResult.Rejected>(
                production.prepareDownloadedPatch(archiveFor(fixture, slot, "prod-reject.zip"), slot.tag, slot.build),
            )
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_SIGNATURE, rejected.reason)
            assertFalse(slot.directory.exists())
            assertNull(production.findReadySlot(slot.tag, slot.build))
        }
    }

    private fun updaterWithKey(fixture: HotpatchTestFixtures.Fixture, key: String): WindowsHotpatchUpdater =
        WindowsHotpatchUpdater(
            appDir = fixture.appDir,
            updatesRoot = fixture.updatesRoot,
            installedApp = installedApp(fixture),
            publicKeyBase64 = key,
            bootstrapped = true,
            currentRunningBuild = HotpatchTestFixtures.BASE_BUILD,
            processId = 4242,
            launchReplacement = { _, _ -> },
        )

    private fun untrustedPrepare(
        fixture: HotpatchTestFixtures.Fixture,
        zip: File,
        slot: HotpatchTestFixtures.Slot,
        key: String,
    ): HotpatchPrepareResult {
        val copy = zip.copyTo(File(fixture.root, "trust-copy.zip"), overwrite = true)
        return updaterWithKey(fixture, key).prepareDownloadedPatch(copy, slot.tag, slot.build)
    }

    @Test
    fun healthyCleanupKeepsDownloadedPendingPatchAndDeletesObsoleteSlots() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val active = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.6-KMP", version = "2.0.6-KMP", build = 51,
            )
            val previous = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.5-KMP", version = "2.0.5-KMP", build = 50,
            )
            val pending = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.7-KMP", version = "2.0.7-KMP", build = 52,
            )
            val notNewer = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.4-KMP", version = "2.0.4-KMP", build = 50,
            )
            val obsolete = File(fixture.hotpatchDir, "slots/legacy-garbage").apply { mkdirs() }
            File(obsolete, "old.jar").writeText("old")
            val tamperedPending = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.8-KMP", version = "2.0.8-KMP", build = 53,
            )
            File(tamperedPending.directory, "jars/shared-desktop-2.0.6.jar").writeText("tampered")
            HotpatchTestFixtures.writeActive(
                fixture,
                HotpatchManifestCodec.ActiveState(active.slotName, previous.slotName, 2),
            )

            WindowsHotpatchUpdater.markCurrentBootHealthy(
                fixture.hotpatchDir,
                active.slotName,
                fixture.appDir,
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )

            assertEquals(
                HotpatchManifestCodec.ActiveState(active.slotName, previous.slotName, 0),
                HotpatchTestFixtures.readActive(fixture),
            )
            assertTrue(active.directory.isDirectory)
            assertTrue(previous.directory.isDirectory)
            assertTrue(pending.directory.isDirectory, "downloaded patch waiting for activation must be kept")
            assertFalse(notNewer.directory.exists(), "signed slot not newer than base/active must be removed")
            assertFalse(obsolete.exists())
            assertFalse(tamperedPending.directory.exists())
        }
    }

    @Test
    fun healthyCleanupWithoutConfiguredBaseTrustOnlyKeepsActiveAndPrevious() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val active = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.6-KMP", version = "2.0.6-KMP", build = 51,
            )
            val pending = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.7-KMP", version = "2.0.7-KMP", build = 52,
            )
            HotpatchTestFixtures.writeActive(
                fixture,
                HotpatchManifestCodec.ActiveState(active.slotName, "", 1),
            )
            WindowsHotpatchUpdater.markCurrentBootHealthy(
                fixture.hotpatchDir,
                active.slotName,
                fixture.appDir,
                "",
            )
            assertTrue(active.directory.isDirectory)
            assertFalse(pending.directory.exists(), "unverified candidates are not trusted without a usable key")
        }
    }
}
