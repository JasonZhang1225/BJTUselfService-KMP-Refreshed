package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import kotlin.time.Instant

/** 自习室规则记录类型：取消预约记录或违约记录。 */
enum class LibrarySeatRuleRecordKind(val label: String) {
    CANCELLED("已取消"),
    VIOLATION("违约"),
}

/**
 * 违约原因类型（对应预约记录页 `viLog.type`，文案取自学校预约记录页真实模板）。
 *
 * - [NO_CHECK_IN]：预约后未在规定时间内签到；
 * - [NO_SIGN_BACK]：使用完毕未退座；
 * - [NO_RETURN_FROM_AWAY]：暂离后未在规定时间内返回落座；
 * - [NO_RETURN_AFTER_SUPERVISED]：被监督后未在规定时间内落座；
 * - [UNKNOWN]：服务端新增了未知类型，界面仍按「违约」展示。
 */
enum class LibrarySeatViolationType(
    val code: Int,
    val label: String,
    /** 详情页中 `viLog.inserttime` 对应的文案。 */
    val deadlineLabel: String,
    val tip: String,
) {
    NO_CHECK_IN(0, "未在规定时间内签到", "应签到时间", "预约完成后，要在规定时间内签到哦！"),
    NO_SIGN_BACK(1, "使用完毕未退座", "应退座时间", "使用完成后，要进行退座哦！"),
    NO_RETURN_FROM_AWAY(3, "暂离后未在规定时间内返回", "应返回时间", "暂离后，要在规定时间内返回扫码落座哦！"),
    NO_RETURN_AFTER_SUPERVISED(5, "被监督后，未在规定时间内落座", "应落座时间", "被监督时，要在规定时间内回到座位哦！"),
    UNKNOWN(-1, "违约", "", "");

    companion object {
        fun fromCode(code: Int?): LibrarySeatViolationType? = when (code) {
            0 -> NO_CHECK_IN
            1 -> NO_SIGN_BACK
            3 -> NO_RETURN_FROM_AWAY
            5 -> NO_RETURN_AFTER_SUPERVISED
            else -> null
        }

        fun fromCodeOrUnknown(code: Int?): LibrarySeatViolationType =
            fromCode(code) ?: UNKNOWN
    }
}

/**
 * 一条可用于规则统计与展示的取消/违约记录。
 *
 * [occurredAtEpochMillis] 是规则统计使用的事件时间：
 * - 已取消记录：取消操作时间（`updatetime`，实测与 `sortTime` 相同，`inserttime` 是预约创建时间）；
 * - 违约记录：违约记录生成时间（优先取详情 `viLog.inserttime`，失败时退回列表 `sortTime`）。
 *
 * 所有时间都是 Unix 毫秒；展示时应统一按 [SchoolTimeZone]（北京时间）换算。
 */
data class LibrarySeatRuleRecord(
    val id: Long,
    val kind: LibrarySeatRuleRecordKind,
    val roomId: Long,
    val roomName: String,
    val seatNum: String,
    /** 预约日期（接口 `today` 字段），缺失或格式异常时为 null。 */
    val reservationDate: LocalDate?,
    val startTimeEpochMillis: Long,
    val endTimeEpochMillis: Long,
    /** 预约创建时间（`inserttime`）。 */
    val createdAtEpochMillis: Long,
    /** 记录最近更新时间（`updatetime`）。 */
    val updatedAtEpochMillis: Long,
    /** 规则统计事件时间；详见类注释。 */
    val occurredAtEpochMillis: Long,
    /** `reservelist` 原始 `status`；违约记录保持原预约状态，供界面区分。 */
    val originalStatus: Int? = null,
    /** 仅违约记录非空。 */
    val violationType: LibrarySeatViolationType? = null,
    /** 违约详情 `viLog.inserttime`，页面显示为应签到/退座/返回/落座时间。 */
    val violationDeadlineEpochMillis: Long? = null,
    /** 违约详情 `reLog.inserttime`，仅暂离/被监督类违约有值。 */
    val supervisionStartEpochMillis: Long? = null,
    /** 是否成功拉取了该违约记录的详情；取消记录恒为 false。 */
    val detailLoaded: Boolean = false,
) {
    val isCancellation: Boolean get() = kind == LibrarySeatRuleRecordKind.CANCELLED
    val isViolation: Boolean get() = kind == LibrarySeatRuleRecordKind.VIOLATION

    val statusLabel: String
        get() = when (kind) {
            LibrarySeatRuleRecordKind.CANCELLED -> LibrarySeatRuleRecordKind.CANCELLED.label
            LibrarySeatRuleRecordKind.VIOLATION -> violationType?.label ?: LibrarySeatRuleRecordKind.VIOLATION.label
        }
}

/** 取消预约的当前周期统计（北京时间自然日 / 自然周）。 */
data class LibrarySeatCancellationSummary(
    val cancelledToday: Int,
    val cancelledThisWeek: Int,
    val maxCancelPerDay: Int,
    val maxCancelPerWeek: Int,
    val dayStartEpochMillis: Long,
    val dayEndEpochMillis: Long,
    val weekStartEpochMillis: Long,
    val weekEndEpochMillis: Long,
) {
    val dailyLimitActive: Boolean get() = maxCancelPerDay > 0
    val weeklyLimitActive: Boolean get() = maxCancelPerWeek > 0

    /** 今日剩余取消额度；服务端配置为 0 或负数时视为不限次数，返回 null。 */
    val remainingToday: Int?
        get() = if (dailyLimitActive) (maxCancelPerDay - cancelledToday).coerceAtLeast(0) else null

    /** 本周剩余取消额度；服务端配置为 0 或负数时视为不限次数，返回 null。 */
    val remainingThisWeek: Int?
        get() = if (weeklyLimitActive) (maxCancelPerWeek - cancelledThisWeek).coerceAtLeast(0) else null

    val dailyLimitReached: Boolean
        get() = dailyLimitActive && cancelledToday >= maxCancelPerDay

    val weeklyLimitReached: Boolean
        get() = weeklyLimitActive && cancelledThisWeek >= maxCancelPerWeek
}

/** 违约处罚的统计口径（对应 `seatConfig.violationType`）。 */
enum class LibrarySeatViolationRuleMode(val label: String) {
    /** `violateTimes == 0` 或未知口径：不限制违约次数。 */
    UNLIMITED("不限制违约次数"),

    /** `violationType == 0`：自然周内违约达到上限后暂停本周预约。 */
    WEEKLY("每周违约次数达到上限后暂停本周预约"),

    /**
     * `violationType == 1`：以北京自然日零点为边界，回看 `violationLimitDay` 天
     * （今天 + 前 N 个自然日）统计违约次数，达到上限后暂停 `violationLimitDuration` 天。
     */
    ROLLING_DAYS("每 N 天违约次数达到上限后暂停 M 天预约"),
}

/** 违约记录在当前周期内的统计与限制期推导结果。 */
data class LibrarySeatViolationSummary(
    val mode: LibrarySeatViolationRuleMode,
    val violationType: Int,
    /** 当前统计窗口内的违约次数（仅统计到当前时刻）。 */
    val countInWindow: Int,
    /** `violateTimes`；不限制时为 null。 */
    val limit: Int?,
    /** 距离上限还剩几次；不限制时为 null。 */
    val remaining: Int?,
    val windowStartEpochMillis: Long?,
    val windowEndEpochMillis: Long?,
    /** 滚动口径回看天数（`violationLimitDay`）；自然周口径为 null。 */
    val windowDays: Int?,
    /** 当前窗口内违约次数是否已达到上限。 */
    val limitReached: Boolean,
    /** 当前时刻是否处于违约限制期（暂停预约）。 */
    val restricted: Boolean,
    /** 当前限制期开始时刻；未受限时为 null。 */
    val restrictionStartEpochMillis: Long?,
    /** 当前限制期结束时刻；未受限时为 null。 */
    val restrictionEndEpochMillis: Long?,
    /** 处罚持续天数（`violationLimitDuration`）。 */
    val restrictionDurationDays: Int,
) {
    val hasLimit: Boolean get() = limit != null
}

/**
 * 违约与取消规则总览：仓库层一次性返回规则配置、当前周期统计和按时间倒序的记录列表。
 *
 * 加载异常会降级为带标记的部分数据而不是丢弃全部结果：
 * - [configDegraded]：规则配置读取失败，使用 [LibrarySeatConfig] 默认值；
 * - [cancellationsLoadFailed] / [violationsLoadFailed]：对应列表整体加载失败；
 * - [cancellationsComplete] / [violationsComplete]：分页是否完整；
 * - [violationDetailsDegraded]：部分违约详情加载失败，记录本身仍由列表字段兜底。
 */
data class LibrarySeatRuleOverview(
    val config: LibrarySeatConfig,
    val cancellation: LibrarySeatCancellationSummary,
    val violation: LibrarySeatViolationSummary,
    val records: List<LibrarySeatRuleRecord>,
    val generatedAtEpochMillis: Long,
    val configDegraded: Boolean = false,
    val cancellationsLoadFailed: Boolean = false,
    val violationsLoadFailed: Boolean = false,
    val cancellationsComplete: Boolean = true,
    val violationsComplete: Boolean = true,
    val violationDetailsDegraded: Boolean = false,
) {
    val cancellationRecords: List<LibrarySeatRuleRecord>
        get() = records.filter { it.kind == LibrarySeatRuleRecordKind.CANCELLED }

    val violationRecords: List<LibrarySeatRuleRecord>
        get() = records.filter { it.kind == LibrarySeatRuleRecordKind.VIOLATION }

    /** 是否有关键数据加载失败（配置或任一列表），界面应就地提示而不要展示为「0 条记录」。 */
    val hasLoadFailure: Boolean
        get() = configDegraded || cancellationsLoadFailed || violationsLoadFailed

    /** 是否只有部分数据（分页不完整或违约详情缺失）。 */
    val isPartial: Boolean
        get() = !cancellationsComplete || !violationsComplete || violationDetailsDegraded

    companion object {
        /** 无记录、无加载失败的基线结果；也用于未接入该能力的 fake 仓库默认实现。 */
        fun empty(
            now: Instant,
            config: LibrarySeatConfig = LibrarySeatConfig(),
        ): LibrarySeatRuleOverview = computeLibrarySeatRuleOverview(
            config = config,
            records = emptyList(),
            nowEpochMillis = now.toEpochMilliseconds(),
        )
    }
}

private const val MILLIS_PER_DAY = 86_400_000L

/**
 * 按学校规则计算当前周期统计。
 *
 * - 取消：每日按北京时间自然日、每周按北京时间自然周（周一 00:00 起）统计；
 * - 违约 `violationType == 1`：统计窗口为 `[今天 - violationLimitDay 天 00:00, 今天 24:00)`，
 *   即今日 + 前 N 个自然日；馆方规则说明写「按 15 天计算」，与 `violationLimitDay = 14`
 *   的日界回溯口径一致。窗口内达到 `violateTimes` 次时，从第 N 次违约发生时刻起
 *   限制 `violationLimitDuration` 天（按 24 小时 × 天数计算）。
 * - 违约 `violationType == 0`：按自然周统计，达到上限后暂停至本周结束。
 *
 * [records] 中非取消/违约记录会被忽略；返回的 [LibrarySeatRuleOverview.records] 按事件时间倒序。
 */
internal fun computeLibrarySeatRuleOverview(
    config: LibrarySeatConfig,
    records: List<LibrarySeatRuleRecord>,
    nowEpochMillis: Long,
    configDegraded: Boolean = false,
    cancellationsLoadFailed: Boolean = false,
    violationsLoadFailed: Boolean = false,
    cancellationsComplete: Boolean = true,
    violationsComplete: Boolean = true,
    violationDetailsDegraded: Boolean = false,
): LibrarySeatRuleOverview {
    val nowSchool = Instant.fromEpochMilliseconds(nowEpochMillis).toLocalDateTime(SchoolTimeZone)
    val today = nowSchool.date
    val dayStart = today.atStartOfDayIn(SchoolTimeZone).toEpochMilliseconds()
    val dayEnd = today.plus(DatePeriod(days = 1)).atStartOfDayIn(SchoolTimeZone).toEpochMilliseconds()
    val isoDay = today.dayOfWeek.isoDayNumber
    val weekStartDate = today.plus(DatePeriod(days = 1 - isoDay))
    val weekStart = weekStartDate.atStartOfDayIn(SchoolTimeZone).toEpochMilliseconds()
    val weekEnd = weekStartDate.plus(DatePeriod(days = 7)).atStartOfDayIn(SchoolTimeZone).toEpochMilliseconds()

    val cancellationRecords = records.filter { it.kind == LibrarySeatRuleRecordKind.CANCELLED }
    val cancellation = LibrarySeatCancellationSummary(
        cancelledToday = cancellationRecords.count {
            it.occurredAtEpochMillis in dayStart..nowEpochMillis
        },
        cancelledThisWeek = cancellationRecords.count {
            it.occurredAtEpochMillis in weekStart..nowEpochMillis
        },
        maxCancelPerDay = config.maxCancelPerDay,
        maxCancelPerWeek = config.maxCancelPerWeek,
        dayStartEpochMillis = dayStart,
        dayEndEpochMillis = dayEnd,
        weekStartEpochMillis = weekStart,
        weekEndEpochMillis = weekEnd,
    )

    val violation = computeViolationSummary(
        config = config,
        violations = records.filter { it.kind == LibrarySeatRuleRecordKind.VIOLATION },
        nowEpochMillis = nowEpochMillis,
        today = today,
        weekStartEpochMillis = weekStart,
        weekEndEpochMillis = weekEnd,
    )

    val sortedRecords = records.sortedWith(
        compareByDescending<LibrarySeatRuleRecord> { it.occurredAtEpochMillis }
            .thenByDescending { it.id },
    )

    return LibrarySeatRuleOverview(
        config = config,
        cancellation = cancellation,
        violation = violation,
        records = sortedRecords,
        generatedAtEpochMillis = nowEpochMillis,
        configDegraded = configDegraded,
        cancellationsLoadFailed = cancellationsLoadFailed,
        violationsLoadFailed = violationsLoadFailed,
        cancellationsComplete = cancellationsComplete,
        violationsComplete = violationsComplete,
        violationDetailsDegraded = violationDetailsDegraded,
    )
}

private fun computeViolationSummary(
    config: LibrarySeatConfig,
    violations: List<LibrarySeatRuleRecord>,
    nowEpochMillis: Long,
    today: LocalDate,
    weekStartEpochMillis: Long,
    weekEndEpochMillis: Long,
): LibrarySeatViolationSummary {
    val limit = config.violateTimes
    val durationDays = config.violationLimitDuration.coerceAtLeast(0)
    val mode = when {
        limit <= 0 -> LibrarySeatViolationRuleMode.UNLIMITED
        config.violationType == 0 -> LibrarySeatViolationRuleMode.WEEKLY
        config.violationType == 1 -> LibrarySeatViolationRuleMode.ROLLING_DAYS
        else -> LibrarySeatViolationRuleMode.UNLIMITED
    }
    if (mode == LibrarySeatViolationRuleMode.UNLIMITED) {
        return LibrarySeatViolationSummary(
            mode = mode,
            violationType = config.violationType,
            countInWindow = 0,
            limit = null,
            remaining = null,
            windowStartEpochMillis = null,
            windowEndEpochMillis = null,
            windowDays = null,
            limitReached = false,
            restricted = false,
            restrictionStartEpochMillis = null,
            restrictionEndEpochMillis = null,
            restrictionDurationDays = durationDays,
        )
    }

    val ordered = violations
        .filter { it.occurredAtEpochMillis > 0L && it.occurredAtEpochMillis <= nowEpochMillis }
        .sortedWith(compareBy({ it.occurredAtEpochMillis }, { it.id }))

    return when (mode) {
        LibrarySeatViolationRuleMode.WEEKLY -> {
            val inWeek = ordered.filter {
                it.occurredAtEpochMillis >= weekStartEpochMillis &&
                    it.occurredAtEpochMillis < weekEndEpochMillis
            }
            val count = inWeek.size
            val limitReached = count >= limit
            val triggerAt = if (limitReached) inWeek[limit - 1].occurredAtEpochMillis else null
            val restricted = triggerAt != null && triggerAt <= nowEpochMillis && nowEpochMillis < weekEndEpochMillis
            LibrarySeatViolationSummary(
                mode = mode,
                violationType = config.violationType,
                countInWindow = count,
                limit = limit,
                remaining = (limit - count).coerceAtLeast(0),
                windowStartEpochMillis = weekStartEpochMillis,
                windowEndEpochMillis = weekEndEpochMillis,
                windowDays = null,
                limitReached = limitReached,
                restricted = restricted,
                restrictionStartEpochMillis = if (restricted) triggerAt else null,
                restrictionEndEpochMillis = if (restricted) weekEndEpochMillis else null,
                restrictionDurationDays = durationDays,
            )
        }

        LibrarySeatViolationRuleMode.ROLLING_DAYS -> {
            val limitDays = config.violationLimitDay.coerceAtLeast(0)
            val windowStart = rollingWindowStart(today, limitDays)
            val windowEnd = today.plus(DatePeriod(days = 1)).atStartOfDayIn(SchoolTimeZone).toEpochMilliseconds()
            val count = ordered.count {
                it.occurredAtEpochMillis >= windowStart && it.occurredAtEpochMillis <= nowEpochMillis
            }

            // 逐条模拟「该违约发生时，回看窗口内是否达到上限」，得到每次处罚的起止时刻。
            // 处罚结束后，即使较早的违约仍留在窗口内，也不会自动重新处罚。
            val banMillis = durationDays * MILLIS_PER_DAY
            val bans = mutableListOf<RestrictionWindow>()
            var left = 0
            ordered.forEachIndexed { index, record ->
                val occurredAt = record.occurredAtEpochMillis
                val date = Instant.fromEpochMilliseconds(occurredAt).toLocalDateTime(SchoolTimeZone).date
                val cycleStart = rollingWindowStart(date, limitDays)
                while (left <= index && ordered[left].occurredAtEpochMillis < cycleStart) left += 1
                val countAtOccurrence = index - left + 1
                if (countAtOccurrence >= limit) {
                    bans += RestrictionWindow(start = occurredAt, end = occurredAt + banMillis)
                }
            }
            val active = bans
                .filter { nowEpochMillis >= it.start && nowEpochMillis < it.end }
                .maxWithOrNull(compareBy<RestrictionWindow> { it.end }.thenBy { it.start })

            LibrarySeatViolationSummary(
                mode = mode,
                violationType = config.violationType,
                countInWindow = count,
                limit = limit,
                remaining = (limit - count).coerceAtLeast(0),
                windowStartEpochMillis = windowStart,
                windowEndEpochMillis = windowEnd,
                windowDays = limitDays,
                limitReached = count >= limit,
                restricted = active != null,
                restrictionStartEpochMillis = active?.start,
                restrictionEndEpochMillis = active?.end,
                restrictionDurationDays = durationDays,
            )
        }

        LibrarySeatViolationRuleMode.UNLIMITED -> error("unreachable")
    }
}

private data class RestrictionWindow(val start: Long, val end: Long)

/** 今日 + 前 [limitDays] 个自然日，从最早一天北京时间 00:00 起算。 */
private fun rollingWindowStart(date: LocalDate, limitDays: Int): Long =
    date.plus(DatePeriod(days = -limitDays)).atStartOfDayIn(SchoolTimeZone).toEpochMilliseconds()
