package team.bjtuss.bjtuselfservice.shared.feature.home

import team.bjtuss.bjtuselfservice.shared.auth.EntryMode

/** 首页同步详情中单个数据源的状态；只描述状态，不携带账号或响应内容。 */
internal enum class HomeSyncItemState {
    WAITING,
    SYNCING,
    SUCCESS,
    FAILED,
}

internal data class HomeSyncItem(
    val title: String,
    val detail: String,
    val state: HomeSyncItemState,
    val requiresCaptcha: Boolean = false,
    /**
     * 是否属于「主干」来源（统一身份认证、账户状态、成绩、课表、作业、考试）。
     *
     * 主干全绿就算首屏同步完成；物理在线 / CITEL 这类校园网限定或几十秒级的可选来源
     * 仍会在各自的条目里显示同步中，但不把顶栏一直拖着转圈——
     * 实测 CITEL 全量抓取经常要半分钟以上，用户会以为首页一直在加载。
     */
    val primary: Boolean = true,
    /** 最近一次成功时间文案（如「最近成功：12月18日 08:00」）；null 表示该行不单独显示。 */
    val lastSuccessText: String? = null,
    /** 最近一次失败原因（纯原因文字，界面显示时加「失败原因：」前缀）；null 表示无失败。 */
    val failureReason: String? = null,
)

internal fun homeSyncDialogTitle(
    isLoggingIn: Boolean,
    isSyncing: Boolean,
    hasFailures: Boolean,
    entryMode: EntryMode = EntryMode.ONLINE,
): String = when {
    isLoggingIn -> "登录中"
    isSyncing -> "同步中"
    entryMode != EntryMode.ONLINE && entryMode != EntryMode.LOGIN_REQUIRED -> "离线模式"
    entryMode == EntryMode.LOGIN_REQUIRED -> "需要重新登录"
    hasFailures -> "同步失败"
    else -> "同步状态"
}

/** 离线/待登录时顶栏同步胶囊的唯一文案；在线返回 null，继续走原有同步状态。 */
internal fun entryModeStatusText(entryMode: EntryMode): String? = when (entryMode) {
    EntryMode.ONLINE -> null
    EntryMode.OFFLINE, EntryMode.OFFLINE_CERTIFICATE, EntryMode.OFFLINE_RESPONSE -> "离线模式"
    EntryMode.LOGIN_REQUIRED -> "需要重新登录"
}
