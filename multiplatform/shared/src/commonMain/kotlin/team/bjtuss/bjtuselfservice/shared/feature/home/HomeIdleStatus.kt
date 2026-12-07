package team.bjtuss.bjtuselfservice.shared.feature.home

import team.bjtuss.bjtuselfservice.shared.auth.EntryMode

/**
 * 首页顶栏同步文案。邮件/校园卡自身失败才是「同步失败」；
 * 作业/考试/课表/物理在线失败单独写成「部分同步失败」，避免一条切片拖垮整页语义。
 * 离线/待登录优先显示入口状态，避免把“网络不可达”误报成“同步失败”。
 */
internal fun homeIdleStatusText(
    homeFailed: Boolean,
    homeworkFailed: Boolean,
    examFailed: Boolean,
    courseFailed: Boolean,
    phyVlabFailed: Boolean = false,
    hasAnySource: Boolean,
    hasWaitingSource: Boolean = false,
    entryMode: EntryMode = EntryMode.ONLINE,
): String {
    val entryText = entryModeStatusText(entryMode)
    if (entryText != null) return entryText
    val childFailed = homeworkFailed || examFailed || courseFailed || phyVlabFailed
    return when {
        homeFailed -> "同步失败"
        childFailed -> "部分同步失败"
        hasWaitingSource -> "等待同步"
        hasAnySource -> "已同步"
        else -> "未同步"
    }
}
