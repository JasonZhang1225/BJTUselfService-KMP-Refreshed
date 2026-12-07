package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import org.jetbrains.skia.EncodedImageFormat
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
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
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDateTime
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeNowSession
import team.bjtuss.bjtuselfservice.shared.presentation.course.CourseColorCategory
import team.bjtuss.bjtuselfservice.shared.presentation.course.tones

/**
 * 首页课程卡两处 UI 回归（2026-12-07 用户反馈）：
 * 1. 倒计时永远排成一行——用户截图里「还剩 1 小时 42 分」在窄卡上被折成了两行；
 * 2. 实时活动入口改成锚点卡右下角的饼干纸片（原来是左侧一条不说明用途的雷达胶囊），
 *    开启时填课程类别色、待机时是中性纸片，并带按压回弹。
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

    @Test fun countdownStaysOnOneLine() = SwingUtilities.invokeAndWait {
        // 08:08 上课中、09:50 下课 → 「还剩 1 小时 42 分」，正是被折行的那句。
        val now = LocalDateTime(2026, 12, 7, 8, 8)
        listOf(360 to "phone", 540 to "tablet").forEach { (width, label) ->
            val scene = ImageComposeScene(width, 520, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(false, false) {
                    Surface(Modifier.fillMaxSize()) {
                        HomeNowSection(listOf(ongoingSession()), now)
                    }
                }
            }
            try {
                repeat(4) { scene.render(System.nanoTime()).close() }
                val countdown = scene.textNode("还剩 1 小时 42 分")
                // 一行文字的框高约为字号的 1.2–1.4 倍；折行后必然超过两倍。
                val oneLine = countdown.size.height
                val bounds = countdown.boundsInRoot
                assertTrue(
                    bounds.height <= oneLine * 1.02f,
                    "$label 倒计时被折行：$bounds（单行框高 $oneLine）",
                )
                scene.readImage(System.nanoTime()).let { ImageIO.write(it, "png", File(outDir, "countdown-$label.png")) }
            } finally {
                scene.close()
            }
        }
    }

    /**
     * 详情层级（2026-12-07 用户反馈）：地点/教师两行原本与课名几乎同字号同色，
     * 整张卡平平一片。现在地点只留教室（教学楼、校区不再显示），教师与时间并入同一行
     * 小字，排在课名下方、字号更小。
     */
    @Test fun detailsCollapseToRoomOnlySmallerLine() = SwingUtilities.invokeAndWait {
        val now = LocalDateTime(2026, 12, 7, 7, 30)
        val scene = ImageComposeScene(360, 520, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                Surface(Modifier.fillMaxSize()) {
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
            val title = checkNotNull(textNodeOrNull("大学物理（A）II")) { "应显示课名" }
            val details = checkNotNull(textNodeOrNull("SX305 · 闫君 · 08:00–09:50")) {
                "教室、教师、时间应合成一行（coursePlace=海淀西校区,思源西楼,SX305 只留教室）"
            }
            assertTrue(
                nodes.none { node ->
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty()
                        .any { "思源西楼" in it.text || "海淀西校区" in it.text }
                },
                "不应再显示教学楼与校区",
            )
            assertTrue(
                details.boundsInRoot.top >= title.boundsInRoot.bottom - 1f,
                "详情行应排在课名下方：title=${title.boundsInRoot} details=${details.boundsInRoot}",
            )
            assertTrue(
                details.boundsInRoot.height < title.boundsInRoot.height * 0.75f,
                "详情行字号应明显小于课名：title=${title.boundsInRoot.height} details=${details.boundsInRoot.height}",
            )
            scene.readImage(System.nanoTime()).let { ImageIO.write(it, "png", File(outDir, "details-muted.png")) }
        } finally {
            scene.close()
        }
    }

    @Test fun activePaperFillsWithCategoryColor() = SwingUtilities.invokeAndWait {
        val accent = Color(0xFF000000 or CourseColorCategory.REQUIRED.tones.accent)
        val expected = accent.toArgb()
        listOf(false, true).forEach { active ->
            val scene = ImageComposeScene(120, 120, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
                PlatformAppTheme(false, false) {
                    CompositionLocalProvider(LocalDensity provides Density(1f)) {
                        Box(Modifier.fillMaxSize()) {
                            LiveActivityPaper(
                                active = active,
                                accent = accent,
                                pressed = false,
                                modifier = Modifier,
                                paperSize = 96.dp,
                            )
                        }
                    }
                }
            }
            try {
                repeat(3) { scene.render(System.nanoTime()).close() }
                val image = scene.readImage(System.nanoTime())
                ImageIO.write(image, "png", File(outDir, "paper-active-$active.png"))
                // 饼干轮廓有起伏，按整张图统计已画像素（不透明）里类别色占多少：
                // 开启时必须大面积填成类别色，待机时必须完全不是类别色。
                var painted = 0
                var categoryColored = 0
                for (y in 0 until image.height) {
                    for (x in 0 until image.width) {
                        val pixel = image.getRGB(x, y)
                        if (alphaChannel(pixel) == 0) continue
                        painted++
                        if (sameRgb(pixel, expected)) categoryColored++
                    }
                }
                assertTrue(painted > 400, "纸片应画出可观面积，painted=$painted")
                if (active) {
                    assertTrue(
                        categoryColored > painted / 2,
                        "开启后纸片应大面积填成课程类别色，$categoryColored/$painted",
                    )
                } else {
                    assertTrue(
                        categoryColored == 0,
                        "待机时不应出现类别色，却命中 $categoryColored 个像素",
                    )
                }
            } finally {
                scene.close()
            }
        }
    }

    private fun ImageComposeScene.readImage(time: Long): BufferedImage = render(time).use { image ->
        checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { ImageIO.read(it.bytes.inputStream()) }
    }

    /** 与卡片底色差异明显的像素：用来定位卡片里那块纸片。 */
    private fun isInk(pixel: Int, background: Int): Boolean =
        abs(((pixel ushr 16) and 0xFF) - ((background ushr 16) and 0xFF)) > 10 ||
            abs(((pixel ushr 8) and 0xFF) - ((background ushr 8) and 0xFF)) > 10 ||
            abs((pixel and 0xFF) - (background and 0xFF)) > 10

    private fun ImageComposeScene.textNode(text: String): SemanticsNode =
        nodes().first { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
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
private fun hex(value: Int): String = "0x" + value.toUInt().toString(16).padStart(8, '0')
