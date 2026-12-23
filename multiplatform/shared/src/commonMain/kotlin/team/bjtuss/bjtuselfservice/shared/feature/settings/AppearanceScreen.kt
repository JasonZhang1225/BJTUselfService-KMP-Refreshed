package team.bjtuss.bjtuselfservice.shared.feature.settings

import team.bjtuss.bjtuselfservice.shared.feature.common.expressiveToggle
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.common.expressivePress
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.WindowMaterialSupport
import team.bjtuss.bjtuselfservice.shared.accessibleAlpha
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.platformWindowMaterialSupport
import team.bjtuss.bjtuselfservice.shared.feature.common.ConnectedChoiceRow
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveShapeMark
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveStatusIndicator
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardRow
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardOuterRadius
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardShape
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollColumn
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalette
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalettes
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetShapeFamily
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetVariant
import team.bjtuss.bjtuselfservice.shared.feature.theme.SemanticRole
import team.bjtuss.bjtuselfservice.shared.feature.theme.ThemeMode
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataActivityCard
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataActivityTheme
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.debugPreviewPublicDataActivity
import team.bjtuss.bjtuselfservice.shared.feature.theme.LocalPublicDataActivityPalette
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.publicDataActivityPalette
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsChevron
import team.bjtuss.bjtuselfservice.shared.feature.theme.isDarkSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.heroCardColors
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.feature.theme.rememberContentMotion
import team.bjtuss.bjtuselfservice.shared.feature.theme.resolveColorScheme

/** No palette ID represents wallpaper colors on supported devices, or the brand theme elsewhere. */
internal fun selectedPaletteId(
    paletteId: String?,
    dynamicColorEnabled: Boolean,
    wallpaperColorAvailable: Boolean,
): String? = when {
    MonetPalettes.byId(paletteId) != null -> paletteId
    wallpaperColorAvailable && dynamicColorEnabled -> null
    else -> MonetPalettes.BRAND_ID
}

internal data class PreviewAnchorContent(
    val label: String,
    val value: String,
    val title: String,
    val detail: String,
)

internal data class PreviewEventContent(
    val position: GroupedCardPosition,
    val title: String,
    val detail: String,
    val role: SemanticRole? = null,
)

internal enum class PreviewPage(
    val label: String,
    val summary: String,
    val anchor: PreviewAnchorContent,
    val events: List<PreviewEventContent>,
) {
    HOME(
        "首页",
        "下一节课 18 分钟后开始，2 项作业即将截止",
        PreviewAnchorContent("下一节课", "18 分钟", "概率论与数理统计", "10:10 · 思源楼"),
        listOf(
            PreviewEventContent(GroupedCardPosition.FIRST, "48 小时内截止", "2 项", SemanticRole.DEADLINE),
            PreviewEventContent(GroupedCardPosition.LAST, "今天已完成", "1 项", SemanticRole.SUBMITTED),
        ),
    ),
    ASSIGNMENT(
        "作业",
        "2 项待完成，1 项已完成",
        PreviewAnchorContent("未来 48 小时", "2 项", "待完成作业", "最近截止 20:00"),
        listOf(
            PreviewEventContent(GroupedCardPosition.FIRST, "算法设计 · 练习三", "今晚截止", SemanticRole.DEADLINE),
            PreviewEventContent(GroupedCardPosition.LAST, "线性代数 · 第四章", "已完成", SemanticRole.SUBMITTED),
        ),
    ),
    GRADE(
        "成绩",
        "样例加权平均分 91.6，12 门参与统计",
        PreviewAnchorContent("加权平均分", "91.6", "12 门参与统计", "本学期"),
        listOf(
            PreviewEventContent(GroupedCardPosition.FIRST, "程序设计", "96", SemanticRole.SUBMITTED),
            PreviewEventContent(GroupedCardPosition.LAST, "概率论与数理统计", "92"),
        ),
    ),
}

/**
 * 预览锚点卡与真实成绩页 Hero 卡（`GradeHeroAnchorPreview`）使用同一套成对 token：
 * 容器 [background] 是 `heroCard`（`primaryContainer`），前景必须是配对的 `onPrimaryContainer`；
 * 角标与成绩页 Hero 卡上的筛选 pill 一致，走 `contentCard` / `onSurface`。
 */
@Immutable
internal data class PreviewAnchorPalette(
    val background: Color,
    val foreground: Color,
    val badgeBackground: Color,
    val badgeForeground: Color,
)

internal fun previewAnchorPalette(scheme: ColorScheme): PreviewAnchorPalette {
    // 与成绩页 Hero 卡（`GradeHeroAnchorPreview`）共用主题层的成对 token，不在预览里另起一套。
    val anchor = scheme.heroCardColors
    return PreviewAnchorPalette(
        background = anchor.container,
        foreground = anchor.content,
        badgeBackground = scheme.contentCard,
        badgeForeground = scheme.onSurface,
    )
}

/** 预览条目与真实列表行一致：`contentCard` 底 + `onSurface` 标题；语义色按实际卡片底求解。 */
@Immutable
internal data class PreviewEventPalette(
    val background: Color,
    val title: Color,
    val detail: Color,
    val mark: Color?,
)

internal fun previewEventPalette(scheme: ColorScheme, role: SemanticRole?): PreviewEventPalette {
    val background = scheme.contentCard
    val tone = role?.toneOn(background)
    return PreviewEventPalette(
        background = background,
        title = scheme.onSurface,
        detail = tone?.text ?: scheme.onSurface,
        mark = tone?.mark,
    )
}

/** 与成绩页 Hero 卡说明文字一致的次级前景透明度；减少透明度时由 [accessibleAlpha] 退回实色。 */
internal const val PREVIEW_ANCHOR_MUTED_ALPHA = 0.78f

private val ThemeMode.label: String
    get() = when (this) {
        ThemeMode.SYSTEM -> "跟随系统"
        ThemeMode.LIGHT -> "浅色"
        ThemeMode.DARK -> "深色"
    }

private enum class LoadingDemo(val label: String) { INDETERMINATE("未知进度"), DETERMINATE("已知进度") }

private enum class ActivityPreviewOption(val label: String, val themeId: String?) {
    FOLLOW("跟随线上", null),
    CHRISTMAS("圣诞", PublicDataActivityTheme.CHRISTMAS.wireId),
    CHANGJINHU("长津湖纪念", PublicDataActivityTheme.CHANGJINHU.wireId),
    ;

    val theme: PublicDataActivityTheme? get() = PublicDataActivityTheme.fromWire(themeId)
}

@Composable
internal fun AppearanceScreen(
    model: SettingsScreenModel,
    wallpaperColorAvailable: Boolean,
    increasedContrast: Boolean,
    modifier: Modifier = Modifier,
    debugActivityPreviewAvailable: Boolean = currentPlatform().isDebugBuild,
) {
    val state by model.state.collectAsState()
    val preferences = state.preferences
    val themeMode = ThemeMode.fromSetting(preferences.theme)
    val dark = themeMode.isDark(isSystemInDarkTheme())
    val selectedId = selectedPaletteId(preferences.paletteId, preferences.dynamicColor, wallpaperColorAvailable)
    val variant = preferences.paletteVariant
    val previewActivityTheme = PublicDataActivityTheme.fromWire(state.activityThemePreviewId)
    var page by remember { mutableStateOf(PreviewPage.HOME) }
    val previewScheme = resolveColorScheme(
        preferences.paletteId, dark, preferences.dynamicColor, increasedContrast, preferences.pureBlack, variant,
        activityTheme = previewActivityTheme,
    )
    val wallpaperScheme = if (wallpaperColorAvailable) {
        resolveColorScheme(
            paletteId = null,
            darkTheme = dark,
            dynamicColorEnabled = true,
            increasedContrast = increasedContrast,
            pureBlack = preferences.pureBlack,
            paletteVariant = variant,
        )
    } else null
    val scroll = rememberScrollState()

    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= 740.dp
        val edge = if (wide) ExpressiveSpacing.wideEdge else ExpressiveSpacing.compactEdge
        TopScrollColumn(
            state = scroll,
            modifier = Modifier.fillMaxSize().desktopTouchScroll(scroll),
            contentPadding = PaddingValues(
                start = edge,
                end = edge,
                top = LocalTopBarClearance.current + 12.dp,
                bottom = LocalBottomBarClearance.current + 16.dp,
            ),
        ) {
            val stage: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ConnectedChoiceRow(PreviewPage.entries, page, PreviewPage::label, { page = it })
                        PreviewStage(page, previewScheme)
                    }
                    PaletteGrid(
                        selectedId = selectedId,
                        dark = dark,
                        pureBlack = preferences.pureBlack,
                        variant = variant,
                        wallpaperScheme = wallpaperScheme,
                        onPalette = model::setPalette,
                        onWallpaper = model::setWallpaperColor,
                    )
                }
            }
            val controls: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(ExpressiveSpacing.group)) {
                    ThemeControls(themeMode, preferences.pureBlack, dark, model::setThemeMode, model::setPureBlack)
                    if (currentPlatform().family != PlatformFamily.IOS) {
                        AppearanceSwitch(
                            title = "液态玻璃",
                            description = "关闭后，顶栏和底栏使用实色",
                            checked = preferences.liquidGlassEnabled,
                            onCheckedChange = model::setLiquidGlassEnabled,
                        )
                    }
                    WindowMaterialSwitch(
                        support = platformWindowMaterialSupport(),
                        checked = preferences.windowMaterialEnabled,
                        onCheckedChange = model::setWindowMaterialEnabled,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("配色风格", style = MaterialTheme.typography.titleSmall)
                        ConnectedChoiceRow(MonetVariant.entries, variant, MonetVariant::label, model::setPaletteVariant)
                        when {
                            increasedContrast -> Text("当前由系统增强对比度决定配色", style = MaterialTheme.typography.bodySmall)
                            selectedId == null -> Text("选用色卡后会应用此风格", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (debugActivityPreviewAvailable) {
                        ActivityThemePreviewControls(
                            previewTheme = previewActivityTheme,
                            preferences = preferences,
                            dark = dark,
                            increasedContrast = increasedContrast,
                            onSelect = model::setActivityThemePreview,
                        )
                    }
                    if (state.saveFailed) Text("外观设置保存失败，请重试", color = MaterialTheme.colorScheme.error)
                    MotionDemo()
                }
            }
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Box(Modifier.weight(1.08f)) { stage() }
                    Box(Modifier.weight(1f)) { controls() }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    stage()
                    controls()
                }
            }
        }
    }
}

@Composable
private fun ActivityThemePreviewControls(
    previewTheme: PublicDataActivityTheme?,
    preferences: team.bjtuss.bjtuselfservice.shared.cache.AppPreferences,
    dark: Boolean,
    increasedContrast: Boolean,
    onSelect: (String?) -> Unit,
) {
    val selected = ActivityPreviewOption.entries.firstOrNull { it.theme == previewTheme } ?: ActivityPreviewOption.FOLLOW
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("活动主题预览（Debug）", style = MaterialTheme.typography.titleSmall)
        ConnectedChoiceRow(
            options = ActivityPreviewOption.entries,
            selected = selected,
            label = ActivityPreviewOption::label,
            onSelect = { option -> onSelect(option.themeId) },
        )
        Text(
            "仅临时覆盖当前预览，不改已保存的色卡、壁纸取色或自定义配色。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (previewTheme != null) {
            val scheme = resolveColorScheme(
                preferences.paletteId,
                dark,
                preferences.dynamicColor,
                increasedContrast,
                preferences.pureBlack,
                preferences.paletteVariant,
                activityTheme = previewTheme,
            )
            val palette = publicDataActivityPalette(previewTheme, scheme.isDarkSurface)
            CompositionLocalProvider(LocalPublicDataActivityPalette provides palette) {
                MaterialExpressiveTheme(colorScheme = scheme) {
                    PublicDataActivityCard(
                        activity = debugPreviewPublicDataActivity(previewTheme),
                        themeApplied = true,
                        onDismissTheme = { onSelect(null) },
                        onRestoreTheme = { onSelect(previewTheme.wireId) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PreviewStage(page: PreviewPage, scheme: ColorScheme) {
    val motion = rememberContentMotion()
    // Keep the foreground readable when changing between light and dark. Color fades stay within each mode.
    val canvas = key(scheme.isDarkSurface) {
        val color by animateColorAsState(scheme.pageCanvas, motion.scheme.slowEffectsSpec(), label = "preview canvas")
        color
    }
    MaterialExpressiveTheme(colorScheme = scheme) {
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("appearance-preview"),
            shape = MaterialTheme.shapes.extraLarge,
            color = canvas,
            contentColor = scheme.onBackground,
            border = BorderStroke(0.5.dp, scheme.outlineVariant.copy(alpha = 0.28f)),
        ) {
            Crossfade(
                targetState = page,
                animationSpec = motion.scheme.fastEffectsSpec(),
                label = "preview scene",
            ) { target ->
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 236.dp).padding(12.dp)
                        .clearAndSetSemantics { contentDescription = target.summary },
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                ) {
                    val anchor = target.anchor
                    PreviewAnchor(
                        anchor.label, anchor.value, anchor.title, anchor.detail,
                        modifier = Modifier.testTag("appearance-preview-anchor"),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(ExpressiveSpacing.connection)) {
                        target.events.forEach { event ->
                            PreviewEvent(event.position, event.title, event.detail, event.role)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PreviewAnchor(
    label: String,
    value: String,
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
) {
    val palette = previewAnchorPalette(MaterialTheme.colorScheme)
    val type = MaterialTheme.typography
    val muted = palette.foreground.accessibleAlpha(PREVIEW_ANCHOR_MUTED_ALPHA)
    GroupedCardRow(GroupedCardPosition.SINGLE, modifier = modifier, color = palette.background) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(label, style = type.labelLargeEmphasized, color = muted)
            Text(value, style = type.displaySmallEmphasized, color = palette.foreground)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val chip: @Composable () -> Unit = {
                    Text(
                        detail, Modifier.clip(ExpressiveCorners.capsule).background(palette.badgeBackground)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        color = palette.badgeForeground, style = type.labelMedium,
                    )
                }
                if (maxWidth / LocalDensity.current.fontScale < 280.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(title, style = type.titleSmall, color = palette.foreground)
                        chip()
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(title, Modifier.weight(1f), style = type.titleSmall, color = palette.foreground)
                        chip()
                    }
                }
            }
        }
    }
}

@Composable
internal fun PreviewEvent(position: GroupedCardPosition, title: String, detail: String, role: SemanticRole? = null) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val palette = remember(colors, role) { previewEventPalette(colors, role) }
    GroupedCardRow(position, color = palette.background) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
                when (role) {
                    SemanticRole.DEADLINE -> Box(
                        Modifier.fillMaxWidth().height(4.dp).background(palette.mark!!, ExpressiveCorners.capsule),
                    )
                    SemanticRole.SUBMITTED -> CheckGlyph(palette.mark!!, Modifier.size(16.dp))
                    else -> Unit
                }
            }
            Text(title, Modifier.weight(1f), style = type.bodyMedium, color = palette.title)
            Text(detail, style = type.labelLargeEmphasized, color = palette.detail)
        }
    }
}

private data class PaletteGridEntry(
    val key: String,
    val tag: String,
    val name: String,
    val family: MonetShapeFamily,
    val scheme: ColorScheme,
    val selected: Boolean,
    val onClick: () -> Unit,
)

@Composable
private fun PaletteGrid(
    selectedId: String?,
    dark: Boolean,
    pureBlack: Boolean,
    variant: MonetVariant,
    wallpaperScheme: ColorScheme?,
    onPalette: (String) -> Unit,
    onWallpaper: () -> Unit,
) {
    val selected = MonetPalettes.byId(selectedId)
    val entries = buildList {
        if (wallpaperScheme != null) {
            add(
                PaletteGridEntry(
                    key = "wallpaper",
                    tag = "appearance-palette-wallpaper",
                    name = "壁纸取色",
                    family = MonetShapeFamily.BURST,
                    scheme = wallpaperScheme,
                    selected = selectedId == null,
                    onClick = onWallpaper,
                ),
            )
        }
        MonetPalettes.all.forEach { palette ->
            add(
                PaletteGridEntry(
                    key = palette.id,
                    tag = "appearance-palette-${palette.id}",
                    name = palette.name,
                    family = palette.family,
                    scheme = palette.scheme(dark, pureBlack, variant),
                    selected = palette.id == selectedId,
                    onClick = { onPalette(palette.id) },
                ),
            )
        }
    }
    // 16 项（含壁纸取色）排 4×4；15 项（无壁纸取色）排 3 横行 × 5 纵列。
    val columns = if (wallpaperScheme != null) 4 else 5

    Column(
        modifier = Modifier.fillMaxWidth().testTag("appearance-palette-rail"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("主题配色", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(
                text = selected?.name ?: "壁纸取色",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
            val gap = if (maxWidth >= 380.dp) 8.dp else 6.dp
            val tileWidth = (maxWidth - gap * (columns - 1)) / columns
            val compactTile = tileWidth < 66.dp
            val tileHeight = if (tileWidth >= 82.dp) 54.dp else 50.dp
            val rows = entries.chunked(columns)
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                rows.forEach { rowEntries ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        rowEntries.forEach { entry ->
                            key(entry.key) {
                                PaletteTile(
                                    name = entry.name,
                                    family = entry.family,
                                    scheme = entry.scheme,
                                    selected = entry.selected,
                                    compact = compactTile,
                                    tileHeight = tileHeight,
                                    onClick = entry.onClick,
                                    modifier = Modifier.weight(1f).testTag(entry.tag),
                                )
                            }
                        }
                        repeat(columns - rowEntries.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaletteTile(
    name: String,
    family: MonetShapeFamily,
    scheme: ColorScheme,
    selected: Boolean,
    compact: Boolean,
    tileHeight: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = MaterialTheme.shapes.medium
    val markSize = if (compact) 28.dp else 32.dp
    val dotWidth = if (compact) 10.dp else 11.dp
    val dotHeight = if (compact) 22.dp else 25.dp
    Row(
        modifier
            .height(tileHeight)
            .heightIn(min = ExpressiveSpacing.touchTarget)
            .selectable(selected, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = onClick)
            .expressivePress(interaction, shape, ExpressivePressSize.CONTROL, ink = scheme.onSurface)
            .background(scheme.contentCard, shape)
            .border(if (selected) 2.dp else 1.dp, if (selected) scheme.primary else scheme.outline, shape)
            .semantics { contentDescription = name }
            .padding(horizontal = if (compact) 3.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp, Alignment.CenterHorizontally),
    ) {
        ExpressiveShapeMark(family, selected, scheme.primary, scheme.onPrimary, Modifier.size(markSize))
        Canvas(Modifier.size(dotWidth, dotHeight)) {
            val radius = size.width / 2f
            drawCircle(scheme.secondary, radius, Offset(radius, radius))
            drawCircle(scheme.tertiary, radius, Offset(radius, size.height - radius))
        }
    }
}

@Composable
private fun ThemeControls(
    themeMode: ThemeMode,
    pureBlack: Boolean,
    dark: Boolean,
    onThemeMode: (ThemeMode) -> Unit,
    onPureBlack: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("主题模式", style = MaterialTheme.typography.titleSmall)
        ConnectedChoiceRow(ThemeMode.entries, themeMode, { it.label }, onThemeMode)
        AppearanceSwitch("纯黑模式", "深色主题下生效".takeUnless { dark }, pureBlack, onPureBlack)
    }
}

/**
 * 桌面端原生窗口材质开关。
 *
 * macOS 与 Windows 11 使用各自平台的文案；Windows 10/旧版 Windows 11 显示置灰项并说明
 * 系统版本要求，避免用户误以为功能损坏。移动端不显示。
 */
@Composable
private fun WindowMaterialSwitch(
    support: WindowMaterialSupport,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    when (support) {
        WindowMaterialSupport.MACOS_VIBRANCY -> AppearanceSwitch(
            title = "侧边栏背景模糊",
            description = "让左侧导航栏透出桌面壁纸的实时模糊，右侧内容保持实色",
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag("appearance-window-material"),
        )
        WindowMaterialSupport.WINDOWS_MICA -> AppearanceSwitch(
            title = "窗口云母效果",
            description = "Windows 11 云母材质；侧栏叠加主题色遮罩，右侧内容保持实色",
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag("appearance-window-material"),
        )
        WindowMaterialSupport.WINDOWS_MICA_UNAVAILABLE -> AppearanceSwitch(
            title = "窗口云母效果",
            description = "需要 Windows 11 22H2 或更高版本",
            checked = false,
            onCheckedChange = {},
            enabled = false,
            modifier = Modifier.testTag("appearance-window-material"),
        )
        WindowMaterialSupport.NONE -> Unit
    }
}

@Composable
private fun AppearanceSwitch(
    title: String,
    description: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    GroupedCardRow(GroupedCardPosition.SINGLE, modifier = modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = ExpressiveSpacing.touchTarget)
                .expressiveToggle(
                    value = checked,
                    shape = groupedCardShape(
                        GroupedCardPosition.SINGLE,
                        groupedCardOuterRadius(GroupedCardPosition.SINGLE),
                        ExpressiveCorners.connection,
                    ),
                    role = Role.Switch,
                    enabled = enabled,
                    onValueChange = onCheckedChange,
                )
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (description != null) {
                    Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}

@Composable
private fun MotionDemo() {
    var demo by remember { mutableStateOf(LoadingDemo.INDETERMINATE) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    LaunchedEffect(running, demo) {
        if (running && demo == LoadingDemo.DETERMINATE) {
            progress = 0f
            repeat(8) { step ->
                delay(240)
                progress = (step + 1) / 8f
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("动效体验", style = MaterialTheme.typography.titleSmall)
        ConnectedChoiceRow(LoadingDemo.entries, demo, LoadingDemo::label, { demo = it })
        GroupedCardRow(GroupedCardPosition.SINGLE) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (running) {
                    ExpressiveStatusIndicator(
                        label = if (demo == LoadingDemo.DETERMINATE) "样例加载进度" else "样例加载中",
                        modifier = Modifier.testTag("appearance-demo-indicator"),
                        progress = if (demo == LoadingDemo.DETERMINATE) ({ progress }) else null,
                        contained = true,
                    )
                } else {
                    ExpressiveShapeMark(
                        MonetShapeFamily.COOKIE, true, MaterialTheme.colorScheme.secondaryContainer,
                        MaterialTheme.colorScheme.onSecondaryContainer, Modifier.padding(6.dp).size(36.dp),
                        showCheck = false,
                    )
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (running) {
                        val status = if (demo == LoadingDemo.DETERMINATE) "${(progress * 100).toInt()}%" else "样例加载中"
                        Text(status, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge)
                    } else {
                        TextButton(onClick = { running = true }) { Text("演示加载") }
                    }
                }
                TextButton(
                    onClick = {
                        running = false
                        progress = 0f
                        demo = LoadingDemo.INDETERMINATE
                    },
                    enabled = running || demo != LoadingDemo.INDETERMINATE,
                ) { Text("重置") }
            }
        }
    }
}

@Composable
internal fun AppearanceEntryCard(
    paletteId: String?,
    dynamicColorEnabled: Boolean,
    wallpaperColorAvailable: Boolean,
    theme: String,
    pureBlack: Boolean,
    paletteVariant: MonetVariant = MonetVariant.STANDARD,
    onClick: () -> Unit,
) {
    val selectedId = selectedPaletteId(paletteId, dynamicColorEnabled, wallpaperColorAvailable)
    val palette: MonetPalette? = MonetPalettes.byId(selectedId)
    val mode = ThemeMode.fromSetting(theme)
    val dark = mode.isDark(isSystemInDarkTheme())
    val colors = MaterialTheme.colorScheme
    val summary = buildString {
        append(palette?.name ?: "壁纸取色")
        if (palette != null && paletteVariant != MonetVariant.STANDARD) append(" · " + paletteVariant.label)
        append(" · ")
        append(mode.label)
        if (pureBlack && dark) append(" · 纯黑")
    }
    GroupedCardRow(GroupedCardPosition.SINGLE, color = colors.contentCard, onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 当前色卡的小几何纸片：纸面颜色直接取当前配色主色，一眼看出正在用哪一套。
            ExpressiveShapeMark(
                palette?.family ?: MonetShapeFamily.BURST, true, colors.primary, colors.onPrimary, Modifier.size(40.dp),
                showCheck = false,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("外观", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            SettingsChevron(colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun CheckGlyph(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val path = Path().apply {
            moveTo(size.width * .18f, size.height * .52f)
            lineTo(size.width * .42f, size.height * .74f)
            lineTo(size.width * .84f, size.height * .29f)
        }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
