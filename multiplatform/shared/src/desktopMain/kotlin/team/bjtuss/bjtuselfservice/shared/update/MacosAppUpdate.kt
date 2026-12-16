package team.bjtuss.bjtuselfservice.shared.update

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.Comparator
import kotlin.concurrent.thread

/** 与评测脚本 `ps -p "$pid" -o comm=` 匹配的退出等待上限（300 × 0.1 秒 = 30 秒）。 */
internal const val MACOS_SWAP_WAIT_TICKS = 300

internal const val MACOS_QUARANTINE_ATTRIBUTE = "com.apple.quarantine"

/** 安装失败标记文件名；放在更新缓存目录内，下次启动时由 `takeMacosInstallFailure` 取走。 */
const val MACOS_INSTALL_FAILURE_MARKER = "install-failed"

class MacosUpdateException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** 一次外部命令的结果。标准输出与标准错误分开保留，便于用户可读的错误信息和 plutil 解析。 */
data class MacosProcessResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
)

/** 可注入的同步进程执行器：单测用它验证命令序列，不需要真实 macOS 工具。 */
fun interface MacosProcessRunner {
    fun run(executable: String, arguments: List<String>): MacosProcessResult
}

/** 脱离本进程启动换包脚本（`sh -c ...`），启动后不等待、不持有管道。 */
fun interface MacosDetachedStarter {
    fun start(executable: String, arguments: List<String>)
}

object NativeMacosProcessRunner : MacosProcessRunner {
    override fun run(executable: String, arguments: List<String>): MacosProcessResult {
        val process = ProcessBuilder(listOf(executable) + arguments).start()
        val stdout = StringBuilder()
        val stderr = StringBuilder()
        val outReader = thread(isDaemon = true, name = "mac-update-stdout") {
            process.inputStream.bufferedReader(Charsets.UTF_8).use { stdout.append(it.readText()) }
        }
        val errReader = thread(isDaemon = true, name = "mac-update-stderr") {
            process.errorStream.bufferedReader(Charsets.UTF_8).use { stderr.append(it.readText()) }
        }
        val exitCode = process.waitFor()
        outReader.join()
        errReader.join()
        return MacosProcessResult(exitCode, stdout.toString(), stderr.toString())
    }
}

object NativeMacosDetachedStarter : MacosDetachedStarter {
    override fun start(executable: String, arguments: List<String>) {
        val process = ProcessBuilder(listOf(executable) + arguments)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        // 子进程不读标准输入；关闭管道避免它挂起或占用父进程描述符。
        runCatching { process.outputStream.close() }
    }
}

/**
 * 从可执行文件路径定位 `.app` 包：必须严格是 `<something>.app/Contents/MacOS/<binary>`。
 * 包名可包含空格与中文（例如 `/Applications/交大自由行 KMP.app/Contents/MacOS/BJTUselfServiceKMP`）。
 */
fun appBundleOf(executablePath: String): File? {
    if (executablePath.isBlank()) return null
    val executable = File(executablePath.replace('\\', '/'))
    val macos = executable.parentFile ?: return null
    val contents = macos.parentFile ?: return null
    val bundle = contents.parentFile ?: return null
    if (macos.name != "MacOS") return null
    if (contents.name != "Contents") return null
    if (bundle.name.length <= ".app".length || !bundle.name.endsWith(".app")) return null
    return bundle
}

/**
 * 脱离进程的换包脚本。参数：`$0=bjtuss-update $1=pid $2=app $3=staged $4=marker $5=tag $6=opener $7=ticks`。
 * 先等旧进程完全退出；在同一卷上把暂存的 `.app` 复制到同目录，再用两次 `mv` 原子替换，失败时回滚并写入标记。
 * 换包完成后用 `open -n` 拉起新实例并轮询确认：旧进程刚退出时 LaunchServices 仍可能把它登记为
 * 运行中，普通 `open` 会被转发给正在消失的实例而不启动新进程（表现为更新后应用不再出现）。
 *
 * 源码中的 `¥` 是 `$` 的占位符，避免 Kotlin 字符串模板与大量 shell 变量互相冲突。
 */
val MACOS_SWAP_SCRIPT: String = """
    pid=¥1 app=¥2 staged=¥3 marker=¥4 tag=¥5 opener=¥6 ticks=¥7
    dir=¥(dirname "¥app")
    name=¥(basename "¥app")
    new="¥dir/.¥name.new.¥¥"
    old="¥dir/.¥name.old.¥¥"
    lock="¥marker.lock"
    mkdir "¥lock" 2>/dev/null || exit 0
    fail() {
      printf '%s\n%s\n' "¥tag" "¥1" > "¥marker"
    }
    reopen() {
      rmdir "¥lock" 2>/dev/null
      "¥opener" "¥app" >/dev/null 2>&1
    }
    # 旧进程刚退出时 LaunchServices 仍可能把它登记为运行中，普通 open 会被转给
    # 正在消失的实例而不启动新进程（日志表现为 Asking CSUI to launch 0 items）。
    # 换包成功后用 -n 强制新实例，并轮询确认进程真的出现，避免更新后停在“已退出”状态。
    relaunch() {
      rmdir "¥lock" 2>/dev/null
      tries=0
      while [ "¥tries" -lt 10 ]; do
        "¥opener" -n "¥app" >/dev/null 2>&1
        sleep 1
        running_any && return 0
        tries=¥((tries + 1))
      done
      return 1
    }
    running() {
      case ¥(ps -p "¥pid" -o comm= 2>/dev/null) in
      "¥app"/Contents/MacOS/*) return 0 ;;
      esac
      return 1
    }
    running_any() {
      for candidate in ¥(/usr/bin/pgrep -f "¥app/Contents/MacOS/" 2>/dev/null); do
        case ¥(ps -p "¥candidate" -o comm= 2>/dev/null) in
        "¥app"/Contents/MacOS/*) return 0 ;;
        esac
      done
      return 1
    }
    waited=0
    while running; do
      waited=¥((waited + 1))
      if [ "¥waited" -gt "¥ticks" ]; then
        fail 'the app did not exit'
        reopen
        exit 1
      fi
      sleep 0.1
    done
    for leftover in "¥dir/.¥name".old.* "¥dir/.¥name".new.*; do
      [ -e "¥leftover" ] && rm -rf "¥leftover" 2>/dev/null
    done
    if ! error=¥(ditto "¥staged" "¥new" 2>&1); then
      fail "¥error"
      rm -rf "¥new"
      relaunch
      exit 1
    fi
    if ! error=¥(mv "¥app" "¥old" 2>&1); then
      fail "¥error"
      rm -rf "¥new"
      relaunch
      exit 1
    fi
    if ! error=¥(mv "¥new" "¥app" 2>&1); then
      if [ -e "¥app" ] || ! mv "¥old" "¥app" 2>/dev/null; then
        fail "¥error; the old app is at ¥old"
        rmdir "¥lock" 2>/dev/null
        exit 1
      fi
      fail "¥error"
      rm -rf "¥new"
      relaunch
      exit 1
    fi
    rm -rf "¥old" 2>/dev/null
    rm -rf "¥staged" 2>/dev/null
    rm -f "¥marker" 2>/dev/null
    relaunch
""".trimIndent().replace('¥', '$')

data class MacosInstallFailure(val tag: String, val reason: String)

/**
 * macOS 应用内更新的本机部分：静默挂载 DMG、暂存并校验新 `.app`、探测写入权限，
 * 最后通过脱离进程的脚本在旧进程退出后原子替换并重新打开应用。
 */
class MacosAppUpdate(
    val bundle: File,
    private val processRunner: MacosProcessRunner = NativeMacosProcessRunner,
    private val detachedStarter: MacosDetachedStarter = NativeMacosDetachedStarter,
    private val isWritable: (File) -> Boolean = { it.canWrite() },
    private val opener: String = "/usr/bin/open",
    private val currentPid: Long = ProcessHandle.current().pid(),
) {
    private val installLock = Any()
    private var installing = false

    /**
     * 当前包所在的路径是否允许被应用内替换：
     * 必须是 `.app` 包，不能是 App Translocation 的只读随机路径或挂载的 `/Volumes/`，
     * 并且当前用户对包本体与其父目录都可写。源码运行或标准用户无权写 `/Applications` 时返回 false，
     * 宿主据此回退为「下载安装包」跳浏览器。
     */
    val canReplace: Boolean
        get() {
            val name = bundle.name
            if (name.length <= ".app".length || !name.endsWith(".app")) return false
            val path = bundle.path.replace('\\', '/')
            if (path.contains("/AppTranslocation/")) return false
            if (path.startsWith("/Volumes/")) return false
            val parent = bundle.parentFile ?: return false
            return isWritable(bundle) && isWritable(parent)
        }

    /**
     * 把 DMG 静默挂载到 [stagingDirectory]/mount，确认其中恰好有一个 `.app`，用 `ditto` 复制到暂存位置，
     * 然后一定卸载并清理挂载目录、删除 DMG，再核对 `CFBundleIdentifier` 并清理隔离属性。
     * 返回暂存的 `.app` 路径（沿用当前包名，允许 DMG 内包名不同）。
     */
    fun stage(dmg: File, stagingDirectory: File): File {
        if (!stagingDirectory.isDirectory && !stagingDirectory.mkdirs()) {
            throw MacosUpdateException("无法创建更新暂存目录：${stagingDirectory.path}")
        }
        val mount = File(stagingDirectory, "mount")
        if (!mount.isDirectory && !mount.mkdirs()) {
            throw MacosUpdateException("无法创建 DMG 挂载点：${mount.path}")
        }
        val staged = File(stagingDirectory, bundle.name)
        if (staged.exists()) staged.deleteRecursively()

        var attached = false
        try {
            runChecked(
                "hdiutil",
                listOf(
                    "attach",
                    dmg.absolutePath,
                    "-nobrowse",
                    "-readonly",
                    "-noautoopen",
                    "-mountpoint",
                    mount.absolutePath,
                ),
            )
            attached = true
            val apps = mount.listFiles()
                ?.filter { it.isDirectory && it.name.length > ".app".length && it.name.endsWith(".app") }
                .orEmpty()
            if (apps.size != 1) {
                throw MacosUpdateException("${dmg.name} holds ${apps.size} apps, expected 1")
            }
            runChecked("ditto", listOf(apps.single().absolutePath, staged.absolutePath))
        } finally {
            var detached = false
            if (attached) {
                // 即使复制失败也必须卸载；卸载失败不覆盖原始异常，残留挂载点留给下次处理。
                runCatching {
                    detached = processRunner.run("hdiutil", listOf("detach", mount.absolutePath, "-force"))
                        .exitCode == 0
                }
            }
            // 卸载成功说明挂载点只是我们创建的空目录（或测试替身留下的内容），可安全清掉；
            // 卸载失败时只删除空目录，避免递归删掉仍挂载卷里的文件。
            if (detached) {
                runCatching { mount.deleteRecursively() }
            } else {
                runCatching { if (mount.isDirectory && mount.list()?.isEmpty() == true) mount.delete() }
            }
            runCatching { if (dmg.exists()) dmg.delete() }
        }

        val expected = bundleIdentifier(bundle)
        val actual = bundleIdentifier(staged)
        if (actual != expected) {
            throw MacosUpdateException("the update is $actual, not $expected")
        }
        clearQuarantine(staged)
        return staged
    }

    /**
     * 在退出应用前先尝试写 `Contents/.update-check` 并删除，提前暴露 macOS
     * 「App 管理」权限拒绝等 `access(2)` 检查看不出的失败；失败时抛错且不启动换包脚本。
     */
    fun checkWritable() {
        val probe = File(File(bundle, "Contents"), ".update-check")
        try {
            FileOutputStream(probe).use { }
            if (!probe.delete()) {
                throw MacosUpdateException("无法清理更新写入探测文件：${probe.path}")
            }
        } catch (error: IOException) {
            throw MacosUpdateException(
                "无法写入应用包，请在“系统设置 → 隐私与安全性 → App 管理”中允许本应用更新，或前往发布页手动下载安装包。",
                error,
            )
        } catch (error: SecurityException) {
            throw MacosUpdateException(
                "无法写入应用包，请在“系统设置 → 隐私与安全性 → App 管理”中允许本应用更新，或前往发布页手动下载安装包。",
                error,
            )
        }
    }

    /**
     * 校验可写并启动脱离进程的换包脚本。同一进程内只允许发起一次；启动失败会重置状态并抛出。
     * 返回 true 表示脚本已启动，调用方应随后退出当前应用。
     */
    fun install(staged: File, tag: String, marker: File): Boolean {
        synchronized(installLock) {
            if (installing) return false
            installing = true
        }
        try {
            checkWritable()
            marker.parentFile?.let { if (!it.isDirectory) it.mkdirs() }
            // 清理上一次超时留下的旧标记，避免成功更新后下次启动误报失败。
            if (marker.exists()) marker.delete()
            detachedStarter.start(
                "/bin/sh",
                listOf(
                    "-c",
                    MACOS_SWAP_SCRIPT,
                    "bjtuss-update",
                    currentPid.toString(),
                    bundle.absolutePath,
                    staged.absolutePath,
                    marker.absolutePath,
                    tag,
                    opener,
                    MACOS_SWAP_WAIT_TICKS.toString(),
                ),
            )
        } catch (error: Exception) {
            synchronized(installLock) { installing = false }
            throw error
        }
        return true
    }

    private fun bundleIdentifier(app: File): String = runChecked(
        "plutil",
        listOf(
            "-extract",
            "CFBundleIdentifier",
            "raw",
            "-o",
            "-",
            File(File(app, "Contents"), "Info.plist").absolutePath,
        ),
    ).stdout.trim()

    private fun clearQuarantine(app: File) {
        val removal = processRunner.run(
            "xattr",
            listOf("-dr", MACOS_QUARANTINE_ATTRIBUTE, app.absolutePath),
        )
        if (removal.exitCode == 0) return
        // 本来就没有隔离属性的正常包，xattr -d 可能返回非零；只有确认仍有该属性时才视为失败。
        val listing = runCatching { processRunner.run("xattr", listOf("-lr", app.absolutePath)) }.getOrNull()
        val stillQuarantined = listing != null && listing.exitCode == 0 &&
            listing.stdout.lineSequence().any { it.contains("$MACOS_QUARANTINE_ATTRIBUTE:") }
        if (stillQuarantined) {
            val detail = removal.stderr.trim().ifEmpty { removal.stdout.trim() }
            throw MacosUpdateException(
                "xattr failed to clear $MACOS_QUARANTINE_ATTRIBUTE exited with ${removal.exitCode}: $detail",
            )
        }
    }

    private fun runChecked(executable: String, arguments: List<String>): MacosProcessResult {
        val result = processRunner.run(executable, arguments)
        if (result.exitCode != 0) {
            val detail = result.stderr.trim().ifEmpty { result.stdout.trim() }
            throw MacosUpdateException(
                "$executable ${arguments.firstOrNull().orEmpty()} exited with ${result.exitCode}: $detail",
            )
        }
        return result
    }
}

/** 读出并删除上次应用退出后换包失败留下的标记；文件不存在或为空返回 null。 */
fun takeMacosInstallFailure(marker: File): MacosInstallFailure? {
    if (!marker.isFile) return null
    val lines = runCatching { marker.readLines(Charsets.UTF_8) }.getOrNull()
    runCatching { marker.delete() }
    if (lines.isNullOrEmpty()) return null
    return MacosInstallFailure(
        tag = lines.first(),
        reason = lines.drop(1).joinToString("\n"),
    )
}

/** 清理更新缓存目录（含上次遗留的 DMG、暂存 `.app`、挂载目录与失败标记）；不跟随符号链接。 */
fun clearUpdateDirectory(directory: File) {
    val root = directory.toPath()
    if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return
    if (Files.isSymbolicLink(root)) {
        runCatching { Files.deleteIfExists(root) }
        return
    }
    runCatching {
        Files.walk(root).use { entries ->
            entries.sorted(Comparator.reverseOrder()).forEach { path ->
                runCatching { Files.deleteIfExists(path) }
            }
        }
    }
}
