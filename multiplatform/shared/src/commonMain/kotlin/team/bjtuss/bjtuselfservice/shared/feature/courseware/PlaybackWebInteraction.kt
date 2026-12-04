package team.bjtuss.bjtuselfservice.shared.feature.courseware

internal val playbackLegacyKeys = """
  document.addEventListener('keydown', function (event) {
    if (event.target && /^(SELECT|INPUT|BUTTON)$/.test(event.target.tagName)) return;
    if (event.key === ' ') { event.preventDefault(); playBtn.click(); }
    else if (event.key === 'ArrowLeft') { event.preventDefault(); jump(-step); }
    else if (event.key === 'ArrowRight') { event.preventDefault(); jump(step); }
    else if (event.key.toLowerCase() === 'f') fullscreenBtn.click();
  });
""".trimIndent()

internal val playbackDesktopKeys = """
  var heldArrow = null;
  function endArrow(commitTap) {
    if (!heldArrow) return;
    clearTimeout(heldArrow.timer);
    if (commitTap && !heldArrow.repeated) jump(heldArrow.direction * step);
    heldArrow = null;
  }
  function repeatArrow(held) {
    if (heldArrow !== held) return;
    held.repeated = true;
    if (!master().seeking) jump(held.direction * ${PlaybackTuning.webKeyboardSeekStep / 1000.0});
    held.timer = setTimeout(function () { repeatArrow(held); }, ${PlaybackTuning.webKeyboardRepeat});
  }
  document.addEventListener('keydown', function (event) {
    if (event.target && /^(SELECT|INPUT|TEXTAREA)$/.test(event.target.tagName)) return;
    var direction = event.key === 'ArrowRight' ? 1 : event.key === 'ArrowLeft' ? -1 : 0;
    if (direction) {
      event.preventDefault();
      if (event.repeat) return;
      endArrow(false);
      var held = { key: event.key, direction: direction, repeated: false };
      heldArrow = held;
      held.timer = setTimeout(function () { repeatArrow(held); }, ${PlaybackTuning.webKeyboardHold});
    } else if (event.key === ' ' && (!event.target || event.target.tagName !== 'BUTTON')) {
      event.preventDefault(); if (!event.repeat) playBtn.click();
    } else if (event.key.toLowerCase() === 'f' && !event.repeat) {
      endArrow(false); fullscreenBtn.click();
    }
  });
  document.addEventListener('keyup', function (event) {
    if (!heldArrow || event.key !== heldArrow.key) return;
    event.preventDefault(); endArrow(true);
  });
  document.addEventListener('focusin', function () { endArrow(false); });
  window.addEventListener('blur', function () { endArrow(false); });
  window.addEventListener('pagehide', function () { endArrow(false); });
  document.addEventListener('visibilitychange', function () { if (document.hidden) endArrow(false); });
""".trimIndent()

internal val playbackMobileStyle = """
  html { -webkit-text-size-adjust: auto; }
  #stage { position: relative; }
  #stage.gestures { touch-action: pan-y; }
  .fullscreen #stage.gestures { touch-action: none; }
  #stage.gestures video { pointer-events: none; }
  #playback-feedback { position: absolute; inset: 8px 8px auto; margin: 0 auto; width: fit-content;
    max-width: calc(100% - 16px); padding: 6px 12px; border-radius: 12px; pointer-events: none;
    background: Canvas; color: CanvasText; text-align: center; }
  #controls button, #controls select, #controls input { min-height: 44px; }
""".trimIndent()

internal fun playbackMobileScript(session: PlaybackPlayerSession): String = """
  var gestures = ${session.gestures}, boost = ${if (session.boost == PlaybackTuning.alternateBoost) PlaybackTuning.alternateBoost else PlaybackTuning.defaultBoost};
  var resumeTime = ${session.resumeMillis.coerceAtLeast(0) / 1000.0};
  var confirmed = resumeTime, lastPosted = confirmed;
  var normalRate = 1, temporaryRate = false, wantsPlay = false, rateError = false;
  var generation = 0, queued = null, inSeek = false, seekFailed = false, drifting = false;
  var requestedTime = null;
  jumpAnchor = function () { return requestedTime === null ? master().currentTime : requestedTime; };
  var driftSamples = 0, lastRepair = 0, aligned = ${PlaybackTuning.webDrift / 1000.0};
  var follower = videos.length > 1 ? videos[1].video : null;
  var feedback = document.createElement('div');
  feedback.id = 'playback-feedback'; feedback.hidden = true; feedback.setAttribute('aria-hidden', 'true');
  stage.appendChild(feedback);
  function hint(text) { feedback.hidden = !text; feedback.textContent = text; }
  function host(command, value) {
    var bridge = window.webkit && window.webkit.messageHandlers.playbackInteraction;
    if (bridge) bridge.postMessage({ command: command, value: value });
  }
  function postPosition(force) {
    if (force || Math.abs(confirmed - lastPosted) >= ${PlaybackTuning.resumeInterval / 1000.0}) {
      lastPosted = confirmed;
      host('position', Math.round(confirmed * 1000));
    }
  }
  function recordPosition(force) {
    var m = master();
    if (!resumeTime && !inSeek && !seekFailed && !m.seeking && m.readyState >= 2) confirmed = m.ended ? 0 : m.currentTime;
    postPosition(force);
  }
  function applyRate(value) {
    var previous = master().playbackRate;
    try {
      each(function (v) {
        v.playbackRate = value;
        if (Math.abs(v.playbackRate - value) > 0.01) throw new Error();
      });
      if (rateError) status.textContent = '';
      rateError = false;
      return true;
    } catch (_) {
      each(function (v) { try { v.playbackRate = previous; } catch (_) {} });
      rateError = true;
      status.textContent = '当前设备无法应用所选倍速';
      return false;
    }
  }
  function restoreRate() {
    if (!temporaryRate) return;
    temporaryRate = false;
    if (!applyRate(normalRate)) { wantsPlay = false; setPlaying(false); syncButton(); }
  }
  rate.onchange = function () {
    resetInteraction();
    var requested = Number(rate.value);
    if (applyRate(requested)) normalRate = requested;
    rate.value = String(normalRate);
  };
  function bounds(target) {
    // TimeRanges can contain holes, so intersect actual intervals before clamping.
    var ranges = [[0, Infinity]];
    each(function (v) {
      var intersections = [];
      for (var i = 0; i < v.seekable.length; i++) {
        ranges.forEach(function (interval) {
          var lo = Math.max(interval[0], v.seekable.start(i));
          var hi = Math.min(interval[1], v.seekable.end(i));
          if (lo < hi) intersections.push([lo, hi]);
        });
      }
      ranges = intersections;
    });
    var best = null;
    ranges.forEach(function (range) {
      var value = Math.max(range[0], Math.min(range[1], target));
      if (best === null || Math.abs(value - target) < Math.abs(best - target)) best = value;
    });
    return best;
  }
  function awaitVideo(v, target) {
    return new Promise(function (resolve) {
      function finish(ok) {
        clearTimeout(timer);
        v.removeEventListener('seeked', checked);
        v.removeEventListener('error', failed);
        resolve(ok);
      }
      function failed() { finish(false); }
      function checked() { if (!v.seeking) finish(!v.error); }
      var timer = setTimeout(failed, ${PlaybackTuning.seekTimeout});
      v.addEventListener('seeked', checked);
      v.addEventListener('error', failed);
      try {
        if (target !== null && Math.abs(v.currentTime - target) >= 0.01) v.currentTime = target;
        checked();
      } catch (_) { failed(); }
    });
  }
  async function runSeeks() {
    if (inSeek || drifting) return;
    inSeek = true; driftSamples = 0;
    setPlaying(false);
    while (queued) {
      var request = queued;
      queued = null;
      var m = master();
      if (m.seeking || (follower && follower.seeking)) {
        var drained = await Promise.all(follower ? [awaitVideo(m, null), awaitVideo(follower, null)] : [awaitVideo(m, null)]);
        if (request.generation !== generation) continue;
        if (!drained.every(Boolean)) { seekFailed = true; continue; }
      }
      var target = bounds(request.target);
      if (target === null) { seekFailed = true; continue; }
      status.textContent = '正在跳转…';
      var landed = await Promise.all(follower ? [awaitVideo(m, target), awaitVideo(follower, target)] : [awaitVideo(m, target)]);
      if (request.generation !== generation) continue;
      if (landed.every(Boolean) && follower && Math.abs(follower.currentTime - m.currentTime) > aligned) {
        // Follow the primary's actual keyframe landing, with at most one correction.
        landed[1] = await awaitVideo(follower, bounds(m.currentTime));
      }
      if (request.generation !== generation) continue;
      seekFailed = !landed.every(Boolean);
      if (!seekFailed) {
        confirmed = m.ended ? 0 : m.currentTime;
        postPosition(true);
      }
    }
    inSeek = false; requestedTime = null;
    status.textContent = seekFailed ? '跳转未确认，请重试或选择单路播放' : '';
    setPlaying(wantsPlay && !seekFailed);
    syncButton();
  }
  seekTo = function (t) {
    if (bounds(t) === null) { status.textContent = '当前画面暂不可跳转'; return; }
    resumeTime = 0;
    requestedTime = t;
    queued = { generation: ++generation, target: t };
    runSeeks();
  };
  playingRequested = function () { return wantsPlay; };
  playBtn.onclick = function () {
    resetInteraction();
    if (!wantsPlay && rateError && !applyRate(normalRate)) return;
    wantsPlay = !wantsPlay;
    if (!inSeek) setPlaying(wantsPlay);
    syncButton();
    if (!wantsPlay) recordPosition(true);
    if (seekFailed && wantsPlay && !master().seeking && !(follower && follower.seeking)) {
      seekFailed = false;
      status.textContent = '';
    }
  };
  master().addEventListener('ended', function () {
    if (inSeek) return;
    wantsPlay = false; resetInteraction(); confirmed = 0; postPosition(true);
  });
  function suspendPlayer() {
    resetInteraction(); resetBrightness(); wantsPlay = false; setPlaying(false); syncButton(); recordPosition(true);
  }
  window.playbackSuspend = suspendPlayer;
  document.addEventListener('visibilitychange', function () { if (document.hidden) suspendPlayer(); });
  window.addEventListener('pagehide', suspendPlayer);

  var contact = null, lastTap = null;
  function clearContact() {
    var wasPreviewing = contact && contact.target !== null;
    if (contact) clearTimeout(contact.timer);
    contact = null; restoreRate(); hint('');
    if (wasPreviewing) showTime(confirmed, master().duration);
  }
  resetInteraction = function () {
    clearContact(); lastTap = null; dragging = false;
  };
  resetBrightness = function () { host('resetBrightness', 0); };
  window.playbackOptions = function (enabled, speed) {
    if (gestures !== enabled || boost !== speed) resetInteraction();
    if (!enabled) resetBrightness();
    gestures = enabled; boost = speed;
    stage.classList.toggle('gestures', gestures);
  };
  window.playbackOptions(gestures, boost);
  function onPress(event) {
    if (!gestures || event.pointerType !== 'touch') return;
    if (!event.isPrimary || contact) { clearContact(); lastTap = null; return; }
    var rect = stage.getBoundingClientRect();
    if (event.clientX < rect.left + ${PlaybackTuning.webTouchSlop} || event.clientX > rect.right - ${PlaybackTuning.webTouchSlop}) return;
    var held = { id: event.pointerId, x: event.clientX, y: event.clientY, rect: rect, t: master().currentTime,
      at: performance.now(), axis: '', target: null };
    contact = held;
    held.timer = setTimeout(function () {
      if (contact !== held || held.axis || master().paused || inSeek) return;
      held.axis = 'hold'; lastTap = null;
      if (applyRate(boost)) { temporaryRate = true; hint(boost + '× 播放中'); }
    }, ${PlaybackTuning.webLongPress});
  }
  function outsideStage(event, rect) {
    return event.clientX < rect.left || event.clientX > rect.right || event.clientY < rect.top || event.clientY > rect.bottom;
  }
  function onMove(event) {
    var held = contact;
    if (!held || event.pointerId !== held.id) return;
    var dx = event.clientX - held.x, dy = event.clientY - held.y, rect = held.rect;
    if (outsideStage(event, rect)) {
      clearContact(); lastTap = null; return;
    }
    if (!held.axis && Math.max(Math.abs(dx), Math.abs(dy)) > ${PlaybackTuning.webTouchSlop}) {
      clearTimeout(held.timer); lastTap = null;
      held.axis = Math.abs(dx) > Math.abs(dy) ? 'seek' : !fullscreenElement() ? 'pass'
        : held.x < rect.left + rect.width / 2 ? 'brightness' : 'volume';
      if (held.axis === 'brightness' || held.axis === 'volume') host(held.axis + 'Start', 0);
    }
    if (held.axis === 'seek') {
      var previewStep = ${PlaybackTuning.previewStep / 1000.0};
      var delta = dx / rect.width / ${PlaybackTuning.seekWidthFraction} * step;
      held.target = bounds(held.t + Math.round(delta / previewStep) * previewStep);
      if (held.target !== null) {
        hint(fmt(held.target) + ' / ' + fmt(master().duration));
        showTime(held.target, master().duration);
      }
    } else if (held.axis === 'brightness' || held.axis === 'volume') {
      host(held.axis, -dy / rect.height * ${PlaybackTuning.systemGestureFraction});
    }
  }
  function onRelease(event) {
    var held = contact;
    if (!held || event.pointerId !== held.id) return;
    if (outsideStage(event, held.rect)) { clearContact(); lastTap = null; return; }
    var tap = !held.axis && performance.now() - held.at < ${PlaybackTuning.webLongPress};
    clearContact();
    if (held.target !== null) seekTo(held.target);
    if (!tap) return;
    if (lastTap && performance.now() - lastTap.at <= ${PlaybackTuning.webDoubleTap}
        && Math.hypot(held.x - lastTap.x, held.y - lastTap.y) <= 2 * ${PlaybackTuning.webTouchSlop}) {
      lastTap = null; playBtn.click();
    } else lastTap = { x: held.x, y: held.y, at: performance.now() };
  }
  stage.addEventListener('pointerdown', onPress);
  stage.addEventListener('pointermove', onMove);
  stage.addEventListener('pointerup', onRelease);
  ['pointercancel', 'lostpointercapture', 'pointerleave'].forEach(function (name) {
    stage.addEventListener(name, function (event) {
      if (contact && event.pointerId === contact.id) { clearContact(); lastTap = null; }
    });
  });
  var sliderPointer = null, suppressedSliderValue = null;
  sliderCommit = function (t) {
    if (sliderPointer !== null) return;
    if (Number(seek.value) !== suppressedSliderValue) seekTo(t);
    suppressedSliderValue = null;
  };
  seek.addEventListener('pointerdown', function (event) {
    suppressedSliderValue = null;
    sliderPointer = event.pointerId;
    seek.setPointerCapture(event.pointerId);
  });
  seek.addEventListener('pointerup', function (event) {
    if (sliderPointer !== event.pointerId) return;
    sliderPointer = null; dragging = false; suppressedSliderValue = Number(seek.value);
    var duration = master().duration;
    if (isFinite(duration)) seekTo(duration * seek.value / 1000);
  });
  function cancelSlider() {
    if (sliderPointer !== null) suppressedSliderValue = Number(seek.value);
    sliderPointer = null; dragging = false;
  }
  seek.addEventListener('pointercancel', cancelSlider);
  seek.addEventListener('lostpointercapture', cancelSlider);
  seek.addEventListener('blur', cancelSlider);
  [rate, audio, layout, seek].forEach(function (control) {
    control.addEventListener('pointerdown', function () { clearContact(); lastTap = null; });
    control.addEventListener('focus', function () { clearContact(); lastTap = null; });
  });
  function restorePosition() { if (resumeTime > 0 && bounds(resumeTime) !== null) seekTo(resumeTime); }
  each(function (v) {
    ['loadedmetadata', 'canplay', 'progress'].forEach(function (event) { v.addEventListener(event, restorePosition); });
  });
  restorePosition();
  host('ready', 0);
  setInterval(async function () {
    restorePosition();
    var m = master(), d = m.duration;
    if (!dragging && !(contact && contact.target !== null) && !inSeek && !seekFailed) {
      var display = resumeTime || m.currentTime;
      showTime(display, d);
      if (isFinite(d) && d > 0) seek.value = Math.round(display / d * 1000);
    }
    recordPosition(false);
    if (!follower || m.paused || m.seeking || follower.seeking || m.readyState < 3 || follower.readyState < 3
        || inSeek || drifting || temporaryRate || dragging || contact || document.hidden) {
      driftSamples = 0;
      return;
    }
    if (Math.abs(m.currentTime - follower.currentTime) <= aligned) { driftSamples = 0; return; }
    if (++driftSamples < 2 || Date.now() - lastRepair < ${PlaybackTuning.driftCooldown}) return;
    var target = bounds(m.currentTime);
    if (target === null) return;
    driftSamples = 0; lastRepair = Date.now(); drifting = true;
    await awaitVideo(follower, target);
    drifting = false;
    if (queued) runSeeks();
  }, 500);
""".trimIndent()
