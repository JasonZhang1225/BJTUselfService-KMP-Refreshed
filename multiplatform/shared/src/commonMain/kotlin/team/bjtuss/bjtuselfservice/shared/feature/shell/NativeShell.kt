package team.bjtuss.bjtuselfservice.shared.feature.shell

import team.bjtuss.bjtuselfservice.shared.AuthenticatedSession

/**
 * M17 原生壳桥接：把紧凑端一级入口交给系统容器（iOS UIKit tab 容器 / Android
 * Activity 宿主），标题与返回同样可由宿主导航栏承载。这里只暴露 Swift/Objective-C
 * 侧需要读取的纯数据，AppSection 等壳内类型保持 internal 不外泄。
 */
data class NativeTabItem(
    val routeId: String,
    val title: String,
)

/** 宿主导航栏更多选单条目（iOS 转 UIMenu UIAction）。 */
data class NativeBarMenuItem(
    val title: String,
    val subtitle: String? = null,
    /** "refresh" | "check" | "warning" | "info" | "add" | "search" | "export" | "hidden" | "restore" */
    val iconKey: String,
    val enabled: Boolean = true,
    val onClick: (() -> Unit)? = null,
)

/**
 * 宿主导航栏右侧的动作区，以及没有右侧动作时仍需同步给 UIKit 的滚动状态。
 *
 * 二级页的刷新与同步状态原本自绘成单独一行胶囊，把内容区整整压掉一条；这两者本来就是
 * 导航栏级信息（Mail/Files 都在这里），所以在原生标题栏生效时交给宿主渲染。[onClick] 作为
 * ObjC block 导出给 Swift，点击直接回到本页的刷新闭包，不经过全局状态，pop 之后也不会串页。
 * 没有右侧动作的页面也会发送一个空动作对象，仅用于同步滚动状态；宿主不会为它画按钮。
 */
class NativeBarAction(
    /** 空闲时的状态文案，如「已同步」；空串表示本页没有状态要显示。 */
    val status: String,
    /** 是否提供刷新；false 时宿主只画状态，不放按钮。 */
    val canRefresh: Boolean,
    val busy: Boolean,
    val label: String,
    val onClick: () -> Unit,
    /**
     * 状态文案自己就是入口时非空（首页「同步失败」点开同步详情、课表点开失败明细）。
     * 有了它，宿主就能把状态画成按钮，Compose 侧那条唯一的入口不会再因为顶栏被撤掉而消失。
     */
    val onStatusClick: (() -> Unit)? = null,
    /** 页面级动作的文字（如课程表「添加到日历」）；null 表示本页没有。 */
    val extraLabel: String? = null,
    val onExtraClick: (() -> Unit)? = null,
    /** 页面滚动进度（0 为顶部，1 为越过顶栏过渡区），用于横向栏的玻璃材质。 */
    val scrollProgress: Float = 0f,
    /** Optional single-owner native scroller. Offsets are consumed, never estimated by item index. */
    val scrollController: NativeScrollController? = null,
    /**
     * 本页支持搜索时的占位文字；非空时宿主给本页挂 UISearchController，输入框与展开/收起动画全由系统负责，
     * Compose 只按 [onSearchQueryChange] 收到的文字把列表换成结果。
     */
    val searchPrompt: String? = null,
    /** Compose 侧搜索是否打开；为 false 而系统搜索仍处于激活态时宿主把它收起（如离开作业页）。 */
    val searchActive: Boolean = false,
    val onSearchOpen: (() -> Unit)? = null,
    val onSearchQueryChange: ((String) -> Unit)? = null,
    val onSearchClose: (() -> Unit)? = null,
    /** 非空时在尾部展示原生 `UIMenu`（「…」更多选单），把次级动作与同步状态收进选单。 */
    val overflowItems: List<NativeBarMenuItem> = emptyList(),
    /** 无可见独立状态按钮时是否仍有同步失败提示。 */
    val overflowAlert: Boolean = false,
    /** 仅在有可点详情（或显式需要）时在导航栏画独立状态按钮；被动缓存状态不再占圆钮位。 */
    val showStatusButton: Boolean = true,
    /**
     * 非搜索页自定义溢出菜单时保留独立刷新按钮（与「…」并排进入原生玻璃胶囊，
     * 形如 `[ 刷新 | … ]`）；作业等搜索页继续把刷新收进选单，行为不变。
     */
    val overflowKeepsRefresh: Boolean = false,
)

/** iOS 原生底栏默认入口，最多 5 项。 */
internal fun nativeTabSections(): List<AppSection> = bottomNavSections(true)

/** UIKit 的原生导航保持 5 项上限。 */
fun nativeTabItems(session: AuthenticatedSession): List<NativeTabItem> =
    bottomNavSections(session.settingsModel.state.value.preferences, NavigationLayout.IOS)
        .map { NativeTabItem(routeId = it.name, title = it.title) }

/** 兼容旧调用方的默认底栏判断；会话内导航使用当前偏好生成的入口集合。 */
fun isNativeTabRoute(routeId: String): Boolean =
    routeId.toAppRoute() in nativeTabSections()

/** iOS 原生 Tab 保活切回首页（或从二级页退回首页根页）时通知刷新小花台词。 */
fun notifyHomeTabVisible(session: AuthenticatedSession) {
    session.homeModel.refreshQuotesIfDue()
}

/**
 * 目的地静态标题，供宿主在 push 动画开始时就放好标题栏（Compose 首帧回报有数百毫秒延迟）。
 * 返回空串表示这一页自己保留页内标题与返回入口（如写信，返回要先取消草稿），宿主据此不显示系统栏。
 * 动态标题（选中的教学楼、写信/回复邮件）随后由 [AuthenticatedAppShell] 回报覆盖。
 */
fun nativeRouteTitle(routeId: String): String {
    val route = routeId.toAppRoute() ?: return ""
    return when (route) {
        MailboxComposeRoute -> ""
        PhysicsLabSettingsRoute -> "物理实验账号设置"
        PhysicsDemoRoute -> "演示实验查询"
        PhysicsDemoSettingsRoute -> "演示实验账号设置"
        PhyVlabSettingsRoute -> "物理在线账号设置"
        // 原生二级页只出现在手机/平板上。
        AiAssistantSettingsRoute -> "ChatGPT 插件"
        AppearanceRoute -> "外观"
        NavigationSettingsRoute -> "侧栏与底栏"
        FlowerQuotesSettingsRoute -> "小花台词"
        StorageUsageRoute -> "空间占用"
        ClassroomDetailRoute -> AppSection.CLASSROOMS.title
        ClassroomOccupancyDetailRoute -> AppSection.CLASSROOM_OCCUPANCY.title
        HomeworkDetailRoute -> "作业详情"
        AssignmentDetailRoute -> "作业详情"
        ManualAssignmentDetailRoute -> "手动作业详情"
        ExamDetailRoute -> "考试详情"
        PhyVlabDetailRoute -> "物理作业详情"
        CitelDetailRoute -> "作业详情"
        PlaybackDetailRoute -> "回放播放与下载"
        PlaybackPlayerRoute -> "课程回放"
        CitelSettingsRoute -> "CITEL 账号设置"
        CitelBatchCacheRoute -> "CITEL 题面缓存"
        MailboxDetailRoute -> "邮件详情"
        is AppSection -> route.title
    }
}

/** A hosted page always keeps routing through its host, including after rotation/unfolding. */
internal fun usesNativeSecondaryRoutes(nativeNavigationEnabled: Boolean, windowClass: team.bjtuss.bjtuselfservice.shared.WindowClass, hostedDestination: Boolean): Boolean =
    nativeNavigationEnabled && (hostedDestination || windowClass != team.bjtuss.bjtuselfservice.shared.WindowClass.Expanded)

/** UIKit owns scrolling physics; Compose consumes the exact native delta for rendering. */
data class NativeScrollController(
    /** Exact ScrollState range, or -1 for a virtualized list whose total height is not known. */
    val maxOffsetPx: Float,
    val canScrollBackward: Boolean,
    val canScrollForward: Boolean,
    private val consume: (Float) -> Float,
    private val alignStart: () -> Unit,
    private val overscroll: (Float) -> Unit = {},
) {
    fun consumeScroll(deltaPx: Float): Float = consume(deltaPx)
    /** Repair a layout/restoration anchor when UIKit is already at its origin. */
    fun alignToStart() = alignStart()
    /** Signed visual translation in physical pixels, applied only to the scrolling viewport. */
    fun setOverscrollTranslation(translationPx: Float) = overscroll(translationPx)
}
