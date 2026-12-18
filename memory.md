# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-18）
>
> - **当前分支** `feat/2.0.5-dev`（`9339eacc`，已推送），版本 **2.0.5-Alpha / Build 50**，未合入 `main`、未打标签。远端只剩 `main`（`3108eb9f`，正式版 2.0.4-Expressive）与 `feat/2.0.5-dev`。
> - **线上宣传页已改为 `main:/docs` 发布**（Pages：Deploy from a branch → main → /docs），线上为 2.0.4：https://jasonzhang1225.github.io/BJTUselfService-KMP-Refreshed/ 。2.0.5 页面与素材留在开发分支同一路径（`docs/index.html` + `docs/assets/`），未部署；可编辑脚本与说明在 `scripts/promo/`。旧 `gh-pages` 分支已删除，回滚 SHA `0b2959b4`。
> - **两个未合入原型分支保留原样**（均基于 `origin/main` `8ae32248`，未推送、未合并）：`feat/public-data-source`（`1a44cb37`，公开数据源公告+节假日，工作树内仍有未提交改动）、`feat/encrypted-personal-sync`（`c10b48a1`，Sites 个人同步 AES-256-GCM 原型）。
> - 本地分支与工作树已收口（仅主工作区与上述两个原型工作树）；2.0.4 阶段文档已全部完成并归档到 `docs/archive/2.0.4-plans/`，`docs/plans/2.0.4-pending.md` 已删除（详见 `history_full.md`）。本轮 memory/docs 清理改动尚未提交。

## 进行中

- **外观页预览卡莫奈壁纸取色对比度修复（分支 `fix/monet-preview-card-contrast`，基于 `feat/2.0.5-dev` 的 `8cab1d72`，工作树 `.t3/worktrees/.../t3-b251edba-3c3c280aaf673c7f`，已本地提交、未推送、未合并，2026-12-18）**：预览 Hero 卡底 `heroCard`（`primaryContainer`）在壁纸取色动态色板下是深金色，旧代码却用 `onSurfaceVariant`/`primary`/`onSurface` 写字导致暗底黑字；现改为与成绩页 Hero 卡共用主题层 `heroCardColors`（`primaryContainer`/`onPrimaryContainer`）成对 token，角标改为与成绩页筛选 pill 相同的 `contentCard`/`onSurface`，预览条目也收敛为 `previewEventPalette`（`contentCard`/`onSurface` + 按卡片底求解的语义色）；修复壁纸磁贴忽略 `pureBlack`/`paletteVariant` 的不同源问题。验证：新增 `PreviewCardContrastTest`（壁纸浅/深/纯黑 + 15 色卡 × 3 风格对比度与配对断言）与 `PreviewCardRenderTest`（三张预览卡像素级防未配对 token 回归）通过，`settings.*`/`theme.*` 既有回归通过；`:shared:compileKotlinDesktop`、`:desktopApp:compileKotlin`、`:androidApp:assembleDebug`、`:windowsApp:compileKotlinWindows` 成功。未验证：Windows 本机无法编译 iOS 目标（SKIPPED），未在 Android 真机/模拟器实际切换壁纸取色目视验收；截图对照在 `.artifacts/appearance-monet-preview/`。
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
