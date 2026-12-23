package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.feature.publicdata.PublicDataActivityTheme
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.LocalPublicDataActivityPalette
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard

@Composable
internal fun HomeCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val christmas = LocalPublicDataActivityPalette.current?.theme == PublicDataActivityTheme.CHRISTMAS
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(ExpressiveCorners.group),
        color = if (christmas) lerp(colors.contentCard, colors.secondaryContainer, 0.65f) else colors.contentCard,
    ) {
        Column {
            ChristmasLights()
            content()
        }
    }
}

@Composable
internal fun ChristmasLights() {
    val palette = LocalPublicDataActivityPalette.current ?: return
    if (palette.theme != PublicDataActivityTheme.CHRISTMAS) return
    val bulbs = listOf(palette.cardAccent, palette.decorationSecondary, palette.decoration, palette.onCardContainer)
    Canvas(Modifier.fillMaxWidth().height(16.dp)) {
        val count = (size.width / 23.dp.toPx()).toInt().coerceAtLeast(6)
        var previous = Offset.Zero
        for (index in 0..count) {
            val t = index.toFloat() / count
            val anchor = Offset(size.width * t, size.height * 0.48f * kotlin.math.abs(kotlin.math.sin(2 * kotlin.math.PI * t)).toFloat())
            drawLine(palette.cardContainer, previous, anchor, 1.5.dp.toPx())
            previous = anchor
            if (index == 0 || index == count) continue
            val bulb = anchor + Offset(0f, 3.dp.toPx())
            drawCircle(palette.cardContainer, 3.8.dp.toPx(), bulb)
            drawCircle(bulbs[index % bulbs.size], 3.dp.toPx(), bulb)
        }
    }
}
