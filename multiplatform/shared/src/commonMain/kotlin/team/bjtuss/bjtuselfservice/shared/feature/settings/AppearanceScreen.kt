package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AppleSegmentedControl
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollColumn
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalette
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalettes
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetSemanticColors
import team.bjtuss.bjtuselfservice.shared.feature.theme.ThemeMode
import team.bjtuss.bjtuselfservice.shared.feature.theme.relativeLuminance
import team.bjtuss.bjtuselfservice.shared.feature.theme.resolveColorScheme
import team.bjtuss.bjtuselfservice.shared.feature.theme.semanticColorsFor

/**
 * 当前应该标记为选中的色卡 id；null 表示当前是 Android 的「壁纸取色」。
 *
 * 兼容旧状态：没有色卡且没开动态取色时，平台上看到的就是默认的交大蓝，标记在它上面。
 */
internal fun selectedPaletteId(
    paletteId: String?,
    dynamicColorEnabled: Boolean,
    wallpaperColorAvailable: Boolean,
): String? = when {
    paletteId != null -> paletteId
    wallpaperColorAvailable && dynamicColorEnabled -> null
    else -> MonetPalettes.BRAND_ID
}

private enum class PreviewPage(val label: String) { HOME("首页"), ASSIGNMENT("作业"), GRADE("成绩") }

private val SWATCH_ITEM_WIDTH = 68.dp

private val THEME_MODES = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK)
private val THEME_MODE_LABELS = listOf("跟随系统", "浅色", "深色")

/** 预览手机框宽度（屏幕上的 dp）与设计基准宽度（dp）；做小是为了和下面的控件同屏放下。 */
private val PREVIEW_FRAME_WIDTH = 228.dp
private const val PREVIEW_DESIGN_WIDTH = 360f
private val PREVIEW_FRAME_HEIGHT = 384.dp
private val PREVIEW_RAIL_WIDTH = 76.dp
private const val PREVIEW_RAIL_SHAPE = 12

/**
 * 外观页：顶部是实时预览（首页 / 作业 / 成绩三个精简页面），下面是主题模式、纯黑与主题色彩。
 *
 * 预览**不接原生顶栏与弹层**，纯 Compose 渲染，并且套用「按当前选择会得到的配色」，
 * 因此改色卡 / 切明暗 / 开纯黑的当下就能看出真实观感。
 */
@Composable
internal fun AppearanceScreen(
    model: SettingsScreenModel,
    wallpaperColorAvailable: Boolean,
    increasedContrast: Boolean,
    modifier: Modifier = Modifier,
) {
    val state by model.state.collectAsState()
    val preferences = state.preferences
    val themeMode = ThemeMode.fromSetting(preferences.theme)
    val systemDark = isSystemInDarkTheme()
    val previewDark = themeMode.isDark(systemDark)
    val selectedId = selectedPaletteId(preferences.paletteId, preferences.dynamicColor, wallpaperColorAvailable)
    var previewPage by remember { mutableStateOf(PreviewPage.HOME) }
    val scrollState = rememberScrollState()

    TopScrollColumn(
        state = scrollState,
        modifier = modifier.fillMaxSize().desktopTouchScroll(scrollState),
        contentModifier = Modifier
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .padding(top = LocalTopBarClearance.current, bottom = LocalBottomBarClearance.current),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PreviewCard(
            paletteId = preferences.paletteId,
            dynamicColorEnabled = preferences.dynamicColor,
            pureBlack = preferences.pureBlack,
            darkTheme = previewDark,
            page = previewPage,
            onPage = { previewPage = it },
        )
        ThemeModeCard(
            themeMode = themeMode,
            pureBlack = preferences.pureBlack,
            darkTheme = previewDark,
            onThemeMode = model::setThemeMode,
            onPureBlack = model::setPureBlack,
        )
        PaletteCard(
            selectedId = selectedId,
            darkTheme = previewDark,
            wallpaperColorAvailable = wallpaperColorAvailable,
            increasedContrast = increasedContrast,
            onSelectPalette = model::setPalette,
            onSelectWallpaperColor = model::setWallpaperColor,
        )
    }
}

@Composable
private fun SectionCard(
    title: String,
    detail: String? = null,
    content: @Composable () -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (detail != null) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            content()
        }
    }
}

// ////////////////////////////////////////////////////////////////
// 预览
// ////////////////////////////////////////////////////////////////

@Composable
private fun PreviewCard(
    paletteId: String?,
    dynamicColorEnabled: Boolean,
    pureBlack: Boolean,
    darkTheme: Boolean,
    page: PreviewPage,
    onPage: (PreviewPage) -> Unit,
) {
    // 预览用「按当前选择会得到的配色」，而不是 App 此刻的配色：
    // 用户在浅色系统下选「深色」，看到的就应该是深色结果。
    val scheme = resolveColorScheme(
        paletteId = paletteId,
        darkTheme = darkTheme,
        dynamicColorEnabled = dynamicColorEnabled,
        increasedContrast = false,
        pureBlack = pureBlack,
    )
    val semantics = remember(scheme) { semanticColorsFor(scheme) }
    val density = LocalDensity.current
    val scale = PREVIEW_FRAME_WIDTH.value / PREVIEW_DESIGN_WIDTH
    SectionCard(
        title = "预览",
        detail = "按当前选择实时渲染；预览里的色块与真实页面同源。",
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(PREVIEW_FRAME_WIDTH)
                    .height(PREVIEW_FRAME_HEIGHT)
                    .clip(RoundedCornerShape(22.dp))
                    .background(scheme.background)
                    .border(1.dp, scheme.outlineVariant, RoundedCornerShape(22.dp))
                    // 预览是示意：读屏只读一句说明，不逐条朗读里面的假数据。
                    .clearAndSetSemantics { contentDescription = "配色预览，当前显示${page.label}" },
            ) {
                // 用 LocalDensity 缩放而不是 graphicsLayer：字形按真实像素重新光栅化，不会发虚。
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density * scale, fontScale = 1f),
                ) {
                    MaterialTheme(colorScheme = scheme) {
                        Box(modifier = Modifier.width(PREVIEW_DESIGN_WIDTH.dp).fillMaxSize()) {
                            when (page) {
                                PreviewPage.HOME -> HomePreview(semantics)
                                PreviewPage.ASSIGNMENT -> AssignmentPreview(semantics)
                                PreviewPage.GRADE -> GradePreview(semantics)
                            }
                        }
                    }
                }
            }
            // 页面切换放侧面：预览和下面的控件才能同屏，不必为了换页上下滑动。
            PreviewPageRail(page = page, onPage = onPage)
        }
    }
}

/** 竖排切换栏：与分段控件同一套观感（轨道 + 选中块），只是方向换成纵向。 */
@Composable
private fun PreviewPageRail(page: PreviewPage, onPage: (PreviewPage) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.relativeLuminance() < 0.5
    val track = colors.onSurface.copy(alpha = if (dark) 0.12f else 0.07f)
    val thumb = if (dark) colors.onSurface.copy(alpha = 0.24f) else colors.surface
    Column(
        modifier = Modifier
            .width(PREVIEW_RAIL_WIDTH)
            .clip(RoundedCornerShape(PREVIEW_RAIL_SHAPE.dp))
            .background(track)
            .padding(2.dp)
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        PreviewPage.entries.forEach { entry ->
            val selected = entry == page
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape((PREVIEW_RAIL_SHAPE - 2).dp))
                    .background(if (selected) thumb else Color.Transparent)
                    .selectable(
                        selected = selected,
                        role = Role.RadioButton,
                        onClick = { onPage(entry) },
                    )
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    entry.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) colors.onSurface else colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PreviewPageScaffold(
    title: String,
    selectedIndex: Int,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) { content() }
        PreviewBottomBar(selectedIndex)
    }
}

/** 预览里的底栏：四个入口，当前项用主色容器。 */
@Composable
private fun PreviewBottomBar(selectedIndex: Int) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = scheme.surfaceContainer,
        contentColor = scheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            listOf("首页", "课表", "作业", "我的").forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) scheme.primaryContainer else Color.Transparent)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Box(
                        modifier = Modifier.size(10.dp).clip(CircleShape)
                            .background(if (selected) scheme.primary else scheme.onSurfaceVariant),
                    )
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 预览用的日程格：中性容器 + 底部语义色条，不再整格铺红色。 */
@Composable
private fun PreviewDayCell(
    weekday: String,
    day: String,
    accent: Color?,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh,
        contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(weekday, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            Text(day, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .width(18.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(accent ?: Color.Transparent),
            )
        }
    }
}

@Composable
private fun PreviewMarkRow(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PreviewCardBlock(
    container: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = container,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { content() }
    }
}

@Composable
private fun PreviewChip(text: String, container: Color, contentColor: Color) {
    Surface(shape = RoundedCornerShape(999.dp), color = container, contentColor = contentColor) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun HomePreview(semantics: MonetSemanticColors) {
    val scheme = MaterialTheme.colorScheme
    PreviewPageScaffold("今日", selectedIndex = 0) {
        PreviewCardBlock {
            Text("本周日程", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PreviewDayCell("一", "1", null, modifier = Modifier.weight(1f))
                PreviewDayCell("二", "2", semantics.deadline.mark, modifier = Modifier.weight(1f))
                PreviewDayCell("三", "3", null, selected = true, modifier = Modifier.weight(1f))
                PreviewDayCell("四", "4", semantics.submitted.mark, modifier = Modifier.weight(1f))
                PreviewDayCell("五", "5", null, modifier = Modifier.weight(1f))
            }
            PreviewMarkRow(semantics.course.mark, "高等数学 · 8:00–9:40")
            PreviewMarkRow(semantics.deadline.mark, "作业截止 · 明天 23:59")
            PreviewMarkRow(semantics.starting.mark, "物理实验 · 即将开始")
        }
        PreviewCardBlock(container = scheme.surfaceContainer) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "数据结构",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.primary,
                )
                PreviewChip("课程平台", semantics.course.container, semantics.course.onContainer)
            }
            Text("实验三：图的遍历", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "11月28日 23:59 截止",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PreviewChip("未提交", semantics.deadline.container, semantics.deadline.onContainer)
                PreviewChip("已提交", semantics.submitted.container, semantics.submitted.onContainer)
            }
        }
        PreviewCardBlock(container = scheme.surfaceContainer) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("期末考试", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                PreviewChip("考试", semantics.exam.container, semantics.exam.onContainer)
            }
            Text("线性代数 · 12月18日 09:00", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(999.dp), color = scheme.primary, contentColor = scheme.onPrimary) {
                Text("主按钮", modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp), style = MaterialTheme.typography.labelMedium)
            }
            Surface(shape = RoundedCornerShape(999.dp), color = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer) {
                Text("容器", modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun AssignmentPreview(semantics: MonetSemanticColors) {
    val scheme = MaterialTheme.colorScheme
    PreviewPageScaffold("作业", selectedIndex = 2) {
        listOf(
            Triple("数据结构", "实验三：图的遍历", false),
            Triple("高等数学", "第七章习题", true),
            Triple("大学物理", "示波器实验报告", false),
        ).forEach { (course, title, submitted) ->
            PreviewCardBlock(container = scheme.surfaceContainer) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        course,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.primary,
                    )
                    if (submitted) {
                        PreviewChip("已提交", semantics.submitted.container, semantics.submitted.onContainer)
                    } else {
                        PreviewChip("未提交", semantics.deadline.container, semantics.deadline.onContainer)
                    }
                }
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "11月28日 23:59 截止",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GradePreview(semantics: MonetSemanticColors) {
    val scheme = MaterialTheme.colorScheme
    PreviewPageScaffold("成绩", selectedIndex = 3) {
        PreviewCardBlock {
            Text("加权平均分", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            Text("87.4", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = scheme.primary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PreviewChip("必修", semantics.course.container, semantics.course.onContainer)
                PreviewChip("实验", semantics.lab.container, semantics.lab.onContainer)
                PreviewChip("考试", semantics.exam.container, semantics.exam.onContainer)
            }
        }
        listOf(
            Triple("数据结构", "92", semantics.submitted),
            Triple("高等数学", "85", semantics.starting),
            Triple("大学物理", "78", semantics.deadline),
        ).forEach { (course, score, tone) ->
            PreviewCardBlock(container = scheme.surfaceContainer) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(course, style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(tone.mark))
                        Text(score, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

// ////////////////////////////////////////////////////////////////
// 主题模式与纯黑
// ////////////////////////////////////////////////////////////////

@Composable
private fun ThemeModeCard(
    themeMode: ThemeMode,
    pureBlack: Boolean,
    darkTheme: Boolean,
    onThemeMode: (ThemeMode) -> Unit,
    onPureBlack: (Boolean) -> Unit,
) {
    SectionCard(title = "主题模式", detail = "浅色与深色各自跟随所选色卡重新生成。") {
        AppleSegmentedControl(
            options = THEME_MODE_LABELS,
            selectedIndex = THEME_MODES.indexOf(themeMode),
            onSelect = { onThemeMode(THEME_MODES[it]) },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("纯黑模式", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (darkTheme) "页面底色压成纯黑，卡片层级保留（适合 OLED 屏）。"
                    else "仅在深色下生效；切到深色后即可看到效果。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = pureBlack, onCheckedChange = onPureBlack, enabled = darkTheme)
        }
    }
}

// ////////////////////////////////////////////////////////////////
// 主题色彩
// ////////////////////////////////////////////////////////////////

@Composable
private fun PaletteCard(
    selectedId: String?,
    darkTheme: Boolean,
    wallpaperColorAvailable: Boolean,
    increasedContrast: Boolean,
    onSelectPalette: (String) -> Unit,
    onSelectWallpaperColor: () -> Unit,
) {
    val rowState = rememberLazyListState()
    val selectedName = MonetPalettes.byId(selectedId)?.name ?: "壁纸取色"
    SectionCard(
        title = "主题色彩",
        detail = "当前：$selectedName。色卡只改变主题色；课程类别色、错误与成功提示不随色卡变化。",
    ) {
        if (increasedContrast) {
            Text(
                "系统「增强对比度」已开启，统一使用高对比配色，色卡暂不生效。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // 横向滑动：15 组色卡不必换行，页面整体仍然一屏放得下。
        LazyRow(
            state = rowState,
            modifier = Modifier
                .fillMaxWidth()
                .desktopTouchScroll(rowState, Orientation.Horizontal)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
        ) {
            if (wallpaperColorAvailable) {
                item(key = "wallpaper") {
                    WallpaperColorSwatch(
                        selected = selectedId == null,
                        onClick = onSelectWallpaperColor,
                    )
                }
            }
            items(MonetPalettes.all, key = { it.id }) { palette ->
                PaletteSwatch(
                    palette = palette,
                    selected = palette.id == selectedId,
                    darkTheme = darkTheme,
                    onClick = { onSelectPalette(palette.id) },
                )
            }
        }
    }
}

@Composable
private fun WallpaperColorSwatch(selected: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(SWATCH_ITEM_WIDTH)
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(modifier = Modifier.size(52.dp), contentAlignment = Alignment.Center) {
            if (selected) {
                Box(
                    modifier = Modifier.size(52.dp).clip(CircleShape)
                        .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                )
            }
            Box(
                modifier = Modifier.size(38.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "系统",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            "壁纸取色",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 色卡按钮：未选中是「主色 + 三色容器」的双色圆点，选中时加主色外环并在对勾上落一个主色实心圆。
 * 预览色跟随当前明暗，用户看到的就是选中后的样子。
 */
@Composable
private fun PaletteSwatch(
    palette: MonetPalette,
    selected: Boolean,
    darkTheme: Boolean,
    onClick: () -> Unit,
) {
    val swatch = palette.swatch(darkTheme)
    Column(
        modifier = Modifier
            .width(SWATCH_ITEM_WIDTH)
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(modifier = Modifier.size(52.dp), contentAlignment = Alignment.Center) {
            if (selected) {
                Box(
                    modifier = Modifier.size(52.dp).clip(CircleShape)
                        .border(2.dp, swatch.primary, CircleShape),
                )
                Box(modifier = Modifier.size(38.dp).clip(CircleShape).background(swatch.primary))
                CheckMark(color = palette.scheme(darkTheme).onPrimary)
            } else {
                Canvas(modifier = Modifier.size(44.dp)) {
                    val radius = size.minDimension / 2f
                    drawCircle(color = swatch.primary, radius = radius)
                    drawArc(
                        color = swatch.tertiaryContainer,
                        startAngle = 0f,
                        sweepAngle = 180f,
                        useCenter = true,
                        topLeft = Offset.Zero,
                        size = size,
                    )
                }
            }
        }
        Text(
            text = palette.name,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 自绘对勾（项目不引入 material-icons）。 */
@Composable
private fun CheckMark(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.22f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.72f)
            lineTo(w * 0.78f, h * 0.30f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

// ////////////////////////////////////////////////////////////////
// 设置页入口
// ////////////////////////////////////////////////////////////////

/** 设置页最上方的外观入口：显示当前色卡与主题模式，点进去是独立的外观页。 */
@Composable
internal fun AppearanceEntryCard(
    paletteId: String?,
    dynamicColorEnabled: Boolean,
    wallpaperColorAvailable: Boolean,
    theme: String,
    pureBlack: Boolean,
    onClick: () -> Unit,
) {
    val selectedId = selectedPaletteId(paletteId, dynamicColorEnabled, wallpaperColorAvailable)
    val palette = MonetPalettes.byId(selectedId)
    val darkTheme = ThemeMode.fromSetting(theme).isDark(isSystemInDarkTheme())
    val summary = buildString {
        append(palette?.name ?: "壁纸取色")
        append(" · ")
        append(
            when (ThemeMode.fromSetting(theme)) {
                ThemeMode.SYSTEM -> "跟随系统"
                ThemeMode.LIGHT -> "浅色"
                ThemeMode.DARK -> "深色"
            },
        )
        if (pureBlack && darkTheme) append(" · 纯黑")
    }
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectable(selected = false, role = Role.Button, onClick = onClick)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (palette != null) {
                val swatch = palette.swatch(darkTheme)
                Canvas(modifier = Modifier.size(36.dp)) {
                    val radius = size.minDimension / 2f
                    drawCircle(color = swatch.primary, radius = radius)
                    drawArc(
                        color = swatch.tertiaryContainer,
                        startAngle = 0f,
                        sweepAngle = 180f,
                        useCenter = true,
                        topLeft = Offset.Zero,
                        size = size,
                    )
                }
            } else {
                Box(
                    modifier = Modifier.size(36.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("外观", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ChevronGlyph(color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ChevronGlyph(color: Color) {
    Canvas(modifier = Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.38f, h * 0.22f)
            lineTo(w * 0.66f, h * 0.5f)
            lineTo(w * 0.38f, h * 0.78f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
