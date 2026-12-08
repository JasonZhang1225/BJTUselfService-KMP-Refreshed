package team.bjtuss.bjtuselfservice.shared.feature.courseware

import team.bjtuss.bjtuselfservice.shared.data.homework.isSchoolPlaybackStreamUrl
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackDetail
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStream
import team.bjtuss.bjtuselfservice.shared.feature.courseware.player.DEFAULT_PLAYBACK_BOOST_RATE
import team.bjtuss.bjtuselfservice.shared.feature.courseware.player.playbackBoostRates
import team.bjtuss.bjtuselfservice.shared.feature.courseware.player.playbackRateOptions

/**
 * 回放播放页生成器：把 [PlaybackDetail] 写进 [PLAYER_TEMPLATE] 模板。
 *
 * 页面内嵌**该课节的全部可用画面**（`active` 标出初始勾选的 ≤2 路），播放器里的“画面”菜单
 * 可以切换路数（同样执行最多 2 路上限，勾第 3 路会被拦截），这样新勾一路时不必回 App 重开页面。
 * 数据只用 JSON 字符串字面量注入（[jsString] 额外转义 `<`，防 `</script>` 提前结束脚本），
 * 标题走 [htmlEscape]；页面零外部资源（CSP `default-src 'none'`）。
 *
 * 桌面端流程：生成 → 写临时目录 → `Desktop.browse` 交给系统浏览器，浏览器直连学校 HTTPS HLS，
 * App 不做任何代理。Android/iOS 已改为原生 Compose 播放页，不再使用本页面。
 */
fun buildPlaybackPlayerHtml(detail: PlaybackDetail, streams: List<PlaybackStream> = detail.defaultStreams): String {
    val activeKinds = streams.filter { isSchoolPlaybackStreamUrl(it.hlsUrl) }.take(2).map { it.kind }.toSet()
    val safeStreams = detail.streams.filter { isSchoolPlaybackStreamUrl(it.hlsUrl) }
    val title = detail.lesson.title.ifBlank { "课程回放" }
    val subtitle = listOf(detail.lesson.timeRange, detail.lesson.classroom).filter(String::isNotBlank).joinToString(" · ")
    val streamsJson = safeStreams.joinToString(",", prefix = "[", postfix = "]") { stream ->
        "{\"label\":${jsString(stream.kind.label)},\"url\":${jsString(stream.hlsUrl)},\"active\":${stream.kind in activeKinds}}"
    }
    val fields = mapOf(
        "TITLE_HTML" to htmlEscape(title),
        "SUBTITLE_HTML" to htmlEscape(subtitle),
        "TITLE" to jsString(title),
        "SUBTITLE" to jsString(subtitle),
        "STREAMS" to streamsJson,
        "CONFIG" to playerConfigJson(),
    )
    val page = Regex("__([A-Z_]+)__").replace(PLAYER_TEMPLATE) { fields.getValue(it.groupValues[1]) }
    // 引擎脚本单独做字面量替换：内联的 hls.js 有数百 KB，不能混进上面的占位符正则扫描。
    return page.replace(HLS_ENGINE_TOKEN, playbackHlsEngineScript() ?: ENGINE_FALLBACK_COMMENT)
}

/** hls.js 内联占位符；单独字面量替换，避免被 `__大写占位符__` 正则误扫。 */
internal const val HLS_ENGINE_TOKEN = "@@HLS_ENGINE@@"

private const val ENGINE_FALLBACK_COMMENT = "/* hls.js 资源缺失：仅原生 HLS 的浏览器（Safari 等 WebKit）可以播放。 */"

/** 手感与同步参数（来自 [PlaybackTuning] 与手机端同源档位），以毫秒换算成秒注入。 */
private fun playerConfigJson(): String = buildString {
    append('{')
    append("\"seekStep\":").append(PlaybackTuning.webSeekStep / 1000.0).append(',')
    append("\"clickDelay\":").append(PlaybackTuning.webClickArbitration / 1000.0).append(',')
    append("\"holdThreshold\":").append(PlaybackTuning.webHoldThreshold / 1000.0).append(',')
    append("\"holdRepeat\":").append(PlaybackTuning.webHoldRepeat / 1000.0).append(',')
    append("\"autoHide\":").append(PlaybackTuning.webAutoHide / 1000.0).append(',')
    append("\"drift\":").append(PlaybackTuning.webDrift / 1000.0).append(',')
    append("\"driftSnap\":").append(PlaybackTuning.webDriftSnap / 1000.0).append(',')
    append("\"maxActive\":").append(MAX_IN_APP_PLAYBACK_STREAMS).append(',')
    append("\"volumeStep\":0.1,")
    append("\"rates\":[").append(playbackRateOptions.joinToString(",") { it.toString() }).append("],")
    append("\"boostRates\":[").append(playbackBoostRates.joinToString(",") { it.toString() }).append("],")
    append("\"defaultBoost\":").append(DEFAULT_PLAYBACK_BOOST_RATE)
    append('}')
}

private fun htmlEscape(value: String): String = buildString {
    value.forEach { c ->
        when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&#39;")
            else -> append(c)
        }
    }
}

/** JSON 字符串字面量；额外转义 `<`，避免 `</script>` 提前结束脚本。 */
private fun jsString(value: String): String = buildString {
    append('"')
    value.forEach { c ->
        when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '<' -> append("\\u003c")
            c == ' ' -> append("\\u2028")
            c == ' ' -> append("\\u2029")
            c.code < 0x20 -> append("\\u" + c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
    }
    append('"')
}

/** 预览页：静音、无控件，跳到第 10 分钟（短视频取中点）停住。 */
internal fun buildPlaybackPreviewHtml(url: String): String = PREVIEW_TEMPLATE.replace("__URL__", jsString(url))

private val PREVIEW_TEMPLATE = """
<!doctype html>
<html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; media-src https:; style-src 'unsafe-inline'; script-src 'unsafe-inline'">
<meta name="referrer" content="no-referrer">
<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}video{width:100%;height:100%;object-fit:cover;pointer-events:none}</style>
</head><body>
<video muted playsinline webkit-playsinline preload="auto"></video>
<script>
(function () {
  var v = document.querySelector('video');
  var done = false, sought = false, target = 0;
  // Set the properties too: WebKit's autoplay policy checks the live muted state.
  v.muted = true; v.defaultMuted = true;
  function play() {
    var p = v.play(); if (p && p.catch) p.catch(function () {});
  }
  function finish() { if (!done) { done = true; v.pause(); } }
  function waitForFrame() {
    if (done || !sought) return;
    if (v.requestVideoFrameCallback) {
      v.requestVideoFrameCallback(function (_, frame) {
        if (!v.seeking && Math.abs(frame.mediaTime - target) < 2) finish();
        else waitForFrame();
      });
    }
  }
  v.addEventListener('loadedmetadata', function () {
    var d = v.duration; target = isFinite(d) && d > 0 ? Math.min(600, d / 2) : 600;
    v.currentTime = target;
  });
  v.addEventListener('seeked', function () {
    sought = true; waitForFrame(); play();
  });
  // Older WebKit: wait for playback time to advance after the seek, then allow
  // a paint before pausing. 'playing' alone does not mean a frame was presented.
  v.addEventListener('timeupdate', function () {
    if (!v.requestVideoFrameCallback && sought && !v.seeking && v.readyState >= 2 && v.currentTime > target) {
      requestAnimationFrame(function () { requestAnimationFrame(finish); });
    }
  });
  v.src = __URL__;
  // Start loading/decoding immediately; seeking a paused HLS stream can stall on iOS.
  play();
})();
</script></body></html>
""".trimIndent()
