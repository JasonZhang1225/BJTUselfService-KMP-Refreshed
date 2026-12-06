package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.LocalLiquidGlassEnabled
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.feature.settings.AppearanceScreen
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * End-to-end pixel & Skiko RuntimeShader verification for Round 1 (FlClash liquid glass dock,
 * unified dock+icon magnification, Glass ON/OFF) & Round 2 (redesigned top bars, Appearance grid).
 * Exports PNGs into `.artifacts/flclash-glass/` for visual inspection.
 */
class FlClashDockGlassRenderTest {
    private val outDir = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "AGENTS.md").isFile }
        .resolve(".artifacts/flclash-glass")

    @Test fun skiaShaderCompilesAndRendersAtOffsetInOneXAndThreeX() = SwingUtilities.invokeAndWait {
        assertTrue(supportsLiquidGlassRuntimeShader(), "Desktop Skiko runtime shader must compile cleanly")
        for (densityFactor in listOf(1f, 3f)) {
            val w = (360 * densityFactor).toInt()
            val h = (280 * densityFactor).toInt()
            val scene = ImageComposeScene(w, h, Density(densityFactor), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(useDarkTheme = false, dynamicColorEnabled = false, paletteId = "bjtublue") {
                    val backdrop = rememberCompactDockBackdrop(enabled = true)
                    val glassState = rememberLiquidGlassLayerState()
                    val colors = MaterialTheme.colorScheme
                    val style = remember(colors) { LiquidGlassStyle.pill(colors) }
                    Box(Modifier.fillMaxSize()) {
                        Canvas(Modifier.fillMaxSize().captureCompactDockBackdrop(backdrop)) {
                            drawRect(Color(0xFFEEEFF4))
                            // Bold high-contrast stripes directly under offset pane (80..280dp, 120..182dp)
                            for (i in 0 until 10) {
                                val x = (i * 36).dp.toPx()
                                drawRect(
                                    color = if (i % 2 == 0) Color(0xFF0068B7) else Color(0xFFFF6D00),
                                    topLeft = Offset(x, 0f),
                                    size = Size(18.dp.toPx(), size.height),
                                )
                            }
                        }
                        Canvas(Modifier.fillMaxSize()) {
                            drawLiquidGlassPane(
                                state = glassState,
                                bounds = Rect(80.dp.toPx(), 120.dp.toPx(), 280.dp.toPx(), 182.dp.toPx()),
                                cornerRadiusDp = 31f,
                                style = style,
                                backdrop = backdrop,
                                containerBaseOrigin = Offset.Zero,
                                glow = LiquidGlassGlow(Offset(100f, 31f), reach = 42f, strength = 0.05f, wash = 0.7f),
                            )
                        }
                    }
                }
            }
            try {
                repeat(4) { scene.render(1_000_000_000L + it * 16_000_000L).close() }
                val img = scene.renderImage(1_100_000_000L)
                // Outside pill vs inside frosted pill center (180dp, 151dp) must differ cleanly
                val inside = img.getRGB((180 * densityFactor).toInt(), (151 * densityFactor).toInt())
                val outside = img.getRGB((20 * densityFactor).toInt(), (20 * densityFactor).toInt())
                assertNotEquals(outside, inside, "Density ${densityFactor}x pill must render blurred/tinted glass at offset")
                // Top rim of pill (180dp, 120.8dp) should be visibly brighter than dark stripe beneath
                val rimY = (120.8f * densityFactor).toInt()
                val rimR = (img.getRGB((180 * densityFactor).toInt(), rimY) shr 16) and 0xFF
                assertTrue(rimR > 120, "Top bezel/rim at ${densityFactor}x should catch light (red=$rimR)")
                writePng("shader-offset-${densityFactor.toInt()}x.png", img)
            } finally {
                scene.close()
            }
        }
    }

    @Test fun dockRestLiftDragAndGlassOffRenderLightAndDarkOled() = SwingUtilities.invokeAndWait {
        val tabs = listOf(AppSection.HOME, AppSection.SCHEDULE, AppSection.ASSIGNMENTS, AppSection.GRADES, AppSection.MORE)
        data class Case(val name: String, val dark: Boolean, val glass: Boolean)
        val cases = listOf(
            Case("light-glass-on", dark = false, glass = true),
            Case("oled-glass-on", dark = true, glass = true),
            Case("light-glass-off", dark = false, glass = false),
            Case("oled-glass-off", dark = true, glass = false),
        )
        for (c in cases) {
            val selected = mutableStateOf(AppSection.HOME)
            val scene = ImageComposeScene(390, 260, Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(
                    useDarkTheme = c.dark,
                    dynamicColorEnabled = false,
                    paletteId = "bjtublue",
                    pureBlack = c.dark,
                    liquidGlassEnabled = c.glass,
                ) {
                    val backdrop = rememberCompactDockBackdrop(enabled = c.glass)
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .captureCompactDockBackdrop(backdrop)
                                .background(MaterialTheme.colorScheme.pageCanvas)
                                .padding(horizontal = 16.dp),
                        ) {
                            listOf(Color(0xFF0068B7), Color(0xFFD9562C), Color(0xFF176649), Color(0xFF754392)).forEach { color ->
                                Surface(
                                    color = color,
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier.fillMaxWidth().height(54.dp).padding(vertical = 4.dp),
                                ) {}
                            }
                        }
                        CompactBottomNavigation(
                            section = selected.value,
                            sections = tabs,
                            onSectionSelected = { selected.value = it },
                            modifier = Modifier.align(Alignment.BottomCenter),
                            backdrop = backdrop,
                        )
                    }
                }
            }
            try {
                var time = 1_000_000_000L
                repeat(8) {
                    scene.render(time).close()
                    time += 16_000_000L
                }
                val rest = scene.renderImage(time)
                writePng("dock-${c.name}-rest.png", rest)

                // Press down & hold 260ms so full lift + whole-dock swell + 1.16x icon magnification engage
                val barY = 260f - CompactBottomBarBottomGap.value - CompactBottomBarContentHeight.value * 0.5f
                scene.sendPointerEvent(PointerEventType.Press, Offset(60f, barY), timeMillis = time / 1_000_000L)
                repeat(16) {
                    scene.render(time).close()
                    time += 16_000_000L
                }
                val lifted = scene.renderImage(time)
                writePng("dock-${c.name}-lifted.png", lifted)

                // Continuous multi-frame drag (one Move per frame) to tab index 2 (center of bar),
                // verifying the ticker loop never gets cancelled by rapid drag updates.
                val startX = 60f
                val targetX = 195f
                val dragSteps = 10
                for (step in 1..dragSteps) {
                    val x = startX + (targetX - startX) * step / dragSteps.toFloat()
                    scene.sendPointerEvent(PointerEventType.Move, Offset(x, barY), timeMillis = time / 1_000_000L)
                    scene.render(time).close()
                    time += 16_000_000L
                }
                // Hold briefly at targetX before release so velocity settles
                repeat(4) {
                    scene.sendPointerEvent(PointerEventType.Move, Offset(targetX, barY), timeMillis = time / 1_000_000L)
                    scene.render(time).close()
                    time += 16_000_000L
                }
                val dragged = scene.renderImage(time)
                writePng("dock-${c.name}-dragged.png", dragged)

                // Above dock bar edge (y = 186..191) around center x=195 should show lifted droplet/rim change
                var edgeChangedPixels = 0
                for (y in 184..192) {
                    for (x in 160..230) {
                        val r0 = rest.getRGB(x, y)
                        val r1 = dragged.getRGB(x, y)
                        if (abs(((r0 shr 16) and 0xFF) - ((r1 shr 16) and 0xFF)) > 6 ||
                            abs(((r0 shr 8) and 0xFF) - ((r1 shr 8) and 0xFF)) > 6 ||
                            abs((r0 and 0xFF) - (r1 and 0xFF)) > 6
                        ) {
                            edgeChangedPixels++
                        }
                    }
                }
                assertTrue(edgeChangedPixels > 40, "${c.name}: lifted droplet & whole-dock swell must visibly change pixels")
                scene.sendPointerEvent(PointerEventType.Release, Offset(targetX, barY), timeMillis = time / 1_000_000L)
                repeat(10) {
                    scene.render(time).close()
                    time += 16_000_000L
                }
                assertTrue(
                    selected.value == AppSection.ASSIGNMENTS,
                    "${c.name}: continuous drag to center tab must commit ASSIGNMENTS, got ${selected.value}",
                )
            } finally {
                scene.close()
            }
        }
    }

    @Test fun redesignedTopBarsAndAppearanceGridsRenderCleanly() = SwingUtilities.invokeAndWait {
        // Top Bars Showcase (Home merged capsule + "今", Assignments Search+Add+Overflow, Schedule paired icon, Grades clean refresh)
        val topScene = ImageComposeScene(410, 420, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(useDarkTheme = false, dynamicColorEnabled = false, paletteId = "bjtublue", liquidGlassEnabled = true) {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                    CompactAppTopBar(
                        title = "首页",
                        isRefreshing = false,
                        idleStatusText = "已同步",
                        onStatusClick = {},
                        onRefresh = {},
                        titleAction = { TopBarCalendarAction("今", {}) },
                        mergedStatusAndRefresh = true,
                    )
                    CompactAppTopBar(
                        title = "作业",
                        isRefreshing = false,
                        idleStatusText = "部分同步失败",
                        primaryActionLabel = "添加作业",
                        onPrimaryActionClick = {},
                        searchState = PageSearchState(),
                        overflowMenuItems = listOf(
                            TopBarMenuItem("立即刷新", "从学校系统获取最新列表", TopBarMenuGlyph.REFRESH, onClick = {}),
                            TopBarMenuItem("同步状态：部分同步失败", "点按查看各来源同步明细", TopBarMenuGlyph.WARNING, isAlert = true, onClick = {}),
                        ),
                        overflowHasAlert = true,
                    )
                    CompactAppTopBar(
                        title = "课程表",
                        isRefreshing = false,
                        idleStatusText = "已同步",
                        primaryActionLabel = "添加到日历",
                        onPrimaryActionClick = {},
                        onRefresh = {},
                        mergedStatusAndRefresh = false,
                    )
                    CompactAppTopBar(
                        title = "邮箱",
                        isRefreshing = false,
                        primaryActionLabel = "写信",
                        onPrimaryActionClick = {},
                        onRefresh = {},
                        mergedStatusAndRefresh = false,
                    )
                    CompactAppTopBar(
                        title = "成绩",
                        isRefreshing = false,
                        idleStatusText = "已同步",
                        onRefresh = {},
                        mergedStatusAndRefresh = false,
                    )
                }
            }
        }
        try {
            repeat(6) { topScene.render(1_000_000_000L + it * 16_000_000L).close() }
            writePng("top-bars-light.png", topScene.renderImage(1_150_000_000L))
            val descriptions = topScene.nodes().flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
            assertTrue("回到今天" in descriptions)
            assertTrue("搜索" in descriptions)
            assertTrue("添加作业" in descriptions)
            assertTrue("添加到日历" in descriptions)
            assertTrue("写信" in descriptions)
        } finally {
            topScene.close()
        }

        // Appearance Screen 4x4 & 3x5 Grid screenshots (Wide + Narrow)
        listOf(
            Triple("appearance-wide-16.png", 980 to 620, true),
            Triple("appearance-wide-15.png", 980 to 620, false),
            Triple("appearance-narrow-16.png", 390 to 844, true),
            Triple("appearance-narrow-15.png", 390 to 844, false),
        ).forEach { (filename, dims, wallpaperAvailable) ->
            val model = SettingsScreenModel(
                initialPreferences = AppPreferences(theme = "Light", dynamicColor = wallpaperAvailable),
                persistPreferences = { true },
                clearAccountCache = { true },
                wipeAllLocalData = { true },
                checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
            )
            val appScene = ImageComposeScene(dims.first, dims.second, Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(useDarkTheme = false, dynamicColorEnabled = false, paletteId = "bjtublue") {
                    CompositionLocalProvider(
                        LocalTopBarClearance provides 12.dp,
                        LocalBottomBarClearance provides 24.dp,
                        LocalLiquidGlassEnabled provides true,
                    ) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                            AppearanceScreen(model, wallpaperColorAvailable = wallpaperAvailable, increasedContrast = false)
                        }
                    }
                }
            }
            try {
                repeat(5) { appScene.render(1_000_000_000L + it * 16_000_000L).close() }
                writePng(filename, appScene.renderImage(1_100_000_000L))
            } finally {
                appScene.close()
            }
        }
    }

    private fun ImageComposeScene.renderImage(time: Long): BufferedImage = render(time).use { image ->
        checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { ImageIO.read(it.bytes.inputStream()) }
    }

    private fun writePng(name: String, image: BufferedImage) {
        outDir.mkdirs()
        val file = outDir.resolve(name)
        ImageIO.write(image, "png", file)
        assertTrue(file.length() > 800L, "$name failed to write")
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}
