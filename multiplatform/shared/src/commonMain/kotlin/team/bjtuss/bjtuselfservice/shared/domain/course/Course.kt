package team.bjtuss.bjtuselfservice.shared.domain.course

data class Course(
    val id: Int = 0,
    val courseId: String,
    val courseName: String,
    val courseTeacher: String,
    val courseLocationIndex: Int,
    val courseTime: String,
    val coursePlace: String,
    val isCurrentSemester: Boolean,
    val scheduleEventKind: String? = null,
    val scheduleEventDate: String? = null,
    val scheduleEventTime: String? = null,
    val eventSlotOffset: Float = 0f,
    val eventSlotHeight: Float = 1f,
    /** 同一实验的所有上课日期；网格时段片段共享相同 id 和日期集合。 */
    val scheduleEventDates: List<String> = emptyList(),
    val scheduleEventTypeLabel: String? = null,
)

/**
 * 学校课表地点按“大地点 → 楼宇 → 教室”返回，大地点也可能是研究院而非“××校区”。
 * 展示和系统日历统一把所有逗号分隔层级倒序；无层级分隔的自由文本保持不变。
 * 原始 Course 始终保存服务器顺序，因此该函数只在展示/导出边界调用一次。
 */
fun displayCoursePlace(value: String): String {
    val parts = value.split(Regex("[,，]"))
        .map(String::trim)
        .filter(String::isNotBlank)
    if (parts.size < 2) return value.trim()
    return parts.reversed().joinToString("-")
}

/**
 * 课表周网格卡片用的短地点：剥离“海淀主校区 / 楼宇”长前缀，优先保留教室号（如 SY101、SX305、9201）。
 * 跳过“- / — / 无”等占位段；纯 1–3 位数字教室号带上楼宇名避免歧义。
 */
fun displayShortCoursePlace(value: String): String {
    val parts = value.split(Regex("[,，]"))
        .map(String::trim)
        .filter { it.isNotBlank() && it != "-" && it != "—" && it != "无" }
    if (parts.isEmpty()) return ""
    val room = parts.last()
    Regex("""^([A-Za-z]+[0-9]+[A-Za-z]?)\s*[-—－](?![0-9])""").find(room)?.let { return it.groupValues[1] }
    if (parts.size == 1) return room
    return if (room.length <= 3 && room.all(Char::isDigit)) {
        "${parts[parts.lastIndex - 1]}$room"
    } else {
        room
    }
}

/**
 * 解析 Android v1.7.0 使用的周次文本，例如“第1-3周,第5周”。
 * 任意一段格式不合法时整条记录返回空集合，与原实现一致。
 */
fun parseCourseWeeks(courseTime: String): List<Int> {
    // 允许跨学期编号和重复段，先校验边界再展开，避免错误的区间耗尽内存。
    if (courseTime.length > 1024) return emptyList()
    val weeks = mutableListOf<Int>()
    for (segment in courseTime.filterNot(Char::isWhitespace).split(',', '，')) {
        val match = weekSegment.matchEntire(segment) ?: return emptyList()
        val start = match.groupValues[1].toInt()
        val end = match.groupValues[2].toIntOrNull() ?: start
        if (start < 1 || end < start || weeks.size + (end - start + 1) > 256) return emptyList()
        val parity = match.groupValues[3]
        for (week in start..end) {
            if (parity.isEmpty() || week % 2 == (if (parity == "单") 1 else 0)) weeks += week
        }
    }
    return weeks
}

private val weekSegment = Regex("""第?([0-9]{1,2})(?:[-~～]([0-9]{1,2}))?([单双]?)周?""")

/** 周次 0 表示“全部”，否则只保留包含该教学周的课程。 */
fun coursesForWeek(courses: List<Course>, week: Int): List<Course> = if (week == 0) {
    courses
} else {
    courses.filter { week in parseCourseWeeks(it.courseTime) }
}

/** Only remove a literal undergraduate marker at the very end of the display name. */
fun displayScheduleCourseName(value: String): String {
    val suffix = listOf("[本]", "（本）", "(本)", "【本】").firstOrNull(value::endsWith)
        ?: return value
    return value.removeSuffix(suffix).trimEnd()
}

fun Course.displayTitleWithTeacher(): String =
    listOf(displayScheduleCourseName(courseName), courseTeacher.trim())
        .filter(String::isNotBlank).joinToString(" - ")

/** 兼容旧的单日事件与考试；多日期实验只有一个身份。 */
val Course.eventDates: List<String>
    get() = scheduleEventDates.ifEmpty { listOfNotNull(scheduleEventDate) }

fun Course.eventDatesLabel(): String = eventDates.joinToString("、")
