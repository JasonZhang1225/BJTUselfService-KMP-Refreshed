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
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeNowSession
import team.bjtuss.bjtuselfservice.shared.domain.home.countdownMinutes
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
 * 其余桶按 [homeIdleBucket] 与课程卡分档只命中一个。
 */
internal enum class HomeIdleBucket {
    URGENT_DDL,
    LATE_NIGHT,
    FRIDAY_FINISHED,
    FINISHED_HEAVY_DAY,
    FINISHED_TODAY,
    FREE_WEEKDAY,
    FREE_WEEKEND,
    IN_CLASS,
    UPCOMING_SOON,
    UPCOMING_LATER,
}

/** 距开课 ≤ 60 分钟视为「即将上课」，超过 60 分钟视为「稍后有课」。 */
internal const val HOME_UPCOMING_SOON_MINUTES: Int = 60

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
    HomeIdleBucket.IN_CLASS -> "正在上课中"
    HomeIdleBucket.UPCOMING_SOON -> "马上要去上课"
    HomeIdleBucket.UPCOMING_LATER -> "今天稍后还有课"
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

/** 首页唯一小花宿主的确定性优先级：课程卡 / 48h 截止卡 / 纯空态横幅。 */
internal enum class HomeFlowerHost { CLASS_CARD, DEADLINE_CARD, EMPTY_BANNER }

/**
 * 同屏唯一宿主仲裁结果。只允许一个宿主为 true，避免双花与双台词框打架。
 */
internal data class HomeFlowerArbitration(
    val host: HomeFlowerHost,
    val bucket: HomeIdleBucket?,
    val showOnClassCard: Boolean,
    val showOnDeadlineCard: Boolean,
    val showOnEmptyBanner: Boolean,
)

/** 课程卡分桶：正在上课 → IN_CLASS；60 分钟内开课 → UPCOMING_SOON；更远 → UPCOMING_LATER。 */
internal fun homeIdleBucketForClassCard(
    session: HomeNowSession,
    nowMinute: Int,
): HomeIdleBucket = when {
    session.ongoing -> HomeIdleBucket.IN_CLASS
    session.countdownMinutes(nowMinute) <= HOME_UPCOMING_SOON_MINUTES -> HomeIdleBucket.UPCOMING_SOON
    else -> HomeIdleBucket.UPCOMING_LATER
}

internal fun arbitrateHomeFlowerHost(
    sessions: List<HomeNowSession>,
    nowMinute: Int,
    hasDeadlineCard: Boolean,
): HomeFlowerArbitration {
    val top = sessions.firstOrNull()
    return arbitrateHomeFlowerHost(
        hasClassCard = top != null,
        hasOngoingClass = top?.ongoing == true,
        minutesUntilClass = top?.takeIf { !it.ongoing }?.countdownMinutes(nowMinute),
        hasDeadlineCard = hasDeadlineCard,
    )
}

/**
 * 首页 6 档唯一宿主仲裁（纯函数，按优先级从高到低）：
 * 1. 正在上课 → 顶部课程卡抽 IN_CLASS；
 * 2. 距开课 ≤ 60 分钟 → 顶部课程卡抽 UPCOMING_SOON；
 * 3. 距开课 > 60 分钟且存在 48h 待完成作业 → 课程卡让渡给 48h 卡抽 URGENT_DDL；
 * 4. 距开课 > 60 分钟且无 48h 作业 → 顶部课程卡抽 UPCOMING_LATER；
 * 5. 今日无后续课且有 48h 作业 → 48h 卡抽 URGENT_DDL；
 * 6. 都没有 → 纯空态横幅抽原有空闲/深夜分桶。
 */
internal fun arbitrateHomeFlowerHost(
    hasClassCard: Boolean,
    hasOngoingClass: Boolean,
    minutesUntilClass: Int? = null,
    hasDeadlineCard: Boolean,
): HomeFlowerArbitration {
    if (hasClassCard) {
        if (hasOngoingClass) return classCardHost(HomeIdleBucket.IN_CLASS)
        if (minutesUntilClass != null && minutesUntilClass <= HOME_UPCOMING_SOON_MINUTES) {
            return classCardHost(HomeIdleBucket.UPCOMING_SOON)
        }
        if (hasDeadlineCard) return deadlineCardHost()
        return classCardHost(HomeIdleBucket.UPCOMING_LATER)
    }
    if (hasDeadlineCard) return deadlineCardHost()
    return HomeFlowerArbitration(
        host = HomeFlowerHost.EMPTY_BANNER,
        bucket = null,
        showOnClassCard = false,
        showOnDeadlineCard = false,
        showOnEmptyBanner = true,
    )
}

private fun classCardHost(bucket: HomeIdleBucket): HomeFlowerArbitration =
    HomeFlowerArbitration(
        host = HomeFlowerHost.CLASS_CARD,
        bucket = bucket,
        showOnClassCard = true,
        showOnDeadlineCard = false,
        showOnEmptyBanner = false,
    )

private fun deadlineCardHost(): HomeFlowerArbitration =
    HomeFlowerArbitration(
        host = HomeFlowerHost.DEADLINE_CARD,
        bucket = HomeIdleBucket.URGENT_DDL,
        showOnClassCard = false,
        showOnDeadlineCard = true,
        showOnEmptyBanner = false,
    )

/**
 * 课程卡台词场景：只由排序第一的主课程卡决定；多张课程卡并存时次级卡保持纯信息展示。
 * 课程卡只有单行台词，不需要第二行课表事实。
 */
internal fun homeIdleSceneForClassCard(
    day: LocalDate,
    sessions: List<HomeNowSession>,
    nowMinute: Int,
): HomeIdleScene? {
    val host = sessions.firstOrNull() ?: return null
    return HomeIdleScene(
        bucket = homeIdleBucketForClassCard(host, nowMinute),
        day = day,
        courseCount = sessions.size,
        ddlCount = 0,
        secondaryText = "",
        factText = "",
    )
}

// ---------------------------------------------------------------------------
// 文案池
// ---------------------------------------------------------------------------

internal object HomeIdleQuotePools {
    val urgentDdl: List<String> = listOf(
        "覆水不能再收回，DDL 可别忘了交",
        "先别急着干这杯，还有 {ddlCount} 项作业盯着你",
        "抬起头学会坚强，先把这 {ddlCount} 个 DDL 秒了",
        "雨下得凶，{ddlCount} 项作业也得按时交",
        "速速清掉 DDL，静候好风",
        "让开一下，让我先交这 {ddlCount} 项",
        "话谢过，路借过，{ddlCount} 项我先交",
        "潇洒不是不怕，是愿付出努力",
        "权衡利弊后，{ddlCount} 项仍要按时交",
        "莫听穿林打叶声，一蓑烟雨任平生",
        "用尽全力的你，先清 {ddlCount} 个 DDL",
    )

    val lateNight: List<String> = listOf(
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
        "快把酒满上！周五收工，今不醉不归",
        "乘风破浪从周五开始，周末好风",
        "让我大醉一场，周五收工",
        "周五下课，披上月光走夜晚",
        "少年扬起脸庞，周末去见月亮",
        "海上~一阵风吹起，周末见",
        "再无解也有生机，周五收工",
    )

    val finishedHeavyDay: List<String> = listOf(
        "连上 {count} 节居然活下来了，快把酒满上",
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
        "昨日一去不复回，今日下课，哦吔",
        "开心比什么都贵，今天没有后续课了",
        "过了雨，总有好风，今天课上完了",
        "下课啦，让开一下，我去见月亮",
        "少年扬起脸庞，下课去见月亮",
        "光亮你自己，今天课上完了",
        "今天最无畏的是你",
        "不问宿命，下课只管向前干饭",
    )

    val freeWeekday: List<String> = listOf(
        "全天无课！快把快乐满上",
        "往事决不后悔，今天放空最珍贵",
        "窗外的天气 就像是 你多变的表情",
        "世人寻黄金乡，我找月亮",
        "你是你，我是我，今天全天没课",
        "今天无课，去泥潭捞月光",
        "海上风起，今天无课也发光",
        "最渺小最无畏的，是你",
    )

    val freeWeekend: List<String> = listOf(
        "潇潇洒洒赴会，周末凡事别放心上",
        "开心比什么都贵，周末躺平",
        "周末好风来，翻过山去看海",
        "周末无课，跨海行船，不胜不还",
        "周末了，让开一下，让我大醉一场",
        "让我穿白衣裳，过疯人巷",
        "季风带走沙粒，周末带走疲惫",
        "六百年一粟，沧海一梦",
    )

    val inClass: List<String> = listOf(
        "撑住，这节课很快就过去",
        "别犯困，认真听讲这会儿",
        "把手机收好，专心听这一节",
        "窗外风再轻，也先听完这节课",
        "抬头跟上老师的节奏吧",
        "笔记记两笔，下课本领多一分",
        "稳住别睡，下课就去干饭",
        "黑板上的重点别漏掉哦",
        "坐直一点，把这一节听进心里",
        "这节课听懂，回头就轻松",
    )

    /** 距开课 ≤ 60 分钟：准备出门、带齐东西、往教室走的临近感短句。 */
    val upcomingSoon: List<String> = listOf(
        "收拾好东西，准备去上课",
        "下一节课别迟到，早点出门",
        "带好课本和笔，出发去教学楼",
        "提前几分钟到教室，不慌张",
        "喝口水，准备迎接下一节课",
        "走快点，快上课了别磨蹭",
        "下一节在等着你，别迟到哦",
        "别忘带水杯，上课去啦",
        "课间别走太远，快回来上课",
        "把上一节课的困意收一收",
    )

    /** 距开课 > 60 分钟：今天稍后还有课、时间宽裕的从容短句，不含任何催促词。 */
    val upcomingLater: List<String> = listOf(
        "今天稍后还有课，先缓一缓",
        "离上课还早，先吃口饭吧",
        "还有一阵才上课，慢慢来",
        "时间还宽裕，先做点别的",
        "下一节课还早，先歇一会儿",
        "午后才有课，现在很从容",
        "今天还有课，但时间很宽裕",
        "先把手里的事收个尾吧",
        "稍后要上课，现在先喘口气",
        "课还早，先喝口水看看书",
    )

    fun forBucket(bucket: HomeIdleBucket): List<String> = when (bucket) {
        HomeIdleBucket.URGENT_DDL -> urgentDdl
        HomeIdleBucket.LATE_NIGHT -> lateNight
        HomeIdleBucket.FRIDAY_FINISHED -> fridayFinished
        HomeIdleBucket.FINISHED_HEAVY_DAY -> finishedHeavyDay
        HomeIdleBucket.FINISHED_TODAY -> finishedToday
        HomeIdleBucket.FREE_WEEKDAY -> freeWeekday
        HomeIdleBucket.FREE_WEEKEND -> freeWeekend
        HomeIdleBucket.IN_CLASS -> inClass
        HomeIdleBucket.UPCOMING_SOON -> upcomingSoon
        HomeIdleBucket.UPCOMING_LATER -> upcomingLater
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
    /** 课程卡内嵌台词只需要单行自适应主行，不显示第二行副行。 */
    showSecondary: Boolean = true,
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
            .semantics { contentDescription = "小花台词" }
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
        if (showSecondary) text.secondary?.let { secondary ->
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
internal fun HomeIdleAnimatedQuote(
    template: String,
    courseCount: Int,
    ddlCount: Int,
    style: TextStyle,
    color: Color,
    fontWeight: FontWeight,
    maxFontSize: TextUnit = HomeIdleQuoteMaxFontSize,
    minFontSize: TextUnit = HomeIdleQuoteMinFontSize,
    lineHeight: TextUnit = HomeIdleQuoteLineHeight,
    stepSize: TextUnit = HomeIdleQuoteFontStep,
) {
    val reduceMotion = LocalReduceMotion.current
    val duration = if (reduceMotion) 120 else 200
    val density = LocalDensity.current
    // 固定行高随系统字体缩放一起变化，但同一字号区间内绝不随句子长短或缩字结果变化；
    // 预留 2.dp 吸收 Skia 行高向上取整与缩放取整，避免单行文字被裁切。
    val fixedLineHeight = remember(density, lineHeight) {
        with(density) { lineHeight.toDp() } + 2.dp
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
            style = style.copy(lineHeight = lineHeight),
            color = color,
            fontWeight = fontWeight,
            autoSize = TextAutoSize.StepBased(
                minFontSize = minFontSize,
                maxFontSize = maxFontSize,
                stepSize = stepSize,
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
