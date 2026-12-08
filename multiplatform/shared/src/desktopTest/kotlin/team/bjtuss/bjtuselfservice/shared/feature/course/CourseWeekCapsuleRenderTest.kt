package team.bjtuss.bjtuselfservice.shared.feature.course

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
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
import kotlinx.datetime.LocalDate
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.calendar.UnavailableSystemCalendarGateway
import team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleRepository
import team.bjtuss.bjtuselfservice.shared.data.course.CourseScheduleSnapshot
import team.bjtuss.bjtuselfservice.shared.domain.classroomoccupancy.OccupancyWeekDate
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.feature.shell.CompactAppTopBar
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.files.UnavailableFileGateway

/**
 * 周次切换胶囊的自适应排版回归（脱敏、无窗口渲染）：
 * - 宽度档位只由实测宽度决定：宽屏保留日期区间，手机窄屏省略日期、干净显示「第 X 周 本周」；
 * - 覆盖本周 / 非本周、双位数周次（13、20）、跨月长日期（12/28–1/3）与 1.5× 字号；
 * - 所有档位只允许 Clip，绝不出现省略号；
 * - 产物（宽屏 / 手机胶囊对比与整页截图）写到 `.artifacts/course-capsule/rendered/`。
 */
class CourseWeekCapsuleRenderTest {
    private val outDir = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "AGENTS.md").isFile }
        .resolve(".artifacts/course-capsule/rendered")

    private data class CapsuleRender(
        val texts: List<String>,
        val badgeCount: Int,
        val image: BufferedImage,
    )

    // ------------------------------------------------ 1 · 真实宽度实测选档
    @Test fun planFollowsMeasuredWidthNotDeviceType() = SwingUtilities.invokeAndWait {
        data class Case(val width: Int, val label: String, val range: String?, val current: Boolean, val fontScale: Float)
        val cases = listOf(
            Case(320, "第 20 周", "12/28–1/3", current = false, fontScale = 1f),
            Case(320, "第 13 周", "12/7–12/13", current = true, fontScale = 1f),
            Case(200, "第 20 周", "12/28–1/3", current = true, fontScale = 1f),
            Case(95, "第 13 周", "12/7–12/13", current = true, fontScale = 1f),
            Case(95, "第 20 周", "12/28–1/3", current = false, fontScale = 1f),
            Case(80, "第 13 周", "12/7–12/13", current = true, fontScale = 1f),
            Case(60, "第 20 周", "12/28–1/3", current = true, fontScale = 1f),
            Case(95, "第 20 周", "12/28–1/3", current = true, fontScale = 1.5f),
        )
        val plans = linkedMapOf<Case, WeekCapsulePlan>()
        val scene = ImageComposeScene(1, 1, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false, "sangiorgio") {
                val main = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                val secondary = MaterialTheme.typography.labelSmall
                for (case in cases) {
                    // 字号缩放必须让 TextMeasurer 与布局用同一份 Density 测量，结果才能和真实布局一致。
                    CompositionLocalProvider(LocalDensity provides Density(1f, case.fontScale)) {
                        val measurer = rememberTextMeasurer()
                        val density = LocalDensity.current
                        plans[case] = resolveWeekCapsulePlan(
                            containerWidth = case.width.dp,
                            mainText = case.label,
                            fullSecondaryText = listOfNotNull(case.range, "本周".takeIf { case.current })
                                .joinToString(" · "),
                            compactSecondaryText = "本周".takeIf { case.current },
                            showBadge = !case.current,
                            mainStyle = main,
                            secondaryStyle = secondary,
                            textMeasurer = measurer,
                            density = density,
                        )
                    }
                }
            }
        }
        try {
            scene.render(1_000_000_000L).close()
        } finally {
            scene.close()
        }

        fun plan(width: Int, label: String, current: Boolean, fontScale: Float = 1f) =
            plans.getValue(cases.first { it.width == width && it.label == label && it.current == current && it.fontScale == fontScale })
        assertEquals(WeekCapsuleMode.FULL, plan(320, "第 20 周", current = false).mode, "宽屏必须保留日期区间")
        assertEquals(WeekCapsuleMode.FULL, plan(320, "第 13 周", current = true).mode, "宽屏本周完整态")
        assertEquals(WeekCapsuleMode.FULL, plan(200, "第 20 周", current = true).mode, "足够宽的中档仍保留日期")
        assertTrue(plan(95, "第 13 周", current = true).mode != WeekCapsuleMode.FULL, "手机窄格省略日期区间")
        assertTrue(plan(95, "第 20 周", current = false).mode != WeekCapsuleMode.FULL, "双位数周次非本周同样降档")
        assertTrue(plan(60, "第 20 周", current = true).mode == WeekCapsuleMode.COMPACT_TIGHT, "极窄格走兜底微调")
        assertTrue(
            plan(95, "第 20 周", current = true, fontScale = 1.5f).mode != WeekCapsuleMode.FULL,
            "1.5× 字号按实际测量提前降档",
        )
        // 兜底档只缩 1–2sp、内边距收紧，不出现「比默认还大」的档位。
        assertTrue(plan(60, "第 20 周", current = true).step.mainFontSize.value <= 16f)
        assertTrue(
            plan(60, "第 20 周", current = true).step.horizontalPadding <= plan(320, "第 13 周", true).step.horizontalPadding,
        )
    }

    // ------------------------------------------- 2 · 胶囊三档渲染与文本
    @Test fun wideCapsuleKeepsDateRangeAndCurrentWeekSuffix() = SwingUtilities.invokeAndWait {
        val current = renderCapsule(320, "第 13 周", "12/7–12/13", onCurrentWeek = true)
        assertEquals(listOf("第 13 周", "12/7–12/13 · 本周"), current.texts, "宽屏本周保持「日期 · 本周」")
        assertEquals(0, current.badgeCount, "本周时不再出现「回本周」徽标")
        write("capsule-wide-current.png", current.image)

        val other = renderCapsule(320, "第 20 周", "12/28–1/3", onCurrentWeek = false)
        assertEquals(listOf("第 20 周", "12/28–1/3", "本周"), other.texts, "宽屏非本周：日期 + 回本周徽标")
        assertEquals(1, other.badgeCount, "非本周保留一点回本周的轻徽标")
        write("capsule-wide-other.png", other.image)
        composeComparison("capsule-compare-wide.png", current.image, other.image)
    }

    @Test fun phoneCapsuleDropsDatesButKeepsWeekIdentity() = SwingUtilities.invokeAndWait {
        val current = renderCapsule(95, "第 13 周", "12/7–12/13", onCurrentWeek = true)
        assertEquals(listOf("第 13 周", "本周"), current.texts, "窄格本周：第 13 周 + 本周，无孤立 ·")
        assertTrue(current.texts.none { it.contains('/') || it.contains('–') }, "窄格不再显示日期区间")
        assertNoEllipsis(current.texts)
        write("capsule-phone-current.png", current.image)

        val other = renderCapsule(95, "第 20 周", "12/28–1/3", onCurrentWeek = false)
        assertEquals(listOf("第 20 周"), other.texts, "窄格非本周：只居中显示第 20 周")
        assertEquals(0, other.badgeCount, "窄格非本周不挤出「回本周」徽标")
        assertNoEllipsis(other.texts)
        write("capsule-phone-other.png", other.image)
        composeComparison("capsule-compare-phone.png", current.image, other.image)
    }

    @Test fun largeTextScaleDropsDatesWithoutEllipsis() = SwingUtilities.invokeAndWait {
        // 1.5× 字号：控制栏切到上下两行，周次胶囊占满整行。宽度足够就保留完整日期，
        // 不够才整体省略日期；绝不允许日期被截成半截或出现省略号。
        val render = renderWorkspace(
            width = 393, height = 780, selectedWeek = 13, currentWeek = 13, expanded = false, fontScale = 1.5f,
        )
        val texts = render.second.texts
        assertTrue(texts.contains("第 13 周"), "1.5× 字号保留周次：$texts")
        assertTrue(
            texts == listOf("第 13 周", "12/7–12/13 · 本周") || texts == listOf("第 13 周", "本周"),
            "1.5× 字号只能是完整态或紧凑态，不能出现半截日期：$texts",
        )
        assertNoEllipsis(texts)
        write("workspace-phone-393-large-text.png", render.first)
    }

    // -------------------------------------- 3 · 整页视觉：宽屏 vs 手机
    @Test fun workspaceCapsuleRendersCleanlyOnWideAndPhoneWidths() = SwingUtilities.invokeAndWait {
        val wide = renderWorkspace(width = 1280, height = 820, selectedWeek = 12, currentWeek = 14, expanded = true)
        val wideCapsule = wide.second
        assertTrue(
            wideCapsule.texts.any { it.contains("11/30–12/6") },
            "宽屏课表保持完整日期区间：${wideCapsule.texts}",
        )
        assertTrue(wideCapsule.texts.contains("本周"), "宽屏非本周显示回本周徽标：${wideCapsule.texts}")
        write("workspace-wide-1280.png", wide.first)

        // 393 / 375dp 手机：控制栏与「本学期 / 前往日期」同排，中央格只剩约 80–95dp → 必须降档。
        for (width in listOf(393, 375)) {
            val phone = renderWorkspace(width = width, height = 780, selectedWeek = 13, currentWeek = 13, expanded = false)
            assertEquals(listOf("第 13 周", "本周"), phone.second.texts, "${width}dp 手机：省略日期、保留「本周」")
            assertNoEllipsis(phone.second.texts)
            write("workspace-phone-$width.png", phone.first)
            composeComparison("capsule-compare-workspace-$width.png", wide.first, phone.first)
        }

        // 360dp 手机：控制栏窄于 340dp 阈值走上下两行，周次组占满整行（≈328dp），
        // 宽度足够时按真实测量保留日期区间；重点是两种档位都完整可读、没有省略号。
        val phone360 = renderWorkspace(width = 360, height = 780, selectedWeek = 13, currentWeek = 13, expanded = false)
        val texts360 = phone360.second.texts
        assertTrue("第 13 周" in texts360, "360dp 手机保留周次：$texts360")
        assertNoEllipsis(texts360)
        if (texts360.any { it.contains('/') || it.contains('–') }) {
            assertTrue(texts360.any { it.contains("· 本周") }, "360dp 显示日期时本周标识仍完整：$texts360")
        } else {
            assertEquals(listOf("第 13 周", "本周"), texts360, "360dp 紧凑时省略日期但保留本周：$texts360")
        }
        write("workspace-phone-360.png", phone360.first)
        composeComparison("capsule-compare-workspace-360.png", wide.first, phone360.first)
    }

    // ------------------------------------------------------------- 工具
    /**
     * 渲染连接式周次组；[centerWidthDp] 是左右箭头之外的中央胶囊实际宽度（真机上由 weight 分配）。
     * 组宽 = 中央格 + 2×44dp 箭头 + 2×4dp 连接缝隙。
     */
    private fun renderCapsule(
        centerWidthDp: Int,
        weekLabel: String,
        subtitle: String?,
        onCurrentWeek: Boolean,
        fontScale: Float = 1f,
    ): CapsuleRender {
        val sceneWidth = centerWidthDp + 2 * 44 + 2 * 4
        val scene = ImageComposeScene(sceneWidth, 64, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false, "sangiorgio") {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas),
                        contentAlignment = Alignment.Center,
                    ) {
                        CourseWeekNavigationGroup(
                            weekLabel = weekLabel,
                            subtitle = subtitle,
                            canPrevious = true,
                            canNext = true,
                            onPrevious = {},
                            onNext = {},
                            onOpenPicker = {},
                            modifier = Modifier.fillMaxWidth(),
                            dense = true,
                            onCurrentWeek = onCurrentWeek,
                            onBackToCurrentWeek = if (onCurrentWeek) null else ({}),
                        )
                    }
                }
            }
        }
        return try {
            var time = 1_000_000_000L
            repeat(8) {
                scene.render(time).close()
                time += 16_000_000L
            }
            CapsuleRender(
                texts = capsuleTexts(scene),
                badgeCount = scene.nodes().count { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription)
                        .orEmpty().any { it == "回到本周" }
                },
                image = scene.image(time),
            )
        } finally {
            scene.close()
        }
    }

    private fun renderWorkspace(
        width: Int,
        height: Int,
        selectedWeek: Int,
        currentWeek: Int,
        expanded: Boolean,
        fontScale: Float = 1f,
    ): Pair<BufferedImage, CapsuleRender> {
        val courses = listOf(
            course(1, "高等数学", 1, "海淀主校区,思源楼,SY101"),
            course(2, "数据结构", 9, "海淀主校区,思源楼,SY203"),
        )
        val weeks = listOf(
            OccupancyWeekDate(12, "11/30", "12/6", LocalDate(2026, 11, 30)),
            OccupancyWeekDate(13, "12/7", "12/13", LocalDate(2026, 12, 7)),
            OccupancyWeekDate(14, "12/14", "12/20", LocalDate(2026, 12, 14)),
        )
        val model = CourseScheduleScreenModel(object : CourseScheduleRepository {
            override fun load() = CourseScheduleSnapshot(courses, 14)
            override suspend fun refresh() = CourseScheduleRefreshResult.Success(load())
        })
        val scene = ImageComposeScene(width, height, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false, "sangiorgio") {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                        if (!expanded) {
                            CompactAppTopBar(title = "课程表", isRefreshing = false, onRefresh = {})
                        }
                        CourseScheduleWorkspace(
                            CourseScheduleUiState(
                                courses = courses,
                                academicWeeks = weeks,
                                selectedWeek = selectedWeek,
                                currentWeek = currentWeek,
                                isLoading = false,
                                weekResolved = true,
                            ),
                            emptyMap(),
                            expanded,
                            model,
                            UnavailableFileGateway,
                            UnavailableSystemCalendarGateway,
                            showCalendarExportSheet = false,
                            onDismissCalendarExport = {},
                            onRefresh = {},
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        return try {
            var time = 1_000_000_000L
            repeat(12) {
                scene.render(time).close()
                time += 16_000_000L
            }
            scene.image(time) to CapsuleRender(
                texts = capsuleTexts(scene),
                badgeCount = scene.nodes().count { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription)
                        .orEmpty().any { it == "回到本周" }
                },
                image = scene.image(time),
            )
        } finally {
            scene.close()
        }
    }

    private fun capsuleTexts(scene: ImageComposeScene): List<String> {
        val capsule = scene.nodes().firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)
                .orEmpty().any { it.contains("点按选择课表类型与周次") }
        } ?: error("周次胶囊中央格不存在")
        return subtreeTexts(capsule)
    }

    private fun subtreeTexts(node: SemanticsNode): List<String> =
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            node.children.flatMap(::subtreeTexts)

    private fun assertNoEllipsis(texts: List<String>) {
        assertTrue(
            texts.none { it.contains("…") || it.contains("...") },
            "任何档位都不能出现省略号：$texts",
        )
    }

    private fun course(id: Int, name: String, index: Int, place: String) = Course(
        id = id, courseId = "C$id", courseName = name, courseTeacher = "示例教师", courseLocationIndex = index,
        courseTime = "第1-16周", coursePlace = place, isCurrentSemester = false,
    )

    private fun write(name: String, image: BufferedImage) {
        outDir.mkdirs()
        val file = outDir.resolve(name)
        ImageIO.write(image, "png", file)
        // 单行小胶囊（95×64）压缩后不足 1 KiB，只校验文件真实写出。
        assertTrue(file.isFile && file.length() > 0L, "$name 写盘成功")
    }

    /** 宽屏 / 手机两张截图上下拼接，便于一次性对比验收。 */
    private fun composeComparison(name: String, top: BufferedImage, bottom: BufferedImage) {
        val gap = 16
        val width = maxOf(top.width, bottom.width)
        val height = top.height + gap + bottom.height
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val graphics = out.createGraphics()
        graphics.color = java.awt.Color(0xEE, 0xEE, 0xEE)
        graphics.fillRect(0, 0, width, height)
        graphics.drawImage(top, (width - top.width) / 2, 0, null)
        graphics.drawImage(bottom, (width - bottom.width) / 2, top.height + gap, null)
        graphics.dispose()
        write(name, out)
    }

    private fun ImageComposeScene.image(time: Long): BufferedImage =
        render(time).use { image ->
            checkNotNull(image.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)).use {
                ImageIO.read(it.bytes.inputStream())
            }
        }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}
