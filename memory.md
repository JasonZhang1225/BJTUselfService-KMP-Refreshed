# BJTUselfService 实时工作记忆

> - **MD3 Expressive 登录页/选单小改（2026-12-06 晚，工作树 `t3-37565b0c-3613c23664a7f2f6`，分支 `t3/md3-expressive-ui-polish`，已提交 `cc2a7212`（feat）+ 后随 docs memory 提交，未 push）**：四项用户要求——
>   1. **登录页 MD3 Expressive 形状**：新增 `LoginExpressiveMark`（`LoginScreen.kt`，参考 `EmptyStateMark` 画法）：60dp `Cookie12Sided` 饼干主体 + 右上 22dp `Sunny` 贴纸 + 右下 16dp `Clover4Leaf` 贴纸 + 两粒圆点；纯装饰（`clearAndSetSemantics` 隐藏、不拦截点按）。窄屏放在标题「交大自由行」右侧填空（Row + weight），宽屏在标题上方；用户已否决首版的「交」字圆章（已去掉）。
>   2. **登录页接入外观配色**：徽章/贴纸/圆点全部走 `colorScheme.primaryContainer/secondaryContainer/tertiaryContainer`，随交大蓝/莫奈色卡/壁纸取色变色（sunrise 色卡渲染验证按钮与徽章同步变暖色，不固定蓝）；登录页本来就包裹在 `PlatformAppTheme` 内，只是此前无可见品牌色。
>   3. **非 iOS 下拉选单圆角**：`ExpressiveTokens.ExpressiveCorners` 新增 `menuContainer = 20.dp` + `menuContainerShape`（Material 默认 4.dp 近直角观感）；应用到 `MaterialMenuAnchor`（AppleMenuPicker）、`AssignmentIgnoreUi`、`PlaybackPlayerChrome`、`LiveActivityButton.android`，并把顶栏玻璃选单（FrostedChromeSurface）改为同一 token。
>   4. **删除 1.8.6 启动版本说明弹窗**：删 `ReleaseGuideDialog.kt`、`ShellOverlays` 的 guide 门控与 `blockingGuideVisible`、`SettingsScreenModel.acknowledgeRelease186Guide()`，同步删/改 `SettingsScreenModelTest` 与 `DuoBugFixVisualTest` 用例；`AppPreferences`/CacheStore 的历史 ack 字段与键保留（schema 稳定，只不再弹）。
>   - **验证**：全量 `:shared:desktopTest` 1864 项 7 失败——6 项已知 Windows 环境项 + `IndependentAssignmentScrollToTopTest`（已用 stash 回干净基线复跑确认同样失败，与本轮改动无关）；`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、arm64 `:androidApp:assembleDebug` 通过。临时渲染探针 `LoginThemeProbeTest` 已在提交前删除，验证图（交大蓝/日出浅深/宽屏共 5 张）留在 `.artifacts/login-theme-probe/`。用户改为只跑离线测试，不装小米平板；iOS 编译未验（Windows 主机），交由 CI。
> - **Wave 6（2026-12-06，本地分支 `t3/6b0b1d74`，未 push / 未开 PR）**：课程回放播放器重做 + 空间占用二级页已合并。四个工作树分支（`feat/wave6-player-chrome`、`feat/wave6-player-android`、`feat/wave6-player-ios`、`feat/wave6-storage-usage`）以 cherry-pick 合入；另合入 `ci/ios-build-timing`（`7aa20fd9`）并修掉 `HomeManualAssignmentTest` 的 JVM-only `String.format`（iOS 测试此前一直编不过）。
>   - **选型**：不引入 ijkplayer / flv.js。源码无预编译产物、需 NDK r10e、master 停更 5.5 年、只支持 GLES2；体积只 +4.44MB APK / +1.4–2.7MB IPA，没有能力缺口。解码保持系统能力（Android MediaPlayer、iOS 双 AVPlayer、桌面浏览器），前端整套重写。
>   - **前端**：`PlaybackPlayerContract`（引擎接口 + 纯 Kotlin 控制器）、`PlaybackPlayerChrome`（tokens/icons/手势仲裁/进度条/HUD/锁屏/倍速）、7 块最小前端；旧 HTML 控制条、±15 秒、`PlaybackOption`、内嵌 360dp 小窗全删。
>   - **播放页**：新路由 `PLAYBACK_PLAYER`（独立页、`staticTopBar`、全屏同 Activity 布局切换）；Android 双 `MediaPlayer`+`TextureView`；iOS 双 `AVPlayer`+`AVPlayerLayer`（`IosPlaybackEngineRegistry`）。
>   - **空间占用**：`STORAGE_USAGE` 二级页替换 sheet；三段互斥口径（应用本体/数据/缓存）+ 系统对照（Android `StorageStatsManager`、iOS bundle+container、桌面安装目录+Support/Caches/Logs）；10 分类；1000 进位。
>   - **验证**：Mac（SSH `100.114.114.114`，副本 `~/bjtuss-wave6`）`:shared:compileKotlinIosArm64`+`:shared:iosSimulatorArm64Test` **1094 项 0 失败**；Windows `:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、x86_64 `:androidApp:assembleDebug` 通过；桌面定向 198 项仅已知软链接 1 失败。
>   - **未验证**：真实学校流双路播放/同步/续播/倍速、读屏门控、iOS 真机、Android 模拟器（进程中途掉线，页面只在子代理探针里目视过）、macOS/Windows 实例目视；**IPA 打包等用户发话后在 Mac 跑**（CI 坏了）。后台播放/锁屏/画中画判定为下轮。
>   - **首轮实机反馈补修（2026-12-06 下午，未推送）**：空间占用页用户确认「比之前正常」；播放页仍有问题，已修三处——
>     ① 安卓课节详情原本走 `AppleSheet`，改成一律二级页（Android 也是原生 Activity），宽屏才用右栏；
>     ② 播放器「更多」去掉 `DropdownMenu` + `ConnectedChoiceRow`（iOS 全屏点开会卡住），改成控制条上方的内嵌面板，文案改为「两路并排 / 只看X」；
>     ③ 桌面触控板一次滑动只翻一页（`DesktopWheelPager`，累计阈值后锁定到手势结束，静默 250ms 才重新武装），修 macOS 窄窗口切课表跨好几周。
>   - **首页同步体感（同日）**：`submittedSignal` 改成「草稿否决完成标记，非草稿旧详情不否决课程页已完成」——此前缓存详情过期会让首页一直显示未完成、要大退才恢复；物理在线逐门课程拉完立刻发布；顶栏「同步中」只看主干来源（认证/账户/成绩/课表/作业/考试），物理在线与 CITEL 不再拖住首屏；CITEL 详情页抓取加 4 路上限（原来对一个学期几十个作业全并发，易限流并整轮 90 秒超时）。**不做**：物理在线并发拉取（用户否决，会拖慢首页）、同步完成自动刷新首页（会一直刷新）。

> - **当前状态（2026-12-06）**
> - **当前开发分支**：主工作目录 `feat/2.0.4-dev`（已合入 FlClash 1:1 液态玻璃底栏/拖拽性能/通透度修复、顶栏胶囊分组与顶部刷新横条、外观页 4×4 / 3×5 色卡网格，并推送 `origin` 触发 `KMP package` 四端打包）。**Wave 5（外观与配色）与 Wave 7（手动作业）已标记基本完成**；`DESIGN.md` / `AGENTS.md` 本轮**未被代理改动**。额外 Git 工作树和其他本地分支已清理，原清理备份于 `.artifacts/local-cleanup-20261206-095846/`。
> - **分支打包**：首屏缓存优化在 `t3/material-expressive-redesign`，通过指向同一提交的 `ci/2.0.4-home-cache-*` 分支触发四端测试打包。上一版 `9616d38d` 的 [KMP package #47587587503](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/actions/runs/47587587503) 继续独立运行。
> - **当前工作区**：在既有首页修复之上，增加 Android／桌面外观页液态玻璃开关；静默登录期间恢复首页课表、作业和考试缓存，并减少启动和同步期间的主线程开销。平板构建与采样保存在 `.artifacts/home-refresh-profile/`。
> - **当前工作区**：首页 CITEL 折扣行补齐完成标记，修复切换到有重复课程记录的日期时的重复列表键崩溃，随本分支打包验证。
> - **当前迭代**：底栏透镜材质与拖动手感补修、教室人数索引 iOS 编译修复纳入 `t3/material-expressive-redesign`，交由新一轮四端打包验证。上一轮 run 47534496410（`55ba62e4`）Android、macOS、Windows 成功，iOS 在 `:shared:compileKotlinIosArm64` 因 `Map.putIfAbsent` 无法解析失败。
> - **当前开发分支**：`t3/material-expressive-redesign`，已完成 Wave A–E + `fix/library` + 真机反馈补修并提交推送至 `origin`，同时触发 `KMP package` 打包（不含 Release）；`DESIGN.md` / `AGENTS.md` 本轮**未被代理改动**。
> - **Wave E + 真机反馈补修（2026-12-05，已提交至本分支）**：
>   - **FlClash `FloatingHeader` 非 iOS 顶栏渐隐（1:1 移植 `prism_ui/lib/sheet_header.dart` & `scaffold.dart`）**：新增 `FloatingTopBarHeader`（`FloatingHeaderAlpha = 0.9`、`FloatingHeaderFadeSteps = 8`、`Curves.easeInOut`、`FloatingHeaderOverhang = 16.dp` 向下无拦截溢出，`fadeStart = top / (top + toolbarHeight)`，`ReduceTransparency` 退实色）与 `CompactAppTopBar(floatingFade = true)`；`ShellPageScaffold` 仅在非 iOS（Android / macOS / Windows）可滚页启用浮层渐隐，**iOS 原生 UIKit 液态玻璃导航栏完全不动**；同步补齐宽屏分栏页（聚合/普通作业、成绩、考试、教室/教室占用、图书馆加载态、其他功能）的 `LocalTopBarClearance`，防止平板/桌面分栏被顶栏遮挡。
>   - **紧凑悬浮液态玻璃底栏（FlClash `navigation_dock.dart` & `liquid_glass.dart`）**：高 `58.dp` + 四周 `4.dp` 内边距，底距改为 `maxOf(systemBottomInset, 8.dp)` 不再叠加过高；按住/拖拽透镜统一膨胀至 `1.24×`（清晰探出外框）+ 外框联动 `1.045×` 放大，透镜内图标与文字实时 `1.14×` 光学放大，`GlassLensSurface` 补强青/玫色散折边（`1.6.dp`）与外部扩散影；用 `rememberUpdatedState` 修复 `pointerInput` 旧闭包（根治拖到最右不切页和偶发点不动）。
>   - **平板/桌面与交互修复**：`AppSidebar` 修正高分屏把 `Dp` 当 `px` 传给 `layout` 导致的平板重叠（改 `roundToPx()` + `Density(2.5f)` 回归），`ExpressivePress` 修复阻塞 `collect`、取消圆钮单轴椭圆变形、改 `drawWithContent` 解决收起态焦点外框溢出；非 iOS 紧凑根 Tab 补回 300ms 方向水平滑动转场；手动作业标记完成等效「已提交」（勾选隐藏已提交时同步隐藏）并统一宽屏详情层级与顶部 Markdown 导出栏。
>   - **Wave E 既有 13 项**：单层壳层玻璃、`ExpressivePress` 短按 50ms 脉冲 + `_rubberBand`、侧栏 280ms 真实宽度拉伸贴边轨、宽屏淡变 280ms、首页大卡间距预取与单排 7 天周历/居中绿勾、`MonetSemantics` 纯 Kotlin 32 槽 LRU、教室占用列表外派生与零模糊高亮、`GroupedCardRow` 快路径、邮箱连通分组卡与写信圆钮、课程表合并单行 44.dp 控制栏。
> - **最新验证（2026-12-05 23:05）**：Java 21 下定向回归 `WaveETokensTest`、`WaveERenderTest`（含 2.5x 平板侧栏、底栏往返全宽拖拽与点按、顶栏渐隐渲染）、`BottomUnderlapRenderTest`、`WaveD1RenderTest`、`HomeManualAssignmentTest`、`ManualAssignmentUiTest`、`FrostedChromeAndSidebarTest`、`ExpressiveWorkspaceTest` **39 项全通过**；双架构 `:androidApp:assembleDebug`（`arm64-v8a` + `x86_64`）、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 全部通过。渲染图更新至 `.artifacts/wave-e/rendered/`（含 `bottom-bar-5-dragged.png`、`bottom-bar-5-rest.png`、`top-bar-floating-fade-scrolled.png`）。`arm64-v8a` 调试包已复制到 `C:\Users\zjg\Downloads\BJTUselfService-2.0.4-Alpha-waveE-arm64-v8a-debug.apk`；`x86_64` 调试包已 `adb install -r` 覆盖安装到 `emulator-5554`（平板）与 `emulator-5556`（手机），保留登录数据、未打开应用。
> - **未验证边界**：iOS 模拟器/真机（Windows 主机不能构建 Xcode；iOS 顶栏路径未动）、macOS / Windows 真机窗口目视、物理手机/平板真机验证最新底栏手感与顶栏渐隐。
> - **Wave D 第一批验证**：Java 21、x86_64 下清理 Android app 构建产物后成功运行 `:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`。最终定向 `:shared:desktopTest --tests …` **143 项全通过**。全量 `:shared:desktopTest` **1760 项、1753 通过、6 失败、1 跳过**，失败为已知的 `DesktopAgentIntegrationTest` 3 项、`MacUninstallCleanerTest` 2 项、`StorageMaintenanceTest` 软链接 1 项。深色侧栏字色最后修正由最终定向像素回归覆盖。
> - **Wave D 第二批验证（D3 + D4，2026-12-05）**：Java 21 下 `:shared:desktopTest` 全量 **1782 项、6 失败、1 跳过**——6 项仍是已知 Windows 环境项（`DesktopAgentIntegrationTest` 3、`MacUninstallCleanerTest` 2、`StorageMaintenanceTest` 软链接 1），**无新增失败**（较 D1 基线 1760 项新增 22 项）。主代理视觉与代码验收中补修了 4 处细节（首页独立日程卡改 `contentCard`、图书馆「即将到期」改锁定琥珀语义色、`HomeWeekProjection` 改纯 Kotlin LRU 兼容 iOS Native、`ShellPageScaffold` 保留 iOS 原生 `UITabBar` 底部净空），重跑 D3/D4 定向回归与重渲染图、`:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 全部通过。脱敏渲染 12 张在 `.artifacts/wave-d2/rendered/`（首页 / 设置 / 悬浮底栏 / 图书馆 × 交大蓝·圣乔治马焦雷·纯黑 OLED）。干净 x86_64 APK 已用 `adb install -r` 覆盖 `emulator-5556`（手机）与 `emulator-5554`（平板），数据保留、未打开应用。
> - **图书馆登录链路合入**：本地 `fix/library` 的 `fdd836de`（CAS init → SSO CAS → 回调换会话 → firstReferer 收尾；40000 归 `SERVICE_UNAUTHORIZED`）已按原样落进本工作树的数据层与测试（未提交）；`LiveLibraryProbeTest` 默认跳过，需 `BJTU_LIVE_LIBRARY_PROBE=1` 且配置 `BJTU_MIS_SECRET`/`MisSecret.env`。
> - **Wave D 第一批交付**：22 张脱敏宽屏 PNG 和对照总览存于 `.artifacts/wave-d1/`。使用最终干净 x86_64 APK 对 `BJTU-API36-tablet-x86_64` 执行 `adb -s emulator-5554 install -r`，返回 `Success`，首次安装时间一致。安装后未打开应用，验证和图片均用离线样例。代码清单见 `.artifacts/wave-d1/changed-files.txt`。
> - **Wave C 验证**：`:shared:desktopTest` 全量 **1752 项、6 失败、1 跳过**——6 项全是已知 Windows 环境项（`DesktopAgentIntegrationTest` 3、`MacUninstallCleanerTest` 2、`StorageMaintenanceTest` 软链接 1）。定向回归（`ExpressiveSurfacesTest`、`FrostedChromeAndSidebarTest`、`GradeHeroAndPillRenderTest`、`MonetPalettesTest`、`MonetVariantTest`、`ThemeResolutionDesktopTest`、作业/成绩/首页/课表/外观全部定向套件）**全部通过**。`BJTU_ANDROID_ABIS=x86_64 :androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 通过。
> - **Wave C 模拟器实拍**：`.artifacts/wave-c/android/`（11 张截图 + `wave-c-motion.mp4`）与 `.artifacts/wave-c/rendered/`（6 张无窗口宽屏渲染），用 `.artifacts/wave-c/probe` 的脱敏探针（init script 注入，**不进仓库主代码**）在 `BJTU-API36-x86_64` 上渲染；全程无真实账号数据。验收后已卸载 `.wavecprobe`，并用最新干净构建的 `androidApp-x86_64-debug.apk` 执行 `adb install -r` 覆盖升级 `team.bjtuss.bjtuselfservice.kmp`（用户本地数据与 Keystore 保留，未打开应用）。
> - **Wave B 验证**：`:shared:desktopTest` 全量 **1743 项、6 失败、1 跳过**——6 项全是已知 Windows 环境项（`DesktopAgentIntegrationTest` 3、`MacUninstallCleanerTest` 2、`StorageMaintenanceTest` 软链接 1）。Wave B 定向测试（`MonetVariantTest`、`HomeWaveBTest`、`CourseWeekNavigationGroupTest`、`HomeDiscountRemindersUiTest`、`HomeAssignmentRemindersUiTest` 等）**全部通过**。`BJTU_ANDROID_ABIS=x86_64 :androidApp:assembleDebug`（干净构建与探针构建）、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 通过。
> - **Wave B 模拟器实拍**：`.artifacts/wave-b/android/`（19 张截图 + `wave-b-motion.mp4`），用 `.artifacts/wave-b/probe` 的脱敏探针（init script 注入 `:shared` androidMain 与 `:androidApp` debug，**不进仓库主代码**）在 `BJTU-API36-x86_64` 上渲染真实的 `AppearanceScreen` / `HomeWorkspace` / `CourseScheduleWorkspace`；全程无真实账号数据。
> - **Wave A 验证**：Java 21 下 Android x86_64 `:androidApp:assembleDebug`、`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 通过。全量 `:shared:desktopTest` 执行 1730 项，6 项 Windows 环境相关失败、1 项跳过。Wave A 主题、外观、无障碍、独立 sheet 根、底边滚动与首页语义相关定向测试 52 项通过。
> - **上一工作树**：原工作树 `.artifacts/tree/codex/2.0.4-wave7`，分支 `feat/2.0.4-wave7`，已提交并推送 `c9784f68`；集成分支为 `feat/2.0.4-alpha`，2.0.4 尚未合入 `main` 或发布。
> - **上一轮范围**：Wave 7 手动作业与时间选择器已实现，和 Wave 5 外观与配色（`3c18f8c3`）一起待实机验收。Wave 6 课程回放和空间扫描暂缓。
> - **Wave 7 本地验证**：`./gradlew :shared:desktopTest` **1724 项、0 失败、1 跳过**（独立重跑确认），含 Compose 无窗口的作业表单、选择器与详情回归。Android `:androidApp:assembleDebug`、macOS `:desktopApp:compileKotlin`、Windows `:windowsApp:compileKotlinWindows`、iOS `:shared:compileKotlinIosArm64` 与 `:shared:compileKotlinIosSimulatorArm64` 均通过。arm64 签名 iOS 模拟器目标 `xcodebuild` 与 `codesign --verify` 通过。Site `npm test` **107/107**，`npm run build` 通过。未启动模拟器、真机或桌面实例，真实 Site 与多设备同步待验收。
> - **Wave 7 打包**：已触发 `KMP package`，run [47383252976](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/actions/runs/47383252976)，构建提交 `c9784f68`；只出测试包，不建 Release。
> - **测试包**：`KMP package`（`workflow_dispatch`，不建 Release）run `47359850300` 四端出包，iOS 耗时 47 分 32 秒；run `47383252976` 第二次运行 iOS 出包（产物 `15878702615`），用时 41 分 45 秒。**macOS 已实测**。
> - **待办与待验收**：唯一看板 [`docs/plans/2.0.4-pending.md`](docs/plans/2.0.4-pending.md)（按功能分组）；外观改造规格 [`docs/plans/2.0.4-appearance-plan.md`](docs/plans/2.0.4-appearance-plan.md)；历史规划已归档 [`docs/archive/2.0.4-alpha/`](docs/archive/2.0.4-alpha/)。

## 进行中 / 待处理（详见看板）

- **FlClash 1:1 液态玻璃底栏、顶栏分组与外观页网格改版（在当前分支 `t3/flclash-glass-replica`，未提交）**：
  - **改动（第 1 + 2 轮 + 拖拽/通透度/顶栏进度条补修）**：
    - **底栏与液态玻璃管线**：新增/更新 `LiquidGlassStyle.kt`、`LiquidGlassPane.kt`、`LiquidGlassPlatform*.kt`、`DockPhysics.kt`、`CompactDockBackdrop.kt`、`CompactBottomNavigation.kt`。保留两档开关（关 / 开，开启即 FlClash `ultra` 级实时取样、散焦与 AGSL/SkSL 折射色散，关闭与减弱透明度/高对比度退回零采样纯色 + `dockShadows`）；实装 11 根连续解析弹簧、按压/拖拽 `_PressTransform` 整栏 Q 弹肿胀与透镜内 `1.16×` 主色图标同步放大、`EvenOdd` 遮罩消除双影、`DockSlotsLayout` 精确消除槽位像素误差、以及仅键盘导航触发的圆角焦点胶囊。
    - **拖拽卡顿/无法拖动根治与通透度调整**：
      - 将 `FloatingDockController` 帧驱动从 `LaunchedEffect(controller.wakeEpoch)` 改为单一持久化 `LaunchedEffect(controller)` + `Channel.CONFLATED` 唤醒，根治每次 `onDragMove` 反复取消重启协程导致 `withFrameNanos` 饿死、滑块拖不动且爆卡的问题；
      - 将 `controller.*` 与 `backdrop?.revision` 读操作全部延迟到 `graphicsLayer` / `drawBehind` / `drawWithContent` 绘制阶段，拖拽期间零重组；提高惯性甩动阈值至 `pitchPx * 6f`，避免停稳松手时被 `VelocityTracker` 二次拟合回弹误切上一页；
      - 下调 `LiquidGlassStyle.pill` 遮罩与模糊（浅色 `tint = 0x52F6F6F6`、`haze = 0.22`、`hazeBlur = 6.0dp`、`contrast = 0.18`；深色 `tint.alpha = 0.30`、`contrast = -0.18`；静止态 `dockRestingPlatterColor` 降至 `0.58 / 0.52`），修复 Android `createGaussianBlurRenderEffect` 半径多放大 `1/0.57735` 倍并增加缓存，`sampleFrosted` 收敛至最多 32 采样点（`sigma <= 3.5` 用 16 点），让底栏更通透顺滑。
    - **顶栏图标、胶囊分组、溢出选单与顶部进度条**：新增 `FlClashGlyphs.kt`，更新 `FrostedChromeSurface.kt`、`CompactAppTopBar.kt`、`ShellPageScaffold.kt`、`ShellDestinations.kt`、`NativeShell.kt` 与 iOS `NativeChromeBar.swift`。将非 iOS 渐隐顶栏（`FloatingTopBarHeader`）中的刷新横条 `LinearProgressIndicator` 从顶栏底边（`Alignment.BottomStart`）移至顶栏顶部（`Alignment.TopStart` + `windowInsetsPadding(WindowInsets.topSystemBars)` + `2.5.dp`），不再斩断顶栏下方渐变。
    - **外观页配色网格**：更新 `AppearanceScreen.kt`，取消横向滑动 `LazyRow`，在宽屏与窄屏统一将色卡列表置于 `PreviewStage` 下方；支持壁纸动态取色时按 4×4（16 项）排列，不支持时按 3 行 × 5 列（15 项）自适应列宽展示。
  - **已验证**：
    - Java 21 下 `:shared:desktopTest --tests "*FlClashDock*" --tests "*WaveE*" --tests "*AppRuntimeTest.homeShowsTheInlineSyncBarInTabletAndMacLayouts*" --console=plain` **26/26 全通过**（含新增的连续逐帧拖拽提交回归与透明液态玻璃渲染图核对 `.artifacts/flclash-glass/dock-*.png`）。
    - `BJTU_ANDROID_ABIS=arm64-v8a` 下 `:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:androidApp:assembleDebug` 全部通过，并将产物复制到 `C:\Users\zjg\Downloads\BJTUselfService-2.0.4-Alpha-flclash-glass-arm64-v8a-debug.apk` 供真机自测。
  - **未验证与阻塞**：
    - 真机 `arm64-v8a` 交互手感、底栏通透度与顶部加载横条效果待用户实机验看（已按用户要求跳过模拟器测试）。
    - iOS 原生 Swift 编译（`NativeChromeBar.swift`）与 iOS 模拟器液态玻璃效果无法在 Windows 宿主完成，待 macOS / PR CI 验证。

- **Android 平板首页同步进度条（本地提交，待合入）**：中等和宽窗口首页在同步或恢复会话时复用桌面首页顶栏底部的进度条，覆盖绘制避免把列表往下推。紧凑 Android 首页沿用顶部状态胶囊。
  - 验证：Java 21 下 `:androidApp:assembleDebug :shared:desktopTest --tests '*AppRuntimeTest*' :windowsApp:compileKotlinWindows :desktopApp:compileKotlin` 成功，49 项通过；新增 Compose 布局回归检查 Android 中等、宽、紧凑窗口和 macOS 宽窗口。未在实际平板验收。

- **首页首屏恢复上次缓存（已验证，待合入）**：静默登录和本地缓存恢复并行；首个首页等待本地缓存汇合后一次显示。教学周从账号已有 `academic_weeks_v1` 的日期范围确定，已过期的旧学期缓存不会给今天标周数，仍由原流程在线校历核验。48 小时截止使用缓存作业（含已启用的校园数据源）、手动作业和完成状态，并按本次启动时间重算；不另存可能过期的提醒数字。
  - 验证：Java 21 下 `:shared:desktopTest --tests '*AppRuntimeTest*' --tests '*CourseScheduleScreenModelTest*' --tests '*Home*'` 330 项全通过，含登录请求一直挂起时逐帧检查首个首页，以及过期学期校历回归；`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows` 和 x86_64 模拟器用 `:androidApp:assembleDebug` 成功。
  - Android 16 平板模拟器用独立样例包实际冷启动：覆盖安装后原进程 5381 消失，重开为 6656；日志确认读的是已存在的 SQLite 数据库，登录故意挂起。截图 `.artifacts/home-cold-cache/android-cold-start.png` 中同时显示「登录中」「第 7 教学周」「48 小时内截止 · 2 项待完成」。模拟器的 `com.android.systemui` 无响应弹窗遮挡交互，未负载采样或测交互延时；手机模拟器在安装最终样例包后断开。

- **外观开关与首页同步卡顿（在当前分支，待合入）**：
  - 参考项目：PiliPlus `217fb54` 克隆到 `.artifacts/PiliPlus/`，平板实测其有「悬浮底栏」及「MD3样式底栏」；FlClash 0.9.5 的主题页实测有「液态玻璃」。新开关默认开启并保存在本机，关闭后 Compose 壳层改用实色且底栏停止采样和抬起。iOS 壳层继续使用 UIKit 的系统材质。
  - 首页刷新直接在原页面进行，同步详情由状态胶囊打开。Android 移除重复的进度动画，同步期间日程更新不跑列表位置动画。日程行合并读屏文案并保留点击动作，滚动组件仅在有原生顶栏消费偏移时订阅和上报。未变更学校请求与会话恢复流程。
  - 冷启动：登录中只读账号本地课表、作业和考试，登录完成后再联网；校历确认前标题显示「日程」，仍不显示未确认周次。Android 高对比配色按需计算，Monet 按实际读取的色阶求色值；会话过期及响应解码移到后台，首页按日期一次归档事件。
  - 平板调试：第一次主线程 Simpleperf 的 571 个样本中，48.65% 经过 Compose 无障碍节点计算。实机确认开关关闭、重启保持关闭、重新开启，以及同步中可切到应用页。
  - Release 对照：小米平板 8 Pro 同签名覆盖旧 CI 包（`1b6810fe`）与新包，各三次 force-stop → 启动即滑。Android 首屏中位数 528 → 293 ms，帧耗时 P95 中位数 20 → 9 ms，运行末尾 120 帧中最长帧由 25–34 ms 降至 10–13 ms。整个窗口仍有长帧，P99 中位数 85 → 109 ms。启动后立即点「应用」的单次对照 P95 57 → 16 ms，P99 250 → 105 ms；实机观察「登录中」时日程已可见。首轮同步状态下另测滑动 P95 9 ms / P99 11 ms。可复跑脚本和原始 `gfxinfo` 在 `.artifacts/home-refresh-profile/`。
  - 构建与回归：Java 21 下 `:androidApp:assembleDebug :androidApp:assembleRelease :shared:desktopTest --tests '*AppRuntimeTest*' --tests '*Home*' --tests '*Monet*' --tests '*FrostedChromeAndSidebarTest*' --tests '*CacheStoreTest*' --tests '*TopScroll*' :windowsApp:compileKotlinWindows :desktopApp:compileKotlin` 成功，定向 341 项通过。额外扩大到独立作业滚动回顶的早期一轮 254 项中 1 项失败，干净 `1b6810fe` 同样为高度预期 48、实际 23。平板已覆盖安装最新 Release 本地包，Windows 主机未运行 iOS 原生编译。

- **iOS IPA 打包排查（2026-12-06）**：包耗时增长集中在 Xcode 的共享 Kotlin/Native Release framework 步骤。2026-11-04 / 11-23 / 12-03 / 12-04 成功用时约 19 / 24 / 35 / 42–48 分钟，签名、封包与上传均在一分钟内。12-05 run `47516097896` 首次运行达 90 分钟限制，重跑命中 Gradle 依赖缓存仍在 `cinteropUikitSheetIosArm64` 因 runner 出网失败；run `47534496410` 因共享代码 `putIfAbsent` 在 Native 不存在而快速失败，`da57ff21` 已修。GitHub 12-04 01:00–02:30 UTC 的已知 Actions 事故早于本仓库相关运行，且上游同日的 runner 分配报告属于未取得机器的排队。缓存补丁已在 `9e4628a4`，当前排查未修改工作流。北京时间 01:05，最新 run `47537170498` 的三个其他平台均已出包，iOS 的 `Build unsigned iOS app` 已进行约 88 分钟，`Package IPA` 和 `Upload IPA` 等待中，GitHub 日志归档接口尚未提供该任务日志。

- **首页周历完成状态与切日崩溃修复（在当前分支，待合入）**：CITEL 独立折扣事件沿用作业真实完成状态，已完成时在琥珀色「折扣开始」标签旁显示独立的绿勾与文字。课程行键区分北京时间发生日期与课表时段，完全重复的事件记录按出现次序使用不同的键。回归包含已提交与待提交的折扣行，以及同一门课同一天两时段、同一记录重复返回并连续切日。
  - 验证：Java 21 下 `:shared:desktopTest` 的首页周历、完成状态与提醒定向用例共 54 项通过（含实际首页的 13 次快速日期切换），`:windowsApp:compileKotlinWindows`、`:desktopApp:compileKotlin`、`BJTU_ANDROID_ABIS=arm64-v8a,x86_64 :androidApp:assembleDebug` 通过。样例渲染在 `multiplatform/.artifacts/home-discount-reminders/ui/day-list-*.png`。
  - 未验证：当前 Windows 安装版、真实账号与 iOS 原生编译。云端验证使用本次分支打包。

- **紧凑底栏透镜补修（待远端打包、真机验收）**：Compose 壳层在透镜抬起时以 `GraphicsLayer` 采样当前页面并局部放大，外框降低底色和阴影强度。透镜抬起时宽高各增 24.dp，再按拖动速度轻微改变比例。位置直接跟随拖动，放手继承横向速度进入弹簧。减少透明度和增强对比度回到实色，减少动效跳过采样与形变。
  - 验证：Java 21 下 `:shared:desktopTest` 四套定向回归共 25 项通过，含浅色和 OLED 的实时背景采样像素断言，`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`BJTU_ANDROID_ABIS=arm64-v8a,x86_64 :androidApp:assembleDebug` 通过。渲染图在 `.artifacts/wave-e/rendered/bottom-lens-raised-*.png`。
  - 未验证：Android 手机模拟器 `emulator-5556` 在刷新本线程的 Device 面板连接后仍报 `DEVICE_IN_USE`，未安装探针或目视动画；本机不能构建 iOS，macOS / Windows 桌面实例未启动。
- **教室人数索引 iOS 编译修复（待远端验证）**：`ClassroomPeople.kt` 用 Kotlin 共享 API 保留首个同名记录，`ClassroomPeopleTest.kt` 覆盖同名记录及房号兜底。`:shared:compileCommonMainKotlinMetadata` 已无 `putIfAbsent` 的诊断，仍有 `ShellPageScaffold.kt` 的四条已知 `navigationevent.compose` 元数据错误。iOS 原生编译由本轮 KMP package 验证。

- **Wave E：真机体验与性能打磨（未提交，全部改动都在本工作树）**
  - 问题 1 首页大卡粘连：`HomeScreen.kt` 的 `gap()` 改为在 `LazyListScope` 构建期逐段取定（`failureGap`/`anchorGap`/`discountGap`/`dueSoonGap`/`changesGap`/`weekGap`/`servicesGap`），首块 0.dp、其后每块 12.dp；`HomeWeekAgendaLayoutTest` 只断言间距行为，间距数值由渲染测试按像素核对。
  - 问题 2 玻璃双层叠层 + 不 Q 弹：`FrostedChromeSurface` 改成 `glassPane` 管道（外部扩散影 → 裁外形 → tint + 顶部柔亮 → rim 1.2.dp + hairline 0.67.dp），参数在 `frostedChromeSpec`；`ExpressivePress` 用 `Animatable` + `PressInteraction` 监听，按下走 FlClash `_pressSpring`，短按补 `SHORT_TAP_PULSE_MILLIS = 50` 脉冲，`elasticPull` 打开 `_rubberBand`（上限 4.dp）/拉伸 0.5。
  - 问题 3 切首页卡顿：`MonetSemantics` 加 32 容量 LRU（`semanticColorsSolveCount()` 供测试断言）；`AppSidebar` 的 `bounds` 改用 `snapshotFlow` 喂 `Animatable`，绘制只读动画值，首次量到直接落位。
  - 问题 4/5/6：`wideRouteTransition` 280ms（减少动效 120ms）；`AppSidebar` 真实宽度 `animateDpAsState` + 测量阶段读宽度、内容按展开宽度排版 + `sidebarRevealShape` 裁切，`sidebarWidthAtProgress` / `sidebarExpandProgress` / `sidebarLabelAlpha` 供测试；`ShellLayout` 宽屏 `Row(fillMaxSize())` 贴边、安全区只由侧栏与顶栏各消费一次，侧栏 `surfaceContainerLow` + 0.5.dp 右缘分隔线。
  - 问题 7/10：`AgendaDayCell` 圆角固定 16.dp；`agendaColumnCount` 恒 7（< 260.dp 才 4 列）；`agendaMarksPlacement` 抽出后绿勾单独出现时严格居中。
  - 问题 8：`RememberOccupancyPalette` / `OccupancyPalette` / `occupancySlotStartTimes` / `RoomPeopleIndex` 全部在 `LazyColumn` 外算好；`currentPeriodHighlight` 用 2.dp 描边 + 顶部强调条替代 `dropShadow`；`GroupedCardRow` 纯展示快路径。
  - 问题 9/13：邮箱 `itemsIndexed` + `groupedCardPosition`、删 `HorizontalDivider`、行距 2.dp；`TopBarCalendarAction` 的「写信」改 `ChromeCircleButton` + `ComposeMailGlyph`，其它文字动作 48.dp 触区居中包 36.dp 胶囊；课程表 `CourseControlBar` 合并周次与类型/日期为一条 44.dp 单行（`dense` 版 `CourseWeekNavigationGroup`）。
  - 问题 11/12：`CompactBottomNavigation` 重写为 `FloatingGlassBar`（`FloatingBarTokens` 全部标注 FlClash 出处，透镜 platter ↔ 玻璃透镜随 lift 交接，Initial 通道消费拖拽、`selectable` 保留点击与读屏）；`compactBottomBarWidth` 2–3 入口收束居中、≥4 入口铺满（上限 440.dp）。
  - 待办：iOS 模拟器/真机、macOS/Windows 实例目视、真机触屏与拖拽手感、真实账号数据下的四个页面。

- **Material 3 Expressive Wave D 第一批（未提交）**
  - D0 按用户最新决定，撤下旧智慧教学通道的页内风险文案和侧栏总提示，删除同会话关闭状态。已有端点、协议、白名单和会话策略沿用现有实现。
  - D1 宽屏详情统一用 `ExpressiveDetailPane`，右栏独立滚动，缺省状态使用静态纸片图标，工作区加载接入 Expressive 指示器。统一四来源作业、课表网格、两类教室、考试、成绩、邮箱、课件、回放及附属页内容表面。成绩详情选中用中性卡面、7% 主色状态层和 3.dp 主色短条，计算勾选和详情操作各有独立语义。
  - D2 固定触区与同形状态层串联壳层按钮、自定义行和日期格，按控件分级缩放并提供减少动效分支。侧栏根据实测行位置绘制一个指示器，折叠时一次提交主内容目标宽度，在侧栏内裁切与淡变。宽屏路由采用 180ms 纯淡变，减少动效为 120ms 线性淡变。紧凑导航沿用原路径。
  - 视觉对照放在 `.artifacts/wave-d1/rendered/`，全部使用离线样例数据。自查修正了课表样例周次格式、成绩样例分数字段和侧栏深色文字对比度。
  - **第二批 D3 + D4 已实现（未提交）**：
    - D3 首页：周历卡统一 16.dp 横向 / 14.dp 纵向内距（Pager 与宽屏分支同一份）；周历卡 + 日期标题 + 当日各条事件拆成外层 Lazy items（键 `种类@日期#业务id`，连接分组位置保留，切日按 `animateItem` 淡入淡出）；日详情区域的左右滑切周改成条目级手势；去掉 7 个日期格各自的 `BoxWithConstraints`（外层一次量列数/格宽，红条 70% 与绿勾由一次轻量布局决定，空间不够优先保红条）；`calendarHeightPx` 改为按「周列表 + 列数 + 字号 + 密度」重置的一次求解，不再只增不减、也不回灌 Pager；新增 `HomeWeekProjection`（当前周 + 邻周，LRU 3）替代滑动时的全量过滤排序；30 秒时钟下沉到 `HomeAnchorSection`，只把「有没有正在上的课」这一位广播出去（值不变不写状态），周历与日列表不再每 30 秒重组。
    - D4 设置：五段分组（账号与登录 / 课程体验 / 导航与本机行为 / 更新与关于 / 本地数据与会话），外观首项改明亮 `contentCard` + 40.dp 色卡纸片，开关行整行 `expressiveToggle`（与 28.dp 卡片同形、零矩形水波纹），更新源改 `ConnectedChoiceRow`，清缓存/全量清理改动作行且 `AppleAlert` 文案与 `Destructive`/`Cancel` 范围不变，新增「更新日志」入口（走 `navigateToSection(CHANGELOG)`）。
    - D4 底栏：非 iOS 紧凑底栏改悬浮磨砂胶囊（`FrostedChromeSurface.FLOATING_BAR`，12.dp 边距、8.dp 悬浮、64.dp 内容高、6.dp 阴影；增强对比度或减少透明度退实色），选中指示器是一枚按各入口实测横坐标/宽度滑移的共享胶囊，入口 ≥48.dp 触区；壳层收敛出一条 `showsCompactBottomBar`，底栏上报「胶囊 + 悬浮间距 + 系统安全区」完整遮挡高度写入 `LocalBottomBarClearance`，页面改走 underlap（视口到底边、末项停在胶囊上方）。iOS 紧凑分支与原生 `UITabBar` 未改。
    - D4 浮层与图书馆：`FloatingActionPill` 退场期间保持实测净空、离场后清零，入场位移上限 8.dp；图书馆账户卡/借阅/历史改 `contentCard` 分组行、选项卡改 `ConnectedChoiceRow`、超期用局部语义红标，续借条迁入 `FloatingActionPill` 并按完整底栏净空让位。
    - 未验证：macOS / Windows 实例目视、签名 iOS 模拟器（原生 `UITabBar` 与玻璃顶栏）、Android 真机帧时序（Perfetto）、真实账号登录后的图书馆续借与课表/首页跳转、真液态玻璃（背景实时模糊，本波按 DESIGN §4.4 保持「基线磨砂」）。

- **Material 3 Expressive Wave C（未提交，Android 模拟器已实拍）**：
  - **板块 1 全局语义表面角色**：新增 `feature/theme/ExpressiveSurfaces.kt`（`pageCanvas` / `contentCard` / `nestedSurface` / `controlSurface` / `heroCard` / `secondaryAnchor`），按 `ColorScheme` 实际明暗统一映射，同时根治 15 组莫奈色卡与 **Android 壁纸动态取色**的「前景背景融合」：深色下 `contentCard` 取 `surfaceContainer`（不再误落比底更黑的 `surfaceContainerLowest` tone 4）。`MonetPalettes.kt` 表面阶梯与官方 M3 完全同构（浅色 100/97/92–94/90/87，深色 4/6–8/10/15/20/26，纯黑 OLED 2/6/11/16/22），画布彩度收敛到 5.5–8.5（浓郁档 +4）；`ThemeResolution.kt` 新增「壁纸取色 + 纯黑」路径（只压黑画布、保留系统容器阶梯）；`App.kt` 根底色 / `IosHostBackground` / `ApplyPlatformSystemBarAppearance` / `ShellPageScaffold` / `PageSearch` / `CompactAppTopBar` / `AppearanceScreen` 全部走 `pageCanvas`。
  - **macOS 宽屏深色反馈（用户新增）**：彻底消灭用 `surfaceVariant` 当大面积面板底色的老写法。宽屏右侧详情外框（成绩 / 课程 / 考试 / 作业聚合 / 邮箱列表）统一改为干净 `pageCanvas`，内部卡片再浮 `contentCard`；分段轨道、筛选胶囊、表格槽改 `controlSurface` / `nestedSurface`。`ExpressiveSurfacesTest` 用标准 M3 壁纸阶梯 + 15 色卡 × 3 风格 × 浅/深/纯黑断言 `contentCard` 恒亮于 `pageCanvas`、绝不反转。
  - **板块 2 非 iOS 液态玻璃壳**：新增 `feature/shell/FrostedChromeSurface.kt`（半透明 tint、0.75.dp 顶部渐淡高光、4/8.dp 阴影、`fastSpatialSpec` 按压缩放、减少透明度退实色、减少动效关弹性）与 `ChromeCircleButton`（iOS 保留原实色圆钮，**绝不调用磨砂壳**）；接入 `CompactAppTopBar` 返回/刷新/状态/搜索与作业回顶按钮。`AppSidebar` 重写为 Q 弹可折叠（展开 228.dp / 收起图标轨 74.dp，`defaultSpatialSpec`，`LocalReduceMotion` 直接切换，顶角自绘折叠钮 + 「收起侧栏 / 展开侧栏」语义，选中态柔和胶囊 + 3.dp×18.dp 主色指示条，收起态账号退为首字头像）；`ShellLayout` 去掉 `weight(0.22f)` 改由侧栏自管宽度，主内容 `weight(1f)`，宽屏 `NavDisplay` 改淡入淡出 + 0.985 极轻微缩放。
  - **板块 3 作业页**：新增 `feature/assignment/AssignmentDetailComponents.kt`（`AssignmentDetailHeroCard` / `AssignmentDetailSectionCard` / `AssignmentDetailActionBar` / 主次危险按钮，危险操作走 `AppleAlert` Destructive）；`ManualAssignmentDetail.kt` 全面重写；课程平台 / 物理在线 / CITEL 三类详情页同步接入同一套 Hero + 分组卡。筛选摘要卡改 `contentCard`（24.dp），截止范围与提交状态改 `ConnectedChoiceRow`，课程多选保留 `FilterChip`。
  - **板块 4 成绩页**：新增共享 `feature/shell/FloatingActionPill.kt`（iOS 高可读实体胶囊 / 非 iOS `FrostedChromeSurface`，回报实测高度供列表尾部让位）；`GradeScreen` 顶部 28.dp Hero 锚点以 `displaySmallEmphasized` 显示 `GradeInfoResult.Calculated.averageScore`（复用 `formatOneDecimal`，不解析 `formattedMessage`），列表改 `GroupedCardRow`（`contentCard` 浮于 `pageCanvas`，2.dp 缝隙），自选计算浮动胶囊实时显示加权均分 / 门数 / 清空 / 退出。
  - **实拍中发现并修复**：`FloatingActionPill` 的调用方 modifier 原先被套在内层 Box 上，导致胶囊被摆到列表顶部而不是底部（实拍截图确认）——改为把 modifier 作用在 `AnimatedVisibility` 容器上后正常。
  - 未验证：iOS（Windows 主机不能构建 Xcode / 模拟器）、macOS 实例、真实账号登录后的导航与真实课表数据、真实服务器同步；成绩页课程性质徽章在探针 fixture 下不显示（fixture 的 `courseTypesByCode` 按课程代码键控，与成绩行不匹配，非回归）。

- **Material 3 Expressive Wave B（未提交，Android 模拟器已实拍）**：
  - 板块 1：`MonetVariant`（默认配方 / 撞色 / 浓郁）接入 `AppPreferences`、`CacheStore`（`SettingKey.PALETTE_VARIANT`）、`SettingsScreenModel.setPaletteVariant`、`ThemeResolution.resolvePaletteScheme`、`App.kt`、各端 `ThemePlatform*.kt`、`IosHostBackground.kt` 与外观页；未知值回退 `STANDARD`，增强对比度与壁纸取色仍压过风格。`ConnectedChoiceRow` 去掉选中态 1.dp 描边（只留键盘焦点 2.dp），`PreviewStage` 改为 0.5.dp 低透明度柔边界。
  - 板块 2：首页 Hero 锚点（`displaySmallEmphasized` 倒计时，窄屏/长文案降级 `headlineMediumEmphasized`）、多场并发连接行、无课时 48 小时截止升格为锚点；48 小时提醒与开始折扣分组卡；周历日期格 4.dp 截止红胶囊 + 独立绿色对勾（红条优先）；`AgendaEventRow` 改为显式 `AgendaEventKind` + `AgendaEventStatus`，**已提交只让截止类变绿，开始/折扣开始保持琥珀**。
  - 板块 3：课表连接式周次导航（上一周 / 周次 / 下一周，外半高圆角、内侧 4→8.dp、边界禁用、读屏播报周次与区间）；视图模式与课表类型改用 `ConnectedChoiceRow`；今日表头 `secondaryContainer`；进行中课程用类别色描边 + 「进行中」；列表模式改 `GroupedCardRow`。Pager / 触摸板切周与版本令牌逻辑未改。
  - 板块 4：新增 `MonetVariantTest`（含 15 色卡 × 3 风格 × 浅/深/纯黑对比度）、`HomeWaveBTest`、`CourseWeekNavigationGroupTest`；`HomeDiscountRemindersUiTest` 按新的无课锚点文案与顺序更新（原断言写死旧文案与「折扣在截止上方」）。
  - 未验证：iOS（Windows 主机不能构建 Xcode / 模拟器）、macOS 实例、真实账号登录后的导航与真实课表数据、真实服务器同步。`DESIGN.md` / `AGENTS.md` 本轮未被代理改动（`DESIGN.md` 的改动是本任务开始前就在工作树里的）。

- **外观与配色（Wave 5，基本完成，原实现提交 `3c18f8c3`，本轮已补齐 FlClash 液态玻璃底栏、顶栏分组与外观网格）**：
  - 配色引擎从手写 `ColorScheme` 改为 **HCT 运行时生成**（`MonetColorScience.kt`，零依赖移植 material-color-utilities，黄金测试逐值对齐官方库）；色卡扩到 **15 组**（保留原 8 个 id，新增埃特勒塔 / 威尼斯礁湖 / 吉维尼草甸 / 向阳金 / 圣乔治马焦雷 / 山茶粉紫 / 鸢尾花）。
  - **交大蓝重取色**：`0xFF385885` → 种子 `#0068B7`，并把各端平台默认配色改成同一份，「不选色卡」与「选中交大蓝」仍等价。
  - 新增**纯黑模式**（FlClash 式：底色纯黑、容器层整体下移保留层级）与**主题模式**（跟随系统 / 浅色 / 深色，偏好 `theme` 之前存着但从未接线，这次接上）；两个新偏好：`pureBlack`、`theme` 生效。
  - **语义色系统**（`MonetSemantics.kt`）：截止 / 已提交 / 即将开始 / 课程 / 实验 / 考试 / CITEL 的色相固定、明度按当前表面现场求解，标记 ≥ 3:1、胶囊文字 ≥ 4.5:1、容器彩度封顶 16；首页 / 作业 / 物理在线 / 教室占用的写死色值全部换掉。日程格不再整格铺 `errorContainer`，改成中性容器 + 底部语义色条。
  - **独立「外观」页**（`AppearanceScreen.kt`，路由 `APPEARANCE`）：小手机框预览（首页 / 作业 / 成绩，竖排切换栏在侧面）+ 主题模式分段 + 纯黑开关 + 横向滑动色卡行；设置页最上方改成入口卡。
  - 未验证：iOS 模拟器 / 真机 / macOS 实例目视（顶栏玻璃、横向滑动手感、读屏）；色卡生成耗时未在真机测。
  - 与调研结论的差异：调研推荐引入 `material-kolor:5.0.1`，实际采用**零依赖自研引擎**（已逐值对齐官方，避免依赖与版本陷阱）。
- **课程回放：播放器与播放页（Wave 6）**：关闭按钮挡内容、长按选中文字、旋转后内容丢失、±15 秒可去掉；重新评估原生 `AVPlayer`（双路画面不能静默丢）；手势本身未实机验证。
- **作业（Wave 7，基本完成）**：Android 和桌面使用日历、钟面选择，iOS 保留 UIKit 选择器，各端按北京时间选取。次日 `00:00` 和前一日 `24:00` 写成相同 epoch，按学校口径回显。课程选择保留标题与正文，列表卡片显示来源、完成标签，详情展示完整正文和操作。完成状态按 revision 同步，旧数据库增量迁移，墓碑继续保留。已完成从首页 48 小时提醒移除，仍可在作业列表、搜索及日程中查看。忽略在本机保存。
- **空间扫描（本轮范围外）**：App 内合计 2.8 MB 与系统「文稿与数据」11.5 MB 对不上。
- **打包与发版**：测试包验收（macOS 已实测，其余端待用户验收）；发版形态（`v2.0.4-KMP` 还是继续 Alpha）待定。

## 已知限制与日常维护备忘

- 校园网限定：物理实验、演示实验、物理在线需校园网；物理实验主域名失败或 6 秒超时回退 `http://59.64.5.228/`；智慧教学直连 module 28 会被跳旧 CAS，走本科服务平台 `jwcZhjx` 回退；教务 `aa.bjtu.edu.cn` 偶发拒绝 443 时保留离线缓存。
- 会话过期且学校恰好要求验证码时，后台静默恢复会停下交给用户。
- 测试环境差异：Windows 本机跑全量 `desktopTest` 时 `DesktopAgentIntegrationTest`（3 项）、`MacUninstallCleanerTest`（2 项）和 `StorageMaintenanceTest` 的软链接用例（1 项）失败。前两组为已知平台差异，软链接用例报当前用户缺少创建软链接的权限。
- Wave C 实拍用的探针在 `.artifacts/wave-c/probe`（`probe.gradle` init script + `shared/WaveCProbe.kt` + `app/WaveCProbeActivity.kt` + `AndroidManifest.xml`）；构建命令是 `BJTU_ANDROID_ABIS=x86_64 ./gradlew --offline -I ../.artifacts/wave-c/probe/probe.gradle :androidApp:assembleDebug`，产物 applicationId 带 `.wavecprobe`。探针页签：应用 / 首页 / 作业 / 作业详情 / 成绩，底部第二行切浅深 / 纯黑 / 1.5× / 换色卡 / 自选。
- 宽屏无窗口渲染导出用 `desktopTest` 里的 `WaveCRenderExportTest`（写 `../.artifacts/wave-c/rendered/`，产物需从 `multiplatform/.artifacts/` 挪到仓库根 `.artifacts/`）。
- 该 AVD 的 `agent-device` 会话若被其它线程占用，直接 `open` 会报 `DEVICE_IN_USE`；可加 `--wait`，或复用占用的 `--session`（本轮复用的是 `t3-ddc77cd7a9209badc3642efb`）。
- Windows 本次使用 `C:/Users/zjg/jdk21/jdk-21.0.8+9` 和 `C:/Users/zjg/Android/Sdk` 构建。

## 接下来

1. Wave B/D 收口：iOS（Xcode 构建、原生玻璃与 sheet 目视、原生 `UITabBar` 下的净空）、macOS / Windows 实例（宽窄窗口、悬浮底栏、设置分组）、真实账号登录后的首页 / 课表导航 / 图书馆借阅待验。
2. 等待 `KMP package` run `47383252976` 完成并下载四端测试包。
2. 实机验收 Wave 5 与 Wave 7，重点检查 iOS 顶栏玻璃、桌面编辑菜单焦点、日期与时间选择、详情和无障碍。
2. 在真实 Site 增量执行 `0006` 后验证两台设备的完成、取消完成、并发编辑与墓碑。
3. 验收本次 KMP package 测试包（macOS 已实测；Android / Windows / iOS 待用户验收）。
4. Wave 6 课程回放暂不做；空间扫描不在本轮。
5. 全部收口后再决定发版形态并合入 `main`。
