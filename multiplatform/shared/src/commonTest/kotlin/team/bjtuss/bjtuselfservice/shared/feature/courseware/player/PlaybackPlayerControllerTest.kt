package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 用假 [PlaybackEngine] 驱动 [PlaybackPlayerController]，覆盖状态迁移与“拖动只预览、松手提交一次”。
 *
 * 注意：冻结的 [PlaybackPhase] 没有 `Seeking` 分支（调研里的 “Playing → Seeking → Playing”
 * 由 `state.scrubMillis != null` 表达），因此 seek 中途断言预览位置，提交后断言只下发一次 seekTo。
 */
class PlaybackPlayerControllerTest {
    private class FakeEngine(initial: PlaybackEngineState = PlaybackEngineState()) : PlaybackEngine {
        val calls = mutableListOf<String>()
        var snapshot = initial
        var lastSeek: Int? = null
        var lastRate: Float? = null
        var lastAudio: Int? = null
        var lastLayout: Int? = null
        var released = false
        private var observer: ((PlaybackEngineState) -> Unit)? = null

        fun emit(state: PlaybackEngineState) {
            snapshot = state
            observer?.invoke(state)
        }

        override fun observe(onState: (PlaybackEngineState) -> Unit) {
            observer = onState
            onState(snapshot)
        }

        override fun play() {
            calls += "play"
        }

        override fun pause() {
            calls += "pause"
        }

        override fun seekTo(millis: Int) {
            calls += "seekTo($millis)"
            lastSeek = millis
        }

        override fun setRate(rate: Float) {
            calls += "setRate($rate)"
            lastRate = rate
        }

        override fun selectAudio(index: Int) {
            calls += "selectAudio($index)"
            lastAudio = index
        }

        override fun selectLayout(layout: Int) {
            calls += "selectLayout($layout)"
            lastLayout = layout
        }

        override fun release() {
            calls += "release"
            released = true
        }
    }

    private fun engine(): FakeEngine = FakeEngine(PlaybackEngineState(phase = PlaybackPhase.Loading))

    @Test
    fun loadingReadyPlayingThenScrubCommitsASingleSeek() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        assertEquals(PlaybackPhase.Loading, controller.state.value.phase)

        engine.emit(PlaybackEngineState(phase = PlaybackPhase.Ready, durationMillis = 600_000))
        assertEquals(PlaybackPhase.Ready, controller.state.value.phase)
        assertFalse(controller.state.value.playing)

        engine.emit(
            PlaybackEngineState(
                phase = PlaybackPhase.Playing,
                positionMillis = 60_000,
                durationMillis = 600_000,
                streamLabels = listOf("教师画面", "屏幕课件"),
            ),
        )
        assertTrue(controller.state.value.playing)
        assertTrue(controller.state.value.controlsVisible)
        assertTrue(controller.state.value.hasSecondStream)

        // 拖动只预览：位置不动、不下发 seek。
        controller.beginScrub(120_000)
        controller.updateScrub(300_000)
        assertEquals(300_000, controller.state.value.scrubMillis)
        assertEquals(300_000, controller.state.value.displayPositionMillis)
        assertEquals(60_000, controller.state.value.positionMillis)
        assertTrue(engine.calls.none { it.startsWith("seekTo") }, "拖动中不能 seek")

        controller.commitScrub()
        assertNull(controller.state.value.scrubMillis)
        assertEquals(1, engine.calls.count { it.startsWith("seekTo") }, "松手只提交一次 seek")
        assertEquals(300_000, engine.lastSeek)
        assertEquals(300_000, controller.state.value.positionMillis)

        engine.emit(
            PlaybackEngineState(
                phase = PlaybackPhase.Playing,
                positionMillis = 300_500,
                durationMillis = 600_000,
            ),
        )
        assertEquals(PlaybackPhase.Playing, controller.state.value.phase)
        assertEquals(300_500, controller.state.value.positionMillis)
    }

    @Test
    fun cancelScrubKeepsPosition() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(PlaybackEngineState(phase = PlaybackPhase.Playing, positionMillis = 60_000, durationMillis = 600_000))
        controller.beginScrub(90_000)
        controller.updateScrub(400_000)
        controller.cancelScrub()
        assertNull(controller.state.value.scrubMillis)
        assertEquals(60_000, controller.state.value.positionMillis)
        assertTrue(engine.calls.none { it.startsWith("seekTo") })
    }

    @Test
    fun endedReplaysFromZero() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(PlaybackEngineState(phase = PlaybackPhase.Ended, positionMillis = 600_000, durationMillis = 600_000))
        assertEquals(PlaybackPhase.Ended, controller.state.value.phase)
        assertTrue(controller.state.value.controlsVisible, "播放结束后控制层必须可见，用户才找得到重播")

        controller.play()
        assertEquals(listOf("seekTo(0)", "play"), engine.calls)
    }

    @Test
    fun errorRetryRestartsLoadingAndClearsMessage() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(
            PlaybackEngineState(
                phase = PlaybackPhase.Error,
                positionMillis = 42_000,
                durationMillis = 600_000,
                errorMessage = "网络不可用",
            ),
        )
        assertEquals("网络不可用", controller.state.value.errorMessage)
        assertTrue(controller.state.value.controlsVisible)

        controller.retry()
        assertEquals(PlaybackPhase.Loading, controller.state.value.phase)
        assertNull(controller.state.value.errorMessage)
        assertEquals(listOf("seekTo(42000)", "play"), engine.calls)
    }

    @Test
    fun boostDoesNotOverwriteNormalRate() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(PlaybackEngineState(phase = PlaybackPhase.Playing, durationMillis = 600_000))

        controller.setRate(1.5f)
        assertEquals(1.5f, controller.state.value.normalRate)
        assertEquals(1.5f, controller.state.value.rate)

        controller.boost(true, 3f)
        assertEquals(3f, controller.state.value.rate)
        assertEquals(1.5f, controller.state.value.normalRate, "长按加速不改写正常倍速")
        assertEquals(PlaybackHintKind.Rate, controller.state.value.hint?.kind)
        assertEquals("3× 播放中", controller.state.value.hint?.text)

        controller.boost(false)
        assertEquals(1.5f, controller.state.value.rate, "松手恢复正常倍速")
        assertEquals(1.5f, controller.state.value.normalRate)

        controller.setRate(2.5f)
        assertEquals(1.5f, controller.state.value.normalRate, "菜单只有 0.75/1/1.25/1.5/2，其他值忽略")
        assertEquals(3, engine.calls.count { it.startsWith("setRate") }, "非法倍速不下发给引擎")
    }

    @Test
    fun seekClampsToDuration() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(PlaybackEngineState(phase = PlaybackPhase.Ready, durationMillis = 600_000))
        controller.seekTo(-100)
        assertEquals(0, controller.state.value.positionMillis)
        controller.seekTo(999_999)
        assertEquals(600_000, controller.state.value.positionMillis)
    }

    @Test
    fun lockedScreenDisablesControlsAndExitingFullscreenUnlocks() {
        val controller = PlaybackPlayerController(engine())
        controller.setFullscreen(true)
        assertTrue(controller.state.value.fullscreen)
        controller.setLocked(true)
        assertTrue(controller.state.value.locked)
        assertFalse(controller.state.value.controlsVisible)

        controller.showControls()
        assertFalse(controller.state.value.controlsVisible, "锁屏后单击不能显示控制层")
        controller.toggleControls()
        assertFalse(controller.state.value.controlsVisible)
        controller.hideControls()

        controller.setLocked(false)
        assertFalse(controller.state.value.locked)
        assertTrue(controller.state.value.controlsVisible)

        controller.setFullscreen(false)
        assertFalse(controller.state.value.fullscreen)

        controller.setLocked(true)
        controller.setFullscreen(false)
        assertFalse(controller.state.value.locked, "退出全屏会解锁，避免留在无法操作的界面")
    }

    @Test
    fun secondStreamSwitchesAudioAndLayout() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(
            PlaybackEngineState(
                phase = PlaybackPhase.Playing,
                durationMillis = 600_000,
                streamLabels = listOf("教师画面", "屏幕课件"),
                audioIndex = 0,
            ),
        )
        assertTrue(controller.state.value.hasSecondStream)
        controller.selectAudio(1)
        assertEquals(1, engine.lastAudio)
        controller.selectLayout(1)
        assertEquals(1, engine.lastLayout)
        assertEquals(listOf(PLAYBACK_LAYOUT_ALL, 0, 1), playbackLayoutOptions(2))
    }

    @Test
    fun bufferedProgressUsesEngineSnapshot() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(
            PlaybackEngineState(
                phase = PlaybackPhase.Playing,
                positionMillis = 60_000,
                durationMillis = 600_000,
                bufferedMillis = 300_000,
            ),
        )
        assertEquals(0.5f, controller.state.value.bufferedProgress)
        engine.emit(
            PlaybackEngineState(
                phase = PlaybackPhase.Playing,
                positionMillis = 60_000,
                durationMillis = 600_000,
            ),
        )
        assertEquals(0f, controller.state.value.bufferedProgress, "引擎没回报缓冲时不画缓冲段")
    }

    @Test
    fun releaseForwardsToEngine() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        controller.release()
        assertTrue(engine.released)
    }

    @Test
    fun formatPlayerTimeCoversMinutesAndHours() {
        assertEquals("00:00", formatPlayerTime(0))
        assertEquals("08:12", formatPlayerTime(492_000))
        assertEquals("01:02:03", formatPlayerTime(3_723_000))
        assertEquals("00:00", formatPlayerTime(-5_000))
    }
}
