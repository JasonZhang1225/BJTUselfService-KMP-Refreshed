package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.EncodedImageFormat
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDateTime
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeNowSession
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard

/**
 * 首页锚点状态卡 2026-12-07 重构的 UI 回归：
 *
 * 1. 两种状态（进行中/待开始）的文案骨架：状态行「正在上课/即将上课 + 状态胶囊」、
 *    底部键值区「距离下课/上课 + 上课时间」，倒计时永远一行；
 * 2. 信息全部容器化——地点/教师/性质是独立胶囊，全卡任何文字里都不出现 `·` 分隔符，
 *    课名是全卡最大的文字（第一焦点）；
 * 3. 花瓣按钮三态填色：实时活动开启 = 主题 primary 花瓣、关闭 = 中性 controlSurface 圆形，
 *    不再填课程类别色（类别色收敛进「必修」胶囊）。
 */
class HomeLiveActivityPaperRenderTest {
    private val date = kotlinx.datetime.LocalDate(2026, 12, 7)
    private val outDir = File("../.artifacts/live-activity-paper").apply { mkdirs() }

    private fun ongoingSession() = HomeNowSession(
        course = Course(
            courseId = "大学物理（A）II",
            courseName = "大学物理（A）II",
            courseTeacher = "闫君",
            courseLocationIndex = 7,
            courseTime = "第13周",
            coursePlace = "海淀西校区,思源西楼,SX305",
            isCurrentSemester = true,
        ),
        timeRange = "08:00–09:50",
        startMinutes = 8 * 60,
        endMinutes = 9 * 60 + 50,
        ongoing = true,
        isLab = false,
    )

    private fun upcomingSession() = ongoingSession().copy(
        timeRange = "10:00–11:50",
        startMinutes = 10 * 60,
        endMinutes = 11 * 60 + 50,
        ongoing = false,
    )

    @Test fun countdownStaysOnOneLine() = SwingUtilities.invokeAndWait {
        // 08:08 上课中、09:50 下课 → 「1 小时 42 分」，正是曾被折行的那句。
        val now = LocalDateTime(2026, 12, 7, 8, 8)
        listOf(360 to "phone", 540 to "tablet").forEach { (width, label) ->
            val scene = ImageComposeScene(width, 320, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(false, false) {
                    Box(Modifier.fillMaxSize()) {
                        HomeNowSection(listOf(ongoingSession()), now)
                    }
                }
            }
            try {
                repeat(4) { scene.render(System.nanoTime()).close() }
                val nodes = scene.nodes()
                fun textNodeOrNull(text: String): SemanticsNode? = nodes.firstOrNull { node ->
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
                }
                checkNotNull(textNodeOrNull("距离下课")) { "课中应有「距离下课」标签" }
                checkNotNull(textNodeOrNull("上课时间")) { "应有「上课时间」标签" }
                val countdown = checkNotNull(textNodeOrNull("1 小时 42 分")) { "倒计时数值" }
                // 一行文字的框高约为字号的 1.2–1.4 倍；折行后必然超过两倍。
                val oneLine = countdown.size.height
                assertTrue(
                    countdown.boundsInRoot.height <= oneLine * 1.02f,
                    "$label 倒计时被折行：${countdown.boundsInRoot}（单行框高 $oneLine）",
                )
                scene.readImage(System.nanoTime()).let { ImageIO.write(it, "png", File(outDir, "countdown-$label.png")) }
            } finally {
                scene.close()
            }
        }
    }

    /**
     * 容器化重构的核心断言：地点/教师/时间是独立胶囊，全卡零 `·`；
     * 课名是全卡最大的文字，倒计时数值明显小于课名；教学楼与校区不再出现。
     */
    @Test fun capsuleHierarchyWithoutDotSeparator() = SwingUtilities.invokeAndWait {
        // 08:08 课中：状态行「正在上课 + 进行中」，键值区「距离下课 1 小时 42 分」。
        val now = LocalDateTime(2026, 12, 7, 8, 8)
        val scene = ImageComposeScene(360, 320, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                Box(Modifier.fillMaxSize()) {
                    HomeNowSection(listOf(ongoingSession()), now)
                }
            }
        }
        try {
            repeat(4) { scene.render(System.nanoTime()).close() }
            val nodes = scene.nodes()
            val allTexts = nodes.flatMap { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            }
            fun textNodeOrNull(text: String): SemanticsNode? = nodes.firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
            }
            val title = checkNotNull(textNodeOrNull("大学物理（A）II")) { "应显示课名" }
            checkNotNull(textNodeOrNull("SX305")) { "教室应是独立胶囊（coursePlace=海淀西校区,思源西楼,SX305 只留教室）" }
            checkNotNull(textNodeOrNull("闫君")) { "教师应是独立胶囊" }
            checkNotNull(textNodeOrNull("正在上课")) { "状态行标题" }
            checkNotNull(textNodeOrNull("进行中")) { "状态胶囊" }
            checkNotNull(textNodeOrNull("08:00–09:50")) { "上课时间数值" }
            assertTrue(
                allTexts.none { "思源西楼" in it || "海淀西校区" in it },
                "不应再显示教学楼与校区",
            )
            assertTrue(allTexts.none { "·" in it }, "全卡禁止中点分隔符：$allTexts")
            val countdown = checkNotNull(textNodeOrNull("1 小时 42 分"))
            assertTrue(
                title.boundsInRoot.height > countdown.boundsInRoot.height * 1.1f,
                "课名应是第一焦点：title=${title.boundsInRoot} countdown=${countdown.boundsInRoot}",
            )
            scene.readImage(System.nanoTime()).let { ImageIO.write(it, "png", File(outDir, "capsule-hierarchy.png")) }
        } finally {
            scene.close()
        }
        // 深色主题同帧导出：暗底上背景装饰、胶囊与花瓣的层次要单独目视过。
        val dark = ImageComposeScene(360, 320, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(true, false) {
                Box(Modifier.fillMaxSize()) {
                    HomeNowSection(listOf(ongoingSession()), now)
                }
            }
        }
        try {
            repeat(4) { dark.render(System.nanoTime()).close() }
            dark.readImage(System.nanoTime()).let { ImageIO.write(it, "png", File(outDir, "capsule-hierarchy-dark.png")) }
        } finally {
            dark.close()
        }
    }

    /** 即将上课态：状态行、状态胶囊与键值标签整体换文案，骨架不变。 */
    @Test fun upcomingStateSwitchesLabels() = SwingUtilities.invokeAndWait {
        // 09:45 未上课：状态行「即将上课 + 待开始」，键值区「距离上课 15 分钟」。
        val now = LocalDateTime(2026, 12, 7, 9, 45)
        val scene = ImageComposeScene(360, 320, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                Box(Modifier.fillMaxSize()) {
                    HomeNowSection(listOf(upcomingSession()), now)
                }
            }
        }
        try {
            repeat(4) { scene.render(System.nanoTime()).close() }
            val nodes = scene.nodes()
            fun hasText(text: String): Boolean = nodes.any { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
            }
            assertTrue(hasText("即将上课"), "状态行标题应为「即将上课」")
            assertTrue(hasText("待开始"), "状态胶囊应为「待开始」")
            assertTrue(hasText("距离开始"), "键值标签应为「距离开始」")
            assertTrue(hasText("15 分钟"), "倒计时数值 10:00−09:45")
            assertTrue(!hasText("进行中") && !hasText("距离下课"), "课中文案不应残留")
            scene.readImage(System.nanoTime()).let { ImageIO.write(it, "png", File(outDir, "upcoming-state.png")) }
        } finally {
            scene.close()
        }
    }

    /**
     * 两门课同时进行（如连堂/时段重叠）：两条都必须渲染成完整状态卡——各自有
     * 「正在上课 + 进行中」状态行与键值时间区，第二条绝不降级成“待开始”或被吞掉，
     * 全卡零 `·` 分隔符。手机竖排堆叠，宽屏（≥720dp）并排双列。
     */
    @Test fun dualOngoingRendersFullCards() = SwingUtilities.invokeAndWait {
        val now = LocalDateTime(2026, 12, 7, 8, 40)
        val second = ongoingSession().copy(
            course = Course(
                courseId = "数据结构",
                courseName = "数据结构",
                courseTeacher = "李雯",
                courseLocationIndex = 15,
                courseTime = "第13周",
                coursePlace = "海淀主校区,逸夫楼,YF204",
                isCurrentSemester = true,
            ),
            timeRange = "08:20–10:10",
            startMinutes = 8 * 60 + 20,
            endMinutes = 10 * 60 + 10,
            ongoing = true,
        )
        // 手机（360dp）：竖排两张完整卡。
        val phone = ImageComposeScene(360, 720, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                Box(Modifier.fillMaxSize()) {
                    HomeNowSection(listOf(ongoingSession(), second), now)
                }
            }
        }
        try {
            repeat(4) { phone.render(System.nanoTime()).close() }
            val nodes = phone.nodes()
            val allTexts = nodes.flatMap { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            }
            fun countText(text: String): Int = nodes.count { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
            }
            assertTrue(countText("正在上课") >= 2, "两条日程都应有「正在上课」状态行，实际 ${countText("正在上课")}")
            assertTrue(countText("进行中") >= 2, "两条日程都应保持「进行中」胶囊，实际 ${countText("进行中")}")
            assertTrue(allTexts.none { it == "待开始" }, "进行中事件不得被降级成「待开始」")
            assertTrue(allTexts.none { "·" in it }, "全卡禁止中点分隔符：$allTexts")
            checkNotNull(allTexts.firstOrNull { it == "大学物理（A）II" }) { "第一条课名" }
            checkNotNull(allTexts.firstOrNull { it == "数据结构" }) { "第二条课名（不得被吞掉）" }
            assertTrue(allTexts.any { it == "1 小时 10 分" }, "第一条倒计时 09:50−08:40")
            assertTrue(allTexts.any { it == "1 小时 30 分" }, "第二条倒计时 10:10−08:40")
            assertTrue(allTexts.any { it == "YF204" }, "第二条教室胶囊")
            phone.readImage(System.nanoTime()).let { ImageIO.write(it, "png", File(outDir, "dual-ongoing-phone.png")) }
        } finally {
            phone.close()
        }
        // 宽屏（1180dp）：恰好两条 → 并排双列，第二张卡的课程名应落在右半区；
        // 且两张进行中卡都渲染染色背景花瓣（第二张淡一档、初始角错开 18°）。
        var primaryArgb = 0
        var cardArgb = 0
        val wide = ImageComposeScene(1180, 420, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                val scheme = MaterialTheme.colorScheme
                SideEffect {
                    primaryArgb = scheme.primary.toArgb()
                    cardArgb = scheme.contentCard.toArgb()
                }
                Box(Modifier.fillMaxSize()) {
                    HomeNowSection(listOf(ongoingSession(), second), now)
                }
            }
        }
        try {
            // 用间隔 600ms 的时间戳渲染：450ms 的脉冲动画稳定到 1，花瓣颜色收敛为精确混色。
            val t0 = System.nanoTime()
            repeat(4) { frame -> wide.render(t0 + frame * 600_000_000L).close() }
            val nodes = wide.nodes()
            val titleB = nodes.firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "数据结构" }
            }
            checkNotNull(titleB) { "宽屏下第二条课名仍应可见" }
            assertTrue(
                titleB.boundsInRoot.left > 500f,
                "宽屏两条日程应并排双列：第二条课名 x=${titleB.boundsInRoot.left}",
            )
            val image = wide.readImage(t0 + 3 * 600_000_000L)
            ImageIO.write(image, "png", File(outDir, "dual-ongoing-wide.png"))
            // 背景花瓣是不透明填充，内部像素与混色结果只差 ±1（lerp 回算/Skia 抖动）；
            // 容差收到 ±2 既能容下浮点差，又排除卡片圆角描边的抗锯齿过渡像素（至少差 3）。
            fun nearBackdrop(pixel: Int, blend: Int): Boolean =
                abs(((pixel ushr 16) and 0xFF) - ((blend ushr 16) and 0xFF)) <= 2 &&
                    abs(((pixel ushr 8) and 0xFF) - ((blend ushr 8) and 0xFF)) <= 2 &&
                    abs((pixel and 0xFF) - (blend and 0xFF)) <= 2
            fun countBackdropPixels(xFrom: Int, xTo: Int, blend: Int, yFrom: Int = 0, yTo: Int = Int.MAX_VALUE): Int {
                var count = 0
                for (y in yFrom until minOf(yTo, image.height)) {
                    for (x in xFrom until minOf(xTo, image.width)) {
                        if (nearBackdrop(image.getRGB(x, y), blend)) count++
                    }
                }
                return count
            }
            fun blended(alphaPercent: Int): Int = blendOver(primaryArgb, alphaPercent / 100f, cardArgb)
            val firstTint = countBackdropPixels(360, 584, blended(10))
            val secondTint = countBackdropPixels(640, 1180, blended(6))
            assertTrue(firstTint > 50, "第一张进行中卡应有 10% 染色背景花瓣，命中 $firstTint")
            assertTrue(secondTint > 50, "第二张进行中卡也应有 6% 染色背景花瓣（不得只给首卡），命中 $secondTint")
            // 第二张卡的四叶草应锚定右下角（与第一张的右上波浪形成对角节奏）：
            // 右上角条带不应有染色像素，右下区域应有成片染色像素。
            val secondTopRight = countBackdropPixels(1000, 1180, blended(6), yFrom = 0, yTo = 36)
            val secondBottomRight = countBackdropPixels(1000, 1180, blended(6), yFrom = 120)
            assertTrue(secondTopRight < 10, "第二张卡花瓣应贴右下而非右上，右上条带命中 $secondTopRight")
            assertTrue(secondBottomRight > 50, "第二张卡右下应有四叶草染色区，命中 $secondBottomRight")
        } finally {
            wide.close()
        }
        // 三卡并发的兜底样式：第 3 张（PuffyDiamond 贴右侧偏下）出图供目视，确保多事件不重样。
        val third = second.copy(
            course = second.course.copy(
                courseId = "操作系统",
                courseName = "操作系统",
                courseTeacher = "赵琪",
                coursePlace = "海淀主校区,思源楼,SX110",
            ),
            timeRange = "08:30–10:15",
            startMinutes = 8 * 60 + 30,
            endMinutes = 10 * 60 + 15,
        )
        val trio = ImageComposeScene(360, 760, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                Box(Modifier.fillMaxSize()) {
                    HomeNowSection(listOf(ongoingSession(), second, third), now)
                }
            }
        }
        try {
            repeat(4) { trio.render(System.nanoTime()).close() }
            val count = trio.nodes().count { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "正在上课" }
            }
            assertTrue(count >= 3, "三条进行中日程应各自成卡，实际 $count")
            trio.readImage(System.nanoTime()).let { ImageIO.write(it, "png", File(outDir, "multi-ongoing-trio.png")) }
        } finally {
            trio.close()
        }
    }

    /**
     * 花瓣按钮三态填色（画在透明根上，非透明像素即花瓣本体）：
     * 开启 = 主题 primary 大面积；待机 = controlSurface 且零 primary；
     * 装饰态 = primary 花瓣（不支持实时活动的端保留美学）。
     */
    @Test fun petalFillsFollowMode() = SwingUtilities.invokeAndWait {
        var primary = 0
        var control = 0
        val scene = ImageComposeScene(120, 120, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                val scheme = MaterialTheme.colorScheme
                SideEffect {
                    primary = scheme.primary.toArgb()
                    control = scheme.controlSurface.toArgb()
                }
                Box(Modifier.fillMaxSize()) {
                    LiveActivityPetal(
                        mode = PetalMode.Active,
                        ongoing = false,
                        pressed = false,
                        focused = false,
                        petalSize = 96.dp,
                    )
                }
            }
        }
        try {
            repeat(3) { scene.render(System.nanoTime()).close() }
            val image = scene.readImage(System.nanoTime())
            ImageIO.write(image, "png", File(outDir, "petal-active.png"))
            var painted = 0
            var primaryPixels = 0
            for (y in 0 until image.height) {
                for (x in 0 until image.width) {
                    val pixel = image.getRGB(x, y)
                    if (alphaChannel(pixel) == 0) continue
                    painted++
                    if (sameRgb(pixel, primary)) primaryPixels++
                }
            }
            assertTrue(painted > 400, "花瓣应画出可观面积，painted=$painted")
            assertTrue(
                primaryPixels > painted / 2,
                "开启后花瓣应大面积填主题 primary，$primaryPixels/$painted",
            )
        } finally {
            scene.close()
        }
        // 待机态：圆形 + controlSurface，不允许出现 primary。
        val idle = ImageComposeScene(120, 120, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                val scheme = MaterialTheme.colorScheme
                SideEffect {
                    primary = scheme.primary.toArgb()
                    control = scheme.controlSurface.toArgb()
                }
                Box(Modifier.fillMaxSize()) {
                    LiveActivityPetal(
                        mode = PetalMode.Idle,
                        ongoing = false,
                        pressed = false,
                        focused = false,
                        petalSize = 96.dp,
                    )
                }
            }
        }
        try {
            repeat(3) { idle.render(System.nanoTime()).close() }
            val image = idle.readImage(System.nanoTime())
            ImageIO.write(image, "png", File(outDir, "petal-idle.png"))
            var painted = 0
            var primaryPixels = 0
            var controlPixels = 0
            for (y in 0 until image.height) {
                for (x in 0 until image.width) {
                    val pixel = image.getRGB(x, y)
                    if (alphaChannel(pixel) == 0) continue
                    painted++
                    if (sameRgb(pixel, primary)) primaryPixels++
                    if (sameRgb(pixel, control)) controlPixels++
                }
            }
            assertTrue(
                controlPixels > painted / 2,
                "待机花瓣应大面积填 controlSurface，$controlPixels/$painted",
            )
            assertTrue(primaryPixels == 0, "待机时不应出现主题主色，却命中 $primaryPixels 个像素")
        } finally {
            idle.close()
        }
    }

    private fun ImageComposeScene.readImage(time: Long): BufferedImage = render(time).use { image ->
        checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { ImageIO.read(it.bytes.inputStream()) }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }
}

private fun alphaChannel(value: Int): Int = (value ushr 24) and 0xFF
private fun sameRgb(a: Int, b: Int): Boolean =
    abs(((a ushr 16) and 0xFF) - ((b ushr 16) and 0xFF)) <= 8 &&
        abs(((a ushr 8) and 0xFF) - ((b ushr 8) and 0xFF)) <= 8 &&
        abs((a and 0xFF) - (b and 0xFF)) <= 8

/** 与 Compose `Color.copy(alpha).compositeOver(...)` 同一条 sRGB 分量混色公式（背景不透明）。 */
private fun blendOver(foreground: Int, alpha: Float, background: Int): Int {
    fun channel(shift: Int): Int =
        (((foreground ushr shift) and 0xFF) * alpha + ((background ushr shift) and 0xFF) * (1f - alpha))
            .toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}
