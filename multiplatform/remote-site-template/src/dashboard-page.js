// 私人 Site 的数据总览页面（GET /dashboard）。
// 页面本身不含任何数据：只调用拥有者接口 /api/v1/owner/dashboard，由 src/dashboard.js 用 agent-query.js 算好再渲染。
import { PAGE_STYLES } from "./page-style.js";
import { renderDashboard } from "./dashboard-view.js";
import { TEMPLATE_VERSION } from "./protocol.js";

const DASHBOARD_STYLES = `
#dashboard{display:grid;gap:20px;margin-top:20px}
.prov{border:1px solid #dce4dc;border-radius:12px;padding:14px 16px;margin:0 0 16px;background:#f7faf6}
.prov dl{grid-template-columns:96px 1fr;gap:8px 12px;font-size:14px;margin:0}
.src-list,.days,.day-items,.items,.files{list-style:none;margin:0;padding:0}
.src-list{display:grid;gap:6px;font-size:13px;margin-top:12px}
.src{display:grid;grid-template-columns:92px 1fr auto;gap:10px;align-items:baseline}
.src span{overflow-wrap:anywhere}
.src-failed{color:#8f3525}
.src-stale{color:#7a5a1e}
.state{border-radius:12px;padding:12px 14px;margin:12px 0 0;background:#eef3ee;display:grid;gap:6px;overflow-wrap:anywhere}
.state strong{font-weight:600}
.state-disabled{background:#f0f2ef;color:#617269}
.state-error,.state-no_snapshot,.state-schema_mismatch{background:#fff0eb;color:#8f3525}
.summary{margin:0 0 12px;font-size:14px;color:#617269}
.chips{display:flex;flex-wrap:wrap;gap:8px;margin:0 0 14px}
.chip{display:inline-flex;flex-wrap:wrap;gap:6px;align-items:baseline;border:1px solid #dce4dc;border-radius:999px;padding:6px 12px;font-size:13px}
.tag{display:inline-block;border-radius:999px;padding:2px 8px;font-size:12px;background:#e1eadf;color:#234c38;white-space:nowrap}
.tag-warn{background:#fdf1dc;color:#7a5a1e}
.tag-bad{background:#fff0eb;color:#8f3525}
.tag-ok{background:#e1f0e4;color:#1f5b3a}
.tag-today{background:#245e45;color:#fff}
.block{margin:0 0 18px}
.block h3{font-size:15px;margin:0 0 8px}
.days{display:grid;gap:8px}
.day{border:1px solid #e1e8df;border-radius:12px;padding:10px 12px}
.day-today{border-color:#38705a}
.day-head{display:flex;flex-wrap:wrap;gap:8px;align-items:baseline;font-weight:600;font-size:14px;margin-bottom:6px}
.day-items{display:grid;gap:6px}
.day-items li{display:flex;flex-wrap:wrap;gap:8px;align-items:baseline;font-size:14px}
.time{font-variant-numeric:tabular-nums;color:#617269}
.title,.item-title{overflow-wrap:anywhere}
.items{display:grid;gap:10px}
.item{border:1px solid #e1e8df;border-radius:12px;padding:12px 14px}
.item-head{display:flex;flex-wrap:wrap;gap:8px;align-items:baseline;margin-bottom:6px}
.item-title{font-weight:600}
.item-meta{font-size:14px;color:#617269;overflow-wrap:anywhere}
.item-extra{font-size:13px;color:#617269;margin-top:4px;overflow-wrap:anywhere}
.content{white-space:pre-wrap;overflow-wrap:anywhere;margin:8px 0 0}
details{margin-top:8px}
summary{cursor:pointer;min-height:32px;font-size:14px;color:#38705a}
.notes{margin:14px 0 0;padding-left:18px;font-size:13px;color:#617269;display:grid;gap:4px}
.files{font-size:13px;color:#617269}
@media(max-width:700px){.src{grid-template-columns:1fr;gap:2px}.prov dl{grid-template-columns:1fr;gap:4px}}
@media(prefers-color-scheme:dark){.prov{background:#182620;border-color:#35473a}.state{background:#1f2f26}.state-disabled{background:#1c2a22;color:#a6b7a6}.state-error,.state-no_snapshot,.state-schema_mismatch{background:#4a2d26;color:#f8bca9}.chip,.day,.item{border-color:#35473a}.day-today{border-color:#a9d3b4}.tag{background:#304632;color:#dcebdc}.tag-warn{background:#4a3f24;color:#f2d79b}.tag-bad{background:#4a2d26;color:#f8bca9}.tag-ok{background:#254532;color:#bfe3c9}.tag-today{background:#add6b7;color:#14251b}.src-failed{color:#f8bca9}.src-stale{color:#f2d79b}.summary,.item-meta,.item-extra,.notes,.files,.time{color:#a6b7a6}summary{color:#a9d3b4}}
`;

export const dashboardPage = `<!doctype html>
<html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="color-scheme" content="light dark"><title>交大自由行 · 数据总览</title>
<style>${PAGE_STYLES}${DASHBOARD_STYLES}</style><main><header><div><div class="brand">交大自由行 / REMOTE</div><h1>数据总览</h1><p class="muted">这里显示 App 已同步到本站的全部数据。每块都标注来源设备、数据源与更新时间；学校数据没同步成功时，时间仍是上一次成功同步的时间。</p></div><span class="pill">私人空间</span></header>
<nav class="page-nav" aria-label="页面导航"><a href="/" >设备与连接</a><a href="/dashboard" aria-current="page">数据总览</a></nav>
<p id="notice" role="status" aria-live="polite">正在读取快照…</p>
<div class="actions"><button id="reload" class="secondary">重新读取</button></div>
<div id="dashboard"></div>
<footer>版本 ${TEMPLATE_VERSION} · 北京时间 · 只显示已授权上云的数据；本页不保存学校账号、密码或令牌</footer></main>
<script type="module">
const renderDashboard = ${renderDashboard.toString()};
const $=id=>document.getElementById(id);
const time=epoch=>epoch==null?'尚无记录':new Date(epoch*1000).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai',hour12:false});
let loading=false,blocked=false;
async function load(){
  if(loading)return;loading=true;$('notice').textContent='正在读取快照…';
  try{
    const r=await fetch('/api/v1/owner/dashboard',{cache:'no-store'});
    let data;try{data=await r.json()}catch{const error=Error(r.status===401||r.status===403?'请登录本站后继续。':'Site 返回了无法识别的响应，请稍后重试。');error.status=r.status;throw error}
    if(!r.ok){const error=Error(data.error?.message||'暂时无法连接');error.status=r.status;error.code=data.error?.code;throw error}
    blocked=false;renderDashboard($('dashboard'),data);
    $('notice').textContent=data.snapshot?('已读取快照：序号 '+data.snapshot.sequence+'，接收 '+time(data.snapshot.receivedAt)+'。页面每 30 秒自动重读一次。'):'还没有快照；配对后在 App 里刷新并上传一次。';
  }catch(e){
    if(e.status===401||e.status===403)blocked=true;
    if(!$('dashboard').children.length)renderDashboard($('dashboard'),null);
    $('notice').textContent=e.message;
  }finally{loading=false}
}
$('reload').onclick=()=>{blocked=false;void load()};
setInterval(()=>{if(!blocked&&!document.hidden)void load()},30000);
document.addEventListener('visibilitychange',()=>{if(!blocked&&!document.hidden)void load()});
void load();
</script>
</html>`;
