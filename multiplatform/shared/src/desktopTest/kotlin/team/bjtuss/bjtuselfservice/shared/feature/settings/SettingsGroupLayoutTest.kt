package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.navigationLayout
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

/**
 * 设置页分组化回归：外观首项 → 账号与登录 → 课程体验 → 导航与本机行为 → 更新与关于 → 本地数据与会话。
 *
 * 只断言分组顺序、明亮卡面与交互（开关、破坏性动作仍需确认），不依赖真实账号或网络。
 */
class SettingsGroupLayoutTest {
    @Test fun macCanAddAllThreeCampusServicesWithinFiveSlots() = onUiThread {
        withSettings(outputName = "navigation-mac.png", platform = PlatformInfo(PlatformFamily.MacOS, "fixture"),
            initialPreferences = AppPreferences(bottomNavigationItems = emptyList()),
            expanded = true) { scene, model, _, _ ->
            scene.openNavigationSettings()
            for (title in listOf("校园卡", "校园网", "电费缴纳")) {
                if (title == "电费缴纳") {
                    assertTrue(scene.matchingText("已达上限（2/2）。").isNotEmpty())
                    model.setPinSettingsInNavigation(false)
                    scene.frames()
                }
                val bounds = scene.textNode(title).boundsInRoot
                assertTrue(bounds.width > 0 && bounds.top > scene.textNode("可添加").boundsInRoot.top)
                scene.click(bounds.center)
                scene.frames()
                assertTrue(scene.textNode(title).boundsInRoot.top < scene.textNode("可添加").boundsInRoot.top)
            }
            assertEquals(listOf("CAMPUS_CARD", "CAMPUS_NETWORK", "ELECTRICITY"), model.state.value.preferences.bottomNavigationItems)
            assertTrue(scene.matchingText("已达上限（3/3）。").isNotEmpty())
        }
    }

    @Test fun iosKeepsFiveSlotsAndWindowsSidebarOffersEveryShortcut() = onUiThread {
        val preferences = AppPreferences(bottomNavigationItems = listOf("CAMPUS_CARD", "CAMPUS_NETWORK", "ELECTRICITY", "EXAMS"))
        withSettings(outputName = "navigation-ios.png", initialPreferences = preferences,
            platform = PlatformInfo(PlatformFamily.IOS, "fixture")) { scene, model, _, _ ->
            scene.openNavigationSettings()
            assertTrue(scene.matchingText("首页、应用和设置固定显示。最多自选两项，长按排序，点减号移出。").isNotEmpty())
            assertTrue(scene.matchingText("已达上限（2/2）。").isNotEmpty())
            model.setPinSettingsInNavigation(false)
            scene.frames()
            assertTrue(scene.matchingText("已达上限（3/3）。").isNotEmpty())
        }
        withSettings(dark = true, outputName = "navigation-sidebar.png", initialPreferences = preferences,
            platform = PlatformInfo(PlatformFamily.MacOS, "fixture", isWindows = true), expanded = true) { scene, _, _, _ ->
            scene.openNavigationSettings()
            assertTrue(scene.matchingText("首页、应用和设置固定显示。侧栏不限数量，缩窄窗口后底栏显示前 3 个自选功能。长按排序，点减号移出。").isNotEmpty())
            assertTrue(scene.matchingText("已达上限（3/3）。").isEmpty())
            for (label in listOf("校园卡", "校园网", "电费缴纳", "考试安排")) {
                assertTrue(scene.textNode(label).boundsInRoot.top < scene.textNode("可添加").boundsInRoot.top)
            }
        }
    }

    @Test fun settingsIsPinnedByDefaultAndCanBeUnpinned() = onUiThread {
        withSettings(outputName = "navigation.png") { scene, model, _, _ ->
            assertTrue(scene.matchingText("设置常驻导航栏").isNotEmpty())
            scene.openNavigationSettings()
            val add = scene.textNode("可添加").boundsInRoot.top
            val settings = scene.matchingText("设置").single()
            assertTrue(settings.boundsInRoot.top < add)
            assertTrue(scene.matchingText("固定").any { it.boundsInRoot.center.y in settings.boundsInRoot.top..settings.boundsInRoot.bottom })
            assertTrue(scene.textNode("更新日志").boundsInRoot.top > add)
            model.setBottomNavigationItem("SETTINGS", true)
            assertEquals(null, model.state.value.preferences.bottomNavigationItems)

            model.setPinSettingsInNavigation(false)
            scene.frames()
            val addAfter = scene.textNode("可添加").boundsInRoot.top
            val settingsAfter = scene.matchingText("设置").single()
            assertTrue(settingsAfter.boundsInRoot.top > addAfter, "关闭常驻后「设置」移入可添加列表")
            assertTrue(scene.matchingText("首页和应用固定显示。最多自选四项，长按排序，点减号移出。").isNotEmpty())
        }
    }

    @Test fun androidNavigationSettingsShowsThreeAndFourShortcutLimits() = onUiThread {
        withSettings(
            outputName = "navigation-unified.png",
            initialPreferences = AppPreferences(
                theme = "Light",
                dynamicColor = false,
                bottomNavigationItems = listOf("ASSIGNMENTS", "SCHEDULE", "LIBRARY_SEATS", "ELECTRICITY"),
            ),
        ) { scene, model, _, _ ->
            scene.openNavigationSettings()
            assertTrue(scene.matchingText("首页、应用和设置固定显示。最多自选三项，长按排序，点减号移出。").isNotEmpty())
            assertTrue(scene.matchingText("已达上限（3/3）。").isNotEmpty())

            model.setPinSettingsInNavigation(false)
            scene.frames()
            assertTrue(scene.matchingText("首页和应用固定显示。最多自选四项，长按排序，点减号移出。").isNotEmpty())
            assertTrue(scene.matchingText("已达上限（4/4）。").isNotEmpty())
        }
    }

    @Test fun navigationEntrySupportsLargeTextAndShowsSaveFailure() = onUiThread {
        withSettings(
            dark = true, outputName = "navigation-large.png", fontScale = 1.5f,
            initialPreferences = AppPreferences(bottomNavigationItems = emptyList(), pureBlack = true),
            saveSucceeds = false,
        ) { scene, model, _, _ ->
            scene.openNavigationSettings()
            scene.click(scene.textNode("校园卡").boundsInRoot.center)
            scene.frames()
            assertTrue(scene.matchingText("导航栏设置保存失败，请重试。").isNotEmpty())
            assertEquals(emptyList(), model.state.value.preferences.bottomNavigationItems)
            val image = scene.image(2_000_000_000L)
            for (label in listOf("可添加", "点一下功能即可加入导航栏。")) {
                val bounds = scene.textNode(label).boundsInRoot
                assertTrue((bounds.top.toInt() until bounds.bottom.toInt()).any { y ->
                    (bounds.left.toInt() until bounds.right.toInt()).any { x ->
                        // 纯黑背景上至少有笔画像素达到 4.5:1。
                        (Color(image.getRGB(x, y)).luminance() + 0.05f) / 0.05f >= 4.5f
                    }
                }, "纯黑背景下应能看清「$label」")
            }
        }
    }

    @Test fun appearanceStaysFirstAndGroupsFollowTheAgreedOrder() = onUiThread {
        withSettings { scene, _, _, cardArgb ->
            val labels = listOf("账号与登录", "课程体验", "导航与本机行为", "更新与关于", "本地数据与会话")
            val labelTops = labels.map { label -> scene.textNode(label).boundsInRoot.top }
            assertEquals(labelTops.sorted(), labelTops, "分组标题按固定顺序出现：$labelTops")
            val appearance = scene.textNode("外观")
            assertTrue(appearance.boundsInRoot.top < scene.textNode("账号与登录").boundsInRoot.top, "外观是首项")
            assertTrue(scene.textNode("当前账号").boundsInRoot.top > appearance.boundsInRoot.top)

            // 碎片化的单项卡已合并：同一分组里相邻两行只有 2.dp 连接缝隙。
            val switchRows = scene.nodes()
                .filter { it.config.getOrNull(SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.Switch }
            // 着色分段控件位于作业聚合与周末开关之间，按标签选取真正相邻的两行。
            fun switchBounds(label: String) = switchRows.single { row ->
                row.boundsInRoot.contains(scene.textNode(label).boundsInRoot.center)
            }.boundsInRoot
            val gap = switchBounds("显示周日").top - switchBounds("显示周六").bottom
            assertTrue(gap in 1.5f..2.5f, "组内相邻行只有 2.dp 缝隙（实际 $gap）")

            // 外观首项用明亮 contentCard 纸面，不再铺 secondaryContainer。
            val image = scene.image(2_000_000_000L)
            val sampleX = 300
            val sampleY = appearance.boundsInRoot.center.y.toInt()
            assertEquals(cardArgb, image.getRGB(sampleX, sampleY), "外观卡是 contentCard 纸面")
        }
    }

    @Test fun flowerQuotesRowFollowsAggregationAndKeepsAssignmentDetail() = onUiThread {
        withSettings { scene, _, _, _ ->
            val flower = scene.textNode("小花会说台词")
            val aggregate = scene.textNode("作业聚合")
            assertTrue(flower.boundsInRoot.top > aggregate.boundsInRoot.top, "小花台词行位于课程体验下方")
            assertTrue(
                scene.matchingText("配置").isNotEmpty(),
                "小花台词行带独立配置入口",
            )
            assertTrue(
                scene.matchingText("聚合课程平台、CITEL、物理在线和手动作业").isNotEmpty(),
                "作业聚合副标题包含手动作业",
            )
        }
    }

    @Test fun flowerQuotesRowRendersInDarkTheme() = onUiThread {
        withSettings(dark = true, outputName = "groups-dark.png") { scene, _, _, _ ->
            val flower = scene.textNode("小花会说台词")
            val aggregate = scene.textNode("作业聚合")
            assertTrue(flower.boundsInRoot.top > aggregate.boundsInRoot.top, "深色下同一行序")
            assertTrue(scene.matchingText("配置").isNotEmpty(), "深色下配置入口仍可见")
            assertTrue(
                scene.matchingText("聚合课程平台、CITEL、物理在线和手动作业").isNotEmpty(),
                "深色下副标题完整显示",
            )
        }
    }

    @Test fun configuredCustomAiShowsLightweightTag() = onUiThread {
        withSettings(flowerAiConfigured = true) { scene, _, _, _ ->
            assertTrue(scene.matchingText("自定义 AI").isNotEmpty(), "已配置时显示轻量状态标签")
            val flower = scene.textNode("小花会说台词")
            val aggregate = scene.textNode("作业聚合")
            assertTrue(flower.boundsInRoot.top > aggregate.boundsInRoot.top)
        }
    }

    @Test fun courseColorAndWeekendChoicesAreIndependent() = onUiThread {
        withSettings { scene, model, _, _ ->
            fun select(label: String) {
                scene.click(scene.textNode(label).boundsInRoot.center)
                scene.frames()
            }
            assertEquals(false, model.state.value.preferences.colorByCourse)
            select("按课程名")
            select("显示周六")
            with(model.state.value.preferences) {
                assertTrue(colorByCourse && !showScheduleSaturday && showScheduleSunday)
            }
            select("显示周日")
            select("按课程类别")
            with(model.state.value.preferences) {
                assertTrue(!colorByCourse && !showScheduleSaturday && !showScheduleSunday)
            }
        }
    }

    @Test fun switchRowsToggleAndDestructiveRowsStillAskFirst() = onUiThread {
        withSettings { scene, model, logout, _ ->
            val before = model.state.value.preferences.aggregateAssignments
            scene.click(scene.textNode("作业聚合").boundsInRoot.center)
            scene.frames()
            assertEquals(!before, model.state.value.preferences.aggregateAssignments, "整行点按即可切换开关")

            // 退出登录仍是整行动作。
            scene.click(scene.textNode("退出并清除登录信息").boundsInRoot.center)
            scene.frames()
            assertEquals(1, logout.calls, "退出登录仍是整行动作")

            // 破坏性动作仍走原来的 AppleAlert 确认：点一下不会立刻清缓存。
            scene.click(scene.textNode("清除离线缓存").boundsInRoot.center)
            scene.frames()
            assertEquals(
                OfflineCacheActionState.Idle,
                model.state.value.cacheAction,
                "必须先确认才清缓存",
            )
            // 原生/Compose 警告框不在同一 scene 语义树里：改用源码断言守住确认框与文案范围。
            val source = repoFile(
                "multiplatform/shared/src/commonMain/kotlin/team/bjtuss/bjtuselfservice/shared/feature/settings/SettingsScreen.kt",
            ).readText()
            listOf(
                "SettingsRow(\"settings-clear-cache\", onClick = { confirmClear = true })",
                "title = \"清除当前账号离线缓存？\"",
                "title = \"清除全部本地数据？\"",
                "AppleAlertAction(\"清除缓存\", AppleAlertRole.Destructive)",
                "AppleAlertAction(\"全部清除\", AppleAlertRole.Destructive)",
                "AppleAlertAction(\"清理并退出登录\", AppleAlertRole.Destructive)",
            ).forEach { snippet -> assertTrue(snippet in source, "缺少原有确认文案：$snippet") }
        }
    }

    private fun repoFile(path: String): File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "AGENTS.md").isFile }
        .resolve(path)

    private class LogoutProbe {
        var calls = 0
    }

    private fun onUiThread(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    private fun withSettings(
        dark: Boolean = false,
        outputName: String = "groups.png",
        flowerAiConfigured: Boolean = false,
        initialPreferences: AppPreferences = AppPreferences(theme = "Light", dynamicColor = false),
        platform: PlatformInfo = PlatformInfo(PlatformFamily.Android, "Android 16"),
        expanded: Boolean = false,
        fontScale: Float = 1f,
        saveSucceeds: Boolean = true,
        block: (ImageComposeScene, SettingsScreenModel, LogoutProbe, Int) -> Unit,
    ) {
        val model = SettingsScreenModel(
            initialPreferences = initialPreferences,
            persistPreferences = { saveSucceeds },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
        )
        val logout = LogoutProbe()
        var cardArgb = 0
        var navigationOpen by mutableStateOf(false)
        val scene = ImageComposeScene(if (expanded) 960 else 390, 4200, Density(1f, fontScale), coroutineContext = Dispatchers.Unconfined) {
            val state by model.state.collectAsState()
            PlatformAppTheme(dark, false, paletteId = state.preferences.paletteId, pureBlack = state.preferences.pureBlack) {
                cardArgb = MaterialTheme.colorScheme.contentCard.toArgb()
                CompositionLocalProvider(
                    LocalTopBarClearance provides 86.dp,
                    LocalBottomBarClearance provides 34.dp,
                ) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        if (navigationOpen) {
                            NavigationSettingsScreen(model, navigationLayout(platform, expanded), expanded)
                        } else SettingsWorkspace(
                            model = model,
                            accountName = "示例用户 · fixture",
                            platform = platform,
                            expanded = expanded,
                            onLogout = { logout.calls += 1 },
                            modifier = Modifier.fillMaxSize(),
                            flowerAiConfigured = flowerAiConfigured,
                            onOpenNavigationSettings = { navigationOpen = true },
                        )
                    }
                }
            }
        }
        try {
            scene.frames()
            block(scene, model, logout, cardArgb)
            val image = scene.render(3_000_000_000L)
            try {
                val data = image.encodeToData(EncodedImageFormat.PNG)!!
                val file = File("build/reports/settings-groups/$outputName")
                file.parentFile.mkdirs()
                file.writeBytes(data.bytes)
                data.close()
                assertTrue(file.length() > 1000L)
            } finally {
                image.close()
            }
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.openNavigationSettings() {
        val entry = matchingText("侧栏与底栏").single()
        assertTrue(entry.boundsInRoot.top > textNode("设置常驻导航栏").boundsInRoot.bottom)
        assertTrue(entry.boundsInRoot.bottom < textNode("更新与关于").boundsInRoot.top)
        assertTrue(matchingText("可添加").isEmpty())
        click(entry.boundsInRoot.center)
        frames()
        assertTrue(matchingText("更新与关于").isEmpty())
        assertTrue(matchingText("可添加").isNotEmpty())
    }

    private fun ImageComposeScene.frames() {
        var time = 1_000_000_000L
        repeat(6) {
            render(time).close()
            time += 16_000_000L
        }
    }

    private fun ImageComposeScene.click(at: Offset) {
        sendPointerEvent(PointerEventType.Press, at)
        sendPointerEvent(PointerEventType.Release, at)
    }

    private fun ImageComposeScene.image(time: Long): BufferedImage = render(time).use { image ->
        checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { ImageIO.read(it.bytes.inputStream()) }
    }

    private fun ImageComposeScene.textNode(text: String): SemanticsNode = nodes()
        .filter { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } }
        .minBy { it.boundsInRoot.top }

    private fun ImageComposeScene.matchingText(text: String): List<SemanticsNode> = nodes().filter { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}
