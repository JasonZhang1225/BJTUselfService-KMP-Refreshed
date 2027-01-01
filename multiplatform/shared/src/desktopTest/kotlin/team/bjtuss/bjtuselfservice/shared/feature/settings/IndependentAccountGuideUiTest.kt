package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.*
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.feature.shell.NavigationLayout
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

class IndependentAccountGuideUiTest {
    @Test fun guideActionsAndContentAdaptToWindowAndFontSize() = SwingUtilities.invokeAndWait {
        verify("phone", 390, 844)
        verify("large-type", 320, 640, scale = 1.5f, dark = true)
        verify("landscape", 720, 350)
        verify("desktop", 1100, 800, dark = true)
    }

    private fun verify(name: String, width: Int, height: Int, scale: Float = 1f, dark: Boolean = false) {
        val site = mutableStateOf(GuideSite.ONLINE)
        val platform = if (name == "desktop") PlatformFamily.MacOS else PlatformFamily.Android
        val layout = if (name == "desktop") NavigationLayout.WINDOWS_SIDEBAR else NavigationLayout.ANDROID
        val showNavigation = mutableStateOf(false)
        val configured = mutableStateOf(false)
        val initial = AppPreferences(physicsLabEnabled = true, bottomNavigationItems = listOf("PHYSICS_LAB", "GRADES"))
        var canSave = false
        val model = SettingsScreenModel(initial, { canSave }, { true }, { true }, { AppUpdateChecker.Result.Unavailable })
        val form = GuideForm()
        var logins = 0
        var skipped = false
        var ended = false
        val scene = ImageComposeScene(width * 2, height * 2, density = Density(2f, scale),
            coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(useDarkTheme = dark, dynamicColorEnabled = false) {
                Surface(Modifier.fillMaxSize()) {
                    if (showNavigation.value) {
                        NavigationGuideSheet(model, layout, configured.value, { showNavigation.value = false }, platform)
                    } else if (!ended) key(site.value) {
                        GuideDialog(site.value, form, { logins++ }, { skipped = form.neverShow }, { ended = true },
                            platform = platform)
                    }
                }
            }
        }
        try {
            var frame = 0L
            fun settle() = repeat(10) { scene.render(++frame * 80_000_000L).close() }
            fun capture(state: String) {
                if (System.getenv("BJTU_GUIDE_PREVIEWS") != "1") return
                val output = File(System.getenv("BJTU_GUIDE_OUTPUT") ?: "../../.artifacts/guide").apply { mkdirs() }
                scene.render(++frame * 80_000_000L).use { image ->
                    image.encodeToData(EncodedImageFormat.PNG)!!.use {
                        File(output, "$name-$state.png").writeBytes(it.bytes)
                    }
                }
            }
            fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
            fun nodes() = scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
            fun text(value: String) = nodes().firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == value }
            }
            fun click(value: String) {
                val action = generateSequence(assertNotNull(text(value), value)) { it.parent }
                    .firstNotNullOfOrNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }
                assertTrue(assertNotNull(action, value).invoke())
                settle()
            }
            fun scrollToBottom() {
                nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }
                    ?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, 6000f)
                settle()
            }
            settle()
            assertNull(text("需要连接校园网"))
            assertNotNull(text("1 / 4"))
            capture("initial")
            form.username = "fixture"
            form.password = "fixture"
            settle()
            scrollToBottom()
            capture("actions")
            val skip = assertNotNull(text("跳过")).boundsInRoot
            val login = assertNotNull(text("登录")).boundsInRoot
            assertTrue(skip.height > 0 && login.height > 0, "$name: $skip / $login")
            if (name == "large-type") assertTrue(skip.bottom <= login.top)
            else assertTrue(skip.right <= login.left)
            val hint = assertNotNull(text("不再显示此网站的登录提示")).boundsInRoot
            assertTrue(hint.height > 0 && hint.height <= 24 * 2 * scale, "$name: $hint")
            click("登录")
            assertEquals(1, logins)
            form.busy = true
            settle()
            assertNotNull(text("登录中"))
            capture("busy")
            form.busy = false
            form.error = "请检查账号、密码和网络后重试。"
            settle()
            assertNotNull(text(form.error!!))
            scrollToBottom()
            val all = "跳过全部，稍后配置"
            val bounds = assertNotNull(text(all)).boundsInRoot
            assertTrue(bounds.height > 0 && bounds.bottom <= height * 2, "$name: $bounds")
            capture("error")
            click("不再显示此网站的登录提示")
            click("跳过")
            assertTrue(skipped)
            form.error = null
            for (other in GuideSite.entries.drop(1)) {
                site.value = other
                settle()
                assertNotNull(text(other.title))
                assertNull(text("需要连接校园网"))
                if (other == GuideSite.LAB) {
                    val labTexts = nodes().flatMap { node ->
                        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                    }
                    assertTrue(labTexts.any { "WebVPN" in it }, "$name: missing WebVPN hint in $labTexts")
                    assertTrue(labTexts.any { "HTTP" in it && "直连" in it }, "$name: missing direct HTTP hint in $labTexts")
                    assertTrue(labTexts.none { "请仅在可信校园网使用" in it }, "$name: stale campus-only warning in $labTexts")
                }
                scrollToBottom()
                capture(other.id)
            }
            click(all)
            assertTrue(ended)
            showNavigation.value = true
            settle()
            assertNotNull(text(if (name == "desktop") "自定义侧栏与底栏" else "自定义底栏"))
            assertNull(text("物理实验同步"), "未登录时，即使旧布局中已选也不能出现")
            assertNotNull(text("校园卡"))
            capture("navigation")
            click("校园卡")
            click("跳过")
            assertFalse(showNavigation.value)
            assertEquals(initial.bottomNavigationItems, model.state.value.preferences.bottomNavigationItems)

            configured.value = true
            showNavigation.value = true
            settle()
            assertNotNull(text("物理实验同步"))
            click("物理实验同步")
            click("校园网")
            click("电费缴纳")
            capture("navigation-full")
            click("完成")
            assertTrue(showNavigation.value)
            assertNotNull(text("导航栏设置保存失败，请重试。"))
            canSave = true
            click("完成")
            assertFalse(showNavigation.value)
            assertEquals(listOf("GRADES", "CAMPUS_NETWORK", "ELECTRICITY"), model.state.value.preferences.bottomNavigationItems)
            assertTrue(model.state.value.preferences.isPhysicsLabEnabled)
        } finally { scene.close() }
    }
}
