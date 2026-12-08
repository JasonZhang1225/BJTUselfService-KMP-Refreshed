# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-08）
>
> - **首页焦点框 / 花瓣蓝圈 / 连堂同屏（2026-12-08，分支 `t3/align-course-progress-rings`，本地提交，未推送）**：
>   1. 新增 `FocusVisibleGate`（`feature/common/FocusVisible.kt`）+ `LocalFocusRingVisible`，装在 `PlatformAppTheme` 里：鼠标/触屏按下即隐藏焦点环，按键才恢复（`:focus-visible` 语义）。修掉侧栏点「作业」后残留蓝框——根因是 `ExpressivePress` 只看 `collectIsFocusedAsState()`，而 Compose 桌面只在指针事件带 `button` 时才切 Touch 输入模式。`CompactBottomNavigation` 自带的 `keyboardFocusVisible` 已删，统一走闸门。
>   2. 花瓣「巨型粗蓝弧」根因：`LiveActivityPetal` 焦点环把 `Stroke(2.dp)` 交给 `scale(边长)` 画布，线宽被乘成约 132px 并溢出卡片。改为 `Stroke(2.dp / ringEdge)` 在 0..1 路径坐标系里画，环色按状态取 onPrimary/primary。复现证据：focused 时着色范围 133px → 70px。
>   3. `pickHomeNowSessions` 打破进行中/即将开始互斥：有进行中时追加 `0 < start-now <= 20` 的待开始；宽屏 ≥2 张即双列；背景图形按合并卡序 `index % 3` 轮换；待开始背景花瓣以一半转速持续旋转（`graphicsLayer.rotationZ`，`LocalReduceMotion` 下静止）。
>   - 验证：`:shared:desktopTest` 1910 项 7 失败 1 跳过（全部为已知 Windows 基线）；`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:androidApp:assembleDebug` 通过。iOS 原生编译在 Windows 上 SKIPPED，交 CI。
> - **课程圆环进度语义统一（2026-12-08，分支 `t3/align-course-progress-rings`，已推送，CI run 47978041141）**：iOS `LiveRing` 课前改 `countsDown: true`、移除 `02f0fa47` 加的 `.scaleEffect(x: -1)`；Compose 降级端补课前 20 分钟消耗环（满 → 空）并保留课中累积（空 → 满），0% 不画圆头弧。详见「进行中」。
> - **首页手动作业详情跳转（2026-12-07，分支 `t3/manual-assignment-detail-navigation`，本地提交 `fccda1b7`，未推送）**：首页日程与 48 小时提醒里的手动作业改走 `openManualDetail` 二级详情，与学校作业一致；详见「进行中」。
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

- **首页焦点框 / 花瓣蓝圈 / 连堂同屏（2026-12-08，分支 `t3/align-course-progress-rings`，本地提交，未推送）**：
  1. **焦点框 `:focus-visible`**：新增 `feature/common/FocusVisible.kt`（`LocalFocusRingVisible`、`FocusVisibleTracker`、`FocusVisibleGate`），在 `PlatformAppTheme` 内包住整棵界面。指针按下 → 隐藏；任意按键 → 显示；系统 `InputMode` 变化以系统为准。`ExpressivePress`、`LiveActivityPetal`、`CompactBottomNavigation` 统一读它。
  2. **花瓣巨型蓝弧**：`LiveActivityPetal` 焦点环描边宽度改为 `2.dp / ringEdge`（换算进 0..1 路径坐标系），环用 `edge - 6.dp` 的边长，颜色按模式取 `onPrimary` / `primary`。
  3. **连堂同屏**：`pickHomeNowSessions` 有进行中时追加 `0 < start - now <= HOME_NOW_UPCOMING_LEAD_MINUTES(20)`；`DECORATIVE_PRE_CLASS_WINDOW_MINUTES` 改为引用同一常量。`HomeNowSection` 宽屏 ≥2 张双列，背景图形按合并卡序 `index % 3` 轮换；`HomeNowBackdrop` 待开始也旋转（周期 ×2），旋转改走 `graphicsLayer { rotationZ }`。
  - 测试：`HomeNowSessionTest` 新增 5 项（20 分钟两卡、21 分钟单卡、边界不重复、无进行中照常、窗口边界），`FocusVisibleTrackerTest` 4 项，`FocusRingPointerInteractionTest` 2 项（鼠标点击无环 + 键盘有环），`HomeLiveActivityPaperRenderTest` 新增 `petalFocusRingStaysInsideThePetal`、`ongoingPlusImminentUpcomingRendersSideBySide`。渲染图 `.artifacts/focus-ring/`、`.artifacts/live-activity-paper/`。
  - **未验证**：iOS 原生编译与实机目视（Windows 不能跑 Xcode）；桌面端实机鼠标点击手感。

- **课程圆环进度语义统一（2026-12-08，分支 `t3/align-course-progress-rings`）**：按用户方案 A 统一 iOS 灵动岛与 Compose 降级端。
  1. iOS `CourseLiveActivityWidget.swift`：`LiveRing` 课前 `countsDown: true`（提醒窗口满圈 → 开课空圈），课中保持 `countsDown: false`（12 点起顺时针空 → 满）；删除 `02f0fa47` 加入的 `.scaleEffect(x: -1)` 与旧注释；保留 `.overlay` 正立图标；`ringInterval` 守卫 `lower < upper`，异常数据退回静态图标不崩。
  2. Compose `LiveActivityButton.kt`：`decorativeRingProgress` 返回阶段 + 比例 + `sweepDegrees`；课前 20 分钟窗口内 `剩余 / 20`，课中 `已上 / 总时长`，窗口外/无效分钟 null 画时钟；`drawProgressRing` 在 `sweep <= 0` 时不画弧，去掉 12 点圆头圆点。
  3. 测试：新增 `DecorativeRingProgressTest`（课前 100/75/50/25/0%、课中 0/25/50/100%、窗口外、退化区间、全天比例范围）与 `CourseRingRenderTest`（11 张状态图、浅/深 `overview`、四方向像素断言证明 12 点起顺时针）。
  - **验证**：定向 8 项通过；本地全量 `:shared:desktopTest` **1899 项 8 失败 1 跳过**（7 项已知 Windows 基线 + `AppRuntimeTest.destinationReaders...` 全量时超时，单独重跑通过）；`:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 通过。渲染图在 `.artifacts/course-ring/`（浅/深 `overview.png`）。
  - **CI（run 47978041141，commit `c04631c3`）**：Android、changelog、Site 通过；**iOS widget 扩展编译成功**（`Build iOS widget extension`、两个 ActivityKit typecheck 均 success），`iosSimulatorArm64Test` **1118 项 0 失败**（含新增 `DecorativeRingProgressTest` 6 项）；`desktopTest` 仅 `IndependentAssignmentScrollToTopTest` 1 项失败（已知基线，`Expected <48.0> actual <23.0>`）。**Windows CLI 冒烟失败与本次无关**：workflow 断言 `schemaVersion -ne 2`，而分支上 `77d35220` 已把 `AGENT_DATASET_SCHEMA_VERSION` 升到 3（main 仍是 2），属既有 workflow 未同步；`Windows app image` 与 Windows 单测均通过。
  - **未验证**：iOS 真机/模拟器目视（Mac 不在线）。待盯：课前 T-20/15/10/5/0 与课中 T+0/25/50/75/100 的环方向。

- **首页手动作业点按进详情（2026-12-07，分支 `t3/manual-assignment-detail-navigation`，本地提交 `fccda1b7`，未推送）**：修「首页下方日程/48 小时截止提醒里点手动作业只到作业一级页」。
  1. 日程：`homeDayEntries` 的 `openManual` 从无参改为 `(ManualAssignment) -> Unit`，日程行把具体 item 带回去；`HomeWorkspace` 暴露同签名回调。
  2. 48 小时提醒：`DueSoonSummaryItem` 增加 `DueSoonTarget`（课程平台 / 物理在线或 CITEL / 手动），点行改为打开该条二级详情；「查看作业」页脚仍进作业一级页。
  3. `ShellDestinations` 首页 `onOpenManual` 改调 `openManualDetail(manual.id)`（与作业列表同一条导航，iOS 原生 push 与宽屏壳内压栈都走 `navigator.pushOrOpen`）。
  - **验证**：新增 `HomeManualAssignmentTest.manualAgendaEntryOpensThatAssignmentInsteadOfTheAssignmentList`、`HomeManualAssignmentNavigationUiTest.manualDueSoonRowOpensThatAssignmentsDetail`，定向测试通过；全量 `:shared:desktopTest` 1875 项 7 失败 1 跳过（仍是已知 Windows 环境 6 项 + `IndependentAssignmentScrollToTopTest` 基线项）；`:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 通过。**未验证**：iOS 编译与真机/模拟器目视（Windows 主机不能跑 Xcode）。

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
