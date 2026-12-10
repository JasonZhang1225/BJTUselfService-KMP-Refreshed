package team.bjtuss.bjtuselfservice.shared.agent.remote

import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

/** 安装文案与 App 发布版本共用来源，协议能力最低版本仍独立保留。 */
const val REMOTE_TEMPLATE_RELEASE = AppUpdateChecker.CURRENT_VERSION

/** 搭建入口跟随 main 分支中已合入的模板与安装文档。 */
const val REMOTE_TEMPLATE_URL = "https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/tree/main/multiplatform/remote-site-template"

/** 设置页“复制提示词”的内容：发给 ChatGPT（Work 模式），由它用 Sites 搭建或增量更新私人 Site 与插件。 */
val REMOTE_SETUP_PROMPT = """
请用 Sites 和 Plugin Creator，按以下模板为我创建或增量更新一份独立的私人 Site 与查询插件：
$REMOTE_TEMPLATE_URL
先读模板内 PROMPT.md 与 SETUP.md；查询约定在 agent-query-contract.md。发布版本 $REMOTE_TEMPLATE_RELEASE，模板指纹 2.0.4。

先做 Step 0 环境判定：
- 已有 Site、链接、project_id，或账号下存在名字/模板相似的私人 Site → 原地升级，绝不新建第二份 Site 或插件。
- 只有确认账号下没有匹配项且我明确要新建，才做全新安装。

原地升级红线：
1. 保留原 project_id、D1 数据、设备绑定、OWNER_USER_ID / OWNER_PRIVATE_BOOTSTRAP / SITE_DEVICE_ACCESS 等机密；禁止重置或清空 D1，禁止轮换已有密钥/Token。
2. 只替换模板源码与文档文件；plugin/plugin.json 只是本地开发清单，严禁整文件覆盖线上 canonical 插件。保留原 plugin_id、App 绑定、名称和图标，只更新插件版本与 SKILL.md。
3. 先查 template_meta 的 schema_migration：低于 0006 按顺序补跑（含 0006_manual_assignment_completion.sql）；低于 0007 再执行 0007_user_sync_state.sql。已执行的迁移绝不重跑。本轮用户态同步需要 0007。
4. Sites 保存/发布会校验 commit_sha 等于绑定源分支当前远端 HEAD；未提交或未推送的改动不能发布。若目标提交尚未推送且我未授权提交/推送，停在发布前说明阻塞。

全新安装：按 SETUP.md 分支 B 建 Site、设置首次可信用户身份与本站设备访问机密、构建发布，并复用该 Site 的 canonical 私人插件。

发布后核对：
- GET /api/v1/health（完整路径，缺少 /api/v1 前缀会返回 404）返回 releaseVersion="$REMOTE_TEMPLATE_RELEASE"、templateVersion="2.0.4"。
- MCP get_status.version.templateVersion="2.0.4"，且 /mcp 提供 18 个工具。
- Dashboard 页脚显示发布版本与模板指纹。

最终只给我 Site 链接、同一个私人插件的安装/连接入口和操作说明：打开 Site 登录 → 点击“生成配对信息” → 在新版交大自由行 App 的“Agent 和 ChatGPT 插件”中粘贴完整配对长码 → 选择上云范围并确认。不要替我生成、领取或在聊天展示配对码或访问凭据。学校数据严格只读；只有手动作业和本机用户态（忽略/回放进度）可同步。
""".trimIndent()
