# BJTUselfService 实时工作记忆

> ## 顶部摘要（2026-12-21）
>
> - **2.0.5 本轮更新**：圣诞首页、公开数据与小花设置、图书馆跨日修复。四端打包走分支 KMP package，不发布 Release。
> - **当前分支** `feat/2.0.5-dev`（Windows 安装迁移及 EXE 单包发布已纳入 2.0.5 开发线，未发布），版本 **2.0.5-Alpha / Build 50**（开发基线已推送 `origin/feat/2.0.5-dev`，未合入 `main`、未打标签）。已合入 `feat/encrypted-personal-sync`（`dd688d3d`）并修复局域网 Mac 验证暴露的 3 处问题（`2dd375ff`）；本地 `feat/encrypted-personal-sync` 已删除（远端 `origin/feat/encrypted-personal-sync` 仍为 `61cdb931`，待按需清理）。
> - **验证与四端打包**：基于 `2dd375ff` 已在本机 Windows 与局域网 Mac（Xcode 27.1 / macOS 27.3）完成跨平台验证与四端打包，产物存放在 `.artifacts/packages-2.0.5/` 并已各复制一份至 Windows 与 macOS 的 `Downloads` 目录（Android arm64 Release APK、Windows MSI、macOS SDK 27 DMG、iOS Release 侧载 IPA）。
> - **线上私人 Site 已原地升级至版本 14**：`https://bjtu-agent-remote-baizhou-2026.zjgworkpsn.chatgpt.site`（`appgprj_6ad9b56e35188191a19f3988ced54e6d`，源码 `2aea5dbc`，deployment `appgdep_6b269cedfe688191a13fa6189bd2618b`，D1 `0008`）。
> - **公有后端自定义域名已上线双活**：Cloudflare `flower-quotes-worker` 已同时启用 `https://flower.myaiworkplatformzjg.xyz` 与 `https://flower-quotes-worker.zjgworkpsn.workers.dev`，客户端统一通过 `PublicBackendEndpoints.kt` 的 `PUBLIC_BACKEND_ORIGINS` 按序降级。
> - **线上宣传页**通过 `main:/docs` 发布（当前线上为 2.0.4：https://jasonzhang1225.github.io/BJTUselfService-KMP-Refreshed/ ）；2.0.5 页面与素材留在开发分支同一路径（`docs/index.html` + `docs/assets/`）。

## 进行中

- **12 月 21 日 · Windows 安装迁移与仅发布 EXE（2.0.5 开发线，未合入 main）**：2.0.4 卸载会清数据，旧迁移可能跳过重建的空数据库。新版 Setup 关闭已注册进程，备份、卸载、恢复校验后再安装，冲突保留备份；可写的自定义目录原址切换用户范围。普通卸载保留数据。仓库目录低完整性，交付使用 Downloads 中的正常用户副本。内部 MSI 保留误安装拦截，不再单独上传。
  - GitHub/Gitee 完整安装包只发 `*-Setup.exe`，保留可选签名热更新。新版在两源选择 EXE 并按当前用户执行；旧版 GitHub 无 MSI 时选「前往发布页」，旧版 Gitee 四端检查要求 MSI，按用户决定不再兼容。发布说明首行提示首次迁移，预检拒绝重复上传 MSI。
  - 验证：`:shared:desktopTest` 更新相关 45 项、`:windowsApp:windowsTest --tests "*.windows.update.*"` 69 项、`python -B -m unittest discover -s scripts/tests` 69 项通过；`:androidApp:assembleDebug` 通过。JBR jpackage 与 WiX 校验完成（ICE60/61/69 警告），`:windowsApp:packageWindowsSetup -x :windowsApp:packageMsi` 使用本地已验证 MSI 合成 EXE，87,072,768 字节，内嵌哈希相符。Downloads 版 --verify-installer 和 --verify-stage 均 0。四端附件预检通过。未执行真实旧版升级、真实服务器发版或镜像，Apple 目标待 Mac/CI。

- **12 月 20 日 · 2.0.5 体验修正**：圣诞公告改为松绿与金色，增加圣诞树、礼物与首页灯串。公开数据摘要仅显示非空公告、校历日期和活动主题，小花设置移至数据源下方。HTTP 503 与断网区分，继续保留缓存。图书馆按北京时间跨日重置今天、明天与选座缓存，丢弃过期请求结果。
  - Windows 本地验证：`:shared:desktopTest` 全量 2433 项，7 失败、1 跳过，涉及桌面代理安装、Mac 卸载、符号链接和 AppRuntimeTest 超时。定向复跑 LibrarySeat、PublicData、SettingsGroupLayout 与超时项共 172 项通过，`:windowsApp:compileKotlinWindows :androidApp:assembleDebug` 通过。已查看桌面浅深色首页截图，未在 iOS 实机跨夜验收。

- **2.0.5 主线收尾、私人 Site 密码同步与跨平台验证（`feat/2.0.5-dev`）**：
  - 已合入内容：应用页自由排序与隐藏/恢复、公有后端 V3 公开数据入口与双域名降级、Windows 增量热更/一次 UAC 迁移/正式 Ed25519 公钥/UTF-8 `@argfile` 修复、PR 自动打标签工作流 `.github/workflows/auto-label.yml`、图书馆座位页回顶/弹窗/iOS 滚动与模糊修复、Android 路由唯一真源修复，以及**私人 Site 四个子账号端到端密码同步**（默认关闭，仅物理在线/物理实验/演示实验/CITEL 已保存登录凭据，含 0008 迁移与恢复码+2 分钟一次性扫码双通道恢复；手动作业密文实验仍独立于 App 启动路径，说明见 [docs/agent/encrypted-personal-sync-prototype.md](docs/agent/encrypted-personal-sync-prototype.md)）。
  - 局域网 Mac 验证并顺手修复（`2dd375ff`）：
    1. `IosNativeSheetPresenter.kt` 的 `SheetDelegate` 由 `private` 放宽为 `internal`，修复 `compileKotlinIosSimulatorArm64` / `compileKotlinIosArm64` 可见性错误；
    2. `LibrarySeatScreen.kt` 预约成功回顶改用 `requestScrollToItem(0, 0)`，消除 macOS 下与滚轮动画抢占 `MutatorMutex` 导致 `LibrarySeatWorkspaceRegressionTest` 失败的问题；
    3. `AccountCleanupPlaybackTest.kt` 与 `AppRuntimeTest.kt` 补充 `private_vault_v1` 远程密钥槽清理断言。
  - 验证证据：
    - Mac：`plutil -lint`、`IPHONEOS_DEPLOYMENT_TARGET=18.0`、`CourseScheduleWidget` 编译、`PlaybackDownloadCoordinator`/`CourseLiveActivityCoordinator` Swift typecheck、`CourseWidgetClockTests` 15/15、`:shared:iosSimulatorArm64Test` **1331/1331 通过**（0 失败 0 跳过）、`:desktopApp:compileKotlin`、`LibrarySeatWorkspaceRegressionTest` / `AccountCleanupPlaybackTest` / `AppRuntimeTest` / 密码同步与安全定向测试全绿；`linkReleaseFrameworkIosArm64`（`-Xmx6g`）+ `xcodebuild Release generic/platform=iOS` + `sign-ios-sideload-app.sh` + `codesign --verify --deep --strict` + `unzip -tq` 通过；macOS SDK 27 启动器重编 + `:desktopApp:packageDmg` + `vtool`（`sdk 27.0`/`minos 12.0`）与 native 校验通过。
    - Windows：Python 打包/热更脚本单测、`remote-site-template` 144/144 + `npm run build`、全量 `:windowsApp:windowsTest`、共享定向测试全绿；`:androidApp:assembleRelease`（上传密钥签名、R8 mapping、无旧模型、`apksigner verify` 通过）；`:windowsApp:packageMsi`（`msiexec /a` 校验 `windows-bootstrap.jar`、`base-manifest.txt`、`WindowsBootstrapMain`、94 个 JAR 与 `BJTUPlaybackCompositor.exe` 通过）。
    - 私人 Site v14：独立目录 144/144 + 构建后原地升级成功，D1 `schema_migration=0008`、`manual_assignment_schema=2`、`user_sync_schema=1`，`private_vault` / `vault_transfer` 建表，保留 8 设备 / 8 快照 / 12 手动作业；`GET /api/v1/health` HTTP 200（`2.0.5-Alpha` / `2.0.4`），原 canonical 插件 `plugin_asdk_app_sites_966721eea194819196243f9e6759b1a1`（`2.0.6`）`get_status` 通过且 `SKILL.md` 一致。
  - 未验证边界：真机安装与交互（iOS 26/27 预约回顶/弹窗/模糊、Android/iOS 真机相机扫码与私人 Site v14 实测密码同步、华为/荣耀实机）；无头 SSH 下 Mac `login.keychain-db` 锁定导致 7 项 macOS Keychain 集成测试未在解锁态运行（待推送后由 GitHub Actions macOS CI 覆盖）；真机 Keychain/Keystore 跨重启与卸载清理、丢钥恢复后防回滚锚点与独立安全审计。

## 当前痛点与风险

- **私人 Site 模板 MCP 工具计数文档不一致**：`remote-site-template/src/mcp.js` 的 `MCP_TOOLS` 含 19 个工具（多出 `get_library`），但 `PROMPT.md`/`SETUP.md`/`README.md` 与已连接插件仍为 18 个，直连 `/mcp` 返回 401（需用户 OAuth），未在本次顺手改写。
- **自定义域名有效期**：`flower.myaiworkplatformzjg.xyz` 只有一年且不打算续期；客户端已在 `PublicBackendEndpoints.kt` 保留 `workers.dev` 长期兜底并预留插入新域名的位置。
- **Windows 主工作区继承 ACL**：`C:\Users\zjg\BJTUselfService-KMP-Refreshed` 含 `Everyone:(CI)(DENY)(DC)`，导致本机 `jpackage` 判定目标目录不可写，需在干净 ACL 工作树配合短路径 `TEMP` 打包 MSI。

## 接下来要做的事

1. 按需清理远端 `origin/feat/encrypted-personal-sync`（`61cdb931`），并在开 PR / 手动触发 GitHub Actions `kmp-security-check` 时补齐解锁态 macOS Keychain 测试。
2. 使用 `.artifacts/packages-2.0.5/` 四端包在真机抽查密码同步（含恢复码与扫码连接线上 Site v14）、图书馆预约回顶与 Android 华为/荣耀端表现。
3. 核对并统一 `remote-site-template` 的 MCP 工具计数（18 vs 19）与插件工具清单；准备正式发布 2.0.5 时再同步四端版本号、`AppUpdateChecker`、发布说明 `docs/releases/v2.0.5*.md` 并合入 `main`。

## 日常维护备忘

- 文档分工与读写规则见 `AGENTS.md`：未合入改动只记在本文件「进行中」；合入或发版后移入 `history_full.md` 末尾，不改写旧条目。
- `memory.md` 是动态记忆：每次任务结束增删改，已解决痛点删除，已合入事项移入日志，同一事项不能同时出现在「进行中」和「接下来」。
- 本地验证产物放 `.artifacts/`（已忽略）；新建工作树放 `.artifacts/tree/<app名称>/`。
- 本机 Android SDK 在 `C:\Users\zjg\Android\Sdk`；模拟器 `BJTU-API36-x86_64`（手机）与 `BJTU-API36-tablet-x86_64`（平板）。Gradle 命令都在 `multiplatform/` 下执行。
