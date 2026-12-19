package team.bjtuss.bjtuselfservice.windows.update

import java.io.File
import java.nio.file.Files
import team.bjtuss.bjtuselfservice.windows.bootstrap.HotpatchManifestCodec
import team.bjtuss.bjtuselfservice.windows.bootstrap.HotpatchVerifier

internal object HotpatchTestFixtures {
    // Dedicated test-only Ed25519 key pair. It is distinct from both the
    // production public key and the retired public RFC 8032 test vector.
    const val TEST_PRIVATE_KEY_BASE64 =
        "MC4CAQAwBQYDK2VwBCIEIFbFqSvsiqXolgC8BBrYmTj3p5TEFwlAPzCxg/Hq3FKq"
    const val TEST_PUBLIC_KEY_BASE64 =
        "MCowBQYDK2VwAyEAfZ8FMt8ybMkiKZUgg8YkW8F73D066ouKCEs1fygSVMs="
    // Retired RFC 8032 test vector 1: must never be trusted by production code.
    const val LEGACY_TEST_PRIVATE_KEY_BASE64 =
        "MC4CAQAwBQYDK2VwBCIEIJ1hsZ3v/VpguoRK9JLsLMREScVpezJpGXA7rAMcrn9g"
    const val LEGACY_TEST_PUBLIC_KEY_BASE64 =
        HotpatchManifestCodec.LEGACY_TEST_PUBLIC_KEY_BASE64
    const val PRODUCTION_PUBLIC_KEY_BASE64 =
        HotpatchManifestCodec.DEFAULT_PUBLIC_KEY_BASE64
    const val MAIN_CLASS = "team.bjtuss.bjtuselfservice.windows.MainKt"
    const val BASE_BUILD = 50

    data class Fixture(
        val root: File,
        val appDir: File,
        val updatesRoot: File,
        val hotpatchDir: File,
        val cfgFile: File,
        val baseManifest: HotpatchManifestCodec.Manifest,
        val runtimeFingerprint: String,
        val baseJars: Map<String, ByteArray>,
    )

    fun withTemp(block: (File) -> Unit) {
        val root = Files.createTempDirectory("bjtu-hotpatch-test-").toFile()
        try {
            block(root)
        } finally {
            root.deleteRecursively()
        }
    }

    fun createBase(
        root: File,
        build: Int = BASE_BUILD,
        jars: Map<String, ByteArray> = linkedMapOf(
            "base-a.jar" to "base-a".encodeToByteArray(),
            "base-b.jar" to "base-b".encodeToByteArray(),
        ),
    ): Fixture {
        val appDir = File(root, "installed/app").apply { mkdirs() }
        val updatesRoot = File(root, "local-app-updates")
        fun write(relative: String, bytes: ByteArray) {
            val file = File(appDir, relative)
            file.parentFile.mkdirs()
            file.writeBytes(bytes)
        }
        write("runtime/release", "JAVA_VERSION=\"21.0.11\"\n".encodeToByteArray())
        write("runtime/bin/server/jvm.dll", "dummy-jvm".encodeToByteArray())
        write("runtime/lib/modules", "dummy-modules".encodeToByteArray())
        write("skiko-windows-x64.dll", "dummy-skiko".encodeToByteArray())
        write("icudtl.dat", "dummy-icu".encodeToByteArray())
        write("windows-bootstrap.jar", "bootstrap-placeholder".encodeToByteArray())
        val cfg = File(appDir, "App.cfg").apply {
            writeText(
                "[Application]\n" +
                    "app.classpath=\$APPDIR\\windows-bootstrap.jar\n" +
                    "app.mainclass=team.bjtuss.bjtuselfservice.windows.bootstrap.WindowsBootstrapMain\n" +
                    "\n[JavaOptions]\n" +
                    "java-options=-Djpackage.app-version=2.0.5\n" +
                    "java-options=-Dcompose.application.configure.swing.globals=true\n" +
                    "java-options=--enable-native-access=ALL-UNNAMED\n",
                Charsets.UTF_8,
            )
        }
        val libsDir = File(appDir, "libs").apply { mkdirs() }
        val entries = jars.entries.sortedBy { it.key }.map { (name, bytes) ->
            File(libsDir, name).writeBytes(bytes)
            HotpatchManifestCodec.Entry(
                HotpatchManifestCodec.Entry.KIND_BASE,
                name,
                bytes.size.toLong(),
                HotpatchManifestCodec.sha256Hex(bytes),
            )
        }
        val fingerprint = HotpatchManifestCodec.computeRuntimeFingerprint(appDir.toPath(), cfg.toPath())
        val baseManifest = HotpatchManifestCodec.Manifest(
            HotpatchManifestCodec.MANIFEST_FORMAT,
            "v2.0.5-Alpha",
            "2.0.5-Alpha",
            build,
            fingerprint,
            MAIN_CLASS,
            entries,
        )
        File(appDir, "base-manifest.txt").writeBytes(HotpatchManifestCodec.serializeManifest(baseManifest))
        return Fixture(root, appDir, updatesRoot, File(updatesRoot, "hotpatch"), cfg, baseManifest, fingerprint, jars)
    }

    data class Slot(
        val tag: String,
        val build: Int,
        val directory: File,
        val manifest: HotpatchManifestCodec.Manifest,
        val manifestBytes: ByteArray,
        val signature: ByteArray,
        val patchJars: Map<String, ByteArray>,
        val baseEntries: List<HotpatchManifestCodec.Entry>,
    ) {
        val slotName: String get() = HotpatchManifestCodec.slotDirectoryName(tag, build)

        fun toZip(destination: File): File {
            destination.parentFile?.mkdirs()
            java.util.zip.ZipOutputStream(Files.newOutputStream(destination.toPath())).use { zip ->
                fun add(name: String, bytes: ByteArray) {
                    val entry = java.util.zip.ZipEntry(name)
                    entry.time = 0L
                    zip.putNextEntry(entry)
                    zip.write(bytes)
                    zip.closeEntry()
                }
                add("manifest.txt", manifestBytes)
                add("manifest.sig", signature)
                patchJars.forEach { (name, bytes) -> add("jars/$name", bytes) }
            }
            return destination
        }
    }

    fun createSlot(
        fixture: Fixture,
        tag: String = "v2.0.6-KMP",
        version: String = tag.removePrefix("v"),
        build: Int = BASE_BUILD + 1,
        patchJars: Map<String, ByteArray> = linkedMapOf(
            "shared-desktop-2.0.6.jar" to "patched-shared".encodeToByteArray(),
            "windowsApp-windows-2.0.6.jar" to "patched-windows".encodeToByteArray(),
        ),
        runtimeFingerprint: String = fixture.runtimeFingerprint,
        mainClass: String = fixture.baseManifest.mainClass(),
        writeDirectory: Boolean = true,
        privateKeyBase64: String = TEST_PRIVATE_KEY_BASE64,
    ): Slot {
        val baseEntries = fixture.baseManifest.entries().map { entry ->
            HotpatchManifestCodec.Entry(
                HotpatchManifestCodec.Entry.KIND_BASE,
                entry.name(),
                entry.size(),
                entry.sha256(),
            )
        }
        val patchEntries = patchJars.entries.sortedBy { it.key }.map { (name, bytes) ->
            HotpatchManifestCodec.Entry(
                HotpatchManifestCodec.Entry.KIND_PATCH,
                name,
                bytes.size.toLong(),
                HotpatchManifestCodec.sha256Hex(bytes),
            )
        }
        val manifest = HotpatchManifestCodec.Manifest(
            HotpatchManifestCodec.MANIFEST_FORMAT,
            tag,
            version,
            build,
            runtimeFingerprint,
            mainClass,
            patchEntries + baseEntries,
        )
        val manifestBytes = HotpatchManifestCodec.serializeManifest(manifest)
        val signature = HotpatchManifestCodec.signManifest(manifestBytes, privateKeyBase64)
        val directory = File(fixture.hotpatchDir, "slots/${HotpatchManifestCodec.slotDirectoryName(tag, build)}")
        if (writeDirectory) {
            val jarsDir = File(directory, "jars").apply { mkdirs() }
            patchJars.forEach { (name, bytes) -> File(jarsDir, name).writeBytes(bytes) }
            File(directory, "manifest.txt").writeBytes(manifestBytes)
            File(directory, "manifest.sig").writeBytes(signature)
        }
        return Slot(tag, build, directory, manifest, manifestBytes, signature, patchJars, baseEntries)
    }

    fun writeActive(fixture: Fixture, state: HotpatchManifestCodec.ActiveState) {
        HotpatchManifestCodec.writeActiveStateAtomically(
            File(fixture.hotpatchDir, "active.properties").toPath(),
            state,
        )
    }

    fun readActive(fixture: Fixture): HotpatchManifestCodec.ActiveState =
        HotpatchManifestCodec.readActiveState(File(fixture.hotpatchDir, "active.properties").toPath())

    fun cleanup() = Unit
}
