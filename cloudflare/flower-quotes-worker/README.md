# 小花台词池 Worker（方案 A）

面向「交大自由行」客户端的**全员共享每日小花台词池**。公开接口只读 KV；模型调用只发生在定时任务或持有管理口令的后台操作中。本目录是独立服务，不修改 App、`multiplatform/remote-site-template` 或仓库其他代码。

## 1. 安全设计

- **API Key 零泄漏**：`API_KEY`、`ADMIN_TOKEN` 只通过 Worker Secrets 注入，不写进 `wrangler.toml`、源码、KV 或任何响应。错误信息在写入日志/KV 前会用 `[redacted]` 替换密钥。
- **公开接口与模型彻底分离**：`GET /api/v1/quotes/latest` 只读取 `quotes:latest`，代码路径中没有模型调用。测试会用「一调用 fetch 就失败」的假 fetch 断言公开接口不会请求模型。
- **后台口令**：`/admin/api/*` 只接受 `Authorization: Bearer <ADMIN_TOKEN>`；不接受 query 参数中的口令。比较时先对两侧做 SHA-256 再逐字节异或，避免长度和前缀时序泄漏。
- **管理页**：`/admin` 是 Worker 自带的静态控制台，口令只保存在当前页面的 JavaScript 变量里，不进入 URL、`localStorage`、`sessionStorage` 或 HTML；动态内容一律用 `textContent` 渲染。响应使用每次请求生成的 CSP nonce。
- **输出是外部输入**：模型输出和运营者手填内容都会校验七个桶、占位符、长度、重复、控制字符、URL 等，校验通过才写 KV。公开接口返回的 JSON 由服务端重新序列化，保证字段严格匹配契约。
- **缓存与刷量**：公开接口带 `ETag`、`Last-Modified` 和 60 秒缓存，客户端可用 `If-None-Match` 拿到 304。模型额度只能由 cron 或持有 `ADMIN_TOKEN` 的后台操作消耗；即使有人高频抓取公开接口，也不会触发模型请求。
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
| `config:prompt` | 运营者保存的 `systemPrompt` / `userPrompt` / `updatedAt` |
| `meta:last-run` | 最近一次生成的脱敏运行记录 |

`quotes:latest` 的 `version` 是**契约版本，固定为 `1`**，不是内容版本；内容新鲜度看 `updatedAt`（每次发布严格递增）和 `date`。后台手动 `PUT` 时，`version` 与 `updatedAt` 由服务端重写，只使用请求里的 `date`、`buckets` 与可选的 `expectedUpdatedAt`。

```json
{
  "version": 1,
  "date": "2026-12-11",
  "updatedAt": 1765468800000,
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

七个桶都必须存在且非空。生成时默认每桶请求 8 句，校验至少 5 句；手动发布每桶至少 1 句。与客户端一致，单句最多 24 个 UTF-16 代码单元，含标点和占位符。禁止换行、控制字符、零宽字符、网址、同桶重复，每句至少包含一个汉字。

占位符规则与客户端一致：

- `URGENT_DDL` 可以使用 `{ddlCount}`；
- `FINISHED_HEAVY_DAY` 可以使用 `{count}`；
- 其他桶不允许花括号占位符。

## 4. HTTP API

### 公开接口（无需口令，永远不会调用模型）

```http
GET /api/v1/quotes/latest
GET /api/v1/health
```

`GET /api/v1/quotes/latest` 成功时返回上面的契约 JSON，并带：

- `ETag`：内容哈希，支持 `If-None-Match` → `304`；
- `Cache-Control: public, max-age=60, s-maxage=60, stale-while-revalidate=300`；
- `Access-Control-Allow-Origin: *`（只读公开数据）；
- 未初始化或 KV 数据损坏时返回 `503` + `{"ok":false,"error":"quotes_unavailable"}`，不会临时调用模型补内容。

### 后台接口（必须带 `Authorization: Bearer <ADMIN_TOKEN>`）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/admin/api/state` | 当前日期、更新时间、句数、运行记录、脱敏配置 |
| `GET` | `/admin/api/quotes` | 线上最新完整 JSON |
| `PUT` | `/admin/api/quotes` | 手动发布：`{ date, buckets, expectedUpdatedAt? }` |
| `GET` | `/admin/api/draft` | 最近一次生成预览稿 |
| `POST` | `/admin/api/generate` | 生成：`{ publish?, date?, perBucket?, expectedUpdatedAt? }` |
| `POST` | `/admin/api/publish` | 发布预览稿：`{ draft: true, expectedUpdatedAt? }`，或直接传 `{ quotes, ... }` |
| `POST` | `/admin/api/rollback` | 回滚到 `quotes:previous` |
| `GET` | `/admin/api/prompt` | 当前提示词 + 内置默认值 |
| `PUT` | `/admin/api/prompt` | 保存提示词：`{ systemPrompt?, userPrompt? }` |
| `DELETE` | `/admin/api/prompt` | 删除自定义提示词，恢复内置 |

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
- 直接编辑完整 JSON 并校验发布。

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

在 `wrangler.toml` 增加：

```toml
routes = [
  { pattern = "flower.example.com", custom_domain = true }
]
```

改完重新 `npm run deploy`。不要把管理口令放进任何 URL。

## 6. 提示词与生成

- 内置提示词包含七个桶的场景说明、风格参考、安全约束和严格 JSON 结构。
- 运营者保存提示词后，**下一次**生成立即使用；不会自动重生成，避免保存文本时意外消耗额度。
- 支持占位符：`{{date}}`、`{{perBucket}}`。客户端契约里的 `{ddlCount}` / `{count}` 是单花括号，生成时原样保留。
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

改 cron 后重新 `npm run deploy`。

## 8. 本地开发与验证

需要 Node 24+（测试直接运行 TypeScript，依赖 Node 原生类型剥离）。

```powershell
npm install
npm test          # 31 项：契约校验、公开接口、后台鉴权、生成/回滚、密钥不泄漏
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
- **发布错了**：后台「回滚上一版」；回滚会生成新的 `updatedAt`，但 `version` 仍为 `1`。
- **两个运营者同时发布**：带 `expectedUpdatedAt` 会返回 `409`；刷新后重新发布。
- **公开接口 503**：说明 `quotes:latest` 不存在或校验失败。用 `GET /admin/api/quotes` 看错误，然后手动 `PUT` 或重新生成。
- **密钥轮换**：重新 `wrangler secret put API_KEY` / `ADMIN_TOKEN`，无需改代码；轮换 `ADMIN_TOKEN` 后旧口令立即失效。
- **KV 一致性**：KV 是最终一致的，发布后不同边缘节点可能有短暂延迟；公开接口还有 60 秒 HTTP 缓存。需要更强即时性时降低缓存时间或在客户端用 `updatedAt` 判断。

## 10. 客户端接入建议

客户端只需要：

```http
GET https://<worker-domain>/api/v1/quotes/latest
```

当前客户端地址为 https://flower-quotes-worker.zjgworkpsn.workers.dev/api/v1/quotes/latest 。客户端按本地日期每天最多尝试一次。自行部署时替换 `FlowerQuotes.kt` 的 `FLOWER_QUOTES_REMOTE_URL` 和 `wrangler.toml` 中的 KV ID。

1. 成功：按 `buckets` 渲染；保存响应头 `ETag`（可另存 `updatedAt` 作为业务版本），下次请求带 `If-None-Match: <ETag>`。
2. `304`：沿用本地内容。
3. `503` / 网络失败：沿用已有共享缓存，缺少的场景使用内置台词。客户端不触发共享池生成。
4. 不要尝试在客户端保存、读取或传递 `API_KEY` / `ADMIN_TOKEN`。公开接口没有任何写入口。

## 11. 已知边界

- 现有部署复用已绑定的 `FLOWER_KV`，无需重新创建。首次词库来自客户端内置台词，并非模型生成。
- DeepSeek Flash 使用非思考模式，线上已通过 `publish=false` 预览。切换模型后建议先生成预览，检查七个桶和文案长度，再发布。
- 未实现按用户个性化（方案 B）；本服务是全员共享池。
- Cloudflare KV 没有原子 CAS；`expectedUpdatedAt` 只能降低并发覆盖的概率，极端同时发布仍可能后写覆盖。重要发布建议在后台单人操作。
- 未实现多地区/多语言；日期固定按北京时间。
