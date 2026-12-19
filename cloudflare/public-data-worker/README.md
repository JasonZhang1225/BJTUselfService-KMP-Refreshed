# 公开数据源测试 Worker（仅隔离测试，不是生产后端）

面向「交大自由行」的**只读公开数据源**测试 Worker，仅用于本地/隔离 fixture 验证。**生产客户端默认读取的正式公有后端是 `cloudflare/flower-quotes-worker` 的 `GET /v3/public-data.json`**（同生产域名、独立 KV key `config:public-data`，由后台 `/admin/api/public-data` 校验发布）；生产构建绝不连接本测试 Worker 地址 `bjtu-public-data-test.zjgworkpsn.workers.dev`。本目录测试 Worker 只提供：

```http
GET /public-data/v1.json
```

- 配置源是 Git 中的 [`config/public-data.v1.json`](config/public-data.v1.json)，Worker 打包时按原始文本引入并**原样返回**；不读写 KV/R2/D1，没有后台、cron 或账户逻辑。
- 不修改、不部署生产 `flower-quotes-worker`，不占用其域名；本目录是独立测试 Worker `bjtu-public-data-test`（仅 `workers.dev` 测试地址）。生产使用的 V3 公开数据入口与后台管理见 [`cloudflare/flower-quotes-worker/`](../flower-quotes-worker/README.md)。
- 响应带短缓存 `Cache-Control: public, max-age=60, must-revalidate`、基于正文 SHA-256 的强 `ETag`，支持 `If-None-Match` → `304`。
- 支持 `GET`/`HEAD`/`OPTIONS`；其它方法 `405`，其它路径 `404`。
- 活动数据只允许 `id`、`announcement`、`startsAt`、`endsAt`、`priority`、`themeId`、`decorationId`；不下发任意 CSS、代码、远程图片或账户数据。时间必须带明确时区（如 `+08:00` 或 `Z`）。

## 本地运行与测试

需要 Node 24+；首次使用先安装开发依赖：

```powershell
cd cloudflare/public-data-worker
npm install
npm run typecheck
npm test
npm run dev -- --port 8787 --local
```

本地验证：

```powershell
$r = Invoke-WebRequest "http://127.0.0.1:8787/public-data/v1.json"
$r.StatusCode
$r.Headers["ETag"]
$r.Headers["Cache-Control"]
$r.Content

# 条件请求应返回 304
(Invoke-WebRequest "http://127.0.0.1:8787/public-data/v1.json" -Headers @{ "If-None-Match" = $r.Headers["ETag"] }).StatusCode
```

## 部署到测试地址

只有需要更新测试环境时才执行 `npm run deploy`；它只发布本目录的独立测试 Worker（`bjtu-public-data-test.zjgworkpsn.workers.dev`），不触碰生产 Worker、域名或 Sites 同步：

```powershell
cd cloudflare/public-data-worker
npm run deploy
Invoke-WebRequest "https://bjtu-public-data-test.zjgworkpsn.workers.dev/public-data/v1.json"
```

## 切换圣诞 / 长津湖主题测试配置

1. 编辑 [`config/public-data.v1.json`](config/public-data.v1.json)：调整 `activities` 的 `priority`、`startsAt`、`endsAt`（可只保留要测的活动），并递增 `updatedAt` / 更新 `revision`（客户端不会用更旧的 `updatedAt` 覆盖缓存）。
2. 本地 `npm run dev` 会热更新；测试地址用 `npm run deploy` 重新发布到同一测试 URL。
3. App 端在 设置 → 公开信息 → 刷新，或等待客户端 15 分钟刷新周期；不需要重装 App。

当前测试配置同时带圣诞（优先级 20，`snowflake`）与长津湖纪念（优先级 10，`snow_mountain`）两条重叠活动，日期覆盖 2026-12-18 至 2026-12-28（北京时间），用于验证按优先级只应用一套主题。
