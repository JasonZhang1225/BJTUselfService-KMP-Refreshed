package team.bjtuss.bjtuselfservice.shared.feature.mailbox

import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardRow
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveDetailPane
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveEmptyStateCard
import team.bjtuss.bjtuselfservice.shared.feature.common.DetailPaneIcon
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveDetailScroll
import team.bjtuss.bjtuselfservice.shared.feature.common.WorkspaceLoadingState
import team.bjtuss.bjtuselfservice.shared.feature.theme.pageCanvas
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.files.FileGateway
import team.bjtuss.bjtuselfservice.shared.domain.mailbox.MailComposeDraft
import team.bjtuss.bjtuselfservice.shared.domain.mailbox.MailMessage
import team.bjtuss.bjtuselfservice.shared.domain.mailbox.MailSummary
import team.bjtuss.bjtuselfservice.shared.feature.common.GroupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.common.groupedCardPosition
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollColumn
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollLazyColumn
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleMenuPickerCard
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleMenuOption
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.util.SchoolRichTextBlock
import team.bjtuss.bjtuselfservice.shared.util.schoolRichTextToBlocks
import team.bjtuss.bjtuselfservice.shared.util.schoolRichTextToPlainMultiline
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole

private val mailboxSplitMinWidth = 980.dp

/**
 * 邮箱只读前端：宽屏为文件夹/列表/阅读三栏，紧凑屏为列表 -> 阅读二级页。
 *
 * 视觉上把“结构”和“内容”分开：文件夹是低对比度侧栏，邮件列表使用分隔行，
 * 阅读区才使用较大的留白和内容卡片。这样不会让每封邮件都像一个独立浮层。
 */
@Composable
fun MailboxWorkspace(
    model: MailboxScreenModel,
    expanded: Boolean,
    nativeDetail: Boolean = false,
    onReauthenticate: (suspend () -> Boolean)? = null,
    /** 由应用壳提供会话感知刷新；独立预览/测试时回退到模型刷新。 */
    onRefresh: (() -> Unit)? = null,
    onOpenNativeDetail: (() -> Unit)? = null,
    onOpenNativeCompose: (() -> Unit)? = null,
    /** 附件预览/保存所用的系统文件能力；未提供时附件只显示元数据。 */
    fileGateway: FileGateway? = null,
    modifier: Modifier = Modifier,
) {
    val state by model.state.collectAsState()
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    var isSessionRetrying by remember(model) { mutableStateOf(false) }

    val refreshMailbox: () -> Unit = onRefresh ?: {
        scope.launch { model.refresh() }
    }
    val retryAfterSessionFailure: () -> Unit = {
        val reauthenticate = onReauthenticate
        if (onRefresh != null) {
            refreshMailbox()
        } else if (reauthenticate == null) {
            refreshMailbox()
        } else if (!isSessionRetrying) {
            scope.launch {
                isSessionRetrying = true
                try {
                    val recovered = try {
                        reauthenticate()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        false
                    }
                    if (recovered) model.refresh()
                } finally {
                    isSessionRetrying = false
                }
            }
        }
    }

    val openCompose: (String?) -> Unit = { replyToMessageId ->
        // 紧凑端先 push 写信页，再在共享模型中准备草稿；根页不会闪出半成品编辑页。
        onOpenNativeCompose?.invoke()
        scope.launch { model.startCompose(replyToMessageId) }
    }

    LaunchedEffect(model, nativeDetail) {
        if (nativeDetail) return@LaunchedEffect
        if (model.state.value == MailboxUiState.Idle) {
            // 先让一级页转场完成，再建立邮箱会话，避免页面初次进入时出现跳动。
            delay(450)
        }
        model.initialize()
    }

    val attachmentActions = remember(model, fileGateway, onReauthenticate) {
        fileGateway?.let { gateway ->
            MailAttachmentActions(
                download = model::downloadAttachment,
                fileGateway = gateway,
                reauthenticate = onReauthenticate,
            )
        }
    }
    CompositionLocalProvider(LocalMailAttachmentActions provides attachmentActions) {
    when (val current = state) {
        MailboxUiState.Idle,
        MailboxUiState.Preparing,
        -> MailboxLoadingState(modifier)

        MailboxUiState.SessionUnavailable -> MailboxSessionUnavailable(
            onRetry = retryAfterSessionFailure,
            isRetrying = isSessionRetrying,
            canReauthenticate = onReauthenticate != null,
            modifier = modifier,
        )

        is MailboxUiState.Ready -> MailboxReadyWorkspace(
            model = model,
            state = current,
            expanded = expanded,
            nativeDetail = nativeDetail,
            onOpenNativeDetail = onOpenNativeDetail,
            onStartReply = { message -> openCompose(message.id) },
            onRefresh = refreshMailbox,
            onRetrySession = if (onReauthenticate != null || onRefresh != null) {
                retryAfterSessionFailure
            } else {
                null
            },
            isSessionRetrying = isSessionRetrying,
            onLoadMore = { scope.launch { model.loadMore() } },
            onSelectFolder = { folderId -> scope.launch { model.selectFolder(folderId) } },
            onOpenMessage = { message ->
                model.prepareMessage(message)
                scope.launch { model.openMessage(message) }
            },
            onOpenWeb = { uriHandler.openUri(current.request.url) },
            modifier = modifier,
        )
    }
    }
}

/** 写信/回复共用的编辑页；真实发送由用户在确认对话框中明确确认后才执行。 */
@Composable
internal fun MailboxComposeScreen(
    model: MailboxScreenModel,
    onSent: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by model.state.collectAsState()
    val scope = rememberCoroutineScope()
    val ready = state as? MailboxUiState.Ready
    val compose = ready?.compose
    var validationError by remember { mutableStateOf<String?>(null) }
    var showSendConfirmation by remember { mutableStateOf(false) }

    if (compose == null || compose.isLoading || compose.draft == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (compose?.failure != null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp),
                ) {
                    Text(
                        if (compose.failure == MailboxFailure.SESSION_EXPIRED) {
                            "邮箱登录会话已失效，请点击右上角刷新重试登录。"
                        } else {
                            "写信页面暂时无法打开，请稍后重试。"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                CircularProgressIndicator()
            }
        }
        return
    }

    val draft = compose.draft
    val composeScrollState = rememberScrollState()
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(composeScrollState)
            .desktopTouchScroll(composeScrollState)
            .padding(horizontal = 22.dp, vertical = 16.dp)
            .padding(bottom = LocalBottomBarClearance.current),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            if (draft.isReply) "回复邮件" else "写信",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        OutlinedTextField(
            value = draft.to,
            onValueChange = { model.updateCompose(draft.copy(to = it)) },
            label = { Text("收件人") },
            placeholder = { Text("多个地址用逗号分隔") },
            singleLine = false,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = draft.cc,
            onValueChange = { model.updateCompose(draft.copy(cc = it)) },
            label = { Text("抄送") },
            singleLine = false,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = draft.subject,
            onValueChange = { model.updateCompose(draft.copy(subject = it)) },
            label = { Text("主题") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = draft.bodyText,
            onValueChange = { model.updateCompose(draft.copy(bodyText = it)) },
            label = { Text("正文") },
            minLines = 12,
            modifier = Modifier.fillMaxWidth(),
        )

        if (validationError != null) {
            Text(
                validationError.orEmpty(),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        compose.failure?.let { failure ->
            Text(
                if (failure == MailboxFailure.SESSION_EXPIRED) {
                    "邮箱登录会话已失效，请点击右上角刷新重试登录。"
                } else {
                    "邮件暂时无法发送，请检查网络后重试。"
                },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = {
                    val error = when {
                        composeRecipients(draft.to).isEmpty() -> "请至少填写一个收件人。"
                        draft.subject.isBlank() && draft.bodyText.isBlank() -> "请填写主题或正文。"
                        else -> null
                    }
                    validationError = error
                    if (error == null) showSendConfirmation = true
                },
                enabled = !compose.isSending,
            ) {
                if (compose.isSending) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 1.8.dp)
                    Text("发送中", modifier = Modifier.padding(start = 7.dp))
                } else {
                    Text("发送")
                }
            }
            Text(
                if (draft.isReply) "回复内容会保留在当前会话中。" else "邮件会先在服务器创建草稿。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showSendConfirmation) {
        AppleAlert(
            title = "确认发送",
            message = "将发送给 ${composeRecipients(draft.to).joinToString(", ")}\n主题：${draft.subject.ifBlank { "无主题" }}",
            actions = listOf(
                AppleAlertAction("取消", AppleAlertRole.Cancel) { showSendConfirmation = false },
                AppleAlertAction("发送") {
                    showSendConfirmation = false
                    scope.launch {
                        if (model.sendCompose()) onSent()
                    }
                },
            ),
            onDismissRequest = { showSendConfirmation = false },
        )
    }
}

private fun composeRecipients(value: String): List<String> = value
    .split(Regex("[,;，；\\n]"))
    .map(String::trim)
    .filter(String::isNotBlank)

@Composable
private fun MailboxLoadingState(modifier: Modifier) {
    Box(modifier.fillMaxSize().padding(top = LocalTopBarClearance.current), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun MailboxSessionUnavailable(
    onRetry: () -> Unit,
    isRetrying: Boolean,
    canReauthenticate: Boolean,
    modifier: Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(top = LocalTopBarClearance.current).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MailboxEnvelopeMark(
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(46.dp),
        )
        Text(
            "当前登录会话无法交给邮箱页面",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 18.dp),
        )
        Text(
            if (canReauthenticate) "邮箱会话已失效，请重试登录后再拉取邮件。"
            else "请稍后点击右上角刷新重试登录，再尝试打开邮箱。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        OutlinedButton(
            onClick = onRetry,
            enabled = !isRetrying,
            modifier = Modifier.padding(top = 18.dp),
        ) {
            Text(
                when {
                    isRetrying -> "正在重新登录…"
                    canReauthenticate -> "重试登录"
                    else -> "重试"
                },
            )
        }
    }
}

@Composable
private fun MailboxReadyWorkspace(
    model: MailboxScreenModel,
    state: MailboxUiState.Ready,
    expanded: Boolean,
    nativeDetail: Boolean,
    onOpenNativeDetail: (() -> Unit)?,
    onStartReply: (MailMessage) -> Unit,
    onRefresh: () -> Unit,
    onRetrySession: (() -> Unit)?,
    isSessionRetrying: Boolean,
    onLoadMore: () -> Unit,
    onSelectFolder: (Int) -> Unit,
    onOpenMessage: (MailSummary) -> Unit,
    onOpenWeb: () -> Unit,
    modifier: Modifier,
) {
    val composeActive = state.compose.isLoading ||
        state.compose.draft != null ||
        state.compose.failure != null
    LaunchedEffect(
        nativeDetail,
        state.pendingMessageId,
        state.selectedMessage?.id,
        state.isMessageLoading,
    ) {
        if (!nativeDetail) return@LaunchedEffect
        val pendingId = state.pendingMessageId ?: return@LaunchedEffect
        if (state.selectedMessage?.id == pendingId || state.isMessageLoading || state.failure != null) {
            return@LaunchedEffect
        }
        val summary = state.messages.firstOrNull { it.id == pendingId } ?: return@LaunchedEffect
        model.openMessage(summary)
    }
    // expanded 是导航层给出的布局意图，宽度检查是第二道保险，避免窄窗口硬塞三栏。
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.pageCanvas),
    ) {
        // 1080.dp 是外层桌面窗口的默认宽度，扣除应用侧栏后邮箱内容区只有约 800.dp；
        // 这里按三栏自身的最小可读宽度判断，避免把外层窗口宽度误当成邮箱内容宽度。
        val split = expanded && maxWidth >= mailboxSplitMinWidth
        if (!nativeDetail && composeActive) {
            MailboxComposeScreen(
                model = model,
                modifier = Modifier.fillMaxSize().padding(top = LocalTopBarClearance.current),
            )
        } else if (nativeDetail) {
                MailboxDetailPane(
                    state = state,
                    compact = true,
                    fullScreen = true,
                    onRetry = onRefresh,
                    onRetrySession = onRetrySession,
                    isRetrying = isSessionRetrying,
                    onOpenWeb = onOpenWeb,
                    onReply = onStartReply,
                    modifier = Modifier.fillMaxSize(),
                )
        } else if (split) {
            val sidebarWidth = (maxWidth * 0.22f).coerceIn(210.dp, 264.dp)
            val density = LocalDensity.current
            var listWidth by remember(maxWidth) {
                mutableStateOf((maxWidth * 0.31f).coerceIn(330.dp, 460.dp))
            }
            val minListWidth = 300.dp
            val maxListWidth = (maxWidth - sidebarWidth - 390.dp).coerceAtLeast(minListWidth)
            Row(
                modifier = Modifier.fillMaxSize()
                    .padding(top = LocalTopBarClearance.current)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MailboxFolderPane(
                    folders = state.folders,
                    selectedFolderId = state.selectedFolderId,
                    onSelectFolder = onSelectFolder,
                    modifier = Modifier.width(sidebarWidth).fillMaxHeight(),
                )
                MailboxColumnDivider(
                    onDrag = { deltaPx ->
                        with(density) {
                            listWidth = (listWidth + deltaPx.toDp())
                                .coerceIn(minListWidth, maxListWidth)
                        }
                    },
                )
                MailboxListPane(
                    state = state,
                    onRefresh = onRefresh,
                    onRetrySession = onRetrySession,
                    isSessionRetrying = isSessionRetrying,
                    onLoadMore = onLoadMore,
                    onSelectFolder = onSelectFolder,
                    onOpenMessage = onOpenMessage,
                    selectedMessageId = state.selectedMessage?.id,
                    onOpenNativeDetail = onOpenNativeDetail,
                    showFolderPicker = false,
                    modifier = Modifier.width(listWidth).fillMaxHeight(),
                )
                MailboxColumnDivider()
                MailboxDetailPane(
                    state = state,
                    compact = false,
                    fullScreen = false,
                    onRetry = onRefresh,
                    onRetrySession = onRetrySession,
                    isRetrying = isSessionRetrying,
                    onOpenWeb = onOpenWeb,
                    onReply = onStartReply,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        } else if (onOpenNativeDetail == null &&
            (state.selectedMessage != null || state.isMessageLoading)
        ) {
            // 原生详情页启动时，根 Activity 仍应保持列表画面；否则同一次点击会先把
            // 根页切成内嵌详情，再启动 NativeDetailActivity，产生一次可见的多余跳转。
            MailboxDetailPane(
                state = state,
                compact = true,
                fullScreen = true,
                onRetry = onRefresh,
                onRetrySession = onRetrySession,
                isRetrying = isSessionRetrying,
                onOpenWeb = onOpenWeb,
                onReply = onStartReply,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            MailboxListPane(
                state = state,
                onRefresh = onRefresh,
                onRetrySession = onRetrySession,
                isSessionRetrying = isSessionRetrying,
                onLoadMore = onLoadMore,
                onSelectFolder = onSelectFolder,
                onOpenMessage = onOpenMessage,
                selectedMessageId = null,
                onOpenNativeDetail = onOpenNativeDetail,
                showFolderPicker = true,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun MailboxColumnDivider(onDrag: ((Float) -> Unit)? = null) {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(if (onDrag == null) 1.dp else 10.dp)
            .padding(vertical = 8.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (onDrag == null) 0.45f else 0.18f))
            .then(
                if (onDrag == null) {
                    Modifier
                } else {
                    Modifier.draggable(
                        orientation = Orientation.Horizontal,
                        state = rememberDraggableState { delta -> onDrag.invoke(delta) },
                    )
                },
            ),
    )
}

@Composable
private fun MailboxFolderPane(
    folders: List<MailboxFolderUi>,
    selectedFolderId: Int,
    onSelectFolder: (Int) -> Unit,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.nestedSurface,
        shape = RoundedCornerShape(ExpressiveCorners.group),
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        MailboxEnvelopeMark(modifier = Modifier.size(19.dp))
                    }
                }
                Text(
                    "邮箱",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
            Text(
                "主要文件夹",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, top = 22.dp, bottom = 7.dp),
            )
            val primaryFolders = folders.filter { it.section == MailboxFolderSection.PRIMARY }
            val otherFolders = folders.filter { it.section == MailboxFolderSection.OTHER }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .desktopTouchScroll(listState),
                contentPadding = PaddingValues(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                items(primaryFolders, key = { it.id }) { folder ->
                    MailboxFolderRow(
                        folder = folder,
                        selected = folder.id == selectedFolderId,
                        onClick = { onSelectFolder(folder.id) },
                    )
                }
                if (otherFolders.isNotEmpty()) {
                    item(key = "other-folder-heading") {
                        Text(
                            "其他文件夹",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp, top = 18.dp, bottom = 4.dp),
                        )
                    }
                    items(otherFolders, key = { it.id }) { folder ->
                        MailboxFolderRow(
                            folder = folder,
                            selected = folder.id == selectedFolderId,
                            onClick = { onSelectFolder(folder.id) },
                        )
                    }
                }
            }
            Text(
                "只读查看",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, top = 14.dp),
            )
        }
    }
}

@Composable
private fun MailboxFolderRow(
    folder: MailboxFolderUi,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            Color.Transparent
        },
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        shape = RoundedCornerShape(11.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MailboxFolderGlyph(
                kind = folder.kind,
                tint = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(18.dp),
            )
            Text(
                folder.name,
                modifier = Modifier.weight(1f).padding(start = 10.dp),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            folder.unreadCount?.takeIf { it > 0 }?.let { unread ->
                Surface(
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = CircleShape,
                ) {
                    Text(
                        unread.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MailboxListPane(
    state: MailboxUiState.Ready,
    onRefresh: () -> Unit,
    onRetrySession: (() -> Unit)?,
    isSessionRetrying: Boolean,
    onLoadMore: () -> Unit,
    onSelectFolder: (Int) -> Unit,
    onOpenMessage: (MailSummary) -> Unit,
    selectedMessageId: String?,
    onOpenNativeDetail: (() -> Unit)?,
    showFolderPicker: Boolean,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    val selectedFolder = state.folders.firstOrNull { it.id == state.selectedFolderId }
    val content: LazyListScope.() -> Unit = {
        if (showFolderPicker) {
            item(key = "folder-picker") {
                AppleMenuPickerCard(
                    label = "文件夹 · 共 ${state.folders.size} 个",
                    value = selectedFolder?.name ?: "收件箱",
                    options = state.folders.map { folder ->
                        AppleMenuOption(
                            key = folder.id.toString(),
                            title = folder.name,
                            subtitle = folder.unreadCount?.takeIf { it > 0 }?.let { "$it 封未读" },
                        )
                    },
                    selectedKey = state.selectedFolderId.toString(),
                    onSelect = { key ->
                        key.toIntOrNull()?.takeIf { it != state.selectedFolderId }?.let(onSelectFolder)
                    },
                    accessibilityName = "文件夹",
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
        }
        item(key = "list-header") {
            MailboxListHeader(
                title = selectedFolder?.name ?: "邮件",
                totalCount = state.totalCount,
                compact = showFolderPicker,
            )
        }
        state.failure?.let { failure ->
            item(key = "failure") {
                MailboxFailureBanner(
                    failure = failure,
                    onRetry = onRefresh,
                    onRetrySession = onRetrySession,
                    isRetrying = isSessionRetrying,
                )
            }
        }
        if (state.isListLoading && state.messages.isEmpty()) {
            item(key = "loading") {
                Box(
                    Modifier.fillMaxWidth().fillParentMaxHeight(0.5f),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
        } else if (state.messages.isEmpty()) {
            item(key = "empty") {
                MailboxEmptyState(Modifier.fillMaxWidth().fillParentMaxHeight(0.5f))
            }
        } else {
            // 连通分组卡：外角 24.dp、内角 4.dp，行间只留 2.dp 干净缝隙，
            // 不再是「每封邮件各一枚 28.dp 超大圆角胶囊 + 一条从圆角底部戳出去的旧分隔线」。
            itemsIndexed(state.messages, key = { _, message -> message.id }) { index, message ->
                MailboxMessageRow(
                    message = message,
                    folderKind = selectedFolder?.kind,
                    selected = message.id == selectedMessageId,
                    position = groupedCardPosition(index, state.messages.size),
                    onClick = {
                        onOpenMessage(message)
                        onOpenNativeDetail?.invoke()
                    },
                )
            }
            if (state.hasMoreMessages) {
                item(key = "load-more") {
                    MailboxLoadMoreRow(
                        isLoading = state.isLoadingMore,
                        onClick = onLoadMore,
                    )
                }
            }
        }
    }
    if (showFolderPicker) {
        // 紧凑端与课件下载同一层级：文件夹选单、数量、邮件都在同一个滚动列表里，内容穿到玻璃顶栏后。
        TopScrollLazyColumn(
            state = listState,
            modifier = modifier.desktopTouchScroll(listState),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = 16.dp + LocalTopBarClearance.current,
                bottom = 22.dp + LocalBottomBarClearance.current,
            ),
            // 邮件是连通分组卡：行间只留 2.dp 干净缝隙（与成绩、课表分组一致）。
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    } else {
        // 宽屏三栏的中栏：标题随列表滚动，不参与顶栏玻璃。
        LazyColumn(
            state = listState,
            modifier = modifier.desktopTouchScroll(listState),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 22.dp + LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}

@Composable
private fun MailboxLoadMoreRow(
    isLoading: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = !isLoading,
        color = MaterialTheme.colorScheme.contentCard,
        contentColor = MaterialTheme.colorScheme.primary,
        shape = RoundedCornerShape(11.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 1.8.dp)
                Text("正在加载", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 8.dp))
            } else {
                Text("加载更多邮件", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun MailboxListHeader(
    title: String,
    totalCount: Int,
    compact: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = if (compact) 4.dp else 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            val countText = if (totalCount > 0) "共 $totalCount 封" else "暂无邮件"
            if (compact) {
                // 文件夹名已在上方选单里，这里只留数量一行。
                Text(countText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            } else {
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    countText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun MailboxMessageRow(
    message: MailSummary,
    folderKind: MailboxFolderKind?,
    selected: Boolean,
    position: GroupedCardPosition,
    onClick: () -> Unit,
) {
    val party = if (folderKind == MailboxFolderKind.SENT && message.recipients.isNotEmpty()) {
        message.recipients.joinToString(", ")
    } else {
        message.sender
    }.ifBlank { "未知往来对象" }
    val date = formatMailboxDate(message.receivedAt.ifBlank { message.sentAt })
    GroupedCardRow(
        position = position,
        selected = selected,
        primarySelection = true,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 82.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            MailboxSenderAvatar(
                value = party,
                selected = selected,
                modifier = Modifier.padding(top = 1.dp),
            )
            Column(
                modifier = Modifier.weight(1f).padding(start = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!message.isRead) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape),
                        )
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        party,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (message.isRead) FontWeight.Normal else FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        date,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Text(
                    message.subject.ifBlank { "无主题" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (message.isRead) FontWeight.Medium else FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (message.preview.isNotBlank()) {
                        Text(
                            schoolRichTextToPlainMultiline(message.preview),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    if (message.hasAttachments) {
                        MailboxAttachmentMark(
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 8.dp).size(15.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MailboxSenderAvatar(
    value: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val tint = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.secondary
    }
    Surface(
        color = tint.copy(alpha = 0.18f),
        contentColor = tint,
        shape = CircleShape,
        modifier = modifier.size(34.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                mailboxAvatarLabel(value),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** Coremail 发件人可能是 `"Name" <address>`；头像不应把包裹显示名的引号当作首字母。 */
private fun mailboxAvatarLabel(value: String): String {
    val normalized = value.trim()
    val displayName = normalized
        .substringBefore('<')
        .trim()
        .trim('"', '\'')
        .trim()
    return displayName.firstOrNull()?.toString()
        ?: normalized.substringAfter('<').substringBefore('>').trim().firstOrNull()?.toString()
        ?: "?"
}

@Composable
private fun MailboxDetailPane(
    state: MailboxUiState.Ready,
    compact: Boolean,
    fullScreen: Boolean,
    onRetry: () -> Unit,
    onRetrySession: (() -> Unit)?,
    isRetrying: Boolean,
    onOpenWeb: () -> Unit,
    onReply: (MailMessage) -> Unit,
    modifier: Modifier,
) {
    val message = state.selectedMessage
    val scrollState = rememberScrollState()
    // 真实偏移上报给壳层算玻璃浓度；只在全屏路由页生效（侧栏/内嵌不受影响）。
    val waitingForMessage = state.isMessageLoading ||
        (fullScreen && message == null && state.pendingMessageId != null && state.failure == null)
    if (!fullScreen) {
        ExpressiveDetailPane(modifier) {
            when {
                waitingForMessage -> WorkspaceLoadingState("正在读取邮件…")
                message != null -> ExpressiveDetailScroll(Modifier.fillMaxSize()) {
                    MailboxMessageDetail(message = message, onOpenWeb = onOpenWeb, onReply = onReply)
                }
                state.failure != null -> ExpressiveDetailScroll(Modifier.fillMaxSize()) {
                    MailboxFailureBanner(state.failure, onRetry, onRetrySession, isRetrying)
                }
                else -> ExpressiveEmptyStateCard("选择一封邮件", "查看邮件正文和附件。", DetailPaneIcon.MAIL)
            }
        }
        return
    }
    TopScrollColumn(
        state = scrollState,
        enabled = fullScreen,
        modifier = modifier.desktopTouchScroll(scrollState),
        contentModifier = Modifier
            // 原生栏 underlap 时视口顶边贴屏幕顶，首项靠这份顶边距让开。
            // 只在全屏路由页生效：宽屏侧栏与内嵌详情不受影响（那些路径本来就没有 clearance）。
            .padding(
                horizontal = if (compact) 18.dp else 28.dp,
                vertical = 12.dp,
            )
            .padding(top = if (fullScreen) LocalTopBarClearance.current else 0.dp)
            .padding(bottom = LocalBottomBarClearance.current),
    ) {
        if (waitingForMessage) {
            Box(
                Modifier.fillMaxWidth().padding(top = 150.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        } else if (message == null) {
            if (state.failure != null) {
                MailboxFailureBanner(
                    failure = state.failure,
                    onRetry = onRetry,
                    onRetrySession = onRetrySession,
                    isRetrying = isRetrying,
                )
            }
        } else {
            MailboxMessageDetail(message = message, onOpenWeb = onOpenWeb, onReply = onReply)
        }
    }
}

@Composable
private fun MailboxMessageDetail(
    message: MailMessage,
    onOpenWeb: () -> Unit,
    onReply: (MailMessage) -> Unit,
) {
    val subject = message.subject.ifBlank { "无主题" }
    val sender = message.from.firstOrNull().orEmpty().ifBlank { "未知发件人" }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 820.dp)
            .padding(top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            subject,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            MailboxSenderAvatar(value = sender, selected = true)
            Column(modifier = Modifier.padding(start = 11.dp)) {
                Text(
                    sender,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    formatMailboxDate(message.sentAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.nestedSurface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                MailboxMetaRow("发件人", message.from.joinToString().ifBlank { "未知" })
                MailboxMetaRow("收件人", message.to.joinToString().ifBlank { "未知" })
                if (message.cc.isNotEmpty()) MailboxMetaRow("抄送", message.cc.joinToString())
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Surface(
                onClick = { onReply(message) },
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(11.dp),
                modifier = Modifier.semantics { contentDescription = "回复邮件" },
            ) {
                Text(
                    "回复",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.62f))
        Text(
            "正文",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        MailboxMessageBody(message.bodyHtml)

        if (message.attachments.isNotEmpty()) {
            Text(
                "附件",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            MailboxAttachmentSection(messageId = message.id, attachments = message.attachments)
        }

        Surface(
            onClick = onOpenWeb,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .align(Alignment.Start)
                .semantics { contentDescription = "在网页中打开" },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MailboxExternalMark(modifier = Modifier.size(17.dp))
                Text(
                    "在网页中打开",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun MailboxMessageBody(bodyHtml: String) {
    val blocks = remember(bodyHtml) { schoolRichTextToBlocks(bodyHtml) }
    if (blocks.isEmpty()) {
        Text(
            "这封邮件没有可显示的正文。",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            blocks.forEach { block ->
                when (block) {
                    is SchoolRichTextBlock.Paragraph -> Text(
                        block.text,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    is SchoolRichTextBlock.Table -> MailboxMessageTable(block.rows)
                }
            }
        }
    }
}

@Composable
private fun MailboxMessageTable(rows: List<List<String>>) {
    val normalizedRows = remember(rows) {
        rows.map { row -> row.map { cell -> cell.trim() } }
            .filter { row -> row.any(String::isNotBlank) }
    }
    if (normalizedRows.isEmpty()) return

    val columnCount = normalizedRows.maxOf { it.size }
    val columnWidths = remember(normalizedRows) {
        List(columnCount) { column ->
            val maxCharacters = normalizedRows.maxOfOrNull { row ->
                row.getOrNull(column)?.length ?: 0
            } ?: 0
            ((maxCharacters * 12) + 24).coerceIn(64, 180).dp
        }
    }
    val tableWidth = columnWidths.fold(0.dp) { total, width -> total + width }
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.78f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
    ) {
        Column(modifier = Modifier.width(tableWidth)) {
            normalizedRows.forEachIndexed { rowIndex, row ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    repeat(columnCount) { column ->
                        Surface(
                            color = if (rowIndex == 0) {
                                MaterialTheme.colorScheme.controlSurface
                            } else {
                                MaterialTheme.colorScheme.contentCard
                            },
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(0.5.dp, borderColor),
                            shape = RoundedCornerShape(0.dp),
                            modifier = Modifier.width(columnWidths[column]),
                        ) {
                            Text(
                                row.getOrNull(column).orEmpty().ifBlank { " " },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (rowIndex == 0) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MailboxMetaRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            label,
            modifier = Modifier.widthIn(min = 52.dp, max = 60.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun MailboxFailureBanner(
    failure: MailboxFailure,
    onRetry: () -> Unit,
    onRetrySession: (() -> Unit)?,
    isRetrying: Boolean,
) {
    val shouldRetryLogin = failure == MailboxFailure.SESSION_EXPIRED && onRetrySession != null
    val action = if (shouldRetryLogin) requireNotNull(onRetrySession) else onRetry
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 9.dp, end = 5.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MailboxWarningMark(modifier = Modifier.size(17.dp))
            Text(
                mailboxFailureMessage(failure),
                modifier = Modifier.weight(1f).padding(start = 8.dp),
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(
                onClick = action,
                enabled = !isRetrying,
            ) {
                Text(
                    when {
                        isRetrying -> "登录中…"
                        shouldRetryLogin -> "重试登录"
                        else -> "重试"
                    },
                )
            }
        }
    }
}

@Composable
private fun MailboxEmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MailboxEnvelopeMark(
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier.size(42.dp),
        )
        Text(
            "这个文件夹里没有邮件",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

private fun mailboxFailureMessage(failure: MailboxFailure): String = when (failure) {
    MailboxFailure.NETWORK -> "邮箱暂时无法连接，请检查网络。"
    MailboxFailure.PARSE -> "邮箱返回的数据无法读取，请稍后重试。"
    MailboxFailure.SESSION_EXPIRED -> "邮箱登录会话已失效，请点击右上角刷新重试登录。"
}

private fun formatMailboxDate(value: String): String {
    val normalized = value.trim().replace('T', ' ')
    if (normalized.isBlank()) return "时间未知"
    val match = Regex("""(\d{4})[-/](\d{1,2})[-/](\d{1,2})\s+(\d{1,2}):(\d{2})""").find(normalized)
    return if (match != null) {
        val (year, month, day, hour, minute) = match.destructured
        "${year}年${month.padStart(2, '0')}月${day.padStart(2, '0')}日 $hour:$minute"
    } else {
        normalized.substringBefore('.').take(24)
    }
}

internal fun formatMailboxSize(bytes: Int): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "${bytes / (1024 * 1024)} MB"
}

@Composable
private fun MailboxFolderGlyph(
    kind: MailboxFolderKind,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val left = size.width * 0.12f
        val right = size.width * 0.88f
        val top = size.height * 0.25f
        val bottom = size.height * 0.78f
        when (kind) {
            MailboxFolderKind.TODO -> {
                drawLine(tint, Offset(left, top), Offset(right, top), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(left, top), Offset(left, bottom), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(right, top), Offset(right, bottom), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(left, bottom), Offset(right, bottom), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(size.width * 0.3f, size.height * 0.48f), Offset(size.width * 0.7f, size.height * 0.48f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(size.width * 0.3f, size.height * 0.63f), Offset(size.width * 0.6f, size.height * 0.63f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            MailboxFolderKind.DRAFTS -> {
                drawRoundRect(tint, topLeft = Offset(left, top), size = Size(right - left, bottom - top), cornerRadius = CornerRadius(2.dp.toPx()), style = stroke)
                drawLine(tint, Offset(size.width * 0.25f, size.height * 0.38f), Offset(size.width * 0.75f, size.height * 0.38f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(size.width * 0.25f, size.height * 0.55f), Offset(size.width * 0.68f, size.height * 0.55f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            MailboxFolderKind.SENT -> {
                drawLine(tint, Offset(left, size.height * 0.28f), Offset(right, size.height * 0.28f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(left, size.height * 0.72f), Offset(right, size.height * 0.72f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(left, size.height * 0.28f), Offset(size.width * 0.5f, size.height * 0.54f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(right, size.height * 0.28f), Offset(size.width * 0.5f, size.height * 0.54f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            else -> {
                drawRoundRect(tint, topLeft = Offset(left, top), size = Size(right - left, bottom - top), cornerRadius = CornerRadius(3.dp.toPx()), style = stroke)
                drawLine(tint, Offset(left, top), Offset(size.width * 0.5f, size.height * 0.58f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(tint, Offset(right, top), Offset(size.width * 0.5f, size.height * 0.58f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun MailboxEnvelopeMark(
    tint: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    val resolvedTint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onPrimaryContainer else tint
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val left = size.width * 0.12f
        val right = size.width * 0.88f
        val top = size.height * 0.24f
        val bottom = size.height * 0.76f
        drawRoundRect(
            resolvedTint,
            topLeft = Offset(left, top),
            size = Size(right - left, bottom - top),
            cornerRadius = CornerRadius(3.dp.toPx()),
            style = stroke,
        )
        drawLine(resolvedTint, Offset(left, top), Offset(size.width / 2f, size.height * 0.55f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(resolvedTint, Offset(right, top), Offset(size.width / 2f, size.height * 0.55f), strokeWidth = stroke.width, cap = StrokeCap.Round)
    }
}

@Composable
internal fun MailboxAttachmentMark(
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(size.width * 0.66f, size.height * 0.24f)
            lineTo(size.width * 0.34f, size.height * 0.56f)
            cubicTo(
                size.width * 0.15f, size.height * 0.75f,
                size.width * 0.42f, size.height * 0.95f,
                size.width * 0.62f, size.height * 0.76f,
            )
            lineTo(size.width * 0.78f, size.height * 0.60f)
        }
        drawPath(path, tint, style = stroke)
        drawLine(tint, Offset(size.width * 0.52f, size.height * 0.43f), Offset(size.width * 0.36f, size.height * 0.59f), strokeWidth = stroke.width, cap = StrokeCap.Round)
    }
}

@Composable
private fun MailboxExternalMark(modifier: Modifier = Modifier) {
    val tint = MaterialTheme.colorScheme.onPrimaryContainer
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            tint,
            topLeft = Offset(size.width * 0.14f, size.height * 0.28f),
            size = Size(size.width * 0.54f, size.height * 0.56f),
            cornerRadius = CornerRadius(2.dp.toPx()),
            style = stroke,
        )
        drawLine(tint, Offset(size.width * 0.48f, size.height * 0.18f), Offset(size.width * 0.84f, size.height * 0.18f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.84f, size.height * 0.18f), Offset(size.width * 0.84f, size.height * 0.54f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.84f, size.height * 0.18f), Offset(size.width * 0.43f, size.height * 0.59f), strokeWidth = stroke.width, cap = StrokeCap.Round)
    }
}

@Composable
private fun MailboxWarningMark(modifier: Modifier = Modifier) {
    val tint = MaterialTheme.colorScheme.onErrorContainer
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(size.width / 2f, size.height * 0.12f)
            lineTo(size.width * 0.9f, size.height * 0.84f)
            lineTo(size.width * 0.1f, size.height * 0.84f)
            close()
        }
        drawPath(path, tint, style = stroke)
        drawLine(tint, Offset(size.width / 2f, size.height * 0.36f), Offset(size.width / 2f, size.height * 0.62f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawCircle(tint, radius = 1.dp.toPx(), center = Offset(size.width / 2f, size.height * 0.73f))
    }
}
