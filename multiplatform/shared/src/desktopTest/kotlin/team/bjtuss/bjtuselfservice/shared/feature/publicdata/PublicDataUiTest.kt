package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSyncItem
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSyncItemState
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.shell.HomeSyncDetailRow
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

/** 公开数据源卡片与同步状态面板的桌面离屏渲染回归：只使用仓库脱敏 fixture。 */
class PublicDataUiTest {
    private val fixturePayload = (parsePublicDataSourceJson(PUBLIC_DATA_FIXTURE_V1_JSON) as PublicDataParseResult.Valid).payload
    private val successAt = 1_797_561_000L // 2026-12-18 10:30 北京时间

    @Test
    fun cardShowsNonOfficialBadgeRiskNoticeContentAndFailureRetention() = SwingUtilities.invokeAndWait {
        for (dark in listOf(false, true)) for (scale in listOf(1f, 1.5f)) {
            var refreshClicks = 0
            val state = PublicDataState(
                payload = fixturePayload,
                lastSuccessAtEpochSeconds = successAt,
                failureReason = "HTTP 503",
            )
            val scene = cardScene(state, dark, scale) { refreshClicks += 1 }
            try {
                pump(scene)
                val texts = textValues(scene)
                listOf(
                    "公开数据源",
                    "公告与节假日",
                    "非官方 · 社区整理",
                    PublicDataOrigin.COMMUNITY.notice,
                    "最近成功：12月18日 10:30",
                    "刷新失败：HTTP 503（已保留上次有效内容）",
                    "公告",
                    "2 条",
                    "节假日",
                    "4 项",
                    "【示例】期末考试周日程提醒",
                    "【示例】寒假离校与返校安排",
                    "元旦",
                    "寒假开始（示例）",
                    "调休上班（示例）",
                ).forEach { expected ->
                    assertTrue(expected in texts, "深色=$dark 缩放=$scale 缺少文本：$expected；实际：$texts")
                }
                assertTrue("刷新" in texts, "失败后仍可点刷新")
                if (scale == 1f) {
                    textNodes(scene).forEach { node ->
                        val bounds = node.boundsInRoot
                        assertTrue(
                            bounds.left >= -0.5f && bounds.right <= 375f + 0.5f,
                            "窄屏不得横向溢出：${node.text()} ${node.boundsInRoot}",
                        )
                    }
                    capture(scene, "card-${if (dark) "dark" else "light"}.png")
                }
                clickText(scene, "刷新")
                pump(scene, 2)
                assertEquals(1, refreshClicks, "点按刷新按钮应触发回调")
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun cardCoversEmptyLoadingAndFailedWithoutCacheStates() = SwingUtilities.invokeAndWait {
        val loading = cardScene(PublicDataState(isRefreshing = true), dark = false, scale = 1f) {}
        try {
            pump(loading)
            val loadingTexts = textValues(loading)
            assertTrue("刷新中…" in loadingTexts)
            assertTrue(loadingTexts.any { it.startsWith("尚未获取公告与节假日") }, loadingTexts.toString())
            capture(loading, "card-loading-light.png")
        } finally {
            loading.close()
        }

        val failedEmpty = cardScene(PublicDataState(failureReason = "连接超时"), dark = true, scale = 1f) {}
        try {
            pump(failedEmpty)
            val failedTexts = textValues(failedEmpty)
            assertTrue("刷新失败：连接超时" in failedTexts, failedTexts.toString())
            assertTrue(failedTexts.none { "已保留上次有效内容" in it })
            assertTrue("刷新" in failedTexts)
            capture(failedEmpty, "card-failed-empty-dark.png")
        } finally {
            failedEmpty.close()
        }
    }

    @Test
    fun cardDistinguishesOfficialOrigin() = SwingUtilities.invokeAndWait {
        val official = fixturePayload.copy(origin = "official")
        val scene = cardScene(
            PublicDataState(payload = official, lastSuccessAtEpochSeconds = successAt),
            dark = false,
            scale = 1f,
        ) {}
        try {
            pump(scene)
            val texts = textValues(scene)
            assertTrue("官方发布" in texts)
            assertTrue(PublicDataOrigin.OFFICIAL.notice in texts)
            assertTrue("非官方 · 社区整理" !in texts, "官方内容不应显示非官方胶囊：$texts")
            assertTrue(texts.none { it.contains("非学校官方发布") })
            capture(scene, "card-official-light.png")
        } finally {
            scene.close()
        }
    }

    @Test
    fun syncPanelShowsPublicDataSourceAndSitesPersonalSyncAsSeparateRows() = SwingUtilities.invokeAndWait {
        val publicItem = publicDataSourceSyncItem(
            PublicDataState(
                payload = fixturePayload,
                lastSuccessAtEpochSeconds = successAt,
                failureReason = "HTTP 503",
            ),
        )
        val sitesItem = sitesPersonalSyncItem(
            SitesPersonalSyncSnapshot(
                available = true,
                paired = true,
                phaseFailure = true,
                phaseLabel = "已停止：Site 不再接受本机（设备被撤销或令牌失效），请重新配对。",
                lastSuccessAtEpochSeconds = 1_797_560_000L,
                lastError = "HTTP 401",
            ),
        )
        val existing = HomeSyncItem("统一身份认证", "已完成", HomeSyncItemState.SUCCESS)
        assertEquals(listOf("统一身份认证", "公开数据源", "Sites 个人同步"), listOf(existing, publicItem, sitesItem).map { it.title })

        val scene = ImageComposeScene(430, 900, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        HomeSyncDetailRow(existing)
                        HomeSyncDetailRow(publicItem)
                        HomeSyncDetailRow(sitesItem)
                    }
                }
            }
        }
        try {
            pump(scene)
            val texts = textValues(scene)
            listOf(
                "公开数据源",
                "Sites 个人同步",
                "最近成功：12月18日 10:30",
                "最近成功：12月18日 10:13",
                "失败原因：HTTP 503",
                "失败原因：HTTP 401",
                "刷新失败，已保留上次有效内容",
                "已停止：Site 不再接受本机（设备被撤销或令牌失效），请重新配对。",
            ).forEach { expected -> assertTrue(expected in texts, "同步面板缺少文本：$expected；实际：$texts") }

            val publicTop = node(scene, "公开数据源").boundsInRoot.top
            val publicReasonTop = node(scene, "失败原因：HTTP 503").boundsInRoot.top
            val sitesTop = node(scene, "Sites 个人同步").boundsInRoot.top
            val sitesReasonTop = node(scene, "失败原因：HTTP 401").boundsInRoot.top
            assertTrue(publicTop < publicReasonTop, "公开数据源的失败原因应位于自己行内")
            assertTrue(publicReasonTop < sitesTop, "公开数据源与 Sites 个人同步分属两行")
            assertTrue(sitesTop < sitesReasonTop, "Sites 失败原因应位于 Sites 行内")
            assertEquals(1, texts.count { it == "失败原因：HTTP 503" })
            assertEquals(1, texts.count { it == "失败原因：HTTP 401" })
            capture(scene, "sync-panel-separate-light.png")
        } finally {
            scene.close()
        }
    }

    @Test
    fun settingsWorkspaceShowsPublicDataGroupBetweenCourseExperienceAndNavigation() = SwingUtilities.invokeAndWait {
        val model = SettingsScreenModel(
            initialPreferences = AppPreferences(theme = "Light", dynamicColor = false),
            persistPreferences = { true },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
        )
        var refreshClicks = 0
        val state = PublicDataState(payload = fixturePayload, lastSuccessAtEpochSeconds = successAt)
        val scene = ImageComposeScene(390, 5200, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                CompositionLocalProvider(
                    LocalTopBarClearance provides 86.dp,
                    LocalBottomBarClearance provides 34.dp,
                ) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                        SettingsWorkspace(
                            model = model,
                            accountName = "示例用户 · fixture",
                            platform = PlatformInfo(PlatformFamily.Android, "Android 16", isWindows = false),
                            expanded = false,
                            onLogout = {},
                            modifier = Modifier.fillMaxSize(),
                            publicDataCard = {
                                PublicDataSourceCard(
                                    state = state,
                                    onRefresh = { refreshClicks += 1 },
                                )
                            },
                        )
                    }
                }
            }
        }
        try {
            pump(scene)
            val courseTop = node(scene, "课程体验").boundsInRoot.top
            val publicGroupTop = node(scene, "公开信息").boundsInRoot.top
            val navTop = node(scene, "导航与本机行为").boundsInRoot.top
            assertTrue(courseTop < publicGroupTop && publicGroupTop < navTop, "公开信息分组应位于课程体验与导航之间")
            val texts = textValues(scene)
            assertTrue("非官方 · 社区整理" in texts)
            assertTrue(PublicDataOrigin.COMMUNITY.notice in texts)
            assertTrue("【示例】期末考试周日程提醒" in texts)
            assertTrue("最近成功：12月18日 10:30" in texts)
            clickText(scene, "刷新")
            pump(scene, 2)
            assertEquals(1, refreshClicks)
            capture(scene, "settings-public-data-light.png")
        } finally {
            scene.close()
        }
    }

    private fun cardScene(
        state: PublicDataState,
        dark: Boolean,
        scale: Float,
        onRefresh: () -> Unit,
    ): ImageComposeScene {
        val width = 375
        val height = if (scale > 1f) 2400 else 1500
        return ImageComposeScene(width, height, Density(1f, scale), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(dark, false) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                    Box(Modifier.width(375.dp).padding(16.dp)) {
                        PublicDataSourceCard(state = state, onRefresh = onRefresh)
                    }
                }
            }
        }
    }

    private fun capture(scene: ImageComposeScene, name: String) {
        val data = assertNotNull(scene.render(3_000_000_000L).use { it.encodeToData(EncodedImageFormat.PNG) })
        try {
            val file = File("build/reports/public-data-ui/$name")
            file.parentFile.mkdirs()
            file.writeBytes(data.bytes)
            assertTrue(file.length() > 1000L, "渲染截图应非空：$name")
        } finally {
            data.close()
        }
    }

    private fun pump(scene: ImageComposeScene, frames: Int = 6) {
        var time = 1_000_000_000L
        repeat(frames) {
            scene.render(time).close()
            time += 16_000_000L
        }
    }

    private fun clickText(scene: ImageComposeScene, text: String) {
        val bounds = node(scene, text).boundsInRoot
        val center = Offset(bounds.center.x, bounds.center.y)
        scene.sendPointerEvent(PointerEventType.Press, center)
        scene.sendPointerEvent(PointerEventType.Release, center)
    }

    private fun node(scene: ImageComposeScene, text: String): SemanticsNode = nodes(scene)
        .filter { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } }
        .minBy { it.boundsInRoot.top }

    private fun textNodes(scene: ImageComposeScene): List<SemanticsNode> = nodes(scene).filter { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().isNotEmpty()
    }

    private fun textValues(scene: ImageComposeScene): List<String> = nodes(scene).flatMap { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    }

    private fun SemanticsNode.text(): String =
        config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("/") { it.text }

    private fun nodes(scene: ImageComposeScene): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}
