package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.Role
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
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.auth.StudentProfile
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences

/** 应用目录网格：固定卡高与单行缩字在桌面常规/收窄窗口和 375dp 两列下的渲染证据。 */
class MoreWorkspaceGridRenderTest {
    @Test fun campusShortcutTapsKeepTheCurrentTabSelected() = SwingUtilities.invokeAndWait {
        checkCampusTaps(NavigationLayout.ANDROID, pinned = true, "campus-shortcuts")
        checkCampusTaps(NavigationLayout.MACOS, pinned = false, "campus-shortcuts-mac")
    }

    private fun checkCampusTaps(layout: NavigationLayout, pinned: Boolean, outputName: String) {
        val prefs = AppPreferences(bottomNavigationItems = listOf("CAMPUS_CARD", "CAMPUS_NETWORK", "ELECTRICITY"),
            pinSettingsInNavigation = pinned)
        val tabs = bottomNavSections(prefs, layout)
        val host = NativeHostState()
        val scene = ImageComposeScene(375, 140, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(useDarkTheme = false, dynamicColorEnabled = false) {
                Surface(Modifier.fillMaxSize()) {
                    Box {
                        CompactBottomNavigation(AppSection.HOME, tabs, {
                            assertTrue(host.openCampusShortcut(it.name, null))
                        }, Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }
        try {
            fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
            fun targets() = scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
                .filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
                .sortedBy { it.boundsInRoot.left }
            repeat(5) { scene.render().close() }
            assertEquals(if (pinned) 6 else 5, targets().size)
            val output = File("../../.artifacts/more-grid-ui/$outputName.png")
            output.parentFile.mkdirs()
            scene.render().use { image -> image.encodeToData(EncodedImageFormat.PNG)!!.use { output.writeBytes(it.bytes) } }
            for (index in 1..3) {
                val center = targets()[index].boundsInRoot.center
                scene.sendPointerEvent(PointerEventType.Press, center)
                scene.sendPointerEvent(PointerEventType.Release, center)
                repeat(5) { scene.render().close() }
                assertEquals(tabs[index].campusEntry, host.campusShortcut?.second)
                assertEquals(0, targets().indexOfFirst { it.config.getOrNull(SemanticsProperties.Selected) == true })
                host.campusShortcut = null
            }
        } finally {
            scene.close()
        }
    }

    @Test fun settingsOpensFromNavigationAndChangelogFromGrid() = SwingUtilities.invokeAndWait {
        val preferences = AppPreferences(
            physicsLabEnabled = true,
            bottomNavigationItems = listOf("GRADES", "SCHEDULE", "ASSIGNMENTS", "CLASSROOM_OCCUPANCY"),
        )
        for (wide in listOf(true, false)) {
            val tabs = bottomNavSections(preferences, if (wide) NavigationLayout.WINDOWS_SIDEBAR else NavigationLayout.ANDROID)
            assertEquals(if (wide) 7 else 6, tabs.size)
            var opened: AppSection? = null
            val scene = ImageComposeScene(
                if (wide) 1230 else 375, if (wide) 640 else 1180, Density(1f),
                coroutineContext = Dispatchers.Unconfined,
            ) {
                PlatformAppTheme(useDarkTheme = !wide, dynamicColorEnabled = false) {
                    Surface(Modifier.fillMaxSize()) {
                        Row {
                            if (wide) AppSidebar(
                                profile = StudentProfile("测试用户", "student", "本科生", "测试学院"),
                                section = AppSection.MORE, showPhyVlab = false, sections = tabs,
                                onSectionSelected = { opened = it }, modifier = Modifier.fillMaxHeight(),
                            )
                            Box(Modifier.fillMaxSize()) {
                                MoreWorkspace(preferences, { opened = it }, Modifier.fillMaxSize(),
                                    showPhysicsLabTile = true, onOpenPhysicsDemo = {})
                                if (!wide) CompactBottomNavigation(AppSection.MORE, tabs, { opened = it },
                                    Modifier.align(Alignment.BottomCenter))
                            }
                        }
                    }
                }
            }
            try {
                repeat(5) { scene.render().close() }
                fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
                val nodes = scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
                fun label(title: String) = nodes.single {
                    it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == title }
                }.boundsInRoot
                val changelog = label("更新日志")
                val report = label("成绩单下载")
                val network = label("校园网")
                val electricity = label("电费缴纳")
                assertTrue(electricity.top > network.top ||
                    (electricity.top == network.top && electricity.left > network.left))
                // 自习室座位等入口会改变行数，更新日志可以排到下一行。
                assertTrue(changelog.top > report.top ||
                    (changelog.top == report.top && changelog.left > report.left))
                val settings = if (wide) label("设置") else {
                    val targets = nodes.filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
                        .map { it.boundsInRoot }
                    assertEquals(tabs.size, targets.size)
                    assertTrue(targets.all { it.width >= 48f }, "375dp 下的导航触区：$targets")
                    assertTrue(changelog.bottom <= targets.minOf { it.top }, "更新日志不能被底栏遮挡")
                    targets.maxBy { it.left }
                }
                val output = File("../../.artifacts/more-grid-ui/navigation-${if (wide) "wide" else "compact"}.png")
                output.parentFile.mkdirs()
                scene.render().use { image -> image.encodeToData(EncodedImageFormat.PNG)!!.use { output.writeBytes(it.bytes) } }
                for ((bounds, target) in listOf(changelog to AppSection.CHANGELOG, settings to AppSection.SETTINGS)) {
                    scene.sendPointerEvent(PointerEventType.Press, bounds.center)
                    scene.sendPointerEvent(PointerEventType.Release, bounds.center)
                    repeat(4) { scene.render().close() }
                    assertEquals(target, opened)
                }
                scene.sendPointerEvent(PointerEventType.Press, electricity.center)
                scene.sendPointerEvent(PointerEventType.Release, electricity.center)
                repeat(5) { scene.render().close() }
                val afterClick = scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
                assertTrue(afterClick.any {
                    "电费缴费二维码" in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                }, "应用页应直接显示电费二维码")
            } finally {
                scene.close()
            }
        }
    }

    @Test fun renderGridAtDesktopAndMobileWidths() {
        SwingUtilities.invokeAndWait {
            val cases = listOf(
                GridCase("apps-1000-light", 1000, 800, dark = false),
                GridCase("apps-1000-dark", 1000, 800, dark = true),
                GridCase("apps-840-light", 840, 800, dark = false),
                GridCase("apps-840-dark", 840, 800, dark = true),
                GridCase("apps-640-light", 640, 800, dark = false),
                GridCase("apps-640-dark", 640, 800, dark = true),
                GridCase("apps-375-light", 375, 1100, dark = false),
                GridCase("apps-375-dark", 375, 1100, dark = true),
                GridCase("apps-375-large", 375, 1100, dark = false, fontScale = 1.5f),
            )
            for (case in cases) {
                val scene = ImageComposeScene(
                    width = case.width,
                    height = case.height,
                    density = Density(1f, case.fontScale),
                    coroutineContext = Dispatchers.Unconfined,
                ) {
                    PlatformAppTheme(useDarkTheme = case.dark, dynamicColorEnabled = false) {
                        Surface(Modifier.fillMaxSize()) {
                            MoreWorkspace(
                                preferences = AppPreferences(physicsLabEnabled = true),
                                onOpenSection = {},
                                modifier = Modifier.fillMaxSize(),
                                showPhysicsLabTile = true,
                                onOpenPhysicsDemo = {},
                                onOpenAgentPlugins = {},
                            )
                        }
                    }
                }
                try {
                    repeat(3) { scene.render() }
                    val bytes = scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes
                    val output = File("../../.artifacts/more-grid-ui/${case.name}.png")
                    output.parentFile.mkdirs()
                    output.writeBytes(bytes)
                    assertTrue(bytes.size > 1000)
                } finally {
                    scene.close()
                }
            }
        }
    }

    private data class GridCase(
        val name: String,
        val width: Int,
        val height: Int,
        val dark: Boolean,
        val fontScale: Float = 1f,
    )
}
