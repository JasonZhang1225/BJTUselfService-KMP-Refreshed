package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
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
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.feature.home.FlowerQuotePayload
import team.bjtuss.bjtuselfservice.shared.feature.home.FlowerQuoteRepository
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeIdleBucket
import team.bjtuss.bjtuselfservice.shared.feature.home.encodeFlowerQuotePayload
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.security.CredentialVault
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

/** 小花台词配置页的窄屏渲染：浅/深色覆盖官方与自定义 AI 两种状态。 */
class FlowerQuotesSettingsRenderTest {
    @Test fun rendersOfficialConfigPageInLightAndDark() = SwingUtilities.invokeAndWait {
        renderPage(
            fileName = "config-light.png",
            dark = false,
            initialTab = 0,
            customAiActive = false,
            marker = "当前首页生效：官方每日更新",
        )
        renderPage(
            fileName = "config-dark.png",
            dark = true,
            initialTab = 0,
            customAiActive = false,
            marker = "立即拉取最新语料",
        )
    }

    @Test fun rendersCustomAiConfigPageInLightAndDark() = SwingUtilities.invokeAndWait {
        renderPage(
            fileName = "config-ai-light.png",
            dark = false,
            initialTab = 1,
            customAiActive = true,
            marker = "当前首页生效：自定义 AI",
        )
        renderPage(
            fileName = "config-ai-dark.png",
            dark = true,
            initialTab = 1,
            customAiActive = true,
            marker = "生成与台词预览",
        )
    }

    @Test
    fun previewCapsulesListTenScenariosInRequiredOrder() {
        assertEquals(
            listOf(
                "上课中",
                "即将上课",
                "稍后有课",
                "DDL 提醒",
                "深夜",
                "周五",
                "满课",
                "下课",
                "无课",
                "周末",
            ),
            flowerPreviewBucketOrder.map(::flowerBucketChipLabel),
        )
        assertEquals(10, flowerPreviewBucketOrder.size)
        assertEquals(HomeIdleBucket.entries.toSet(), flowerPreviewBucketOrder.toSet())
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

    private fun renderPage(
        fileName: String,
        dark: Boolean,
        initialTab: Int,
        customAiActive: Boolean,
        marker: String,
    ) {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { CacheDatabaseSql.Schema.create(it) }
        val store = CacheStore(driver)
        seedRemote(store)
        if (customAiActive) seedCustomAi(store)
        val preferences = AppPreferences(
            flowerQuotesEnabled = true,
            flowerAiEnabled = customAiActive,
            flowerAiProvider = "DEEPSEEK",
            flowerAiBaseUrl = "https://api.deepseek.com/v1",
            flowerAiModel = "deepseek-chat",
        )
        val quotes = FlowerQuoteRepository(
            cache = store,
            apiKeyVault = FixedFlowerVault(
                if (customAiActive) {
                    Credentials(username = "flower-ai|https://api.deepseek.com", password = "sk-render-only")
                } else {
                    null
                },
            ),
        )
        val model = SettingsScreenModel(
            initialPreferences = preferences,
            persistPreferences = { true },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
        )
        val scene = ImageComposeScene(
            390,
            if (customAiActive) 2050 else 1080,
            Density(1f),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            val state by model.state.collectAsState()
            PlatformAppTheme(dark, false, paletteId = state.preferences.paletteId) {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalTopBarClearance provides 86.dp,
                    LocalBottomBarClearance provides 34.dp,
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.pageCanvas),
                    ) {
                        FlowerQuotesSettingsScreen(model, quotes, Modifier.fillMaxSize(), initialTab = initialTab)
                    }
                }
            }
        }
        try {
            var frame = 1_000_000_000L
            repeat(8) {
                scene.render(frame).close()
                frame += 16_000_000L
            }
            val texts = scene.texts()
            assertTrue(texts.contains(marker), "$fileName 应包含 $marker")
            assertTrue(texts.none { "参考语料" in it }, "$fileName 不应展示参考语料")
            assertTrue(texts.none { "生效中" in it }, "$fileName 不应出现重复的生效中徽标")
            assertTrue(texts.none { "旧桶继承" in it || "分桶" in it }, "$fileName 不应出现开发黑话")
            assertTrue(texts.none { "{ddlCount}" in it || "{count}" in it }, "$fileName 不应裸露模板占位符")
            assertTrue(texts.none { Regex("""\d+\s*·\s*官方""").containsMatchIn(it) }, "$fileName 胶囊不应再拼句数与来源")
            val sceneChipTops = listOf("上课中", "即将上课", "稍后有课").map { label ->
                val node = assertNotNull(
                    scene.nodeWithText(label),
                    "$fileName 缺少场景胶囊 $label",
                )
                node.boundsInRoot.top
            }
            assertEquals(
                1,
                sceneChipTops.map { it.roundToInt() }.distinct().size,
                "$fileName 的 10 个场景筛选应保持单行横向滑动",
            )
            if (customAiActive) {
                val providerTops = listOf("DeepSeek", "Gemini", "OpenRouter", "自定义").map { label ->
                    val node = assertNotNull(scene.nodeWithText(label), "$fileName 缺少服务商 $label")
                    node.boundsInRoot.top
                }
                assertEquals(
                    1,
                    providerTops.map { it.roundToInt() }.distinct().size,
                    "$fileName 的 4 个服务商胶囊应在同一行",
                )
                assertTrue(texts.contains("共 8 句 · 自定义 AI"))
                assertTrue(texts.contains("还有 3 项专属 1"))
                assertTrue(texts.contains("生成与台词预览"))
                assertTrue(
                    texts.any { Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}""").matches(it) },
                    "$fileName 应显示上次生成时间",
                )
            } else {
                assertTrue(texts.any { "官方每日更新" in it })
                assertTrue(texts.contains("gemini-4-neon"))
                assertTrue(texts.contains("80 句"))
                assertTrue(texts.contains("共 8 句 · 官方每日更新"))
                assertTrue(texts.contains("台词预览"))
                assertTrue(texts.contains("还有 3 项待办 1"))
                assertTrue(
                    texts.any { Regex("""\d{2}-\d{2} \d{2}:\d{2}""").matches(it) },
                    "$fileName 信息卡应显示短时间",
                )
                val pullNode = assertNotNull(scene.nodeWithText("立即拉取最新语料"))
                assertFalse(
                    pullNode.config.contains(SemanticsProperties.Disabled),
                    "$fileName 中「立即拉取最新语料」按钮应处于可点击状态",
                )
            }
            val image = scene.render(frame + 16_000_000L)
            try {
                val data = image.encodeToData(EncodedImageFormat.PNG)!!
                val outputDir = File(System.getenv("BJTU_FLOWER_QUOTES_UI_OUTPUT") ?: "build/reports/flower-quotes")
                val file = File(outputDir, fileName)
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

    private fun seedRemote(store: CacheStore) {
        val buckets = HomeIdleBucket.entries.associate { bucket ->
            bucket.name to (1..8).map { index -> remoteLine(bucket, index) }
        }
        val payload = FlowerQuotePayload(
            version = 2,
            date = "2026-12-14",
            updatedAt = REMOTE_PUBLISHED_AT,
            revision = "2026-12-14-$REMOTE_PUBLISHED_AT",
            source = "ai_generated",
            contextLabel = "农历冬月初六 · 冬季 · 周一",
            activeBuckets = HomeIdleBucket.entries.map { it.name },
            model = "gemini-4-neon",
            buckets = buckets,
        )
        store.putSetting("flower.quotes.remote.payload", encodeFlowerQuotePayload(payload))
        store.putSetting("flower.quotes.remote.updatedAt", payload.updatedAt.toString())
        store.putSetting("flower.quotes.remote.source", payload.source)
        store.putSetting("flower.quotes.remote.contextLabel", payload.contextLabel)
        store.putSetting("flower.quotes.remote.model", payload.model)
        store.putSetting("flower.quotes.remote.revision", payload.revision)
        store.putSetting("flower.quotes.remote.fetchedAt", REMOTE_FETCHED_AT.toString())
    }

    private fun seedCustomAi(store: CacheStore) {
        val buckets = HomeIdleBucket.entries.associate { bucket ->
            bucket.name to (1..8).map { index -> customLine(bucket, index) }
        }
        val payload = FlowerQuotePayload(
            version = 2,
            date = "2026-12-14",
            updatedAt = CUSTOM_GENERATED_AT,
            revision = "2026-12-14-$CUSTOM_GENERATED_AT",
            source = "ai_generated",
            activeBuckets = HomeIdleBucket.entries.map { it.name },
            model = "deepseek-chat",
            buckets = buckets,
        )
        store.putSetting("flower.quotes.custom.payload", encodeFlowerQuotePayload(payload))
        store.putSetting("flower.quotes.custom.updatedAt", payload.updatedAt.toString())
        store.putSetting("flower.quotes.custom.date", payload.date)
        store.putSetting("flower.quotes.ai.keyPresent", "true")
        store.putSetting("flower.quotes.ai.keyOrigin", "https://api.deepseek.com")
    }

    private fun remoteLine(bucket: HomeIdleBucket, index: Int): String = when (bucket) {
        HomeIdleBucket.URGENT_DDL -> "还有 {ddlCount} 项待办 $index"
        HomeIdleBucket.LATE_NIGHT -> "深夜台词 $index"
        HomeIdleBucket.FRIDAY_FINISHED -> "周五收工 $index"
        HomeIdleBucket.FINISHED_HEAVY_DAY -> "满课结束 $index"
        HomeIdleBucket.FINISHED_TODAY -> "今日下课 $index"
        HomeIdleBucket.FREE_WEEKDAY -> "今天没课 $index"
        HomeIdleBucket.FREE_WEEKEND -> "周末愉快 $index"
        HomeIdleBucket.IN_CLASS -> "上课中 $index"
        HomeIdleBucket.UPCOMING_SOON -> "即将上课 $index"
        HomeIdleBucket.UPCOMING_LATER -> "稍后有课 $index"
    }

    private fun customLine(bucket: HomeIdleBucket, index: Int): String = when (bucket) {
        HomeIdleBucket.URGENT_DDL -> "还有 {ddlCount} 项专属 $index"
        HomeIdleBucket.LATE_NIGHT -> "专属深夜 $index"
        HomeIdleBucket.FRIDAY_FINISHED -> "专属周五 $index"
        HomeIdleBucket.FINISHED_HEAVY_DAY -> "专属满课 $index"
        HomeIdleBucket.FINISHED_TODAY -> "专属下课 $index"
        HomeIdleBucket.FREE_WEEKDAY -> "专属无课 $index"
        HomeIdleBucket.FREE_WEEKEND -> "专属周末 $index"
        HomeIdleBucket.IN_CLASS -> "专属上课中 $index"
        HomeIdleBucket.UPCOMING_SOON -> "专属即将上课 $index"
        HomeIdleBucket.UPCOMING_LATER -> "专属稍后有课 $index"
    }

    private fun ImageComposeScene.texts(): List<String> = textNodes().mapNotNull { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
    }

    private fun ImageComposeScene.textNodes(): List<SemanticsNode> = semanticsOwners.flatMap { owner ->
        fun collect(node: SemanticsNode): List<SemanticsNode> =
            listOf(node) + node.children.flatMap(::collect)
        collect(owner.unmergedRootSemanticsNode)
    }

    private fun ImageComposeScene.nodeWithText(text: String): SemanticsNode? =
        textNodes().firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
        }

    private class FixedFlowerVault(private val credentials: Credentials?) : CredentialVault {
        override suspend fun save(credentials: Credentials) = Unit
        override suspend fun load(): Credentials? = credentials
        override suspend fun clear() = Unit
    }

    private companion object {
        /** 2026-12-14 00:06 Asia/Shanghai. */
        const val REMOTE_PUBLISHED_AT = 1_797_177_960_000L

        /** 2026-12-14 10:06 Asia/Shanghai. */
        const val REMOTE_FETCHED_AT = 1_797_213_960_000L

        /** 2026-12-14 09:48 Asia/Shanghai. */
        const val CUSTOM_GENERATED_AT = 1_797_212_880_000L
    }
}
