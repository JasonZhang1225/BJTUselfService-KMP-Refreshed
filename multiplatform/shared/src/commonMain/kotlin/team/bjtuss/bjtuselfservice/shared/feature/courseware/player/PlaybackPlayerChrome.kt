package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.feature.common.expressivePress
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize

private enum class PlaybackMenu { Rate }

/**
 * 播放器前端覆盖层（Wave 6，代码级复刻 PiliPlus `lib/plugin/pl_player/view/view.dart`）。
 *
 * 图层顺序（底 → 顶）：
 * 1. 顶部常驻胶囊：长按倍速（`longPressBoosting` 常驻，松手才消失）与拖动进度/取消角提示；
 * 2. 居中胶囊：音量 / 亮度（带三档图标与真实百分比，停滑 200ms 淡出）；
 * 3. 顶栏与底栏（`AppBarAni` 100ms 滑动）：底栏含进度条 + 左下播放/暂停键 + 双行等宽时间 + 右下倍速/画面声音/全屏；
 * 4. 底部极细常驻进度条（控制栏隐藏时出现，横滑同步预览）；
 * 5. 全屏锁屏按钮（左侧半透明圆角方底；锁屏后单击唤醒 3 秒自动隐藏）；
 * 6. 中央状态覆盖层（仅 Loading / Buffering / Error / Ended，不放挡画面的常驻大暂停键）；
 * 7. 左右双击快退 / 快进渐变指示层（400ms 内连击累加）。
 */
@Composable
internal fun PlaybackPlayerChrome(
    controller: PlaybackPlayerController,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {},
    title: String = "",
    subtitle: String = "",
) {
    val state by controller.state.collectAsState()
    val reduceMotion = LocalReduceMotion.current
    var menu by remember { mutableStateOf<PlaybackMenu?>(null) }
    var epoch by remember { mutableStateOf(0) }
    val interacted = { epoch += 1 }

    // 控制栏 3 秒自动隐藏（拖动、长按、菜单打开、暂停、出错、结束、锁屏均不自动隐藏）。
    val autoHideAllowed = playbackControlsAutoHideAllowed(
        state = state,
        menuOpen = menu != null || state.morePanelVisible,
    )
    LaunchedEffect(autoHideAllowed, epoch) {
        if (!autoHideAllowed) return@LaunchedEffect
        delay(PlaybackPlayerTokens.controlsAutoHideMillis)
        controller.hideControls()
    }

    // 锁屏后单击画面：临时显示锁按钮 3 秒，超时再隐去。
    var lockButtonRevealed by remember { mutableStateOf(false) }
    LaunchedEffect(state.locked, state.lockRevealToken) {
        if (!state.locked) {
            lockButtonRevealed = false
            return@LaunchedEffect
        }
        lockButtonRevealed = true
        delay(PlaybackPlayerTokens.controlsAutoHideMillis)
        lockButtonRevealed = false
    }

    // 亮度/音量居中胶囊：停滑后 200ms 自动隐藏（对标 PiliPlus 200ms Timer）。
    val meterHud = state.meterHud
    LaunchedEffect(meterHud?.token) {
        val current = meterHud ?: return@LaunchedEffect
        delay(PlaybackGestureTokens.meterHudHideMillis)
        controller.clearMeterHud(current.token)
    }

    // 左右双击快退/快进：400ms 内无继续点击则一次性提交 seek（对标 PiliPlus 400ms Timer）。
    val quickSeek = state.quickSeek
    LaunchedEffect(quickSeek?.token) {
        val current = quickSeek ?: return@LaunchedEffect
        delay(PlaybackGestureTokens.quickSeekAccumulateMillis)
        controller.commitQuickSeek(current.token)
    }

    // 关闭控制栏或进入锁屏时同步收起浮层菜单与「更多」抽屉。
    LaunchedEffect(state.controlsVisible, state.locked) {
        if (!state.controlsVisible || state.locked) {
            menu = null
            if (state.morePanelVisible) controller.setMorePanelVisible(false)
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        // 竖屏的倍速面板也限高可滚动，避免 8 档在小屏横屏/分屏时顶出画面。
        val ratePanelMaxHeight = (maxHeight * 0.56f).coerceAtLeast(180.dp).coerceAtMost(maxHeight)
        val drawerWidth = (maxWidth * 0.46f).coerceIn(280.dp, 320.dp)
        val drawerPanelMaxHeight = (maxHeight * 0.72f).coerceAtLeast(260.dp).coerceAtMost(maxHeight)
        // 1a. 长按倍速顶部胶囊：独立于通用 hint，长按期间常驻显示，松手才 150ms 淡出。
        PlaybackLongPressToast(
            visible = state.longPressBoosting,
            rate = state.rate,
            fullscreen = state.fullscreen,
            reduceMotion = reduceMotion,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        // 1b. 拖动进度 / 横滑顶角取消顶部胶囊（与 PiliPlus 一致，不画遮挡手指的拇指上方小方框）。
        PlaybackScrubToast(
            visible = state.scrubMillis != null && !state.longPressBoosting,
            positionMillis = state.displayPositionMillis,
            durationMillis = state.durationMillis,
            originMillis = state.scrubOriginMillis,
            cancelActive = state.scrubCancelActive,
            fullscreen = state.fullscreen,
            reduceMotion = reduceMotion,
            modifier = Modifier.align(Alignment.TopCenter),
        )

        // 2. 亮度 / 音量居中胶囊（停滑 200ms 淡出）。
        PlaybackMeterOverlay(
            hud = meterHud,
            reduceMotion = reduceMotion,
            modifier = Modifier.align(Alignment.Center),
        )

        // 3. 顶部与底部控制栏（100ms 干脆滑入滑出）。
        AnimatedVisibility(
            visible = state.controlsVisible && !state.locked,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = topEnter(reduceMotion),
            exit = topExit(reduceMotion),
        ) {
            PlaybackTopOverlay(
                title = title,
                subtitle = subtitle,
                fullscreen = state.fullscreen,
                onBack = {
                    interacted()
                    controller.handleBack(onBack)
                },
            )
        }

        AnimatedVisibility(
            visible = state.controlsVisible && !state.locked,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = bottomEnter(reduceMotion),
            exit = bottomExit(reduceMotion),
        ) {
            PlaybackBottomOverlay(
                controller = controller,
                state = state,
                menu = menu,
                onMenuChange = { menu = it },
                onInteract = interacted,
                ratePanelMaxHeight = ratePanelMaxHeight,
            )
        }

        // 4. 底部极细常驻进度条（控制栏隐藏时贴底显示，横滑时实时联动，对标 PiliPlus view.dart:1683）。
        if (!state.controlsVisible && state.durationMillis > 0 && state.phase != PlaybackPhase.Error) {
            PlaybackMiniBottomProgress(
                progress = state.progress,
                bufferedProgress = state.bufferedProgress,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        // 5. 全屏锁屏按钮（左侧半透明 8dp 圆角方底，锁屏后单击可唤醒 3 秒）。
        if (state.fullscreen && ((state.controlsVisible && !state.locked) || lockButtonRevealed)) {
            PlaybackLockButton(
                locked = state.locked,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                    .padding(start = PlaybackPlayerTokens.lockInset, bottom = 28.dp),
                onClick = {
                    interacted()
                    controller.setLocked(!state.locked)
                },
            )
        }

        // 6. 中央状态覆盖层（仅 Loading / Buffering / Error / Ended，播放与暂停态保持画面干净）。
        PlaybackCenterStatusOverlay(
            controller = controller,
            state = state,
            onInteract = interacted,
            modifier = Modifier.align(Alignment.Center),
        )

        // 7. 左右双击快退 / 快进渐变指示层（支持 400ms 内连击累加）。
        if (quickSeek != null) {
            PlaybackQuickSeekOverlay(
                quickSeek = quickSeek,
                onTapAgain = { direction -> controller.triggerQuickSeek(direction) },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 8. 「更多」抽屉：横屏右侧通高贴边，竖屏底部限高面板，内部始终可滚动。
        PlaybackMoreOverlay(
            visible = state.morePanelVisible && state.controlsVisible && !state.locked,
            landscape = landscape,
            drawerWidth = drawerWidth,
            portraitMaxHeight = drawerPanelMaxHeight,
            state = state,
            controller = controller,
            reduceMotion = reduceMotion,
            onInteract = interacted,
            onClose = {
                interacted()
                controller.setMorePanelVisible(false)
            },
            onOpenGestureGuide = {
                interacted()
                controller.setMorePanelVisible(false)
                controller.setShowGestureGuide(true)
            },
        )

        // 9. 「学习手势」全画面半透明教学遮罩（点击「更多」→「手势说明」唤出，点任意处或“知道了”关闭）。
        AnimatedVisibility(
            visible = state.showGestureGuide,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(tween(if (reduceMotion) 0 else 180)),
            exit = fadeOut(tween(if (reduceMotion) 0 else 150)),
        ) {
            PlaybackGestureGuideOverlay(
                boostRate = state.boostRate,
                onDismiss = {
                    interacted()
                    controller.setShowGestureGuide(false)
                },
            )
        }
    }
}

// --------------------------------------------------------------------- 顶部胶囊（长按倍速 & 拖动进度）

@Composable
private fun PlaybackLongPressToast(
    visible: Boolean,
    rate: Float,
    fullscreen: Boolean,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else PlaybackPlayerTokens.hudFadeMillis),
        label = "longPressToastAlpha",
    )
    if (alpha <= 0.01f) return
    val topGap = if (fullscreen) 44.dp else 24.dp
    Box(
        modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .padding(top = topGap)
            .alpha(alpha)
            .background(PlaybackPlayerTokens.hudSurface, RoundedCornerShape(PlaybackPlayerTokens.hudRadius))
            .border(0.75.dp, Color(0x28FFFFFF), RoundedCornerShape(PlaybackPlayerTokens.hudRadius))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LongPressSpeedArrows(tint = PlaybackPlayerTokens.foreground)
            Text(
                text = "${playbackRateLabelFor(rate)} 倍速中",
                color = PlaybackPlayerTokens.foreground,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = PlaybackPlayerTokens.textSize),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PlaybackScrubToast(
    visible: Boolean,
    positionMillis: Int,
    durationMillis: Int,
    originMillis: Int?,
    cancelActive: Boolean,
    fullscreen: Boolean,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else PlaybackPlayerTokens.hudFadeMillis),
        label = "scrubToastAlpha",
    )
    if (alpha <= 0.01f) return
    val topGap = if (fullscreen) 44.dp else 24.dp
    Box(
        modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .padding(top = topGap)
            .alpha(alpha)
            .background(
                color = if (cancelActive) MaterialTheme.colorScheme.secondaryContainer else PlaybackPlayerTokens.hudSurface,
                shape = RoundedCornerShape(if (cancelActive) 8.dp else PlaybackPlayerTokens.hudPillRadius),
            )
            .border(
                width = if (cancelActive) 0.dp else 0.75.dp,
                color = if (cancelActive) Color.Transparent else Color(0x28FFFFFF),
                shape = RoundedCornerShape(if (cancelActive) 8.dp else PlaybackPlayerTokens.hudPillRadius),
            )
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (cancelActive) {
            Text(
                text = "松开手指，取消进退",
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = PlaybackPlayerTokens.textSize),
                maxLines = 1,
            )
        } else {
            val deltaSuffix = originMillis?.let { origin ->
                val delta = positionMillis - origin
                if (delta != 0) "  ${playbackSeekDeltaLabel(delta)}" else ""
            }.orEmpty()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = formatPlayerTime(positionMillis),
                    color = PlaybackPlayerTokens.foreground,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = PlaybackPlayerTokens.captionSize,
                        fontFamily = FontFamily.Monospace,
                    ),
                    maxLines = 1,
                )
                Text(
                    text = "/",
                    color = PlaybackPlayerTokens.foregroundSecondary,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = PlaybackPlayerTokens.captionSize),
                )
                Text(
                    text = "${formatPlayerTime(durationMillis)}$deltaSuffix",
                    color = PlaybackPlayerTokens.foregroundSecondary,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = PlaybackPlayerTokens.captionSize,
                        fontFamily = FontFamily.Monospace,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

// --------------------------------------------------------------------- 居中胶囊（亮度 & 音量）

@Composable
private fun PlaybackMeterOverlay(
    hud: PlaybackMeterHud?,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    var lastHud by remember { mutableStateOf<PlaybackMeterHud?>(null) }
    if (hud != null) lastHud = hud
    val alpha by animateFloatAsState(
        targetValue = if (hud != null) 1f else 0f,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else PlaybackPlayerTokens.hudFadeMillis),
        label = "meterHudAlpha",
    )
    val display = hud ?: lastHud
    if (display == null || alpha <= 0.01f) return
    val icon = when (display.kind) {
        PlaybackMeterKind.Volume -> when {
            display.fraction <= 0.001f -> PlaybackIcon.VolumeOff
            display.fraction < 0.5f -> PlaybackIcon.VolumeDown
            else -> PlaybackIcon.VolumeUp
        }
        PlaybackMeterKind.Brightness -> when {
            display.fraction < 1f / 3f -> PlaybackIcon.BrightnessLow
            display.fraction < 2f / 3f -> PlaybackIcon.BrightnessMedium
            else -> PlaybackIcon.BrightnessHigh
        }
    }
    Box(
        modifier
            .alpha(alpha)
            .background(PlaybackPlayerTokens.hudSurface, RoundedCornerShape(PlaybackPlayerTokens.hudPillRadius))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            PlaybackIcon(
                icon = icon,
                tint = PlaybackPlayerTokens.foreground,
                iconSize = if (display.kind == PlaybackMeterKind.Volume) 20.dp else 18.dp,
            )
            Text(
                text = playbackPercentLabel(display.fraction),
                color = PlaybackPlayerTokens.foreground,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = PlaybackPlayerTokens.textSize,
                    fontFamily = FontFamily.Monospace,
                ),
                maxLines = 1,
            )
        }
    }
}

// --------------------------------------------------------------------- 顶栏

@Composable
private fun PlaybackTopOverlay(
    title: String,
    subtitle: String,
    fullscreen: Boolean,
    onBack: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(PlaybackPlayerTokens.gradient, Color.Transparent),
                ),
            ),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        if (fullscreen) WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                        else WindowInsetsSides.Top,
                    ),
                )
                .padding(horizontal = PlaybackPlayerTokens.edgeMargin, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlaybackChromeButton(
                icon = PlaybackIcon.Back,
                description = "返回",
                onClick = onBack,
            )
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                if (title.isNotBlank()) {
                    Text(
                        text = title,
                        color = PlaybackPlayerTokens.foreground,
                        style = MaterialTheme.typography.titleSmall.copy(fontSize = PlaybackPlayerTokens.titleSize),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = PlaybackPlayerTokens.foregroundSecondary,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = PlaybackPlayerTokens.captionSize),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// --------------------------------------------------------------------- 底栏（PiliPlus BottomControl + PlayerBar）

@Composable
private fun PlaybackBottomOverlay(
    controller: PlaybackPlayerController,
    state: PlaybackPlayerState,
    menu: PlaybackMenu?,
    onMenuChange: (PlaybackMenu?) -> Unit,
    onInteract: () -> Unit,
    ratePanelMaxHeight: Dp,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, PlaybackPlayerTokens.gradient),
                ),
            ),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(horizontal = 10.dp, vertical = 10.dp),
        ) {
            // 倍速面板：贴在控制栏上方，限高可滚动，不依赖系统 Popup。
            if (menu == PlaybackMenu.Rate) {
                PlaybackRatePanel(
                    selected = state.normalRate,
                    maxRate = state.maxRate,
                    maxHeight = ratePanelMaxHeight,
                    onSelect = { rate ->
                        onInteract()
                        controller.setRate(rate)
                        onMenuChange(null)
                    },
                    modifier = Modifier.align(Alignment.End).padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }

            // 上行：全宽 PiliPlus 进度条。
            PlaybackProgressBar(
                controller = controller,
                state = state,
                onInteract = onInteract,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
            )

            Spacer(Modifier.height(2.dp))

            // 下行：左（播放/暂停 + 双行等宽时间）| 右（当前倍速 · 更多 · 全屏）。
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 左下播放/暂停键（带 200ms 形变动画，对标 PiliPlus PlayOrPauseButton）。
                PlaybackPlayPauseButton(
                    playing = state.playing,
                    onClick = {
                        onInteract()
                        controller.toggle()
                    },
                )

                // 上下两行等宽时间（对标 PiliPlus _VideoTime）。
                PlaybackStackedVideoTime(
                    positionMillis = state.displayPositionMillis,
                    durationMillis = state.durationMillis,
                    modifier = Modifier.padding(start = 2.dp),
                )

                Spacer(Modifier.weight(1f))

                // 当前倍速直接显示在底栏，点击独立弹出倍速选择；不关进「更多」。
                PlaybackChromeTextButton(
                    text = playbackPiliRateLabelFor(state.normalRate),
                    description = "倍速",
                    onClick = {
                        onInteract()
                        controller.setMorePanelVisible(false)
                        onMenuChange(if (menu == PlaybackMenu.Rate) null else PlaybackMenu.Rate)
                    },
                )

                PlaybackChromeButton(
                    icon = PlaybackIcon.More,
                    description = "更多",
                    onClick = {
                        onInteract()
                        onMenuChange(null)
                        controller.setMorePanelVisible(!state.morePanelVisible)
                    },
                )

                PlaybackChromeButton(
                    icon = if (state.fullscreen) PlaybackIcon.ExitFullscreen else PlaybackIcon.Fullscreen,
                    description = if (state.fullscreen) "退出全屏" else "全屏",
                    iconSize = PlaybackPlayerTokens.fullscreenIconSize,
                    onClick = {
                        onInteract()
                        onMenuChange(null)
                        controller.setFullscreen(!state.fullscreen)
                    },
                )
            }
        }
    }
}

@Composable
private fun PlaybackPlayPauseButton(
    playing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val source = remember { MutableInteractionSource() }
    val desc = if (playing) "暂停" else "播放"
    Box(
        modifier
            .size(PlaybackPlayerTokens.touchTarget)
            .clip(CircleShape)
            .clickable(role = Role.Button, interactionSource = source, indication = null, onClick = onClick)
            .expressivePress(source, CircleShape, ExpressivePressSize.CHROME, ink = PlaybackPlayerTokens.foreground)
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedPlayPauseIcon(
            playing = playing,
            tint = PlaybackPlayerTokens.foreground,
            iconSize = PlaybackPlayerTokens.iconSize,
        )
    }
}

/**
 * 复刻 PiliPlus `_VideoTime`（`view/widgets.dart:408-546`）：
 * 上行白色当前时间，下行 `#D0D0D0` 总时长，右对齐等宽数字，播放时零宽度抖动。
 */
@Composable
private fun PlaybackStackedVideoTime(
    positionMillis: Int,
    durationMillis: Int,
    modifier: Modifier = Modifier,
) {
    val posText = formatPlayerTime(positionMillis)
    val durText = formatPlayerTime(durationMillis)
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "$posText / $durText"
        },
        horizontalAlignment = Alignment.End,
    ) {
        Text(
            text = posText,
            color = PlaybackPlayerTokens.foreground,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = PlaybackPlayerTokens.compactTimeSize,
                lineHeight = PlaybackPlayerTokens.compactTimeSize * 1.35f,
                fontFamily = FontFamily.Monospace,
            ),
            textAlign = TextAlign.End,
            maxLines = 1,
        )
        Text(
            text = durText,
            color = PlaybackPlayerTokens.foregroundSecondary,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = PlaybackPlayerTokens.compactTimeSize,
                lineHeight = PlaybackPlayerTokens.compactTimeSize * 1.35f,
                fontFamily = FontFamily.Monospace,
            ),
            textAlign = TextAlign.End,
            maxLines = 1,
        )
    }
}

/**
 * PiliPlus 风格进度条（`bottom_control.dart:100-118`）：
 * 轨道 3.5dp、底轨 0x33FFFFFF、缓冲 40% 主题色、已播主题色、拇指 7dp 圆、拖动时 22dp 主题色柔光圆晕。
 * 拖动中仅联动顶部时间胶囊，不在拇指上方画遮挡手指的小方框。
 */
@Composable
private fun PlaybackProgressBar(
    controller: PlaybackPlayerController,
    state: PlaybackPlayerState,
    onInteract: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = playbackAccent()
    val durationMillis = state.durationMillis
    val dragging = state.scrubMillis != null
    Box(
        modifier
            .height(PlaybackPlayerTokens.progressTouchHeight)
            .semantics {
                contentDescription = "播放进度"
                progressBarRangeInfo = ProgressBarRangeInfo(state.progress, 0f..1f)
            }
            .pointerInput(durationMillis) {
                if (durationMillis <= 0) return@pointerInput
                val width = size.width.coerceAtLeast(1)
                fun millisAt(x: Float): Int = ((x / width) * durationMillis).roundToInt().coerceIn(0, durationMillis)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    onInteract()
                    controller.beginScrub(millisAt(down.position.x), showControls = true)
                    down.consume()
                    var committed = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            controller.commitScrub()
                            committed = true
                            change.consume()
                            break
                        }
                        controller.updateScrub(millisAt(change.position.x))
                        change.consume()
                    }
                    if (!committed) controller.cancelScrub()
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val centerY = size.height / 2f
            val stroke = PlaybackPlayerTokens.progressTrack.toPx()
            val thumbR = PlaybackPlayerTokens.progressThumbRadius.toPx()
            val usableWidth = (size.width - thumbR * 2f).coerceAtLeast(1f)
            fun xAt(fraction: Float): Float = thumbR + fraction.coerceIn(0f, 1f) * usableWidth

            fun segment(to: Float, color: Color) {
                if (to <= 0f) return
                drawLine(
                    color = color,
                    start = Offset(thumbR, centerY),
                    end = Offset(xAt(to), centerY),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
            segment(1f, PlaybackPlayerTokens.track)
            segment(state.bufferedProgress, accent.copy(alpha = 0.4f))
            segment(state.progress, accent)

            val thumbCenter = Offset(xAt(state.progress), centerY)
            if (dragging) {
                drawCircle(
                    color = accent.copy(alpha = 0.32f),
                    radius = PlaybackPlayerTokens.progressThumbGlowRadius.toPx(),
                    center = thumbCenter,
                )
            }
            drawCircle(
                color = accent,
                radius = thumbR,
                center = thumbCenter,
            )
        }
    }
}

/** 控制栏隐藏时的贴底极细进度条（对标 PiliPlus `view.dart:1683-1728`）。 */
@Composable
private fun PlaybackMiniBottomProgress(
    progress: Float,
    bufferedProgress: Float,
    modifier: Modifier = Modifier,
) {
    val accent = playbackAccent()
    Canvas(
        modifier
            .fillMaxWidth()
            .height(6.dp),
    ) {
        val y = size.height - PlaybackPlayerTokens.progressTrack.toPx() / 2f
        val stroke = PlaybackPlayerTokens.progressTrack.toPx()
        drawLine(
            color = PlaybackPlayerTokens.track,
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = stroke,
        )
        if (bufferedProgress > 0f) {
            drawLine(
                color = accent.copy(alpha = 0.4f),
                start = Offset(0f, y),
                end = Offset(size.width * bufferedProgress.coerceIn(0f, 1f), y),
                strokeWidth = stroke,
            )
        }
        val px = size.width * progress.coerceIn(0f, 1f)
        if (px > 0f) {
            drawLine(
                color = accent,
                start = Offset(0f, y),
                end = Offset(px, y),
                strokeWidth = stroke,
            )
        }
        drawCircle(
            color = accent,
            radius = PlaybackPlayerTokens.miniProgressThumbRadius.toPx(),
            center = Offset(px, y),
        )
    }
}

// --------------------------------------------------------------------- 倍速与画面/声音面板

@Composable
private fun PlaybackRatePanel(
    selected: Float,
    maxRate: Float,
    maxHeight: Dp,
    onSelect: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .width(120.dp)
            .heightIn(max = maxHeight)
            .background(PlaybackPlayerTokens.panelSurface, RoundedCornerShape(PlaybackPlayerTokens.panelRadius))
            .verticalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
    ) {
        playbackRateOptions.filter { it <= maxRate }.forEach { rate ->
            val active = rate == selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp)
                    .clickable { onSelect(rate) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = playbackPiliRateLabelFor(rate),
                    color = if (active) playbackAccent() else PlaybackPlayerTokens.foreground,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = PlaybackPlayerTokens.textSize),
                    modifier = Modifier.weight(1f),
                )
                if (active) {
                    PlaybackIcon(PlaybackIcon.Check, tint = playbackAccent(), iconSize = 16.dp)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.PlaybackMoreOverlay(
    visible: Boolean,
    landscape: Boolean,
    drawerWidth: Dp,
    portraitMaxHeight: Dp,
    state: PlaybackPlayerState,
    controller: PlaybackPlayerController,
    reduceMotion: Boolean,
    onInteract: () -> Unit,
    onClose: () -> Unit,
    onOpenGestureGuide: () -> Unit,
) {
    // 半透明遮罩：点左侧画面收起（与桌面网页点击画面/Esc 收起一致）。
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.fillMaxSize(),
        enter = fadeIn(tween(if (reduceMotion) 0 else 160)),
        exit = fadeOut(tween(if (reduceMotion) 0 else 140)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(PlaybackPlayerTokens.drawerScrim)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { onClose() })
                },
        )
    }

    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(if (landscape) Alignment.CenterEnd else Alignment.BottomCenter),
        enter = if (reduceMotion) {
            fadeIn(tween(0))
        } else if (landscape) {
            slideInHorizontally(tween(PlaybackPlayerTokens.drawerSlideMillis)) { it }
        } else {
            slideInVertically(tween(PlaybackPlayerTokens.drawerSlideMillis)) { it }
        },
        exit = if (reduceMotion) {
            fadeOut(tween(0))
        } else if (landscape) {
            slideOutHorizontally(tween(PlaybackPlayerTokens.drawerSlideMillis)) { it }
        } else {
            slideOutVertically(tween(PlaybackPlayerTokens.drawerSlideMillis)) { it }
        },
    ) {
        PlaybackMoreDrawer(
            landscape = landscape,
            state = state,
            controller = controller,
            onInteract = onInteract,
            onClose = onClose,
            onOpenGestureGuide = onOpenGestureGuide,
            modifier = if (landscape) {
                Modifier.fillMaxHeight().width(drawerWidth)
            } else {
                Modifier.fillMaxWidth().heightIn(max = portraitMaxHeight)
            },
        )
    }
}

@Composable
private fun PlaybackMoreDrawer(
    landscape: Boolean,
    state: PlaybackPlayerState,
    controller: PlaybackPlayerController,
    onInteract: () -> Unit,
    onClose: () -> Unit,
    onOpenGestureGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = if (landscape) {
        RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp)
    } else {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    }
    val insets = if (landscape) {
        WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End,
        )
    } else {
        WindowInsets.safeDrawing.only(
            WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal,
        )
    }
    val panel = modifier
        .clip(shape)
        .background(PlaybackPlayerTokens.drawerSurface)
        .border(0.75.dp, Color(0x26FFFFFF), shape)
        .windowInsetsPadding(insets)
    val scroll = rememberScrollState()

    Box(panel) {
        // 只吞掉抽屉空白处的点击，避免穿透到遮罩；用 pointerInput 而不是 clickable，
        // 否则整个抽屉会被合并成一个无障碍按钮，里面的胶囊/滚动全部失去单独语义。
        Box(
            Modifier
                .matchParentSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        var pressed = true
                        while (pressed) {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                            pressed = event.changes.any { it.pressed }
                        }
                    }
                },
        )
        if (landscape) {
            Column(Modifier.fillMaxSize()) {
                PlaybackMoreHeader(onClose)
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(scroll)
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 18.dp),
                ) {
                    PlaybackMoreContent(
                        state = state,
                        controller = controller,
                        onInteract = onInteract,
                        onOpenGestureGuide = onOpenGestureGuide,
                    )
                }
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                PlaybackMoreHeader(onClose)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(scroll)
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 18.dp),
                ) {
                    PlaybackMoreContent(
                        state = state,
                        controller = controller,
                        onInteract = onInteract,
                        onOpenGestureGuide = onOpenGestureGuide,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaybackMoreHeader(onClose: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "更多",
            color = PlaybackPlayerTokens.foreground,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = PlaybackPlayerTokens.titleSize),
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onClose)
                .semantics { contentDescription = "关闭更多" },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "×",
                color = PlaybackPlayerTokens.foregroundSecondary,
                style = MaterialTheme.typography.titleLarge,
            )
        }
    }
}

@Composable
private fun PlaybackMoreContent(
    state: PlaybackPlayerState,
    controller: PlaybackPlayerController,
    onInteract: () -> Unit,
    onOpenGestureGuide: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (state.hasSecondStream) {
            PlaybackMoreSection(title = "画面") {
                val options = playbackLayoutOptions(state.streamLabels.size)
                PlaybackCapsuleRow(
                    labels = options.map { playbackLayoutCapsuleLabel(state, it) },
                    selectedIndex = options.indexOf(state.layout).coerceAtLeast(0),
                    onSelect = { index ->
                        onInteract()
                        controller.selectLayout(options[index])
                    },
                )
            }
            PlaybackMoreSection(title = "声音") {
                PlaybackCapsuleRow(
                    labels = state.streamLabels.mapIndexed { index, label ->
                        label.ifBlank { "第 ${index + 1} 路" }
                    },
                    selectedIndex = state.audioIndex.coerceIn(
                        0,
                        (state.streamLabels.size - 1).coerceAtLeast(0),
                    ),
                    onSelect = { index ->
                        onInteract()
                        controller.selectAudio(index)
                    },
                )
            }
        }

        PlaybackMoreSection(title = "长按倍速") {
            val rates = playbackBoostRates.filter { it <= state.maxRate }
            PlaybackCapsuleRow(
                labels = rates.map { playbackRateLabelFor(it) },
                selectedIndex = rates.indexOf(state.boostRate).coerceAtLeast(0),
                onSelect = { index ->
                    onInteract()
                    controller.setBoostRate(rates[index])
                },
            )
            if (state.maxRate < MAX_PLAYBACK_RATE) {
                Text(
                    text = "当前视频最高支持 ${playbackRateLabelFor(state.maxRate)} 快进，已自动隐藏更高档位。",
                    color = PlaybackPlayerTokens.foregroundSecondary,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = PlaybackPlayerTokens.captionSize),
                )
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x18FFFFFF))
                .clickable(role = Role.Button) {
                    onInteract()
                    onOpenGestureGuide()
                }
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .semantics { contentDescription = "打开手势说明" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "手势说明",
                color = PlaybackPlayerTokens.foreground,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = PlaybackPlayerTokens.textSize),
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "›",
                color = PlaybackPlayerTokens.foregroundSecondary,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun PlaybackMoreSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(
            text = title,
            color = PlaybackPlayerTokens.foregroundSecondary,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = PlaybackPlayerTokens.captionSize),
        )
        content()
    }
}

/** 单行横向分段胶囊；一次只高亮一个档位。 */
@Composable
private fun PlaybackCapsuleRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (labels.isEmpty()) return
    val accent = playbackAccent()
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(percent = 50))
            .background(Color(0x1AFFFFFF))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selectedIndex
            Box(
                Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(if (active) accent.copy(alpha = 0.22f) else Color.Transparent)
                    .clickable(role = Role.RadioButton) { onSelect(index) }
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (active) accent else PlaybackPlayerTokens.foreground,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = PlaybackPlayerTokens.textSize),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private fun playbackLayoutCapsuleLabel(state: PlaybackPlayerState, option: Int): String {
    if (option == PLAYBACK_LAYOUT_ALL) return "并排"
    val label = state.streamLabels.getOrElse(option) { "第 ${option + 1} 路" }
    return when {
        "教师" in label -> "仅教师"
        "屏幕" in label || "课件" in label -> "仅课件"
        else -> "仅$label"
    }
}

/**
 * 「学习手势」半透明全画面教学遮罩：
 * 宽屏按实际左/中/右三分区虚线展示对应操作；窄屏竖屏则以清晰卡片列表呈现，点击任意处或「知道了」关闭。
 */
@Composable
private fun PlaybackGestureGuideOverlay(
    boostRate: Float,
    onDismiss: () -> Unit,
) {
    val accent = playbackAccent()
    val boostLabel = playbackRateLabelFor(boostRate)
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color(0xDC000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val wide = maxWidth >= 520.dp
        if (wide) {
            // 背景两条垂直虚线，直观标注左/中/右 1/3 手势区边界
            Canvas(Modifier.fillMaxSize()) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                val lineColor = Color(0x38FFFFFF)
                drawLine(lineColor, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), strokeWidth = 1.dp.toPx(), pathEffect = dash)
                drawLine(lineColor, Offset(size.width * 2f / 3f, 0f), Offset(size.width * 2f / 3f, size.height), strokeWidth = 1.dp.toPx(), pathEffect = dash)
            }
            Column(
                Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "播放器手势说明",
                    color = PlaybackPlayerTokens.foreground,
                    style = MaterialTheme.typography.titleMedium,
                )
                Row(
                    Modifier.fillMaxWidth().weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GestureGuideColumn(
                        icon = PlaybackIcon.BrightnessHigh,
                        title = "左侧区域",
                        lines = listOf("上下滑动调节亮度", "双击快退 10 秒"),
                        modifier = Modifier.weight(1f),
                    )
                    GestureGuideColumn(
                        icon = PlaybackIcon.Play,
                        title = "中央区域",
                        lines = listOf("双击播放 / 暂停", "上下滑进入 / 退出全屏"),
                        modifier = Modifier.weight(1f),
                    )
                    GestureGuideColumn(
                        icon = PlaybackIcon.VolumeUp,
                        title = "右侧区域",
                        lines = listOf("上下滑动调节音量", "双击快进 10 秒"),
                        modifier = Modifier.weight(1f),
                    )
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GestureGuideGlobalPill(
                        text = "←  任意位置左右横滑调节进度（拖至顶角松手取消）  →",
                    )
                    GestureGuideGlobalPill(
                        text = "任意位置长按 $boostLabel 倍速播放（松手恢复） · 单击显隐控制栏",
                    )
                    Spacer(Modifier.height(4.dp))
                    GestureGuideDismissButton(accent = accent, onDismiss = onDismiss)
                }
            }
        } else {
            // 竖屏窄窗紧凑排版：纵向清晰列举全部核心手势，保证小屏文字不挤压截断
            Column(
                Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "播放器手势说明",
                    color = PlaybackPlayerTokens.foreground,
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(16.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0x22FFFFFF), RoundedCornerShape(16.dp))
                        .border(0.75.dp, Color(0x30FFFFFF), RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GestureGuideCompactItem("左右横滑", "任意位置调节播放进度（拖至顶角松手取消）")
                    GestureGuideCompactItem("长按画面", "任意位置临时开启 $boostLabel 倍速播放，松手恢复")
                    GestureGuideCompactItem("双击画面", "中间暂停/播放，左侧快退 10 秒，右侧快进 10 秒")
                    GestureGuideCompactItem("上下滑动", "左侧调亮度，中间进/退全屏，右侧调音量")
                    GestureGuideCompactItem("单击画面", "任意位置显示或隐藏顶部与底部控制栏")
                }
                Spacer(Modifier.height(18.dp))
                GestureGuideDismissButton(accent = accent, onDismiss = onDismiss)
            }
        }
    }
}

@Composable
private fun GestureGuideColumn(
    icon: PlaybackIcon,
    title: String,
    lines: List<String>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PlaybackIcon(icon = icon, tint = PlaybackPlayerTokens.foreground, iconSize = 24.dp)
        Text(
            text = title,
            color = PlaybackPlayerTokens.foreground,
            style = MaterialTheme.typography.titleSmall,
        )
        lines.forEach { line ->
            Text(
                text = line,
                color = PlaybackPlayerTokens.foregroundSecondary,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = PlaybackPlayerTokens.captionSize),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun GestureGuideGlobalPill(text: String) {
    Box(
        Modifier
            .background(Color(0x28FFFFFF), RoundedCornerShape(PlaybackPlayerTokens.hudPillRadius))
            .border(0.75.dp, Color(0x33FFFFFF), RoundedCornerShape(PlaybackPlayerTokens.hudPillRadius))
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            text = text,
            color = PlaybackPlayerTokens.foreground,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = PlaybackPlayerTokens.textSize),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun GestureGuideCompactItem(gesture: String, detail: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = gesture,
            color = PlaybackPlayerTokens.foreground,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = PlaybackPlayerTokens.textSize),
            modifier = Modifier.width(68.dp),
        )
        Text(
            text = detail,
            color = PlaybackPlayerTokens.foregroundSecondary,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = PlaybackPlayerTokens.captionSize),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun GestureGuideDismissButton(accent: Color, onDismiss: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(PlaybackPlayerTokens.hudPillRadius))
            .background(accent)
            .clickable(role = Role.Button, onClick = onDismiss)
            .padding(horizontal = 28.dp, vertical = 10.dp)
            .semantics { contentDescription = "知道了" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "知道了",
            color = MaterialTheme.colorScheme.onPrimary,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

internal fun playbackLayoutOptions(streamCount: Int): List<Int> =
    buildList {
        add(PLAYBACK_LAYOUT_ALL)
        repeat(streamCount.coerceIn(1, 2)) { add(it) }
    }

// --------------------------------------------------------------------- 中央状态层（仅 Loading/Buffering/Error/Ended）

@Composable
private fun PlaybackCenterStatusOverlay(
    controller: PlaybackPlayerController,
    state: PlaybackPlayerState,
    onInteract: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (state.phase) {
        PlaybackPhase.Idle, PlaybackPhase.Loading -> {
            PlaybackBufferingBadge(label = "加载中…", modifier = modifier)
        }
        PlaybackPhase.Buffering -> {
            val label = if (state.bufferedMillis > 0) formatPlayerTime(state.bufferedMillis) else "加载中…"
            PlaybackBufferingBadge(label = label, modifier = modifier)
        }
        PlaybackPhase.Error -> Column(
            modifier
                .background(PlaybackPlayerTokens.panelSurface, RoundedCornerShape(PlaybackPlayerTokens.hudRadius))
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = state.errorMessage ?: "画面加载失败",
                color = PlaybackPlayerTokens.foreground,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = PlaybackPlayerTokens.textSize),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            PlaybackChromeTextButton(
                text = "重试",
                description = "重试",
                onClick = {
                    onInteract()
                    controller.retry()
                },
            )
        }
        PlaybackPhase.Ended -> {
            val source = remember { MutableInteractionSource() }
            Box(
                modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(PlaybackPlayerTokens.hudSurface)
                    .clickable(role = Role.Button, interactionSource = source, indication = null) {
                        onInteract()
                        controller.play()
                    }
                    .semantics { contentDescription = "重播" },
                contentAlignment = Alignment.Center,
            ) {
                PlaybackIcon(PlaybackIcon.Replay, PlaybackPlayerTokens.foreground, iconSize = 28.dp)
            }
        }
        PlaybackPhase.Ready, PlaybackPhase.Playing -> Unit
    }
}

@Composable
private fun PlaybackBufferingBadge(label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(
                Brush.radialGradient(listOf(Color(0x55000000), Color.Transparent)),
                CircleShape,
            )
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PlaybackSpinner(size = 28.dp)
        Text(
            text = label,
            color = PlaybackPlayerTokens.foreground,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = PlaybackPlayerTokens.captionSize),
            maxLines = 1,
        )
    }
}

@Composable
private fun PlaybackSpinner(size: Dp, strokeFraction: Float = 0.1f) {
    val reduceMotion = LocalReduceMotion.current
    val accent = playbackAccent()
    val angle = if (reduceMotion) {
        300f
    } else {
        val transition = rememberInfiniteTransition(label = "playback spinner")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 900, easing = LinearEasing), RepeatMode.Restart),
            label = "playback spinner angle",
        )
        animated
    }
    Canvas(Modifier.size(size)) {
        val stroke = Stroke(width = this.size.minDimension * strokeFraction, cap = StrokeCap.Round)
        drawArc(
            color = PlaybackPlayerTokens.foreground.copy(alpha = 0.24f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = stroke,
            topLeft = Offset(stroke.width / 2f, stroke.width / 2f),
            size = Size(this.size.width - stroke.width, this.size.height - stroke.width),
        )
        drawArc(
            color = accent,
            startAngle = angle,
            sweepAngle = 96f,
            useCenter = false,
            style = stroke,
            topLeft = Offset(stroke.width / 2f, stroke.width / 2f),
            size = Size(this.size.width - stroke.width, this.size.height - stroke.width),
        )
    }
}

// --------------------------------------------------------------------- 左右双击快退 / 快进渐变指示层

@Composable
private fun PlaybackQuickSeekOverlay(
    quickSeek: PlaybackQuickSeek,
    onTapAgain: (PlaybackQuickSeekDirection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val backward = quickSeek.direction == PlaybackQuickSeekDirection.Backward
    Row(modifier = modifier) {
        if (backward) {
            PlaybackQuickSeekPane(
                direction = PlaybackQuickSeekDirection.Backward,
                seconds = quickSeek.seconds,
                onTapAgain = { onTapAgain(PlaybackQuickSeekDirection.Backward) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            Spacer(Modifier.weight(2f))
        } else {
            Spacer(Modifier.weight(2f))
            PlaybackQuickSeekPane(
                direction = PlaybackQuickSeekDirection.Forward,
                seconds = quickSeek.seconds,
                onTapAgain = { onTapAgain(PlaybackQuickSeekDirection.Forward) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun PlaybackQuickSeekPane(
    direction: PlaybackQuickSeekDirection,
    seconds: Int,
    onTapAgain: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val backward = direction == PlaybackQuickSeekDirection.Backward
    val colors = if (backward) {
        listOf(PlaybackPlayerTokens.quickSeekGradient, Color.Transparent)
    } else {
        listOf(Color.Transparent, PlaybackPlayerTokens.quickSeekGradient)
    }
    Box(
        modifier
            .background(Brush.horizontalGradient(colors))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onTapAgain,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PlaybackIcon(
                icon = if (backward) PlaybackIcon.FastRewind else PlaybackIcon.FastForward,
                tint = PlaybackPlayerTokens.foreground,
                iconSize = PlaybackPlayerTokens.quickSeekIconSize,
            )
            Text(
                text = if (backward) "快退${seconds}秒" else "快进${seconds}秒",
                color = PlaybackPlayerTokens.foreground,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = PlaybackPlayerTokens.captionSize),
                maxLines = 1,
            )
        }
    }
}

// --------------------------------------------------------------------- 锁屏与基础按钮

@Composable
private fun PlaybackLockButton(locked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val desc = if (locked) "解锁" else "锁定屏幕"
    Box(
        modifier
            .size(PlaybackPlayerTokens.touchTarget)
            .clip(RoundedCornerShape(PlaybackPlayerTokens.lockRadius))
            .background(PlaybackPlayerTokens.lockSurface)
            .clickable(role = Role.Button, interactionSource = source, indication = null, onClick = onClick)
            .expressivePress(source, RoundedCornerShape(PlaybackPlayerTokens.lockRadius), ExpressivePressSize.CHROME, ink = PlaybackPlayerTokens.foreground)
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        PlaybackIcon(
            icon = if (locked) PlaybackIcon.Lock else PlaybackIcon.Unlock,
            tint = PlaybackPlayerTokens.foreground,
            iconSize = PlaybackPlayerTokens.lockIconSize,
        )
    }
}

@Composable
private fun PlaybackChromeButton(
    icon: PlaybackIcon,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = PlaybackPlayerTokens.iconSize,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(PlaybackPlayerTokens.touchTarget)
            .clip(CircleShape)
            .clickable(role = Role.Button, interactionSource = source, indication = null, onClick = onClick)
            .expressivePress(source, CircleShape, ExpressivePressSize.CHROME, ink = PlaybackPlayerTokens.foreground)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        PlaybackIcon(icon, PlaybackPlayerTokens.foreground, iconSize = iconSize)
    }
}

@Composable
private fun PlaybackChromeTextButton(text: String, description: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .heightIn(min = PlaybackPlayerTokens.touchTarget)
            .widthIn(min = PlaybackPlayerTokens.touchTarget)
            .clip(RoundedCornerShape(percent = 50))
            .clickable(role = Role.Button, interactionSource = source, indication = null, onClick = onClick)
            .expressivePress(source, CircleShape, ExpressivePressSize.CHROME, ink = PlaybackPlayerTokens.foreground)
            .padding(horizontal = 8.dp)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = PlaybackPlayerTokens.foreground,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = PlaybackPlayerTokens.textSize),
            maxLines = 1,
        )
    }
}

// --------------------------------------------------------------------- 进出场（100ms 干脆滑动，对标 PiliPlus AppBarAni）

private fun topEnter(reduced: Boolean): EnterTransition = if (reduced) {
    fadeIn(tween(PlaybackPlayerTokens.slideMillis))
} else {
    slideInVertically(tween(PlaybackPlayerTokens.slideMillis)) { -it }
}

private fun topExit(reduced: Boolean): ExitTransition = if (reduced) {
    fadeOut(tween(PlaybackPlayerTokens.slideMillis))
} else {
    slideOutVertically(tween(PlaybackPlayerTokens.slideMillis)) { -it }
}

private fun bottomEnter(reduced: Boolean): EnterTransition = if (reduced) {
    fadeIn(tween(PlaybackPlayerTokens.slideMillis))
} else {
    slideInVertically(tween(PlaybackPlayerTokens.slideMillis)) { (it * 1.2f).roundToInt() }
}

private fun bottomExit(reduced: Boolean): ExitTransition = if (reduced) {
    fadeOut(tween(PlaybackPlayerTokens.slideMillis))
} else {
    slideOutVertically(tween(PlaybackPlayerTokens.slideMillis)) { (it * 1.2f).roundToInt() }
}

/** 时间文本：`mm:ss`，超过一小时用 `hh:mm:ss`。 */
internal fun formatPlayerTime(millis: Int): String {
    val total = millis.coerceAtLeast(0) / 1000
    val hours = total / 3600
    val minutes = total % 3600 / 60
    val seconds = total % 60
    return if (hours > 0) {
        "${hours.toString().padStart(2, '0')}:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    }
}
