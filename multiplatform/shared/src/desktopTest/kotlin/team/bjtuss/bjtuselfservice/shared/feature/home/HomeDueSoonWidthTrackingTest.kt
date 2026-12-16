package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRepository
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeStatus
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment

/**
 * 侧栏收起/展开（等价于窗口可用宽度变化）时，48 小时卡的左右边缘必须每帧跟随下面周历卡。
 *
 * 回归来源 2026-12-12：卡片外层挂过 `animateContentSize`，它把宽度也纳入插值。宽度变宽时卡片
 * 右缘晚一拍才收进来，冲到周历卡右对齐线之外并切掉小花和来源胶囊。这里改变内容宽度后不等待
 * 动画结束，逐帧比较两张卡的卡片右缘，任何水平尺寸动画都会在变宽那一帧暴露。
 */
class HomeDueSoonWidthTrackingTest {
    private val zone = TimeZone.of("Asia/Shanghai")
    private val now = LocalDateTime(2026, 12, 12, 10, 0)

    @Test
    fun cardEdgesTrackWidthChangeEveryFrame() = SwingUtilities.invokeAndWait {
        val width = mutableStateOf(700)
        val density = Density(1f)
        val scene = ImageComposeScene(900, 2400, density = density, coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                CompositionLocalProvider(LocalDensity provides density) {
                    Surface(Modifier.fillMaxSize()) {
                        Box(Modifier.requiredWidth(width.value.dp).fillMaxHeight()) {
                            HomeWorkspace(
                                model = HomeScreenModel(object : HomeStatusRepository {
                                    override fun load(): HomeStatus? = null
                                    override suspend fun refresh(): HomeStatusRefreshResult =
                                        HomeStatusRefreshResult.Success(HomeStatus("0", "100", "100"))
                                }),
                                platform = PlatformInfo(PlatformFamily.MacOS, "fixture", isWindows = true),
                                expanded = false,
                                homework = listOf(
                                    homeworkItem("面向对象程序设计（C++）", "08-3 综合实验报告", "2026-12-13 00:00"),
                                    homeworkItem("编译原理（双语）", "Project 2 语法分析器实现", "2026-12-14 00:00"),
                                ),
                                exams = emptyList(),
                                currentWeek = 13,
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
                                manualAssignments = listOf(
                                    manualAssignment("manual_width_0001", "离散数学I", "本周作业", LocalDateTime(2026, 12, 12, 20, 0)),
                                    manualAssignment("manual_width_0002", "大学英语", "准备课堂展示", LocalDateTime(2026, 12, 13, 12, 0)),
                                ),
                                onOpenManual = {},
                            )
                        }
                    }
                }
            }
        }
        var frame = 0L
        fun render() {
            scene.render(1_000_000_000L + frame * 16_000_000L).close()
            frame++
        }
        try {
            repeat(10) { render() }
            // 先变窄再变宽、幅度大小交替：变宽最容易把超出右对齐线的旧宽度暴露出来。
            for (target in listOf(430, 640, 400, 700)) {
                width.value = target
                repeat(14) { index ->
                    render()
                    val cardContentWidth = target - 2 * 16f
                    val badgeCard = cardOf(
                        scene.firstNode { node -> node.text() == "手动添加" },
                        cardContentWidth,
                    ).boundsInRoot.right
                    val agendaCard = cardOf(
                        scene.firstNode { node ->
                            node.description().contains("日星期") && node.description().contains("待完成")
                        },
                        cardContentWidth,
                    ).boundsInRoot.right
                    assertTrue(
                        abs(badgeCard - agendaCard) <= 0.6f,
                        "target=$target frame=$index 48 小时卡右缘未对齐周历卡：$badgeCard / $agendaCard",
                    )
                }
            }
        } finally {
            scene.close()
        }
    }

    /** 从文本节点向上找到卡片行：第一层宽度已经等于整页内容宽度的祖先。 */
    private fun cardOf(node: SemanticsNode, cardContentWidth: Float): SemanticsNode {
        var current: SemanticsNode? = node
        while (current != null && current.boundsInRoot.width < cardContentWidth - 0.5f) current = current.parent
        return current ?: error("找不到承载该文本的卡片行")
    }

    private fun ImageComposeScene.firstNode(predicate: (SemanticsNode) -> Boolean): SemanticsNode =
        nodes().first(predicate)

    private fun SemanticsNode.text(): String =
        config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("\n") { it.text }

    private fun SemanticsNode.description(): String =
        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString("\n")

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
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
