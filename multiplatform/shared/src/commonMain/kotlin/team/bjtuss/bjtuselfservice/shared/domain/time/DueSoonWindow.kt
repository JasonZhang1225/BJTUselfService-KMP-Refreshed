package team.bjtuss.bjtuselfservice.shared.domain.time

import kotlin.time.Duration

/**
 * 首页「48 小时内截止」的既有口径：剩余 0–48 个完整小时（含两端）。
 * `inWholeHours` 向下取整，因此实际范围为 `[now, now + 49 小时)`，与 `isHomeworkDueSoon` 的既有口径一致。
 */
fun isWithinDueSoonWindow(remaining: Duration): Boolean =
    !remaining.isNegative() && remaining.inWholeHours in 0..48
