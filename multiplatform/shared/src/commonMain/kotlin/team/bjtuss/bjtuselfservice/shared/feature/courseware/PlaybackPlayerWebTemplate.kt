package team.bjtuss.bjtuselfservice.shared.feature.courseware

/**
 * 桌面浏览器播放器模板（对标 B 站桌面网页端的键鼠手感与视觉）。
 *
 * 架构与旧版一致：commonMain 生成零外部依赖的单文件 HTML，桌面端写到临时目录后交给系统浏览器，
 * 浏览器直连学校 HTTPS HLS，页面本身不发起任何网络请求（CSP `default-src 'none'`）。
 *
 * 与旧版的关键差异：
 * - Chromium 系浏览器（Windows 的 Edge/Chrome）不支持原生 HLS，因此页面在 Safari/WebKit 走原生
 *   `<video src>`（与旧版一致），其余浏览器用内联的 hls.js（MSE）兜底——`@@HLS_ENGINE@@` 占位符
 *   由 `playbackHlsEngineScript()` 在生成时替换，仓库内 `desktopMain/resources/playback/` 提供脚本。
 * - 控件为暗色影院布局：底部渐变控栏 + 顶部标题浮层，鼠标静止 2.5 秒自动隐藏（含指针）。
 * - 双路同步：主轨为时钟基准，副轨漂移 0.3 秒内平滑追齐、超过 2 秒直接跳齐；任意一路缓冲时
 *   暂停其余路，恢复后一起续播；同一时刻仅一路出声。
 * - 页面内可切换画面路数（上限 2 路），新加入的轨自动对齐主轨进度/倍速/播放状态。
 *
 * 模板以 `__大写占位符__` 注入数据（[team.bjtuss.bjtuselfservice.shared.feature.courseware.
 * buildPlaybackPlayerHtml] 负责转义），`@@HLS_ENGINE@@` 单独做字面量替换。
 * 键位表见页面内「?」帮助浮层；手感和同步参数来自 [PlaybackTuning]。
 */
internal val PLAYER_TEMPLATE = """
<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; media-src https:; style-src 'unsafe-inline'; script-src 'unsafe-inline'">
<meta name="referrer" content="no-referrer">
<title>__TITLE_HTML__</title>
<style>
  :root { color-scheme: dark; --accent: #00AEEC; }
  * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
  html, body { margin: 0; height: 100%; background: #000; overflow: hidden;
    font: 14px/1.4 -apple-system, BlinkMacSystemFont, "PingFang SC", "Microsoft YaHei", "Noto Sans CJK SC", sans-serif; }
  button { font: inherit; }
  button:focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
  #player { position: fixed; inset: 0; background: #000; color: #fff; user-select: none; -webkit-user-select: none; }
  #player.hide-ui { cursor: none; }
  .hidden { display: none !important; }

  #stage { position: absolute; inset: 0; display: flex; background: #000; }
  .pane { position: relative; flex: 1 1 0; min-width: 0; min-height: 0; overflow: hidden; background: #000; }
  .pane video { width: 100%; height: 100%; object-fit: contain; background: #000; display: block; }
  .pane-main { position: absolute; inset: 0; flex: none; }
  .pane-pip { position: absolute; flex: none; width: var(--pip-w, 30%); aspect-ratio: 16 / 9; z-index: 3;
    border-radius: 10px; overflow: hidden; box-shadow: 0 10px 34px rgba(0,0,0,.55); cursor: move; }
  .pip-tl { left: 18px; top: 18px; }
  .pip-tr { right: 18px; top: 18px; }
  .pip-bl { left: 18px; bottom: 104px; }
  .pip-br { right: 18px; bottom: 104px; }
  .pip-grip { display: none; position: absolute; right: 3px; bottom: 3px; width: 20px; height: 20px; cursor: nwse-resize; }
  .pane-pip .pip-grip { display: block; }
  .pip-grip::after { content: ""; position: absolute; right: 5px; bottom: 5px; width: 8px; height: 8px;
    border-right: 2px solid rgba(255,255,255,.75); border-bottom: 2px solid rgba(255,255,255,.75); }
  .pane-tag { position: absolute; right: 10px; top: 10px; padding: 2px 10px; border-radius: 12px; font-size: 12px;
    background: rgba(0,0,0,.55); color: #fff; pointer-events: none; z-index: 1; }
  .pane-pip .pane-tag { right: 8px; top: 8px; }
  .pane-spin { position: absolute; inset: 0; display: flex; align-items: center; justify-content: center; pointer-events: none; }
  .spin { width: 42px; height: 42px; border-radius: 50%; border: 3px solid rgba(255,255,255,.25); border-top-color: #fff;
    animation: spin 1s linear infinite; }
  @keyframes spin { to { transform: rotate(360deg); } }

  #divider { flex: 0 0 8px; position: relative; cursor: col-resize; z-index: 4; }
  #divider::after { content: ""; position: absolute; left: 3px; top: 50%; transform: translateY(-50%);
    width: 2px; height: 40px; border-radius: 2px; background: rgba(255,255,255,.35); }
  #divider:hover::after, #divider.dragging::after { background: rgba(255,255,255,.85); }

  #topbar { position: absolute; left: 0; right: 0; top: 0; z-index: 5; padding: 16px 18px 22px;
    background: linear-gradient(rgba(0,0,0,.55), transparent); pointer-events: none; transition: opacity .25s ease; }
  #player.hide-ui #topbar { opacity: 0; }
  #page-title { font-size: 16px; font-weight: 600; color: #fff; text-shadow: 0 1px 2px rgba(0,0,0,.6); }
  #page-subtitle { font-size: 13px; color: rgba(255,255,255,.72); margin-top: 2px; text-shadow: 0 1px 2px rgba(0,0,0,.6); }

  #hud-layer { position: absolute; inset: 0; z-index: 4; pointer-events: none; }
  .hud { position: absolute; left: 50%; top: 50%; transform: translate(-50%,-50%) scale(.82); opacity: 0;
    transition: opacity .18s ease, transform .18s ease; }
  .hud.show { opacity: 1; transform: translate(-50%,-50%) scale(1); }
  #hud-center { width: 74px; height: 74px; border-radius: 50%; background: rgba(0,0,0,.5);
    display: flex; align-items: center; justify-content: center; color: #fff; }
  #hud-center svg { width: 42px; height: 42px; }
  .hud-pill { display: flex; align-items: center; gap: 8px; background: rgba(0,0,0,.62); color: #fff;
    border-radius: 20px; padding: 9px 20px; font-size: 14px; white-space: nowrap; }
  .hud-pill svg { width: 18px; height: 18px; }

  #boost-pill { position: absolute; top: 20px; left: 50%; transform: translate(-50%,-10px); z-index: 6;
    display: flex; align-items: center; gap: 7px; background: rgba(0,0,0,.6); color: #fff;
    border-radius: 22px; padding: 8px 18px; font-size: 14px; opacity: 0; pointer-events: none;
    transition: opacity .2s ease, transform .2s ease; }
  #boost-pill.show { opacity: 1; transform: translate(-50%,0); }
  .boost-rate-label { color: var(--accent); font-weight: 600; }
  .boost-arrows { color: var(--accent); letter-spacing: 2px; animation: boostPulse 1s ease-in-out infinite; }
  @keyframes boostPulse { 50% { opacity: .3; } }

  #spinner { position: absolute; left: 50%; top: 50%; transform: translate(-50%,-50%); z-index: 4; pointer-events: none; }

  #controls { position: absolute; left: 0; right: 0; bottom: 0; z-index: 5; padding: 26px 16px 10px;
    background: linear-gradient(transparent, rgba(0,0,0,.5) 30%, rgba(0,0,0,.82));
    transition: opacity .25s ease; }
  #player.hide-ui #controls { opacity: 0; pointer-events: none; }

  #progress { position: relative; height: 16px; cursor: pointer; touch-action: none; }
  #progress-rail { position: absolute; left: 0; right: 0; top: 50%; height: 3px; transform: translateY(-50%);
    background: rgba(255,255,255,.22); border-radius: 3px; transition: height .15s ease; }
  #progress:hover #progress-rail, #progress.dragging #progress-rail { height: 5px; }
  #buffered { position: absolute; left: 0; top: 0; bottom: 0; width: 0; background: rgba(255,255,255,.32); border-radius: 3px; }
  #played { position: absolute; left: 0; top: 0; bottom: 0; width: 0; background: #fff; border-radius: 3px; }
  #progress:hover #played, #progress.dragging #played { background: var(--accent); }
  #play-dot { position: absolute; top: 50%; width: 12px; height: 12px; border-radius: 50%; background: #fff;
    transform: translate(-50%,-50%) scale(0); transition: transform .15s ease; box-shadow: 0 0 4px rgba(0,0,0,.65); }
  #progress:hover #play-dot, #progress.dragging #play-dot { transform: translate(-50%,-50%) scale(1); }
  #progress-bubble { position: absolute; bottom: 20px; transform: translateX(-50%); background: rgba(0,0,0,.78);
    color: #fff; font-size: 12px; padding: 3px 9px; border-radius: 6px; white-space: nowrap; pointer-events: none;
    font-variant-numeric: tabular-nums; }

  #ctl-row { display: flex; align-items: center; gap: 4px; margin-top: 6px; }
  #time { font-variant-numeric: tabular-nums; color: #eee; font-size: 13px; margin-left: 6px; white-space: nowrap; }
  #ctl-right { margin-left: auto; display: flex; align-items: center; gap: 2px; }
  .ctl-btn { width: 36px; height: 36px; border: 0; background: transparent; color: #fff; border-radius: 9px;
    cursor: pointer; display: inline-flex; align-items: center; justify-content: center; padding: 0; }
  .ctl-btn:hover, .ctl-btn.active { background: rgba(255,255,255,.16); }
  .ctl-btn svg { width: 22px; height: 22px; display: block; }
  .ctl-text { width: auto; padding: 0 10px; font-size: 13px; font-weight: 600; white-space: nowrap; }
  #volume-wrap { display: flex; align-items: center; position: relative; }
  #volume-pop { position: absolute; bottom: 44px; left: 50%; transform: translateX(-50%);
    background: rgba(20,20,24,.94); border-radius: 10px; padding: 10px 6px; }
  #volume-slider { width: 4px; height: 74px; background: rgba(255,255,255,.28); border-radius: 2px;
    position: relative; cursor: pointer; touch-action: none; }
  #volume-fill { position: absolute; left: 0; bottom: 0; width: 100%; height: 100%; background: #fff; border-radius: 2px; }
  #volume-dot { position: absolute; left: 50%; width: 10px; height: 10px; border-radius: 50%; background: #fff;
    transform: translate(-50%,50%); box-shadow: 0 0 4px rgba(0,0,0,.6); }

  #drawer-scrim { position: absolute; inset: 0; z-index: 7; background: rgba(0,0,0,.38);
    opacity: 0; pointer-events: none; transition: opacity .22s ease; }
  #drawer-scrim.open { opacity: 1; pointer-events: auto; }
  #more-drawer { position: absolute; top: 0; right: 0; bottom: 0; z-index: 8; width: clamp(300px, 32vw, 320px);
    display: flex; flex-direction: column; color: #fff;
    background: rgba(13,13,18,.93); backdrop-filter: blur(18px); -webkit-backdrop-filter: blur(18px);
    border-left: 1px solid rgba(255,255,255,.12); box-shadow: -18px 0 50px rgba(0,0,0,.45);
    transform: translateX(100%); transition: transform .22s ease;
    pointer-events: none;
    padding-top: env(safe-area-inset-top); padding-right: env(safe-area-inset-right);
    padding-bottom: env(safe-area-inset-bottom); }
  #more-drawer.open { transform: translateX(0); pointer-events: auto; }
  .drawer-head { display: flex; align-items: center; justify-content: space-between;
    padding: 14px 10px 4px 18px; flex: 0 0 auto; }
  .drawer-title { font-size: 16px; font-weight: 600; }
  #drawer-close { width: 34px; height: 34px; border-radius: 17px; border: 0; background: transparent;
    color: #fff; font-size: 22px; line-height: 1; padding: 0;
    display: inline-flex; align-items: center; justify-content: center; }
  #drawer-close:hover { background: rgba(255,255,255,.16); }
  #more-scroll { flex: 1 1 auto; min-height: 0; overflow-y: auto; overscroll-behavior: contain;
    padding: 4px 16px 18px; }
  .drawer-group { padding: 10px 0 2px; }
  .group-title { margin: 0 2px 7px; font-size: 12px; color: rgba(255,255,255,.5); }
  .cap-row { display: flex; gap: 6px; }
  .cap-row + .cap-row { margin-top: 6px; }
  .cap { flex: 1 1 0; min-width: 0; height: 34px; padding: 0 8px; border-radius: 17px;
    border: 1px solid rgba(255,255,255,.12); background: rgba(255,255,255,.07); color: #fff;
    font-size: 13px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .cap:hover { background: rgba(255,255,255,.14); }
  .cap.active { background: rgba(0,174,236,.22); border-color: var(--accent); color: var(--accent); }
  .cap:disabled { opacity: .38; cursor: not-allowed; }
  .drawer-entry { width: 100%; display: flex; align-items: center; justify-content: space-between;
    margin-top: 14px; height: 44px; padding: 0 14px; border: 0; border-radius: 12px;
    background: rgba(255,255,255,.08); color: #fff; font-size: 14px; }
  .drawer-entry:hover { background: rgba(255,255,255,.14); }
  .drawer-entry .chev { color: rgba(255,255,255,.65); font-size: 20px; line-height: 1; }

  #menu-root .menu { position: absolute; right: 14px; bottom: 92px; z-index: 7; background: rgba(24,24,28,.95);
    border-radius: 12px; padding: 6px; min-width: 176px; max-height: min(62vh, 440px); overflow: auto;
    box-shadow: 0 10px 36px rgba(0,0,0,.55); }
  .menu-title { padding: 8px 12px 4px; font-size: 12px; color: rgba(255,255,255,.5); }
  .menu-item { display: flex; align-items: center; gap: 8px; padding: 8px 12px; border-radius: 8px;
    color: #fff; font-size: 14px; cursor: pointer; white-space: nowrap; }
  .menu-item:hover { background: rgba(255,255,255,.1); }
  .menu-item .mi-check { width: 16px; color: var(--accent); font-weight: 600; }
  .menu-item.disabled { opacity: .4; cursor: not-allowed; }
  .menu-sep { height: 1px; background: rgba(255,255,255,.12); margin: 6px 8px; }

  #toast { position: absolute; left: 50%; bottom: 108px; transform: translate(-50%,8px); z-index: 8;
    background: rgba(0,0,0,.66); color: #fff; border-radius: 18px; padding: 7px 18px; font-size: 13px;
    opacity: 0; transition: opacity .2s ease, transform .2s ease; pointer-events: none; white-space: nowrap; }
  #toast.show { opacity: 1; transform: translate(-50%,0); }

  #keys-help { position: absolute; inset: 0; z-index: 9; background: rgba(0,0,0,.62);
    display: flex; align-items: center; justify-content: center; }
  #keys-help .card { background: rgba(24,24,28,.97); border-radius: 14px; padding: 20px 24px; max-width: 430px;
    box-shadow: 0 12px 40px rgba(0,0,0,.6); }
  #keys-help h2 { margin: 0 0 12px; font-size: 15px; font-weight: 600; }
  .kh-row { display: flex; gap: 16px; padding: 4px 0; font-size: 13px; color: rgba(255,255,255,.85); }
  .kh-key { flex: 0 0 96px; color: #fff; font-weight: 600; }

  @media (prefers-reduced-motion: reduce) {
    *, *::before, *::after { transition: none !important; animation: none !important; }
  }
</style>
</head>
<body>
<main id="player">
  <div id="stage"></div>
  <div id="topbar">
    <div id="page-title"></div>
    <div id="page-subtitle"></div>
  </div>
  <div id="hud-layer">
    <div id="hud-center" class="hud" aria-live="polite"></div>
    <div id="hud-seek" class="hud hud-pill" aria-live="polite"></div>
    <div id="hud-volume" class="hud hud-pill" aria-live="polite"></div>
    <div id="hud-rate" class="hud hud-pill" aria-live="polite"></div>
  </div>
  <div id="boost-pill"><span class="boost-rate-label"></span><span>倍速播放中</span><span class="boost-arrows">››</span></div>
  <div id="spinner" class="hidden"><div class="spin"></div></div>
  <div id="controls">
    <div id="progress" role="slider" aria-label="播放进度" aria-valuemin="0" aria-valuemax="1000" aria-valuenow="0">
      <div id="progress-rail">
        <div id="buffered"></div>
        <div id="played"></div>
        <div id="play-dot"></div>
      </div>
      <div id="progress-bubble" class="hidden"></div>
    </div>
    <div id="ctl-row">
      <button id="play-btn" class="ctl-btn" aria-label="播放"></button>
      <span id="time">00:00 / 00:00</span>
      <div id="ctl-right">
        <div id="volume-wrap">
          <button id="mute-btn" class="ctl-btn" aria-label="静音"></button>
          <div id="volume-pop" class="hidden">
            <div id="volume-slider">
              <div id="volume-fill"></div>
              <div id="volume-dot"></div>
            </div>
          </div>
        </div>
        <button id="rate-btn" class="ctl-btn ctl-text" aria-label="倍速">1.0×</button>
        <button id="more-btn" class="ctl-btn" aria-label="更多" style="font-size:20px;line-height:1">⋮</button>
        <button id="fs-btn" class="ctl-btn" aria-label="全屏"></button>
      </div>
    </div>
  </div>
  <div id="drawer-scrim"></div>
  <aside id="more-drawer" aria-label="更多" aria-hidden="true" inert>
    <div class="drawer-head">
      <span class="drawer-title">更多</span>
      <button id="drawer-close" aria-label="关闭更多">×</button>
    </div>
    <div id="more-scroll">
      <section class="drawer-group">
        <div class="group-title">画面</div>
        <div class="cap-row" id="layout-caps"></div>
        <div class="cap-row" id="ratio-caps"></div>
        <div class="cap-row" id="stream-caps"></div>
        <div class="cap-row" id="pip-row"></div>
      </section>
      <section class="drawer-group">
        <div class="group-title">声音</div>
        <div class="cap-row" id="audio-caps"></div>
      </section>
      <section class="drawer-group">
        <div class="group-title">长按倍速</div>
        <div class="cap-row" id="boost-caps"></div>
      </section>
      <button id="keys-entry" class="drawer-entry">快捷键说明<span class="chev">›</span></button>
    </div>
  </aside>
  <div id="menu-root"></div>
  <div id="toast" aria-live="polite"></div>
  <div id="keys-help" class="hidden">
    <div class="card" role="dialog" aria-label="快捷键说明">
      <h2>快捷键</h2>
      <div class="kh-row"><span class="kh-key">单击画面</span><span>播放 / 暂停</span></div>
      <div class="kh-row"><span class="kh-key">双击画面</span><span>进入 / 退出全屏</span></div>
      <div class="kh-row"><span class="kh-key">Space</span><span>播放 / 暂停</span></div>
      <div class="kh-row"><span class="kh-key">← / →</span><span>快退 / 快进 5 秒（长按 → 倍速播放，松手恢复）</span></div>
      <div class="kh-row"><span class="kh-key">↑ / ↓</span><span>音量增减</span></div>
      <div class="kh-row"><span class="kh-key">M</span><span>静音 / 取消静音</span></div>
      <div class="kh-row"><span class="kh-key">F</span><span>进入 / 退出全屏</span></div>
      <div class="kh-row"><span class="kh-key">Esc</span><span>退出全屏 / 关闭弹层</span></div>
      <div class="kh-row"><span class="kh-key">?</span><span>显示 / 隐藏本说明</span></div>
    </div>
  </div>
</main>
<script>
@@HLS_ENGINE@@
</script>
<script>
(function () {
'use strict';

var DATA = __STREAMS__;
var CFG = __CONFIG__;

var hasHls = typeof window.Hls === 'object' && window.Hls !== null &&
  typeof window.Hls.isSupported === 'function' && window.Hls.isSupported();

function $(id) { return document.getElementById(id); }
function clamp(v, a, b) { return v < a ? a : v > b ? b : v; }
function fmt(t, forceHours) {
  if (!isFinite(t) || t < 0) t = 0;
  t = Math.floor(t);
  var h = Math.floor(t / 3600), m = Math.floor((t % 3600) / 60), s = t % 60;
  var mm = (m < 10 ? '0' : '') + m, ss = (s < 10 ? '0' : '') + s;
  return (h > 0 || forceHours) ? h + ':' + mm + ':' + ss : mm + ':' + ss;
}
function rateLabel(r) {
  var v = Math.round(r * 100) / 100;
  return (v % 1 === 0 ? v.toFixed(1) : String(v)) + '×';
}
/** 长按加速档位与手机端一致：整数不补小数，`1.5×` / `2×` / `3×`。 */
function boostLabel(r) {
  var v = Math.round(r * 100) / 100;
  return (v % 1 === 0 ? v.toFixed(0) : String(v)) + '×';
}
function readPref(key, fallback) {
  try { var v = window.localStorage.getItem('bjtu-playback-' + key); return v === null ? fallback : v; }
  catch (err) { return fallback; }
}
function writePref(key, value) {
  try { window.localStorage.setItem('bjtu-playback-' + key, String(value)); } catch (err) {}
}

var ICONS = {
  play: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M8 5.2v13.6L19 12z" fill="currentColor"/></svg>',
  pause: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M7 5h3.4v14H7zM13.6 5H17v14h-3.6z" fill="currentColor"/></svg>',
  replay: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5V1L7 6l5 5V7a5 5 0 1 1-5 5H5a7 7 0 1 0 7-7z" fill="currentColor"/></svg>',
  volumeHigh: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 9v6h4l5 4V5L8 9z" fill="currentColor"/><path d="M16 8.2a4.5 4.5 0 0 1 0 7.6v-1.9a2.8 2.8 0 0 0 0-3.8z" fill="currentColor"/><path d="M17.5 5.4a7 7 0 0 1 0 13.2v-1.9a5.2 5.2 0 0 0 0-9.4z" fill="currentColor"/></svg>',
  volumeLow: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 9v6h4l5 4V5L8 9z" fill="currentColor"/><path d="M16 8.2a4.5 4.5 0 0 1 0 7.6v-1.9a2.8 2.8 0 0 0 0-3.8z" fill="currentColor"/></svg>',
  volumeMute: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 9v6h4l5 4V5L8 9z" fill="currentColor"/><path d="M16.6 9.4l1.4-1.4 1.4 1.4L20.8 8l1.4 1.4-1.4 1.4 1.4 1.4-1.4 1.4-1.4-1.4-1.4 1.4-1.4-1.4 1.4-1.4z" fill="currentColor"/></svg>',
  pip: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M19 11h-8v6h8z" fill="currentColor"/><path d="M3 5h18v14H3zm2 2v10h14V7z" fill="currentColor"/></svg>',
  fullscreen: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 4h6v2H6v4H4zm10 0h6v6h-2V6h-4zM4 14h2v4h4v2H4zm14 0h2v6h-6v-2h4z" fill="currentColor"/></svg>',
  fullscreenExit: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M10 4v6H4V8h4V4zm4 0h2v4h4v2h-6zM4 14h6v6H8v-4H4zm10 0h6v2h-4v4h-2z" fill="currentColor"/></svg>'
};

var player = $('player'), stage = $('stage'), topbar = $('topbar');
var hudCenter = $('hud-center'), hudSeekEl = $('hud-seek'), hudVolumeEl = $('hud-volume'), hudRateEl = $('hud-rate');
var boostPill = $('boost-pill'), boostRateLabel = boostPill.querySelector('.boost-rate-label');
var spinnerEl = $('spinner'), controlsEl = $('controls'), menuRoot = $('menu-root');
var toastEl = $('toast'), keysHelpEl = $('keys-help');
var progress = $('progress'), bufferedEl = $('buffered'), playedEl = $('played'), playDot = $('play-dot');
var progressBubble = $('progress-bubble');
var playBtn = $('play-btn'), timeEl = $('time'), muteBtn = $('mute-btn'), volumeWrap = $('volume-wrap');
var volumePop = $('volume-pop'), volumeSlider = $('volume-slider'), volumeFill = $('volume-fill'), volumeDot = $('volume-dot');
var rateBtn = $('rate-btn'), moreBtn = $('more-btn'), fsBtn = $('fs-btn');
var moreDrawerEl = $('more-drawer'), drawerScrim = $('drawer-scrim'), drawerClose = $('drawer-close');
var layoutCaps = $('layout-caps'), ratioCaps = $('ratio-caps'), streamCaps = $('stream-caps');
var pipRow = $('pip-row'), audioCaps = $('audio-caps'), boostCaps = $('boost-caps'), keysEntry = $('keys-entry');
pageTitle();
function pageTitle() {
  $('page-title').textContent = __TITLE__;
  $('page-subtitle').textContent = __SUBTITLE__;
}

var streams = DATA.map(function (d) {
  return { label: String(d.label), url: String(d.url), active: !!d.active,
    el: null, pane: null, tag: null, spin: null, hls: null, attached: false, buffering: false };
});
var swapped = false;
var intendedPlaying = false;
var normalRate = clamp(parseFloat(readPref('rate', '1')) || 1, 0.05, 4);
if (CFG.rates.indexOf(normalRate) < 0) normalRate = 1;
var boostRate = clamp(parseFloat(readPref('boost', String(CFG.defaultBoost))) || CFG.defaultBoost, 0.05, 4);
if (CFG.boostRates.indexOf(boostRate) < 0) boostRate = CFG.defaultBoost;
var boosting = false;
var volumeParsed = parseFloat(readPref('volume', '1'));
var volume = clamp(isNaN(volumeParsed) ? 1 : volumeParsed, 0, 1);
var userMuted = false;
var audioIdx = -1;
var layout = 'both';
var split = 0.5;
var pipCorner = 'br';
var pipW = 0.3;
var hideTimer = 0;
var dragKind = null;
var singleClickTimer = 0;
var seekHud = { total: 0, dir: 0, at: 0, timer: 0 };
var menuOpen = null;
var drawerOpen = false;
var leftHold = { timer: 0, interval: 0 };
var rightHold = { timer: 0 };
var volumeHideTimer = 0;
var toastTimer = 0;
var hudTimers = {};

streams.forEach(function (s, i) {
  var pane = document.createElement('div');
  pane.className = 'pane';
  var v = document.createElement('video');
  v.setAttribute('playsinline', '');
  v.setAttribute('webkit-playsinline', '');
  v.preload = 'auto';
  v.muted = true;
  pane.appendChild(v);
  var tag = document.createElement('div');
  tag.className = 'pane-tag';
  tag.textContent = s.label;
  pane.appendChild(tag);
  var spin = document.createElement('div');
  spin.className = 'pane-spin hidden';
  spin.appendChild(document.createElement('div')).className = 'spin';
  pane.appendChild(spin);
  var grip = document.createElement('div');
  grip.className = 'pip-grip';
  pane.appendChild(grip);
  stage.appendChild(pane);
  s.el = v; s.pane = pane; s.tag = tag; s.spin = spin;
  bindVideoEvents(s, i);
});
var divider = document.createElement('div');
divider.id = 'divider';
divider.className = 'hidden';
// 中缝要插在第一路与第二路之间，flex 布局才会把两路隔开。
stage.insertBefore(divider, streams.length > 1 ? streams[1].pane : null);

function activeIndices() {
  var out = [];
  streams.forEach(function (s, i) { if (s.active) out.push(i); });
  return out;
}
function masterIndex() {
  var act = activeIndices();
  if (!act.length) return -1;
  return (swapped && act.length > 1) ? act[1] : act[0];
}
function masterVideo() {
  var mi = masterIndex();
  return mi < 0 ? null : streams[mi].el;
}
function effectiveRate() { return boosting ? boostRate : normalRate; }
function anyBuffering() {
  return streams.some(function (s) { return s.active && s.buffering; });
}

function bindVideoEvents(s, i) {
  s.el.addEventListener('waiting', function () { markBuffering(i, true); });
  s.el.addEventListener('canplay', function () { markBuffering(i, false); });
  s.el.addEventListener('playing', function () { markBuffering(i, false); });
  s.el.addEventListener('error', function () { markBuffering(i, false); toast(s.label + '加载失败，请检查网络'); });
  ['enterpictureinpicture', 'leavepictureinpicture', 'webkitpresentationmodechanged'].forEach(function (name) {
    s.el.addEventListener(name, function () { renderDrawer(); });
  });
  s.el.addEventListener('ended', function () {
    if (i === masterIndex()) {
      intendedPlaying = false;
      pauseAll();
      syncButton();
      hudBig('replay');
      showControlsNow();
    }
  });
}

function attach(s) {
  if (s.attached) return;
  s.attached = true;
  var v = s.el;
  var native = '';
  try { native = v.canPlayType('application/vnd.apple.mpegurl'); } catch (err) { native = ''; }
  if (native) { v.src = s.url; return; }
  if (hasHls) {
    try {
      var hls = new window.Hls({ maxBufferLength: 30, backBufferLength: 30 });
      hls.on(window.Hls.Events.ERROR, function (event, data) {
        if (data && data.fatal) toast(s.label + '加载失败，请检查网络');
      });
      hls.loadSource(s.url);
      hls.attachMedia(v);
      s.hls = hls;
      return;
    } catch (err) { /* 落回原生兜底 */ }
  }
  v.src = s.url;
}

function detach(s) {
  if (s.hls) { try { s.hls.destroy(); } catch (err) {} s.hls = null; }
  s.el.pause();
  s.el.removeAttribute('src');
  try { s.el.load(); } catch (err) {}
  s.attached = false;
  s.buffering = false;
}

function markBuffering(i, on) {
  var s = streams[i];
  if (!s.active || s.buffering === on) return;
  s.buffering = on;
  s.spin.classList.toggle('hidden', !on);
  updateSpinner();
  if (on) {
    if (intendedPlaying) {
      activeIndices().forEach(function (x) { if (x !== i) streams[x].el.pause(); });
    }
  } else if (intendedPlaying && !anyBuffering()) {
    playAll();
  }
}

function updateSpinner() {
  spinnerEl.classList.toggle('hidden', !(anyBuffering() && intendedPlaying));
}

function playOne(v) {
  var p = v.play();
  if (p && p.catch) p.catch(function () { /* 播放被浏览器策略拦截时保持暂停态，等待再次点击 */ });
}
function playAll() {
  activeIndices().forEach(function (i) { playOne(streams[i].el); });
}
function pauseAll() {
  activeIndices().forEach(function (i) { streams[i].el.pause(); });
}
function togglePlay() {
  intendedPlaying = !intendedPlaying;
  if (intendedPlaying) playAll(); else pauseAll();
  hudBig(intendedPlaying ? 'play' : 'pause');
  syncButton();
  showControlsNow();
}
function syncButton() {
  playBtn.innerHTML = intendedPlaying ? ICONS.pause : ICONS.play;
  playBtn.setAttribute('aria-label', intendedPlaying ? '暂停' : '播放');
}

function applyAudio() {
  if (audioIdx < 0 || !streams[audioIdx].active) audioIdx = masterIndex();
  activeIndices().forEach(function (i) {
    streams[i].el.muted = userMuted || (i !== audioIdx);
  });
}
function applyVolume() {
  activeIndices().forEach(function (i) { streams[i].el.volume = volume; });
  applyAudio();
}
function setVolume(v) {
  volume = clamp(v, 0, 1);
  if (volume > 0) userMuted = false;
  applyVolume();
  writePref('volume', volume.toFixed(3));
  hudVolume();
  updateVolumeUI();
}
function changeVolume(delta) { setVolume(volume + delta); }
function toggleMute() {
  userMuted = !userMuted;
  applyAudio();
  updateVolumeUI();
  toast(userMuted ? '静音' : '取消静音');
}
function updateVolumeUI() {
  var silent = userMuted || volume <= 0;
  muteBtn.innerHTML = silent ? ICONS.volumeMute : volume < 0.5 ? ICONS.volumeLow : ICONS.volumeHigh;
  muteBtn.setAttribute('aria-label', silent ? '取消静音' : '静音');
  volumeFill.style.height = (volume * 100) + '%';
  volumeDot.style.bottom = (volume * 100) + '%';
  volumeDot.style.display = silent ? 'none' : 'block';
}

function applyRate() {
  var r = effectiveRate();
  activeIndices().forEach(function (i) { streams[i].el.playbackRate = r; });
}
function setNormalRate(r) {
  if (CFG.rates.indexOf(r) < 0) return;
  normalRate = r;
  writePref('rate', String(r));
  if (!boosting) applyRate();
  updateRateButton();
  hudRate('已切换至 ' + rateLabel(r));
}
function setBoostRate(r) {
  if (CFG.boostRates.indexOf(r) < 0) return;
  boostRate = r;
  writePref('boost', String(r));
  if (boosting) applyRate();
  renderDrawer();
}
function updateRateButton() {
  rateBtn.textContent = rateLabel(normalRate);
  rateBtn.setAttribute('aria-label', '倍速 ' + rateLabel(normalRate));
}
function startBoost() {
  if (boosting) return;
  boosting = true;
  applyRate();
  boostRateLabel.textContent = boostLabel(boostRate);
  boostPill.classList.add('show');
}
function endBoost() {
  if (!boosting) return;
  boosting = false;
  applyRate();
  boostPill.classList.remove('show');
  hudRate('已恢复 ' + rateLabel(normalRate));
}

function seekAll(t) {
  var mi = masterIndex();
  if (mi < 0) return;
  var m = streams[mi].el;
  var dur = isFinite(m.duration) ? m.duration : 0;
  t = dur > 0 ? clamp(t, 0, dur) : Math.max(0, t);
  activeIndices().forEach(function (i) {
    var v = streams[i].el;
    var vd = isFinite(v.duration) ? v.duration : 0;
    v.currentTime = vd > 0 ? Math.min(t, Math.max(0, vd - 0.5)) : t;
  });
}
function seekBy(delta) {
  var m = masterVideo();
  if (!m) return;
  seekAll(m.currentTime + delta);
}

function driftCheck() {
  var mi = masterIndex();
  if (mi < 0 || !intendedPlaying || anyBuffering()) return;
  var m = streams[mi].el;
  if (!isFinite(m.duration) || m.duration <= 0) return;
  activeIndices().forEach(function (i) {
    if (i === mi) return;
    var v = streams[i].el;
    if (m.seeking || v.seeking || v.readyState < 3) return;
    if (!isFinite(v.duration) || v.duration <= 0) return;
    var d = v.currentTime - m.currentTime;
    var r = effectiveRate();
    if (Math.abs(d) <= CFG.drift) {
      if (v.playbackRate !== r) v.playbackRate = r;
      return;
    }
    if (Math.abs(d) > CFG.driftSnap) {
      v.currentTime = clamp(m.currentTime, 0, Math.max(0, v.duration - 0.5));
      v.playbackRate = r;
      return;
    }
    var factor = clamp(1 - d * 0.33, 0.75, 1.25);
    v.playbackRate = clamp(r * factor, 0.0625, 16);
  });
}

function toggleStream(i) {
  var s = streams[i];
  if (!s.active) {
    if (activeIndices().length >= CFG.maxActive) {
      toast('最多同时播放 ' + CFG.maxActive + ' 路画面，请先取消一路');
      return;
    }
    s.active = true;
    syncNewStream(i);
  } else {
    if (activeIndices().length <= 1) {
      toast('至少保留一路画面');
      return;
    }
    if (typeof document.pictureInPictureElement !== 'undefined' && document.pictureInPictureElement === s.el) {
      try { document.exitPictureInPicture(); } catch (err) {}
    }
    s.active = false;
    detach(s);
    if (swapped && activeIndices().length < 2) swapped = false;
  }
  applyAudio();
  applyLayout();
  updateSpinner();
  renderDrawer();
}

/** 新加入的轨必须立刻对齐主轨：进度、倍速、音量与播放状态。 */
function syncNewStream(i) {
  var s = streams[i];
  attach(s);
  var m = masterVideo();
  var v = s.el;
  if (m && isFinite(m.duration) && m.duration > 0) {
    v.currentTime = clamp(m.currentTime, 0, Math.max(0, m.duration - 0.5));
  }
  v.playbackRate = effectiveRate();
  v.volume = volume;
  applyAudio();
  if (intendedPlaying) playOne(v);
}

function swapMaster() {
  if (activeIndices().length < 2) return;
  swapped = !swapped;
  if (layout === 'slave') layout = 'master';
  applyLayout();
  toast('已互换主副画面');
  renderDrawer();
}

function applyLayout() {
  var act = activeIndices();
  var mi = masterIndex();
  var eff = act.length >= 2 ? layout : 'master';
  stage.className = 'layout-' + eff;
  streams.forEach(function (s, i) {
    var pane = s.pane;
    pane.classList.remove('pane-main', 'pane-pip', 'pip-tl', 'pip-tr', 'pip-bl', 'pip-br');
    pane.classList.toggle('hidden', act.indexOf(i) < 0 ||
      (act.length >= 2 && ((layout === 'master' && i !== mi) || (layout === 'slave' && i === mi))));
    pane.style.flexBasis = '';
    pane.style.setProperty('--pip-w', Math.round(pipW * 100) + '%');
  });
  var both = act.length >= 2 && layout === 'both';
  divider.classList.toggle('hidden', !both);
  if (both) {
    var left = Math.round(split * 10000) / 100;
    streams[act[0]].pane.style.flexBasis = left + '%';
    streams[act[1]].pane.style.flexBasis = (100 - left) + '%';
  }
  if (act.length >= 2 && layout === 'pip') {
    streams.forEach(function (s, i) {
      if (act.indexOf(i) < 0) return;
      if (i === mi) s.pane.classList.add('pane-main');
      else s.pane.classList.add('pane-pip', 'pip-' + pipCorner);
    });
  }
  renderDrawer();
}

function onTimeUpdate() {
  var mi = masterIndex();
  if (mi < 0) return;
  var m = streams[mi].el;
  var d = isFinite(m.duration) ? m.duration : 0;
  if (dragKind !== 'progress') {
    var p = d > 0 ? clamp(m.currentTime / d, 0, 1) : 0;
    playedEl.style.width = (p * 100) + '%';
    playDot.style.left = (p * 100) + '%';
    var text = fmt(m.currentTime, d >= 3600) + ' / ' + fmt(d, d >= 3600);
    timeEl.textContent = text;
    progress.setAttribute('aria-valuenow', String(Math.round(p * 1000)));
    progress.setAttribute('aria-valuetext', text);
  }
  var buf = m.buffered;
  if (buf && buf.length && d > 0) {
    bufferedEl.style.width = (clamp(buf.end(buf.length - 1) / d, 0, 1) * 100) + '%';
  }
}

function hudBig(kind) {
  hudCenter.innerHTML = ICONS[kind] || ICONS.play;
  flashHud(hudCenter, 500);
}
function hudSeek(dir, seconds) {
  var now = Date.now();
  if (now - seekHud.at < 700 && seekHud.dir === dir) seekHud.total += seconds;
  else { seekHud.total = seconds; seekHud.dir = dir; }
  seekHud.at = now;
  hudSeekEl.textContent = (dir > 0 ? '快进 ' : '快退 ') + seekHud.total + ' 秒';
  flashHud(hudSeekEl, 700);
}
function hudVolume() {
  hudVolumeEl.innerHTML = '';
  var icon = document.createElement('span');
  icon.innerHTML = (userMuted || volume <= 0) ? ICONS.volumeMute : volume < 0.5 ? ICONS.volumeLow : ICONS.volumeHigh;
  var text = document.createElement('span');
  text.textContent = (userMuted ? '静音 · 音量 ' : '音量 ') + Math.round(volume * 100) + '%';
  hudVolumeEl.appendChild(icon);
  hudVolumeEl.appendChild(text);
  flashHud(hudVolumeEl, 800);
}
function hudRate(text) {
  hudRateEl.textContent = text;
  flashHud(hudRateEl, 900);
}
function flashHud(el, ms) {
  el.classList.remove('show');
  void el.offsetWidth;
  el.classList.add('show');
  clearTimeout(hudTimers[el.id]);
  hudTimers[el.id] = setTimeout(function () { el.classList.remove('show'); }, ms);
}
function toast(text) {
  toastEl.textContent = text;
  toastEl.classList.add('show');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(function () { toastEl.classList.remove('show'); }, 1800);
}

function showControlsNow() {
  player.classList.remove('hide-ui');
  scheduleHide();
}
function scheduleHide() {
  clearTimeout(hideTimer);
  hideTimer = setTimeout(tryHide, CFG.autoHide * 1000);
}
function tryHide() {
  if (!intendedPlaying) return;
  if (menuOpen || drawerOpen || dragKind) return;
  closeMenus();
  player.classList.add('hide-ui');
}

function menuTitle(menu, text) {
  var it = document.createElement('div');
  it.className = 'menu-title';
  it.textContent = text;
  menu.appendChild(it);
}
function menuItem(menu, label, opts) {
  var it = document.createElement('div');
  it.className = 'menu-item';
  it.setAttribute('role', opts.radio ? 'menuitemradio' : 'menuitemcheckbox');
  it.setAttribute('aria-checked', opts.checked ? 'true' : 'false');
  var check = document.createElement('span');
  check.className = 'mi-check';
  check.textContent = opts.checked ? '✓' : '';
  var text = document.createElement('span');
  text.textContent = label;
  it.appendChild(check);
  it.appendChild(text);
  it.onclick = function () { opts.onTap(); closeMenus(); };
  menu.appendChild(it);
}
function openMenu(name, build) {
  closeMenus();
  closeDrawer();
  var menu = document.createElement('div');
  menu.className = 'menu';
  menu.setAttribute('role', 'menu');
  build(menu);
  menuRoot.appendChild(menu);
  menuOpen = name;
}
function closeMenus() {
  if (!menuOpen) return;
  menuRoot.innerHTML = '';
  menuOpen = null;
}
function buildRateMenu(menu) {
  menuTitle(menu, '倍速');
  CFG.rates.forEach(function (r) {
    menuItem(menu, rateLabel(r), { checked: r === normalRate, radio: true, onTap: function () { setNormalRate(r); } });
  });
}

function capButton(label, active, onTap, disabled) {
  var b = document.createElement('button');
  b.type = 'button';
  b.className = 'cap' + (active ? ' active' : '');
  b.textContent = label;
  b.disabled = !!disabled;
  if (!disabled) b.onclick = function () { onTap(); };
  return b;
}

function pipSupported() {
  return (typeof document.pictureInPictureEnabled === 'boolean' && document.pictureInPictureEnabled) ||
    (typeof HTMLVideoElement !== 'undefined' &&
      typeof HTMLVideoElement.prototype.webkitSetPresentationMode === 'function');
}
function pipActive() {
  var act = activeIndices();
  if (act.length !== 1) return false;
  var v = streams[act[0]].el;
  return (typeof document.pictureInPictureElement !== 'undefined' && document.pictureInPictureElement === v) ||
    v.webkitPresentationMode === 'picture-in-picture';
}

/**
 * 「更多」抽屉：所有选项都用单行横向胶囊。布局模式与比例/主副互换分两行，
 * 避免 6 个胶囊挤在一行；其余分组各一行。每次状态变化后整块重建，保证选中态同步。
 */
function renderDrawer() {
  if (!drawerOpen) return;
  var act = activeIndices();
  var two = act.length >= 2;

  layoutCaps.innerHTML = '';
  layoutCaps.appendChild(capButton('并排', layout === 'both', function () {
    layout = 'both'; applyLayout();
  }, !two));
  layoutCaps.appendChild(capButton('画中画', layout === 'pip', function () {
    layout = 'pip'; applyLayout();
  }, !two));
  layoutCaps.appendChild(capButton('仅主画面', layout === 'master', function () {
    layout = 'master'; applyLayout();
  }, !two));

  ratioCaps.innerHTML = '';
  ratioCaps.appendChild(capButton('5:5', layout === 'both' && split < 0.6, function () {
    layout = 'both'; split = 0.5; applyLayout();
  }, !two));
  ratioCaps.appendChild(capButton('7:3', layout === 'both' && split >= 0.6, function () {
    layout = 'both'; split = 0.7; applyLayout();
  }, !two));
  ratioCaps.appendChild(capButton('主副互换', false, function () {
    swapMaster();
  }, !two));

  streamCaps.innerHTML = '';
  streams.forEach(function (s, i) {
    streamCaps.appendChild(capButton(s.label, s.active, function () {
      toggleStream(i);
    }, false));
  });

  pipRow.innerHTML = '';
  if (act.length === 1 && pipSupported()) {
    pipRow.appendChild(capButton('系统画中画', pipActive(), function () {
      togglePip();
    }, false));
  }

  audioCaps.innerHTML = '';
  act.forEach(function (i) {
    audioCaps.appendChild(capButton(streams[i].label, i === audioIdx, function () {
      audioIdx = i;
      applyAudio();
      updateVolumeUI();
      renderDrawer();
    }, false));
  });

  boostCaps.innerHTML = '';
  CFG.boostRates.forEach(function (r) {
    boostCaps.appendChild(capButton(boostLabel(r), r === boostRate, function () {
      setBoostRate(r);
    }, false));
  });
}

function openDrawer() {
  if (drawerOpen) return;
  closeMenus();
  drawerOpen = true;
  moreDrawerEl.classList.add('open');
  moreDrawerEl.setAttribute('aria-hidden', 'false');
  moreDrawerEl.removeAttribute('inert');
  drawerScrim.classList.add('open');
  renderDrawer();
  showControlsNow();
}
function closeDrawer() {
  if (!drawerOpen) return;
  drawerOpen = false;
  moreDrawerEl.classList.remove('open');
  moreDrawerEl.setAttribute('aria-hidden', 'true');
  moreDrawerEl.setAttribute('inert', '');
  drawerScrim.classList.remove('open');
  scheduleHide();
}
function toggleDrawer() {
  if (drawerOpen) closeDrawer(); else openDrawer();
}

function fullscreenElement() {
  return document.fullscreenElement || document.webkitFullscreenElement;
}
function toggleFullscreen() {
  try {
    if (fullscreenElement()) {
      (document.exitFullscreen || document.webkitExitFullscreen).call(document);
      return;
    }
    var req = player.requestFullscreen || player.webkitRequestFullscreen;
    if (!req) { toast('此浏览器暂不支持全屏，请使用 Safari、Chrome 或 Edge'); return; }
    var r = req.call(player);
    if (r && r.catch) r.catch(function () { toast('无法进入全屏，请再点一次全屏按钮'); });
  } catch (err) {
    toast('无法进入全屏，请再点一次全屏按钮');
  }
}
function syncFullscreen() {
  var active = !!fullscreenElement();
  player.classList.toggle('fullscreen', active);
  fsBtn.innerHTML = active ? ICONS.fullscreenExit : ICONS.fullscreen;
  fsBtn.setAttribute('aria-label', active ? '退出全屏' : '全屏');
  showControlsNow();
}

function togglePip() {
  var act = activeIndices();
  if (act.length !== 1) return;
  var v = streams[act[0]].el;
  try {
    if (typeof document.pictureInPictureElement !== 'undefined' && document.pictureInPictureElement) {
      document.exitPictureInPicture();
      setTimeout(renderDrawer, 0);
      return;
    }
    if (typeof v.webkitSetPresentationMode === 'function' && v.webkitPresentationMode === 'picture-in-picture') {
      v.webkitSetPresentationMode('inline');
      setTimeout(renderDrawer, 0);
      return;
    }
    if (typeof v.requestPictureInPicture === 'function') {
      var r = v.requestPictureInPicture();
      if (r && r.catch) r.catch(function () { toast('画中画不可用'); });
      setTimeout(renderDrawer, 0);
      return;
    }
    if (typeof v.webkitSetPresentationMode === 'function') {
      v.webkitSetPresentationMode('picture-in-picture');
      setTimeout(renderDrawer, 0);
      return;
    }
    toast('当前浏览器不支持画中画');
  } catch (err) {
    toast('当前浏览器不支持画中画');
  }
}

function progressFraction(e) {
  var rect = progress.getBoundingClientRect();
  return clamp((e.clientX - rect.left) / Math.max(1, rect.width), 0, 1);
}
function previewSeek(e) {
  var m = masterVideo();
  if (!m) return;
  var d = isFinite(m.duration) ? m.duration : 0;
  var p = progressFraction(e);
  progress.classList.add('dragging');
  playedEl.style.width = (p * 100) + '%';
  playDot.style.left = (p * 100) + '%';
  progressBubble.classList.remove('hidden');
  progressBubble.textContent = fmt(p * d, d >= 3600);
  progressBubble.style.left = clamp(p * 100, 3, 97) + '%';
}
function bindProgress() {
  progress.addEventListener('pointerdown', function (e) {
    if (e.button !== undefined && e.button !== 0) return;
    dragKind = 'progress';
    try { progress.setPointerCapture(e.pointerId); } catch (err) {}
    previewSeek(e);
  });
  progress.addEventListener('pointermove', function (e) {
    if (dragKind === 'progress') { previewSeek(e); return; }
    if (dragKind) return;
    var m = masterVideo();
    if (!m || !isFinite(m.duration)) return;
    var d = m.duration;
    var p = progressFraction(e);
    progressBubble.classList.remove('hidden');
    progressBubble.textContent = fmt(p * d, d >= 3600);
    progressBubble.style.left = clamp(p * 100, 3, 97) + '%';
  });
  progress.addEventListener('pointerleave', function () {
    if (dragKind !== 'progress') progressBubble.classList.add('hidden');
  });
  progress.addEventListener('pointerup', function (e) {
    if (dragKind !== 'progress') return;
    dragKind = null;
    progress.classList.remove('dragging');
    progressBubble.classList.add('hidden');
    var m = masterVideo();
    if (!m || !isFinite(m.duration)) return;
    seekAll(progressFraction(e) * m.duration);
  });
  progress.addEventListener('pointercancel', function () {
    if (dragKind !== 'progress') return;
    dragKind = null;
    progress.classList.remove('dragging');
    progressBubble.classList.add('hidden');
  });
}

function bindDivider() {
  divider.addEventListener('pointerdown', function (e) {
    dragKind = 'split';
    divider.classList.add('dragging');
    try { divider.setPointerCapture(e.pointerId); } catch (err) {}
  });
  divider.addEventListener('pointermove', function (e) {
    if (dragKind !== 'split') return;
    var rect = stage.getBoundingClientRect();
    split = clamp((e.clientX - rect.left) / Math.max(1, rect.width), 0.2, 0.8);
    applyLayout();
  });
  function end() {
    if (dragKind !== 'split') return;
    dragKind = null;
    divider.classList.remove('dragging');
  }
  divider.addEventListener('pointerup', end);
  divider.addEventListener('pointercancel', end);
  divider.addEventListener('dblclick', function () { split = 0.5; applyLayout(); });
}

function bindPipPane(s) {
  var downX = 0, downY = 0, moved = false;
  s.pane.addEventListener('pointerdown', function (e) {
    // 只有画中画态的小窗可拖动；并排/铺满时画面上的按下要交给单击/双击仲裁。
    if (!s.pane.classList.contains('pane-pip')) return;
    if (e.target && e.target.classList && e.target.classList.contains('pip-grip')) return;
    downX = e.clientX; downY = e.clientY; moved = false;
    dragKind = 'pipmove';
    try { s.pane.setPointerCapture(e.pointerId); } catch (err) {}
  });
  s.pane.addEventListener('pointermove', function (e) {
    if (dragKind !== 'pipmove') return;
    if (Math.abs(e.clientX - downX) > 8 || Math.abs(e.clientY - downY) > 8) moved = true;
    if (!moved) return;
    var rect = stage.getBoundingClientRect();
    var corner = (e.clientX < rect.left + rect.width / 2 ? 'l' : 'r') +
      (e.clientY < rect.top + rect.height / 2 ? 't' : 'b');
    var next = { lt: 'tl', rt: 'tr', lb: 'bl', rb: 'br' }[corner];
    if (next && next !== pipCorner) { pipCorner = next; applyLayout(); }
  });
  function end(e) {
    if (dragKind !== 'pipmove') return;
    dragKind = null;
    if (!moved && e.type === 'pointerup') swapMaster();
  }
  s.pane.addEventListener('pointerup', end);
  s.pane.addEventListener('pointercancel', end);
  s.pane.addEventListener('dblclick', function (e) { e.preventDefault(); });
  var grip = s.pane.querySelector('.pip-grip');
  grip.addEventListener('pointerdown', function (e) {
    e.stopPropagation();
    dragKind = 'pipsize';
    try { grip.setPointerCapture(e.pointerId); } catch (err) {}
  });
  grip.addEventListener('pointermove', function (e) {
    if (dragKind !== 'pipsize') return;
    var paneRect = s.pane.getBoundingClientRect();
    var stageRect = stage.getBoundingClientRect();
    pipW = clamp((e.clientX - paneRect.left) / Math.max(1, stageRect.width), 0.1, 0.45);
    applyLayout();
  });
  function endSize() {
    if (dragKind !== 'pipsize') return;
    dragKind = null;
  }
  grip.addEventListener('pointerup', endSize);
  grip.addEventListener('pointercancel', endSize);
}

function bindStageClick() {
  stage.addEventListener('click', function (e) {
    if (drawerOpen) { closeDrawer(); return; }
    if (menuOpen) { closeMenus(); return; }
    if (keysHelpEl && !keysHelpEl.classList.contains('hidden')) { keysHelpEl.classList.add('hidden'); return; }
    if (e.target && e.target.closest && e.target.closest('.pane-pip')) return;
    if (singleClickTimer) {
      clearTimeout(singleClickTimer);
      singleClickTimer = 0;
      toggleFullscreen();
      return;
    }
    singleClickTimer = setTimeout(function () {
      singleClickTimer = 0;
      togglePlay();
    }, CFG.clickDelay * 1000);
  });
  stage.addEventListener('dblclick', function (e) { e.preventDefault(); });
}

function bindVolume() {
  muteBtn.addEventListener('click', function () { toggleMute(); this.blur(); });
  volumeWrap.addEventListener('pointerenter', function () {
    clearTimeout(volumeHideTimer);
    volumePop.classList.remove('hidden');
  });
  volumeWrap.addEventListener('pointerleave', function () {
    clearTimeout(volumeHideTimer);
    volumeHideTimer = setTimeout(function () { volumePop.classList.add('hidden'); }, 300);
  });
  function setFromEvent(e) {
    var rect = volumeSlider.getBoundingClientRect();
    setVolume(1 - (e.clientY - rect.top) / Math.max(1, rect.height));
  }
  volumeSlider.addEventListener('pointerdown', function (e) {
    dragKind = 'volume';
    try { volumeSlider.setPointerCapture(e.pointerId); } catch (err) {}
    setFromEvent(e);
  });
  volumeSlider.addEventListener('pointermove', function (e) {
    if (dragKind === 'volume') setFromEvent(e);
  });
  function endVolume() { if (dragKind === 'volume') dragKind = null; }
  volumeSlider.addEventListener('pointerup', endVolume);
  volumeSlider.addEventListener('pointercancel', endVolume);
}

function bindButtons() {
  playBtn.addEventListener('click', function () { togglePlay(); this.blur(); });
  rateBtn.addEventListener('click', function () {
    if (menuOpen === 'rate') closeMenus(); else openMenu('rate', buildRateMenu);
    this.blur();
  });
  // 悬停也展开倍速菜单；点击仍可固定/收起。
  rateBtn.addEventListener('pointerenter', function () {
    if (!drawerOpen && menuOpen !== 'rate') openMenu('rate', buildRateMenu);
  });
  moreBtn.addEventListener('click', function () { toggleDrawer(); this.blur(); });
  drawerClose.addEventListener('click', function () { closeDrawer(); this.blur(); });
  drawerScrim.addEventListener('click', closeDrawer);
  keysEntry.addEventListener('click', function () {
    closeDrawer();
    keysHelpEl.classList.remove('hidden');
    this.blur();
  });
  fsBtn.addEventListener('click', function () { toggleFullscreen(); this.blur(); });
  keysHelpEl.addEventListener('click', function (e) {
    if (e.target === keysHelpEl) keysHelpEl.classList.add('hidden');
  });
  player.addEventListener('pointerdown', function (e) {
    if (!menuOpen) return;
    var hitMenu = e.target && e.target.closest && (e.target.closest('.menu') || e.target.closest('.ctl-btn'));
    if (!hitMenu) closeMenus();
  });
  player.addEventListener('pointermove', function () { showControlsNow(); });
}

function cancelHolds() {
  if (leftHold.timer) { clearTimeout(leftHold.timer); leftHold.timer = 0; }
  if (leftHold.interval) { clearInterval(leftHold.interval); leftHold.interval = 0; }
  if (rightHold.timer) { clearTimeout(rightHold.timer); rightHold.timer = 0; }
}

function bindKeyboard() {
  window.addEventListener('keydown', function (e) {
    var t = e.target;
    if (t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.tagName === 'SELECT' || t.isContentEditable)) return;
    var k = e.key;
    if (k === ' ') {
      e.preventDefault();
      if (!e.repeat) togglePlay();
      return;
    }
    if (k === 'ArrowLeft') {
      e.preventDefault();
      if (e.repeat || leftHold.timer || leftHold.interval) return;
      seekBy(-CFG.seekStep);
      hudSeek(-1, CFG.seekStep);
      showControlsNow();
      leftHold.timer = setTimeout(function () {
        leftHold.timer = 0;
        // 阈值一到先补一次连退，再进入周期连退，手感与 B 站一致。
        seekBy(-CFG.seekStep);
        hudSeek(-1, CFG.seekStep);
        leftHold.interval = setInterval(function () {
          seekBy(-CFG.seekStep);
          hudSeek(-1, CFG.seekStep);
        }, CFG.holdRepeat * 1000);
      }, CFG.holdThreshold * 1000);
      return;
    }
    if (k === 'ArrowRight') {
      e.preventDefault();
      if (e.repeat || rightHold.timer || boosting) return;
      rightHold.timer = setTimeout(function () {
        rightHold.timer = 0;
        startBoost();
      }, CFG.holdThreshold * 1000);
      return;
    }
    if (k === 'ArrowUp') { e.preventDefault(); changeVolume(CFG.volumeStep); return; }
    if (k === 'ArrowDown') { e.preventDefault(); changeVolume(-CFG.volumeStep); return; }
    if (k === 'Escape') {
      if (drawerOpen) {
        closeDrawer();
        e.preventDefault();
        return;
      }
      if (menuOpen || !keysHelpEl.classList.contains('hidden')) {
        closeMenus();
        keysHelpEl.classList.add('hidden');
        e.preventDefault();
      }
      return;
    }
    if (typeof k === 'string' && k.length === 1) {
      var lower = k.toLowerCase();
      if (lower === 'm') { toggleMute(); return; }
      if (lower === 'f') { toggleFullscreen(); return; }
      if (k === '?') {
        closeDrawer();
        keysHelpEl.classList.toggle('hidden');
        return;
      }
    }
  });
  window.addEventListener('keyup', function (e) {
    if (e.key === 'ArrowLeft') {
      if (leftHold.timer) { clearTimeout(leftHold.timer); leftHold.timer = 0; }
      if (leftHold.interval) { clearInterval(leftHold.interval); leftHold.interval = 0; }
      return;
    }
    if (e.key === 'ArrowRight') {
      if (rightHold.timer) {
        clearTimeout(rightHold.timer);
        rightHold.timer = 0;
        seekBy(CFG.seekStep);
        hudSeek(1, CFG.seekStep);
        showControlsNow();
        return;
      }
      if (boosting) endBoost();
    }
  });
  window.addEventListener('blur', cancelHolds);
  document.addEventListener('visibilitychange', function () { if (document.hidden) cancelHolds(); });
}

bindProgress();
bindDivider();
bindStageClick();
bindVolume();
bindButtons();
bindKeyboard();
streams.forEach(function (s) { bindPipPane(s); });
streams.forEach(function (s, i) { if (s.active) attach(s); });
audioIdx = masterIndex();
applyVolume();
applyRate();
applyLayout();
syncButton();
updateVolumeUI();
updateRateButton();
// 全屏按钮的 SVG 只在这里和 fullscreenchange 里赋值；不设初始值会渲染成空白按钮。
fsBtn.innerHTML = ICONS.fullscreen;
setInterval(onTimeUpdate, 250);
setInterval(driftCheck, 500);
showControlsNow();
hudBig('play');
})();
</script>
</body>
</html>
""".trimIndent()
