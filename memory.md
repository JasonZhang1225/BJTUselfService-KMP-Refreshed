# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-07）
>
> - **首页状态卡重构进行中（2026-12-07 晚）**：工作树 `t3-1b0315d5`（分支 `t3/refactor-course-status-card`，基于 `feat/2.0.4-dev` 顶端）有未提交的 9 文件改动——锚点卡 FlClash 花瓣构图重构，桌面/Android/Windows 编译与全量 desktopTest（已知基线）已过，iOS 编译待 CI/Mac；见「进行中」首条。
> - **工作树清理（2026-12-07 下午）**：4 个 `t3/*` 工作树分支已全部合入 `feat/2.0.4-dev`，工作树与分支均已删除（另清掉一个非 git 空残留目录 `t3-6b0b1d74`）。`t3/fix-login-course-ui`（`aa7501d1`）fast-forward 合入；另三条分支的代码此前已 cherry-pick 合入，本次真合并只记录历史，冲突一律取本分支版本（memory 收束决定 + 本分支较新迭代），合并后代码树与 `aa7501d1` 完全一致（`git diff aa7501d1 HEAD` 为空），无需重验。Windows 删工作树时开启了 `git config core.longpaths=true`（本机仓库配置）。`feat/2.0.4-dev` 仍未推送。
> - **arm64 release APK 已重打（2026-12-07 14:23）**：`BJTUSelfService-KMP-2.0.4-Alpha-build49-arm64-v8a.apk`（7.4 MB，versionCode 49，签名 v2 指纹 `5D0DABC3…66C773` 与正式上传密钥一致）已覆盖 `C:\Users\zjg\Downloads` 同名文件并更新 `.artifacts/release-2.0.4/SHA256SUMS.txt`（APK 行改为 `52c8b2c9…fcff2`，注明含本轮修复）。**注意**：MSI/DMG/IPA 仍是 10:57–01:2x 的旧构建，不含本轮 commonMain 改动；需要时须重打（IPA/DMG 依赖 Mac）。
> - **当前分支**：`feat/2.0.4-dev`，版本 **2.0.4-Alpha / Build 49**。2.0.4 开发收口：**唯一未完成项是 Wave 6 课程回放播放器的多平台验证**，其余（Wave A–E、FlClash 玻璃、Wave 5 外观配色、Wave 6 存储占用、Wave 7 手动作业）均**基本完成**。
> - **本轮 UI 微调（2026-12-07 上午，用户逐张截图反馈，纯前端不改功能）**，提交 `9928f7e2` / `02f36e62` / `4b3d07f4`：
>   1. **首页实时活动入口**：左侧那条雷达胶囊（开启后固定用课程类别色，看起来“变红”）改为锚点卡**右下角的饼干纸片**（MD3 `Cookie12Sided`，开启时填类别色 + 暂停双竖条，待机时取 `controlSurface` + 无线波纹），按下走 `expressivePress` 弹簧回弹。布局改为 `Box` 叠放，纸片 `align(BottomEnd)` 并向外偏移 12.dp 贴角；`LiveActivityChip` 删除。
>   2. **倒计时永远单行**：`countdownLabel` 文本改 `maxLines = 1` + `softWrap = false` + `TextAutoSize.StepBased(displaySmall… → headlineSmall…)`，修掉「还剩 1 小时 42 / 分」的折行。
>   3. **侧栏折叠态对齐与焦点描边**：折叠钮原来按展开宽度右缘 + offset 定位，**整块被 `clip` 裁掉（实测语义框 0×0，等于消失）**；改为 Layout 按当前可见宽度求圆心（折叠 37.dp、展开 188.dp，两态与菜单图标列同一条竖线）。`expressivePress` 的焦点描边改为内缩 1.dp 绘制，不再被侧栏裁掉一条边。
>   4. **登录页底部按钮固定两行**：`FlowRow` 改 `Column { Row(版本 + 检查更新); Row(GitHub + Gitee) }`，并在「检查更新」上加 `widthIn(min = 96.dp)`；此前「正在检查更新…」变宽会把两个仓库链接挤到第二行，同一页面一会儿一行一会儿两行。
>   5. **侧栏折叠态图标居中**：菜单行左内距 13.dp → 15.dp（胶囊 54.dp、图标 24.dp，圆心从 25.dp 回到 27.dp，与账号头像 9+18=27 一致）。
>   - **验证**：`:shared:desktopTest` **1872 项 7 失败**（仍是 6 项已知 Windows 环境项 + `IndependentAssignmentScrollToTopTest` 干净基线同样失败，无新增）；`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:androidApp:assembleDebug`/`assembleRelease` 通过。新增回归 `HomeLiveActivityPaperRenderTest`（倒计时单行 + 饼干按状态上色）、`AppSidebarCollapsedAlignmentTest`（折叠钮与菜单图标圆心差 ≤2.dp + 选中行不出可见宽度）、`LoginScreenRenderTest.updateActionsKeepTwoFixedRowsInBothStates`（用窄宽度反向验证过：旧 FlowRow 实现会让 Gitee 从 y=210 掉到 y=378 而失败）。
>   - **未验证**：**iOS 编译**（Mac `192.168.10.100` 从 08:40 起 22 端口超时，疑休眠）；**实机目视**（平板 `6c5a737e` 安装前掉线，`adb devices` 为空）。渲染证据在 `.artifacts/live-activity-paper/` 与 `.artifacts/sidebar-collapsed/`。
>   - **新包（2026-12-07 10:57）**：按用户要求重打 Android release APK 与 Windows MSI，已覆盖 `C:\Users\zjg\Downloads` 同名文件并更新 `.artifacts/release-2.0.4/SHA256SUMS.txt`：APK `045b4d56…`（7.1 MB，versionCode 49，v2 签名指纹 `5D0DABC3…C773` 与正式上传密钥一致）、MSI `51cfa5e2…`（88 MB，ProductName「交大自由行 KMP」、ProductVersion 2.0.4）。已用 R8 前的 release class 复核新代码在包内（`LoginAboutAndUpdateActions` 带两个 `RowScope` lambda、零 `FlowRow` 引用；`SidebarExpandedToggleCenter` / `SidebarCollapsedIconCenter` 存在）。IPA/DMG 仍是 01:2x 的旧构建，需 Mac 回线后重打。
> - **四端发布包已在本机构建并分发（2026-12-07 01:25）**：Windows 宿主编出 Android release APK（7.1 MB，签名 v2，versionCode 49）与 Windows MSI（88 MB，ProductVersion 2.0.4）；Mac 宿主编出未签名 IPA（25 MB，ad-hoc 签名 + App Group entitlements 已验证）与 DMG（87 MB，`hdiutil verify` 通过）。四个产物已放到 Windows `C:\Users\zjg\Downloads` 与 Mac `~/Downloads` 各一份，两处旧包（`wave6fix3` APK、`androidApp-*-debug.apk`、`kmp-*.zip`、`wave6` IPA 及 zip）已清理，`SideStore.ipa` 保留。SHA-256 见 `.artifacts/release-2.0.4/`。注意：这批包**早于本轮五处 UI 微调**，需要新包时应重新打包。
> - **验证**：`:shared:desktopTest` 1867 项 7 失败（6 项已知 Windows 环境项 + `IndependentAssignmentScrollToTopTest` 在干净基线同样失败）；`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:androidApp:assembleRelease` 通过；Mac 上 `:shared:compileKotlinIosArm64` + `:shared:compileKotlinIosSimulatorArm64` + `:shared:iosSimulatorArm64Test` 通过，`xcodebuild` Release 构建 `BUILD SUCCEEDED`。APK 已 `adb install -r` 到小米平板 `25091RP04C`（原版本同签名，登录与缓存保留），启动后停留首页、无崩溃。
> - **三个工作树已合入**（cherry-pick，逐条落在本分支）：`t3/md3-expressive-ui-polish`（`c099f3b5`：登录页 Expressive 图形标识 + 色卡接入、非 iOS 选单 20.dp 圆角、移除 1.8.6 启动弹窗）、`t3/perf-home-refresh-smoothness`（`9b801613`：首页缓存展示与刷新体验）、`t3/fix-narrow-calendar-scrolling`（`65768d41`：桌面窄屏课表切周复用宽屏触摸板逻辑）。三条分支的 `memory.md` 改动未合入，状态统一在本文件收束。
> - **文档收束**：新增 [`docs/releases/v2.0.4-KMP.md`](docs/releases/v2.0.4-KMP.md) 并重新生成 `BundledChangelog.kt`；看板 [`docs/plans/2.0.4-pending.md`](docs/plans/2.0.4-pending.md) 只留 Wave 6 播放器验证。`DESIGN.md` / `AGENTS.md` 本轮**未被代理改动**。

> ## 待解决（唯一）
>
> - **Wave 6 课程回放播放器未做多平台验证**：真实学校流双路播放与主从同步、跨次续播、倍速、锁屏/全屏手势、全屏亮度音量、读屏门控、iOS 真机与 Android 模拟器实际播放，全部未验收。
>   - 现状：代码与单元/渲染测试在 Windows 与 Mac 上通过（`:shared:compileKotlinIosArm64`、`:shared:iosSimulatorArm64Test` 1094 项 0 失败；桌面 198 项仅已知软链接 1 项失败；`:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 通过）。
>   - 期间已修：安卓课节详情改二级页、播放器「更多」改内嵌面板、iOS 手势能力注入（`isKeyWindow` 与通知观察者签名）。
>   - 未验证原因：Windows 主机不能构建 Xcode 与跑模拟器；Android 模拟器进程中途掉线，页面仅在探针里目视过。
>   - 下轮范围外：后台播放、锁屏媒体控制、画中画（依赖引擎脱离 Activity/ViewController）。

> ## 2.0.4 已完成功能组（详见 `history_full.md` 与版本说明）
>
> - **Wave A–E / FlClash 液态玻璃**（`06801344`、`55ba62e4`、`f5151aae`、`1b6810fe`、`9ad31ac1`）：Material 3 Expressive 全量接入、语义表面角色、非 iOS 磨砂壳层与悬浮底栏、顶栏渐隐与顶部刷新横条、外观页色卡网格、侧栏折叠与拖拽力度。
> - **Wave 5 外观与配色**（`3c18f8c3` + 本轮补齐）：HCT 零依赖取色引擎、15 组色卡、纯黑与主题模式、语义色系统、独立「外观」页。
> - **Wave 6 空间占用**（`239acf90`、`57a9ca17`）：二级页面、三段互斥口径、11 分类、1000 进位。
> - **Wave 7 手动作业**（`c9784f68`）：本地界面、日期与时间选择、多设备云同步、数据库 schema 4→5、Site schema 2（`0006`）。
> - **首页加载与同步体感**（`9616d38d`、`d3db6e9a`、`9b801613`、`58b92f17`）：静默登录与本地缓存并行、顶栏同步只看主干来源、物理在线逐门发布、周历投影缓存、完成状态不误报。
> - **登录与更新**（`c099f3b5`）：登录页 Expressive 图形标识接入色卡、非 iOS 选单统一 20.dp 圆角、删除 1.8.6 启动版本说明弹窗（历史 ack 字段保留，schema 不变）。

## 进行中 / 待处理

- **首页状态卡重构为 FlClash 花瓣构图（2026-12-07，工作树 `t3-1b0315d5`，分支 `t3/refactor-course-status-card`，未提交；两轮反馈已改完）**：按用户四张截图 + 长篇规格，把首页锚点「正在上/下一节」卡从实心 primaryContainer 改成 FlClash CurrentOutboundCard 同款多层景深（方案经用户确认：MediumBouncy 松手弹簧、跟进卡一并改、装饰按钮开课程详情）。9 文件（HomeNowCard 全重写、LiveActivityButton 花瓣化 + morph/旋转、HomeNowSession 倒计时拆裸时长、ExpressivePress 加 releaseSpec、桌面/iOS/Android 三 actual、渲染测试重写）：
  1. **卡底**：`contentCard` + `outlineVariant` 0.45 描边 + 28.dp 圆角，不再实心主题色；背景 cookie12（高×1.15，Surface 按卡形裁切）**只在首卡**：课中按 30°/3.3s 分段慢转 + 切换时 FlClash 原味 30°+12% 脉冲（450ms easeOutBack），待开始静止保持克制，跟进卡干净纸面。
  2. **信息容器化（全卡零 `·`）**：状态行（书图标 + 正在/即将上课 + secondaryContainer 胶囊 进行中/待开始）→ 课名 titleLargeEmphasized（22sp 第一焦点，≤2 行）→ 胶囊行（地点图钉/教师人形 nestedSurface 胶囊 + 性质 courseCategoryColors 胶囊，UNKNOWN 不显示）→ 键值时间区（距离下课/上课 + 上课时间，tnum 等宽）。
  3. **花瓣按钮**：`Morph(circle↔cookie9)` 450ms easeOutBack/easeInCubic + 40° 转体；开启=primary+铃铛波纹慢转（40°/2.2s 分段），关闭=controlSurface 圆+铃铛斜杠停转；按压缩放 0.92、松手 Spring.DampingRatioMediumBouncy（expressivePress 新增 releaseSpec 参数）；触感 LongPress。槽位 84（iOS UIKitView frame 同步改 84）。「实时活动提醒」分组标题加进 Android 菜单顶部；类别色不再上按钮（进性质胶囊）。装饰降级态进度环轨道透明度 0.32→0.45、描边 0.11→0.12（用户反馈过淡）。
  4. **第二轮反馈（同日晚）**：跟进卡由紧凑小行升级为**与锚点同骨架的完整卡**（状态行放胶囊、课名放大、底部键值区补齐距离上课/上课时间）——旧渲染的“待开始”小卡缺时间区、徽章挤课名行已修；宽屏（≥720dp）恰好两条日程并排双列、否则竖排 12dp 堆叠。**核对结论**：`pickHomeNowSessions` 本来就返回全部并发进行中会话（无 firstOrNull 吞数据），旧版只是渲染层把第二条压成小行；考试/作业日程不在 `nowSessions` 组装范围（只在周历/当日日程），纳入“正在进行”属行为扩展，待用户单独拍板。
  5. **第三轮反馈（同日晚）**：进行中卡片背景花瓣按卡序**错落换形**（`HomeBackdropStyle`：index%3 → Wave=cookie12 贴右上 / Clover=Clover4Leaf 贴右下、反向 −90°/6s 慢转、直径 0.92h、上缘约按钮中线 / Diamond=PuffyDiamond 贴右侧偏下、90°/7s），待开始一律保持第 1 套克制静止样式；键值标签改「距离开始」（用户两轮措辞）；跟进卡不再用 GroupedCardRow。双卡测试加像素断言（第二张卡 6% 染色区在右下、右上条带为零；容差 ±2 避开圆角描边 AA——lerp 回算与 Skia 抖动会差 ±1，不能精确相等），另出三卡渲染图 `multi-ongoing-trio.png`。
  6. **iOS 实时活动环形进度方向（同日晚）**：用户真机截图（灵动岛收起态 `LiveRing`）显示系统 `.circular` 样式 12 点起**逆时针**填充、看着像剩余时间倒走；要求统一进度条走法。曾试过整段重写为 trim+TimelineView，用户明确「别把 iOS 搞坏了，iOS 是正常的」后**撤销重写**，改为最小改动：系统 `ProgressView(timerInterval:, countsDown: false)`（每秒自动更新机制不动）加 `.scaleEffect(x: -1)` 水平镜像翻成顺时针，课程图标移出镜像层用 `.overlay` 叠回正立。App 内 `drawProgressRing` 本来就是 12 点起顺时针、走过部分填色（渲染图放大核对过），两端现已同向。**Swift 只能 CI/Mac 编译验证**。
  5. **降级**：桌面/Android 16 以下/iOS 无宿主 → `DecorativePetalButton` 装饰花瓣（课中进度环/课前时钟），点击打开课程详情。
  - **验证**：`:shared:desktopTest` 最终全量 **1875 项 7 失败**（= 已知 Windows 基线：桌面代理 3 + Mac 卸载 2 + 软链接 1 + 回顶 1，无新增；中途一次 AgentCitelTest 偶发失败单独复跑通过）；`:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 通过。渲染回归 6 用例（倒计时单行/胶囊层级零中点/待开始文案/双事件进行中·手机+宽屏/三卡错落/花瓣三态填色），证据在 `multiplatform/.artifacts/live-activity-paper/`（浅+深、两态、双卡竖排+并排、三卡 PNG；`ring-zoom.png` 为 App 内进度环方向核对放大图）。
  - **未验证**：**iOS 编译**（Mac 仍关机，`LiveActivityButton.ios.kt` 改动只能等 CI/Mac）；**Android 实机/模拟器目视**（渲染测试 PNG 代替；登录态模拟器没跑）；菜单分组标题的 iOS UIMenu 样式（iOS 26 `.header` 选项待编译时确认）。DESIGN.md §8 冲突条款等真机验收后统一更新。提交与 PR 待用户指示。

- **登录/首页卡片 UI 修复（2026-12-07 下午，原 `t3/fix-login-course-ui` 工作树，已合入 `feat/2.0.4-dev`、分支已删）**：按用户两张 iPhone 截图修的两处 UI，本地提交 **`3c7ab314`**（fix，6 文件：LoginScreen.kt、LoginFieldPlatform.ios.kt、新增 `composeResources/drawable/app_mark.png`、HomeNowCard.kt、HomeScheduleTest.kt、HomeLiveActivityPaperRenderTest.kt），随 fast-forward 进入 `feat/2.0.4-dev`（顶端 `aa7501d1`）：
  1. **iOS 登录页输入框“颜色粘连”**：`LoginFieldPlatform.ios.kt` 的 `UIKitView` 承托层从 `surface` 改 `contentCard`（iOS 互操作层把全透明像素合成黑色，承托层必须与卡片同色；此前浅色主题里露出比纸面深一阶的粉底）。
  2. **登录页饼干加 APP 吉祥物**：新增 `app_mark.png`（从 Android 启动图前景裁出的吉祥物+光线，透明底，PIL 滤掉黄色光线像素用 g-b>60 判据）；`LoginExpressiveMark` 用 `imageResource` 把吉祥物以饼干边长 0.82 居中正画（`dstOffset` 按饼干而非画布中心算）。桌面渲染证据 `.artifacts/login-update-check/`，平板实机浅/深色目视通过。
  3. **首页实时活动卡层级**：`HomeNowCard.kt` 详情合并为「教室 · 教师 · 时间」一行 `bodySmall` 小字（`LocalContentColor` 0.75 透明度），倒计时大字→课名→详情小字三级；新增 `briefCoursePlace` 只留教室段（占位“-”回退上一段，全占位则空）。渲染回归 `HomeLiveActivityPaperRenderTest.detailsCollapseToRoomOnlySmallerLine`；平板实机显示 `YF108 · 常亚坤 · 06:10–08:00`。
  4. **饼干纸片被裁**：平板实测发现纸片向外偏 12.dp 被 Surface 裁掉一块，改只向下偏（`offset(y = 12.dp)`）。
  - **验证**：`:shared:desktopTest` **1873 项 7 失败 1 跳过**（仍是已知基线，无新增）；`:androidApp:assembleDebug` 通过并装平板验证（含 `BJTU_ANDROID_ABIS=x86_64`）。**未验证**：iOS 编译（`LoginFieldPlatform.ios.kt` 纯 iOS 文件）与 iOS 目视——Mac 关机，用户明确不让尝试，只能等 CI/Mac。
  - **平板会话恢复被服务端拒绝**：为看登录页曾退出登录，之后填回学号密码按登录，服务端返回**「学号或密码错误，请检查后重试」**（密码与 `MisSecret.env` 一致、22 位无空白，填充无误）。按红线密码 POST 被拒即停、未重放；用户此前预告 MIS 疑似故障。平板现停在登录页、表单已填好，等 MIS 恢复后按「登录」即可恢复。

- **Wave 6 播放器多平台验证（唯一待解决）**：清单见顶部「待解决」。补验时优先在 Mac 上 `:shared:compileKotlinIosArm64` + 签名模拟器实机看独立播放页，再用真实学校流验证双路同步、续播、倍速与手势。
- **打包与发版**：`v2.0.4-KMP` 版本说明已写好（产物直链为「待上传」占位，正式发版前需回填）。发版形态仍待用户决定。

## 已知限制与日常维护备忘

- 校园网限定：物理实验、演示实验、物理在线需校园网；物理实验主域名失败或 6 秒超时回退 `http://59.64.5.228/`；智慧教学直连 module 28 会被跳旧 CAS，走本科服务平台 `jwcZhjx` 回退；教务 `aa.bjtu.edu.cn` 偶发拒绝 443 时保留离线缓存。
- 会话过期且学校恰好要求验证码时，后台静默恢复会停下交给用户。
- 测试环境差异：Windows 本机跑全量 `desktopTest` 时 `DesktopAgentIntegrationTest`（3 项）、`MacUninstallCleanerTest`（2 项）和 `StorageMaintenanceTest` 的软链接用例（1 项）失败。前两组为已知平台差异，软链接用例报当前用户缺少创建软链接的权限。
- 宽屏无窗口渲染导出用 `desktopTest` 里的 `WaveCRenderExportTest`（写 `../.artifacts/wave-c/rendered/`，产物需从 `multiplatform/.artifacts/` 挪到仓库根 `.artifacts/`）。
- 本机脚本注意：Windows 的 `python3` 是应用商店占位程序（退出码 49），用 `python` 并带 `PYTHONUTF8=1` 才能跑 `scripts/sync-bundled-changelog.py`。
- Windows 本次使用 `C:/Users/zjg/jdk21/jdk-21.0.8+9` 和 `C:/Users/zjg/Android/Sdk` 构建。
- Mac（SSH `192.168.10.100`，用户 `zjg`，私钥 `~/.ssh/bjtu-mac-t3`）：macOS 27.3、Xcode 27.1、Gradle 侧 JDK 21（`~/.gradle/jdks/eclipse_adoptium-21`）+ JDK 25；仓库副本在 `~/bjtuss-wave6`。

## 接下来

1. Wave 6 播放器多平台验证（唯一动作为：Mac 上编译 iOS + 模拟器看独立播放页 + 真实学校流双路与手势）。
2. 回填 `docs/releases/v2.0.4-KMP.md` 的四个产物直链，待用户决定发版形态（`v2.0.4-KMP` 正式版或继续 Alpha）。
3. 其余功能组按用户实机反馈推进，不再按 Wave 规划。
