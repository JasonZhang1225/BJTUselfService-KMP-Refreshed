package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 课程卡前景花瓣与背景水印的角速度脉冲衰减单元测试：
 *
 * 1. 单次点击总额外转角：前景约 40°（35°..45°）、背景约 24°（18°..28°），绝不大角度甩圈；
 * 2. 700~900ms 内指数柔和回落回基准转速（剩余增量 < 5%），无硬刹停；
 * 3. 快速连续点击平滑累加并封顶，全程顺时针单调推进，不回弹。
 */
class PetalSpinPulseTest {
    @Test fun singleTapForegroundAndBackdropTotalsStayInTargetRanges() {
        val fgTotal = ForegroundPetalSpinSpec.singleTapTotalDegrees
        val bgTotal = BackdropSpinSpec.singleTapTotalDegrees
        assertTrue(fgTotal in 35f..45f, "前景单次额外转角应在 35..45°，实际 $fgTotal")
        assertTrue(bgTotal in 18f..28f, "背景单次额外转角应在 18..28°，实际 $bgTotal")
        assertTrue(bgTotal < fgTotal, "背景应比前景更稳重克制：bg=$bgTotal fg=$fgTotal")
    }

    @Test fun singleTapDecaysSmoothlyWithinSettlingWindow() {
        val fg = PetalSpinStepper(spec = ForegroundPetalSpinSpec)
        val bg = PetalSpinStepper(spec = BackdropSpinSpec)
        fg.addImpulse()
        bg.addImpulse()

        val dt = 1f / 60f
        var fgExtra = 0f
        var bgExtra = 0f
        // 模拟 54 帧 = 900ms，纯脉冲（baseDegPerSec = 0）下的逐帧增量必须严格单调递减且为正。
        var prevFgStep = Float.MAX_VALUE
        var prevBgStep = Float.MAX_VALUE
        repeat(54) {
            val fgStep = fg.step(baseDegPerSec = 0f, dtSeconds = dt)
            val bgStep = bg.step(baseDegPerSec = 0f, dtSeconds = dt)
            assertTrue(fgStep > 0f && fgStep <= prevFgStep, "前景脉冲应快入慢出顺时针单调衰减: prev=$prevFgStep cur=$fgStep")
            assertTrue(bgStep > 0f && bgStep <= prevBgStep, "背景脉冲应快入慢出顺时针单调衰减: prev=$prevBgStep cur=$bgStep")
            prevFgStep = fgStep
            prevBgStep = bgStep
            fgExtra += fgStep
            bgExtra += bgStep
        }

        // 900ms 时已完成 95%+，总转角落在克制区间内。
        assertTrue(fgExtra in 35f..45f, "900ms 时前景累计转角应约 40°，实际 $fgExtra")
        assertTrue(bgExtra in 18f..28f, "900ms 时背景累计转角应约 24°，实际 $bgExtra")
        assertTrue(
            fg.boostDegPerSec < ForegroundPetalSpinSpec.impulseDegPerSec * 0.05f,
            "900ms 后前景额外角速度应回落到 5% 以内，实际 ${fg.boostDegPerSec}",
        )
        assertTrue(
            bg.boostDegPerSec < BackdropSpinSpec.impulseDegPerSec * 0.05f,
            "900ms 后背景额外角速度应回落到 5% 以内，实际 ${bg.boostDegPerSec}",
        )

        // 再继续 2 秒，boost 应清零。
        repeat(120) {
            fg.step(baseDegPerSec = 0f, dtSeconds = dt)
            bg.step(baseDegPerSec = 0f, dtSeconds = dt)
        }
        assertFalse(fg.isBoosting)
        assertFalse(bg.isBoosting)
        assertEquals(0f, fg.boostDegPerSec)
        assertEquals(0f, bg.boostDegPerSec)
    }

    @Test fun rapidConsecutiveTapsAccumulateSmoothlyAndCapWithoutRebound() {
        val fg = PetalSpinStepper(spec = ForegroundPetalSpinSpec)
        val dt = 1f / 60f
        var cumulativeDelta = 0f
        // 每 150ms（9 帧）快速连点一次，共点 8 次。
        repeat(8) {
            fg.addImpulse()
            assertTrue(
                fg.boostDegPerSec <= ForegroundPetalSpinSpec.maxBoostDegPerSec,
                "连点额外角速度不得超过上限：${fg.boostDegPerSec}",
            )
            repeat(9) {
                val delta = fg.step(baseDegPerSec = PETAL_BASE_SPIN_DEG_PER_SEC, dtSeconds = dt)
                assertTrue(delta > 0f, "连点过程中每帧都必须顺时针推进，不得停顿或回弹：delta=$delta")
                cumulativeDelta += delta
            }
        }
        // 停点后回落到基准转速，不打断原有 18°/s 旋转。
        repeat(120) {
            val delta = fg.step(baseDegPerSec = PETAL_BASE_SPIN_DEG_PER_SEC, dtSeconds = dt)
            assertTrue(delta > 0f)
            cumulativeDelta += delta
        }
        assertEquals(0f, fg.boostDegPerSec)
        val steadyDelta = fg.step(baseDegPerSec = PETAL_BASE_SPIN_DEG_PER_SEC, dtSeconds = dt)
        assertEquals(PETAL_BASE_SPIN_DEG_PER_SEC * dt, steadyDelta, 0.001f)
        assertTrue(cumulativeDelta < 450f, "连续快速点 8 次也不应疯狂甩多圈，总转角 $cumulativeDelta")
    }

    @Test fun frameRateIndependenceMatchesAnalyticalIntegral() {
        val highFps = PetalSpinStepper(spec = ForegroundPetalSpinSpec)
        val lowFps = PetalSpinStepper(spec = ForegroundPetalSpinSpec)
        highFps.addImpulse()
        lowFps.addImpulse()

        // 120fps vs 20fps 同走 1.5 秒，总转角应高度一致。
        var highTotal = 0f
        var lowTotal = 0f
        repeat(180) { highTotal += highFps.step(0f, 1f / 120f) }
        repeat(30) { lowTotal += lowFps.step(0f, 1f / 20f) }
        assertEquals(highTotal, lowTotal, 0.05f)
    }
}
