package team.bjtuss.bjtuselfservice.shared.feature.home

import team.bjtuss.bjtuselfservice.shared.runtime.AccountWork
import team.bjtuss.bjtuselfservice.shared.runtime.inAccount
import team.bjtuss.bjtuselfservice.shared.runtime.accountState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusFailure
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRepository
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeStatus

data class HomeUiState(
    val status: HomeStatus? = null,
    val isRefreshing: Boolean = false,
    val failure: HomeStatusFailure? = null,
    val refreshedFromNetwork: Boolean = false,
)

class HomeScreenModel internal constructor(
    private val repository: HomeStatusRepository,
    private val accountWork: AccountWork? = null,
    /** 小花台词三级数据源；预览/旧调用方不传时只使用内置词库。 */
    internal val flowerQuotes: FlowerQuoteRepository? = null,
    private val preferencesProvider: () -> AppPreferences = { AppPreferences() },
) {
    /**
     * 首页空闲文案的会话级状态：洗牌队列、当前分桶与游标都随模型存活，
     * 切换底部 Tab 或页面重建后不会突然换句。
     */
    internal val idleQuotes = HomeIdleQuoteDeck(
        pools = { flowerQuotes?.poolsFor(preferencesProvider()) ?: HomeIdleQuotePools.all() },
        sourcesRevision = { flowerQuotes?.revision ?: 0 },
        sourceModeKey = {
            val prefs = preferencesProvider()
            val provider = FlowerAiProvider.fromSetting(prefs.flowerAiProvider)
            val baseUrl = prefs.flowerAiBaseUrl.ifBlank { provider.defaultBaseUrl }
            val hasKey = flowerQuotes?.state?.value?.hasApiKeyFor(baseUrl) == true
            "${prefs.flowerAiEnabled}:$hasKey"
        },
    )

    private val mutableState = accountWork.accountState(HomeUiState())
    val state: StateFlow<HomeUiState> = mutableState.asStateFlow()
    private val refreshMutex = Mutex()
    private var pendingInitialRefresh = false
    private var quoteRefreshStarted = false

    suspend fun initialize(refreshFromNetwork: Boolean = true) =
        accountWork.inAccount { initializeInAccount(refreshFromNetwork) }

    private suspend fun initializeInAccount(refreshFromNetwork: Boolean) {
        if (refreshFromNetwork && !quoteRefreshStarted) {
            quoteRefreshStarted = true
            flowerQuotes?.let { quotes ->
                quotes.initialize()
                accountWork?.let { work ->
                    quotes.refreshIfDue(preferencesProvider(), work.scope(Dispatchers.Default))
                }
            }
        }
        if (mutableState.value.status == null && !pendingInitialRefresh) {
            mutableState.value = mutableState.value.copy(status = runCatching(repository::load).getOrNull())
            pendingInitialRefresh = true
        }
        if (refreshFromNetwork && pendingInitialRefresh) {
            pendingInitialRefresh = false
            refresh()
        }
    }

    /**
     * 回到首页时静默检查远端词库：内部按 15 分钟冷却与跨天判断，不会每次切页都发请求。
     * 后台执行，首页首帧不等待。
     */
    internal fun refreshQuotesIfDue() {
        val quotes = flowerQuotes ?: return
        val work = accountWork ?: return
        quotes.refreshIfDue(preferencesProvider(), work.scope(Dispatchers.Default))
    }

    /**
     * 刷新首页状态。
     *
     * 切后台/协程取消时若不清掉 [HomeUiState.isRefreshing]，首页顶栏会一直显示「同步中」，
     * 且旧实现用 isRefreshing 当互斥会导致后续刷新永远直接 return（假同步）。
     */
    suspend fun refresh() = accountWork.inAccount { refreshInAccount() }

    private suspend fun refreshInAccount() {
        if (!refreshMutex.tryLock()) return
        try {
            mutableState.value = mutableState.value.copy(isRefreshing = true, failure = null)
            mutableState.value = when (val result = repository.refresh()) {
                is HomeStatusRefreshResult.Success -> HomeUiState(status = result.status, refreshedFromNetwork = true)
                is HomeStatusRefreshResult.Failure -> HomeUiState(
                    status = result.cached ?: mutableState.value.status,
                    failure = result.reason,
                )
            }
        } catch (error: CancellationException) {
            // 取消仍须结束 loading；继续向上抛出，避免吞掉结构化并发取消。
            clearRefreshing()
            throw error
        } catch (_: Exception) {
            mutableState.value = mutableState.value.copy(
                isRefreshing = false,
                failure = HomeStatusFailure.NETWORK,
            )
        } finally {
            clearRefreshing()
            refreshMutex.unlock()
        }
    }

    private fun clearRefreshing() {
        val current = mutableState.value
        if (current.isRefreshing) {
            mutableState.value = current.copy(isRefreshing = false)
        }
    }
}
