package team.bjtuss.bjtuselfservice.shared.feature.shell

import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences

/** 应用页特殊入口的稳定 ID；普通入口直接用 [AppSection.name]。 */
internal object ApplicationTileIds {
    const val PHYSICS_DEMO = "PHYSICS_DEMO"
    const val AGENT_PLUGINS = "AGENT_PLUGINS"
}

internal enum class ApplicationTileKind { SECTION, PHYSICS_DEMO, AGENT_PLUGINS }

internal data class ApplicationTileSpec(
    val id: String,
    val title: String,
    val section: AppSection? = null,
    val kind: ApplicationTileKind = ApplicationTileKind.SECTION,
)

/**
 * 「应用」页的默认入口列表（ID 顺序即默认显示顺序）。
 *
 * 新版本新增的入口只要出现在这里，就会在本地顺序列表里自动追加到末尾。
 */
internal fun applicationTiles(
    preferences: AppPreferences,
    showPhysicsLabTile: Boolean,
    includePhysicsDemo: Boolean,
    includeAgentPlugins: Boolean,
    agentPluginTitle: String,
): List<ApplicationTileSpec> {
    val sections = applicationSections(preferences).filter {
        it != AppSection.PHYSICS_LAB || showPhysicsLabTile
    }
    return buildList {
        sections.forEach { section ->
            add(
                ApplicationTileSpec(
                    id = section.name,
                    title = if (section == AppSection.PHYSICS_LAB) "物理实验" else section.title,
                    section = section,
                ),
            )
            if (section == AppSection.PHYSICS_LAB && includePhysicsDemo) {
                add(physicsDemoTile())
            }
        }
        if (AppSection.PHYSICS_LAB !in sections && includePhysicsDemo) {
            val position = indexOfFirst {
                it.section == AppSection.CALENDAR || it.section == AppSection.SETTINGS || it.section == AppSection.CHANGELOG
            }.takeIf { it >= 0 } ?: size
            add(position, physicsDemoTile())
        }
        if (includeAgentPlugins) {
            val position = indexOfFirst {
                it.section == AppSection.SETTINGS || it.section == AppSection.CHANGELOG
            }.takeIf { it >= 0 } ?: size
            add(
                position,
                ApplicationTileSpec(
                    id = ApplicationTileIds.AGENT_PLUGINS,
                    title = agentPluginTitle,
                    kind = ApplicationTileKind.AGENT_PLUGINS,
                ),
            )
        }
    }
}

private fun physicsDemoTile() = ApplicationTileSpec(
    id = ApplicationTileIds.PHYSICS_DEMO,
    title = "演示实验",
    section = AppSection.PHYSICS_LAB,
    kind = ApplicationTileKind.PHYSICS_DEMO,
)

/**
 * 默认顺序下的列对齐微调：物理实验落在末列且紧接演示实验时，
 * 把后一项提前一格，让两项落在同一行（沿用既有应用页网格布局）。
 * 用户自定义顺序不会经过这里，避免覆盖用户意图。
 */
internal fun keepPhysicsTilesPaired(order: List<String>, columns: Int): List<String> {
    if (columns <= 1) return order
    val experimentIndex = order.indexOf(AppSection.PHYSICS_LAB.name)
    if (experimentIndex < 0 || experimentIndex % columns != columns - 1) return order
    if (order.getOrNull(experimentIndex + 1) != ApplicationTileIds.PHYSICS_DEMO) return order
    order.getOrNull(experimentIndex + 2) ?: return order
    return order.toMutableList().apply { add(experimentIndex, removeAt(experimentIndex + 2)) }
}

/** 全部可用入口（含已隐藏项）的排列 + 已隐藏集合。 */
internal data class ApplicationLayout(
    val order: List<String>,
    val hidden: Set<String>,
) {
    val visibleOrder: List<String> get() = order.filterNot { it in hidden }
    val hiddenOrder: List<String> get() = order.filter { it in hidden }
}

/**
 * 把本地保存的显示顺序 / 已隐藏集合落到当前可用入口上：
 * - 失效或未知 ID 自动忽略；
 * - 本地列表里不存在的新版本入口追加到末尾，不会消失；
 * - 顺序全部失效或缺失时回退默认顺序。
 */
internal fun resolveApplicationLayout(
    availableIds: List<String>,
    savedOrder: List<String>?,
    savedHidden: Set<String>?,
    columns: Int = 0,
): ApplicationLayout {
    val available = availableIds.distinct()
    val availableSet = available.toSet()
    val hidden = savedHidden.orEmpty().filterTo(LinkedHashSet()) { it in availableSet }
    fun defaultOrder(): List<String> = if (columns > 0) keepPhysicsTilesPaired(available, columns) else available
    if (savedOrder == null) return ApplicationLayout(defaultOrder(), hidden)
    val ordered = LinkedHashSet<String>()
    for (id in savedOrder) {
        if (id in availableSet) ordered.add(id)
    }
    if (ordered.isEmpty()) {
        // 损坏或全部失效：回退默认顺序，而不是把所有入口都判成已删除。
        return ApplicationLayout(defaultOrder(), hidden)
    }
    // 用户顺序里没有的新入口（版本升级新增）统一追加到末尾。
    for (id in available) ordered.add(id)
    return ApplicationLayout(ordered.toList(), hidden)
}

/** 应用页编辑态的草稿：拖动和隐藏只改内存数据，提交时才写入偏好。 */
internal data class ApplicationDraft(
    val order: List<String>,
    val hidden: Set<String>,
) {
    val visibleOrder: List<String> get() = order.filterNot { it in hidden }
    val hiddenOrder: List<String> get() = order.filter { it in hidden }

    fun hide(id: String): ApplicationDraft = if (id in hidden) this else copy(hidden = hidden + id)

    fun restore(id: String): ApplicationDraft = if (id !in hidden) this else copy(hidden = hidden - id)

    /**
     * 把可见列表里的 [draggedId] 移到 [targetVisibleIndex]。
     * 已隐藏项仍在 order 中保留原槽位，恢复显示时回到原来的位置。
     */
    fun moveVisible(draggedId: String, targetVisibleIndex: Int): ApplicationDraft {
        val visible = visibleOrder
        val from = visible.indexOf(draggedId)
        if (from < 0) return this
        val to = targetVisibleIndex.coerceIn(0, visible.lastIndex)
        if (from == to) return this
        val reordered = visible.toMutableList().apply { add(to, removeAt(from)) }
        var cursor = 0
        val rebuilt = order.map { id -> if (id in hidden) id else reordered[cursor++] }
        return copy(order = rebuilt)
    }

    companion object {
        fun from(layout: ApplicationLayout): ApplicationDraft = ApplicationDraft(layout.order, layout.hidden)
    }
}

/** 网格拖拽用的纯坐标点（避免在纯逻辑测试里依赖 Compose geometry）。 */
internal data class ApplicationDragPoint(val x: Float, val y: Float)

/** 交换防抖：中心点需要比当前格更靠近目标格至少 22% 格距才换位。 */
internal const val ApplicationSwapHysteresisFraction = 0.22f

/**
 * 拖拽卡中心越过目标格阈值后才返回要交换的目标 ID。
 *
 * 阈值要求中心到目标格中心的距离比到当前格中心短至少 [hysteresisPx]，
 * 因此在两格中线附近形成一段死区：相邻两格不会因为指针在边界轻微抖动而来回换位。
 */
internal fun applicationSwapTargetId(
    draggedId: String,
    visibleIds: List<String>,
    draggedCenter: ApplicationDragPoint,
    slotCenters: Map<String, ApplicationDragPoint>,
    hysteresisPx: Float,
): String? {
    val currentCenter = slotCenters[draggedId] ?: return null
    var bestId: String? = null
    var bestDistance = Float.POSITIVE_INFINITY
    for (id in visibleIds) {
        if (id == draggedId) continue
        val center = slotCenters[id] ?: continue
        val dx = draggedCenter.x - center.x
        val dy = draggedCenter.y - center.y
        val distance = kotlin.math.sqrt(dx * dx + dy * dy)
        if (distance < bestDistance) {
            bestDistance = distance
            bestId = id
        }
    }
    val targetId = bestId ?: return null
    val dx = draggedCenter.x - currentCenter.x
    val dy = draggedCenter.y - currentCenter.y
    val currentDistance = kotlin.math.sqrt(dx * dx + dy * dy)
    return if (bestDistance + hysteresisPx.coerceAtLeast(0f) < currentDistance) targetId else null
}

/**
 * 自动滚动速度（像素/秒）：正数向下滚（内容上移），负数向上滚。
 *
 * [topInset] 是顶部栏净空，[bottomInset] 是底栏（包含悬浮液态玻璃底栏）净空；
 * 指针进入可见区域顶/底 [edgeZone] 的范围内时按逼近边缘的程度线性加速，最高 [maxVelocity]。
 */
internal fun applicationAutoScrollVelocity(
    pointerY: Float,
    viewportHeight: Float,
    topInset: Float,
    bottomInset: Float,
    edgeZone: Float,
    maxVelocity: Float,
): Float {
    if (edgeZone <= 0f || maxVelocity <= 0f || viewportHeight <= 0f) return 0f
    val topEdge = topInset.coerceAtLeast(0f) + edgeZone
    val bottomEdge = viewportHeight - bottomInset.coerceAtLeast(0f) - edgeZone
    return when {
        pointerY < topEdge -> -maxVelocity * ((topEdge - pointerY) / edgeZone).coerceIn(0f, 1f)
        pointerY > bottomEdge -> maxVelocity * ((pointerY - bottomEdge) / edgeZone).coerceIn(0f, 1f)
        else -> 0f
    }
}
