package team.bjtuss.bjtuselfservice.shared.cache

import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetVariant
import team.bjtuss.bjtuselfservice.shared.update.UpdateSource
import app.cash.sqldelight.Query
import app.cash.sqldelight.db.SqlDriver
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import app.cash.sqldelight.db.QueryResult
import team.bjtuss.bjtuselfservice.shared.auth.StudentProfile
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.cache.db.Manual_assignment
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.exam.ExamSchedule
import team.bjtuss.bjtuselfservice.shared.domain.grade.Grade
import team.bjtuss.bjtuselfservice.shared.domain.grade.GradeSelectionRecord
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework
import team.bjtuss.bjtuselfservice.shared.domain.homework.HomeworkFilterPreferences
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignmentChange
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignmentUpload
import kotlinx.serialization.json.Json
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignmentState
import team.bjtuss.bjtuselfservice.shared.domain.homework.mergeManualAssignments
import team.bjtuss.bjtuselfservice.shared.domain.homework.newManualAssignmentId
import team.bjtuss.bjtuselfservice.shared.domain.homework.decodeHomeworkFilterCourses
import team.bjtuss.bjtuselfservice.shared.domain.homework.decodeHomeworkSortOrder
import team.bjtuss.bjtuselfservice.shared.domain.homework.encodeHomeworkFilterCourses
import team.bjtuss.bjtuselfservice.shared.domain.homework.legacyUntilDateToEpoch

data class AppPreferences(
    val autoSyncGrades: Boolean = true,
    val autoSyncHomework: Boolean = true,
    val autoSyncSchedule: Boolean = true,
    val autoSyncExams: Boolean = true,
    val autoSyncPhyVlab: Boolean = true,
    val currentWeek: Int = 0,
    val checkUpdate: Boolean = true,
    val updateSource: UpdateSource = UpdateSource.AUTO,
    val updatePostponedUntilMillis: Long = 0L,
    val dynamicColor: Boolean = true,
    /** 外观：选中的莫奈色卡 id；null = 平台默认配色（Android 上配合 [dynamicColor] 为壁纸取色）。 */
    val paletteId: String? = null,
    val paletteVariant: MonetVariant = MonetVariant.STANDARD,
    /** 外观：深色下把页面底色压成纯黑（OLED）；浅色下不生效。 */
    val pureBlack: Boolean = false,
    val liquidGlassEnabled: Boolean = true,
    /** 桌面端原生窗口材质：macOS 侧边栏背景模糊 / Windows 11 云母；默认开启。 */
    val windowMaterialEnabled: Boolean = true,
    val theme: String = "System",
    val showPhyVlabInBottomNav: Boolean = true,
    val bottomNavigationItems: List<String>? = null,
    /** 是否将「设置」固定常驻在导航栏右侧/末尾；新装与升级默认开启，可手动关闭。 */
    val pinSettingsInNavigation: Boolean = true,
    val redesignGuideAcknowledged: Boolean = false,
    val citelGuideAcknowledged: Boolean = false,
    val assignmentAggregateGuideAcknowledged: Boolean = false,
    /** 1.8.4 新功能必看弹窗（演示实验、桌面小组件、错峰上课）。 */
    val release184GuideAcknowledged: Boolean = false,
    /** 1.8.5 紧急修复说明弹窗（MIS 新认证、课程平台不可用、物理在线独立账号）。 */
    val emergencyFix185NoticeAcknowledged: Boolean = false,
    /** 物理在线改用独立账号后，升级时已自动关闭该功能、尚未向用户说明。 */
    val phyVlabAccountNoticePending: Boolean = false,
    /** 1.8.6 合并版本说明（取代上面 1.8.3/1.8.4/1.8.5/物理在线四个启动弹窗）。 */
    val release186GuideAcknowledged: Boolean = false,
    /** null migrates the previous account-scoped physicslab.enabled setting on session creation. */
    val physicsLabEnabled: Boolean? = null,
    val citelEnabled: Boolean? = null,
    val aggregateAssignments: Boolean = true,
    /** 第二节在逸夫教学楼/思源西楼按 10:30–12:20 显示（错峰上课）。 */
    val staggeredSecondSlot: Boolean = true,
    val colorByCourse: Boolean = false,
    val showScheduleSaturday: Boolean = true,
    val showScheduleSunday: Boolean = true,
    /** 首页小花是否随机展示趣味台词；关闭后只显示课表/截止事实。 */
    val flowerQuotesEnabled: Boolean = true,
    /** 小花自定义 AI（BYOK）：是否启用。API Key 不在这里，只存系统安全存储。 */
    val flowerAiEnabled: Boolean = false,
    /** DeepSeek / GEMINI / OPENROUTER / CUSTOM。 */
    val flowerAiProvider: String = "DEEPSEEK",
    val flowerAiBaseUrl: String = "https://api.deepseek.com/v1",
    val flowerAiModel: String = "deepseek-chat",
    /** 用户补充的风格偏好，拼在内置预设提示词之后。 */
    val flowerAiUserPrompt: String = "",
    /** 是否允许本机 AI Agent 命令行读取成绩（默认否，其余数据由“AI 助手”安装后即可读）。 */
    val agentGradesAllowed: Boolean = false,
    /** “Agent 和 ChatGPT 插件”（手机端为“ChatGPT 插件”）功能开关；默认开，方便用户发现（不配对不会上传任何数据）。 */
    val agentPluginEnabled: Boolean? = null,
    /** 「应用」页用户拖动后的入口显示顺序 ID；null 表示默认顺序。 */
    val applicationOrder: List<String>? = null,
    /** 「应用」页已隐藏的入口 ID 集合；只保存入口 ID，不保存任何账号数据。 */
    val hiddenApplications: Set<String> = emptySet(),
) {
    val isAgentPluginEnabled: Boolean get() = agentPluginEnabled ?: true
    val isPhysicsLabEnabled: Boolean get() = physicsLabEnabled == true
    /** 1.8.3 的三个必看弹窗已合并为一个；三项都确认过的用户不再看到合并弹窗。 */
    val release183GuidePending: Boolean
        get() = !redesignGuideAcknowledged || !citelGuideAcknowledged || !assignmentAggregateGuideAcknowledged
    val isCitelEnabled: Boolean get() = citelEnabled == true

    /** 物理在线只有一个总开关：关闭时不自动同步，也不显示入口。 */
    val isPhyVlabEnabled: Boolean
        get() = autoSyncPhyVlab && showPhyVlabInBottomNav
}

enum class CacheOpenState {
    UNAVAILABLE,
    OPENED,
    RECOVERED_AFTER_RESET,
    MIGRATED_TO_ENCRYPTED,
}

data class CacheStoreHandle(
    val store: CacheStore,
    val state: CacheOpenState,
    val openFailure: CacheDatabaseOpenException? = null,
)

class CacheDatabaseOpenException(cause: Throwable) :
    IllegalStateException("无法打开本地缓存数据库。", cause)

data class CacheStorageAccount(
    val accountScope: String,
    val bytes: Long,
    val clearableBytes: Long,
    val assignmentDetailBytes: Long,
)

data class CacheStorageSnapshot(
    val accounts: Map<String, CacheStorageAccount>,
    val remoteAgentBytes: Long,
    val remoteAgentEntries: Int,
)

/**
 * 普通业务缓存。不得向这里写入密码、Cookie、CSRF、CAPTCHA 或可复用会话。
 */
class CacheStore(
    private val driver: SqlDriver,
    private val protector: CacheValueProtector = PlaintextCacheValueProtector,
    private val writeGuard: CacheWriteGuard? = null,
    private val ownsDriver: Boolean = true,
) {
    fun guardedBy(guard: CacheWriteGuard): CacheStore = CacheStore(driver, protector, guard, ownsDriver = false)

    internal fun <T> mutate(block: () -> T): T = if (writeGuard == null) block() else writeGuard.mutate(block)

    private val database = CacheDatabaseSql(driver)
    private val queries = database.cacheQueries

    fun rowCount(): Long = queries.countAllRows().executeAsOne()

    fun grades(accountScope: String): List<Grade> = queries.selectGradesByAccount(
        account_scope = protectedAccountScope(accountScope),
    ) { id, courseName, teacher, score, credits, year, semester, detail ->
        Grade(
            id = id.toIntChecked(),
            courseName = protector.unprotect(courseName),
            courseTeacher = protector.unprotect(teacher),
            courseScore = protector.unprotect(score),
            courseCredits = protector.unprotect(credits),
            courseYear = protector.unprotect(year),
            semester = protector.unprotect(semester),
            detail = protector.unprotect(detail),
        )
    }.executeAsList()

    fun replaceGrades(accountScope: String, grades: List<Grade>) = mutate { replaceGradesInAccount(accountScope = accountScope, grades = grades) }

    private fun replaceGradesInAccount(accountScope: String, grades: List<Grade>) {
        val scope = protectedAccountScope(accountScope)
        queries.transaction {
            replaceGradesInTransaction(scope, grades)
        }
    }

    /**
     * 成绩与自选记录属于同一个可见快照，必须在同一事务内替换。
     * 课程性质映射来自培养方案页：方案抓取成功时随快照整体替换，
     * 抓取失败（null）时保留上一次成功的旧映射不动。
     */
    fun replaceGradeSnapshot(
        accountScope: String,
        grades: List<Grade>,
        selections: List<GradeSelectionRecord>,
        courseTypes: Map<String, String>? = null,
    ) = mutate { replaceGradeSnapshotInAccount(accountScope = accountScope, grades = grades, selections = selections, courseTypes = courseTypes) }

    private fun replaceGradeSnapshotInAccount(
        accountScope: String,
        grades: List<Grade>,
        selections: List<GradeSelectionRecord>,
        courseTypes: Map<String, String>? = null,
    ) {
        val scope = protectedAccountScope(accountScope)
        queries.transaction {
            replaceGradesInTransaction(scope, grades)
            replaceGradeSelectionsInTransaction(scope, selections)
            if (courseTypes != null) {
                replaceProgramCourseTypesInTransaction(scope, courseTypes)
            }
        }
    }

    /** 课程号 → 课程性质中文原文（必修/限选/任选），枚举转换在 data 层完成。 */
    fun programCourseTypes(accountScope: String): Map<String, String> =
        queries.selectProgramCourseTypesByAccount(protectedAccountScope(accountScope))
            .executeAsList()
            .associate { protector.unprotect(it.course_id) to protector.unprotect(it.course_type) }

    fun replaceProgramCourseTypes(accountScope: String, courseTypes: Map<String, String>) = mutate { replaceProgramCourseTypesInAccount(accountScope = accountScope, courseTypes = courseTypes) }

    private fun replaceProgramCourseTypesInAccount(accountScope: String, courseTypes: Map<String, String>) {
        val scope = protectedAccountScope(accountScope)
        queries.transaction {
            replaceProgramCourseTypesInTransaction(scope, courseTypes)
        }
    }

    fun courses(accountScope: String): List<Course> = queries.selectCoursesByAccount(
        account_scope = protectedAccountScope(accountScope),
    ) { id, courseId, courseName, teacher, locationIndex, time, place, currentSemester ->
        Course(
            id = id.toIntChecked(),
            courseId = protector.unprotect(courseId),
            courseName = protector.unprotect(courseName),
            courseTeacher = protector.unprotect(teacher),
            courseLocationIndex = protector.unprotectNumber(locationIndex).toIntChecked(),
            courseTime = protector.unprotect(time),
            coursePlace = protector.unprotect(place),
            isCurrentSemester = protector.unprotectNumber(currentSemester) != 0L,
        )
    }.executeAsList()

    fun replaceCourses(accountScope: String, courses: List<Course>) = mutate { replaceCoursesInAccount(accountScope = accountScope, courses = courses) }

    private fun replaceCoursesInAccount(accountScope: String, courses: List<Course>) {
        val scope = protectedAccountScope(accountScope)
        queries.transaction {
            replaceCoursesInTransaction(scope, courses)
        }
    }

    fun courseCurrentWeek(accountScope: String): Int =
        metadata(accountScope, COURSE_CURRENT_WEEK_KEY)
            ?.toIntOrNull()
            ?.takeIf { it in 0..COURSE_MAX_WEEK }
            ?: 0

    /** 课程行与它们对应的当前周提示属于同一个账号快照。 */
    fun replaceCourseSnapshot(accountScope: String, courses: List<Course>, currentWeek: Int) = mutate { replaceCourseSnapshotInAccount(accountScope = accountScope, courses = courses, currentWeek = currentWeek) }

    private fun replaceCourseSnapshotInAccount(accountScope: String, courses: List<Course>, currentWeek: Int) {
        val scope = protectedAccountScope(accountScope)
        val safeWeek = currentWeek.takeIf { it in 1..COURSE_MAX_WEEK } ?: 0
        queries.transaction {
            replaceCoursesInTransaction(scope, courses)
            queries.putMetadata(
                scope,
                protectedKey(COURSE_CURRENT_WEEK_KEY),
                protector.protect(safeWeek.toString()),
            )
        }
    }

    fun exams(accountScope: String): List<ExamSchedule> = queries.selectExamsByAccount(
        account_scope = protectedAccountScope(accountScope),
    ) { id, examType, courseName, timeAndPlace, status, detail ->
        ExamSchedule(
            id = id.toIntChecked(),
            examType = protector.unprotect(examType),
            courseName = protector.unprotect(courseName),
            examTimeAndPlace = protector.unprotect(timeAndPlace),
            examStatus = protector.unprotect(status),
            detail = protector.unprotect(detail),
        )
    }.executeAsList()

    fun replaceExams(accountScope: String, exams: List<ExamSchedule>) = mutate { replaceExamsInAccount(accountScope = accountScope, exams = exams) }

    private fun replaceExamsInAccount(accountScope: String, exams: List<ExamSchedule>) {
        val scope = protectedAccountScope(accountScope)
        queries.transaction {
            queries.deleteExamsByAccount(scope)
            exams.forEach { exam ->
                queries.insertExam(
                    scope,
                    protector.protect(exam.examType),
                    protector.protect(exam.courseName),
                    protector.protect(exam.examTimeAndPlace),
                    protector.protect(exam.examStatus),
                    protector.protect(exam.detail),
                )
            }
        }
    }

    fun homework(accountScope: String): List<Homework> = queries.selectHomeworkByAccount(
        account_scope = protectedAccountScope(accountScope),
    ) { id, upId, idSnId, score, userId, courseId, courseName, title, content,
        createDate, endTime, openDate, status, submitCount, allCount, subStatus,
        scoreId, homeworkType ->
        Homework(
            id = id.toIntChecked(),
            upId = protector.unprotectNumber(upId).toIntChecked(),
            idSnId = idSnId?.let(protector::unprotectNumber)?.toIntChecked(),
            score = protector.unprotect(score),
            userId = protector.unprotectNumber(userId).toIntChecked(),
            courseId = protector.unprotectNumber(courseId).toIntChecked(),
            courseName = protector.unprotect(courseName),
            title = protector.unprotect(title),
            content = protector.unprotect(content),
            createDate = protector.unprotect(createDate),
            endTime = protector.unprotect(endTime),
            openDate = protector.unprotect(openDate),
            status = protector.unprotectNumber(status).toIntChecked(),
            submitCount = protector.unprotectNumber(submitCount).toIntChecked(),
            allCount = protector.unprotectNumber(allCount).toIntChecked(),
            subStatus = protector.unprotect(subStatus),
            scoreId = protector.unprotectNumber(scoreId).toIntChecked(),
            homeworkType = protector.unprotectNumber(homeworkType).toIntChecked(),
        )
    }.executeAsList()

    fun replaceHomework(accountScope: String, homework: List<Homework>) = mutate { replaceHomeworkInAccount(accountScope = accountScope, homework = homework) }

    private fun replaceHomeworkInAccount(accountScope: String, homework: List<Homework>) {
        val scope = protectedAccountScope(accountScope)
        queries.transaction {
            queries.deleteHomeworkByAccount(scope)
            homework.forEach { item ->
                queries.insertHomework(
                    scope,
                    protector.protectNumber(item.upId.toLong()),
                    item.idSnId?.toLong()?.let(protector::protectNumber),
                    protector.protect(item.score),
                    protector.protectNumber(item.userId.toLong()),
                    protector.protectNumber(item.courseId.toLong()),
                    protector.protect(item.courseName),
                    protector.protect(item.title),
                    protector.protect(item.content),
                    protector.protect(item.createDate),
                    protector.protect(item.endTime),
                    protector.protect(item.openDate),
                    protector.protectNumber(item.status.toLong()),
                    protector.protectNumber(item.submitCount.toLong()),
                    protector.protectNumber(item.allCount.toLong()),
                    protector.protect(item.subStatus),
                    protector.protectNumber(item.scoreId.toLong()),
                    protector.protectNumber(item.homeworkType.toLong()),
                )
            }
        }
    }

    /** Default reads omit tombstones. Synchronization can inspect the per-row base revision. */
    fun manualAssignments(accountScope: String): List<ManualAssignment> =
        queries.selectManualAssignments(protectedAccountScope(accountScope), 0L).executeAsList().map { it.manualState().visibleItem }

    /** Subscribe before the initial read so local edits and committed merges cannot be missed. */
    internal fun manualAssignmentInvalidations(accountScope: String): Flow<Unit> = callbackFlow {
        val query = queries.selectManualAssignments(protectedAccountScope(accountScope), 0L)
        val listener = Query.Listener { trySend(Unit) }
        query.addListener(listener)
        trySend(Unit)
        awaitClose { query.removeListener(listener) }
    }.conflate()

    fun manualAssignmentStates(accountScope: String): List<ManualAssignmentState> =
        manualAssignmentStatesInScope(protectedAccountScope(accountScope))

    private fun manualAssignmentStatesInScope(scope: String): List<ManualAssignmentState> =
        queries.selectManualAssignments(scope, 1L).executeAsList().map { it.manualState() }

    /** null expectedRevision means insert only. null result means the row changed or was deleted. */
    fun saveManualAssignment(accountScope: String, item: ManualAssignment, expectedRevision: String?): ManualAssignmentChange? = mutate {
        require(!item.deleted && item.revision != expectedRevision)
        val scope = protectedAccountScope(accountScope)
        queries.transactionWithResult {
            val current = findManualAssignment(scope, item.id)
            if (current?.item?.revision != expectedRevision || current?.item?.deleted == true) return@transactionWithResult null
            require(current == null || item.createdAt == current.item.createdAt)
            val displayTitle = current?.displayTitle?.takeIf { it == item.title }
            val canonicalItem = if (displayTitle != null) item.copy(title = current.item.title) else item
            writeManualAssignment(scope, ManualAssignmentState(canonicalItem, current?.baseRevision, displayTitle))
            ManualAssignmentChange(current?.visibleItem, item)
        }
    }

    fun deleteManualAssignment(accountScope: String, id: String, expectedRevision: String, now: Long): ManualAssignmentChange? = mutate {
        val scope = protectedAccountScope(accountScope)
        queries.transactionWithResult {
            val current = findManualAssignment(scope, id) ?: return@transactionWithResult null
            val item = current.item
            if (item.deleted || item.revision != expectedRevision) return@transactionWithResult null
            val deleted = item.copy(deleted = true, revision = newManualAssignmentId(), updatedAt = maxOf(now, item.updatedAt))
            writeManualAssignment(scope, current.copy(item = deleted, displayTitle = null))
            ManualAssignmentChange(current.visibleItem, null)
        }
    }

    fun mergeRemoteManualAssignments(accountScope: String, incoming: List<ManualAssignment>, site: String? = null): List<ManualAssignmentChange> = mutate {
        val scope = protectedAccountScope(accountScope)
        queries.transactionWithResult {
            if (site != null) {
                val previous = metadata(accountScope, "manual_sync_site_v1")
                if (previous != null && previous != site) {
                    // Cloud revisions are comparable only inside the Site that assigned them.
                    manualAssignmentStatesInScope(scope).filter { it.baseRevision != null }.forEach {
                        writeManualAssignment(scope, it.copy(baseRevision = null))
                    }
                    deleteMetadata(accountScope, "manual_sync_upload_v1")
                }
                if (previous != site) putMetadataInAccount(accountScope, "manual_sync_site_v1", site)
                val sent = metadata(accountScope, "manual_sync_upload_v1")?.let {
                    Json.decodeFromString<ManualAssignmentUpload>(it)
                }
                if (sent != null) {
                    incoming.firstOrNull(sent::matches)?.let {
                        ackManualAssignment(scope, sent, it)
                        deleteMetadata(accountScope, "manual_sync_upload_v1")
                    }
                }
            }
            val merged = mergeManualAssignments(manualAssignmentStatesInScope(scope), incoming)
            merged.writes.forEach { writeManualAssignment(scope, it) }
            merged.changes
        }
    }

    internal fun stageManualAssignmentUpload(accountScope: String, sent: ManualAssignmentUpload): Boolean = mutate {
        queries.transactionWithResult {
            val current = findManualAssignment(protectedAccountScope(accountScope), sent.item.id)
            if (current?.item != sent.item || current.baseRevision != sent.baseRevision) return@transactionWithResult false
            putMetadataInAccount(accountScope, "manual_sync_upload_v1", Json.encodeToString(sent))
            true
        }
    }

    internal fun ackManualAssignmentUpload(accountScope: String, sent: ManualAssignmentUpload, received: ManualAssignment) = mutate {
        queries.transaction {
            val staged = metadata(accountScope, "manual_sync_upload_v1")?.let { Json.decodeFromString<ManualAssignmentUpload>(it) }
            if (staged != sent) return@transaction
            ackManualAssignment(protectedAccountScope(accountScope), sent, received)
            deleteMetadata(accountScope, "manual_sync_upload_v1")
        }
    }

    private fun ackManualAssignment(scope: String, sent: ManualAssignmentUpload, received: ManualAssignment) {
        require(sent.matches(received))
        val current = findManualAssignment(scope, sent.item.id) ?: return
        if (current.baseRevision != sent.baseRevision) return
        // A local edit during the request is still dirty, but now builds on the acknowledged revision.
        val item = if (current.item == sent.item) received else current.item
        writeManualAssignment(scope, current.copy(item = item, baseRevision = received.revision))
    }

    private fun findManualAssignment(scope: String, id: String): ManualAssignmentState? =
        queries.selectManualAssignment(scope, protector.protectStable(id)).executeAsOneOrNull()?.manualState()

    private fun Manual_assignment.manualState() = ManualAssignmentState(
        item = ManualAssignment(
            protector.unprotect(id), protector.unprotectNumber(course_id).toIntChecked(), protector.unprotect(course_name),
            protector.unprotect(title), protector.unprotect(project), protector.unprotectNumber(due_epoch),
            protector.unprotectNumber(created_at), protector.unprotectNumber(updated_at), protector.unprotect(revision), deleted == 1L,
            completed = completed == 1L,
        ),
        baseRevision = base_revision?.let(protector::unprotect),
        displayTitle = display_title?.let(protector::unprotect),
    )

    private fun writeManualAssignment(scope: String, state: ManualAssignmentState) = with(state.item) {
        queries.upsertManualAssignment(
            scope, protector.protectStable(id), protector.protectNumber(courseId.toLong()), protector.protect(courseName),
            protector.protect(title), protector.protect(project), protector.protectNumber(dueEpoch), protector.protectNumber(createdAt),
            protector.protectNumber(updatedAt), protector.protect(revision), if (deleted) 1L else 0L,
            state.baseRevision?.let(protector::protect), state.displayTitle?.let(protector::protect), if (completed) 1L else 0L,
        )
    }

    fun gradeSelections(accountScope: String): List<GradeSelectionRecord> =
        queries.selectGradeSelectionsByAccount(
            account_scope = protectedAccountScope(accountScope),
        ) { courseName, teacher, year, semester, score, credits, occurrence ->
            GradeSelectionRecord(
                courseName = protector.unprotect(courseName),
                courseTeacher = protector.unprotect(teacher),
                courseYear = protector.unprotect(year),
                semester = protector.unprotect(semester),
                lastKnownScore = protector.unprotect(score),
                lastKnownCredits = protector.unprotect(credits),
                occurrence = protector.unprotectNumber(occurrence).toIntChecked(),
            )
        }.executeAsList().sortedWith(
            compareBy<GradeSelectionRecord>(
                GradeSelectionRecord::courseYear,
                GradeSelectionRecord::semester,
                GradeSelectionRecord::courseName,
                GradeSelectionRecord::courseTeacher,
                GradeSelectionRecord::occurrence,
            ),
        )

    fun replaceGradeSelections(accountScope: String, records: List<GradeSelectionRecord>) = mutate { replaceGradeSelectionsInAccount(accountScope = accountScope, records = records) }

    private fun replaceGradeSelectionsInAccount(accountScope: String, records: List<GradeSelectionRecord>) {
        val scope = protectedAccountScope(accountScope)
        queries.transaction {
            replaceGradeSelectionsInTransaction(scope, records)
        }
    }

    /**
     * 作业筛选面板的上次状态（按账号存）：课程多选、截止日期档位（隐藏过期/指定日期）、隐藏已提交、排序。
     * 退出登录清账号数据时一起清除；课程名对不上当前数据时读取方自行裁剪。
     */
    fun homeworkFilter(accountScope: String): HomeworkFilterPreferences {
        val scope = requireAccountScope(accountScope)
        return HomeworkFilterPreferences(
            selectedCourses = decodeHomeworkFilterCourses(metadata(scope, HOMEWORK_FILTER_COURSES_KEY)),
            hideExpired = metadata(scope, HOMEWORK_FILTER_HIDE_EXPIRED_KEY) == "true",
            hideSubmitted = metadata(scope, HOMEWORK_FILTER_HIDE_SUBMITTED_KEY) == "true",
            sortOrder = decodeHomeworkSortOrder(metadata(scope, HOMEWORK_FILTER_SORT_KEY)),
            // 新版存截止点；只有旧版按北京时间日期存的值时，换算成那天北京时间 24:00。
            untilEpoch = metadata(scope, HOMEWORK_FILTER_UNTIL_EPOCH_KEY)?.toLongOrNull()
                ?: legacyUntilDateToEpoch(metadata(scope, HOMEWORK_FILTER_UNTIL_DATE_KEY)),
        )
    }

    fun saveHomeworkFilter(accountScope: String, preferences: HomeworkFilterPreferences) = mutate { saveHomeworkFilterInAccount(accountScope = accountScope, preferences = preferences) }

    private fun saveHomeworkFilterInAccount(accountScope: String, preferences: HomeworkFilterPreferences) {
        val scope = requireAccountScope(accountScope)
        queries.transaction {
            putMetadata(scope, HOMEWORK_FILTER_COURSES_KEY, encodeHomeworkFilterCourses(preferences.selectedCourses))
            putMetadata(scope, HOMEWORK_FILTER_HIDE_EXPIRED_KEY, preferences.hideExpired.toString())
            putMetadata(scope, HOMEWORK_FILTER_HIDE_SUBMITTED_KEY, preferences.hideSubmitted.toString())
            putMetadata(scope, HOMEWORK_FILTER_SORT_KEY, preferences.sortOrder.name)
            putMetadata(scope, HOMEWORK_FILTER_UNTIL_EPOCH_KEY, preferences.untilEpoch?.toString().orEmpty())
            putMetadata(scope, HOMEWORK_FILTER_UNTIL_DATE_KEY, "")
        }
    }

    fun metadataAccountScopes(key: String): List<String> =
        queries.selectMetadataAccountScopesForKey(protectedKey(key)).executeAsList().map(protector::unprotect)

    fun metadata(accountScope: String, key: String): String? =
        queries.selectMetadata(protectedAccountScope(accountScope), protectedKey(key))
            .executeAsOneOrNull()
            ?.let(protector::unprotect)

    internal fun deleteMetadata(accountScope: String, key: String) = mutate {
        queries.deleteMetadata(protectedAccountScope(accountScope), protectedKey(key))
    }

    fun putMetadata(accountScope: String, key: String, value: String) = mutate { putMetadataInAccount(accountScope = accountScope, key = key, value = value) }

    private fun putMetadataInAccount(accountScope: String, key: String, value: String) {
        queries.putMetadata(
            protectedAccountScope(accountScope),
            protectedKey(key),
            protector.protect(value),
        )
    }

    /**
     * 登录成功后缓存的最小档案快照：下次冷启动时，自动登录完成前先用它渲染主界面。
     */
    fun cachedProfile(accountScope: String): StudentProfile? {
        val scope = requireAccountScope(accountScope)
        val name = metadata(scope, PROFILE_NAME_KEY)?.takeIf(String::isNotBlank) ?: return null
        return StudentProfile(
            name = name,
            studentId = scope,
            identity = metadata(scope, PROFILE_IDENTITY_KEY).orEmpty(),
            department = metadata(scope, PROFILE_DEPARTMENT_KEY).orEmpty(),
        )
    }

    fun saveCachedProfile(profile: StudentProfile) = mutate { saveCachedProfileInAccount(profile = profile) }

    private fun saveCachedProfileInAccount(profile: StudentProfile) {
        val scope = protectedAccountScope(profile.studentId)
        queries.transaction {
            queries.putMetadata(scope, protectedKey(PROFILE_NAME_KEY), protector.protect(profile.name))
            queries.putMetadata(scope, protectedKey(PROFILE_IDENTITY_KEY), protector.protect(profile.identity))
            queries.putMetadata(scope, protectedKey(PROFILE_DEPARTMENT_KEY), protector.protect(profile.department))
        }
    }

    fun setting(key: String): String? = queries.selectSetting(protectedKey(key))
        .executeAsOneOrNull()
        ?.let(protector::unprotect)

    fun putSetting(key: String, value: String) = mutate { putSettingInAccount(key = key, value = value) }

    private fun putSettingInAccount(key: String, value: String) {
        queries.putSetting(protectedKey(key), protector.protect(value))
    }

    fun deleteSetting(key: String) = mutate { deleteSettingInAccount(key = key) }

    private fun deleteSettingInAccount(key: String) {
        queries.deleteSetting(protectedKey(key))
    }

    /** This release transition is independent of version numbers and guide acknowledgement. */
    fun prepareRedesignPreferences(): AppPreferences = mutate { prepareRedesignPreferencesInAccount() }

    private fun prepareRedesignPreferencesInAccount(): AppPreferences {
        queries.transaction {
            // 物理在线原经统一认证登录，1.8.5 起改用独立账号：升级时一律关闭（升级前不可能配好独立账号），
            // 老用户另弹说明；新安装没有旧开关可误导，只静默关闭默认开启的状态。
            if (!booleanSetting(SettingKey.PHYVLAB_STANDALONE_ACCOUNT_MIGRATED, false)) {
                val existingInstall = setting(SettingKey.REDESIGN_NAVIGATION_MIGRATED) != null
                val wasEnabled = booleanSetting(SettingKey.AUTO_SYNC_PHYVLAB, true) &&
                    booleanSetting(SettingKey.SHOW_PHYVLAB_IN_BOTTOM_NAV, true)
                if (wasEnabled) {
                    putSetting(SettingKey.AUTO_SYNC_PHYVLAB, "false")
                    putSetting(SettingKey.SHOW_PHYVLAB_IN_BOTTOM_NAV, "false")
                    if (existingInstall) putSetting(SettingKey.PHYVLAB_ACCOUNT_NOTICE_PENDING, "true")
                }
                putSetting(SettingKey.PHYVLAB_STANDALONE_ACCOUNT_MIGRATED, "true")
            }
            if (!booleanSetting(SettingKey.REDESIGN_NAVIGATION_MIGRATED, false)) {
                putSetting(SettingKey.BOTTOM_NAVIGATION_ITEMS, "")
                putSetting(SettingKey.REDESIGN_GUIDE_ACKNOWLEDGED, "false")
                putSetting(SettingKey.REDESIGN_NAVIGATION_MIGRATED, "true")
            }
        }
        return preferences()
    }

    fun preferences(): AppPreferences = AppPreferences(
        autoSyncGrades = true,
        autoSyncHomework = true,
        autoSyncSchedule = true,
        autoSyncExams = true,
        physicsLabEnabled = setting(SettingKey.PHYSICS_LAB_ENABLED)?.toBooleanStrictOrNull(),
        citelEnabled = setting(SettingKey.CITEL_ENABLED)?.toBooleanStrictOrNull(),
        aggregateAssignments = setting(SettingKey.AGGREGATE_ASSIGNMENTS)?.toBooleanStrictOrNull() ?: true,
        staggeredSecondSlot = booleanSetting(SettingKey.STAGGERED_SECOND_SLOT, true),
        colorByCourse = booleanSetting(SettingKey.COLOR_BY_COURSE, false),
        showScheduleSaturday = booleanSetting(SettingKey.SHOW_SCHEDULE_SATURDAY, true),
        showScheduleSunday = booleanSetting(SettingKey.SHOW_SCHEDULE_SUNDAY, true),
        flowerQuotesEnabled = booleanSetting(SettingKey.FLOWER_QUOTES_ENABLED, true),
        flowerAiEnabled = booleanSetting(SettingKey.FLOWER_AI_ENABLED, false),
        flowerAiProvider = setting(SettingKey.FLOWER_AI_PROVIDER)?.takeIf(String::isNotBlank) ?: "DEEPSEEK",
        flowerAiBaseUrl = setting(SettingKey.FLOWER_AI_BASE_URL)
            ?.takeIf(String::isNotBlank) ?: "https://api.deepseek.com/v1",
        flowerAiModel = setting(SettingKey.FLOWER_AI_MODEL) ?: "deepseek-chat",
        flowerAiUserPrompt = setting(SettingKey.FLOWER_AI_USER_PROMPT).orEmpty(),
        agentGradesAllowed = booleanSetting(SettingKey.AGENT_GRADES_ALLOWED, false),
        agentPluginEnabled = setting(SettingKey.AGENT_PLUGIN_ENABLED)?.toBooleanStrictOrNull(),
        autoSyncPhyVlab = booleanSetting(SettingKey.AUTO_SYNC_PHYVLAB, true),
        currentWeek = setting(SettingKey.CURRENT_WEEK)?.toIntOrNull()?.coerceIn(0, 56) ?: 0,
        checkUpdate = booleanSetting(SettingKey.CHECK_UPDATE, true),
        updateSource = UpdateSource.fromSetting(setting(SettingKey.UPDATE_SOURCE)),
        updatePostponedUntilMillis = setting(SettingKey.UPDATE_POSTPONED_UNTIL)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
        dynamicColor = booleanSetting(SettingKey.DYNAMIC_COLOR, true),
        paletteId = setting(SettingKey.PALETTE_ID)?.takeIf(String::isNotBlank),
        paletteVariant = MonetVariant.fromSetting(setting(SettingKey.PALETTE_VARIANT)),
        pureBlack = booleanSetting(SettingKey.PURE_BLACK, false),
        liquidGlassEnabled = booleanSetting(SettingKey.LIQUID_GLASS_ENABLED, true),
        windowMaterialEnabled = booleanSetting(SettingKey.WINDOW_MATERIAL_ENABLED, true),
        theme = setting(SettingKey.THEME)?.takeIf(String::isNotBlank) ?: "System",
        showPhyVlabInBottomNav = booleanSetting(SettingKey.SHOW_PHYVLAB_IN_BOTTOM_NAV, true),
        bottomNavigationItems = setting(SettingKey.BOTTOM_NAVIGATION_ITEMS)?.takeUnless { it == "*" }?.split(',')?.filter(String::isNotBlank),
        applicationOrder = decodeApplicationSetting(setting(SettingKey.APPLICATION_ORDER_ITEMS)),
        hiddenApplications = decodeApplicationSetting(setting(SettingKey.HIDDEN_APPLICATION_ITEMS))?.toSet().orEmpty(),
        pinSettingsInNavigation = booleanSetting(SettingKey.PIN_SETTINGS_IN_NAVIGATION, true),
        redesignGuideAcknowledged = booleanSetting(SettingKey.REDESIGN_GUIDE_ACKNOWLEDGED, false),
        citelGuideAcknowledged = booleanSetting(SettingKey.CITEL_GUIDE_ACKNOWLEDGED, false),
        assignmentAggregateGuideAcknowledged = booleanSetting(SettingKey.ASSIGNMENT_AGGREGATE_GUIDE_ACKNOWLEDGED, false),
        release184GuideAcknowledged = booleanSetting(SettingKey.RELEASE_184_GUIDE_ACKNOWLEDGED, false),
        emergencyFix185NoticeAcknowledged = booleanSetting(SettingKey.EMERGENCY_FIX_185_NOTICE_ACKNOWLEDGED, false),
        phyVlabAccountNoticePending = booleanSetting(SettingKey.PHYVLAB_ACCOUNT_NOTICE_PENDING, false),
        release186GuideAcknowledged = booleanSetting(SettingKey.RELEASE_186_GUIDE_ACKNOWLEDGED, false),
    )

    fun savePreferences(preferences: AppPreferences) = mutate { savePreferencesInAccount(preferences = preferences) }

    private fun savePreferencesInAccount(preferences: AppPreferences) {
        queries.transaction {
            putSetting(SettingKey.AUTO_SYNC_GRADES, preferences.autoSyncGrades.toString())
            putSetting(SettingKey.AUTO_SYNC_HOMEWORK, preferences.autoSyncHomework.toString())
            putSetting(SettingKey.AUTO_SYNC_SCHEDULE, preferences.autoSyncSchedule.toString())
            putSetting(SettingKey.AUTO_SYNC_EXAMS, preferences.autoSyncExams.toString())
            putSetting(SettingKey.PHYSICS_LAB_ENABLED, preferences.physicsLabEnabled?.toString() ?: "legacy")
            putSetting(SettingKey.CITEL_ENABLED, preferences.citelEnabled?.toString() ?: "legacy")
            putSetting(SettingKey.AGGREGATE_ASSIGNMENTS, preferences.aggregateAssignments.toString())
            putSetting(SettingKey.STAGGERED_SECOND_SLOT, preferences.staggeredSecondSlot.toString())
            putSetting(SettingKey.COLOR_BY_COURSE, preferences.colorByCourse.toString())
            putSetting(SettingKey.SHOW_SCHEDULE_SATURDAY, preferences.showScheduleSaturday.toString())
            putSetting(SettingKey.SHOW_SCHEDULE_SUNDAY, preferences.showScheduleSunday.toString())
            putSetting(SettingKey.FLOWER_QUOTES_ENABLED, preferences.flowerQuotesEnabled.toString())
            putSetting(SettingKey.FLOWER_AI_ENABLED, preferences.flowerAiEnabled.toString())
            putSetting(SettingKey.FLOWER_AI_PROVIDER, preferences.flowerAiProvider)
            putSetting(SettingKey.FLOWER_AI_BASE_URL, preferences.flowerAiBaseUrl)
            putSetting(SettingKey.FLOWER_AI_MODEL, preferences.flowerAiModel)
            putSetting(SettingKey.FLOWER_AI_USER_PROMPT, preferences.flowerAiUserPrompt)
            putSetting(SettingKey.AGENT_GRADES_ALLOWED, preferences.agentGradesAllowed.toString())
            preferences.agentPluginEnabled?.let { putSetting(SettingKey.AGENT_PLUGIN_ENABLED, it.toString()) }
            putSetting(SettingKey.AUTO_SYNC_PHYVLAB, preferences.autoSyncPhyVlab.toString())
            putSetting(SettingKey.CURRENT_WEEK, preferences.currentWeek.coerceIn(0, 56).toString())
            putSetting(SettingKey.CHECK_UPDATE, preferences.checkUpdate.toString())
            putSetting(SettingKey.UPDATE_SOURCE, preferences.updateSource.name)
            // Retire the old update high-water mark without touching other settings or account data.
            deleteSetting("highest_known_release")
            putSetting(SettingKey.UPDATE_POSTPONED_UNTIL, preferences.updatePostponedUntilMillis.coerceAtLeast(0L).toString())
            putSetting(SettingKey.DYNAMIC_COLOR, preferences.dynamicColor.toString())
            putSetting(SettingKey.PALETTE_ID, preferences.paletteId.orEmpty())
            putSetting(SettingKey.PALETTE_VARIANT, preferences.paletteVariant.name)
            putSetting(SettingKey.PURE_BLACK, preferences.pureBlack.toString())
            putSetting(SettingKey.LIQUID_GLASS_ENABLED, preferences.liquidGlassEnabled.toString())
            putSetting(SettingKey.WINDOW_MATERIAL_ENABLED, preferences.windowMaterialEnabled.toString())
            putSetting(SettingKey.THEME, preferences.theme.ifBlank { "System" })
            putSetting(SettingKey.SHOW_PHYVLAB_IN_BOTTOM_NAV, preferences.showPhyVlabInBottomNav.toString())
            putSetting(SettingKey.BOTTOM_NAVIGATION_ITEMS, preferences.bottomNavigationItems?.joinToString(",") ?: "*")
            putSetting(
                SettingKey.APPLICATION_ORDER_ITEMS,
                preferences.applicationOrder?.takeIf { it.isNotEmpty() }?.joinToString(",") ?: "*",
            )
            putSetting(SettingKey.HIDDEN_APPLICATION_ITEMS, preferences.hiddenApplications.sorted().joinToString(","))
            putSetting(SettingKey.PIN_SETTINGS_IN_NAVIGATION, preferences.pinSettingsInNavigation.toString())
            putSetting(SettingKey.REDESIGN_GUIDE_ACKNOWLEDGED, preferences.redesignGuideAcknowledged.toString())
            putSetting(SettingKey.CITEL_GUIDE_ACKNOWLEDGED, preferences.citelGuideAcknowledged.toString())
            putSetting(SettingKey.ASSIGNMENT_AGGREGATE_GUIDE_ACKNOWLEDGED, preferences.assignmentAggregateGuideAcknowledged.toString())
            putSetting(SettingKey.RELEASE_184_GUIDE_ACKNOWLEDGED, preferences.release184GuideAcknowledged.toString())
            putSetting(SettingKey.EMERGENCY_FIX_185_NOTICE_ACKNOWLEDGED, preferences.emergencyFix185NoticeAcknowledged.toString())
            putSetting(SettingKey.PHYVLAB_ACCOUNT_NOTICE_PENDING, preferences.phyVlabAccountNoticePending.toString())
            putSetting(SettingKey.RELEASE_186_GUIDE_ACKNOWLEDGED, preferences.release186GuideAcknowledged.toString())
        }
    }

    fun claimLegacyAccountData(accountScope: String) = mutate { claimLegacyAccountDataInAccount(accountScope = accountScope) }

    private fun claimLegacyAccountDataInAccount(accountScope: String) {
        if (!protector.isIdentity) return
        val scope = requireAccountScope(accountScope)
        queries.transaction {
            queries.claimLegacyGrades(scope)
            queries.claimLegacyCourses(scope)
            queries.claimLegacyExams(scope)
            queries.claimLegacyHomework(scope)
        }
    }

    /**
     * Clears only this account's refetchable database cache, in one transaction.
     * Local grade selections, ignored assignments, filters, change history, service
     * configuration and unclassified metadata remain available for the next refresh.
     * File tasks, credentials and system displays belong to their own cleanup steps.
     */
    fun clearAccountCache(accountScope: String) = mutate {
        clearAccountCacheInAccount(accountScope, ::isRefetchableAccountMetadata)
    }

    /** 退出登录时保留手动作业、成绩自选及本机编辑记录。凭据和远程绑定由清理服务单独处理。 */
    internal fun clearSignedOutAccount(accountScope: String) = mutate {
        clearAccountCacheInAccount(accountScope) { !retainOnSignOut(it) }
    }

    private fun clearAccountCacheInAccount(accountScope: String, shouldClear: (String) -> Boolean) {
        val scope = protectedAccountScope(accountScope)
        queries.transaction {
            // Keys are encrypted on desktop. Classify their decoded names, but use
            // the stored keys for deletion; SQL prefix matching would miss them.
            val cacheKeys = queries.selectMetadataKeysByAccount(scope).executeAsList()
                .filter { shouldClear(protector.unprotect(it)) }
            queries.deleteGradesByAccount(scope)
            queries.deleteCoursesByAccount(scope)
            queries.deleteExamsByAccount(scope)
            queries.deleteHomeworkByAccount(scope)
            queries.deleteProgramCourseTypesByAccount(scope)
            cacheKeys.forEach { key -> queries.deleteMetadata(scope, key) }
        }
    }

    /** 永久清除此账号的全部数据，包括无法从学校恢复的记录。 */
    fun clearAccountData(accountScope: String) = mutate {
        val scope = protectedAccountScope(accountScope)
        queries.transaction {
            queries.deleteManualAssignmentsByAccount(scope)
            queries.deleteGradesByAccount(scope)
            queries.deleteCoursesByAccount(scope)
            queries.deleteExamsByAccount(scope)
            queries.deleteHomeworkByAccount(scope)
            queries.deleteGradeSelectionsByAccount(scope)
            queries.deleteProgramCourseTypesByAccount(scope)
            queries.deleteMetadataByAccount(scope)
        }
    }

    fun accountScopes(): Set<String> = queries.selectAllAccountScopes().executeAsList()
        .map(protector::unprotect).filter { it.isNotBlank() && it != "remote-agent" }.toSet()

    /**
     * 按账号统计数据库记录的逻辑字节数。SQLite 页、索引与空闲页由调用方单独展示，
     * 避免把共享数据库文件大小重复计入每个账号。
     */
    fun storageSnapshot(): CacheStorageSnapshot {
        data class MutableAccount(
            var bytes: Long = 0L,
            var clearableBytes: Long = 0L,
            var assignmentDetailBytes: Long = 0L,
        )
        val accounts = mutableMapOf<String, MutableAccount>()
        fun account(scope: String) = accounts.getOrPut(scope) { MutableAccount() }

        fun sumTable(table: String, columns: List<String>, clearable: Boolean) {
            val expression = columns.joinToString(" + ") { "COALESCE(length(CAST($it AS BLOB)), 0)" }
            val sql = "SELECT account_scope, COALESCE(SUM($expression), 0) FROM $table GROUP BY account_scope"
            driver.executeQuery(
                identifier = null,
                sql = sql,
                mapper = { cursor ->
                    val rows = buildList {
                        while (cursor.next().value) {
                            val scope = protector.unprotect(cursor.getString(0).orEmpty())
                            val bytes = cursor.getLong(1) ?: 0L
                            add(scope to bytes)
                        }
                    }
                    QueryResult.Value(rows)
                },
                parameters = 0,
                binders = null,
            ).value.forEach { (storedScope, bytes) ->
                val entry = account(storedScope)
                entry.bytes += bytes
                if (clearable) entry.clearableBytes += bytes
            }
        }

        sumTable("grade_cache", listOf("course_name", "course_teacher", "course_score", "course_credits", "course_year", "semester", "detail"), true)
        sumTable("course_cache", listOf("course_id", "course_name", "course_teacher", "course_location_index", "course_time", "course_place", "is_current_semester"), true)
        sumTable("exam_cache", listOf("exam_type", "course_name", "exam_time_and_place", "exam_status", "detail"), true)
        sumTable("homework_cache", listOf(
            "up_id", "id_sn_id", "score", "user_id", "course_id", "course_name", "title", "content", "create_date",
            "end_time", "open_date", "status", "submit_count", "all_count", "sub_status", "score_id", "homework_type",
        ), true)
        sumTable("grade_selection_cache", listOf(
            "course_name", "course_teacher", "course_year", "semester", "last_known_score", "last_known_credits", "occurrence",
        ), false)
        sumTable("program_course_type_cache", listOf("course_id", "course_type"), true)
        sumTable("manual_assignment", listOf("id", "course_id", "course_name", "title", "project", "due_epoch",
            "created_at", "updated_at", "revision", "deleted", "base_revision", "display_title"), false)

        var remoteBytes = 0L
        var remoteEntries = 0
        driver.executeQuery(
            identifier = null,
            sql = "SELECT account_scope, cache_key, length(CAST(value AS BLOB)) FROM cache_metadata",
            mapper = { cursor ->
                val rows = buildList {
                    while (cursor.next().value) {
                        add(Triple(cursor.getString(0).orEmpty(), cursor.getString(1).orEmpty(), cursor.getLong(2) ?: 0L))
                    }
                }
                QueryResult.Value(rows)
            },
            parameters = 0,
            binders = null,
        ).value.forEach { (storedScope, storedKey, bytes) ->
            val scope = protector.unprotect(storedScope)
            val key = protector.unprotect(storedKey)
            if (scope == "remote-agent") {
                remoteBytes += bytes
                remoteEntries++
            } else if (isAssignmentDetailCacheMetadata(key)) {
                account(scope).assignmentDetailBytes += bytes
            } else {
                val entry = account(scope)
                entry.bytes += bytes
                if (isRefetchableAccountMetadata(key)) entry.clearableBytes += bytes
            }
        }
        return CacheStorageSnapshot(
            accounts = accounts.mapValues { (scope, value) ->
                CacheStorageAccount(scope, value.bytes, value.clearableBytes, value.assignmentDetailBytes)
            },
            remoteAgentBytes = remoteBytes,
            remoteAgentEntries = remoteEntries,
        )
    }

    /** Legacy database-only exit cleanup; not the complete account cleanup contract. */
    fun clearAccount(accountScope: String) = mutate { clearAccountInAccount(accountScope = accountScope) }

    private fun clearAccountInAccount(accountScope: String) {
        // 独立实验账号是同步设置；清离线副本时保留标记，完整清空时再统一清安全存储。
        val labSettings = listOf("physicslab.enabled", "physicslab.configured", "physicslab.username", "physicslab.twoWeekOverrides",
            "phydemo.enabled", "phydemo.configured", "phydemo.username",
            "phyvlab.configured", "phyvlab.username",
            "citel.enabled", "citel.remember", "citel.username").mapNotNull { key ->
            metadata(accountScope, key)?.let { key to it }
        }
        val scope = protectedAccountScope(accountScope)
        queries.transaction {
            queries.deleteGradesByAccount(scope)
            queries.deleteCoursesByAccount(scope)
            queries.deleteExamsByAccount(scope)
            queries.deleteHomeworkByAccount(scope)
            queries.deleteGradeSelectionsByAccount(scope)
            queries.deleteProgramCourseTypesByAccount(scope)
            queries.deleteMetadataByAccount(scope)
            labSettings.forEach { (key, value) -> putMetadata(accountScope, key, value) }
        }
    }

    fun clearAll() = mutate { clearAllInAccount() }

    private fun clearAllInAccount() {
        queries.transaction {
            queries.deleteAllGrades()
            queries.deleteAllCourses()
            queries.deleteAllExams()
            queries.deleteAllHomework()
            queries.deleteAllManualAssignments()
            queries.deleteAllGradeSelections()
            queries.deleteAllProgramCourseTypes()
            queries.deleteAllMetadata()
            queries.deleteAllSettings()
        }
        // SQLite 默认不会立即擦除空闲页，WAL 也可能保留旧内容。清空后压缩
        // 主库并截断 WAL，使“清除全部本地数据”不只是逻辑删除。
        driver.executeQuery(
            identifier = null,
            sql = "PRAGMA wal_checkpoint(TRUNCATE)",
            mapper = { cursor ->
                check(cursor.next().value && cursor.getLong(0) == 0L) {
                    "无法截断本地缓存 WAL。"
                }
                QueryResult.Value(Unit)
            },
            parameters = 0,
            binders = null,
        ).value
        driver.execute(null, "VACUUM", 0).value
    }

    fun close() {
        if (ownsDriver) driver.close()
    }

    private fun replaceGradesInTransaction(scope: String, grades: List<Grade>) {
        queries.deleteGradesByAccount(scope)
        grades.forEach { grade ->
            queries.insertGrade(
                scope,
                protector.protect(grade.courseName),
                protector.protect(grade.courseTeacher),
                protector.protect(grade.courseScore),
                protector.protect(grade.courseCredits),
                protector.protect(grade.courseYear),
                protector.protect(grade.semester),
                protector.protect(grade.detail),
            )
        }
    }

    private fun replaceGradeSelectionsInTransaction(
        scope: String,
        records: List<GradeSelectionRecord>,
    ) {
        queries.deleteGradeSelectionsByAccount(scope)
        records.forEach { record ->
            queries.insertGradeSelection(
                scope,
                protector.protectStable(record.courseName),
                protector.protectStable(record.courseTeacher),
                protector.protectStable(record.courseYear),
                protector.protectStable(record.semester),
                protector.protect(record.lastKnownScore),
                protector.protect(record.lastKnownCredits),
                protector.protectNumber(record.occurrence.toLong()),
            )
        }
    }

    private fun replaceProgramCourseTypesInTransaction(
        scope: String,
        courseTypes: Map<String, String>,
    ) {
        queries.deleteProgramCourseTypesByAccount(scope)
        courseTypes.forEach { (courseId, courseType) ->
            if (courseId.isBlank() || courseType.isBlank()) return@forEach
            queries.insertProgramCourseType(
                scope,
                protector.protectStable(courseId),
                protector.protect(courseType),
            )
        }
    }

    private fun replaceCoursesInTransaction(scope: String, courses: List<Course>) {
        queries.deleteCoursesByAccount(scope)
        courses.forEach { course ->
            queries.insertCourse(
                scope,
                protector.protect(course.courseId),
                protector.protect(course.courseName),
                protector.protect(course.courseTeacher),
                protector.protectNumber(course.courseLocationIndex.toLong()),
                protector.protect(course.courseTime),
                protector.protect(course.coursePlace),
                protector.protectNumber(if (course.isCurrentSemester) 1L else 0L),
            )
        }
    }

    private fun protectedAccountScope(value: String): String =
        protector.protectStable(requireAccountScope(value))

    private fun protectedKey(value: String): String = protector.protectStable(requireKey(value))

    private fun booleanSetting(key: String, default: Boolean): Boolean = when (setting(key)) {
        "true" -> true
        "false" -> false
        else -> default
    }
}

fun openCacheStoreWithRecovery(
    openDriver: () -> SqlDriver,
    temporaryDriver: () -> SqlDriver,
    protector: CacheValueProtector = PlaintextCacheValueProtector,
): CacheStoreHandle {
    fun openAndProbe(): CacheStore {
        val driver = openDriver()
        return try {
            CacheStore(driver, protector).also(CacheStore::rowCount)
        } catch (error: Exception) {
            runCatching(driver::close)
            throw error
        }
    }

    return try {
        CacheStoreHandle(openAndProbe(), CacheOpenState.OPENED)
    } catch (error: Exception) {
        // 原文件与 WAL/SHM 一律保留；临时驱动只供宿主完成初始化，App 将阻止登录与同步。
        val failure = CacheDatabaseOpenException(error)
        try {
            CacheStoreHandle(CacheStore(temporaryDriver(), protector), CacheOpenState.UNAVAILABLE, failure)
        } catch (temporaryError: Exception) {
            failure.addSuppressed(temporaryError)
            throw failure
        }
    }
}

private object SettingKey {
    const val AUTO_SYNC_GRADES = "auto_sync_grades"
    const val AUTO_SYNC_HOMEWORK = "auto_sync_homework"
    const val AUTO_SYNC_SCHEDULE = "auto_sync_schedule"
    const val AUTO_SYNC_EXAMS = "auto_sync_exams"
    const val PHYSICS_LAB_ENABLED = "physics_lab_enabled"
    const val CITEL_ENABLED = "citel_enabled"
    const val AGGREGATE_ASSIGNMENTS = "aggregate_assignments"
    const val STAGGERED_SECOND_SLOT = "staggered_second_slot"
    const val COLOR_BY_COURSE = "color_by_course"
    const val SHOW_SCHEDULE_SATURDAY = "show_schedule_saturday"
    const val SHOW_SCHEDULE_SUNDAY = "show_schedule_sunday"
    const val FLOWER_QUOTES_ENABLED = "flower_quotes_enabled"
    const val FLOWER_AI_ENABLED = "flower_ai_enabled"
    const val FLOWER_AI_PROVIDER = "flower_ai_provider"
    const val FLOWER_AI_BASE_URL = "flower_ai_base_url"
    const val FLOWER_AI_MODEL = "flower_ai_model"
    const val FLOWER_AI_USER_PROMPT = "flower_ai_user_prompt"
    const val AGENT_GRADES_ALLOWED = "agent_grades_allowed"
    const val AGENT_PLUGIN_ENABLED = "agent_plugin_enabled"
    const val AUTO_SYNC_PHYVLAB = "auto_sync_phyvlab"
    const val CURRENT_WEEK = "current_week"
    const val CHECK_UPDATE = "check_update"
    const val UPDATE_SOURCE = "update_source"
    const val UPDATE_POSTPONED_UNTIL = "update_postponed_until"
    const val DYNAMIC_COLOR = "dynamic_color"
    const val PALETTE_ID = "palette_id"
    const val PALETTE_VARIANT = "palette_variant"
    const val PURE_BLACK = "pure_black"
    const val LIQUID_GLASS_ENABLED = "liquid_glass_enabled"
    const val WINDOW_MATERIAL_ENABLED = "window_material_enabled"
    const val THEME = "theme"
    const val BOTTOM_NAVIGATION_ITEMS = "bottom_navigation_items"
    const val APPLICATION_ORDER_ITEMS = "application_order_items"
    const val HIDDEN_APPLICATION_ITEMS = "hidden_application_items"
    const val PIN_SETTINGS_IN_NAVIGATION = "pin_settings_in_navigation"
    const val REDESIGN_NAVIGATION_MIGRATED = "redesign_navigation_migrated"
    const val REDESIGN_GUIDE_ACKNOWLEDGED = "redesign_guide_acknowledged"
    const val CITEL_GUIDE_ACKNOWLEDGED = "citel_guide_acknowledged"
    const val ASSIGNMENT_AGGREGATE_GUIDE_ACKNOWLEDGED = "assignment_aggregate_guide_acknowledged"
    const val RELEASE_184_GUIDE_ACKNOWLEDGED = "release_184_guide_acknowledged"
    const val EMERGENCY_FIX_185_NOTICE_ACKNOWLEDGED = "emergency_fix_185_notice_acknowledged"
    const val PHYVLAB_STANDALONE_ACCOUNT_MIGRATED = "phyvlab_standalone_account_migrated"
    const val PHYVLAB_ACCOUNT_NOTICE_PENDING = "phyvlab_account_notice_pending"
    const val RELEASE_186_GUIDE_ACKNOWLEDGED = "release_186_guide_acknowledged"
    const val SHOW_PHYVLAB_IN_BOTTOM_NAV = "show_phyvlab_in_bottom_nav"
}

private const val HOMEWORK_FILTER_COURSES_KEY = "homework_filter_courses"
private const val HOMEWORK_FILTER_HIDE_EXPIRED_KEY = "homework_filter_hide_expired"
private const val HOMEWORK_FILTER_HIDE_SUBMITTED_KEY = "homework_filter_hide_submitted"
private const val HOMEWORK_FILTER_SORT_KEY = "homework_filter_sort"
private const val HOMEWORK_FILTER_UNTIL_DATE_KEY = "homework_filter_until_date"
private const val HOMEWORK_FILTER_UNTIL_EPOCH_KEY = "homework_filter_until_epoch"
private const val COURSE_CURRENT_WEEK_KEY = "course_current_week"
private const val COURSE_MAX_WEEK = 30
private const val APPLICATION_SETTING_MAX_LENGTH = 4096
private val APPLICATION_ID_PATTERN = Regex("[A-Z][A-Z0-9_]{0,63}")

/**
 * 「应用」页顺序 / 已隐藏集合的本地设置解码。
 *
 * 存储格式与底栏自定义一致：英文逗号分隔的 ID；"*" 或空串表示未设置。
 * 任何结构损坏（空项、非法字符、超长内容）都整体视为未设置，调用方据此回退默认顺序；
 * 结构合法但当前版本不认识的失效 ID 由界面解析层逐个忽略。
 */
internal fun decodeApplicationSetting(raw: String?): List<String>? {
    if (raw == null) return null
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed == "*" || trimmed.length > APPLICATION_SETTING_MAX_LENGTH) return null
    val tokens = trimmed.split(',').map { it.trim() }
    if (tokens.any { it.isEmpty() || !APPLICATION_ID_PATTERN.matches(it) }) return null
    return tokens.distinct()
}
private const val PROFILE_NAME_KEY = "profile_name"
private const val PROFILE_IDENTITY_KEY = "profile_identity"
private const val PROFILE_DEPARTMENT_KEY = "profile_department"

private fun requireAccountScope(value: String): String = value.trim().also {
    require(it.isNotEmpty()) { "accountScope 不能为空。" }
    require(it.length <= 128) { "accountScope 过长。" }
}

internal const val CACHE_METADATA_KEY_LIMIT = 128

private fun requireKey(value: String): String = value.trim().also {
    require(it.isNotEmpty()) { "缓存键不能为空。" }
    require(it.length <= CACHE_METADATA_KEY_LIMIT) { "缓存键过长。" }
}

private fun Long.toIntChecked(): Int {
    require(this in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) { "数据库整数越界。" }
    return toInt()
}
