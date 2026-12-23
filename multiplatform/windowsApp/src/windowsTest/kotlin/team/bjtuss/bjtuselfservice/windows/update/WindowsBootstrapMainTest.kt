package team.bjtuss.bjtuselfservice.windows.update

import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.windows.bootstrap.HotpatchArtifactTool
import team.bjtuss.bjtuselfservice.windows.bootstrap.HotpatchManifestCodec
import team.bjtuss.bjtuselfservice.windows.bootstrap.HotpatchVerifier
import team.bjtuss.bjtuselfservice.windows.bootstrap.WindowsBootstrapMain

class WindowsBootstrapMainTest {
    private fun failureReason(fixture: HotpatchTestFixtures.Fixture): String? {
        val marker = File(fixture.updatesRoot, "install-failed")
        if (!marker.isFile) return null
        return marker.readLines().firstOrNull { it.startsWith("reason=") }?.removePrefix("reason=")
    }

    private fun failureTag(fixture: HotpatchTestFixtures.Fixture): String? {
        val marker = File(fixture.updatesRoot, "install-failed")
        if (!marker.isFile) return null
        return marker.readLines().firstOrNull { it.startsWith("tag=") }?.removePrefix("tag=")
    }

    @Test
    fun manifestRoundTripAndStrictParsing() {
        val manifest = HotpatchManifestCodec.Manifest(
            HotpatchManifestCodec.MANIFEST_FORMAT,
            "v2.0.6-KMP",
            "2.0.6-KMP",
            51,
            "a".repeat(64),
            HotpatchTestFixtures.MAIN_CLASS,
            listOf(
                HotpatchManifestCodec.Entry("patch", "shared-desktop-2.0.6.jar", 12, "b".repeat(64)),
                HotpatchManifestCodec.Entry("base", "kotlin-stdlib-2.4.10.jar", 34, "c".repeat(64)),
            ),
        )
        val bytes = HotpatchManifestCodec.serializeManifest(manifest)
        assertEquals(manifest, HotpatchManifestCodec.parseManifest(bytes))
        assertEquals("v2.0.6-KMP-b51", HotpatchManifestCodec.slotDirectoryName("v2.0.6-KMP", 51))
        assertEquals("v2.0.6-b7", HotpatchManifestCodec.tagFromSlotName("v2.0.6-b7-b52"))
        assertEquals("v2.0.6-KMP", HotpatchManifestCodec.tagFromSlotName("v2.0.6-KMP-b51"))
        assertFalse(String(bytes, Charsets.UTF_8).startsWith("\uFEFF"))

        assertFailsWith<IllegalArgumentException> {
            HotpatchManifestCodec.parseManifest(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + bytes)
        }
        assertFailsWith<IllegalArgumentException> {
            HotpatchManifestCodec.parseManifest(String(bytes, Charsets.UTF_8).replace("\n", "\r\n").toByteArray())
        }
        val text = String(bytes, Charsets.UTF_8)
        assertFailsWith<IllegalArgumentException> {
            HotpatchManifestCodec.parseManifest((text + "build=52\n").toByteArray())
        }
        assertFailsWith<IllegalArgumentException> {
            HotpatchManifestCodec.parseManifest(text.replace("entry.0=", "entry.2=").toByteArray())
        }
        assertFailsWith<IllegalArgumentException> {
            HotpatchManifestCodec.parseManifest(text.replace("shared-desktop-2.0.6.jar", "../shared.jar").toByteArray())
        }
    }

    @Test
    fun ed25519SignaturesAuthenticateRawManifestBytes() {
        val manifest = HotpatchManifestCodec.Manifest(
            HotpatchManifestCodec.MANIFEST_FORMAT,
            "v2.0.6-KMP",
            "2.0.6-KMP",
            51,
            "a".repeat(64),
            HotpatchTestFixtures.MAIN_CLASS,
            listOf(HotpatchManifestCodec.Entry("patch", "shared-desktop-2.0.6.jar", 12, "b".repeat(64))),
        )
        val bytes = HotpatchManifestCodec.serializeManifest(manifest)
        val signature = HotpatchManifestCodec.signManifest(bytes, HotpatchTestFixtures.TEST_PRIVATE_KEY_BASE64)
        assertEquals(64, signature.size)
        assertTrue(HotpatchManifestCodec.verifyManifestSignature(bytes, signature, HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64))
        val oneBitChanged = bytes.copyOf().also { it[it.size - 2] = (it[it.size - 2].toInt() xor 1).toByte() }
        assertFalse(HotpatchManifestCodec.verifyManifestSignature(oneBitChanged, signature, HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64))
        assertFalse(HotpatchManifestCodec.verifyManifestSignature(bytes, signature.copyOf(signature.size - 1), HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64))

        val otherKeys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val otherPrivate = Base64.getEncoder().encodeToString(otherKeys.getPrivate().encoded)
        val otherPublic = Base64.getEncoder().encodeToString(otherKeys.getPublic().encoded)
        val otherSignature = HotpatchManifestCodec.signManifest(bytes, otherPrivate)
        assertFalse(HotpatchManifestCodec.verifyManifestSignature(bytes, otherSignature, HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64))
        assertTrue(HotpatchManifestCodec.verifyManifestSignature(bytes, otherSignature, otherPublic))
    }

    @Test
    fun baseLaunchUsesAllVerifiedBaseJarsAndLeavesHotpatchUntouched() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val plan = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(),
                fixture.updatesRoot.toPath(),
                arrayOf("agent", "status"),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, plan.mode())
            assertEquals("", plan.slotName())
            assertEquals(HotpatchTestFixtures.MAIN_CLASS, plan.mainClass())
            assertContentEquals(arrayOf("agent", "status"), plan.args())
            assertEquals(File(fixture.appDir, "windows-bootstrap.jar").toPath(), plan.classpath().first())
            assertEquals(
                listOf(File(fixture.appDir, "libs/base-a.jar").toPath(), File(fixture.appDir, "libs/base-b.jar").toPath()),
                plan.classpath().drop(1),
            )
            assertFalse(File(fixture.hotpatchDir, "active.properties").exists())

            File(fixture.appDir, "libs/base-b.jar").writeText("corrupt")
            val failure = assertFailsWith<HotpatchVerifier.VerificationException> {
                WindowsBootstrapMain.prepare(
                    fixture.appDir.toPath(),
                    fixture.updatesRoot.toPath(),
                    emptyArray(),
                    HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
                )
            }
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_BOOT, failure.reason())
        }
    }

    @Test
    fun inaccessibleStateLockUsesVerifiedBaseWithoutChangingSlots() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val slot = HotpatchTestFixtures.createSlot(fixture)
            val state = HotpatchManifestCodec.ActiveState(slot.slotName, "", 1)
            HotpatchTestFixtures.writeActive(fixture, state)
            // A directory instead of a writable lock file also fails on privileged test runners.
            assertTrue(File(fixture.hotpatchDir, ".bootstrap.lock").mkdir())
            fun prepare() = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), emptyArray(),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, prepare().mode())
            assertEquals(state, HotpatchTestFixtures.readActive(fixture))
            assertTrue(slot.directory.isDirectory)
            assertNull(failureReason(fixture))
            File(fixture.appDir, "libs/base-a.jar").writeText("broken")
            assertFailsWith<HotpatchVerifier.VerificationException> { prepare() }
        }
    }

    @Test
    fun cliBetweenGuiCrashesDoesNotConsumeOrClearGuiAttempts() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val slot = HotpatchTestFixtures.createSlot(fixture)
            HotpatchTestFixtures.writeActive(fixture, HotpatchManifestCodec.ActiveState(slot.slotName, "", 0))
            fun prepare(vararg args: String) = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), args,
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(slot.slotName, prepare().slotName())
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, prepare("--bjtu-migrate-install").mode())
            assertEquals(1, HotpatchTestFixtures.readActive(fixture).bootAttempts())
            repeat(3) {
                assertEquals(slot.slotName, prepare("agent", "help").slotName())
                assertEquals(1, HotpatchTestFixtures.readActive(fixture).bootAttempts())
            }
            assertEquals(slot.slotName, prepare().slotName())
            assertEquals(2, HotpatchTestFixtures.readActive(fixture).bootAttempts())
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, prepare("agent", "help").mode())
            assertEquals(2, HotpatchTestFixtures.readActive(fixture).bootAttempts())
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, prepare().mode())
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_BOOT, failureReason(fixture))
        }
    }

    @Test
    fun windowWakeupOnlyUndoesItsOwnAttemptAndIgnoresOtherSlots() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val slot = HotpatchTestFixtures.createSlot(fixture)
            val prior = HotpatchManifestCodec.ActiveState(slot.slotName, "", 1)
            HotpatchTestFixtures.writeActive(fixture, prior)
            val plan = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), emptyArray(),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(2, HotpatchTestFixtures.readActive(fixture).bootAttempts())
            assertTrue(WindowsHotpatchUpdater.finishBootAttempt(fixture.hotpatchDir, plan.slotName(), windowOpened = false))
            assertEquals(prior, HotpatchTestFixtures.readActive(fixture))
            val next = HotpatchManifestCodec.ActiveState("v2.0.7-KMP-b52", slot.slotName, 1)
            HotpatchTestFixtures.writeActive(fixture, next)
            assertFalse(WindowsHotpatchUpdater.finishBootAttempt(fixture.hotpatchDir, plan.slotName(), windowOpened = false))
            assertFalse(WindowsHotpatchUpdater.finishBootAttempt(fixture.hotpatchDir, plan.slotName(), windowOpened = true))
            assertEquals(next, HotpatchTestFixtures.readActive(fixture))
        }
    }

    @Test
    fun signedSlotIncrementsAttemptsAndHealthyResetClearsGarbage() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val slot = HotpatchTestFixtures.createSlot(fixture)
            val previous = HotpatchTestFixtures.createSlot(fixture, tag = "v2.0.5-old", version = "2.0.5-old")
            val obsolete = File(fixture.hotpatchDir, "slots/obsolete").apply { mkdirs() }
            HotpatchTestFixtures.writeActive(fixture, HotpatchManifestCodec.ActiveState(slot.slotName, previous.slotName, 0))

            val first = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), arrayOf("--help"),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_HOTPATCH, first.mode())
            assertEquals(slot.slotName, first.slotName())
            assertEquals(1, HotpatchTestFixtures.readActive(fixture).bootAttempts())
            assertTrue(first.classpath().contains(File(slot.directory, "jars/shared-desktop-2.0.6.jar").toPath()))
            assertTrue(first.classpath().contains(File(fixture.appDir, "libs/base-a.jar").toPath()))
            assertFalse(first.classpath().contains(File(fixture.appDir, "libs/shared-desktop-2.0.6.jar").toPath()))

            WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), emptyArray(),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(2, HotpatchTestFixtures.readActive(fixture).bootAttempts())

            WindowsHotpatchUpdater.markCurrentBootHealthy(fixture.hotpatchDir, slot.slotName)
            assertEquals(0, HotpatchTestFixtures.readActive(fixture).bootAttempts())
            assertTrue(slot.directory.isDirectory)
            assertTrue(previous.directory.isDirectory)
            assertFalse(obsolete.exists())
            assertNull(failureReason(fixture))
        }
    }

    @Test
    fun twoStrikesFallBackToBaseAndRecordCrashMarker() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val slot = HotpatchTestFixtures.createSlot(fixture)
            HotpatchTestFixtures.writeActive(fixture, HotpatchManifestCodec.ActiveState(slot.slotName, "", 2))

            val plan = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), emptyArray(),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, plan.mode())
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_BOOT, failureReason(fixture))
            assertEquals(slot.tag, failureTag(fixture))
            assertFalse(slot.directory.exists())
            assertFalse(File(fixture.hotpatchDir, "active.properties").exists())
        }
    }

    @Test
    fun fallbackPromotesPreviousStableSlotThenFallsBackToBase() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val previous = HotpatchTestFixtures.createSlot(fixture, tag = "v2.0.6-KMP", version = "2.0.6-KMP", build = 51)
            val active = HotpatchTestFixtures.createSlot(fixture, tag = "v2.0.7-KMP", version = "2.0.7-KMP", build = 52)
            HotpatchTestFixtures.writeActive(fixture, HotpatchManifestCodec.ActiveState(active.slotName, previous.slotName, 2))

            val promoted = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), emptyArray(),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_HOTPATCH, promoted.mode())
            assertEquals(previous.slotName, promoted.slotName())
            assertEquals(HotpatchManifestCodec.ActiveState(previous.slotName, "", 1), HotpatchTestFixtures.readActive(fixture))
            assertEquals(active.tag, failureTag(fixture))
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_BOOT, failureReason(fixture))
            assertFalse(active.directory.exists())

            WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), emptyArray(),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(2, HotpatchTestFixtures.readActive(fixture).bootAttempts())
            val recovered = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), emptyArray(),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, recovered.mode())
            assertEquals(previous.tag, failureTag(fixture))
            assertFalse(previous.directory.exists())
            assertFalse(File(fixture.hotpatchDir, "active.properties").exists())
        }
    }

    @Test
    fun tamperedManifestIsRejectedBySignatureBeforeAnyParsing() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val slot = HotpatchTestFixtures.createSlot(fixture)
            File(slot.directory, "manifest.txt").writeText("not-a-manifest-at-all")
            HotpatchTestFixtures.writeActive(fixture, HotpatchManifestCodec.ActiveState(slot.slotName, "", 0))

            val plan = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), emptyArray(),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, plan.mode())
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_SIGNATURE, failureReason(fixture))
            assertFalse(slot.directory.exists())
        }
    }

    @Test
    fun tamperedJarFailsSha256VerificationAndFallsBack() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val slot = HotpatchTestFixtures.createSlot(fixture)
            val jar = File(slot.directory, "jars/shared-desktop-2.0.6.jar")
            jar.writeBytes(jar.readBytes().also { it[0] = (it[0].toInt() xor 0x7F).toByte() })
            HotpatchTestFixtures.writeActive(fixture, HotpatchManifestCodec.ActiveState(slot.slotName, "", 0))

            val plan = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), emptyArray(),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, plan.mode())
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_BOOT, failureReason(fixture))
            assertFalse(slot.directory.exists())
        }
    }

    @Test
    fun runtimeMismatchAndSupersededSlotAreCleanedSafely() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val incompatible = HotpatchTestFixtures.createSlot(fixture, runtimeFingerprint = "f".repeat(64))
            HotpatchTestFixtures.writeActive(fixture, HotpatchManifestCodec.ActiveState(incompatible.slotName, "", 0))
            val fallback = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), emptyArray(),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, fallback.mode())
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_RUNTIME, failureReason(fixture))
            assertFalse(incompatible.directory.exists())
        }
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val sameBuild = HotpatchTestFixtures.createSlot(fixture, build = HotpatchTestFixtures.BASE_BUILD)
            HotpatchTestFixtures.writeActive(fixture, HotpatchManifestCodec.ActiveState(sameBuild.slotName, "", 0))
            val plan = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), emptyArray(),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, plan.mode())
            assertNull(failureReason(fixture))
            assertFalse(sameBuild.directory.exists())
            assertFalse(File(fixture.hotpatchDir, "active.properties").exists())
        }
    }

    @Test
    fun corruptActiveStateFallsBackToBaseAndRecordsFailure() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            File(fixture.hotpatchDir, "slots/orphan").mkdirs()
            val active = File(fixture.hotpatchDir, "active.properties")
            active.writeText("activeSlot=../../escape\nbootAttempts=0\n")
            val plan = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), emptyArray(),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, plan.mode())
            assertFalse(active.exists())
            assertFalse(File(fixture.hotpatchDir, "slots/orphan").exists())
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_BOOT, failureReason(fixture))
        }
    }

    @Test
    fun runtimeFingerprintExcludesAppVersionAndTracksJavaOptions() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val original = fixture.runtimeFingerprint
            val cfg = fixture.cfgFile
            cfg.writeText(cfg.readText().replace("-Djpackage.app-version=2.0.5", "-Djpackage.app-version=9.9.9"))
            assertEquals(original, HotpatchManifestCodec.computeRuntimeFingerprint(fixture.appDir.toPath(), cfg.toPath()))
            cfg.writeText(cfg.readText().replace("--enable-native-access=ALL-UNNAMED", "--enable-native-access=ALL-UNNAMED -Dchanged=true"))
            val changed = HotpatchManifestCodec.computeRuntimeFingerprint(fixture.appDir.toPath(), cfg.toPath())
            assertTrue(changed != original)
        }
    }

    @Test
    fun runtimeFingerprintSupportsJpackageSiblingRuntimeLayout() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val insideFingerprint = fixture.runtimeFingerprint
            val originalRuntime = File(fixture.appDir, "runtime")
            val siblingRuntime = File(fixture.appDir.parentFile, "runtime")
            Files.move(originalRuntime.toPath(), siblingRuntime.toPath())
            val siblingFingerprint = HotpatchManifestCodec.computeRuntimeFingerprint(
                fixture.appDir.toPath(),
                fixture.cfgFile.toPath(),
            )
            assertEquals(insideFingerprint, siblingFingerprint)
        }
    }

    @Test
    fun sameTagPreviousBuildIsPromotedAfterRepeatedBootFailures() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val previous = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.6-KMP", version = "2.0.6-KMP", build = 51,
            )
            val active = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.6-KMP", version = "2.0.6-KMP", build = 52,
            )
            assertEquals("v2.0.6-KMP-b51", previous.slotName)
            assertEquals("v2.0.6-KMP-b52", active.slotName)
            HotpatchTestFixtures.writeActive(
                fixture,
                HotpatchManifestCodec.ActiveState(active.slotName, previous.slotName, 2),
            )

            val promoted = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), emptyArray(),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_HOTPATCH, promoted.mode())
            assertEquals(previous.slotName, promoted.slotName())
            assertEquals(
                HotpatchManifestCodec.ActiveState(previous.slotName, "", 1),
                HotpatchTestFixtures.readActive(fixture),
            )
            assertEquals("v2.0.6-KMP", failureTag(fixture))
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_BOOT, failureReason(fixture))
            assertFalse(active.directory.exists())
            assertTrue(previous.directory.exists())
            assertTrue(
                promoted.classpath().contains(File(previous.directory, "jars/shared-desktop-2.0.6.jar").toPath()),
            )
        }
    }

    @Test
    fun slotDirectoryNameMustMatchSignedTagAndBuild() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val slot = HotpatchTestFixtures.createSlot(
                fixture, tag = "v2.0.6-KMP", version = "2.0.6-KMP", build = 51,
            )
            val mismatched = File(fixture.hotpatchDir, "slots/v2.0.6-KMP-b99")
            Files.move(slot.directory.toPath(), mismatched.toPath())
            HotpatchTestFixtures.writeActive(
                fixture,
                HotpatchManifestCodec.ActiveState(mismatched.name, "", 0),
            )

            val plan = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(), fixture.updatesRoot.toPath(), emptyArray(),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, plan.mode())
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_BOOT, failureReason(fixture))
            assertEquals("v2.0.6-KMP", failureTag(fixture))
            assertFalse(mismatched.exists())
            assertFalse(File(fixture.hotpatchDir, "active.properties").exists())
        }
    }

    @Test
    fun productionTrustRejectsPatchSignedWithTestOrLegacyPrivateKey() {
        assertEquals(
            "MCowBQYDK2VwAyEAJisUM9DH56WK+fWHsCR14LeB7uB0O4CghCHQNUPJHrE=",
            HotpatchManifestCodec.DEFAULT_PUBLIC_KEY_BASE64,
        )
        assertTrue(HotpatchManifestCodec.isUsableHotpatchPublicKey(HotpatchManifestCodec.DEFAULT_PUBLIC_KEY_BASE64))
        assertTrue(HotpatchManifestCodec.isUsableHotpatchPublicKey(HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64))
        assertFalse(HotpatchManifestCodec.isUsableHotpatchPublicKey(HotpatchTestFixtures.LEGACY_TEST_PUBLIC_KEY_BASE64))
        assertFalse(HotpatchManifestCodec.isUsableHotpatchPublicKey(""))
        assertFalse(HotpatchManifestCodec.isUsableHotpatchPublicKey("MCowBQYDK2VwAyEA"))
        assertTrue(
            HotpatchManifestCodec.DEFAULT_PUBLIC_KEY_BASE64 != HotpatchTestFixtures.LEGACY_TEST_PUBLIC_KEY_BASE64,
        )
        assertTrue(
            HotpatchManifestCodec.DEFAULT_PUBLIC_KEY_BASE64 != HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
        )

        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val slot = HotpatchTestFixtures.createSlot(fixture)
            HotpatchTestFixtures.writeActive(fixture, HotpatchManifestCodec.ActiveState(slot.slotName, "", 0))
            val plan = WindowsBootstrapMain.prepare(
                fixture.appDir.toPath(),
                fixture.updatesRoot.toPath(),
                emptyArray(),
                HotpatchTestFixtures.PRODUCTION_PUBLIC_KEY_BASE64,
            )
            assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, plan.mode())
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_SIGNATURE, failureReason(fixture))
            assertFalse(slot.directory.exists())
            assertFalse(File(fixture.hotpatchDir, "active.properties").exists())
        }

        // A native legacy-vector signed manifest is rejected even when the legacy public key is passed explicitly.
        val manifest = HotpatchManifestCodec.Manifest(
            HotpatchManifestCodec.MANIFEST_FORMAT,
            "v2.0.6-KMP",
            "2.0.6-KMP",
            51,
            "a".repeat(64),
            HotpatchTestFixtures.MAIN_CLASS,
            listOf(HotpatchManifestCodec.Entry("patch", "shared-desktop-2.0.6.jar", 12, "b".repeat(64))),
        )
        val bytes = HotpatchManifestCodec.serializeManifest(manifest)
        val legacySignature = HotpatchManifestCodec.signManifest(bytes, HotpatchTestFixtures.LEGACY_TEST_PRIVATE_KEY_BASE64)
        assertFalse(
            HotpatchManifestCodec.verifyManifestSignature(
                bytes, legacySignature, HotpatchTestFixtures.LEGACY_TEST_PUBLIC_KEY_BASE64,
            ),
        )
        assertFalse(
            HotpatchManifestCodec.verifyManifestSignature(
                bytes, legacySignature, HotpatchManifestCodec.DEFAULT_PUBLIC_KEY_BASE64,
            ),
        )
        assertTrue(
            HotpatchManifestCodec.verifyManifestSignature(
                bytes,
                HotpatchManifestCodec.signManifest(bytes, HotpatchTestFixtures.TEST_PRIVATE_KEY_BASE64),
                HotpatchTestFixtures.TEST_PUBLIC_KEY_BASE64,
            ),
        )
    }

    @Test
    fun missingOrLegacyTrustConfigDisablesHotpatchButKeepsVerifiedMsiBaseLaunchable() {
        HotpatchTestFixtures.withTemp { root ->
            val fixture = HotpatchTestFixtures.createBase(root)
            val slot = HotpatchTestFixtures.createSlot(fixture)
            val state = HotpatchManifestCodec.ActiveState(slot.slotName, "", 1)
            HotpatchTestFixtures.writeActive(fixture, state)
            for (configured in listOf("", "   ", "not-base64", HotpatchTestFixtures.LEGACY_TEST_PUBLIC_KEY_BASE64)) {
                val plan = WindowsBootstrapMain.prepare(
                    fixture.appDir.toPath(),
                    fixture.updatesRoot.toPath(),
                    arrayOf("--help"),
                    configured,
                )
                assertEquals(WindowsBootstrapMain.LaunchPlan.MODE_BASE, plan.mode())
                assertEquals("", plan.slotName())
                assertEquals(
                    listOf(
                        File(fixture.appDir, "windows-bootstrap.jar").toPath(),
                        File(fixture.appDir, "libs/base-a.jar").toPath(),
                        File(fixture.appDir, "libs/base-b.jar").toPath(),
                    ),
                    plan.classpath(),
                )
                assertTrue(slot.directory.isDirectory)
                assertEquals(state, HotpatchTestFixtures.readActive(fixture))
                assertNull(failureReason(fixture))
            }
            // The MSI-owned base is still verified even when hotpatch trust is absent.
            File(fixture.appDir, "libs/base-a.jar").writeText("corrupt")
            val failure = assertFailsWith<HotpatchVerifier.VerificationException> {
                WindowsBootstrapMain.prepare(
                    fixture.appDir.toPath(),
                    fixture.updatesRoot.toPath(),
                    emptyArray(),
                    "",
                )
            }
            assertEquals(HotpatchManifestCodec.FAILURE_REASON_BOOT, failure.reason())
        }
    }

    @Test
    fun artifactToolArgsFileHandlesChinesePathsWithoutCodepageCorruption() {
        HotpatchTestFixtures.withTemp { root ->
            val chineseRoot = File(root, "交大自由行 KMP").apply { mkdirs() }
            val appDir = File(chineseRoot, "app").apply { mkdirs() }
            val libsDir = File(appDir, "libs").apply { mkdirs() }
            File(chineseRoot, "runtime/bin/server").mkdirs()
            File(chineseRoot, "runtime/lib").mkdirs()
            File(chineseRoot, "runtime/release").writeText("JAVA_VERSION=\"21.0.11\"\n", Charsets.UTF_8)
            File(chineseRoot, "runtime/bin/server/jvm.dll").writeText("dummy-jvm", Charsets.UTF_8)
            File(chineseRoot, "runtime/lib/modules").writeText("dummy-modules", Charsets.UTF_8)
            File(appDir, "skiko-windows-x64.dll").writeText("dummy-skiko", Charsets.UTF_8)
            File(appDir, "icudtl.dat").writeText("dummy-icu", Charsets.UTF_8)
            File(appDir, "windows-bootstrap.jar").writeText("bootstrap-placeholder", Charsets.UTF_8)
            File(libsDir, "shared-desktop-2.0.5.jar").writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1, 2, 3))
            val cfgFile = File(appDir, "交大自由行 KMP.cfg").apply {
                writeText(
                    "[Application]\napp.classpath=\$APPDIR\\windows-bootstrap.jar\n\n[JavaOptions]\njava-options=-Djpackage.app-version=2.0.5\n",
                    Charsets.UTF_8,
                )
            }
            val manifestOut = File(appDir, "base-manifest.txt")
            val argsFile = File(root, "ascii-args.txt").apply {
                writeText(
                    listOf(
                        "write-base-manifest",
                        appDir.absolutePath,
                        cfgFile.absolutePath,
                        manifestOut.absolutePath,
                        "v2.0.5-Alpha",
                        "2.0.5-Alpha",
                        "50",
                        "team.bjtuss.bjtuselfservice.windows.MainKt",
                    ).joinToString("\n"),
                    Charsets.UTF_8,
                )
            }
            val exitCode = HotpatchArtifactTool.run(arrayOf("--args-file", argsFile.absolutePath))
            assertEquals(0, exitCode)
            assertTrue(manifestOut.isFile, "base-manifest.txt should be written inside Chinese appDir")
            val parsed = HotpatchManifestCodec.parseManifest(manifestOut.readBytes())
            assertEquals("v2.0.5-Alpha", parsed.tag())
            assertEquals(50, parsed.build())
            assertEquals(1, parsed.entries().size)
        }
    }

    @Test
    fun resolveAppDirAndRepairHandleMangledJpackageAppPathOnNonCjkWindows() {
        HotpatchTestFixtures.withTemp { root ->
            val stageDir = File(root, "stage").apply { mkdirs() }
            val appDir = File(stageDir, "app").apply { mkdirs() }
            val bootstrapJar = File(appDir, "windows-bootstrap.jar").apply { writeBytes(byteArrayOf(1)) }
            val launcherExe = File(stageDir, "交大自由行 KMP.exe").apply { writeBytes(byteArrayOf(1)) }
            val mangledAppPath = "${stageDir.absolutePath}\\????? KMP.exe"

            // 非中文代码页下 jpackage.app-path 含 `?` 时不抛 InvalidPathException，正确定位 app 目录。
            assertEquals(
                appDir.toPath().toAbsolutePath().normalize(),
                WindowsBootstrapMain.resolveAppDir(mangledAppPath, launcherExe.absolutePath, bootstrapJar.toPath()),
            )
            // 即使 processCommand 不可用，仍能退回 windows-bootstrap.jar 所在目录。
            assertEquals(
                appDir.toPath().toAbsolutePath().normalize(),
                WindowsBootstrapMain.resolveAppDir(mangledAppPath, null, bootstrapJar.toPath()),
            )

            val previousProp = System.getProperty("jpackage.app-path")
            try {
                System.setProperty("jpackage.app-path", mangledAppPath)
                val repaired = WindowsBootstrapMain.repairJpackageAppPath(
                    appDir.toPath(),
                    mangledAppPath,
                    launcherExe.absolutePath,
                )
                assertEquals(launcherExe.toPath().toAbsolutePath().normalize(), repaired)
                assertEquals(launcherExe.toPath().toAbsolutePath().normalize().toString(), System.getProperty("jpackage.app-path"))

                // 开发态无 jpackage.app-path 时不得凭空伪造属性。
                System.clearProperty("jpackage.app-path")
                assertNull(WindowsBootstrapMain.repairJpackageAppPath(appDir.toPath(), null, launcherExe.absolutePath))
                assertNull(System.getProperty("jpackage.app-path"))
            } finally {
                if (previousProp == null) System.clearProperty("jpackage.app-path")
                else System.setProperty("jpackage.app-path", previousProp)
            }
        }
    }
}
