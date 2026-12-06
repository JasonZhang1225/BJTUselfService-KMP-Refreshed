package team.bjtuss.bjtuselfservice.shared.feature.home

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
)

internal fun homeSyncDialogTitle(
    isLoggingIn: Boolean,
    isSyncing: Boolean,
    hasFailures: Boolean,
): String = when {
    isLoggingIn -> "登录中"
    isSyncing -> "同步中"
    hasFailures -> "同步失败"
    else -> "同步状态"
}
