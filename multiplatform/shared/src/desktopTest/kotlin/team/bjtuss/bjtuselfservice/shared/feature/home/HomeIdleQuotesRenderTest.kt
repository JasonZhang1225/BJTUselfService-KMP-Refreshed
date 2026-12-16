package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import javax.swing.SwingUtilities
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRepository
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeStatus
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabEvent
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.heroCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas

/**
 * 首页两种空闲形态的可视与交互回归：
 * 1. 375dp 窄屏下导出浅紫、暖桃、深色三种主题的形态 A（48h 卡内嵌小花与两行框）
 *    与形态 B（纯空态横幅）渲染图；
 * 2. 点小花或内嵌文案框只换句，不误触下方列表项或「查看作业」。
 */
class HomeIdleQuotesRenderTest {
    private val zone = TimeZone.of("Asia/Shanghai")
    private val now = LocalDateTime(2026, 12, 9, 15, 30)
    private val output = File(
        System.getenv("BJTU_HOME_IDLE_UI_OUTPUT")
            ?: "../.artifacts/home-morphing-flower/ui",
    )

    @Test fun exportsBothFormsAcrossThreeThemesAt375Dp() = SwingUtilities.invokeAndWait {
        val themes = listOf(
            Triple("light-purple", "parliament", false),
            Triple("warm-peach", "sunrise", false),
            Triple("dark", "bjtublue", true),
        )
        for ((name, paletteId, dark) in themes) {
            renderForm(
                dark = dark,
                paletteId = paletteId,
                deadline = true,
                outputName = "form-a-deadline-$name",
            )
            renderForm(
                dark = dark,
                paletteId = paletteId,
                deadline = false,
                outputName = "form-b-empty-$name",
            )
        }
    }

    @Test fun longestQuotesStayOnOneLineAt375DpAndExportComparison() = SwingUtilities.invokeAndWait {
        val urgentText = renderHomeIdleQuote(LongestUrgentTemplate, courseCount = 0, ddlCount = 1)
        val heavyText = renderHomeIdleQuote(LongestHeavyTemplate, courseCount = 4, ddlCount = 0)
        val themes = listOf(
            Triple("light-purple", "parliament", false),
            Triple("warm-peach", "sunrise", false),
            Triple("dark", "bjtublue", true),
        )
        for ((name, paletteId, dark) in themes) {
            val scene = longestScene(dark, paletteId, Density(2f))
            try {
                renderAndCapture(scene, "longest-$name")
            } finally {
                scene.close()
            }
        }

        // 375dp / 常规字体下的单行证据：文案节点高度远小于两行。
        val measured = longestScene(dark = false, paletteId = "parliament", density = Density(1f))
        try {
            renderFrames(measured)
            val urgent = measured.textNode(urgentText).boundsInRoot
            val heavy = measured.textNode(heavyText).boundsInRoot
            assertTrue(urgent.height < 30f, "形态 A 主行必须单行，实际 ${urgent.height}dp")
            assertTrue(heavy.height < 30f, "形态 B 主行必须单行，实际 ${heavy.height}dp")
            // 形态 A 文案可用宽 = 375 - 页面 32 - 卡片 32 - 内框 24 = 287dp。
            assertTrue(urgent.width <= 292f, "形态 A 最长句不得溢出：${urgent.width}dp")
            // 形态 B 文案可用宽 = 375 - 页面 32 - 花 38 - 间距 12 = 293dp。
            assertTrue(heavy.width <= 298f, "形态 B 最长句不得溢出：${heavy.width}dp")
        } finally {
            measured.close()
        }
    }

    @Test fun exportsWideDesktopLayoutForBothForms() = SwingUtilities.invokeAndWait {
        renderForm(
            dark = false,
            paletteId = "parliament",
            deadline = true,
            outputName = "desktop-wide-deadline",
            widthDp = 900,
            heightDp = 650,
            density = Density(1.5f),
        )
        renderForm(
            dark = false,
            paletteId = "parliament",
            deadline = false,
            outputName = "desktop-wide-empty",
            widthDp = 900,
            heightDp = 650,
            density = Density(1.5f),
        )
    }

    @Test fun tappingFlowerOrQuoteBoxChangesSentenceWithoutNavigating() = SwingUtilities.invokeAndWait {
        val deadline = deadlineEvent()
        var openedDetail = 0
        var openedHomework = 0
        val fixture = Fixture(
            events = listOf(deadline),
            widthDp = 375,
            openedDetail = { openedDetail++ },
            openedHomework = { openedHomework++ },
        )
        try {
            fixture.settle()
            val expected = HomeIdleQuotePools.urgentDdl
                .map { renderHomeIdleQuote(it, courseCount = 0, ddlCount = 1) }
                .toSet()
            val before = fixture.quoteText(expected)
            val secondaryBefore = fixture.textNode("今天全天无课").boundsInRoot
            val flower = fixture.flowerNode()
            fixture.click(flower.boundsInRoot.center)
            fixture.settle()
            val afterFlower = fixture.quoteText(expected)
            assertNotEquals(before, afterFlower, "点小花必须换一句")
            assertEquals(
                secondaryBefore,
                fixture.textNode("今天全天无课").boundsInRoot,
                "主行长短句切换后，副行与整张卡片高度不得跳变",
            )
            assertEquals(0, openedDetail, "点小花不得打开作业详情")
            assertEquals(0, openedHomework, "点小花不得跳到作业列表")

            val quoteNode = fixture.textNode(afterFlower)
            fixture.click(quoteNode.boundsInRoot.center)
            fixture.settle()
            val afterBox = fixture.quoteText(expected)
            assertNotEquals(afterFlower, afterBox, "点内嵌文案框必须换一句")
            assertEquals(0, openedDetail, "点文案框不得打开作业详情")
            assertEquals(0, openedHomework, "点文案框不得跳到作业列表")
        } finally {
            fixture.close()
        }
    }

    private fun renderForm(
        dark: Boolean,
        paletteId: String,
        deadline: Boolean,
        outputName: String,
        widthDp: Int = 375,
        heightDp: Int = 750,
        density: Density = Density(2f),
    ) {
        val scene = ImageComposeScene(
            width = (widthDp * density.density).toInt(),
            height = (heightDp * density.density).toInt(),
            density = density,
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(dark, false, paletteId = paletteId) {
                CompositionLocalProvider(LocalHomeSchedule provides HomeSchedulePresentation()) {
                    Surface(Modifier.fillMaxSize()) {
                        HomeWorkspace(
                            model = model(),
                            platform = PlatformInfo(PlatformFamily.MacOS, "fixture", isWindows = true),
                            expanded = widthDp >= 800,
                            homework = emptyList(),
                            exams = emptyList(),
                            phyVlabEvents = if (deadline) listOf(deadlineEvent()) else emptyList(),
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
                        )
                    }
                }
            }
        }
        try {
            var frame = 1_000_000_000L
            repeat(4) {
                frame += 16_000_000L
                scene.render(frame).close()
            }
            val image = scene.render(frame + 16_000_000L)
            try {
                val data = image.encodeToData(EncodedImageFormat.PNG)!!
                try {
                    output.mkdirs()
                    File(output, "$outputName.png").writeBytes(data.bytes)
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

    @Test
    fun disablingQuotesRendersOnlyFactLineWithoutSecondary() = SwingUtilities.invokeAndWait {
        val deck = HomeIdleQuoteDeck(Random(1))
        val scene = ImageComposeScene(
            width = 390,
            height = 180,
            density = Density(1f),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(false, false, paletteId = null) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                    HomeIdleEmptyBanner(
                        scene = HomeIdleScene(
                            bucket = HomeIdleBucket.FINISHED_TODAY,
                            day = LocalDate(2026, 12, 12),
                            courseCount = 3,
                            ddlCount = 0,
                            secondaryText = "点小花换一句",
                            factText = "今日 3 节课已全部结束",
                        ),
                        deck = deck,
                        quotesEnabled = false,
                    )
                }
            }
        }
        try {
            renderFrames(scene)
            val texts = scene.semanticsOwners
                .flatMap { owner ->
                    fun collect(node: SemanticsNode): List<String> =
                        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                            node.children.flatMap(::collect)
                    collect(owner.unmergedRootSemanticsNode)
                }
            assertTrue("今日 3 节课已全部结束" in texts, "关闭后显示第一行样式的事实文案")
            assertTrue("点小花换一句" !in texts, "关闭后不再显示重复副行")
        } finally {
            scene.close()
        }
    }

    private fun model() = HomeScreenModel(object : HomeStatusRepository {
        override fun load(): HomeStatus? = null
        override suspend fun refresh(): HomeStatusRefreshResult =
            HomeStatusRefreshResult.Success(HomeStatus("0", "100", "100"))
    })

    private fun deadlineEvent() = PhyVlabEvent(
        id = "activity-1-1-due",
        title = "实验报告",
        dateText = "",
        dayTimestamp = (now.toInstant(zone) + 6.hours).epochSeconds,
    )

    private fun longestScene(dark: Boolean, paletteId: String, density: Density): ImageComposeScene =
        ImageComposeScene(
            width = (375 * density.density).toInt(),
            height = (420 * density.density).toInt(),
            density = density,
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(dark, false, paletteId = paletteId) {
                LongestQuoteShowcase()
            }
        }

    @Composable
    private fun LongestQuoteShowcase() {
        val colors = MaterialTheme.colorScheme
        val deck = remember { deckStartingWith(HomeIdleBucket.FINISHED_HEAVY_DAY, LongestHeavyTemplate) }
        Surface(Modifier.fillMaxSize(), color = colors.pageCanvas) {
            Column(
                Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    color = colors.heroCard,
                    shape = RoundedCornerShape(ExpressiveCorners.anchor),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "48 小时内截止",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.onPrimaryContainer,
                                )
                                Text(
                                    "1 项待完成",
                                    style = MaterialTheme.typography.displaySmallEmphasized,
                                    color = colors.onPrimaryContainer,
                                )
                                Text(
                                    "最近截止 · 12月09日 20:00 · 周三",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onPrimaryContainer,
                                )
                            }
                            HomeDeadlineFlowerButton(
                                bucket = HomeIdleBucket.URGENT_DDL,
                                tapSignal = 0,
                                onClick = {},
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        HomeIdleQuoteBox(
                            quoteTemplate = LongestUrgentTemplate,
                            courseCount = 0,
                            ddlCount = 1,
                            secondaryText = "今日 4 节课已全部结束",
                            hero = true,
                            headerColor = colors.heroCard,
                            onTap = {},
                        )
                    }
                }
                HomeIdleEmptyBanner(
                    scene = HomeIdleScene(
                        bucket = HomeIdleBucket.FINISHED_HEAVY_DAY,
                        day = LocalDate(2026, 12, 9),
                        courseCount = 4,
                        ddlCount = 0,
                        secondaryText = "今日 4 节课已全部结束",
                    ),
                    deck = deck,
                )
            }
        }
    }

    /** 找一个随机种子，让该分桶首句正好是验收用的最长句。 */
    private fun deckStartingWith(bucket: HomeIdleBucket, template: String): HomeIdleQuoteDeck {
        val pool = HomeIdleQuotePools.forBucket(bucket)
        require(template in pool) { "template must belong to $bucket" }
        val seed = generateSequence(0) { it + 1 }.take(10_000).first { seed ->
            HomeIdleQuoteBag(pool, Random(seed)).nextTemplate() == template
        }
        return HomeIdleQuoteDeck(Random(seed))
    }

    private fun renderFrames(scene: ImageComposeScene): Long {
        var frame = 1_000_000_000L
        repeat(6) {
            frame += 16_000_000L
            scene.render(frame).close()
        }
        return frame
    }

    private fun renderAndCapture(scene: ImageComposeScene, name: String) {
        val frame = renderFrames(scene)
        val image = scene.render(frame + 16_000_000L)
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

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> =
            listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    private fun ImageComposeScene.textNode(text: String): SemanticsNode = nodes().first { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
    }

    private companion object {
        /** 清单里最长的两类主行，用于 375dp 单行验收。 */
        const val LongestUrgentTemplate = "先别急着干这杯，还有 {ddlCount} 项作业盯着你"
        const val LongestHeavyTemplate = "昨日一去不复回，{count} 节课终于熬完啦 哦吔"
    }

    private inner class Fixture(
        events: List<PhyVlabEvent>,
        widthDp: Int,
        openedDetail: () -> Unit,
        openedHomework: () -> Unit,
    ) {
        private var frame = 0L
        val scene = ImageComposeScene(
            width = widthDp,
            height = 900,
            density = Density(1f),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(false, false, paletteId = "parliament") {
                CompositionLocalProvider(LocalHomeSchedule provides HomeSchedulePresentation()) {
                    Surface(Modifier.fillMaxSize()) {
                        HomeWorkspace(
                            model = model(),
                            platform = PlatformInfo(PlatformFamily.MacOS, "fixture", isWindows = true),
                            expanded = false,
                            homework = emptyList(),
                            exams = emptyList(),
                            phyVlabEvents = events,
                            currentWeek = 14,
                            now = now,
                            timeZone = zone,
                            isAgendaLoading = false,
                            onOpenMailbox = {},
                            onOpenHomework = { openedHomework() },
                            onOpenHomeworkDetail = { openedDetail() },
                            onOpenExams = {},
                            changes = emptyList(),
                            onClearAllChanges = {},
                            onClearChangeDomain = {},
                            onOpenChangeDomain = {},
                            hasCachedAgenda = true,
                            hasCourseSchedule = true,
                        )
                    }
                }
            }
        }

        fun settle() {
            repeat(20) {
                frame += 16_000_000L
                scene.render(frame).close()
            }
        }

        fun nodes(): List<SemanticsNode> {
            fun collect(node: SemanticsNode): List<SemanticsNode> =
                listOf(node) + node.children.flatMap(::collect)
            return scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
        }

        fun quoteText(expected: Set<String>): String =
            nodes().mapNotNull { node ->
                node.config.getOrNull(SemanticsProperties.Text)
                    ?.joinToString("\n") { it.text }
            }.single { it in expected }

        fun textNode(text: String): SemanticsNode = nodes().first { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
        }

        fun flowerNode(): SemanticsNode = nodes().first { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)
                .orEmpty().any { it == "点小花换一句" }
        }

        fun click(position: Offset) {
            scene.sendPointerEvent(PointerEventType.Press, position)
            scene.sendPointerEvent(PointerEventType.Release, position)
        }

        fun close() = scene.close()
    }
}
