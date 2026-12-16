package team.bjtuss.bjtuselfservice.shared.domain.homework

import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.domain.time.formatDeadlineDateTime

private val manualIdPattern = Regex("[A-Za-z0-9_-]{8,64}")
internal const val MANUAL_MAX_EPOCH = 253402214399L
internal const val MANUAL_TITLE_LIMIT = 240
internal const val MANUAL_CONTENT_LIMIT = 500
internal const val MANUAL_OTHER_COURSE_ID = -1

/** 按课程记录的本地自建作业；时间均为 Unix 秒。修订是身份，不参与大小比较。 */
@Serializable
data class ManualAssignment(
    val id: String,
    val courseId: Int,
    val courseName: String,
    val title: String,
    val project: String,
    val dueEpoch: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val revision: String,
    val deleted: Boolean,
    val completed: Boolean = false,
) {
    init {
        require(manualIdPattern.matches(id) && manualIdPattern.matches(revision))
        require(courseId == MANUAL_OTHER_COURSE_ID || (courseId > 0 && courseName.isNotBlank()))
        require(courseName.length <= MANUAL_TITLE_LIMIT)
        require(title.isNotBlank() && title.length <= MANUAL_TITLE_LIMIT && project.length <= MANUAL_CONTENT_LIMIT)
        require(listOf(courseName, title, project).none { '\u0000' in it })
        require(dueEpoch in 1..MANUAL_MAX_EPOCH && createdAt in 1..MANUAL_MAX_EPOCH && updatedAt in createdAt..MANUAL_MAX_EPOCH)
    }
}

fun newManualAssignmentId(): String = Uuid.random().toString()

internal val ManualAssignment.statusLabel: String get() = if (completed) "已完成" else "未完成"

internal fun formatManualAssignmentDeadline(epoch: Long): String =
    formatDeadlineDateTime(Instant.fromEpochSeconds(epoch).toLocalDateTime(SchoolTimeZone))

/** 云端基线与冲突显示名只存在本机，不进入独立资源的 wire 格式。 */
data class ManualAssignmentState(
    val item: ManualAssignment,
    val baseRevision: String?,
    val displayTitle: String? = null,
) {
    val visibleItem: ManualAssignment get() = displayTitle?.let { item.copy(title = it) } ?: item
}

/** A persisted in-flight mutation, so a lost reply does not turn our own write into a conflict. */
@Serializable
internal data class ManualAssignmentUpload(val item: ManualAssignment, val baseRevision: String?) {
    fun matches(response: ManualAssignment): Boolean =
        if (item.deleted) response.id == item.id && response.revision == item.revision && response.deleted
        else response == item
}

data class ManualAssignmentChange(
    val before: ManualAssignment?,
    val after: ManualAssignment?,
    val conflictWithId: String? = null,
) {
    init { require(before != null || after != null) }
}

internal fun manualAssignmentChange(
    before: ManualAssignment?, after: ManualAssignment, conflictWithId: String? = null,
): ManualAssignmentChange? {
    val visibleBefore = before?.takeUnless { it.deleted }
    val visibleAfter = after.takeUnless { it.deleted }
    if (visibleBefore == null && visibleAfter == null) return null
    if (conflictWithId == null && visibleBefore != null && visibleAfter != null &&
        visibleBefore.courseId == visibleAfter.courseId && visibleBefore.courseName == visibleAfter.courseName &&
        visibleBefore.title == visibleAfter.title && visibleBefore.project == visibleAfter.project &&
        visibleBefore.dueEpoch == visibleAfter.dueEpoch && visibleBefore.completed == visibleAfter.completed) return null
    return ManualAssignmentChange(visibleBefore, visibleAfter, conflictWithId)
}

internal data class ManualAssignmentMerge(
    val writes: List<ManualAssignmentState>,
    val changes: List<ManualAssignmentChange>,
)

/** 计算合并差量；调用方须在同一事务中读取并写回。缺席的 ID 不作删除处理。 */
internal fun mergeManualAssignments(
    local: List<ManualAssignmentState>,
    incoming: List<ManualAssignment>,
    newId: () -> String = ::newManualAssignmentId,
): ManualAssignmentMerge {
    require(incoming.map { it.id }.toSet().size == incoming.size) { "手动作业响应含重复 ID" }
    val byId = local.associateBy { it.item.id }
    val usedIds = (byId.keys + incoming.map { it.id }).toMutableSet()
    val titles = (local.map { it.visibleItem } + incoming).filterNot { it.deleted }.map { it.title }.toMutableSet()
    val writes = mutableListOf<ManualAssignmentState>()
    val changes = mutableListOf<ManualAssignmentChange>()

    fun uniqueTitle(title: String, start: Int): String {
        for (number in start..Int.MAX_VALUE) {
            val suffix = " -$number"
            val candidate = title.take(MANUAL_TITLE_LIMIT - suffix.length)
                .let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it } + suffix
            if (titles.add(candidate)) return candidate
        }
        error("没有可用的冲突副本标题")
    }

    fun write(before: ManualAssignmentState?, after: ManualAssignmentState, conflict: String? = null) {
        writes += after
        manualAssignmentChange(before?.visibleItem, after.visibleItem, conflict)?.let(changes::add)
    }

    fun duplicate(item: ManualAssignment, originalId: String) {
        val id = generateSequence(newId).first(usedIds::add)
        val copy = item.copy(id = id, title = uniqueTitle(item.title, 1), revision = newId())
        write(null, ManualAssignmentState(copy, null), originalId)
    }

    for (remote in incoming.sortedBy { it.id }) {
        val state = byId[remote.id]
        val received = ManualAssignmentState(remote, remote.revision)
        if (state == null) {
            write(null, received)
            continue
        }
        val existing = state.item
        when {
            existing == remote -> if (state.baseRevision != remote.revision) write(state, state.copy(baseRevision = remote.revision))
            state.baseRevision == remote.revision && existing.revision != remote.revision -> Unit // 已见版本，保留本地待写入
            existing.copy(revision = remote.revision, updatedAt = remote.updatedAt) == remote ->
                write(state, received.copy(displayTitle = state.displayTitle)) // 独立写成相同内容，不需要冲突副本
            existing.revision == state.baseRevision && existing.revision != remote.revision -> {
                val displayTitle = state.displayTitle.takeIf { !remote.deleted && remote.title == existing.title }
                write(state, received.copy(displayTitle = displayTitle))
            }
            existing.deleted && remote.deleted -> write(state, received)
            remote.deleted -> {
                duplicate(existing, remote.id)
                write(state, received)
            }
            existing.deleted -> {
                duplicate(remote, remote.id)
                // 记录新基线，原 ID 仍是待同步的本地墓碑。
                val tombstone = if (existing.revision == remote.revision) existing.copy(revision = newId()) else existing
                write(state, ManualAssignmentState(tombstone, remote.revision))
            }
            else -> {
                duplicate(existing, remote.id)
                // 远端版本保留原 ID、修订与正文，仅给本地显示名加后缀。
                write(state, received.copy(displayTitle = uniqueTitle(remote.title, 2)), remote.id)
            }
        }
    }
    return ManualAssignmentMerge(writes, changes)
}
