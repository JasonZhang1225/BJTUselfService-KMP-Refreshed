// Run from multiplatform with node --test shared/src/desktopTest/javascript/PlaybackWebInteraction.test.cjs.
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const { test } = require('node:test');
const vm = require('node:vm');

const courseware = resolve(__dirname, '../../commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/feature/courseware');
const interaction = readFileSync(resolve(courseware, 'PlaybackWebInteraction.kt'), 'utf8');
const page = readFileSync(resolve(courseware, 'PlaybackPlayerPage.kt'), 'utf8');
const tuningSource = readFileSync(resolve(courseware, 'PlaybackInteraction.kt'), 'utf8');
const tuning = Object.fromEntries(
    Array.from(tuningSource.matchAll(/const val (\w+) = ([\d_.]+)[fL]?$/gm),
        ([, name, value]) => [name, Number(value.replaceAll('_', ''))]),
);

function script(name) {
    const declaration = new RegExp(name + '[^\n]* = """([\\s\\S]*?)"""');
    return interaction.match(declaration)[1].replace(/\$\{([^}]+)\}/g, (_, expr) => {
        if (expr === 'session.gestures') return 'true';
        if (expr.startsWith('if (session.boost')) return tuning.defaultBoost;
        if (expr.startsWith('session.resumeMillis')) return '0';
        const [, key, divisor] = expr.match(/^PlaybackTuning\.(\w+)(?: \/ (1000\.0))?$/);
        return tuning[key] / (divisor ? 1000 : 1);
    });
}

function eventTarget(tagName) {
    const handlers = new Map();
    return {
        tagName,
        value: '',
        style: {},
        children: [],
        classList: { toggle() {} },
        appendChild(child) { this.children.push(child); },
        setAttribute() {},
        setPointerCapture() {},
        getBoundingClientRect: () => ({ left: 0, right: 400, top: 0, bottom: 200, width: 400, height: 200 }),
        addEventListener(event, listener) {
            if (!handlers.has(event)) handlers.set(event, new Set());
            handlers.get(event).add(listener);
        },
        removeEventListener(event, listener) { handlers.get(event)?.delete(listener); },
        emit(event, data = {}) {
            for (const listener of handlers.get(event) ?? []) listener(data);
        },
        click() { this.onclick?.(); },
    };
}

function video() {
    return Object.assign(eventTarget('VIDEO'), {
        current: 50, seeking: false, paused: true, duration: 180, readyState: 4, playbackRate: 1,
        seekable: { length: 1, start: () => 0, end: () => 180 },
        seeks: [],
        play() { this.paused = false; this.emit('play'); return Promise.resolve(); },
        pause() { this.paused = true; this.emit('pause'); },
        land(time) { this.current = time; this.seeking = false; this.emit('seeked'); },
    });
}

function player({ mobile = false, count = 2 } = {}) {
    let clock = 1000;
    let timerId = 0;
    const timers = new Map();
    const intervals = [];
    const posted = [];
    const videos = Array.from({ length: count }, () => {
        const v = video();
        Object.defineProperty(v, 'currentTime', {
            get: () => v.current,
            set: time => { v.seeks.push(time); v.seeking = true; },
        });
        return v;
    });
    const elements = new Map();
    const document = Object.assign(eventTarget(), {
        getElementById(id) {
            if (!elements.has(id)) elements.set(id, eventTarget());
            return elements.get(id);
        },
        createElement: tag => tag === 'video' ? videos.shift() : eventTarget(tag),
        hidden: false,
    });
    const window = Object.assign(eventTarget(), {
        innerHeight: 550, innerWidth: 400, webkit: { messageHandlers: { playbackInteraction: { postMessage: message => posted.push(message) } } },
    });
    const stages = videos.slice();
    const raw = page.split('private val PLAYER_TEMPLATE = """')[1].split('"""')[0];
    const js = raw.match(/<script>([\s\S]+)<\/script>/)[1].replace(/__([A-Z_]+)__/g, (_, key) => ({
        SOURCES: JSON.stringify(stages.map((_, i) => ({ label: String(i), url: 'https://lmt1.bjtu.edu.cn/fake.m3u8' }))),
        MOBILE: mobile ? script('playbackMobileScript') : '',
        HOST_MODE: String(mobile),
        STEP: String(tuning.seekStep / 1000),
        KEYBOARD: script(mobile ? 'playbackLegacyKeys' : 'playbackDesktopKeys'),
    })[key]);
    vm.runInNewContext(js, {
        document, window,
        setTimeout(fn, delay) { timers.set(++timerId, { at: clock + delay, fn }); return timerId; },
        clearTimeout(id) { timers.delete(id); },
        setInterval(fn) { intervals.push(fn); },
        Date: { now: () => clock },
        performance: { now: () => clock },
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
        document, window, advance, posted, intervals,
        primary: stages[0], secondary: stages[1],
        element: id => document.getElementById(id),
        key: (type, key, options = {}) => document.emit(type, { key, preventDefault() {}, ...options }),
        touch: (type, x, y = 100) => document.getElementById('stage').emit(type, {
            pointerType: 'touch', isPrimary: true, pointerId: 1, clientX: x, clientY: y,
        }),
    };
}

test('desktop short press jumps once and held arrows scan symmetrically until release', () => {
    const p = player({ count: 1 });
    p.key('keydown', 'ArrowRight');
    assert.deepEqual(p.primary.seeks, []);
    p.key('keyup', 'ArrowRight');
    assert.deepEqual(p.primary.seeks, [65]);
    p.primary.land(65);

    for (const [key, direction] of [['ArrowRight', 1], ['ArrowLeft', -1]]) {
        const from = p.primary.currentTime;
        const step = tuning.webKeyboardSeekStep / 1000 * direction;
        p.key('keydown', key);
        p.key('keydown', key, { repeat: true });
        p.advance(tuning.webKeyboardHold);
        assert.equal(p.primary.seeks.at(-1), from + step);
        p.primary.land(from + step);
        p.advance(tuning.webKeyboardRepeat);
        assert.equal(p.primary.seeks.at(-1), from + 2 * step);
        p.primary.land(from + 2 * step);
        p.key('keyup', key);
        const count = p.primary.seeks.length;
        p.advance(1000);
        assert.equal(p.primary.seeks.length, count);
        assert.equal(p.primary.paused, true);
    }
});

test('desktop blur cancels held input and range inputs retain their arrow keys', () => {
    const p = player({ count: 1 });
    p.key('keydown', 'ArrowRight');
    p.window.emit('blur');
    p.advance(1000);
    p.key('keyup', 'ArrowRight');
    p.key('keydown', 'ArrowLeft', { target: eventTarget('INPUT') });
    p.advance(1000);
    assert.deepEqual(p.primary.seeks, []);
});

async function flush() {
    await new Promise(resolve => setImmediate(resolve));
}

test('mobile preview cancels without seeking and a released drag seeks once', async () => {
    const p = player({ mobile: true, count: 1 });
    p.touch('pointerdown', 100);
    p.touch('pointermove', 140);
    assert.equal(p.element('time').textContent, '00:01:05 / 00:03:00');
    p.touch('pointercancel', 140);
    p.touch('pointerup', 140);
    assert.deepEqual(p.primary.seeks, []);
    p.touch('pointerdown', 100);
    p.touch('pointermove', 140);
    p.touch('pointerup', 140);
    assert.deepEqual(p.primary.seeks, [65]);
    p.primary.land(64.9);
    await flush();
    assert.equal(p.posted.at(-1).value, 64900);
});

test('mobile boosts restore on release, menu opening and backgrounding', () => {
    const p = player({ mobile: true });
    const rate = p.element('rate');
    rate.value = '1.25';
    rate.onchange();
    p.element('play').click();
    p.touch('pointerdown', 100);
    p.advance(tuning.webLongPress);
    assert.equal(p.secondary.playbackRate, 2);
    p.touch('pointerup', 100);
    assert.equal(p.secondary.playbackRate, 1.25);

    p.window.playbackOptions(true, 3);
    p.touch('pointerdown', 100);
    p.advance(tuning.webLongPress);
    assert.equal(p.secondary.playbackRate, 3);
    p.element('audio').emit('pointerdown');
    assert.equal(p.secondary.playbackRate, 1.25);
    p.touch('pointerdown', 100);
    p.advance(tuning.webLongPress);
    p.document.hidden = true;
    p.document.emit('visibilitychange');
    assert.equal(p.secondary.playbackRate, 1.25);
    assert.equal(p.primary.paused, true);
});

test('mobile dual-stream seeks ignore superseded landings and align once to primary', async () => {
    const p = player({ mobile: true });
    p.element('fwd').click();
    p.touch('pointerdown', 100);
    p.touch('pointermove', 180);
    p.touch('pointerup', 180);
    assert.deepEqual(p.primary.seeks, [65]);
    p.primary.land(64);
    p.secondary.land(65);
    await flush();
    assert.deepEqual(p.posted.filter(msg => msg.command === 'position'), []);
    assert.deepEqual(p.primary.seeks, [65, 80]);
    assert.deepEqual(p.secondary.seeks, [65, 80]);

    p.primary.land(79);
    p.secondary.land(80);
    await flush();
    assert.deepEqual(p.secondary.seeks, [65, 80, 79]);
    p.secondary.land(79.1);
    await flush();
    assert.deepEqual(p.posted.filter(msg => msg.command === 'position').map(msg => msg.value), [79000]);
});

test('mobile slider sends one seek on pointer release', async () => {
    const p = player({ mobile: true, count: 1 });
    const slider = p.element('seek');
    slider.emit('pointerdown', { pointerId: 1 });
    slider.value = '500';
    slider.emit('input');
    slider.emit('change');
    assert.deepEqual(p.primary.seeks, []);
    assert.equal(p.element('time').textContent, '00:01:30 / 00:03:00');
    slider.emit('pointerup', { pointerId: 1 });
    slider.emit('change');
    assert.deepEqual(p.primary.seeks, [90]);
    p.primary.land(90);
    await flush();
});

test('disabling mobile gestures restores speed and leaves explicit controls available', () => {
    const p = player({ mobile: true });
    const play = p.element('play');
    play.click();
    p.touch('pointerdown', 100);
    p.advance(tuning.webLongPress);
    p.window.playbackOptions(false, 2);
    assert.equal(p.primary.playbackRate, 1);
    p.touch('pointerdown', 100);
    p.touch('pointermove', 160);
    p.touch('pointerup', 160);
    assert.deepEqual(p.primary.seeks, []);
    play.click();
    assert.equal(p.primary.paused, true);
    p.element('fwd').click();
    assert.deepEqual(p.primary.seeks, [65]);
});

test('drift repair waits for two consecutive samples and skips buffering', async () => {
    const p = player({ mobile: true });
    p.element('play').click();
    p.secondary.current = 48;
    await p.intervals[0]();
    assert.deepEqual(p.secondary.seeks, []);
    p.secondary.readyState = 2;
    await p.intervals[0]();
    p.secondary.readyState = 4;
    await p.intervals[0]();
    assert.deepEqual(p.secondary.seeks, []);
    const repair = p.intervals[0]();
    assert.deepEqual(p.secondary.seeks, [50]);
    p.secondary.land(50);
    await repair;
});
