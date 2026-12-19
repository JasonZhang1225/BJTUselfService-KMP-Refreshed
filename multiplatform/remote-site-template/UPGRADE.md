# 原地升级检查单

仅在 [SETUP.md](SETUP.md) 已确认原站后执行。全新安装直接走 SETUP.md 的 B。目标发布版本 `2.0.5-Alpha`，模板版本 `2.0.4`。

## 1. 只读检查

- 从原站读取 `project_id`、绑定的源分支和插件身份。记录原有设备、快照与手动作业数量，不导出内容或令牌。保留整个 D1、原有设备配对、`OWNER_USER_ID`、`OWNER_PRIVATE_BOOTSTRAP`、`SITE_DEVICE_ACCESS` 及其他机密。禁止重置、清空或轮换。
- 按 SETUP.md 第 3 节的站点授权方式查 `GET /api/v1/health`，并核对原站源码。目标是 `releaseVersion="2.0.5-Alpha"` 和 `templateVersion="2.0.4"`。模板版本相同也要检查发布版本和迁移。遇到更新版本或无法确定版本时停止，不降级。网络或认证失败不能当作旧版。
- 若发布版本、模板、源码和数据库均已符合目标，跳过站点改写和发布，直接按 SETUP.md 验证并检查插件。插件版本独立，不能据此判断站点是否需要升级。

## 2. 在原站源码副本更新

保留实例 `.openai/hosting.json` 中的原 `project_id`、DB 和 MCP 绑定，不用分发模板的无 ID 清单覆盖。核对差异后更新下列文件，遇到冲突的用户定制先停止说明。

- 服务与迁移：`src/`、`migrations/`、`drizzle/`。
- 构建与测试：`scripts/`、`test/`、`fixtures/`、`package.json`、`.gitignore`、`.env.example`。
- 文档与插件：`README.md`、`SETUP.md`、`UPGRADE.md`、`PROMPT.md`、`agent-query-contract.md`、`plugin/skills/bjtuss-remote/SKILL.md`。保留原插件的 `plugin_id` 和 App 绑定。`plugin/plugin.json` 是本地开发插件清单，严禁把它整文件覆盖到线上。

## 3. 核对迁移，只执行一次

查询原 D1：

```sql
SELECT key, value FROM template_meta
WHERE key IN ('schema_migration', 'manual_assignment_schema', 'user_sync_schema');
```

| schema_migration | 待执行迁移 |
| --- | --- |
| 0001 至 0005 | 从下一号开始按顺序到 0008，包含 `0006_manual_assignment_completion.sql`。 |
| 0006 | 按序执行 `0007_user_sync_state.sql` 和 `0008_private_vault.sql`。 |
| 0007 | 仅追加 `0008_private_vault.sql`，保留设备与用户态。 |
| 0008 | 不再执行。核对 private_vault 和 vault_transfer。核对 `user_assignment_overrides` 和 `playback_progress` 两张表及更新时间索引。 |
| 缺失、未知、超过 0008，或记录与表结构不符 | 停止，核对历史和实际结构，不按空库处理。 |

Sites 会在上传 Worker 前应用 Drizzle 迁移。对照原站和新版的 drizzle/meta/_journal.json，只追加缺失项，已应用的 SQL 和历史记录不可改写。若部署失败，迁移可能已执行，重试前先复查数据库。不要同时执行 `migrations/` 与 `drizzle/`，也不要重跑已执行的 ALTER TABLE。0007 增加学校作业忽略和完成标记、回放续播数据，不扩大原设备授权。续播需用户在 App 单独开启。

回到 SETUP.md 第 3、4 节。发布后核对迁移、原有数据、健康接口和 18 个工具。已配对设备无需重配。
