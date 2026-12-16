package team.bjtuss.bjtuselfservice.shared.feature.assignment

import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.domain.course.displayScheduleCourseName
import team.bjtuss.bjtuselfservice.shared.domain.homework.*
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabActivity
import team.bjtuss.bjtuselfservice.shared.feature.citel.CitelTask
import team.bjtuss.bjtuselfservice.shared.feature.citel.completed

@Serializable
enum class AssignmentSource(val label: String) { COURSE_PLATFORM("课程平台"), PHYVLAB("物理在线"), CITEL("CITEL"), MANUAL("手动") }

data class AggregatedAssignment(
    val source: AssignmentSource, val key: String, val courseId: Int, val courseName: String,
    val dueTime: Long?, val submitted: Boolean,
    val homework: Homework? = null, val physical: PhyVlabActivity? = null, val citel: CitelTask? = null,
    val manual: ManualAssignment? = null,
)

fun aggregateAssignments(homework: List<Homework>, physical: List<PhyVlabActivity>, citel: List<CitelTask>,
    // 课程平台的截止时间是北京时间文本；按手机时区换算会让截止时刻和日期筛选错开（手机不在东八区时）。
    timeZone: TimeZone = SchoolTimeZone,
    manual: List<ManualAssignment> = emptyList(),
): List<AggregatedAssignment> =
    homework.map { AggregatedAssignment(AssignmentSource.COURSE_PLATFORM, "course:${it.stableKey()}", it.courseId, it.courseName,
        parseSchoolLocalDateTime(it.endTime)?.toInstant(timeZone)?.epochSeconds, isHomeworkSubmitted(it), homework = it) } +
    physical.map { AggregatedAssignment(AssignmentSource.PHYVLAB, "phy:${it.courseId}:${it.id}", it.courseId, it.courseName,
        it.dueTimestamp, it.completed, physical = it) } +
    citel.map { AggregatedAssignment(AssignmentSource.CITEL, "citel:${it.courseId}:${it.id}", it.courseId, it.courseName,
        it.dueTime, it.completed, citel = it) } +
    manual.filterNot { it.deleted }.map { AggregatedAssignment(AssignmentSource.MANUAL, "manual:${it.id}", it.courseId,
        it.courseName, it.dueEpoch, it.completed, manual = it) }

@Serializable
data class AggregateCourseFilter(val allCourses: Boolean = true, val courses: Set<Int> = emptySet()) {
    fun matches(courseId: Int): Boolean = allCourses || courseId in courses
    fun toggleAll(options: Set<Int>): AggregateCourseFilter =
        if (allCourses || (options.isNotEmpty() && courses.containsAll(options))) AggregateCourseFilter(false)
        else AggregateCourseFilter()
    fun toggleCourse(id: Int, options: Set<Int>): AggregateCourseFilter =
        if (allCourses) AggregateCourseFilter(false, options - id)
        else copy(courses = if (id in courses) courses - id else courses + id)
}

@Serializable
data class AggregateAssignmentFilters(
    val platformCourses: Map<AssignmentSource, AggregateCourseFilter> = emptyMap(),
    val hideExpired: Boolean = false, val hideSubmitted: Boolean = false, val sortOrder: Int = 1,
    /** “截止日期”选了指定日期时的截止点（Unix 秒），见 [DeadlineScope]。 */
    val untilEpoch: Long? = null,
    /** 上一版按北京时间日期存的“截至某天（含）”，只为读取旧设置保留，加载时由 [migrated] 转成 [untilEpoch]。 */
    val untilDate: String? = null,
    /** 1.8.x 一度用过的“截止早于某天（不含当天）”，同样只为读取旧设置保留。 */
    val beforeDate: String? = null,
) {
    fun forSource(source: AssignmentSource): AggregateCourseFilter = platformCourses[source] ?: AggregateCourseFilter()
    fun withSource(source: AssignmentSource, filter: AggregateCourseFilter) = copy(platformCourses = platformCourses + (source to filter))
    val active: Boolean get() = untilEpoch != null || hideExpired || hideSubmitted || platformCourses.values.any { !it.allCourses }
    fun withDeadlineScope(hideExpired: Boolean, untilEpoch: Long?) =
        copy(hideExpired = hideExpired || untilEpoch != null, untilEpoch = untilEpoch, untilDate = null, beforeDate = null)

    /**
     * 旧设置都按北京时间理解：“截至 D（含）”的截止点是 D 的北京时间 24:00，“早于 D（不含）”是 D 的北京时间 0 点。
     * 新的指定日期档本身不含已过期作业。已有截止点时以它为准。
     */
    fun migrated(): AggregateAssignmentFilters {
        if (untilDate == null && beforeDate == null) return this
        if (untilEpoch != null) return copy(untilDate = null, beforeDate = null)
        val epoch = legacyUntilDateToEpoch(untilDate)
            ?: parseUntilDate(beforeDate)?.atStartOfDayIn(SchoolTimeZone)?.epochSeconds
            ?: return copy(untilDate = null, beforeDate = null)
        return withDeadlineScope(true, epoch)
    }
}

fun AggregatedAssignment.completionKey(): AssignmentCompletionKey? = when (source) {
    AssignmentSource.COURSE_PLATFORM -> homework?.completionKey()
    AssignmentSource.PHYVLAB -> physical?.completionKey()
    AssignmentSource.CITEL -> citel?.completionKey()
    AssignmentSource.MANUAL -> manual?.completionKey()
}

/** 手动作业单独成页 / 首页提醒跳转时复用的聚合作业包装，key 与聚合列表一致。 */
fun ManualAssignment.asAggregatedAssignment(): AggregatedAssignment =
    AggregatedAssignment(AssignmentSource.MANUAL, "manual:$id", courseId, courseName, dueEpoch, completed, manual = this)

/** 学校已提交的条目没有本地忽略操作；手动作业的完成与忽略独立。 */
internal val AggregatedAssignment.schoolSubmitted: Boolean get() = source != AssignmentSource.MANUAL && submitted

/** 已忽略的作业照常参与筛选和排序，之后由列表拆到末尾的“已忽略”分组，见 [partitionIgnoredAssignments]。 */
fun filterAggregateAssignments(items: List<AggregatedAssignment>, filters: AggregateAssignmentFilters, now: Long): List<AggregatedAssignment> {
    // 手动作业「标记完成」后 submitted == true，开启「只看未提交（hideSubmitted）」时与学校已提交作业等效隐藏。
    val visible = items.filter { filters.forSource(it.source).matches(it.courseId) && (!filters.hideSubmitted || !it.submitted) &&
        deadlineInScope(it.dueTime, now, filters.hideExpired, filters.untilEpoch) }
    return sortAggregateAssignments(visible, filters.sortOrder)
}

private fun AggregatedAssignment.titleText(): String =
    homework?.title ?: physical?.title ?: citel?.title ?: manual?.title.orEmpty()

private fun sortAggregateAssignments(items: List<AggregatedAssignment>, sortOrder: Int): List<AggregatedAssignment> =
    when (sortOrder) {
        1 -> items.sortedWith(
            compareBy<AggregatedAssignment> { it.dueTime ?: Long.MAX_VALUE }
                .thenBy { displayScheduleCourseName(it.courseName).trim() }
                .thenBy { it.titleText().trim() },
        )
        2 -> items.sortedByDescending { it.dueTime ?: Long.MIN_VALUE }
        else -> items
    }

/**
 * 搜索层结果：在全部作业里找，不看来源/课程/已提交/过期筛选，只沿用排序。
 * 还没输入时返回空表，由搜索层显示提示，而不是把整张列表原样搬过来。
 */
fun searchAggregateAssignments(items: List<AggregatedAssignment>, query: String, sortOrder: Int): List<AggregatedAssignment> {
    val keyword = query.trim()
    if (keyword.isEmpty()) return emptyList()
    return sortAggregateAssignments(items.filter { assignmentMatchesSearch(it, keyword) }, sortOrder)
}

/** 页面上显示的来源名；Agent 数据集与 Site 契约仍用 [AssignmentSource.label]。 */
val AssignmentSource.displayLabel: String
    get() = if (this == AssignmentSource.MANUAL) "手动添加" else label

/** 聚合列表搜索：课程名、作业标题或来源名（课程平台 / 物理在线 / CITEL / 手动添加）。 */
fun assignmentMatchesSearch(item: AggregatedAssignment, query: String): Boolean {
    val keyword = query.trim()
    if (keyword.isEmpty()) return true
    item.manual?.let { return it.matchesAssignmentSearch(keyword) }
    val title = item.homework?.title ?: item.physical?.title ?: item.citel?.title.orEmpty()
    return item.courseName.contains(keyword, ignoreCase = true) ||
        title.contains(keyword, ignoreCase = true) ||
        item.source.displayLabel.contains(keyword, ignoreCase = true)
}

internal fun ManualAssignment.matchesAssignmentSearch(keyword: String): Boolean =
    listOf(courseName, title, project, AssignmentSource.MANUAL.displayLabel).any { it.contains(keyword, ignoreCase = true) }

class AggregateAssignmentFilterStore(private val cache: CacheStore, private val account: String) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun load(): AggregateAssignmentFilters = runCatching {
        json.decodeFromString<AggregateAssignmentFilters>(cache.metadata(account, "assignment.aggregate.filters").orEmpty())
    }.getOrDefault(AggregateAssignmentFilters()).migrated()
    fun save(filters: AggregateAssignmentFilters) { cache.putMetadata(account, "assignment.aggregate.filters", json.encodeToString(filters)) }
}

data class AssignmentSourceSync(val source: AssignmentSource, val busy: Boolean, val failed: Boolean,
        val ready: Boolean, val cached: Boolean = false, val message: String? = null,
    val requiresCaptcha: Boolean = false,
) {
    val status: String get() = when {
        busy -> "同步中"
        failed -> "同步失败" + if (cached) "·正显示缓存" else ""
        ready -> "已同步" + if (cached) "·缓存" else ""
        else -> "等待同步" + if (cached) "·正显示缓存" else ""
    }
}

fun aggregateAssignmentSyncStatus(sources: List<AssignmentSourceSync>): String = when {
    sources.any { it.busy } -> "同步中"
    sources.any { it.failed } -> "部分同步失败"
    sources.any { !it.ready } -> "等待同步"
    else -> "已同步"
}
