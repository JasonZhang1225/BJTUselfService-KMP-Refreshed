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

    @Test
    fun retryCleanOnlyWhenMainProcessRunsBaseWithWithdrawnCandidate() {
        val version = "a".repeat(32)
        assertTrue(StartupGuard.shouldRetryClean(true, true, null, version))
        assertFalse(StartupGuard.shouldRetryClean(false, true, null, version))
        assertFalse(StartupGuard.shouldRetryClean(true, false, null, version))
        assertFalse(StartupGuard.shouldRetryClean(true, true, version, version))
        assertFalse(StartupGuard.shouldRetryClean(true, true, null, null))
        assertFalse(StartupGuard.shouldRetryClean(true, true, null, ""))
    }

    @Test
    fun countsMainThreadOrHotfixRuleCrashesOnly() {
        val unrelated = RuntimeException("background boom").apply {
            stackTrace = arrayOf(
                StackTraceElement("okhttp3.RealCall", "execute", "RealCall.kt", 100),
            )
        }
        assertTrue(StartupGuard.shouldCountCrash(true, unrelated))
        assertTrue(StartupGuard.shouldCountCrash(true, null))
        assertFalse(StartupGuard.shouldCountCrash(false, unrelated))
        assertFalse(StartupGuard.shouldCountCrash(false, null))

        val hotfixRuleCrash = RuntimeException("rule boom").apply {
            stackTrace = arrayOf(
                StackTraceElement("team.bjtuss.bjtuselfservice.shared.hotfix.AcademicRulesKt", "parse", "AcademicRules.kt", 10),
            )
        }
        assertTrue(StartupGuard.shouldCountCrash(false, hotfixRuleCrash))

        val wrappedCause = RuntimeException("wrapper", RuntimeException("inner").apply {
            stackTrace = arrayOf(
                StackTraceElement("team.bjtuss.bjtuselfservice.kmp.hotfix.HotfixRules", "versionLabel", "HotfixRules.java", 8),
            )
        }).apply {
            stackTrace = arrayOf(StackTraceElement("java.lang.Thread", "run", "Thread.java", 1))
        }
        assertTrue(StartupGuard.shouldCountCrash(false, wrappedCause))

        val suppressedCrash = RuntimeException("outer").apply {
            stackTrace = arrayOf(StackTraceElement("java.lang.Thread", "run", "Thread.java", 1))
            addSuppressed(RuntimeException("suppressed").apply {
                stackTrace = arrayOf(
                    StackTraceElement("team.bjtuss.bjtuselfservice.shared.hotfix.PatchFeatureWeeks", "apply", "PatchFeatureWeeks.kt", 5),
                )
            })
        }
        assertTrue(StartupGuard.shouldCountCrash(false, suppressedCrash))
    }
}
