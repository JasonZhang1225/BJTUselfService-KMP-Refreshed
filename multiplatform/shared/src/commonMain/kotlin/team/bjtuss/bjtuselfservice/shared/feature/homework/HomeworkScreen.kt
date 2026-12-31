package team.bjtuss.bjtuselfservice.shared.feature.homework

import team.bjtuss.bjtuselfservice.shared.feature.common.expressiveToggle
import team.bjtuss.bjtuselfservice.shared.feature.common.expressiveClick
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveDetailPane
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveEmptyStateCard
import team.bjtuss.bjtuselfservice.shared.feature.common.DetailPaneIcon
import team.bjtuss.bjtuselfservice.shared.feature.theme.SemanticRole
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentDetailSectionCard
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentDetailPrimaryButton
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentDetailHeroCard
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentDetailActionBar
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.domain.assignment.assignmentGradeText
import team.bjtuss.bjtuselfservice.shared.domain.homework.isHomeworkSubmitted
import team.bjtuss.bjtuselfservice.shared.domain.time.assignmentDeadlineText
import team.bjtuss.bjtuselfservice.shared.domain.time.assignmentStartText
import team.bjtuss.bjtuselfservice.shared.domain.time.formatSchoolDeadline
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance

import team.bjtuss.bjtuselfservice.shared.feature.common.WorkspaceEmptyState
import team.bjtuss.bjtuselfservice.shared.domain.time.formatSchoolDateTime
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentDeadlineFilter
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentSubmissionFilter
import team.bjtuss.bjtuselfservice.shared.feature.assignment.ignoredAssignmentCount
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentUploadAction
import team.bjtuss.bjtuselfservice.shared.feature.assignment.UPLOAD_TOO_LARGE_FEEDBACK
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentUploadFiles
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentUploadMessage
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentUploadNote
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentUploadSheet
import team.bjtuss.bjtuselfservice.shared.feature.assignment.mergePickedFiles
import team.bjtuss.bjtuselfservice.shared.feature.assignment.pickFeedback
import team.bjtuss.bjtuselfservice.shared.feature.assignment.dropFeedback
import team.bjtuss.bjtuselfservice.shared.feature.assignment.assignmentCompletionState
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentListWithScrollToTop
import team.bjtuss.bjtuselfservice.shared.feature.assignment.ResetAssignmentScrollOnFilterChange
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCompletionFeedback
import androidx.compose.runtime.CompositionLocalProvider
import team.bjtuss.bjtuselfservice.shared.feature.assignment.LocalAssignmentSwipeToIgnore
import team.bjtuss.bjtuselfservice.shared.feature.assignment.assignmentEmptyTitle
import team.bjtuss.bjtuselfservice.shared.feature.assignment.ignoredAssignmentsSection
import team.bjtuss.bjtuselfservice.shared.feature.assignment.partitionIgnoredAssignments
import team.bjtuss.bjtuselfservice.shared.feature.assignment.rememberIgnoredSectionExpanded
import team.bjtuss.bjtuselfservice.shared.feature.assignment.completionKey
import team.bjtuss.bjtuselfservice.shared.feature.assignment.matchesAssignmentSearch
import team.bjtuss.bjtuselfservice.shared.feature.assignment.ManualAssignmentCard
import team.bjtuss.bjtuselfservice.shared.feature.assignment.ManualAssignmentLoadError
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.feature.common.WorkspaceLoadingState

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import team.bjtuss.bjtuselfservice.shared.accessibleAlpha
import team.bjtuss.bjtuselfservice.shared.util.schoolRichTextToPlainMultiline
import team.bjtuss.bjtuselfservice.shared.data.homework.HomeworkSyncFailure
import team.bjtuss.bjtuselfservice.shared.data.homework.HomeworkOperationResult
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework
import team.bjtuss.bjtuselfservice.shared.domain.homework.HomeworkAttachment
import team.bjtuss.bjtuselfservice.shared.domain.homework.HomeworkDetail
import team.bjtuss.bjtuselfservice.shared.files.FileContent
import team.bjtuss.bjtuselfservice.shared.domain.homework.HomeworkSortOrder
import team.bjtuss.bjtuselfservice.shared.domain.homework.SubmittedHomeworkAttachment
import team.bjtuss.bjtuselfservice.shared.domain.homework.searchHomework
import team.bjtuss.bjtuselfservice.shared.domain.homework.stableKey
import team.bjtuss.bjtuselfservice.shared.domain.homework.typeLabel
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.files.FileGateway
import team.bjtuss.bjtuselfservice.shared.files.FilePickResult
import team.bjtuss.bjtuselfservice.shared.files.FileSaveResult
import team.bjtuss.bjtuselfservice.shared.files.safeExportFileName
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetScrollContentPadding
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppErrorBanner
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollLazyColumn
import team.bjtuss.bjtuselfservice.shared.feature.shell.PageSearchEmptyState
import team.bjtuss.bjtuselfservice.shared.feature.shell.PageSearchState
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollColumn
import team.bjtuss.bjtuselfservice.shared.feature.shell.SessionRefreshCoordinator

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun HomeworkWorkspace(
    state: HomeworkUiState,
    expanded: Boolean,
    model: HomeworkScreenModel,
    fileGateway: FileGateway,
    onReauthenticate: (suspend () -> Boolean)? = null,
    onRefresh: () -> Unit,
    onOpenDetail: () -> Unit,
    modifier: Modifier,
    search: PageSearchState? = null,
    /** 未开启聚合时，本机手动作业直接列在课程作业之后。 */
    manualAssignments: List<ManualAssignment> = emptyList(),
    onOpenManualDetail: (ManualAssignment) -> Unit = {},
    manualDetail: @Composable (ManualAssignment?, Modifier) -> Unit = { _, _ -> },
    manualLoadFailed: Boolean = false,
    onRetryManual: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    // 附件下载/上传状态与详情二级页共用同一套实现，见 HomeworkTransferState。
    val transfer = rememberHomeworkTransferState(model, fileGateway, onReauthenticate)
    var showFilterSheet by remember { mutableStateOf(false) }
    // 搜索是独立的一层：结果来自全部作业，不经过课程/过期/已提交筛选，筛选 banner 与提示让位。
    val searchActive = search?.active == true
    val query = search?.query.orEmpty()
    val completion = assignmentCompletionState()
    val (pendingHomework, ignoredHomework) = partitionIgnoredAssignments(state.visibleHomework, completion.completedKeys,
        ::isHomeworkSubmitted) { it.completionKey() }
    val displayedHomework = if (searchActive) {
        searchHomework(state.homework, query, state.sortOrder)
    } else {
        pendingHomework
    }

    val filteredManual = if (state.hideSubmitted) manualAssignments.filterNot { it.completed } else manualAssignments
    val (visibleManual, ignoredManual) = partitionIgnoredAssignments(
        filteredManual, completion.completedKeys, { false }, ManualAssignment::completionKey,
    )
    val displayedManual = if (searchActive) {
        val keyword = query.trim()
        manualAssignments.filter { keyword.isNotEmpty() && it.matchesAssignmentSearch(keyword) }
    } else visibleManual
    var selectedManualId by remember { mutableStateOf<String?>(null) }

    // 只灌缓存；网络自动同步由 shell 在登录成功后触发。
    LaunchedEffect(model) { model.initialize(refreshFromNetwork = false) }

    // 原生栏 underlap 时外层不再做布局占位：视口顶边贴屏幕顶，首项靠列表内部顶边距让开；
    // 否则内容止于栏底、栏后只剩纯色（之前无模糊的根因）。非 underlap 路径保持 8.dp 不变。
    val topClearance = LocalTopBarClearance.current
    val compactTopPad = if (topClearance > 0.dp) 0.dp else 8.dp
    Column(
        modifier = if (expanded) {
            modifier.padding(top = topClearance).padding(horizontal = 8.dp, vertical = 4.dp)
        } else {
            modifier.padding(horizontal = 16.dp).padding(top = compactTopPad)
        },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AssignmentCompletionFeedback()
        if ((expanded || LocalTopBarClearance.current <= 0.dp) && manualLoadFailed) {
            ManualAssignmentLoadError(onRetry = onRetryManual)
        }

        // 同步进度条由 DestinationPage 钉在顶栏下，此处不再重复。
        // 失败横幅：宽屏仍钉在工作区顶部；紧凑端 underlap 时跟 legacy 提示一样收进列表第一项，
        // 否则它会以布局占位把列表视口顶下去、内容进不了栏后。
        if (expanded || LocalTopBarClearance.current <= 0.dp) {
            state.failure?.let { failure ->
                HomeworkFailureBanner(
                    failure = failure,
                    hasContent = state.homework.isNotEmpty(),
                    onRetry = onRefresh,
                    onDismiss = model::dismissFailure,
                )
            }
        }

        when {
            expanded && state.homework.isEmpty() && manualAssignments.isEmpty() -> Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(Modifier.weight(0.4f).fillMaxHeight()) {
                    if (state.isLoading) HomeworkLoadingState() else HomeworkEmptyState(onRefresh)
                }
                ExpressiveDetailPane(Modifier.weight(0.6f).fillMaxHeight()) {
                    ExpressiveEmptyStateCard("选择一项作业", "查看作业要求、截止时间和附件。", DetailPaneIcon.ASSIGNMENT)
                }
            }
            else -> {
                if (expanded) {
                    if (!searchActive) {
                        // 与移动端一致：同步态在顶栏；Banner 内筛选入口；课程/过期/排序进 sheet。
                        HomeworkSummary(
                            state = state,
                            visible = pendingHomework,
                            onOpenFilter = { showFilterSheet = true },
                        )
                    }
                    if (displayedHomework.isEmpty() && displayedManual.isEmpty() && (searchActive || (ignoredHomework.isEmpty() && ignoredManual.isEmpty()))) {
                        if (searchActive) {
                            PageSearchEmptyState(query, hint = "搜索课程名或作业标题")
                        } else {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text("当前筛选下没有作业", style = MaterialTheme.typography.titleMedium)
                                    TextButton(onClick = { showFilterSheet = true }) { Text("调整筛选") }
                                }
                            }
                        }
                    } else {
                        // 宽屏固定四六开：列表 40% / 详情 60%，不再提供拖拽调宽。
                        Row(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            HomeworkList(
                                homework = displayedHomework,
                                manualAssignments = displayedManual,
                                ignoredManual = if (searchActive) emptyList() else ignoredManual,
                                onOpenManual = { selectedManualId = it.id },
                                selectedManualId = selectedManualId,
                                ignored = if (searchActive) emptyList() else ignoredHomework,
                                selectedKey = state.selectedHomeworkKey.takeIf { selectedManualId == null },
                                sortOrder = state.sortOrder,
                                onOpen = { key ->
                                    selectedManualId = null
                                    transfer.fileFeedback = null
                                    scope.launch { loadHomeworkDetailsWithRecovery(model, key, onReauthenticate) }
                                },
                                modifier = Modifier.weight(0.4f).fillMaxHeight(),
                            )
                            val selectedManual = manualAssignments.firstOrNull { it.id == selectedManualId }
                            if (selectedManualId != null) {
                                ExpressiveDetailPane(Modifier.weight(0.6f).fillMaxHeight()) {
                                    manualDetail(selectedManual, Modifier.fillMaxSize())
                                }
                            } else HomeworkDetailPanel(
                                homework = state.selectedHomework,
                                detail = state.detail,
                                submittedAttachments = state.submittedAttachments,
                                isLoading = state.isDetailLoading,
                                isSubmittedLoading = state.isSubmittedAttachmentsLoading,
                                failure = state.detailFailure,
                                fileFailure = state.fileFailure,
                                isFileTransferInProgress = state.isFileTransferInProgress,
                                fileGatewayAvailable = fileGateway.isAvailable,
                                fileFeedback = transfer.fileFeedback,
                                onDownloadTeacher = transfer::saveTeacherAttachment,
                                onDownloadSubmitted = transfer::saveSubmittedAttachment,
                                onUpload = transfer::openUpload,
                                onCopyMarkdown = { markdown ->
                                    transfer.copyMarkdown(markdown)
                                },
                                onSaveMarkdown = { markdown, fileName ->
                                    transfer.saveMarkdown(markdown, fileName)
                                },
                                isSubmitting = state.isSubmitting,
                                modifier = Modifier.weight(0.6f).fillMaxHeight(),
                            )
                        }
                    }
                } else {
                    // 紧凑端：Banner（含筛选按钮）+ 列表；点卡片先选中再 push 详情二级页。
                    HomeworkScrollableContent(
                        state = state,
                        displayed = displayedHomework,
                        ignored = ignoredHomework,
                        searchActive = searchActive,
                        query = query,
                        onOpenFilter = { showFilterSheet = true },
                        onRetry = onRefresh,
                        onDismissFailure = model::dismissFailure,
                        onOpen = { key ->
                            transfer.fileFeedback = null
                            // 必须先同步写完选中再 push，否则详情页打开时 selectedHomework 仍为空；
                            // 详情的网络加载异步进行，不阻塞 push。
                            model.selectHomework(key)
                            scope.launch { loadHomeworkDetailsWithRecovery(model, key, onReauthenticate) }
                            onOpenDetail()
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        manualAssignments = displayedManual,
                        ignoredManual = ignoredManual,
                        onOpenManual = onOpenManualDetail,
                        manualLoadFailed = manualLoadFailed,
                        onRetryManual = onRetryManual,
                    )
                }
            }
        }
    }

    if (showFilterSheet) {
        AppleSheet(
            onDismissRequest = { showFilterSheet = false },
            title = "作业筛选",
            fitContentHeight = true,
        ) {
            HomeworkFilterSheet(
                state = state,
                model = model,
                ignoredCount = ignoredManual.size +
                    ignoredAssignmentCount(state.homework, completion.completedKeys, ::isHomeworkSubmitted) { it.completionKey() },
            )
        }
    }

    HomeworkUploadDialog(transfer = transfer, isSubmitting = state.isSubmitting)
}

/** 作业附件下载/上传的共享传输状态：宽屏列表侧栏与紧凑详情二级页各持一份，逻辑一致。 */
private class HomeworkTransferState(
    private val model: HomeworkScreenModel,
    private val fileGateway: FileGateway,
    private val reauthenticate: (suspend () -> Boolean)?,
    private val scope: CoroutineScope,
    private val copyText: (String) -> Unit,
) {
    var showUpload by mutableStateOf(false)
    var uploadFiles by mutableStateOf<List<FileContent>>(emptyList())
    var uploadContent by mutableStateOf("")
    var uploadFeedback by mutableStateOf<String?>(null)
    var fileFeedback by mutableStateOf<String?>(null)
    var isRecoveringSession by mutableStateOf(false)

    fun copyMarkdown(markdown: String) {
        copyText(markdown)
        fileFeedback = "已复制为 Markdown"
    }

    fun saveMarkdown(markdown: String, suggestedName: String) {
        if (!fileGateway.isAvailable) {
            fileFeedback = "当前平台的系统保存面板尚未接入。"
            return
        }
        scope.launch {
            fileFeedback = null
            val file = FileContent(
                fileName = safeExportFileName(suggestedName),
                contentType = "text/markdown",
                bytes = markdown.encodeToByteArray(),
            )
            fileFeedback = when (val result = fileGateway.saveFile(file)) {
                FileSaveResult.Saved -> "Markdown 已保存"
                FileSaveResult.Cancelled -> null
                is FileSaveResult.Failed -> result.saveFeedback()
            }
        }
    }

    fun saveTeacherAttachment(attachmentId: Int) {
        if (!fileGateway.isAvailable) {
            fileFeedback = "当前平台的系统保存面板尚未接入。"
            return
        }
        scope.launch {
            fileFeedback = null
            when (val downloaded = model.downloadTeacherAttachment(attachmentId)) {
                is HomeworkOperationResult.Failure -> Unit
                is HomeworkOperationResult.Success -> {
                    fileFeedback = fileGateway.saveFile(downloaded.value).saveFeedback()
                }
            }
        }
    }

    fun saveSubmittedAttachment(attachmentId: String) {
        if (!fileGateway.isAvailable) {
            fileFeedback = "当前平台的系统保存面板尚未接入。"
            return
        }
        scope.launch {
            fileFeedback = null
            when (val downloaded = model.downloadSubmittedAttachment(attachmentId)) {
                is HomeworkOperationResult.Failure -> Unit
                is HomeworkOperationResult.Success -> {
                    fileFeedback = fileGateway.saveFile(downloaded.value).saveFeedback()
                }
            }
        }
    }

    val pickAvailable: Boolean get() = fileGateway.isAvailable

    fun openUpload() {
        if (!fileGateway.isAvailable) {
            fileFeedback = "当前平台的系统文件选择器尚未接入。"
            return
        }
        uploadFiles = emptyList()
        uploadContent = ""
        uploadFeedback = null
        showUpload = true
    }

    fun closeUpload() {
        if (model.state.value.isSubmitting) return
        showUpload = false
        uploadFiles = emptyList()
        uploadContent = ""
        uploadFeedback = null
    }

    fun pickUploadFiles() {
        scope.launch {
            when (val result = fileGateway.pickFiles()) {
                FilePickResult.Cancelled -> Unit
                FilePickResult.TooLarge -> uploadFeedback = UPLOAD_TOO_LARGE_FEEDBACK
                is FilePickResult.Failed -> uploadFeedback = result.pickFeedback()
                is FilePickResult.Selected -> {
                    uploadFiles = mergePickedFiles(uploadFiles, result.files)
                    uploadFeedback = null
                }
            }
        }
    }

    fun dropUploadFiles(result: FilePickResult) {
        when (result) {
            FilePickResult.Cancelled -> Unit
            FilePickResult.TooLarge -> uploadFeedback = UPLOAD_TOO_LARGE_FEEDBACK
            is FilePickResult.Failed -> uploadFeedback = result.dropFeedback()
            is FilePickResult.Selected -> {
                uploadFiles = mergePickedFiles(uploadFiles, result.files)
                uploadFeedback = null
            }
        }
    }

    fun removeUploadFile(index: Int) {
        uploadFiles = uploadFiles.filterIndexed { itemIndex, _ -> itemIndex != index }
    }

    fun submitUpload() {
        if (uploadFiles.isEmpty()) {
            uploadFeedback = "请先选择至少一个文件。"
            return
        }
        scope.launch {
            uploadFeedback = null
            var result: HomeworkOperationResult<Unit>? = null
            var sessionExpired = false
            val recovery = SessionRefreshCoordinator(
                reauthenticate = reauthenticate,
                onRecoveryStateChanged = { isRecoveringSession = it },
            )
            recovery.run(
                operation = {
                    val attemptResult = model.submitHomework(uploadContent, uploadFiles)
                    result = attemptResult
                    sessionExpired = attemptResult is HomeworkOperationResult.Failure &&
                        attemptResult.reason == HomeworkSyncFailure.SESSION_EXPIRED
                },
                sessionExpired = { sessionExpired },
            )
            when (val finalResult = result ?: HomeworkOperationResult.Failure(HomeworkSyncFailure.NETWORK)) {
                is HomeworkOperationResult.Failure -> {
                    val reasonText = when (finalResult.reason) {
                        HomeworkSyncFailure.NETWORK -> "网络异常，提交结果未确认。请在网络恢复后先刷新作业列表，核对是否已提交。"
                        HomeworkSyncFailure.TIMEOUT -> "请求超时，提交结果未确认。请先刷新作业列表，核对是否已提交。"
                        HomeworkSyncFailure.RATE_LIMITED -> "课程平台当前繁忙或触发限流（429/503），请稍后重试。"
                        HomeworkSyncFailure.ACCESS_BLOCKED -> "请求被课程平台拦截（403），请稍后再试。"
                        HomeworkSyncFailure.SESSION_EXPIRED -> "课程平台登录已失效，请重新登录后再提交。"
                        // 服务端原文（如「上传文件类型不支持，请更换文件！」）比通用文案更有用；
                        // 回执没有可读原因时仍要给出可执行的下一步。
                        HomeworkSyncFailure.SUBMIT_REJECTED -> finalResult.serverMessage
                            ?: "学校平台没有接受这次提交，请更换文件或稍后重试。"
                        HomeworkSyncFailure.MALFORMED_RESPONSE -> "无法识别学校回执，提交结果未确认。请先刷新作业列表，核对是否已提交。"
                        HomeworkSyncFailure.SECURE_CHANNEL_UNAVAILABLE -> "无法安全连接到课程平台，已停止提交。请刷新作业列表后重试。"
                        HomeworkSyncFailure.CACHE -> "提交已停止，本地缓存不可用。"
                    }
                    uploadFeedback = finalResult.diagnostic
                        ?.let { diagnostic -> "$reasonText\n（原因：$diagnostic）" }
                        ?: reasonText
                }
                is HomeworkOperationResult.Success -> {
                    showUpload = false
                    uploadFiles = emptyList()
                    uploadContent = ""
                    fileFeedback = "作业已提交，列表和详情已刷新。"
                }
            }
        }
    }
}

@Composable
private fun rememberHomeworkTransferState(
    model: HomeworkScreenModel,
    fileGateway: FileGateway,
    reauthenticate: (suspend () -> Boolean)?,
): HomeworkTransferState {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    return remember(model, fileGateway, clipboard, reauthenticate) {
        HomeworkTransferState(
            model = model,
            fileGateway = fileGateway,
            reauthenticate = reauthenticate,
            scope = scope,
            copyText = { text -> clipboard.setText(AnnotatedString(text)) },
        )
    }
}

/** 上传作业：与物理在线、CITEL 共用同一套上传 sheet。 */
@Composable
private fun HomeworkUploadDialog(
    transfer: HomeworkTransferState,
    isSubmitting: Boolean,
) {
    if (!transfer.showUpload) return
    val busy = isSubmitting || transfer.isRecoveringSession
    AssignmentUploadSheet(title = "上传作业", busy = busy, onDismissRequest = transfer::closeUpload) {
        UploadHomeworkContent(
            files = transfer.uploadFiles,
            content = transfer.uploadContent,
            feedback = transfer.uploadFeedback,
            busy = busy,
            pickEnabled = transfer.pickAvailable,
            onContentChange = { transfer.uploadContent = it },
            onPickFiles = transfer::pickUploadFiles,
            onDropFiles = transfer::dropUploadFiles,
            onRemoveFile = transfer::removeUploadFile,
            onSubmit = transfer::submitUpload,
        )
    }
}

/**
 * 紧凑端作业详情二级页内容（仿教室详情）。
 * 返回依赖顶栏/系统边缘手势，页内不再放返回按钮；顶栏固定显示「作业详情」，正文不再重复该标题。
 * 上传与附件下载与列表页共用同一套传输逻辑。
 */
@Composable
fun HomeworkDetailWorkspace(
    model: HomeworkScreenModel,
    fileGateway: FileGateway,
    onReauthenticate: (suspend () -> Boolean)? = null,
    modifier: Modifier = Modifier,
    headerContent: (@Composable () -> Unit)? = null,
) {
    val state by model.state.collectAsState()
    val transfer = rememberHomeworkTransferState(model, fileGateway, onReauthenticate)
    val detailScrollState = rememberScrollState()
    // 真实偏移上报给壳层算玻璃浓度。
    TopScrollColumn(
        state = detailScrollState,
        modifier = modifier.desktopTouchScroll(detailScrollState),
        contentModifier = Modifier
            .padding(horizontal = 24.dp)
            // 原生栏 underlap 时视口顶边贴屏幕顶，首项靠这份顶边距让开（其余平台恒 0）。
            .padding(top = 12.dp + LocalTopBarClearance.current, bottom = 28.dp + LocalBottomBarClearance.current),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.selectedHomework?.let { selected ->
            headerContent?.invoke()
            HomeworkDetailSheetBody(
                homework = selected,
                detail = state.detail,
                submittedAttachments = state.submittedAttachments,
                isLoading = state.isDetailLoading,
                isSubmittedLoading = state.isSubmittedAttachmentsLoading,
                failure = state.detailFailure,
                fileFailure = state.fileFailure,
                isFileTransferInProgress = state.isFileTransferInProgress,
                fileGatewayAvailable = fileGateway.isAvailable,
                fileFeedback = transfer.fileFeedback,
                onDownloadTeacher = transfer::saveTeacherAttachment,
                onDownloadSubmitted = transfer::saveSubmittedAttachment,
                onUpload = transfer::openUpload,
                isSubmitting = state.isSubmitting,
                modifier = Modifier.fillMaxWidth(),
                showHeading = false,
            )
        }
    }
    HomeworkUploadDialog(transfer = transfer, isSubmitting = state.isSubmitting)
}

@Composable
private fun HomeworkSummary(
    state: HomeworkUiState,
    visible: List<Homework>,
    onOpenFilter: (() -> Unit)? = null,
) {
    // 已忽略的作业不进入数量和 48 小时提醒。
    val dueSoon = team.bjtuss.bjtuselfservice.shared.domain.homework.dueSoonHomeworkCount(visible, state.now, state.timeZone, state.nowInstant)
    // 仅课程/过期/已提交过滤算「筛选」；改排序不算。
    val filtered = state.selectedCourses.isNotEmpty() || state.hideExpired || state.hideSubmitted
    val subtitle = buildString {
        append(
            if (dueSoon > 0) {
                "未来 48 小时内有 $dueSoon 项未提交"
            } else {
                "未来 48 小时内暂无临近截止项"
            },
        )
        if (filtered) {
            append(" · 已筛选")
        }
    }
    HomeworkSummaryBanner(visible.size, subtitle, onOpenFilter)
}

internal fun subtitleWithBoldFilterMarker(text: String): AnnotatedString {
    val marker = "已筛选"
    val index = text.lastIndexOf(marker)
    if (index < 0) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text.substring(0, index))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(marker) }
        append(text.substring(index + marker.length))
    }
}

@Composable
internal fun HomeworkSummaryBanner(count: Int, subtitle: String, onOpenFilter: (() -> Unit)? = null) {
    // 与成绩/课表 Banner 对齐：摘要 + 右侧筛选 pill；同步态在顶栏右上。
    Surface(
        color = MaterialTheme.colorScheme.contentCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(ExpressiveCorners.group),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (onOpenFilter != null) {
                            Modifier
                                .expressiveClick(MaterialTheme.shapes.medium, onOpenFilter)
                                .padding(vertical = 2.dp, horizontal = 4.dp)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Text(
                    "${count} 项作业",
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitleWithBoldFilterMarker(subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (onOpenFilter != null) {
                Surface(
                    onClick = onOpenFilter,
                    color = MaterialTheme.colorScheme.controlSurface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.semantics { contentDescription = "筛选与排序" },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        HomeworkFilterFunnelIcon(modifier = Modifier.size(18.dp))
                        HomeworkSortBarsIcon(modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeworkFilterFunnelIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()
        val left = 2.5.dp.toPx()
        val right = size.width - left
        val top = 3.dp.toPx()
        val midY = size.height * 0.48f
        val neckLeft = size.width * 0.42f
        val neckRight = size.width * 0.58f
        val bottom = size.height - 2.5.dp.toPx()
        drawLine(tint, Offset(left, top), Offset(right, top), stroke, StrokeCap.Round)
        drawLine(tint, Offset(left, top), Offset(neckLeft, midY), stroke, StrokeCap.Round)
        drawLine(tint, Offset(right, top), Offset(neckRight, midY), stroke, StrokeCap.Round)
        drawLine(tint, Offset(neckLeft, midY), Offset(neckLeft, bottom), stroke, StrokeCap.Round)
        drawLine(tint, Offset(neckRight, midY), Offset(neckRight, bottom), stroke, StrokeCap.Round)
        drawLine(tint, Offset(neckLeft, bottom), Offset(neckRight, bottom), stroke, StrokeCap.Round)
    }
}

@Composable
private fun HomeworkSortBarsIcon(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()
        val left = 3.dp.toPx()
        val right = size.width - left
        val ys = listOf(size.height * 0.28f, size.height * 0.5f, size.height * 0.72f)
        val ends = listOf(right, right * 0.72f, right * 0.48f)
        ys.zip(ends).forEach { (y, endX) ->
            drawLine(tint, Offset(left, y), Offset(endX, y), stroke, StrokeCap.Round)
        }
    }
}

/** 截止日期与提交状态两个切换器，互相独立。 */
@Composable
private fun HomeworkDeadlineFilterChips(
    state: HomeworkUiState,
    model: HomeworkScreenModel,
    ignoredCount: Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        AssignmentDeadlineFilter(state.hideExpired, state.untilEpoch, model::setDeadlineScope)
        AssignmentSubmissionFilter(state.hideSubmitted, ignoredCount, model::setHideSubmitted)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeworkFilterSheet(
    state: HomeworkUiState,
    model: HomeworkScreenModel,
    ignoredCount: Int,
) {
    // 弹层按内容定高（fitContentHeight），滚动和底部安全区由弹层负责，这里不再套滚动。
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text("筛选与排序", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "课程",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (state.courseOptions.isEmpty()) {
                Text(
                    "暂无课程数据",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = state.selectedCourses.isEmpty(),
                        onClick = model::clearCourseFilter,
                        label = { Text("全部") },
                    )
                    state.courseOptions.forEach { course ->
                        FilterChip(
                            selected = course in state.selectedCourses,
                            onClick = { model.toggleCourse(course) },
                            label = {
                                Text(course, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                        )
                    }
                }
            }
        }

        HomeworkDeadlineFilterChips(state = state, model = model, ignoredCount = ignoredCount)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "排序",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.sortOrder == HomeworkSortOrder.ORIGINAL,
                    onClick = { model.setSortOrder(HomeworkSortOrder.ORIGINAL) },
                    shape = RoundedCornerShape(percent = 50),
                    label = { Text("原顺序") },
                )
                FilterChip(
                    selected = state.sortOrder == HomeworkSortOrder.ASCENDING,
                    onClick = { model.setSortOrder(HomeworkSortOrder.ASCENDING) },
                    shape = RoundedCornerShape(percent = 50),
                    label = { Text("由近到远") },
                )
                FilterChip(
                    selected = state.sortOrder == HomeworkSortOrder.DESCENDING,
                    onClick = { model.setSortOrder(HomeworkSortOrder.DESCENDING) },
                    shape = RoundedCornerShape(percent = 50),
                    label = { Text("由远到近") },
                )
            }
        }

    }
}

@Composable
private fun CourseFilterRow(title: String, selected: Boolean, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .expressiveToggle(
                    value = selected,
                    shape = RoundedCornerShape(14.dp),
                    role = Role.Checkbox,
                    onValueChange = { onClick() },
                )
                .semantics(mergeDescendants = true) {}
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = selected, onCheckedChange = null)
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** 紧凑作业页唯一纵向滚动体：Banner + 列表（筛选在 sheet）。 */
@Composable
private fun HomeworkScrollableContent(
    state: HomeworkUiState,
    displayed: List<Homework>,
    manualAssignments: List<ManualAssignment>,
    ignoredManual: List<ManualAssignment>,
    onOpenManual: (ManualAssignment) -> Unit,
    manualLoadFailed: Boolean,
    onRetryManual: () -> Unit,
    ignored: List<Homework>,
    searchActive: Boolean,
    query: String,
    onOpenFilter: () -> Unit,
    onOpen: (String) -> Unit,
    onRetry: () -> Unit = {},
    onDismissFailure: () -> Unit = {},
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    var ignoredExpanded by rememberIgnoredSectionExpanded()
    // CompositionLocal 不能在 LazyColumn 的 DSL 作用域里读，提到可组合上下文。
    val topClearance = LocalTopBarClearance.current
    // 真实偏移上报给壳层算玻璃浓度（手势累加会漂，读列表状态不会）。
    ResetAssignmentScrollOnFilterChange(
        listState, state.sortOrder, state.hideExpired, state.untilEpoch, state.hideSubmitted, state.selectedCourses, searchActive, query,
    )
    AssignmentListWithScrollToTop(listState, modifier) { scrollModifier, overlayClearance ->
        TopScrollLazyColumn(
            state = listState,
            modifier = scrollModifier.desktopTouchScroll(listState),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(
                // 首项靠内部顶边距让开原生栏（外层已不再占位，见 Workspace）：8.dp 还原原来的
                // 列表起笔位置，clearance 让内容从栏底开始、滚起来穿进栏后供原生 blur 采样。
                top = 8.dp + topClearance,
                bottom = 18.dp + overlayClearance + LocalBottomBarClearance.current,
            ),
        ) {
            if (!searchActive && state.homework.isEmpty() && manualAssignments.isEmpty() && ignoredManual.isEmpty()) {
                state.failure?.takeIf { topClearance > 0.dp }?.let { failure ->
                    item(key = "homework-failure") {
                        HomeworkFailureBanner(failure, false, onRetry, onDismissFailure)
                    }
                }
                if (manualLoadFailed && topClearance > 0.dp) {
                    item(key = "homework-manual-error") { ManualAssignmentLoadError(onRetryManual) }
                }
                item(key = "homework-initial-state") {
                    Box(Modifier.fillMaxWidth().fillParentMaxHeight(0.65f)) {
                        if (state.isLoading) HomeworkLoadingState() else HomeworkEmptyState(onRetry)
                    }
                }
                return@TopScrollLazyColumn
            }
            if (searchActive) {
                // 搜索层：只有结果，没有失败横幅、迁移提示和筛选 banner。
                if (displayed.isEmpty() && manualAssignments.isEmpty()) {
                    item(key = "homework-search-empty") {
                        PageSearchEmptyState(query, hint = "搜索课程名或作业标题", modifier = Modifier.animateItem())
                    }
                }
            } else {
                // underlap 时失败横幅也收进列表（外层已跳过），平时保持外层旧布局，见 Workspace。
                if (topClearance > 0.dp) {
                    state.failure?.let { failure ->
                        item(key = "homework-failure") {
                            Box(Modifier.animateItem()) {
                                HomeworkFailureBanner(
                                    failure = failure,
                                    hasContent = state.homework.isNotEmpty(),
                                    onRetry = onRetry,
                                    onDismiss = onDismissFailure,
                                )
                            }
                        }
                    }
                }
                if (manualLoadFailed && topClearance > 0.dp) {
                    item(key = "homework-manual-error") { Box(Modifier.animateItem()) { ManualAssignmentLoadError(onRetryManual) } }
                }
                item(key = "homework-summary") {
                    Box(Modifier.animateItem()) { HomeworkSummary(state = state, visible = displayed, onOpenFilter = onOpenFilter) }
                }
                if (displayed.isEmpty() && manualAssignments.isEmpty()) {
                    item(key = "homework-empty") {
                        Column(
                            modifier = Modifier
                                .animateItem()
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            val filtered = state.selectedCourses.isNotEmpty() || state.hideExpired || state.hideSubmitted
                            Text(assignmentEmptyTitle(true, ignored.isNotEmpty() || ignoredManual.isNotEmpty(), filtered), style = MaterialTheme.typography.titleMedium)
                            if (filtered) TextButton(onClick = onOpenFilter) { Text("调整筛选") }
                        }
                    }
                }
            }
            manualItems(manualAssignments, onOpenManual, swipeToIgnore = !searchActive)
            // 列表与搜索结果沿用同一 key：打开搜索、输入关键字时匹配的卡片留在原地，其余淡出。
            items(displayed, key = Homework::stableKey) { item ->
                Box(Modifier.animateItem()) {
                    CompositionLocalProvider(LocalAssignmentSwipeToIgnore provides !searchActive) {
                        HomeworkCard(
                            item = item,
                            // 紧凑端详情是独立二级页（原生 push），返回时没有可靠的 pop 回调可清选中；
                            // 选中高亮只在宽屏双栏有意义，这里一律不渲染，避免返回后旧选中颜色残留。
                            selected = false,
                            onOpen = onOpen,
                        )
                    }
                }
            }
            if (!searchActive) {
                homeworkIgnoredAssignments(ignored, ignoredManual, ignoredExpanded, { ignoredExpanded = !ignoredExpanded },
                    onOpen, onOpenManual)
            }
        }
    }
}

@Composable
internal fun HomeworkCard(
    item: Homework,
    selected: Boolean,
    onOpen: (String) -> Unit,
    source: team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentSource? = null,
) {
    val key = item.stableKey()
    val submitted = isHomeworkSubmitted(item)
    team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCard(
        completionKey = item.completionKey(),
        title = item.title,
        submitted = submitted,
        onOpen = { onOpen(key) },
        selected = selected,
    ) {
        team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentCardHeader(
            item.courseName, item.title, submitted, source, completionKey = item.completionKey())
        HomeworkCardLine("类型", item.typeLabel())
        HomeworkCardLine("开始", assignmentStartText(item.openDate))
        HomeworkCardLine("截止", assignmentDeadlineText(item.endTime))
        HomeworkCardLine("提交人数", "${item.submitCount} / ${item.allCount}")
        HomeworkCardLine("评分", assignmentGradeText(item.score, submitted, graded = item.scoreId != 0))
    }
}

@Composable
private fun HomeworkList(
    homework: List<Homework>,
    manualAssignments: List<ManualAssignment>,
    ignoredManual: List<ManualAssignment>,
    onOpenManual: (ManualAssignment) -> Unit,
    selectedManualId: String?,
    ignored: List<Homework>,
    selectedKey: String?,
    sortOrder: HomeworkSortOrder,
    onOpen: (String) -> Unit,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    var ignoredExpanded by rememberIgnoredSectionExpanded()
    LaunchedEffect(sortOrder) {
        listState.scrollToItem(0)
    }
    AssignmentListWithScrollToTop(listState, modifier) { scrollModifier, overlayClearance ->
        LazyColumn(
            state = listState,
            modifier = scrollModifier.desktopTouchScroll(listState),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 18.dp + overlayClearance + LocalBottomBarClearance.current),
        ) {
            items(homework, key = Homework::stableKey) { item ->
                Box(Modifier.animateItem()) {
                    HomeworkCard(
                        item = item,
                        selected = item.stableKey() == selectedKey,
                        onOpen = onOpen,
                    )
                }
            }
            manualItems(manualAssignments, onOpenManual, selectedManualId)
            homeworkIgnoredAssignments(ignored, ignoredManual, ignoredExpanded, { ignoredExpanded = !ignoredExpanded },
                onOpen, onOpenManual, selectedKey, selectedManualId)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.homeworkIgnoredAssignments(
    ignored: List<Homework>,
    ignoredManual: List<ManualAssignment>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpen: (String) -> Unit,
    onOpenManual: (ManualAssignment) -> Unit,
    selectedKey: String? = null,
    selectedManualId: String? = null,
) {
    ignoredAssignmentsSection(ignored.size + ignoredManual.size, expanded, onToggle) {
        items(ignored, key = { "ignored:${it.stableKey()}" }) { item ->
            Box(Modifier.animateItem()) { HomeworkCard(item, item.stableKey() == selectedKey, onOpen) }
        }
        manualItems(ignoredManual, onOpenManual, selectedManualId)
    }
}

/** 手动作业卡片；两处作业列表共用。 */
private fun androidx.compose.foundation.lazy.LazyListScope.manualItems(
    items: List<ManualAssignment>,
    onOpen: (ManualAssignment) -> Unit,
    selectedId: String? = null,
    swipeToIgnore: Boolean = true,
) {
    items(items, key = { "manual:" + it.id }) { item ->
        Box(Modifier.animateItem()) {
            CompositionLocalProvider(LocalAssignmentSwipeToIgnore provides swipeToIgnore) {
                ManualAssignmentCard(item, onOpen = { onOpen(item) }, selected = item.id == selectedId)
            }
        }
    }
}

@Composable
private fun HomeworkCardLine(label: String, value: String) {
    Text(
        "$label · $value",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun HomeworkDetailPanel(
    homework: Homework?,
    detail: HomeworkDetail?,
    submittedAttachments: List<SubmittedHomeworkAttachment>,
    isLoading: Boolean,
    isSubmittedLoading: Boolean,
    failure: HomeworkSyncFailure?,
    fileFailure: HomeworkSyncFailure?,
    isFileTransferInProgress: Boolean,
    fileGatewayAvailable: Boolean,
    fileFeedback: String?,
    onDownloadTeacher: (Int) -> Unit,
    onDownloadSubmitted: (String) -> Unit,
    onUpload: () -> Unit,
    onCopyMarkdown: (String) -> Unit,
    onSaveMarkdown: (String, String) -> Unit,
    isSubmitting: Boolean,
    modifier: Modifier,
) {
    ExpressiveDetailPane(modifier) {
        if (homework == null) {
            ExpressiveEmptyStateCard("选择一项作业", "查看作业要求、截止时间和附件。", DetailPaneIcon.ASSIGNMENT)
        } else {
            HomeworkDetailContent(
                homework = homework,
                detail = detail,
                submittedAttachments = submittedAttachments,
                isLoading = isLoading,
                isSubmittedLoading = isSubmittedLoading,
                failure = failure,
                fileFailure = fileFailure,
                isFileTransferInProgress = isFileTransferInProgress,
                fileGatewayAvailable = fileGatewayAvailable,
                fileFeedback = fileFeedback,
                onDownloadTeacher = onDownloadTeacher,
                onDownloadSubmitted = onDownloadSubmitted,
                onUpload = onUpload,
                onCopyMarkdown = onCopyMarkdown,
                onSaveMarkdown = onSaveMarkdown,
                isSubmitting = isSubmitting,
                contentPadding = PaddingValues(22.dp),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** 宽屏侧栏用的可滚动作业详情。 */
@Composable
private fun HomeworkDetailContent(
    homework: Homework,
    detail: HomeworkDetail?,
    submittedAttachments: List<SubmittedHomeworkAttachment>,
    isLoading: Boolean,
    isSubmittedLoading: Boolean,
    failure: HomeworkSyncFailure?,
    fileFailure: HomeworkSyncFailure?,
    isFileTransferInProgress: Boolean,
    fileGatewayAvailable: Boolean,
    fileFeedback: String?,
    onDownloadTeacher: (Int) -> Unit,
    onDownloadSubmitted: (String) -> Unit,
    onUpload: () -> Unit,
    onCopyMarkdown: (String) -> Unit,
    onSaveMarkdown: (String, String) -> Unit,
    isSubmitting: Boolean,
    modifier: Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val scrollState = rememberScrollState()
    val markdown = remember(homework, detail, submittedAttachments) {
        homeworkDetailToMarkdown(homework, detail, submittedAttachments)
    }
    val markdownFileName = remember(homework) {
        safeExportFileName("${homework.courseName}-${homework.title}.md")
    }
    Column(
        modifier = modifier
            .verticalScroll(scrollState)
            .desktopTouchScroll(scrollState)
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "作业详情",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = { onCopyMarkdown(markdown) }) {
                Text("复制为 Markdown")
            }
            OutlinedButton(
                onClick = { onSaveMarkdown(markdown, markdownFileName) },
                enabled = fileGatewayAvailable,
            ) {
                Text("保存为 Markdown")
            }
        }
        HomeworkDetailSheetBody(
            homework = homework,
            detail = detail,
            submittedAttachments = submittedAttachments,
            isLoading = isLoading,
            isSubmittedLoading = isSubmittedLoading,
            failure = failure,
            fileFailure = fileFailure,
            isFileTransferInProgress = isFileTransferInProgress,
            fileGatewayAvailable = fileGatewayAvailable,
            fileFeedback = fileFeedback,
            onDownloadTeacher = onDownloadTeacher,
            onDownloadSubmitted = onDownloadSubmitted,
            onUpload = onUpload,
            isSubmitting = isSubmitting,
            showHeading = false,
        )
    }
}

internal fun homeworkDetailToMarkdown(
    homework: Homework,
    detail: HomeworkDetail?,
    submittedAttachments: List<SubmittedHomeworkAttachment>,
): String {
    val content = schoolRichTextToPlainMultiline(detail?.content).ifBlank { "老师未填写文字要求。" }
    val teacherAttachments = detail?.attachments.orEmpty()
    return buildString {
        appendLine("# ${homework.title}")
        appendLine()
        appendLine("- 课程：${homework.courseName}")
        appendLine("- 类型：${homework.typeLabel()}")
        appendLine("- 开放时间：${homework.openDate.ifBlank { "未提供" }.let(::formatSchoolDateTime)}")
        appendLine("- 截止时间：${homework.endTime.ifBlank { "未提供" }.let(::formatSchoolDeadline)}")
        appendLine("- 提交状态：${homework.subStatus.ifBlank { "未标明" }}")
        if (homework.score.isNotBlank()) appendLine("- 评分：${homework.score}")
        appendLine()
        appendLine("## 作业要求")
        appendLine()
        appendLine(content)
        appendLine()
        appendLine("## 老师提供的附件")
        appendLine()
        if (teacherAttachments.isEmpty()) {
            appendLine("- 暂无附件")
        } else {
            teacherAttachments.forEach { attachment ->
                appendLine("- ${attachment.fileName.ifBlank { "附件 ${attachment.id}" }}")
            }
        }
        if (homework.idSnId != null || homework.subStatus == "已提交") {
            appendLine()
            appendLine("## 我已提交的附件")
            appendLine()
            if (submittedAttachments.isEmpty()) {
                appendLine("- 没有找到已提交附件")
            } else {
                submittedAttachments.forEach { attachment ->
                    appendLine("- ${attachment.fileName.ifBlank { "附件 ${attachment.id}" }}")
                }
            }
        }
        appendLine()
    }.trimEnd() + "\n"
}

/** 作业详情正文（详情页与宽屏侧栏共用）；滚动由调用方 Modifier 提供。宽屏侧栏保留「作业详情」小标题，详情页由顶栏显示标题、正文不重复。 */
@Composable
private fun HomeworkDetailSheetBody(
    homework: Homework,
    detail: HomeworkDetail?,
    submittedAttachments: List<SubmittedHomeworkAttachment>,
    isLoading: Boolean,
    isSubmittedLoading: Boolean,
    failure: HomeworkSyncFailure?,
    fileFailure: HomeworkSyncFailure?,
    isFileTransferInProgress: Boolean,
    fileGatewayAvailable: Boolean,
    fileFeedback: String?,
    onDownloadTeacher: (Int) -> Unit,
    onDownloadSubmitted: (String) -> Unit,
    onUpload: () -> Unit,
    isSubmitting: Boolean,
    modifier: Modifier = Modifier,
    showHeading: Boolean = true,
) {
    val teacherAttachments = detail?.attachments.orEmpty()
    val showSubmittedSection = homework.idSnId != null || homework.subStatus == "已提交"
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (showHeading) {
            Text(
                "作业详情",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
        }
        AssignmentDetailHeroCard(
            courseLabel = homework.courseName,
            title = homework.title,
            sourceLabel = "课程平台",
            statusLabel = homework.subStatus.ifBlank { "未标明" },
            statusRole = if (homework.subStatus == "已提交") SemanticRole.SUBMITTED else SemanticRole.DEADLINE,
            deadlineLabel = homework.endTime.ifBlank { "未提供" }.let(::formatSchoolDeadline),
            subtitle = homework.typeLabel(),
        )
        AssignmentDetailSectionCard(title = "作业信息") {
            HomeworkDetailLine("课程", homework.courseName)
            HomeworkDetailLine("类型", homework.typeLabel())
            HomeworkDetailLine("开放时间", homework.openDate.ifBlank { "未提供" }.let(::formatSchoolDateTime))
            HomeworkDetailLine("截止时间", homework.endTime.ifBlank { "未提供" }.let(::formatSchoolDeadline))
            HomeworkDetailLine("提交状态", homework.subStatus.ifBlank { "未标明" })
            if (homework.score.isNotBlank()) HomeworkDetailLine("评分", homework.score)
        }
        if (isLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        failure?.let {
            Text(
                "详情同步失败，正在显示列表中已有的内容。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        fileFailure?.let {
            Text(
                "未能获取附件或确认提交状态，请先刷新作业列表核对。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (isFileTransferInProgress) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("正在获取附件…", style = MaterialTheme.typography.bodySmall)
        }
        fileFeedback?.let { message ->
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        AssignmentDetailSectionCard(title = "作业要求", selectable = true) {
            Text(
                team.bjtuss.bjtuselfservice.shared.util.schoolRichTextToAnnotated(detail?.content?.takeIf { it.isNotBlank() } ?: "老师未填写文字要求。"),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        AssignmentDetailSectionCard(title = "老师提供的附件", nestedInPane = true) {
            if (teacherAttachments.isEmpty()) {
                Text("暂无附件", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                teacherAttachments.forEach { attachment ->
                    HomeworkAttachmentRow(
                        attachment = attachment,
                        downloadEnabled = fileGatewayAvailable && !isFileTransferInProgress,
                        onDownload = { onDownloadTeacher(attachment.id) },
                    )
                }
            }
        }
        if (showSubmittedSection) {
            AssignmentDetailSectionCard(title = "我已提交的附件", nestedInPane = true) {
                if (isSubmittedLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else if (submittedAttachments.isEmpty()) {
                    Text("没有找到已提交附件", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    submittedAttachments.forEach { attachment ->
                        SubmittedHomeworkAttachmentRow(
                            attachment = attachment,
                            downloadEnabled = fileGatewayAvailable && !isFileTransferInProgress,
                            onDownload = { onDownloadSubmitted(attachment.id) },
                        )
                    }
                }
            }
        }
        AssignmentDetailSectionCard(title = "操作", nestedInPane = true) {
            AssignmentDetailActionBar(
                primary = {
                    AssignmentDetailPrimaryButton(
                        label = if (isSubmitting) "正在提交" else "上传作业",
                        enabled = fileGatewayAvailable && !isSubmitting && !isFileTransferInProgress,
                        onClick = onUpload,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
            )
            Text(
                if (fileGatewayAvailable) {
                    "下载会先获取附件，再由系统保存面板选择位置；上传会先让你检查文件列表，再发送到学校平台。"
                } else {
                    "当前平台的系统文件面板仍在接入；不会静默写入文件，也不会把网络完成冒充为保存成功。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ColumnScope.UploadHomeworkContent(
    files: List<FileContent>,
    content: String,
    feedback: String?,
    busy: Boolean,
    pickEnabled: Boolean,
    onContentChange: (String) -> Unit,
    onPickFiles: () -> Unit,
    onDropFiles: (FilePickResult) -> Unit,
    onRemoveFile: (Int) -> Unit,
    onSubmit: () -> Unit,
) {
    AssignmentUploadNote("选好文件并核对列表后提交到智慧教学平台，提交后可以在详情里看到已交附件。")
    AssignmentUploadFiles(
        pending = files,
        busy = busy,
        pickEnabled = pickEnabled,
        onPick = onPickFiles,
        onRemovePending = onRemoveFile,
        onDrop = onDropFiles,
    )
    OutlinedTextField(
        value = content,
        onValueChange = onContentChange,
        label = { Text("提交说明（可选）") },
        enabled = !busy,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
        minLines = 3,
        maxLines = 6,
    )
    feedback?.let { AssignmentUploadMessage(it, isError = true) }
    AssignmentUploadAction(
        label = "提交作业",
        busyLabel = "正在上传并提交…",
        busy = busy,
        enabled = files.isNotEmpty(),
        onClick = onSubmit,
    )
}

@Composable
private fun HomeworkAttachmentRow(
    attachment: HomeworkAttachment,
    downloadEnabled: Boolean,
    onDownload: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.nestedSurface, shape = RoundedCornerShape(12.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(attachment.fileName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                attachment.sizeBytes.toReadableSize(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(
                onClick = onDownload,
                enabled = downloadEnabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("下载")
            }
        }
    }
}

@Composable
private fun SubmittedHomeworkAttachmentRow(
    attachment: SubmittedHomeworkAttachment,
    downloadEnabled: Boolean,
    onDownload: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.nestedSurface, shape = RoundedCornerShape(12.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(attachment.fileName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                "已提交附件",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(
                onClick = onDownload,
                enabled = downloadEnabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("下载")
            }
        }
    }
}

@Composable
private fun HomeworkDetailLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun HomeworkFailureBanner(
    failure: HomeworkSyncFailure,
    hasContent: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppErrorBanner(
        message = when (failure) {
            HomeworkSyncFailure.NETWORK -> if (hasContent) {
                "网络不可达，正在显示本地作业。"
            } else {
                "无法连接智慧教学平台，请检查网络后重试。"
            }
            HomeworkSyncFailure.TIMEOUT -> if (hasContent) {
                "连接智慧教学平台超时，正在显示本地作业，请稍后重试。"
            } else {
                "连接智慧教学平台超时，请稍后重试。"
            }
            HomeworkSyncFailure.RATE_LIMITED -> if (hasContent) {
                "智慧教学平台当前繁忙或触发频控（429/503），正在显示本地作业，请稍后重试。"
            } else {
                "智慧教学平台当前繁忙或触发频控（429/503），请稍后重试。"
            }
            HomeworkSyncFailure.ACCESS_BLOCKED -> if (hasContent) {
                "请求被智慧教学平台拦截（403），正在显示本地作业，请稍后再试。"
            } else {
                "请求被智慧教学平台拦截（403），请稍后再试。"
            }
            HomeworkSyncFailure.SESSION_EXPIRED -> "智慧教学平台会话已失效，请点击右上角刷新重试登录。"
            HomeworkSyncFailure.MALFORMED_RESPONSE -> "智慧教学平台响应结构已变化，暂时无法解析。"
            // 已授权明文后仍可能因 URL 白名单失败；勿再写「没有 HTTPS」与顶栏授权提示打架。
            HomeworkSyncFailure.SECURE_CHANNEL_UNAVAILABLE ->
                "该资源地址不在允许的学校通道范围内。"
            HomeworkSyncFailure.CACHE -> "本地作业缓存操作失败。"
            // 提交被服务端回绝不会写进同步横幅，这里只是保证状态机完整可穷举。
            HomeworkSyncFailure.SUBMIT_REJECTED -> "提交被学校平台回绝，请查看上传窗口中的原因。"
        },
        onRetry = if (failure != HomeworkSyncFailure.CACHE) onRetry else null,
        onDismiss = onDismiss,
    )
}

@Composable
private fun HomeworkLoadingState() = WorkspaceLoadingState("正在读取本地作业并连接智慧教学平台…")

@Composable
private fun HomeworkEmptyState(onRefresh: () -> Unit) = WorkspaceEmptyState(
    title = "暂无作业",
    description = "本地没有缓存，智慧教学平台也没有返回可显示的任务。",
    onRefresh = onRefresh,
)

private fun Long.toReadableSize(): String = when {
    this <= 0L -> "大小未知"
    this < 1024L -> "$this B"
    this < 1024L * 1024L -> "${this / 1024L} KB"
    else -> "${this / (1024L * 1024L)} MB"
}

private fun FileSaveResult.saveFeedback(): String? = when (this) {
    FileSaveResult.Saved -> "附件已保存到你选择的位置。"
    FileSaveResult.Cancelled -> null
    is FileSaveResult.Failed -> "系统保存失败，请重新选择位置。"
}

/** A failed read must confirm expiry before attempting authentication recovery. */
internal suspend fun loadHomeworkDetailsWithRecovery(model: HomeworkScreenModel, key: String,
    reauthenticate: (suspend () -> Boolean)?) {
    val recovery = SessionRefreshCoordinator(reauthenticate = reauthenticate, sessionVerifiedAtStart = true)
    recovery.run(operation = { model.showDetails(key) }, sessionExpired = {
        model.state.value.selectedHomeworkKey == key && model.state.value.detailFailure == HomeworkSyncFailure.SESSION_EXPIRED
    })
}
