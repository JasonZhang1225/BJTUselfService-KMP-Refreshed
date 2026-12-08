package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.domain.courseware.PlaybackStreamKind
import team.bjtuss.bjtuselfservice.shared.feature.courseware.MAX_IN_APP_PLAYBACK_STREAMS
import team.bjtuss.bjtuselfservice.shared.feature.courseware.togglePlaybackStreamSelection
import team.bjtuss.bjtuselfservice.shared.feature.shell.PLAYBACK_DETAIL_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.feature.shell.PLAYBACK_PLAYER_ROUTE_ID
import team.bjtuss.bjtuselfservice.shared.isNativeDetailRoute

/**
 * Wave 6 PiliPlus 手势仲裁纯逻辑回归：
 * 四边边缘保护、3:1 轴锁、左亮度/中全屏/右音量三分区、双击三分区、横滑 90s 与顶角取消、长按不被微抖打断。
 */
class PlaybackGestureArbitrationTest {
    private val width = 1000f
    private val height = 500f
    private val edgePx = 50f

    private fun arbiter(
        fullscreen: Boolean = false,
        verticalZone: PlaybackVerticalZone = PlaybackVerticalZone.Left,
        hasSystemControls: Boolean = true,
        playing: Boolean = true,
        durationMillis: Int = 600_000,
        originMillis: Int = 60_000,
        startBrightness: Float = 0.8f,
        startVolume: Float = 0.5f,
    ) = PlaybackGestureArbiter(
        PlaybackGestureContext(
            playing = playing,
            fullscreen = fullscreen,
            verticalZone = verticalZone,
            hasSystemControls = hasSystemControls,
            originMillis = originMillis,
            durationMillis = durationMillis,
            widthPx = width,
            heightPx = height,
            startBrightness = startBrightness,
            startVolume = startVolume,
        ),
    )

    @Test
    fun edgeProtectionCoversAllFourSides() {
        assertTrue(playbackSlideAllowedAt(400f, 250f, width, height, edgePx))
        assertFalse(playbackSlideAllowedAt(20f, 250f, width, height, edgePx), "左边缘留给系统返回")
        assertFalse(playbackSlideAllowedAt(980f, 250f, width, height, edgePx), "右边缘留给系统返回")
        assertFalse(playbackSlideAllowedAt(400f, 20f, width, height, edgePx), "上边缘留给通知栏")
        assertFalse(playbackSlideAllowedAt(400f, 480f, width, height, edgePx), "下边缘留给系统手势条")
    }

    @Test
    fun axisLocksByThreeToOneRatioAcrossThreeVerticalZones() {
        val slop = 8f
        assertEquals(PlaybackDragAxis.Pending, arbiter().move(6f, 4f, slop))
        assertEquals(PlaybackDragAxis.Seek, arbiter().move(40f, 10f, slop))
        // 非全屏和全屏均可三分区纵滑
        assertEquals(
            PlaybackDragAxis.Brightness,
            arbiter(fullscreen = false, verticalZone = PlaybackVerticalZone.Left).move(8f, 40f, slop),
        )
        assertEquals(
            PlaybackDragAxis.FullscreenSlide,
            arbiter(fullscreen = false, verticalZone = PlaybackVerticalZone.Center).move(8f, -40f, slop),
        )
        assertEquals(
            PlaybackDragAxis.Volume,
            arbiter(fullscreen = false, verticalZone = PlaybackVerticalZone.Right).move(8f, 40f, slop),
        )
        // 斜滑不满足 3:1 不误锁轴
        assertEquals(PlaybackDragAxis.Pending, arbiter().move(30f, 20f, slop))
        assertEquals(PlaybackDragAxis.PassThrough, arbiter(durationMillis = 0).move(40f, 10f, slop))
    }

    @Test
    fun verticalZonesAndDoubleTapZonesMatchPiliPlus() {
        assertEquals(PlaybackVerticalZone.Left, playbackVerticalZone(100f, width))
        assertEquals(PlaybackVerticalZone.Center, playbackVerticalZone(500f, width))
        assertEquals(PlaybackVerticalZone.Right, playbackVerticalZone(800f, width))

        assertEquals(PlaybackDoubleTapZone.Left, playbackDoubleTapZone(100f, width))
        assertEquals(PlaybackDoubleTapZone.Center, playbackDoubleTapZone(500f, width))
        assertEquals(PlaybackDoubleTapZone.Right, playbackDoubleTapZone(900f, width))
    }

    @Test
    fun seekCancelCornersMatchTopLeftAndTopRightTwelvePointFivePercent() {
        assertTrue(playbackInSeekCancelCorner(50f, 30f, width, height), "左上 12.5% 取消角")
        assertTrue(playbackInSeekCancelCorner(950f, 30f, width, height), "右上 12.5% 取消角")
        assertFalse(playbackInSeekCancelCorner(500f, 30f, width, height), "顶部正中不是取消角")
        assertFalse(playbackInSeekCancelCorner(50f, 250f, width, height), "中部左侧不是取消角")
    }

    @Test
    fun seekAcrossFullWidthIsNinetySeconds() {
        assertEquals(105_000, playbackSeekTarget(60_000, width / 2f, width, 600_000))
        assertEquals(150_000, playbackSeekTarget(60_000, width, width, 600_000))
        assertEquals(15_000, playbackSeekTarget(60_000, -width / 2f, width, 600_000))
        assertEquals(0, playbackSeekTarget(60_000, -width * 2f, width, 600_000))
        assertEquals(600_000, playbackSeekTarget(595_000, width, width, 600_000))
    }

    @Test
    fun longPressBoostStaysActiveThroughSmallMovements() {
        val boosted = arbiter(playing = true).apply { startBoost() }
        assertTrue(boosted.boosting)
        assertEquals(PlaybackDragAxis.Pending, boosted.move(30f, 15f, 8f), "进入长按倍速后移动不切轴也不退出")
        assertNull(boosted.seekTargetMillis)
        assertTrue(boosted.boosting)
        assertTrue(boosted.endBoost())
        assertFalse(boosted.boosting)

        val paused = arbiter(playing = false)
        assertFalse(paused.canBoost(), "暂停态不进长按倍速")
    }

    @Test
    fun verticalGesturesComputeAbsoluteBrightnessVolumeAndFullscreenSlide() {
        val dim = arbiter(verticalZone = PlaybackVerticalZone.Left, startBrightness = 0.8f)
        dim.move(2f, height * 1.5f, 8f) // PiliPlus: dy / (3 * H) = 0.5
        assertEquals(0.3f, dim.brightnessFraction ?: 0f, 1e-4f)

        val louder = arbiter(verticalZone = PlaybackVerticalZone.Right, startVolume = 0.5f)
        louder.move(2f, -height * 0.2f, 8f) // PiliPlus: dy / (0.5 * H) = 0.4
        assertEquals(0.9f, louder.volumeFraction ?: 0f, 1e-4f)

        val enterFs = arbiter(fullscreen = false, verticalZone = PlaybackVerticalZone.Center)
        enterFs.move(2f, -40f, 8f, fullscreenThresholdPx = 24f)
        assertEquals(true, enterFs.fullscreenSlideTarget)

        val exitFs = arbiter(fullscreen = true, verticalZone = PlaybackVerticalZone.Center)
        exitFs.move(2f, 40f, 8f, fullscreenThresholdPx = 24f)
        assertEquals(false, exitFs.fullscreenSlideTarget)
    }

    @Test
    fun doubleTapDispatchesZoneAndSingleTapWaitsWindow() {
        val taps = PlaybackTapArbiter(windowMillis = 300, maxDistancePx = 48f)
        assertIs<PlaybackTapResult.PendingSingle>(taps.tap(1_000, 120f, 200f, width))
        val leftDouble = assertIs<PlaybackTapResult.DoubleTap>(taps.tap(1_180, 125f, 198f, width))
        assertEquals(PlaybackDoubleTapZone.Left, leftDouble.zone)

        assertIs<PlaybackTapResult.PendingSingle>(taps.tap(2_000, 880f, 200f, width))
        val rightDouble = assertIs<PlaybackTapResult.DoubleTap>(taps.tap(2_150, 882f, 202f, width))
        assertEquals(PlaybackDoubleTapZone.Right, rightDouble.zone)
    }

    @Test
    fun controlsAutoHideRespectsLongPressAndScrub() {
        val playing = PlaybackPlayerState(phase = PlaybackPhase.Playing, positionMillis = 60_000, durationMillis = 600_000)
        assertTrue(playbackControlsAutoHideAllowed(playing))
        assertFalse(playbackControlsAutoHideAllowed(playing.copy(longPressBoosting = true)), "长按倍速时不自动隐藏控制栏")
        assertFalse(playbackControlsAutoHideAllowed(playing.copy(showGestureGuide = true)), "学习手势遮罩打开时不自动隐藏控制栏")
        assertFalse(playbackControlsAutoHideAllowed(playing.copy(scrubMillis = 120_000)))
        assertFalse(playbackControlsAutoHideAllowed(playing.copy(locked = true)))
        assertFalse(playbackControlsAutoHideAllowed(playing.copy(phase = PlaybackPhase.Ready)))
        assertEquals("+15s", playbackSeekDeltaLabel(15_000))
        assertEquals("-10s", playbackSeekDeltaLabel(-10_000))
        assertEquals("62%", playbackPercentLabel(0.62f))
    }

    @Test
    fun streamSelectionCapsAtTwoOnMobileAndAllowsUnlimitedForDownload() {
        val initial = setOf(PlaybackStreamKind.TEACHER, PlaybackStreamKind.SCREEN)
        val blocked = togglePlaybackStreamSelection(initial, PlaybackStreamKind.STUDENT, MAX_IN_APP_PLAYBACK_STREAMS)
        assertEquals(initial, blocked, "移动端选满 2 路后禁止勾选第 3 路")

        val afterUnselect = togglePlaybackStreamSelection(initial, PlaybackStreamKind.TEACHER, MAX_IN_APP_PLAYBACK_STREAMS)
        assertEquals(setOf(PlaybackStreamKind.SCREEN), afterUnselect, "已选画面允许取消勾选")

        val replaced = togglePlaybackStreamSelection(afterUnselect, PlaybackStreamKind.STUDENT, MAX_IN_APP_PLAYBACK_STREAMS)
        assertEquals(setOf(PlaybackStreamKind.SCREEN, PlaybackStreamKind.STUDENT), replaced, "取消一路后允许选另一路")

        val desktopUnlimited = togglePlaybackStreamSelection(initial, PlaybackStreamKind.STUDENT, maxSelectable = null)
        assertEquals(3, desktopUnlimited.size, "桌面端下载仍允许选择 3 路")
    }

    @Test
    fun nativeDetailRouteWhitelistAllowsPlaybackDetailAndPlayer() {
        assertTrue(isNativeDetailRoute(PLAYBACK_DETAIL_ROUTE_ID), "紧凑端/平板小窗必须允许原生打开回放课节详情")
        assertTrue(isNativeDetailRoute(PLAYBACK_PLAYER_ROUTE_ID), "紧凑端/平板小窗必须允许原生打开独立播放页")
    }
}
