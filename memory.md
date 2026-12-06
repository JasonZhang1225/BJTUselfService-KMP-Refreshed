# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-07）
>
> - **当前分支**：`feat/2.0.4-dev`，版本 **2.0.4-Alpha / Build 49**。2.0.4 开发收口：**唯一未完成项是 Wave 6 课程回放播放器的多平台验证**，其余（Wave A–E、FlClash 玻璃、Wave 5 外观配色、Wave 6 存储占用、Wave 7 手动作业）均**基本完成**。
> - **四端发布包已在本机构建并分发（2026-12-07 01:25）**：Windows 宿主编出 Android release APK（7.1 MB，签名 v2，versionCode 49）与 Windows MSI（88 MB，ProductVersion 2.0.4）；Mac 宿主编出未签名 IPA（25 MB，ad-hoc 签名 + App Group entitlements 已验证）与 DMG（87 MB，`hdiutil verify` 通过）。四个产物已放到 Windows `C:\Users\zjg\Downloads` 与 Mac `~/Downloads` 各一份，两处旧包（`wave6fix3` APK、`androidApp-*-debug.apk`、`kmp-*.zip`、`wave6` IPA 及 zip）已清理，`SideStore.ipa` 保留。SHA-256 见 `.artifacts/release-2.0.4/`。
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
