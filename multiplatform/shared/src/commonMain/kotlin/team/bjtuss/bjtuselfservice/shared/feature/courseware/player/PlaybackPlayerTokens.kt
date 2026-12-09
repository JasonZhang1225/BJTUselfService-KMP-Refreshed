package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 播放器前端视觉规格（Wave 6，代码级对标 PiliPlus `view.dart` / `app_bar_ani.dart` / `bottom_control.dart`）。
 *
 * 画在视频上的技术性表面全部使用纯黑与半透明黑，强调色（进度条、当前倍速、当前画面/声音）
 * 一律取 [playbackAccent]（遵循主题色系统）。
 */
internal object PlaybackPlayerTokens {
    /** 画面区底色 `#000000`。 */
    val videoBackground = Color(0xFF000000)

    /** 面板 / 错误卡片深色底 `0xCC000000`（PiliPlus PopupMenu `Colors.black.withValues(alpha: 0.8)`）。 */
    val panelSurface = Color(0xCC000000)

    /** 错误态/遮罩底色 `0x99000000`。 */
    val scrim = Color(0x99000000)

    /** 「更多」侧边抽屉的遮罩层。 */
    val drawerScrim = Color(0x66000000)

    /** 「更多」侧边抽屉的暗色半透明底；视频在抽屉后仍隐约可见。 */
    val drawerSurface = Color(0xEE0D0D12)

    /** 顶部/底部渐变深色端 `0xBF000000`（PiliPlus `AppBarAni`）。 */
    val gradient = Color(0xBF000000)

    /** 长按倍速 / 拖动进度 / 亮度 / 音量胶囊底色 `0x88000000`（PiliPlus `view.dart`）。 */
    val hudSurface = Color(0x88000000)

    /** 全屏锁屏按钮底色 `0x45000000`（PiliPlus `view.dart:1792`）。 */
    val lockSurface = Color(0x45000000)

    /** 进度条未缓冲轨道 `0x33FFFFFF`（PiliPlus `bottom_control.dart:105`）。 */
    val track = Color(0x33FFFFFF)

    /** 左右双击快退快进渐变色端 `0x88767676`（PiliPlus `backward_seek.dart:60`）。 */
    val quickSeekGradient = Color(0x88767676)

    val foreground = Color(0xFFFFFFFF)
    /** 总时长与次级文字 `#D0D0D0`（PiliPlus `_RenderVideoTime._durationColor`）。 */
    val foregroundSecondary = Color(0xFFD0D0D0)

    /** 进度条几何（PiliPlus `bottom_control.dart:109-111` & `view.dart:1725-1726`）。 */
    val progressTrack = 3.5.dp
    val progressThumbRadius = 7.dp
    val progressThumbGlowRadius = 22.dp
    val miniProgressThumbRadius = 2.5.dp
    val progressTouchHeight = 28.dp

    /** 圆角（PiliPlus：`longPressStatus` 16dp，锁按钮 8dp，时间/音量/亮度 64dp 胶囊）。 */
    val hudRadius = 16.dp
    val hudPillRadius = 64.dp
    val lockRadius = 8.dp
    val panelRadius = 12.dp

    /** 字号（PiliPlus：标题 16sp，底栏按钮/HUD 13sp，时间胶囊 12sp，双行时间 11sp）。 */
    val titleSize = 16.sp
    val textSize = 13.sp
    val captionSize = 12.sp
    val compactTimeSize = 11.sp

    /** 间距与尺寸。 */
    val gapSmall = 8.dp
    val gapMedium = 12.dp
    val gapLarge = 16.dp
    val iconSize = 20.dp
    val fullscreenIconSize = 24.dp
    val lockIconSize = 16.dp
    val quickSeekIconSize = 24.dp
    val touchTarget = 44.dp
    val edgeMargin = 12.dp
    val lockInset = 24.dp
    val bufferingRing = 48.dp

    /** 动效与自动隐藏时长（严格对标 PiliPlus）。 */
    const val controlsAutoHideMillis = 3_000L
    const val hintMillis = 1_000L
    /** PiliPlus `AnimationController(duration: 100ms)` 干脆滑入滑出。 */
    const val slideMillis = 100
    /** PiliPlus `AnimatedOpacity(duration: 150ms)` HUD 淡入淡出。 */
    const val hudFadeMillis = 150
    /** 「更多」侧边抽屉滑入滑出时长。 */
    const val drawerSlideMillis = 220
    /** PiliPlus `PlayOrPauseButton` 200ms 图标形变动画。 */
    const val playPauseMorphMillis = 200
}

/** 唯一强调色来源：主题主色（深色模式下直接用 primary，浅色模式用 inversePrimary 保证黑底对比度）。 */
@Composable
internal fun playbackAccent(): Color = MaterialTheme.colorScheme.primary
