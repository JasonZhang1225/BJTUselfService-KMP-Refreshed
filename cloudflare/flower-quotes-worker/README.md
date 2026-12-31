# 交大自由行公有后端 · 小花台词池 Worker（方案 A）

「交大自由行公有后端」中的**全员共享每日小花台词池**。公开接口只读 KV；模型调用只发生在定时任务或持有管理口令的后台操作中。本目录是独立服务，不修改 App、`multiplatform/remote-site-template` 或仓库其他代码。

当前公开小花协议为 **v2**：公开 JSON 携带 `revision`、`source`、`contextLabel`、`activeBuckets` 与可选的 `model`；内部 KV/后台 schema 可为 v3（含仅限本地/受鉴权的个人图书馆桶，公开投影固定输出 `version: 2` 并剥离 `libraryBuckets`，以保证 2.0.4 旧版客户端仍可解析）。参考语料 `corpusUsed` 只保留在 KV 与后台管理接口中，公开接口不再下发，客户端与抓包都看不到语料来源。服务端按北京时间自动计算农历、节气、节日和校历时点，并按星期分流生成、未生成分桶继承上一版。仍可读取旧的 v1 KV 行，读到时会在内存中升级后对外下发。

同一 Worker 还提供独立的 **V3 公开数据入口** `GET /v3/public-data.json`：面向公告、节假日与圣诞/长津湖限时活动主题，使用单独的 KV key `config:public-data`，不迁移、不清空或改写既有小花 KV；契约见 [`docs/public-data/data-contract-v1.md`](../../docs/public-data/data-contract-v1.md)。

## 1. 安全设计

- **Worker Secrets**：`API_KEY`、`ADMIN_TOKEN` 只通过 Worker Secrets 注入，不写进 `wrangler.toml`、源码、KV 或任何响应。错误信息在写入日志/KV 前会用 `[redacted]` 替换密钥。
- **公开接口与模型彻底分离**：`GET /v1/flower-quotes.json`（旧路径 `/api/v1/quotes/latest` 等价保留）只读取 `quotes:latest`，代码路径中没有模型调用。测试会用「一调用 fetch 就失败」的假 fetch 断言公开接口不会请求模型。
- **后台口令**：`/admin/api/*` 只接受 `Authorization: Bearer <ADMIN_TOKEN>`；不接受 query 参数中的口令。比较时先对两侧做 SHA-256 再逐字节异或，避免长度和前缀时序泄漏。
- **管理页**：`/admin` 是 Worker 自带的静态控制台，口令只保存在当前页面的 JavaScript 变量里，不进入 URL、`localStorage`、`sessionStorage` 或 HTML；动态内容一律用 `textContent` 渲染。响应使用每次请求生成的 CSP nonce。
- **输出是外部输入**：模型输出和运营者手填内容都会校验七个桶、占位符、长度、重复、控制字符、URL 等，校验通过才写 KV。公开接口返回的 JSON 由服务端重新序列化，保证字段严格匹配契约。
- **缓存与刷量**：公开接口带基于 `revision` 的强 `ETag`、`Last-Modified` 和 `Cache-Control: public, max-age=60, must-revalidate`，客户端可用 `If-None-Match` 拿到 304。模型额度只能由 cron 或持有 `ADMIN_TOKEN` 的后台操作消耗；即使有人高频抓取公开接口，也不会触发模型请求。
- **密钥不落盘**：`.dev.vars` 仅用于本地开发并已加入 `.gitignore`；示例文件只有占位符。

建议再在 Cloudflare 侧为 `/admin/api/*` 配置 WAF 速率限制，并给 `/admin*` 加 Cloudflare Access；Access 是额外一层，不能替代 `ADMIN_TOKEN`。

## 2. 目录结构

```text
cloudflare/flower-quotes-worker/
├─ src/
│  ├─ index.ts          # 路由、公开接口、CSP、错误边界
│  ├─ admin.ts          # 后台 API
│  ├─ adminPage.ts      # 后台控制台 HTML/CSS/JS
│  ├─ auth.ts           # Bearer 口令校验
│  ├─ config.ts         # 环境变量、默认值、范围
│  ├─ generation.ts     # 生成 → 校验 → 预览/发布 → 运行记录
│  ├─ llm.ts            # OpenAI 兼容 Chat Completions、JSON 解析、修复重试
│  ├─ prompt.ts         # 内置提示词、占位符替换
│  ├─ publicData.ts     # V3 公开数据（公告/节假日/活动主题）校验、KV 与公开接口
│  ├─ quotes.ts         # 客户端契约与台词校验
│  ├─ security.ts       # 恒时比较、脱敏、ETag、nonce
│  ├─ store.ts          # KV 读写、发布、回滚
│  └─ types.ts
├─ test/                # Node 内置 test runner，无测试框架依赖
├─ wrangler.toml
├─ package.json
└─ .dev.vars.example
```

## 3. KV 数据

绑定名：`FLOWER_KV`。

| Key | 内容 |
| --- | --- |
| `quotes:latest` | 对外下发的完整 JSON，严格匹配客户端契约 |
| `quotes:draft` | 最近一次成功生成的预览稿，等待发布 |
| `quotes:previous` | 上一次成功发布的内容，用于一键回滚 |
| `config:prompt` | 运营者保存的提示词、服务商 Base URL、模型、校历/时点标签 |
| `config:corpus` | 整段/整篇参考语料库（数组；缺失时使用内置示例） |
| `meta:last-run` | 最近一次生成的脱敏运行记录 |
| `config:public-data` | V3 公开数据（公告、节假日、活动主题），由后台 `/admin/api/public-data` 校验后发布；与小花 KV 完全隔离 |

`quotes:latest` 的内部 schema 为 v3（读取时兼容 v1/v2 并升级），公开 V2 投影 `/v1/flower-quotes.json` 的 `version` 固定为 **2** 以保留 2.0.4 旧版客户端契约；V1 `/api/v1/quotes/latest` 的 `version` 固定为 **1**；两者都不是内容版本；内容新鲜度看 `updatedAt`（每次发布严格递增）、`date` 和 `revision`（`${date}-${updatedAt}`）。后台手动 `PUT` 时，`version`、`updatedAt`、`revision`、`source` 与 `contextLabel` 由服务端重写，只使用请求里的 `date`、`buckets` 与可选的 `expectedUpdatedAt`。

```json
{
  "version": 2,
  "date": "2026-12-12",
  "updatedAt": 1765518720000,
  "revision": "2026-12-12-1765518720000",
  "source": "ai_generated",
  "contextLabel": "农历冬月初四 · 冬季 · 周六 · 第13教学周",
  "activeBuckets": ["URGENT_DDL", "LATE_NIGHT", "FREE_WEEKEND", "FINISHED_TODAY", "FINISHED_HEAVY_DAY"],
  "corpusUsed": ["朋友的酒", "周深精选"],
  "model": "gemini-4-neon",
  "buckets": {
    "URGENT_DDL": [],
    "LATE_NIGHT": [],
    "FRIDAY_FINISHED": [],
    "FINISHED_HEAVY_DAY": [],
    "FINISHED_TODAY": [],
    "FREE_WEEKDAY": [],
    "FREE_WEEKEND": []
  }
}
```

上面是 `quotes:latest` / 后台管理接口中的完整记录。公开接口 `/v1/flower-quotes.json` 会去掉 `corpusUsed`，并保留 `model`（纯手动下发或旧记录没有模型名时省略）；`/api/v1/quotes/latest` 仍返回不变的 v1 投影。

`source` 枚举：`ai_generated`（本次全部新生成）、`mixed_override`（部分分桶继承上一版）、`manual_override`（后台手动下发/回滚）、`worker_fallback`（旧 v1 数据或服务端兜底）。

七个桶都必须存在且非空。生成时默认每桶请求 8 句（范围 5–20），校验底线至少 5 句；手动发布每桶至少 1 句。与客户端一致，单句会先剥离首尾包裹引号，按实际显示长度（合法占位符按两位数字 `"99"` 计）严格不超过 18 字（原始字符串上限 40 字符）。禁止换行、控制字符、Unicode 行分隔符（`U+2028`/`U+2029`）、零宽字符、网址、同桶重复，每句至少包含一个汉字。

占位符规则与客户端一致：

- `URGENT_DDL` 仅允许 `{ddlCount}`；
- `FRIDAY_FINISHED`、`FINISHED_HEAVY_DAY`、`FINISHED_TODAY` 仅允许 `{count}`；
- 其他桶不允许任何花括号占位符。

## 4. HTTP API

### 公开接口（无需口令，永远不会调用模型）

```http
GET /v1/flower-quotes.json    # v2 完整契约（version: 2；旧版 App 兼容）
GET /api/v1/quotes/latest     # 旧路径，固定输出 v1 投影（version: 1, date, updatedAt, buckets），独立 ETag
GET /v3/public-data.json      # V3 公开数据契约（公告/节假日/活动主题，version: 1），独立 KV 与 ETag
GET /api/v1/health
```

`GET /v1/flower-quotes.json` 成功时返回上面的 v2 契约 JSON，并带：

- `ETag`：基于 `revision` 的强 ETag，支持 `If-None-Match` → `304`；
- `Cache-Control: public, max-age=60, must-revalidate`；
- `Access-Control-Allow-Origin: *`（只读公开数据）；
- 未初始化或 KV 数据损坏时返回 `503` + `{"ok":false,"error":"quotes_unavailable"}`，不会临时调用模型补内容。

`GET /v3/public-data.json` 成功时返回公开数据契约 v1 JSON，并带：

- 基于正文 SHA-256 的强 `ETag`（与 V1/V2 独立），支持 `If-None-Match` → `304` 与 `HEAD`；
- `Cache-Control: public, max-age=60, must-revalidate`、`Access-Control-Allow-Origin: *` 与只读 CORS；
- 尚未发布或 KV 数据损坏时返回 `503` + `{"ok":false,"error":"public_data_unavailable"}`，不暴露 KV 细节；
- 活动只允许 `id`、`announcement`、`startsAt`、`endsAt`、`priority`、`themeId`、`decorationId` 七个字段；主题白名单 `christmas`（`snowflake`/`pine_branch`）与 `changjinhu`（`snow_mountain`/`ice_pattern`）；`startsAt`/`endsAt` 必须显式带时区（如 `+08:00` 或 `Z`）。

### 后台接口（必须带 `Authorization: Bearer <ADMIN_TOKEN>`）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/admin/api/state` | 当前日期、更新时间、句数、运行记录、脱敏配置 |
| `GET` | `/admin/api/quotes` | 线上最新完整 JSON |
| `PUT` | `/admin/api/quotes` | 手动发布：`{ date, buckets, expectedUpdatedAt? }` |
| `GET` | `/admin/api/draft` | 最近一次生成预览稿 |
| `POST` | `/admin/api/generate` | 生成：`{ publish?, scope?, date?, perBucket?, expectedUpdatedAt? }`，`scope` 默认 `today` |
| `POST` | `/admin/api/regenerate` | 与 `generate` 等价；`scope: "today" \| "all"` 一键按星期或全 7 桶生成 |
| `GET` | `/admin/api/context?date=YYYY-MM-DD` | 查看自动计算出的农历/节气/节日/校历时点与当日生效桶 |
| `GET` | `/admin/api/corpus` | 当前语料库（缺失时返回内置示例） |
| `PUT` | `/admin/api/corpus` | 覆盖语料库：`{ entries: [...] }` 或直接传数组 |
| `POST` | `/admin/api/publish` | 发布预览稿：`{ draft: true, expectedUpdatedAt? }`，或直接传 `{ quotes, ... }` |
| `POST` | `/admin/api/rollback` | 回滚到 `quotes:previous` |
| `GET` | `/admin/api/prompt` | 当前提示词 + 内置默认值 |
| `PUT` | `/admin/api/prompt` | 保存提示词：`{ systemPrompt?, userPrompt? }` |
| `DELETE` | `/admin/api/prompt` | 删除自定义提示词，恢复内置 |
| `GET` | `/admin/api/public-data` | 读取当前 V3 公开数据（未发布时 `payload: null`） |
| `PUT` | `/admin/api/public-data` | 校验并发布公开数据：`{ origin, announcements, holidays, activities, expectedUpdatedAt? }` |
| `DELETE` | `/admin/api/public-data` | 清空 `config:public-data`（不影响任何小花 KV 与 V1/V2 接口） |

所有后台响应都是 `no-store`。错误格式统一：

```json
{
  "ok": false,
  "error": "validation_error",
  "message": "台词池不符合客户端契约",
  "details": { "issues": [{ "path": "buckets.LATE_NIGHT[0]", "message": "至少需要一个汉字" }] }
}
```

`expectedUpdatedAt` 是可选乐观锁：传入当前最新 `updatedAt`，若期间被别的操作更新则返回 `409`，避免两个运营者互相覆盖。

### 后台控制台

部署后打开：

```text
https://<worker-domain>/admin
```

输入 `ADMIN_TOKEN` 后可以：

- 查看线上日期、更新时间、各桶句数、最近一次生成结果；
- 编辑并保存 `systemPrompt` / `userPrompt`；
- 选择日期、每桶句数，生成预览；可勾选「生成后直接发布」；
- 发布预览稿、回滚上一版；
- 直接编辑完整 JSON 并校验发布；
- 在「公开数据」标签中分别编辑 `announcements` / `holidays` / `activities` JSON 并发布到 `/v3/public-data.json`（非法 JSON、未知主题、装饰不匹配或缺少时区会被服务端拒绝，保留上一份有效内容）。

页面不包含任何密钥；口令只在当前页面内存中，刷新后需重新输入。

## 5. 首次部署

本目录有 `wrangler.toml`，因此使用 Wrangler。Wrangler 的登录状态与 `cf` CLI 是分开的；如果 `npx wrangler whoami` 显示未登录，先 `npx wrangler login`，或给命令设置 `CLOUDFLARE_API_TOKEN`。

```powershell
cd cloudflare/flower-quotes-worker
npm install

# 1) 创建 KV 命名空间，把输出的 id 填回 wrangler.toml
npx wrangler kv namespace create FLOWER_KV

# 如果需要远程预览环境，再创建 preview 命名空间并填 preview_id：
# npx wrangler kv namespace create FLOWER_KV --preview

# 2) 先部署一次（此时还没有 Secret，公开接口会 503，cron 也不会生成成功）
npm run deploy

# 3) 注入两个 Secret（不会回显；不要写进 wrangler.toml）
npx wrangler secret put API_KEY
npx wrangler secret put ADMIN_TOKEN
```

> 这里采用「先部署一次、再写 Secret」的顺序，最稳妥；部分 Wrangler 版本在 `secret put` 时会自动创建 draft，但如果提示 Worker 不存在，先部署一次再重试。Secret 上传后对 Worker 生效，不需要改代码。

建议用高熵口令，例如：

```powershell
# 32 字节口令（PowerShell 7 / .NET 6+）
$b = [byte[]]::new(32)
[System.Security.Cryptography.RandomNumberGenerator]::Fill($b)
[Convert]::ToHexString($b)

# macOS / Linux / Git Bash 也可以：
# openssl rand -hex 32
```

首次部署后 `quotes:latest` 为空，公开接口会返回 `503`。用后台生成一次或手动发布一次即可：

```powershell
$env:ADMIN_TOKEN = "<你的管理口令>"
$headers = @{ Authorization = "Bearer $env:ADMIN_TOKEN" }
$body = @{ publish = $true } | ConvertTo-Json
Invoke-RestMethod -Uri "https://<worker-domain>/admin/api/generate" `
  -Method Post -Headers $headers -ContentType "application/json" -Body $body
```

也可以先 `publish = $false` 生成预览，检查 `/admin` 或 `GET /admin/api/draft` 后再发布。

### 自定义域名（可选）

当前仓库已在 `wrangler.toml` 同时保留 `workers_dev = true` 与自定义域名 `flower.myaiworkplatformzjg.xyz`；后续新增绑在同一 Worker 上的备用域名时，只需向 `routes` 追加 `{ pattern = "...", custom_domain = true }` 并执行 `npm run deploy`：

```toml
routes = [
  { pattern = "flower.myaiworkplatformzjg.xyz", custom_domain = true },
]
```

客户端统一从 `PublicBackendEndpoints.kt` 的 `PUBLIC_BACKEND_ORIGINS` 派生多域名降级列表（自定义域名优先、`workers.dev` 兜底）。不要把管理口令放进任何 URL。

## 6. 提示词与生成

- 内置提示词包含场景说明、风格参考、安全约束和严格 JSON 结构；服务端每次还会追加固定输出约束（只输出本次指定的分桶、每桶句数、18 字上限、占位符与反照抄规则），自定义提示词不能覆盖这些硬约束。
- 运营者保存提示词后，**下一次**生成立即使用；不会自动重生成，避免保存文本时意外消耗额度。
- 支持占位符：`{{date}}`、`{{perBucket}}`、`{{context}}`、`{{corpus}}`。客户端契约里的 `{ddlCount}` / `{count}` 是单花括号，生成时原样保留。
- `config:corpus` 每条语料是整段/整篇文本，可带 LRC 时间轴。生成前自动清洗时间轴、元数据标签与空行，不做分词；始终参考全部「启用且常驻」条目，再从其余启用条目随机抽 2–3 篇，总参考文本约 3000–3500 字，超出时按篇截取有效段落，并把本次参考名称写入 `corpusUsed`。
- 服务端按北京时间自动计算公历、星期、季节、农历、24 节气（当日或 3 天内）、常见节日与 `campusPhase`，拼成 `contextLabel` 并注入 Prompt。
- 模型输出会先剥离 Markdown 代码块、提取第一个 JSON 对象并容忍尾逗号；校验失败会用具体错误再请求一次修复。连续两次失败则保留旧内容并记录脱敏错误，不会把半成品写进 `quotes:latest`。
- 默认 `QUOTES_PER_BUCKET=8`。生成请求每桶 5–20 句；校验至少 5 句，避免模型少写一两句就整批失败。
- 默认请求 `https://api.deepseek.com/v1/chat/completions`，模型 `deepseek-flash`。通过 `LLM_BASE_URL` / `LLM_MODEL` 切换到其他 OpenAI 兼容服务；`LLM_BASE_URL` 必须是 HTTPS。若服务不支持 `response_format: {"type":"json_object"}`，设 `LLM_JSON_MODE=false`。
- 请求超时默认 25 秒（`LLM_TIMEOUT_MS`，最大 28000）。后台手动生成的总预算约 27 秒（给 Worker HTTP 请求留出余量），cron 的总预算为 10 分钟；单次模型请求仍受 `LLM_TIMEOUT_MS` 限制。默认每桶 8 句是为了留出余量；如果供应商很慢，优先降低 `QUOTES_PER_BUCKET` 或改用 cron 生成。第一次校验失败且剩余时间不足 8 秒时，会跳过修复重试并保留旧内容，避免后台请求被平台超时中断。

## 7. 定时任务

`wrangler.toml`：

```toml
[triggers]
crons = ["5 16 * * *"]
```

Cloudflare cron 使用 UTC：`16:05 UTC` = 北京时间次日 `00:05`。定时任务使用触发时间换算北京日期，生成成功后直接发布；失败时保留上一版并写 `meta:last-run`，不会清空线上内容。

按星期分流（未生成的分桶继承上一版 `quotes:latest`，对外始终是完整 7 桶）：

- 周一至周四：`URGENT_DDL`、`LATE_NIGHT`、`FINISHED_HEAVY_DAY`、`FINISHED_TODAY`、`FREE_WEEKDAY`；
- 周五：`URGENT_DDL`、`LATE_NIGHT`、`FREE_WEEKDAY`、`FRIDAY_FINISHED`、`FREE_WEEKEND`；
- 周六至周日：`URGENT_DDL`、`LATE_NIGHT`、`FREE_WEEKEND`、`FINISHED_TODAY`、`FINISHED_HEAVY_DAY`。

改 cron 后重新 `npm run deploy`。

## 8. 本地开发与验证

需要 Node 24+（测试直接运行 TypeScript，依赖 Node 原生类型剥离）。

```powershell
npm install
npm test          # 44 项：v2 契约、ETag/304、农历/节气、语料清洗抽样、星期分流与继承、后台鉴权/生成/回滚、密钥不泄漏
npm run typecheck
npx wrangler deploy --dry-run --outdir dist
npm run dev       # 读取 .dev.vars，本地 KV
```

本地 `.dev.vars` 从 `.dev.vars.example` 复制，填入**测试用**假值即可；不要提交真实密钥。`wrangler dev` 默认使用本地 KV，不会碰线上数据。

在 Windows 上遇到 `CreateDirectory: #5` 且路径为 `miniflare-email-store` 时，可在 Worker 目录的新 PowerShell 会话内指定临时目录。关闭该会话后设置失效。

```powershell
$env:TMP = (New-Item -ItemType Directory -Force ../../.artifacts/worker-tmp).FullName
$env:TEMP = $env:TMP
npm run dev -- --local --ip 127.0.0.1
```

## 9. 运维手册

- **生成失败**：看后台「最近生成」或 `GET /admin/api/state` 的 `lastRun`；修好提示词/供应商后重新生成。线上保持上一版。
- **发布错了**：后台「回滚上一版」；回滚会生成新的 `updatedAt` 与 `revision`，`source` 记为 `manual_override`。
- **两个运营者同时发布**：带 `expectedUpdatedAt` 会返回 `409`；刷新后重新发布。
- **公开接口 503**：说明 `quotes:latest` 不存在或校验失败。用 `GET /admin/api/quotes` 看错误，然后手动 `PUT` 或重新生成。
- **密钥轮换** 前请确认是否在管理页单独保存过服务商密钥。这些密钥按服务地址绑定，加密后共用 KV 项 `secret:provider-keys`，解密需要保存时的 `ADMIN_TOKEN`。自定义服务和中转地址要用最新版管理页核对地址后再保存。
- 如果需要更换 `ADMIN_TOKEN`，先确认能从安全来源重新取得各服务商的密钥，或改用 Worker Secrets。更换口令后，旧数据无法解密，管理页会停止写入和删除，避免覆盖其他服务商的配置。需要重建时，由维护者在私有环境中备份该 KV 项，确认可以恢复后再移除旧项，逐个重新配置并检查服务地址。
- **KV 一致性**：KV 是最终一致的，发布后不同边缘节点可能有短暂延迟；公开接口还有 60 秒 HTTP 缓存。需要更强即时性时降低缓存时间或在客户端用 `updatedAt` 判断。

## 10. 客户端接入建议

客户端只需要：

```http
GET https://<worker-domain>/v1/flower-quotes.json
```

客户端使用 `FlowerQuotes.kt` 的 `FLOWER_QUOTES_REMOTE_URLS`（有序列表）。**必须填入已绑定到 Worker 的自定义域名**，不要默认使用大陆网络不可直连的 `*.workers.dev`；可配置主地址 + 备用地址，单地址约 6 秒超时，失败自动降级到下一个地址。自行部署时同时替换 `wrangler.toml` 中的 KV ID。

1. 成功：按 `buckets` 渲染；保存 v2 元数据（`revision`、`source`、`contextLabel`、`model`、`updatedAt`、`fetchedAt`）与响应头 `ETag`，下次请求带 `If-None-Match: <ETag>`。公开接口不再返回 `corpusUsed`。
2. `304`：沿用本地内容，只刷新本机 `fetchedAt`。
3. `200` 且 `revision` / `updatedAt` 变化：清洗后落盘并热更新首页当前词库，无需重启 App。
4. 冷启动或回到首页时，距上次检查超过 15 分钟或跨天才静默检查；配置页「立即拉取最新语料」不受冷却限制。
5. `503` / 网络失败：沿用已有共享缓存，缺少的场景使用内置台词。客户端不触发共享池生成。
6. 不要尝试在客户端保存、读取或传递 `API_KEY` / `ADMIN_TOKEN`。公开接口没有任何写入口。

## 11. 已知边界

- 现有部署复用已绑定的 `FLOWER_KV`，无需重新创建。首次词库来自客户端内置台词，并非模型生成。
- DeepSeek Flash 使用非思考模式，线上已通过 `publish=false` 预览。切换模型后建议先生成预览，检查七个桶和文案长度，再发布。
- 未实现按用户个性化（方案 B）；本服务是全员共享池。
- Cloudflare KV 没有原子 CAS；`expectedUpdatedAt` 只能降低并发覆盖的概率，极端同时发布仍可能后写覆盖。重要发布建议在后台单人操作。
- 未实现多地区/多语言；日期固定按北京时间。
