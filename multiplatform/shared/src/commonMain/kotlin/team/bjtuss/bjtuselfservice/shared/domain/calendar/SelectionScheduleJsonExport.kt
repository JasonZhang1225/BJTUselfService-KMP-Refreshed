package team.bjtuss.bjtuselfservice.shared.domain.calendar

import kotlin.math.roundToLong
import kotlin.time.Instant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.SLOT_TIME_RANGES
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.course.classTimeRange
import team.bjtuss.bjtuselfservice.shared.domain.course.displayCoursePlace
import team.bjtuss.bjtuselfservice.shared.domain.course.displayScheduleCourseName
import team.bjtuss.bjtuselfservice.shared.domain.course.isStaggeredPlace
import team.bjtuss.bjtuselfservice.shared.domain.course.STAGGERED_SHIFT_MINUTES
import team.bjtuss.bjtuselfservice.shared.domain.grade.CourseType
import team.bjtuss.bjtuselfservice.shared.domain.grade.courseTypeForCourseName
import team.bjtuss.bjtuselfservice.shared.domain.grade.displayName
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone

const val SELECTION_SCHEDULE_SOURCE_URL =
    "https://aa.bjtu.edu.cn/course_selection/courseselecttask/schedule/"

@Serializable
data class SelectionSemesterCredits(
    val required: Double = 0.0,
    val restrictedElective: Double = 0.0,
    val freeElective: Double = 0.0,
) {
    val isAllZero: Boolean
        get() = required == 0.0 && restrictedElective == 0.0 && freeElective == 0.0
}

@Serializable
data class SelectionScheduleMeta(
    val student: String = "",
    val semester: String = "",
    val semesterCredits: SelectionSemesterCredits = SelectionSemesterCredits(),
    val source: String = SELECTION_SCHEDULE_SOURCE_URL,
    val exportedAt: String = "",
    val campus: String = "",
)

@Serializable
data class SelectionCourseVenue(
    val weeks: String = "",
    val weekday: String = "",
    val period: String = "",
    val time: String = "",
    val place: String = "",
)

@Serializable
data class SelectionCourseEntry(
    val seq: Int = 0,
    val code: String = "",
    val section: String = "",
    val name: String = "",
    val college: String = "",
    val teacher: String = "",
    val category: String = "",
    val status: String = "",
    val courseStatus: String = "",
    val seats: String = "",
    val hours: String = "",
    val credits: Double = 0.0,
    val venues: List<SelectionCourseVenue> = emptyList(),
)

/**
 * 选课课表结构化 JSON 载荷（完全不依赖校历与具体日期 YYYY-MM-DD，只保留相对周次/星期/节次）。
 */
@Serializable
data class SelectionScheduleJsonPayload(
    val meta: SelectionScheduleMeta = SelectionScheduleMeta(),
    val periodTimes: Map<String, String> = defaultSelectionPeriodTimes(),
    val courses: List<SelectionCourseEntry> = emptyList(),
)

/** 缓存/解析得到的未过滤选课课表快照，保留全部原始状态供导出阶段按规则过滤。 */
@Serializable
data class ParsedSelectionSchedule(
    val student: String = "",
    val semester: String = "",
    val campus: String = "",
    val semesterCredits: SelectionSemesterCredits? = null,
    val source: String = SELECTION_SCHEDULE_SOURCE_URL,
    val courses: List<SelectionCourseEntry> = emptyList(),
)

data class SelectionScheduleExportResult(
    val json: String,
    val payload: SelectionScheduleJsonPayload,
    val includedCount: Int,
    val excludedCount: Int,
)

enum class SelectionCourseStatusDecision {
    INCLUDE,
    EXCLUDE,
}

/** 供本地导出与缓存使用的 JSON 编解码器。 */
val selectionSchedulePrettyJson: Json = Json {
    prettyPrint = true
    encodeDefaults = true
    explicitNulls = false
    ignoreUnknownKeys = true
}

val selectionScheduleCompactJson: Json = Json {
    encodeDefaults = true
    explicitNulls = false
    ignoreUnknownKeys = true
}

/** 标准 1..7 节次时间映射，与学校课表节次定义保持一致。 */
fun defaultSelectionPeriodTimes(): Map<String, String> = linkedMapOf<String, String>().apply {
    SLOT_TIME_RANGES.forEachIndexed { index, range ->
        put((index + 1).toString(), range)
    }
}

private val FULL_WEEKDAY_LABELS = listOf(
    "星期一",
    "星期二",
    "星期三",
    "星期四",
    "星期五",
    "星期六",
    "星期日",
)

fun selectionWeekdayLabel(dayIndex: Int): String =
    FULL_WEEKDAY_LABELS.getOrNull(dayIndex).orEmpty()

/**
 * 状态过滤规则：
 * - 保留：「置入」「已选中」「选中」「待抽签」等有效状态，并原样保留原始 status 文案；
 * - 默认排除：「未抽中」「没抽中」「未选中」「已退选」「退选」「落选」「已取消」「停开」等失效状态；
 * - 空值兜底：无状态字段（如仅旧课表网格缓存）默认保留，避免误清空有效课程。
 */
fun classifySelectionCourseStatus(rawStatus: String?): SelectionCourseStatusDecision {
    val normalized = rawStatus.orEmpty()
        .trim()
        .replace(Regex("[\\s\\[\\]【】()（）]"), "")
    if (normalized.isEmpty()) return SelectionCourseStatusDecision.INCLUDE
    if (EXCLUDED_STATUS_MARKERS.any { normalized.contains(it, ignoreCase = true) }) {
        return SelectionCourseStatusDecision.EXCLUDE
    }
    if (INCLUDED_STATUS_MARKERS.any { normalized.contains(it, ignoreCase = true) }) {
        return SelectionCourseStatusDecision.INCLUDE
    }
    return SelectionCourseStatusDecision.INCLUDE
}

/**
 * 从富解析快照生成选课课表 JSON。
 * 不校验、不依赖校历是否存在，也不强行推算 YYYY-MM-DD 具体日期。
 */
fun exportSelectionScheduleJson(
    parsed: ParsedSelectionSchedule,
    student: String = "",
    exportedAt: Instant,
    courseTypesByCode: Map<String, CourseType>? = null,
    staggeredSecondSlot: Boolean = false,
    includeDropped: Boolean = false,
    fallbackSemester: String = "",
    fallbackCampus: String = "",
    pretty: Boolean = true,
): SelectionScheduleExportResult {
    val periodTimes = defaultSelectionPeriodTimes()
    var excludedCount = 0
    val includedCourses = mutableListOf<SelectionCourseEntry>()

    parsed.courses.forEach { raw ->
        val decision = classifySelectionCourseStatus(raw.status)
        if (!includeDropped && decision == SelectionCourseStatusDecision.EXCLUDE) {
            excludedCount += 1
            return@forEach
        }
        val normalizedName = raw.name.trim()
        val resolvedCategory = raw.category.trim().ifBlank {
            resolveCategoryFromMap(raw.code, normalizedName, courseTypesByCode)
        }
        val resolvedVenues = raw.venues.map { venue ->
            val normalizedPeriod = normalizePeriodKey(venue.period)
            val normalizedPlace = venue.place.trim().let { if (it.isBlank()) "" else displayCoursePlace(it) }
            val computedSlotTime = resolveVenueTime(normalizedPeriod, venue.place, periodTimes, staggeredSecondSlot)
            val resolvedTime = computedSlotTime.ifBlank { venue.time.trim() }
            SelectionCourseVenue(
                weeks = normalizeSelectionWeeks(venue.weeks),
                weekday = normalizeWeekdayText(venue.weekday),
                period = normalizedPeriod.ifBlank { venue.period.trim() },
                time = resolvedTime,
                place = normalizedPlace,
            )
        }
        includedCourses += raw.copy(
            seq = if (raw.seq > 0) raw.seq else includedCourses.size + 1,
            code = raw.code.trim(),
            section = raw.section.trim(),
            name = normalizedName,
            college = raw.college.trim(),
            teacher = raw.teacher.trim(),
            category = resolvedCategory,
            status = raw.status.trim(),
            courseStatus = raw.courseStatus.trim(),
            seats = raw.seats.trim(),
            hours = raw.hours.trim(),
            credits = roundCredits(raw.credits),
            venues = resolvedVenues,
        )
    }

    val effectiveCredits = parsed.semesterCredits
        ?.takeUnless(SelectionSemesterCredits::isAllZero)
        ?: computeSemesterCredits(includedCourses)
    val effectiveCampus = parsed.campus.trim()
        .ifBlank { fallbackCampus.trim() }
        .ifBlank { inferCampusFromCourses(includedCourses) }

    val payload = SelectionScheduleJsonPayload(
        meta = SelectionScheduleMeta(
            student = student.trim().ifBlank { parsed.student.trim() },
            semester = parsed.semester.trim().ifBlank { fallbackSemester.trim() },
            semesterCredits = effectiveCredits,
            source = parsed.source.trim().ifBlank { SELECTION_SCHEDULE_SOURCE_URL },
            exportedAt = formatBeijingIsoTimestamp(exportedAt),
            campus = effectiveCampus,
        ),
        periodTimes = periodTimes,
        courses = includedCourses,
    )
    val serializer = if (pretty) selectionSchedulePrettyJson else selectionScheduleCompactJson
    return SelectionScheduleExportResult(
        json = serializer.encodeToString(SelectionScheduleJsonPayload.serializer(), payload),
        payload = payload,
        includedCount = includedCourses.size,
        excludedCount = excludedCount,
    )
}

/**
 * 离线兜底导出：当仅存在旧版缓存的选课课表 `List<Course>`（isCurrentSemester=true）
 * 时，依然完全不依赖校历生成结构完整的 JSON 导出文件。
 */
fun exportSelectionScheduleJsonFromCourses(
    courses: List<Course>,
    student: String = "",
    exportedAt: Instant,
    semester: String = "",
    campus: String = "",
    courseTypesByCode: Map<String, CourseType>? = null,
    staggeredSecondSlot: Boolean = false,
    pretty: Boolean = true,
): SelectionScheduleExportResult {
    val selectionOnly = courses.filter { it.isCurrentSemester && it.scheduleEventKind == null }
    val grouped = linkedMapOf<Triple<String, String, String>, MutableList<Course>>()
    selectionOnly.forEach { course ->
        val (code, section) = splitCourseCodeAndSection(course.courseId)
        val name = displayScheduleCourseName(course.courseName).trim()
        val key = Triple(code, section, name)
        grouped.getOrPut(key) { mutableListOf() }.add(course)
    }
    val entries = grouped.entries.mapIndexed { index, (key, items) ->
        val (code, section, name) = key
        val teachers = items.map { it.courseTeacher.trim() }
            .filter { it.isNotBlank() && it != "?" }
            .distinct()
            .joinToString(",")
        val venues = items.map { item ->
            val slotIndex = item.courseLocationIndex / 8
            val dayIndex = item.courseLocationIndex % 8 - 1
            val period = if (slotIndex in SLOT_TIME_RANGES.indices) (slotIndex + 1).toString() else ""
            SelectionCourseVenue(
                weeks = normalizeSelectionWeeks(item.courseTime),
                weekday = selectionWeekdayLabel(dayIndex),
                period = period,
                time = item.classTimeRange(staggeredSecondSlot).orEmpty(),
                place = item.coursePlace.trim().takeUnless { it == "未知" }?.let(::displayCoursePlace).orEmpty(),
            )
        }.distinct()
        SelectionCourseEntry(
            seq = index + 1,
            code = code,
            section = section,
            name = name,
            teacher = teachers,
            category = resolveCategoryFromMap(code, name, courseTypesByCode),
            venues = venues,
        )
    }
    val parsed = ParsedSelectionSchedule(
        student = student,
        semester = semester,
        campus = campus,
        courses = entries,
    )
    return exportSelectionScheduleJson(
        parsed = parsed,
        student = student,
        exportedAt = exportedAt,
        courseTypesByCode = courseTypesByCode,
        staggeredSecondSlot = staggeredSecondSlot,
        fallbackSemester = semester,
        fallbackCampus = campus,
        pretty = pretty,
    )
}

internal fun splitCourseCodeAndSection(rawCourseId: String): Pair<String, String> {
    val trimmed = rawCourseId.trim()
    if (trimmed.isEmpty()) return "" to ""
    val bracketed = Regex("""^([A-Za-z0-9_-]+)\s*[\[(（【]\s*([A-Za-z0-9_-]+)\s*[\])）】]$""")
        .matchEntire(trimmed)
    if (bracketed != null) {
        return bracketed.groupValues[1].trim() to bracketed.groupValues[2].trim()
    }
    val parts = trimmed.split(Regex("\\s+")).filter(String::isNotBlank)
    return if (parts.size >= 2) {
        parts[0] to parts[1].trim('(', ')', '[', ']', '（', '）', '【', '】')
    } else {
        trimmed to ""
    }
}

/** 将 `"第1-16周"` / `"第9-16周"` 统一补齐两位周号为 `"第01-16周"` / `"第09-16周"`；无法识别则原样保留。 */
fun normalizeSelectionWeeks(raw: String): String {
    val compact = raw.filterNot(Char::isWhitespace)
    if (compact.isEmpty() || compact == "未知") return ""
    val prefix = if (compact.startsWith("第")) "第" else ""
    val suffix = if (compact.endsWith("周")) "周" else ""
    val core = compact.removePrefix("第").removeSuffix("周")
    if (core.isEmpty()) return compact
    val segments = core.split(',', '，').mapNotNull { seg ->
        val cleaned = seg.removePrefix("第").removeSuffix("周").trim()
        if (cleaned.isEmpty()) return@mapNotNull null
        val rangeMatch = Regex("""^(\d{1,2})-(\d{1,2})(单|双)?$""").matchEntire(cleaned)
        if (rangeMatch != null) {
            val a = rangeMatch.groupValues[1].padStart(2, '0')
            val b = rangeMatch.groupValues[2].padStart(2, '0')
            val parity = rangeMatch.groupValues[3]
            "$a-$b$parity"
        } else {
            val singleMatch = Regex("""^(\d{1,2})(单|双)?$""").matchEntire(cleaned)
            if (singleMatch != null) {
                "${singleMatch.groupValues[1].padStart(2, '0')}${singleMatch.groupValues[2]}"
            } else {
                return compact
            }
        }
    }
    if (segments.isEmpty()) return compact
    return "${prefix.ifEmpty { "第" }}${segments.joinToString(",")}${suffix.ifEmpty { "周" }}"
}

internal fun normalizeWeekdayText(raw: String): String {
    val cleaned = raw.trim()
    if (cleaned.isEmpty()) return ""
    val token = cleaned
        .removePrefix("星期")
        .removePrefix("周")
        .trim()
    return when (token) {
        "一", "1" -> "星期一"
        "二", "2" -> "星期二"
        "三", "3" -> "星期三"
        "四", "4" -> "星期四"
        "五", "5" -> "星期五"
        "六", "6" -> "星期六"
        "日", "天", "7" -> "星期日"
        else -> cleaned
    }
}

internal fun normalizePeriodKey(raw: String): String {
    val cleaned = raw.trim()
    if (cleaned.isEmpty()) return ""
    val single = Regex("""^第?\s*([1-7])\s*(?:大?节)?$""").matchEntire(cleaned)
    if (single != null) return single.groupValues[1]
    val chinese = Regex("""^第?\s*([一二三四五六七])\s*(?:大?节)?$""").matchEntire(cleaned)
    if (chinese != null) {
        return when (chinese.groupValues[1]) {
            "一" -> "1"
            "二" -> "2"
            "三" -> "3"
            "四" -> "4"
            "五" -> "5"
            "六" -> "6"
            "七" -> "7"
            else -> cleaned
        }
    }
    // 兼容小节编号：1-2 -> 第1大节，3-4 -> 第2大节 ... 13-14 -> 第7大节
    val smallRange = Regex("""^第?\s*(\d{1,2})\s*[-~～]\s*(\d{1,2})\s*小?节?$""").matchEntire(cleaned)
    if (smallRange != null) {
        val start = smallRange.groupValues[1].toIntOrNull()
        val end = smallRange.groupValues[2].toIntOrNull()
        if (start != null && end != null && start in 1..14 && end >= start) {
            val slot = (start + 1) / 2
            if (slot in 1..7) return slot.toString()
        }
    }
    return cleaned
}

internal fun resolveVenueTime(
    periodKey: String,
    rawPlace: String,
    periodTimes: Map<String, String>,
    staggeredSecondSlot: Boolean,
): String {
    val base = periodTimes[periodKey] ?: return ""
    if (staggeredSecondSlot && periodKey == "2" && isStaggeredPlace(rawPlace)) {
        return shiftHmRange(base, STAGGERED_SHIFT_MINUTES)
    }
    return base
}

private fun shiftHmRange(range: String, shiftMinutes: Int): String = range.split('-').joinToString("-") { hm ->
    val parts = hm.trim().split(':')
    if (parts.size != 2) return@joinToString hm
    val h = parts[0].toIntOrNull() ?: return@joinToString hm
    val m = parts[1].toIntOrNull() ?: return@joinToString hm
    val total = h * 60 + m + shiftMinutes
    "${(total / 60).toString().padStart(2, '0')}:${(total % 60).toString().padStart(2, '0')}"
}

private fun resolveCategoryFromMap(
    code: String,
    name: String,
    courseTypesByCode: Map<String, CourseType>?,
): String {
    if (courseTypesByCode == null) return ""
    val direct = code.trim().takeIf(String::isNotBlank)?.let(courseTypesByCode::get)
    val resolved = direct ?: courseTypeForCourseName("$code $name", courseTypesByCode)
    return if (resolved == CourseType.UNKNOWN) "" else resolved.displayName()
}

private fun computeSemesterCredits(courses: List<SelectionCourseEntry>): SelectionSemesterCredits {
    var required = 0.0
    var restricted = 0.0
    var free = 0.0
    courses.forEach { course ->
        if (course.credits <= 0.0) return@forEach
        val cat = course.category
        when {
            "必修" in cat -> required += course.credits
            "限选" in cat -> restricted += course.credits
            "任选" in cat || "公选" in cat || "通识" in cat || "选修" in cat -> free += course.credits
        }
    }
    return SelectionSemesterCredits(
        required = roundCredits(required),
        restrictedElective = roundCredits(restricted),
        freeElective = roundCredits(free),
    )
}

private fun inferCampusFromCourses(courses: List<SelectionCourseEntry>): String {
    val places = courses.flatMap { it.venues }.map { it.place }
    return when {
        places.any { "威海" in it } -> "威海校区"
        places.any { "唐山" in it } -> "唐山研究院"
        places.any { "海淀" in it || "主校区" in it || "东校区" in it || "思源" in it || "逸夫" in it } -> "海淀校区"
        else -> ""
    }
}

private fun formatBeijingIsoTimestamp(instant: Instant): String {
    val local = instant.toLocalDateTime(SchoolTimeZone)
    fun Int.p2() = toString().padStart(2, '0')
    return "${local.date}T${local.hour.p2()}:${local.minute.p2()}:${local.second.p2()}+08:00"
}

private fun roundCredits(value: Double): Double = (value * 100.0).roundToLong() / 100.0

private val EXCLUDED_STATUS_MARKERS = listOf(
    "未抽中",
    "没抽中",
    "未中签",
    "没中签",
    "抽签未中",
    "抽签失败",
    "落选",
    "未选中",
    "没选中",
    "已退选",
    "退选",
    "已退课",
    "退课",
    "已取消",
    "取消",
    "已删除",
    "删除",
    "已停开",
    "停开",
    "未通过",
    "审核不通过",
    "不通过",
    "已淘汰",
    "淘汰",
    "选课失败",
    "失效",
    "无效",
)

private val INCLUDED_STATUS_MARKERS = listOf(
    "置入",
    "系统置入",
    "预置",
    "已选中",
    "选中",
    "已选",
    "待抽签",
    "抽签中",
    "等待抽签",
    "已抽中",
    "中签",
    "审核通过",
    "正常",
)
