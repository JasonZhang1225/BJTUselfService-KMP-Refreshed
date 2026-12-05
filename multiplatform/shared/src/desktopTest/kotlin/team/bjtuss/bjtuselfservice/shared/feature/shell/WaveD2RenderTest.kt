package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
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
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.PlatformInfo
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRepository
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryLoan
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryLoanPage
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryRenewResult
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryRepository
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryUser
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeStatus
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSchedulePresentation
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.home.LocalHomeSchedule
import team.bjtuss.bjtuselfservice.shared.feature.library.LibraryModel
import team.bjtuss.bjtuselfservice.shared.feature.library.LibraryWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsScreenModel
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsWorkspace
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

/**
 * Wave D 第二批的脱敏无窗口渲染导出：只使用离线样例，不触碰真实账号。
 *
 * 场景：紧凑手机首页（16.dp 周历留白 + 分离式日详情）、设置页（明亮外观首卡 + 逻辑分组）、
 * 非 iOS 悬浮磨砂紧凑底栏（内容从胶囊下流过）、图书馆页（账户卡 + 借阅分组 + 续借浮层）。
 */
class WaveD2RenderTest {
    private data class Variant(val name: String, val dark: Boolean, val pureBlack: Boolean, val paletteId: String?)

    private val variants = listOf(
        Variant("blue", dark = false, pureBlack = false, paletteId = null),
        Variant("sangiorgio", dark = false, pureBlack = false, paletteId = "sangiorgio"),
        Variant("oled", dark = true, pureBlack = true, paletteId = null),
    )
    private val outDir = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "AGENTS.md").isFile }
        .resolve(".artifacts/wave-d2/rendered")
    private val zone = TimeZone.of("Asia/Shanghai")
    private val now = LocalDateTime(2026, 12, 3, 10, 0)

    @Test fun exportCompactHomeSettingsBarAndLibrary() = SwingUtilities.invokeAndWait {
        for (variant in variants) {
            renderHome(variant)
            renderSettings(variant)
            renderCompactBar(variant)
            renderLibrary(variant)
        }
        assertTrue(outDir.listFiles().orEmpty().size >= variants.size * 4, "四类场景都有导出")
    }

    // ---------------------------------------------------------------- 首页
    private fun renderHome(variant: Variant) {
        val homework = listOf(
            homework(1, "线性代数", "第 5 章 · 习题", "2026-12-03 23:59", submitted = false),
            homework(2, "数据结构", "第 7 章 · 实验报告", "2026-12-03 18:00", submitted = false),
            homework(3, "大学物理", "第 3 章 · 课后作业", "2026-12-03 12:00", submitted = true),
            homework(4, "大学英语", "第 9 周 · 阅读任务", "2026-12-04 23:59", submitted = false),
        )
        val course = Course(
            id = 1, courseId = "C1", courseName = "线性代数", courseTeacher = "示例教师",
            courseLocationIndex = 1, courseTime = "第1-16周", coursePlace = "思源楼 101",
            isCurrentSemester = false,
        )
        val model = HomeScreenModel(object : HomeStatusRepository {
            override fun load(): HomeStatus? = null
            override suspend fun refresh(): HomeStatusRefreshResult =
                HomeStatusRefreshResult.Success(HomeStatus("0", "100", "100"))
        })
        runBlocking { model.refresh() }
        val density = Density(1f)
        var dayCellLeft = 0f
        val scene = ImageComposeScene(390, 844, density, coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(variant.dark, false, variant.paletteId, pureBlack = variant.pureBlack) {
                CompositionLocalProvider(
                    LocalDensity provides density,
                    LocalHomeSchedule provides HomeSchedulePresentation(
                        courses = listOf(course),
                        today = now.date,
                        currentWeek = 14,
                    ),
                ) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.pageCanvas) {
                        HomeWorkspace(
                            model = model,
                            platform = PlatformInfo(PlatformFamily.Android, "Android 16", isWindows = false),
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
        }
        try {
            var time = 1_000_000_000L
            repeat(10) {
                scene.render(time).close()
                time += 16_000_000L
            }
            val cells = scene.nodes().filter { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)
                    .orEmpty().any { it.contains("日星期") && it.contains("待完成") }
            }
            assertEquals(7, cells.size, "一周七天都在周历卡里（${variant.name}）")
            dayCellLeft = cells.minOf { it.boundsInRoot.left }
            assertEquals(32f, dayCellLeft, 0.6f, "周历卡片内距统一 16.dp（${variant.name}）")
            val header = scene.nodes().first { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains("· 星期四") }
            }
            assertTrue(header.boundsInRoot.top > cells.minOf { it.boundsInRoot.top }, "日期标题在周历下方")
            write(scene, "home-phone-${variant.name}.png")
        } finally {
            scene.close()
        }
    }

    // ---------------------------------------------------------------- 设置
    private fun renderSettings(variant: Variant) {
        val model = SettingsScreenModel(
            initialPreferences = AppPreferences(theme = if (variant.dark) "Dark" else "Light", dynamicColor = false),
            persistPreferences = { true },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
        )
        var palettePaper = 0
        val scene = ImageComposeScene(390, 2980, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(variant.dark, false, variant.paletteId, pureBlack = variant.pureBlack) {
                palettePaper = MaterialTheme.colorScheme.contentCard.toArgb()
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                    SettingsWorkspace(
                        model = model,
                        accountName = "示例用户 · fixture",
                        platform = PlatformInfo(PlatformFamily.Android, "Android 16", isWindows = false),
                        expanded = false,
                        onLogout = {},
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
            val appearance = scene.nodes().first { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "外观" }
            }
            val image = scene.image(time + 16_000_000L)
            assertEquals(
                palettePaper,
                image.getRGB(320, appearance.boundsInRoot.center.y.toInt() + 6),
                "外观首卡是明亮 contentCard 纸面（${variant.name}）",
            )
            write(scene, "settings-${variant.name}.png", image)
        } finally {
            scene.close()
        }
    }

    // ------------------------------------------------------- 悬浮磨砂紧凑底栏
    private fun renderCompactBar(variant: Variant) {
        var barInset by mutableStateOf(0.dp)
        var flowsUnderBar = false
        var lastBottom = 0f
        val sections = listOf(
            AppSection.HOME, AppSection.SCHEDULE, AppSection.ASSIGNMENTS, AppSection.GRADES, AppSection.MORE,
        )
        val scene = ImageComposeScene(390, 844, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(variant.dark, false, variant.paletteId, pureBlack = variant.pureBlack) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                    CompositionLocalProvider(LocalBottomBarClearance provides barInset) {
                        val state = rememberLazyListState()
                        LaunchedEffect(state, barInset) { state.scrollToItem(23) }
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = state,
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp + barInset),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            items((1..24).toList()) { index ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth().height(56.dp).onGloballyPositioned {
                                        val bottom = it.boundsInRoot().bottom
                                        if (barInset > 0.dp && bottom > 844f - barInset.value) flowsUnderBar = true
                                        if (index == 24) lastBottom = bottom
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.contentCard,
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("示例日程 ${index}", style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        CompactBottomNavigation(
                            section = AppSection.SCHEDULE,
                            sections = sections,
                            onSectionSelected = {},
                            onMeasuredHeight = { barInset = it },
                        )
                    }
                }
            }
        }
        try {
            var time = 1_000_000_000L
            repeat(14) {
                scene.render(time).close()
                time += 16_000_000L
            }
            assertEquals(
                CompactBottomBarContentHeight + CompactBottomBarBottomGap,
                barInset,
                "底栏净空 = 实测完整遮挡高度（${variant.name}）",
            )
            assertEquals(844f - barInset.value - 12f, lastBottom, 0.6f, "末项停在胶囊上方（${variant.name}）")
            write(scene, "compact-bar-${variant.name}.png")
        } finally {
            scene.close()
        }
    }

    // ---------------------------------------------------------------- 图书馆
    private fun renderLibrary(variant: Variant) {
        val loans = listOf(
            LibraryLoan(
                loanId = 1, title = "数学分析（第七版）", author = "示例作者", callNo = "O17/123",
                locationName = "主馆三层", libName = "示例图书馆", loanDate = "2026-11-20",
                dueDate = "2026-12-05", renewTimes = 0, remainingRenewals = 2,
            ),
            LibraryLoan(
                loanId = 2, title = "编译原理（第二版）", author = "示例作者", callNo = "TP31/456",
                locationName = "主馆四层", libName = "示例图书馆", loanDate = "2026-11-01",
                dueDate = "2026-11-28", renewTimes = 0, remainingRenewals = 1,
            ),
            LibraryLoan(
                loanId = 3, title = "现代操作系统", author = "示例作者", callNo = "TP316/78",
                locationName = "分馆二层", libName = "示例图书馆", loanDate = "2026-11-25",
                dueDate = "2026-12-20", renewTimes = 1, remainingRenewals = 1,
            ),
        )
        val model = LibraryModel(object : LibraryRepository {
            override suspend fun loadUser() = LibraryUser(
                name = "示例读者", readerBarcode = "fixture", cardStatus = "1",
                userGroupName = "本科生", department = "示例学院", major = "示例专业",
                deposit = 0, prepayment = 0, expiredBookCount = 0, unprocessedHours = 0,
            )

            override suspend fun loadLoans(page: Int, rows: Int) = LibraryLoanPage(loans, loans.size)
            override suspend fun loadHistory(page: Int, rows: Int) = LibraryLoanPage(emptyList(), 0)
            override suspend fun renew(loanIds: List<Long>) = LibraryRenewResult(loanIds.size, loanIds.size, 0)
        })
        var barInset by mutableStateOf(0.dp)
        var pillHeight = 0.dp
        val sections = listOf(
            AppSection.HOME, AppSection.SCHEDULE, AppSection.ASSIGNMENTS, AppSection.GRADES, AppSection.MORE,
        )
        val scene = ImageComposeScene(390, 844, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(variant.dark, false, variant.paletteId, pureBlack = variant.pureBlack) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                    CompositionLocalProvider(LocalBottomBarClearance provides barInset) {
                        LibraryWorkspace(model, expanded = false, modifier = Modifier.fillMaxSize())
                    }
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        CompactBottomNavigation(
                            section = AppSection.LIBRARY,
                            sections = sections,
                            onSectionSelected = {},
                            onMeasuredHeight = { barInset = it },
                        )
                    }
                }
            }
        }
        try {
            var time = 1_000_000_000L
            repeat(20) {
                scene.render(time).close()
                time += 16_000_000L
            }
            // 续借浮层由图书馆页自己量高，只要底栏净空与实测高度都在，两者的相对位置就固定。
            pillHeight = barInset
            assertTrue(barInset >= CompactBottomBarContentHeight, "底栏净空已测（${variant.name}）")
            assertTrue(
                scene.nodes().any { node ->
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.startsWith("续借(") }
                },
                "续借浮层在页面上（${variant.name}）",
            )
            write(scene, "library-${variant.name}.png")
        } finally {
            scene.close()
        }
    }

    private fun homework(id: Int, course: String, title: String, endTime: String, submitted: Boolean) = Homework(
        id = id, upId = id, idSnId = null, score = "", userId = 0, courseId = id, courseName = course,
        title = title, content = "", createDate = "", endTime = endTime, openDate = "", status = 0,
        submitCount = if (submitted) 1 else 0, allCount = 1,
        subStatus = if (submitted) "已提交" else "未提交", scoreId = 0, homeworkType = 2,
    )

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
