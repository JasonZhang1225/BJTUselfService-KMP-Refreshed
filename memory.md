# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-10）
>
> - 开发分支 `feat/2.0.4-dev`，版本 **2.0.4-Alpha / Build 49**。最新正式版为 `v2.0.3-KMP`，2.0.4 尚未发布。本轮整合发生在开发分支，仍待合入 `main`。
> - 审计修复分支 `feat/remote-site-template-refresh` 已合入 `feat/2.0.4-dev`，基线 `22166d82`，版本 **2.0.4-Alpha / 模板 2.0.4**。九项审计修复与回归验证已获用户确认；私人 Site 已于 2026-12-10 原地升级（Site 版本 11，源码 `56f7fb21`，最终树等价 `668e086f`），仍待随开发分支合入 `main`。
> - 12 月 10 日 `t3/macos-topbar-align-zoom`（macOS 宽屏顶栏贴合与双击缩放）与 `t3/unify-home-morphing-flower-quotes`（首页空闲态小花与趣味文案）已合入 `feat/2.0.4-dev`。
> - 12 月 9 日开发线合入桌面与移动端回放（`af2253fd`，包含桌面回放分支）、课表周次胶囊自适应（`95fdb38c`）、矮屏登录与首页课程卡（`5b7a5099`）。保留 iOS 回放分支作为后续实机迭代工作树。
> - 本轮合入作业路由和分栏（`048e7726`）、移动端回放（`17dc86cf`）、课程进度环和键盘焦点（`9d5f2cc7`）、Expressive 设计规范 §8（`e002e75f`）、桌面窗口标题栏（`21803848`）。同时恢复了登录状态机的原有回归测试，修正 Windows CLI 冒烟测试的 schema 断言。
> - 12 月 7 日已合入首页手动作业详情、离线缓存恢复、课程状态卡和登录品牌区（`1ba9c08f` → `9c541f6b` → `2670afff` → `8f345acd`）。当天的四端安装包校验值在 `.artifacts/release-2.0.4/SHA256SUMS.txt`，这批包早于本轮整合。
> - 待验收项目见 [2.0.4 看板](docs/plans/2.0.4-pending.md)。[版本说明](docs/releases/v2.0.4-KMP.md) 与应用内离线更新日志同步。
> - 12 月 10 日：原私人 Site 原地升至 **2.0.4-Alpha**（站点版本 8；基于 Site 源码 `e00df19` 增量提交 `5bf3a0d`，部署 `appgdep_6b198f5ba9a081918d6669d2f28b755e`）。保留 owner-only 受众、Site ID、D1 `DB` 绑定和 MCP 能力；D1 从 `0006` 增量迁移到 `0007`，原 6 台设备、6 份快照和 14 个附件仍在，`manual_assignment_schema=2`、`user_sync_schema=1`。浏览器 owner 会话验证 `/api/v1/health` 返回 200 与 `releaseVersion=2.0.4-Alpha`、`templateVersion=2.0.4`。正式插件 `plugin_asdk_app_sites_966721eea194819196243f9e6759b1a1` 仍是 `2.0.5-Alpha`；Plugin Creator 拒绝降级到 `2.0.4-Alpha`，新版 SKILL 尚未同步。未触碰 GitHub `main`，未轮换设备 Token。

## 本轮验证

- 12 月 10 日 Site 验收（v8）：`npm test` 120 项通过，`npm run build` 通过；部署后 `/api/v1/health` 为 200。`/dashboard` owner 会话验证未来 7 天 DDL、未交分组、手动作业入口和全部筛选下的已忽略分组；手动作业测试项创建、完成、删除均为 200，最后保留删除墓碑；用户态 API 读写通过并清除临时忽略状态。`get_homework` 默认 limit=50，`get_status` 返回模板 2.0.4。MCP 源码列表本地列出 18 个工具，线上 `/mcp` 直连受私人访问层 401 阻挡。插件版本回退被平台拒绝，需平台支持的 release rollback 才能完成插件对齐。
- 私人 Site `bjtu-agent-remote-baizhou-2026` 随后再次原地升级到审计修复树：Site 版本 11，源码 `56f7fb21cd5075aed8a87d966ad37d0078bc1416`，最终树与 `668e086f` 逐文件一致（仅 `.openai/hosting.json` 保留原 `project_id`），部署 `appgdep_6b1a4a29476481918243a91e410adf7f` 成功。D1 `sqlite_master` 确认 `user_assignment_overrides`、`playback_progress` 及两条 `updated_at` 索引；`template_meta` 为 `0007` / `user_sync_schema=1` / `manual_assignment_schema=2`。health 200（`2.0.4-Alpha / 2.0.4`）；owner `user-state` 读写 200；测试回放写入后已物理清理，`playback_progress` 为空；临时忽略 `course_platform:7368` 后 `get_calendar` 截止 3→2，清除后恢复 3；6 台设备、6 份快照、14 个附件保留，老设备令牌摘要未变。仅拥有者的临时 schema 探针已回退，线上插件未动。
- 审计分支：`npm test` 133 项全通过，`npm run build` 通过，`package-template.mjs` 以 Git for Windows GNU tar 打包并校验；桌面浏览器回放 JS 27 项全通过。 `:shared:desktopTest` 定向 333 项（332 通过、1 个 Windows 原生回放预览测试跳过）；`:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 均通过。iOS 两个 ARM64 目标通过摘要 API 类型检查，Windows 设备面板的 Android 模拟器 ADB 超时，恢复后仍离线。

- 12 月 9 日整合后，`:shared:desktopTest` 对回放、课表胶囊、登录、首页课程卡和打包配置运行定向测试，166 项中 165 通过、1 跳过；`:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 均通过。`node --test multiplatform/shared/src/desktopTest/javascript/PlaybackWebPlayer.test.cjs` 27 项全通过。iOS/macOS 原生构建由 KMP package 验证。
- 保留 `t3/fix-ios-replay-playback-stuck` 并快进到最新开发提交。其余三个已合入的工作树和本地分支已清理，原截图和诊断归档在 `.artifacts/retired-2.0.4-worktrees-2026-12-09/`。
- Windows 上运行 `./gradlew :shared:desktopTest :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :androidApp:assembleDebug --offline --no-configuration-cache --continue`。Android Debug、Windows 与桌面编译通过。桌面共 1,933 项，7 失败、1 跳过，失败为下文 6 项 Windows 环境差异和既有 `IndependentAssignmentScrollToTopTest` 矮窗触区回归。
- `multiplatform/remote-site-template` 的 `npm test` 107 项通过。两份工作流 YAML 可解析，`git diff --check` 与 `python scripts/sync-bundled-changelog.py --check` 通过。
- macOS/iOS 原生编译、模拟器交互和整合后安装包由远端构建及后续实机验收覆盖。

## 进行中

- **Sites / App 全链路审计修复（已合入 `feat/2.0.4-dev`，私人 Site 已应用）**。Sites 修复 0007 分段与版本门控、Dashboard 编辑 CAS 与双击、空作业区和折叠保留、MCP 查询与校验、来源合并、用户态写入授权及覆盖裁剪。App 修复 upId 匹配、同步串行与防抖、迟到回执、用户态协议降级、本地回放进度持久化及专用授权。Site 在新版 App 首次配对时固定账号摘要，原有设备继续使用现有令牌。私人 Site 已于 2026-12-10 升级到该分支，仍待随开发分支合入 `main`；线上插件版本未动。
- **macOS 宽屏顶栏贴合与双击缩放（已合入 `feat/2.0.4-dev`）**：侧栏保留 32.dp 红绿灯避让，主内容顶栏改为 6.dp 呼吸边距 + 52.dp 内容行；macOS 宿主注入拖动/双击，双击只在浮动与 `MAXIMIZED_BOTH` 间切换（不进全屏），顶栏空白、侧栏顶部与宽屏登录页均支持，按钮点击不误触发。验证：Windows 定向/渲染回归与三端编译通过；Mac 定向测试、`:desktopApp:createDistributable` 与最小窗口 smoke（双击缩放/还原、`fullscreen=false`、拖动回调）通过。未验证：真实连续鼠标拖动手感与整壳红绿灯对齐需实机目视。日志 `.artifacts/macos-topbar-zoom/`。
- **首页空闲态升级（已合入 `feat/2.0.4-dev`）**：新增 `MorphingFlower`（5 种极坐标花形 Morph、20 秒/圈自转、6.5 秒呼吸变形、点按 +90° 临界阻尼旋转，`LocalReduceMotion` 下静止）与 `HomeIdleQuotes.kt`（7 桶判定、`URGENT_DDL` 固定用于 48h 卡、`{count}`/`{ddlCount}`、会话级 Shuffle Bag 与「同桶刷新不跳句」）。48h 卡顶部色块右侧嵌入小花、下方内嵌两行文案框；纯空态横幅改为小花 + 两行文案，均无独立叠加的 24h/空态横幅。主行改用 `TextAutoSize.StepBased` 15→11.5.sp 单行缩字、固定 22.5.dp 行高，375dp 最长句已渲染确认无折行。验证：`:shared:desktopTest` 定向（新文案/渲染、首页锚点、折扣提醒、作业路由、WaveB、AppRuntime 首屏）通过；`:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 通过。渲染图在 `.artifacts/home-morphing-flower/ui/`（含浅紫/暖桃/深色、形态 A/B 与最长句）。iOS/macOS 原生构建待 CI/实机验证。本机已用 `:androidApp:assembleRelease` 打出 arm64-v8a Release APK，复制为 `~/Downloads/BJTUSelfService-KMP-2.0.4-Alpha-home-idle-20261209-233647-arm64-v8a.apk`（7,584,851 字节，SHA-256 `9ec34c6bb832deb563b542f8741dbeb932039891673a9eaf1fb055536b44a9b3`），签名证书 SHA-256 `5d0dabc3…c773` 与共享上传密钥一致。
- 桌面包压缩试验。DMG 由 UDZO/zlib 9 改用 ULMO/LZMA，转换后先运行 `hdiutil verify`；MSI 的内嵌 CAB 改用 WiX 高压缩级别，沿用现有安装器结构。基线 #176 的实际 DMG 为 91,297,806 字节，MSI 为 97,923,072 字节。本机用其同一批 288 个文件通过 `makecab` 重打，MSZIP 96,334,745 字节 / 29.0 秒，LZX 81,205,630 字节 / 141.4 秒，LZX 解包后逐文件 SHA-256 与原文件一致。定向 `:shared:desktopTest --tests '*SecurityReleaseConfigTest*'` 通过。#176 全部成功后推送 `50255d60` 并启动 [#177](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/actions/runs/48224937688)。两种桌面包均成功。下载原文件实测 DMG 91,297,806 → 81,303,384 字节（−10.95%，以精确比率显示约 −10.9%），MSI 97,923,072 → 82,894,848 字节（−15.35%，约 −15.3%）。DMG 的 `hdiutil verify` 通过；MSI 的 288 个 CAB 文件由 MSZIP 切为 LZX。两轮 Windows 打包步骤 5分12秒 → 6分55秒，macOS 6分45秒 → 5分09秒，耗时受 runner 与缓存影响。未在本机交互安装测试。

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
