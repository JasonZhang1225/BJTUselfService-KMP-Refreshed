package team.bjtuss.bjtuselfservice.shared.feature.courseware

import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveDetailPane
import team.bjtuss.bjtuselfservice.shared.feature.common.ExpressiveEmptyStateCard
import team.bjtuss.bjtuselfservice.shared.feature.common.DetailPaneIcon
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalBottomBarClearance

import team.bjtuss.bjtuselfservice.shared.feature.common.WorkspaceEmptyState
import team.bjtuss.bjtuselfservice.shared.feature.common.WorkspaceLoadingState

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import team.bjtuss.bjtuselfservice.shared.accessibleAlpha
import team.bjtuss.bjtuselfservice.shared.data.courseware.CoursewareOperationResult
import team.bjtuss.bjtuselfservice.shared.data.courseware.CoursewareSyncFailure
import team.bjtuss.bjtuselfservice.shared.domain.courseware.CoursewareCourse
import team.bjtuss.bjtuselfservice.shared.domain.courseware.CoursewareNode
import team.bjtuss.bjtuselfservice.shared.domain.courseware.VisibleCoursewareNode
import team.bjtuss.bjtuselfservice.shared.files.FileGateway
import team.bjtuss.bjtuselfservice.shared.files.FileSaveResult
import team.bjtuss.bjtuselfservice.shared.files.FileGatewayFailure
import team.bjtuss.bjtuselfservice.shared.files.DirectoryGateway
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopScrollLazyColumn
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalTopBarClearance
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleMenuPickerCard
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleMenuOption
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppErrorBanner
import team.bjtuss.bjtuselfservice.shared.feature.scroll.desktopTouchScroll
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlert
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole
import team.bjtuss.bjtuselfservice.shared.feature.shell.sheetBodyScroll

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun CoursewareWorkspace(
    state: CoursewareUiState,
    expanded: Boolean,
    model: CoursewareScreenModel,
    fileGateway: FileGateway,
    directoryGateway: DirectoryGateway,
    onRefresh: () -> Unit,
    modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    var fileFeedback by remember { mutableStateOf<String?>(null) }
    var directoryJob by remember { mutableStateOf<Job?>(null) }
    var isCancellingDirectory by remember { mutableStateOf(false) }
    var showCancelDirectoryDialog by remember { mutableStateOf(false) }
    var keepCompletedOnCancel by remember { mutableStateOf(true) }

    fun cancelDirectoryExport(keepCompleted: Boolean) {
        val job = directoryJob ?: return
        if (isCancellingDirectory || !job.isActive) return
        showCancelDirectoryDialog = false
        keepCompletedOnCancel = keepCompleted
        isCancellingDirectory = true
        job.cancel()
        fileFeedback = if (keepCompleted) "正在取消，保留已完成的文件…" else "正在取消并清理本次导出目录…"
    }

    fun saveResource(node: CoursewareNode) {
        if (!fileGateway.isAvailable) {
            fileFeedback = "当前平台的系统保存面板尚未接入。"
            return
        }
        scope.launch {
            fileFeedback = null
            if (!node.downloadAllowed && fileGateway.isStreamingSaveAvailable) {
                when (val saved = model.saveRestrictedResource(node.stableKey, fileGateway)) {
                    is CoursewareOperationResult.Failure -> Unit
                    is CoursewareOperationResult.Success -> fileFeedback = when (saved.value) {
                        FileSaveResult.Saved -> "文件已通过备用方式保存。"
                        FileSaveResult.Cancelled -> "已取消保存，没有写入文件。"
                        is FileSaveResult.Failed -> "保存失败，未完成的文件已删除，请重新选择位置。"
                    }
                }
                return@launch
            }
            if (fileGateway.isStreamingSaveAvailable) {
                when (val saved = model.saveResourceStreaming(node.stableKey, fileGateway)) {
                    is CoursewareOperationResult.Failure -> Unit
                    is CoursewareOperationResult.Success -> fileFeedback = when (saved.value) {
                        FileSaveResult.Saved -> "文件已保存。"
                        FileSaveResult.Cancelled -> "已取消保存，没有写入文件。"
                        is FileSaveResult.Failed -> "保存失败，未完成的文件已删除。"
                    }
                }
                return@launch
            }
            when (val downloaded = model.downloadResource(node.stableKey)) {
                is CoursewareOperationResult.Failure -> Unit
                is CoursewareOperationResult.Success -> {
                    fileFeedback = when (fileGateway.saveFile(downloaded.value)) {
                        FileSaveResult.Saved -> "文件已保存。"
                        FileSaveResult.Cancelled -> "已取消保存，没有写入文件。"
                        is FileSaveResult.Failed -> "保存失败，请重新选择位置。"
                    }
                }
            }
        }
    }

    fun saveDirectory(stableKey: String?, directoryName: String) {
        if (directoryJob != null) {
            fileFeedback = "已有目录导出正在进行。"
            return
        }
        if (!directoryGateway.isDirectoryExportAvailable) {
            fileFeedback = "当前平台的系统目录导出面板尚未接入。"
            return
        }
        directoryJob = scope.launch {
            fileFeedback = null
            isCancellingDirectory = false
            keepCompletedOnCancel = true
            var keepResult: FileSaveResult? = null
            try {
                when (val exported = model.exportDirectory(stableKey, directoryName, directoryGateway,
                    keepCompletedOnCancel = { keepCompletedOnCancel },
                    onCancelledWithKeptFiles = { keepResult = it },
                )) {
                    is CoursewareOperationResult.Failure -> Unit
                    is CoursewareOperationResult.Success -> {
                        fileFeedback = when (exported.value) {
                            FileSaveResult.Saved -> model.state.value.directoryExportSkipped.let { skipped ->
                                if (skipped.isEmpty()) {
                                    "目录已完整导出。"
                                } else {
                                    "目录已导出；有 ${skipped.size} 个未开放下载的文件没有包含（备用方式没取到或文件过大，可单独下载）：" +
                                        skipped.take(3).joinToString("、") + if (skipped.size > 3) " 等。" else "。"
                                }
                            }
                            FileSaveResult.Cancelled -> "已取消导出，没有写入目录。"
                            is FileSaveResult.Failed -> when (exported.value.reason) {
                                FileGatewayFailure.PERMISSION_DENIED -> "目录导出失败：没有目标文件夹的写入权限，请重新选择并授权。"
                                FileGatewayFailure.UNAVAILABLE -> "目录导出失败：文件选择器正忙或不可用，请稍后重试。"
                                FileGatewayFailure.IO -> "目录导出失败：无法创建目录或写入文件，请检查所选位置和可用空间。"
                            }
                        }
                    }
                }
            } catch (_: CancellationException) {
                fileFeedback = when {
                    keepResult == FileSaveResult.Saved -> "已取消导出，保留了已完成文件；未完成文件已请求清理。"
                    keepResult != null -> "已取消导出；未删除已完成文件，但无法确认目录保存状态，请检查目标文件夹。"
                    keepCompletedOnCancel -> "已取消导出；请检查目标文件夹中的已完成文件。"
                    else -> "已取消导出；已请求清理本次导出目录。"
                }
            } finally {
                isCancellingDirectory = false
                showCancelDirectoryDialog = false
                directoryJob = null
            }
        }
    }

    LaunchedEffect(model) { model.initialize() }

    if (showCancelDirectoryDialog && directoryJob?.isActive == true) {
        AppleAlert(
            title = "取消目录导出？",
            message = "可以保留已完成下载的文件，或舍弃本次导出的整个目录。当前未完成的文件会清理。",
            actions = listOf(
                AppleAlertAction("保留已完成文件") { cancelDirectoryExport(true) },
                AppleAlertAction("舍弃全部文件", AppleAlertRole.Destructive) { cancelDirectoryExport(false) },
                AppleAlertAction("继续下载", AppleAlertRole.Cancel) { showCancelDirectoryDialog = false },
            ),
            onDismissRequest = { showCancelDirectoryDialog = false },
        )
    }

    val hasBanners = state.directoryDownloadTotal > 0 ||
        state.streamProgress != null || state.directoryCurrentName != null || directoryJob != null ||
        state.failure != null || state.fileFailure != null || fileFeedback != null
    val banners: @Composable () -> Unit = {
        // 同步态在 DestinationPage 顶栏；此处不再放页内「同步课件」。


        // 选中课程的细加载条叠在 Box 顶部，不占 Column 高度。
        if (state.directoryDownloadTotal > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LinearProgressIndicator(
                    progress = {
                        val current = state.streamProgress?.let { (written, total) ->
                            if (total > 0) (written.toFloat() / total).coerceIn(0f, 1f) else 0f
                        } ?: 0f
                        (state.directoryDownloadCompleted + current) / state.directoryDownloadTotal
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (isCancellingDirectory) {
                            if (keepCompletedOnCancel) "正在取消，保留已完成文件…" else "正在取消并清理导出目录…"
                        } else {
                            "正在导出目录 ${state.directoryDownloadCompleted}/${state.directoryDownloadTotal}"
                        },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = { showCancelDirectoryDialog = true },
                    ) { Text("取消") }
                }
            }
        }
        if (state.streamProgress != null || state.directoryCurrentName != null) {
            val (written, total) = state.streamProgress ?: (0L to 0L)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (state.directoryDownloadTotal > 0 && state.directoryCurrentName != null) {
                    Text(
                        "第 ${state.directoryDownloadCompleted + 1}/${state.directoryDownloadTotal} 个：${state.directoryCurrentName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (total > 0) LinearProgressIndicator(progress = { (written.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    formatCoursewareDownloadProgress(written, total, state.directoryCurrentSize ?: state.streamListedSize),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (directoryJob != null && state.directoryDownloadTotal == 0) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = RoundedCornerShape(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (isCancellingDirectory) {
                            if (keepCompletedOnCancel) "正在取消，保留已完成文件…" else "正在取消并清理导出目录…"
                        } else "正在等待系统目录或写入文件…",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(
                        onClick = { showCancelDirectoryDialog = true },
                        enabled = !isCancellingDirectory,
                    ) { Text("取消") }
                }
            }
        }
        state.failure?.let { failure ->
            CoursewareFailureBanner(
                failure = failure,
                hasContent = state.courses.isNotEmpty(),
                onRetry = onRefresh,
                onDismiss = model::dismissFailure,
            )
        }
        state.fileFailure?.let { failure ->
            CoursewareFileFailureBanner(failure, model::dismissFileFailure)
        }
        fileFeedback?.let { message ->
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = RoundedCornerShape(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(message, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { fileFeedback = null }) { Text("关闭") }
                }
            }
        }

    }

    if (expanded) {
        Box(modifier.padding(top = LocalTopBarClearance.current).padding(horizontal = 8.dp, vertical = 4.dp)) {
            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                banners()
                CoursewareExpandedWorkspace(
                    state = state,
                    model = model,
                    fileGatewayAvailable = fileGateway.isAvailable,
                    directoryGatewayAvailable = directoryGateway.isDirectoryExportAvailable,
                    onRefresh = onRefresh,
                    onDownload = ::saveResource,
                    onExportDirectory = ::saveDirectory,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
            if (state.isSelectedCourseLoading && !state.isRefreshing) {
                LinearProgressIndicator(modifier = Modifier.align(Alignment.TopStart).fillMaxWidth())
            }
        }
    } else {
        // 与更新日志同一层级：选择卡片、目录标题和课件都在同一个滚动列表里，内容穿到玻璃顶栏后。
        CoursewareCompactWorkspace(
            state = state,
            model = model,
            fileGatewayAvailable = fileGateway.isAvailable,
            directoryGatewayAvailable = directoryGateway.isDirectoryExportAvailable,
            banners = banners.takeIf { hasBanners },
            onRefresh = onRefresh,
            onDownload = ::saveResource,
            onExportDirectory = ::saveDirectory,
            modifier = modifier,
        )
    }
}

/** Shared list body also used by the offline native-sheet visual probe. */
@Composable
internal fun CoursewareCoursePickerList(
    courses: List<CoursewareCourse>,
    selectedCourseId: Int?,
    loadingCourseIds: Set<Int>,
    onSelect: (CoursewareCourse) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    Box(modifier = modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().desktopTouchScroll(listState),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(courses, key = CoursewareCourse::stableKey) { course ->
                CoursewareCourseRow(course, course.id == selectedCourseId, course.id in loadingCourseIds) { onSelect(course) }
            }
        }
        if (loadingCourseIds.isNotEmpty()) {
            LinearProgressIndicator(
                modifier = Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 16.dp),
            )
        }
    }
}

@Composable
private fun CoursewareExpandedWorkspace(
    state: CoursewareUiState,
    model: CoursewareScreenModel,
    fileGatewayAvailable: Boolean,
    directoryGatewayAvailable: Boolean,
    onRefresh: () -> Unit,
    onDownload: (CoursewareNode) -> Unit,
    onExportDirectory: (String?, String) -> Unit,
    modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    val courseListState = rememberLazyListState()
    val treeListState = rememberLazyListState()
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        // 三栏随窗口比例伸缩：课程约 28% / 目录约 42% / 详情约 30%。
        Surface(Modifier.weight(0.28f).fillMaxHeight(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.contentCard) {
            Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("课程", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (state.courses.isEmpty()) {
                    if (state.isLoading) CoursewareLoadingState() else CoursewareEmptyState(onRefresh)
                } else {
                    LazyColumn(
                        state = courseListState,
                        modifier = Modifier.weight(1f).fillMaxWidth().desktopTouchScroll(courseListState),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        items(state.courses, key = CoursewareCourse::stableKey) { course ->
                            CoursewareCourseRow(
                                course = course,
                                selected = course.id == state.selectedCourseId,
                                loading = course.id in state.loadingCourseIds,
                                onClick = { scope.launch { model.selectCourse(course.id) } },
                            )
                        }
                    }
                }
            }
        }

        Surface(Modifier.weight(0.42f).fillMaxHeight(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.contentCard) {
            Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        state.selectedCourse?.name.orEmpty(),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        when {
                            state.isSelectedCourseLoading -> "正在同步…"
                            state.selectedCourse?.childrenLoaded == false -> "点击课程加载"
                            else -> "${state.selectedCourse?.children?.size ?: 0} 个顶层项目"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = {
                            state.selectedCourse?.let { onExportDirectory(null, it.name) }
                        },
                        enabled = directoryGatewayAvailable && !state.isDownloading &&
                            state.selectedCourse?.childrenLoaded == true &&
                            state.selectedCourse?.children?.isNotEmpty() == true,
                    ) { Text("导出本课程") }
                }
                if (state.visibleTree.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            when {
                                state.isSelectedCourseLoading -> "正在加载这门课程的课件…"
                                state.selectedCourse == null -> "选择课程后加载课件"
                                state.selectedCourse?.childrenLoaded == false -> "选择课程后加载课件"
                                else -> "这门课程暂无课件"
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        state = treeListState,
                        modifier = Modifier.weight(1f).fillMaxWidth().desktopTouchScroll(treeListState),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        contentPadding = PaddingValues(bottom = 12.dp + LocalBottomBarClearance.current),
                    ) {
                        items(state.visibleTree, key = { it.node.stableKey }) { visible ->
                            CoursewareTreeRow(
                                visible = visible,
                                expanded = visible.node.stableKey in state.expandedFolderKeys,
                                selected = visible.node.stableKey == state.selectedNodeKey,
                                loading = visible.node.stableKey in state.loadingFolderKeys,
                                onClick = {
                                    if (visible.node.isFolder) {
                                        scope.launch { model.toggleExpanded(visible.node.stableKey) }
                                    } else {
                                        model.selectNode(visible.node.stableKey)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        CoursewareDetailPanel(
            course = state.selectedCourse,
            node = state.selectedNode,
            isDownloading = state.isDownloading,
            streamProgress = state.streamProgress.takeIf { state.streamNodeKey == state.selectedNodeKey },
            streamListedSize = state.streamListedSize.takeIf { state.streamNodeKey == state.selectedNodeKey },
            fileGatewayAvailable = fileGatewayAvailable,
            directoryGatewayAvailable = directoryGatewayAvailable,
            onDownload = onDownload,
            onExportDirectory = onExportDirectory,
            modifier = Modifier.weight(0.30f).fillMaxHeight(),
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun CoursewareCompactWorkspace(
    state: CoursewareUiState,
    model: CoursewareScreenModel,
    fileGatewayAvailable: Boolean,
    directoryGatewayAvailable: Boolean,
    banners: (@Composable () -> Unit)?,
    onRefresh: () -> Unit,
    onDownload: (CoursewareNode) -> Unit,
    onExportDirectory: (String?, String) -> Unit,
    modifier: Modifier,
) {
    val scope = rememberCoroutineScope()
    val compactListState = rememberLazyListState()
    TopScrollLazyColumn(
        state = compactListState,
        modifier = modifier.desktopTouchScroll(compactListState),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = 16.dp + LocalTopBarClearance.current,
            bottom = 18.dp + LocalBottomBarClearance.current,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        banners?.let { content ->
            item(key = "banners") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
            }
        }
        if (state.courses.isEmpty()) {
            item(key = "state") {
                Box(Modifier.fillMaxWidth().fillParentMaxHeight(0.7f)) {
                    if (state.isLoading) CoursewareLoadingState() else CoursewareEmptyState(onRefresh)
                }
            }
            return@TopScrollLazyColumn
        }
        item(key = "picker") {
            AppleMenuPickerCard(
                label = "课程 · 共 ${state.courses.size} 门",
                value = state.selectedCourse?.name ?: "未选择课程",
                options = state.courses.map { course ->
                    AppleMenuOption(
                        key = course.id.toString(),
                        title = course.name,
                        subtitle = when {
                            course.id in state.loadingCourseIds -> "正在加载…"
                            !course.childrenLoaded -> null
                            else -> "${course.children.size} 个顶层项目"
                        },
                    )
                },
                selectedKey = state.selectedCourseId?.toString(),
                onSelect = { key -> key.toIntOrNull()?.let { id -> scope.launch { model.selectCourse(id) } } },
                accessibilityName = "课程",
                // 打开菜单时补拉“数量未同步”的课程顶层目录。
                onOpen = {
                    if (state.courses.any { !it.childrenLoaded }) scope.launch { model.ensureCourseRootsLoaded() }
                },
            )
        }
        if (state.isSelectedCourseLoading && !state.isRefreshing) {
            item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
        // 当前目录 + 导出 + 数量；进入文件夹后左侧出现“返回”。
        item(key = "folder-header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (state.compactFolderPath.isNotEmpty()) {
                    TextButton(onClick = { model.navigateCompactBack() }) { Text("返回") }
                }
                Text(
                    if (state.compactFolderPath.isEmpty()) "全部课件" else state.compactPathNames.joinToString(" / "),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (state.compactFolderPath.isEmpty()) {
                    OutlinedButton(
                        onClick = { state.selectedCourse?.let { onExportDirectory(null, it.name) } },
                        enabled = directoryGatewayAvailable && !state.isDownloading &&
                            state.selectedCourse?.childrenLoaded == true &&
                            state.selectedCourse?.children?.isNotEmpty() == true,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            "导出本课程全部课件",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                } else {
                    state.compactFolderPath.lastOrNull()?.let { folderKey ->
                        TextButton(
                            onClick = {
                                onExportDirectory(
                                    folderKey,
                                    state.compactPathNames.lastOrNull().orEmpty().ifBlank { "课件" },
                                )
                            },
                            enabled = directoryGatewayAvailable && !state.isDownloading,
                        ) { Text("导出") }
                    }
                }
                Text(
                    "${state.compactNodes.size} 项",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (state.compactNodes.isEmpty()) {
            item(key = "empty") {
                Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                    Text(
                        when {
                            state.isSelectedCourseLoading -> "正在加载这门课程的课件…"
                            state.selectedCourse?.childrenLoaded == false -> "正在准备课程目录…"
                            else -> "当前文件夹暂无课件"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(state.compactNodes, key = CoursewareNode::stableKey) { node ->
                CoursewareCompactNodeRow(
                    node = node,
                    loading = node.stableKey in state.loadingFolderKeys,
                    onClick = { scope.launch { model.openCompactNode(node.stableKey) } },
                )
            }
        }
    }

    state.selectedNode?.takeIf { !it.isFolder }?.let { node ->
        AppleSheet(
            onDismissRequest = { model.selectNode("") },
            title = "课件下载",
            // Details are a long, scrollable task. Full height keeps the
            // underlying Courseware navigation title out of the sheet chrome
            // and gives the final save button a real viewport to scroll in.
            needsFullHeight = true,
        ) {
            val detailScrollState = rememberScrollState()
            CoursewareDetailSheetBody(
                course = state.selectedCourse,
                node = node,
                isDownloading = state.isDownloading,
                streamProgress = state.streamProgress.takeIf { state.streamNodeKey == node.stableKey },
                streamListedSize = state.streamListedSize.takeIf { state.streamNodeKey == node.stableKey },
                fileGatewayAvailable = fileGatewayAvailable,
                directoryGatewayAvailable = directoryGatewayAvailable,
                onDownload = onDownload,
                onExportDirectory = onExportDirectory,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (team.bjtuss.bjtuselfservice.shared.currentPlatform().family == team.bjtuss.bjtuselfservice.shared.PlatformFamily.IOS) Modifier else Modifier.heightIn(max = 560.dp))
                    .sheetBodyScroll(detailScrollState)
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 28.dp),
            )
        }
    }
}

@Composable
private fun CoursewareCourseRow(
    course: CoursewareCourse,
    selected: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.nestedSurface,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp)) {
            Text(course.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    loading -> "正在加载…"
                    !course.childrenLoaded -> "数量未同步"
                    else -> "${course.children.size} 个顶层项目"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer.accessibleAlpha(0.72f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun CoursewareTreeRow(
    visible: VisibleCoursewareNode,
    expanded: Boolean,
    selected: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
) {
    val node = visible.node
    Surface(
        onClick = onClick,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.nestedSurface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(start = (visible.depth * 18).dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(if (node.isFolder) if (expanded) "▾" else "▸" else "•", modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(node.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!node.isFolder) {
                    Text(
                        resourceMetadata(node),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (node.isFolder) {
                Text(
                    when {
                        loading -> "加载中"
                        !node.childrenLoaded -> "未展开"
                        else -> "${node.children.size}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun CoursewareCompactNodeRow(node: CoursewareNode, loading: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.contentCard, shape = MaterialTheme.shapes.large) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (node.isFolder) {
                    "文件夹"
                } else {
                    formatCoursewareTypeBadge(node.extension)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.width(52.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(node.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    if (node.isFolder) {
                        when {
                            loading -> "正在加载目录…"
                            !node.childrenLoaded -> "点击加载目录"
                            else -> "${node.children.size} 个项目"
                        }
                    } else {
                        resourceMetadata(node)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CoursewareDetailPanel(
    course: CoursewareCourse?,
    node: CoursewareNode?,
    isDownloading: Boolean,
    streamProgress: Pair<Long, Long>?,
    streamListedSize: String?,
    fileGatewayAvailable: Boolean,
    directoryGatewayAvailable: Boolean,
    onDownload: (CoursewareNode) -> Unit,
    onExportDirectory: (String?, String) -> Unit,
    modifier: Modifier,
) {
    ExpressiveDetailPane(modifier) {
        if (node == null) {
            ExpressiveEmptyStateCard("选择课件", "选择文件查看详情，也可以导出整个目录。", DetailPaneIcon.FILE)
        } else {
            CoursewareDetailContent(
                course = course,
                node = node,
                isDownloading = isDownloading,
                streamProgress = streamProgress,
                streamListedSize = streamListedSize,
                fileGatewayAvailable = fileGatewayAvailable,
                directoryGatewayAvailable = directoryGatewayAvailable,
                onDownload = onDownload,
                onExportDirectory = onExportDirectory,
                contentPadding = PaddingValues(20.dp),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun CoursewareDetailContent(
    course: CoursewareCourse?,
    node: CoursewareNode,
    isDownloading: Boolean,
    streamProgress: Pair<Long, Long>?,
    streamListedSize: String?,
    fileGatewayAvailable: Boolean,
    directoryGatewayAvailable: Boolean,
    onDownload: (CoursewareNode) -> Unit,
    onExportDirectory: (String?, String) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val detailScrollState = rememberScrollState()
    Column(
        modifier = modifier
            .verticalScroll(detailScrollState)
            .desktopTouchScroll(detailScrollState)
            .padding(contentPadding),
    ) {
        CoursewareDetailSheetBody(
            course = course,
            node = node,
            isDownloading = isDownloading,
            streamProgress = streamProgress,
            streamListedSize = streamListedSize,
            fileGatewayAvailable = fileGatewayAvailable,
            directoryGatewayAvailable = directoryGatewayAvailable,
            onDownload = onDownload,
            onExportDirectory = onExportDirectory,
        )
    }
}

@Composable
private fun CoursewareDetailSheetBody(
    course: CoursewareCourse?,
    node: CoursewareNode,
    isDownloading: Boolean,
    fileGatewayAvailable: Boolean,
    directoryGatewayAvailable: Boolean,
    onDownload: (CoursewareNode) -> Unit,
    onExportDirectory: (String?, String) -> Unit,
    modifier: Modifier = Modifier,
    streamProgress: Pair<Long, Long>? = null,
    streamListedSize: String? = null,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            if (node.isFolder) "文件夹" else "课件文件",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(node.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        course?.let { DetailLine("课程", it.name) }
        if (node.isFolder) {
            DetailLine("包含", "${node.children.size} 个直接子项目")
            node.restrictedResourceCount().takeIf { it > 0 }?.let { count ->
                DetailLine("未开放下载", "$count 个文件（导出时改用备用方式获取）")
            }
            Button(
                onClick = { onExportDirectory(node.stableKey, node.name) },
                enabled = directoryGatewayAvailable && !isDownloading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (isDownloading) "正在准备目录" else "导出此文件夹")
            }
            Text(
                if (directoryGatewayAvailable) {
                    "导出时会保留这个文件夹下的子目录层级。"
                } else {
                    "当前平台尚未提供系统目录导出面板。"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (directoryGatewayAvailable) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        } else {
            node.size.takeIf { it.isNotBlank() }?.let { DetailLine("大小", formatCoursewareSize(it)) }
            DetailLine("类型", formatCoursewareTypeLabel(node.extension))
            node.teacherName.takeIf { it.isNotBlank() }?.let { DetailLine("上传教师", it) }
            node.inputTime.takeIf { it.isNotBlank() }?.let { DetailLine("上传时间", it) }
            DetailLine("下载次数", node.downloadCount.toString())
            DetailLine(
                "下载权限",
                if (node.downloadAllowed) {
                    "老师已开放下载"
                } else {
                    "老师未开放下载（网页只能在线查看）。App 会改从课件的存储地址获取原文件；原文件取不到时保存在线预览用的 PDF。"
                },
            )
            Button(
                onClick = { onDownload(node) },
                enabled = fileGatewayAvailable && !isDownloading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    when {
                        isDownloading -> "正在读取文件"
                        !node.downloadAllowed -> "用备用方式下载并保存"
                        else -> "下载并选择保存位置"
                    },
                )
            }
            streamProgress?.let { (written, total) ->
                if (total > 0) LinearProgressIndicator(progress = { (written.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(formatCoursewareDownloadProgress(written, total, streamListedSize))
            }
            if (isDownloading && streamProgress == null) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("正在准备下载…", style = MaterialTheme.typography.bodySmall)
            }
            if (!fileGatewayAvailable) {
                Text(
                    "当前平台尚未提供系统保存面板。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun CoursewareFailureBanner(
    failure: CoursewareSyncFailure,
    hasContent: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppErrorBanner(
        message = failureMessage(failure, hasContent),
        onRetry = if (failure != CoursewareSyncFailure.CACHE) onRetry else null,
        onDismiss = onDismiss,
    )
}

@Composable
private fun CoursewareFileFailureBanner(failure: CoursewareSyncFailure, onDismiss: () -> Unit) {
    AppErrorBanner(
        message = when (failure) {
            CoursewareSyncFailure.NETWORK -> "文件下载失败，请检查网络后重试。"
            CoursewareSyncFailure.TIMEOUT -> "文件下载超时，请稍后重试。"
            CoursewareSyncFailure.RATE_LIMITED -> "智慧教学平台繁忙或触发频控（429/503），请稍后重试。"
            CoursewareSyncFailure.ACCESS_BLOCKED -> "请求被智慧教学平台拦截（403），请稍后再试。"
            CoursewareSyncFailure.SESSION_EXPIRED -> "登录会话已失效，请点击右上角刷新重试登录。"
            CoursewareSyncFailure.MALFORMED_RESPONSE -> "学校平台返回了无效的文件信息。"
            CoursewareSyncFailure.SECURE_CHANNEL_UNAVAILABLE -> "该资源地址不在允许的学校通道范围内。"
            CoursewareSyncFailure.CACHE -> "本地课件缓存不可用。"
            CoursewareSyncFailure.DOWNLOAD_NOT_ALLOWED -> "老师未开放下载，备用方式也没有取到这个文件，请稍后重试或在网页中在线查看。"
            CoursewareSyncFailure.FILE_TOO_LARGE -> "文件太大，请单独下载这个文件（会边下边存）。"
        },
        onDismiss = onDismiss,
    )
}

private fun failureMessage(failure: CoursewareSyncFailure, hasContent: Boolean): String = when (failure) {
    CoursewareSyncFailure.NETWORK -> if (hasContent) {
        "网络不可达，正在显示本地课件缓存。"
    } else {
        "无法连接智慧教学平台，请检查网络后重试。"
    }
    CoursewareSyncFailure.TIMEOUT -> if (hasContent) {
        "连接智慧教学平台超时，正在显示本地课件缓存，请稍后重试。"
    } else {
        "连接智慧教学平台超时，请稍后重试。"
    }
    CoursewareSyncFailure.RATE_LIMITED -> if (hasContent) {
        "智慧教学平台当前繁忙或触发频控（429/503），正在显示本地课件缓存，请稍后重试。"
    } else {
        "智慧教学平台当前繁忙或触发频控（429/503），请稍后重试。"
    }
    CoursewareSyncFailure.ACCESS_BLOCKED -> if (hasContent) {
        "请求被智慧教学平台拦截（403），正在显示本地课件缓存，请稍后再试。"
    } else {
        "请求被智慧教学平台拦截（403），请稍后再试。"
    }
    CoursewareSyncFailure.SESSION_EXPIRED -> "智慧教学平台会话已失效，请点击右上角刷新重试登录。"
    CoursewareSyncFailure.MALFORMED_RESPONSE -> "学校课件数据结构已变化，暂时无法解析。"
    // 已授权明文后勿再写「没有 HTTPS」，与顶部授权 banner 矛盾。
    CoursewareSyncFailure.SECURE_CHANNEL_UNAVAILABLE -> "该资源地址不在允许的学校通道范围内。"
    CoursewareSyncFailure.CACHE -> "本地课件缓存操作失败。"
    CoursewareSyncFailure.DOWNLOAD_NOT_ALLOWED -> "老师未开放下载，备用方式也没有取到这个文件。"
    CoursewareSyncFailure.FILE_TOO_LARGE -> "文件太大，请单独下载这个文件。"
}

@Composable
private fun CoursewareLoadingState() = WorkspaceLoadingState("正在读取本地课件并连接智慧教学平台…")

@Composable
private fun CoursewareEmptyState(onRefresh: () -> Unit) = WorkspaceEmptyState(
    title = "暂无课件",
    description = "本地没有缓存，智慧教学平台也没有返回可显示的课程资源。",
    onRefresh = onRefresh,
)

/** 只统计已加载的子树；未展开的子文件夹在导出前才会加载。 */
private fun CoursewareNode.restrictedResourceCount(): Int =
    children.sumOf { if (it.isFolder) it.restrictedResourceCount() else if (it.downloadAllowed) 0 else 1 }

private fun resourceMetadata(node: CoursewareNode): String = listOfNotNull(
    node.extension.takeIf { it.isNotBlank() }?.let(::formatCoursewareTypeBadge),
    node.size.takeIf { it.isNotBlank() }?.let(::formatCoursewareSize),
    node.teacherName.takeIf { it.isNotBlank() },
    "未开放下载".takeIf { !node.downloadAllowed },
).joinToString(" · ").ifBlank { "课程资源" }

/**
 * 智慧教学 `rpSize` 多为裸数字（如 `5.34`），单位按教务惯例视为 MB。
 * 若已带 B/KB/MB/GB 则原样展示。
 */
internal fun formatCoursewareSize(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return trimmed
    if (trimmed.contains(Regex("""(?i)(KB|MB|GB|TB|字节|\bB\b)"""))) return trimmed
    // 纯数字 / 小数
    if (trimmed.matches(Regex("""\d+(\.\d+)?"""))) return "$trimmed MB"
    return trimmed
}

internal fun formatCoursewareDownloadProgress(written: Long, total: Long, listedSize: String?): String {
    val downloaded = formatByteSize(written)
    return when {
        total > 0 -> "正在下载 $downloaded / ${formatByteSize(total)}"
        !listedSize.isNullOrBlank() -> "正在下载 $downloaded / ${formatCoursewareSize(listedSize)}（课件标注大小）"
        else -> "正在下载 $downloaded（总大小未知）"
    }
}

internal fun formatByteSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "${(bytes * 10 / (1024L * 1024 * 1024)) / 10.0} GB"
    bytes >= 1024L * 1024 -> "${bytes / (1024L * 1024)} MB"
    bytes >= 1024L -> "${bytes / 1024L} KB"
    else -> "$bytes B"
}

/** 列表左侧短徽章：RAR / PDF / PPTX。 */
internal fun formatCoursewareTypeBadge(extension: String): String {
    val ext = extension.trim().uppercase()
    return if (ext.isBlank()) "文件" else ext
}

/** 详情「类型」长文案：RAR 压缩文件、PPTX 演示文件 等。 */
internal fun formatCoursewareTypeLabel(extension: String): String {
    val ext = extension.trim().uppercase()
    if (ext.isBlank()) return "未知类型"
    return when (ext) {
        "RAR" -> "RAR 压缩文件"
        "ZIP" -> "ZIP 压缩文件"
        "7Z" -> "7Z 压缩文件"
        "TAR", "GZ", "TGZ" -> "$ext 压缩文件"
        "PPT" -> "PPT 演示文件"
        "PPTX" -> "PPTX 演示文件"
        "PPS", "PPSX" -> "$ext 演示文件"
        "PDF" -> "PDF 文档"
        "DOC" -> "DOC 文档"
        "DOCX" -> "DOCX 文档"
        "RTF", "TXT", "MD" -> "$ext 文本"
        "XLS" -> "XLS 表格"
        "XLSX" -> "XLSX 表格"
        "CSV" -> "CSV 表格"
        "MP4", "MOV", "AVI", "MKV", "WMV" -> "$ext 视频"
        "MP3", "WAV", "AAC", "M4A", "FLAC" -> "$ext 音频"
        "PNG", "JPG", "JPEG", "GIF", "WEBP", "BMP", "HEIC" -> "$ext 图片"
        "DWG", "DXF" -> "$ext 图纸"
        "IPYNB" -> "Jupyter 笔记本"
        "PY", "JAVA", "C", "CPP", "H", "JS", "TS", "KT" -> "$ext 源码"
        else -> "$ext 文件"
    }
}
