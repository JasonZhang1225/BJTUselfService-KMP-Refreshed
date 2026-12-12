/**
 * A dependency-free operations console served by the worker itself.
 *
 * Security notes:
 * - The admin token is held only in a JavaScript variable in this page. It is
 *   never placed in a URL, localStorage, sessionStorage or rendered HTML.
 * - All dynamic values are written with textContent, never innerHTML.
 * - The response uses a per-request CSP nonce created by the caller.
 */
export function renderAdminPage(nonce: string): string {
  return `<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex, nofollow">
<title>小花台词池 · 运营后台</title>
<style nonce="${nonce}">
:root {
  color-scheme: light dark;
  --bg: #f6f3ee;
  --card: rgba(255, 255, 255, 0.84);
  --ink: #22201d;
  --muted: #746d64;
  --line: rgba(34, 32, 29, 0.12);
  --accent: #7d5a44;
  --accent-ink: #fffaf4;
  --ok: #2f6f4e;
  --bad: #a33c32;
  --warn: #8a641f;
  --shadow: 0 18px 50px rgba(56, 43, 31, 0.10);
}
@media (prefers-color-scheme: dark) {
  :root {
    --bg: #181614;
    --card: rgba(38, 34, 31, 0.88);
    --ink: #f2ece4;
    --muted: #b6aa9e;
    --line: rgba(242, 236, 228, 0.14);
    --accent: #d8b79e;
    --accent-ink: #241d18;
    --ok: #8fd3ad;
    --bad: #ff9d92;
    --warn: #e8c276;
    --shadow: 0 18px 50px rgba(0, 0, 0, 0.28);
  }
}
* { box-sizing: border-box; }
body {
  margin: 0;
  min-height: 100vh;
  background:
    radial-gradient(1100px 600px at 8% -10%, rgba(196, 160, 128, 0.20), transparent 60%),
    radial-gradient(900px 500px at 100% 0%, rgba(144, 170, 160, 0.16), transparent 55%),
    var(--bg);
  color: var(--ink);
  font: 15px/1.55 -apple-system, BlinkMacSystemFont, "Segoe UI", "PingFang SC", "Hiragino Sans GB", "Microsoft YaHei", sans-serif;
}
h1, h2, h3 { margin: 0; letter-spacing: -0.02em; }
h1 { font-size: clamp(28px, 4vw, 44px); font-weight: 760; }
h2 { font-size: 19px; font-weight: 700; }
h3 { font-size: 15px; font-weight: 700; }
p { margin: 0; }
button, input, textarea, select { font: inherit; }
button {
  border: 1px solid var(--line);
  background: color-mix(in srgb, var(--card) 84%, transparent);
  color: var(--ink);
  border-radius: 12px;
  padding: 9px 14px;
  cursor: pointer;
  transition: transform 120ms ease, background 120ms ease, border-color 120ms ease;
}
button:hover { border-color: color-mix(in srgb, var(--accent) 45%, var(--line)); }
button:active { transform: scale(0.975); }
button:disabled { opacity: 0.48; cursor: wait; transform: none; }
button.primary { background: var(--accent); border-color: transparent; color: var(--accent-ink); font-weight: 650; }
button.danger { color: var(--bad); }
input, textarea, select {
  width: 100%;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: color-mix(in srgb, var(--card) 70%, transparent);
  color: var(--ink);
  padding: 10px 12px;
  outline: none;
}
input:focus, textarea:focus, select:focus {
  border-color: color-mix(in srgb, var(--accent) 60%, var(--line));
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--accent) 18%, transparent);
}
textarea { resize: vertical; min-height: 130px; font-family: ui-monospace, SFMono-Regular, Consolas, "Liberation Mono", monospace; font-size: 13px; line-height: 1.55; }
textarea.tall { min-height: 340px; }
textarea.corpus { min-height: 180px; }
label.field { display: block; font-size: 12px; color: var(--muted); margin: 0 0 6px; font-weight: 600; letter-spacing: 0.04em; text-transform: uppercase; }
label.checkline { display: flex; gap: 8px; align-items: center; color: var(--ink); font-size: 14px; }
label.checkline input { width: auto; }
pre {
  margin: 0;
  padding: 14px;
  border-radius: 14px;
  background: color-mix(in srgb, var(--ink) 6%, transparent);
  border: 1px solid var(--line);
  overflow: auto;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  font: 12.5px/1.55 ui-monospace, SFMono-Regular, Consolas, "Liberation Mono", monospace;
}
.top {
  max-width: 1220px;
  margin: 0 auto;
  padding: 48px 24px 24px;
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(300px, 390px);
  gap: 28px;
  align-items: end;
}
.eyebrow { color: var(--accent); font-size: 12px; font-weight: 700; letter-spacing: 0.14em; text-transform: uppercase; margin-bottom: 10px; }
.sub { color: var(--muted); margin-top: 12px; max-width: 640px; }
.conn { background: var(--card); border: 1px solid var(--line); border-radius: 22px; padding: 18px; box-shadow: var(--shadow); }
.row { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
.row input { min-width: 0; }
main { max-width: 1220px; margin: 0 auto; padding: 0 24px 64px; display: grid; gap: 18px; }
.card { background: var(--card); border: 1px solid var(--line); border-radius: 22px; padding: 22px; box-shadow: var(--shadow); }
.cardHead { display: flex; justify-content: space-between; gap: 16px; align-items: baseline; flex-wrap: wrap; margin-bottom: 16px; }
.cardHead p { color: var(--muted); font-size: 13px; }
.grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(170px, 1fr)); gap: 12px; margin-bottom: 14px; }
.stat { border: 1px solid var(--line); border-radius: 16px; padding: 14px; background: color-mix(in srgb, var(--ink) 3%, transparent); }
.stat .k { color: var(--muted); font-size: 12px; margin-bottom: 6px; }
.stat .v { font-size: 18px; font-weight: 700; overflow-wrap: anywhere; }
.hint { color: var(--muted); font-size: 12px; margin-top: 8px; }
.status { font-size: 13px; margin-top: 8px; min-height: 20px; }
.status.ok { color: var(--ok); }
.status.bad { color: var(--bad); }
.status.warn { color: var(--warn); }
.two { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; }
.stack { display: grid; gap: 14px; }
.actions { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 12px; }
.hidden { display: none !important; }
.tabs { display: flex; gap: 8px; flex-wrap: wrap; }
.tab { border-radius: 999px; padding: 8px 16px; }
.tab.active { background: var(--accent); border-color: transparent; color: var(--accent-ink); font-weight: 650; }
.badge { display: inline-flex; align-items: center; gap: 6px; border-radius: 999px; padding: 2px 10px; font-size: 12px; background: color-mix(in srgb, var(--accent) 16%, transparent); color: var(--accent); }
.corpusItem { border: 1px solid var(--line); border-radius: 16px; padding: 14px; display: grid; gap: 10px; }
.corpusItem summary { cursor: pointer; font-weight: 650; }
.corpusItem .meta { color: var(--muted); font-size: 12px; }
.footer { max-width: 1220px; margin: 0 auto; padding: 0 24px 48px; color: var(--muted); font-size: 12px; }
.footer code { color: var(--ink); }
@media (max-width: 820px) {
  .top { grid-template-columns: 1fr; padding-top: 28px; }
  .two { grid-template-columns: 1fr; }
  .card { padding: 18px; }
}
</style>
</head>
<body>
<header class="top">
  <div>
    <p class="eyebrow">交大自由行 · Cloudflare Worker</p>
    <h1>小花台词池</h1>
    <p class="sub">协议 v2：每日按星期分流生成，未生成的分桶继承上一版；公开接口只读 KV，模型调用只发生在定时任务或这里的后台操作中。</p>
  </div>
  <div class="conn">
    <label class="field" for="token">管理口令</label>
    <div class="row">
      <input id="token" type="password" autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="ADMIN_TOKEN">
      <button id="connect" class="primary" type="button">连接</button>
    </div>
    <p id="connStatus" class="hint">口令只保存在当前页面内存，刷新后需重新输入。</p>
  </div>
</header>
<main>
  <section id="overview" class="card hidden">
    <div class="cardHead">
      <h2>当前状态</h2>
      <p>所有时间按北京时间显示</p>
    </div>
    <div class="grid">
      <div class="stat"><div class="k">上线日期</div><div id="latestDate" class="v">—</div></div>
      <div class="stat"><div class="k">最后更新</div><div id="latestUpdated" class="v">—</div></div>
      <div class="stat"><div class="k">revision</div><div id="latestRevision" class="v">—</div></div>
      <div class="stat"><div class="k">来源</div><div id="latestSource" class="v">—</div></div>
      <div class="stat"><div class="k">总句数</div><div id="latestTotal" class="v">—</div></div>
    </div>
    <div class="two">
      <div>
        <label class="field">今日语境</label>
        <pre id="contextInfo">连接后显示</pre>
      </div>
      <div>
        <label class="field">各桶句数 · 当前生效桶</label>
        <pre id="latestCounts">连接后显示</pre>
      </div>
    </div>
    <p id="latestError" class="status bad"></p>
    <p id="lastRunDetail" class="hint"></p>
  </section>

  <section id="tabsCard" class="card hidden">
    <div class="tabs">
      <button class="tab active" type="button" data-tab="prompt">提示词与时点</button>
      <button class="tab" type="button" data-tab="corpus">语料库</button>
      <button class="tab" type="button" data-tab="generate">生成与覆盖</button>
    </div>
  </section>

  <section id="promptPanel" class="card hidden">
    <div class="cardHead">
      <h2>提示词与时点</h2>
      <p>保存后，下一次生成（定时或手动）立即使用</p>
    </div>
    <div class="stack">
      <div class="two">
        <div>
          <label class="field" for="baseUrl">服务商 Base URL</label>
          <input id="baseUrl" spellcheck="false" placeholder="https://api.deepseek.com/v1">
        </div>
        <div>
          <label class="field" for="model">模型 ID</label>
          <input id="model" spellcheck="false" placeholder="deepseek-flash">
        </div>
      </div>
      <div>
        <label class="field" for="campusPhase">校历 / 时点标签（留空则只显示日期与节气）</label>
        <input id="campusPhase" spellcheck="false" placeholder="例如：第13教学周 · 临近期末">
      </div>
      <div>
        <label class="field">系统自动算出的今日语境</label>
        <pre id="contextPreview">连接后显示</pre>
      </div>
      <div>
        <label class="field" for="systemPrompt">System Prompt</label>
        <textarea id="systemPrompt" spellcheck="false"></textarea>
      </div>
      <div>
        <label class="field" for="userPrompt">额外风格 / User Prompt</label>
        <textarea id="userPrompt" spellcheck="false"></textarea>
      </div>
    </div>
    <p class="hint">可用占位符：<code>{{date}}</code>、<code>{{perBucket}}</code>、<code>{{context}}</code>、<code>{{corpus}}</code>。客户端契约中的 <code>{ddlCount}</code> 与 <code>{count}</code> 请原样保留。</p>
    <div class="actions">
      <button id="savePrompt" class="primary" type="button">保存提示词与时点</button>
      <button id="resetPrompt" class="danger" type="button">恢复内置提示词</button>
      <button id="reloadPrompt" type="button">重新载入</button>
      <button id="previewContext" type="button">按今日重算语境</button>
    </div>
    <p id="promptStatus" class="status"></p>
  </section>

  <section id="corpusPanel" class="card hidden">
    <div class="cardHead">
      <h2>语料库</h2>
      <p>整段/整篇粘贴歌词或文案；生成前自动清洗 LRC 时间轴、空行与噪声，不预分词</p>
    </div>
    <p id="corpusWarning" class="status warn"></p>
    <div id="corpusList" class="stack"></div>
    <div class="actions">
      <button id="addCorpus" type="button">新增语料</button>
      <button id="saveCorpus" class="primary" type="button">保存语料库</button>
      <button id="reloadCorpus" type="button">重新载入</button>
    </div>
    <p class="hint">生成时始终参考全部「启用且常驻」的语料，再从其余启用语料中随机抽 2–3 篇；总参考文本约 3000–3500 字，超出时按篇截取有效段落。</p>
    <p id="corpusStatus" class="status"></p>
  </section>

  <section id="generatePanel" class="card hidden">
    <div class="cardHead">
      <h2>生成与覆盖</h2>
      <p>按今日星期只生成当天桶，其余继承上一版；也可强制重生成全 7 桶</p>
    </div>
    <div class="grid">
      <div>
        <label class="field" for="genDate">日期</label>
        <input id="genDate" type="date">
      </div>
      <div>
        <label class="field" for="perBucket">每桶句数</label>
        <input id="perBucket" type="number" min="5" max="20" step="1" value="8">
      </div>
      <div>
        <label class="field" for="genScope">生成范围</label>
        <select id="genScope">
          <option value="today">按今日星期生成</option>
          <option value="all">全 7 桶生成</option>
        </select>
      </div>
      <div>
        <label class="field">发布方式</label>
        <label class="checkline" for="publishNow"><input id="publishNow" type="checkbox"> 生成后直接发布</label>
      </div>
    </div>
    <div class="actions">
      <button id="generate" class="primary" type="button">一键生成 / 预览</button>
      <button id="reloadDraftPreview" type="button">载入最新草稿预览</button>
      <button id="publishDraft" type="button" disabled>发布当前预览稿</button>
      <button id="rollback" class="danger" type="button">回滚上一版</button>
    </div>
    <p id="generateStatus" class="status"></p>
    <pre id="generateResult" class="hidden"></pre>
  </section>

  <section id="manualPanel" class="card hidden">
    <div class="cardHead">
      <h2>手动下发覆盖</h2>
      <p>直接编辑完整 JSON；发布前会按 v2 客户端契约校验，来源记为 manual_override</p>
    </div>
    <textarea id="manualJson" class="tall" spellcheck="false"></textarea>
    <div class="actions">
      <button id="loadLatest" type="button">载入线上最新</button>
      <button id="loadDraft" type="button">载入预览稿</button>
      <button id="publishManual" class="primary" type="button">校验并发布</button>
    </div>
    <p id="manualStatus" class="status"></p>
  </section>
</main>
<div class="footer">
  公开读取：<code>GET /v1/flower-quotes.json</code>（兼容 <code>/api/v1/quotes/latest</code>） · 健康检查：<code>GET /api/v1/health</code> · 本页不包含任何密钥
</div>
<script nonce="${nonce}">
(function () {
  "use strict";
  var token = "";
  var latestPayload = null;
  var displayedDraftRevision = null;
  var serverDraftRevision = null;
  var publishDraftBlocked = false;
  var busy = false;

  function byId(id) { return document.getElementById(id); }
  function setStatus(id, text, kind) {
    var el = byId(id);
    if (!el) return;
    el.textContent = text || "";
    el.className = "status" + (kind ? " " + kind : "");
  }
  function setText(id, text) {
    var el = byId(id);
    if (el) el.textContent = text;
  }
  function show(id, visible) {
    var el = byId(id);
    if (!el) return;
    if (visible) el.classList.remove("hidden");
    else el.classList.add("hidden");
  }
  function syncPublishDraftButton() {
    var btn = byId("publishDraft");
    if (!btn) return;
    var canPublish =
      Boolean(displayedDraftRevision) &&
      !publishDraftBlocked &&
      (serverDraftRevision === null || serverDraftRevision === displayedDraftRevision);
    btn.disabled = busy || !canPublish;
  }
  function setDisabled(value) {
    ["connect", "savePrompt", "resetPrompt", "reloadPrompt", "previewContext", "addCorpus", "saveCorpus", "reloadCorpus", "generate", "reloadDraftPreview", "rollback", "loadLatest", "loadDraft", "publishManual"].forEach(function (id) {
      var el = byId(id);
      if (el) el.disabled = value;
    });
    if (value) {
      var publishBtn = byId("publishDraft");
      if (publishBtn) publishBtn.disabled = true;
    } else {
      syncPublishDraftButton();
    }
  }
  function formatTime(ms) {
    if (typeof ms !== "number" || !isFinite(ms)) return "—";
    try {
      return new Date(ms).toLocaleString("zh-CN", { timeZone: "Asia/Shanghai", hour12: false });
    } catch (error) {
      return new Date(ms).toISOString();
    }
  }
  function sourceLabel(source) {
    return {
      ai_generated: "AI 每日生成",
      mixed_override: "AI 生成 + 旧桶继承",
      manual_override: "手动下发",
      worker_fallback: "官方默认词库"
    }[source] || source || "—";
  }
  function countsText(counts, active) {
    if (!counts) return "—";
    var keys = Object.keys(counts);
    if (keys.length === 0) return "—";
    return keys.map(function (key) {
      var mark = active && active.indexOf(key) >= 0 ? " · 新生成" : " · 继承";
      return key + ": " + counts[key] + mark;
    }).join("\\n");
  }
  function errorText(error) {
    var text = error && error.message ? error.message : String(error);
    if (error && error.data && error.data.details) {
      text += "\\n\\n" + JSON.stringify(error.data.details, null, 2);
    }
    return text;
  }
  async function api(path, options) {
    options = options || {};
    if (!token) throw new Error("请先输入管理口令");
    var headers = new Headers(options.headers || {});
    headers.set("Authorization", "Bearer " + token);
    var init = { method: options.method || "GET", headers: headers };
    if (options.body !== undefined) {
      headers.set("Content-Type", "application/json");
      init.body = JSON.stringify(options.body);
    }
    var response = await fetch(path, init);
    var text = await response.text();
    var data = null;
    try { data = text ? JSON.parse(text) : null; } catch (error) { data = null; }
    if (!response.ok) {
      var failure = new Error(data && data.message ? data.message : "HTTP " + response.status);
      failure.status = response.status;
      failure.data = data;
      throw failure;
    }
    return data;
  }
  async function optionalApi(path) {
    try {
      return await api(path);
    } catch (error) {
      if (error.status === 404) return null;
      throw error;
    }
  }
  function renderState(state) {
    show("overview", true);
    show("tabsCard", true);

    if (state.latest) {
      latestPayload = state.latest;
      setText("latestDate", state.latest.date);
      setText("latestUpdated", formatTime(state.latest.updatedAt));
      setText("latestRevision", state.latest.revision || "—");
      setText("latestSource", sourceLabel(state.latest.source));
      setText("latestTotal", String(state.latest.totalQuotes));
      setText("latestCounts", countsText(state.latest.counts, state.latest.activeBuckets));
    } else {
      latestPayload = null;
      setText("latestDate", "尚未发布");
      setText("latestUpdated", "—");
      setText("latestRevision", "—");
      setText("latestSource", "—");
      setText("latestTotal", "0");
      setText("latestCounts", "尚未发布");
    }
    // 绝不在未重新渲染最新草稿正文的情况下更新 displayedDraftRevision。
    serverDraftRevision = state.draft && state.draft.draftRevision ? state.draft.draftRevision : null;
    if (displayedDraftRevision && serverDraftRevision !== displayedDraftRevision) {
      publishDraftBlocked = true;
      setStatus("generateStatus", "草稿或线上已变更，请先加载最新草稿预览后再发布", "warn");
    }
    syncPublishDraftButton();
    if (state.context) {
      setText("contextInfo", state.context.contextLabel + "\\n" + state.context.promptText);
    }
    if (state.lastRun) {
      setText("lastRunDetail", "最近一次生成：" + state.lastRun.trigger + " · " + formatTime(Date.parse(state.lastRun.finishedAt)) + " · " + state.lastRun.durationMs + " ms" + (state.lastRun.totalQuotes ? " · " + state.lastRun.totalQuotes + " 句" : "") + (state.lastRun.error ? " · " + state.lastRun.error : ""));
    } else {
      setText("lastRunDetail", "还没有生成记录。");
    }
    setText("latestError", state.latestError || "");
  }
  function fillPrompt(prompt) {
    byId("baseUrl").value = prompt.baseUrl || "";
    byId("model").value = prompt.model || "";
    byId("campusPhase").value = prompt.campusPhase || "";
    byId("systemPrompt").value = prompt.systemPrompt || "";
    byId("userPrompt").value = prompt.userPrompt || "";
  }
  function fillManual(latest) {
    latestPayload = latest;
    byId("manualJson").value = latest ? JSON.stringify(latest, null, 2) : "";
  }
  async function refreshState() {
    var state = await api("/admin/api/state");
    renderState(state);
    if (!byId("genDate").value) {
      byId("genDate").value = state.context ? state.context.date : new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Shanghai" }).format(new Date());
    }
  }
  async function loadPrompt() {
    var prompt = await api("/admin/api/prompt");
    fillPrompt(prompt.prompt);
    setStatus("promptStatus", prompt.isDefault ? "当前使用内置提示词。" : "已载入自定义提示词。", "warn");
    await previewContext();
  }
  async function previewContext() {
    var date = byId("genDate").value;
    var phase = byId("campusPhase").value;
    var query = "/admin/api/context?campusPhase=" + encodeURIComponent(phase);
    if (date) query += "&date=" + encodeURIComponent(date);
    var context = await api(query);
    setText("contextPreview", context.contextLabel + "\\n\\n" + context.promptText);
  }
  async function loadLatest() {
    var response = await optionalApi("/admin/api/quotes");
    fillManual(response ? response.latest : null);
  }
  async function loadDraft() {
    var response = await optionalApi("/admin/api/draft");
    if (!response) {
      setStatus("manualStatus", "还没有可载入的预览稿。", "warn");
      return;
    }
    byId("manualJson").value = JSON.stringify(response.draft, null, 2);
    setStatus("manualStatus", "已载入预览稿；修改后点击「校验并发布」。", "ok");
  }
  function renderDraftPreview(draft, meta) {
    meta = meta || {};
    var summary = {
      revision: draft ? draft.revision : null,
      draftRevision: draft ? draft.draftRevision : null,
      source: draft ? draft.source : null,
      activeBuckets: meta.activeBuckets || (draft ? draft.activeBuckets : null),
      corpusUsed: meta.corpusUsed || (draft ? draft.corpusUsed : null),
      published: Boolean(meta.published),
      buckets: draft ? draft.buckets : null
    };
    byId("generateResult").textContent = JSON.stringify(summary, null, 2);
    show("generateResult", true);
    displayedDraftRevision = draft && draft.draftRevision ? draft.draftRevision : null;
    serverDraftRevision = displayedDraftRevision;
    publishDraftBlocked = false;
    syncPublishDraftButton();
  }
  async function reloadDraftPreview() {
    if (busy) return;
    busy = true;
    setDisabled(true);
    setStatus("generateStatus", "正在载入最新草稿预览…", "warn");
    try {
      var response = await optionalApi("/admin/api/draft");
      if (!response || !response.draft) {
        displayedDraftRevision = null;
        publishDraftBlocked = false;
        show("generateResult", false);
        setStatus("generateStatus", "服务端当前没有可预览的草稿。", "warn");
        await refreshState();
        return;
      }
      renderDraftPreview(response.draft, { published: false });
      await refreshState();
      setStatus("generateStatus", "已载入最新草稿预览，确认内容无误后再点击发布。", "ok");
    } catch (error) {
      setStatus("generateStatus", errorText(error), "bad");
    } finally {
      busy = false;
      setDisabled(false);
    }
  }
  function makeField(labelText, control) {
    var label = document.createElement("label");
    label.className = "field";
    label.textContent = labelText;
    label.appendChild(control);
    return label;
  }
  function makeInput(id, value, placeholder) {
    var input = document.createElement("input");
    input.id = id;
    input.value = value || "";
    if (placeholder) input.placeholder = placeholder;
    return input;
  }
  function makeTextarea(value, placeholder) {
    var area = document.createElement("textarea");
    area.className = "corpus";
    area.spellcheck = false;
    area.value = value || "";
    if (placeholder) area.placeholder = placeholder;
    return area;
  }
  function corpusRow(entry) {
    var details = document.createElement("details");
    details.className = "corpusItem";
    var summary = document.createElement("summary");
    summary.textContent = entry.name + (entry.enabled ? "" : "（已停用）") + (entry.pinned ? " · 常驻" : "");
    details.appendChild(summary);

    var meta = document.createElement("p");
    meta.className = "meta";
    meta.textContent = entry.note || "无备注";
    details.appendChild(meta);

    var nameInput = makeInput("", entry.name, "显示名称");
    var idInput = makeInput("", entry.id, "唯一 id");
    var noteInput = makeInput("", entry.note, "备注 / 气质标签");
    var enabled = document.createElement("input");
    enabled.type = "checkbox";
    enabled.checked = entry.enabled !== false;
    var pinned = document.createElement("input");
    pinned.type = "checkbox";
    pinned.checked = entry.pinned === true;

    var row = document.createElement("div");
    row.className = "two";
    row.appendChild(makeField("名称", nameInput));
    row.appendChild(makeField("ID", idInput));
    details.appendChild(row);
    details.appendChild(makeField("备注", noteInput));

    var checks = document.createElement("div");
    checks.className = "row";
    var enabledLabel = document.createElement("label");
    enabledLabel.className = "checkline";
    enabledLabel.appendChild(enabled);
    enabledLabel.appendChild(document.createTextNode(" 启用"));
    var pinnedLabel = document.createElement("label");
    pinnedLabel.className = "checkline";
    pinnedLabel.appendChild(pinned);
    pinnedLabel.appendChild(document.createTextNode(" 常驻"));
    var remove = document.createElement("button");
    remove.type = "button";
    remove.className = "danger";
    remove.textContent = "删除这条";
    remove.addEventListener("click", function () {
      details.remove();
    });
    checks.appendChild(enabledLabel);
    checks.appendChild(pinnedLabel);
    checks.appendChild(remove);
    details.appendChild(checks);

    var content = makeTextarea(entry.content, "直接粘贴整段歌词或文案，支持 [00:12.34] 时间轴");
    details.appendChild(makeField("正文", content));

    details.corpusData = function () {
      return {
        id: idInput.value.trim(),
        name: nameInput.value.trim(),
        enabled: enabled.checked,
        pinned: pinned.checked,
        note: noteInput.value.trim(),
        content: content.value
      };
    };
    return details;
  }
  function renderCorpus(entries) {
    var list = byId("corpusList");
    list.textContent = "";
    entries.forEach(function (entry) {
      list.appendChild(corpusRow(entry));
    });
  }
  function collectCorpus() {
    var list = byId("corpusList");
    var rows = Array.prototype.slice.call(list.children);
    return rows.map(function (row) { return row.corpusData(); });
  }
  async function loadCorpus() {
    var response = await api("/admin/api/corpus");
    renderCorpus(response.entries || []);
    setStatus("corpusWarning", response.warning || (response.isDefault ? "当前使用内置示例语料；保存后会写入 config:corpus。" : ""), "warn");
    setStatus("corpusStatus", "已载入 " + (response.entries || []).length + " 条语料。", "ok");
  }
  async function connect() {
    token = byId("token").value.trim();
    byId("token").value = "";
    if (!token) {
      setStatus("connStatus", "请输入管理口令。", "bad");
      return;
    }
    setDisabled(true);
    setStatus("connStatus", "连接中…", "warn");
    try {
      await Promise.all([refreshState(), loadPrompt(), loadLatest(), loadCorpus()]);
      setStatus("connStatus", "已连接。口令仅在本页内存中。", "ok");
      byId("genDate").value = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Shanghai" }).format(new Date());
      selectTab("prompt");
    } catch (error) {
      if (error.status === 401) token = "";
      setStatus("connStatus", errorText(error), "bad");
    } finally {
      setDisabled(false);
    }
  }
  async function savePrompt() {
    if (busy) return;
    busy = true;
    setDisabled(true);
    setStatus("promptStatus", "保存中…", "warn");
    try {
      await api("/admin/api/prompt", {
        method: "PUT",
        body: {
          baseUrl: byId("baseUrl").value,
          model: byId("model").value,
          campusPhase: byId("campusPhase").value,
          systemPrompt: byId("systemPrompt").value,
          userPrompt: byId("userPrompt").value
        }
      });
      setStatus("promptStatus", "提示词与时点已保存，下一次生成生效。", "ok");
      await refreshState();
      await previewContext();
    } catch (error) {
      setStatus("promptStatus", errorText(error), "bad");
    } finally {
      busy = false;
      setDisabled(false);
    }
  }
  async function resetPrompt() {
    if (!confirm("恢复内置提示词？当前自定义提示词会被删除。")) return;
    if (busy) return;
    busy = true;
    setDisabled(true);
    setStatus("promptStatus", "恢复中…", "warn");
    try {
      var response = await api("/admin/api/prompt", { method: "DELETE" });
      fillPrompt(response.prompt);
      setStatus("promptStatus", "已恢复内置提示词。", "ok");
      await refreshState();
    } catch (error) {
      setStatus("promptStatus", errorText(error), "bad");
    } finally {
      busy = false;
      setDisabled(false);
    }
  }
  async function saveCorpus() {
    if (busy) return;
    busy = true;
    setDisabled(true);
    setStatus("corpusStatus", "保存中…", "warn");
    try {
      var response = await api("/admin/api/corpus", { method: "PUT", body: { entries: collectCorpus() } });
      renderCorpus(response.entries || []);
      setStatus("corpusStatus", "已保存 " + (response.entries || []).length + " 条语料。", "ok");
      await refreshState();
    } catch (error) {
      setStatus("corpusStatus", errorText(error), "bad");
    } finally {
      busy = false;
      setDisabled(false);
    }
  }
  async function generate() {
    if (busy) return;
    busy = true;
    setDisabled(true);
    setStatus("generateStatus", "生成中…（后台总预算约 27 秒，请勿关闭页面）", "warn");
    show("generateResult", false);
    try {
      var publishNow = byId("publishNow").checked;
      var body = {
        scope: byId("genScope").value,
        publish: publishNow,
        date: byId("genDate").value,
        perBucket: Number(byId("perBucket").value) || 8
      };
      if (publishNow) {
        body.expectedUpdatedAt = latestPayload ? latestPayload.updatedAt : 0;
      }
      var response = await api("/admin/api/regenerate", {
        method: "POST",
        body: body
      });
      var payload = response.published || response.draft;
      var draftView = response.draft || payload;
      if (draftView) {
        renderDraftPreview(draftView, {
          activeBuckets: response.activeBuckets,
          corpusUsed: response.corpusUsed,
          published: Boolean(response.published)
        });
      }
      setStatus("generateStatus", response.published ? "已生成并发布。" : "已生成预览稿，确认后再发布。", "ok");
      await refreshState();
      if (response.published) await loadLatest();
    } catch (error) {
      if (error && error.status === 409) {
        publishDraftBlocked = true;
        setStatus("generateStatus", "草稿或线上已变更，请先加载最新草稿预览后再发布", "warn");
        await refreshState().catch(function () {});
        await loadLatest().catch(function () {});
      } else {
        setStatus("generateStatus", errorText(error), "bad");
      }
    } finally {
      busy = false;
      setDisabled(false);
    }
  }
  async function publishDraft() {
    if (!displayedDraftRevision || publishDraftBlocked) {
      syncPublishDraftButton();
      setStatus("generateStatus", "草稿或线上已变更，请先加载最新草稿预览后再发布", "warn");
      return;
    }
    if (!confirm("发布当前预览稿并替换线上内容？")) return;
    if (busy) return;
    busy = true;
    setDisabled(true);
    setStatus("generateStatus", "发布中…", "warn");
    try {
      await api("/admin/api/publish", {
        method: "POST",
        body: {
          draft: true,
          expectedDraftRevision: displayedDraftRevision,
          expectedUpdatedAt: latestPayload ? latestPayload.updatedAt : 0
        }
      });
      setStatus("generateStatus", "预览稿已发布。", "ok");
      await refreshState();
      await loadLatest();
    } catch (error) {
      if (error && error.status === 409) {
        publishDraftBlocked = true;
        setStatus("generateStatus", "草稿或线上已变更，请先加载最新草稿预览后再发布", "warn");
        await refreshState().catch(function () {});
        await loadLatest().catch(function () {});
      } else {
        setStatus("generateStatus", errorText(error), "bad");
      }
    } finally {
      busy = false;
      setDisabled(false);
    }
  }
  async function rollback() {
    if (!confirm("回滚到上一版？当前线上内容会成为新的上一版。")) return;
    if (busy) return;
    busy = true;
    setDisabled(true);
    setStatus("generateStatus", "回滚中…", "warn");
    try {
      await api("/admin/api/rollback", {
        method: "POST",
        body: { expectedUpdatedAt: latestPayload ? latestPayload.updatedAt : undefined }
      });
      setStatus("generateStatus", "已回滚上一版。", "ok");
      await refreshState();
      await loadLatest();
    } catch (error) {
      if (error && error.status === 409) {
        setStatus("generateStatus", "回滚冲突：" + errorText(error) + "（已自动刷新最新状态）", "warn");
        await refreshState().catch(function () {});
        await loadLatest().catch(function () {});
      } else {
        setStatus("generateStatus", errorText(error), "bad");
      }
    } finally {
      busy = false;
      setDisabled(false);
    }
  }
  async function publishManual() {
    var payload;
    try {
      payload = JSON.parse(byId("manualJson").value);
    } catch (error) {
      setStatus("manualStatus", "JSON 无法解析：" + error.message, "bad");
      return;
    }
    if (payload === null || typeof payload !== "object" || Array.isArray(payload)) {
      setStatus("manualStatus", "顶层必须是 JSON 对象。", "bad");
      return;
    }
    if (!confirm("按这份 JSON 发布并替换线上内容？")) return;
    if (busy) return;
    busy = true;
    setDisabled(true);
    setStatus("manualStatus", "校验并发布中…", "warn");
    try {
      payload.expectedUpdatedAt = latestPayload ? latestPayload.updatedAt : 0;
      await api("/admin/api/quotes", { method: "PUT", body: payload });
      setStatus("manualStatus", "已发布。", "ok");
      await refreshState();
      await loadLatest();
    } catch (error) {
      if (error && error.status === 409) {
        setStatus("manualStatus", "发布冲突：" + errorText(error) + "（已自动刷新最新状态）", "warn");
        await refreshState().catch(function () {});
        await loadLatest().catch(function () {});
      } else {
        setStatus("manualStatus", errorText(error), "bad");
      }
    } finally {
      busy = false;
      setDisabled(false);
    }
  }
  async function reloadPrompt() {
    try {
      await loadPrompt();
      setStatus("promptStatus", "已重新载入当前提示词。", "ok");
    } catch (error) {
      setStatus("promptStatus", errorText(error), "bad");
    }
  }

  function selectTab(name) {
    ["prompt", "corpus", "generate"].forEach(function (item) {
      var panel = byId(item + "Panel");
      if (panel) panel.classList.toggle("hidden", item !== name);
      var tab = document.querySelector('[data-tab="' + item + '"]');
      if (tab) tab.classList.toggle("active", item === name);
    });
    show("manualPanel", name === "generate");
  }

  byId("connect").addEventListener("click", connect);
  byId("token").addEventListener("keydown", function (event) {
    if (event.key === "Enter") connect();
  });
  Array.prototype.forEach.call(document.querySelectorAll("[data-tab]"), function (tab) {
    tab.addEventListener("click", function () { selectTab(tab.getAttribute("data-tab")); });
  });
  byId("savePrompt").addEventListener("click", savePrompt);
  byId("resetPrompt").addEventListener("click", resetPrompt);
  byId("reloadPrompt").addEventListener("click", reloadPrompt);
  var contextTimer = null;
  function scheduleContextPreview() {
    clearTimeout(contextTimer);
    contextTimer = setTimeout(function () {
      previewContext().catch(function (error) {
        setStatus("promptStatus", errorText(error), "bad");
      });
    }, 300);
  }
  byId("previewContext").addEventListener("click", function () {
    previewContext().catch(function (error) { setStatus("promptStatus", errorText(error), "bad"); });
  });
  byId("campusPhase").addEventListener("input", scheduleContextPreview);
  byId("genDate").addEventListener("change", scheduleContextPreview);
  byId("addCorpus").addEventListener("click", function () {
    var entry = { id: "corpus_" + Date.now(), name: "新语料", enabled: true, pinned: false, note: "", content: "" };
    byId("corpusList").appendChild(corpusRow(entry));
  });
  byId("saveCorpus").addEventListener("click", saveCorpus);
  byId("reloadCorpus").addEventListener("click", function () {
    loadCorpus().catch(function (error) { setStatus("corpusStatus", errorText(error), "bad"); });
  });
  byId("generate").addEventListener("click", generate);
  byId("reloadDraftPreview").addEventListener("click", reloadDraftPreview);
  byId("publishDraft").addEventListener("click", publishDraft);
  byId("rollback").addEventListener("click", rollback);
  byId("loadLatest").addEventListener("click", async function () {
    try {
      await loadLatest();
      setStatus("manualStatus", "已载入线上最新内容。", "ok");
    } catch (error) {
      setStatus("manualStatus", errorText(error), "bad");
    }
  });
  byId("loadDraft").addEventListener("click", async function () {
    try {
      await loadDraft();
    } catch (error) {
      setStatus("manualStatus", errorText(error), "bad");
    }
  });
  byId("publishManual").addEventListener("click", publishManual);
  byId("token").focus();
})();
</script>
</body>
</html>`;
}
