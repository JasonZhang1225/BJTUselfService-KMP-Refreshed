package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.DEFAULT_BJTU_SEAT_SLOTS
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatConfig
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatException
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailure
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailureKind
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatIndexSummary
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRepository
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomGrid
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRuleOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRuleRecord
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRuleRecordKind
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatViolationType
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.computeLibrarySeatRuleOverview
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.runtime.AccountWork

class LibrarySeatRulePanelModelTest {

    @Test
    fun openRulePanelLoadsOverviewWithInjectedClockAndFiltersPreserveDataOrder() = runBlocking {
        val now = nowAt(2026, 12, 17, 10, 0)
        val records = sampleRecords()
        val overview = computeLibrarySeatRuleOverview(LibrarySeatConfig(), records, now.toEpochMilliseconds())
        val repo = RuleFakeSeatRepository(ruleOverview = overview)
        val model = LibrarySeatModel(repo, clock = FixedClock(now))

        model.openRulePanel()
        val panel = model.state.value.rulePanel
        assertTrue(panel.visible)
        assertFalse(panel.loading)
        assertFalse(panel.refreshing)
        assertNull(panel.errorMessage)
        assertNotNull(panel.overview)
        assertEquals(listOf(now), repo.ruleCalls, "必须使用模型构造注入的 clock，而不是系统时钟")
        assertEquals(LibrarySeatRuleRecordFilter.ALL, panel.filter)
        assertEquals(listOf(101L, 201L, 102L, 103L, 202L), panel.filteredRecords.map { it.id })
        assertEquals(1, overview.cancellation.cancelledToday)
        assertEquals(2, overview.cancellation.cancelledThisWeek)
        assertEquals(2, overview.violation.countInWindow)
        assertEquals(1, overview.violation.remaining)

        model.selectRuleFilter(LibrarySeatRuleRecordFilter.VIOLATION)
        assertEquals(listOf(201L, 202L), model.state.value.rulePanel.filteredRecords.map { it.id })
        assertEquals(2, model.state.value.rulePanel.countFor(LibrarySeatRuleRecordFilter.VIOLATION))
        assertEquals(3, model.state.value.rulePanel.countFor(LibrarySeatRuleRecordFilter.CANCELLATION))

        model.selectRuleFilter(LibrarySeatRuleRecordFilter.CANCELLATION)
        assertEquals(listOf(101L, 102L, 103L), model.state.value.rulePanel.filteredRecords.map { it.id })

        model.selectRuleFilter(LibrarySeatRuleRecordFilter.ALL)
        assertEquals(5, model.state.value.rulePanel.filteredRecords.size)

        model.closeRulePanel()
        assertFalse(model.state.value.rulePanel.visible)
        assertNotNull(model.state.value.rulePanel.overview, "关闭面板保留已缓存 overview")
        assertNotNull(model.state.value.rulePanel.overview)

        // 再次打开会先展示缓存并刷新（refreshing=true 在请求完成前后正确复位）。
        model.openRulePanel()
        assertTrue(model.state.value.rulePanel.visible)
        assertFalse(model.state.value.rulePanel.loading)
        assertEquals(2, repo.ruleCalls.size)
    }

    @Test
    fun failureKeepsErrorAndRetryAndRefreshUpdateState() = runBlocking {
        val now = nowAt(2026, 12, 17, 10, 0)
        val records = sampleRecords()
        val overview = computeLibrarySeatRuleOverview(LibrarySeatConfig(), records, now.toEpochMilliseconds())
        val repo = RuleFakeSeatRepository(
            ruleFailure = LibrarySeatException(LibrarySeatFailure(LibrarySeatFailureKind.NETWORK)),
        )
        val model = LibrarySeatModel(repo, clock = FixedClock(now))

        model.openRulePanel()
        val failed = model.state.value.rulePanel
        assertTrue(failed.visible)
        assertNull(failed.overview)
        assertFalse(failed.loading)
        assertFalse(failed.refreshing)
        assertEquals(LibrarySeatFailure(LibrarySeatFailureKind.NETWORK).userMessage, failed.errorMessage)

        repo.ruleFailure = null
        repo.ruleOverview = overview
        model.retryRulePanel()
        val retried = model.state.value.rulePanel
        assertNull(retried.errorMessage)
        assertEquals(overview, retried.overview)
        assertFalse(retried.loading)
        assertFalse(retried.refreshing)
        assertEquals(listOf(now, now), repo.ruleCalls)

        // 刷新失败保留已有 overview，并记录新的错误原因。
        repo.ruleFailure = LibrarySeatException(LibrarySeatFailure(LibrarySeatFailureKind.SERVER, "学校服务临时异常"))
        model.refreshRulePanel()
        val stale = model.state.value.rulePanel
        assertEquals(overview, stale.overview)
        assertEquals("学校服务临时异常", stale.errorMessage)
        assertFalse(stale.refreshing)
        assertEquals(3, repo.ruleCalls.size)

        // 刷新成功清除错误并替换 overview。
        val nextConfig = LibrarySeatConfig(maxCancelPerDay = 1, maxCancelPerWeek = 0)
        val nextOverview = computeLibrarySeatRuleOverview(nextConfig, records, now.toEpochMilliseconds())
        repo.ruleFailure = null
        repo.ruleOverview = nextOverview
        model.refreshRulePanel()
        assertEquals(nextOverview, model.state.value.rulePanel.overview)
        assertNull(model.state.value.rulePanel.errorMessage)
    }

    @Test
    fun concurrentOpenAndRefreshShareSingleRuleLoad() = runBlocking {
        val now = nowAt(2026, 12, 17, 10, 0)
        val overview = computeLibrarySeatRuleOverview(LibrarySeatConfig(), sampleRecords(), now.toEpochMilliseconds())
        val repo = RuleFakeSeatRepository(ruleOverview = overview)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        repo.beforeLoadRule = {
            entered.complete(Unit)
            release.await()
        }
        val model = LibrarySeatModel(repo, clock = FixedClock(now))

        val first = launch { model.openRulePanel() }
        withTimeout(5_000) { entered.await() }
        assertTrue(model.state.value.rulePanel.visible)
        assertTrue(model.state.value.rulePanel.loading)

        val second = launch { model.refreshRulePanel() }
        val third = launch { model.retryRulePanel() }
        release.complete(Unit)
        withTimeout(5_000) { first.join(); second.join(); third.join() }

        assertEquals(1, repo.ruleCalls.size, "并发打开/刷新/重试必须合并为一次网络请求")
        val panel = model.state.value.rulePanel
        assertEquals(overview, panel.overview)
        assertFalse(panel.loading)
        assertFalse(panel.refreshing)
        assertNull(panel.errorMessage)
    }

    @Test
    fun cancelledCallerResetsLoadingAndNextLoadSucceeds() = runBlocking {
        val now = nowAt(2026, 12, 17, 10, 0)
        val overview = computeLibrarySeatRuleOverview(LibrarySeatConfig(), sampleRecords(), now.toEpochMilliseconds())
        val repo = RuleFakeSeatRepository(ruleOverview = overview)
        val entered = CompletableDeferred<Unit>()
        var attempts = 0
        repo.beforeLoadRule = {
            if (++attempts == 1) {
                entered.complete(Unit)
                awaitCancellation()
            }
        }
        val model = LibrarySeatModel(repo, clock = FixedClock(now))

        val first = launch { model.openRulePanel() }
        withTimeout(5_000) { entered.await() }
        assertTrue(model.state.value.rulePanel.loading)
        first.cancelAndJoin()
        assertFalse(model.state.value.rulePanel.loading, "调用方取消后必须复位 loading，不能卡在加载中")
        assertFalse(model.state.value.rulePanel.refreshing)

        model.openRulePanel()
        assertEquals(overview, model.state.value.rulePanel.overview)
        assertEquals(2, repo.ruleCalls.size, "上一次取消的请求不阻塞下一次加载")
    }

    @Test
    fun accountStopCancelsInFlightRuleLoadWithoutApplyingResult() = runBlocking {
        val now = nowAt(2026, 12, 17, 10, 0)
        val overview = computeLibrarySeatRuleOverview(LibrarySeatConfig(), sampleRecords(), now.toEpochMilliseconds())
        val account = AccountWork()
        try {
            val repo = RuleFakeSeatRepository(ruleOverview = overview)
            val entered = CompletableDeferred<Unit>()
            val stopped = CompletableDeferred<Unit>()
            repo.beforeLoadRule = {
                entered.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    stopped.complete(Unit)
                }
            }
            val model = LibrarySeatModel(
                repo,
                clock = FixedClock(now),
                accountWork = account,
                refreshScope = account.scope(Dispatchers.Unconfined),
            )
            val job = launch { model.openRulePanel() }
            withTimeout(5_000) { entered.await() }
            withTimeout(5_000) { while (!model.state.value.rulePanel.loading) yield() }
            account.stop()
            withTimeout(5_000) { stopped.await(); account.join(); job.join() }
            assertTrue(job.isCancelled)
            assertNull(model.state.value.rulePanel.overview, "账号切换/停止后旧请求结果不得落入状态")
            assertNull(model.state.value.rulePanel.errorMessage)
        } finally {
            account.stop()
            account.join()
        }
    }

    @Test
    fun ordinaryPageRefreshKeepsRulePanelVisibleAndPreservesState() = runBlocking {
        val now = nowAt(2026, 12, 17, 10, 0)
        val overview = computeLibrarySeatRuleOverview(LibrarySeatConfig(), sampleRecords(), now.toEpochMilliseconds())
        val repo = RuleFakeSeatRepository(ruleOverview = overview)
        val model = LibrarySeatModel(repo, clock = FixedClock(now))

        model.initialize()
        model.openRulePanel()
        model.selectRuleFilter(LibrarySeatRuleRecordFilter.VIOLATION)
        val before = model.state.value.rulePanel
        assertTrue(before.visible)
        assertNotNull(before.overview)

        model.refresh(silent = false)
        val after = model.state.value.rulePanel
        assertEquals(before, after, "普通日期刷新不得关闭规则面板或丢失概览/筛选")
        assertTrue(after.visible)
        assertEquals(LibrarySeatRuleRecordFilter.VIOLATION, after.filter)
        assertEquals(overview, after.overview)
        assertFalse(model.state.value.refreshing)

        model.closeRulePanel()
        model.refresh(silent = false)
        assertFalse(model.state.value.rulePanel.visible, "关闭后普通刷新也不会重新打开面板")
        assertEquals(overview, model.state.value.rulePanel.overview)
    }

    @Test
    fun emptyOverviewAndUnlimitedConfigAreRepresentedHonestly() = runBlocking {
        val now = nowAt(2026, 12, 17, 10, 0)
        val config = LibrarySeatConfig(
            maxCancelPerDay = 0,
            maxCancelPerWeek = 0,
            violateTimes = 0,
            violationType = 0,
        )
        val emptyOverview = LibrarySeatRuleOverview.empty(now, config)
        val repo = RuleFakeSeatRepository(ruleOverview = emptyOverview)
        val model = LibrarySeatModel(repo, clock = FixedClock(now))

        model.openRulePanel()
        val panel = model.state.value.rulePanel
        assertEquals(emptyOverview, panel.overview)
        assertTrue(panel.filteredRecords.isEmpty())
        assertEquals(0, panel.countFor(LibrarySeatRuleRecordFilter.ALL))
        assertEquals(0, panel.countFor(LibrarySeatRuleRecordFilter.VIOLATION))
        assertEquals(0, panel.countFor(LibrarySeatRuleRecordFilter.CANCELLATION))

        val overview = panel.overview
        assertNotNull(overview)
        assertFalse(overview.cancellation.dailyLimitActive)
        assertFalse(overview.cancellation.weeklyLimitActive)
        assertNull(overview.cancellation.remainingToday)
        assertNull(overview.cancellation.remainingThisWeek)
        assertFalse(overview.violation.hasLimit)
        assertNull(overview.violation.remaining)
        assertEquals("取消不限次数；不限制违约次数", ruleCompactDescription(config))

        val defaults = LibrarySeatConfig()
        assertEquals(
            "每日限取消 3 次、每周 10 次；近 15 日违约满 3 次暂停预约 7 天",
            ruleCompactDescription(defaults),
        )
    }

    @Test
    fun ruleDateAndReservationFormattingUseBeijingTime() {
        val beijingClockCrossingUtcDay = LocalDateTime(2026, 12, 16, 0, 30).toInstant(SchoolTimeZone).toEpochMilliseconds()
        assertEquals("2026-12-16 00:30", formatRuleDateTime(beijingClockCrossingUtcDay))
        assertEquals("12-16 00:30", formatRuleShortDateTime(beijingClockCrossingUtcDay))
        assertEquals("--", formatRuleDateTime(0L))
        assertEquals("--", formatRuleShortDateTime(0L))

        val record = ruleRecord(
            id = 1L,
            kind = LibrarySeatRuleRecordKind.CANCELLED,
            occurredAt = LocalDateTime(2026, 12, 17, 9, 10).toInstant(SchoolTimeZone).toEpochMilliseconds(),
            start = LocalDateTime(2026, 12, 17, 8, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
            end = LocalDateTime(2026, 12, 17, 14, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
        )
        assertEquals("预约  12-17 08:00–14:00", formatRuleReservationLine(record, 2026))
        val crossYear = record.copy(
            startTimeEpochMillis = LocalDateTime(2026, 12, 31, 18, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
            endTimeEpochMillis = LocalDateTime(2027, 1, 1, 2, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
        )
        assertEquals(
            "预约  2026-12-31 18:00 – 2027-01-01 02:00",
            formatRuleReservationLine(crossYear, 2026),
        )
        val previousYearReservation = record.copy(
            startTimeEpochMillis = LocalDateTime(2025, 12, 31, 8, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
            endTimeEpochMillis = LocalDateTime(2025, 12, 31, 14, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
        )
        assertEquals("预约  2025-12-31 08:00–14:00", formatRuleReservationLine(previousYearReservation, 2026))
        val dateOnly = record.copy(startTimeEpochMillis = 0L, endTimeEpochMillis = 0L, reservationDate = LocalDate(2026, 12, 18))
        assertEquals("预约  12-18", formatRuleReservationLine(dateOnly, 2026))
        val oldDateOnly = dateOnly.copy(reservationDate = LocalDate(2025, 12, 18))
        assertEquals("预约  2025-12-18", formatRuleReservationLine(oldDateOnly, 2026))
    }

    @Test
    fun ruleRecordDisplayCleansRoomFloorSuffixWithoutTouchingRawRecord() {
        assertEquals("第四自习室", cleanRuleRoomName("第四自习室（2层）"))
        assertEquals("中厅研讨室", cleanRuleRoomName("中厅研讨室（5层）"))
        assertEquals("第一自习室", cleanRuleRoomName("第一自习室(5层)"))
        assertEquals("第四自习室", cleanRuleRoomName(" 第四自习室 （2层） "))
        assertEquals("中厅研讨室", cleanRuleRoomName("中厅研讨室"))
        assertEquals("", cleanRuleRoomName("   "))

        val raw = ruleRecord(
            id = 187L,
            kind = LibrarySeatRuleRecordKind.CANCELLED,
            occurredAt = at(2026, 12, 17, 9, 10),
            start = at(2026, 12, 17, 8, 0),
            end = at(2026, 12, 17, 14, 0),
        ).copy(roomName = "第四自习室（2层）", seatNum = "187")
        val display = formatRuleRecordDisplay(raw, 2026)
        assertEquals("第四自习室", display.roomTitle)
        assertEquals("187号", display.seatLabel)
        assertEquals("取消", display.kindLabel)
        assertEquals("取消", display.operationLabel)
        assertEquals("预约  12-17 08:00–14:00", display.reservationLine)
        assertEquals("当日 09:10", display.operationTime)
        assertNull(display.violationReason)
        assertEquals("第四自习室（2层）", raw.roomName, "清理仅发生在展示层，原始记录不得被改动")
    }

    @Test
    fun ruleOperationTimeDeduplicatesSameDayAndExpandsAcrossDayAndYear() {
        val sameDay = ruleRecord(
            id = 1L,
            kind = LibrarySeatRuleRecordKind.CANCELLED,
            occurredAt = at(2026, 12, 17, 9, 10),
            start = at(2026, 12, 17, 8, 0),
            end = at(2026, 12, 17, 14, 0),
        )
        assertEquals("当日 09:10", formatRuleOperationTime(sameDay, 2026))

        val crossDay = sameDay.copy(
            occurredAtEpochMillis = at(2026, 12, 15, 9, 10),
        )
        assertEquals("12-15 09:10", formatRuleOperationTime(crossDay, 2026))

        val crossYear = sameDay.copy(
            occurredAtEpochMillis = at(2025, 12, 31, 23, 30),
            startTimeEpochMillis = at(2026, 1, 2, 8, 0),
            endTimeEpochMillis = at(2026, 1, 2, 14, 0),
        )
        assertEquals("2025-12-31 23:30", formatRuleOperationTime(crossYear, 2026))

        val dateOnlySameDay = sameDay.copy(
            startTimeEpochMillis = 0L,
            endTimeEpochMillis = 0L,
            reservationDate = LocalDate(2026, 12, 16),
            occurredAtEpochMillis = at(2026, 12, 16, 8, 25),
        )
        assertEquals("当日 08:25", formatRuleOperationTime(dateOnlySameDay, 2026))
        assertEquals("12-15 08:25", formatRuleOperationTime(dateOnlySameDay.copy(occurredAtEpochMillis = at(2026, 12, 15, 8, 25)), 2026))
        assertEquals("--", formatRuleOperationTime(sameDay.copy(occurredAtEpochMillis = 0L), 2026))
    }

    @Test
    fun ruleViolationDisplayKeepsReasonAfterOperationTime() {
        val violation = ruleRecord(
            id = 201L,
            kind = LibrarySeatRuleRecordKind.VIOLATION,
            occurredAt = at(2026, 12, 16, 8, 25),
            start = at(2026, 12, 16, 8, 0),
            end = at(2026, 12, 16, 14, 0),
            violationType = LibrarySeatViolationType.NO_CHECK_IN,
            detailLoaded = true,
            deadline = at(2026, 12, 16, 8, 20),
        )
        val display = formatRuleRecordDisplay(violation, 2026)
        assertEquals("违约", display.kindLabel)
        assertEquals("违约", display.operationLabel)
        assertEquals("当日 08:25", display.operationTime)
        assertEquals("未在规定时间内签到", display.violationReason)

        val nextDay = violation.copy(occurredAtEpochMillis = at(2026, 12, 17, 0, 5))
        assertEquals("12-17 00:05", formatRuleOperationTime(nextDay, 2026))
    }

    @Test
    fun degradationMessageDistinguishesFailedParts() {
        val now = nowAt(2026, 12, 17, 10, 0)
        val base = LibrarySeatRuleOverview.empty(now)
        val allFailed = base.copy(
            configDegraded = true,
            cancellationsLoadFailed = true,
            violationsLoadFailed = true,
            cancellationsComplete = false,
            violationsComplete = false,
        )
        val message = rulePanelDegradationMessage(allFailed)
        assertTrue(message.contains("规则配置读取失败"))
        assertTrue(message.contains("取消记录加载失败"))
        assertTrue(message.contains("违约记录加载失败"))
        assertTrue(message.contains("不会按 0 条展示"))
        assertTrue(rulePanelDegradationMessage(base.copy(cancellationsLoadFailed = true)).contains("取消记录加载失败"))
    }

    private fun sampleRecords(): List<LibrarySeatRuleRecord> = listOf(
        ruleRecord(
            id = 101L,
            kind = LibrarySeatRuleRecordKind.CANCELLED,
            occurredAt = at(2026, 12, 17, 9, 10),
            start = at(2026, 12, 17, 8, 0),
            end = at(2026, 12, 17, 14, 0),
        ),
        ruleRecord(
            id = 102L,
            kind = LibrarySeatRuleRecordKind.CANCELLED,
            occurredAt = at(2026, 12, 15, 11, 0),
            start = at(2026, 12, 15, 8, 0),
            end = at(2026, 12, 15, 14, 0),
        ),
        ruleRecord(
            id = 103L,
            kind = LibrarySeatRuleRecordKind.CANCELLED,
            occurredAt = at(2026, 12, 13, 12, 0),
            start = at(2026, 12, 13, 8, 0),
            end = at(2026, 12, 13, 14, 0),
        ),
        ruleRecord(
            id = 201L,
            kind = LibrarySeatRuleRecordKind.VIOLATION,
            occurredAt = at(2026, 12, 16, 8, 25),
            start = at(2026, 12, 16, 8, 0),
            end = at(2026, 12, 16, 14, 0),
            violationType = LibrarySeatViolationType.NO_CHECK_IN,
            detailLoaded = true,
            deadline = at(2026, 12, 16, 8, 20),
        ),
        ruleRecord(
            id = 202L,
            kind = LibrarySeatRuleRecordKind.VIOLATION,
            occurredAt = at(2026, 12, 10, 22, 0),
            start = at(2026, 12, 10, 18, 0),
            end = at(2026, 12, 10, 23, 55),
            violationType = LibrarySeatViolationType.NO_SIGN_BACK,
            detailLoaded = true,
            deadline = at(2026, 12, 10, 23, 55),
        ),
    )

    private fun ruleRecord(
        id: Long,
        kind: LibrarySeatRuleRecordKind,
        occurredAt: Long,
        start: Long,
        end: Long,
        violationType: LibrarySeatViolationType? = null,
        detailLoaded: Boolean = false,
        deadline: Long? = null,
    ): LibrarySeatRuleRecord = LibrarySeatRuleRecord(
        id = id,
        kind = kind,
        roomId = 12L,
        roomName = "第一自习室（5层）",
        seatNum = id.toString().takeLast(2).padStart(3, '0'),
        reservationDate = LocalDate(2026, 12, 16),
        startTimeEpochMillis = start,
        endTimeEpochMillis = end,
        createdAtEpochMillis = start - 3_600_000L,
        updatedAtEpochMillis = occurredAt,
        occurredAtEpochMillis = occurredAt,
        originalStatus = if (kind == LibrarySeatRuleRecordKind.VIOLATION) 0 else 0,
        violationType = violationType,
        violationDeadlineEpochMillis = deadline,
        detailLoaded = detailLoaded,
    )

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime(year, month, day, hour, minute).toInstant(SchoolTimeZone).toEpochMilliseconds()

    private fun nowAt(year: Int, month: Int, day: Int, hour: Int, minute: Int): Instant =
        Instant.fromEpochMilliseconds(at(year, month, day, hour, minute))

    private class FixedClock(private val instant: Instant) : Clock {
        override fun now(): Instant = instant
    }

    private class RuleFakeSeatRepository(
        var ruleOverview: LibrarySeatRuleOverview? = null,
        var ruleFailure: LibrarySeatException? = null,
    ) : LibrarySeatRepository {
        val ruleCalls = mutableListOf<Instant>()
        var beforeLoadRule: suspend () -> Unit = {}

        override suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot {
            val slots = DEFAULT_BJTU_SEAT_SLOTS
            return LibrarySeatDaySnapshot(
                date = date,
                slots = slots,
                rooms = emptyList(),
                maxAdvanceDays = 1,
                fetchedAtEpochSeconds = 1_800_000_000L,
            )
        }

        override suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid =
            LibrarySeatRoomGrid(roomId = roomId, seatNums = emptyList())

        override suspend fun loadIndexSummary(): LibrarySeatIndexSummary = LibrarySeatIndexSummary()

        override suspend fun loadRuleOverview(now: Instant): LibrarySeatRuleOverview {
            ruleCalls.add(now)
            beforeLoadRule()
            ruleFailure?.let { throw it }
            return ruleOverview ?: LibrarySeatRuleOverview.empty(now)
        }
    }
}
