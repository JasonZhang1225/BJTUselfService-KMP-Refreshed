package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.LocalReduceTransparency
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll

/**
 * A shared sheet whose iOS presentation is owned by UIKit.
 *
 * On iOS the composition is hosted inside a real
 * `UISheetPresentationController`; UIKit therefore supplies the system
 * rounded surface, grabber, detent transition, background material and
 * interactive dismissal. Compose's Material sheet is only the non-iOS
 * fallback (and remains useful in previews/tests without a host controller).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppleSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    needsFullHeight: Boolean = false,
    scrollableBody: Boolean = false,
    /**
     * iOS 按正文实际高度展开（自定义 detent）。各平台都由 sheet 负责滚动和底部安全区，
     * content 里不要再套 verticalScroll；非 iOS 的底部 sheet 本来就按内容高度展开。
     */
    fitContentHeight: Boolean = false,
    title: String? = null,
    confirmLabel: String? = null,
    confirmEnabled: Boolean = true,
    onConfirm: (() -> Unit)? = null,
    todayLabel: String? = null,
    todayEnabled: Boolean = true,
    onToday: (() -> Unit)? = null,
    dismissLabel: String? = null,
    dismissEnabled: Boolean = true,
    showDismissButton: Boolean = true,
    /** false 时不能下滑、点外部或返回键关闭，只能点标题栏按钮（如必须确认的版本说明）。 */
    dismissible: Boolean = true,
    /**
     * 仅非 iOS 底部 sheet 生效的 opt-in：为 true 时只有顶部抓手/标题区可下拉关闭，
     * 正文滚动与内容区手势（如座位图缩放、拖拽）不会拖关 sheet。
     * iOS 原生 sheet 无法把交互式下拉限定在标题区，改为关闭系统下滑关闭（仍可点关闭按钮）。
     * 默认 false，其他页面保持整张 sheet 可下拉的既有行为。
     */
    dragDismissOnlyFromHeader: Boolean = false,
    /** 仅非 iOS 回退弹层生效：在固定标题栏与正文滚动区之间画一条极淡 0.5.dp 分割线。 */
    headerDivider: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val hostPresenter = LocalNativeSheetPresenter.current
    // 宿主可能同时拥有正在关闭的课程详情和刚打开的周数选择器。
    // 不能让旧组合的 onDispose 或原生关闭回调操作后一个弹层。
    val presenter = remember(hostPresenter) { hostPresenter?.createPresentation() }

    if (presenter != null) {
        // The native controller starts a separate composition. Capture the calling tree's tokens.
        val appColorScheme = MaterialTheme.colorScheme
        val appTypography = MaterialTheme.typography
        val appShapes = MaterialTheme.shapes
        val appMotionScheme = MaterialTheme.motionScheme
        val appContentColor = LocalContentColor.current
        val appFontScale = LocalDensity.current.fontScale
        val reduceMotion = LocalReduceMotion.current
        val reduceTransparency = LocalReduceTransparency.current
        // iOS 默认按正文测高；只有正文自己滚动（懒加载列表、整页工作区）时才用全高 detent。
        val measuresContent = !scrollableBody
        val currentContent = @Composable {
            MaterialExpressiveTheme(
                colorScheme = appColorScheme,
                motionScheme = appMotionScheme,
                typography = appTypography,
                shapes = appShapes,
            ) {
                val density = Density(LocalDensity.current.density, appFontScale)
                CompositionLocalProvider(
                    LocalContentColor provides appContentColor,
                    LocalDensity provides density,
                    LocalReduceMotion provides reduceMotion,
                    LocalReduceTransparency provides reduceTransparency,
                    LocalDismissNativeSheet provides presenter::dismiss,
                ) {
                    val horizontalBounds = if (LocalNativeSheetContentBoundsHandled.current) Modifier else
                        Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    if (measuresContent) {
                        CompositionLocalProvider(LocalSheetMeasuresContent provides true) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight()
                                    .then(horizontalBounds)
                                    .verticalScroll(rememberScrollState())
                                    // verticalScroll 会把 fillMaxHeight 的最小高度传给内容；不清掉的话
                                    // 量到的永远 ≥ 当前 sheet 高度，回报后 sheet 越长越高。
                                    .wrapContentHeight(Alignment.Top)
                                    // 底部安全区是滚动内容末尾的留白，不是视口外的边距：视口一直到 sheet 底边，
                                    // 内容可以滑到 home indicator 下面，不会在底边上方被截成一条。
                                    // 安全区不计入 detent（UIKit 另加），所以量高度时排除在外。
                                    .windowInsetsPadding(WindowInsets.bottomSystemBars)
                                    .onSizeChanged { size ->
                                        presenter.setFittedContentHeight(with(density) { size.height.toDp().value })
                                    }
                                    .padding(top = 8.dp),
                                content = content,
                            )
                        }
                        return@CompositionLocalProvider
                    }
                    // 正文自带懒加载列表或整页工作区：全高 detent，视口到 sheet 底边。底部安全区经
                    // LocalBottomBarClearance 交给正文放进滚动内容末尾（页面组件本来就消费它）。
                    val bottomInset = WindowInsets.bottomSystemBars.asPaddingValues().calculateBottomPadding()
                    CompositionLocalProvider(LocalBottomBarClearance provides bottomInset) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight()
                                .then(horizontalBounds),
                            content = content,
                        )
                    }
                }
            }
        }
        SideEffect {
            presenter.setInteractiveDismissDisabled(!dismissible || dragDismissOnlyFromHeader)
            presenter.setScrollableBody(scrollableBody)
            presenter.update(
                content = currentContent,
                onDismissRequest = onDismissRequest,
                title = title,
                confirmLabel = confirmLabel,
                confirmEnabled = confirmEnabled,
                onConfirm = onConfirm,
                todayLabel = todayLabel,
                todayEnabled = todayEnabled,
                onToday = onToday,
                dismissLabel = dismissLabel,
                dismissEnabled = dismissEnabled,
                showDismissButton = showDismissButton,
            )
        }
        LaunchedEffect(presenter, needsFullHeight) {
            presenter.present(needsFullHeight && !measuresContent)
        }
        DisposableEffect(presenter) {
            onDispose { presenter.dismiss() }
        }
        return
    }

    // Non-iOS fallback: keep the shared component usable on Android/desktop
    // and in previews without introducing a platform host dependency.
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { dismissible || it != SheetValue.Hidden },
    )
    val headerOnlyDragDismiss = dragDismissOnlyFromHeader && dismissible
    var headerDragOffset by remember { mutableFloatStateOf(0f) }
    val headerDismissThresholdPx = with(LocalDensity.current) { 64.dp.toPx() }
    val latestOnDismissRequest by rememberUpdatedState(onDismissRequest)
    fun headerDragToDismiss(): Modifier = if (!headerOnlyDragDismiss) {
        Modifier
    } else {
        Modifier.pointerInput(headerOnlyDragDismiss) {
            detectVerticalDragGestures(
                onDragStart = { headerDragOffset = 0f },
                onVerticalDrag = { change, dragAmount ->
                    change.consume()
                    headerDragOffset = (headerDragOffset + dragAmount).coerceAtLeast(0f)
                },
                onDragEnd = {
                    val shouldDismiss = headerDragOffset >= headerDismissThresholdPx
                    headerDragOffset = 0f
                    if (shouldDismiss) latestOnDismissRequest()
                },
                onDragCancel = { headerDragOffset = 0f },
            )
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        // headerOnly 模式关闭 Material 整张 sheet 的拖拽，改由顶部抓手/标题区承担下拉关闭，
        // 避免正文滚动和内部手势误拖关弹层。
        sheetGesturesEnabled = dismissible && !dragDismissOnlyFromHeader,
        containerColor = BottomSheetDefaults.ContainerColor,
        tonalElevation = 0.dp,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(headerDragToDismiss())
                    .then(
                        if (headerOnlyDragDismiss) {
                            Modifier.graphicsLayer { translationY = headerDragOffset }
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                BottomSheetDefaults.DragHandle()
            }
        },
        content = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (needsFullHeight) Modifier.fillMaxHeight() else Modifier)
                    .then(
                        if (headerOnlyDragDismiss) {
                            Modifier.graphicsLayer { translationY = headerDragOffset }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                if (title != null || confirmLabel != null || todayLabel != null ||
                    dismissLabel != null || showDismissButton
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(headerDragToDismiss())
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        title?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (confirmLabel != null && onConfirm != null) {
                            TextButton(
                                onClick = onConfirm,
                                enabled = confirmEnabled,
                            ) { Text(confirmLabel) }
                        }
                        if (todayLabel != null && onToday != null) {
                            TextButton(
                                onClick = onToday,
                                enabled = todayEnabled,
                            ) { Text(todayLabel) }
                        }
                        if (dismissLabel != null) {
                            TextButton(
                                onClick = onDismissRequest,
                                enabled = dismissEnabled,
                            ) { Text(dismissLabel) }
                        } else if (showDismissButton) {
                            TextButton(
                                onClick = onDismissRequest,
                                enabled = dismissEnabled,
                            ) { Text("关闭") }
                        }
                    }
                }
                if (headerDivider) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    )
                }
                // 与 iOS 全高 sheet 一致：自带滚动的正文经 LocalBottomBarClearance 把底部系统栏放进滚动末尾；
                // fitContentHeight 已由外层滚动加上，置 0 免得重复。
                val sheetBottomClearance = if (fitContentHeight) 0.dp else
                    WindowInsets.bottomSystemBars.asPaddingValues().calculateBottomPadding()
                CompositionLocalProvider(LocalBottomBarClearance provides sheetBottomClearance) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (needsFullHeight) Modifier.weight(1f) else Modifier)
                            // 与 iOS 同义：fitContentHeight 的 content 不自带滚动和底部安全区，由 sheet 提供。
                            .then(
                                if (fitContentHeight) {
                                    // Windows 触摸屏要靠 desktopTouchScroll 才能拖动滚动，原生滚动的平台上它不起作用。
                                    val fitScroll = rememberScrollState()
                                    Modifier
                                        .verticalScroll(fitScroll)
                                        .desktopTouchScroll(fitScroll)
                                        .clipToBounds()
                                        .windowInsetsPadding(WindowInsets.bottomSystemBars)
                                } else {
                                    Modifier
                                },
                            ),
                        content = content,
                    )
                }
            }
        },
    )
}

/** Bottom inset lives in the scrolling content so a long sheet does not leave a blank home-indicator strip. */
@Composable
internal fun Modifier.sheetScrollContentPadding(): Modifier {
    // 测高的 sheet 已由外层把安全区放进滚动内容末尾，这里不再重复。
    if (LocalSheetMeasuresContent.current) return padding(horizontal = 20.dp).padding(bottom = 16.dp)
    val bottomInset = WindowInsets.bottomSystemBars.asPaddingValues().calculateBottomPadding()
    return padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 16.dp + bottomInset)
}

/** 为 true 时外层 sheet 正在按正文测高并统一负责滚动（iOS 原生 sheet）。 */
val LocalSheetMeasuresContent = compositionLocalOf { false }

/**
 * sheet 正文的纵向滚动。iOS 测高时由 sheet 统一滚动，正文再套 verticalScroll 会在测量时崩溃，
 * 所以这里变成空操作；Android/桌面及不测高的场景照常滚动（含 Windows 触屏拖动）。
 */
@Composable
fun Modifier.sheetBodyScroll(state: ScrollState): Modifier =
    if (LocalSheetMeasuresContent.current) this else verticalScroll(state).desktopTouchScroll(state)

/** iOS uses the host-owned system sheet; other platforms keep a Material dialog. */
@Composable
fun AppleSheetOrAlert(
    onDismissRequest: () -> Unit,
    title: String?,
    confirmLabel: String? = null,
    onConfirm: (() -> Unit)? = null,
    confirmEnabled: Boolean = true,
    todayLabel: String? = null,
    todayEnabled: Boolean = true,
    onToday: (() -> Unit)? = null,
    dismissLabel: String? = null,
    dismissEnabled: Boolean = true,
    showDismissButton: Boolean = true,
    needsFullHeight: Boolean = false,
    scrollableBody: Boolean = false,
    /** iOS 按正文高度展开；Android 对话框正文改为可滚动。两端 content 里都不要再套 verticalScroll。 */
    fitContentHeight: Boolean = false,
    /** false 时 iOS sheet 不能下滑关闭，回退对话框不响应点外部与返回键。 */
    dismissible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (currentPlatform().family == PlatformFamily.IOS) {
        // On iOS the title and actions are UIBarButtonItems in the native sheet
        // navigation bar. Compose supplies only the body; it does not imitate
        // the system sheet chrome with Material buttons.
        AppleSheet(
            onDismissRequest = onDismissRequest,
            needsFullHeight = needsFullHeight,
            scrollableBody = scrollableBody,
            fitContentHeight = fitContentHeight,
            title = title,
            confirmLabel = confirmLabel,
            confirmEnabled = confirmEnabled,
            onConfirm = onConfirm,
            todayLabel = todayLabel,
            todayEnabled = todayEnabled,
            onToday = onToday,
            dismissLabel = dismissLabel,
            dismissEnabled = dismissEnabled,
            showDismissButton = showDismissButton,
            dismissible = dismissible,
        ) {
            content()
        }
    } else {
        val fallbackConfirmLabel = confirmLabel ?: if (showDismissButton) "关闭" else null
        AlertDialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(dismissOnBackPress = dismissible, dismissOnClickOutside = dismissible),
            title = title?.let { { Text(it) } },
            // AlertDialog 的正文区高度受限但不滚动，内容超高（如 HyperOS 小窗）时按钮会被裁掉。
            text = {
                // 居中对话框不需要页面的底栏净空，别让页面传下来的值在正文末尾垫出空白。
                CompositionLocalProvider(LocalBottomBarClearance provides 0.dp) {
                    Column(if (fitContentHeight) Modifier.verticalScroll(rememberScrollState()) else Modifier) { content() }
                }
            },
            confirmButton = if (fallbackConfirmLabel != null) {
                {
                    TextButton(
                        onClick = onConfirm ?: onDismissRequest,
                        enabled = if (confirmLabel != null) confirmEnabled else dismissEnabled,
                    ) {
                        Text(fallbackConfirmLabel)
                    }
                }
            } else {
                {}
            },
            dismissButton = dismissLabel?.let { label ->
                { TextButton(onClick = onDismissRequest, enabled = dismissEnabled) { Text(label) } }
            },
        )
    }
}


private const val WIDE_DIALOG_WIDTH_FRACTION = 0.88f
private const val WIDE_DIALOG_HEIGHT_FRACTION = 0.86f
private val WIDE_DIALOG_MAX_WIDTH = 1320.dp
private val WIDE_DIALOG_MAX_HEIGHT = 920.dp
private val WIDE_DIALOG_EDGE_MARGIN = 12.dp

/**
 * 宽屏/横屏分栏弹层外壳：占窗口约 88% 宽 × 86% 高（最大宽高适配平板与桌面）的居中对话框。
 *
 * - 彻底禁用底部 sheet 下拉手势，只能通过关闭按钮、Esc、Android 返回键或点击遮罩关闭；
 * - 遮罩点击按面板范围二次判定，面板内点击不会被误判为点外部；
 * - 内容固定在窗口范围内，避免溢出；正文自行负责分栏与列内滚动（外层不再套统一滚动）。
 */
@Composable
fun AppleWideDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    dismissible: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = { if (dismissible) onDismissRequest() },
        properties = DialogProperties(
            dismissOnBackPress = dismissible,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val colors = MaterialTheme.colorScheme
            val focusRequester = remember { FocusRequester() }
            val panelWidth = (maxWidth * WIDE_DIALOG_WIDTH_FRACTION)
                .coerceAtMost(WIDE_DIALOG_MAX_WIDTH)
                .coerceAtMost((maxWidth - WIDE_DIALOG_EDGE_MARGIN * 2).coerceAtLeast(0.dp))
            val panelHeight = (maxHeight * WIDE_DIALOG_HEIGHT_FRACTION)
                .coerceAtMost(WIDE_DIALOG_MAX_HEIGHT)
                .coerceAtMost((maxHeight - WIDE_DIALOG_EDGE_MARGIN * 2).coerceAtLeast(0.dp))

            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(colors.scrim.copy(alpha = 0.42f))
                    .then(
                        if (dismissible) {
                            Modifier.pointerInput(dismissible, panelWidth, panelHeight) {
                                val panelLeft = (size.width - panelWidth.toPx()) / 2f
                                val panelTop = (size.height - panelHeight.toPx()) / 2f
                                detectTapGestures { position ->
                                    val insidePanel = position.x in panelLeft..(panelLeft + panelWidth.toPx()) &&
                                        position.y in panelTop..(panelTop + panelHeight.toPx())
                                    if (!insidePanel) onDismissRequest()
                                }
                            }
                        } else {
                            Modifier.pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        awaitPointerEvent().changes.forEach { it.consume() }
                                    }
                                }
                            }
                        },
                    ),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(panelWidth, panelHeight)
                    .focusRequester(focusRequester)
                    .focusable()
                    .onPreviewKeyEvent { event ->
                        if (event.key == Key.Escape) {
                            if (event.type == KeyEventType.KeyDown && dismissible) onDismissRequest()
                            true
                        } else {
                            false
                        }
                    }
                    // 让面板成为指针命中的最上层节点，遮罩不会收到面板内部的点击。
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent()
                            }
                        }
                    },
            ) {
                content()
            }
            LaunchedEffect(focusRequester) {
                runCatching { focusRequester.requestFocus() }
            }
        }
    }
}
