package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.feature.theme.SemanticRole
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.contrastRatio
import team.bjtuss.bjtuselfservice.shared.feature.theme.pendingBadgeColors
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeAgenda
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeAgendaDay
import team.bjtuss.bjtuselfservice.shared.domain.home.buildHomeAgenda
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework

/**
 * Wave D 第二批 · 首页周历舒适留白与事件懒化：
 * 卡片内距、日期格列宽、周投影缓存、事件稳定键与分组位置都由这些纯函数决定。
 */
class HomeWeekAgendaLayoutTest {
    private val zone = TimeZone.of("Asia/Shanghai")
    private val today = LocalDate(2026, 12, 3)

    @Test fun weekCardUsesSixteenDpHorizontalAndFourteenDpVerticalPadding() {
        assertEquals(16.dp, HomeAgendaCardHorizontalPadding)
        assertEquals(14.dp, HomeAgendaCardVerticalPadding)
    }

    @Test fun weekIsAlwaysOneRowOfSevenOnRealPhones() {
        // 主流手机（360–430.dp）减去页面 16.dp 与卡片 16.dp 后可用 296–358.dp，
        // 一律必须单排 7 天，绝不能折成「一二三四 / 五六日」两排。
        for (available in listOf(296.dp, 320.dp, 326.dp, 340.dp, 358.dp)) {
            assertEquals(7, agendaColumnCount(available), "可用宽度 $available 必须单排 7 列")
        }
        assertEquals(7, agendaColumnCount(AgendaSixColumnFallbackWidth))
        // 只有极端超窄窗口（< 260.dp）才允许 4 列兜底。
        assertEquals(4, agendaColumnCount(AgendaSixColumnFallbackWidth - 1.dp))
    }

    @Test fun dayCellWidthSplitsTheMeasuredRowEvenly() {
        val sevenColumns = agendaDayCellWidth(48.dp * 7 + 2.dp * 6, 7)
        assertEquals(48.dp, sevenColumns)
        // 390 宽手机：页面 16 + 卡片 16 之后剩 326，(326 - 6*2)/7 ≈ 44.86.dp，单格仍 ≥ 40.dp 可读可点。
        val phoneCell = agendaDayCellWidth(326.dp, 7)
        assertEquals(44.857143f, phoneCell.value, 0.01f)
        assertTrue(phoneCell >= 40.dp, "390.dp 手机上单格仍要有 40.dp 以上")
        assertEquals(0.dp, agendaDayCellWidth(0.dp, 7))
    }

    @Test fun completedOnlyDayCentersTheCheckInsteadOfPushingItRight() {
        // 只有已完成、没有待完成时，绿勾必须严格居中：上一版把 70% 红条的宽度也算进整体，
        // 绿勾被推到最右边，真机上明显漂在圆点上方半格的位置。
        val width = 200
        val checkWidth = 32
        val gap = 4
        val centered = agendaMarksPlacement(width, capsuleWidth = null, checkWidth = checkWidth, gap = gap)
        assertEquals((width - checkWidth) / 2, centered.checkX)
        assertEquals((width - checkWidth) / 2, centered.capsuleX)
        assertEquals(centered.checkX * 2 + checkWidth, width, "绿勾中心 X 必须等于日期格中心 X")

        // 红条与绿勾并存时，绿勾接在红条右侧，整体居中。
        val capsuleWidth = (width * 0.7f).toInt()
        val both = agendaMarksPlacement(width, capsuleWidth = capsuleWidth, checkWidth = checkWidth, gap = gap)
        val groupWidth = capsuleWidth + gap + checkWidth
        assertEquals((width - groupWidth) / 2, both.capsuleX)
        assertEquals(both.capsuleX + capsuleWidth + gap, both.checkX)

        // 只有红条时红条自己居中。
        val barOnly = agendaMarksPlacement(width, capsuleWidth = capsuleWidth, checkWidth = 0, gap = gap)
        assertEquals((width - capsuleWidth) / 2, barOnly.capsuleX)
    }

    @Test fun weekProjectionBuildsEachWeekOnceAndKeepsCapacityBounded() {
        var builds = 0
        val projection = HomeWeekProjection(capacity = 2) { weekStartDate ->
            builds += 1
            HomeAgenda(days = weekDays(weekStartDate, 0), dueSoonHomework = emptyList())
        }
        val monday = LocalDate(2026, 11, 30)
        val first = projection.agendaFor(monday)
        assertSame(first, projection.agendaFor(monday), "同一周不应重复构建")
        assertEquals(1, builds)

        val next = projection.agendaFor(monday.plusDays(7))
        val afterNext = projection.agendaFor(monday.plusDays(14))
        assertEquals(3, builds)
        assertEquals(2, projection.size, "缓存只保留当前周与邻周")
        // 淘汰最久未用的那一周，最近用过的仍在缓存里。
        assertSame(afterNext, projection.agendaFor(monday.plusDays(14)))
        assertEquals(3, builds)
        assertSame(next, projection.agendaFor(monday.plusDays(7)))
    }

    @Test fun denseDaySplitsIntoStableUniqueLazyKeysWithConnectedPositions() {
        val due = (1..30).map { index ->
            Homework(
                id = index, upId = index, idSnId = null, score = "", userId = 0, courseId = index,
                courseName = "示例课程 $index", title = "第 $index 章 · 作业", content = "",
                createDate = "", endTime = "2026-12-03 23:59", openDate = "", status = 0,
                submitCount = 0, allCount = 1, subStatus = "未提交", scoreId = 0, homeworkType = 2,
            )
        }
        val day = HomeAgendaDay(date = today, homeworkStarting = emptyList(), homeworkDue = due, exams = emptyList())
        val entries = homeDayEntries(
            day = day,
            timeZone = zone,
            completion = HomeAgendaCompletion(),
            schedule = HomeSchedulePresentation(),
            openHomework = {}, openExams = {}, openPhyVlab = {}, openManual = {}, openCourse = {},
        )
        assertEquals(30, entries.size)
        assertEquals(30, entries.map { it.key }.toSet().size, "事件键必须唯一")
        // 重算一次仍是同一组键：日程刷新不会把整组项换成新键。
        val rebuilt = homeDayEntries(
            day = day,
            timeZone = zone,
            completion = HomeAgendaCompletion(),
            schedule = HomeSchedulePresentation(),
            openHomework = {}, openExams = {}, openPhyVlab = {}, openManual = {}, openCourse = {},
        )
        assertEquals(entries.map { it.key }, rebuilt.map { it.key })
        assertEquals(12.dp, entries.first().gap, "日期标题到首条事件留 12.dp")
        assertTrue(entries.drop(1).all { it.gap == 2.dp }, "组内只有 2.dp 连接缝隙")
        assertEquals(GroupedCardPositionFixture.first, entries.first().position.toFixture())
        assertEquals(GroupedCardPositionFixture.last, entries.last().position.toFixture())
        assertTrue(entries.drop(1).dropLast(1).all { it.position.toFixture() == GroupedCardPositionFixture.middle })
    }

    @Test fun courseAndLabGroupsFollowTheEventGroupAndKeepTheirOwnKeys() {
        val monday = LocalDate(2026, 11, 30)
        val course = Course(
            courseId = "C1", courseName = "线性代数", courseTeacher = "示例教师", courseLocationIndex = 9,
            courseTime = "第1-16周", coursePlace = "思源楼101", isCurrentSemester = false,
        )

        val agenda = buildHomeAgenda(
            homework = emptyList(), exams = emptyList(), today = monday,
            now = LocalDateTime(2026, 11, 30, 8, 0), timeZone = zone,
        ).withCourses(
            HomeSchedulePresentation(courses = listOf(course), today = monday, currentWeek = 14),
            zone,
        )
        val day = agenda.days.first { it.date == monday }
        val entries = homeDayEntries(
            day = day,
            timeZone = zone,
            completion = HomeAgendaCompletion(),
            schedule = HomeSchedulePresentation(courses = listOf(course), today = monday, currentWeek = 14),
            openHomework = {}, openExams = {}, openPhyVlab = {}, openManual = {}, openCourse = {},
        )
        val header = entries.firstOrNull { it.kind == HomeDayEntryKind.GROUP_HEADER }
        assertNotNull(header, "有当天课表时必须出现分组标题")
        assertEquals("当天课表", header!!.header)
        val courseEntry = entries.last()
        assertEquals(HomeDayEntryKind.EVENT, courseEntry.kind)
        assertTrue(courseEntry.key.startsWith("COURSE@"), "课程项按种类 + 日期 + 业务 id 建键：${courseEntry.key}")
        assertTrue(courseEntry.key.endsWith("course-C1"))
    }

    @Test fun emptyDayStillOccupiesOneStableEntry() {
        val day = HomeAgendaDay(date = today, homeworkStarting = emptyList(), homeworkDue = emptyList(), exams = emptyList())
        val entries = homeDayEntries(
            day = day,
            timeZone = zone,
            completion = HomeAgendaCompletion(),
            schedule = HomeSchedulePresentation(),
            openHomework = {}, openExams = {}, openPhyVlab = {}, openManual = {}, openCourse = {},
        )
        assertEquals(1, entries.size)
        assertEquals(HomeDayEntryKind.EMPTY, entries.single().kind)
        assertTrue(entries.single().key == "home-day-empty@$today")
    }

    @Test fun pendingBadgeTextCapsAtNinetyNinePlus() {
        assertEquals("1", formatAgendaPendingCount(1))
        assertEquals("3", formatAgendaPendingCount(3))
        assertEquals("99", formatAgendaPendingCount(99))
        assertEquals("99+", formatAgendaPendingCount(100))
        assertEquals("99+", formatAgendaPendingCount(240))
    }

    @Test fun pendingBadgeKeepsHighContrastWhiteTextAcrossLightAndDarkCellSurfaces() {
        val light = lightColorScheme()
        val dark = darkColorScheme()
        val surfaces = listOf(
            light.contentCard,
            light.secondaryContainer,
            light.primaryContainer,
            dark.contentCard,
            dark.secondaryContainer,
            dark.primaryContainer,
        )
        for (bg in surfaces) {
            val mark = SemanticRole.DEADLINE.toneOn(bg).mark
            val badge = pendingBadgeColors(bg, mark)
            val textContrast = contrastRatio(badge.content, badge.fill)
            assertTrue(
                textContrast >= 4.5,
                "待完成数字胶囊白字对比度不足 ($textContrast) on bg=$bg fill=${badge.fill}",
            )
            if (contrastRatio(badge.fill, bg) < 3.0) {
                assertNotNull(badge.border, "低背景对比度时应附带提亮描边：bg=$bg")
            }
        }
    }

    private fun weekDays(monday: LocalDate, events: Int): List<HomeAgendaDay> =
        (0..6).map { offset -> HomeAgendaDay(monday.plusDays(offset), emptyList(), emptyList(), emptyList()) }

    private fun LocalDate.plusDays(days: Int): LocalDate = this.plus(days, DateTimeUnit.DAY)

    private enum class GroupedCardPositionFixture { first, middle, last, single }

    private fun team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition.toFixture() = when (this) {
        team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition.FIRST -> GroupedCardPositionFixture.first
        team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition.MIDDLE -> GroupedCardPositionFixture.middle
        team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition.LAST -> GroupedCardPositionFixture.last
        team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition.SINGLE -> GroupedCardPositionFixture.single
    }
}
