# 部署提示词（复制给具备 Sites / Plugin Creator 的 ChatGPT）

请按 `SETUP.md` 部署或升级私人 Site，不要重写查询和日期换算。本模板对应 `releaseVersion=2.0.4-Alpha`、`templateVersion=2.0.4`：前者是发布版本，后者是 Site 模板指纹。先完成 Step 0，再选定来源路径。

**来源路径与发布 SHA**
- 普通用户使用正式 Release 模板包：按 `SETUP.md` 的 Release 包路径，在独立目录准备 Site 实例；不要从 GitHub 检出开发分支。
- 开发者从仓库分支升级：只以用户指定的分支和本地文件为源码，不拉取旧代码；先确认目标提交已推送到 Site 绑定的源分支。
- Sites 保存/发布版本时要求 `commit_sha` 等于该 Site 绑定分支当前远端 HEAD，部署归档也必须来自同一提交。未提交或未推送的本地改动不能直接发布；不能拿旧 SHA 配新归档。若发布需要提交或推送，先取得用户明确授权；未获授权就停止在发布前。

**Step 0：判定环境**
- 已有我的 Site/URL/`project_id`，或账号下存在名称相近（交大自由行/bjtuss）或模板相似（`d1: "DB"`、`/api/v1/health`、`template_meta`）的 Site → **原地升级**。
- 确认账号下没有匹配项且我明确要新建 → **全新安装**。

**原地升级（严格）**
- 禁止重置/清空/重建 D1；禁止覆盖或轮换已有 `project_id`、`OWNER_USER_ID`、`OWNER_PRIVATE_BOOTSTRAP`、`SITE_DEVICE_ACCESS`；禁止新建第二份 Site 或插件。
- 模板自带 `.openai/hosting.json` 不含 `project_id`。从现有 Site 读取原 `project_id`，只合入实例/部署副本；构建后核对源 manifest 与 `dist/.openai/hosting.json` 保持同一原 ID。不要把用户 ID 写回分发模板。
- `plugin/plugin.json` 是本地开发插件清单，不是线上 canonical 清单。严禁整文件覆盖线上清单；保留原插件身份、App 绑定、名称和图标，只更新原插件版本及新版 `SKILL.md`。
- 只替换 `UPGRADE.md` 列出的模板文件；保留设备、快照与手动作业。先查 `template_meta.schema_migration`，只补跑未执行的迁移；0006 升级需要执行 `0007_user_sync_state.sql`。
- 发布后核对 `GET /api/v1/health`（完整路径，缺少 `/api/v1` 前缀会返回 404）：`releaseVersion="2.0.4-Alpha"`、`templateVersion="2.0.4"`；`get_status.version.templateVersion="2.0.4"`；Dashboard 页脚同时显示发布版本和模板指纹；`/mcp` 提供 18 个工具。

**全新安装**
- 按 `SETUP.md` 分支 B：确认无匹配 Site 后创建一次 owner-private Site，写入新 `project_id`，配置实例机密并创建 canonical 插件。

**交付**
- 只给我 Site 链接、同一插件的安装/连接入口和配对说明；不要生成、领取或在聊天展示配对码/配对信息；不要让我反复登录。学校数据严格只读；只有手动作业允许新增/编辑/完成/删除，学校作业忽略与回放进度由 App 自动同步。
