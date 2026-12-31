package team.bjtuss.bjtuselfservice.shared.feature.course

import team.bjtuss.bjtuselfservice.shared.domain.grade.CourseType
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
import androidx.compose.ui.semantics.SemanticsActions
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
        assertEquals(listOf("第 20 周", "12/28–1/3"), other.texts, "宽屏非本周：只显示日期")
        assertEquals(0, other.badgeCount, "周次按钮内不能再套按钮")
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
        // 1.5× 字号仍保留一行操作，日期区间和本周状态可由读屏获取。
        val render = renderWorkspace(
            width = 393, height = 780, selectedWeek = 13, currentWeek = 13, expanded = false, fontScale = 1.5f,
        )
        val texts = render.second.texts
        assertTrue(texts.contains("第 13 周"), "1.5× 字号保留周次：$texts")
        assertTrue(texts.none { "/" in it }, "窄屏不显示半截日期：$texts")
        assertNoEllipsis(texts)
        write("workspace-phone-393-large-text.png", render.first)
    }

    // -------------------------------------- 3 · 整页视觉：宽屏 vs 手机
    @Test fun workspaceCapsuleRendersCleanlyOnWideAndPhoneWidths() = SwingUtilities.invokeAndWait {
        val wide = renderWorkspace(width = 1280, height = 820, selectedWeek = 12, currentWeek = 14, expanded = true)
        write("workspace-wide-dark.png", renderWorkspace(1280, 820, 12, 14, expanded = true, dark = true).first)
        for (dark in listOf(false, true)) {
            val theme = if (dark) "dark" else "light"
            write("workspace-phone-distinct-$theme.png", renderWorkspace(393, 780, 13, 13, false, dark = dark, colorByCourse = true).first)
            write("workspace-wide-distinct-$theme.png", renderWorkspace(1280, 820, 12, 14, true, dark = dark, colorByCourse = true).first)
        }
        write("workspace-phone-weekdays.png", renderWorkspace(393, 780, 13, 13, false, showSaturday = false, showSunday = false).first)
        write("workspace-phone-sunday.png", renderWorkspace(393, 780, 13, 13, false, includeWeekendCourse = true, showSaturday = false).first)
        val wideCapsule = wide.second
        assertTrue(
            wideCapsule.texts.any { it.contains("11/30–12/6") },
            "宽屏课表保持完整日期区间：${wideCapsule.texts}",
        )
        assertTrue(wideCapsule.texts.none { it.contains("本周") }, "非本周不能标为本周：${wideCapsule.texts}")
        write("workspace-wide-1280.png", wide.first)

        for (width in listOf(393, 375, 360, 320)) {
            val phone = renderWorkspace(width = width, height = 780, selectedWeek = 13, currentWeek = 13, expanded = false)
            val texts = phone.second.texts
            assertTrue("第 13 周" in texts, "${width}dp 手机保留周次：$texts")
            assertNoEllipsis(texts)
            assertEquals(listOf("第 13 周", "本周"), texts, "${width}dp 紧凑时省略日期但保留本周：$texts")
            write("workspace-phone-$width.png", phone.first)
            composeComparison("capsule-compare-workspace-$width.png", wide.first, phone.first)
        }

        val overviewPhone = renderWorkspace(
            width = 393, height = 780, selectedWeek = 0, currentWeek = 13, expanded = false,
            selection = true, colorByCourse = true,
        )
        assertEquals(listOf("概览"), overviewPhone.second.texts)
        assertNoEllipsis(overviewPhone.second.texts)
        write("workspace-phone-393-overview.png", overviewPhone.first)
        write("workspace-phone-320-overview-large.png", renderWorkspace(
            320, 780, 0, 13, false, fontScale = 1.5f, selection = true, colorByCourse = true,
        ).first)

        val darkPhone = renderWorkspace(width = 393, height = 780, selectedWeek = 13, currentWeek = 13, expanded = false, dark = true)
        write("workspace-phone-393-dark.png", darkPhone.first)
    }

    @Test fun compactControlsDispatchEachActionAndSelectSchedule() = SwingUtilities.invokeAndWait {
        val actions = mutableListOf<String>()
        val scene = ImageComposeScene(360, 480, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                CompactCourseControls(
                    scheduleType = CourseScheduleType.CURRENT,
                    isOverview = false,
                    weekLabel = "第 13 周",
                    weekRange = "12/7–12/13",
                    onCurrentWeek = true,
                    canPrevious = true,
                    canNext = true,
                    onToggleScheduleType = { actions += "学期" },
                    onPrevious = { actions += "前" },
                    onNext = { actions += "后" },
                    onOpenWeekPicker = { actions += "周" },
                    onPickDate = { actions += "日期" },
                )
            }
        }
        try {
            var time = 1_000_000_000L
            fun advance() = repeat(12) {
                scene.render(time).close()
                time += 16_000_000L
            }
            fun click(label: String) {
                val node = scene.nodes().single { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { label in it }
                }
                assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke())
            }
            advance()
            click("切换到上一个周位")
            click("点按前往教学周")
            click("切换到下一个周位")
            click("前往日期")
            click("当前为本学期")
            advance()
            assertEquals(listOf("前", "周", "后", "日期"), actions)
            val selection = scene.nodes().single { node ->
                node.config.getOrNull(SemanticsActions.OnClick) != null && "选课课表" in subtreeTexts(node)
            }
            assertTrue(selection.config[SemanticsActions.OnClick].action!!.invoke())
            assertEquals(listOf("前", "周", "后", "日期", "学期"), actions)
        } finally {
            scene.close()
        }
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
        dark: Boolean = false,
        includeWeekendCourse: Boolean = false,
        colorByCourse: Boolean = false,
        showSaturday: Boolean = true,
        showSunday: Boolean = true,
        selection: Boolean = false,
    ): Pair<BufferedImage, CapsuleRender> {
        val baseCourses = listOf(
            course(1, "高等数学（A）II", 1, "海淀主校区,思源楼,SY101", code = "M101", teacher = "张明"),
            course(2, "高等数学（A）II", 19, "海淀主校区,思源楼,SY101", code = "M101", teacher = "张明"),
            course(3, "离散数学I", 10, "海淀主校区,思源西楼,SX305", code = "CS201", teacher = "李华"),
            course(4, "大学英语读写译", 11, "海淀主校区,逸夫教学楼,YF302", code = "EN102", teacher = "王芳"),
            course(5, "大学物理（B）", 25, "海淀主校区,思源楼,SY204", code = "PH101", teacher = "陈伟"),
            course(6, "篮球专项体育", 26, "海淀主校区,综合体育馆,-", code = "PE108", teacher = "刘强"),
            course(7, "线性代数", 27, "海淀主校区,第九教学楼,9201", code = "M202", teacher = "赵静"),
            course(8, "马克思主义基本原理", 29, "海淀主校区,思源东楼,SD104", code = "M301", teacher = "孙磊"),
            course(9, "面向对象程序设计", 33, "海淀主校区,逸夫教学楼,YF506", code = "CS205", teacher = "周敏"),
            course(10, "形势与政策", 35, "海淀主校区,思源西楼,SX201", code = "GE101", teacher = "吴涛"),
            course(13, "信号与系统", 49, "SY308-思源楼", code = "EE201", teacher = "郑洋"),
            course(11, "信号与系统", 41, "SY308-思源楼", code = "EE201", teacher = "郑洋"),
        )
        val courses = if (includeWeekendCourse) {
            baseCourses + course(12, "创新创业实践", 15, "海淀主校区,思源西楼,SX102", code = "PR101", teacher = "林晨")
        } else {
            baseCourses
        }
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
            PlatformAppTheme(dark, false, if (selection) null else "sangiorgio") {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                    androidx.compose.foundation.layout.Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageCanvas)) {
                        if (expanded) team.bjtuss.bjtuselfservice.shared.feature.shell.AppSidebar(
                            team.bjtuss.bjtuselfservice.shared.auth.StudentProfile("示例同学", "", "", "计算机学院"),
                            team.bjtuss.bjtuselfservice.shared.feature.shell.AppSection.SCHEDULE,
                            false, onSectionSelected = {}, modifier = Modifier, resizeProgress = 1f,
                        )
                        Column(Modifier.weight(1f)) {
                            CompactAppTopBar(
                                title = "课程表", isRefreshing = false, onRefresh = {},
                                primaryActionLabel = if (selection) "导出" else "添加到日历", onPrimaryActionClick = {},
                                idleStatusText = if (selection) "离线模式" else "已同步", onStatusClick = {},
                            )
                            CourseScheduleWorkspace(
                                CourseScheduleUiState(
                                    courses = if (selection) courses.map { it.copy(isCurrentSemester = true) } else courses,
                                    scheduleType = if (selection) CourseScheduleType.SELECTION else CourseScheduleType.CURRENT,
                                    academicWeeks = weeks,
                                    selectedWeek = selectedWeek,
                                    currentWeek = currentWeek,
                                    selectedCourseId = if (expanded) 11 else null,
                                    isLoading = false,
                                    weekResolved = true,
                                ),
                                courses.associate { course ->
                                    course.courseId to when (course.id) {
                                        6 -> CourseType.PHYSICAL_EDUCATION
                                        4, 9 -> CourseType.LIMITED
                                        10 -> CourseType.ELECTIVE
                                        else -> CourseType.REQUIRED
                                    }
                                },
                                expanded,
                                model,
                                UnavailableFileGateway,
                                UnavailableSystemCalendarGateway,
                                colorByCourse = colorByCourse,
                                showSaturday = showSaturday,
                                showSunday = showSunday,
                                showCalendarExportSheet = false,
                                onDismissCalendarExport = {},
                                onRefresh = {},
                                modifier = Modifier.weight(1f),
                            )
                        }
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
            if (!expanded) {
                val nodes = scene.nodes()
                val controls = listOf(
                    if (selection) "当前为选课课表" else "当前为本学期",
                    "切换到上一个周位", "点按前往教学周", "切换到下一个周位", "前往日期",
                ).map { label ->
                    nodes.single { node ->
                        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { label in it }
                    }
                }
                val bounds = controls.map { it.boundsInRoot }
                assertTrue(bounds.all { it.height >= 48f && it.width >= 48f }, "触区不足 $bounds")
                assertTrue(bounds.zipWithNext().all { (a, b) -> a.right <= b.left && a.center.y == b.center.y },
                    "课表、前后周、周次与日期需要在同一行且不重叠 $bounds")
                assertTrue(controls.all { it.config.getOrNull(SemanticsActions.OnClick) != null })
                if (fontScale == 1f) {
                    assertTrue(bounds.all { it.top == 52f && it.height == 48f }, "保留标题栏与控制行高度 $bounds")
                    // 奇数屏宽下两侧分别取整，居中区域允许相差 1 px。
                    if (selectedWeek == 0) assertEquals(152f, bounds[3].right - bounds[1].left, 1f)
                }
                val visibleNodes = nodes.filter { it.boundsInRoot.width > 0f && it.boundsInRoot.height > 0f }
                val axis = visibleNodes.single { node ->
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "节次" }
                }
                val dayPattern = Regex("周[一二三四五六日]")
                val weekdays = visibleNodes.flatMap { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                }.flatMap { it.split('，') }.filter { dayPattern.matches(it) }
                val expected = listOfNotNull("周一", "周二", "周三", "周四", "周五",
                    "周六".takeIf { showSaturday }, "周日".takeIf { showSunday })
                assertEquals(expected, weekdays)
                if (colorByCourse && fontScale == 1f) {
                    val headerHeight = if (selectedWeek == 0) 24f else 36f
                    assertEquals(bounds.first().bottom + headerHeight / 2, axis.boundsInRoot.center.y, 0.5f)
                }
                if (selectedWeek == currentWeek) {
                    val description = controls[2].config[SemanticsProperties.ContentDescription].single()
                    assertTrue("本周" in description && "12/7–12/13" in description, description)
                }
                if (width >= 360 && fontScale == 1f) {
                    assertTrue("前往日期" in subtreeTexts(controls.last()))
                    assertTrue((if (selection) "选课课表" else "本学期") in subtreeTexts(controls.first()))
                }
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
                .orEmpty().any { it.contains("点按前往教学周") }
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

    private fun course(
        id: Int,
        name: String,
        index: Int,
        place: String,
        code: String = "C$id",
        teacher: String = "示例教师",
    ) = Course(
        id = id, courseId = "C100" + code.takeLast(4).padStart(4, '0'), courseName = name, courseTeacher = teacher, courseLocationIndex = index,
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
