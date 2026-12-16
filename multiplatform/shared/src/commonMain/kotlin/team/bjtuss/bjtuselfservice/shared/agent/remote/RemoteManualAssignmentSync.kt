package team.bjtuss.bjtuselfservice.shared.agent.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.data.home.HomeChangeFeedRepository
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeChangeDomain
import team.bjtuss.bjtuselfservice.shared.domain.home.toHomeChangeRecord
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignmentChange
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignmentUpload

/** Caller serializes cycles and admits each local mutation only while the captured binding is current. */
internal suspend fun syncRemoteManualAssignments(
    api: RemoteSiteClient,
    config: RemoteAgentConfig,
    cache: CacheStore,
    feed: HomeChangeFeedRepository,
    admit: suspend (() -> Unit) -> Boolean,
): RemoteCall<Unit>? = withContext(Dispatchers.Default) {
    val account = requireNotNull(config.accountScope)
    val site = requireNotNull(config.siteUrl)
    val binding = RemoteManualBinding(requireNotNull(config.accountBindingId), config.scopesRevision)

    suspend fun round(): RemoteCall<Unit>? {
        if (!admit {}) return null
        val pulled = api.getManualAssignments(binding)
        if (!admit {}) return null
        if (pulled is RemoteCall.Failure) return pulled
        check(pulled is RemoteCall.Ok)
        val pending = mutableListOf<ManualAssignmentUpload>()
        var changes: List<ManualAssignmentChange> = emptyList()
        if (!admit {
            changes = cache.mergeRemoteManualAssignments(account, pulled.value.items, site)
            cache.manualAssignmentStates(account).forEach { state ->
                if (state.item.revision != state.baseRevision && (!state.item.deleted || state.baseRevision != null)) {
                    pending += ManualAssignmentUpload(state.item, state.baseRevision)
                }
            }
        }) return null
        // Unlike a school's first full fetch, the first manual pull is a user-visible change.
        if (changes.isNotEmpty()) feed.acceptRefresh(HomeChangeDomain.MANUAL_ASSIGNMENT, true, changes.map { it.toHomeChangeRecord() })

        for (sent in pending.sortedByDescending { it.item.deleted }) {
            var staged = false
            if (!admit { staged = cache.stageManualAssignmentUpload(account, sent) }) return null
            if (!staged) continue // Edited again after enumeration; send the newer edit on the next round.
            val item = sent.item
            val written = if (item.deleted) {
                api.deleteManualAssignment(binding, RemoteManualAssignmentDelete(id = item.id, baseRevision = requireNotNull(sent.baseRevision), revision = item.revision))
            } else {
                api.putManualAssignment(binding, RemoteManualAssignmentPut(baseRevision = sent.baseRevision, item = item))
            }
            if (!admit {}) return null
            when (written) {
                is RemoteCall.Failure -> return written
                is RemoteCall.Ok -> {
                    if (!sent.matches(written.value)) return RemoteCall.Failure(RemoteFailureKind.SERVER_ERROR, "bad_response", "Site 返回的手动作业写入回执不符")
                    if (!admit { cache.ackManualAssignmentUpload(account, sent, written.value) }) return null
                }
            }
        }
        return RemoteCall.Ok(Unit)
    }

    try {
        // Another device wrote between GET and our write. Rebase once; a busy Site waits for the next cycle.
        val first = round()
        if (first is RemoteCall.Failure && first.code == RemoteErrorCode.REVISION_CONFLICT) round() else first
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        if (!admit {}) null else RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "manual_local_storage", "本机手动作业暂时无法同步")
    }
}
