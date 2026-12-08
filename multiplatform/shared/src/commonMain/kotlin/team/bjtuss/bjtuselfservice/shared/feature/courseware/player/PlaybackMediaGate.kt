package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

/**
 * 系统媒体播放器的“开始/暂停”门控。
 *
 * Android `MediaPlayer.pause()` 只允许在 STARTED/PAUSED 状态调用。页面刚打开时两路都已
 * PREPARED、但用户还没点播放，此时任何一次 `pause()` 都会被系统当成非法操作，并向
 * `OnErrorListener` 回报 `-38`（INVALID_OPERATION），播放页就误显示“画面加载失败”。
 *
 * 这里把“只有真正开始过才能暂停”的规则收敛成纯 Kotlin，Android 引擎共用，桌面测试可覆盖。
 */
internal class PlaybackMediaGate {
    var started = false
        private set

    /** 已就绪、想播、有画面，且还没有真正开始：需要调用 `start()`。 */
    fun needsStart(prepared: Boolean, wantPlaying: Boolean, hasSurface: Boolean): Boolean =
        prepared && wantPlaying && hasSurface && !started

    /** 只有真正开始过才允许 `pause()`；PREPARED/已就绪未播时直接忽略。 */
    fun canPause(prepared: Boolean): Boolean = prepared && started

    fun markStarted() {
        started = true
    }

    fun markStopped() {
        started = false
    }
}
