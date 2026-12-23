package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.network.parseOffMain
import kotlin.time.Clock

internal const val PUBLIC_DATA_REFRESH_INTERVAL_SECONDS = 15 * 60L
internal const val PUBLIC_DATA_FAILURE_BACKOFF_SECONDS = 5 * 60L

/** 公开数据 source 的界面/状态模型：只含公开内容与刷新元数据，不含任何账号信息。 */
internal data class PublicDataState(
    val payload: PublicDataPayload? = null,
    val lastSuccessAtEpochSeconds: Long? = null,
    val failureReason: String? = null,
    val isRefreshing: Boolean = false,
    /** 用户临时关闭过活动主题的活动 ID；只影响主题覆盖，不隐藏公告，也不改外观偏好。 */
    val dismissedActivityThemeIds: Set<String> = emptySet(),
    /** 用户在首页或详情中已确认/关闭过的公告唯一键；离线冷启动或刷新失败时始终保留。 */
    val readAnnouncementIds: Set<String> = emptySet(),
) {
    val hasContent: Boolean get() = payload != null

    /** 无内容时按非官方处理，保证界面不会在未知来源时显示「官方」。 */
    val origin: PublicDataOrigin get() = payload?.originType ?: PublicDataOrigin.COMMUNITY

    val announcements: List<PublicDataAnnouncement> get() = payload?.announcements.orEmpty()
    val holidays: List<PublicDataHoliday> get() = payload?.holidays.orEmpty()
    val activities: List<PublicDataActivity> get() = payload?.activities.orEmpty()
}

internal sealed interface PublicDataRefreshResult {
    data class Updated(val revision: String) : PublicDataRefreshResult
    data object UpToDate : PublicDataRefreshResult
    data class Failure(val reason: String) : PublicDataRefreshResult
}

/**
 * 只读公开数据源：刷新、严格校验、缓存与上次有效内容保留。
 *
 * - 不依赖 MIS/学校会话，离线或待登录状态仍可刷新；
 * - 成功时写入规范化内容与最近成功时间；失败时保留上次有效内容与成功时间，只更新失败原因；
 * - JSON 解析放到后台调度器；缓存写入使用设备级设置键，不包含账号或凭据。
 */
internal class PublicDataSourceRepository(
    private val cache: CacheStore,
    private val fetcher: PublicDataSourceFetcher,
    private val nowEpochSeconds: () -> Long = { Clock.System.now().epochSeconds },
    private val refreshIntervalSeconds: Long = PUBLIC_DATA_REFRESH_INTERVAL_SECONDS,
    private val failureBackoffSeconds: Long = PUBLIC_DATA_FAILURE_BACKOFF_SECONDS,
) {
    private val mutex = Mutex()
    private var etag: String? = cache.setting(KEY_ETAG)?.takeIf(String::isNotBlank)
    private var lastFailureAtEpochSeconds: Long = cache.setting(KEY_LAST_FAILURE_AT)?.toLongOrNull() ?: 0L
    private val refreshJobState = MutableStateFlow<Job?>(null)

    private val mutableState = MutableStateFlow(loadCachedState())
    val state: StateFlow<PublicDataState> = mutableState.asStateFlow()

    /** 关闭当前活动主题：只恢复原外观，活动公告仍保留；不写入 AppPreferences。 */
    fun dismissActivityTheme(activityId: String) {
        val id = activityId.trim().takeIf(String::isNotBlank) ?: return
        val updated = (mutableState.value.dismissedActivityThemeIds + id)
            .toList()
            .takeLast(MAX_DISMISSED_ACTIVITY_THEMES)
            .toSet()
        persistDismissedActivityThemes(updated)
        updateState { it.copy(dismissedActivityThemeIds = updated) }
    }

    /** 恢复被关闭的活动主题（同一活动 ID）。 */
    fun restoreActivityTheme(activityId: String) {
        val id = activityId.trim().takeIf(String::isNotBlank) ?: return
        val current = mutableState.value.dismissedActivityThemeIds
        if (id !in current) return
        val updated = current - id
        persistDismissedActivityThemes(updated)
        updateState { it.copy(dismissedActivityThemeIds = updated) }
    }

    /** 将单条公告标记为已读并持久化，首页公告条不再弹出；设置页仍可随时查看。 */
    fun markAnnouncementRead(key: String) {
        markAnnouncementsRead(listOf(key))
    }

    /** 批量标记公告已读并持久化（按写入顺序保留最近记录，避免无限增长）。 */
    fun markAnnouncementsRead(keys: Collection<String>) {
        val cleaned = keys.map(String::trim).filter(String::isNotBlank)
        if (cleaned.isEmpty()) return
        updateState { current ->
            val ordered = LinkedHashSet(current.readAnnouncementIds)
            var changed = false
            for (key in cleaned) {
                if (ordered.add(key)) changed = true
            }
            if (!changed) {
                current
            } else {
                val trimmed = if (ordered.size > MAX_READ_ANNOUNCEMENT_IDS) {
                    ordered.toList().takeLast(MAX_READ_ANNOUNCEMENT_IDS)
                } else {
                    ordered.toList()
                }
                current.copy(readAnnouncementIds = LinkedHashSet(trimmed))
            }
        }
        // 从更新后的 state 读最新集合再落盘：并发标记时不会拿 CAS 重试过程中算出的旧快照覆盖缓存。
        persistCurrentReadAnnouncementIds()
    }

    /** 把当前 state 的已读集合写入缓存；写完发现集合又变了就重写，保证缓存不落后于内存。 */
    private fun persistCurrentReadAnnouncementIds() {
        while (true) {
            val ids = mutableState.value.readAnnouncementIds.toList()
            persistReadAnnouncementIds(ids)
            if (ids == mutableState.value.readAnnouncementIds.toList()) return
        }
    }

    /** 已读集合只对当前 payload 里仍存在的公告有意义；其余 id（旧公告/脏数据）一律清掉。 */
    private fun pruneReadAnnouncementIds(
        ids: Set<String>,
        payload: PublicDataPayload?,
    ): LinkedHashSet<String> {
        if (ids.isEmpty()) return LinkedHashSet()
        val known = payload?.announcements.orEmpty().mapTo(mutableSetOf()) { it.stableReadKey() }
        return ids.filterTo(LinkedHashSet()) { it in known }
    }

    private fun persistReadAnnouncementIds(ids: List<String>) {
        runCatching {
            if (ids.isEmpty()) {
                cache.deleteSetting(KEY_READ_ANNOUNCEMENT_IDS)
            } else {
                cache.putSetting(KEY_READ_ANNOUNCEMENT_IDS, ids.joinToString("\n"))
            }
        }
    }

    private fun persistDismissedActivityThemes(ids: Set<String>) {
        runCatching {
            if (ids.isEmpty()) {
                cache.deleteSetting(KEY_DISMISSED_ACTIVITY_THEMES)
            } else {
                cache.putSetting(KEY_DISMISSED_ACTIVITY_THEMES, ids.sorted().joinToString("\n"))
            }
        }
    }

    internal suspend fun awaitCurrentRefresh() {
        refreshJobState.value?.join()
    }

    /** 手动/自动刷新；并发调用串行执行。失败不会清空上次有效内容。 */
    suspend fun refresh(): PublicDataRefreshResult = mutex.withLock { refreshLocked() }

    /**
     * 启动/回到前台/空闲点击时的静默刷新：按 15 分钟间隔与失败 5 分钟退避判断。
     * 返回当前在途任务或新任务；不阻塞调用方。
     */
    fun refreshIfDue(scope: CoroutineScope): Job? {
        val active = refreshJobState.value
        if (active != null && !active.isCompleted) return active
        if (!refreshDue()) return null
        val candidate = scope.launch(start = CoroutineStart.LAZY) {
            try {
                refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 单次失败已记录在状态里，静默刷新不向上抛。
            }
        }
        while (true) {
            val current = refreshJobState.value
            if (current != null && !current.isCompleted) {
                candidate.cancel()
                return current
            }
            if (refreshJobState.compareAndSet(current, candidate)) {
                candidate.invokeOnCompletion { refreshJobState.compareAndSet(candidate, null) }
                candidate.start()
                return candidate
            }
        }
    }

    private fun refreshDue(): Boolean {
        val now = nowEpochSeconds()
        if (lastFailureAtEpochSeconds > 0L && now - lastFailureAtEpochSeconds < failureBackoffSeconds) return false
        val current = mutableState.value
        if (current.payload == null) return true
        val lastSuccess = current.lastSuccessAtEpochSeconds ?: return true
        return now - lastSuccess >= refreshIntervalSeconds
    }

    private suspend fun refreshLocked(): PublicDataRefreshResult {
        updateState { it.copy(isRefreshing = true) }
        return try {
            fetchAndApply()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            recordFailure("刷新失败（${error::class.simpleName ?: "未知异常"}）")
        } finally {
            updateState { it.copy(isRefreshing = false) }
        }
    }

    private suspend fun fetchAndApply(): PublicDataRefreshResult {
        var fetched = fetcher.fetch(etag)
        if (fetched is PublicDataSourceFetchResult.NotModified && mutableState.value.payload == null) {
            // 本地没有有效正文却收到 304（如旧 ETag 残留）：清掉 ETag 后无条件补拉一次。
            etag = null
            runCatching { cache.deleteSetting(KEY_ETAG) }
            fetched = fetcher.fetch(null)
        }
        return when (fetched) {
            is PublicDataSourceFetchResult.Failure -> recordFailure(fetched.reason)
            is PublicDataSourceFetchResult.NotModified -> applyNotModified(fetched.etag)
            is PublicDataSourceFetchResult.Updated -> applyUpdated(fetched)
        }
    }

    private suspend fun applyUpdated(fetched: PublicDataSourceFetchResult.Updated): PublicDataRefreshResult {
        val parsed = parseOffMain { parsePublicDataSourceJson(fetched.body) }
        val payload = when (parsed) {
            is PublicDataParseResult.Invalid -> return recordFailure(parsed.reason)
            is PublicDataParseResult.Valid -> parsed.payload
        }
        val previous = mutableState.value.payload
        if (previous != null && payload.updatedAt < previous.updatedAt) {
            return recordFailure("数据源内容早于本机缓存，已保留上次有效内容")
        }
        val now = nowEpochSeconds()
        val revision = payload.effectiveRevision()
        val changed = previous == null ||
            previous.updatedAt != payload.updatedAt ||
            previous.effectiveRevision() != revision
        val newEtag = fetched.etag?.takeIf(String::isNotBlank)
        runCatching {
            cache.putSetting(KEY_PAYLOAD, encodePublicDataPayload(payload))
            cache.putSetting(KEY_LAST_SUCCESS_AT, now.toString())
            cache.deleteSetting(KEY_FAILURE_REASON)
            cache.deleteSetting(KEY_LAST_FAILURE_AT)
            if (newEtag != null) {
                etag = newEtag
                cache.putSetting(KEY_ETAG, newEtag)
            } else {
                etag = null
                cache.deleteSetting(KEY_ETAG)
            }
        }
        lastFailureAtEpochSeconds = 0L
        updateState { current ->
            current.copy(
                payload = payload,
                lastSuccessAtEpochSeconds = now,
                failureReason = null,
                readAnnouncementIds = pruneReadAnnouncementIds(current.readAnnouncementIds, payload),
            )
        }
        persistCurrentReadAnnouncementIds()
        return if (changed) PublicDataRefreshResult.Updated(revision) else PublicDataRefreshResult.UpToDate
    }

    private fun applyNotModified(newEtag: String?): PublicDataRefreshResult {
        if (mutableState.value.payload == null) return recordFailure("服务端返回未修改但本地没有缓存")
        val now = nowEpochSeconds()
        val effectiveEtag = newEtag?.takeIf(String::isNotBlank) ?: etag
        runCatching {
            cache.putSetting(KEY_LAST_SUCCESS_AT, now.toString())
            cache.deleteSetting(KEY_FAILURE_REASON)
            cache.deleteSetting(KEY_LAST_FAILURE_AT)
            if (effectiveEtag != null) {
                etag = effectiveEtag
                cache.putSetting(KEY_ETAG, effectiveEtag)
            }
        }
        lastFailureAtEpochSeconds = 0L
        updateState { current ->
            current.copy(
                lastSuccessAtEpochSeconds = now,
                failureReason = null,
                readAnnouncementIds = pruneReadAnnouncementIds(current.readAnnouncementIds, current.payload),
            )
        }
        persistCurrentReadAnnouncementIds()
        return PublicDataRefreshResult.UpToDate
    }

    private fun recordFailure(reason: String): PublicDataRefreshResult.Failure {
        val now = nowEpochSeconds()
        lastFailureAtEpochSeconds = now
        runCatching {
            cache.putSetting(KEY_FAILURE_REASON, reason)
            cache.putSetting(KEY_LAST_FAILURE_AT, now.toString())
        }
        updateState { it.copy(failureReason = reason) }
        return PublicDataRefreshResult.Failure(reason)
    }

    private fun loadCachedState(): PublicDataState {
        val payload = decodeCachedPublicDataPayload(cache.setting(KEY_PAYLOAD))
        val lastSuccess = cache.setting(KEY_LAST_SUCCESS_AT)?.toLongOrNull()?.takeIf { it > 0L }
        val failureReason = cache.setting(KEY_FAILURE_REASON)?.takeIf(String::isNotBlank)
        val dismissed = cache.setting(KEY_DISMISSED_ACTIVITY_THEMES)
            ?.split('\n')
            ?.map(String::trim)
            ?.filter(String::isNotBlank)
            ?.take(MAX_DISMISSED_ACTIVITY_THEMES)
            ?.toSet()
            .orEmpty()
        val storedReadAnnouncements = cache.setting(KEY_READ_ANNOUNCEMENT_IDS)
            ?.split('\n')
            ?.map(String::trim)
            ?.filter(String::isNotBlank)
            ?.toSet()
            ?: emptySet()
        val readAnnouncements = pruneReadAnnouncementIds(storedReadAnnouncements, payload)
            .toList()
            .takeLast(MAX_READ_ANNOUNCEMENT_IDS)
            .toCollection(LinkedHashSet())
        if (readAnnouncements.size != storedReadAnnouncements.size) {
            persistReadAnnouncementIds(readAnnouncements.toList())
        }
        return PublicDataState(
            payload = payload,
            lastSuccessAtEpochSeconds = if (payload != null) lastSuccess else null,
            failureReason = failureReason,
            dismissedActivityThemeIds = dismissed,
            readAnnouncementIds = readAnnouncements,
        )
    }

    private fun updateState(transform: (PublicDataState) -> PublicDataState) {
        mutableState.update(transform)
    }

    private companion object {
        const val KEY_PAYLOAD = "public_data.v1.payload"
        const val KEY_ETAG = "public_data.v1.etag"
        const val KEY_LAST_SUCCESS_AT = "public_data.v1.last_success_at"
        const val KEY_FAILURE_REASON = "public_data.v1.last_failure_reason"
        const val KEY_LAST_FAILURE_AT = "public_data.v1.last_failure_at"
        const val KEY_DISMISSED_ACTIVITY_THEMES = "public_data.v1.dismissed_activity_themes"
        const val KEY_READ_ANNOUNCEMENT_IDS = "public_data.v1.read_announcement_ids"
        const val MAX_DISMISSED_ACTIVITY_THEMES = 32
        const val MAX_READ_ANNOUNCEMENT_IDS = 120
    }
}
