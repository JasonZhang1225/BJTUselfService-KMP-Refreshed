package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 首页空闲文案：7 桶判定优先级、48h 卡与纯空态分流、占位符替换、
 * Shuffle Bag 无连续重复，以及同桶刷新不跳句。
 */
class HomeIdleQuotesTest {
    private val friday = LocalDate(2026, 10, 30)
    private val thursday = LocalDate(2026, 10, 29)
    private val saturday = LocalDate(2026, 10, 31)
    private val sunday = LocalDate(2026, 11, 1)
    private val monday = LocalDate(2026, 11, 2)

    @Test fun lateNightWinsBeforeAnyFinishedOrFreeBucket() {
        assertEquals(HomeIdleBucket.LATE_NIGHT, homeIdleBucket(friday, 23 * 60, courseCount = 4, allCoursesEnded = true))
        assertEquals(HomeIdleBucket.LATE_NIGHT, homeIdleBucket(friday, 4 * 60 + 59, courseCount = 0, allCoursesEnded = true))
        // 05:00 起回到普通分桶；周五无课时是工作日全天无课。
        assertEquals(HomeIdleBucket.FREE_WEEKDAY, homeIdleBucket(friday, 5 * 60, courseCount = 0, allCoursesEnded = true))
    }

    @Test fun fridayFinishedRequiresFridayCoursesThatHaveEnded() {
        assertEquals(
            HomeIdleBucket.FRIDAY_FINISHED,
            homeIdleBucket(friday, 16 * 60, courseCount = 3, allCoursesEnded = true),
        )
        assertNull(homeIdleBucket(friday, 16 * 60, courseCount = 3, allCoursesEnded = false))
        assertEquals(
            HomeIdleBucket.FREE_WEEKDAY,
            homeIdleBucket(friday, 16 * 60, courseCount = 0, allCoursesEnded = true),
        )
    }

    @Test fun nonFridayDaysSplitByCourseCountAndWeekendOnlyWhenFree() {
        assertEquals(
            HomeIdleBucket.FINISHED_HEAVY_DAY,
            homeIdleBucket(thursday, 18 * 60, courseCount = 4, allCoursesEnded = true),
        )
        assertEquals(
            HomeIdleBucket.FINISHED_TODAY,
            homeIdleBucket(thursday, 18 * 60, courseCount = 3, allCoursesEnded = true),
        )
        // 周末有课日也按节数收工，不因周末身份直接落到 FREE_WEEKEND。
        assertEquals(
            HomeIdleBucket.FINISHED_HEAVY_DAY,
            homeIdleBucket(saturday, 18 * 60, courseCount = 4, allCoursesEnded = true),
        )
        assertEquals(
            HomeIdleBucket.FINISHED_TODAY,
            homeIdleBucket(sunday, 18 * 60, courseCount = 2, allCoursesEnded = true),
        )
        assertEquals(
            HomeIdleBucket.FREE_WEEKEND,
            homeIdleBucket(saturday, 18 * 60, courseCount = 0, allCoursesEnded = true),
        )
        assertEquals(
            HomeIdleBucket.FREE_WEEKDAY,
            homeIdleBucket(monday, 18 * 60, courseCount = 0, allCoursesEnded = true),
        )
    }

    @Test fun followUpCoursesNeverGetAnEmptyBucket() {
        assertNull(
            homeIdleBucket(
                thursday,
                10 * 60,
                courseCount = 4,
                allCoursesEnded = false,
                hasFollowUpCourses = true,
            ),
        )
    }

    @Test fun deadlineCardAlwaysUsesUrgentBucketAndKeepsCourseFactsInSecondaryLine() {
        val scene = homeIdleSceneForDeadline(
            day = friday,
            courseCount = 3,
            ddlCount = 2,
            factBucket = HomeIdleBucket.FRIDAY_FINISHED,
            hasFollowUpCourses = false,
        )
        assertEquals(HomeIdleBucket.URGENT_DDL, scene.bucket)
        assertEquals("本周课程已全部结束（今日 3 节）", scene.secondaryText)
        assertEquals(2, scene.ddlCount)

        val lateNight = homeIdleSceneForDeadline(
            day = friday,
            courseCount = 1,
            ddlCount = 4,
            factBucket = HomeIdleBucket.LATE_NIGHT,
            hasFollowUpCourses = false,
        )
        assertEquals(HomeIdleBucket.URGENT_DDL, lateNight.bucket)
        assertEquals("夜深了，早点休息吧，今天没课了", lateNight.secondaryText)

        // 有后续课程时 48h 卡仍显示，但副行不再声称课已上完。
        val withUpcoming = homeIdleSceneForDeadline(
            day = thursday,
            courseCount = 2,
            ddlCount = 1,
            factBucket = null,
            hasFollowUpCourses = true,
        )
        assertEquals(HomeIdleBucket.URGENT_DDL, withUpcoming.bucket)
        assertEquals("点小花换一句", withUpcoming.secondaryText)
    }

    @Test fun emptyBannerUsesTheUniqueBucketAndItsFactLine() {
        val free = homeIdleSceneForEmpty(monday, 15 * 60, courseCount = 0, allCoursesEnded = true)!!
        assertEquals(HomeIdleBucket.FREE_WEEKDAY, free.bucket)
        assertEquals("今天全天无课", free.secondaryText)

        val finished = homeIdleSceneForEmpty(thursday, 18 * 60, courseCount = 3, allCoursesEnded = true)!!
        assertEquals(HomeIdleBucket.FINISHED_TODAY, finished.bucket)
        assertEquals("今日 3 节课已全部结束", finished.secondaryText)

        val heavy = homeIdleSceneForEmpty(saturday, 18 * 60, courseCount = 5, allCoursesEnded = true)!!
        assertEquals(HomeIdleBucket.FINISHED_HEAVY_DAY, heavy.bucket)
        assertEquals("今日 5 节课已全部结束", heavy.secondaryText)

        assertNull(homeIdleSceneForEmpty(thursday, 10 * 60, courseCount = 2, allCoursesEnded = false))
    }

    @Test fun placeholdersAreReplacedForBothNumbers() {
        assertEquals(
            "还有 2 项，今天 3 节",
            renderHomeIdleQuote("还有 {ddlCount} 项，今天 {count} 节", courseCount = 3, ddlCount = 2),
        )
        HomeIdleBucket.entries.forEach { bucket ->
            HomeIdleQuotePools.forBucket(bucket).forEach { template ->
                val text = renderHomeIdleQuote(template, courseCount = 5, ddlCount = 2)
                assertFalse("{" in text, "${bucket.name}: $text")
            }
        }
    }

    @Test fun shuffleBagNeverRepeatsWithinARoundAndAvoidsJoiningDuplicates() {
        val templates = (1..7).map(Int::toString)
        val bag = HomeIdleQuoteBag(templates, Random(42))
        var previousRoundLast: String? = null
        repeat(8) {
            val round = List(templates.size) { bag.nextTemplate() }
            assertEquals(templates.toSet(), round.toSet(), "一轮应覆盖全部句子且不重复")
            if (previousRoundLast != null) {
                assertNotEquals(previousRoundLast, round.first(), "新一轮首句不能等于上一轮末句")
            }
            previousRoundLast = round.last()
        }
    }

    @Test fun everyRealBucketUsesADuplicateFreeShuffleBag() {
        HomeIdleBucket.entries.forEach { bucket ->
            val templates = HomeIdleQuotePools.forBucket(bucket)
            assertTrue(templates.isNotEmpty(), bucket.name)
            val bag = HomeIdleQuoteBag(templates, Random(bucket.ordinal + 3))
            val first = List(templates.size) { bag.nextTemplate() }
            assertEquals(templates.toSet(), first.toSet(), bucket.name)
            assertNotEquals(first.last(), bag.nextTemplate(), bucket.name)
        }
    }

    @Test fun sameBucketRefreshKeepsTheSentenceAndOnlyUpdatesNumbers() {
        val deck = HomeIdleQuoteDeck(Random(7))
        val scene = HomeIdleScene(
            bucket = HomeIdleBucket.URGENT_DDL,
            day = friday,
            courseCount = 2,
            ddlCount = 3,
            secondaryText = "今日 2 节课已全部结束",
        )
        deck.settle(scene)
        val template = deck.currentTemplate()

        val refreshed = deck.settle(scene.copy(courseCount = 5, ddlCount = 4, secondaryText = "今日 5 节课已全部结束"))
        assertEquals(template, deck.currentTemplate(), "同桶刷新不得换句")
        assertEquals(renderHomeIdleQuote(template, courseCount = 5, ddlCount = 4), refreshed)
    }

    @Test fun bucketChangeDayChangeAndTapAdvancePickNewSentences() {
        val deck = HomeIdleQuoteDeck(Random(9))
        val thursdayScene = HomeIdleScene(
            bucket = HomeIdleBucket.FINISHED_TODAY,
            day = thursday,
            courseCount = 3,
            ddlCount = 0,
            secondaryText = "今日 3 节课已全部结束",
        )
        val first = deck.settle(thursdayScene)
        assertTrue(first in HomeIdleQuotePools.finishedToday.map { renderHomeIdleQuote(it, 3, 0) })

        val bucketChanged = deck.settle(thursdayScene.copy(bucket = HomeIdleBucket.FREE_WEEKDAY, courseCount = 0))
        val freeTemplates = HomeIdleQuotePools.freeWeekday.map { renderHomeIdleQuote(it, 0, 0) }
        assertTrue(bucketChanged in freeTemplates)

        val previous = deck.currentTemplate()
        val nextDay = deck.settle(
            thursdayScene.copy(
                bucket = HomeIdleBucket.FREE_WEEKDAY,
                day = thursday.plus(1, DateTimeUnit.DAY),
                courseCount = 0,
            ),
        )
        assertNotEquals(previous, deck.currentTemplate(), "跨天必须换句")
        assertTrue(nextDay in freeTemplates)

        val beforeTap = deck.currentTemplate()
        val tapped = deck.advance(
            thursdayScene.copy(bucket = HomeIdleBucket.FREE_WEEKDAY, day = thursday.plus(1, DateTimeUnit.DAY), courseCount = 0),
        )
        assertNotEquals(beforeTap, deck.currentTemplate(), "点按必须顺次取下一条")
        assertTrue(tapped in freeTemplates)
    }

    @Test fun morphingShapesAreSymmetricPositiveAndDistinct() {
        FlowerShapes.forEach { shape ->
            val radii = flowerRadii(shape)
            assertEquals(144, radii.size)
            for (index in radii.indices) {
                assertTrue(radii[index].isFinite() && radii[index] in 0.5f..1.5f, "${shape.name}[$index]")
                val mirror = (radii.size - index) % radii.size
                assertEquals(radii[index], radii[mirror], 1e-4f, "${shape.name}[$index]")
            }
        }
        assertFalse(flowerRadii(FlowerShape.FIVE_PETAL).contentEquals(flowerRadii(FlowerShape.CLOVER)))
        assertFalse(flowerRadii(FlowerShape.COOKIE).contentEquals(flowerRadii(FlowerShape.SOFT_STAR)))
    }
}
