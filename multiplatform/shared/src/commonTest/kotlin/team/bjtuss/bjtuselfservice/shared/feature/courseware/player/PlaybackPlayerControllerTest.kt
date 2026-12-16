package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 用假 [PlaybackEngine] 驱动 [PlaybackPlayerController]，覆盖 PiliPlus 对齐后的状态迁移：
 * 拖动预览/顶角取消、长按常驻倍速、左右双击累加快进退、亮度/音量 HUD、全屏返回先退全屏、锁屏唤锁。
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

        override fun play() { calls += "play" }
        override fun pause() { calls += "pause" }
        override fun seekTo(millis: Int) { calls += "seekTo($millis)"; lastSeek = millis }
        override fun setRate(rate: Float) { calls += "setRate($rate)"; lastRate = rate }
        override fun selectAudio(index: Int) { calls += "selectAudio($index)"; lastAudio = index }
        override fun selectLayout(layout: Int) { calls += "selectLayout($layout)"; lastLayout = layout }
        override fun release() { calls += "release"; released = true }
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

        controller.beginScrub(120_000, originMillis = 60_000)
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

        // 引擎 seek 尚未落定时发来旧位置快照，前端必须保持目标位置不闪回！
        engine.emit(PlaybackEngineState(phase = PlaybackPhase.Playing, positionMillis = 60_400, durationMillis = 600_000))
        assertEquals(300_000, controller.state.value.positionMillis, "seek 落定前旧快照不能把进度条闪回原位")

        // 引擎真实跳到目标位置附近后恢复正常跟随
        engine.emit(PlaybackEngineState(phase = PlaybackPhase.Playing, positionMillis = 300_800, durationMillis = 600_000))
        assertEquals(300_800, controller.state.value.positionMillis)
    }

    @Test
    fun boostRateOptionsAndGestureGuideToggle() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(PlaybackEngineState(phase = PlaybackPhase.Playing, durationMillis = 600_000))

        assertEquals(2f, controller.state.value.boostRate, "默认长按倍速应为 2×")
        controller.setBoostRate(1.5f)
        assertEquals(1.5f, controller.state.value.boostRate)
        controller.boost(true)
        assertEquals(1.5f, controller.state.value.rate, "长按应使用所选的 1.5× 档位")
        controller.boost(false)
        assertEquals(1f, controller.state.value.rate)

        controller.setBoostRate(3f)
        assertEquals(3f, controller.state.value.boostRate)
        controller.setBoostRate(4f)
        assertEquals(3f, controller.state.value.boostRate, "非法长按倍速忽略")

        assertFalse(controller.state.value.showGestureGuide)
        controller.setShowGestureGuide(true)
        assertTrue(controller.state.value.showGestureGuide)
        controller.setShowGestureGuide(false)
        assertFalse(controller.state.value.showGestureGuide)
    }

    @Test
    fun cancelCornerPreventsCommitSeek() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(PlaybackEngineState(phase = PlaybackPhase.Playing, positionMillis = 60_000, durationMillis = 600_000))
        controller.beginScrub(90_000, originMillis = 60_000, showControls = false)
        controller.updateScrub(180_000)
        controller.setScrubCancelActive(true)
        assertTrue(controller.state.value.scrubCancelActive)

        controller.commitScrub()
        assertNull(controller.state.value.scrubMillis)
        assertFalse(controller.state.value.scrubCancelActive)
        assertEquals(60_000, controller.state.value.positionMillis, "取消角松手不应提交 seek")
        assertTrue(engine.calls.none { it.startsWith("seekTo") })
    }

    @Test
    fun quickSeekAccumulatesAndCommitsOnce() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(PlaybackEngineState(phase = PlaybackPhase.Playing, positionMillis = 60_000, durationMillis = 600_000))

        controller.triggerQuickSeek(PlaybackQuickSeekDirection.Forward)
        val first = controller.state.value.quickSeek!!
        assertEquals(10, first.seconds)
        assertTrue(engine.calls.none { it.startsWith("seekTo") }, "累加窗口内暂不下发 seek")

        controller.triggerQuickSeek(PlaybackQuickSeekDirection.Forward)
        val second = controller.state.value.quickSeek!!
        assertEquals(20, second.seconds)
        assertTrue(second.token > first.token)

        // 旧 token 超时不误提交
        controller.commitQuickSeek(first.token)
        assertTrue(engine.calls.none { it.startsWith("seekTo") })

        controller.commitQuickSeek(second.token)
        assertNull(controller.state.value.quickSeek)
        assertEquals(80_000, engine.lastSeek)
    }

    @Test
    fun boostSetsPersistentLongPressFlagAndRestoresNormalRate() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(PlaybackEngineState(phase = PlaybackPhase.Playing, durationMillis = 600_000))

        controller.setRate(1.5f)
        assertEquals(1.5f, controller.state.value.normalRate)
        assertEquals(1.5f, controller.state.value.rate)

        controller.boost(true, 3f)
        assertTrue(controller.state.value.longPressBoosting, "长按期间必须常驻 longPressBoosting 标记")
        assertEquals(3f, controller.state.value.rate)
        assertEquals(1.5f, controller.state.value.normalRate, "长按加速不改写正常倍速")

        controller.boost(false)
        assertFalse(controller.state.value.longPressBoosting)
        assertEquals(1.5f, controller.state.value.rate, "松手恢复正常倍速")
        assertEquals(1.5f, controller.state.value.normalRate)

        controller.setRate(2.5f)
        assertEquals(1.5f, controller.state.value.normalRate, "非白名单倍速忽略")
        assertEquals(3, engine.calls.count { it.startsWith("setRate") }, "非法倍速不下发给引擎")
    }

    @Test
    fun handleBackExitsFullscreenBeforeLeavingPage() {
        val controller = PlaybackPlayerController(engine())
        var exited = false
        controller.setFullscreen(true)
        controller.handleBack { exited = true }
        assertFalse(controller.state.value.fullscreen, "全屏时返回先退出全屏")
        assertFalse(exited, "全屏时返回不能直接关掉播放页")

        controller.handleBack { exited = true }
        assertTrue(exited, "非全屏时返回离开播放页")
    }

    @Test
    fun lockedScreenAllowsPokeLockOverlayAndExitingFullscreenUnlocks() {
        val controller = PlaybackPlayerController(engine())
        controller.setFullscreen(true)
        controller.setLocked(true)
        assertTrue(controller.state.value.locked)
        assertFalse(controller.state.value.controlsVisible)

        val tokenBefore = controller.state.value.lockRevealToken
        controller.showControls()
        assertFalse(controller.state.value.controlsVisible, "锁屏后不能显示顶底控制栏")
        controller.pokeLockOverlay()
        assertTrue(controller.state.value.lockRevealToken > tokenBefore, "锁屏后单击递增唤锁 token")
        assertFalse(controller.state.value.controlsVisible)

        controller.setFullscreen(false)
        assertFalse(controller.state.value.locked, "退出全屏自动解锁")
    }

    @Test
    fun endedAndErrorKeepControlsVisible() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(PlaybackEngineState(phase = PlaybackPhase.Ended, positionMillis = 600_000, durationMillis = 600_000))
        assertTrue(controller.state.value.controlsVisible)
        controller.play()
        assertEquals(listOf("seekTo(0)", "play"), engine.calls)

        engine.emit(PlaybackEngineState(phase = PlaybackPhase.Error, positionMillis = 42_000, durationMillis = 600_000, errorMessage = "网络不可用"))
        assertEquals("网络不可用", controller.state.value.errorMessage)
        controller.retry()
        assertEquals(PlaybackPhase.Loading, controller.state.value.phase)
        assertNull(controller.state.value.errorMessage)
    }

    @Test
    fun falseEndedMidVideoResumesWithoutSeekingToZero() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(
            PlaybackEngineState(
                phase = PlaybackPhase.Ended,
                positionMillis = 300_000,
                durationMillis = 600_000,
            ),
        )
        controller.play()
        assertTrue(engine.calls.none { it.startsWith("seekTo") }, "中途假 Ended 不能把进度重置到 00:00")
        assertTrue("play" in engine.calls)
    }

    @Test
    fun playbackReachedEndOnlyAcceptsValidTailPositions() {
        assertFalse(playbackReachedEnd(durationMillis = 0, positionMillis = 0))
        assertFalse(playbackReachedEnd(durationMillis = 600_000, positionMillis = 300_000))
        assertTrue(playbackReachedEnd(durationMillis = 600_000, positionMillis = 598_500))
        assertTrue(playbackReachedEnd(durationMillis = 600_000, positionMillis = 600_000))
    }

    @Test
    fun engineMaxRateClampsNormalAndLongPressRates() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(
            PlaybackEngineState(
                phase = PlaybackPhase.Playing,
                positionMillis = 60_000,
                durationMillis = 600_000,
                maxRate = SAFE_HLS_FAST_FORWARD_RATE,
            ),
        )
        assertEquals(SAFE_HLS_FAST_FORWARD_RATE, controller.state.value.maxRate)
        controller.setRate(3f)
        assertNull(engine.lastRate, "超过流能力的 3× 不应下发给引擎")
        controller.setRate(1.5f)
        assertEquals(1.5f, engine.lastRate)
        controller.setBoostRate(3f)
        assertEquals(2f, controller.state.value.boostRate, "不可用的 3× 长按档位应被拒绝")
        controller.boost(true, 3f)
        assertTrue(controller.state.value.longPressBoosting)
        assertEquals(2f, controller.state.value.rate)
        assertEquals(2f, engine.lastRate)
        controller.boost(false)
        assertEquals(1.5f, engine.lastRate)
    }

    @Test
    fun maxRateDowngradeClampsSelectedNormalRate() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(
            PlaybackEngineState(
                phase = PlaybackPhase.Playing,
                positionMillis = 60_000,
                durationMillis = 600_000,
                maxRate = MAX_PLAYBACK_RATE,
            ),
        )
        controller.setRate(3f)
        assertEquals(3f, engine.lastRate)
        engine.emit(
            PlaybackEngineState(
                phase = PlaybackPhase.Playing,
                positionMillis = 60_000,
                durationMillis = 600_000,
                maxRate = SAFE_HLS_FAST_FORWARD_RATE,
            ),
        )
        assertEquals(2f, controller.state.value.normalRate)
        assertEquals(2f, engine.lastRate, "能力下降后应把实际播放速度压回 2×")
    }

    @Test
    fun secondStreamAndBufferedProgress() {
        val engine = engine()
        val controller = PlaybackPlayerController(engine)
        engine.emit(
            PlaybackEngineState(
                phase = PlaybackPhase.Playing,
                positionMillis = 60_000,
                durationMillis = 600_000,
                bufferedMillis = 300_000,
                streamLabels = listOf("教师画面", "屏幕课件"),
            ),
        )
        assertEquals(0.5f, controller.state.value.bufferedProgress)
        controller.selectAudio(1)
        assertEquals(1, engine.lastAudio)
        controller.selectLayout(1)
        assertEquals(1, engine.lastLayout)
        assertEquals(listOf(PLAYBACK_LAYOUT_ALL, 0, 1), playbackLayoutOptions(2))
        assertEquals("1.0×", playbackPiliRateLabelFor(1f))
        assertEquals("1.25×", playbackPiliRateLabelFor(1.25f))
        assertEquals("2.0×", playbackPiliRateLabelFor(2f))
    }

    @Test
    fun morePanelClosesWhenControlsLock() {
        val controller = PlaybackPlayerController(engine = null)
        controller.setMorePanelVisible(true)
        assertTrue(controller.state.value.morePanelVisible)
        controller.setLocked(true)
        assertFalse(controller.state.value.morePanelVisible, "锁屏时必须收起「更多」抽屉")
        controller.setLocked(false)
        controller.setMorePanelVisible(true)
        controller.setMorePanelVisible(false)
        assertFalse(controller.state.value.morePanelVisible)
    }

    @Test
    fun formatPlayerTimeCoversMinutesAndHours() {
        assertEquals("00:00", formatPlayerTime(0))
        assertEquals("08:12", formatPlayerTime(492_000))
        assertEquals("01:02:03", formatPlayerTime(3_723_000))
        assertEquals("00:00", formatPlayerTime(-5_000))
    }
}
