# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-09）
>
> - 开发分支 `feat/2.0.4-dev`，版本 **2.0.4-Alpha / Build 49**。最新正式版为 `v2.0.3-KMP`，2.0.4 尚未发布。本轮整合发生在开发分支，仍待合入 `main`。
> - Sites 同步收口在 `feat/remote-site-template-refresh`（基于 2.0.4 开发线），统一 **2.0.4-Alpha / 模板 2.0.4**，未提交；第一批 Dashboard/MCP/按来源合并/安装提示词 + 第二批 P1-2/P1-1/P2-1（0007 用户态、App 轻量同步）已完成，`npm test` 120 项、模板构建/打包、App 共享测试与桌面/Windows/Android 编译已通过。
> - 12 月 9 日开发线合入桌面与移动端回放（`af2253fd`，包含桌面回放分支）、课表周次胶囊自适应（`95fdb38c`）、矮屏登录与首页课程卡（`5b7a5099`）。保留 iOS 回放分支作为后续实机迭代工作树。
> - 本轮合入作业路由和分栏（`048e7726`）、移动端回放（`17dc86cf`）、课程进度环和键盘焦点（`9d5f2cc7`）、Expressive 设计规范 §8（`e002e75f`）、桌面窗口标题栏（`21803848`）。同时恢复了登录状态机的原有回归测试，修正 Windows CLI 冒烟测试的 schema 断言。
> - 12 月 7 日已合入首页手动作业详情、离线缓存恢复、课程状态卡和登录品牌区（`1ba9c08f` → `9c541f6b` → `2670afff` → `8f345acd`）。当天的四端安装包校验值在 `.artifacts/release-2.0.4/SHA256SUMS.txt`，这批包早于本轮整合。
> - 待验收项目见 [2.0.4 看板](docs/plans/2.0.4-pending.md)。[版本说明](docs/releases/v2.0.4-KMP.md) 与应用内离线更新日志同步。

## 本轮验证

- 12 月 9 日整合后，`:shared:desktopTest` 对回放、课表胶囊、登录、首页课程卡和打包配置运行定向测试，166 项中 165 通过、1 跳过；`:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 均通过。`node --test multiplatform/shared/src/desktopTest/javascript/PlaybackWebPlayer.test.cjs` 27 项全通过。iOS/macOS 原生构建由 KMP package 验证。
- 保留 `t3/fix-ios-replay-playback-stuck` 并快进到最新开发提交。其余三个已合入的工作树和本地分支已清理，原截图和诊断归档在 `.artifacts/retired-2.0.4-worktrees-2026-12-09/`。
- Windows 上运行 `./gradlew :shared:desktopTest :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :androidApp:assembleDebug --offline --no-configuration-cache --continue`。Android Debug、Windows 与桌面编译通过。桌面共 1,933 项，7 失败、1 跳过，失败为下文 6 项 Windows 环境差异和既有 `IndependentAssignmentScrollToTopTest` 矮窗触区回归。
- `multiplatform/remote-site-template` 的 `npm test` 107 项通过。两份工作流 YAML 可解析，`git diff --check` 与 `python scripts/sync-bundled-changelog.py --check` 通过。
- macOS/iOS 原生编译、模拟器交互和整合后安装包由远端构建及后续实机验收覆盖。

## 进行中

- **Sites 同步封箱（`feat/remote-site-template-refresh`，未提交）**：统一发布版本 `2.0.4-Alpha`、模板指纹 `2.0.4`；Dashboard 首屏未来 7 天 DDL、默认未交、状态（含已忽略）/来源/搜索筛选、默认隐藏未预约实验、手动作业增改完成删除、30 秒增量刷新保留筛选/展开/滚动；MCP 18 个工具（含手动作业写入与单条 `get_assignment`），`get_homework` 支持 limit/keyword，`get_status` 带版本与忽略计数；`latestSnapshot()` 按具体来源合并并跳过已关闭来源。新增 `0007_user_sync_state.sql` 与 `/api/v1/{device,owner}/user-state`：学校作业忽略/完成覆盖与回放续播按 key LWW，`cleared`/`position_ms=0` 为墓碑；Dashboard/MCP 将 ignored 排除出未交与 DDL，回放最多 500 条、覆盖最多 2000 条。App 端：`AssignmentCompletionStore` 增加可持久化的毫秒时间戳与远端合并，`PlaybackPositionStore` 增加同步条目/墓碑，`RemoteUserStateSync` 走轻量通道；手动作业/忽略改动防抖 2.5 秒上传，回放暂停/离开页面立即、播放中每 60 秒节流，进入作业/回放页与回前台 30–45 秒冷却拉取；`RemoteSetupGuide` 已同步 18 工具与 0007。验证：`npm test` 120 项全过、`npm run build` 与 `package-template.mjs` 通过；App `:shared:desktopTest` 1,967 项中 1,959 通过、1 跳过、7 个 Windows 环境/既有矮窗触区失败（`DesktopAgentIntegrationTest` 3、`MacUninstallCleanerTest` 2、`StorageMaintenanceTest` 1、`IndependentAssignmentScrollToTopTest` 1），新增/定向同步测试全过；`:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 通过。iOS/macOS 原生构建与真实 Site/D1 部署、真机验证仍未做。
- 桌面包压缩试验。DMG 由 UDZO/zlib 9 改用 ULMO/LZMA，转换后先运行 `hdiutil verify`；MSI 的内嵌 CAB 改用 WiX 高压缩级别，沿用现有安装器结构。基线 #176 的实际 DMG 为 91,297,806 字节，MSI 为 97,923,072 字节。本机用其同一批 288 个文件通过 `makecab` 重打，MSZIP 96,334,745 字节 / 29.0 秒，LZX 81,205,630 字节 / 141.4 秒，LZX 解包后逐文件 SHA-256 与原文件一致。定向 `:shared:desktopTest --tests '*SecurityReleaseConfigTest*'` 通过。待 #176 结束后触发新构建，对比真实包大小与耗时。

- 课程回放各端限选两路。桌面浏览器播放器支持 Safari 原生 HLS、Chromium 内联 hls.js、双路同步和键鼠控制。iOS 修复起播卡死与长按倍速误判结束，早先的真机验证见原始提交。本轮三端改用离屏预览解码，补了缓存和卡片布局，合并后仍需 iOS/macOS 打包与真实流验收。课表胶囊在窄屏省略日期并适配动态字号，登录页和首页课程卡兼顾 SE 矮屏。
- Windows 打包 JBR 可由用户级 Gradle 属性 `WINDOWS_PACKAGE_JAVA_HOME` 指定，优先使用同名环境变量。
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
