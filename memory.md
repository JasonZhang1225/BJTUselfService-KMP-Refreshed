# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-19）
>
> - **当前分支** `feat/2.0.5-dev`，版本 **2.0.5-Alpha / Build 50**，未合入 `main`、未打标签。
> - **本地与远端分支/工作树已清理对齐**，仅保留 3 个分支且与 `origin` 同步：
>   - `main`（`dcec954b`，正式版 2.0.4-Expressive）
>   - `feat/2.0.5-dev`（2.0.5 主线，当前主工作区）
>   - `feat/encrypted-personal-sync`（`61cdb931`，未完工加密同步原型，保留在独立工作树 `.t3/worktrees/BJTUselfService-KMP-Refreshed/feat-encrypted-personal-f349529d23ab53a2` 且已原样推送 `origin`）
> - **公有后端自定义域名已上线双活**：Cloudflare `flower-quotes-worker` 已同时启用 `https://flower.myaiworkplatformzjg.xyz` 与 `https://flower-quotes-worker.zjgworkpsn.workers.dev`，客户端统一通过 `PublicBackendEndpoints.kt` 的 `PUBLIC_BACKEND_ORIGINS` 按序降级。
> - **线上宣传页**通过 `main:/docs` 发布（当前线上为 2.0.4：https://jasonzhang1225.github.io/BJTUselfService-KMP-Refreshed/ ）；2.0.5 页面与素材留在开发分支同一路径（`docs/index.html` + `docs/assets/`）。

## 进行中

- **2.0.5 主线收尾与稳定性修复（`feat/2.0.5-dev`）**：
  - 已合入内容：应用页自由排序与隐藏/恢复、公有后端 V3 公开数据入口（公告/节假日/活动主题）、Windows 增量热更/一次 UAC 迁移/正式 Ed25519 公钥/UTF-8 `@argfile` 修复、PR 自动打标签工作流 `.github/workflows/auto-label.yml`。
  - 本轮收尾修复：
    1. **CI 修复**：修正 `MoreWorkspaceEditingRenderTest.autoScrollNearBottomAccountsForFloatingBottomBarClearance` 在 macOS CI 上首行「课程表」滚出视口被回收导致失败的断言。
    2. **图书馆座位页修复**：移除主页面顶栏、全馆概览卡片与违约/取消记录面板的所有横向 `LinearProgressIndicator`（仅保留右上角刷新按钮旋转指示）；预约成功后自动回顶展示新插入的「我的预约」卡（普通刷新仍保持位置）；修复 iOS `NativeScrollHost.swift` 上方新增卡片后下拉卡在 0 偏移且顶栏失糊、`TabRootNavigationController.swift` 弹 Sheet 时误覆写顶栏 inset；协调 `IosNativeSheetPresenter` 与 `IosNativeAlertPresentation` 避免关闭 Sheet 与弹出结果 Alert 竞态、加重试令牌与单次触发保护。
    3. **Android 路由与公有后端双域名**：`isNativeDetailRoute` 改为直接复用 `toAppRoute()` 唯一真源，修复 Android 紧凑端点击「小花会说台词」（`FLOWER_QUOTES_SETTINGS`）被 `NativeDetailActivity` 静默拒绝的问题；Cloudflare 绑定 `flower.myaiworkplatformzjg.xyz` 并保留 `workers.dev` 兜底，客户端新增 `PublicBackendEndpoints.kt` 统一多域名按序降级并拦截域名过期停靠 HTML 页以便自动切换兜底源。
  - 验证：`cloudflare/flower-quotes-worker` `npm test` 106/106 通过且 `wrangler deploy` 成功，实测自定义域名与 `workers.dev` 两路 `/v1/flower-quotes.json` 均返回 HTTP 200 且 ETag 一致；KMP 本机 `:shared:desktopTest` 覆盖定向与图书馆/公开数据/小花/安全/应用页 43 个测试类（242 项）全绿，`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:androidApp:assembleDebug` 全部通过。未验证：iOS/macOS 原生编译（交由 CI）、真机 iOS 26/27 预约回顶/弹窗/模糊及华为/荣耀实机复核。
- **Sites 个人同步端到端加密原型（`feat/encrypted-personal-sync`，`61cdb931`，独立工作树保留原样、已推送 `origin`）**：AES-256-GCM 协议与内存 CAS 原型已完成，尚未接生产 Site/Worker/R2/WebDAV，待后续单独收尾。

## 当前痛点与风险

- **iOS/macOS 原生编译与真机交互在本机（Windows）无法验证**：本轮涉及 `NativeScrollHost.swift`、`TabRootNavigationController.swift`、`IosNativeAlertPresentation.kt`、`IosNativeSheetPresenter.kt`，需以 GitHub Actions macOS/iOS check 和真机复核为准。
- **自定义域名有效期**：`flower.myaiworkplatformzjg.xyz` 只有一年且不打算续期；客户端已在 `PublicBackendEndpoints.kt` 保留 `workers.dev` 长期兜底并预留插入新域名的位置。
- **线上 Site 版本 13（发布版本 2.0.5-Alpha，模板 2.0.4，源码 `05f6e69b`，D1 0007）**：多设备完成/取消、冲突合并与旧版提示仍需真实实例验证；canonical 插件版本 2.0.6 未随模板同步。

## 接下来要做的事

1. 观察 `feat/2.0.5-dev` 推送后的 GitHub Actions `kmp-security-check`（确认 macOS `desktopTest` 与 iOS compile 全绿），并在真机抽查图书馆预约与 Android 华为/荣耀端打开与拉取表现。
2. 后续单独收尾 `feat/encrypted-personal-sync`。
3. 准备正式发布 2.0.5 时再同步四端版本号、`AppUpdateChecker`、发布说明 `docs/releases/v2.0.5*.md` 并合入 `main`。

## 日常维护备忘

- 文档分工与读写规则见 `AGENTS.md`：未合入改动只记在本文件「进行中」；合入或发版后移入 `history_full.md` 末尾，不改写旧条目。
- `memory.md` 是动态记忆：每次任务结束增删改，已解决痛点删除，已合入事项移入日志，同一事项不能同时出现在「进行中」和「接下来」。
- 本地验证产物放 `.artifacts/`（已忽略）；新建工作树放 `.artifacts/tree/<app名称>/`。
- 本机 Android SDK 在 `C:\Users\zjg\Android\Sdk`；模拟器 `BJTU-API36-x86_64`（手机）与 `BJTU-API36-tablet-x86_64`（平板）。Gradle 命令都在 `multiplatform/` 下执行。
