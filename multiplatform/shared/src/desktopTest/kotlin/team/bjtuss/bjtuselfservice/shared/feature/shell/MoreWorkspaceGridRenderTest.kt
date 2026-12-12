package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences

/** 应用目录网格：固定卡高与单行缩字在桌面常规/收窄窗口和 375dp 两列下的渲染证据。 */
class MoreWorkspaceGridRenderTest {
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
