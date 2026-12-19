package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import kotlinx.datetime.toLocalDateTime
import team.bjtuss.bjtuselfservice.shared.agent.AGENT_TIME_ZONE
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSyncItem
import team.bjtuss.bjtuselfservice.shared.feature.home.HomeSyncItemState
import kotlin.time.Instant

/**
 * 「Sites 个人同步」在同步状态面板里的只读快照；由 ShellOverlays 从 RemoteAgentController
 * 的既有 status/config 映射而来，不改变既有 Sites 同步状态显示与控制器行为。
 */
internal data class SitesPersonalSyncSnapshot(
    val available: Boolean = false,
    val paired: Boolean = false,
    val phaseRunning: Boolean = false,
    /** 账户不匹配、Site 撤销令牌或协议版本不一致等终止失败阶段。 */
    val phaseFailure: Boolean = false,
    val phaseLabel: String = "",
    val lastSuccessAtEpochSeconds: Long? = null,
    val lastError: String? = null,
)

internal fun formatPublicDataTime(epochSeconds: Long?): String {
    if (epochSeconds == null || epochSeconds <= 0L) return "尚未成功"
    val time = Instant.fromEpochSeconds(epochSeconds).toLocalDateTime(AGENT_TIME_ZONE)
    return "${time.month.ordinal + 1}月${time.day}日 ${time.hour.twoDigits()}:${time.minute.twoDigits()}"
}

internal fun formatLastSuccessText(epochSeconds: Long?): String =
    "最近成功：${formatPublicDataTime(epochSeconds)}"

internal fun PublicDataPayload.summary(): String = buildList {
    if (announcements.isNotEmpty()) add("公告 ${announcements.size} 条")
    if (holidays.isNotEmpty()) add("校历日期 ${holidays.size} 项")
    if (activities.isNotEmpty()) add("活动主题 ${activities.size} 项")
}.joinToString("、").ifEmpty { "暂无公开内容" }

/** 同步状态面板中的「公开数据源」独立行：显示最近成功时间与失败原因。 */
internal fun publicDataSourceSyncItem(state: PublicDataState): HomeSyncItem {
    val lastSuccessText = state.lastSuccessAtEpochSeconds?.let(::formatLastSuccessText)
    val payload = state.payload
    return when {
        state.isRefreshing -> HomeSyncItem(
            title = "公开数据源",
            detail = "正在刷新公开数据",
            state = HomeSyncItemState.SYNCING,
            primary = false,
            lastSuccessText = lastSuccessText,
            failureReason = null,
        )
        state.failureReason != null -> HomeSyncItem(
            title = "公开数据源",
            detail = if (payload != null) "刷新失败，已保留上次有效内容" else "刷新失败，暂无缓存内容",
            state = HomeSyncItemState.FAILED,
            primary = false,
            lastSuccessText = lastSuccessText,
            failureReason = state.failureReason,
        )
        payload != null -> HomeSyncItem(
            title = "公开数据源",
            detail = payload.summary(),
            state = HomeSyncItemState.SUCCESS,
            primary = false,
            lastSuccessText = lastSuccessText,
            failureReason = null,
        )
        else -> HomeSyncItem(
            title = "公开数据源",
            detail = "尚未刷新",
            state = HomeSyncItemState.WAITING,
            primary = false,
            lastSuccessText = lastSuccessText,
            failureReason = null,
        )
    }
}

/**
 * 同步状态面板中的「Sites 个人同步」独立行：与公开数据源分开显示，不并入同一行；
 * 最近成功时间取既有的 `lastUploadAt`，失败原因优先取 `lastError`，终止阶段无错误文字时用阶段说明兜底。
 */
internal fun sitesPersonalSyncItem(snapshot: SitesPersonalSyncSnapshot): HomeSyncItem {
    val lastSuccessText = formatLastSuccessText(snapshot.lastSuccessAtEpochSeconds)
    val title = "Sites 个人同步"
    if (!snapshot.available) {
        return HomeSyncItem(
            title = title,
            detail = "当前宿主未启用 Sites 个人同步",
            state = HomeSyncItemState.WAITING,
            primary = false,
            lastSuccessText = lastSuccessText,
        )
    }
    if (!snapshot.paired) {
        return HomeSyncItem(
            title = title,
            detail = "尚未配对私人 Site",
            state = HomeSyncItemState.WAITING,
            primary = false,
            lastSuccessText = lastSuccessText,
        )
    }
    val terminalReason = snapshot.lastError?.takeIf(String::isNotBlank)
        ?: snapshot.phaseLabel.takeIf { snapshot.phaseFailure && it.isNotBlank() }
    if (terminalReason != null) {
        return HomeSyncItem(
            title = title,
            detail = if (snapshot.phaseLabel.isNotBlank()) snapshot.phaseLabel else "本轮同步失败",
            state = HomeSyncItemState.FAILED,
            primary = false,
            lastSuccessText = lastSuccessText,
            failureReason = terminalReason,
        )
    }
    if (snapshot.phaseRunning) {
        return HomeSyncItem(
            title = title,
            detail = snapshot.phaseLabel.ifBlank { "运行中。" },
            state = HomeSyncItemState.SUCCESS,
            primary = false,
            lastSuccessText = lastSuccessText,
        )
    }
    return HomeSyncItem(
        title = title,
        detail = snapshot.phaseLabel.ifBlank { "等待同步" },
        state = HomeSyncItemState.WAITING,
        primary = false,
        lastSuccessText = lastSuccessText,
    )
}

private fun Int.twoDigits(): String = toString().padStart(2, '0')
