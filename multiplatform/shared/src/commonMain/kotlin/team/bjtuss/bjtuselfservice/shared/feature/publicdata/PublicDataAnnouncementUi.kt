package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.domain.time.displayTimeZone
import team.bjtuss.bjtuselfservice.shared.feature.common.expressivePress
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheet
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleSheetOrAlert
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveCorners
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressivePressSize
import team.bjtuss.bjtuselfservice.shared.feature.theme.ExpressiveSpacing
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.controlSurface
import kotlin.time.Instant

/**
 * 首页顶部轻量公告条：
 * - 放在首页主锚点卡片正上方，只在存在未读活跃公告时出现；
 * - 单行紧凑条（小图标 + 单行省略标题 + 多条时显示 `N 条新公告` 角标 + 右侧快捷关闭 `×`）；
 * - 桌面/平板与手机自适应，不使用 `·` 机械分隔符。
 */
@Composable
internal fun HomeAnnouncementBar(
    unreadAnnouncements: List<PublicDataAnnouncement>,
    onOpen: (PublicDataAnnouncement) -> Unit,
    onDismissTop: (PublicDataAnnouncement) -> Unit,
    modifier: Modifier = Modifier,
) {
    val top = unreadAnnouncements.firstOrNull() ?: return
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val openSource = remember { MutableInteractionSource() }
    val dismissSource = remember { MutableInteractionSource() }
    val highPriority = top.pinned || announcementLevelRank(top.level) >= 2
    val badgeContainer = if (highPriority) colors.tertiaryContainer else colors.secondaryContainer
    val badgeContent = if (highPriority) colors.onTertiaryContainer else colors.onSecondaryContainer

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = colors.contentCard,
        contentColor = colors.onSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ExpressiveSpacing.touchTarget),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = ExpressiveSpacing.touchTarget)
                    .clip(shape)
                    .clickable(
                        role = Role.Button,
                        interactionSource = openSource,
                        indication = null,
                        onClick = { onOpen(top) },
                    )
                    .expressivePress(openSource, shape, ExpressivePressSize.ROW)
                    .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    modifier = Modifier.size(28.dp),
                    shape = CircleShape,
                    color = badgeContainer,
                    contentColor = badgeContent,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AnnouncementMegaphoneIcon(
                            tint = badgeContent,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                Text(
                    text = top.title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (unreadAnnouncements.size > 1) {
                    Surface(
                        shape = ExpressiveCorners.capsule,
                        color = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                    ) {
                        Text(
                            text = "${unreadAnnouncements.size} 条新公告",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .size(ExpressiveSpacing.touchTarget)
                    .clip(CircleShape)
                    .semantics { contentDescription = "关闭公告" }
                    .clickable(
                        role = Role.Button,
                        interactionSource = dismissSource,
                        indication = null,
                        onClick = { onDismissTop(top) },
                    )
                    .expressivePress(dismissSource, CircleShape, ExpressivePressSize.CONTROL),
                contentAlignment = Alignment.Center,
            ) {
                AnnouncementCloseIcon(
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(12.dp),
                )
            }
        }
    }
}

/**
 * 公告详情弹层：
 * - 手机端使用底部抽屉 [AppleSheet]（iOS 走原生 UIKit sheet 按内容测高）；
 * - 宽屏/桌面端使用 [AppleSheetOrAlert]（桌面/平板居中对话框，iPad iOS 走原生 sheet）；
 * - 支持查看完整正文、格式化时间、多条公告切换、标记已读及安全打开 HTTPS 外链。
 */
@Composable
internal fun PublicDataAnnouncementSheet(
    announcements: List<PublicDataAnnouncement>,
    initialAnnouncementKey: String?,
    readIds: Set<String>,
    expanded: Boolean,
    nowInstant: Instant,
    onMarkRead: (String) -> Unit,
    onMarkAllRead: (Collection<String>) -> Unit,
    onDismiss: () -> Unit,
    timeZone: TimeZone = displayTimeZone(),
    onOpenExternalUrl: ((String) -> Unit)? = null,
) {
    if (announcements.isEmpty()) return
    val initialKey = remember(announcements, initialAnnouncementKey) {
        val target = initialAnnouncementKey?.trim()
        announcements.firstOrNull { it.stableReadKey() == target }?.stableReadKey()
            ?: announcements.first().stableReadKey()
    }
    var selectedKey by remember(initialKey, announcements) { mutableStateOf(initialKey) }
    val selected = announcements.firstOrNull { it.stableReadKey() == selectedKey } ?: announcements.first()
    val effectiveSelectedKey = selected.stableReadKey()
    val isSelectedUnread = effectiveSelectedKey !in readIds
    val unreadKeys = remember(announcements, readIds) {
        announcements.map { it.stableReadKey() }.filter { it !in readIds }
    }
    val currentYear = remember(nowInstant, timeZone) { nowInstant.toLocalDateTime(timeZone).year }
    val uriHandler = LocalUriHandler.current
    val openUrl: (String) -> Unit = { url ->
        if (url.startsWith("https://", ignoreCase = true)) {
            if (onOpenExternalUrl != null) {
                onOpenExternalUrl(url)
            } else {
                runCatching { uriHandler.openUri(url) }
            }
        }
    }

    val confirmLabel = if (isSelectedUnread) "我知道了" else null
    val onConfirm: (() -> Unit)? = if (isSelectedUnread) {
        {
            onMarkRead(effectiveSelectedKey)
            onDismiss()
        }
    } else {
        null
    }

    val body: @Composable (Boolean) -> Unit = { inDialog ->
        AnnouncementDetailBody(
            announcements = announcements,
            selected = selected,
            readIds = readIds,
            unreadKeys = unreadKeys,
            currentYear = currentYear,
            nowInstant = nowInstant,
            timeZone = timeZone,
            inDialog = inDialog,
            onSelect = { selectedKey = it.stableReadKey() },
            onMarkAllRead = {
                onMarkAllRead(unreadKeys)
                onDismiss()
            },
            onOpenUrl = openUrl,
        )
    }

    if (expanded) {
        val isNonIosDialog = currentPlatform().family != PlatformFamily.IOS
        AppleSheetOrAlert(
            onDismissRequest = onDismiss,
            title = "公告详情",
            confirmLabel = confirmLabel,
            onConfirm = onConfirm,
            dismissLabel = if (isNonIosDialog && confirmLabel != null) "关闭" else null,
            showDismissButton = true,
            fitContentHeight = true,
        ) {
            body(isNonIosDialog)
        }
    } else {
        AppleSheet(
            onDismissRequest = onDismiss,
            title = "公告详情",
            confirmLabel = confirmLabel,
            onConfirm = onConfirm,
            showDismissButton = true,
            fitContentHeight = true,
        ) {
            body(false)
        }
    }
}

@Composable
private fun AnnouncementDetailBody(
    announcements: List<PublicDataAnnouncement>,
    selected: PublicDataAnnouncement,
    readIds: Set<String>,
    unreadKeys: List<String>,
    currentYear: Int,
    nowInstant: Instant,
    timeZone: TimeZone,
    inDialog: Boolean,
    onSelect: (PublicDataAnnouncement) -> Unit,
    onMarkAllRead: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val selectedKey = selected.stableReadKey()
    val isUnread = selectedKey !in readIds
    val isExpired = !isAnnouncementActiveAt(selected, nowInstant)
    val publishedText = formatAnnouncementTime(selected.publishedAt, currentYear, timeZone)
    val expiresText = formatAnnouncementTime(selected.expiresAt, currentYear, timeZone)
    val levelLabel = announcementLevelLabel(selected.level)
    val safeUrl = selected.url?.takeIf { it.startsWith("https://", ignoreCase = true) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (inDialog) 0.dp else 20.dp,
                vertical = if (inDialog) 4.dp else 8.dp,
            )
            .padding(bottom = if (inDialog) 4.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (announcements.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                announcements.forEachIndexed { index, item ->
                    val itemKey = item.stableReadKey()
                    val isCurrent = itemKey == selectedKey
                    val itemUnread = itemKey !in readIds
                    val chipShape = ExpressiveCorners.capsule
                    val chipSource = remember(itemKey) { MutableInteractionSource() }
                    Surface(
                        modifier = Modifier
                            .widthIn(max = 220.dp)
                            .clip(chipShape)
                            .clickable(
                                role = Role.Tab,
                                interactionSource = chipSource,
                                indication = null,
                                onClick = { onSelect(item) },
                            )
                            .expressivePress(chipSource, chipShape, ExpressivePressSize.CONTROL),
                        shape = chipShape,
                        color = if (isCurrent) colors.primaryContainer else colors.controlSurface,
                        contentColor = if (isCurrent) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (itemUnread) {
                                Canvas(Modifier.size(6.dp).clearAndSetSemantics {}) {
                                    drawCircle(color = if (isCurrent) colors.onPrimaryContainer else colors.primary)
                                }
                            }
                            Text(
                                text = "${index + 1}. ${item.title}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (selected.pinned) {
                    AnnouncementStatusTag(
                        label = "置顶",
                        container = colors.tertiaryContainer,
                        content = colors.onTertiaryContainer,
                    )
                }
                levelLabel?.let { label ->
                    AnnouncementStatusTag(
                        label = label,
                        container = colors.tertiaryContainer,
                        content = colors.onTertiaryContainer,
                    )
                }
                AnnouncementStatusTag(
                    label = when {
                        isExpired -> "已过期"
                        isUnread -> "未读"
                        else -> "已读"
                    },
                    container = if (isUnread && !isExpired) colors.primaryContainer else colors.controlSurface,
                    content = if (isUnread && !isExpired) colors.onPrimaryContainer else colors.onSurfaceVariant,
                )
            }
            Text(
                text = selected.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
            )
            if (publishedText != null || expiresText != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    publishedText?.let {
                        Text(
                            text = "发布 $it",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    expiresText?.let {
                        Text(
                            text = "有效至 $it",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (selected.body.isNotBlank()) {
            Text(
                text = selected.body,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface,
            )
        }

        if (safeUrl != null) {
            FilledTonalButton(
                onClick = { onOpenUrl(safeUrl) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("打开相关链接")
            }
        }

        if (unreadKeys.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onMarkAllRead) {
                    Text("全部标为已读（${unreadKeys.size}）")
                }
            }
        }
    }
}

@Composable
internal fun AnnouncementStatusTag(
    label: String,
    container: Color,
    content: Color,
) {
    Surface(
        shape = ExpressiveCorners.capsule,
        color = container,
        contentColor = content,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun AnnouncementMegaphoneIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.clearAndSetSemantics {}) {
        val w = size.width
        val h = size.height
        val stroke = (size.minDimension * 0.13f).coerceAtLeast(1.4.dp.toPx())
        val horn = Path().apply {
            moveTo(w * 0.16f, h * 0.42f)
            lineTo(w * 0.44f, h * 0.42f)
            lineTo(w * 0.80f, h * 0.20f)
            lineTo(w * 0.80f, h * 0.80f)
            lineTo(w * 0.44f, h * 0.58f)
            lineTo(w * 0.16f, h * 0.58f)
            close()
        }
        drawPath(
            path = horn,
            color = tint,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.28f, h * 0.58f),
            end = Offset(w * 0.36f, h * 0.84f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun AnnouncementCloseIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.clearAndSetSemantics {}) {
        val stroke = (size.minDimension * 0.15f).coerceAtLeast(1.5.dp.toPx())
        val inset = stroke * 0.6f
        drawLine(
            color = tint,
            start = Offset(inset, inset),
            end = Offset(size.width - inset, size.height - inset),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(size.width - inset, inset),
            end = Offset(inset, size.height - inset),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}
