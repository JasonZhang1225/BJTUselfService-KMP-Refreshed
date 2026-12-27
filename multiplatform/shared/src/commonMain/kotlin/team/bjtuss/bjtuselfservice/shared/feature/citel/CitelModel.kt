package team.bjtuss.bjtuselfservice.shared.feature.citel

import team.bjtuss.bjtuselfservice.shared.runtime.AccountMutationLock
import team.bjtuss.bjtuselfservice.shared.runtime.AccountWork
import team.bjtuss.bjtuselfservice.shared.runtime.inAccount
import team.bjtuss.bjtuselfservice.shared.runtime.accountState
import team.bjtuss.bjtuselfservice.shared.network.isServerCertificateError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentFilters
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentFilterStore
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.security.CredentialVault
import team.bjtuss.bjtuselfservice.shared.data.moodle.*
import team.bjtuss.bjtuselfservice.shared.files.FileContent
import team.bjtuss.bjtuselfservice.shared.domain.change.DataChangeRecorder
import team.bjtuss.bjtuselfservice.shared.domain.change.recordSafely

data class CitelState(
    val enabled: Boolean = false,
    val username: String = "",
    val remember: Boolean = false,
    val tasks: List<CitelTask> = emptyList(),
    val refreshing: Boolean = false,
    val fromCache: Boolean = false,
    val message: String? = null,
    val failed: Boolean = false,
    val lastSync: Long? = null,
    val selectedTask: CitelTask? = null,
    val submission: MoodleAssignmentStatus? = null,
    val submissionBusy: Boolean = false,
    val submissionMessage: String? = null,
    val programmingOptions: CitelProgrammingOptions? = null,
    val programmingResult: CitelProgrammingResult? = null,
    val programmingPollingPaused: Boolean = false,
    val submissionRevision: Long = 0,
    val filters: AssignmentFilters = AssignmentFilters(),
    val configured: Boolean = false,
    val problems: Map<Int, CitelCachedProblem> = emptyMap(),
    val problemBusy: Boolean = false,
    val problemMessage: String? = null,
)

class CitelModel(
    private val scope: String,
    private val cache: CacheStore,
    private val vault: CredentialVault?,
    private val remote: CitelDataSource,
    private val changeRecorder: DataChangeRecorder<CitelTask>? = null,
    private val accountWork: AccountWork? = null,
    private val refreshScope: CoroutineScope? = null,
) {
    private val filterStore = AssignmentFilterStore(cache, scope, "citel")
    private val mutableState = accountWork.accountState(CitelState(username = scope, filters = filterStore.load()))
    val state = mutableState.asStateFlow()
    private val mutex = Mutex()
    private val batchCacheMutex = Mutex()
    private val refreshLock = AccountMutationLock()
    private var inFlightRefresh: Deferred<Unit>? = null
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    @Volatile
    private var initialized = false
    private var resetChangeBaseline = false
    private var credentials: Credentials? = null
    private var appSyncStarted = false
    private var lastAppEntryGeneration = -1L
    private var appSyncRunning = false

    suspend fun refreshForAppEntry(generation: Long) = accountWork.inAccount { refreshForAppEntryInAccount(generation = generation) }

    private suspend fun refreshForAppEntryInAccount(generation: Long) {
        if (appSyncRunning || (appSyncStarted && generation <= lastAppEntryGeneration)) return
        initialize()
        if (!state.value.enabled || appSyncRunning || (appSyncStarted && generation <= lastAppEntryGeneration)) return
        appSyncRunning = true
        try {
            refresh()
            appSyncStarted = true
            lastAppEntryGeneration = generation
        } finally { appSyncRunning = false }
    }

    internal suspend fun restorePassword(expected: Credentials?, next: Credentials) {
        initialize()
        mutex.withLock {
            val storage = checkNotNull(vault)
            check(storage.load() == expected)
            check(credentials == null || credentials == expected)
            storeAccount(next, state.value.enabled, remember = true, imported = true)
        }
    }

    suspend fun initialize() = accountWork.inAccount { initializeInAccount() }

    private suspend fun initializeInAccount() {
        // 已恢复缓存的调用方可以直接加入正在同步的列表。
        if (initialized) return
        mutex.withLock {
            if (initialized) return@withLock
            val rememberMarker = cache.metadata(scope, "citel.remember")
            credentials = try { if (rememberMarker != "false") vault?.load() else null }
                catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            val remember = rememberMarker == "true" || (rememberMarker == null && credentials?.isValid == true)
            val username = credentials?.username ?: cache.metadata(scope, "citel.username")?.takeIf { it.isNotBlank() } ?: scope
            if (credentials?.isValid == true && cache.metadata(scope, "citel.remember") == null) {
                cache.putMetadata(scope, "citel.remember", "true")
                cache.putMetadata(scope, "citel.username", username)
            }
            val tasks = runCatching { json.decodeFromString<List<CitelTask>>(cache.metadata(scope, "citel.tasks").orEmpty()) }.getOrDefault(emptyList())
            val lastSync = cache.metadata(scope, "citel.lastSync")?.toLongOrNull()
            resetChangeBaseline = lastSync == null && tasks.isEmpty()
            mutableState.value = CitelState(cache.metadata(scope, "citel.enabled") == "true" && credentials?.isValid == true, username, remember,
                tasks, fromCache = lastSync != null || tasks.isNotEmpty(), lastSync = lastSync, filters = state.value.filters,
                configured = credentials?.isValid == true,
                problems = tasks.mapNotNull { task -> cache.citelProblem(scope, username, task.id)?.let { task.id to it } }.toMap())
            initialized = true
        }
    }

    fun updateFilters(filters: AssignmentFilters) {
        filterStore.save(filters)
        mutableState.value = state.value.copy(filters = filters)
    }

    /** 密码留空表示继续使用同一 CITEL 账号的凭据；新账号必须输入密码。 */
    suspend fun setEnabled(enabled: Boolean) = accountWork.inAccount { setEnabledInAccount(enabled = enabled) }

    private suspend fun setEnabledInAccount(enabled: Boolean) {
        initialize()
        mutex.withLock {
            if (enabled && !state.value.configured) return@withLock
            if (state.value.enabled == enabled) return@withLock
            cache.putMetadata(scope, "citel.enabled", enabled.toString())
            mutableState.value = state.value.copy(enabled = enabled, failed = false, message = null)
        }
    }

    /** 密码留空沿用同账号凭据，账号设置不再改变应用设置中的功能总开关。 */
    suspend fun saveAccount(username: String, password: String, remember: Boolean) = accountWork.inAccount { saveAccountInAccount(username = username, password = password, remember = remember) }

    private suspend fun saveAccountInAccount(username: String, password: String, remember: Boolean) {
        initialize()
        configure(username, password, remember, state.value.enabled)
    }

    /** Account setup validates/syncs even when the feature switch is off, without enabling it. */
    suspend fun saveAccountAndSync(username: String, password: String): Boolean = accountWork.inAccount { saveAccountAndSyncInAccount(username = username, password = password) }

    private suspend fun saveAccountAndSyncInAccount(username: String, password: String): Boolean {
        saveAccount(username, password, remember = true)
        if (state.value.failed || !state.value.configured) return false
        if (!state.value.enabled) mutex.withLock { fetchAssignments() }
        return !state.value.failed && state.value.configured
    }

    suspend fun clearConfiguration(): Boolean = accountWork.inAccount { clearConfigurationInAccount() }

    private suspend fun clearConfigurationInAccount(): Boolean {
        initialize()
        return mutex.withLock {
            try { vault?.clear() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                mutableState.value = mutableState.value.copy(failed = true, message = "密码清除失败，请重试。")
                return@withLock false
            }
            credentials = null
            cache.putMetadata(scope, "citel.enabled", "false")
            cache.putMetadata(scope, "citel.remember", "false")
            mutableState.value = mutableState.value.copy(
                enabled = false,
                remember = false,
                configured = false,
                failed = false,
                message = "已清除密码并关闭 CITEL，账号已保留。",
            )
            true
        }
    }

    suspend fun configure(username: String, password: String, remember: Boolean, enabled: Boolean) = accountWork.inAccount { configureInAccount(username = username, password = password, remember = remember, enabled = enabled) }

    private suspend fun configureInAccount(username: String, password: String, remember: Boolean, enabled: Boolean) {
        initialize()
        val saved = mutex.withLock {
            try {
                val account = username.trim()
                val next = if (password.isNotEmpty()) Credentials(account, password)
                    else credentials?.takeIf { it.username == account }
                if (next == null || !next.isValid) throw CitelFailure("请填写 CITEL 账号和密码。")
                storeAccount(next, enabled, remember)
                true
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                mutableState.value = mutableState.value.copy(message = (e as? CitelFailure)?.userMessage ?: "CITEL 配置保存失败，请重试。", failed = true)
                false
            }
        }
        if (saved && enabled) refresh()
    }

    suspend fun refresh() = accountWork.inAccount { refreshInAccount() }

    private suspend fun refreshInAccount() {
        initializeInAccount()
        while (true) {
            val restarted = coroutineScope {
                val completion = refreshLock.withLock {
                    inFlightRefresh?.takeUnless { it.isCompleted }
                        ?: (refreshScope ?: this).async(start = CoroutineStart.LAZY) {
                            mutex.withLock {
                                try {
                                    if (state.value.enabled) fetchAssignments()
                                } finally {
                                    // 在配置修改获得锁前结束本轮，后续刷新才能使用更新后的凭据。
                                    refreshLock.withLock { inFlightRefresh = null }
                                }
                            }
                        }.also { inFlightRefresh = it }
                }
                try {
                    completion.await()
                    false
                } catch (error: CancellationException) {
                    if (refreshScope != null || !currentCoroutineContext().isActive) throw error
                    refreshLock.withLock {
                        if (inFlightRefresh === completion) inFlightRefresh = null
                    }
                    true
                }
            }
            if (!restarted) return
        }
    }

    private suspend fun storeAccount(next: Credentials, enabled: Boolean, remember: Boolean, imported: Boolean = false) {
        val account = next.username
        if (remember) (vault ?: throw CitelFailure("当前平台安全存储不可用，请取消记住密码。" )).save(next)
        else vault?.clear()
        val changed = account != mutableState.value.username
        if (changed) {
            resetChangeBaseline = true
            cache.putMetadata(scope, "citel.tasks", "[]")
            cache.putMetadata(scope, "citel.lastSync", "")
        }
        cache.putMetadata(scope, "citel.username", if (imported) "" else account)
        cache.putMetadata(scope, "citel.remember", remember.toString())
        cache.putMetadata(scope, "citel.enabled", enabled.toString())
        credentials = next
        mutableState.value = mutableState.value.copy(username = account, remember = remember, enabled = enabled,
            tasks = if (changed) emptyList() else mutableState.value.tasks,
            fromCache = if (changed) false else mutableState.value.fromCache,
            lastSync = if (changed) null else mutableState.value.lastSync, failed = false, message = null,
            configured = next.isValid, problems = if (changed) emptyMap() else mutableState.value.problems)
    }

    /** 引导只接收新账号。先验证再保存，失败后重启仍能重新填写。 */
    internal suspend fun configureFromGuide(candidate: Credentials): Boolean = accountWork.inAccount {
        initialize()
        mutex.withLock {
            if (!candidate.isValid || state.value.configured) return@withLock false
            fetchAssignments(candidate)
            if (state.value.failed || !state.value.configured) return@withLock false
            // 启用开关会触发 refreshForAppEntry(0)，本次验证已取回同一批作业。
            appSyncStarted = true
            lastAppEntryGeneration = maxOf(0L, lastAppEntryGeneration)
            true
        }
    }

    private suspend fun fetchAssignments(candidate: Credentials? = null) {
        team.bjtuss.bjtuselfservice.shared.logging.AppLog.d("CitelSync", "refresh started")
        mutableState.value = mutableState.value.copy(refreshing = true, message = null, failed = false)
        try {
            val login = candidate ?: credentials ?: throw CitelFailure("请在应用设置的 CITEL 账号设置中输入密码；未记住密码时，重启后需要重新输入。")
            val tasks = withTimeout(90_000) { remote.fetch(login) }
            if (candidate != null) storeAccount(candidate, enabled = false, remember = true)
            val time = Clock.System.now().epochSeconds
            cache.putMetadata(scope, "citel.tasks", json.encodeToString(tasks))
            cache.putMetadata(scope, "citel.lastSync", time.toString())
            // 内容没变就沿用旧列表实例：首页/聚合作业以它作 remember 键，等值的新实例会让每次重组都逐项比较。
            val current = mutableState.value
            val problems = if (tasks == current.tasks) current.problems else tasks.mapNotNull { task ->
                val cached = current.problems[task.id] ?: cache.citelProblem(scope, current.username, task.id)
                cached?.let { task.id to it }
            }.toMap()
            mutableState.value = current.copy(tasks = if (tasks == current.tasks) current.tasks else tasks,
                problems = problems, fromCache = false, lastSync = time, message = "已同步 ${tasks.size} 项作业。")
            changeRecorder.recordSafely(if (resetChangeBaseline) tasks else current.tasks, tasks)
            resetChangeBaseline = false
        } catch (e: TimeoutCancellationException) {
            fail("CITEL 连接超时，保留上次同步结果。")
        } catch (e: CancellationException) {
            fail("CITEL 同步已中断，正显示上次同步结果。")
            throw e
        } catch (e: Exception) {
            fail(when {
                generateSequence<Throwable>(e) { it.cause }.take(16).any { it.isServerCertificateError() } ->
                    "CITEL 证书校验失败，保留上次同步结果。"
                e is CitelFailure -> e.userMessage
                else -> "CITEL 暂时无法连接，保留上次同步结果。"
            })
        } finally {
            mutableState.value = mutableState.value.copy(refreshing = false)
            team.bjtuss.bjtuselfservice.shared.logging.AppLog.d("CitelSync", "refresh finished failed=${state.value.failed} cached=${state.value.fromCache} tasks=${state.value.tasks.size}")
        }
    }

    private fun fail(message: String) {
        mutableState.value = mutableState.value.copy(fromCache = mutableState.value.lastSync != null || mutableState.value.tasks.isNotEmpty(), failed = true, message = message)
    }
    fun dismissTask() { if (!state.value.submissionBusy) mutableState.value = state.value.copy(selectedTask = null, submission = null, programmingResult = null, programmingOptions = null, submissionMessage = null) }
    fun showTask(task: CitelTask) { mutableState.value = state.value.copy(problemMessage = null, selectedTask = task, submission = null, programmingResult = null, programmingPollingPaused = false, programmingOptions = null, submissionMessage = null) }
    suspend fun selectTask(task: CitelTask) = accountWork.inAccount { selectTaskInAccount(task = task) }

    private suspend fun selectTaskInAccount(task: CitelTask) {
        initialize()
        mutex.withLock {
            mutableState.value = state.value.copy(selectedTask = task, submission = null, programmingResult = null, programmingPollingPaused = false, programmingOptions = null, submissionMessage = null, submissionBusy = true)
            try {
                if (!task.programming) mutableState.value = state.value.copy(submission = remote.submission(loginCredentials(), task))
                else {
                    var result = remote.programmingStatus(loginCredentials(), task)
                    val options = if (!result.accepted && !result.testing) remote.programmingOptions(loginCredentials(), task) else null
                    if (state.value.selectedTask?.id != task.id) return@withLock
                    if (options?.alreadyAccepted == true) result = result.copy(status = "AC: Accepted", accepted = true)
                    applyProgrammingResult(task, result)
                    mutableState.value = state.value.copy(programmingOptions = options?.takeUnless { it.alreadyAccepted })
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { mutableState.value = state.value.copy(submissionMessage = message(e))
            } finally { mutableState.value = state.value.copy(submissionBusy = false) }
        }
    }
    private suspend fun applyProgrammingResult(task: CitelTask, result: CitelProgrammingResult) {
        val before = state.value.tasks
        val updated = task.copy(status = if (result.testing && result.status.isBlank()) "WJ: Waiting" else result.status,
            submitted = result.accepted, programmingSubmitCount = result.submitCount)
        val tasks = state.value.tasks.map { if (it.id == task.id) updated else it }
        cache.putMetadata(scope, "citel.tasks", json.encodeToString(tasks))
        val selected = state.value.selectedTask?.id == task.id
        mutableState.value = state.value.copy(selectedTask = if (selected) updated else state.value.selectedTask, tasks = tasks,
            programmingResult = if (selected) result else state.value.programmingResult)
        changeRecorder.recordSafely(before, tasks)
    }

    /** Polls only the selected task; never sends a submission POST. False pauses automatic refresh after errors. */
    suspend fun refreshProgrammingResult(taskId: Int): Boolean = accountWork.inAccount { refreshProgrammingResultInAccount(taskId = taskId) }

    private suspend fun refreshProgrammingResultInAccount(taskId: Int): Boolean {
        if (state.value.submissionBusy) return true
        return mutex.withLock {
            val task = state.value.selectedTask?.takeIf { it.id == taskId && it.programming } ?: return@withLock false
            try {
                val result = remote.programmingStatus(loginCredentials(), task)
                if (state.value.selectedTask?.id != taskId) return@withLock false
                applyProgrammingResult(task, result)
                if (!result.accepted && !result.testing && state.value.programmingOptions == null) {
                    val options = remote.programmingOptions(loginCredentials(), task)
                    if (state.value.selectedTask?.id != taskId) return@withLock false
                    if (options.alreadyAccepted) applyProgrammingResult(task, result.copy(status = "AC: Accepted", accepted = true))
                    else mutableState.value = state.value.copy(programmingOptions = options)
                }
                mutableState.value = state.value.copy(submissionMessage = null, programmingPollingPaused = false)
                true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (state.value.selectedTask?.id == taskId) mutableState.value = state.value.copy(programmingPollingPaused = true,
                    submissionMessage = "评测状态刷新失败，自动刷新已暂停，请手动刷新重试。")
                false
            }
        }
    }
    suspend fun saveFiles(added: List<FileContent>, removed: Set<String>) = accountWork.inAccount { saveFilesInAccount(added = added, removed = removed) }

    private suspend fun saveFilesInAccount(added: List<FileContent>, removed: Set<String>) {
        if (state.value.submissionBusy) return
        mutex.withLock {
            val task = state.value.selectedTask ?: return@withLock
            mutableState.value = state.value.copy(submissionBusy = true, submissionMessage = null)
            try {
                val result = remote.saveFiles(loginCredentials(), task, added, removed)
                val updated = task.copy(submitted = result.submitted, status = result.status)
                val before = state.value.tasks
                val tasks = state.value.tasks.map { if (it.id == task.id) updated else it }
                cache.putMetadata(scope, "citel.tasks", json.encodeToString(tasks))
                mutableState.value = state.value.copy(tasks = tasks, selectedTask = updated, submission = result,
                    submissionRevision = state.value.submissionRevision + 1,
                    submissionMessage = "文件已保存，无需额外提交；平台允许编辑期间可以继续修改。")
                changeRecorder.recordSafely(before, tasks)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { mutableState.value = state.value.copy(submissionMessage = message(e))
            } finally { mutableState.value = state.value.copy(submissionBusy = false) }
        }
    }
    /** Deliberately separate from selectTask and ordinary synchronization. */
    /** 远程读取不改变详情页选择；只有显式授权才获取全文，与 UI 共用登录和互斥。 */
    suspend fun remoteProblem(moduleId: Int, fetch: Boolean): CitelCachedProblem? = accountWork.inAccount { remoteProblemInAccount(moduleId = moduleId, fetch = fetch) }

    private suspend fun remoteProblemInAccount(moduleId: Int, fetch: Boolean): CitelCachedProblem? {
        initialize()
        return mutex.withLock {
            val task = state.value.tasks.firstOrNull { it.id == moduleId && it.programming } ?: return@withLock null
            if (!fetch) return@withLock cache.citelProblem(scope, state.value.username, moduleId)
            downloadProblem(task, loginCredentials())
        }
    }

    internal suspend fun cacheMissingProblems(
        courseId: Int?,
        submission: CitelProblemSubmission,
    ): CitelBatchCacheResult = accountWork.inAccount {
        cacheMissingProblemsInAccount(courseId = courseId, submission = submission)
    }

    private suspend fun cacheMissingProblemsInAccount(
        courseId: Int?,
        submission: CitelProblemSubmission,
    ): CitelBatchCacheResult {
        initialize()
        if (!batchCacheMutex.tryLock()) return CitelBatchCacheResult(message = "正在拉取题面，请稍候。")
        try {
            val (login, tasks) = mutex.withLock {
                val account = credentials?.takeIf { state.value.enabled }
                    ?: return CitelBatchCacheResult(message = "请先启用 CITEL 并设置账号。")
                account to state.value.missingProblems(courseId, submission)
            }
            var result = CitelBatchCacheResult()
            for (task in tasks) {
                mutex.withLock {
                    val current = state.value
                    if (!current.enabled || credentials !== login) {
                        return result.copy(message = "CITEL 账号或启用状态已变更，拉取已停止。")
                    }
                    val latestTask = current.tasks.firstOrNull { it.id == task.id && it.programming }
                        ?: return@withLock
                    if (latestTask.id in current.problems || !submission.matches(latestTask) ||
                        (courseId != null && latestTask.courseId != courseId)
                    ) return@withLock
                    try {
                        downloadProblem(latestTask, login)
                        result = result.copy(saved = result.saved + 1)
                    } catch (e: TimeoutCancellationException) {
                        result = result.recordFailure("题面获取超时，请重试。")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val failure = e as? CitelFailure
                        val message = failure?.userMessage ?: "题面获取失败，请重试。"
                        result = result.recordFailure(message)
                        if (failure?.sessionExpired == true) return result.copy(message = message)
                    }
                }
            }
            return result
        } finally {
            batchCacheMutex.unlock()
        }
    }

    internal suspend fun updateCachedProblem(expected: CitelCachedProblem): String? =
        accountWork.inAccount { updateCachedProblemInAccount(expected) }

    private suspend fun updateCachedProblemInAccount(expected: CitelCachedProblem): String? {
        initialize()
        return mutex.withLock {
            if (!isCurrentCacheEntry(expected)) return@withLock "题面缓存已变更，请重试。"
            val task = state.value.tasks.firstOrNull { it.id == expected.moduleId && it.programming }
                ?: return@withLock "作业列表已变更，请刷新后重试。"
            try {
                downloadProblem(task, loginCredentials())
                null
            } catch (e: TimeoutCancellationException) {
                "更新超时，已保留原缓存。"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                (e as? CitelFailure)?.userMessage ?: "更新失败，已保留原缓存。"
            }
        }
    }

    internal suspend fun deleteCachedProblem(expected: CitelCachedProblem): String? =
        accountWork.inAccount { deleteCachedProblemInAccount(expected) }

    private suspend fun deleteCachedProblemInAccount(expected: CitelCachedProblem): String? {
        initialize()
        return mutex.withLock {
            if (!isCurrentCacheEntry(expected)) return@withLock "题面缓存已变更，请重试。"
            try {
                cache.deleteCitelProblem(scope, expected.moduleId)
                mutableState.value = state.value.copy(problems = state.value.problems - expected.moduleId)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "删除本地缓存失败，请重试。"
            }
        }
    }

    // 操作绑定到界面显示的缓存版本，避免账号切换或其他更新后继续执行旧的确认。
    private fun isCurrentCacheEntry(expected: CitelCachedProblem): Boolean {
        val current = state.value
        return current.enabled && current.username == expected.username && current.problems[expected.moduleId] === expected
    }

    private suspend fun downloadProblem(task: CitelTask, login: Credentials): CitelCachedProblem {
        val problem = withTimeout(180_000) { remote.problem(login, task, withResults = true) }
        val cached = CitelCachedProblem(login.username, task.id, Clock.System.now().epochSeconds, problem)
        cache.saveCitelProblem(scope, cached)
        mutableState.value = state.value.copy(problems = state.value.problems + (task.id to cached))
        return cached
    }

    suspend fun fetchProblem() = accountWork.inAccount { fetchProblemInAccount() }

    private suspend fun fetchProblemInAccount() {
        if (state.value.problemBusy) return
        initialize()
        mutex.withLock {
            val task = state.value.selectedTask?.takeIf { it.programming } ?: return@withLock
            mutableState.value = state.value.copy(problemBusy = true, problemMessage = null)
            try {
                downloadProblem(task, loginCredentials())
                mutableState.value = state.value.copy(problemMessage = "题目全文与用例已缓存，可离线复制或导出。")
            } catch (e: TimeoutCancellationException) {
                mutableState.value = state.value.copy(problemMessage = "获取全文超时，保留已缓存的题面。")
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                mutableState.value = state.value.copy(problemMessage = (e as? CitelFailure)?.userMessage ?: "获取全文失败，保留已缓存的题面。")
            } finally { mutableState.value = state.value.copy(problemBusy = false) }
        }
    }

    private fun loginCredentials(): Credentials = credentials ?: throw CitelFailure("请先设置 CITEL 账号和密码。")
    suspend fun submitProgramming(files: List<FileContent>, language: String) = accountWork.inAccount { submitProgrammingInAccount(files = files, language = language) }

    private suspend fun submitProgrammingInAccount(files: List<FileContent>, language: String) {
        if (state.value.submissionBusy) return
        mutex.withLock {
            val task = state.value.selectedTask ?: return@withLock
            if (!task.programming || state.value.programmingResult?.accepted == true || isCitelAccepted(task.status)) {
                mutableState.value = state.value.copy(submissionMessage = "已通过（AC），无需再次提交。")
                return@withLock
            }
            if (state.value.programmingResult?.testing == true) return@withLock
            if (files.size != 1) { mutableState.value = state.value.copy(submissionMessage = "每次请选择一个代码文件。"); return@withLock }
            mutableState.value = state.value.copy(submissionBusy = true, submissionMessage = null)
            try {
                val result = remote.submitProgramming(loginCredentials(), task, files.single(), language)
                applyProgrammingResult(task, result)
                mutableState.value = state.value.copy(
                    submissionRevision = state.value.submissionRevision + 1,
                    submissionMessage = "代码提交记录已增加，评测结果：${result.status.ifBlank { "等待评测" }}")
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { mutableState.value = state.value.copy(submissionMessage = message(e))
            } finally { mutableState.value = state.value.copy(submissionBusy = false) }
        }
    }
    private fun message(error: Exception): String = when (error) {
        is CitelFailure -> error.userMessage
        is MoodleAssignmentFailure -> error.detail
        else -> "操作结果未确认，请刷新核对后重试。"
    }
}
