package team.bjtuss.bjtuselfservice.shared.hotfix

// Compiled independently for Android patches. Keep these functions non-inline and
// independent of app classes and the (obfuscated) Kotlin runtime.
internal fun homeworkListAlias(): String = ""

internal fun submittedAttachmentSelector(): String = "div.homeworkContent"

internal fun includeWeightedGrade(score: Double, credits: Double): Boolean =
    score.isFinite() && credits.isFinite() && credits > 0.0
