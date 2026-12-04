package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import javax.swing.SwingUtilities
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppearanceScreen
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsScreenModel
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 合成图检查（不含任何个人信息）：每组色卡的浅色 / 深色 / 纯黑色板，以及外观页在几种状态下的样子。
 * 输出到忽略目录 `.artifacts/wave5-appearance/`。
 */
class MonetPaletteRenderTest {
    @Test fun rendersEveryPaletteSheet() {
        SwingUtilities.invokeAndWait {
            MonetPalettes.all.forEach { palette ->
                val bytes = render(width = 1200, height = 2200, fontScale = 1f) {
                    Column(Modifier.fillMaxSize()) {
                        SchemeSheet(palette.light, "${palette.name}（${palette.id}）浅色", Modifier.weight(1f))
                        SchemeSheet(palette.dark, "${palette.name}（${palette.id}）深色", Modifier.weight(1f))
                        SchemeSheet(palette.black, "${palette.name}（${palette.id}）纯黑", Modifier.weight(1f))
                    }
                }
                write("palette-${palette.id}.png", bytes)
            }
        }
    }

    @Test fun rendersAppearanceScreenVariants() {
        SwingUtilities.invokeAndWait {
            data class Variant(
                val name: String,
                val preferences: AppPreferences,
                val wallpaper: Boolean,
                val fontScale: Float,
            )
            val variants = listOf(
                Variant("page-light-brand", AppPreferences(paletteId = "bjtublue", theme = "Light"), false, 1f),
                Variant("page-light-rose", AppPreferences(paletteId = "sangiorgio", theme = "Light"), false, 1f),
                Variant("page-dark-waterlily", AppPreferences(paletteId = "waterlily", theme = "Dark"), false, 1f),
                Variant(
                    "page-black-iris",
                    AppPreferences(paletteId = "iris", theme = "Dark", pureBlack = true),
                    false,
                    1f,
                ),
                Variant("page-light-large-text", AppPreferences(paletteId = "sunrise", theme = "Light"), false, 1.5f),
                Variant(
                    "page-wallpaper",
                    AppPreferences(paletteId = null, dynamicColor = true, theme = "Light"),
                    true,
                    1f,
                ),
            )
            variants.forEach { variant ->
                val bytes = render(width = 780, height = 1500, fontScale = variant.fontScale) {
                    MaterialTheme(colorScheme = MonetPalettes.brand.light) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            AppearanceScreen(
                                model = model(variant.preferences),
                                wallpaperColorAvailable = variant.wallpaper,
                                increasedContrast = false,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
                write("${variant.name}.png", bytes)
            }
        }
    }

    private fun model(preferences: AppPreferences) = SettingsScreenModel(
        initialPreferences = preferences,
        persistPreferences = { true },
        clearAccountCache = { true },
        wipeAllLocalData = { true },
        checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
    )

    private fun render(
        width: Int,
        height: Int,
        fontScale: Float,
        content: @Composable () -> Unit,
    ): ByteArray {
        val scene = ImageComposeScene(
            width = width,
            height = height,
            density = Density(2f, fontScale),
            coroutineContext = Dispatchers.Unconfined,
        ) { content() }
        return try {
            repeat(3) { scene.render() }
            scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes
        } finally {
            scene.close()
        }
    }

    private fun write(name: String, bytes: ByteArray) {
        val output = File("../../.artifacts/wave5-appearance/$name")
        output.parentFile.mkdirs()
        output.writeBytes(bytes)
        assertTrue(bytes.size > 1000, "$name 渲染结果为空")
    }
}

private val sheetRoles: List<Pair<String, (ColorScheme) -> Color>> = listOf(
    "primary" to { it.primary },
    "onPrimary" to { it.onPrimary },
    "primaryContainer" to { it.primaryContainer },
    "onPrimaryContainer" to { it.onPrimaryContainer },
    "secondary" to { it.secondary },
    "secondaryContainer" to { it.secondaryContainer },
    "tertiary" to { it.tertiary },
    "tertiaryContainer" to { it.tertiaryContainer },
    "background" to { it.background },
    "surface" to { it.surface },
    "surfaceVariant" to { it.surfaceVariant },
    "surfaceContainer" to { it.surfaceContainer },
    "surfaceContainerHigh" to { it.surfaceContainerHigh },
    "outline" to { it.outline },
    "error" to { it.error },
    "onSurface" to { it.onSurface },
)

@Composable
private fun SchemeSheet(scheme: ColorScheme, title: String, modifier: Modifier = Modifier) {
    MaterialTheme(colorScheme = scheme) {
        SheetContent(scheme, title, modifier)
    }
}

@Composable
private fun SheetContent(scheme: ColorScheme, title: String, modifier: Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().background(scheme.background).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = scheme.onBackground, style = MaterialTheme.typography.titleSmall)
        sheetRoles.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (name, role) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(width = 120.dp, height = 40.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(role(scheme)),
                        )
                        Text(
                            name,
                            color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = {}) { Text("主按钮") }
            Box(
                Modifier.height(36.dp).width(140.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text("容器文字", color = scheme.onPrimaryContainer, style = MaterialTheme.typography.labelLarge)
            }
            Text("正文 onSurface", color = scheme.onSurface, style = MaterialTheme.typography.bodyMedium)
            Text("次要 onSurfaceVariant", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text("错误", color = scheme.error, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
    }
}
