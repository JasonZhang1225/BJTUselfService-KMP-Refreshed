package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Wave 6 手势仲裁的纯逻辑回归：边缘、轴锁定、90 秒换算、长按、单击延迟与锁屏失效。
 * 不依赖 Compose 运行时，`shared:desktopTest` 与 iOS 测试都能跑。
 */
class PlaybackGestureArbitrationTest {
    private val width = 1000f
    private val height = 500f
    private val edgePx = 72f

    private fun arbiter(
        fullscreen: Boolean = false,
        leftHalf: Boolean = true,
        playing: Boolean = true,
        durationMillis: Int = 600_000,
        originMillis: Int = 60_000,
    ) = PlaybackGestureArbiter(
        PlaybackGestureContext(
            playing = playing,
            fullscreen = fullscreen,
            leftHalf = leftHalf,
            originMillis = originMillis,
            durationMillis = durationMillis,
            widthPx = width,
            heightPx = height,
            startBrightness = 1f,
        ),
    )

    @Test
    fun edgeMarginAndLockedScreenDoNotTakeOver() {
        assertTrue(playbackGestureAcceptsStart(400f, width, edgePx, locked = false))
        assertFalse(playbackGestureAcceptsStart(40f, width, edgePx, locked = false), "左边缘留给系统返回")
        assertFalse(playbackGestureAcceptsStart(980f, width, edgePx, locked = false), "右边缘留给系统返回")
        // 锁屏后单击/双击/横滑/纵滑全部失效，只有锁按钮还能点（由 chrome 自己处理）。
        listOf(0f, 40f, 400f, 960f, 1000f).forEach { x ->
            assertFalse(playbackGestureAcceptsStart(x, width, edgePx, locked = true), "锁屏后 $x 处也必须失效")
        }
    }

    @Test
    fun axisLocksByOnePointTwoRatio() {
        val slop = 8f
        assertEquals(
            PlaybackDragAxis.Pending,
            arbiter().move(6f, 4f, slop),
            "slop 内保持 Pending",
        )
        assertEquals(PlaybackDragAxis.Seek, arbiter().move(40f, 10f, slop))
        assertEquals(PlaybackDragAxis.Brightness, arbiter(fullscreen = true, leftHalf = true).move(10f, 40f, slop))
        assertEquals(PlaybackDragAxis.Volume, arbiter(fullscreen = true, leftHalf = false).move(10f, 40f, slop))
        assertEquals(
            PlaybackDragAxis.PassThrough,
            arbiter(fullscreen = false).move(10f, 40f, slop),
            "非全屏纵滑不接管，让页面继续滚动",
        )
        assertEquals(
            PlaybackDragAxis.Pending,
            arbiter(fullscreen = true).move(24f, 24f, slop),
            "两个方向都不满足 1.2 倍时继续观察，不误判",
        )
        assertEquals(
            PlaybackDragAxis.PassThrough,
            arbiter(durationMillis = 0).move(40f, 10f, slop),
            "没有时长时横滑也没有意义，交给页面",
        )
    }

    @Test
    fun seekAcrossFullWidthIsNinetySeconds() {
        // 屏幕宽度 = 90 秒，1 秒步进。
        assertEquals(105_000, playbackSeekTarget(60_000, width / 2f, width, 600_000), "半屏 = 45 秒")
        assertEquals(150_000, playbackSeekTarget(60_000, width, width, 600_000), "整屏 = 90 秒")
        assertEquals(15_000, playbackSeekTarget(60_000, -width / 2f, width, 600_000), "反向半屏 = -45 秒")
        assertEquals(0, playbackSeekTarget(60_000, -width * 2f, width, 600_000), "越界夹到 0")
        assertEquals(600_000, playbackSeekTarget(595_000, width, width, 600_000), "越界夹到时长")
        assertEquals(60_000, playbackSeekTarget(60_000, 2f, width, 600_000), "1 px 小于半秒，四舍五入回原位")
        assertEquals(61_000, playbackSeekTarget(60_000, 6f, width, 600_000), "540ms 进位到 1 秒")
        assertEquals(0, playbackSeekTarget(0, 0f, width, 600_000))
        assertEquals(0, playbackSeekTarget(0, 0f, 0f, 0), "没有时长时不除零")
    }

    @Test
    fun longPressOnlyBoostsWhilePlayingAndStill() {
        val playing = arbiter(playing = true)
        assertTrue(playing.canBoost())
        assertTrue(playing.startBoost())
        assertTrue(playing.boosting)
        assertFalse(playing.canBoost(), "已经加速时不能再次进入")
        assertTrue(playing.endBoost())
        assertFalse(playing.boosting)
        assertFalse(playing.endBoost(), "重复恢复不重复下发 setRate")

        val paused = arbiter(playing = false)
        assertFalse(paused.canBoost(), "暂停时不进入加速")
        assertFalse(paused.startBoost())

        val moving = arbiter()
        moving.move(40f, 4f, 8f)
        assertFalse(moving.canBoost(), "已经横滑的手势不再进入加速")
    }

    @Test
    fun boostIgnoresFurtherMovement() {
        val boosted = arbiter().apply { startBoost() }
        assertEquals(PlaybackDragAxis.Pending, boosted.move(80f, 10f, 8f), "加速中位移不切换成 seek")
        assertNull(boosted.seekTargetMillis)
        assertTrue(boosted.boosting)
    }

    @Test
    fun verticalGesturesMapToBrightnessAndVolume() {
        val brightness = arbiter(fullscreen = true, leftHalf = true)
        brightness.move(2f, -height, 8f) // 向上滑满一屏
        assertEquals(1f, brightness.brightnessFraction ?: 0f, 1e-4f, "从满亮度继续上滑保持在 100%")

        val dim = arbiter(fullscreen = true, leftHalf = true)
        dim.move(2f, height * 0.5f, 8f) // 向下滑半屏
        assertEquals(0.8f, dim.brightnessFraction ?: 0f, 1e-4f, "半屏 = 20% 亮度变化")

        val louder = arbiter(fullscreen = true, leftHalf = false)
        louder.move(2f, -height * 0.5f, 8f)
        assertEquals(0.5f, louder.volumeDelta, 1e-4f, "半屏 = +50% 音量")

        val quieter = arbiter(fullscreen = true, leftHalf = false)
        quieter.move(2f, height, 8f)
        assertEquals(-1f, quieter.volumeDelta, 1e-4f, "一屏 = -100%，夹在 -1")
    }

    @Test
    fun singleTapWaitsForDoubleTapWindow() {
        val taps = PlaybackTapArbiter(windowMillis = 300, maxDistancePx = 48f)
        val first = taps.tap(1_000, 100f, 100f)
        assertIs<PlaybackTapResult.PendingSingle>(first)
        assertEquals(300L, first.timeoutMillis, "单击必须等到双击窗口结束")
        assertTrue(taps.hasPending)

        val second = taps.tap(1_200, 104f, 96f)
        assertIs<PlaybackTapResult.DoubleTap>(second, "300ms 内、位移 ≤ 24dp 的第二次抬起是双击")
        assertFalse(taps.hasPending)
    }

    @Test
    fun farAwayOrLateSecondTapStartsANewWindow() {
        val taps = PlaybackTapArbiter(windowMillis = 300, maxDistancePx = 48f)
        assertIs<PlaybackTapResult.PendingSingle>(taps.tap(1_000, 100f, 100f))
        assertIs<PlaybackTapResult.PendingSingle>(
            taps.tap(1_500, 100f, 100f),
            "超过 300ms 是新的单击，不是双击",
        )

        val far = PlaybackTapArbiter(windowMillis = 300, maxDistancePx = 48f)
        assertIs<PlaybackTapResult.PendingSingle>(far.tap(1_000, 100f, 100f))
        assertIs<PlaybackTapResult.PendingSingle>(
            far.tap(1_100, 300f, 300f),
            "第二次抬起离第一次太远，不算双击",
        )

        val cancelled = PlaybackTapArbiter(windowMillis = 300, maxDistancePx = 48f)
        assertIs<PlaybackTapResult.PendingSingle>(cancelled.tap(1_000, 100f, 100f))
        cancelled.cancel()
        assertFalse(cancelled.hasPending)
        assertIs<PlaybackTapResult.PendingSingle>(
            cancelled.tap(1_100, 100f, 100f),
            "取消（滑动/长按/锁屏）后的下一次轻点重新计时",
        )
    }

    @Test
    fun controlsAutoHideOnlyWhilePlayingAndIdle() {
        val playing = PlaybackPlayerState(
            phase = PlaybackPhase.Playing,
            positionMillis = 60_000,
            durationMillis = 600_000,
        )
        assertTrue(playbackControlsAutoHideAllowed(playing), "播放中且无交互：3 秒后隐藏")
        assertTrue(
            playbackControlsAutoHideAllowed(playing.copy(phase = PlaybackPhase.Buffering)),
            "缓冲时仍保留播放意图，同样计时",
        )
        assertFalse(
            playbackControlsAutoHideAllowed(playing.copy(scrubMillis = 120_000)),
            "拖动进度条时不隐藏",
        )
        assertFalse(playbackControlsAutoHideAllowed(playing.copy(locked = true)), "锁屏由锁按钮独占")
        assertFalse(playbackControlsAutoHideAllowed(playing.copy(controlsVisible = false)))
        assertFalse(playbackControlsAutoHideAllowed(playing.copy(phase = PlaybackPhase.Ready)), "暂停时常显")
        assertFalse(playbackControlsAutoHideAllowed(playing.copy(phase = PlaybackPhase.Ended)), "结束后要留重播入口")
        assertFalse(playbackControlsAutoHideAllowed(playing.copy(phase = PlaybackPhase.Error)), "出错要留重试入口")
        assertFalse(
            playbackControlsAutoHideAllowed(playing.copy(rate = 2f, normalRate = 1f)),
            "长按加速进行中不隐藏控制层",
        )
        assertFalse(playbackControlsAutoHideAllowed(playing, interacting = true), "正在点按不计时")
        assertFalse(playbackControlsAutoHideAllowed(playing, menuOpen = true), "菜单打开不计时")
        assertEquals(3_000L, PlaybackPlayerTokens.controlsAutoHideMillis, "控制层 3 秒自动隐藏")
    }

    @Test
    fun percentLabels() {
        assertEquals("62%", playbackPercentLabel(0.62f))
        assertEquals("100%", playbackPercentLabel(1.4f))
        assertEquals("+23%", playbackSignedPercentLabel(0.23f))
        assertEquals("-10%", playbackSignedPercentLabel(-0.1f))
    }
}
