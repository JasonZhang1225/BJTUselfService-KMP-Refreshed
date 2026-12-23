import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import groovy.json.JsonSlurper
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.jvm.tasks.Jar

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

group = "team.bjtuss.bjtuselfservice"
version = "0.1.0"

val windowsPackageDisplayName = System.getenv("WINDOWS_PACKAGE_NAME")
    ?.trim()
    ?.takeIf(String::isNotEmpty)
    ?: "交大自由行 KMP"
val windowsPackageDescription = System.getenv("WINDOWS_PACKAGE_DESCRIPTION")
    ?.trim()
    ?.takeIf(String::isNotEmpty)
    ?: "交大自由行 Kotlin Multiplatform Windows 应用"

// AppUpdateChecker 是版本号的唯一来源；Gradle 后处理/增量包不得另写一套版本常量。
val appUpdateCheckerSource = file("../shared/src/commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/update/AppUpdateChecker.kt")
    .readText(Charsets.UTF_8)
val currentUpdateVersion = Regex("const val CURRENT_VERSION\\s*=\\s*\"([^\"]+)\"")
    .find(appUpdateCheckerSource)?.groupValues?.get(1)
    ?: error("CURRENT_VERSION not found in AppUpdateChecker.kt")
val currentUpdateBuild = Regex("const val CURRENT_BUILD\\s*=\\s*(\\d+)")
    .find(appUpdateCheckerSource)?.groupValues?.get(1)?.toInt()
    ?: error("CURRENT_BUILD not found in AppUpdateChecker.kt")
val windowsBaseMainClass = "team.bjtuss.bjtuselfservice.windows.MainKt"
val windowsBootstrapMainClass = "team.bjtuss.bjtuselfservice.windows.bootstrap.WindowsBootstrapMain"
// createDistributable 生成的引导化 app-image 根目录（含启动器 exe、runtime 与 app/ 子目录）；
// packageExe/packageMsi 通过 jpackage shim 的 --app-image 只封装这一份镜像。
val windowsAppImageRoot = layout.buildDirectory.file(
    "compose/binaries/main/app/$windowsPackageDisplayName",
).get().asFile.absolutePath
val windowsAppImagePath = File(windowsAppImageRoot, "app").absolutePath

// windows-bootstrap.jar 必须只依赖 java.base，并在 jpackage 启动器加载 .cfg 后成为唯一入口。
val bootstrapClassesDir = layout.buildDirectory.dir("classes/java/windowsBootstrap")
val compileWindowsBootstrap by tasks.registering(JavaCompile::class) {
    description = "Compile the dependency-free Windows hotpatch bootstrap for Java 21"
    source = fileTree("src/bootstrapMain/java")
    classpath = files()
    destinationDirectory.set(bootstrapClassesDir)
    options.release.set(21)
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all"))
}

val windowsBootstrapJar by tasks.registering(Jar::class) {
    description = "Build app/windows-bootstrap.jar (pure java.base)"
    dependsOn(compileWindowsBootstrap)
    archiveFileName.set("windows-bootstrap.jar")
    destinationDirectory.set(layout.buildDirectory.dir("bootstrap"))
    from(bootstrapClassesDir)
    manifest {
        attributes("Main-Class" to windowsBootstrapMainClass)
        attributes("Implementation-Title" to "BJTU Windows Hotpatch Bootstrap")
    }
}

// ---------------------------------------------------------------------------------------------
// 课程回放「左右并排合成」用的原生小程序。
//
// 只用系统自带的 Media Foundation，不打包 ffmpeg；编译产物约 280 KB，对 MSI 体积影响可忽略。
// 需要本机装有 Visual Studio C++ 工具链：找不到就跳过编译，运行时合成功能自动降级为「分别保存两路」。
val playbackCompositorSource = file("src/main/native/BJTUPlaybackCompositor.cpp")
val playbackCompositorResourcesDir = layout.buildDirectory.dir("generated/windows-native")
val playbackCompositorExe = playbackCompositorResourcesDir.map { it.file("native/BJTUPlaybackCompositor.exe") }
// 编译中间产物（.obj / .bat）必须放在资源目录之外：资源目录整个会被打进 jar，
// 放在里面的话这些中间文件会跟着进安装包（实测 .obj 有 568 KB）。
val playbackCompositorBuildDir = layout.buildDirectory.dir("tmp/windows-native")

/**
 * 编译合成小程序：用 vswhere（再退回扫安装目录）找 MSVC 的 vcvars64.bat，再调 cl 编译。
 * 找不到工具链就跳过，运行时合成功能自动降级。
 */
val compileWindowsPlaybackCompositor by tasks.registering {
    group = "build"
    description = "编译 Windows 端回放合成小程序（Media Foundation）"
    // 配置缓存不允许 doLast 捕获脚本对象，所以这里把要用到的路径抄成局部值，
    // 下面的 doLast 里只碰局部值与 Task 自己的成员。
    val sourcePath = playbackCompositorSource.absolutePath
    val selectionTestSourcePath = file("src/windowsTest/native/PlaybackGpuSelectionTest.cpp").absolutePath
    val exePath = playbackCompositorExe.get().asFile.absolutePath
    val buildDirPath = playbackCompositorBuildDir.get().asFile.absolutePath
    val selectionTestExePath = File(buildDirPath, "playback-gpu-selection-test.exe").absolutePath
    val resourcesDirPath = playbackCompositorResourcesDir.get().asFile.absolutePath
    inputs.file(playbackCompositorSource)
    inputs.file("src/main/native/PlaybackGpuPipeline.h")
    inputs.file("src/main/native/PlaybackLiveSource.h")
    inputs.file("src/main/native/PlaybackGpuSelection.h")
    inputs.file(selectionTestSourcePath)
    outputs.file(playbackCompositorExe)
    doLast {
        val target = File(exePath)
        // 找 MSVC 的 vcvars64.bat：先用 vswhere，再扫常见安装位置。
        var vcvars: String? = null
        val vswhere = listOfNotNull(
            System.getenv("ProgramFiles(x86)")?.let { File(it, "Microsoft Visual Studio/Installer/vswhere.exe") },
            File("C:/Program Files (x86)/Microsoft Visual Studio/Installer/vswhere.exe"),
        ).firstOrNull { it.isFile }
        if (vswhere != null) {
            val process = ProcessBuilder(
                vswhere.absolutePath,
                "-latest",
                "-products", "*",
                "-requires", "Microsoft.VisualStudio.Component.VC.Tools.x86.x64",
                "-property", "installationPath",
            ).redirectErrorStream(true).start()
            val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
            process.waitFor()
            vcvars = output.lineSequence()
                .map(String::trim)
                .filter(String::isNotEmpty)
                .map { File(it, "VC/Auxiliary/Build/vcvars64.bat") }
                .firstOrNull { it.isFile }
                ?.absolutePath
        }
        if (vcvars == null) {
            // 兜底：Build Tools 与各版本 VS 的默认安装位置。
            for (root in listOf(
                "C:/Program Files/Microsoft Visual Studio/2022",
                "C:/Program Files/Microsoft Visual Studio/2019",
                "C:/Program Files (x86)/Microsoft Visual Studio/2022",
                "C:/Program Files (x86)/Microsoft Visual Studio/2019",
                "C:/BuildTools",
            )) {
                val directory = File(root)
                if (!directory.isDirectory) continue
                val found = directory.listFiles()
                    ?.sortedByDescending { it.name }
                    ?.firstNotNullOfOrNull { edition ->
                        File(edition, "VC/Auxiliary/Build/vcvars64.bat").takeIf { it.isFile }?.absolutePath
                    }
                if (found != null) {
                    vcvars = found
                    break
                }
            }
        }
        if (vcvars == null) {
            logger.lifecycle("[windows] 找不到 Visual Studio C++ 工具链，跳过合成小程序编译（合成功能不可用）")
            target.delete()
            return@doLast
        }
        target.parentFile.mkdirs()
        // 资源目录里只应该留下 exe：上次编译残留的 .obj / .bat 会被打进 jar，先清掉。
        target.parentFile.listFiles()
            ?.filter { it.name != target.name }
            ?.forEach { it.delete() }
        // 旧版把中间产物写在资源目录下的 tmp/ 里，会被打进 jar；这里清掉残留。
        File(resourcesDirPath, "tmp").deleteRecursively()
        // 走 .bat 而不是拼 cmd 参数：vcvars 路径与源码路径都可能有空格，命令行转义太容易出错。
        // 脚本与 cl 的中间产物都放在 build/tmp 下，别混进要打进 jar 的资源目录。
        val scriptDirectory = File(buildDirPath)
        scriptDirectory.mkdirs()
        val script = File(scriptDirectory, "compile-playback-compositor.bat")
        script.writeText(
            """
            @echo off
            chcp 65001 >nul
            call "$vcvars" >nul
            if errorlevel 1 exit /b 1
            cd /d "${scriptDirectory.absolutePath}"
            cl /nologo /utf-8 /EHsc /std:c++17 /O2 /W3 /MT /DWINVER=0x0A00 /D_WIN32_WINNT=0x0A00 "$sourcePath" /Fe:"${target.absolutePath}" /link mfplat.lib mfreadwrite.lib mfuuid.lib propsys.lib ole32.lib d3d11.lib dxgi.lib /ENTRY:wmainCRTStartup
            if errorlevel 1 exit /b 1
            cl /nologo /utf-8 /EHsc /std:c++17 /O2 /W3 /MT "$selectionTestSourcePath" /Fe:"$selectionTestExePath"
            if errorlevel 1 exit /b 1
            "$selectionTestExePath"
            if errorlevel 1 exit /b 1
            """.trimIndent() + "\n",
            Charsets.UTF_8,
        )
        val process = ProcessBuilder("cmd.exe", "/d", "/c", script.absolutePath)
            .redirectErrorStream(true)
            .start()
        val log = process.inputStream.readBytes().toString(Charsets.UTF_8)
        val code = process.waitFor()
        if (code != 0 || !target.isFile) {
            throw GradleException("编译合成小程序失败（退出码 $code）：\n$log")
        }
        logger.lifecycle("[windows] 合成小程序已编译：${target.absolutePath}（${target.length()} 字节）")
    }
}

// 资源处理前先编出小程序，否则 jar 里不会有它。
tasks.matching { it.name == "processResources" || it.name.endsWith("ProcessResources") }.configureEach {
    dependsOn(compileWindowsPlaybackCompositor)
}

kotlin {
    jvm("windows") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }
    }

    sourceSets {
        val windowsMain by getting {
            // 合成小程序编译产物以资源形式进 jar（native/BJTUPlaybackCompositor.exe），
            // 运行时再释放到 %LOCALAPPDATA%，这样不依赖 jpackage 的内部目录约定。
            resources.srcDir(playbackCompositorResourcesDir)
            // 只有 native/ 下的 exe 该进 jar：构建中间产物一律排除（防止再次污染安装包）。
            // 源码里的资源目录没有 .bat / .obj，这个排除不会误伤。
            resources.exclude("tmp/**", "**/*.obj", "**/*.bat")
            dependencies {
                implementation(project(":shared"))
                // windowsMain 的 WindowsHotpatchUpdater 复用 bootstrap 的纯 Java 编解码/验签实现。
                implementation(files(compileWindowsBootstrap.flatMap { it.destinationDirectory }))
                implementation(libs.compose.desktop.windows.x64)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.coroutines.swing)
                implementation(libs.jna)
                implementation(libs.jna.platform)
                implementation(libs.ktor.client.cio)
                implementation(libs.sqldelight.sqlite.driver)
            }
        }
        val windowsTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation(files(compileWindowsBootstrap.flatMap { it.destinationDirectory }))
                implementation(libs.compose.material3)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.ktor.client.mock)
            }
        }
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

// 个人同步加密原型（Windows DPAPI 安全存储/跨进程重启恢复）测试启动隔离本地 Node 测试服务。
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    systemProperty(
        "personalSyncTestServiceScript",
        rootProject.file("tools/personal-sync-test-service/server.mjs").absolutePath,
    )
}

// 安装包只面向 Windows x64：sqlite-jdbc/JNA 只保留 Windows x86_64 原生库。
extra["desktopNativeFilter.configuration"] = "windowsRuntimeClasspath"
extra["desktopNativeFilter.keep"] = listOf("org/sqlite/native/Windows/x86_64/", "com/sun/jna/win32-x86-64/")
apply(from = rootProject.file("gradle/desktop-native-filter.gradle.kts"))

compose.desktop {
    application {
        mainClass = "team.bjtuss.bjtuselfservice.windows.MainKt"
        // 必须用 JBR SDK 打包：Windows 自定义标题栏依赖 JBR 的 WindowDecorations API，
        // 普通 JDK（含 Android Studio 自带 JBR，它没有 jpackage）只会回退系统标题栏。
        // 查找顺序：环境变量 → 用户级 gradle.properties 的 WINDOWS_PACKAGE_JAVA_HOME
        //（本机固定位置见 ~/.gradle/gradle.properties，CI 由 kmp-package.yml 注入环境变量）→
        // 兜底仍是完整 Temurin JDK（能构建安装包，但产物没有 JBR 标题栏）。
        javaHome = providers.environmentVariable("WINDOWS_PACKAGE_JAVA_HOME")
            .orElse(providers.gradleProperty("WINDOWS_PACKAGE_JAVA_HOME"))
            .orElse("C:/Users/zjg/jdk21/jdk-21.0.8+9")
            .get()
        jvmArgs += listOf(
            "--enable-native-access=ALL-UNNAMED",
        )
        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            // jdk.charsets：AWT 原生菜单（托盘）在中文 Windows 上需要 GBK 编码器，缺了会显示方框。
            modules("java.sql", "jdk.httpserver", "jdk.charsets", "jdk.localedata")
            // 中文显示名。英文系统上 jpackage 默认选代码页 1252 的 en .wxl，WiX light 会把中文
            // 打成 `?????` 并报 311；CI 用 -Duser.language=zh 让它选代码页 936 的中文 .wxl。
            // WINDOWS_PACKAGE_NAME/… 仍可手动传 ASCII 兜底。
            packageName = windowsPackageDisplayName
            // jpackage 版本必须是三段数字。应用内显示版本为 2.0.5-Beta / Build 50；
            // 安装器使用数值版本 2.0.5，靠 main.wxs IncludeMaximum=yes 覆盖同一大版本。
            packageVersion = "2.0.5"
            description = windowsPackageDescription
            vendor = "BJTUselfService Contributors"
            windows {
                // 当前用户标准 per-user 安装（%LOCALAPPDATA% 下，免 UAC）。
                // 旧默认整机安装由 Setup.exe 在安装前备份和迁移。
                // 自定义安装目录保持不变并继承原 INSTALLDIR，不强行迁移。
                // 保留手动选择安装目录（dirChooser）与固定升级码。
                perUserInstall = true
                dirChooser = true
                menu = true
                shortcut = true
                menuGroup = windowsPackageDisplayName
                // per-user 产品使用独立的新升级码：Windows Installer 不支持跨安装范围原地 MajorUpgrade，
                // 若沿用旧整机升级码，per-user 安装包会在 RemoveExistingProducts 阶段尝试卸载旧整机产品并因缺少管理员权限失败。
                // 旧整机安装由独立安装引导程序按 LEGACY 升级码精确识别、备份数据后单独一次 UAC 卸载。
                upgradeUuid = "c7ccf72f-9a7b-4faa-a5cf-43a1ffe0f2b1"
                iconFile.set(project.file("src/windowsMain/resources/BJTUselfServiceKMP.ico"))
            }
        }
    }
}

val realJavaHomePath = providers.environmentVariable("WINDOWS_PACKAGE_JAVA_HOME")
    .orElse(providers.gradleProperty("WINDOWS_PACKAGE_JAVA_HOME"))
    .orElse("C:/Users/zjg/jdk21/jdk-21.0.8+9")
    .get()
    .trimEnd('/', '\\')
val jpackageOverridePath = file("packaging/jpackage").absolutePath
val shimCsPath = file("packaging/JpackageShim.cs").absolutePath
val cscPath = "C:/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
val shimHomePath = file("${layout.buildDirectory.get().asFile}/jpackage-shim").absolutePath
val jpackageResourcesPath = file("${layout.buildDirectory.get().asFile}/compose/tmp/resources").absolutePath

val compileJpackageShim by tasks.registering {
    val noticeScript = file("packaging/compile-legacy-notice.cmd")
    inputs.files(noticeScript, file("packaging/LegacyInstallNotice.cpp"), file("packaging/LegacyInstallNoticeTest.cpp"))
    inputs.file(shimCsPath)
    inputs.dir(jpackageOverridePath)
    inputs.property("appImage", windowsAppImageRoot)
    inputs.property("realJpackageJavaHome", realJavaHomePath)
    outputs.dir(shimHomePath)
    val realJdk = realJavaHomePath
    val overrideDir = jpackageOverridePath
    val shimSource = shimCsPath
    val compiler = cscPath
    val outHome = shimHomePath
    val appImage = windowsAppImageRoot
    doLast {
        val bin = File(outHome, "bin")
        bin.mkdirs()
        val notice = ProcessBuilder("cmd.exe", "/d", "/c", "call", noticeScript.absolutePath)
            .directory(bin).inheritIO().start()
        check(notice.waitFor() == 0) { "编译或测试旧版迁移提示失败" }
        check(File(compiler).isFile) { "找不到 csc.exe：$compiler" }
        val compile = ProcessBuilder(
            compiler,
            "/nologo",
            "/target:exe",
            "/out:${File(bin, "jpackage.exe").absolutePath}",
            shimSource,
        ).inheritIO().start()
        check(compile.waitFor() == 0) { "编译 jpackage shim 失败" }
        File(bin, "shim.config").writeText(
            "real=$realJdk/bin/jpackage.exe\noverride=$overrideDir\napp-image=$appImage\n",
            Charsets.UTF_8,
        )
    }
}

afterEvaluate {
    // Compose 的 packageExe/packageMsi 原本各自用 --input/--main-class 从原始业务 JAR 重新组装，
    // 不会使用 createDistributable 的产物。这里显式依赖引导化 app-image，并由 jpackage shim
    // 把 --type msi/exe 的调用改写为 --app-image <windowsAppImageRoot>，确保安装包与热更
    // 共用同一份带 WindowsBootstrapMain、base-manifest.txt 与 app/libs 的镜像。
    val windowsBootstrapJarPath = layout.buildDirectory.file("bootstrap/windows-bootstrap.jar").get().asFile.absolutePath
    val windowsBootstrapClassesPath = bootstrapClassesDir.get().asFile.absolutePath
    val windowsHotpatchWorkPath = layout.buildDirectory.dir("tmp/hotpatch").get().asFile.absolutePath
    val windowsBaseTag = "v$currentUpdateVersion"
    val windowsBaseVersion = currentUpdateVersion
    val windowsBaseBuild = currentUpdateBuild
    tasks.named("createDistributable") {
        dependsOn(windowsBootstrapJar)
        doLast {
            val appDir = File(windowsAppImagePath)
            check(appDir.isDirectory) { "createDistributable 未生成预期的 app 目录：$windowsAppImagePath" }
            val libsDir = File(appDir, "libs")
            check(libsDir.isDirectory || libsDir.mkdirs()) { "无法创建应用 libs 目录：${libsDir.absolutePath}" }
            appDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".jar", ignoreCase = true) }
                ?.forEach { source ->
                    Files.move(
                        source.toPath(),
                        File(libsDir, source.name).toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                }
            // 引导 JAR 只放在 $APPDIR 根，不能作为普通业务依赖留在 libs/。
            File(libsDir, "windows-bootstrap.jar").delete()
            val bootstrapJar = File(windowsBootstrapJarPath)
            check(bootstrapJar.isFile) { "windows-bootstrap.jar 尚未构建：${bootstrapJar.absolutePath}" }
            Files.copy(
                bootstrapJar.toPath(),
                File(appDir, "windows-bootstrap.jar").toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
            val cfgFiles = appDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".cfg", ignoreCase = true) }
                .orEmpty()
            check(cfgFiles.isNotEmpty()) { "app-image 中找不到 jpackage .cfg 文件：${appDir.absolutePath}" }
            for (cfg in cfgFiles) {
                val originalLines = cfg.readLines(Charsets.UTF_8)
                val rewritten = StringBuilder()
                var inApplication = false
                var inserted = false
                for (line in originalLines) {
                    val trimmed = line.trim()
                    if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                        inApplication = trimmed == "[Application]"
                        rewritten.append(line).append('\n')
                        if (inApplication && !inserted) {
                            rewritten.append("app.classpath=\$APPDIR\\windows-bootstrap.jar\n")
                            rewritten.append("app.mainclass=$windowsBootstrapMainClass\n")
                            inserted = true
                        }
                        continue
                    }
                    if (inApplication && (trimmed.startsWith("app.classpath=") || trimmed.startsWith("app.mainclass="))) {
                        continue
                    }
                    rewritten.append(line).append('\n')
                }
                check(inserted) { ".cfg 缺少 [Application] 段：${cfg.absolutePath}" }
                cfg.writeText(rewritten.toString(), Charsets.UTF_8)
            }

            val javaExecutable = listOf(
                File(System.getProperty("java.home"), "bin/java.exe"),
                File(System.getProperty("java.home"), "bin/java"),
            ).firstOrNull { it.isFile }?.absolutePath
                ?: error("找不到用于运行 HotpatchArtifactTool 的 java 可执行文件")
            val argsDir = File(windowsHotpatchWorkPath).apply { mkdirs() }
            val argsFile = Files.createTempFile(argsDir.toPath(), "base-manifest-args-", ".txt").toFile()
            val output: String
            val exitCode: Int
            try {
                // Pass paths through a UTF-8 file in an ASCII directory so English Windows runners
                // (CP1252 system ACP) never corrupt Chinese appDir/.cfg paths into '?????' in java.exe argv.
                argsFile.writeText(
                    listOf(
                        "write-base-manifest",
                        appDir.absolutePath,
                        cfgFiles.first().absolutePath,
                        File(appDir, "base-manifest.txt").absolutePath,
                        windowsBaseTag,
                        windowsBaseVersion,
                        windowsBaseBuild.toString(),
                        windowsBaseMainClass,
                    ).joinToString("\n"),
                    Charsets.UTF_8,
                )
                val command = listOf(
                    javaExecutable,
                    "-Dfile.encoding=UTF-8",
                    "-cp",
                    windowsBootstrapClassesPath,
                    "team.bjtuss.bjtuselfservice.windows.bootstrap.HotpatchArtifactTool",
                    "--args-file",
                    argsFile.absolutePath,
                )
                val process = ProcessBuilder(command).redirectErrorStream(true).start()
                output = process.inputStream.readBytes().toString(Charsets.UTF_8).trim()
                exitCode = process.waitFor()
            } finally {
                argsFile.delete()
            }
            check(exitCode == 0) { "生成 Windows 基座清单失败（退出码 $exitCode）：$output" }
            val outputFingerprint = output.lineSequence().map { it.trim() }.lastOrNull { it.isNotEmpty() }.orEmpty()
            logger.lifecycle("[windows] 基座引导布局就绪：${appDir.absolutePath}；runtimeFingerprint=$outputFingerprint")
        }
    }

    // -----------------------------------------------------------------------------------------
    // Windows 增量热更新：基线与可签名热更 ZIP 打包。
    // -----------------------------------------------------------------------------------------
    val windowsHotpatchBaselineFile = file("packaging/hotpatch-baseline.json")
    val windowsHotpatchOutputPath = layout.buildDirectory.dir("hotpatch").get().asFile.absolutePath
    val windowsHotpatchVersion = (providers.gradleProperty("hotpatchVersion").orNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: currentUpdateVersion).also {
        check(Regex("[A-Za-z0-9._+-]+").matches(it)) { "无效的 hotpatchVersion：$it" }
    }
    val windowsHotpatchBuildRaw = providers.gradleProperty("hotpatchBuild").orNull?.trim()?.takeIf { it.isNotEmpty() }
    val windowsHotpatchBuild = if (windowsHotpatchBuildRaw != null) {
        windowsHotpatchBuildRaw.toIntOrNull()?.takeIf { it > 0 } ?: error("无效的 hotpatchBuild：$windowsHotpatchBuildRaw")
    } else {
        // 基座本身就是 currentUpdateBuild；同版本热更必须严格大于基座，否则
        // HotpatchVerifier.validateSlot / WindowsHotpatchUpdater.prepareDownloadedPatch 会以 build_not_newer 拒绝。
        currentUpdateBuild + 1
    }
    check(windowsHotpatchBuild > windowsBaseBuild) {
        "windowsHotpatchBuild（$windowsHotpatchBuild）必须大于 windowsBaseBuild（$windowsBaseBuild），" +
            "否则 HotpatchVerifier 会以 build_not_newer 拒绝该增量包"
    }
    val windowsHotpatchTag = (
        providers.gradleProperty("hotpatchTag").orNull?.trim()?.takeIf { it.isNotEmpty() }
            ?: providers.environmentVariable("HOTPATCH_TAG").orNull?.trim()?.takeIf { it.isNotEmpty() }
            ?: "v$windowsHotpatchVersion"
        ).also {
        check(Regex("[A-Za-z0-9._-]+").matches(it) && it != "." && it != "..") { "无效的 hotpatchTag：$it" }
    }

    tasks.register("updateHotpatchBaseline") {
        group = "hotpatch"
        description = "Regenerate packaging/hotpatch-baseline.json from the current Windows base app image"
        dependsOn("createDistributable")
        outputs.upToDateWhen { false }
        doLast {
            val appDir = File(windowsAppImagePath)
            val manifestFile = File(appDir, "base-manifest.txt")
            check(manifestFile.isFile) { "缺少基座清单，请先成功执行 createDistributable：${manifestFile.absolutePath}" }
            var runtimeFingerprint = ""
            var sourceVersion = ""
            var sourceBuild = 0
            val jars = mutableListOf<Triple<String, Long, String>>()
            for (line in manifestFile.readLines(Charsets.UTF_8)) {
                when {
                    line.startsWith("runtimeFingerprint=") -> runtimeFingerprint = line.substringAfter('=')
                    line.startsWith("version=") -> sourceVersion = line.substringAfter('=')
                    line.startsWith("build=") -> sourceBuild = line.substringAfter('=').toInt()
                    line.startsWith("entry.") -> {
                        val parts = line.substringAfter('=').split('|')
                        check(parts.size == 4 && parts[0] == "base") { "基座清单条目格式异常：$line" }
                        val name = parts[1]
                        val businessJar = name.startsWith("shared-desktop-") || name.startsWith("windowsApp-windows-")
                        // Compose 每次打包生成的文件名/时间戳不同的空 Skiko 平台标记 JAR 不能作为稳定基座。
                        val volatileJar = name.startsWith("skiko-awt-runtime-windows-x64-")
                        if (!businessJar && !volatileJar) {
                            jars += Triple(name, parts[2].toLong(), parts[3])
                        }
                    }
                }
            }
            check(runtimeFingerprint.matches(Regex("[0-9a-f]{64}"))) { "基座 runtimeFingerprint 无效" }
            check(jars.isNotEmpty()) { "基座中没有可记录的第三方 JAR；请确认 createDistributable 后处理已执行" }
            jars.sortBy { it.first }
            val lineBuilder = StringBuilder()
            lineBuilder.append("{\n")
            lineBuilder.append("  \"format\": \"bjtu-win-hotpatch-baseline-v1\",\n")
            lineBuilder.append("  \"runtimeFingerprint\": \"$runtimeFingerprint\",\n")
            lineBuilder.append("  \"sourceVersion\": \"$sourceVersion\",\n")
            lineBuilder.append("  \"sourceBuild\": $sourceBuild,\n")
            lineBuilder.append("  \"jars\": {\n")
            jars.forEachIndexed { index, (name, size, sha256) ->
                lineBuilder.append("    \"$name\": { \"size\": $size, \"sha256\": \"$sha256\" }")
                if (index != jars.lastIndex) lineBuilder.append(',')
                lineBuilder.append('\n')
            }
            lineBuilder.append("  }\n}\n")
            windowsHotpatchBaselineFile.parentFile?.mkdirs()
            windowsHotpatchBaselineFile.writeText(lineBuilder.toString(), Charsets.UTF_8)
            logger.lifecycle("[hotpatch] baseline updated: ${jars.size} third-party jars, runtime=$runtimeFingerprint")
        }
    }

    tasks.register("packageHotpatch") {
        group = "hotpatch"
        description = "Package the signed Windows incremental hotpatch ZIP from the current app image and baseline"
        dependsOn("createDistributable")
        outputs.upToDateWhen { false }
        doLast {
            check(windowsHotpatchBuild > windowsBaseBuild) {
                "windowsHotpatchBuild（$windowsHotpatchBuild）必须大于 windowsBaseBuild（$windowsBaseBuild），" +
                    "否则 HotpatchVerifier 会以 build_not_newer 拒绝该增量包"
            }
            val appDir = File(windowsAppImagePath)
            val outputDir = File(windowsHotpatchOutputPath).apply { mkdirs() }
            outputDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith("-win-patch.zip") }
                ?.forEach { it.delete() }
            check(appDir.isDirectory) { "缺少 app-image，请先成功执行 createDistributable：${appDir.absolutePath}" }
            val cfgFiles = appDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".cfg", ignoreCase = true) }
                .orEmpty()
            check(cfgFiles.isNotEmpty()) { "app-image 中缺少 .cfg" }
            check(windowsHotpatchBaselineFile.isFile) {
                "缺少热更基线文件：${windowsHotpatchBaselineFile.absolutePath}。请先执行 :windowsApp:updateHotpatchBaseline"
            }
            val javaExecutable = listOf(
                File(System.getProperty("java.home"), "bin/java.exe"),
                File(System.getProperty("java.home"), "bin/java"),
            ).firstOrNull { it.isFile }?.absolutePath ?: error("找不到 java 可执行文件")
            val toolPrefix = listOf(
                javaExecutable,
                "-Dfile.encoding=UTF-8",
                "-cp",
                windowsBootstrapClassesPath,
                "team.bjtuss.bjtuselfservice.windows.bootstrap.HotpatchArtifactTool",
            )

            val fpArgsDir = File(windowsHotpatchWorkPath).apply { mkdirs() }
            val fpArgsFile = Files.createTempFile(fpArgsDir.toPath(), "fingerprint-args-", ".txt").toFile()
            val fingerprintOutput: String
            val fingerprintExit: Int
            try {
                fpArgsFile.writeText(
                    listOf("fingerprint", appDir.absolutePath, cfgFiles.first().absolutePath).joinToString("\n"),
                    Charsets.UTF_8,
                )
                val fingerprintProcess = ProcessBuilder(
                    toolPrefix + listOf("--args-file", fpArgsFile.absolutePath)
                ).redirectErrorStream(true).start()
                fingerprintOutput = fingerprintProcess.inputStream.readBytes().toString(Charsets.UTF_8)
                fingerprintExit = fingerprintProcess.waitFor()
            } finally {
                fpArgsFile.delete()
            }
            check(fingerprintExit == 0) { "计算 Windows runtimeFingerprint 失败：$fingerprintOutput" }
            // JAVA_TOOL_OPTIONS makes the JVM print a notice to stderr; it is merged above for diagnostics.
            // The tool itself prints only the lowercase fingerprint as its final stdout line.
            val actualFingerprint = fingerprintOutput.lineSequence()
                .map { it.trim() }
                .lastOrNull { it.isNotEmpty() }
                .orEmpty()
            check(actualFingerprint.matches(Regex("[0-9a-f]{64}"))) {
                "HotpatchArtifactTool 未输出有效的 runtimeFingerprint：$fingerprintOutput"
            }

            val baseline = (JsonSlurper().parse(windowsHotpatchBaselineFile) as? Map<*, *>)
                ?: error("热更基线不是 JSON 对象")
            check(baseline["format"] == "bjtu-win-hotpatch-baseline-v1") { "热更基线 format 不受支持" }
            val baselineRuntime = baseline["runtimeFingerprint"] as? String
            if (baselineRuntime != actualFingerprint) {
                logger.warn(
                    "[hotpatch] 跳过产出增量包：原生基座 runtimeFingerprint 已变化。" +
                        "老用户会自动走 MSI 全量升级；如需开启新一代热更周期，请执行 :windowsApp:updateHotpatchBaseline 并提交新基线。" +
                        " baseline=$baselineRuntime actual=$actualFingerprint",
                )
                return@doLast
            }
            val baselineJars = baseline["jars"] as? Map<*, *> ?: error("热更基线缺少 jars")
            val bySha = HashMap<String, Pair<String, Long>>()
            for ((rawName, rawValue) in baselineJars) {
                val name = rawName as? String ?: error("基线 JAR 名称无效")
                val value = rawValue as? Map<*, *> ?: error("基线 JAR 条目无效：$name")
                val sha = value["sha256"] as? String ?: error("基线 JAR 缺少 sha256：$name")
                val size = (value["size"] as? Number)?.toLong() ?: error("基线 JAR 缺少 size：$name")
                bySha.putIfAbsent(sha, name to size)
            }

            val patchEntries = mutableListOf<Triple<String, Long, String>>()
            val baseEntries = mutableListOf<Triple<String, Long, String>>()
            val libsDir = File(appDir, "libs")
            val seenBaseNames = HashSet<String>()
            val currentJars = libsDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".jar", ignoreCase = true) }
                ?.sortedBy { it.name }
                .orEmpty()
            check(currentJars.isNotEmpty()) { "app/libs 中没有 JAR" }
            for (jar in currentJars) {
                val digest = MessageDigest.getInstance("SHA-256")
                jar.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        digest.update(buffer, 0, read)
                    }
                }
                val sha = digest.digest().joinToString("") { "%02x".format(it) }
                val businessJar = jar.name.startsWith("shared-desktop-") || jar.name.startsWith("windowsApp-windows-")
                val reusable = if (businessJar) null else bySha[sha]
                if (reusable != null) {
                    val (baseName, baseSize) = reusable
                    check(seenBaseNames.add(baseName)) { "基线 JAR 被重复引用：$baseName" }
                    baseEntries += Triple(baseName, baseSize, sha)
                } else {
                    patchEntries += Triple(jar.name, jar.length(), sha)
                }
            }
            patchEntries.sortBy { it.first }
            baseEntries.sortBy { it.first }
            check(patchEntries.isNotEmpty()) { "增量包没有 patch 条目；请确认业务 JAR 已生成" }

            val manifestText = buildString {
                append("format=bjtu-win-hotpatch-v1\n")
                append("tag=$windowsHotpatchTag\n")
                append("version=$windowsHotpatchVersion\n")
                append("build=$windowsHotpatchBuild\n")
                append("runtimeFingerprint=$actualFingerprint\n")
                append("mainClass=$windowsBaseMainClass\n")
                var index = 0
                for ((name, size, sha) in patchEntries) {
                    append("entry.${index++}=patch|$name|$size|$sha\n")
                }
                for ((name, size, sha) in baseEntries) {
                    append("entry.${index++}=base|$name|$size|$sha\n")
                }
            }
            val manifestBytes = manifestText.toByteArray(Charsets.UTF_8)
            check(manifestBytes.size <= 256 * 1024) { "manifest.txt 超过 256 KiB 限制" }

            val workRoot = File(windowsHotpatchWorkPath).apply { mkdirs() }
            val workDir = Files.createTempDirectory(workRoot.toPath(), "package-").toFile()
            try {
                val manifestFile = File(workDir, "manifest.txt")
                val signatureFile = File(workDir, "manifest.sig")
                manifestFile.writeBytes(manifestBytes)
                val signProcess = ProcessBuilder(
                    toolPrefix + listOf("sign", manifestFile.absolutePath, signatureFile.absolutePath)
                ).redirectErrorStream(true).start()
                val signOutput = signProcess.inputStream.readBytes().toString(Charsets.UTF_8).trim()
                val signExit = signProcess.waitFor()
                check(signExit == 0) { "签名 Windows 增量包失败（确认 BJTU_WINDOWS_HOTPATCH_ED25519_PRIVATE_KEY 已配置且匹配源码公钥）：$signOutput" }
                val signatureBytes = signatureFile.readBytes()
                check(signatureBytes.size == 64) { "manifest.sig 长度异常" }

                val zipFile = File(workDir, "patch.zip")
                ZipOutputStream(Files.newOutputStream(zipFile.toPath())).use { zipOut ->
                    fun writeEntry(name: String, bytes: ByteArray) {
                        val entry = ZipEntry(name)
                        entry.time = 0L
                        zipOut.putNextEntry(entry)
                        zipOut.write(bytes)
                        zipOut.closeEntry()
                    }
                    writeEntry("manifest.txt", manifestBytes)
                    writeEntry("manifest.sig", signatureBytes)
                    for ((name, _, _) in patchEntries) {
                        val entry = ZipEntry("jars/$name")
                        entry.time = 0L
                        zipOut.putNextEntry(entry)
                        File(libsDir, name).inputStream().use { input -> input.copyTo(zipOut) }
                        zipOut.closeEntry()
                    }
                }
                val fileName = "BJTUselfServiceKMP-$windowsHotpatchVersion-build$windowsHotpatchBuild-win-patch.zip"
                val destination = File(outputDir, fileName)
                Files.move(zipFile.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
                logger.lifecycle(
                    "[hotpatch] packaged $fileName: patchJars=${patchEntries.size}, baseJars=${baseEntries.size}, " +
                        "size=${destination.length()} bytes, tag=$windowsHotpatchTag, build=$windowsHotpatchBuild, runtime=$actualFingerprint",
                )
            } finally {
                workDir.deleteRecursively()
            }
        }
    }


    listOf("packageExe", "packageMsi").forEach { taskName ->
        tasks.named<AbstractJPackageTask>(taskName) {
            dependsOn(compileJpackageShim)
            dependsOn("createDistributable")
            // compose.desktop 也会写 javaHome，必须在 afterEvaluate 再盖回去。
            javaHome.set(shimHomePath)
            val overrideWxs = File(jpackageOverridePath, "main.wxs")
            val resourcesDir = jpackageResourcesPath
            doFirst {
                val dest = File(resourcesDir)
                dest.mkdirs()
                overrideWxs.copyTo(File(dest, "main.wxs"), overwrite = true)
            }
            if (taskName == "packageMsi") {
                // 配置缓存不能序列化脚本对象：路径在配置阶段算好，执行阶段只用纯值和 ProcessBuilder。
                val rewriteScript = file("packaging/rewrite-msi-product-code.ps1").absolutePath
                // 每次重建使用独立 ProductCode，支持同版本覆盖更新。
                val msiPath = layout.buildDirectory.dir("compose/binaries/main/msi")
                    .get().asFile.absolutePath
                doLast {
                    val product = File(msiPath).listFiles()!!.single { it.extension == "msi" }
                    val process = ProcessBuilder(
                        "powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass",
                        "-File", rewriteScript, product.absolutePath,
                    ).redirectErrorStream(true).start()
                    val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
                    check(process.waitFor() == 0) { "改写 MSI ProductCode 失败：$output" }
                }
            }
        }
    }
}

// Only Setup.exe ships. The per-user MSI is its internal installation payload.
tasks.register<Exec>("packageWindowsSetup") {
    dependsOn("packageMsi")
    val compiler = cscPath
    val setupSource = file("packaging/Setup.cs")
    val msiDir = layout.buildDirectory.dir("compose/binaries/main/msi").get().asFile
    val output = layout.buildDirectory.file("compose/binaries/main/setup/Setup.exe").get().asFile
    inputs.files(setupSource, msiDir)
    outputs.file(output)
    doFirst {
        output.parentFile.mkdirs()
        val msi = msiDir.listFiles()!!.single { it.extension == "msi" }
        commandLine(compiler, "/nologo", "/target:winexe", "/platform:x64", "/codepage:65001",
            "/out:$output", "/resource:$msi,payload.msi", setupSource)
    }
    doLast {
        check(output.length() in 1L until 100_000_000L) { "Setup.exe 超出 Gitee 单文件限制" }
    }
}
