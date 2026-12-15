package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.domain.course.displayScheduleCourseName
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeNowSession
import team.bjtuss.bjtuselfservice.shared.domain.home.formatCountdownDuration
import team.bjtuss.bjtuselfservice.shared.domain.home.countdownMinutes
import team.bjtuss.bjtuselfservice.shared.domain.time.displaySchoolClockText
import team.bjtuss.bjtuselfservice.shared.feature.course.CourseDetailContent
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetBodyScroll
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberContentMotion
import team.bjtuss.bjtuselfservice.shared.presentation.course.CourseColorCategory
import team.bjtuss.bjtuselfservice.shared.presentation.course.courseColorCategory
import team.bjtuss.bjtuselfservice.shared.presentation.course.courseCategoryColors

@Composable
internal fun rememberHomeSchoolTime(initialTime: Instant, timeZone: TimeZone): LocalDateTime {
    var now by remember(initialTime, timeZone) { mutableStateOf(initialTime.toLocalDateTime(timeZone)) }
    LaunchedEffect(initialTime, timeZone) {
        while (true) {
            delay(30_000)
            now = Clock.System.now().toLocalDateTime(timeZone)
        }
    }
    return now
}

/**
 * 首页锚点状态组（2026-12-07 重构，对标 FlClash CurrentOutboundCard）：
 *
 * - `pickHomeNowSessions` 会把**所有**同时段进行中的课程/实验一起返回（按开始时间排序），
 *   并在有进行中时追加**距开始 ≤ 20 分钟**的下一批待开始事件（无缝连堂不再被隐藏）；
 *   每一条都渲染成与锚点卡同一骨架的完整卡：状态行（课程图标 + 正在/即将上课 + 状态胶囊）
 *   → 课名（全卡第一焦点）→ 地点/教师/课程性质胶囊行 → 键值时间区，全卡零 `·` 分隔；
 *   绝不把第二条进行中事件降级成“待开始”小行或吞掉；
 * - 卡底与下方卡片一致（[contentCard]）+ `outlineVariant` 极细描边；**每一张卡都有**背景
 *   大花瓣（超出卡界由 Surface 按卡形裁切），按**合并后的卡序**错落换形避免机械复制：
 *   第 1 张 cookie12 波浪贴右上、第 2 张 Clover4Leaf 四叶草贴右下（与右上形成对角节奏、
 *   反向慢转）、第 3 张起 PuffyDiamond 圆角菱形贴右侧偏下；课中转速为基准，
 *   待开始（倒计时）放慢到约一半，减少动态效果时两者都静止；
 * - 宽屏（≥720dp）最终展示恰好两条时并排双列，其余竖排堆叠；
 * - 右侧花瓣按钮垂直居中独占槽位：实时活动开启 = primary 花瓣慢转 + 铃铛波纹，关闭 =
 *   controlSurface 圆形 + 铃铛斜杠；不支持实时活动的端保留花瓣装饰（打开课程详情）。
 */
@Composable
internal fun HomeNowSection(
    sessions: List<HomeNowSession>,
    now: LocalDateTime,
    idleDeck: HomeIdleQuoteDeck? = null,
    quotesEnabled: Boolean = true,
) {
    val schedule = LocalHomeSchedule.current
    var selected by remember { mutableStateOf<Course?>(null) }
    val minute = now.hour * 60 + now.minute
    // 同屏只有排序第一的主课程卡具备宿主资格；其余次级卡纯信息展示。
    val hostIndex = if (sessions.isEmpty() || idleDeck == null) -1 else 0
    val hostScene = if (hostIndex >= 0) homeIdleSceneForClassCard(now.date, sessions, minute) else null
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val containerWidth = maxWidth
        // 宽屏只要最终展示 ≥2 张（多节同时进行，或「进行中 + 20 分钟内待开始」）就并排双列；
        // 三条及以上竖排，避免每列过窄。
        val sideBySide = sessions.size == 2 && containerWidth >= 720.dp
        /**
         * 背景图形按**合并后的整组**卡序轮换（第 1 张右上波浪、第 2 张右下四叶草、第 3 张右侧菱形），
         * 「1 节进行中 + 1 节待开始」并排时才会自然形成对角错落，而不是两张都用波浪。
         */
        fun backdropStyle(index: Int): HomeBackdropStyle = when (index % 3) {
            0 -> HomeBackdropStyle.Wave
            1 -> HomeBackdropStyle.Clover
            else -> HomeBackdropStyle.Diamond
        }
        if (sideBySide) {
            val cardWidth = (containerWidth - ExpressiveSpacing.group) / 2
            // 两张卡并排时按最大内在高度拉齐：左侧带台词卡与右侧纯信息卡底边必须齐平。
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(ExpressiveSpacing.group),
                verticalAlignment = Alignment.Top,
            ) {
                HomeSessionCard(
                    sessions.first(),
                    now,
                    minute,
                    cardWidth = cardWidth,
                    backdropStyle = backdropStyle(0),
                    backdropAngle = 0f,
                    backdropTintAlpha = 0.10f,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onOpenCourse = { selected = sessions.first().course },
                    idleDeck = if (hostIndex == 0) idleDeck else null,
                    idleScene = if (hostIndex == 0) hostScene else null,
                    quotesEnabled = quotesEnabled,
                )
                HomeSessionCard(
                    sessions.last(),
                    now,
                    minute,
                    cardWidth = cardWidth,
                    backdropStyle = backdropStyle(1),
                    backdropAngle = 18f,
                    backdropTintAlpha = 0.06f,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onOpenCourse = { selected = sessions.last().course },
                    idleDeck = if (hostIndex == 1) idleDeck else null,
                    idleScene = if (hostIndex == 1) hostScene else null,
                    quotesEnabled = quotesEnabled,
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(ExpressiveSpacing.group)) {
                sessions.forEachIndexed { index, session ->
                    HomeSessionCard(
                        session,
                        now,
                        minute,
                        cardWidth = containerWidth,
                        backdropStyle = backdropStyle(index),
                        backdropAngle = index * 18f,
                        backdropTintAlpha = if (index == 0) 0.10f else 0.06f,
                        modifier = Modifier.fillMaxWidth(),
                        onOpenCourse = { selected = session.course },
                        idleDeck = if (index == hostIndex) idleDeck else null,
                        idleScene = if (index == hostIndex) hostScene else null,
                        quotesEnabled = quotesEnabled,
                    )
                }
            }
        }
    }
    selected?.let { course ->
        AppleSheet(onDismissRequest = { selected = null }, title = "课程详情") {
            val scroll = rememberScrollState()
            CourseDetailContent(
                course, schedule.staggeredClassTimes,
                Modifier.fillMaxWidth().sheetBodyScroll(scroll)
                    .padding(horizontal = 24.dp, vertical = 8.dp).padding(bottom = 20.dp),
                schoolDate = now.date,
            )
        }
    }
}

/**
 * 一条日程的完整状态卡（锚点与跟进共用同一骨架）：
 * 状态行 → 课名 → 胶囊行 → 键值时间区，右侧花瓣按钮垂直居中。
 * [backdropStyle]/[backdropAngle]/[backdropTintAlpha] 让多卡的背景花瓣错落不重样。
 */
@Composable
private fun HomeSessionCard(
    session: HomeNowSession,
    now: LocalDateTime,
    minute: Int,
    cardWidth: Dp,
    backdropStyle: HomeBackdropStyle,
    backdropAngle: Float,
    backdropTintAlpha: Float,
    modifier: Modifier = Modifier,
    onOpenCourse: () -> Unit,
    idleDeck: HomeIdleQuoteDeck? = null,
    idleScene: HomeIdleScene? = null,
    quotesEnabled: Boolean = true,
) {
    val schedule = LocalHomeSchedule.current
    val category = remember(session, schedule) {
        courseColorCategory(session.course, schedule.courseTypesByCode)
    }
    val liveTarget = remember(session, now.date, category) { session.liveActivityTarget(now.date, category) }
    val colors = MaterialTheme.colorScheme
    val scene = idleScene
    val quote = if (idleDeck != null && scene != null) rememberHomeIdleQuote(idleDeck, scene) else null
    val showQuoteRow = quotesEnabled && quote != null && scene != null
    var spinSignal by remember { mutableIntStateOf(0) }
    val haptics = LocalHapticFeedback.current
    Surface(
        onClick = onOpenCourse,
        modifier = modifier,
        shape = RoundedCornerShape(ExpressiveCorners.anchor),
        color = colors.contentCard,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Box(Modifier.fillMaxWidth().fillMaxHeight()) {
            // 背景超大裁切花瓣：样式与锚点按卡序错落（右上波浪 / 右下四叶草 / 右侧偏下菱形）。
            HomeNowBackdrop(
                running = session.ongoing,
                style = backdropStyle,
                angleOffset = backdropAngle,
                tintAlpha = backdropTintAlpha,
                spinSignal = spinSignal,
                modifier = Modifier.matchParentSize(),
            )
            val wide = cardWidth >= 480.dp
            val compact = cardWidth / LocalDensity.current.fontScale < 290.dp
            // 375dp 屏扣掉首页 16dp×2 边距后卡片可用约 343dp，再减内边距与 84dp 花瓣槽，
            // 文本列只剩约 227dp：两列时间区需要收紧间距并降 1sp 才能完整显示
            // 「10 小时 16 分」+「10:30–12:20」。402dp 屏卡片约 370dp，保持原排版。
            val tightTimeRow = cardWidth < 360.dp
            // 等高并排时：主内容贴顶对齐，带台词的卡片用 SpaceBetween 把分割线/台词
            // 固定在卡片底部；无台词的次级卡保持干净的顶部信息与等高底边。
            Column(
                modifier = Modifier.fillMaxSize().padding(top = 18.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(
                        start = 20.dp,
                        end = 12.dp,
                        bottom = if (showQuoteRow) 14.dp else 18.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(if (tightTimeRow) 0.dp else 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NowHeaderRow(session)
                        Text(
                            session.course.scheduleTitle(),
                            style = MaterialTheme.typography.titleLargeEmphasized,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        NowCapsuleRow(session, category, compact)
                        NowTimeRow(session, now, wide, tight = tightTimeRow)
                    }
                    // 原有右侧前景进度花瓣章（灵动岛 / 实时动态 / 进度环点击行为保持不变）。
                    LiveActivityButton(
                        liveTarget,
                        onOpenCourse = onOpenCourse,
                        nowMinute = minute,
                        spinSignal = spinSignal,
                    )
                }
                if (showQuoteRow && quote != null && scene != null) {
                    Column(Modifier.fillMaxWidth()) {
                        // 极细分割线 + 轻量单行文字：不再使用厚重的实心圆角框。
                        Box(
                            Modifier
                                .padding(horizontal = 20.dp)
                                .fillMaxWidth()
                                .height(0.5.dp)
                                .background(colors.outlineVariant.copy(alpha = 0.32f)),
                        )
                        CourseCardQuoteRow(
                            quoteTemplate = quote.template,
                            scene = scene,
                            onTap = {
                                spinSignal++
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                quote.advance()
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 课程卡底部单行台词：无底块、无边框、无焦点框；13.sp 常规字重柔和次高亮色，自适应缩字下限 11.sp。
 * 悬停呈现手型光标并微提亮文字；按下仅对文字本身做平滑降透明与极轻缩放；
 * 点击整行切到当前分桶下一句，只切句并触发双花瓣加速旋转，不冒泡到课程详情/灵动岛。
 */
@Composable
private fun CourseCardQuoteRow(
    quoteTemplate: String,
    scene: HomeIdleScene,
    onTap: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motion = rememberContentMotion()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()

    val textAlpha by animateFloatAsState(
        targetValue = if (pressed) 0.58f else 1f,
        animationSpec = when {
            motion.reduced -> snap()
            pressed -> tween(60)
            else -> motion.scheme.fastEffectsSpec()
        },
        label = "quote press alpha",
    )
    val textScale by animateFloatAsState(
        targetValue = if (!motion.reduced && pressed) 0.99f else 1f,
        animationSpec = if (motion.reduced) snap() else motion.scheme.fastSpatialSpec(),
        label = "quote press scale",
    )
    val baseColor = colors.onSurfaceVariant.copy(alpha = 0.88f)
    val hoverColor = lerp(baseColor, colors.onSurface, 0.6f)
    val textColor by animateColorAsState(
        targetValue = if (hovered && !pressed) hoverColor else baseColor,
        animationSpec = if (motion.reduced) snap() else motion.scheme.fastEffectsSpec(),
        label = "quote hover color",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .heightIn(min = 44.dp)
            .semantics { contentDescription = "小花台词" }
            .pointerHoverIcon(PointerIcon.Hand)
            .focusProperties { canFocus = false }
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = "换一句台词",
                onClick = onTap,
            )
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier.graphicsLayer {
                alpha = textAlpha
                scaleX = textScale
                scaleY = textScale
                transformOrigin = TransformOrigin(0f, 0.5f)
            },
        ) {
            HomeIdleAnimatedQuote(
                template = quoteTemplate,
                courseCount = scene.courseCount,
                ddlCount = scene.ddlCount,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Normal,
                ),
                color = textColor,
                fontWeight = FontWeight.Normal,
                maxFontSize = 13.sp,
                minFontSize = 11.sp,
                lineHeight = 20.sp,
            )
        }
    }
}

private fun Course.scheduleTitle() = displayScheduleCourseName(courseName).ifBlank { courseName }

/** 状态行：课程图标 + 「正在上课/即将上课」+ 独立状态胶囊（进行中/待开始，无圆点前缀）。 */
@Composable
private fun NowHeaderRow(session: HomeNowSession) {
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AgendaCourseIcon(colors.onSurfaceVariant, Modifier.size(18.dp))
        Text(
            if (session.ongoing) "正在上课" else "即将上课",
            style = MaterialTheme.typography.titleSmall,
            color = colors.onSurface,
        )
        SessionStatusPill(session)
    }
}

/** 状态胶囊：进行中 / 待开始（原来的「下一场/下一节」并入待开始）。 */
@Composable
internal fun SessionStatusPill(session: HomeNowSession) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = ExpressiveCorners.capsule,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
    ) {
        Text(
            if (session.ongoing) "进行中" else "待开始",
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/**
 * 容器化属性胶囊行：地点（定位图标）、教师（人形图标）、课程性质（低饱和度课程语义色底）。
 * 全部是独立圆角胶囊——地点/教师用卡内块色 [nestedSurface] + onSurface 清晰文字，
 * 性质用课程类别色 container/onContainer（与课程表同源）；地点教师缺省或类别未知时整枚省略。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NowCapsuleRow(session: HomeNowSession, category: CourseColorCategory, compact: Boolean) {
    val capsules = session.nowCapsules(category)
    if (capsules.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        capsules.forEach { capsule -> NowCapsule(capsule, category, large = !compact) }
    }
}

private data class NowCapsuleData(val text: String, val tone: NowCapsuleTone, val icon: NowCapsuleIcon)

private enum class NowCapsuleTone { Plain, Category }

private enum class NowCapsuleIcon { None, Place, Person }

/** 一条日程的胶囊内容：地点、教师、课程性质（未知类别不给胶囊）。 */
private fun HomeNowSession.nowCapsules(category: CourseColorCategory): List<NowCapsuleData> = buildList {
    briefCoursePlace(course.coursePlace).takeIf(String::isNotBlank)?.let {
        add(NowCapsuleData(it, NowCapsuleTone.Plain, NowCapsuleIcon.Place))
    }
    course.courseTeacher.trim().takeIf(String::isNotBlank)?.let {
        add(NowCapsuleData(it, NowCapsuleTone.Plain, NowCapsuleIcon.Person))
    }
    category.capsuleLabel()?.let {
        add(NowCapsuleData(it, NowCapsuleTone.Category, NowCapsuleIcon.None))
    }
}

@Composable
private fun NowCapsule(capsule: NowCapsuleData, category: CourseColorCategory, large: Boolean) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (capsule.tone) {
        NowCapsuleTone.Plain -> colors.nestedSurface to colors.onSurface
        NowCapsuleTone.Category -> courseCategoryColors(category).let { it.container to it.onContainer }
    }
    Surface(
        shape = ExpressiveCorners.capsule,
        color = container,
        contentColor = content,
    ) {
        Row(
            Modifier.padding(horizontal = if (large) 12.dp else 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when (capsule.icon) {
                NowCapsuleIcon.Place -> PlaceGlyph(content, Modifier.size(12.dp))
                NowCapsuleIcon.Person -> PersonGlyph(content, Modifier.size(12.dp))
                NowCapsuleIcon.None -> Unit
            }
            Text(
                capsule.text,
                style = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}

/**
 * 底部结构化时间区：距离下课/上课（动态倒计时）与上课时间两列键值，标签弱化、数值等宽字。
 * 倒计时醒目（titleMediumEmphasized）但严格次于课名；宽屏下两列间距拉开、随卡片舒展。
 *
 * 窄屏（[tight]）先收紧列间距到 12.dp，并把两列数值同步降 1.sp（16 → 15.sp），
 * 保证「10 小时 16 分」+「10:30–12:20」这类最宽组合在 375dp 屏上完整单行、不出现省略号。
 * 极端大字号下单行注定放不下时改为上下两行（[Column]），并给时间范围补可换行位置，
 * 让关键时间数字换行完整显示而不是被截成“10:30–12…”。
 */
@Composable
private fun NowTimeRow(session: HomeNowSession, now: LocalDateTime, wide: Boolean, tight: Boolean) {
    val minute = now.hour * 60 + now.minute
    val countdown = formatCountdownDuration(session.countdownMinutes(minute))
    val timeText = displaySchoolClockText(session.timeRange, now.date)
    val countdownLabel = if (session.ongoing) "距离下课" else "距离开始"
    val largeText = LocalDensity.current.fontScale >= 1.3f
    if (largeText) {
        // 大字号下两列并排必然挤压：改为上下排列，每格占满文本列宽并允许最多两行。
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NowCell(
                label = countdownLabel,
                value = countdown,
                emphasized = true,
                compactValue = tight,
                allowWrap = true,
            )
            NowCell(
                label = "上课时间",
                value = timeText,
                emphasized = false,
                compactValue = tight,
                allowWrap = true,
            )
        }
    } else {
        Row(
            horizontalArrangement = Arrangement.spacedBy(
                when {
                    tight -> 12.dp
                    wide -> 32.dp
                    else -> 24.dp
                },
            ),
            verticalAlignment = Alignment.Bottom,
        ) {
            NowCell(
                label = countdownLabel,
                value = countdown,
                emphasized = true,
                compactValue = tight,
            )
            NowCell(
                label = "上课时间",
                value = timeText,
                emphasized = false,
                compactValue = tight,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun NowCell(
    label: String,
    value: String,
    emphasized: Boolean,
    modifier: Modifier = Modifier,
    compactValue: Boolean = false,
    allowWrap: Boolean = false,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val baseStyle = if (emphasized) {
            MaterialTheme.typography.titleMediumEmphasized
        } else {
            MaterialTheme.typography.titleMedium
        }
        val style = if (compactValue) {
            baseStyle.copy(fontSize = 15.sp, lineHeight = 20.sp)
        } else {
            baseStyle
        }
        Text(
            // 大字号时在时间段的连接号后补一个零宽空格，允许「10:30–」/「12:20」分两行，
            // 而不是把整串时间数字横向截断。
            if (allowWrap) value.withWrapOpportunities() else value,
            // 等宽数字（tnum）：倒计时每 30 秒刷新时数字不跳宽。
            style = with(style) { copy(fontFeatureSettings = "tnum") },
            maxLines = if (allowWrap) 2 else 1,
            softWrap = allowWrap,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun String.withWrapOpportunities(): String = replace("–", "–​")

/** 课程性质的胶囊文案；未知类别不给胶囊（无信息量的“未知”标签只会添乱）。 */
private fun CourseColorCategory.capsuleLabel(): String? = when (this) {
    CourseColorCategory.REQUIRED -> "必修"
    CourseColorCategory.LIMITED -> "限选"
    CourseColorCategory.ELECTIVE -> "任选"
    CourseColorCategory.PHYSICAL_EDUCATION -> "体育"
    CourseColorCategory.LAB -> "实验"
    CourseColorCategory.EXAM -> "考试"
    CourseColorCategory.UNKNOWN -> null
}

/** 背景花瓣的三套错落样式：波浪贴右上、四叶草贴右下（对角节奏）、圆角菱形贴右侧偏下。 */
private enum class HomeBackdropStyle { Wave, Clover, Diamond }

/**
 * 一种背景样式的几何：直径占卡片高度比例、圆心在右侧的水平比例，以及圆心纵向落点。
 * 旋转（`graphicsLayer`）与绘制共用这份数据，改锚点时两处不会走偏。
 */
private class BackdropGeometry(
    val diameterRatio: Float,
    val centerXRatio: Float,
    private val centerY: (height: Float, diameter: Float) -> Float,
) {
    fun centerY(height: Float, diameter: Float): Float = centerY.invoke(height, diameter)
}

private fun backdropGeometry(style: HomeBackdropStyle): BackdropGeometry = when (style) {
    // 波浪贴右上出血。
    HomeBackdropStyle.Wave -> BackdropGeometry(1.15f, 0.22f) { _, diameter -> diameter * 0.20f }
    // 四叶草贴右下出血（上缘约在按钮中线，只托住按钮下半）。
    HomeBackdropStyle.Clover -> BackdropGeometry(0.92f, 0.16f) { height, diameter ->
        height - diameter * 0.13f
    }
    // 菱形贴右侧偏下出血。
    HomeBackdropStyle.Diamond -> BackdropGeometry(0.95f, 0.12f) { height, _ -> height * 0.70f }
}

/**
 * 点击台词时背景水印瞬时角速度脉冲参数：
 * 增量 96°/s、指数衰减率 4.0/s → 单次总额外转角 = 96 / 4.0 = 24°，与前景同向顺时针轻推并约 850ms 回落。
 */
internal const val BACKDROP_IMPULSE_DEG_PER_SEC = 96f
internal const val BACKDROP_IMPULSE_DECAY_PER_SEC = 4.0f
internal const val BACKDROP_MAX_BOOST_DEG_PER_SEC = 192f

internal val BackdropSpinSpec = PetalSpinSpec(
    impulseDegPerSec = BACKDROP_IMPULSE_DEG_PER_SEC,
    decayPerSec = BACKDROP_IMPULSE_DECAY_PER_SEC,
    maxBoostDegPerSec = BACKDROP_MAX_BOOST_DEG_PER_SEC,
)

/**
 * 背景超大裁切花瓣：进行中 = 低透明度主题色 + 极慢旋转（样式间方向/转速/锚点错开）；
 * 待开始 = 同款主题色但淡一档，且旋转放慢到进行中的 1/2（用户 2026-12-08 要求：
 * 倒计时阶段也要有时间流动感，用更慢一档的转速与「正在上课」自然区分节奏）。
 * [angleOffset] 错开初始角，[tintAlpha] 让第 2 张起淡一档。
 * [spinSignal] 递增时叠加同向顺时针角速度脉冲，与前景花瓣同步轻推一下后自然回落回日常慢转。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HomeNowBackdrop(
    running: Boolean,
    style: HomeBackdropStyle,
    angleOffset: Float,
    tintAlpha: Float,
    spinSignal: Int = 0,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val reduced = LocalReduceMotion.current
    // 各样式取自身基准角速度（Wave ≈ 9.09°/s、Clover = -15°/s、Diamond ≈ 12.86°/s），
    // 四叶草反向慢转、菱形换转速，与第 1 张波浪拉开层次；待开始放慢到 1/2 转速。
    val ongoingDegPerSec = when (style) {
        HomeBackdropStyle.Wave -> 30f / 3.3f
        HomeBackdropStyle.Clover -> -90f / 6f
        HomeBackdropStyle.Diamond -> 90f / 7f
    }
    val baseDegPerSec = if (running) ongoingDegPerSec else ongoingDegPerSec / 2f
    val spinAngle = rememberPetalSpinAngle(
        baseDegPerSec = baseDegPerSec,
        spinSignal = spinSignal,
        reduceMotion = reduced,
        spec = BackdropSpinSpec,
        initialAngle = angleOffset,
    )
    // 状态切换脉冲：转一棒 + 12% 放大 + 色彩向主题色渐变，450ms easeOutBack。
    val pulse by animateFloatAsState(
        targetValue = if (running) 1f else 0f,
        animationSpec = if (reduced) snap() else tween(450, easing = EaseOutBack),
        label = "backdrop pulse",
    )
    // `MaterialShapes` 的图形是 @Composable getter，路径必须在组合期取一次。
    val backdropPath = when (style) {
        HomeBackdropStyle.Wave -> MaterialShapes.Cookie12Sided.toPath()
        HomeBackdropStyle.Clover -> MaterialShapes.Clover4Leaf.toPath()
        HomeBackdropStyle.Diamond -> MaterialShapes.PuffyDiamond.toPath()
    }
    // 待开始保持中性 cookie12 的克制感：颜色仍走 idle，但保留缓慢旋转。
    val idleColor = colors.nestedSurface
    val runningColor = colors.primary.copy(alpha = tintAlpha).compositeOver(colors.contentCard)
    // 旋转走 graphicsLayer 而不是在 Canvas 里 rotate：只改绘制层矩阵，不触发重组，也不重算路径。
    // 几何参数按画布尺寸现算，与下面的绘制保持同一套锚点。
    val geometry = remember(style) { backdropGeometry(style) }
    Canvas(
        modifier.graphicsLayer {
            val diameter = size.height * geometry.diameterRatio
            val cx = size.width - diameter * geometry.centerXRatio
            val cy = geometry.centerY(size.height, diameter)
            transformOrigin = TransformOrigin(cx / size.width, cy / size.height)
            rotationZ = spinAngle + pulse * 30f
        },
    ) {
        // 波浪贴右上出血；四叶草贴右下出血（上缘约在按钮中线，只托住按钮下半）；
        // 菱形贴右侧偏下出血。
        val diameter = size.height * geometry.diameterRatio
        val cx = size.width - diameter * geometry.centerXRatio
        val cy = geometry.centerY(size.height, diameter)
        val grow = diameter * (1f + 0.12f * pulse)
        translate(cx - grow / 2f, cy - grow / 2f) {
            scale(grow, grow, Offset.Zero) {
                drawPath(
                    backdropPath,
                    lerp(idleColor, runningColor, pulse.coerceIn(0f, 1f)),
                )
            }
        }
    }
}

/** 定位图钉（12dp 描边小图标，地点胶囊用）。 */
@Composable
private fun PlaceGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = Stroke(width = size.minDimension * 0.14f, cap = StrokeCap.Round)
        val cx = size.width / 2f
        val headRadius = size.minDimension * 0.24f
        drawCircle(tint, radius = headRadius, center = Offset(cx, size.height * 0.38f), style = stroke)
        drawLine(tint, Offset(cx - headRadius * 0.9f, size.height * 0.52f), Offset(cx, size.height * 0.92f), stroke.width, StrokeCap.Round)
        drawLine(tint, Offset(cx + headRadius * 0.9f, size.height * 0.52f), Offset(cx, size.height * 0.92f), stroke.width, StrokeCap.Round)
    }
}

/** 人形（12dp 描边小图标，教师胶囊用）。 */
@Composable
private fun PersonGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = Stroke(width = size.minDimension * 0.14f, cap = StrokeCap.Round)
        val cx = size.width / 2f
        drawCircle(tint, radius = size.minDimension * 0.19f, center = Offset(cx, size.height * 0.30f), style = stroke)
        drawArc(
            tint,
            180f,
            180f,
            useCenter = false,
            topLeft = Offset(cx - size.minDimension * 0.32f, size.height * 0.52f),
            size = Size(size.minDimension * 0.64f, size.minDimension * 0.64f),
            style = stroke,
        )
    }
}

/**
 * 卡片里的地点只显示教室：学校地点按“校区,楼宇,教室”返回，去掉校区与楼宇。
 * 教室段是“-”占位时退回上一段有内容的（如“海淀主校区,思源西楼,-”→“思源西楼”）；
 * 全是占位段则返回空串，整行不显示。
 */
internal fun briefCoursePlace(place: String): String {
    val meaningful = place.split(Regex("[,，]"))
        .map(String::trim)
        .filter { it.isNotBlank() && it.trim('-', '－', '—').isNotEmpty() }
    return meaningful.lastOrNull().orEmpty()
}
