package team.bjtuss.bjtuselfservice.shared.agent.remote

import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

/** 安装文案与 App 发布版本共用来源，协议能力最低版本仍独立保留。 */
const val REMOTE_TEMPLATE_RELEASE = AppUpdateChecker.CURRENT_VERSION

/** 使用对应发布标签，避免旧版 App 意外部署后续开发内容。 */
const val REMOTE_TEMPLATE_URL = "https://github.com/JasonZhang1225/BJTUselfService-KMP-Refreshed/tree/v$REMOTE_TEMPLATE_RELEASE/multiplatform/remote-site-template"

/** 与模板 PROMPT.md 逐字对照，见 MobileRemoteAgentTest。 */
val REMOTE_SETUP_PROMPT = """
请用 Sites 和 Plugin Creator 为我安装或升级交大自由行私人 Site 和查询插件。只操作我的私人站点。
模板（发布版本 $REMOTE_TEMPLATE_RELEASE）：
$REMOTE_TEMPLATE_URL
密码同步请优先使用我提供的同版模板，确认含 0008_private_vault.sql。若只有上面的标签且缺少该迁移，请停止。读 SETUP.md，升级时再读 UPGRADE.md。读不到就停止说明原因，不改用 main，不自行重写。

1. 先列出我的 Sites。名称相似只作线索，核对站点链接、project_id 和交大自由行模板。无法列出、目标不明或有多个候选时先问我，不做改动。
2. 只选一条路径：
- 已有站点：原地升级。保留 project_id、D1、机密和设备配对。禁止重置、清库、换密钥或另建站点。先查 schema_migration，按顺序补齐缺失迁移（含 0007、0008）。已有更新版本时停止，不降级。
- 确认没有匹配站点且我要新装：只创建一个 owner-private Site。若我要求升级却找不到原站，停止并问我要原链接。
3. 按 SETUP.md 测试并发布。只更新该站绑定的原插件，保留 plugin_id 和 App 绑定，禁止用 plugin/plugin.json 覆盖线上清单。插件独立升版，不降级。
4. 核对 GET /api/v1/health 返回 releaseVersion="$REMOTE_TEMPLATE_RELEASE"、templateVersion="2.0.4"，再核对 get_status 和 /mcp 的 18 个工具。未验证的项目请明说。

交付站点链接、插件连接入口和验证结果。已配对设备无需重配。新设备由我在站内点“生成配对信息”，在 App 的“Agent 和 ChatGPT 插件”粘贴完整长码并选择同步范围。不要替我生成、领取或展示配对码，不要索取学校密码或输出密钥。学校数据只读。
""".trimIndent()
