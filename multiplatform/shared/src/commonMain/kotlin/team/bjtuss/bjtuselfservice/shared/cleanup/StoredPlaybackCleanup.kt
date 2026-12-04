package team.bjtuss.bjtuselfservice.shared.cleanup

import team.bjtuss.bjtuselfservice.shared.feature.courseware.*
import team.bjtuss.bjtuselfservice.shared.files.StreamingDestinationResult
import team.bjtuss.bjtuselfservice.shared.media.MediaWorkDirectory

/** Removes an inactive application-owned store. Export destinations are never inferred from paths. */
suspend fun clearStoredPlaybackData(store: PlaybackTaskStore, restore: suspend (String, String) -> StreamingDestinationResult): Boolean =
    clearStoredPlaybackData(store, restore, protectedTaskIds = emptySet())

/** [protectedTaskIds] 对应的记录与工作目录保持原状，供空间清理跳过运行中的任务。 */
internal suspend fun clearStoredPlaybackData(
    store: PlaybackTaskStore,
    restore: suspend (String, String) -> StreamingDestinationResult,
    protectedTaskIds: Set<String>,
): Boolean {
    val records = try { store.load() } catch (_: Exception) { return false }
    val retained = mutableListOf<StoredPlaybackTask>()
    val failed = mutableListOf<StoredPlaybackTask>()
    for (record in records) {
        if (record.task.id in protectedTaskIds) {
            retained += record
            continue
        }
        var ok = record.task.id.matches(Regex("[A-Za-z0-9_-]{1,160}"))
        val request = record.request
        if (ok && record.task.phase != PlaybackTaskPhase.DONE && request != null) {
            for ((index, token) in request.destinations.withIndex()) {
                if (request.committed.getOrNull(index) == true) continue
                if (token == null) { ok = false; continue }
                try {
                    val opened = restore(token, record.task.outputs.getOrNull(index).orEmpty())
                    if (opened !is StreamingDestinationResult.Opened) ok = false
                    else if (!opened.destination.recoveredOutputMayBeCommitted && !opened.destination.isRecoveryCommitAmbiguous()) opened.destination.abortForCleanup()
                } catch (_: Exception) { ok = false }
            }
        }
        if (ok && runCatching { MediaWorkDirectory.forTask(record.task.id, store.workRoot).deleteAll() }.isFailure) ok = false
        if (!ok) failed += record
    }
    return try {
        store.save(retained + failed)
        if (failed.isEmpty()) MediaWorkDirectory.purgeStale(keep = protectedTaskIds, workRoot = store.workRoot)
        failed.isEmpty()
    } catch (_: Exception) { false }
}
