package team.bjtuss.bjtuselfservice.shared.data.course

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import team.bjtuss.bjtuselfservice.shared.data.homework.parseStrictJsonObject
import team.bjtuss.bjtuselfservice.shared.data.homework.string
import team.bjtuss.bjtuselfservice.shared.domain.course.Course

/**
 * 与当前 KMP 课表/校历一致：春季学期后半段可能继续编号到第 30 周。
 * 超出此范围才当作未取到当前周；不能把学期末的续编周截断后回退成第 1 周。
 */
internal val TEACHING_WEEK_RANGE = 1..30

enum class CourseScheduleParseFailure {
    TABLE_MISSING,
    MALFORMED_GRID,
}

sealed interface TeacherTableParseResult {
    data class Success(val teachersByCourse: Map<String, String>) : TeacherTableParseResult
    data class Failure(val reason: CourseScheduleParseFailure) : TeacherTableParseResult
}

sealed interface CourseScheduleTableParseResult {
    data class Success(val courses: List<Course>) : CourseScheduleTableParseResult
    data class Failure(val reason: CourseScheduleParseFailure) : CourseScheduleTableParseResult
}

fun parseTeacherTable(html: String): TeacherTableParseResult {
    val table = Ksoup.parse(html).selectFirst("table")
        ?: return TeacherTableParseResult.Failure(CourseScheduleParseFailure.TABLE_MISSING)
    val rows = table.select("tr")
    if (rows.size < 2) {
        return TeacherTableParseResult.Failure(CourseScheduleParseFailure.MALFORMED_GRID)
    }
    val teachers = linkedMapOf<String, String>()
    rows.drop(2).forEach { row ->
        val columns = row.select("td")
        if (columns.size >= 2) {
            val rawName = columns[0].text().trim()
            val teacher = columns[1].text().trim()
            if (rawName.isNotBlank() && teacher.isNotBlank()) {
                val parts = rawName.split(Regex("\\s+")).filter(String::isNotBlank)
                val key = if (parts.size == 3) parts.take(2).joinToString(" ") else rawName
                teachers[key] = teacher
            }
        }
    }
    return TeacherTableParseResult.Success(teachers)
}

/**
 * 解析 v1.7.0 的 7 节次 × 7 天表格。历史字段 isCurrentSemester=true 实际表示“选课课表”。
 *
 * @param isSelectionSchedule 输出 [Course.isCurrentSemester] 标记（true = 选课课表）。
 * @param useSelectionCellLayout 单元格 HTML 布局：`courseselecttask/schedule/` 把课号与课名包在
 *   首个 `<span>` 内，而 `stuschedule/`（含按 `?xnxq=` 切到下学期的回退页）直接放在外层 `<div>` 内。
 */
fun parseCourseScheduleTable(
    html: String,
    isSelectionSchedule: Boolean,
    teachersByCourse: Map<String, String>,
    useSelectionCellLayout: Boolean = isSelectionSchedule,
): CourseScheduleTableParseResult {
    val tables = Ksoup.parse(html).select("table")
    val table = tables.firstOrNull(::isScheduleGridTable)
        ?: tables.firstOrNull()
        ?: return CourseScheduleTableParseResult.Failure(CourseScheduleParseFailure.TABLE_MISSING)
    val rows = table.select("tr").drop(1)
    if (rows.size < 7) {
        return CourseScheduleTableParseResult.Failure(CourseScheduleParseFailure.MALFORMED_GRID)
    }

    val courses = mutableListOf<Course>()
    rows.take(7).forEachIndexed { slotIndex, row ->
        val columns = row.select("td")
        if (columns.size < 8) {
            return CourseScheduleTableParseResult.Failure(CourseScheduleParseFailure.MALFORMED_GRID)
        }
        repeat(7) { dayIndex ->
            val locationIndex = slotIndex * 8 + dayIndex + 1
            columns[dayIndex + 1].children().forEach { child ->
                parseCourseChild(
                    child = child,
                    locationIndex = locationIndex,
                    isSelectionSchedule = isSelectionSchedule,
                    useSelectionCellLayout = useSelectionCellLayout,
                    teachersByCourse = teachersByCourse,
                )?.let(courses::add)
            }
        }
    }
    return CourseScheduleTableParseResult.Success(courses)
}

/**
 * 选课轮次结束后，教务 `courseselecttask/schedule/` 仍返回 HTTP 200，但不渲染任何 `<table>`，
 * 仅在主体显示「选课课表已关闭：请耐心等待~」。该状态属于正常季节性关闭，不能按页面结构变化报错。
 * 页面常带导航/页头等布局 `<table>`，不能因为存在无关 table 就否定文本判定。
 */
fun isSelectionScheduleClosedPage(html: String): Boolean {
    val doc = Ksoup.parse(html)
    val text = doc.body().text()
    if (text.isBlank()) return false
    if (EXPLICIT_SELECTION_CLOSED_PHRASES.any { text.contains(it) }) return true
    return text.contains("选课课表") && SELECTION_CLOSED_STATE_TOKENS.any { text.contains(it) }
}

/**
 * 从 `stuschedule/` 页头学期下拉（`.widget-header`）提取紧随当前学期之后的下一学期 `xnxq` 参数
 * （如当前 `2026-2027-1 学期` → 下一学期 `2026-2027-2-2`）。
 * 找不到下一学期或参数不符合安全格式时返回 null，绝不返回当前或历史学期。
 */
fun parseNextSemesterScheduleXnxq(currentScheduleHtml: String): String? {
    val doc = Ksoup.parse(currentScheduleHtml)
    val header = doc.selectFirst(".widget-header") ?: doc.body()
    val activeLabel = header.selectFirst("button")
        ?.text()
        ?.let { SEMESTER_LABEL_REGEX.find(it)?.value }
        ?: header.selectFirst(".widget-title")
            ?.ownText()
            ?.let { SEMESTER_LABEL_REGEX.find(it)?.value }
        ?: return null
    val expectedNext = nextAcademicSemesterLabel(activeLabel) ?: return null
    val candidates = header.select("a[href]")
    for (link in candidates) {
        val href = link.attr("href").trim()
        val xnxq = XNXQ_QUERY_REGEX.find(href)?.groupValues?.getOrNull(1) ?: continue
        if (!SAFE_XNXQ_VALUE_REGEX.matches(xnxq)) continue
        if (xnxq == expectedNext || xnxq.startsWith("$expectedNext-")) {
            return xnxq
        }
    }
    return null
}

private fun isScheduleGridTable(table: Element): Boolean {
    val rows = table.select("tr")
    if (rows.size < 8) return false
    val headerCells = rows[0].select("th,td").map { it.text().trim() }
    val weekdayHits = headerCells.count { text ->
        text.contains("星期") || text.contains("周一") || text.contains("周二") ||
            text.contains("周三") || text.contains("周四") || text.contains("周五") ||
            text.contains("周六") || text.contains("周日") || text.contains("周天") ||
            text in setOf("1", "2", "3", "4", "5", "6", "7")
    }
    if (headerCells.size < 8 || weekdayHits < 5) return false
    return rows.drop(1).take(7).all { it.select("td").size >= 8 }
}

private fun nextAcademicSemesterLabel(label: String): String? {
    val match = SEMESTER_LABEL_REGEX.matchEntire(label) ?: return null
    val firstYear = match.groupValues[1].toIntOrNull() ?: return null
    val secondYear = match.groupValues[2].toIntOrNull() ?: return null
    return when (match.groupValues[3]) {
        "1" -> "$firstYear-$secondYear-2"
        "2" -> "$secondYear-${secondYear + 1}-1"
        else -> null
    }
}

private val EXPLICIT_SELECTION_CLOSED_PHRASES = listOf(
    "选课课表已关闭",
    "选课已关闭",
    "暂未开放选课",
    "选课未开放",
    "未开放选课",
)

private val SELECTION_CLOSED_STATE_TOKENS = listOf(
    "已关闭",
    "暂未开放",
    "未开放",
    "未开启",
    "尚未开放",
    "暂停开放",
)

private val SEMESTER_LABEL_REGEX = Regex("""(\d{4})-(\d{4})-([12])""")
private val XNXQ_QUERY_REGEX = Regex("""(?:^|[?&])xnxq=([^&#]+)""")
private val SAFE_XNXQ_VALUE_REGEX = Regex("""\d{4}-\d{4}-[12](?:-[A-Za-z0-9_]+)?""")

fun parseCurrentWeekFromUrl(url: String): Int =
    Regex("(?:[?&])zc=(\\d+)")
        .find(url)
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()
        ?.takeIf { it in TEACHING_WEEK_RANGE }
        ?: 0

/**
 * 原 1.7.0 `NetworkRepository.loadCurrentWeek`：智慧教学 `getTimeList` 的 `weekCode`。
 * 字段可能是字符串或数字；解析失败返回 0，由调用方回退到教室页 `zc`。
 */
fun parseCurrentWeekFromTimeList(body: String): Int {
    val root = parseStrictJsonObject(body) ?: return 0
    val raw = root.string("weekCode") ?: root.string("week_code")
    return raw?.toIntOrNull()?.takeIf { it in TEACHING_WEEK_RANGE } ?: 0
}

private fun parseCourseChild(
    child: Element,
    locationIndex: Int,
    isSelectionSchedule: Boolean,
    useSelectionCellLayout: Boolean,
    teachersByCourse: Map<String, String>,
): Course? {
    val rawIdAndName = if (useSelectionCellLayout) {
        child.selectFirst("span")?.html().orEmpty()
    } else {
        child.html()
    }
    val idAndName = rawIdAndName.split(Regex("(?i)<br\\s*/?>"), limit = 2)
    if (idAndName.size < 2) return null
    val courseId = Ksoup.parse(idAndName[0]).text().trim()
    val courseName = if (useSelectionCellLayout) {
        Ksoup.parse(idAndName[1]).text().trim()
    } else {
        Ksoup.parse(idAndName[1]).selectFirst("span")?.text()?.trim().orEmpty()
    }
    if (courseId.isBlank() || courseName.isBlank()) return null

    val scheduleInfo = child.selectFirst("div[style^=max-width]")
    val scheduleText = scheduleInfo?.text().orEmpty()
    val courseTime = if ('周' in scheduleText) {
        (scheduleText.substringBefore('周') + "周").filterNot(Char::isWhitespace)
    } else {
        "未知"
    }
    val embeddedTeacher = scheduleInfo?.selectFirst("i")?.text()?.trim().orEmpty()
    val teacher = embeddedTeacher.ifBlank {
        teachersByCourse[teacherLookupKey(courseName, courseId)].orEmpty().ifBlank { "?" }
    }
    val place = child.selectFirst("span.text-muted")
        ?.text()
        ?.filterNot(Char::isWhitespace)
        ?.ifBlank { "未知" }
        ?: "未知"

    return Course(
        courseId = courseId,
        courseName = courseName,
        courseTeacher = teacher,
        courseLocationIndex = locationIndex,
        courseTime = courseTime,
        coursePlace = place,
        isCurrentSemester = isSelectionSchedule,
    )
}

private fun teacherLookupKey(courseName: String, courseId: String): String {
    val name = courseName.substringBefore(' ')
    val section = courseId.split(Regex("\\s+"))
        .getOrNull(1)
        ?.drop(1)
        ?.take(2)
        .orEmpty()
    return if (section.isBlank()) name else "$name $section"
}
