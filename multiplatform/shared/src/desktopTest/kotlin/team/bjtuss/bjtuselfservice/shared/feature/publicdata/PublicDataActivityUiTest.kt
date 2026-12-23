package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeStatus
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRepository
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSchedulePresentation
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.home.LocalHomeSchedule
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import kotlin.time.Instant

class PublicDataActivityUiTest {
    @Test
    fun cardShowsAnnouncementAndSeparatesCloseThemeFromContent() = SwingUtilities.invokeAndWait {
        var closeClicks = 0
        var restoreClicks = 0
        val activity = debugPreviewPublicDataActivity(PublicDataActivityTheme.CHRISTMAS)
        val scene = cardScene(
            activity = activity,
            themeApplied = true,
            theme = PublicDataActivityTheme.CHRISTMAS,
            dark = false,
            scale = 1f,
            onDismiss = { closeClicks += 1 },
            onRestore = { restoreClicks += 1 },
        )
        try {
            pump(scene)
            val texts = textValues(scene)
            listOf("圣诞", "关闭活动主题", activity.announcement).forEach { expected ->
                assertTrue(expected in texts, "活动卡缺少文本：$expected；实际：$texts")
            }
            clickText(scene, "关闭活动主题")
            pump(scene, 2)
            assertEquals(1, closeClicks)
            assertEquals(0, restoreClicks)
        } finally {
            scene.close()
        }

        val dismissedScene = cardScene(
            activity = activity,
            themeApplied = false,
            theme = null,
            dark = false,
            scale = 1f,
            onDismiss = { closeClicks += 1 },
            onRestore = { restoreClicks += 1 },
        )
        try {
            pump(dismissedScene)
            val texts = textValues(dismissedScene)
            listOf("活动主题", "恢复活动主题", activity.announcement).forEach { expected ->
                assertTrue(expected in texts, "关闭主题后公告仍保留：$expected；实际：$texts")
            }
            assertTrue("关闭活动主题" !in texts)
            assertTrue("圣诞" !in texts, "关闭后不应继续显示活动主题胶囊：$texts")
            clickText(dismissedScene, "恢复活动主题")
            pump(dismissedScene, 2)
            assertEquals(1, closeClicks)
            assertEquals(1, restoreClicks)
            capture(dismissedScene, "card-dismissed-light.png")
        } finally {
            dismissedScene.close()
        }
    }

    @Test
    fun cardFitsNarrowAndLargeFontForBothThemesInLightAndDark() = SwingUtilities.invokeAndWait {
        for (theme in PublicDataActivityTheme.entries) for (dark in listOf(false, true)) for (scale in listOf(1f, 1.5f)) {
            val activity = debugPreviewPublicDataActivity(theme)
            val scene = cardScene(activity, true, theme, dark, scale, {}, {})
            try {
                pump(scene)
                val texts = textValues(scene)
                assertTrue(theme.label in texts, "缺少主题胶囊：$theme；$texts")
                assertTrue("关闭活动主题" in texts)
                assertTrue(activity.announcement in texts)
                textNodes(scene).forEach { node ->
                    val bounds = node.boundsInRoot
                    assertTrue(
                        bounds.left >= -0.5f && bounds.right <= 375f + 0.5f,
                        "$theme dark=$dark scale=$scale 横向溢出：${node.text()} ${node.boundsInRoot}",
                    )
                }
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun fourThemeScreenshotsShowDecoratedHomeActivityCard() = SwingUtilities.invokeAndWait {
        val schedule = HomeSchedulePresentation(
            courses = emptyList(),
            supplementalCourses = emptyList(),
            currentWeek = 14,
            today = LocalDate(2026, 12, 18),
        )
        for (theme in PublicDataActivityTheme.entries) for (dark in listOf(false, true)) {
            val activity = debugPreviewPublicDataActivity(theme)
            val scene = ImageComposeScene(
                width = 430,
                height = 900,
                density = Density(1f),
                coroutineContext = Dispatchers.Unconfined,
            ) {
                PlatformAppTheme(
                    useDarkTheme = dark,
                    dynamicColorEnabled = false,
                    paletteId = "bjtublue",
                    activityTheme = theme,
                ) {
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
                                currentWeek = 14,
                                now = LocalDateTime(2026, 12, 18, 10, 0),
                                timeZone = TimeZone.of("Asia/Shanghai"),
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
                                publicDataActivity = activity,
                                publicDataActivityThemeApplied = true,
                            )
                        }
                    }
                }
            }
            try {
                pump(scene, 20)
                val texts = textValues(scene)
                assertTrue(theme.label in texts, "首页应显示活动主题胶囊：$theme；实际：$texts")
                assertTrue(activity.announcement in texts, "首页应显示活动公告：$theme；实际：$texts")
                assertTrue("关闭活动主题" in texts)
                capture(scene, "home-activity-${theme.wireId}-${if (dark) "dark" else "light"}.png")
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun activityThemeStateSurvivesAnnouncementDisplayAndPayloadUpdates() {
        val json = """
            {
              "version": 1,
              "updatedAt": 1797580800000,
              "announcements": [{"id":"a1","title":"示例公告"}],
              "activities": [{
                "id":"christmas-1","announcement":"圣诞活动文案",
                "startsAt":"2026-12-18T00:00:00+08:00","endsAt":"2026-12-28T00:00:00+08:00",
                "priority":20,"themeId":"christmas","decorationId":"snowflake"
              }]
            }
        """.trimIndent()
        val payload = assertNotNull((parsePublicDataSourceJson(json) as? PublicDataParseResult.Valid)?.payload)
        val now = Instant.parse("2026-12-20T08:00:00+08:00")
        val view = publicDataActivityViewAt(PublicDataState(payload = payload), now)
        assertEquals(PublicDataActivityTheme.CHRISTMAS, view.theme)
        assertEquals("示例公告", payload.announcements.single().title)
    }

    private fun cardScene(
        activity: PublicDataActivity,
        themeApplied: Boolean,
        theme: PublicDataActivityTheme?,
        dark: Boolean,
        scale: Float,
        onDismiss: () -> Unit,
        onRestore: () -> Unit,
    ): ImageComposeScene {
        val height = if (scale > 1f) 1800 else 1200
        return ImageComposeScene(375, height, Density(1f, scale), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(dark, false, paletteId = null, activityTheme = if (themeApplied) theme else null) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                    Box(Modifier.width(375.dp).padding(16.dp)) {
                        PublicDataActivityCard(
                            activity = activity,
                            themeApplied = themeApplied,
                            onDismissTheme = onDismiss,
                            onRestoreTheme = onRestore,
                        )
                    }
                }
            }
        }
    }

    private fun capture(scene: ImageComposeScene, name: String) {
        val data = assertNotNull(scene.render(3_000_000_000L).use { it.encodeToData(EncodedImageFormat.PNG) })
        try {
            val file = File("build/reports/public-data-activity/$name")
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
