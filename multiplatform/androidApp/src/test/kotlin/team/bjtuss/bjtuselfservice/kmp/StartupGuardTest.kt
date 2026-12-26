package team.bjtuss.bjtuselfservice.kmp

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StartupGuardTest {
    @Test
    fun allowReissueOnlyAfterRestartAndRemoval() {
        val version = "a".repeat(32)
        assertTrue(StartupGuard.clearedAfterWithdrawal(null, null))
        assertTrue(StartupGuard.clearedAfterWithdrawal(null, ""))
        assertFalse(StartupGuard.clearedAfterWithdrawal(null, version))
        assertFalse(StartupGuard.clearedAfterWithdrawal(version, ""))
        assertFalse(StartupGuard.clearedAfterWithdrawal(version, null))
        assertFalse(StartupGuard.clearedAfterWithdrawal(null, " "))
    }
}
