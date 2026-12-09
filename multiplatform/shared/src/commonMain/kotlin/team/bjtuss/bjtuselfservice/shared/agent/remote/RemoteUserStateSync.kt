package team.bjtuss.bjtuselfservice.shared.agent.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionKey
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionStore
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionSyncEntry
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackPositionStore
import team.bjtuss.bjtuselfservice.shared.feature.courseware.PlaybackProgressEntry

/**
 * 轻量用户态同步：只读/写学校作业忽略状态与回放续播，不生成或上传学校快照。
 * Site 端按 key 做 LWW；本机先合并远端，再把本地条目发回去，冲突时以时间戳较大者为准。
 *
 * 旧模板没有该接口时返回 `user_state_unsupported`，调用方把它当作“模板需要升级”并继续其他同步，
 * 不能让缺少 0007 迁移拖垮原有的快照/手动作业协议。
 */
internal suspend fun syncRemoteUserState(
    api: RemoteSiteClient,
    config: RemoteAgentConfig,
    completion: AssignmentCompletionStore?,
    positions: PlaybackPositionStore?,
    admit: suspend (() -> Unit) -> Boolean,
): RemoteCall<Unit>? = withContext(Dispatchers.Default) {
    if (completion == null && positions == null) return@withContext RemoteCall.Ok(Unit)
    try {
        val binding = RemoteManualBinding(requireNotNull(config.accountBindingId), config.scopesRevision)
        if (!admit {}) return@withContext null

        val pulled = api.getUserState(binding)
        if (!admit {}) return@withContext null
        if (pulled is RemoteCall.Failure) {
            return@withContext if (pulled.isUserStateUnsupported()) {
                RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "user_state_unsupported", "服务端尚未提供用户态同步接口，请更新 Site 模板。")
            } else pulled
        }
        val remote = (pulled as RemoteCall.Ok).value
        if (!admit {}) return@withContext null

        completion?.mergeRemote(remote.assignmentOverrides.mapNotNull { item ->
            val key = AssignmentCompletionKey.fromRemoteKey(item.assignmentKey) ?: return@mapNotNull null
            AssignmentCompletionSyncEntry(key, item.state, item.updatedAt)
        })
        if (!admit { positions?.mergeRemote(remote.playbackProgress.map { it.toLocalEntry() }) }) return@withContext null

        val overrides = if (RemoteScope.ASSIGNMENTS in config.scopeSet) {
            completion?.syncEntriesSnapshot().orEmpty().mapNotNull { entry ->
                entry.key.remoteKey?.let { key ->
                    RemoteAssignmentOverride(assignmentKey = key, state = entry.state, updatedAt = entry.updatedAt)
                }
            }
        } else emptyList()
        val progress = positions?.syncEntries().orEmpty().map {
            RemotePlaybackProgress(it.lessonKey, it.positionMs, it.durationMs, it.updatedAt)
        }
        // 只拉不推也允许：另一台设备刚写的状态会在本地合并。
        if (overrides.isEmpty() && progress.isEmpty()) return@withContext RemoteCall.Ok(Unit)

        val written = api.putUserState(binding, RemoteUserState(
            assignmentOverrides = overrides,
            playbackProgress = progress,
        ))
        if (!admit {}) return@withContext null
        if (written is RemoteCall.Failure) return@withContext written
        val merged = (written as RemoteCall.Ok).value
        if (!admit {}) return@withContext null
        completion?.mergeRemote(merged.assignmentOverrides.mapNotNull { item ->
            val key = AssignmentCompletionKey.fromRemoteKey(item.assignmentKey) ?: return@mapNotNull null
            AssignmentCompletionSyncEntry(key, item.state, item.updatedAt)
        })
        if (!admit { positions?.mergeRemote(merged.playbackProgress.map { it.toLocalEntry() }) }) return@withContext null
        RemoteCall.Ok(Unit)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        RemoteCall.Failure(RemoteFailureKind.CLIENT_ERROR, "user_state_local_storage", "本机用户态暂时无法同步")
    }
}

private fun RemotePlaybackProgress.toLocalEntry() =
    PlaybackProgressEntry(lessonKey, positionMs, durationMs, updatedAt)

private fun RemoteCall.Failure.isUserStateUnsupported(): Boolean =
    code == "user_state_unsupported" || code == "not_found" || code == "unsupported"
