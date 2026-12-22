package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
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
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRepository
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryLoan
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryReminder
import team.bjtuss.bjtuselfservice.shared.data.library.libraryReminder
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeStatus
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment

/** 首页 48 小时卡：四项混合来源、统一日期格式，以及窄屏/深色下的展开收起。 */
class HomeDueSoonCardUiTest {
    private val zone = TimeZone.of("Asia/Shanghai")
    private val now = LocalDateTime(2026, 12, 12, 10, 0)
    private val output = File(
        System.getenv("BJTU_HOME_DUE_SOON_UI_OUTPUT") ?: "../.artifacts/home-due-soon-card/ui",
    )
    private val homeworkItems = listOf(
        homeworkItem("面向对象程序设计（C++）", "08-3 综合实验报告", "2026-12-13 00:00"),
        homeworkItem("编译原理（双语）", "Project 2 语法分析器实现", "2026-12-14 00:00"),
    )
    private val manualAssignments = listOf(
        manualAssignment("manual_fixture_0001", "离散数学I", "本周作业", LocalDateTime(2026, 12, 12, 20, 0)),
        manualAssignment("manual_fixture_0002", "大学英语", "准备课堂展示", LocalDateTime(2026, 12, 13, 12, 0)),
    )
    private val itemTitles = listOf("本周作业", "08-3 综合实验报告", "准备课堂展示", "Project 2 语法分析器实现")
    private val dueTexts = listOf(
        "12月12日 20:00 · 周六",
        "12月12日 24:00 · 周六",
        "12月13日 12:00 · 周日",
        "12月13日 24:00 · 周日",
    )

    @Test
    fun mixedSourcesUseUnifiedDatesAndExpandInNarrowLightAndDark() = SwingUtilities.invokeAndWait {
        for (dark in listOf(false, true)) for (scale in listOf(1f, 1.6f)) {
            var openedHome = 0
            var openedManual = 0
            val scene = scene(dark, scale, onOpenHomework = { openedHome++ }, onOpenManual = { openedManual++ })
            try {
                pump(scene)
                val collapsed = texts(scene)
                assertEquals("最近截止 · 12月12日 20:00 · 周六", collapsed.single { it.text.startsWith("最近截止") }.text)
                itemTitles.take(3).forEach { assertTrue(it in collapsed.map(TextNode::text), "折叠态应显示 $it") }
                assertTrue(itemTitles.last() !in collapsed.map(TextNode::text), "折叠态不应显示第 4 项")
                dueTexts.take(3).forEach { assertTrue(it in collapsed.map(TextNode::text), "折叠态应统一日期 $it") }
                assertTrue(collapsed.any { it.text == "展开其余 1 项" })
                assertTrue(collapsed.none { it.text == "收起" })
                if (scale == 1f) capture(scene, "375-${if (dark) "dark" else "light"}-collapsed")

                clickText(scene, "展开其余 1 项")
                pump(scene, 30)
                val expanded = texts(scene)
                itemTitles.forEach { assertTrue(it in expanded.map(TextNode::text), "展开后应显示 $it") }
                dueTexts.forEach { assertTrue(it in expanded.map(TextNode::text), "展开后日期必须统一为 $it") }
                assertEquals(2, expanded.count { it.text == "手动添加" }, "两行手动作业各一枚来源胶囊")
                assertEquals(2, expanded.count { it.text == "课程平台" }, "两行课程平台作业各一枚来源胶囊")
                assertTrue(expanded.any { it.text == "收起" })
                assertTrue(expanded.none { it.text == "展开其余 1 项" })
                assertEquals(0, openedHome, "展开不得误触查看作业")
                assertEquals(0, openedManual, "展开不得误触手动作业详情")
                if (scale == 1f) {
                    expanded.filter {
                        it.text in itemTitles || it.text in dueTexts || it.text.startsWith("最近截止") ||
                            it.text in setOf("手动添加", "课程平台", "查看作业", "收起")
                    }.forEach {
                        val bounds = it.node.boundsInRoot
                        assertTrue(bounds.left >= 0f && bounds.right <= 375f + 1f, "窄屏不得横向溢出：${it.text} $bounds")
                    }
                    capture(scene, "375-${if (dark) "dark" else "light"}-expanded")
                }

                clickText(scene, "收起")
                val start = System.nanoTime()
                while (itemTitles.last() in texts(scene).map(TextNode::text) && System.nanoTime() - start < 2_000_000_000L) {
                    pump(scene, 1)
                }
                val collapsedAgain = texts(scene)
                assertTrue(itemTitles.last() !in collapsedAgain.map(TextNode::text))
                assertTrue(collapsedAgain.any { it.text == "展开其余 1 项" })
                assertEquals(0, openedHome, "收起不得误触查看作业")
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun bookOnlyDeadlineOpensLibraryFromBothLists() = SwingUtilities.invokeAndWait {
        val loan = LibraryLoan(1, title = "轨道交通概论", dueDate = "2026-12-12")
        for ((width, dark, scale) in listOf(Triple(375, false, 1f), Triple(375, true, 1.6f), Triple(960, true, 1f))) {
            val reminder = mutableStateOf(libraryReminder(listOf(loan), now.date))
            var opened = 0
            val scene = scene(
                dark, scale, onOpenHomework = { error("不应进入作业页") }, onOpenManual = {},
                width = width, homework = emptyList(), manual = emptyList(),
                reminder = { reminder.value }, onOpenLibrary = { opened++ },
            )
            try {
                pump(scene)
                val labels = texts(scene).map { it.text }
                assertTrue("1 项待完成" in labels && "归还所需图书" in labels)
                assertTrue("最近截止 · 12月12日 · 周六" in labels)
                assertTrue("有 1 本图书待归还" in labels)
                assertTrue("查看借阅" in labels && "查看作业" !in labels)
                val row = nodes(scene).single { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                        .any { it.startsWith("归还所需图书，轨道交通概论") }
                }
                capture(scene, "library-$width-$scale")
                clickText(scene, "轨道交通概论")
                pump(scene)
                assertEquals(1, opened)
                val center = row.boundsInRoot.center
                scene.sendPointerEvent(PointerEventType.Press, center)
                scene.sendPointerEvent(PointerEventType.Release, center)
                pump(scene)
                assertEquals(2, opened)
                clickText(scene, "查看借阅")
                pump(scene)
                assertEquals(3, opened)

                // 同一个首页实例，借阅数不变。续借后更新原日期数字并移除 48 小时提醒。
                fun todayBadge() = nodes(scene).flatMap {
                    it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                }.single { it.startsWith("12月12日星期六") }
                assertTrue("待完成 1 项" in todayBadge())
                reminder.value = libraryReminder(listOf(loan.copy(dueDate = "2027-01-12")), now.date)
                pump(scene, 30)
                assertTrue("待完成 0 项" in todayBadge())
                assertTrue(texts(scene).none { it.text == "48 小时内截止" || it.text == "轨道交通概论" })
                assertTrue(nodes(scene).none { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                        .any { it.startsWith("归还所需图书") }
                })
                capture(scene, "renewed-$width-$scale")
            } finally {
                scene.close()
            }
        }
    }

    private data class TextNode(val text: String, val node: SemanticsNode)

    private fun scene(
        dark: Boolean,
        scale: Float,
        onOpenHomework: () -> Unit,
        onOpenManual: () -> Unit,
        width: Int = 375,
        homework: List<Homework> = homeworkItems,
        manual: List<ManualAssignment> = manualAssignments,
        reminder: () -> LibraryReminder? = { null },
        onOpenLibrary: () -> Unit = {},
    ): ImageComposeScene {
        val model = HomeScreenModel(object : HomeStatusRepository {
            override fun load(): HomeStatus? = null
            override suspend fun refresh(): HomeStatusRefreshResult =
                HomeStatusRefreshResult.Success(HomeStatus("0", "100", "100"))
        })
        val density = Density(1f, scale)
        return ImageComposeScene(
            width = width,
            height = if (scale > 1f) 2600 else 1800,
            density = density,
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(dark, false) {
                Surface(Modifier.fillMaxSize()) {
                    HomeWorkspace(
                        model = model,
                        platform = PlatformInfo(PlatformFamily.MacOS, "fixture", isWindows = true),
                        expanded = width >= 720,
                        libraryReminder = reminder(),
                        onOpenBookReturn = onOpenLibrary,
                        homework = homework,
                        exams = emptyList(),
                        phyVlabEvents = emptyList(),
                        currentWeek = 1,
                        now = now,
                        timeZone = zone,
                        isAgendaLoading = false,
                        onOpenMailbox = {},
                        onOpenHomework = onOpenHomework,
                        onOpenExams = {},
                        changes = emptyList(),
                        onClearAllChanges = {},
                        onClearChangeDomain = {},
                        onOpenChangeDomain = {},
                        manualAssignments = manual,
                        onOpenManual = { onOpenManual() },
                    )
                }
            }
        }
    }

    private fun pump(scene: ImageComposeScene, repeat: Int = 8) {
        repeat(repeat) {
            scene.render(System.nanoTime()).close()
            Thread.sleep(16)
        }
    }

    private fun clickText(scene: ImageComposeScene, label: String) {
        val center = texts(scene).first { it.text == label }.node.boundsInRoot.center
        scene.sendPointerEvent(PointerEventType.Press, Offset(center.x, center.y))
        scene.sendPointerEvent(PointerEventType.Release, Offset(center.x, center.y))
    }

    private fun texts(scene: ImageComposeScene): List<TextNode> = nodes(scene).mapNotNull { node ->
        node.config.getOrNull(SemanticsProperties.Text)
            ?.joinToString("\n") { it.text }
            ?.let { TextNode(it, node) }
    }

    private fun nodes(scene: ImageComposeScene): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> =
            listOf(node) + node.children.flatMap(::collect)
        return scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    private fun capture(scene: ImageComposeScene, name: String) {
        val image = scene.render(System.nanoTime())
        try {
            val data = image.encodeToData(EncodedImageFormat.PNG)!!
            try {
                output.mkdirs()
                File(output, "$name.png").writeBytes(data.bytes)
            } finally {
                data.close()
            }
        } finally {
            image.close()
        }
    }

    private fun homeworkItem(courseName: String, title: String, endTime: String): Homework = Homework(
        upId = title.hashCode(),
        idSnId = null,
        score = "",
        userId = 1,
        courseId = title.hashCode(),
        courseName = courseName,
        title = title,
        content = "",
        createDate = "2026-12-01 00:00",
        endTime = endTime,
        openDate = "2026-12-01 00:00",
        status = 0,
        submitCount = 0,
        allCount = 0,
        subStatus = "未提交",
        scoreId = 0,
        homeworkType = 0,
    )

    private fun manualAssignment(
        id: String,
        courseName: String,
        title: String,
        due: LocalDateTime,
    ): ManualAssignment {
        val dueEpoch = due.toInstant(zone).epochSeconds
        return ManualAssignment(
            id = id,
            courseId = 1,
            courseName = courseName,
            title = title,
            project = "",
            dueEpoch = dueEpoch,
            createdAt = dueEpoch - 3600,
            updatedAt = dueEpoch - 3600,
            revision = "${id}_rev",
            deleted = false,
        )
    }
}
