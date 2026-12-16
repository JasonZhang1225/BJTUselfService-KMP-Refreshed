package team.bjtuss.bjtuselfservice.shared.feature.assignment

import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.data.home.HomeChangeFeedRepository
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeChangeDomain
import team.bjtuss.bjtuselfservice.shared.domain.home.toHomeChangeRecord
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignmentChange
import team.bjtuss.bjtuselfservice.shared.domain.homework.manualAssignmentChange
import team.bjtuss.bjtuselfservice.shared.domain.homework.newManualAssignmentId

internal data class ManualAssignmentUiState(
    val items: List<ManualAssignment> = emptyList(),
    val loading: Boolean = false,
    val loadFailed: Boolean = false,
)

internal enum class ManualAssignmentWrite { Applied, NoticeFailed, Invalid, Stale, Failed }

/** Lives with the account, so switching pages does not cancel committed edits or make a second cache reader. */
internal class ManualAssignmentModel(
    private val cache: CacheStore,
    private val accountScope: String,
    private val changeFeed: HomeChangeFeedRepository,
    private val scope: CoroutineScope,
    private val now: () -> Long = { Clock.System.now().epochSeconds },
) {
    private val mutableState = MutableStateFlow(ManualAssignmentUiState(loading = true))
    val state = mutableState.asStateFlow()
    private val reloadGeneration = MutableStateFlow(0L)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val observedAssignments = reloadGeneration.flatMapLatest {
        cache.manualAssignmentInvalidations(accountScope).map {
            Result.success(cache.manualAssignments(accountScope))
        }.catch { emit(Result.failure(it)) }
    }.conflate()

    init {
        scope.launch {
            observedAssignments.collect { result ->
                val previous = mutableState.value
                val next = result.getOrNull()
                mutableState.value = ManualAssignmentUiState(
                    items = if (next == null || next == previous.items) previous.items else next,
                    loadFailed = result.isFailure,
                )
            }
        }
    }

    private val mutableSelectedId = MutableStateFlow<String?>(null)
    val selectedId = mutableSelectedId.asStateFlow()

    fun select(id: String) { mutableSelectedId.value = id }

    fun reload() { reloadGeneration.value += 1L }

    suspend fun save(form: ManualAssignmentForm, existing: ManualAssignment?): ManualAssignmentWrite = perform {
        val item = form.build(existing, now()) ?: return@perform ManualAssignmentWrite.Invalid
        if (existing != null && manualAssignmentChange(existing, item) == null) return@perform ManualAssignmentWrite.Applied
        publish(cache.saveManualAssignment(accountScope, item, expectedRevision = existing?.revision))
    }

    suspend fun setCompleted(existing: ManualAssignment, completed: Boolean): ManualAssignmentWrite = perform {
        if (existing.completed == completed) return@perform ManualAssignmentWrite.Applied
        val updated = existing.copy(
            completed = completed,
            revision = newManualAssignmentId(),
            updatedAt = maxOf(now(), existing.updatedAt),
        )
        publish(cache.saveManualAssignment(accountScope, updated, expectedRevision = existing.revision))
    }

    suspend fun delete(existing: ManualAssignment): ManualAssignmentWrite = perform {
        publish(cache.deleteManualAssignment(accountScope, existing.id, existing.revision, now()))
    }

    private suspend fun perform(action: suspend () -> ManualAssignmentWrite): ManualAssignmentWrite = scope.async {
        try {
            action()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            ManualAssignmentWrite.Failed
        }
    }.await()

    private suspend fun publish(change: ManualAssignmentChange?): ManualAssignmentWrite {
        if (change == null) return ManualAssignmentWrite.Stale
        // Explicit user edits are events, not a first-sync baseline; include the very first creation too.
        val recorded = changeFeed.acceptRefresh(HomeChangeDomain.MANUAL_ASSIGNMENT, true, listOf(change.toHomeChangeRecord()))
        return if (recorded) ManualAssignmentWrite.Applied else ManualAssignmentWrite.NoticeFailed
    }
}
