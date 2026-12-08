# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-07）
>
> - **桌面窗口标题栏融合（2026-12-08，工作树 `.artifacts/tree/claude/desktop-window-chrome`，分支 `feat/desktop-window-chrome`，本地提交 `4ed47987`，未推送）**：Windows 用 JBR `CustomTitleBar` 去掉系统蓝条（宽屏侧栏/内容各让 32.dp，窄屏一条 32.dp 无文字拖拽条），macOS 用 `apple.awt.fullWindowContent` + `transparentTitleBar`（宽屏红黄绿灯压在侧栏上、窄屏 28.dp 居中 `交大自由行 KMP`）；窗口标题/托盘/窄屏品牌保持 `交大自由行 KMP`，打包名未改；白边修复（`sun.awt.noerasebackground`、AWT/SkiaLayer 背景递归同步、DWM 深浅与边框色）与「主题色不变不重复改 AWT/DWM」记账；最小宽度 720→480.dp 让窄屏布局可达。详见「进行中」。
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

- **桌面窗口标题栏融合与缩放闪烁（2026-12-08，工作树 `.artifacts/tree/claude/desktop-window-chrome`，分支 `feat/desktop-window-chrome`，基于 `8f345acd`，本地提交 `4ed47987`、未推送）**：按用户 2026-12-07 方案实现，用户补充「保留 KMP 命名」已落实（打包名、托盘、窗口标题、mac 窄屏标题均为 `交大自由行 KMP`；侧栏品牌仍是 `交大自由行`）。
  1. **Windows**：打包运行时改用 JBR（`jbrsdk-21.0.11-b1163.125`），`DesktopWindowAppearance.installNativeTitleBar` 用 `JBR.getWindowDecorations().setCustomTitleBar`，标题栏高 **32.dp × DPI**（JBR 的 setHeight 是设备像素，150% 给 48，否则按钮/拖拽区只有 21.dp 高）；宽屏 `ShellLayout` 的 `Row` 从 y=0 起，侧栏与页面各自消费 32.dp；窄屏 `PlatformWindowTitleBar` 是一条 32.dp 无文字页色条。JBR 按钮 `controls.dark` 跟随 `pageCanvas` 亮度，DWM 同步 `USE_IMMERSIVE_DARK_MODE`/`BORDER_COLOR`/`CAPTION_COLOR`/圆角。
     - **标题条拖动/双击**：SkiaLayer 是重量级 Canvas，子窗口 WndProc 先吃掉客户区鼠标命中，JBR 原生标题条的 `WM_NCHITTEST → HTCAPTION` 收不到，原生拖动失效。改为 Compose 标题条手势：宽屏顶部 32.dp 覆盖层、窄屏/登录 `PlatformWindowTitleBar` 上调用 `desktopTitleBarDrag`，用 `awtEventOrNull.locationOnScreen` 的绝对坐标移动窗口（不能用窗口相对位移，否则窗口移动会产生正反馈跑飞）；双击 500 ms 内切换最大化/还原（`DesktopWindowAppearance.toggleMaximize`）。JBR 原生 caption 按钮与悬停 Snap Layouts 保持。
  2. **macOS**：`JRootPane` 写 `apple.awt.fullWindowContent`/`transparentTitleBar`/`windowTitleVisible=false`；宽屏侧栏让出 32.dp 红黄绿灯安全区、页面画布仍从 y=0 起；窄屏 28.dp 居中 `交大自由行 KMP`；原生全屏时安全区归 0（250 ms 轮询）。显示窗口前先等透明标题栏装好（`chromeReady`），避免先闪一帧白条。
  3. **白边/闪烁止血**：`sun.awt.noerasebackground=true` 在任何 AWT 类加载前设置；`DesktopWindowAppearance` 把 `pageCanvas` 同步到窗口/contentPane/rootPane/SkiaLayer/重量级 Canvas；`ApplyPlatformSystemBarAppearance` 每主题色调用只对「新颜色」的窗口执行一次 AWT/DWM 同步（记账，避免重组时重复改背景/DWM）。
  4. **最小宽度**：`window.minimumSize` 720→**480.dp**（高度仍 520），否则 600.dp 的紧凑端断点永远拖不到，窄屏标题栏/底栏无法验收。
  5. **新增回归**：`DesktopWindowChromeMetricsTest`（6 项：Win 宽/窄、Mac 宽/全屏/窄、原生栏失败回退、登录页高度）定向通过。
  - **打包 JDK**：`WINDOWS_PACKAGE_JAVA_HOME` 必须指向 JBR SDK；`.github/workflows/kmp-package.yml` 与 `kmp-security-check.yml` 已新增 JBR 缓存/下载步骤（`jbrsdk-21.0.11-windows-x64-b1163.125`，下载 `cache-redirector.jetbrains.com/intellij-jbr/…zip`），Windows 打包与 app image 均改用 `$JBR_HOME`。本地用 `WINDOWS_PACKAGE_JAVA_HOME=.artifacts/jbr/jbrsdk-…` 构建。
  - **验证**：`WINDOWS_PACKAGE_JAVA_HOME=<jbrsdk>` + `:windowsApp:createDistributable` 构建成功；实际运行 JBR 包截图确认宽屏无系统蓝条、右上角 caption 按钮 hover 有反馈、DWM 边框不再出现蓝色焦点描边；宽/窄窗口均用 Robot 实测标题条拖动（窗口位置随鼠标变化，狭屏 720 px 宽也生效）与双击最大化/再双击还原；最大化按钮悬停弹出 Windows 11 Snap Layouts；`h264_nvenc` 180 fps 录屏逐帧检查拖边缩放（含跨 600.dp 紧凑断点）无白闪/整窗空白，窄屏显示悬浮底栏与 32.dp 空白标题条；`DesktopWindowChromeMetricsTest` 6 项通过；全量 `:shared:desktopTest` **1897 项 7 失败 1 跳过**（仍是已知 Windows 基线：`DesktopAgentIntegration` 3、`MacUninstallCleaner` 2、`StorageMaintenance` 软链接 1、`IndependentAssignmentScrollToTop` 1，无新增）；`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:androidApp:compileDebugKotlin` 通过；两个工作流 YAML 已用 PyYAML 解析通过。证据在 `.artifacts/win-flicker/`。
  - **已知未解决/未验证**：标题条拖动是 Compose 手势移动窗口，**不保留拖到屏幕边缘的 Aero Snap**（悬停 Snap Layouts 保留；如要边缘吸附需要另做 Win32 命中/贴靠）；最大化/还原时 DWM 动画仍会出现旧帧与新帧叠加的短暂鬼影（`DWMWA_TRANSITIONS_FORCEDISABLED=1` 可消除但会去掉系统动画，未采纳）；macOS 真机/模拟器目视、登录页透明标题条拖动、主题切换、JBR 打包后的 MSI 安装与 CI 实际下载未验证；Windows 仍未打 MSI。
  - **2026-12-08 复测：白边已消失，但手动拖边框仍持续撕裂/刷新闪烁**。复查本分支（`8f345acd..HEAD`）：没有 `componentResized` 刷背景、没有 `LocalDesktopWindowResizing`/120 ms 玻璃↔实色切换；`apply()` 按「窗口 + 颜色」记账，拖边框不会重复刷 AWT/SkiaLayer 背景；唯一整树震荡是 `LandingContent` 的 600/900 dp 硬断点。最高置信度原因是 Skiko D3D 的 `renderImmediately()` 默认不等 vblank：`Direct3DRedrawer` 每次 AWT reshape 都立即 syncBounds + Present，`SkikoProperties.windowsWaitForVsyncOnRedrawImmediately` 默认 `false`。已生成四组对照脚本 `.artifacts/win-flicker/compare.ps1`：A 基线、B 加 `-Dskiko.rendering.windows.waitForFrameVsyncOnRedrawImmediately=true`、C 加 `-Dskiko.renderApi=OPENGL`、D 用系统 JDK 21（无 JBR 标题栏）+ 同一 classpath；A/B/C 经 `JAVA_TOOL_OPTIONS` 注入打包 exe 拉起的子 JVM（打包 runtime 被裁剪、无 `java.exe`），启动后用 `jcmd VM.system_properties` 自动核实，四组 `-Verify` 均通过（`4ed47987` 打包产物、Skiko 0.150.1、84 项 classpath）。
  - **2026-12-08 用户实机结论（A/B/C/D/E 五组）**：A/E 仅首次收窄白闪一次、之后无白闪但持续整体撕裂；B（Vsync 参数）与 D（无 JBR）**无改善**；C（OpenGL）闪烁略轻但拖动时画面持续拉伸变形。→ 判定残余撕裂为 Windows 下 AWT/Skiko 重量级 Canvas 的**底层上限**，不加 vsync 参数、不切 OpenGL、不做 `WM_ENTERSIZEMOVE` 钩子或拖动遮罩；保持默认 D3D，在 PR 说明里客观记录。
  - **JBR 标题栏按钮过高（本轮修复，`DesktopWindowAppearance.kt`）**：`CustomTitleBar.setHeight()` 收的是**用户空间单位**（与 AWT 逻辑像素 1:1），旧代码 `HEIGHT_DP * scale` 在 150% 下把 32 变成 48，按钮被放大一倍并向下压住「同步中/已同步」胶囊。实测（JBR 21.0.11、150%、760×520 逻辑窗口）：`setHeight(48)` → 关闭按钮红底 **48×47 逻辑像素**；`setHeight(32)` → **48×31**；原生 DWM 参照 **46×28**。改为 `setHeight(32f)` 后，真实打包产物实测红底 **30.7 逻辑像素**、胶囊顶边 38 dp、与标题栏 32 dp 之间留 **6 dp** 间隙、不再重叠。保留 JBR 方案，**不**切 D 组原生标题栏，因此侧栏「交大自由行」品牌文字保持不动。
  - **首次收窄白闪排查（本轮）**：从启动尺寸 1620×1080 第一次真实鼠标拖右边框收窄到 800 px，`ffmpeg gdigrab` 60 fps 逐帧统计应用区域（x 40–760，窗口始终覆盖）的亮度：中位数 38.65、最大 42.11、无亮度尖峰，白色像素峰值仅 8（全画面峰值来自窗口收窄后露出的桌面背景，非应用）。程序化 `SetWindowPos` 与真实拖动均未复现，判为首次 D3D Swapchain 重建/窗口首次布局的底层一次性行为，**不再加补丁**。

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
