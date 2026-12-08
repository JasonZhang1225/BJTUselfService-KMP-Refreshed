# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-08）
>
> - 开发分支 `feat/2.0.4-dev`，版本 **2.0.4-Alpha / Build 49**。最新正式版为 `v2.0.3-KMP`，2.0.4 尚未发布。本轮整合发生在开发分支，仍待合入 `main`。
> - 本轮合入作业路由和分栏（`048e7726`）、移动端回放（`17dc86cf`）、课程进度环和键盘焦点（`9d5f2cc7`）、Expressive 设计规范 §8（`e002e75f`）、桌面窗口标题栏（`21803848`）。同时恢复了登录状态机的原有回归测试，修正 Windows CLI 冒烟测试的 schema 断言。
> - 12 月 7 日已合入首页手动作业详情、离线缓存恢复、课程状态卡和登录品牌区（`1ba9c08f` → `9c541f6b` → `2670afff` → `8f345acd`）。当天的四端安装包校验值在 `.artifacts/release-2.0.4/SHA256SUMS.txt`，这批包早于本轮整合。
> - 待验收项目见 [2.0.4 看板](docs/plans/2.0.4-pending.md)。[版本说明](docs/releases/v2.0.4-KMP.md) 与应用内离线更新日志同步。

## 本轮验证

- Windows 上运行 `./gradlew :shared:desktopTest :desktopApp:compileKotlin :windowsApp:compileKotlinWindows :androidApp:assembleDebug --offline --no-configuration-cache --continue`。Android Debug、Windows 与桌面编译通过。桌面共 1,933 项，7 失败、1 跳过，失败为下文 6 项 Windows 环境差异和既有 `IndependentAssignmentScrollToTopTest` 矮窗触区回归。
- `multiplatform/remote-site-template` 的 `npm test` 107 项通过。两份工作流 YAML 可解析，`git diff --check` 与 `python scripts/sync-bundled-changelog.py --check` 通过。
- macOS/iOS 原生编译、模拟器交互和整合后安装包由远端构建及后续实机验收覆盖。

## 进行中

- 五个分支已纳入开发主线。桌面标题栏与播放器全屏在 `ShellLayout` 合并，保留宽屏作业详情路由。iOS 课程圆环保留分支的泛型图标修复及课前递减、课中递增语义。
- GitHub Actions 用开发分支的 `KMP security checks` 验证 Windows CLI、Android、Apple 端和 Site，用 `KMP package` 生成四端测试产物。正式发布日期和下载直链待确定。
- Windows 版标题栏依赖 JBR。此前分支已用 JBR app image 验证标题栏拖动、双击最大化、Snap Layouts 和 150% 缩放下的控制按钮。实机拖边缩放仍有画面撕裂，详细边界见看板。

## 日常维护备忘

- Windows 本机使用 `C:/Users/zjg/jdk21/jdk-21.0.8+9` 与 `C:/Users/zjg/Android/Sdk`。出 Windows 包时 `WINDOWS_PACKAGE_JAVA_HOME` 使用完整 JBR SDK。Windows 的 `python3` 是应用商店占位程序，生成应用内更新日志用 `python` 并设置 `PYTHONUTF8=1`。
- Windows 全量桌面测试已有平台差异。包括 `DesktopAgentIntegrationTest` 3 项、`MacUninstallCleanerTest` 2 项及 `StorageMaintenanceTest` 软链接权限用例 1 项。宽屏无窗口渲染证据放在 `.artifacts/`。
- macOS / iOS 构建和模拟器需要 Mac。Mac 仓库副本在 `~/bjtuss-wave6`，JDK 21 在 `~/.gradle/jdks/eclipse_adoptium-21`。
- 物理实验、演示实验、物理在线需校园网。物理实验主域名失败或 6 秒超时会回退到现有 HTTP 地址。智慧教学直连 module 28 跳旧 CAS 时走本科服务平台 `jwcZhjx`。教务拒绝 443 连接时保留离线缓存。
- 会话过期且学校要求验证码时，后台静默恢复会停下交给用户。
