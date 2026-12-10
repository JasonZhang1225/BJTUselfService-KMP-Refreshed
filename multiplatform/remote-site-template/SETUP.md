# 私人 Site 和插件：一次交付流程（发布版本 2.0.4-Alpha；模板指纹 2.0.4）

本文给搭建助手执行。先做 **Step 0 环境判定**，再只走 A 或 B 一条分支。每个用户复用同一模板，但有自己的 Site、DB、canonical 插件和设备授权。搭建与升级中不要求用户提前登录 Site、取身份 ID、取配对码或给助手本机存储权限。

> 版本字段各有用途：`releaseVersion="2.0.4-Alpha"` 是发布版本，`templateVersion="2.0.4"` 是模板指纹；本版本两者已收口对齐。当前 MCP 提供 18 个工具。

## 发布来源与 Sites SHA

Sites 保存或发布版本时，`commit_sha` 必须等于该 Site 绑定源分支当前远端 HEAD；部署归档必须来自同一提交。旧 SHA 配新归档可能复用旧 Site 版本，不能证明新文件已上线。未提交或未推送的本地改动不能直接发布。

- **普通用户从正式 Release 模板包部署**：下载对应 Release 包，在仓库外的独立目录解包；不需要检出维护仓库或开发分支。原地升级仍须先把现有 Site 的原 `project_id` 合入实例 manifest。使用 Site 官方 source helper，或确认授权后运行 `scripts/sync-site.mjs`；以发布流程返回并核实的目标分支 SHA 为准。
- **开发者从仓库分支升级**：从用户指定的本地分支准备源码，不拉取远端旧代码。目标提交必须先推送到 Site 绑定的源分支，再使用该分支实际 HEAD 构建归档。工作区有未提交改动时先停止发布；若 Site 绑定分支受保护，遵循仓库 PR/审批规则。
- `scripts/sync-site.mjs` 会在独立 Site checkout 中运行测试、构建、创建提交并推送；它不是只读打包工具。只有用户明确授权提交/推送后才能运行，绝不在维护仓库内运行该脚本。
- 未获授权、目标源分支不明、Sites 返回 `stale_commit_sha` 或 SHA 与预期不一致时，停止在发布前并报告原因；不要拿旧 SHA 重试新归档。

## Step 0：先判定全新安装还是原地升级

执行任何建站操作前，必须先列出当前账号下的 Sites，并检查用户提供的链接/`project_id`、现有源码和 D1。满足以下任意一条即判定为**已有 Site**，走分支 A；只有确认账号下没有匹配项且用户本轮明确要新建时，才走分支 B。

- 用户明确指定了已有 Site / URL / `project_id`；
- 账号下存在**名字相同或相近**的私人 Site（名称或标题含“交大自由行”/`BJTUselfService`/`bjtuss`/“私人查询”等）；
- 账号下存在**模板结构相似**的私人 Site（`.openai/hosting.json` 含 `d1: "DB"` 与 `capabilities: ["mcp"]`，文件布局含 `src/`/`migrations/`/`drizzle/`，D1 含 `template_meta`/`devices`/`snapshots`/`tasks` 等核心表，或提供 `/api/v1/health`）。

**兼容已发布客户端旧提示词的冲突说明**：旧提示词里可能写“没有提供旧 Site 时新建一份”。只要按本节检查出已有名称或模板相似的 Site，一律优先在原 Site 上增量更新，**不得据此新建第二份 Site 或第二份插件**。多份候选难以区分时优先最近活跃或已有绑定数据的那份；仍无法判断时问用户，不新建第三份。

## 分支 A：已有 Site 原地升级

严格禁止：重置/清空/重建 D1，覆盖或轮换已有密钥、Token、`project_id`、`OWNER_USER_ID`、`OWNER_PRIVATE_BOOTSTRAP`、`SITE_DEVICE_ACCESS`，新建第二份 Site 或插件。原有设备令牌、快照和手动作业必须保留。

### 已有 Site 的增量更新

1. **读取并保留原 Site 身份**：从 `Sites.get_site` 或现有 Site 源码读取原 `project_id`。模板自带 `.openai/hosting.json` 不含 `project_id`，避免把模板维护者或其他用户的身份分发出去。只在仓库外的实例/部署副本中合入刚读到的原值；不得猜测、替换或把它写回共享模板。`d1: "DB"` 与 `capabilities: ["mcp"]` 保持原样。
2. **只替换模板运行文件**：使用本版本更新 `src/`、`fixtures/`、`migrations/`、`drizzle/`、`scripts/`、`test/`、`package.json`、`README.md`、`SETUP.md`、`UPGRADE.md`、`PROMPT.md`、`agent-query-contract.md`、`.gitignore`、`.env.example` 和新版 `plugin/skills/bjtuss-remote/SKILL.md`。不得用本地 `plugin/plugin.json` 覆盖线上清单：它仅是开发插件清单。正式 canonical 插件要保留原 `plugin_id`、App 绑定、名称、描述和图标，只更新原清单的插件版本与新版 Skill。
3. **只补跑未执行的 D1 迁移**：先查 `SELECT value FROM template_meta WHERE key = 'schema_migration'`。只按序号执行**尚未落库**的文件；已执行的文件绝不能重跑（`0002/0004/0006` 的 `ALTER TABLE` 不幂等）。`0001_init.sql` 基础表、`0002_multi_device.sql` 多设备、`0003_attachments.sql` 附件、`0004_device_polling.sql` 轮询、`0005_manual_assignments.sql` 手动作业、`0006_manual_assignment_completion.sql` 完成状态、`0007_user_sync_state.sql` 轻量用户态（作业忽略与回放续播）。最新版本应保持 `schema_migration` 为 `0007`、`user_sync_schema` 为 `1`、`manual_assignment_schema` 为 `2`。0007 只新增表和索引，已有设备、快照、任务与手动作业保留。
4. **构建同一提交的部署包**：运行 `npm test`、`npm run build`。核对实例 `.openai/hosting.json` 与 `dist/.openai/hosting.json` 中的 `project_id` 均为原值。核实 Site 绑定源分支及其最新远端 HEAD；仅当目标提交已推送且归档由同一提交生成时才进入发布。未提交改动不能直接发布；需要提交或推送时先取得用户明确授权。
5. **发布并核对版本**：使用原 Site 的 `project_id` 部署。`GET /api/v1/health`（完整路径，缺少 `/api/v1` 前缀会返回 404）必须返回 `releaseVersion: "2.0.4-Alpha"`、`templateVersion: "2.0.4"`；MCP `get_status.version.templateVersion` 必须是 `2.0.4`，并返回手动作业计数。Dashboard 页脚显示 `版本 2.0.4-Alpha · 模板 2.0.4`；`/mcp` 提供 18 个工具。版本字段未匹配时不报告升级完成。
6. **更新原 canonical 插件**：使用原 `plugin_id`，保留正式清单与 App 绑定，只把插件版本更新为 `2.0.4-Alpha` 并同步 Skill。不新建第二个插件，不要求已配对设备重新配对。

## 分支 B：空白环境全新安装

1. 普通用户从正式 Release 模板包解到仓库外的独立目录；开发者也应使用独立 Site checkout，不能把维护仓库直接变成 Site checkout。Node >= 22.5，无第三方依赖。
2. 检查 `.openai/hosting.json`：模板不含 `project_id`；保留 `d1: "DB"`、`capabilities: ["mcp"]`、无 static。确认是全新站点后才 `create_site` 一次，并立即把返回的 `project_id` 写入实例 manifest；维护模板不写用户 ID。
3. 用 Sites 环境变量工具设置两个机密：`OWNER_PRIVATE_BOOTSTRAP=true`（首次可信身份固定）和 `SITE_DEVICE_ACCESS`（本站 `get_site` 返回的 `siwc_bypass_bearer_token`，只交给同一 Site，不写入源码、聊天或本地明文）。新实例不添加 `OWNER_TOKEN`。
4. 运行 `npm test`、`npm run build`，用 `node scripts/package-site.mjs <源码目录外的绝对路径.tar.gz>` 打包。归档根必须有 `.openai/hosting.json` 和 `dist/server/index.js`。保存/发布仍要求归档提交 SHA 等于 Site 绑定分支当前 HEAD。
5. 发布后读取同一 Site 的 canonical 插件 `plugin_id`，只创建/更新该插件的正式清单版本与 `plugin/skills/bjtuss-remote/SKILL.md`；核对 `/mcp` 的 18 个工具。不新建第二个插件，不上传本地 stdio 桥作为云插件。
6. 验证 `GET /api/v1/health`（完整路径，缺少 `/api/v1` 前缀会返回 404）返回 `releaseVersion: "2.0.4-Alpha"`、`templateVersion: "2.0.4"`；没有设备/快照是正常待配对状态。

## 共同步骤：构建、发布与最终交付

- 构建产物为 `dist/server/index.js` 和 `dist/.openai/hosting.json`，保留相对导入模块与 `dist/.openai/drizzle/` 迁移；源 manifest 与构建产物的 `project_id` 必须相同。
- 优先使用当前 Sites source helper；不可用时使用 `node scripts/sync-site.mjs <源码目录外的绝对部署归档路径.tar.gz>`。该脚本会在独立 Site checkout 中运行测试与构建、提交所有准备好的文件并推送到凭据指定的分支。先核对远端仓库与分支，并取得用户对提交/推送的明确授权，再从 stdin 提供 Sites 凭据；不要把凭据替换成聊天文字、文件或命令参数。
- 站点保持 owner-private；环境变量变更后必须重新部署才生效。发布响应不明确时先核实原操作，不重复创建或发布。提交 SHA 不匹配时检查真实远端 HEAD，不要用旧 SHA 发布新归档。
- 最终只交付一次：Site URL、同一个私人插件的安装/连接入口，以及操作说明：打开 Site 登录 → 点击“生成配对信息” → 在新版交大自由行 App 的“Agent 和 ChatGPT 插件”中只粘贴完整配对长码 → 选择上云范围并确认。不要替用户生成、领取或在聊天展示配对码/配对信息；已升级的旧设备无需重配。
- 若有真实平台阻塞，报告具体失败步骤和原因，不要让用户用重复登录试错。

## 错误恢复

- 401/403：保留步骤，用户在最终 Site 页面登录/连接；不能轮换、重建或重装来试错。
- `owner_auth_not_configured` / `device_access_not_configured`：部署助手修正机密配置；页面停止自动重试，不要求用户重复登录。
- `stale_commit_sha`：确认绑定的源分支及实际远端 HEAD；仅在已获授权并成功推送后，用新 HEAD 和同提交归档重试。
- health 网络或认证失败：报告错误；只在 `templateVersion` 与预期不符时判定模板未升级成功。
- 配对过期：用户在 Site 自行重新生成，不必回到搭建对话。
- 部署成功、插件发布/连接、设备配对、首次上传分别报告，不能互相替代验证。
