package team.bjtuss.bjtuselfservice.shared.feature.library

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryException
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryFailure
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryFailureKind
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryLoan
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryLoanPage
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryRenewResult
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryRepository
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryUser
import team.bjtuss.bjtuselfservice.shared.domain.home.agendaWeekMarks
import team.bjtuss.bjtuselfservice.shared.domain.home.buildHomeAgenda
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.feature.home.homeBookReturns
import team.bjtuss.bjtuselfservice.shared.feature.presentation.AccountPageStateModel
import team.bjtuss.bjtuselfservice.shared.feature.presentation.PresentationSources
import team.bjtuss.bjtuselfservice.shared.runtime.AccountWork

/**
 * 图书馆页面模型测试：全部用合成数据与固定时钟，不碰真实网络和系统时间。
 * 每条用例只验证 [LibraryModel] 的状态迁移与续借副作用，不覆盖 UI。
 */
class LibraryModelTest {
    /** 2026-07-20T00:00:00Z；配合 UTC 时区让「逾期/7 天内到期」判断可复现。 */
    private val testNow: Long = 1_784_505_600L

    @Test
    fun refreshFillsUserLoansHistoryAndLastSync() = runBlocking {
        val fake = FakeLibraryRepository(
            loans = listOf(
                loan(1, dueDate = "2026-07-25"),
                loan(2, dueDate = "2026-07-18"),
            ),
            history = listOf(historyLoan(9)),
            historyTotal = 150,
        )
        val model = libraryModel(fake)

        model.refresh()
        val state = model.state.value

        assertEquals("读者甲", state.user?.name)
        assertFalse(state.loading)
        assertFalse(state.refreshing)
        assertEquals(listOf(1L, 2L), state.loans.map(LibraryLoan::loanId))
        assertEquals(2, state.loansTotal)
        assertEquals(listOf(9L), state.history.map(LibraryLoan::loanId))
        assertEquals(150, state.historyTotal)
        assertTrue(state.historyHasMore, "total=150 rows=100 时历史应标记还有下一页")
        assertEquals(1, fake.userLoads)
        assertEquals(1, fake.loanLoads)
        assertEquals(1, fake.historyLoads)
        assertEquals(testNow, state.lastSyncEpochSeconds)

        // 首页提醒由当前借阅派生：一笔逾期、一笔 7 天内到期，历史不参与。
        val reminder = model.reminder.value
        assertEquals(2, reminder.total)
        assertEquals(listOf(2L), reminder.overdue.map(LibraryLoan::loanId))
        assertEquals(listOf(1L), reminder.dueSoon.map(LibraryLoan::loanId))
    }

    @Test
    fun refreshFailureKeepsExistingDataAndSetsFailure() = runBlocking {
        val fake = FakeLibraryRepository()
        val model = libraryModel(fake)
        model.refresh()
        val before = model.state.value
        val syncBefore = before.lastSyncEpochSeconds

        fake.loansFailure = LibraryFailure(LibraryFailureKind.NETWORK)
        model.refresh()
        val after = model.state.value

        assertFalse(after.loading)
        assertFalse(after.refreshing)
        assertEquals(LibraryFailureKind.NETWORK, after.failure?.kind)
        // 失败保留旧数据，不闪空；lastSync 也不应被这次失败覆盖。
        assertEquals(before.user, after.user)
        assertEquals(before.loans, after.loans)
        assertEquals(before.history, after.history)
        assertEquals(syncBefore, after.lastSyncEpochSeconds)
    }

    @Test
    fun initialFailureLeavesNoDataAndRetryRecovers() = runBlocking {
        val fake = FakeLibraryRepository(userFailure = LibraryFailure(LibraryFailureKind.SESSION_EXPIRED))
        val model = libraryModel(fake)

        model.initialize()
        assertNull(model.state.value.user)
        assertNull(model.state.value.lastSyncEpochSeconds)
        assertEquals(LibraryFailureKind.SESSION_EXPIRED, model.state.value.failure?.kind)
        assertFalse(model.state.value.loading)

        fake.userFailure = null
        model.retry()
        assertNotNull(model.state.value.user)
        assertNull(model.state.value.failure)
    }

    @Test
    fun initializeAndHomeAutoSyncLoadOnlyOncePerSession() = runBlocking {
        val pageFirst = FakeLibraryRepository()
        val pageModel = libraryModel(pageFirst)
        pageModel.initialize()
        pageModel.initialize()
        assertEquals(1, pageFirst.userLoads, "页面重复进入不应重复握手")
        // 页面已经同步过，首页提醒不再触发第二次自动同步。
        pageModel.refreshIfNeeded()
        pageModel.refreshIfNeeded()
        assertEquals(1, pageFirst.userLoads)

        val homeFirst = FakeLibraryRepository()
        val homeModel = libraryModel(homeFirst)
        homeModel.refreshIfNeeded()
        homeModel.refreshIfNeeded()
        assertEquals(1, homeFirst.userLoads, "每个会话只自动同步一次")
        homeModel.initialize()
        assertEquals(1, homeFirst.userLoads, "首页已同步后页面进入不再重复请求")
    }

    @Test
    fun manualRefreshShowsProgressWhileSharingSilentRefresh() = runBlocking {
        val fake = FakeLibraryRepository()
        val model = libraryModel(fake)
        model.refresh()
        model.renewSelected() // Leave an existing page message with no loan selected.
        val oldMessage = model.state.value.message
        assertNotNull(oldMessage)

        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        fake.beforeLoadUser = { entered.complete(Unit); release.await() }
        val silent = launch { model.refresh(silent = true) }
        withTimeout(5_000) { entered.await() }
        assertEquals(oldMessage, model.state.value.message)
        assertFalse(model.state.value.refreshing)

        val manual = launch(start = CoroutineStart.UNDISPATCHED) { model.refresh() }
        assertTrue(model.state.value.refreshing)
        assertNull(model.state.value.message)
        assertFalse(manual.isCompleted)
        release.complete(Unit)
        silent.join()
        manual.join()

        assertFalse(model.state.value.refreshing)
        assertEquals(2, fake.userLoads)
        assertEquals(2, fake.loanLoads)
        assertEquals(2, fake.historyLoads)
    }

    @Test
    fun overlappingFailureIsSharedAndLaterRetryStartsAnotherRefresh() = runBlocking {
        val fake = FakeLibraryRepository()
        val model = libraryModel(fake)
        model.refresh()
        val before = model.state.value
        fake.loansFailure = LibraryFailure(LibraryFailureKind.NETWORK)

        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        fake.beforeLoadUser = { entered.complete(Unit); release.await() }
        val silent = launch { model.refresh(silent = true) }
        withTimeout(5_000) { entered.await() }
        val manual = launch(start = CoroutineStart.UNDISPATCHED) { model.retry() }
        release.complete(Unit)
        silent.join()
        manual.join()

        assertEquals(2, fake.userLoads)
        assertEquals(2, fake.loanLoads)
        assertEquals(1, fake.historyLoads)
        assertEquals(LibraryFailureKind.NETWORK, model.state.value.failure?.kind)
        assertEquals(before.loans, model.state.value.loans)
        assertEquals(before.history, model.state.value.history)
        assertEquals(before.lastSyncEpochSeconds, model.state.value.lastSyncEpochSeconds)
        assertFalse(model.state.value.refreshing)

        fake.loansFailure = null
        model.retry()
        assertEquals(3, fake.userLoads)
        assertEquals(3, fake.loanLoads)
        assertEquals(2, fake.historyLoads)
        assertNull(model.state.value.failure)
    }

    @Test
    fun sharedRefreshSurvivesCallerCancellationAndStopsAtAccountEnd() = runBlocking {
        val account = AccountWork()
        val fake = FakeLibraryRepository()
        val model = LibraryModel(fake, accountWork = account, refreshScope = account.scope(Dispatchers.Unconfined))
        try {
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            fake.beforeLoadUser = { entered.complete(Unit); release.await() }
            val first = launch { model.initialize() }
            withTimeout(5_000) { entered.await() }
            val second = launch(start = CoroutineStart.UNDISPATCHED) { model.refresh() }
            first.cancelAndJoin()
            release.complete(Unit)
            second.join()
            assertEquals(1, fake.userLoads)
            assertEquals(1, fake.loanLoads)
            assertEquals(1, fake.historyLoads)

            val nextEntered = CompletableDeferred<Unit>()
            val stopped = CompletableDeferred<Unit>()
            fake.beforeLoadUser = {
                nextEntered.complete(Unit)
                try { awaitCancellation() } finally { stopped.complete(Unit) }
            }
            val next = launch { model.refresh() }
            withTimeout(5_000) { nextEntered.await() }
            account.stop()
            withTimeout(5_000) { stopped.await(); account.join(); next.join() }
            assertTrue(next.isCancelled)
            assertEquals(2, fake.userLoads)
            assertEquals(1, fake.loanLoads)
        } finally {
            account.stop()
            account.join()
        }
    }

    @Test
    fun cancellingSilentCallerWithoutRefreshScopeLetsManualCallerComplete() = runBlocking {
        val fake = FakeLibraryRepository()
        val model = libraryModel(fake)
        val firstEntered = CompletableDeferred<Unit>()
        var attempts = 0
        fake.beforeLoadUser = {
            if (++attempts == 1) {
                firstEntered.complete(Unit)
                awaitCancellation()
            }
        }

        val silent = launch { model.refresh(silent = true) }
        withTimeout(5_000) { firstEntered.await() }
        val manual = launch(start = CoroutineStart.UNDISPATCHED) { model.refresh() }
        silent.cancelAndJoin()
        withTimeout(5_000) { manual.join() }

        assertEquals(2, attempts)
        assertNotNull(model.state.value.user)
        assertFalse(model.state.value.loading)
        assertFalse(model.state.value.refreshing)
        assertNull(model.state.value.failure)
    }

    @Test
    fun concurrentUiMutationsSurviveBackgroundRefreshCompletion() = runBlocking {
        val account = AccountWork()
        try {
            val fake = FakeLibraryRepository()
            val model = LibraryModel(
                repository = fake,
                clock = FixedClock(testNow),
                timeZone = TimeZone.UTC,
                accountWork = account,
                refreshScope = account.scope(Dispatchers.Default),
            )
            model.refresh()

            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            fake.beforeLoadUser = {
                entered.complete(Unit)
                release.await()
            }
            val backgroundRefresh = launch { model.refresh(silent = true) }
            withTimeout(5_000) { entered.await() }

            model.updateTab(LibraryTab.HISTORY)
            model.toggleSelect(1L)

            release.complete(Unit)
            withTimeout(5_000) { backgroundRefresh.join() }

            assertEquals(LibraryTab.HISTORY, model.state.value.tab)
            assertEquals(setOf(1L), model.state.value.selectedLoanIds)
        } finally {
            account.stop()
            account.join()
        }
    }

    @Test
    fun selectionTogglesSelectAllAndClears() = runBlocking {
        val model = libraryModel(FakeLibraryRepository())
        model.refresh()

        model.selectAllVisible()
        assertEquals(setOf(1L, 2L), model.state.value.selectedLoanIds)
        assertTrue(model.state.value.allVisibleSelected)

        model.selectAllVisible()
        assertEquals(emptySet<Long>(), model.state.value.selectedLoanIds)
        assertFalse(model.state.value.allVisibleSelected)

        model.toggleSelect(1L)
        assertEquals(setOf(1L), model.state.value.selectedLoanIds)
        model.toggleSelect(1L)
        assertEquals(emptySet<Long>(), model.state.value.selectedLoanIds)

        model.toggleSelect(2L)
        model.toggleSelect(99L) // 不在当前借阅里的 id 不能选中
        assertEquals(setOf(2L), model.state.value.selectedLoanIds)

        model.clearSelection()
        assertEquals(emptySet<Long>(), model.state.value.selectedLoanIds)
    }

    @Test
    fun refreshPrunesSelectionThatNoLongerExists() = runBlocking {
        val fake = FakeLibraryRepository()
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)

        fake.loans = listOf(loan(2))
        model.refresh()

        assertEquals(emptySet<Long>(), model.state.value.selectedLoanIds)
    }

    @Test
    fun renewSelectedSuccessReloadsLoansAndClearsSelection() = runBlocking {
        val fake = FakeLibraryRepository()
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        model.toggleSelect(2L)
        fake.renewResult = LibraryRenewResult(attempted = 2, renewed = 2, failed = 0)
        val loadsBefore = fake.loanLoads

        model.renewSelected()
        val state = model.state.value

        assertEquals(1, fake.renewCalls)
        assertEquals(listOf(1L, 2L), fake.renewedIds)
        assertEquals(loadsBefore + 1, fake.loanLoads, "续借成功后应重新拉取当前借阅")
        assertEquals(emptySet<Long>(), state.selectedLoanIds)
        assertFalse(state.renewing)
        assertEquals("已续借 2 本，请留意新的应还日期", state.message)
        assertTrue(state.renewResult?.allSucceeded == true)
        // 服务器续借次数已通过重新加载反映到列表里。
        assertEquals(listOf(1, 1), state.loans.map(LibraryLoan::renewTimes))

        model.consumeRenewResult()
        assertNull(model.state.value.renewResult)
    }

    @Test
    fun renewalMovesHomeCountsWithoutManualRefreshEvenWhenTheListIsStale() = runBlocking {
        val account = AccountWork()
        val scope = account.scope(Dispatchers.Unconfined)
        val fake = FakeLibraryRepository(loans = listOf(loan(1, "2026-07-20"), loan(2, "2026-07-20")))
        val model = LibraryModel(fake, FixedClock(testNow), SchoolTimeZone, account, scope)
        val now = LocalDateTime(2026, 7, 20, 8, 0)
        try {
            model.refresh()
            val pages = AccountPageStateModel(PresentationSources(library = model.state), scope, account)
            fun agenda() = buildHomeAgenda(
                emptyList(), emptyList(), now.date, now, SchoolTimeZone,
                bookReturns = assertNotNull(pages.state.value.home.libraryReminder).homeBookReturns(),
            )
            assertEquals(2, agenda().dueSoonBooks.size)
            assertEquals(2, agendaWeekMarks(agenda().days.first()).pendingHomework)
            model.toggleSelect(1L)
            fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(1L to "2026-07-24 17:50:25"))
            // 模拟回查仍返回旧日期。数量相同，只有第一本的应还日期发生变化。
            model.renewSelected()
            withTimeout(5_000) {
                pages.state.first { it.home.libraryReminder?.currentLoans?.firstOrNull()?.dueDate == "2026-07-24 17:50:25" }
            }
            val after = agenda()
            assertEquals(listOf(2L), after.dueSoonBooks.map { it.loanId })
            assertEquals(1, agendaWeekMarks(after.days.first()).pendingHomework)
            assertEquals(1, agendaWeekMarks(after.days[4]).pendingHomework)
            assertEquals(1L, after.days[4].bookReturns.single().loanId)
            assertEquals(1, fake.renewCalls)
        } finally {
            account.stop()
            account.join()
        }
    }

    @Test
    fun confirmedRenewalUpdatesReminderEvenIfReloadFails() = runBlocking {
        val fake = FakeLibraryRepository(loans = listOf(loan(1, "2026-07-20").copy(remainingRenewals = 2)))
        val model = libraryModel(fake)
        model.refresh()
        assertEquals(1, model.reminder.value.warningCount)
        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(1L to "2026-08-20"))
        fake.loansFailure = LibraryFailure(LibraryFailureKind.NETWORK)
        model.renewSelected()
        assertEquals(LibraryFailureKind.NETWORK, model.state.value.failure?.kind)
        assertEquals("2026-08-20", model.state.value.loans.single().dueDate)
        assertEquals(1, model.state.value.loans.single().renewTimes)
        assertEquals(1, model.state.value.loans.single().remainingRenewals)
        assertEquals(0, model.reminder.value.warningCount)
    }

    @Test
    fun confirmedRenewalDatesAccumulateAcrossLaterRenewalsUntilSuccessfulFullRefresh() = runBlocking {
        val fake = FakeLibraryRepository(loans = listOf(loan(1, "2026-07-20"), loan(2, "2026-07-20")))
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(1L to "2026-08-20"))
        model.renewSelected()
        assertEquals("2026-08-20", model.state.value.loans.first { it.loanId == 1L }.dueDate)

        // 第二次续借的回执只有 B；回查仍返回旧列表时，A 已确认的日期不能被撤掉。
        model.toggleSelect(2L)
        fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(2L to "2026-08-20"))
        model.renewSelected()
        assertEquals(listOf("2026-08-20", "2026-08-20"), model.state.value.loans.map(LibraryLoan::dueDate))

        // 成功的全量 loadAll 以服务器最新列表为准，清空确认快照；旧回执不再长期压过列表。
        fake.loans = listOf(loan(1, "2026-07-20"), loan(2, "2026-07-20"))
        model.refresh()
        assertEquals(listOf("2026-07-20", "2026-07-20"), model.state.value.loans.map(LibraryLoan::dueDate))
        assertEquals(2, model.reminder.value.warningCount)
    }

    @Test
    fun confirmedRenewalDoesNotOverrideLaterLibraryCorrection() = runBlocking {
        val fake = FakeLibraryRepository(loans = listOf(loan(1, "2026-07-20")))
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(1L to "2026-08-20"))
        model.renewSelected()
        assertEquals("2026-08-20", model.state.value.loans.single().dueDate)

        // 馆方后来把应还日改早：列表已不是续借前旧值，旧确认快照不得再压过列表。
        fake.loans = listOf(loan(1, "2026-07-25", renewTimes = 1))
        model.refresh()
        assertEquals("2026-07-25", model.state.value.loans.single().dueDate)
    }

    @Test
    fun confirmedRenewalCeilingDoesNotSurviveLibraryIncreaseOfRemainingRenewals() = runBlocking {
        val fake = FakeLibraryRepository(loans = listOf(loan(1, "2026-07-20").copy(remainingRenewals = 1)))
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(1L to "2026-08-20"))
        model.renewSelected()
        assertEquals(0, model.state.value.loans.single().remainingRenewals)

        // 馆方把剩余续借次数重置/提高后，旧 ceiling 不能永远钳小新值。
        fake.loans = listOf(loan(1, "2026-08-20", renewTimes = 1).copy(remainingRenewals = 3))
        model.refresh()
        assertEquals(3, model.state.value.loans.single().remainingRenewals)
    }

    @Test
    fun consecutiveRenewalsOfSameLoanUseLatestReceipt() = runBlocking {
        val fake = FakeLibraryRepository(loans = listOf(loan(1, "2026-07-20")))
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(1L to "2026-08-20"))
        model.renewSelected()
        assertEquals("2026-08-20", model.state.value.loans.single().dueDate)

        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(1L to "2026-09-20"))
        model.renewSelected()
        assertEquals("2026-09-20", model.state.value.loans.single().dueDate)
        assertEquals(2, model.state.value.loans.single().renewTimes)
    }

    @Test
    fun successfulFullLoadDropsConfirmedRenewalSnapshotAndTrustsList() = runBlocking {
        val fake = FakeLibraryRepository(loans = listOf(loan(1, "2026-07-20")))
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(1L to "2026-08-20"))
        model.renewSelected()
        assertEquals("2026-08-20", model.state.value.loans.single().dueDate)

        // 一次成功 loadAll 以列表为权威并清掉确认快照：即使列表是续借前旧值也不再回填确认日期。
        model.refresh()
        assertEquals("2026-07-20", model.state.value.loans.single().dueDate)
        // 快照已清掉，后续刷新继续以列表为准。
        model.refresh()
        assertEquals("2026-07-20", model.state.value.loans.single().dueDate)
    }

    @Test
    fun libraryRollbackToOriginalDueDateAndRemainingRenewalsWinsOnFullRefresh() = runBlocking {
        val fake = FakeLibraryRepository(loans = listOf(loan(1, "2026-07-20").copy(remainingRenewals = 1)))
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(1L to "2026-08-20"))
        model.renewSelected()
        assertEquals("2026-08-20", model.state.value.loans.single().dueDate)
        assertEquals(0, model.state.value.loans.single().remainingRenewals)

        // 馆方撤销续借/重置剩余次数回原值：一次成功刷新即立刻采信，不被旧快照盖回续借后值。
        fake.loans = listOf(loan(1, "2026-07-20").copy(remainingRenewals = 1))
        model.refresh()
        assertEquals("2026-07-20", model.state.value.loans.single().dueDate)
        assertEquals(1, model.state.value.loans.single().remainingRenewals)
    }

    @Test
    fun confirmedRenewalDatesDoNotRestoreRemovedLoan() = runBlocking {
        val fake = FakeLibraryRepository(loans = listOf(loan(1, "2026-07-20"), loan(2, "2026-07-20")))
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(1L to "2026-08-20"))
        model.renewSelected()
        fake.loans = listOf(loan(2, "2026-08-20"))
        model.refresh()
        assertEquals(listOf(2L), model.state.value.loans.map(LibraryLoan::loanId))
    }

    @Test
    fun renewalSameDayReceiptTimeReplacesEarlierListedTime() = runBlocking {
        val fake = FakeLibraryRepository(loans = listOf(loan(1, "2026-07-24 10:00:00")))
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(1L to "2026-07-24 17:50:25"))
        model.renewSelected()
        assertEquals("2026-07-24 17:50:25", model.state.value.loans.single().dueDate)
    }

    @Test
    fun laterListedTimeOnSameDayIsNotOverriddenByOlderReceipt() = runBlocking {
        val fake = FakeLibraryRepository(loans = listOf(loan(1, "2026-07-24 20:00:00")))
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(1L to "2026-07-24 17:50:25"))
        model.renewSelected()
        assertEquals("2026-07-24 20:00:00", model.state.value.loans.single().dueDate)
        model.refresh()
        assertEquals("2026-07-24 20:00:00", model.state.value.loans.single().dueDate)
    }

    @Test
    fun dateOnlyListedDueDateStillGetsReceiptTimePrecision() = runBlocking {
        val fake = FakeLibraryRepository(loans = listOf(loan(1, "2026-07-24")))
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(1L to "2026-07-24 17:50:25"))
        model.renewSelected()
        assertEquals("2026-07-24 17:50:25", model.state.value.loans.single().dueDate)
    }

    @Test
    fun configuredRenewalCountersAdvanceEvenIfReloadFails() = runBlocking {
        val fake = FakeLibraryRepository(loans = listOf(loan(1, "2026-07-20").copy(remainingRenewals = 2)))
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(1, 1, 0, renewedDueDatesByLoanId = mapOf(1L to "2026-08-20"))
        fake.loansFailure = LibraryFailure(LibraryFailureKind.NETWORK)
        model.renewSelected()
        assertEquals(1, model.state.value.loans.single().renewTimes)
        assertEquals(1, model.state.value.loans.single().remainingRenewals)
    }

    @Test
    fun partialRenewalReloadSurvivesLeavingLibraryAndUpdatesOnlySuccessfulBook() = runBlocking {
        val account = AccountWork()
        val fake = FakeLibraryRepository(loans = listOf(loan(1, "2026-07-20"), loan(2, "2026-07-20")))
        val model = LibraryModel(fake, FixedClock(testNow), SchoolTimeZone, account, account.scope(Dispatchers.Unconfined))
        try {
            model.refresh()
            model.selectAllVisible()
            fake.renewResult = LibraryRenewResult(2, 1, 1, failureReasons = listOf("不能续借"))
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            fake.beforeLoadLoans = { entered.complete(Unit); release.await() }
            val caller = launch { model.renewSelected() }
            withTimeout(5_000) { entered.await() }
            caller.cancelAndJoin()
            fake.loans = listOf(loan(1, "2026-08-20"), loan(2, "2026-07-20"))
            release.complete(Unit)
            withTimeout(5_000) { model.reminder.first { it.dueSoon.size == 1 } }
            assertEquals(2L, model.reminder.value.dueSoon.single().loanId)
            assertEquals("2026-08-20", model.state.value.loans.first().dueDate)
            assertEquals(1, fake.renewCalls)
            assertEquals(2, fake.loanLoads)
        } finally {
            account.stop()
            account.join()
        }
    }

    @Test
    fun renewSelectedSuccessMessageShowsNewDueDateWhenServerReturnsIt() = runBlocking {
        val fake = FakeLibraryRepository()
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(
            attempted = 1,
            renewed = 1,
            failed = 0,
            renewedDueDates = listOf("2026-11-20 17:50:25"),
        )

        model.renewSelected()
        val state = model.state.value

        assertEquals("已续借 1 本，新应还日期 2026-11-20 17:50:25", state.message)
        assertTrue(state.renewResult?.failureReasons.orEmpty().isEmpty())
        assertEquals(listOf("2026-11-20 17:50:25"), state.renewResult?.renewedDueDates)
    }

    @Test
    fun renewSelectedPartialFailureKeepsFailureReasons() = runBlocking {
        val fake = FakeLibraryRepository()
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        model.toggleSelect(2L)
        fake.renewResult = LibraryRenewResult(
            attempted = 2,
            renewed = 1,
            failed = 1,
            failureReasons = listOf("已达最大续借次数"),
        )

        model.renewSelected()
        val state = model.state.value

        assertEquals("成功续借 1 本，失败 1 本", state.message)
        assertEquals(listOf("已达最大续借次数"), state.renewResult?.failureReasons)
        assertTrue(state.renewResult?.anySucceeded == true)
        assertFalse(state.renewResult?.allSucceeded == true)
        // 部分失败只弹结果对话框，不额外亮失败横幅。
        assertNull(state.failure)
        assertEquals(emptySet<Long>(), state.selectedLoanIds)
    }

    @Test
    fun renewSelectedTotalFailureSetsFailureAndKeepsSelection() = runBlocking {
        val fake = FakeLibraryRepository()
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)
        fake.renewResult = LibraryRenewResult(
            attempted = 1,
            renewed = 0,
            failed = 1,
            failureReasons = listOf("图书已逾期，不能续借"),
        )

        model.renewSelected()
        val state = model.state.value

        assertEquals("续借失败，1 本图书未续借成功", state.message)
        assertEquals(LibraryFailureKind.SERVER, state.failure?.kind)
        assertEquals(listOf("图书已逾期，不能续借"), state.renewResult?.failureReasons)
        assertFalse(state.renewing)
        // 全部失败时保留选择，方便用户处理后重试；也不重新拉列表。
        assertEquals(setOf(1L), state.selectedLoanIds)
        assertEquals(1, fake.loanLoads)
    }

    @Test
    fun renewNetworkFailureKeepsSelectionAndClearsRenewing() = runBlocking {
        val fake = FakeLibraryRepository()
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(2L)
        fake.renewFailure = LibraryFailure(LibraryFailureKind.NETWORK)

        model.renewSelected()
        val state = model.state.value

        assertEquals(1, fake.renewCalls)
        assertEquals(LibraryFailureKind.NETWORK, state.failure?.kind)
        assertNull(state.renewResult)
        assertEquals(setOf(2L), state.selectedLoanIds)
        assertFalse(state.renewing)
    }

    @Test
    fun renewWithoutSelectionDoesNotCallRepository() = runBlocking {
        val fake = FakeLibraryRepository()
        val model = libraryModel(fake)
        model.refresh()

        model.renewSelected()
        val state = model.state.value

        assertEquals(0, fake.renewCalls)
        assertEquals("请先选择要续借的图书。", state.message)
        assertNull(state.renewResult)
    }

    @Test
    fun frozenUserCannotRenew() = runBlocking {
        val fake = FakeLibraryRepository(user = libraryUser(cardStatus = "3"))
        val model = libraryModel(fake)
        model.refresh()
        model.toggleSelect(1L)

        model.renewSelected()
        val state = model.state.value

        assertEquals(0, fake.renewCalls, "冻结用户不应发出续借请求")
        assertNotNull(state.message)
        assertTrue(state.message!!.contains("冻结"), "冻结提示应说明无法续借")
        assertNull(state.renewResult)
        assertEquals(setOf(1L), state.selectedLoanIds)
        assertFalse(state.renewing)
    }

    private fun libraryModel(repository: LibraryRepository): LibraryModel =
        LibraryModel(repository = repository, clock = FixedClock(testNow), timeZone = TimeZone.UTC)
}

/** kotlin.time.Clock 的最小固定实现：测试不依赖系统时间。 */
private class FixedClock(private val epochSeconds: Long) : Clock {
    override fun now(): Instant = Instant.fromEpochSeconds(epochSeconds)
}

/** 手写假仓库：可注入失败、可观察调用次数，续借成功时模拟服务器更新续借次数。 */
private class FakeLibraryRepository(
    var user: LibraryUser = libraryUser(),
    var loans: List<LibraryLoan> = listOf(loan(1), loan(2)),
    var history: List<LibraryLoan> = listOf(historyLoan(9)),
    var historyTotal: Int? = null,
    var userFailure: LibraryFailure? = null,
    var loansFailure: LibraryFailure? = null,
    var renewFailure: LibraryFailure? = null,
    var renewResult: LibraryRenewResult = LibraryRenewResult(attempted = 0, renewed = 0, failed = 0),
) : LibraryRepository {
    var userLoads = 0
    var loanLoads = 0
    var historyLoads = 0
    var renewCalls = 0
    var renewedIds: List<Long> = emptyList()
    var beforeLoadUser: suspend () -> Unit = {}
    var beforeLoadLoans: suspend () -> Unit = {}

    override suspend fun loadUser(): LibraryUser {
        userLoads++
        beforeLoadUser()
        userFailure?.let { throw LibraryException(it) }
        return user
    }

    override suspend fun loadLoans(page: Int, rows: Int): LibraryLoanPage {
        loanLoads++
        beforeLoadLoans()
        loansFailure?.let { throw LibraryException(it) }
        return LibraryLoanPage(loans = loans, total = loans.size, page = page, rows = rows)
    }

    override suspend fun loadHistory(page: Int, rows: Int): LibraryLoanPage {
        historyLoads++
        return LibraryLoanPage(
            loans = history,
            total = historyTotal ?: history.size,
            page = page,
            rows = rows,
        )
    }

    override suspend fun renew(loanIds: List<Long>): LibraryRenewResult {
        renewCalls++
        renewedIds = loanIds
        renewFailure?.let { throw LibraryException(it) }
        if (renewResult.anySucceeded) {
            loans = loans.map { it.copy(renewTimes = it.renewTimes + 1) }
        }
        return renewResult
    }
}

private fun libraryUser(cardStatus: String = "1"): LibraryUser = LibraryUser(
    name = "读者甲",
    readerBarcode = "R0000000001",
    cardStatus = cardStatus,
    userGroupName = "本科生",
    department = "计算机学院",
    major = "计算机科学与技术",
    deposit = 0,
    prepayment = 0,
    expiredBookCount = 0,
    unprocessedHours = 0,
)

private fun loan(loanId: Long, dueDate: String = "2026-08-05", renewTimes: Int = 0): LibraryLoan = LibraryLoan(
    loanId = loanId,
    title = "合成图书 $loanId",
    author = "合成作者 $loanId",
    callNo = "TP312/$loanId",
    locationName = "主馆",
    libName = "图书馆",
    loanDate = "2026-07-10",
    dueDate = dueDate,
    renewTimes = renewTimes,
)

private fun historyLoan(loanId: Long, returnDate: String = "2026-06-01"): LibraryLoan = LibraryLoan(
    loanId = loanId,
    title = "历史图书 $loanId",
    author = "合成作者 $loanId",
    loanDate = "2026-05-01",
    dueDate = "2026-05-30",
    returnDate = returnDate,
)
