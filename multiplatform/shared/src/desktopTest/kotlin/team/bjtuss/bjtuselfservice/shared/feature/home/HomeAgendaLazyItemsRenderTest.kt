package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.time.Duration.Companion.hours
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRepository
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeStatus
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabEvent

/**
 * Wave D 第二批 · 首页周历排版与懒化回归：
 * 1. 周历卡片内距统一 16 / 14.dp，日期标题与事件组之间有呼吸；
 * 2. 当日各条事件是独立的 Lazy item——80 条事件只组合视口内的几条；
 * 3. 30 秒时钟只在 Hero 锚点那一项里读取。
 */
class HomeAgendaLazyItemsRenderTest {
    private val zone = TimeZone.of("Asia/Shanghai")
    private val now = LocalDateTime(2026, 12, 3, 10, 0)

    @Test fun noMoreCoursesWaitsForTheScheduleAndStaysDuringAgendaRefresh() = SwingUtilities.invokeAndWait {
        val hasSchedule = mutableStateOf(false)
        val loading = mutableStateOf(false)
        val events = mutableStateOf(emptyList<PhyVlabEvent>())
        val model = HomeScreenModel(object : HomeStatusRepository {
            override fun load(): HomeStatus? = null
            override suspend fun refresh() =
                HomeStatusRefreshResult.Success(HomeStatus("0", "100", "100"))
        })
        val scene = ImageComposeScene(540, 900, coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                HomeWorkspace(
                    model = model,
                    platform = PlatformInfo(PlatformFamily.Android, "fixture"),
                    expanded = false,
                    homework = emptyList(),
                    exams = emptyList(),
                    phyVlabEvents = events.value,
                    currentWeek = 14,
                    now = now,
                    timeZone = zone,
                    isAgendaLoading = loading.value,
                    hasCourseSchedule = hasSchedule.value,
                    hasCachedAgenda = hasSchedule.value,
                    onOpenMailbox = {},
                    onOpenHomework = {},
                    onOpenExams = {},
                    changes = emptyList(),
                    onClearAllChanges = {},
                    onClearChangeDomain = {},
                    onOpenChangeDomain = {},
                )
            }
        }
        try {
            // 空态改为小花横幅后，主行是随机歌词；副行「今天全天无课」是稳定的课表事实。
            val label = "今天全天无课"
            scene.render(System.nanoTime()).close()
            assertTrue(scene.matchingText(label).isEmpty())
            hasSchedule.value = true
            scene.render(System.nanoTime()).close()
            val initialBounds = scene.textNode(label).boundsInRoot
            for (busy in listOf(true, false)) {
                loading.value = busy
                scene.render(System.nanoTime()).close()
                assertEquals(initialBounds, scene.textNode(label).boundsInRoot)
            }
            val pending = PhyVlabEvent("activity-72-7-due", "物理在线示例", "", (now.toInstant(zone) + 3.hours).epochSeconds)
            loading.value = true
            events.value = listOf(pending)
            scene.render(System.nanoTime()).close()
            assertTrue(scene.matchingText("1 项待完成").isNotEmpty())
            events.value = listOf(pending.copy(submitted = true))
            scene.render(System.nanoTime()).close()
            assertTrue(scene.matchingText("1 项待完成").isEmpty())
            assertEquals(initialBounds, scene.textNode(label).boundsInRoot)
        } finally {
            scene.close()
        }
    }

    @Test fun denseDayOnlyComposesVisibleEventsAndScrollsToTheLastOne() = SwingUtilities.invokeAndWait {
        val homework = (1..80).map { index ->
            Homework(
                id = index, upId = index, idSnId = null, score = "", userId = 0, courseId = index,
                courseName = "示例课程 $index", title = "第 $index 章 · 作业", content = "",
                createDate = "", endTime = "2026-12-03 23:59", openDate = "", status = 0,
                submitCount = 0, allCount = 1, subStatus = "未提交", scoreId = 0, homeworkType = 2,
            )
        }
        val model = HomeScreenModel(object : HomeStatusRepository {
            override fun load(): HomeStatus? = null
            override suspend fun refresh(): HomeStatusRefreshResult =
                HomeStatusRefreshResult.Success(HomeStatus("0", "100", "100"))
        })
        runBlocking { model.refresh() }
        val density = Density(1f)
        val scene = ImageComposeScene(390, 844, density = density, coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                CompositionLocalProvider(LocalDensity provides density) {
                    Surface(Modifier.fillMaxSize()) {
                        HomeWorkspace(
                            model = model,
                            platform = PlatformInfo(PlatformFamily.MacOS, "fixture", isWindows = true),
                            expanded = false,
                            homework = homework,
                            exams = emptyList(),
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
                            holdNetwork = true,
                        )
                    }
                }
            }
        }
        try {
            repeat(8) { scene.render(1_000_000_000L + it * 16_000_000L).close() }

            // 1) 周历卡片内距 16.dp：页面 16 + 卡片 16 = 32。
            val weekTitle = scene.textNode("第 14 教学周")
            val dayCells = scene.nodes().filter { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)
                    .orEmpty().any { it.contains("日星期") && it.contains("待完成") }
            }
            assertEquals(7, dayCells.size, "一周七天都是日期格")
            assertEquals(32f, dayCells.minOf { it.boundsInRoot.left }, 0.6f, "日期格距页面左缘 = 页面 16 + 卡片 16")
            assertEquals(390f - 32f, dayCells.maxOf { it.boundsInRoot.right }, 0.6f, "日期格正好铺满卡片内容宽度")
            assertTrue(dayCells.all { it.boundsInRoot.top > weekTitle.boundsInRoot.bottom }, "日期格在周标题下方")

            // 2) 日期标题与当日事件分成独立项：标题在列表里，事件按需懒加载。
            val header = scene.textNode("12月3日 · 星期四")
            assertTrue(header.boundsInRoot.top > weekTitle.boundsInRoot.bottom, "日期标题在周历卡下方")
            val composedEvents = scene.nodes().count { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.endsWith("· 作业") }
            }
            assertTrue(composedEvents in 1..25, "80 条事件只应组合视口内的几条，实际 $composedEvents")
            assertTrue(scene.matchingText("第 80 章 · 作业").isEmpty(), "远端事件在滚动前不参与组合")

            // 3) 滑到底部，最后一条事件确实出现（懒化没有把尾部条目丢掉）。
            repeat(90) {
                scene.sendPointerEvent(PointerEventType.Scroll, Offset(180f, 600f), scrollDelta = Offset(0f, 320f))
                scene.render(2_000_000_000L + it * 16_000_000L).close()
            }
            repeat(6) { scene.render(4_000_000_000L + it * 16_000_000L).close() }
            assertTrue(scene.matchingText("第 80 章 · 作业").isNotEmpty(), "滚到底能看到最后一条事件")
        } finally {
            scene.close()
        }
    }

    @Test fun thirtySecondClockIsReadOnlyInsideTheHeroAnchor() {
        val source = repoFile(
            "multiplatform/shared/src/commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/feature/home/HomeScreen.kt",
        ).readText()
        val occurrences = Regex("rememberHomeSchoolTime\\(").findAll(source).count()
        assertEquals(1, occurrences, "30 秒时钟只能在首页锚点一处读取，否则 tick 会重组周历与日事件列表")
        val anchorStart = source.indexOf("fun HomeAnchorSection(")
        val clockIndex = source.indexOf("rememberHomeSchoolTime(")
        assertTrue(anchorStart in 0 until clockIndex, "时钟读取必须落在 HomeAnchorSection 里")
        assertTrue(
            "private fun " !in source.substring(anchorStart, clockIndex),
            "HomeAnchorSection 与时钟读取之间不能插进别的函数",
        )
        val workspaceStart = source.indexOf("fun HomeWorkspace(")
        assertTrue(workspaceStart in 0 until anchorStart)
        assertTrue(
            "rememberHomeSchoolTime(" !in source.substring(workspaceStart, anchorStart),
            "HomeWorkspace 自己不得读取 30 秒时钟",
        )
    }

    private fun repoFile(path: String): File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "AGENTS.md").isFile }
        .resolve(path)

    private fun ImageComposeScene.textNode(text: String): SemanticsNode =
        nodes().first { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
        }

    private fun ImageComposeScene.matchingText(text: String): List<SemanticsNode> = nodes().filter { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}
