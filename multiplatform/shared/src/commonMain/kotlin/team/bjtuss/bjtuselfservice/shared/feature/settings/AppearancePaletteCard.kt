package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalette
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalettes

/** 每行色卡数；8 组色卡在窄窗口下正好两行。 */
private const val PALETTE_COLUMNS = 4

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

/**
 * 外观卡片：选色卡（全部平台）+「壁纸取色」（仅 Android 12 及以上）。
 *
 * 壁纸取色与色卡是同一组单选项：选中色卡即关闭壁纸取色，选中壁纸取色即清空色卡，
 * 因此不会出现「开了动态取色却看不出效果」的矛盾开关。
 */
@Composable
internal fun AppearancePaletteCard(
    paletteId: String?,
    dynamicColorEnabled: Boolean,
    wallpaperColorAvailable: Boolean,
    increasedContrast: Boolean,
    onSelectWallpaperColor: () -> Unit,
    onSelectPalette: (String) -> Unit,
) {
    val selectedId = selectedPaletteId(paletteId, dynamicColorEnabled, wallpaperColorAvailable)
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("外观", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "选择应用配色；浅色/深色仍跟随系统。课程类别色、错误与成功提示的颜色不受影响。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (increasedContrast) {
                Text(
                    "系统「增强对比度」已开启，统一使用高对比配色，色卡暂不生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (wallpaperColorAvailable) {
                    WallpaperColorRow(
                        selected = selectedId == null,
                        onClick = onSelectWallpaperColor,
                    )
                }
                MonetPalettes.all.chunked(PALETTE_COLUMNS).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row.forEach { palette ->
                            PaletteTile(
                                palette = palette,
                                selected = palette.id == selectedId,
                                onClick = { onSelectPalette(palette.id) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(PALETTE_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun WallpaperColorRow(selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SwatchRing(selected = selected) {
            Box(
                modifier = Modifier.size(40.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "系统",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "壁纸取色",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(
                "跟随系统壁纸颜色（Material You）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (selected) CheckMark(color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun PaletteTile(
    palette: MonetPalette,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 预览跟随当前深浅色：用户看到的就是选中后的样子。
    val scheme = palette.scheme(isSystemInDarkTheme())
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SwatchRing(selected = selected) {
            Box(modifier = Modifier.size(40.dp).clip(CircleShape).background(scheme.primary)) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(scheme.tertiary),
                )
                if (selected) {
                    CheckMark(
                        color = scheme.onPrimary,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
        }
        Text(
            text = palette.name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

/** 选中态描边；未选中时占位保持各色卡尺寸一致。 */
@Composable
private fun SwatchRing(selected: Boolean, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .then(
                if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) { content() }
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
