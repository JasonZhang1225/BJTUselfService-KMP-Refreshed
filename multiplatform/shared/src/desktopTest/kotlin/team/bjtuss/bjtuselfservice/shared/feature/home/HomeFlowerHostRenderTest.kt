package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.toInstant
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRepository
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeNowSession
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeStatus
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabEvent
import team.bjtuss.bjtuselfservice.shared.feature.common.LocalFocusRingVisible
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import kotlin.time.Duration.Companion.hours

/**
 * 首页唯一小花宿主 + 60 分钟分档 + 课程卡轻量台词区的渲染与语义回归：
 *
 * 1. 多卡并存时只有排序第一的主课程卡可能挂台词；其余课程卡与 48h 卡保持纯信息/紧凑事实；
 * 2. 课程卡不再叠加第二朵 MorphingFlower，只保留原有前景进度花瓣章 + 背景花瓣水印；
 * 3. 正在上课 / 60 分钟内 / 60 分钟外分别抽 IN_CLASS / UPCOMING_SOON / UPCOMING_LATER；
 * 4. 60 分钟外有 48h 作业时课程卡让渡宿主给 48h 卡；
 * 5. 导出 4 张关键状态离屏渲染图供目视核验。
 */
class HomeFlowerHostRenderTest {
    private val zone = TimeZone.of("Asia/Shanghai")
    private val day = LocalDate(2026, 12, 9)
    private val isoDay = day.dayOfWeek.isoDayNumber
    private val output = File(
        System.getenv("BJTU_HOME_FLOWER_HOST_UI_OUTPUT")
            ?: "../.artifacts/flower-quotes-ui",
    )

    private fun course(
        slot: Int = 0,
        idSuffix: String = "physics",
        name: String = "大学物理（A）II",
        teacher: String = "闫君",
        place: String = "海淀主校区,思源西楼,SX305",
    ): Course = Course(
        id = 1000 + slot,
        courseId = idSuffix,
        courseName = name,
        courseTeacher = teacher,
        courseLocationIndex = isoDay + slot * 8,
        courseTime = "第14周",
        coursePlace = place,
        isCurrentSemester = false,
    )

    private fun lab(
        id: Int,
        name: String,
        timeRange: String,
        place: String = "海淀主校区,思源西楼,SX305",
    ): Course = Course(
        id = id,
        courseId = "lab-$id",
        courseName = name,
        courseTeacher = "李老师",
        courseLocationIndex = isoDay,
        courseTime = "第14周",
        coursePlace = place,
        isCurrentSemester = false,
        scheduleEventKind = "physicslab",
        scheduleEventDate = day.toString(),
        scheduleEventTime = timeRange,
        scheduleEventDates = listOf(day.toString()),
    )

    private fun schedule(
        courses: List<Course> = emptyList(),
        labs: List<Course> = emptyList(),
    ): HomeSchedulePresentation = HomeSchedulePresentation(
        courses = courses,
        supplementalCourses = labs,
        currentWeek = 14,
        today = day,
    )

    private fun deadlineEvent(now: LocalDateTime): PhyVlabEvent = PhyVlabEvent(
        id = "activity-flower-host-due",
        title = "实验报告",
        dateText = "",
        dayTimestamp = (now.toInstant(zone) + 6.hours).epochSeconds,
    )

    private fun model() = HomeScreenModel(object : HomeStatusRepository {
        override fun load(): HomeStatus? = null
        override suspend fun refresh(): HomeStatusRefreshResult =
            HomeStatusRefreshResult.Success(HomeStatus("0", "100", "100"))
    })

    // -----------------------------------------------------------------------
    // 4 档核心仲裁场景 + 回归断言
    // -----------------------------------------------------------------------

    @Test fun ongoingPlusNextClassPlusDdlShowsOnlyPrimaryClassQuote() = SwingUtilities.invokeAndWait {
        val scene = scene(
            schedule = schedule(
                courses = listOf(course(slot = 0)),
                labs = listOf(lab(101, "大学物理实验", "09:55-11:50")),
            ),
            now = LocalDateTime(2026, 12, 9, 9, 45),
            withDdl = true,
            heightDp = 900,
        )
        try {
            settle(scene)
            val texts = scene.texts()
            assertTrue("正在上课" in texts, "09:45 应有一张正在上课卡：$texts")
            assertTrue("即将上课" in texts, "应有一张下一节待上课卡：$texts")
            assertTrue("48 小时内截止" in texts, "应有 48h 截止卡：$texts")
            assertTrue("10 分钟" in texts, "下一节倒计时应为 10 分钟：$texts")

            val quoteRows = scene.quoteRows()
            assertEquals(1, quoteRows.size, "三卡同屏只能有 1 个课程卡台词区")
            assertEquals(0, scene.morphingFlowers().size, "课程卡不再叠加第二朵 MorphingFlower")
            val classLines = HomeIdleQuotePools.inClass.map { renderHomeIdleQuote(it, 0, 0) }
            assertTrue(texts.any { it in classLines }, "主课程卡应抽 IN_CLASS 台词：$texts")
            val upcomingLines = HomeIdleQuotePools.upcomingSoon.map { renderHomeIdleQuote(it, 0, 0) }
            val urgentLines = HomeIdleQuotePools.urgentDdl.map { renderHomeIdleQuote(it, 0, 1) }
            assertTrue(texts.none { it in upcomingLines }, "次级课程卡不得显示台词")
            assertTrue(texts.none { it in urgentLines }, "48h 卡不得显示 URGENT_DDL 台词")

            val upcomingHeader = assertNotNull(scene.textNode("即将上课"))
            assertTrue(
                quoteRows.single().boundsInRoot.bottom <= upcomingHeader.boundsInRoot.top,
                "台词区应属于顶部第一张课程卡，而不是第二张待上课卡",
            )
        } finally {
            scene.close()
        }
    }

    @Test fun farUpcomingClassYieldsHostToDeadlineCard() = SwingUtilities.invokeAndWait {
        val scene = scene(
            schedule = schedule(courses = listOf(course(slot = 4))),
            now = LocalDateTime(2026, 12, 9, 8, 20),
            withDdl = true,
            heightDp = 900,
        )
        try {
            settle(scene)
            val texts = scene.texts()
            assertTrue("即将上课" in texts, "应显示远期待上课卡：$texts")
            assertTrue("8 小时" in texts, "远端倒计时应为 8 小时：$texts")
            assertTrue("48 小时内截止" in texts)
            val quoteRows = scene.quoteRows()
            assertEquals(1, quoteRows.size, "只有让渡后的 48h 卡显示唯一台词区")
            val flowers = scene.morphingFlowers()
            assertEquals(1, flowers.size, "唯一小花应落在 48h 卡片")
            val urgentLines = HomeIdleQuotePools.urgentDdl.map { renderHomeIdleQuote(it, 0, 1) }
            val laterLines = HomeIdleQuotePools.upcomingLater.map { renderHomeIdleQuote(it, 0, 0) }
            assertTrue(texts.any { it in urgentLines }, "48h 卡应抽 URGENT_DDL 台词：$texts")
            assertTrue(texts.none { it in laterLines }, "让渡宿主的远期课程卡不得显示台词")
            val dueTitle = assertNotNull(scene.textNode("48 小时内截止"))
            assertTrue(
                quoteRows.single().boundsInRoot.top >= dueTitle.boundsInRoot.top,
                "台词区应位于 48h 卡片内",
            )
        } finally {
            scene.close()
        }
    }

    @Test fun farUpcomingClassWithoutDdlShowsCalmLaterQuote() = SwingUtilities.invokeAndWait {
        val scene = scene(
            schedule = schedule(courses = listOf(course(slot = 4))),
            now = LocalDateTime(2026, 12, 9, 8, 20),
            withDdl = false,
            heightDp = 700,
        )
        try {
            settle(scene)
            val texts = scene.texts()
            assertTrue("即将上课" in texts)
            assertTrue("8 小时" in texts)
            val quoteRows = scene.quoteRows()
            assertEquals(1, quoteRows.size, "远期无 DDL 时课程卡是宿主")
            assertEquals(0, scene.morphingFlowers().size, "课程卡只保留前景进度花瓣章，不叠加第二朵花")
            val laterLines = HomeIdleQuotePools.upcomingLater.map { renderHomeIdleQuote(it, 0, 0) }
            assertTrue(texts.any { it in laterLines }, "应抽从容风格 UPCOMING_LATER：$texts")
            val rushWords = listOf("快出门", "马上上课", "要迟到了", "冲去教室")
            assertTrue(
                laterLines.filter { it in texts }.none { line -> rushWords.any { it in line } },
                "8 小时倒计时不得出现催促词：$texts",
            )
            assertTrue("课程详情" in scene.contentDescriptions(), "原有右侧进度花瓣章仍在")
        } finally {
            scene.close()
        }
    }

    @Test fun nearUpcomingClassWithDdlShowsSoonQuoteAndHidesDeadlineFlower() = SwingUtilities.invokeAndWait {
        val scene = scene(
            schedule = schedule(courses = listOf(course(slot = 1))),
            now = LocalDateTime(2026, 12, 9, 9, 50),
            withDdl = true,
            heightDp = 900,
        )
        try {
            settle(scene)
            val texts = scene.texts()
            assertTrue("即将上课" in texts)
            assertTrue("20 分钟" in texts, "20 分钟倒计时：$texts")
            assertTrue("48 小时内截止" in texts)
            val quoteRows = scene.quoteRows()
            assertEquals(1, quoteRows.size, "临近上课时课程卡是唯一宿主")
            val quoteTop = quoteRows.single().boundsInRoot.top
            val soonLines = HomeIdleQuotePools.upcomingSoon.map { renderHomeIdleQuote(it, 0, 0) }
            val urgentLines = HomeIdleQuotePools.urgentDdl.map { renderHomeIdleQuote(it, 0, 1) }
            assertTrue(texts.any { it in soonLines }, "应抽 UPCOMING_SOON 台词：$texts")
            assertTrue(texts.none { it in urgentLines }, "48h 卡不得显示 URGENT_DDL 台词")
            assertEquals(0, scene.morphingFlowers().size, "课程卡与 48h 卡均不显示额外 MorphingFlower")
            val dueTitle = assertNotNull(scene.textNode("48 小时内截止"))
            assertTrue(quoteTop < dueTitle.boundsInRoot.top, "台词区应挂在课程卡，而不是下方 48h 卡")
        } finally {
            scene.close()
        }
    }

    @Test fun classCardQuoteRowDisappearsCompletelyWhenQuotesDisabled() = SwingUtilities.invokeAndWait {
        val scene = scene(
            schedule = schedule(courses = listOf(course(slot = 0))),
            now = LocalDateTime(2026, 12, 9, 8, 30),
            withDdl = false,
            quotesEnabled = false,
            heightDp = 500,
        )
        try {
            settle(scene)
            assertEquals(0, scene.quoteRows().size, "关闭中二台词后课程卡隐藏整块分割线与台词行")
            assertEquals(0, scene.morphingFlowers().size, "关闭台词后课程卡依然不叠加第二朵花")
            val texts = scene.texts()
            val classLines = HomeIdleQuotePools.inClass.map { renderHomeIdleQuote(it, 0, 0) }
            assertTrue(texts.none { it in classLines }, "关闭台词后不得显示课程台词：$texts")
            assertTrue("课程详情" in scene.contentDescriptions(), "原有进度花瓣章保留")
        } finally {
            scene.close()
        }
    }

    @Test fun tappingQuoteAdvancesSentenceWithoutTriggeringLiveActivityOrCourseDetail() = SwingUtilities.invokeAndWait {
        val target = LiveActivityTarget(
            id = "desktop-petal-test",
            date = day,
            name = "大学物理（A）II",
            place = "SX305",
            teacher = "闫君",
            startMinute = 8 * 60,
            endMinute = 9 * 60 + 50,
            color = 0xFF4F6D8A,
            kind = "required",
        )
        var petalOpened = 0
        val petalScene = ImageComposeScene(
            width = 140,
            height = 140,
            density = Density(1f),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(false, false) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                    LiveActivityButton(
                        target = target,
                        nowMinute = 8 * 60 + 30,
                        onOpenCourse = { petalOpened++ },
                    )
                }
            }
        }
        try {
            settle(petalScene)
            val petalNode = petalScene.nodes().firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == "课程详情" }
            }
            assertNotNull(petalNode, "前景进度花瓣章保留原有点击入口")
            petalScene.click(petalNode.boundsInRoot.center)
            settle(petalScene)
            assertEquals(1, petalOpened, "原有前景进度花瓣章点击行为保持不变")
        } finally {
            petalScene.close()
        }

        val scene = scene(
            schedule = schedule(courses = listOf(course(slot = 4))),
            now = LocalDateTime(2026, 12, 9, 8, 20),
            withDdl = false,
            heightDp = 700,
        )
        try {
            settle(scene)
            val laterLines = HomeIdleQuotePools.upcomingLater.map { renderHomeIdleQuote(it, 0, 0) }.toSet()
            val before = scene.texts().single { it in laterLines }
            val row = scene.quoteRows().single()
            scene.click(row.boundsInRoot.center)
            settle(scene)
            val after = scene.texts().single { it in laterLines }
            assertNotEquals(before, after, "点击台词行应切换到当前分桶下一句")
            assertTrue(
                scene.texts().none { it == "课程详情" },
                "点击台词不得触发课程详情/灵动岛回调",
            )
            assertTrue("课程详情" in scene.contentDescriptions(), "前景花瓣章仍在原槽位")
        } finally {
            scene.close()
        }
    }

    @Test fun quoteRowHasNoGrayPressBoxAndNeverShowsFocusRing() = SwingUtilities.invokeAndWait {
        val pool = listOf("先去喝口水，等会儿再去教室。", "把今天的笔记先整理一下。")
        val deck = HomeIdleQuoteDeck(
            random = Random(1),
            pools = { mapOf(HomeIdleBucket.UPCOMING_LATER to pool) },
        )
        val sched = schedule(courses = listOf(course(slot = 4)))
        val now = LocalDateTime(2026, 12, 9, 8, 20)
        val session = HomeNowSession(
            course = course(slot = 4),
            timeRange = "18:00–19:50",
            startMinutes = 18 * 60,
            endMinutes = 19 * 60 + 50,
            ongoing = false,
            isLab = false,
        )
        var primaryArgb = 0
        lateinit var focusManager: FocusManager
        val scene = ImageComposeScene(
            width = 420,
            height = 420,
            density = Density(1f),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(useDarkTheme = true, dynamicColorEnabled = false, paletteId = "bjtublue") {
                primaryArgb = MaterialTheme.colorScheme.primary.toArgb()
                focusManager = LocalFocusManager.current
                CompositionLocalProvider(
                    LocalHomeSchedule provides sched,
                    LocalFocusRingVisible provides true,
                ) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                        Box(Modifier.fillMaxSize()) {
                            HomeNowSection(
                                sessions = listOf(session),
                                now = now,
                                idleDeck = deck,
                                quotesEnabled = true,
                            )
                        }
                    }
                }
            }
        }

        fun ImageComposeScene.readPng(frame: Long): BufferedImage = render(frame).use { img ->
            checkNotNull(img.encodeToData(EncodedImageFormat.PNG)).use { ImageIO.read(it.bytes.inputStream()) }
        }

        fun closeColor(a: Int, b: Int, tolerance: Int = 8): Boolean =
            abs(((a ushr 16) and 0xFF) - ((b ushr 16) and 0xFF)) <= tolerance &&
                abs(((a ushr 8) and 0xFF) - ((b ushr 8) and 0xFF)) <= tolerance &&
                abs((a and 0xFF) - (b and 0xFF)) <= tolerance

        try {
            var frame = settle(scene)
            val initialQuote = scene.texts().first { it in pool }
            val row = scene.quoteRows().single()
            val rowBounds = row.boundsInRoot
            val idleImg = scene.readPng(frame)
            output.mkdirs()
            ImageIO.write(idleImg, "png", File(output, "home-quote-row-idle-dark.png"))

            // 台词行内部左上角留白（vertical padding 8dp 内）与台词行上方卡片空白处（分割线之上）对比：
            // 无论悬停还是按压，台词行自身都不能画出矩形底块。
            val probeTopY = (rowBounds.top + 2f).toInt().coerceIn(0, idleImg.height - 1)
            val probeLeftX = (rowBounds.left + 2f).toInt().coerceIn(0, idleImg.width - 1)
            val probeAboveDividerY = (rowBounds.top - 6f).toInt().coerceIn(0, idleImg.height - 1)

            // 1. 悬停：台词行不得画出灰色矩形底块（行内空白底色须与行外卡片底色一致）
            scene.sendPointerEvent(PointerEventType.Move, rowBounds.center)
            frame += 180_000_000L
            repeat(6) {
                scene.render(frame).close()
                frame += 16_000_000L
            }
            val hoverImg = scene.readPng(frame)
            ImageIO.write(hoverImg, "png", File(output, "home-quote-row-hover-dark.png"))
            assertEquals(
                hoverImg.getRGB(probeLeftX, probeAboveDividerY),
                hoverImg.getRGB(probeLeftX, probeTopY),
                "悬停台词行时不应出现灰色矩形底色",
            )

            // 2. 按下瞬间：台词行不得画出灰色按压矩形底块或蓝框，仅文字区域透明度变化
            scene.sendPointerEvent(PointerEventType.Press, rowBounds.center)
            repeat(6) {
                scene.render(frame).close()
                frame += 16_000_000L
            }
            val pressedImg = scene.readPng(frame)
            ImageIO.write(pressedImg, "png", File(output, "home-quote-row-pressed-dark.png"))
            assertEquals(
                pressedImg.getRGB(probeLeftX, probeAboveDividerY),
                pressedImg.getRGB(probeLeftX, probeTopY),
                "按下台词行时不应出现灰色矩形底块",
            )
            // 确认按下时文字区域本身确实发生视觉反馈（透明度从 1f 降到 0.58f）
            val textBounds = assertNotNull(scene.textNode(initialQuote)).boundsInRoot
            var changedTextPixels = 0
            for (y in textBounds.top.toInt().coerceAtLeast(0)..textBounds.bottom.toInt().coerceAtMost(pressedImg.height - 1)) {
                for (x in textBounds.left.toInt().coerceAtLeast(0)..textBounds.right.toInt().coerceAtMost(pressedImg.width - 1)) {
                    if (!closeColor(hoverImg.getRGB(x, y), pressedImg.getRGB(x, y), tolerance = 3)) {
                        changedTextPixels++
                    }
                }
            }
            assertTrue(changedTextPixels > 20, "按下台词行时文字本身应有平滑降透明按压反馈，实际变化像素=$changedTextPixels")
            var primaryHitsDuringPress = 0
            for (y in rowBounds.top.toInt().coerceAtLeast(0)..rowBounds.bottom.toInt().coerceAtMost(pressedImg.height - 1)) {
                for (x in rowBounds.left.toInt().coerceAtLeast(0)..rowBounds.right.toInt().coerceAtMost(pressedImg.width - 1)) {
                    if (closeColor(pressedImg.getRGB(x, y), primaryArgb)) primaryHitsDuringPress++
                }
            }
            assertEquals(0, primaryHitsDuringPress, "按下台词行时不得出现蓝色焦点框")

            // 3. 松手完成点击 + 模拟 Tab 焦点遍历：台词行不得持有焦点且不得出现蓝框，且点击仍正常切句
            scene.sendPointerEvent(PointerEventType.Release, rowBounds.center)
            repeat(20) {
                scene.render(frame).close()
                frame += 16_000_000L
            }
            val nextQuote = scene.texts().single { it in pool }
            assertNotEquals(initialQuote, nextQuote, "点击台词行应切换到下一句")
            assertFalse(
                scene.quoteRows().single().config.getOrNull(SemanticsProperties.Focused) == true,
                "鼠标点击台词行后不得获取焦点",
            )
            repeat(5) {
                focusManager.moveFocus(FocusDirection.Next)
                repeat(3) {
                    scene.render(frame).close()
                    frame += 16_000_000L
                }
                val afterTab = scene.quoteRows().single()
                assertFalse(
                    afterTab.config.getOrNull(SemanticsProperties.Focused) == true,
                    "Tab 焦点导航不应停留在台词行上",
                )
            }
            val afterTabImg = scene.readPng(frame)
            ImageIO.write(afterTabImg, "png", File(output, "home-quote-row-after-click-tab-dark.png"))
            var primaryHitsAfterTab = 0
            for (y in rowBounds.top.toInt().coerceAtLeast(0)..rowBounds.bottom.toInt().coerceAtMost(afterTabImg.height - 1)) {
                for (x in rowBounds.left.toInt().coerceAtLeast(0)..rowBounds.right.toInt().coerceAtMost(afterTabImg.width - 1)) {
                    if (closeColor(afterTabImg.getRGB(x, y), primaryArgb)) primaryHitsAfterTab++
                }
            }
            assertEquals(0, primaryHitsAfterTab, "点击及 Tab 切换后台词行区域绝不能出现蓝色焦点框")
        } finally {
            scene.close()
        }
    }

    // -----------------------------------------------------------------------
    // 宽屏并排：等高对齐 + 半宽单行缩字 + 浅/深色截图
    // -----------------------------------------------------------------------

    @Test fun wideSideBySideCardsKeepEqualHeightWhileOnlyPrimaryHostsQuote() = SwingUtilities.invokeAndWait {
        val longLine = "窗外的风很轻，先把这一节课认真听完吧"
        assertEquals(18, flowerQuoteDisplayLength(longLine))
        val deck = HomeIdleQuoteDeck(
            random = Random(1),
            pools = { mapOf(HomeIdleBucket.IN_CLASS to listOf(longLine)) },
        )
        val ongoing = HomeNowSession(
            course = course(slot = 0),
            timeRange = "08:00–09:50",
            startMinutes = 8 * 60,
            endMinutes = 9 * 60 + 50,
            ongoing = true,
            isLab = false,
        )
        val upcoming = HomeNowSession(
            course = lab(101, "大学物理实验", "09:55-11:50").copy(scheduleEventKind = null, scheduleEventDates = emptyList()),
            timeRange = "09:55–11:50",
            startMinutes = 9 * 60 + 55,
            endMinutes = 11 * 60 + 50,
            ongoing = false,
            isLab = true,
        )
        val now = LocalDateTime(2026, 12, 9, 9, 45)
        val scene = ImageComposeScene(
            width = 1180,
            height = 420,
            density = Density(1f),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(false, false, paletteId = "parliament") {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                    Box(Modifier.fillMaxSize()) {
                        HomeNowSection(listOf(ongoing, upcoming), now, idleDeck = deck)
                    }
                }
            }
        }
        try {
            settle(scene)
            val nodes = scene.nodes()
            val cards = scene.cardNodes()
            assertEquals(2, cards.size, "宽屏应恰好并排两张课程卡：${scene.boundsSummary(nodes)}")
            val left = cards.minBy { it.boundsInRoot.left }
            val right = cards.maxBy { it.boundsInRoot.left }
            assertEquals(left.boundsInRoot.top, right.boundsInRoot.top, 1f, "两张并排卡片顶边必须对齐")
            assertEquals(left.boundsInRoot.bottom, right.boundsInRoot.bottom, 1f, "两张并排卡片底边必须齐平")
            assertEquals(left.boundsInRoot.height, right.boundsInRoot.height, 1f, "两张并排卡片高度必须一致")

            val quoteRows = scene.quoteRows()
            assertEquals(1, quoteRows.size, "只有左侧主课程卡有台词行")
            assertTrue(
                quoteRows.single().boundsInRoot.center.x < right.boundsInRoot.left,
                "台词行应位于左侧主课程卡内",
            )
            assertTrue(quoteRows.single().boundsInRoot.bottom <= left.boundsInRoot.bottom + 1f)
            val texts = scene.texts()
            assertTrue(longLine in texts, "18 字满长台词应完整显示：$texts")
            assertTrue("即将上课" in texts, "右侧次级卡保持纯信息展示")
            assertEquals(0, scene.morphingFlowers().size, "宽屏并排同样不得出现双花")
        } finally {
            scene.close()
        }
    }

    @Test fun halfWidthCardAutoShrinksEighteenCharQuoteOnSingleLineWithPadding() = SwingUtilities.invokeAndWait {
        val longLine = "窗外的风很轻，先把这一节课认真听完吧"
        assertEquals(18, flowerQuoteDisplayLength(longLine))
        val deck = HomeIdleQuoteDeck(
            random = Random(1),
            pools = { mapOf(HomeIdleBucket.IN_CLASS to listOf(longLine)) },
        )
        val ongoing = HomeNowSession(
            course = course(slot = 0),
            timeRange = "08:00–09:50",
            startMinutes = 8 * 60,
            endMinutes = 9 * 60 + 50,
            ongoing = true,
            isLab = false,
        )
        val upcoming = HomeNowSession(
            course = lab(101, "大学物理实验", "09:55-11:50").copy(scheduleEventKind = null, scheduleEventDates = emptyList()),
            timeRange = "09:55–11:50",
            startMinutes = 9 * 60 + 55,
            endMinutes = 11 * 60 + 50,
            ongoing = false,
            isLab = true,
        )
        val now = LocalDateTime(2026, 12, 9, 9, 45)

        fun renderWidth(contentWidthDp: Int, fontScale: Float): ImageComposeScene =
            ImageComposeScene(
                width = contentWidthDp,
                height = 420,
                density = Density(1f, fontScale = fontScale),
                coroutineContext = Dispatchers.Unconfined,
            ) {
                PlatformAppTheme(false, false, paletteId = "parliament") {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                        Box(Modifier.fillMaxSize()) {
                            HomeNowSection(listOf(ongoing, upcoming), now, idleDeck = deck)
                        }
                    }
                }
            }

        // 常规桌面窗口 1080dp 扣掉展开侧边栏 228dp 与首页左右 24dp 留白后的主内容宽度。
        val desktopContentWidth = 1080 - 228 - 48
        val regular = renderWidth(desktopContentWidth, fontScale = 1f)
        try {
            settle(regular)
            val cards = regular.cardNodes()
            assertEquals(2, cards.size)
            val left = cards.minBy { it.boundsInRoot.left }
            val layout = regular.textLayoutsFor(longLine).single()
            assertEquals(1, layout.lineCount, "常规桌面宽度下 18 字台词必须单行")
            assertFalse(
                layout.hasVisualOverflow,
                "常规桌面宽度下不得出现省略或溢出：size=${layout.size} constraints=${layout.layoutInput.constraints} " +
                    "font=${layout.layoutInput.style.fontSize} lineHeight=${layout.layoutInput.style.lineHeight} " +
                    "mpHeight=${layout.multiParagraph.height} lineTop=${layout.getLineTop(0)} lineBottom=${layout.getLineBottom(0)} " +
                    "overflowW=${layout.didOverflowWidth} overflowH=${layout.didOverflowHeight}",
            )
            val textNode = assertNotNull(regular.textNode(longLine))
            assertTrue(
                textNode.boundsInRoot.left >= left.boundsInRoot.left + 19f,
                "文字左侧应保留舒适的 20dp 内边距：text=${textNode.boundsInRoot} card=${left.boundsInRoot}",
            )
            assertTrue(
                textNode.boundsInRoot.right <= left.boundsInRoot.right - 19f,
                "文字右侧不得贴边：text=${textNode.boundsInRoot} card=${left.boundsInRoot}",
            )
            assertTrue(
                layout.layoutInput.style.fontSize.value <= 13f &&
                    layout.layoutInput.style.fontSize.value >= 11f,
                "字号应落在 11–13sp：${layout.layoutInput.style.fontSize}",
            )
        } finally {
            regular.close()
        }

        // 并排阈值最窄半宽卡（容器 720dp → 单卡 354dp）+ 放大字体：必须实际触发 13→11sp 缩字。
        val tight = renderWidth(720, fontScale = 1.4f)
        try {
            settle(tight)
            val cards = tight.cardNodes()
            assertEquals(2, cards.size)
            val left = cards.minBy { it.boundsInRoot.left }
            val layout = tight.textLayoutsFor(longLine).single()
            assertEquals(1, layout.lineCount, "最窄半宽卡 + 1.4 字体缩放仍必须单行")
            val tightTextNode = assertNotNull(tight.textNode(longLine))
            assertFalse(
                layout.didOverflowWidth,
                "缩字后不得横向溢出：size=${layout.size} lineWidth=${layout.getLineRight(0)}",
            )
            assertTrue(
                layout.getLineBottom(0) <= layout.size.height + 0.5f,
                "单行文字不得超出固定行高：lineBottom=${layout.getLineBottom(0)} height=${layout.size.height}",
            )
            // TextAutoSize 不回写 layoutInput.style.fontSize（且 Skia 的平台行高标志会误报纵向溢出），
            // 因此按实际字形宽度反推生效字号并核对单行完整显示。
            val effectiveSp = layout.getLineRight(0) / longLine.length / 1.4f
            assertTrue(effectiveSp < 12.9f, "半宽紧凑卡应自动缩字到 13sp 以下，实际约 ${effectiveSp}sp")
            assertTrue(effectiveSp >= 11f, "缩字不得低于 11sp 下限，实际约 ${effectiveSp}sp")
            val textNode = tightTextNode
            assertTrue(
                textNode.boundsInRoot.left >= left.boundsInRoot.left + 19f,
                "紧凑半宽卡左侧仍应保留内边距：text=${textNode.boundsInRoot} card=${left.boundsInRoot}",
            )
            assertTrue(
                textNode.boundsInRoot.right <= left.boundsInRoot.right - 19f,
                "紧凑半宽卡右侧不得贴边：text=${textNode.boundsInRoot} card=${left.boundsInRoot}",
            )
        } finally {
            tight.close()
        }
    }

    @Test fun wideSideBySideWithDeadlineExportsLightAndDarkScreenshots() = SwingUtilities.invokeAndWait {
        for (dark in listOf(false, true)) {
            val scene = scene(
                schedule = schedule(
                    courses = listOf(course(slot = 0)),
                    labs = listOf(lab(101, "大学物理实验", "09:55-11:50")),
                ),
                now = LocalDateTime(2026, 12, 9, 9, 45),
                withDdl = true,
                dark = dark,
                paletteId = if (dark) "bjtublue" else "parliament",
                widthDp = 1180,
                heightDp = 720,
                density = Density(1.5f),
                expanded = true,
            )
            try {
                val frame = settle(scene)
                val cards = scene.cardNodes()
                assertEquals(2, cards.size, "宽屏截图场景应有左右两张并排课程卡")
                val left = cards.minBy { it.boundsInRoot.left }
                val right = cards.maxBy { it.boundsInRoot.left }
                assertEquals(left.boundsInRoot.bottom, right.boundsInRoot.bottom, 1f, "宽屏截图两张卡底边必须齐平")
                val texts = scene.texts()
                assertTrue("正在上课" in texts && "即将上课" in texts, "宽屏应同时展示正在上课与即将上课")
                assertTrue("48 小时内截止" in texts, "下方应保留 48h DDL 卡")
                assertEquals(1, scene.quoteRows().size, "仅左侧主课程卡带台词行")
                assertTrue(
                    scene.quoteRows().single().boundsInRoot.center.x < right.boundsInRoot.left,
                    "台词行应在左侧主课程卡内",
                )
                assertEquals(0, scene.morphingFlowers().size, "没有额外小花叠放")

                val image = scene.render(frame + 16_000_000L)
                try {
                    val data = image.encodeToData(EncodedImageFormat.PNG)!!
                    try {
                        output.mkdirs()
                        val fileName = "home-class-horizontal-wide-${if (dark) "dark" else "light"}.png"
                        File(output, fileName).writeBytes(data.bytes)
                    } finally {
                        data.close()
                    }
                } finally {
                    image.close()
                }
            } finally {
                scene.close()
            }
        }
    }

    // -----------------------------------------------------------------------
    // 4 张必验离屏渲染图
    // -----------------------------------------------------------------------

    @Test fun exportsFourKeyStateScreenshots() = SwingUtilities.invokeAndWait {
        exportScene(
            fileName = "home-class-multi-ddl-light.png",
            schedule = schedule(
                courses = listOf(course(slot = 0)),
                labs = listOf(lab(101, "大学物理实验", "09:55-11:50")),
            ),
            now = LocalDateTime(2026, 12, 9, 9, 45),
            withDdl = true,
            heightDp = 900,
        )
        exportScene(
            fileName = "home-far-class-ddl-light.png",
            schedule = schedule(courses = listOf(course(slot = 4))),
            now = LocalDateTime(2026, 12, 9, 8, 20),
            withDdl = true,
            heightDp = 760,
        )
        exportScene(
            fileName = "home-far-class-no-ddl-light.png",
            schedule = schedule(courses = listOf(course(slot = 4))),
            now = LocalDateTime(2026, 12, 9, 8, 20),
            withDdl = false,
            heightDp = 620,
        )
        exportScene(
            fileName = "home-soon-class-ddl-light.png",
            schedule = schedule(courses = listOf(course(slot = 1))),
            now = LocalDateTime(2026, 12, 9, 9, 50),
            withDdl = true,
            heightDp = 760,
        )
    }

    private fun exportScene(
        fileName: String,
        schedule: HomeSchedulePresentation,
        now: LocalDateTime,
        withDdl: Boolean,
        heightDp: Int,
    ) {
        val scene = scene(
            schedule = schedule,
            now = now,
            withDdl = withDdl,
            dark = false,
            paletteId = "parliament",
            widthDp = 375,
            heightDp = heightDp,
            density = Density(2f),
        )
        try {
            val frame = settle(scene)
            val image = scene.render(frame + 16_000_000L)
            try {
                val data = image.encodeToData(EncodedImageFormat.PNG)!!
                try {
                    output.mkdirs()
                    File(output, fileName).writeBytes(data.bytes)
                } finally {
                    data.close()
                }
            } finally {
                image.close()
            }
        } finally {
            scene.close()
        }
    }

    // -----------------------------------------------------------------------
    // Fixture helpers
    // -----------------------------------------------------------------------

    private fun scene(
        schedule: HomeSchedulePresentation,
        now: LocalDateTime,
        withDdl: Boolean,
        quotesEnabled: Boolean = true,
        dark: Boolean = false,
        paletteId: String = "parliament",
        widthDp: Int = 375,
        heightDp: Int = 900,
        density: Density = Density(1f),
        expanded: Boolean = widthDp >= 800,
    ): ImageComposeScene {
        val events = if (withDdl) listOf(deadlineEvent(now)) else emptyList()
        return ImageComposeScene(
            width = (widthDp * density.density).toInt(),
            height = (heightDp * density.density).toInt(),
            density = density,
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(dark, false, paletteId = paletteId) {
                CompositionLocalProvider(LocalHomeSchedule provides schedule) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                        HomeWorkspace(
                            model = model(),
                            platform = PlatformInfo(PlatformFamily.MacOS, "fixture", isWindows = true),
                            expanded = expanded,
                            homework = emptyList(),
                            exams = emptyList(),
                            phyVlabEvents = events,
                            currentWeek = 14,
                            now = now,
                            timeZone = zone,
                            isAgendaLoading = false,
                            onOpenMailbox = {},
                            onOpenHomework = {},
                            onOpenExams = {},
                            changes = emptyList(),
                            onClearAllChanges = {},
                            onClearChangeDomain = {},
                            onOpenChangeDomain = {},
                            hasCachedAgenda = true,
                            hasCourseSchedule = true,
                            flowerQuotesEnabled = quotesEnabled,
                        )
                    }
                }
            }
        }
    }

    private fun settle(scene: ImageComposeScene): Long {
        var frame = 1_000_000_000L
        repeat(20) {
            scene.render(frame).close()
            frame += 16_000_000L
        }
        return frame
    }

    private fun ImageComposeScene.click(position: Offset) {
        sendPointerEvent(PointerEventType.Press, position)
        sendPointerEvent(PointerEventType.Release, position)
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> =
            listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    private fun ImageComposeScene.texts(): List<String> = nodes().flatMap { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    }

    private fun ImageComposeScene.textNode(text: String): SemanticsNode? = nodes().firstOrNull { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
    }

    private fun ImageComposeScene.cardNodes(): List<SemanticsNode> {
        val rootWidth = semanticsOwners.firstOrNull()?.unmergedRootSemanticsNode?.boundsInRoot?.width
            ?: Float.MAX_VALUE
        return nodes().filter { node ->
            node.config.getOrNull(SemanticsActions.OnClick) != null &&
                node.boundsInRoot.width > 250f &&
                node.boundsInRoot.width < rootWidth * 0.65f &&
                node.boundsInRoot.height > 100f
        }
    }

    private fun ImageComposeScene.textLayoutsFor(text: String): List<TextLayoutResult> {
        val node = textNode(text) ?: return emptyList()
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
            ?: return emptyList()
        val results = mutableListOf<TextLayoutResult>()
        action(results)
        return results
    }

    private fun ImageComposeScene.boundsSummary(nodes: List<SemanticsNode>): String = nodes
        .filter { node ->
            node.config.getOrNull(SemanticsActions.OnClick) != null ||
                node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("小花台词") == true
        }
        .joinToString { node ->
            "onClick=${node.config.getOrNull(SemanticsActions.OnClick) != null} bounds=${node.boundsInRoot}"
        }

    private fun ImageComposeScene.quoteRows(): List<SemanticsNode> = nodes().filter { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == "小花台词" }
    }

    private fun ImageComposeScene.morphingFlowers(): List<SemanticsNode> = nodes().filter { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == "小花" }
    }

    private fun ImageComposeScene.contentDescriptions(): List<String> = nodes().flatMap { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }
}
