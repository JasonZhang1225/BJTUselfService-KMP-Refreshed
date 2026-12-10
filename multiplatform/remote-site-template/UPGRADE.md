# 升级文件清单（发布版本 2.0.4-Alpha；模板指纹 2.0.4）

本版本同时更新 Site 模板与 App 端轻量同步：新增 `0007_user_sync_state.sql`（学校作业忽略/完成覆盖、回放续播）和 `/api/v1/{device,owner}/user-state`；快照 schema 2、数据集 schema 3、手动作业 schema 2 与学校数据格式都不变。`releaseVersion` 表示软件发布版本，`templateVersion` 表示模板指纹；本版本统一为 `2.0.4-Alpha` / `2.0.4`。

## Step 0：先判定

- 已有 Site/URL/`project_id`，或账号下存在**名字相同或相近**或**模板结构相似**的 Site → **原地升级**（分支 A）。
- 确认账号下没有任何匹配 Site，且用户本轮明确要新建 → **全新安装**（分支 B，见 `SETUP.md`）。

## 发布来源与 Sites SHA

Sites 保存/发布版本时会校验：`commit_sha` 必须等于该 Site 绑定源分支当前远端 HEAD；随请求提供的部署归档必须由同一提交生成。重复使用旧 SHA 搭配新归档可能复用旧 Site 版本，不能证明本地改动已发布。含未提交或未推送改动的工作树不能直接作为可发布 SHA。

- **普通用户使用正式 Release 模板包**：下载指定版本的模板包，在仓库外的独立目录解包并准备 Site 实例，再使用 `SETUP.md` 所列的 Sites 发布流程。若发布流程要写入 Site 绑定源分支，先确认具体目标分支及归档提交 SHA；`scripts/sync-site.mjs` 会创建提交并推送，只有用户明确授权后才能运行。
- **开发者从仓库分支升级**：选定用户指定的分支，使用该分支实际提交的源码。目标提交必须先到达 Site 绑定分支的当前 HEAD，归档须由该提交构建。本地未提交改动需要先按仓库分支流程提交、推送并满足保护规则；不得从远端拉取旧代码覆盖本地工作树，也不得把维护仓库当作 `sync-site.mjs` 的 Site checkout。
- 未获提交/推送授权、目标分支不明、或 Sites 报 `stale_commit_sha` 时，停在发布前并说明阻塞；不要以旧 SHA 重试新归档。

## 分支 A：已有 Site 原地升级

严格禁止：重置/清空/重建 D1，覆盖或轮换已有密钥、Token、`project_id`、`OWNER_USER_ID`、`OWNER_PRIVATE_BOOTSTRAP`、`SITE_DEVICE_ACCESS`，新建第二份 Site 或插件。原有设备令牌、快照和手动作业必须保留。

### 原地升级文件清单

| 范围 | 文件 |
| --- | --- |
| 服务端 | `src/`（本版本改动：`core.js`、`dashboard.js`、`dashboard-view.js`、`dashboard-page.js`、`index.js`、`mcp.js`、`protocol.js`） |
| 插件内容 | `plugin/skills/bjtuss-remote/SKILL.md`；canonical 插件只更新版本与该 Skill |
| 测试与契约 | `test/`、`fixtures/`、`agent-query-contract.md` |
| 构建与迁移 | `scripts/`、`migrations/`、`drizzle/`（新增 `0007_user_sync_state.sql`） |
| 文档与元数据 | `package.json`、`README.md`、`SETUP.md`、`UPGRADE.md`、`PROMPT.md`、`.gitignore`、`.env.example` |

`plugin/plugin.json` 是本模板的本地开发插件清单，名称为开发插件；它不是 Sites 为正式 Site 生成的 canonical 清单。**严禁把它整文件覆盖到线上插件**。更新时通过 Plugin Creator 选择原 `plugin_id`，保留原清单中的插件身份、App 绑定、名称、描述和图标，只把插件版本设为 `2.0.4-Alpha`，并替换为本地新版 `plugin/skills/bjtuss-remote/SKILL.md`。不能新建第二个插件。

### 保留原 Site 身份

模板自带 `.openai/hosting.json` **不含 `project_id`**，用于防止分发模板泄漏作者或其他用户的 Site 身份。原地升级时：

1. 从现有 Site 元数据或现有 Site 源码读取原 `project_id`；同时确认它对应当前待升级的 Site。
2. 在仓库外的实例/部署副本中，把这个**原值**合入 `.openai/hosting.json`；不得新建或猜测 ID，不得把值写回共享模板。
3. 构建后确认 `.openai/hosting.json` 与 `dist/.openai/hosting.json` 的 `project_id` 相同，且 `d1="DB"`、`capabilities=["mcp"]` 保持原样。
4. 保留原环境变量/机密、canonical 插件绑定和整份 D1 数据。打包清单不得包含这些机密。

### 数据库

- 先查 `SELECT value FROM template_meta WHERE key = 'schema_migration'`：
  - 已是 `0007`：核对 `user_assignment_overrides`、`playback_progress` 及其更新时间索引；缺失时用修正版 `0007_user_sync_state.sql` 补齐。
  - 是 `0006`：只执行 `0007_user_sync_state.sql`。
  - 低于 `0006`：只按顺序补跑尚未执行的文件；已执行的 `ALTER TABLE` 绝不能重跑。
- 预期 `manual_assignment_schema = '2'`、`user_sync_schema = '1'`、`schema_migration = '0007'`。0007 只新增表和索引，不重置、不清空 D1。

### 配对与续播授权

已配对设备可继续使用原令牌。首次从新版 App 配对会固定此 Site 的学校账号摘要，之后只接受相同账号的配对。回放续播需要在 App 单独勾选授权，原设备范围不会自动添加回放。

### 构建与验收

1. 在实例副本运行 `npm test`、`npm run build`，确认测试和构建通过。
2. 核对 Sites 绑定源分支及其当前 HEAD；按上文准备同一提交的部署归档。提交/推送由用户授权的流程完成，未授权则不发布。
3. 部署回原 Site 后核对：
   - `GET /api/v1/health`（完整路径，缺少 `/api/v1` 前缀会返回 404）：`releaseVersion="2.0.4-Alpha"`，`templateVersion="2.0.4"`。
   - `get_status`：`version.templateVersion="2.0.4"`，手动作业计数与 `ignored` 正常。
   - Dashboard 页脚：`版本 2.0.4-Alpha · 模板 2.0.4`；`/mcp` 提供 18 个工具。
   - `GET/PUT /api/v1/owner/user-state` 可用，`schema_migration=0007`；D1 设备、同步快照与手动作业保留。
4. 只更新同一个 canonical 插件，保留原 `plugin_id`，插件版本为 `2.0.4-Alpha`。不要求已配对设备重新配对。

## 分支 B：空白环境全新安装

1. 普通用户使用正式 Release 模板包时，在仓库外的独立目录解包，不带 `.git`；开发者包也不得把维护仓库直接变成 Site checkout。Node >= 22.5，无第三方依赖。
2. 检查 `.openai/hosting.json`：模板不含 `project_id`，保留 `d1: "DB"`、`capabilities: ["mcp"]`、无 static。确认是全新站点后才 `create_site` 一次，并把返回的新 `project_id` 写入该实例 manifest；维护模板不写用户 ID。
3. 用 Sites 环境变量工具设置两个机密：`OWNER_PRIVATE_BOOTSTRAP=true`（首次可信身份固定）和 `SITE_DEVICE_ACCESS`（本站 `get_site` 返回的 `siwc_bypass_bearer_token`，只交给同一 Site，不写入源码、聊天或本地明文）。新实例不添加 `OWNER_TOKEN`。
4. 运行 `npm test`、`npm run build`，用 `node scripts/package-site.mjs <源码目录外的绝对路径.tar.gz>` 打包。发布时遵守 Site 绑定分支的 HEAD/SHA 约束；`scripts/sync-site.mjs` 会提交并推送，只有用户明确授权后才能运行。归档根必须有 `.openai/hosting.json` 和 `dist/server/index.js`。
5. 发布后读取该 Site 的 canonical 插件 `plugin_id`，更新对应插件版本与 `plugin/skills/bjtuss-remote/SKILL.md`；核对 `/mcp` 的 18 个工具。不上传本地 stdio 桥作为云插件。
6. 验证 `GET /api/v1/health`（完整路径，缺少 `/api/v1` 前缀会返回 404）返回 `releaseVersion="2.0.4-Alpha"`、`templateVersion="2.0.4"`；没有设备/快照是正常待配对状态。

## 共同步骤：构建、发布与最终交付

- 构建产物为 `dist/server/index.js` 和 `dist/.openai/hosting.json`，保留相对导入模块与 `dist/.openai/drizzle/` 迁移；源 manifest 与构建产物的 `project_id` 必须相同。
- 优先使用当前 Sites source helper；不可用时使用模板自带脚本：`node scripts/sync-site.mjs <源码目录外的绝对部署归档路径.tar.gz>`。该脚本会在独立 Site checkout 中运行测试、构建、创建本地提交并推送到凭据指定的分支；它不是只读打包工具。先核对远端仓库和分支，并取得用户对提交/推送的明确授权，再从 stdin 提供 Sites 凭据。维护仓库内不要运行该脚本。
- Site 返回的 `commit_sha` 必须等于目标绑定分支的当前远端 HEAD，归档也必须对应这个提交。响应中的 SHA 与预期不符或返回 `stale_commit_sha` 时停止，先核实是否已推送；不要复用旧 SHA 搭配新归档。
- 站点保持 owner-private；环境变量变更后必须重新部署才生效。发布响应不明确时先核实原操作，不重复创建或发布。
- 最终只交付一次：Site URL、同一个私人插件的安装/连接入口，以及操作说明：打开 Site 登录 → 点击“生成配对信息” → 在新版交大自由行 App 的“Agent 和 ChatGPT 插件”中只粘贴完整配对长码 → 选择上云范围并确认。不要替用户生成、领取或在聊天展示配对码/配对信息；已升级的旧设备无需重配。
- 若有真实平台阻塞，报告具体失败步骤和原因，不要让用户用重复登录试错。

## 错误恢复

- 401/403：保留步骤，用户在最终 Site 页面登录/连接；不能轮换、重建或重装来试错。
- `owner_auth_not_configured` / `device_access_not_configured`：部署助手修正机密配置；页面停止自动重试，不要求用户重复登录。
- `stale_commit_sha`：确认 Site 绑定的远端分支及 HEAD；仅在已授权并完成推送后，用实际新 HEAD 和同提交归档重试。
- health 网络或认证失败：报告错误；只有读到真实旧模板指纹时才判定 Site 需要升级。
- 配对过期：用户在 Site 自行重新生成，不必回到搭建对话。
- 部署成功、插件发布/连接、设备配对、首次上传分别报告，不能互相替代验证。
