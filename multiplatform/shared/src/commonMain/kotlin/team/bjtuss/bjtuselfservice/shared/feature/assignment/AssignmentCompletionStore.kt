package team.bjtuss.bjtuselfservice.shared.feature.assignment

import team.bjtuss.bjtuselfservice.shared.runtime.inAccount
import team.bjtuss.bjtuselfservice.shared.runtime.accountState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabActivity
import team.bjtuss.bjtuselfservice.shared.feature.citel.CitelTask

/**
 * 本地“忽略”标记的身份，不依赖标题、截止时间或服务器提交状态。
 * 类型与存储键沿用最初的“手动完成”命名，已保存的标记升级后直接按“已忽略”显示。
 */
@Serializable
data class AssignmentCompletionKey(
    val source: AssignmentSource,
    val courseId: Int,
    val assignmentId: Int,
    val programming: Boolean = false,
    val manualId: String? = null,
) {
    /**
     * 与 Site 轻量用户态约定的 key：来源 + 学校课程 ID + 作业 ID（CITEL 再区分编程题/书面作业）。
     * 课程 ID 与作业 ID 都是学校侧稳定值，跨设备/重装后仍能对上；本地 SQLite 主键不进入 key。
     */
    val remoteKey: String?
        get() = when (source) {
            AssignmentSource.COURSE_PLATFORM -> "course_platform:$courseId:$assignmentId"
            AssignmentSource.PHYVLAB -> "phyvlab:$courseId:$assignmentId"
            AssignmentSource.CITEL -> "citel:$courseId:$assignmentId:${if (programming) "p" else "w"}"
            AssignmentSource.MANUAL -> null
        }

    companion object {
        fun fromRemoteKey(value: String): AssignmentCompletionKey? {
            val parts = value.split(':')
            if (parts.size < 3) return null
            val source = when (parts[0]) {
                "course_platform" -> AssignmentSource.COURSE_PLATFORM
                "phyvlab" -> AssignmentSource.PHYVLAB
                "citel" -> AssignmentSource.CITEL
                else -> return null
            }
            val courseId = parts[1].toIntOrNull()?.takeIf { it >= 0 } ?: return null
            val assignmentId = parts[2].toIntOrNull()?.takeIf { it > 0 } ?: return null
            if (source == AssignmentSource.CITEL && parts.size != 4) return null
            if (source != AssignmentSource.CITEL && parts.size != 3) return null
            if (source == AssignmentSource.CITEL && parts[3] !in setOf("p", "w")) return null
            val programming = source == AssignmentSource.CITEL && parts[3] == "p"
            return AssignmentCompletionKey(source, courseId, assignmentId, programming)
        }
    }
}

/** 轻量用户态里的一条学校作业覆盖；毫秒时间戳用于逐 key LWW。 */
@Serializable
data class AssignmentCompletionSyncEntry(
    val key: AssignmentCompletionKey,
    val state: String,
    val updatedAt: Long,
)

// Keep the same order as the Site merge.
internal fun assignmentOverrideRank(state: String): Int = when (state) {
    "cleared" -> 2
    "ignored" -> 1
    "completed" -> 0
    else -> -1
}

fun Homework.completionKey() = AssignmentCompletionKey(AssignmentSource.COURSE_PLATFORM, courseId, upId)

fun PhyVlabActivity.completionKey() = AssignmentCompletionKey(AssignmentSource.PHYVLAB, courseId, id)

fun CitelTask.completionKey() = AssignmentCompletionKey(AssignmentSource.CITEL, courseId, id, programming)

fun ManualAssignment.completionKey() = AssignmentCompletionKey(AssignmentSource.MANUAL, 0, 0, manualId = id)

enum class AssignmentCompletionFailure { LOAD, SAVE }

/** 列表里刚忽略的一项，供撤销提示使用；[serial] 区分连续两次忽略同一项。 */
data class AssignmentIgnoreUndo(val key: AssignmentCompletionKey, val title: String, val serial: Long)

data class AssignmentCompletionState(
    val completedKeys: Set<AssignmentCompletionKey> = emptySet(),
    val loaded: Boolean = false,
    val failure: AssignmentCompletionFailure? = null,
    val savingKeys: Set<AssignmentCompletionKey> = emptySet(),
)

internal interface AssignmentCompletionPersistence {
    fun load(): Set<AssignmentCompletionKey>
    fun save(keys: Set<AssignmentCompletionKey>)
    fun loadSync(): List<AssignmentCompletionSyncEntry> = emptyList()
    fun saveSync(entries: List<AssignmentCompletionSyncEntry>) {}
}

/**
 * 一个账号共用的作业忽略状态；只持有本地存储，不修改学校数据或启动网络请求。
 * 写入成功后才发布新状态；读失败时禁止覆盖，调用 [reload] 成功后才能继续操作。
 */
class AssignmentCompletionStore internal constructor(
    private val persistence: AssignmentCompletionPersistence,
    private val saveScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val accountWork: team.bjtuss.bjtuselfservice.shared.runtime.AccountWork? = null,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    constructor(cache: CacheStore, accountScope: String, saveScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default), accountWork: team.bjtuss.bjtuselfservice.shared.runtime.AccountWork? = null) : this(CacheAssignmentCompletionPersistence(cache, accountScope), saveScope, accountWork)

    private val mutex = Mutex()
    /** 学校作业的逐 key 覆盖时间戳；包含 cleared 墓碑，随本地忽略状态一起持久化。 */
    private val syncEntries = mutableMapOf<AssignmentCompletionKey, AssignmentCompletionSyncEntry>()
    private val mutableState = accountWork.accountState(AssignmentCompletionState())
    val state: StateFlow<AssignmentCompletionState> = mutableState.asStateFlow()
    private val mutableUndo = accountWork.accountState<AssignmentIgnoreUndo?>(null)
    val undo: StateFlow<AssignmentIgnoreUndo?> = mutableUndo.asStateFlow()
    private var undoSerial = 0L

    init {
        loadState()
    }

    suspend fun reload(): Boolean = accountWork.inAccount { reloadInAccount() }

    private suspend fun reloadInAccount(): Boolean = mutex.withLock { loadState() }

    /**
     * 保存属于账号会话，即使列表项退出组合也继续执行。
     * 传入 [undoTitle] 且忽略成功时发布撤销提示；任何一次新的改动都会先收起旧提示。
     */
    fun requestSetCompleted(key: AssignmentCompletionKey, completed: Boolean, undoTitle: String? = null): Job? {
        while (true) {
            val current = mutableState.value
            if (!current.loaded || key in current.savingKeys) return null
            if (mutableState.compareAndSet(current, current.copy(savingKeys = current.savingKeys + key))) break
        }
        mutableUndo.value = null
        return saveScope.launch {
            try {
                if (setCompleted(key, completed) && completed && undoTitle != null) {
                    mutableUndo.value = AssignmentIgnoreUndo(key, undoTitle, ++undoSerial)
                }
            } finally { mutableState.update { it.copy(savingKeys = it.savingKeys - key) } }
        }
    }

    /** 撤销提示上的“撤销”：取消这次忽略，不再发布新的提示。 */
    fun undoIgnore(undo: AssignmentIgnoreUndo): Job? {
        if (mutableUndo.value?.serial != undo.serial) return null
        return requestSetCompleted(undo.key, false)
    }

    /** 提示到时或被新操作替换时收起；只收起仍是同一次的提示。 */
    fun dismissUndo(undo: AssignmentIgnoreUndo) {
        mutableUndo.compareAndSet(undo, null)
    }

    fun close() { saveScope.cancel() }

    /** 与标记写入互斥地执行现有清缓存操作，随后重新读取，避免旧勾选重新写回。 */
    fun clearWith(clear: () -> Unit): Boolean {
        if (mutableState.value.savingKeys.isNotEmpty()) return false
        if (!mutex.tryLock()) return false
        return try {
            if (mutableState.value.savingKeys.isNotEmpty()) return false
            clear()
            loadState()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadState()
            false
        } finally {
            mutex.unlock()
        }
    }

    suspend fun setCompleted(key: AssignmentCompletionKey, completed: Boolean): Boolean = accountWork.inAccount { setCompletedInAccount(key = key, completed = completed) }

    private suspend fun setCompletedInAccount(key: AssignmentCompletionKey, completed: Boolean): Boolean = mutex.withLock {
        val current = mutableState.value
        if (!current.loaded) return@withLock false
        val next = if (completed) current.completedKeys + key else current.completedKeys - key
        if (next == current.completedKeys) return@withLock true
        val nextSync = syncEntries.toMutableMap()
        key.remoteKey?.let {
            nextSync[key] = AssignmentCompletionSyncEntry(
                key = key,
                state = if (completed) "ignored" else "cleared",
                updatedAt = maxOf(nowMillis(), (nextSync[key]?.updatedAt ?: 0) + 1),
            )
        }
        try {
            persistence.save(next)
            persistence.saveSync(nextSync.values.toList())
            syncEntries.clear()
            syncEntries.putAll(nextSync)
            mutableState.update { it.copy(completedKeys = next, loaded = true, failure = null) }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mutableState.update { it.copy(failure = AssignmentCompletionFailure.SAVE) }
            false
        }
    }

    /** 待上传的学校作业覆盖：包含 cleared 墓碑，手动作业不进入该资源。 */
    internal fun syncEntries(): List<AssignmentCompletionSyncEntry> = syncEntries.values
        .filter { it.key.remoteKey != null }
        .sortedBy { it.key.remoteKey }

    internal suspend fun syncEntriesSnapshot(): List<AssignmentCompletionSyncEntry> = accountWork.inAccount {
        mutex.withLock { syncEntries() }
    }

    /** 拉取 Site 上的覆盖并按 key LWW 合并；返回是否改动了本机状态。 */
    suspend fun mergeRemote(entries: List<AssignmentCompletionSyncEntry>): Boolean = accountWork.inAccount {
        mergeRemote(entries) { commit -> commit(); true }
    }

    internal suspend fun mergeRemote(
        entries: List<AssignmentCompletionSyncEntry>,
        admit: suspend (() -> Unit) -> Boolean,
    ): Boolean = mutex.withLock {
        var changed = false
        admit { changed = mergeRemoteLocked(entries) }
        changed
    }

    private fun mergeRemoteLocked(entries: List<AssignmentCompletionSyncEntry>): Boolean {
        val current = mutableState.value
        if (!current.loaded) return false
        var nextKeys = current.completedKeys
        val nextSync = syncEntries.toMutableMap()
        var changed = false
        for (entry in entries) {
            val rank = assignmentOverrideRank(entry.state)
            if (entry.key.remoteKey == null || rank < 0 || entry.updatedAt < 1) continue
            val local = nextSync[entry.key]
            if (local != null && (entry.updatedAt < local.updatedAt ||
                    entry.updatedAt == local.updatedAt && rank <= assignmentOverrideRank(local.state))) continue
            nextSync[entry.key] = entry
            nextKeys = if (entry.state == "cleared") nextKeys - entry.key else nextKeys + entry.key
            changed = true
        }
        if (!changed) return false
        return try {
            persistence.save(nextKeys)
            persistence.saveSync(nextSync.values.toList())
            syncEntries.clear()
            syncEntries.putAll(nextSync)
            mutableState.update { it.copy(completedKeys = nextKeys, loaded = true, failure = null) }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mutableState.update { it.copy(failure = AssignmentCompletionFailure.SAVE) }
            false
        }
    }

    private fun loadState(): Boolean = try {
        val loaded = persistence.load().toSet()
        val nextSync = persistence.loadSync()
            .filter { it.key.remoteKey != null }
            .associateByTo(mutableMapOf()) { it.key }
        // 旧版本只存了忽略集合，没有时间戳：迁移时间设为 1，已有的远端更新优先。
        for (key in loaded) {
            if (nextSync[key] == null && key.remoteKey != null) {
                nextSync[key] = AssignmentCompletionSyncEntry(key, "ignored", 1L)
            }
        }
        syncEntries.clear()
        syncEntries.putAll(nextSync)
        runCatching { persistence.saveSync(nextSync.values.toList()) }
        mutableState.update { it.copy(completedKeys = loaded, loaded = true, failure = null) }
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        mutableState.update { it.copy(loaded = false, failure = AssignmentCompletionFailure.LOAD) }
        false
    }
}

private class CacheAssignmentCompletionPersistence(
    private val cache: CacheStore,
    accountScope: String,
) : AssignmentCompletionPersistence {
    private val account = accountScope.trim().also { require(it.isNotEmpty()) }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override fun load(): Set<AssignmentCompletionKey> {
        val saved = cache.metadata(account, KEY) ?: return emptySet()
        return json.decodeFromString<Set<AssignmentCompletionKey>>(saved)
    }

    override fun save(keys: Set<AssignmentCompletionKey>) {
        cache.putMetadata(account, KEY, json.encodeToString(keys))
    }

    override fun loadSync(): List<AssignmentCompletionSyncEntry> {
        val saved = cache.metadata(account, SYNC_KEY) ?: return emptyList()
        return json.decodeFromString(ListSerializer(AssignmentCompletionSyncEntry.serializer()), saved)
    }

    override fun saveSync(entries: List<AssignmentCompletionSyncEntry>) {
        cache.putMetadata(account, SYNC_KEY, json.encodeToString(ListSerializer(AssignmentCompletionSyncEntry.serializer()), entries))
    }

    companion object {
        private const val KEY = "assignment.manualCompletion.v1"
        private const val SYNC_KEY = "assignment.completionSync.v1"
    }
}
