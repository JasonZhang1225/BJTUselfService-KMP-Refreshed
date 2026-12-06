package team.bjtuss.bjtuselfservice.shared.feature.courseware

/**
 * 桌面浏览器播放页的键盘操作：长按左右方向键连续小幅跳转、松手再补一次 [PlaybackTuning.seekStep]，
 * 空格播放/暂停，`F` 切换全屏。移动端已改为原生 Compose 前端（`feature.courseware.player`），
 * 不再把触摸手势写进网页。
 */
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
