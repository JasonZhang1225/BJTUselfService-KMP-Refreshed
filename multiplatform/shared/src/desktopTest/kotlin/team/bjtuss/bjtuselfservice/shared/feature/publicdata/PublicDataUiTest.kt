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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRepository
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeStatus
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSchedulePresentation
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSyncItem
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSyncItemState
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.home.LocalHomeSchedule
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.shell.HomeSyncDetailRow
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import kotlin.time.Instant

/** 公开数据源卡片与同步状态面板的桌面离屏渲染回归：只使用仓库脱敏 fixture。 */
class PublicDataUiTest {
    private val fixturePayload = (parsePublicDataSourceJson(PUBLIC_DATA_FIXTURE_V1_JSON) as PublicDataParseResult.Valid).payload
    private val successAt = 1_797_561_000L // 2026-12-18 10:30 北京时间

    @Test
    fun cardShowsSummaryContentAndFailureRetention() = SwingUtilities.invokeAndWait {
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
                    "公告 2 条、校历日期 4 项",
                    "最近成功：12月18日 10:30",
                    "刷新失败：HTTP 503（已保留上次有效内容）",
                    "公告",
                    "2 条",
                    "校历日期",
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
            assertTrue(loadingTexts.any { it.startsWith("公告、校历日期与活动主题") }, loadingTexts.toString())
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
    fun cardDoesNotPresentCommunityFeedAsOfficialNotice() = SwingUtilities.invokeAndWait {
        val official = fixturePayload.copy(origin = "official")
        val scene = cardScene(
            PublicDataState(payload = official, lastSuccessAtEpochSeconds = successAt),
            dark = false,
            scale = 1f,
        ) {}
        try {
            pump(scene)
            val texts = textValues(scene)
            assertTrue("官方发布" !in texts)
            assertTrue(texts.any { it.startsWith("由社区维护") })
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
            val publicGroupTop = node(scene, "公开数据与小花").boundsInRoot.top
            val navTop = node(scene, "导航与本机行为").boundsInRoot.top
            assertTrue(courseTop < publicGroupTop && publicGroupTop < navTop, "公开信息分组应位于课程体验与导航之间")
            val texts = textValues(scene)
            assertTrue("非官方 · 社区整理" !in texts)
            assertTrue(node(scene, "小花会说台词").boundsInRoot.top > node(scene, "公开数据源").boundsInRoot.top)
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

    @Test
    fun cardFormatsAnnouncementTimeAndAllowsOpeningReadHistory() = SwingUtilities.invokeAndWait {
        val beijing = TimeZone.of("Asia/Shanghai")
        val now = Instant.parse("2026-12-23T12:00:00+08:00")
        val state = PublicDataState(
            payload = fixturePayload,
            lastSuccessAtEpochSeconds = successAt,
            readAnnouncementIds = setOf("fixture-announcement-2"),
        )
        val openedUrls = mutableListOf<String>()
        val scene = ImageComposeScene(430, 1400, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(useDarkTheme = true, dynamicColorEnabled = false) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                    Box(Modifier.width(430.dp).padding(16.dp)) {
                        PublicDataSourceCard(
                            state = state,
                            onRefresh = {},
                            expanded = true,
                            nowInstant = now,
                            timeZone = beijing,
                            onOpenExternalUrl = { openedUrls += it },
                        )
                    }
                }
            }
        }
        try {
            pump(scene)
            val texts = textValues(scene)
            assertTrue("发布 12月17日 15:30" in texts, "应格式化为人类可读时间：$texts")
            assertTrue("有效至 2027年2月20日" in texts, "跨年截止日期应带年份：$texts")
            assertTrue(texts.none { "T09:00:00" in it || "T15:30:00" in it }, "不得展示原始 ISO 时间：$texts")
            assertTrue("已读" in texts && "未读" in texts, "应轻量区分已读与未读状态：$texts")

            // 已读公告在设置页仍可点开查看完整详情并打开外链
            clickText(scene, "【示例】寒假离校与返校安排")
            pump(scene, 6)
            val sheetTexts = textValues(scene)
            assertTrue("公告详情" in sheetTexts, "点击设置页已读公告应弹出详情：$sheetTexts")
            assertTrue("打开相关链接" in sheetTexts, "带外链公告应提供打开链接按钮：$sheetTexts")
            clickText(scene, "打开相关链接")
            pump(scene, 2)
            assertEquals(listOf("https://example.invalid/notices/fixture-2"), openedUrls)
        } finally {
            scene.close()
        }
    }

    @Test
    fun homeAnnouncementBarShowsAboveAnchorDismissesAndOpensDetail() = SwingUtilities.invokeAndWait {
        val beijing = TimeZone.of("Asia/Shanghai")
        val nowInstant = Instant.parse("2026-12-23T12:00:00+08:00")
        val schedule = HomeSchedulePresentation(
            courses = emptyList(),
            supplementalCourses = emptyList(),
            currentWeek = 15,
            today = LocalDate(2026, 12, 23),
        )
        val announcements = listOf(
            PublicDataAnnouncement(
                id = "ann-old",
                title = "旧普通公告",
                body = "旧公告正文",
                publishedAt = "2026-12-20T09:00:00+08:00",
            ),
            PublicDataAnnouncement(
                id = "ann-new",
                title = "欢迎使用新版本，我们加入了公告显示功能",
                body = "完整公告正文：支持在首页顶部轻提示，点击可查看全文。",
                publishedAt = "2026-12-23T10:32:00+08:00",
                url = "https://example.invalid/notices/new",
            ),
        )
        var readIds by mutableStateOf(emptySet<String>())
        val scene = ImageComposeScene(375, 900, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(useDarkTheme = true, dynamicColorEnabled = false) {
                CompositionLocalProvider(LocalHomeSchedule provides schedule) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                        HomeWorkspace(
                            model = HomeScreenModel(object : HomeStatusRepository {
                                override fun load(): HomeStatus? = null
                                override suspend fun refresh(): HomeStatusRefreshResult =
                                    HomeStatusRefreshResult.Success(HomeStatus("0", "100", "100"))
                            }),
                            platform = PlatformInfo(PlatformFamily.Android, "Android 16"),
                            expanded = false,
                            homework = emptyList(),
                            exams = emptyList(),
                            phyVlabEvents = emptyList(),
                            currentWeek = 15,
                            now = LocalDateTime(2026, 12, 23, 12, 0),
                            nowInstant = nowInstant,
                            timeZone = beijing,
                            isAgendaLoading = false,
                            onOpenMailbox = {},
                            onOpenHomework = {},
                            onOpenExams = {},
                            changes = emptyList(),
                            onClearAllChanges = {},
                            onClearChangeDomain = {},
                            onOpenChangeDomain = {},
                            hasCachedAgenda = true,
                            hasCourseSchedule = true,
                            publicDataAnnouncements = announcements,
                            readAnnouncementIds = readIds,
                            onMarkAnnouncementRead = { readIds = readIds + it },
                            onMarkAnnouncementsRead = { readIds = readIds + it },
                        )
                    }
                }
            }
        }
        try {
            pump(scene, 12)
            val texts = textValues(scene)
            assertTrue("欢迎使用新版本，我们加入了公告显示功能" in texts, "应优先展示最新一条未读公告：$texts")
            assertTrue("2 条新公告" in texts, "多条未读时应显示数量角标：$texts")
            assertTrue(texts.none { "·" in it && "公告" in it }, "公告条不得使用 · 分隔符：$texts")
            val barNode = node(scene, "欢迎使用新版本，我们加入了公告显示功能")
            assertTrue(barNode.boundsInRoot.right <= 375f + 0.5f, "窄屏公告条不得溢出：${barNode.boundsInRoot}")
            // 公告条应位于主锚点内容上方（y 更小）
            val weekHeaderTop = nodes(scene)
                .firstOrNull { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { "周" in it.text } }
                ?.boundsInRoot?.top
            if (weekHeaderTop != null) {
                assertTrue(barNode.boundsInRoot.bottom < weekHeaderTop, "公告条应位于首页顶部主区域上方")
            }
            capture(scene, "home-announcement-bar-dark.png")

            // 点击公告条弹出详情，点「我知道了」标为已读并自动切到下一条未读公告
            clickText(scene, "欢迎使用新版本，我们加入了公告显示功能")
            pump(scene, 8)
            val sheetTexts = textValues(scene)
            assertTrue("公告详情" in sheetTexts, sheetTexts.toString())
            assertTrue("发布 12月23日 10:32" in sheetTexts, sheetTexts.toString())
            assertTrue("完整公告正文：支持在首页顶部轻提示，点击可查看全文。" in sheetTexts, sheetTexts.toString())
            assertTrue("我知道了" in sheetTexts, sheetTexts.toString())

            clickText(scene, "我知道了")
            pump(scene, 8)
            assertEquals(setOf("ann-new"), readIds)
            val afterFirstRead = textValues(scene)
            assertTrue("旧普通公告" in afterFirstRead, "关闭第一条后应展示剩余未读公告：$afterFirstRead")
            assertFalse("2 条新公告" in afterFirstRead, "只剩一条未读时不显示多条角标：$afterFirstRead")

            // 点击右侧 × 关闭最后一条未读后，公告条彻底收起
            clickContentDescription(scene, "关闭公告")
            pump(scene, 8)
            assertEquals(setOf("ann-new", "ann-old"), readIds)
            val afterAllRead = textValues(scene)
            assertFalse("旧普通公告" in afterAllRead, "全部已读后公告条应收起：$afterAllRead")
            assertFalse("欢迎使用新版本，我们加入了公告显示功能" in afterAllRead)
        } finally {
            scene.close()
        }
    }

    @Test
    fun homeAnnouncementBarFitsNarrowLargeFontAndWideScreens() = SwingUtilities.invokeAndWait {
        val announcements = listOf(
            PublicDataAnnouncement(
                id = "a1",
                title = "这是一条非常长非常长用于验证窄屏和大字号单行省略不溢出的系统公告标题",
                publishedAt = "2026-12-23T10:32:00+08:00",
            ),
            PublicDataAnnouncement(
                id = "a2",
                title = "第二条公告",
                publishedAt = "2026-12-22T09:00:00+08:00",
            ),
        )
        for ((width, scale) in listOf(375 to 1.5f, 960 to 1f)) for (dark in listOf(false, true)) {
            val scene = ImageComposeScene(width, 260, Density(1f, scale), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(useDarkTheme = dark, dynamicColorEnabled = false) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas).padding(16.dp)) {
                        HomeAnnouncementBar(
                            unreadAnnouncements = announcements,
                            onOpen = {},
                            onDismissTop = {},
                        )
                    }
                }
            }
            try {
                pump(scene)
                textNodes(scene).forEach { node ->
                    val bounds = node.boundsInRoot
                    assertTrue(
                        bounds.left >= -0.5f && bounds.right <= width.toFloat() + 0.5f,
                        "width=$width scale=$scale dark=$dark 横向溢出：${node.text()} ${node.boundsInRoot}",
                    )
                }
            } finally {
                scene.close()
            }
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

    private fun clickContentDescription(scene: ImageComposeScene, description: String) {
        val target = nodes(scene).first { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == description }
        }
        val center = Offset(target.boundsInRoot.center.x, target.boundsInRoot.center.y)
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
