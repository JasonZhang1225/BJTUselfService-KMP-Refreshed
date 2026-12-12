package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.feature.common.expressivePress
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface
import kotlin.random.Random

// ---------------------------------------------------------------------------
// 条件分桶
// ---------------------------------------------------------------------------

/**
 * 首页空闲文案的唯一分桶。URGENT_DDL 固定用于「48 小时内截止」卡片内嵌态，
 * 其余六桶按 [homeIdleBucket] 的优先级只命中一个。
 */
internal enum class HomeIdleBucket {
    URGENT_DDL,
    LATE_NIGHT,
    FRIDAY_FINISHED,
    FINISHED_HEAVY_DAY,
    FINISHED_TODAY,
    FREE_WEEKDAY,
    FREE_WEEKEND,
}

/**
 * 纯空态横幅的分桶判定（优先级从上到下，命中即返回）：
 *
 * 1. [HomeIdleBucket.LATE_NIGHT]：23:00–05:00。调用方只在 Hero 已进入空态时渲染纯空态，
 *    因此不会抢占凌晨有白天课程时的「即将上课」卡。
 * 2. [HomeIdleBucket.FRIDAY_FINISHED]：周五今日有课且已全部结束。
 * 3. [HomeIdleBucket.FINISHED_HEAVY_DAY]：非周五（含周末有课日）今日 ≥ 4 节且已全部结束。
 * 4. [HomeIdleBucket.FINISHED_TODAY]：非周五今日 1–3 节且已全部结束。
 * 5. [HomeIdleBucket.FREE_WEEKDAY]：周一至周五全天无课。
 * 6. [HomeIdleBucket.FREE_WEEKEND]：周六、周日全天无课。
 *
 * 仍有后续课程（Hero 该显示「即将上课」）时返回 null，绝不与课程状态卡抢位置。
 */
internal fun homeIdleBucket(
    date: LocalDate,
    minuteOfDay: Int,
    courseCount: Int,
    allCoursesEnded: Boolean,
    hasFollowUpCourses: Boolean = false,
): HomeIdleBucket? {
    if (hasFollowUpCourses) return null
    val hour = minuteOfDay / 60
    if (hour >= 23 || hour < 5) return HomeIdleBucket.LATE_NIGHT
    val friday = date.dayOfWeek.isoDayNumber == 5
    val weekend = date.dayOfWeek.isoDayNumber >= 6
    return when {
        friday && courseCount >= 1 && allCoursesEnded -> HomeIdleBucket.FRIDAY_FINISHED
        courseCount >= 4 && allCoursesEnded -> HomeIdleBucket.FINISHED_HEAVY_DAY
        courseCount in 1..3 && allCoursesEnded -> HomeIdleBucket.FINISHED_TODAY
        courseCount == 0 -> if (weekend) HomeIdleBucket.FREE_WEEKEND else HomeIdleBucket.FREE_WEEKDAY
        else -> null
    }
}

/** 副行的课表事实文案。与主行分开，刷新时只静默更新数字/事实，不换句。 */
internal fun homeIdleFactLine(bucket: HomeIdleBucket, courseCount: Int): String = when (bucket) {
    HomeIdleBucket.LATE_NIGHT -> "夜深了，早点休息吧，今天没课了"
    HomeIdleBucket.FRIDAY_FINISHED -> "本周课程已全部结束（今日 $courseCount 节）"
    HomeIdleBucket.FINISHED_HEAVY_DAY,
    HomeIdleBucket.FINISHED_TODAY -> "今日 $courseCount 节课已全部结束"
    HomeIdleBucket.FREE_WEEKDAY -> "今天全天无课"
    HomeIdleBucket.FREE_WEEKEND -> "周末全天无课"
    HomeIdleBucket.URGENT_DDL -> "点小花换一句"
}

/**
 * 一张卡片/横幅需要的全部文案上下文：分桶、跨天键、当前数字与副行事实。
 * [day] 变化视为跨天，必须换句；[courseCount]/[ddlCount] 变化只静默更新占位符。
 */
@Immutable
internal data class HomeIdleScene(
    val bucket: HomeIdleBucket,
    val day: LocalDate,
    val courseCount: Int,
    val ddlCount: Int,
    val secondaryText: String,
    /**
     * 关闭「小花会说台词」时唯一显示的事实主行。
     * 与 [secondaryText] 分开：开启时副行可以降级成「点小花换一句」，关闭时仍要保留事实。
     */
    val factText: String = secondaryText,
)

/** 「48 小时内截止」卡片：固定 URGENT_DDL；有后续课程时副行降级为「点小花换一句」。 */
internal fun homeIdleSceneForDeadline(
    day: LocalDate,
    courseCount: Int,
    ddlCount: Int,
    factBucket: HomeIdleBucket?,
    hasFollowUpCourses: Boolean,
): HomeIdleScene = HomeIdleScene(
    bucket = HomeIdleBucket.URGENT_DDL,
    day = day,
    courseCount = courseCount,
    ddlCount = ddlCount,
    secondaryText = if (hasFollowUpCourses || factBucket == null) {
        "点小花换一句"
    } else {
        homeIdleFactLine(factBucket, courseCount)
    },
    factText = factBucket?.let { homeIdleFactLine(it, courseCount) }
        ?: "48 小时内还有 $ddlCount 项待完成",
)

/** 纯空态横幅：按 [homeIdleBucket] 唯一分桶，无匹配时不渲染（例如课表时间尚未确认）。 */
internal fun homeIdleSceneForEmpty(
    date: LocalDate,
    minuteOfDay: Int,
    courseCount: Int,
    allCoursesEnded: Boolean,
    ddlCount: Int = 0,
): HomeIdleScene? {
    val bucket = homeIdleBucket(date, minuteOfDay, courseCount, allCoursesEnded) ?: return null
    return HomeIdleScene(
        bucket = bucket,
        day = date,
        courseCount = courseCount,
        ddlCount = ddlCount,
        secondaryText = homeIdleFactLine(bucket, courseCount),
        factText = homeIdleFactLine(bucket, courseCount),
    )
}

// ---------------------------------------------------------------------------
// 文案池
// ---------------------------------------------------------------------------

internal object HomeIdleQuotePools {
    val urgentDdl: List<String> = listOf(
        "覆水不能再收回，DDL 可别忘了交",
        "先别急着干这杯，还有 {ddlCount} 项作业盯着你",
        "往事决不后悔，前提是按时交作业",
        "抬起头学会坚强，先把这 {ddlCount} 个 DDL 秒了",
        "雨下得凶，{ddlCount} 项作业也得按时交",
        "先把这 {ddlCount} 项清掉，好风就会来",
        "让开一下，让我先交这 {ddlCount} 项",
        "话谢过，路借过，{ddlCount} 项我先交",
        "潇洒不是不怕，是按时交作业",
        "权衡利弊后，{ddlCount} 项仍要按时交",
        "提点的话我懂，这 {ddlCount} 项我不想装",
        "莫听穿林打叶声，{ddlCount} 项任平生",
        "用尽全力的你，先清 {ddlCount} 个 DDL",
    )

    val lateNight: List<String> = listOf(
        "昨日一去不复回，哦吔吔",
        "人生几十年，总会有熬夜来陪（别）",
        "我信雨下得凶，也信过了雨总有好风",
        "雨下得凶也没关系，明早接着踏上旅途",
        "我信没有比向前更美的姿态",
        "当披上月光，走夜晚",
        "少年扬起脸庞，去见他的月亮",
        "话谢过，路借过，你是你，我是我",
        "黑暗中一根火柴，也能烧出光明",
        "莫听穿林打叶声，一蓑烟雨任平生",
        "六百年一粟，沧海一梦",
    )

    val fridayFinished: List<String> = listOf(
        "潇潇洒洒赴会，今宵多欢畅 哦吔",
        "快把酒满上！周五收工，今不醉不归",
        "大声歌唱，好朋友，周末来啦",
        "啊 唔 哇哦 哇哦，周五下课啦 吔咦 呀",
        "乘风破浪从周五开始，周末好风",
        "让我大醉一场，周五收工",
        "背闲诗两三章，赴周末",
        "周五下课，披上月光走夜晚",
        "少年扬起脸庞，周末去见月亮",
        "海上~一阵风吹起，周末见",
        "再无解也有生机，周五收工",
    )

    val finishedHeavyDay: List<String> = listOf(
        "连上 {count} 节居然活下来了，快把酒满上",
        "人生几十年，总会有 {count} 节满课来陪",
        "上完 {count} 节，让我抬起头学会了坚强",
        "昨日一去不复回，{count} 节课终于熬完啦 哦吔",
        "连上 {count} 节，我信我照样翻过山",
        "熬完 {count} 节，好风吹一个痛快",
        "{count} 节课算什么，白衣过泥潭",
        "破碎几次心脏，换来 {count} 节课真相",
        "熬完 {count} 节，让我大醉一场",
        "是奔跑中袭来的风雨，{count} 节都扛过了",
        "熬完 {count} 节，最无畏的是你",
        "{count} 节满课，总有一线生机",
    )

    val finishedToday: List<String> = listOf(
        "昨日一去不复回，今日下课 哦吔",
        "开心比什么都贵，今天没有后续课了",
        "往事不必再理会，今晚干了这杯",
        "过了雨，总有好风，今天课上完了",
        "今日下课，话谢过，路借过",
        "下课啦，让开一下，我去见月亮",
        "少年扬起脸庞，下课去见月亮",
        "光亮你自己，今天课上完了",
        "无论目的，今天最无畏的是你",
        "不问宿命，下课只管向前干饭",
    )

    val freeWeekday: List<String> = listOf(
        "桃花谢了有玫瑰，今天一节课都没 哦吔",
        "开心比什么都贵",
        "啊 唔 哇哦 哇哦，今天全天没课 吔咦 吔",
        "全天无课！快把快乐满上",
        "往事决不后悔，今天放空最珍贵",
        "窗外的天气 就像是 你多变的表情",
        "全天无课，徒手摘星辰，从无到有",
        "世人寻黄金乡，我找月亮",
        "白衣过泥潭，今天没课也不染",
        "你是你，我是我，今天全天没课",
        "今天无课，去泥潭捞月光",
        "知心有所爱，今天不更改",
        "海上风起，今天无课也发光",
        "最渺小最无畏的，是放空的你",
    )

    val freeWeekend: List<String> = listOf(
        "今天我们来相会 哦吔，周末快乐",
        "潇潇洒洒赴会，周末凡事别放心上",
        "开心比什么都贵，周末彻底躺平",
        "周末好风来，翻过山去看海",
        "周末无课，跨海行船，不胜不还",
        "周末了，让开一下，让我大醉一场",
        "周末穿白衣裳，过疯人巷",
        "周末不寻黄金乡，我找月亮",
        "季风带走沙粒，周末带走疲惫",
        "六百年一粟，沧海一梦",
    )

    fun forBucket(bucket: HomeIdleBucket): List<String> = when (bucket) {
        HomeIdleBucket.URGENT_DDL -> urgentDdl
        HomeIdleBucket.LATE_NIGHT -> lateNight
        HomeIdleBucket.FRIDAY_FINISHED -> fridayFinished
        HomeIdleBucket.FINISHED_HEAVY_DAY -> finishedHeavyDay
        HomeIdleBucket.FINISHED_TODAY -> finishedToday
        HomeIdleBucket.FREE_WEEKDAY -> freeWeekday
        HomeIdleBucket.FREE_WEEKEND -> freeWeekend
    }

    /** 内置词库永远作为最终离线兜底；按桶粒度使用。 */
    fun all(): Map<HomeIdleBucket, List<String>> =
        HomeIdleBucket.entries.associateWith(::forBucket)
}

/** 占位符替换：句子在选中时确定，刷新数字时只重渲染，不换句。 */
internal fun renderHomeIdleQuote(template: String, courseCount: Int, ddlCount: Int): String =
    template.replace("{count}", courseCount.toString()).replace("{ddlCount}", ddlCount.toString())

// ---------------------------------------------------------------------------
// 洗牌队列与会话级状态
// ---------------------------------------------------------------------------

/**
 * 单个分桶的洗牌队列：首次进入打乱全部句子；整组看完后重新洗牌，
 * 并保证新一轮首句不等于上一轮末句，避免短时间反复撞句。
 */
internal class HomeIdleQuoteBag(
    private val templates: List<String>,
    private val random: Random = Random.Default,
) {
    init {
        require(templates.isNotEmpty()) { "quote bag requires at least one template" }
    }

    private var order: List<Int> = emptyList()
    private var cursor = 0
    private var lastIndex = -1

    fun nextTemplate(): String {
        if (cursor >= order.size) reshuffle()
        val index = order[cursor++]
        lastIndex = index
        return templates[index]
    }

    private fun reshuffle() {
        val indices = templates.indices.shuffled(random).toMutableList()
        if (templates.size > 1 && indices.first() == lastIndex) {
            val swapAt = indices.indexOfFirst { it != lastIndex }
            if (swapAt > 0) {
                val first = indices[0]
                indices[0] = indices[swapAt]
                indices[swapAt] = first
            }
        }
        order = indices
        cursor = 0
    }
}

/**
 * 会话级首页空闲文案状态（持有者为 [HomeScreenModel]）。
 *
 * 各桶的洗牌队列与游标都留在这里，切换底部 Tab、滚动重建或页面局部 remember
 * 被清理时都不会跳句。刷新/分钟时钟只调用 [settle]：分桶与日期未变化时沿用当前句，
 * 仅静默更新 `{count}` / `{ddlCount}` 与副行事实。
 */
internal class HomeIdleQuoteDeck(
    private val random: Random = Random.Default,
    private val pools: () -> Map<HomeIdleBucket, List<String>> = { HomeIdleQuotePools.all() },
    private val sourcesRevision: () -> Int = { 0 },
    private val sourceModeKey: () -> String = { "" },
) {
    private val bags = mutableMapOf<HomeIdleBucket, HomeIdleQuoteBag>()
    private var bucket: HomeIdleBucket? = null
    private var day: LocalDate? = null
    private var template: String = ""
    private var lastSourcesRevision = sourcesRevision()
    private var lastSourceModeKey = sourceModeKey()

    internal fun currentSourceModeKey(): String = sourceModeKey()

    /**
     * 冷启动、主动切换来源模式（自定义 AI ↔ 官方语料库）、分桶变化或跨天时取新句；
     * 后台静默热更新（仅 sourcesRevision 变化）时保持当前句不闪跳，下次点按或切桶生效。
     */
    fun settle(scene: HomeIdleScene): String {
        val currentMode = sourceModeKey()
        val modeChanged = currentMode != lastSourceModeKey
        if (modeChanged) {
            lastSourceModeKey = currentMode
            bags.clear()
            lastSourcesRevision = sourcesRevision()
        }
        if (modeChanged || bucket != scene.bucket || day != scene.day || template.isEmpty()) {
            bucket = scene.bucket
            day = scene.day
            template = bagFor(scene.bucket).nextTemplate()
        }
        return render(template, scene.courseCount, scene.ddlCount)
    }

    /** 用户点按小花/文案：顺次取下一条，不因同桶刷新而跳句。 */
    fun advance(scene: HomeIdleScene): String {
        if (sourceModeKey() != lastSourceModeKey || bucket != scene.bucket || day != scene.day) {
            return settle(scene)
        }
        template = bagFor(scene.bucket).nextTemplate()
        return render(template, scene.courseCount, scene.ddlCount)
    }

    internal fun currentTemplate(): String = template

    private fun bagFor(bucket: HomeIdleBucket): HomeIdleQuoteBag {
        // 远端/BYOK 缓存到达后只重建后续选择的队列；当前句保留，避免首页突然跳句。
        val revision = sourcesRevision()
        if (revision != lastSourcesRevision) {
            bags.clear()
            lastSourcesRevision = revision
        }
        return bags.getOrPut(bucket) {
            val templates = pools()[bucket].orEmpty().ifEmpty { HomeIdleQuotePools.forBucket(bucket) }
            HomeIdleQuoteBag(templates, random)
        }
    }

    private fun render(template: String, courseCount: Int, ddlCount: Int): String =
        renderHomeIdleQuote(template, courseCount, ddlCount)
}

/**
 * 组合层的小型文案控制器：初值从会话级绳结（[HomeIdleQuoteDeck]）取，
 * 页面重建时 `remember` 会再次从同一份队列游标恢复同一句。
 */
@Stable
internal class HomeIdleQuoteController internal constructor(
    private val deck: HomeIdleQuoteDeck,
    private val scene: HomeIdleScene,
) {
    /**
     * 只把「选中的句子模板」当作动画键：同桶刷新时模板不变，数字直接更新，
     * 不会触发整句淡入淡出；换句/换桶/跨天才切换模板并播放轻量淡变。
     */
    var template by mutableStateOf(run {
        deck.settle(scene)
        deck.currentTemplate()
    })
        private set

    fun advance() {
        deck.advance(scene)
        template = deck.currentTemplate()
    }
}

@Composable
internal fun rememberHomeIdleQuote(
    deck: HomeIdleQuoteDeck,
    scene: HomeIdleScene,
): HomeIdleQuoteController = remember(
    deck,
    deck.currentSourceModeKey(),
    scene.bucket,
    scene.day,
    scene.courseCount,
    scene.ddlCount,
) {
    HomeIdleQuoteController(deck, scene)
}

// ---------------------------------------------------------------------------
// 两种首页形态的文案 UI
// ---------------------------------------------------------------------------

/**
 * 形态 B：纯空态横幅。整行可点；小花只有 34–38.dp 的视觉体量，
 * 点击整行与点小花一样触发加速旋转、变形与换句。
 */
@Composable
internal fun HomeIdleEmptyBanner(
    scene: HomeIdleScene,
    deck: HomeIdleQuoteDeck,
    modifier: Modifier = Modifier,
    quotesEnabled: Boolean = true,
) {
    val quote = rememberHomeIdleQuote(deck, scene)
    var tapSignal by remember { mutableIntStateOf(0) }
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(20.dp)
    val text = homeIdleText(scene, quotesEnabled, quote.template)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = ExpressiveSpacing.touchTarget)
            .clip(shape)
            .clickable(interaction, indication = null, role = Role.Button) {
                tapSignal++
                if (quotesEnabled) quote.advance()
            }
            .expressivePress(interaction, shape, ExpressivePressSize.ROW)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MorphingFlower(bucket = scene.bucket, size = 38.dp, tapSignal = tapSignal)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            HomeIdleAnimatedQuote(
                template = text.main,
                courseCount = scene.courseCount,
                ddlCount = scene.ddlCount,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
            )
            text.secondary?.let { secondary ->
                Text(
                    secondary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 形态 A 的顶部色块内嵌文案框：主行催交文案 + 副行课表事实。
 * 点击只换句，不触发卡片下方列表项或「查看作业」。
 */
@Composable
internal fun HomeIdleQuoteBox(
    quoteTemplate: String,
    courseCount: Int,
    ddlCount: Int,
    secondaryText: String,
    hero: Boolean,
    headerColor: Color,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    factText: String = secondaryText,
    quotesEnabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val darkHeader = headerColor.luminance() < 0.18f
    val boxColor = if (hero) {
        colors.onPrimaryContainer.copy(alpha = if (darkHeader) 0.12f else 0.07f)
    } else {
        colors.nestedSurface
    }
    val mainColor = if (hero) colors.onPrimaryContainer else colors.onSurface
    val secondaryColor = if (hero) {
        colors.onPrimaryContainer.copy(alpha = 0.72f)
    } else {
        colors.onSurfaceVariant
    }
    val shape = RoundedCornerShape(13.dp)
    val interaction = remember { MutableInteractionSource() }
    val text = homeIdleText(quotesEnabled, quoteTemplate, secondaryText, factText)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onTap)
            .expressivePress(interaction, shape, ExpressivePressSize.ROW, ink = mainColor)
            .background(boxColor, shape)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        HomeIdleAnimatedQuote(
            template = text.main,
            courseCount = courseCount,
            ddlCount = ddlCount,
            style = MaterialTheme.typography.bodyMedium,
            color = mainColor,
            fontWeight = FontWeight.Medium,
        )
        text.secondary?.let { secondary ->
            Text(
                secondary,
                style = MaterialTheme.typography.bodySmall,
                color = secondaryColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 形态 A 右侧的小花按钮：视觉 46–52.dp，触区 56.dp，不画水波纹。 */
@Composable
internal fun HomeDeadlineFlowerButton(
    bucket: HomeIdleBucket,
    tapSignal: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    switchQuotes: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(56.dp)
            .clip(CircleShape)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .expressivePress(interaction, CircleShape, ExpressivePressSize.CHROME)
            .semantics { contentDescription = if (switchQuotes) "点小花换一句" else "点小花转一转" },
        contentAlignment = Alignment.Center,
    ) {
        MorphingFlower(bucket = bucket, size = size, tapSignal = tapSignal)
    }
}

/**
 * 主行采用单行自适应字号：默认 15.sp，超出容器就按 0.25.sp 步进缩小，
 * 最低 11.5.sp；到下限仍放不下（只在极端系统超大字体下发生）才省略号兜底。
 *
 * 自适应用原生 [TextAutoSize.StepBased] 在排版阶段同步算好，不做 `onTextLayout`
 * 事后回写，因此点按换句不会出现「先大后小」的一帧。
 * 容器高度固定为默认字号的行高并垂直居中，短句和长句切换时卡片高度零跳变。
 */
@Composable
private fun HomeIdleAnimatedQuote(
    template: String,
    courseCount: Int,
    ddlCount: Int,
    style: TextStyle,
    color: Color,
    fontWeight: FontWeight,
) {
    val reduceMotion = LocalReduceMotion.current
    val duration = if (reduceMotion) 120 else 200
    val density = LocalDensity.current
    // 固定行高随系统字体缩放一起变化，但同一字号区间内绝不随句子长短或缩字结果变化。
    val fixedLineHeight = remember(density) {
        with(density) { HomeIdleQuoteLineHeight.toDp() }
    }
    AnimatedContent(
        targetState = template,
        modifier = Modifier.fillMaxWidth().height(fixedLineHeight),
        contentAlignment = Alignment.CenterStart,
        transitionSpec = { fadeIn(tween(duration)) togetherWith fadeOut(tween(duration)) },
        label = "home-idle-quote",
    ) { current ->
        Text(
            text = renderHomeIdleQuote(current, courseCount = courseCount, ddlCount = ddlCount),
            modifier = Modifier.fillMaxWidth(),
            style = style.copy(lineHeight = HomeIdleQuoteLineHeight),
            color = color,
            fontWeight = fontWeight,
            autoSize = TextAutoSize.StepBased(
                minFontSize = HomeIdleQuoteMinFontSize,
                maxFontSize = HomeIdleQuoteMaxFontSize,
                stepSize = HomeIdleQuoteFontStep,
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val HomeIdleQuoteMaxFontSize = 15.sp
private val HomeIdleQuoteMinFontSize = 11.5.sp
private val HomeIdleQuoteFontStep = 0.25.sp

/** 主行固定行高：与默认字号同一层级，短句与缩字后的长句都占同样高度。 */
private val HomeIdleQuoteLineHeight = HomeIdleQuoteMaxFontSize * 1.5f
