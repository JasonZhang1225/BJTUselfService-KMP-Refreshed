package team.bjtuss.bjtuselfservice.shared.feature.assignment

import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.course.displayScheduleCourseName
import team.bjtuss.bjtuselfservice.shared.domain.homework.MANUAL_CONTENT_LIMIT
import team.bjtuss.bjtuselfservice.shared.domain.homework.MANUAL_MAX_EPOCH
import team.bjtuss.bjtuselfservice.shared.domain.homework.MANUAL_OTHER_COURSE_ID
import team.bjtuss.bjtuselfservice.shared.domain.homework.MANUAL_TITLE_LIMIT
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.domain.homework.newManualAssignmentId
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.domain.time.deadlineDisplay

internal data class ManualCourseOption(val code: String, val id: Int, val name: String) {
    val key get() = code
}

internal fun manualCourseOptions(courses: List<Course>): List<ManualCourseOption> = courses.asSequence()
    // The historical flag means the *selection* timetable when true. Do not use the currently displayed timetable tab.
    .filter { !it.isCurrentSemester && it.scheduleEventKind == null }
    .mapNotNull { course ->
        val code = course.courseId.trim().replace(Regex("\\s+"), " ")
        val name = displayScheduleCourseName(course.courseName.trim())
        if (code.isBlank() || invalidManualText(name, MANUAL_TITLE_LIMIT, required = true)) null
        else ManualCourseOption(code, manualCourseId(code), name)
    }
    .distinctBy(ManualCourseOption::code)
    .sortedWith(compareBy(ManualCourseOption::name, ManualCourseOption::code))
    .toList()

/** Course.id is an auto-incremented cache row; the school code (including section) survives a refresh. */
private fun manualCourseId(code: String): Int =
    (code.encodeToByteArray().fold(0x811c9dc5u) { hash, byte ->
        (hash xor byte.toUByte().toUInt()) * 0x01000193u
    }.toInt() and Int.MAX_VALUE).coerceAtLeast(1)

private val manualDatePattern = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
private val manualTimePattern = Regex("[0-9]{2}:[0-9]{2}")

internal data class ManualAssignmentForm(
    val title: String = "",
    val project: String = "",
    val courseId: Int = MANUAL_OTHER_COURSE_ID,
    val courseName: String = "",
    val date: String = "",
    val time: String = "",
) {
    val otherCourse get() = courseId == MANUAL_OTHER_COURSE_ID
    val titleError get() = manualTextError(title, "作业标题", MANUAL_TITLE_LIMIT, required = true)
    val courseError get() = manualTextError(courseName, "课程名", MANUAL_TITLE_LIMIT, required = !otherCourse)
    val projectError get() = manualTextError(project, "内容", MANUAL_CONTENT_LIMIT)
    private val parsedDate get() = date.trim().takeIf(manualDatePattern::matches)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    private val endOfDay get() = time.trim() == "24:00"
    private val parsedTime get() = if (endOfDay) LocalTime(0, 0) else time.trim()
        .takeIf(manualTimePattern::matches)?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
    val dateError get() = if (parsedDate == null) "请输入有效日期（年-月-日）" else null
    val timeError get() = if (parsedTime == null) "请输入有效时间（24 小时制）" else null
    val dueEpoch: Long? get() {
        val localDate = parsedDate ?: return null
        val localTime = parsedTime ?: return null
        val dueDate = if (endOfDay) localDate.plus(1, DateTimeUnit.DAY) else localDate
        return LocalDateTime(dueDate, localTime).toInstant(SchoolTimeZone).epochSeconds.takeIf { it in 1..MANUAL_MAX_EPOCH }
    }

    fun selectCourse(option: ManualCourseOption?): ManualAssignmentForm = when {
        option != null -> copy(courseId = option.id, courseName = option.name)
        otherCourse -> this
        else -> copy(courseId = MANUAL_OTHER_COURSE_ID, courseName = "")
    }

    fun withDeadline(epoch: Long): ManualAssignmentForm {
        val dateTime = Instant.fromEpochSeconds(epoch).toLocalDateTime(SchoolTimeZone)
        val display = deadlineDisplay(dateTime)
        return copy(date = display.date.toString(), time = display.clock)
    }

    fun build(existing: ManualAssignment?, now: Long): ManualAssignment? {
        val due = dueEpoch ?: return null
        if (titleError != null || projectError != null || courseError != null) return null
        // An existing deadline can include seconds from a different editor. Preserve it if the minute wasn't edited.
        val deadline = existing?.dueEpoch?.takeIf { it / 60 == due / 60 } ?: due
        return ManualAssignment(
            id = existing?.id ?: newManualAssignmentId(),
            courseId = courseId,
            courseName = courseName.trim(),
            title = title.trim(),
            project = project.trim(),
            dueEpoch = deadline,
            createdAt = existing?.createdAt ?: now,
            updatedAt = maxOf(now, existing?.updatedAt ?: now),
            revision = newManualAssignmentId(),
            deleted = false,
            completed = existing?.completed ?: false,
        )
    }

    companion object {
        fun from(item: ManualAssignment) = ManualAssignmentForm(item.title, item.project, item.courseId, item.courseName)
            .withDeadline(item.dueEpoch)
    }
}

private fun invalidManualText(text: String, max: Int, required: Boolean): Boolean =
    (required && text.isBlank()) || text.length > max || '\u0000' in text

private fun manualTextError(value: String, label: String, max: Int, required: Boolean = false): String? = when {
    required && value.isBlank() -> "请输入$label"
    value.trim().length > max -> "${label}最多 $max 字"
    '\u0000' in value -> "${label}含有无效字符"
    else -> null
}
