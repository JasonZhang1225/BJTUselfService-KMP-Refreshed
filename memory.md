# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-31）
>
> - 此分支从上游 `main` 的 `b4b0805` 分出。代码版本仍为 `2.0.5-Beta / Build 50`。上游 #120、#122、#123、#125、#127、#147、#150、#151 已合并。已有 Beta 标签不包含其后的修复。
> - 分支 `fix/compatibility-and-usability` 用于审查 #128–#146。已对首轮 6 个提交做兼容性复核，验证结果见下文。没有改标签、发布安装包、部署服务或修改线上配置。发布前需由维护者确认版本、热更基线及签名环境。

## 进行中

### 兼容性修复与回归范围

以下编号对应 [上游问题列表](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/issues)。#146 是索引。各项记录本分支的实际改动，仍需在上游逐项验收。

| 问题 | 已处理 | 仍需核对 |
| --- | --- | --- |
| #128、#137 | CLI 识别纯文本拒收、占位评分及旧编码启动脚本。上传或提交后回执不明（包括 POST 跳转）时停止自动重发，提示先刷新核对。退出保留手动作业、自选成绩、忽略状态，清缓存会重置选课与回放缓存。 | 学校真实回执。提交结果不明时先查作业状态。 |
| #130 | 完整安装包以 GitHub 同标签同名资产的 SHA-256 为准。Windows 和 Android 在安装前复核，macOS 检查代码签名完整性并保留隔离属性。 | 独立签名清单、发布者身份、Windows 签名、macOS 公证和真机更新。 |
| #131、#142 | 固定外部 Action 提交及 JBR 摘要，签名前校验版本和标签。扩大 Windows、Android、Worker 与播放器测试范围。发布、测试、镜像任务使用不同并发组。真实服务探测默认跳过。 | 按 [打包说明](docs/build/gitee-mirror.md) 设置受保护的 release 环境并迁移凭据，验证四端 CI。 |
| #132、#133 | 模型密钥绑定服务地址，解密失败时阻止覆盖和删除。远程任务按查询类型、设备及授权范围检查，日程查询出错时保留错误状态。 | 旧自定义服务或中转地址的密钥需要在管理页重新保存。站点升级后检查托管层身份与权限。 |
| #135、#136 | 小花生成词库时不读取预约或座位数据。限制 Android 文件授权和读取大小，清理 Windows DPAPI 明文缓冲区。 | 移动端缓存加密、备份及钥匙串策略未覆盖。 |
| #138、#140 | 限制周次展开、JSON 层数、节点数和响应字节数。富文本改用显式栈，部分解析移出主线程，减少回放连续写盘。物理实验附件及其跳转沿用大文件限制。 | 超大附件和长时间播放需要实机压测。 |
| #143、#145 | 修订版本和隐私说明，统一 19 个 MCP 工具的文档与测试，移除摘要中的私人部署标识。 | 历史标签、个人笔记与仓库历史由原维护者决定如何处理。 |
| #144 | 恢复时逐文件核验，非关键冲突保留两份。卸载前的残缺备份可在归档失败后重试。播放组件复用前核对内容。 | 单实例仲裁、热更加载和真实迁移仍待复核。 |
| #129、#134、#139、#141 | 按原帖暂缓 macOS 闪烁。旧 HTTP 接口保留并在 README 提示。独立账号验证码流程补充回归用例。 | 尚未替换旧接口，iPad 宽屏弹层、无障碍、架构分层需单独处理。 |

### 首轮验证（Windows，JDK 21）

- 在英文路径的独立副本运行 Gradle，改动文件逐字节核对。共享模块 `:shared:desktopTest` 选跑 95 个测试类，776 项通过，10 项在线探测跳过。完整 `:windowsApp:windowsTest` 119 项通过，2 项硬件或在线测试跳过。Windows 原生播放组件编译成功。
- Android 的文件读取和已下载 APK 复核在 JVM 单独运行，6 项通过。Windows 命令行另测 437、936、1252、65001 代码页，核对中文参数、空格及特殊字符路径、退出码和原代码页。
- 两个 Worker 类型检查通过。Worker、站点与播放器使用 `node --test` 共 301 项通过。远程站点通过 `node scripts/build.mjs`。仓库根目录 `python -B -m unittest discover -s scripts/tests` 通过 82 项，跳过 9 项。版本和离线更新日志一致性检查通过。
- 本机没有 Android SDK 和 Xcode，跳过共享模块的跨平台依赖检查。未打四端包，未实测学校登录、提交、生产部署和真机安装。以上数字不重复累计前几轮的相同用例。

### 提交前审计复测（Windows，JDK 21）

- 共享桌面模块完整运行 415 组。首次仅有两项 macOS 卸载测试未考虑 Windows 无法删除正持有的锁文件。复现后增加 Windows 部分失败与后续清理断言，正式卸载逻辑不变。第二次完整测试中有一项页面状态用例等待瞬时时间值超时。改用明确的作业筛选变化，单独连续复测 30 次通过。最终运行 `:shared:desktopTest`，2569 项通过，11 项跳过。完整 `:windowsApp:windowsTest` 121 项通过，2 项跳过。
- 两个 Worker 类型检查、站点构建均通过。Worker、远程站点、网页播放器共 305 项通过。脚本测试 84 项通过、9 项跳过。Windows 默认编码和关闭 Python UTF-8 模式时均可生成并核对中文更新日志。各轮结果有重叠，不能相加。
- 使用英文路径副本，跳过跨平台依赖检查。后两次完整运行复用构建标识和 Windows 测试结果。未验证四端安装、学校真实业务、生产发布或密钥轮换。选择 Gitee 后，应用内完整安装包仍需从 GitHub 核对摘要。

### 上游历史开发记录

下列内容保留当时的验证环境与现象。原有“未提交”“未合入”及版本描述仅代表记录当日，当前合并状态见顶部摘要。

- **12 月 27 日 · macOS 稳定代码签名与跨版本钥匙串授权修复（基于 `origin/main` `c157ca41`）**：
  - 根因：`multiplatform/desktopApp/build.gradle.kts` 中 `FinalizeMacDistributable` 与 `FinalizeMacDmg` 两处均硬编码 `codesign --force --deep --sign -`，且 `FinalizeMacDmg` 在签名后再次改写 `Info.plist` / `InfoPlist.strings` 并 ad-hoc 重签，导致每次构建 DR 仅绑定 `CDHash`、跨版本升级重复触发钥匙串授权。
  - 改动：新增 `multiplatform/desktopApp/packaging/macos/entitlements.app.plist`（仅主 App 使用 `allow-jit` / `allow-unsigned-executable-memory` / `disable-library-validation`）与 `multiplatform/scripts/macos_signing.py`（统一 `resolve`/`sign`/`verify`/`verify-dmg`/`compare-dr`，支持方案 D `self-signed` 优先及 `apple-development`/`developer-id`/`identity`/`adhoc`，精确 CN/SHA-1 匹配，身份缺失或不匹配直接失败且禁止回退，由内到外签名、绝不使用 `--deep` 签名、嵌套助手与 runtime 不继承宿主 entitlements）；更新 `desktopApp/build.gradle.kts`（同一配置贯穿 `FinalizeMacDistributable` 与 `FinalizeMacDmg`，资源与 plist 修改先于最终签名，`FinalizeMacDmg` 移除 post-sign 改写与 ad-hoc 重签改为复核）、`verify-apple-release-metadata.sh`、`kmp-package.yml`（可选临时钥匙串导入与 `always()` 清理，无密钥显式 `adhoc` 并告警，追加 `verify-dmg`）、`kmp-security-check.yml`（接入离线替身回归测试与无密钥冒烟校验）与文档 `docs/build/macos-signing.md`。Bundle ID、Keychain 服务名/ACL 与用户数据目录均保持不变。
  - 已验证：15 项 Python 离线签名回归测试通过。JDK 21 + jpackage 25 离线运行 `./gradlew :desktopApp:createDistributable -PmacosAppImageSmokeTest`，临时签名及 32 个嵌套组件校验通过。`packageDmg --dry-run` 确认任务顺序。
  - 补充验证：在主线 489689c4 叠加本 PR 的打包改动，发现 jpackage 将 DMG 内应用重建为临时签名。改用 ditto 复制已签名镜像后，JDK 21、jpackage 25、SDK 27 下 packageDmg 与最终只读 verify-dmg 均通过，应用镜像与 DMG 内应用 CDHash、DR、叶证书一致，32 个嵌套组件验签通过。独立测试条目在 Apple Development 两版间读写和删除通过，自签证书换版读取失败。未替换安装版，旧版真实条目迁移和异机仍待验证。
  - 审查修复与 rebase：已 rebase 至 `origin/main`（`489689c4`）并解决 `memory.md` 冲突；修复 `identity` 自动推断模式下 Developer ID 默认时间戳与 Hardened Runtime 不可绕过、区分 `Timestamp=` 与 `Signed Time=`、宿主 entitlements 精确匹配与嵌套为空、`verify-dmg` 逐架构校验 `vtool`、无证书分支传递 `HARDENED_RUNTIME`/`TIMESTAMP`、`--match-report` 透传锁定叶证书 SHA-1、测试环境变量隔离与 Windows 跳过及两份文档陷阱；rebase 后 18/18 离线签名回归测试、YAML 校验及 `:desktopApp:packageDmg --dry-run` 均通过（未重打完整 DMG，未用真实 Developer ID 签发时间戳）。

- **12 月 27 日 · 课表跨节考试/实验/演示实验拉通合并（本地未提交）**：保留 `scheduleEventCourses` 既有片段数据模型以兼容首页日程、小组件与现有测试；在 `CourseScheduleScreen.kt` 展示层新增 `buildDayColumnBlocks` / `assignDayBlockPlacements`，将同一考试、物理实验或演示实验在连续节次上的片段拉通为整块圆角卡片（含 `09:00–11:00` 跨 1/2 节、`14:00–16:30` 超出第 4 节 10 分钟消去底部碎条、`13:00–16:20` 跨 3/4 节、`10:10–12:40` 跨错峰间距、`19:10–21:40` 跨 6/7 节），桌面端与手机端共用同一套列坐标与 `staggerGap` 对齐；宽屏重叠按多列并排，手机端同槽两课维持上下等分、涉及跨节重叠时最多 2 列并将溢出收入「+N」弹层。
  - 验证：Mac `multiplatform/` 下 `ScheduleEventMergeTest`（7 项）等 17 个相关测试类共 153 项零失败零跳过；`MergedScheduleEventRenderTest` 渲染 8 张浅/深色手机与宽屏（含重叠与右栏详情）脱敏截图并人工核对；`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:androidApp:compileDebugKotlin`、`:shared:compileKotlinIosArm64`、`:shared:compileKotlinIosSimulatorArm64` 均成功。未重打 IPA/安装包，未在真机验收该项合并改动。

- **SE3 / 平板反馈，12 月 27 日**：ADB 读取平板同步面板，仅校历失败；bksy SemesterTranPage.aspx 实测 HTTP 200 正文 logintimeout，教务首页 SemesterHandler.ashx 有日期和第 15 教学周。新增仅本周回退、保留匹配缓存、禁止单周覆盖完整校历或导出；课表与校历拆开，MIS 依赖项和独立来源区分缓存、未执行与网络结果。
  - SE3 无线连接成功。安装版普通控制台无细节，LLDB 调试会导致设备卡顿，已退出。10:39 SE3 登录失败时 App 网络日志反复出现 leaf MissingIntermediate → ATS failed system trust → -9802 / -1200，0 字节。设备 log collect 忽略 predicate，已删除原始归档。新版启动时自动将随附 GeoTrust 中间证书加入 App 私有钥匙串，未增加信任根，未向现有设备手动写入。
  - 用户要求仅直接构建安装到 SE3、由本人试登录，成功后再打 17 Pro 包。原侧载版随后不在设备安装列表中，未执行卸载。用户登录 Xcode 后已用现有团队签名，xcodebuild Debug 真机构建、codesign 校验、devicectl 无线安装成功。首次打开曾被 iOS 拒绝，随后用户确认 SE3 登录成功。按要求未另跑补链后的独立测试。fix2 真机 Release 构建成功，SideStore ad-hoc 签名、App Group、主 App 与扩展版本、ZIP 完整性通过，附 SHA256SUMS.txt。

- **12 月 27 日 · PR #127 课表收尾（本地未提交）**：保留桌面三栏、周次胶囊及格内信息，恢复前往日期。设置 → 课程体验 → 课表着色在按课程类别（默认含图例）与按课程名之间切换，同名跨课号同色。周六、周日单独显隐（默认均显示，仅影响周网格）。两端使用 8dp 圆角与 2.5dp 间距，改进格内留白、孤字、等级后缀及教室号；合并同教师地点周次的无冲突连堂，详情保留各节时间。
  - 验证：Mac / Windows 独立目录课程及缓存测试均为 334 项零失败。设置分组测试改用周末相邻两行校验 2dp 间距并新增两档配色和独立周末切换交互，Mac `:shared:desktopTest -x :shared:generatePackageBuildInfo` 复用构建标识，2540 项中 2539 通过、WindowsPlaybackPreviewTest 跳过 1 项。Windows 早期全量运行有文件、同步等失败及并行编译干扰，独立目录重跑 Course、CacheStoreTest 和 SettingsGroupLayoutTest 共 345 项零失败，未确认 Windows 全量。模拟器签名构建成功；iOS 设备工具安装超时，Android 独立脱敏预览包安装后打开与快照超时，截图用共享 Compose 手机尺寸及三栏渲染，无真机结论。
  - 验收包：Windows 原生 SSH 工作目录 `.artifacts/tree/codex/p127final`，Android Release arm64 APK 通过 apksigner 验签。Windows 直接通过 JBR 执行项目 shim 生成的 jpackage 参数，SSH 下 Windows Installer 服务无法执行 ICE，使用 WiX light -sval 链接，沿用 rewrite-msi-product-code.ps1 与 Setup.cs，验证 MSI 表可读及内嵌载荷哈希。未实装。macOS packageDmg、hdiutil verify、codesign 验证成功。iOS Release 临时使用 8GB Gradle 堆、1 worker，真机未签名构建后按 SideStore 流程 ad-hoc 签名，校验宿主与扩展版本、App Group、签名及 ZIP。两台均未实装交付包。

- **#124 iOS 登录及 PR #127 反馈（fix1）**：17 Pro 与 SE3 反馈 MIS 无法登录及 CITEL 失败。直连 MIS、CITEL 均仅下发同一张通配叶证书；SSO 与 AA 为三张。Swift 对两个精确主机的 443 端口优先用配套中间证书建链，沿用原策略和系统根，失败回退系统处理。Mac URLSession 实测 MIS → SSO、CITEL 登录前 GET 均为 200，错误主机及无效签发者负例通过；未验证两台手机提交凭据。同步详情区分证书、响应异常、普通网络错误，并显示 CITEL 失败原因。
  - 课表复用覆盖今天的校历缓存定位当前周和考试、实验，不阻断联网校准。移除日列表和嵌套的回本周按钮，仅真实当前周显示「本周」。第二节错峰课整体下移 8dp，保留高度并给第三节预留间隔。
  - fix1 验证：Mac `:shared:desktopTest -x :shared:generatePackageBuildInfo` 全量 2541 项，2540 通过、1 跳过；Windows 原生 SSH 独立目录 `p127fix1` Android Debug、Windows 宿主编译成功，启动测试原先将首个请求后的并发请求误判为重复，改为账号停止后校验各地址只请求一次及全部取消，专项复跑 521 项通过。Xcode 签名模拟器及真机 Release 构建成功，SideStore 包已核对宿主/扩展版本、签名、App Group 和压缩完整性，两机 8 个文件 SHA-256 一致。未在两台 iPhone 验证登录或侧载，未重发其他端安装包。

- **12 月 24 日 · 课程平台提交作业时误报通道受限（`homeworkfix`）**。无登录态只读访问本科平台课程入口，两组请求头均收到 302 到同源 HTTPS `/CommonLogin.aspx`。原握手将登录页当成越界地址，跳过会话恢复。仅识别该精确登录页并停止跟随，交回现有单次恢复流程，保留其他跳转限制。提交错误提示去除已分类异常的内部类名和默认消息。未获取截图设备的跳转链，未向学校上传或提交文件。
  - **PR #120 对照**。在 `.artifacts/homeworkfix/` 隔离加载合入前 `dcec954`、合入后 `8631420` 的握手和端点源码，与工作区共用脱敏模拟响应。主入口 403 且备用入口要求登录时，三者分别返回会话失效、通道受限、会话失效。主入口 503 且备用入口要求登录时，两版均误报通道受限，本地修复返回会话失效。12 月 23 日 `8be7433` 调整的上传超时重试发生在握手之后。未改上传接口或重试次数。
  - **验证**。Windows JDK 21，`multiplatform/` 下 `.\gradlew.bat --offline --no-configuration-cache --console=plain --continue :shared:desktopTest --tests "*Homework*" --tests "*SmartPlatform*" --tests "*SessionRefreshCoordinatorTest" --tests "*SchoolResponseClassifierTest" --tests "*AssignmentUploadUiTest" --tests "*CoursewareRemoteDataSourceTest" --tests "*CourseScheduleRemoteDataSourceTest" :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :androidApp:assembleDebug` 成功，26 个测试类 170 项通过。arm64 Debug APK 经 `apksigner verify` 校验通过。桌面离屏查看错误提示浅色宽屏与深色窄屏 1.5 倍字体。未验证手机实际交互、登录态实网提交、iOS 和 macOS 原生运行。

- **12 月 23 日 · 2.0.5-Beta 版本号升级、Windows CI `JpackageShim` 修复、首页公告展示优化与发布说明（`feat/2.0.5-dev`，未合入 `main`）**：
  - **Windows `JpackageShim.cs` 与英文系统代码页修复**：GitHub Actions `windows-latest` 进程环境块同时存在 `Path` 与 `PATH`，`.NET Framework 4.x` 访问 `ProcessStartInfo.EnvironmentVariables` 会抛 `ArgumentException`，改为 `Environment.SetEnvironmentVariable(...)`；同时 `jpackage` 启动器（`交大自由行 KMP.exe`）在非中文系统代码页（`en-US CP1252`）下会把 `-Djpackage.app-path` 中的中文转成 `?` 导致 `WindowsBootstrapMain.resolveAppDir()` 抛 `InvalidPathException`、`Setup.exe --verify-stage` 返回 1，已在 `WindowsBootstrapMain.java`、`WindowsSetupUpdater.kt` 与 `WindowsRemoteAgent.kt` 增加 Win32 UTF-16 `ProcessHandle.current().info().command()` / `CodeSource` 回退修复，并在 `Setup.cs` 与 `kmp-package.yml` 补齐 `--verify-stage` stderr 诊断；同步为 `kmp-package.yml` 与 `kmp-security-check.yml` 的 Android/Windows 任务改用带 `restore-keys` 兜底的显式 Gradle 依赖缓存以防版本改写后整盘失效撞上限流。
  - **首页公告提升与时间格式化**：在 `HomeWorkspace` 主锚点卡片正上方新增单行紧凑 `HomeAnnouncementBar`（仅在有未读活跃公告时出现，按置顶 > 级别 > 优先级 > 发布时间倒序，无 `·` 分隔符），点击打开 `PublicDataAnnouncementSheet`（手机走 `AppleSheet`，宽屏走 `AppleSheetOrAlert`）支持切换全部活跃公告、安全打开 HTTPS 外链与「我知道了」标记已读；已读集合按公告 `id`（缺省回退稳定哈希）持久化于 `CacheStore` 并在离线冷启动与刷新失败时保留；设置页 `PublicDataSourceCard` 保留全部历史公告入口、支持点开重看已读公告并将原始 ISO 时间格式化为人类可读本地时间（同年 `12月23日 10:32`，跨年带年份）。
  - **版本号与发布说明**：全仓版本升至 `2.0.5-Beta / Build 50`（Android `versionName`、`AppUpdateChecker.CURRENT_VERSION`、`remote-site-template`、测试与 `hotpatch-baseline.json`；三段数值版本保持 `2.0.5` / Build `50`），新增 `docs/releases/v2.0.5-Beta.md` 并同步 `BundledChangelog.kt`。
  - **验证**：`PYTHONUTF8=1 python scripts/sync-bundled-changelog.py --check` 通过；`python -B -m unittest discover -s scripts/tests` **69/69 通过**；`multiplatform/remote-site-template` `npm test` **145/145 通过**；`multiplatform/` JDK 21 运行 `:shared:desktopTest`（25 个测试类 **159/159 通过**，含 `PublicDataAnnouncementsTest` / `PublicDataSourceRepositoryTest` / `PublicDataUiTest` / `SecurityReleaseConfigTest` / `AppUpdateCheckerTest` / `MobileRemoteAgentTest`）、`:windowsApp:windowsTest --tests '*.windows.update.*'`（9 个测试类 **69/69 通过**）、`:windowsApp:compileJpackageShim`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:androidApp:assembleDebug` 全部通过，并检查了深浅色与首页公告条离屏渲染图。未验证 iOS/macOS 真机与模拟器交互（交由 GitHub Actions `kmp-security-check` / `kmp-package` 及实机验收）。

- **12 月 23 日 · 选课课表关闭期误报“结构变化”修复（`feat/2.0.5-dev`，未合入 `main`）**：
  - 通过 `kimi-webbridge` 实测教务系统确认：本学期课表 `stuschedule/`、`room_view` 与 `bksy` 校历均正常，但选课轮次结束后 `courseselecttask/schedule/` 返回 HTTP 200 无表格页（「选课课表已关闭：请耐心等待~」），`absent_list/` 同步返回「冲突查询已关闭」；原 `SchoolCourseScheduleRemoteDataSource.fetchSchedule()` 无条件把无表格当成 `MALFORMED_RESPONSE`，拖垮整份「课程表与校历周数」同步。
  - 改动：`CourseScheduleHtmlParser.kt` 新增 `isSelectionScheduleClosedPage()`、`parseNextSemesterScheduleXnxq()` 及 `parseCourseScheduleTable(..., useSelectionCellLayout)`（多表时优先匹配 7×8 网格表）；`CourseScheduleRemoteDataSource.kt` 在识别到选课课表关闭页时，自动从 `stuschedule/` 页头下拉读取下一学期 `?xnxq=` 课表（按本学期单元格布局解析并归入选课课表）兜底，无下一学期或兜底非会话失败时优雅降级为空列表、不阻断本学期课表与当前周同步；`SchoolResponseClassifier.kt` 顺手补齐智慧教学 `/timeout.jsp` 及 GBK 编码「会话结束」的会话过期识别。
  - 验证：`multiplatform/` 下 JDK 21 运行 `.\gradlew.bat --offline --no-configuration-cache :shared:desktopTest --tests '*CourseSchedule*' --tests '*SelectionSchedule*' --tests '*SchoolResponseClassifier*' --tests '*HomeworkRemoteDataSource*' --tests '*SmartPlatform*' :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :androidApp:assembleDebug` 通过，15 个测试类 **134/134 通过**（0 失败 0 跳过）。未验证 iOS/macOS 原生编译测试及真机实网回归。

- **首页还书提醒** 使用图书馆当前借阅，把每本未还书加入应还日、周历待完成计数及未来 48 小时截止卡。应还日仅有日期时按北京时间次日零点计算窗口，只显示日期。借阅历史不参与，沿用既有同步与内存状态。点按进入图书馆当前借阅。续借全部成功且回执明确给出借阅编号和新日期时立即更新，自动回查借阅列表由账号作用域执行，返回首页后继续，部分成功时按回查结果处理。日期和数量随借阅状态变化重算。
  - 首轮 `:shared:desktopTest` 全量 2150 项，2143 通过、1 跳过、6 失败，与同基线 `tp` 工作树既有 Windows 桌面集成、卸载清理和符号链接失败方法逐项一致。全量在续借补充前运行。
  - 续借补充后在 `multiplatform/` 用 JDK 21 运行 `.\gradlew.bat --offline --no-configuration-cache --continue :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :androidApp:assembleDebug :shared:desktopTest --tests '*HomeBookReturnTest*' --tests '*HomeDueSoon*' --tests '*HomeAgenda*' --tests '*HomeWeek*' --tests '*Library*' --tests '*HomeManualAssignmentTest*' --tests '*HomeAssignmentRemindersTest*' --tests '*PresentationComposerTest*' --tests '*AccountPageStateModelTest*'`，编译与打包成功，25 个测试类 130 项全部通过。覆盖回执按借阅编号匹配、回查旧日期或失败、部分成功后立即离页、同一首页实例更新数字。桌面 Compose 合成数据 375/960 宽、浅深色及 1.6 倍字号渲染图见 `multiplatform/.artifacts/home-due-soon-card/ui/`（library、renewed）。未在真实图书馆续借，未验证 Android 设备、iOS 和 macOS 原生环境。

- **12 月 22 日 · 选课课表无校历 JSON 导出 + 教务与课程平台作业同步修复（`feat/2.0.5-dev`，未合入 `main`）**：
  - **选课课表 JSON 导出（解耦校历）**：新增 `SelectionScheduleJsonExport.kt` 与自适应表头/网格 HTML 解析器 `SelectionScheduleHtmlParser.kt`，仅输出相对周次/星期/节次、课程元数据、学分汇总与原始状态；默认保留「置入/已选中/待抽签」及空值兜底，排除「未抽中/没抽中/已退选」等失效状态；缓存于 `CacheStore` 元数据键 `course.selection_schedule.v1`（无 SQLite schema 变更）。在选课课表页通过顶栏声明式 `"导出"` 打开 `CourseCalendarExportSheet`，顶部提供独立不校验校历的「导出 .json」，既有 ICS 逻辑完全不变；远端快照协议（`AgentDataset.kt`、`remote-site-template/src/core.js` & `protocol.js`）以可选字段 `selectionSchedule` 兼容接入（脱敏 `student = ""`）。
  - **教务与课程平台同步修复**：新增 `SchoolResponseClassifier.kt` 统一区分 `TIMEOUT` / `RATE_LIMITED`（429/503）/ `ACCESS_BLOCKED`（403/WAF）/ `SESSION_EXPIRED`（401/跳回登录页）/ `MALFORMED_RESPONSE` 与普通 `NETWORK`，并输出去 query 的脱敏诊断日志；重构 `HostRequestGate` 合并限流（429/502/503/504，支持 `Retry-After` + 抖动）、AA 随机 404 与幂等 GET 瞬时网络重试，收敛智慧教学平台并发 `5 -> 2` 与间隔 `0 -> 150ms`、`HomeworkRemoteDataSource` 初始化加 `Mutex` 且 401/会话过期立即失效重连；`KtorSchoolHttpTransport` 自动剥离跨跳转污染的手动 `Host` 头并补全浏览器默认 `Accept` / `Accept-Language`；`SmartPlatformEndpoint` 补齐 `sso.bjtu.edu.cn`、`SmartPlatformHandshake` 匹配忽略 query、`SchoolLoginProtocol.linkAcademicSystem()` 兼容直跳 `aa.bjtu.edu.cn` 与带参重定向；同步失败保持离线缓存。
  - **验证与四端打包**：
    - `remote-site-template` `npm test` **145/145 通过**；Windows `:shared:desktopTest` 核心定向 57 个测试类 **417/417 通过**，周边 551 项除 5 个既有 Windows 符号链接/Mac 清理用例外全绿；`:windowsApp:compileKotlinWindows`、`:desktopApp:compileKotlin`、`:androidApp:assembleDebug` 通过。
    - Mac（`ssh-mac-ts`，Xcode 27.1 / macOS 27.3）：`plutil -lint` 通过；`:shared:iosSimulatorArm64Test` **1350/1350 通过**（0 失败 0 跳过）；`:desktopApp:compileKotlin` 通过；Mac `:shared:desktopTest` 433/434 通过（唯一失败为无头 SSH 下 `login.keychain-db` 锁定导致的 `MacUninstallCleanerTest` Keychain 用例，`DesktopAgentIntegrationTest` 与本次新增用例全绿）。
    - 四端打包：`BJTUSelfService-KMP-2.0.5-Alpha-20261222-arm64-v8a.apk`（`apksigner verify` 通过、R8 mapping 存在、无旧验证码模型，已置双端 `Downloads`）、`BJTUselfServiceKMP-2.0.5-Alpha-20261222-Setup.exe`（干净 ACL 目录 JBR 21 构建，`SetupExitTest`、MSI `InstallExecuteSequence` / `msiexec /a` 94 JARs、内嵌哈希与 `--verify-stage` / `--verify-installer` 均 0，已置 Windows `Downloads`）、`BJTUselfServiceKMP-2.0.5-Alpha-20261222.dmg`（SDK 27 启动器 `vtool` 通过，已置 Mac `Downloads`）、`BJTUSelfService-KMP-2.0.5-Alpha-20261222-iOS-unsigned.ipa`（`linkReleaseFrameworkIosArm64` + `xcodebuild Release` + `verify-apple-release-metadata.sh` + `sign-ios-sideload-app.sh` + `codesign --verify --deep --strict` + `unzip -tq` 通过，已置 Mac `Downloads`）。
  - **未验证边界**：已通过 `kimi-webbridge` 抓取真实 `courseselecttask/schedule/` 双表 DOM 并完成解析器校准（补齐 `课堂` 合并列、`课堂状态`、`学时/学分` 合并列、`div.ellipsis[title]` 多行时间地点与 `海淀西校区` 匹配），iOS 真机实测教务/作业同步已恢复且选课 JSON 导出可用。Mac 无头 SSH 锁定的 Keychain 测试待解锁态或 GitHub Actions macOS CI 覆盖。

- **12 月 21 日 · Windows 安装迁移与仅发布 EXE（2.0.5 开发线，未合入 main）**：2.0.4 卸载会清数据，旧迁移可能跳过重建的空数据库。新版 Setup 关闭已注册进程，备份、卸载、恢复校验后再安装，冲突保留备份；可写的自定义目录原址切换用户范围。普通卸载保留数据。仓库目录低完整性，交付使用 Downloads 中的正常用户副本。内部 MSI 保留误安装拦截，不再单独上传。
  - GitHub/Gitee 完整安装包只发 `*-Setup.exe`，保留可选签名热更新。新版在两源选择 EXE 并按当前用户执行；旧版 GitHub 无 MSI 时选「前往发布页」，旧版 Gitee 四端检查要求 MSI，按用户决定不再兼容。发布说明首行提示首次迁移，预检拒绝重复上传 MSI。
  - 验证：`:shared:desktopTest` 更新相关 45 项、`:windowsApp:windowsTest --tests "*.windows.update.*"` 69 项、`python -B -m unittest discover -s scripts/tests` 69 项通过；`:androidApp:assembleDebug` 通过。JBR jpackage 与 WiX 校验完成（ICE60/61/69 警告），`:windowsApp:packageWindowsSetup -x :windowsApp:packageMsi` 使用本地已验证 MSI 合成 EXE，87,072,768 字节，内嵌哈希相符。Downloads 版 --verify-installer 和 --verify-stage 均 0。四端附件预检通过。未执行真实旧版升级、真实服务器发版或镜像，Apple 目标待 Mac/CI。

- **12 月 20 日 · 2.0.5 体验修正**：圣诞公告改为松绿与金色，增加圣诞树、礼物与首页灯串。公开数据摘要仅显示非空公告、校历日期和活动主题，小花设置移至数据源下方。HTTP 503 与断网区分，继续保留缓存。图书馆按北京时间跨日重置今天、明天与选座缓存，丢弃过期请求结果。
  - Windows 本地验证：`:shared:desktopTest` 全量 2433 项，7 失败、1 跳过，涉及桌面代理安装、Mac 卸载、符号链接和 AppRuntimeTest 超时。定向复跑 LibrarySeat、PublicData、SettingsGroupLayout 与超时项共 172 项通过，`:windowsApp:compileKotlinWindows :androidApp:assembleDebug` 通过。已查看桌面浅深色首页截图，未在 iOS 实机跨夜验收。

- **2.0.5 主线收尾、私人 Site 密码同步与跨平台验证（`feat/2.0.5-dev`）**：
  - 已合入内容：应用页自由排序与隐藏/恢复、公有后端 V3 公开数据入口与双域名降级、Windows 增量热更/一次 UAC 迁移/正式 Ed25519 公钥/UTF-8 `@argfile` 修复、PR 自动打标签工作流 `.github/workflows/auto-label.yml`、图书馆座位页回顶/弹窗/iOS 滚动与模糊修复、Android 路由唯一真源修复，以及**私人 Site 四个子账号端到端密码同步**（默认关闭，仅物理在线/物理实验/演示实验/CITEL 已保存登录凭据，含 0008 迁移与恢复码+2 分钟一次性扫码双通道恢复；手动作业密文实验仍独立于 App 启动路径，说明见 [docs/agent/encrypted-personal-sync-prototype.md](docs/agent/encrypted-personal-sync-prototype.md)）。
  - 局域网 Mac 验证并顺手修复（`2dd375ff`）：
    1. `IosNativeSheetPresenter.kt` 的 `SheetDelegate` 由 `private` 放宽为 `internal`，修复 `compileKotlinIosSimulatorArm64` / `compileKotlinIosArm64` 可见性错误；
    2. `LibrarySeatScreen.kt` 预约成功回顶改用 `requestScrollToItem(0, 0)`，消除 macOS 下与滚轮动画抢占 `MutatorMutex` 导致 `LibrarySeatWorkspaceRegressionTest` 失败的问题；
    3. `AccountCleanupPlaybackTest.kt` 与 `AppRuntimeTest.kt` 补充 `private_vault_v1` 远程密钥槽清理断言。
  - 验证证据：
    - Mac：`plutil -lint`、`IPHONEOS_DEPLOYMENT_TARGET=18.0`、`CourseScheduleWidget` 编译、`PlaybackDownloadCoordinator`/`CourseLiveActivityCoordinator` Swift typecheck、`CourseWidgetClockTests` 15/15、`:shared:iosSimulatorArm64Test` **1331/1331 通过**（0 失败 0 跳过）、`:desktopApp:compileKotlin`、`LibrarySeatWorkspaceRegressionTest` / `AccountCleanupPlaybackTest` / `AppRuntimeTest` / 密码同步与安全定向测试全绿；`linkReleaseFrameworkIosArm64`（`-Xmx6g`）+ `xcodebuild Release generic/platform=iOS` + `sign-ios-sideload-app.sh` + `codesign --verify --deep --strict` + `unzip -tq` 通过；macOS SDK 27 启动器重编 + `:desktopApp:packageDmg` + `vtool`（`sdk 27.0`/`minos 12.0`）与 native 校验通过。
    - Windows：Python 打包/热更脚本单测、`remote-site-template` 144/144 + `npm run build`、全量 `:windowsApp:windowsTest`、共享定向测试全绿；`:androidApp:assembleRelease`（上传密钥签名、R8 mapping、无旧模型、`apksigner verify` 通过）；`:windowsApp:packageMsi`（`msiexec /a` 校验 `windows-bootstrap.jar`、`base-manifest.txt`、`WindowsBootstrapMain`、94 个 JAR 与 `BJTUPlaybackCompositor.exe` 通过）。
    - 私人 Site v14：独立目录 144/144 + 构建后原地升级成功，D1 `schema_migration=0008`、`manual_assignment_schema=2`、`user_sync_schema=1`，`private_vault` / `vault_transfer` 建表，保留 8 设备 / 8 快照 / 12 手动作业；`GET /api/v1/health` HTTP 200（`2.0.5-Alpha` / `2.0.4`），原 canonical 插件 `plugin_asdk_app_sites_966721eea194819196243f9e6759b1a1`（`2.0.6`）`get_status` 通过且 `SKILL.md` 一致。
  - 未验证边界：真机安装与交互（iOS 26/27 预约回顶/弹窗/模糊、Android/iOS 真机相机扫码与私人 Site v14 实测密码同步、华为/荣耀实机）；无头 SSH 下 Mac `login.keychain-db` 锁定导致 7 项 macOS Keychain 集成测试未在解锁态运行（待推送后由 GitHub Actions macOS CI 覆盖）；真机 Keychain/Keystore 跨重启与卸载清理、丢钥恢复后防回滚锚点与独立安全审计。

## 当前痛点与风险

- **自定义域名有效期**：`flower.myaiworkplatformzjg.xyz` 只有一年且不打算续期；客户端已在 `PublicBackendEndpoints.kt` 保留 `workers.dev` 长期兜底并预留插入新域名的位置。
- **Windows 主工作区继承 ACL**：`C:\Users\zjg\BJTUselfService-KMP-Refreshed` 含 `Everyone:(CI)(DENY)(DC)`，导致本机 `jpackage` 判定目标目录不可写，需在干净 ACL 工作树配合短路径 `TEMP` 打包 MSI。

## 接下来要做的事

1. 安装最新 `20261222` 四端包复查选课课表 JSON 导出的 `college` / `courseStatus` / `seats` / `hours` / `credits` 与 `海淀西校区` 字段。
2. 在开 PR / 手动触发 GitHub Actions `kmp-security-check` 时补齐解锁态 macOS Keychain 测试，并用双端 `Downloads` 中的 `20261222` 四端包在真机抽查选课 JSON 导出、教务/作业同步、密码同步与图书馆预约回顶。
3. 新版本发布前同步四端版本、构建号、热更新基线与发布说明，并重新打包验证。

## 日常维护备忘

- 文档分工与读写规则见 `AGENTS.md`：未合入改动只记在本文件「进行中」；合入或发版后移入 `history_full.md` 末尾，不改写旧条目。
- `memory.md` 是动态记忆：每次任务结束增删改，已解决痛点删除，已合入事项移入日志，同一事项不能同时出现在「进行中」和「接下来」。
- 本地验证产物放 `.artifacts/`（已忽略）；新建工作树放 `.artifacts/tree/<app名称>/`。
- 本机 Android SDK 在 `C:\Users\zjg\Android\Sdk`；模拟器 `BJTU-API36-x86_64`（手机）与 `BJTU-API36-tablet-x86_64`（平板）。Gradle 命令都在 `multiplatform/` 下执行。
