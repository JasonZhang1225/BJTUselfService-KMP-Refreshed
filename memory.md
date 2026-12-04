# BJTUselfService 实时工作记忆

> **当前状态（2026-12-03）**
> - **当前分支**：`main` 与 `origin/main` 一致（`ff9bec38`，`2.0.3-KMP` / Build 48）；2.0.4 开发在工作树 `.artifacts/tree/pi/2.0.4-alpha` 的分支 `feat/2.0.4-alpha` 上进行。
> - **源码版本（`feat/2.0.4-alpha`，本地已提交、未推送）**：`2.0.4-Alpha` / Build 49（提交 `ce536e5e`），Android、iOS 宿主与小组件、macOS、Windows、更新检查器及远程模板版本同步；`docs/releases/` 未新增条目（Alpha 阶段不出发布说明）。
> - **2.0.4 轮次规划**：`docs/plans/2.0.4-alpha-plan.md`（总规划）+ `2.0.4-g1…g6-*.md`（各组细化）。分组 G1 实验 UI、G2 空间扫描清理、G3 莫奈取色盘、G4 回放手机播放器、G5 Cloud 端复刻、G6 手动作业（三小轮）；波次 Wave 1 = G1 + G5 + G4 调研，Wave 2 = G2 + G4 实现，Wave 3 = G3 + G6a，Wave 4 = G6b + G6c，Wave 5 集成。
> - **`main` 已发布版本**：`2.0.3-KMP` / Build 48（`docs/releases/v2.0.3-KMP.md` 只写「优化：优化物理在线登录流程」）。
> - **本地测试包（2026-12-02）**：`~/Downloads/BJTUSelfService-KMP-2.0.3-Alpha-build48-arm64-v8a.apk`，debug 构建（未走 R8），签名与正式版一致可覆盖安装。
> - **远端活跃分支**：`main`、`feat/mac-swift`（macOS 原生 SwiftUI 探索）。
> - **`main` 工作区**：当前干净；此前记录的物理在线验证码静默打卡未提交改动已不在工作区（去向待确认，见「进行中」第 0 条）。
> - **已完成事项归档**：2.0 开发期已合入 `main` 的全部功能（PR #68–#99）及架构拆分、账号生命周期收口、CITEL 批量缓存与远端轮询、物理在线验证码补刷与 2.0.1 文档对齐（PR #102–#111）及 2.0.1 正式版的 TLS 自动补链与未登录检查更新均已移入 `history_full.md`。

---

## 进行中 / 待处理

### 2.0.4-Alpha 开发启动与轮次规划（2026-12-03）

- 分支与工作树：从 `origin/main`（`ff9bec38`）建 `feat/2.0.4-alpha`，工作树在 `.artifacts/tree/pi/2.0.4-alpha`；已复制未跟踪的 `local.properties`。
- 版本号 `2.0.4-Alpha` / Build 49 已提交到 `feat/2.0.4-alpha`（`ce536e5e`，14 个文件：Android / 桌面 / Windows / 两个 iOS plist / `AppUpdateChecker` + 测试 / `MobileRemoteAgentTest` / 模板 6 个文件）。**未 push、未开 PR**。
- 验证：`remote-site-template` `npm test` 86/86；`:shared:desktopTest --tests "*AppUpdateCheckerTest*" --tests "*SecurityReleaseConfigTest*" --tests "*MobileRemoteAgentTest*"` 21 项 0 失败；`plutil -lint` 两个 plist 通过。未跑全量 `desktopTest`、Android/iOS/macOS 构建（本机只有 JDK 25/11，无 21）。
- 规划文档：`docs/plans/2.0.4-alpha-plan.md`（总规划）与 `docs/plans/2.0.4-g1…g6-*.md`（各组）。用户已拍板：回放手机端做 B站式体验、电脑端继续浏览器播放、优先复刻项目现有播放器；配色 Android 必做（壁纸取色 + 莫奈色卡）、其他平台能加就加；手动作业要截止时间/编辑删除/首页提醒/冲突副本 `-1` `-2`/旧版可不兼容/失败提示「请更新服务端」/本轮不做附件；Cloud 端由 GPT Sites 认证、成绩邮箱按授权范围显示；空间扫描显示「其他账号」、不含导出文件；多分支 PR → `feat/2.0.4-alpha` → 一次性合入 `main`；本轮保持 Alpha。
- 分组结论：可并行的是文件面不重叠的组；G6 必须拆 G6a 协议与存储（先评审）/ G6b 本地 UI / G6c 云同步；G3 与 G6a 共享 `CacheStore.kt`，按分区约定（外观字段 vs 手动作业表）合并。
- Wave 1：G1 实验 UI（codex gpt-6-luna xhigh，**已完成**，已提交到 `feat/2.0.4-g1-experiment-ui` `5264decf`；全量 `desktopTest` 1633 项 0 失败 1 跳过；未开模拟器/真机目视）、G5 Cloud 复刻（pi minimax-m4 xhigh，**已完成**，已提交到 `feat/2.0.4-g5-cloud-replica` `da54f4b6`；`npm test` 97/97）、G4 回放播放器调研（codex gpt-6.2-sol high，已完成，文档已提交到 `docs/2.0.4-g4-player-research` `5301b71f`）。
- G1 集成时补了两个小修：状态区区分「同步于 / 缓存于」，时间格式改用 `SchoolTimeZone`。G1 未验证边界：iOS 玻璃顶栏、动态字体、加载/空状态、Android 与 macOS 窄宽窗口均未目视。
- G5 未验证边界：未在真实 GPT Sites owner-private 环境部署、未用真实账号数据、仅 Chromium 预览看过（Safari/Firefox、文字放大、读屏未逐一验证）；本地服务已停，遗留一个失效预览标签页。
- Wave 2（已完成）：G4 实现（codex gpt-6.2-sol high，已提交到 `feat/2.0.4-g4-playback-player` `d56bacda`；全量 `desktopTest` 1637 项 0 失败 1 跳过；新增 Android 权限 `MODIFY_AUDIO_SETTINGS`）与 G2 空间扫描清理（pi step-5 xhigh，已提交到 `feat/2.0.4-g2-storage-scan` `7312ab28`；全量 `desktopTest` 1640 项 0 失败 1 跳过）。两者均未在模拟器/真机/真实学校流目视验证。
- 集成（已完成）：G1 / G2 / G4 / G5 / 调研文档已合入 `feat/2.0.4-alpha`（头 `568ddabd`），`AccountCacheMetadata.kt` 与 `AppDataGraph.kt` 两侧改动自动合并；集成后仅跑编译与测试（`desktopTest` 1646 项 0 失败 1 跳过、四端编译、`assembleDebug`、模板 `npm test` 97/97、`sync-bundled-changelog.py --check`），未做功能/目视验证。
- Wave 3（已完成）：G3 莫奈取色盘（已合入 `5361a353`）与 G6a 手动作业协议与存储（codex gpt-6.2-sol high，已提交 `77d35220` 并合入 `138c9e4d`；全量 `desktopTest` 1658 项 0 失败 1 跳过、模板 `npm test` 104/104）。集成后复验：`desktopTest` 1677 项 0 失败 1 跳过、模板 `npm test` 通过。G6a 未验证：未部署真实 Site、未在设备运行、未做多设备端到端同步。
- G6 已拍板（2026-12-04）：标题与截止时间必填，内容与课程名选填，来源统一显示「手动添加」；课程仅限本学期并提供「其他」（`courseId = -1`，不新增迁移）；一个私人 Site 一对一绑定一个 MIS 账号；只处理无法自动解决的冲突，每个设备更新后都在首页「更新」显示变动，具体策略由实现决定；设备不设独立写令牌，配置了 Site 同步即可写，手动同步时上传。
- **iOS 侧载包实测反馈（2026-12-04，已记录未处理）**：`docs/plans/2.0.4-ipa-feedback.md`。四项：① 配色选择器要放到设置最上方并做成独立「外观」页 + 全屏预览（参考 SukiSU-Nova / FlClash）；② 8 组色卡需逐组审查，首页提醒色与背景融合、作业页绿色与深绿卡片同色；③ iOS 空间扫描合计 2.8 MB 与系统「文稿与数据」11.5 MB 对不上；④ iOS 播放页差（关闭按钮挡内容、长按选中文字、旋转后内容丢失、±15 秒可去掉），需重新评估原生 `AVPlayer` 方案。截图在本机 `.artifacts/ipa-feedback-2026-12-04/`（未脱敏，不进 Git）。
- **外观改造评估（2026-12-04，已记录未实现）**：`docs/plans/2.0.4-appearance-plan.md`。结论：整页照抄图一（SukiSU-Nova）意义不大——除「颜色 + 预览 + 明暗」外多数分段对本项目是空壳；采用**图二（FlClash）的骨架**（大预览手机框为主体 + 主题模式 / 纯黑 / 主题色彩圆点）+ 图一的色卡圆点按钮样式。预览用精简真实组件而非截图，且必须是纯 Compose（不触发原生顶栏/弹层）。色卡逐组审查与预览同一轮做（对比度自动化 + 首页提醒色不融合）。待 `codex gpt-6.2-sol` 额度恢复后由它检索 Google / Kotlin 文档与两个参考项目源码实现。
- **G6b + G6c 已合入集成分支（2026-12-04）**：G6b 提交 `3564940a`（手动添加作业本地 UI）、G6c 提交 `d73ccab0`（设备端云同步），合并 `a2c9cea9` / `40e7fca6` **无冲突**；随后 `06b42ec9` 补了「其他」作业的 Kotlin 契约断言（`device.put` / `device.delete` 往返）并修正 `IosCompactSchoolDateTimePicker` 的注释。合并后复验：`desktopTest` **1700 项 0 失败 1 跳过**、`:shared:compileKotlinIosSimulatorArm64` / `IosArm64` / `:desktopApp:compileKotlin` / `:windowsApp:compileKotlinWindows` / `:androidApp:assembleDebug` 全部 BUILD SUCCESSFUL、模板 `npm test` 106/106 + `npm run build` 通过。**未验证**：未在模拟器/真机/桌面实例目视；G6b 的一行 Swift（`NativeChromeBar.swift` 的 `symbolName`）只过了 `swiftc -parse`，未在 Xcode 编译（下次打 IPA 时会编）；未部署真实 Site、未做多设备端到端同步。
- **待办**：从未上传过的本地墓碑（`baseRevision == null`）既不上传也不进回收规则；不能简单按 `baseRevision == null` 回收——切换 Site 时 G6c 会把所有行的 `baseRevision` 置空，那时回收会让已删条目在换回旧 Site 时复活。需先区分「从未上传」与「换过 Site」，待用户定方案。
- Wave 4：G6b 与 G6c 均已完成并合入集成分支（见上）。
- iOS 侧载 IPA（2026-12-04）：按发布流程构建（`:shared:linkReleaseFrameworkIosArm64` → `xcodebuild -configuration Release -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO` → `scripts/sign-ios-sideload-app.sh` ad-hoc 签名 → zip）。产物 `~/Downloads/BJTUSelfService-KMP-2.0.4-Alpha-build49-iOS-unsigned.ipa`（24 MB，SHA-256 `b3094508b56e98c71662484ca3a96a27e912e0e00190cefb3cc4a20847956977`）；宿主与小组件均为 2.0.4 / 49，App Group `group.team.bjtuss.bjtuselfservice.kmp` 保留，`codesign --verify --deep --strict` 与 `unzip -tq` 通过。用户已实机测试该包：方向可行，仍需优化（具体优化项待用户补充）。未用 SideStore 自签安装、未做功能验证；本机用 JDK 25 构建成功。
- Wave 3：G6a 手动作业协议与存储（codex gpt-6.2-sol high）首轮启动失败（workspace routing discovery timed out），已在同一子线程重跑并正在实现（先写 `docs/plans/2.0.4-g6a-design.md`）。
- 集成注意：G3 与 G6a 共享 `cache/CacheStore.kt`（G3 只加外观字段 `paletteId`，G6a 加手动作业表读写）。
- G4 已拍板范围：扩展现有播放器（不引入 Media3 / AVPlayer）；首批含横滑预览跳转、长按 2×/3×、双击暂停、按钮全屏、进度条时间预览、全屏上下滑亮度/音量、跨次续播、「播放手势」开关与回退开关；桌面浏览器播放页长按方向右键快进（短按仍 ±15 秒）；不做画中画与锁屏后台音频；手势参数集中在 `PlaybackTuning`。
- 剩余待确认：G3 色卡数量与命名、G6「项目」字段含义、发版形态（当前保持 Alpha）。

### 0. 物理在线验证码静默打卡与手动兜底（2026-12-02，未提交）

- 按 `D:\captcha4\docs\AGENT_PROMPT_AUTO_LOGIN.md` 施工：登录页要求点选验证码时，`PhyVlabSessionProtocol` 先用占位四字段 JSON 在**当前会话** `POST /login/captcha_verify.php` 打卡；只有本次响应 `ok === true` 才带“已通过”标记提交一次密码，`ok === false`、非 2xx、网络异常一律回到 `CaptchaRequired`（不算凭证错误，不清已保存会话）。`signInWith` / `verifyConfiguration` 同享该路径；`PhyVlabCaptchaPolicy.SILENT_FIRST` 为开发者总闸。
- 手动兜底：物理在线页新增常驻「手动完成人机验证」入口（`PhyVlabUiState.manualCaptchaAvailable`，`accountLoginRequired` 与 SESSION_EXPIRED / NETWORK 失败时均可用）；`ShellActions.requestManualPhyVlabCaptcha()` 打开面板前先 `awaitAutoLoginIdle()` 等自动登录释放 `loginMutex`；成功后 `manualLoginSucceeded()` 统一做 `rememberCurrentSession` + `markSessionChanged` + 清失败态。验证码 UI / WebView 路径未删除。
- 验证：`:shared:desktopTest` 1632 项、5 失败、1 跳过，失败项为 Windows 本机既有的 `DesktopAgentIntegrationTest`（3，符号链接/Unix 脚本权限）与 `MacUninstallCleanerTest`（2，macOS 路径假设），PhyVlab 相关 12 个套件 104 项全绿（新增 12 项）；`:androidApp:assembleDebug`、`:windowsApp:compileKotlinWindows` 用 `C:\Program Files\Java\jdk-21`（本机默认 JDK 26 会让 Android 的 `JdkImageTransform` 失败）BUILD SUCCESSFUL。真实接口取证（未用账号）：`GET /login/index.php` 200 且含验证码控件；同形状占位 JSON `POST /login/captcha_verify.php` 返回 `{"ok":true,"degraded":true,"msg":"验证服务不可达，已放行"}`。
- 未验证：真机/桌面真实账号完整登录与抓包顺序（用户按文档 §6 验收）；iOS 目标与 macOS 桌面包在 Windows 本机无法构建（交 PR CI）。

### 1. Android 旧版 Conscrypt 内置 PEM 解析崩溃热修（`2.0.2-Alpha-fix` / Build 47，待实机验证）

- **现象与根因**：`v2.0.1-KMP`（Build 46）在小米平板与荣耀设备上可用，但在部分 vivo 设备及华为纯血鸿蒙「卓易通」容器内登录和检查更新（含 GitHub/Gitee）全部失败，提示「无法连接学校登录服务」与「检查更新失败」。反汇编线上 Release APK DEX 确认：`SchoolTlsTrustManager.kt` 中 `GEOTRUST_G2_TLS_CN_2022_CA1_PEM` 使用三引号字符串未 trim，编入常量首字节为 `\n`（`0x0A`）。上游 Conscrypt 在 2025-06-10（commit `acb13a9082`）之前仅按 `buffer[0] == '-'` 区分 PEM 与 DER，导致旧版 Conscrypt 在 `AndroidSchoolTlsTrustManager.default()` 初始化时抛 `ParsingException`，进而拖垮 `OkHttp` 全量 HTTPS 请求。
- **本分支改动**：
  - `SchoolTlsTrustManager.kt`：`GEOTRUST_G2_TLS_CN_2022_CA1_PEM` 改为直接以 `"-----BEGIN CERTIFICATE-----\n"` 开头的编译期拼接常量（零前导换行）；新增 `normalizeX509CertificateBytes` / `parseX509Certificates` 剥离 PEM 前导空白/BOM/注释并保留 DER（`0x30`）直通，应用于 `bundledIntermediates`（带 `runCatching` 降级保护）和 AIA 拉取路径。
  - `KtorEngine.android.kt` & `proguard-rules.pro`：`delegateExtensions` 改为 `runCatching { X509TrustManagerExtensions(delegate) }.getOrNull()` 容错降级，并补齐/keep `isSameTrustConfiguration(String?, String?)`。
  - 同步各端及 `remote-site-template` 版本号至 `2.0.2-Alpha-fix` / Build 47，补充 `SchoolTlsTrustManagerTest` 与版本测试。
- **本地验证与测试包**：
  - `python3 scripts/sync-bundled-changelog.py --check` 通过；`remote-site-template` `npm test` 86/86 通过；`:shared:desktopTest` 1620 项（1619 通过、0 失败、1 项 Windows 专属测试跳过）。
  - `:androidApp:assembleDebug`、`:androidApp:assembleRelease`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:shared:compileKotlinIosArm64`、`:shared:compileKotlinIosSimulatorArm64` 全部 `BUILD SUCCESSFUL`。
  - Release APK 校验：`aapt2 dump badging` 确认 `versionCode='47'`、`versionName='2.0.2-Alpha-fix'`；`apksigner verify --verbose --print-certs` v2 签名通过且证书 SHA-256（`5d0dabc3...466c773`）与正式版 `v2.0.1-KMP` 一致，可直接覆盖安装；`dexdump` 确认 DEX 中 `GEOTRUST_G2_TLS_CN_2022_CA1_PEM` 常量以 `"-----BEGIN CERTIFICATE-----\n"` 开头且 `AndroidSchoolTlsTrustManager` 保留了反射方法。
  - 本地签名测试包：`~/Downloads/BJTUSelfService-KMP-2.0.2-Alpha-fix-build47-arm64-v8a.apk`（SHA-256 `2c7f5ad740cf5ab24a49e6401defd93a7ebd66b3e91f3f7743b5197dbc590cbf`）。
- **未验证边界**：尚无 vivo 与鸿蒙「卓易通」真机环境，需用户将本地 Build 47 APK 发给反馈同学实机验证登录与 Gitee 更新检查。

### 2. 物理在线登录恢复（2026-11-06 CDP 取证）

- **问题一（网页独立账号登录新增点选验证码）**：
  - 学校物理在线独立登录页新增阿里云图形点选验证，需先 `POST /login/captcha_verify.php` 通过验证后再提交 Moodle 登录表单。
  - 用户已确认手动点选后可以正常登录，但每次新建立会话均需点选；App 现有独立登录协议只提交账号、密码和隐藏字段，无法在无界面下完成图形点选。
- **问题二（统一身份认证 OAuth2 回跳与账户信息拉取失败）**：
  - 统一认证走 `cas.bjtu.edu.cn/o/authorize/`。首轮与第二轮（2026-11-06）Chrome CDP 实测发现两层问题：
    1. **回调参数拆分**：原始回调带授权码时，`state` 内嵌的 `sesskey` 被拆到了外层查询参数；仅在拆出字段与本次原始 `state` 一致时恢复原编码，同一 `MoodleSession` 下可通过原会话校验并将授权码转发为 `oauth2code`。
    2. **服务端账户信息缺失（阻塞项）**：通过回调会话校验后，`/admin/oauth2callback.php` 303 到 `/auth/oauth2/login.php`，后者 303 回登录页，中文提示「缺少账户信息，可能是配置有误」，英文明确显示 `No user information was returned`（对应 Moodle 上游 `loginerror_nouserinfo`，不同于字段不全的 `loginerror_userincomplete`）；三次复测（中文登录页、英文登录页、从“我的课程”触发）一致复现，访问 `/my/courses.php` 同样 303 回登录页。Moodle 服务端到学校身份提供方的 userinfo 请求及后台映射配置在客户端不可见、无法从客户端修复。
- **2026-11-09 本分支在做**：搁置学校 OAuth2。首页和作业同步状态新增「输入验证码」，设置页保存时先完成点选。独立会话收到验证码通过结果后才提交一次密码，确认「我的课程」可访问再接入应用会话。失败或取消保留设置页输入，已有缓存仍可读。
- **真实页面取证**：临时调试窗口点选出现「人机验证异常」。AutoConnect 接入用户正常 Chrome 窗口后确认学校已登录，`/my/courses.php` 返回 200 并有退出链接。桌面应用使用系统浏览器打开临时本机点选页，手机使用平台 WebView，页面不持有账号、密码或 Moodle 会话。
- **本地验证**：`./gradlew :shared:desktopTest` 重跑通过（1438 项，跳过 1 项）。`:shared:compileKotlinIosArm64`、`:shared:compileKotlinIosSimulatorArm64`、`:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 通过。Android Pixel 10 Pro XL 模拟器使用虚构凭据验证学校验证码加载、进入点选、关闭后返回原设置页并保留两个输入框。iOS 签名模拟器构建成功，iPhone 17 Pro 的显示连接及安装卡住，按用户要求改用 Android。macOS 源码窄窗口 smoke 启动后已退出，未目视验收。
- **Android 真实账号验证**：用户完成点选后，Moodle 登录 POST 返回 303。保存后返回原生页面时，旧页面作用域取消了首次刷新，所以作业先显示缓存和「等待同步」。用户手动刷新后，日志确认复用会话并拉取 4 门课程、20 条活动记录。
- **后续修复（代码待提交）**：账号设置与同步状态两处的登录成功回调改为由会话刷新协调器提交物理在线刷新。有效的 Moodle 会话使用按 MIS 与物理在线账号隔离的系统安全存储，重启后先探测课程页再复用；明确返回登录页时清除会话，临时网络失败则保留。显式退出或清除物理在线账号时清理会话。
- **最新验证**：在持有真实会话期间完成共享桌面测试（1442 项，1 项跳过，全部通过）；重跑 Android、桌面、Windows、iOS arm64、iOS simulator 编译及 Android Debug 包构建成功。iOS 签名 simulator 构建成功，Device Hub 显示连接卡住，按用户要求只用 Android 做界面验证。
- **尚待验收**：本轮保留 Android 模拟器现有真实登录，未安装会话持久化版本，因此升级后的冷启动复用尚未实测。
- **本地测试包（2026-11-09，Build 45）**：签名 Release APK 与 ad-hoc 侧载 IPA、Apple Silicon DMG 已复制到 Downloads。APK 签名指纹和正式版 v1.8.6 一致。IPA 的宿主和小组件 App Group 与版本/Build 已校验。DMG 包内 App 签名、macOS SDK 27.0、最低 macOS 12.0 和磁盘映像校验通过。这些是本地下载文件，不是 GitHub Release。

### 3. 物理在线作业详情与老师附件真实页面校验（PR #98/#99 后续）

- PR #98/#99 新增了从物理在线作业说明 HTML 中解析老师附件（`pluginfile.php` 链接与内嵌图片）、草稿/最终提交状态判定（`phyVlabAssignmentDetailHasSubmission`）以及单批详情同步最多恢复 1 次会话的保护。
- 此前受上述登录问题阻塞，老师附件解析仅通过脱敏 fixture 测试验证；待登录恢复后，需用真实学校页面核对 `pluginfile.php` 附件解析、重定向白名单下载与缓存补全。

### 4. 手动验证码在 iOS 上提交后卡住

- **现象**：iPhone 完成点选、验证码变绿后，弹层停在页面自带的「正在提交验证结果…」，`开始验证/重新加载` 均为禁用态，物理在线进不去；同期 iPad 的旧会话一小时后仍可用。
- **判断**：旧版截图将范围缩小到网页产出结果后、原生弹层切换到登录状态前。学校登录页没有「其他设备登录 / 踢掉」类文案，平板会话也没被踢；iOS 用每 350 ms 轮询 `window.phyVlabCaptchaProof`，页面已经跑完 `$send` 却始终没被宿主取走。
- **11-09 尝试**：iOS 改为 `WKScriptMessageHandler`（名称 `phyVlabCaptcha`）由 WebKit 主动投递，去掉轮询与 WebView 引用；`phyVlabCaptchaHtml` 改为按平台选交付方式（`WindowVariable` / `ScriptMessage` / `LoopbackFetch`）；页面交付后 15 秒没有反应就把「重新加载」放回来并提示；iOS 页面加载失败回传 `onUnavailable`；提交验证结果加 60 秒超时，超时后恢复「重试」与可关闭；新增 `PhyVlabCaptchaHtmlTest`（5 项）。
- **11-09 验证**：`:shared:desktopTest` 1447 项 0 失败 1 跳过（`*PhyVlab*` 80 项 0 失败）；`:shared:compileAndroidMain`、`:windowsApp:compileKotlinWindows`、`:shared:compileKotlinIosSimulatorArm64`、`:shared:compileKotlinIosArm64`、`:shared:linkDebugFrameworkIosSimulatorArm64` 均 BUILD SUCCESSFUL；签名 iOS 模拟器 `xcodebuild` Debug `** BUILD SUCCEEDED **`，装进 iPhone 17 Pro 模拟器启动到首页正常（未点验证码）。
- **侧载包（2026-11-09 20:10）**：`~/Downloads/BJTUSelfService-KMP-2.0.0-Alpha-build45-iOS-unsigned.ipa`（23 MB，SHA-256 `81af01a9b14824ec142a90f92b29a4813da4cb18a852622e656ad8f4792a1b17`）。Release `generic/platform=iOS` 未签名构建后按 CI 改名 `Payload/BJTUselfServiceKMP.app`、`scripts/sign-ios-sideload-app.sh` ad-hoc 签名（宿主与小组件 App Group 均 `group.team.bjtuss.bjtuselfservice.kmp`，版本 2.0.0 / Build 45 一致）。包内二进制已确认含新的页面提示与 `phyVlabCaptcha` 通道、不再含旧轮询表达式。同名旧包（15:52）移到 `.artifacts/package-build45-previous/`。
- **11-10 真机反馈**：11-09 侧载版仍先显示「正在提交验证结果…」，随后触发 15 秒未收到提示。截图能确认页面进入交付阶段，旧版究竟在哪一步丢掉结果仍待真机证据。用户此前在 Android 和 macOS 验证过 `a728ffb5` 版本，本轮反馈来自 iOS。
- **本轮改动**：iOS 由 `WKWebView.callAsyncJavaScript` 在主文档里等待单次结果，退出旧脚本消息通道。读取/解析失败与网页进程退出交给原生弹层结束当前尝试，重试新建 WebView。Android 仍使用页面变量，macOS/Windows 仍使用回环 POST。
- **11-10 限资源验证**：Gradle 改用单 worker、禁用并行、JVM 堆上限 1536 MiB。`:shared:desktopTest` 共 1447 项，0 失败、1 跳过（包含验证码 HTML 的通道检查）。iOS 真机与模拟器 Kotlin 目标、macOS、Windows 和 Android 共享源码编译通过。 Android 首轮 APK 构建遇到旧工作树路径的 dex 缓存，移开这一项本地缓存后，单 worker 重跑 `:androidApp:assembleDebug` 通过。脱敏 JavaScript 样例验证了四字段交付、重复回调只接受首个结果、超时后的重开提示。
- **11-10 运行验证边界**：命令行 WebKit 测试进程无响应，移出 CI 测试目录。独立 UIKit 测试应用编译通过。iOS 27.0 模拟器安装超时，iOS 27.1 模拟器报数据迁移失败且安装超时。已结束本轮模拟器尝试。签名宿主构建、iOS 运行时回传与 iPhone 真机点选仍待验收。

- **11-12 真机反馈**：SideStore 的 Build 45 截图依次显示验证码通过、正在提交结果，15 秒后显示应用未收到结果。故障发生在原生弹层进入「正在登录物理在线」之前，后续在同类真机现场确认 WebKit 中结果已就绪，见下文。
- **11-12 真机调试准备**：Xcode 对独立 ID `team.bjtuss.bjtuselfservice.kmp.ios.captchadebug` 的 Debug 签名构建成功，`codesign --verify --deep --strict` 通过，确认独立 App Group。iPhone 17 Pro（iOS 27.3）安装报免费描述文件的三个 App 名额已满。当时保留了 SideStore 版。用户要求后续只用真机，模拟器已关闭。
- **11-12 SideStore 诊断**：LLDB 曾成功附加到现有侧载版并分离；Release 默认关闭 AppLog，尝试临时打开未成功，控制台没有采集到验证码交接日志。随后用户移除了旧侧载版以腾出名额。
- **11-12 真机安装**：`xcrun devicectl device install app` 成功安装独立 Debug Build 45，设备应用列表已确认。用独立测试项验证 Keychain 写入、读取与清除，Device Hub 显示 `SECURITY_SMOKE_PASS`。以正常模式重新启动，并接上筛选过的验证码交接日志。

- **11-12 真机复测**：本次手动验证记录到 `captcha proof received`、Moodle 登录 POST 返回 303、同步会话就绪。随后两次用 `devicectl device process launch --console --terminate-existing` 冷启动，均无验证码与密码 POST，课程页 200 并解析 4 门课，确认有效会话可复用。用户指出本次没有复现会话失效，随后于当天晚间抓到复发现场。

- **11-12 真机故障现场**：iOS 27.3 调试版在首页物理在线验证码显示「已完成验证，但应用没有收到结果」。据用户复测，关闭弹层重输和重开 App 都复现。旧控制台文件停在较早的成功同步。LLDB 附加到同一进程，确认 WebView 停止加载、导航代理仍在、网页 `readyState=complete`、结果 Promise 已完成，原生代理仍为 `awaitingResult=true, active=true`。只读取布尔值与状态，未读取或输出验证码结果内容。
- **验证码结果读取修复**：去掉 iOS 端跨用户点选过程等待 Promise 的调用。WebView 加载本地验证码页后，原生每次用有超时的短求值读取已完成的页面结果，成功只交付一次，失败由原生弹层提供重试。Android 沿用原页面变量，桌面沿用回环。

- **修复版真机安装**：同一调试 Bundle ID 的 Xcode 真机签名构建成功，`codesign --verify --deep --strict` 通过，覆盖安装成功，设备上的独立钥匙串自检通过。正常启动后日志已连接，用户完成真实点选后仍卡住。控制台出现 `captcha proof received`，没有后续登录 POST，真机仍停在网页的超时提示。轮询已经取到结果，本次卡在原生登录流程启动之前。
- **修复版构建验证**：`:shared:desktopTest` 共 1446 项，0 失败、1 跳过；`:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:shared:compileKotlinIosSimulatorArm64` 均成功。只编译模拟器目标，未启动模拟器。

- **弹层内提交修复**：UIKit 原生弹层有自己的 Compose 根。验证码结果的接收和随后的登录协程移到实际可见的弹层正文，避免依赖背后页面的 Compose 调度。增加结果是否被接收、提交是否开始与结束的脱敏日志。
- **后续验证**：`:shared:desktopTest` 共 1446 项，0 失败、1 跳过。Android Debug、macOS/Windows Kotlin、iOS 模拟器目标编译和 iOS 真机签名构建均通过。新版已覆盖安装到 iPhone，钥匙串自检通过，正常启动后已接上真机日志。随后用户反馈首页同步弹层的「输入验证码」没有打开验证码弹层，Device Hub 同样复现。入口读取账号的协程已改用主线程调度，避免在 UIKit 弹层覆盖期间等待背后 Compose 页面的调度。随后覆盖安装了入口修复版，签名和钥匙串自检通过。Device Hub 确认首页「输入验证码」可以打开弹层，用户手动点选后日志依次记录收到结果、弹层接收、开始提交、登录 POST 303、会话 Ready，课程页 HTTP 200 并同步 4 门课。

- **登录成功后关弹层**：在真机课程同步成功后仍看到空的「物理在线验证码」弹层。同步入口成功后直接清除验证码弹层状态并刷新，取消路径仍返回同步详情，避免成功时同一轮关闭验证码又打开同步详情。新包签名构建与覆盖安装成功，钥匙串自检通过，冷启动复用现有会话，课程页 200 并同步 4 门课。成功后自动关闭需在下一次真实验证码流程验证。最终版 `:shared:desktopTest` 共 1446 项，0 失败、1 跳过，Android Debug、macOS/Windows Kotlin、iOS 模拟器目标编译及 iOS 真机签名构建通过。

- **11-13 关弹层修复、真机验证与 2.0.0-KMP 发版准备**：
  - 根因定位：`IosNativeSheetPresenter` 旧 `dismissIfReady` 用 Kotlin 引用 `!==` 比较同一 ObjC `UIViewController` 的不同包装器误判 `sameRef=false` 导致静默跳过 `dismissViewControllerAnimated`，且每次 `createPresentation()` 独立状态未序列化，同步失败弹层关闭与验证码弹层弹出互撞；`PhyVlabCaptchaSheet` 在 `Ready` 时清空内容引发 `setFittedContentHeight` 与关闭竞态。
  - 修复方案：`IosNativeSheetPresenter` 增加按宿主 `owner` 共享的 `SheetHostCoordinator` 序列化 UIKit 呈现/关闭队列、改用 ObjC `!=`（`isEqual:`）判断并加 1.2s dismiss watchdog；`PhyVlabCaptchaSheet` 成功后进入 `"验证成功，正在关闭…"` 状态并调用 `LocalDismissNativeSheet`；调试版「退出物理在线会话（调试）」按钮按用户确认保留（仅 Debug 构建显示）。新增 `PhyVlabCaptchaSheetDismissTest`（2 项）。真机（iPhone 17 Pro 有线调试，`captchadebug` 构建）已实测验证验证码可正常输入、登录成功后弹层自动关闭；随后的仅日志脱敏清理未再重装真机，代码编译与单测均已重跑通过。
  - 2.0.0-KMP 发版与模板同步准备：版本从 `2.0.0-Alpha` 切为 `2.0.0-KMP`（Build 45）；`docs/releases/v2.0.0-KMP.md`、`scripts/sync-bundled-changelog.py` 去掉「发布草稿」并补入物理在线图形验证码与物理实验/物理在线修复条目；同步 `multiplatform/remote-site-template` 模板版本至 `2.0.0-KMP`、修正 13 个工具核对与 `SETUP.md` / `RemoteSetupGuide.kt` / `README.md` 增量升级与 `0003_attachments.sql` 迁移指导，并在 `SecurityReleaseConfigTest`、`MobileRemoteAgentTest`、`BundledChangelogTest`、`AppUpdateCheckerTest`、`SettingsScreenModelTest` 同步锁住校验。
  - 本机验证完成 `remote-site-template` `npm test`（82/82）、`sync-bundled-changelog.py --check`、`:shared:desktopTest`（1449 项：1448 通过、0 失败、1 项 Windows 专属测试在 macOS 跳过）、`:desktopApp:test`、`:androidApp:assembleDebug`、`:windowsApp:compileKotlinWindows`、`:shared:compileKotlinIosArm64` / `IosSimulatorArm64`、`:desktopApp:createDistributable -PmacosAppImageSmokeTest` + macOS 包检查、iOS 18.0 部署目标/Swift 类型检查、`xcodebuild -configuration Debug -destination 'generic/platform=iOS'` 与 `verify-apple-release-metadata.sh`。iOS `Release` 全量链接在本机 16 GiB 内存下守护进程中断，Release 产物与 Windows/Android Release 包交由 GitHub Actions CI 完成。
  - PR #101 自动审查修复与复测（2026-11-13）：逐条修复 8 条审查意见（非 iOS `AppleSheet` / `AppleSheetOrAlert` 默认「关闭」按钮绑定 `dismissEnabled`；`PhyVlabSessionProtocol` 会话归属校验与 `PhyVlabAccountModel` 保存失败清理未归属会话；登录页无验证码时设置页直接保存、`prepareManualLogin` 降级无验证码提交；`AppRefreshCoordinator.enqueueFresh` / `PhyVlabScreenModel.refreshWaiting` 排空旧在途 `PHYVLAB` 刷新后再重启新刷新；`KtorSchoolHttpTransport` 会话代次校验防止 `clearPhyVlabSession` 与在途 `adoptPhyVlabSession` 竞态；`IosNativeSheetPresenter` 保留重试按钮目标、`isBeingDismissed()` 分支保留 delegate 并接续 watchdog、宿主排改 FIFO 队列）。重跑 `:shared:desktopTest`（1458 项：1457 通过、0 失败、1 项 Windows 专属跳过）、`:desktopApp:test`、`:androidApp:assembleDebug`、`:windowsApp:compileKotlinWindows`、`:shared:compileKotlinIosArm64` / `IosSimulatorArm64`、`:desktopApp:createDistributable`、`remote-site-template` `npm test`（82/82）、`xcodebuild -configuration Debug -destination 'generic/platform=iOS Simulator'` 与 `verify-apple-release-metadata.sh` 通过（未启动 iOS 模拟器）。

---

## 已知限制与日常维护备忘

- **私人远程 Site 升级**：PR #99 合入后，如需启用按设备增量快照（`PATCH /api/v1/device/snapshot`）与作业附件分块上云，需重新部署 `multiplatform/remote-site-template` 并执行 D1 迁移 `0003_attachments.sql`（旧模板自动回退全量上传、不传附件）。
- **校园网与学校端点特性**：
  - 物理实验、演示实验、物理在线需校园网；物理实验主域名 `http://wlsy.bjtu.edu.cn/` 失败或 6 秒超时会自动回退 `http://59.64.5.228/`（见 `docs/security/physics-lab-ip-backup-2026-11-02.md`）。
  - 智慧教学（课程平台作业/课件）直连 module 28 仍被跳往旧 CAS，当前通过本科服务平台 `jwcZhjx` 自动回退建会话。
  - 教务系统 `aa.bjtu.edu.cn` 偶发拒绝 443 连接时，App 正常进主界面并保留成绩/课表/考试离线缓存。
  - 会话过期且学校恰好要求验证码时，后台静默恢复会停下交给用户，需重登或重开 App 手动输入验证码。
- **测试环境已知差异**：Windows 本机跑全量 `:shared:desktopTest` 时，`DesktopAgentIntegrationTest`（3 项）与 `MacUninstallCleanerTest`（2 项）因 Unix 脚本/符号链接权限与 macOS 路径假设失败，在 macOS 与 CI 上全绿。

---

## 接下来

1. 用户将 `~/Downloads/BJTUSelfService-KMP-2.0.2-Alpha-fix-build47-arm64-v8a.apk` 发给 vivo 与华为鸿蒙「卓易通」用户实机验证登录与 Gitee 检查更新；确认通过后决定最终正式版本号（如 `2.0.2-KMP`）、发布说明、提交 PR 与发版。
2. 物理在线登录修复通过验收后，用真实页面核对作业详情与老师附件解析。
3. 重新部署私人远程 Site 模板并执行迁移 `0004_device_polling.sql`。
