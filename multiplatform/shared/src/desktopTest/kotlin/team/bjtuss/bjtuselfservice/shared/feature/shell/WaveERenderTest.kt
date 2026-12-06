package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.Role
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
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.auth.StudentProfile
import team.bjtuss.bjtuselfservice.shared.calendar.UnavailableSystemCalendarGateway
import team.bjtuss.bjtuselfservice.shared.data.classroom.ClassroomFetchResult
import team.bjtuss.bjtuselfservice.shared.data.classroom.ClassroomRepository
import team.bjtuss.bjtuselfservice.shared.data.classroomoccupancy.ClassroomOccupancyRepository
import team.bjtuss.bjtuselfservice.shared.data.classroomoccupancy.ClassroomOccupancyResult
import team.bjtuss.bjtuselfservice.shared.data.classroomoccupancy.SemesterOptions
import team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleRepository
import team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleSnapshot
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRepository
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryLoan
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryLoanPage
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryRenewResult
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryRepository
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryUser
import team.bjtuss.bjtuselfservice.shared.data.mailbox.MailboxRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.domain.mailbox.MailAttachmentContent
import team.bjtuss.bjtuselfservice.shared.domain.mailbox.MailboxPage
import team.bjtuss.bjtuselfservice.shared.domain.classroom.ClassroomCapacity
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.ClassroomOccupancy
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.OCCUPANCY_BUILDINGS
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.OccupancyKind
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.OccupancyWeekDate
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeStatus
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework
import team.bjtuss.bjtuselfservice.shared.domain.mailbox.MailComposeDraft
import team.bjtuss.bjtuselfservice.shared.domain.mailbox.MailMessage
import team.bjtuss.bjtuselfservice.shared.domain.mailbox.MailSummary
import team.bjtuss.bjtuselfservice.shared.feature.classroom.ClassroomScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.classroom.ClassroomWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.classroomoccupancy.ClassroomOccupancyScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.classroomoccupancy.ClassroomOccupancyWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseScheduleScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseScheduleUiState
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseScheduleWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSchedulePresentation
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.home.LocalHomeSchedule
import team.bjtuss.bjtuselfservice.shared.feature.library.LibraryModel
import team.bjtuss.bjtuselfservice.shared.feature.library.LibraryWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.mailbox.MailboxScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.mailbox.MailboxWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.feature.theme.resetSemanticColorsCache
import team.bjtuss.bjtuselfservice.shared.feature.theme.semanticColorsSolveCount
import team.bjtuss.bjtuselfservice.shared.files.UnavailableFileGateway

/**
 * Wave E 的脱敏无窗口渲染与结构回归：全部使用离线样例，不触碰任何真实账号。
 *
 * 覆盖：390.dp 手机单排 7 天周历与卡片间距、侧栏展开/中间态/收起、壳层玻璃圆钮单层质感、
 * 2 / 5 入口液态玻璃比底栏（静止 + 拖拽抬起透镜）、教室占用与教室人数、邮箱列表 + 「写信」图标、
 * 宽屏课程表合并后的单条控制栏。产物写在 `.artifacts/wave-e/rendered/`。
 */
class WaveERenderTest {
    private data class Variant(val name: String, val dark: Boolean, val pureBlack: Boolean, val paletteId: String?)

    private val variants = listOf(
        Variant("sangiorgio", dark = false, pureBlack = false, paletteId = "sangiorgio"),
        Variant("oled", dark = true, pureBlack = true, paletteId = null),
    )
    private val outDir = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "AGENTS.md").isFile }
        .resolve(".artifacts/wave-e/rendered")
    private val zone = TimeZone.of("Asia/Shanghai")
    private val now = LocalDateTime(2026, 12, 3, 10, 0)

    // -------------------------------------------------------------- 1 · 首页
    @Test fun phoneHomeKeepsOneRowOfSevenDaysAndSeparatedCards() = SwingUtilities.invokeAndWait {
        for (variant in variants) {
            val homework = listOf(
                homework(1, "线性代数", "第 5 章 · 习题", "2026-12-04 23:59", submitted = false),
                homework(2, "数据结构", "第 7 章 · 实验报告", "2026-12-03 18:00", submitted = false),
                homework(3, "大学物理", "第 3 章 · 课后作业", "2026-12-03 12:00", submitted = true),
            )
            val model = HomeScreenModel(object : HomeStatusRepository {
                override fun load(): HomeStatus? = null
                override suspend fun refresh(): HomeStatusRefreshResult =
                    HomeStatusRefreshResult.Success(HomeStatus("0", "100", "100"))
            })
            runBlocking { model.refresh() }
            val scene = ImageComposeScene(390, 844, Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(variant.dark, false, variant.paletteId, pureBlack = variant.pureBlack) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                        HomeWorkspace(
                            model = model,
                            platform = team.bjtuss.bjtuselfservice.shared.PlatformInfo(
                                team.bjtuss.bjtuselfservice.shared.PlatformFamily.Android, "Android 16", isWindows = false,
                            ),
                            expanded = false,
                            homework = homework,
                            exams = emptyList(),
                            currentWeek = 14,
                            now = now,
                            timeZone = zone,
                            isAgendaLoading = false,
                            onOpenMailbox = {},
                            onOpenHomework = {},
                            onOpenExams = {},
                            changes = emptyList(),
                            onClearAllChanges = {},
                            onClearChangeDomain = {},
                            onOpenChangeDomain = {},
                            holdNetwork = true,
                        )
                    }
                }
            }
            try {
                var time = 1_000_000_000L
                repeat(12) {
                    scene.render(time).close()
                    time += 16_000_000L
                }
                val days = scene.nodes().filter { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription)
                        .orEmpty().any { it.contains("日星期") && it.contains("待完成") }
                }
                assertEquals(7, days.size, "一周七天都在周历卡里（${variant.name}）")
                val tops = days.map { it.boundsInRoot.top }.distinct()
                assertEquals(1, tops.size, "手机端必须单排 7 列，不能折成两排（${variant.name}：$tops）")
                val widths = days.map { it.boundsInRoot.width }
                assertTrue(widths.all { it >= 40f }, "单格仍要有 40.dp 以上可读可点宽度（${variant.name}：$widths）")
                // 「查看作业」锚点卡底边与周历卡顶边之间必须留出呼吸缝：0.dp 贴死是 gap() 延迟求值的 bug。
                val viewHomeworkBottom = scene.nodes()
                    .filter { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "查看作业" } }
                    .maxOfOrNull { it.boundsInRoot.bottom }
                val weekTitleTop = scene.nodes()
                    .filter { node ->
                        node.config.getOrNull(SemanticsProperties.Text).orEmpty()
                            .any { it.text.startsWith("第 ") && it.text.endsWith(" 教学周") }
                    }
                    .minOfOrNull { it.boundsInRoot.top }
                if (viewHomeworkBottom != null && weekTitleTop != null) {
                    assertTrue(
                        weekTitleTop - viewHomeworkBottom >= 12f,
                        "待完成卡与周历卡之间至少 12.dp（${variant.name}：${weekTitleTop - viewHomeworkBottom}）",
                    )
                }
                write(scene, "home-phone-7days-${variant.name}.png", scene.image(time))
            } finally {
                scene.close()
            }
            // 宽屏首页：同一份数据，验证两块大卡在宽窗口里同样分离、日期格仍是单排 7 列。
            val wide = ImageComposeScene(1280, 820, Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(variant.dark, false, variant.paletteId, pureBlack = variant.pureBlack) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                        HomeWorkspace(
                            model = model,
                            platform = team.bjtuss.bjtuselfservice.shared.PlatformInfo(
                                team.bjtuss.bjtuselfservice.shared.PlatformFamily.Android, "Android 16", isWindows = false,
                            ),
                            expanded = true,
                            homework = homework,
                            exams = emptyList(),
                            currentWeek = 14,
                            now = now,
                            timeZone = zone,
                            isAgendaLoading = false,
                            onOpenMailbox = {},
                            onOpenHomework = {},
                            onOpenExams = {},
                            changes = emptyList(),
                            onClearAllChanges = {},
                            onClearChangeDomain = {},
                            onOpenChangeDomain = {},
                            holdNetwork = true,
                        )
                    }
                }
            }
            try {
                var time = 1_000_000_000L
                repeat(12) {
                    wide.render(time).close()
                    time += 16_000_000L
                }
                val wideDays = wide.nodes().filter { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription)
                        .orEmpty().any { it.contains("日星期") && it.contains("待完成") }
                }
                assertEquals(7, wideDays.size)
                assertEquals(1, wideDays.map { it.boundsInRoot.top }.distinct().size, "宽屏也单排 7 列")
                write(wide, "home-wide-${variant.name}.png")
            } finally {
                wide.close()
            }
        }
    }

    private fun homework(id: Int, course: String, title: String, endTime: String, submitted: Boolean) = Homework(
        id = id, upId = id, idSnId = null, score = "", userId = 0, courseId = id, courseName = course,
        title = title, content = "", createDate = "", endTime = endTime, openDate = "", status = 0,
        submitCount = if (submitted) 1 else 0, allCount = 1,
        subStatus = if (submitted) "已提交" else "未提交", scoreId = 0, homeworkType = 2,
    )

    // ------------------------------------------------------- 2 · 侧栏三态
    @Test fun sidebarStretchesContinuouslyWithoutOverflow() = SwingUtilities.invokeAndWait {
        val profile = StudentProfile("示例用户", "student", "本科生", "示例学院")
        val tabs = listOf(AppSection.HOME, AppSection.SCHEDULE, AppSection.HOMEWORK, AppSection.MORE)
        for (variant in variants) {
            for ((name, progress) in listOf("expanded" to 1f, "mid" to 0.5f, "collapsed" to 0f)) {
                var sidebarRight = 0f
                var contentLeft = 0f
                var contentTop = 0f
                var pageArgb = 0
                val scene = ImageComposeScene(1280, 820, Density(1f), coroutineContext = Dispatchers.Unconfined) {
                    PlatformAppTheme(variant.dark, false, variant.paletteId, pureBlack = variant.pureBlack) {
                        pageArgb = MaterialTheme.colorScheme.pageCanvas.toArgb()
                        // 贴边铺满：整窗 Row 四边贴齐，没有 18.dp 外框，也没有大圆角浮空侧栏卡片。
                        Row(Modifier.fillMaxSize()) {
                            AppSidebar(
                                profile = profile,
                                section = AppSection.HOME,
                                showPhyVlab = false,
                                sections = tabs,
                                onSectionSelected = {},
                                modifier = Modifier.fillMaxHeight()
                                    .onGloballyPositioned { sidebarRight = it.boundsInRoot().right },
                                expanded = progress > 0.5f,
                                resizeProgress = progress,
                            )
                            Box(
                                Modifier.weight(1f).fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.pageCanvas)
                                    .onGloballyPositioned {
                                        contentLeft = it.boundsInRoot().left
                                        contentTop = it.boundsInRoot().top
                                    },
                            )
                        }
                    }
                }
                try {
                    var time = 1_000_000_000L
                    repeat(6) {
                        scene.render(time).close()
                        time += 16_000_000L
                    }
                    val expected = sidebarWidthAtProgress(progress).value
                    assertEquals(expected, sidebarRight, 0.6f, "$name 侧栏宽度（${variant.name}）")
                    assertEquals(sidebarRight, contentLeft, 0.6f, "$name 主内容区必须紧贴侧栏边线，没有外框留白（${variant.name}）")
                    assertEquals(0f, contentTop, 0.6f, "宽屏没有额外上边距（${variant.name}）")
                    // 侧栏里的条目不允许把文字画到主内容上：语义边界会被 graphicsLayer 裁切前的
                    // 布局尺寸骗过，所以直接看侧栏右侧那条主内容带是否干净。
                    val image = scene.image(time)
                    val pageR = (pageArgb shr 16) and 0xFF
                    val pageG = (pageArgb shr 8) and 0xFF
                    val pageB = pageArgb and 0xFF
                    var stray = 0
                    for (y in 0 until image.height step 3) {
                        for (x in (sidebarRight.toInt() + 2) until (sidebarRight.toInt() + 24) step 2) {
                            val px = image.getRGB(x, y)
                            val r = (px shr 16) and 0xFF
                            val g = (px shr 8) and 0xFF
                            val b = px and 0xFF
                            if (kotlin.math.abs(r - pageR) > 26 || kotlin.math.abs(g - pageG) > 26 ||
                                kotlin.math.abs(b - pageB) > 26
                            ) {
                                stray += 1
                            }
                        }
                    }
                    assertTrue(stray == 0, "$name 侧栏右侧不该出现溢出内容（${variant.name}：$stray 个杂点）")
                    write(scene, "sidebar-$name-${variant.name}.png", image)
                } finally {
                    scene.close()
                }
            }
        }
    }

    @Test fun sidebarMatchesDpAtHighDensityWithoutOverlappingMainContent() = SwingUtilities.invokeAndWait {
        val profile = StudentProfile("示例用户", "student", "本科生", "示例学院")
        val tabs = listOf(AppSection.HOME, AppSection.GRADES, AppSection.MORE)
        val scale = 2.5f
        for ((name, progress) in listOf("expanded" to 1f, "collapsed" to 0f)) {
            var sidebarRight = 0f
            var contentLeft = 0f
            val scene = ImageComposeScene(2000, 1200, Density(scale), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(false, false, "sangiorgio") {
                    Row(Modifier.fillMaxSize()) {
                        AppSidebar(
                            profile = profile,
                            section = AppSection.HOME,
                            showPhyVlab = false,
                            sections = tabs,
                            onSectionSelected = {},
                            modifier = Modifier.fillMaxHeight()
                                .onGloballyPositioned { sidebarRight = it.boundsInRoot().right },
                            expanded = progress > 0.5f,
                            resizeProgress = progress,
                        )
                        Box(
                            Modifier.weight(1f).fillMaxHeight()
                                .background(MaterialTheme.colorScheme.pageCanvas)
                                .onGloballyPositioned { contentLeft = it.boundsInRoot().left },
                        )
                    }
                }
            }
            try {
                repeat(4) { scene.render(1_000_000_000L + it * 16_000_000L).close() }
                val expectedPx = sidebarWidthAtProgress(progress).value * scale
                assertEquals(expectedPx, sidebarRight, 2f, "高分屏（2.5x）$name 侧栏必须按像素占位")
                assertEquals(sidebarRight, contentLeft, 1f, "高分屏（2.5x）$name 主内容区必须从侧栏右缘开始，绝不重叠")
            } finally {
                scene.close()
            }
        }
    }

    // -------------------------------------------------- 3 · 壳层玻璃圆钮
    @Test fun chromeCircleIsSingleLayerGlassWithoutInnerShadowRing() = SwingUtilities.invokeAndWait {
        for (variant in variants) {
            val scene = ImageComposeScene(260, 260, Density(6f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(variant.dark, false, variant.paletteId, pureBlack = variant.pureBlack) {
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas),
                        contentAlignment = Alignment.Center,
                    ) {
                        ChromeCircleButton(onClick = {}, contentDescription = "返回") {
                            Box(Modifier.size(14.dp))
                        }
                    }
                }
            }
            try {
                var time = 1_000_000_000L
                repeat(8) {
                    scene.render(time).close()
                    time += 16_000_000L
                }
                val labels = scene.nodes().flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
                assertTrue("返回" in labels, "圆钮必须保留无障碍标签（${variant.name}）")
                val image = scene.image(time)
                // 40.dp 视觉圆钮，6x 密度 → 直径 240px、半径 120px，居中 (130,130)。
                val center = 130
                val radius = 120
                val samples = mutableListOf<Int>()
                for (dx in -radius..radius) {
                    for (dy in -radius..radius) {
                        val distance = kotlin.math.sqrt((dx * dx + dy * dy).toDouble())
                        // 只取外圈 55%–88%：避开中心图标，正好是上一版「白圆环套灰内圈」出现的位置。
                        if (distance < radius * 0.55 || distance > radius * 0.88) continue
                        samples += image.getRGB(center + dx, center + dy) and 0xFF
                    }
                }
                assertTrue(samples.isNotEmpty())
                val darkest = samples.min()
                val lightest = samples.max()
                // 半透明玻璃内部不该出现深灰内圈：上一版阴影透过内部时这里会掉到 100 以下。
                assertTrue(
                    darkest >= if (variant.pureBlack) 20 else 150,
                    "玻璃内部不能有阴影穿透形成的灰圈（${variant.name}：最暗 $darkest，最亮 $lightest）",
                )
                write(scene, "chrome-circle-${variant.name}.png", image)
            } finally {
                scene.close()
            }
        }
    }

    // ------------------------------------------------- 4 · 2 / 5 入口底栏
    @Test fun bottomBarNarrowsForTwoEntriesAndSlidesOnDrag() = SwingUtilities.invokeAndWait {
        val five = listOf(AppSection.HOME, AppSection.SCHEDULE, AppSection.ASSIGNMENTS, AppSection.GRADES, AppSection.MORE)
        val two = listOf(AppSection.HOME, AppSection.MORE)

        // ---- 5 入口：铺满可用宽度（390 - 2*12），拖拽换 tab。
        var selected by mutableStateOf(AppSection.HOME)
        val fiveScene = ImageComposeScene(390, 260, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false, "sangiorgio") {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        CompactBottomNavigation(
                            section = selected,
                            sections = five,
                            onSectionSelected = { selected = it },
                        )
                    }
                }
            }
        }
        try {
            var time = 1_000_000_000L
            repeat(10) {
                fiveScene.render(time).close()
                time += 16_000_000L
            }
            val fiveTabs = fiveScene.nodes().filter { node ->
                node.config.getOrNull(SemanticsProperties.Role) == Role.Tab
            }.map { it.boundsInRoot }.sortedBy { it.left }
            assertEquals(5, fiveTabs.size, "5 个入口都在")
            assertEquals(390f, fiveTabs.first().left + fiveTabs.last().right, 1.0f, "5 入口胶囊保持水平对称")
            assertTrue(
                fiveTabs.first().left in (CompactBottomBarHorizontalMargin.value + CompactBottomBarInnerPadding.value)..
                    (CompactBottomBarHorizontalMargin.value + CompactBottomBarInnerPadding.value + 12f),
                "5 入口左侧遵循 21.dp 外边距与 4.dp 内边距：${fiveTabs.first().left}",
            )
            // 胶拖：从第 1 格中心按住，缓慢滑到第 2 格中心并停稳松手，切到第 2 个 Tab（避免瞬时脉冲误触发 100ms 惯性前冲）。
            val barCenterY = 260f - CompactBottomBarBottomGap.value - CompactBottomBarContentHeight.value / 2f
            fiveScene.sendPointerEvent(PointerEventType.Press, Offset(40f, barCenterY), timeMillis = time / 1_000_000L)
            repeat(3) { step ->
                time += 48_000_000L
                fiveScene.sendPointerEvent(
                    PointerEventType.Move,
                    Offset(40f + 25f * (step + 1), barCenterY),
                    timeMillis = time / 1_000_000L,
                )
                fiveScene.render(time).close()
            }
            write(fiveScene, "bottom-bar-5-dragged.png")
            // 在终点停顿 96ms 让 VelocityTracker 速度归零，模拟常规缓慢拖放而非甩动手势。
            time += 96_000_000L
            fiveScene.sendPointerEvent(PointerEventType.Move, Offset(115f, barCenterY), timeMillis = time / 1_000_000L)
            fiveScene.render(time).close()
            time += 16_000_000L
            fiveScene.sendPointerEvent(PointerEventType.Release, Offset(115f, barCenterY), timeMillis = time / 1_000_000L)
            repeat(8) {
                fiveScene.render(time).close()
                time += 16_000_000L
            }
            assertEquals(AppSection.SCHEDULE, selected, "拖动越过一个入口后松手必须切换 tab")
            write(fiveScene, "bottom-bar-5-rest.png")
            // 加了 Initial 通道的拖拽监听后，普通点击仍必须落到各自的 selectable 上（末项可点）。
            fiveScene.sendPointerEvent(PointerEventType.Press, Offset(350f, barCenterY), timeMillis = time / 1_000_000L)
            time += 16_000_000L
            fiveScene.sendPointerEvent(PointerEventType.Release, Offset(350f, barCenterY), timeMillis = time / 1_000_000L)
            repeat(8) {
                fiveScene.render(time).close()
                time += 16_000_000L
            }
            assertEquals(AppSection.MORE, selected, "末项仍可点击（未被拖拽监听吞掉）")
            // 回归：连续拖拽到最左再拖回最右。
            fiveScene.sendPointerEvent(PointerEventType.Press, Offset(340f, barCenterY), timeMillis = time / 1_000_000L)
            for (x in listOf(280f, 200f, 120f, 45f)) {
                time += 32_000_000L
                fiveScene.sendPointerEvent(PointerEventType.Move, Offset(x, barCenterY), timeMillis = time / 1_000_000L)
                fiveScene.render(time).close()
            }
            time += 16_000_000L
            fiveScene.sendPointerEvent(PointerEventType.Release, Offset(45f, barCenterY), timeMillis = time / 1_000_000L)
            repeat(8) {
                fiveScene.render(time).close()
                time += 16_000_000L
            }
            assertEquals(AppSection.HOME, selected, "从最右拖回最左必须切回首页")
            fiveScene.sendPointerEvent(PointerEventType.Press, Offset(45f, barCenterY), timeMillis = time / 1_000_000L)
            for (x in listOf(120f, 200f, 280f, 345f)) {
                time += 32_000_000L
                fiveScene.sendPointerEvent(PointerEventType.Move, Offset(x, barCenterY), timeMillis = time / 1_000_000L)
                fiveScene.render(time).close()
            }
            time += 16_000_000L
            fiveScene.sendPointerEvent(PointerEventType.Release, Offset(345f, barCenterY), timeMillis = time / 1_000_000L)
            repeat(8) {
                fiveScene.render(time).close()
                time += 16_000_000L
            }
            assertEquals(AppSection.MORE, selected, "从最左一路拖到最右必须切到最后一项")
            // 再连续点击中间项，确保没有任何一次失灵。
            fiveScene.sendPointerEvent(PointerEventType.Press, Offset(195f, barCenterY), timeMillis = time / 1_000_000L)
            time += 16_000_000L
            fiveScene.sendPointerEvent(PointerEventType.Release, Offset(195f, barCenterY), timeMillis = time / 1_000_000L)
            repeat(8) {
                fiveScene.render(time).close()
                time += 16_000_000L
            }
            assertEquals(AppSection.ASSIGNMENTS, selected, "拖拽后直接点中间项必须立刻生效")
        } finally {
            fiveScene.close()
        }

        // ---- 2 入口：胶囊收束到 2 × 86.dp + 8.dp 并居中，不再是一条巨长香肠。
        val twoScene = ImageComposeScene(390, 260, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false, "sangiorgio") {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        CompactBottomNavigation(
                            section = AppSection.HOME,
                            sections = two,
                            onSectionSelected = {},
                        )
                    }
                }
            }
        }
        try {
            var time = 1_000_000_000L
            repeat(10) {
                twoScene.render(time).close()
                time += 16_000_000L
            }
            write(twoScene, "bottom-bar-2-rest.png")
            val tabs = twoScene.nodes().filter { node ->
                node.config.getOrNull(SemanticsProperties.Role) == Role.Tab
            }.map { it.boundsInRoot }.sortedBy { it.left }
            assertEquals(2, tabs.size, "两个入口都在")
            val twoTrackWidth = tabs.last().right - tabs.first().left
            assertTrue(twoTrackWidth < 200f, "2 入口胶囊收束而不是拉成全宽长条（$twoTrackWidth）")
            assertEquals(195f, (tabs.first().left + tabs.last().right) / 2f, 1.0f, "2 入口胶囊居中悬浮")
            assertTrue(tabs.all { it.width >= 48f && it.height >= 48f }, "入口触区 ≥ 48.dp")
        } finally {
            twoScene.close()
        }
    }

    // ----------------------------------------- 5 · 教室占用 / 教室人数
    @Test fun liftedBottomLensMovesLivePagePixelsAndExtendsAboveTheDock() = SwingUtilities.invokeAndWait {
        val tabs = listOf(AppSection.HOME, AppSection.GRADES, AppSection.MORE)
        for (variant in variants) {
            val scene = ImageComposeScene(390, 260, Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(variant.dark, false, variant.paletteId, pureBlack = variant.pureBlack) {
                    val backdrop = rememberCompactDockBackdrop()
                    Box(Modifier.fillMaxSize()) {
                        Canvas(Modifier.fillMaxSize().captureCompactDockBackdrop(backdrop)) {
                            drawRect(Color(0xFFA75940))
                            drawRect(Color(0xFF145ACC), Offset(185f, 175f), Size(20f, 85f))
                        }
                        CompactBottomNavigation(
                            section = AppSection.GRADES,
                            sections = tabs,
                            onSectionSelected = {},
                            modifier = Modifier.align(Alignment.BottomCenter),
                            backdrop = backdrop,
                        )
                    }
                }
            }
            try {
                var time = 1_000_000_000L
                fun renderFrame(): BufferedImage {
                    val frame = scene.render(time).use { it.encodeToData(EncodedImageFormat.PNG)!!.bytes }
                    time += 16_000_000L
                    return ImageIO.read(frame.inputStream())
                }
                val rest = renderFrame()
                scene.sendPointerEvent(PointerEventType.Press, Offset(195f, 223f))
                repeat(20) { scene.render(time).close(); time += 16_000_000L }
                val lifted = renderFrame()
                // Lifted droplet grows upward above the dock top edge (~y=190) and refracts/highlights pixels there.
                var overhangDiffs = 0
                for (y in 182..192) {
                    for (x in 155..235) {
                        val a = rest.getRGB(x, y)
                        val b = lifted.getRGB(x, y)
                        if (kotlin.math.abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)) > 4 ||
                            kotlin.math.abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)) > 4 ||
                            kotlin.math.abs((a and 0xFF) - (b and 0xFF)) > 4
                        ) {
                            overhangDiffs++
                        }
                    }
                }
                assertTrue(
                    overhangDiffs > 30,
                    "The lifted lens must extend above the dock and refract live backdrop (${variant.name}: $overhangDiffs)",
                )
                write(scene, "bottom-lens-raised-${variant.name}.png", lifted)
                scene.sendPointerEvent(PointerEventType.Release, Offset(195f, 223f))
                repeat(55) { scene.render(time).close(); time += 16_000_000L }
                val settled = renderFrame()
                assertEquals(rest.getRGB(195, 185), settled.getRGB(195, 185))
            } finally {
                scene.close()
            }
        }
    }

    @Test fun classroomPagesStayCheapAndClearOnScroll() = SwingUtilities.invokeAndWait {
        val building = OCCUPANCY_BUILDINGS.first()
        val rooms = (1..80).map { index ->
            ClassroomOccupancy(
                room = "SY${100 + index}",
                capacity = 60 + index,
                cells = (1..7).associate { period ->
                    ((index % 7) + 1 to period) to OccupancyKind.entries[(index + period) % OccupancyKind.entries.size]
                },
            )
        }
        val people = rooms.map { room ->
            ClassroomCapacity(name = room.room, usagePercent = 40.0, used = 30, capacity = room.capacity)
        }
        val occupancy = ClassroomOccupancyScreenModel(
            repository = object : ClassroomOccupancyRepository {
                override suspend fun fetchOccupancy(week: Int, buildingId: String, semesterId: String?): ClassroomOccupancyResult =
                    ClassroomOccupancyResult.Success(rooms)
                override suspend fun fetchSemesters() = SemesterOptions(null, emptyList())
                override suspend fun fetchWeekDates(): Map<String, List<OccupancyWeekDate>> = emptyMap()
            },
            peopleRepository = object : ClassroomRepository {
                override suspend fun fetchBuildingInfo(buildingName: String) = ClassroomFetchResult.Success(
                    team.bjtuss.bjtuselfservice.shared.domain.classroom.ClassroomBuildingInfo(
                        buildingName = buildingName,
                        effectiveStart = "2026-11-30",
                        effectiveEnd = "2026-12-06",
                        classrooms = people,
                    ),
                )
            },
            currentWeekProvider = { 14 },
            todayWeekdayProvider = { 3 },
        )
        occupancy.initialize()
        occupancy.selectBuilding(building)
        runBlocking { occupancy.refresh() }
        resetSemanticColorsCache()
        for (variant in variants) {
            val scene = ImageComposeScene(1180, 820, Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(variant.dark, false, variant.paletteId, pureBlack = variant.pureBlack) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                        ClassroomOccupancyWorkspace(
                            occupancy,
                            expanded = true,
                            modifier = Modifier.fillMaxSize(),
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
                write(scene, "classroom-occupancy-${variant.name}.png")
            } finally {
                scene.close()
            }
            // 教室人数页（纯展示分组卡快路径）同样要在浅色 / 纯黑下清晰可读。
            val peopleModel = ClassroomScreenModel(object : ClassroomRepository {
                override suspend fun fetchBuildingInfo(buildingName: String) = ClassroomFetchResult.Success(
                    team.bjtuss.bjtuselfservice.shared.domain.classroom.ClassroomBuildingInfo(
                        buildingName = buildingName,
                        effectiveStart = "2026-11-30",
                        effectiveEnd = "2026-12-06",
                        classrooms = people,
                    ),
                )
            })
            runBlocking { peopleModel.selectBuilding(peopleModel.state.value.buildings.first()) }
            val peopleScene = ImageComposeScene(1180, 820, Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(variant.dark, false, variant.paletteId, pureBlack = variant.pureBlack) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                        ClassroomWorkspace(peopleModel, expanded = true, modifier = Modifier.fillMaxSize())
                    }
                }
            }
            try {
                var time = 1_000_000_000L
                repeat(8) {
                    peopleScene.render(time).close()
                    time += 16_000_000L
                }
                write(peopleScene, "classroom-people-${variant.name}.png")
            } finally {
                peopleScene.close()
            }
        }
        // 80 间教室 × 7 格：语义色只允许按「实际用到的表面」解几次，绝不能再逐格求解。
        assertTrue(
            semanticColorsSolveCount() <= 6,
            "教室占用页整页只应有极少次 HCT 求解，实际 ${semanticColorsSolveCount()}",
        )
    }

    // ------------------------------------------- 6 · 邮箱顶栏与分组卡
    @Test fun mailboxUsesWriteIconAndConnectedRows() = SwingUtilities.invokeAndWait {
        val mailbox = MailboxScreenModel(object : team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport {
            override suspend fun execute(request: team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest) =
                error("No network in preview")
            override suspend fun sessionCookiesFor(url: String) =
                listOf(team.bjtuss.bjtuselfservice.shared.network.SchoolSessionCookie("preview", "synthetic"))
            override fun clearSession() = Unit
        }, object : MailboxRemoteDataSource {
            override suspend fun listMessages(folderId: Int, start: Int, limit: Int, descending: Boolean) =
                MailboxPage(8, List(8) { index ->
                    MailSummary(
                        id = "$index", folderId = 1, sender = "课程通知 <teacher@example.test>",
                        subject = "课程安排 ${index + 1}", preview = "请查阅本周的安排与附件。",
                        receivedAt = "2026-12-0${index + 1} 13:00", sentAt = "2026-12-0${index + 1} 13:00",
                        sizeBytes = 128, hasAttachments = false, isRead = index % 2 == 0,
                    )
                })

            override suspend fun readMessage(messageId: String): MailMessage = error("Unused")
            override suspend fun beginCompose(replyToMessageId: String?): MailComposeDraft = error("Unused")
            override suspend fun sendMessage(draft: MailComposeDraft) = error("Unused")
            override suspend fun cancelCompose(composeId: String) = Unit
            override suspend fun downloadAttachment(messageId: String, attachmentId: String): MailAttachmentContent =
                error("Unused")
        })
        runBlocking { mailbox.initialize() }
        for (variant in variants) {
            val scene = ImageComposeScene(390, 844, Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(variant.dark, false, variant.paletteId, pureBlack = variant.pureBlack) {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                        CompactAppTopBar(
                            title = "邮箱",
                            isRefreshing = false,
                            onRefresh = {},
                            action = { TopBarCalendarAction("写信", {}) },
                        )
                        MailboxWorkspace(mailbox, expanded = false, modifier = Modifier.weight(1f))
                    }
                }
            }
            try {
                var time = 1_000_000_000L
                repeat(10) {
                    scene.render(time).close()
                    time += 16_000_000L
                }
                val descriptions = scene.nodes().flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
                assertTrue("写信" in descriptions, "顶栏动作是无障碍标签为「写信」的圆钮（${variant.name}）")
                val texts = scene.nodes().flatMap { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }
                assertTrue(
                    "写信" !in texts,
                    "「写信」已改成图标按钮，不能再把文字顶在圆钮上沿（${variant.name}）",
                )
                // 连通分组卡：相邻邮件之间只留 2.dp 干净缝隙，且不再有超界分隔线。
                fun subtreeTexts(node: SemanticsNode): List<String> =
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                        node.children.flatMap(::subtreeTexts)
                val rows = scene.nodes()
                    .filter { node ->
                        node.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick) &&
                            subtreeTexts(node).any { it.startsWith("课程安排 ") }
                    }
                    .map { it.boundsInRoot }
                    .sortedBy { it.top }
                assertTrue(rows.size >= 3, "至少三封邮件在视口内（${variant.name}：${rows.size}）")
                val gaps = rows.zipWithNext { first, second -> second.top - first.bottom }
                assertTrue(
                    gaps.all { it in 1.5f..2.5f },
                    "邮件行之间必须是 2.dp 连接缝隙（${variant.name}：$gaps / ${rows.map { "${it.top}-${it.bottom}" }}）",
                )
                write(scene, "mailbox-${variant.name}.png")
            } finally {
                scene.close()
            }
        }
    }

    // --------------------------------- 7 · 宽屏课程表单条控制栏
    @Test fun wideCourseScheduleUsesASingleCompactControlBar() = SwingUtilities.invokeAndWait {
        val courses = listOf(course(1, "高等数学", 1, "海淀主校区,思源楼,SY101"), course(2, "数据结构", 9, "海淀主校区,思源楼,SY203"))
        val weekStart = LocalDate(2026, 11, 30)
        val model = CourseScheduleScreenModel(object : CourseScheduleRepository {
            override fun load() = CourseScheduleSnapshot(courses, 14)
            override suspend fun refresh() = CourseScheduleRefreshResult.Success(load())
        })
        val scene = ImageComposeScene(1280, 820, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false, "sangiorgio") {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                    CompactAppTopBar(
                        title = "课程表",
                        isRefreshing = false,
                        onRefresh = {},
                        action = { TopBarCalendarAction("添加到日历", {}) },
                    )
                    CourseScheduleWorkspace(
                        CourseScheduleUiState(
                            courses = courses,
                            academicWeeks = listOf(OccupancyWeekDate(14, "", "", weekStart)),
                            selectedWeek = 12,
                            currentWeek = 14,
                            isLoading = false,
                            weekResolved = true,
                        ),
                        emptyMap(),
                        true,
                        model,
                        UnavailableFileGateway,
                        UnavailableSystemCalendarGateway,
                        showCalendarExportSheet = false,
                        onDismissCalendarExport = {},
                        onRefresh = {},
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        try {
            var time = 1_000_000_000L
            repeat(10) {
                scene.render(time).close()
                time += 16_000_000L
            }
            val texts = scene.nodes().flatMap { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }
            assertEquals(
                1,
                texts.count { it == "第 12 周" },
                "顶部只能有一个「第 12 周」（真机上曾叠了横幅 + 周次条两个）：$texts",
            )
            // 「添加到日历」已图标化并保持垂直居中与完整无障碍标签。
            assertTrue("添加到日历" !in texts, "「添加到日历」改为图标按钮后不应占文字宽度")
            val bar = scene.nodes().first { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == "添加到日历" }
            }.boundsInRoot
            assertTrue(bar.width in 38f..48f && bar.height >= 48f, "图标按钮保持 40x48 触区：${bar.width}x${bar.height}")
            assertEquals(26f, bar.center.y, 1.5f, "图标按钮在 52.dp 顶栏垂直居中：${bar.center.y}")
            write(scene, "course-wide-control-bar.png")
        } finally {
            scene.close()
        }
    }

    // ----------------------------------------- 8 · 非 iOS 顶栏渐隐（FlClash FloatingHeader）
    @Test fun floatingTopBarFadesScrolledContentUnderneath() = SwingUtilities.invokeAndWait {
        val scene = ImageComposeScene(390, 260, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false, "sangiorgio") {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                    // 模拟已经滚动到顶栏后方的内容色块，验证顶栏渐隐使顶部接近底色、下方完整透出。
                    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                        repeat(4) { idx ->
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth().height(52.dp).padding(vertical = 4.dp),
                            ) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text("滚动卡片 ${idx + 1}", color = MaterialTheme.colorScheme.onPrimary)
                                }
                            }
                        }
                    }
                    FloatingTopBarHeader(
                        backgroundColor = MaterialTheme.colorScheme.pageCanvas,
                        fadeStart = floatingHeaderFadeStart(0.dp, 52.dp),
                        modifier = Modifier.align(Alignment.TopStart),
                    ) {
                        CompactAppTopBar(
                            title = "首页",
                            isRefreshing = false,
                            onRefresh = {},
                            floatingFade = true,
                        )
                    }
                }
            }
        }
        try {
            var time = 1_000_000_000L
            repeat(6) {
                scene.render(time).close()
                time += 16_000_000L
            }
            val image = scene.image(time)
            // 卡片主体中心（y=120）未被渐隐遮盖，顶栏上方（y=6）被 0.9 背景色大幅柔化，
            // 过渡带中段（y=48）应介于二者之间。
            fun luma(y: Int): Double {
                val px = image.getRGB(195, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                return 0.299 * r + 0.587 * g + 0.114 * b
            }
            val topLuma = luma(6)
            val midLuma = luma(46)
            val cardLuma = luma(120)
            assertTrue(
                topLuma > midLuma && midLuma > cardLuma,
                "顶栏渐隐应从顶部平滑过渡到内容区（top=$topLuma, mid=$midLuma, card=$cardLuma）",
            )
            write(scene, "top-bar-floating-fade-scrolled.png", image)
        } finally {
            scene.close()
        }
    }

    private fun course(id: Int, name: String, index: Int, place: String) = Course(
        id = id, courseId = "C$id", courseName = name, courseTeacher = "示例教师", courseLocationIndex = index,
        courseTime = "第1-16周", coursePlace = place, isCurrentSemester = false,
    )

    // ------------------------------------------------------------- 工具
    private fun write(scene: ImageComposeScene, name: String, image: BufferedImage? = null) {
        val rendered = image ?: scene.image(2_000_000_000L)
        outDir.mkdirs()
        val file = outDir.resolve(name)
        ImageIO.write(rendered, "png", file)
        assertTrue(file.length() > 1000L, "$name 写盘成功")
    }

    private fun ImageComposeScene.image(time: Long): BufferedImage = render(time).use { image ->
        checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { ImageIO.read(it.bytes.inputStream()) }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}
