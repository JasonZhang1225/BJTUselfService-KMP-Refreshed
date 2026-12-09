package team.bjtuss.bjtuselfservice.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import java.io.File
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.auth.LoginState
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

/**
 * 登录页按视口高度分档的布局回归（2026-12-09）：
 *
 * - iPhone SE 3（375×667dp）默认态必须一屏放下，滚动 `maxValue == 0`，
 *   输入框 46–48.dp、主按钮 46–48.dp、版本/检查更新 34–38.dp；
 * - iPhone 17 Pro / 16 Pro（402×874dp）不触发紧凑档，保持原来的 56.dp / 50.dp / 48.dp。
 *
 * 视口高度用像素 ÷ [Density.density] 计算；语义树里的滚动范围来自 `verticalScroll`，
 * 内容不满一屏时 Compose 仍会附带 `VerticalScrollAxisRange`（maxValue 为 0）。
 */
class LoginScreenCompactHeightTest {
    private data class Probe(
        val widthPx: Int,
        val heightPx: Int,
        val tagRects: Map<String, Rect>,
        val textRects: Map<String, Rect>,
        val scrollMax: Float,
    ) {
        fun nodeByTag(tag: String): Rect = checkNotNull(tagRects[tag]) { "缺少 testTag=$tag 的节点" }

        fun textRect(text: String): Rect? = textRects[text]
    }

    private fun render(
        widthDp: Int,
        heightDp: Int,
        name: String,
        fontScale: Float = 1f,
        dark: Boolean = false,
    ): Probe {
        val density = 3f
        val widthPx = (widthDp * density).toInt()
        val heightPx = (heightDp * density).toInt()
        var tagRects = emptyMap<String, Rect>()
        var textRects = emptyMap<String, Rect>()
        var scrollMax = -1f
        val scene = ImageComposeScene(
            width = widthPx,
            height = heightPx,
            density = Density(density, fontScale),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(useDarkTheme = dark, dynamicColorEnabled = false) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.pageCanvas),
                ) {
                    LoginScreen(
                        platform = PlatformInfo(PlatformFamily.IOS, "iOS 18.0"),
                        windowClass = WindowClass.Compact,
                        state = LoginState.SignedOut,
                        username = "",
                        password = "",
                        canRememberCredentials = true,
                        rememberCredentials = true,
                        storageReady = true,
                        storageMessage = null,
                        automationMessage = null,
                        onUsernameChange = {},
                        onPasswordChange = {},
                        onRememberCredentialsChange = {},
                        onLogin = {},
                        checkingUpdate = false,
                        onOpenVersionInfo = {},
                        onCheckUpdate = {},
                        onOpenRepository = {},
                    )
                }
            }
        }
        try {
            repeat(4) { scene.render(System.nanoTime()).close() }
            fun collect(node: SemanticsNode): List<SemanticsNode> =
                listOf(node) + node.children.flatMap(::collect)
            val nodes = scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
            // Rect 必须在场景存活时快照：scene.close() 后节点的 boundsInRoot 会归零。
            tagRects = nodes.mapNotNull { node ->
                node.config.getOrNull(SemanticsProperties.TestTag)?.let { it to node.boundsInRoot }
            }.toMap()
            textRects = nodes.mapNotNull { node ->
                val text = node.config.getOrNull(SemanticsProperties.Text).orEmpty()
                    .firstOrNull()?.text ?: return@mapNotNull null
                text to node.boundsInRoot
            }.toMap()
            scrollMax = nodes.mapNotNull { node ->
                node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
            }.firstOrNull()?.maxValue?.invoke() ?: 0f
            scene.render(System.nanoTime()).use { image ->
                image.encodeToData(EncodedImageFormat.PNG)?.bytes?.let { bytes ->
                    val target = File("../../.artifacts/login-compact-height/$name.png")
                    target.parentFile.mkdirs()
                    target.writeBytes(bytes)
                }
            }
        } finally {
            scene.close()
        }
        return Probe(widthPx, heightPx, tagRects, textRects, scrollMax)
    }

    private fun densityHeight(probe: Probe, rect: Rect): Float = rect.height / 3f

    @Test
    fun iPhoneSeFitsInOneScreenWithoutScrollOrClipping() = SwingUtilities.invokeAndWait {
        val probe = render(widthDp = 375, heightDp = 667, name = "iphone-se-375x667")
        // 默认态（无键盘、无验证码）内容必须完整落在 667dp 内，不能滚出一片空白。
        assertEquals(0f, probe.scrollMax, "375×667 默认态不应可滚动，实际 maxValue=${probe.scrollMax}")

        val username = probe.nodeByTag("login-username-field")
        val password = probe.nodeByTag("login-password-field")
        assertTrue(
            abs(densityHeight(probe, password) - densityHeight(probe, username)) < 1f,
            "两个输入框高度应一致：username=$username password=$password",
        )
        assertTrue(
            densityHeight(probe, username) in 45.5f..48.5f,
            "矮屏输入框高度应为 46–48dp，实际 ${densityHeight(probe, username)}",
        )

        val submit = probe.nodeByTag("login-submit")
        assertTrue(
            densityHeight(probe, submit) in 45.5f..48.5f,
            "矮屏主登录按钮应为 46–48dp，实际 ${densityHeight(probe, submit)}",
        )

        val version = probe.nodeByTag("login-version-action")
        val checkUpdate = probe.nodeByTag("login-check-update-action")
        listOf("版本" to version, "检查更新" to checkUpdate).forEach { (label, rect) ->
            assertTrue(
                densityHeight(probe, rect) in 33.5f..38.5f,
                "矮屏「$label」胶囊应为 34–38dp，实际 ${densityHeight(probe, rect)}",
            )
            assertTrue(
                densityHeight(probe, rect) < densityHeight(probe, submit) - 6f,
                "「$label」应明显低于主登录按钮：${densityHeight(probe, rect)} vs ${densityHeight(probe, submit)}",
            )
        }

        // 最底部一行（GitHub/Gitee）必须完整可见，且结束位置在屏幕内。
        val gitee = checkNotNull(probe.textRect("Gitee")) { "应显示 Gitee 仓库入口" }
        assertTrue(
            gitee.bottom <= probe.heightPx + 0.5f,
            "Gitee 不得越出 667dp 视口：$gitee / height=${probe.heightPx}",
        )
        assertTrue(
            gitee.right <= probe.widthPx + 0.5f,
            "Gitee 不得横向越界：$gitee / width=${probe.widthPx}",
        )
        // 测试场景不含系统 inset；真机 SE 的状态栏约 20dp 由 statusBarsPadding 补进滚动内容，
        // 预留这 20dp 后内容仍要完整落在 667dp 内。
        assertTrue(
            gitee.bottom <= (667 - 20) * 3f + 0.5f,
            "Gitee 应为 20dp 状态栏预留空间后仍不越界：$gitee",
        )
        // 品牌、登录卡与底部操作都在同一屏：关键文字全部存在。
        listOf("交大自由行", "登录", "学号", "密码", "版本 v${AppUpdateChecker.CURRENT_VERSION}", "GitHub")
            .forEach { text ->
                assertTrue(probe.textRect(text) != null, "矮屏应完整显示「$text」")
            }

        // 深色主题复用同一套紧凑尺寸与滚动结果，并留一张渲染图供目视。
        val dark = render(widthDp = 375, heightDp = 667, name = "iphone-se-375x667-dark", dark = true)
        assertEquals(0f, dark.scrollMax, "深色主题 375×667 也不应可滚动")
        assertTrue(dark.textRect("Gitee") != null, "深色主题下底部操作仍完整可见")
    }

    /**
     * 矮屏仍保留滚动兜底：系统大字号下内容必然超过一屏，`maxValue` 必须大于 0，
     * 用户能继续向下看到底部操作（验证码弹层与软键盘同样依赖这条滚动路径）。
     */
    @Test
    fun shortScreenStillScrollsWhenContentGrows() = SwingUtilities.invokeAndWait {
        val probe = render(widthDp = 375, heightDp = 667, name = "iphone-se-375x667-1.5x", fontScale = 1.5f)
        assertTrue(
            probe.scrollMax > 0f,
            "1.5× 字号下矮屏内容应可滚动，实际 maxValue=${probe.scrollMax}",
        )
        assertTrue(probe.textRect("Gitee") != null, "滚动兜底下底部操作仍在内容中")
    }

    @Test
    fun regularHeightKeepsOriginalMetrics() = SwingUtilities.invokeAndWait {
        val probe = render(widthDp = 402, heightDp = 874, name = "iphone-17-pro-402x874")
        assertEquals(0f, probe.scrollMax, "402×874 默认态不应可滚动，实际 maxValue=${probe.scrollMax}")

        val username = probe.nodeByTag("login-username-field")
        // 常规高度沿用 M3 Expressive OutlinedTextField 的默认高框（本版本实测约 66dp），
        // 只要明显高于矮屏 46–48dp 的紧凑框即可，不把组件库内部数值写死。
        assertTrue(
            densityHeight(probe, username) in 60f..72f,
            "常规高度输入框应保持 M3 默认高框，实际 ${densityHeight(probe, username)}",
        )
        val submit = probe.nodeByTag("login-submit")
        assertTrue(
            abs(densityHeight(probe, submit) - 50f) < 1.5f,
            "常规高度主按钮应保持 50dp，实际 ${densityHeight(probe, submit)}",
        )
        val version = probe.nodeByTag("login-version-action")
        assertTrue(
            abs(densityHeight(probe, version) - 48f) < 1.5f,
            "常规高度「版本」应保持 48dp 触区，实际 ${densityHeight(probe, version)}",
        )
        // 大屏内容不变：版本胶囊仍比矮屏（36dp）明显更高，登录按钮保持原高度。
        assertTrue(
            densityHeight(probe, version) > 44f,
            "常规屏不应套用矮屏的 36dp 次要操作高度：${densityHeight(probe, version)}",
        )
    }
}
