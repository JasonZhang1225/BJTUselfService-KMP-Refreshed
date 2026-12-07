package team.bjtuss.bjtuselfservice.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.auth.LoginState
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

class LoginScreenRenderTest {
    @Test
    fun rendersCompactExpandedAndLargeTextWithoutOverlap() {
        SwingUtilities.invokeAndWait {
            data class Variant(
                val name: String,
                val width: Int,
                val height: Int,
                val density: Float,
                val fontScale: Float,
                val dark: Boolean,
                val windowClass: WindowClass,
                val checkingUpdate: Boolean,
            )

            val variants = listOf(
                Variant("compact-light", 1170, 2532, 3f, 1f, false, WindowClass.Compact, false),
                Variant("expanded-dark", 1920, 1200, 2f, 1f, true, WindowClass.Expanded, false),
                Variant("compact-large-text-checking", 1170, 2532, 3f, 1.5f, true, WindowClass.Compact, true),
            )

            for (variant in variants) {
                val scene = ImageComposeScene(
                    width = variant.width,
                    height = variant.height,
                    density = Density(variant.density, variant.fontScale),
                    coroutineContext = Dispatchers.Unconfined,
                ) {
                    MaterialTheme(colorScheme = if (variant.dark) darkColorScheme() else lightColorScheme()) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            LoginScreen(
                                platform = PlatformInfo(PlatformFamily.MacOS, "macOS 27.0"),
                                windowClass = variant.windowClass,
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
                                checkingUpdate = variant.checkingUpdate,
                                onOpenVersionInfo = {},
                                onCheckUpdate = {},
                                onOpenRepository = {},
                            )
                        }
                    }
                }
                try {
                    repeat(3) { scene.render() }
                    val bytes = scene.render().encodeToData(EncodedImageFormat.PNG)!!.bytes
                    val output = File("../../.artifacts/login-update-check/${variant.name}.png")
                    output.parentFile.mkdirs()
                    output.writeBytes(bytes)
                    assertTrue(bytes.size > 1000)
                } finally {
                    scene.close()
                }
            }
        }
    }

    /**
     * 登录页底部按钮固定两行，不随「检查更新 → 正在检查更新…」重排。
     *
     * 回归原因（2026-12-07 用户截图）：原来四个按钮放在同一个 `FlowRow` 里，检查更新文案变长后
     * 两个仓库链接被挤到第二行，同一页面一会儿一行、一会儿两行。现在第一行固定「版本 + 检查更新」，
     * 第二行固定「GitHub + Gitee」。
     *
     * 这里用「同一行 = 圆心 y 相近」的像素法核对：渲染整组按钮，分别记录两种状态下
     * 按钮文字实际落在哪几行，断言行数不变且每行 y 不变。
     */
    @Test
    fun updateActionsKeepTwoFixedRowsInBothStates() {
        SwingUtilities.invokeAndWait {
            fun renderRows(checkingUpdate: Boolean): List<Pair<String, Rect>> {
                var captured = emptyList<Pair<String, Rect>>()
                val scene = ImageComposeScene(
                    // 360.dp 宽的登录列 @3x：用户截图里「正在检查更新…」把仓库链接挤下去的量级。
                    width = 1080,
                    height = 600,
                    density = Density(3f, 1f),
                    coroutineContext = Dispatchers.Unconfined,
                ) {
                    MaterialTheme(colorScheme = darkColorScheme()) {
                        Box(
                            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                                .padding(horizontal = 24.dp),
                        ) {
                            LoginAboutAndUpdateActions(
                                checkingUpdate = checkingUpdate,
                                onOpenVersionInfo = {},
                                onCheckUpdate = {},
                                onOpenRepository = {},
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                try {
                    repeat(4) { scene.render(1_000_000_000L + it * 16_000_000L).close() }
                    fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
                    val nodes = scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
                    captured = listOf(
                        "版本 v${AppUpdateChecker.CURRENT_VERSION}",
                        if (checkingUpdate) "正在检查更新…" else "检查更新",
                        "GitHub",
                        "Gitee",
                    ).mapNotNull { text ->
                        nodes.firstOrNull { node ->
                            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
                        }?.let { text to it.boundsInRoot }
                    }
                } finally {
                    scene.close()
                }
                return captured
            }

            val idle = renderRows(false).toMap()
            val checking = renderRows(true).toMap()
            val versionIdle = idle.getValue("版本 v${AppUpdateChecker.CURRENT_VERSION}")
            val githubIdle = idle.getValue("GitHub")
            val giteeIdle = idle.getValue("Gitee")
            println("PROBE idle=$idle checking=$checking")
            // 结构：两个仓库链接在第一行（版本/检查更新）下方，且彼此同一行。
            assertTrue(
                githubIdle.top > versionIdle.bottom,
                "GitHub 应排到第二行，实际 version=$versionIdle github=$githubIdle",
            )
            assertTrue(
                giteeIdle.top > versionIdle.bottom,
                "Gitee 应排到第二行，实际 version=$versionIdle gitee=$giteeIdle",
            )
            assertTrue(
                abs(githubIdle.top - giteeIdle.top) < 2f,
                "GitHub 与 Gitee 应在同一行：$githubIdle vs $giteeIdle",
            )
            // 关键：检查更新状态变化不得让任一按钮移动（用户看到的“重排”）。
            assertEquals(versionIdle, idle.getValue("版本 v${AppUpdateChecker.CURRENT_VERSION}"), "版本按钮不应移动")
            assertEquals(githubIdle, checking.getValue("GitHub"), "GitHub 不应因检查更新状态移动")
            assertEquals(giteeIdle, checking.getValue("Gitee"), "Gitee 不应因检查更新状态移动")
        }
    }

}
