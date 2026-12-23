package team.bjtuss.bjtuselfservice.windows.update

import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.windows.bootstrap.HotpatchManifestCodec
import team.bjtuss.bjtuselfservice.windows.bootstrap.HotpatchVerifier

internal data class HotpatchReady(
    val tag: String,
    val build: Int,
    val slotDirectory: File,
)

internal sealed interface HotpatchPrepareResult {
    data class Ready(val ready: HotpatchReady) : HotpatchPrepareResult
    data class Rejected(val reason: String) : HotpatchPrepareResult
}

internal sealed interface HotpatchRestartResult {
    data object Started : HotpatchRestartResult
    data class Failed(val message: String) : HotpatchRestartResult
}

/**
 * Runtime side of Windows incremental updates. Slots are staged and fully
 * authenticated in ordinary user storage; active.properties changes only when
 * the user explicitly chooses to restart into the downloaded hotpatch.
 */
internal class WindowsHotpatchUpdater(
    private val appDir: File? = defaultBootstrapAppDir(),
    private val updatesRoot: File = defaultWindowsUpdateDirectory(),
    private val installedApp: InstalledWindowsApp? = detectInstalledWindowsApp(),
    private val publicKeyBase64: String = HotpatchManifestCodec.DEFAULT_PUBLIC_KEY_BASE64,
    private val bootstrapped: Boolean = System.getProperty(RUNTIME_FINGERPRINT_PROPERTY) != null,
    private val currentRunningBuild: Int = AppUpdateChecker.CURRENT_BUILD,
    private val processId: Long = ProcessHandle.current().pid(),
    private val launchReplacement: (InstalledWindowsApp, Long) -> Unit = { app, pid ->
        ProcessBuilder(app.executable.absolutePath, "--bjtu-wait-pid=$pid")
            .directory(app.installDirectory)
            .start()
        Unit
    },
    /** Test seam that runs immediately before every signature/hash verification step. */
    private val verificationHook: (String) -> Unit = {},
) {
    private val hotpatchDirectory = File(updatesRoot, "hotpatch")
    private val slotsDirectory = File(hotpatchDirectory, "slots")
    private val stagingDirectory = File(hotpatchDirectory, "staging")
    private val activeFile = File(hotpatchDirectory, "active.properties")
    private val baseManifest: HotpatchManifestCodec.Manifest? = loadBaseManifest()
    private val trustUsable: Boolean = HotpatchManifestCodec.isUsableHotpatchPublicKey(publicKeyBase64)

    val supported: Boolean
        get() = trustUsable && bootstrapped && appDir?.isDirectory == true && baseManifest != null &&
            installedApp != null && File(appDir, "libs").isDirectory

    val runtimeFingerprint: String? get() = baseManifest?.runtimeFingerprint()

    private fun loadBaseManifest(): HotpatchManifestCodec.Manifest? {
        val app = appDir ?: return null
        if (!app.isDirectory) return null
        return runCatching {
            val bytes = HotpatchManifestCodec.readBoundedRegularFile(
                File(app, "base-manifest.txt").toPath(),
                HotpatchManifestCodec.MAX_MANIFEST_BYTES,
            )
            val manifest = HotpatchManifestCodec.parseManifest(bytes)
            require(manifest.entries().all { !it.isPatch() }) { "base manifest contains patch entries" }
            manifest
        }.getOrNull()
    }

    /** Finds an already staged, still fully valid slot without activating it. */
    fun findReadySlot(tag: String, expectedBuild: Int? = null): HotpatchReady? {
        if (!trustUsable) return null
        val app = appDir ?: return null
        val base = baseManifest ?: return null
        val safeTag = validateTagOrNull(tag) ?: return null
        val minimumBuild = maxOf(base.build(), effectiveRunningBuild())
        if (expectedBuild != null && expectedBuild <= minimumBuild) return null
        val candidates: List<File> = if (expectedBuild != null) {
            val slotName = slotNameFor(safeTag, expectedBuild) ?: return null
            listOf(File(slotsDirectory, slotName))
        } else {
            val prefix = "$safeTag-b"
            slotsDirectory.listFiles().orEmpty()
                .filter { candidate ->
                    candidate.isDirectory && candidate.name.startsWith(prefix) &&
                        candidate.name.length > prefix.length &&
                        candidate.name.removePrefix(prefix).all { it in '0'..'9' }
                }
                .sortedByDescending { it.name.removePrefix(prefix).toIntOrNull() ?: -1 }
        }
        for (slotDir in candidates) {
            try {
                verificationHook("find")
                val manifest = HotpatchVerifier.validateSlot(
                    slotDir.toPath(),
                    app.toPath(),
                    base,
                    safeTag,
                    expectedBuild,
                    publicKeyBase64,
                )
                if (manifest.build() <= minimumBuild) continue
                return HotpatchReady(safeTag, manifest.build(), slotDir)
            } catch (_: Exception) {
                // Keep looking: a stale or partially cleaned candidate must not hide a newer valid one.
            }
        }
        return null
    }

    /**
     * Verifies and stages a downloaded standard ZIP. The archive is checked
     * for unexpected/duplicate entries and path escapes, the raw manifest is
     * authenticated before parsing, and every patch/base jar is hash-checked.
     * The archive is always removed; staging never changes active.properties.
     */
    fun prepareDownloadedPatch(
        archive: File,
        expectedTag: String,
        expectedBuild: Int? = null,
    ): HotpatchPrepareResult {
        if (!trustUsable) {
            archive.delete()
            return HotpatchPrepareResult.Rejected("trust_not_configured")
        }
        val app = appDir ?: return HotpatchPrepareResult.Rejected("not_bootstrapped")
        val base = baseManifest ?: return HotpatchPrepareResult.Rejected("base_manifest_missing")
        val safeTag = validateTagOrNull(expectedTag) ?: return HotpatchPrepareResult.Rejected("invalid_tag")
        if (!archive.isFile || archive.length() <= 0L || archive.length() > MAX_ARCHIVE_BYTES) {
            archive.delete()
            return HotpatchPrepareResult.Rejected("invalid_archive")
        }
        var staging: File? = null
        var moved = false
        try {
            ZipFile(archive).use { zip ->
                val entries = linkedMapOf<String, ZipEntry>()
                val enumeration = zip.entries()
                while (enumeration.hasMoreElements()) {
                    val entry = enumeration.nextElement()
                    val name = entry.name
                    if (entry.isDirectory || name.contains('\\') || name.contains("..") ||
                        entries.put(name, entry) != null || entries.size > MAX_ZIP_ENTRIES) {
                        return HotpatchPrepareResult.Rejected("invalid_zip_entry")
                    }
                }
                val manifestEntry = entries["manifest.txt"]
                    ?: return HotpatchPrepareResult.Rejected("manifest_missing")
                val signatureEntry = entries["manifest.sig"]
                    ?: return HotpatchPrepareResult.Rejected("signature_missing")
                if (manifestEntry.size > HotpatchManifestCodec.MAX_MANIFEST_BYTES ||
                    signatureEntry.size > HotpatchManifestCodec.SIGNATURE_BYTES
                ) {
                    return HotpatchPrepareResult.Rejected("metadata_too_large")
                }
                val manifestBytes = readBounded(zip, manifestEntry, HotpatchManifestCodec.MAX_MANIFEST_BYTES)
                    ?: return HotpatchPrepareResult.Rejected("manifest_too_large")
                val signature = readBounded(zip, signatureEntry, HotpatchManifestCodec.SIGNATURE_BYTES)
                    ?: return HotpatchPrepareResult.Rejected("signature_invalid")
                verificationHook("prepare")
                if (signature.size != HotpatchManifestCodec.SIGNATURE_BYTES ||
                    !HotpatchManifestCodec.verifyManifestSignature(manifestBytes, signature, publicKeyBase64)
                ) {
                    return HotpatchPrepareResult.Rejected(HotpatchManifestCodec.FAILURE_REASON_SIGNATURE)
                }
                val manifest = try {
                    HotpatchManifestCodec.parseManifest(manifestBytes)
                } catch (_: IllegalArgumentException) {
                    return HotpatchPrepareResult.Rejected("invalid_manifest")
                }
                if (manifest.tag() != safeTag) return HotpatchPrepareResult.Rejected("tag_mismatch")
                // The signed manifest must be newer than both the installed base
                // and whatever hotpatch build is currently running. This prevents
                // same-build re-downloads and downgrades within one release tag.
                if (manifest.build() <= maxOf(base.build(), effectiveRunningBuild())) {
                    return HotpatchPrepareResult.Rejected("build_not_newer")
                }
                if (expectedBuild != null && manifest.build() != expectedBuild) {
                    return HotpatchPrepareResult.Rejected("build_mismatch")
                }
                val slotName = slotNameFor(safeTag, manifest.build())
                    ?: return HotpatchPrepareResult.Rejected("invalid_slot_name")
                if (manifest.mainClass() != base.mainClass()) {
                    return HotpatchPrepareResult.Rejected("main_class_mismatch")
                }
                if (manifest.runtimeFingerprint() != base.runtimeFingerprint()) {
                    return HotpatchPrepareResult.Rejected(HotpatchManifestCodec.FAILURE_REASON_RUNTIME)
                }
                val patchEntries = manifest.patchEntries()
                if (patchEntries.isEmpty()) return HotpatchPrepareResult.Rejected("empty_patch")
                val expectedEntries = linkedSetOf("manifest.txt", "manifest.sig")
                patchEntries.forEach { expectedEntries.add("jars/${it.name()}") }
                if (entries.keys != expectedEntries) {
                    return HotpatchPrepareResult.Rejected("unexpected_or_missing_entries")
                }

                val stagingRoot = Files.createDirectories(stagingDirectory.toPath())
                staging = Files.createTempDirectory(stagingRoot, "prepare-").toFile()
                val jars = File(staging, "jars").apply { mkdirs() }
                File(staging, "manifest.txt").writeBytes(manifestBytes)
                File(staging, "manifest.sig").writeBytes(signature)
                var extractedTotal = 0L
                for (patch in patchEntries) {
                    val zipEntry = entries.getValue("jars/${patch.name()}")
                    if (zipEntry.size >= 0 && zipEntry.size != patch.size()) {
                        return HotpatchPrepareResult.Rejected("jar_size_mismatch")
                    }
                    val remaining = MAX_EXTRACTED_BYTES - extractedTotal
                    val written = extractBounded(zip, zipEntry, File(jars, patch.name()), patch.size(), remaining)
                        ?: return HotpatchPrepareResult.Rejected("archive_too_large")
                    extractedTotal += written
                }
                try {
                    HotpatchVerifier.validateEntries(staging.toPath(), app.toPath(), manifest)
                } catch (_: HotpatchVerifier.VerificationException) {
                    return HotpatchPrepareResult.Rejected("jar_hash_mismatch")
                }

                Files.createDirectories(slotsDirectory.toPath())
                val destination = File(slotsDirectory, slotName)
                if (destination.exists()) {
                    val existing = findReadySlot(safeTag, manifest.build())
                    if (existing != null) {
                        return HotpatchPrepareResult.Ready(existing)
                    }
                    val currentlyActive = runCatching {
                        HotpatchManifestCodec.readActiveState(activeFile.toPath()).activeSlot()
                    }.getOrNull()
                    if (currentlyActive == slotName) {
                        return HotpatchPrepareResult.Rejected("slot_in_use")
                    }
                    try {
                        HotpatchVerifier.deleteRecursively(destination.toPath())
                    } catch (_: IOException) {
                        return HotpatchPrepareResult.Rejected("slot_in_use")
                    }
                }
                try {
                    Files.move(staging.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(staging.toPath(), destination.toPath())
                } catch (_: FileAlreadyExistsException) {
                    val existing = findReadySlot(safeTag, manifest.build())
                        ?: return HotpatchPrepareResult.Rejected("slot_exists")
                    return HotpatchPrepareResult.Ready(existing)
                }
                moved = true
                return HotpatchPrepareResult.Ready(HotpatchReady(safeTag, manifest.build(), destination))
            }
        } catch (_: Exception) {
            return HotpatchPrepareResult.Rejected("archive_invalid")
        } finally {
            val leftover = staging
            if (!moved && leftover != null) {
                runCatching { HotpatchVerifier.deleteRecursively(leftover.toPath()) }
            }
            runCatching { archive.delete() }
        }
    }

    /**
     * Re-validates the staged slot, atomically switches active.properties and
     * starts the installed jpackage launcher with --bjtu-wait-pid. The caller
     * is responsible for invoking the normal exit path after Started.
     */
    fun activateAndRestart(tag: String, expectedBuild: Int? = null): HotpatchRestartResult {
        if (!trustUsable) return HotpatchRestartResult.Failed("当前构建未配置有效的更新信任配置，请使用完整安装包更新。")
        if (!supported) return HotpatchRestartResult.Failed("当前安装不是支持增量更新的引导版本。")
        val app = appDir ?: return HotpatchRestartResult.Failed("增量更新目录不可用。")
        val base = baseManifest ?: return HotpatchRestartResult.Failed("基座清单不可用。")
        val installed = installedApp ?: return HotpatchRestartResult.Failed("当前不是安装版，无法应用增量更新。")
        val safeTag = validateTagOrNull(tag) ?: return HotpatchRestartResult.Failed("无法识别这个版本的发行标签。")
        val slotDir = if (expectedBuild != null) {
            val slotName = slotNameFor(safeTag, expectedBuild)
                ?: return HotpatchRestartResult.Failed("增量更新校验失败，已保留当前版本。请重新下载更新。")
            File(slotsDirectory, slotName)
        } else {
            findReadySlot(safeTag, null)?.slotDirectory
                ?: return HotpatchRestartResult.Failed("增量更新校验失败，已保留当前版本。请重新下载更新。")
        }
        val manifest = try {
            verificationHook("activate")
            HotpatchVerifier.validateSlot(
                slotDir.toPath(), app.toPath(), base, safeTag, expectedBuild, publicKeyBase64,
            )
        } catch (_: Exception) {
            return HotpatchRestartResult.Failed("增量更新校验失败，已保留当前版本。请重新下载更新。")
        }
        if (manifest.build() <= maxOf(base.build(), effectiveRunningBuild())) {
            return HotpatchRestartResult.Failed("增量更新校验失败，已保留当前版本。请重新下载更新。")
        }
        val slotName = slotDir.name

        var originalState: HotpatchManifestCodec.ActiveState? = null
        try {
            withStateLock {
                val current = runCatching { HotpatchManifestCodec.readActiveState(activeFile.toPath()) }
                    .getOrNull() ?: HotpatchManifestCodec.ActiveState.empty()
                originalState = current
                val previous = when {
                    current.activeSlot().isNotEmpty() && current.activeSlot() != slotName -> current.activeSlot()
                    else -> current.previousSlot()
                }.takeIf { it.isNotEmpty() && it != slotName }.orEmpty()
                HotpatchManifestCodec.writeActiveStateAtomically(
                    activeFile.toPath(),
                    HotpatchManifestCodec.ActiveState(slotName, previous, 0),
                )
            }
        } catch (_: Exception) {
            return HotpatchRestartResult.Failed("无法写入增量更新状态，请检查磁盘权限后重试。")
        }

        return try {
            launchReplacement(installed, processId)
            HotpatchRestartResult.Started
        } catch (_: Exception) {
            runCatching {
                withStateLock {
                    val original = originalState
                    if (original == null || original.activeSlot().isEmpty()) {
                        Files.deleteIfExists(activeFile.toPath())
                    } else {
                        HotpatchManifestCodec.writeActiveStateAtomically(activeFile.toPath(), original)
                    }
                }
            }
            HotpatchRestartResult.Failed("无法启动新版本，已保留当前运行版本。请重试。")
        }
    }

    private inline fun <T> withStateLock(block: () -> T): T {
        Files.createDirectories(hotpatchDirectory.toPath())
        val lockFile = File(hotpatchDirectory, ".bootstrap.lock").toPath()
        FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
            channel.lock().use { return block() }
        }
    }

    private fun readBounded(zip: ZipFile, entry: ZipEntry, limit: Int): ByteArray? {
        val output = java.io.ByteArrayOutputStream()
        zip.getInputStream(entry).use { input ->
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > limit) return null
                output.write(buffer, 0, read)
            }
        }
        return output.toByteArray()
    }

    private fun extractBounded(
        zip: ZipFile,
        entry: ZipEntry,
        destination: File,
        expectedSize: Long,
        remainingTotal: Long,
    ): Long? {
        if (remainingTotal < 0) return null
        var total = 0L
        zip.getInputStream(entry).use { input ->
            Files.newOutputStream(
                destination.toPath(),
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE,
            ).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > expectedSize || total > remainingTotal || total > MAX_JAR_BYTES) return null
                    output.write(buffer, 0, read)
                }
            }
        }
        return if (total == expectedSize) total else null
    }

    private fun validateTagOrNull(tag: String): String? = try {
        HotpatchManifestCodec.validateSlotName(tag)
        tag
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun slotNameFor(tag: String, build: Int): String? = try {
        HotpatchManifestCodec.slotDirectoryName(tag, build)
    } catch (_: IllegalArgumentException) {
        null
    }

    /**
     * Build floor for accepting updates: the running application's compiled
     * build, raised to the signed build of the currently active slot when the
     * process was launched through the hotpatch bootstrap.
     */
    internal fun effectiveRunningBuild(): Int {
        val configured = currentRunningBuild
        val activeSlot = runCatching {
            HotpatchManifestCodec.readActiveState(activeFile.toPath()).activeSlot()
        }.getOrNull()
        if (activeSlot.isNullOrEmpty()) return configured
        val activeBuild = runCatching {
            val manifest = HotpatchVerifier.readAndVerifySignedManifest(
                File(slotsDirectory, activeSlot).toPath(),
                publicKeyBase64,
            )
            val expectedSlot = HotpatchManifestCodec.slotDirectoryName(manifest.tag(), manifest.build())
            if (expectedSlot == activeSlot) manifest.build() else 0
        }.getOrDefault(0)
        return maxOf(configured, activeBuild)
    }

    companion object {
        const val RUNTIME_FINGERPRINT_PROPERTY = "bjtu.windows.runtime.fingerprint"
        private const val HOTPATCH_DIR_PROPERTY = "bjtu.windows.hotpatch.dir"
        private const val HOTPATCH_SLOT_PROPERTY = "bjtu.windows.hotpatch.slot"
        private const val APP_DIR_PROPERTY = "bjtu.windows.app.dir"
        private const val MAX_ARCHIVE_BYTES = 100_000_000L
        private const val MAX_EXTRACTED_BYTES = 256L * 1024 * 1024
        private const val MAX_JAR_BYTES = 128L * 1024 * 1024
        private const val MAX_ZIP_ENTRIES = HotpatchManifestCodec.MAX_ENTRIES + 8

        private fun defaultBootstrapAppDir(): File? =
            System.getProperty(APP_DIR_PROPERTY)?.takeIf { it.isNotBlank() }?.let(::File)

        /** Only a GUI that reached its own window may clear earlier startup failures. */
        @JvmStatic
        fun markCurrentBootHealthy() {
            val hotpatchDir = currentHotpatchDirectory() ?: return
            val slot = System.getProperty(HOTPATCH_SLOT_PROPERTY) ?: return
            if (!finishBootAttempt(hotpatchDir, slot, windowOpened = true)) return
            val appDir = defaultBootstrapAppDir()
            val publicKey = HotpatchManifestCodec.DEFAULT_PUBLIC_KEY_BASE64
            Thread({
                runCatching { cleanupObsoleteSlots(hotpatchDir, appDir, publicKey) }
            }, "bjtu-hotpatch-cleanup").apply {
                isDaemon = true
                start()
            }
        }

        fun cancelWindowLaunchAttempt() {
            val hotpatchDir = currentHotpatchDirectory() ?: return
            val slot = System.getProperty(HOTPATCH_SLOT_PROPERTY) ?: return
            finishBootAttempt(hotpatchDir, slot, windowOpened = false)
        }

        private fun currentHotpatchDirectory(): File? =
            System.getProperty(HOTPATCH_DIR_PROPERTY)?.takeIf { it.isNotBlank() }?.let(::File)

        /** Deterministic variant used by tests; resets and collects synchronously. */
        internal fun markCurrentBootHealthy(
            hotpatchDir: File,
            slot: String,
            appDir: File? = null,
            publicKeyBase64: String = HotpatchManifestCodec.DEFAULT_PUBLIC_KEY_BASE64,
        ) {
            if (finishBootAttempt(hotpatchDir, slot, windowOpened = true)) {
                cleanupObsoleteSlots(hotpatchDir, appDir, publicKeyBase64)
            }
        }

        internal fun finishBootAttempt(hotpatchDir: File, slot: String, windowOpened: Boolean): Boolean {
            val activeFile = File(hotpatchDir, "active.properties")
            if (!activeFile.isFile) return false
            return try {
                val lockFile = File(hotpatchDir, ".bootstrap.lock").toPath()
                FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
                    channel.lock().use {
                        val state = HotpatchManifestCodec.readActiveState(activeFile.toPath())
                        if (slot.isEmpty() || state.activeSlot() != slot) return false
                        if (state.bootAttempts() != 0) {
                            val attempts = if (windowOpened) 0 else state.bootAttempts() - 1
                            HotpatchManifestCodec.writeActiveStateAtomically(
                                activeFile.toPath(),
                                HotpatchManifestCodec.ActiveState(slot, state.previousSlot(), attempts),
                            )
                        }
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        /**
         * Removes old/abandoned slot directories on a healthy start while
         * distinguishing them from a downloaded patch that is still waiting
         * for the user to restart into it. A slot is preserved only when it is
         * a complete, signed slot for the same base/runtime whose build is
         * strictly newer than both the base and the currently active slot.
         */
        private fun cleanupObsoleteSlots(hotpatchDir: File, appDir: File?, publicKeyBase64: String) {
            val activeFile = File(hotpatchDir, "active.properties")
            val state = runCatching { HotpatchManifestCodec.readActiveState(activeFile.toPath()) }.getOrNull()
            val activeSlot = state?.activeSlot()?.takeIf { it.isNotEmpty() }
            val previousSlot = state?.previousSlot()?.takeIf { it.isNotEmpty() }
            val keep = setOfNotNull(activeSlot, previousSlot)
            val slotsDir = File(hotpatchDir, "slots")
            val children = slotsDir.listFiles().orEmpty()
            if (children.isEmpty()) return
            val baseManifest = appDir?.takeIf { it.isDirectory }?.let { app ->
                runCatching {
                    val bytes = HotpatchManifestCodec.readBoundedRegularFile(
                        File(app, "base-manifest.txt").toPath(),
                        HotpatchManifestCodec.MAX_MANIFEST_BYTES,
                    )
                    val manifest = HotpatchManifestCodec.parseManifest(bytes)
                    require(manifest.entries().all { !it.isPatch() }) { "base manifest contains patch entries" }
                    manifest
                }.getOrNull()
            }
            val trustUsable = HotpatchManifestCodec.isUsableHotpatchPublicKey(publicKeyBase64)
            val activeBuild = if (activeSlot != null && appDir != null && baseManifest != null && trustUsable) {
                runCatching {
                    val manifest = HotpatchVerifier.readAndVerifySignedManifest(
                        File(slotsDir, activeSlot).toPath(),
                        publicKeyBase64,
                    )
                    if (manifest.build() > baseManifest.build()) manifest.build() else 0
                }.getOrDefault(0)
            } else {
                0
            }
            for (child in children) {
                if (child.name in keep) continue
                val preservePending = appDir != null && baseManifest != null && trustUsable && child.isDirectory &&
                    HotpatchVerifier.isValidFutureSlot(
                        child.toPath(),
                        appDir.toPath(),
                        baseManifest,
                        activeBuild,
                        publicKeyBase64,
                    )
                if (preservePending) continue
                runCatching { HotpatchVerifier.deleteRecursively(child.toPath()) }
            }
        }
    }
}
