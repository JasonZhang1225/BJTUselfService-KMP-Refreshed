package team.bjtuss.bjtuselfservice.shared.feature.course

import kotlinx.datetime.LocalDate
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.OccupancyWeekDate
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.course.eventDates
import team.bjtuss.bjtuselfservice.shared.domain.exam.ExamSchedule
import team.bjtuss.bjtuselfservice.shared.feature.phydemo.PhysicsDemoBooking
import team.bjtuss.bjtuselfservice.shared.feature.physicslab.PhysicsLab

class ScheduleEventMergeTest {
    private val weeks = listOf(
        OccupancyWeekDate(11, "11/23", "11/29", LocalDate(2026, 11, 23)),
        OccupancyWeekDate(18, "1/11", "1/17", LocalDate(2027, 1, 11)),
    )

    private fun assertClose(expected: Float, actual: Float, message: String = "") {
        assertTrue(abs(expected - actual) < 0.001f, "$message expected=$expected actual=$actual")
    }

    @Test fun examSpanningTwoSlotsMergesIntoSingleContinuousBlock() {
        val exams = listOf(
            ExamSchedule(
                examType = "期末",
                courseName = "大学物理（示例）",
                examTimeAndPlace = "2027-01-11 09:00-11:00 逸夫教学楼 YF101",
                examStatus = "",
                detail = "",
            ),
        )
        val fragments = scheduleEventCourses(exams, emptyList(), weeks)
        assertEquals(2, fragments.size)

        val blocks = buildDayColumnBlocks(fragments.groupBy(Course::courseLocationIndex), day = 0, showClocks = false, staggered = false)
        assertEquals(1, blocks.size)
        val block = blocks.single()
        assertTrue(block.isMergedEvent)
        assertEquals(0, block.startSlot)
        assertEquals(1, block.endSlot)
        assertClose(60f / 110f, block.startOffsetFraction, "startOffset")
        assertClose(50f / 110f, block.endFraction, "endFraction")
        assertEquals("09:00-11:00", block.course.scheduleEventTime)
        assertEquals(listOf("2027-01-11"), block.course.eventDates)
        assertClose(0f, block.course.eventSlotOffset, "normalized offset")
        assertClose(1f, block.course.eventSlotHeight, "normalized height")
    }

    @Test fun examOverhangingIntoNextSlotMergesInsteadOfTinySliver() {
        val exams = listOf(
            ExamSchedule(
                examType = "期末",
                courseName = "数据结构（示例）",
                examTimeAndPlace = "2027-01-14 14:00-16:30 思源西楼 SX403",
                examStatus = "",
                detail = "",
            ),
        )
        val fragments = scheduleEventCourses(exams, emptyList(), weeks)
        assertEquals(2, fragments.size)

        val blocks = buildDayColumnBlocks(fragments.groupBy(Course::courseLocationIndex), day = 3, showClocks = false, staggered = false)
        assertEquals(1, blocks.size)
        val block = blocks.single()
        assertTrue(block.isMergedEvent)
        assertEquals(3, block.startSlot)
        assertEquals(4, block.endSlot)
        assertClose(0f, block.startOffsetFraction)
        assertClose(10f / 110f, block.endFraction)
    }

    @Test fun physicsLabsAcrossTwoSlotsMergeEvenAcrossStaggerGapAndShowClocks() {
        val labs = listOf(
            PhysicsLab(LocalDate(2026, 11, 26), 4, "声源定位的GPS模拟", "7312A", "示例教师", 1), // 13:00-16:20 (slots 2..3)
            PhysicsLab(LocalDate(2026, 11, 24), 6, "光电效应实验", "7305", "示例教师", 1), // 10:10-12:40 (slots 1..2, crosses staggerGap)
            PhysicsLab(LocalDate(2026, 11, 25), 5, "近代物理综合", "7310", "示例教师", 1), // 17:40-21:00 (slots 4..5)
            PhysicsLab(LocalDate(2026, 11, 27), 3, "光纤传输实验", "7308", "示例教师", 1), // 19:10-21:40 (slots 5..6)
        )
        val fragments = scheduleEventCourses(emptyList(), labs, weeks)
        val byLoc = fragments.groupBy(Course::courseLocationIndex)
        val slotH = 100f
        val gap = 8f
        val slotTop: (Int) -> Float = { s -> s * slotH + if (s > 1) gap else 0f }

        val thu = buildDayColumnBlocks(byLoc, day = 3, showClocks = true, staggered = true).single()
        assertTrue(thu.isMergedEvent)
        assertEquals(2, thu.startSlot)
        assertEquals(3, thu.endSlot)
        assertClose(50f / 110f, thu.startOffsetFraction)
        assertClose(1f, thu.endFraction)
        assertEquals("13:00-16:20", thu.course.scheduleEventTime)

        val tue = buildDayColumnBlocks(byLoc, day = 1, showClocks = false, staggered = true).single()
        assertEquals(1, tue.startSlot)
        assertEquals(2, tue.endSlot)
        assertClose(slotH, tue.topPx(slotTop, slotH, gap))
        assertClose(2f * slotH + gap + (30f / 110f) * slotH, tue.bottomPx(slotTop, slotH, gap))

        val wed = buildDayColumnBlocks(byLoc, day = 2, showClocks = false, staggered = false).single()
        assertEquals(4, wed.startSlot)
        assertEquals(5, wed.endSlot)
        assertClose(80f / 110f, wed.startOffsetFraction)
        assertClose(1f, wed.endFraction)

        val fri = buildDayColumnBlocks(byLoc, day = 4, showClocks = false, staggered = false).single()
        assertEquals(5, fri.startSlot)
        assertEquals(6, fri.endSlot)
        assertClose(10f / 110f, fri.startOffsetFraction)
        assertClose(40f / 50f, fri.endFraction)
    }

    @Test fun mergedLabAndOverlappingCourseSitSideBySideWithoutCuttingEither() {
        val lab = PhysicsLab(LocalDate(2026, 11, 26), 4, "声源定位的GPS模拟", "7312A", "示例教师", 1)
        val labFrags = scheduleEventCourses(emptyList(), listOf(lab), weeks)
        val ordinary = Course(10, "CS101", "示例课程", "教师甲", 3 * 8 + 4, "第11周", "SX305", false)
        val byLoc = (labFrags + ordinary).groupBy(Course::courseLocationIndex)
        val slotH = 100f
        val slotTop: (Int) -> Float = { it * slotH }

        val blocks = buildDayColumnBlocks(byLoc, day = 3, showClocks = false, staggered = false)
        assertEquals(2, blocks.size)

        for (compact in listOf(false, true)) {
            val placements = assignDayBlockPlacements(blocks, compact, slotTop, slotH, 0f)
            assertEquals(2, placements.size)
            assertTrue(placements.all { it.widthFraction == 0.5f && it.groupCourses.size == 1 })
            val labPlacement = placements.single { it.course.scheduleEventKind == "physicslab" }
            assertTrue(labPlacement.isMergedEvent)
            assertClose(2f * slotH + (50f / 110f) * slotH, labPlacement.topPx)
            assertClose(4f * slotH, labPlacement.bottomPx)
            val ordinaryPlacement = placements.single { it.course.scheduleEventKind == null }
            assertClose(3f * slotH, ordinaryPlacement.topPx)
            assertClose(4f * slotH, ordinaryPlacement.bottomPx)
        }
    }

    @Test fun compactSingleSlotCollisionsKeepVerticalSplitAndBadgeSemantics() {
        val c1 = Course(1, "A", "课程甲", "甲", 1, "第1周", "SX101", false)
        val c2 = Course(2, "B", "课程乙", "乙", 1, "第2周", "SX102", false)
        val c3 = Course(3, "C", "课程丙", "丙", 1, "第3周", "SX103", false)
        val slotH = 100f
        val slotTop: (Int) -> Float = { it * slotH }

        val two = assignDayBlockPlacements(
            buildDayColumnBlocks(mapOf(1 to listOf(c1, c2)), day = 0, showClocks = false, staggered = false),
            compact = true, slotTop, slotH, 0f,
        )
        assertEquals(2, two.size)
        assertTrue(two.all { it.xFraction == 0f && it.widthFraction == 1f })
        assertClose(0f, two[0].topPx)
        assertClose(50f, two[0].bottomPx)
        assertClose(50f, two[1].topPx)
        assertClose(100f, two[1].bottomPx)

        val three = assignDayBlockPlacements(
            buildDayColumnBlocks(mapOf(1 to listOf(c1, c2, c3)), day = 0, showClocks = false, staggered = false),
            compact = true, slotTop, slotH, 0f,
        )
        assertEquals(1, three.size)
        assertEquals(3, three.single().groupCourses.size)
    }

    @Test fun compactMultiSlotOverviewCapsAtTwoLanesAndPreservesOverflow() {
        val lab = PhysicsLab(LocalDate(2026, 11, 26), 4, "声源定位", "7312A", "教师", 1)
        val exam = ExamSchedule(
            examType = "期末",
            courseName = "示例考试",
            examTimeAndPlace = "2026-11-26 14:00-16:30 YF101",
            examStatus = "",
            detail = "",
        )
        val ordinary = Course(5, "C5", "普通课", "教师", 3 * 8 + 4, "第11周", "SX101", false)
        val demo = PhysicsDemoBooking("光学", LocalDate(2026, 11, 26), 3, teacher = "助教") // 12:20-14:00
        val all = scheduleEventCourses(listOf(exam), listOf(lab), weeks, listOf(demo)) + ordinary
        val slotH = 100f
        val slotTop: (Int) -> Float = { it * slotH }
        val blocks = buildDayColumnBlocks(all.groupBy(Course::courseLocationIndex), day = 3, showClocks = false, staggered = false)

        val compact = assignDayBlockPlacements(blocks, compact = true, slotTop, slotH, 0f)
        assertTrue(compact.all { it.widthFraction >= 0.5f })
        assertEquals(4, compact.flatMap { it.groupCourses }.map { it.id }.distinct().size)
        assertTrue(compact.any { it.course.scheduleEventKind == "physicslab" && it.isMergedEvent })
        assertTrue(compact.any { it.course.scheduleEventKind == "exam" && it.isMergedEvent })

        val wide = assignDayBlockPlacements(blocks, compact = false, slotTop, slotH, 0f)
        assertTrue(wide.all { it.groupCourses.size == 1 })
        assertEquals(4, wide.size)
    }

    @Test fun partialSingleSlotEventUsesSideBySideLanesOnCompact() {
        val ordinary = Course(1, "C1", "普通课", "甲", 2 * 8 + 1, "第11周", "SX101", false)
        val partialLab = Course(-2, "lab-2", "半节实验", "乙", 2 * 8 + 1, "第11周", "7312A", false,
            scheduleEventKind = "physicslab", scheduleEventDate = "2026-11-23", scheduleEventTime = "13:00-14:00",
            eventSlotOffset = 50f / 110f, eventSlotHeight = 60f / 110f)
        val slotH = 110f
        val slotTop: (Int) -> Float = { it * slotH }
        val blocks = buildDayColumnBlocks(mapOf(2 * 8 + 1 to listOf(ordinary, partialLab)), day = 0, showClocks = false, staggered = false)
        val placements = assignDayBlockPlacements(blocks, compact = true, slotTop, slotH, 0f)
        assertEquals(2, placements.size)
        assertTrue(placements.all { it.widthFraction == 0.5f })
        val lab = placements.single { it.course.scheduleEventKind == "physicslab" }
        assertClose(2f * slotH + 50f, lab.topPx)
        assertClose(3f * slotH, lab.bottomPx)
    }

    @Test fun nonContiguousEventFragmentsDoNotMergeAcrossAnEmptySlot() {
        val frag0 = Course(-9, "exam-9", "测试考试", "", 1, "第11周", "YF101", false, "exam", "2026-11-23", "08:00-09:50", 0f, 1f)
        val frag2 = frag0.copy(courseLocationIndex = 2 * 8 + 1)
        val blocks = buildDayColumnBlocks(
            mapOf(1 to listOf(frag0), 17 to listOf(frag2)),
            day = 0, showClocks = false, staggered = false,
        )
        assertEquals(2, blocks.size)
        assertFalse(blocks.any { it.isMergedEvent })
    }
}
