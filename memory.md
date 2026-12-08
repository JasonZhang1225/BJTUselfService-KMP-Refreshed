# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-08）
>
> - 开发分支 `feat/2.0.4-dev`，版本 **2.0.4-Alpha / Build 49**。最新正式版为 `v2.0.3-KMP`，2.0.4 尚未发布。本轮整合发生在开发分支，仍待合入 `main`。
> - 本轮合入作业路由和分栏（`048e7726`）、移动端回放（`17dc86cf`）、课程进度环和键盘焦点（`9d5f2cc7`）、Expressive 设计规范 §8（`e002e75f`）、桌面窗口标题栏（`21803848`）。同时恢复了登录状态机的原有回归测试，修正 Windows CLI 冒烟测试的 schema 断言。
> - 12 月 7 日已合入首页手动作业详情、离线缓存恢复、课程状态卡和登录品牌区（`1ba9c08f` → `9c541f6b` → `2670afff` → `8f345acd`）。当天的四端安装包校验值在 `.artifacts/release-2.0.4/SHA256SUMS.txt`，这批包早于本轮整合。
> - 待验收项目见 [2.0.4 看板](docs/plans/2.0.4-pending.md)。[版本说明](docs/releases/v2.0.4-KMP.md) 与应用内离线更新日志同步。
> - **iOS 回放真机卡死（2026-12-08，已验收，未提交）**：分支 `t3/fix-ios-replay-playback-stuck`。已修复 tick 死锁、诊断 `NSLog` SIGTRAP、双路/全屏布局和返回详情页空白。真机已验收双路起播与 seek、竖屏/全屏布局、单路课节加载到 Ready；飞行模式错误态按用户要求跳过。改动未 commit/push。

## 本轮验证

- Windows 上运行 `./gradlew :shared:desktopTest :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :androidApp:assembleDebug --offline --no-configuration-cache --continue`。Android Debug、Windows 与桌面编译通过。桌面共 1,933 项，7 失败、1 跳过，失败为下文 6 项 Windows 环境差异和既有 `IndependentAssignmentScrollToTopTest` 矮窗触区回归。
- `multiplatform/remote-site-template` 的 `npm test` 107 项通过。两份工作流 YAML 可解析，`git diff --check` 与 `python scripts/sync-bundled-changelog.py --check` 通过。
- macOS/iOS 原生编译、模拟器交互和整合后安装包由远端构建及后续实机验收覆盖。

## 进行中

- **iOS 课程回放真机播放卡死修复**：分支 `t3/fix-ios-replay-playback-stuck`，改动文件 `multiplatform/shared/src/iosMain/.../player/IosPlaybackEngine.kt`（未提交）。根因：`onTick` 只挂 `addPeriodicTimeObserverForInterval`，未起播时该回调不随播放时间轴触发；而 `resumeApplied` 又只在 tick 的 `applyResume()` 里设置，`play()` 被 `startPlaybackIfReady` 的 `resumeApplied` 条件拦下，形成「等 tick → 等起播」死锁，`item.status/error` 也无人轮询。修复：主队列 `dispatch_after` 每 0.5s tick；20s 未 ready 与 30s 无进度报错；seek 完成回调不再以 `finished=true` 为前提。验证：Windows 定向桌面回放测试 34 项（`PlaybackPlayerControllerTest` 10、`PlaybackPlayerRequestTest` 5、`CoursewarePlaybackTest` 15、`PlaybackScreenModelTest` 4）0 失败；Mac `:shared:compileKotlinIosArm64` 通过，Xcode Debug 真机包构建成功（`BUILD SUCCEEDED`），devicectl 已装到 iPhone SE 3（`00008110-001564EE34C2401E`，2.0.4/49）。真机首次进入播放页崩溃，三份 `.ips` 栈一致定位为诊断日志里的 `NSLog("%@", KotlinString)`（ signaled SIGTRAP），改为只走 `println` 后恢复。随后实测两路 HLS（教师+课件）均 `item.status=readyToPlay`、`tc=playing(2)`、进度 0.7s→19.3s 连续推进、无 itemError。剩余：单路课节、断网 20s 超时提示、seek 后继续播放。真机又反馈竖屏两路中间黑条过大、全屏左右有黑条：已把 `IosPlaybackLayersView` 从“每路占半屏再 contain”改为按 `AVPlayerItem.presentationSize` 比例排列 pane（2pt 间隔、整组居中，16:9 兜底），并加 `[ReplayLayout] bounds/frames` 日志；全屏日志确认 `bounds=635×375pt`（屏幕 667×375pt），左右各 16pt 来自 `SafeAreaComposeHost` 把 Compose 内容约束进横屏安全区。已让播放器路由不走该安全区宿主（视频全宽，页内控制条仍按 `safeDrawing` 让开），并在 `App.kt` 的旧壳回退路径对 `PLAYBACK_PLAYER_ROUTE_ID` 跳过水平 safe padding。真机 `[ReplayLayout]` 已确认：竖屏 `bounds=375×667pt`、两路 210.9pt 高、中间 2pt；全屏 `bounds=667×375pt`（满宽）、两路 332.5pt 宽、左右条子消失。随后真机又报：退出播放器返回详情页/选下一节时详情页全黑。定位为 `PlaybackDetailWorkspace` 的 `onDispose { model.clearSelection() }` 在原生推入播放器时清空了选中课节与详情，回来 `lesson == null` 直接不渲染；已移除该清空，并在无选中时显示“请选择课节后查看回放”占位。真机复测详情页已恢复内容；单路课节（`streams=1`）进入 Ready，竖屏/全屏布局正常（日志未见 playing，用户未点播放）。用户明确跳过飞行模式错误态测试。全屏退出后曾出现一次宽屏双栏裁切、回到“应用”页后恢复，未专项复现或修复。Mac worktree：`~/bjtuss-wave6/.artifacts/tree/claude/ios-replay-debug/wt`；构建日志、Console 与崩溃报告同目录 `ios-replay-debug/`。
- 五个分支已纳入开发主线，对应本地工作树与分支引用已清理。旧工作树的截图和诊断保存在 `.artifacts/retired-2.0.4-worktrees/`。桌面标题栏与播放器全屏在 `ShellLayout` 合并，保留宽屏作业详情路由。iOS 课程圆环保留分支的泛型图标修复及课前递减、课中递增语义。
- `a40893e0` 已推送；远端仅 `main` 与 `feat/2.0.4-dev`。[KMP package](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/actions/runs/48039556806) 的 Android APK、Windows MSI、macOS DMG 已通过，iOS 在 `:shared:compileKotlinIosArm64` 失败。`DesktopWindowChrome.kt:68` 在 commonMain 调用 JVM 的 `System.currentTimeMillis()`，`PlaybackGestureSystem.ios.kt:47` 的 `outputVolume` 未被当前 Kotlin/Native 绑定解析。更早的 iOS 失败另有 runner 下载连通性、已修的 `putIfAbsent` 编译问题、Release 链接堆耗尽以及未定位根因的 120 分钟超时。正式发布日期和下载直链待确定。
- iOS 编译修复纳入 `feat/2.0.4-dev`。标题栏双击用跨平台单调时钟保留 500 ms 窗口，iOS 播放器补导入 `platform.AVFAudio.outputVolume`。用 Kotlin/Native 2.4.10 的 `konanc -produce library -Xmetadata-klib` 验证音量 API 在 `ios_arm64` 与 `ios_simulator_arm64` 均可解析。Windows 本机的 `:shared:desktopTest` 定向 21 项、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:androidApp:assembleDebug` 通过。Mac SSH 超时，完整 Xcode 构建、IPA 链接、iOS 真机音量手势仍待验证。此前安全检查在同两处 iOS 编译错误及已知矮窗回顶测试上失败。
- [KMP package #174](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/actions/runs/48056393249) 在 `cfc23908` 上通过 iOS ARM64 源码编译，随后 `:shared:linkReleaseFrameworkIosArm64` 的 Kotlin/Native 优化耗尽 JVM 堆。iOS 打包任务已单独将 Gradle 堆上限由 4 GiB 提到 6 GiB，并设单 worker。覆盖预链接和 Xcode 内发起的 Gradle；本机用工作流实际生成的 `GRADLE_OPTS` 运行 Gradle 9.3.1 验证两项设置生效，[KMP package #175](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/actions/runs/48070071553) 已成功产出 IPA。iOS job 耗时 44 分 36 秒，其中 Kotlin 框架步骤 41 分 40 秒，进入 Release 链接到 Gradle 成功约 36 分 32 秒，Xcode 1 分 50 秒。Gradle 与依赖缓存已命中，Release 框架本轮重新链接。[安全检查 #348](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/actions/runs/48056393391) 已完成 iOS 模拟器测试，失败项仅为 macOS 上已知的 `IndependentAssignmentScrollToTopTest`。
- **iOS CI 重跑提速（已本地提交，待远端验证）**：`BJTU_PACKAGE_BUILD_ID` 此前每轮写入共享 Kotlin 源码，导致同一提交重跑也会使编译及 Release 链接缓存失效。iOS CI 现在使用稳定的框架输入，将实际运行号写入 IPA 宿主的 `Info.plist` 后签名。iOS 链接成功后立即保存独立 Gradle 缓存。两组运行号验证生成源码哈希一致，`:shared:compileKotlinDesktop` 均为 `UP-TO-DATE`；正常模式仍生成 CI 编号或本地时间戳。桌面定向测试 20 项及 Android Debug、Windows 和桌面编译通过，iOS plist 读取代码通过两种 ARM64 目标的独立类型检查。Mac SSH 超时，完整 IPA 签包和跨 runner 的 `linkReleaseFrameworkIosArm64 FROM-CACHE` 待以同一提交两次 Actions 打包验证。真正改到 Kotlin 框架输入时仍会重链。
- Windows 版标题栏依赖 JBR。此前分支已用 JBR app image 验证标题栏拖动、双击最大化、Snap Layouts 和 150% 缩放下的控制按钮。实机拖边缩放仍有画面撕裂，详细边界见看板。

## 日常维护备忘

- Windows 本机使用 `C:/Users/zjg/jdk21/jdk-21.0.8+9` 与 `C:/Users/zjg/Android/Sdk`。出 Windows 包时 `WINDOWS_PACKAGE_JAVA_HOME` 使用完整 JBR SDK。Windows 的 `python3` 是应用商店占位程序，生成应用内更新日志用 `python` 并设置 `PYTHONUTF8=1`。
- Windows 全量桌面测试已有平台差异。包括 `DesktopAgentIntegrationTest` 3 项、`MacUninstallCleanerTest` 2 项及 `StorageMaintenanceTest` 软链接权限用例 1 项。宽屏无窗口渲染证据放在 `.artifacts/`。
- macOS / iOS 构建和模拟器需要 Mac。Mac 仓库副本在 `~/bjtuss-wave6`，JDK 21 在 `~/.gradle/jdks/eclipse_adoptium-21`。
- 物理实验、演示实验、物理在线需校园网。物理实验主域名失败或 6 秒超时会回退到现有 HTTP 地址。智慧教学直连 module 28 跳旧 CAS 时走本科服务平台 `jwcZhjx`。教务拒绝 443 连接时保留离线缓存。
- 会话过期且学校要求验证码时，后台静默恢复会停下交给用户。
