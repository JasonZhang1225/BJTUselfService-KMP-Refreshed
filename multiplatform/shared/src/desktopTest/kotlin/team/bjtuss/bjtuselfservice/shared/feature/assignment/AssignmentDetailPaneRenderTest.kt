package team.bjtuss.bjtuselfservice.shared.feature.assignment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.io.File
import javax.swing.SwingUtilities
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabActivity
import team.bjtuss.bjtuselfservice.shared.feature.citel.CitelTask
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.files.UnavailableFileGateway
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 宽屏右栏的视觉回归：详情直接落在 pageCanvas 上、按内容分段白卡、顶部操作栏与列表齐平，
 * 且右栏不再重复消费顶栏净空（历史上因此出现「忽略这项作业」下方大段空白）。
 */
class AssignmentDetailPaneRenderTest {
    @Test fun wideDetailPaneSitsOnCanvasWithoutDoubleTopClearance() = SwingUtilities.invokeAndWait {
        val homework = Homework(upId = 1, idSnId = null, score = "", userId = 0, courseId = 1, courseName = "数据结构",
            title = "链表的实现与遍历", content = "", createDate = "", endTime = "2099-10-18 23:59",
            openDate = "2026-10-07 00:00", status = 0, submitCount = 3, allCount = 60, subStatus = "未提交", scoreId = 0, homeworkType = 0)
        val items = aggregateAssignments(listOf(homework),
            listOf(PhyVlabActivity(2, 2, "大学物理", "物理在线实验", "作业", "")),
            listOf(CitelTask(3, 3, "程序设计", "CITEL 编程练习", "", true)))
        val (cache, completion) = renderCompletionStore()
        var heroTop by mutableStateOf(-1f)
        val scene = ImageComposeScene(1200, 840, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                Surface(Modifier.fillMaxSize()) {
                    // 模拟页面级顶栏净空：右栏应当只消费一次。
                    CompositionLocalProvider(
                        LocalTopBarClearance provides 56.dp,
                        LocalBottomBarClearance provides 0.dp,
                        LocalAssignmentCompletionStore provides completion,
                    ) {
                        AggregatedAssignmentWorkspace(
                            items, emptyList(), null, {}, {}, {}, false, {},
                            Modifier.fillMaxSize(), expanded = true,
                            fileGateway = UnavailableFileGateway,
                            markdown = { "# 链表的实现与遍历" },
                            selectedKey = items.first().key,
                            detailContent = { item ->
                                Column(
                                    Modifier.fillMaxSize().padding(horizontal = 24.dp).padding(top = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(Modifier.onGloballyPositioned { heroTop = it.positionInRoot().y }) {
                                        AssignmentDetailHeroCard(
                                            courseLabel = item.courseName,
                                            title = "链表的实现与遍历",
                                            sourceLabel = item.source.displayLabel,
                                            statusLabel = "未提交",
                                            statusRole = null,
                                            deadlineLabel = "2099-10-18 23:59",
                                        )
                                    }
                                    AssignmentDetailSectionCard(title = "作业信息") {
                                        Text("课程 · 数据结构", style = MaterialTheme.typography.bodyLarge)
                                        Text("类型 · 个人作业", style = MaterialTheme.typography.bodyLarge)
                                        Text("截止时间 · 2099-10-18 23:59", style = MaterialTheme.typography.bodyLarge)
                                    }
                                    AssignmentDetailSectionCard(title = "作业要求") {
                                        Text(
                                            "实现单链表的插入、删除与遍历，提交源代码与运行截图。",
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
        try {
            repeat(6) { scene.render((it + 1) * 100_000_000L).close() }
            val image = scene.render(1_000_000_000L)
            try {
                val data = image.encodeToData(EncodedImageFormat.PNG)!!
                val file = File("../.artifacts/assignments/wide-detail-pane.png")
                    .apply { parentFile.mkdirs() }
                file.writeBytes(data.bytes)
                File("build/reports/assignment-ui/wide-detail-pane.png").apply {
                    parentFile.mkdirs(); writeBytes(data.bytes)
                }
                data.close()
            } finally { image.close() }
        } finally { scene.close(); runCatching { cache.close() } }
        // 56.dp 顶栏净空 + 8.dp 间隙 + 操作栏 + 12.dp 内边距 ≈ 130；重复消费会超过 185。
        assertTrue(heroTop in 0f..160f, "右栏详情不应再次消费顶栏净空，实际首卡 top=$heroTop")
    }

    @Test fun manualWidePaneUsesTheSameSegmentedCards() = SwingUtilities.invokeAndWait {
        val manual = ManualAssignment(
            id = "manual-fixture-0001",
            courseId = 1,
            courseName = "数据结构",
            title = "补充阅读笔记",
            project = "阅读第 4 章并整理两页笔记。",
            dueEpoch = 4_102_444_800,
            createdAt = 1_700_000_000,
            updatedAt = 1_700_000_000,
            revision = "manual-fixture-0001",
            deleted = false,
            completed = false,
        )
        var firstCardOffset = -1
        var contentTop by mutableStateOf(-1f)
        var contentCenterX by mutableStateOf(-1f)
        var cardColor = 0
        val (cache, completion) = renderCompletionStore()
        val scene = ImageComposeScene(1200, 840, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                val colors = MaterialTheme.colorScheme
                cardColor = colors.contentCard.toArgb()
                Surface(Modifier.fillMaxSize(), color = colors.pageCanvas) {
                    CompositionLocalProvider(
                        LocalTopBarClearance provides 56.dp,
                        LocalBottomBarClearance provides 0.dp,
                        LocalAssignmentCompletionStore provides completion,
                    ) {
                        ManualAssignmentsWorkspace(
                            items = listOf(manual),
                            loadFailed = false,
                            onRetry = {},
                            selectedKey = manual.asAggregatedAssignment().key,
                            onSelect = {},
                            onOpen = {},
                            onPreview = {},
                            expanded = true,
                            fileGateway = UnavailableFileGateway,
                            markdown = { "# 补充阅读笔记" },
                            detailContent = { item ->
                                item.manual?.let { target ->
                                    Box(Modifier.onGloballyPositioned {
                                        contentTop = it.positionInRoot().y
                                        contentCenterX = it.positionInRoot().x + it.size.width / 2f
                                    }) {
                                        ManualAssignmentDetailWorkspace(
                                            item = target,
                                            model = null,
                                            actions = null,
                                            expanded = true,
                                            showIgnoreInBody = false,
                                            headerContent = null,
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        try {
            repeat(6) { scene.render((it + 1) * 100_000_000L).close() }
            val image = scene.render(1_000_000_000L)
            try {
                val data = image.encodeToData(EncodedImageFormat.PNG)!!
                val file = File("../.artifacts/assignments/wide-manual-detail-pane.png")
                    .apply { parentFile.mkdirs() }
                file.writeBytes(data.bytes)
                data.close()
                val pixels = Bitmap.makeFromImage(image)
                try {
                    val top = contentTop.roundToInt()
                    val x = contentCenterX.roundToInt()
                    for (y in top until top + 64) {
                        if (pixels.getColor(x, y) == cardColor) { firstCardOffset = y - top; break }
                    }
                } finally { pixels.close() }
            } finally { image.close() }
        } finally { scene.close(); runCatching { cache.close() } }
        // 与课程平台 / 物理在线 / CITEL 详情页一致：首张 Hero 卡顶部内边距 12.dp（旧值 16.dp 会多跳 4.dp）。
        assertEquals(12, firstCardOffset, "手动作业宽屏详情首卡顶部内边距应与其余来源同为 12.dp")
    }

    /** 真实忽略状态存储：让右栏顶部操作栏画出的「忽略这项作业」与线上一致。 */
    private fun renderCompletionStore(): Pair<CacheStore, AssignmentCompletionStore> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { CacheDatabaseSql.Schema.create(it) }
        val cache = CacheStore(driver)
        return cache to AssignmentCompletionStore(cache, "assignment-pane-render")
    }
}
