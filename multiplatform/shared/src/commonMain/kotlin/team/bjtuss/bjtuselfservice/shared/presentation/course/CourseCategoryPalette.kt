package team.bjtuss.bjtuselfservice.shared.presentation.course

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.course.displayScheduleCourseName
import team.bjtuss.bjtuselfservice.shared.domain.grade.CourseType
import team.bjtuss.bjtuselfservice.shared.domain.grade.courseTypeForCourseName

internal enum class CourseColorMode {
    /** 按课程名分色：同一门课一周内固定同色，不同课程尽量互不撞色。 */
    BY_COURSE,
    /** 按课程类别分色：必修/限选/任选/体育/未知/实验/考试。 */
    BY_CATEGORY,
}

internal data class CourseCategoryColors(
    val container: Color,
    val onContainer: Color,
    /** 描边用色：半透明的 onContainer，浅深色下都能看清。 */
    val border: Color = onContainer.copy(alpha = 0.55f),
    /** 卡片左侧强调色条 / 进行中描边用色。 */
    val accent: Color = onContainer,
)

/**
 * 课程配色的唯一来源：按课程性质（必修/限选/任选/体育/未知）与特殊安排（实验/考试）分类，
 * 课程表色块、首页卡片与日程、iOS 小组件都从这里取色，不再按课程名哈希。
 *
 * [widgetKind] 写进小组件快照，Swift 侧按它查同一张表（CourseScheduleWidget/WeekCourseWidget.swift）。
 */
enum class CourseColorCategory(val widgetKind: String) {
    REQUIRED("required"),
    LIMITED("limited"),
    ELECTIVE("elective"),
    PHYSICAL_EDUCATION("pe"),
    UNKNOWN("unknown"),
    LAB("lab"),
    EXAM("exam"),
}

/**
 * 一类课程的色值（0xRRGGBB）。container/content 是课程表色块的底色与文字/描边色，
 * 浅色深色各一套；accent 是色条、图标、进行中描边用的强调色，两种主题下都够醒目。
 */
internal data class CourseCategoryTones(
    val lightContainer: Long,
    val lightContent: Long,
    val darkContainer: Long,
    val darkContent: Long,
    val accent: Long,
    val darkAccent: Long = accent,
)

/**
 * 按课程名分色用的 10 组莫奈柔和协调色盘（浅/深色均满足正文 ≥ 4.5:1 对比度）。
 * 集中维护于此，不散落在业务页面。
 */
internal val CourseDistinctTones: List<CourseCategoryTones> = listOf(
    // 海风蓝
    CourseCategoryTones(0xDCEBFA, 0x16467A, 0x19324D, 0xB8D9FC, 0x2E7AD1, 0x5FA0EB),
    // 珊瑚桃
    CourseCategoryTones(0xFCE2E0, 0x8A2721, 0x4A211F, 0xFABEB9, 0xDC5A52, 0xEC7A72),
    // 薄荷青
    CourseCategoryTones(0xD5F2EC, 0x0F645B, 0x153B37, 0x9FE3D8, 0x1B9E8F, 0x42BFB0),
    // 薰衣草
    CourseCategoryTones(0xE7E2FC, 0x3E2F8A, 0x29244D, 0xCEC5FA, 0x6B57D1, 0x907EE8),
    // 琥珀杏
    CourseCategoryTones(0xFDEBD2, 0x854A0E, 0x452D14, 0xF9CFA0, 0xD68224, 0xE89F48),
    // 蔷薇粉
    CourseCategoryTones(0xFADCEB, 0x8B285C, 0x471F35, 0xF5B8D9, 0xCE4D8F, 0xE272AC),
    // 青柠绿
    CourseCategoryTones(0xDFF3D8, 0x2B611E, 0x1F3B19, 0xB6E3A8, 0x4FA33C, 0x72C25F),
    // 晴空靛
    CourseCategoryTones(0xD8F0FA, 0x135975, 0x153545, 0xA9DCF2, 0x2491BD, 0x4DB3DB),
    // 紫罗兰
    CourseCategoryTones(0xF0DFFA, 0x632A87, 0x381E4A, 0xE1BFFA, 0x9A52C7, 0xB877E0),
    // 暖陶橘
    CourseCategoryTones(0xFCE4D6, 0x8C3D16, 0x472617, 0xFAC3A5, 0xDA6E38, 0xEB8D5D),
)

internal fun courseColorIdentityKey(course: Course): String =
    displayScheduleCourseName(course.courseName.trim()).trim().ifBlank { course.courseId.trim() }

/**
 * 为整学期课程生成稳定、尽量无撞色的色板索引映射（按规范化课名排序分配，切换周次不漂色）。
 */
internal fun buildCourseColorSlotMap(courses: List<Course>): Map<String, Int> {
    val keys = courses
        .filter { it.scheduleEventKind == null }
        .map(::courseColorIdentityKey)
        .filter(String::isNotBlank)
        .distinct()
        .sorted()
    return keys.withIndex().associate { (index, key) -> key to (index % CourseDistinctTones.size) }
}

private fun tonesToColors(tones: CourseCategoryTones, dark: Boolean): CourseCategoryColors =
    if (dark) {
        CourseCategoryColors(
            container = rgb(tones.darkContainer),
            onContainer = rgb(tones.darkContent),
            accent = rgb(tones.darkAccent),
        )
    } else {
        CourseCategoryColors(
            container = rgb(tones.lightContainer),
            onContainer = rgb(tones.lightContent),
            accent = rgb(tones.accent),
        )
    }

@Composable
internal fun courseDistinctColors(
    course: Course,
    colorSlots: Map<String, Int>,
): CourseCategoryColors {
    when (course.scheduleEventKind) {
        "physicslab", "phydemo" -> return courseCategoryColors(CourseColorCategory.LAB)
        "exam" -> return courseCategoryColors(CourseColorCategory.EXAM)
    }
    val key = courseColorIdentityKey(course)
    val slot = colorSlots[key] ?: (key.hashCode().and(0x7fffffff) % CourseDistinctTones.size)
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return tonesToColors(CourseDistinctTones[slot], dark)
}

internal val CourseColorCategory.tones: CourseCategoryTones
    get() = when (this) {
        CourseColorCategory.REQUIRED -> CourseCategoryTones(0xF6D2D0, 0x7D1F1A, 0x4A1F1D, 0xF2B9B4, 0xD9574E)
        // 限选用玫红，和必修的砖红分开；成绩页也用这一份。
        CourseColorCategory.LIMITED -> CourseCategoryTones(0xF4D7E6, 0x9C3F70, 0x48243A, 0xF0B2D2, 0xC9558A)
        CourseColorCategory.ELECTIVE -> CourseCategoryTones(0xDCE4FC, 0x2F4DB5, 0x223065, 0xC3CDFA, 0x4F6FD8)
        // 体育用青绿：深浅两套都由 accent 0x16A4A4 推出。
        CourseColorCategory.PHYSICAL_EDUCATION -> CourseCategoryTones(0xD3F0EE, 0x0E6B69, 0x163B3B, 0x9EDDD9, 0x16A4A4)
        CourseColorCategory.UNKNOWN -> CourseCategoryTones(0xE7E7E9, 0x5F6368, 0x333438, 0xC6C7CB, 0x7D828A)
        CourseColorCategory.LAB -> CourseCategoryTones(0xEADBFA, 0x64368E, 0x3B2858, 0xDEC6F6, 0x9B6BCF)
        CourseColorCategory.EXAM -> CourseCategoryTones(0xFFE6C8, 0xAF641C, 0x3D2A12, 0xEAA04B, 0xE0952F)
    }

internal fun CourseType.colorCategory(): CourseColorCategory = when (this) {
    CourseType.REQUIRED -> CourseColorCategory.REQUIRED
    CourseType.LIMITED -> CourseColorCategory.LIMITED
    CourseType.ELECTIVE -> CourseColorCategory.ELECTIVE
    CourseType.PHYSICAL_EDUCATION -> CourseColorCategory.PHYSICAL_EDUCATION
    CourseType.UNKNOWN -> CourseColorCategory.UNKNOWN
}

/** 课程或日程事件属于哪一类：实验/考试按事件种类，普通课程按培养方案里的课程性质。 */
internal fun courseColorCategory(course: Course, courseTypesByCode: Map<String, CourseType>?): CourseColorCategory =
    when (course.scheduleEventKind) {
        "physicslab", "phydemo" -> CourseColorCategory.LAB
        "exam" -> CourseColorCategory.EXAM
        else -> courseTypesByCode?.let { courseTypeForCourseName(course.courseId, it).colorCategory() }
            ?: CourseColorCategory.UNKNOWN
    }

private fun rgb(value: Long): Color = Color(0xFF000000 or value)

/** 课程表色块同款底色与文字色，随当前主题深浅切换。 */
@Composable
internal fun courseCategoryColors(category: CourseColorCategory): CourseCategoryColors {
    val tones = category.tones
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return tonesToColors(tones, dark)
}

/** 色条、图标、进行中描边用的强调色。 */
internal fun courseCategoryAccent(category: CourseColorCategory): Color = rgb(category.tones.accent)

/**
 * 成绩页的课程性质配色，与课程表、首页、小组件同取 [courseCategoryColors]，不另设色值。
 */
@Composable
internal fun courseTypeColors(type: CourseType): CourseCategoryColors = courseCategoryColors(type.colorCategory())
