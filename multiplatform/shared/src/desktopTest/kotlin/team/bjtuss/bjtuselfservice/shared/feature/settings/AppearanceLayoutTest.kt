package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

class AppearanceLayoutTest {
    @Test fun completePreviewAndPaletteRailShareTheFirstScreenAndKeepFocus() = onUiThread {
        withAppearance(width = 390, height = 844) { scene, model ->
            val stage = scene.node("appearance-preview")
            val rail = scene.node("appearance-palette-rail")
            val stageBounds = stage.boundsInRoot
            val railBounds = rail.boundsInRoot
            assertTrue(stageBounds.top >= 98f)
            assertTrue(stageBounds.bottom <= railBounds.top)
            assertTrue(railBounds.bottom < 844f - 34f)
            assertTrue(abs(stageBounds.height - stage.size.height) < 1f)
            assertTrue(abs(railBounds.height - rail.size.height) < 1f)

            val magpie = scene.node("appearance-palette-magpie")
            assertTrue(magpie.boundsInRoot.width >= 48f && magpie.boundsInRoot.height >= 48f)
            assertTrue(magpie.config[SemanticsActions.RequestFocus].action!!.invoke())
            scene.frames()
            assertTrue(scene.node("appearance-palette-magpie").config[SemanticsProperties.Focused])
            assertTrue(scene.node("appearance-palette-magpie").config[SemanticsActions.OnClick].action!!.invoke())
            scene.frames()
            val selected = scene.node("appearance-palette-magpie")
            assertEquals("magpie", model.state.value.preferences.paletteId)
            assertEquals(magpie.id, selected.id)
            assertTrue(selected.config[SemanticsProperties.Selected])
            assertTrue(selected.config[SemanticsProperties.Focused])
            assertEquals(stageBounds, scene.node("appearance-preview").boundsInRoot)
            assertEquals(railBounds, scene.node("appearance-palette-rail").boundsInRoot)

            // 15 palettes without wallpaper dynamic color => 3 rows x 5 columns, no horizontal scroll
            val tiles = scene.nodes().filter {
                it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("appearance-palette-") == true &&
                    it.config.getOrNull(SemanticsProperties.TestTag) != "appearance-palette-rail"
            }
            assertEquals(15, tiles.size)
            val distinctRows = tiles.map { kotlin.math.round(it.boundsInRoot.top) }.distinct()
            val distinctCols = tiles.map { kotlin.math.round(it.boundsInRoot.left) }.distinct()
            assertEquals(3, distinctRows.size, "无壁纸取色时应排成 3 横行：$distinctRows")
            assertEquals(5, distinctCols.size, "无壁纸取色时应排成 5 纵列：$distinctCols")
        }
    }

    @Test fun widePlacesPaletteGridUnderPreviewAndSupports4x4WithWallpaper() = onUiThread {
        withAppearance(width = 980, height = 610) { scene, _ ->
            val preview = scene.node("appearance-preview").boundsInRoot
            val grid = scene.node("appearance-palette-rail").boundsInRoot
            val themeMode = scene.textNode("跟随系统").boundsInRoot
            assertTrue(preview.bottom <= grid.top, "宽屏取色网格必须放在左侧预览下方：$preview vs $grid")
            assertTrue(grid.right <= themeMode.left, "宽屏取色网格留在左栏，控件留在右栏：$grid vs $themeMode")
        }
        withAppearance(width = 390, height = 844, wallpaperAvailable = true) { scene, _ ->
            val tiles = scene.nodes().filter {
                it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("appearance-palette-") == true &&
                    it.config.getOrNull(SemanticsProperties.TestTag) != "appearance-palette-rail"
            }
            assertEquals(16, tiles.size, "开启壁纸取色时共 16 个磁贴")
            val distinctRows = tiles.map { kotlin.math.round(it.boundsInRoot.top) }.distinct()
            val distinctCols = tiles.map { kotlin.math.round(it.boundsInRoot.left) }.distinct()
            assertEquals(4, distinctRows.size, "含壁纸取色时应排成 4 行：$distinctRows")
            assertEquals(4, distinctCols.size, "含壁纸取色时应排成 4 列：$distinctCols")
        }
        withAppearance(width = 340, height = 520, fontScale = 1.5f) { scene, _ ->
            val initialTop = scene.node("appearance-preview").boundsInRoot.top
            val scroll = scene.nodes().first { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
            assertTrue(scroll.config[SemanticsActions.ScrollBy].action!!.invoke(0f, 370f))
            scene.frames()
            assertNotEquals(initialTop, scene.node("appearance-preview").boundsInRoot.top)
            val mode = generateSequence(scene.textNode("跟随系统")) { it.parent }
                .first { it.config.getOrNull(SemanticsActions.OnClick) != null }
            assertTrue(mode.size.height >= 48)
        }
    }

    @Test fun reducedMotionIndicatorsExposeBothLoadingProgressStates() = onUiThread {
        withAppearance(width = 390, height = 1000, reduced = true) { scene, model ->
            val before = model.state.value.preferences
            scene.clickText("演示加载")
            assertEquals(
                ProgressBarRangeInfo.Indeterminate,
                scene.node("appearance-demo-indicator").config[SemanticsProperties.ProgressBarRangeInfo],
            )
            scene.clickText("已知进度")
            val progress = scene.node("appearance-demo-indicator").config[SemanticsProperties.ProgressBarRangeInfo]
            assertEquals(0f..1f, progress.range)
            scene.clickText("重置")
            assertTrue(scene.nodes().none { it.config.getOrNull(SemanticsProperties.TestTag) == "appearance-demo-indicator" })
            assertEquals(before, model.state.value.preferences)
        }
    }

    private fun withAppearance(
        width: Int,
        height: Int,
        fontScale: Float = 1f,
        reduced: Boolean = false,
        wallpaperAvailable: Boolean = false,
        assertions: (ImageComposeScene, SettingsScreenModel) -> Unit,
    ) {
        val model = SettingsScreenModel(
            initialPreferences = AppPreferences(theme = "Light", dynamicColor = wallpaperAvailable),
            persistPreferences = { true },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
        )
        val scene = ImageComposeScene(width, height, density = Density(1f, fontScale), coroutineContext = Dispatchers.Unconfined) {
            val state by model.state.collectAsState()
            PlatformAppTheme(false, false, paletteId = state.preferences.paletteId) {
                CompositionLocalProvider(
                    LocalTopBarClearance provides 86.dp,
                    LocalBottomBarClearance provides 34.dp,
                    LocalReduceMotion provides reduced,
                ) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        AppearanceScreen(model, wallpaperColorAvailable = wallpaperAvailable, increasedContrast = false)
                    }
                }
            }
        }
        try {
            scene.frames()
            assertions(scene, model)
        } finally { scene.close() }
    }

    private fun ImageComposeScene.frames() {
        val now = System.nanoTime()
        repeat(5) { render(now + it * 100_000_000L).close() }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    private fun ImageComposeScene.node(tag: String) = nodes().first { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
    private fun ImageComposeScene.textNode(text: String) = nodes().first { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
    }

    private fun ImageComposeScene.clickText(text: String) {
        val action = generateSequence(textNode(text)) { it.parent }
            .firstNotNullOf { it.config.getOrNull(SemanticsActions.OnClick)?.action }
        assertTrue(action())
        frames()
    }

    private fun onUiThread(block: () -> Unit) = SwingUtilities.invokeAndWait(block)
}
