package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 回归：Android 首帧就绪但用户还没点播放时，播放引擎曾对 PREPARED 状态的 `MediaPlayer`
 * 调用 `pause()`，系统回报 `error (-38, 0)`，播放页误显示“画面加载失败”。
 */
class PlaybackMediaGateTest {
    @Test
    fun preparedButNeverStartedMustNotPause() {
        val gate = PlaybackMediaGate()
        assertFalse(gate.canPause(prepared = false), "未就绪时不能 pause")
        assertTrue(gate.needsStart(prepared = true, wantPlaying = true, hasSurface = true))
        assertFalse(gate.canPause(prepared = true), "PREPARED 状态还没 start 过，不能 pause")
    }

    @Test
    fun startRequiresPreparedWantedAndSurface() {
        val gate = PlaybackMediaGate()
        assertFalse(gate.needsStart(prepared = false, wantPlaying = true, hasSurface = true))
        assertFalse(gate.needsStart(prepared = true, wantPlaying = false, hasSurface = true))
        assertFalse(gate.needsStart(prepared = true, wantPlaying = true, hasSurface = false))
        assertTrue(gate.needsStart(prepared = true, wantPlaying = true, hasSurface = true))
    }

    @Test
    fun pauseOnlyAfterStartAndUntilStopped() {
        val gate = PlaybackMediaGate()
        gate.markStarted()
        assertTrue(gate.canPause(prepared = true))
        assertFalse(gate.needsStart(prepared = true, wantPlaying = true, hasSurface = true), "已开始不重复 start")
        gate.markStopped()
        assertFalse(gate.canPause(prepared = true), "暂停/播完/出错后不能再 pause")
        assertTrue(gate.needsStart(prepared = true, wantPlaying = true, hasSurface = true), "恢复播放要重新 start")
    }
}
