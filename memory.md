# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-27）
>
> - **2.0.5 本轮更新**：圣诞首页、首页轻量公告条与详情弹层、公开数据与小花设置、图书馆跨日修复、Windows 仅发布 `BJTUselfServiceKMP-…-Setup.exe`（并修复 CI 下重复 `Path`/`PATH` 崩溃）、选课课表无校历 JSON 导出、选课课表关闭期误报修复与教务/课程平台作业同步修复。四端打包走分支 KMP package，手动发版。
> - **当前分支** `feat/android-hotfix`，基于 `origin/main` 的 `c157ca4`，工程版本 **2.0.5-Beta / Build 50**。整合 `e4c1e84`、`d14a03f`、`be0ee3d` 及实际加载版本显示，未合入 main 或发版。本轮本地定向测试 388 项通过，Debug APK 验签通过。Android 17 隔离包的连续补丁、撤回重发和系统安装器升级见下方分阶段记录。手机直连双源仍有网络问题，按要求停止排查。保留所有远端分支。
> - **最新四端验证与打包（2026-12-22）**：基于选课课表 JSON 导出与教务/课程平台同步修复已完成 Windows + Mac（Xcode 27.1 / macOS 27.3）跨平台测试与四端打包，产物已按端落盘：Windows `Downloads` 放 Android arm64 Release APK 与 Windows `Setup.exe`，Mac `Downloads` 放 Android arm64 Release APK、macOS SDK 27 DMG 与 iOS Release 侧载 IPA。
> - **线上私人 Site 已原地升级至版本 14**：`https://bjtu-agent-remote-baizhou-2026.zjgworkpsn.chatgpt.site`（`appgprj_6ad9b56e35188191a19f3988ced54e6d`，源码 `2aea5dbc`，deployment `appgdep_6b269cedfe688191a13fa6189bd2618b`，D1 `0008`）。
> - **公有后端自定义域名已上线双活**：Cloudflare `flower-quotes-worker` 已同时启用 `https://flower.myaiworkplatformzjg.xyz` 与 `https://flower-quotes-worker.zjgworkpsn.workers.dev`，客户端统一通过 `PublicBackendEndpoints.kt` 的 `PUBLIC_BACKEND_ORIGINS` 按序降级。
> - **线上宣传页**通过 `main:/docs` 发布（当前线上为 2.0.4：https://jasonzhang1225.github.io/BJTUselfService-KMP-Refreshed/ ）；2.0.5 页面与素材留在开发分支同一路径（`docs/index.html` + `docs/assets/`）。

## 进行中

- **12 月 27 日 · Android 热更新整合（`feat/android-hotfix`）**。早期模拟器和真机实验验证了启动保护、异步合成和小补丁。当前版本保留 R8 优化，限定业务规则入口，实验页面、数据库样例和测试产物留在本地。规则范围和版本切换示例见 [Android 小补丁](multiplatform/tools/android-hotfix/README.md)。
  - Windows、JDK 21、已有调试签名，`multiplatform/` 下运行 `.\gradlew.bat --offline --no-daemon --no-configuration-cache :androidApp:assembleDebug :androidApp:testDebugUnitTest :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :shared:desktopTest`（定向筛选更新、设置、登录、更新日志、安全配置、作业、成绩和课表规则）。Android 1 项、共享层 44 类 306 项全部通过，`apksigner verify --verbose` 通过。`-p tools/android-hotfix cli` 成功，`python -B -m unittest discover -s tools/android-hotfix` 9 项、仓库根目录 `python -B -m unittest discover -s scripts/tests` 72 项通过。
  - 对照主工作区 `.artifacts/s11/remote-version.diff`，源码、脚本和测试与已验证差异一致。离线重跑 S9、S11 的 `python -B verify.py` 通过。本轮未重装、未复测手机网络或正式签名，Apple 原生编译仅 CI 验证。

- **12 月 27 日 · Android 热更新版本显示（`feat/android-hotfix`，基于 `be0ee3d`）**。已验签标签按补丁 ID 保存，只以 Tinker 成功加载的 ID 确定当前版本。登录、设置、更新检查和更新日志共用生效版本。支持无连字符 Hotfix 数字排序、同标签更高序号的修复和撤回，手动检查可选完整 APK。此逻辑需先随新基包发布。工程版本仍为 2.0.5-Beta / 50。
  - 真机 Android 17，测试包 `.r26111212_1.hfseries` 以 2.0.5 / 50 起步。本地模拟 Release 和签名附件，实际安装补丁、冷启动并核对页面。2.0.5 → 2.0.5Hotfix1 → 2.0.6，损坏补丁被拒绝，撤回恢复 2.0.5 后直升 2.0.6。系统包版本一直为 2.0.5。原 10 包（含正式版）摘要、UID 和安装时间未变，1212 保留并已停止。未连接线上发布源或操作正式版。
  - Android Debug、隔离 Release、双桌面 Kotlin 编译通过。Android 1 项、共享定向 116 项、补丁工具 9 项、镜像 31 项通过。Windows 未验证 Apple 原生目标。主工作区 `.artifacts/s11/REPORT.md`、`verify.py` 和 `remote-version.diff` 留存。

- **12 月 26 日 · Android 连续补丁与分发（`feat/android-hotfix`）**。原始 APK 和 mapping 单独归档，校验构建标识、摘要和来源。所有者可手动追加附件到既有 GitHub Release 并复用 Gitee 镜像。正式包支持选择最新完整序号、同标签同序号下载切源、签名撤回与后续重发。仅新增受限的纯规则辅助类，页面和资源改动仍需整包。详见 `multiplatform/tools/android-hotfix/README.md`。
  - 使用现有本地调试密钥与 JDK 21，隔离版 `:androidApp:assembleDebug :androidApp:assembleRelease`、桌面及 Windows 编译通过。正式包名 Debug、Release 与归档通过，最终共享定向测试 349 项、镜像等脚本测试 72 项、三组规则下补丁工具各 9 项通过。本地基包归档复验、序号 1/2/4 签名补丁及 3 号撤回生成通过。新隔离包 .hfseries 与前一轮 .hfci 并存。未使用正式签名或发布权限。
  - **复核**。本地同签升级包 v51 构建通过。全量 `:shared:desktopTest` 共 2538 项，2531 通过、6 失败、1 跳过。Windows 下 DesktopAgentIntegrationTest 3 项和 MacUninstallCleanerTest 2 项与历史环境限制一致，StorageMaintenanceTest 创建符号链接权限不足，WindowsPlaybackPreviewTest 跳过 1 项。只读下载既有 v2.0.4-Expressive 两源 APK，7,857,815 字节及 SHA-256 一致，Gitee 最终跳转到 foruda.gitee.com。本地使用调试签名正式包名产物模拟追加与重复拒绝，未在生产 Release 发布或实测新补丁双源切换。
  - **云端**。[Actions 51904697786](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/actions/runs/51904697786) 两任务成功，iOS arm64、模拟器及 macOS 桌面编译通过。Ubuntu 一次性 RSA 证书签名，复验基包归档及 15 份摘要、独立验签和反例通过。附件分支追加 11 份文件，主工作区证据见 `.artifacts/s7/REPORT.md`。
  - **首轮真机**。Android 17 AAK-AN00，.hfseries 的 1 号和 2 号补丁生效，新增单双周和地点规则通过。3 号撤回恢复基包，保留序号。4 号下载后被拒，复查 1.9.15.5 的 cleanPatch 清空 newVersion 后留下空字符串。修复后仍拒绝活跃补丁与非空候选。`:androidApp:assembleDebug :androidApp:testDebugUnitTest` 通过（独立 Gradle 进程，临时精简进程 PATH）。第一套 .hfseries 撤回后覆盖 50 → 51，UID、首次安装时间与探针标志保留，序号归零。新演练按运行编号隔离包名，避免替换不同签名的历史包。
  - **修正版**。[Actions 51907195165](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/actions/runs/51907195165) Ubuntu 单元测试、一次性签名、双 APK 和 4 个序号的产物成功，macOS、iOS arm64 及模拟器编译通过。下载后比对 15 份摘要、归档、证书及签名反例通过。本机正式包名 Debug、Release、Android 单测、基包归档复验及模拟追加发布通过。证据见主工作区 `.artifacts/s8/REPORT.md`。
  - **修正版真机**。12 月 26 日 19:03–19:04，原隔离包 `.r51907195165_1.hfseries` 执行 `python -B run.py wait 1 2 3 4 verify full stop` 成功。1、2 号依次生效。3 号在线撤回后 `withdrawn=true cleared=true`，保留序号 3，模拟均分 90 → 100。4 号补丁 5,314 字节，冷启动恢复第二版作业、成绩及课表规则，均分 90，重复读取索引无提示及下载。补丁生效时 `adb install -r` 覆盖 50 → 51，连续两次冷启动序号 0，旧规则停用，UID、首次安装时间和私有标记保留。已停测试进程，正式版和之前的测试包未变。该轮仅用 ADB 覆盖，系统安装器见下方 S9。证据见 `.artifacts/s8/REPORT.md` 和 `events.log`。
  - **S9 真机整包与双源**。沿用 be0ee3d，独立构建副本 ix 和本地调试证书。Android 17 上 1209 号隔离基包经 USB 本机模拟源验证签名补丁请求 503 自动切源，冷启动序号 1。应用内整包传输截断在 2 MiB，备用源 503 时保留旧版，点击重试后自动切到备用源下载 8,760,598 字节。系统记录 com.android.packageinstaller 覆盖 50 → 51，摘要一致，连续两次冷启动私有标记、UID 与首次安装时间保持，补丁归零。安装权限最终恢复 default，1209 已停，正式版与此前测试包身份不变。
  - **S9 实网边界**。v2.0.5-Beta 现有 GitHub Release 与 Gitee APK 均为 8,480,642 字节。手机直连 GitHub 读取通道关闭、Gitee 域名解析失败。独立 1210 探针经 USB 使用电脑网络出口，手机对两站分别在 20% 注入异常，双向切换、下载至 100% 及摘要验证通过。临时探针和转发已清理。JVM 两项真实下载、Android 单测 1 项、共享定向 31 项及 Android Debug/隔离 Release 通过。未发布测试附件或生产补丁。主工作区 `.artifacts/s9/REPORT.md`、`python -B verify.py` 可复核。

- **12 月 26 日 · Android 业务补丁与在线演练（`feat/android-hotfix`）**。共享 `AcademicRules.kt` 提供备用作业列表字段、已交附件选择器和加权成绩有效性判定。基础规则过滤非有限数和非正学分。只有示例差异引入模拟字段、选择器和百分制上限。正式源继续要求真实整包和同源附件。仅 `.hfci` 读取隔离分支，证书与基包、补丁均来自同一次 Actions 运行，不使用发布密钥。
  - 本地 JDK 21 + 已有调试签名，`-PandroidHotfixCi=true :androidApp:assembleRelease`、`:desktopApp:compileKotlin :windowsApp:compileKotlinWindows` 与 `:shared:desktopTest` 的 Grade、Homework、Update、SecurityReleaseConfig 定向测试共 251 项通过。补丁工具 `cli` + `python -B -m unittest discover -s tools/android-hotfix -v` 7 项通过，示例差异复演签名 4,903 B。正式包与演练包分别检查 DEX，测试标识和测试分支仅存在于演练包。工作流 YAML、Bash 语法检查通过。最终正式包名 `:androidApp:assembleDebug :androidApp:assembleRelease` 通过，示例补丁 4,898 B。
  - **云端**。[Actions 51813396717](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/actions/runs/51813396717) 的 isolated 与 shared-apple 均成功。macOS 编译 `:shared:compileKotlinIosArm64 :shared:compileKotlinIosSimulatorArm64 :desktopApp:compileKotlin`。Ubuntu 在同一次运行生成一次性证书、构建隔离包，应用示例源码差异并自动签名补丁和清单，工具测试 7 项通过。本机比对 5 份 SHA-256、独立验签和反例通过。仅索引、补丁、清单推到 `test-android-hotfix-assets` 的 `4af726c`，无标签和 Release。
  - **真机**。AAK-AN00 Android 17，安装一次 `.hfci` 基包 8,760,590 B。锁屏后台联网受限，前台从 GitHub 读取索引 41 B、清单 597 B、补丁 4,946 B。就绪时 PID 892 不变，冷启动 PID 3319，新作业字段和附件结构从不识别变为识别，旧格式兼容，模拟平均分 100 → 90。13:29 再次冷启动，登录页显示“版本 v2.0.5-Beta · 修复 1”，重新读取同一索引，无重复提示或补丁下载，业务结果保持。隔离包已停，正式包 UID、APK 摘要、版本号和更新时间不变。未登录学校、未使用正式密钥、未实测 Release CDN、Gitee 镜像、API 36、Apple UI 或再次触发崩溃。证据见主工作区 `.artifacts/s6/REPORT.md`。

- **12 月 25–26 日 · Android 小补丁（`feat/android-hotfix`）**。正式应用接入 Tinker 1.9.15.5，仅 DEX，保留默认 R8 与资源压缩。arm64 API 36/37 在原更新弹窗可选快速修复，首批仅版本文字和课表小组件文字行数规则。用基包证书验签并绑定原 APK 摘要、包名、版本、标签、文件名、序号、长度与摘要。失败保留完整 APK 入口，成功下次冷启动加载。两次早期未捕获异常后隔离。工具与交付条件见 `multiplatform/tools/android-hotfix/README.md`。
  - **CI**。`.github/workflows/android-hotfix.yml` 使用已有 KMP package 产物，手动或 main 上配置变量后自动生成，不发布。仅允许相对基包的累计规则变动及工作记录。已在本地用现有调试密钥复跑生成器、拒绝条件、YAML 与 shell 语法检查。未推送，未使用正式密钥或真实托管 Actions。
  - **本地验证**。Android assembleDebug / assembleRelease、desktopApp 与 windowsApp 编译通过，shared:desktopTest 更新及安全配置专项含本地离屏预览共 80 项通过，生成工具 6 项通过。同提交、同签名和构建参数下 8,480,642 → 8,760,602 B（+3.30%），正式包名样例补丁 4,413 B，清单 567 B。正式变体确认无测试附件入口。iOS、API 36 和真实签名待验。
  - **真机**。AAK-AN00 Android 17，独立 .hftest Release + 本机附件，4,423 B 补丁和 584 B 清单。破坏 1 字节被拒绝，正常补丁处理后主进程不变，冷启动登录页显示“修复 1”，重放时只显示完整更新。已停止测试包，正式包 UID、基包 SHA-256、版本与更新时间未变。未在正式安装上试验，未走线上分发、未目测小组件或在本轮触发崩溃回退。后续下载按钮文案和去重另做桌面离屏验证。证据在主工作区 `.artifacts/s5/`。

- **#124 iOS MIS 登录**：本机直连仅收到叶子证书，OpenSSL 加入已有 GeoTrust 中间证书后通过，错误域名被拒绝。iOS 仅对 MIS 单证书链尝试补链，沿用系统信任与主机名校验。Mac 签名模拟器构建、签名校验、Apple 离线补链正反例通过。Windows 专项 47/47、Android Debug 和双桌面编译通过。串行 desktopTest 2532 项，桌面集成、卸载与存储清理共 6 失败、1 跳过。待 SE3 关闭 VPN 后与另一台设备对照。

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

- **私人 Site 模板 MCP 工具计数文档不一致**：`remote-site-template/src/mcp.js` 的 `MCP_TOOLS` 含 19 个工具（多出 `get_library`），但 `PROMPT.md`/`SETUP.md`/`README.md` 与已连接插件仍为 18 个，直连 `/mcp` 返回 401（需用户 OAuth），未在本次顺手改写。
- **自定义域名有效期**：`flower.myaiworkplatformzjg.xyz` 只有一年且不打算续期；客户端已在 `PublicBackendEndpoints.kt` 保留 `workers.dev` 长期兜底并预留插入新域名的位置。
- **Windows 主工作区继承 ACL**：`C:\Users\zjg\BJTUselfService-KMP-Refreshed` 含 `Everyone:(CI)(DENY)(DC)`，导致本机 `jpackage` 判定目标目录不可写，需在干净 ACL 工作树配合短路径 `TEMP` 打包 MSI。

## 接下来要做的事

1. 安装最新 `20261222` 四端包复查选课课表 JSON 导出的 `college` / `courseStatus` / `seats` / `hours` / `credits` 与 `海淀西校区` 字段。
2. 在开 PR / 手动触发 GitHub Actions `kmp-security-check` 时补齐解锁态 macOS Keychain 测试，并用双端 `Downloads` 中的 `20261222` 四端包在真机抽查选课 JSON 导出、教务/作业同步、密码同步与图书馆预约回顶。
3. 核对并统一 `remote-site-template` 的 MCP 工具计数（18 vs 19）与插件工具清单；准备正式发布 2.0.5 时再同步四端版本号、`AppUpdateChecker`、发布说明 `docs/releases/v2.0.5*.md` 并合入 `main`。

## 日常维护备忘

- 文档分工与读写规则见 `AGENTS.md`：未合入改动只记在本文件「进行中」；合入或发版后移入 `history_full.md` 末尾，不改写旧条目。
- `memory.md` 是动态记忆：每次任务结束增删改，已解决痛点删除，已合入事项移入日志，同一事项不能同时出现在「进行中」和「接下来」。
- 本地验证产物放 `.artifacts/`（已忽略）；新建工作树放 `.artifacts/tree/<app名称>/`。
- 本机 Android SDK 在 `C:\Users\zjg\Android\Sdk`；模拟器 `BJTU-API36-x86_64`（手机）与 `BJTU-API36-tablet-x86_64`（平板）。Gradle 命令都在 `multiplatform/` 下执行。
