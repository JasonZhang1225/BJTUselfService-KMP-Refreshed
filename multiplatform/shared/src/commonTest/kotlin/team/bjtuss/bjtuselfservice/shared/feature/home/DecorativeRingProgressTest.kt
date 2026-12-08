package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 降级端花瓣环的纯逻辑：课前消耗（满 → 空）、课中累积（空 → 满），
 * 以及窗口边界、结束时刻和越界时间戳的保护。
 */
class DecorativeRingProgressTest {
    private val target = LiveActivityTarget(
        id = "2026-12-08|480|600|测试",
        date = LocalDate(2026, 12, 8),
        name = "测试",
        place = "",
        teacher = "",
        startMinute = 8 * 60,
        endMinute = 10 * 60,
        color = 0x4F6FD8,
        kind = "required",
    )

    private fun progress(nowMinute: Int?, leadMinutes: Int = DECORATIVE_PRE_CLASS_WINDOW_MINUTES) =
        decorativeRingProgress(target, nowMinute, leadMinutes)

    private fun assertFraction(expected: Float, actual: DecorativeRingProgress?) {
        assertEquals(expected, actual?.fraction ?: Float.NaN, 0.0001f)
        assertEquals(360f * expected, actual?.sweepDegrees ?: Float.NaN, 0.01f)
    }

    @Test fun upcomingConsumesFromFullToEmpty() {
        // 20 分钟窗口：进入窗口的那一刻满圈，随后按剩余时间递减。
        assertEquals(DecorativeRingPhase.UPCOMING, progress(460)?.phase)
        assertFraction(1f, progress(460))
        assertFraction(0.75f, progress(465))
        assertFraction(0.5f, progress(470))
        assertFraction(0.25f, progress(475))
        assertFraction(0.05f, progress(479))
        // 开课瞬间从课前 0% 接上课中 0%，不跳变也不出现负角度。
        assertEquals(DecorativeRingPhase.ONGOING, progress(480)?.phase)
        assertFraction(0f, progress(480))
    }

    @Test fun ongoingAccumulatesFromEmptyToFull() {
        assertFraction(0f, progress(480))
        assertFraction(0.25f, progress(510))
        assertFraction(0.5f, progress(540))
        assertFraction(0.75f, progress(570))
        // 结束时刻是课中累积的 100%；再往后才退回时钟。
        assertEquals(DecorativeRingPhase.ONGOING, progress(600)?.phase)
        assertFraction(1f, progress(600))
    }

    @Test fun outsideWindowFallsBackToClock() {
        assertNull(progress(459))
        assertNull(progress(601))
        assertNull(progress(null))
        assertNull(progress(-1))
        assertNull(progress(24 * 60))
        assertNull(progress(Int.MIN_VALUE))
        assertNull(progress(Int.MAX_VALUE))
    }

    @Test fun configuredLeadWindowChangesDenominator() {
        // 用户把窗口改成 10 分钟时，分母和触发点都跟着变。
        assertNull(progress(469, leadMinutes = 10))
        assertFraction(1f, progress(470, leadMinutes = 10))
        assertFraction(0.5f, progress(475, leadMinutes = 10))
        assertFraction(0.1f, progress(479, leadMinutes = 10))
        // 非法窗口不会除零。
        assertFraction(1f, progress(479, leadMinutes = 0))
        assertFraction(1f, progress(479, leadMinutes = -5))
    }

    @Test fun degenerateRangeNeverProducesNaNOrNegativeSweep() {
        val zeroLength = target.copy(startMinute = 600, endMinute = 600)
        assertFraction(0f, decorativeRingProgress(zeroLength, 600))
        assertNull(decorativeRingProgress(zeroLength, 601))

        val reversed = target.copy(startMinute = 600, endMinute = 480)
        assertNull(decorativeRingProgress(reversed, 600))
        // 课前只以 start 为锚点，不被异常的 end 影响。
        assertFraction(0.25f, decorativeRingProgress(reversed, 595))
    }

    @Test fun fractionsStayWithinUnitIntervalAcrossTheDay() {
        for (minute in 0 until 24 * 60) {
            val ring = decorativeRingProgress(target, minute) ?: continue
            assertTrue(ring.fraction in 0f..1f, "fraction out of range at $minute: ${ring.fraction}")
            assertTrue(ring.sweepDegrees in 0f..360f, "sweep out of range at $minute: ${ring.sweepDegrees}")
            assertTrue(!ring.fraction.isNaN(), "fraction is NaN at $minute")
        }
    }
}
