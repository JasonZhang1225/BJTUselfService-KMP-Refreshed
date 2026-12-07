package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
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
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment

/** 首页 48 小时提醒里的手动作业必须打开它自己的详情，而不是作业一级页。 */
class HomeManualAssignmentNavigationUiTest {
    @Test fun manualDueSoonRowOpensThatAssignmentsDetail() = SwingUtilities.invokeAndWait {
        val zone = TimeZone.of("Asia/Shanghai")
        val now = LocalDateTime(2026, 12, 18, 10, 0)
        val due = now.toInstant(zone).epochSeconds + 2 * 3600
        val manual = ManualAssignment(
            id = "fixture_manual_0001",
            courseId = 101,
            courseName = "大学英语",
            title = "准备课堂展示",
            project = "",
            dueEpoch = due,
            createdAt = due - 3600,
            updatedAt = due - 3600,
            revision = "fixture_rev_00001",
            deleted = false,
        )
        var opened: ManualAssignment? = null
        val model = HomeScreenModel(object : HomeStatusRepository {
            override fun load(): HomeStatus? = null
            override suspend fun refresh(): HomeStatusRefreshResult =
                HomeStatusRefreshResult.Success(HomeStatus("0", "100", "100"))
        })
        val scene = ImageComposeScene(440, 1200, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                Surface(Modifier.fillMaxSize()) {
                    HomeWorkspace(
                        model = model,
                        platform = PlatformInfo(PlatformFamily.MacOS, "fixture", isWindows = true),
                        expanded = false,
                        homework = emptyList(),
                        exams = emptyList(),
                        phyVlabEvents = emptyList(),
                        currentWeek = 1,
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
                        manualAssignments = listOf(manual),
                        onOpenManual = { opened = it },
                    )
                }
            }
        }
        try {
            pump(scene)
            val row = scene.nodes().first { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty()
                    .any { it.text == "手动添加 · 大学英语 · 准备课堂展示" }
            }
            val center = row.boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Press, Offset(center.x, center.y))
            scene.sendPointerEvent(PointerEventType.Release, Offset(center.x, center.y))
            pump(scene)
            assertEquals(manual, opened, "首页 48 小时提醒的手动作业必须进入该作业详情")
        } finally {
            scene.close()
        }
    }

    private fun pump(scene: ImageComposeScene) {
        repeat(6) { scene.render(System.nanoTime()).close(); Thread.sleep(10) }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}
