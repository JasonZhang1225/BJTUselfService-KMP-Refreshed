package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.toInstant
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.*
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.data.home.*
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeStatus
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabEvent
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabEventKind
import team.bjtuss.bjtuselfservice.shared.feature.citel.citelAgendaEvents

class HomeDiscountRemindersUiTest {
    private val f = HomeDiscountAgendaFixture()
    private val output = File(System.getenv("BJTU_HOME_DISCOUNT_UI_OUTPUT")
        ?: "../.artifacts/home-discount-reminders/ui")

    @Test fun repeatedWallClockStillRecomputesRemindersWhenTheActualInstantAdvances() = SwingUtilities.invokeAndWait {
        val first = kotlin.time.Instant.parse("2026-11-01T05:30:00Z")
        val second = kotlin.time.Instant.parse("2026-11-01T06:30:00Z")
        val events = f.events.filter { it.id in listOf("citel-discount-20", "citel-due-21") }
            .map { it.copy(dayTimestamp = second.epochSeconds - 900) }
        val fixture = Fixture(events, 440, 1f, false, initialInstant = first, zone = kotlinx.datetime.TimeZone.of("America/New_York"))
        try {
            fixture.pump()
            fixture.assertCategories(true, true)
            fixture.instant = second
            fixture.pump()
            fixture.assertCategories(false, false)
        } finally { fixture.close() }
    }

    @Test fun actualHomeShowsDiscountAboveDeadlineAndOmitsEmptyCategoriesAcrossLayouts() = SwingUtilities.invokeAndWait {
        for (dark in listOf(false, true)) for ((width, scale) in listOf(360 to 1f, 1000 to 1f, 360 to 1.6f, 1000 to 1.6f)) {
            for (mode in listOf("both", "discount-only", "deadline-only", "none")) {
                val events = when (mode) {
                    "discount-only" -> f.events.filter { it.id == "citel-discount-20" }
                    "deadline-only" -> f.events.filter { it.id == "citel-due-21" }
                    "none" -> emptyList()
                    else -> f.events
                }
                val fixture = Fixture(events, width, scale, dark)
                try {
                    fixture.pump()
                    fixture.assertCategories(mode in listOf("both", "discount-only"), mode in listOf("both", "deadline-only"))
                    fixture.capture("$mode-w$width-s$scale-${if (dark) "dark" else "light"}")
                } finally { fixture.close() }
            }
        }
    }

    @Test fun dayListMarksOnlyTheCompletedDiscountAndKeepsBothEvents() = SwingUtilities.invokeAndWait {
        val completed = f.discountTask.copy(title = "已提交的实验", submitted = true)
        val pending = f.discountTask.copy(id = 22, title = "待提交的实验",
            url = "${f.discountTask.url.substringBeforeLast('/')}/22", discountTime = f.seconds + 7200)
        val events = citelAgendaEvents(listOf(completed, pending)).filter { it.kind == PhyVlabEventKind.DISCOUNT }
        val fixture = Fixture(events, 1000, 1f, true)
        try {
            fixture.pump()
            fixture.assertCategories(discount = true, deadline = false)
            val texts = fixture.texts()
            val labels = texts.filter { it.text == "折扣开始" }.sortedBy { it.node.boundsInRoot.top }
            assertEquals(2, labels.size)
            fun hasCompletedBadge(label: TextNode): Boolean {
                val bounds = label.node.boundsInRoot
                return texts.any {
                    it.text == "已完成" && it.node.boundsInRoot.left >= bounds.right &&
                        it.node.boundsInRoot.center.y in bounds.top..bounds.bottom
                }
            }
            assertFalse(hasCompletedBadge(labels[0]), "待提交实验的折扣行应排在前面且不显示已完成")
            assertTrue(hasCompletedBadge(labels[1]), "已提交实验的折扣行应排在后面并显示已完成")
            fixture.capture("day-list-completed-discount")
        } finally { fixture.close() }
    }

    @Test fun rapidDateSwitchesKeepEveryOccurrenceOfTheSameCourse() = SwingUtilities.invokeAndWait {
        val early = Course(
            courseId = "same-course", courseName = "重复排课示例", courseTeacher = "",
            courseLocationIndex = 4, courseTime = "第1周", coursePlace = "示例教室",
            isCurrentSemester = false,
        )
        val late = early.copy(courseLocationIndex = 12)
        val schedule = HomeSchedulePresentation(courses = listOf(early, early, late), today = f.now.date, currentWeek = 1)
        val fixture = Fixture(emptyList(), 1000, 1f, true, schedule = schedule)
        try {
            fixture.pump()
            repeat(6) {
                fixture.selectDay("10月29日星期四")
                fixture.selectDay("10月30日星期五")
            }
            fixture.selectDay("10月29日星期四")
            fixture.pump()
            val texts = fixture.texts().map { it.text }
            assertEquals(3, texts.count { it == early.courseName })
            assertEquals(2, texts.filter { it.endsWith("示例教室") }.distinct().size, "同一门课的两个时段都保留")
            fixture.capture("day-list-after-rapid-switches")
        } finally { fixture.close() }
    }

    @Test fun bothViewHomeworkButtonsOpenTheExistingHomeworkDestination() = SwingUtilities.invokeAndWait {
        val fixture = Fixture(f.events, 440, 1f, false)
        try {
            fixture.pump()
            fixture.assertCategories(true, true)
            for (button in fixture.buttons()) {
                val center = button.node.boundsInRoot.center
                fixture.scene.sendPointerEvent(PointerEventType.Press, Offset(center.x, center.y))
                fixture.scene.sendPointerEvent(PointerEventType.Release, Offset(center.x, center.y))
                fixture.pump()
            }
            assertEquals(2, fixture.opened, "两类提醒都沿用查看作业入口")
        } finally { fixture.close() }
    }

    @Test fun eachCategoryKeepsItsOwnCountFirstThreeItemsAndOverflowText() = SwingUtilities.invokeAndWait {
        val discountTasks = (1..4).map { index -> f.discountTask.copy(
            id = 100 + index, title = "折扣示例$index", discountTime = f.seconds + index * 3600,
        ) }
        val deadlineTasks = (1..4).map { index -> f.deadlineTask.copy(
            id = 200 + index, title = "截止示例$index", dueTime = f.seconds + index * 7200,
        ) }
        val fixture = Fixture(citelAgendaEvents((discountTasks + deadlineTasks).reversed()), 360, 1.6f, true)
        try {
            fixture.pump()
            val texts = fixture.texts()
            val discountTitle = texts.single { it.text == "48 小时内有 4 项待完成作业开始折扣" }
            val deadlineTitle = texts.single { it.text == "48 小时内截止" }
            assertTrue(deadlineTitle.node.boundsInRoot.bottom < discountTitle.node.boundsInRoot.top)
            val buttons = fixture.buttons()
            assertEquals(2, buttons.size)
            // 「另有 N 项」与按钮同排，按钮底边才是本组的下界；用按钮顶边会把溢出文案漏掉。
            fun summaryRows(title: TextNode, button: TextNode) = texts.filter {
                it.node.boundsInRoot.top >= title.node.boundsInRoot.bottom &&
                    it.node.boundsInRoot.bottom <= button.node.boundsInRoot.bottom
            }.map { it.text }
            val deadlines = summaryRows(deadlineTitle, buttons[0])
            val discounts = summaryRows(discountTitle, buttons[1])
            assertEquals(listOf("折扣示例1", "折扣示例2", "折扣示例3"), discounts.filter { it.startsWith("折扣示例") })
            assertEquals(listOf("截止示例1", "截止示例2", "截止示例3"), deadlines.filter { it.startsWith("截止示例") })
            assertTrue("展开其余 1 项" in discounts && "展开其余 1 项" in deadlines)
            assertTrue(discounts.none { it.contains("折扣示例4") || it.contains("截止示例") })
            assertTrue(deadlines.none { it.contains("截止示例4") || it.contains("折扣示例") })
            fixture.capture("independent-overflow-large-dark")
        } finally { fixture.close() }
    }

    @Test fun overflowToggleExpandsAndCollapsesWithoutOpeningHomework() = SwingUtilities.invokeAndWait {
        val tasks = (1..4).map { index ->
            f.deadlineTask.copy(
                id = 300 + index,
                title = "截止示例$index",
                dueTime = f.seconds + index * 3600,
            )
        }
        val fixture = Fixture(citelAgendaEvents(tasks), 375, 1f, false)
        try {
            fun cardHasFourthItem(): Boolean {
                val texts = fixture.texts()
                val title = texts.single { it.text == "48 小时内截止" }
                val action = fixture.buttons().single()
                return texts.any {
                    it.text == "截止示例4" &&
                        it.node.boundsInRoot.top >= title.node.boundsInRoot.bottom &&
                        it.node.boundsInRoot.bottom <= action.node.boundsInRoot.bottom
                }
            }
            fixture.pump()
            assertFalse(cardHasFourthItem())
            fixture.clickText("展开其余 1 项")
            fixture.pump(20)
            assertTrue(cardHasFourthItem())
            assertTrue(fixture.texts().any { it.text == "收起" })
            fixture.capture("expanded-375-light")
            fixture.clickText("收起")
            // AnimatedVisibility 在退出动画结束后才移除语义节点。
            val start = System.nanoTime()
            while (cardHasFourthItem() && System.nanoTime() - start < 2_000_000_000L) {
                fixture.pump(1)
            }
            assertFalse(cardHasFourthItem())
            assertEquals(0, fixture.opened, "展开/收起不得误触查看作业")
        } finally { fixture.close() }
    }

    @Test fun cachedRemindersRemainVisibleDuringLoadingAndHomeStatusErrors() = SwingUtilities.invokeAndWait {
        for (dark in listOf(false, true)) for (mode in listOf("loading", "error")) {
            val fixture = Fixture(f.events, 440, 1f, dark, mode)
            try {
                fixture.pump()
                fixture.assertCategories(true, true)
                fixture.capture("$mode-${if (dark) "dark" else "light"}")
            } finally { fixture.close() }
        }
    }

    private data class TextNode(val text: String, val node: SemanticsNode)

    private inner class Fixture(events: List<PhyVlabEvent>, val width: Int, scale: Float, dark: Boolean, mode: String = "normal",
        initialInstant: kotlin.time.Instant? = null, zone: kotlinx.datetime.TimeZone? = null,
        schedule: HomeSchedulePresentation = HomeSchedulePresentation()) {
        var instant by mutableStateOf(initialInstant)
        private val displayZone = zone ?: f.zone
        var opened = 0
        private val model = HomeScreenModel(object : HomeStatusRepository {
            override fun load(): HomeStatus? = null
            override suspend fun refresh(): HomeStatusRefreshResult = if (mode == "error")
                HomeStatusRefreshResult.Failure(null, HomeStatusFailure.NETWORK)
                else HomeStatusRefreshResult.Success(HomeStatus("0", "100", "100"))
        }).also { runBlocking { it.refresh() } }
        private val density = Density(1f, scale)
        val scene = ImageComposeScene(width, if (scale > 1f) 2400 else 1700,
            density = density, coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(dark, false) {
                CompositionLocalProvider(LocalDensity provides density, LocalHomeSchedule provides schedule) {
                    Surface(Modifier.fillMaxSize()) {
                        HomeWorkspace(model, PlatformInfo(PlatformFamily.MacOS, "fixture", isWindows = true),
                            expanded = width >= 800, homework = emptyList(), exams = emptyList(),
                            phyVlabEvents = events, currentWeek = 1, now = instant?.toLocalDateTime(displayZone) ?: f.now, timeZone = displayZone,
                            nowInstant = instant ?: f.now.toInstant(f.zone),
                            isAgendaLoading = mode == "loading", onOpenMailbox = {}, onOpenHomework = { opened++ },
                            onOpenExams = {}, changes = emptyList(), onClearAllChanges = {}, onClearChangeDomain = {},
                            onOpenChangeDomain = {}, holdNetwork = true)
                    }
                }
            }
        }
        fun pump(repeat: Int = 5) { repeat(repeat) { scene.render(System.nanoTime()).close(); Thread.sleep(10) } }
        fun clickText(label: String) {
            val target = texts().first { it.text == label }.node.boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Press, target)
            scene.sendPointerEvent(PointerEventType.Release, target)
        }
        private fun nodes(): List<SemanticsNode> {
            fun collect(node: SemanticsNode): List<SemanticsNode> =
                listOf(node) + node.children.flatMap(::collect)
            return scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
        }
        fun texts(): List<TextNode> = nodes().mapNotNull { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.joinToString("\n") { it.text }?.let {
                TextNode(it, node)
            }
        }
        fun selectDay(label: String) {
            val target = nodes().single { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith(label) }
            }.boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Press, target)
            scene.sendPointerEvent(PointerEventType.Release, target)
            scene.render(System.nanoTime()).close()
        }
        fun buttons() = texts().filter { it.text == "查看作业" }.sortedBy { it.node.boundsInRoot.top }
        fun assertCategories(discount: Boolean, deadline: Boolean) {
            val texts = texts()
            val discounts = texts.filter { it.text == "48 小时内有 1 项待完成作业开始折扣" }
            // 无课时 48 小时截止升格为首屏锚点：标题与计数分开，不再用旧的一句式文案。
            val deadlines = texts.filter { it.text == "48 小时内截止" }
            assertEquals(if (discount) 1 else 0, discounts.size)
            assertEquals(if (deadline) 1 else 0, deadlines.size)
            assertEquals(listOf(discount, deadline).count { it }, buttons().size)
            assertTrue(texts.none { it.text.startsWith("展开其余") }, "不超过 3 项不显示展开按钮")
            if (discount && deadline) assertTrue(
                deadlines.single().node.boundsInRoot.bottom < discounts.single().node.boundsInRoot.top,
                "无课时截止锚点必须显示在折扣上方，宽窗口也不能并排",
            )
            for (item in discounts + deadlines + buttons()) {
                val bounds = item.node.boundsInRoot
                assertTrue(bounds.left >= 0f && bounds.right <= width + 1f, "窄窗口与大字号不得横向溢出：$bounds")
            }
        }
        fun capture(name: String) {
            val image = scene.render(System.nanoTime())
            try {
                val data = image.encodeToData(EncodedImageFormat.PNG)!!
                try { output.mkdirs(); File(output, "$name.png").writeBytes(data.bytes) } finally { data.close() }
            } finally { image.close() }
        }
        fun close() = scene.close()
    }
}
