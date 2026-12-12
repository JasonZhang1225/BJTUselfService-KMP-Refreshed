package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.feature.home.FlowerQuoteRepository
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.security.CredentialVault
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

/** 小花台词配置页的窄屏渲染：确认四端共享 Compose 页面在浅/深色下都能完整展示。 */
class FlowerQuotesSettingsRenderTest {
    @Test fun rendersConfigPageInLightAndDark() = SwingUtilities.invokeAndWait {
        listOf(
            Triple(false, "config-light.png", "官方语料库"),
            Triple(true, "config-dark.png", "立即拉取最新语料"),
        ).forEach { (dark, fileName, marker) ->
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { CacheDatabaseSql.Schema.create(it) }
            val store = CacheStore(driver)
            val quotes = FlowerQuoteRepository(
                cache = store,
                apiKeyVault = object : CredentialVault {
                    override suspend fun save(credentials: Credentials) = Unit
                    override suspend fun load(): Credentials? = null
                    override suspend fun clear() = Unit
                },
            )
            val model = SettingsScreenModel(
                initialPreferences = AppPreferences(flowerAiEnabled = true),
                persistPreferences = { true },
                clearAccountCache = { true },
                wipeAllLocalData = { true },
                checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
            )
            val scene = ImageComposeScene(390, 3200, Density(1f), coroutineContext = Dispatchers.Unconfined) {
                val state by model.state.collectAsState()
                PlatformAppTheme(dark, false, paletteId = state.preferences.paletteId) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalTopBarClearance provides 86.dp,
                        LocalBottomBarClearance provides 34.dp,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            FlowerQuotesSettingsScreen(model, quotes, Modifier.fillMaxSize())
                        }
                    }
                }
            }
            try {
                var frame = 1_000_000_000L
                repeat(6) {
                    scene.render(frame).close()
                    frame += 16_000_000L
                }
                assertTrue(scene.texts().contains(marker), "$fileName 应包含 $marker")
                assertTrue(scene.texts().contains("App 内置词库"))
                assertTrue(scene.texts().none { "官方语料服务暂未开放" in it }, "已配置官方地址时不应显示暂未开放")
                assertTrue(scene.texts().none { "兜底" in it }, "$fileName 不应再出现「兜底」文案")
                assertTrue(scene.texts().contains("立即拉取最新语料"))
                assertTrue(scene.texts().contains("分桶语料预览"))
                val pullNode = scene.semanticsOwners.flatMap { owner ->
                    fun collect(node: SemanticsNode): List<SemanticsNode> =
                        listOf(node) + node.children.flatMap(::collect)
                    collect(owner.rootSemanticsNode)
                }.first { node ->
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "立即拉取最新语料" }
                }
                assertFalse(
                    pullNode.config.contains(SemanticsProperties.Disabled),
                    "$fileName 中「立即拉取最新语料」按钮应处于可点击状态",
                )
                val image = scene.render(frame + 16_000_000L)
                try {
                    val data = image.encodeToData(EncodedImageFormat.PNG)!!
                    val file = File("build/reports/flower-quotes/$fileName")
                    file.parentFile.mkdirs()
                    file.writeBytes(data.bytes)
                    data.close()
                    assertTrue(file.length() > 1000L)
                } finally {
                    image.close()
                }
            } finally {
                scene.close()
                driver.close()
            }
        }
    }

    @Test
    fun originChangeClearsPendingApiKeyInput() {
        assertTrue(
            shouldClearPendingApiKey(
                "https://api.deepseek.com/v1",
                "https://api.openai.com/v1",
            ),
        )
        assertTrue(
            shouldClearPendingApiKey(
                "https://api.deepseek.com/v1",
                "https://api.deepseek.com:8443/v1",
            ),
        )
        assertFalse(
            shouldClearPendingApiKey(
                "https://api.deepseek.com/v1",
                "https://api.deepseek.com/v2/chat",
            ),
        )
    }

    private fun ImageComposeScene.texts(): List<String> = semanticsOwners.flatMap { owner ->
        fun collect(node: SemanticsNode): List<String> =
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                node.children.flatMap(::collect)
        collect(owner.unmergedRootSemanticsNode)
    }
}
