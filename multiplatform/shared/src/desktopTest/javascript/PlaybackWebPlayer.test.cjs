// 桌面浏览器播放器（PlaybackPlayerWebTemplate）的行为测试。
// 运行：multiplatform 下 `node --test shared/src/desktopTest/javascript/PlaybackWebPlayer.test.cjs`。
const assert = require('node:assert/strict');
const { readFileSync, existsSync } = require('node:fs');
const { resolve } = require('node:path');
const { test } = require('node:test');
const vm = require('node:vm');

const courseware = resolve(__dirname, '../../commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/feature/courseware');
const template = readFileSync(resolve(courseware, 'PlaybackPlayerWebTemplate.kt'), 'utf8');

const CONFIG = {
    seekStep: 5, clickDelay: 0.22, holdThreshold: 0.25, holdRepeat: 0.3,
    autoHide: 2.5, drift: 0.3, driftSnap: 2, maxActive: 2, volumeStep: 0.1,
    rates: [0.5, 0.75, 1, 1.25, 1.5, 1.75, 2, 3], boostRates: [1.5, 2, 3], defaultBoost: 2,
};

function eventTarget(tagName) {
    const handlers = new Map();
    const classes = new Set();
    let innerHTMLValue = '';
    const el = {
        tagName,
        value: '',
        textContent: '',
        children: [],
        id: '',
        style: { setProperty() {} },
        classList: {
            add: (...cs) => cs.forEach(c => classes.add(c)),
            remove: (...cs) => cs.forEach(c => classes.delete(c)),
            contains: c => classes.has(c),
            toggle: (c, force) => {
                const on = force === undefined ? !classes.has(c) : !!force;
                if (on) classes.add(c); else classes.delete(c);
                return on;
            },
        },
        appendChild(child) { el.children.push(child); return child; },
        insertBefore(child, ref) {
            const at = ref ? el.children.indexOf(ref) : 0;
            el.children.splice(at < 0 ? 0 : at, 0, child);
            return child;
        },
        removeAttribute(name) { if (name === 'src') el.src = undefined; },
        setAttribute() {},
        setPointerCapture() {},
        blur() {},
        getBoundingClientRect: () => ({ left: 0, top: 0, right: 1000, bottom: 500, width: 1000, height: 500 }),
        querySelector() { return eventTarget('DIV'); },
        addEventListener(event, listener) {
            if (!handlers.has(event)) handlers.set(event, new Set());
            handlers.get(event).add(listener);
        },
        removeEventListener(event, listener) { handlers.get(event)?.delete(listener); },
        emit(event, data = {}) {
            for (const listener of handlers.get(event) ?? []) listener.call(el, data);
        },
        click() {
            if (el.onclick) { el.onclick(); return; }
            el.emit('click', { preventDefault() {} });
        },
    };
    Object.defineProperty(el, 'innerHTML', {
        get: () => innerHTMLValue,
        set: v => {
            innerHTMLValue = v;
            if (v === '') el.children.length = 0; // closeMenus 靠置空 innerHTML 清菜单
        },
    });
    return el;
}

function video() {
    const v = Object.assign(eventTarget('VIDEO'), {
        current: 0, seeking: false, paused: true, duration: NaN, readyState: 4,
        muted: true, volume: 1, src: undefined,
        buffered: { length: 0, end: () => 0 },
        seeks: [],
        canPlayType: () => '',
        rate: 1,
        rates: [],
        play() { this.paused = false; this.emit('play'); return Promise.resolve(); },
        pause() { this.paused = true; this.emit('pause'); },
        land(time) { this.current = time; this.seeking = false; this.emit('seeked'); },
    });
    Object.defineProperty(v, 'currentTime', {
        get: () => v.current,
        set: time => { v.seeks.push(time); v.current = time; v.seeking = true; },
    });
    Object.defineProperty(v, 'playbackRate', {
        get: () => v.rate,
        set: r => { v.rate = r; v.rates.push(r); },
    });
    return v;
}

// stage 子元素顺序：[pane0, divider, pane1, pane2, ...]
function pane(p, index) {
    return p.element('stage').children[index === 0 ? 0 : index + 1];
}

function player({ count = 3, active = [0, 1] } = {}) {
    let clock = 1000;
    let timerId = 0;
    const timers = new Map();
    const intervals = [];
    const videos = Array.from({ length: count }, video);
    const stages = videos.slice(); // createElement('video') 会 shift 消耗队列，先留引用。
    const elements = new Map();
    const fsState = { element: undefined, requested: 0, exited: 0 };
    const document = Object.assign(eventTarget(), {
        getElementById(id) {
            if (!elements.has(id)) {
                const el = eventTarget(id.toUpperCase());
                el.id = id;
                // 还原模板静态标记里的初始 hidden：键位浮窗、spinner、气泡、音量弹层。
                if (id === 'keys-help' || id === 'spinner' || id === 'progress-bubble' || id === 'volume-pop') {
                    el.classList.add('hidden');
                }
                elements.set(id, el);
            }
            return elements.get(id);
        },
        createElement: tag => (tag === 'video' ? videos.shift() : eventTarget(tag.toUpperCase())),
        hidden: false,
    });
    const window = Object.assign(eventTarget(), {});
    const raw = template.match(/internal val PLAYER_TEMPLATE = """([\s\S]*?)"""\.trimIndent\(\)/)[1];
    const scripts = [...raw.matchAll(/<script>([\s\S]*?)<\/script>/g)].map(m => m[1]);
    const js = scripts[scripts.length - 1]
        .replace('@@HLS_ENGINE@@', '/* stub */')
        .replace(/__([A-Z_]+)__/g, (_, key) => ({
            TITLE: '"测试课"', SUBTITLE: '"2026-12-07"',
            STREAMS: JSON.stringify(Array.from({ length: count }, (_, i) => ({
                label: '画面' + i, url: 'https://lmt1.bjtu.edu.cn/' + i + '.m3u8', active: active.includes(i),
            }))),
            CONFIG: JSON.stringify(CONFIG),
        })[key]);
    vm.runInNewContext(js, {
        document, window,
        setTimeout(fn, delay) { timers.set(++timerId, { at: clock + delay, fn }); return timerId; },
        clearTimeout(id) { timers.delete(id); },
        setInterval(fn) { intervals.push(fn); return intervals.length; },
        clearInterval(id) { if (intervals[id - 1]) intervals[id - 1] = null; },
        Date: { now: () => clock },
    });
    Object.defineProperty(document, 'fullscreenElement', {
        get: () => fsState.element,
        set: v => { fsState.element = v; },
    });

    function advance(ms) {
        const end = clock + ms;
        while (true) {
            const next = [...timers].filter(([, task]) => task.at <= end).sort((a, b) => a[1].at - b[1].at)[0];
            if (!next) break;
            const [id, task] = next;
            timers.delete(id);
            clock = task.at;
            task.fn();
        }
        clock = end;
    }
    return {
        document, window, advance, intervals,
        primary: stages[0], secondary: stages[1], third: stages[2],
        element: id => document.getElementById(id),
        key: (type, key, options = {}) => window.emit(type, { key, preventDefault() {}, repeat: false, target: { tagName: 'DIV' }, ...options }),
        clickStage: (target = {}) => document.getElementById('stage').emit('click', { target, preventDefault() {} }),
        setFullscreenElement: v => { fsState.element = v; },
    };
}

function menuItems(p) {
    const out = [];
    const walk = el => {
        for (const child of el.children) {
            if (child.tagName === 'DIV' && child.children.length === 2 && child.children[1].textContent) {
                out.push(child);
            }
            walk(child);
        }
    };
    walk(p.element('menu-root'));
    return out;
}

/** 打开右侧「更多」抽屉（已打开则保持）。 */
function openMore(p) {
    if (!p.element('more-drawer').classList.contains('open')) p.element('more-btn').click();
}

function caps(p, row) {
    return p.element(row).children.filter(el => el.tagName === 'BUTTON');
}

/** 点击抽屉里某一行的胶囊；点击后状态变化会重建整行，引用不跨调用复用。 */
function pickCap(p, row, label) {
    openMore(p);
    const item = caps(p, row).find(el => el.textContent === label);
    assert.ok(item, row + ' 里应有「' + label + '」');
    item.click();
}

function pickLayout(p, label) {
    openMore(p);
    const item = [...caps(p, 'layout-caps'), ...caps(p, 'ratio-caps')].find(el => el.textContent === label);
    assert.ok(item, '布局胶囊里应有「' + label + '」');
    item.click();
}

function pickStream(p, label) {
    pickCap(p, 'stream-caps', label);
}

function pickAudio(p, label) {
    pickCap(p, 'audio-caps', label);
}

function pickBoost(p, label) {
    pickCap(p, 'boost-caps', label);
}

function pickRate(p, label) {
    p.element('rate-btn').click();
    const item = menuItems(p).find(el => el.children[1].textContent === label);
    assert.ok(item, '倍速菜单里应有「' + label + '」');
    item.click();
}

// ------------------------------------------------------------------ 静态结构

test('template keeps offline CSP and wires placeholders only through inline scripts', () => {
    assert.match(template, /default-src 'none'; media-src https:; style-src 'unsafe-inline'; script-src 'unsafe-inline'/);
    assert.doesNotMatch(template, /<script[^>]+src=/);
    assert.match(template, /@@HLS_ENGINE@@/);
    assert.match(template, /__STREAMS__/);
    assert.match(template, /__CONFIG__/);
});

test('bundled hls.js asset is intact and safe to inline', () => {
    const path = resolve(__dirname, '../../desktopMain/resources/playback/hls.light.min.js');
    assert.ok(existsSync(path), 'hls.light.min.js 应随桌面资源打包');
    const script = readFileSync(path, 'utf8');
    assert.ok(script.startsWith('/*! hls.js v'), '应保留版本与许可 banner');
    assert.ok(/\)\.Hls=/.test(script), 'UMD 应把 Hls 挂到全局');
    assert.ok(!script.includes('</script>'), '内联脚本不得包含闭合标签');
    assert.ok(!script.includes('<!--'), '内联脚本不得包含 HTML 注释起始');
    assert.ok(!/__[A-Z_]{2,}__/.test(script), '内联脚本不得包含模板占位符样式记号');
});

test('bottom bar keeps volume, current speed, More and fullscreen in order', () => {
    const right = template.slice(
        template.indexOf('<div id="ctl-right">'),
        template.indexOf('<div id="drawer-scrim">'),
    );
    const order = ['mute-btn', 'rate-btn', 'more-btn', 'fs-btn'].map(id => right.indexOf(`id="${id}"`));
    assert.deepEqual([...order].sort((a, b) => a - b), order, '底栏右侧顺序必须是音量 · 倍速 · 更多 · 全屏');
    assert.doesNotMatch(right, /id="(layout-btn|pip-btn|help-btn)"/, '底栏不再放画面、画中画和 ? 按钮');
    assert.match(right, /id="rate-btn"[^>]*>1\.0×</, '倍速位直接显示当前值');
});

test('More drawer shell provides scrollable capsule groups and shortcut entry', () => {
    assert.match(template, /id="more-drawer"/);
    assert.match(template, /id="more-scroll"/);
    assert.match(template, /#more-scroll \{[^}]*overflow-y: auto/);
    assert.match(template, /#more-drawer \{[^}]*width: clamp\(300px, 32vw, 320px\)/);
    ['layout-caps', 'ratio-caps', 'stream-caps', 'pip-row', 'audio-caps', 'boost-caps', 'keys-entry']
        .forEach(id => assert.match(template, new RegExp(`id="${id}"`)));
});

test('More drawer opens with compact capsule rows and closes from scrim or Esc', () => {
    const p = player();
    p.element('more-btn').click();
    assert.ok(p.element('more-drawer').classList.contains('open'), '点 ⋮ 从右侧展开抽屉');
    assert.ok(p.element('drawer-scrim').classList.contains('open'), '抽屉外出现可点击遮罩');
    assert.deepEqual(caps(p, 'layout-caps').map(el => el.textContent), ['并排', '画中画', '仅主画面']);
    assert.deepEqual(caps(p, 'ratio-caps').map(el => el.textContent), ['5:5', '7:3', '主副互换']);
    assert.deepEqual(caps(p, 'stream-caps').map(el => el.textContent), ['画面0', '画面1', '画面2']);
    assert.deepEqual(caps(p, 'audio-caps').map(el => el.textContent), ['画面0', '画面1']);
    assert.deepEqual(caps(p, 'boost-caps').map(el => el.textContent), ['1.5×', '2×', '3×']);

    p.element('drawer-scrim').click();
    assert.ok(!p.element('more-drawer').classList.contains('open'), '点左侧画面收起');

    p.element('more-btn').click();
    p.key('keydown', 'Escape');
    assert.ok(!p.element('more-drawer').classList.contains('open'), 'Esc 收起');

    p.element('more-btn').click();
    p.element('keys-entry').click();
    assert.ok(!p.element('more-drawer').classList.contains('open'), '快捷键入口先收起抽屉');
    assert.ok(!p.element('keys-help').classList.contains('hidden'), '快捷键卡片展开');
});

test('system PiP capsule is offered only for a single active stream', () => {
    const p = player();
    p.document.pictureInPictureEnabled = true;
    openMore(p);
    assert.equal(caps(p, 'pip-row').length, 0, '双路时不给系统画中画');

    pickStream(p, '画面1');
    assert.deepEqual(caps(p, 'pip-row').map(el => el.textContent), ['系统画中画']);

    let calls = 0;
    p.primary.requestPictureInPicture = function () {
        calls += 1;
        p.document.pictureInPictureElement = p.primary;
        return Promise.resolve();
    };
    caps(p, 'pip-row')[0].click();
    p.advance(1);
    assert.equal(calls, 1, '点击胶囊进入系统画中画');
    assert.match(caps(p, 'pip-row')[0].className, /active/, '画中画开启后胶囊高亮');
});

// ------------------------------------------------------------------ 初始状态

test('two active panes start paused with master audible and the third stream detached', () => {
    const p = player();
    assert.equal(p.element('stage').children.length, 4, '两路 pane + 中缝 + 第三路 pane');
    assert.ok(!p.element('divider').classList.contains('hidden'), '两路并排时中缝可见');
    assert.equal(p.primary.paused, true, '页面默认暂停，等用户手势');
    assert.equal(p.primary.muted, false, '主路默认出声');
    assert.equal(p.secondary.muted, true, '副路默认静音');
    assert.equal(p.third.src, undefined, '未勾选的路不预加载');
    assert.match(p.element('fs-btn').innerHTML, /<svg/, '全屏按钮初始就要有图标（否则渲染成空白）');
    assert.match(p.element('play-btn').innerHTML, /<svg/, '播放按钮初始就要有图标');
    assert.match(p.element('mute-btn').innerHTML, /<svg/, '音量按钮初始就要有图标');
    assert.equal(p.element('rate-btn').textContent, '1.0×', '倍速位直接显示当前倍速值');
});

// ------------------------------------------------------------------ 点击与全屏

test('single click toggles playback after the arbitration window and double click enters fullscreen', async () => {
    const p = player();
    let enterCalls = 0;
    p.element('player').requestFullscreen = function () { enterCalls += 1; return Promise.resolve(); };
    p.clickStage();
    assert.equal(p.primary.paused, true, '单击动作要等仲裁窗口结束');
    await p.advance(230);
    assert.equal(p.primary.paused, false, '单击播放');
    assert.equal(enterCalls, 0);

    p.clickStage();
    p.clickStage();
    await p.advance(400);
    assert.equal(enterCalls, 1, '双击进全屏');
    assert.equal(p.primary.paused, false, '双击不改变播放状态');
});

// ------------------------------------------------------------------ 键盘

test('space toggles both streams together', () => {
    const p = player();
    p.key('keydown', ' ');
    assert.equal(p.primary.paused, false);
    assert.equal(p.secondary.paused, false);
    p.key('keydown', ' ');
    assert.equal(p.primary.paused, true);
    assert.equal(p.secondary.paused, true);
});

test('right arrow taps seek 5 seconds and held arrow boosts then restores', () => {
    const p = player();
    p.primary.duration = 1800;
    p.primary.land(100);
    p.key('keydown', 'ArrowRight');
    p.key('keyup', 'ArrowRight');
    assert.deepEqual(p.primary.seeks, [105], '松手快进 5 秒');
    assert.equal(p.element('hud-seek').textContent, '快进 5 秒');

    p.primary.land(105);
    p.key('keydown', 'ArrowRight');
    p.advance(260);
    assert.equal(p.primary.rate, 2, '长按进入 2.0× 临时倍速');
    assert.equal(p.secondary.rate, 2);
    assert.ok(p.element('boost-pill').classList.contains('show'), '顶部出现倍速播放中胶囊');
    p.key('keyup', 'ArrowRight');
    assert.equal(p.primary.rate, 1, '松手恢复原倍速');
    assert.ok(!p.element('boost-pill').classList.contains('show'));
    assert.equal(p.element('hud-rate').textContent, '已恢复 1.0×');
    assert.deepEqual(p.primary.seeks, [105], '长按期间不补 seek');
});

test('left arrow seeks immediately and repeats from the hold threshold', () => {
    const p = player();
    p.primary.duration = 1800;
    p.primary.land(100);
    p.key('keydown', 'ArrowLeft');
    assert.deepEqual(p.primary.seeks, [95], '按下立即快退 5 秒');
    p.primary.land(95);
    p.advance(260);
    assert.deepEqual(p.primary.seeks, [95, 90], '长按阈值到达后立即再退一次');
    p.primary.land(90);
    // 连退的 setInterval 由测试手动驱动（本 harness 不自动跑 interval）。
    p.intervals[2]();
    assert.deepEqual(p.primary.seeks, [95, 90, 85], '之后每 300ms 连退一次');
    p.key('keyup', 'ArrowLeft');
    assert.equal(p.intervals[2], null, '松手后清除连退 interval');
});

test('arrow up and down adjust volume with hud, M toggles mute', () => {
    const p = player();
    p.key('keydown', 'ArrowDown');
    assert.equal(p.primary.volume, 0.9);
    assert.equal(p.element('hud-volume').children[1].textContent, '音量 90%');
    p.key('keydown', 'm');
    assert.equal(p.primary.muted, true, '静音作用在出声轨上');
    assert.equal(p.element('toast').textContent, '静音');
    p.key('keydown', 'm');
    assert.equal(p.primary.muted, false);
});

test('F key requests fullscreen on the dual pane container', () => {
    const p = player();
    let enterCalls = 0;
    p.element('player').requestFullscreen = function () { enterCalls += 1; return Promise.resolve(); };
    p.key('keydown', 'f');
    assert.equal(enterCalls, 1);
});

// ------------------------------------------------------------------ 倍速菜单

test('rate menu offers exactly the eight shared options and updates the bottom label', () => {
    const p = player();
    p.element('rate-btn').click();
    const labels = menuItems(p).map(el => el.children[1].textContent);
    assert.deepEqual(labels, ['0.5×', '0.75×', '1.0×', '1.25×', '1.5×', '1.75×', '2.0×', '3.0×'],
        '倍速 8 档，长按加速不再塞进倍速菜单');
    const item = menuItems(p).find(el => el.children[1].textContent === '1.5×');
    item.click();
    assert.equal(p.primary.rate, 1.5);
    assert.equal(p.secondary.rate, 1.5);
    assert.equal(p.element('rate-btn').textContent, '1.5×');
});

test('hovering the speed button also opens the eight-speed menu', () => {
    const p = player();
    p.element('rate-btn').emit('pointerenter', {});
    assert.equal(menuItems(p).length, 8, '悬停倍速位直接展开 8 档');
});

test('boost rate lives in the More drawer and changes the long-press speed used later', () => {
    const p = player();
    p.primary.duration = 1800;
    p.primary.land(10);
    pickBoost(p, '3×');
    p.key('keydown', 'ArrowRight');
    p.advance(260);
    assert.equal(p.primary.rate, 3, '长按使用抽屉里刚设置的 3×');
    p.key('keyup', 'ArrowRight');
    assert.equal(p.primary.rate, 1);
});

// ------------------------------------------------------------------ 路数上限与切换

test('activating a third stream is rejected with a toast', () => {
    const p = player();
    pickStream(p, '画面2');
    assert.equal(p.third.src, undefined, '第 3 路未加载');
    assert.equal(p.element('toast').textContent, '最多同时播放 2 路画面，请先取消一路');
});

test('switching streams keeps progress and transfers audio away from the closing track', () => {
    const p = player();
    p.primary.duration = 1800;
    p.primary.land(120);
    p.element('play-btn').click();
    pickStream(p, '画面1');
    assert.equal(p.secondary.src, undefined, '关闭的轨被卸载');
    pickStream(p, '画面2');
    assert.ok(p.third.seeks.includes(120), '新轨自动对齐主轨进度');
    assert.equal(p.third.rate, 1, '新轨继承当前倍速');
    assert.equal(p.third.paused, false, '新轨跟随播放状态');
    // 关掉出声轨 → 声音自动落到剩余轨（细节 #5）
    pickStream(p, '画面0');
    assert.equal(p.third.muted, false, '声音转移到剩余激活轨');
    assert.ok(pane(p, 0).classList.contains('hidden'), '被关闭的轨隐藏');
});

test('at least one stream must stay active', () => {
    const p = player();
    pickStream(p, '画面1'); // 关掉副路，只剩主路
    pickStream(p, '画面0'); // 再关最后一路应被拦截
    assert.equal(p.element('toast').textContent, '至少保留一路画面');
    assert.equal(p.primary.src, 'https://lmt1.bjtu.edu.cn/0.m3u8');
});

test('webkit system PiP capsule toggles back to inline', () => {
    const p = player();
    p.document.pictureInPictureEnabled = true;
    pickStream(p, '画面1');
    p.primary.webkitPresentationMode = 'inline';
    p.primary.webkitSetPresentationMode = function (mode) { this.webkitPresentationMode = mode; };
    caps(p, 'pip-row')[0].click();
    p.advance(1);
    assert.equal(p.primary.webkitPresentationMode, 'picture-in-picture');
    assert.match(caps(p, 'pip-row')[0].className, /active/);
    caps(p, 'pip-row')[0].click();
    p.advance(1);
    assert.equal(p.primary.webkitPresentationMode, 'inline', '再次点击退出系统画中画');
});

// ------------------------------------------------------------------ 双路同步

test('a buffering stream pauses the others and both resume together', async () => {
    const p = player();
    p.element('play-btn').click();
    p.secondary.emit('waiting');
    assert.equal(p.primary.paused, true, '副路缓冲时主路暂停');
    assert.ok(!p.element('spinner').classList.contains('hidden'), '出现缓冲指示');
    p.secondary.emit('canplay');
    assert.equal(p.primary.paused, false, '缓冲结束一起续播');
    assert.ok(p.element('spinner').classList.contains('hidden'));
});

test('drift under the threshold smooths by rate and large drift snaps once', async () => {
    const p = player();
    p.primary.duration = 1800;
    p.secondary.duration = 1800;
    p.element('play-btn').click();
    p.primary.land(100);
    p.secondary.land(100.2);
    await p.intervals[1]();
    assert.equal(p.secondary.rate, 1, '0.3 秒内不干预');

    p.secondary.land(100.5);
    await p.intervals[1]();
    assert.ok(p.secondary.rate < 1 && p.secondary.rate >= 0.75, '轻微超前用降速平滑追齐');
    p.secondary.land(100);
    await p.intervals[1]();
    assert.equal(p.secondary.rate, 1, '追齐后恢复同速');

    p.secondary.land(104);
    await p.intervals[1]();
    assert.ok(p.secondary.seeks.includes(100), '超过 2 秒直接跳齐');
    assert.equal(p.secondary.rate, 1);
});

test('waiting master also parks the slave; ended stops everything', async () => {
    const p = player();
    p.element('play-btn').click();
    p.primary.emit('waiting');
    assert.equal(p.secondary.paused, true, '主路缓冲时副路也暂停');
    p.primary.emit('canplay');
    p.primary.emit('ended');
    assert.equal(p.primary.paused, true, '主路结束后全部停下');
    assert.equal(p.secondary.paused, true);
});

// ------------------------------------------------------------------ 布局

test('More drawer switches between pip and single views, ratios and master swap', async () => {
    const p = player();
    pickLayout(p, '画中画');
    const mainPane = pane(p, 0);
    const pipPane = pane(p, 1);
    assert.ok(mainPane.classList.contains('pane-main'), '主画面铺满');
    assert.ok(pipPane.classList.contains('pane-pip') && pipPane.classList.contains('pip-br'), '副画面默认右下角');

    pickLayout(p, '仅主画面');
    assert.ok(!mainPane.classList.contains('hidden'), '仅主画面时主画面可见');
    assert.ok(pipPane.classList.contains('hidden'), '仅主画面时副画面隐藏');

    pickLayout(p, '主副互换');
    assert.ok(mainPane.classList.contains('hidden'), '互换后原主画面隐藏');
    assert.ok(!pipPane.classList.contains('hidden'), '互换后原副画面显示');

    pickLayout(p, '并排');
    assert.ok(!mainPane.classList.contains('hidden') && !pipPane.classList.contains('hidden'));
    pickLayout(p, '7:3');
    assert.equal(mainPane.style.flexBasis, '70%', '7:3 左宽右窄');
    pickLayout(p, '5:5');
    assert.equal(mainPane.style.flexBasis, '50%', '5:5 等分');

    // 主副互换后，第二路成为时钟基准：第一路落后 5 秒应被跳齐到第二路的位置。
    p.primary.duration = 1800;
    p.secondary.duration = 1800;
    p.element('play-btn').click();
    p.primary.land(100);
    p.secondary.land(105);
    await p.intervals[1]();
    assert.ok(p.primary.seeks.includes(105), '互换后第二路成为主时钟');
});

test('divider drag resizes the left pane and dblclick resets to 5:5', () => {
    const p = player();
    // 模板里的 divider 是 createElement 出来的，测试从 stage 子元素里取（[pane0, divider, pane1, …]）。
    const divider = p.element('stage').children[1];
    divider.emit('pointerdown', { pointerId: 1, button: 0, clientX: 0, clientY: 0 });
    divider.emit('pointermove', { pointerId: 1, clientX: 700, clientY: 0 });
    assert.equal(pane(p, 0).style.flexBasis, '70%', '拖动中缝改比例');
    divider.emit('pointerup', { pointerId: 1, clientX: 700, clientY: 0 });
    divider.emit('dblclick', { preventDefault() {} });
    assert.equal(pane(p, 0).style.flexBasis, '50%', '双击中缝回 5:5');
});

// ------------------------------------------------------------------ 进度条与自动隐藏

test('progress drag previews and commits a single seek on release', () => {
    const p = player();
    p.primary.duration = 1800;
    p.primary.land(100);
    const progress = p.element('progress');
    progress.emit('pointerdown', { pointerId: 1, button: 0, clientX: 500, clientY: 0 });
    assert.ok(!p.element('progress-bubble').classList.contains('hidden'), '拖拽显示时间气泡');
    assert.equal(p.element('progress-bubble').textContent, '15:00');
    assert.deepEqual(p.primary.seeks, [], '拖拽过程不 seek');
    progress.emit('pointerup', { pointerId: 1, button: 0, clientX: 500, clientY: 0 });
    assert.deepEqual(p.primary.seeks, [900], '松手提交一次 seek');
    assert.ok(p.element('progress-bubble').classList.contains('hidden'));
});

test('controls auto-hide after 2.5s while playing, stay while paused, return on mouse move', () => {
    const p = player();
    p.element('play-btn').click();
    p.advance(2600);
    assert.ok(p.element('player').classList.contains('hide-ui'), '播放中鼠标静止 2.5s 隐藏');
    p.element('player').emit('pointermove', {});
    assert.ok(!p.element('player').classList.contains('hide-ui'), '鼠标移动立即恢复');

    p.element('play-btn').click();
    p.advance(2600);
    assert.ok(!p.element('player').classList.contains('hide-ui'), '暂停时控栏常显');
});
