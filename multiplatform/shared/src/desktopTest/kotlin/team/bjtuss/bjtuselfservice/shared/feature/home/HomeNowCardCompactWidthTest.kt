package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeNowSession
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas

/**
 * 首页课程状态卡时间区窄屏回归（2026-12-09）：
 *
 * 375dp 屏扣掉首页 16dp×2 边距后卡片只有约 343dp，再减去左 20 / 右 12 内边距和右侧
 * 84dp 花瓣槽，时间区文本列仅约 227dp。修复前「10 小时 16 分」+「10:30–12:20」
 * 会把右列挤成“10:30–12…”。修复后窄屏收紧列间距到 12dp 并把数值降 1sp，
 * 402dp 屏幕（卡片约 370dp）保持 24dp 间距和 16sp 原尺寸。
 */
class HomeNowCardCompactWidthTest {
    private val date = LocalDate(2026, 12, 9)
    private val outDir = File("../.artifacts/home-now-compact").apply { mkdirs() }

    // 00:14 → 10:30 上课还有 10 小时 16 分，正文两条数值都用最宽组合。
    // 用例只验证布局宽度：start/end 固定让倒计时始终是「10 小时 16 分」这一最宽形态，
    // 与传入的上课时间范围不必对应同一场真实课程。
    private val now = LocalDateTime(2026, 12, 9, 0, 14)

    private fun session(timeRange: String) = HomeNowSession(
        course = Course(
            courseId = "大学物理（A）II",
            courseName = "大学物理（A）II",
            courseTeacher = "闫君",
            courseLocationIndex = 7,
            courseTime = "第13周",
            coursePlace = "海淀西校区,思源楼,SX305",
            isCurrentSemester = true,
        ),
        timeRange = timeRange,
        startMinutes = 10 * 60 + 30,
        endMinutes = 12 * 60 + 20,
        ongoing = false,
        isLab = false,
    )

    private data class Probe(
        val textRects: Map<String, Rect>,
        val density: Float,
        val intrinsicTight: Map<String, Float>,
        val intrinsicRegular: Map<String, Float>,
    ) {
        fun rect(text: String): Rect? = textRects[text]

        fun intrinsicTightDp(text: String): Float = intrinsicTight.getValue(text) / density
        fun intrinsicRegularDp(text: String): Float = intrinsicRegular.getValue(text) / density
        fun widthDp(rect: Rect): Float = rect.width / density
        fun heightDp(rect: Rect): Float = rect.height / density
    }

    private fun render(
        screenWidthDp: Int,
        timeRange: String,
        name: String,
        fontScale: Float = 1f,
        heightDp: Int = 260,
    ): Probe {
        val density = 2f
        val widthPx = (screenWidthDp * density).toInt()
        val heightPx = (heightDp * density).toInt()
        val texts = listOf("10 小时 16 分", timeRange)
        var tightWidths = emptyMap<String, Float>()
        var regularWidths = emptyMap<String, Float>()
        var textRects = emptyMap<String, Rect>()
        val scene = ImageComposeScene(
            width = widthPx,
            height = heightPx,
            density = Density(density, fontScale),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(useDarkTheme = false, dynamicColorEnabled = false) {
                val measurer: TextMeasurer = rememberTextMeasurer()
                val typography = MaterialTheme.typography
                SideEffect {
                    fun style(base: TextStyle, compact: Boolean): TextStyle = if (compact) {
                        base.copy(fontSize = 15.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum")
                    } else {
                        base.copy(fontFeatureSettings = "tnum")
                    }
                    tightWidths = texts.associateWith { text ->
                        val base = if (text == "10 小时 16 分") {
                            typography.titleMediumEmphasized
                        } else {
                            typography.titleMedium
                        }
                        measurer.measure(AnnotatedString(text), style(base, true)).size.width.toFloat()
                    }
                    regularWidths = texts.associateWith { text ->
                        val base = if (text == "10 小时 16 分") {
                            typography.titleMediumEmphasized
                        } else {
                            typography.titleMedium
                        }
                        measurer.measure(AnnotatedString(text), style(base, false)).size.width.toFloat()
                    }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.pageCanvas)
                        // 与 HomeScreen 紧凑端 contentPadding 一致的左右 16dp。
                        .padding(horizontal = 16.dp),
                ) {
                    HomeNowSection(listOf(session(timeRange)), now)
                }
            }
        }
        try {
            repeat(4) { scene.render(System.nanoTime()).close() }
            fun collect(node: SemanticsNode): List<SemanticsNode> =
                listOf(node) + node.children.flatMap(::collect)
            val nodes = scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
            // Rect 在 scene.close() 后会归零，先在场景存活时快照。
            textRects = nodes.mapNotNull { node ->
                val text = node.config.getOrNull(SemanticsProperties.Text).orEmpty()
                    .firstOrNull()?.text ?: return@mapNotNull null
                text to node.boundsInRoot
            }.toMap()
            scene.render(System.nanoTime()).use { image ->
                image.encodeToData(EncodedImageFormat.PNG)?.bytes?.let { bytes ->
                    File(outDir, "$name.png").writeBytes(bytes)
                }
            }
        } finally {
            scene.close()
        }
        return Probe(textRects, density, tightWidths, regularWidths)
    }

    @Test
    fun iPhoneSeWidestCombosRenderWithoutEllipsis() = SwingUtilities.invokeAndWait {
        listOf("10:30–12:20", "19:00–21:50").forEach { range ->
            val name = "se-375-" + range.replace(":", "").replace("–", "-")
            val probe = render(375, range, name)
            val countdown = checkNotNull(probe.rect("10 小时 16 分")) {
                "窄屏应显示倒计时「10 小时 16 分」（$range）"
            }
            val time = checkNotNull(probe.rect(range)) { "窄屏应显示上课时间 $range" }
            // 文字节点宽度达到紧凑字号下的完整文本宽度，说明没有触发省略号截断。
            assertTrue(
                probe.widthDp(time) + 0.5f >= probe.intrinsicTightDp(range),
                "窄屏 $range 被截断：节点 ${probe.widthDp(time)}dp < 文本 ${probe.intrinsicTightDp(range)}dp",
            )
            assertTrue(
                probe.widthDp(countdown) + 0.5f >= probe.intrinsicTightDp("10 小时 16 分"),
                "窄屏倒计时被截断：节点 ${probe.widthDp(countdown)}dp < 文本 ${probe.intrinsicTightDp("10 小时 16 分")}dp",
            )
            // 默认字号下两列各自单行，数值齐平。
            assertTrue(
                probe.heightDp(time) <= 22f,
                "窄屏 $range 应单行显示，实际高度 ${probe.heightDp(time)}dp",
            )
            assertTrue(
                probe.heightDp(countdown) <= 22f,
                "窄屏倒计时应单行显示，实际高度 ${probe.heightDp(countdown)}dp",
            )
            // 两列间距收紧到 12dp（原 24dp）。
            val actualGap = (time.left - countdown.right) / probe.density
            assertTrue(
                abs(actualGap - 12f) < 1.5f,
                "窄屏两列间距应为 12dp，实际 ${actualGap}dp",
            )
        }
    }

    /**
     * 极端系统大字体：单行注定放不下时，时间范围应换行完整显示。生产代码在连接号后
     * 插入零宽空格提供换行机会；语义文本保留完整数字，节点高度应变成两行。
     */
    @Test
    fun extremeLargeTextWrapsTimeRangeInsteadOfTruncating() = SwingUtilities.invokeAndWait {
        // 3× 字号下卡片本身很高；场景加高避免语义边界被窗口底边裁掉。
        val probe = render(375, "10:30–12:20", "se-375-3x-wrap", fontScale = 3f, heightDp = 1000)
        val displayed = "10:30–​12:20"
        val time = checkNotNull(probe.rect(displayed)) {
            "3× 字号下应完整渲染时间范围（含换行机会），实际：${probe.textRects.keys}"
        }
        assertTrue(
            probe.heightDp(time) > 70f,
            "3× 字号下时间范围应换行显示，实际高度 ${probe.heightDp(time)}dp（$time）",
        )
        assertTrue(
            probe.widthDp(time) <= 228f,
            "换行后时间范围不得横向越出文本列：${probe.widthDp(time)}dp",
        )
    }

    @Test
    fun regularWidthKeepsOriginalTypographyAndSpacing() = SwingUtilities.invokeAndWait {
        val probe = render(402, "10:30–12:20", "regular-402-1030-1220")
        val countdown = checkNotNull(probe.rect("10 小时 16 分")) { "常规屏应显示倒计时" }
        val time = checkNotNull(probe.rect("10:30–12:20")) { "常规屏应显示上课时间" }
        assertTrue(
            probe.widthDp(time) + 0.5f >= probe.intrinsicRegularDp("10:30–12:20"),
            "常规屏不应截断：节点 ${probe.widthDp(time)}dp < 文本 ${probe.intrinsicRegularDp("10:30–12:20")}dp",
        )
        assertTrue(
            probe.widthDp(time) > probe.intrinsicTightDp("10:30–12:20") + 1f,
            "常规屏应保持 16sp 原字号，而不是套用窄屏 15sp：节点 ${probe.widthDp(time)}dp " +
                "紧凑文本 ${probe.intrinsicTightDp("10:30–12:20")}dp",
        )
        val actualGap = (time.left - countdown.right) / probe.density
        assertTrue(
            abs(actualGap - 24f) < 1.5f,
            "常规屏两列间距应保持 24dp，实际 ${actualGap}dp",
        )
        assertTrue(
            probe.heightDp(time) <= 24f,
            "常规屏上课时间应单行，实际高度 ${probe.heightDp(time)}dp",
        )
    }
}
