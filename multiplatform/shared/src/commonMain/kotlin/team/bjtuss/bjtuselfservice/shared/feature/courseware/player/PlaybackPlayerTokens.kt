package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 播放器 chrome 的视觉规格（Wave 6，参考 B 站/PiliPlus 比例，不搬资源）。
 *
 * 这里只放“画在视频上的技术性表面”：黑底、压暗遮罩、渐变、白色前景与进度条几何。
 * 强调色（进度、选中、焦点）一律取 [playbackAccent]（`MaterialTheme.colorScheme.primary`），
 * 不在本文件写死任何品牌粉/蓝，遵守 `DESIGN.md` §9。
 */
internal object PlaybackPlayerTokens {
    /** 画面区底色 `#000`，与视频 letterbox 一致。 */
    val videoBackground = Color(0xFF000000)

    /** 控制层压暗遮罩 `0x99000000`。 */
    val scrim = Color(0x99000000)

    /** 顶部/底部渐变的深色端 `0xBF000000`，另一端同色 alpha 0。 */
    val gradient = Color(0xBF000000)

    /** HUD / 时间气泡底色 `0x88000000`。 */
    val hudSurface = Color(0x88000000)

    /** 进度条未缓冲的轨道 `0x33FFFFFF`。 */
    val track = Color(0x33FFFFFF)

    val foreground = Color(0xFFFFFFFF)
    val foregroundSecondary = Color(0xB3FFFFFF)

    /** 进度条高 3.5.dp；拇指 7.dp，拖动时放大到 9.dp。 */
    val progressTrack = 3.5.dp
    val progressThumb = 7.dp
    val progressThumbDragging = 9.dp

    /** 进度条的绘制高度（含上方时间气泡的余量）。 */
    val progressCanvasHeight = 38.dp

    /** 进度条的触区高度：比轨道高得多，方便手指按到。 */
    val progressTouchHeight = 32.dp

    /** HUD 圆角 16.dp；纯数值气泡用 64.dp 胶囊。 */
    val hudRadius = 16.dp
    val hudPillRadius = 64.dp

    /** 字号 13 / 12.sp。 */
    val textSize = 13.sp
    val captionSize = 12.sp

    /** 间距 8 / 12 / 16.dp。 */
    val gapSmall = 8.dp
    val gapMedium = 12.dp
    val gapLarge = 16.dp

    /** 图标 20.dp 自绘；中央键视觉 32.dp。 */
    val iconSize = 20.dp
    val centerVisual = 32.dp
    val centerRing = 34.dp
    val bufferingRing = 56.dp

    /** 触区 48.dp。 */
    val touchTarget = 48.dp

    /** 播放器返回键距安全区 16.dp。 */
    val edgeMargin = 16.dp

    val topBarMinHeight = 96.dp
    val bottomBarMinHeight = 88.dp
    val lockInset = 8.dp
    val menuWidth = 248.dp

    /** 控制层 3 秒自动隐藏；HUD 1 秒后消失；淡入淡出 180ms。 */
    const val controlsAutoHideMillis = 3_000L
    const val hintMillis = 1_000L
    const val fadeMillis = 180
    const val slideMillis = 220
}

/** 唯一的强调色来源：主题主色（禁止写死 B 站粉/蓝）。 */
@Composable
internal fun playbackAccent(): Color = MaterialTheme.colorScheme.primary
