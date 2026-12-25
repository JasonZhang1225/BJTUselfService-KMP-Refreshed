# BJTUselfService KMP 工作日志

> 本文件是**只追加的工作日志**，记录已经合入 `main` 或已发版的工作：做了什么、为什么、验证命令与结果、实机现象、未验证边界和决策。它不是待办清单：当前状态与计划见 `memory.md`，原则与边界见 `AGENTS.md`。
>
> - **写入**：一项工作合入 `main`（PR 合并）或发出版本后，在文件**末尾**追加 `## YYYY-MM-DD 标题（分支/PR/版本）` 条目；不改写旧条目，事实有误时追加更正条目。
> - **检索**：不要通读，用 `rg` 按功能名、类名、版本号、PR 号查同类问题与既往证据。
> - **结构**：2026-10-09 之前是迁移期（M0–M17）按里程碑整理的归档，其中“决策记录”一节集中了迁移期决策；之后严格按日期顺序记录。
> - 本文件不含账号、密码、Cookie、令牌、真实验证码会话或任何敏感信息。迁移期条目里残留的“待办/待复验”句式只代表当时状态。

# 第一部分：迁移期归档（2026-07-29～2026-10-09）

## 未拆分的历史基线（M0 之前）

- 已检查现有仓库结构和主要依赖，确认它是 Kotlin/Java + Jetpack Compose 的原生 Android 应用。
- 已确定迁移路线：Kotlin Multiplatform + Compose Multiplatform，目标平台为 Android、iOS 和 macOS。
- 已从 `main@9d8da18` 创建并切换到本地 `ZJG` 分支（后作为分支创建点保留）。
- 已创建 `goal.md`（记录迁移范围、技术方向、里程碑和完成标准）与 `CLAUDE.md`（记录协作方式、平台边界、安全规则、Apple 设计原则和验证要求）。
- 已冻结现有 Android 工程：根工程不参与 KMP 改造；新实现只写 `multiplatform/`。

## M0：基线与工具链

- 2026-07-31：用户授权将根工程 `app/` 等工作树补齐到正式 `v1.7.0` 源码（壁纸/Haze、周视图小组件、作业附件、`upId` 同步身份、教室安排修复等）。本机保留 `compileSdk/targetSdk 36`、阿里云镜像与 `local-maven`，并为 ucrop 增加 JitPack；`MainActivity`/`SettingScreen` 采用 1.7.0 功能代码并仅补 `versionName` 空安全以便编译。`:app:assembleDebug` 在 Android Studio JBR 21 下 `BUILD SUCCESSFUL`。`multiplatform/` 未改动。提交 `e74d60a` 已推送到 fork `mine/main`。
- 已确认正式 Release `v1.7.0` 于 2026-07-29 发布，对应提交 `419313d`，不是草稿或预发布，发布资产包含 `BJTUSelfService-1.7.0_arm64-v8a.apk`。
- 已通过远端 compare 确认 `419313d` 是 `9d8da18` 的后代，领先 9 个提交且没有分叉；`ZJG@9d8da18` 只保留为分支创建点，发布与功能基线已调整为 `v1.7.0@419313d`。
- 已把 1.7.0 的成绩自选、课程表当前周修复、作业附件下载、作业同步修复、课程表小组件周视图、底部导航/壁纸/玻璃态优化和教室安排修复全部纳入 KMP 三端迁移与回归范围。
- 已下载并隔离保存官方 1.7.0 APK 与标签源码；APK SHA-256 为 `c48b4ddb8f2fdbbb30b546e9f67d34a12fdf4041861dc27b9318c70d428dad3f`，清单核验为 applicationId `team.bjtuss.bjtuselfservice`、versionCode 8、versionName `v1.7.0`、minSdk 28、target/compileSdk 34。
- 已核对工具链：Apple Silicon arm64、macOS 27.0、Xcode 26.6、Apple SDK 26.5、iOS 26.2/26.5 模拟器、Android Studio JBR 21.0.10、Temurin JDK 25、Android AVD `Pixel_10_Pro_XL`。
- 已使用 Android Studio JBR 21 运行 `:app:testDebugUnitTest` 和 `:app:assembleDebug`，结果 `BUILD SUCCESSFUL in 9s`；记录了 Kapt 对 Kotlin 2.0 回退 1.9 和 Gradle 9 弃用兼容警告。
- 已把官方 v1.7.0 APK 安装到 Pixel 10 Pro XL API 37.1 模拟器，并按用户动作时授权完成一次真实 CAPTCHA 登录；“正在登录...”结束后首页/应用/设置保持可用。
- 用户于 2026-07-30 表达持续授权：在本机原 Android App 与本机 iOS/macOS 移植版所复现的同一北交大登录流程中，后续获取、识别、填写和提交 CAPTCHA 不希望逐次确认；若执行环境存在不可豁免的 CAPTCHA 动作时确认规则，则只按其最小要求确认。账号来源、登录目标或凭据接收方发生变化时仍须重新确认。
- 已创建 `docs/migration/m0-baseline.md`，记录基线身份、工具链、构建证据和当前视觉观察。
- 已用稳定 Xcode 26.6 完成 KMP framework、SwiftUI 宿主、Swift 编译/链接、iOS 26.5 Simulator 安装与运行；本机 Xcode 26.6 对当前 M1 组合实测可用。
- 已基于 1.7.0 隔离源码和真实登录行为更新 `docs/migration/feature-matrix.md`；每项区分通过、部分验证、仅确认入口和未执行。

## M1：最小 KMP 骨架

- 已完成 M1：`multiplatform/` 使用 Kotlin 2.4.10、Compose Multiplatform 1.11.1、Material 3 `1.11.0-alpha07`、AGP 9.1.1 和 Gradle 9.3.1，采用 `shared + androidApp + desktopApp + iosApp` 独立结构。
- 已创建 `docs/migration/m1-result.md` 和三端脱敏证据图；`iosSimulatorArm64Test` 执行器曾长时间无输出后中止，不能写成通过，iOS 可运行性由 framework/Xcode build/真实首帧证明。
- `docs/migration/m1-frozen-boundary.md` 已完成交付复核：受保护 Android 根工程仍为 154 个跟踪文件、原有 6 条用户修改，M1 前后聚合 SHA-256 都是 `a2b8313387fa6902cb8297554a2724c63dfddcfdd800f5f536374e44bbe1c73f`。
- M1 后已复跑冻结根工程 `:app:testDebugUnitTest :app:assembleDebug`，结果 `BUILD SUCCESSFUL in 9s`。
- 已使用 Computer Use 保持 Android Studio Running Devices 在前台，并逐页打开首页、应用、设置、七个核心入口与安全二级流程。
- 已确认真实行为：邮箱 SSO 进入桌面式 Webmail；校园卡/校园网为确认弹层；成绩支持自选模式和详情；课程表有切换学期/14 周选择；作业详情含内容/附件及上传下载入口；课件可展开资源；教室为教学楼—教室两级；其他功能为校历和中英文成绩单。
- 已在 `docs/migration/visual-baseline/` 保存 19 张本地脱敏基线图及安全说明；目录没有 `raw` 文件。WebView 内容不使用可访问性文字框脱敏，邮箱图被整页覆盖；Dialog 背景额外覆盖。
- 已确认设置页的主题菜单、检查更新和清除数据确认层；没有改变开关、壁纸、主题或账号，也没有执行下载、上传、充值、分享、发送、清除或退出。
- 已只读检查 Android 验证码流程：当前输入为 `130×42`、RGB、CHW、`[0,1]`，模型输出按 8 个位置 × 15 类解码。
- 已决定 Apple 首版必须支持验证码图片展示、刷新和手动填写；Core ML 自动识别是非阻塞增强，不能只凭“模型可以运行”就启用。
- 已读取 Computer Use 和 Apple Design 技能，并把适用规则写入项目文档。

## M2：共享领域层

- 已完成 M2：在 `shared/commonMain` 建立无 Room/Android/JVM 依赖的成绩、课程、作业、考试模型，以及成绩计算/筛选/排序、稳定选中恢复、课程周次和作业日期规则。
- M2 使用官方 `kotlinx-datetime 0.8.0`；时间与时区由调用层注入，测试不依赖真实系统时钟。
- M2 已对照隔离的 `v1.7.0@419313d` 源码；成绩页和选中恢复规则与冻结分支对应实现无差异。
- `:shared:desktopTest` 共 19 个测试全部通过；`:shared:compileTestKotlinIosSimulatorArm64`、`:androidApp:assembleDebug` 和 `:shared:linkDebugFrameworkIosSimulatorArm64` 同次构建成功。

## M3：网络、登录与解析

- M3 已完成：共享登录状态机、HTTP transport、Ktor Android OkHttp/iOS Darwin/desktop CIO 引擎、内存 Cookie 会话和 CAS/MIS/AA HTML 解析已进入 `shared`。
- Ktor 使用 3.5.1、Ksoup 使用 0.2.6；没有复制 Android 的 trust-all TLS 与 hostname verifier。
- 登录协议对象已对密码、学号、CSRF、CAPTCHA、Cookie、响应正文和 URL 查询参数做字符串脱敏；Desktop 当前共 35 个测试全部通过，iOS Simulator 共享目标、Xcode App 与 Android APK 构建成功。
- M3 已接入共享 Compose 登录 UI；Android/iOS 紧凑窗口和 macOS 宽窗口首屏已用 Computer Use 实际验证并保存脱敏证据。
- iOS 26.5 与 Pixel 10 Pro XL Android 17 的 KMP App 都已通过真实 MIS→CAS 重定向、Cookie、HTML 隐藏字段、CAPTCHA 提交、MIS profile 解析与 AA module 10 联动，并显示“登录成功”。
- 真实验收发现 CAS POST 有时已建立 MIS Cookie 但最终响应地址仍停留在 CAS；当前协议会主动探测 MIS home，再决定是否失败，因此 iOS 最终版本已验证一次 CAPTCHA 提交直接成功。
- 真实验收发现 iPhone 紧凑高度下主登录按钮不易到达；紧凑介绍区和表单间距已调整，按钮现在直接出现在 iPhone 17 Pro 视口内。
- 真实凭据只在 Computer Use/临时本地输入脚本与本机移植版内短暂使用，随后清除变量、临时脚本和完整截图；泄密扫描为 0 个文件命中，成功页未保存为证据。
- 已发现并修复 KMP 客户端缺少浏览器 User-Agent 的协议差异（原 Android App 登录请求带桌面 Chrome UA）；修复已进 `KtorSchoolHttpTransport` 并通过测试与三端重建，但单独不能解决当前登录阻塞。

## M4：持久化与账户安全

- M4 已接入共享账户安全协调器和版本化凭据载荷；记住选项只在登录成功后保存，取消选中与退出登录都会清除凭据和普通偏好。
- Android 使用 Keystore AES/GCM 加密后只在私有 SharedPreferences 保存 IV 与密文，debug 合成凭据运行烟测为 `SECURITY_SMOKE_PASS`；该烟测 Activity 仅存在于 debug APK，release 清单只有正式 MainActivity。
- macOS 使用 Security.framework Keychain，JNA 5.17.0 只负责本机框架调用；合成凭据真实 Keychain 往返测试通过，自包含 App 使用 Temurin JDK 25 打包成功。
- iOS Keychain 实现已经通过 Simulator arm64 与真机 arm64 编译；未签名 Simulator 运行返回 `errSecMissingEntitlement (-34018)`，伪造 ad-hoc entitlement 的试验被拒绝启动并已完整回退，后续必须使用合法 Apple 签名身份验证。
- M4 普通缓存采用 SQLDelight 2.3.2，当前 schema v2 包含成绩、课程、考试、作业、成绩自选、账号元数据和全局设置七张表；业务缓存按 `account_scope` 隔离，密码、Cookie、CSRF、CAPTCHA 与可复用会话禁止写入 SQLite。
- 已实现真实 `v1 → v2` 迁移、旧数据登录后认领、关闭重开、损坏后单次重建、账号范围清理和全局设置容错；退出登录会清除当前账号的安全凭据、内存会话与普通缓存，不删除其他账号缓存或全局普通设置。
- M4 后 Desktop 共 43 个测试全部通过；Android debug/release、iOS Xcode arm64 Simulator、iOS 两架构共享编译和 macOS 自包含 App 均构建成功。Android、iOS 与 macOS 已分别真实创建数据库；iOS 和 macOS 完成终止/关闭后的二次启动，macOS SQLite 只读检查为 `quick_check=ok`、`user_version=2`。
- macOS 自包含运行时已补入 `java.sql`，数据库和 Keychain 工厂移出 Compose 重组路径；Computer Use 已确认首次启动与二次启动均显示完整宽窗口登录页。
- Android 首次显示新 UI 曾耗时约 23 秒；Ktor transport 改为惰性创建后，冷启动复测 `TotalTime 13065 ms`、`WaitTime 16158 ms`，有效但仍未达到理想首屏速度。
- `./gradlew projects`、`:shared:desktopTest`、`:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:desktopApp:createDistributable`、`:desktopApp:packageDmg`、`:shared:linkDebugFrameworkIosSimulatorArm64` 与 Xcode Simulator build 均成功；DMG SHA-256 为 `8119d38cf44d2d3d45cc707c8db51d7416f71c00029165de3c3d7bcf5416dc0c`。
- Android KMP APK 已在 Pixel 10 Pro XL API 37.1 实际显示；iOS KMP APP 已在 iPhone 17 Pro iOS 26.5 实际显示；macOS 自包含 `.app` 已启动。三端显示同一份共享 Compose 页面，Computer Use 已验证平台名、紧凑/宽布局和按钮展开状态。
- 视觉验收发现并修复 Android `MissingResourceException`：新的 Android-KMP library target 必须设置 `androidResources.enable = true`，否则共享 Compose resources 不进入 APK。
- 视觉验收发现并修复 iOS `PlistSanityCheck` SIGABRT：`Info.plist` 必须包含 `CADisableMinimumFrameDurationOnPhone = true`。
- macOS 打包使用本机 Temurin JDK 25 的 `jpackage`，Java/Kotlin bytecode 对齐 JVM 21；分发包版本因 macOS 规则使用 `1.0.0`。

## M5：核心功能纵向迁移

### M5-0 首页与登录状态（含 M5.5 前置现状）

- M5 首页状态切片已完成首版：登录后默认进入首页，严格解析 `newmail_count`、`ecard_yuer`、`net_fee`，账号隔离缓存支持失败保留旧快照；邮件卡进入既有邮箱切片。
- 2026-08-01 用户指定 iOS 与 Android“完美校园”均用默认浏览器打开微信小程序链接 `https://wxaurl.cn/RLEw5IMZRKl`，macOS 显示同一链接的二维码并提示手机微信扫描；三端校园网续费统一由默认浏览器直接打开，不再分享或复制。
- iOS 实机确认：校园网进入 Safari 学校域名并在返回后保留会话；完美校园进入 `wxaurl.cn` 的“完美校园·小程序”落地页，用户确认落地正确且安装微信时会继续唤起小程序；因 Simulator 无微信，不宣称本次已在微信内打开（macOS 二维码与 Android 浏览器动作的独立复验尚未执行，见 memory 当前痛点）。
- 2026-07-31 登录页验证码显示放大：最小宽度 220dp、高度 96dp，改用 `ContentScale.Fit` 保留像素比例；macOS 自包含包已重建成功（`createDistributable` BUILD SUCCESSFUL，ad-hoc arm64）。旧包多次提交仍被 CAS 统一“登录未通过”；新包启动后 Computer Use 暂时无法附着新 Bundle ID `team.bjtuss.bjtuselfservice.kmp.macos`（list_apps 可见 isRunning=true，get_app_state 返回 Invalid app/timeout），因此放大后的验证码可读性与新会话作业/课件真实验收尚未完成。
- M5 首页周议程与 DDL 已接入：按 v1.7.0 的周一至周日口径聚合作业开始、截止（截止时间减 1 分钟归日）和考试日期，未提交且 0..48 小时截止的作业单独提醒；首页刷新并行协调状态、作业、考试和教学周既有模型。iPhone 七日按钮/日期切换/两条事件和 macOS 宽布局已用虚构数据做 Computer Use 视觉验证，期间发现并修复宽屏 DDL 全宽按钮；临时入口及示例值已清零，正式 iOS/macOS 重新显示登录页。新增 4 项测试后全量 Desktop 200 项零失败零错误零跳过，三端构建、Xcode host、macOS arm64 与严格签名检查通过。详见 `docs/migration/m5-home-agenda-result.md`。
- M5 首页四类数据变动信息流已接入：成绩、课程表、考试、作业刷新成功后按稳定身份比较旧/新快照，重复身份按出现次序配对，首次无缓存同步只建基线不误报全量新增；账号隔离未读记录可持久化、去重、限制 100 条并按域/全部清除，首页支持摘要、前后详情和真实页面跳转。2026-08-01 iOS 真实刷新后缓存计数为成绩 26、课程 43、考试 9、作业 4，信息流只有 1 个账号基线、无真实变化事件，`quick_check=ok`。因此刷新与空变化落地通过，但新增/修改/删除仍缺服务器真实样本。详见 `docs/migration/m5-home-changes-result.md` 与 `docs/migration/m7-apple-real-audit.md`。

### M5-1 成绩

- M5 第一个业务切片“成绩”已完成实现：登录后的 transport 与成绩 Repository 共享 Cookie 会话，顺序拉取 `ln/lr`，严格解析和去重；缓存优先、失败保留旧数据、账号隔离、选择恢复及退出清理均已接入。
- 成绩行与自选记录现由同一 SQLDelight 事务原子替换；本地写入失败测试证明原成绩与选择快照保持不变，避免第一张表已换而选择表失败的半更新。
- 成绩共享 UI 已覆盖同步/缓存/空/错误、学期多选、三态排序、自选课程加权平均和详情；iPhone 使用单列与底部 sheet，macOS 宽窗口使用侧栏和列表—详情。
- M5 后 Desktop 共 57 个测试零失败、零跳过；Android debug/release、iOS Simulator/arm64、macOS distributable 和 Xcode iPhone 17 Pro iOS 26.5 arm64 构建成功。release APK 仅含正式 MainActivity，凭据值在 `MisSecret.md` 外扫描命中为 0，冻结摘要仍为 `a2b8313387fa6902cb8297554a2724c63dfddcfdd800f5f536374e44bbe1c73f`。
- 最新 iOS/macOS M5 构建已实际启动并用 Computer Use 重新填入本地凭据、获取新 CAPTCHA；当时停在提交前，真实成绩同步与交互尚未宣称通过（后由 2026-08-01 M7 真实会话补齐）。

### M5-2 课程表

- M5 第二个业务切片“课程表”已实现：教师映射、本学期、选课课表和 HTTPS 当前周提示组成完整远端快照；课程与当前周按账号同事务缓存，失败保留旧快照。
- 登录后应用壳现支持成绩/课程表导航；iPhone 课表采用星期切换与纵向节次，macOS 采用七日网格和常驻详情。周选择按 v1.7.0 源码修正为“全部 + 1–26 周”，此前实机截图只同时显示了前 14 项。
- 课程表新增 12 项测试，全量 Desktop 现为 69 项并通过；Android debug/release、iOS 两架构、macOS distributable 和 Xcode Simulator 构建成功。
- 课程表 iOS 构建与 2026-07-30 聚合门禁均已通过；课程表真实数据运行与视觉验收当时待风控解除后的登录（后由 2026-08-01 M7 真实会话补齐）。

### M5-3 考试安排

- M5 第三个切片“考试安排”已完成：单一教务接口严格解析、缓存优先 Repository、类型筛选/详情状态、iPhone 卡片与底部详情、macOS 列表—详情，以及登录后第三个导航入口；8 项测试已进入 123 项全量门禁并通过。

### M5-4 作业列表与详情

- M5 第四个切片“作业列表与详情”已完成：智慧教学平台会话、学期/课程/三种任务/详情/附件元数据解析、缓存优先 Repository、课程多选、隐藏过期、三态截止时间排序、48 小时统计、iPhone 底部详情与 macOS 列表—详情，以及登录后第四个导航入口。用户先授权 macOS、后于 2026-08-01 授权 iOS 明文会话，远端采用平台注入策略：Android 只校验 HTTPS；iOS/macOS 只允许 `123.121.147.7:88/ve/`，`sessionid` 仅驻内存并参与请求字符串脱敏，页面常驻不可关闭风险提示。Computer Use 已成功填写新会话凭据与 CAPTCHA 答案，等待动作时提交确认。
- 教师附件元数据已进入详情；系统文件保存/预览、学生已交附件下载、作业上传和原生 HTML 容器明确留到 M6，当前 UI 不提供伪完成按钮。
- M5 作业任务核心测试、2 项文件网关契约测试及 multipart 脱敏测试均已通过（16 项）。

### M5-5 课件与课程资源

- M5 第五个切片“课件与课程资源”已写入工作区：严格 JSON/HTML 解析、账号范围嵌套缓存、完整递归树、单文件 ticket 下载、状态模型和登录后第五个导航入口均已接入。iPhone 使用课程选择和文件夹逐级进入，macOS 使用课程列—Outline—常驻详情。
- 课程与文件夹目录导出会保留相对层级，并已改为会话式流：先让用户选择 Android 文档树、iOS `UTTypeFolder` 或 macOS 目标目录并创建本次新根目录，再逐个下载和写入；全部成功才提交，失败或取消会回滚。三端共用安全导出名称和大小写不敏感冲突分配规则。用户先授权 macOS、后将授权扩展到 iOS；现 iOS/macOS 课件 API/资源只允许 `123.121.147.7:88/ve/`，教学日历只把 iframe 末五个安全路径段重建到 `:1936/kk/rp/`；Android 仍拒绝旧 HTTP。测试覆盖换主机/端口/协议和路径穿越。真实课件树/下载当时待新 macOS 登录会话（后由 2026-08-01 M6/M7 真实会话补齐）。详见 `docs/migration/m5-courseware-plan.md` 与 `docs/migration/m7-apple-real-audit.md`。

### M5-4/M5-5 2026-08-02 真机同步性能收尾

- iPhone 15 Pro Max 真机基线分段日志确认：课件旧实现需等待 15 门课程全部首层后才发布，完整刷新 12.143 秒，其中多门课程首层单次请求为 2.5～5.3 秒；作业旧实现串行执行 15 门课程×3 类型共 45 个列表请求并串行补 4 个得分，完整刷新 16.258 秒。
- 作业改为列表与得分各最多 3 个有界并发，去掉默认 80 ms 人工间隔，`awaitAll` 后仍按原请求描述顺序展平；并发上限、最终顺序和既有失败语义均有测试。真机清缓存复测完整刷新为 5.026 秒，另一轮为 5.140 秒，较基线约缩短 69%。
- 课件改为先返回并缓存课程目录，当前课程首层优先按需加载，切换其他课程时再加载对应首层，文件夹继续逐级按需加载；旧缓存树按课程身份保留，缓存格式升级到 v3，v1/v2 继续按完整加载语义迁移，完整目录导出前仍补齐目标课程与子树。清缓存两轮真机复测：目录 1.911/1.742 秒，当前课程首层 0.151/0.144 秒，从请求开始到首层数据齐约 2.06/1.89 秒。
- 成绩、作业、课表、考试四项自动同步对未保存设置统一默认开启，已保存的 `false` 不被覆盖。诊断完成后删除全部 `PerformanceTrace` expect/actual 与 `BJTU_PERF` 调用；最终无日志签名包通过 Desktop 全测、iOS Simulator 全测、KMP Android Debug 构建和 iPhone 覆盖安装。未提交、未打标签、未推送。

### M5-6 其他功能（校历 + 成绩单）

- M5 第六个切片“其他功能”（校历 + 中英文成绩单下载）已完成：校历走 `bksy.bjtu.edu.cn` 公开页面（聚合多 script 块解析 `url` 字段，单双引号均可，域名边界强制校验），成绩单走 `aa.bjtu.edu.cn` 会话接口（非 PDF 响应判会话失效）；下载产物经 `HomeworkFileGateway.saveFile` 系统面板保存，取消不显示红色错误。校历真实下载 9,744,588 字节。2026-08-01 iOS 有效会话已补齐中英文成绩单端到端：两个系统保存面板文件名分别为“中文成绩单”“英文成绩单”，均取消保存且恢复默认中文版。详见 `docs/migration/m5-other-function-plan.md`。
- 已修复中文 URL 未编码导致 404；2026-08-01 已用 iOS AA 会话补齐中英文成绩单真实下载与系统保存面板，不再保留“待风控解除”的阻塞。

### M5-7 教室人数评估

- M5 第七个切片“教室人数评估”已完成：11 栋教学楼、严格 JSON、名称/空位/容量筛选与四维排序、失败保留旧快照、快速切楼竞态保护、iPhone 两级列表与 macOS 列表—详情；应用壳新增第七入口。新增 14 项测试，全量 Desktop 166 项零失败，三端构建通过；真实网络验收思源楼 37 间教室（时间窗口 21:17:17—21:17:58）。HTTPS TLS 握手失败，故不加 ATS/Android cleartext 例外；iOS/Android 明确安全不可用，macOS 仅限精确明文 origin 并提示仅供参考。详见 `docs/migration/m5-classroom-plan.md`。

### M5-8 设置

- M5 第八个切片“设置”已完成首版：登录后新增设置入口；跟随系统/浅色/深色通过 SQLDelight 普通设置持久化并从根 `MaterialTheme` 即时生效；账号、v1.7.0 对齐基线、GitHub、当前账号离线缓存清理与安全退出路径已接入。自动同步、Material You、壁纸/Haze 和 Android APK 更新没有跨端生效链路，因此只显示边界说明，不提供假开关。新增 5 项测试，全量 Desktop 171 项零失败零跳过，正式源码三端构建和 Xcode host 均成功。
- 设置页 Computer Use 预览实际发现 iPhone 两个长按钮并排拥挤，已改为紧凑窗口纵向全宽、macOS 宽屏保持并排；iOS 深色切换与缓存确认框、macOS 浅色切换和关闭窗口后再次激活保持主题均通过。2026-08-01 iOS 真实账号缓存往返已执行：清除前成绩/课程/考试/作业为 26/43/9/4，确认清除后四类表、筛选和同步元数据均为 0，深色主题与会话保留；逐页重新同步后恢复 26/43/9/4，信息流仅重建无事件基线，`quick_check=ok`。退出账号仍留到当前会话不再需要时验证。详见 `docs/migration/m5-settings-plan.md`。

## M6：平台能力

### M6 文件/WebView/邮箱/macOS 菜单与窗口生命周期

- M6 作业文件共享协议已继续写入：`SchoolHttpRequest` 支持结构化 multipart，Ktor transport 发送二进制；远端支持教师附件下载、`piGaiDiv` 已交附件发现/下载，以及“临时上传回执 → `sendStuHomeWorks`”两阶段提交。
- 文件名、二进制正文、提交说明、上传回执列表、`sessionid` 和查询参数均不进入请求字符串；文件端点仍只允许学校 HTTPS origin，相关测试已通过。
- Android SAF、iOS `UIDocumentPickerViewController`、macOS 系统文件对话框三种文件网关已接入 `App`；共享详情可下载教师/已交附件，上传界面要求“选择并检查文件列表 → 提交”。
- 2026-08-01 M6 文件能力真实验收与 GB18030 修复：macOS 作业教师附件 DOCX 与课件 RAR 已真实落盘并验证文件头。iOS 随后暴露 Ktor common charset 不支持 GB18030、静默回退 UTF-8 的真实缺陷；改为 `decodeLegacyGb18030OrNull` expect/actual——Android/Desktop 用 JDK GB18030，iOS 用 CoreFoundation 编码常量与 Foundation NSString 解码。修复版实机 4 个中文附件名完整还原（照片 PNG、讲解脚本、视频、实验报告 DOCX），点击中文附件下载后 iOS 系统保存面板也显示正确文件名，随后取消未落盘。目标 GB18030 测试在 iOS Simulator 通过；教室数据源 legacy 可用性改为可注入后 iOS commonTest 全量 223 项全部通过。
- 2026-08-01 macOS 真实会话已完成下载侧验收：教师附件（任务书 20KB DOCX）经 NSSavePanel 落盘 20832 字节、真实 Word 头；课件微积分 d11_24 RAR 经 ticket→下载→NSSavePanel 落盘 5599196 字节、真实 v5 归档。iOS 作业、课件和中英文成绩单的系统保存面板均已用真实会话通过；各面板均在最终保存前取消。用户确认当前没有新布置、可用于上传验收的作业，因此真实上传延期到学校后续布置作业时再做，不制造作业或上传无关文件。详见 `docs/migration/m6-homework-files-plan.md` 与 `docs/migration/m5-courseware-plan.md`。
- M6 网页容器基础设施已完成：共享 `WebPageRequest`/`WebCookie`/`SchoolWebDomainPolicy`（仅允许 mis/cas/aa/bksycenter/dean 五个学校域名，Cookie 域名与页面域名必须匹配，强制 HTTPS，字符串化脱敏）、expect `SchoolWebView` 与三端 actual（iOS WKWebView+NSHTTPCookie 同步+非学校域名分流外部浏览器；Android WebView+CookieManager；macOS 按既定方案走系统浏览器引导卡）。新增 7 项域名校验测试，全量 Desktop 130 项测试零失败，三端构建与 Xcode build 全部成功。真实网页验收当时待登录风控解除（后由 2026-08-01 邮箱实机确认补齐）。
- M6 第一个具体网页页面“校内邮箱”已接入为第九入口：transport 只导出对 MIS module 26 生效的内存 Cookie，模型把 Domain 收窄到精确 `mis.bjtu.edu.cn`；网页策略新增 `mail.bjtu.edu.cn` 导航 host，同时拒绝 `.bjtu.edu.cn` 过宽父域并改用 Ktor URL host 解析。iOS 等全部 Cookie 写入 WKWebsiteDataStore 后才加载；Android 内嵌 WebView；macOS 系统浏览器不接收 App Cookie 并明示可能需要重新登录。2026-08-01 iOS 真实邮箱由用户确认肉眼正常且可用；网页自身仍是学校桌面布局，macOS 仍保留系统浏览器的平台差异。详见 `docs/migration/m6-mailbox-plan.md`。
- M6 macOS 原生菜单已接入：平台侧“前往”十个入口连接共享 `AppSection`，“数据”连接当前页面刷新，快捷键为 `⌘,` 设置和 `⌘R` 刷新。`AppCommandBus` 使用无重放 SharedFlow，未登录命令不排队；订阅数驱动菜单可用性。Computer Use 在最新正式构建展开菜单，确认登录页十个入口均由系统标记为 disabled，快捷键标签正确。新增 2 项测试后全量 Desktop 193 项零失败零错误零跳过，三端构建、Xcode host、macOS arm64 与严格签名检查通过。详见 `docs/migration/m6-macos-menu-plan.md`。
- M6 macOS 窗口生命周期已修正：关闭按钮只隐藏同一个原生窗口，不销毁 Compose 树或会话；JDK `AppReopenedListener` 在 Dock/系统重开时显示并聚焦原窗口；数据库只在 application 真正退出后的 `finally` 中关闭。Computer Use 用未持久化的“记住登录信息”勾选做无敏感标记，证明关窗后进程仍运行、重开后状态仍保留，恢复标记后 `⌘Q` 使进程终止；退出后 SQLite `quick_check=ok`、`user_version=2`。新增 3 项测试后全量 Desktop 196 项零失败零错误零跳过，三端构建、Xcode host、macOS arm64 与严格签名检查通过。详见 `docs/migration/m6-macos-lifecycle.md`。
- 课程表小组件不再属于当前 M6：2026-08-01 已按用户决定移除 iOS WidgetKit 扩展、App Group entitlement、共享快照发布和预览入口。等 Android/iOS/macOS 公版主应用完全稳定后，再依据 1.7.0 周视图基线另立切片设计、实现和验收。

## M7：Apple 设计与可访问性

- macOS 已完成首页和九入口首轮真实验收：成绩/课表/考试同步成功，教室真实数据、登录态原生菜单跳转、`⌘R`、主题 `Dark → System` 持久化、关窗不退出和重开保留页面均通过；作业/课件失败。数据库脱敏计数为成绩 26、课程 43、考试 9、作业 0、数据变动基线 1，`quick_check=ok`。详见 `docs/migration/m7-apple-real-audit.md`。
- 2026-07-31 iOS 跨日重试已按 Computer Use 动作时规则取得用户确认并提交新 CAPTCHA，学校仍返回统一“登录未通过”；等待可能令 CAPTCHA 会话过期，未连续提交第二张。
- M7 首批可访问性修复已闭环：真实 AX 树发现登录页保存凭据控件被拆成无名称按钮和文字，现把登录、作业课程筛选、教室空位筛选、成绩单语言四处开关改为单一有名称/状态、最小 48dp 控件，并为成绩自选框增加课程级标签。最新 macOS AX 为具名复选框；iOS AX 有完整名称并在切换时出现 `selected`，恢复后消失。Desktop 224 项测试与三端/Xcode 构建通过；后续运行态 VoiceOver 专项已按用户决定移出当前范围。
- 智慧教学真实安全边界已确认：v1.7.0 使用 `http://123.121.147.7:88`（教学日历另有 `:1936`）；假设的 HTTPS 域名同路径由 curl 与 CIO 均返回 404，旧端口无凭据 HTTP 探针可达。用户已明确授权 iOS/macOS 登录会话使用精确旧 HTTP；代码以平台/端点/路径白名单、iOS 固定 IP ATS 例外和常驻 UI 警告实现，Android 不放宽。224 项测试和三端构建通过；Computer Use 已填好新会话 CAPTCHA，但尚未获得本次提交确认，真实同步仍未执行。
- iPadOS 可访问性基线已补齐：iOS actual 监听系统内容大小、增强对比度、减弱动态效果和降低透明度通知；12 档 Dynamic Type 映射到 Compose 字号，最大无障碍字号下宽屏降为单栏，恢复默认后运行中即时回到双栏。减弱动态效果把 Material 空间动画改为 `snap` 并只保留 120–180ms 效果反馈；降低透明度让显式半透明层变为不透明。iPad Pro 11-inch (M5) / iPadOS 26.5 正式产物已完成四项系统偏好的 Computer Use 切换、视觉和 AX 现场复核，测试后开关均恢复；Computer Use 无法可靠注入 Simulator 触控拖动，用户随后将进一步最大字号手势专项移出当前范围。
- 2026-08-01 iOS 明文策略边界实机验收（iPhone 17 Pro iOS 26.5 Simulator，真实登录会话）：作业/课件在 VerifiedHttps 下正确拒绝 module 28 → 明文 `thirdLogin` 302 降级，明文请求未发出。发现并修正拒绝文案误报：握手停在未放行 3xx 原统一映射 NETWORK（"请检查网络"），现区分安全拒绝与网络故障、先抛 SECURE_CHANNEL_UNAVAILABLE；作业页实机显示"已拒绝降级到明文连接"、课件页"没有提供可验证的 HTTPS 通道"，不崩溃可返回。新增 stopsHandshakeAtPlainHttpRedirect 测试锁定；Desktop 全量、Android debug、iOS framework、macOS distributable 门禁全绿。iOS/Android 明文不放宽边界成立。
- 2026-08-01 用户随后明确授权 iOS 与 macOS 使用相同的智慧教学旧 HTTP 精确范围，暂不考虑 App Store 上架。端点更名并集中为 `AppleLegacyHttp`/`smartPlatformEndpointFor`：iOS/macOS 使用固定 `:88/ve/` 与 `:1936/kk/rp/`，Android 仍为 VerifiedHttps；iOS `Info.plist` 只为固定 IP `123.121.147.7` 添加 ATS 明文例外，端口/路径仍由共享白名单限制。Apple 紧凑全局顶部及相关页面常驻不可关闭的窃听/篡改风险提示。iPhone 17 Pro iOS 26.5 真实登录后，作业同步 4 项实验报告、课件同步 7 门资源树；微积分 d11_24 RAR 详情与 iOS 系统“文件”保存面板验证通过。Desktop 238 项、iOS Simulator 223 项零失败；Android debug、iOS framework、macOS distributable、Xcode App 全绿。
- 2026-08-01 App Store 加密合规：iOS `Info.plist` 与 macOS（jpackage 打包后经 `FinalizeMacDistributable` 用 PlistBuddy 写入并重签名）均声明 `ITSAppUsesNonExemptEncryption=false`（仅用系统 HTTPS/Keychain，属豁免加密），两端构建验证提取值均为 `false`。
- 2026-08-01 macOS 作业/课件明文链路端到端打通：逐跳诊断定位三层真实缺陷并修复——①MIS module 28 以裸 HTTP 302 指向明文 `thirdLogin`，Ktor 拒绝 HTTPS→HTTP 降级跟随，新增共享 `followSmartHandshakeRedirects` 逐跳白名单校验后手动跟随（明文跳限精确 apiOrigin，HTTPS 跳限 cas/mis 主机，降级不扩散白名单）；②会话经握手最后一跳 `ve/s.shtml` 的 `Set-Cookie: JSESSIONID` 下发，article 只返回文章列表无 `sessionId` 字段，改为优先从 transport Cookie 读 `JSESSIONID` 填 `sessionid` 头、article JSON 解析作回退；③服务器对"没作业/没课件"返回 `STATUS:"2"`（"没有数据"），KMP 严格解析曾当失败致整批中断，现对齐原 Android moshi 默认值容错识别为合法空列表；④课件递归拉取资源树时慢子文件夹请求触发默认超时，transport 显式配 connect 15s / socket/request 30s。真实验收：作业同步出人工智能基础及应用 4 项实验报告（全部已提交含截止时间/提交人数/评分），详情正文完整渲染；课件同步出 7 门课程资源树（微积分4项、概率论8项、毛概10项、两门空数据容错、另两门各1项），教学日历按钮随会话启用。

## M8：发布准备

- M8 Apple 发布元数据首轮闭环：iOS/iPadOS 和 macOS 正式图标、隐私清单均进入最终 `.app`；iOS 为实际使用的 `NSUserDefaults` 声明 CA92.1，并仅为智慧教学固定 IP 添加 ATS 例外，macOS 修正独立 Bundle ID、教育类目、最低 11.0 并以配置缓存兼容任务把清单放入 `Contents/Resources` 后更新 ad-hoc 封印。iPad 主屏 Computer Use 发现 v1 角色过小并完成 v2 放大复测；通用 Simulator Xcode `BUILD SUCCEEDED`，macOS arm64 自包含包严格签名检查通过。v1.7.0 仍只是功能基线，KMP 自身保持 iOS/Android/shared 0.1.0、macOS jpackage 1.0.0。Developer Team、真机、Archive、正式签名、公证和 App Store 隐私问卷仍未闭环，见 `memory.md` 当前痛点与 `docs/migration/m8-apple-release-readiness.md`。
- 2026-08-01 小组件范围调整：删除 `CourseScheduleWidget` target、宿主 WidgetKit 监听、App Group、共享课表 JSON 发布链路、预览入口和专项测试；发布脚本改为反向校验旧 `.appex` 不得残留。移除后 Desktop 233 项与 iOS Simulator 218 项测试零失败；Android debug/release、iOS framework、arm64 Xcode 宿主、macOS 自包含应用和 Apple 元数据脚本通过，最终 iOS `.app` 没有 `PlugIns` 目录；重新安装到 iPhone 17 Pro Simulator 后，Computer Use 确认既有登录页正常显示。公版完成前不要恢复这些代码或相关验收任务。
- 可编辑草稿已写入 `docs/migration/m8-release-notes-draft.md`；正式版本号、日期、支持/隐私网址和已知限制仍须发布者审阅，当前没有执行任何提交、标签、推送或发布操作。

## M10：平台原生导航与动效（2026-08-05）

- 背景：Navigation 3 `NavDisplay` 的 Compose 模拟动画经用户多轮主观验收判定"不够原生"（Android 只有渐变/缩放、前景动后景不动；iOS 也不如系统）。决定把紧凑端二/三级页导航交给平台原生容器，共享 `NavDisplay` 退居宽屏与回退路径。计划与强制语义见 `docs/migration/native-platform-navigation-plan.md`。
- 共享层：新增 `AuthenticatedSession` 集中登录后 profile、各 ScreenModel、偏好、文件网关与退出能力，`LoginRoute` 唯一发布与撤销会话；`AuthenticatedDestinationApp(routeId)` 渲染单个二级目的地；`isNativeDetailRoute` 白名单仅含 EXAMS/COURSEWARE/CLASSROOMS/CLASSROOM_DETAIL/MAILBOX/CALENDAR_DOWNLOAD/REPORT_CARD_DOWNLOAD/SETTINGS。`nativeNavigationEnabled` 时紧凑端二级页不再压共享 NavDisplay（转场 None）；底栏五个一级 tab（首页/课表/成绩/作业/更多）与 MoreGroupSections 除 MORE 外不相交，只清栈即时切换，永不触发原生 push。
- Android：新增 `NativeDetailActivity`（`enableOnBackInvokedCallback=true`，系统 cross-activity 与 predictive-back 动画，不拦截系统返回；`onStart/onStop` 观察会话，会话撤销即 finish）与进程内 `AndroidAuthenticatedSessionRegistry`（不落盘；registry 缺失时 detail 立即 finish 回根，不伪造会话）；`MainActivity` 发布会话、对二级路由 `startActivity`，并预热 WebView 内核。
- iOS：Swift 新增 `NativeNavigationController`（隐藏导航栏）：登录态经 `onAuthenticatedSessionChanged` 传入、登出 `popToRootViewController(animated: false)`；二级入口创建 Kotlin `NativeDestinationViewController` 并系统 push（`restorationIdentifier` 去重防连点），Compose 返回箭头接 `popViewController(animated: true)`，leading-edge 返回由 UIKit `interactivePopGestureRecognizer` 提供。
- 修复 iOS 26 启动/转场闪退：崩溃报告为 Compose iOS `AccessibilityElement.cachedProperties` 的 `EXC_BAD_ACCESS`（`KERN_INVALID_ADDRESS at 0x18`）——辅助功能客户端（含 Computer Use 自动化 AX 查询）在原生 push/pop 移除宿主控制器后继续查询已失效的 Compose 无障碍元素。查证 CMP 1.11.1 klib 无 `accessibilitySyncOptions`/`accessibilityEnabled` 公开 API，K/N UIKit 绑定也不暴露 `accessibilityElementsHidden`，最终在 Swift 侧对所有 Compose 宿主视图设 `view.accessibilityElementsHidden = true`（与"无障碍专项移出当前范围"决策一致）。代价：AX 自动化读不到 App 内容，iOS 界面验证只能靠截图/目视。
- 修复 iOS push 转场状态栏区域截开：SwiftUI 宿主此前只对底边 `ignoresSafeArea`，导航控制器被约束在状态栏下方，push 页面盖不住状态栏。改为四边全屏 `.ignoresSafeArea(.all)`；同步移除 `CompactAppTopBar` 中"iOS 不加 `statusBarsPadding`"的 2026-08-04 特判（该特判建立在旧宿主假设上，教训：宿主 inset 假设不要固化进共享平台特判）；紧凑登录页仅 iOS 补 `statusBarsPadding` 保持原居中布局；宿主底色对齐页面背景防深色首帧闪白。Android/macOS 行为不变。
- macOS：维持 JVM `desktopApp` 侧栏即时切换；SwiftUI 原生宿主未开始，旧桌面包保留。
- 验证：`:androidApp:assembleDebug`、`:shared:desktopTest`、iOS Simulator `xcodebuild` 构建/安装/运行全部通过，无新崩溃报告；用户目视确认 iOS push 转场（含状态栏覆盖修复）OK。工具边界：macOS 录屏隐私限制下 `simctl io screenshot` 与 Computer Use 截图读黑帧（App 实际正常）；Computer Use 坐标无法可靠起始于设备屏幕边缘，边缘手势与转场观感以用户目视/真机录屏为准。
- 同批修正：成绩课程性质映射 `courseTypesByCode` 改为可空，区分"从未成功同步培养方案"与"全部落入其他类别"，避免方案未刷新时误导分类筛选；`GradeRepository`/数据源/Model/测试同步调整。

## 紧凑壳、静默登录与列表 UI（2026-08-04～08-06）

### 紧凑端导航壳与静默自动登录（2026-08-04）

- Apple Design 框架：紧凑端底部 5 tab（首页/课程表/成绩/作业/更多）；顶栏大标题+同步指示；考试/课件/教室/邮箱/设置/校历与成绩单下载收进「更多」；明文 HTTP 风险提示仅在作业/课件等授权页出现。Android 明文策略与 iOS/macOS 对齐走 `LegacyHttp`/`networkSecurityConfig` 仅放行 `123.121.147.7`。
- 静默自动登录：登录成功写入最小档案快照（姓名/学号/身份/学院）到 CacheStore metadata；冷启动有凭据且有档案时跳过登录页，顶栏先「登录中」再「同步中」；`entryLoggingIn` 门控 ScreenModel 网络初始化，避免无会话请求；多次失败主界面引导弹窗回登录页；凭据恢复完成前不渲染，消除登录页闪帧。Android 模拟器冷启动截图验证；iOS 真机用户确认（需先有一次成功登录写档案）。
- 「更多」结构调整：校历下载/成绩单下载独立进根目录；子页顶栏返回箭头；「更多」子页隐藏底栏并以 `navigationBarsPadding()` 占位；设置页大标题仅宽屏显示。成绩单语言改为中/英分段按钮。
- 校历下载页增加「当前最新」文件名（`fetchCalendarFileName` 只解析不下载 PDF）；失败静默 null。
- 邮箱首进：Android 预热 WebView、iOS 常驻 prewarmedWebView，MailboxWorkspace 延迟约 450ms 再初始化，减轻转场卡顿。
- 本地四端分发包曾输出到根 `builtapps/`（gitignore）：1.7.0 原版 APK、KMP Android/iOS/macOS debug 或开发签名包，非正式发布。

### 成绩课程性质映射（2026-08-05）

- 成绩接口表格无课程性质列；性质从培养方案 `/training/training/program/` 列表与全部 `stuview/<id>/` 交叉比对（rowspan/colspan 课组跟踪），产出课程号→必修/限选/任选/体育映射，与成绩同事务落库表 `program_course_type_cache`（SQLDelight `2.sqm` v2→v3）。
- 自选模式五类三态 chips（必修/限选/任选/体育/其他类别）；体育因学校 PDF/方案页/成绩单口径不一致独立类别；课程号贪婪匹配吞字 bug 已修。desktopTest/assembleDebug 通过。开放问题见根目录 `体育课疑惑.md`。计划文 `docs/migration/m9-grade-course-type-plan.md`。

### 紧凑端列表 UI 与刷新策略（2026-08-06，提交 `c1bd8d1`）

- **成绩**：筛选 sheet 排序改为「维度圆角矩形 + 方向胶囊」；`ORIGINAL_REVERSED` 默认（教务原序倒排=从新到旧）；分数从高到低/从低到高；自由选择课程用 Switch；性质胶囊在自选模式下绑 `selectedGradeIds`，文案 `已选/总数`，0 门为全部未选淡色三态。
- **作业**：对齐课表/成绩——同步态顶栏右上；Banner 内筛选+排序图标开 sheet（课程、截止两矩形「显示全部日期」「隐藏已过期」、排序）；改排序不算「已筛选」；状态条与课表 Banner 风格对齐。
- **课表**：Banner 与星期行固定在列表外；下方 `LazyColumn` 用 `weight(1f)` 占满剩余高度，短内容也可过滚。
- **同步门控**：登录成功后才网络自动同步；Workspace 初始化只灌缓存；`entryLoggingIn` 门控 shell；成绩/作业/考试/课表 `initialize` 分缓存与网络两阶段。排序切换 LazyColumn 回顶。进度条钉在顶栏下。
- **去掉下拉刷新**：曾尝试 Material3 PTR、CMP 挂 UIRefreshControl、无 event handling 过滚等，均与系统过滚互抢或误触；根因是 Compose LazyColumn 主手势不在可稳定挂 `UIRefreshControl` 的 UIScrollView 上。产品决定删除全部分端 `AppPullToRefresh`，可刷新页在「已同步」旁圆形刷新按钮；保留平台原生 overscroll bounce。用户明确日后 SwiftUI 重写再做 `.refreshable`。
- 验证：`:shared` desktop / iOS Simulator / Android 编译与 grade 相关单测通过。真机目视刷新按钮与课表过滚仍待用户确认，未写成验收完成。

## 紧凑端 UI 真机验收与作业详情二级页（2026-08-07）

- **作业详情弃用 M3 `ModalBottomSheet`**：CMP iOS 上表面层与正文分层动画错位（文字/背景不同步）、`skipPartiallyExpanded` 全高顶状态栏、关手势又不能下滑；升 material3 1.12.0-alpha03 后真机仍有三处异常（背景滑满全屏、遮住底部两行文字、全屏回半屏时文字跳动）。曾自绘单节点整体平移弹层被用户否掉（坚持用原生组件）。最终仿 `CLASSROOM_DETAIL` 改**原生二级页**：点卡片先 `selectHomework`（从 `showDetails` 拆出的非 suspend 同步写选中）再 push，routeId `HOMEWORK_DETAIL`，Android `NativeDetailActivity` / iOS UIKit push 通用处理、平台侧零改动；上传对话框统一 `AlertDialog`；顶栏固定「作业详情」，正文不再重复标题。宽屏仍是列表+侧栏并排，行为不变。
- **依赖升级**：`composeMultiplatform 1.11.1→1.12.0-beta03`、`composeMaterial3 1.11.0-alpha07→1.12.0-alpha03`（为修 sheet 所升；sheet 弃用后升级保留，惠及筛选等其它 sheet；navigation3 仍 1.1.1，三端编译过）。
- **顶栏同步胶囊**：首页此前没传 `idleStatusText`，空闲时只剩孤 sync 图标；现聚合 home/homework/exam/course 的 failure 与 source 显示「已同步/同步失败/未同步」。空闲态图标由双弧 sync 改 Canvas 对勾（`TopBarSyncedIcon`，沿用自绘不引入图标库约定），各业务页胶囊同步生效。
- **课件**：选课弹窗 `skipPartiallyExpanded` false→true（修卡半高锚点、须点把手才展开、底部一截够不着；与全项目其它 sheet 对齐）；同步后并发预载各课顶层目录（`loadCoursesConcurrently`，Semaphore 限流 2 路、单课失败不拖垮整批、一次合并落库），`ensureInitialized` 加互斥防并发握手踩坏会话；文件大小单位格式化 + `CoursewareSizeFormatTest`。
- **教室**：搜索改 `BasicTextField` 居中；引导 Banner（请选择教学楼/人数仅供参考，登录态只显示一次）。**考试**：Banner 对齐成绩/作业，类型 chips 进 sheet，长类型名完整多行显示。
- **成绩详情解析与信息流防抖**：教务 `data-content` HTML 保留换行（`<br>`/块级结束标签→换行再去标签），旧缓存单行按「平时/期中/期末/实验/最终/总评成绩、备注」等字段名断行；抽出共用工具 `schoolRichTextToPlainMultiline`（+测试）。成绩信息流按业务字段判等，忽略本地 id 与详情 HTML 解析抖动；原/现展示文案相同的「修改」不进信息流、不展示（`GradeSemanticEqualityTest`）。
- **遗留**：课表课程详情弹窗仍是 `skipPartiallyExpanded=false`（全项目唯一一处），若用户反馈卡半高再对齐 true。
- **验证**：`:shared` desktop / iOS Simulator / Android 编译与 desktop 单测通过；**用户 iPhone 真机目视通过**（作业详情二级页跳转/返回、首页与各科「已同步 ✓」胶囊、课件选课弹窗展开）。

## M11：教室占用查询与壳层/教室体验修复（2026-08-07）

新功能，原冻结 Android 1.7.0 **没有**。入口「更多 → 校园 → 教室占用查询」，与第三方「教室人数估计」并存。

### 数据与解析

- 教务 `aa.bjtu.edu.cn/classroom/timeholdresult/room_view/?zc=<周>&jxlh=<楼ID>&page=1&perpage=500`（可选 `zxjxjhh` 学期）。HTML 表：行首教室号+容量，49 格（7 天×7 节）靠 `title`+`background-color` 映射占用类型。
- 色值与线上图例核对：`#e46868` 排课、`#9e6868` 调课、`#394ed6` 考试、`#77bf6d` 实验、`#d8cc56` 其他、`#fff` 空闲；展示层空闲改软绿 `#D8F5E2`/`#0D6B35` 与其它态拉开对比。
- **`jxlh` 必须传数字楼 ID**（传中文楼名线上返回空表头——单楼全空 bug 根因）。35 栋教学楼名单与 ID 取自线上 jxlh 下拉，顺序与线上一致（末几栋含外校区，按序列表不额外分区）。
- 学期下拉来自同页 `zxjxjhh`；当前学期多由脚本 `$("[name=zxjxjhh]").val(...)` 回填而非 `selected`，解析需脚本兜底。占用成功响应顺带解析学期，避免单独预取失败后弹层只剩「当前学期」。
- 周→日期：bksy `SemesterTranPage.aspx?noRemark=1` 的 **hidJson**（ASP.NET 动态渲染，静态表格无用）；标题 `hidTitle_<Id>` 只有 id 无 name。aa `zc` 跳过「休」列，第二学期夏季段从 19 续编。
- 节次时间：`SLOT_TIME_RANGES` 与 aa stuschedule 表头一致（第1节 08:00-09:50 … 第7节 21:00-21:50）。

### 交互与导航

- 紧凑端两级：一级教学楼列表，二级选中楼占用视图；routeId `CLASSROOM_OCCUPANCY` / `CLASSROOM_OCCUPANCY_DETAIL`，仿教室人数估计原生 push。
- 周/学期：`OccupancyWeekPickerSheet`（学期横滑 chips + 周 FlowRow，「本周（第N周）」快捷）；默认周跟课表 `currentWeek`。星期客户端筛选，课表同款「一二三四五六日」七等分。
- `selectBuilding` 只同步写状态再 push；查询由详情/工作区 `LaunchedEffect(selectedBuilding)` 在 Idle 时补发（避免点楼等网络、push 动画被拖）。
- 切周保留旧列表 + 顶栏/细进度；有失败/超时不清空已成功列表。

### 网络与「同步中」卡死

- 共享 `KtorSchoolHttpTransport` 会话锁保护 Cookie jar。bksy 校历与 aa 不同域：若走同一 `execute`，代理下 bksy 挂起会堵所有 aa 请求。新增 **`executePublic`**：独立客户端、不进会话 Mutex、更短超时；校历只走公开通道。
- 弹层选周真因（真机转一分钟、列表仍在、顶栏一直「同步中」）：`rememberCoroutineScope()` 在弹层内 `launch{selectWeek}` 后立刻 `onDismiss`，弹层销毁取消协程，`refreshing` 永不清除。**改详情页 `hostScope` 发起查询**；12s 超时必清进度。Live probe（本机登录）：思源西楼首查约 1.6s、切周约 1.4–2.2s、结束后 `isLoading=false`。
- `initialize` 不再预取学期/校历占锁；校历/学期空结果允许弹层再试。

### 同里程碑壳层与教室人数估计

- 底栏：从每个 `DestinationPage` 挪到 `NavDisplay` 外；一级 tab `yield()` 后再换栈，避免首次点 tab 水波纹被整页销毁掐断。
- 教室人数估计搜索：本地 draft + 约 180ms 防抖；`visibleClassrooms` 写入 state 时预计算，去掉 composition getter 重算。
- Android 恢复 `yaya.csoci.com` 明文（`network_security_config` + `classroomLegacyHttpAvailable=true`），人数估计可用。
- 更多校园分组顺序：教室占用查询 → 教室人数估计 → 邮箱；功能名「教室占用查询」。
- 多页 `ModalBottomSheet` 恢复 `sheetGesturesEnabled=true`（可下滑关闭）。
- iOS Xcode `embedAndSignAppleFrameworkForXcode`：Compose 1.12 `syncComposeResourcesForIos` 需要 `UNLOCALIZED_RESOURCES_FOLDER_PATH`；Build Phase 脚本缺省时从 `CONTENTS_FOLDER_PATH`/`FULL_PRODUCT_NAME`/`PRODUCT_NAME` 推导，去掉仅 `--no-daemon` 导致的慢冷启动。`gradle.properties` 增加 `android.experimental.disableCompileSdkChecks=true` 以过 compose 1.12 AAR compileSdk 37 元数据检查（本机 SDK 36.1）。

### 验证边界

- commonTest：classroomoccupancy 解析/ScreenModel、classroom 搜索缓存用例通过；三端编译路径与 assembleDebug 曾通过；Live probe 本机网络通过。
- 用户 iPhone 真机：占用查询进楼/切周/弹层、人数估计明文、空闲绿色与底栏反馈有多轮目视；代理下 bksy 日期仍可能空（不挡占用）。未做正式签名分发。

## 教室占用页筛选区重组（2026-08-10，worktree，未并 main）

- 背景：占用二级页筛选区信息密度不合理——节次时间 7 个大节默认全展开占 3 行，把高频操作的星期条挤到远离教室卡片；图例 7 项平铺且「其他/未知」语义重叠。用户截图给出方向，两轮确认定稿。
- 改动（仅 `ClassroomOccupancyScreen.kt`，不动 domain/data 层）：
  - 星期条 `OccupancyCompactDaySelector` 从 `ClassroomOccupancyFilters` 拆出，挪到图例下、紧贴教室卡片。
  - `OccupancyLegend` 重写为 `OccupancyLegendRow` 七等分：空闲/排课/调课/考试/实验/其他（合并未知兜底）6 项 + 第七格「时段▾」展开钮，与星期条同为七格视觉对齐；图例格为色块作背景、文字放进色块里（固定 40dp 高，避免 animateContentSize 内 fillMaxSize 撑满全屏）。
  - 节次时间 `SlotTimeRangesLegend` 默认收起，点「时段▾」展开。
  - 展开/收起动画：只用外层 `animateContentSize` 单一驱动高度，时段区仅做 `fadeIn`/`fadeOut`（不占高度），星期条与教室卡片作为同一整体平滑位移；早期嵌套 `AnimatedVisibility` 垂直动画因速率不同步、收起闪断被弃用。
  - `legendEntries()` 移除 `UNKNOWN` 项；`OccupancyKind.UNKNOWN` 兜底渲染保留（格子仍可能染未知色），仅图例不单列。
- 验证：`:shared:compileKotlinDesktop`、`desktopTest`、`:androidApp:assembleDebug`、`:shared:compileKotlinIosArm64` 与 `:shared:linkDebugFrameworkIosArm64`、xcodebuild 真机包均通过；用户 iPhone 15 Pro Max 真机多轮目视（图例样式、展开/收起动画速率与平滑度）确认通过。iOS 构建需 `DEVELOPER_DIR=/Applications/Xcode-beta.app/Contents/Developer`（本机仅 Xcode-beta 27.0，shell 默认指向 Command Line Tools 会导致 xcrun 失败）。
- 边界：另一 AI 正在 main 做 M12，本次仅 worktree 提交（最终 amend 为单提交 `710fafb`），后续由用户合并；goal.md 未改。

## M12 前置：M5.5/M5.6 收口与第一阶段发布（2026-08-09）

- M5.5 登录页 UI 优化 + 验证码自动识别、M5.6 用户手动确认全部 UI 与真实数据验证由用户确认完成；第一阶段（M0–M11 + M5.5 + M5.6）全部收口。
- KMP 三端发布 pre-release `1.7.1-KMP`，git tag `v1.7.1-KMP` 指向 `8498f32`；自该版本起取代 `v1.7.0` 成为新功能与回归验收的对照基线。
- 当前最优先转为 M12 课程表体验整合（a 日期跳转 / b 一周视图 / c 课程表与考试导出）、M13 物理在线接入；规划文档 `docs/migration/m12-course-schedule-plan.md`、`m13-phyvlab-integration-plan.md`。

## M12：课程表日期、一周表格与系统日历（2026-08-10～11，已完成）

- **日期与缓存**：课程表复用 M11 `hidJson` 校历，把 `OccupancyWeekDate` 从月日文字扩展为完整 `LocalDate`；日期选择原子更新周/星期，非教学周进入空态。Computer Use 在 iPhone 17 Pro 实测 2026-08-12 → 第 24 周周三。视觉验收还发现缓存第 23 周先到会错误关闭 `followCurrentWeek`，导致网络第 24 周不再跟随；现只有用户手选周/日期才冻结，缓存/网络自动结果保持跟随，并把支持范围从 26 周扩到 30 周以覆盖夏季续编。
- **课程浏览连续改进**：首版纵向七日卡片被用户否决，最终紧凑端改为带左侧图标的“概览表格 / 列表”，概览在左并作为默认；列表用七页横滑在当前周内切日，概览为一屏 7 天 × 7 节表格。用户进一步去掉表格上方重复周数，标题栏最终为左侧放大的五个性质色胶囊“必修/限选/任选/体育/未知”与右侧“滑动切换周数”。大日期 banner 删除，顶部日期改为“6月15日”中文月日。iPhone 与 Android 均完成真实视觉和手势复核。
- **课程性质与全部页**：色块不再按名称/哈希随机分配，而是复用成绩培养方案的课程号→必修/限选/任选/体育映射，课程号可剥离 `[04]` 等教学班后缀；真实缓存 `C108002B` 为必修，微积分色块已恢复红色，未知才灰色。“全部教学周”成为分页最左侧第 0 页，紧邻第 1 周，不再显示或滑动回当前周；同一格的单双周/交替课程按时间范围排序并排为半格。iPhone 17 Pro 已实测全部→第 1 周→全部双向滑动和半格详情。
- **课程日历**：课程表顶栏右上角在同步胶囊旁显示“加入日历”。当前课表类型按真实教学周逐条展开，北京时区，默认独立日历名严格为“本学期课表”/“选课课表”。iOS/macOS EventKit 创建或复用同名日历，notes 首行 `[BJTU-ID:...]` 用于更新；地点/教师/标题不进入稳定 ID，服务端顺序与展示字段变化不会产生新 UID。Apple 端保留 `.ics`，Android 走文件分享/保存。
- **考试边界**：用户明确考试服务端增删改可能滞后，禁止批量或合并导入。实现只在单场考试详情显示“加入日历”，每次生成 `listOf(exam)`，系统日历名“考试安排”，`.ics` 也只含当前一场；缺日期/开始时间时禁用，不猜全天事件。
- **macOS 真机 Calendar 验证**：打包 App 首次请求日历权限后创建 iCloud 日历“本学期课表”，新增 266 项；Calendar.app 侧栏与 2026-07-26 实际课程事件均可见。第二次加入结果新增 0、更新 266，去重/更新成立。未出现钥匙串密码框；按用户约定若出现则取消。
- **iOS EventKit 验证**：iPhone 17 Pro / iOS 26.5 Simulator 在用户手动登录后通过系统“完全访问日历”权限弹窗，真实创建“选课课表”并新增 226 项；相同范围第二次加入显示新增 0、更新 226，证明稳定标记幂等更新成立。
- **Android 真实导出验证**：Pixel 10 Pro XL 通过系统 DocumentsUI 保存“本学期课表.ics”，文件含 266 个 `VEVENT`、`Asia/Shanghai` 时区与正确结束标记。真实考试详情只出现单场“加入日历”，保存的“考试安排”文件恰好含 1 个 `VEVENT`，时间为 2026-07-01 09:00–11:00；未出现批量考试入口。
- **Xcode Beta**：`xcode-select -p` 仍是 `/Library/Developer/CommandLineTools`，没有改全局；`desktopApp` Core ML/Swift helper 的 `xcrun` 子进程在未显式设置时优先 `/Applications/Xcode-beta.app/Contents/Developer`。Xcode Beta iPhone 17 Pro/iOS 26.5 host build 成功。
- **门禁**：`AcademicCalendarExportTest` 覆盖真实周展开、中文/数字考试时间、非法日期不猜、稳定 ID 顺序/教室/教师变化；`CourseScheduleScreenModelTest` 覆盖缓存→网络当前周、手选冻结、日期与第 27 周续编。`:shared:desktopTest`、`:androidApp:assembleDebug`、Xcode Simulator host、`:desktopApp:packageDistributionForCurrentOS` 均成功；macOS app 内含 Calendar helper、日历用途说明且 `codesign --verify --deep --strict` 通过。
- **完成边界**：M12 已完成并保持未提交状态；未执行提交、标签、推送或发布。未来学校出现新的课程/考试时间文本时，仍需按“无法解析则禁用/跳过，不猜日期”的现有边界补回归样本。

## 决策记录

- 2026-07-29：采用 Kotlin Multiplatform + Compose Multiplatform。
- 2026-07-29：Android、iOS、macOS 都在目标范围内。
- 2026-07-29：从当时的 `main@9d8da18` 创建迁移分支 `ZJG`，该提交保留为分支创建点。
- 2026-07-29：正式 Release `v1.7.0@419313d` 发布；发布与功能对齐基线由 `9d8da18` 调整为 `419313d`，当前冻结 Android 根工程不因此自动合并或改写。
- 2026-07-29：冻结现有 Android 工程；KMP 在独立 `multiplatform/` 工程中并行实现，不修改 `app/` 和现有根构建配置。
- 2026-07-29：Apple 端允许共享 Compose UI，但必须做平台自适应，不能只放大 Android 页面。
- 2026-07-29：Apple 验证码先支持手动输入；自动识别作为非阻塞增强，必须通过端到端精度验证后再启用。
- 2026-07-30：普通缓存采用 SQLDelight 2.3.2，业务缓存按账号隔离，全局普通设置独立保留；数据库损坏只允许删除并重建一次，敏感凭据和可复用会话不得进入 SQLite。
- 2026-08-01：iOS/macOS 智慧教学旧 HTTP 精确放行（`:88/ve/` 与 `:1936/kk/rp/`），iOS ATS 只覆盖固定 IP，Android 继续拒绝；暂不考虑 App Store 上架。
- 2026-08-01：iOS/macOS 小组件（WidgetKit/App Group/共享快照）移出当前公版范围，公版主应用完成后再开发。
- 2026-08-01：进一步无障碍专项（VoiceOver、最大字号手势等）暂时移出当前范围，不作为完成门禁。
- 2026-08-01：真实作业上传延期到学校后续布置作业时再做；不制造作业或上传无关文件。
- 2026-08-05：紧凑端二/三级页导航交给平台原生容器（Android 系统 Activity、iOS UIKit `UINavigationController`），Compose `NavDisplay` 只保留宽屏/回退路径与一级 tab 容器；底栏一级 tab 永不触发原生 push。
- 2026-08-06：去掉 Compose 下拉刷新（与系统过滚互抢）；紧凑可刷新页改用顶栏圆形刷新按钮 + 平台原生 overscroll；原生 SwiftUI `.refreshable` 留到日后 SwiftUI 重写再做。
- 2026-08-09：第一阶段（M0–M11 + M5.5 + M5.6）全部收口，KMP 三端发布 pre-release `1.7.1-KMP`（git tag `v1.7.1-KMP`，`8498f32`）；自该版本起取代 `v1.7.0` 成为新功能对照基线，后续新功能走 M12+ 独立里程碑。M12 定为课程表体验整合（a 日期跳转 / b 一周视图 / c 课程表与考试导出），M13 为物理在线接入。

## M12 后续：选课校历、重复日程与桌面切周修复（2026-08-11）

- **旧学期导入根因与修复**：`CourseScheduleScreenModel` 原先只有一份共享 `academicWeeks`，切换到选课课表仍复用当前第二学期/暑假校历，导致下一学期课程写到旧日期。现按课表类型保存校历映射：本学期使用当前学期；选课课表使用语义上的下一学期（第二学期→下一学年第一学期）。下一学期校历缺失时禁用导出，不回退到旧学期。真实 macOS 导出弹层核对为 `2026-2027-1`，第 1 周从 `2026-09-07` 开始。
- **可批量修改后续课程**：课程不再展开成几百条独立事件，而是按课程号、星期和节次合并为 weekly recurrence；停课、单双周与不连续周通过例外 occurrence 保留，重复缓存行先合并。`.ics` 输出 `RRULE`/`EXDATE`；iOS/macOS EventKit 使用 weekly `EKRecurrenceRule`，更新已有系列时使用 future-events span，旧受管独立事件会按稳定标记迁移，用户自行创建的日程不删除。考试保持单条导入，不进入重复系列。
- **真实 EventKit 证据**：macOS 已登录开发包对“选课课表”首次导入显示新增 21 个系列、更新 0；第二次显示新增 0、更新 21。Calendar.app 侧栏出现“选课课表”。日历 App 被用户同时操作时 Computer Use 停止抢焦点，因此没有用自动化修改真实课程来弹出范围选择；重复规则与 future-events 更新由 EventKit 实现、ICS 断言和专项测试覆盖。
- **桌面课程表**：宽屏七日网格接入与成绩页相同的课程号→性质配色，未知才灰色；表格标题栏左侧显示必修/限选/任选/体育/未知图例，右上角新增上一周/下一周圆形按钮。Computer Use 实测第 24 周→第 23 周（8月3日）→第 24 周（8月10日），banner 与七列日期同步。
- **触摸板横滑**：桌面 `actual` 监听水平滚轮事件，累计 36px 才翻页；纵向分量占优不触发，同一段惯性在 180ms 安静间隔前只翻一周。Android/iOS `actual` 返回原 Modifier，避免桌面 API 污染移动端。Computer Use 对非原生滚动容器的水平 scroll 没有合成真实触摸板事件，因此自动化只覆盖按钮与状态机；真实触摸板手感保留用户复核边界。
- **桌面翻页动画**：按钮与触摸板横滑共用 `selectedWeek` 驱动的方向性 `AnimatedContent`；下一周从右向左、上一周反向，使用无回弹 spring 且可被连续操作打断。图例和切换按钮固定，旧周课程数据随旧表格滑出，避免动画期间新旧周日期与色块错配。重打包后 Computer Use 实测第 2 周→第 1 周，日期和课程内容同步切换；自动截图只覆盖动画完成态。
- **门禁**：`:shared:desktopTest`、`:shared:compileKotlinIosSimulatorArm64`、`:androidApp:assembleDebug`、`:desktopApp:createDistributable` 同次成功；macOS EventKit Swift helper 编译通过。新增测试覆盖下一学期选择、缺失禁用、重复行合并、RRULE/EXDATE、横滑方向/阈值/惯性锁。仍未提交、打标签、推送或发布。
- **系统 Xcode 选择更新**：2026-08-11 用户明确要求并在 macOS 管理员授权弹窗中手动确认，将全局 `xcode-select` 从 `/Library/Developer/CommandLineTools` 切换到 `/Applications/Xcode-beta.app/Contents/Developer`。切换后复核 `xcode-select -p` 为 Beta 路径，`xcrun xcodebuild -version` 为 Xcode 27.0（Build `27A5228h`），`xcrun --find simctl` 为 Beta 内的 `usr/bin/simctl`。

## M12 收口：紧凑文案、地点层级与 macOS 原生触摸板（2026-08-11）

- **日期语义分离**：概览表格不再保留“某一天”的选择概念，右侧统一显示“前往日期”，选择日期只前往所在教学周；列表模式仍定位到具体日期，标题在“第 x 周”后显示所选月日，小字显示当前周与今天日期。教学周弹层删除“全部位于第 1 周左侧”等实现说明。
- **日历确认文案**：课程页入口改为“添加到日历”；课程弹层标题按类型显示“导出本学期课表到日历”或“导出选课课表到日历”，删除重复规则说明，成功消息明确日历名与新增/更新数量。考试仍为单场入口，确认弹层直接展示考试名称、时间、地点，成功消息明确写入“考试安排”的数量。
- **地点层级**：服务端 `Course.coursePlace` 继续保存原值；UI、首页变化与课程日历导出在边界处按中英文逗号分段、整体倒序并用 `-` 连接。规则不依赖首段是否为“xx校区”，专项测试同时覆盖“海淀西校区，思源楼，SY101”和“研究生唐山研究院，教学楼，A101”。
- **触摸板原生化**：先后验证 Compose 距离累计方案会产生单次长滑跨多周、惯性尾流及 2～5 秒假冷却，最终改为打包 AppKit helper 读取 `NSEvent.phase`/`momentumPhase`。一次手指手势达到横向阈值后最多回调一页，抬手惯性完全忽略；下一次 `Began` 立即解锁，不再推测冷却时长。Compose 状态机仅作为 helper 缺失时回退；按钮与手势继续共用方向性、无回弹、可中断的 `AnimatedContent`。
- **本轮门禁**：`:shared:desktopTest` 与 `:desktopApp:createDistributable` 成功，打包 dylib 导出原生分页接口；`:androidApp:assembleDebug` 与 `:shared:compileKotlinIosSimulatorArm64` 同次成功。Mac 开发包已重启供用户实体触摸板复核；未提交、打标签、推送或发布。
- **方向校正**：首个 AppKit 包实机暴露 `scrollingDeltaX` 表示内容滚动方向、与页面导航方向相反；已只反转原生回调映射，保持 Compose 回退和移动端不变。旧进程明确退出后重新启动修正版，并增加桌面测试锁定“正 delta → 上一周、负 delta → 下一周”。

## M12 最终验收（2026-08-11）

- **跨学期前往日期**：日期选择不再局限于当前课表校历。模型优先匹配当前课表，再匹配另一课表；命中另一学期时原子更新课表类型、`calendarSemesterLabel`、`academicWeeks`、周次和日期。本学期选择 9 月日期会自动进入选课课表，选课课表选择当前学期日期可切回；两套校历都不包含的日期继续显示非教学周空态。专项测试覆盖双向往返，用户在 macOS 真实会话确认可用。
- **用户最终确认**：AppKit 原生触摸板在修正内容滚动方向后，双指向左进入下一周、向右返回上一周；长滑最多翻一周，连续手势不再出现 2～5 秒冷却。跨学期“前往日期”随后由用户确认通过，M12 获准最终验收并提交。

## M12 发布：1.7.2-KMP 三端 pre-release（2026-08-11）

- **范围**：在 M12（303fb08 + 补充 8482a63）基础上，并入 worktree 两项体验改动，发布 pre-release `1.7.2-KMP`，git tag `v1.7.2-KMP` 指向 `fff061f`（main 已推送 `mine`）。自该版本起 `1.7.2-KMP` 取代 `1.7.1-KMP` 成为对照基线。
- **worktree → main 合并**：worktree `claude/frosty-williams-5d71d3` 三提交经 merge `8d22931` 并入——教室占用页筛选区/图例重组（`0f234b3`）、设置页更新检测（`cebcdb1`）、版本号统一 1.7.2-KMP（`38b1ca8`）。合并仅 `memory.md` 一处内容冲突（两条 worktree 事项状态更新），代码文件全部自动合并无冲突。
- **应用内更新检测**（新增 `shared/update/AppUpdateChecker`，kotlinx.serialization）：指向本仓库 `JasonZhang1225/BJTUselfService-KMP-Refreshed`；用 `/releases` 列表而非 `/latest`（GitHub `/latest` 不返回 pre-release，而 1.7.x-KMP 正是 pre-release），取第一条非 draft；版本比较改数字段逐段比较（原版字符串比较会误判 1.7.10<1.7.9）。设置页「版本与项目」卡手动「检查更新」+ 进主界面后静默自动检测一次（`silentOnMiss`，仅新版本弹「前往下载」跳 `release.htmlUrl`，失败/已最新静默）；结果弹窗提升到 `AuthenticatedAppShell` 壳层，任意页面可见。
- **版本号统一**：`AppUpdateChecker.CURRENT_VERSION`、androidApp `versionName=1.7.2-KMP`/`versionCode 9→10`、iosApp `CFBundleShortVersionString=1.7.2-KMP`/`CFBundleVersion 9→10`、desktopApp `packageVersion=1.7.2`。
- **构建修复**：`desktopApp:packageDmg` 的 `checkRuntime` 报「'jpackage' is missing」——Android Studio JBR 21 不含 jpackage。在 `compose.desktop.application` 加 `javaHome` 指向系统完整 JDK（默认 temurin-25，可用 `DESKTOP_PACKAGE_JAVA_HOME` 覆盖），与守护进程 JDK 解耦；Kotlin 编译仍在 JBR 下跑（避免 KGP 在 JDK 25 下 `JavaVersion.parse("25.0.1")` 崩溃），只有运行时检测/jpackage 用完整 JDK。提交 `fff061f`。
- **验证**：合并后 main 上 `:shared:desktopTest` 373 测试 0 失败（含 CourseSchedule 28、Settings 9）；`:androidApp:assembleDebug`、`shared:linkDebugFrameworkIosArm64`、`desktopApp:packageDmg` 全部 `--rerun-tasks` 真跑通过（配置缓存对 M12 补充改动误判 UP-TO-DATE，Android/iOS 强制重编后确认）。iOS 真机包（iPhone 15 Pro Max，Apple Development 签名）由用户在 Xcode 命令行 `BUILD SUCCEEDED` 后实机安装验证。
- **产物**（本地上传 GitHub Release，Pre-release）：`BJTUSelfService-KMP-1.7.2-KMP-debug.apk`（350M）、`BJTUSelfService-KMP-1.7.2-KMP-iOS-unsigned.ipa`（45M，未签名需侧载自签）、`BJTUselfServiceKMP-1.7.2-KMP.dmg`（114M，中文名「交大自由行 KMP」）。
- **release notes**：由用户在 `Desktop/172.md` 微调定稿，正文含 M12 课程表升级 / 应用内更新检测 / 教室占用页 UI 三块；发布时去掉末尾给 AI 的草稿注释段。
- **同会话操作**：应用户要求用 gh 关闭 fork 上 PR #1（Windows desktop support / codex 分支）并删除远端分支 `codex/-1.7.1-kmp-windows`；M12 两个补充提交（`fca7010` 选课学期当前周、`50739ec` 今天按钮）应用户要求 squash 为单个 `8482a63`。

## 热修发布：1.7.2-KMP-A 三端 pre-release（2026-08-15）

- **范围**：在 `1.7.2-KMP` 上修课表培养方案冷启动、成绩变动弹窗、排序文案和限选配色。git tag `v1.7.2-KMP-A` 指向 `b85747f`（main 已推送 `mine`）。
- **提交**：`d12d54c` fix 四项体验；`b85747f` chore 版本标识 1.7.2-KMP-A。
- **版本**：`AppUpdateChecker.CURRENT_VERSION` / Android `versionName` / iOS `CFBundleShortVersionString` = `1.7.2-KMP-A`；`versionCode` / `CFBundleVersion` 10→11。desktop `packageVersion` 仍为 `1.7.2`（jpackage 只允许三段数字），`packageBuildVersion` = 11。未用 `1.7.2-A`：现有比较器后缀字典序下 `A` < `KMP`，会被当成更旧。
- **验证**：`:shared:desktopTest --tests '*AppUpdateChecker*' --tests '*SettingsScreenModel*'` 通过；Android `assembleDebug`、`desktopApp:packageDmg`、iOS `xcodebuild` Release `generic/platform=iOS` `CODE_SIGNING_ALLOWED=NO` 均成功。平板已确认成绩变动弹窗、新装分类色块与限选配色。
- **产物**（本地上传 GitHub Release，Pre-release）：`BJTUSelfService-KMP-1.7.2-KMP-A-debug.apk`（350M）、`BJTUSelfService-KMP-1.7.2-KMP-A-iOS-unsigned.ipa`（38M）、`BJTUselfServiceKMP-1.7.2-KMP-A.dmg`（114M）。
- **发布页**：https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/releases/tag/v1.7.2-KMP-A

## M14：Windows 桌面端移植（2026-08-16，windows-dev 分支）

- **目标与基线**：KMP Windows 桌面应用，UI 复用 commonMain 共享 Compose，功能对齐 `1.7.2-KMP-A` 之后 1 个提交（`93b3d0a`）；验证码自动识别复用原版 Android torch 模型。规划：`docs/migration/windows-port-plan.md`。
- **模块架构**：KMP 不允许同一模块声明多个 jvm target（`jvm() Kotlin Target Already Declared`），故 `shared` 不加 windows target；新增独立 `multiplatform/windowsApp`（`jvm("windows")` target）`implementation(project(":shared"))` 复用 shared desktop 产物（全部 commonMain 业务/UI + desktopMain 平台实现）。唯一 shared 改动：`Platform.desktop.kt` 按 `os.name` 返回 Windows/macOS displayName；`PlatformFamily` 枚举不修改，Windows 复用 `MacOS` 桌面 UI 分支。
- **平台实现**（windowsApp windowsMain）：
  - DPAPI 凭据保险库（JNA 绑 `Crypt32.CryptProtectData/CryptUnprotectData`，DATA_BLOB 16 字节结构，`WString` 描述参数；密文 base64 存 `java.util.prefs`）。实现中修复两处：结构字段顺序（先 cbData 后 pbData）与 `Memory(2*POINTER_SIZE)` 分配（初版 12 字节越界 `IndexOutOfBoundsException`）。
  - 缓存 `%LOCALAPPDATA%/BJTUselfServiceKMP/bjtuselfservice_cache.db`（SQLDelight JDBC，同套 `openCacheStoreWithRecovery`）。
  - `WindowsHomeworkFileGateway`：AWT FileDialog + 临时文件原子写（`ATOMIC_MOVE` 回退），实现作业上传/附件保存/课件目录导出。
  - 网页引导卡片 + 系统默认浏览器；Ktor CIO；GB18030 解码。
- **验证码（DJL 复用原版 torch 模型）**：`WindowsTorchCaptchaRecognizer` 用 `ai.djl.pytorch:pytorch-engine:0.33.0` + `pytorch-native-cpu:2.5.1:win-x86_64`（libtorch 2.5.1）加载 `multiplatform/androidApp/src/main/assets/BJTUCaptcha.pt`（23.6MB，23,599,429 字节）。预处理与 Android 完全一致：ImageIO → 130×42 双线性缩放 → RGB → CHW → `[0,1]`；输出 `8×1×15` logits 走共享 `decodeCaptchaLogits`（15 类字符表/8 时间步/CTC 折叠/0.55 置信度）。模型复制到 `windowsApp/src/windowsMain/resources/`，运行时解出到 `%TEMP%/bjtu-kmp-captcha/`。实现中修复：DJL 输出 NDArray 依附于 predictor 的 manager，须在 `manager.use{}` 内先 `toFloatArray()` 再关闭（否则 `Native resource has been released already`）。
- **logits 对齐验证**（验证码策略第 4/5/6 层）：Python torch 2.13.0+cpu（venv `bjtu-captcha-venv`）加载同一 `.pt` 作参考，与 Windows DJL 输出逐值比较：
  - 单图（seed 20260816）：max abs diff 0.000006、mean 0.00000139、argmax 逐时间步一致。
  - 三图（seeds 20260816/20260817/20260818）：max diff 0.000007/0.000012/0.000005，argmax 全部一致。
  - 诊断参数：`--verify-captcha-model=<图>`（表达式/答案）、`--dump-captcha-logits=<图>`（原始 120 个 logits）。
- **测试**：`windowsApp:windowsTest` 4 个测试通过（DPAPI 往返/清除/篡改防护/Preferences）；`shared:desktopTest` 385 个测试中 384 通过，唯一失败 `MacOsKeychainCredentialVaultTest.syntheticCredentialRoundTripUsesSystemKeychain` 为平台边界（Windows 无 `/System/Library/Frameworks/Security.framework`，`UnsatisfiedLinkError`，macOS 上不受影响）。关键业务屏模型测试（课程表 28、成绩、设置）全部通过。
- **打包与运行**：`createDistributable` app-image `BJTUselfServiceKMP.exe`（552KB launcher + runtime，免安装直接运行）；`packageExe` jpackage 安装器 `BJTUselfServiceKMP-1.7.2.exe`（113,475,584 字节，需完整 JDK——JBR 无 jlink/jpackage，本机用 Microsoft JDK 21.0.8 `C:/Users/zjg/jdk21/jdk-21.0.8+9`，`WINDOWS_PACKAGE_JAVA_HOME` 可覆盖）。打包后 EXE 启动窗口「交大自由行 KMP」，截图验证深色主题配色精确匹配共享 token（`0xFF101216` background / `0xFF17191D` surface）。
- **版本**：windowsApp `packageVersion=1.7.2`（jpackage 三段数字限制），窗口标题/应用名「交大自由行 KMP」，vendor `BJTUselfService Contributors`。
- **边界与待办**：24 张真实冒烟集样本不在本机（logits 已与 Python torch 逐值对齐证明同模型同语义，真实正确率评测待样本）；真实登录会话逐页复测待账号条件；Android/iOS 编译验证在 Mac/装有 SDK 环境补做（本机无 Android SDK）。未提交、未打标签、未推送。
- **图标与深色标题栏（2026-08-16 补充）**：
  - 图标：从 `branding/AppIconMaster-v2.png`（白色底主 logo）生成 Windows 图标——`BJTUselfServiceKMP.ico`（16/24/32/48/64/128/256 多尺寸圆角 RGBA）嵌入 EXE（`windows { iconFile }`），`app-icon.png`（64px 圆角 30% RGBA）作窗口标题栏图标（Compose `Window(icon)` + AWT `iconImages` 16/32/48 多尺寸让系统按 DPI 选最佳，避免缩放模糊）。圆角角落透明（alpha=0 露出标题栏/桌面），主体不透明白底。其他平台图标（branding xcassets、androidApp mipmap、desktopApp icns）零改动。
  - 深色标题栏：Windows 用 JNA 调 DWM `DwmSetWindowAttribute(DWMWA_USE_IMMERSIVE_DARK_MODE=20)`（`applyWindowsDarkTitleBar`，Compose `window.windowHandle`），标题栏跟随系统深色，不再白底；macOS desktopApp 加 `-Dapple.awt.application.appearance=system`（标题栏跟随系统外观，JDK 17+ 属性）。
  - 修复：窗口图标渲染尺寸从 32px 逻辑降到标准 16px 逻辑（250% DPI 下 40px 物理），logo 清晰度从 10px 提升到 14px 高。
- **Review 修复（2026-08-16）**：`WindowsTorchCaptchaRecognizer` 每次识别 `manager.use{}` 会关闭 base manager 导致第二次起全部失败——改为每次推理用 `holder.manager.newSubManager()`（predictor 输出依附于输入 NDArray 的 manager，关闭子 manager 不影响 holder）；模型懒加载加 `synchronized(modelLock)` 防并发重复加载；`DataBlob.free()` 同时释放结构与数据两段原生内存（原只清结构体）。新增 `WindowsTorchCaptchaRecognizerTest`（同进程连续 4 次 + 并发 4 路推理全过）。调试用 `System.err` 诊断输出已删除，保留 `--verify-captcha-model`/`--dump-captcha-logits` 诊断参数（与 macOS verify 参数同级）。

## 发布：1.7.3-KMP 四端 pre-release（2026-08-16）

- **范围**：M14 Windows 桌面端并入 main 后发布 `1.7.3-KMP`。git tag `v1.7.3-KMP` 指向 `84bf479`（`docs: 记录 Windows 移植 PR #2 合并与验收状态`）。用户在 Windows 创建 pre-release 并上传安装器；本机补打并上传其余三端。
- **版本**：`AppUpdateChecker.CURRENT_VERSION` / Android `versionName` / iOS `CFBundleShortVersionString` = `1.7.3-KMP`；`versionCode` / `CFBundleVersion` / desktop `packageBuildVersion` = 12。desktop/windows `packageVersion` = `1.7.3`（jpackage 只允许三段数字）。
- **本机构建**（JBR 21 编译，jpackage 走 Temurin 25；Xcode-beta 27.0 / `DEVELOPER_DIR=/Applications/Xcode-beta.app/Contents/Developer`）：
  - `./gradlew :androidApp:assembleDebug :desktopApp:packageDmg`：`BUILD SUCCESSFUL in 2m 16s`。APK `versionName=1.7.3-KMP` `versionCode=12`；macOS `.app` 显示名「交大自由行 KMP」、`CFBundleShortVersionString=1.7.3` / `CFBundleVersion=12`，`codesign --verify --deep --strict` 通过。
  - `xcodebuild` Release `generic/platform=iOS` `CODE_SIGNING_ALLOWED=NO`：`** BUILD SUCCEEDED **`（~12m）。IPA 来自 `交大自由行 KMP.app`，`CFBundleShortVersionString=1.7.3-KMP` / `CFBundleVersion=12`，无 `PlugIns`。
- **产物**（上传到既有 GitHub Release，Pre-release）：
  - `BJTUSelfService-KMP-1.7.3-KMP-debug.apk`（350M，367,313,770）
  - `BJTUSelfService-KMP-1.7.3-KMP-iOS-unsigned.ipa`（39M，40,918,470，未签名需侧载自签）
  - `BJTUselfServiceKMP-1.7.3-KMP.dmg`（114M，119,478,737）
  - `BJTUselfServiceKMP-1.7.3-KMP.exe`（108M，113,579,520，远端 Windows 上传）
- **发布页**：https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/releases/tag/v1.7.3-KMP
- **未做**：本机未实机安装复测 1.7.3 三端；未提交文档更新；未改 Release 正文。
- **macOS 显示名与 DMG 图标（同日补打）**：用户反馈 DMG 里应用名仍是 `BJTUselfServiceKMP`、桌面卷图标是 Java Duke。成品检查确认 Info.plist 已有中文 `CFBundleName`/`CFBundleDisplayName`，但 `.app` 文件名和卷名仍走 jpackage `packageName`，`.VolumeIcon.icns` 是 370KB Duke 而不是 69KB 吉祥物。不是 Applications 缓存。新增 `FinalizeMacDmg`：把包内应用改名为「交大自由行 KMP.app」、卷名改成「交大自由行 KMP」、卷图标换成 `BJTUselfServiceKMP-v2.icns`，并给 `.dmg` 文件写 Finder 图标。`packageDmg` 后自动跑。覆盖上传 `BJTUselfServiceKMP-1.7.3-KMP.dmg`。安装前请删掉旧的英文名副本，避免 Launch Services 继续显示旧名。

## Windows 安装器系统级路径、前台 UAC 与卸载清凭据（2026-08-16）

- **被撤回的方向**：曾把安装器改成 `perUserInstall` 以免 UAC。用户明确要求标准安装位置（`Program Files`），UAC 必须前台弹出；问题是后台闪烁，不是 UAC 本身。
- **现行做法**：`perUserInstall = false`，产出 EXE 与 MSI；推荐双击 MSI，由 msiexec 在启动时前台提权。不要改 jpackage Burn EXE 的嵌入清单（会毁掉安装包数据）。
- **卸载清数据**：账号密码在 `HKCU\Software\JavaSoft\Prefs\team\bjtuss\bjtuselfservice`，缓存在 `%LOCALAPPDATA%\BJTUselfServiceKMP`，都不在 `Program Files`。首次卸载 CustomAction 用 immediate `WixQuietExec`，实机日志 `0x80070057 Failed to get command line data`，动作被忽略。已改为 deferred + CustomActionData（`SetProperty` 与 CA 同名），命令在卸之前展开 `[LocalAppDataFolder]`。
- **作业/首页**：登录后作业自动同步最多 3 次；首页仅邮件/校园卡失败写「同步失败」，作业等切片失败写「部分同步失败」。
- **验证**：`:shared:desktopTest` 中 `HomeworkScreenModelTest`、`HomeIdleStatusTest` 通过；`:windowsApp:packageMsi` 成功；MSI 表含 `CleanupUserData` type 1089（deferred）。用户已实测旧 MSI 卸载后凭据仍在。

## 热修发布：1.7.3-KMP-A（2026-08-16）

- **版本号**：不用 `1.7.3-A-KMP`。比较器按后缀字典序，`A-KMP` < `KMP`，会被当成比 `1.7.3-KMP` 更旧；与 `1.7.2-KMP-A` 同一规则，采用 `1.7.3-KMP-A`。
- **范围**：撤回 `perUserInstall`；系统级 `Program Files`；推荐 MSI 前台 UAC；卸载 deferred 清 AppData 缓存与 Java Preferences；作业自动同步最多 3 次；首页切片失败改为「部分同步失败」。含 `1eb9939` 中文显示名。
- **版本字段**：`CURRENT_VERSION` / Android `versionName` / iOS `CFBundleShortVersionString` = `1.7.3-KMP-A`；`versionCode` / `CFBundleVersion` / `packageBuildVersion` = 13。jpackage `packageVersion` 仍为 `1.7.3`。
- **构建边界**：本机 Windows 只打 Windows MSI/EXE。Android / iOS / macOS 需 Mac 环境，本发布不上传旧三端包冒充新构建。
- **提交与 tag**：`6c69c85` chore 版本标识；tag `v1.7.3-KMP-A`。未能 squash 已推送的 `32955ad`（perUserInstall），该提交仍留在历史上，功能已被 `e7dda78` 撤回。
- **产物**（Pre-release）：`BJTUselfServiceKMP-1.7.3-KMP-A.msi`（112,914,242）、`BJTUselfServiceKMP-1.7.3-KMP-A.exe`（113,575,936）。
- **发布页**：https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/releases/tag/v1.7.3-KMP-A

## 热修发布：1.7.3-KMP-B（2026-08-17）

- **版本号**：用户口中的「1.7.3-B」落盘为 **`1.7.3-KMP-B`**。`AppUpdateChecker` 后缀字典序下 `1.7.3-B` < `1.7.3-KMP-A`，会被当成更旧。
- **范围**：课表当前周优先智慧教学 `getTimeList.weekCode`，失败回退教务 `room_view?zc=`；作业/课件学期空、单课 JSON 坏、`STATUS≠0` 不再整批 `MALFORMED`。新增 KMP GitHub Actions 打包。
- **版本字段**：`CURRENT_VERSION` / Android `versionName` / iOS `CFBundleShortVersionString` = `1.7.3-KMP-B`；`versionCode` / `CFBundleVersion` / `packageBuildVersion` = 14。jpackage `packageVersion` 仍为 `1.7.3`。
- **CI**：`.github/workflows/kmp-package.yml` 在 `v*-KMP*` 标签与 `workflow_dispatch` 上构建 Android debug APK、Windows MSI、macOS DMG、未签名 iOS IPA，并在 tag 上创建 pre-release。冻结根工程 `.github/workflows/release.yml` 增加 `!contains(ref, 'KMP')`，避免把 `:app` 1.7.0 打进 KMP Release。
- **提交与 tag**：`6e61e61` 教学周/作业修复；`7d85055` 版本标识与 Actions；`6f40abb` 修 macOS JDK 路径并拆 iOS job。首跑无 GitHub Release（release job 被跳过）。旧 tag 已删除，`v1.7.3-KMP-B` 改指含 CI 修复的提交后重推。
- **二跑（失败）**：Android、macOS DMG 成功。Windows WiX `light.exe` 311，中文 `packageName` 在英文 runner 变成 `????? KMP`。iOS 链接 `UIViewLayoutRegion`，Xcode 16.4 / iPhoneOS 18.5 没有该符号（Compose 1.12 需要 iOS 26 SDK）。
- **三跑**：Android、macOS DMG、iOS IPA 成功（Xcode 26.6 / iPhoneOS 26.5）。Windows 仍 light 311（中文 description）。随后一次 tag 重打补上 ASCII description。

---

## 1.7.4～1.7.6：M15 邮箱、作业提交修复与四端正式发布（2026-08-28～2026-09-17，自 memory.md 归档）

- **发布链**：`1.7.4-KMP`（四端 CI 产物、共用上传签名入库 GitHub Secrets、DMG/IPA 放 Downloads）→ `1.7.5-KMP`（版本统一，versionCode/Build 16）→ **`1.7.6-KMP` 正式发布**（run 35185935353 五 job 全绿：Android arm64 APK、Windows MSI、macOS DMG、iOS unsigned IPA、GitHub Release）。iOS Bundle ID `team.bjtuss.bjtuselfservice.kmp.ios`；Android 共用上传 keystore `~/.android/bjtu-kmp-upload.keystore`，证书 SHA-256 `5D0DABC3…C773`。
- **CI 打包收口**：Android action 只装 `platform-tools`；CI 恢复 ASCII 安装器元数据规避 WiX 311（本机保留中文默认名）；冻结旧 Android CI（`Build Debug APK`）改写 Maven 源为 Google/Central 且 KMP 提交不再触发。
- **M15 邮箱（自 `1.7.5` 保持）**：Coremail 传统前端 JSON 协议；宽屏文件夹—列表—阅读三栏/紧凑端列表→详情二级页；7 个 FID 文件夹；HTML 表格正文（Ksoup DOM 遍历）；写信/回复首版（`compose.jsp` + `mbox:compose action=deliver`，发送前确认）；真实发送/删除/移动/附件写操作与 Apple 真机端保留为后续风险验收项。
- **普通作业提交协议修复（2026-09-16）**：Chrome DevTools MCP 取证确认学生上传端点为 `homeworkUpload.shtml?noteId=<upId>`（`rpUpload.shtml` 为老师端点）；`sendStuHomeWorks` 回执校验 `flag=success`、`return_num` 传 `0`（`{}` 会得 `flag=bad` 并清掉上次提交记录）；去掉写请求的 AJAX/`sessionid`/Referer 头；上传/提交各一次瞬时网络重试 + 底层异常链文案；`SUBMIT_REJECTED` 透传服务端原文；提交接入 `SessionRefreshCoordinator`（最多两次重新认证）。`emulator-5554` 真实端到端验证：`提交人数 93/99`，docx 与中文名 PDF 均成功。回归测试 44 项通过。
- **首页教学周与周卡片（2026-09-16/17）**：`weekResolved`/`hasCachedWeek`，校历确认前显示「日程加载中」，远端裸周数不进 UI；移动端 `HorizontalPager` 手势切周、按钮仅宽屏；周/日卡片高度隔离与高度缓存刷新失效修复；**移除首页日程卡手工高度锁定与动画**（测量→写入→再测量闭环曾致模拟器 `system_server` 阻塞 11.7s、掉 124 帧、2.3G 内存）；周分页竞态区分自动跟随与手动选周。
- **会话恢复四端接入**：回前台对失效页自动重试一次；右上角刷新在内存凭据可用时最多重新认证两次，不自动跳登录。
- **其它**：物理在线详情缓存优先、详情路由与总开关、课件刷新/下载修复（`childrenLoaded` 失效）、课表模式文案、iOS 校历 `openURL`、Windows 宽屏侧栏复用物理在线开关、`DesktopTouchScroll` 平台门禁。
- **未验收边界（移交当前痛点）**：作业列表「提交人数 0/63」口径、iOS 真机签名/provisioning、M13 真实上传、验证码发布级准确率扩样、Windows MSI 卸载清凭据复测。

## 安全审计与修复里程碑（2026-09-18）

- **输入**：GLM 只读安全审计（2026-09-17），原文与修复进度归档于 `docs/security/BJTU-KMP-Security-Audit-GLM-2026-09-17.md`。用户指示：H1/H2/M1 暂缓；优先 M2/M3/M4；M5 要求本地与 CI 均可出**不改签名、可直接覆盖升级安装**的包，否则不修（已满足，故验证通过即收口）；总体要求现有用户覆盖升级即获修复、无需卸载重装。
- **M2（iOS/macOS Keychain 卸载残留）**：`AccountSecurityCoordinator.restore()` 在 `shouldRememberCredentials()` 为否时主动 `vault.clear()`。原理：iOS 卸载清 NSUserDefaults 而残留 Keychain，重装后启动即清残留；未采用审计建议的独立哨兵——新哨兵会把从未写入哨兵的升级用户误判为重装强制重登，复用既有标记则升级用户不受影响。macOS 无法检测卸载（Preferences 不随删除 .app 清除），由 M3 兜底。修改 `security/AccountSecurityStore.kt`；新增 commonTest `unrememberedStatePurgesResidualVaultContent`。
- **M3（桌面卸载残留）**：`SettingsScreenModel` 新增 `clearAllLocalData`（构造参数 `wipeAllLocalData: suspend () -> Boolean`，注意成员函数与构造属性同名会致编译错误，故异名）→ `cacheStore.clearAll()`（8 张表含 `app_setting`）+ `securityCoordinator.clear()`；设置页「本地数据与会话」卡片新增「清除全部本地数据」按钮（仅 `PlatformFamily.MacOS` 即 macOS/Windows 显示，因 Windows 复用 MacOS family），确认弹窗说明后果，成功后偏好回默认值；`LoginScreen` 装配接线。README 新增「卸载与本地数据清理」（macOS 手动清理路径：Application Support、Keychain 条目 `team.bjtuss.bjtuselfservice.kmp.credentials`、Preferences）。Windows MSI 卸载级清理为 2026-08-16 既有 deferred CustomAction `CleanupUserData`。新增 `SettingsScreenModelTest` 全量清除成功/失败两用例。
- **M4（iOS 备份排除）**：`createIosCacheStore()` 每次启动对两个候选路径的 db/`-wal`/`-shm` 设 `NSURLIsExcludedFromBackupKey`（`NSURL.setResourceValue`，尽力而为不阻断启动；WAL/SHM 可能晚于启动生成，故每次启动重设）。
- **M5（Android 签名，验证而非新修）**：代码侧为本地 commit `584d26c`（`requiredSigningSecret` 无默认回退，缺凭据即 fail）。本地验证：`~/.gradle/gradle.properties` 三凭据为强口令（非 `android`）；keystore 唯一条目别名 `androiddebugkey`（真实别名，非默认回退），证书指纹与已发布 APK 一致；`signingReport` 通过。CI：`kmp-package.yml` 从 Secrets `BJTU_ANDROID_KEYSTORE_BASE64` 还原同一 keystore 并注入三项口令。结论：本地/CI 同一签名身份，覆盖升级成立。
- **验证记录**：`desktopTest`（AccountSecurityCoordinatorTest + SettingsScreenModelTest）通过；`iosSimulatorArm64Test` 全量通过；`:androidApp:compileDebugKotlin` 通过；desktopTest 全量仅 `PackagingCiAsciiConfigTest` 2 例既有失败（stash 本轮改动后复现，属 1.7.6 打包收口遗留）。实机验证（iOS 卸载重装、iCloud 备份、桌面清除按钮 UI）未做。
- **交付状态**：全部改动在工作区未提交（等用户确认提交/发版节奏）；归档文档 `docs/security/…2026-09-17.md`、README、memory.md 已同步。

## M18：macOS 原生外观（2026-09-19 当晚，已取消，代码从未提交）

> 用户 2026-09-19 22:40 决定：**方向不认可，暂不做**。`macosArm64()` target、`shared/src/macosMain/`（18 文件）、
> `:macosApp` 模块、离线壳预览与 `docs/migration/m18-macos-native-shell-plan.md` **全部删除且不留备份**。
> 本节只留实测结论，避免将来重做时重复勘查；它不是待办。

- **做到过的程度**：`NSSplitViewController` + 真系统侧栏（`NSVisualEffectView(.sidebar)` + `NSTableView.style = .sourceList`
  + SF Symbols）+ 统一标题栏 `NSToolbar`（`sidebar.left` / 系统「边栏」标签）在本机真的起窗；真鼠标点行换目的地、
  窗口标题跟目的地；release 变体与 DMG 出过包（release Mach-O 52,769,280 B ≈50 MiB vs debug 85,777,664 B ≈82 MiB，
  DMG ≈17 MiB）。**从未**用真实凭据登录过原生版，眼验靠离线合成会话（假 profile + 抛 `SchoolNetworkException` 的
  transport + 独立缓存库 + `credentialVault = null` + 偏好不落盘）。
- **Compose 1.12.0-beta03 在 macosArm64 上没有「把 Compose 挂进调用方给的 NSView」的 seam**：
  `androidx.compose.ui.window.Window(title, size, content)` 在 macos 上是普通函数（不是 `@Composable`）能起整窗，
  但 `ComposeWindow` 类是 `private`、`contentView` 被它私有占用，其依赖的 `WindowInfoImpl` / `MacosTextInputService` /
  `NSEvent.toComposeEvent` / `registerSkikoComposeImplementation` 全是模块 internal。自写可嵌入宿主可行，
  不需要 fork Compose 也不需要 `-Xfriend`：`CanvasLayersComposeScene`（`@OptIn(InternalComposeUiApi::class)`）+
  `ComposeScene.setContent/sendPointerEvent/sendKeyEvent/render/size/close` + `FrameRecomposer`（跨分栏必须共享）+
  `SingleComposeSceneRenderingScope` + `SkiaLayer.attachTo`。`attachTo` **只能在 `viewDidMoveToWindow` 里做**，
  在 `loadView` 阶段 attach 会让 skiko `MacOsMetalRedrawer.<init>` 抛 NPE，K/N 导出函数不带 `@Throws` → `SIGABRT`。
- **硬伤（原生 Mac 包链接必失败）**：Apple 的 macOS 系统 libsqlite3 是 `SQLITE_OMIT_LOAD_EXTENSION` 编的，
  tbd 里没有 `sqlite3_enable_load_extension` / `sqlite3_load_extension`，而 SQLDelight 原生驱动
  （`co.touchlab:sqliter-driver` 的 cinterop）无条件引用 → 链接期缺符号。iOS 的系统 sqlite3 有这两个符号，所以 iOS 一直链得过。
  当晚用 `xcrun clang -c` 编的 compat `.c` 打桩（`enable`→OK、`load`→ERROR）验穿，**桩不能上生产**；
  正式方案要么自带 sqlite3（只需替这一个文件 + 两条 `linkerOpts`），要么放弃原生 target 继续走 JVM。
- **中文输入法无解**：键盘转发本身可通（公开工厂 `@InternalComposeUiApi fun KeyEvent(key, type, codePoint, is*Pressed, nativeEvent)`，
  `key` 用 Apple HID keyCode 即 `Key.DirectionLeft/Right/Down/Up` = 123/124/125/126，`codePoint` 取 `characters` 首单元，
  修饰键从 `modifierFlags` 来，`scene.sendKeyEvent` 返回 false 要回手 `super.keyDown(event)`；逐字符/空格/Shift 大写/退格/
  方向键/⌘A/Return 实测全通），但 `MacosTextInputService` 是 internal → **中文候选窗出不来**，对中文 App 是必答题。
- **K/N 调 AppKit 的实测坑**：`NSLog("…%@", kotlinString)` 变参位置直接 SIGTRAP（栈顶
  `objc_opt_respondsToSelector` ← `_NSDescriptionWithStringProxyFunc`），`toNSString` 三个 Apple target 都没有；
  `NSToolbar.items` 是只读 val，只能由 `NSToolbarDelegateProtocol` 现造项，而 `toolbar.delegate` 与 `NSApplication.delegate`
  都是**弱引用**（不宿主强持有就静默空栏 / 「窗口还在代理没了」）；`addChildViewController:` / `addChild:` / `selectRow:`
  在 macos_arm64 klib 里没有导出符号（字符串在 linkdata 里 ≠ 可用），选中要用 `selectRowIndexes(NSIndexSet.indexSetWithIndex(ULong), …)`；
  `setContentViewController:` 会按控制器 view 尺寸改窗口大小；面板从 contentView 降级成子视图后不再是 first responder
  （`mouseDown` 里要 `makeFirstResponder`）也不会自己铺满（显式 `setFrame` + 双向 autoresizing）。
  写法侧：`NS_ENUM` 常量是嵌套的而 `NS_OPTIONS` 是顶层 val 可用 `or`；缺 `@file:OptIn(ExperimentalForeignApi::class)` 时
  连 import 都报 `Unresolved reference`；`NSMakeRect` 参数名是 `w`/`h`；`NSWindow.restorable` 无可用签名要写
  `NSQuitAlwaysKeepsWindows` 域；`binaries.executable {}` 返回 `Unit`；`main()` 在包里必须显式 `entryPoint`。
- **`NSTableView` 单列侧栏两处实测**：列宽必须自己给（`NSTableColumn()` 默认宽度远小于侧栏，单元格被压窄后中文标题
  从**中段**截断，实测「教室人…」「成绩单…」）；行视图别用 `NSStackView`——SF Symbol 缺失时（`wifi.motion` macOS 没有）
  image 为 nil 会让整列错位，图标列定宽手摆 frame 才稳。
- **无障碍**：原生控件对 AX 可见（`AXSplitGroup → AXScrollArea + AXSplitter`），但 **Compose 内容对 macOS AX 不可见**
  （上游缺口，VoiceOver 等于没有），验证只能靠截图或 stdout 探针。
- **诚实性问题**：`App(captchaRecognizer = UnavailableCaptchaRecognizer)` 是默认值 → 原生 Mac 没有验证码自动识别，
  而登录页副标题写死「验证码将自动识别」，这句话在原生版是假的。
- **发布侧未做**：Developer ID 签名 + 公证始终没做（ad-hoc 包 Gatekeeper 会拦），需要用户的开发者账号。
  skiko/skia 的 `.o` 按 macOS 26 编，宿主写 `-target arm64-apple-macos13.0` 是假的最低版本；
  `linkReleaseExecutableMacosArm64` 单任务 >10 分钟。
- **连带产物（这个留下了）**：为了 iOS/macOS 共用凭据库与缓存库，`iosMain/{cache,security}/Ios*.kt` 提升成
  `appleMain/…/Apple*.kt`，`kSecAttrAccessible` 收成工厂参数 `accessibleAfterFirstUnlock: Boolean`
  （iOS 必须带 `AfterFirstUnlockThisDeviceOnly`，macOS 不能带）。iOS 侧调用点已改用 `createAppleCacheStore()` /
  `createAppleAccountSecurityStore(accessibleAfterFirstUnlock = true)`，因此这次改名**已随 M17 提交进树**，不是死代码。
- **缓存路径实测**：原生实例落 `~/Library/Application Support/databases/bjtuselfservice_cache.db`，
  JVM 版在 `~/Library/Application Support/BJTUselfServiceKMP/` 下 —— 两个不同文件，升级时缓存不会自动继承。
- **取证配方（与 M18 无关但仍有效）**：窗口被遮挡时按 id 截能拿到遮挡中的窗口内容 ——
  `screencapture -x -o -l<windowID> out.png`，id 用一小段 `swiftc` 脚本调 `CGWindowListCopyWindowInfo` 取
  （JXA 拿不到 `CFArray` 桥接、`python3 + ctypes` 那条段错误）；按 `kCGWindowOwnerName` 过滤会撞上安装版与开发实例同名，
  要按窗口标题过滤。klib 勘查必须 `grep -a` 且不套 `head`（当晚一次 `head -12` 让我误判 `NSToolbarDelegate` 未导出）。

## M17 Liquid：液态玻璃壳与 1.7.8-Liquid 四端发布（2026-09-19～09-21，自 memory.md 归档）

> 计划 `docs/migration/m17-apple-liquid-glass-shell-plan.md`；发布文档 `docs/releases/v1.7.8-Liquid.md`；
> 发布提交 `a109448`（分支 `Liquid`，已推送 `mine/Liquid`）。 Liquid iOS 主线已按用户要求标记完成。

- **发布链**：全平台 `1.7.8-Liquid`、Android/iOS/macOS build code `19`，jpackage 安装器保留三段数字 `1.7.8`。
  产物复制到 `/Users/zjg/Downloads`：macOS DMG（Apple release metadata + 严格 ad-hoc 签名校验通过）、
  Android `arm64-v8a` debug APK（安装 `Pixel_10_Pro_XL`，`dumpsys` 确认 versionCode 19）、
  iOS unsigned IPA（`xcodebuild -sdk iphoneos Release` + 无签名，仅 `Payload/`，需开发者证书重签名后才能装真机）。
- **原生 sheet 架构**：`AppleSheet.kt` 经 `LocalNativeSheetPresenter` 交给 `IosNativeSheetPresenter` +
  `UIKitSheetBridge.h/.def`，驱动真实 `UISheetPresentationController`（page sheet、medium/large detent、系统 grabber、
  交互式 dismiss）；Compose `ModalBottomSheet` 仅 Android/桌面回退。Compose root `opaque = false` 且独立 root 继承
  Material scheme/typography/shapes 防深色回退；`UIGlassEffectStyleRegular` 同用于 detent/background effect 与
  sheet 根 `UIVisualEffectView`，无自绘颜色/渐变/圆角；标题与确认/取消/关闭走 `UINavigationBar`/`UIBarButtonItem`，
  公共 API 可空标题 + `showDismissButton`。
- **sheet 覆盖面**：同步面板 `HomeSyncDetailsDialog`（iOS ≤6 行 medium、第 7 行自动展开 large）、课表日期
  `AppleSheetOrAlert`（UIKit `UIDatePicker`，原生「今天」紧邻「取消」）、成绩/课程/考试详情（考试 full-height 防按钮裁切）、
  课件详情全高 sheet、完美校园无标题 sheet（左侧蓝色「打开完美校园」+ 右侧关闭 X）、校园网充值、邮箱发送确认、
  物理在线提交/上传、设置清理/更新提示、验证码恢复与静默登录失败提示；非 iOS 保持 Material fallback 同语义。
- **原生导航栏**：一级 tab 根页与二级 push 页统一 UIKit 紧凑标题（动态 21pt 半粗、居中标签唯一承载）；
  动作统一 32×32 SF Symbol、结构键缓存滚动不重建；忙碌态原生 `UIActivityIndicatorView` 占真实槽位（点击打开同步面板）；
  日历动作在左侧；顶栏透明 `UINavigationBarAppearance`，按用户要求移除 Blur/渐变/alpha mask，`prefersLargeTitles = false`。
- **原生 tab 宿主**：`ContentView.swift` 用 `UITabBar` + 每项独立 `TabRootNavigationController` 绕过五项 More 限制；
  物理在线一级 tab（`bottomNavSections(true)` 含 PHYVLAB，More 仅总开关）；开关增删 tab 在关闭动画事务中同时更新
  item 集合与选中项；首页宿主启动物理在线自动同步。
- **登录与同步**：`entryLoggingIn` 发布为 `NativeBarAction`；首页刷新先开同步 sheet 再并行刷新；同步面板 iOS 仅右上角 X、
  有失败项才出现「重试」；native title-bar 页不再画 `LinearProgressIndicator`。
- **列表与课表细节**：作业明文提示成为 `LazyColumn` 首 item 随滚动离开；`AcademicWeekSlot` 把相邻教学周间的自然周
  展开为独立非教学周，贯通周数弹层/日期跳转/日历导出周范围/教室占用（非教学周只显占位框）；课表 Pager 只监听
  `settledPage` + 程序滚动目标标记，消除中间动画页写回造成的闪烁。
- **密码保存**：勾选状态即时同步安全存储、取消即清除；正式路径仅 `AppleKeychainCredentialVault`，无明文/NSUserDefaults 回退
  （未签名模拟器 Keychain `-34018` 属签名边界）；`AccountPreferences` 区分「明确关闭」与「旧版本无标记」，启动恢复并补写
  标记（含迁移回归测试）；烟测改用隔离 service/account/preferences key + synthetic fixture（此前 DEBUG `--security-smoke`
  误用生产 service 并在结束时清除，曾擦掉模拟器已存凭据）。
- **验证记录**：`:shared:desktopTest` 515 通过、`:shared:iosSimulatorArm64Test` 488 通过（须 Java 21；默认 Java 25.0.1
  触发旧 Kotlin/IntelliJ 解析器兼容错误）；iOS 27 Simulator 构建 + `--sheet-smoke`、`--security-smoke`
  （`SECURITY_SMOKE_PASS`）通过；Device Hub iPhone 18 Pro 已登录会话逐项复核 sheet/detent/标题/spinner/tab/完美校园/
  校园网充值/考试详情全高；Android 深色模式实机截图确认七行同步状态免滚动全可见；macOS `--sync-status-smoke` 通过。
  模拟器因签名身份更换替换了 App 容器，旧 Keychain 登录态不可复用，自动登录视觉复现待用户重登。全程未输入、输出或复制
  真实账号/密码/验证码。
- **未验收移交**：各类 sheet 最终审美、边缘返回、减少透明度、iOS 26 以下回退壳、iPad 宽屏、首页卡片交互待用户主观确认；
  unsigned IPA 未上真机。

## 安全复查（2026-09-21，只读，未改代码）

- GLM 只读复查 `1.7.8-Liquid`（网络层/本地存储/登出清理与卸载残留/依赖版本四路并行探查 + 联网 CVE 检索）：
  上轮（2026-09-17 审计 + 2026-09-18 修复）全部保持有效、无回归、无高危。剩余中危 4 项：M1 WebView 持久 Cookie
  登出不清理（Android `CookieManager` / iOS 持久 `WKWebsiteDataStore`）；M2 iOS 卸载后 Keychain 凭据残留（系统行为）；
  M3 macOS 无卸载清理（Application Support/Keychain/prefs 残留）；M4 桌面与 Windows 明文 SQLite 缓存（成绩/作业/档案）。
  低危 L1-L10（VACUUM、服务端登出、桌面日志开关、phyvlab replace 前缀化、Gradle wrapper 哈希、OkHttp 版本锁定等）。
  报告：`docs/security/BJTU-KMP-Security-Audit-GLM-2026-09-21.md`。修复由用户后续进行。


## 课程表考试、物理实验与同步调整（2026-10-05）

- 基线 `c82617c`；当前 worktree 新增物理实验账号安全存储、校园网只读同步/缓存、课表按日期与实际时段投影、实验/考试独立色块、日历包含实验选项；原四项自动同步永久开启。
- 参考项目周数规则与六个系统时段依据、改动范围及回退说明见 `docs/migration/physics-lab-schedule-result-2026-10-05.md`。只有一/两周规则仍需实际安排复核，没有将其宣称为服务端持续周数字段。
- 576 项共享/JVM 回归通过；实际 Kotlin 查询已选实验 4 个；Android debug、iOS 两目标、Windows、macOS Kotlin 编译和 iOS Simulator 完整工程构建通过。
- 实际 Compose 组件的 10 张合成图片已检查浅深色、宽窄和字体放大；临时源码 UI 进程清理。CUA 未能绑定临时应用，原生交互、安全存储新命名空间和系统日历实机验证保留为未验收边界。
- 所有改动未提交、未推送、未发布，应用版本保持 1.8.1 / Build 22，冻结根 Android 工程未修改。


### 2026-10-05：深浅色复查及安装包交付

- 按用户要求复查 14 张真实 Compose 组件渲染图；普通课程与实验/考试颜色统一取当前页面主题。576 项回归通过。
- Android Release APK、macOS DMG 及 iOS 真机 arm64 unsigned IPA 均成功打包至 Downloads；命名 `BJTUSelfService-KMP-1.8.1-physicslab-20261005-*`。
- DMG CRC 和包内签名、APK 签名、IPA ZIP 完整性与无签名状态验证通过；具体路径、字节数和 SHA-256 见 `docs/migration/physics-lab-schedule-result-2026-10-05.md` 的追加小节。没有提交、推送或发布。


### 2026-10-05 实验弹层、图例与导航模糊复修

- 确认 c82617c 工作树遗漏 audit 的 6f1ec08 玻璃渐显改动，仅移植相关实现，保留其他未提交工作。
- 实验表单补充网站凭据说明，调整原生弹层滚动与底部安全区；图例改“实验”，实验/考试增加描边并后置。
- iOS 导航按页面保存模糊进度，隐藏回调不再覆盖可见栏，返回/取消侧滑恢复目标状态。
- 共享 578 项、Swift 状态 35 检查通过，14 张合成 Compose 页面检查深浅色；Mac 锁屏导致原生触摸验收待完成。
- Downloads 已生成 physicslab-ui-fix-20261005 的 macOS DMG、Android APK、iOS unsigned IPA，1.8.1 / 22；构建及结构/签名状态校验通过。详见 physics-lab-schedule-result-2026-10-05.md。
- 无提交、推送、分支合并。


### 2026-10-05 教室人数估计短页模糊修复

用户确认前轮导航往返及 Android 测试正常。BuildingList 仅报逻辑列表偏移，未计入 iOS 短列表弹性位移；本轮复用首页实际位移算法，并确保 overscroll 仅渲染一次。共享 578 项、iOS 两目标编译与完整 Release 构建通过；Downloads 新增 classroom-glass-fix-20261005 unsigned IPA，arm64/CRC/版本/未签名校验通过。CUA 原生通道关闭，最终效果待 iPhone 复核；无提交或推送。


### 2026-10-05 功能合入 audit 并准备 main 收尾

用户确认最新 iOS 模糊修复实测无问题，授权提交推送、功能 → audit → main 合并和分支工作树清理。功能提交 67c2d0f，合入 audit 为 784d7ff；memory.md 冲突已整合，其他源码自动合并保留 audit 修复。合并后共享 596 项、Swift 35 检查以及各平台 Kotlin 编译通过。

收尾完成：audit → main 合并提交 e759c1c 已推送 mine/main，本地/远端 audit 与 codex/physics-lab-schedule 删除，fc51 工作树删除，主目录保留 main，安装包保留 Downloads。


### 2026-10-05 v1.8.1 四平台正式发布

按用户授权保存简版更新内容，保留旧版安装包表格和限制说明；发布说明提交/标签源码 0037a6c。Actions run 37262681002 的 APK、MSI、DMG、unsigned IPA 与发布任务全部成功。v1.8.1 已正式发布并设 Latest，四附件与 CI 产物大小/哈希一致，正文一致，包结构/签名状态检查通过。

## 2026-10-05：NewMigration 四项改造与本轮验收完成

在 `25bfeb5` 基础上创建用户指定的 `NewMigration` 分支。首页日程追加选中日期课表；官方教室占用入口统一并补匹配房间人数，保留既有占用分类；iOS 更新弹窗标题固定“发现新版本”、日志留边/完整滚动并移除重复渲染；暂不更新持久化抑制自动提示 24 小时；更多更名应用并改为图标网格，底栏支持固定首页/应用与最多四项自选，应用与底栏互斥。冻结原 Android 工程未改。

最终共享测试 610 项全部通过，Swift 导航玻璃回归 35 检查通过；Android、macOS、Windows、iOS arm64/模拟器共享编译通过，Xcode Simulator Debug 构建成功。Computer Use 实际检查 macOS 1080dp/420dp、iOS 窄屏、深浅色/1.5 倍文字；课程顺序和空日程、官方房间补人数和人数失败保留官方结果、底栏 2/6 项与网格互斥均通过。iOS 原生更新 sheet 的 45 段合成日志滚动到完整末尾，暂不更新实际关闭；24 小时边界及落盘恢复用注入时钟/CacheStore 测试验证。UIKit 配置描述项/重配链经源码、桥接规则与构建验证，合成导航视觉使用共享底栏；未声称真机、真实网络服务或 Windows 实际运行验收。

详细报告：`docs/migration/new-migration-result-2026-10-05.md`；本机完整日志在忽略目录 `.artifacts/NewMigration/evidence/`。改动未提交、未推送、未合并、未发布，版本保持 1.8.1 / 22。测试源码桌面和模拟器进程已结束，用户安装版保留。


## 2026-10-05：NewMigration 后续排序、AIO 鸣谢与三端本地包

用户提供的选课弹窗截图显示列表在中部截断、底下留白。移除选课列表的 72% 高度限制，以原生 sheet 可用空间为滚动视口，文件详情采用同一高度策略；iPhone 17 Pro / iOS 27 模拟器用 20 门合成课程实际滚动至最后的“验收标记”。底栏设置将已勾选项置顶，使用右侧拖动手柄保存顺序，保留 2–6 项限制；同一模拟器把“成绩”拖到“课程表”前，列表和底栏同步换序。设置与 README 新增 optsimauth 的 AIO 社区版仓库和贡献说明。正常 iPhone iOS 26+ 路径仍为 UIKit Liquid Glass 导航壳。

最终 Android Release APK、Mac DMG 与真机 arm64 iOS unsigned IPA 均成功构建并复制到 Downloads，旧文件保留。共享 611 测试全过，iOS Debug/Release xcodebuild 成功；APK v2 签名及原 KMP 证书指纹、DMG 校验和和包内签名、IPA CRC 与无签名结构均验证。详细文件名、字节数、SHA-256 和边界见 `docs/migration/new-migration-followup-2026-10-05.md`。之后源码已做本地初步提交，未推送或发布，版本保持 1.8.1 / Build 22。测试源码桌面和模拟器 app 已退出，用户原安装版未关闭。


## 2026-10-09：CITEL / Duo / MacPWDFix 合入 main

用户授权将近期开发分支整理并合入 `main`。本地 `main` 自 `100d795` 快进到 `codex/Duo` 尖端 `6663117`（16 个提交），随后记录清理并推送 `mine/main`。未推 `origin`，未打正式 `v*` 标签，未发 GitHub Release。

合入范围：

- NewMigration 此前已在 `main@100d795`。
- MacPWDFix：macOS 钥匙串合并为单一 `MacOsSecretBag` 条目。
- CITEL：作业接入、作业聚合、独立账号设置、首页正在上课、数据变动弹窗、编程作业 AC 判定。
- Duo：横屏/宽屏适配、并行同步、回顶遮挡、iOS 滑动误点、四平台闲置刷新（前台 15 分钟）、顶栏玻璃待滚动后再显示。
- 版本保持调试号 `1.8.3-alpha-ci` / Build 25；`debug-*` 标签只走 Actions 打包。

分支清理：删除本地/远端 `codex/CITEL`、`codex/Duo`，以及本地已合入的 `NewMigration`。备份分支 `backup/readme-before-squash-20261007` 与 `codex/Duo-before-cleanup-20261009` 含未进主线的独立提交，予以保留。


# 第二部分：日志（2026-10-10 起，按日期追加）

## 2026-10-10 教务限流、邮箱附件与 v1.8.3-KMP 正式发布

- 改动：修复教务限流导致首次登录同步失败；邮箱新增附件下载与预览（`4dffbab`）；宽屏邮件详情窗格恢复滚轮/触控板滚动；Android 附件“打开方式”与完美校园微信跳转修复（`d53c630`）；登录失败弹窗文案调整。Windows CI 安装器改用中文名。
- 调试包：`debug-1.8.3-Beta-ci`、`.2`（Windows 安装器名）、`.3`（邮件滚动），只出 Actions 产物。
- 发布：版本 `1.8.3-KMP` / Build 29，标签 `v1.8.3-KMP`（`7985a25`），CI run `38033203351`，发布说明 `docs/releases/v1.8.3-KMP.md`，设为 Latest。冻结 Android 的 `release.yml` 对该标签 skip，属预期。README 加入宣传图。

## 2026-10-11～12 物理演示实验、首页日程跳转与课件“未开放下载”（1.8.4-Alpha-phydemo-fix，Build 30）

- 演示实验（`f21744b`、`b91f20b`）：首页“当天实验”和“正在上”并入演示实验；登录后自动刷新改用与物理实验相同的门控，修复 iOS 原生 Tab 壳下从不自动刷新；查询页按日期排序，进入时本次会话未同步过则补刷一次。
- 首页日程跳转统一：物理在线跨课程查找活动后进二级详情（原只查当前课程，找不到就开网页）；CITEL 进对应作业二级详情（原聚合模式下跳作业一级页）。模拟器只验证了演示实验跳转。
- 课件下载（`56f8799`）：解析智慧教学 `stu_download`（网页端只有 "2" 显示下载）。未开放下载的文件在列表/详情标“未开放下载”并禁用按钮，不再发请求；批量导出跳过并列出被跳过文件，不再整体中止。课件、作业附件下载/上传整体超时放宽到 15 分钟（socket 仍 30 秒）。`--sync-timing` 失败时记录异常类名。Mac 源码版实测“国际议题”整课导出 28 个 M4A（85 MB），跳过 9 个。
- 未验证：15 分钟超时未用 >30 秒的真实下载验证；iOS/Android 的“未开放下载”标记只验证了编译。
- 标签 `debug-1.8.4-Alpha-phydemo-fix`，只出 Actions 产物。

## 2026-10-12 二维码入口重做、HyperOS 小窗与模拟器强制签名（1.8.4-Alpha-phydemo-fix2，Build 31）

- 完美校园入口：wxaurl 加密链接从 App 唤起微信会被“一人一链”绑定（平板换号实测），微信内点开/扫码不受限；明文 Scheme（appid `wx081d27880a575cb3`）运营方未开放。改为弹窗：二维码 + “保存二维码并打开微信扫一扫” + 复制链接，Android 另有“打开完美校园 App”。校园网缴费弹窗同样加“保存并扫一扫”。扫一扫入口：Android `LauncherUI.From.Scaner.Shortcut`（平板实测进 BaseScanUI），iOS `weixin://scanqrcode`（iPhone 实测进扫一扫）。iOS 模拟器实测只申请“添加照片”权限、保存成功、两张图 CIDetector 解码正确。
- 弹窗统一：两个二维码弹窗统一为“标题 + 关闭”+ 说明/二维码(200dp)/按钮/提示。`AppleSheet(OrAlert)` 新增 `fitContentHeight`：iOS 用自定义 detent 按正文高度展开（`BJTUSetSheetFittedHeight`，高度回报推迟到下一轮主线程，否则测量中改尺寸会崩溃），Android 对话框正文可滚动。顶栏“同步状态”sheet 也改用 `fitContentHeight`（原规则 >6 行直接全高）。iOS 模拟器浅/深色实测按内容定高、出提示后平滑长高，8 行同步状态刚好包住。`shared/build.gradle.kts` cinterop 改用 `includeDirs`，改 .h 会重新生成绑定。
- HyperOS 小窗遮挡：小窗下拖动条/手势条报告为 captionBar（顶 108px、底 57px），statusBars/navigationBars 为 0。新增 `topSystemBars`/`bottomSystemBars`（并上 captionBar），顶栏、底栏、AppleSheet、首页变更弹窗改用；iOS/桌面 captionBar 恒为 0。直接以小窗启动已实测正常；临时诊断日志已删除。
- 构建：iOS 模拟器构建强制签名以保留钥匙串（`cc0706f`，`require-ios-signing.sh`）。
- 文档：协作指南迁到 `AGENTS.md`，删除 `CLAUDE.md`。
- 未验证：小窗↔全屏来回切换（adb 无法切换窗口模式）；Android 二维码弹窗未在平板上看；“保存并扫一扫”的 Android MediaStore 保存/去重和扫码后进入小程序/缴费页未真机验证；iOS 每次保存会多一张（只有添加权限无法去重）。
- 标签 `debug-1.8.4-Alpha-phydemo-fix2`，只出 Actions 产物。

## 2026-10-12 课表 JSON 导出（本机数据操作，未改代码）

- 按用户要求运行 debug `:desktopApp:run --args=--sync-timing`，自动恢复登录并同步后，导出刷新版 JSON 到忽略目录 `.artifacts/schedule-export-2026-10-12/`：15 门课程、21 条排课规则、4 项物理实验/6 次实验、2 项演示实验，共 234 条实际日程（旧版 232 条保留）。实时读取 bksy 公开校历逐周映射，10 月 12 日为第 5 教学周；JSON 回读、唯一 ID、时间/周次映射和敏感字段排除校验通过，无缺失警告/时间冲突。源码 JVM 已按精确路径结束，安装版保留；`:desktopApp:createDistributable` 成功。
- 个人调整版（同一目录）：移除周六上午“改革开放史”网络课（8 次），把逸夫教学楼/思源西楼 10:10–12:00 的 5 条规则/56 次课改为 10:20–12:20；共 226 条日程，实验与教学周映射保留，统计与冲突重算，回读断言通过。不改应用或学校数据。

## 2026-10-12 弹窗竞态、前往日期半屏与 iOS 课程小组件（1.8.4-Beta-SheetFix-Widget，Build 32）

- iOS 弹窗偶发点不开：`IosNativeSheetPresenter` 同页共用一个呈现器，关闭动画中再 present 会被 UIKit 静默拒绝，而 Compose 状态已是“打开”，之后入口失效。现在关闭中收到的 present 等关闭完成再弹，打开动画中的 dismiss 等打开完成再关，present 被拒时重试（最多 10 次后复位）。模拟器实测“课表与周数”选周后立即重开正常。
- 课表“前往日期”iOS 改为 `fitContentHeight`（约半屏，按日历实际高度），Android 不变。
- iOS 课程小组件（用户要求重启小组件开发，取代 2026-08-01“小组件移出范围”的决定）：新 target `CourseScheduleWidget`（`…kmp.ios.widget`，iOS 17+），App Group `group.team.bjtuss.bjtuselfservice.kmp`，主 App 加 `iosApp.entitlements`。共享层 `feature/widget/` 生成 14 天快照 JSON（课程 + 物理/演示实验，去校区/`[本]`），会话壳随课表变化写入、退出登录清空；Swift 宿主收通知刷新 WidgetCenter。两款：“临近课程”小/中/锁屏矩形/行内，“今日课程”中/大；当天课上完后显示下一个有课日。模拟器真实数据浅/深色检查通过；`verify-apple-release-metadata.sh` 改为要求扩展存在且版本与宿主一致。
- 标签 `debug-1.8.4-Beta-SheetFix-Widget`（`090d7e0`），只出 Actions 产物。

## 2026-10-13 小组件适配 SideStore App Group、sheet 按内容定高（1.8.4-Beta-SheetFix-Widget-fix2，Build 33）

- 真机（SideStore“Keep App Extensions (Use Main Profile)”）小组件显示“暂无课表”：SideStore 重签把 App Group 改名为 `原名.TeamID`（源码 `FetchProvisioningProfilesOperation.adjustedGroupIdentifier`），写死的原名打不开容器。App 与小组件改为从 `embedded.mobileprovision` 的 Entitlements 找“原名或原名.后缀”的组，再回退原名；小组件区分“无法读取课表（App Group 未生效）”与“暂无课表（打开 App 同步）”。解析在本机真实描述文件与 iOS 单测（3 项）验证。
- iOS“课表与周数”“筛选与计算”改为 `fitContentHeight`，超出时由 sheet 滚动；Android/桌面仍全高。模拟器实测贴合内容，开关自选模式时平滑长高/缩回。
- 标签 `debug-1.8.4-Beta-SheetFix-Widget-fix2`（`a117ba6`），只出 Actions 产物。

## 2026-10-13 侧载 IPA 保留小组件 App Group 签名（PR #8，`fix/ios-widget-sideload-entitlements`）

- 用户反馈 fix2 真机仍显示“无法读取课表”，判断 CI 未签名包丢失了 App Group 声明。CI 在 IPA 压缩前对嵌套 framework、小组件、主 App 依次 ad-hoc 签名并保留两端 App Group Entitlements；新增 `scripts/sign-ios-sideload-app.sh`，校验实际可执行文件的权限、签名结构和宿主/扩展版本。`kmp-package.yml` 对 iOS 相关 PR 构建 Debug IPA，其他平台在 PR 中跳过；正式标签仍用 Release 配置，PR 不发 Release。
- 验证：静态检查通过，Apple 签名/构建由 PR CI 执行。
- 未验证：SideStore 保留扩展覆盖安装后共享容器是否可读。

## 2026-10-13 本周课表周视图小组件与统一头部（PR #9，`feat/ios-widget-week-view`）

- “今日课程”放不下时脚注分开统计“之后还有 N 节 · 时间 课名”与“已上完 M 节”。
- “临近课程”中号按 WakeUp 两栏样式重做（头部日期 + 右侧“第 N 周”，“当前 · 还剩…/接下来”，大字课名、地点、时间）。
- 新增大号“本周课表”周视图（`WeekCourseWidget.swift`）：按大节分行（1/2/4/5 固定，午间/晚上有课才显示）、周一到周日分列（周末无课且非今天时隐藏），色块用课程表页的课程性质底色 + 描边，冲突课并排，已下课变淡、进行中加粗描边。
- 所有尺寸统一 `WidgetHeader`：左“[明天] 日期 星期（红）[共 N 节]”，右加粗周数胶囊；周视图左上角只留月份。共享快照新增 `kind`（required/limited/elective/pe/unknown/lab，来自培养方案映射）与 `slotTimes`，快照改从本周一开始（往后仍 14 天）。
- 验证：本地 Gradle 被 Maven Central 429 限流，单测与 iOS Debug IPA 交给 PR 检查（`kmp-security-check` / `kmp-package`）。未在模拟器浅/深色下查看。

## 2026-10-13 小组件打磨（PR #10，`fix/ios-widget-polish`）

- 倒计时改为按分钟显示“还剩 N 分钟/1 小时 5 分钟”：只有“临近课程”对 3 小时内正在上的课每分钟一个时间线条目，之后用 `.after` 重取。曾对全部小组件铺 24 小时逐分钟条目，导致真机周视图预渲染超预算、退回灰色占位图。
- 中号两栏去掉课名缩放、左右字号一致；今日课程待上课程超过 2 节（中号）/6 节（大号）时改单行紧凑行（中号 4 行、大号 10 行，只显示开始时间）；中号不再列出已上完的课，只在脚注计数（“还有 1 节未显示 · 时间 课名”/“还有 N 节未上”）；压暗单行只用于已上完的课和明日预告。
- 小号只显示“教室 老师”；大号今日课程保留上过的灰色课，剩余空间用压暗单行预告下一个有课日，放不全时小标题写“剩余 N 节未显示”。
- 验证：Swift 未本地编译，交 PR CI。“正在上/还剩 N 分钟”未在上课时段实机观察。

## 2026-10-13 课程类别色统一与同步卡顿修复（PR #11，`feat/category-colors-widget-links`，1.8.4-Beta3 / Build 35）

- 课程配色：新增 `feature/course/CourseCategoryPalette.kt` 作为唯一来源（必修/限选/任选/体育/未知/实验/考试，浅深两套 + accent）。课程表色块、成绩页体育、首页“正在上”卡片、当天课表书本图标、小组件色条/色块全部改用类别色，删除按课程名哈希的调色板；体育改青绿 `#16A4A4`。
- 小组件点击跳转到对应详情做了又按用户要求撤回（仍只打开 App），保留考试显示与考试色/标记。同步状态里物理实验/演示实验/物理在线相邻，物理在线也标“需要校园网”。
- 小组件快照：`LaunchedEffect` 原先在 iOS 每个原生 Tab 宿主各跑一遍、在主线程构建约 20 天日程并编码写文件，同步期间随数据到达反复触发 WidgetKit 全量刷新。改为只在主宿主运行、1.5 秒防抖、构建与写入放 `Dispatchers.Default`，iOS 共享容器路径缓存。
- 同步期间滑动卡顿（第一轮）：iOS 模拟器 Debug + Time Profiler 采样，主线程约 45% 在解析学校响应（校历 `parseAcademicWeeks` 正则 14.8%、物理在线 Ksoup 约 14%、培养方案 4%，另有成绩/课表/考试），重组只占约 6%。新增 `network/ParseOffMain.kt`，各数据源的解码 + 解析和教务 `looksLikeSessionExpired` 放 `Dispatchers.Default`，网络请求仍在原调度器保持串行；物理在线握手页标记一次算齐。`LocalHomeSchedule`、首页事件列表、聚合作业改 remember，首页日程 `now` 截到分钟；成绩仓库课程性质表内容不变时沿用旧实例。复测 Ksoup 主线程样本 2142→3。
- 顶栏玻璃：作业二级页内容不满一屏时上拉回弹，内容滑到顶栏下却没有玻璃（玻璃只跟 Compose 滚动偏移，回弹位移只在 UIKit）。`SafeAreaComposeHost` 合并两者取大（52pt 渐变），系统顶边效果改按 contentOffset 判断。模拟器实测拖动中出现玻璃、松手清除；“应用”页正常滚动行为不变。
- 卡顿第二、三轮（真机 iPhone 17 Pro，SideStore 版，xctrace 附着不重装）：主线程还卡在 ①CITEL 每个作业详情页的 `looksLikeSessionExpired`（2.7 秒）与 `parseCitelTaskDetail`（1.8 秒），模拟器账号未开 CITEL 没覆盖到；②课程性质表整表比较 1.6 秒（Compose 判键相等时不替换旧键，表实例一旦换成等值新对象，之后每次重组都整表比较）；③GC 停顿约 1.4 秒。修复：CITEL 解析与会话判断放后台；成绩 `applySnapshot`、CITEL 刷新结果内容相同沿用旧实例；`looksLikeSessionExpired` 不再整页 trim/lowercase 复制（补用例）。Beta2 后复采：同步期主线程四成在 Core Animation 提交（UINavigationBar 重布局）；原生栏动作每次重组都重设相同图标/文字、标题每次 bringSubviewToFront，已在 `ContentView.swift` 去重。剩余栏布局主要随原生手指滚动（setContentOffset → 滚动边缘效果/最小化）发生，平均每帧主线程约 3~4ms。≥16ms 长帧剩 11 个：MIS `checkSession` 整页判断（30~40ms ×3，已改后台）、同步详情 sheet 弹出约 40~54ms、进入作业页约 49ms。
- 验证：`:shared:desktopTest` 808 项通过、`:androidApp:assembleDebug` 成功；版本经 Beta2（Build 34）到 `1.8.4-Beta3` / Build 35，本地 Release 未签名 IPA 已装真机。用户确认 Beta3 卡顿已到可接受范围。
- 未验证：`checkSession` 改后台后未再复采；壳层仍随任一状态流整体重组（约 0.4 秒/次同步）。

## 2026-10-13 迁移期收口：删除 goal.md，文档改为日志式

- 决策：KMP 迁移（M0–M17）已收口，项目转入按需迭代，不再按里程碑规划。按用户要求删除 `goal.md`；`AGENTS.md` 改写为当前协作规则（仓库事实、分支/PR/标签流程、版本号同步清单、小组件与主线程解析等新原则），去掉迁移期过时内容（`maildev` 分支、旧版本基线、开工前逐页盘点原 Android App 等）；`history_full.md` 改为只追加的工作日志；`memory.md` 只保留当前状态。
- `goal.md` 删除时各里程碑的最终状态（快照）：
  - 已完成：M0–M3、M5（首页与八个业务切片）、M5.5 登录页与验证码自动识别、M5.6 全部 UI 用户确认、M6 平台能力、M7 三端真实登录验收、M9 成绩课程性质映射、M10 平台原生导航、M11 教室占用查询、M12 课程表体验整合、M14 Windows 移植、M17 Liquid 玻璃壳。M18 macOS 原生外观已取消。
  - 主体完成但留有边界：M4（合法签名下 iOS Keychain 往返未做）；M13 物理在线（移动端登录后运行、真实账号上传、Windows 触摸屏未验收）；M15 邮箱（真实发送、删除、移动、附件上传和 iOS 真实登录后邮箱页未验收）；验证码自动识别默认开启，24 张冒烟集 Apple/Android 表达式 21/24、argmax 24/24 一致，发布级还需至少 300 张独立留出集。
  - 未开始/外部条件：M8 正式签名发布（Apple Developer Team、Archive、公证、隐私问卷）；M16 校园网 VPN 只做了入口可达性确认；真实数据变化样本、真实作业上传、退出账号往返等学校侧条件。
  - 当时已调整的旧决策：小组件已于 2026-10-12 重新启动开发（见上文）；进一步无障碍专项仍不作为门禁。

## 2026-10-13 iOS 小组件跨天文案与整周无课提示（PR #12，`fix/ios-widget-copy`，不改版本号）

- 小号「临近课程」：跨天头部写“明天/后天”时省掉日期，只留“明天 周三”；更远的日子写“10.16 周五”（修掉原来“周五 10.16 周五”的重复）。
- 中号「临近课程」：跨天时日期下方单开一行“今天已上完”，两栏标题从“今天已上完 · 第一节 / 接下来”改为“明天第一节 / 明天第二节”（后天、本周周几、“下周一”同理），只有一节时右栏写“明天只有一节课”。这一模式下课名字号不变，标签/地点/时间改 footnote 并收紧间距。
- 「今日课程」中/大号：跨天时日期下方同样加“今天已上完”，与小号、中号共用 `DayStatusLine`（caption2 + 勾选图标）；中号此时行距收紧、紧凑行少放一节。
- 明天没课、后天才有课：状态行补“· 明天无课”，空出更多天时写“· 之后 N 天无课”；头部为“后天 …”。
- 整周没课且明天也没课（`CourseWidgetModel.isRestPeriod`）：各尺寸（含锁屏矩形/行内、周视图空周）显示“非教学周 / Enjoy🎉”；今天在教学周内（`week != nil`）只是没排课时写“本周没有课”。头部保持今天，有下一次课时小字“下次上课 下周一 08:00 …”。
- 实现：`CourseWidgetData.swift` 新增 `weekIsEmpty`、`isRestPeriod`、`todayStatus`、`dayOffset`、`monday(of:)`；`CourseWidgets.swift` 用 `relativeDayPrefix`/`dayName` 取代 `dayLabel`，新增 `RestPeriod`；`WeekCourseWidget.swift` 空周提示。
- 验证：本地无 Swift 工具链；PR CI `iOS compile and macOS security tests`、`iOS sideload IPA`、`Android compile security check` 均通过。
- 未验证：未在模拟器/真机查看各尺寸实际排版；中号跨天模式高度为估算，需在小屏 iPhone 上确认不截断。

## 2026-10-14 四端打包北京时间（PR #14，`fix/package-beijing-time`，补记）

- 改动：`kmp-package.yml` 全局设置 `TZ=Asia/Shanghai` 与 JVM 时区；Windows 原生工具设置 `China Standard Time`，保留原中文编码参数。iOS 签名后统一暂存目录 mtime、复验签名，以 `zip -X` 去掉 UTC 扩展时间；APK/MSI/DMG 仅刷新输出文件 mtime，不重写签名包内容。打包日志显式打印北京时间与偏移量。
- 外层 ZIP：`upload-artifact@v4` 把文件时间按 UTC 写进 DOS 时间，单设 TZ 不够。四端通过 `scripts/stage-actions-artifact.py` 创建上传副本，仅副本 mtime 加 8 小时；原包保留真实 epoch，内容与签名不变。
- 验证：YAML 解析、9 个 Bash 步骤 `bash -n`、JVM 时区、模拟 IPA 的北京时间跨日/真实 epoch/ZIP 时间/无 UTC 扩展字段/符号链接/内容哈希均通过；首轮 CI `38429777141` 的 IPA 内 30 个条目均为北京时间，CRC 与签名复验通过。
- 未验证：第二轮 CI 外层 ZIP 时间的实际结果未在 memory 中记录；Windows/MSI、Android/APK、macOS/DMG 需后续四端打包确认。既有 Actions 产物与 GitHub 自身 UTC 运行时间不变。

## 2026-10-14 第二节错峰上课时间（PR #16，`feat/staggered-second-slot`）

- 改动：第二节教室在逸夫教学楼（YF）/思源西楼（SX）时按 10:30–12:20。设置页新增开关「错峰上课时间」（默认开，`AppPreferences.staggeredSecondSlot`）。规则在 `domain/course/StaggeredClassTime.kt`（楼名或 `YF/SX+数字` 教室号；思源楼/思源东楼/威海逸夫楼不算；实验/考试不参与）。
- 精确时间覆盖：课程详情（含“（错峰）”）、按日列表卡片与整节均错峰时的节次标签、首页“现在/下一节”与日程、iOS 小组件快照 start/end、日历导出。
- 只下移不加节：课表网格色块顶边下移约 1/8 格（≤7dp）、底边压到格线；iOS 周视图按 `staggerMinutes` 归回原大节，同样微移。快照新增可选字段 `staggerMinutes`，旧小组件忽略。
- 验证：`:shared:desktopTest` 全过（含新增 `StaggeredClassTimeRenderTest`，合成课表出图于 `shared/build/reports/staggered-class-time/`，浅/深色、整节错峰、混排、关闭开关均人工看过）；iOS 签名模拟器 `xcodebuild` Debug（含小组件 Swift）`BUILD SUCCEEDED`；`:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:shared:compileKotlinIos{SimulatorArm64,Arm64}` 通过；PR CI 全绿。
- 未验证：真实课表里 YF/SX 地点文本格式（按既有 fixture `海淀西校区,思源西楼,SX501` 推断）；模拟器/真机中的设置页开关、首页卡片和 iOS 周视图小组件实际观感。

## 2026-10-14 Android 桌面课表小组件（PR #17 `feat/android-widgets`，经 PR #19 `fix/merge-android-widgets` 补合入 main，1.8.4-Candidate2 / Build 36）

- 改动：临近课程（2×2/4×2）、今日课程（4×2/4×4）、本周课表（4×4），与 iOS 同一份快照与版式规则。展示逻辑在 shared `feature/widget/CourseWidgetModel.kt`（可测，与 Swift 一一对应）；快照写到应用私有目录 `files/course-widget.json`（`CourseWidgetStore.android.kt`），写入后回调 `CourseWidgetUpdater.updateAll`；渲染为原生 RemoteViews（`androidApp/.../kmp/widget/`），不引入 Glance 等新库。
- 版式：以 iOS 尺寸为基准按实际宽高等比缩放字号（0.9–1.25），两栏共用字号，单行按估算宽度缩字；周视图按行高/列宽计算每块可放几行。深浅色走 values-night，类别文字色在 Android 12+ 用资源色；Android 12+ 按桌面上报的每个尺寸各排一份；容器 16dp 圆角（Android 12+ 用系统圆角）。
- 刷新：非唤醒 RTC 闹钟，上课时段逐分钟、其它时间按课程起止且最多 15 分钟；不申请精确闹钟权限。
- 同分支附带 iOS 中号“临近课程”溢出修复：栏标签/课名/地点/时间加 `minimumScaleFactor`，剩余时间窄栏短写“1 小时 15 分”。
- 排版教训：RemoteViews 超出卡片的内容会被直接裁掉，不像 iOS 按行截断；中文字体行高实测约 1.7 倍字号（`line` 常量），估高要偏大；先 `shrinkToFit` 整体缩小保住完整版式，再决定是否丢次要内容（今日课程脚注）；小号“下一节”是核心信息，按“整体缩小 → 长课名压成一行 → 最后才丢它”让步（`planSmall`）。桌面上报高度比实际显示小约 30dp，估高时补回 18dp（`SIZE_SLACK_DP`）；课名只超出可用宽度 15% 以内时缩字单行；XML 与代码里不要各加一份外边距。
- 合并事故：#17 的 base 是 `feat/staggered-second-slot`，该分支在 #17 合并前 33 秒已通过 #16 合入 main，#17 的改动（`1f37b8e`）因此没有进入 main，`debug-1.8.4-Candidate` 的 APK 没有小组件。PR #19 无冲突补合 `1f37b8e`，并把版本改为 1.8.4-Candidate2（Android versionCode/iOS CFBundleVersion 35→36，`AppUpdateChecker.CURRENT_VERSION` 及测试）；打包标签 `debug-1.8.4-Candidate2`（`ea0f760f`）。教训：叠加分支的 PR 合并前先确认 base 仍是 main，或先把 base 改成 main。
- 背景：此前一版 Android 小组件 PR #15 因实现质量不达标被用户关闭，远端分支已删除；#17 为独立实现。
- 验证：`:shared:desktopTest` 全过（新增 `CourseWidgetModelTest`）；`:androidApp:assembleDebug`、`lintDebug`、桌面/Windows/iOS Kotlin 编译通过；iOS 签名模拟器 xcodebuild 成功。Pixel 10 Pro XL 模拟器（API 37）用合成快照实测三种小组件、深浅色、错峰下移、分钟倒计时刷新。Candidate2 debug 包 `adb install -r` 到荣耀 AAK-AN00 与小米 25091RP04C 成功。
- 未验证：Android 12 以下系统；真实登录后由 App 写入快照的链路；iOS 溢出修复的实际观感（只编译）。

## 2026-10-14 取消 PR 触发 iOS IPA 打包（PR #18，`fix/ci-no-pr-ios-package`）

- 改动：`kmp-package.yml` 的 `pull_request` 触发器按 `iosApp/**` 等路径触发，iOS 任务的 `if` 未排除 PR 事件，修改 iOS 相关文件的 PR 也会打 Debug IPA。移除 `pull_request` 触发器；打包改为推 `v*`/`debug-*` 标签或手动 `workflow_dispatch`。PR 检查只剩 `kmp-security-check`。
- 验证：仅 CI。之后 PR #20 只触发 `kmp-security-check` 的 2 项（Android 编译、iOS 编译与 macOS 测试），没有打包任务。

## 2026-10-14 去掉荣耀 honorcard 标记，修复 MagicOS 找不到小组件（PR #20，`fix/honor-widget-visibility`）

- 现象：带 `com.hihonor.widget.type=honorcard` 的 Candidate2 在荣耀 AAK-AN00（MagicOS 11.0.0.109 / Android 17）上，服务卡片与经典小组件入口都找不到本应用。
- 改动：删除 `AndroidManifest.xml` 三个小组件 receiver 上的 honorcard meta-data，只保留标准 AppWidget。
- 原因/决策：荣耀卡片除该标记外，还需在荣耀开发者平台「智慧服务」登记服务（签合作协议、包名与 versionCode/minSdk、SHA256 证书指纹、各规格 4 倍截图、AppWidgetProvider 类名、测试名单与审核）。荣耀文档称该标记不影响原有显示，但实测未登记时 MagicOS 会把小组件整体隐藏。用户决定不接入荣耀服务卡片，走标准小组件；后续只视情况优化 Android 小组件显示。若将来接入，审核要求还包括：系统裁圆角、不用透明背景、安全边距 ≥12dp、文字用 dp、列表按压反馈（浅色 5% 黑/深色 10% 白）、深色背景 `#262626`、未登录/加载/无网兜底、点击直达落地页。
- 验证：`./gradlew :androidApp:assembleDebug` 成功；`aapt2 dump xmltree` 确认 APK 无 hihonor、三个 provider 仍在；荣耀 `adb install -r` 后 `dumpsys appwidget` 识别三个 provider，用户确认桌面经典小组件列表可见；小米 25091RP04C（Android 16）同样识别。PR CI：Android 编译通过；用户合并时 iOS 编译与 macOS 测试仍在运行（结果未记录）。
- 未验证：荣耀上添加后的实际渲染、尺寸与刷新；折叠屏尺寸。


## 2026-10-14 Agent A–E 接受与本地 Alpha 部署（PR #21/#22/#24/#25/#26，1.8.5-AgentAlpha / Build 38）

- 合并事实：用户已接受全部 PR。#21 合入 main，#22 → feat/ai-agent-cli，#24 → feat/ai-agent-skill，#25 → feat/ai-agent-sync，#26 → feat/ai-agent-citel；不是五个全部进入 main。现由 feat/ai-agent-dev 汇总完整代码及这些合并记录，并纳入独立 #23 零点截止修复。
- 下列为实施与部署时的验证记录；其中“未提交/未合入/待审核”和旧分支名描述当时状态，现已由上述事实及 memory.md 的最新摘要取代。

- 本地 Agent Alpha 更新（2026-10-14）：基于 `feat/ai-agent` Candidate3，squash 整合 `feat/ai-agent-uninstall` A–E；保留原有 1.8.4 引导行为。统一为 `1.8.5-AgentAlpha` / Build 38；构建、/Applications 可恢复替换和新版 Skill 安装验证通过。不提交、不推送、不发布 Release。
  - 验证：完整 Gradle 矩阵含 `:shared:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :shared:compileKotlinIosSimulatorArm64 :shared:compileKotlinIosArm64 :desktopApp:packageDmg` 成功；890 测试零失败。签名 arm64 模拟器 xcodebuild `BUILD SUCCEEDED`。打包/安装 App 的 codesign --verify --deep --strict 通过，数值版本 1.8.5 / Build 38。
  - 安装验证：新 `/Applications/交大自由行 KMP.app` 已启动，安装版 `agent status --json` 退出 0，version=1.8.5-AgentAlpha，缓存读取成功；经 `~/.local/bin/bjtu help` 调用退出 0，含 CITEL show/export、cache update、uninstall-app。
  - Skill：新版安装器安装 `~/.agents/skills/bjtuss`（Claude 根目录共享同一软链接）；旧 `.agents/.claude` 下 `bjtu-self-service` 均不存在。Skill 内版本和全文/卸载命令已更新；安装版 doctor 退出 0，显示已安装 1.8.5-AgentAlpha、Claude 共用、缓存可读。未清账号、缓存或钥匙串；独立 Keychain 测试已随 desktopTest 通过。
  - 回退：旧 App 备份在 `.artifacts/app-backups/2026-10-14-211010/交大自由行 KMP.app`；测试/构建记录在 `.artifacts/agent-alpha-*`。未运行新版本的真实完整卸载、未安装 Android/iOS/Windows 包。

- AI Agent 接入（Skill + CLI，不做 MCP）：计划见 `docs/agent/ai-agent-plan.md`，Spike 记录见 `docs/agent/spike-2026-10-14.md`。PR A 在 `feat/ai-agent-cli`（从 main 开出，cherry-pick 自 `feat/ai-agent`；后者基于未合入的 `release/1.8.4`，保留不动）。
  - PR A 内容：`<App> agent <命令> [--json]`，macOS 和 Windows 一样，提供 `status`、`calendar`、`courses`、`homework`、`exams`、`grades`、`citel` 和 `cache read`。
    - `calendar` 聚合课程（含错峰）、物理实验、演示实验、考试，以及三个来源作业的开放/折扣/截止。
    - `homework` 聚合课程平台、物理在线、CITEL；物理实验课按约课结果过滤，标题去掉序号和“（难度系数…）”后匹配，未约的实验默认隐藏。
    - 成绩默认不开放（开关 `agent.scope.grades`）；学号脱敏；参数先于缓存读取校验。
    - 缓存只读打开，不新建密钥、不迁移、不删库，schema 版本不符时提示先打开 App。
    - App 新增写入 `academic_weeks_v1`，CLI 离线换算日期用；没有它时按当前周推算，并标 `inferred`。
  - 已验证：`:shared:desktopTest` 全过（新增 22 项）；四端编译通过；打包后的 macOS 启动器在临时 HOME 下跑 help/status/参数错误；Windows CI 冒烟测试全绿（GUI exe 经重定向句柄输出，DPAPI 正常）。
  - 真实数据已验证（2026-10-14）：把 `feat/ai-agent` 打包成 1.8.4-Candidate3 替换了 `/Applications` 里的 1.8.3（旧版在废纸篓）。用户打开新版、在钥匙串里允许后，用安装版启动器跑 `status`、`calendar --week`、`homework --pending` 都没再弹窗。错峰时间正确；物理实验 16 项里只留下约上的 4 项（含“超声专题”“声源定位的GPS模拟”），12 项没约的都过滤掉了；校历缓存已写入（日期不再是推算）。
  - 用户决定（2026-10-14）：零点截止与首页一致，归到前一天 24:00，JSON 给出 `agendaDate`、`midnightDeadline` 和 `notes` 提醒 agent；筛选交给 agent 自己做，默认不再套用 App 作业页的筛选（`--app-filter` 可以显式套用），提供 `--source`、`--course`、`--kind`，并输出 `availableFilters`；`--all` 只表示连同没约的实验一起列出。
  - 未验证：零点截止和筛选这次改动还没在真实数据上跑（安装版是改动前打的包）；App 首页和作业页还没用上“未约实验”过滤。
  - 本轮本地打包已将 macOS `packageBuildVersion` 与四端 Build 统一为 38。
  - PR B（`feat/ai-agent-skill`，叠在 PR A 上）：设置页“AI 助手”卡片，只在桌面端显示。功能有：一键安装、重新安装、移除；“允许读取成绩”开关（`AppPreferences.agentGradesAllowed`，默认关）；一句可复制的话，粘贴给 agent 即可用。命令行新增 `agent install [--no-claude]`、`uninstall`、`doctor`。
    - 安装位置：Skill 当前写到 `~/.agents/skills/bjtuss/SKILL.md`，旧 `bjtu-self-service` 仅清理带标记的本 App 文件。启动脚本在 macOS 是 `~/.local/bin/bjtu`，在 Windows 是 `%LOCALAPPDATA%\BJTUselfServiceKMP\bin\bjtu.cmd`，按系统代码页写；Skill 里写的是脚本的绝对路径，所以不用改 PATH。
    - 只动自己写的文件：脚本里带标记注释，Skill 目录里带标记文件。目标位置已有别人的同名文件时拒绝覆盖，卸载也只删带标记的。
    - Claude Code：`~/.claude/skills` 本身就是指向 `~/.agents/skills` 的软链接时不再另建；是普通目录时建软链接（Windows 建不了就复制一份）；同名位置被占用时不动。
    - 已验证：`:shared:desktopTest` 853 项全过（安装器 8 项都在临时 HOME 里跑，包括真的执行生成的脚本、检查参数转发）；四端编译通过。Windows CI 补了 install → 经 `bjtu.cmd` 调用 → uninstall 的检查。
    - 已验证（2026-10-14）：打包替换本机 App 后，用户在设置页一键安装成功，卡片深浅色都正常；用户新开 Codex 会话贴那句话，Codex 自己找到 `~/.agents/skills` 下的 Skill，调用了命令，正确答出本周课表、零点截止（按前一天 24 点说）、物理实验只算约上的 4 项、缓存时间。“允许读取成绩”是用户自己打开的。
    - 追加（同一 PR）：Skill 改名为 `bjtuss`（安装时清掉带标记的旧目录 `bjtu-self-service`）。课表、作业、考试、成绩同步成功后写 `synced_at_v1.<source>`（仓库的 `onSynced` 回调）；输出顶层加 `freshness`（超过 4 小时的进 `stale`，没有记录的进 `unknown`），Markdown 顶部加提示；Skill 规定 `stale` 不为空时先问用户要不要刷新。CITEL 输出加 `judgeStatus`，避免把“交了但没全对”说成“没交”。
  - App 零点截止显示的独立 PR #23 尚未合入；本轮 Alpha 保持已有 App 界面显示机制，CLI 的归日说明已包含。
  - PR C（`feat/ai-agent-sync`，叠在 PR B 上）：`cache update [grades,courses,homework,exams]`，用 App 记住的账号后台登录并刷新，顺序与 App 启动同步一致：成绩 → 课表（含校历和当前周）→ 作业 → 考试。
    - 复用仓库、`onSynced` 和首页变动记录，所以 App 的“变动记录”不会漏掉命令行同步进来的变化。登录流程与 `SchoolSessionRecovery` 相同，但保留失败原因。
    - 安全：
      - App 运行时持有 `app-running.lock`。命令行拿不到这把锁就退出码 6，让用户在 App 里刷新，避免两边各登录一次互相顶掉会话。
      - 写库前先拿锁；不建表、不迁移、不删库。
      - 只读“记住的密码”：不调用会清除凭据的 `AccountSecurityCoordinator.restore()`。记住的账号与缓存账号不一致时拒绝。
    - 退出码：3 登录失败，4 部分失败，6 App 在运行。Skill 规定：数据超过 4 小时时先问用户；同意后 App 关着就跑 `cache update`，App 开着就请用户在 App 里刷新；物理在线、CITEL 等只能在 App 里刷新。
    - 已验证：`:shared:desktopTest` 865 项全过（本轮新增参数拒绝、失败后释放锁与缓存保留回归）（编排、锁、四道关卡，其中包括“未记住密码时绝不清除凭据”）；四端编译通过。
    - 2026-10-14 追加验证：`:shared:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :shared:compileKotlinIosSimulatorArm64 :shared:compileKotlinIosArm64 :desktopApp:createDistributable` 成功；865 测试零失败。打包源码启动器真实 `agent cache update --json` 退出 0，login=ok，grades/courses/homework/exams 全 ok，academicCalendar=updated；未替换 /Applications 安装版；随后 status 的 freshness.stale 与 unknown 均为空。
    - 未验证：Windows 端验证码模型在 CLI 路径下加载；Windows 真实网络刷新。
  - PR D #25（`feat/ai-agent-citel`，基于 #24）：按需获取编程题全文与公开/结果页用例，写入加密 `citel.problem.<模块id>`（校验 CITEL 用户名，切换账号不复用旧题面）。普通同步/打开详情不下载 I/O；详情页可获取、复制、保存 Markdown、导出文件夹；聚合作业导出带缓存全文。CLI `citel show <id> [--fetch] [--json]` / `citel export <id> --out <新目录> [--fetch]`，默认离线，联网前拿 App 锁；导出暂存后移动，拒绝覆盖已有目录。
    - 2026-10-14 CDP 复核：题目页 4 行 ×5 格，结果页 6 行 ×13 格，I/O text/plain UTF-8 CRLF；结果页链接无 showasplaintext class，按 href 提取；以 a/test/type 匹配公开用例身份，避免 download 参数导致重复。
    - 验证：`:shared:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :shared:compileKotlinIosSimulatorArm64 :shared:compileKotlinIosArm64 :desktopApp:createDistributable` 成功，879 测试零失败；签名 arm64 模拟器 xcodebuild `BUILD SUCCEEDED`。fixture 渲染浅/深色、大字体、缓存详情已看图。
    - 打包启动器真实 `citel show 9265 --fetch --json` 退出 0：6 用例（4 公开，2 结果页），输入/期望输出完整；离线 show/export 退出 0，13 文件（problem.md + 6 对 I/O），逐文件字节与缓存一致。产物仅在忽略目录 `.artifacts/agent-d-real-export`。
    - Mac fixture UI 在 E 的 `--agent-ui-smoke` 中实际点击获取全文、复制反馈，窄宽/深浅色正常；源码测试包与安装版使用不同 Bundle ID，测试结束已退出。
    - 未验证：四端原生保存面板、iOS 实际详情页操作；Windows 实机 CITEL 登录；题面图片仍保留原链接，不离线下载 assets。
  - PR E #26（`feat/ai-agent-uninstall`，基于 D #25）：Mac `agent uninstall-app [--yes]` 默认无副作用预览，执行前检查 App 包与锁，清理缓存目录、自己的 Preferences 节点、所有本 App Keychain 服务与管理的 Skill/脚本，最后原生 Trash API 移 App 到废纸篓。设置页共用清理器，新增卸载前清理；运行中保留空数据库和其加密密钥，避免破坏仍打开的 SQLite，下次退出 App 后用 CLI 完成删除。
    - 验证：四端构建与 macOS createDistributable 成功，889 单测零失败（清理器 8 项：临时 HOME 删除、独立 Keychain 服务所有账号删除、偏好兄弟节点/共享 plist 保留、App 锁/未知包阻断、符号链接、部分失败保留 App、实时空库保留、临时 App 原生 Trash 往返恢复）。真实机仅运行 dry-run，输出在 `.artifacts/agent-e-dry-run.md`。
    - Computer Use：纯内存 fixture 源码测试页验证获取/复制、卸载前确认/取消、窄宽与深浅色；测试进程已退出，安装版未关闭或替换。额外设置入口 2 测试通过；签名 arm64 模拟器 xcodebuild `BUILD SUCCEEDED`。
    - 未验证：真实 App 完整卸载、真实设置清理后的重登录（按规则不删除真实用户数据）；iOS 实际详情交互、各端原生保存面板；Windows 不提供卸载清理。


## 2026-10-14 分支收口（feat/ai-agent-dev，main 基线调整待确认）

- 新建并推送 `feat/ai-agent-dev`，完整保存本机 Alpha 整合、Candidate3 发布引导、Agent A–E 及接受后的合并提交，并纳入独立 #23。保留 Git 历史，不改写远端历史。
- 逐个验证祖先关系后删除 12 个旧本地分支及 9 个 mine 远端分支；只保留 main 和 dev。上游 origin 与历史标签未动。所有旧引用已保存到忽略目录 `.artifacts/branch-cleanup-2026-10-14/before-cleanup.bundle`，bundle verify 通过。
- 本地 main 先与 mine/main@8e9e4152 对齐；Candidate3 范围待用户明确（完整代码基线或仅版本号），没有擅自回退已合入功能。
- 验证：multiplatform 下 `./gradlew :shared:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :shared:compileKotlinIosSimulatorArm64 :shared:compileKotlinIosArm64` 成功，895 测试零失败/零跳过；日志在 `.artifacts/branch-cleanup-2026-10-14/dev-validation.log`。
- 未验证：本轮仅源码分支整理，未替换已安装 1.8.5-AgentAlpha，也未重新实机验证 #23 界面。


## 2026-10-14 main 恢复 Candidate3 完整基线（1.8.4-Candidate3 / Build 37）

- 用户明确选择完整代码基线。main 恢复到 `debug-1.8.4-Candidate3@adaf5e75`，通过新的提交保留原 main@8e9e4152 及 Candidate3 的历史，不 force-push，不改旧标签。Agent A–E、#23 零点截止修复和本机 Alpha 整合由 dev 保存。
- 唯一代码差异：Candidate3 标签的 macOS packageBuildVersion 遗留为 35，校正为 37，与 Android versionCode、iOS 宿主和小组件 CFBundleVersion 一致；文字版本均为 1.8.4-Candidate3，macOS/Windows 数值版本 1.8.4。其余与标签的差异仅 memory/history 的状态更新。
- 验证：multiplatform 下 `./gradlew :shared:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :shared:compileKotlinIosSimulatorArm64 :shared:compileKotlinIosArm64` BUILD SUCCESSFUL，822 测试零失败/零跳过。
- iOS：JBR Java 21，`xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Debug -sdk iphonesimulator -destination platform=iOS\ Simulator,id=6857828A-CCEA-47D0-B26A-93462734DD91 -derivedDataPath ../.artifacts/agent-d-ios CODE_SIGNING_ALLOWED=YES CODE_SIGNING_REQUIRED=YES DEVELOPMENT_TEAM=34S53DC6T6 ONLY_ACTIVE_ARCH=YES build` BUILD SUCCEEDED；产物宿主/小组件版本与签名复验。日志在 `.artifacts/branch-cleanup-2026-10-14/main-{validation,ios}.log`。
- 未验证：本轮没有重新安装或交互验证 Candidate3；/Applications 仍为此前验证的 1.8.5-AgentAlpha / Build 38，未重新打包替换、未发布 Release。


## 2026-10-14 dev 同步 Candidate3 主线历史（feat/ai-agent-dev，1.8.5-AgentAlpha / Build 38）

- main@53bf642a 已正常推送到 mine，并纳入 dev 祖先。此历史合并保留 dev 的完整 Alpha 源码，避免主线基线恢复提交删除 dev 的 Agent 内容；源码逐文件与原 dev@839143b8 比对一致，差异仅三份状态文档。后续 dev 对 main 的 PR 会包含完整 Agent A–E、独立 #23 和 Alpha 版本改动。
- 验证：main 本地/远端一致、祖先关系及版本清单检查通过；dev 源码未变，沿用上一轮 895 测试零失败和四端编译结果。未重新实机验证，安装版保持 Alpha。


## 2026-10-19 零点截止补齐与老师附件扩展名修复（PR #28，fix/deadline-24-attachment-ext → feat/ai-agent-dev）

- 改动：物理在线原文日期与时刻之间带星期（如 `2026年10月24日 Saturday 00:00`）时也按前一天 24:00 显示，开放时间同样格式化（`DeadlineText`、`PhyVlabScreen`）；CITEL 题目 Markdown 截止改用 `formatDeadlineEpoch`；首页变化记录用显示后的“24:00”文字也能匹配回原作业（`HomeChange`）。课程平台老师附件 `picList.file_name` 不带扩展名时从存储路径补回，路径也没有时下载阶段按 Content-Type 补（`HomeworkJsonParser`、`HomeworkRemoteDataSource`、`Homework`）。
- 原因/决策：#23 的零点截止规则漏了这几处；附件行为对齐原 Android 版。只改显示文字，倒计时、过期判断与排序仍按真实时刻。
- 验证：新增/扩充 `DeadlineTextTest`、`HomeworkJsonParserTest`、`HomeChangeFieldTest`；当时本地 Gradle 被 Maven Central 429 限流，仅 PR CI 验证。2026-10-20 在 #29 分支（含本改动）本地 `:shared:desktopTest` 等四端矩阵通过，906 测试零失败。
- 未验证：真实物理在线页面原文格式、真实附件下载后的文件名（需真机/桌面点验）。

## 2026-10-20 MIS 改接统一身份认证 SSO，物理在线改用独立账号（PR #29，fix/mis-sso-auth → feat/ai-agent-dev）

- 改动：MIS 入口 `/home/` → `/auth/nsso/` → `sso.bjtu.edu.cn/o/authorize/`，解析 `#loginForm` 隐藏字段（flowId/state 等）与 `ssoConfig.sm2.publicKey`；密码按页面 sm-crypto 格式（C1C3C2、无 04、base64）加密后 POST `/sso/login`，只在 SSO/MIS HTTPS 内跟随回调（`auth/SchoolLoginProtocol.kt`、`auth/SsoSm2.kt`）。默认免验证码；回显 `var error` 为 411xx 时取 `/api/captcha/getCaptcha` 字母验证码走手动输入，40400 直接提示“学号或密码错误”且不重试（`AutomaticLoginCoordinator`、`LoginScreen`）。注销改为 MIS `slogout` + SSO `logout`，不跟随到明文 http。物理在线改为 Moodle 原生登录（`PhyVlabSessionProtocol`），新增 `PhyVlabAccountModel` 与“物理在线账号设置”页，凭据进四端系统安全存储，保存前真实登录校验；删除 CAS 恢复链路 `PhyVlabSessionRecovery`。
- 原因/决策：学校 MIS 认证从 cas 换为 sso，旧 CAS 登录与物理在线 OAuth（仍指向已下线 CAS）均失效。commonMain 无大数库，SM3/SM2 自写并用页面自带 sm2.min.js 生成的夹具交叉验证。SSO 字母验证码不交给算式识别模型。修正跳转解析 `takeFrom` 会把旧查询拼进下一跳的问题。
- 验证：`./gradlew :shared:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :shared:compileKotlinIosSimulatorArm64 :shared:compileKotlinIosArm64` BUILD SUCCESSFUL，906 测试零失败。签名模拟器 xcodebuild（iPhone 17 Pro，Debug）BUILD SUCCEEDED；实机：已存凭据静默 SSO 登录，成绩/课表/考试/演示实验同步完成；物理在线账号保存时真实登录通过、同步完成，杀进程重启后钥匙串恢复仍成功。协议取证用 CDP（浏览器登录抓包）与 curl 假账号探测错误回显。
- 未验证：SSO 要求验证码的手动流程未在真实服务器触发；Android/macOS/Windows 未实机运行；SSO 注销真实效果未确认。智慧教学（module 28）仍被学校跳到已下线 `cas.bjtu.edu.cn/o/authorize`（浏览器同样 404），未处理。

## 2026-10-20 紧急修复预发布 1.8.5-EmergencyFix1（PR #30，fix/mis-sso-auth → feat/ai-agent-dev，标签 `v1.8.5-EmergencyFix1`）

- 改动：新增“1.8.5 紧急修复说明”弹窗（MIS 新认证已适配、教务功能正常、课程平台作业/课件暂不可用、物理在线改独立账号、新验证码方式待验证、AI-Agent 仍在开发），其后是独立的“物理在线已自动关闭”弹窗；两者复用 `TimedGuideDialog`（3 秒后可确认、只显示一次），排在 1.8.3/1.8.4 引导之前（`ReleaseGuideDialog.kt`、`AuthenticatedAppShell.kt`）。`CacheStore.prepareRedesignPreferences` 一次性迁移：物理在线开着就关闭（`autoSyncPhyVlab`/`showPhyVlabInBottomNav`），老安装（已有 `redesign_navigation_migrated`）记 `phyvlab_account_notice_pending`，新安装静默关闭；保存独立账号后沿用 #29 自动重新打开。版本 `1.8.5-EmergencyFix1` / Build 39（清单全部文件）。`kmp-package` 发布任务对含 `EmergencyFix` 的标签发 pre-release、标题“紧急修复”。发布说明 `docs/releases/v1.8.5-EmergencyFix1.md`。
- 原因/决策：学校 10 月 20 日切换 MIS 认证，需尽快发可登录版本；用户实测发现升级后物理在线开关仍开着却无法同步，要求自动关闭并单独提示。
- 验证：本地 Gradle 无法解析插件（会话网络问题），全部仅 CI 验证：`kmp-security-check` run #104（dc07d31）、#105（f24128b，含新迁移测试）均成功；workflow_dispatch 测试包 run #71、#72 四端成功，用户实测后通过。发版 run #73 首次 Android 依赖下载 `SocketTimeoutException`，重跑失败任务后成功，Release 于 00:36 UTC 发布为 pre-release，四个产物（APK/IPA/DMG/MSI）齐全。会话内推标签与打标签被代理/权限拒绝，标签由用户推送。
- 未验证：弹窗未经模拟器截图核对浅/深色与文字放大；物理在线迁移只在用户实机走过一次；SSO 验证码流程仍未在真实服务器触发；课程平台仍不可用（学校侧）。

## 2026-10-20 最新代码统一到 main 与分支清理（1.8.5-EmergencyFix1 / Build 39）

- 用户要求将最新版本全部纳入 main，并删除本地和 mine 多余分支。main 合并 mine/fix/mis-sso-auth@031d049b（包含 feat/ai-agent-dev@dca1ce83、Agent A–E、PR #28/#29/#30）；保留原 main@6a72b1c4 完整历史，不重写历史。7 处版本冲突统一采用最新紧急修复分支的原文件，源码与 031d049b 一致。
- 清理范围：本地 feat/ai-agent-dev、fix/mis-sso-auth；mine 的 feat/ai-agent-dev、fix/mis-sso-auth、fix/deadline-24-attachment-ext、release/v1.8.4-KMP-version，删除前逐一确认提交已在 main 祖先中。上游 origin 和所有标签保留。清理前 Git bundle 与本地文档补丁保存在忽略目录 `.artifacts/branch-cleanup-20261020/`。
- 本地凭据：MisSecret.env 保存 5 组 dotenv 凭据（10 个键，0600），MisSecret.md 仅含键名索引；Python 内存解析往返核对值一致，Git 忽略两文件。仅提交 .gitignore 规则，不提交凭据或索引。
- 验证：git diff --check；合并后的应用源码与 031d049b 逐文件一致（仅 .gitignore、memory.md、history_full.md 有差异），沿用既有验证结果；本次不新增业务逻辑、不重跑构建、不安装或实机验证。分支推送后核对本地 main 与 mine/main 一致、各旧分支提交均可从 main 到达。

## 2026-10-20 变动弹窗统一与利好变更标绿（PR #31，`claude/iphone-ui-fixes-bmlf9p`）

- 改动：成绩变动弹窗改用与首页“某某有更新”共用的 `ChangeRecordsSheet`（`HomeScreen.kt`），标题“成绩有更新”，iOS 半屏可拉高、主操作“前往成绩”，Android/桌面为底部 sheet；iOS 变动弹层正文从标题栏下方开始滚动，滚动区外留白 12dp（首版 64dp 实机偏高后收窄）；新增 `HomeChangeField.isFavorableChange()`（`HomeChange.kt`），作业“未提交→已提交”、截止时间延后的字段行用“已提交”胶囊同色绿底。
- 原因/决策：成绩变动弹窗从未删除，只是旧样式（`GradeScreenModel.refresh()` 联网结果与缓存不同就弹）；当日 4 条“删除”系学校教务系统网页同样缺失若干 2025-2026-1 成绩，属学校侧，不改代码。iOS 26 玻璃按钮比导航栏底边低约 8pt，原留白在滚动区内导致内容滑到按钮下。
- 验证：本地 Gradle 被 Maven Central 429 限流，仅 CI 验证：`kmp-security-check` 两次提交均通过；workflow_dispatch 打包 run 39413535742、39426847208 四端成功；用户真机确认绿色标记，并据截图把留白由 64dp 改为 12dp。新增 `HomeChangeFieldTest.submittedAndPostponedDeadlineAreFavorable`。
- 未验证：12dp 版本未见真机截图；未在模拟器检查深色与文字放大；Android/桌面的成绩弹窗新样式未实机查看。

## 2026-10-20 华为桌面课表小组件尺寸兜底（PR #32，`claude/huawei-widget-size`）

- 改动：HarmonyOS 4.2 用户反馈周视图大卡片地点被截断、今日课程只显示一条。推断桌面不报 Android 12 尺寸列表，旧代码落到写死兜底（周视图按 350×360 排、今日课程系统挑最小的 350×170 中号）。改为依次取尺寸列表 → MIN/MAX 四个值 → 按屏幕宽估算，并以 `CourseWidget` 标签在 logcat 记录上报来源与尺寸（`CourseWidgetProviders.kt`）。
- 原因/决策：华为桌面不提供 `OPTION_APPWIDGET_SIZES` 时不能退回固定尺寸。
- 验证：本地 Gradle 被 429 限流，仅 CI 验证。
- 未验证：未在华为设备实测，尺寸来源推断待用户装包后看 logcat 确认。

## 2026-10-20 教务系统不可达时自动登录闪退修复（PR #33，`fix/auto-login-aa-link-crash`，合并提交 909aa24b）

- 现象：华为 HBN-AL10（HarmonyOS 4.2 / Android 12，装 `1.8.5-EmergencyFix2`）每次打开约 15 秒后闪退。adb crash 缓冲区 14 次同一堆栈：`SchoolNetworkException` ← `ConnectException: aa.bjtu.edu.cn:443 ECONNREFUSED`，在主线程 `LaunchedEffectImpl` 中未捕获。当时 Mac 同样连不上 aa、MIS 可达，属学校侧临时故障；iOS 模拟器旧版 `1.8.5-AgentAlpha` 同条件下 SIGABRT 复现，与设备品牌无关。
- 原因：冷启动静默自动登录 `performAutomaticLogin` 只用 try 包住 MIS 登录，随后 `finishLogin` → `SchoolLoginProtocol.linkAcademicSystem()` 的网络异常直接抛出；该写法自 KMP 迁移（55ebd24b，2026-08-03）即存在。登录页手动点“登录”走同一函数，同样会崩。
- 改动：`linkAcademicSystem()` 网络异常返回 false、`CancellationException` 仍抛出，自动登录、`SchoolSessionRecovery`、`AgentSync` 三处调用方同时受益。按用户要求，教务关联失败不再阻止登录：`finishLogin` 照常进入主界面，课表/成绩/考试保留缓存并在同步详情就地显示“本轮同步失败”，之后刷新经 `SchoolSessionRecovery` 重新关联。曾试加“教务系统暂时无法连接”弹窗，与升级说明、物理在线关闭弹窗叠加，已撤掉。`SchoolLoginProtocolTest` 新增拒绝连接、MIS 模块请求失败、取消传播 3 个用例。
- 验证：`./gradlew :shared:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :shared:compileKotlinIosSimulatorArm64` BUILD SUCCESSFUL，合入 #31/#32 后 932 测试零失败；签名模拟器 xcodebuild（iPhone 17 Pro，Debug）BUILD SUCCEEDED。iOS 模拟器：教务真实断开时进入主界面且手动登录就地报错不崩；教务恢复后用临时传输层拦截 aa（未提交、已撤销）验证最终版，主界面正常、同步详情仅成绩/课程表与校历周数/考试安排失败、进程持续存活；教务正常时同步全部完成。原始崩溃日志在 `.artifacts/crash-HBN/`。
- 未验证：华为实机未安装新包复测；macOS/Windows 仅编译；`AgentSync.login` 关联失败仍返回 `Network`（未改为放行），按需再议。

## 2026-10-21 Android 原生导航会话交接修复（PR #34，合并提交 eff3629）

- 改动：会话登记按根宿主令牌隔离，旧 Activity 的延迟清理不能覆盖新宿主；发布回调固定；Android 点击原生入口时重新交接当前会话并直接跳转，移除对壳层协程延迟调度的依赖。debug `NativeNavigation` 仅记录路由与会话是否存在。
- 原因：HarmonyOS 4.2 / AOSP 12 录屏中多个页面入口无跳转，但校园网/校园卡弹窗仍能打开；详情 Activity 缺少会话时会立即 finish，会话桥的全局清理存在旧宿主覆盖新宿主的风险。尚不能证明这是录屏的唯一根因。
- 验证：修复分支 `./gradlew :shared:desktopTest --no-configuration-cache`，936 项全部通过；新增 4 项会话交接测试在隔离工程通过，以旧无条件清理语义对照时 2 项保护测试失败。代码提交 c6eb350 的 Android CI 编译通过。Package run 39522324933 使用独立提交 935d5ba。
- 未验证：未在华为真机复现或验收；未改版本号、未发 Release。PR #35 的 iOS 弹层修复仍独立待合并。

## 2026-10-21 PR #35 合并状态收口

- 用户已合并 PR #35，最新 main 为 `f454d3a5cf15`，包含 PR #34；下列是合并前工作记忆移入的原记录，其中“待合并/独立”描述保留为当时状态，当前以本条合并事实为准。
- 本次只核对 Git 历史并整理记录，没有新增源码修改、复跑构建或声称完成 iPhone 实测。

- iOS 课程详情关闭后卡片无响应（PR #35，`fix/ios-sheet-dismissal`）：用户确认首次详情通过右上角关闭按钮收起；6 秒录屏中课程卡片仍有按压反馈，课表/周数弹层可正常开关，未证明主线程整体卡死。原生弹层宿主被所有 `AppleSheet` 共用，内容、关闭回调和动画状态存在串用风险。
  - 修复：每个 `AppleSheet` 组合通过 `createPresentation()` 持有独立 iOS 呈现对象；旧组合的释放/关闭动画不能清空后一个弹层。原生 dismissal delegate 绑定具体控制器，忽略过期回调，并在发起 present 前绑定 delegate。
  - 验证：真实 `AppleSheet` + 可延迟关闭完成的测试宿主，3 项离屏集成测试通过（重叠弹层独立释放、关闭后快速重开、重组保留呈现对象并更新回调）；`./gradlew :shared:desktopTest --no-configuration-cache` 完整共享测试 935 项全部通过（含新增 3 项）。Linux 无 Xcode/iOS 模拟器，原生编译与 iOS 测试交给 PR CI，未做 iPhone 实机复测，未修改版本号或发版。
- PR #34 已由用户合入 main（eff3629），完成细节移入 `history_full.md`。本次将 main 合入 #35，只解决 `memory.md` 冲突，保留两项修复的源码原样。
- Package 记录：PR #34 的 `935d5ba` → run `39522324933`；PR #35 原独立提交 `5430eb8` → run `39522327270`。两次打包均已成功，使用各自原提交；当前 #35 合入 main 后的提交包含两项修复，未额外触发打包；未改版本或创建 Release。

## 2026-10-21 Agent Remote 计划 PR 1–4（PR #36 → `agent-remote`，合并提交 8d36c82）

- 改动（每个计划 PR 一个提交，按序）：
  - PR 1 `de9917e`：`shared/.../sync/` 公共全量刷新服务 `AppRefreshCoordinator`（逐源 success/failed/skipped/needs_user_action 与真实同步时间；同源合并、重叠补齐、会话恢复整批合并、单源超时、关闭取消）；`AppDataGraph` 把 Compose 内的 Repository/ScreenModel 装配移到普通 Kotlin；App 全局刷新改走协调器；邮箱未读探测返回是否成功，首页/邮箱未读/物理实验补记同步时间。
  - PR 2 `a73caf1`：`agent/host/` 本机 IPC（仅 127.0.0.1，令牌写在用户私有端点文件，请求带 ID/截止时间/长度上限/协议版本）；`AppRefreshHost`、`HeadlessRefreshHost`。`cache update` 默认全量（含物理实验、演示实验、CITEL、物理在线），App 开着交给 App，关着无窗口执行，GUI 启动请求交接；新增退出码 7（已交出但无结果）、8（版本不一致），旧版 App 不响应仍为 6；没有缓存时直接返回 2。
  - PR 3 `fd15a12`：`multiplatform/remote-site-template/`（D1 迁移；配对/快照/租约任务/拥有者管理/有界清理；令牌与配对码只存摘要；Node 测试用 node:sqlite 跑真实迁移 SQL）；`agent/remote/RemoteProtocol.kt` 与模板共用虚构 fixtures 做契约测试；CI 新增模板测试作业。
  - PR 4 `0b21027`：`agent/remote/` 常驻调度（默认 1800 秒先刷新再上报、5 秒只领任务；退避加抖动、Retry-After、401 停止；只重传不重刷；任务续租与本地结果记录）；设置页“远程查询（手机）”卡片；Windows 托盘、关窗隐藏、`--background`、开机启动（HKCU Run，默认关）、单实例唤出；令牌只进 DPAPI。
  - 修复 `b008ab4`、`40027ad`：轮询与上报“整份读改写”持久状态互相覆盖，上报尝试时间丢失导致立即再做一次全量刷新（macOS CI 负载下 refreshes=2）；改为同一把锁内只改各自字段，新增交错回归测试（修复前失败）。`b008ab4` 只放宽测试时序，未修到根因。
- 原因/决策：按 `docs/agent/agent-remote-plan.md` 实施；远程同步默认关闭，需配对与上云同意；拥有者接口暂用部署机密 `OWNER_TOKEN`，未配置一律拒绝。用户选择保留修复提交、不改写历史。
- 验证：
  - CI：`de9917e`、`a73caf1`、`fd15a12` 自身运行的检查全部通过；`0b21027`、`b008ab4` 的 iOS compile and macOS security tests 失败（上述竞态）；`40027ad` 四项（Android、iOS/macOS、模板测试、Windows CLI 冒烟与 IPC/远程/DPAPI 单测）全部通过。
  - 本地 Linux：`LC_ALL=C.UTF-8 ./gradlew :shared:desktopTest` 988 项全过；runner 测试在 CPU 2 倍超载下连续 5 次通过；`:shared:compileAndroidMain :androidApp:compileDebugKotlin :desktopApp:compileKotlin :windowsApp:compileKotlinWindows` 通过；模板 `npm test` 14 项全过。
- 未验证：owner-private Site 的平台机器访问（未建任何 Site）；真实学校登录下的无窗口刷新；Windows 真机托盘、窗口隐藏后组合是否持续、开机启动、IPC 交接时序；Ktor 客户端对真实 Site 的连通。
- 环境备注：容器内 `repo.maven.apache.org` 返回 429，用 `~/.gradle/init.d` 改走 Google 镜像（不入库）；不设 `LC_ALL=C.UTF-8` 时 `DesktopAgentIntegrationTest` 因中文路径失败，属环境问题。

## 2026-10-20 独立账号、小组件与课程平台回退（v1.8.5-EmergencyFix2 / Build 40）

- 分支与版本：`android-account-fix`，修复提交 `4046df7`，发布说明提交 `1e159a0`；先推 `debug-1.8.5-EmergencyFix2`，用户测试确认正常后明确授权发布 `v1.8.5-EmergencyFix2`。四端展示版本 1.8.5-EmergencyFix2、构建号 40，桌面安装器数值版本仍为 1.8.5。未合并 main。
- Android 小窗账号入口：`isNativeDetailRoute` 补齐物理在线账号、演示实验账号及演示实验查询路由。宽屏走内部导航，紧凑窗口走 NativeDetailActivity，缺少路由白名单导致页面立即关闭。API 36 隔离模拟器先复现旧问题，再验证四入口均可输入、物理在线与演示实验真实登录保存；浅深色、130% 字体、窗口变化已检查。新增路由测试 3 项通过。
- 首页数据变动：CITEL、物理实验、演示实验成功写缓存后记录新增/修改/删除，覆盖列表、评测/文件保存、实验周数覆盖与配置查询；首次同步和账号切换建立基线（含首次同步前重启），失败或未变化不报警，记录可进入对应功能。新增 6 项模型/记录集成测试及 1 项 Compose 渲染测试，浅深色与放大字体合成图已检查。
- Android 小组件：七类课程使用各自原生彩色 drawable（普通行、紧凑行、竖条），避免桌面对同一白色图形动态着色；清除旧滤镜并始终设置透明度，修正 alpha=255 时不恢复旧透明度的确定缺陷；旧快照非标准颜色保留兼容分支。API 36 RemoteViews 序列化、apply/reapply 共 104 像素检查零错误；Pixel Launcher 添加组件、调尺寸、切浅深色、刷新三次颜色正常。相关 16 项测试及 Android Lint 通过（0 错误，100 既有警告，新颜色代码无新增问题）。未在 AOSP 复现原始 HyperOS 串色，不宣称已由代理在小米真机根治。
- MIS 课程平台：浏览器实证首页序号 29 对应 module 28、11 对应 module 104；旧直连落到 CAS 空白页。保留原路径优先，失败后经本科服务平台与 `NoMasterJumpPage.aspx?URL=jwcZhjx&FPC=page:jwcZhjx` 建立既有课程会话，作业、课件、当前周复用 `SmartPlatformHandshake.kt`；保留当前周教务兜底。本科 OAuth HTTP 仅升级到已验证 HTTPS，逐跳限定学校主机/端口/路径和既有课程 origin，票据不持久化、不记录。独立 KMP/Ktor 登录后实际回退读取 15 条作业、15 门课程、首课 8 个目录项；新增回退协议测试 10 项，相关回归 48 项及独立真实探针 1 项通过。
- 发布前验证：JDK 21，`gradlew -p multiplatform -I .artifacts/android-account-debug-signing.gradle -I .artifacts/emergencyfix2-checks.gradle :shared:desktopTest :androidApp:assembleDebug :windowsApp:compileKotlinWindows` 成功，JVM 923 项零失败；本地 init 脚本仅排除 5 项已确认依赖 Unix 脚本/Windows 符号链接权限的既有测试。四端版本元数据、暂存范围、凭据扫描、git diff --check 均通过。本地未修改项目签名配置，产物与证据仅在 `.artifacts/`。
- 发布结果：debug run `39373265899` 四端成功；正式 run `39377377937` 的 Android APK、iOS IPA、macOS DMG、Windows MSI 与 GitHub Release job 全部 success。2026-10-20 14:15（北京时间）复查四附件 uploaded 且非空，正文与 `docs/releases/v1.8.5-EmergencyFix2.md` 一致；按授权改为非 prerelease Latest，并通过 releases/latest 再次确认。本次 Release 包含 Fix 1 全部说明与 Fix 2 新条目。链接 https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/releases/tag/v1.8.5-EmergencyFix2 。跟进自动化 `emergencyfix2` 已停用。
- 验证边界：用户已确认测试正常，未进一步限定测试设备和操作覆盖；代理未执行本轮 Apple 真机安装/Keychain 测试、真实作业提交、文件上传或附件下载，也未制造学校真实数据变更。iOS 原生业务文件未修改，仅同步版本元数据；shared 网络与首页逻辑四端生效。正式打包成功不等于真机各操作全部验证。

## 2026-10-20 全部分支历史合入用户仓库 main

- 用户授权将分支全部合入自己的 main。先快进到远端 `daf7824`，再以 `2ec0866` 合并 `android-account-fix@1e159a0`，以 `b083953` 合并本地保留的 `origin/claude/project-thread-a8br6t@5b165e4`；均无冲突。其他本地/远端跟踪分支均已包含在 main。保留 main 的 macOS 安装命令修正。
- 已明确推送到 `https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed.git` 的 main；fetch 后本地 HEAD 与 origin/main 均为 `b083953`。实际 origin 指向用户仓库，与 AGENTS.md 的旧命名不同；未修改远端配置，未向上游推送。上游 PR #38 经 API 核对为 CLOSED、mergedAt=null，来源为用户 fork。
- 验证：全部 refs/heads 和 refs/remotes/origin 逐一执行 `git merge-base --is-ancestor <ref> HEAD` 成功；`git diff --exit-code android-account-fix HEAD -- multiplatform docs/releases` 成功，应用源码与已发布/四端打包成功的 Fix 2 一致；`git diff --check` 通过。本轮未重新构建、安装或实机验证。
- 备份：`.artifacts/branch-merge-20261020/before-merge.bundle` 与 `local-changes.patch`；合并前暂存并在合并后恢复原有三份未提交文件，本地修复分支保留。未重新创建已删除的远端分支，提交已由 main 保留。本条与 memory 更新继续留在本地未提交文档中。

## 2026-10-22 图书馆借阅功能（PR #40，`feat/library`，合并提交 `64c24ab`）

- 改动：新增 `data/library/`（模型、endpoints、SSO OAuth2 登录协议、remote、repository）与 `feature/library/`（LibraryModel、LibraryScreen），应用页磁贴 + 底栏自定义候选 + 首页到期提醒；续借支持单本/全选批量并确认，不做离线缓存。登录链路：SSO 授权回 `opac.bjtu.edu.cn/OAuth2/bjtu/index?code=` → `/OAuth2/bjtu/login` → 必须再跟随 `find/sso/login/bjtu/0?data/time/enc` 才写入 `SESSION` Cookie。续借响应按 `fail` 区分新应还日期与失败原因。iOS 顶栏改 `scrollUnderTopBar` 液态玻璃，续借栏改浮动胶囊；横屏修复（只用真实底部安全区、去掉重复留白、高度 <480 时头部随列表滚动、遵守水平安全区）。评审修复：`firstReferer`/`followAllowed` 白名单、按学号作 remember key、移除未用 `MoreGroupSections`；Copilot 6 条（会话交接不跟随重定向、SSO 页面 `parseOffMain`、无效/重复 loanId 过滤、`holdNetwork` 作 init key、真实链路测试登录失败即失败、文档）。顺带：Windows 标题栏跟随系统深浅色、应用目录返回全部入口、`desktopApp` 打包 JavaHome 兜底。版本号改为 `1.8.6-Alpha` / Build 41（全平台）。
- 验证：Linux JDK 21 `:shared:desktopTest` 976–978 项仅 macOS 专属 `DesktopAgentIntegrationTest` 失败，图书馆测试全过；`:androidApp:assembleDebug`、`:windowsApp:compileKotlinWindows` 通过；`LibraryLiveTest` 真实链路读取借阅成功；真机续借成功（早期版本）。
- 未验证：Copilot 修复后的登录真机复测、iOS 横屏真机观感、Android 真机。

## 2026-10-22 iOS 日程灵动岛、实时活动与 Apple Watch 智能叠放（PR #41，`feat/ios-dynamic-island`，合并提交 `6f5c36f`）

- 改动：首页“正在上/下一节”对应课程，课前 10/20 分钟（Live 菜单二选一，存 `BJTULiveActivity.leadMinutes`）自动出现到下课。小岛：类别图标 + 环形进度 + 两行倒计时（课前带秒“距开始”，上课收起态显示“下课 / HH:mm”，展开与锁屏显示系统分钟计时“距结束 / N 小时 N 分钟”）；锁屏透明底透出液态玻璃；多活动收成小圆环。Apple Watch `.small` 视图（watchfix3：App 名独占顶行，圆环 + 类别前缀说明 + 计时，固定深色）。文件：`CourseLiveActivityAttributes.swift`、`CourseLiveActivityWidget.swift`、`CourseLiveActivityCoordinator.swift`、`LiveActivityButton*.kt`；`Info.plist` 加 `NSSupportsLiveActivities`、`fetch` 后台模式与 BGTask 标识。**iOS 最低系统改为 18.0**（宿主与扩展 xcconfig、`kmp-security-check.yml`、`SecurityReleaseConfigTest` 同步）。PR 审查：BGAppRefresh 到期也 `setTaskCompleted(false)` 且只报一次；Live 菜单提供读屏自定义操作。
- 原因/决策：中文系统分钟计时无法缩写，英文试验仍是全称，按用户顺序改为收起态显示下课时刻。
- 验证：KMP package run 39564988345 四端成功；签名模拟器 xcodebuild 通过；`LiveActivityTargetTest` 通过；watchfix3 手表排版真机验证通过。
- 未验证：收起态最终截图、“即将上课→正在上课”切换、两活动并存小圆环、读屏操作。已知限制：只能前台新建活动，后台更新靠 BGAppRefresh 不保证准点。

## 2026-10-22 作业搜索与教室当前节次强调（PR #42，`feat/homework-search-classroom-now`，合并提交 `8189baf`）

- 改动：聚合「作业」与「课程平台作业」新增独立搜索层（结果来自全部作业、不受筛选影响，匹配课程名/标题/来源名，离开作业页关闭、进详情返回保留）。iOS 26+ iPhone 用原生 `UISearchController`（收起时在左侧，展开时挪到尾部铺满整条栏）；iPad 苹果样式搜索头；Android/macOS/Windows Material 搜索视图头（Android 返回键先收起、Esc 关闭）。教室占用在“当前学期 + 本周 + 今天”给当前节次格子加光晕（深色 VividCore）、节次号加粗、卡片标「空闲 / 占用」。合入 main 时只解决 `memory.md` 冲突，用管理员权限绕过审批合并。
- 验证：`:shared:desktopTest` 945 项仅 `DesktopAgentIntegrationTest` 失败；`:androidApp:assembleDebug`、`:windowsApp:compileKotlinWindows`、`:desktopApp:compileKotlin` 通过；`CurrentPeriodRenderTest` 离屏截图核对；iOS 真机确认搜索框占满整条栏。
- 未验证：iOS 搜索展开/收起动画、浅色与宽窗口；Android 真机；上课时段实机光晕。

## 2026-10-22 移除冻结原 Android 与验证码 torch 模型，断开上游远端（`chore/cleanup-legacy`）

- 改动：先打注释标签 `archive/legacy-android-and-captcha-model`（指向 `8189baf`）存档，再从 main 删除：冻结原 Android 工程 `app/`（149 个文件，含 `model.pt` 23.8 MB）与根 Gradle 工程（`build.gradle.kts`、`settings.gradle.kts`、`gradle/`、`gradlew(.bat)`、`gradle.properties`、`local-maven/`）；只构建它的 `.github/workflows/release.yml`、`debug.yml` 与 `.github/ci/` 两个脚本；Windows `BJTUCaptcha.pt`（23.6 MB）、`WindowsTorchCaptchaRecognizer` 及其测试、DJL 依赖。Windows 主程序与 `WindowsAgentCli` 改用 `UnavailableCaptchaRecognizer`（需要验证码时转手动输入），去掉 `--verify-captcha-model`/`--dump-captcha-logits` 调试参数。`SecurityReleaseConfigTest` 改为断言这些路径与 `release.yml` 不存在。Android ONNX、iOS/macOS Core ML 识别保留。AGENTS.md 更新仓库事实（存档标签、只有 `origin`、规则集与只有所有者合并/发版）；README 与 `tools/captcha/README.md` 指向存档标签。
- 原因/决策：用户决定。旧数字算式验证码已不再出现，新的字母验证码通常不出现且 torch 模型识别不了；冻结工程不再作参考。仓库在 GitHub 上仍是 `HFDLYS/BJTUselfService` 的 fork，需所有者在 Settings → Leave fork network 解除，本地只保留 `origin`。
- 验证：见 PR 描述（`:shared:desktopTest`、`:windowsApp:compileKotlinWindows`/`compileTestKotlinWindows`）。
- 未验证：Windows 真机遇到验证码时的手动输入路径。

## 2026-10-22 课程实时动态：Android 16 Live Updates 与双端课前准点出现（PR #46，`feat/Android-LiveUpdates`，提交 `8108fcd`、`e549885`，合并提交 `aac1816`）

- 改动：
  - Android 端复用 iOS 灵动岛规则做“课程实时动态”，只用 Android 16 原生 Live Updates（常驻通知写 `android.requestPromotedOngoing` extra，即 `setRequestPromotedOngoing`；权限 `POST_PROMOTED_NOTIFICATIONS`），不用小米焦点通知（需上架小米商店并进白名单）。Android 16 以下不显示 Live 按钮、不发通知。
  - 规则抽到 shared `LiveActivityPlan.kt`（`planLiveActivity`/`liveActivityNextBoundary`，对应 Swift `desiredState`/`nextBoundary`，`LiveActivityPlanTest` 9 项）：课前 10/20 分钟出现、课间 30 分钟内接力、关闭/划掉不再自动出现、手动开启优先。
  - 宿主 `androidApp/.../live/CourseLiveUpdates.kt` 读课程小组件快照发通知；首页 Live 胶囊 + 下拉菜单（`LiveActivityButton.android.kt`），首次点“允许通知并开启”才申请通知权限。外观：小图标按类别为课本/烧瓶/试卷/跑步（`ic_live_kind_*.xml`），胶囊短文字“12:58开始”“12:20下课”，第二行“正在上课 · 距下课 N 小时 N 分钟”，第三行“时间 · 地点 · 教师”，ProgressStyle 类别色进度条逐分钟更新，到下课 `setTimeoutAfter` 自动消失。
  - 定时：课前 N 分钟、开课、下课、零点用 `setExactAndAllowWhileIdle` + `USE_EXACT_ALARM`（安装即授予），每次只约下一个；逐分钟刷新为非唤醒 RTC。
  - iOS 26+：前台对齐时用 `Activity.request(…, alertConfiguration:, start:)` 预约下一项需要新开实时活动的日程（今天和明天，课前 N 分钟），系统准点启动并以默认提示音提醒，至多一个预约；重叠或紧挨（出现时刻在当前项结束后 30 分钟内，沿接力链）的日程由同一个实时活动接上，不另约；关掉的不约；提前时间、课表、关闭、退出登录变化时取消重约。iOS 18–25 不变。
  - debug 测试入口：Android `LiveUpdateSmokeActivity`（虚构课程），iOS 启动参数 `-BJTULiveActivityScheduleTest <秒>`。
- 原因/决策：
  - 外观取舍：HyperOS 去掉推广通知的颜色/加粗 span；大图标会在灵动岛右侧重复一个，已去掉；进度条跟随图标像滑块，已去掉；系统秒级计时（标题旁跳秒）改为按分钟的文字；通知中心左侧固定为 App 图标，无法改。
  - `setAndAllowWhileIdle` 实测窗口达 1 小时，不够准，改用精确闹钟（GitHub Release 分发，不受 Play 对 `USE_EXACT_ALARM` 的限制）。
  - CI 镜像的 android-36 平台缺 `setRequestPromotedOngoing`，改为直接写同名 extra，实测仍推广。
  - iOS 没有“到点拉起 App”的机制；iOS 26 预约启动不需要推送服务器或开发者账号，SideStore 包可用。AlarmKit 是带铃声的系统闹钟，不用于课前提醒。
- 验证：
  - 命令：`:shared:desktopTest`、`:shared:compileKotlinIosSimulatorArm64`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:androidApp:assembleDebug` 通过；iOS 签名模拟器 `xcodebuild … -sdk iphonesimulator CODE_SIGNING_ALLOWED=YES CODE_SIGNING_REQUIRED=YES DEVELOPMENT_TEAM=34S53DC6T6 … build` BUILD SUCCEEDED；PR CI（Android compile security check、iOS compile and macOS security tests）在 `e549885` 上通过。
  - 小米平板（HyperOS 4.0，API 37，targetSdk 35）：`PROMOTED_ONGOING` 生效；状态栏胶囊、灵动岛展开态、通知中心正常；“关闭”与划掉记入不再自动出现；用户经 Live 菜单授予通知权限；真实课程在上课时段自动出现；浅色模式外观无变化（用户实测）；进程被杀（非强停）+ 息屏，精确闹钟 10:20:00.3 准点拉起并显示“即将上课”；HyperOS 自启动关闭（MIUIOP 10008=ignore）不影响自家闹钟。
  - iOS 模拟器（iPhone 17 Pro / iOS 27.1）：真实课表下预约到次日第一节课前 10 分钟；用 debug 参数预约后杀掉 App，系统在 14:10:51 启动实时活动并弹提醒（`liveactivitiesd` 日志 “Starting delayed activity”），随后后台拉起 App。
- 未验证：iOS 真机提醒声音与灵动岛展开效果、重叠/紧挨日程实际表现、划掉系统启动的一项后不再出现；非 HyperOS 原生 Android 16 样式；长时间不打开 App 后待机分组对闹钟的影响；最近任务未加锁时划掉 App（强停）的表现（按规则推断会清掉闹钟和通知）。

## 2026-10-22 各平台验证码模型移除、安装包瘦身与登录重试收紧（PR #45，`perf/android-release-size`）

- 改动：
  - 删除不再适用的验证码识别模型：Android 删 `BJTUCaptcha.onnx` 与 ONNX Runtime 依赖；Apple 删 `BJTUCaptcha.mlpackage`、iOS/macOS Core ML 识别代码、macOS `CaptchaCoreMLHelper` 及其编译/复制任务；`tools/captcha` 只留说明。各端需要验证码时走既有“显示图片 → 刷新 → 手动填写”路径。
  - Android release 开启 R8 与资源缩减（`isMinifyEnabled`/`isShrinkResources`，`proguard-rules.pro` 依赖各库自带规则）。
  - 自动登录收紧（`AutomaticLoginCoordinator`）：只有获取登录页/挑战失败最多重试 3 次，密码 POST 最多 1 次；拒绝、异常或不明确响应即转手动，不重放；无模型时直接把首张验证码交给用户；`CancellationException` 向上传递。`SessionRefreshCoordinator` 同一批刷新最多恢复 1 次会话；手动验证码提交防重复；登录页提示文案改为不暗示密码错误。
  - 桌面安装包：新增 `multiplatform/gradle/desktop-native-filter.gradle.kts`（Gradle artifact transform），sqlite-jdbc（内置 24 个平台）与 JNA（28 个平台）的 jar 在运行时 classpath 上只保留 macOS arm64 / Windows x64 原生库，按扩展名删除，类文件不变；两个 jar 合计约 16.4 MB→1.1 MB。
  - CI（`kmp-security-check.yml`）：Android 构建 debug + release 并检查模型残留与 R8 mapping；Apple 任务先编译桌面测试，再分别跑 macOS 与 iOS 测试并上传两端报告；新增 macOS/Windows 应用镜像构建，检查模型残留、只剩本平台原生库并报告体积。
- 原因/决策：
  - 新的字母验证码现有模型识别不了，且 MIS SSO 默认免验证码；模型只增加体积。
  - 重复提交密码会累积失败次数、可能触发验证码甚至锁号，故提交后任何失败都停下交给用户。
  - 桌面 jlink `--compress=2` 试过后撤回：打包 #107（未压缩）→ #108（压缩）Actions 归档 DMG 100.56→108.03 MB、MSI 90.71→97.88 MB，预压缩的运行时让 DMG/MSI 容器压缩失效，下载反而变大。
  - 桌面 ProGuard（Compose release 打包）可再缩 jar，但 serialization、sqlite-jdbc、JNA、Ktor 依赖反射，需要逐条保留规则并全量实机回归；用户决定暂不做。
- 验证：
  - 打包 #111（`e6c67fb`）对比 #107（Actions 归档字节）：DMG 100,559,641→85,256,239（−15.2%），MSI 90,713,242→75,437,068（−16.8%），IPA 22,155,944 与 APK 3,100,580 不变；首轮 CI 中 release APK 5,893,616 字节。
  - 安全检查 #170（`e6c67fb`，手动触发：该次推送未触发 PR 工作流）Android、Windows、Apple 三项通过；本地 Linux `:windowsApp:createDistributable`（开启配置缓存）镜像内只剩 Windows x64 原生库，JNA 124 / sqlite-jdbc 129 个类与原 jar 一致；CI 断言用 #107 的 DMG 回放会失败（各含 24/28 个平台原生库），证明断言有效。
  - 用户在 Mac 上实测 #111 的 DMG 通过。
- 未验证：Windows MSI 的启动、本地缓存读写与 DPAPI；Agent CLI smoke（Windows）未在最终提交上运行（只由 PR 事件触发）；需要验证码时的手动弹窗与静默登录失败引导；Android release 包签名覆盖安装。

## 2026-10-22 iOS 作业上传文件选择器修复与上传页统一（PR #48，`claude/jolly-lamport-bsie9k`，提交 `50e72b5`、`d348f6c`，合并提交 `ad2a082`）

- 改动：
  - iOS 文件网关（`shared/src/iosMain/.../files/IosHomeworkFileGateway.kt`）改为从最上层、且不在关闭动画中的控制器呈现文件选择器、保存面板和快速查看。上传页本身是 UIKit sheet，原先从根控制器 present 会被 UIKit 静默拒绝：选择器不出现，协程挂起；再点一次就因已有活动选择器返回 UNAVAILABLE，界面误报“无法读取所选文件”。sheet 内的保存面板（如日历导出）同样受益。
  - 是否呈现成功以 present 完成回调为准，2 秒内仍未呈现才复位并报错。
  - `feature/assignment/AssignmentUi.kt` 新增统一上传 sheet（`AssignmentUploadSheet`，含选择区、分组文件列表、就地反馈、底部主操作），课程平台作业、物理在线、CITEL 共用；iOS 正文补上左右边距与底部安全区。选择失败区分“选择器打不开”与“文件读不出来”；同名文件以后选的为准。
  - 删除物理在线未接线的 `PhyVlabUploadDialog` 及确认弹窗。
  - 新增 `AssignmentUploadUiTest`（合并/文案/大小格式单元测试，以及浅/深色离线渲染）。
- 原因/决策：
  - 首版（`50e72b5`）在 present 后同步检查 `presentingViewController`，但系统文件选择器是远程界面，此时仍为空，被误判为“被拒”。结果是选择器已弹出却立即报红，回调也被断开，选完文件无反应（打包 #109 真机复现），由 `d348f6c` 修正。
  - Android/桌面上传由 AlertDialog 改为与其他来源一致的底部 sheet。
  - 用户要求：后续修改不等 PR 安全检查，改完告知、经批准后直接跑 KMP 打包。
- 验证：
  - 本地 Linux `:shared:desktopTest` 995 项中 1 项失败（`DesktopAgentIntegrationTest`，退出码 127，未改动的 main 上同样失败，与本改动无关）；`:shared:compileAndroidMain :androidApp:compileDebugKotlin :desktopApp:compileKotlin` 通过。
  - 安全检查 #169（`50e72b5`）通过；打包 #109（`50e72b5`）、#112（`d348f6c`）四端成功。
  - 用户用 #112 的 IPA 真机实测上传通过。
- 未验证：CITEL 上传与编程题单文件提交；Android/桌面新上传 sheet 实机外观；sheet 内保存面板（日历导出）与快速查看的真机表现。

## 2026-10-22 PR #45、#48 合入后的主干验证（`main` `ad2a082`）

- 改动：无代码改动。PR #45 合并提交为 `a58e7c6`（其日志条目未写合并提交，此处补记），PR #48 为 `ad2a082`。
- 验证：所有者手动触发安全检查 #179 与打包 #113，均基于 `ad2a082`；结果：#179 三项（Android debug/R8 release 检查、iOS 编译与 macOS/iOS 共享测试、Windows 应用镜像检查）全部通过；#113 Android APK、macOS DMG、Windows MSI、iOS 侧载 IPA 四端打包成功，Release 按设计跳过。
- 未验证：#113 产物未在真机安装复核（#48 的真机验证用的是合并前的 #112）。


## 2026-10-22 AI Agent 与 ChatGPT 私人远程查询合入 main（PR #50，`feat/chatgpt-agent-remote`，合并提交 `a18369d`）

- 改动：本机 Agent CLI 与私人 Site（MCP 插件）共用查询层（`AgentQuery.kt` / `remote-site-template/src/agent-query.js`，契约 `docs/agent/agent-query-contract.md`，数据集 schema 2）；电脑与手机可配对并上传快照到用户自己的私人 Site（模板 0.5.0、11 个 MCP 工具，远程同步默认关闭）；App 运行时命令行 `cache update` 经本机 IPC 交给 App 会话执行；Android/iOS 启用 ChatGPT 插件；插件页重排、开机启动管理与静默启动；Windows 托盘中文与定位修复、MSI ProductCode 改写不再写死文件名。开发期细节见本文件 Agent Remote 相关条目与 `docs/agent/*`。
- 原因/决策：同步 main（`ad2a082`）时冲突处理：桌面 `Main.kt` 去掉已删除的 Core ML 验证码识别；`AgentCacheUpdate` 登录失败提示改用 #45 不暗示密码错误的措辞。Windows 冒烟脚本 `agent-cli-windows.yml` 仍断言 `schemaVersion 1`（run #49、#60 必然失败），`31f3b64` 改为 2。首轮 `RemoteAgentRunnerTest.loopsRunIndependentlyAndIntervalChangeDoesNotDuplicateLoops` 在 Windows runner 失败一次，重跑通过，判为真实时钟压缩测试的时序抖动。所有者授权在 CI 通过后由代理合并，合并后不在新 main 上再跑 CI。
- 验证：PR 检查（`31f3b64`）Android、iOS 编译与 macOS/iOS 测试、Windows 应用镜像、Windows CLI 冒烟、Site 模板测试全部通过；本地 Linux 桌面/Windows/Android 编译通过，`:shared:desktopTest` 1079 项仅上述环境性失败 1 项。
- 未验证：手机 ChatGPT 端到端查询（插件补授权）；电脑+手机多设备同时配对；混合 DPI 多屏托盘；合并后的 iOS/macOS 包未在真机安装。

## 2026-10-22 启动弹窗合并为 1.8.6 版本说明、登录文案与版本号 1.8.6-Beta（PR #52，`chore/release-1.8.6-beta`）

- 改动：启动时的 1.8.5 紧急修复、物理在线已自动关闭、1.8.3、1.8.4 四个弹窗合并为一个“1.8.6 版本说明”（`ReleaseGuideDialog.kt` 的 `Release186GuideDialog`，偏好 `release_186_guide_acknowledged`），新装与升级都只看一次；物理在线一段仅在升级时自动关闭过才出现；确认后旧弹窗标记一并置为已读。启动弹窗最多为：版本说明 →（Android）通知权限说明，更新提示只在有新版本时出现。登录页去掉“验证码将自动识别”等过时文案。版本号同步为 1.8.6-Beta / Build 42（Android、macOS、Windows、iOS 宿主与小组件、`CURRENT_VERSION` 与测试）。同时补记 PR #48、#50 的日志。
- 原因/决策：用户反馈启动弹窗太多，由代理决定合并方式。验证码调研结论：各端（含命令行与后台刷新）都只用 `UnavailableCaptchaRecognizer`，登录页手动输入、静默登录转引导框、无窗口刷新直接停下且不重放密码；使用中会话过期又需要验证码时无法就地输入，用户决定暂不处理（记入 memory 已知限制）。所有者要求合并后直接推 `debug-1.8.6-Beta` 打包，不等 PR 检查。
- 验证：本地 `:shared:desktopTest`（SettingsScreenModelTest、AppUpdateCheckerTest、CacheStoreTest、DuoBugFixVisualTest、登录与上传相关）通过，`:androidApp:compileDebugKotlin :desktopApp:compileKotlin :windowsApp:compileKotlinWindows` 通过；1.8.6 说明弹窗浅/深色离线渲染正常，超出高度可滚动。
- 未验证：iOS 编译仅由 `debug-1.8.6-Beta` 打包验证；新装/升级两种路径的弹窗未在真机走过。


## 2026-10-22 Agent 搭建入口统一指向 main（docs/agent-setup-main）

- 改动：App“复制提示词”的 REMOTE_TEMPLATE_URL、模板 SETUP.md 源码入口及 docs/agent/remote-setup.md 的模板/安装文档链接统一指向 main；更正 setup-audit-2026-10-22.md 中合入前的临时分支状态。
- 原因/决策：PR #50 已将模板合入 main，但搭建指导仍指向 feat/chatgpt-agent-remote。用户明确授权使用其身份修改并强推；基于远端 main@9c7eb55a 追加提交，以显式 force-with-lease 保护远端并发更新，不改写已有提交。当前本机用户仓库远端名为 mine（origin 实为旧上游），只向 JasonZhang1225/BJTUselfService-KMP-Refreshed 推送，未修改远端配置。
- 验证：git diff --check 通过；模板 npm test 64 项通过、0 失败；npm run build 通过；脚本断言提示词 URL 指向 main、main 已有 SETUP.md 与 agent-query-contract.md、两份安装指导无开发分支引用。
- 未验证：只修改链接字符串与文档，未运行 Gradle/四端构建，未重新打包或替换安装版；已安装 App 的内置旧提示词需更新客户端后才改变。

## 2026-10-22 私人 Site 完整长码说明与多设备展示部署（Site 源码 495efffe）

- 改动：更新用户私人 Site 的连接说明为只复制完整长码、无需手动填写地址；显示全部活跃设备和手机“刷新后上传、不轮询”能力；仅有可承接即时任务的电脑时启用电脑刷新按钮；撤销操作显示对应设备名。更新独立 Site 源码的 SETUP 与多设备回归测试。
- 站点：<https://bjtu-agent-remote-baizhou-2026.ardent-rice-3928.chatgpt.site>，项目 `appgprj_6ad9b56e35188191a19f3988ced54e6d`。原权限为仅所有者访问，保留 DB、环境 revision 1、设备绑定和令牌；无迁移或凭据轮换。服务端原已支持 mobile/desktop，本次服务逻辑无变化。
- 发布：Sites 独立源码提交 `495efffe69c9be461bd9636fb1ff458227562472`，保存版本 `appgprj_6ad9b56e35188191a19f3988ced54e6d~appgver_f17879ad54c08191837e72f50f41ec6e`；部署 `appgdep_6ad9dd84586c81919364bf7f048ad8dc` 最终返回 `succeeded`、`has_mcp=true`。源仓库通过 Sites source helper 隐藏 stdin 传入短时凭据，未把机密写入源码或日志。
- 验证：独立目录 `/Users/zjg/BJTU-remote-site-deploy-20261022` 执行 `npm test` 66/66 通过，`npm run build` 成功；源同步与部署归档由 site-workflow helper 生成；`node scripts/package-template.mjs` 验证无部署身份的模板分发包通过。此前本地浏览器使用虚构数据检查手机宽度、浅/深色、放大文字及手机/电脑混合设备状态。本次平台部署状态确认为成功，未重新读取真实学校数据。
- 未验证：更新后的手机 App 与线上 Site 完整配对、双设备真实上传和原生 UI；App 配套修复仍保留在本地分支，没有安装新 App。私人 Site 的部署不表示公用模板 main 或 App 发布版本已更新。

## 2026-10-22 完整长码 App 配对与公共模板进入 main（27efa42b、9de3eade、08b9286b；PR #54 关闭）

- 改动：App 现有远程配对入口（Android/iOS/Windows）只填 `bjtuss-pair-v1:…` 完整长码，移除手动地址与短码入口，直接从长码读取并校验 HTTPS 地址、一次性码、有效期和授权；机密仍只存系统安全存储。同步共享配对表单、控制器、搭建提示词、公共模板网页和操作文档。macOS 仍为原本的本机 Agent 接入，未新增远程宿主。
- 公共模板：列出全部活跃设备及同步方式，手机刷新后上传、不轮询；只有可承接任务的电脑存在时启用即时刷新。补充 iOS/Android 从网页长码到配对、上传及只向电脑分流任务的回归测试，无 schema 或协议迁移。私人 Site 同一网页变更的部署记录见上一条。
- 原因/交付：所有者先要求本地提交，后授权部署私人 Site、推送公共模板并开 PR #54，随后明确改为关闭 PR、直接把全部修改推送 main。核对远端 `95c9ce99` 是本地 HEAD 祖先后，以精确 `--force-with-lease` 将 main 推至 `08b9286b`；GitHub 按所有者授权绕过 PR 要求，原历史未删除。PR #54 已关闭，未通过 PR 合并；另一个模板分支提交 `0c61359e` 的四文件内容已包含于 `27efa42b`。本机唯一 origin 与独立仓库状态同步记录于 memory.md。
- 验证（本机 JBR 25）：`multiplatform/` 下 `./gradlew :shared:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :shared:compileKotlinIosArm64 :shared:compileKotlinIosSimulatorArm64` 成功，1080 项测试零失败；`./gradlew :shared:desktopTest --tests '*AgentPluginsRenderTest'` 成功，核对手机/电脑宽度浅色、深色、1.5 倍字体离屏截图。模板 `npm test` 66 项通过，`npm run build` 成功；虚构数据浏览器检查 390px、浅/深色、放大文字及混合设备状态，无横向溢出/console 错误。
- iOS 验证：`xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Debug -sdk iphonesimulator -destination 'platform=iOS Simulator,id=6857828A-CCEA-47D0-B26A-93462734DD91' -derivedDataPath ../.artifacts/pairing-ios-build ARCHS=arm64 ONLY_ACTIVE_ARCH=YES CODE_SIGNING_ALLOWED=YES CODE_SIGNING_REQUIRED=YES DEVELOPMENT_TEAM=34S53DC6T6 build` 成功，`codesign --verify --deep --strict` 通过。generic 首次请求未支持的 x86_64，改用本机 arm64 目标通过，未修改工程架构配置。
- 未验证：真实手机 App 与线上 Site 完整配对、双设备真实上传、原生容器交互、新签名包 Keychain 往返、Windows 实机。未打标签、发版或安装替换 App。主干推送后的 CI 状态与已验证的本地结果分别看待；证据保存在忽略目录 `.artifacts/`。


## 2026-10-22 禁用异常删库并保护保存凭据（main，1.8.6-Beta / Build 42）

- 交付：用户明确授权本地提交后强推 main，不开 PR；基于 `6f4b07d8`，保留主干既有历史。未改版本号、未重新打包或安装。
- 决策：用户确认独立功能密码丢失、设置与缓存重置，主账号密码仍在；日程等待在划掉重开后恢复，另曾看到首页文字大小/格式异常。此次按偶发记录并停止继续追查，真实触发原因未定，不把 SideStore 猜测写成结论。
- 改动：Apple/Android/macOS/Windows 缓存打开异常不再删原文件；Android 覆盖默认 corruption 删除回调；桌面缺加密材料不再清库。共享 App 在存储异常页停止正常启动，保留数据库/设置/凭据，不用临时空库继续登录同步。缺配置标记或读取/保存失败不再清旧凭据，Apple 保存优先 SecItemUpdate；独立账号缺配置时读取尚存的安全存储，显式关闭仍尊重。课表初始化被取消后允许再次初始化。
- 验证：在 `multiplatform/` 使用 Android Studio JBR 与 Temurin25 执行 `./gradlew :shared:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :shared:compileKotlinIosArm64 :shared:compileKotlinIosSimulatorArm64` 成功；202 个测试套件、1088 项测试、0 失败。覆盖损坏与瞬时异常文件保留、缺配置与显式关闭、保存失败保留旧密码、课表取消后重试、错误页不读写账号/偏好；错误页已离屏渲染浅深色/2 倍字并查看截图。`git diff --check` 通过。日志 `.artifacts/ios-credential-preservation-checks.log`，截图 `.artifacts/cache-storage-failure/`。
- 未验证：原生 Keychain 更新路径仅 iOS 编译通过，未运行 iOS 测试及签名覆盖安装；模拟器真实交互、真机异常触发、视觉变化均未复现；不能恢复已经真正删除的密码。旧本地 IPA 未替换。


## 2026-10-22 私人 Site Beta2 多设备状态独立展示（Site 部署，1.8.6-Beta2）

- 改动：私人 Site/MCP 版本升为 `1.8.6-Beta2`，每台设备独立卡片显示最近联系、自己的快照接收时间、授权范围、即时任务目标和独立撤销按钮；桌面按最近120秒联系显示在线，手机仅说明按需上传/不提供持续在线状态，避免将无后台轮询误判为离线。
- 部署：现有 owner-private Site 权限保持不变；Sites source `b1d646460b020e16f868d866e5f92240868c2b0f`，saved version `appgprj_6ad9b56e35188191a19f3988ced54e6d~appgver_a8db7715c8788191a2b737e056fd1143`，deployment `appgdep_6ad9ed00cc048191af0f756b95df9318`，终态 succeeded、has_mcp=true；URL https://bjtu-agent-remote-baizhou-2026.ardent-rice-3928.chatgpt.site 。
- 验证：Site `npm test` 68项通过，构建与归档成功；IAB 使用纯虚构三台设备验证各自状态/快照时间，截图 `.artifacts/beta2-site-device-status.png`。部署使用 Sites 技能指定 source helper，源码与归档一致。
- 边界：没有操作真实设备配对/撤销或学校数据；公共模板的相同改动尚在本地任务分支，未推主仓库、未打 tag。

## 2026-10-22 iOS ChatGPT 插件页顶栏液态玻璃与安全检查 CI 竞态修复（直接推送 main）

- 改动：`AiAssistantSettingsScreen` 把顶/底栏让位从滚动容器外移到 `AssistantPane` 滚动内容内边距，内容可滑入原生顶栏液态玻璃下，去掉顶部白条与底部多余安全区留白。`AppRefreshCoordinatorTest.waiterCancellationDoesNotCancelSharedWork` 两个等待方改为 `CoroutineStart.UNDISPATCHED` 启动，保证都挂上同一份在途工作后才放行 gate。随同推送此前本地提交的 Beta2 整合与模板版本兼容修复（`1f22599b`）。
- 原因/决策：main@2cb49216 的 KMP security checks（run 39766309625）只失败这一个测试——慢机上 patient 晚于 gate 放行才加入、另起一次刷新导致 calls=2；属测试竞态，与“禁止异常删库”无关，保留不删库逻辑，不改工作流。
- 验证：`./gradlew :shared:desktopTest` 1091 测试 0 失败；`--tests '*AppRefreshCoordinatorTest' --rerun` 连跑 5 次通过；iOS 签名模拟器 `xcodebuild … CODE_SIGNING_ALLOWED=YES … build` 成功，`:desktopApp:compileKotlin :androidApp:compileDebugKotlin` 通过；用户已用 Xcode 真机确认 ChatGPT 插件页顶栏/底部正常。
- 未验证：推送后的远端 CI 结果以 Actions 为准。


## 2026-10-22 基于远端最新 main 推送 debug Beta2 标签（debug-1.8.6-Beta2）

- 操作：所有者明确授权后 fetch origin 并核对远端 main，目标 `ab3eac6f4bf786774ee21e9572dfe4a56da6c43d`；新建 annotated tag `debug-1.8.6-Beta2`，仅推该 tag，未推其他分支或文档改动，未创建 Release。
- 验证：版本 1.8.6-Beta2 / Build43，宿主与 widget 一致；目标提交安全检查 #39774068051 success；`git ls-remote --tags origin` 的 peeled SHA 与目标完全一致。KMP package #39777575554 已触发（queued），https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/actions/runs/39777575554 。
- 边界：此次仅完成打标签与触发工作流，Actions 构建结果尚未验证。

## 2026-10-22 PR #55 合入：截止提醒补物理在线与 CITEL、应用页与远程同步调整

- 改动：所有者合并 PR #55（main@0668e4fb）：物理在线/CITEL“未完成→已完成”标绿、首页 48 小时截止并入两源、应用页“设置”置末、电脑端“后台定时同步”开关、启动设置移到设置页、Windows 最小化不再进托盘。本地分支快进到该提交。
- 验证：见 PR 正文；本地合并后全量 `:shared:desktopTest` 1094 项 0 失败。

## 2026-10-22 CITEL 题面去空行与折叠、1.8.6-KMP 版本号、移除 0.4.0 模板门槛、README/发布说明更新（直接推送 main）

- 功能：`citelHtmlToMarkdown` 用占位符保护 `<pre>`，把空白/&nbsp; 行和连续空行压成一个空行；CITEL 详情题面默认收起，四个按钮下新增“点击查看题目/收起题目”（共享 Compose，全端）。手机配对前不再读取 Site 版本并按 0.4.0 拦截（删 `REMOTE_MULTI_DEVICE_TEMPLATE`/`remoteTemplateAtLeast`，配对失败仍按 `platform_auth_required` 等就地提示）。Site 端 health 仍返回数字 `templateVersion=1.8.6`，已安装 Beta2/Build43 App 的旧门槛照常通过。
- 版本：App 1.8.6-KMP / Build 44（Android versionName/versionCode、iOS 宿主与小组件、桌面 packageBuildVersion、CURRENT_VERSION 与测试；DMG/MSI 数值版本仍 1.8.6）；Site 模板/插件/MCP 版本 1.8.6-KMP。`1.8.6-KMP` 按后缀比较高于 `1.8.6-Beta2`，Beta2 用户可收到更新。
- 文档：发布说明改名 `docs/releases/v1.8.6-KMP.md`（工作流按 `v*-KMP*` 触发并读同名文件），日期 2026-10-23，对照 EmergencyFix2 以来提交补全；README 去上游版本信息、JDK 21、iOS 18、补 AI/小组件/灵动岛等；模板文档最低要求写为 Beta2 或更高。更正 memory：课程平台作业自 EmergencyFix2 起经回退可用。
- 验证：`./gradlew :shared:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :shared:compileKotlinIosArm64 :shared:compileKotlinIosSimulatorArm64` 成功，1092 项 0 失败；Site `npm test` 69 项通过；此前同改动（版本号前）Release IPA 本地构建成功。
- 未验证：CITEL 去空行未用真实缓存题面复现，界面仅源码桌面实例打开未截图核对；私人 Site 线上仍为 1.8.6-Beta2（部署需 Codex 的 Sites 连接器）；Windows/iOS 真机未运行。


## 2026-10-23 Gitee 独立自动镜像工作流（PR #56）

- 改动：PR #56 已按所有者本次明确授权合入 main（3387673410d53b5d9f06399ccbba4a97e60d0ce8）。GitHub Release 成功后显式调用独立 gitee-release-mirror.yml；自动失败不影响原发布，支持现有 tag 手动重试。同步标签、说明、四端包，按100MB/900MB预算预检，匿名SHA-256全部验证后写完整标记；无删除或强推。
- 原因/决策：GITHUB_TOKEN 发布事件不可靠地触发另一工作流，使用 workflow_call 保证先后顺序。所有者另授权固定 v1.0.0-gitee-test 发布即转草稿，再经 Gitee 接收后改为 v2.0.0 测试，实际包版本保持1.8.6-KMP/Build44；仅该测试草稿允许认证 Asset API 下载，跨主机重定向去掉凭据。新仓库级 GITEE_TOKEN 已由所有者配置，未读出凭据。
- 验证：PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s scripts/tests -v，14项通过；Ruby解析两个YAML、git diff --check通过。PR head曾滞后于远端分支，经关闭/重开刷新后以完整SHA核对合并。
- 未验证：合入时真实Actions上传、标签认证和本项目四端匿名下载尚待随后测试；不能据此声称已跑通。


## 2026-10-23 双更新源与安装包直链合入（PR #57，实际1.8.6-KMP/Build44）

- 改动：PR #57 已按所有者授权合入 main（a13f8d6d26ea6e4fd691168540db3185c42fa95c）。设置新增自动/GitHub/Gitee；GitHub5秒超时回退Gitee8秒；完整镜像筛选、已知版本防回退，按当前平台直链下载APK/IPA/DMG/MSI。临时测试标记避免Gitee v2.0.0污染1.x版本记录。
- 验证：本地JAVA_HOME为Android Studio JBR21、DESKTOP_PACKAGE_JAVA_HOME为Temurin25，:shared:desktopTest :desktopApp:createDistributable :androidApp:assembleDebug :windowsApp:compileKotlinWindows :shared:compileKotlinIosArm64 :shared:compileKotlinIosSimulatorArm64成功，1108项测试0失败；签名iOS模拟器xcodebuild与codesign严格验证成功。安全检查39816327825四项全部成功（b6241f47；后续ab7cbe60只改测试发布YAML/Python，无App代码差异），镜像脚本15项测试、两个YAML解析和git diff --check通过。窄/宽、浅/深、1.6倍字体、更新/无更新/失败/旧镜像提示与直链按钮已通过本地fixture点验，截图.artifacts/gitee-update-large-*.jpg；源码实例已结束，用户安装版未动。
- 原因/决策：测试包版本保持1.8.6-KMP/44，授权的测试标签v1.0.0-gitee-test指向合并后的main，上传齐附件后短暂发布并立即转草稿，镜像后改Gitee标签2.0.0。
- 未验证：合入时真实Gitee上传/匿名四端哈希、真实公开Gitee回退/下载待继续验收；iOS真机/Windows原生安装不以编译或fixture通过代替。


## 2026-10-23 双源真实镜像与2.0.0临时更新验收（PR #58～61，包为1.8.6-KMP/44）

- 修复：#58（b314fe65）用认证Release列表查固定测试草稿，普通任务仍只读、专用测试任务有草稿访问权限；#59（6479f457）加入不含凭据的阶段日志；#60（3a3b75ff）增加KMP package的mirror_tag手动重试入口，跳过打包/发版；#61（166f8bca）将大附件上传超时延至1200秒、镜像任务60分钟。App树与a13f8d6d相同，未改实际版本。
- 真实发布：annotated v1.0.0-gitee-test peeled目标a13f8d6d，KMP package 39819076668四端成功；GitHub Release id420999256附件齐备后于17:22:35Z发布，17:22:37Z已转回草稿。所有者认证draft=true；匿名按标签Release API404、公开列表不含测试版；公开Git标签仍存在。
- 真实问题与恢复：首次自动镜像因按标签API不返回草稿而404；修复后39823002823已上传并匿名校验APK/IPA，DMG上传300秒超时。延长超时后的39824529964成功，四端匿名SHA-256通过、Gitee v1.0.0-gitee-test完整标记写入。随后39826073012成功将同一个Gitee Release id1231100改为v2.0.0，四端新URL匿名哈希通过，附件未删除或重复上传。独立新工作流的手动API入口仍404，实际用已注册KMP package的mirror_tag入口调用同一独立实现。
- 本机证据：python3 .artifacts/verify-gitee-release.py --tag v2.0.0 --expected-dir .artifacts/gitee-final-packages-a13f8d6d --output-dir .artifacts/gitee-anonymous-v2，四端HTTP200、大小及SHA-256全部与GitHub Release摘要一致，无Cookie/Authorization/Token。APK6110123字节、IPA23136338、DMG86375792、MSI88080384；合计203702637字节。APK签名v2通过、版本1.8.6-KMP/44；DMG hdiutil verify和包codesign严格验证通过、1.8.6/44；IPA ZIP完整及宿主/widget版本1.8.6-KMP/44通过。镜像16项Python测试、YAML与diff检查通过；App共享1108测试及四端构建证据见前条。
- 桌面真实链路：--update-source-smoke --live-gitee 使用无账号内存设置，模拟GitHub不可达并走真实Gitee。仅GitHub5013ms失败；不完整镜像459ms拒绝；完整v2.0.0自动模式5215ms回退Gitee，指定Gitee306ms成功。真实更新弹窗显示v2.0.0/来源Gitee，点击下载安装包选出稳定DMG直链，通过验证入口下载处理器匿名下载86375792字节，SHA-256与CI原包一致。日志.artifacts/gitee-live-ui.log、截图gitee-live-auto-v2-dialog.jpg与gitee-live-download-complete.jpg。源码实例PID7566已结束，安装版未动。
- 交付：/Users/zjg/Downloads/BJTUselfService-1.8.6-Gitee-Test-20261023/，四端包、SHA256SUMS.txt、复测说明.md、验收结果.md、anonymous-download-proof.json，四包再次匹配GitHub摘要。Gitee2.0.0仅用于更新提示，实际包1.8.6，测试标记不污染普通1.x最高版本记录；未发正式1.8.6、未删旧发行版。
- 未验证：四端真机覆盖安装、系统浏览器下载交接、SideStore重签后Keychain/小组件；GitHub故障为测试注入，并未阻断或修改系统网络。初次自动任务失败后走同实现手动重试，未通过重打包重复发表测试Release。

## 2026-10-23 Windows Agent Smoke 测试竞态修复（直接推送 main，719f4f1b）

- 改动：`RemoteAgentRunnerTest.loopsRunIndependentlyAndIntervalChangeDoesNotDuplicateLoops` 改用测试内虚拟调度器统一时钟和 delay，无新增依赖；gate 挂起刷新期间仍验证轮询独立，放行后确认 `lastUploadAt`、pending 清除与单份快照；验证 300 秒期限前/恰到期、连续两轮、缩短回 1 秒及重复 start；finally stop/cancel 并处理取消 continuation，确保缓存关闭前根 job 完成。生产调度未改。带入诊断分支既有的完整异常输出与 XML/HTML 报告上传配置（`.github/workflows/agent-cli-windows.yml`）。
- 原因/决策：Windows gate 实验复现旧等待条件满足但快照为 0；另一次延后恢复实验复现合法下一轮轮询使 settled=6、now=7，被旧真实时间窗口误报。测试存在两种误报路径，故只修测试和诊断。用户本次明确授权无冲突时不走 PR、直接推送 main；基于最新 `7b210045` 无冲突应用，提交 `719f4f1b0d167a9433a14c956cf34287db82834b` 正常快进推送（管理员按本次授权绕过 PR 要求，无强推）；保留最新主干设置页代码。Agent Smoke 不由 main push 自动触发，故手动 dispatch 一次，未增加失败重试。
- 本地验证：在 `multiplatform/` 使用 Microsoft OpenJDK 21.0.8+9，`.\gradlew.bat :shared:desktopTest --tests "*RemoteAgentRunnerTest*" --rerun --console=plain` 修复首轮 15 项通过，再独立执行 20 轮共 300 项，零失败/错误/跳过。`.\gradlew.bat -I ..\.artifacts\windows-test-investigation\test-diagnostics.gradle :shared:desktopTest --tests "*RefreshIpcTest*" --tests "*AppRefreshCoordinatorTest*" --tests "*agent.remote*" --tests "*AgentCacheUpdateTest*" :windowsApp:windowsTest --tests "*WindowsRemoteSecretStoreTest*" --stacktrace --console=plain` 在诊断分支通过，带入最新 main 后再次 BUILD SUCCESSFUL（1m12s），共享侧 80 项、Windows DPAPI 1 项，零失败/错误/跳过。`git diff --check` 通过。日志、复现 XML、20 轮 CSV、原始本机 memory 备份和调查报告均在 `.artifacts/windows-test-investigation/`；原有 MSI 记录保留。
- 线上验证：[Agent CLI smoke (Windows) run 39878900122](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/actions/runs/39878900122) 的 head SHA 精确为 `719f4f1b`，全部成功，Windows job 耗时 3m48s。应用镜像生成、IPC/协调器/远程/缓存/DPAPI 测试、重定向句柄 CLI 调用、安装 skill 与 bjtu.cmd 调用均成功；诊断 XML/HTML artifact 已上传。自动触发的常规安全检查 run `39878898190` 在记录时远程模板与 Windows 应用镜像已成功，其余任务仍运行；本次 Windows 结论不依赖这些未完成任务。
- 未验证：不追溯历史 CI 的具体失败断言；本地合成数据与线上 Windows 冒烟不代表真实学校接口、长期多线程负载或真机安装验证。本次未操作 Mac、本机安装版 App 或真实账号，未改版本号、README、发布说明，未打 tag、合并 PR 或发版。

## 2026-10-23 作业详情 Markdown 操作全平台显示（直接推送 main，62d2031e）

- 改动：课程平台、物理在线、CITEL 的独立作业详情页均显示“复制为 Markdown”“保存为 Markdown”。从宽屏框架抽出共享 `AssignmentMarkdownActions`（`AggregatedAssignmentScreen.kt`），通过 `AuthenticatedAppShell.kt` 的三个详情路由及 `HomeworkScreen.kt`、`PhyVlabScreen.kt`、`CitelScreen.kt` 的正文 header slot 接入。手机沿用原生顶栏、安全间距与正文滚动，不重复标题；按钮在窄屏/大字号下通过 FlowRow 换行，CITEL 避免重复旧入口。导出内容与系统文件网关复用既有实现，重新保存时清除旧失败提示，保存期间禁止重复点击。
- 原因/决策：此前两按钮只在宽屏聚合详情框架出现，手机使用独立详情路由而缺失。所有者本次明确要求本地修改直接推送远端 main、远端只保留 main；基于 `94511c0b` 无分叉提交 `62d2031e1b1904367a304d576c98cb70298fb8fb`，正常快进推送，无 PR、无强推。随后删除远端 `chore/windows-cli-failure-diagnostics`（原 `adb37321`）；删除前确认该分支唯一改动的工作流内容与 main 完全相同，诊断内容已随 `719f4f1b` 进入主干。`git ls-remote --heads origin` 已确认仅 main，未删除本地分支或标签。
- 验证：JDK 21，全部 Gradle 命令在 `multiplatform/` 执行。最后运行 `.\gradlew.bat -I ..\.artifacts\homework-markdown-actions\local-render.gradle -I ..\.artifacts\android-account-debug-signing.gradle :shared:desktopTest --tests "*HomeworkMarkdownActionsLocalCheck*" --tests "*AggregatedAssignmentsTest*" --tests "*AggregateAssignmentVisualTest*" :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows --console=plain`，BUILD SUCCESSFUL（1m04s），相关 9 项零失败/错误/跳过；Android Debug APK 与桌面宿主编译成功。临时离屏夹具仅在忽略目录加载，不交付源码；检查 320/390/1000 宽度、浅深色、1.6 倍字号、保存不可用显示，并用内存剪贴板/假网关验证内容、文件名/MIME/UTF-8、取消/失败/保存中防重复点击；已目视截图。Android 使用机器已有标准 debug key 与既有本地 init 脚本，仅进程内提供占位配置，未修改工程签名配置或安装 App。
- 全量与证据：`.\gradlew.bat :shared:desktopTest --console=plain` 执行 1110 项，1105 通过、5 失败、0 错误/跳过；5 项与仓库既有 Windows 环境限制清单完全对应（3 个 DesktopAgentIntegrationTest、2 个 MacUninstallCleanerTest，涉及 Unix 脚本非 Win32、符号链接特权与 macOS 卸载流程），未修改、排除或重试这些用例。`git diff --check` 通过。完整命令、失败方法、XML、界面 PNG 和本地临时夹具在 `.artifacts/homework-markdown-actions/validation.md`、`full-test-results/`、`render-results/`，最终联合验证日志 `final-check.log`。
- 未验证：未调用 Mac、未做 iOS/Xcode 编译或手机实际系统剪贴板/文档面板验证；本次 main 推送自动触发[常规安全检查 run 39881761156](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/actions/runs/39881761156)，记录时进行中、结果待定。未改版本、README、发布说明，未替换安装版 App、打 tag 或发版。

## 2026-10-30 作业手动完成标记与首页截止提醒过滤（PR #76）

- 改动：未提交作业可按账号本地标记完成/撤销；首页 48 小时截止提醒经 `rememberHomeAssignmentReminders` / `filterHomeAssignmentReminders` 排除已手动完成项。合并提交 `94f6d6d3`。
- 原因/决策：完成态按账号隔离存 CacheStore metadata；首页只裁提醒列表，不改周日程与学校提交口径。
- 验证：合入前分支专项与全量 desktopTest 见当时 PR 记录；合入后由后续 PR CI 继续覆盖。
- 未验证：保存协程生命周期 P2 审查项未纳入该 PR 范围。

## 2026-10-30 成绩课程性质筛选布局稳定（PR #77）

- 改动：普通性质筛选两态统一字重，避免选中导致固有宽度/换行变化；合并提交 `75f4e8f5`。
- 验证：布局回归 384 组合与宿主构建见合入前 PR 记录。
## 2026-10-31 macOS P1 课程回放下载结项（功能分支未提交）

- 改动：Mac 渐进 `compose-indexed`（异步 VT + VTPixelTransfer）；F10 `open`/`open -R`；PIPELINING 双进度；`--playback-ui-harness`；开跑 ETA 下限 `provisionalEncodeSeconds=片长/5.4`（重叠取 max(实测, 按 stage 折算下限)），避免早期乐观报 13–15 分钟。
- 原因/决策：对齐 Windows 下载审查深度；你确认约 20 分钟可接受且 ETA 须与实跑对齐后收工。不合主干/不发版；源码仍在 `feat/courseware-fallback-playback` 工作区未 commit。
- 验证：GUI 整节（大学物理 2026-10-28 MEDIUM）墙钟 **20.50 min**、成片 7022.43s、`ffmpeg -xerror` 0、抽帧 `ui-harness-user-trial/frames/`；headless indexed 合成 **13.4 min**；ETA 短跑开跑投影 ≈21.7–22 min（界面截图 `ui-harness-eta-floor-shot/shots/pipelining-eta-22min.webp`）；`:shared:desktopTest` 过滤 RemainingTime/PlaybackTask/SavedFile/MacProgressive/MacVideoFrameHelperLifecycle **54** 项 0 失败（`regression-eta-floor.log`）。
- 未验证：DMG 安装验收、Dock/菜单破坏性点验、F07 五轮复压、Intel Mac、多小时耐久、Safari 产品皮肤内全屏。F08/F13 同 Windows：中断不保留编码进度。
- 包标识：GUI `local-20261031-100311-600` / helper `9add61c5…`；ETA 修复包 `local-20261031-130631-248` / `642556cd…`；headless 权威 `local-20261031-092406-660` / `52e0ca17…`。证据根目录 `.artifacts/macos-playback-p1/`；确认单已结项。

## 2026-10-31 Cloud Agent Linux 构建说明（PR #80，`4d6f207a`）

- 改动：`AGENTS.md` 增补 Linux Cloud Agent 的 JDK 21、SDK、一次性编译密钥、ABI、模拟器 `-accel off` 与不可构建端说明；`memory.md` 顶部摘要。
- 原因/决策：文档冲突已 rebase 解决（保留 Cloud Agent 摘要，其余以当时 main 为准）。
- 验证：文档 PR，`kmp-security-check` 路径过滤未跑；Cursor Bugbot/Security/Approval 绿。
- 未验证：无应用行为变化。

## 2026-10-31 macOS 录像合成提速与移动端仅在线播放（PR #81，`f41136d0`）

- 改动：`compose-indexed` NV12/异步解码，整节约 5.7 min；渐进合成与 ETA；Android/iOS 关闭录像下载；含 #74/#75。
- 原因/决策：用户授权合入；Bugbot 三条 Medium 记跟进不阻塞；admin bypass 合并。
- 验证：PR CI `41176398106` 四项 + windows-cli 全绿；合入后触发 KMP package `41178525742`。
- 未验证：其他芯片/DMG；Bugbot 所述失败注入与移动端残留任务 UI。

## 2026-11-03 原生下拉选单统一与课件/回放/邮箱玻璃顶栏（PR #95，合并提交 `f6296b0e`）

- 改动：新增 `AppleMenuPickerCard` / `AppleMenuAnchor`（`feature/shell/AppleMenuPicker.kt`，iOS 实现 `AppleMenuPicker.ios.kt`）：iOS 用透明 `UIButton` 弹系统 `UIMenu`（单选打勾、副标题、菜单内滚动），Android/桌面回退 Material `DropdownMenu`，iOS 读屏用逐项自定义操作。更新日志选版本、课件下载与课程回放选课、邮箱选文件夹改用它；课件/回放删掉“点击此处选择课程”按钮与选课 sheet，回放默认选第一门课。课件、课程回放、回放播放与下载、邮箱开启 `scrollUnderTopBar`，紧凑端改为单一 `TopScrollLazyColumn`/`TopScrollColumn`，宽屏只补顶部净空；邮箱数量行改为“共 N 封”。2.0.0 发布说明与内置更新日志（由 `scripts/sync-bundled-changelog.py` 生成）加一条优化。
- 回放修复：课节请求原在页面 `rememberCoroutineScope`，离开页面被取消后 `lessonsLoading` 残留，再进同一门课一直显示“正在读取课节”（`a65ce187`）。CodeRabbit 复审后（`05bdc4c6`）改为 `PlaybackScreenModel.selectCourse` 在模型作用域加载，换课或强制重试取消旧请求，未缓存课程排队等锁时也显示加载中，只有最新一次请求能复位加载标记。
- 文档：`DESIGN.md` 新增 6.1 下拉选单，并同步第 3 节例外表、控件表、禁止清单、自查清单与参考索引；从备份恢复 `docs/plans/design-legacy-cleanup.md`，更新 P1-1/P1-2（随 PR #92 合入）与 P2-1（邮箱、回放播放与下载、课件/回放列表已改）状态。
- 原因/决策：用户要求三处选择统一为更新日志样式、点击弹出 iOS 原生菜单、全平台默认第一门课并接玻璃顶栏，随后扩展到邮箱与回放二级页。用户授权管理员合并 PR #95 并触发 KMP 打包；本条日志按用户要求直接推送 main（普通推送，非强推）。
- 验证：`JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home ./gradlew :shared:desktopTest :androidApp:assembleDebug :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :shared:compileKotlinIosArm64 :shared:compileKotlinIosSimulatorArm64 --offline --no-configuration-cache --console=plain --continue` BUILD SUCCESSFUL（3m1s），共享测试 1367 项 0 失败 1 跳过；`PlaybackScreenModelTest` 4 项（取消后重进、换课替换旧请求、排队显示加载、真实 `PlaybackScreen` 默认选课跨 effect 重启）。签名模拟器构建，iPhone 17 Pro / iOS 27 深色实看四处原生菜单、选择切换、玻璃顶栏、回放详情穿栏、从卡片起拖可滚动、回放“进入 1 秒内返回再进入”可加载课节。PR CI 合并时 Android、Windows、更新日志一致性成功；CodeRabbit 首轮与对 `a65ce187` 的意见已处理，Codex 对 `1df89505` 无发现。合入后触发 KMP package run `41482057048`。
- 未验证：合并时 iOS compile/macOS security 检查仍在运行，CodeRabbit 对 `05bdc4c6` 的复审未出结论；浅色、大字号、Android/桌面实机、宽屏三栏回归、VoiceOver 自定义操作；回放“下载任务”视图未接玻璃顶栏。截图与日志在本机 `.artifacts/native-dropdown/`。

## 2026-11-04 本地 macOS 打包默认使用新版 SDK（`fix/macos-sdk-default`）

- 改动：本地 `:desktopApp:packageDmg` / `:desktopApp:createDistributable` 自动使用当前 Xcode 的 SDK 重编译主启动器，最低要求 SDK 27；优先选用标准路径的 Temurin 25。正式 CI 继续传入预编译启动器，Xcode 26 的安全检查显式走仅生成 App 镜像的模式。
- 原因/决策：旧本地包未传启动器参数，主程序仍用 SDK 14.4，macOS 红绿灯呈现旧样式。最新 CI build 151.1 的主程序已用 SDK 27.0，用户确认其外观正确。本次按用户要求基于 `0f4137ab` 单提交直接推送 main。
- 验证：`./gradlew :desktopApp:packageDmg --console=plain --max-workers=4` 无启动器参数构建成功。只读挂载 DMG，`xcrun vtool -show-build` 确认 SDK 27.0 / 最低 macOS 12.0，`codesign --verify --deep --strict` 通过。模拟 SDK 26.5 时脚本明确拒绝。安全检查任务 `:desktopApp:createDistributable -PmacosAppImageSmokeTest --dry-run` 成功且不调度重编译。
- 目视：用户确认本地测试窗口新版红绿灯通过，DMG 主启动器的代码段与测试窗口一致。测试只使用内置数据，已结束测试进程。日志在 `.artifacts/macos-sdk-default/`。
- 未验证：本轮未运行远端 CI，未在旧版 macOS 上运行新包。

## 2026-11-07 补记归档（2026-10-28）：课程回放、课件流式保存与作业富文本（PR #68–#75）

- 改动：
  - 课程回放与课件备用下载（PR #68 `a636d35c`、#69 `e0e8fa9a`、#70 `6d0609b5`、#72 `bdfb3297`、#73 `ff0968b7`）：新增课程回放独立入口（学校公开 HTTPS HLS）、纯 Kotlin TS→MP4 转封装与教师/课件双路高/中/低三档合成；Windows D3D11 硬件解码/缩放/编码与 AAC 保留、第 10 分钟 BMP 缩略图预览、保存结果“打开视频/打开文件夹”入口；iOS 灵动岛展开态高度统一、CITEL 折扣时间延后标绿与考试 sheet 测高、首页数据变动卡片移至临近截止下方；KMP package 构建标识生成。
  - 课件大文件流式保存与取消确认（PR #74 `901cf2ff`）：单文件/批量目录流式写入、进度与标注大小展示、取消导出三选一确认、Android SAF 树 URI 构造修复、Windows `IFileDialog` 原生面板。
  - 作业要求富文本保留换行与文字样式（PR #75 `dfc12d41`）。
- 验证：`:shared:desktopTest` 专项 138 项、`:windowsApp:windowsTest` 33 项及 RTX 4060 / Radeon 780M 整节双路合成与 5 轮硬件队列压测通过，成片 `ffmpeg -v error -xerror` 全解码退出 0；安全检查 CI 全绿。
- 未验证：Intel GPU 真机整节合成与多小时耐久压测。

## 2026-11-07 补记归档（2026-10-30）：首页 CITEL 折扣提醒与完成标记会话生命周期（PR #78 `89a998a0`、PR #79 `28cf03fa`）

- 改动：首页新增未来 48 小时内未完成 CITEL 折扣事件提醒卡片，并与本地完成/忽略状态联动（PR #78）；`AssignmentCompletionStore` 保存协程改由账号会话级作用域持有，避免页面退出取消落盘（PR #79）。
- 验证：`:shared:desktopTest` 首页与完成标记专项测试、跨平台安全检查 CI 全绿。

## 2026-11-07 补记归档（2026-10-31）：回放合成 Bugbot 修复与作业“忽略”交互重做（PR #83 `3a142cc6`、PR #84 `d3e84f78`）

- 改动：
  - PR #83：修复 #81 合入后 Bugbot 指出的合成失败清理、完成状态与移动端升级后残留下载任务 UI 三项问题。
  - PR #84：将作业卡片常驻“已完成”复选框重做为“忽略”交互（`AssignmentIgnoreUi.kt`）：手机左滑、桌面右键/长按菜单、详情页按钮、读屏自定义动作触发；已忽略项移入列表末尾默认收起的“已忽略 N 项”分组（alpha 0.62），底栏上方提供 4 秒临界阻尼撤销条；复用 `assignment.manualCompletion.v1` 存储键无缝兼容旧数据。
- 验证：`:shared:desktopTest` 1305 项（除 Windows 既有环境项外全过）、五目标编译与 PR CI 全绿。
- 未验证：宽屏课程平台独立页详情面板（`HomeworkDetailPanel`）仅靠右键菜单触发忽略。

## 2026-11-07 补记归档（2026-11-01）：午夜截止归日、离线更新日志、作业筛选拆分与全应用手机时区（PR #85–#89）

- 改动：
  - 午夜截止与日期筛选（PR #85 `cdd315ed`）：00:00 截止归入前一日 24:00，忽略分组遵守日期/课程/提交状态筛选。
  - 离线更新日志应用（PR #86 `1720ca77`）：应用页新增独立“更新日志”（`ChangelogWorkspace.kt`），接入 `TopScrollLazyColumn` 与液态玻璃顶栏；统一 `docs/releases/` 全部发布说明格式，由 `scripts/sync-bundled-changelog.py` 生成 `BundledChangelog.kt` 并在 CI 校验同源。
  - 作业筛选拆分与 2.0 更新日志重写（PR #87 `13b41b41`）：聚合、课程平台、物理在线/CITEL 筛选统一为 `AssignmentFilterControls.kt`（`AppleSegmentedControl` 拆分为“截止日期：全部/未过期/指定日期”与“提交状态：全部/未提交”，iOS 接 `UIDatePickerStyleCompact`，旧 `beforeDate` 自动迁移为 `untilDate`），底部显示当前忽略计数；重写 `v2.0.0-KMP.md` 并将条目拆为加粗小标题与正文。
  - 全应用按设备时区显示时间（PR #88 `ae8d1a2a`）：学校时间统一按北京时间解析为 `Instant`（`SchoolTime.kt`），展示与“今天/现在”按设备时区换算；课表、教室查询、小组件、实时活动仍按北京星期与节次排格，跨天标“前日/次日”，跨夏令时切换周在格内显示各自当地时刻；考试仅在原文给出结束时间时显示区间（`hasExplicitEndTime`）。
  - 物理在线草稿时间标签区分（PR #89 `64e4df86`）：`PhyVlabScreen.kt` 仅上传草稿未最终提交时标“上传”，最终提交后标“提交”。
- 验证：`:shared:desktopTest` 1350 项（1349 通过、1 跳过）、五端编译、iOS 签名模拟器（含 `SIMCTL_CHILD_TZ=America/New_York`）与小米平板实装验证通过，PR CI 全绿。
- 未验证：非东八区真机上的小组件与实时活动实机表现。

## 2026-11-07 补记归档（2026-11-02）：CI 按改动分流、系统警告框 `AppleAlert`、物理实验 IP 备用路径与作业回顶按钮（PR #91–#94）

- 改动：
  - CI 精简（PR #91 `68339b94`）：`kmp-security-check.yml` 按改动路径只跑受影响平台任务，Windows Agent CLI 冒烟并入安全检查。
  - 设计规范落地、系统警告框 `AppleAlert` 与 iOS sheet 测高（PR #92 `75bf624d`）：新增仓库根目录 `DESIGN.md`；新增 `AppleAlert`（iOS `UIAlertController`、Android/桌面 `AlertDialog`）替换全部一句话确认/警告/结果弹窗；iOS `AppleSheet` 对 `scrollableBody = false` 一律按正文测高（正文滚动用 `Modifier.sheetBodyScroll`），滚动视口到底边；修复物理在线最终提交核对 sheet 的“返回检查”按钮；成绩页 `courseTypeColors()` 统一转调 `CourseCategoryPalette`。
  - 物理实验 IP 备用路径（PR #93 `d8d3d6a3`）：主域名 `http://wlsy.bjtu.edu.cn/` 获取登录页失败或 6 秒超时后自动回退 `http://59.64.5.228/`，密码 POST 只提交一次且固定在选定端点；登记 `docs/security/physics-lab-ip-backup-2026-11-02.md`。
  - 作业列表回到顶部按钮（PR #94 `d4de210c`）：四个作业列表共用 `AssignmentListWithScrollToTop`，滚过约一屏后显示 44.dp 视觉 / 48.dp 点击区域的圆形回顶按钮，动态预留撤销条净空。
- 验证：`:shared:desktopTest` 1363 项、五端编译、iOS 17 Pro 模拟器深/浅色实看警告框与定高 sheet、匿名 GET 验证物理实验 IP 200 响应，各 PR CI 全绿。

## 2026-11-07 补记归档（2026-11-03）：iOS 回放预览首帧与液态玻璃回顶按钮回弹修复（PR #96，合并提交 `0f4137ab`）

- 改动：iOS `SafeAreaComposeHost` 通过 `NativeScrollController.setOverscrollTranslation` 将 UIKit 回弹位移仅作用于 `TopScrollLazyColumn` / `TopScrollColumn` 内容图层，悬浮回顶按钮不再随列表回弹移动；iOS 回顶按钮改用原生 `UIButtonConfiguration.glassButtonConfiguration` + 18pt SF Symbol `arrow.up`（旧系统回退 `systemMaterial`）；回放预览显式静音启动 HLS 解码并跳至第 10 分钟（短片取中点），等待 `requestVideoFrameCallback` 首帧绘制后再暂停。
- 验证：`node scripts/tests/test_playback_preview.mjs` 3 项通过，`AssignmentScrollToTopTest` / `TopScrollContainersTest` 10 项全过，用户确认 iOS 实机目视检查通过，PR CI 全绿。
- 未验证：学校真实 HLS 在 iOS 真机上的首帧黑屏消除待后续使用观察。

## 2026-11-07 上传弹层文件拖放、本机 CLI 交作业与统一作业详情/远程增量同步（PR #97 `23309e47`、PR #98/#99 `d7df0f1b`）

- 改动：
  - 上传弹层拖放与本机 CLI 交作业（PR #97 `23309e47`）：桌面端课程平台、物理在线、CITEL 上传弹层支持拖入文件（`Modifier.fileDropTarget`），选择器与拖放共用 `readLocalFiles` 限制单次总大小 200 MiB；本机 CLI 新增 `bjtu homework show <id> [--out <目录>]` 与 `bjtu homework submit <id> --file … [--as …] [--note …] [--replace] [--yes]`（仅本机课程平台，默认预览，`--yes` 执行提交，覆盖需 `--replace`，进程内串行执行，提交前后同步校验）；CI 新增 Gradle 发行包独立缓存并将下载超时延至 60 秒。
  - 统一作业详情、老师附件与远程快照按设备增量上传（PR #98/#99 `d7df0f1b`）：新增 `AgentAssignmentDetailService` 统一课程平台、物理在线、CITEL 作业详情与老师附件（缓存在账号 metadata `agent.assignment_details.v1`，未交未截止作业同步时每轮最多补 15 项并带失败退避，同一批物理在线详情同步最多恢复 1 次会话；MCP 新增 `request_assignment_detail` 与 `get_assignment_attachment`）；远程快照改为 `PATCH /api/v1/device/snapshot` 按设备基线增量上传，老师附件（≤5 MiB，每设备配额 64 MiB）按 1 MiB 分块存入 D1（迁移 `0003_attachments.sql`）。
- 原因/决策：解决 ChatGPT 远程查询物理在线只有标题和截止时间、缺少题面与附件的问题，以及桌面端快速拖放上传和本机 Agent 受控交作业需求。PR #98 合并时因目标分支未切回 `main` 先合入了 `#97` 分支，随后由同一提交 `d2e12747` 创建 PR #99 合入 `main` 并删除旧分支。
- 验证：macOS DMG 本地安装实测文件拖放与 CLI `homework show/submit` 通过；Codex 与 CodeRabbit 在 #97、#98 上的审查问题（串行提交、无窗口缓存初始化、物理在线草稿/CITEL 提交状态判定、分块流式限流、重定向白名单校验等）全部修复并回归通过；`kmp-security-check` 6 项检查全绿。
- 未验证：Windows 实机文件拖放；物理在线真实页面老师附件解析（受学校登录变更阻塞）；私人远程 Site 重新部署与 D1 迁移 `0003` 的线上实测。

## 2026-11-20 2.0.1-KMP 正式发布（Build 46，直接推送 main）

- 改动：发布提交 `43aaf0bc` 与正式标签 `v2.0.1-KMP`。Android/macOS/Windows 对学校缺失中间证书启用三层自动补链，继续使用系统证书链与域名校验。登录页增加版本信息、仓库入口和未登录更新检查。私人 Site 模板、应用内更新日志和文档对齐正式版本。
- 发布：GitHub Actions `44734983730` 四端打包及 GitHub Release 成功，实际附件标识 `build157.1`。Gitee 自动同步上传 APK 后在 IPA 上传超时，本机从 GitHub 下载 IPA 并复用 Downloads 中的 DMG/MSI 补传。匿名下载四个 Gitee 附件的字节内容与 GitHub SHA-256 一致。仓库和两边 Release Notes 均写入四端直链。
- 验证：`python3 scripts/sync-bundled-changelog.py --check`、Site 模板 `npm test`（86 项）、镜像脚本单测（16 项）。本地此前执行的 `:shared:desktopTest` 共 1619 项（1618 通过，1 跳过），Android Debug 与 macOS、Windows、iOS 两个目标的 Kotlin 编译通过。正式包由 Actions 生成。
- 未验证：未安装本次正式包实测。本地 iOS 签名模拟器构建在用户明确要求后取消，模拟器已关闭，未安装或启动 App。

## 2026-12-09 线上私人 Site 与 canonical 插件升级至 2.0.4-Alpha

- 改动：把已部署的私人 Site「交大自由行｜私人远程查询」（`appgprj_6ad9b56e35188191a19f3988ced54e6d`）从 2.0.1-KMP 增量升级到 2.0.4-Alpha。按 SETUP 的宽松匹配规则确认唯一匹配 Site，在独立目录 `.artifacts/site-deploy-2026-12-09/.sites-checkout` 打开原源码，用本地 `multiplatform/remote-site-template` 覆盖 `src/`、`fixtures/`、`migrations/`、`drizzle/`、`plugin/`、`scripts/`、`test/` 及文档/清单，保留 `.openai/hosting.json` 的 `project_id`、D1 绑定与 MCP 能力，以及环境变量 `OWNER_PRIVATE_BOOTSTRAP=true`、secret `SITE_DEVICE_ACCESS`。同一 canonical 插件 `plugin_asdk_app_sites_966721eea194819196243f9e6759b1a1` 更新到 2.0.4-Alpha，Skill 同步为本地 2.0.4 版本，App 绑定、名称、描述、logo 与界面配置原样保留，未新建第二个 Site 或插件。
- 部署：Sites 源码推送 `e00df19b0c2ae3425bc514d258de586c0e6c2861`，saved version `appgprj_6ad9b56e35188191a19f3988ced54e6d~appgver_2b516177a60881919673f5b3ebeaca71`，deployment `appgdep_6b1949c35f4c8191b2da83322f2d6af1` 终态 `succeeded`、`has_mcp=true`。插件 release `pluginrel_6b194a4bd3dc8191820bf29f1c28e5d7`。站点 URL 不变：https://bjtu-agent-remote-baizhou-2026.zjgworkpsn.chatgpt.site 。
- 验证：独立 Site 目录 `node --no-warnings --test test/*.test.js` 107/107 通过，`node scripts/build.mjs` 成功且产物含 0005/0006 迁移。发布后 D1 `template_meta.schema_migration=0006`、`manual_assignment_schema=2`，`owner_user_id` 保留（平台在发布时自动按 drizzle 目录补跑迁移，未手工改库）。带服务令牌读取 `GET /api/v1/health` 实测 HTTP 200，`{"templateVersion":"2.0.4","releaseVersion":"2.0.4-Alpha"}`。插件文件读回确认版本 2.0.4-Alpha、Skill 8014 字节、`.app.json` 绑定与 logo 未变。
- 原因/决策：线上站点此前停在 2.0.1-KMP（迁移只到 0004，手动作业接口会返回「请更新服务端」），与 2.0.4 开发主线的 13 工具、手动作业 schema 2、数据总览页不一致；按模板 SETUP 走增量升级，保护既有绑定与数据，不重建实例。
- 未验证：线上 MCP 工具调用需要用户登录的平台身份，服务访问令牌不能代替，未用令牌绕过；当前会话没有本站宿主工具，未执行 get_status 实调。已配对设备无需重新配对，但本次没有在真机 App 上实际上传/查询验证。公开模板 main 与 App 正式版不因本次私人部署改变。

## 2026-12-10 原地升级私人 Site 至 0007（Site v8，2.0.4-Alpha）

- 改动：在原 Site（`appgprj_6ad9b56e35188191a19f3988ced54e6d`）基于其 `e00df19b0c2ae3425bc514d258de586c0e6c2861` 增量提交 `5bf3a0dd668c16852bf0ee72e846554e59ac26b3` 并部署。保留 Site ID、owner-only 访问策略、D1 `DB` 与 MCP 能力；D1 自动从 `0006` 升至 `0007`，保留 6 台设备、6 份快照、14 个附件。
- 部署：Site version 8，deployment `appgdep_6b198f5ba9a081918d6669d2f28b755e`，状态 `succeeded`，URL `https://bjtu-agent-remote-baizhou-2026.zjgworkpsn.chatgpt.site`。
- 验证：独立 Site 副本 `npm test` 120/120 通过，`npm run build` 通过。登录浏览器实测 `/api/v1/health` 200、`releaseVersion=2.0.4-Alpha`、`templateVersion=2.0.4`；`/dashboard` 显示未来 7 天 DDL 和手动作业入口，全部筛选下可见已忽略分组。手动作业创建、完成、删除均返回 200，测试项以删除墓碑留存；`/api/v1/owner/user-state` 读写成功并清除临时忽略状态。`get_homework` 默认 limit=50，`get_status` 报告模板 2.0.4。源码 MCP 列表含 18 个工具；部署后的 `/mcp` 匿名直连被私有访问层 401 拦截，未绕过登录。
- 原因/决策：在指定测试分支 `feat/remote-site-template-refresh`（`28ee152a2d67bd01298a940fd51eb609942a4f1d`）的独立副本构建离线包并更新 Site 自有源码仓库；没有触碰 GitHub `main`，没有清空/重置 D1，也没有轮换设备 Token。
- 未完成：canonical 插件仍为 `2.0.5-Alpha`，新 SKILL 未同步。Plugin Creator 的 `update_plugin` 明确拒绝从当前版本降到 `2.0.4-Alpha`（`Plugin version must be greater than the current version`）；需要平台支持的历史 release 回滚才可按原版本号对齐。线上 MCP 的 18 工具列表未通过宿主连接单独验收。

## 2026-12-17 README 新增 Star 趋势板块（直接推送 main）

- 改动：根目录 `README.md` 末尾新增「⭐ Star 趋势」板块，使用 star-history.com 的 SVG 曲线，按 GitHub 浅/深色主题切换，点击跳转交互式 Star History 页面；仅文档改动，不涉及代码、版本号或发版。
- 原因/决策：用户要求在 README 增加 Star 趋势板；直接提交并推送到 `main`。
- 验证：star-history SVG 接口（默认/深色主题）返回 HTTP 200、`image/svg+xml`；README 保持 CRLF；`git diff --check` 通过。文档改动未运行构建或测试。
- 未验证：未在 GitHub 页面实际目视 README 渲染（依赖 GitHub 的 HTML `<picture>` 渲染及 star-history 服务可用性）。

## 2026-12-16 2.0.4-Expressive 正式发布（PR #114，标签 `v2.0.4-Expressive`，Build 189.1）

- 改动：`feat/2.0.4-dev` 经 PR #114 合入 `main`（合并提交 `e9bee6cd`），打标签 `v2.0.4-Expressive` 并发布 GitHub Release。对外新增 Material 3 Expressive 外观（15 组配色、壁纸取色、液态玻璃、侧栏模糊）、首页小花、手动添加作业、ChatGPT Site 跨设备同步、空间管理、登录账号配置引导与测试性应用内更新；优化 B 站式课程回放、离线查看与日程作业排序；修复图书馆续借登录失效与物理在线完成态。四端产物：Android arm64 APK、Windows MSI、macOS DMG、iOS 未签名 IPA。
- 原因/决策：按 `docs/releases/v2.0.4-Expressive.md` 与 Release 正文对外发布；macOS 包未经 Developer ID 公证、iOS 需自签侧载，均在发布说明中写明。同步升 Site 模板至 2.0.4（`UPGRADE.md`）。
- 验证：发布说明与应用内离线更新日志由 `scripts/sync-bundled-changelog.py --check` 校验；四端包由 `kmp-package.yml` 构建并上传 Release（APK 7,857,815 字节 / IPA 27,071,618 / DMG 82,079,733 / MSI 83,603,456）。2026-12-18 复核四个 `releases/download/v2.0.4-Expressive/...` 直链均返回 HTTP 200。
- 未验证：未在真机逐项执行 `docs/plans/2.0.4-pending.md` 的真实环境验收清单（窗口材质、课程回放锁屏/全屏、iOS 导航壳玻璃、低端机色卡耗时等）。

## 2026-12-18 宣传页与海报改为 main:/docs 发布，2.0.5 站点留在开发分支（PR #115）

- 改动：把宣传页从独立 `gh-pages` 分支迁到 `main:/docs`。`main` 侧新增 `docs/index.html`、`docs/.nojekyll`、`docs/assets/`（`poster.jpg`、`share.jpg`、`app_mark.png`、30 张截屏），同步更新 README 引用的 `docs/images/promo.jpg`（PR #115，提交 `8328e040`，合并 `3108eb9f`）。页面保持原布局与视觉，版本改为 `v2.0.4`；移除「自习室 2D 选座 / 2.0.5 NEW」卡片与相关文案，改为 2.0.4 的「首页小花」卡片；替换含 2.0.5 信息的截屏（删 `tablet-library-seat`、登录页版本标签改为 `v2.0.4`、应用中心「自习室座位/电费缴纳」瓦片改为 2.0.4 已有入口）；四个平台下载按钮固定指向 `releases/download/v2.0.4-Expressive/...`，不再用 `/releases/latest`；分享预览改为 1200×630 `share.jpg` 并补齐 OG/Twitter 元数据；实际渲染导出 2200×6895 新海报。`feat/2.0.5-dev` 侧同步对齐同一目录结构（`517fe91f` 合入 main、`9b4d353f` 迁移 2.0.5 页面与素材），2.0.5 可编辑脚本与说明移到 `scripts/promo/`，移除旧 `docs/promo/` 与 `.github/workflows/pages.yml`。
- 原因/决策：只让正式版 2.0.4 对外可见，2.0.5 未发版内容不提前公开；不新建长期发布分支，Pages 来源改为 `Deploy from a branch → main → /docs`。旧 `gh-pages`（`0b2959b4`）35 个文件与备份的 `docs/promo` 逐文件 blob 完全一致，确认无独有内容、无未合 PR、无 workflow 依赖后删除。本地可恢复备份在 `.artifacts/promo-backup-20261218/`（Git bundle、源码/站点 tar、Pages 配置与 PR 快照）。
- 验证：Pages 构建 `built`（commit `3108eb9f`）；线上 https://jasonzhang1225.github.io/BJTUselfService-KMP-Refreshed/ 首页 HTTP 200、标题含 2.0.4-Expressive，正文 `v2.0.4` 命中、`2.0.5`/`自习室`/`/releases/latest` 均 0 命中；29 个本地引用、海报、分享图与 4 个安装包直链全部 HTTP 200；Playwright 实测 1440×900 / 390×844、浅/深色，无横向溢出、无 JS 报错、32 张图片全部加载、平台 Tab 与外观弹层可用。
- 未验证：手机侧为移动视口模拟而非真机浏览器；微信/社交平台分享卡片缓存未做外部抓取验证。

## 2026-12-18 合入图书馆座位小花 V3 并清理本地分支与工作树

- 改动：`t3/library-seat-flower-v3` 合入 `feat/2.0.5-dev`（`b114c8f9`，45 个文件）：新增 `LibrarySeatCheckIn`（签到窗口与跨午夜判定）与预约缓存入口、Agent 数据集 schema 3 可选 `library` 与 `library` CLI 查询、远端可选 `RemoteScope.LIBRARY`（默认关闭）、Site 协议/查询/MCP `get_library`、Worker 与 KMP 小花 V3（个人图书馆桶仅本地生成、公开投影剥除 `libraryBuckets`）。随后把 `t3/public-data-encrypted-sync` 工作树未提交的 `memory.md` 内容并入主线并提交（`9339eacc`）。
- 原因/决策：按用户要求把所有本地分支收口到 2.0.5 主线后删除工作树与引用，`feat/encrypted-personal-sync` 与 `feat/public-data-source` 保持原样不动。删除 `t3/public-data-encrypted-sync`（其提交已在主线，仅剩 `memory.md`）、`t3/library-seat-flower-v3`（已合入）、`t3/landing-page-theme-nav-fix`（旧 gh-pages 孤儿历史，已被新站点替代，未合并）、`chore/promo-2.0.4`（PR #115 已合并）；远端删除 `chore/promo-2.0.4`，本地 `main` 快进至 `origin/main` `3108eb9f`。
- 验证：合并无冲突；`git status --short` 为空；远端只剩 `main` 与 `feat/2.0.5-dev`；保留的两个原型分支工作树与未提交改动未被触碰。
- 未验证：合入后未重跑 Gradle 全量测试，沿用 library-seat 原分支的验证记录（Worker `npm test` 94/94、Site `npm test` 141/141、KMP 定向 9 个测试类通过）；iOS/macOS 原生目标未在本机验证。

## 2026-12-18 2.0.4 阶段文档全部完成归档，清理 docs 与 memory 历史堆积

- 改动：`docs/plans/2.0.4-pending.md` 按用户确认**全部完成**后删除；`2.0.4-appearance-plan.md`、`m3-expressive-research.md`、`m3-expressive-redesign.md`、`wave-d-audit-and-plan.md`、`wave6-playback-and-storage.md` 归档至 `docs/archive/2.0.4-plans/`（新增 README 标记全部完成），`docs/plans/` 只保留说明 README。更新 `docs/README.md` 索引与 `DESIGN.md` 中的两处设计文档链接（由 `docs/plans/` 改为 `docs/archive/2.0.4-plans/`）。`memory.md` 从 195 行重写为当前状态摘要，2.0.4 已完成事项移入本日志。`docs/releases/v2.0.4-Expressive.md` 及 `docs/releases/` 全部保留（由 `kmp-package.yml`、`sync-bundled-changelog.py`、`BundledChangelogTest` 消费，禁止重命名或删除）。
- 原因/决策：`memory.md` 长期追加已堆成历史账本；2.0.4 已发布，2.0.4 阶段单独计划应只作归档参考；按用户要求文档标记为全部完成。
- 验证：`docs/plans/` 无残留 2.0.4 计划文件；`git diff --check` 通过；归档文件仍在同目录内互链有效；未运行构建或测试（仅文档改动）。
- 未验证：本轮改动尚未提交，待用户审阅后提交。

## 2026-12-24 macOS 更新后重复启动（PR #123）

- **macOS 更新后重复启动**：换包脚本仅强制启动一次，失败时普通 open 兜底。临时包模拟启动已受理但进程不可见，旧脚本 10 次、新脚本 1 次。JDK 21 `:shared:desktopTest --tests '*MacosAppUpdateTest*' :desktopApp:compileKotlin :windowsApp:compileKotlinWindows` 通过。未替换安装版，未实测真实钥匙串弹窗。从旧版自动升级仍由旧脚本执行。
