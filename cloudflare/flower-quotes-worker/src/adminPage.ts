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
  --card: rgba(255, 255, 255, 0.82);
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
    --card: rgba(38, 34, 31, 0.86);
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
h1, h2 { margin: 0; letter-spacing: -0.02em; }
h1 { font-size: clamp(28px, 4vw, 44px); font-weight: 760; }
h2 { font-size: 19px; font-weight: 700; }
p { margin: 0; }
button, input, textarea { font: inherit; }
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
button.primary {
  background: var(--accent);
  border-color: transparent;
  color: var(--accent-ink);
  font-weight: 650;
}
button.danger { color: var(--bad); }
input, textarea {
  width: 100%;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: color-mix(in srgb, var(--card) 70%, transparent);
  color: var(--ink);
  padding: 10px 12px;
  outline: none;
}
input:focus, textarea:focus {
  border-color: color-mix(in srgb, var(--accent) 60%, var(--line));
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--accent) 18%, transparent);
}
textarea { resize: vertical; min-height: 130px; font-family: ui-monospace, SFMono-Regular, Consolas, "Liberation Mono", monospace; font-size: 13px; line-height: 1.55; }
textarea.tall { min-height: 340px; }
label { display: block; font-size: 12px; color: var(--muted); margin: 0 0 6px; font-weight: 600; letter-spacing: 0.04em; text-transform: uppercase; }
.labelText { display: block; font-size: 12px; color: var(--muted); margin: 0 0 6px; font-weight: 600; letter-spacing: 0.04em; text-transform: uppercase; }
label.checkline { display: flex; gap: 8px; align-items: center; text-transform: none; letter-spacing: 0; color: var(--ink); }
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
  max-width: 1180px;
  margin: 0 auto;
  padding: 48px 24px 24px;
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(300px, 390px);
  gap: 28px;
  align-items: end;
}
.eyebrow { color: var(--accent); font-size: 12px; font-weight: 700; letter-spacing: 0.14em; text-transform: uppercase; margin-bottom: 10px; }
.sub { color: var(--muted); margin-top: 12px; max-width: 620px; }
.conn { background: var(--card); border: 1px solid var(--line); border-radius: 22px; padding: 18px; box-shadow: var(--shadow); backdrop-filter: blur(18px); }
.row { display: flex; gap: 8px; align-items: center; }
.row input { min-width: 0; }
main { max-width: 1180px; margin: 0 auto; padding: 0 24px 64px; display: grid; gap: 18px; }
.card {
  background: var(--card);
  border: 1px solid var(--line);
  border-radius: 22px;
  padding: 22px;
  box-shadow: var(--shadow);
  backdrop-filter: blur(18px);
}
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
.actions { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 12px; }
.stack { display: grid; gap: 14px; }
.hidden { display: none !important; }
.footer { max-width: 1180px; margin: 0 auto; padding: 0 24px 48px; color: var(--muted); font-size: 12px; }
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
    <p class="sub">方案 A：全员共享每日台词。公开接口只读 KV，模型调用只发生在定时任务或这里的后台操作中。</p>
  </div>
  <div class="conn">
    <label for="token">管理口令</label>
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
      <div class="stat"><div class="k">总句数</div><div id="latestTotal" class="v">—</div></div>
      <div class="stat"><div class="k">最近生成</div><div id="lastRunStatus" class="v">—</div></div>
    </div>
    <div class="two">
      <div>
        <label>各桶句数</label>
        <pre id="latestCounts">连接后显示</pre>
      </div>
      <div>
        <label>运行配置</label>
        <pre id="configInfo">连接后显示</pre>
      </div>
    </div>
    <p id="latestError" class="status bad"></p>
    <p id="lastRunDetail" class="hint"></p>
  </section>

  <section id="promptCard" class="card hidden">
    <div class="cardHead">
      <h2>提示词</h2>
      <p>保存后，下一次生成（定时或手动）立即使用新提示词</p>
    </div>
    <div class="stack">
      <div>
        <label for="systemPrompt">System Prompt</label>
        <textarea id="systemPrompt" spellcheck="false"></textarea>
      </div>
      <div>
        <label for="userPrompt">User Prompt</label>
        <textarea id="userPrompt" spellcheck="false"></textarea>
      </div>
    </div>
    <p class="hint">可用占位符：<code>{{date}}</code>、<code>{{perBucket}}</code>。客户端契约中的 <code>{ddlCount}</code> 与 <code>{count}</code> 请原样保留。</p>
    <div class="actions">
      <button id="savePrompt" class="primary" type="button">保存提示词</button>
      <button id="resetPrompt" class="danger" type="button">恢复内置提示词</button>
      <button id="reloadPrompt" type="button">重新载入</button>
    </div>
    <p id="promptStatus" class="status"></p>
  </section>

  <section id="generateCard" class="card hidden">
    <div class="cardHead">
      <h2>生成预览</h2>
      <p>只有登录后台或定时任务会消耗模型额度；公开接口永远不会调用模型</p>
    </div>
    <div class="grid">
      <div><label for="genDate">日期</label><input id="genDate" type="date"></div>
      <div><label for="perBucket">每桶句数</label><input id="perBucket" type="number" min="5" max="20" step="1" value="8"></div>
      <div><span class="labelText">发布方式</span><label class="row checkline" for="publishNow"><input id="publishNow" type="checkbox"> 生成后直接发布（立即替换线上内容）</label></div>
    </div>
    <div class="actions">
      <button id="generate" class="primary" type="button">生成</button>
      <button id="publishDraft" type="button">发布当前预览稿</button>
      <button id="rollback" class="danger" type="button">回滚上一版</button>
    </div>
    <p id="generateStatus" class="status"></p>
    <pre id="generateResult" class="hidden"></pre>
  </section>

  <section id="manualCard" class="card hidden">
    <div class="cardHead">
      <h2>手动修改下发内容</h2>
      <p>直接编辑完整 JSON；发布前会按客户端契约校验</p>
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
  公开读取：<code>GET /api/v1/quotes/latest</code> · 健康检查：<code>GET /api/v1/health</code> · 本页不包含任何密钥
</div>
<script nonce="${nonce}">
(function () {
  "use strict";
  var token = "";
  var latestPayload = null;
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
  function setDisabled(value) {
    ["connect", "savePrompt", "resetPrompt", "reloadPrompt", "generate", "publishDraft", "rollback", "loadLatest", "loadDraft", "publishManual"].forEach(function (id) {
      var el = byId(id);
      if (el) el.disabled = value;
    });
  }
  function formatTime(ms) {
    if (typeof ms !== "number" || !isFinite(ms)) return "—";
    try {
      return new Date(ms).toLocaleString("zh-CN", { timeZone: "Asia/Shanghai", hour12: false });
    } catch (error) {
      return new Date(ms).toISOString();
    }
  }
  function countsText(counts) {
    if (!counts) return "—";
    var keys = Object.keys(counts);
    if (keys.length === 0) return "—";
    return keys.map(function (key) { return key + ": " + counts[key]; }).join("\\n");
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
    byId("overview").classList.remove("hidden");
    byId("promptCard").classList.remove("hidden");
    byId("generateCard").classList.remove("hidden");
    byId("manualCard").classList.remove("hidden");

    if (state.latest) {
      setText("latestDate", state.latest.date);
      setText("latestUpdated", formatTime(state.latest.updatedAt));
      setText("latestTotal", String(state.latest.totalQuotes));
      setText("latestCounts", countsText(state.latest.counts));
    } else {
      setText("latestDate", "尚未发布");
      setText("latestUpdated", "—");
      setText("latestTotal", "0");
      setText("latestCounts", "尚未发布");
    }
    if (state.lastRun) {
      setText("lastRunStatus", state.lastRun.ok ? "成功" : "失败");
      setText("lastRunDetail", "最近一次生成：" + state.lastRun.trigger + " · " + formatTime(Date.parse(state.lastRun.finishedAt)) + " · " + state.lastRun.durationMs + " ms" + (state.lastRun.totalQuotes ? " · " + state.lastRun.totalQuotes + " 句" : "") + (state.lastRun.error ? " · " + state.lastRun.error : ""));
    } else {
      setText("lastRunStatus", "—");
      setText("lastRunDetail", "还没有生成记录。");
    }
    setText("latestError", state.latestError || "");
    setText("configInfo", JSON.stringify(state.config, null, 2));
  }
  function fillPrompt(prompt) {
    byId("systemPrompt").value = prompt.systemPrompt || "";
    byId("userPrompt").value = prompt.userPrompt || "";
  }
  function fillManual(latest) {
    latestPayload = latest;
    if (!latest) {
      byId("manualJson").value = "";
      return;
    }
    byId("manualJson").value = JSON.stringify(latest, null, 2);
  }
  async function refreshState() {
    var state = await api("/admin/api/state");
    renderState(state);
  }
  async function loadPrompt() {
    var prompt = await api("/admin/api/prompt");
    fillPrompt(prompt.prompt);
    setStatus("promptStatus", prompt.isDefault ? "当前使用内置提示词。" : "已载入自定义提示词。", "warn");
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
      await Promise.all([refreshState(), loadPrompt(), loadLatest()]);
      setStatus("connStatus", "已连接。口令仅在本页内存中。", "ok");
      byId("genDate").value = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Shanghai" }).format(new Date());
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
          systemPrompt: byId("systemPrompt").value,
          userPrompt: byId("userPrompt").value
        }
      });
      setStatus("promptStatus", "提示词已保存，下一次生成生效。", "ok");
      await refreshState();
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
  async function generate() {
    if (busy) return;
    busy = true;
    setDisabled(true);
    setStatus("generateStatus", "生成中…（后台总预算约 27 秒，请勿关闭页面）", "warn");
    byId("generateResult").classList.add("hidden");
    try {
      var body = {
        publish: byId("publishNow").checked,
        date: byId("genDate").value,
        perBucket: Number(byId("perBucket").value) || 8
      };
      var response = await api("/admin/api/generate", { method: "POST", body: body });
      byId("generateResult").textContent = JSON.stringify(response, null, 2);
      byId("generateResult").classList.remove("hidden");
      setStatus("generateStatus", response.published ? "已生成并发布。" : "已生成预览稿，确认后再发布。", "ok");
      await refreshState();
      if (response.published) await loadLatest();
    } catch (error) {
      setStatus("generateStatus", errorText(error), "bad");
    } finally {
      busy = false;
      setDisabled(false);
    }
  }
  async function publishDraft() {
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
          expectedUpdatedAt: latestPayload ? latestPayload.updatedAt : undefined
        }
      });
      setStatus("generateStatus", "预览稿已发布。", "ok");
      await refreshState();
      await loadLatest();
    } catch (error) {
      setStatus("generateStatus", errorText(error), "bad");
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
      setStatus("generateStatus", errorText(error), "bad");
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
      payload.expectedUpdatedAt = latestPayload ? latestPayload.updatedAt : undefined;
      await api("/admin/api/quotes", { method: "PUT", body: payload });
      setStatus("manualStatus", "已发布。", "ok");
      await refreshState();
      await loadLatest();
    } catch (error) {
      setStatus("manualStatus", errorText(error), "bad");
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

  byId("connect").addEventListener("click", connect);
  byId("token").addEventListener("keydown", function (event) {
    if (event.key === "Enter") connect();
  });
  byId("savePrompt").addEventListener("click", savePrompt);
  byId("resetPrompt").addEventListener("click", resetPrompt);
  byId("reloadPrompt").addEventListener("click", reloadPrompt);
  byId("generate").addEventListener("click", generate);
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
