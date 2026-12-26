package team.bjtuss.bjtuselfservice.shared.hotfix

// Compiled independently for Android patches. Keep these functions non-inline and
// independent of app classes and the (obfuscated) Kotlin runtime.
internal fun coursePlaceDelimiters(): String = ",，"

// -1 rejects the segment. 0 accepts every week. 1 and 2 select odd and even weeks.
internal fun weekPattern(marker: Char): Int = if (marker == ' ') 0 else -1

internal fun homeworkListAlias(): String = ""

internal fun submittedAttachmentSelector(): String = "div.homeworkContent"

internal fun includeWeightedGrade(score: Double, credits: Double): Boolean =
    score.isFinite() && credits.isFinite() && credits > 0.0
