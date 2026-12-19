# 交大自由行私人 Site 安装与升级

发布版本 2.0.5-Alpha，模板版本 `2.0.4`。只在用户自己的私人 Site 操作。学校数据只读，不索取学校账号、密码、配对码或访问令牌。

## 1. 先找站点，只选一条路径

先列出当前账号的 Sites。用用户提供的链接或 `project_id` 定位，核对所有者、私人可见性和交大自由行特征，例如源码中的 `bjtuss-remote-site-template`、特有的迁移文件。名称相近、存在 D1 或健康接口只能帮助查找，不能证明是目标。

| 检查结果 | 下一步 |
| --- | --- |
| 唯一确认的原站 | 走 A。即使旧提示词说“未提供链接就新建”，也复用原站。 |
| 已查全、没有匹配站点且用户明确要新装 | 走 B。 |
| 用户要升级但找不到原站、多个候选、无法列站、权限不足或身份不明 | 停止，不写入。说明缺什么，必要时请用户提供原站链接。不得按最近活跃时间猜选。 |

## 2. 准备源码

使用用户指定的同版模板，或从 [v2.0.5-Alpha 标签](https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/tree/v2.0.5-Alpha/multiplatform/remote-site-template) 取该目录，包含隐藏文件。无需寻找单独的 Release 附件。核对 `src/protocol.js` 的两个版本和 `package.json` 的发布版本。不符或不可读就停，不拿其他分支替代。

在独立的 Site 工作目录操作，使用 Node ≥22.5，无需安装依赖。模板自带 `.openai/hosting.json` 不含 `project_id`。只把实例 ID 写入站点副本，保留 `d1: "DB"` 和 `capabilities: ["mcp"]`。不要把机密、账号数据、Git 元数据或其他实例的身份带进模板或部署包。

### A. 原地升级

用 Sites 的 get_site 及源码助手打开原站，先执行 [UPGRADE.md](UPGRADE.md) 的版本检查、文件更新和迁移核对。保留原 `project_id`、D1、机密、设备和插件。记录待执行的 `schema_migration`，不要在发布前另跑一遍托管迁移。完成后直接到第 3 节，跳过 B。

### B. 全新安装

1. 仅创建一次 owner-private Site。确认返回的可见性和 `project_id`，写入实例副本。创建结果不明时先查原操作，不重复创建。
2. 仅通过 Sites 机密配置设置 `OWNER_PRIVATE_BOOTSTRAP=true` 和 `SITE_DEVICE_ACCESS`。后者只使用本站 get_site 返回的 `siwc_bypass_bearer_token`，不得打印、落盘或发到聊天。拿不到就停止，不能用其他站点的值替代。不设置 `OWNER_TOKEN`。
3. 空库由随包的 Drizzle 迁移按序初始化到 0008。其中包括 `0006_manual_assignment_completion.sql` 、`0007_user_sync_state.sql` 和 `0008_private_vault.sql`。不要再手动执行另一套 SQL。用户首次可信登录时绑定身份。

## 3. 构建、发布和验证

1. 在实例目录运行 `npm test` 和 `npm run build`。失败就停。核对源清单与 `dist/.openai/hosting.json` 的 `project_id` 都等于目标 ID，并检查 `dist/server/index.js` 和 `dist/.openai/drizzle/`。
2. 用 Sites 源码助手打包，按 owner-private 流程发布到已确认的同一站点。源码助手和备用脚本 `scripts/sync-site.mjs` 都可能提交并推送，先确认已获对应授权，只在该 Site 的源码仓库执行。不要向交大自由行维护仓库推送。保存时 `commit_sha` 必须是 Site 绑定源分支当前远端 HEAD，归档来自同一提交。不要填模板标签的 SHA。遇到 `stale_commit_sha` 或响应不明，先核实已有版本，禁止盲目重试。
3. 核对 D1 的 `schema_migration=0008`、`manual_assignment_schema=2`、`user_sync_schema=1`。原站需验证设备、快照和手动作业保留。新站没有设备是正常的。
4. 按下表分别验证。401 或 403 表示本次请求未获授权，不代表版本过旧。不要重建、轮换机密、降低可见性或反复要求用户登录。

| 验证项 | 通过条件 |
| --- | --- |
| 站点版本 | 用本站已有授权读取 `GET /api/v1/health`，确认 `releaseVersion="2.0.5-Alpha"`、`templateVersion="2.0.4"`。若使用本站服务令牌，只在内存里通过 `OAI-Sites-Authorization` 发送 Bearer 凭据，仅发往核实过的本站 HTTPS 地址，不跟随重定向。不能安全传递时跳过并说明。 |
| 插件能否调用 | 优先从已连接的原插件调用 `get_status`，核对 `version.templateVersion="2.0.4"`。不要用站点服务令牌代替插件的用户授权。首次安装尚未连接时，标记为待连接。 |
| 工具是否齐全 | 有 MCP 用户授权时用 `/mcp` 的 `tools/list` 核对 18 个工具。若直连返回 401，可将已连接插件暴露的工具名逐个与 `src/mcp.js` 的 `MCP_TOOLS` 对照。说明验证途径，不能把源码计数当成线上调用成功。 |

## 4. 更新插件并交付

只使用该 Site 绑定的正式私人插件。读取原 `plugin_id` 和当前版本，保留 App 绑定、名称、图标和其他配置。找不到绑定或没有编辑权限就报告阻塞，不另建插件。不要上传本地 stdio 桥或用 `plugin/plugin.json` 覆盖线上清单。

对比 `plugin/skills/bjtuss-remote/SKILL.md`，内容一致就跳过。需要更新时用 Plugin Creator 修改原插件的 Skill，按原版本规则递增插件版本。插件版本独立于发布版本和模板版本，不降级。确认回读的插件身份和 Skill 正确。

分别报告站点、插件和未验证项。给出站点链接和插件安装或连接入口。已配对设备无需重配。新设备由用户登录站点，点“生成配对信息”，在 App 的“Agent 和 ChatGPT 插件”粘贴完整长码并确认同步范围。不要代领配对码，也不要把部署成功当作已配对或已同步。
