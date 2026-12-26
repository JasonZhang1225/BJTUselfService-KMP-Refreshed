package team.bjtuss.bjtuselfservice.shared.feature.changelog

import androidx.compose.foundation.layout.fillMaxSize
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
import kotlinx.coroutines.Dispatchers
import kotlin.test.*
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.feature.shell.*
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import team.bjtuss.bjtuselfservice.shared.update.BundledChangelog

class ChangelogWorkspaceTest {
    @Test fun activePatchIsSelectedEvenWhenMissingFromBundledChangelog() = SwingUtilities.invokeAndWait {
        val previous = AppUpdateChecker.runningAndroidPatch
        val notes = "独立测试更新说明"
        try {
            for (dark in listOf(false, true)) {
                val patch = AppUpdateChecker.AndroidPatch("test", "v99.0.0Hotfix12", 12, if (dark) null else notes)
                AppUpdateChecker.installRunningAndroidPatch(patch)
                val scene = ImageComposeScene(360, 760, density = Density(1f, 1.6f), coroutineContext = Dispatchers.Unconfined) {
                    PlatformAppTheme(dark, false) {
                        Surface(Modifier.fillMaxSize()) { ChangelogWorkspace() }
                    }
                }
                try {
                    repeat(8) { scene.render((it + 1) * 16_000_000L).close() }
                    fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
                    val nodes = scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
                    assertTrue(nodes.any { node ->
                        node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { patch.version in it } == true
                    })
                    val expected = patch.notes ?: "此版本暂无更新说明。"
                    assertTrue(nodes.any { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == expected } == true
                    })
                } finally { scene.close() }
            }
        } finally {
            AppUpdateChecker.installRunningAndroidPatch(previous)
        }
    }

    @Test fun nativeScrollingRespectsBarsAndReportsGlassProgress() = SwingUtilities.invokeAndWait {
        val release = BundledChangelog.entries.first { it.sections.sumOf { section -> section.items.size } >= 6 }
        for ((width, dark, scale) in listOf(Triple(390, false, 1f), Triple(390, true, 1.6f), Triple(960, false, 1f))) {
            var controller: NativeScrollController? = null
            val reports = mutableListOf<Float>()
            val top = mutableStateOf(112.dp)
            val density = Density(1f, scale)
            val scene = ImageComposeScene(width, 844, density = density, coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(dark, false) {
                    CompositionLocalProvider(
                        LocalDensity provides density,
                        LocalTopBarClearance provides top.value,
                        LocalBottomBarClearance provides 84.dp,
                        LocalNativeScrollControllerReporter provides { controller = it },
                        LocalReportTopScroll provides { reports += it },
                    ) {
                        Surface(Modifier.fillMaxSize()) { ChangelogWorkspace(Modifier.fillMaxSize(), initialTag = release.tag) }
                    }
                }
            }
            try {
                var frame = 0L
                fun settle() = repeat(10) { scene.render(++frame * 16_000_000L).close() }
                fun texts(): List<SemanticsNode> {
                    fun collect(node: SemanticsNode): List<SemanticsNode> =
                        listOf(node) + node.children.flatMap(::collect)
                    return scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
                        .filter { it.config.getOrNull(SemanticsProperties.Text) != null }
                }
                fun node(text: String) = texts().first { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
                }
                fun picker(): SemanticsNode {
                    fun collect(node: SemanticsNode): List<SemanticsNode> =
                        listOf(node) + node.children.flatMap(::collect)
                    return scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }.first { node ->
                        node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("当前版本") } == true
                    }
                }
                settle()
                assertTrue(picker().boundsInRoot.top >= 128f)
                // 读屏和键盘也要能打开版本菜单。
                assertNotNull(picker().config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick))
                assertNotNull(controller, "The whole page must participate in native scrolling")
                assertTrue(controller!!.canScrollForward)
                // A newly measured or rotated title bar must keep the picker clear.
                top.value = 140.dp
                settle()
                assertTrue(picker().boundsInRoot.top >= 156f)
                assertTrue(controller!!.consumeScroll(100_000f) > 0f)
                settle()
                assertFalse(controller!!.canScrollForward)
                val lastNote = release.sections.last().items.last().body
                assertTrue(node(lastNote).boundsInRoot.bottom <= 844f - 84f - 16f + 1f,
                    "The final note must be fully above the bottom bar")
                assertTrue(reports.any { it > 0f }, "Scrolling must update glass-bar progress")
                controller!!.alignToStart()
                settle()
                assertTrue(picker().boundsInRoot.top >= 156f)
                assertEquals(0f, reports.last())
            } finally { scene.close() }
        }
    }

    @Test fun renderForReview() = SwingUtilities.invokeAndWait {
        for ((name, dark) in listOf("light" to false, "dark" to true)) {
            val scene = ImageComposeScene(390, 1400, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(dark, false) {
                    Surface(Modifier.fillMaxSize()) { ChangelogWorkspace(Modifier.fillMaxSize()) }
                }
            }
            try {
                repeat(5) { scene.render(it * 16_000_000L).close() }
                val image = scene.render(1_000_000_000L)
                try {
                    val data = image.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!
                    try { java.io.File("build/reports/changelog/$name.png").apply { parentFile.mkdirs(); writeBytes(data.bytes) } }
                    finally { data.close() }
                } finally { image.close() }
            } finally { scene.close() }
        }
    }
}
