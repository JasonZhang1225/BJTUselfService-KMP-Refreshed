package team.bjtuss.bjtuselfservice.shared.data.course

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import com.fleeksoft.ksoup.nodes.Element
import team.bjtuss.bjtuselfservice.shared.domain.calendar.ParsedSelectionSchedule
import team.bjtuss.bjtuselfservice.shared.domain.calendar.SELECTION_SCHEDULE_SOURCE_URL
import team.bjtuss.bjtuselfservice.shared.domain.calendar.SelectionCourseEntry
import team.bjtuss.bjtuselfservice.shared.domain.calendar.SelectionCourseVenue
import team.bjtuss.bjtuselfservice.shared.domain.calendar.SelectionSemesterCredits
import team.bjtuss.bjtuselfservice.shared.domain.calendar.defaultSelectionPeriodTimes
import team.bjtuss.bjtuselfservice.shared.domain.calendar.normalizePeriodKey
import team.bjtuss.bjtuselfservice.shared.domain.calendar.normalizeSelectionWeeks
import team.bjtuss.bjtuselfservice.shared.domain.calendar.normalizeWeekdayText
import team.bjtuss.bjtuselfservice.shared.domain.calendar.resolveVenueTime
import team.bjtuss.bjtuselfservice.shared.domain.calendar.selectionWeekdayLabel
import team.bjtuss.bjtuselfservice.shared.domain.calendar.splitCourseCodeAndSection
import team.bjtuss.bjtuselfservice.shared.domain.course.displayCoursePlace
import team.bjtuss.bjtuselfservice.shared.domain.course.displayScheduleCourseName

/**
 * 解析教务选课课表页（`https://aa.bjtu.edu.cn/course_selection/courseselecttask/schedule/`）的完整结构：
 * - 自适应识别明细列表表（含序号/课程号/课序号/课程名/学院/教师/类别/选课状态/课程状态/容量/学时/学分/时间地点）；
 * - 兼容 7×7 选课课表网格表（含格子内联状态标签如「置入 / 待抽签 / 已选中 / 未抽中」）；
 * - 若页面同时存在明细表与网格表，以明细表为主并用网格表补全缺失的教师或上课时间地点；
 * - 全程不依赖校历，不推算具体日期，且保留全部原始状态供导出阶段按规则过滤。
 */
fun parseSelectionScheduleDocument(
    html: String,
    teachersByCourse: Map<String, String> = emptyMap(),
    sourceUrl: String = SELECTION_SCHEDULE_SOURCE_URL,
): ParsedSelectionSchedule? {
    val doc = Ksoup.parse(html)
    val tables = doc.select("table")
    if (tables.isEmpty()) return null

    val pageMeta = extractPageMeta(doc)
    val detailCourses = mutableListOf<SelectionCourseEntry>()
    val gridCourses = mutableListOf<SelectionCourseEntry>()

    tables.forEach { table ->
        when {
            looksLikeSelectionDetailTable(table) -> detailCourses += parseSelectionDetailTable(table, teachersByCourse)
            looksLikeScheduleGridTable(table) -> gridCourses += parseSelectionGridTable(table, teachersByCourse)
        }
    }

    val mergedCourses = when {
        detailCourses.isNotEmpty() && gridCourses.isNotEmpty() -> mergeDetailAndGridCourses(detailCourses, gridCourses)
        detailCourses.isNotEmpty() -> detailCourses
        gridCourses.isNotEmpty() -> gridCourses
        else -> return null
    }

    return ParsedSelectionSchedule(
        student = pageMeta.student,
        semester = pageMeta.semester,
        campus = pageMeta.campus,
        semesterCredits = pageMeta.semesterCredits,
        source = sourceUrl,
        courses = mergedCourses,
    )
}

private data class PageMetaInfo(
    val student: String,
    val semester: String,
    val campus: String,
    val semesterCredits: SelectionSemesterCredits?,
)

private fun extractPageMeta(doc: Document): PageMetaInfo {
    val headerText = doc.select("h1,h2,h3,h4,.panel-heading,.page-header,.alert,.well,.widget-title,p,span,div.row")
        .asSequence()
        .map { it.ownText().ifBlank { it.text() }.trim() }
        .filter { it.length in 2..200 }
        .distinct()
        .joinToString("\n")
    val fullText = doc.body().text().take(4_000)
    val searchSpace = "$headerText\n$fullText"

    val semester = SEMESTER_REGEX.find(searchSpace)?.value?.trim().orEmpty()
    val campus = CAMPUS_REGEX.find(searchSpace)?.value?.trim().orEmpty()
    val student = STUDENT_REGEX.find(headerText)?.groupValues?.getOrNull(1)?.trim().orEmpty()

    val required = CREDIT_REQUIRED_REGEX.find(searchSpace)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
    val restricted = CREDIT_RESTRICTED_REGEX.find(searchSpace)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
    val free = CREDIT_FREE_REGEX.find(searchSpace)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
    val credits = if (required != null || restricted != null || free != null) {
        SelectionSemesterCredits(
            required = required ?: 0.0,
            restrictedElective = restricted ?: 0.0,
            freeElective = free ?: 0.0,
        )
    } else {
        null
    }
    return PageMetaInfo(student = student, semester = semester, campus = campus, semesterCredits = credits)
}

private fun looksLikeScheduleGridTable(table: Element): Boolean {
    val rows = table.select("tr")
    if (rows.size < 8) return false
    val headerCells = rows[0].select("th,td").map { it.text().trim() }
    val weekdayHits = headerCells.count { text ->
        text.contains("星期") || text.contains("周一") || text.contains("周二") ||
            text in setOf("1", "2", "3", "4", "5", "6", "7")
    }
    return headerCells.size >= 8 && (weekdayHits >= 5 || rows[1].select("td").size >= 8)
}

private fun looksLikeSelectionDetailTable(table: Element): Boolean {
    val rows = table.select("tr")
    if (rows.size < 2) return false
    val headers = extractHeaderTexts(rows)
    if (headers.size < 3) return false
    val matched = headers.count { h ->
        DETAIL_HEADER_KEYWORDS.any { keyword -> h.contains(keyword) }
    }
    // 排除 7×7 星期课表网格
    val isWeekdayGrid = headers.count { it.contains("星期") || it.startsWith("周") } >= 5
    return !isWeekdayGrid && matched >= 2
}

private fun extractHeaderTexts(rows: List<Element>): List<String> {
    val first = rows.firstOrNull()?.select("th,td")?.map { it.text().trim() }.orEmpty()
    if (first.size >= 3) return first
    return rows.getOrNull(1)?.select("th,td")?.map { it.text().trim() }.orEmpty()
}

private data class DetailColumnMap(
    val seq: Int? = null,
    val code: Int? = null,
    val section: Int? = null,
    val name: Int? = null,
    val combinedCourse: Int? = null,
    val college: Int? = null,
    val teacher: Int? = null,
    val category: Int? = null,
    val status: Int? = null,
    val courseStatus: Int? = null,
    val seats: Int? = null,
    val hours: Int? = null,
    val credits: Int? = null,
    val hoursAndCredits: Int? = null,
    val venues: Int? = null,
    val place: Int? = null,
)

private fun mapDetailColumns(headers: List<String>): DetailColumnMap {
    var seq: Int? = null
    var code: Int? = null
    var section: Int? = null
    var name: Int? = null
    var combinedCourse: Int? = null
    var college: Int? = null
    var teacher: Int? = null
    var category: Int? = null
    var status: Int? = null
    var courseStatus: Int? = null
    var seats: Int? = null
    var hours: Int? = null
    var credits: Int? = null
    var hoursAndCredits: Int? = null
    var venues: Int? = null
    var place: Int? = null

    val hasSeparateCodeOrName = headers.any { raw ->
        val h = raw.replace(Regex("\\s+"), "")
        h.contains("课程号") || h.contains("课程代码") || h == "课号" || h == "代码" ||
            h.contains("课程名") || h == "课程名称"
    }

    headers.forEachIndexed { index, rawHeader ->
        val h = rawHeader.replace(Regex("\\s+"), "")
        when {
            seq == null && (h == "序号" || h == "编号" || h == "#") -> seq = index
            code == null && (h.contains("课程号") || h.contains("课程代码") || h == "课号" || h == "代码") -> code = index
            section == null && (h.contains("课序号") || h.contains("教学班") || h == "班号" || (hasSeparateCodeOrName && h == "课堂")) -> section = index
            name == null && (h.contains("课程名") || h == "课程名称") -> name = index
            combinedCourse == null && (h == "课程" || h == "课程信息" || (!hasSeparateCodeOrName && h == "课堂")) -> combinedCourse = index
            college == null && (h.contains("学院") || h.contains("开课单位") || h.contains("院系")) -> college = index
            teacher == null && (h.contains("教师") || h.contains("老师")) -> teacher = index
            category == null && (h.contains("性质") || h.contains("类别") || h.contains("属性") || h.contains("课程类型")) -> category = index
            courseStatus == null && (h.contains("开课状态") || h.contains("课程状态") || h.contains("课堂状态")) -> courseStatus = index
            status == null && (h.contains("选课状态") || h.contains("抽签状态") || h.contains("选课结果") || h == "状态") -> status = index
            seats == null && (h.contains("容量") || h.contains("课余量") || h.contains("余量") || h.contains("已选人数") || h.contains("人数")) -> seats = index
            hoursAndCredits == null && h.contains("学时") && h.contains("学分") -> hoursAndCredits = index
            hours == null && h.contains("学时") -> hours = index
            credits == null && h.contains("学分") -> credits = index
            venues == null && (h.contains("时间") && h.contains("地点") || h.contains("上课时间") || h.contains("时间/地点") || h.contains("安排")) -> venues = index
            place == null && (h.contains("地点") || h.contains("教室")) -> place = index
        }
    }
    return DetailColumnMap(
        seq = seq,
        code = code,
        section = section,
        name = name,
        combinedCourse = combinedCourse,
        college = college,
        teacher = teacher,
        category = category,
        status = status,
        courseStatus = courseStatus,
        seats = seats,
        hours = hours,
        credits = credits,
        hoursAndCredits = hoursAndCredits,
        venues = venues,
        place = place,
    )
}

private fun parseSelectionDetailTable(
    table: Element,
    teachersByCourse: Map<String, String>,
): List<SelectionCourseEntry> {
    val rows = table.select("tr")
    val headerRowIndex = if ((rows.firstOrNull()?.select("th,td")?.size ?: 0) >= 3) 0 else 1
    val headers = rows.getOrNull(headerRowIndex)?.select("th,td")?.map { it.text().trim() }.orEmpty()
    val cols = mapDetailColumns(headers)
    val periodTimes = defaultSelectionPeriodTimes()
    val entries = mutableListOf<SelectionCourseEntry>()

    rows.drop(headerRowIndex + 1).forEach { row ->
        val tds = row.select("td")
        if (tds.size < 3) return@forEach
        fun cell(index: Int?): Element? = index?.let(tds::getOrNull)
        fun text(index: Int?): String = cell(index)?.text()?.trim().orEmpty()

        var code = text(cols.code)
        var section = text(cols.section)
        var name = text(cols.name)
        var college = text(cols.college)

        // 兼容“课程/课堂”单列合并写课程号 + 课程名 + 课序号（及 <span class="text-muted">开课学院</span>）
        if (cols.combinedCourse != null && (name.isBlank() || code.isBlank() || college.isBlank())) {
            val parsed = parseCombinedCourseCell(cell(cols.combinedCourse))
            if (code.isBlank()) code = parsed.code
            if (section.isBlank()) section = parsed.section
            if (name.isBlank()) name = parsed.name
            if (college.isBlank()) college = parsed.college
        }
        // 若“课程号”列带课序号（如 `B101001B (01)`），自动拆开
        if (section.isBlank() && code.isNotBlank()) {
            val (splitCode, splitSection) = splitCourseCodeAndSection(code)
            if (splitSection.isNotBlank()) {
                code = splitCode
                section = splitSection
            }
        }
        name = displayScheduleCourseName(name).trim()
        if (name.isBlank() && code.isBlank()) return@forEach

        val seq = text(cols.seq).toIntOrNull() ?: (entries.size + 1)
        val rawTeacher = text(cols.teacher)
        val teacher = rawTeacher.ifBlank {
            val lookupKey = if (section.isBlank()) name else "$name $section"
            teachersByCourse[lookupKey].orEmpty()
        }
        val venues = parseVenueCell(
            timePlaceCell = cell(cols.venues),
            separatePlaceText = text(cols.place),
            periodTimes = periodTimes,
        )
        val (resolvedHours, resolvedCredits) = parseHoursAndCredits(
            combinedText = text(cols.hoursAndCredits),
            hoursText = text(cols.hours),
            creditsText = text(cols.credits),
        )

        entries += SelectionCourseEntry(
            seq = seq,
            code = code,
            section = section,
            name = name,
            college = college,
            teacher = teacher,
            category = text(cols.category),
            status = text(cols.status),
            courseStatus = text(cols.courseStatus),
            seats = text(cols.seats),
            hours = resolvedHours,
            credits = resolvedCredits,
            venues = venues,
        )
    }
    return entries
}

private data class CombinedCourseCell(
    val code: String = "",
    val section: String = "",
    val name: String = "",
    val college: String = "",
)

private fun parseCombinedCourseCell(cell: Element?): CombinedCourseCell {
    if (cell == null) return CombinedCourseCell()
    val college = cell.selectFirst("span.text-muted")?.text()?.trim().orEmpty()
    // 去掉内嵌的开课学院 span，避免混入课程名或课序号
    val clone = cell.clone()
    clone.select("span.text-muted").remove()
    val lines = clone.html()
        .split(Regex("(?i)<br\\s*/?>"))
        .map { Ksoup.parse(it).text().trim() }
        .filter(String::isNotBlank)
    val joined = lines.joinToString(" ").replace(Regex("\\s+"), " ").trim()

    // 形态 1：`B101001B [01] 数据结构`
    val bracketed = Regex("""^([A-Za-z0-9_-]{4,})\s*[\[(（【]\s*([A-Za-z0-9_-]+)\s*[\])）】]\s*(.+)$""")
        .matchEntire(joined)
    if (bracketed != null) {
        return CombinedCourseCell(
            code = bracketed.groupValues[1].trim(),
            section = bracketed.groupValues[2].trim(),
            name = bracketed.groupValues[3].trim(),
            college = college,
        )
    }
    // 形态 2（北交大选课课表真实 DOM）：`M302001B 数字系统基础 04`
    val trailingSection = Regex("""^([A-Za-z0-9_-]{4,})\s+(.+?)\s+(\d{1,3})$""")
        .matchEntire(joined)
    if (trailingSection != null) {
        return CombinedCourseCell(
            code = trailingSection.groupValues[1].trim(),
            section = trailingSection.groupValues[3].trim(),
            name = trailingSection.groupValues[2].trim(),
            college = college,
        )
    }
    if (lines.size >= 2) {
        val (code, section) = splitCourseCodeAndSection(lines[0])
        return CombinedCourseCell(
            code = code,
            section = section,
            name = lines.drop(1).joinToString(" ").trim(),
            college = college,
        )
    }
    return CombinedCourseCell(name = joined, college = college)
}

private fun parseHoursAndCredits(
    combinedText: String,
    hoursText: String,
    creditsText: String,
): Pair<String, Double> {
    if (combinedText.isNotBlank()) {
        val parts = combinedText.split('/', '／').map(String::trim)
        if (parts.size >= 2) {
            val h = normalizeNumericString(parts[0])
            val c = Regex("""\d+(?:\.\d+)?""").find(parts[1])?.value?.toDoubleOrNull() ?: 0.0
            return h to c
        }
    }
    val h = normalizeNumericString(hoursText)
    val c = Regex("""\d+(?:\.\d+)?""").find(creditsText)?.value?.toDoubleOrNull() ?: 0.0
    return h to c
}

private fun normalizeNumericString(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val num = Regex("""^(\d+)(?:\.0+)?$""").matchEntire(trimmed)
    return num?.groupValues?.get(1) ?: trimmed
}

internal fun parseVenueCell(
    timePlaceCell: Element?,
    separatePlaceText: String,
    periodTimes: Map<String, String>,
): List<SelectionCourseVenue> {
    if (timePlaceCell == null && separatePlaceText.isBlank()) return emptyList()
    val rawLines = if (timePlaceCell != null) {
        val titleText = timePlaceCell.selectFirst("[title]")
            ?.attr("title")
            ?.takeIf { it.isNotBlank() && ('周' in it || '节' in it || "星期" in it) }
        val sourceText = titleText ?: timePlaceCell.html()
            .replace(Regex("(?i)</(?:div|p|li)>"), "\n")
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .let { Ksoup.parse(it).wholeText() }
        sourceText
            .split('\n', ';', '；')
            .map { it.trim().replace(Regex("\\s+"), " ") }
            .filter(String::isNotBlank)
    } else {
        emptyList()
    }
    if (rawLines.isEmpty()) {
        return if (separatePlaceText.isNotBlank()) {
            listOf(SelectionCourseVenue(place = displayCoursePlace(separatePlaceText)))
        } else {
            emptyList()
        }
    }
    val separatePlaces = separatePlaceText
        .split('\n', ';', '；')
        .map(String::trim)
        .filter(String::isNotBlank)

    return rawLines.mapIndexed { idx, line ->
        val weeksMatch = WEEKS_REGEX.find(line)
        val weekdayMatch = WEEKDAY_REGEX.find(line)
        val periodMatch = PERIOD_REGEX.find(line)

        val weeks = weeksMatch?.value?.let(::normalizeSelectionWeeks).orEmpty()
        val weekday = weekdayMatch?.value?.let(::normalizeWeekdayText).orEmpty()
        val period = periodMatch?.value?.let(::normalizePeriodKey).orEmpty()
        var remainder = line
        weeksMatch?.let { remainder = remainder.replace(it.value, " ") }
        weekdayMatch?.let { remainder = remainder.replace(it.value, " ") }
        periodMatch?.let { remainder = remainder.replace(it.value, " ") }
        val inlinePlace = remainder
            .replace(Regex("[()（）\\[\\]【】]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim(' ', ',', '，', '-', '·')
        val rawPlace = separatePlaces.getOrNull(idx)
            ?: separatePlaces.singleOrNull()
            ?: inlinePlace
        val place = rawPlace.takeIf(String::isNotBlank)?.let(::displayCoursePlace).orEmpty()
        val time = resolveVenueTime(period, rawPlace, periodTimes, staggeredSecondSlot = false)
        SelectionCourseVenue(
            weeks = weeks,
            weekday = weekday,
            period = period,
            time = time,
            place = place,
        )
    }.distinct()
}

private fun parseSelectionGridTable(
    table: Element,
    teachersByCourse: Map<String, String>,
): List<SelectionCourseEntry> {
    val rows = table.select("tr").drop(1)
    if (rows.size < 7) return emptyList()
    val periodTimes = defaultSelectionPeriodTimes()
    val grouped = linkedMapOf<Triple<String, String, String>, MutableSelectionGridAccumulator>()

    rows.take(7).forEachIndexed { slotIndex, row ->
        val columns = row.select("td")
        if (columns.size < 8) return@forEachIndexed
        repeat(7) { dayIndex ->
            columns[dayIndex + 1].children().forEach { child ->
                val rawIdAndName = child.selectFirst("span")?.html()
                    ?: child.html()
                val idAndName = rawIdAndName.split(Regex("(?i)<br\\s*/?>"), limit = 2)
                if (idAndName.size < 2) return@forEach
                val rawCourseId = Ksoup.parse(idAndName[0]).text().trim()
                val rawCourseName = Ksoup.parse(idAndName[1]).text().trim()
                if (rawCourseId.isBlank() || rawCourseName.isBlank()) return@forEach

                val (code, section) = splitCourseCodeAndSection(rawCourseId)
                val statusFromBadge = extractInlineStatus(child, rawCourseName)
                val cleanName = stripInlineStatus(displayScheduleCourseName(rawCourseName), statusFromBadge)

                val scheduleInfo = child.selectFirst("div[style^=max-width]")
                val scheduleText = scheduleInfo?.text().orEmpty()
                val rawWeeks = courseWeekText(scheduleText).orEmpty()
                val embeddedTeacher = scheduleInfo?.selectFirst("i")?.text()?.trim().orEmpty()
                val fallbackTeacher = teachersByCourse[if (section.isBlank()) cleanName else "$cleanName $section"].orEmpty()
                val teacher = embeddedTeacher.ifBlank { fallbackTeacher }
                val rawPlace = child.selectFirst("span.text-muted")
                    ?.text()
                    ?.filterNot(Char::isWhitespace)
                    .orEmpty()
                val period = (slotIndex + 1).toString()
                val venue = SelectionCourseVenue(
                    weeks = normalizeSelectionWeeks(rawWeeks),
                    weekday = selectionWeekdayLabel(dayIndex),
                    period = period,
                    time = resolveVenueTime(period, rawPlace, periodTimes, staggeredSecondSlot = false),
                    place = rawPlace.takeIf(String::isNotBlank)?.let(::displayCoursePlace).orEmpty(),
                )

                val key = Triple(code, section, cleanName)
                val acc = grouped.getOrPut(key) {
                    MutableSelectionGridAccumulator(code = code, section = section, name = cleanName)
                }
                if (acc.teacher.isBlank() && teacher.isNotBlank()) acc.teacher = teacher
                if (acc.status.isBlank() && statusFromBadge.isNotBlank()) acc.status = statusFromBadge
                acc.venues += venue
            }
        }
    }

    return grouped.values.mapIndexed { index, acc ->
        SelectionCourseEntry(
            seq = index + 1,
            code = acc.code,
            section = acc.section,
            name = acc.name,
            teacher = acc.teacher,
            status = acc.status,
            venues = acc.venues.distinct(),
        )
    }
}

private class MutableSelectionGridAccumulator(
    val code: String,
    val section: String,
    val name: String,
    var teacher: String = "",
    var status: String = "",
    val venues: MutableList<SelectionCourseVenue> = mutableListOf(),
)

private fun extractInlineStatus(child: Element, courseName: String): String {
    val badgeTexts = child.select(".label, .badge, span[class*=status], span[data-status]")
        .map { it.text().trim() }
        .filter(String::isNotBlank)
    badgeTexts.firstOrNull { token -> KNOWN_STATUS_TOKENS.any { token.contains(it) } }?.let { return it }
    val fullText = "$courseName ${child.text()}"
    return KNOWN_STATUS_TOKENS.firstOrNull { fullText.contains(it) }.orEmpty()
}

private fun stripInlineStatus(name: String, status: String): String {
    if (status.isBlank()) return name.trim()
    return name
        .replace("[$status]", "")
        .replace("【$status】", "")
        .replace("($status)", "")
        .replace("（$status）", "")
        .trim()
}

private fun mergeDetailAndGridCourses(
    detailCourses: List<SelectionCourseEntry>,
    gridCourses: List<SelectionCourseEntry>,
): List<SelectionCourseEntry> {
    val gridByCodeSection = gridCourses.associateBy { it.code to it.section }
    val gridByName = gridCourses.associateBy { it.name }
    return detailCourses.map { detail ->
        val matched = gridByCodeSection[detail.code to detail.section]
            ?: gridByName[detail.name]
        if (matched == null) {
            detail
        } else {
            detail.copy(
                teacher = detail.teacher.ifBlank { matched.teacher },
                status = detail.status.ifBlank { matched.status },
                venues = detail.venues.ifEmpty { matched.venues },
            )
        }
    }
}

private val DETAIL_HEADER_KEYWORDS = listOf(
    "课程号",
    "课程代码",
    "课号",
    "课序号",
    "课堂",
    "课堂状态",
    "课程名",
    "课程属性",
    "选课状态",
    "抽签状态",
    "课程性质",
    "课余量",
    "学分",
    "学时",
    "开课学院",
    "任课教师",
    "上课教师",
    "时间地点",
)

private val KNOWN_STATUS_TOKENS = listOf(
    "未抽中",
    "没抽中",
    "未中签",
    "抽签未中",
    "已退选",
    "已退课",
    "未选中",
    "待抽签",
    "抽签中",
    "已选中",
    "已抽中",
    "系统置入",
    "置入",
    "选中",
    "落选",
    "退选",
)

private val SEMESTER_REGEX = Regex("""20\d{2}-20\d{2}(?:学年第[一二三123]学期|-[123])""")
private val CAMPUS_REGEX = Regex("""(?:海淀(?:西|东|主)?|威海|主|东|西)校区|唐山研究院""")
private val STUDENT_REGEX = Regex("""(?:学生|姓名)[：:]\s*([^\s，,；;]{2,20})""")
private val CREDIT_REQUIRED_REGEX = Regex("""必修(?:课)?(?:学分)?\s*[：:]?\s*(\d+(?:\.\d+)?)""")
private val CREDIT_RESTRICTED_REGEX = Regex("""限选(?:课)?(?:学分)?\s*[：:]?\s*(\d+(?:\.\d+)?)""")
private val CREDIT_FREE_REGEX = Regex("""(?:任选|公选|通识选修)(?:课)?(?:学分)?\s*[：:]?\s*(\d+(?:\.\d+)?)""")

// 表格和网格共用。允许“第1-8,10-16周”和“第1-8周,第10-16周”两种写法。
private const val RANGE = """(?:第\s*)?[0-9]{1,2}(?:\s*[-~～]\s*[0-9]{1,2})?(?:\s*[单双])?"""
private val WEEKS_REGEX = Regex("""(?<![0-9第~～-])$RANGE(?:(?:\s*周)?\s*[,，]\s*$RANGE){0,63}\s*周""")

internal fun courseWeekText(text: String): String? =
    WEEKS_REGEX.find(text)?.value?.filterNot(Char::isWhitespace)

private val WEEKDAY_REGEX = Regex("""(?:星期|周)[一二三四五六日天1-7]""")
private val PERIOD_REGEX = Regex("""第?\s*(?:\d{1,2}\s*[-~～]\s*\d{1,2}\s*小?节|[1-7一二三四五六七]\s*大?节)""")
