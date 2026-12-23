package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppearanceScreen
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsScreenModel
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

class PublicDataActivityPreviewUiTest {
    @Test
    fun appearanceDebugPreviewSwitchesBothThemesWithoutChangingSavedAppearance() = SwingUtilities.invokeAndWait {
        val model = SettingsScreenModel(
            initialPreferences = AppPreferences(
                theme = "Light",
                dynamicColor = false,
                paletteId = "bjtublue",
                paletteVariant = team.bjtuss.bjtuselfservice.shared.feature.theme.MonetVariant.STANDARD,
            ),
            persistPreferences = { true },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
        )
        val scene = ImageComposeScene(390, 1400, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(useDarkTheme = false, dynamicColorEnabled = false) {
                team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance.let { }
                AppearanceScreen(
                    model = model,
                    wallpaperColorAvailable = false,
                    increasedContrast = false,
                    debugActivityPreviewAvailable = true,
                )
            }
        }
        try {
            pump(scene, 10)
            val initial = model.state.value
            assertEquals(null, initial.activityThemePreviewId)
            selectOption(scene, "圣诞")
            pump(scene, 10)
            assertEquals("christmas", model.state.value.activityThemePreviewId)
            val christmasPreview = texts(scene)
            assertTrue(christmasPreview.any { it.contains("圣诞快乐") }, "应出现圣诞活动卡预览：$christmasPreview")
            assertEquals(initial.preferences, model.state.value.preferences, "预览不得修改保存的外观偏好")

            selectOption(scene, "长津湖纪念")
            pump(scene, 10)
            assertEquals("changjinhu", model.state.value.activityThemePreviewId)
            val changjinPreview = texts(scene)
            assertTrue(changjinPreview.any { it.contains("铭记长津湖") }, "应出现长津湖纪念活动卡预览：$changjinPreview")
            assertTrue(changjinPreview.none { it.contains("圣诞快乐") }, "一次只预览一套主题")
            assertEquals(initial.preferences, model.state.value.preferences)

            selectOption(scene, "跟随线上")
            pump(scene, 10)
            assertNull(model.state.value.activityThemePreviewId)
            assertEquals(initial.preferences, model.state.value.preferences)
        } finally {
            scene.close()
        }
    }

    private fun pump(scene: ImageComposeScene, frames: Int) {
        var time = 1_000_000_000L
        repeat(frames) {
            scene.render(time).close()
            time += 16_000_000L
        }
    }

    private fun selectOption(scene: ImageComposeScene, label: String) {
        val textNode = nodes(scene).first { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
        }
        val clickable = generateSequence(textNode) { it.parent }
            .first { it.config.getOrNull(SemanticsActions.OnClick) != null }
        assertTrue(clickable.config[SemanticsActions.OnClick].action!!.invoke(), "无法点击活动主题预览选项：$label")
    }

    private fun texts(scene: ImageComposeScene): List<String> = nodes(scene).flatMap { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    }

    private fun nodes(scene: ImageComposeScene): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}
