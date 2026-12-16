package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDateTime
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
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
 * 3. 花瓣按钮三态填色与轮廓：实时活动开启 = 主题 primary 花瓣（Cookie9Sided）、关闭 = 中性
 *    controlSurface 正圆，不再填课程类别色（类别色收敛进「必修」胶囊）。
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
            assertScallopedCookieContour(image, "Active")
        } finally {
            scene.close()
        }
        // 待机态：保持原本的圆形 + controlSurface，不允许出现 primary。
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
            assertCircleContour(image, "Idle")
        } finally {
            idle.close()
        }
    }

    /**
     * 开启态点击脉冲仅作用于底层异形花瓣，中心铃铛图标保持水平正向；
     * 待机正圆态点击台词保持安静；LocalReduceMotion = true 时静止。
     */
    @Test fun spinImpulseRotatesOnlyPetalLayerAndRespectsReduceMotion() = SwingUtilities.invokeAndWait {
        var spinSignal by mutableIntStateOf(0)
        var reduceMotion by mutableIntStateOf(0)
        var modeOrdinal by mutableIntStateOf(PetalMode.Active.ordinal)
        var activeInkArgb = 0
        val scene = ImageComposeScene(120, 120, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                val scheme = MaterialTheme.colorScheme
                SideEffect { activeInkArgb = scheme.onPrimary.toArgb() }
                CompositionLocalProvider(LocalReduceMotion provides (reduceMotion != 0)) {
                    Box(Modifier.fillMaxSize()) {
                        LiveActivityPetal(
                            mode = PetalMode.entries[modeOrdinal],
                            ongoing = false,
                            pressed = false,
                            focused = false,
                            petalSize = 96.dp,
                            spinSignal = spinSignal,
                        )
                    }
                }
            }
        }
        try {
            var timeNanos = 1_000_000_000L
            // 等待 450ms morph 完成稳定后开始比对旋转。
            repeat(35) {
                scene.render(timeNanos).close()
                timeNanos += 16_000_000L
            }
            val before = scene.readImage(timeNanos)
            spinSignal++
            repeat(12) {
                timeNanos += 16_000_000L
                scene.render(timeNanos).close()
            }
            val during = scene.readImage(timeNanos)
            var outerChanged = 0
            var centerIconChanged = 0
            val cx = 48.0
            val cy = 48.0
            for (y in 0 until before.height) {
                for (x in 0 until before.width) {
                    val dist = hypot(x - cx, y - cy)
                    val a = before.getRGB(x, y)
                    val b = during.getRGB(x, y)
                    if (dist >= 36.0 && a != b) outerChanged++
                    if (dist <= 15.0 && (sameRgb(a, activeInkArgb) || sameRgb(b, activeInkArgb)) && a != b) {
                        centerIconChanged++
                    }
                }
            }
            assertTrue(outerChanged > 80, "开启态脉冲期间外围花瓣轮廓应转动，差异像素=$outerChanged")
            assertEquals(0, centerIconChanged, "中心铃铛图标不得跟随花瓣旋转，差异像素=$centerIconChanged")

            // 待机正圆态：点击台词时前景保持安静不旋转。
            modeOrdinal = PetalMode.Idle.ordinal
            repeat(35) {
                timeNanos += 16_000_000L
                scene.render(timeNanos).close()
            }
            val idleBefore = scene.readImage(timeNanos)
            spinSignal++
            repeat(10) {
                timeNanos += 16_000_000L
                scene.render(timeNanos).close()
            }
            val idleAfter = scene.readImage(timeNanos)
            var idleDiff = 0
            for (y in 0 until idleBefore.height) {
                for (x in 0 until idleBefore.width) {
                    if (idleBefore.getRGB(x, y) != idleAfter.getRGB(x, y)) idleDiff++
                }
            }
            assertEquals(0, idleDiff, "待机正圆态点击台词时前景应保持安静")

            // 开启系统减少动态效果后，切回 Active 递增 spinSignal 也完全静止。
            modeOrdinal = PetalMode.Active.ordinal
            reduceMotion = 1
            timeNanos += 16_000_000L
            scene.render(timeNanos).close()
            val reducedBefore = scene.readImage(timeNanos)
            spinSignal++
            repeat(10) {
                timeNanos += 16_000_000L
                scene.render(timeNanos).close()
            }
            val reducedAfter = scene.readImage(timeNanos)
            var reducedDiff = 0
            for (y in 0 until reducedBefore.height) {
                for (x in 0 until reducedBefore.width) {
                    if (reducedBefore.getRGB(x, y) != reducedAfter.getRGB(x, y)) reducedDiff++
                }
            }
            assertEquals(0, reducedDiff, "LocalReduceMotion 下点击台词不应产生旋转变化")
        } finally {
            scene.close()
        }
    }

    private fun radialModulation(image: BufferedImage): Triple<Double, Double, Double> {
        val cx = 48.0
        val cy = 48.0
        val radii = (0 until 72).map { step ->
            val theta = 2.0 * PI * step / 72.0
            val dx = cos(theta)
            val dy = sin(theta)
            var maxR = 0.0
            for (r in 20..56) {
                val x = (cx + dx * r).roundToInt()
                val y = (cy + dy * r).roundToInt()
                if (x in 0 until image.width && y in 0 until image.height && alphaChannel(image.getRGB(x, y)) > 128) {
                    maxR = r.toDouble()
                }
            }
            maxR
        }
        val minR = radii.min()
        val maxR = radii.max()
        return Triple(minR, maxR, (maxR - minR) / maxR)
    }

    /** 采样 72 个方位角的最远不透明像素半径：Cookie9Sided 具有明显花瓣凹凸。 */
    private fun assertScallopedCookieContour(image: BufferedImage, label: String) {
        val (minR, maxR, modulation) = radialModulation(image)
        assertTrue(
            modulation >= 0.08,
            "$label 态花瓣外轮廓应呈多瓣凹凸异形而非圆形：minR=$minR, maxR=$maxR, modulation=$modulation",
        )
    }

    /** 待机态为正圆轮廓：各方位角外半径波动接近 0。 */
    private fun assertCircleContour(image: BufferedImage, label: String) {
        val (minR, maxR, modulation) = radialModulation(image)
        assertTrue(
            modulation <= 0.05,
            "$label 态应保持正圆轮廓：minR=$minR, maxR=$maxR, modulation=$modulation",
        )
    }

    /**
     * 焦点环几何回归（2026-12-08 用户截图里的「巨型粗蓝弧」）：
     * 花瓣焦点环曾经把 2.dp 描边交给 `scale(边长)` 的画布，实际线宽被放大到约 132px，
     * 溢出到卡片外被上下裁成两条大蓝弧。修好后焦点环着色范围必须与花瓣本体同量级，
     * 且不超出 84.dp 的点击槽位。
     */
    @Test fun petalFocusRingStaysInsideThePetal() = SwingUtilities.invokeAndWait {
        fun paintedBounds(focused: Boolean): IntArray {
            val scene = ImageComposeScene(160, 160, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(false, false) {
                    Box(Modifier.fillMaxSize()) {
                        LiveActivityPetal(
                            mode = PetalMode.Decorative,
                            ongoing = true,
                            pressed = false,
                            focused = focused,
                            petalSize = 72.dp,
                            progress = 0.5f,
                        )
                    }
                }
            }
            try {
                repeat(3) { scene.render(System.nanoTime()).close() }
                val image = scene.readImage(System.nanoTime())
                ImageIO.write(image, "png", File(outDir, if (focused) "petal-focus-ring.png" else "petal-plain.png"))
                var left = Int.MAX_VALUE
                var top = Int.MAX_VALUE
                var right = -1
                var bottom = -1
                for (y in 0 until image.height) {
                    for (x in 0 until image.width) {
                        if (alphaChannel(image.getRGB(x, y)) == 0) continue
                        left = minOf(left, x); top = minOf(top, y)
                        right = maxOf(right, x); bottom = maxOf(bottom, y)
                    }
                }
                return intArrayOf(left, top, right, bottom)
            } finally {
                scene.close()
            }
        }
        val plain = paintedBounds(false)
        val ringed = paintedBounds(true)
        val plainW = plain[2] - plain[0]
        val plainH = plain[3] - plain[1]
        val ringW = ringed[2] - ringed[0]
        val ringH = ringed[3] - ringed[1]
        // 72.dp 花瓣在 1x 下约 72px；旧实现在 focused 时画到 133px 宽。
        assertTrue(plainW in 60..80, "花瓣本体应约 72px 宽，实际 $plainW")
        assertTrue(ringW <= plainW + 4, "焦点环不得把着色范围撑大：本体 $plainW，带环 $ringW")
        assertTrue(ringH <= plainH + 4, "焦点环不得把着色范围撑大：本体 $plainH，带环 $ringH")
        assertTrue(ringed.all { it in 0..160 }, "焦点环不得超出画布：${ringed.toList()}")
    }

    /**
     * 宽屏「1 节正在上课 + 1 节 15 分钟后开始」：两张卡并排、课中在前，
     * 第二张的课前消耗环与第一张的课中累积环形成节奏对比；背景图形按合并卡序错落
     * （第一张右上波浪、第二张右下四叶草）。
     */
    @Test fun ongoingPlusImminentUpcomingRendersSideBySide() = SwingUtilities.invokeAndWait {
        val now = LocalDateTime(2026, 12, 8, 16, 5)
        val ongoing = ongoingSession().copy(
            timeRange = "13:00–16:20",
            startMinutes = 13 * 60,
            endMinutes = 16 * 60 + 20,
        )
        val imminent = ongoingSession().copy(
            course = Course(
                courseId = "面向对象程序设计（C++）",
                courseName = "面向对象程序设计（C++）",
                courseTeacher = "董兴业",
                courseLocationIndex = 15,
                courseTime = "第13周",
                coursePlace = "海淀西校区,逸夫教学楼,YF207",
                isCurrentSemester = true,
            ),
            timeRange = "16:20–18:10",
            startMinutes = 16 * 60 + 20,
            endMinutes = 18 * 60 + 10,
            ongoing = false,
        )
        val scene = ImageComposeScene(1180, 420, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                Box(Modifier.fillMaxSize()) {
                    HomeNowSection(listOf(ongoing, imminent), now)
                }
            }
        }
        try {
            val t0 = System.nanoTime()
            repeat(4) { frame -> scene.render(t0 + frame * 600_000_000L).close() }
            val nodes = scene.nodes()
            fun titleX(text: String): Float = checkNotNull(
                nodes.firstOrNull { node ->
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
                },
            ) { "缺少课名 $text" }.boundsInRoot.left
            assertTrue(titleX("大学物理（A）II") < 500f, "进行中卡片应在左列")
            assertTrue(titleX("面向对象程序设计（C++）") > 500f, "15 分钟后开始的卡片应并排到右列")
            val texts = nodes.flatMap { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            }
            assertTrue("正在上课" in texts && "即将上课" in texts, "两张卡状态行应同时存在：$texts")
            assertTrue("15 分钟" in texts, "第二张卡倒计时应为 15 分钟：$texts")
            ImageIO.write(
                scene.readImage(t0 + 3 * 600_000_000L),
                "png",
                File(outDir, "ongoing-plus-imminent-wide.png"),
            )
            // 「即将上课」的背景大花瓣必须持续缓慢旋转（2026-12-08 用户要求的时间流动感）：
            // 相隔 1.5 秒的两帧里，右列背景花瓣的覆盖区域必须发生变化。
            val frameA = scene.readImage(t0 + 3 * 600_000_000L)
            val frameB = scene.readImage(t0 + 4_500_000_000L)
            var changed = 0
            for (y in 0 until frameA.height) {
                for (x in 590 until frameA.width) {
                    if (frameA.getRGB(x, y) != frameB.getRGB(x, y)) changed++
                }
            }
            assertTrue(changed > 200, "待开始卡片的背景花瓣应在旋转，两帧差异像素仅 $changed")
            ImageIO.write(frameB, "png", File(outDir, "ongoing-plus-imminent-wide-t15.png"))
        } finally {
            scene.close()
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
