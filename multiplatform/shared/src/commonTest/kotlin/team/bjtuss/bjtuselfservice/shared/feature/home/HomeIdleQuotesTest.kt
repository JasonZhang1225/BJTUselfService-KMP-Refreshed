package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlinx.datetime.DateTimeUnit
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeNowSession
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

    @Test fun builtinClassBucketsProvideEightToTenValidShortLinesWithoutPlaceholders() {
        val classBuckets = listOf(
            HomeIdleBucket.IN_CLASS,
            HomeIdleBucket.UPCOMING_SOON,
            HomeIdleBucket.UPCOMING_LATER,
        )
        classBuckets.forEach { bucket ->
            val lines = HomeIdleQuotePools.forBucket(bucket)
            assertTrue(lines.size in 8..10, "${bucket.name}: ${lines.size}")
            lines.forEach { line ->
                assertTrue(flowerQuoteDisplayLength(line) <= 18, "${bucket.name}: $line")
                assertFalse("{" in line || "}" in line, "${bucket.name}: $line")
                assertEquals(sanitizeFlowerQuoteLine(line, bucket), line)
            }
        }
        val rushWords = listOf("快出门", "马上上课", "要迟到了", "冲去教室", "赶", "迟到", "快")
        HomeIdleQuotePools.upcomingLater.forEach { line ->
            rushWords.forEach { word ->
                assertFalse(word in line, "UPCOMING_LATER 不得出现催促词「$word」：$line")
            }
        }
    }

    @Test fun uniqueFlowerHostArbitrationMatrixNeverShowsTwoHostsAtAllSixTiers() {
        fun assertSingleHost(result: HomeFlowerArbitration) {
            assertEquals(
                1,
                listOf(result.showOnClassCard, result.showOnDeadlineCard, result.showOnEmptyBanner).count { it },
                "同屏必须恰好一个宿主：$result",
            )
        }

        // 1. 正在上课（即使同时有 48h DDL 和第二节课）→ 顶部课程卡 IN_CLASS。
        val tier1 = arbitrateHomeFlowerHost(
            hasClassCard = true,
            hasOngoingClass = true,
            minutesUntilClass = 15,
            hasDeadlineCard = true,
        )
        assertEquals(HomeFlowerHost.CLASS_CARD, tier1.host)
        assertEquals(HomeIdleBucket.IN_CLASS, tier1.bucket)
        assertTrue(tier1.showOnClassCard)
        assertFalse(tier1.showOnDeadlineCard)
        assertFalse(tier1.showOnEmptyBanner)

        // 2. 距开课 ≤ 60 分钟（正好 60 分钟仍算即将上课）→ 顶部课程卡 UPCOMING_SOON，48h 让位。
        val tier2 = arbitrateHomeFlowerHost(
            hasClassCard = true,
            hasOngoingClass = false,
            minutesUntilClass = 60,
            hasDeadlineCard = true,
        )
        assertEquals(HomeFlowerHost.CLASS_CARD, tier2.host)
        assertEquals(HomeIdleBucket.UPCOMING_SOON, tier2.bucket)
        assertTrue(tier2.showOnClassCard)
        assertFalse(tier2.showOnDeadlineCard)

        // 3. 61 分钟（> 60）且有 48h DDL → 课程卡让渡给 48h 卡 URGENT_DDL。
        val tier3Boundary = arbitrateHomeFlowerHost(
            hasClassCard = true,
            hasOngoingClass = false,
            minutesUntilClass = 61,
            hasDeadlineCard = true,
        )
        assertEquals(HomeFlowerHost.DEADLINE_CARD, tier3Boundary.host)
        assertEquals(HomeIdleBucket.URGENT_DDL, tier3Boundary.bucket)
        assertFalse(tier3Boundary.showOnClassCard)
        assertTrue(tier3Boundary.showOnDeadlineCard)

        val tier3EightHours = arbitrateHomeFlowerHost(
            hasClassCard = true,
            hasOngoingClass = false,
            minutesUntilClass = 8 * 60,
            hasDeadlineCard = true,
        )
        assertEquals(HomeFlowerHost.DEADLINE_CARD, tier3EightHours.host)
        assertEquals(HomeIdleBucket.URGENT_DDL, tier3EightHours.bucket)

        // 4. 61 分钟 / 8 小时且无 48h DDL → 顶部课程卡 UPCOMING_LATER。
        val tier4Boundary = arbitrateHomeFlowerHost(
            hasClassCard = true,
            hasOngoingClass = false,
            minutesUntilClass = 61,
            hasDeadlineCard = false,
        )
        assertEquals(HomeFlowerHost.CLASS_CARD, tier4Boundary.host)
        assertEquals(HomeIdleBucket.UPCOMING_LATER, tier4Boundary.bucket)
        val tier4EightHours = arbitrateHomeFlowerHost(
            hasClassCard = true,
            hasOngoingClass = false,
            minutesUntilClass = 8 * 60,
            hasDeadlineCard = false,
        )
        assertEquals(HomeFlowerHost.CLASS_CARD, tier4EightHours.host)
        assertEquals(HomeIdleBucket.UPCOMING_LATER, tier4EightHours.bucket)

        // 5. 今日无后续课且有 48h 作业 → 48h 卡 URGENT_DDL + 课表空态副行。
        val tier5 = arbitrateHomeFlowerHost(
            hasClassCard = false,
            hasOngoingClass = false,
            minutesUntilClass = null,
            hasDeadlineCard = true,
        )
        assertEquals(HomeFlowerHost.DEADLINE_CARD, tier5.host)
        assertEquals(HomeIdleBucket.URGENT_DDL, tier5.bucket)
        assertTrue(tier5.showOnDeadlineCard)

        // 6. 今日无课且无 48h 作业 → 纯空态横幅。
        val tier6 = arbitrateHomeFlowerHost(
            hasClassCard = false,
            hasOngoingClass = false,
            minutesUntilClass = null,
            hasDeadlineCard = false,
        )
        assertEquals(HomeFlowerHost.EMPTY_BANNER, tier6.host)
        assertNull(tier6.bucket)
        assertTrue(tier6.showOnEmptyBanner)

        listOf(
            tier1,
            tier2,
            tier3Boundary,
            tier3EightHours,
            tier4Boundary,
            tier4EightHours,
            tier5,
            tier6,
        ).forEach(::assertSingleHost)
    }

    @Test fun classCardSceneUsesFirstPrimaryCardAndSplitsUpcomingAtSixtyMinutes() {
        val ongoing = HomeNowSession(
            course = Course(
                courseId = "physics",
                courseName = "大学物理",
                courseTeacher = "闫君",
                courseLocationIndex = 3,
                courseTime = "第14周",
                coursePlace = "海淀主校区,思源西楼,SX305",
                isCurrentSemester = false,
            ),
            timeRange = "08:00–09:50",
            startMinutes = 8 * 60,
            endMinutes = 9 * 60 + 50,
            ongoing = true,
            isLab = false,
        )
        val upcoming = ongoing.copy(
            timeRange = "10:10–12:00",
            startMinutes = 10 * 60 + 10,
            endMinutes = 12 * 60,
            ongoing = false,
        )
        val day = LocalDate(2026, 12, 9)
        assertEquals(
            HomeIdleBucket.IN_CLASS,
            homeIdleSceneForClassCard(day, listOf(ongoing, upcoming), nowMinute = 9 * 60)?.bucket,
        )
        // 10:10 开课：09:10 剩 60 分钟 → UPCOMING_SOON；09:09 剩 61 分钟 → UPCOMING_LATER。
        assertEquals(
            HomeIdleBucket.UPCOMING_SOON,
            homeIdleSceneForClassCard(day, listOf(upcoming), nowMinute = 9 * 60 + 10)?.bucket,
        )
        assertEquals(
            HomeIdleBucket.UPCOMING_LATER,
            homeIdleSceneForClassCard(day, listOf(upcoming), nowMinute = 9 * 60 + 9)?.bucket,
        )
        // 只有排序第一的主课程卡决定分桶：第一张 60 分钟内、第二张很远时仍取 SOON。
        val farUpcoming = upcoming.copy(
            timeRange = "16:00–17:50",
            startMinutes = 16 * 60,
            endMinutes = 17 * 60 + 50,
        )
        assertEquals(
            HomeIdleBucket.UPCOMING_SOON,
            homeIdleSceneForClassCard(day, listOf(upcoming, farUpcoming), nowMinute = 9 * 60 + 30)?.bucket,
        )
        assertEquals(
            HomeIdleBucket.UPCOMING_LATER,
            homeIdleSceneForClassCard(day, listOf(farUpcoming), nowMinute = 8 * 60)?.bucket,
        )
        assertNull(homeIdleSceneForClassCard(day, emptyList(), nowMinute = 8 * 60))

        // sessions overload: 主卡优先；8 小时远期待上课 + DDL 让渡给 48h 卡。
        assertEquals(
            HomeIdleBucket.IN_CLASS,
            arbitrateHomeFlowerHost(listOf(ongoing, upcoming), nowMinute = 9 * 60, hasDeadlineCard = true).bucket,
        )
        assertEquals(
            HomeFlowerHost.DEADLINE_CARD,
            arbitrateHomeFlowerHost(listOf(farUpcoming), nowMinute = 8 * 60, hasDeadlineCard = true).host,
        )
        assertEquals(
            HomeIdleBucket.UPCOMING_LATER,
            arbitrateHomeFlowerHost(listOf(farUpcoming), nowMinute = 8 * 60, hasDeadlineCard = false).bucket,
        )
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
