package team.bjtuss.bjtuselfservice.windows.update

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource

internal fun setupFixture() = ByteArray(128).apply {
    this[0] = 0x4d
    this[1] = 0x5a
    this[60] = 64
    this[64] = 0x50
    this[65] = 0x45
    this[68] = 0x64
    this[69] = 0x86.toByte()
    this[86] = 2
    this[88] = 0x0b
    this[89] = 2
}

class WindowsSetupUpdaterTest {
    private val msiMagic = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte(),
    )

    private fun withTempDirectory(block: (File) -> Unit) {
        val directory = Files.createTempDirectory("bjtu-windows-updater-test").toFile()
        try {
            block(directory)
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun writeMsi(file: File, header: ByteArray = msiMagic) {
        file.parentFile?.mkdirs()
        file.writeBytes(header + ByteArray(64) { it.toByte() })
    }

    @Test
    fun msiMagicValidationRejectsEmptyShortAndForeignFiles() {
        withTempDirectory { root ->
            val valid = File(root, "valid.msi")
            writeMsi(valid)
            assertTrue(isValidMsiFile(valid))

            val exactMagic = File(root, "magic-only.msi")
            exactMagic.writeBytes(msiMagic)
            assertTrue(isValidMsiFile(exactMagic))

            val wrongMagic = File(root, "wrong.msi")
            writeMsi(wrongMagic, byteArrayOf(0x4D, 0x5A, 0x90.toByte(), 0x00, 0x03, 0x00, 0x00, 0x00))
            assertFalse(isValidMsiFile(wrongMagic))

            val empty = File(root, "empty.msi")
            empty.writeBytes(ByteArray(0))
            assertFalse(isValidMsiFile(empty))

            val short = File(root, "short.msi")
            short.writeBytes(byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte()))
            assertFalse(isValidMsiFile(short))

            val text = File(root, "text.msi")
            text.writeText("not an installer")
            assertFalse(isValidMsiFile(text))

            assertFalse(isValidMsiFile(File(root, "missing.msi")))
            assertTrue(hasMsiMagic(msiMagic))
            assertFalse(hasMsiMagic(ByteArray(4)))
        }
    }

    @Test
    fun installedFormDetectionRequiresPackagedExe() {
        assertNull(detectInstalledWindowsApp(appPath = null))
        assertNull(detectInstalledWindowsApp(appPath = "  "))
        withTempDirectory { root ->
            val installDirectory = File(root, "Program Files/交大自由行 KMP").apply { mkdirs() }
            val executable = File(installDirectory, "交大自由行 KMP.exe").apply { writeBytes(byteArrayOf(1)) }
            val installed = assertNotNull(detectInstalledWindowsApp(appPath = executable.absolutePath))
            assertEquals(executable.absoluteFile, installed.executable)
            assertEquals(installDirectory.absoluteFile, installed.installDirectory)

            assertNull(detectInstalledWindowsApp(appPath = File(installDirectory, "missing.exe").absolutePath))
            val jar = File(installDirectory, "launcher.jar").apply { writeBytes(byteArrayOf(1)) }
            assertNull(detectInstalledWindowsApp(appPath = jar.absolutePath))
            val javaExe = File(installDirectory, "java.exe").apply { writeBytes(byteArrayOf(1)) }
            assertNull(detectInstalledWindowsApp(appPath = javaExe.absolutePath))

            // 英文系统（CP1252）下 jpackage.app-path 中的中文会被替换为 `?`，应回退到进程 UTF-16 路径。
            val mangledPath = "${installDirectory.absolutePath}\\????? KMP.exe"
            val recovered = assertNotNull(
                detectInstalledWindowsApp(
                    appPath = mangledPath,
                    processExecutable = { executable.absolutePath },
                ),
            )
            assertEquals(executable.absoluteFile, recovered.executable)
            assertEquals(installDirectory.absoluteFile, recovered.installDirectory)
            // 非法的 missing.exe 不含 `?` 时绝不误回退。
            assertNull(
                detectInstalledWindowsApp(
                    appPath = File(installDirectory, "missing.exe").absolutePath,
                    processExecutable = { executable.absolutePath },
                ),
            )
            // 回退路径若为 java.exe 同样拒绝。
            assertNull(
                detectInstalledWindowsApp(
                    appPath = mangledPath,
                    processExecutable = { javaExe.absolutePath },
                ),
            )

            assertFalse(
                WindowsSetupUpdater(
                    app = null,
                    updateDirectory = File(root, "updates"),
                    launchMonitorScript = {},
                ).supported,
            )
            assertTrue(
                WindowsSetupUpdater(
                    app = InstalledWindowsApp(executable, installDirectory),
                    updateDirectory = File(root, "updates"),
                    launchMonitorScript = {},
                ).supported,
            )
        }
    }

    @Test
    fun scriptPreservesChineseAndSpacePathsAndEscapesQuotes() {
        assertEquals("'C:\\Users\\张三\\更新 包\\app-Setup.exe'", escapePowerShellLiteral("C:\\Users\\张三\\更新 包\\app-Setup.exe"))
        assertEquals("'C:\\Users\\O''Brien\\更新 ''包''\\app-Setup.exe'", escapePowerShellLiteral("C:\\Users\\O'Brien\\更新 '包'\\app-Setup.exe"))

        val request = InstallMonitorRequest(
            parentProcessId = 4321,
            setup = File("C:\\Users\\张三\\AppData\\Local\\Temp\\更新 缓存\\交大自由行 KMP v2.0.5 (x64)-Setup.exe"),
            appExecutable = File("C:\\Program Files\\交大自由行 KMP\\交大自由行 KMP.exe"),
            installDirectory = File("C:\\Program Files\\交大自由行 KMP"),
            failureMarker = File("C:\\Users\\张三\\AppData\\Local\\BJTUselfServiceKMP\\app-updates\\install-failed"),
            scriptPath = File("C:\\Users\\张三\\AppData\\Local\\BJTUselfServiceKMP\\app-updates\\install-4321.ps1"),
            releaseTag = "v2.0.5-KMP",
            expectedDigest = "sha256:" + "a".repeat(64),
        )
        val script = buildInstallMonitorScript(request)
        assertTrue("Get-FileHash -InputStream" in script)
        assertTrue(script.indexOf("Get-FileHash") < script.indexOf("Start-Process -FilePath \$setupPath"))
        assertTrue("Write-InstallFailure 'installer_invalid'" in script)
        assertTrue(script.contains("\$parentProcessId = 4321"))
        assertTrue(script.contains("\$setupPath = 'C:\\Users\\张三\\AppData\\Local\\Temp\\更新 缓存\\交大自由行 KMP v2.0.5 (x64)-Setup.exe'"))
        assertTrue(script.contains("\$appExecutable = 'C:\\Program Files\\交大自由行 KMP\\交大自由行 KMP.exe'"))
        assertTrue(script.contains("\$installDirectory = 'C:\\Program Files\\交大自由行 KMP'"))
        assertTrue(script.contains("\$failureMarker = 'C:\\Users\\张三\\AppData\\Local\\BJTUselfServiceKMP\\app-updates\\install-failed'"))
        assertTrue(script.contains("\$scriptPath = 'C:\\Users\\张三\\AppData\\Local\\BJTUselfServiceKMP\\app-updates\\install-4321.ps1'"))
        assertTrue(script.contains("\$releaseTag = 'v2.0.5-KMP'"))
        assertFalse(script.contains("\$ ErrorActionPreference"))
        assertTrue(script.contains("\$ErrorActionPreference = 'Stop'"))
        assertTrue(script.contains("Start-Process -FilePath \$setupPath -Wait -PassThru"))
        assertFalse(script.contains("msiexec.exe"))
        assertFalse(script.contains("-Verb RunAs"))
        assertTrue(script.contains("\$waitIterations = 200"))
        assertTrue(script.contains("while (\$waited -lt \$waitIterations)"))
        assertTrue(script.contains("Start-Sleep -Milliseconds 100"))
        assertTrue(script.contains("Get-Process -Id \$parentProcessId"))
        assertTrue(script.contains("Win32Exception"))
        assertTrue(script.contains("elevation_cancelled"))
        assertTrue(script.contains("setup_exit_"))
        assertTrue(script.contains("\$exitCode -eq 0 -or \$exitCode -eq 3010"))
        assertTrue(script.contains("Remove-Item -LiteralPath \$failureMarker"))
        assertTrue(script.contains("Start-Process -FilePath \$appExecutable -WorkingDirectory \$installDirectory"))
        assertTrue(script.contains("Remove-Item -LiteralPath \$scriptPath -Force -ErrorAction SilentlyContinue"))
        assertTrue(script.contains("\$text = \"tag=\$releaseTag`nreason=\$reason`n\""))

        val quoted = buildInstallMonitorScript(
            request.copy(
                setup = File("C:\\Users\\O'Brien\\更新 '包'\\app-Setup.exe"),
                releaseTag = "v2.0.5-KMP",
            ),
        )
        assertTrue(quoted.contains("\$setupPath = 'C:\\Users\\O''Brien\\更新 ''包''\\app-Setup.exe'"))
    }

    @Test
    fun writePowerShellScriptWritesUtf8Bom() {
        withTempDirectory { root ->
            val scriptFile = File(root, "更新 目录/install.ps1")
            val content = "\$releaseTag = 'v2.0.5-KMP'\nWrite-Output '交大自由行 KMP'\n"
            writePowerShellScript(scriptFile, content)
            val bytes = scriptFile.readBytes()
            assertTrue(bytes.size > 3)
            assertEquals(0xEF.toByte(), bytes[0])
            assertEquals(0xBB.toByte(), bytes[1])
            assertEquals(0xBF.toByte(), bytes[2])
            assertEquals(content, bytes.copyOfRange(3, bytes.size).toString(Charsets.UTF_8))
        }
    }

    @Test
    fun startInstallValidatesInputsAndWritesBomScript() {
        withTempDirectory { root ->
            val installDirectory = File(root, "Program Files/交大自由行 KMP").apply { mkdirs() }
            val executable = File(installDirectory, "交大自由行 KMP.exe").apply { writeBytes(byteArrayOf(1)) }
            val updates = File(root, "updates")
            val validSetup = File(root, "更新 包/valid-Setup.exe")
            writeSetup(validSetup)
            val digest = "sha256:" + java.security.MessageDigest.getInstance("SHA-256")
                .digest(validSetup.readBytes()).joinToString("") { "%02x".format(it) }
            val invalidSetup = File(root, "invalid-Setup.exe").apply { writeText("not an msi") }

            val unsupported = WindowsSetupUpdater(
                app = null,
                updateDirectory = File(root, "unsupported"),
                launchMonitorScript = {},
            )
            val unsupportedResult = unsupported.startInstall("v2.0.5-KMP", validSetup, digest)
            assertIs<WindowsSetupUpdater.InstallResult.Failed>(unsupportedResult)

            var launched: File? = null
            val updater = WindowsSetupUpdater(
                app = InstalledWindowsApp(executable, installDirectory),
                updateDirectory = updates,
                currentVersion = "2.0.4-Expressive",
                currentBuild = 49,
                processId = 777,
                launchMonitorScript = { launched = it },
            )
            assertIs<WindowsSetupUpdater.InstallResult.Failed>(updater.startInstall("v2.0.5-KMP", invalidSetup, digest))
            assertIs<WindowsSetupUpdater.InstallResult.Failed>(updater.startInstall("bad tag", validSetup, digest))
            assertNull(launched)
            assertFalse(File(updates, "install-777.ps1").exists())
            assertFalse(installFailedMarkerFile(updates).exists())

            assertIs<WindowsSetupUpdater.InstallResult.Failed>(updater.startInstall("v2.0.5-KMP", validSetup, null))
            val bytesBefore = validSetup.readBytes()
            validSetup.writeBytes(bytesBefore.copyOf().apply { this[lastIndex] = 42 })
            val rejected = updater.startInstall("v2.0.5-KMP", validSetup, digest)
            assertFalse(assertIs<WindowsSetupUpdater.InstallResult.Failed>(rejected).retryInstall)
            assertNull(launched)
            validSetup.writeBytes(bytesBefore)
            val started = updater.startInstall("v2.0.5-KMP", validSetup, digest)
            assertIs<WindowsSetupUpdater.InstallResult.Started>(started)
            val script = assertNotNull(launched)
            assertEquals(File(updates, "install-777.ps1").absolutePath, script.absolutePath)
            val bytes = script.readBytes()
            assertTrue(bytes.size > 3)
            assertEquals(0xEF.toByte(), bytes[0])
            assertEquals(0xBB.toByte(), bytes[1])
            assertEquals(0xBF.toByte(), bytes[2])
            val text = bytes.copyOfRange(3, bytes.size).toString(Charsets.UTF_8)
            assertTrue(text.contains(validSetup.absolutePath))
            assertTrue(text.contains(executable.absolutePath))
            assertTrue(text.contains(installDirectory.absolutePath))
            assertFalse(installFailedMarkerFile(updates).exists())

            val failing = WindowsSetupUpdater(
                app = InstalledWindowsApp(executable, installDirectory),
                updateDirectory = updates,
                processId = 888,
                launchMonitorScript = { throw IOException("boom") },
            )
            val failed = failing.startInstall("v2.0.5-KMP", validSetup, digest)
            assertTrue(assertIs<WindowsSetupUpdater.InstallResult.Failed>(failed).retryInstall)
            assertTrue(validSetup.isFile)
            assertFalse(File(updates, "install-888.ps1").exists())
        }
    }

    @Test
    fun installFailedMarkerRoundTripAndSettleClearsIt() {
        withTempDirectory { root ->
            val updates = File(root, "updates")
            assertNull(readInstallFailure(updates))

            val failure = InstallFailure("v2.0.5-KMP", "elevation_cancelled")
            writeInstallFailure(updates, failure)
            val marker = installFailedMarkerFile(updates)
            assertTrue(marker.isFile)
            assertEquals("install-failed", marker.name)
            assertEquals(failure, readInstallFailure(updates))
            assertTrue(failure.userMessage().contains("管理员"))
            assertTrue(failure.userMessage().contains("取消"))

            val bootCrash = InstallFailure("v2.0.6-KMP", "hotpatch_boot_crash")
            assertTrue(bootCrash.userMessage().contains("回退"))
            val badSignature = InstallFailure("v2.0.6-KMP", "hotpatch_signature_invalid")
            assertTrue(badSignature.userMessage().contains("签名"))
            assertTrue(badSignature.userMessage().contains("回退"))

            // PowerShell 脚本写入的 UTF-8 标记文件可能带 BOM。
            marker.writeBytes(
                byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
                    "tag=v2.0.6-KMP\nreason=msi_exit_1603\n".encodeToByteArray(),
            )
            val fromScript = assertNotNull(readInstallFailure(updates))
            assertEquals(InstallFailure("v2.0.6-KMP", "msi_exit_1603"), fromScript)
            assertTrue(fromScript.userMessage().contains("1603"))
            assertTrue(fromScript.userMessage().contains("安装"))

            writeInstallFailure(updates, InstallFailure("v2.0.5-KMP", "msi_exit_5\nbad"))
            assertEquals(InstallFailure("v2.0.5-KMP", "msi_exit_5 bad"), readInstallFailure(updates))

            writeInstallFailure(updates, failure)
            val updater = WindowsSetupUpdater(
                app = null,
                updateDirectory = updates,
                currentVersion = "2.0.4-Expressive",
                currentBuild = 49,
                launchMonitorScript = {},
            )
            val settlement = updater.settleUpdateDownloads()
            assertEquals(failure, settlement.failure)
            assertFalse(marker.exists())
            assertNull(settlement.ready)
        }
    }

    @Test
    fun settleKeepsReadyWhenVersionMatchesAndDeletesAcrossVersionChanges() {
        withTempDirectory { root ->
            val readyDirName = "ready"
            val tag = "v9.0.0-KMP"

            // 同版本同 Build：读取并保留 ready 文件。
            val sameUpdates = File(root, "same")
            val oldUpdater = WindowsSetupUpdater(
                app = null,
                updateDirectory = sameUpdates,
                currentVersion = "2.0.4-Expressive",
                currentBuild = 49,
                launchMonitorScript = {},
            )
            writeSetup(File(sameUpdates, "$readyDirName/$tag-Setup.exe"))
            writeSetup(File(sameUpdates, "$readyDirName/older-Setup.exe"))
            writeMsi(File(sameUpdates, "$readyDirName/$tag.msi"))
            assertTrue(oldUpdater.recordReadyInstaller(tag, UpdateSource.GITEE))
            // recordReadyInstaller 清理其它旧 msi，只留下当前 tag。
            assertFalse(File(sameUpdates, "$readyDirName/older-Setup.exe").exists())
            assertFalse(File(sameUpdates, "$readyDirName/$tag.msi").exists())
            val sameUpdater = WindowsSetupUpdater(
                app = null,
                updateDirectory = sameUpdates,
                currentVersion = "2.0.4-Expressive",
                currentBuild = 49,
                launchMonitorScript = {},
            )
            val sameSettlement = sameUpdater.settleUpdateDownloads()
            assertEquals(ReadyInstallerState(tag, UpdateSource.GITEE, "2.0.4-Expressive", 49), sameSettlement.ready)
            assertTrue(File(sameUpdates, "$readyDirName/$tag-Setup.exe").isFile)

            // 版本号变化：删除旧 ready/*-Setup.exe 与状态文件。
            val versionUpdates = File(root, "version-changed")
            val versionOld = WindowsSetupUpdater(
                app = null,
                updateDirectory = versionUpdates,
                currentVersion = "2.0.4-Expressive",
                currentBuild = 49,
                launchMonitorScript = {},
            )
            writeSetup(File(versionUpdates, "$readyDirName/$tag-Setup.exe"))
            assertTrue(versionOld.recordReadyInstaller(tag, UpdateSource.GITHUB))
            // 额外遗留的另一个 msi 也应一并清理。
            writeSetup(File(versionUpdates, "$readyDirName/stale-Setup.exe"))
            val upgraded = WindowsSetupUpdater(
                app = null,
                updateDirectory = versionUpdates,
                currentVersion = "2.0.5-KMP",
                currentBuild = 50,
                launchMonitorScript = {},
            )
            val versionSettlement = upgraded.settleUpdateDownloads()
            assertNull(versionSettlement.ready)
            assertFalse(File(versionUpdates, "$readyDirName/$tag-Setup.exe").exists())
            assertFalse(File(versionUpdates, "$readyDirName/stale-Setup.exe").exists())
            assertFalse(File(versionUpdates, "download-state.properties").exists())

            // Build 变化（即使版本文本一致）：同样清理。
            val buildUpdates = File(root, "build-changed")
            val buildOld = WindowsSetupUpdater(
                app = null,
                updateDirectory = buildUpdates,
                currentVersion = "2.0.4-Expressive",
                currentBuild = 49,
                launchMonitorScript = {},
            )
            writeSetup(File(buildUpdates, "$readyDirName/$tag-Setup.exe"))
            assertTrue(buildOld.recordReadyInstaller(tag, UpdateSource.GITEE))
            val rebuilt = WindowsSetupUpdater(
                app = null,
                updateDirectory = buildUpdates,
                currentVersion = "2.0.4-Expressive",
                currentBuild = 50,
                launchMonitorScript = {},
            )
            assertNull(rebuilt.settleUpdateDownloads().ready)
            assertFalse(File(buildUpdates, "$readyDirName/$tag-Setup.exe").exists())

            // 没有下载状态记录的遗留包：启动时删除。
            val orphanUpdates = File(root, "orphan")
            writeSetup(File(orphanUpdates, "$readyDirName/orphan-Setup.exe"))
            val orphan = WindowsSetupUpdater(
                app = null,
                updateDirectory = orphanUpdates,
                currentVersion = "2.0.4-Expressive",
                currentBuild = 49,
                launchMonitorScript = {},
            )
            assertNull(orphan.settleUpdateDownloads().ready)
            assertFalse(File(orphanUpdates, "$readyDirName/orphan-Setup.exe").exists())
        }
    }

    @Test
    fun onlySetupExecutablesWithX64PeHeadersAreAccepted() {
        withTempDirectory { root ->
            val exe = File(root, "app-Setup.exe")
            writeSetup(exe)
            assertTrue(isValidSetupFile(exe))
            for (invalid in listOf(msiMagic, byteArrayOf(77, 90), setupFixture().apply { this[64] = 0 },
                setupFixture().apply { this[60] = 127 }, setupFixture().apply { this[87] = 32 },
                setupFixture().apply { this[69] = 0 })) {
                exe.writeBytes(invalid)
                assertFalse(isValidSetupFile(exe))
            }
            val other = File(root, "other.exe")
            writeSetup(other)
            assertFalse(isValidSetupFile(other))
        }
    }

    private fun writeSetup(file: File) {
        file.parentFile?.mkdirs()
        file.writeBytes(setupFixture())
    }
}
