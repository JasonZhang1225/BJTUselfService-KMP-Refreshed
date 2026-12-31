package team.bjtuss.bjtuselfservice.windows.update

import com.sun.jna.platform.win32.Shell32
import com.sun.jna.platform.win32.WinUser
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource

private val RELEASE_TAG_PATTERN = Regex("[A-Za-z0-9._-]+")
private val STALE_SCRIPT_PATTERN = Regex("install-\\d+\\.ps1")
private val MSI_MAGIC = byteArrayOf(
    0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
    0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte(),
)

internal data class InstalledWindowsApp(
    val executable: File,
    val installDirectory: File,
)

/**
 * 判断当前进程是否是 jpackage 打包后的安装版 Windows 应用。
 * 只有 `jpackage.app-path` 指向真实存在的 `.exe`（且不是 java/javaw 启动器）时才视为安装版；
 * 源码 `gradlew run` 不设置该属性，自动回退为浏览器下载安装包。
 */
internal fun detectInstalledWindowsApp(
    appPath: String? = System.getProperty("jpackage.app-path"),
    isFile: (File) -> Boolean = { it.isFile },
    isDirectory: (File) -> Boolean = { it.isDirectory },
    processExecutable: () -> String? = { runCatching { ProcessHandle.current().info().command().orElse(null) }.getOrNull() },
): InstalledWindowsApp? {
    val raw = appPath?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    resolvePackagedWindowsApp(raw, isFile, isDirectory)?.let { return it }
    // 非中文系统 ANSI 代码页（如 en-US CP1252）下，jpackage 原生启动器会把中文 exe 名替换为 `?`；
    // 仅当 jpackage.app-path 本身含 `?` 或路径非法时，回退到 Win32 UTF-16 进程镜像路径。
    val mangled = '?' in raw || runCatching { File(raw).toPath() }.isFailure
    if (!mangled) return null
    val fallback = processExecutable()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return resolvePackagedWindowsApp(fallback, isFile, isDirectory)
}

private fun resolvePackagedWindowsApp(
    raw: String,
    isFile: (File) -> Boolean,
    isDirectory: (File) -> Boolean,
): InstalledWindowsApp? {
    if ('?' in raw) return null
    val executable = runCatching { File(raw).also { it.toPath() }.absoluteFile }.getOrNull() ?: return null
    if (!executable.name.endsWith(".exe", ignoreCase = true)) return null
    if (executable.name.equals("java.exe", ignoreCase = true) ||
        executable.name.equals("javaw.exe", ignoreCase = true)
    ) return null
    if (!isFile(executable)) return null
    val directory = executable.parentFile ?: return null
    if (!isDirectory(directory)) return null
    return InstalledWindowsApp(executable, directory)
}

internal fun hasMsiMagic(header: ByteArray): Boolean {
    if (header.size < MSI_MAGIC.size) return false
    return MSI_MAGIC.indices.all { header[it] == MSI_MAGIC[it] }
}

/** MSI 使用 OLE Compound Document 格式，文件头前 8 字节为固定魔数。 */
internal fun isValidMsiFile(file: File): Boolean {
    if (!file.isFile || file.length() < MSI_MAGIC.size) return false
    return runCatching {
        val header = ByteArray(MSI_MAGIC.size)
        val read = file.inputStream().use { it.readNBytes(header, 0, header.size) }
        read == MSI_MAGIC.size && hasMsiMagic(header)
    }.getOrDefault(false)
}

/** Reject MSI, HTML, truncated or non-x64 downloads before launching the Setup executable. */
internal fun isValidSetupFile(file: File): Boolean = runCatching {
    if (!file.isFile || !file.name.endsWith("-Setup.exe") || file.length() < 90) return false
    java.io.RandomAccessFile(file, "r").use { input ->
        if (input.readUnsignedShort() != 0x4d5a) return false
        input.seek(0x3c)
        val offset = Integer.reverseBytes(input.readInt()).toLong()
        if (offset < 64 || offset > input.length() - 26) return false
        input.seek(offset)
        if (input.readInt() != 0x50450000 || input.readUnsignedShort() != 0x6486) return false
        input.seek(offset + 22)
        val flags = java.lang.Short.reverseBytes(input.readShort()).toInt()
        flags and 0x2002 == 2 && input.readUnsignedShort() == 0x0b02
    }
}.getOrDefault(false)

internal data class InstallFailure(val tag: String, val reason: String) {
    fun userMessage(): String = when {
        reason == "hotpatch_boot_crash" ->
            "增量更新启动异常，已自动回退到上一稳定版本。请重新下载更新或选择完整安装包。"
        reason == "hotpatch_signature_invalid" ->
            "增量更新包签名校验失败，已自动回退并移除损坏的更新。请重新下载更新或选择完整安装包。"
        reason == "hotpatch_runtime_mismatch" ->
            "当前安装的底层运行环境已变化，增量更新已自动回退。请重新下载更新或选择完整安装包。"
        reason == "hotpatch_invalid_manifest" || reason == "hotpatch_integrity_failed" ->
            "增量更新包内容不完整，已自动回退。请重新下载更新或选择完整安装包。"
        reason == "elevation_cancelled" ->
            "已取消管理员授权，更新尚未安装。可重试并在系统提示中选择“是”，或选择“下载安装包”手动安装。"
        reason.startsWith("elevation_failed") ->
            "无法启动系统安装程序（需要管理员权限）。可重试或选择“下载安装包”手动安装。"
        reason.startsWith("setup_launch_failed_") -> "无法启动安装程序，请重试或手动下载安装包。"
        reason.startsWith("msi_exit_") || reason.startsWith("setup_exit_") -> {
            val code = reason.substringAfter("_exit_")
            "安装程序未能完成更新（代码 $code）。可重试或选择“下载安装包”手动安装。"
        }
        reason == "installer_missing" -> "更新安装包已不存在，请重新下载后再安装。"
        reason == "installer_invalid" -> "更新安装包校验失败，请重新下载后再安装。"
        else -> "更新安装失败，请重试或选择“下载安装包”手动安装。"
    }
}

internal fun installFailedMarkerFile(updateDirectory: File): File = File(updateDirectory, "install-failed")

internal fun writeInstallFailure(updateDirectory: File, failure: InstallFailure) {
    updateDirectory.mkdirs()
    val marker = installFailedMarkerFile(updateDirectory)
    val tag = failure.tag.replace(Regex("[\\r\\n]+"), " ").trim()
    val reason = failure.reason.replace(Regex("[\\r\\n]+"), " ").trim().ifEmpty { "unknown" }
    val temp = File(updateDirectory, "install-failed.tmp")
    temp.writeText("tag=$tag\nreason=$reason\n", Charsets.UTF_8)
    Files.move(temp.toPath(), marker.toPath(), StandardCopyOption.REPLACE_EXISTING)
}

internal fun readInstallFailure(updateDirectory: File): InstallFailure? {
    val marker = installFailedMarkerFile(updateDirectory)
    if (!marker.isFile) return null
    val text = runCatching { marker.readText(Charsets.UTF_8) }.getOrNull()
        ?.removePrefix("\uFEFF")?.trim().orEmpty()
    if (text.isEmpty()) return InstallFailure("", "unknown")
    var tag = ""
    var reason = ""
    text.lineSequence().forEach { line ->
        when {
            line.startsWith("tag=") && tag.isEmpty() -> tag = line.removePrefix("tag=").trim()
            line.startsWith("reason=") && reason.isEmpty() -> reason = line.removePrefix("reason=").trim()
        }
    }
    if (tag.isEmpty() && reason.isEmpty()) {
        reason = text.lineSequence().firstOrNull()?.trim().orEmpty()
    }
    return InstallFailure(tag, reason.ifEmpty { "unknown" })
}

internal data class ReadyInstallerState(
    val tag: String,
    val source: UpdateSource,
    val baseVersion: String,
    val baseBuild: Int,
    val targetBuild: Int? = null,
    val targetDigest: String? = null,
)

internal data class UpdateSettlement(
    val failure: InstallFailure?,
    val ready: ReadyInstallerState?,
)

private fun matchesSetupDigest(installer: File, expected: String): Boolean = runCatching {
    val sha = java.security.MessageDigest.getInstance("SHA-256")
    installer.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            sha.update(buffer, 0, count)
        }
    }
    val digest = sha.digest().joinToString("") { "%02x".format(it) }
    digest.equals(expected.substringAfter(':'), ignoreCase = true)
}.getOrDefault(false)

internal data class InstallMonitorRequest(
    val parentProcessId: Long,
    val setup: File,
    val appExecutable: File,
    val installDirectory: File,
    val failureMarker: File,
    val scriptPath: File,
    val releaseTag: String,
    val expectedDigest: String,
    val waitTimeoutMillis: Long = 20_000L,
)

internal fun escapePowerShellLiteral(value: String): String = "'" + value.replace("'", "''") + "'"

internal fun writePowerShellScript(script: File, content: String) {
    script.parentFile?.mkdirs()
    val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    script.writeBytes(bom + content.encodeToByteArray())
}

/**
 * 生成由普通用户权限运行的监控脚本：
 * 1. 等待原主程序 PID 退出（最多 [InstallMonitorRequest.waitTimeoutMillis]）；
 * 2. 以当前用户启动 Setup.exe，目录继承和旧版迁移由安装器处理；
 * 3. 安装成功（0 / 3010）后以普通用户身份重新拉起主程序，否则写入 `install-failed` 标记并重新拉起旧版。
 */
internal fun buildInstallMonitorScript(request: InstallMonitorRequest): String {
    val waitIterations = ((request.waitTimeoutMillis + 99) / 100).coerceAtLeast(1)
    require(SETUP_DIGEST_PATTERN.matches(request.expectedDigest))
    val setupLiteral = escapePowerShellLiteral(request.setup.absolutePath)
    val appLiteral = escapePowerShellLiteral(request.appExecutable.absolutePath)
    val directoryLiteral = escapePowerShellLiteral(request.installDirectory.absolutePath)
    val markerLiteral = escapePowerShellLiteral(request.failureMarker.absolutePath)
    val scriptLiteral = escapePowerShellLiteral(request.scriptPath.absolutePath)
    val tagLiteral = escapePowerShellLiteral(request.releaseTag)
    return """
${'$'}ErrorActionPreference = 'Stop'
${'$'}parentProcessId = ${request.parentProcessId}
${'$'}waitIterations = $waitIterations
${'$'}setupPath = $setupLiteral
${'$'}appExecutable = $appLiteral
${'$'}installDirectory = $directoryLiteral
${'$'}failureMarker = $markerLiteral
${'$'}scriptPath = $scriptLiteral
${'$'}releaseTag = $tagLiteral

function Write-InstallFailure([string]${'$'}reason) {
    try {
        ${'$'}text = "tag=${'$'}releaseTag`nreason=${'$'}reason`n"
        [System.IO.File]::WriteAllText(${'$'}failureMarker, ${'$'}text, (New-Object System.Text.UTF8Encoding(${'$'}false)))
    } catch {
    }
}

function Start-AppProcess {
    try {
        Start-Process -FilePath ${'$'}appExecutable -WorkingDirectory ${'$'}installDirectory | Out-Null
    } catch {
    }
}

try {
    ${'$'}waited = 0
    while (${'$'}waited -lt ${'$'}waitIterations) {
        if (-not (Get-Process -Id ${'$'}parentProcessId -ErrorAction SilentlyContinue)) { break }
        Start-Sleep -Milliseconds 100
        ${'$'}waited++
    }

    if (-not (Test-Path -LiteralPath ${'$'}setupPath -PathType Leaf)) {
        Write-InstallFailure 'installer_missing'
        Start-AppProcess
    } else {
        ${'$'}launchFailed = ${'$'}false
        ${'$'}exitCode = ${'$'}null
        try {
            ${'$'}locked = [System.IO.File]::Open(${'$'}setupPath, 'Open', 'Read', 'Read')
            try {
                ${'$'}actual = (Get-FileHash -InputStream ${'$'}locked -Algorithm SHA256).Hash
                if (${'$'}actual -ne '${request.expectedDigest.substringAfter(':')}') {
                    Write-InstallFailure 'installer_invalid'
                    Start-AppProcess
                    return
                }
                ${'$'}installer = Start-Process -FilePath ${'$'}setupPath -Wait -PassThru -ErrorAction Stop
                ${'$'}exitCode = ${'$'}installer.ExitCode
            } finally {
                ${'$'}locked.Dispose()
            }
        } catch {
            ${'$'}launchFailed = ${'$'}true
            ${'$'}exception = ${'$'}_.Exception
            while (${'$'}exception.InnerException) { ${'$'}exception = ${'$'}exception.InnerException }
            ${'$'}nativeCode = 0
            if (${'$'}exception -is [System.ComponentModel.Win32Exception]) { ${'$'}nativeCode = ${'$'}exception.NativeErrorCode }
            if (${'$'}nativeCode -eq 1223) {
                Write-InstallFailure 'elevation_cancelled'
            } else {
                Write-InstallFailure ("setup_launch_failed_" + ${'$'}nativeCode)
            }
            Start-AppProcess
        }
        if (-not ${'$'}launchFailed) {
            if (${'$'}exitCode -eq 0 -or ${'$'}exitCode -eq 3010) {
                Remove-Item -LiteralPath ${'$'}failureMarker -Force -ErrorAction SilentlyContinue
                Start-AppProcess
            } else {
                Write-InstallFailure ("setup_exit_" + ${'$'}exitCode)
                Start-AppProcess
            }
        }
    }
} catch {
    Write-InstallFailure 'unexpected_error'
    Start-AppProcess
} finally {
    Remove-Item -LiteralPath ${'$'}scriptPath -Force -ErrorAction SilentlyContinue
}
""".trimIndent() + "\n"
}

/** 以普通用户身份、隐藏控制台窗口 detached 启动 PowerShell 监控脚本（`ShellExecute` SW_HIDE）。 */
internal fun launchInstallMonitorScript(script: File) {
    val systemRoot = System.getenv("SystemRoot") ?: System.getenv("WINDIR") ?: "C:\\Windows"
    val bundled = File(systemRoot, "System32\\WindowsPowerShell\\v1.0\\powershell.exe")
    val powershell = if (bundled.isFile) bundled.absolutePath else "powershell.exe"
    val arguments =
        "-NoProfile -NonInteractive -ExecutionPolicy Bypass -WindowStyle Hidden -File \"${script.absolutePath}\""
    val result = Shell32.INSTANCE.ShellExecute(null, "open", powershell, arguments, null, WinUser.SW_HIDE)
    val code = result.toInt()
    if (code <= 32) throw IOException("Failed to launch update monitor script ($code)")
}

internal fun defaultWindowsUpdateDirectory(): File =
    File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "BJTUselfServiceKMP/app-updates")

/** Setup is always launched as the current user, including on custom drives. */
internal class WindowsSetupUpdater(
    private val app: InstalledWindowsApp? = detectInstalledWindowsApp(),
    val updateDirectory: File = defaultWindowsUpdateDirectory(),
    private val currentVersion: String = AppUpdateChecker.CURRENT_VERSION,
    private val currentBuild: Int = AppUpdateChecker.CURRENT_BUILD,
    private val processId: Long = ProcessHandle.current().pid(),
    private val launchMonitorScript: (File) -> Unit = ::launchInstallMonitorScript,
) {
    sealed interface InstallResult {
        data object Started : InstallResult
        data class Failed(val message: String, val retryInstall: Boolean = false) : InstallResult
    }

    val supported: Boolean get() = app != null

    fun readyFile(tag: String): File = File(File(updateDirectory, "ready"), "$tag-Setup.exe")

    fun isValidInstaller(file: File): Boolean = isValidSetupFile(file)

    fun startInstall(tag: String, installer: File, expectedDigest: String?): InstallResult {
        val installed = app ?: return InstallResult.Failed("当前不是安装版，无法在应用内安装更新。")
        if (!tag.matches(RELEASE_TAG_PATTERN)) return InstallResult.Failed("无法识别这个版本的发行标签。")
        if (expectedDigest == null || !SETUP_DIGEST_PATTERN.matches(expectedDigest) ||
            !isValidSetupFile(installer) || !matchesSetupDigest(installer, expectedDigest)
        ) return InstallResult.Failed("更新安装包校验失败，请重新下载后再安装。")
        if (!updateDirectory.isDirectory && !updateDirectory.mkdirs()) {
            return InstallResult.Failed("无法写入更新目录，请重试或前往发布页手动安装。", retryInstall = true)
        }
        val marker = installFailedMarkerFile(updateDirectory)
        marker.delete()
        val script = File(updateDirectory, "install-$processId.ps1")
        script.delete()
        val request = InstallMonitorRequest(
            parentProcessId = processId,
            setup = installer.absoluteFile,
            appExecutable = installed.executable.absoluteFile,
            installDirectory = installed.installDirectory.absoluteFile,
            failureMarker = marker.absoluteFile,
            scriptPath = script.absoluteFile,
            releaseTag = tag,
            expectedDigest = expectedDigest,
        )
        return try {
            writePowerShellScript(script, buildInstallMonitorScript(request))
            launchMonitorScript(script)
            InstallResult.Started
        } catch (_: Exception) {
            script.delete()
            InstallResult.Failed("无法启动安装程序，请重试或前往发布页手动安装。", retryInstall = true)
        }
    }

    fun recordReadyInstaller(
        tag: String,
        source: UpdateSource,
        targetBuild: Int? = null,
        targetDigest: String? = null,
    ): Boolean {
        if (!tag.matches(RELEASE_TAG_PATTERN) || source == UpdateSource.AUTO) return false
        File(updateDirectory, "ready").listFiles()
            ?.filter { it.isFile && (it.name.endsWith("-Setup.exe") || it.name.endsWith(".msi", ignoreCase = true)) && it.name != "$tag-Setup.exe" }
            ?.forEach { it.delete() }
        return writeReadyState(ReadyInstallerState(tag, source, currentVersion, currentBuild, targetBuild, targetDigest))
    }

    fun forgetReadyInstaller(tag: String? = null) {
        if (tag != null && tag.matches(RELEASE_TAG_PATTERN)) readyFile(tag).delete()
        stateFile().delete()
    }

    /**
     * 启动时调用：读取并清除 `install-failed` 标记；当前版本/Build 已变更（或没有有效记录）时
     * 删除旧 `ready/` 目录下的旧安装包 与下载状态；仍匹配当前版本时保留可用的下载结果。
     */
    fun settleUpdateDownloads(): UpdateSettlement {
        val failure = readInstallFailure(updateDirectory)
        if (failure != null) installFailedMarkerFile(updateDirectory).delete()
        cleanupStaleScripts()
        val state = readReadyState()
        val readyDirectory = File(updateDirectory, "ready")
        val readyFiles = readyDirectory.listFiles()
            ?.filter { it.isFile && (it.name.endsWith("-Setup.exe") || it.name.endsWith(".msi", ignoreCase = true)) }
            .orEmpty()
        if (state == null) {
            readyFiles.forEach { it.delete() }
            stateFile().delete()
            return UpdateSettlement(failure, null)
        }
        val versionChanged = state.baseVersion != currentVersion || state.baseBuild != currentBuild
        if (versionChanged || !state.tag.matches(RELEASE_TAG_PATTERN) || state.source == UpdateSource.AUTO) {
            readyFiles.forEach { it.delete() }
            stateFile().delete()
            return UpdateSettlement(failure, null)
        }
        val expected = readyFile(state.tag)
        if (!expected.isFile) {
            stateFile().delete()
            readyFiles.forEach { it.delete() }
            return UpdateSettlement(failure, null)
        }
        readyFiles.filter { it.name != expected.name }.forEach { it.delete() }
        return UpdateSettlement(failure, state)
    }

    private fun stateFile(): File = File(updateDirectory, "download-state.properties")

    private fun readReadyState(): ReadyInstallerState? {
        val file = stateFile()
        if (!file.isFile) return null
        return runCatching {
            val properties = Properties()
            file.reader(Charsets.UTF_8).use { properties.load(it) }
            val tag = properties.getProperty("tag")?.trim().orEmpty()
            val source = UpdateSource.fromSetting(properties.getProperty("source"))
            val baseVersion = properties.getProperty("base-version")?.trim().orEmpty()
            val baseBuild = properties.getProperty("base-build")?.trim()?.toIntOrNull()
            if (tag.isEmpty() || baseVersion.isEmpty() || baseBuild == null) return@runCatching null
            val targetBuild = properties.getProperty("target-build")?.let {
                it.toIntOrNull()?.takeIf { build -> build > 0 } ?: return@runCatching null
            }
            ReadyInstallerState(tag, source, baseVersion, baseBuild, targetBuild, properties.getProperty("target-digest"))
        }.getOrNull()
    }

    private fun writeReadyState(state: ReadyInstallerState): Boolean {
        if (!updateDirectory.isDirectory && !updateDirectory.mkdirs()) return false
        return runCatching {
            val properties = Properties()
            properties.setProperty("tag", state.tag)
            properties.setProperty("source", state.source.name)
            properties.setProperty("base-version", state.baseVersion)
            properties.setProperty("base-build", state.baseBuild.toString())
            state.targetBuild?.let { properties.setProperty("target-build", it.toString()) }
            state.targetDigest?.let { properties.setProperty("target-digest", it) }
            val temp = File(updateDirectory, "download-state.tmp")
            temp.writer(Charsets.UTF_8).use { properties.store(it, null) }
            Files.move(temp.toPath(), stateFile().toPath(), StandardCopyOption.REPLACE_EXISTING)
            true
        }.getOrDefault(false)
    }

    private fun cleanupStaleScripts() {
        updateDirectory.listFiles()
            ?.filter { it.isFile && STALE_SCRIPT_PATTERN.matches(it.name) }
            ?.forEach { it.delete() }
    }
}
