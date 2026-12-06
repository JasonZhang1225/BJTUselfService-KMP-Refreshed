package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.common.expressivePress

private enum class PlaybackMenu { Rate, More }

/**
 * 播放器控制层（Wave 6，B 站式 chrome）。
 *
 * 画在 `PlaybackVideoSurface` 与 `PlaybackGestureLayer` 之上：
 * 顶部返回 + 标题（只在控制层可见时出现）、中央播放/缓冲/错误/重播、底部自绘进度条 +
 * 时间 + 倍速 + 全屏 + 「更多」（两路声音/画面）、全屏锁、HUD。
 * 控制层本身没有 pointerInput：空白处的事件继续落到手势层，孩子控件先消费。
 *
 * @param title 课节标题；[subtitle] 时间与教室，可为空。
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
    // 每次点按都给 epoch +1，让 3 秒计时重新开始；拖动/加速由状态本身暂停计时。
    var epoch by remember { mutableStateOf(0) }
    val interacted = { epoch += 1 }

    val autoHideAllowed = playbackControlsAutoHideAllowed(state = state, menuOpen = menu != null)
    LaunchedEffect(autoHideAllowed, epoch) {
        if (!autoHideAllowed) return@LaunchedEffect
        delay(PlaybackPlayerTokens.controlsAutoHideMillis)
        controller.hideControls()
    }

    val hint = state.hint
    LaunchedEffect(hint) {
        if (hint == null) return@LaunchedEffect
        delay(PlaybackPlayerTokens.hintMillis)
        controller.consumeHint()
    }

    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = state.controlsVisible && !state.locked,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = topEnter(reduceMotion),
            exit = topExit(reduceMotion),
        ) {
            PlaybackTopOverlay(title = title, subtitle = subtitle, onBack = onBack, onInteract = interacted)
        }

        AnimatedVisibility(
            visible = state.controlsVisible && !state.locked,
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn(tween(PlaybackPlayerTokens.fadeMillis)),
            exit = fadeOut(tween(PlaybackPlayerTokens.fadeMillis)),
        ) {
            PlaybackCenterOverlay(controller = controller, state = state, onInteract = interacted)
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
            )
        }

        if (state.fullscreen && (state.controlsVisible || state.locked)) {
            PlaybackLockButton(
                locked = state.locked,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = PlaybackPlayerTokens.lockInset),
                onClick = {
                    interacted()
                    controller.setLocked(!state.locked)
                },
            )
        }

        hint?.let { PlaybackHud(it, Modifier.align(Alignment.Center)) }
    }
}

// --------------------------------------------------------------------- 顶部

@Composable
private fun PlaybackTopOverlay(title: String, subtitle: String, onBack: () -> Unit, onInteract: () -> Unit) {
    Box(
        Modifier.fillMaxWidth()
            .heightIn(min = PlaybackPlayerTokens.topBarMinHeight)
            .background(
                Brush.verticalGradient(
                    listOf(PlaybackPlayerTokens.gradient, PlaybackPlayerTokens.gradient.copy(alpha = 0f)),
                ),
            ),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                .padding(horizontal = PlaybackPlayerTokens.edgeMargin, vertical = PlaybackPlayerTokens.edgeMargin),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlaybackChromeButton(
                icon = PlaybackIcon.Back,
                description = "返回",
                onClick = {
                    onInteract()
                    onBack()
                },
            )
            Spacer(Modifier.width(PlaybackPlayerTokens.gapMedium))
            Column(Modifier.weight(1f)) {
                if (title.isNotBlank()) {
                    Text(
                        text = title,
                        color = PlaybackPlayerTokens.foreground,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = PlaybackPlayerTokens.textSize),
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

// --------------------------------------------------------------------- 中央

@Composable
private fun PlaybackCenterOverlay(
    controller: PlaybackPlayerController,
    state: PlaybackPlayerState,
    onInteract: () -> Unit,
) {
    when (state.phase) {
        PlaybackPhase.Idle, PlaybackPhase.Loading -> PlaybackSpinner(size = 28.dp)

        PlaybackPhase.Error -> Column(
            Modifier.background(PlaybackPlayerTokens.scrim, RoundedCornerShape(PlaybackPlayerTokens.hudRadius))
                .padding(horizontal = PlaybackPlayerTokens.gapLarge, vertical = PlaybackPlayerTokens.gapLarge),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = state.errorMessage ?: "画面加载失败",
                color = PlaybackPlayerTokens.foreground,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = PlaybackPlayerTokens.textSize),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(PlaybackPlayerTokens.gapSmall))
            PlaybackChromeTextButton(
                text = "重试",
                description = "重试",
                onClick = {
                    onInteract()
                    controller.retry()
                },
            )
        }

        PlaybackPhase.Ended -> PlaybackCenterButton(PlaybackIcon.Replay, "重播") {
            onInteract()
            controller.play()
        }
        else -> Box(contentAlignment = Alignment.Center) {
            if (state.phase == PlaybackPhase.Buffering) {
                PlaybackSpinner(size = PlaybackPlayerTokens.bufferingRing, strokeFraction = 0.06f)
            }
            PlaybackCenterButton(
                icon = if (state.playing) PlaybackIcon.Pause else PlaybackIcon.Play,
                description = if (state.playing) "暂停" else "播放",
                debounceDoubleTap = true,
            ) {
                onInteract()
                controller.toggle()
            }
        }
    }
}

@Composable
private fun PlaybackCenterButton(
    icon: PlaybackIcon,
    description: String,
    debounceDoubleTap: Boolean = false,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    // 中央键与手势层重叠：双击它时会连续两次 click。这里把 300ms 内的第二次点击并成一次，
    // 与“双击播放/暂停”的语义一致，而不是“开—关—开—关”。
    val clock = remember { TimeSource.Monotonic.markNow() }
    var lastClickAt by remember { mutableStateOf(-1L) }
    Box(
        Modifier.size(PlaybackPlayerTokens.touchTarget)
            .clip(CircleShape)
            .clickable(role = Role.Button, interactionSource = source, indication = null) {
                if (debounceDoubleTap) {
                    val now = clock.elapsedNow().inWholeMilliseconds
                    if (now - lastClickAt < PlaybackGestureTokens.doubleTapMillis) return@clickable
                    lastClickAt = now
                }
                onClick()
            }
            .expressivePress(source, CircleShape, ExpressivePressSize.CHROME, ink = PlaybackPlayerTokens.foreground)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        PlaybackIcon(icon, PlaybackPlayerTokens.foreground, Modifier.size(PlaybackPlayerTokens.centerVisual))
    }
}

/** 加载/缓冲环。减少动态效果时退为静态弧，不循环旋转。 */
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

// --------------------------------------------------------------------- 底部

@Composable
private fun PlaybackBottomOverlay(
    controller: PlaybackPlayerController,
    state: PlaybackPlayerState,
    menu: PlaybackMenu?,
    onMenuChange: (PlaybackMenu?) -> Unit,
    onInteract: () -> Unit,
) {
    Box(
        Modifier.fillMaxWidth()
            .heightIn(min = PlaybackPlayerTokens.bottomBarMinHeight)
            .background(
                Brush.verticalGradient(
                    listOf(PlaybackPlayerTokens.gradient.copy(alpha = 0f), PlaybackPlayerTokens.gradient),
                ),
            ),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(horizontal = PlaybackPlayerTokens.edgeMargin, vertical = PlaybackPlayerTokens.gapMedium),
        ) {
            PlaybackProgressBar(controller = controller, state = state)
            // 「更多」不再用 Popup（在 iOS 全屏里会卡住），直接展开在控制条上方。
            if (menu == PlaybackMenu.More && state.hasSecondStream) {
                Spacer(Modifier.height(PlaybackPlayerTokens.gapSmall))
                PlaybackMorePanel(state = state, controller = controller, onInteract = onInteract)
            }
            Spacer(Modifier.height(PlaybackPlayerTokens.gapSmall))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${formatPlayerTime(state.displayPositionMillis)} / ${formatPlayerTime(state.durationMillis)}",
                    color = PlaybackPlayerTokens.foregroundSecondary,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = PlaybackPlayerTokens.captionSize),
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
                PlaybackRateButton(
                    selected = state.normalRate,
                    expanded = menu == PlaybackMenu.Rate,
                    onToggle = {
                        onInteract()
                        onMenuChange(if (menu == PlaybackMenu.Rate) null else PlaybackMenu.Rate)
                    },
                    onDismiss = { onMenuChange(null) },
                    onSelect = {
                        onInteract()
                        controller.setRate(it)
                        onMenuChange(null)
                    },
                )
                Spacer(Modifier.width(PlaybackPlayerTokens.gapSmall))
                PlaybackChromeButton(
                    icon = if (state.fullscreen) PlaybackIcon.ExitFullscreen else PlaybackIcon.Fullscreen,
                    description = if (state.fullscreen) "退出全屏" else "全屏",
                    onClick = {
                        onInteract()
                        controller.setFullscreen(!state.fullscreen)
                    },
                )
                if (state.hasSecondStream) {
                    Spacer(Modifier.width(PlaybackPlayerTokens.gapSmall))
                    PlaybackMoreButton(
                        expanded = menu == PlaybackMenu.More,
                        onToggle = {
                            onInteract()
                            onMenuChange(if (menu == PlaybackMenu.More) null else PlaybackMenu.More)
                        },
                    )
                }
            }
        }
    }
}

/**
 * 自绘进度条：已播 / 缓冲 / 拇指三段；拖动只调 `beginScrub/updateScrub`，松手才 `commitScrub`
 * 提交一次 seek；拖动时时间气泡跟着拇指走。
 */
@Composable
private fun PlaybackProgressBar(controller: PlaybackPlayerController, state: PlaybackPlayerState) {
    val density = LocalDensity.current
    val accent = playbackAccent()
    val durationMillis = state.durationMillis
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .height(PlaybackPlayerTokens.progressCanvasHeight)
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
                    controller.beginScrub(millisAt(down.position.x))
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
            val trackY = size.height - PlaybackPlayerTokens.progressTrack.toPx() * 2f - 2.dp.toPx()
            val stroke = PlaybackPlayerTokens.progressTrack.toPx()
            fun segment(from: Float, to: Float, color: Color) {
                if (to <= from) return
                drawLine(
                    color = color,
                    start = Offset(from * size.width, trackY),
                    end = Offset(to * size.width, trackY),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
            segment(0f, 1f, PlaybackPlayerTokens.track)
            segment(0f, state.bufferedProgress, PlaybackPlayerTokens.foreground.copy(alpha = 0.32f))
            segment(0f, state.progress, accent)
            val thumbRadius = with(density) {
                if (state.scrubMillis != null) PlaybackPlayerTokens.progressThumbDragging.toPx()
                else PlaybackPlayerTokens.progressThumb.toPx()
            } / 2f
            drawCircle(
                color = PlaybackPlayerTokens.foreground,
                radius = thumbRadius,
                center = Offset(state.progress * size.width, trackY),
            )
        }
        if (state.scrubMillis != null) {
            val thumbX = maxWidth * state.progress
            val half = BubbleWidth / 2
            val maxX = (maxWidth - BubbleWidth).coerceAtLeast(0.dp)
            PlaybackTimeBubble(
                millis = state.displayPositionMillis,
                modifier = Modifier.align(Alignment.TopStart).offset(
                    x = (thumbX - half).coerceIn(0.dp, maxX),
                    y = 0.dp,
                ),
            )
        }
    }
}

private val BubbleWidth = 64.dp

@Composable
private fun PlaybackTimeBubble(millis: Int, modifier: Modifier) {
    Box(
        modifier.background(PlaybackPlayerTokens.hudSurface, RoundedCornerShape(PlaybackPlayerTokens.hudRadius))
            .widthIn(min = BubbleWidth)
            .padding(horizontal = PlaybackPlayerTokens.gapSmall, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = formatPlayerTime(millis),
            color = PlaybackPlayerTokens.foreground,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = PlaybackPlayerTokens.captionSize),
            maxLines = 1,
        )
    }
}

// --------------------------------------------------------------------- 菜单与按钮

@Composable
private fun PlaybackRateButton(
    selected: Float,
    expanded: Boolean,
    onToggle: () -> Unit,
    onDismiss: () -> Unit,
    onSelect: (Float) -> Unit,
) {
    Box {
        PlaybackChromeTextButton(
            text = playbackRateLabelFor(selected),
            description = "倍速",
            onClick = onToggle,
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            shape = ExpressiveCorners.menuContainerShape,
        ) {
            playbackRateOptions.forEach { rate ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = playbackRateLabelFor(rate),
                            color = if (rate == selected) playbackAccent() else MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    },
                    trailingIcon = if (rate == selected) {
                        { PlaybackIcon(PlaybackIcon.Check, playbackAccent()) }
                    } else {
                        null
                    },
                    onClick = { onSelect(rate) },
                )
            }
        }
    }
}

@Composable
private fun PlaybackMoreButton(expanded: Boolean, onToggle: () -> Unit) {
    PlaybackChromeButton(
        icon = PlaybackIcon.More,
        description = if (expanded) "收起画面与声音" else "画面与声音",
        onClick = onToggle,
    )
}

/**
 * 「更多」面板：画面与声音各一组，直接铺在控制条上方。
 * 用普通行而不是 [ConnectedChoiceRow]：分段控件在弹层/浮层里测量不稳，
 * iOS 全屏点开时曾直接卡住；这里每行 44.dp，标签完整，也顺便避免“并排/只看两路”
 * 被误读成三路画面。
 */
@Composable
private fun PlaybackMorePanel(
    state: PlaybackPlayerState,
    controller: PlaybackPlayerController,
    onInteract: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .background(PlaybackPlayerTokens.hudSurface, RoundedCornerShape(PlaybackPlayerTokens.hudRadius))
            .padding(horizontal = PlaybackPlayerTokens.gapMedium, vertical = PlaybackPlayerTokens.gapSmall),
    ) {
        Text(
            text = "画面",
            color = PlaybackPlayerTokens.foregroundSecondary,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = PlaybackPlayerTokens.captionSize),
        )
        playbackLayoutOptions(state.streamLabels.size).forEach { option ->
            PlaybackMenuRow(
                label = when (option) {
                    PLAYBACK_LAYOUT_ALL -> "两路并排"
                    else -> "只看${state.streamLabels.getOrElse(option) { "第 ${option + 1} 路" }}"
                },
                selected = state.layout == option,
                onClick = {
                    onInteract()
                    controller.selectLayout(option)
                },
            )
        }
        Spacer(Modifier.height(PlaybackPlayerTokens.gapSmall))
        Text(
            text = "声音",
            color = PlaybackPlayerTokens.foregroundSecondary,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = PlaybackPlayerTokens.captionSize),
        )
        state.streamLabels.indices.forEach { index ->
            PlaybackMenuRow(
                label = state.streamLabels.getOrElse(index) { "第 ${index + 1} 路" },
                selected = state.audioIndex == index,
                onClick = {
                    onInteract()
                    controller.selectAudio(index)
                },
            )
        }
    }
}

@Composable
private fun PlaybackMenuRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(PlaybackPlayerTokens.gapSmall))
            .clickable(onClick = onClick)
            .padding(horizontal = PlaybackPlayerTokens.gapSmall, vertical = PlaybackPlayerTokens.gapSmall),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = if (selected) playbackAccent() else PlaybackPlayerTokens.foreground,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = PlaybackPlayerTokens.textSize),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            PlaybackIcon(PlaybackIcon.Check, tint = playbackAccent(), iconSize = PlaybackPlayerTokens.iconSize)
        }
    }
}

internal fun playbackLayoutOptions(streamCount: Int): List<Int> =
    buildList {
        add(PLAYBACK_LAYOUT_ALL)
        repeat(streamCount.coerceIn(1, 2)) { add(it) }
    }

@Composable
private fun PlaybackLockButton(locked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    PlaybackChromeButton(
        icon = if (locked) PlaybackIcon.Lock else PlaybackIcon.Unlock,
        description = if (locked) "解锁" else "锁定屏幕",
        modifier = modifier,
        onClick = onClick,
    )
}

@Composable
private fun PlaybackChromeButton(
    icon: PlaybackIcon,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier.size(PlaybackPlayerTokens.touchTarget)
            .clip(CircleShape)
            .clickable(role = Role.Button, interactionSource = source, indication = null, onClick = onClick)
            .expressivePress(source, CircleShape, ExpressivePressSize.CHROME, ink = PlaybackPlayerTokens.foreground)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        PlaybackIcon(icon, PlaybackPlayerTokens.foreground, Modifier.size(PlaybackPlayerTokens.iconSize))
    }
}

@Composable
private fun PlaybackChromeTextButton(text: String, description: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.heightIn(min = PlaybackPlayerTokens.touchTarget)
            .widthIn(min = PlaybackPlayerTokens.touchTarget)
            .clip(RoundedCornerShape(percent = 50))
            .clickable(role = Role.Button, interactionSource = source, indication = null, onClick = onClick)
            .expressivePress(source, CircleShape, ExpressivePressSize.CHROME, ink = PlaybackPlayerTokens.foreground)            .padding(horizontal = PlaybackPlayerTokens.gapSmall)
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

// --------------------------------------------------------------------- HUD

@Composable
private fun PlaybackHud(hint: PlaybackHint, modifier: Modifier) {
    Box(
        modifier.background(PlaybackPlayerTokens.hudSurface, RoundedCornerShape(PlaybackPlayerTokens.hudRadius))
            .padding(horizontal = PlaybackPlayerTokens.gapMedium, vertical = PlaybackPlayerTokens.gapSmall),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = hint.text,
            color = PlaybackPlayerTokens.foreground,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = PlaybackPlayerTokens.textSize),
            maxLines = 1,
        )
    }
}

// --------------------------------------------------------------------- 进出场

private fun topEnter(reduced: Boolean): EnterTransition = if (reduced) {
    fadeIn(tween(PlaybackPlayerTokens.fadeMillis))
} else {
    slideInVertically(tween(PlaybackPlayerTokens.slideMillis)) { -it } + fadeIn(tween(PlaybackPlayerTokens.fadeMillis))
}

private fun topExit(reduced: Boolean): ExitTransition = if (reduced) {
    fadeOut(tween(PlaybackPlayerTokens.fadeMillis))
} else {
    slideOutVertically(tween(PlaybackPlayerTokens.slideMillis)) { -it } + fadeOut(tween(PlaybackPlayerTokens.fadeMillis))
}

private fun bottomEnter(reduced: Boolean): EnterTransition = if (reduced) {
    fadeIn(tween(PlaybackPlayerTokens.fadeMillis))
} else {
    slideInVertically(tween(PlaybackPlayerTokens.slideMillis)) { it } + fadeIn(tween(PlaybackPlayerTokens.fadeMillis))
}

private fun bottomExit(reduced: Boolean): ExitTransition = if (reduced) {
    fadeOut(tween(PlaybackPlayerTokens.fadeMillis))
} else {
    slideOutVertically(tween(PlaybackPlayerTokens.slideMillis)) { it } + fadeOut(tween(PlaybackPlayerTokens.fadeMillis))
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
