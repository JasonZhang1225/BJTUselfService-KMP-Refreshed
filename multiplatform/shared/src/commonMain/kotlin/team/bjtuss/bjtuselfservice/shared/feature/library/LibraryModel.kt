package team.bjtuss.bjtuselfservice.shared.feature.library

import team.bjtuss.bjtuselfservice.shared.runtime.AccountMutationLock
import team.bjtuss.bjtuselfservice.shared.runtime.AccountWork
import team.bjtuss.bjtuselfservice.shared.runtime.inAccount
import team.bjtuss.bjtuselfservice.shared.runtime.accountState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryException
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryFailure
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryFailureKind
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryLoan
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryReminder
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryRenewResult
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryRepository
import team.bjtuss.bjtuselfservice.shared.data.library.libraryReminder
import team.bjtuss.bjtuselfservice.shared.data.library.toLocalDateOrNull
import team.bjtuss.bjtuselfservice.shared.domain.homework.parseSchoolLocalDateTime

/** 图书馆列表每页条数；本轮不做「加载更多」界面，但分页字段必须如实回填。 */
private const val LIBRARY_PAGE_SIZE = 100

/**
 * 图书馆页面模型：不可变 [LibraryUiState] 快照 + 明确事件入口。
 *
 * 网络副作用只在这里发生，Composable 只发事件、读快照。刷新与续借共用一把 [Mutex]
 * 串行执行：opac 的登录/查询/续借都挂在同一个会话 Cookie 上，并发握手会互相覆盖状态。
 * 图书馆页使用 [reminder]，首页从 [state] 的当前借阅派生提醒。
 */
class LibraryModel(
    private val repository: LibraryRepository,
    private val clock: Clock = Clock.System,
    private val timeZone: TimeZone = TimeZone.currentSystemDefault(),
    private val accountWork: AccountWork? = null,
    private val refreshScope: CoroutineScope? = null,
) {
    private val mutableState = accountWork.accountState(LibraryUiState())
    val state: StateFlow<LibraryUiState> = mutableState.asStateFlow()

    private val mutex = Mutex()
    private val refreshLock = AccountMutationLock()
    private var inFlightRefresh: Refresh? = null

    private class Refresh(var silent: Boolean) {
        var started = false
        lateinit var completion: Deferred<Unit>
    }

    /** 首页提醒的自动同步每个模型实例（≈ 每个登录会话）最多一次。 */
    private var autoSyncRequested = false

    private val mutableReminder = accountWork.accountState(libraryReminder(emptyList(), today()))
    val reminder: StateFlow<LibraryReminder> = mutableReminder.asStateFlow()

    /**
     * 续借成功回执确认过的应还日期与续借计数，按 loanId 在账号内存中累积。
     * 列表回查可能还停在续借前，所有列表回写都先与这份确认快照合并；
     * 只为当前列表里仍存在的借阅合并，不恢复已归还或已移除的条目。
     * 同时记下续借前列表里的旧值（以及历次续借前已经确认过的值）：只有列表仍停在这些旧值时确认值才生效，
     * 馆方之后的更正（改早/重置）以列表为准；一次成功 loadAll 后也会清空快照。
     */
    private data class ConfirmedRenewal(
        val dueDate: String? = null,
        val renewTimes: Int? = null,
        val remainingRenewals: Int? = null,
        val priorDueDates: Set<String> = emptySet(),
        val priorRenewTimes: Set<Int> = emptySet(),
        val priorRemainingRenewals: Set<Int?> = emptySet(),
    )

    private val confirmedRenewals = mutableMapOf<Long, ConfirmedRenewal>()

    /**
     * 首次进入页面时同步一次；已经拿到过用户信息或完成过一次同步就不重复请求。
     * 首次失败后再次进入页面允许重试（失败不会被永久记住）。
     */
    suspend fun initialize() = requestRefresh(silent = true) {
        state.value.user == null && state.value.lastSyncEpochSeconds == null
    }

    /**
     * 首页/磁贴提醒用：每个会话只自动同步一次，之后的提醒刷新交给页面内刷新。
     * 页面已经同步过时直接跳过，避免同一会话重复握手。
     */
    suspend fun refreshIfNeeded() = requestRefresh(silent = true) {
        if (autoSyncRequested) {
            false
        } else {
            autoSyncRequested = true
            state.value.user == null
        }
    }

    /**
     * 用户主动刷新（按钮/重试）。
     *
     * @param silent 静默同步保留原有消息；主动刷新清掉旧消息，失败统一通过 [LibraryUiState.failure] 提示。
     */
    suspend fun refresh(silent: Boolean = false) = requestRefresh(silent)

    private suspend fun requestRefresh(
        silent: Boolean,
        shouldRefresh: () -> Boolean = { true },
    ) = accountWork.inAccount {
        var checked = false
        while (true) {
            val restarted = coroutineScope {
                val completion = refreshLock.withLock {
                    if (!checked) {
                        checked = true
                        if (!shouldRefresh()) return@withLock null
                    }
                    val active = inFlightRefresh
                    if (active != null && !active.completion.isCompleted) {
                        if (!silent && active.silent) {
                            active.silent = false
                            if (active.started) {
                                mutableState.update { current ->
                                    current.copy(refreshing = !current.loading, message = null)
                                }
                            }
                        }
                        return@withLock active.completion
                    }
                    val next = Refresh(silent)
                    // 先登记请求，再启动协程；续借继续与整轮查询共用原有的互斥锁。
                    next.completion = (refreshScope ?: this).async(start = CoroutineStart.LAZY) {
                        mutex.withLock { loadAll(next) }
                    }
                    inFlightRefresh = next
                    next.completion
                } ?: return@coroutineScope false
                try {
                    completion.await()
                    false
                } catch (error: CancellationException) {
                    if (refreshScope != null || !currentCoroutineContext().isActive) throw error
                    refreshLock.withLock {
                        if (inFlightRefresh?.completion === completion) inFlightRefresh = null
                    }
                    true
                }
            }
            if (!restarted) return@inAccount
        }
    }

    /** 切换 tab 不联网；历史数据在 [loadAll] 中与当前借阅一起拉取。 */
    fun updateTab(tab: LibraryTab) {
        mutableState.update { current -> if (current.tab == tab) current else current.copy(tab = tab) }
    }

    /** 只有「当前借阅」里的书能被勾选；历史记录不能续借。 */
    fun toggleSelect(loanId: Long) {
        mutableState.update { current ->
            if (current.loans.none { it.loanId == loanId }) current
            else {
                val selected = current.selectedLoanIds.toMutableSet().apply {
                    if (!add(loanId)) remove(loanId)
                }
                current.copy(selectedLoanIds = selected)
            }
        }
    }

    /** 当前借阅全选/全不选切换。 */
    fun selectAllVisible() {
        mutableState.update { current ->
            if (current.loans.isEmpty()) current
            else {
                val next = if (current.allVisibleSelected) {
                    emptySet()
                } else {
                    current.loans.mapTo(mutableSetOf(), LibraryLoan::loanId)
                }
                current.copy(selectedLoanIds = next)
            }
        }
    }

    fun clearSelection() {
        mutableState.update { current ->
            if (current.selectedLoanIds.isEmpty()) current else current.copy(selectedLoanIds = emptySet())
        }
    }

    /**
     * 续借当前选中的图书。
     *
     * 成功后重新拉取当前借阅（应还日期/续借次数以服务器为准）并清空选择；
     * 全部失败时把 [LibraryFailure] 放进状态，部分失败时保留 [LibraryUiState.renewResult]
     * 让界面展示失败原因。
     */
    suspend fun renewSelected() = accountWork.inAccount { renewSelectedInAccount() }

    private suspend fun renewSelectedInAccount() {
        var reload: Deferred<Unit>? = null
        mutex.withLock {
            val current = state.value
            if (current.renewing) return@withLock
            val user = current.user
            if (user == null) {
                mutableState.update { it.copy(message = "请先同步图书馆信息后再续借。") }
                return@withLock
            }
            if (user.isFrozen) {
                mutableState.update { it.copy(message = "借阅卡已冻结，冻结状态无法续借，请联系图书馆。") }
                return@withLock
            }
            val ids = current.selectedLoans.map(LibraryLoan::loanId)
            if (ids.isEmpty()) {
                mutableState.update { it.copy(message = "请先选择要续借的图书。") }
                return@withLock
            }

            mutableState.update {
                it.copy(renewing = true, failure = null, renewResult = null, message = null)
            }
            try {
                val result = repository.renew(ids)
                val message = when {
                    result.allSucceeded -> result.newDueDate?.let { "已续借 ${result.renewed} 本，新应还日期 $it" }
                        ?: "已续借 ${result.renewed} 本，请留意新的应还日期"
                    result.anySucceeded -> "成功续借 ${result.renewed} 本，失败 ${result.failed} 本"
                    else -> "续借失败，${result.failed} 本图书未续借成功"
                }
                // 成功回执可直接更新应还日期与续借计数。即使后续列表请求失败，首页也能立即移走旧提醒。
                if (result.anySucceeded) recordConfirmedRenewals(result, ids, current.loans)
                val updatedLoans = current.loans.withConfirmedRenewals()
                mutableState.update { latest ->
                    latest.copy(
                        loans = updatedLoans,
                        renewing = false,
                        renewResult = result.takeIf { it.attempted > 0 },
                        message = message,
                        // 全部失败时同时给出失败横幅文案；部分失败只弹结果对话框，不重复亮红条。
                        failure = if (result.renewed == 0 && result.failed > 0) {
                            LibraryFailure(LibraryFailureKind.SERVER, detail = result.failureReasons.firstOrNull())
                        } else {
                            null
                        },
                        selectedLoanIds = if (result.anySucceeded) emptySet() else latest.selectedLoanIds,
                    )
                }
                if (result.anySucceeded) {
                    publishReminder(updatedLoans)
                    // 返回首页后让借阅查询随账号继续执行，续借请求本身仍由页面发起。
                    if (refreshScope == null) {
                        reloadLoansAfterRenew()
                    } else {
                        reload = refreshScope.async(start = CoroutineStart.UNDISPATCHED) {
                            mutex.withLock { reloadLoansAfterRenew() }
                        }
                    }
                }
            } catch (e: CancellationException) {
                mutableState.update { it.copy(renewing = false) }
                throw e
            } catch (e: Exception) {
                val failure = e.asLibraryFailure()
                mutableState.update { it.copy(renewing = false, failure = failure) }
            }
        }
        reload?.await()
    }

    /** 结果对话框关闭后清掉本轮续借结果。 */
    fun consumeRenewResult() {
        mutableState.update { current ->
            if (current.renewResult == null) current else current.copy(renewResult = null)
        }
    }

    /** 页面内消息条关闭。 */
    fun consumeMessage() {
        mutableState.update { current ->
            if (current.message == null) current else current.copy(message = null)
        }
    }

    fun dismissFailure() {
        mutableState.update { current ->
            if (current.failure == null) current else current.copy(failure = null)
        }
    }

    /** 失败卡片上的重试：先清掉旧失败，再走一次用户主动刷新。 */
    suspend fun retry() = accountWork.inAccount { retryInAccount() }

    private suspend fun retryInAccount() {
        dismissFailure()
        refresh()
    }

    /**
     * 依次拉取用户信息、当前借阅、借阅历史；三步全部成功才算刷新完成。
     * 失败时保留旧数据（不清空 loans/history），避免页面闪空。
     */
    private suspend fun loadAll(refresh: Refresh) {
        refreshLock.withLock {
            refresh.started = true
            mutableState.update { before ->
                val firstLoad = before.user == null
                before.copy(
                    loading = firstLoad,
                    refreshing = !firstLoad && !refresh.silent,
                    failure = null,
                    message = if (refresh.silent) before.message else null,
                )
            }
        }
        try {
            val user = repository.loadUser()
            val loansPage = repository.loadLoans(page = 1, rows = LIBRARY_PAGE_SIZE)
            val historyPage = repository.loadHistory(page = 1, rows = LIBRARY_PAGE_SIZE)
            val syncAt = clock.now().epochSeconds
            // 全量刷新拿到的是权威列表：不再用续借确认快照回填，馆方随后的更正/撤销/重置立即生效。
            val loans = loansPage.loans
            val loanIds = loans.mapTo(mutableSetOf(), LibraryLoan::loanId)
            finishRefresh(refresh) {
                copy(
                    loading = false,
                    refreshing = false,
                    user = user,
                    loans = loans,
                    loansTotal = loansPage.total,
                    history = historyPage.loans,
                    historyTotal = historyPage.total,
                    historyHasMore = historyPage.hasMore,
                    // 刷新后已不再借出的书要从选择里摘掉，避免续借到过期 id。
                    selectedLoanIds = selectedLoanIds.filterTo(mutableSetOf(), loanIds::contains),
                    failure = null,
                    message = if (refresh.silent) message else null,
                    lastSyncEpochSeconds = syncAt,
                )
            }
            publishReminder(loans)
            // 成功的全量 loadAll 以服务器最新列表为准：清掉确认快照，馆方之后的更正不再被旧回执长期压过。
            confirmedRenewals.clear()
        } catch (e: CancellationException) {
            // 取消也要结束加载态，否则页面停在进度条上；取消信号本身必须继续抛。
            finishRefresh(refresh) { copy(loading = false, refreshing = false) }
            throw e
        } catch (e: Exception) {
            val failure = e.asLibraryFailure()
            finishRefresh(refresh) { copy(loading = false, refreshing = false, failure = failure) }
        }
    }

    private fun finishRefresh(refresh: Refresh, update: LibraryUiState.() -> LibraryUiState) {
        refreshLock.withLock {
            if (inFlightRefresh === refresh) {
                inFlightRefresh = null
                mutableState.update(update)
            }
        }
    }

    /** 续借成功后只刷新「当前借阅」，历史与用户信息保持不变；失败不覆盖续借成功消息。 */
    private suspend fun reloadLoansAfterRenew() {
        try {
            val page = repository.loadLoans(page = 1, rows = LIBRARY_PAGE_SIZE)
            val loans = page.loans.withConfirmedRenewals()
            val loanIds = loans.mapTo(mutableSetOf(), LibraryLoan::loanId)
            val syncAt = clock.now().epochSeconds
            mutableState.update { current ->
                current.copy(
                    loans = loans,
                    loansTotal = page.total,
                    selectedLoanIds = current.selectedLoanIds.filterTo(mutableSetOf(), loanIds::contains),
                    lastSyncEpochSeconds = syncAt,
                )
            }
            publishReminder(loans)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 续借本身已经成功，列表刷新失败只提示，不回滚结果对话框。
            val failure = e.asLibraryFailure()
            mutableState.update { it.copy(failure = failure) }
        }
    }

    /**
     * 记下成功回执确认的应还日期与可推算的续借计数，按 loanId 累积在当前账号内存里。
     * 全部成功时选中的每本都算成功；部分成功时只认回执显式给出新日期的借阅。
     */
    private fun recordConfirmedRenewals(
        result: LibraryRenewResult,
        requestedIds: List<Long>,
        loans: List<LibraryLoan>,
    ) {
        val dates = result.renewedDueDatesByLoanId
        val succeededIds = if (result.allSucceeded) requestedIds else dates.keys
        if (succeededIds.isEmpty()) return
        val loansById = loans.associateBy(LibraryLoan::loanId)
        for (loanId in succeededIds) {
            val loan = loansById[loanId] ?: continue
            val previous = confirmedRenewals[loanId]
            val dueDate = dates[loanId]?.trim()?.takeIf { it.isNotEmpty() } ?: previous?.dueDate
            val renewTimes = maxOf(previous?.renewTimes ?: 0, loan.renewTimes + 1)
            val remainingRenewals = when {
                loan.remainingRenewals == null -> previous?.remainingRenewals
                previous?.remainingRenewals == null -> (loan.remainingRenewals - 1).coerceAtLeast(0)
                else -> minOf(previous.remainingRenewals, (loan.remainingRenewals - 1).coerceAtLeast(0))
            }
            val priorDueDates = mutableSetOf<String>().apply {
                addAll(previous?.priorDueDates.orEmpty())
                previous?.dueDate?.let(::add)
                add(loan.dueDate)
            }
            val priorRenewTimes = mutableSetOf<Int>().apply {
                addAll(previous?.priorRenewTimes.orEmpty())
                previous?.renewTimes?.let(::add)
                add(loan.renewTimes)
            }
            val priorRemainingRenewals = mutableSetOf<Int?>().apply {
                addAll(previous?.priorRemainingRenewals.orEmpty())
                add(previous?.remainingRenewals)
                add(loan.remainingRenewals)
            }
            confirmedRenewals[loanId] = ConfirmedRenewal(
                dueDate = dueDate,
                renewTimes = renewTimes,
                remainingRenewals = remainingRenewals,
                priorDueDates = priorDueDates,
                priorRenewTimes = priorRenewTimes,
                priorRemainingRenewals = priorRemainingRenewals,
            )
        }
    }

    /**
     * 续借后立即回查可能仍返回续借前的列表。只有列表还停在续借前（或此前已确认过）的旧值时，
     * 才以已确认的较新应还日为准；同一天双方都有时间时比较完整日期时间并保留较晚值，
     * 列表只有日期时允许回执补充时间精度。只修改当前列表里仍存在的借阅，不补回已经从列表中消失的书。
     */
    private fun List<LibraryLoan>.withConfirmedRenewals(): List<LibraryLoan> {
        if (confirmedRenewals.isEmpty()) return this
        return map { loan ->
            val confirmed = confirmedRenewals[loan.loanId] ?: return@map loan
            var updated = loan
            val date = confirmed.dueDate
            val renewed = date?.toLocalDateOrNull()
            val listed = loan.dueDateOrNull
            if (date != null && renewed != null && loan.dueDate in confirmed.priorDueDates) {
                val useConfirmedDate = when {
                    listed == null || listed < renewed -> true
                    listed > renewed -> false
                    else -> isSameDayRenewedDateNewer(loan.dueDate, date)
                }
                if (useConfirmedDate) updated = updated.copy(dueDate = date)
            }
            confirmed.renewTimes?.let {
                if (loan.renewTimes in confirmed.priorRenewTimes && updated.renewTimes < it) {
                    updated = updated.copy(renewTimes = it)
                }
            }
            confirmed.remainingRenewals?.let { ceiling ->
                val current = updated.remainingRenewals
                if (loan.remainingRenewals in confirmed.priorRemainingRenewals &&
                    (current == null || current > ceiling)
                ) {
                    updated = updated.copy(remainingRenewals = ceiling)
                }
            }
            updated
        }
    }

    /**
     * 同一应还日的两个时间文本：双方都带时刻时比较完整日期时间，只有列表是纯日期时才用回执补时间精度。
     * 列表的较晚时间不能被较早的回执覆盖。
     */
    private fun isSameDayRenewedDateNewer(listed: String, renewed: String): Boolean {
        val listedText = listed.trim()
        val renewedText = renewed.trim()
        if (renewedText.length <= 10) return false
        if (listedText.length <= 10) return true
        val listedAt = parseSchoolLocalDateTime(listedText) ?: return false
        val renewedAt = parseSchoolLocalDateTime(renewedText) ?: return false
        return renewedAt > listedAt
    }

    private fun publishReminder(loans: List<LibraryLoan>) {
        mutableReminder.value = libraryReminder(loans, today())
    }

    private fun today(): LocalDate = clock.now().toLocalDateTime(timeZone).date

    private fun Throwable.asLibraryFailure(): LibraryFailure = when (this) {
        is LibraryException -> failure
        // 数据层会把网络/解析失败都包成 LibraryException；走到这里的多半是未预期的服务端错误。
        else -> LibraryFailure(LibraryFailureKind.SERVER)
    }
}
