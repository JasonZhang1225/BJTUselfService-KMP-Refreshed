# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-19）
>
> - **当前分支** `feat/2.0.5-dev`（本次基于 `34ff8e7`），版本 **2.0.5-Alpha / Build 50**，未合入 `main`、未打标签。远端只剩 `main`（`3108eb9f`，正式版 2.0.4-Expressive）与 `feat/2.0.5-dev`。
> - 新增 `.github/workflows/auto-label.yml`。结构校验、29 个模拟用例和 8 个历史 PR 回放通过，尚未在 GitHub Actions 实际运行。
> - **线上宣传页已改为 `main:/docs` 发布**（Pages：Deploy from a branch → main → /docs），线上为 2.0.4：https://jasonzhang1225.github.io/BJTUselfService-KMP-Refreshed/ 。2.0.5 页面与素材留在开发分支同一路径（`docs/index.html` + `docs/assets/`），未部署；可编辑脚本与说明在 `scripts/promo/`。旧 `gh-pages` 分支已删除，回滚 SHA `0b2959b4`。
> - **两个未合入原型分支保留原样**（均基于 `origin/main` `8ae32248`，未推送、未合并）：`feat/public-data-source`（`1a44cb37`，公开数据源公告+节假日，工作树内仍有未提交改动）、`feat/encrypted-personal-sync`（`c10b48a1`，Sites 个人同步 AES-256-GCM 原型）。
> - 本地分支与工作树已收口（仅主工作区与上述两个原型工作树）；2.0.4 阶段文档已全部完成并归档到 `docs/archive/2.0.4-plans/`，`docs/plans/2.0.4-pending.md` 已删除（详见 `history_full.md`）。本轮 memory/docs 清理改动尚未提交。

## 进行中

- **PR 自动打标签（`feat/2.0.5-dev`）**：新建、重开、编辑和推送时按标题前缀和文件路径匹配已有标签，跳过 Markdown 路径与纯版本同步。按标签事件保留人工添加和移除的决定，只撤销 GitHub Actions 账号添加且已不匹配的受管标签。只读 PR 元数据，不检出 PR 代码。通过 `python -X utf8 .artifacts/auto-label/test.py --history` 本地验证（写请求模拟，回放 #27、#112、#116、#91、#17、#99、#41、#8）。待合入 `main` 后用新 PR 验证实际权限及触发行为，可在 Actions 单独禁用此工作流。

- **应用页自由排序与隐藏/恢复（分支 `t3/apps-reorder-and-hide`，基于 `feat/2.0.5-dev` 的 `8cab1d72`，工作树 `.t3/worktrees/.../t3-1f6a10fc-98ee659a940cf015`，未提交、未推送、未合并，2026-12-18）**：`MoreWorkspace` 改为 `LazyVerticalGrid`（固定 `key = id`），顶栏复用「页面级动作 + 更多（三点）」组合（编辑↔完成）；编辑态卡片右上角眼睛按钮隐藏入「已隐藏」内容弹层（单项/全部恢复），三点菜单含「已隐藏」「恢复默认」（`AppleAlert` 确认）。拖拽用 `graphicsLayer` 1:1 跟手 + 轻微放大/阴影 + `animateItem` spring 让位，22% 格距中心阈值防抖、长按/右下把手/桌面鼠标触发、HapticFeedback、计入顶/底栏净空的帧循环自动滚动；拖拽只改内存草稿，松手保存一次；iOS 编辑态临时交回 Compose 滚动避免 UIKit pan 手势取消拖拽。本地设置新增 `application_order_items` 与 `hidden_application_items`（`AppPreferences.applicationOrder` / `hiddenApplications`），新版本入口追加末尾、失效 ID 忽略、损坏数据回退默认。iOS `NativeChromeBar.swift` 补了「编辑/完成/已隐藏/恢复默认」SF Symbol 映射。验证：`ApplicationLayoutTest` 12 项、`ApplicationLayoutPersistenceTest` 5 项、`MoreWorkspaceEditingRenderTest` 8 项及既有应用页/设置/缓存定向回归通过；`:shared:compileKotlinDesktop`、`:desktopApp:compileKotlin`、`:androidApp:assembleDebug`、`:shared:compileKotlinIosArm64`、`:shared:compileKotlinIosSimulatorArm64` 成功。未验证：Windows 本机无法 Xcode 编译 Swift 映射；未在 iOS/Android 实机或模拟器上手动验收拖拽手感与液态玻璃底栏交互。
- **公开数据源（公告 + 节假日）只读原型（分支 `feat/public-data-source`，提交 `1a44cb37`，工作树 `.t3/worktrees/.../feat-public-data-source-50c951b7efceb6f1`，基线 `8ae32248`，已本地提交未推送未合并，2026-12-18）**：新增 `feature/publicdata`（v1 版本化 JSON 契约、脱敏 fixture、`PublicDataSourceRepository` 失败保留上次有效内容、只读 HTTPS 取数边界、来源默认非官方与风险文案、设置页「公开信息」卡片）；复用 `HomeSyncDetailsDialog` 并在状态面板分行显示「公开数据源」与「Sites 个人同步」的最近成功时间与失败原因；`AccountSyncTasks` 在离线/待登录时也刷新公开数据源。契约与 fixture 在 `docs/public-data/`（该目录在工作树内，尚未提交）。工作树另有 19 个已跟踪文件修改、`cloudflare/public-data-worker/` 与 4 个未跟踪 Kotlin 文件。验证：定向 `desktopTest` 37/37 通过；全量 2172 项 6 失败 1 跳过均为既有 Windows 环境差异；`:desktopApp:compileKotlin`、`:windowsApp:compileKotlinWindows`、`:androidApp:assembleDebug` 成功。未验证 iOS/macOS 原生、真实网络源与模拟器/真机交互。
- **Sites 个人同步端到端加密原型（分支 `feat/encrypted-personal-sync`，提交 `c10b48a1`，工作树 `.t3/worktrees/.../feat-encrypted-personal-f349529d23ab53a2`，基线 `8ae32248`，已本地提交未推送未合并，2026-12-18）**：新增 `agent/remote/encrypted`（`PersonalSyncCrypto`、`EncryptedPersonalStore`、`EncryptedManualAssignmentSync`）与 `docs/agent/encrypted-personal-sync-prototype.md`；引入 `dev.whyoleg.cryptography` 0.6.0（core + provider-optimal），客户端持 256 位密钥、AES-256-GCM、AAD 绑定、远端读写接口隔离与内存 CAS 替身，冲突显式返回不覆盖；未接生产 Site/Worker/R2/WebDAV。验证：`EncryptedPersonalSyncTest` 7/7 及既有远程同步定向合计 32/32，桌面/Windows 编译、Android Debug APK、iOS 模拟器依赖解析通过。未验证 iOS/macOS 原生、Android 运行时/Keystore、真实站点与二维码密钥传递；未重跑全量桌面测试。
- **2.0.5 待办与未验证边界**：2.0.5 尚未发版，未打标签、未合入 `main`；版本号仍是 2.0.5-Alpha / Build 50。发版前需要按「仓库事实」清单同步四端版本号与 `AppUpdateChecker`，并核对四端产物、签名与发布说明。图书馆座位小花 V3（`b114c8f9`）合入后未重跑全量 `desktopTest`，也未在本机验证 iOS/macOS 原生目标。

## 当前痛点与风险

- **iOS/macOS 原生构建与真机交互在本机（Windows）无法验证**，相关改动只能交给 CI 或 Mac 侧确认。
- **线上 Site 版本 13（发布版本 2.0.5-Alpha，模板 2.0.4，源码 `05f6e69b`，D1 0007）**：多设备完成/取消、冲突合并与旧版提示仍需真实实例验证；canonical 插件版本为 2.0.6，未随模板同步。

## 接下来要做的事

1. 按需推进 2.0.5 剩余功能与验收，重点是图书馆座位小花 V3 的端上表现和全量回归（`:shared:desktopTest` 全量 + iOS 模拟器测试）。
2. 2.0.5 发版前统一版本号与四端产物，补发布说明 `docs/releases/v2.0.5*.md`，并复核 `docs/index.html` 的版本、下载链接与截屏。
3. 决定两个原型分支（公开数据源、加密同步）是否继续、合入或放弃；未决定前保持不动。

## 日常维护备忘

- 文档分工与读写规则见 `AGENTS.md`：未合入改动只记在本文件「进行中」；合入或发版后移入 `history_full.md` 末尾，不改写旧条目。
- `memory.md` 是动态记忆：每次任务结束增删改，已解决痛点删除，已合入事项移入日志，同一事项不能同时出现在「进行中」和「接下来」。
- 本地验证产物放 `.artifacts/`（已忽略）；新建工作树放 `.artifacts/tree/<app名称>/`。
- 本机 Android SDK 在 `C:\Users\zjg\Android\Sdk`；模拟器 `BJTU-API36-x86_64`（手机）与 `BJTU-API36-tablet-x86_64`（平板）。Gradle 命令都在 `multiplatform/` 下执行。
