# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-19）
>
> - **当前分支** `feat/encrypted-personal-sync`，2.0.5-Alpha / Build 50。以 `origin/feat/2.0.5-dev` 的 `77020b24` 为基线，移入 `61cdb931` 实验，新增四个独立子账号的可选密码同步。仅本地，未推送、未合并、未部署，远端加密分支仍为 `61cdb931`。
> - **验证** 共享定向 267/267、Windows 14/14、独立 Site 模板压缩包解压后 144/144；`:desktopApp:compileKotlin`、`:shared:compileAndroidMain`、`:androidApp:assembleDebug`（Debug 签名 `apksigner` 验签通过）、`:windowsApp:packageMsi`（`msiexec /a` 解包校验 + 隔离配置启动验默认关闭与回环服务 0 请求）全部通过。详见下方进行中。
> - **公有后端自定义域名已上线双活**：Cloudflare `flower-quotes-worker` 已同时启用 `https://flower.myaiworkplatformzjg.xyz` 与 `https://flower-quotes-worker.zjgworkpsn.workers.dev`，客户端统一通过 `PublicBackendEndpoints.kt` 的 `PUBLIC_BACKEND_ORIGINS` 按序降级。
> - **线上宣传页**通过 `main:/docs` 发布（当前线上为 2.0.4：https://jasonzhang1225.github.io/BJTUselfService-KMP-Refreshed/ ）；2.0.5 页面与素材留在开发分支同一路径（`docs/index.html` + `docs/assets/`）。

## 进行中

- **私人 Site 密码同步**（本地独立分支，2026-12-19）：[使用说明](docs/agent/encrypted-personal-sync-prototype.md)。默认关闭，密码和普通 Sites 快照分开。仅物理在线、物理实验、演示实验和 CITEL 的已保存登录凭据进入加密载荷。Site 模板的 0008 迁移新增密文、短期授权两张表。恢复码或两分钟一次性授权码可解锁。桌面端用本地二维码图片，移动端相机只在用户请求时启用。普通 Sites 手动作业路径不变，手动作业密文仍走独立回环实验。未触及小花、公有后端、图书馆或主线安全测试。
  - `multiplatform` 下 `gradlew.bat --offline --continue :shared:desktopTest --tests '*PasswordSync*Test' --tests '*EncryptedPersonalSyncTest' --tests '*Remote*Test' --tests '*IndependentAccount*Test' --tests '*AccountSecurityCoordinatorTest' --tests '*SecurityReleaseConfigTest' --tests '*PhysicsDemoModelTest' --tests '*PhysicsLabModelTest' --tests '*CitelModelTest' --tests '*PhyVlabAccount*Test' :shared:compileAndroidMain :desktopApp:compileKotlin :windowsApp:windowsTest --tests '*PersonalSync*' --tests '*WindowsRemoteSecretStoreTest' --tests '*WindowsDpapiCredentialVaultTest' --tests '*WindowsCacheKeyTest'` 通过。含两个虚构设备接真实模板代码与临时 SQLite、扫码编解码、恢复码、错误/冲突、移除后不回传、浅/深色和大字入口、独立 JVM 重试。模板 `npm test`（144/144）、`npm run build` 成功。
  - 本地测试包（均未使用生产签名 Secret）：Windows MSI（`:windowsApp:packageMsi`）已用 `msiexec /a` 解包校验引导器与 94 个依赖 JAR，并通过 `agent --help` 及隔离 `LOCALAPPDATA` + 内存 `PreferencesFactory` 的 GUI 启动实测，确认无异常崩溃、密码同步默认关闭、未加载手动作业加密原型类且回环测试服务收到 0 请求；Android arm64 Debug APK（`:androidApp:assembleDebug`）已用本机 Debug 密钥构建并通过 `apksigner` 验签。
  - 早期 `685378bf` 加手动作业原型的全量 desktopTest 共 2422 项，2415 通过、1 跳过、6 失败。未修改基线复跑 DesktopAgentIntegrationTest、MacUninstallCleanerTest、StorageMaintenanceTest、SecurityReleaseConfigTest 共 50 项，前 3 组同样 6 项失败，涉及脚本和符号链接等。最终基线只跑上述定向集，SecurityReleaseConfigTest 14/14。
  - 未部署真实私人 Site，未使用真实账号。相机真机实拍、Apple 工具链（iOS/macOS 原生编译与 cinterop）与真机安全存储、Android 模拟器/真机安装运行、系统重启/卸载、丢钥恢复后的回滚防护和独立安全审计仍未验证。旧站需迁移到 0008，不能依靠模板版本号推断支持。

- **2.0.5 主线收尾与稳定性修复（`feat/2.0.5-dev`）**：
  - 已合入内容：应用页自由排序与隐藏/恢复、公有后端 V3 公开数据入口（公告/节假日/活动主题）、Windows 增量热更/一次 UAC 迁移/正式 Ed25519 公钥/UTF-8 `@argfile` 修复、PR 自动打标签工作流 `.github/workflows/auto-label.yml`。
  - 本轮收尾修复：
    1. **CI 修复**：修正 `MoreWorkspaceEditingRenderTest.autoScrollNearBottomAccountsForFloatingBottomBarClearance` 在 macOS CI 上首行「课程表」滚出视口被回收导致失败的断言。
    2. **图书馆座位页修复**：移除主页面顶栏、全馆概览卡片与违约/取消记录面板的所有横向 `LinearProgressIndicator`（仅保留右上角刷新按钮旋转指示）；预约成功后自动回顶展示新插入的「我的预约」卡（普通刷新仍保持位置）；修复 iOS `NativeScrollHost.swift` 上方新增卡片后下拉卡在 0 偏移且顶栏失糊、`TabRootNavigationController.swift` 弹 Sheet 时误覆写顶栏 inset；协调 `IosNativeSheetPresenter` 与 `IosNativeAlertPresentation` 避免关闭 Sheet 与弹出结果 Alert 竞态、加重试令牌与单次触发保护。
    3. **Android 路由与公有后端双域名**：`isNativeDetailRoute` 改为直接复用 `toAppRoute()` 唯一真源，修复 Android 紧凑端点击「小花会说台词」（`FLOWER_QUOTES_SETTINGS`）被 `NativeDetailActivity` 静默拒绝的问题；Cloudflare 绑定 `flower.myaiworkplatformzjg.xyz` 并保留 `workers.dev` 兜底，客户端新增 `PublicBackendEndpoints.kt` 统一多域名按序降级并拦截域名过期停靠 HTML 页以便自动切换兜底源。
  - 验证：`cloudflare/flower-quotes-worker` `npm test` 106/106 通过且 `wrangler deploy` 成功，实测自定义域名与 `workers.dev` 两路 `/v1/flower-quotes.json` 均返回 HTTP 200 且 ETag 一致；KMP 本机 `:shared:desktopTest` 覆盖定向与图书馆/公开数据/小花/安全/应用页 43 个测试类（242 项）全绿，`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:androidApp:assembleDebug` 全部通过。未验证：iOS/macOS 原生编译（交由 CI）、真机 iOS 26/27 预约回顶/弹窗/模糊及华为/荣耀实机复核。

## 当前痛点与风险

- **iOS/macOS 原生编译与真机交互在本机（Windows）无法验证**：本轮涉及 `NativeScrollHost.swift`、`TabRootNavigationController.swift`、`IosNativeAlertPresentation.kt`、`IosNativeSheetPresenter.kt`，需以 GitHub Actions macOS/iOS check 和真机复核为准。
- **自定义域名有效期**：`flower.myaiworkplatformzjg.xyz` 只有一年且不打算续期；客户端已在 `PublicBackendEndpoints.kt` 保留 `workers.dev` 长期兜底并预留插入新域名的位置。
- **线上 Site 版本 13（发布版本 2.0.5-Alpha，模板 2.0.4，源码 `05f6e69b`，D1 0007）**：多设备完成/取消、冲突合并与旧版提示仍需真实实例验证；canonical 插件版本 2.0.6 未随模板同步。

## 接下来要做的事

1. 观察 `feat/2.0.5-dev` 推送后的 GitHub Actions `kmp-security-check`（确认 macOS `desktopTest` 与 iOS compile 全绿），并在真机抽查图书馆预约与 Android 华为/荣耀端打开与拉取表现。
2. 若准备合入 `feat/encrypted-personal-sync`，需先在 macOS/CI 验证 iOS/macOS 编译、真机相机扫码与真实私人 Site 0008 迁移部署。
3. 准备正式发布 2.0.5 时再同步四端版本号、`AppUpdateChecker`、发布说明 `docs/releases/v2.0.5*.md` 并合入 `main`。

## 日常维护备忘

- 文档分工与读写规则见 `AGENTS.md`：未合入改动只记在本文件「进行中」；合入或发版后移入 `history_full.md` 末尾，不改写旧条目。
- `memory.md` 是动态记忆：每次任务结束增删改，已解决痛点删除，已合入事项移入日志，同一事项不能同时出现在「进行中」和「接下来」。
- 本地验证产物放 `.artifacts/`（已忽略）；新建工作树放 `.artifacts/tree/<app名称>/`。
- 本机 Android SDK 在 `C:\Users\zjg\Android\Sdk`；模拟器 `BJTU-API36-x86_64`（手机）与 `BJTU-API36-tablet-x86_64`（平板）。Gradle 命令都在 `multiplatform/` 下执行。
