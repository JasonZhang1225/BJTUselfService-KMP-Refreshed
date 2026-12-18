# Agent 查询契约（数据集 schema 3）

本机 CLI（`bjtu <命令> --json`）、电脑即时查询（`request_live_query`）和私人 Site 的 MCP 工具使用**同一套查询参数、同一种返回结构**。
这份文档是两端的约定；实现与测试位置：

| 部分 | KMP（Kotlin） | Site 模板（JavaScript） |
|---|---|---|
| 数据集（规范化数据，所有日期换算在这里一次完成） | `shared/.../agent/AgentDataset.kt` | 不生成，只读取电脑上传的快照 `data` |
| 查询引擎（筛选、状态、组装返回） | `shared/.../agent/AgentQuery.kt` | `remote-site-template/src/agent-query.js` |
| 契约样例 | `AgentQueryContractTest` | `test/agent-query.test.js` |

两端测试读取同一组文件 `remote-site-template/fixtures/agent-query/`：`dataset.json`（虚构数据集）、`queries.json`（查询）、`expected.json`（期望输出）。
改参数、字段或文案时两边同时改，再运行 `node scripts/update-agent-query-fixture.mjs` 重新生成期望输出并**人工审阅差异**，最后跑 `npm test` 与 `:shared:desktopTest`。

## 命令与工具对照

| CLI | MCP 工具 | 参数（CLI 写作 `--名字 值`，数组用逗号） |
|---|---|---|
| `homework` | `get_homework` | `status`、`sources`、`course`、`range`/`date`/`from`+`to`/`week`（按截止日）、`includeUnbooked`、`detail`；Site 端另支持 `limit`/`keyword` 后置过滤 |
| `homework show <id>` | `get_assignment` | `id`、`detail`（Site 端单条查询） |
| `calendar` | `get_calendar` | `range`/`date`/`from`+`to`/`week`、`kinds`、`course` |
| `courses` | —（即 `get_calendar` 的 `kinds: [class, lab]`，默认本周） | 同 calendar |
| `exams` | `get_exams` | `status`（upcoming/all）、`course` |
| `grades` | `get_grades` | `course`、`term` |
| `mail` | `get_mail` | `unread`、`keyword`、`limit` |
| `library` | `get_library` | `range`/`date`/`from`+`to`（默认今明两天）；`get_calendar` 可用 `kinds: [library]`，`get_status` 给出 library 概况 |
| `status` | `get_status`（外加 Site 设备与快照信息） | 无 |
| `cache update` | `request_refresh_all` / `request_live_query` 的 `freshness: latest` | — |
| `citel show <id>` | `request_citel_problem` | `taskId`、`includeFullText` |
| `homework show <id> [--out <新目录>]` | `request_assignment_detail` + `get_assignment_attachment` | `assignmentId`；本机可下载老师附件，Site 仅保存单个不超过 5 MiB 的附件 |
| — | `request_mail_message` | `messageId`（电脑读取正文，学校会标记已读） |

`range` 取值：`today`、`tomorrow`、`this_week`、`next_week`、`next_7_days`；与 `date`、`from`/`to`、`week` 只能选一种。范围最多 120 天。

## 返回结构

```json
{
  "schemaVersion": 2,
  "command": "homework",
  "origin": "local_cache | cloud_snapshot | live_local | live_latest",
  "generatedAt": "2026-10-21（周三）22:30",
  "today": "2026-10-21",
  "timeZone": "Asia/Shanghai",
  "currentWeek": 8,
  "query": { "…": "规范化后的参数（含默认值）" },
  "freshness": { "staleAfterHours": 4, "sources": [ { "source": "phyvlab", "label": "物理在线", "syncedAt": "…", "age": "7 小时前", "status": "success" } ],
                 "stale": [], "unknown": [], "failed": [] },
  "summary": { "…": "按命令不同" },
  "items": [],
  "notes": []
}
```

- `calendar` 用 `days`（范围内每天一项，没有安排也列出）代替 `items`，每项 `{ date, weekday, week?, items: [...] }`。
- 出错时只有外层字段加 `error: { code, message }`（`bad_request`、`not_allowed`、`no_data`、`no_snapshot`、`schema_mismatch`）。
- Site 工具额外附 `remote: { device: { name, lastSeen }, snapshotReceived, snapshotScopes }`。

### 作业（`homework`）

一次返回课程平台、物理在线、CITEL 全部来源，默认不按提交状态筛选（`status: all`）。`summary` 给出 `total/pending/overdue/ignored/submitted/shown/hiddenUnbooked` 与 `bySource`（每个来源的 `enabled` 与各状态数量）。

每项：`id`（`course_platform:…`/`phyvlab:…`/`citel:…`）、`source`、`sourceLabel`、`course`、`title`、`status`（`pending` 未交未截止、`overdue` 已截止未交、`ignored` 用户已忽略/标记完成、`submitted`；查询参数 `status` 默认 `all`，全部列出）、`statusLabel`、`due`、`dueDate`、`remaining`（仅 pending），以及按来源出现的 `open`、`type`、`judgeStatus`、`score`、`discountFrom`、`discount`、`allowLate`、`submittedCount`、`totalCount`、`enrollment`、`matchedBooking`；`detail=true` 时附 `content`、`url` 及可选 `attachments`（元素含 `id`、`name`，可选 `sizeBytes`；未获取详情或无附件时不返回）。

`ignored` 不改变学校原始提交状态，只表示用户在本机或其他设备忽略/标记完成；`status=unsubmitted` 与 `pending` 都不返回它，未来 7 天 DDL 也不计入。

### 作业详情和附件的验证码反馈

本机 CLI 执行 `homework show`（包括带 `--out` 下载老师附件）时，物理在线要求验证会返回 `code: "captcha_required"`，退出码为 3。请在 App 内完成物理在线验证码验证后重试。

远程 `request_assignment_detail` 通过 `get_request_result` 返回任务结果。详情受阻时任务状态为 `failed`，`result.error.code` 为 `captcha_required`。详情已取得、附件受阻时，状态为 `partial`，`result.data` 保留作业详情及 `onlineAttachmentIds`（已上传的附件 ID），`result.error.code` 同样为 `captcha_required`。用户完成验证后，使用新的 `idempotencyKey` 发起查询。

### 图书馆座位预约（`library`）

返回指定日期范围（默认今天和明天）的预约与签到窗口。`summary` 给出 `available`、`total`、`shown`、`waitCheckIn`、`withCheckInWindow`；每项含 `id`、`room`、`seat`、`date`、`weekday`、`time`、`start`、`end`、`startEpoch`、`endEpoch`、`status`、`statusLabel`、`timing`（`advance`/`immediate`）、`timingLabel`，以及待签到预约的 `checkInStart`/`checkInEnd`（完整北京时间原文）、`checkInWindow`、`checkInStartEpoch`/`checkInEndEpoch`、`checkInSource`（`system_window`/`system_expire`/`advance_rule`/`immediate_rule`）、`checkInState`（`upcoming`/`open`/`closed`）与可选 `checkInRemaining`。签到窗口优先采用系统字段；缺失时提前预约按开始时间 ±20 分钟、现约按预约创建时刻 +20 分钟兜底。个人预约事实仅在用户开启 `library` 上云范围后才进入快照。

### 日期规则（只在电脑端换算一次）

- 所有时间都是北京时间文字，例如 `2026-10-25（周日）24:00`。
- **截止**时刻恰好是 00:00 时写作前一天 `24:00`（与 App 首页一致），`dueDate` 为前一天。输出里不再出现次日日期或 ISO 时刻，避免 AI 把它理解成“26 日”或“25 日 0 点”。
- 开放、折扣、上课等其他时刻按实际写。
- 查询引擎只比较 `date` 字符串和 `epoch`（数据集内部字段，不输出）计算状态与剩余时间。

## 远程快照

快照 `schemaVersion: 2`，`data` 是数据集 schema 3 的 JSON，不含手动作业；Site 查询时另外读取 owner 资源与轻量用户态。快照键为已授权的上云范围：`schedule`（课表、物理/演示实验，覆盖前 7 天到后 56 天）、`exams`、`assignments`、`grades`、`mail`（收件箱最近最多 99 封摘要）、`library`（图书馆座位预约与签到窗口，可选、默认关闭；旧 V2 快照缺少该键仍兼容）。作业条目新增可选 `overrideKey`（来源+课程 ID+作业 ID，CITEL 含题型），Site 用它匹配用户覆盖；旧快照没有该字段时退回作业 `id`。
超出课表覆盖范围的日期，`get_calendar` 会在 `notes` 说明，需要时用 `request_live_query`。
旧版（schema 1）快照会被 Site 拒绝（`schema_mismatch`），电脑端和 Site 模板需要一起升级到模板 0.3.0。

## Site 专属扩展（不改变 KMP 契约）

- MCP `get_homework` 的 `limit`（默认 50，最大 200）与 `keyword`（标题/课程）只在 Site 端裁剪返回，不下传电脑；`request_live_query` 不接受这两个参数。
- MCP `get_assignment` 按 `id` 读取单条作业。
- `create_manual_assignment` / `update_manual_assignment` / `set_manual_assignment_completed` / `delete_manual_assignment` 只操作用户自己的手动作业，复用 owner manual API 的 revision CAS；学校数据仍严格只读。
- `get_status` 额外返回 `version.templateVersion`、手动作业计数与当前有效的作业覆盖数 `ignored`。
- `GET/PUT /api/v1/device/user-state` 与 `/api/v1/owner/user-state` 同步学校作业忽略/完成覆盖和回放续播；两者都按 key 的毫秒 `updatedAt` 做 LWW，`cleared`/`positionMs=0` 是删除墓碑。该资源不属于快照，也不向 MCP 增加写工具。
