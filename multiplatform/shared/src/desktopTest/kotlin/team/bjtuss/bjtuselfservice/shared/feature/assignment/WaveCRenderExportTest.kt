package team.bjtuss.bjtuselfservice.shared.feature.assignment

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import javax.swing.SwingUtilities
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import kotlin.test.Test
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.auth.StudentProfile
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppSection
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppSidebar
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.files.UnavailableFileGateway

/**
 * Wave C 宽屏 / 平板视图的无窗口渲染导出（只写 .artifacts/wave-c/rendered/，不进 Git）。
 *
 * 覆盖：AppSidebar 展开态 vs 收起图标轨、宽屏深色作业页三栏层次。
 */
class WaveCRenderExportTest {
    private val outDir = File("../.artifacts/wave-c/rendered")

    @Test fun exportSidebarExpandedAndCollapsed() = SwingUtilities.invokeAndWait {
        outDir.mkdirs()
        val profile = StudentProfile("测试用户", "student", "本科生", "测试学院")
        val tabs = listOf(AppSection.HOME, AppSection.SCHEDULE, AppSection.HOMEWORK, AppSection.GRADES, AppSection.MORE)
        listOf(
            Triple("sidebar-expanded-light", true, false),
            Triple("sidebar-collapsed-light", false, false),
            Triple("sidebar-expanded-dark", true, true),
            Triple("sidebar-collapsed-dark", false, true),
        ).forEach { (name, expanded, dark) ->
            val scene = ImageComposeScene(width = 700, height = 1400, density = Density(2f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(dark, false) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                        AppSidebar(
                            profile = profile,
                            section = AppSection.HOME,
                            showPhyVlab = false,
                            sections = tabs,
                            onSectionSelected = {},
                            modifier = Modifier.fillMaxHeight().padding(18.dp),
                            expanded = expanded,
                            onExpandedChange = {},
                        )
                    }
                }
            }
            try {
                repeat(8) { scene.render(1_000_000_000L + it * 16_000_000L).close() }
                scene.save(name)
            } finally {
                scene.close()
            }
        }
    }

    @Test fun exportWideDarkAssignmentThreeColumnLayout() = SwingUtilities.invokeAndWait {
        outDir.mkdirs()
        val assignments = aggregateAssignments(
            (1..12).map { index ->
                completionFixtureHomework().copy(upId = index, title = "练习 $index：阅读与思考", courseName = "示例课程")
            },
            emptyList(),
            emptyList(),
        )
        listOf(false, true).forEach { dark ->
            val scene = ImageComposeScene(width = 1280, height = 900, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(dark, false) {
                    CompositionLocalProvider(
                        LocalTopBarClearance provides 0.dp,
                        LocalBottomBarClearance provides 0.dp,
                    ) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                            Row(Modifier.fillMaxSize().padding(18.dp)) {
                                AppSidebar(
                                    profile = StudentProfile("测试用户", "student", "本科生", "测试学院"),
                                    section = AppSection.ASSIGNMENTS,
                                    showPhyVlab = false,
                                    sections = listOf(AppSection.HOME, AppSection.SCHEDULE, AppSection.ASSIGNMENTS, AppSection.MORE),
                                    onSectionSelected = {},
                                    modifier = Modifier.fillMaxHeight(),
                                    expanded = true,
                                )
                                AggregatedAssignmentWorkspace(
                                    assignments, emptyList(), null, {}, {}, {}, false, {},
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                    expanded = true,
                                    fileGateway = UnavailableFileGateway,
                                    markdown = { "" },
                                    detailContent = {},
                                )
                            }
                        }
                    }
                }
            }
            try {
                repeat(10) { scene.render(1_000_000_000L + it * 16_000_000L).close() }
                scene.save(if (dark) "wide-assignment-dark" else "wide-assignment-light")
            } finally {
                scene.close()
            }
        }
    }

    private fun ImageComposeScene.save(name: String) {
        val rendered = render(3_000_000_000L)
        try {
            val data = rendered.encodeToData(EncodedImageFormat.PNG)!!
            val file = File(outDir, "$name.png")
            file.writeBytes(data.bytes)
            data.close()
            println("WAVE-C-RENDER ${file.absolutePath} ${file.length()}")
        } finally {
            rendered.close()
        }
    }
}
