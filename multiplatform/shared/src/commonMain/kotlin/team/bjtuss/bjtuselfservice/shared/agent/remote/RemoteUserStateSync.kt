package team.bjtuss.bjtuselfservice.shared.agent.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionKey
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionStore
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionSyncEntry
import team.bjtuss.bjtuselfservice.shared.feature.assignment.assignmentOverrideRank
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackPositionStore
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackProgressEntry

private const val MAX_USER_STATE_EPOCH_MS = 253_402_214_399_000L
private const val MAX_ASSIGNMENT_OVERRIDES = 2_000
private const val MAX_USER_STATE_BYTES = 256 * 1024
private val assignmentKeyPattern =
    Regex("^(?:(?:course_platform|phyvlab):(?:[0-9]{1,10}:)?[1-9][0-9]{0,8}|citel:(?:[0-9]{1,10}:)?[1-9][0-9]{0,8}(?::[pw])?)$")
private val lessonKeyPattern = Regex("^[A-Za-z0-9:_-]{3,128}$")

internal fun PlaybackProgressEntry.validForRemoteSync(): Boolean =
    lessonKeyPattern.matches(lessonKey) && positionMs >= 0 && (durationMs ?: 0) >= 0 &&
        updatedAt in 1..MAX_USER_STATE_EPOCH_MS

internal fun RemoteCall.Failure.isUserStateUpgrade(): Boolean =
    code in setOf("user_state_unsupported", "not_found", "unsupported",
        RemoteErrorCode.USER_STATE_SCHEMA_MISMATCH, RemoteErrorCode.USER_STATE_STORAGE_UNAVAILABLE)

/** Apply and send only the resources explicitly enabled for this pairing. */
internal suspend fun syncRemoteUserState(
    api: RemoteSiteClient,
    config: RemoteAgentConfig,
    completion: AssignmentCompletionStore?,
    positions: PlaybackPositionStore?,
    admit: suspend (() -> Unit) -> Boolean,
): RemoteCall<Unit>? = withContext(Dispatchers.Default) {
    val assignments = completion?.takeIf { RemoteScope.ASSIGNMENTS in config.scopeSet }
    val playback = positions?.takeIf { RemoteScope.PLAYBACK in config.scopeSet }
    if (assignments == null && playback == null) return@withContext RemoteCall.Ok(Unit)
    try {
        val binding = RemoteManualBinding(requireNotNull(config.accountBindingId), config.scopesRevision)

        suspend fun merge(remote: RemoteUserState): Boolean {
            assignments?.mergeRemote(remote.assignmentOverrides.mapNotNull { item ->
                if (!assignmentKeyPattern.matches(item.assignmentKey) || item.updatedAt !in 1..MAX_USER_STATE_EPOCH_MS) return@mapNotNull null
                val key = AssignmentCompletionKey.fromRemoteKey(item.assignmentKey) ?: return@mapNotNull null
                AssignmentCompletionSyncEntry(key, item.state, item.updatedAt)
            }, admit)
            return admit {
                playback?.mergeRemote(remote.playbackProgress.map {
                    PlaybackProgressEntry(it.lessonKey, it.positionMs, it.durationMs, it.updatedAt)
                }.filter { it.validForRemoteSync() })
            }
        }
        fun schemaMismatch() = RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, RemoteErrorCode.USER_STATE_SCHEMA_MISMATCH)

        if (!admit {}) return@withContext null
        val pulled = api.getUserState(binding)
        if (!admit {}) return@withContext null
        if (pulled is RemoteCall.Failure) return@withContext pulled.normalizedUserStateFailure()
        val remote = (pulled as RemoteCall.Ok).value
        if (remote.schemaVersion != REMOTE_USER_STATE_SCHEMA_VERSION) return@withContext schemaMismatch()
        if (!merge(remote)) return@withContext null

        val overrides = assignments?.syncEntriesSnapshot().orEmpty()
            .sortedWith(compareByDescending<AssignmentCompletionSyncEntry> { it.updatedAt }.thenByDescending { it.key.remoteKey })
            .mapNotNull { entry ->
                val key = entry.key.remoteKey?.takeIf(assignmentKeyPattern::matches) ?: return@mapNotNull null
                if (entry.updatedAt !in 1..MAX_USER_STATE_EPOCH_MS ||
                    assignmentOverrideRank(entry.state) < 0) return@mapNotNull null
                RemoteAssignmentOverride(key, entry.state, entry.updatedAt)
            }.take(MAX_ASSIGNMENT_OVERRIDES)
        val progress = playback?.syncEntries().orEmpty().map {
            RemotePlaybackProgress(it.lessonKey, it.positionMs, it.durationMs, it.updatedAt)
        }
        if (overrides.isEmpty() && progress.isEmpty()) return@withContext RemoteCall.Ok(Unit)
        val outgoing = RemoteUserState(assignmentOverrides = overrides, playbackProgress = progress)
        val requests = if (remoteJson.encodeToString(RemoteUserState.serializer(), outgoing).length <= MAX_USER_STATE_BYTES) {
            listOf(outgoing)
        } else {
            // Valid keys and states are ASCII. Each resource fits on its own at the protocol row limit.
            listOf(outgoing.copy(playbackProgress = emptyList()), outgoing.copy(assignmentOverrides = emptyList()))
        }
        for (request in requests) {
            if (!admit {}) return@withContext null
            val written = api.putUserState(binding, request)
            if (!admit {}) return@withContext null
            if (written is RemoteCall.Failure) return@withContext written.normalizedUserStateFailure()
            val merged = (written as RemoteCall.Ok).value
            if (merged.schemaVersion != REMOTE_USER_STATE_SCHEMA_VERSION) return@withContext schemaMismatch()
            if (!merge(merged)) return@withContext null
        }
        RemoteCall.Ok(Unit)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "user_state_local_storage", "本机用户态暂时无法同步")
    }
}

private fun RemoteCall.Failure.normalizedUserStateFailure(): RemoteCall.Failure =
    if (code == "not_found" || code == "unsupported") copy(code = "user_state_unsupported") else this
