# 公开数据源 JSON 契约（v1）

面向「交大自由行」的只读公开数据源：客户端只读取并校验**静态数据**，用于展示校园公告、节假日与可选的限时活动主题。内容不由学校官方系统提供，界面必须明确标注「非官方 · 社区整理」，并提示以学校官网与通知为准。

- 数据文件（脱敏 fixture，旧格式不带活动）：[`public-data.v1.fixture.json`](public-data.v1.fixture.json)
- 测试 Worker 配置源：[`cloudflare/public-data-worker/config/public-data.v1.json`](../../cloudflare/public-data-worker/config/public-data.v1.json)
- 客户端实现：`multiplatform/shared/src/commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/feature/publicdata/`
- 版本：契约版本 `version = 1`（不是内容版本；内容新鲜度看 `updatedAt` 与 `revision`）

## 1. 来源边界

同一份 UTF-8 JSON 既可由 **Git 静态托管**（如 GitHub Pages / 对象存储的只读文件）提供，也可由 **Cloudflare Worker** 的只读 GET 接口返回；两者只是传输方式不同，客户端按同一契约严格校验。生产构建默认读取正式公有后端「交大自由行公有后端」的 **V3 入口**（与旧小花接口同一生产域名）：

- 生产地址（V3 入口）：`https://flower-quotes-worker.zjgworkpsn.workers.dev/v3/public-data.json`
- Worker 目录：[`cloudflare/flower-quotes-worker/`](../../cloudflare/flower-quotes-worker/README.md)；管理员通过 `PUT /admin/api/public-data`（`Authorization: Bearer <ADMIN_TOKEN>`）分别提交 `announcements` / `holidays` / `activities` 与 `origin`，服务端严格校验后写入独立 KV key `config:public-data`，并自动生成单调递增的 `updatedAt` 与 `revision`；公开读取只读该 key，不调用模型。
- 存储与兼容边界：V3 使用独立 KV key，不迁移、不重写、不清空既有小花 KV（`quotes:latest`、`quotes:draft`、`quotes:previous`、`config:prompt`、`config:corpus`、`meta:last-run`）；`/v1/flower-quotes.json`（公开 V2 契约，`version: 2`）、`/api/v1/quotes/latest`（V1 投影，`version: 1`）、独立 ETag/304 与定时任务 cron 保持不变；尚未发布或 KV 数据损坏时 V3 返回通用 `503`（不泄露 KV 细节）。
- 隔离测试 Worker：`https://bjtu-public-data-test.zjgworkpsn.workers.dev/public-data/v1.json`（[`cloudflare/public-data-worker/`](../../cloudflare/public-data-worker/README.md)）仅用于 fixture 测试与本地演示，**生产客户端默认配置绝不连接该地址**；测试/离线场景在客户端注入 `FixturePublicDataSourceFetcher`。
- Worker 返回短缓存 `Cache-Control: public, max-age=60, must-revalidate` 与基于正文的强 `ETag`，支持 `If-None-Match` → `304`、`HEAD`、`OPTIONS`。

客户端只做 `GET` 读取 JSON：

- 不加载、不执行远程 JavaScript、HTML、样式或任何代码；不加载远程图片；文本只作为纯文本显示。
- 不发送 Cookie、账号凭据或学校会话；公开数据源是设备级只读数据，在登录页即可刷新，不依赖 MIS 登录或账号会话（离线/待登录状态可用）。
- 只接受 `https://` 地址；不跟随重定向；单地址约 6 秒超时；请求体上限约 256 KiB。
- 校验失败、HTTP 错误、超时或断网时保留上次有效内容，只记录失败原因；缓存的公告与活动主题按本机当前时刻继续判断是否到期。
- 生产后台每次发布都会自动递增 `updatedAt`（客户端不会用更旧的 `updatedAt` 覆盖本机缓存）；App 在 设置 → 公开信息 → 刷新 即可无重装切换。测试 Worker 的静态 JSON 修改后仍需手动递增 `updatedAt`。

## 2. JSON 结构

```json
{
  "version": 1,
  "updatedAt": 1797552000000,
  "revision": "2026-12-18-fixture-1",
  "origin": "community",
  "announcements": [
    {
      "id": "fixture-announcement-1",
      "title": "【示例】期末考试周日程提醒",
      "body": "脱敏示例正文……",
      "publishedAt": "2026-12-16T09:00:00+08:00",
      "expiresAt": "2027-01-10",
      "url": "https://example.invalid/notices/fixture-1",
      "pinned": true,
      "level": "important",
      "priority": 50
    }
  ],
  "holidays": [
    {
      "date": "2027-01-01",
      "name": "元旦",
      "kind": "holiday",
      "note": "示例：放假安排以学校通知为准"
    }
  ]
}
```

### 顶层字段

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `version` | 整数 | 是 | 契约版本；当前只接受 `1`。缺失或其它版本整体拒绝并保留旧缓存。 |
| `updatedAt` | 整数（Unix 毫秒） | 是 | 内容更新时间，必须 `> 0`。客户端拒绝用更旧的内容覆盖较新的缓存。 |
| `revision` | 字符串 | 否 | 内容修订标识；缺失或为空时由 `v{version}-{updatedAt}` 派生。 |
| `origin` | 字符串 | 否 | 内容来源：`official` 表示官方渠道；其它值或缺失一律按 `community`（非官方）处理。 |
| `announcements` | 数组 | 否 | 公告列表；沿用既有字段；字段缺失视为空列表，不影响节假日或活动展示。 |
| `holidays` | 数组 | 否 | 节假日列表；字段缺失视为空列表，不影响公告或活动展示。 |
| `activities` | 数组 | 否 | 可选的限时活动主题列表；旧 JSON 不带该字段时正常读取为空列表。 |

未知字段会被忽略以兼容未来新增字段；但如果 `announcements`、`holidays` 与 `activities` 过滤后都为空，整份数据视为无效。

### `announcements[]`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | 字符串 | 必填，非空，≤ 64 字符；缺失的条目被丢弃。 |
| `title` | 字符串 | 必填，非空，≤ 80 字符；缺失的条目被丢弃。 |
| `body` | 字符串 | 可选，≤ 600 字符，纯文本，可含换行。 |
| `publishedAt` | 字符串 | 可选，≤ 40 字符的纯文本时间（如 `2026-12-16T09:00:00+08:00`）。 |
| `expiresAt` | 字符串 | 可选，≤ 40 字符；缺失或 `null` 均可。 |
| `url` | 字符串 | 可选；只保留 `https://` 开头且 ≤ 300 字符的值，其它值丢弃。原型界面不自动打开该链接。 |
| `pinned` | 布尔 | 可选，默认 `false`；`true` 时该公告排在最前（置顶）。 |
| `level` | 字符串 | 可选，≤ 24 字符，默认空串（无级别）；去除首尾空白并转小写。`urgent` / `critical` / `emergency` 为紧急，`important` / `high` / `warning` / `warn` 为重要，`notice` / `normal` / `info` 为普通，未知值按无级别。 |
| `priority` | 整数 | 可选，默认 `0`；32 位整数，数值越大越靠前。 |

公告排序：`pinned = true` 置顶优先，其后按 `level` 的级别权重（紧急 > 重要 > 普通 > 无级别）→ `priority` 数值降序 → `publishedAt` 倒序；同等条件保持原顺序。生产 `flower-quotes-worker` 的 `validateAnnouncements` 白名单接受上述三个字段并校验类型/长度（非法类型或超长会被拒绝，缺失时落默认值），`validateStoredPublicData` 读 KV 时走同一校验。`cloudflare/public-data-worker` 是静态 fixture 回放端点，不解析、不校验字段，无需改动。

### `holidays[]`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `date` | 字符串 | 必填，`YYYY-MM-DD`；缺失或格式错误的条目被丢弃。 |
| `name` | 字符串 | 必填，非空，≤ 60 字符。 |
| `kind` | 字符串 | 可选：`holiday`（默认）、`makeup`（调休上班）、`school_event`（校历事件）；未知值按 `holiday` 处理。 |
| `note` | 字符串 | 可选，≤ 160 字符，纯文本。 |

### `activities[]`

每个活动只允许下列七个字段，不下发任意 CSS、HTML、脚本、远程图片或账户数据（未知字段在客户端解析时丢弃）：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | 字符串 | 必填，非空，≤ 64 字符；按 `id` 去重，也是「关闭活动主题」的记录键。建议每年/每期使用不同 ID（如 `christmas-2026`）。 |
| `announcement` | 字符串 | 必填，非空，≤ 240 字符纯文本；显示在首页活动公告卡。 |
| `startsAt` | 字符串 | 必填，ISO-8601 时间且**必须显式带时区**（`Z` 或 `+08:00` 这类偏移）；禁止不带时区的本地时间。 |
| `endsAt` | 字符串 | 必填，同上；必须晚于 `startsAt`。生效区间为 `[`startsAt`, `endsAt`)`，到 `endsAt` 时刻立即结束。 |
| `priority` | 整数 | 必填，值越大优先级越高。同一时刻有多个活动生效时只应用优先级最高的一套；同优先级按结束时间更晚优先，再按 `id` 字典序决定。 |
| `themeId` | 字符串 | 必填，App 认识的主题 ID：`christmas`（圣诞）、`changjinhu`（长津湖纪念）。 |
| `decorationId` | 字符串 | 必填，App 认识的装饰 ID且必须与主题匹配：圣诞 `snowflake` / `pine_branch`；长津湖纪念 `snow_mountain` / `ice_pattern`。 |

示例：

```json
"activities": [
  {
    "id": "christmas-2026-test",
    "announcement": "圣诞快乐！愿这个冬天有热饮、好梦和如期而至的好消息。",
    "startsAt": "2026-12-18T00:00:00+08:00",
    "endsAt": "2026-12-28T00:00:00+08:00",
    "priority": 20,
    "themeId": "christmas",
    "decorationId": "snowflake"
  }
]
```

缺少必填字段、时间缺少明确时区、`endsAt <= startsAt`、未知主题或未知/不匹配装饰的活动条目会被单独丢弃，不影响同一份 JSON 中已解析的公告与节假日。

### 限额与清洗

- 单份 JSON 上限约 256 KiB；公告最多 30 条，节假日最多 120 项，活动最多 12 条；节假日按 `date`、`name` 排序。
- 文本字段拒绝控制字符、NUL、零宽字符、Unicode 行分隔符（`U+2028`/`U+2029`）；超长文本截断到上限。
- 公告按 `id` 去重，活动按 `id` 去重，节假日不要求唯一。
- 客户端解析 JSON 时忽略未知字段；缓存只保存校验后的规范化结果（不会保存活动里夹带的额外字段）。

## 3. 客户端行为

- 状态模型保存：规范化内容、最近一次成功刷新时间、最近一次失败原因、是否刷新中，以及用户关闭过主题的活动 ID 集合。
- 刷新成功：写入缓存与最近成功时间，清除失败原因；若内容修订未变化仍刷新成功时间。
- 刷新失败（网络、HTTP、格式/版本校验失败、内容过期）：**保留上次有效内容和最近成功时间**，只更新失败原因；没有旧缓存时显示空内容和失败原因。
- 公开数据源是设备级只读数据：应用启动即在登录页刷新，未登录 MIS 也能拉取；不依赖账号会话，也不发送任何凭据。账号会话复用同一个仓库实例。
- 状态面板（首页顶栏同步详情）把「公开数据源」与「Sites 个人同步」分成两条独立行，分别显示最近一次成功时间与失败原因；不改变既有 Sites 同步状态展示与行为。
- 设置页「公开信息」分组展示公开数据源卡片（公告与节假日），带来源胶囊：官方内容标「官方发布」，其余标「非官方 · 社区整理」并显示风险提示；「刷新」按钮无条件重新拉取并校验。
- 首页活动公告卡显示当前最高优先级生效活动的 `announcement` 与主题胶囊；装饰只画在卡片内部角落，不遮挡小花、课表或作业。
- **活动主题是临时覆盖**：接入现有 `ColorScheme` 与集中色板，主要替换强调色角色和活动公告卡容器色，保留现有圆角、排版、壁纸背景/用户色卡、纯黑与浅深色表面阶梯，不修改用户保存的交大蓝、壁纸取色或自定义配色。系统增强对比度开启时活动主题不参与。
- **「关闭活动主题」与公告分开**：关闭只恢复原外观并去掉装饰，活动公告文案仍保留在卡片中，可再次恢复；关闭记录按活动 ID 单独保存在设备缓存，不写入 `AppPreferences`。到期或关闭都恢复原外观；多个活动重叠时关闭最高优先级活动不会回退到较低优先级活动。
- **离线按时结束**：主题是否生效按活动明确时区的起止时间与本机当前时刻计算；时间边界自动触发重组，断网或刷新失败时缓存的活动仍会按时结束。
- **Debug 本地预览**：外观页在 Debug 构建（Android Debug APK、iOS Debug 二进制、桌面设置 `BJTU_DEBUG_PREVIEW=1` 或 `-Dbjtu.debug=true`）提供「活动主题预览（Debug）」，可在「跟随线上 / 圣诞 / 长津湖纪念」间切换；预览只存在内存，不依赖日期，也不改保存的配色偏好。
